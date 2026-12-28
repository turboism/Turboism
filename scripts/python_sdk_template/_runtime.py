"""Pure-Python core runtime, MessagePack codec, shared-memory views, live transactions, and async futures.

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

import array
import asyncio
import contextlib
import ctypes
import errno
import functools
import importlib.util
import inspect
import io
import mmap
import os
import re
import socket
import struct
import sys
import threading
import time
import traceback
import types
import warnings
import weakref
from collections import deque
from collections.abc import Callable, Generator, Iterable, Iterator
from concurrent.futures import ThreadPoolExecutor
from dataclasses import fields, is_dataclass
from pathlib import Path
from typing import TYPE_CHECKING, Any, ClassVar, Generic, TypeVar

if TYPE_CHECKING:
    from typing import TypeGuard

try:
    import fcntl as _fcntl
except ImportError:  # pragma: no cover - Windows
    _fcntl = None  # type: ignore[assignment]

_T = TypeVar("_T")
_TClosable = TypeVar("_TClosable", bound="ClosableSdkObject")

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
_WARNED_MISSING_CAPABILITIES_LOCK = threading.Lock()
_WARNED_MISSING_CAPABILITIES: set[str] = set()
_DEFAULT_ASYNC_CALLBACK_WORKERS = 8
_DEFAULT_SYNC_CALLBACK_WORKERS = 16
_DEFAULT_SYNC_CALLBACK_MAX_IN_FLIGHT = 64
_DEFAULT_ASYNC_MAILBOX_CAPACITY = 1024
_CALLBACK_PHASE_INIT = "init"
_CALLBACK_PHASE_ENABLE = "enable"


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


DEFAULT_STREAM_CHUNK_BYTES = 256 * 1024
MAX_STREAM_CHUNK_BYTES = 4 * 1024 * 1024
ENV_SANDBOX_MODE = "TURBOISM_PYTHON_SANDBOX_MODE"
ENV_ALLOWED_WRITE_ROOTS = "TURBOISM_PYTHON_ALLOWED_WRITE_ROOTS"
_ENV_READ_ONLY_ROOTS = "TURBOISM_PYTHON_READ_ONLY_ROOTS"
ENV_OS_SANDBOX_BACKEND = "TURBOISM_PYTHON_OS_SANDBOX"
ENV_SANDBOX_FAIL_CLOSED = "TURBOISM_PYTHON_SANDBOX_FAIL_CLOSED"
ENV_SANDBOX_PERMISSIONS = "TURBOISM_PYTHON_SANDBOX_PERMISSIONS"
ENV_WORKERS_ROOT = "TURBOISM_PYTHON_WORKERS_ROOT"

_PERM_FILE_WRITE = "turboism.file.write"
_PERM_NETWORK_FETCH = "turboism.network.fetch"
_PERM_PROCESS_RUN = "turboism.process.run"

_NATIVE_LOAD_AUDIT_EVENTS = frozenset(
    {
        "ctypes.dlopen",
        "ctypes.dlsym",
    }
)

_PR_SET_NO_NEW_PRIVS = 38
_SYS_LANDLOCK_CREATE_RULESET = 444
_SYS_LANDLOCK_ADD_RULE = 445
_SYS_LANDLOCK_RESTRICT_SELF = 446
_LANDLOCK_CREATE_RULESET_VERSION = 1 << 0
_LANDLOCK_RULE_PATH_BENEATH = 1
_LANDLOCK_RULE_NET_PORT = 2
_LANDLOCK_ACCESS_FS_EXECUTE = 1 << 0
_LANDLOCK_ACCESS_FS_WRITE_FILE = 1 << 1
_LANDLOCK_ACCESS_FS_READ_FILE = 1 << 2
_LANDLOCK_ACCESS_FS_READ_DIR = 1 << 3
_LANDLOCK_ACCESS_FS_REMOVE_DIR = 1 << 4
_LANDLOCK_ACCESS_FS_REMOVE_FILE = 1 << 5
_LANDLOCK_ACCESS_FS_MAKE_CHAR = 1 << 6
_LANDLOCK_ACCESS_FS_MAKE_DIR = 1 << 7
_LANDLOCK_ACCESS_FS_MAKE_REG = 1 << 8
_LANDLOCK_ACCESS_FS_MAKE_SOCK = 1 << 9
_LANDLOCK_ACCESS_FS_MAKE_FIFO = 1 << 10
_LANDLOCK_ACCESS_FS_MAKE_BLOCK = 1 << 11
_LANDLOCK_ACCESS_FS_MAKE_SYM = 1 << 12
_LANDLOCK_ACCESS_FS_REFER = 1 << 13
_LANDLOCK_ACCESS_FS_TRUNCATE = 1 << 14
_LANDLOCK_ACCESS_FS_FILE_ONLY_MASK = (
    _LANDLOCK_ACCESS_FS_EXECUTE
    | _LANDLOCK_ACCESS_FS_WRITE_FILE
    | _LANDLOCK_ACCESS_FS_READ_FILE
    | _LANDLOCK_ACCESS_FS_TRUNCATE
)
_LANDLOCK_ACCESS_NET_BIND_TCP = 1 << 0
_LANDLOCK_ACCESS_NET_CONNECT_TCP = 1 << 1

_SUBPROCESS_AUDIT_EVENTS = frozenset(
    {
        "subprocess.Popen",
        "os.system",
        "os.posix_spawn",
        "os.spawn",
        "os.exec",
        "os.fork",
        "os.forkpty",
        "os.startfile",
    }
)
_NETWORK_AUDIT_EVENTS = frozenset(
    {
        "socket.connect",
        "socket.bind",
        "socket.sendto",
        "socket.sendmsg",
        "socket.getaddrinfo",
        "http.client.connect",
        "urllib.Request",
    }
)
# Maps filesystem mutation audit events to (path_arg_indices, dir_fd_arg_indices).
_FS_MUTATION_EVENT_SPEC: dict[str, tuple[tuple[int, ...], tuple[int, ...]]] = {
    "os.remove": ((0,), (1,)),
    "os.rmdir": ((0,), (1,)),
    "os.rename": ((0, 1), (2, 3)),
    "os.mkdir": ((0,), (2,)),
    "os.chmod": ((0,), (2,)),
    "os.chown": ((0,), (3,)),
    "os.symlink": ((0, 1), (2,)),
    "os.link": ((0, 1), (2, 3)),
    "os.truncate": ((0,), ()),
    "shutil.rmtree": ((0,), (1,)),
    "shutil.copyfile": ((0, 1), ()),
    "shutil.move": ((0, 1), ()),
}
# Maps each filesystem mutation audit event to ((path_arg_idx, paired_dir_fd_arg_idx | None), ...).
_FS_MUTATION_PATH_DIR_FD_PAIRS: dict[str, tuple[tuple[int, int | None], ...]] = {
    "os.remove": ((0, 1),),
    "os.rmdir": ((0, 1),),
    "os.rename": ((0, 2), (1, 3)),
    "os.mkdir": ((0, 2),),
    "os.chmod": ((0, 2),),
    "os.chown": ((0, 3),),
    "os.symlink": ((0, None), (1, 2)),
    "os.link": ((0, 2), (1, 3)),
    "os.truncate": ((0, None),),
    "shutil.rmtree": ((0, 1),),
    "shutil.copyfile": ((0, None), (1, None)),
    "shutil.move": ((0, None), (1, None)),
}
_DARWIN_F_GETPATH = 50
_DARWIN_MAXPATHLEN = 1024
_LINUX_DELETED_FD_SUFFIX = " (deleted)"
_FS_MUTATION_AUDIT_EVENTS = frozenset(_FS_MUTATION_EVENT_SPEC.keys())
# Path argument indices that are actually mutated (written/deleted/created) by each event.
# Used for read-only protected root enforcement so reading from a protected root (e.g. shutil.copyfile src)
# remains permitted while mutating a protected root is always blocked.
_FS_MUTATION_TARGET_INDICES: dict[str, tuple[int, ...]] = {
    "shutil.copyfile": (1,),
    "os.symlink": (1,),
}
_WRITE_OPEN_FLAGS = (
    getattr(os, "O_WRONLY", 1)
    | getattr(os, "O_RDWR", 2)
    | getattr(os, "O_CREAT", 64)
    | getattr(os, "O_TRUNC", 512)
    | getattr(os, "O_APPEND", 1024)
)
_SANDBOX_INSTALLED = False


def _is_raw_int_fd(val: Any) -> bool:
    return isinstance(val, int) and not isinstance(val, bool)


def _resolve_audit_path(raw: Any) -> Path | None:
    if _is_raw_int_fd(raw):
        return None
    if isinstance(raw, bytes):
        try:
            raw = os.fsdecode(raw)
        except (TypeError, ValueError, UnicodeDecodeError):
            return None
    if isinstance(raw, (str, os.PathLike)):
        try:
            return Path(os.path.realpath(os.fspath(raw)))
        except (TypeError, ValueError, OSError):
            return None
    return None


def _parse_loopback_tcp_port(endpoint: str) -> int | None:
    prefix = "tcp://127.0.0.1:"
    if not endpoint.startswith(prefix):
        return None
    raw_port = endpoint[len(prefix) :].strip()
    try:
        port = int(raw_port)
    except ValueError:
        return None
    return port if 1 <= port <= 65535 else None


def _is_within_roots(candidate: Path, roots: tuple[Path, ...]) -> bool:
    for root in roots:
        try:
            candidate.relative_to(root)
            return True
        except ValueError:
            continue
    return False


class _LandlockRulesetAttr(ctypes.Structure):
    _fields_ = [
        ("handled_access_fs", ctypes.c_uint64),
        ("handled_access_net", ctypes.c_uint64),
    ]


class _LandlockPathBeneathAttr(ctypes.Structure):
    _pack_ = 1
    _fields_ = [
        ("allowed_access", ctypes.c_uint64),
        ("parent_fd", ctypes.c_int32),
    ]


class _LandlockNetPortAttr(ctypes.Structure):
    _fields_ = [
        ("allowed_access", ctypes.c_uint64),
        ("port", ctypes.c_uint64),
    ]


def _apply_linux_landlock(
    allowed_write_roots: tuple[Path, ...],
    worker_perms: frozenset[str] = frozenset(),
    *,
    allowed_tcp_connect_ports: tuple[int, ...] = (),
    read_only_roots: tuple[Path, ...] = (),
    libc: Any = None,
    open_fn: Callable[[str, int], int] = os.open,
    close_fn: Callable[[int], None] = os.close,
    exists_fn: Callable[[str], bool] = os.path.exists,
    isdir_fn: Callable[[str], bool] = os.path.isdir,
) -> int:
    """Enforces Linux kernel Landlock rulesets and PR_SET_NO_NEW_PRIVS on the current process.

    Returns the active Landlock ABI version (>= 1) on success, or raises OSError on failure.
    """
    if libc is None:
        libc = ctypes.CDLL(None, use_errno=True)

    abi = int(
        libc.syscall(
            ctypes.c_long(_SYS_LANDLOCK_CREATE_RULESET),
            ctypes.c_void_p(0),
            ctypes.c_size_t(0),
            ctypes.c_uint32(_LANDLOCK_CREATE_RULESET_VERSION),
        )
    )
    if abi < 1:
        err = ctypes.get_errno() or errno.ENOSYS
        raise OSError(err, f"Linux Landlock ABI unavailable (rc={abi})")

    handled_fs = (1 << 13) - 1
    if abi >= 2:
        handled_fs |= _LANDLOCK_ACCESS_FS_REFER
    if abi >= 3:
        handled_fs |= _LANDLOCK_ACCESS_FS_TRUNCATE

    handled_net = 0
    if _PERM_NETWORK_FETCH not in worker_perms:
        if abi >= 4:
            handled_net = _LANDLOCK_ACCESS_NET_BIND_TCP | _LANDLOCK_ACCESS_NET_CONNECT_TCP
        else:
            sys.__stderr__.write(
                f"[turboism-python] SECURITY WARNING: Linux Landlock ABI v{abi} < v4 does not restrict TCP "
                "connections; relying on PEP 578 audit hook for network isolation.\n"
            )
            sys.__stderr__.flush()

    ruleset_attr = _LandlockRulesetAttr(
        handled_access_fs=handled_fs, handled_access_net=handled_net
    )
    attr_size = ctypes.sizeof(_LandlockRulesetAttr) if abi >= 4 else ctypes.sizeof(ctypes.c_uint64)
    ruleset_fd = int(
        libc.syscall(
            ctypes.c_long(_SYS_LANDLOCK_CREATE_RULESET),
            ctypes.byref(ruleset_attr),
            ctypes.c_size_t(attr_size),
            ctypes.c_uint32(0),
        )
    )
    if ruleset_fd < 0:
        err = ctypes.get_errno() or errno.EINVAL
        raise OSError(err, f"landlock_create_ruleset failed (rc={ruleset_fd})")

    open_flags = getattr(os, "O_PATH", 0x200000) | getattr(os, "O_CLOEXEC", 0)
    added_rules: set[tuple[str, int]] = set()

    def _add_path_rule(path_str: str, desired_access: int) -> None:
        rule_key = (path_str, desired_access)
        if rule_key in added_rules:
            return
        parent_fd = open_fn(path_str, open_flags)
        try:
            is_dir = isdir_fn(path_str)
            if is_dir:
                allowed = desired_access & handled_fs
            else:
                allowed = desired_access & _LANDLOCK_ACCESS_FS_FILE_ONLY_MASK & handled_fs
            path_attr = _LandlockPathBeneathAttr(allowed_access=allowed, parent_fd=parent_fd)
            rc = int(
                libc.syscall(
                    ctypes.c_long(_SYS_LANDLOCK_ADD_RULE),
                    ctypes.c_int(ruleset_fd),
                    ctypes.c_int(_LANDLOCK_RULE_PATH_BENEATH),
                    ctypes.byref(path_attr),
                    ctypes.c_uint32(0),
                )
            )
            if rc != 0:
                err = ctypes.get_errno() or errno.EINVAL
                raise OSError(err, f"landlock_add_rule failed for {path_str} (rc={rc})")
            added_rules.add(rule_key)
        finally:
            close_fn(parent_fd)

    def _add_net_port_rule(port: int, desired_access: int) -> None:
        net_attr = _LandlockNetPortAttr(allowed_access=desired_access & handled_net, port=port)
        rc = int(
            libc.syscall(
                ctypes.c_long(_SYS_LANDLOCK_ADD_RULE),
                ctypes.c_int(ruleset_fd),
                ctypes.c_int(_LANDLOCK_RULE_NET_PORT),
                ctypes.byref(net_attr),
                ctypes.c_uint32(0),
            )
        )
        if rc != 0:
            err = ctypes.get_errno() or errno.EINVAL
            raise OSError(err, f"landlock_add_rule(NET_PORT) failed for port {port} (rc={rc})")

    try:
        read_access = (
            _LANDLOCK_ACCESS_FS_EXECUTE
            | _LANDLOCK_ACCESS_FS_READ_FILE
            | _LANDLOCK_ACCESS_FS_READ_DIR
        )
        # Landlock path rules are recursive and additive; bwrap and the audit hook enforce subtree exclusions.
        _add_path_rule("/", read_access)
        if _PERM_FILE_WRITE in worker_perms:
            _add_path_rule("/", handled_fs)
        else:
            seen: set[str] = set()
            for root in allowed_write_roots:
                root_str = str(root)
                if root_str in seen or not exists_fn(root_str):
                    continue
                if read_only_roots and _is_within_roots(root, read_only_roots):
                    continue
                seen.add(root_str)
                _add_path_rule(root_str, handled_fs)
            if exists_fn("/dev/null"):
                _add_path_rule(
                    "/dev/null",
                    _LANDLOCK_ACCESS_FS_READ_FILE
                    | _LANDLOCK_ACCESS_FS_WRITE_FILE
                    | _LANDLOCK_ACCESS_FS_TRUNCATE,
                )

        if handled_net and allowed_tcp_connect_ports:
            seen_ports: set[int] = set()
            for port in allowed_tcp_connect_ports:
                if port in seen_ports or not (1 <= port <= 65535):
                    continue
                seen_ports.add(port)
                _add_net_port_rule(port, _LANDLOCK_ACCESS_NET_CONNECT_TCP)

        prctl_rc = int(
            libc.prctl(
                ctypes.c_int(_PR_SET_NO_NEW_PRIVS),
                ctypes.c_ulong(1),
                ctypes.c_ulong(0),
                ctypes.c_ulong(0),
                ctypes.c_ulong(0),
            )
        )
        if prctl_rc != 0:
            err = ctypes.get_errno() or errno.EPERM
            raise OSError(err, f"prctl(PR_SET_NO_NEW_PRIVS) failed (rc={prctl_rc})")

        restrict_rc = int(
            libc.syscall(
                ctypes.c_long(_SYS_LANDLOCK_RESTRICT_SELF),
                ctypes.c_int(ruleset_fd),
                ctypes.c_uint32(0),
            )
        )
        if restrict_rc != 0:
            err = ctypes.get_errno() or errno.EPERM
            raise OSError(err, f"landlock_restrict_self failed (rc={restrict_rc})")
    finally:
        close_fn(ruleset_fd)

    return abi


def _install_runtime_sandbox(
    sandbox_mode: str,
    allowed_write_roots: tuple[Path, ...],
    os_backend: str,
    *,
    fail_closed: bool = False,
    worker_perms: frozenset[str] = frozenset(),
    workers_root: Path | None = None,
    allowed_tcp_connect_ports: tuple[int, ...] = (),
    read_only_roots: tuple[Path, ...] = (),
) -> tuple[bool, str]:
    global _SANDBOX_INSTALLED
    if _SANDBOX_INSTALLED or sandbox_mode != "enforced":
        return (False, "disabled")
    _SANDBOX_INSTALLED = True

    canonical_write_roots = tuple(Path(os.path.realpath(str(p))) for p in allowed_write_roots)
    canonical_workers_root = (
        Path(os.path.realpath(str(workers_root))) if workers_root is not None else None
    )
    canonical_read_only_roots = tuple(Path(os.path.realpath(str(p))) for p in read_only_roots)

    os_confined = False
    active_backend = "audit-hook-only"

    if os_backend == "linux-landlock":
        if sys.platform.startswith("linux"):
            try:
                abi = _apply_linux_landlock(
                    canonical_write_roots,
                    worker_perms,
                    allowed_tcp_connect_ports=allowed_tcp_connect_ports,
                    read_only_roots=canonical_read_only_roots,
                )
                active_backend = "linux-landlock"
                if _PERM_NETWORK_FETCH not in worker_perms and abi < 4:
                    os_confined = False
                    if fail_closed:
                        raise RuntimeError(
                            f"Linux Landlock ABI v{abi} < v4 does not enforce network confinement under fail-closed policy"
                        )
                else:
                    os_confined = True
            except (OSError, AttributeError, RuntimeError) as exc:
                sys.__stderr__.write(
                    f"[turboism-python] Linux Landlock confinement failed: {exc}\n"
                )
                sys.__stderr__.flush()
                if fail_closed:
                    raise RuntimeError(
                        f"Linux Landlock confinement failed under fail-closed policy: {exc}"
                    ) from exc
        elif fail_closed:
            raise RuntimeError(
                "linux-landlock backend requested on non-Linux platform under fail-closed policy"
            )
    elif os_backend == "windows-job-acl":
        # Windows Job Object is owned by the Java host (not inside this worker process).
        # Without AppContainer/Restricted Token OS filesystem & network isolation, report os_confined=False.
        os_confined = False
        active_backend = "windows-job-acl"
        if fail_closed:
            raise RuntimeError(
                "Windows AppContainer/Restricted Token OS confinement is unavailable under fail-closed policy"
            )
    elif os_backend in ("macos-seatbelt", "linux-bwrap"):
        os_confined = True
        active_backend = os_backend
    elif fail_closed:
        raise RuntimeError(
            f"Python worker OS sandbox backend '{os_backend}' is not confined and fail-closed policy is enabled"
        )

    sealed_worker_perms = frozenset(str(p) for p in worker_perms)
    allow_file_write = _PERM_FILE_WRITE in sealed_worker_perms
    allow_network_fetch = _PERM_NETWORK_FETCH in sealed_worker_perms
    allow_process_run = _PERM_PROCESS_RUN in sealed_worker_perms
    native_load_events = _NATIVE_LOAD_AUDIT_EVENTS
    subprocess_events = _SUBPROCESS_AUDIT_EVENTS
    network_events = _NETWORK_AUDIT_EVENTS
    fs_mutation_spec = dict(_FS_MUTATION_EVENT_SPEC)
    fs_mutation_path_dir_fd_pairs = dict(_FS_MUTATION_PATH_DIR_FD_PAIRS)
    fs_mutation_events = frozenset(fs_mutation_spec.keys())
    fs_mutation_target_indices = dict(_FS_MUTATION_TARGET_INDICES)
    write_open_flags = int(_WRITE_OPEN_FLAGS)
    perm_file_write = _PERM_FILE_WRITE
    perm_network_fetch = _PERM_NETWORK_FETCH
    perm_process_run = _PERM_PROCESS_RUN
    is_raw_int_fd = _is_raw_int_fd
    is_within_roots = _is_within_roots
    path_cls = Path
    realpath_fn = os.path.realpath
    abspath_fn = os.path.abspath
    readlink_fn = os.readlink
    fspath_fn = os.fspath
    fsdecode_fn = os.fsdecode
    isabs_fn = os.path.isabs
    join_fn = os.path.join
    raw_os_open = os.open
    platform_str = sys.platform
    fcntl_fn = _fcntl.fcntl if _fcntl is not None else None
    f_getpath_cmd = getattr(_fcntl, "F_GETPATH", _DARWIN_F_GETPATH) if _fcntl is not None else None
    darwin_maxpathlen = _DARWIN_MAXPATHLEN
    deleted_fd_suffix = _LINUX_DELETED_FD_SUFFIX
    pathlike_cls = os.PathLike
    symlink_src_types = (str, bytes, os.PathLike)
    permission_error_cls = PermissionError

    def _sealed_resolve_fd_path(fd: int) -> Path | None:
        if not is_raw_int_fd(fd) or fd < 0:
            return None
        if platform_str.startswith("linux"):
            try:
                raw_target = readlink_fn(f"/proc/self/fd/{fd}")
            except OSError:
                return None
            if not raw_target or not isabs_fn(raw_target) or raw_target.endswith(deleted_fd_suffix):
                return None
            try:
                return path_cls(realpath_fn(raw_target))
            except (TypeError, ValueError, OSError):
                return None
        if platform_str == "darwin" and fcntl_fn is not None and f_getpath_cmd is not None:
            try:
                buf = fcntl_fn(fd, f_getpath_cmd, b"\x00" * darwin_maxpathlen)
            except OSError:
                return None
            raw_bytes = buf.split(b"\x00", 1)[0]
            if not raw_bytes:
                return None
            try:
                raw_target = fsdecode_fn(raw_bytes)
            except (TypeError, ValueError, UnicodeDecodeError):
                return None
            if not isabs_fn(raw_target):
                return None
            try:
                return path_cls(realpath_fn(raw_target))
            except (TypeError, ValueError, OSError):
                return None
        return None

    def _sealed_resolve_audit_path(raw: Any) -> Path | None:
        if is_raw_int_fd(raw):
            return None
        if isinstance(raw, pathlike_cls):
            try:
                raw = fspath_fn(raw)
            except (TypeError, ValueError, OSError):
                return None
        if isinstance(raw, bytes):
            try:
                raw = fsdecode_fn(raw)
            except (TypeError, ValueError, UnicodeDecodeError):
                return None
        if isinstance(raw, str):
            try:
                return path_cls(realpath_fn(raw))
            except (TypeError, ValueError, OSError):
                return None
        return None

    def _sealed_resolve_path_with_dir_fd(raw: Any, dir_fd: Any) -> Path | None:
        if is_raw_int_fd(raw):
            return _sealed_resolve_fd_path(raw)
        if isinstance(raw, pathlike_cls):
            try:
                raw = fspath_fn(raw)
            except (TypeError, ValueError, OSError):
                return None
        if isinstance(raw, bytes):
            try:
                raw = fsdecode_fn(raw)
            except (TypeError, ValueError, UnicodeDecodeError):
                return None
        if not isinstance(raw, str):
            return None
        has_dir_fd = dir_fd is not None and (not is_raw_int_fd(dir_fd) or dir_fd != -1)
        if has_dir_fd and not isabs_fn(raw):
            if not is_raw_int_fd(dir_fd) or dir_fd < 0:
                return None
            base_dir = _sealed_resolve_fd_path(dir_fd)
            if base_dir is None:
                return None
            try:
                return path_cls(realpath_fn(join_fn(str(base_dir), raw)))
            except (TypeError, ValueError, OSError):
                return None
        try:
            return path_cls(realpath_fn(raw))
        except (TypeError, ValueError, OSError):
            return None

    def _is_non_absolute_open_path(raw: Any) -> bool:
        if is_raw_int_fd(raw):
            return False
        candidate = raw
        if isinstance(candidate, pathlike_cls):
            try:
                candidate = fspath_fn(candidate)
            except (TypeError, ValueError, OSError):
                return True
        if isinstance(candidate, bytes):
            try:
                candidate = fsdecode_fn(candidate)
            except (TypeError, ValueError, UnicodeDecodeError):
                return True
        if isinstance(candidate, str):
            return not isabs_fn(candidate)
        return True

    def _guarded_os_open(
        path: Any, flags: int, mode: int = 0o777, *, dir_fd: int | None = None
    ) -> int:
        if dir_fd is not None:
            resolved = _sealed_resolve_path_with_dir_fd(path, dir_fd)
            if resolved is None:
                raise permission_error_cls(
                    f"Turboism sandbox blocked os.open({path!r}) with unverifiable dir_fd={dir_fd!r}: "
                    "cannot verify workspace, cross-worker, and read-only root boundaries"
                )
            if (
                canonical_workers_root is not None
                and is_within_roots(resolved, (canonical_workers_root,))
                and not is_within_roots(resolved, canonical_write_roots)
            ):
                raise permission_error_cls(
                    f"Turboism sandbox blocked cross-worker os.open via dir_fd ({resolved}): "
                    "sibling worker directories and SharedMemoryArena files are isolated"
                )
            try:
                is_write = bool(int(flags) & write_open_flags)
            except (TypeError, ValueError):
                is_write = True
            if (
                is_write
                and canonical_read_only_roots
                and is_within_roots(resolved, canonical_read_only_roots)
            ):
                raise permission_error_cls(
                    f"Turboism sandbox blocked filesystem write via dir_fd to read-only protected path ({resolved}): "
                    "plugin install, vendor, and SDK directories are immutable"
                )
            if (
                is_write
                and not allow_file_write
                and not is_within_roots(resolved, canonical_write_roots)
            ):
                raise permission_error_cls(
                    f"Turboism sandbox blocked filesystem write via dir_fd outside workspace ({resolved}): "
                    f"missing declared permission '{perm_file_write}'"
                )
            return raw_os_open(str(resolved), flags, mode)
        norm_path = path
        if isinstance(norm_path, pathlike_cls):
            norm_path = fspath_fn(norm_path)
        if isinstance(norm_path, (str, bytes)) and norm_path and not isabs_fn(norm_path):
            norm_path = abspath_fn(norm_path)
        return raw_os_open(norm_path, flags, mode)

    def _turboism_audit_hook(event: str, args: tuple[Any, ...]) -> None:
        if event in native_load_events:
            raise permission_error_cls(
                f"Turboism sandbox blocked native library call ({event}): "
                "ctypes dynamic loading is disabled in confined workers"
            )

        if event in subprocess_events:
            if not allow_process_run:
                raise permission_error_cls(
                    f"Turboism sandbox blocked subprocess execution ({event}): "
                    f"missing declared permission '{perm_process_run}'"
                )
            return

        if event in network_events:
            if not allow_network_fetch:
                raise permission_error_cls(
                    f"Turboism sandbox blocked network access ({event}): "
                    f"missing declared permission '{perm_network_fetch}'"
                )
            return

        if event == "open" and len(args) >= 2:
            raw_path, mode = args[0], args[1]
            flags = args[2] if len(args) >= 3 and isinstance(args[2], int) else 0
            is_write = (
                isinstance(mode, str) and any(c in mode for c in ("w", "a", "x", "+"))
            ) or bool(flags & write_open_flags)
            if (
                mode is None
                and not is_raw_int_fd(raw_path)
                and _is_non_absolute_open_path(raw_path)
            ):
                if is_write:
                    raise permission_error_cls(
                        f"Turboism sandbox blocked relative-path low-level open write ({raw_path!r}): "
                        "cannot verify dir_fd target against workspace and read-only boundaries"
                    )
                if canonical_workers_root is not None:
                    raise permission_error_cls(
                        f"Turboism sandbox blocked relative-path low-level open ({raw_path!r}): "
                        "cannot verify dir_fd target against cross-worker isolation boundaries"
                    )
            roots = canonical_write_roots
            resolved_open = (
                _sealed_resolve_fd_path(raw_path)
                if is_raw_int_fd(raw_path)
                else _sealed_resolve_audit_path(raw_path)
            )
            if (
                canonical_workers_root is not None
                and resolved_open is not None
                and is_within_roots(resolved_open, (canonical_workers_root,))
                and not is_within_roots(resolved_open, roots)
            ):
                raise permission_error_cls(
                    f"Turboism sandbox blocked cross-worker access ({resolved_open}): "
                    "sibling worker directories and SharedMemoryArena files are isolated"
                )
            if is_write and canonical_read_only_roots:
                if is_raw_int_fd(raw_path) and resolved_open is None:
                    raise permission_error_cls(
                        f"Turboism sandbox blocked write via unverifiable integer file descriptor ({raw_path}): "
                        "cannot verify read-only protected path boundaries"
                    )
                if resolved_open is not None and is_within_roots(
                    resolved_open, canonical_read_only_roots
                ):
                    raise permission_error_cls(
                        f"Turboism sandbox blocked filesystem write to read-only protected path ({resolved_open}): "
                        "plugin install, vendor, and SDK directories are immutable"
                    )
            if is_write and not allow_file_write:
                if is_raw_int_fd(raw_path):
                    raise permission_error_cls(
                        f"Turboism sandbox blocked write via unchecked integer file descriptor ({raw_path}): "
                        f"missing declared permission '{perm_file_write}'"
                    )
                if resolved_open is None or not is_within_roots(resolved_open, roots):
                    raise permission_error_cls(
                        f"Turboism sandbox blocked filesystem write outside workspace ({resolved_open or raw_path!r}): "
                        f"missing declared permission '{perm_file_write}'"
                    )
            return

        if event in fs_mutation_events:
            path_indices, dir_fd_indices = fs_mutation_spec[event]
            pairs = fs_mutation_path_dir_fd_pairs.get(
                event, tuple((idx, None) for idx in path_indices)
            )
            mutated_indices = fs_mutation_target_indices.get(event, path_indices)
            roots = canonical_write_roots
            for idx, dir_fd_idx in pairs:
                if idx >= len(args):
                    continue
                arg = args[idx]
                dir_fd_arg = (
                    args[dir_fd_idx] if dir_fd_idx is not None and dir_fd_idx < len(args) else None
                )
                has_dir_fd = dir_fd_arg is not None and (
                    not is_raw_int_fd(dir_fd_arg) or dir_fd_arg != -1
                )
                target = _sealed_resolve_path_with_dir_fd(arg, dir_fd_arg)
                is_mutated_arg = idx in mutated_indices
                if target is None:
                    if (
                        is_mutated_arg
                        and (is_raw_int_fd(arg) or has_dir_fd)
                        and (canonical_read_only_roots or canonical_workers_root is not None)
                    ):
                        raise permission_error_cls(
                            f"Turboism sandbox blocked filesystem mutation ({event}) with unverifiable "
                            "file descriptor or dir_fd: cannot verify read-only and cross-worker boundaries"
                        )
                    continue
                if (
                    canonical_workers_root is not None
                    and is_within_roots(target, (canonical_workers_root,))
                    and not is_within_roots(target, roots)
                ):
                    raise permission_error_cls(
                        f"Turboism sandbox blocked cross-worker filesystem operation ({event}: {target}): "
                        "sibling worker directories and SharedMemoryArena files are isolated"
                    )
                if (
                    is_mutated_arg
                    and canonical_read_only_roots
                    and is_within_roots(target, canonical_read_only_roots)
                ):
                    raise permission_error_cls(
                        f"Turboism sandbox blocked filesystem mutation ({event}: {target}) "
                        "in read-only protected path: plugin install, vendor, and SDK directories are immutable"
                    )
            if allow_file_write:
                return
            for idx in dir_fd_indices:
                if idx < len(args) and is_raw_int_fd(args[idx]) and args[idx] >= 0:
                    raise permission_error_cls(
                        f"Turboism sandbox blocked filesystem mutation ({event}) with dir_fd={args[idx]}: "
                        f"missing declared permission '{perm_file_write}'"
                    )
            for idx in path_indices:
                if idx >= len(args):
                    continue
                arg = args[idx]
                if is_raw_int_fd(arg):
                    raise permission_error_cls(
                        f"Turboism sandbox blocked filesystem mutation ({event}) on raw file descriptor {arg}: "
                        f"missing declared permission '{perm_file_write}'"
                    )
                target = _sealed_resolve_audit_path(arg)
                if target is None or not is_within_roots(target, roots):
                    raise permission_error_cls(
                        f"Turboism sandbox blocked filesystem mutation ({event}: {target or arg!r}): "
                        f"missing declared permission '{perm_file_write}'"
                    )
            if event == "os.symlink" and len(args) >= 2:
                raw_src, raw_dst = args[0], args[1]
                dst_path = _sealed_resolve_audit_path(raw_dst)
                if dst_path is not None and isinstance(raw_src, symlink_src_types):
                    try:
                        src_str = fsdecode_fn(raw_src)
                        if isabs_fn(src_str):
                            link_target = path_cls(realpath_fn(src_str))
                        else:
                            link_target = path_cls(
                                realpath_fn(join_fn(str(dst_path.parent), src_str))
                            )
                    except (TypeError, ValueError, OSError):
                        link_target = None
                    if link_target is None or not is_within_roots(link_target, roots):
                        raise permission_error_cls(
                            f"Turboism sandbox blocked symlink targeting path outside workspace ({link_target}): "
                            f"missing declared permission '{perm_file_write}'"
                        )

    os.open = _guarded_os_open  # type: ignore[assignment]
    for _native_mod_name in (os.name, "posix", "nt"):
        _native_os_mod = sys.modules.get(_native_mod_name)
        if _native_os_mod is not None and hasattr(_native_os_mod, "open"):
            _native_os_mod.open = _guarded_os_open
    sys.addaudithook(_turboism_audit_hook)
    return (os_confined, active_backend)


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


# ---------------------------------------------------------------------------
# SDK Type System & Zero-Copy Shared Memory Views
# ---------------------------------------------------------------------------

_GENERATED_CLASSES: dict[str, type[Any]] = {}
_THREAD_STATE = threading.local()


def register_generated_class(binary_name: str, cls: type[Any]) -> None:
    """Register a generated Python SDK proxy class for a Java binary class name."""
    _GENERATED_CLASSES[binary_name] = cls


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

    @classmethod
    def _create_pending(cls, tx_ref: int, tx_owner: DeferredAuthoringTransaction) -> SdkObject:
        obj = cls.__new__(cls)
        obj._handle_id = None
        obj._conn = tx_owner._conn
        obj._finalizer = None
        obj._tx_ref = tx_ref
        obj._tx_owner = tx_owner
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
    return all(_arg_matches_overload_type(arg, spec) for arg, spec in zip(args, specs))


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


# ---------------------------------------------------------------------------
# Read-Through Deferred-Commit Authoring Transactions (Zero EDT Lock Holding)
# ---------------------------------------------------------------------------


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


_EVENT_PRIORITY_TYPE = "dev.turboism.sdk.event.EventPriority"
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
    if _KNOWN_EVENT_TYPES_CACHE is not False:
        return _KNOWN_EVENT_TYPES_CACHE if isinstance(_KNOWN_EVENT_TYPES_CACHE, frozenset) else None
    try:
        from turboism import _dispatch_table  # type: ignore[attr-defined]

        raw_types = getattr(_dispatch_table, "EVENT_TYPES", None)
        if isinstance(raw_types, (frozenset, set, tuple, list)) and raw_types:
            _KNOWN_EVENT_TYPES_CACHE = frozenset(str(item) for item in raw_types)
            return _KNOWN_EVENT_TYPES_CACHE
    except Exception:  # noqa: BLE001
        pass
    _KNOWN_EVENT_TYPES_CACHE = None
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
        fn if inspect.isfunction(fn) or inspect.ismethod(fn) else getattr(fn, "__call__", fn)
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
) -> Callable[[Callable[..., None]], Callable[..., None]]:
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

        def custom_decorator(fn: Callable[..., None]) -> Callable[..., None]:
            """Attach Turboism custom event subscription metadata to the decorated callback function."""
            _validate_event_subscriber_callable(fn, bound=False)
            fn.__turboism_subscribe_event__ = _PLUGIN_CUSTOM_EVENT_TYPE  # type: ignore[attr-defined]
            fn.__turboism_subscribe_custom__ = topic  # type: ignore[attr-defined]
            fn.__turboism_subscribe_priority__ = resolved_priority  # type: ignore[attr-defined]
            fn.__turboism_subscribe_thread_affinity__ = resolved_thread_affinity  # type: ignore[attr-defined]
            if resolved_boundary is not None:
                fn.__turboism_failure_boundary__ = resolved_boundary  # type: ignore[attr-defined]
            if no_intercept_flag:
                fn.__turboism_no_failure_interception__ = True  # type: ignore[attr-defined]
            return fn

        return custom_decorator

    type_name = _validate_event_type_target(event_type)

    def decorator(fn: Callable[..., None]) -> Callable[..., None]:
        """Attach Turboism event subscription metadata to the decorated callback function."""
        _validate_event_subscriber_callable(fn, bound=False)
        fn.__turboism_subscribe_event__ = type_name  # type: ignore[attr-defined]
        fn.__turboism_subscribe_priority__ = resolved_priority  # type: ignore[attr-defined]
        fn.__turboism_subscribe_thread_affinity__ = resolved_thread_affinity  # type: ignore[attr-defined]
        if resolved_boundary is not None:
            fn.__turboism_failure_boundary__ = resolved_boundary  # type: ignore[attr-defined]
        if no_intercept_flag:
            fn.__turboism_no_failure_interception__ = True  # type: ignore[attr-defined]
        return fn

    return decorator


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


class _OwnerCallbackMailbox:
    """Event-driven FIFO queue for one owner's asynchronous callback frames."""

    __slots__ = ("owner_key", "queue", "scheduled")

    def __init__(self, owner_key: str) -> None:
        self.owner_key = owner_key
        self.queue: deque[dict[str, Any]] = deque()
        self.scheduled = False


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
        self._owner_phase_callbacks: dict[tuple[str, str], set[int]] = {}
        self._callback_owners: dict[int, tuple[str, str | None]] = {}
        self._owner_active_phase: dict[str, str] = {}
        self._slow_routes: set[int] = set()
        self._callback_routes: dict[int, set[int]] = {}
        self._next_cb_id = 1
        self._cb_lock = threading.Lock()
        self._handle_lock = threading.Lock()
        self._handle_proxies: weakref.WeakValueDictionary[int, SdkObject] = (
            weakref.WeakValueDictionary()
        )
        self._future_lock = threading.Lock()
        self._futures: dict[int, SdkFuture[Any]] = {}
        self._early_future_results: dict[int, dict[str, Any]] = {}
        self._shm_ack_lock = threading.Lock()
        self._last_shm_acked_req_id = 0
        self._closed = False
        self._callback_pool_lock = threading.Lock()
        self._async_mailboxes: dict[str, _OwnerCallbackMailbox] = {}
        self._async_callback_pool: ThreadPoolExecutor | None = None
        self._sync_callback_pool: ThreadPoolExecutor | None = None
        self._async_callback_max_workers: int = _DEFAULT_ASYNC_CALLBACK_WORKERS
        self._sync_callback_max_workers: int = _DEFAULT_SYNC_CALLBACK_WORKERS
        self._sync_callback_max_in_flight: int = _DEFAULT_SYNC_CALLBACK_MAX_IN_FLIGHT
        self._sync_callbacks_in_flight: int = 0
        self._async_mailbox_capacity: int = _DEFAULT_ASYNC_MAILBOX_CAPACITY
        self._capabilities: frozenset[str] = frozenset()
        self._warned_missing_capabilities: set[str] = set()

    def _set_capabilities(self, raw_capabilities: Any) -> None:
        """Parse and cache optional host bridge capabilities from ``HELLO_ACK``."""
        if isinstance(raw_capabilities, (list, tuple, set, frozenset)):
            parsed = frozenset(
                item.strip() for item in raw_capabilities if isinstance(item, str) and item.strip()
            )
        else:
            parsed = frozenset()
        self._capabilities = parsed

    def has_capability(self, name: str) -> bool:
        """Return True if the connected host advertised the given bridge capability."""
        caps = getattr(self, "_capabilities", ())
        return isinstance(name, str) and name in caps

    def _transfer_handle_ownership(self, resolved: SdkObject, target: SdkObject) -> None:
        if resolved is target or resolved._handle_id is None:
            return
        hid = int(resolved._handle_id)
        with self._handle_lock:
            if resolved._finalizer is not None:
                resolved._finalizer.detach()
                resolved._finalizer = None
            target._bind_committed_handle(hid, self)
            self._handle_proxies[hid] = target

    def enqueue_release(self, handle_id: int) -> None:
        """Queue a remote SDK object handle ID to be released on the next outbound frame."""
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

    def register_callback(
        self, fn: Any, owner_id: str | None = None, phase: str | None = None
    ) -> int:
        """Register a Python callable as a host-invokable callback and return its numeric ID."""
        resolved_owner = (
            owner_id if owner_id is not None else getattr(_THREAD_STATE, "owner_id", None)
        )
        raw_phase = phase if phase is not None else getattr(_THREAD_STATE, "callback_phase", None)
        resolved_phase = raw_phase if isinstance(raw_phase, str) and raw_phase else None
        with self._cb_lock:
            cid = self._next_cb_id
            self._next_cb_id += 1
            self._callbacks[cid] = fn
            if isinstance(resolved_owner, str) and resolved_owner:
                self._owner_callbacks.setdefault(resolved_owner, set()).add(cid)
                self._callback_owners[cid] = (resolved_owner, resolved_phase)
                if resolved_phase is not None:
                    self._owner_phase_callbacks.setdefault(
                        (resolved_owner, resolved_phase), set()
                    ).add(cid)
        sink = getattr(_THREAD_STATE, "call_cb_sink", None)
        if isinstance(sink, list):
            sink.append(cid)
        return cid

    def _set_owner_phase(self, owner_id: str | None, phase: str | None) -> None:
        if not owner_id:
            return
        with self._cb_lock:
            active_phases = getattr(self, "_owner_active_phase", None)
            if active_phases is None:
                active_phases = {}
                self._owner_active_phase = active_phases
            if isinstance(phase, str) and phase:
                active_phases[owner_id] = phase
            else:
                active_phases.pop(owner_id, None)

    def _clear_owner_phase(self, owner_id: str | None) -> None:
        if not owner_id:
            return
        with self._cb_lock:
            active_phases = getattr(self, "_owner_active_phase", None)
            if isinstance(active_phases, dict):
                active_phases.pop(owner_id, None)

    def _clear_callback_slow_routes_unlocked(self, cid: int) -> None:
        cb_routes = getattr(self, "_callback_routes", None)
        if not isinstance(cb_routes, dict):
            return
        routes = cb_routes.pop(cid, None)
        if not routes:
            return
        slow_routes = getattr(self, "_slow_routes", None)
        if not isinstance(slow_routes, set):
            return
        for route_id in routes:
            if not any(route_id in other_routes for other_routes in cb_routes.values()):
                slow_routes.discard(route_id)

    def _prune_idle_owner_mailbox(self, owner_id: str | None) -> None:
        if not owner_id:
            return
        pool_lock = getattr(self, "_callback_pool_lock", None)
        mailboxes = getattr(self, "_async_mailboxes", None)
        if pool_lock is None or not isinstance(mailboxes, dict):
            return
        with pool_lock:
            mailbox = mailboxes.get(owner_id)
            if mailbox is not None and not mailbox.scheduled and not mailbox.queue:
                mailboxes.pop(owner_id, None)

    def _release_callback_unlocked(
        self,
        cid: int,
        *,
        expected_owner: str | None = None,
        enforce_owner: bool = False,
    ) -> bool:
        if enforce_owner:
            owner_meta = self._callback_owners.get(cid)
            actual_owner = owner_meta[0] if owner_meta is not None else None
            if actual_owner != expected_owner:
                return False
        removed = self._callbacks.pop(cid, None) is not None
        self._clear_callback_slow_routes_unlocked(cid)
        owner_meta = self._callback_owners.pop(cid, None)
        if owner_meta is not None:
            owner_id, phase = owner_meta
            owner_set = self._owner_callbacks.get(owner_id)
            if owner_set is not None:
                owner_set.discard(cid)
                if not owner_set:
                    self._owner_callbacks.pop(owner_id, None)
            if phase is not None:
                phase_key = (owner_id, phase)
                phase_set = self._owner_phase_callbacks.get(phase_key)
                if phase_set is not None:
                    phase_set.discard(cid)
                    if not phase_set:
                        self._owner_phase_callbacks.pop(phase_key, None)
        return removed

    def _release_callback(
        self,
        callback_id: int,
        *,
        expected_owner: str | None = None,
        enforce_owner: bool = False,
    ) -> bool:
        cid = int(callback_id)
        empty_owner: str | None = None
        with self._cb_lock:
            owner_meta = self._callback_owners.get(cid)
            removed = self._release_callback_unlocked(
                cid, expected_owner=expected_owner, enforce_owner=enforce_owner
            )
            if removed and owner_meta is not None and owner_meta[0] not in self._owner_callbacks:
                empty_owner = owner_meta[0]
        if empty_owner is not None:
            self._prune_idle_owner_mailbox(empty_owner)
        return removed

    def release_callback(self, callback_id: int) -> bool:
        """Idempotently unregister a single callback ID and prune its owner/phase index entries."""
        return self._release_callback(callback_id)

    def _release_callbacks(
        self,
        callback_ids: Iterable[int],
        *,
        expected_owner: str | None = None,
        enforce_owner: bool = False,
    ) -> int:
        removed = 0
        candidate_owners: set[str] = set()
        empty_owners: list[str] = []
        with self._cb_lock:
            for raw_id in callback_ids:
                if isinstance(raw_id, int) and not isinstance(raw_id, bool):
                    owner_meta = self._callback_owners.get(raw_id)
                    if self._release_callback_unlocked(
                        raw_id, expected_owner=expected_owner, enforce_owner=enforce_owner
                    ):
                        removed += 1
                        if owner_meta is not None:
                            candidate_owners.add(owner_meta[0])
            for owner_id in candidate_owners:
                if owner_id not in self._owner_callbacks:
                    empty_owners.append(owner_id)
        for owner_id in empty_owners:
            self._prune_idle_owner_mailbox(owner_id)
        return removed

    def release_callbacks(self, callback_ids: Iterable[int]) -> int:
        """Idempotently unregister multiple callback IDs and return the number removed."""
        return self._release_callbacks(callback_ids)

    def release_owner_phase_callbacks(self, owner_id: str | None, phase: str | None) -> int:
        """Unregister all callbacks owned by ``(owner_id, phase)`` and return the number removed."""
        if not owner_id or not phase:
            return 0
        owner_empty = False
        with self._cb_lock:
            cids = self._owner_phase_callbacks.pop((owner_id, phase), None)
            if not cids:
                return 0
            owner_set = self._owner_callbacks.get(owner_id)
            for cid in cids:
                self._callbacks.pop(cid, None)
                self._callback_owners.pop(cid, None)
                self._clear_callback_slow_routes_unlocked(cid)
                if owner_set is not None:
                    owner_set.discard(cid)
            if owner_set is not None and not owner_set:
                self._owner_callbacks.pop(owner_id, None)
                owner_empty = True
            count = len(cids)
        if owner_empty:
            self._prune_idle_owner_mailbox(owner_id)
        return count

    def release_owner_callbacks(self, owner_id: str | None) -> int:
        """Unregister all callbacks owned by ``owner_id`` and return the number removed."""
        if not owner_id:
            return 0
        with self._cb_lock:
            cids = self._owner_callbacks.pop(owner_id, None)
            phase_keys = [key for key in self._owner_phase_callbacks if key[0] == owner_id]
            for key in phase_keys:
                self._owner_phase_callbacks.pop(key, None)
            if not cids:
                count = 0
            else:
                for cid in cids:
                    self._callbacks.pop(cid, None)
                    self._callback_owners.pop(cid, None)
                    self._clear_callback_slow_routes_unlocked(cid)
                count = len(cids)
        self._prune_idle_owner_mailbox(owner_id)
        return count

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
        """Serialize and write a length-prefixed MessagePack frame in a single write call."""
        releases = self._drain_releases()
        if releases:
            frame["rel"] = releases
        buf = getattr(_THREAD_STATE, "send_buf", None)
        if buf is not None:
            _THREAD_STATE.send_buf = None
            buf[:] = b"\x00\x00\x00\x00"
        else:
            buf = bytearray(4)
        try:
            _pack(buf, frame, 0)
            payload_len = len(buf) - 4
            if payload_len > MAX_FRAME_BYTES:
                raise ValueError(
                    f"MessagePack frame exceeds {MAX_FRAME_BYTES} bytes: {payload_len}"
                )
            _PACK_INTO_U32(buf, 0, payload_len)
            with self._write_lock:
                with memoryview(buf) as mv:
                    self._writer.write(mv)
                self._writer.flush()
        finally:
            if len(buf) <= _MAX_REUSABLE_SEND_BUF_BYTES:
                buf.clear()
                _THREAD_STATE.send_buf = buf

    def read_frame(self) -> dict[str, Any] | None:
        """Read and decode the next length-prefixed MessagePack frame, or ``None`` on EOF."""
        header = self._read_exact(4)
        if not header:
            return None
        (length,) = _UNPACK_U32(header)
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
        first = self._reader.read(n)
        if not first:
            return b""
        if len(first) == n:
            return first
        chunks = bytearray(first)
        while len(chunks) < n:
            chunk = self._reader.read(n - len(chunks))
            if not chunk:
                raise EOFError("Unexpected EOF reading frame")
            chunks.extend(chunk)
        return bytes(chunks)

    def request(self, op: str, body: dict[str, Any]) -> Any:
        """Send a synchronous bridge request frame and block until the matching host reply arrives."""
        waiter = getattr(_THREAD_STATE, "rpc_waiter", None)
        if waiter is not None:
            _THREAD_STATE.rpc_waiter = None
            evt, box = waiter
            evt.clear()
            box.clear()
        else:
            evt = threading.Event()
            box = []
        exec_id = getattr(_THREAD_STATE, "exec_id", None)
        reusable = False
        try:
            with self._pending_lock:
                if self._closed:
                    reusable = True
                    raise SdkException("Bridge connection is closed", code="BRIDGE_CLOSED")
                req_id = self._next_req_id
                self._next_req_id += 1
                self._pending[req_id] = (evt, box, exec_id)
            frame = body.copy()
            frame["t"] = op
            frame["id"] = req_id
            owner_id = getattr(_THREAD_STATE, "owner_id", None)
            request_owner = owner_id if isinstance(owner_id, str) and owner_id else None
            if request_owner is not None:
                frame["owner"] = request_owner
            ctx_obj = getattr(_THREAD_STATE, "context", None)
            if _is_handle_proxy(ctx_obj):
                frame["ctx"] = ctx_obj._handle_id
            if op in ("INV", "OVL", "TXB", "FUT_CANCEL"):
                sync_cb_stack = getattr(_THREAD_STATE, "sync_callback_stack", None)
                if isinstance(sync_cb_stack, list) and sync_cb_stack:
                    frame["cbReq"] = sync_cb_stack[-1]
            shm_ack = self._last_shm_acked_req_id
            if shm_ack > 0:
                frame["shmAck"] = shm_ack
            try:
                self.send_frame(frame)
                evt.wait()
                reusable = True
            except BaseException:
                with self._pending_lock:
                    removed = self._pending.pop(req_id, None)
                if removed is not None:
                    reusable = True
                raise
            if not box:
                raise SdkException(
                    "Bridge connection closed while awaiting response", code="BRIDGE_EOF"
                )
            resp = box[0]
        finally:
            if reusable:
                box.clear()
                _THREAD_STATE.rpc_waiter = (evt, box)
        raw_rel_cbs = resp.get("relCbs")
        if isinstance(raw_rel_cbs, list) and raw_rel_cbs:
            self._release_callbacks(raw_rel_cbs, expected_owner=request_owner, enforce_owner=True)
        if resp.get("ok"):
            decoded = self.from_wire(resp.get("v"))
            if req_id > self._last_shm_acked_req_id:
                with self._shm_ack_lock:
                    if req_id > self._last_shm_acked_req_id:
                        self._last_shm_acked_req_id = req_id
            return decoded
        err = resp.get("err") or {}
        code = str(err.get("code", "SDK_ERROR"))
        msg = str(err.get("msg", "SDK call failed"))
        jtype = str(err.get("type", "java.lang.RuntimeException"))
        raw_fields = err.get("fields")
        decoded_fields = (
            {str(k): self.from_wire(v) for k, v in raw_fields.items()}
            if isinstance(raw_fields, dict)
            else None
        )
        raise _build_sdk_exception(code=code, msg=msg, jtype=jtype, fields=decoded_fields)

    def cancel_pending_for_execution(self, exec_id: str) -> None:
        """Abort all in-flight bridge requests belonging to the cancelled execution ID."""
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

    def _encode_call_args(self, args: tuple[Any, ...]) -> tuple[list[Any], list[int]]:
        if not args:
            return [], []
        allocated: list[int] = []
        prev_sink = getattr(_THREAD_STATE, "call_cb_sink", None)
        _THREAD_STATE.call_cb_sink = allocated
        try:
            wire_args = [self.to_wire(a) for a in args]
        except BaseException:
            if allocated:
                self.release_callbacks(allocated)
            raise
        finally:
            _THREAD_STATE.call_cb_sink = prev_sink
        return wire_args, allocated

    def invoke_method(
        self,
        method_id: int,
        handle_id: int | dict[str, Any] | None,
        args: tuple[Any, ...],
    ) -> Any:
        """Invoke a compiled SDK method by numeric dispatch ID on the host."""
        wire_args, allocated_cbs = self._encode_call_args(args)
        try:
            return self.request(
                "INV",
                {
                    "m": method_id,
                    "h": handle_id,
                    "a": wire_args,
                },
            )
        except BaseException:
            if allocated_cbs:
                self.release_callbacks(allocated_cbs)
            raise

    def invoke_overload(
        self,
        owner: str,
        member: str,
        handle_id: int | dict[str, Any] | None,
        args: tuple[Any, ...],
    ) -> Any:
        """Invoke an overloaded SDK method by owner class and Java method name on the host."""
        wire_args, allocated_cbs = self._encode_call_args(args)
        try:
            return self.request(
                "OVL",
                {
                    "o": owner,
                    "n": member,
                    "h": handle_id,
                    "a": wire_args,
                },
            )
        except BaseException:
            if allocated_cbs:
                self.release_callbacks(allocated_cbs)
            raise

    def commit_transaction_batch(self, label: str, ops: list[dict[str, Any]]) -> Any:
        """Commit a recorded authoring transaction batch on the host and return the batch result."""
        return self.request("TXB", {"label": label, "ops": ops})

    def cancel_future(self, handle_id: int) -> bool:
        """Request cancellation of a pending host-side ``SdkFuture`` handle."""
        return bool(self.request("FUT_CANCEL", {"h": int(handle_id)}))

    def stream_read(self, handle_id: int, max_bytes: int) -> Any:
        """Read up to ``max_bytes`` from a host-side ``$stream`` handle."""
        return self.request("STREAM_READ", {"h": int(handle_id), "n": int(max_bytes)})

    def stream_close(self, handle_id: int) -> bool:
        """Idempotently close and release a host-side ``$stream`` handle."""
        return bool(self.request("STREAM_CLOSE", {"h": int(handle_id)}))

    def _register_or_resolve_future(self, raw: dict[str, Any]) -> SdkFuture[Any]:
        fid = int(raw["$fut"])
        fut: SdkFuture[Any] = SdkFuture(fid, self)
        if raw.get("done"):
            if raw.get("ok"):
                fut._complete_ok(raw.get("v"))
            else:
                fut._complete_err(raw.get("err") or {})
            return fut
        early: dict[str, Any] | None = None
        with self._future_lock:
            early = self._early_future_results.pop(fid, None)
            if early is None:
                self._futures[fid] = fut
        if early is not None:
            if early.get("ok"):
                fut._complete_ok(early.get("v"))
            else:
                fut._complete_err(early.get("err") or {})
        return fut

    def _handle_future_done_frame(self, frame: dict[str, Any]) -> None:
        fid = int(frame["h"])
        with self._future_lock:
            fut = self._futures.pop(fid, None)
            if fut is None:
                self._early_future_results[fid] = frame
                return
        if frame.get("ok"):
            fut._complete_ok(frame.get("v"))
        else:
            fut._complete_err(frame.get("err") or {})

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
                return SdkInputStream(sid, self, default_chunk_size=chunk_size)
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
                        SdkObject.__init__(obj, hid, self)
                    else:
                        obj = SdkObject(hid, self)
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
                return _HostPathStr(raw["v"], self, raw["$p"])
            return {self.from_wire(k): self.from_wire(v) for k, v in raw.items()}
        return raw

    def dispatch_loop(
        self,
        run_handler: Callable[[dict[str, Any]], None],
        plugin_handler: Callable[[dict[str, Any]], None] | None = None,
        cancel_handler: Callable[[str], None] | None = None,
        hello_ack_handler: Callable[[dict[str, Any]], None] | None = None,
    ) -> None:
        """Continuously read host frames and dispatch replies, callbacks, runs, and lifecycle events."""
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
                elif ftype == "HELLO_ACK":
                    self._set_capabilities(frame.get("capabilities"))
                    if hello_ack_handler is not None:
                        hello_ack_handler(frame)
                elif ftype == "RUN":
                    threading.Thread(target=run_handler, args=(frame,), daemon=True).start()
                elif ftype == "CANCEL":
                    exec_id = str(frame.get("execId") or "")
                    if exec_id:
                        self.cancel_pending_for_execution(exec_id)
                        if cancel_handler is not None:
                            cancel_handler(exec_id)
                elif (
                    ftype
                    in (
                        "PL_LOAD",
                        "PL_RUN_INIT",
                        "PL_INIT",
                        "PL_ENABLE",
                        "PL_DISABLE",
                        "PL_SHUTDOWN",
                    )
                    and plugin_handler is not None
                ):
                    threading.Thread(target=plugin_handler, args=(frame,), daemon=True).start()
                elif ftype == "CB":
                    self._dispatch_callback_frame(frame)
                elif ftype == "CB_RELEASE":
                    self._handle_callback_release_frame(frame)
                elif ftype == "FUT_DONE":
                    self._handle_future_done_frame(frame)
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
            with self._future_lock:
                pending_futs = list(self._futures.values())
                self._futures.clear()
                self._early_future_results.clear()
            close_err = {
                "code": "BRIDGE_CLOSED",
                "msg": "Bridge connection closed while awaiting async future.",
                "type": "java.io.IOException",
            }
            for fut in pending_futs:
                fut._complete_err(close_err)
            self._shutdown_callback_executors()

    def _get_callback_pool_lock(self) -> threading.Lock:
        lock = getattr(self, "_callback_pool_lock", None)
        if lock is None:
            lock = threading.Lock()
            self._callback_pool_lock = lock
        return lock

    def _ensure_async_callback_pool_unlocked(self) -> ThreadPoolExecutor:
        pool = getattr(self, "_async_callback_pool", None)
        if pool is None:
            raw_workers = getattr(
                self, "_async_callback_max_workers", _DEFAULT_ASYNC_CALLBACK_WORKERS
            )
            max_workers = max(1, int(raw_workers))
            pool = ThreadPoolExecutor(
                max_workers=max_workers,
                thread_name_prefix="turboism-cb-async",
            )
            self._async_callback_pool = pool
        return pool

    def _ensure_sync_callback_pool_unlocked(self) -> ThreadPoolExecutor:
        pool = getattr(self, "_sync_callback_pool", None)
        if pool is None:
            raw_workers = getattr(
                self, "_sync_callback_max_workers", _DEFAULT_SYNC_CALLBACK_WORKERS
            )
            max_workers = max(1, int(raw_workers))
            pool = ThreadPoolExecutor(
                max_workers=max_workers,
                thread_name_prefix="turboism-cb-sync",
            )
            self._sync_callback_pool = pool
        return pool

    def _resolve_callback_owner_key(self, frame: dict[str, Any]) -> str:
        raw_owner = frame.get("owner")
        if isinstance(raw_owner, str) and raw_owner:
            return raw_owner
        raw_cb = frame.get("cb")
        cb_id = raw_cb if isinstance(raw_cb, int) and not isinstance(raw_cb, bool) else None
        if cb_id is not None:
            with self._cb_lock:
                callback_owners = getattr(self, "_callback_owners", None)
                owner_meta = (
                    callback_owners.get(cb_id) if isinstance(callback_owners, dict) else None
                )
            if owner_meta is not None and isinstance(owner_meta[0], str) and owner_meta[0]:
                return owner_meta[0]
            return f"__cb__:{cb_id}"
        return "__cb__:unknown"

    def _dispatch_callback_frame(self, frame: dict[str, Any]) -> None:
        if bool(frame.get("async", True)):
            self._dispatch_async_callback_frame(frame)
        else:
            self._dispatch_sync_callback_frame(frame)

    def _schedule_mailbox_unlocked(self, owner_key: str, mailbox: _OwnerCallbackMailbox) -> None:
        mailbox.scheduled = True
        try:
            pool = self._ensure_async_callback_pool_unlocked()
            pool.submit(self._drain_owner_mailbox, owner_key, mailbox)
        except RuntimeError:
            mailbox.scheduled = False
            mailbox.queue.clear()
            mailboxes = getattr(self, "_async_mailboxes", None)
            if isinstance(mailboxes, dict) and mailboxes.get(owner_key) is mailbox:
                mailboxes.pop(owner_key, None)

    def _resolve_callback_dispatch(
        self, frame: dict[str, Any]
    ) -> tuple[Any, str | None, str | None]:
        raw_cb = frame.get("cb")
        if not isinstance(raw_cb, int) or isinstance(raw_cb, bool):
            return None, None, None
        cb_id = int(raw_cb)
        owner_id = frame.get("owner")
        with self._cb_lock:
            target = self._callbacks.get(cb_id)
            callback_owners = getattr(self, "_callback_owners", None)
            owner_meta = callback_owners.get(cb_id) if isinstance(callback_owners, dict) else None
            resolved_owner = (
                str(owner_id)
                if isinstance(owner_id, str) and owner_id
                else (owner_meta[0] if owner_meta is not None else None)
            )
            active_phases = getattr(self, "_owner_active_phase", None)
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

    def _dispatch_async_callback_frame(self, frame: dict[str, Any]) -> None:
        owner_key = self._resolve_callback_owner_key(frame)
        resolved = self._resolve_callback_dispatch(frame)
        pool_lock = self._get_callback_pool_lock()
        dropped = False
        capacity = max(
            1,
            int(getattr(self, "_async_mailbox_capacity", _DEFAULT_ASYNC_MAILBOX_CAPACITY)),
        )
        with pool_lock:
            if getattr(self, "_closed", False):
                return
            mailboxes = getattr(self, "_async_mailboxes", None)
            if not isinstance(mailboxes, dict):
                mailboxes = {}
                self._async_mailboxes = mailboxes
            mailbox = mailboxes.get(owner_key)
            if mailbox is None:
                mailbox = _OwnerCallbackMailbox(owner_key)
                mailboxes[owner_key] = mailbox
            if len(mailbox.queue) >= capacity:
                dropped = True
            else:
                mailbox.queue.append((frame, resolved))
                if not mailbox.scheduled:
                    self._schedule_mailbox_unlocked(owner_key, mailbox)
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
                print(drop_msg, file=sys.__stderr__)
                sys.__stderr__.flush()
            if event_type is not None:
                self._send_callback_diagnostic(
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

    def _drain_owner_mailbox(self, owner_key: str, mailbox: _OwnerCallbackMailbox) -> None:
        pool_lock = self._get_callback_pool_lock()
        try:
            while True:
                with pool_lock:
                    mailboxes = getattr(self, "_async_mailboxes", None)
                    if getattr(self, "_closed", False):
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
                self._handle_callback_frame(frame, resolved=resolved)
        except BaseException:  # noqa: BLE001
            with pool_lock:
                mailboxes = getattr(self, "_async_mailboxes", None)
                mailbox.scheduled = False
                if not mailbox.queue or getattr(self, "_closed", False):
                    mailbox.queue.clear()
                    if isinstance(mailboxes, dict) and mailboxes.get(owner_key) is mailbox:
                        mailboxes.pop(owner_key, None)
                else:
                    self._schedule_mailbox_unlocked(owner_key, mailbox)

    def _send_sync_callback_error(self, req_id: Any, msg: str) -> None:
        if req_id is None:
            return
        with contextlib.suppress(Exception):
            self.send_frame(
                {
                    "t": "CBR",
                    "id": req_id,
                    "ok": False,
                    "msg": msg,
                }
            )

    def _dispatch_sync_callback_frame(self, frame: dict[str, Any]) -> None:
        req_id = frame.get("id")
        resolved = self._resolve_callback_dispatch(frame)
        pool_lock = self._get_callback_pool_lock()
        max_in_flight = max(
            1,
            int(
                getattr(self, "_sync_callback_max_in_flight", _DEFAULT_SYNC_CALLBACK_MAX_IN_FLIGHT)
            ),
        )
        reject_msg: str | None = None
        with pool_lock:
            if getattr(self, "_closed", False):
                reject_msg = "Bridge connection closed while dispatching sync callback"
            else:
                in_flight = int(getattr(self, "_sync_callbacks_in_flight", 0))
                if in_flight >= max_in_flight:
                    reject_msg = f"Sync callback pool capacity exceeded ({max_in_flight} in-flight)"
                else:
                    self._sync_callbacks_in_flight = in_flight + 1
                    try:
                        pool = self._ensure_sync_callback_pool_unlocked()
                        pool.submit(self._run_sync_callback_frame, frame, resolved)
                    except RuntimeError:
                        self._sync_callbacks_in_flight = max(
                            0, int(getattr(self, "_sync_callbacks_in_flight", 1)) - 1
                        )
                        reject_msg = "Sync callback pool is shut down"
        if reject_msg is not None:
            self._send_sync_callback_error(req_id, reject_msg)

    def _run_sync_callback_frame(
        self,
        frame: dict[str, Any],
        resolved: tuple[Any, str | None, str | None] | None = None,
    ) -> None:
        pool_lock = self._get_callback_pool_lock()
        try:
            self._handle_callback_frame(frame, resolved=resolved)
        finally:
            with pool_lock:
                self._sync_callbacks_in_flight = max(
                    0, int(getattr(self, "_sync_callbacks_in_flight", 1)) - 1
                )

    def _shutdown_callback_executors(self) -> None:
        with self._cb_lock:
            slow_routes = getattr(self, "_slow_routes", None)
            if isinstance(slow_routes, set):
                slow_routes.clear()
            cb_routes = getattr(self, "_callback_routes", None)
            if isinstance(cb_routes, dict):
                cb_routes.clear()
        pool_lock = self._get_callback_pool_lock()
        with pool_lock:
            mailboxes = getattr(self, "_async_mailboxes", None)
            if isinstance(mailboxes, dict):
                for mailbox in mailboxes.values():
                    mailbox.queue.clear()
                    mailbox.scheduled = False
                mailboxes.clear()
            async_pool = getattr(self, "_async_callback_pool", None)
            self._async_callback_pool = None
            sync_pool = getattr(self, "_sync_callback_pool", None)
            self._sync_callback_pool = None
            self._sync_callbacks_in_flight = 0
        if async_pool is not None:
            with contextlib.suppress(Exception):
                async_pool.shutdown(wait=False, cancel_futures=True)
        if sync_pool is not None:
            with contextlib.suppress(Exception):
                sync_pool.shutdown(wait=False, cancel_futures=True)

    def _handle_callback_release_frame(self, frame: dict[str, Any]) -> None:
        raw_owner = frame.get("owner")
        frame_owner = raw_owner if isinstance(raw_owner, str) and raw_owner else None
        raw_cbs = frame.get("cbs")
        if isinstance(raw_cbs, list):
            self._release_callbacks(raw_cbs, expected_owner=frame_owner, enforce_owner=True)
        raw_cb = frame.get("cb")
        if isinstance(raw_cb, int) and not isinstance(raw_cb, bool):
            self._release_callback(raw_cb, expected_owner=frame_owner, enforce_owner=True)
        raw_phase = frame.get("phase")
        if isinstance(raw_phase, str) and raw_phase and frame_owner is not None:
            self.release_owner_phase_callbacks(frame_owner, raw_phase)

    def _handle_callback_frame(
        self,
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
            if isinstance(raw_route_id, int)
            and not isinstance(raw_route_id, bool)
            and raw_route_id > 0
            else 0
        )
        raw_slow_ns = frame.get("slowNs")
        slow_threshold_ns = (
            int(raw_slow_ns)
            if isinstance(raw_slow_ns, int)
            and not isinstance(raw_slow_ns, bool)
            and raw_slow_ns > 0
            else 0
        )
        if resolved is not None:
            target, resolved_owner, resolved_phase = resolved
        else:
            target, resolved_owner, resolved_phase = self._resolve_callback_dispatch(frame)
        if target is None:
            if not one_way and req_id is not None:
                self.send_frame(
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
                self.send_frame(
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
        _THREAD_STATE.connection = self
        _THREAD_STATE.exec_id = None
        _THREAD_STATE.owner_id = resolved_owner
        _THREAD_STATE.callback_phase = resolved_phase
        if ctx_handle is not None:
            _THREAD_STATE.context = self.from_wire(
                {"$h": int(ctx_handle), "$t": "dev.turboism.sdk.plugin.PluginContext"}
            )
        sync_cb_stack = getattr(_THREAD_STATE, "sync_callback_stack", None)
        if not isinstance(sync_cb_stack, list):
            sync_cb_stack = []
            _THREAD_STATE.sync_callback_stack = sync_cb_stack
        pushed_sync_cb = not one_way and isinstance(req_id, int) and not isinstance(req_id, bool)
        if pushed_sync_cb:
            sync_cb_stack.append(int(req_id))
        started_ns = time.perf_counter_ns() if one_way else 0
        try:
            args = [self.from_wire(a) for a in (frame.get("a") or [])]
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
                self.send_frame({"t": "CBR", "id": req_id, "ok": True, "v": self.to_wire(res)})
            elif one_way and event_type is not None and slow_threshold_ns > 0:
                elapsed_ns = time.perf_counter_ns() - started_ns
                if elapsed_ns >= slow_threshold_ns:
                    if route_id > 0:
                        with self._cb_lock:
                            if cb_id in self._callbacks:
                                slow_routes = getattr(self, "_slow_routes", None)
                                if slow_routes is None:
                                    slow_routes = set()
                                    self._slow_routes = slow_routes
                                slow_routes.add(route_id)
                                cb_routes = getattr(self, "_callback_routes", None)
                                if cb_routes is None:
                                    cb_routes = {}
                                    self._callback_routes = cb_routes
                                cb_routes.setdefault(cb_id, set()).add(route_id)
                    self._send_callback_diagnostic(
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
                    with self._cb_lock:
                        slow_routes = getattr(self, "_slow_routes", None)
                        had_slow_streak = slow_routes is not None and route_id in slow_routes
                        if had_slow_streak:
                            slow_routes.discard(route_id)
                            cb_routes = getattr(self, "_callback_routes", None)
                            if isinstance(cb_routes, dict):
                                routes_for_cb = cb_routes.get(cb_id)
                                if routes_for_cb is not None:
                                    routes_for_cb.discard(route_id)
                                    if not routes_for_cb:
                                        cb_routes.pop(cb_id, None)
                    if had_slow_streak:
                        self._send_callback_diagnostic(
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
                self._send_sync_callback_error(req_id, f"{type(exc).__name__}: {exc}")
            else:
                elapsed_ns = time.perf_counter_ns() - started_ns
                traceback.print_exc(file=sys.__stderr__)
                sys.__stderr__.flush()
                if event_type is not None:
                    self._send_callback_diagnostic(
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
        self,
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
            self.send_frame(diag_frame)
        except Exception:  # noqa: BLE001
            # Diagnostic telemetry must never crash the callback worker thread.
            pass


# ---------------------------------------------------------------------------
# Companion Worker Process Entrypoint
# ---------------------------------------------------------------------------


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


if __name__ == "__main__":
    # Import via canonical module name so sys.modules["turboism._runtime"] is the sole singleton instance
    import turboism._runtime as _canonical_runtime

    raise SystemExit(_canonical_runtime.main())
