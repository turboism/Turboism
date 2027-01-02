"""Artifact discovery, verification record loading, and checksum verification."""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

_SCRIPTS_PATH = next(
    (p for p in Path(__file__).resolve().parents if (p / "turboism_dev").is_dir()),
    None,
)
if _SCRIPTS_PATH is None:
    raise ValueError(f"no scripts/turboism_dev directory above {Path(__file__).resolve()}")
_SCRIPTS_DIR = str(_SCRIPTS_PATH)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.hashing import sha256_file_and_size

from .constants import REF_DIR, VERIFICATION_DIR


def manifest_hashes(ref_dir: Path | None = None) -> dict[str, str]:
    """Handle manifest hashes for ref_dir."""
    if ref_dir is None:
        ref_dir = REF_DIR
    expected = {}
    for line in (ref_dir / "MANIFEST.txt").read_text().splitlines():
        parts = line.split()
        if len(parts) == 2 and re.fullmatch(r"[0-9a-f]{64}", parts[0]):
            expected[parts[1]] = parts[0]
    return expected


def artifact_facts(
    version: str,
    jar_name: str = "Live2D_Cubism.jar",
    ref_dir: Path | None = None,
) -> dict:
    """Handle artifact facts for version, jar_name, ref_dir."""
    if ref_dir is None:
        ref_dir = REF_DIR
    path = ref_dir / version / jar_name
    digest, size = sha256_file_and_size(path)
    return {
        "name": jar_name,
        "size": size,
        "sha256": digest,
    }


def load_source_records(
    verification_dir: Path | None = None,
) -> dict[str, list[tuple[str, dict]]]:
    """Group verification records by family, newest-reviewed first."""
    if verification_dir is None:
        verification_dir = VERIFICATION_DIR
    families: dict[str, list[tuple[str, dict]]] = {}
    for path in sorted(verification_dir.glob("cubism-*.json")):
        doc = json.loads(path.read_text())
        match = re.match(r"cubism-(\d+\.\d+\.\d+)-(.+)\.json", path.name)
        if match is None:
            raise ValueError(f"unexpected verification record filename: {path.name}")
        version, family = match.group(1), match.group(2)
        families.setdefault(family, []).append((version, doc))
    for entries in families.values():
        entries.sort(key=lambda item: item[0], reverse=True)
    return families


def family_of(record_name: str) -> str:
    """Handle family of for record_name."""
    match = re.match(r"cubism-\d+\.\d+\.\d+-(.+)\.json", record_name)
    if match is None:
        raise ValueError(f"unexpected verification record filename: {record_name}")
    return match.group(1)


def source_version_of(source: dict) -> str:
    """Handle source version of for source."""
    return source["cubismVersion"]
