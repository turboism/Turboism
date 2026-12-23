#!/usr/bin/env python3
"""Vendor pure-Python dependencies and build a validated Turboism Python plugin ZIP."""

from __future__ import annotations

import argparse
import json
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

MAX_ZIP_BYTES = 32 * 1024 * 1024
MAX_UNCOMPRESSED_BYTES = 128 * 1024 * 1024
MAX_ENTRIES = 2048
EXCLUDED_TOP_LEVEL = {".git", ".venv", "dist", "scripts", "__pycache__", ".pytest_cache", ".mypy_cache"}
EXCLUDED_DIR_NAMES = {"__pycache__", ".git", ".pytest_cache", ".mypy_cache"}


def read_requirements(req_path: Path) -> list[str]:
    if not req_path.is_file():
        return []
    lines = []
    for raw in req_path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        lines.append(line)
    return lines


def vendor_dependencies(project_root: Path, vendor_dir: Path, req_path: Path) -> None:
    reqs = read_requirements(req_path)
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


def sanitize_filename(value: str) -> str:
    return re.sub(r"[^A-Za-z0-9._-]", "_", value)


def collect_plugin_files(project_root: Path, vendor_rel: str | None) -> list[tuple[Path, str]]:
    files: list[tuple[Path, str]] = []
    for child in sorted(project_root.iterdir()):
        name = child.name
        if name in EXCLUDED_TOP_LEVEL or name.startswith("."):
            continue
        if name == "requirements.txt":
            continue
        if child.is_symlink():
            raise SystemExit(f"error: symbolic links are not allowed in plugin archives: {child}")
        if child.is_file():
            if child.suffix in {".pyc", ".pyo"}:
                continue
            files.append((child, name))
        elif child.is_dir():
            for item in sorted(child.rglob("*")):
                if any(part in EXCLUDED_DIR_NAMES for part in item.relative_to(project_root).parts):
                    continue
                if item.is_symlink():
                    raise SystemExit(f"error: symbolic links are not allowed in plugin archives: {item}")
                if item.is_file():
                    if item.suffix in {".pyc", ".pyo"}:
                        continue
                    rel = item.relative_to(project_root).as_posix()
                    files.append((item, rel))
    if vendor_rel:
        vendor_path = project_root / vendor_rel
        if not vendor_path.is_dir():
            raise SystemExit(f"error: declared vendorDir does not exist: {vendor_rel}")
    return files


def build_plugin_zip(project_root: Path, *, skip_vendor: bool) -> Path:
    manifest_path = project_root / "plugin.json"
    if not manifest_path.is_file():
        raise SystemExit(f"error: missing {manifest_path}")
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    plugin_id = str(manifest.get("id") or "").strip()
    version = str(manifest.get("version") or "").strip()
    if not plugin_id or not version:
        raise SystemExit("error: plugin.json must define non-empty 'id' and 'version'")

    python_cfg = manifest.get("python")
    vendor_rel: str | None = None
    if isinstance(python_cfg, dict):
        raw_vendor = str(python_cfg.get("vendorDir") or "vendor").strip()
        vendor_dir = (project_root / raw_vendor).resolve()
        project_root_resolved = project_root.resolve()
        if vendor_dir == project_root_resolved or not vendor_dir.is_relative_to(project_root_resolved):
            raise SystemExit(f"error: python.vendorDir escapes project root: {raw_vendor}")
        vendor_rel = vendor_dir.relative_to(project_root_resolved).as_posix()
        if not skip_vendor:
            vendor_dependencies(project_root, vendor_dir, project_root / "requirements.txt")
        elif not vendor_dir.exists():
            vendor_dir.mkdir(parents=True, exist_ok=True)

    files = collect_plugin_files(project_root, vendor_rel)
    dir_entries: list[str] = []
    if vendor_rel:
        vendor_prefix = f"{vendor_rel}/"
        if not any(rel.startswith(vendor_prefix) for _, rel in files):
            dir_entries.append(vendor_prefix)

    total_entries = len(files) + len(dir_entries)
    if total_entries > MAX_ENTRIES:
        raise SystemExit(f"error: archive has {total_entries} entries, exceeding limit of {MAX_ENTRIES}")

    dist_dir = project_root / "dist"
    dist_dir.mkdir(parents=True, exist_ok=True)
    archive_name = f"{sanitize_filename(plugin_id)}-{sanitize_filename(version)}.zip"
    zip_path = dist_dir / archive_name

    total_uncompressed = 0
    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for dir_entry in dir_entries:
            zf.writestr(dir_entry, b"")
        for src, rel in files:
            data = src.read_bytes()
            total_uncompressed += len(data)
            if total_uncompressed > MAX_UNCOMPRESSED_BYTES:
                raise SystemExit(
                    f"error: uncompressed archive size exceeds {MAX_UNCOMPRESSED_BYTES // (1024 * 1024)} MiB"
                )
            zf.writestr(rel, data)

    zip_size = zip_path.stat().st_size
    if zip_size > MAX_ZIP_BYTES:
        zip_path.unlink(missing_ok=True)
        raise SystemExit(f"error: compressed ZIP exceeds {MAX_ZIP_BYTES // (1024 * 1024)} MiB")

    print(f"Built {zip_path} ({len(files)} files, {zip_size} bytes)")
    return zip_path


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--skip-vendor",
        action="store_true",
        help="Skip running pip install into vendor/ and package existing files as-is.",
    )
    args = parser.parse_args()
    project_root = Path(__file__).resolve().parent.parent
    build_plugin_zip(project_root, skip_vendor=args.skip_vendor)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
