"""Multiplexed full-duplex MessagePack BridgeConnection and callback mailbox coordinator."""

from __future__ import annotations

import contextlib
import functools
import inspect
import io
import sys
import threading
import time
import traceback
import types
import weakref
from collections import deque
from collections.abc import Callable, Iterable
from concurrent.futures import ThreadPoolExecutor
from dataclasses import fields, is_dataclass
from pathlib import Path
from typing import Any

from ._runtime_events import (
    _camel_to_snake,
    _is_user_defined_member,
    _snake_to_camel,
)
from ._runtime_handles import (
    SdkEnum,
    SdkEnumValue,
    SdkException,
    SdkObject,
    SdkRecord,
    _build_sdk_exception,
    _is_handle_proxy,
    _is_handle_proxy_class,
    _SdkDeprecatedConstant,
)
from ._runtime_state import (
    _DEFAULT_ASYNC_CALLBACK_WORKERS,
    _DEFAULT_ASYNC_MAILBOX_CAPACITY,
    _DEFAULT_SYNC_CALLBACK_MAX_IN_FLIGHT,
    _DEFAULT_SYNC_CALLBACK_WORKERS,
    _GENERATED_CLASSES,
    _THREAD_STATE,
    DEFAULT_STREAM_CHUNK_BYTES,
    _np,
)
from ._runtime_streams_tx import (
    _SHM_CACHE,
    SdkFuture,
    SdkInputStream,
    SharedArrayView,
)
from ._runtime_wire import (
    _MAX_REUSABLE_SEND_BUF_BYTES,
    _PACK_INTO_U32,
    _RESERVED_WIRE_TAGS,
    _UNPACK_U32,
    MAX_FRAME_BYTES,
    _HostPathStr,
    _pack,
    _WireClassRef,
    _WireValue,
    msgpack_decode,
)


class _OwnerCallbackMailbox:
    """Event-driven FIFO queue for one owner's asynchronous callback frames."""

    __slots__ = ("owner_key", "queue", "scheduled")

    def __init__(self, owner_key: str) -> None:
        self.owner_key = owner_key
        self.queue: deque[tuple[dict[str, Any], tuple[Any, str | None, str | None]]] = deque()
        self.scheduled = False


class BridgeConnection:
    """Multiplexed full-duplex MessagePack frame client connected to the host JVM gateway."""

    def __init__(self, reader: io.BufferedReader, writer: io.BufferedWriter) -> None:
        self._reader = reader
        self._writer = writer
        self._write_lock = threading.Lock()
        self._pending_lock = threading.Lock()
        self._pending: dict[int, tuple[threading.Event, list[dict[str, Any]], str | None]] = {}
        self._next_req_id = 1
        self._released_handles: list[int] = []
        self._release_lock = threading.Lock()
        self._callbacks: dict[int, Any] = {}
        self._owner_callbacks: dict[str, set[int]] = {}
        self._owner_phase_callbacks: dict[tuple[str, str], set[int]] = {}
        self._callback_owners: dict[int, tuple[str, str | None]] = {}
        self._owner_active_phase: dict[str, str] = {}
        self._slow_routes: set[int] = set()
        self._callback_routes: dict[int, set[int]] = {}
        self._next_cb_id = 1
        self._cb_lock = threading.Lock()
        self._handle_lock = threading.Lock()
        self._handle_proxies: weakref.WeakValueDictionary[int, SdkObject] = (
            weakref.WeakValueDictionary()
        )
        self._future_lock = threading.Lock()
        self._futures: dict[int, SdkFuture[Any]] = {}
        self._early_future_results: dict[int, dict[str, Any]] = {}
        self._shm_ack_lock = threading.Lock()
        self._last_shm_acked_req_id = 0
        self._closed = False
        self._callback_pool_lock = threading.Lock()
        self._async_mailboxes: dict[str, _OwnerCallbackMailbox] = {}
        self._async_callback_pool: ThreadPoolExecutor | None = None
        self._sync_callback_pool: ThreadPoolExecutor | None = None
        self._async_callback_max_workers: int = _DEFAULT_ASYNC_CALLBACK_WORKERS
        self._sync_callback_max_workers: int = _DEFAULT_SYNC_CALLBACK_WORKERS
        self._sync_callback_max_in_flight: int = _DEFAULT_SYNC_CALLBACK_MAX_IN_FLIGHT
        self._sync_callbacks_in_flight: int = 0
        self._async_mailbox_capacity: int = _DEFAULT_ASYNC_MAILBOX_CAPACITY
        self._capabilities: frozenset[str] = frozenset()
        self._warned_missing_capabilities: set[str] = set()

    def _set_capabilities(self, raw_capabilities: Any) -> None:
        """Parse and cache optional host bridge capabilities from ``HELLO_ACK``."""
        if isinstance(raw_capabilities, (list, tuple, set, frozenset)):
            parsed = frozenset(
                item.strip() for item in raw_capabilities if isinstance(item, str) and item.strip()
            )
        else:
            parsed = frozenset()
        self._capabilities = parsed

    def has_capability(self, name: str) -> bool:
        """Return True if the connected host advertised the given bridge capability."""
        caps = getattr(self, "_capabilities", ())
        return isinstance(name, str) and name in caps

    def _transfer_handle_ownership(self, resolved: SdkObject, target: SdkObject) -> None:
        if resolved is target or resolved._handle_id is None:
            return
        hid = int(resolved._handle_id)
        with self._handle_lock:
            if resolved._finalizer is not None:
                resolved._finalizer.detach()
                resolved._finalizer = None
            target._bind_committed_handle(hid, self)
            self._handle_proxies[hid] = target

    def enqueue_release(self, handle_id: int) -> None:
        """Queue a remote SDK object handle ID to be released on the next outbound frame."""
        if self._closed:
            return
        with self._release_lock:
            self._released_handles.append(int(handle_id))

    def _drain_releases(self) -> list[int]:
        with self._release_lock:
            if not self._released_handles:
                return []
            batch = self._released_handles[:256]
            del self._released_handles[:256]
            return batch

    def register_callback(
        self, fn: Any, owner_id: str | None = None, phase: str | None = None
    ) -> int:
        """Register a Python callable as a host-invokable callback and return its numeric ID."""
        resolved_owner = (
            owner_id if owner_id is not None else getattr(_THREAD_STATE, "owner_id", None)
        )
        raw_phase = phase if phase is not None else getattr(_THREAD_STATE, "callback_phase", None)
        resolved_phase = raw_phase if isinstance(raw_phase, str) and raw_phase else None
        with self._cb_lock:
            cid = self._next_cb_id
            self._next_cb_id += 1
            self._callbacks[cid] = fn
            if isinstance(resolved_owner, str) and resolved_owner:
                self._owner_callbacks.setdefault(resolved_owner, set()).add(cid)
                self._callback_owners[cid] = (resolved_owner, resolved_phase)
                if resolved_phase is not None:
                    self._owner_phase_callbacks.setdefault(
                        (resolved_owner, resolved_phase), set()
                    ).add(cid)
        sink = getattr(_THREAD_STATE, "call_cb_sink", None)
        if isinstance(sink, list):
            sink.append(cid)
        return cid

    def _set_owner_phase(self, owner_id: str | None, phase: str | None) -> None:
        if not owner_id:
            return
        with self._cb_lock:
            active_phases = getattr(self, "_owner_active_phase", None)
            if active_phases is None:
                active_phases = {}
                self._owner_active_phase = active_phases
            if isinstance(phase, str) and phase:
                active_phases[owner_id] = phase
            else:
                active_phases.pop(owner_id, None)

    def _clear_owner_phase(self, owner_id: str | None) -> None:
        if not owner_id:
            return
        with self._cb_lock:
            active_phases = getattr(self, "_owner_active_phase", None)
            if isinstance(active_phases, dict):
                active_phases.pop(owner_id, None)

    def _clear_callback_slow_routes_unlocked(self, cid: int) -> None:
        cb_routes = getattr(self, "_callback_routes", None)
        if not isinstance(cb_routes, dict):
            return
        routes = cb_routes.pop(cid, None)
        if not routes:
            return
        slow_routes = getattr(self, "_slow_routes", None)
        if not isinstance(slow_routes, set):
            return
        for route_id in routes:
            if not any(route_id in other_routes for other_routes in cb_routes.values()):
                slow_routes.discard(route_id)

    def _prune_idle_owner_mailbox(self, owner_id: str | None) -> None:
        if not owner_id:
            return
        pool_lock = getattr(self, "_callback_pool_lock", None)
        mailboxes = getattr(self, "_async_mailboxes", None)
        if pool_lock is None or not isinstance(mailboxes, dict):
            return
        with pool_lock:
            mailbox = mailboxes.get(owner_id)
            if mailbox is not None and not mailbox.scheduled and not mailbox.queue:
                mailboxes.pop(owner_id, None)

    def _release_callback_unlocked(
        self,
        cid: int,
        *,
        expected_owner: str | None = None,
        enforce_owner: bool = False,
    ) -> bool:
        if enforce_owner:
            owner_meta = self._callback_owners.get(cid)
            actual_owner = owner_meta[0] if owner_meta is not None else None
            if actual_owner != expected_owner:
                return False
        removed = self._callbacks.pop(cid, None) is not None
        self._clear_callback_slow_routes_unlocked(cid)
        owner_meta = self._callback_owners.pop(cid, None)
        if owner_meta is not None:
            owner_id, phase = owner_meta
            owner_set = self._owner_callbacks.get(owner_id)
            if owner_set is not None:
                owner_set.discard(cid)
                if not owner_set:
                    self._owner_callbacks.pop(owner_id, None)
            if phase is not None:
                phase_key = (owner_id, phase)
                phase_set = self._owner_phase_callbacks.get(phase_key)
                if phase_set is not None:
                    phase_set.discard(cid)
                    if not phase_set:
                        self._owner_phase_callbacks.pop(phase_key, None)
        return removed

    def _release_callback(
        self,
        callback_id: int,
        *,
        expected_owner: str | None = None,
        enforce_owner: bool = False,
    ) -> bool:
        cid = int(callback_id)
        empty_owner: str | None = None
        with self._cb_lock:
            owner_meta = self._callback_owners.get(cid)
            removed = self._release_callback_unlocked(
                cid, expected_owner=expected_owner, enforce_owner=enforce_owner
            )
            if removed and owner_meta is not None and owner_meta[0] not in self._owner_callbacks:
                empty_owner = owner_meta[0]
        if empty_owner is not None:
            self._prune_idle_owner_mailbox(empty_owner)
        return removed

    def release_callback(self, callback_id: int) -> bool:
        """Idempotently unregister a single callback ID and prune its owner/phase index entries."""
        return self._release_callback(callback_id)

    def _release_callbacks(
        self,
        callback_ids: Iterable[int],
        *,
        expected_owner: str | None = None,
        enforce_owner: bool = False,
    ) -> int:
        removed = 0
        candidate_owners: set[str] = set()
        empty_owners: list[str] = []
        with self._cb_lock:
            for raw_id in callback_ids:
                if isinstance(raw_id, int) and not isinstance(raw_id, bool):
                    owner_meta = self._callback_owners.get(raw_id)
                    if self._release_callback_unlocked(
                        raw_id, expected_owner=expected_owner, enforce_owner=enforce_owner
                    ):
                        removed += 1
                        if owner_meta is not None:
                            candidate_owners.add(owner_meta[0])
            for owner_id in candidate_owners:
                if owner_id not in self._owner_callbacks:
                    empty_owners.append(owner_id)
        for owner_id in empty_owners:
            self._prune_idle_owner_mailbox(owner_id)
        return removed

    def release_callbacks(self, callback_ids: Iterable[int]) -> int:
        """Idempotently unregister multiple callback IDs and return the number removed."""
        return self._release_callbacks(callback_ids)

    def release_owner_phase_callbacks(self, owner_id: str | None, phase: str | None) -> int:
        """Unregister all callbacks owned by ``(owner_id, phase)`` and return the number removed."""
        if not owner_id or not phase:
            return 0
        owner_empty = False
        with self._cb_lock:
            cids = self._owner_phase_callbacks.pop((owner_id, phase), None)
            if not cids:
                return 0
            owner_set = self._owner_callbacks.get(owner_id)
            for cid in cids:
                self._callbacks.pop(cid, None)
                self._callback_owners.pop(cid, None)
                self._clear_callback_slow_routes_unlocked(cid)
                if owner_set is not None:
                    owner_set.discard(cid)
            if owner_set is not None and not owner_set:
                self._owner_callbacks.pop(owner_id, None)
                owner_empty = True
            count = len(cids)
        if owner_empty:
            self._prune_idle_owner_mailbox(owner_id)
        return count

    def release_owner_callbacks(self, owner_id: str | None) -> int:
        """Unregister all callbacks owned by ``owner_id`` and return the number removed."""
        if not owner_id:
            return 0
        with self._cb_lock:
            cids = self._owner_callbacks.pop(owner_id, None)
            phase_keys = [key for key in self._owner_phase_callbacks if key[0] == owner_id]
            for key in phase_keys:
                self._owner_phase_callbacks.pop(key, None)
            if not cids:
                count = 0
            else:
                for cid in cids:
                    self._callbacks.pop(cid, None)
                    self._callback_owners.pop(cid, None)
                    self._clear_callback_slow_routes_unlocked(cid)
                count = len(cids)
        self._prune_idle_owner_mailbox(owner_id)
        return count

    def _register_callback_object(self, val: Any) -> dict[str, int]:
        method_map: dict[str, int] = {}
        for attr_name in dir(val):
            if attr_name.startswith("_"):
                continue
            if not _is_user_defined_member(val, attr_name):
                continue
            member = getattr(val, attr_name, None)
            if not callable(member):
                continue
            cid = self.register_callback(member)
            method_map[attr_name] = cid
            if "_" in attr_name:
                camel = _snake_to_camel(attr_name)
                if camel != attr_name and camel not in method_map:
                    method_map[camel] = cid
        return method_map

    def send_frame(self, frame: dict[str, Any]) -> None:
        """Serialize and write a length-prefixed MessagePack frame in a single write call."""
        releases = self._drain_releases()
        if releases:
            frame["rel"] = releases
        buf = getattr(_THREAD_STATE, "send_buf", None)
        if buf is not None:
            _THREAD_STATE.send_buf = None
            buf[:] = b"\x00\x00\x00\x00"
        else:
            buf = bytearray(4)
        try:
            _pack(buf, frame, 0)
            payload_len = len(buf) - 4
            if payload_len > MAX_FRAME_BYTES:
                raise ValueError(
                    f"MessagePack frame exceeds {MAX_FRAME_BYTES} bytes: {payload_len}"
                )
            _PACK_INTO_U32(buf, 0, payload_len)
            with self._write_lock:
                with memoryview(buf) as mv:
                    self._writer.write(mv)
                self._writer.flush()
        finally:
            if len(buf) <= _MAX_REUSABLE_SEND_BUF_BYTES:
                buf.clear()
                _THREAD_STATE.send_buf = buf

    def read_frame(self) -> dict[str, Any] | None:
        """Read and decode the next length-prefixed MessagePack frame, or ``None`` on EOF."""
        header = self._read_exact(4)
        if not header:
            return None
        (length,) = _UNPACK_U32(header)
        if length <= 0 or length > MAX_FRAME_BYTES:
            raise ValueError(f"Invalid frame length: {length}")
        payload = self._read_exact(length)
        if len(payload) < length:
            raise EOFError("Truncated frame body")
        decoded = msgpack_decode(payload)
        if not isinstance(decoded, dict):
            raise TypeError("Root frame must be a MessagePack map")
        return decoded

    def _read_exact(self, n: int) -> bytes:
        first = self._reader.read(n)
        if not first:
            return b""
        if len(first) == n:
            return first
        chunks = bytearray(first)
        while len(chunks) < n:
            chunk = self._reader.read(n - len(chunks))
            if not chunk:
                raise EOFError("Unexpected EOF reading frame")
            chunks.extend(chunk)
        return bytes(chunks)

    def request(self, op: str, body: dict[str, Any]) -> Any:
        """Send a synchronous bridge request frame and block until the matching host reply arrives."""
        waiter = getattr(_THREAD_STATE, "rpc_waiter", None)
        if waiter is not None:
            _THREAD_STATE.rpc_waiter = None
            evt, box = waiter
            evt.clear()
            box.clear()
        else:
            evt = threading.Event()
            box = []
        exec_id = getattr(_THREAD_STATE, "exec_id", None)
        reusable = False
        try:
            with self._pending_lock:
                if self._closed:
                    reusable = True
                    raise SdkException("Bridge connection is closed", code="BRIDGE_CLOSED")
                req_id = self._next_req_id
                self._next_req_id += 1
                self._pending[req_id] = (evt, box, exec_id)
            frame = body.copy()
            frame["t"] = op
            frame["id"] = req_id
            owner_id = getattr(_THREAD_STATE, "owner_id", None)
            request_owner = owner_id if isinstance(owner_id, str) and owner_id else None
            if request_owner is not None:
                frame["owner"] = request_owner
            ctx_obj = getattr(_THREAD_STATE, "context", None)
            if _is_handle_proxy(ctx_obj):
                frame["ctx"] = ctx_obj._handle_id
            if op in ("INV", "OVL", "TXB", "FUT_CANCEL"):
                sync_cb_stack = getattr(_THREAD_STATE, "sync_callback_stack", None)
                if isinstance(sync_cb_stack, list) and sync_cb_stack:
                    frame["cbReq"] = sync_cb_stack[-1]
            shm_ack = self._last_shm_acked_req_id
            if shm_ack > 0:
                frame["shmAck"] = shm_ack
            try:
                self.send_frame(frame)
                evt.wait()
                reusable = True
            except BaseException:
                with self._pending_lock:
                    removed = self._pending.pop(req_id, None)
                if removed is not None:
                    reusable = True
                raise
            if not box:
                raise SdkException(
                    "Bridge connection closed while awaiting response", code="BRIDGE_EOF"
                )
            resp = box[0]
        finally:
            if reusable:
                box.clear()
                _THREAD_STATE.rpc_waiter = (evt, box)
        raw_rel_cbs = resp.get("relCbs")
        if isinstance(raw_rel_cbs, list) and raw_rel_cbs:
            self._release_callbacks(raw_rel_cbs, expected_owner=request_owner, enforce_owner=True)
        if resp.get("ok"):
            decoded = self.from_wire(resp.get("v"))
            if req_id > self._last_shm_acked_req_id:
                with self._shm_ack_lock:
                    if req_id > self._last_shm_acked_req_id:
                        self._last_shm_acked_req_id = req_id
            return decoded
        err = resp.get("err") or {}
        code = str(err.get("code", "SDK_ERROR"))
        msg = str(err.get("msg", "SDK call failed"))
        jtype = str(err.get("type", "java.lang.RuntimeException"))
        raw_fields = err.get("fields")
        decoded_fields = (
            {str(k): self.from_wire(v) for k, v in raw_fields.items()}
            if isinstance(raw_fields, dict)
            else None
        )
        raise _build_sdk_exception(code=code, msg=msg, jtype=jtype, fields=decoded_fields)

    def cancel_pending_for_execution(self, exec_id: str) -> None:
        """Abort all in-flight bridge requests belonging to the cancelled execution ID."""
        waiters: list[tuple[threading.Event, list[dict[str, Any]]]] = []
        with self._pending_lock:
            to_remove = [rid for rid, (_e, _b, eid) in self._pending.items() if eid == exec_id]
            for rid in to_remove:
                evt, box, _eid = self._pending.pop(rid)
                waiters.append((evt, box))
        cancel_resp = {
            "ok": False,
            "err": {
                "code": "SCRIPT_CANCELLED",
                "msg": "Python script execution was cancelled.",
                "type": "java.util.concurrent.CancellationException",
            },
        }
        for evt, box in waiters:
            box.append(cancel_resp)
            evt.set()

    def _encode_call_args(self, args: tuple[Any, ...]) -> tuple[list[Any], list[int]]:
        if not args:
            return [], []
        allocated: list[int] = []
        prev_sink = getattr(_THREAD_STATE, "call_cb_sink", None)
        _THREAD_STATE.call_cb_sink = allocated
        try:
            wire_args = [self.to_wire(a) for a in args]
        except BaseException:
            if allocated:
                self.release_callbacks(allocated)
            raise
        finally:
            _THREAD_STATE.call_cb_sink = prev_sink
        return wire_args, allocated

    def invoke_method(
        self,
        method_id: int,
        handle_id: int | dict[str, Any] | None,
        args: tuple[Any, ...],
    ) -> Any:
        """Invoke a compiled SDK method by numeric dispatch ID on the host."""
        wire_args, allocated_cbs = self._encode_call_args(args)
        try:
            return self.request(
                "INV",
                {
                    "m": method_id,
                    "h": handle_id,
                    "a": wire_args,
                },
            )
        except BaseException:
            if allocated_cbs:
                self.release_callbacks(allocated_cbs)
            raise

    def invoke_overload(
        self,
        owner: str,
        member: str,
        handle_id: int | dict[str, Any] | None,
        args: tuple[Any, ...],
    ) -> Any:
        """Invoke an overloaded SDK method by owner class and Java method name on the host."""
        wire_args, allocated_cbs = self._encode_call_args(args)
        try:
            return self.request(
                "OVL",
                {
                    "o": owner,
                    "n": member,
                    "h": handle_id,
                    "a": wire_args,
                },
            )
        except BaseException:
            if allocated_cbs:
                self.release_callbacks(allocated_cbs)
            raise

    def commit_transaction_batch(self, label: str, ops: list[dict[str, Any]]) -> Any:
        """Commit a recorded authoring transaction batch on the host and return the batch result."""
        return self.request("TXB", {"label": label, "ops": ops})

    def cancel_future(self, handle_id: int) -> bool:
        """Request cancellation of a pending host-side ``SdkFuture`` handle."""
        return bool(self.request("FUT_CANCEL", {"h": int(handle_id)}))

    def stream_read(self, handle_id: int, max_bytes: int) -> Any:
        """Read up to ``max_bytes`` from a host-side ``$stream`` handle."""
        return self.request("STREAM_READ", {"h": int(handle_id), "n": int(max_bytes)})

    def stream_close(self, handle_id: int) -> bool:
        """Idempotently close and release a host-side ``$stream`` handle."""
        return bool(self.request("STREAM_CLOSE", {"h": int(handle_id)}))

    def _register_or_resolve_future(self, raw: dict[str, Any]) -> SdkFuture[Any]:
        fid = int(raw["$fut"])
        fut: SdkFuture[Any] = SdkFuture(fid, self)
        if raw.get("done"):
            if raw.get("ok"):
                fut._complete_ok(raw.get("v"))
            else:
                fut._complete_err(raw.get("err") or {})
            return fut
        early: dict[str, Any] | None = None
        with self._future_lock:
            early = self._early_future_results.pop(fid, None)
            if early is None:
                self._futures[fid] = fut
        if early is not None:
            if early.get("ok"):
                fut._complete_ok(early.get("v"))
            else:
                fut._complete_err(early.get("err") or {})
        return fut

    def _handle_future_done_frame(self, frame: dict[str, Any]) -> None:
        fid = int(frame["h"])
        with self._future_lock:
            fut = self._futures.pop(fid, None)
            if fut is None:
                self._early_future_results[fid] = frame
                return
        if frame.get("ok"):
            fut._complete_ok(frame.get("v"))
        else:
            fut._complete_err(frame.get("err") or {})

    def to_wire(self, val: Any) -> Any:
        """Convert a Python SDK value into its Bridge Protocol v2 wire representation."""
        if isinstance(val, _WireValue):
            return val.value
        if isinstance(val, _WireClassRef):
            return {"$cls": val.class_name}
        if isinstance(val, _HostPathStr):
            owner_conn = val._host_path_conn_ref()
            if owner_conn is self and not getattr(self, "_closed", False):
                return {"$p": val._host_path_token}
            return str(val)
        if val is None or isinstance(val, (bool, int, float, str, bytes, bytearray)):
            return bytes(val) if isinstance(val, bytearray) else val
        if isinstance(val, Path):
            return str(val)
        if isinstance(val, SdkEnum):
            return {"$e": val.enum_type, "v": val.name}
        if isinstance(val, SdkRecord) and is_dataclass(val):
            fmap = {f.name: self.to_wire(getattr(val, f.name)) for f in fields(val)}
            return {"$r": val.__turboism_type__, "f": fmap}
        if _is_handle_proxy(val):
            if val._is_uncommitted_tx_handle():
                return {"$tx_ref": val._tx_ref}
            return {"$h": val._handle_id, "$t": val.__turboism_type__}
        if isinstance(val, SdkFuture):
            return {"$h": val._handle_id, "$t": "java.util.concurrent.CompletionStage"}
        if isinstance(val, SdkInputStream):
            return {"$stream": val._handle_id}
        if isinstance(val, BaseException):
            err_env: dict[str, Any] = {
                "$err": getattr(val, "java_type", "") or type(val).__name__,
                "msg": str(val),
                "pyType": type(val).__name__,
            }
            if isinstance(val, SdkException):
                err_env["code"] = val._error_code
            return err_env
        if isinstance(val, type) and hasattr(val, "__turboism_type__"):
            return {"$cls": val.__turboism_type__}
        if _np is not None and isinstance(val, _np.ndarray):
            arr = _np.ascontiguousarray(val)
            return {
                "$arr": arr.tobytes(),
                "dt": arr.dtype.str,
                "sh": list(arr.shape),
            }
        if isinstance(val, SharedArrayView):
            if val._snapshot is not None:
                return {
                    "$arr": val._snapshot,
                    "dt": val.dtype,
                    "sh": list(val.shape),
                }
            return {
                "$shm": val.path,
                "off": val.offset,
                "len": val.length,
                "dt": val.dtype,
                "sh": list(val.shape),
            }
        if callable(val):
            if isinstance(
                val,
                (
                    types.FunctionType,
                    types.MethodType,
                    types.BuiltinFunctionType,
                    types.BuiltinMethodType,
                    functools.partial,
                ),
            ):
                cid = self.register_callback(val)
                return {"$cb": cid}
            method_map = self._register_callback_object(val)
            if method_map:
                return {"$cbm": method_map}
            cid = self.register_callback(val)
            return {"$cb": cid}
        if isinstance(val, (list, tuple, set)):
            return [self.to_wire(x) for x in val]
        if isinstance(val, dict):
            all_plain_str_keys = all(
                isinstance(k, str) and k not in _RESERVED_WIRE_TAGS for k in val
            )
            if all_plain_str_keys:
                return {k: self.to_wire(v) for k, v in val.items()}
            return {"$map": [[self.to_wire(k), self.to_wire(v)] for k, v in val.items()]}
        method_map = self._register_callback_object(val)
        if method_map:
            return {"$cbm": method_map}
        raise TypeError(f"Cannot marshal value to SDK wire format: {val!r}")

    def from_wire(self, raw: Any) -> Any:
        """Convert a Bridge Protocol v2 wire value back into a Python SDK object or primitive."""
        if raw is None or isinstance(raw, (bool, int, float, str, bytes)):
            return raw
        if isinstance(raw, list):
            return [self.from_wire(x) for x in raw]
        if isinstance(raw, dict):
            if "$fut" in raw:
                return self._register_or_resolve_future(raw)
            if "$stream" in raw:
                sid = int(raw["$stream"])
                chunk_size = int(raw.get("chunkSize", DEFAULT_STREAM_CHUNK_BYTES))
                return SdkInputStream(sid, self, default_chunk_size=chunk_size)
            if "$map" in raw and isinstance(raw["$map"], list):
                out_map: dict[Any, Any] = {}
                for pair in raw["$map"]:
                    if isinstance(pair, list) and len(pair) == 2:
                        out_map[self.from_wire(pair[0])] = self.from_wire(pair[1])
                return out_map
            if "$err" in raw:
                raw_fields = raw.get("fields")
                decoded_fields = (
                    {str(k): self.from_wire(v) for k, v in raw_fields.items()}
                    if isinstance(raw_fields, dict)
                    else None
                )
                return _build_sdk_exception(
                    code=str(raw.get("code", "SDK_ERROR")),
                    msg=str(raw.get("msg", "")),
                    jtype=str(raw.get("$err", "java.lang.RuntimeException")),
                    fields=decoded_fields,
                )
            if "$h" in raw:
                hid = int(raw["$h"])
                tname = str(raw.get("$t", ""))
                with self._handle_lock:
                    existing = self._handle_proxies.get(hid)
                    if existing is not None:
                        return existing
                    cls = _GENERATED_CLASSES.get(tname)
                    if _is_handle_proxy_class(cls):
                        obj = cls.__new__(cls)
                        SdkObject.__init__(obj, hid, self)
                    else:
                        obj = SdkObject(hid, self)
                    self._handle_proxies[hid] = obj
                    return obj
            if "$e" in raw:
                etype = str(raw["$e"])
                ename = str(raw["v"])
                ecls = _GENERATED_CLASSES.get(etype)
                if ecls is not None:
                    raw_attr = ecls.__dict__.get(ename)
                    if raw_attr is not None:
                        return (
                            raw_attr._value
                            if isinstance(raw_attr, _SdkDeprecatedConstant)
                            else raw_attr
                        )
                    safe_ename = ename + "_"
                    raw_safe = ecls.__dict__.get(safe_ename)
                    if raw_safe is not None:
                        return (
                            raw_safe._value
                            if isinstance(raw_safe, _SdkDeprecatedConstant)
                            else raw_safe
                        )
                    if hasattr(ecls, ename):
                        return getattr(ecls, ename)
                    if hasattr(ecls, safe_ename):
                        return getattr(ecls, safe_ename)
                    if isinstance(ecls, type) and issubclass(ecls, SdkEnum):
                        return ecls(etype, ename)
                return SdkEnumValue(etype, ename)
            if "$r" in raw:
                rtype = str(raw["$r"])
                fmap = {k: self.from_wire(v) for k, v in (raw.get("f") or {}).items()}
                rcls = _GENERATED_CLASSES.get(rtype)
                if rcls is not None and is_dataclass(rcls):
                    allowed = {f.name for f in fields(rcls)}
                    filtered = {k: v for k, v in fmap.items() if k in allowed}
                    return rcls(**filtered)
                return fmap
            if "$shm" in raw:
                view = SharedArrayView(
                    path=str(raw["$shm"]),
                    offset=int(raw["off"]),
                    length=int(raw["len"]),
                    dtype=str(raw["dt"]),
                    shape=[int(d) for d in (raw.get("sh") or [])],
                    snapshot_immediately=(_np is None),
                )
                return view.as_numpy() if _np is not None else view
            if "$cls" in raw:
                cname = str(raw["$cls"])
                return _GENERATED_CLASSES.get(cname, cname)
            if "$p" in raw and isinstance(raw["$p"], str) and isinstance(raw.get("v"), str):
                return _HostPathStr(raw["v"], self, raw["$p"])
            return {self.from_wire(k): self.from_wire(v) for k, v in raw.items()}
        return raw

    def dispatch_loop(
        self,
        run_handler: Callable[[dict[str, Any]], None],
        plugin_handler: Callable[[dict[str, Any]], None] | None = None,
        cancel_handler: Callable[[str], None] | None = None,
        hello_ack_handler: Callable[[dict[str, Any]], None] | None = None,
    ) -> None:
        """Continuously read host frames and dispatch replies, callbacks, runs, and lifecycle events."""
        try:
            while True:
                frame = self.read_frame()
                if frame is None:
                    break
                ftype = frame.get("t")
                if ftype == "RES":
                    req_id = int(frame["id"])
                    with self._pending_lock:
                        entry = self._pending.pop(req_id, None)
                    if entry is not None:
                        evt, box, _eid = entry
                        box.append(frame)
                        evt.set()
                elif ftype == "HELLO_ACK":
                    self._set_capabilities(frame.get("capabilities"))
                    if hello_ack_handler is not None:
                        hello_ack_handler(frame)
                elif ftype == "RUN":
                    threading.Thread(target=run_handler, args=(frame,), daemon=True).start()
                elif ftype == "CANCEL":
                    exec_id = str(frame.get("execId") or "")
                    if exec_id:
                        self.cancel_pending_for_execution(exec_id)
                        if cancel_handler is not None:
                            cancel_handler(exec_id)
                elif (
                    ftype
                    in (
                        "PL_LOAD",
                        "PL_RUN_INIT",
                        "PL_INIT",
                        "PL_ENABLE",
                        "PL_DISABLE",
                        "PL_SHUTDOWN",
                    )
                    and plugin_handler is not None
                ):
                    threading.Thread(target=plugin_handler, args=(frame,), daemon=True).start()
                elif ftype == "CB":
                    self._dispatch_callback_frame(frame)
                elif ftype == "CB_RELEASE":
                    self._handle_callback_release_frame(frame)
                elif ftype == "FUT_DONE":
                    self._handle_future_done_frame(frame)
                elif ftype == "PING":
                    self.send_frame({"t": "PONG", "id": frame.get("id", 0)})
                elif ftype == "SHUTDOWN":
                    _SHM_CACHE.close_all()
                    self.send_frame({"t": "BYE"})
                    break
        finally:
            self._closed = True
            _SHM_CACHE.close_all()
            with self._pending_lock:
                waiters = list(self._pending.values())
                self._pending.clear()
            for evt, _box, _eid in waiters:
                evt.set()
            with self._future_lock:
                pending_futs = list(self._futures.values())
                self._futures.clear()
                self._early_future_results.clear()
            close_err = {
                "code": "BRIDGE_CLOSED",
                "msg": "Bridge connection closed while awaiting async future.",
                "type": "java.io.IOException",
            }
            for fut in pending_futs:
                fut._complete_err(close_err)
            self._shutdown_callback_executors()

    def _get_callback_pool_lock(self) -> threading.Lock:
        lock = getattr(self, "_callback_pool_lock", None)
        if lock is None:
            lock = threading.Lock()
            self._callback_pool_lock = lock
        return lock

    def _ensure_async_callback_pool_unlocked(self) -> ThreadPoolExecutor:
        pool = getattr(self, "_async_callback_pool", None)
        if pool is None:
            raw_workers = getattr(
                self, "_async_callback_max_workers", _DEFAULT_ASYNC_CALLBACK_WORKERS
            )
            max_workers = max(1, int(raw_workers))
            pool = ThreadPoolExecutor(
                max_workers=max_workers,
                thread_name_prefix="turboism-cb-async",
            )
            self._async_callback_pool = pool
        return pool

    def _ensure_sync_callback_pool_unlocked(self) -> ThreadPoolExecutor:
        pool = getattr(self, "_sync_callback_pool", None)
        if pool is None:
            raw_workers = getattr(
                self, "_sync_callback_max_workers", _DEFAULT_SYNC_CALLBACK_WORKERS
            )
            max_workers = max(1, int(raw_workers))
            pool = ThreadPoolExecutor(
                max_workers=max_workers,
                thread_name_prefix="turboism-cb-sync",
            )
            self._sync_callback_pool = pool
        return pool

    def _resolve_callback_owner_key(self, frame: dict[str, Any]) -> str:
        raw_owner = frame.get("owner")
        if isinstance(raw_owner, str) and raw_owner:
            return raw_owner
        raw_cb = frame.get("cb")
        cb_id = raw_cb if isinstance(raw_cb, int) and not isinstance(raw_cb, bool) else None
        if cb_id is not None:
            with self._cb_lock:
                callback_owners = getattr(self, "_callback_owners", None)
                owner_meta = (
                    callback_owners.get(cb_id) if isinstance(callback_owners, dict) else None
                )
            if owner_meta is not None and isinstance(owner_meta[0], str) and owner_meta[0]:
                return owner_meta[0]
            return f"__cb__:{cb_id}"
        return "__cb__:unknown"

    def _dispatch_callback_frame(self, frame: dict[str, Any]) -> None:
        if bool(frame.get("async", True)):
            self._dispatch_async_callback_frame(frame)
        else:
            self._dispatch_sync_callback_frame(frame)

    def _schedule_mailbox_unlocked(self, owner_key: str, mailbox: _OwnerCallbackMailbox) -> None:
        mailbox.scheduled = True
        try:
            pool = self._ensure_async_callback_pool_unlocked()
            pool.submit(self._drain_owner_mailbox, owner_key, mailbox)
        except RuntimeError:
            mailbox.scheduled = False
            mailbox.queue.clear()
            mailboxes = getattr(self, "_async_mailboxes", None)
            if isinstance(mailboxes, dict) and mailboxes.get(owner_key) is mailbox:
                mailboxes.pop(owner_key, None)

    def _resolve_callback_dispatch(
        self, frame: dict[str, Any]
    ) -> tuple[Any, str | None, str | None]:
        raw_cb = frame.get("cb")
        if not isinstance(raw_cb, int) or isinstance(raw_cb, bool):
            return None, None, None
        cb_id = int(raw_cb)
        owner_id = frame.get("owner")
        with self._cb_lock:
            target = self._callbacks.get(cb_id)
            callback_owners = getattr(self, "_callback_owners", None)
            owner_meta = callback_owners.get(cb_id) if isinstance(callback_owners, dict) else None
            resolved_owner = (
                str(owner_id)
                if isinstance(owner_id, str) and owner_id
                else (owner_meta[0] if owner_meta is not None else None)
            )
            active_phases = getattr(self, "_owner_active_phase", None)
            active_phase = (
                active_phases.get(resolved_owner)
                if resolved_owner is not None and isinstance(active_phases, dict)
                else None
            )
            resolved_phase = (
                active_phase
                if active_phase is not None
                else (owner_meta[1] if owner_meta is not None else None)
            )
        return target, resolved_owner, resolved_phase

    def _dispatch_async_callback_frame(self, frame: dict[str, Any]) -> None:
        owner_key = self._resolve_callback_owner_key(frame)
        resolved = self._resolve_callback_dispatch(frame)
        pool_lock = self._get_callback_pool_lock()
        dropped = False
        capacity = max(
            1,
            int(getattr(self, "_async_mailbox_capacity", _DEFAULT_ASYNC_MAILBOX_CAPACITY)),
        )
        with pool_lock:
            if getattr(self, "_closed", False):
                return
            mailboxes = getattr(self, "_async_mailboxes", None)
            if not isinstance(mailboxes, dict):
                mailboxes = {}
                self._async_mailboxes = mailboxes
            mailbox = mailboxes.get(owner_key)
            if mailbox is None:
                mailbox = _OwnerCallbackMailbox(owner_key)
                mailboxes[owner_key] = mailbox
            if len(mailbox.queue) >= capacity:
                dropped = True
            else:
                mailbox.queue.append((frame, resolved))
                if not mailbox.scheduled:
                    self._schedule_mailbox_unlocked(owner_key, mailbox)
        if dropped:
            raw_cb = frame.get("cb")
            cb_id = int(raw_cb) if isinstance(raw_cb, int) and not isinstance(raw_cb, bool) else -1
            raw_evt = frame.get("evt")
            event_type = raw_evt if isinstance(raw_evt, str) and raw_evt else None
            raw_route_id = frame.get("routeId")
            route_id = (
                int(raw_route_id)
                if isinstance(raw_route_id, int)
                and not isinstance(raw_route_id, bool)
                and raw_route_id > 0
                else 0
            )
            drop_msg = (
                f"Async callback mailbox for owner {owner_key!r} exceeded capacity "
                f"({capacity}); dropped frame for callback {cb_id}"
            )
            with contextlib.suppress(Exception):
                if sys.__stderr__ is not None:
                    print(drop_msg, file=sys.__stderr__)
                    sys.__stderr__.flush()
            if event_type is not None:
                self._send_callback_diagnostic(
                    cb_id=cb_id,
                    owner_id=frame.get("owner") or owner_key,
                    ctx_handle=frame.get("ctx"),
                    method_name=frame.get("m"),
                    event_type=event_type,
                    status="failed",
                    elapsed_ns=0,
                    err_type="CallbackMailboxOverflow",
                    msg=drop_msg,
                    route_id=route_id,
                )

    def _drain_owner_mailbox(self, owner_key: str, mailbox: _OwnerCallbackMailbox) -> None:
        pool_lock = self._get_callback_pool_lock()
        try:
            while True:
                with pool_lock:
                    mailboxes = getattr(self, "_async_mailboxes", None)
                    if getattr(self, "_closed", False):
                        mailbox.queue.clear()
                        mailbox.scheduled = False
                        if isinstance(mailboxes, dict) and mailboxes.get(owner_key) is mailbox:
                            mailboxes.pop(owner_key, None)
                        return
                    if not mailbox.queue:
                        mailbox.scheduled = False
                        if isinstance(mailboxes, dict) and mailboxes.get(owner_key) is mailbox:
                            mailboxes.pop(owner_key, None)
                        return
                    queued_item = mailbox.queue.popleft()
                if isinstance(queued_item, tuple):
                    frame, resolved = queued_item
                else:
                    frame, resolved = queued_item, None
                self._handle_callback_frame(frame, resolved=resolved)
        except BaseException:  # noqa: BLE001
            with pool_lock:
                mailboxes = getattr(self, "_async_mailboxes", None)
                mailbox.scheduled = False
                if not mailbox.queue or getattr(self, "_closed", False):
                    mailbox.queue.clear()
                    if isinstance(mailboxes, dict) and mailboxes.get(owner_key) is mailbox:
                        mailboxes.pop(owner_key, None)
                else:
                    self._schedule_mailbox_unlocked(owner_key, mailbox)

    def _send_sync_callback_error(self, req_id: Any, msg: str) -> None:
        if req_id is None:
            return
        with contextlib.suppress(Exception):
            self.send_frame(
                {
                    "t": "CBR",
                    "id": req_id,
                    "ok": False,
                    "msg": msg,
                }
            )

    def _dispatch_sync_callback_frame(self, frame: dict[str, Any]) -> None:
        req_id = frame.get("id")
        resolved = self._resolve_callback_dispatch(frame)
        pool_lock = self._get_callback_pool_lock()
        max_in_flight = max(
            1,
            int(
                getattr(self, "_sync_callback_max_in_flight", _DEFAULT_SYNC_CALLBACK_MAX_IN_FLIGHT)
            ),
        )
        reject_msg: str | None = None
        with pool_lock:
            if getattr(self, "_closed", False):
                reject_msg = "Bridge connection closed while dispatching sync callback"
            else:
                in_flight = int(getattr(self, "_sync_callbacks_in_flight", 0))
                if in_flight >= max_in_flight:
                    reject_msg = f"Sync callback pool capacity exceeded ({max_in_flight} in-flight)"
                else:
                    self._sync_callbacks_in_flight = in_flight + 1
                    try:
                        pool = self._ensure_sync_callback_pool_unlocked()
                        pool.submit(self._run_sync_callback_frame, frame, resolved)
                    except RuntimeError:
                        self._sync_callbacks_in_flight = max(
                            0, int(getattr(self, "_sync_callbacks_in_flight", 1)) - 1
                        )
                        reject_msg = "Sync callback pool is shut down"
        if reject_msg is not None:
            self._send_sync_callback_error(req_id, reject_msg)

    def _run_sync_callback_frame(
        self,
        frame: dict[str, Any],
        resolved: tuple[Any, str | None, str | None] | None = None,
    ) -> None:
        pool_lock = self._get_callback_pool_lock()
        try:
            self._handle_callback_frame(frame, resolved=resolved)
        finally:
            with pool_lock:
                self._sync_callbacks_in_flight = max(
                    0, int(getattr(self, "_sync_callbacks_in_flight", 1)) - 1
                )

    def _shutdown_callback_executors(self) -> None:
        with self._cb_lock:
            slow_routes = getattr(self, "_slow_routes", None)
            if isinstance(slow_routes, set):
                slow_routes.clear()
            cb_routes = getattr(self, "_callback_routes", None)
            if isinstance(cb_routes, dict):
                cb_routes.clear()
        pool_lock = self._get_callback_pool_lock()
        with pool_lock:
            mailboxes = getattr(self, "_async_mailboxes", None)
            if isinstance(mailboxes, dict):
                for mailbox in mailboxes.values():
                    mailbox.queue.clear()
                    mailbox.scheduled = False
                mailboxes.clear()
            async_pool = getattr(self, "_async_callback_pool", None)
            self._async_callback_pool = None
            sync_pool = getattr(self, "_sync_callback_pool", None)
            self._sync_callback_pool = None
            self._sync_callbacks_in_flight = 0
        if async_pool is not None:
            with contextlib.suppress(Exception):
                async_pool.shutdown(wait=False, cancel_futures=True)
        if sync_pool is not None:
            with contextlib.suppress(Exception):
                sync_pool.shutdown(wait=False, cancel_futures=True)

    def _handle_callback_release_frame(self, frame: dict[str, Any]) -> None:
        raw_owner = frame.get("owner")
        frame_owner = raw_owner if isinstance(raw_owner, str) and raw_owner else None
        raw_cbs = frame.get("cbs")
        if isinstance(raw_cbs, list):
            self._release_callbacks(raw_cbs, expected_owner=frame_owner, enforce_owner=True)
        raw_cb = frame.get("cb")
        if isinstance(raw_cb, int) and not isinstance(raw_cb, bool):
            self._release_callback(raw_cb, expected_owner=frame_owner, enforce_owner=True)
        raw_phase = frame.get("phase")
        if isinstance(raw_phase, str) and raw_phase and frame_owner is not None:
            self.release_owner_phase_callbacks(frame_owner, raw_phase)

    def _handle_callback_frame(
        self,
        frame: dict[str, Any],
        resolved: tuple[Any, str | None, str | None] | None = None,
    ) -> None:
        cb_id = int(frame["cb"])
        req_id = frame.get("id")
        method_name = frame.get("m")
        one_way = bool(frame.get("async", True))
        ctx_handle = frame.get("ctx")
        owner_id = frame.get("owner")
        raw_evt = frame.get("evt")
        event_type = raw_evt if isinstance(raw_evt, str) and raw_evt else None
        raw_route_id = frame.get("routeId")
        route_id = (
            int(raw_route_id)
            if isinstance(raw_route_id, int)
            and not isinstance(raw_route_id, bool)
            and raw_route_id > 0
            else 0
        )
        raw_slow_ns = frame.get("slowNs")
        slow_threshold_ns = (
            int(raw_slow_ns)
            if isinstance(raw_slow_ns, int)
            and not isinstance(raw_slow_ns, bool)
            and raw_slow_ns > 0
            else 0
        )
        if resolved is not None:
            target, resolved_owner, resolved_phase = resolved
        else:
            target, resolved_owner, resolved_phase = self._resolve_callback_dispatch(frame)
        if target is None:
            if not one_way and req_id is not None:
                self.send_frame(
                    {
                        "t": "CBR",
                        "id": req_id,
                        "ok": False,
                        "msg": f"Unknown callback {cb_id}",
                    }
                )
            return
        fn: Callable[..., Any] | None
        if callable(target):
            fn = target
        elif isinstance(method_name, str) and method_name:
            snake_name = _camel_to_snake(method_name)
            candidate = getattr(target, snake_name, None)
            if not callable(candidate):
                candidate = getattr(target, method_name, None)
            fn = candidate if callable(candidate) else None
        else:
            fn = None
        if fn is None:
            if not one_way and req_id is not None:
                self.send_frame(
                    {
                        "t": "CBR",
                        "id": req_id,
                        "ok": False,
                        "msg": f"Callback {cb_id} does not implement method {method_name!r}",
                    }
                )
            return
        prev_owner = getattr(_THREAD_STATE, "owner_id", None)
        prev_phase = getattr(_THREAD_STATE, "callback_phase", None)
        prev_context = getattr(_THREAD_STATE, "context", None)
        _THREAD_STATE.connection = self
        _THREAD_STATE.exec_id = None
        _THREAD_STATE.owner_id = resolved_owner
        _THREAD_STATE.callback_phase = resolved_phase
        if ctx_handle is not None:
            _THREAD_STATE.context = self.from_wire(
                {"$h": int(ctx_handle), "$t": "dev.turboism.sdk.plugin.PluginContext"}
            )
        sync_cb_stack = getattr(_THREAD_STATE, "sync_callback_stack", None)
        if not isinstance(sync_cb_stack, list):
            sync_cb_stack = []
            _THREAD_STATE.sync_callback_stack = sync_cb_stack
        pushed_sync_cb = not one_way and isinstance(req_id, int) and not isinstance(req_id, bool)
        if pushed_sync_cb:
            assert isinstance(req_id, int)
            sync_cb_stack.append(int(req_id))
        started_ns = time.perf_counter_ns() if one_way else 0
        try:
            args = [self.from_wire(a) for a in (frame.get("a") or [])]
            res = fn(*args)
            if inspect.iscoroutine(res):
                res.close()
                fn_label = (
                    getattr(fn, "__qualname__", None) or getattr(fn, "__name__", None) or repr(fn)
                )
                raise TypeError(
                    f"Callback {cb_id} ({fn_label}) returned a coroutine object; "
                    "async callbacks are not supported"
                )
            if inspect.isawaitable(res):
                fn_label = (
                    getattr(fn, "__qualname__", None) or getattr(fn, "__name__", None) or repr(fn)
                )
                raise TypeError(
                    f"Callback {cb_id} ({fn_label}) returned an awaitable object; "
                    "async callbacks are not supported"
                )
            if not one_way and req_id is not None:
                self.send_frame({"t": "CBR", "id": req_id, "ok": True, "v": self.to_wire(res)})
            elif one_way and event_type is not None and slow_threshold_ns > 0:
                elapsed_ns = time.perf_counter_ns() - started_ns
                if elapsed_ns >= slow_threshold_ns:
                    if route_id > 0:
                        with self._cb_lock:
                            if cb_id in self._callbacks:
                                slow_routes = getattr(self, "_slow_routes", None)
                                if slow_routes is None:
                                    slow_routes = set()
                                    self._slow_routes = slow_routes
                                slow_routes.add(route_id)
                                cb_routes = getattr(self, "_callback_routes", None)
                                if cb_routes is None:
                                    cb_routes = {}
                                    self._callback_routes = cb_routes
                                cb_routes.setdefault(cb_id, set()).add(route_id)
                    self._send_callback_diagnostic(
                        cb_id=cb_id,
                        owner_id=owner_id,
                        ctx_handle=ctx_handle,
                        method_name=method_name,
                        event_type=event_type,
                        status="slow",
                        elapsed_ns=elapsed_ns,
                        route_id=route_id,
                    )
                elif route_id > 0:
                    with self._cb_lock:
                        slow_routes = getattr(self, "_slow_routes", None)
                        had_slow_streak = slow_routes is not None and route_id in slow_routes
                        if had_slow_streak:
                            assert slow_routes is not None
                            slow_routes.discard(route_id)
                            cb_routes = getattr(self, "_callback_routes", None)
                            if isinstance(cb_routes, dict):
                                routes_for_cb = cb_routes.get(cb_id)
                                if routes_for_cb is not None:
                                    routes_for_cb.discard(route_id)
                                    if not routes_for_cb:
                                        cb_routes.pop(cb_id, None)
                    if had_slow_streak:
                        self._send_callback_diagnostic(
                            cb_id=cb_id,
                            owner_id=owner_id,
                            ctx_handle=ctx_handle,
                            method_name=method_name,
                            event_type=event_type,
                            status="ok",
                            elapsed_ns=elapsed_ns,
                            route_id=route_id,
                        )
        except BaseException as exc:  # noqa: BLE001
            if not one_way and req_id is not None:
                self._send_sync_callback_error(req_id, f"{type(exc).__name__}: {exc}")
            else:
                elapsed_ns = time.perf_counter_ns() - started_ns
                if sys.__stderr__ is not None:
                    traceback.print_exc(file=sys.__stderr__)
                    sys.__stderr__.flush()
                if event_type is not None:
                    self._send_callback_diagnostic(
                        cb_id=cb_id,
                        owner_id=owner_id,
                        ctx_handle=ctx_handle,
                        method_name=method_name,
                        event_type=event_type,
                        status="failed",
                        elapsed_ns=elapsed_ns,
                        err_type=type(exc).__name__,
                        msg=f"{type(exc).__name__}: {exc}",
                        route_id=route_id,
                    )
        finally:
            if pushed_sync_cb:
                sync_cb_stack.pop()
            _THREAD_STATE.owner_id = prev_owner
            _THREAD_STATE.callback_phase = prev_phase
            _THREAD_STATE.context = prev_context

    def _send_callback_diagnostic(
        self,
        *,
        cb_id: int,
        owner_id: Any,
        ctx_handle: Any,
        method_name: Any,
        event_type: str,
        status: str,
        elapsed_ns: int,
        err_type: str | None = None,
        msg: str | None = None,
        route_id: int = 0,
    ) -> None:
        diag_frame: dict[str, Any] = {
            "t": "CB_DIAG",
            "cb": cb_id,
            "evt": event_type,
            "status": status,
            "elapsedNs": max(0, int(elapsed_ns)),
        }
        if route_id > 0:
            diag_frame["routeId"] = int(route_id)
        if isinstance(owner_id, str) and owner_id:
            diag_frame["owner"] = owner_id
        if ctx_handle is not None:
            diag_frame["ctx"] = int(ctx_handle)
        if isinstance(method_name, str) and method_name:
            diag_frame["m"] = method_name
        if err_type:
            diag_frame["errType"] = err_type
        if msg:
            diag_frame["msg"] = msg
        try:
            self.send_frame(diag_frame)
        except Exception:  # noqa: BLE001
            # Diagnostic telemetry must never crash the callback worker thread.
            pass
