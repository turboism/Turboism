"""Pure-Python core runtime, MessagePack codec, shared-memory views, live transactions, and async futures.

Compatibility facade re-exporting the decomposed internal ``_runtime_*.py`` submodules so all
generated bindings, tests, and ``python -m turboism._runtime`` entrypoints remain 100% compatible.

Bridge Protocol v2 Wire Envelopes & Frames:
- ``{"$h": id, "$t": type}``: Remote host SDK object handle.
- ``{"$tx_ref": op_index}``: Symbolic reference to a prior mutation result inside a ``TXB`` batch.
- ``{"$map": [[k, v], ...]}``: Typed map entry-pair envelope preserving non-string keys (int, bool, enum, record).
- ``{"$err": type, "msg": text, ...}``: Marshaled ``Throwable`` / ``SdkException`` envelope.
- ``{"$fut": handle_id, "done": bool, ...}``: Non-blocking handle-backed ``CompletionStage`` future.
- ``{"$p": token, "v": display}``: Session-scoped host-issued ``Path`` token envelope decoded as an immutable ``str`` subclass.
- ``FUT_DONE`` (host -> worker): Asynchronous completion notification for a pending ``$fut`` handle.
- ``FUT_CANCEL`` (worker -> host): Request to cancel a pending ``$fut`` handle on the host.
- ``{"$stream": handle_id, "chunkSize": int}``: Chunked handle-backed proxy for a host ``java.io.InputStream``.
- ``STREAM_READ`` (worker -> host): Request up to ``n`` bytes from a managed ``$stream`` handle.
- ``STREAM_CLOSE`` (worker -> host): Idempotently close and release a managed ``$stream`` handle.
"""

from __future__ import annotations

import importlib
import importlib.util
import sys
import threading
import types
import weakref
from pathlib import Path
from typing import TYPE_CHECKING, Any

if TYPE_CHECKING:
    from ._runtime_events import register_event_subscribers, subscribe_event
    from ._runtime_handles import (
        ClosableSdkObject,
        ScriptCancelledError,
        SdkEnum,
        SdkEnumValue,
        SdkException,
        SdkObject,
        SdkRecord,
    )
    from ._runtime_sandbox import (
        ENV_ALLOWED_WRITE_ROOTS,
        ENV_OS_SANDBOX_BACKEND,
        ENV_SANDBOX_FAIL_CLOSED,
        ENV_SANDBOX_MODE,
        ENV_SANDBOX_PERMISSIONS,
        ENV_WORKERS_ROOT,
    )
    from ._runtime_state import (
        DEFAULT_STREAM_CHUNK_BYTES,
        MAX_STREAM_CHUNK_BYTES,
        active_context,
        register_generated_class,
        script_args,
    )
    from ._runtime_streams_tx import (
        DeferredAuthoringTransaction,
        SdkFuture,
        SdkInputStream,
        SdkWritableStream,
        SharedArrayView,
        authoring_transaction,
    )
    from ._runtime_transport import BridgeConnection
    from ._runtime_wire import (
        ENV_AUTH_TOKEN,
        MAX_FRAME_BYTES,
        MAX_PROTOCOL_VERSION,
        MIN_PROTOCOL_VERSION,
        PROTOCOL_VERSION,
        msgpack_decode,
        msgpack_encode,
    )
    from ._runtime_worker import main, run_worker_main

# Re-export threading and weakref on the facade for existing tests accessing rt.threading/rt.weakref.
_THREADING_COMPAT = threading
_WEAKREF_COMPAT = weakref

_SUBMODULES: tuple[str, ...] = (
    "_runtime_wire",
    "_runtime_sandbox",
    "_runtime_state",
    "_runtime_handles",
    "_runtime_streams_tx",
    "_runtime_events",
    "_runtime_transport_codec",
    "_runtime_transport_callbacks",
    "_runtime_transport",
    "_runtime_worker",
)


def _load_runtime_submodules() -> dict[str, types.ModuleType]:
    """Load sibling ``_runtime_*.py`` submodules in topological order.

    Supports normal package imports (``import turboism._runtime``), synthetic packages with an
    empty ``__path__`` (unit tests injecting ``turboism._dispatch_table``), and standalone
    ``spec_from_file_location`` loading where ``__package__`` is empty.
    """
    here = Path(__file__).resolve().parent
    pkg_name = __package__
    if not pkg_name:
        pkg_name = f"{__name__}__pkg"
        if pkg_name not in sys.modules:
            synthetic_pkg = types.ModuleType(pkg_name)
            synthetic_pkg.__path__ = [str(here)]  # type: ignore[attr-defined]
            sys.modules[pkg_name] = synthetic_pkg

    loaded: dict[str, types.ModuleType] = {}
    for sub_name in _SUBMODULES:
        full_name = f"{pkg_name}.{sub_name}"
        mod = sys.modules.get(full_name)
        if mod is None and __package__:
            try:
                mod = importlib.import_module(f".{sub_name}", pkg_name)
            except ModuleNotFoundError:
                mod = None
        if mod is None:
            sub_path = here / f"{sub_name}.py"
            spec = importlib.util.spec_from_file_location(full_name, sub_path)
            if spec is None or spec.loader is None:
                raise ImportError(f"Unable to load runtime submodule {sub_name} from {sub_path}")
            mod = importlib.util.module_from_spec(spec)
            sys.modules[full_name] = mod
            spec.loader.exec_module(mod)
        loaded[sub_name] = mod
    return loaded


_LOADED_SUBMODULES = _load_runtime_submodules()

# Re-export every public and internal symbol defined in the decomposed submodules onto this facade.
_facade_globals: dict[str, Any] = globals()
for _sub_mod in _LOADED_SUBMODULES.values():
    for _attr_name, _attr_val in vars(_sub_mod).items():
        if _attr_name.startswith("__") and _attr_name.endswith("__"):
            continue
        if isinstance(_attr_val, types.ModuleType):
            continue
        _facade_globals[_attr_name] = _attr_val

_LOADED_SUBMODULES["_runtime_state"]._bind_facade_globals(_facade_globals)

__all__ = [
    "BridgeConnection",
    "ClosableSdkObject",
    "DEFAULT_STREAM_CHUNK_BYTES",
    "DeferredAuthoringTransaction",
    "ENV_ALLOWED_WRITE_ROOTS",
    "ENV_AUTH_TOKEN",
    "ENV_OS_SANDBOX_BACKEND",
    "ENV_SANDBOX_FAIL_CLOSED",
    "ENV_SANDBOX_MODE",
    "ENV_SANDBOX_PERMISSIONS",
    "ENV_WORKERS_ROOT",
    "MAX_FRAME_BYTES",
    "MAX_PROTOCOL_VERSION",
    "MAX_STREAM_CHUNK_BYTES",
    "MIN_PROTOCOL_VERSION",
    "PROTOCOL_VERSION",
    "ScriptCancelledError",
    "SdkEnum",
    "SdkEnumValue",
    "SdkException",
    "SdkFuture",
    "SdkInputStream",
    "SdkObject",
    "SdkRecord",
    "SdkWritableStream",
    "SharedArrayView",
    "active_context",
    "authoring_transaction",
    "main",
    "msgpack_decode",
    "msgpack_encode",
    "register_event_subscribers",
    "register_generated_class",
    "run_worker_main",
    "script_args",
    "subscribe_event",
]


if __name__ == "__main__":
    # Import via canonical module name so sys.modules["turboism._runtime"] is the sole singleton instance
    import turboism._runtime as _canonical_runtime

    raise SystemExit(_canonical_runtime.main())
