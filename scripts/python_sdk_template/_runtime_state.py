"""Shared thread-local runtime state, generated-class registry, and capability warning helpers."""

from __future__ import annotations

import threading
import warnings
from typing import TYPE_CHECKING, Any

if TYPE_CHECKING:
    from ._runtime_transport import BridgeConnection

try:
    import numpy as _np  # type: ignore[import-not-found]
except ImportError:
    _np = None

_WARNED_MISSING_CAPABILITIES_LOCK = threading.Lock()
_WARNED_MISSING_CAPABILITIES: set[str] = set()
_DEFAULT_ASYNC_CALLBACK_WORKERS = 8
_DEFAULT_SYNC_CALLBACK_WORKERS = 16
_DEFAULT_SYNC_CALLBACK_MAX_IN_FLIGHT = 64
_DEFAULT_ASYNC_MAILBOX_CAPACITY = 1024
_CALLBACK_PHASE_INIT = "init"
_CALLBACK_PHASE_ENABLE = "enable"

DEFAULT_STREAM_CHUNK_BYTES = 256 * 1024
MAX_STREAM_CHUNK_BYTES = 4 * 1024 * 1024

# ---------------------------------------------------------------------------

_GENERATED_CLASSES: dict[str, type[Any]] = {}
_THREAD_STATE = threading.local()
_FACADE_GLOBALS: dict[str, Any] | None = None


def _bind_facade_globals(facade_globals: dict[str, Any]) -> None:
    """Bind the owning ``_runtime.py`` facade globals dict for monkeypatch compatibility."""
    global _FACADE_GLOBALS  # noqa: PLW0603
    _FACADE_GLOBALS = facade_globals


def _get_facade_globals() -> dict[str, Any] | None:
    """Return the bound ``_runtime.py`` facade globals dict, if any."""
    return _FACADE_GLOBALS


def register_generated_class(binary_name: str, cls: type[Any]) -> None:
    """Register a generated Python SDK proxy class for a Java binary class name."""
    _GENERATED_CLASSES[binary_name] = cls


def _warn_once_missing_capability(conn: Any, capability: str, message: str) -> None:
    """Emit a one-time UserWarning when a legacy host lacks an optional bridge capability."""
    warned_set = getattr(conn, "_warned_missing_capabilities", None)
    if isinstance(warned_set, set):
        with _WARNED_MISSING_CAPABILITIES_LOCK:
            if capability in warned_set:
                return
            warned_set.add(capability)
    else:
        with _WARNED_MISSING_CAPABILITIES_LOCK:
            if capability in _WARNED_MISSING_CAPABILITIES:
                return
            _WARNED_MISSING_CAPABILITIES.add(capability)
    warnings.warn(message, UserWarning, stacklevel=3)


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
    if _FACADE_GLOBALS is not None:
        override = _FACADE_GLOBALS.get("_current_connection")
        if override is not None and override is not _current_connection:
            return override()
    conn = getattr(_THREAD_STATE, "connection", None)
    if conn is None:
        raise RuntimeError("No active Turboism bridge connection on this thread")
    return conn
