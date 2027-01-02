#!/usr/bin/env python3
"""Generate the static Java SDK dispatch table and Pythonic ``turboism`` SDK + ``.pyi`` stubs.

Thin CLI entrypoint and compatibility facade re-exporting the decomposed internal modules under
``scripts/python_sdk_gen/`` so Gradle tasks and existing test imports remain 100% compatible.

Single source of truth: the compiled ``:sdk`` classes (``dev.turboism.sdk.**``), parsed directly from
bytecode using ``scripts/sdk-api`` without runtime reflection.
"""

from __future__ import annotations

import argparse
import sys
import types
from pathlib import Path
from typing import Any

_ROOT_CANDIDATE = next(
    (
        p
        for p in Path(__file__).resolve().parents
        if (p / "gradle/common-java.gradle.kts").is_file()
        or ((p / "settings.gradle.kts").is_file() and (p / "scripts").is_dir())
    ),
    None,
)
if _ROOT_CANDIDATE is None:
    raise ValueError(f"no Turboism repository root above {Path(__file__).resolve()}")
ROOT: Path = _ROOT_CANDIDATE
_SCRIPTS_DIR = str(ROOT / "scripts")
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
_SDK_API_DIR = str(ROOT / "scripts" / "sdk-api")
if _SDK_API_DIR not in sys.path:
    sys.path.insert(0, _SDK_API_DIR)

from python_sdk_gen import (
    constants as _constants,
)
from python_sdk_gen import (
    java_render as _java_render,
)
from python_sdk_gen import (
    javadoc as _javadoc,
)
from python_sdk_gen import (
    jvm_types as _jvm_types,
)
from python_sdk_gen import (
    manifests as _manifests,
)
from python_sdk_gen import (
    model as _model,
)
from python_sdk_gen import (
    packaging as _packaging,
)
from python_sdk_gen import (
    python_class_render as _python_class_render,
)
from python_sdk_gen import (
    python_method_render as _python_method_render,
)
from python_sdk_gen import (
    python_render as _python_render,
)
from python_sdk_gen import (
    python_types as _python_types,
)
from python_sdk_gen.java_render import render_java_dispatcher
from python_sdk_gen.javadoc import extract_javadoc_catalog, load_javadoc_catalog
from python_sdk_gen.manifests import (
    DEFAULT_PERMISSION_POLICY_PATH,
    DEFAULT_READ_ONLY_MANIFEST_PATH,
    load_permission_policy_manifests,
    load_static_permission_manifest,
    serialize_static_permission_manifest,
    validate_static_permission_manifest,
)
from python_sdk_gen.model import collect_sdk_model
from python_sdk_gen.packaging import render_pyproject_dist
from python_sdk_gen.python_render import render_python_sdk_package

_SUBMODULES: tuple[types.ModuleType, ...] = (
    _constants,
    _jvm_types,
    _manifests,
    _model,
    _java_render,
    _javadoc,
    _python_types,
    _python_method_render,
    _python_class_render,
    _python_render,
    _packaging,
)

# Re-export public and internal symbols from the decomposed submodules onto this facade
# so existing callers and unit tests importing from ``generate_python_sdk`` remain compatible.
_facade_globals: dict[str, Any] = globals()
for _sub_mod in _SUBMODULES:
    for _attr_name, _attr_val in vars(_sub_mod).items():
        if _attr_name.startswith("__") and _attr_name.endswith("__"):
            continue
        if isinstance(_attr_val, types.ModuleType):
            continue
        if _attr_name not in _facade_globals:
            _facade_globals[_attr_name] = _attr_val


def main() -> int:
    """Parse CLI arguments and generate the Java dispatcher, Python SDK package, and PyPI wheel."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--sdk-input", type=Path, required=True, help="Compiled :sdk classes dir or JAR"
    )
    parser.add_argument(
        "--java-output",
        type=Path,
        required=True,
        help="Output GeneratedSdkDispatcher.java",
    )
    parser.add_argument(
        "--python-output-dir",
        type=Path,
        required=True,
        help="Output directory for turboism Python package",
    )
    parser.add_argument(
        "--pypi-dist-dir",
        type=Path,
        default=None,
        help="Optional output directory for standalone PEP 621 PyPI package",
    )
    parser.add_argument(
        "--version",
        type=str,
        default="0.70.17",
        help="SDK version string for pyproject.toml",
    )
    parser.add_argument(
        "--sdk-source-dir",
        type=Path,
        default=None,
        help="Optional :sdk/src/main/java directory for DocTrees Javadoc extraction",
    )
    parser.add_argument(
        "--javadoc-catalog",
        type=Path,
        default=None,
        help="Optional pre-extracted JSON Javadoc catalog",
    )
    parser.add_argument(
        "--javadoc-catalog-output",
        type=Path,
        default=None,
        help="Optional output path to persist extracted JSON Javadoc catalog",
    )
    parser.add_argument(
        "--permission-policy",
        type=Path,
        default=DEFAULT_PERMISSION_POLICY_PATH,
        help="Unified SDK permission policy JSON (single source of truth for service/entity readOnly, staticMethods, threadAffinity)",
    )
    parser.add_argument(
        "--read-only-manifest",
        type=Path,
        default=DEFAULT_READ_ONLY_MANIFEST_PATH,
        help="Declarative JSON manifest classifying non-policy SDK method read-only status",
    )
    parser.add_argument(
        "--thread-affinity-manifest",
        type=Path,
        default=None,
        help="Optional override JSON manifest classifying SDK method UI-thread affinity exceptions (defaults to --permission-policy)",
    )
    parser.add_argument(
        "--static-permission-manifest",
        type=Path,
        default=None,
        help="Optional override JSON manifest declaring static SDK method permissions (defaults to --permission-policy)",
    )
    parser.add_argument(
        "--static-permission-manifest-output",
        type=Path,
        default=None,
        help="Optional output path to write the validated static permission manifest resource",
    )
    args = parser.parse_args()

    javadoc_catalog: dict[str, Any] | None = None
    if args.javadoc_catalog is not None:
        javadoc_catalog = load_javadoc_catalog(args.javadoc_catalog)
    elif args.sdk_source_dir is not None:
        javadoc_catalog = extract_javadoc_catalog(args.sdk_source_dir, args.javadoc_catalog_output)

    policy_manifests = load_permission_policy_manifests(args.permission_policy)
    admitted_classes, members, constants_by_owner, by_name = collect_sdk_model(
        args.sdk_input,
        javadoc_catalog=javadoc_catalog,
        read_only_manifest=args.read_only_manifest,
        thread_affinity_manifest=args.thread_affinity_manifest,
        permission_policy=policy_manifests,
        validate_manifest=True,
    )
    static_manifest = (
        load_static_permission_manifest(args.static_permission_manifest)
        if args.static_permission_manifest is not None
        else policy_manifests.static_permission_manifest
    )
    validate_static_permission_manifest(
        members,
        by_name,
        static_manifest,
        permission_policy_path=args.permission_policy,
    )
    if args.static_permission_manifest_output is not None:
        args.static_permission_manifest_output.parent.mkdir(parents=True, exist_ok=True)
        args.static_permission_manifest_output.write_text(
            serialize_static_permission_manifest(static_manifest),
            encoding="utf-8",
        )
    render_java_dispatcher(admitted_classes, members, args.java_output)
    render_python_sdk_package(
        admitted_classes,
        members,
        constants_by_owner,
        args.python_output_dir,
        javadoc_catalog=javadoc_catalog,
        all_by_name=by_name,
    )
    if args.pypi_dist_dir is not None:
        render_pyproject_dist(args.pypi_dist_dir, args.python_output_dir, args.version)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
