"""Cross-platform OS confinement (Linux Landlock) and PEP 578 audit-hook sandbox hardening."""

from __future__ import annotations

import ctypes
import errno
import os
import sys
from collections.abc import Callable
from pathlib import Path
from typing import Any

try:
    import fcntl as _fcntl
except ImportError:  # pragma: no cover - Windows
    _fcntl = None  # type: ignore[assignment]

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
    """Linux Landlock ``landlock_ruleset_attr`` kernel syscall struct."""

    _fields_ = [
        ("handled_access_fs", ctypes.c_uint64),
        ("handled_access_net", ctypes.c_uint64),
    ]


class _LandlockPathBeneathAttr(ctypes.Structure):
    """Linux Landlock ``landlock_path_beneath_attr`` kernel syscall struct."""

    _pack_ = 1
    _fields_ = [
        ("allowed_access", ctypes.c_uint64),
        ("parent_fd", ctypes.c_int32),
    ]


class _LandlockNetPortAttr(ctypes.Structure):
    """Linux Landlock ``landlock_net_port_attr`` kernel syscall struct."""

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
            if sys.__stderr__ is not None:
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


def _configure_os_sandbox_backend(
    os_backend: str,
    canonical_write_roots: tuple[Path, ...],
    canonical_read_only_roots: tuple[Path, ...],
    worker_perms: frozenset[str],
    allowed_tcp_connect_ports: tuple[int, ...],
    *,
    fail_closed: bool,
) -> tuple[bool, str]:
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
                if sys.__stderr__ is not None:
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

    return (os_confined, active_backend)


def _build_sealed_path_resolvers() -> tuple[Any, Any, Any, Any]:
    is_raw_int_fd = _is_raw_int_fd
    path_cls = Path
    realpath_fn = os.path.realpath
    readlink_fn = os.readlink
    fspath_fn = os.fspath
    fsdecode_fn = os.fsdecode
    isabs_fn = os.path.isabs
    join_fn = os.path.join
    platform_str = sys.platform
    fcntl_fn = _fcntl.fcntl if _fcntl is not None else None
    f_getpath_cmd = getattr(_fcntl, "F_GETPATH", _DARWIN_F_GETPATH) if _fcntl is not None else None
    darwin_maxpathlen = _DARWIN_MAXPATHLEN
    deleted_fd_suffix = _LINUX_DELETED_FD_SUFFIX
    pathlike_cls = os.PathLike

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

    return (
        _sealed_resolve_fd_path,
        _sealed_resolve_audit_path,
        _sealed_resolve_path_with_dir_fd,
        _is_non_absolute_open_path,
    )


def _build_guarded_os_open(
    canonical_write_roots: tuple[Path, ...],
    canonical_workers_root: Path | None,
    canonical_read_only_roots: tuple[Path, ...],
    *,
    allow_file_write: bool,
    resolve_path_with_dir_fd: Any,
) -> Any:
    write_open_flags = int(_WRITE_OPEN_FLAGS)
    perm_file_write = _PERM_FILE_WRITE
    is_within_roots = _is_within_roots
    abspath_fn = os.path.abspath
    fspath_fn = os.fspath
    isabs_fn = os.path.isabs
    raw_os_open = os.open
    pathlike_cls = os.PathLike
    permission_error_cls = PermissionError

    def _guarded_os_open(
        path: Any, flags: int, mode: int = 0o777, *, dir_fd: int | None = None
    ) -> int:
        if dir_fd is not None:
            resolved = resolve_path_with_dir_fd(path, dir_fd)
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

    return _guarded_os_open


def _build_audit_open_checker(
    canonical_write_roots: tuple[Path, ...],
    canonical_workers_root: Path | None,
    canonical_read_only_roots: tuple[Path, ...],
    *,
    allow_file_write: bool,
    resolve_fd_path: Any,
    resolve_audit_path: Any,
    is_non_absolute_open_path: Any,
) -> Any:
    write_open_flags = int(_WRITE_OPEN_FLAGS)
    perm_file_write = _PERM_FILE_WRITE
    is_raw_int_fd = _is_raw_int_fd
    is_within_roots = _is_within_roots
    permission_error_cls = PermissionError

    def _check_open_event(args: tuple[Any, ...]) -> None:
        raw_path, mode = args[0], args[1]
        flags = args[2] if len(args) >= 3 and isinstance(args[2], int) else 0
        is_write = (isinstance(mode, str) and any(c in mode for c in ("w", "a", "x", "+"))) or bool(
            flags & write_open_flags
        )
        if mode is None and not is_raw_int_fd(raw_path) and is_non_absolute_open_path(raw_path):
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
            resolve_fd_path(raw_path) if is_raw_int_fd(raw_path) else resolve_audit_path(raw_path)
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

    return _check_open_event


def _build_audit_fs_mutation_checker(
    canonical_write_roots: tuple[Path, ...],
    canonical_workers_root: Path | None,
    canonical_read_only_roots: tuple[Path, ...],
    *,
    allow_file_write: bool,
    resolve_audit_path: Any,
    resolve_path_with_dir_fd: Any,
) -> Any:
    fs_mutation_spec = dict(_FS_MUTATION_EVENT_SPEC)
    fs_mutation_path_dir_fd_pairs = dict(_FS_MUTATION_PATH_DIR_FD_PAIRS)
    fs_mutation_target_indices = dict(_FS_MUTATION_TARGET_INDICES)
    perm_file_write = _PERM_FILE_WRITE
    is_raw_int_fd = _is_raw_int_fd
    is_within_roots = _is_within_roots
    path_cls = Path
    realpath_fn = os.path.realpath
    fsdecode_fn = os.fsdecode
    isabs_fn = os.path.isabs
    join_fn = os.path.join
    symlink_src_types = (str, bytes, os.PathLike)
    permission_error_cls = PermissionError

    def _check_fs_mutation_event(event: str, args: tuple[Any, ...]) -> None:
        path_indices, dir_fd_indices = fs_mutation_spec[event]
        pairs = fs_mutation_path_dir_fd_pairs.get(event, tuple((idx, None) for idx in path_indices))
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
            target = resolve_path_with_dir_fd(arg, dir_fd_arg)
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
            target = resolve_audit_path(arg)
            if target is None or not is_within_roots(target, roots):
                raise permission_error_cls(
                    f"Turboism sandbox blocked filesystem mutation ({event}: {target or arg!r}): "
                    f"missing declared permission '{perm_file_write}'"
                )
        if event == "os.symlink" and len(args) >= 2:
            raw_src, raw_dst = args[0], args[1]
            dst_path = resolve_audit_path(raw_dst)
            if dst_path is not None and isinstance(raw_src, symlink_src_types):
                try:
                    src_str = fsdecode_fn(raw_src)
                    if isabs_fn(src_str):
                        link_target = path_cls(realpath_fn(src_str))
                    else:
                        link_target = path_cls(realpath_fn(join_fn(str(dst_path.parent), src_str)))
                except (TypeError, ValueError, OSError):
                    link_target = None
                if link_target is None or not is_within_roots(link_target, roots):
                    raise permission_error_cls(
                        f"Turboism sandbox blocked symlink targeting path outside workspace ({link_target}): "
                        f"missing declared permission '{perm_file_write}'"
                    )

    return _check_fs_mutation_event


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

    os_confined, active_backend = _configure_os_sandbox_backend(
        os_backend,
        canonical_write_roots,
        canonical_read_only_roots,
        worker_perms,
        allowed_tcp_connect_ports,
        fail_closed=fail_closed,
    )

    sealed_worker_perms = frozenset(str(p) for p in worker_perms)
    allow_file_write = _PERM_FILE_WRITE in sealed_worker_perms
    allow_network_fetch = _PERM_NETWORK_FETCH in sealed_worker_perms
    allow_process_run = _PERM_PROCESS_RUN in sealed_worker_perms
    native_load_events = _NATIVE_LOAD_AUDIT_EVENTS
    subprocess_events = _SUBPROCESS_AUDIT_EVENTS
    network_events = _NETWORK_AUDIT_EVENTS
    fs_mutation_events = frozenset(_FS_MUTATION_EVENT_SPEC.keys())
    perm_network_fetch = _PERM_NETWORK_FETCH
    perm_process_run = _PERM_PROCESS_RUN
    permission_error_cls = PermissionError

    (
        resolve_fd_path,
        resolve_audit_path,
        resolve_path_with_dir_fd,
        is_non_absolute_open_path,
    ) = _build_sealed_path_resolvers()

    _guarded_os_open = _build_guarded_os_open(
        canonical_write_roots,
        canonical_workers_root,
        canonical_read_only_roots,
        allow_file_write=allow_file_write,
        resolve_path_with_dir_fd=resolve_path_with_dir_fd,
    )
    _check_open_event = _build_audit_open_checker(
        canonical_write_roots,
        canonical_workers_root,
        canonical_read_only_roots,
        allow_file_write=allow_file_write,
        resolve_fd_path=resolve_fd_path,
        resolve_audit_path=resolve_audit_path,
        is_non_absolute_open_path=is_non_absolute_open_path,
    )
    _check_fs_mutation_event = _build_audit_fs_mutation_checker(
        canonical_write_roots,
        canonical_workers_root,
        canonical_read_only_roots,
        allow_file_write=allow_file_write,
        resolve_audit_path=resolve_audit_path,
        resolve_path_with_dir_fd=resolve_path_with_dir_fd,
    )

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
            _check_open_event(args)
            return

        if event in fs_mutation_events:
            _check_fs_mutation_event(event, args)

    os.open = _guarded_os_open  # type: ignore[assignment]
    for _native_mod_name in (os.name, "posix", "nt"):
        _native_os_mod = sys.modules.get(_native_mod_name)
        if _native_os_mod is not None and hasattr(_native_os_mod, "open"):
            _native_os_mod.open = _guarded_os_open  # type: ignore[attr-defined]
    sys.addaudithook(_turboism_audit_hook)
    return (os_confined, active_backend)
