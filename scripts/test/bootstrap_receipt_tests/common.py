"""Regression and integration tests for Windows bootstrap receipt initialization (Issue #50).

Verifies the integration of FrameworkUpdateHelper --initialize-receipt into the
first full installation and standard ZIP lifecycle, including cross-layer
consistency, real helper execution with Ed25519 signing and ACL verification,
upgraded receipt collision safety, and configurator propagation.
"""

from __future__ import annotations

import base64 as base64
import functools
import hashlib as hashlib
import json as json
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import unittest as unittest
import zipfile as zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "scripts/release"))
from turboism_release import (
    framework_update as framework_update,
)

# Every execution fixture lives in one uniquely named directory created below.
TEMP_FIXTURE_PREFIX = "turboism-bootstrap-test-"

# Generated PowerShell fixtures are written as UTF-8 **with BOM** because Windows PowerShell 5.1
# parses BOM-less scripts with the ANSI codepage and would corrupt non-ASCII (for example Chinese)
# fixture paths. The fixtures never change the console code page: [Console]::OutputEncoding is
# process-global for the whole attached console, so setting it here would leak into the shared
# console of the user and of other tests. Values that may be non-ASCII are written to explicit
# UTF-8 files instead of stdout.


def oem_codepage_encoding() -> str:
    """Console (OEM) codepage Windows PowerShell uses for host output the prologue never sees."""
    if os.name != "nt":
        return "utf-8"
    import ctypes

    return f"cp{int(ctypes.windll.kernel32.GetOEMCP())}"


def decode_console_output(raw: bytes) -> str:
    """Decode captured console bytes without ever replacing characters.

    Test fixtures emit UTF-8 once their prologue has run. Parse/host errors reported by Windows
    PowerShell itself can still arrive in the console OEM codepage, so that codepage is decoded
    strictly as well. Using errors="replace" here would hide the real assertion context.
    """
    try:
        return raw.decode("utf-8")
    except UnicodeDecodeError:
        return raw.decode(oem_codepage_encoding())


def run_console_process(
    cmd: list[str], *, timeout: int = 120, cwd: Path | None = None
) -> subprocess.CompletedProcess:
    """Run a console command and decode both streams strictly (never with errors="replace")."""
    result = subprocess.run(cmd, cwd=cwd, capture_output=True, timeout=timeout)
    return subprocess.CompletedProcess(
        result.args,
        result.returncode,
        decode_console_output(result.stdout),
        decode_console_output(result.stderr),
    )


def write_powershell_fixture(path: Path, body: str) -> None:
    """Write a generated PowerShell script as UTF-8 with BOM (no console code page changes)."""
    path.write_text(body, encoding="utf-8-sig")


def remove_tree_without_following_junctions(root: Path) -> None:
    """Delete this test's own fixture root, unlinking fixture junctions before the tree delete.

    The root must be the absolute directory this test created with tempfile.mkdtemp; anything else
    raises instead of deleting. Directory junctions are unlinked first so the intent stays explicit
    and does not depend on the runtime's shutil.rmtree junction handling; only the junction link
    itself is removed (os.rmdir on a junction never enumerates or deletes its target). A failed
    lstat/rmdir raises rather than silently continuing into a recursive delete.
    """
    root = root.resolve()
    expected_parent = Path(tempfile.gettempdir()).resolve()
    if (
        not root.is_absolute()
        or root.parent != expected_parent
        or not root.name.startswith(TEMP_FIXTURE_PREFIX)
    ):
        raise AssertionError(
            f"refusing to clean a path that is not this test's fixture root: {root}"
        )
    if not root.exists():
        return
    for current, dirnames, _filenames in os.walk(root, topdown=True):
        for name in list(dirnames):
            path = Path(current) / name
            is_reparse_point = path.lstat().st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT
            if is_reparse_point:
                os.rmdir(path)
                dirnames.remove(name)
    shutil.rmtree(root)


def resolve_verified_jdk_home() -> Path:
    """Resolve a JDK home that really contains bin/java(.exe).

    C:\\Program Files\\Common Files\\Oracle\\Java\\javapath\\java.exe is a launcher shim whose
    parents[1] is not a JDK home, so the shim path is never treated as one. Preference order:
    a verified JAVA_HOME, the java.home the resolved java reports itself, then the executable's own
    bin parent (which is correct for a real JDK java.exe).
    """
    java_binary = "java.exe" if os.name == "nt" else "java"
    candidates: list[Path] = []
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        candidates.append(Path(java_home))
    java_executable = shutil.which("java.exe") or shutil.which("java")
    if java_executable:
        try:
            probe = run_console_process(
                [java_executable, "-XshowSettings:properties", "-version"], timeout=120
            )
            match = re.search(
                r"^\s*java\.home\s*=\s*(.+?)\s*$", probe.stdout + probe.stderr, re.MULTILINE
            )
            if match:
                candidates.append(Path(match.group(1)))
        except (OSError, subprocess.SubprocessError):
            pass
        candidates.append(Path(java_executable).resolve().parent.parent)
    tried: list[str] = []
    for candidate in candidates:
        tried.append(str(candidate))
        if (candidate / "bin" / java_binary).is_file():
            return candidate
    raise AssertionError("No verified JDK home with bin/java found; tried: " + ", ".join(tried))


@functools.lru_cache(maxsize=1)
def resolve_bootstrap_receipt_test_classpath() -> str:
    """Returns the exact test runtime classpath.

    When the gating Gradle task has already exported the classpath, it passes the export file via
    TURBOISM_BOOTSTRAP_RECEIPT_TEST_CLASSPATH_FILE so this test never starts a nested, competing
    Gradle build inside the gate. Independent runs fall back to invoking the export task below.
    """
    exported_file = os.environ.get("TURBOISM_BOOTSTRAP_RECEIPT_TEST_CLASSPATH_FILE")
    if exported_file:
        path = Path(exported_file)
        if not path.is_absolute() or not path.is_file():
            raise RuntimeError(f"Bootstrap receipt classpath export is missing: {path}")
        classpath = path.read_text(encoding="utf-8").strip()
        if not classpath:
            raise RuntimeError(f"Bootstrap receipt classpath export is empty: {path}")
        return classpath

    gradlew = str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew"))
    cmd = [gradlew, ":runtime:writeBootstrapReceiptTestClasspath", "--console=plain"]
    result = run_console_process(cmd, cwd=ROOT, timeout=900)
    if result.returncode:
        raise RuntimeError(f"Gradle classpath export failed:\n{result.stdout}\n{result.stderr}")
    prefix = "BOOTSTRAP_RECEIPT_TEST_CLASSPATH: "
    exported = [
        line[len(prefix) :] for line in result.stdout.splitlines() if line.startswith(prefix)
    ]
    if len(exported) != 1:
        raise RuntimeError(f"Expected one current Gradle classpath export:\n{result.stdout}")
    path = Path(exported[0])
    if not path.is_absolute() or not path.is_file():
        raise RuntimeError(f"Gradle classpath export is missing: {path}")
    classpath = path.read_text(encoding="utf-8").strip()
    if not classpath:
        raise RuntimeError(f"Gradle classpath export is empty: {path}")
    return classpath
