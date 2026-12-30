"""Multiplexed full-duplex MessagePack BridgeConnection and frame transport facade."""

from __future__ import annotations

import io
import threading
import weakref
from collections.abc import Callable, Iterable
from concurrent.futures import ThreadPoolExecutor
from typing import Any

from ._runtime_handles import (
    SdkException,
    SdkObject,
    _build_sdk_exception,
    _is_handle_proxy,
)
from ._runtime_state import (
    _DEFAULT_ASYNC_CALLBACK_WORKERS,
    _DEFAULT_ASYNC_MAILBOX_CAPACITY,
    _DEFAULT_SYNC_CALLBACK_MAX_IN_FLIGHT,
    _DEFAULT_SYNC_CALLBACK_WORKERS,
    _THREAD_STATE,
)
from ._runtime_streams_tx import (
    _SHM_CACHE,
    SdkFuture,
)
from ._runtime_transport_callbacks import (
    _clear_owner_phase,
    _dispatch_callback_frame,
    _ensure_async_callback_pool_unlocked,
    _ensure_sync_callback_pool_unlocked,
    _handle_callback_frame,
    _handle_callback_release_frame,
    _OwnerCallbackMailbox,
    _register_callback,
    _register_callback_object,
    _release_callback,
    _release_callbacks,
    _release_owner_callbacks,
    _release_owner_phase_callbacks,
    _set_owner_phase,
    _shutdown_callback_executors,
)
from ._runtime_transport_codec import _from_wire, _to_wire
from ._runtime_wire import (
    _MAX_REUSABLE_SEND_BUF_BYTES,
    _PACK_INTO_U32,
    _UNPACK_U32,
    MAX_FRAME_BYTES,
    _pack,
    msgpack_decode,
)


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

    def to_wire(self, val: Any) -> Any:
        """Convert a Python SDK value into its Bridge Protocol v2 wire representation."""
        return _to_wire(self, val)

    def from_wire(self, raw: Any) -> Any:
        """Convert a Bridge Protocol v2 wire value back into a Python SDK object or primitive."""
        return _from_wire(self, raw)

    def register_callback(
        self, fn: Any, owner_id: str | None = None, phase: str | None = None
    ) -> int:
        """Register a Python callable as a host-invokable callback and return its numeric ID."""
        return _register_callback(self, fn, owner_id=owner_id, phase=phase)

    def _set_owner_phase(self, owner_id: str | None, phase: str | None) -> None:
        _set_owner_phase(self, owner_id, phase)

    def _clear_owner_phase(self, owner_id: str | None) -> None:
        _clear_owner_phase(self, owner_id)

    def _release_callback(
        self,
        callback_id: int,
        *,
        expected_owner: str | None = None,
        enforce_owner: bool = False,
    ) -> bool:
        return _release_callback(
            self, callback_id, expected_owner=expected_owner, enforce_owner=enforce_owner
        )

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
        return _release_callbacks(
            self, callback_ids, expected_owner=expected_owner, enforce_owner=enforce_owner
        )

    def release_callbacks(self, callback_ids: Iterable[int]) -> int:
        """Idempotently unregister multiple callback IDs and return the number removed."""
        return self._release_callbacks(callback_ids)

    def release_owner_phase_callbacks(self, owner_id: str | None, phase: str | None) -> int:
        """Unregister all callbacks owned by ``(owner_id, phase)`` and return the number removed."""
        return _release_owner_phase_callbacks(self, owner_id, phase)

    def release_owner_callbacks(self, owner_id: str | None) -> int:
        """Unregister all callbacks owned by ``owner_id`` and return the number removed."""
        return _release_owner_callbacks(self, owner_id)

    def _register_callback_object(self, val: Any) -> dict[str, int]:
        return _register_callback_object(self, val)

    def _ensure_async_callback_pool_unlocked(self) -> ThreadPoolExecutor:
        return _ensure_async_callback_pool_unlocked(self)

    def _ensure_sync_callback_pool_unlocked(self) -> ThreadPoolExecutor:
        return _ensure_sync_callback_pool_unlocked(self)

    def _dispatch_callback_frame(self, frame: dict[str, Any]) -> None:
        _dispatch_callback_frame(self, frame)

    def _shutdown_callback_executors(self) -> None:
        _shutdown_callback_executors(self)

    def _handle_callback_release_frame(self, frame: dict[str, Any]) -> None:
        _handle_callback_release_frame(self, frame)

    def _handle_callback_frame(
        self,
        frame: dict[str, Any],
        resolved: tuple[Any, str | None, str | None] | None = None,
    ) -> None:
        _handle_callback_frame(self, frame, resolved=resolved)
