#!/usr/bin/env python3
"""Verify validation probe host mappings and allowlisted obfuscated classes across reviewed Cubism JARs."""

from __future__ import annotations

import importlib.util
import json
import re
import sys
import zipfile
from pathlib import Path
from typing import Any

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.versions import cubism_version_key

PROBE_HOST_MAPPINGS_RELATIVE = Path("validation/shared/probe-host-mappings.json")
PROBE_HOST_MAPPINGS_FORMAT = "turboism.probe-host-mappings/v1"
VALIDATION_GUARDRAIL_ALLOWLIST_RELATIVE = Path("scripts/test/validation-guardrail-allowlist.json")
VALIDATION_GUARDRAIL_ALLOWLIST_FORMAT = "turboism.validation-guardrail-allowlist/v1"
_VERSION_TOKEN_RE = re.compile(r"^\d+\.\d+\.\d{2}$")


def _load_bytecode_verifier() -> Any:
    """Load scripts/dev/cubism_matrix/bytecode.py directly without triggering cubism_matrix.__init__."""
    bytecode_path = Path(__file__).resolve().parent / "dev" / "cubism_matrix" / "bytecode.py"
    spec = importlib.util.spec_from_file_location("_turboism_cubism_bytecode", bytecode_path)
    if spec is None or spec.loader is None:
        raise RuntimeError(f"unable to load bytecode verifier from {bytecode_path}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _validate_version_spec(spec: str) -> bool:
    """Return True if spec is a valid Cubism version ('5.3.00') or inclusive range ('5.0.00..5.0.06')."""
    if ".." in spec:
        parts = spec.split("..", 1)
        if not (_VERSION_TOKEN_RE.match(parts[0]) and _VERSION_TOKEN_RE.match(parts[1])):
            return False
        return cubism_version_key(parts[0]) <= cubism_version_key(parts[1])
    return _VERSION_TOKEN_RE.match(spec) is not None


def _version_matches_spec(spec: str, version: str) -> bool:
    """Return True when version falls inside spec."""
    ver_key = cubism_version_key(version)
    if ".." in spec:
        start, end = spec.split("..", 1)
        return cubism_version_key(start) <= ver_key <= cubism_version_key(end)
    return ver_key == cubism_version_key(spec)


def _resolve_versioned_entry(entry: dict[str, Any], version: str) -> str | None:
    """Resolve a default + overrides versioned value for one Cubism version."""
    overrides = entry.get("overrides")
    if isinstance(overrides, dict):
        for spec, value in overrides.items():
            if _version_matches_spec(spec, version):
                return value
    return entry.get("default")


def _validate_versioned_mapping_entry(
    entry: Any, context: str, errors: list[str]
) -> dict[str, Any] | None:
    if not isinstance(entry, dict) or "default" not in entry:
        errors.append(f"{context}: must be an object with a 'default' entry")
        return None
    default_val = entry.get("default")
    if default_val is not None and (not isinstance(default_val, str) or not default_val.strip()):
        errors.append(f"{context}.default: must be a non-empty string or null")
        return None
    overrides = entry.get("overrides")
    if overrides is not None:
        if not isinstance(overrides, dict):
            errors.append(f"{context}.overrides: must be a JSON object")
            return None
        for spec, val in overrides.items():
            if not isinstance(spec, str) or not _validate_version_spec(spec):
                errors.append(f"{context}.overrides: invalid version spec {spec!r}")
            if val is not None and (not isinstance(val, str) or not val.strip()):
                errors.append(f"{context}.overrides.{spec}: must be a non-empty string or null")
    return entry


def _load_probe_host_mappings(root: Path, errors: list[str]) -> dict[str, dict[str, Any]]:
    mappings_path = root / PROBE_HOST_MAPPINGS_RELATIVE
    classes_map: dict[str, dict[str, Any]] = {}
    if not mappings_path.is_file():
        errors.append(f"missing {PROBE_HOST_MAPPINGS_RELATIVE}")
        return classes_map
    try:
        doc = json.loads(mappings_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        errors.append(f"{PROBE_HOST_MAPPINGS_RELATIVE}: invalid JSON: {exc}")
        return classes_map
    if not isinstance(doc, dict):
        errors.append(f"{PROBE_HOST_MAPPINGS_RELATIVE}: root must be a JSON object")
        return classes_map
    if doc.get("format") != PROBE_HOST_MAPPINGS_FORMAT:
        errors.append(
            f"{PROBE_HOST_MAPPINGS_RELATIVE}: format must be {PROBE_HOST_MAPPINGS_FORMAT!r}"
        )
    raw_classes = doc.get("classes")
    if not isinstance(raw_classes, dict) or not raw_classes:
        errors.append(f"{PROBE_HOST_MAPPINGS_RELATIVE}: 'classes' must be a non-empty object")
        return classes_map

    for key, body in raw_classes.items():
        ctx = f"{PROBE_HOST_MAPPINGS_RELATIVE}:classes.{key}"
        if _validate_versioned_mapping_entry(body, ctx, errors) is None:
            continue
        fields = body.get("fields")
        if fields is not None:
            if not isinstance(fields, dict):
                errors.append(f"{ctx}.fields: must be a JSON object")
            else:
                for fkey, fbody in fields.items():
                    _validate_versioned_mapping_entry(fbody, f"{ctx}.fields.{fkey}", errors)
        methods = body.get("methods")
        if methods is not None:
            if not isinstance(methods, dict):
                errors.append(f"{ctx}.methods: must be a JSON object")
            else:
                for mkey, mbody in methods.items():
                    mctx = f"{ctx}.methods.{mkey}"
                    if _validate_versioned_mapping_entry(mbody, mctx, errors) is None:
                        continue
                    descriptors = mbody.get("descriptors")
                    if descriptors is not None:
                        _validate_versioned_mapping_entry(
                            descriptors, f"{mctx}.descriptors", errors
                        )
        classes_map[key] = body
    return classes_map


def _load_validation_obfuscated_classes(root: Path, errors: list[str]) -> dict[str, list[str]]:
    allowlist_path = root / VALIDATION_GUARDRAIL_ALLOWLIST_RELATIVE
    obfuscated_classes: dict[str, list[str]] = {}
    if not allowlist_path.is_file():
        return obfuscated_classes
    try:
        al_doc = json.loads(allowlist_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        errors.append(f"{VALIDATION_GUARDRAIL_ALLOWLIST_RELATIVE}: invalid JSON: {exc}")
        return obfuscated_classes
    if not isinstance(al_doc, dict):
        errors.append(f"{VALIDATION_GUARDRAIL_ALLOWLIST_RELATIVE}: root must be a JSON object")
        return obfuscated_classes
    if al_doc.get("format") != VALIDATION_GUARDRAIL_ALLOWLIST_FORMAT:
        errors.append(
            f"{VALIDATION_GUARDRAIL_ALLOWLIST_RELATIVE}: format must be "
            f"{VALIDATION_GUARDRAIL_ALLOWLIST_FORMAT!r}"
        )
    raw_obf = al_doc.get("obfuscatedClasses", {})
    if not isinstance(raw_obf, dict):
        errors.append(
            f"{VALIDATION_GUARDRAIL_ALLOWLIST_RELATIVE}: 'obfuscatedClasses' must be an object"
        )
        return obfuscated_classes

    for cls_name, meta in raw_obf.items():
        versions = meta.get("versions") if isinstance(meta, dict) else None
        if (
            not isinstance(cls_name, str)
            or not cls_name.strip()
            or not isinstance(versions, list)
            or not versions
            or not all(isinstance(s, str) and _validate_version_spec(s) for s in versions)
        ):
            errors.append(
                f"{VALIDATION_GUARDRAIL_ALLOWLIST_RELATIVE}: invalid obfuscatedClasses "
                f"entry for {cls_name!r}"
            )
        else:
            obfuscated_classes[cls_name] = versions
    return obfuscated_classes


def _verify_probe_mappings_for_jar(
    version: str,
    jar_path: Path,
    classes_map: dict[str, dict[str, Any]],
    obfuscated_classes: dict[str, list[str]],
    bytecode: Any,
) -> list[str]:
    errors: list[str] = []
    with zipfile.ZipFile(jar_path, "r") as zf:
        entries = set(zf.namelist())
        for key, body in sorted(classes_map.items()):
            resolved_cls = _resolve_versioned_entry(body, version)
            if resolved_cls is None:
                default_cls = body.get("default")
                if isinstance(default_cls, str):
                    default_entry = default_cls.replace(".", "/") + ".class"
                    if default_entry in entries:
                        errors.append(
                            f"{PROBE_HOST_MAPPINGS_RELATIVE} ({version}): '{key}' is marked "
                            f"unavailable (null) but default class {default_cls} exists in JAR"
                        )
                continue
            class_entry = resolved_cls.replace(".", "/") + ".class"
            if class_entry not in entries:
                errors.append(
                    f"{PROBE_HOST_MAPPINGS_RELATIVE} ({version}): '{key}' resolved to "
                    f"{resolved_cls}, which is missing from {version}/Live2D_Cubism.jar"
                )
                continue
            _, _, _, _, parsed_fields, parsed_methods = bytecode.parse_class(zf.read(class_entry))
            field_names = {f[0] for f in parsed_fields}
            method_pairs = {(m[0], m[1]) for m in parsed_methods}
            method_names = {m[0] for m in parsed_methods}

            for fkey, fbody in sorted((body.get("fields") or {}).items()):
                fname = _resolve_versioned_entry(fbody, version)
                if fname is not None and fname not in field_names:
                    errors.append(
                        f"{PROBE_HOST_MAPPINGS_RELATIVE} ({version}): '{key}.fields.{fkey}' "
                        f"resolved to field '{fname}' missing on {resolved_cls}"
                    )
            for mkey, mbody in sorted((body.get("methods") or {}).items()):
                mname = _resolve_versioned_entry(mbody, version)
                if mname is None:
                    continue
                descriptors = mbody.get("descriptors")
                mdesc = (
                    _resolve_versioned_entry(descriptors, version)
                    if isinstance(descriptors, dict)
                    else None
                )
                if mdesc is not None:
                    if (mname, mdesc) not in method_pairs:
                        errors.append(
                            f"{PROBE_HOST_MAPPINGS_RELATIVE} ({version}): '{key}.methods.{mkey}' "
                            f"resolved to {mname}{mdesc} missing on {resolved_cls}"
                        )
                elif mname not in method_names:
                    errors.append(
                        f"{PROBE_HOST_MAPPINGS_RELATIVE} ({version}): '{key}.methods.{mkey}' "
                        f"resolved to method '{mname}' missing on {resolved_cls}"
                    )

        for cls_name, specs in sorted(obfuscated_classes.items()):
            expected_present = any(_version_matches_spec(spec, version) for spec in specs)
            class_entry = cls_name.replace(".", "/") + ".class"
            actually_present = class_entry in entries
            if expected_present and not actually_present:
                errors.append(
                    f"{VALIDATION_GUARDRAIL_ALLOWLIST_RELATIVE} ({version}): allowlisted "
                    f"obfuscated class {cls_name} is missing from {version}/Live2D_Cubism.jar"
                )
            elif not expected_present and actually_present:
                errors.append(
                    f"{VALIDATION_GUARDRAIL_ALLOWLIST_RELATIVE} ({version}): allowlisted "
                    f"obfuscated class {cls_name} exists in {version}/Live2D_Cubism.jar "
                    "but is omitted from its declared version range"
                )
    return errors


HOST_BINDINGS_RELATIVE = "runtime/src/main/resources/dev/turboism/mapping/host-bindings"
HOST_MAPPING_ROOT_RELATIVE = Path("runtime/src/main/resources/dev/turboism/mapping")
HOST_TABLE_BINDINGS_GENERATOR_RELATIVE = "scripts/generate_host_table_bindings.py"


def _collect_referenced_includes(root: Path, target_classes_relative: Path) -> set[str]:
    """Collect all relative include paths declared by host-symbols.json, target-classes, and base-tables."""
    referenced: set[str] = set()
    mapping_root = root / HOST_MAPPING_ROOT_RELATIVE
    candidate_files: list[Path] = []
    host_symbols = mapping_root / "host-symbols.json"
    if host_symbols.is_file():
        candidate_files.append(host_symbols)
    target_dir = root / target_classes_relative
    if target_dir.is_dir():
        candidate_files.extend(sorted(target_dir.glob("*.json")))
    for subdir_name in ("base-tables", "host-symbols"):
        subdir = mapping_root / subdir_name
        if subdir.is_dir():
            candidate_files.extend(sorted(subdir.glob("*.json")))
    for json_path in candidate_files:
        try:
            doc = json.loads(json_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            continue
        if isinstance(doc, dict) and isinstance(doc.get("includes"), list):
            for entry in doc["includes"]:
                if isinstance(entry, str) and entry.strip():
                    referenced.add(entry)
    return referenced


def check_orphan_host_mapping_resources(root: Path, target_classes_relative: Path) -> list[str]:
    """Fail closed when any target-classes, host-bindings, base-tables, or host-symbols shard has no reference."""
    prod_java_dirs = [
        root / "runtime/src/main/java",
        root / "bootstrap/src/main/java",
    ]
    if not any(d.is_dir() for d in prod_java_dirs):
        return []

    java_chunks: list[str] = []
    for base in prod_java_dirs:
        if base.is_dir():
            for java_file in base.rglob("*.java"):
                java_chunks.append(java_file.read_text(encoding="utf-8", errors="replace"))
    java_corpus = "\n".join(java_chunks)

    gen_path = root / HOST_TABLE_BINDINGS_GENERATOR_RELATIVE
    gen_corpus = (
        gen_path.read_text(encoding="utf-8", errors="replace") if gen_path.is_file() else ""
    )
    target_classes_corpus = java_corpus + "\n" + gen_corpus

    failures: list[str] = []

    target_dir = root / target_classes_relative
    if target_dir.is_dir():
        for json_path in sorted(target_dir.glob("*.json")):
            stem = json_path.stem
            if (
                f'"{stem}"' not in target_classes_corpus
                and f'"{stem}.json"' not in target_classes_corpus
                and f"/{stem}.json" not in target_classes_corpus
            ):
                failures.append(
                    f"{target_classes_relative}/{json_path.name}: orphaned target-classes table "
                    "(not referenced by any production Java source or host-table binding generator)"
                )

    bindings_dir = root / HOST_BINDINGS_RELATIVE
    if bindings_dir.is_dir():
        for json_path in sorted(bindings_dir.glob("*.json")):
            stem = json_path.stem
            if (
                f'"{stem}"' not in java_corpus
                and f'"{stem}.json"' not in java_corpus
                and f"/{stem}.json" not in java_corpus
            ):
                failures.append(
                    f"{HOST_BINDINGS_RELATIVE}/{json_path.name}: orphaned host-bindings table "
                    "(not referenced by any production Java source)"
                )

    referenced_includes = _collect_referenced_includes(root, target_classes_relative)
    mapping_root = root / HOST_MAPPING_ROOT_RELATIVE
    for subdir_name, label in (
        ("base-tables", "base-tables"),
        ("host-symbols", "host-symbols domain shard"),
    ):
        subdir = mapping_root / subdir_name
        if not subdir.is_dir():
            continue
        for json_path in sorted(subdir.glob("*.json")):
            include_rel = f"{subdir_name}/{json_path.name}"
            stem = json_path.stem
            if (
                include_rel not in referenced_includes
                and f'"{stem}"' not in java_corpus
                and f'"{include_rel}"' not in java_corpus
            ):
                failures.append(
                    f"{HOST_MAPPING_ROOT_RELATIVE.as_posix()}/{include_rel}: orphaned {label} "
                    "(not referenced by any v3 includes declaration or production Java source)"
                )

    return failures


def check_probe_host_mappings(
    root: Path,
    ordered_versions: list[str],
    cubism_ref: Path | None,
) -> list[str]:
    """Validate probe-host-mappings.json and allowlisted validation obfuscated classes across all reviewed JARs."""
    if not (root / "validation").is_dir():
        return []
    errors: list[str] = []
    classes_map = _load_probe_host_mappings(root, errors)
    obfuscated_classes = _load_validation_obfuscated_classes(root, errors)

    if cubism_ref is None or errors:
        return errors

    bytecode = _load_bytecode_verifier()
    for version in ordered_versions:
        jar_path = cubism_ref / version / "Live2D_Cubism.jar"
        if not jar_path.is_file():
            continue
        errors.extend(
            _verify_probe_mappings_for_jar(
                version, jar_path, classes_map, obfuscated_classes, bytecode
            )
        )
    return errors
