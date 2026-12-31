"""Pure-Python wheel packaging, PEP 440 versioning, and pyproject.toml distribution rendering."""

from __future__ import annotations

import base64
import hashlib
import json
import re
import shutil
import zipfile
from pathlib import Path

from python_sdk_gen.constants import ROOT
from sdk_api_compat_bridge import resolve_python_plugin_cli_files


def to_pep440_version(version: str) -> str:
    """Convert a Turboism SemVer/channel version string into a canonical PEP 440 version."""

    cleaned = version.strip()
    if cleaned.endswith("-SNAPSHOT"):
        return cleaned[: -len("-SNAPSHOT")] + ".dev0"
    nightly = re.fullmatch(r"(.+)-0\.nightly\.([1-9]\d*)", cleaned)
    if nightly:
        return f"{nightly.group(1)}.dev{nightly.group(2)}"
    pre = re.fullmatch(r"(.+)-(alpha|beta|rc)\.(0|[1-9]\d*)", cleaned)
    if pre:
        tag = {"alpha": "a", "beta": "b", "rc": "rc"}[pre.group(2)]
        return f"{pre.group(1)}{tag}{pre.group(3)}"
    return cleaned


def build_pure_python_wheel(
    dist_dir: Path,
    version: str,
    readme_text: str,
) -> Path:
    """Build a deterministic, PEP 427-compliant pure-Python wheel without external build deps."""
    import csv
    import io

    pep440_version = to_pep440_version(version)
    wheel_dir = dist_dir / "dist"
    if wheel_dir.exists():
        import shutil

        shutil.rmtree(wheel_dir)
    wheel_dir.mkdir(parents=True, exist_ok=True)
    wheel_name = f"turboism_sdk-{pep440_version}-py3-none-any.whl"
    wheel_path = wheel_dir / wheel_name
    dist_info = f"turboism_sdk-{pep440_version}.dist-info"
    src_root = dist_dir / "src"

    metadata = (
        "Metadata-Version: 2.1\n"
        "Name: turboism-sdk\n"
        f"Version: {pep440_version}\n"
        "Summary: Official Pythonic SDK and type stubs for the Turboism Live2D Cubism Editor framework\n"
        "Home-page: https://turboism.dev\n"
        "Author: Turboism Contributors\n"
        "License: AGPL-3.0-only\n"
        "Project-URL: Homepage, https://turboism.dev\n"
        "Project-URL: Repository, https://github.com/turboism/Turboism\n"
        "Project-URL: Issues, https://github.com/turboism/Turboism/issues\n"
        "Keywords: live2d,cubism,turboism,sdk,plugin,automation\n"
        "Classifier: Development Status :: 4 - Beta\n"
        "Classifier: Intended Audience :: Developers\n"
        "Classifier: License :: OSI Approved :: GNU Affero General Public License v3\n"
        "Classifier: Operating System :: Microsoft :: Windows\n"
        "Classifier: Operating System :: POSIX :: Linux\n"
        "Classifier: Programming Language :: Python :: 3\n"
        "Classifier: Programming Language :: Python :: 3.10\n"
        "Classifier: Programming Language :: Python :: 3.11\n"
        "Classifier: Programming Language :: Python :: 3.12\n"
        "Classifier: Programming Language :: Python :: 3.13\n"
        "Classifier: Typing :: Typed\n"
        "Requires-Python: >=3.10\n"
        "Description-Content-Type: text/markdown\n"
        "Provides-Extra: scientific\n"
        'Requires-Dist: numpy>=1.26; extra == "scientific"\n'
        "\n" + readme_text
    )
    wheel_meta = (
        "Wheel-Version: 1.0\n"
        "Generator: turboism-generate-python-sdk\n"
        "Root-Is-Purelib: true\n"
        "Tag: py3-none-any\n"
    )
    entry_points = "[console_scripts]\nturboism-plugin = turboism.plugin_cli:main\n"

    entries: list[tuple[str, bytes]] = []
    for file_path in sorted(p for p in (src_root / "turboism").rglob("*") if p.is_file()):
        arcname = file_path.relative_to(src_root).as_posix()
        entries.append((arcname, file_path.read_bytes()))
    entries.append((f"{dist_info}/METADATA", metadata.encode("utf-8")))
    entries.append((f"{dist_info}/WHEEL", wheel_meta.encode("utf-8")))
    entries.append((f"{dist_info}/entry_points.txt", entry_points.encode("utf-8")))

    record_rows: list[tuple[str, str, str]] = []
    with zipfile.ZipFile(wheel_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for arcname, payload in entries:
            info = zipfile.ZipInfo(arcname, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            zf.writestr(info, payload)
            digest = (
                base64.urlsafe_b64encode(hashlib.sha256(payload).digest())
                .rstrip(b"=")
                .decode("ascii")
            )
            record_rows.append((arcname, f"sha256={digest}", str(len(payload))))

        record_arcname = f"{dist_info}/RECORD"
        record_rows.append((record_arcname, "", ""))
        buf = io.StringIO()
        writer = csv.writer(buf, lineterminator="\n")
        writer.writerows(record_rows)
        record_info = zipfile.ZipInfo(record_arcname, date_time=(1980, 1, 1, 0, 0, 0))
        record_info.compress_type = zipfile.ZIP_DEFLATED
        record_info.external_attr = 0o644 << 16
        zf.writestr(record_info, buf.getvalue().encode("utf-8"))

    return wheel_path


def _validate_python_ast_rules_document(data: object, source_path: Path) -> None:
    """Validate top-level and nested schema/types of python-ast-rules.json before embedding."""
    if not isinstance(data, dict):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): root must be object"
        )
    if data.get("format") != "turboism.python.ast-rules" or data.get("schemaVersion") != 1:
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): unexpected format/schemaVersion"
        )
    quotas = data.get("quotas")
    capabilities = data.get("capabilities")
    rules = data.get("rules")
    if (
        not isinstance(quotas, dict)
        or not isinstance(capabilities, dict)
        or not isinstance(rules, dict)
    ):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): missing quotas/capabilities/rules"
        )

    def _is_pos_int(val: object) -> bool:
        return isinstance(val, int) and not isinstance(val, bool) and val > 0

    def _is_str_list(val: object, *, non_empty: bool = False) -> bool:
        return (
            isinstance(val, list)
            and (not non_empty or len(val) > 0)
            and all(isinstance(item, str) and bool(item) for item in val)
        )

    for key in (
        "maxPythonFileBytes",
        "maxTotalPythonBytes",
        "maxPythonFiles",
        "maxVendoredPythonFiles",
        "maxTotalVendoredPythonBytes",
        "maxAstDepth",
    ):
        if key not in quotas or not _is_pos_int(quotas[key]):
            raise ValueError(
                f"Malformed Python AST rules document ({source_path}): invalid quotas.{key}"
            )
    if (
        not isinstance(quotas.get("defaultVendorDir"), str)
        or not quotas["defaultVendorDir"].strip()
    ):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid quotas.defaultVendorDir"
        )
    if not _is_str_list(quotas.get("pythonSourceExtensions"), non_empty=True):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid quotas.pythonSourceExtensions"
        )

    nested_str_dicts: tuple[tuple[str, tuple[str, ...]], ...] = (
        (
            "categories",
            (
                "processExecution",
                "networkIo",
                "filesystemIo",
                "nativeOrUnsafe",
                "dynamicLoadingOrReflection",
            ),
        ),
        ("riskLevels", ("low", "medium", "high")),
        ("permissions", ("processRun", "networkFetch", "fileRead", "fileWrite", "hostUnsafe")),
    )
    for section_key, required_subkeys in nested_str_dicts:
        section = capabilities.get(section_key)
        if not isinstance(section, dict):
            raise ValueError(
                f"Malformed Python AST rules document ({source_path}): missing capabilities.{section_key}"
            )
        for subkey in required_subkeys:
            if not isinstance(section.get(subkey), str) or not section[subkey]:
                raise ValueError(
                    f"Malformed Python AST rules document ({source_path}): invalid capabilities.{section_key}.{subkey}"
                )
    if not _is_str_list(capabilities.get("highRiskCategories")):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid capabilities.highRiskCategories"
        )
    if not _is_str_list(capabilities.get("undeclaredHighRiskCategories")):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid capabilities.undeclaredHighRiskCategories"
        )
    if not _is_pos_int(capabilities.get("undeclaredHighRiskCountThreshold")):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid capabilities.undeclaredHighRiskCountThreshold"
        )
    rec_perms = capabilities.get("recommendedPermissionsByCategory")
    if not isinstance(rec_perms, dict) or any(
        not isinstance(k, str) or not _is_str_list(v) for k, v in rec_perms.items()
    ):
        raise ValueError(
            f"Malformed Python AST rules document ({source_path}): invalid capabilities.recommendedPermissionsByCategory"
        )

    for key in (
        "processModules",
        "osLikeModules",
        "ioLikeModules",
        "partialSensitiveModules",
        "ioOpenAttrs",
        "asyncioProcessAttrs",
        "asyncioNetworkAttrs",
        "sysDynamicAttrs",
        "operatorDynamicAttrs",
        "tempfileWriteAttrs",
        "osProcessAttrs",
        "filesystemModules",
        "networkModules",
        "nativeUnsafeModules",
        "dynamicModules",
        "dynamicBuiltins",
        "reflectionBuiltins",
        "namespaceReflectionBuiltins",
        "allowedPep263Encodings",
        "sensitiveDunderAttrs",
        "sensitiveFrameAttrs",
        "extraSensitiveBuiltins",
        "osWriteAttrs",
        "osReadAttrs",
        "shutilWriteAttrs",
        "pathlibWriteMethods",
        "pathlibReadMethods",
        "sensitiveWildcardExtraModules",
    ):
        if key not in rules or not _is_str_list(rules[key]):
            raise ValueError(
                f"Malformed Python AST rules document ({source_path}): invalid rules.{key}"
            )
    for key in ("maxAliasPasses", "maxAliasHops"):
        if key not in rules or not _is_pos_int(rules[key]):
            raise ValueError(
                f"Malformed Python AST rules document ({source_path}): invalid rules.{key}"
            )


_RE_RETIRED_PLUGIN_ID = re.compile(r"^dev\.turboism\.plugin\.[a-z0-9-]+$")


def _load_retired_plugin_ids(retired_plugins_path: Path) -> tuple[str, ...]:
    """Load and validate ``packaging/retired-plugins.txt`` matching ``PluginJarContract`` rules."""
    if not retired_plugins_path.is_file():
        raise FileNotFoundError(f"Missing retired plugin manifest: {retired_plugins_path}")
    ids: list[str] = []
    for raw_line in retired_plugins_path.read_text(encoding="utf-8").splitlines():
        entry = raw_line.strip()
        if not _RE_RETIRED_PLUGIN_ID.fullmatch(entry):
            raise ValueError(
                f"Malformed retired plugin manifest ({retired_plugins_path}): "
                f"invalid entry {raw_line!r}"
            )
        if ids and ids[-1] >= entry:
            raise ValueError(
                f"Malformed retired plugin manifest ({retired_plugins_path}): "
                f"entries must be unique and ASCII-sorted (got {entry!r} after {ids[-1]!r})"
            )
        ids.append(entry)
    if not ids:
        raise ValueError(f"Malformed retired plugin manifest ({retired_plugins_path}): empty")
    return tuple(ids)


def render_pyproject_dist(
    dist_dir: Path,
    package_source_dir: Path,
    version: str,
) -> None:
    """Emit a standalone PEP 621 PyPI-ready distribution layout and pure-Python wheel under ``dist_dir``."""

    dist_dir.mkdir(parents=True, exist_ok=True)
    src_pkg = dist_dir / "src" / "turboism"
    if src_pkg.exists():
        shutil.rmtree(src_pkg)
    shutil.copytree(package_source_dir / "turboism", src_pkg)

    cli_src = ROOT / "scripts/python_sdk_template/plugin_cli.py"
    if cli_src.is_file():
        has_cli_submodules = any(
            p.is_file() and p.name != "_plugin_cli_data.py"
            for p in cli_src.parent.glob("_plugin_cli_*.py")
        )
        for cli_file in resolve_python_plugin_cli_files(
            cli_src, require_submodules=has_cli_submodules
        ):
            (src_pkg / cli_file.name).write_bytes(cli_file.read_bytes())

    perm_ids_path = ROOT / "sdk/src/main/resources/dev/turboism/sdk/permission/permission-ids.txt"
    perm_ids: list[str] = []
    if perm_ids_path.is_file():
        for raw_line in perm_ids_path.read_text(encoding="utf-8").splitlines():
            cleaned = raw_line.strip()
            if cleaned and not cleaned.startswith("#"):
                perm_ids.append(cleaned)
    retired_plugin_ids = _load_retired_plugin_ids(ROOT / "packaging/retired-plugins.txt")
    reviewed_releases_path = ROOT / "compatibility/cubism/reviewed-releases.json"
    reviewed_cubism_versions: list[str] = []
    if reviewed_releases_path.is_file():
        reviewed_data = json.loads(reviewed_releases_path.read_text(encoding="utf-8"))
        for release in reviewed_data.get("releases", []):
            if isinstance(release, dict) and isinstance(release.get("version"), str):
                ver = release["version"].strip()
                if ver and ver not in reviewed_cubism_versions:
                    reviewed_cubism_versions.append(ver)
    publish_contract_path = ROOT / "scripts/python_sdk_template/publish-contract.json"
    if not publish_contract_path.is_file():
        raise FileNotFoundError(f"Missing shared publish contract: {publish_contract_path}")
    contract_doc = json.loads(publish_contract_path.read_text(encoding="utf-8"))
    artifacts = contract_doc.get("artifacts") if isinstance(contract_doc, dict) else None
    python_contract = artifacts.get("python") if isinstance(artifacts, dict) else None
    if not isinstance(python_contract, dict):
        raise ValueError(
            f"Malformed publish contract (missing artifacts.python object): {publish_contract_path}"
        )

    required_contract_keys = (
        "maxDescriptorBytes",
        "maxCompressedBytes",
        "maxUncompressedBytes",
        "maxEntries",
        "maxPermissions",
        "maxCubismVersions",
        "maxCompressionRatio",
        "disallowedArchiveExtensions",
        "nativeExtensionSuffixes",
        "admittedSchemaVersions",
        "allowedLanguages",
    )
    missing_contract_keys = [key for key in required_contract_keys if key not in python_contract]
    if missing_contract_keys:
        raise ValueError(
            f"Malformed publish contract ({publish_contract_path}): "
            f"missing artifacts.python keys {', '.join(missing_contract_keys)}"
        )

    max_manifest_bytes = int(python_contract["maxDescriptorBytes"])
    max_zip_bytes = int(python_contract["maxCompressedBytes"])
    max_uncompressed_bytes = int(python_contract["maxUncompressedBytes"])
    max_entries = int(python_contract["maxEntries"])
    max_permissions = int(python_contract["maxPermissions"])
    max_sidecar_versions = int(python_contract["maxCubismVersions"])
    max_compression_ratio = float(python_contract["maxCompressionRatio"])
    disallowed_exts = tuple(str(ext) for ext in python_contract["disallowedArchiveExtensions"])
    native_exts = tuple(str(ext) for ext in python_contract["nativeExtensionSuffixes"])
    allowed_schema_versions = tuple(int(ver) for ver in python_contract["admittedSchemaVersions"])
    allowed_languages = tuple(str(lang) for lang in python_contract["allowedLanguages"])

    cli_data_lines = [
        '"""Build-time metadata for the ``turboism-plugin`` CLI."""',
        "from __future__ import annotations",
        "",
        f"SDK_VERSION: str = {version!r}",
        "KNOWN_PERMISSION_IDS: frozenset[str] = frozenset(",
        "    {",
        *[f"        {pid!r}," for pid in sorted(set(perm_ids))],
        "    }",
        ")",
        "RETIRED_PLUGIN_IDS: frozenset[str] = frozenset(",
        "    {",
        *[f"        {pid!r}," for pid in retired_plugin_ids],
        "    }",
        ")",
        "REVIEWED_CUBISM_VERSIONS: tuple[str, ...] = (",
        *[f"    {ver!r}," for ver in reviewed_cubism_versions],
        ")",
        f"MAX_MANIFEST_BYTES: int = {max_manifest_bytes!r}",
        f"MAX_ZIP_BYTES: int = {max_zip_bytes!r}",
        f"MAX_UNCOMPRESSED_BYTES: int = {max_uncompressed_bytes!r}",
        f"MAX_ENTRIES: int = {max_entries!r}",
        f"MAX_PERMISSIONS: int = {max_permissions!r}",
        f"MAX_SIDECAR_VERSIONS: int = {max_sidecar_versions!r}",
        f"MAX_COMPRESSION_RATIO: float = {max_compression_ratio!r}",
        f"DISALLOWED_ARCHIVE_EXTENSIONS: tuple[str, ...] = {disallowed_exts!r}",
        f"NATIVE_EXTENSION_SUFFIXES: tuple[str, ...] = {native_exts!r}",
        f"ALLOWED_SCHEMA_VERSIONS: tuple[int, ...] = {allowed_schema_versions!r}",
        f"ALLOWED_LANGUAGES: tuple[str, ...] = {allowed_languages!r}",
    ]
    ast_rules_path = ROOT / "scripts/python_sdk_template/python-ast-rules.json"
    if not ast_rules_path.is_file():
        raise FileNotFoundError(f"Missing shared Python AST rules: {ast_rules_path}")
    ast_rules_doc = json.loads(ast_rules_path.read_text(encoding="utf-8"))
    _validate_python_ast_rules_document(ast_rules_doc, ast_rules_path)
    cli_data_lines.append(f"PYTHON_AST_RULES: dict[str, object] = {ast_rules_doc!r}")
    cli_data_lines.append("")
    (src_pkg / "_plugin_cli_data.py").write_text("\n".join(cli_data_lines), encoding="utf-8")

    pep440_version = to_pep440_version(version)
    pyproject = f"""[build-system]
requires = ["setuptools>=68.0"]
build-backend = "setuptools.build_meta"

[project]
name = "turboism-sdk"
version = "{pep440_version}"
description = "Official Pythonic SDK and type stubs for the Turboism Live2D Cubism Editor framework"
readme = "README.md"
license = {{ text = "AGPL-3.0-only" }}
requires-python = ">=3.10"
authors = [{{ name = "Turboism Contributors" }}]
keywords = ["live2d", "cubism", "turboism", "sdk", "plugin", "automation"]
classifiers = [
    "Development Status :: 4 - Beta",
    "Intended Audience :: Developers",
    "License :: OSI Approved :: GNU Affero General Public License v3",
    "Operating System :: Microsoft :: Windows",
    "Operating System :: POSIX :: Linux",
    "Programming Language :: Python :: 3",
    "Programming Language :: Python :: 3.10",
    "Programming Language :: Python :: 3.11",
    "Programming Language :: Python :: 3.12",
    "Programming Language :: Python :: 3.13",
    "Typing :: Typed",
]
dependencies = []

[project.optional-dependencies]
scientific = ["numpy>=1.26"]

[project.scripts]
turboism-plugin = "turboism.plugin_cli:main"

[project.urls]
Homepage = "https://turboism.dev"
Repository = "https://github.com/turboism/Turboism"
Issues = "https://github.com/turboism/Turboism/issues"

[tool.setuptools.packages.find]
where = ["src"]

[tool.setuptools.package-data]
turboism = ["py.typed", "**/*.pyi"]
"""
    (dist_dir / "pyproject.toml").write_text(pyproject, encoding="utf-8")
    readme = f"""# turboism-sdk ({pep440_version})

Official Pythonic SDK, `.pyi` type stubs, and `turboism-plugin` CLI generated directly from `dev.turboism:sdk`.

## Installation

```bash
pip install turboism_sdk-{pep440_version}-py3-none-any.whl
# Optional zero-copy NumPy shared-memory array views:
pip install "turboism_sdk-{pep440_version}-py3-none-any.whl[scientific]"
```

## Plugin CLI

```bash
turboism-plugin init --id com.example.my-plugin --name "My Plugin"
turboism-plugin validate .
turboism-plugin package .
```

## Quick Example

```python
from turboism import active_context, authoring_transaction, script_args
from turboism.cubism.id import ParameterId

ctx = active_context()
args = script_args()
model = ctx.cubism().model().active()

with authoring_transaction("Batch Update Parameters"):
    param = model.parameters().find(ParameterId("ParamAngleX"))
    if param is not None:
        param.set_value(15.0)
```
"""
    (dist_dir / "README.md").write_text(readme, encoding="utf-8")
    build_pure_python_wheel(dist_dir, version, readme)
