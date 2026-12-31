"""Shared runtime helpers and process isolation state for Java installer verification."""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import threading
import zipfile

JAVA = "java"
PIPED_CONSOLE_TERMINAL_ARGUMENT = "-Djline.terminal=jline.UnsupportedTerminal"
MANAGED_GRAAL_INSTALL_MODES = frozenset(("full", "lite"))
TIMEOUT = 360  # generous; console installs extract ~8 MB

TASK_TMP: str | None = None
PROC_ENV: dict[str, str] | None = None
GLOBAL_LOCK = os.path.join(tempfile.gettempdir(), "iz-Turboism.tmp")
UNINSTALL_DELETE_CONFIG_PROP = "turboism.uninstall.deleteConfig"
EULA_ACKNOWLEDGEMENT_KEYS = ("independent", "license", "backup", "asIs")
ALL_BUNDLED_IDS: list[str] = []


def eula_acknowledgement_record():
    """Render the XML acknowledgement elements accepted during automated installation."""
    return "".join(
        f'<acknowledgement id="{key}" accepted="true"/>\n' for key in EULA_ACKNOWLEDGEMENT_KEYS
    )


def fail(msg):
    """Print a verification failure message to stderr and exit with status 1."""
    print(f"FAIL: {msg}", file=sys.stderr)
    sys.exit(1)


def check(name, cond, detail=""):
    """Assert a verification condition or abort with ``fail``."""
    if not cond:
        fail(f"{name} {detail}")
    print(f"  ok: {name}")


def java_cmd(extra_flags=()):
    """Base java command with the verification-owned tmpdir pinned and a
    deterministic UTF-8 console contract (R16): every captured Java
    subprocess decodes/encodes through JVM file.encoding=UTF-8 so the
    en/zh/ja console evidence is byte-deterministic on any host default
    charset (Windows cp1252, POSIX locales)."""
    # Piped verification must not read input from the attached Windows console.
    return [
        JAVA,
        f"-Djava.io.tmpdir={TASK_TMP}",
        "-Dfile.encoding=UTF-8",
        PIPED_CONSOLE_TERMINAL_ARGUMENT,
    ] + list(extra_flags)


def clear_task_lock():
    """Removes a stale IzPack lock inside OUR task tmpdir only. The lock file
    is normally deleted on JVM exit; this covers crashed previous runs and
    never touches any global path."""
    try:
        os.unlink(os.path.join(TASK_TMP, "iz-Turboism.tmp"))
    except FileNotFoundError:
        pass


def run_console(jar, answers, timeout=TIMEOUT, java_flags=()):
    """Runs `java -jar <jar> -console` with piped answers.

    stdin is deliberately kept open: the console prompts read incrementally
    and an early EOF aborts the install. Returns (exit_code, output).
    """
    cmd = java_cmd(java_flags) + ["-jar", jar, "-console"]
    proc = subprocess.Popen(
        cmd,
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        bufsize=1,
        env=PROC_ENV,
    )
    chunks = []

    def reader():
        """Drain installer console output lines into ``chunks``."""
        for line in proc.stdout:
            chunks.append(line)

    thread = threading.Thread(target=reader, daemon=True)
    thread.start()
    try:
        proc.stdin.write("\n".join(answers) + "\n")
        proc.stdin.flush()
        rc = proc.wait(timeout=timeout)
    except subprocess.TimeoutExpired:
        proc.kill()
        fail("installer timed out; output so far:\n" + "".join(chunks))
    thread.join(timeout=5)
    return rc, "".join(chunks)


def assert_utf8_contract():
    """R16: executable static assertion of the deterministic UTF-8 console
    contract — the base java command used for every captured Java subprocess
    (installer, uninstaller, relocated uninstaller, regression) pins JVM
    file.encoding=UTF-8, and all Popen captures decode with explicit
    encoding="utf-8" (strict). The live en/zh/ja locale probes therefore
    observe real UTF-8 output under any host default charset."""
    cmd = java_cmd()
    check(
        "base java command pins -Dfile.encoding=UTF-8",
        "-Dfile.encoding=UTF-8" in cmd,
        f"cmd={cmd}",
    )
    check(
        "piped verification uses the stream-backed terminal",
        PIPED_CONSOLE_TERMINAL_ARGUMENT in cmd,
        f"cmd={cmd}",
    )


def run_java_regression(regression_jar):
    """Runs the deterministic regression against the exact classes shipped in
    the installer, including v1 state compatibility, hash-guarded independent
    cleanup, exact-byte takeover restoration, and conflict preservation."""
    check("regression jar exists", os.path.isfile(regression_jar), regression_jar)
    cmd = java_cmd() + ["-cp", regression_jar, "dev.turboism.installer.ConfigMergeRegression"]
    proc = subprocess.Popen(
        cmd,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        env=PROC_ENV,
    )
    out, _ = proc.communicate(timeout=300)
    print(out, end="")
    check("java config-merge regression passed", proc.returncode == 0, f"rc={proc.returncode}")


def install_answers(
    mode, target, lang_index=0, deselect=(), payload_plugins=None, install_graal=False
):
    """Build the piped console answer sequence for an IzPack installation run."""
    answers = [str(lang_index), "1", "1"]  # language, welcome, AGPL-3.0-only license
    answers += ["1"] * len(EULA_ACKNOWLEDGEMENT_KEYS)  # all required custom acknowledgements
    answers += ["1"]  # stock EULA
    # IzPack sorts groups by id in console mode: full, lite, then thin.
    if mode == "full":
        answers += ["y"]
    elif mode == "thin":
        answers += ["n", "n", "y"]
    else:
        answers += ["n", "y"]
    answers += ["1"]  # group panel continue
    # The optional managed-Graal pack is Windows-only. It is available in
    # Full and Lite, default-unselected, and precedes plugin selection packs.
    if os.name == "nt" and mode in MANAGED_GRAAL_INSTALL_MODES:
        answers.append("y" if install_graal else "n")
    if mode in ("full", "thin"):
        for p in payload_plugins:
            answers.append("n" if p["id"] in deselect else "y")
    answers += ["1"]  # packs panel continue
    answers.append(target)
    if os.path.isdir(target):
        answers.append("y")  # overwrite warning (existing directory)
    else:
        answers.append("O")  # create-directory confirmation
    answers += ["1", "n", "1"]  # target continue, finish script, finish
    return answers


def snapshot_tree(root):
    """Captures an ordinary install subtree without following symlinks."""
    snapshot = {}
    if not os.path.lexists(root):
        return snapshot
    for current, directories, files in os.walk(root, followlinks=False):
        relative = os.path.relpath(current, root)
        snapshot[(relative, "directory")] = os.lstat(current).st_mode
        for name in sorted(directories + files):
            path = os.path.join(current, name)
            key = os.path.normpath(os.path.join(relative, name))
            if os.path.islink(path):
                snapshot[(key, "symlink")] = os.readlink(path)
            elif os.path.isfile(path):
                snapshot[(key, "file")] = (
                    os.lstat(path).st_mode,
                    hashlib.sha256(open(path, "rb").read()).hexdigest(),
                )
    return snapshot


def write_fixture_jar(path, plugin_id):
    """Synthesizes a minimal plugin JAR whose embedded plugin.json carries the
    given id (the same identity authority the installer cleanup uses)."""
    with zipfile.ZipFile(path, "w") as z:
        z.writestr(
            "META-INF/turboism/plugin.json",
            json.dumps(
                {
                    "format": "turboism.plugin.meta",
                    "schemaVersion": 3,
                    "id": plugin_id,
                    "name": "Fixture " + plugin_id,
                }
            ),
        )


# Frozen release-plugin allowlist — sole authority is packaging/release-plugins.txt.
# This exact 34-project list plus the three excluded public module names is the regression
# oracle; the id/name for every listed module comes from its committed
# plugin.json descriptor at verification time (see load_plugin_metadata), so
# production drift from the shared manifest or the source descriptors fails.
MANIFEST_EXPECTED = [
    ":plugins:acp",
    ":plugins:artmesh-mirror",
    ":plugins:atlas-bitmask-nesting",
    ":plugins:atlas-dalsoo-polygon",
    ":plugins:atlas-folder-layout",
    ":plugins:atlas-maxrects-bssf",
    ":plugins:boundingbox-warp-mirror",
    ":plugins:clipmask-viewer",
    ":plugins:command-palette",
    ":plugins:cubism-tab-filter",
    ":plugins:deformer-batch-rename",
    ":plugins:external-psd-edit",
    ":plugins:frame-animation-import",
    ":plugins:geometric-mesh-layout",
    ":plugins:history-panel",
    ":plugins:mcp",
    ":plugins:mesh-edit-mirror-axis-enhance",
    ":plugins:model-import-3d",
    ":plugins:palette-flyout",
    ":plugins:palette-label-style",
    ":plugins:parameter-batch-transfer",
    ":plugins:parameter-sync",
    ":plugins:perf-stats",
    ":plugins:physics-editor-group-batch",
    ":plugins:physics-gif-recorder",
    ":plugins:physics-runtime-parameter-monitor",
    ":plugins:project-work-time",
    ":plugins:protected-export",
    ":plugins:psd-clip-mask-import",
    ":plugins:recent-preview",
    ":plugins:recent-project-board",
    ":plugins:scene-palette-enhancer",
    ":plugins:selection-brush",
    ":plugins:texture-atlas-stats",
    ":plugins:ui-theme",
    ":plugins:warp-deformer-alt-symmetry",
    ":plugins:webdav-backup",
]
# The three public-exclusion modules: absent from the manifest and therefore
# from every release payload, pack, section, and selection surface. Their
# committed ids are read from each module's plugin.json descriptor at
# verification time, never derived from module names.
EXCLUDED_PUBLIC_MODULES = (
    "demo",
    "parameter",
    "project-inspector",
)
# Renamed algorithm identity: module/JAR atlas-maxrects-bssf carries the
# MaxRects-BSSF display name and the historical texture-atlas compatibility id.
ALGORITHM_MODULE = "atlas-maxrects-bssf"
ALGORITHM_NAME = "MaxRects-BSSF Layout Algorithm"
ALGORITHM_COMPAT_ID = "dev.turboism.plugin.texture-atlas"
# Retired fake plugin modules and their embedded ids (retirement slice):
# neither the manifest nor any payload may ever produce them again.
# dev.turboism.plugin.backup is a superseded official id, not a fake: it is
# retained here so a stale pre-rename backup.jar is denied and pruned.
RETIRED_MODULES = ("log-filter", "clip-mask", "perf-opt", "render-opt")
RETIRED_PLUGIN_IDS = [
    "dev.turboism.plugin.logfilter",
    "dev.turboism.plugin.clipmask",
    "dev.turboism.plugin.perfopt",
    "dev.turboism.plugin.renderopt",
    "dev.turboism.plugin.backup",
]
