#!/usr/bin/env python3
"""Plan and stage selected first-party plugin publications.

The Git-reviewed market manifest (packaging/market-plugins.json) selects
first-party plugin Gradle modules for automatic publication. This CLI owns
only selection validation and staging:

  --plan     validate the manifest and the tracked source descriptors/i18n,
             then print the machine-readable line ``selected=N``. No build
             root or output is needed; the workflow short-circuits on N=0
             before Java/Gradle/upload/secret use/dispatch.

  (default)  additionally locate exactly one built JAR per selected module
             under --build-root, verify the embedded
             ``META-INF/turboism/plugin.json`` is byte-identical to the
             tracked descriptor, verify required i18n catalogs inside the
             JAR, copy bytes to canonical ``<module>-<descriptor-version>.jar``
             names and write one canonical ``market-release.json`` sidecar,
             then atomically replace --output.

Strictness rules (fail closed):

  * entries unique and ASCII-sorted by Gradle project path;
  * only known ``:plugins:*`` modules; ``:plugins:core`` (the former core
    module, now the runtime-owned shell) and retired plugin ids are rejected;
    duplicate descriptor ids are rejected;
  * descriptor version is authoritative strict MAJOR.MINOR.PATCH;
  * schemaVersion 3 or 4 with a category and ordered non-empty tags is required;
  * schema-v4 public event exports/imports are normalized into store metadata;
  * ``cubismVersions`` is non-empty strict MAJOR.MINOR.PATCH only when the
    descriptor requires Cubism, and must be empty otherwise;
  * selected plugins need complete nonblank ``plugin.name`` and
    ``plugin.description`` in the declared en, ja, ko, zh-Hans and zh-Hant
    catalogs, matching the Cubism language matrix;
  * repository/support are explicit public HTTPS URLs;
  * trust is fixed to ``official`` and platform to ``windows-x64``: they are
    implicit and never read from the manifest.

The staging pass writes through a temporary directory and only replaces the
requested output directory after the complete batch passes; failures leave no
partial output. Output bytes and order are deterministic for the same inputs.
Descriptor semantics remain validated by the existing Gradle gates
(``validatePluginMeta`` / ``verifyFirstPartyPluginMetadata``); this script
implements only the market-selection subset. Python stdlib only.
"""

from __future__ import annotations

import argparse
import json
import os
import shutil
import sys
import tempfile
import zipfile
from pathlib import Path

_SCRIPTS_PATH = next(
    (p for p in Path(__file__).resolve().parents if (p / "turboism_dev").is_dir()),
    None,
)
if _SCRIPTS_PATH is None:
    raise ValueError(f"no scripts/turboism_dev directory above {Path(__file__).resolve()}")
_SCRIPTS_DIR = str(_SCRIPTS_PATH)
_RELEASE_DIR = str(Path(__file__).resolve().parent)
for _import_dir in (_SCRIPTS_DIR, _RELEASE_DIR):
    if _import_dir not in sys.path:
        sys.path.insert(0, _import_dir)

from turboism_dev.hashing import sha256_bytes as sha256
from turboism_release.market_release_catalog import (
    _fetch_https_bytes as _fetch_https_bytes,
)
from turboism_release.market_release_catalog import (
    _load_baseline as _load_baseline,
)
from turboism_release.market_release_catalog import (
    _normalize_release_channel as _normalize_release_channel,
)
from turboism_release.market_release_catalog import (
    _verify_ed25519_signature as _verify_ed25519_signature,
)
from turboism_release.market_release_catalog import (
    catalog_plugins as catalog_plugins,
)
from turboism_release.market_release_catalog import (
    channel_rank as channel_rank,
)
from turboism_release.market_release_catalog import (
    find_jar as find_jar,
)
from turboism_release.market_release_catalog import (
    is_channel_promotion as is_channel_promotion,
)
from turboism_release.market_release_catalog import (
    jar_artifact as jar_artifact,
)
from turboism_release.market_release_catalog import (
    jar_content_digest as jar_content_digest,
)
from turboism_release.market_release_catalog import (
    jar_matches_catalog_release as jar_matches_catalog_release,
)
from turboism_release.market_release_catalog import (
    load_catalog as load_catalog,
)
from turboism_release.market_release_catalog import (
    requires_catalog_release as requires_catalog_release,
)
from turboism_release.market_release_catalog import (
    rewrite_descriptor_version as rewrite_descriptor_version,
)
from turboism_release.market_release_catalog import (
    validate_published_dependencies as validate_published_dependencies,
)
from turboism_release.market_release_catalog import (
    verify_bundled_versions as verify_bundled_versions,
)
from turboism_release.market_release_catalog import (
    verify_descriptor_against_tracked as verify_descriptor_against_tracked,
)
from turboism_release.market_release_catalog import (
    verify_jar_reproducibility as verify_jar_reproducibility,
)
from turboism_release.market_release_io import (
    CONTAMINATED_PREFIXES as CONTAMINATED_PREFIXES,
)
from turboism_release.market_release_io import (
    CONTAMINATED_SUFFIXES as CONTAMINATED_SUFFIXES,
)
from turboism_release.market_release_io import (
    INSTALLER_NAMES as INSTALLER_NAMES,
)
from turboism_release.market_release_io import (
    INSTALLER_SCRIPT_SUFFIXES as INSTALLER_SCRIPT_SUFFIXES,
)
from turboism_release.market_release_io import (
    _convert_escapes as _convert_escapes,
)
from turboism_release.market_release_io import (
    _logical_lines as _logical_lines,
)
from turboism_release.market_release_io import (
    build_sidecar as build_sidecar,
)
from turboism_release.market_release_io import (
    canonical_json as canonical_json,
)
from turboism_release.market_release_io import (
    commit_directory as commit_directory,
)
from turboism_release.market_release_io import (
    is_contaminated_entry as is_contaminated_entry,
)
from turboism_release.market_release_io import (
    parse_java_properties as parse_java_properties,
)
from turboism_release.market_release_io import (
    rewrite_jar_version as rewrite_jar_version,
)
from turboism_release.market_release_manifest import (
    CHANNEL_PREVIEW as CHANNEL_PREVIEW,
)
from turboism_release.market_release_manifest import (
    CHANNEL_RANK as CHANNEL_RANK,
)
from turboism_release.market_release_manifest import (
    CHANNEL_STABLE as CHANNEL_STABLE,
)
from turboism_release.market_release_manifest import (
    DEFAULT_REPO_ROOT as DEFAULT_REPO_ROOT,
)
from turboism_release.market_release_manifest import (
    DESCRIPTOR_ENTRY as DESCRIPTOR_ENTRY,
)
from turboism_release.market_release_manifest import (
    MAX_JAR_BYTES as MAX_JAR_BYTES,
)
from turboism_release.market_release_manifest import (
    PRODUCTION_CATALOG_KEY_ID as PRODUCTION_CATALOG_KEY_ID,
)
from turboism_release.market_release_manifest import (
    PRODUCTION_CATALOG_PUBLIC_KEY_PEM as PRODUCTION_CATALOG_PUBLIC_KEY_PEM,
)
from turboism_release.market_release_manifest import (
    REQUIRED_KEYS as REQUIRED_KEYS,
)
from turboism_release.market_release_manifest import (
    REQUIRED_LOCALES as REQUIRED_LOCALES,
)
from turboism_release.market_release_manifest import (
    RETIRED_PLUGIN_IDS as RETIRED_PLUGIN_IDS,
)
from turboism_release.market_release_manifest import (
    SIDECAR_NAME as SIDECAR_NAME,
)
from turboism_release.market_release_manifest import (
    SOURCE_SHA as SOURCE_SHA,
)
from turboism_release.market_release_manifest import (
    STRICT_VERSION as STRICT_VERSION,
)
from turboism_release.market_release_manifest import (
    MarketError as MarketError,
)
from turboism_release.market_release_manifest import (
    _catalog_satisfies as _catalog_satisfies,
)
from turboism_release.market_release_manifest import (
    _https_url as _https_url,
)
from turboism_release.market_release_manifest import (
    _normalize_projects as _normalize_projects,
)
from turboism_release.market_release_manifest import (
    catalog_name as catalog_name,
)
from turboism_release.market_release_manifest import (
    dependency_range_contains as dependency_range_contains,
)
from turboism_release.market_release_manifest import (
    derive_descriptor as derive_descriptor,
)
from turboism_release.market_release_manifest import (
    descriptor_path as descriptor_path,
)
from turboism_release.market_release_manifest import (
    load_descriptor as load_descriptor,
)
from turboism_release.market_release_manifest import (
    load_manifest as load_manifest,
)
from turboism_release.market_release_manifest import (
    parse_strict_version as parse_strict_version,
)
from turboism_release.market_release_manifest import (
    plugin_projects as plugin_projects,
)
from turboism_release.market_release_manifest import (
    required_localizations as required_localizations,
)
from turboism_release.market_release_manifest import (
    select_publishable as select_publishable,
)
from turboism_release.market_release_manifest import (
    source_catalog_reader as source_catalog_reader,
)
from turboism_release.market_release_manifest import (
    validate_selection as validate_selection,
)
from turboism_release.market_release_manifest import (
    verify_release_roster_sync as verify_release_roster_sync,
)
from turboism_release.market_release_manifest import (
    verify_withheld_dependencies as verify_withheld_dependencies,
)
from turboism_release.market_release_policy import (
    PluginFailure,
    build_baseline_manifest,
    format_aggregated_errors,
    isolate_baseline_drift,
    prune_skipped_dependents,
    write_release_report,
)


def _evaluate_release_items(
    repo_root: Path,
    manifest_path: Path,
    build_root: Path | None,
    *,
    catalog: str | None = None,
    catalog_sig: str | None = None,
    release_channel: str | None = None,
    project: str | list[str] | tuple[str, ...] | set[str] | None = None,
    require_output: bool = False,
    output: Path | None = None,
    revision: str | None = None,
    allow_partial: bool = False,
    baseline_manifest: Path | None = None,
    base_build_root: Path | None = None,
    report_json: Path | None = None,
    stats: dict | None = None,
) -> list[dict] | None:
    channel = _normalize_release_channel(release_channel)
    if channel == "nightly":
        return None
    prepared = validate_selection(repo_root, manifest_path)
    approved = select_publishable(prepared, project)
    if not approved:
        return None
    if require_output and (revision is None or not SOURCE_SHA.match(revision)):
        raise MarketError("--source-revision must be a 40-character hex commit SHA")
    if build_root is None:
        raise MarketError("--build-root is required when the selection is non-empty")
    if require_output and output is None:
        raise MarketError("--output is required when the selection is non-empty")
    catalog_by_id: dict[str, dict] = {}
    artifact_loader = None
    if catalog is not None:
        catalog_doc, artifact_loader = load_catalog(catalog, catalog_sig)
        catalog_by_id = catalog_plugins(catalog_doc)
    baseline_by_id = _load_baseline(baseline_manifest)
    verify_withheld_dependencies(
        manifest_path, prepared, approved, catalog_by_id if catalog is not None else None
    )

    resolved_build_root = Path(os.path.abspath(build_root))
    staged_items: list[dict] = []
    published_descriptors: dict[str, dict] = {}
    failures: list[PluginFailure] = []
    head_jars: dict[str, bytes] = {}
    for item in approved:
        module = item["module"]
        descriptor = dict(item["descriptor"])
        entry = dict(item["entry"])
        if channel in ("beta", "preview"):
            entry["channel"] = CHANNEL_PREVIEW
        try:
            _, tracked_raw = load_descriptor(repo_root, module)
            jar, descriptor_sha256, localizations = jar_artifact(
                resolved_build_root,
                module,
                tracked_raw,
                descriptor["i18n"]["baseName"],
                descriptor["i18n"]["locales"],
            )
            data = jar.read_bytes()
            if len(data) > MAX_JAR_BYTES:
                raise MarketError(f"{jar}: JAR exceeds {MAX_JAR_BYTES} bytes")
            head_jars[module] = data
        except MarketError as failure:
            failures.append(
                PluginFailure(
                    entry["project"],
                    module,
                    descriptor["id"],
                    descriptor["version"],
                    str(failure),
                    "error",
                )
            )
            continue
        try:
            if catalog is not None or baseline_by_id:
                needs_release = requires_catalog_release(
                    descriptor,
                    tracked_raw,
                    data,
                    catalog_by_id.get(descriptor["id"], {}),
                    artifact_loader,
                    target_channel=entry["channel"],
                    baseline_entry=baseline_by_id.get(descriptor["id"]),
                )
                if catalog is not None and not needs_release:
                    published_descriptors[descriptor["id"]] = descriptor
                    continue
        except MarketError as failure:
            failures.append(
                PluginFailure(
                    entry["project"],
                    module,
                    descriptor["id"],
                    descriptor["version"],
                    str(failure),
                    "drift",
                )
            )
            continue
        staged_items.append(
            {
                **item,
                "entry": entry,
                "descriptor": descriptor,
                "data": data,
                "jar_sha256": sha256(data),
                "size": len(data),
                "descriptor_sha256": descriptor_sha256,
                "localizations": localizations,
            }
        )
        published_descriptors[descriptor["id"]] = descriptor

    baseline_drifted: list[PluginFailure] = []
    if base_build_root is not None and not allow_partial and failures:
        failures, baseline_drifted = isolate_baseline_drift(
            failures,
            head_jars,
            Path(os.path.abspath(base_build_root)),
            find_jar_fn=find_jar,
            content_digest_fn=jar_content_digest,
            error_types=(MarketError, OSError, ValueError),
        )
        if baseline_drifted:
            print(
                f"notice: {len(baseline_drifted)} plugin(s) have pre-existing base branch drift "
                "(unchanged by this PR): "
                + ", ".join(f"{item.project} ({item.version})" for item in baseline_drifted),
                file=sys.stderr,
            )

    if allow_partial:
        staged_items, published_descriptors, skipped = prune_skipped_dependents(
            staged_items,
            published_descriptors,
            failures,
            dependency_range_contains_fn=dependency_range_contains,
        )
        if stats is not None:
            stats["skipped"] = len(skipped)
            stats["baseline_by_id"] = baseline_by_id
        for item in skipped:
            print(
                f"skipped: {item.project} ({item.plugin_id}@{item.version}): {item.reason}",
                file=sys.stderr,
            )
        if report_json is not None:
            write_release_report(
                report_json, selected=staged_items, skipped=skipped, baseline_drifted=[], errors=[]
            )
        return staged_items

    if failures:
        if report_json is not None:
            write_release_report(
                report_json,
                selected=staged_items,
                skipped=[],
                baseline_drifted=baseline_drifted,
                errors=failures,
            )
        raise MarketError(format_aggregated_errors(failures))
    validate_published_dependencies(published_descriptors)
    if stats is not None:
        stats["skipped"] = 0
        stats["baseline_by_id"] = baseline_by_id
    if report_json is not None:
        write_release_report(
            report_json,
            selected=staged_items,
            skipped=[],
            baseline_drifted=baseline_drifted,
            errors=[],
        )
    return staged_items


def check_only(
    repo_root: Path,
    manifest_path: Path,
    build_root: Path | None,
    *,
    catalog: str | None = None,
    catalog_sig: str | None = None,
    release_channel: str | None = None,
    project: str | list[str] | tuple[str, ...] | set[str] | None = None,
    baseline_manifest: Path | None = None,
    base_build_root: Path | None = None,
    report_json: Path | None = None,
) -> int:
    """Validate built plugin JARs against the manifest and catalog without staging files."""
    staged_items = _evaluate_release_items(
        repo_root,
        manifest_path,
        build_root,
        catalog=catalog,
        catalog_sig=catalog_sig,
        release_channel=release_channel,
        project=project,
        require_output=False,
        baseline_manifest=baseline_manifest,
        base_build_root=base_build_root,
        report_json=report_json,
    )
    return 0 if not staged_items else len(staged_items)


def stage(
    repo_root: Path,
    manifest_path: Path,
    build_root: Path,
    output: Path,
    revision: str,
    *,
    catalog: str | None = None,
    catalog_sig: str | None = None,
    release_channel: str | None = None,
    project: str | list[str] | tuple[str, ...] | set[str] | None = None,
    allow_partial: bool = False,
    baseline_manifest: Path | None = None,
    report_json: Path | None = None,
    write_baseline: Path | None = None,
    stats: dict | None = None,
) -> int:
    """Handle stage for repo_root, manifest_path, build_root."""
    run_stats = stats if stats is not None else {}
    staged_items = _evaluate_release_items(
        repo_root,
        manifest_path,
        build_root,
        catalog=catalog,
        catalog_sig=catalog_sig,
        release_channel=release_channel,
        project=project,
        require_output=True,
        output=output,
        revision=revision,
        allow_partial=allow_partial,
        baseline_manifest=baseline_manifest,
        report_json=report_json,
        stats=run_stats,
    )
    if staged_items is None:
        return 0
    if not staged_items:
        resolved_output = Path(os.path.abspath(output))
        if resolved_output.exists():
            shutil.rmtree(resolved_output)
        return 0
    resolved_output = Path(os.path.abspath(output))
    resolved_output.parent.mkdir(parents=True, exist_ok=True)
    temporary = Path(
        tempfile.mkdtemp(prefix=resolved_output.name + ".tmp-", dir=resolved_output.parent)
    )
    try:
        for item in staged_items:
            canonical_name = f"{item['module']}-{item['descriptor']['version']}.jar"
            (temporary / canonical_name).write_bytes(item["data"])
        (temporary / SIDECAR_NAME).write_bytes(
            canonical_json(build_sidecar(revision, staged_items)) + b"\n"
        )
        commit_directory(temporary, resolved_output)
    except BaseException:
        shutil.rmtree(temporary, ignore_errors=True)
        raise
    if write_baseline is not None:
        snapshot = build_baseline_manifest(
            revision,
            staged_items,
            run_stats.get("baseline_by_id"),
            content_digest_fn=jar_content_digest,
            parse_version_fn=parse_strict_version,
        )
        write_baseline.parent.mkdir(parents=True, exist_ok=True)
        write_baseline.write_text(
            json.dumps(snapshot, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
    return len(staged_items)


def plan(
    repo_root: Path,
    manifest_path: Path,
    *,
    release_channel: str | None = None,
    project: str | list[str] | tuple[str, ...] | set[str] | None = None,
) -> int:
    """Handle plan for repo_root, manifest_path."""
    channel = _normalize_release_channel(release_channel)
    if channel == "nightly":
        return 0
    return len(select_publishable(validate_selection(repo_root, manifest_path), project))


# --------------------------------------------------------------------------
# CLI
# --------------------------------------------------------------------------


def parse_args(argv):
    """Parse args."""
    parser = argparse.ArgumentParser(
        prog="prepare-market-release.py",
        description=(
            "Validate the market selection manifest and stage canonical plugin JARs "
            "plus a deterministic sidecar for automatic publication. Prints the "
            "machine-readable line 'selected=N' on success."
        ),
    )
    parser.add_argument(
        "--manifest",
        type=Path,
        default=None,
        help="market selection manifest (default: <repo-root>/packaging/market-plugins.json)",
    )
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=DEFAULT_REPO_ROOT,
        help="repository root (default: inferred from this script)",
    )
    parser.add_argument(
        "--build-root",
        type=Path,
        help="directory holding built modules as <module>/.../*.jar "
        "(required unless the selection is empty)",
    )
    parser.add_argument(
        "--output",
        type=Path,
        help="output directory atomically replaced with staged JARs and "
        "market-release.json (required unless the selection is empty)",
    )
    parser.add_argument(
        "--source-revision",
        help="exact 40-hex source commit SHA (required unless the selection is empty)",
    )
    parser.add_argument(
        "--catalog", help="catalog v2 path or HTTPS URL for version and content verification"
    )
    parser.add_argument(
        "--catalog-sig", help="optional detached catalog signature path or HTTPS URL"
    )
    parser.add_argument(
        "--release-channel",
        help="optional release channel (stable, beta, preview, nightly); "
        "beta maps to catalog channel preview and nightly is skipped",
    )
    parser.add_argument(
        "--project",
        action="append",
        help="only select this approved Gradle plugin project (repeatable)",
    )
    parser.add_argument(
        "--baseline-manifest",
        type=Path,
        help="optional locked release baseline manifest or market-release.json sidecar",
    )
    parser.add_argument(
        "--base-build-root",
        type=Path,
        help="optional base-commit build root for isolating pre-existing drift in --check-only",
    )
    parser.add_argument(
        "--allow-partial",
        action="store_true",
        help="skip damaged plugins and their required dependents while staging healthy plugins",
    )
    parser.add_argument(
        "--report-json",
        type=Path,
        help="optional path to write a structured JSON report of selected/skipped/failed plugins",
    )
    parser.add_argument(
        "--write-baseline",
        type=Path,
        help="optional path to write/update a locked release baseline snapshot after staging",
    )
    operation = parser.add_mutually_exclusive_group()
    operation.add_argument(
        "--verify-bundled",
        type=Path,
        help="check the staged plugin directory against source and the catalog",
    )
    operation.add_argument(
        "--plan",
        action="store_true",
        help="validate manifest and source descriptors/i18n only; "
        "print selected=N and exit before any build or staging",
    )
    operation.add_argument(
        "--check-only",
        action="store_true",
        help="validate built JARs against the manifest and catalog without "
        "requiring --output or --source-revision and without writing files",
    )
    return parser.parse_args(argv)


def main(argv=None) -> int:
    """CLI entry point for prepare-market-release.py."""
    args = parse_args(argv)
    manifest = (
        args.manifest
        if args.manifest is not None
        else (args.repo_root / "packaging/market-plugins.json")
    )
    project = _normalize_projects(args.project)
    try:
        if args.allow_partial and (args.check_only or args.plan or args.verify_bundled is not None):
            raise MarketError("--allow-partial is only supported when staging release candidates")
        if args.verify_bundled is not None:
            if args.catalog is None:
                raise MarketError("--verify-bundled requires --catalog")
            count = verify_bundled_versions(
                args.repo_root,
                args.verify_bundled,
                args.catalog,
                args.catalog_sig,
                baseline_manifest=args.baseline_manifest,
            )
            print(f"verified={count}")
            return 0
        stats: dict = {}
        if args.plan:
            count = plan(
                args.repo_root, manifest, release_channel=args.release_channel, project=project
            )
        elif args.check_only:
            count = check_only(
                args.repo_root,
                manifest,
                args.build_root,
                catalog=args.catalog,
                catalog_sig=args.catalog_sig,
                release_channel=args.release_channel,
                project=project,
                baseline_manifest=args.baseline_manifest,
                base_build_root=args.base_build_root,
                report_json=args.report_json,
            )
        else:
            count = stage(
                args.repo_root,
                manifest,
                args.build_root,
                args.output,
                args.source_revision,
                catalog=args.catalog,
                catalog_sig=args.catalog_sig,
                release_channel=args.release_channel,
                project=project,
                allow_partial=args.allow_partial,
                baseline_manifest=args.baseline_manifest,
                report_json=args.report_json,
                write_baseline=args.write_baseline,
                stats=stats,
            )
    except (MarketError, OSError, KeyError, zipfile.BadZipFile) as failure:
        print(f"error: {failure}", file=sys.stderr)
        return 1
    print(f"selected={count}")
    if args.allow_partial:
        print(f"skipped={stats.get('skipped', 0)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
