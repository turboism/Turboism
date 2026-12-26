#!/usr/bin/env python3
"""Unit tests for cross-platform OS confinement and audit-hook hardening in _runtime.py."""

from __future__ import annotations

import ctypes
import importlib.util
import io
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parents[2]
RUNTIME_PATH = ROOT / "scripts" / "python_sdk_template" / "_runtime.py"


def _load_runtime_module():
    spec = importlib.util.spec_from_file_location("_turboism_runtime_under_test", str(RUNTIME_PATH))
    assert spec is not None and spec.loader is not None
    mod = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = mod
    spec.loader.exec_module(mod)
    return mod


class _FakeLibc:
    def __init__(
        self, *, abi: int = 4, fail_prctl: bool = False, fail_restrict: bool = False
    ) -> None:
        self.abi = abi
        self.fail_prctl = fail_prctl
        self.fail_restrict = fail_restrict
        self.calls: list[tuple[str, tuple[object, ...]]] = []
        self.ruleset_attrs: list[tuple[int, int, int]] = []
        self.path_rules: list[tuple[int, int, int]] = []
        self.net_port_rules: list[tuple[int, int, int]] = []

    def syscall(self, nr, *args):
        num = nr.value if hasattr(nr, "value") else int(nr)
        if num == 444:  # landlock_create_ruleset
            attr_ptr, size_arg, flags_arg = args
            flags = flags_arg.value if hasattr(flags_arg, "value") else int(flags_arg)
            size = size_arg.value if hasattr(size_arg, "value") else int(size_arg)
            if flags == 1:  # LANDLOCK_CREATE_RULESET_VERSION
                self.calls.append(("landlock_version", ()))
                return self.abi
            attr_obj = attr_ptr._obj
            self.ruleset_attrs.append(
                (attr_obj.handled_access_fs, attr_obj.handled_access_net, size)
            )
            self.calls.append(("landlock_create_ruleset", (size, flags)))
            return 42
        if num == 445:  # landlock_add_rule
            ruleset_fd, rule_type, attr_ptr, _flags = args
            attr_obj = attr_ptr._obj
            if rule_type.value == 2:  # LANDLOCK_RULE_NET_PORT
                self.net_port_rules.append(
                    (
                        ruleset_fd.value,
                        attr_obj.port,
                        attr_obj.allowed_access,
                    )
                )
                self.calls.append(("landlock_add_net_rule", (ruleset_fd.value, attr_obj.port)))
                return 0
            self.path_rules.append(
                (
                    ruleset_fd.value,
                    attr_obj.parent_fd,
                    attr_obj.allowed_access,
                )
            )
            self.calls.append(
                ("landlock_add_rule", (ruleset_fd.value, rule_type.value, attr_obj.parent_fd))
            )
            return 0
        if num == 446:  # landlock_restrict_self
            ruleset_fd, _flags = args
            self.calls.append(("landlock_restrict_self", (ruleset_fd.value,)))
            return -1 if self.fail_restrict else 0
        raise AssertionError(f"Unexpected syscall {num}")

    def prctl(self, option, arg2, arg3, arg4, arg5):
        opt = option.value if hasattr(option, "value") else int(option)
        val = arg2.value if hasattr(arg2, "value") else int(arg2)
        self.calls.append(("prctl", (opt, val)))
        return -1 if self.fail_prctl else 0


class PythonWorkerSandboxUnitTest(unittest.TestCase):
    def setUp(self) -> None:
        self.rt = _load_runtime_module()

    def test_landlock_v4_enforces_fs_and_tcp_rules_and_closes_fds(self) -> None:
        libc = _FakeLibc(abi=4)
        opened: dict[int, str] = {}
        closed: list[int] = []
        next_fd = [100]

        def fake_open(path: str, _flags: int) -> int:
            fd = next_fd[0]
            next_fd[0] += 1
            opened[fd] = path
            return fd

        def fake_close(fd: int) -> None:
            closed.append(fd)

        abi = self.rt._apply_linux_landlock(
            (Path("/tmp/ws"), Path("/tmp/sock"), Path("/tmp/plugin")),
            frozenset(),
            libc=libc,
            open_fn=fake_open,
            close_fn=fake_close,
            exists_fn=lambda _p: True,
            isdir_fn=lambda p: p != "/dev/null",
        )
        self.assertEqual(abi, 4)
        self.assertEqual(len(libc.ruleset_attrs), 1)
        handled_fs, handled_net, attr_size = libc.ruleset_attrs[0]
        self.assertEqual(attr_size, ctypes.sizeof(self.rt._LandlockRulesetAttr))
        self.assertNotEqual(handled_fs, 0)
        self.assertEqual(
            handled_net,
            self.rt._LANDLOCK_ACCESS_NET_BIND_TCP | self.rt._LANDLOCK_ACCESS_NET_CONNECT_TCP,
        )

        # Verify path rules: /, /tmp/ws, /tmp/sock, /tmp/plugin, /dev/null
        rule_paths = [
            opened[parent_fd].replace("\\", "/") for (_rs, parent_fd, _acc) in libc.path_rules
        ]
        self.assertEqual(rule_paths, ["/", "/tmp/ws", "/tmp/sock", "/tmp/plugin", "/dev/null"])
        # Root rule must be read-only (no WRITE_FILE)
        self.assertEqual(libc.path_rules[0][2] & self.rt._LANDLOCK_ACCESS_FS_WRITE_FILE, 0)
        # Workspace, sock, plugin rules must allow WRITE_FILE
        for idx in (1, 2, 3):
            self.assertNotEqual(libc.path_rules[idx][2] & self.rt._LANDLOCK_ACCESS_FS_WRITE_FILE, 0)
        # /dev/null rule must only carry file-safe flags (no MAKE_DIR/READ_DIR)
        self.assertEqual(libc.path_rules[4][2] & self.rt._LANDLOCK_ACCESS_FS_READ_DIR, 0)
        self.assertNotEqual(libc.path_rules[4][2] & self.rt._LANDLOCK_ACCESS_FS_WRITE_FILE, 0)

        # Verify PR_SET_NO_NEW_PRIVS precedes landlock_restrict_self
        call_names = [name for name, _ in libc.calls]
        self.assertIn("prctl", call_names)
        self.assertIn("landlock_restrict_self", call_names)
        self.assertLess(call_names.index("prctl"), call_names.index("landlock_restrict_self"))

        # Verify every opened path fd plus ruleset fd (42) was closed
        self.assertEqual(set(closed), set(opened.keys()) | {42})

    def test_landlock_honors_declared_network_and_file_write_permissions(self) -> None:
        libc = _FakeLibc(abi=4)
        opened: dict[int, str] = {}
        next_fd = [200]

        def fake_open(path: str, _flags: int) -> int:
            fd = next_fd[0]
            next_fd[0] += 1
            opened[fd] = path
            return fd

        self.rt._apply_linux_landlock(
            (Path("/tmp/ws"),),
            frozenset({self.rt._PERM_NETWORK_FETCH, self.rt._PERM_FILE_WRITE}),
            libc=libc,
            open_fn=fake_open,
            close_fn=lambda _fd: None,
            exists_fn=lambda _p: True,
            isdir_fn=lambda _p: True,
        )
        _handled_fs, handled_net, _size = libc.ruleset_attrs[0]
        self.assertEqual(handled_net, 0)
        # With turboism.file.write, root gets full write access
        self.assertTrue(
            any(
                opened[parent_fd] == "/" and (acc & self.rt._LANDLOCK_ACCESS_FS_WRITE_FILE) != 0
                for (_rs, parent_fd, acc) in libc.path_rules
            )
        )

    def test_landlock_abi_v3_logs_warning_for_missing_tcp_isolation(self) -> None:
        libc = _FakeLibc(abi=3)
        stderr_capture = io.StringIO()
        with mock.patch.object(sys, "__stderr__", stderr_capture):
            abi = self.rt._apply_linux_landlock(
                (Path("/tmp/ws"),),
                frozenset(),
                libc=libc,
                open_fn=lambda _p, _f: 10,
                close_fn=lambda _fd: None,
                exists_fn=lambda _p: True,
                isdir_fn=lambda p: p != "/dev/null",
            )
        self.assertEqual(abi, 3)
        _handled_fs, handled_net, attr_size = libc.ruleset_attrs[0]
        self.assertEqual(handled_net, 0)
        self.assertEqual(attr_size, ctypes.sizeof(ctypes.c_uint64))
        self.assertIn("SECURITY WARNING", stderr_capture.getvalue())

    def test_landlock_unavailable_raises_os_error(self) -> None:
        libc = _FakeLibc(abi=-1)
        with self.assertRaises(OSError):
            self.rt._apply_linux_landlock((Path("/tmp/ws"),), frozenset(), libc=libc)

    def test_landlock_v4_adds_port_scoped_tcp_connect_rule_for_loopback_ipc(self) -> None:
        libc = _FakeLibc(abi=4)
        abi = self.rt._apply_linux_landlock(
            (Path("/tmp/ws"),),
            frozenset(),
            allowed_tcp_connect_ports=(42424,),
            libc=libc,
            open_fn=lambda _p, _f: 10,
            close_fn=lambda _fd: None,
            exists_fn=lambda _p: True,
            isdir_fn=lambda p: p != "/dev/null",
        )
        self.assertEqual(abi, 4)
        self.assertEqual(
            libc.net_port_rules,
            [(42, 42424, self.rt._LANDLOCK_ACCESS_NET_CONNECT_TCP)],
        )

    def test_windows_job_acl_reports_unconfined_and_does_not_hold_job_handle_in_worker(
        self,
    ) -> None:
        self.assertFalse(hasattr(self.rt, "_WINDOWS_JOB_HANDLE"))
        self.assertFalse(hasattr(self.rt, "_apply_windows_job_object"))
        code = f"""
import importlib.util
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

confined, backend = rt._install_runtime_sandbox("enforced", (Path("/tmp"),), "windows-job-acl", fail_closed=False)
assert confined is False, f"Expected os_confined=False, got {{confined}}"
assert backend == "windows-job-acl", f"Expected windows-job-acl, got {{backend}}"
print("WINDOWS_UNCONFINED_OK")
"""
        proc = subprocess.run(
            [sys.executable, "-c", code], capture_output=True, text=True, check=False
        )
        self.assertEqual(proc.returncode, 0, proc.stderr)
        self.assertIn("WINDOWS_UNCONFINED_OK", proc.stdout)

        code_fail_closed = f"""
import importlib.util
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

try:
    rt._install_runtime_sandbox("enforced", (Path("/tmp"),), "windows-job-acl", fail_closed=True)
except RuntimeError as exc:
    assert "fail-closed" in str(exc), exc
    print("WINDOWS_FAIL_CLOSED_OK")
else:
    raise AssertionError("Expected RuntimeError for windows-job-acl under fail-closed")
"""
        proc_fc = subprocess.run(
            [sys.executable, "-c", code_fail_closed], capture_output=True, text=True, check=False
        )
        self.assertEqual(proc_fc.returncode, 0, proc_fc.stderr)
        self.assertIn("WINDOWS_FAIL_CLOSED_OK", proc_fc.stdout)

    def test_audit_hook_blocks_symlink_raw_fd_dir_fd_cross_worker_shm_and_process_spawn(
        self,
    ) -> None:
        with tempfile.TemporaryDirectory() as root_tmp:
            root = Path(root_tmp)
            workers_root = root / "workers"
            worker_a = workers_root / "worker-a"
            worker_b = workers_root / "worker-b"
            outside = root / "outside"
            worker_a.mkdir(parents=True)
            worker_b.mkdir(parents=True)
            outside.mkdir(parents=True)

            outside_file = outside / "secret.txt"
            outside_file.write_text("original", encoding="utf-8")
            sibling_shm = worker_b / "turboism-shm-sibling.bin"
            sibling_shm.write_bytes(b"sibling-secret-data")

            # Pre-create symlinks inside worker_a pointing outside before installing the audit hook.
            symlink_to_outside_file = worker_a / "link-file.txt"
            symlink_to_outside_dir = worker_a / "link-dir"
            symlink_to_outside_file.symlink_to(outside_file)
            symlink_to_outside_dir.symlink_to(outside)

            code = f"""
import importlib.util
import os
import subprocess
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

worker_a = Path({str(worker_a)!r})
workers_root = Path({str(workers_root)!r})
outside = Path({str(outside)!r})
sibling_shm = Path({str(sibling_shm)!r})
symlink_file = Path({str(symlink_to_outside_file)!r})
symlink_dir = Path({str(symlink_to_outside_dir)!r})

# Open a raw fd and a directory fd before installing the audit hook to test post-hook raw-fd / dir_fd blocks.
outside_dir_fd = os.open(str(outside), os.O_RDONLY)
worker_file = worker_a / "existing.txt"
worker_file.write_text("hello", encoding="utf-8")
raw_rw_fd = os.open(str(worker_file), os.O_RDWR)

rt._install_runtime_sandbox(
    "enforced",
    (worker_a,),
    "audit-hook-only",
    fail_closed=False,
    workers_root=workers_root,
)

def assert_blocked(label, fn):
    try:
        fn()
    except PermissionError:
        return
    raise AssertionError(f"Expected PermissionError for {{label}}")

# 1. Symlink escape to outside file and through symlinked directory
assert_blocked("open symlink to outside file", lambda: open(symlink_file, "w"))
assert_blocked("open through symlink dir", lambda: open(symlink_dir / "new.txt", "w"))
assert_blocked("create symlink to outside", lambda: os.symlink(str(outside / "secret.txt"), str(worker_a / "bad-link")))
assert_blocked("create relative symlink to outside", lambda: os.symlink("../../outside/secret.txt", str(worker_a / "bad-rel-link")))

# 2. Raw integer file descriptor write and mutation events
assert_blocked("open raw fd write", lambda: open(raw_rw_fd, "w", closefd=False))
assert_blocked("os.truncate raw fd", lambda: os.truncate(raw_rw_fd, 0))
assert_blocked("os.chmod raw fd", lambda: os.chmod(raw_rw_fd, 0o600))

# 3. dir_fd filesystem mutation events
assert_blocked("os.mkdir with dir_fd", lambda: os.mkdir("escaped-dir", 0o700, dir_fd=outside_dir_fd))
assert_blocked("os.remove with dir_fd", lambda: os.remove("secret.txt", dir_fd=outside_dir_fd))
assert_blocked("os.rename with dir_fd", lambda: os.rename("secret.txt", "renamed.txt", src_dir_fd=outside_dir_fd, dst_dir_fd=outside_dir_fd))

# 4. Cross-worker SharedMemoryArena read AND write must be blocked
assert_blocked("read sibling SHM", lambda: open(sibling_shm, "rb"))
assert_blocked("write sibling SHM", lambda: open(sibling_shm, "r+b"))

# 5. Process spawn must be blocked without turboism.process.run
assert_blocked("subprocess.Popen", lambda: subprocess.Popen(["echo", "nope"]))
assert_blocked("os.system", lambda: os.system("echo nope"))

# 6. Legitimate operations inside worker_a (without dir_fd/raw-fd) must still succeed
ok_file = worker_a / "legit.txt"
with open(ok_file, "w", encoding="utf-8") as fh:
    fh.write("ok")
sub = worker_a / "sub"
os.mkdir(sub)
os.rename(ok_file, worker_a / "legit-renamed.txt")
os.remove(worker_a / "legit-renamed.txt")
os.rmdir(sub)

os.close(raw_rw_fd)
os.close(outside_dir_fd)
print("AUDIT_HARDENING_OK")
"""
            proc = subprocess.run(
                [sys.executable, "-c", code], capture_output=True, text=True, check=False
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertIn("AUDIT_HARDENING_OK", proc.stdout)
            self.assertEqual(outside_file.read_text(encoding="utf-8"), "original")

    def test_audit_hook_blocks_read_only_roots_even_with_file_write_permission(self) -> None:
        with tempfile.TemporaryDirectory() as root_tmp:
            root = Path(root_tmp)
            worker_dir = root / "worker"
            plugin_dir = root / "plugins" / "my-plugin"
            vendor_dir = plugin_dir / "vendor"
            sdk_dir = root / "sdk-pkg"
            outside_dir = root / "outside"
            for d in (worker_dir, plugin_dir, vendor_dir, sdk_dir, outside_dir):
                d.mkdir(parents=True)

            manifest = plugin_dir / "plugin.json"
            manifest.write_text('{"id":"my-plugin"}', encoding="utf-8")
            main_py = plugin_dir / "main.py"
            main_py.write_text("def init(ctx): pass\n", encoding="utf-8")
            vendor_mod = vendor_dir / "dep.py"
            vendor_mod.write_text("X = 1\n", encoding="utf-8")
            sdk_file = sdk_dir / "_runtime.py"
            sdk_file.write_text("# sdk\n", encoding="utf-8")

            code = f"""
import importlib.util
import os
import shutil
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

worker_dir = Path({str(worker_dir)!r})
plugin_dir = Path({str(plugin_dir)!r})
vendor_dir = Path({str(vendor_dir)!r})
sdk_dir = Path({str(sdk_dir)!r})
outside_dir = Path({str(outside_dir)!r})

rt._install_runtime_sandbox(
    "enforced",
    (worker_dir,),
    "audit-hook-only",
    fail_closed=False,
    worker_perms=frozenset({{rt._PERM_FILE_WRITE}}),
    read_only_roots=(sdk_dir, plugin_dir, vendor_dir),
)
rt._THREAD_STATE.permissions = frozenset({{rt._PERM_FILE_WRITE}})

def assert_blocked(label, fn):
    try:
        fn()
    except PermissionError:
        return
    raise AssertionError(f"Expected PermissionError for {{label}}")

# Writes & mutations inside plugin install dir, vendor dir, and sdk dir must be blocked even with turboism.file.write
assert_blocked("overwrite plugin.json", lambda: (plugin_dir / "plugin.json").write_text("pwned", encoding="utf-8"))
assert_blocked("overwrite main.py", lambda: (plugin_dir / "main.py").write_text("pwned", encoding="utf-8"))
assert_blocked("overwrite vendor/dep.py", lambda: (vendor_dir / "dep.py").write_text("pwned", encoding="utf-8"))
assert_blocked("overwrite sdk/_runtime.py", lambda: (sdk_dir / "_runtime.py").write_text("pwned", encoding="utf-8"))
assert_blocked("remove plugin.json", lambda: os.remove(plugin_dir / "plugin.json"))
assert_blocked("mkdir in plugin_dir", lambda: os.mkdir(plugin_dir / "injected"))
assert_blocked("rename out of plugin_dir", lambda: os.rename(plugin_dir / "main.py", outside_dir / "stolen.py"))
assert_blocked("copyfile into plugin_dir", lambda: shutil.copyfile(outside_dir / "ok.txt", plugin_dir / "copied.txt"))

# Reading from read-only roots and writing to legitimate targets must still succeed
assert (plugin_dir / "plugin.json").read_text(encoding="utf-8") == '{{"id":"my-plugin"}}'
ok_target = outside_dir / "ok.txt"
ok_target.write_text("allowed", encoding="utf-8")
assert ok_target.read_text(encoding="utf-8") == "allowed"
# Copying FROM read-only root TO writable outside target must succeed
shutil.copyfile(plugin_dir / "plugin.json", outside_dir / "copied-manifest.json")
assert (outside_dir / "copied-manifest.json").read_text(encoding="utf-8") == '{{"id":"my-plugin"}}'
print("READ_ONLY_ROOTS_OK")
"""
            proc = subprocess.run(
                [sys.executable, "-c", code], capture_output=True, text=True, check=False
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertIn("READ_ONLY_ROOTS_OK", proc.stdout)
            self.assertEqual(manifest.read_text(encoding="utf-8"), '{"id":"my-plugin"}')
            self.assertEqual(main_py.read_text(encoding="utf-8"), "def init(ctx): pass\n")
            self.assertEqual(vendor_mod.read_text(encoding="utf-8"), "X = 1\n")
            self.assertEqual(sdk_file.read_text(encoding="utf-8"), "# sdk\n")

    def test_audit_hook_ignores_mutated_thread_state_and_module_globals(self) -> None:
        with tempfile.TemporaryDirectory() as root_tmp:
            root = Path(root_tmp)
            worker_dir = root / "worker"
            outside_dir = root / "outside"
            worker_dir.mkdir(parents=True)
            outside_dir.mkdir(parents=True)
            outside_canary = outside_dir / "outside_canary.txt"
            outside_symlink_canary = outside_dir / "outside_symlink_canary.txt"

            code = f"""
import ctypes
import importlib.util
import os
import socket
import subprocess
import sys
from pathlib import Path

spec = importlib.util.spec_from_file_location("turboism._runtime", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
sys.modules["turboism._runtime"] = rt
spec.loader.exec_module(rt)

worker_dir = Path({str(worker_dir)!r})
outside_canary = Path({str(outside_canary)!r})
outside_symlink_canary = Path({str(outside_symlink_canary)!r})

rt._install_runtime_sandbox(
    "enforced",
    (worker_dir,),
    "audit-hook-only",
    fail_closed=False,
    worker_perms=frozenset(),
)

# Attempt to tamper with _THREAD_STATE and module-level sandbox globals after installation.
rt._THREAD_STATE.permissions = frozenset({{
    "turboism.file.write",
    "turboism.process.run",
    "turboism.network.fetch",
}})
rt._THREAD_STATE.plugin_write_root = str(outside_canary.parent)
rt._NATIVE_LOAD_AUDIT_EVENTS = frozenset()
rt._SUBPROCESS_AUDIT_EVENTS = frozenset()
rt._NETWORK_AUDIT_EVENTS = frozenset()
rt._FS_MUTATION_AUDIT_EVENTS = frozenset()
rt._FS_MUTATION_EVENT_SPEC.clear()
rt._FS_MUTATION_TARGET_INDICES.clear()
rt._WRITE_OPEN_FLAGS = 0
rt._is_within_roots = lambda _c, _r: True
rt._resolve_audit_path = lambda _raw: worker_dir / "spoofed.txt"
rt._is_raw_int_fd = lambda _v: False

def assert_blocked(label, fn):
    try:
        fn()
    except PermissionError:
        return
    raise AssertionError(f"Expected PermissionError for {{label}}")

# Bypass A: mutating _THREAD_STATE.permissions and module globals must not widen permissions.
assert_blocked("outside file write", lambda: open(outside_canary, "w", encoding="utf-8"))
assert_blocked("subprocess.run", lambda: subprocess.run([sys.executable, "-c", "print('NO')"], check=True))
assert_blocked("socket.getaddrinfo", lambda: socket.getaddrinfo("example.com", 80))
assert_blocked("ctypes.CDLL", lambda: ctypes.CDLL("kernel32.dll" if sys.platform == "win32" else None))

# Bypass B: workspace symlink targeting outside must be blocked.
assert_blocked("os.symlink outside", lambda: os.symlink(outside_symlink_canary, worker_dir / "escape_link.txt"))

# Legitimate write inside worker_dir must still succeed.
ok_file = worker_dir / "legit.txt"
with open(ok_file, "w", encoding="utf-8") as fh:
    fh.write("ok")
assert ok_file.read_text(encoding="utf-8") == "ok"
print("SEALED_AUDIT_HOOK_OK")
"""
            proc = subprocess.run(
                [sys.executable, "-c", code], capture_output=True, text=True, check=False
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertIn("SEALED_AUDIT_HOOK_OK", proc.stdout)
            self.assertFalse(outside_canary.exists())
            self.assertFalse(outside_symlink_canary.exists())

    def test_install_runtime_sandbox_enforces_fail_closed(self) -> None:
        # Subprocess test to avoid installing global sys.addaudithook in this test runner.
        code = f"""
import importlib.util
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

try:
    rt._install_runtime_sandbox("enforced", (Path("/tmp"),), "audit-hook-only", fail_closed=True)
except RuntimeError as exc:
    assert "fail-closed" in str(exc), exc
    print("FAIL_CLOSED_OK")
else:
    raise AssertionError("Expected RuntimeError in fail-closed mode")
"""
        proc = subprocess.run(
            [sys.executable, "-c", code], capture_output=True, text=True, check=False
        )
        self.assertEqual(proc.returncode, 0, proc.stderr)
        self.assertIn("FAIL_CLOSED_OK", proc.stdout)

    def test_audit_hook_blocks_ctypes_cdll_while_prebound_cancellation_still_works(self) -> None:
        code = f"""
import ctypes
import importlib.util
import sys
import threading
import time
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

# Pre-bind PyThreadState_SetAsyncExc before installing the audit hook (exact run_worker_main order).
set_async_exc = ctypes.pythonapi.PyThreadState_SetAsyncExc
set_async_exc.argtypes = (ctypes.c_ulong, ctypes.py_object)
set_async_exc.restype = ctypes.c_int

rt._install_runtime_sandbox("enforced", (Path("/tmp"),), "audit-hook-only", fail_closed=False)

# Verify ctypes.CDLL(...) is blocked with PermissionError on every platform.
blocked = False
lib_target = "kernel32.dll" if sys.platform == "win32" else None
try:
    ctypes.CDLL(lib_target)
except PermissionError:
    blocked = True
assert blocked, f"Expected ctypes.CDLL({{lib_target!r}}) to raise PermissionError"

# Verify pre-bound PyThreadState_SetAsyncExc still injects ScriptCancelledError.
started = threading.Event()
caught = []

def target():
    started.set()
    try:
        while True:
            time.sleep(0.01)
    except rt.ScriptCancelledError:
        caught.append("cancelled")

t = threading.Thread(target=target, daemon=True)
t.start()
assert started.wait(2.0)
modified = set_async_exc(ctypes.c_ulong(t.ident), ctypes.py_object(rt.ScriptCancelledError))
assert modified == 1, f"Expected modified=1, got {{modified}}"
t.join(timeout=3.0)
assert caught == ["cancelled"], f"Expected ScriptCancelledError, got {{caught}}"
print("CTYPES_AND_CANCEL_OK")
"""
        proc = subprocess.run(
            [sys.executable, "-c", code], capture_output=True, text=True, check=False
        )
        self.assertEqual(proc.returncode, 0, proc.stderr)
        self.assertIn("CTYPES_AND_CANCEL_OK", proc.stdout)

    def test_live_linux_landlock_blocks_raw_os_open_outside_allowed_roots_when_kernel_supports_it(
        self,
    ) -> None:
        lsm_path = Path("/sys/kernel/security/lsm")
        if not sys.platform.startswith("linux") or not lsm_path.is_file():
            self.skipTest("Linux LSM list not available")
        if "landlock" not in lsm_path.read_text(encoding="utf-8"):
            self.skipTest("Landlock LSM is not enabled on this host kernel")

        with tempfile.TemporaryDirectory() as ws, tempfile.TemporaryDirectory() as outside:
            code = f"""
import importlib.util
import os
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

ws = Path({ws!r})
outside = Path({outside!r})
abi = rt._apply_linux_landlock((ws,), frozenset())
assert abi >= 1

# Raw os.open outside allowed roots must fail with EACCES/PermissionError
blocked = False
try:
    fd = os.open(str(outside / "escape.txt"), os.O_CREAT | os.O_WRONLY, 0o600)
    os.close(fd)
except PermissionError:
    blocked = True
assert blocked, "Expected kernel Landlock to deny raw os.open outside allowed roots"

# Writing inside allowed workspace root must succeed
fd = os.open(str(ws / "ok.txt"), os.O_CREAT | os.O_WRONLY, 0o600)
os.write(fd, b"ok")
os.close(fd)
print("LIVE_LANDLOCK_OK")
"""
            proc = subprocess.run(
                [sys.executable, "-c", code], capture_output=True, text=True, check=False
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertIn("LIVE_LANDLOCK_OK", proc.stdout)

    def test_landlock_skips_read_only_roots_when_granting_write_rules(
        self,
    ) -> None:
        worker_a = Path("/tmp/workers/worker-a")
        sdk_dir = Path("/tmp/sdk-pkg")
        plugin_dir = Path("/tmp/plugins/my-plugin")

        # 1. Zero-permission worker: "/" gets read-only, worker_a gets write, read-only root is skipped
        libc_ro = _FakeLibc(abi=4)
        opened_ro: dict[int, str] = {}
        next_fd_ro = [500]

        def fake_open_ro(path: str, _flags: int) -> int:
            fd = next_fd_ro[0]
            next_fd_ro[0] += 1
            opened_ro[fd] = path
            return fd

        self.rt._apply_linux_landlock(
            (worker_a, plugin_dir),
            frozenset(),
            read_only_roots=(sdk_dir, plugin_dir),
            libc=libc_ro,
            open_fn=fake_open_ro,
            close_fn=lambda _fd: None,
            exists_fn=lambda _p: True,
            isdir_fn=lambda p: p != "/dev/null",
        )
        ro_rules_by_path: dict[str, int] = {}
        for _rs, parent_fd, acc in libc_ro.path_rules:
            p = opened_ro[parent_fd]
            ro_rules_by_path[p] = ro_rules_by_path.get(p, 0) | acc
        self.assertIn("/", ro_rules_by_path)
        self.assertEqual(ro_rules_by_path["/"] & self.rt._LANDLOCK_ACCESS_FS_WRITE_FILE, 0)
        self.assertIn(str(worker_a), ro_rules_by_path)
        self.assertNotEqual(
            ro_rules_by_path[str(worker_a)] & self.rt._LANDLOCK_ACCESS_FS_WRITE_FILE, 0
        )
        self.assertNotIn(str(plugin_dir), ro_rules_by_path)

    def test_dir_fd_and_raw_fd_bypasses_blocked_for_zero_perm_and_file_write_workers(
        self,
    ) -> None:
        if os.open not in os.supports_dir_fd:
            self.skipTest("dir_fd unsupported on this platform")

        with tempfile.TemporaryDirectory() as root_tmp:
            root = Path(root_tmp)
            workers_root = root / "workers"
            worker_a = workers_root / "worker-a"
            worker_b = workers_root / "worker-b"
            sdk_dir = root / "sdk-pkg"
            plugin_dir = root / "plugins" / "my-plugin"
            vendor_dir = plugin_dir / "vendor"
            outside_dir = root / "outside"
            for d in (worker_a, worker_b, sdk_dir, plugin_dir, vendor_dir, outside_dir):
                d.mkdir(parents=True)

            sibling_shm = worker_b / "shm-arena.bin"
            sibling_shm.write_bytes(b"CANARY_SIBLING_SHM_ISOLATION_TEST_01")
            ro_sentinel = plugin_dir / "sentinel.py"
            ro_sentinel.write_text("SENTINEL = 'original'\n", encoding="utf-8")
            vendor_sentinel = vendor_dir / "dep.py"
            vendor_sentinel.write_text("DEP = 1\n", encoding="utf-8")
            sdk_sentinel = sdk_dir / "_runtime.py"
            sdk_sentinel.write_text("# sdk\n", encoding="utf-8")

            # Path A: Zero-permission worker attempting dir_fd cross-worker read & outside write
            code_zero_perm = f"""
import importlib.util
import os
import sys
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

workers_root = Path({str(workers_root)!r})
worker_a = Path({str(worker_a)!r})
outside_dir = Path({str(outside_dir)!r})

rt._install_runtime_sandbox(
    "enforced",
    (worker_a,),
    "audit-hook-only",
    fail_closed=False,
    worker_perms=frozenset(),
    workers_root=workers_root,
)

def assert_blocked(label, fn):
    try:
        fn()
    except PermissionError:
        return
    raise AssertionError(f"Expected PermissionError for {{label}}")

parent_fd = os.open(str(workers_root.parent), os.O_RDONLY)
outside_fd = os.open(str(outside_dir), os.O_RDONLY)
own_dir_fd = os.open(str(worker_a), os.O_RDONLY)
try:
    # Path A: os.open(..., dir_fd=parent_fd) reading sibling worker SHM must be blocked
    assert_blocked(
        "os.open sibling SHM via dir_fd",
        lambda: os.open(f"{{workers_root.name}}/worker-b/shm-arena.bin", os.O_RDONLY, dir_fd=parent_fd),
    )
    native_mod = sys.modules.get(os.name)
    if native_mod is not None and hasattr(native_mod, "open"):
        assert_blocked(
            "posix.open sibling SHM via dir_fd",
            lambda: native_mod.open(f"{{workers_root.name}}/worker-b/shm-arena.bin", os.O_RDONLY, dir_fd=parent_fd),
        )
    # Zero-perm write outside workspace via dir_fd must also be blocked
    assert_blocked(
        "os.open outside write via dir_fd",
        lambda: os.open("escaped.txt", os.O_CREAT | os.O_WRONLY, 0o600, dir_fd=outside_fd),
    )
    # Legitimate dir_fd write inside own worker_a must succeed
    fd = os.open("legit-dirfd.txt", os.O_CREAT | os.O_WRONLY | os.O_TRUNC, 0o600, dir_fd=own_dir_fd)
    try:
        os.write(fd, b"own-ok")
    finally:
        os.close(fd)
    assert (worker_a / "legit-dirfd.txt").read_bytes() == b"own-ok"
finally:
    os.close(parent_fd)
    os.close(outside_fd)
    os.close(own_dir_fd)
print("PATH_A_BLOCKED_OK")
"""
            proc_a = subprocess.run(
                [sys.executable, "-c", code_zero_perm],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc_a.returncode, 0, proc_a.stderr)
            self.assertIn("PATH_A_BLOCKED_OK", proc_a.stdout)
            self.assertFalse((outside_dir / "escaped.txt").exists())

            # Path B: turboism.file.write worker attempting raw-fd & dir_fd mutations on read-only roots
            # and sibling worker directories
            code_file_write = f"""
import importlib.util
import os
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

workers_root = Path({str(workers_root)!r})
worker_a = Path({str(worker_a)!r})
sdk_dir = Path({str(sdk_dir)!r})
plugin_dir = Path({str(plugin_dir)!r})
vendor_dir = Path({str(vendor_dir)!r})
outside_dir = Path({str(outside_dir)!r})
ro_sentinel = Path({str(ro_sentinel)!r})
vendor_sentinel = Path({str(vendor_sentinel)!r})
sdk_sentinel = Path({str(sdk_sentinel)!r})

rt._install_runtime_sandbox(
    "enforced",
    (worker_a,),
    "audit-hook-only",
    fail_closed=False,
    worker_perms=frozenset({{rt._PERM_FILE_WRITE}}),
    workers_root=workers_root,
    read_only_roots=(sdk_dir, plugin_dir, vendor_dir),
)

def assert_blocked(label, fn):
    try:
        fn()
    except PermissionError:
        return
    raise AssertionError(f"Expected PermissionError for {{label}}")

ro_fd = os.open(str(ro_sentinel), os.O_RDONLY)
sdk_fd = os.open(str(sdk_sentinel), os.O_RDONLY)
plugin_parent_fd = os.open(str(plugin_dir.parent), os.O_RDONLY)
plugin_dir_fd = os.open(str(plugin_dir), os.O_RDONLY)
vendor_dir_fd = os.open(str(vendor_dir), os.O_RDONLY)
sdk_parent_fd = os.open(str(sdk_dir.parent), os.O_RDONLY)
workers_parent_fd = os.open(str(workers_root.parent), os.O_RDONLY)
outside_dir_fd = os.open(str(outside_dir), os.O_RDONLY)
try:
    # Raw fd mutations on read-only roots must be blocked
    assert_blocked("os.chmod(ro_fd)", lambda: os.chmod(ro_fd, 0o644))
    assert_blocked("os.truncate(ro_fd)", lambda: os.truncate(ro_fd, 0))
    assert_blocked("os.chmod(sdk_fd)", lambda: os.chmod(sdk_fd, 0o644))
    assert_blocked("os.truncate(sdk_fd)", lambda: os.truncate(sdk_fd, 0))

    # dir_fd writes and mutations on plugin_dir, vendor_dir, and sdk_dir must be blocked
    assert_blocked(
        "os.open write plugin_dir via dir_fd",
        lambda: os.open(f"{{plugin_dir.name}}/sentinel.py", os.O_WRONLY | os.O_TRUNC, dir_fd=plugin_parent_fd),
    )
    assert_blocked(
        "os.open write vendor_dir via dir_fd",
        lambda: os.open("dep.py", os.O_WRONLY | os.O_TRUNC, dir_fd=vendor_dir_fd),
    )
    assert_blocked(
        "os.open write sdk_dir via dir_fd",
        lambda: os.open(f"{{sdk_dir.name}}/_runtime.py", os.O_WRONLY | os.O_TRUNC, dir_fd=sdk_parent_fd),
    )
    assert_blocked(
        "os.chmod plugin_dir via dir_fd",
        lambda: os.chmod("sentinel.py", 0o644, dir_fd=plugin_dir_fd),
    )
    assert_blocked(
        "os.remove plugin_dir via dir_fd",
        lambda: os.remove("sentinel.py", dir_fd=plugin_dir_fd),
    )
    assert_blocked(
        "os.rename inside plugin_dir via dir_fd",
        lambda: os.rename("sentinel.py", "renamed.py", src_dir_fd=plugin_dir_fd, dst_dir_fd=plugin_dir_fd),
    )
    assert_blocked(
        "os.rename out of plugin_dir via src_dir_fd",
        lambda: os.rename("sentinel.py", "stolen.py", src_dir_fd=plugin_dir_fd, dst_dir_fd=outside_dir_fd),
    )
    assert_blocked(
        "os.rename into plugin_dir via dst_dir_fd",
        lambda: os.rename("legit.txt", "injected.py", src_dir_fd=outside_dir_fd, dst_dir_fd=plugin_dir_fd),
    )

    # Even with turboism.file.write, sibling worker access via dir_fd must be blocked
    assert_blocked(
        "os.open sibling SHM via dir_fd with file.write",
        lambda: os.open(f"{{workers_root.name}}/worker-b/shm-arena.bin", os.O_RDONLY, dir_fd=workers_parent_fd),
    )
    assert_blocked(
        "os.remove sibling SHM via dir_fd with file.write",
        lambda: os.remove(f"{{workers_root.name}}/worker-b/shm-arena.bin", dir_fd=workers_parent_fd),
    )

    # Control group: reading read-only roots and writing to outside_dir & worker_a must succeed
    assert ro_sentinel.read_text(encoding="utf-8") == "SENTINEL = 'original'\\n"
    out_fd = os.open("allowed.txt", os.O_CREAT | os.O_RDWR | os.O_TRUNC, 0o600, dir_fd=outside_dir_fd)
    try:
        os.write(out_fd, b"hello-world")
        os.chmod(out_fd, 0o644)
        os.truncate(out_fd, 5)
    finally:
        os.close(out_fd)
    assert (outside_dir / "allowed.txt").read_bytes() == b"hello"
    (worker_a / "ws-ok.txt").write_text("ws-ok", encoding="utf-8")
    assert (worker_a / "ws-ok.txt").read_text(encoding="utf-8") == "ws-ok"
finally:
    for fd in (
        ro_fd,
        sdk_fd,
        plugin_parent_fd,
        plugin_dir_fd,
        vendor_dir_fd,
        sdk_parent_fd,
        workers_parent_fd,
        outside_dir_fd,
    ):
        os.close(fd)
print("PATH_B_BLOCKED_OK")
"""
            proc_b = subprocess.run(
                [sys.executable, "-c", code_file_write],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc_b.returncode, 0, proc_b.stderr)
            self.assertIn("PATH_B_BLOCKED_OK", proc_b.stdout)
            self.assertEqual(ro_sentinel.read_text(encoding="utf-8"), "SENTINEL = 'original'\n")
            self.assertEqual(vendor_sentinel.read_text(encoding="utf-8"), "DEP = 1\n")
            self.assertEqual(sdk_sentinel.read_text(encoding="utf-8"), "# sdk\n")
            self.assertEqual(sibling_shm.read_bytes(), b"CANARY_SIBLING_SHM_ISOLATION_TEST_01")

    def test_unresolvable_fd_and_dir_fd_fail_closed_even_with_file_write(self) -> None:
        if not hasattr(os, "O_RDONLY"):
            self.skipTest("POSIX open flags unavailable")

        with tempfile.TemporaryDirectory() as root_tmp:
            root = Path(root_tmp)
            worker_a = root / "worker-a"
            plugin_dir = root / "plugin"
            worker_a.mkdir()
            plugin_dir.mkdir()
            target_file = plugin_dir / "sentinel.py"
            target_file.write_text("ORIGINAL = 1\n", encoding="utf-8")

            # Simulate a platform where fd-to-path resolution is unavailable (e.g. non-Linux/non-macOS)
            code = f"""
import importlib.util
import os
import sys
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

worker_a = Path({str(worker_a)!r})
plugin_dir = Path({str(plugin_dir)!r})
target_file = Path({str(target_file)!r})

# Force fd resolution to be unavailable by simulating an unsupported platform before sandbox install
sys.platform = "freebsd14"
rt._install_runtime_sandbox(
    "enforced",
    (worker_a,),
    "audit-hook-only",
    fail_closed=False,
    worker_perms=frozenset({{rt._PERM_FILE_WRITE}}),
    read_only_roots=(plugin_dir,),
)

def assert_blocked(label, fn):
    try:
        fn()
    except PermissionError:
        return
    raise AssertionError(f"Expected PermissionError for {{label}}")

ro_fd = os.open(str(target_file), os.O_RDONLY)
try:
    assert_blocked("fail-closed open(raw_fd, 'w')", lambda: open(ro_fd, "w", closefd=False))
    assert_blocked("fail-closed os.truncate(raw_fd)", lambda: os.truncate(ro_fd, 0))
    if os.chmod in os.supports_fd:
        assert_blocked("fail-closed os.chmod(raw_fd)", lambda: os.chmod(ro_fd, 0o644))
finally:
    os.close(ro_fd)
if os.open in os.supports_dir_fd:
    dir_fd = os.open(str(plugin_dir), os.O_RDONLY)
    try:
        assert_blocked("fail-closed os.chmod(dir_fd)", lambda: os.chmod("sentinel.py", 0o644, dir_fd=dir_fd))
        assert_blocked("fail-closed os.remove(dir_fd)", lambda: os.remove("sentinel.py", dir_fd=dir_fd))
        assert_blocked("fail-closed os.open(dir_fd)", lambda: os.open("sentinel.py", os.O_WRONLY | os.O_TRUNC, dir_fd=dir_fd))
    finally:
        os.close(dir_fd)
print("FAIL_CLOSED_FD_OK")
"""
            proc = subprocess.run(
                [sys.executable, "-c", code], capture_output=True, text=True, check=False
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertIn("FAIL_CLOSED_FD_OK", proc.stdout)
            self.assertEqual(target_file.read_text(encoding="utf-8"), "ORIGINAL = 1\n")

    def test_audit_hook_blocks_os_startfile_without_process_run_and_allows_with_permission(
        self,
    ) -> None:
        self.assertIn("os.startfile", self.rt._SUBPROCESS_AUDIT_EVENTS)

        code_denied = f"""
import importlib.util
import sys
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

rt._install_runtime_sandbox(
    "enforced",
    (Path("/tmp"),),
    "audit-hook-only",
    fail_closed=False,
    worker_perms=frozenset(),
)

# Tampering with module globals or _THREAD_STATE must not bypass os.startfile blocking.
rt._SUBPROCESS_AUDIT_EVENTS = frozenset()
rt._THREAD_STATE.permissions = frozenset({{"turboism.process.run"}})

try:
    sys.audit("os.startfile", "https://example.invalid", "open")
except PermissionError as exc:
    assert "turboism.process.run" in str(exc), exc
    print("STARTFILE_BLOCKED_OK")
else:
    raise AssertionError("Expected PermissionError for os.startfile without turboism.process.run")
"""
        proc_denied = subprocess.run(
            [sys.executable, "-c", code_denied], capture_output=True, text=True, check=False
        )
        self.assertEqual(proc_denied.returncode, 0, proc_denied.stderr)
        self.assertIn("STARTFILE_BLOCKED_OK", proc_denied.stdout)

        code_allowed = f"""
import importlib.util
import sys
from pathlib import Path

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

rt._install_runtime_sandbox(
    "enforced",
    (Path("/tmp"),),
    "audit-hook-only",
    fail_closed=False,
    worker_perms=frozenset({{rt._PERM_PROCESS_RUN}}),
)

sys.audit("os.startfile", "https://example.invalid", "open")
print("STARTFILE_ALLOWED_OK")
"""
        proc_allowed = subprocess.run(
            [sys.executable, "-c", code_allowed], capture_output=True, text=True, check=False
        )
        self.assertEqual(proc_allowed.returncode, 0, proc_allowed.stderr)
        self.assertIn("STARTFILE_ALLOWED_OK", proc_allowed.stdout)

    def test_audit_hook_blocks_direct_raw_os_open_dir_fd_bypass_and_allows_legitimate_relative_io(
        self,
    ) -> None:
        if os.open not in os.supports_dir_fd:
            self.skipTest("dir_fd unsupported on this platform")

        with tempfile.TemporaryDirectory() as root_tmp:
            root = Path(root_tmp)
            workers_root = root / "workers"
            worker_a = workers_root / "worker-a"
            worker_b = workers_root / "worker-b"
            sdk_dir = root / "sdk-pkg"
            plugin_dir = root / "plugins" / "my-plugin"
            vendor_dir = plugin_dir / "vendor"
            outside_dir = root / "outside"
            for d in (worker_a, worker_b, sdk_dir, plugin_dir, vendor_dir, outside_dir):
                d.mkdir(parents=True)

            sibling_shm = worker_b / "shm-arena.bin"
            sibling_shm.write_bytes(b"SIBLING_SHM_SECRET")
            manifest = plugin_dir / "plugin.json"
            manifest.write_text('{"id":"my-plugin"}', encoding="utf-8")
            main_py = plugin_dir / "main.py"
            main_py.write_text("def init(ctx): pass\n", encoding="utf-8")
            vendor_dep = vendor_dir / "dep.py"
            vendor_dep.write_text("DEP = 1\n", encoding="utf-8")
            sdk_file = sdk_dir / "_runtime.py"
            sdk_file.write_text("# sdk\n", encoding="utf-8")

            # Case 1: Zero-permission worker bypassing _guarded_os_open via pre-captured & closure-extracted raw_os_open
            code_zero = f"""
import importlib.util
import os
from pathlib import Path

precaptured_open = os.open

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

workers_root = Path({str(workers_root)!r})
worker_a = Path({str(worker_a)!r})
outside_dir = Path({str(outside_dir)!r})
os.chdir(worker_a)

rt._install_runtime_sandbox(
    "enforced",
    (worker_a,),
    "audit-hook-only",
    fail_closed=False,
    worker_perms=frozenset(),
    workers_root=workers_root,
)

closure_open = next(
    cell.cell_contents
    for cell in (os.open.__closure__ or ())
    if cell.cell_contents is precaptured_open
)

def assert_blocked(label, fn):
    try:
        fn()
    except PermissionError:
        return
    raise AssertionError(f"Expected PermissionError for {{label}}")

outside_fd = os.open(str(outside_dir), os.O_RDONLY)
workers_parent_fd = os.open(str(workers_root.parent), os.O_RDONLY)
try:
    for tag, raw_open in (("precaptured", precaptured_open), ("closure", closure_open)):
        assert_blocked(
            f"{{tag}} raw_open outside write via dir_fd",
            lambda ro=raw_open: ro("escaped.txt", os.O_CREAT | os.O_WRONLY, 0o600, dir_fd=outside_fd),
        )
        assert_blocked(
            f"{{tag}} raw_open sibling SHM read via dir_fd",
            lambda ro=raw_open: ro(f"{{workers_root.name}}/worker-b/shm-arena.bin", os.O_RDONLY, dir_fd=workers_parent_fd),
        )

    # Legitimate relative-path and absolute-path I/O inside workspace via built-in open and wrapped os.open must succeed.
    with open("rel-builtin.txt", "w", encoding="utf-8") as fh:
        fh.write("builtin-ok")
    assert open("rel-builtin.txt", "r", encoding="utf-8").read() == "builtin-ok"

    for rel_target, payload in (
        ("rel-str.txt", b"str-ok"),
        (Path("rel-path.txt"), b"path-ok"),
        (b"rel-bytes.txt", b"bytes-ok"),
        (str(worker_a / "abs-str.txt"), b"abs-ok"),
    ):
        fd = os.open(rel_target, os.O_CREAT | os.O_WRONLY | os.O_TRUNC, 0o600)
        try:
            os.write(fd, payload)
        finally:
            os.close(fd)
        rfd = os.open(rel_target, os.O_RDONLY)
        try:
            assert os.read(rfd, 64) == payload
        finally:
            os.close(rfd)
finally:
    os.close(outside_fd)
    os.close(workers_parent_fd)
print("RAW_OPEN_ZERO_PERM_OK")
"""
            proc_zero = subprocess.run(
                [sys.executable, "-c", code_zero], capture_output=True, text=True, check=False
            )
            self.assertEqual(proc_zero.returncode, 0, proc_zero.stderr)
            self.assertIn("RAW_OPEN_ZERO_PERM_OK", proc_zero.stdout)
            self.assertFalse((outside_dir / "escaped.txt").exists())

            # Case 2: turboism.file.write worker bypassing _guarded_os_open to tamper with read-only roots
            code_fw = f"""
import importlib.util
import os
from pathlib import Path

precaptured_open = os.open

spec = importlib.util.spec_from_file_location("_rt", {str(RUNTIME_PATH)!r})
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)

worker_a = Path({str(worker_a)!r})
plugin_dir = Path({str(plugin_dir)!r})
vendor_dir = Path({str(vendor_dir)!r})
sdk_dir = Path({str(sdk_dir)!r})
os.chdir(worker_a)

rt._install_runtime_sandbox(
    "enforced",
    (worker_a,),
    "audit-hook-only",
    fail_closed=False,
    worker_perms=frozenset({{rt._PERM_FILE_WRITE}}),
    read_only_roots=(sdk_dir, plugin_dir, vendor_dir),
)

def assert_blocked(label, fn):
    try:
        fn()
    except PermissionError:
        return
    raise AssertionError(f"Expected PermissionError for {{label}}")

plugin_fd = os.open(str(plugin_dir), os.O_RDONLY)
vendor_fd = os.open(str(vendor_dir), os.O_RDONLY)
sdk_fd = os.open(str(sdk_dir), os.O_RDONLY)
try:
    assert_blocked(
        "raw_open overwrite plugin.json via dir_fd",
        lambda: precaptured_open("plugin.json", os.O_WRONLY | os.O_TRUNC, dir_fd=plugin_fd),
    )
    assert_blocked(
        "raw_open overwrite main.py via dir_fd",
        lambda: precaptured_open("main.py", os.O_WRONLY | os.O_TRUNC, dir_fd=plugin_fd),
    )
    assert_blocked(
        "raw_open overwrite vendor/dep.py via dir_fd",
        lambda: precaptured_open("dep.py", os.O_WRONLY | os.O_TRUNC, dir_fd=vendor_fd),
    )
    assert_blocked(
        "raw_open overwrite sdk/_runtime.py via dir_fd",
        lambda: precaptured_open("_runtime.py", os.O_WRONLY | os.O_TRUNC, dir_fd=sdk_fd),
    )

    # Legitimate relative-path os.open write inside workspace must still work with turboism.file.write
    fd = os.open("fw-rel.txt", os.O_CREAT | os.O_WRONLY | os.O_TRUNC, 0o600)
    try:
        os.write(fd, b"fw-ok")
    finally:
        os.close(fd)
    assert (worker_a / "fw-rel.txt").read_bytes() == b"fw-ok"
finally:
    os.close(plugin_fd)
    os.close(vendor_fd)
    os.close(sdk_fd)
print("RAW_OPEN_FILE_WRITE_OK")
"""
            proc_fw = subprocess.run(
                [sys.executable, "-c", code_fw], capture_output=True, text=True, check=False
            )
            self.assertEqual(proc_fw.returncode, 0, proc_fw.stderr)
            self.assertIn("RAW_OPEN_FILE_WRITE_OK", proc_fw.stdout)
            self.assertEqual(manifest.read_text(encoding="utf-8"), '{"id":"my-plugin"}')
            self.assertEqual(main_py.read_text(encoding="utf-8"), "def init(ctx): pass\n")
            self.assertEqual(vendor_dep.read_text(encoding="utf-8"), "DEP = 1\n")
            self.assertEqual(sdk_file.read_text(encoding="utf-8"), "# sdk\n")


if __name__ == "__main__":
    unittest.main()
