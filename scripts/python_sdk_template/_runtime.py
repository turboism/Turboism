"""Pure-Python core runtime, MessagePack codec, shared-memory views, and deferred transactions."""
from __future__ import annotations

import array
import contextlib
import ctypes
import functools
import importlib.util
import io
import mmap
import os
import re
import socket
import struct
import sys
import threading
import traceback
import types
import weakref
from dataclasses import fields, is_dataclass
from pathlib import Path
from collections.abc import Callable, Iterator
from typing import Any

PROTOCOL_VERSION = 1
MAX_FRAME_BYTES = 16 * 1024 * 1024
ENV_AUTH_TOKEN = "TURBOISM_PYTHON_AUTH_TOKEN"

try:
    import numpy as _np  # type: ignore[import-not-found]
except ImportError:  # pragma: no cover - optional scientific runtime
    _np = None


# ---------------------------------------------------------------------------
# Pure-Python MessagePack v5 Encoder / Decoder (zero third-party dependency)
# ---------------------------------------------------------------------------


def msgpack_encode(obj: Any) -> bytes:
    buf = bytearray()
    _pack(buf, obj, 0)
    if len(buf) > MAX_FRAME_BYTES:
        raise ValueError(f"MessagePack frame exceeds {MAX_FRAME_BYTES} bytes: {len(buf)}")
    return bytes(buf)


def _pack(buf: bytearray, val: Any, depth: int) -> None:
    if depth > 64:
        raise ValueError("MessagePack max nesting depth exceeded")
    if val is None:
        buf.append(0xC0)
    elif val is True:
        buf.append(0xC3)
    elif val is False:
        buf.append(0xC2)
    elif isinstance(val, int):
        if 0 <= val <= 0x7F:
            buf.append(val)
        elif -32 <= val < 0:
            buf.append(val & 0xFF)
        elif 0 <= val <= 0xFF:
            buf.extend(struct.pack(">BB", 0xCC, val))
        elif 0 <= val <= 0xFFFF:
            buf.extend(struct.pack(">BH", 0xCD, val))
        elif 0 <= val <= 0xFFFFFFFF:
            buf.extend(struct.pack(">BI", 0xCE, val))
        elif -128 <= val <= 127:
            buf.extend(struct.pack(">Bb", 0xD0, val))
        elif -32768 <= val <= 32767:
            buf.extend(struct.pack(">Bh", 0xD1, val))
        elif -2147483648 <= val <= 2147483647:
            buf.extend(struct.pack(">Bi", 0xD2, val))
        else:
            buf.extend(struct.pack(">Bq", 0xD3, val))
    elif isinstance(val, float):
        buf.extend(struct.pack(">Bd", 0xCB, val))
    elif isinstance(val, str):
        raw = val.encode("utf-8")
        n = len(raw)
        if n <= 31:
            buf.append(0xA0 | n)
        elif n <= 0xFF:
            buf.extend(struct.pack(">BB", 0xD9, n))
        elif n <= 0xFFFF:
            buf.extend(struct.pack(">BH", 0xDA, n))
        else:
            buf.extend(struct.pack(">BI", 0xDB, n))
        buf.extend(raw)
    elif isinstance(val, (bytes, bytearray, memoryview)):
        raw_b = bytes(val)
        n = len(raw_b)
        if n <= 0xFF:
            buf.extend(struct.pack(">BB", 0xC4, n))
        elif n <= 0xFFFF:
            buf.extend(struct.pack(">BH", 0xC5, n))
        else:
            buf.extend(struct.pack(">BI", 0xC6, n))
        buf.extend(raw_b)
    elif isinstance(val, (list, tuple)):
        n = len(val)
        if n <= 15:
            buf.append(0x90 | n)
        elif n <= 0xFFFF:
            buf.extend(struct.pack(">BH", 0xDC, n))
        else:
            buf.extend(struct.pack(">BI", 0xDD, n))
        for item in val:
            _pack(buf, item, depth + 1)
    elif isinstance(val, dict):
        n = len(val)
        if n <= 15:
            buf.append(0x80 | n)
        elif n <= 0xFFFF:
            buf.extend(struct.pack(">BH", 0xDE, n))
        else:
            buf.extend(struct.pack(">BI", 0xDF, n))
        for k, v in val.items():
            _pack(buf, str(k), depth + 1)
            _pack(buf, v, depth + 1)
    else:
        raise TypeError(f"Unsupported MessagePack type: {type(val)!r}")


def msgpack_decode(data: bytes | memoryview) -> Any:
    mv = memoryview(data)
    val, pos = _unpack(mv, 0, 0)
    if pos != len(mv):
        raise ValueError(f"Trailing bytes in MessagePack frame: {len(mv) - pos}")
    return val


def _unpack(mv: memoryview, pos: int, depth: int) -> tuple[Any, int]:
    if depth > 64:
        raise ValueError("MessagePack max nesting depth exceeded")
    if pos >= len(mv):
        raise EOFError("Truncated MessagePack payload")
    b = mv[pos]
    pos += 1
    if b <= 0x7F:
        return b, pos
    if (b & 0xF0) == 0x80:
        return _unpack_map(mv, pos, b & 0x0F, depth + 1)
    if (b & 0xF0) == 0x90:
        return _unpack_array(mv, pos, b & 0x0F, depth + 1)
    if (b & 0xE0) == 0xA0:
        n = b & 0x1F
        return bytes(mv[pos:pos + n]).decode("utf-8"), pos + n
    if b >= 0xE0:
        return b - 256, pos
    if b == 0xC0:
        return None, pos
    if b == 0xC2:
        return False, pos
    if b == 0xC3:
        return True, pos
    if b == 0xC4:
        n = mv[pos]
        pos += 1
        return bytes(mv[pos:pos + n]), pos + n
    if b == 0xC5:
        (n,) = struct.unpack_from(">H", mv, pos)
        pos += 2
        return bytes(mv[pos:pos + n]), pos + n
    if b == 0xC6:
        (n,) = struct.unpack_from(">I", mv, pos)
        pos += 4
        return bytes(mv[pos:pos + n]), pos + n
    if b == 0xCA:
        (v,) = struct.unpack_from(">f", mv, pos)
        return float(v), pos + 4
    if b == 0xCB:
        (v,) = struct.unpack_from(">d", mv, pos)
        return float(v), pos + 8
    if b == 0xCC:
        return mv[pos], pos + 1
    if b == 0xCD:
        (v,) = struct.unpack_from(">H", mv, pos)
        return v, pos + 2
    if b == 0xCE:
        (v,) = struct.unpack_from(">I", mv, pos)
        return v, pos + 4
    if b == 0xCF:
        (v,) = struct.unpack_from(">Q", mv, pos)
        return v, pos + 8
    if b == 0xD0:
        (v,) = struct.unpack_from(">b", mv, pos)
        return v, pos + 1
    if b == 0xD1:
        (v,) = struct.unpack_from(">h", mv, pos)
        return v, pos + 2
    if b == 0xD2:
        (v,) = struct.unpack_from(">i", mv, pos)
        return v, pos + 4
    if b == 0xD3:
        (v,) = struct.unpack_from(">q", mv, pos)
        return v, pos + 8
    if b == 0xD9:
        n = mv[pos]
        pos += 1
        return bytes(mv[pos:pos + n]).decode("utf-8"), pos + n
    if b == 0xDA:
        (n,) = struct.unpack_from(">H", mv, pos)
        pos += 2
        return bytes(mv[pos:pos + n]).decode("utf-8"), pos + n
    if b == 0xDB:
        (n,) = struct.unpack_from(">I", mv, pos)
        pos += 4
        return bytes(mv[pos:pos + n]).decode("utf-8"), pos + n
    if b == 0xDC:
        (n,) = struct.unpack_from(">H", mv, pos)
        return _unpack_array(mv, pos + 2, n, depth + 1)
    if b == 0xDD:
        (n,) = struct.unpack_from(">I", mv, pos)
        return _unpack_array(mv, pos + 4, n, depth + 1)
    if b == 0xDE:
        (n,) = struct.unpack_from(">H", mv, pos)
        return _unpack_map(mv, pos + 2, n, depth + 1)
    if b == 0xDF:
        (n,) = struct.unpack_from(">I", mv, pos)
        return _unpack_map(mv, pos + 4, n, depth + 1)
    raise ValueError(f"Unsupported MessagePack tag 0x{b:02X}")


def _unpack_array(mv: memoryview, pos: int, count: int, depth: int) -> tuple[list[Any], int]:
    out: list[Any] = []
    for _ in range(count):
        item, pos = _unpack(mv, pos, depth)
        out.append(item)
    return out, pos


def _unpack_map(mv: memoryview, pos: int, count: int, depth: int) -> tuple[dict[str, Any], int]:
    out: dict[str, Any] = {}
    for _ in range(count):
        k, pos = _unpack(mv, pos, depth)
        v, pos = _unpack(mv, pos, depth)
        out[str(k)] = v
    return out, pos


# ---------------------------------------------------------------------------
# SDK Type System & Zero-Copy Shared Memory Views
# ---------------------------------------------------------------------------

_GENERATED_CLASSES: dict[str, type[Any]] = {}
_THREAD_STATE = threading.local()


def register_generated_class(binary_name: str, cls: type[Any]) -> None:
    _GENERATED_CLASSES[binary_name] = cls


class SdkException(RuntimeError):
    """Base exception representing a typed host SDK failure."""

    __turboism_type__ = "java.lang.Exception"

    def __init__(self, message: str = "", code: str = "SDK_ERROR", java_type: str = "") -> None:
        super().__init__(message)
        self.code = code
        self.java_type = java_type or self.__turboism_type__


class ScriptCancelledError(SdkException):
    """Raised asynchronously inside a running script thread when the host cancels it."""

    def __init__(self, message: str = "Python script execution was cancelled.") -> None:
        super().__init__(message, code="SCRIPT_CANCELLED", java_type="java.util.concurrent.CancellationException")


class SdkEnumValue:
    """Wire-aware enum constant token."""

    def __init__(self, enum_type: str, name: str) -> None:
        self.enum_type = enum_type
        self.name = name

    def __repr__(self) -> str:
        short = self.enum_type.rsplit(".", 1)[-1]
        return f"{short}.{self.name}"

    def __eq__(self, other: object) -> bool:
        if isinstance(other, SdkEnumValue):
            return self.enum_type == other.enum_type and self.name == other.name
        if isinstance(other, str):
            return self.name == other
        return False

    def __hash__(self) -> int:
        return hash((self.enum_type, self.name))


class SdkEnum:
    """Base marker for generated SDK enum types."""

    __turboism_type__ = ""


class SdkRecord:
    """Base marker for generated immutable SDK record dataclasses."""

    __turboism_type__ = ""


class SdkObject:
    """Remote proxy to a stateful Java SDK object owned by a host handle bucket."""

    __turboism_type__ = "java.lang.Object"

    def __init__(self, handle_id: int, connection: BridgeConnection | None = None) -> None:
        self._handle_id = int(handle_id)
        conn = connection or _current_connection()
        self._conn = conn
        self._finalizer = weakref.finalize(self, conn.enqueue_release, self._handle_id)

    def _invoke(self, method_id: int, args: tuple[Any, ...]) -> Any:
        recorder = getattr(_THREAD_STATE, "tx_recorder", None)
        if recorder is not None:
            return recorder.record_call(method_id=method_id, handle_id=self._handle_id, args=args)
        return self._conn.invoke_method(method_id=method_id, handle_id=self._handle_id, args=args)

    def close(self) -> None:
        """Closes AutoCloseable / Registration / Disposable handles."""
        self._conn.invoke_overload(self.__turboism_type__, "close", self._handle_id, ())

    def __enter__(self) -> Any:
        return self

    def __exit__(self, exc_type: object, exc: object, tb: object) -> None:
        with contextlib.suppress(Exception):
            self.close()

    def __repr__(self) -> str:
        return f"<{self.__class__.__name__} handle={self._handle_id}>"


class _ShmMappingCache:
    """Process-wide cache of open shared-memory file descriptors and mmaps for clean teardown."""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._entries: dict[str, tuple[int, mmap.mmap]] = {}

    def get_mmap(self, path: str) -> mmap.mmap:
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
        return memoryview(mm)[self.offset:self.offset + self.length]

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
        mv = self._ensure_bytes()
        try:
            return bytes(mv)
        finally:
            mv.release()

    def close(self) -> None:
        self._closed = True
        self._snapshot = None

    def __len__(self) -> int:
        return self.shape[0] if self.shape else self.length

    def __iter__(self) -> Iterator[Any]:
        return iter(self.to_list())


def _extract_handle(obj: Any) -> int:
    if isinstance(obj, SdkObject):
        return obj._handle_id
    if isinstance(obj, int):
        return obj
    raise TypeError(f"Expected remote SDK handle, got {obj!r}")


def _invoke_static(method_id: int, args: tuple[Any, ...]) -> Any:
    conn = _current_connection()
    recorder = getattr(_THREAD_STATE, "tx_recorder", None)
    if recorder is not None:
        return recorder.record_call(method_id=method_id, handle_id=None, args=args)
    return conn.invoke_method(method_id=method_id, handle_id=None, args=args)


def _invoke_overload(owner: str, member: str, handle_id: int | None, args: tuple[Any, ...]) -> Any:
    conn = _current_connection()
    recorder = getattr(_THREAD_STATE, "tx_recorder", None)
    if recorder is not None:
        return recorder.record_overload(owner=owner, member=member, handle_id=handle_id, args=args)
    return conn.invoke_overload(owner=owner, member=member, handle_id=handle_id, args=args)


# ---------------------------------------------------------------------------
# Deferred-Commit Authoring Transactions (Zero EDT Lock Holding Across IPC)
# ---------------------------------------------------------------------------


class DeferredAuthoringTransaction:
    """Records SDK mutation operations locally in Python and flushes them atomically in a single
    host ``AuthoringTransactionService.execute`` UI-thread turn upon context exit.
    """

    def __init__(self, label: str, connection: BridgeConnection | None = None) -> None:
        if not label or not label.strip():
            raise ValueError("Transaction label must be non-blank")
        self.label = label.strip()
        self._conn = connection or _current_connection()
        self._ops: list[dict[str, Any]] = []
        self._prev_recorder: DeferredAuthoringTransaction | None = None
        self.result: Any = None

    def record_call(self, method_id: int, handle_id: int | None, args: tuple[Any, ...]) -> None:
        self._ops.append(
            {
                "kind": "id",
                "m": method_id,
                "h": handle_id,
                "a": [self._conn.to_wire(a) for a in args],
            }
        )

    def record_overload(self, owner: str, member: str, handle_id: int | None, args: tuple[Any, ...]) -> None:
        self._ops.append(
            {
                "kind": "ov",
                "o": owner,
                "n": member,
                "h": handle_id,
                "a": [self._conn.to_wire(a) for a in args],
            }
        )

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
            return
        if not self._ops:
            return
        ops = list(self._ops)
        self._ops.clear()
        self.result = self._conn.commit_transaction_batch(self.label, ops)


def authoring_transaction(label: str) -> DeferredAuthoringTransaction:
    """Opens a deferred-commit authoring transaction that groups mutations into one Undo step."""
    return DeferredAuthoringTransaction(label)


_EVENT_PRIORITY_TYPE = "dev.turboism.sdk.event.EventPriority"
_VALID_EVENT_PRIORITIES = frozenset({"HIGHEST", "HIGH", "NORMAL", "LOW", "LOWEST"})
_CAMEL_BOUNDARY_RE = re.compile(r"(?<=[a-z0-9])([A-Z])")

_CUBISM_HOOK_JAVA_NAMES: tuple[str, ...] = (
    # ParameterHooks (3)
    "beforeSetParameterValue",
    "onParameterValueChanged",
    "afterSetParameterValue",
    # PartHooks (6)
    "beforeSetPartName",
    "onPartNameChanged",
    "afterSetPartName",
    "beforeSetPartOpacity",
    "onPartOpacityChanged",
    "afterSetPartOpacity",
    # DrawableHooks (12)
    "beforeSetDrawableOpacity",
    "onDrawableOpacityChanged",
    "afterSetDrawableOpacity",
    "beforeSetDrawableVisible",
    "onDrawableVisibilityChanged",
    "afterSetDrawableVisible",
    "beforeSetDrawableLocked",
    "onDrawableLockChanged",
    "afterSetDrawableLocked",
    "beforeReplaceDrawableGeometry",
    "onDrawableGeometryChanged",
    "afterReplaceDrawableGeometry",
    # DeformerHooks (18)
    "beforeSetDeformerOpacity",
    "onDeformerOpacityChanged",
    "afterSetDeformerOpacity",
    "beforeSetDeformerVisible",
    "onDeformerVisibilityChanged",
    "afterSetDeformerVisible",
    "beforeSetDeformerLocked",
    "onDeformerLockChanged",
    "afterSetDeformerLocked",
    "beforeReplaceWarpDeformerGrid",
    "onWarpDeformerGridChanged",
    "afterReplaceWarpDeformerGrid",
    "beforeSetRotationDeformerBaseAngle",
    "onRotationDeformerBaseAngleChanged",
    "afterSetRotationDeformerBaseAngle",
    "beforeReplaceRotationDeformerForm",
    "onRotationDeformerFormChanged",
    "afterReplaceRotationDeformerForm",
    # ModelFileHooks (12)
    "beforeCreateModel",
    "onModelCreated",
    "afterCreateModel",
    "beforeOpenModel",
    "onModelOpened",
    "afterOpenModel",
    "beforeSaveModel",
    "onModelSaved",
    "afterSaveModel",
    "beforeCloseModel",
    "onModelClosed",
    "afterCloseModel",
    # AnimationFileHooks (12)
    "beforeCreateAnimation",
    "onAnimationCreated",
    "afterCreateAnimation",
    "beforeOpenAnimation",
    "onAnimationOpened",
    "afterOpenAnimation",
    "beforeSaveAnimation",
    "onAnimationSaved",
    "afterSaveAnimation",
    "beforeCloseAnimation",
    "onAnimationClosed",
    "afterCloseAnimation",
    # EditorLifecycleHooks (6)
    "beforeEditorStartup",
    "onEditorStarted",
    "afterEditorStartup",
    "beforeEditorExit",
    "onEditorExiting",
    "afterEditorExit",
    # SemanticOperationHooks (3)
    "beforeCubismOperation",
    "onCubismOperationConfirmed",
    "afterCubismOperation",
)


def _camel_to_snake(name: str) -> str:
    return _CAMEL_BOUNDARY_RE.sub(r"_\1", name).lower()


def _snake_to_camel(name: str) -> str:
    parts = [p for p in name.split("_") if p]
    if not parts:
        return name
    return parts[0] + "".join(p[:1].upper() + p[1:] for p in parts[1:])


def _is_user_defined_member(target: Any, attr_name: str) -> bool:
    """Returns True if ``attr_name`` is defined by user code rather than a generated SdkObject stub."""
    if isinstance(target, types.ModuleType):
        return callable(getattr(target, attr_name, None))
    inst_dict = getattr(target, "__dict__", None)
    if isinstance(inst_dict, dict) and attr_name in inst_dict:
        return callable(inst_dict[attr_name])
    for cls in type(target).__mro__:
        if attr_name in cls.__dict__:
            if cls is object or hasattr(cls, "__turboism_type__"):
                return False
            return callable(getattr(target, attr_name, None))
    return False


def _discover_declared_hooks(target: Any) -> dict[str, Callable[..., Any]]:
    """Discovers user-declared CubismPlugin hook methods on ``target`` keyed by Java method name."""
    discovered: dict[str, Callable[..., Any]] = {}
    for java_name in _CUBISM_HOOK_JAVA_NAMES:
        snake_name = _camel_to_snake(java_name)
        if _is_user_defined_member(target, snake_name):
            discovered[java_name] = getattr(target, snake_name)
        elif _is_user_defined_member(target, java_name):
            discovered[java_name] = getattr(target, java_name)
    return discovered


def _discover_subscribed_events(target: Any) -> list[tuple[Callable[..., Any], str, SdkEnumValue]]:
    """Scans ``target`` for ``@subscribe_event`` methods in deterministic order."""
    found: list[tuple[Callable[..., Any], str, SdkEnumValue]] = []
    for attr_name in dir(target):
        if attr_name.startswith("__"):
            continue
        member = getattr(target, attr_name, None)
        event_type_name = getattr(member, "__turboism_subscribe_event__", None)
        if callable(member) and event_type_name:
            priority = getattr(member, "__turboism_subscribe_priority__", None)
            if not isinstance(priority, SdkEnumValue):
                priority = SdkEnumValue(_EVENT_PRIORITY_TYPE, "NORMAL")
            found.append((member, str(event_type_name), priority))
    return found


def _normalize_event_priority(priority: Any) -> SdkEnumValue:
    if priority is None:
        return SdkEnumValue(_EVENT_PRIORITY_TYPE, "NORMAL")
    if isinstance(priority, SdkEnumValue):
        if priority.enum_type != _EVENT_PRIORITY_TYPE or priority.name not in _VALID_EVENT_PRIORITIES:
            raise ValueError(f"Invalid EventPriority: {priority!r}")
        return priority
    if isinstance(priority, str):
        upper = priority.strip().upper()
        if upper not in _VALID_EVENT_PRIORITIES:
            raise ValueError(f"Invalid EventPriority: {priority!r}")
        return SdkEnumValue(_EVENT_PRIORITY_TYPE, upper)
    raise ValueError(f"Invalid EventPriority: {priority!r}")


def subscribe_event(
    event_type: type[Any] | str,
    priority: Any = None,
) -> Callable[[Callable[..., None]], Callable[..., None]]:
    """Decorator marking a plugin method as an EventBus subscriber with optional ``EventPriority``."""
    type_name = event_type if isinstance(event_type, str) else getattr(event_type, "__turboism_type__", "")
    if not type_name:
        raise ValueError(f"Invalid SDK event type: {event_type!r}")
    resolved_priority = _normalize_event_priority(priority)

    def decorator(fn: Callable[..., None]) -> Callable[..., None]:
        fn.__turboism_subscribe_event__ = type_name  # type: ignore[attr-defined]
        fn.__turboism_subscribe_priority__ = resolved_priority  # type: ignore[attr-defined]
        return fn

    return decorator


def register_event_subscribers(ctx: Any, target: Any) -> list[Any]:
    """Scans ``target`` for ``@subscribe_event`` methods and subscribes them on ``ctx.event_bus()``."""
    subscribers = _discover_subscribed_events(target)
    if not subscribers:
        return []
    bus = ctx.event_bus()
    registrations: list[Any] = []
    for member, event_type_name, priority in subscribers:
        if isinstance(bus, SdkObject):
            reg = _invoke_overload(
                "dev.turboism.sdk.event.EventBus",
                "subscribe",
                bus._handle_id,
                ({"$cls": event_type_name}, priority, member),
            )
        else:
            reg = bus.subscribe({"$cls": event_type_name}, member)
        registrations.append(reg)
    return registrations


# ---------------------------------------------------------------------------
# Active Script / Plugin Context Accessors
# ---------------------------------------------------------------------------


def active_context() -> Any:
    """Returns the ``PluginContext`` bound to the active script or plugin execution."""
    ctx = getattr(_THREAD_STATE, "context", None)
    if ctx is None:
        raise RuntimeError("No active Turboism PluginContext on this thread")
    return ctx


def script_args() -> dict[str, str]:
    """Returns the immutable argument dictionary passed to ``ScriptRunRequest``."""
    args = getattr(_THREAD_STATE, "script_args", None)
    return dict(args) if isinstance(args, dict) else {}


def _current_connection() -> BridgeConnection:
    conn = getattr(_THREAD_STATE, "connection", None)
    if conn is None:
        raise RuntimeError("No active Turboism bridge connection on this thread")
    return conn


# ---------------------------------------------------------------------------
# Multiplexed Full-Duplex Binary IPC Connection
# ---------------------------------------------------------------------------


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
        self._next_cb_id = 1
        self._cb_lock = threading.Lock()
        self._handle_lock = threading.Lock()
        self._handle_proxies: weakref.WeakValueDictionary[int, SdkObject] = weakref.WeakValueDictionary()
        self._shm_ack_lock = threading.Lock()
        self._last_shm_acked_req_id = 0
        self._closed = False
        self._callback_pool_lock = threading.Lock()

    def enqueue_release(self, handle_id: int) -> None:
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

    def register_callback(self, fn: Any, owner_id: str | None = None) -> int:
        resolved_owner = owner_id if owner_id is not None else getattr(_THREAD_STATE, "owner_id", None)
        with self._cb_lock:
            cid = self._next_cb_id
            self._next_cb_id += 1
            self._callbacks[cid] = fn
            if isinstance(resolved_owner, str) and resolved_owner:
                self._owner_callbacks.setdefault(resolved_owner, set()).add(cid)
            return cid

    def release_owner_callbacks(self, owner_id: str | None) -> int:
        if not owner_id:
            return 0
        with self._cb_lock:
            cids = self._owner_callbacks.pop(owner_id, None)
            if not cids:
                return 0
            for cid in cids:
                self._callbacks.pop(cid, None)
            return len(cids)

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
        releases = self._drain_releases()
        if releases:
            frame["rel"] = releases
        payload = msgpack_encode(frame)
        header = struct.pack(">I", len(payload))
        with self._write_lock:
            self._writer.write(header)
            self._writer.write(payload)
            self._writer.flush()

    def read_frame(self) -> dict[str, Any] | None:
        header = self._read_exact(4)
        if not header:
            return None
        (length,) = struct.unpack(">I", header)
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
        chunks = bytearray()
        while len(chunks) < n:
            chunk = self._reader.read(n - len(chunks))
            if not chunk:
                if not chunks:
                    return b""
                raise EOFError("Unexpected EOF reading frame")
            chunks.extend(chunk)
        return bytes(chunks)

    def request(self, op: str, body: dict[str, Any]) -> Any:
        evt = threading.Event()
        box: list[dict[str, Any]] = []
        exec_id = getattr(_THREAD_STATE, "exec_id", None)
        with self._pending_lock:
            if self._closed:
                raise SdkException("Bridge connection is closed", code="BRIDGE_CLOSED")
            req_id = self._next_req_id
            self._next_req_id += 1
            self._pending[req_id] = (evt, box, exec_id)
        frame = {"t": op, "id": req_id, **body}
        owner_id = getattr(_THREAD_STATE, "owner_id", None)
        if isinstance(owner_id, str) and owner_id:
            frame["owner"] = owner_id
        ctx_obj = getattr(_THREAD_STATE, "context", None)
        if isinstance(ctx_obj, SdkObject):
            frame["ctx"] = ctx_obj._handle_id
        with self._shm_ack_lock:
            shm_ack = self._last_shm_acked_req_id
        if shm_ack > 0:
            frame["shmAck"] = shm_ack
        self.send_frame(frame)
        evt.wait()
        if not box:
            raise SdkException("Bridge connection closed while awaiting response", code="BRIDGE_EOF")
        resp = box[0]
        if resp.get("ok"):
            decoded = self.from_wire(resp.get("v"))
            with self._shm_ack_lock:
                if req_id > self._last_shm_acked_req_id:
                    self._last_shm_acked_req_id = req_id
            return decoded
        err = resp.get("err") or {}
        code = str(err.get("code", "SDK_ERROR"))
        msg = str(err.get("msg", "SDK call failed"))
        jtype = str(err.get("type", "java.lang.RuntimeException"))
        if code == "SCRIPT_CANCELLED":
            raise ScriptCancelledError(msg)
        exc_cls = _GENERATED_CLASSES.get(jtype)
        if isinstance(exc_cls, type) and issubclass(exc_cls, SdkException):
            raise exc_cls(msg, code=code, java_type=jtype)
        raise SdkException(msg, code=code, java_type=jtype)

    def cancel_pending_for_execution(self, exec_id: str) -> None:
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

    def invoke_method(self, method_id: int, handle_id: int | None, args: tuple[Any, ...]) -> Any:
        return self.request(
            "INV",
            {
                "m": method_id,
                "h": handle_id,
                "a": [self.to_wire(a) for a in args],
            },
        )

    def invoke_overload(self, owner: str, member: str, handle_id: int | None, args: tuple[Any, ...]) -> Any:
        return self.request(
            "OVL",
            {
                "o": owner,
                "n": member,
                "h": handle_id,
                "a": [self.to_wire(a) for a in args],
            },
        )

    def commit_transaction_batch(self, label: str, ops: list[dict[str, Any]]) -> Any:
        return self.request("TXB", {"label": label, "ops": ops})

    def to_wire(self, val: Any) -> Any:
        if val is None or isinstance(val, (bool, int, float, str, bytes, bytearray)):
            return bytes(val) if isinstance(val, bytearray) else val
        if isinstance(val, Path):
            return str(val)
        if isinstance(val, SdkObject):
            return {"$h": val._handle_id, "$t": val.__turboism_type__}
        if isinstance(val, SdkEnumValue):
            return {"$e": val.enum_type, "v": val.name}
        if isinstance(val, SdkRecord) and is_dataclass(val):
            fmap = {f.name: self.to_wire(getattr(val, f.name)) for f in fields(val)}
            return {"$r": val.__turboism_type__, "f": fmap}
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
            if "$cls" in val or "$h" in val or "$r" in val or "$e" in val or "$cb" in val or "$cbm" in val:
                return val
            return {str(k): self.to_wire(v) for k, v in val.items()}
        method_map = self._register_callback_object(val)
        if method_map:
            return {"$cbm": method_map}
        raise TypeError(f"Cannot marshal value to SDK wire format: {val!r}")

    def from_wire(self, raw: Any) -> Any:
        if raw is None or isinstance(raw, (bool, int, float, str, bytes)):
            return raw
        if isinstance(raw, list):
            return [self.from_wire(x) for x in raw]
        if isinstance(raw, dict):
            if "$h" in raw:
                hid = int(raw["$h"])
                tname = str(raw.get("$t", ""))
                with self._handle_lock:
                    existing = self._handle_proxies.get(hid)
                    if existing is not None:
                        return existing
                    cls = _GENERATED_CLASSES.get(tname)
                    if isinstance(cls, type) and issubclass(cls, SdkObject):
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
                if ecls is not None and hasattr(ecls, ename):
                    return getattr(ecls, ename)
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
            return {k: self.from_wire(v) for k, v in raw.items()}
        return raw

    def dispatch_loop(
        self,
        run_handler: Callable[[dict[str, Any]], None],
        plugin_handler: Callable[[dict[str, Any]], None] | None = None,
        cancel_handler: Callable[[str], None] | None = None,
    ) -> None:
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
                elif ftype == "RUN":
                    threading.Thread(target=run_handler, args=(frame,), daemon=True).start()
                elif ftype == "CANCEL":
                    exec_id = str(frame.get("execId") or "")
                    if exec_id:
                        self.cancel_pending_for_execution(exec_id)
                        if cancel_handler is not None:
                            cancel_handler(exec_id)
                elif ftype in ("PL_INIT", "PL_ENABLE", "PL_DISABLE", "PL_SHUTDOWN") and plugin_handler is not None:
                    threading.Thread(target=plugin_handler, args=(frame,), daemon=True).start()
                elif ftype == "CB":
                    threading.Thread(target=self._handle_callback_frame, args=(frame,), daemon=True).start()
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

    def _handle_callback_frame(self, frame: dict[str, Any]) -> None:
        cb_id = int(frame["cb"])
        req_id = frame.get("id")
        method_name = frame.get("m")
        one_way = bool(frame.get("async", True))
        ctx_handle = frame.get("ctx")
        owner_id = frame.get("owner")
        with self._cb_lock:
            target = self._callbacks.get(cb_id)
        if target is None:
            if not one_way and req_id is not None:
                self.send_frame({"t": "CBR", "id": req_id, "ok": False, "msg": f"Unknown callback {cb_id}"})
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
        _THREAD_STATE.connection = self
        _THREAD_STATE.exec_id = None
        _THREAD_STATE.owner_id = str(owner_id) if isinstance(owner_id, str) and owner_id else None
        if ctx_handle is not None:
            _THREAD_STATE.context = self.from_wire({"$h": int(ctx_handle), "$t": "dev.turboism.sdk.plugin.PluginContext"})
        try:
            args = [self.from_wire(a) for a in (frame.get("a") or [])]
            res = fn(*args)
            if not one_way and req_id is not None:
                self.send_frame({"t": "CBR", "id": req_id, "ok": True, "v": self.to_wire(res)})
        except Exception as exc:  # noqa: BLE001
            if not one_way and req_id is not None:
                self.send_frame({"t": "CBR", "id": req_id, "ok": False, "msg": f"{type(exc).__name__}: {exc}"})
            else:
                traceback.print_exc(file=sys.__stderr__)
                sys.__stderr__.flush()


# ---------------------------------------------------------------------------
# Companion Worker Process Entrypoint
# ---------------------------------------------------------------------------


def _connect_endpoint(endpoint: str) -> tuple[io.BufferedReader, io.BufferedWriter, Any]:
    if endpoint.startswith("unix://"):
        sock_path = endpoint[len("unix://"):]
        sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        sock.connect(sock_path)
        return sock.makefile("rb"), sock.makefile("wb"), sock
    if endpoint.startswith("pipe://"):
        pipe_path = endpoint[len("pipe://"):]
        handle = open(pipe_path, "r+b", buffering=0)  # noqa: SIM115
        return io.BufferedReader(handle), io.BufferedWriter(handle), handle
    if endpoint.startswith("tcp://"):
        host_port = endpoint[len("tcp://"):]
        host, port_s = host_port.rsplit(":", 1)
        sock = socket.create_connection((host, int(port_s)), timeout=15.0)
        sock.settimeout(None)
        return sock.makefile("rb"), sock.makefile("wb"), sock
    raise ValueError(f"Unsupported endpoint URI: {endpoint}")


class _ThreadIsolatedStream(io.TextIOBase):
    """Captures print/stdout/stderr per script execution thread without cross-talk."""

    def __init__(self, fallback: Any, attr: str) -> None:
        self._fallback = fallback
        self._attr = attr

    def write(self, s: str) -> int:
        buf = getattr(_THREAD_STATE, self._attr, None)
        if buf is not None:
            return buf.write(s)
        return self._fallback.write(s)

    def flush(self) -> None:
        buf = getattr(_THREAD_STATE, self._attr, None)
        if buf is not None:
            buf.flush()


def run_worker_main(endpoint: str, auth_token: str) -> int:
    # Eagerly import top-level turboism package so generated classes register themselves
    import turboism  # noqa: F401

    reader, writer, resource = _connect_endpoint(endpoint)
    sys.stdout = _ThreadIsolatedStream(sys.__stdout__, "stdout_buf")  # type: ignore[assignment]
    sys.stderr = _ThreadIsolatedStream(sys.__stderr__, "stderr_buf")  # type: ignore[assignment]
    conn = BridgeConnection(reader, writer)
    try:
        conn.send_frame(
            {
                "t": "HELLO",
                "v": PROTOCOL_VERSION,
                "tok": auth_token,
                "py": sys.version.split()[0],
                "np": _np is not None,
            }
        )

        active_exec_threads: dict[str, int] = {}
        active_exec_lock = threading.Lock()
        set_async_exc = ctypes.pythonapi.PyThreadState_SetAsyncExc
        set_async_exc.argtypes = (ctypes.c_ulong, ctypes.py_object)
        set_async_exc.restype = ctypes.c_int

        def cancel_run(exec_id: str) -> None:
            with active_exec_lock:
                tid = active_exec_threads.get(exec_id)
            if tid is None:
                return
            with contextlib.suppress(Exception):
                modified = set_async_exc(ctypes.c_ulong(tid), ctypes.py_object(ScriptCancelledError))
                if modified > 1:
                    set_async_exc(ctypes.c_ulong(tid), ctypes.py_object())

        def execute_run(frame: dict[str, Any]) -> None:
            exec_id = str(frame["execId"])
            owner_id = str(frame.get("owner") or "")
            source = str(frame["src"])
            script_path = str(frame.get("path") or f"<turboism:{frame.get('scriptId', 'script')}>")
            ctx_handle = int(frame["ctx"])
            args_map = dict(frame.get("args") or {})
            out_buf = io.StringIO()
            err_buf = io.StringIO()
            _THREAD_STATE.connection = conn
            _THREAD_STATE.exec_id = exec_id
            _THREAD_STATE.owner_id = owner_id or None
            _THREAD_STATE.script_args = args_map
            _THREAD_STATE.stdout_buf = out_buf
            _THREAD_STATE.stderr_buf = err_buf
            tid = threading.get_ident()
            with active_exec_lock:
                active_exec_threads[exec_id] = tid
            ctx_obj = conn.from_wire({"$h": ctx_handle, "$t": "dev.turboism.sdk.plugin.PluginContext"})
            _THREAD_STATE.context = ctx_obj
            script_dir = str(Path(script_path).parent) if script_path and not script_path.startswith("<") else ""
            if script_dir and script_dir not in sys.path:
                sys.path.insert(0, script_dir)
            env: dict[str, Any] = {
                "__name__": "__main__",
                "__file__": script_path,
                "context": ctx_obj,
                "ctx": ctx_obj,
                "args": args_map,
                "authoring_transaction": authoring_transaction,
                "subscribe_event": subscribe_event,
                "register_event_subscribers": register_event_subscribers,
            }
            try:
                compiled = compile(source, script_path, "exec")
                exec(compiled, env, env)  # noqa: S102
                combined_out = out_buf.getvalue()
                if err_buf.getvalue():
                    combined_out = (combined_out + "\n" + err_buf.getvalue()).lstrip("\n")
                conn.send_frame({"t": "DONE", "execId": exec_id, "ok": True, "out": combined_out[:262144]})
            except ScriptCancelledError as cancelled:
                combined_out = (out_buf.getvalue() + "\n" + err_buf.getvalue()).strip()
                with contextlib.suppress(Exception):
                    conn.send_frame(
                        {
                            "t": "DONE",
                            "execId": exec_id,
                            "ok": False,
                            "code": "SCRIPT_CANCELLED",
                            "msg": str(cancelled)[:2048],
                            "out": combined_out[:262144],
                        }
                    )
            except SdkException as sdk_err:
                combined_out = (out_buf.getvalue() + "\n" + err_buf.getvalue()).strip()
                conn.send_frame(
                    {
                        "t": "DONE",
                        "execId": exec_id,
                        "ok": False,
                        "code": sdk_err.code,
                        "msg": str(sdk_err)[:2048],
                        "out": combined_out[:262144],
                    }
                )
            except BaseException as err:  # noqa: BLE001
                tb_text = "".join(traceback.format_exception(type(err), err, err.__traceback__))
                combined_out = (out_buf.getvalue() + "\n" + err_buf.getvalue() + "\n" + tb_text).strip()
                conn.send_frame(
                    {
                        "t": "DONE",
                        "execId": exec_id,
                        "ok": False,
                        "code": "PYTHON_EXECUTION_FAILED",
                        "msg": f"{type(err).__name__}: {err}"[:2048],
                        "out": combined_out[:262144],
                    }
                )
            finally:
                with active_exec_lock:
                    active_exec_threads.pop(exec_id, None)
                _THREAD_STATE.exec_id = None
                _THREAD_STATE.owner_id = None
                _THREAD_STATE.stdout_buf = None
                _THREAD_STATE.stderr_buf = None

        plugins: dict[str, tuple[Any, Any, str | None]] = {}
        plugin_event_regs: dict[str, list[Any]] = {}
        plugins_lock = threading.Lock()
        plugin_gen = [0]

        def close_plugin_event_regs(plugin_key: str) -> None:
            with plugins_lock:
                regs = plugin_event_regs.pop(plugin_key, None)
            if not regs:
                return
            for reg in reversed(regs):
                with contextlib.suppress(Exception):
                    reg.close()

        def resolve_plugin_target(mod: Any, symbol: str) -> Any:
            if symbol:
                if not hasattr(mod, symbol):
                    raise AttributeError(f"Python plugin entrypoint symbol not found: {symbol}")
                attr = getattr(mod, symbol)
                return attr() if callable(attr) else attr
            if any(callable(getattr(mod, hook, None)) for hook in ("init", "enable", "disable", "shutdown")):
                return mod
            factory = getattr(mod, "create_plugin", None)
            if callable(factory):
                return factory()
            plugin_cls = getattr(mod, "Plugin", None)
            if isinstance(plugin_cls, type):
                return plugin_cls()
            if _discover_declared_hooks(mod) or _discover_subscribed_events(mod):
                return mod
            raise ValueError(
                "Python plugin module must define init/enable/disable/shutdown functions, create_plugin(), or a Plugin class"
            )

        def execute_plugin_lifecycle(frame: dict[str, Any]) -> None:
            ftype = str(frame["t"])
            req_id = int(frame["id"])
            plugin_key = str(frame["pluginKey"])
            _THREAD_STATE.connection = conn
            _THREAD_STATE.exec_id = None
            _THREAD_STATE.script_args = {}
            try:
                if ftype == "PL_INIT":
                    entry_path = Path(str(frame["path"]))
                    entry_symbol = str(frame.get("symbol") or "").strip()
                    owner_id = str(frame.get("owner") or "") or None
                    ctx_handle = int(frame["ctx"])
                    ctx_obj = conn.from_wire({"$h": ctx_handle, "$t": "dev.turboism.sdk.plugin.PluginContext"})
                    _THREAD_STATE.context = ctx_obj
                    _THREAD_STATE.owner_id = owner_id
                    plugin_dir = str(entry_path.parent)
                    if plugin_dir and plugin_dir not in sys.path:
                        sys.path.insert(0, plugin_dir)
                    with plugins_lock:
                        plugin_gen[0] += 1
                        mod_name = f"_turboism_pyplugin_{plugin_gen[0]}"
                    spec = importlib.util.spec_from_file_location(mod_name, str(entry_path))
                    if spec is None or spec.loader is None:
                        raise ImportError(f"Could not load Python plugin module: {entry_path}")
                    mod = importlib.util.module_from_spec(spec)
                    sys.modules[mod_name] = mod
                    spec.loader.exec_module(mod)
                    target = resolve_plugin_target(mod, entry_symbol)
                    with plugins_lock:
                        plugins[plugin_key] = (target, ctx_obj, owner_id)
                    init_fn = getattr(target, "init", None)
                    if callable(init_fn):
                        init_fn(ctx_obj)
                    declared_hooks = _discover_declared_hooks(target)
                    hook_ids = {
                        java_name: conn.register_callback(hook_fn, owner_id=owner_id)
                        for java_name, hook_fn in declared_hooks.items()
                    }
                    subscribed_types = sorted({etype for _fn, etype, _prio in _discover_subscribed_events(target)})
                    conn.send_frame(
                        {
                            "t": "PL_RES",
                            "id": req_id,
                            "ok": True,
                            "hooks": hook_ids,
                            "subscribedEvents": subscribed_types,
                        }
                    )
                elif ftype == "PL_ENABLE":
                    with plugins_lock:
                        entry = plugins.get(plugin_key)
                    if entry is None:
                        raise RuntimeError(f"Python plugin is not initialized: {plugin_key}")
                    target, ctx_obj, owner_id = entry
                    _THREAD_STATE.context = ctx_obj
                    _THREAD_STATE.owner_id = owner_id
                    close_plugin_event_regs(plugin_key)
                    regs = register_event_subscribers(ctx_obj, target)
                    if regs:
                        with plugins_lock:
                            plugin_event_regs[plugin_key] = regs
                    enable_fn = getattr(target, "enable", None)
                    if callable(enable_fn):
                        enable_fn()
                    conn.send_frame({"t": "PL_RES", "id": req_id, "ok": True})
                elif ftype == "PL_DISABLE":
                    with plugins_lock:
                        entry = plugins.get(plugin_key)
                    if entry is not None:
                        target, ctx_obj, owner_id = entry
                        _THREAD_STATE.context = ctx_obj
                        _THREAD_STATE.owner_id = owner_id
                        close_plugin_event_regs(plugin_key)
                        disable_fn = getattr(target, "disable", None)
                        if callable(disable_fn):
                            disable_fn()
                    conn.send_frame({"t": "PL_RES", "id": req_id, "ok": True})
                elif ftype == "PL_SHUTDOWN":
                    with plugins_lock:
                        entry = plugins.pop(plugin_key, None)
                    if entry is not None:
                        target, ctx_obj, owner_id = entry
                        _THREAD_STATE.context = ctx_obj
                        _THREAD_STATE.owner_id = owner_id
                        close_plugin_event_regs(plugin_key)
                        try:
                            shutdown_fn = getattr(target, "shutdown", None)
                            if callable(shutdown_fn):
                                shutdown_fn()
                        finally:
                            conn.release_owner_callbacks(owner_id)
                    conn.send_frame({"t": "PL_RES", "id": req_id, "ok": True})
            except SdkException as sdk_err:
                conn.send_frame(
                    {
                        "t": "PL_RES",
                        "id": req_id,
                        "ok": False,
                        "code": sdk_err.code,
                        "msg": str(sdk_err)[:2048],
                    }
                )
            except BaseException as err:  # noqa: BLE001
                tb_text = "".join(traceback.format_exception(type(err), err, err.__traceback__))
                conn.send_frame(
                    {
                        "t": "PL_RES",
                        "id": req_id,
                        "ok": False,
                        "code": "PYTHON_PLUGIN_LIFECYCLE_FAILED",
                        "msg": f"{type(err).__name__}: {err}\n{tb_text}"[:4096],
                    }
                )
            finally:
                _THREAD_STATE.owner_id = None

        conn.dispatch_loop(execute_run, execute_plugin_lifecycle, cancel_run)
    finally:
        _SHM_CACHE.close_all()
        with contextlib.suppress(Exception):
            writer.close()
        with contextlib.suppress(Exception):
            reader.close()
        with contextlib.suppress(Exception):
            resource.close()
    return 0


def main() -> int:
    auth_token = os.environ.pop(ENV_AUTH_TOKEN, "")
    if len(sys.argv) < 2 or not auth_token:
        print(f"Usage: {ENV_AUTH_TOKEN}=<token> python -m turboism._runtime <endpoint>", file=sys.stderr)
        return 2
    return run_worker_main(sys.argv[1], auth_token)


if __name__ == "__main__":
    # Import via canonical module name so sys.modules["turboism._runtime"] is the sole singleton instance
    import turboism._runtime as _canonical_runtime

    raise SystemExit(_canonical_runtime.main())
