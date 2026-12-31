"""Directory and ZIP plugin validation orchestrators for plugin_cli."""

from __future__ import annotations

import json
import stat
import zipfile
from pathlib import Path
from typing import Any

from ._plugin_cli_ast_audit import _audit_python_sources
from ._plugin_cli_contracts import (
    DISALLOWED_ARCHIVE_EXTENSIONS,
    EXCLUDED_DIR_NAMES,
    EXCLUDED_TOP_LEVEL,
    MANIFEST_FILE,
    MAX_COMPRESSION_RATIO,
    MAX_ENTRIES,
    MAX_MANIFEST_BYTES,
    MAX_UNCOMPRESSED_BYTES,
    MAX_ZIP_BYTES,
    ValidationIssue,
    _match_native_extension_suffix,
    _normalize_relative_path,
    _split_entry,
    is_blocking_issue,
)
from ._plugin_cli_manifest import (
    _validate_manifest_dict,
    _validate_optional_cubism_sidecar,
)


def _match_disallowed_archive_extension(entry_name: str) -> str | None:
    lower = entry_name.lower()
    for ext in sorted(DISALLOWED_ARCHIVE_EXTENSIONS):
        if lower.endswith(ext):
            return ext
    return None


def _is_safe_archive_path(raw_name: str, is_dir: bool) -> bool:
    name = raw_name[:-1] if is_dir and raw_name.endswith("/") else raw_name
    if not name:
        return False
    if "\\" in name or ":" in name or name.startswith("/") or name.endswith("/"):
        return False
    if "\x00" in name or any(ord(ch) < 32 for ch in name):
        return False
    return all(segment not in ("", ".", "..") for segment in name.split("/"))


def _entry_relative_path(manifest: Any) -> set[str]:
    if not isinstance(manifest, dict) or not isinstance(manifest.get("entry"), str):
        return set()
    split = _split_entry(manifest["entry"].strip())
    if split is None:
        return set()
    rel = _normalize_relative_path(split[0])
    return {rel} if rel is not None else set()


def _validate_directory_with_audit(
    plugin_dir: Path,
    *,
    require_turboism_api: bool = False,
    allow_excluded_package_files: bool = False,
    strict_preflight: bool = False,
) -> tuple[list[ValidationIssue], dict[str, Any] | None]:
    """Validate an unpacked Python plugin source directory and return issues plus AST audit report."""
    if not plugin_dir.exists() or not plugin_dir.is_dir():
        return [
            ValidationIssue(
                "PLUGIN_DIR_MISSING", str(plugin_dir), f"Plugin directory not found: {plugin_dir}"
            )
        ], None
    if plugin_dir.is_symlink():
        return [
            ValidationIssue(
                "PLUGIN_DIR_SYMLINK", str(plugin_dir), "Plugin directory must not be a symlink"
            )
        ], None

    manifest_path = plugin_dir / MANIFEST_FILE
    if not manifest_path.exists() or not manifest_path.is_file() or manifest_path.is_symlink():
        return [
            ValidationIssue(
                "PLUGIN_META_MISSING", MANIFEST_FILE, f"Missing regular {MANIFEST_FILE}"
            )
        ], None

    manifest_bytes = manifest_path.read_bytes()
    if len(manifest_bytes) > MAX_MANIFEST_BYTES:
        return [
            ValidationIssue(
                "PLUGIN_META_TOO_LARGE",
                MANIFEST_FILE,
                f"plugin.json exceeds {MAX_MANIFEST_BYTES} bytes",
            )
        ], None

    try:
        manifest = json.loads(manifest_bytes.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        return [
            ValidationIssue("PLUGIN_META_INVALID_JSON", MANIFEST_FILE, f"Invalid UTF-8 JSON: {exc}")
        ], None

    issues: list[ValidationIssue] = []
    relative_files: dict[str, bytes] = {}
    relative_dirs: set[str] = set()
    total_bytes = 0
    entry_count = 0

    for child in sorted(plugin_dir.iterdir()):
        name = child.name
        if name in EXCLUDED_TOP_LEVEL or name.startswith("."):
            continue
        if child.is_symlink():
            issues.append(
                ValidationIssue("ARCHIVE_SYMLINK", name, f"Symbolic links are not allowed: {name}")
            )
            continue
        if child.is_file():
            disallowed_ext = _match_disallowed_archive_extension(name)
            if disallowed_ext is not None:
                if not allow_excluded_package_files:
                    issues.append(
                        ValidationIssue(
                            "ARCHIVE_DISALLOWED_EXTENSION",
                            name,
                            f"Python plugin archive must not contain disallowed file ({disallowed_ext}): {name}",
                        )
                    )
                continue
            native_suffix = _match_native_extension_suffix(name)
            if native_suffix is not None:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_NATIVE_EXTENSION",
                        name,
                        f"Native extension binary ({native_suffix}) detected at '{name}'; submitting to turboism-plugin-directory will flag NATIVE_OR_UNSAFE and require maintainer manual security review",
                        severity="warning",
                    )
                )
            data = child.read_bytes()
            relative_files[name] = data
            total_bytes += len(data)
            entry_count += 1
        elif child.is_dir():
            relative_dirs.add(name)
            for item in sorted(child.rglob("*")):
                rel_parts = item.relative_to(plugin_dir).parts
                if any(part in EXCLUDED_DIR_NAMES for part in rel_parts):
                    continue
                rel = item.relative_to(plugin_dir).as_posix()
                if item.is_symlink():
                    issues.append(
                        ValidationIssue(
                            "ARCHIVE_SYMLINK", rel, f"Symbolic links are not allowed: {rel}"
                        )
                    )
                    continue
                if item.is_dir():
                    relative_dirs.add(rel)
                elif item.is_file():
                    disallowed_ext = _match_disallowed_archive_extension(rel)
                    if disallowed_ext is not None:
                        if not allow_excluded_package_files:
                            issues.append(
                                ValidationIssue(
                                    "ARCHIVE_DISALLOWED_EXTENSION",
                                    rel,
                                    f"Python plugin archive must not contain disallowed file ({disallowed_ext}): {rel}",
                                )
                            )
                        continue
                    native_suffix = _match_native_extension_suffix(rel)
                    if native_suffix is not None:
                        issues.append(
                            ValidationIssue(
                                "ARCHIVE_NATIVE_EXTENSION",
                                rel,
                                f"Native extension binary ({native_suffix}) detected at '{rel}'; submitting to turboism-plugin-directory will flag NATIVE_OR_UNSAFE and require maintainer manual security review",
                                severity="warning",
                            )
                        )
                    data = item.read_bytes()
                    relative_files[rel] = data
                    total_bytes += len(data)
                    entry_count += 1

    if entry_count > MAX_ENTRIES:
        issues.append(
            ValidationIssue(
                "ARCHIVE_TOO_MANY_ENTRIES",
                ".",
                f"Plugin has {entry_count} files (max {MAX_ENTRIES})",
            )
        )
    if total_bytes > MAX_UNCOMPRESSED_BYTES:
        issues.append(
            ValidationIssue(
                "ARCHIVE_TOO_LARGE",
                ".",
                f"Uncompressed plugin size ({total_bytes} bytes) exceeds {MAX_UNCOMPRESSED_BYTES} bytes",
            )
        )

    issues.extend(
        _validate_manifest_dict(
            manifest,
            relative_files,
            relative_dirs,
            require_turboism_api=require_turboism_api,
        )
    )
    issues.extend(_validate_optional_cubism_sidecar(manifest, relative_files, relative_dirs))
    ast_issues, ast_report = _audit_python_sources(
        manifest,
        relative_files,
        strict_preflight=strict_preflight,
        skip_entry_paths=_entry_relative_path(manifest),
    )
    issues.extend(ast_issues)
    return issues, ast_report


def validate_directory(
    plugin_dir: Path,
    *,
    require_turboism_api: bool = False,
    allow_excluded_package_files: bool = False,
    strict_preflight: bool = False,
) -> list[ValidationIssue]:
    """Validate an unpacked Python plugin source directory."""
    issues, _ = _validate_directory_with_audit(
        plugin_dir,
        require_turboism_api=require_turboism_api,
        allow_excluded_package_files=allow_excluded_package_files,
        strict_preflight=strict_preflight,
    )
    return issues


def _validate_zip_with_audit(
    zip_path: Path,
    *,
    require_turboism_api: bool = False,
    strict_preflight: bool = False,
) -> tuple[list[ValidationIssue], dict[str, Any] | None]:
    """Validate a packaged Python plugin ``.zip`` archive and return issues plus AST audit report."""
    if not zip_path.exists() or not zip_path.is_file() or zip_path.is_symlink():
        return [
            ValidationIssue(
                "PLUGIN_ZIP_UNREADABLE",
                str(zip_path),
                f"ZIP file is missing or unreadable: {zip_path}",
            )
        ], None

    zip_size = zip_path.stat().st_size
    if zip_size <= 0 or zip_size > MAX_ZIP_BYTES:
        return [
            ValidationIssue(
                "PLUGIN_ZIP_TOO_LARGE",
                str(zip_path),
                f"Python plugin ZIP must be between 1 byte and {MAX_ZIP_BYTES} bytes",
            )
        ], None

    issues: list[ValidationIssue] = []
    try:
        zf_ctx = zipfile.ZipFile(zip_path, "r")
    except zipfile.BadZipFile as exc:
        return [
            ValidationIssue(
                "PYTHON_PLUGIN_ZIP_INVALID", str(zip_path), f"Invalid ZIP archive: {exc}"
            )
        ], None

    with zf_ctx as zf:
        infos = zf.infolist()
        if len(infos) > MAX_ENTRIES:
            issues.append(
                ValidationIssue(
                    "ARCHIVE_TOO_MANY_ENTRIES",
                    str(zip_path),
                    f"ZIP has {len(infos)} entries (max {MAX_ENTRIES})",
                )
            )

        seen_lower: dict[str, str] = {}
        file_bytes_raw: dict[str, bytes] = {}
        dir_paths_raw: set[str] = set()
        total_uncompressed = 0

        for info in infos:
            is_dir = info.is_dir()
            name = info.filename
            if not _is_safe_archive_path(name, is_dir):
                issues.append(
                    ValidationIssue("ARCHIVE_PATH_UNSAFE", name, f"Unsafe ZIP entry path: {name}")
                )
                continue

            mode = (info.external_attr >> 16) & 0o170000
            if mode == stat.S_IFLNK:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_SYMLINK", name, f"ZIP entry must not be a symlink: {name}"
                    )
                )
                continue

            normalized = name[:-1] if is_dir and name.endswith("/") else name
            lower_key = normalized.lower()
            if lower_key in seen_lower:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_PATH_COLLISION",
                        name,
                        f"Conflicting ZIP entry path: {name} collides with {seen_lower[lower_key]}",
                    )
                )
                continue
            seen_lower[lower_key] = name

            if is_dir:
                dir_paths_raw.add(normalized)
                continue

            disallowed_ext = _match_disallowed_archive_extension(normalized)
            if disallowed_ext is not None:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_DISALLOWED_EXTENSION",
                        name,
                        f"Python plugin archive must not contain disallowed file ({disallowed_ext}): {name}",
                    )
                )
                continue

            native_suffix = _match_native_extension_suffix(normalized)
            if native_suffix is not None:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_NATIVE_EXTENSION",
                        name,
                        f"Native extension binary ({native_suffix}) detected at '{name}'; submitting to turboism-plugin-directory will flag NATIVE_OR_UNSAFE and require maintainer manual security review",
                        severity="warning",
                    )
                )

            total_uncompressed += info.file_size
            if total_uncompressed > MAX_UNCOMPRESSED_BYTES:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_TOO_LARGE",
                        name,
                        f"Uncompressed ZIP size exceeds {MAX_UNCOMPRESSED_BYTES} bytes",
                    )
                )
                return issues, None

            if (
                info.compress_size > 0
                and (info.file_size / info.compress_size) > MAX_COMPRESSION_RATIO
            ):
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_COMPRESSION_RATIO",
                        name,
                        f"Compression ratio for {name} exceeds {MAX_COMPRESSION_RATIO}:1",
                    )
                )
                continue
            if info.compress_size == 0 and info.file_size > 0:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_COMPRESSION_RATIO",
                        name,
                        f"Suspicious zero compressed size with non-empty payload for {name}",
                    )
                )
                continue

            payload = zf.read(info)
            if len(payload) > MAX_UNCOMPRESSED_BYTES:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_TOO_LARGE", name, f"Entry {name} exceeds uncompressed size cap"
                    )
                )
                return issues, None
            file_bytes_raw[normalized] = payload
            parent = normalized.rsplit("/", 1)[0] if "/" in normalized else ""
            while parent:
                dir_paths_raw.add(parent)
                parent = parent.rsplit("/", 1)[0] if "/" in parent else ""

    if any(is_blocking_issue(i) for i in issues):
        return issues, None

    root_prefix = ""
    if MANIFEST_FILE not in file_bytes_raw:
        top_levels = {
            path.split("/", 1)[0]
            for path in (*file_bytes_raw.keys(), *dir_paths_raw)
            if path.split("/", 1)[0] != "__MACOSX"
        }
        if len(top_levels) == 1:
            single = next(iter(top_levels))
            if f"{single}/{MANIFEST_FILE}" in file_bytes_raw:
                root_prefix = f"{single}/"
            else:
                return [
                    ValidationIssue(
                        "PLUGIN_META_MISSING",
                        MANIFEST_FILE,
                        "ZIP archive must contain plugin.json at root or inside a single folder",
                    )
                ], None
        else:
            return [
                ValidationIssue(
                    "PLUGIN_META_MISSING",
                    MANIFEST_FILE,
                    "ZIP archive must contain plugin.json at root or inside a single folder",
                )
            ], None

    relative_files: dict[str, bytes] = {}
    for path, payload in file_bytes_raw.items():
        if root_prefix:
            if path.startswith(root_prefix):
                relative_files[path[len(root_prefix) :]] = payload
        else:
            relative_files[path] = payload

    relative_dirs: set[str] = set()
    for dpath in dir_paths_raw:
        if root_prefix:
            if dpath.startswith(root_prefix):
                trimmed = dpath[len(root_prefix) :]
                if trimmed:
                    relative_dirs.add(trimmed)
        elif dpath:
            relative_dirs.add(dpath)

    manifest_bytes = relative_files.get(MANIFEST_FILE)
    if manifest_bytes is None:
        return [
            ValidationIssue("PLUGIN_META_MISSING", MANIFEST_FILE, "Missing plugin.json in archive")
        ], None
    if len(manifest_bytes) > MAX_MANIFEST_BYTES:
        return [
            ValidationIssue(
                "PLUGIN_META_TOO_LARGE",
                MANIFEST_FILE,
                f"plugin.json exceeds {MAX_MANIFEST_BYTES} bytes",
            )
        ], None

    try:
        manifest = json.loads(manifest_bytes.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        return [
            ValidationIssue("PLUGIN_META_INVALID_JSON", MANIFEST_FILE, f"Invalid UTF-8 JSON: {exc}")
        ], None

    issues.extend(
        _validate_manifest_dict(
            manifest,
            relative_files,
            relative_dirs,
            require_turboism_api=require_turboism_api,
        )
    )
    issues.extend(_validate_optional_cubism_sidecar(manifest, relative_files, relative_dirs))
    ast_issues, ast_report = _audit_python_sources(
        manifest,
        relative_files,
        strict_preflight=strict_preflight,
        skip_entry_paths=_entry_relative_path(manifest),
    )
    issues.extend(ast_issues)
    return issues, ast_report


def validate_zip(
    zip_path: Path,
    *,
    require_turboism_api: bool = False,
    strict_preflight: bool = False,
) -> list[ValidationIssue]:
    """Validate a packaged Python plugin ``.zip`` archive."""
    issues, _ = _validate_zip_with_audit(
        zip_path,
        require_turboism_api=require_turboism_api,
        strict_preflight=strict_preflight,
    )
    return issues


def _validate_target_with_audit(
    target: Path,
    *,
    strict_preflight: bool = False,
) -> tuple[list[ValidationIssue], dict[str, Any] | None]:
    if target.is_file() and target.suffix.lower() == ".zip":
        return _validate_zip_with_audit(target, strict_preflight=strict_preflight)
    return _validate_directory_with_audit(target, strict_preflight=strict_preflight)


def validate_target(target: Path, *, strict_preflight: bool = False) -> list[ValidationIssue]:
    """Validate either a plugin source directory or a ``.zip`` archive."""
    issues, _ = _validate_target_with_audit(target, strict_preflight=strict_preflight)
    return issues
