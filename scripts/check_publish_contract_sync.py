#!/usr/bin/env python3
"""Verify single-source publish-contract.json integrity and cross-surface alignment.

Default mode (offline CI in Turboism):
  python3 scripts/check_publish_contract_sync.py
  Verifies:
  - scripts/python_sdk_template/publish-contract.json schema & required fields
  - scripts/python_sdk_template/publish-contract.sha256 canonical JSON digest
  - PluginCatalogVerifier.MAX_CUBISM_VERSIONS == CubismVersionSidecar.MAX_VERSIONS
    == publish-contract.json artifacts.python.maxCubismVersions
  - PythonPluginManifestReader.MAX_PERMISSIONS == PluginCatalogVerifier.MAX_PERMISSIONS
    == publish-contract.json artifacts.python.maxPermissions
  - Absence of deprecated artifacts.python.cubismSidecarFallbackPath

Cross-repo comparison mode:
  python3 scripts/check_publish_contract_sync.py --downstream ../turboism-plugin-directory
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent.parent
CONTRACT_PATH = ROOT / "scripts" / "python_sdk_template" / "publish-contract.json"
LOCK_PATH = ROOT / "scripts" / "python_sdk_template" / "publish-contract.sha256"
DOWNSTREAM_CONTRACT_REL = Path("lib") / "submissions" / "publish-contract.json"
DOWNSTREAM_LOCK_REL = Path("lib") / "submissions" / "publish-contract.sha256"

JAVA_CATALOG_VERIFIER_PATH = (
    ROOT
    / "runtime"
    / "src"
    / "main"
    / "java"
    / "dev"
    / "turboism"
    / "pluginmanagement"
    / "PluginCatalogVerifier.java"
)
JAVA_CUBISM_SIDECAR_PATH = (
    ROOT
    / "runtime"
    / "src"
    / "main"
    / "java"
    / "dev"
    / "turboism"
    / "core"
    / "descriptor"
    / "CubismVersionSidecar.java"
)
JAVA_PYTHON_MANIFEST_READER_PATH = (
    ROOT
    / "runtime"
    / "src"
    / "main"
    / "java"
    / "dev"
    / "turboism"
    / "script"
    / "host"
    / "PythonPluginManifestReader.java"
)


def canonical_json_bytes(doc: Any) -> bytes:
    """Return deterministic, formatting-independent UTF-8 JSON bytes."""
    return json.dumps(doc, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode(
        "utf-8"
    )


def canonical_contract_sha256(doc: Any) -> str:
    """Compute canonical-JSON SHA-256 hex digest for publish-contract.json."""
    return hashlib.sha256(canonical_json_bytes(doc)).hexdigest()


def _extract_java_int_constant(path: Path, name: str) -> int:
    src = path.read_text(encoding="utf-8")
    match = re.search(
        rf"(?:(?:public|private|protected)\s+)?static\s+final\s+int\s+{re.escape(name)}\s*=\s*(\d+)\s*;",
        src,
    )
    if match is None:
        raise ValueError(f"Could not find `static final int {name}` in {path}")
    return int(match.group(1))


def validate_contract_doc(doc: Any, label: str) -> list[str]:
    """Validate required fields and invariants of publish-contract.json."""
    errors: list[str] = []
    if not isinstance(doc, dict):
        return [f"{label}: root must be a JSON object"]
    if doc.get("format") != "turboism.plugin.publish-contract":
        errors.append(f"{label}: format must be 'turboism.plugin.publish-contract'")
    if doc.get("schemaVersion") != 1:
        errors.append(f"{label}: schemaVersion must be 1")

    artifacts = doc.get("artifacts")
    if not isinstance(artifacts, dict):
        return [*errors, f"{label}: missing artifacts object"]
    python_cfg = artifacts.get("python")
    java_cfg = artifacts.get("java")
    if not isinstance(java_cfg, dict):
        errors.append(f"{label}: missing artifacts.java object")
    if not isinstance(python_cfg, dict):
        return [*errors, f"{label}: missing artifacts.python object"]

    if "cubismSidecarFallbackPath" in python_cfg:
        errors.append(
            f"{label}: artifacts.python must not define deprecated cubismSidecarFallbackPath"
        )

    for key in (
        "maxPermissions",
        "maxCubismVersions",
        "maxDescriptorBytes",
        "maxCompressedBytes",
    ):
        val = python_cfg.get(key)
        if not isinstance(val, int) or isinstance(val, bool) or val <= 0:
            errors.append(f"{label}: artifacts.python.{key} must be a positive integer")

    by_channel = doc.get("desktopCatalogVerifierMaxCubismVersionsByChannel")
    if not isinstance(by_channel, dict):
        errors.append(f"{label}: missing desktopCatalogVerifierMaxCubismVersionsByChannel object")
    else:
        for channel in ("stable", "beta"):
            entry = by_channel.get(channel)
            if not isinstance(entry, dict):
                errors.append(
                    f"{label}: desktopCatalogVerifierMaxCubismVersionsByChannel.{channel} missing"
                )
                continue
            cap = entry.get("maxCubismVersions")
            if not isinstance(cap, int) or isinstance(cap, bool) or cap <= 0:
                errors.append(
                    f"{label}: desktopCatalogVerifierMaxCubismVersionsByChannel.{channel}.maxCubismVersions must be a positive integer"
                )
            elif (
                isinstance(python_cfg.get("maxCubismVersions"), int)
                and cap > python_cfg["maxCubismVersions"]
            ):
                errors.append(
                    f"{label}: channel '{channel}' maxCubismVersions ({cap}) exceeds artifacts.python.maxCubismVersions ({python_cfg['maxCubismVersions']})"
                )

    return errors


def check_sync(
    *,
    contract_path: Path = CONTRACT_PATH,
    lock_path: Path = LOCK_PATH,
    downstream_path: Path | None = None,
    write_lock: bool = False,
) -> list[str]:
    """Run all contract and cross-surface checks and return a list of error messages."""
    if not contract_path.is_file():
        return [f"Missing authoritative publish-contract.json: {contract_path}"]

    doc = json.loads(contract_path.read_text(encoding="utf-8"))
    errors = validate_contract_doc(doc, str(contract_path))
    if errors:
        return errors

    expected_sha = canonical_contract_sha256(doc)
    if write_lock:
        lock_path.write_text(f"{expected_sha}\n", encoding="utf-8")

    if not lock_path.is_file():
        errors.append(
            f"Missing canonical SHA-256 lockfile {lock_path}; run `python3 scripts/check_publish_contract_sync.py --write-lock`"
        )
    else:
        recorded_sha = lock_path.read_text(encoding="utf-8").strip()
        if recorded_sha != expected_sha:
            errors.append(
                f"Lockfile {lock_path} mismatch: recorded {recorded_sha!r} != actual {expected_sha!r}"
            )

    python_cfg = doc["artifacts"]["python"]
    contract_max_permissions = int(python_cfg["maxPermissions"])
    contract_max_cubism_versions = int(python_cfg["maxCubismVersions"])

    verifier_max_cubism = _extract_java_int_constant(
        JAVA_CATALOG_VERIFIER_PATH, "MAX_CUBISM_VERSIONS"
    )
    sidecar_max_cubism = _extract_java_int_constant(JAVA_CUBISM_SIDECAR_PATH, "MAX_VERSIONS")
    reader_max_permissions = _extract_java_int_constant(
        JAVA_PYTHON_MANIFEST_READER_PATH, "MAX_PERMISSIONS"
    )
    verifier_max_permissions = _extract_java_int_constant(
        JAVA_CATALOG_VERIFIER_PATH, "MAX_PERMISSIONS"
    )

    if verifier_max_cubism != contract_max_cubism_versions:
        errors.append(
            f"PluginCatalogVerifier.MAX_CUBISM_VERSIONS ({verifier_max_cubism}) != "
            f"publish-contract.json artifacts.python.maxCubismVersions ({contract_max_cubism_versions})"
        )
    if sidecar_max_cubism != contract_max_cubism_versions:
        errors.append(
            f"CubismVersionSidecar.MAX_VERSIONS ({sidecar_max_cubism}) != "
            f"publish-contract.json artifacts.python.maxCubismVersions ({contract_max_cubism_versions})"
        )
    if reader_max_permissions != contract_max_permissions:
        errors.append(
            f"PythonPluginManifestReader.MAX_PERMISSIONS ({reader_max_permissions}) != "
            f"publish-contract.json artifacts.python.maxPermissions ({contract_max_permissions})"
        )
    if verifier_max_permissions != contract_max_permissions:
        errors.append(
            f"PluginCatalogVerifier.MAX_PERMISSIONS ({verifier_max_permissions}) != "
            f"publish-contract.json artifacts.python.maxPermissions ({contract_max_permissions})"
        )

    if downstream_path is not None:
        resolved = downstream_path.resolve()
        downstream_contract = resolved / DOWNSTREAM_CONTRACT_REL if resolved.is_dir() else resolved
        if not downstream_contract.is_file():
            errors.append(f"Downstream publish-contract.json not found: {downstream_contract}")
        else:
            downstream_doc = json.loads(downstream_contract.read_text(encoding="utf-8"))
            downstream_sha = canonical_contract_sha256(downstream_doc)
            if downstream_sha != expected_sha:
                errors.append(
                    f"Downstream contract {downstream_contract} drifted from authoritative "
                    f"Turboism contract (downstream sha256={downstream_sha}, authoritative={expected_sha})"
                )
            if resolved.is_dir():
                downstream_lock = resolved / DOWNSTREAM_LOCK_REL
                if downstream_lock.is_file():
                    downstream_lock_sha = downstream_lock.read_text(encoding="utf-8").strip()
                    if downstream_lock_sha != expected_sha:
                        errors.append(
                            f"Downstream lockfile {downstream_lock} mismatch: "
                            f"recorded {downstream_lock_sha!r} != authoritative {expected_sha!r}"
                        )
                else:
                    errors.append(f"Downstream lockfile missing: {downstream_lock}")

    return errors


def main(argv: list[str] | None = None) -> int:
    """CLI entry point for check_publish_contract_sync.py."""
    parser = argparse.ArgumentParser(
        description="Verify single-source publish-contract.json and cross-surface/cross-repo alignment."
    )
    parser.add_argument(
        "--downstream",
        type=Path,
        default=None,
        help="Optional path to turboism-plugin-directory repo or its publish-contract.json",
    )
    parser.add_argument(
        "--write-lock",
        action="store_true",
        help="Update scripts/python_sdk_template/publish-contract.sha256 from publish-contract.json",
    )
    args = parser.parse_args(argv)

    errors = check_sync(downstream_path=args.downstream, write_lock=args.write_lock)
    if errors:
        print("publish-contract sync check failed:", file=sys.stderr)
        for error in errors:
            print(f"  - {error}", file=sys.stderr)
        return 1

    doc = json.loads(CONTRACT_PATH.read_text(encoding="utf-8"))
    sha = canonical_contract_sha256(doc)
    scope = (
        f"Turboism runtime + downstream ({args.downstream})"
        if args.downstream is not None
        else "Turboism runtime & lockfile"
    )
    print(f"OK: publish-contract.json ({sha[:12]}) verified across {scope}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
