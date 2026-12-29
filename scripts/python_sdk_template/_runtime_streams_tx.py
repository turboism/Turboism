"""Chunked input streams, non-blocking async futures, shared-memory views, and authoring transactions."""

from __future__ import annotations

import array
import asyncio
import contextlib
import mmap
import os
import sys
import threading
import weakref
from collections.abc import Callable, Generator, Iterator
from typing import TYPE_CHECKING, Any, Generic, Protocol

from ._runtime_handles import (
    SdkObject,
    _build_sdk_exception,
    _is_handle_proxy,
    _is_handle_proxy_class,
)
from ._runtime_state import (
    _GENERATED_CLASSES,
    _THREAD_STATE,
    DEFAULT_STREAM_CHUNK_BYTES,
    MAX_STREAM_CHUNK_BYTES,
    _current_connection,
    _np,
)
from ._runtime_wire import _T

if TYPE_CHECKING:
    from ._runtime_transport import BridgeConnection


class SdkWritableStream(Protocol):
    """Minimal writable byte-stream protocol bridged to host ``java.io.OutputStream`` parameters."""

    def write(self, data: bytes, /) -> Any:
        """Write a chunk of raw bytes to the underlying sink."""
        ...


class SdkInputStream:
    """Chunked, lifecycle-managed proxy for a host ``java.io.InputStream`` handle."""

    def __init__(
        self,
        handle_id: int,
        connection: BridgeConnection,
        *,
        default_chunk_size: int = DEFAULT_STREAM_CHUNK_BYTES,
    ) -> None:
        self._handle_id = int(handle_id)
        self._conn = connection
        self._default_chunk_size = max(1, min(int(default_chunk_size), MAX_STREAM_CHUNK_BYTES))
        self._closed = False
        self._eof = False
        self._finalizer: weakref.finalize | None = weakref.finalize(
            self, connection.enqueue_release, self._handle_id
        )

    @property
    def closed(self) -> bool:
        """Returns ``True`` if this stream has been explicitly closed."""
        return self._closed

    @staticmethod
    def _decode_chunk(raw: Any) -> bytes:
        if raw is None:
            return b""
        if isinstance(raw, bytes):
            return raw
        if isinstance(raw, (bytearray, memoryview)):
            return bytes(raw)
        if isinstance(raw, SharedArrayView):
            try:
                return raw.to_bytes()
            finally:
                raw.close()
        if _np is not None and isinstance(raw, _np.ndarray):
            return raw.tobytes()
        raise TypeError(f"Unexpected stream chunk wire value: {type(raw).__name__}")

    def _read_single_chunk(self, max_bytes: int) -> bytes:
        raw = self._conn.stream_read(self._handle_id, max_bytes)
        chunk = self._decode_chunk(raw)
        if not chunk:
            self._eof = True
        return chunk

    def read(self, size: int | None = -1) -> bytes:
        """Reads up to ``size`` bytes from the host stream, or all remaining bytes when ``size < 0``."""
        if self._closed:
            raise ValueError("I/O operation on closed SdkInputStream.")
        if size is None or size < 0:
            return self.read_all_bytes()
        if size == 0 or self._eof:
            return b""
        requested = int(size)
        if requested <= MAX_STREAM_CHUNK_BYTES:
            return self._read_single_chunk(requested)
        chunks: list[bytes] = []
        remaining = requested
        while remaining > 0 and not self._eof:
            step = min(remaining, MAX_STREAM_CHUNK_BYTES)
            chunk = self._read_single_chunk(step)
            if not chunk:
                break
            chunks.append(chunk)
            remaining -= len(chunk)
            if len(chunk) < step:
                self._eof = True
                break
        return b"".join(chunks)

    def read_all_bytes(self) -> bytes:
        """Reads all remaining bytes from the host stream in bounded chunks until EOF."""
        if self._closed:
            raise ValueError("I/O operation on closed SdkInputStream.")
        if self._eof:
            return b""
        chunks: list[bytes] = []
        while not self._eof:
            chunk = self._read_single_chunk(self._default_chunk_size)
            if not chunk:
                break
            chunks.append(chunk)
        return b"".join(chunks)

    def close(self) -> None:
        """Idempotently closes and releases the underlying host ``InputStream``."""
        if self._closed:
            return
        self._closed = True
        self._eof = True
        if self._finalizer is not None:
            self._finalizer.detach()
            self._finalizer = None
        self._conn.stream_close(self._handle_id)

    def __enter__(self) -> SdkInputStream:
        return self

    def __exit__(self, exc_type: object, exc: object, tb: object) -> None:
        self.close()

    def __repr__(self) -> str:
        return f"<SdkInputStream handle={self._handle_id} closed={self._closed}>"


class SdkFuture(Generic[_T]):
    """Non-blocking handle-backed proxy for an asynchronous Java ``CompletionStage``."""

    def __init__(self, handle_id: int, connection: BridgeConnection) -> None:
        self._handle_id = int(handle_id)
        self._conn = connection
        self._finalizer = weakref.finalize(self, connection.enqueue_release, self._handle_id)
        self._lock = threading.Lock()
        self._event = threading.Event()
        self._done = False
        self._cancelled = False
        self._has_error = False
        self._result: Any = None
        self._error: BaseException | None = None
        self._callbacks: list[Callable[[SdkFuture[_T]], Any]] = []

    def done(self) -> bool:
        """Returns ``True`` if the future completed normally, failed, or was cancelled."""
        with self._lock:
            return self._done

    def cancelled(self) -> bool:
        """Returns ``True`` if the future was cancelled."""
        with self._lock:
            return self._cancelled

    def result(self, timeout: float | None = None) -> _T:
        """Waits up to ``timeout`` seconds for completion and returns the decoded result."""
        if not self._event.wait(timeout):
            raise TimeoutError(f"SdkFuture(handle={self._handle_id}) timed out after {timeout}s")
        with self._lock:
            if self._has_error:
                assert self._error is not None
                raise self._error
            return self._result

    def exception(self, timeout: float | None = None) -> BaseException | None:
        """Waits up to ``timeout`` seconds and returns the raised exception, or ``None``."""
        if not self._event.wait(timeout):
            raise TimeoutError(f"SdkFuture(handle={self._handle_id}) timed out after {timeout}s")
        with self._lock:
            return self._error if self._has_error else None

    def cancel(self) -> bool:
        """Requests cancellation of the underlying Java ``CompletableFuture``."""
        with self._lock:
            if self._done:
                return False
        cancelled = bool(self._conn.cancel_future(self._handle_id))
        if cancelled:
            self._complete_err(
                {
                    "code": "FUTURE_CANCELLED",
                    "msg": "Async SDK future was cancelled.",
                    "type": "java.util.concurrent.CancellationException",
                }
            )
        return cancelled

    def add_done_callback(self, fn: Callable[[SdkFuture[_T]], Any]) -> None:
        """Registers a callback invoked with this ``SdkFuture`` when it completes."""
        invoke_now = False
        with self._lock:
            if self._done:
                invoke_now = True
            else:
                self._callbacks.append(fn)
        if invoke_now:
            fn(self)

    def _complete_ok(self, wire_val: Any) -> None:
        try:
            decoded = self._conn.from_wire(wire_val)
        except BaseException as exc:  # noqa: BLE001
            self._complete_exception(exc, cancelled=False)
            return
        with self._lock:
            if self._done:
                return
            self._result = decoded
            self._done = True
            callbacks = list(self._callbacks)
            self._callbacks.clear()
        self._event.set()
        for cb in callbacks:
            with contextlib.suppress(Exception):
                cb(self)

    def _complete_err(self, err: dict[str, Any]) -> None:
        code = str(err.get("code", "SDK_ERROR"))
        msg = str(err.get("msg", "Async SDK call failed"))
        jtype = str(err.get("type", "java.lang.RuntimeException"))
        raw_fields = err.get("fields")
        decoded_fields = (
            {str(k): self._conn.from_wire(v) for k, v in raw_fields.items()}
            if isinstance(raw_fields, dict)
            else None
        )
        is_cancelled = code in (
            "FUTURE_CANCELLED",
            "SCRIPT_CANCELLED",
        ) or jtype.endswith("CancellationException")
        exc = _build_sdk_exception(code=code, msg=msg, jtype=jtype, fields=decoded_fields)
        self._complete_exception(exc, cancelled=is_cancelled)

    def _complete_exception(self, exc: BaseException, *, cancelled: bool) -> None:
        with self._lock:
            if self._done:
                return
            self._has_error = True
            self._error = exc
            self._cancelled = cancelled
            self._done = True
            callbacks = list(self._callbacks)
            self._callbacks.clear()
        self._event.set()
        for cb in callbacks:
            with contextlib.suppress(Exception):
                cb(self)

    def __await__(self) -> Generator[Any, None, _T]:
        loop = asyncio.get_running_loop()
        py_fut: asyncio.Future[_T] = loop.create_future()

        def _resolve(sdk_fut: SdkFuture[_T]) -> None:
            if py_fut.done():
                return
            try:
                val = sdk_fut.result(timeout=0)
            except BaseException as exc:  # noqa: BLE001
                loop.call_soon_threadsafe(py_fut.set_exception, exc)
            else:
                loop.call_soon_threadsafe(py_fut.set_result, val)

        self.add_done_callback(_resolve)
        return py_fut.__await__()

    def __repr__(self) -> str:
        state = "done" if self.done() else "pending"
        return f"<SdkFuture handle={self._handle_id} {state}>"


class _ShmMappingCache:
    """Process-wide cache of open shared-memory file descriptors and mmaps for clean teardown."""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._entries: dict[str, tuple[int, mmap.mmap]] = {}

    def get_mmap(self, path: str) -> mmap.mmap:
        """Return a cached read-only ``mmap`` view for the given shared-memory file path."""
        with self._lock:
            entry = self._entries.get(path)
            if entry is not None:
                return entry[1]
            fd = os.open(path, os.O_RDWR)
            try:
                mm = mmap.mmap(fd, 0, access=mmap.ACCESS_WRITE)
            except BaseException:
                os.close(fd)
                raise
            self._entries[path] = (fd, mm)
            return mm

    def close_all(self) -> None:
        """Close and release all cached shared-memory file descriptors and mappings."""
        with self._lock:
            entries = list(self._entries.values())
            self._entries.clear()
        for fd, mm in entries:
            with contextlib.suppress(Exception):
                mm.close()
            with contextlib.suppress(OSError):
                os.close(fd)


_SHM_CACHE = _ShmMappingCache()


class SharedArrayView:
    """Numerical buffer transferred via SharedMemoryArena with copy-on-escape isolation."""

    def __init__(
        self,
        path: str,
        offset: int,
        length: int,
        dtype: str,
        shape: list[int],
        *,
        snapshot_immediately: bool = False,
    ) -> None:
        self.path = path
        self.offset = offset
        self.length = length
        self.dtype = dtype
        self.shape = tuple(shape)
        self._closed = False
        self._snapshot: bytes | None = None
        if snapshot_immediately:
            self._snapshot = bytes(self._map_slice())

    def _map_slice(self) -> memoryview:
        mm = _SHM_CACHE.get_mmap(self.path)
        return memoryview(mm)[self.offset : self.offset + self.length]

    def _ensure_bytes(self) -> memoryview:
        if self._closed:
            raise ValueError("SharedArrayView is closed")
        if self._snapshot is not None:
            return memoryview(self._snapshot)
        return self._map_slice()

    def as_numpy(self) -> Any:
        """Returns an owned NumPy ndarray copy decoupled from arena resets."""
        if _np is None:
            raise RuntimeError("numpy is not installed in the active Python environment")
        mv = self._ensure_bytes()
        try:
            arr = _np.frombuffer(mv, dtype=self.dtype)
            reshaped = arr.reshape(self.shape) if self.shape else arr
            return reshaped.copy()
        finally:
            mv.release()

    def to_list(self) -> list[Any]:
        """Materializes the buffer into a standard Python list without requiring numpy."""
        mv = self._ensure_bytes()
        try:
            typecode_map = {"<f8": "d", "<f4": "f", "<i4": "i", "|u1": "B"}
            tc = typecode_map.get(self.dtype)
            if tc is None:
                return list(bytes(mv))
            arr = array.array(tc)
            arr.frombytes(mv)
            if sys.byteorder != "little" and arr.itemsize > 1:
                arr.byteswap()
            return arr.tolist()
        finally:
            mv.release()

    def to_bytes(self) -> bytes:
        """Return a standalone ``bytes`` copy of the shared-memory slice."""
        mv = self._ensure_bytes()
        try:
            return bytes(mv)
        finally:
            mv.release()

    def close(self) -> None:
        """Release this shared-memory view and discard any snapshotted bytes."""
        self._closed = True
        self._snapshot = None

    def __len__(self) -> int:
        return self.shape[0] if self.shape else self.length

    def __iter__(self) -> Iterator[Any]:
        return iter(self.to_list())


class DeferredAuthoringTransaction:
    """Executes read-only calls live while recording mutating SDK operations locally in Python,
    returning typed symbolic ``$tx_ref`` handles for chained writes, and flushing the recorded
    batch atomically in a single host ``AuthoringTransactionService.execute`` UI-thread turn.
    """

    def __init__(self, label: str, connection: BridgeConnection | None = None) -> None:
        if not label or not label.strip():
            raise ValueError("Transaction label must be non-blank")
        self.label = label.strip()
        self._conn = connection or _current_connection()
        self._ops: list[dict[str, Any]] = []
        self._pending_handles: list[tuple[int, SdkObject]] = []
        self._allocated_callbacks: list[int] = []
        self._prev_recorder: DeferredAuthoringTransaction | None = None
        self.result: Any = None

    def _make_pending_handle(self, op_index: int, return_type: str) -> Any:
        if not return_type:
            return None
        cls = _GENERATED_CLASSES.get(return_type)
        target_cls = cls if _is_handle_proxy_class(cls) else SdkObject
        pending = target_cls._create_pending(op_index, self)
        self._pending_handles.append((op_index, pending))
        return pending

    def record_call(
        self,
        method_id: int,
        handle_id: int | dict[str, Any] | None,
        args: tuple[Any, ...],
        *,
        return_type: str = "",
    ) -> Any:
        """Append a method-ID invocation to the deferred transaction batch and return a symbolic proxy."""
        wire_args, allocated_cbs = self._conn._encode_call_args(args)
        if allocated_cbs:
            self._allocated_callbacks.extend(allocated_cbs)
        op_index = len(self._ops)
        self._ops.append(
            {
                "kind": "id",
                "m": method_id,
                "h": handle_id,
                "a": wire_args,
            }
        )
        return self._make_pending_handle(op_index, return_type)

    def record_overload(
        self,
        owner: str,
        member: str,
        handle_id: int | dict[str, Any] | None,
        args: tuple[Any, ...],
        *,
        return_type: str = "",
    ) -> Any:
        """Append an overloaded method invocation to the deferred transaction batch and return a symbolic proxy."""
        wire_args, allocated_cbs = self._conn._encode_call_args(args)
        if allocated_cbs:
            self._allocated_callbacks.extend(allocated_cbs)
        op_index = len(self._ops)
        self._ops.append(
            {
                "kind": "ov",
                "o": owner,
                "n": member,
                "h": handle_id,
                "a": wire_args,
            }
        )
        return self._make_pending_handle(op_index, return_type)

    def __enter__(self) -> Any:
        self._prev_recorder = getattr(_THREAD_STATE, "tx_recorder", None)
        if self._prev_recorder is not None:
            raise RuntimeError("Nested authoring_transaction blocks are not permitted")
        _THREAD_STATE.tx_recorder = self
        return self

    def __exit__(self, exc_type: object, exc: object, tb: object) -> None:
        _THREAD_STATE.tx_recorder = self._prev_recorder
        if exc_type is not None:
            self._ops.clear()
            self._pending_handles.clear()
            allocated_cbs = list(self._allocated_callbacks)
            self._allocated_callbacks.clear()
            if allocated_cbs:
                self._conn.release_callbacks(allocated_cbs)
            return
        if not self._ops:
            self._pending_handles.clear()
            allocated_cbs = list(self._allocated_callbacks)
            self._allocated_callbacks.clear()
            if allocated_cbs:
                self._conn.release_callbacks(allocated_cbs)
            return
        ops = list(self._ops)
        pending = list(self._pending_handles)
        allocated_cbs = list(self._allocated_callbacks)
        self._ops.clear()
        self._pending_handles.clear()
        self._allocated_callbacks.clear()
        try:
            self.result = self._conn.commit_transaction_batch(self.label, ops)
        except BaseException:
            if allocated_cbs:
                self._conn.release_callbacks(allocated_cbs)
            raise
        batch_values = getattr(self.result, "value", None)
        if isinstance(batch_values, list):
            for op_idx, handle_obj in pending:
                if op_idx < len(batch_values):
                    resolved = batch_values[op_idx]
                    if _is_handle_proxy(resolved) and resolved._handle_id is not None:
                        self._conn._transfer_handle_ownership(resolved, handle_obj)
                        batch_values[op_idx] = handle_obj


def authoring_transaction(label: str) -> DeferredAuthoringTransaction:
    """Opens a deferred-commit authoring transaction that groups mutations into one Undo step."""
    return DeferredAuthoringTransaction(label)
