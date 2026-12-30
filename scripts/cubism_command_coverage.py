#!/usr/bin/env python3
"""Verify Cubism Editor command catalogs, feature timeline boundaries, and 21-JAR CMD_* constants."""

from __future__ import annotations

import json
import re
import struct
import sys
import zipfile
from pathlib import Path
from typing import Any

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.versions import cubism_version_key

VERSION_BOUNDARIES_RELATIVE = Path("compatibility/cubism/version-boundaries.json")
EDITOR_FILE_COMMAND_RELATIVE = Path(
    "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorFileCommand.java"
)
EDITOR_COMMAND_RELATIVE = Path(
    "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java"
)
EDITOR_PARAM_COMMAND_RELATIVE = Path(
    "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorParameterizedCommand.java"
)
NATIVE_EDITOR_COMMAND_IDS_RELATIVE = Path(
    "runtime/src/main/resources/dev/turboism/adapter/cubism/command/native-editor-command-ids.json"
)
COMMAND_CONSTANTS_MANIFEST_RELATIVE = Path(
    "scripts/verification-sources/cubism-command-constants.json"
)
OFFICIAL_TIMELINE_RELATIVE = Path("compatibility/cubism/official-feature-timeline.json")
NATIVE_COMMAND_IDS_FORMAT = "turboism.native-editor-command-ids/v1"
COMMAND_CONSTANTS_FORMAT = "turboism.cubism-command-constants/v1"
ENUM_CONST_RE = re.compile(r"^ {4}([A-Z][A-Z0-9_]*)\(", re.M)

# Pre-existing parameterized command timeline entries that document a 5.3.00 extension,
# rename, or backport of a command whose SDK enum admits 5.0.00+.
TIMELINE_PARAM_COMMAND_EXCEPTIONS = frozenset(
    {
        ("model-statistics-offscreen-depth", "EditorParameterizedCommand.MODELING_STATISTICS"),
        ("fade-setting-copy-and-label-rename", "EditorParameterizedCommand.FADE_SETTING"),
        ("fade-setting-copy-and-label-rename", "EditorParameterizedCommand.REFLECT_FADE"),
        (
            "fade-setting-copy-and-label-rename",
            "EditorParameterizedCommand.SHOW_SHOW_LABEL_COPY_DIALOG",
        ),
    }
)


def _parse_enum_constants(path: Path) -> list[str]:
    text = path.read_text(encoding="utf-8")
    body = text[: text.rindex(";")] if ";" in text else text
    return ENUM_CONST_RE.findall(body)


def _extract_constant_pool_cmd_strings(class_bytes: bytes) -> set[str]:
    """Extract all CONSTANT_String entries starting with ``CMD_`` from a JVM classfile."""
    if len(class_bytes) < 10 or class_bytes[:4] != b"\xca\xfe\xba\xbe":
        return set()
    offset = 8
    cp_count = struct.unpack_from(">H", class_bytes, offset)[0]
    offset += 2
    cp: list[tuple[str | int, Any] | None] = [None] * cp_count
    idx = 1
    while idx < cp_count:
        tag = class_bytes[offset]
        offset += 1
        if tag == 1:
            length = struct.unpack_from(">H", class_bytes, offset)[0]
            offset += 2
            cp[idx] = ("utf8", class_bytes[offset : offset + length].decode("utf-8", "replace"))
            offset += length
        elif tag in (3, 4):
            offset += 4
        elif tag in (5, 6):
            offset += 8
            idx += 1
        elif tag in (7, 8, 16, 19, 20):
            ref = struct.unpack_from(">H", class_bytes, offset)[0]
            cp[idx] = (tag, ref)
            offset += 2
        elif tag in (9, 10, 11, 12, 17, 18):
            offset += 4
        elif tag == 15:
            offset += 3
        else:
            return set()
        idx += 1
    result: set[str] = set()
    for entry in cp:
        if entry is not None and entry[0] == 8:
            target = entry[1]
            if isinstance(target, int) and 0 <= target < cp_count:
                utf8_entry = cp[target]
                if (
                    utf8_entry is not None
                    and utf8_entry[0] == "utf8"
                    and isinstance(utf8_entry[1], str)
                    and utf8_entry[1].startswith("CMD_")
                ):
                    result.add(utf8_entry[1])
    return result


def _check_native_editor_command_catalog(
    root: Path,
    ordered_versions: list[str],
) -> list[str]:
    """Validate bidirectional consistency of native-editor-command-ids.json and cubism-command-constants.json."""
    editor_cmd_path = root / EDITOR_COMMAND_RELATIVE
    native_ids_path = root / NATIVE_EDITOR_COMMAND_IDS_RELATIVE
    manifest_path = root / COMMAND_CONSTANTS_MANIFEST_RELATIVE

    if not editor_cmd_path.is_file() and not native_ids_path.is_file():
        return []

    failures: list[str] = []
    if editor_cmd_path.is_file() and not native_ids_path.is_file():
        failures.append(
            f"missing {NATIVE_EDITOR_COMMAND_IDS_RELATIVE} required by {EDITOR_COMMAND_RELATIVE}"
        )
        return failures

    try:
        native_doc = json.loads(native_ids_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return [f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: invalid JSON: {exc}"]

    if (
        not isinstance(native_doc, dict)
        or native_doc.get("format") != NATIVE_COMMAND_IDS_FORMAT
        or native_doc.get("schemaVersion") != 1
        or not isinstance(native_doc.get("commands"), dict)
    ):
        return [
            f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: expected format "
            f"{NATIVE_COMMAND_IDS_FORMAT!r}, schemaVersion 1, and 'commands' object"
        ]

    commands_map: dict[str, str] = {}
    seen_native: dict[str, str] = {}
    for key, val in native_doc["commands"].items():
        if not isinstance(key, str) or not isinstance(val, str) or not val.startswith("CMD_"):
            failures.append(
                f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: invalid mapping {key!r} -> {val!r}"
            )
            continue
        if val in seen_native:
            failures.append(
                f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: duplicate native id {val!r} "
                f"for {seen_native[val]!r} and {key!r}"
            )
        seen_native[val] = key
        commands_map[key] = val

    if editor_cmd_path.is_file():
        enum_consts = set(_parse_enum_constants(editor_cmd_path))
        json_consts = set(commands_map)
        missing_in_json = sorted(enum_consts - json_consts)
        extra_in_json = sorted(json_consts - enum_consts)
        if missing_in_json:
            failures.append(
                f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: missing EditorCommand constant(s): "
                f"{', '.join(missing_in_json)}"
            )
        if extra_in_json:
            failures.append(
                f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: unknown EditorCommand constant(s): "
                f"{', '.join(extra_in_json)}"
            )

    if not manifest_path.is_file():
        return failures

    try:
        manifest_doc = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        failures.append(f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: invalid JSON: {exc}")
        return failures

    if (
        not isinstance(manifest_doc, dict)
        or manifest_doc.get("format") != COMMAND_CONSTANTS_FORMAT
        or manifest_doc.get("schemaVersion") != 1
    ):
        failures.append(
            f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: expected format "
            f"{COMMAND_CONSTANTS_FORMAT!r} and schemaVersion 1"
        )
        return failures

    classes_by_ver = manifest_doc.get("commandConstantClassesByVersion")
    if not isinstance(classes_by_ver, dict):
        failures.append(
            f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: 'commandConstantClassesByVersion' must be an object"
        )
    else:
        reviewed_set = set(ordered_versions)
        missing_vers = sorted(reviewed_set - set(classes_by_ver), key=cubism_version_key)
        extra_vers = sorted(set(classes_by_ver) - reviewed_set, key=cubism_version_key)
        if missing_vers:
            failures.append(
                f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: missing reviewed version(s): "
                f"{', '.join(missing_vers)}"
            )
        if extra_vers:
            failures.append(
                f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: unknown version(s): {', '.join(extra_vers)}"
            )

    excluded = manifest_doc.get("excludedCommands")
    if not isinstance(excluded, dict):
        failures.append(
            f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: 'excludedCommands' must be an object"
        )
    else:
        mapped_native = set(commands_map.values())
        param_path = root / EDITOR_PARAM_COMMAND_RELATIVE
        if param_path.is_file():
            mapped_native.update(f"CMD_{c}" for c in _parse_enum_constants(param_path))
        file_path = root / EDITOR_FILE_COMMAND_RELATIVE
        if file_path.is_file():
            mapped_native.update(f"CMD_{c}" for c in _parse_enum_constants(file_path))

        for cmd_name, meta in sorted(excluded.items()):
            if not isinstance(meta, dict) or not str(meta.get("reason", "")).strip():
                failures.append(
                    f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: excluded command {cmd_name!r} "
                    "must specify a non-empty 'reason'"
                )
            if cmd_name in mapped_native:
                failures.append(
                    f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: excluded command {cmd_name!r} "
                    "is already mapped in SDK command enums"
                )

    return failures


def _check_official_feature_timeline_command_versions(
    root: Path,
    ordered_versions: list[str],
    version_boundaries: dict[str, set[str]],
) -> list[str]:
    """Verify official-feature-timeline.json relatedCommands introducedIn matches version-boundaries.json."""
    timeline_path = root / OFFICIAL_TIMELINE_RELATIVE
    if not timeline_path.is_file():
        return []
    try:
        doc = json.loads(timeline_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return [f"{OFFICIAL_TIMELINE_RELATIVE}: invalid JSON: {exc}"]

    features = doc.get("features")
    if not isinstance(features, list):
        return [f"{OFFICIAL_TIMELINE_RELATIVE}: 'features' list is required"]

    failures: list[str] = []
    for feature in features:
        if not isinstance(feature, dict):
            continue
        feature_id = str(feature.get("id", "<unknown>"))
        introduced_in = str(feature.get("introducedIn", "")).strip()
        related_commands = feature.get("relatedCommands")
        if not isinstance(related_commands, list) or not related_commands:
            continue
        for ref in related_commands:
            if not isinstance(ref, str) or "." not in ref:
                continue
            enum_name, const_name = ref.split(".", 1)
            if enum_name not in ("EditorCommand", "EditorParameterizedCommand"):
                continue
            if (feature_id, ref) in TIMELINE_PARAM_COMMAND_EXCEPTIONS:
                continue
            absent = version_boundaries.get(f"command:{const_name}", set())
            present = [v for v in ordered_versions if v not in absent]
            if not present:
                failures.append(
                    f"{OFFICIAL_TIMELINE_RELATIVE}: feature {feature_id!r} references {ref} "
                    "which is absent on all reviewed releases"
                )
                continue
            first_present = present[0]
            if introduced_in != first_present:
                failures.append(
                    f"{OFFICIAL_TIMELINE_RELATIVE}: feature {feature_id!r} declares "
                    f"introducedIn={introduced_in!r} but {ref} first appears in {first_present!r} "
                    f"according to {VERSION_BOUNDARIES_RELATIVE}"
                )
    return failures


def check_command_catalog_coverage(
    root: Path,
    ordered_versions: list[str],
    version_boundaries: dict[str, set[str]],
    cubism_ref: Path | None = None,
) -> list[str]:
    """Run command catalog, timeline, and optional 21-JAR CMD_* verification checks."""
    failures = _check_native_editor_command_catalog(root, ordered_versions)
    failures.extend(
        _check_official_feature_timeline_command_versions(
            root, ordered_versions, version_boundaries
        )
    )
    if cubism_ref is not None:
        failures.extend(
            verify_command_constants_against_jars(
                root, cubism_ref, ordered_versions, version_boundaries
            )
        )
    return failures


check_all = check_command_catalog_coverage


def verify_command_constants_against_jars(
    root: Path,
    cubism_ref: Path,
    ordered_versions: list[str],
    version_boundaries: dict[str, set[str]],
) -> list[str]:
    """Verify all CMD_* constants across all reviewed Cubism JARs against externalized JSON manifests."""
    manifest_path = root / COMMAND_CONSTANTS_MANIFEST_RELATIVE
    native_ids_path = root / NATIVE_EDITOR_COMMAND_IDS_RELATIVE
    if not manifest_path.is_file() or not native_ids_path.is_file():
        return []

    manifest_doc = json.loads(manifest_path.read_text(encoding="utf-8"))
    native_doc = json.loads(native_ids_path.read_text(encoding="utf-8"))
    classes_by_ver: dict[str, str] = manifest_doc.get("commandConstantClassesByVersion", {})
    excluded_cmds: dict[str, Any] = manifest_doc.get("excludedCommands", {})
    legacy_aliases: dict[str, Any] = manifest_doc.get("legacyAliasCommands", {})
    native_commands: dict[str, str] = native_doc.get("commands", {})

    param_path = root / EDITOR_PARAM_COMMAND_RELATIVE
    file_path = root / EDITOR_FILE_COMMAND_RELATIVE
    param_native = (
        {f"CMD_{c}" for c in _parse_enum_constants(param_path)} if param_path.is_file() else set()
    )
    file_native = (
        {f"CMD_{c}" for c in _parse_enum_constants(file_path)} if file_path.is_file() else set()
    )
    mapped_all = set(native_commands.values()) | param_native | file_native

    failures: list[str] = []
    cmds_by_ver: dict[str, set[str]] = {}
    all_jar_cmds: set[str] = set()

    for ver in ordered_versions:
        root_cls = classes_by_ver.get(ver)
        if not root_cls:
            failures.append(
                f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: missing command constant class for {ver}"
            )
            continue
        jar_path = cubism_ref / ver / "Live2D_Cubism.jar"
        if not jar_path.is_file():
            continue
        exact_entry = f"{root_cls}.class"
        inner_prefix = f"{root_cls}$"
        found_root = False
        ver_cmds: set[str] = set()
        with zipfile.ZipFile(jar_path, "r") as zf:
            for entry_name in zf.namelist():
                if entry_name == exact_entry or (
                    entry_name.startswith(inner_prefix) and entry_name.endswith(".class")
                ):
                    if entry_name == exact_entry:
                        found_root = True
                    ver_cmds.update(_extract_constant_pool_cmd_strings(zf.read(entry_name)))
        if not found_root:
            failures.append(
                f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: declared command constant class "
                f"{root_cls!r} not found in {ver}/Live2D_Cubism.jar"
            )
        elif not ver_cmds:
            failures.append(
                f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: declared command constant class "
                f"{root_cls!r} yielded 0 CMD_* constants in {ver}/Live2D_Cubism.jar"
            )
        cmds_by_ver[ver] = ver_cmds
        all_jar_cmds.update(ver_cmds)

    unclassified = sorted(all_jar_cmds - mapped_all - set(excluded_cmds))
    if unclassified:
        failures.append(
            f"unclassified CMD_* constant(s) found across reviewed JARs (map in "
            f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE} / SDK enums or document in "
            f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE} excludedCommands): "
            f"{', '.join(unclassified)}"
        )

    stale_excluded = sorted(set(excluded_cmds) - all_jar_cmds)
    if stale_excluded:
        failures.append(
            f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: stale excludedCommands absent from all "
            f"reviewed JARs: {', '.join(stale_excluded)}"
        )

    if len(cmds_by_ver) == len(ordered_versions):
        for const_name, native_id in sorted(native_commands.items()):
            if native_id in legacy_aliases:
                continue
            actual_absent = {v for v in ordered_versions if native_id not in cmds_by_ver[v]}
            recorded_absent = version_boundaries.get(f"command:{const_name}", set())
            if actual_absent != recorded_absent:
                failures.append(
                    f"{VERSION_BOUNDARIES_RELATIVE}: command:{const_name} ({native_id}) "
                    f"absentOn mismatch against reviewed JARs "
                    f"(recorded={sorted(recorded_absent, key=cubism_version_key)}, "
                    f"actual={sorted(actual_absent, key=cubism_version_key)})"
                )

    return failures
