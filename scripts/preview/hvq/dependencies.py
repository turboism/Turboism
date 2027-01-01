"""Snapshot dependency inventory, runtime hashing, and reviewed protocol checks."""

from __future__ import annotations

import json
import os
import re
import shutil
import stat
import sys
from pathlib import Path
from typing import Any

from reviewed_host_artifacts import compact, load

from .common import QueueError, digest_json
from .common import sha256_file as file_digest

INPUT_FLAGS = frozenset(
    "--bundle-root --agent --home-config --fixture-local --fixture-host --fixture-remote "
    "--remote-pre-launch --remote-post-launch --remote-pre-cleanup".split()
)
COMPOSITE_FLAGS = frozenset(
    {"--plugin", "--aux-agent", "--home-file", "--home-dir", "--client-script"}
)
BOOLEAN_FLAGS = frozenset(
    "--require-fixture-unchanged --keep-prefix --require-assertions "
    "--remote-pre-launch-background --remote-pre-launch-args-only --focus-editor-window".split()
)
VALUE_FLAGS = frozenset(
    {
        "--name",
        "--version",
        "--fixture-sha256",
        "--fixture-name",
        "--result-marker",
        "--result-file",
        "--result-pass-line",
        "--result-fail-line",
        "--ready-marker",
        "--failure-marker",
        "--trigger",
        "--jvm-option",
        "--windows-env",
        "--linux-env",
        "--cubism-java",
        "--cubism-java-console-marker",
        "--run-label",
        "--agent-timeout",
        "--agent-host-class",
        "--ready-timeout",
        "--result-timeout",
        "--exit-timeout",
        "--poll-seconds",
        "--golden-prefix",
        "--host-root",
        "--remote-root",
        "--display",
        "--proton-wrapper",
        "--proton-runner",
        "--graphics-device",
        "--local-evidence-dir",
        "--transport",
        "--remote-pre-launch-arg",
        "--aux-agent-before-main",
        "--client-python",
        "--editor-window-niri",
        "--editor-window-python",
    }
)

# Job-local Linux launch environment: only reviewed Mesa/Proton debug names may
# be snapshotted into a prepared job. The snapshotted Runner re-validates the
# same whitelist at execution; this check stops a hand-edited request earlier.
LINUX_ENV_NAME = re.compile(
    r"^(?:mesa_glthread|GALLIUM_HUD|GALLIUM_HUD_PERIOD|MESA_[A-Z0-9_]{1,48})$"
)
LINUX_ENV_VALUE = re.compile(r"^[A-Za-z0-9._:,=+/-]{1,200}$")

# Reviewed pre-launch hook inventory: hook file name -> (protocol flags the
# invocation must carry, error description). Each entry is an explicit review of
# that one hook; the queue still snapshots the hook file and digests its closure.
REVIEWED_PRE_LAUNCH_HOOKS = {
    # Self-contained stdlib-only task-clone configuration writer. NMT must be
    # initialized by the old Java launcher, not injected via JAVA_TOOL_OPTIONS.
    "stage-direct-nmt-launcher.py": (
        frozenset(
            {
                "--require-fixture-unchanged",
                "--plugin",
                "-XX:+DisableAttachMechanism",
                "-Dturboism.validation.atlasImageShadow.resourceObservation=true",
                "-Dturboism.validation.observerFree.optIn=T099_NMT_HEAP_PAGES_DIAGNOSTIC_V1",
            }
        ),
        "direct NMT launcher hook requires its reviewed controlled diagnostic protocol",
    ),
    "fps-resize-driver.sh": (
        frozenset({"--remote-pre-launch-background", "--remote-pre-launch-args-only"}),
        "FPS hook requires its reviewed background/args-only protocol",
    ),
    # The language is passed as the hook's trailing argument; without it the
    # hook fails closed, so the flag is part of the reviewed protocol.
    "host-locale-environment-language-hook.sh": (
        frozenset({"--remote-pre-launch-arg"}),
        "host-locale environment-language hook requires its language argument",
    ),
    # 025 external-edit probe: appends a .psd -> notepad.exe open verb to the
    # task-scoped cloned prefix's system.reg only; takes no extra flags.
    "external-psd-edit-psd-association-pre-launch.sh": (
        frozenset(),
        "external-psd-edit association hook needs no extra flags",
    ),
    # The restart-phase hook copies restart-state/ into state/ and rebinds
    # stagedJar inside pending.json; the staged plugin-management state must
    # arrive as a declared --home-dir input, so the flag is part of the
    # reviewed protocol.
    "plugin-management-restart-remote-pre-launch.sh": (
        frozenset({"--home-dir"}),
        "plugin-management restart hook requires the staged state via --home-dir",
    ),
    # Read-only native history pointer collector; the task-id argument lets the
    # hook bind its evidence file to the queue task identity.
    "history-pointer-observer.py": (
        frozenset({"--remote-pre-launch-background", "--remote-pre-launch-args-only", "--task-id"}),
        "pointer hook requires its reviewed background/args-only task-id protocol",
    ),
}

# Standard-library-only Linux /proc reader. No checkout-relative imports, subprocesses,
# signals, or external data dependencies; writes one exclusive task evidence report.
EXTERNAL_PSD_RSS_HOOK = Path("validation/external-psd-edit-host-probe/rss.py")


def require_external_psd_rss_protocol(argv: list[str]) -> None:
    """Require external psd rss protocol."""
    options: dict[str, str] = {}
    jvm: dict[str, str] = {}
    index = 0
    while index < len(argv):
        flag = argv[index]
        index += 1
        if flag in BOOLEAN_FLAGS:
            options[flag] = "true"
            continue
        if flag not in INPUT_FLAGS | COMPOSITE_FLAGS | VALUE_FLAGS or index >= len(argv):
            raise QueueError("invalid RSS hook runner protocol")
        value = argv[index]
        index += 1
        options[flag] = value
        if flag == "--jvm-option" and value.startswith("-D"):
            key, _, setting = value[2:].partition("=")
            jvm[key] = setting
    expected = {"phase": "pipeline", "contentProfile": "f1", "cycles": "10", "performance": "1"}
    if (
        options.get("--name") != "external-psd-edit-pipeline"
        or options.get("--version") != "5302"
        or options.get("--result-file")
        != "state/dev.turboism.validation.externalpsd/external-psd-edit-result.properties"
        or any(
            jvm.get("turboism.validation.externalpsd." + key) != value
            for key, value in expected.items()
        )
        or any(
            flag in options
            for flag in (
                "--trigger",
                "--remote-pre-launch-arg",
                "--remote-pre-launch-background",
                "--remote-pre-launch-args-only",
            )
        )
    ):
        raise QueueError(
            "RSS hook requires the reviewed synchronous F1 ten-cycle pipeline protocol"
        )


def runtime_digest(root: Path) -> str:
    """Fingerprint installed runtime trees without copying or following links."""
    if (
        not root.is_absolute()
        or ".." in root.parts
        or any(p.is_symlink() for p in (root, *root.parents))
    ):
        raise QueueError("host runtime must be an absolute non-symlink path")
    if root.is_file():
        before = root.stat()
        result = file_digest(root)
        after = root.stat()
        if (
            before.st_dev,
            before.st_ino,
            before.st_size,
            before.st_mtime_ns,
            before.st_ctime_ns,
        ) != (after.st_dev, after.st_ino, after.st_size, after.st_mtime_ns, after.st_ctime_ns):
            raise QueueError("host runtime changed while hashing")
        return result
    if not root.is_dir():
        raise QueueError("host runtime dependency must be an existing file or directory")
    entries: dict[str, Any] = {}
    observed = []

    def scan_error(failure: OSError) -> None:
        """Scan error."""
        raise QueueError("cannot inspect complete host runtime directory") from failure

    for directory, dirs, files in os.walk(root, followlinks=False, onerror=scan_error):
        for path in [Path(directory), *(Path(directory) / name for name in sorted(dirs + files))]:
            relative = path.relative_to(root).as_posix()
            if relative in entries:
                continue
            before = path.lstat()
            observed.append((path, before))
            mode = stat.S_IMODE(before.st_mode)
            if stat.S_ISLNK(before.st_mode):
                try:
                    target = path.resolve(strict=True)
                except (OSError, RuntimeError) as failure:
                    raise QueueError("host runtime contains an unresolved symlink") from failure
                if not target.is_relative_to(root):
                    raise QueueError("host runtime symlink escapes its runtime directory")
                entries[relative] = ["symlink", mode, os.readlink(path)]
            elif stat.S_ISDIR(before.st_mode):
                entries[relative] = ["directory", mode]
            elif stat.S_ISREG(before.st_mode):
                entries[relative] = ["file", mode, file_digest(path)]
            else:
                raise QueueError("host runtime contains a special file")
    for path, before in observed:
        after = path.lstat()
        if (
            before.st_dev,
            before.st_ino,
            before.st_mode,
            before.st_size,
            before.st_mtime_ns,
            before.st_ctime_ns,
        ) != (
            after.st_dev,
            after.st_ino,
            after.st_mode,
            after.st_size,
            after.st_mtime_ns,
            after.st_ctime_ns,
        ):
            raise QueueError("host runtime changed while hashing")
    return digest_json(entries)


def tree_inventory(root: Path) -> dict[str, str]:
    """Handle tree inventory for root."""
    if root.is_symlink():
        raise QueueError("snapshot source may not be a symlink")
    if root.is_file():
        return {".": file_digest(root)}
    if not root.is_dir():
        raise QueueError(f"missing snapshot input: {root}")
    entries: dict[str, str] = {}
    for path in sorted(root.rglob("*")):
        if path.is_symlink():
            raise QueueError(f"snapshot input contains symlink: {path}")
        if path.is_file():
            entries[path.relative_to(root).as_posix()] = file_digest(path)
        elif path.is_dir():
            entries[path.relative_to(root).as_posix() + "/"] = "directory"
        else:
            raise QueueError("snapshot input contains a special file")
    return entries


def copy_verified(source: Path, destination: Path) -> None:
    """Copy verified."""
    source = source.absolute()
    if any(part.is_symlink() for part in (source, *source.parents)):
        raise QueueError("snapshot path must not traverse symlinks")
    before = tree_inventory(source)
    destination.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    if source.is_dir():
        shutil.copytree(source, destination)
    else:
        shutil.copyfile(source, destination)
        destination.chmod(source.stat().st_mode & 0o700)
    if before != tree_inventory(source) or before != tree_inventory(destination):
        raise QueueError("input changed while preparing snapshot")
    for path in [destination] if destination.is_file() else destination.rglob("*"):
        if path.is_file():
            with path.open("rb") as stream:
                os.fsync(stream.fileno())


def memory_observer_dependency(
    argv: list[str], source_root: Path, task_spec: str
) -> dict[str, str] | None:
    """One reviewed closure, not a general custom-hook registration mechanism."""
    options: dict[str, list[str]] = {}
    index = 0
    while index < len(argv):
        flag = argv[index]
        if flag in BOOLEAN_FLAGS:
            options.setdefault(flag, []).append("")
            index += 1
        elif flag in INPUT_FLAGS | COMPOSITE_FLAGS | VALUE_FLAGS and index + 1 < len(argv):
            options.setdefault(flag, []).append(argv[index + 1])
            index += 2
        else:
            raise QueueError(f"unsupported normalized runner option: {flag}")
    hook = str(source_root / "scripts/test/start-task-memory-observer.sh")
    if hook not in options.get("--remote-pre-launch", []):
        return None
    required = {
        "--remote-pre-launch": [hook],
        "--name": ["native-resource"],
        "--version": ["5302"],
        "--remote-pre-launch-background": [""],
    }
    if task_spec != "native-resource:5302" or any(
        options.get(key) != value for key, value in required.items()
    ):
        raise QueueError("memory observer requires its reviewed task/background protocol")
    if any(
        key in options
        for key in (
            "--remote-pre-launch-args-only",
            "--remote-post-launch",
            "--remote-pre-cleanup",
            "--client-script",
            "--home-dir",
        )
    ):
        raise QueueError("memory observer closure cannot include extra hooks or shadow directories")
    helpers = ("measure-task-memory.py", "host_memory_identity.py", "host_resource_counters.py")
    expected = {
        str(source_root / "scripts/test" / name) + ":validation/" + name for name in helpers
    }
    # host_memory_identity.py resolves the reviewed jar digest through these two staged siblings.
    reviewed_reader = source_root / "scripts/preview/reviewed_host_artifacts.py"
    reviewed_source = source_root / "compatibility/cubism/reviewed-releases.json"
    expected |= {
        f"{reviewed_reader}:validation/{reviewed_reader.name}",
        f"{reviewed_source}:validation/{reviewed_source.name}",
    }
    supplied = options.get("--home-file", [])
    if len(supplied) != len(expected) or set(supplied) != expected:
        raise QueueError("memory observer requires exact unshadowed helper dependency inventory")
    interpreter = Path(sys.executable).resolve(strict=True)
    if (
        options.get("--remote-pre-launch-arg") != [str(interpreter)]
        or not interpreter.is_file()
        or not os.access(interpreter, os.X_OK)
    ):
        raise QueueError("memory observer requires the preparing Python interpreter")
    return {
        "option": "memory-observer-python",
        "path": str(interpreter),
        "sha256": runtime_digest(interpreter),
    }


def mcp_client_dependency(
    argv: list[str], source_root: Path, task_spec: str
) -> dict[str, str] | None:
    """Admit only the reviewed MCP stdlib client, never arbitrary client scripts."""
    options: dict[str, list[str]] = {}
    index = 0
    while index < len(argv):
        flag = argv[index]
        if flag in BOOLEAN_FLAGS:
            options.setdefault(flag, []).append("")
            index += 1
        elif flag in INPUT_FLAGS | COMPOSITE_FLAGS | VALUE_FLAGS and index + 1 < len(argv):
            options.setdefault(flag, []).append(argv[index + 1])
            index += 2
        else:
            raise QueueError(f"unsupported normalized runner option: {flag}")
    if not task_spec.startswith("mcp:") and options.get("--name") != ["mcp"]:
        # Another task family; its own reviewer decides whether its client is
        # admitted. A client flag with no claiming reviewer is still rejected
        # downstream in _capture.
        return None
    versions = options.get("--version", [])
    if (
        options.get("--name") != ["mcp"]
        or len(versions) != 1
        or versions[0] not in {compact(v) for v in load()}
        or task_spec
        not in {
            "direct-runner",
            "mcp:" + versions[0],
            "mcp:" + versions[0] + "@standard",
            "mcp:" + versions[0] + "@free-fixture",
            "mcp:" + versions[0] + "@inspect",
            "mcp:" + versions[0] + "@head-edit",
            "mcp:" + versions[0] + "@head-save",
            "mcp:" + versions[0] + "@head-qa",
            "mcp:" + versions[0] + "@native-observe",
            "mcp:" + versions[0] + "@native-edit",
        }
    ):
        raise QueueError(
            "custom client requires reviewed dependency inventory for the exact MCP task"
        )
    for suffix, property_name in (
        ("native-observe", "nativeObservation"),
        ("native-edit", "nativeEditing"),
    ):
        native_flag = "-Dturboism.validation." + property_name + "="
        if not task_spec.endswith("@" + suffix) and any(
            v.startswith(native_flag) for v in options.get("--jvm-option", [])
        ):
            raise QueueError("native workload requires its exact registered variant")
        if task_spec.endswith("@" + suffix):
            required = {native_flag + "true", "-Dturboism.validation.readOnlyInspection=true"}
            jvm = options.get("--jvm-option", [])
            allowed = required | {
                "-Dturboism.validation.exitOnComplete=true",
                "-Dturboism.validation.fixture={FIXTURE}",
            }
            if (
                versions != ["5303"]
                or any(jvm.count(v) != 1 for v in required)
                or any(v.startswith("-Dturboism.validation.") and v not in allowed for v in jvm)
            ):
                raise QueueError("native workload requires exact 5303 isolated mode")
            native_observation_dependencies(options)
            manifest = json.loads(
                (Path(options["--bundle-root"][0]) / "native-observe/runtime.json").read_text()
            )
            if (manifest.get("workflow") == "keyform-edit") != (suffix == "native-edit"):
                raise QueueError("native runtime workflow does not match task variant")
    if task_spec.endswith("@inspect"):
        inspection_flag = "-Dturboism.validation.readOnlyInspection="
        jvm = options.get("--jvm-option", [])
        if [option for option in jvm if option.startswith(inspection_flag)] != [
            inspection_flag + "true"
        ]:
            raise QueueError("inspection variant requires exact unshadowed read-only mode")
        allowed_validation = {
            inspection_flag + "true",
            "-Dturboism.validation.exitOnComplete=true",
            "-Dturboism.validation.fixture={FIXTURE}",
        }
        if any(
            option.startswith("-Dturboism.validation.") and option not in allowed_validation
            for option in jvm
        ):
            raise QueueError("inspection variant cannot include other validation workloads")
    if task_spec.endswith(("@head-edit", "@head-save", "@head-qa")):
        if versions != ["5303"]:
            raise QueueError("head-edit variant requires exact reviewed 5303 host")
        flag = "-Dturboism.validation." + (
            {"head-save": "headPersistence=", "head-qa": "headPoseQA="}.get(
                task_spec.rsplit("@", 1)[-1], "headEditing="
            )
        )
        jvm = options.get("--jvm-option", [])
        if [option for option in jvm if option.startswith(flag)] != [flag + "true"]:
            raise QueueError("head-edit variant requires exact unshadowed head editing mode")
        allowed = {
            flag + "true",
            "-Dturboism.validation.exitOnComplete=true",
            "-Dturboism.validation.fixture={FIXTURE}",
        }
        if any(
            option.startswith("-Dturboism.validation.") and option not in allowed for option in jvm
        ):
            raise QueueError("head-edit variant cannot include other validation workloads")
    if task_spec.endswith("@free-fixture"):
        required_jvm = {
            "-Dturboism.validation.startFree=true",
            "-Dturboism.validation.freeFixture=true",
            "-Dturboism.optimization.mesaGlThread=false",
        }
        jvm = options.get("--jvm-option", [])
        if any(
            [option for option in jvm if option.startswith(value.split("=", 1)[0] + "=")] != [value]
            for value in required_jvm
        ) or options.get("--linux-env") != ["mesa_glthread=false"]:
            raise QueueError(
                "FREE fixture variant requires exact SDK preparation and render configuration"
            )
    client = source_root / "scripts/preview/mcp-host-validation-client.py"
    expected = {
        "--client-script": [str(client) + ":mcp-host-validation-client.py"],
        "--result-file": ["state/mcp-host-validation.properties"],
        "--require-fixture-unchanged": [""],
    }
    if any(options.get(flag) != values for flag, values in expected.items()):
        raise QueueError(
            "MCP client requires exact unshadowed dependency inventory and result protocol"
        )
    if any(
        flag in options
        for flag in (
            "--remote-pre-launch",
            "--remote-post-launch",
            "--remote-pre-cleanup",
            "--remote-pre-launch-background",
            "--remote-pre-launch-args-only",
            "--focus-editor-window",
        )
    ):
        raise QueueError(
            "MCP client dependency inventory cannot include extra hooks or desktop focus control"
        )
    interpreter = Path(sys.executable).resolve(strict=True)
    if (
        options.get("--client-python") != [str(interpreter)]
        or not interpreter.is_file()
        or not os.access(interpreter, os.X_OK)
    ):
        raise QueueError("MCP client requires the preparing Python interpreter")
    return {
        "option": "mcp-client-python",
        "path": str(interpreter),
        "sha256": runtime_digest(interpreter),
    }


def native_observation_dependencies(options: dict[str, list[str]]) -> list[dict[str, str]]:
    """Closed native integration probes; pin installed code, never copy CLI credentials."""
    bundles = options.get("--bundle-root", [])
    if len(bundles) != 1:
        raise QueueError("native observer requires one explicit bundle")
    root = Path(bundles[0]) / "native-observe"
    expected = {
        str(root / name) + ":native-observe/" + name for name in ("probe.jar", "runtime.json")
    }
    if (
        len(options.get("--home-file", [])) != 2
        or set(options["--home-file"]) != expected
        or "--home-dir" in options
        or "--home-config" in options
    ):
        raise QueueError("native observer requires exact helper/runtime inventory")
    try:
        manifest = json.loads((root / "runtime.json").read_text())
        if manifest.get("schemaVersion") in {3, 4}:
            fields = {
                "schemaVersion",
                "harness",
                "javaExecutable",
                "nodeExecutable",
                "codexReleaseRoot",
                "codexEntrypoint",
                "codexVersion",
                "model",
            }
            if manifest.get("schemaVersion") == 4:
                fields.add("workflow")
            if (
                set(manifest) != fields
                or (
                    manifest.get("schemaVersion") == 4
                    and manifest.get("workflow") != "keyform-edit"
                )
                or manifest["harness"] != "codex"
                or manifest["codexVersion"] != "0.159.2"
                or manifest["model"] != "gpt-6.1-sol"
            ):
                raise ValueError()
            release = Path.home() / ".local/lib/node_modules/@openai/codex"
            installed = shutil.which("codex")
            entry = release / "bin/codex.js"
            if (
                not installed
                or Path(installed).resolve(strict=True) != entry
                or manifest["codexReleaseRoot"] != str(release)
                or manifest["codexEntrypoint"] != str(entry)
                or not entry.is_file()
            ):
                raise ValueError()
            for key, executable in [("javaExecutable", "java"), ("nodeExecutable", "node")]:
                installed_runtime = shutil.which(executable)
                if (
                    not installed_runtime
                    or Path(manifest[key]) != Path(installed_runtime).resolve(strict=True)
                    or not Path(manifest[key]).is_file()
                    or not os.access(manifest[key], os.X_OK)
                ):
                    raise ValueError()
            return [
                {
                    "option": "native-observer-" + key,
                    "path": manifest[key],
                    "sha256": runtime_digest(Path(manifest[key])),
                }
                for key in (
                    "javaExecutable",
                    "nodeExecutable",
                    "codexEntrypoint",
                    "codexReleaseRoot",
                )
            ]
        if manifest.get("schemaVersion") == 2:
            if (
                set(manifest)
                != {
                    "schemaVersion",
                    "harness",
                    "javaExecutable",
                    "claudeReleaseRoot",
                    "claudeExecutable",
                    "claudeVersion",
                }
                or manifest["harness"] != "claude"
                or manifest["claudeVersion"] != "2.1.284"
            ):
                raise ValueError()
            release = Path.home() / ".local/lib/node_modules/@anthropic-ai/claude-code"
            installed = shutil.which("claude")
            entry = release / "bin/claude.exe"
            java = shutil.which("java")
            if (
                not installed
                or not java
                or Path(manifest["claudeReleaseRoot"]) != release
                or Path(installed).resolve(strict=True) != entry
                or manifest["claudeExecutable"] != str(entry)
                or not entry.is_file()
                or not os.access(entry, os.X_OK)
                or Path(manifest["javaExecutable"]) != Path(java).resolve(strict=True)
            ):
                raise ValueError()
            return [
                {
                    "option": "native-observer-" + key,
                    "path": manifest[key],
                    "sha256": runtime_digest(Path(manifest[key])),
                }
                for key in ("javaExecutable", "claudeExecutable", "claudeReleaseRoot")
            ]
        if (
            set(manifest)
            != {
                "schemaVersion",
                "javaExecutable",
                "nodeExecutable",
                "piReleaseRoot",
                "piEntrypoint",
                "piVersion",
                "excludedVisionProviders",
            }
            or manifest["schemaVersion"] != 1
            or manifest["piVersion"] != "1.2.0"
        ):
            raise ValueError()
        excluded = manifest["excludedVisionProviders"]
        if (
            not isinstance(excluded, list)
            or len(excluded) > 8
            or any(
                not isinstance(v, str) or not re.fullmatch(r"[a-zA-Z0-9_-]{1,80}", v)
                for v in excluded
            )
            or len(set(excluded)) != len(excluded)
        ):
            raise ValueError()
        release = Path(manifest["piReleaseRoot"])
        if release != Path.home() / ".pi/agent/install/releases/1.2.0":
            raise ValueError()
        entry = release / "node_modules/@earendil-works/pi-coding-agent/dist/bundle/cli.js"
        if manifest["piEntrypoint"] != str(entry) or not entry.is_file():
            raise ValueError()
        dependencies = []
        for key in ("javaExecutable", "nodeExecutable", "piReleaseRoot"):
            path = Path(manifest[key])
            if key != "piReleaseRoot":
                installed = shutil.which("java" if key == "javaExecutable" else "node")
                if (
                    not installed
                    or path != Path(installed).resolve(strict=True)
                    or not path.is_file()
                    or not os.access(path, os.X_OK)
                ):
                    raise ValueError()
            dependencies.append(
                {
                    "option": "native-observer-" + key,
                    "path": str(path),
                    "sha256": runtime_digest(path),
                }
            )
        return dependencies
    except (OSError, ValueError, TypeError, KeyError) as failure:
        raise QueueError("invalid native observer runtime manifest") from failure


def edit_protocol_client_dependency(
    argv: list[str], source_root: Path, task_spec: str
) -> dict[str, str] | None:
    """Admit only the reviewed edit-protocol stdlib WebSocket client."""
    options: dict[str, list[str]] = {}
    index = 0
    while index < len(argv):
        flag = argv[index]
        if flag in BOOLEAN_FLAGS:
            options.setdefault(flag, []).append("")
            index += 1
        elif flag in INPUT_FLAGS | COMPOSITE_FLAGS | VALUE_FLAGS and index + 1 < len(argv):
            options.setdefault(flag, []).append(argv[index + 1])
            index += 2
        else:
            raise QueueError(f"unsupported normalized runner option: {flag}")
    if not task_spec.startswith("edit-protocol:") and options.get("--name") != ["edit-protocol"]:
        return None
    versions = options.get("--version", [])
    if (
        options.get("--name") != ["edit-protocol"]
        or len(versions) != 1
        or versions[0] not in {compact(v) for v in load()}
        or task_spec
        not in {
            "direct-runner",
            "edit-protocol:" + versions[0],
            "edit-protocol:" + versions[0] + "@standard",
            "edit-protocol:" + versions[0] + "@assisted",
        }
    ):
        raise QueueError(
            "custom client requires reviewed dependency inventory for the exact edit-protocol task"
        )
    if task_spec.endswith("@assisted"):
        aux = options.get("--aux-agent", [])
        jvm = options.get("--jvm-option", [])
        required_jvm = {
            "-Dturboism.validation.startupAssistance=true",
            "-Dturboism.optimization.mesaGlThread=false",
        }
        if (
            len(aux) != 1
            or not aux[0].endswith(":native-startup-assistance-agent.jar")
            or any(
                [option for option in jvm if option.startswith(value.split("=", 1)[0] + "=")]
                != [value]
                for value in required_jvm
            )
            or options.get("--linux-env") != ["mesa_glthread=false"]
        ):
            raise QueueError("assisted variant requires the exact startup-assistance inventory")
    client = (
        source_root
        / "validation/protocol-edit-compat-host-probe"
        / "client/protocol_edit_host_probe.py"
    )
    expected = {
        "--client-script": [str(client) + ":protocol-edit-host-probe.py"],
        "--result-file": ["state/edit-protocol-host-validation-result.properties"],
        "--require-fixture-unchanged": [""],
    }
    if any(options.get(flag) != values for flag, values in expected.items()):
        raise QueueError(
            "edit-protocol client requires exact unshadowed dependency inventory and result protocol"
        )
    if any(
        flag in options
        for flag in (
            "--remote-pre-launch",
            "--remote-post-launch",
            "--remote-pre-cleanup",
            "--remote-pre-launch-background",
            "--remote-pre-launch-args-only",
            "--focus-editor-window",
        )
    ):
        raise QueueError(
            "edit-protocol client dependency inventory cannot include extra hooks or desktop focus control"
        )
    interpreter = Path(sys.executable).resolve(strict=True)
    if (
        options.get("--client-python") != [str(interpreter)]
        or not interpreter.is_file()
        or not os.access(interpreter, os.X_OK)
    ):
        raise QueueError("edit-protocol client requires the preparing Python interpreter")
    return {
        "option": "edit-protocol-client-python",
        "path": str(interpreter),
        "sha256": runtime_digest(interpreter),
    }


def task_resources(task_spec: str) -> list[str] | None:
    """Declared resource names for a catalogue task spec; None when the spec is
    not a catalogue task (fail-closed serial scheduling)."""
    name = task_spec.split(":", 1)[0].split("@", 1)[0]
    tasks_file = Path(__file__).resolve().parent.parent / "host-validation-tasks.json"
    if not tasks_file.is_file():
        tasks_file = Path(__file__).resolve().parent / "host-validation-tasks.json"
    try:
        data = json.loads(tasks_file.read_text(encoding="utf-8"))
        resources = data["tasks"][name]["resources"]
    except (OSError, ValueError, KeyError, TypeError):
        return None
    if not isinstance(resources, dict) or not all(type(key) is str for key in resources):
        return None
    return sorted(resources)
