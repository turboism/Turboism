"""Deterministic plugin ZIP packaging and pure-Python dependency vendoring for plugin_cli."""

from __future__ import annotations

import hashlib
import json
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

from ._plugin_cli_contracts import (
    DETERMINISTIC_ZIP_TIMESTAMP,
    EXCLUDED_DIR_NAMES,
    EXCLUDED_FILE_SUFFIXES,
    EXCLUDED_TOP_LEVEL,
    MANIFEST_FILE,
    POSIX_DIR_MODE,
    POSIX_FILE_MODE,
    _normalize_relative_path,
    is_blocking_issue,
)
from ._plugin_cli_validate import validate_directory, validate_zip


def _sanitize_filename(value: str) -> str:
    return re.sub(r"[^A-Za-z0-9._-]", "_", value)


def _read_requirements(req_path: Path) -> list[str]:
    if not req_path.is_file():
        return []
    lines: list[str] = []
    for raw in req_path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        lines.append(line)
    return lines


def _vendor_dependencies(project_root: Path, vendor_dir: Path, req_path: Path) -> None:
    reqs = _read_requirements(req_path)
    if vendor_dir.exists():
        shutil.rmtree(vendor_dir)
    vendor_dir.mkdir(parents=True, exist_ok=True)
    if not reqs:
        return
    cmd = [
        sys.executable,
        "-m",
        "pip",
        "install",
        "--only-binary=:all:",
        "--platform",
        "any",
        "--implementation",
        "py",
        "--abi",
        "none",
        "--no-compile",
        "--upgrade",
        "--target",
        str(vendor_dir),
        "-r",
        str(req_path),
    ]
    subprocess.run(cmd, cwd=project_root, check=True)


def _collect_package_entries(
    project_root: Path, vendor_rel: str | None
) -> tuple[list[tuple[str, bytes]], list[str]]:
    file_entries: list[tuple[str, bytes]] = []
    dir_entries: set[str] = set()

    for child in sorted(project_root.iterdir()):
        name = child.name
        if name in EXCLUDED_TOP_LEVEL or name.startswith("."):
            continue
        if child.is_symlink():
            raise ValueError(f"Symbolic links are not allowed in plugin archives: {child}")
        if child.is_file():
            if child.suffix.lower() in EXCLUDED_FILE_SUFFIXES:
                continue
            file_entries.append((name, child.read_bytes()))
        elif child.is_dir():
            has_files = False
            for item in sorted(child.rglob("*")):
                rel_parts = item.relative_to(project_root).parts
                if any(part in EXCLUDED_DIR_NAMES for part in rel_parts):
                    continue
                if item.is_symlink():
                    raise ValueError(f"Symbolic links are not allowed in plugin archives: {item}")
                if item.is_file():
                    if item.suffix.lower() in EXCLUDED_FILE_SUFFIXES:
                        continue
                    rel = item.relative_to(project_root).as_posix()
                    file_entries.append((rel, item.read_bytes()))
                    has_files = True
            if not has_files and vendor_rel and name == vendor_rel.split("/", 1)[0]:
                dir_entries.add(vendor_rel.rstrip("/") + "/")

    if vendor_rel:
        norm_vendor = vendor_rel.strip("/")
        if not any(rel.startswith(norm_vendor + "/") for rel, _ in file_entries):
            dir_entries.add(norm_vendor + "/")

    file_entries.sort(key=lambda item: item[0])
    return file_entries, sorted(dir_entries)


def package_plugin(
    project_root: Path,
    *,
    output: Path | None = None,
    skip_vendor: bool = False,
    write_sha256: bool = True,
    strict_preflight: bool = False,
) -> tuple[Path, str]:
    """Validate and package a Python plugin directory into a deterministic ``.zip`` and ``.sha256``."""
    project_root = project_root.resolve()
    manifest_path = project_root / MANIFEST_FILE
    if not manifest_path.is_file():
        raise ValueError(f"Missing {MANIFEST_FILE} in {project_root}")

    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    python_cfg = manifest.get("python")
    vendor_rel: str | None = None
    if isinstance(python_cfg, dict) and python_cfg.get("vendorDir") is not None:
        raw_vendor = str(python_cfg["vendorDir"]).strip()
        norm_vendor = _normalize_relative_path(raw_vendor)
        if norm_vendor is None:
            raise ValueError(
                f"python.vendorDir must be a safe relative path inside the plugin: {raw_vendor}"
            )
        vendor_rel = norm_vendor
        vendor_dir = project_root / norm_vendor
        if not skip_vendor:
            _vendor_dependencies(project_root, vendor_dir, project_root / "requirements.txt")
        elif not vendor_dir.exists():
            vendor_dir.mkdir(parents=True, exist_ok=True)

    issues = validate_directory(
        project_root,
        require_turboism_api=True,
        allow_excluded_package_files=True,
        strict_preflight=strict_preflight,
    )
    blocking_issues = [i for i in issues if is_blocking_issue(i)]
    if blocking_issues:
        formatted = "\n".join(f"  [{i.code}] {i.path}: {i.message}" for i in blocking_issues)
        raise ValueError(f"Plugin validation failed before packaging:\n{formatted}")

    plugin_id = str(manifest["id"]).strip()
    version = str(manifest["version"]).strip()
    if output is None:
        dist_dir = project_root / "dist"
        dist_dir.mkdir(parents=True, exist_ok=True)
        zip_path = dist_dir / f"{_sanitize_filename(plugin_id)}-{_sanitize_filename(version)}.zip"
    else:
        zip_path = output.resolve()
        zip_path.parent.mkdir(parents=True, exist_ok=True)

    file_entries, dir_entries = _collect_package_entries(project_root, vendor_rel)
    all_entries: list[tuple[str, bytes | None]] = [
        *((d, None) for d in dir_entries),
        *((name, payload) for name, payload in file_entries),
    ]
    all_entries.sort(key=lambda item: item[0])

    tmp_path = zip_path.with_suffix(zip_path.suffix + ".tmp")
    with zipfile.ZipFile(tmp_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for arcname, payload in all_entries:
            info = zipfile.ZipInfo(arcname, date_time=DETERMINISTIC_ZIP_TIMESTAMP)
            info.create_system = 3
            if payload is None:
                info.compress_type = zipfile.ZIP_STORED
                info.external_attr = POSIX_DIR_MODE
                zf.writestr(info, b"")
            else:
                info.compress_type = zipfile.ZIP_DEFLATED
                info.external_attr = POSIX_FILE_MODE
                zf.writestr(info, payload)

    zip_issues = validate_zip(
        tmp_path, require_turboism_api=True, strict_preflight=strict_preflight
    )
    blocking_zip_issues = [i for i in zip_issues if is_blocking_issue(i)]
    if blocking_zip_issues:
        tmp_path.unlink(missing_ok=True)
        formatted = "\n".join(f"  [{i.code}] {i.path}: {i.message}" for i in blocking_zip_issues)
        raise ValueError(f"Packaged ZIP failed post-build validation:\n{formatted}")

    tmp_path.replace(zip_path)
    digest = hashlib.sha256(zip_path.read_bytes()).hexdigest()
    if write_sha256:
        sha_path = Path(f"{zip_path}.sha256")
        sha_path.write_text(f"{digest}  {zip_path.name}\n", encoding="utf-8")
    return zip_path, digest
