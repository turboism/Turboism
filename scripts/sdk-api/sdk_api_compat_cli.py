#!/usr/bin/env python3
"""CLI for automated Java and Python SDK API backward-compatibility verification.

Subcommands:
  dump-python           Extract the canonical public Python SDK API surface JSON from a generated
                        ``turboism/`` package directory.
  verify-python-current Verify that the generated Python SDK API surface matches the committed
                        ``sdk/api-contracts/python-current.json`` snapshot exactly.
  check                 Verify that the current public Java and Python SDK surfaces remain backward
                        compatible with the latest published release tag, an optional git base ref
                        (e.g. PR base SHA via ``--base-ref`` or ``TURBOISM_SDK_API_BASE_REF``), and
                        committed API snapshots.
"""

from __future__ import annotations

import argparse
import difflib
import itertools
import json
import os
import subprocess
import sys
from pathlib import Path
from typing import Any

SCRIPT_DIR = Path(__file__).resolve().parent
SCRIPTS_ROOT = SCRIPT_DIR.parent
REPO_ROOT = SCRIPTS_ROOT.parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))
if str(SCRIPTS_ROOT) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_ROOT))

from sdk_api_compat_bridge import (
    PYTHON_BRIDGE_CONTRACT_REL,
    PYTHON_GATEWAY_SESSION_REL,
    PYTHON_HOST_MANAGER_REL,
    PYTHON_MSGPACK_CODEC_REL,
    BridgeContractError,
    check_bridge_wire_compatibility,
    load_bridge_contract,
    load_java_package_sources,
    load_python_runtime_sources,
    parse_bridge_contract,
    validate_bridge_wire_contract,
)
from sdk_api_compat_java import (
    CompatibilityViolation,
    CompatPolicy,
    CompatPolicyError,
    RetirementManifest,
    RetirementManifestError,
    check_java_compatibility,
    find_unhit_compat_policy_exceptions,
    format_violations,
    load_compat_policy,
    load_retirement_manifest,
    load_reviewed_cubism_versions,
    parse_java_surface,
    validate_compat_policy,
    validate_compat_policy_ratchet,
    validate_retirement_manifest,
)
from sdk_api_compat_python import (
    check_python_compatibility,
    extract_python_module_from_source,
    extract_python_package_surface,
    serialize_python_surface,
    validate_python_compat_policy,
)
from sdk_api_since import STABLE_RANK, TAG, rank_of, version_key
from turboism_dev.versions import FRAMEWORK_VERSION_RE, framework_version

JAVA_SURFACE_REL = "sdk/api-contracts/current.txt"
JAVA_RETIREMENTS_REL = "sdk/api-contracts/retirements.json"
JAVA_COMPAT_POLICY_REL = "sdk/api-contracts/compat-policy.json"
CUBISM_REVIEWED_RELEASES_REL = "compatibility/cubism/reviewed-releases.json"
PYTHON_SURFACE_REL = "sdk/api-contracts/python-current.json"
PYTHON_RUNTIME_REL = "scripts/python_sdk_template/_runtime.py"
BASE_REF_ENV = "TURBOISM_SDK_API_BASE_REF"


def _normalize_base_ref(raw: str | None) -> str | None:
    cleaned = (raw or "").strip()
    if not cleaned:
        return None
    if len(cleaned) >= 40 and set(cleaned) == {"0"}:
        return None
    return cleaned


def _current_framework_version(repo_root: Path) -> str | None:
    if not (repo_root / "gradle/common-java.gradle.kts").is_file():
        return None
    try:
        return framework_version(repo_root)
    except Exception:
        return None


def _git_show(repo_root: Path, ref: str, rel_path: str) -> str | None:
    result = subprocess.run(
        ["git", "show", f"{ref}:{rel_path}"],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        return None
    return result.stdout


def _release_tag_inventory(repo_root: Path) -> tuple[str | None, str | None, list[str]]:
    """Return ``(latest_stable_tag, latest_prerelease_tag, all_tags_descending)``."""
    result = subprocess.run(
        ["git", "tag", "-l", "v*"],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        return None, None, []
    parsed: list[tuple[tuple[int, ...], int, str]] = []
    for tag in result.stdout.split():
        match = TAG.match(tag)
        if not match:
            continue
        parsed.append((version_key(match.group(1)), rank_of(match), tag))
    if not parsed:
        return None, None, []
    parsed.sort(key=lambda item: (item[0], item[1]))
    latest_stable = next((tag for _ver, rank, tag in reversed(parsed) if rank == STABLE_RANK), None)
    latest_prerelease = next(
        (tag for _ver, rank, tag in reversed(parsed) if rank < STABLE_RANK), None
    )
    ordered_desc = [tag for _ver, _rank, tag in reversed(parsed)]
    return latest_stable, latest_prerelease, ordered_desc


COMPAT_GATE_REL = "scripts/sdk-api/sdk_api_compat_cli.py"


def _git_has_file(repo_root: Path, ref: str, rel_path: str) -> bool:
    result = subprocess.run(
        ["git", "cat-file", "-e", f"{ref}:{rel_path}"],
        cwd=repo_root,
        capture_output=True,
        text=True,
        check=False,
    )
    return result.returncode == 0


def _git_framework_version(repo_root: Path, ref: str) -> str | None:
    content = _git_show(repo_root, ref, "gradle/common-java.gradle.kts")
    if not content:
        return None
    match = FRAMEWORK_VERSION_RE.search(content)
    return match.group(1) if match else None


def _tag_semver(tag: str) -> str | None:
    match = TAG.match(tag)
    return match.group(1) if match else None


def _resolve_java_baselines(
    repo_root: Path,
    java_snapshot: Path | None,
    base_ref: str | None,
    use_git: bool,
    current_version: str | None = None,
) -> list[tuple[str, str, str | None]]:
    baselines: list[tuple[str, str, str | None]] = []
    seen_texts: set[str] = set()

    def _add(label: str, text: str | None, version: str | None) -> None:
        if text and text not in seen_texts:
            seen_texts.add(text)
            baselines.append((label, text, version))

    if use_git:
        latest_stable, latest_prerelease, ordered_desc = _release_tag_inventory(repo_root)
        candidate_tags: list[str] = []
        if latest_stable:
            include_stable = (
                latest_prerelease is None
                or ordered_desc.index(latest_stable) < ordered_desc.index(latest_prerelease)
                or _git_has_file(repo_root, latest_stable, COMPAT_GATE_REL)
            )
            if include_stable:
                candidate_tags.append(latest_stable)
        if latest_prerelease and latest_prerelease not in candidate_tags:
            candidate_tags.append(latest_prerelease)
        for tag in candidate_tags:
            _add(
                f"release tag {tag} ({JAVA_SURFACE_REL})",
                _git_show(repo_root, tag, JAVA_SURFACE_REL),
                _tag_semver(tag),
            )
        if base_ref:
            _add(
                f"base ref {base_ref} ({JAVA_SURFACE_REL})",
                _git_show(repo_root, base_ref, JAVA_SURFACE_REL),
                _git_framework_version(repo_root, base_ref),
            )

    if java_snapshot is not None and java_snapshot.is_file():
        _add(
            f"snapshot {java_snapshot.name}",
            java_snapshot.read_text(encoding="utf-8"),
            current_version,
        )

    return baselines


def _resolve_python_baselines(
    repo_root: Path,
    python_snapshot: Path | None,
    base_ref: str | None,
    use_git: bool,
) -> list[tuple[str, dict[str, Any]]]:
    baselines: list[tuple[str, dict[str, Any]]] = []
    seen_payloads: set[str] = set()

    def _add_surface(label: str, surface: dict[str, Any] | None) -> None:
        if surface is None:
            return
        canonical = serialize_python_surface(surface)
        if canonical not in seen_payloads:
            seen_payloads.add(canonical)
            baselines.append((label, surface))

    def _add_json(label: str, raw: str | None) -> bool:
        if not raw:
            return False
        _add_surface(label, json.loads(raw))
        return True

    def _add_runtime_py(label: str, raw: str | None) -> None:
        if not raw:
            return
        _add_surface(label, extract_python_module_from_source("turboism._runtime", raw))

    if use_git:
        latest_stable, latest_prerelease, ordered_desc = _release_tag_inventory(repo_root)
        candidate_tags: list[str] = []
        for tag in (latest_stable, latest_prerelease):
            if tag and tag not in candidate_tags:
                candidate_tags.append(tag)
        has_full_tag_snapshot = False
        for tag in candidate_tags:
            tag_py_json = _git_show(repo_root, tag, PYTHON_SURFACE_REL)
            if _add_json(f"release tag {tag} ({PYTHON_SURFACE_REL})", tag_py_json):
                has_full_tag_snapshot = True
            else:
                _add_runtime_py(
                    f"release tag {tag} ({PYTHON_RUNTIME_REL})",
                    _git_show(repo_root, tag, PYTHON_RUNTIME_REL),
                )
        if not has_full_tag_snapshot:
            for tag in ordered_desc:
                if tag in candidate_tags:
                    continue
                tag_py_json = _git_show(repo_root, tag, PYTHON_SURFACE_REL)
                if _add_json(f"release tag {tag} ({PYTHON_SURFACE_REL})", tag_py_json):
                    break
        if base_ref:
            base_py_json = _git_show(repo_root, base_ref, PYTHON_SURFACE_REL)
            if not _add_json(f"base ref {base_ref} ({PYTHON_SURFACE_REL})", base_py_json):
                _add_runtime_py(
                    f"base ref {base_ref} ({PYTHON_RUNTIME_REL})",
                    _git_show(repo_root, base_ref, PYTHON_RUNTIME_REL),
                )

    if python_snapshot is not None and python_snapshot.is_file():
        _add_json(f"snapshot {python_snapshot.name}", python_snapshot.read_text(encoding="utf-8"))

    return baselines


def _resolve_bridge_baselines(
    repo_root: Path,
    base_ref: str | None,
    use_git: bool,
) -> list[tuple[str, dict[str, Any]]]:
    baselines: list[tuple[str, dict[str, Any]]] = []
    seen_payloads: set[str] = set()

    def _add_json(label: str, raw: str | None) -> None:
        if not raw:
            return
        parsed = parse_bridge_contract(raw)
        canonical = json.dumps(parsed, sort_keys=True)
        if canonical not in seen_payloads:
            seen_payloads.add(canonical)
            baselines.append((label, parsed))

    if use_git:
        latest_stable, latest_prerelease, ordered_desc = _release_tag_inventory(repo_root)
        candidate_tags: list[str] = []
        for tag in (latest_stable, latest_prerelease):
            if tag and tag not in candidate_tags:
                candidate_tags.append(tag)
        found_tag_snapshot = False
        for tag in candidate_tags:
            raw = _git_show(repo_root, tag, PYTHON_BRIDGE_CONTRACT_REL)
            if raw:
                _add_json(f"release tag {tag} ({PYTHON_BRIDGE_CONTRACT_REL})", raw)
                found_tag_snapshot = True
        if not found_tag_snapshot:
            for tag in ordered_desc:
                if tag in candidate_tags:
                    continue
                raw = _git_show(repo_root, tag, PYTHON_BRIDGE_CONTRACT_REL)
                if raw:
                    _add_json(f"release tag {tag} ({PYTHON_BRIDGE_CONTRACT_REL})", raw)
                    break
        if base_ref:
            _add_json(
                f"base ref {base_ref} ({PYTHON_BRIDGE_CONTRACT_REL})",
                _git_show(repo_root, base_ref, PYTHON_BRIDGE_CONTRACT_REL),
            )

    return baselines


def cmd_dump_python(args: argparse.Namespace) -> int:
    """Handle the ``dump-python`` subcommand by serializing the Python SDK surface."""
    surface = extract_python_package_surface(args.python_sdk_dir)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(serialize_python_surface(surface), encoding="utf-8")
    mod_count = len(surface["modules"])
    cls_count = sum(len(m["classes"]) for m in surface["modules"].values())
    print(
        f"Wrote Python SDK API surface to {args.output}: {mod_count} modules, {cls_count} classes."
    )
    return 0


def _python_surface_diff(expected: str, actual: str, current_label: str) -> str:
    diff = difflib.unified_diff(
        expected.splitlines(keepends=True),
        actual.splitlines(keepends=True),
        fromfile=current_label,
        tofile="generated-python-sdk",
        n=2,
    )
    lines = list(itertools.islice(diff, 61))
    detail = "".join(lines[:60])
    if len(lines) > 60:
        detail += "\n(diff truncated; run ./gradlew updatePythonSdkApiCurrent and inspect git diff for full changes)\n"
    return detail


def cmd_verify_python_current(args: argparse.Namespace) -> int:
    """Handle ``verify-python-current`` by diffing the generated surface against ``python-current.json``."""
    actual = serialize_python_surface(extract_python_package_surface(args.python_sdk_dir))
    if not args.current.is_file():
        print(
            f"Python SDK API current snapshot not found: {args.current}\n"
            "Generate it with ./gradlew updatePythonSdkApiCurrent and review the diff.",
            file=sys.stderr,
        )
        return 1
    expected = args.current.read_text(encoding="utf-8")
    if expected != actual:
        print(
            f"public Python SDK surface differs from {PYTHON_SURFACE_REL}\n"
            + _python_surface_diff(expected, actual, PYTHON_SURFACE_REL)
            + "\nRefresh with ./gradlew updatePythonSdkApiCurrent and review the diff.",
            file=sys.stderr,
        )
        return 1
    print(f"Python SDK API current surface matches {PYTHON_SURFACE_REL}")
    return 0


def _load_check_compat_policy(
    args: argparse.Namespace,
    repo_root: Path,
    use_git: bool,
    all_failures: list[tuple[str, list[CompatibilityViolation]]],
) -> CompatPolicy:
    compat_policy = CompatPolicy()
    if args.java_current is None and args.python_sdk_dir is None:
        return compat_policy
    policy_path: Path | None = args.compat_policy
    if policy_path is None and use_git:
        default_policy = repo_root / JAVA_COMPAT_POLICY_REL
        if default_policy.is_file():
            policy_path = default_policy
    if policy_path is not None:
        try:
            compat_policy = load_compat_policy(policy_path)
        except CompatPolicyError as exc:
            all_failures.append(
                (
                    f"SDK compatibility policy ({policy_path.name})",
                    [
                        CompatibilityViolation(
                            surface="java",
                            code="JAVA_COMPAT_POLICY_INVALID",
                            symbol=str(policy_path),
                            message=str(exc),
                            remediation=(
                                f"Fix the schema or entries in {JAVA_COMPAT_POLICY_REL} "
                                "(valid schema_version, unique symbols, required rationale)."
                            ),
                        )
                    ],
                )
            )
    return compat_policy


def _run_java_compat_checks(
    args: argparse.Namespace,
    repo_root: Path,
    base_ref: str | None,
    use_git: bool,
    current_version: str | None,
    compat_policy: CompatPolicy,
    all_failures: list[tuple[str, list[CompatibilityViolation]]],
    checked_baselines: list[str],
) -> bool:
    retirements = RetirementManifest()
    manifest_path: Path | None = args.retirements_manifest
    if manifest_path is None:
        default_manifest = repo_root / JAVA_RETIREMENTS_REL
        if default_manifest.is_file():
            manifest_path = default_manifest
    if manifest_path is not None:
        try:
            retirements = load_retirement_manifest(manifest_path)
        except RetirementManifestError as exc:
            all_failures.append(
                (
                    f"Java SDK retirement manifest ({manifest_path.name})",
                    [
                        CompatibilityViolation(
                            surface="java",
                            code="JAVA_RETIREMENT_MANIFEST_INVALID",
                            symbol=str(manifest_path),
                            message=str(exc),
                            remediation=(
                                f"Fix the schema or entries in {JAVA_RETIREMENTS_REL} "
                                "(valid schema_version, unique symbols, remove_in_major > 0)."
                            ),
                        )
                    ],
                )
            )

    reviewed_cubism_versions: tuple[str, ...] = ()
    reviewed_releases_path: Path | None = args.reviewed_releases
    if reviewed_releases_path is None:
        default_reviewed = repo_root / CUBISM_REVIEWED_RELEASES_REL
        if default_reviewed.is_file():
            reviewed_releases_path = default_reviewed
    if reviewed_releases_path is not None:
        try:
            reviewed_cubism_versions = load_reviewed_cubism_versions(reviewed_releases_path)
        except CompatPolicyError as exc:
            all_failures.append(
                (
                    f"Cubism reviewed releases ({reviewed_releases_path.name})",
                    [
                        CompatibilityViolation(
                            surface="java",
                            code="JAVA_COMPAT_POLICY_INVALID",
                            symbol=str(reviewed_releases_path),
                            message=str(exc),
                            remediation=(
                                f"Fix {CUBISM_REVIEWED_RELEASES_REL} so it conforms to "
                                "turboism.reviewed-releases/v1 with unique well-formed versions."
                            ),
                        )
                    ],
                )
            )

    current_java = parse_java_surface(args.java_current.read_text(encoding="utf-8"))
    java_baselines = _resolve_java_baselines(
        repo_root,
        args.java_snapshot,
        base_ref,
        use_git,
        current_version=current_version,
    )
    if not java_baselines:
        print(
            "SDK API compatibility check failed: no Java SDK API baseline could be resolved.",
            file=sys.stderr,
        )
        return False

    parsed_java_baselines = [
        (label, parse_java_surface(raw_text), baseline_version)
        for label, raw_text, baseline_version in java_baselines
    ]
    plugins_dir = repo_root / "plugins"
    resolved_plugins_dir = plugins_dir if plugins_dir.is_dir() else None
    manifest_violations = validate_retirement_manifest(
        retirements,
        [(surface, version) for _lbl, surface, version in parsed_java_baselines],
        current=current_java,
        current_version=current_version,
        plugins_dir=resolved_plugins_dir,
    )
    if manifest_violations:
        all_failures.append(("Java SDK retirement manifest", manifest_violations))

    policy_violations = validate_compat_policy(
        compat_policy,
        current_java,
        baselines=[surface for _lbl, surface, _version in parsed_java_baselines],
    )
    if policy_violations:
        all_failures.append(("Java SDK compatibility policy", policy_violations))

    for label, baseline_java, baseline_version in parsed_java_baselines:
        checked_baselines.append(f"java:{label}")
        violations = check_java_compatibility(
            baseline_java,
            current_java,
            current_version=current_version,
            baseline_version=baseline_version,
            retirements=retirements,
            plugins_dir=resolved_plugins_dir,
            compat_policy=compat_policy,
            reviewed_cubism_versions=reviewed_cubism_versions,
        )
        if violations:
            all_failures.append((f"Java SDK vs {label}", violations))
    return True


def _run_python_compat_checks(
    args: argparse.Namespace,
    repo_root: Path,
    base_ref: str | None,
    use_git: bool,
    current_version: str | None,
    compat_policy: CompatPolicy,
    all_failures: list[tuple[str, list[CompatibilityViolation]]],
    checked_baselines: list[str],
) -> bool:
    current_python = extract_python_package_surface(args.python_sdk_dir)
    py_policy_violations = validate_python_compat_policy(compat_policy, current_python)
    if py_policy_violations:
        all_failures.append(("Python SDK compatibility policy", py_policy_violations))
    python_baselines = _resolve_python_baselines(repo_root, args.python_snapshot, base_ref, use_git)
    if not python_baselines:
        print(
            "SDK API compatibility check failed: no Python SDK API baseline could be resolved.",
            file=sys.stderr,
        )
        return False
    for label, baseline_python in python_baselines:
        mod_count = len(baseline_python["modules"])
        cls_count = sum(len(m["classes"]) for m in baseline_python["modules"].values())
        checked_baselines.append(f"python:{label} [{mod_count} modules, {cls_count} classes]")
        violations = check_python_compatibility(
            baseline_python,
            current_python,
            current_version=current_version,
            compat_policy=compat_policy,
        )
        if violations:
            all_failures.append((f"Python SDK vs {label}", violations))
    return True


def _run_bridge_compat_checks(
    args: argparse.Namespace,
    repo_root: Path,
    base_ref: str | None,
    use_git: bool,
    all_failures: list[tuple[str, list[CompatibilityViolation]]],
    checked_baselines: list[str],
) -> None:
    bridge_contract_path: Path | None = args.bridge_contract
    if bridge_contract_path is None:
        default_bridge_contract = repo_root / PYTHON_BRIDGE_CONTRACT_REL
        if default_bridge_contract.is_file():
            bridge_contract_path = default_bridge_contract

    if bridge_contract_path is None:
        return

    try:
        current_bridge = load_bridge_contract(bridge_contract_path)
    except BridgeContractError as exc:
        all_failures.append(
            (
                f"Python-Java bridge wire contract ({bridge_contract_path.name})",
                [
                    CompatibilityViolation(
                        surface="bridge",
                        code="BRIDGE_CONTRACT_INVALID",
                        symbol=str(bridge_contract_path),
                        message=str(exc),
                        remediation=f"Fix the schema or entries in {PYTHON_BRIDGE_CONTRACT_REL}.",
                    )
                ],
            )
        )
        checked_baselines.append(f"bridge:{bridge_contract_path.name}")
        return

    checked_baselines.append(f"bridge:snapshot {bridge_contract_path.name}")
    runtime_path = repo_root / PYTHON_RUNTIME_REL
    host_manager_path = repo_root / PYTHON_HOST_MANAGER_REL
    gateway_path = repo_root / PYTHON_GATEWAY_SESSION_REL
    missing_sources = [
        str(p) for p in (runtime_path, host_manager_path, gateway_path) if not p.is_file()
    ]
    if missing_sources:
        all_failures.append(
            (
                "Python-Java bridge wire contract sources",
                [
                    CompatibilityViolation(
                        surface="bridge",
                        code="BRIDGE_CONTRACT_SOURCE_MISSING",
                        symbol=", ".join(missing_sources),
                        message=f"Missing required bridge source file(s): {', '.join(missing_sources)}.",
                        remediation="Ensure --repo-root points to the Turboism repository root.",
                    )
                ],
            )
        )
        return

    codec_path = repo_root / PYTHON_MSGPACK_CODEC_REL
    consistency_violations = validate_bridge_wire_contract(
        current_bridge,
        runtime_source=load_python_runtime_sources(runtime_path),
        host_manager_source=load_java_package_sources(host_manager_path),
        gateway_source=load_java_package_sources(gateway_path),
        codec_source=(codec_path.read_text(encoding="utf-8") if codec_path.is_file() else None),
    )
    if consistency_violations:
        all_failures.append(
            (
                f"Python-Java bridge wire contract vs {bridge_contract_path.name}",
                consistency_violations,
            )
        )
    for label, baseline_bridge in _resolve_bridge_baselines(repo_root, base_ref, use_git):
        checked_baselines.append(f"bridge:{label}")
        bridge_violations = check_bridge_wire_compatibility(baseline_bridge, current_bridge)
        if bridge_violations:
            all_failures.append((f"Python-Java bridge wire contract vs {label}", bridge_violations))


def cmd_check(args: argparse.Namespace) -> int:
    """Handle the ``check`` subcommand for Java, Python, and bridge compatibility checks."""
    repo_root = args.repo_root.resolve()
    base_ref = _normalize_base_ref(args.base_ref or os.environ.get(BASE_REF_ENV, ""))
    use_git = not args.no_git
    current_version = _current_framework_version(repo_root)

    all_failures: list[tuple[str, list[CompatibilityViolation]]] = []
    checked_baselines: list[str] = []

    compat_policy = _load_check_compat_policy(args, repo_root, use_git, all_failures)
    ratchet_violations = validate_compat_policy_ratchet(compat_policy)
    if ratchet_violations:
        all_failures.append(("SDK compatibility policy ratchet", ratchet_violations))

    tracked_policy, policy_hits = compat_policy.with_hit_tracking()
    checked_policy_categories: list[str] = []

    if args.java_current is not None:
        if not _run_java_compat_checks(
            args,
            repo_root,
            base_ref,
            use_git,
            current_version,
            tracked_policy,
            all_failures,
            checked_baselines,
        ):
            return 1
        checked_policy_categories.extend(
            ("java_narrowing_exceptions", "cubism_narrowing_exceptions")
        )

    if args.python_sdk_dir is not None:
        if not _run_python_compat_checks(
            args,
            repo_root,
            base_ref,
            use_git,
            current_version,
            tracked_policy,
            all_failures,
            checked_baselines,
        ):
            return 1
        checked_policy_categories.extend(
            (
                "python_property_promotion_exceptions",
                "python_narrowing_exceptions",
                "python_param_narrowing_exceptions",
                "python_constant_exceptions",
                "python_stub_exceptions",
            )
        )

    _run_bridge_compat_checks(args, repo_root, base_ref, use_git, all_failures, checked_baselines)

    if not checked_baselines:
        print(
            "SDK API compatibility check failed: neither --java-current nor --python-sdk-dir was supplied.",
            file=sys.stderr,
        )
        return 1

    if all_failures:
        total = sum(len(v) for _lbl, v in all_failures)
        print(
            f"SDK API compatibility check FAILED with {total} breaking change(s):", file=sys.stderr
        )
        for label, violations in all_failures:
            print(f"\n=== {label} ({len(violations)} breaking change(s)) ===", file=sys.stderr)
            print(format_violations(violations), file=sys.stderr)
        print(
            "\nTo preserve backward compatibility for third-party plugins:\n"
            "  - Keep removed/renamed Java APIs as @Deprecated delegating shims/overloads.\n"
            "  - Add 'default' implementations for new methods on existing non-sealed Java interfaces.\n"
            "  - Preserve @CubismEditor supported version ranges on existing public types/methods.\n"
            "  - Do not add new permitted subclasses to closed sealed types unless registered in sdk/api-contracts/compat-policy.json.\n"
            "  - Keep removed/renamed Python exports/callables as deprecated wrappers (warnings.warn(..., DeprecationWarning))\n"
            "    and give any newly added Python parameters default values.",
            file=sys.stderr,
        )
        return 1

    if checked_policy_categories:
        unhit_exceptions = find_unhit_compat_policy_exceptions(
            compat_policy,
            policy_hits,
            categories=checked_policy_categories,
        )
        if unhit_exceptions:
            by_cat: dict[str, list[str]] = {}
            for category, symbol in unhit_exceptions:
                by_cat.setdefault(category, []).append(symbol)
            summary_parts = [f"{cat}={len(syms)}" for cat, syms in sorted(by_cat.items())]
            print(
                f"Note: {len(unhit_exceptions)} compat-policy.json exception(s) were not hit by "
                f"any resolved baseline and may be eligible for cleanup ({', '.join(summary_parts)})."
            )
            for category, symbols in sorted(by_cat.items()):
                preview = ", ".join(symbols[:3])
                if len(symbols) > 3:
                    preview += f" (+{len(symbols) - 3} more)"
                print(f"  - {category}: {preview}")

    print(
        f"SDK API compatibility check passed ({len(checked_baselines)} baseline(s) verified: "
        + ", ".join(checked_baselines)
        + ")."
    )
    return 0


def build_parser() -> argparse.ArgumentParser:
    """Build the CLI argument parser for ``sdk_api_compat_cli``."""
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    sub = parser.add_subparsers(dest="command", required=True)

    dump_py = sub.add_parser("dump-python", help="Dump canonical Python SDK API surface JSON.")
    dump_py.add_argument(
        "--python-sdk-dir", required=True, type=Path, help="Generated turboism/ package directory"
    )
    dump_py.add_argument("--output", required=True, type=Path, help="Output JSON path")

    verify_py = sub.add_parser(
        "verify-python-current",
        help="Verify generated Python SDK API surface matches sdk/api-contracts/python-current.json.",
    )
    verify_py.add_argument(
        "--python-sdk-dir", required=True, type=Path, help="Generated turboism/ package directory"
    )
    verify_py.add_argument(
        "--current",
        required=True,
        type=Path,
        help="Committed Python snapshot (sdk/api-contracts/python-current.json)",
    )

    check = sub.add_parser("check", help="Verify Java and Python SDK backward compatibility.")
    check.add_argument(
        "--java-current",
        type=Path,
        help="Current Java canonical dump (build/reports/sdk-api/current.txt)",
    )
    check.add_argument(
        "--java-snapshot", type=Path, help="Committed Java snapshot (sdk/api-contracts/current.txt)"
    )
    check.add_argument(
        "--python-sdk-dir", type=Path, help="Generated turboism/ Python SDK package directory"
    )
    check.add_argument(
        "--python-snapshot",
        type=Path,
        help="Committed Python snapshot (sdk/api-contracts/python-current.json)",
    )
    check.add_argument(
        "--bridge-contract",
        type=Path,
        default=None,
        help="Optional Python-Java bridge wire contract JSON (defaults to <repo-root>/sdk/api-contracts/python-bridge-wire-contract.json)",
    )
    check.add_argument("--repo-root", type=Path, default=REPO_ROOT, help="Git repository root")
    check.add_argument(
        "--retirements-manifest",
        type=Path,
        default=None,
        help="Optional Java SDK retirement manifest (defaults to <repo-root>/sdk/api-contracts/retirements.json)",
    )
    check.add_argument(
        "--compat-policy",
        type=Path,
        default=None,
        help="Optional Java SDK compatibility policy JSON (defaults to <repo-root>/sdk/api-contracts/compat-policy.json)",
    )
    check.add_argument(
        "--reviewed-releases",
        type=Path,
        default=None,
        help="Optional Cubism reviewed releases JSON (defaults to <repo-root>/compatibility/cubism/reviewed-releases.json)",
    )
    check.add_argument("--base-ref", default="", help="Optional git base ref (e.g. PR base SHA)")
    check.add_argument(
        "--no-git",
        action="store_true",
        help="Disable git tag/ref baseline lookup (for isolated tests)",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    """Parse arguments and run the requested SDK API compatibility subcommand."""
    args = build_parser().parse_args(argv)
    if args.command == "dump-python":
        return cmd_dump_python(args)
    if args.command == "verify-python-current":
        return cmd_verify_python_current(args)
    if args.command == "check":
        return cmd_check(args)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
