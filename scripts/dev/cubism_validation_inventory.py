#!/usr/bin/env python3
"""Inventory the full version-validation scope without promoting static evidence to support."""

from __future__ import annotations

import argparse
import ast
import re
import subprocess
import sys
from pathlib import Path
from typing import Any

_SCRIPTS_PATH = next(
    (p for p in Path(__file__).resolve().parents if (p / "turboism_dev").is_dir()),
    None,
)
if _SCRIPTS_PATH is None:
    raise ValueError(f"no scripts/turboism_dev directory above {Path(__file__).resolve()}")
_SCRIPTS_DIR = str(_SCRIPTS_PATH)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
from turboism_dev.hashing import sha256_file as sha256
from turboism_dev.json_io import read_json, write_json
from turboism_dev.paths import repo_root

ROOT = repo_root()
sys.path.insert(0, str(ROOT / "scripts/preview"))
from host_validation_evidence import HOSTS  # noqa: E402

SHARED_RUNNER_SCRIPTS = frozenset(
    {
        "scripts/preview/run-cubism-host-validation.sh",
    }
)

UNREGISTERED_SCRIPT_CLASSIFICATIONS: dict[str, dict[str, str]] = {
    "scripts/preview/run-atlas-image-shadow-host-validation.sh": {
        "classification": "diagnostic-shadow-wrapper",
        "reason": (
            "Thin blocked T040 / T029-TLPROD shadow wrapper requiring explicit "
            "probe/agent artifacts and reviewed home configs; not an unattended "
            "catalogue task."
        ),
    },
    "scripts/preview/run-incremental-undo-host-validation.sh": {
        "classification": "specialized-probe-wrapper",
        "reason": (
            "Delegating wrapper for "
            "validation/incremental-update-host-probe/run-undo-host-validation.sh "
            "(incremental-undo companion probe to incremental-update); not a "
            "separate catalogue task."
        ),
    },
}

_BASELINE_RE = re.compile(r"^Baseline: `[^`]+`;", re.M)


def semver(code: str) -> str:
    """Handle semver for code."""
    return f"{code[0]}.{code[1]}.{code[2:]}"


def resolve_baseline_revision(root: Path = ROOT) -> str:
    """Resolve baseline revision."""
    try:
        result = subprocess.run(
            ["git", "rev-parse", "--short=9", "HEAD"],
            cwd=root,
            capture_output=True,
            text=True,
            check=False,
        )
    except OSError:
        return "unknown"
    revision = result.stdout.strip()
    return revision if result.returncode == 0 and revision else "unknown"


def reconcile_unregistered_scripts(root: Path = ROOT) -> dict[str, Any]:
    """Compare scripts/preview/run-*-host-validation.sh on disk against
    host-validation-tasks.json, excluding the shared runner and classifying
    remaining unregistered wrappers."""
    tasks = read_json(root / "scripts/preview/host-validation-tasks.json")["tasks"]
    registered = {task["command"] for task in tasks.values()}
    wrappers = sorted(
        path.relative_to(root).as_posix()
        for path in (root / "scripts/preview").glob("run-*-host-validation.sh")
    )
    unregistered_all = sorted(set(wrappers) - registered)
    excluded_shared = sorted(path for path in unregistered_all if path in SHARED_RUNNER_SCRIPTS)
    remaining = [path for path in unregistered_all if path not in SHARED_RUNNER_SCRIPTS]
    classified = [
        {"path": path, **UNREGISTERED_SCRIPT_CLASSIFICATIONS[path]}
        for path in remaining
        if path in UNREGISTERED_SCRIPT_CLASSIFICATIONS
    ]
    unclassified = [path for path in remaining if path not in UNREGISTERED_SCRIPT_CLASSIFICATIONS]
    return {
        "registeredCount": len(registered),
        "excludedSharedRunners": excluded_shared,
        "classified": classified,
        "unclassified": unclassified,
    }


def _load_task_plugin_aliases(root: Path) -> dict[str, str]:
    """Parse TASK_PLUGIN_ALIASES from scripts/compat_matrix/constants.py without importing it."""
    constants_path = root / "scripts/compat_matrix/constants.py"
    if not constants_path.is_file():
        return {}
    tree = ast.parse(constants_path.read_text(encoding="utf-8"), filename=str(constants_path))
    for node in tree.body:
        if isinstance(node, ast.Assign):
            for target in node.targets:
                if isinstance(target, ast.Name) and target.id == "TASK_PLUGIN_ALIASES":
                    value = ast.literal_eval(node.value)
                    if isinstance(value, dict):
                        return {str(k): str(v) for k, v in value.items()}
    return {}


def check_plugin_catalog_parity(root: Path = ROOT) -> list[str]:
    """Verify every first-party plugin maps to an active catalog task and existing module."""
    findings: list[str] = []
    plugins_dir = root / "plugins"
    discovered = (
        sorted(
            path.relative_to(plugins_dir).parts[0]
            for path in plugins_dir.glob("*/src/main/resources/META-INF/turboism/plugin.json")
        )
        if plugins_dir.is_dir()
        else []
    )
    discovered_set = set(discovered)

    manifest_path = root / "scripts/preview/host-validation-tasks.json"
    if not manifest_path.is_file():
        return [
            f"missing host validation task catalog: {manifest_path.relative_to(root).as_posix()}"
        ]
    tasks = read_json(manifest_path).get("tasks") or {}
    aliases = _load_task_plugin_aliases(root)

    active_plugins_with_task: set[str] = set()
    for task_name, task in sorted(tasks.items()):
        if not isinstance(task, dict):
            continue
        declared_plugin = task.get("plugin")
        alias_plugin = aliases.get(task_name)
        if declared_plugin is not None:
            if declared_plugin not in discovered_set:
                findings.append(
                    f"scripts/preview/host-validation-tasks.json: task '{task_name}' "
                    f"references missing plugin module 'plugins/{declared_plugin}'"
                )
            elif alias_plugin is not None and alias_plugin != declared_plugin:
                findings.append(
                    f"scripts/compat_matrix/constants.py: TASK_PLUGIN_ALIASES['{task_name}']="
                    f"'{alias_plugin}' disagrees with catalog plugin '{declared_plugin}'"
                )
        resolved = alias_plugin or declared_plugin
        runnable = task.get("runnable", True)
        if runnable and resolved in discovered_set:
            active_plugins_with_task.add(resolved)

    for task_name, target_plugin in sorted(aliases.items()):
        if target_plugin not in discovered_set:
            findings.append(
                f"scripts/compat_matrix/constants.py: TASK_PLUGIN_ALIASES['{task_name}'] "
                f"references missing plugin module 'plugins/{target_plugin}'"
            )

    aliased_plugins = set(aliases.values())
    for plugin in discovered:
        if plugin not in active_plugins_with_task:
            findings.append(
                f"plugins/{plugin}: first-party plugin has no active runnable task in "
                "scripts/preview/host-validation-tasks.json"
            )
        if plugin not in aliased_plugins:
            findings.append(
                f"plugins/{plugin}: first-party plugin is missing from TASK_PLUGIN_ALIASES in "
                "scripts/compat_matrix/constants.py"
            )
    return findings


def _collect_repo_metadata(
    root: Path,
) -> tuple[
    list[dict[str, Any]],
    dict[str, list[str]],
    dict[str, str],
    list[dict[str, Any]],
    list[dict[str, Any]],
    dict[str, Any],
]:
    records = []
    capabilities: dict[str, list[str]] = {}
    for path in sorted((root / "build/generated/verification").glob("*.json")):
        record = read_json(path)
        relative = path.relative_to(root).as_posix()
        records.append(
            {
                "path": relative,
                "sha256": sha256(path),
                "version": record["cubismVersion"],
                "artifact": record["artifact"],
                "capabilities": record["capabilityIds"],
            }
        )
        for capability in record["capabilityIds"]:
            capabilities.setdefault(capability, []).append(relative)

    service_source = root / "sdk/src/main/java/dev/turboism/sdk/plugin/PluginService.java"
    services = dict(
        re.findall(r"^\s+([A-Z][A-Z_]+)\((dev\.[\w.]+)\.class\)", service_source.read_text(), re.M)
    )
    plugins = []
    for path in sorted(
        (root / "plugins").glob("*/src/main/resources/META-INF/turboism/plugin.json")
    ):
        descriptor = read_json(path)
        plugins.append(
            {
                "id": descriptor["id"],
                "descriptor": path.relative_to(root).as_posix(),
                "sha256": sha256(path),
            }
        )

    tasks = read_json(root / "scripts/preview/host-validation-tasks.json")["tasks"]
    scenarios = []
    for name, task in sorted(tasks.items()):
        for variant in sorted(task.get("variants") or {"default": None}):
            scenarios.append(
                {
                    "id": f"{name}:{variant}",
                    "task": name,
                    "variant": variant,
                    "wrapper": task["command"],
                    "catalogueVersions": task["versions"],
                    "coverageMapping": "PENDING_AUDIT",
                }
            )
    reconciliation = reconcile_unregistered_scripts(root)
    return records, capabilities, services, plugins, scenarios, reconciliation


def build_repository_ledger(
    root: Path = ROOT,
    baseline_revision: str | None = None,
) -> dict[str, Any]:
    """Build the version-verification ledger from committed repository metadata
    and materialized verification records without requiring local Cubism installs."""
    records, capabilities, services, plugins, scenarios, reconciliation = _collect_repo_metadata(
        root
    )
    reviewed = read_json(root / "compatibility/cubism/reviewed-releases.json")["releases"]
    versions = []
    for release in reviewed:
        version = release["version"]
        code = version.replace(".", "")
        matched_records = [r for r in records if r["version"] == version]
        static_capabilities = sorted({c for r in matched_records for c in r["capabilities"]})
        versions.append(
            {
                "version": version,
                "code": code,
                "exactRecordCapabilities": static_capabilities,
                "capabilitiesWithoutExactRecord": sorted(
                    set(capabilities) - set(static_capabilities)
                ),
                "verifiedSupported": [],
                "verifiedUnsupported": [],
                "runtimeCapabilityAudit": "PENDING",
            }
        )
    return {
        "schemaVersion": 1,
        "baselineRevision": baseline_revision or resolve_baseline_revision(root),
        "complete": False,
        "scopeAudit": "PENDING_API_AND_SCENARIO_COVERAGE_REVIEW",
        "versions": versions,
        "capabilities": dict(sorted(capabilities.items())),
        "services": services,
        "plugins": plugins,
        "scenarios": scenarios,
        "wrappersWithoutCatalogueTask": [entry["path"] for entry in reconciliation["classified"]]
        + reconciliation["unclassified"],
        "scriptReconciliation": reconciliation,
    }


def build_inventory(install_root: Path, root: Path = ROOT) -> dict:
    """Build inventory."""
    records, capabilities, services, plugins, scenarios, reconciliation = _collect_repo_metadata(
        root
    )
    installed = {
        path.name
        for path in install_root.iterdir()
        if path.is_dir() and (path / "app/lib/Live2D_Cubism.jar").is_file()
    }
    expected_directories = {entry[0] for entry in HOSTS.values()}
    unexpected = sorted(installed - expected_directories)
    if unexpected:
        raise ValueError(f"Uncatalogued installed editors must be investigated: {unexpected}")
    versions = []
    for code, (directory, expected_sha) in sorted(HOSTS.items()):
        version = semver(code)
        editor = install_root / directory / "app/lib/Live2D_Cubism.jar"
        core = editor.with_name("Live2DCubismCore.jar")
        if not editor.is_file() or not core.is_file():
            raise ValueError(f"Missing installed Editor/Core for {version}")
        actual_sha = sha256(editor)
        if actual_sha != expected_sha:
            raise ValueError(f"Installed Editor fingerprint changed: {version}")
        core_sha = sha256(core)
        observed_core = read_json(
            root / (f"compatibility/cubism/core-api/observed/cubism-core-{version}.json")
        )["artifact"]
        if core_sha != observed_core["sha256"] or core.stat().st_size != observed_core["sizeBytes"]:
            raise ValueError(f"Installed Core fingerprint changed: {version}")
        matched_records = [r for r in records if r["version"] == version]
        static_capabilities = sorted({c for r in matched_records for c in r["capabilities"]})
        versions.append(
            {
                "version": version,
                "code": code,
                "installationDirectory": directory,
                "editor": {"sizeBytes": editor.stat().st_size, "sha256": actual_sha},
                "core": {"sizeBytes": core.stat().st_size, "sha256": core_sha},
                "exactRecordCapabilities": static_capabilities,
                "capabilitiesWithoutExactRecord": sorted(
                    set(capabilities) - set(static_capabilities)
                ),
                "verifiedSupported": [],
                "verifiedUnsupported": [],
                "runtimeCapabilityAudit": "PENDING",
            }
        )
    return {
        "schemaVersion": 1,
        "baselineRevision": resolve_baseline_revision(root),
        "complete": False,
        "scopeAudit": "PENDING_API_AND_SCENARIO_COVERAGE_REVIEW",
        "rules": [
            "Static records and service presence do not prove behavior support.",
            "Absent exact records do not prove unsupported: compatible admission must also be investigated.",
            "Catalogue version lists do not prove wrappers accept those versions.",
            "A successful narrow probe cannot promote unrelated capabilities.",
            "Unsupported requires capability-specific negative evidence, not a timeout or missing fixture.",
            "Final support decisions require exact-host assertions and authoritative supervisor cleanup evidence.",
        ],
        "versions": versions,
        "capabilities": dict(sorted(capabilities.items())),
        "services": services,
        "guaranteedContextMembers": [
            "descriptor",
            "logger",
            "paths",
            "cubism",
            "permissions",
            "eventBus",
            "actions",
            "menus",
            "uiScheduler",
            "diagnostics",
            "disposableScope",
        ],
        "plugins": plugins,
        "scenarios": scenarios,
        "wrappersWithoutCatalogueTask": [entry["path"] for entry in reconciliation["classified"]]
        + reconciliation["unclassified"],
        "scriptReconciliation": reconciliation,
        "sdkSourceFiles": sorted(
            path.relative_to(root).as_posix()
            for path in (root / "sdk/src/main/java").rglob("*.java")
        ),
        "records": records,
    }


def render_markdown(document: dict) -> str:
    """Render markdown."""
    reconciliation = document.get("scriptReconciliation") or {
        "excludedSharedRunners": [],
        "classified": [],
        "unclassified": document.get("wrappersWithoutCatalogueTask", []),
    }
    lines = [
        "# Full-Installation Version Verification Ledger (In Progress)",
        "",
        "This table is not a final support commitment. Static records, successful startup, "
        "verification-tool gaps, and unsupported capabilities are recorded separately. "
        "Every capability still needs a matching real assertion; an unverified capability "
        "must not be filled in as supported or unsupported.",
        "",
        "> Generated by `scripts/dev/cubism_validation_inventory.py --reconcile-table` from "
        "`compatibility/cubism/reviewed-releases.json`, `scripts/preview/host-validation-tasks.json`, "
        "and `scripts/preview/run-*-host-validation.sh` on disk.",
        "",
        f"Baseline: `{document['baselineRevision']}`; {len(document['versions'])} reviewed versions; "
        f"{len(document['capabilities'])} static capability identifiers; "
        f"{len(document['services'])} optional SDK services; "
        f"{len(document['plugins'])} plugins; {len(document['scenarios'])} directory test scenarios.",
        "",
        "| Version | Capabilities with an exact static record | Capabilities without an exact record | "
        "Supported capability set | Unsupported capability set | Status |",
        "| --- | ---: | ---: | --- | --- | --- |",
    ]
    for version in document["versions"]:
        lines.append(
            f"| {version['version']} | {len(version['exactRecordCapabilities'])} | "
            f"{len(version['capabilitiesWithoutExactRecord'])} | Pending item-by-item verification | "
            "Pending negative evidence | In progress |"
        )
    lines += [
        "",
        "See [inventory.json](inventory.json) for the full capability, SDK service, "
        "plugin, scenario, and installation summary. Narrow-scope host history is in the "
        "[verification records](README.md) and does not convert directly into an "
        "all-capability pass.",
        "",
        "## Unregistered Preview Script Reconciliation",
        "",
        "Generated by comparing `scripts/preview/run-*-host-validation.sh` on disk against "
        "registered task commands in `scripts/preview/host-validation-tasks.json`.",
        "",
    ]
    excluded = reconciliation.get("excludedSharedRunners") or []
    if excluded:
        lines.append("### Excluded Shared Runner")
        lines.append("")
        for path in excluded:
            lines.append(
                f"- `{path}` — shared exact-host runner invoked by task wrappers "
                "(excluded from unregistered task scripts)"
            )
        lines.append("")
    lines.append("### Classified Unregistered Wrappers")
    lines.append("")
    classified = reconciliation.get("classified") or []
    if classified:
        lines.append("| Script | Classification | Reason |")
        lines.append("| --- | --- | --- |")
        for entry in classified:
            lines.append(f"| `{entry['path']}` | `{entry['classification']}` | {entry['reason']} |")
    else:
        lines.append("- None.")
    unclassified = reconciliation.get("unclassified") or []
    lines.append("")
    lines.append("### Unclassified Scripts Requiring Triage")
    lines.append("")
    if unclassified:
        for path in unclassified:
            lines.append(f"- `{path}`")
    else:
        lines.append("- None.")
    return "\n".join(lines) + "\n"


def _normalize_for_check(markdown: str) -> str:
    return _BASELINE_RE.sub("Baseline: `<rev>`;", markdown)


def main(argv: list[str] | None = None) -> int:
    """CLI entry point for cubism_validation_inventory.py."""
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument(
        "--install-root", type=Path, help="Local Cubism installation root for full inventory"
    )
    mode.add_argument(
        "--reconcile-table",
        action="store_true",
        help="Regenerate verification-table.md from repository metadata and preview scripts on disk",
    )
    mode.add_argument(
        "--check-table",
        action="store_true",
        help="Verify verification-table.md matches generated reconciliation and has no unclassified scripts",
    )
    parser.add_argument("--output", type=Path, default=ROOT / "validation/cubism-version-matrix")
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--baseline", default=None, help="Override baseline revision string")
    args = parser.parse_args(argv)
    root = args.root.resolve()
    table_path = args.output / "verification-table.md"
    if args.install_root is not None:
        document = build_inventory(args.install_root, root=root)
        args.output.mkdir(parents=True, exist_ok=True)
        write_json(args.output / "inventory.json", document, indent=2, ensure_ascii=False)
        table_path.write_text(render_markdown(document), encoding="utf-8")
        print(
            f"Inventoried {len(document['versions'])} installed versions; runtime coverage remains pending"
        )
        return 0
    document = build_repository_ledger(root=root, baseline_revision=args.baseline)
    rendered = render_markdown(document)
    if args.reconcile_table:
        args.output.mkdir(parents=True, exist_ok=True)
        table_path.write_text(rendered, encoding="utf-8")
        reconciliation = document["scriptReconciliation"]
        print(
            f"Reconciled {table_path} ({len(document['versions'])} versions, "
            f"{len(reconciliation['classified'])} classified, "
            f"{len(reconciliation['unclassified'])} unclassified)"
        )
        return 0
    unclassified = document["scriptReconciliation"]["unclassified"]
    if unclassified:
        print(
            "verification-table reconciliation found unclassified preview scripts: "
            + ", ".join(unclassified),
            file=sys.stderr,
        )
        return 1
    parity_findings = check_plugin_catalog_parity(root)
    if parity_findings:
        for finding in parity_findings:
            print(f"plugin catalog parity failure: {finding}", file=sys.stderr)
        return 1
    if not table_path.is_file():
        print(f"missing verification table: {table_path}", file=sys.stderr)
        return 1
    actual = table_path.read_text(encoding="utf-8")
    if _normalize_for_check(actual) != _normalize_for_check(rendered):
        print(
            "verification-table.md is stale; regenerate with "
            "`python3 scripts/dev/cubism_validation_inventory.py --reconcile-table`",
            file=sys.stderr,
        )
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
