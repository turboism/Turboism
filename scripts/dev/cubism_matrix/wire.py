"""Family JSON, build, and documentation wiring for admitted Cubism versions.

Java sources for ``CubismSliceCatalog`` and the 12 version-matrix-driven
``*VerificationManifest`` classes are generated directly from declarative JSON
and materialized verification records by ``scripts/generate_verification_sources.py``.
"""

from __future__ import annotations

import json
import re

from turboism_dev.family_records import resolve_family_records
from turboism_dev.versions import dotted_to_compact, version_tag

from .constants import (
    ALL_VERSIONS,
    CATALOG_SLICES,
    FAMILY_JSON,
    ROOT,
    VERIFICATION_DIR,
)


def vtag(version: str) -> str:
    """Handle vtag for version."""
    return version_tag(version)


def vcompact(version: str) -> str:
    """Handle vcompact for version."""
    return dotted_to_compact(version)


def emitted_records() -> dict[str, dict[str, str]]:
    """{family: {version: record filename}} for every on-disk record."""
    out: dict[str, dict[str, str]] = {}
    for path in sorted(VERIFICATION_DIR.glob("cubism-*.json")):
        match = re.match(r"cubism-(\d+\.\d+\.\d+)-(.+)\.json", path.name)
        if match:
            out.setdefault(match.group(2), {})[match.group(1)] = path.name
    return out


def emitted_record(family: str, version: str) -> dict:
    """Handle emitted record for family, version."""
    return json.loads((VERIFICATION_DIR / f"cubism-{version}-{family}.json").read_text())


def wire_catalog_json(records: dict[str, dict[str, str]]) -> None:
    """Handle wire catalog json for records."""
    path = FAMILY_JSON / "compatibility-catalog.json"
    document = json.loads(path.read_text())
    if "recordSpecs" in document:
        resolved = set(resolve_family_records(document, root=ROOT))
        expected = {
            name for slice_id in CATALOG_SLICES for name in (records.get(slice_id) or {}).values()
        }
        missing = sorted(expected - resolved)
        if missing:
            raise ValueError(
                f"{path.name}: declarative recordSpecs missing catalog records: {missing}"
            )
        return
    names = set(resolve_family_records(document, root=ROOT))
    for slice_id in CATALOG_SLICES:
        names.update((records.get(slice_id) or {}).values())
    document["records"] = sorted(names)
    literals = set(document["extraLiterals"])
    literals.update(names)
    document["extraLiterals"] = sorted(literals)
    path.write_text(json.dumps(document, indent=2) + "\n")


def wire_family_manifests(records: dict[str, dict[str, str]]) -> None:
    """Handle wire family manifests for records."""
    for family_path in sorted(FAMILY_JSON.glob("*.json")):
        family = json.loads(family_path.read_text())
        name = family["family"]
        if name == "compatibility-catalog":
            continue
        if "recordSpecs" in family:
            resolved = set(resolve_family_records(family, root=ROOT))
            expected = set((records.get(name) or {}).values())
            if name == "recent-preview":
                for dep in ("ui-embedded-panel", "project-workspace"):
                    expected.update((records.get(dep) or {}).values())
            missing = sorted(expected - resolved)
            if missing:
                raise ValueError(
                    f"{family_path.name}: declarative recordSpecs missing records: {missing}"
                )
            continue
        bound = set(resolve_family_records(family, root=ROOT))
        bound.update((records.get(name) or {}).values())
        # recent-preview binds the embedded-panel + project-workspace records it
        # resolves across; keep that coupling for every admitted version.
        if name == "recent-preview":
            for dep in ("ui-embedded-panel", "project-workspace"):
                bound.update((records.get(dep) or {}).values())
        family["records"] = sorted(bound)
        if name == "protected-export" and "packSpecs" not in family:
            packs = set(family.get("packs") or [])
            for version in records.get(name) or {}:
                packs.add(f"cubism-{version}-protected-export.json")
            family["packs"] = sorted(packs)
        family_path.write_text(json.dumps(family, indent=2) + "\n")


def wire_bootstrap(records: dict[str, dict[str, str]]) -> None:
    """Handle wire bootstrap for records."""
    path = ROOT / "bootstrap/build.gradle.kts"
    text = path.read_text()
    start = re.search(r'listOf\(\n(\s+"cubism-5\.[^"]+",?\n?)+\s*\)', text)
    assert start
    names = sorted(name for family_map in records.values() for name in family_map.values())
    block = "listOf(\n        " + ",\n        ".join(f'"{n}"' for n in names) + "\n    )"
    text = text[: start.start()] + block + text[start.end() :]
    path.write_text(text)


def wire_host_validation() -> None:
    # host_validation.py whitelist
    """Handle wire host validation."""
    path = ROOT / "scripts/preview/host_validation.py"
    text = path.read_text()
    whitelist = "{" + ", ".join(f'"{vcompact(v)}"' for v in ALL_VERSIONS) + "}"
    text = re.sub(r"version not in \{[^}]*\}", f"version not in {whitelist}", text)
    path.write_text(text)
    # tasks.json: every task admits the full set except protected-export-scoped
    path = ROOT / "scripts/preview/host-validation-tasks.json"
    document = json.loads(path.read_text())
    full = [vcompact(v) for v in ALL_VERSIONS]
    export_versions = [
        vcompact(v)
        for v in ALL_VERSIONS
        if (VERIFICATION_DIR / f"cubism-{v}-protected-export.json").is_file()
    ]
    for task in document.get("tasks", {}).values():
        description = task.get("description", "")
        task["versions"] = (
            export_versions
            if "protected-export" in description.lower() or "export-settings" in description.lower()
            else full
        )
    path.write_text(json.dumps(document, indent=2) + "\n")


def wire_index_md() -> None:
    """Handle wire index md."""
    path = ROOT / "compatibility/cubism/index.md"
    text = path.read_text()
    text = text.replace(
        "exact-version mapping-pack catalogues for 5.2.03, 5.3.02, and 5.3.03.",
        "exact-version mapping-pack catalogues for "
        + ", ".join(ALL_VERSIONS[:-1])
        + f", and {ALL_VERSIONS[-1]}.",
    )
    path.write_text(text)


def wire() -> None:
    """Handle wire."""
    records = emitted_records()
    wire_catalog_json(records)
    wire_family_manifests(records)
    wire_bootstrap(records)
    wire_host_validation()
    wire_index_md()
    print("wired", sum(len(v) for v in records.values()), "records")
