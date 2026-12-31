"""Snapshot preparation, source input isolation, hook validation, and digest verification."""

from __future__ import annotations

import errno
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path
from typing import TYPE_CHECKING, Any

from .common import (
    QUEUE_PROTOCOL,
    SCHEMA,
    HostOs,
    QueueError,
    atomic_json,
    canonical_json,
    digest_json,
    process_identity,
    stage_support_packages,
    storage_lock,
)
from .common import (
    sha256_file as file_digest,  # noqa: F401
)
from .dependencies import (
    BOOLEAN_FLAGS,
    COMPOSITE_FLAGS,
    EXTERNAL_PSD_RSS_HOOK,
    INPUT_FLAGS,
    LINUX_ENV_NAME,
    LINUX_ENV_VALUE,
    REVIEWED_PRE_LAUNCH_HOOKS,
    VALUE_FLAGS,
    copy_verified,
    edit_protocol_client_dependency,
    mcp_client_dependency,
    memory_observer_dependency,
    native_observation_dependencies,
    require_external_psd_rss_protocol,
    runtime_digest,
    task_resources,
    tree_inventory,
)

if TYPE_CHECKING:
    from .store import Store

__all__ = [
    "BOOLEAN_FLAGS",
    "COMPOSITE_FLAGS",
    "EXTERNAL_PSD_RSS_HOOK",
    "INPUT_FLAGS",
    "LINUX_ENV_NAME",
    "LINUX_ENV_VALUE",
    "REVIEWED_PRE_LAUNCH_HOOKS",
    "VALUE_FLAGS",
    "PreparedStore",
    "copy_verified",
    "edit_protocol_client_dependency",
    "mcp_client_dependency",
    "memory_observer_dependency",
    "native_observation_dependencies",
    "require_external_psd_rss_protocol",
    "runtime_digest",
    "task_resources",
    "tree_inventory",
]


def _validate_direct_nmt_hook_options(
    argv: list[str], source_root: Path, task_spec: str, description: str
) -> None:
    """Verify the reviewed synchronous direct-NMT hook protocol options."""
    options: dict[str, list[str]] = {}
    option_index = 0
    while option_index < len(argv):
        option = argv[option_index]
        if option in BOOLEAN_FLAGS:
            options.setdefault(option, []).append("")
            option_index += 1
        elif option in INPUT_FLAGS | COMPOSITE_FLAGS | VALUE_FLAGS and option_index + 1 < len(argv):
            options.setdefault(option, []).append(argv[option_index + 1])
            option_index += 2
        else:
            raise QueueError(f"unsupported normalized runner option: {option}")
    if (
        task_spec != "atlas-image-shadow:5303"
        or options.get("--name") != ["atlas-image-shadow"]
        or options.get("--version") != ["5303"]
        or options.get("--remote-pre-launch")
        != [str(source_root / "scripts/preview/stage-direct-nmt-launcher.py")]
        or (
            "--remote-pre-cleanup" in options
            and options["--remote-pre-cleanup"]
            != [str(source_root / "scripts/preview/capture-direct-nmt-launcher.py")]
        )
        or any(
            flag in options
            for flag in (
                "--remote-pre-launch-background",
                "--remote-pre-launch-args-only",
                "--remote-pre-launch-arg",
                "--remote-post-launch",
            )
        )
    ):
        raise QueueError(description)


def _validate_hook_input(
    flag: str,
    source: Path,
    argv: list[str],
    source_root: Path,
    task_spec: str,
    memory_dependency: dict[str, str] | None,
) -> None:
    """Verify that a hook input matches a reviewed dependency closure."""
    memory_hook = (
        flag == "--remote-pre-launch"
        and memory_dependency is not None
        and source == source_root / "scripts/test/start-task-memory-observer.sh"
    )
    rss_hook = flag == "--remote-post-launch" and source == source_root / EXTERNAL_PSD_RSS_HOOK
    if rss_hook:
        require_external_psd_rss_protocol(argv)
        return
    if memory_hook:
        return
    final_nmt_hook = (
        flag == "--remote-pre-cleanup"
        and source.name == "capture-direct-nmt-launcher.py"
        and source.parent == source_root / "scripts/preview"
    )
    reviewed = (
        REVIEWED_PRE_LAUNCH_HOOKS.get(
            "stage-direct-nmt-launcher.py" if final_nmt_hook else source.name
        )
        if (flag == "--remote-pre-launch" or final_nmt_hook)
        and source.parent == source_root / "scripts/preview"
        else None
    )
    if reviewed is None:
        raise QueueError("custom hook requires reviewed dependency inventory")
    required_flags, description = reviewed
    if not required_flags.issubset(argv):
        raise QueueError(description)
    if source.name == "stage-direct-nmt-launcher.py" or final_nmt_hook:
        _validate_direct_nmt_hook_options(argv, source_root, task_spec, description)


def _stage_preview_tools(stage: Path, source_root: Path) -> Path:
    """Copy canonical preview scripts, metadata, and support packages into the stage."""
    tool_dir = stage / "tool/scripts/preview"
    tool_dir.mkdir(mode=0o700, parents=True)
    for path in sorted((source_root / "scripts/preview").iterdir()):
        if path.suffix in {".sh", ".py", ".json"} and path.is_file():
            copy_verified(path, tool_dir / path.name)
    # reviewed_host_artifacts.py resolves the reviewed jar digests from this file at the same
    # relative position inside the snapshot, so the runner never restates them.
    reviewed_source = source_root / "compatibility/cubism/reviewed-releases.json"
    if reviewed_source.is_file():
        copy_verified(reviewed_source, stage / "tool" / reviewed_source.relative_to(source_root))
    corpus_source = source_root / "testing/assets/corpus.json"
    if corpus_source.is_file():
        copy_verified(corpus_source, stage / "tool" / corpus_source.relative_to(source_root))
    stage_support_packages(source_root, stage, tool_dir, copy_verified)
    for required in (
        "run-cubism-host-validation.sh",
        "host-validation-env.sh",
        "host-validation-transport.sh",
        "archive-cubism-host-evidence.sh",
        "host_validation.py",
        "host_validation_queue.py",
        "host_validation_containment.py",
        "host_validation_evidence.py",
    ):
        if not (tool_dir / required).is_file():
            raise QueueError(f"missing canonical runner/helper: {required}")
    return tool_dir


def _collect_host_dependencies(
    argv: list[str],
    task_spec: str,
    tool_dir: Path,
    base_dependencies: list[dict[str, str]],
) -> list[dict[str, str]]:
    """Collect host-side runtime dependencies required by the normalized argv."""
    host_dependencies = list(base_dependencies)
    if task_spec.endswith(("@native-observe", "@native-edit")):
        native_options: dict[str, list[str]] = {}
        index = 0
        while index < len(argv):
            flag = argv[index]
            count = 1 if flag in BOOLEAN_FLAGS else 2
            native_options.setdefault(flag, []).append("" if count == 1 else argv[index + 1])
            index += count
        host_dependencies.extend(native_observation_dependencies(native_options))
    if task_spec in ("official-viewer:5302", "official-core:5302"):
        host_dependencies.append(
            {
                "option": "private-display-server",
                "path": "/usr/bin/Xvfb",
                "sha256": runtime_digest(Path("/usr/bin/Xvfb")),
            }
        )
    if "--focus-editor-window" in argv:
        if not (tool_dir / "focus-cubism-validation-window.py").is_file():
            raise QueueError("missing canonical editor window helper")
        for flag, installed in (
            ("--editor-window-niri", shutil.which("niri")),
            ("--editor-window-python", sys.executable),
        ):
            if not installed or flag not in argv or argv.count(flag) != 1:
                raise QueueError("window helper requires exact installed dependencies")
            position = argv.index(flag)
            if position + 1 >= len(argv):
                raise QueueError("window helper dependency path is missing")
            actual = Path(argv[position + 1]).resolve()
            if actual != Path(installed).resolve() or not actual.is_file():
                raise QueueError("window helper dependency must match the preparing host")
            host_dependencies.append(
                {"option": flag, "path": str(actual), "sha256": runtime_digest(actual)}
            )
    elif "--editor-window-niri" in argv or "--editor-window-python" in argv:
        raise QueueError("window helper dependencies require --focus-editor-window")
    return host_dependencies


def _rewrite_and_stage_inputs(
    argv: list[str],
    source_root: Path,
    stage: Path,
    task_spec: str,
    host_dependencies: list[dict[str, str]],
    memory_dependency: dict[str, str] | None,
    mcp_dependency: dict[str, str] | None,
    edit_protocol_dependency: dict[str, str] | None,
) -> tuple[list[str], list[dict[str, Any]]]:
    """Validate options, copy declared inputs into the stage, and rewrite paths to @INPUT@."""
    rendered: list[str] = []
    source_inputs: list[dict[str, Any]] = []
    index = 0
    while index < len(argv):
        flag = argv[index]
        if flag in BOOLEAN_FLAGS:
            rendered.append(flag)
            index += 1
            continue
        if flag not in INPUT_FLAGS | COMPOSITE_FLAGS | VALUE_FLAGS or index + 1 >= len(argv):
            raise QueueError(f"unsupported normalized runner option: {flag}")
        value = argv[index + 1]
        index += 2
        if flag in {"--editor-window-niri", "--editor-window-python"}:
            value = next(item["path"] for item in host_dependencies if item["option"] == flag)
        if flag == "--transport" and value != "local":
            raise QueueError("only local host execution is supported")
        if flag == "--graphics-device" and value not in {"inherit", "nvidia"}:
            raise QueueError("graphics device must be inherit or nvidia")
        if flag == "--linux-env":
            name, separator, env_value = value.partition("=")
            if (
                not separator
                or not LINUX_ENV_NAME.fullmatch(name)
                or not LINUX_ENV_VALUE.fullmatch(env_value)
            ):
                raise QueueError(
                    "--linux-env entries are restricted to reviewed Mesa debug variables"
                )
        if (
            flag in ("--client-script", "--client-python")
            and mcp_dependency is None
            and edit_protocol_dependency is None
        ):
            raise QueueError("custom client requires reviewed dependency inventory")
        if flag in {"--proton-wrapper", "--proton-runner"}:
            dependency = Path(value)
            if flag == "--proton-wrapper" and not dependency.is_file():
                raise QueueError("Proton wrapper must be an existing absolute file")
            host_dependencies.append(
                {"option": flag, "path": value, "sha256": runtime_digest(dependency)}
            )
        if flag == "--local-evidence-dir":
            continue  # Each attempt owns its evidence destination, never the source checkout.
        if flag in INPUT_FLAGS | COMPOSITE_FLAGS:
            suffix = ""
            source_value = value
            if flag in COMPOSITE_FLAGS and ":" in value:
                source_value, tail = value.split(":", 1)
                suffix = ":" + tail
            source = Path(source_value)
            if not source.is_absolute():
                raise QueueError("normalized inputs must be absolute paths")
            # Only enumerated hooks have a reviewed dependency closure.
            # A script's location in scripts/preview is not an approval.
            if flag in {"--remote-pre-launch", "--remote-post-launch", "--remote-pre-cleanup"}:
                _validate_hook_input(flag, source, argv, source_root, task_spec, memory_dependency)
            relative = Path("inputs") / str(len(source_inputs)) / source.name
            copy_verified(source, stage / relative)
            if source.name in {"stage-direct-nmt-launcher.py", "capture-direct-nmt-launcher.py"}:
                helper = source.with_name("direct_nmt_launcher_common.py")
                if helper.is_file():
                    copy_verified(helper, (stage / relative).with_name(helper.name))
            source_inputs.append(
                {
                    "source": str(source),
                    "path": relative.as_posix(),
                    "inventory": tree_inventory(stage / relative),
                }
            )
            value = "@INPUT@/" + relative.as_posix() + suffix
        rendered.extend([flag, value])
    return rendered, source_inputs


def _record_source_revision(source_root: Path) -> tuple[str, str]:
    """Capture git HEAD and dirty/untracked digest for the source worktree."""
    try:
        head = subprocess.check_output(
            ["git", "rev-parse", "HEAD"], cwd=source_root, text=True
        ).strip()
        dirty = subprocess.check_output(["git", "diff", "HEAD", "--binary"], cwd=source_root)
        untracked = subprocess.check_output(
            ["git", "ls-files", "--others", "--exclude-standard", "-z"], cwd=source_root
        )
        source_state = hashlib.sha256(dirty + untracked)
        for name in untracked.split(b"\0"):
            if name:
                untracked_path = source_root / os.fsdecode(name)
                source_state.update(canonical_json(tree_inventory(untracked_path)).encode())
        return head, source_state.hexdigest()
    except subprocess.CalledProcessError as failure:
        raise QueueError("cannot record source revision") from failure


class PreparedStore:
    """Prepared store representation."""

    def __init__(self, store: Store):
        self.store = store

    def capture(
        self,
        request: dict[str, Any],
        source_root: Path,
        task_spec: str,
        *,
        resources: list[str] | None = None,
    ) -> dict[str, Any]:
        """Handle capture for request, source_root, task_spec."""
        from host_validation_retention import check_space

        if self.store.production:
            check_space(self.store.root)
        with storage_lock(self.store.root):
            return self._capture(request, source_root, task_spec, resources)

    def _validate_capture_request(
        self, request: dict[str, Any], source_root: Path, task_spec: str
    ) -> tuple[list[str], Path]:
        argv = request.get("argv")
        if request.get("schemaVersion") != SCHEMA or not isinstance(argv, list) or not argv:
            raise QueueError("invalid normalized runner request")
        if any(not isinstance(arg, str) or "\0" in arg or "@INPUT@" in arg for arg in argv):
            raise QueueError("invalid runner argument")
        # Normalized argv owns placement/defaults; ambient .env is never a dependency.
        if request.get("environment", {}) != {}:
            raise QueueError("normalized runner must express all configuration as argv")
        resolved_root = source_root.resolve(strict=True)
        core_dispatch = any(
            flag == "--name" and value == "official-core"
            for flag, value in zip(argv, argv[1:], strict=False)
        )
        if task_spec == "official-core:5302" or core_dispatch:
            if task_spec != "official-core:5302":
                raise QueueError("standalone Core dispatch requires its exact registered task")
            from host_validation_official_core import options

            options(argv)
        viewer_dispatch = any(
            flag == "--name" and value == "official-viewer"
            for flag, value in zip(argv, argv[1:], strict=False)
        )
        if task_spec == "official-viewer:5302" or viewer_dispatch:
            if task_spec != "official-viewer:5302":
                raise QueueError("official Viewer dispatch requires its exact registered task")
            from host_validation_official_viewer import options

            options(argv)
        return argv, resolved_root

    def _publish_prepared_snapshot(self, stage: Path, descriptor: dict[str, Any]) -> dict[str, Any]:
        digest = digest_json(descriptor)
        atomic_json(stage / "prepared.json", {**descriptor, "digest": digest})
        destination = self.store.root / "prepared" / digest
        try:
            os.rename(stage, destination)
        except OSError as failure:
            if failure.errno not in (errno.EEXIST, errno.ENOTEMPTY):
                raise
            self.load(digest)
        directory_fd = os.open(destination.parent, os.O_RDONLY | os.O_DIRECTORY)
        try:
            os.fsync(directory_fd)
        finally:
            os.close(directory_fd)
        for path in destination.rglob("*"):
            if path.is_file():
                path.chmod(path.stat().st_mode & 0o500)
        with self.store.transaction() as db:
            db.execute(
                """INSERT INTO retention_objects(kind,object_id,created_at,metadata)
                       VALUES('prepared',?,?,?) ON CONFLICT(kind,object_id) DO UPDATE SET
                       retired=0,created_at=excluded.created_at,metadata=excluded.metadata""",
                (
                    digest,
                    time.time(),
                    canonical_json(
                        {
                            "device": destination.stat().st_dev,
                            "inode": destination.stat().st_ino,
                        }
                    ),
                ),
            )
            db.execute(
                "DELETE FROM retention_objects WHERE kind='staging' AND object_id=?",
                (stage.name,),
            )
        retirement = self.store.root / "retention-prepared" / (digest + ".json")
        if retirement.exists():
            retirement.unlink()  # Explicit verified re-prepare revives this input.
        # TemporaryDirectory cleanup tolerates a moved directory.
        return self.load(digest)

    def _capture(
        self,
        request: dict[str, Any],
        source_root: Path,
        task_spec: str,
        resources: list[str] | None = None,
    ) -> dict[str, Any]:
        argv, source_root = self._validate_capture_request(request, source_root, task_spec)
        memory_dependency = memory_observer_dependency(argv, source_root, task_spec)
        mcp_dependency = mcp_client_dependency(argv, source_root, task_spec)
        edit_protocol_dependency = edit_protocol_client_dependency(argv, source_root, task_spec)
        if self.store.production and "--host-root" in argv:
            from host_validation_retention import check_space

            check_space(self.store.root, (Path(argv[argv.index("--host-root") + 1]),))
        with tempfile.TemporaryDirectory(dir=self.store.root / "staging") as temporary:
            stage = Path(temporary)
            with self.store.transaction() as db:
                db.execute(
                    "INSERT INTO retention_objects(kind,object_id,created_at,metadata) VALUES('staging',?,?,?)",
                    (
                        stage.name,
                        time.time(),
                        canonical_json(
                            {
                                "owner": process_identity(os.getpid()),
                                "device": stage.stat().st_dev,
                                "inode": stage.stat().st_ino,
                            }
                        ),
                    ),
                )
            tool_dir = _stage_preview_tools(stage, source_root)
            base_dependencies = [
                item
                for item in (memory_dependency, mcp_dependency, edit_protocol_dependency)
                if item is not None
            ]
            host_dependencies = _collect_host_dependencies(
                argv, task_spec, tool_dir, base_dependencies
            )
            rendered, source_inputs = _rewrite_and_stage_inputs(
                argv,
                source_root,
                stage,
                task_spec,
                host_dependencies,
                memory_dependency,
                mcp_dependency,
                edit_protocol_dependency,
            )
            head, dirty_hash = _record_source_revision(source_root)
            if resources is None:
                resources = task_resources(task_spec)
            if resources is not None:
                resources = sorted(resources)
            descriptor = {
                "schemaVersion": SCHEMA,
                "taskSpec": task_spec,
                "argv": rendered,
                "queueProtocol": QUEUE_PROTOCOL,
                "resources": resources,
                "source": {"worktree": str(source_root), "head": head, "dirtyDigest": dirty_hash},
                "sourceInputs": source_inputs,
                "hostDependencies": host_dependencies,
                "inventory": tree_inventory(stage),
            }
            return self._publish_prepared_snapshot(stage, descriptor)

    def load(self, prepared_id: str) -> dict[str, Any]:
        """Handle load for prepared_id."""
        if not re.fullmatch(r"[0-9a-f]{64}", prepared_id):
            raise QueueError("invalid prepared id")
        root = self.store.root / "prepared" / prepared_id
        try:
            descriptor = json.loads((root / "prepared.json").read_text())
        except (OSError, ValueError) as failure:
            raise QueueError("prepared input is missing or corrupt") from failure
        body = {key: value for key, value in descriptor.items() if key != "digest"}
        if descriptor.get("digest") != prepared_id or digest_json(body) != prepared_id:
            raise QueueError("prepared descriptor digest mismatch")
        actual = tree_inventory(root)
        actual.pop("prepared.json", None)
        if actual != descriptor.get("inventory"):
            raise QueueError("prepared input digest mismatch")
        return descriptor

    def command(self, prepared_id: str, evidence_dir: Path) -> list[str]:
        """Handle command for prepared_id, evidence_dir."""
        descriptor = self.load(prepared_id)
        for dependency in descriptor["hostDependencies"]:
            if runtime_digest(Path(dependency["path"])) != dependency["sha256"]:
                raise QueueError("host runtime dependency changed after preparation")
        root = self.store.root / "prepared" / prepared_id
        args = [arg.replace("@INPUT@", str(root)) for arg in descriptor["argv"]]
        return [
            HostOs.shell(),
            str(root / "tool/scripts/preview/run-cubism-host-validation.sh"),
            *args,
            "--local-evidence-dir",
            str(evidence_dir),
        ]
