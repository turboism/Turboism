"""CLI argument parsing and subcommand dispatch for turboism-plugin."""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
from pathlib import Path
from typing import Any

from ._plugin_cli_contracts import (
    ALLOWED_ENV_UI,
    DEFAULT_SDK_VERSION,
    OFFICIAL_CATEGORIES,
    _base_semver,
    is_blocking_issue,
)
from ._plugin_cli_package import package_plugin
from ._plugin_cli_scaffold import _parse_bool, _parse_version_csv, _prompt_value, init_project
from ._plugin_cli_validate import _validate_target_with_audit


def _cmd_init(args: argparse.Namespace) -> int:
    non_interactive = bool(args.yes or not sys.stdin.isatty())
    default_api = f"[{_base_semver(DEFAULT_SDK_VERSION)},)"

    plugin_id = args.id or _prompt_value(
        "Plugin ID", "com.example.my-python-plugin", non_interactive
    )
    name = args.name or _prompt_value("Plugin name", "My Python Plugin", non_interactive)
    description = args.description or _prompt_value(
        "Description", "Starter full-lifecycle Python plugin for Turboism.", non_interactive
    )
    module_path = args.module or _prompt_value("Entry module", "main.py", non_interactive)
    class_name = args.class_name or _prompt_value(
        "Entry class name", "StarterPlugin", non_interactive
    )
    author = args.author or _prompt_value("Author", "Your Name", non_interactive)
    license_name = args.license or _prompt_value("License", "MIT", non_interactive)
    if args.requires_cubism is not None:
        requires_cubism = args.requires_cubism
    else:
        raw_rc = _prompt_value("Requires Cubism Editor (true/false)", "true", non_interactive)
        requires_cubism = _parse_bool(raw_rc)
    ui = args.ui or ("swing" if requires_cubism else "none")
    requires_python = args.requires_python or _prompt_value(
        "Requires Python (PEP 440)", ">=3.10", non_interactive
    )
    vendor_dir = args.vendor_dir or "vendor"
    turboism_api = args.turboism_api or default_api
    category = args.category or "workflow"

    try:
        cubism_versions = (
            _parse_version_csv(args.cubism_versions) if args.cubism_versions is not None else None
        )
        full_feature_versions = (
            _parse_version_csv(args.full_feature_versions)
            if args.full_feature_versions is not None
            else None
        )
        out_dir = init_project(
            Path(args.dir).resolve(),
            plugin_id=plugin_id,
            name=name,
            description=description,
            module_path=module_path,
            class_name=class_name,
            author=author,
            license_name=license_name,
            requires_cubism=requires_cubism,
            ui=ui,
            requires_python=requires_python,
            vendor_dir=vendor_dir,
            turboism_api=turboism_api,
            category=category,
            cubism_versions=cubism_versions,
            full_feature_versions=full_feature_versions,
        )
    except ValueError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1

    print(f"Initialized Turboism Python plugin '{plugin_id}' in {out_dir}")
    return 0


def _cmd_validate(args: argparse.Namespace) -> int:
    target = Path(args.target).resolve()
    strict_preflight = bool(getattr(args, "strict_preflight", False))
    findings, ast_audit = _validate_target_with_audit(target, strict_preflight=strict_preflight)
    errors = [i for i in findings if is_blocking_issue(i)]
    warnings = [i for i in findings if not is_blocking_issue(i)]
    if args.json:
        payload: dict[str, Any] = {
            "valid": len(errors) == 0,
            "target": str(target),
            "issues": [
                {"code": i.code, "path": i.path, "message": i.message, "severity": i.severity}
                for i in errors
            ],
            "warnings": [
                {"code": w.code, "path": w.path, "message": w.message, "severity": w.severity}
                for w in warnings
            ],
        }
        if ast_audit is not None:
            payload["astAudit"] = ast_audit
        print(json.dumps(payload, indent=2))
    else:
        for warning in warnings:
            print(
                f"WARN [{warning.code}] {warning.path}: {warning.message}",
                file=sys.stderr,
            )
        if errors:
            for issue in errors:
                print(f"FAIL [{issue.code}] {issue.path}: {issue.message}", file=sys.stderr)
        else:
            print(f"PASS {target}")
    return 0 if not errors else 1


def _cmd_package(args: argparse.Namespace) -> int:
    try:
        zip_path, digest = package_plugin(
            Path(args.source_dir),
            output=Path(args.output) if args.output else None,
            skip_vendor=bool(args.skip_vendor),
            write_sha256=not bool(args.no_sha256),
            strict_preflight=bool(getattr(args, "strict_preflight", False)),
        )
    except (ValueError, OSError, subprocess.CalledProcessError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1

    size = zip_path.stat().st_size
    print(f"Built {zip_path} ({size} bytes, sha256={digest})")
    return 0


def build_parser() -> argparse.ArgumentParser:
    """Construct the ``turboism-plugin`` CLI argument parser."""
    parser = argparse.ArgumentParser(
        prog="turboism-plugin",
        description="Scaffold, validate, and package Turboism Python plugins.",
    )
    parser.add_argument(
        "--version", action="version", version=f"turboism-plugin {DEFAULT_SDK_VERSION}"
    )
    sub = parser.add_subparsers(dest="command", required=True)

    p_init = sub.add_parser("init", help="Initialize or re-identify a Python plugin project.")
    p_init.add_argument(
        "--dir", default=".", help="Target project directory (default: current directory)"
    )
    p_init.add_argument("--id", help="Reverse-domain plugin ID (e.g. com.example.my-plugin)")
    p_init.add_argument("--name", help="Human-readable plugin display name")
    p_init.add_argument("--description", help="Short plugin description")
    p_init.add_argument("--module", help="Entry Python module path (e.g. main.py)")
    p_init.add_argument("--class-name", help="Entry plugin class name (e.g. StarterPlugin)")
    p_init.add_argument("--author", help="Plugin author name")
    p_init.add_argument("--license", help="Plugin license identifier (e.g. MIT)")
    p_init.add_argument(
        "--requires-cubism",
        nargs="?",
        const=True,
        type=_parse_bool,
        default=None,
        help="Explicit environment.requiresCubism (true/false; omit value for true)",
    )
    p_init.add_argument(
        "--cubism-versions",
        help="Comma-separated supported Cubism Editor versions for cubism-versions.json",
    )
    p_init.add_argument(
        "--full-feature-versions",
        help="Comma-separated full-feature Cubism Editor versions (subset of --cubism-versions)",
    )
    p_init.add_argument(
        "--ui", choices=sorted(ALLOWED_ENV_UI), help="Explicit environment.ui (none/swing/embedded)"
    )
    p_init.add_argument(
        "--requires-python", help="PEP 440 Python version constraint (default: >=3.10)"
    )
    p_init.add_argument("--vendor-dir", help="Relative vendor directory path (default: vendor)")
    p_init.add_argument("--turboism-api", help="Turboism API version range (default: [<sdk>,))")
    p_init.add_argument(
        "--category", choices=sorted(OFFICIAL_CATEGORIES), help="Official plugin category"
    )
    p_init.add_argument(
        "-y",
        "--yes",
        "--non-interactive",
        dest="yes",
        action="store_true",
        help="Do not prompt interactively",
    )
    p_init.set_defaults(func=_cmd_init)

    p_val = sub.add_parser(
        "validate", help="Validate a plugin source directory or packaged .zip archive."
    )
    p_val.add_argument(
        "target", nargs="?", default=".", help="Plugin directory or .zip file (default: .)"
    )
    p_val.add_argument("--json", action="store_true", help="Emit validation results as JSON")
    p_val.add_argument(
        "--strict-preflight",
        action="store_true",
        help="Treat undeclared AST capability findings as blocking errors (exit non-zero)",
    )
    p_val.set_defaults(func=_cmd_validate)

    p_pkg = sub.add_parser(
        "package", help="Validate and build a deterministic plugin .zip and .sha256 sidecar."
    )
    p_pkg.add_argument(
        "source_dir", nargs="?", default=".", help="Plugin source directory (default: .)"
    )
    p_pkg.add_argument("-o", "--output", help="Output .zip path (default: dist/<id>-<version>.zip)")
    p_pkg.add_argument(
        "--skip-vendor", action="store_true", help="Skip running pip install into vendorDir"
    )
    p_pkg.add_argument(
        "--no-sha256", action="store_true", help="Do not write a .sha256 sidecar file"
    )
    p_pkg.add_argument(
        "--strict-preflight",
        action="store_true",
        help="Block packaging when undeclared AST capability findings are detected",
    )
    p_pkg.set_defaults(func=_cmd_package)

    return parser


def main(argv: list[str] | None = None) -> int:
    """Entry point for ``turboism-plugin`` and ``python -m turboism.plugin_cli``."""
    parser = build_parser()
    args = parser.parse_args(argv)
    return int(args.func(args))
