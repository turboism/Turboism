"""SDK proxy classes (SdkObject, SdkRecord, SdkEnum), exceptions, and invocation helpers."""

from __future__ import annotations

import warnings
import weakref
from dataclasses import fields, is_dataclass
from typing import TYPE_CHECKING, Any, ClassVar, TypeVar

from ._runtime_state import (
    _GENERATED_CLASSES,
    _THREAD_STATE,
    _current_connection,
)

if TYPE_CHECKING:
    from typing import TypeGuard

    from ._runtime_streams_tx import DeferredAuthoringTransaction
    from ._runtime_transport import BridgeConnection

_TClosable = TypeVar("_TClosable", bound="ClosableSdkObject")


class SdkException(RuntimeError):
    """Base exception representing a typed host SDK failure."""

    __turboism_type__: ClassVar[str] = "java.lang.Exception"

    def __init__(
        self,
        message: str = "",
        code: str = "SDK_ERROR",
        java_type: str = "",
        *,
        fields: dict[str, Any] | None = None,
    ) -> None:
        super().__init__(message)
        self._error_code = code
        self.java_type = java_type or self.__turboism_type__
        self._sdk_fields: dict[str, Any] = dict(fields) if fields else {}

    @property
    def code(self) -> str:
        """Return the wire error code associated with this host SDK exception."""
        return self._error_code


class ScriptCancelledError(SdkException):
    """Raised asynchronously inside a running script thread when the host cancels it."""

    def __init__(self, message: str = "Python script execution was cancelled.") -> None:
        super().__init__(
            message,
            code="SCRIPT_CANCELLED",
            java_type="java.util.concurrent.CancellationException",
        )


def _invoke_value_receiver(
    receiver: Any,
    method_id: int,
    args: tuple[Any, ...],
    *,
    read_only: bool = False,
    return_type: str = "",
) -> Any:
    conn = _current_connection()
    recorder = getattr(_THREAD_STATE, "tx_recorder", None)
    if recorder is not None and not read_only:
        return recorder.record_call(
            method_id=method_id,
            handle_id=conn.to_wire(receiver),
            args=args,
            return_type=return_type,
        )
    _assert_no_uncommitted_tx_ref((receiver, *args))
    return conn.invoke_method(method_id=method_id, handle_id=conn.to_wire(receiver), args=args)


def _invoke_value_receiver_overload(
    receiver: Any,
    owner: str,
    member: str,
    args: tuple[Any, ...],
    *,
    read_only: bool = False,
    return_type: str = "",
) -> Any:
    conn = _current_connection()
    recorder = getattr(_THREAD_STATE, "tx_recorder", None)
    if recorder is not None and not read_only:
        return recorder.record_overload(
            owner=owner,
            member=member,
            handle_id=conn.to_wire(receiver),
            args=args,
            return_type=return_type,
        )
    _assert_no_uncommitted_tx_ref((receiver, *args))
    return conn.invoke_overload(
        owner=owner, member=member, handle_id=conn.to_wire(receiver), args=args
    )


class SdkEnum:
    """Base class for generated SDK enum types and wire-aware enum constant tokens."""

    __turboism_type__: ClassVar[str] = ""

    def __init__(self, enum_type: str, name: str) -> None:
        self.enum_type = enum_type
        self.name = name

    def __repr__(self) -> str:
        short = self.enum_type.rsplit(".", 1)[-1]
        return f"{short}.{self.name}"

    def __eq__(self, other: object) -> bool:
        if isinstance(other, SdkEnum):
            return self.enum_type == other.enum_type and self.name == other.name
        if isinstance(other, str):
            return self.name == other
        return False

    def __hash__(self) -> int:
        return hash((self.enum_type, self.name))

    def _invoke(
        self,
        method_id: int,
        args: tuple[Any, ...],
        *,
        read_only: bool = False,
        return_type: str = "",
    ) -> Any:
        return _invoke_value_receiver(
            self,
            method_id,
            args,
            read_only=read_only,
            return_type=return_type,
        )

    def _invoke_overload(
        self,
        owner: str,
        member: str,
        args: tuple[Any, ...],
        *,
        read_only: bool = False,
        return_type: str = "",
    ) -> Any:
        return _invoke_value_receiver_overload(
            self,
            owner,
            member,
            args,
            read_only=read_only,
            return_type=return_type,
        )


class SdkEnumValue(SdkEnum):
    """Wire-aware enum constant token."""

    def __init__(self, enum_type: str, name: str) -> None:
        super().__init__(enum_type, name)


class SdkRecord:
    """Base marker for generated immutable SDK record dataclasses."""

    __turboism_type__: ClassVar[str] = ""

    def _invoke(
        self,
        method_id: int,
        args: tuple[Any, ...],
        *,
        read_only: bool = False,
        return_type: str = "",
    ) -> Any:
        return _invoke_value_receiver(
            self,
            method_id,
            args,
            read_only=read_only,
            return_type=return_type,
        )

    def _invoke_overload(
        self,
        owner: str,
        member: str,
        args: tuple[Any, ...],
        *,
        read_only: bool = False,
        return_type: str = "",
    ) -> Any:
        return _invoke_value_receiver_overload(
            self,
            owner,
            member,
            args,
            read_only=read_only,
            return_type=return_type,
        )

    @staticmethod
    def _hashable_value(value: Any) -> Any:
        if isinstance(value, (set, frozenset)):
            return frozenset(SdkRecord._hashable_value(item) for item in value)
        if isinstance(value, (list, tuple)):
            return tuple(SdkRecord._hashable_value(item) for item in value)
        if isinstance(value, dict):
            return frozenset(
                (SdkRecord._hashable_value(k), SdkRecord._hashable_value(v))
                for k, v in value.items()
            )
        if isinstance(value, SdkRecord) and is_dataclass(value):
            return (
                type(value),
                tuple(SdkRecord._hashable_value(getattr(value, f.name)) for f in fields(value)),
            )
        return value

    def _record_hash_code(self) -> int:
        return hash(self._hashable_value(self))


class SdkObject:
    """Remote proxy to a stateful Java SDK object owned by a host handle bucket."""

    __turboism_type__: ClassVar[str] = "java.lang.Object"

    def __init__(self, handle_id: int, connection: BridgeConnection | None = None) -> None:
        self._handle_id: int | None = int(handle_id)
        conn = connection or _current_connection()
        self._conn = conn
        self._finalizer: weakref.finalize | None = weakref.finalize(
            self, conn.enqueue_release, self._handle_id
        )
        self._tx_ref: int | None = None
        self._tx_owner: DeferredAuthoringTransaction | None = None
        self._released: bool = False

    @classmethod
    def _create_pending(cls, tx_ref: int, tx_owner: DeferredAuthoringTransaction) -> SdkObject:
        obj = cls.__new__(cls)
        obj._handle_id = None
        obj._conn = tx_owner._conn
        obj._finalizer = None
        obj._tx_ref = tx_ref
        obj._tx_owner = tx_owner
        obj._released = False
        return obj

    def _bind_committed_handle(self, handle_id: int, connection: BridgeConnection) -> None:
        if self._finalizer is not None:
            self._finalizer.detach()
        self._handle_id = int(handle_id)
        self._conn = connection
        self._tx_ref = None
        self._tx_owner = None
        self._finalizer = weakref.finalize(self, connection.enqueue_release, self._handle_id)

    def _is_uncommitted_tx_handle(self) -> bool:
        return self._tx_ref is not None and self._handle_id is None

    def _invoke(
        self,
        method_id: int,
        args: tuple[Any, ...],
        *,
        read_only: bool = False,
        return_type: str = "",
    ) -> Any:
        recorder = getattr(_THREAD_STATE, "tx_recorder", None)
        if self._is_uncommitted_tx_handle():
            if read_only:
                raise SdkException(
                    "Cannot read from uncommitted transaction handle before authoring_transaction exits and commits.",
                    code="UNCOMMITTED_TX_HANDLE",
                )
            if recorder is None or recorder is not self._tx_owner:
                raise SdkException(
                    "Cannot invoke uncommitted transaction handle outside its authoring_transaction block.",
                    code="UNCOMMITTED_TX_HANDLE",
                )
            assert recorder is not None
            return recorder.record_call(
                method_id=method_id,
                handle_id={"$tx_ref": self._tx_ref},
                args=args,
                return_type=return_type,
            )
        if recorder is not None and not read_only:
            return recorder.record_call(
                method_id=method_id,
                handle_id=self._handle_id,
                args=args,
                return_type=return_type,
            )
        _assert_no_uncommitted_tx_ref(args)
        return self._conn.invoke_method(method_id=method_id, handle_id=self._handle_id, args=args)

    def _invoke_overload(
        self,
        owner: str,
        member: str,
        args: tuple[Any, ...],
        *,
        read_only: bool = False,
        return_type: str = "",
    ) -> Any:
        recorder = getattr(_THREAD_STATE, "tx_recorder", None)
        if self._is_uncommitted_tx_handle():
            if read_only:
                raise SdkException(
                    "Cannot read from uncommitted transaction handle before authoring_transaction exits and commits.",
                    code="UNCOMMITTED_TX_HANDLE",
                )
            if recorder is None or recorder is not self._tx_owner:
                raise SdkException(
                    "Cannot invoke uncommitted transaction handle outside its authoring_transaction block.",
                    code="UNCOMMITTED_TX_HANDLE",
                )
            assert recorder is not None
            return recorder.record_overload(
                owner=owner,
                member=member,
                handle_id={"$tx_ref": self._tx_ref},
                args=args,
                return_type=return_type,
            )
        if recorder is not None and not read_only:
            return recorder.record_overload(
                owner=owner,
                member=member,
                handle_id=self._handle_id,
                args=args,
                return_type=return_type,
            )
        _assert_no_uncommitted_tx_ref(args)
        return self._conn.invoke_overload(
            owner=owner, member=member, handle_id=self._handle_id, args=args
        )

    def __repr__(self) -> str:
        if self._is_uncommitted_tx_handle():
            return f"<{self.__class__.__name__} tx_ref={self._tx_ref}>"
        return f"<{self.__class__.__name__} handle={self._handle_id}>"


class ClosableSdkObject(SdkObject):
    """Base proxy for remote host SDK handles implementing ``AutoCloseable`` / ``Closeable``."""

    def close(self) -> None:
        """Closes AutoCloseable / Registration / Disposable handles."""
        if self._is_uncommitted_tx_handle():
            recorder = getattr(_THREAD_STATE, "tx_recorder", None)
            if recorder is not None and recorder is self._tx_owner:
                assert recorder is not None
                recorder.record_overload(
                    owner=self.__turboism_type__,
                    member="close",
                    handle_id={"$tx_ref": self._tx_ref},
                    args=(),
                )
                return
            raise SdkException(
                "Cannot close uncommitted transaction handle outside its authoring_transaction block.",
                code="UNCOMMITTED_TX_HANDLE",
            )
        self._conn.invoke_overload(self.__turboism_type__, "close", self._handle_id, ())

    def __enter__(self: _TClosable) -> _TClosable:
        return self

    def __exit__(self, exc_type: object, exc: object, tb: object) -> None:
        if exc_type is None:
            self.close()
            return
        try:
            self.close()
        except Exception as close_exc:
            note = (
                f"Suppressed exception while closing {self!r}: "
                f"{type(close_exc).__name__}: {close_exc}"
            )
            if isinstance(exc, BaseException) and hasattr(exc, "add_note"):
                exc.add_note(note)
            else:
                warnings.warn(note, ResourceWarning, stacklevel=2)


def _build_sdk_exception(
    code: str,
    msg: str,
    jtype: str,
    fields: dict[str, Any] | None = None,
) -> SdkException:
    if code == "SCRIPT_CANCELLED":
        return ScriptCancelledError(msg)
    exc_cls = _GENERATED_CLASSES.get(jtype)
    if isinstance(exc_cls, type) and issubclass(exc_cls, SdkException):
        return exc_cls(msg, code=code, java_type=jtype, fields=fields)
    return SdkException(msg, code=code, java_type=jtype, fields=fields)


def _is_handle_proxy_class(cls: object) -> TypeGuard[type[SdkObject]]:
    """Return True if ``cls`` is a stateful remote handle proxy class (excluding value types)."""
    return (
        isinstance(cls, type)
        and issubclass(cls, SdkObject)
        and not issubclass(cls, (SdkEnum, SdkRecord))
    )


def _is_handle_proxy(obj: object) -> TypeGuard[SdkObject]:
    """Return True if ``obj`` is a stateful remote handle proxy instance (excluding value types)."""
    return isinstance(obj, SdkObject) and not isinstance(obj, (SdkEnum, SdkRecord))


def _contains_uncommitted_tx_ref(val: Any) -> bool:
    if _is_handle_proxy(val):
        return val._is_uncommitted_tx_handle()
    if isinstance(val, (list, tuple, set)):
        return any(_contains_uncommitted_tx_ref(x) for x in val)
    if isinstance(val, dict):
        if "$tx_ref" in val:
            return True
        return any(
            _contains_uncommitted_tx_ref(k) or _contains_uncommitted_tx_ref(v)
            for k, v in val.items()
        )
    if isinstance(val, SdkRecord) and is_dataclass(val):
        return any(_contains_uncommitted_tx_ref(getattr(val, f.name)) for f in fields(val))
    return False


def _assert_no_uncommitted_tx_ref(args: tuple[Any, ...]) -> None:
    if any(_contains_uncommitted_tx_ref(a) for a in args):
        raise SdkException(
            "Cannot pass uncommitted transaction handle to a live read call before authoring_transaction exits and commits.",
            code="UNCOMMITTED_TX_HANDLE",
        )


def _extract_handle(obj: Any) -> int:
    if _is_handle_proxy(obj):
        if obj._handle_id is None:
            raise SdkException(
                "Cannot extract live handle from uncommitted transaction handle before authoring_transaction exits and commits.",
                code="UNCOMMITTED_TX_HANDLE",
            )
        hid = obj._handle_id
        finalizer = getattr(obj, "_finalizer", None)
        if finalizer is not None:
            finalizer.detach()
            obj._finalizer = None
        obj._released = True
        return hid
    if isinstance(obj, int):
        return obj
    raise TypeError(f"Expected remote SDK handle, got {obj!r}")


def _invoke_static(
    method_id: int,
    args: tuple[Any, ...],
    *,
    read_only: bool = False,
    return_type: str = "",
) -> Any:
    conn = _current_connection()
    recorder = getattr(_THREAD_STATE, "tx_recorder", None)
    if recorder is not None and not read_only:
        return recorder.record_call(
            method_id=method_id, handle_id=None, args=args, return_type=return_type
        )
    _assert_no_uncommitted_tx_ref(args)
    return conn.invoke_method(method_id=method_id, handle_id=None, args=args)


def _bind_overload_args(
    symbol: str,
    overloads: tuple[tuple[tuple[str, ...], int], ...],
    args: tuple[Any, ...],
    kwargs: dict[str, Any],
) -> tuple[Any, ...]:
    """Bind positional and keyword arguments against generated overload metadata.

    Each entry in ``overloads`` is ``(param_names, required_count)`` matching the emitted
    ``.pyi`` overload signatures. Returns a folded positional argument tuple ready for
    ``_invoke_overload`` (which lets the Java gateway perform final runtime type-based
    overload disambiguation when multiple overloads share the same parameter layout).
    """
    n_pos = len(args)
    kw_keys = set(kwargs)
    matches: list[tuple[tuple[str, ...], tuple[str, ...]]] = []

    for param_names, required_count in overloads:
        total = len(param_names)
        if n_pos > total:
            continue
        pos_names = param_names[:n_pos]
        if any(name in kw_keys for name in pos_names):
            continue
        trailing_names = param_names[n_pos:]
        trailing_set = set(trailing_names)
        if not kw_keys.issubset(trailing_set):
            continue
        required_trailing = param_names[n_pos:required_count]
        if any(name not in kw_keys for name in required_trailing):
            continue
        if required_count == total:
            bound_trailing = trailing_names
        else:
            bound_list: list[str] = []
            seen_optional_gap = False
            contiguous = True
            for idx in range(n_pos, total):
                pname = param_names[idx]
                if pname in kw_keys:
                    if seen_optional_gap:
                        contiguous = False
                        break
                    bound_list.append(pname)
                else:
                    seen_optional_gap = True
            if not contiguous:
                continue
            bound_trailing = tuple(bound_list)
        matches.append((param_names, bound_trailing))

    if len(matches) == 1:
        _, bound_trailing = matches[0]
        return args + tuple(kwargs[name] for name in bound_trailing)

    if len(matches) > 1:
        first_trailing = matches[0][1]
        if all(trailing == first_trailing for _, trailing in matches[1:]):
            return args + tuple(kwargs[name] for name in first_trailing)
        ambig_desc = ", ".join(f"({', '.join(pnames)})" for pnames, _ in matches)
        raise TypeError(
            f"{symbol}() keyword arguments are ambiguous across overloads: {ambig_desc}"
        )

    candidates_desc = ", ".join(f"({', '.join(pnames)})" for pnames, _ in overloads)
    all_known_names = {name for pnames, _ in overloads for name in pnames}
    unknown = [k for k in kwargs if k not in all_known_names]
    if unknown:
        unknown_str = ", ".join(repr(k) for k in unknown)
        raise TypeError(
            f"{symbol}() got unexpected keyword argument(s): {unknown_str}. "
            f"Valid overloads: {candidates_desc}"
        )

    if n_pos > 0:
        dup_candidates: list[list[str]] = []
        for param_names, _ in overloads:
            if n_pos <= len(param_names) and kw_keys.issubset(param_names):
                dups = [name for name in param_names[:n_pos] if name in kw_keys]
                if dups:
                    dup_candidates.append(dups)
                else:
                    dup_candidates.clear()
                    break
        if dup_candidates:
            seen_dups: list[str] = []
            for dups in dup_candidates:
                for name in dups:
                    if name not in seen_dups:
                        seen_dups.append(name)
            dup_str = ", ".join(repr(k) for k in seen_dups)
            raise TypeError(
                f"{symbol}() got multiple values for argument(s): {dup_str}. "
                f"Valid overloads: {candidates_desc}"
            )

    kw_str = ", ".join(repr(k) for k in kwargs)
    raise TypeError(
        f"{symbol}() has no matching overload for {n_pos} positional argument(s) "
        f"and keyword argument(s) ({kw_str}). Valid overloads: {candidates_desc}"
    )


def _invoke_overload(
    owner: str,
    member: str,
    handle_id: int | dict[str, Any] | None,
    args: tuple[Any, ...],
    *,
    read_only: bool = False,
    return_type: str = "",
) -> Any:
    conn = _current_connection()
    recorder = getattr(_THREAD_STATE, "tx_recorder", None)
    if isinstance(handle_id, dict) and "$tx_ref" in handle_id:
        if read_only or recorder is None:
            raise SdkException(
                "Cannot read from uncommitted transaction handle before authoring_transaction exits and commits.",
                code="UNCOMMITTED_TX_HANDLE",
            )
        return recorder.record_overload(
            owner=owner,
            member=member,
            handle_id=handle_id,
            args=args,
            return_type=return_type,
        )
    if recorder is not None and not read_only:
        return recorder.record_overload(
            owner=owner,
            member=member,
            handle_id=handle_id,
            args=args,
            return_type=return_type,
        )
    _assert_no_uncommitted_tx_ref(args)
    return conn.invoke_overload(owner=owner, member=member, handle_id=handle_id, args=args)


def _warn_deprecated(
    symbol: str,
    since: str = "",
    replacement: str = "",
    *,
    for_removal: bool = False,
    stacklevel: int = 2,
) -> None:
    """Emit a lightweight DeprecationWarning for a deprecated generated SDK symbol."""
    parts = [f"{symbol} is deprecated"]
    if since:
        parts.append(f"since {since}")
    if for_removal:
        parts.append("(scheduled for removal)")
    message = " ".join(parts) + "."
    if replacement:
        message = f"{message} {replacement}"
    warnings.warn(message, DeprecationWarning, stacklevel=stacklevel)


class _SdkDeprecatedConstant:
    """Class-level descriptor for a deprecated compile-time literal or enum constant."""

    __slots__ = ("_for_removal", "_replacement", "_since", "_symbol", "_value")

    def __init__(
        self,
        value: Any,
        *,
        deprecated_symbol: str,
        deprecated_since: str = "",
        deprecated_replacement: str = "",
        deprecated_for_removal: bool = False,
    ) -> None:
        self._value = value
        self._symbol = deprecated_symbol
        self._since = deprecated_since
        self._replacement = deprecated_replacement
        self._for_removal = deprecated_for_removal

    def __get__(self, obj: Any, owner: Any = None) -> Any:
        _warn_deprecated(
            self._symbol,
            self._since,
            self._replacement,
            for_removal=self._for_removal,
            stacklevel=3,
        )
        return self._value


def _arg_matches_overload_type(arg: Any, spec: str | None) -> bool:
    if spec is None:
        return True
    if spec == "bool":
        return isinstance(arg, bool)
    if spec == "int":
        return isinstance(arg, int) and not isinstance(arg, bool)
    if spec == "float":
        return isinstance(arg, (int, float)) and not isinstance(arg, bool)
    if arg is None:
        return True
    if spec == "str":
        return isinstance(arg, str)
    if spec == "bytes":
        return isinstance(arg, (bytes, bytearray, memoryview))
    if spec == "seq":
        return isinstance(arg, (list, tuple, set, frozenset))
    if spec == "map":
        return isinstance(arg, dict)
    sdk_type = getattr(arg, "__turboism_type__", None)
    if sdk_type == spec:
        return True
    enum_type = getattr(arg, "enum_type", None)
    return enum_type == spec


def _args_match_overload_spec(args: tuple[Any, ...], specs: tuple[str | None, ...]) -> bool:
    if len(args) != len(specs):
        return False
    return all(
        _arg_matches_overload_type(arg, spec) for arg, spec in zip(args, specs, strict=False)
    )


def _warn_deprecated_overload(
    args: tuple[Any, ...],
    deprecated_rules: tuple[tuple[tuple[str | None, ...], str, str, str, bool], ...],
    active_specs: tuple[tuple[str | None, ...], ...] = (),
    *,
    stacklevel: int = 3,
) -> None:
    """Emit DeprecationWarning when ``args`` matches a deprecated overload branch."""
    for active in active_specs:
        if _args_match_overload_spec(args, active):
            return
    for specs, symbol, since, replacement, for_removal in deprecated_rules:
        if _args_match_overload_spec(args, specs):
            _warn_deprecated(
                symbol,
                since,
                replacement,
                for_removal=for_removal,
                stacklevel=stacklevel,
            )
            return


class _SdkStaticField:
    """Class-level descriptor that reads a runtime-initialized public static final SDK field."""

    def __init__(
        self,
        method_id: int,
        *,
        deprecated_symbol: str = "",
        deprecated_since: str = "",
        deprecated_replacement: str = "",
        deprecated_for_removal: bool = False,
    ) -> None:
        self._method_id = method_id
        self._deprecated_symbol = deprecated_symbol
        self._deprecated_since = deprecated_since
        self._deprecated_replacement = deprecated_replacement
        self._deprecated_for_removal = deprecated_for_removal

    def __get__(self, obj: Any, owner: Any = None) -> Any:
        if self._deprecated_symbol:
            _warn_deprecated(
                self._deprecated_symbol,
                self._deprecated_since,
                self._deprecated_replacement,
                for_removal=self._deprecated_for_removal,
                stacklevel=3,
            )
        return _current_connection().invoke_method(
            method_id=self._method_id, handle_id=None, args=()
        )
