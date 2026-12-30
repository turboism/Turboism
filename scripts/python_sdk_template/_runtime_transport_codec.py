"""Bridge Protocol v2 wire value marshaling mixin for ``BridgeConnection``."""

from __future__ import annotations

import functools
import threading
import types
import weakref
from dataclasses import fields, is_dataclass
from pathlib import Path
from typing import TYPE_CHECKING, Any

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
    _GENERATED_CLASSES,
    DEFAULT_STREAM_CHUNK_BYTES,
    _np,
)
from ._runtime_streams_tx import (
    SdkFuture,
    SdkInputStream,
    SharedArrayView,
)
from ._runtime_wire import (
    _RESERVED_WIRE_TAGS,
    _HostPathStr,
    _WireClassRef,
    _WireValue,
)

if TYPE_CHECKING:
    from ._runtime_transport import BridgeConnection


class _BridgeCodecMixin:
    """Wire value encoding (``to_wire``) and decoding (``from_wire``) for ``BridgeConnection``."""

    if TYPE_CHECKING:
        _handle_lock: threading.Lock
        _handle_proxies: weakref.WeakValueDictionary[int, SdkObject]

        def register_callback(
            self, fn: Any, owner_id: str | None = None, phase: str | None = None
        ) -> int:
            """Register a Python callable as a host-invokable callback."""
            ...

        def _register_callback_object(self, val: Any) -> dict[str, int]: ...

        def _register_or_resolve_future(self, raw: dict[str, Any]) -> SdkFuture[Any]: ...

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
        conn: BridgeConnection = self  # type: ignore[assignment]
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
                return SdkInputStream(sid, conn, default_chunk_size=chunk_size)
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
                        SdkObject.__init__(obj, hid, conn)
                    else:
                        obj = SdkObject(hid, conn)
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
                return _HostPathStr(raw["v"], conn, raw["$p"])
            return {self.from_wire(k): self.from_wire(v) for k, v in raw.items()}
        return raw
