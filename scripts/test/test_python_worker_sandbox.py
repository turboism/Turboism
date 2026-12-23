#!/usr/bin/env python3
"""Unit tests for cross-platform OS confinement and audit-hook hardening in _runtime.py."""
from __future__ import annotations

import ctypes
import importlib.util
import io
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
    def __init__(self, *, abi: int = 4, fail_prctl: bool = False, fail_restrict: bool = False) -> None:
        self.abi = abi
        self.fail_prctl = fail_prctl
        self.fail_restrict = fail_restrict
        self.calls: list[tuple[str, tuple[object, ...]]] = []
        self.ruleset_attrs: list[tuple[int, int, int]] = []
        self.path_rules: list[tuple[int, int, int]] = []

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
            self.ruleset_attrs.append((attr_obj.handled_access_fs, attr_obj.handled_access_net, size))
            self.calls.append(("landlock_create_ruleset", (size, flags)))
            return 42
        if num == 445:  # landlock_add_rule
            ruleset_fd, rule_type, attr_ptr, _flags = args
            attr_obj = attr_ptr._obj
            self.path_rules.append(
                (
                    ruleset_fd.value,
                    attr_obj.parent_fd,
                    attr_obj.allowed_access,
                )
            )
            self.calls.append(("landlock_add_rule", (ruleset_fd.value, rule_type.value, attr_obj.parent_fd)))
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


class _FakeKernel32:
    def __init__(
        self,
        *,
        create_handle: int = 0x1234,
        set_ok: int = 1,
        assign_ok: int = 1,
    ) -> None:
        self.create_handle = create_handle
        self.set_ok = set_ok
        self.assign_ok = assign_ok
        self.calls: list[str] = []
        self.closed_handles: list[int] = []
        self.limit_flags: int | None = None
        self.active_process_limit: int | None = None
        self.info_class: int | None = None

    def CreateJobObjectW(self, _attrs, _name):
        self.calls.append("CreateJobObjectW")
        return self.create_handle

    def SetInformationJobObject(self, handle, info_class, info_ptr, _info_len):
        self.calls.append("SetInformationJobObject")
        assert handle == self.create_handle
        self.info_class = info_class
        info_obj = info_ptr._obj
        self.limit_flags = info_obj.BasicLimitInformation.LimitFlags
        self.active_process_limit = info_obj.BasicLimitInformation.ActiveProcessLimit
        return self.set_ok

    def GetCurrentProcess(self):
        self.calls.append("GetCurrentProcess")
        return 0xFFFF

    def AssignProcessToJobObject(self, handle, proc):
        self.calls.append("AssignProcessToJobObject")
        assert handle == self.create_handle
        assert proc == 0xFFFF
        return self.assign_ok

    def CloseHandle(self, handle):
        self.calls.append("CloseHandle")
        self.closed_handles.append(handle)
        return 1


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
        rule_paths = [opened[parent_fd].replace("\\", "/") for (_rs, parent_fd, _acc) in libc.path_rules]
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

    def test_windows_job_object_restricts_child_processes_by_default(self) -> None:
        k32 = _FakeKernel32()
        handle = self.rt._apply_windows_job_object(frozenset(), kernel32=k32)
        self.assertEqual(handle, 0x1234)
        self.assertEqual(self.rt._WINDOWS_JOB_HANDLE, 0x1234)
        self.assertEqual(
            k32.calls,
            ["CreateJobObjectW", "SetInformationJobObject", "GetCurrentProcess", "AssignProcessToJobObject"],
        )
        self.assertEqual(k32.info_class, self.rt._JOB_OBJECT_EXTENDED_LIMIT_INFORMATION_CLASS)
        self.assertEqual(
            k32.limit_flags,
            self.rt._JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE | self.rt._JOB_OBJECT_LIMIT_ACTIVE_PROCESS,
        )
        self.assertEqual(k32.active_process_limit, 1)
        self.assertEqual(k32.closed_handles, [])

    def test_windows_job_object_omits_active_process_limit_when_process_run_declared(self) -> None:
        k32 = _FakeKernel32()
        self.rt._apply_windows_job_object(frozenset({self.rt._PERM_PROCESS_RUN}), kernel32=k32)
        self.assertEqual(k32.limit_flags, self.rt._JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE)
        self.assertEqual(k32.active_process_limit, 0)

    def test_windows_job_object_failures_close_handle_and_raise(self) -> None:
        k32_create_fail = _FakeKernel32(create_handle=0)
        with self.assertRaises(OSError):
            self.rt._apply_windows_job_object(frozenset(), kernel32=k32_create_fail)

        k32_set_fail = _FakeKernel32(set_ok=0)
        with self.assertRaises(OSError):
            self.rt._apply_windows_job_object(frozenset(), kernel32=k32_set_fail)
        self.assertEqual(k32_set_fail.closed_handles, [0x1234])

        k32_assign_fail = _FakeKernel32(assign_ok=0)
        with self.assertRaises(OSError):
            self.rt._apply_windows_job_object(frozenset(), kernel32=k32_assign_fail)
        self.assertEqual(k32_assign_fail.closed_handles, [0x1234])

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
        proc = subprocess.run([sys.executable, "-c", code], capture_output=True, text=True, check=False)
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
        proc = subprocess.run([sys.executable, "-c", code], capture_output=True, text=True, check=False)
        self.assertEqual(proc.returncode, 0, proc.stderr)
        self.assertIn("CTYPES_AND_CANCEL_OK", proc.stdout)

    def test_live_linux_landlock_blocks_raw_os_open_outside_allowed_roots_when_kernel_supports_it(self) -> None:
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
            proc = subprocess.run([sys.executable, "-c", code], capture_output=True, text=True, check=False)
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertIn("LIVE_LANDLOCK_OK", proc.stdout)


if __name__ == "__main__":
    unittest.main()
