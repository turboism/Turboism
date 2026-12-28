"""Companion Python worker process entrypoint, endpoint connector, and thread-isolated streams."""

from __future__ import annotations

import contextlib
import ctypes
import importlib.util
import io
import os
import socket
import sys
import threading
import traceback
from pathlib import Path
from typing import Any

from ._runtime_events import (
    _discover_declared_hooks,
    _discover_subscribed_event_descriptors,
    _discover_subscribed_events,
    register_event_subscribers,
    subscribe_event,
)
from ._runtime_handles import (
    ScriptCancelledError,
    SdkException,
)
from ._runtime_sandbox import (
    _ENV_READ_ONLY_ROOTS,
    ENV_ALLOWED_WRITE_ROOTS,
    ENV_OS_SANDBOX_BACKEND,
    ENV_SANDBOX_FAIL_CLOSED,
    ENV_SANDBOX_MODE,
    ENV_SANDBOX_PERMISSIONS,
    ENV_WORKERS_ROOT,
    _install_runtime_sandbox,
    _parse_loopback_tcp_port,
)
from ._runtime_state import (
    _CALLBACK_PHASE_ENABLE,
    _CALLBACK_PHASE_INIT,
    _THREAD_STATE,
    _np,
)
from ._runtime_streams_tx import _SHM_CACHE, authoring_transaction
from ._runtime_transport import BridgeConnection
from ._runtime_wire import (
    ENV_AUTH_TOKEN,
    MAX_PROTOCOL_VERSION,
    MIN_PROTOCOL_VERSION,
    PROTOCOL_VERSION,
)


def _connect_endpoint(
    endpoint: str,
) -> tuple[io.BufferedReader, io.BufferedWriter, Any]:
    if endpoint.startswith("unix://"):
        sock_path = endpoint[len("unix://") :]
        sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        sock.connect(sock_path)
        return sock.makefile("rb"), sock.makefile("wb"), sock
    if endpoint.startswith("pipe://"):
        pipe_path = endpoint[len("pipe://") :]
        handle = open(pipe_path, "r+b", buffering=0)  # noqa: SIM115
        return io.BufferedReader(handle), io.BufferedWriter(handle), handle
    if endpoint.startswith("tcp://"):
        host_port = endpoint[len("tcp://") :]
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
        """Write text to the active thread-local capture buffer, falling back to the underlying stream."""
        buf = getattr(_THREAD_STATE, self._attr, None)
        if buf is not None:
            return buf.write(s)
        return self._fallback.write(s)

    def flush(self) -> None:
        """Flush the active thread-local capture buffer if one is bound to the current thread."""
        buf = getattr(_THREAD_STATE, self._attr, None)
        if buf is not None:
            buf.flush()


def _load_dispatch_table_metadata() -> tuple[str, tuple[str, ...]]:
    try:
        from turboism import _dispatch_table  # type: ignore[attr-defined]

        table_hash = str(getattr(_dispatch_table, "TABLE_HASH", "") or "")
        raw_keys = getattr(_dispatch_table, "MEMBER_KEYS", ())
        keys = tuple(str(k) for k in raw_keys) if raw_keys else ()
        return table_hash, keys
    except ImportError:
        return "", ()


def run_worker_main(endpoint: str, auth_token: str) -> int:
    # Pop sandbox policy environment variables before any user code runs.
    """Connect to the host bridge endpoint, enforce the sandbox, and run the worker dispatch loop."""
    sandbox_mode = os.environ.pop(ENV_SANDBOX_MODE, "enforced").strip().lower()
    raw_write_roots = os.environ.pop(ENV_ALLOWED_WRITE_ROOTS, "")
    raw_read_only_roots = os.environ.pop(_ENV_READ_ONLY_ROOTS, "")
    os_backend = os.environ.pop(ENV_OS_SANDBOX_BACKEND, "audit-hook-only").strip().lower()
    fail_closed = os.environ.pop(ENV_SANDBOX_FAIL_CLOSED, "0").strip().lower() in (
        "1",
        "true",
        "yes",
    )
    raw_worker_perms = os.environ.pop(ENV_SANDBOX_PERMISSIONS, "")
    raw_workers_root = os.environ.pop(ENV_WORKERS_ROOT, "").strip()
    worker_perms = frozenset(p.strip() for p in raw_worker_perms.split(",") if p.strip())
    allowed_write_roots = tuple(
        Path(os.path.realpath(p)) for p in raw_write_roots.split(os.pathsep) if p.strip()
    )
    read_only_roots = tuple(
        Path(os.path.realpath(p)) for p in raw_read_only_roots.split(os.pathsep) if p.strip()
    )
    workers_root = Path(os.path.realpath(raw_workers_root)) if raw_workers_root else None
    loopback_port = _parse_loopback_tcp_port(endpoint)
    allowed_tcp_connect_ports = (loopback_port,) if loopback_port is not None else ()

    # Eagerly import top-level turboism package so generated classes register themselves
    import turboism  # noqa: F401

    # Bind PyThreadState_SetAsyncExc before installing the PEP 578 audit hook (which blocks ctypes.dlsym).
    set_async_exc = ctypes.pythonapi.PyThreadState_SetAsyncExc
    set_async_exc.argtypes = (ctypes.c_ulong, ctypes.py_object)
    set_async_exc.restype = ctypes.c_int

    reader, writer, resource = _connect_endpoint(endpoint)
    sys.stdout = _ThreadIsolatedStream(sys.__stdout__, "stdout_buf")  # type: ignore[assignment]
    sys.stderr = _ThreadIsolatedStream(sys.__stderr__, "stderr_buf")  # type: ignore[assignment]
    conn = BridgeConnection(reader, writer)
    try:
        # Apply OS confinement and PEP 578 audit hook after IPC connect and before HELLO / user code.
        os_confined, active_os_backend = _install_runtime_sandbox(
            sandbox_mode,
            allowed_write_roots,
            os_backend,
            fail_closed=fail_closed,
            worker_perms=worker_perms,
            workers_root=workers_root,
            allowed_tcp_connect_ports=allowed_tcp_connect_ports,
            read_only_roots=read_only_roots,
        )

        table_hash, member_keys = _load_dispatch_table_metadata()

        conn.send_frame(
            {
                "t": "HELLO",
                "v": PROTOCOL_VERSION,
                "minV": MIN_PROTOCOL_VERSION,
                "maxV": MAX_PROTOCOL_VERSION,
                "tableHash": table_hash,
                "tok": auth_token,
                "py": sys.version.split()[0],
                "np": _np is not None,
                "osConfined": os_confined,
                "osBackend": active_os_backend,
            }
        )

        def handle_hello_ack(ack_frame: dict[str, Any]) -> None:
            """Cache host capabilities and send dispatch-table member keys when sync is requested."""
            conn._set_capabilities(ack_frame.get("capabilities"))
            if bool(ack_frame.get("syncRequired")):
                conn.send_frame({"t": "SYNC_TABLE", "keys": list(member_keys)})

        active_exec_threads: dict[str, int] = {}
        active_exec_lock = threading.Lock()

        def cancel_run(exec_id: str) -> None:
            """Inject ``ScriptCancelledError`` into the worker thread executing ``exec_id``."""
            with active_exec_lock:
                tid = active_exec_threads.get(exec_id)
            if tid is None:
                return
            with contextlib.suppress(Exception):
                modified = set_async_exc(
                    ctypes.c_ulong(tid), ctypes.py_object(ScriptCancelledError)
                )
                if modified > 1:
                    set_async_exc(ctypes.c_ulong(tid), ctypes.py_object())

        def execute_run(frame: dict[str, Any]) -> None:
            """Execute a script run frame with isolated thread-local state and report its outcome to the host."""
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
            ctx_obj = conn.from_wire(
                {"$h": ctx_handle, "$t": "dev.turboism.sdk.plugin.PluginContext"}
            )
            _THREAD_STATE.context = ctx_obj
            script_dir = (
                str(Path(script_path).parent)
                if script_path and not script_path.startswith("<")
                else ""
            )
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
                conn.send_frame(
                    {
                        "t": "DONE",
                        "execId": exec_id,
                        "ok": True,
                        "out": combined_out[:262144],
                    }
                )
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
                combined_out = (
                    out_buf.getvalue() + "\n" + err_buf.getvalue() + "\n" + tb_text
                ).strip()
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
                conn.release_owner_callbacks(owner_id or None)
                _THREAD_STATE.exec_id = None
                _THREAD_STATE.owner_id = None
                _THREAD_STATE.callback_phase = None
                _THREAD_STATE.context = None
                _THREAD_STATE.stdout_buf = None
                _THREAD_STATE.stderr_buf = None

        plugins: dict[str, dict[str, Any]] = {}
        plugins_lock = threading.Lock()
        plugin_gen = [0]

        def sync_plugin_hooks(
            target: Any,
            owner_id: str | None,
            existing_hooks: dict[str, tuple[Any, int]] | None,
        ) -> tuple[dict[str, tuple[Any, int]], dict[str, int]]:
            """Synchronize declared plugin hooks, reusing unchanged callbacks and releasing stale ones."""
            declared_hooks = _discover_declared_hooks(target)
            previous = existing_hooks or {}
            updated_hooks: dict[str, tuple[Any, int]] = {}
            hook_ids: dict[str, int] = {}
            for java_name, (_old_fn, old_cid) in previous.items():
                if java_name not in declared_hooks:
                    conn.release_callback(old_cid)
            for java_name, hook_fn in declared_hooks.items():
                prev = previous.get(java_name)
                if prev is not None and prev[0] == hook_fn:
                    cid = prev[1]
                else:
                    if prev is not None:
                        conn.release_callback(prev[1])
                    cid = conn.register_callback(hook_fn, owner_id=owner_id, phase="init")
                updated_hooks[java_name] = (hook_fn, cid)
                hook_ids[java_name] = cid
            return updated_hooks, hook_ids

        def cleanup_plugin_runtime_state(
            owner_id: str | None,
            mod_name: str,
            plugin_dir: str,
            added_sys_path: bool,
            vendor_dir: str = "",
            added_vendor_path: bool = False,
        ) -> None:
            """Release callbacks, unload imported modules, and remove sys.path entries for an unloaded plugin."""
            conn.release_owner_callbacks(owner_id)
            sys.modules.pop(mod_name, None)
            if plugin_dir:
                try:
                    resolved_dir = Path(plugin_dir).resolve()
                except OSError:
                    resolved_dir = None
                if resolved_dir is not None:
                    stale_modules: list[str] = []
                    for name, mod in list(sys.modules.items()):
                        mod_file = getattr(mod, "__file__", None)
                        if not isinstance(mod_file, str) or not mod_file:
                            continue
                        try:
                            if Path(mod_file).resolve().is_relative_to(resolved_dir):
                                stale_modules.append(name)
                        except OSError:
                            continue
                    for name in stale_modules:
                        sys.modules.pop(name, None)
                if added_sys_path:
                    with contextlib.suppress(ValueError):
                        sys.path.remove(plugin_dir)
            if added_vendor_path and vendor_dir:
                with contextlib.suppress(ValueError):
                    sys.path.remove(vendor_dir)

        def resolve_plugin_target(mod: Any, symbol: str) -> Any:
            """Resolve the plugin instance or module target from a loaded Python plugin module."""
            if symbol:
                if not hasattr(mod, symbol):
                    raise AttributeError(f"Python plugin entrypoint symbol not found: {symbol}")
                attr = getattr(mod, symbol)
                return attr() if callable(attr) else attr
            if any(
                callable(getattr(mod, hook, None))
                for hook in ("init", "enable", "disable", "shutdown")
            ):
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
            """Handle a plugin lifecycle frame (init, enable, disable, shutdown) and reply to the host."""
            ftype = str(frame["t"])
            req_id = int(frame["id"])
            plugin_key = str(frame["pluginKey"])
            _THREAD_STATE.connection = conn
            _THREAD_STATE.exec_id = None
            _THREAD_STATE.script_args = {}
            try:
                if ftype in ("PL_LOAD", "PL_INIT"):
                    entry_path = Path(str(frame["path"]))
                    entry_symbol = str(frame.get("symbol") or "").strip()
                    owner_id = str(frame.get("owner") or "") or None
                    ctx_handle = int(frame["ctx"])
                    ctx_obj = conn.from_wire(
                        {
                            "$h": ctx_handle,
                            "$t": "dev.turboism.sdk.plugin.PluginContext",
                        }
                    )
                    _THREAD_STATE.context = ctx_obj
                    _THREAD_STATE.owner_id = owner_id
                    _THREAD_STATE.callback_phase = _CALLBACK_PHASE_INIT
                    conn._set_owner_phase(owner_id, _CALLBACK_PHASE_INIT)
                    plugin_dir = str(entry_path.parent)
                    vendor_dir_raw = str(frame.get("vendorDir") or "").strip()
                    sdk_root = str(Path(__file__).resolve().parent.parent)
                    added_vendor_path = False
                    if vendor_dir_raw and vendor_dir_raw not in sys.path:
                        try:
                            sdk_idx = sys.path.index(sdk_root)
                            sys.path.insert(sdk_idx + 1, vendor_dir_raw)
                        except ValueError:
                            sys.path.append(vendor_dir_raw)
                        added_vendor_path = True
                    added_sys_path = False
                    if plugin_dir and plugin_dir not in sys.path:
                        insert_at = 1 if sys.path and sys.path[0] == sdk_root else 0
                        sys.path.insert(insert_at, plugin_dir)
                        added_sys_path = True
                    with plugins_lock:
                        plugin_gen[0] += 1
                        mod_name = f"_turboism_pyplugin_{plugin_gen[0]}"
                    try:
                        spec = importlib.util.spec_from_file_location(mod_name, str(entry_path))
                        if spec is None or spec.loader is None:
                            raise ImportError(f"Could not load Python plugin module: {entry_path}")
                        mod = importlib.util.module_from_spec(spec)
                        sys.modules[mod_name] = mod
                        spec.loader.exec_module(mod)
                        target = resolve_plugin_target(mod, entry_symbol)
                        plugin_entry: dict[str, Any] = {
                            "target": target,
                            "ctx_obj": ctx_obj,
                            "owner_id": owner_id,
                            "mod_name": mod_name,
                            "plugin_dir": plugin_dir,
                            "added_sys_path": added_sys_path,
                            "vendor_dir": vendor_dir_raw,
                            "added_vendor_path": added_vendor_path,
                            "hook_callbacks": {},
                        }
                        with plugins_lock:
                            plugins[plugin_key] = plugin_entry
                        if ftype == "PL_INIT":
                            init_fn = getattr(target, "init", None)
                            if callable(init_fn):
                                init_fn(ctx_obj)
                        hook_callbacks, hook_ids = sync_plugin_hooks(target, owner_id, None)
                        with plugins_lock:
                            plugin_entry["hook_callbacks"] = hook_callbacks
                        discovered_subs = _discover_subscribed_event_descriptors(target)
                        serialized_subs: list[dict[str, Any]] = []
                        subscribed_type_set: set[str] = set()
                        for sub in discovered_subs:
                            cb_id = conn.register_callback(
                                sub["member"], owner_id=owner_id, phase="init"
                            )
                            subscribed_type_set.add(sub["event_type"])
                            sub_payload: dict[str, Any] = {
                                "eventType": sub["event_type"],
                                "priority": sub["priority"].name,
                                "threadAffinity": sub["thread_affinity"].name,
                                "cb": cb_id,
                                "signature": sub["signature"],
                                "noFailureInterception": bool(sub["no_failure_interception"]),
                            }
                            if sub["custom_topic"] is not None:
                                sub_payload["providerId"] = sub["custom_topic"][0]
                                sub_payload["eventId"] = sub["custom_topic"][1]
                            if sub["failure_boundary"] is not None:
                                sub_payload["failureBoundary"] = sub["failure_boundary"]
                            serialized_subs.append(sub_payload)
                        subscribed_types = sorted(subscribed_type_set)
                    except BaseException:
                        with plugins_lock:
                            plugins.pop(plugin_key, None)
                        conn._clear_owner_phase(owner_id)
                        cleanup_plugin_runtime_state(
                            owner_id,
                            mod_name,
                            plugin_dir,
                            added_sys_path,
                            vendor_dir_raw,
                            added_vendor_path,
                        )
                        raise
                    conn.send_frame(
                        {
                            "t": "PL_RES",
                            "id": req_id,
                            "ok": True,
                            "hooks": hook_ids,
                            "subscribedEvents": subscribed_types,
                            "eventSubscribers": serialized_subs,
                        }
                    )
                elif ftype == "PL_RUN_INIT":
                    with plugins_lock:
                        entry = plugins.get(plugin_key)
                    if entry is None:
                        raise RuntimeError(f"Python plugin is not loaded: {plugin_key}")
                    target = entry["target"]
                    ctx_obj = entry["ctx_obj"]
                    owner_id = entry["owner_id"]
                    _THREAD_STATE.context = ctx_obj
                    _THREAD_STATE.owner_id = owner_id
                    _THREAD_STATE.callback_phase = _CALLBACK_PHASE_INIT
                    conn._set_owner_phase(owner_id, _CALLBACK_PHASE_INIT)
                    init_fn = getattr(target, "init", None)
                    if callable(init_fn):
                        init_fn(ctx_obj)
                    with plugins_lock:
                        existing_hooks = dict(entry.get("hook_callbacks") or {})
                    hook_callbacks, hook_ids = sync_plugin_hooks(target, owner_id, existing_hooks)
                    with plugins_lock:
                        entry["hook_callbacks"] = hook_callbacks
                    conn.send_frame(
                        {
                            "t": "PL_RES",
                            "id": req_id,
                            "ok": True,
                            "hooks": hook_ids,
                        }
                    )
                elif ftype == "PL_ENABLE":
                    with plugins_lock:
                        entry = plugins.get(plugin_key)
                    if entry is None:
                        raise RuntimeError(f"Python plugin is not initialized: {plugin_key}")
                    target = entry["target"]
                    ctx_obj = entry["ctx_obj"]
                    owner_id = entry["owner_id"]
                    _THREAD_STATE.context = ctx_obj
                    _THREAD_STATE.owner_id = owner_id
                    _THREAD_STATE.callback_phase = _CALLBACK_PHASE_ENABLE
                    conn._set_owner_phase(owner_id, _CALLBACK_PHASE_ENABLE)
                    enable_fn = getattr(target, "enable", None)
                    try:
                        if callable(enable_fn):
                            enable_fn()
                    except BaseException:
                        conn._set_owner_phase(owner_id, _CALLBACK_PHASE_INIT)
                        raise
                    conn.send_frame({"t": "PL_RES", "id": req_id, "ok": True})
                elif ftype == "PL_DISABLE":
                    with plugins_lock:
                        entry = plugins.get(plugin_key)
                    if entry is not None:
                        target = entry["target"]
                        ctx_obj = entry["ctx_obj"]
                        owner_id = entry["owner_id"]
                        _THREAD_STATE.context = ctx_obj
                        _THREAD_STATE.owner_id = owner_id
                        _THREAD_STATE.callback_phase = _CALLBACK_PHASE_ENABLE
                        try:
                            disable_fn = getattr(target, "disable", None)
                            if callable(disable_fn):
                                disable_fn()
                        finally:
                            conn._set_owner_phase(owner_id, _CALLBACK_PHASE_INIT)
                    conn.send_frame({"t": "PL_RES", "id": req_id, "ok": True})
                elif ftype == "PL_SHUTDOWN":
                    with plugins_lock:
                        entry = plugins.pop(plugin_key, None)
                    if entry is not None:
                        target = entry["target"]
                        ctx_obj = entry["ctx_obj"]
                        owner_id = entry["owner_id"]
                        mod_name = entry["mod_name"]
                        plugin_dir = entry["plugin_dir"]
                        added_sys_path = entry["added_sys_path"]
                        vendor_dir = entry["vendor_dir"]
                        added_vendor_path = entry["added_vendor_path"]
                        _THREAD_STATE.context = ctx_obj
                        _THREAD_STATE.owner_id = owner_id
                        _THREAD_STATE.callback_phase = None
                        try:
                            shutdown_fn = getattr(target, "shutdown", None)
                            if callable(shutdown_fn):
                                shutdown_fn()
                        finally:
                            conn._clear_owner_phase(owner_id)
                            cleanup_plugin_runtime_state(
                                owner_id,
                                mod_name,
                                plugin_dir,
                                added_sys_path,
                                vendor_dir,
                                added_vendor_path,
                            )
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
                _THREAD_STATE.callback_phase = None

        conn.dispatch_loop(execute_run, execute_plugin_lifecycle, cancel_run, handle_hello_ack)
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
    """CLI entry point for launching the Turboism Python SDK worker process."""
    auth_token = os.environ.pop(ENV_AUTH_TOKEN, "")
    if len(sys.argv) < 2 or not auth_token:
        print(
            f"Usage: {ENV_AUTH_TOKEN}=<token> python -m turboism._runtime <endpoint>",
            file=sys.stderr,
        )
        return 2
    return run_worker_main(sys.argv[1], auth_token)
