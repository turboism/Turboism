"""Wire protocol constants, custom-event payload codec, host-path string, and MessagePack codec."""

from __future__ import annotations

import struct
import weakref
from typing import TYPE_CHECKING, Any, TypeVar

if TYPE_CHECKING:
    from ._runtime_transport import BridgeConnection

_T = TypeVar("_T")

PROTOCOL_VERSION = 2
MIN_PROTOCOL_VERSION = 2
MAX_PROTOCOL_VERSION = 3
MAX_FRAME_BYTES = 16 * 1024 * 1024
ENV_AUTH_TOKEN = "TURBOISM_PYTHON_AUTH_TOKEN"
_RESERVED_WIRE_TAGS = frozenset(
    {
        "$h",
        "$t",
        "$e",
        "$r",
        "$cls",
        "$cb",
        "$cbm",
        "$shm",
        "$arr",
        "$err",
        "$map",
        "$tx_ref",
        "$fut",
        "$stream",
        "$p",
    }
)
_MAX_CUSTOM_EVENT_PAYLOAD_DEPTH = 16
_CAPABILITY_EVENT_BUS_SUBSCRIBE_DESCRIPTOR = "event_bus.subscribe_descriptor"


class _WireClassRef:
    """Internal wire marker wrapping a JVM binary class name for ``{"$cls": ...}`` encoding."""

    __slots__ = ("class_name",)

    def __init__(self, class_name: str) -> None:
        self.class_name = class_name

    def __eq__(self, other: object) -> bool:
        return isinstance(other, _WireClassRef) and self.class_name == other.class_name

    def __repr__(self) -> str:
        return f"_WireClassRef({self.class_name!r})"


class _WireValue:
    """Internal wire marker carrying a value already encoded into Bridge Protocol v2 wire format."""

    __slots__ = ("value",)

    def __init__(self, value: Any) -> None:
        self.value = value

    def __eq__(self, other: object) -> bool:
        return isinstance(other, _WireValue) and self.value == other.value

    def __repr__(self) -> str:
        return f"_WireValue({self.value!r})"


class _HostPathStr(str):
    """Immutable ``str`` subclass carrying a host-issued session path token for safe round-tripping."""

    _host_path_conn_ref: weakref.ReferenceType[BridgeConnection]
    _host_path_token: str

    def __new__(cls, display: str, conn: BridgeConnection, token: str) -> _HostPathStr:
        instance = super().__new__(cls, display)
        object.__setattr__(instance, "_host_path_conn_ref", weakref.ref(conn))
        object.__setattr__(instance, "_host_path_token", token)
        return instance

    def __setattr__(self, name: str, value: Any) -> None:
        raise AttributeError("_HostPathStr is immutable")

    def __delattr__(self, name: str) -> None:
        raise AttributeError("_HostPathStr is immutable")


def _encode_custom_event_map(source: dict[Any, Any], depth: int, path: str) -> dict[str, Any]:
    if depth > _MAX_CUSTOM_EVENT_PAYLOAD_DEPTH:
        raise ValueError(
            f"PluginCustomEvent payload nesting depth exceeds maximum of "
            f"{_MAX_CUSTOM_EVENT_PAYLOAD_DEPTH} at {path}"
        )
    has_reserved_key = False
    for key in source:
        if not isinstance(key, str) or isinstance(key, _HostPathStr):
            raise TypeError(
                f"PluginCustomEvent payload map keys must be plain str "
                f"(got {type(key).__name__} at {path})"
            )
        if key in _RESERVED_WIRE_TAGS:
            has_reserved_key = True
    if not has_reserved_key:
        return {
            key: _encode_custom_event_value(val, depth + 1, f"{path}.{key}")
            for key, val in source.items()
        }
    return {
        "$map": [
            [key, _encode_custom_event_value(val, depth + 1, f"{path}.{key}")]
            for key, val in source.items()
        ]
    }


def _encode_custom_event_list(source: list[Any], depth: int, path: str) -> list[Any]:
    if depth > _MAX_CUSTOM_EVENT_PAYLOAD_DEPTH:
        raise ValueError(
            f"PluginCustomEvent payload nesting depth exceeds maximum of "
            f"{_MAX_CUSTOM_EVENT_PAYLOAD_DEPTH} at {path}"
        )
    return [
        _encode_custom_event_value(item, depth + 1, f"{path}[{idx}]")
        for idx, item in enumerate(source)
    ]


def _encode_custom_event_value(value: Any, depth: int, path: str) -> Any:
    if value is None:
        return None
    if isinstance(value, _HostPathStr):
        raise TypeError(
            f"Unsupported PluginCustomEvent payload value type at {path}: "
            f"_HostPathStr (host paths are forbidden)"
        )
    if isinstance(value, (bool, int, float, str)):
        return value
    if isinstance(value, bytes):
        return value
    if isinstance(value, bytearray):
        return bytes(value)
    if isinstance(value, list):
        return _encode_custom_event_list(value, depth, path)
    if isinstance(value, dict):
        return _encode_custom_event_map(value, depth, path)
    raise TypeError(
        f"Unsupported PluginCustomEvent payload value type at {path}: {type(value).__name__}"
    )


def _encode_custom_event_payload(payload: Any) -> dict[str, Any] | None:
    """Validate and encode a pure-data ``PluginCustomEvent`` payload for Bridge Protocol v2.

    Mirrors ``dev.turboism.sdk.event.PluginCustomEvent`` pure-data rules: only ``None``,
    ``bool``, ``int``, ``float``, plain ``str`` (excluding ``_HostPathStr``), ``bytes``,
    ``bytearray`` (coerced to ``bytes``), ``list``, and plain-``str``-keyed ``dict`` are
    accepted up to ``_MAX_CUSTOM_EVENT_PAYLOAD_DEPTH``. Dictionaries containing any
    ``_RESERVED_WIRE_TAGS`` key are escaped with ``{"$map": [[k, v], ...]}``.
    """
    if payload is None:
        return None
    if not isinstance(payload, dict):
        raise TypeError(
            f"PluginCustomEvent payload must be a dict[str, Any] or None, "
            f"got {type(payload).__name__}"
        )
    return _encode_custom_event_map(payload, 1, "payload")


def _wrap_custom_event_payload(payload: Any) -> _WireValue:
    """Validate and wrap a custom event payload as a pre-encoded wire value."""
    return _WireValue(_encode_custom_event_payload(payload))


try:
    import numpy as _np  # type: ignore[import-not-found]
except ImportError:  # pragma: no cover - optional scientific runtime
    _np = None


# ---------------------------------------------------------------------------
# Pure-Python MessagePack v5 Encoder / Decoder (zero third-party dependency)
# ---------------------------------------------------------------------------

_PACK_INTO_U32 = struct.Struct(">I").pack_into
_UNPACK_U32 = struct.Struct(">I").unpack
_PACK_BB = struct.Struct(">BB").pack
_PACK_BH = struct.Struct(">BH").pack
_PACK_BI = struct.Struct(">BI").pack
_PACK_Bb = struct.Struct(">Bb").pack
_PACK_Bh = struct.Struct(">Bh").pack
_PACK_Bi = struct.Struct(">Bi").pack
_PACK_Bq = struct.Struct(">Bq").pack
_PACK_Bd = struct.Struct(">Bd").pack

_UNPACK_FROM_H = struct.Struct(">H").unpack_from
_UNPACK_FROM_I = struct.Struct(">I").unpack_from
_UNPACK_FROM_Q = struct.Struct(">Q").unpack_from
_UNPACK_FROM_b = struct.Struct(">b").unpack_from
_UNPACK_FROM_h = struct.Struct(">h").unpack_from
_UNPACK_FROM_i = struct.Struct(">i").unpack_from
_UNPACK_FROM_q = struct.Struct(">q").unpack_from
_UNPACK_FROM_f = struct.Struct(">f").unpack_from
_UNPACK_FROM_d = struct.Struct(">d").unpack_from

_MAX_REUSABLE_SEND_BUF_BYTES = 64 * 1024

_PREENCODED_STR: dict[str, bytes] = {
    s: bytes((0xA0 | len(b),)) + b
    for s in (
        "t",
        "id",
        "ok",
        "v",
        "RES",
        "INV",
        "OVL",
        "TXB",
        "relCbs",
        "err",
        "m",
        "h",
        "a",
        "o",
        "n",
        "rel",
        "owner",
        "ctx",
        "cbReq",
        "shmAck",
        "label",
        "ops",
        "kind",
        "code",
        "msg",
        "type",
        "fields",
        "$h",
        "$r",
        "$e",
        "$cb",
        "$cbm",
        "$cls",
        "$shm",
        "$fut",
        "$stream",
        "$arr",
        "$map",
        "$p",
        "$t",
        "$err",
        "$tx_ref",
        "PING",
        "PONG",
        "BYE",
        "CBR",
        "FUT_CANCEL",
        "STREAM_READ",
        "STREAM_CLOSE",
    )
    for b in (s.encode("utf-8"),)
}


def msgpack_encode(obj: Any) -> bytes:
    """Encode a Python value into a MessagePack byte frame bounded by ``MAX_FRAME_BYTES``."""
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
        return
    if val is True:
        buf.append(0xC3)
        return
    if val is False:
        buf.append(0xC2)
        return
    val_type = type(val)
    if val_type is str or isinstance(val, str):
        cached = _PREENCODED_STR.get(val)
        if cached is not None:
            buf.extend(cached)
            return
        raw = val.encode("utf-8")
        n = len(raw)
        if n <= 31:
            buf.append(0xA0 | n)
        elif n <= 0xFF:
            buf.extend(_PACK_BB(0xD9, n))
        elif n <= 0xFFFF:
            buf.extend(_PACK_BH(0xDA, n))
        else:
            buf.extend(_PACK_BI(0xDB, n))
        buf.extend(raw)
    elif val_type is int or isinstance(val, int):
        if 0 <= val <= 0x7F:
            buf.append(val)
        elif -32 <= val < 0:
            buf.append(val & 0xFF)
        elif 0 <= val <= 0xFF:
            buf.extend(_PACK_BB(0xCC, val))
        elif 0 <= val <= 0xFFFF:
            buf.extend(_PACK_BH(0xCD, val))
        elif 0 <= val <= 0xFFFFFFFF:
            buf.extend(_PACK_BI(0xCE, val))
        elif -128 <= val <= 127:
            buf.extend(_PACK_Bb(0xD0, val))
        elif -32768 <= val <= 32767:
            buf.extend(_PACK_Bh(0xD1, val))
        elif -2147483648 <= val <= 2147483647:
            buf.extend(_PACK_Bi(0xD2, val))
        else:
            buf.extend(_PACK_Bq(0xD3, val))
    elif val_type is float or isinstance(val, float):
        buf.extend(_PACK_Bd(0xCB, val))
    elif val_type is list or val_type is tuple or isinstance(val, (list, tuple)):
        n = len(val)
        if n <= 15:
            buf.append(0x90 | n)
        elif n <= 0xFFFF:
            buf.extend(_PACK_BH(0xDC, n))
        else:
            buf.extend(_PACK_BI(0xDD, n))
        next_depth = depth + 1
        for item in val:
            _pack(buf, item, next_depth)
    elif val_type is dict or isinstance(val, dict):
        n = len(val)
        if n <= 15:
            buf.append(0x80 | n)
        elif n <= 0xFFFF:
            buf.extend(_PACK_BH(0xDE, n))
        else:
            buf.extend(_PACK_BI(0xDF, n))
        next_depth = depth + 1
        for k, v in val.items():
            _pack(buf, k, next_depth)
            _pack(buf, v, next_depth)
    elif isinstance(val, (bytes, bytearray, memoryview)):
        raw_b = val if isinstance(val, (bytes, bytearray)) else bytes(val)
        n = len(raw_b)
        if n <= 0xFF:
            buf.extend(_PACK_BB(0xC4, n))
        elif n <= 0xFFFF:
            buf.extend(_PACK_BH(0xC5, n))
        else:
            buf.extend(_PACK_BI(0xC6, n))
        buf.extend(raw_b)
    else:
        raise TypeError(f"Unsupported MessagePack type: {type(val)!r}")


def msgpack_decode(data: bytes | memoryview) -> Any:
    """Decode a complete MessagePack byte frame into Python objects."""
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
        return bytes(mv[pos : pos + n]).decode("utf-8"), pos + n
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
        return bytes(mv[pos : pos + n]), pos + n
    if b == 0xC5:
        (n,) = _UNPACK_FROM_H(mv, pos)
        pos += 2
        return bytes(mv[pos : pos + n]), pos + n
    if b == 0xC6:
        (n,) = _UNPACK_FROM_I(mv, pos)
        pos += 4
        return bytes(mv[pos : pos + n]), pos + n
    if b == 0xCA:
        (v,) = _UNPACK_FROM_f(mv, pos)
        return float(v), pos + 4
    if b == 0xCB:
        (v,) = _UNPACK_FROM_d(mv, pos)
        return float(v), pos + 8
    if b == 0xCC:
        return mv[pos], pos + 1
    if b == 0xCD:
        (v,) = _UNPACK_FROM_H(mv, pos)
        return v, pos + 2
    if b == 0xCE:
        (v,) = _UNPACK_FROM_I(mv, pos)
        return v, pos + 4
    if b == 0xCF:
        (v,) = _UNPACK_FROM_Q(mv, pos)
        return v, pos + 8
    if b == 0xD0:
        (v,) = _UNPACK_FROM_b(mv, pos)
        return v, pos + 1
    if b == 0xD1:
        (v,) = _UNPACK_FROM_h(mv, pos)
        return v, pos + 2
    if b == 0xD2:
        (v,) = _UNPACK_FROM_i(mv, pos)
        return v, pos + 4
    if b == 0xD3:
        (v,) = _UNPACK_FROM_q(mv, pos)
        return v, pos + 8
    if b == 0xD9:
        n = mv[pos]
        pos += 1
        return bytes(mv[pos : pos + n]).decode("utf-8"), pos + n
    if b == 0xDA:
        (n,) = _UNPACK_FROM_H(mv, pos)
        pos += 2
        return bytes(mv[pos : pos + n]).decode("utf-8"), pos + n
    if b == 0xDB:
        (n,) = _UNPACK_FROM_I(mv, pos)
        pos += 4
        return bytes(mv[pos : pos + n]).decode("utf-8"), pos + n
    if b == 0xDC:
        (n,) = _UNPACK_FROM_H(mv, pos)
        return _unpack_array(mv, pos + 2, n, depth + 1)
    if b == 0xDD:
        (n,) = _UNPACK_FROM_I(mv, pos)
        return _unpack_array(mv, pos + 4, n, depth + 1)
    if b == 0xDE:
        (n,) = _UNPACK_FROM_H(mv, pos)
        return _unpack_map(mv, pos + 2, n, depth + 1)
    if b == 0xDF:
        (n,) = _UNPACK_FROM_I(mv, pos)
        return _unpack_map(mv, pos + 4, n, depth + 1)
    raise ValueError(f"Unsupported MessagePack tag 0x{b:02X}")


def _unpack_array(mv: memoryview, pos: int, count: int, depth: int) -> tuple[list[Any], int]:
    out: list[Any] = []
    for _ in range(count):
        item, pos = _unpack(mv, pos, depth)
        out.append(item)
    return out, pos


def _unpack_map(mv: memoryview, pos: int, count: int, depth: int) -> tuple[dict[Any, Any], int]:
    out: dict[Any, Any] = {}
    for _ in range(count):
        k, pos = _unpack(mv, pos, depth)
        v, pos = _unpack(mv, pos, depth)
        out[k] = v
    return out, pos
