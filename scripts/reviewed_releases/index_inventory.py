"""Verification record index and version-branch inventory checks."""

from __future__ import annotations

import re
from pathlib import Path

from materialize_verification_records import check_records, render_records
from reviewed_releases.common import (
    VERIFICATION_DIR,
    ReleaseCheckError,
    facade_attr,
    read_source,
)
from turboism_dev.family_records import resolve_family_records
from turboism_dev.java_source import strip_java_comments as strip_comments
from turboism_dev.json_io import read_json

index_VERIFICATION_DIR = VERIFICATION_DIR
index_MANIFEST_ROOT = Path("runtime/src/main/java/dev/turboism/mapping/verification")
index_TEMPLATE_ROOT = Path("scripts/verification-sources/templates")
index_FAMILY_DIR = Path("scripts/verification-sources/families")

index_VERIFICATION_ID_LITERAL = re.compile(r'"([a-z0-9][a-z0-9._-]*\.static)"')
index_TEMPLATE_RECORD_PIN = re.compile(
    r"\$\{record:(cubism-\d+\.\d+\.\d+-[^}:]+\.json):verificationId\}"
)
index_RECORD_FILENAME = re.compile(r"^cubism-(\d+\.\d+\.\d+)-.+\.json$")


index_IndexError_ = ReleaseCheckError


def index_on_disk_records(root: Path) -> list[str]:
    """Return sorted JSON filenames currently materialized under the verification directory."""
    base = root / index_VERIFICATION_DIR
    return sorted(path.name for path in base.glob("*.json"))


def index_record_ids(root: Path) -> dict[str, str]:
    """Maps verificationId -> record filename for every record on disk."""
    ids: dict[str, str] = {}
    problems = []
    for name in index_on_disk_records(root):
        path = root / index_VERIFICATION_DIR / name
        try:
            document = read_json(path)
        except Exception as exc:
            raise index_IndexError_(f"{name}: invalid JSON: {exc}") from exc
        verification_id = document.get("verificationId")
        if not isinstance(verification_id, str) or not verification_id:
            problems.append(f"{name}: missing verificationId")
            continue
        if verification_id in ids:
            problems.append(
                f"duplicate verificationId {verification_id!r}: {ids[verification_id]} and {name}"
            )
            continue
        ids[verification_id] = name
        filename_match = index_RECORD_FILENAME.match(name)
        if filename_match and filename_match.group(1) not in verification_id:
            problems.append(
                f"{name}: verificationId {verification_id!r} does not carry "
                f"the filename version {filename_match.group(1)}"
            )
    if problems:
        raise index_IndexError_("; ".join(problems))
    return ids


def index_manifest_verification_ids(root: Path) -> dict[str, str]:
    """Maps each ``*.static`` id pinned in manifest sources or generated
    templates to its declaring file.

    Checked-in sources pin ``verificationId`` string literals directly; the
    generated targets' templates pin them through ``${record:<file>:
    verificationId}`` placeholders, which resolve through the record filename.
    """
    ids: dict[str, str] = {}
    base = root / index_MANIFEST_ROOT
    if base.is_dir():
        for source in sorted(base.rglob("*.java")):
            for literal in index_VERIFICATION_ID_LITERAL.findall(read_source(source)):
                ids.setdefault(literal, source.name)
    name_to_id = {name: vid for vid, name in index_record_ids(root).items()}
    for record_name, template_source in index_template_record_pins(root).items():
        if record_name in name_to_id:
            ids.setdefault(
                name_to_id[record_name], f"{template_source} (via ${{record:{record_name}}})"
            )
    return ids


def index_template_record_pins(root: Path) -> dict[str, str]:
    """Maps record filenames referenced by template placeholders or declarative manifests to the file."""
    pins: dict[str, str] = {}
    template_base = root / index_TEMPLATE_ROOT
    if template_base.is_dir():
        for source in sorted(template_base.rglob("*.java")):
            for record_name in index_TEMPLATE_RECORD_PIN.findall(read_source(source)):
                pins.setdefault(record_name, source.name)
    family_base = root / index_FAMILY_DIR
    if family_base.is_dir():
        for family_path in sorted(family_base.glob("*.json")):
            document = read_json(family_path)
            manifest = document.get("manifest")
            manifests = document.get("manifests")
            specs: list[dict] = []
            if isinstance(manifest, dict):
                specs.append(manifest)
            if isinstance(manifests, list):
                specs.extend(m for m in manifests if isinstance(m, dict))
            if not specs:
                continue
            class_name = specs[0].get("className")
            source_name = (
                f"{class_name}.java"
                if isinstance(class_name, str) and class_name
                else family_path.name
            )
            for record_name in resolve_family_records(document, root=root):
                if isinstance(record_name, str) and record_name:
                    pins.setdefault(record_name, source_name)
    return pins


def index_check(root: Path) -> list[str]:
    """Verify materialized verification records match generated sources and manifest pins."""
    violations = []
    try:
        active_render = facade_attr("render_records", render_records)
        check_records(active_render(root), root / index_VERIFICATION_DIR)
    except (ValueError, OSError, KeyError, TypeError) as exc:
        violations.append(f"materialized records differ from table/family sources: {exc}")
    ids = index_record_ids(root)
    manifest_ids = index_manifest_verification_ids(root)
    if not manifest_ids:
        violations.append(
            f"{index_MANIFEST_ROOT}: no verification id literals found; "
            "the manifest-pin cross-check would be vacuous"
        )
    for verification_id, source in sorted(manifest_ids.items()):
        if verification_id not in ids:
            violations.append(
                f"{source}: pins verificationId {verification_id!r} with no "
                "matching record under build/generated/verification/"
            )
    for record_name, source in sorted(index_template_record_pins(root).items()):
        if record_name not in ids.values():
            violations.append(f"{source}: placeholder pins missing record {record_name}")
    return violations


INVENTORY_PATH = Path("compatibility/cubism/host-mapping-inventory.md")
INVENTORY_ROW = re.compile(r"^\|\s*`([^`]+)`\s*\|[^|]*\|[^|]*\|[^|]*\|\s*([^|]+?)\s*\|")
INVENTORY_MIGRATED_MARKERS = re.compile(
    r"\b(?:TargetClassTable|ModelUpdateTargetTable|[A-Za-z]+VerificationManifest)\b"
)


def _inventory_java_path(root: Path, entry: str) -> Path:
    if entry.startswith("bootstrap:"):
        rel = entry.split(":", 1)[1].split(".", 1)[0]
        return root / "bootstrap/src/main/java/dev/turboism/bootstrap" / f"{rel}.java"
    rel = entry.split(".", 1)[0]
    return root / "runtime/src/main/java/dev/turboism" / f"{rel}.java"


def inventory_check(root: Path) -> list[str]:
    """Verifies host-mapping-inventory.md paths exist and no migrated class stays marked Candidate."""
    inventory = root / INVENTORY_PATH
    if not inventory.is_file():
        return [f"{INVENTORY_PATH.as_posix()}: missing host mapping inventory"]
    violations: list[str] = []
    in_main_table = False
    for lineno, line in enumerate(read_source(inventory).splitlines(), start=1):
        stripped = line.strip()
        if stripped.startswith("## "):
            in_main_table = "Version-dependent" in stripped
            continue
        if not in_main_table:
            continue
        match = INVENTORY_ROW.match(stripped)
        if not match:
            continue
        entry, classification = match.group(1), match.group(2)
        java_path = _inventory_java_path(root, entry)
        if not java_path.is_file():
            violations.append(
                f"{INVENTORY_PATH.as_posix()}:{lineno}: inventory entry `{entry}` points to missing file "
                f"{java_path.relative_to(root).as_posix()}"
            )
            continue
        if "Candidate" in classification:
            code = strip_comments(read_source(java_path))
            if INVENTORY_MIGRATED_MARKERS.search(code):
                violations.append(
                    f"{INVENTORY_PATH.as_posix()}:{lineno}: inventory entry `{entry}` is still marked Candidate "
                    "but already uses declarative target-table or verified-manifest backing"
                )
    return violations
