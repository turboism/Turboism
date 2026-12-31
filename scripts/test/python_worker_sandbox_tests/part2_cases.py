from __future__ import annotations

from python_worker_sandbox_tests.common import (
    RUNTIME_PATH,
    Path,
    PythonWorkerSandboxBase,
    os,
    subprocess,
    sys,
    tempfile,
)


class PythonWorkerSandboxUnitTestPart2(PythonWorkerSandboxBase):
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
