"""Event subscription decorators, hook discovery, and EventBus registration helpers."""

from __future__ import annotations

import contextlib
import importlib
import inspect
import re
import types
from collections.abc import Callable
from typing import Any, Protocol, TypeVar, cast

from ._runtime_handles import (
    SdkEnum,
    SdkEnumValue,
    _invoke_overload,
    _is_handle_proxy,
)
from ._runtime_state import (
    _THREAD_STATE,
    _get_facade_globals,
    _warn_once_missing_capability,
)
from ._runtime_wire import (
    _CAPABILITY_EVENT_BUS_SUBSCRIBE_DESCRIPTOR,
    _WireClassRef,
)

_EVENT_PRIORITY_TYPE = "dev.turboism.sdk.event.EventPriority"
_EventHandlerT = TypeVar("_EventHandlerT", bound=Callable[..., None])
_VALID_EVENT_PRIORITIES = frozenset({"HIGHEST", "HIGH", "NORMAL", "LOW", "LOWEST"})
_EVENT_THREAD_AFFINITY_TYPE = "dev.turboism.sdk.event.EventThreadAffinity"
_VALID_EVENT_THREAD_AFFINITIES = frozenset({"ASYNC", "UI"})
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


_PLUGIN_CUSTOM_EVENT_TYPE = "dev.turboism.sdk.event.PluginCustomEvent"
_TURBOISM_EVENT_ROOT_TYPES = frozenset(
    {
        "dev.turboism.sdk.event.EventBus$TurboismEvent",
        "dev.turboism.sdk.event.TurboismEvent",
    }
)
_KNOWN_EVENT_TYPES_CACHE: frozenset[str] | None | bool = False


def _load_known_event_types() -> frozenset[str] | None:
    """Loads the build-time generated set of admitted ``TurboismEvent`` binary type names if available."""
    global _KNOWN_EVENT_TYPES_CACHE  # noqa: PLW0603
    facade_globals = _get_facade_globals()
    if facade_globals is not None and "_KNOWN_EVENT_TYPES_CACHE" in facade_globals:
        facade_cache = facade_globals["_KNOWN_EVENT_TYPES_CACHE"]
        if facade_cache is not _KNOWN_EVENT_TYPES_CACHE:
            _KNOWN_EVENT_TYPES_CACHE = facade_cache
    if _KNOWN_EVENT_TYPES_CACHE is not False:
        return _KNOWN_EVENT_TYPES_CACHE if isinstance(_KNOWN_EVENT_TYPES_CACHE, frozenset) else None
    try:
        _dispatch_table = importlib.import_module("turboism._dispatch_table")

        raw_types = getattr(_dispatch_table, "EVENT_TYPES", None)
        if isinstance(raw_types, (frozenset, set, tuple, list)) and raw_types:
            _KNOWN_EVENT_TYPES_CACHE = frozenset(str(item) for item in raw_types)
            if facade_globals is not None:
                facade_globals["_KNOWN_EVENT_TYPES_CACHE"] = _KNOWN_EVENT_TYPES_CACHE
            return _KNOWN_EVENT_TYPES_CACHE
    except Exception:  # noqa: BLE001
        pass
    _KNOWN_EVENT_TYPES_CACHE = None
    if facade_globals is not None:
        facade_globals["_KNOWN_EVENT_TYPES_CACHE"] = None
    return None


def _is_valid_event_type_class(event_cls: type[Any], type_name: str) -> bool:
    known = _load_known_event_types()
    if known is not None:
        return type_name in known
    if getattr(event_cls, "__turboism_is_event__", False):
        return True
    for base in event_cls.__mro__:
        if getattr(base, "__turboism_type__", None) in _TURBOISM_EVENT_ROOT_TYPES:
            return True
    return False


def _validate_event_type_target(event_type: Any) -> str:
    """Validates that ``event_type`` is a legal ``TurboismEvent`` class or binary type name."""
    if isinstance(event_type, str):
        type_name = event_type.strip()
        if not type_name or any(ch.isspace() for ch in type_name) or "." not in type_name:
            raise ValueError(f"Invalid SDK event type: {event_type!r}")
        if type_name == _PLUGIN_CUSTOM_EVENT_TYPE:
            raise ValueError(
                "PluginCustomEvent requires provider_id and event_id keyword arguments in @subscribe_event"
            )
        known = _load_known_event_types()
        if known is not None and type_name not in known:
            raise TypeError(f"Event type {type_name!r} is not a valid TurboismEvent type")
        return type_name
    if isinstance(event_type, type):
        raw_name = getattr(event_type, "__turboism_type__", "")
        if not isinstance(raw_name, str) or not raw_name.strip():
            raise TypeError(
                f"Invalid SDK event type {event_type!r}: expected a TurboismEvent subclass"
            )
        type_name = raw_name.strip()
        if type_name == _PLUGIN_CUSTOM_EVENT_TYPE:
            raise ValueError(
                "PluginCustomEvent requires provider_id and event_id keyword arguments in @subscribe_event"
            )
        if not _is_valid_event_type_class(event_type, type_name):
            raise TypeError(
                f"Event type {event_type!r} ({type_name}) is not a valid TurboismEvent type"
            )
        return type_name
    raise TypeError(f"Invalid SDK event type {event_type!r}: expected a TurboismEvent subclass")


def _validate_event_subscriber_callable(fn: Any, *, bound: bool) -> None:
    """Validates that an ``@subscribe_event`` handler is synchronous and accepts one event parameter."""
    if isinstance(fn, (staticmethod, classmethod)) or not callable(fn):
        raise TypeError(f"@subscribe_event handler must be a synchronous callable, got {fn!r}")
    handler_name = getattr(fn, "__qualname__", None) or getattr(fn, "__name__", None) or repr(fn)
    call_target = (
        fn if inspect.isfunction(fn) or inspect.ismethod(fn) else getattr(fn, "__call__", fn)  # noqa: B004
    )
    if (
        inspect.iscoroutinefunction(fn)
        or inspect.isasyncgenfunction(fn)
        or inspect.iscoroutinefunction(call_target)
        or inspect.isasyncgenfunction(call_target)
    ):
        raise TypeError(
            f"@subscribe_event handler {handler_name!r} must be a synchronous callable; "
            "async def coroutine functions are not supported"
        )
    try:
        sig = inspect.signature(fn)
    except (TypeError, ValueError) as exc:
        raise TypeError(
            f"@subscribe_event handler {handler_name!r} signature cannot be inspected"
        ) from exc
    pos_params = [
        p
        for p in sig.parameters.values()
        if p.kind in (inspect.Parameter.POSITIONAL_ONLY, inspect.Parameter.POSITIONAL_OR_KEYWORD)
    ]
    has_varargs = any(p.kind == inspect.Parameter.VAR_POSITIONAL for p in sig.parameters.values())
    req_kwonly = [
        p
        for p in sig.parameters.values()
        if p.kind == inspect.Parameter.KEYWORD_ONLY and p.default is inspect.Parameter.empty
    ]
    if req_kwonly:
        raise TypeError(
            f"@subscribe_event handler {handler_name!r} must accept only a single event parameter, "
            f"got required keyword-only parameters {[p.name for p in req_kwonly]}"
        )
    if bound:
        expected = 1
    else:
        qualname = getattr(fn, "__qualname__", "") or ""
        is_method_def = (
            inspect.isfunction(fn)
            and "." in qualname
            and not qualname.rsplit(".", 1)[0].endswith("<locals>")
        )
        expected = 2 if is_method_def else 1
    if has_varargs or len(pos_params) != expected:
        if expected == 2:
            raise TypeError(
                f"@subscribe_event method {handler_name!r} must declare exactly (self, event), "
                f"got signature {sig}"
            )
        raise TypeError(
            f"@subscribe_event handler {handler_name!r} must declare exactly one event parameter, "
            f"got signature {sig}"
        )


def _discover_subscribed_event_descriptors(
    target: Any,
) -> list[dict[str, Any]]:
    """Scans and validates ``@subscribe_event`` methods on ``target`` in deterministic order."""
    found: list[dict[str, Any]] = []
    owner_name = (
        getattr(target, "__name__", None)
        if isinstance(target, types.ModuleType)
        else f"{type(target).__module__}.{type(target).__qualname__}"
    )
    target_boundary = getattr(target, "__turboism_failure_boundary__", None)
    if not isinstance(target_boundary, str) or not target_boundary.strip():
        target_boundary = None
    else:
        target_boundary = target_boundary.strip()
    target_no_intercept = bool(getattr(target, "__turboism_no_failure_interception__", False))

    for attr_name in dir(target):
        if attr_name.startswith("__"):
            continue
        member = getattr(target, attr_name, None)
        event_type_name = getattr(member, "__turboism_subscribe_event__", None)
        custom_topic = getattr(member, "__turboism_subscribe_custom__", None)
        if not (event_type_name or custom_topic):
            continue
        _validate_event_subscriber_callable(member, bound=True)
        priority = getattr(member, "__turboism_subscribe_priority__", None)
        if not isinstance(priority, SdkEnum):
            priority = SdkEnumValue(_EVENT_PRIORITY_TYPE, "NORMAL")
        thread_affinity = getattr(member, "__turboism_subscribe_thread_affinity__", None)
        if not isinstance(thread_affinity, SdkEnum):
            thread_affinity = SdkEnumValue(_EVENT_THREAD_AFFINITY_TYPE, "ASYNC")
        topic_tuple: tuple[str, str] | None = None
        if custom_topic is not None:
            if (
                not isinstance(custom_topic, tuple)
                or len(custom_topic) != 2
                or not isinstance(custom_topic[0], str)
                or not custom_topic[0].strip()
                or not isinstance(custom_topic[1], str)
                or not custom_topic[1].strip()
            ):
                raise ValueError(
                    f"Invalid custom event topic on subscriber {owner_name}#{attr_name}: {custom_topic!r}"
                )
            topic_tuple = (custom_topic[0].strip(), custom_topic[1].strip())
            resolved_type = _PLUGIN_CUSTOM_EVENT_TYPE
        else:
            resolved_type = _validate_event_type_target(str(event_type_name))
        member_boundary = getattr(member, "__turboism_failure_boundary__", None)
        failure_boundary: str | None
        if isinstance(member_boundary, str) and member_boundary.strip():
            failure_boundary = member_boundary.strip()
        else:
            failure_boundary = target_boundary
        no_intercept = bool(
            getattr(member, "__turboism_no_failure_interception__", False) or target_no_intercept
        )
        if topic_tuple is not None:
            canonical_sig = f"{owner_name}#{attr_name}({topic_tuple[0]}:{topic_tuple[1]})"
        else:
            canonical_sig = f"{owner_name}#{attr_name}({resolved_type})"
        found.append(
            {
                "member": member,
                "event_type": resolved_type,
                "priority": priority,
                "thread_affinity": thread_affinity,
                "custom_topic": topic_tuple,
                "signature": canonical_sig,
                "failure_boundary": failure_boundary,
                "no_failure_interception": no_intercept,
            }
        )
    return found


def _discover_subscribed_events(
    target: Any,
) -> list[tuple[Callable[..., Any], str, SdkEnum, tuple[str, str] | None]]:
    """Scans ``target`` for ``@subscribe_event`` methods in deterministic order."""
    return [
        (entry["member"], entry["event_type"], entry["priority"], entry["custom_topic"])
        for entry in _discover_subscribed_event_descriptors(target)
    ]


def _normalize_event_priority(priority: Any) -> SdkEnum:
    if priority is None:
        return SdkEnumValue(_EVENT_PRIORITY_TYPE, "NORMAL")
    if isinstance(priority, SdkEnum):
        if (
            priority.enum_type != _EVENT_PRIORITY_TYPE
            or priority.name not in _VALID_EVENT_PRIORITIES
        ):
            raise ValueError(f"Invalid EventPriority: {priority!r}")
        return priority
    if isinstance(priority, str):
        upper = priority.strip().upper()
        if upper not in _VALID_EVENT_PRIORITIES:
            raise ValueError(f"Invalid EventPriority: {priority!r}")
        return SdkEnumValue(_EVENT_PRIORITY_TYPE, upper)
    raise ValueError(f"Invalid EventPriority: {priority!r}")


def _normalize_event_thread_affinity(thread_affinity: Any) -> SdkEnum:
    if thread_affinity is None:
        return SdkEnumValue(_EVENT_THREAD_AFFINITY_TYPE, "ASYNC")
    if isinstance(thread_affinity, SdkEnum):
        if (
            thread_affinity.enum_type != _EVENT_THREAD_AFFINITY_TYPE
            or thread_affinity.name not in _VALID_EVENT_THREAD_AFFINITIES
        ):
            raise ValueError(f"Invalid EventThreadAffinity: {thread_affinity!r}")
        return thread_affinity
    if isinstance(thread_affinity, str):
        upper = thread_affinity.strip().upper()
        if upper not in _VALID_EVENT_THREAD_AFFINITIES:
            raise ValueError(f"Invalid EventThreadAffinity: {thread_affinity!r}")
        return SdkEnumValue(_EVENT_THREAD_AFFINITY_TYPE, upper)
    raise ValueError(f"Invalid EventThreadAffinity: {thread_affinity!r}")


def subscribe_event(
    event_type: type[Any] | str | None = None,
    priority: Any = None,
    thread_affinity: Any = None,
    *,
    provider_id: str | None = None,
    event_id: str | None = None,
    failure_boundary: str | None = None,
    no_failure_interception: bool = False,
) -> Callable[[_EventHandlerT], _EventHandlerT]:
    """Decorator marking a plugin method as an EventBus subscriber.

    Supports both typed shared SDK events (``@subscribe_event(SomeEvent, priority=..., thread_affinity=...)``)
    and contracted custom envelope events (``@subscribe_event(provider_id=..., event_id=..., priority=..., thread_affinity=...)``).
    """
    resolved_priority = _normalize_event_priority(priority)
    resolved_thread_affinity = _normalize_event_thread_affinity(thread_affinity)
    resolved_boundary: str | None = None
    if failure_boundary is not None:
        if not isinstance(failure_boundary, str) or not failure_boundary.strip():
            raise ValueError(f"Invalid failure_boundary: {failure_boundary!r}")
        resolved_boundary = failure_boundary.strip()
    no_intercept_flag = bool(no_failure_interception)

    if provider_id is not None or event_id is not None:
        if not isinstance(provider_id, str) or not provider_id.strip():
            raise ValueError(f"Invalid custom event provider_id: {provider_id!r}")
        if not isinstance(event_id, str) or not event_id.strip():
            raise ValueError(f"Invalid custom event event_id: {event_id!r}")
        if event_type is not None:
            declared_type = (
                event_type
                if isinstance(event_type, str)
                else getattr(event_type, "__turboism_type__", "")
            )
            if declared_type != _PLUGIN_CUSTOM_EVENT_TYPE:
                raise ValueError(
                    f"Custom event subscriptions must target {_PLUGIN_CUSTOM_EVENT_TYPE}, got {event_type!r}"
                )
        topic = (provider_id.strip(), event_id.strip())

        def custom_decorator(fn: _EventHandlerT) -> _EventHandlerT:
            """Attach Turboism custom event subscription metadata to the decorated callback function."""
            _validate_event_subscriber_callable(fn, bound=False)
            _attach_subscription_metadata(
                fn,
                event_type=_PLUGIN_CUSTOM_EVENT_TYPE,
                priority=resolved_priority,
                thread_affinity=resolved_thread_affinity,
                boundary=resolved_boundary,
                no_intercept=no_intercept_flag,
                custom_topic=topic,
            )
            return fn

        return custom_decorator

    type_name = _validate_event_type_target(event_type)

    def decorator(fn: _EventHandlerT) -> _EventHandlerT:
        """Attach Turboism event subscription metadata to the decorated callback function."""
        _validate_event_subscriber_callable(fn, bound=False)
        _attach_subscription_metadata(
            fn,
            event_type=type_name,
            priority=resolved_priority,
            thread_affinity=resolved_thread_affinity,
            boundary=resolved_boundary,
            no_intercept=no_intercept_flag,
        )
        return fn

    return decorator


class _SubscribedEventHandler(Protocol):
    """Internal protocol describing Turboism event subscription metadata attributes."""

    __turboism_subscribe_event__: str
    __turboism_subscribe_custom__: tuple[str, str]
    __turboism_subscribe_priority__: SdkEnum
    __turboism_subscribe_thread_affinity__: SdkEnum
    __turboism_failure_boundary__: str
    __turboism_no_failure_interception__: bool


def _attach_subscription_metadata(
    fn: Callable[..., None],
    *,
    event_type: str,
    priority: SdkEnum,
    thread_affinity: SdkEnum,
    boundary: str | None,
    no_intercept: bool,
    custom_topic: tuple[str, str] | None = None,
) -> None:
    """Attach Turboism event subscription metadata attributes to a validated callback."""
    target = cast(_SubscribedEventHandler, fn)
    target.__turboism_subscribe_event__ = event_type
    if custom_topic is not None:
        target.__turboism_subscribe_custom__ = custom_topic
    target.__turboism_subscribe_priority__ = priority
    target.__turboism_subscribe_thread_affinity__ = thread_affinity
    if boundary is not None:
        target.__turboism_failure_boundary__ = boundary
    if no_intercept:
        target.__turboism_no_failure_interception__ = True


def register_event_subscribers(ctx: Any, target: Any) -> list[Any]:
    """Scans ``target`` for ``@subscribe_event`` methods and subscribes them on ``ctx.event_bus()``."""
    subscribers = _discover_subscribed_event_descriptors(target)
    if not subscribers:
        return []
    bus = ctx.event_bus()
    is_proxy_bus = _is_handle_proxy(bus)
    conn = (
        (getattr(bus, "_conn", None) or getattr(_THREAD_STATE, "connection", None))
        if is_proxy_bus
        else None
    )
    use_subscribe_descriptor = bool(
        is_proxy_bus
        and conn is not None
        and callable(getattr(conn, "has_capability", None))
        and conn.has_capability(_CAPABILITY_EVENT_BUS_SUBSCRIBE_DESCRIPTOR)
    )
    registrations: list[Any] = []
    try:
        for entry in subscribers:
            member = entry["member"]
            event_type_name = entry["event_type"]
            priority = entry["priority"]
            thread_affinity = entry["thread_affinity"]
            custom_topic = entry["custom_topic"]
            if use_subscribe_descriptor:
                descriptor_payload: dict[str, Any] = {
                    "priority": priority,
                    "threadAffinity": thread_affinity,
                    "listener": member,
                    "signature": entry["signature"],
                    "noFailureInterception": bool(entry["no_failure_interception"]),
                }
                if entry["failure_boundary"] is not None:
                    descriptor_payload["failureBoundary"] = entry["failure_boundary"]
                if custom_topic is not None:
                    descriptor_payload["providerId"] = custom_topic[0]
                    descriptor_payload["eventId"] = custom_topic[1]
                else:
                    descriptor_payload["eventType"] = event_type_name
                reg = _invoke_overload(
                    "dev.turboism.sdk.event.EventBus",
                    "subscribeDescriptor",
                    bus._handle_id,
                    (descriptor_payload,),
                )
            else:
                if is_proxy_bus and (
                    entry["failure_boundary"] is not None or entry["no_failure_interception"]
                ):
                    _warn_once_missing_capability(
                        conn,
                        _CAPABILITY_EVENT_BUS_SUBSCRIBE_DESCRIPTOR,
                        "Connected Turboism host does not advertise capability "
                        f"'{_CAPABILITY_EVENT_BUS_SUBSCRIBE_DESCRIPTOR}'; falling back to "
                        "standard EventBus.subscribe/subscribe_custom without "
                        "failure_boundary or no_failure_interception metadata.",
                    )
                if custom_topic is not None:
                    provider_id, event_id = custom_topic
                    if thread_affinity.name != "ASYNC":
                        reg = bus.subscribe_custom(
                            provider_id, event_id, priority, thread_affinity, member
                        )
                    else:
                        reg = bus.subscribe_custom(provider_id, event_id, priority, member)
                elif thread_affinity.name != "ASYNC":
                    reg = bus.subscribe(
                        _WireClassRef(event_type_name), priority, thread_affinity, member
                    )
                else:
                    reg = bus.subscribe(_WireClassRef(event_type_name), priority, member)
            registrations.append(reg)
    except BaseException:
        for reg in reversed(registrations):
            with contextlib.suppress(Exception):
                reg.close()
        raise
    return registrations
