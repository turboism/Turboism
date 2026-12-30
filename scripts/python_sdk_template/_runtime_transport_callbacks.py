"""Callback registry, owner mailbox dispatch, and telemetry helpers for ``BridgeConnection``."""

from __future__ import annotations

import contextlib
import inspect
import sys
import threading
import time
import traceback
from collections import deque
from collections.abc import Callable, Iterable
from concurrent.futures import ThreadPoolExecutor
from typing import TYPE_CHECKING, Any

from ._runtime_events import (
    _camel_to_snake,
    _is_user_defined_member,
    _snake_to_camel,
)
from ._runtime_state import (
    _DEFAULT_ASYNC_CALLBACK_WORKERS,
    _DEFAULT_ASYNC_MAILBOX_CAPACITY,
    _DEFAULT_SYNC_CALLBACK_MAX_IN_FLIGHT,
    _DEFAULT_SYNC_CALLBACK_WORKERS,
    _THREAD_STATE,
)

if TYPE_CHECKING:
    from ._runtime_transport import BridgeConnection


class _OwnerCallbackMailbox:
    """Event-driven FIFO queue for one owner's asynchronous callback frames."""

    __slots__ = ("owner_key", "queue", "scheduled")

    def __init__(self, owner_key: str) -> None:
        self.owner_key = owner_key
        self.queue: deque[tuple[dict[str, Any], tuple[Any, str | None, str | None]]] = deque()
        self.scheduled = False


def _register_callback(
    conn: BridgeConnection,
    fn: Any,
    owner_id: str | None = None,
    phase: str | None = None,
) -> int:
    """Register a Python callable as a host-invokable callback and return its numeric ID."""
    resolved_owner = owner_id if owner_id is not None else getattr(_THREAD_STATE, "owner_id", None)
    raw_phase = phase if phase is not None else getattr(_THREAD_STATE, "callback_phase", None)
    resolved_phase = raw_phase if isinstance(raw_phase, str) and raw_phase else None
    with conn._cb_lock:
        cid = conn._next_cb_id
        conn._next_cb_id += 1
        conn._callbacks[cid] = fn
        if isinstance(resolved_owner, str) and resolved_owner:
            conn._owner_callbacks.setdefault(resolved_owner, set()).add(cid)
            conn._callback_owners[cid] = (resolved_owner, resolved_phase)
            if resolved_phase is not None:
                conn._owner_phase_callbacks.setdefault((resolved_owner, resolved_phase), set()).add(
                    cid
                )
    sink = getattr(_THREAD_STATE, "call_cb_sink", None)
    if isinstance(sink, list):
        sink.append(cid)
    return cid


def _set_owner_phase(conn: BridgeConnection, owner_id: str | None, phase: str | None) -> None:
    if not owner_id:
        return
    with conn._cb_lock:
        active_phases = getattr(conn, "_owner_active_phase", None)
        if active_phases is None:
            active_phases = {}
            conn._owner_active_phase = active_phases
        if isinstance(phase, str) and phase:
            active_phases[owner_id] = phase
        else:
            active_phases.pop(owner_id, None)


def _clear_owner_phase(conn: BridgeConnection, owner_id: str | None) -> None:
    if not owner_id:
        return
    with conn._cb_lock:
        active_phases = getattr(conn, "_owner_active_phase", None)
        if isinstance(active_phases, dict):
            active_phases.pop(owner_id, None)


def _clear_callback_slow_routes_unlocked(conn: BridgeConnection, cid: int) -> None:
    cb_routes = getattr(conn, "_callback_routes", None)
    if not isinstance(cb_routes, dict):
        return
    routes = cb_routes.pop(cid, None)
    if not routes:
        return
    slow_routes = getattr(conn, "_slow_routes", None)
    if not isinstance(slow_routes, set):
        return
    for route_id in routes:
        if not any(route_id in other_routes for other_routes in cb_routes.values()):
            slow_routes.discard(route_id)


def _prune_idle_owner_mailbox(conn: BridgeConnection, owner_id: str | None) -> None:
    if not owner_id:
        return
    pool_lock = getattr(conn, "_callback_pool_lock", None)
    mailboxes = getattr(conn, "_async_mailboxes", None)
    if pool_lock is None or not isinstance(mailboxes, dict):
        return
    with pool_lock:
        mailbox = mailboxes.get(owner_id)
        if mailbox is not None and not mailbox.scheduled and not mailbox.queue:
            mailboxes.pop(owner_id, None)


def _release_callback_unlocked(
    conn: BridgeConnection,
    cid: int,
    *,
    expected_owner: str | None = None,
    enforce_owner: bool = False,
) -> bool:
    if enforce_owner:
        owner_meta = conn._callback_owners.get(cid)
        actual_owner = owner_meta[0] if owner_meta is not None else None
        if actual_owner != expected_owner:
            return False
    removed = conn._callbacks.pop(cid, None) is not None
    _clear_callback_slow_routes_unlocked(conn, cid)
    owner_meta = conn._callback_owners.pop(cid, None)
    if owner_meta is not None:
        owner_id, phase = owner_meta
        owner_set = conn._owner_callbacks.get(owner_id)
        if owner_set is not None:
            owner_set.discard(cid)
            if not owner_set:
                conn._owner_callbacks.pop(owner_id, None)
        if phase is not None:
            phase_key = (owner_id, phase)
            phase_set = conn._owner_phase_callbacks.get(phase_key)
            if phase_set is not None:
                phase_set.discard(cid)
                if not phase_set:
                    conn._owner_phase_callbacks.pop(phase_key, None)
    return removed


def _release_callback(
    conn: BridgeConnection,
    callback_id: int,
    *,
    expected_owner: str | None = None,
    enforce_owner: bool = False,
) -> bool:
    cid = int(callback_id)
    empty_owner: str | None = None
    with conn._cb_lock:
        owner_meta = conn._callback_owners.get(cid)
        removed = _release_callback_unlocked(
            conn, cid, expected_owner=expected_owner, enforce_owner=enforce_owner
        )
        if removed and owner_meta is not None and owner_meta[0] not in conn._owner_callbacks:
            empty_owner = owner_meta[0]
    if empty_owner is not None:
        _prune_idle_owner_mailbox(conn, empty_owner)
    return removed


def _release_callbacks(
    conn: BridgeConnection,
    callback_ids: Iterable[int],
    *,
    expected_owner: str | None = None,
    enforce_owner: bool = False,
) -> int:
    removed = 0
    candidate_owners: set[str] = set()
    empty_owners: list[str] = []
    with conn._cb_lock:
        for raw_id in callback_ids:
            if isinstance(raw_id, int) and not isinstance(raw_id, bool):
                owner_meta = conn._callback_owners.get(raw_id)
                if _release_callback_unlocked(
                    conn, raw_id, expected_owner=expected_owner, enforce_owner=enforce_owner
                ):
                    removed += 1
                    if owner_meta is not None:
                        candidate_owners.add(owner_meta[0])
        for owner_id in candidate_owners:
            if owner_id not in conn._owner_callbacks:
                empty_owners.append(owner_id)
    for owner_id in empty_owners:
        _prune_idle_owner_mailbox(conn, owner_id)
    return removed


def _release_owner_phase_callbacks(
    conn: BridgeConnection, owner_id: str | None, phase: str | None
) -> int:
    if not owner_id or not phase:
        return 0
    owner_empty = False
    with conn._cb_lock:
        cids = conn._owner_phase_callbacks.pop((owner_id, phase), None)
        if not cids:
            return 0
        owner_set = conn._owner_callbacks.get(owner_id)
        for cid in cids:
            conn._callbacks.pop(cid, None)
            conn._callback_owners.pop(cid, None)
            _clear_callback_slow_routes_unlocked(conn, cid)
            if owner_set is not None:
                owner_set.discard(cid)
        if owner_set is not None and not owner_set:
            conn._owner_callbacks.pop(owner_id, None)
            owner_empty = True
        count = len(cids)
    if owner_empty:
        _prune_idle_owner_mailbox(conn, owner_id)
    return count


def _release_owner_callbacks(conn: BridgeConnection, owner_id: str | None) -> int:
    if not owner_id:
        return 0
    with conn._cb_lock:
        cids = conn._owner_callbacks.pop(owner_id, None)
        phase_keys = [key for key in conn._owner_phase_callbacks if key[0] == owner_id]
        for key in phase_keys:
            conn._owner_phase_callbacks.pop(key, None)
        if not cids:
            count = 0
        else:
            for cid in cids:
                conn._callbacks.pop(cid, None)
                conn._callback_owners.pop(cid, None)
                _clear_callback_slow_routes_unlocked(conn, cid)
            count = len(cids)
    _prune_idle_owner_mailbox(conn, owner_id)
    return count


def _register_callback_object(conn: BridgeConnection, val: Any) -> dict[str, int]:
    method_map: dict[str, int] = {}
    for attr_name in dir(val):
        if attr_name.startswith("_"):
            continue
        if not _is_user_defined_member(val, attr_name):
            continue
        member = getattr(val, attr_name, None)
        if not callable(member):
            continue
        cid = conn.register_callback(member)
        method_map[attr_name] = cid
        if "_" in attr_name:
            camel = _snake_to_camel(attr_name)
            if camel != attr_name and camel not in method_map:
                method_map[camel] = cid
    return method_map


def _get_callback_pool_lock(conn: BridgeConnection) -> threading.Lock:
    lock = getattr(conn, "_callback_pool_lock", None)
    if lock is None:
        lock = threading.Lock()
        conn._callback_pool_lock = lock
    return lock


def _ensure_async_callback_pool_unlocked(conn: BridgeConnection) -> ThreadPoolExecutor:
    pool = getattr(conn, "_async_callback_pool", None)
    if pool is None:
        raw_workers = getattr(conn, "_async_callback_max_workers", _DEFAULT_ASYNC_CALLBACK_WORKERS)
        max_workers = max(1, int(raw_workers))
        pool = ThreadPoolExecutor(
            max_workers=max_workers,
            thread_name_prefix="turboism-cb-async",
        )
        conn._async_callback_pool = pool
    return pool


def _ensure_sync_callback_pool_unlocked(conn: BridgeConnection) -> ThreadPoolExecutor:
    pool = getattr(conn, "_sync_callback_pool", None)
    if pool is None:
        raw_workers = getattr(conn, "_sync_callback_max_workers", _DEFAULT_SYNC_CALLBACK_WORKERS)
        max_workers = max(1, int(raw_workers))
        pool = ThreadPoolExecutor(
            max_workers=max_workers,
            thread_name_prefix="turboism-cb-sync",
        )
        conn._sync_callback_pool = pool
    return pool


def _resolve_callback_owner_key(conn: BridgeConnection, frame: dict[str, Any]) -> str:
    raw_owner = frame.get("owner")
    if isinstance(raw_owner, str) and raw_owner:
        return raw_owner
    raw_cb = frame.get("cb")
    cb_id = raw_cb if isinstance(raw_cb, int) and not isinstance(raw_cb, bool) else None
    if cb_id is not None:
        with conn._cb_lock:
            callback_owners = getattr(conn, "_callback_owners", None)
            owner_meta = callback_owners.get(cb_id) if isinstance(callback_owners, dict) else None
        if owner_meta is not None and isinstance(owner_meta[0], str) and owner_meta[0]:
            return owner_meta[0]
        return f"__cb__:{cb_id}"
    return "__cb__:unknown"


def _dispatch_callback_frame(conn: BridgeConnection, frame: dict[str, Any]) -> None:
    if bool(frame.get("async", True)):
        _dispatch_async_callback_frame(conn, frame)
    else:
        _dispatch_sync_callback_frame(conn, frame)


def _schedule_mailbox_unlocked(
    conn: BridgeConnection, owner_key: str, mailbox: _OwnerCallbackMailbox
) -> None:
    mailbox.scheduled = True
    try:
        pool = conn._ensure_async_callback_pool_unlocked()
        pool.submit(_drain_owner_mailbox, conn, owner_key, mailbox)
    except RuntimeError:
        mailbox.scheduled = False
        mailbox.queue.clear()
        mailboxes = getattr(conn, "_async_mailboxes", None)
        if isinstance(mailboxes, dict) and mailboxes.get(owner_key) is mailbox:
            mailboxes.pop(owner_key, None)


def _resolve_callback_dispatch(
    conn: BridgeConnection, frame: dict[str, Any]
) -> tuple[Any, str | None, str | None]:
    raw_cb = frame.get("cb")
    if not isinstance(raw_cb, int) or isinstance(raw_cb, bool):
        return None, None, None
    cb_id = int(raw_cb)
    owner_id = frame.get("owner")
    with conn._cb_lock:
        target = conn._callbacks.get(cb_id)
        callback_owners = getattr(conn, "_callback_owners", None)
        owner_meta = callback_owners.get(cb_id) if isinstance(callback_owners, dict) else None
        resolved_owner = (
            str(owner_id)
            if isinstance(owner_id, str) and owner_id
            else (owner_meta[0] if owner_meta is not None else None)
        )
        active_phases = getattr(conn, "_owner_active_phase", None)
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


def _dispatch_async_callback_frame(conn: BridgeConnection, frame: dict[str, Any]) -> None:
    owner_key = _resolve_callback_owner_key(conn, frame)
    resolved = _resolve_callback_dispatch(conn, frame)
    pool_lock = _get_callback_pool_lock(conn)
    dropped = False
    capacity = max(
        1,
        int(getattr(conn, "_async_mailbox_capacity", _DEFAULT_ASYNC_MAILBOX_CAPACITY)),
    )
    with pool_lock:
        if getattr(conn, "_closed", False):
            return
        mailboxes = getattr(conn, "_async_mailboxes", None)
        if not isinstance(mailboxes, dict):
            mailboxes = {}
            conn._async_mailboxes = mailboxes
        mailbox = mailboxes.get(owner_key)
        if mailbox is None:
            mailbox = _OwnerCallbackMailbox(owner_key)
            mailboxes[owner_key] = mailbox
        if len(mailbox.queue) >= capacity:
            dropped = True
        else:
            mailbox.queue.append((frame, resolved))
            if not mailbox.scheduled:
                _schedule_mailbox_unlocked(conn, owner_key, mailbox)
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
            _send_callback_diagnostic(
                conn,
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


def _drain_owner_mailbox(
    conn: BridgeConnection, owner_key: str, mailbox: _OwnerCallbackMailbox
) -> None:
    pool_lock = _get_callback_pool_lock(conn)
    try:
        while True:
            with pool_lock:
                mailboxes = getattr(conn, "_async_mailboxes", None)
                if getattr(conn, "_closed", False):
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
            conn._handle_callback_frame(frame, resolved=resolved)
    except BaseException:  # noqa: BLE001
        with pool_lock:
            mailboxes = getattr(conn, "_async_mailboxes", None)
            mailbox.scheduled = False
            if not mailbox.queue or getattr(conn, "_closed", False):
                mailbox.queue.clear()
                if isinstance(mailboxes, dict) and mailboxes.get(owner_key) is mailbox:
                    mailboxes.pop(owner_key, None)
            else:
                _schedule_mailbox_unlocked(conn, owner_key, mailbox)


def _send_sync_callback_error(conn: BridgeConnection, req_id: Any, msg: str) -> None:
    if req_id is None:
        return
    with contextlib.suppress(Exception):
        conn.send_frame(
            {
                "t": "CBR",
                "id": req_id,
                "ok": False,
                "msg": msg,
            }
        )


def _dispatch_sync_callback_frame(conn: BridgeConnection, frame: dict[str, Any]) -> None:
    req_id = frame.get("id")
    resolved = _resolve_callback_dispatch(conn, frame)
    pool_lock = _get_callback_pool_lock(conn)
    max_in_flight = max(
        1,
        int(getattr(conn, "_sync_callback_max_in_flight", _DEFAULT_SYNC_CALLBACK_MAX_IN_FLIGHT)),
    )
    reject_msg: str | None = None
    with pool_lock:
        if getattr(conn, "_closed", False):
            reject_msg = "Bridge connection closed while dispatching sync callback"
        else:
            in_flight = int(getattr(conn, "_sync_callbacks_in_flight", 0))
            if in_flight >= max_in_flight:
                reject_msg = f"Sync callback pool capacity exceeded ({max_in_flight} in-flight)"
            else:
                conn._sync_callbacks_in_flight = in_flight + 1
                try:
                    pool = conn._ensure_sync_callback_pool_unlocked()
                    pool.submit(_run_sync_callback_frame, conn, frame, resolved)
                except RuntimeError:
                    conn._sync_callbacks_in_flight = max(
                        0, int(getattr(conn, "_sync_callbacks_in_flight", 1)) - 1
                    )
                    reject_msg = "Sync callback pool is shut down"
    if reject_msg is not None:
        _send_sync_callback_error(conn, req_id, reject_msg)


def _run_sync_callback_frame(
    conn: BridgeConnection,
    frame: dict[str, Any],
    resolved: tuple[Any, str | None, str | None] | None = None,
) -> None:
    pool_lock = _get_callback_pool_lock(conn)
    try:
        conn._handle_callback_frame(frame, resolved=resolved)
    finally:
        with pool_lock:
            conn._sync_callbacks_in_flight = max(
                0, int(getattr(conn, "_sync_callbacks_in_flight", 1)) - 1
            )


def _shutdown_callback_executors(conn: BridgeConnection) -> None:
    with conn._cb_lock:
        slow_routes = getattr(conn, "_slow_routes", None)
        if isinstance(slow_routes, set):
            slow_routes.clear()
        cb_routes = getattr(conn, "_callback_routes", None)
        if isinstance(cb_routes, dict):
            cb_routes.clear()
    pool_lock = _get_callback_pool_lock(conn)
    with pool_lock:
        mailboxes = getattr(conn, "_async_mailboxes", None)
        if isinstance(mailboxes, dict):
            for mailbox in mailboxes.values():
                mailbox.queue.clear()
                mailbox.scheduled = False
            mailboxes.clear()
        async_pool = getattr(conn, "_async_callback_pool", None)
        conn._async_callback_pool = None
        sync_pool = getattr(conn, "_sync_callback_pool", None)
        conn._sync_callback_pool = None
        conn._sync_callbacks_in_flight = 0
    if async_pool is not None:
        with contextlib.suppress(Exception):
            async_pool.shutdown(wait=False, cancel_futures=True)
    if sync_pool is not None:
        with contextlib.suppress(Exception):
            sync_pool.shutdown(wait=False, cancel_futures=True)


def _handle_callback_release_frame(conn: BridgeConnection, frame: dict[str, Any]) -> None:
    raw_owner = frame.get("owner")
    frame_owner = raw_owner if isinstance(raw_owner, str) and raw_owner else None
    raw_cbs = frame.get("cbs")
    if isinstance(raw_cbs, list):
        conn._release_callbacks(raw_cbs, expected_owner=frame_owner, enforce_owner=True)
    raw_cb = frame.get("cb")
    if isinstance(raw_cb, int) and not isinstance(raw_cb, bool):
        conn._release_callback(raw_cb, expected_owner=frame_owner, enforce_owner=True)
    raw_phase = frame.get("phase")
    if isinstance(raw_phase, str) and raw_phase and frame_owner is not None:
        conn.release_owner_phase_callbacks(frame_owner, raw_phase)


def _handle_callback_frame(
    conn: BridgeConnection,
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
        if isinstance(raw_route_id, int) and not isinstance(raw_route_id, bool) and raw_route_id > 0
        else 0
    )
    raw_slow_ns = frame.get("slowNs")
    slow_threshold_ns = (
        int(raw_slow_ns)
        if isinstance(raw_slow_ns, int) and not isinstance(raw_slow_ns, bool) and raw_slow_ns > 0
        else 0
    )
    if resolved is not None:
        target, resolved_owner, resolved_phase = resolved
    else:
        target, resolved_owner, resolved_phase = _resolve_callback_dispatch(conn, frame)
    if target is None:
        if not one_way and req_id is not None:
            conn.send_frame(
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
            conn.send_frame(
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
    _THREAD_STATE.connection = conn
    _THREAD_STATE.exec_id = None
    _THREAD_STATE.owner_id = resolved_owner
    _THREAD_STATE.callback_phase = resolved_phase
    if ctx_handle is not None:
        _THREAD_STATE.context = conn.from_wire(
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
        args = [conn.from_wire(a) for a in (frame.get("a") or [])]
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
            conn.send_frame({"t": "CBR", "id": req_id, "ok": True, "v": conn.to_wire(res)})
        elif one_way and event_type is not None and slow_threshold_ns > 0:
            elapsed_ns = time.perf_counter_ns() - started_ns
            if elapsed_ns >= slow_threshold_ns:
                if route_id > 0:
                    with conn._cb_lock:
                        if cb_id in conn._callbacks:
                            slow_routes = getattr(conn, "_slow_routes", None)
                            if slow_routes is None:
                                slow_routes = set()
                                conn._slow_routes = slow_routes
                            slow_routes.add(route_id)
                            cb_routes = getattr(conn, "_callback_routes", None)
                            if cb_routes is None:
                                cb_routes = {}
                                conn._callback_routes = cb_routes
                            cb_routes.setdefault(cb_id, set()).add(route_id)
                _send_callback_diagnostic(
                    conn,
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
                with conn._cb_lock:
                    slow_routes = getattr(conn, "_slow_routes", None)
                    had_slow_streak = slow_routes is not None and route_id in slow_routes
                    if had_slow_streak:
                        assert slow_routes is not None
                        slow_routes.discard(route_id)
                        cb_routes = getattr(conn, "_callback_routes", None)
                        if isinstance(cb_routes, dict):
                            routes_for_cb = cb_routes.get(cb_id)
                            if routes_for_cb is not None:
                                routes_for_cb.discard(route_id)
                                if not routes_for_cb:
                                    cb_routes.pop(cb_id, None)
                if had_slow_streak:
                    _send_callback_diagnostic(
                        conn,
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
            _send_sync_callback_error(conn, req_id, f"{type(exc).__name__}: {exc}")
        else:
            elapsed_ns = time.perf_counter_ns() - started_ns
            if sys.__stderr__ is not None:
                traceback.print_exc(file=sys.__stderr__)
                sys.__stderr__.flush()
            if event_type is not None:
                _send_callback_diagnostic(
                    conn,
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
    conn: BridgeConnection,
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
        conn.send_frame(diag_frame)
    except Exception:  # noqa: BLE001
        # Diagnostic telemetry must never crash the callback worker thread.
        pass
