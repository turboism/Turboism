"""Finalize exact-host evidence only after the outside supervisor proves containment empty.

The Runner's in-container result is preliminary. This module cannot release a
queue slot or signal processes; it verifies fixed inputs again, archives evidence
and returns a lifecycle record to the single queue owner.

A recovery pass additionally re-reads the result file: a `status`/`terminal` record or an
`assertion.<name>.status` record that reports `FAIL`, `BLOCKED` or `SKIPPED` fails the task.
So does a verdict assertion count of zero, a malformed count, and a result
that publishes no count at all when its task asked for `--require-assertions` (the four
host probes that record through the shared recorder); the Runner's first screen applies the
same rule, so a probe that never published counts (ACP, protocol-edit, FPS) is not failed
here for a contract it never had. The verdict count (`assertions.verdict`) decides before the
total (`assertions`), so evidence-only INFO records cannot mask a run that decided nothing.
A shared-recorder run that asserted nothing or could not exercise its contract therefore
never becomes release evidence. Legacy tasks keep their existing count-free contract.
"""

from __future__ import annotations

import re
import shutil
import subprocess
from pathlib import Path
from typing import Any

import reviewed_host_artifacts
from host_validation_queue import (
    BOOLEAN_FLAGS,
    QueueError,
    atomic_json,
    file_digest,
    runtime_digest,
    tree_inventory,
)
from hvq import hostos

# Install directory per compact build code; the jar digest comes from the single reviewed source.
_RELEASES = reviewed_host_artifacts.load_releases()
HOST_DIRECTORIES = {
    reviewed_host_artifacts.compact(r["version"]): r["hostLabel"] for r in _RELEASES
}
HOSTS = {
    reviewed_host_artifacts.compact(r["version"]): (r["hostLabel"], r["artifact"]["sha256"])
    for r in _RELEASES
}


def checked_path(path: Path) -> Path:
    """Handle checked path for path."""
    if not path.is_absolute() or ".." in path.parts:
        raise QueueError("evidence path must be absolute and confined")
    if any(parent.is_symlink() for parent in (path, *path.parents)):
        raise QueueError("evidence path traverses a symlink")
    return path


# Probe terminal records are `status=`/`terminal=`; per-assertion records are
# `assertion.<name>.status=`. Only these keys decide the verdict, so unrelated fields
# such as `collectionStatus=COMPLETE` or `skippedExamples=3` never fail a pass.
STATUS_RECORD = re.compile(r"^(?:[A-Za-z0-9_.-]*\.)?(?:status|terminal)$")
# A probe run may only pass when every recorded status is PASS. BLOCKED means the run
# could not exercise its assertions; SKIPPED means it skipped part of its contract.
BLOCKING_STATUSES = frozenset({"FAIL", "BLOCKED", "SKIPPED"})
# Assertion counters published by the shared probe recorder. `assertions.verdict` counts
# the assertions that decide the verdict; `assertions` counts every record, so it can stay
# non-zero while nothing decided the run (INFO-only diagnostics).
ASSERTION_TOTAL_COUNT_KEY = "assertions"
ASSERTION_VERDICT_COUNT_KEY = "assertions.verdict"
# Tasks whose probe records through the shared recorder pass this flag to the Runner. Only
# those tasks owe a published count; the Runner's first screen applies the same rule.
REQUIRE_ASSERTIONS_FLAG = "--require-assertions"


def result_records(lines: list[bytes]) -> list[tuple[str, str]]:
    """`key=value` records decoded from the result file, in file order."""
    records = []
    for raw in lines:
        text = raw.decode("utf-8", "replace").strip()
        key, separator, value = text.partition("=")
        if not separator:
            continue
        key, value = key.strip(), value.strip()
        if key:
            records.append((key, value))
    return records


def result_status_records(lines: list[bytes]) -> list[tuple[str, str]]:
    """Status-bearing `key=value` records, in file order."""
    return [
        (key, value) for key, value in result_records(lines) if STATUS_RECORD.match(key) and value
    ]


def result_assertion_counts(lines: list[bytes]) -> dict[str, int]:
    """Published assertion counters; a malformed value is recorded as `-1`."""
    counts: dict[str, int] = {}
    for key, value in result_records(lines):
        if key not in (ASSERTION_TOTAL_COUNT_KEY, ASSERTION_VERDICT_COUNT_KEY):
            continue
        try:
            counts[key] = int(value)
        except ValueError:
            counts[key] = -1
    return counts


def layout(descriptor: dict[str, Any], prepared_root: Path, job: dict[str, Any]) -> dict[str, Any]:
    """Handle layout for descriptor, prepared_root, job."""
    values: dict[str, list[str]] = {}
    argv = descriptor["argv"]
    index = 0
    while index < len(argv):
        flag = argv[index]
        if flag in BOOLEAN_FLAGS:
            values.setdefault(flag, []).append("true")
            index += 1
        else:
            values.setdefault(flag, []).append(
                argv[index + 1].replace("@INPUT@", str(prepared_root))
            )
            index += 2

    def one(flag: str) -> str:
        """Handle one for flag."""
        entries = values.get(flag, [])
        if len(entries) != 1:
            raise QueueError(f"expected one canonical option: {flag}")
        return entries[0]

    name, version, label = one("--name"), one("--version"), one("--run-label")
    if version not in HOSTS or any(
        not re.fullmatch(r"[A-Za-z0-9._-]+", v) or v in {".", ".."}
        for v in (name, label, job["run_id"])
    ):
        raise QueueError("invalid canonical task identity")
    task = checked_path(Path(one("--host-root")) / name / f"{version}-{label}" / job["run_id"])
    source = checked_path(
        Path(one("--fixture-host" if "--fixture-host" in values else "--fixture-local"))
    )
    explicit = values.get("--fixture-name")
    suffix = (
        "-" + explicit[0]
        if explicit
        else ("." + source.name.rsplit(".", 1)[1] if "." in source.name else "")
    )
    fixture = checked_path(task / (job["run_id"] + suffix))
    prefix = checked_path(task / "prefix")
    relative_host = Path("pfx/drive_c/Program Files") / HOSTS[version][0]
    golden = checked_path(Path(one("--golden-prefix")) / relative_host)
    cloned = checked_path(prefix / relative_host)
    jars = [(checked_path(Path(one("--agent"))), checked_path(task / "turboism-agent.jar"))]
    for flag, directory in (
        ("--plugin", task / "turboism-home/plugins"),
        ("--aux-agent", task / "agents"),
    ):
        for entry in values.get(flag, []):
            source_name, separator, destination_name = entry.partition(":")
            destination_name = destination_name if separator else Path(source_name).name
            if not re.fullmatch(r"[A-Za-z0-9._-]+", destination_name) or destination_name in {
                ".",
                "..",
            }:
                raise QueueError("invalid staged artifact name")
            jars.append(
                (checked_path(Path(source_name)), checked_path(directory / destination_name))
            )
    return {
        "task": task,
        "prefix": prefix,
        "fixture": fixture,
        "source": source,
        "golden": golden,
        "cloned": cloned,
        "jarHash": HOSTS[version][1],
        "jars": jars,
        "keepPrefix": "--keep-prefix" in values,
        "options": values,
    }


def terminal_result(paths: dict[str, Any]) -> dict[str, Any]:
    """Recheck canonical terminal/failure evidence after all contained writers exit."""
    options = paths["options"]
    home = checked_path(paths["task"] / "turboism-home")
    logs = checked_path(home / "logs/runtime")
    contents = []
    if logs.exists():
        tree_inventory(logs)
        contents = [file.read_bytes() for file in sorted(logs.rglob("*.log"))]
    failures = [
        marker
        for marker in options.get("--failure-marker", [])
        if marker and any(marker.encode() in raw for raw in contents)
    ]
    marker = options.get("--result-marker", [""])[0]
    if marker:
        passed = any(marker.encode() in raw for raw in contents)
        return {
            "mode": "marker",
            "passSeen": passed,
            "failureMarkers": failures,
            "passed": passed and not failures,
        }
    relative = Path(options.get("--result-file", [""])[0])
    if str(relative) == "." or relative.is_absolute() or ".." in relative.parts:
        raise QueueError("canonical final result file is required and must be task-relative")
    target = checked_path(home / relative)
    raw = target.read_bytes()
    # Match the Runner's exact LF/CRLF record semantics, not a substring or prefix.
    lines = [line.removesuffix(b"\r") for line in raw.split(b"\n")]
    pass_line = options.get("--result-pass-line", [""])[0]
    fail_lines = [line for line in options.get("--result-fail-line", [""]) if line]
    passed = bool(pass_line) and pass_line.encode() in lines
    failed = any(line.encode() in lines for line in fail_lines)
    # Re-derive the verdict from the status records so a run that published PASS while
    # recording a blocked, skipped or failed assertion cannot finalize as a pass.
    blocking = [
        f"{key}={value}"
        for key, value in result_status_records(lines)
        if value in BLOCKING_STATUSES
    ]
    counts = result_assertion_counts(lines)
    # The verdict count decides: an INFO-only run publishes a non-zero total but no
    # assertion that could pass, so the total must never mask it.
    count_key = (
        ASSERTION_VERDICT_COUNT_KEY
        if ASSERTION_VERDICT_COUNT_KEY in counts
        else ASSERTION_TOTAL_COUNT_KEY
        if ASSERTION_TOTAL_COUNT_KEY in counts
        else None
    )
    assertion_count = counts.get(count_key) if count_key else None
    # A task that requires assertions must publish a count (verdict preferred, total fallback),
    # matching the Runner count reader. Tasks without the flag keep the
    # Runner's first-screen rule: a published count must be positive, no count is accepted.
    missing_count = count_key is None and REQUIRE_ASSERTIONS_FLAG in options
    # A run that asserted nothing proved nothing, even when it published a pass line.
    empty_run = assertion_count is not None and assertion_count < 1
    return {
        "mode": "file",
        "path": str(target),
        "sha256": file_digest(target),
        "passSeen": passed,
        "failSeen": failed,
        "failureMarkers": failures,
        "assertionCount": assertion_count,
        "assertionCountKey": count_key,
        "blockingStatusRecords": blocking,
        "missingAssertionCount": missing_count,
        "emptyRun": empty_run,
        "passed": (
            passed
            and not failed
            and not failures
            and not blocking
            and not missing_count
            and not empty_run
        ),
    }


def finalize(
    job: dict[str, Any],
    descriptor: dict[str, Any],
    prepared_root: Path,
    directory: Path,
    preliminary: dict[str, Any] | None,
    proof: dict[str, Any],
    runner_exit: int | None,
    requested: str | None = None,
) -> dict[str, Any]:
    """Handle finalize for job, descriptor, prepared_root."""
    if descriptor.get("taskSpec") in ("official-core:5302", "official-viewer:5302"):
        # Load the frozen helper, never a mutable source-checkout implementation.
        import types

        helper_name = (
            "host_validation_official_core.py"
            if descriptor["taskSpec"] == "official-core:5302"
            else "host_validation_official_viewer.py"
        )
        helper = prepared_root / "tool/scripts/preview" / helper_name
        module = types.ModuleType("official_core_finalizer_snapshot")
        module.__file__ = str(helper)
        exec(compile(helper.read_bytes(), str(helper), "exec"), module.__dict__)
        return module.finalize(
            job, descriptor, prepared_root, directory, preliminary, proof, runner_exit, requested
        )
    identity = {
        "jobId": job["job_id"],
        "attemptId": job["attempt_id"],
        "runId": job["run_id"],
        "preparedDigest": job["digest"],
    }
    if (
        type(proof.get("schemaVersion")) is not int
        or proof["schemaVersion"] != 1
        or proof.get("cleanup") != "safe"
        or any(proof.get(key) != value for key, value in identity.items())
    ):
        raise QueueError("matching kernel containment cleanup proof is required")
    paths = layout(descriptor, prepared_root, job)
    evidence = {
        "schemaVersion": 1,
        **identity,
        "cleanup": "safe",
        "validationStatus": "UNKNOWN",
        "identityVerified": False,
        "fixtureUnchanged": False,
        "normalExit": False,
        "runnerExitCode": runner_exit,
        "containment": proof,
        "details": {},
    }
    checks: dict[str, Any] = {}
    if preliminary is not None:
        if (
            type(preliminary.get("schemaVersion")) is not int
            or preliminary["schemaVersion"] != 1
            or any(preliminary.get(k) != v for k, v in identity.items())
        ):
            raise QueueError("preliminary Runner evidence identity mismatch")
        details = preliminary.get("details")
        if not isinstance(details, dict) or details.get("cleanupOwner") != "supervisor":
            raise QueueError("Runner did not delegate final cleanup to its admitted supervisor")
        if details.get("taskDir") != str(paths["task"]):
            raise QueueError("Runner task directory does not match canonical prepared input")
        evidence["details"] = dict(details)
        evidence["normalExit"] = preliminary.get("normalExit") is True
        try:
            checks["fixtureSourceSha256"] = file_digest(paths["source"])
            checks["fixtureCopySha256"] = file_digest(paths["fixture"])
            evidence["fixtureUnchanged"] = (
                preliminary.get("fixtureUnchanged") is True
                and checks["fixtureSourceSha256"] == details.get("sourceFixtureBeforeSha256")
                and checks["fixtureCopySha256"] == details.get("fixtureBeforeSha256")
            )
            checks["goldenJarSha256"] = file_digest(paths["golden"] / "app/lib/Live2D_Cubism.jar")
            checks["clonedJarSha256"] = file_digest(paths["cloned"] / "app/lib/Live2D_Cubism.jar")
            checks["goldenBatSha256"] = file_digest(paths["golden"] / "CubismEditor5.bat")
            checks["clonedBatSha256"] = file_digest(paths["cloned"] / "CubismEditor5.bat")
            checks["stagedArtifacts"] = [
                {
                    "source": str(source),
                    "staged": str(staged),
                    "sourceSha256": file_digest(source),
                    "stagedSha256": file_digest(staged),
                }
                for source, staged in paths["jars"]
            ]
            checks["hostDependencies"] = [
                {
                    **dependency,
                    "observedSha256": runtime_digest(checked_path(Path(dependency["path"]))),
                }
                for dependency in descriptor["hostDependencies"]
            ]
            evidence["identityVerified"] = (
                preliminary.get("identityVerified") is True
                and details.get("goldenUnchanged") is True
                and checks["goldenJarSha256"] == checks["clonedJarSha256"] == paths["jarHash"]
                and checks["goldenBatSha256"] == details.get("goldenBatBeforeSha256")
                and checks["clonedBatSha256"] == details.get("clonedBatBeforeSha256")
                and all(
                    row["sourceSha256"] == row["stagedSha256"] for row in checks["stagedArtifacts"]
                )
                and all(
                    row["sha256"] == row["observedSha256"] for row in checks["hostDependencies"]
                )
            )
            checks["terminalResult"] = terminal_result(paths)
            if (
                details.get("validationComplete") is True
                and evidence["normalExit"]
                and evidence["identityVerified"]
                and evidence["fixtureUnchanged"]
                and runner_exit == 0
                and checks["terminalResult"]["passed"] is True
            ):
                evidence["validationStatus"] = "PASS"
            else:
                evidence["validationStatus"] = "FAIL"
        except OSError as failure:
            checks["error"] = str(failure)
            evidence["validationStatus"] = "FAIL"
    evidence["details"]["postContainmentChecks"] = checks
    task_evidence = checked_path(paths["task"] / "evidence")
    output = checked_path(directory / "evidence")
    output.mkdir(mode=0o700, parents=True, exist_ok=True)
    # Keep the complete preliminary evidence separate from the authoritative verdict.
    if task_evidence.is_dir():
        tree_inventory(
            task_evidence
        )  # Reject links/special files, never follow them in collection.
        shutil.copytree(task_evidence, output / "final-task", dirs_exist_ok=True)
    home = checked_path(paths["task"] / "turboism-home")
    if home.is_dir():
        archiver = prepared_root / "tool/scripts/preview/archive-cubism-host-evidence.sh"
        subprocess.run(
            [hostos.HostOs.shell(), str(archiver), str(home), str(output / "final-task")],
            check=True,
            timeout=30,
            stdin=subprocess.DEVNULL,
            capture_output=True,
        )
    state = requested or ("succeeded" if evidence["validationStatus"] == "PASS" else "failed")
    if state == "succeeded" and not paths["keepPrefix"] and paths["prefix"].exists():
        checked_path(paths["prefix"])
        if not shutil.rmtree.avoids_symlink_attacks:
            raise QueueError("safe task-prefix removal is unavailable")
        shutil.rmtree(paths["prefix"])
    evidence["details"]["prefixRetained"] = paths["prefix"].exists()
    evidence["details"]["taskOwnedCleanup"] = True
    evidence["terminalState"] = state
    evidence["finalizedBy"] = "contained-supervisor"
    atomic_json(output / "lifecycle-result.json", evidence)
    if task_evidence.is_dir():
        atomic_json(task_evidence / "lifecycle-result.json", evidence)
    return evidence
