#!/usr/bin/env python3
"""Fail-closed verification for one assembled Turboism product release."""

from __future__ import annotations

import argparse
import io
import json
import os
import re
import sys
import tempfile
import zipfile
from collections.abc import Iterable
from pathlib import Path, PurePosixPath


def _find_scripts_dir(anchor: Path | str = __file__) -> Path:
    """Resolve the repository ``scripts/`` directory by searching upward from ``anchor``."""
    path = Path(anchor).resolve()
    scripts_dir = next((p for p in (path, *path.parents) if (p / "turboism_dev").is_dir()), None)
    if scripts_dir is None:
        raise ValueError(f"no scripts/turboism_dev directory above {path}")
    return scripts_dir


_SCRIPTS_DIR = str(_find_scripts_dir())
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.hashing import sha256_file as sha256  # noqa: E402
from turboism_dev.paths import repo_root  # noqa: E402

STRICT_VERSION = re.compile(r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$")
FORBIDDEN_CUBISM_JAR_LIST = repo_root(__file__) / "packaging" / "forbidden-cubism-jars.txt"


def load_forbidden_cubism_jars() -> frozenset[str]:
    """Load forbidden cubism jars."""
    try:
        names = frozenset(
            line.strip().lower()
            for line in FORBIDDEN_CUBISM_JAR_LIST.read_text(encoding="utf-8").splitlines()
            if line.strip()
        )
    except OSError as failure:
        raise ValueError(f"forbidden Cubism JAR list unavailable: {failure}") from failure
    if not names:
        raise ValueError("forbidden Cubism JAR list is empty")
    return names


def verify_no_forbidden_cubism_jars(names: Iterable[str], context: str) -> None:
    """Reject Cubism runtime JAR basenames from a release payload or directory."""
    forbidden_names = load_forbidden_cubism_jars()
    forbidden = sorted(
        {name for name in names if PurePosixPath(name).name.lower() in forbidden_names}
    )
    if forbidden:
        raise ValueError(f"{context} contains forbidden Cubism JAR(s): {forbidden}")


def verify_sidecar(artifact: Path) -> None:
    """Verify sidecar."""
    sidecar = artifact.with_name(artifact.name + ".sha256")
    if not sidecar.is_file():
        raise ValueError(f"missing checksum sidecar: {sidecar}")
    expected = f"{sha256(artifact)}  {artifact.name}\n"
    if sidecar.read_text(encoding="utf-8") != expected:
        raise ValueError(f"invalid or non-portable checksum sidecar: {sidecar}")


def manifest_version(agent: bytes) -> str:
    """Handle manifest version for agent."""
    with zipfile.ZipFile(__import__("io").BytesIO(agent)) as archive:
        text = archive.read("META-INF/MANIFEST.MF").decode("utf-8")
    values = {}
    current = None
    for line in text.splitlines():
        if line.startswith(" ") and current is not None:
            values[current] += line[1:]
        elif ": " in line:
            current, value = line.split(": ", 1)
            values[current] = value
    return values.get("Implementation-Version", "")


def release_plugin_modules(path: Path) -> set[str]:
    """Parse and validate the canonical release plugin roster file."""
    lines = path.read_text(encoding="utf-8").splitlines()
    if not lines or any(not line or line.startswith("#") for line in lines):
        raise ValueError(f"release plugin roster contains blank/comment lines: {path}")
    if lines != sorted(lines) or len(lines) != len(set(lines)):
        raise ValueError(f"release plugin roster is not unique ASCII order: {path}")
    pattern = re.compile(r"^:plugins:([a-z0-9-]+)$")
    modules = []
    for line in lines:
        match = pattern.fullmatch(line)
        if match is None:
            raise ValueError(f"invalid release plugin roster entry: {line}")
        if match.group(1) != "core":
            modules.append(match.group(1))
    if not modules:
        raise ValueError("release plugin roster has no packaged plugins")
    return set(modules)


def verify_zip(path: Path, version: str, full: bool, plugins: set[str]) -> None:
    """Verify zip."""
    with zipfile.ZipFile(path) as archive:
        names = set(archive.namelist())
        verify_no_forbidden_cubism_jars(names, f"release archive {path.name}")
        agent = archive.read("turboism-agent.jar")
        readme = archive.read("README.txt").decode("utf-8")
    packaged = {
        name.removeprefix("plugins/").removesuffix(".jar")
        for name in names
        if name.startswith("plugins/") and name.endswith(".jar")
    }
    if full and packaged != plugins:
        raise ValueError(
            f"full archive plugin roster differs: {path}\n"
            f"expected: {sorted(plugins)}\nactual: {sorted(packaged)}"
        )
    if not full and packaged:
        raise ValueError(f"thin archive contains plugins: {path}")
    if version not in readme:
        raise ValueError(f"README does not contain release version: {path}")
    if manifest_version(agent) != version:
        raise ValueError(f"agent Implementation-Version is not {version}: {path}")


def release_artifacts(
    dist: Path,
    version: str,
    channel: str = "stable",
    *,
    include_installer: bool = True,
) -> list[Path]:
    """Handle release artifacts for dist, version, channel."""
    import sys

    module_root = str(Path(__file__).resolve().parent)
    if module_root not in sys.path:
        sys.path.insert(0, module_root)
    from turboism_release.channels import require_version

    require_version(version, channel)
    from turboism_release.artifact_layout import (
        DEVELOPER_PRIMARY,
        format_artifact_name,
        product_primary,
    )

    product_patterns = product_primary(dist, version)
    if not include_installer:
        # Pre-signing candidate builds skip the NSIS installer until the signing job packages receipts.
        product_patterns = tuple(
            pattern for pattern in product_patterns if not pattern.startswith("TurboismInstaller-")
        )
    primary = [
        dist / format_artifact_name(name, version)
        for name in (*product_patterns, *DEVELOPER_PRIMARY)
    ]
    return sorted(primary + [path.with_name(path.name + ".sha256") for path in primary])


def verify_sdk_jar(path: Path, version: str, windows_stage: Path | None) -> None:
    """Bind the standalone developer SDK artifact to the staged runtime library."""
    with zipfile.ZipFile(path) as archive:
        if "dev/turboism/sdk/plugin/TurboismPlugin.class" not in archive.namelist():
            raise ValueError(f"SDK artifact lacks the TurboismPlugin contract: {path}")
    if windows_stage is None:
        return
    staged = windows_stage / "graal" / "lib" / f"sdk-{version}.jar"
    if not staged.is_file() or staged.is_symlink():
        raise ValueError(f"staged SDK library is missing or unsafe: {staged}")
    if sha256(staged) != sha256(path):
        raise ValueError(f"SDK artifact bytes differ from the shipped runtime library: {path}")


def verify_event_processor_jar(path: Path) -> None:
    """Verify the standalone developer event annotation processor artifact."""
    processor_class = "dev/turboism/eventprocessor/SubscribeEventProcessor.class"
    service_entry = "META-INF/services/javax.annotation.processing.Processor"
    with zipfile.ZipFile(path) as archive:
        names = set(archive.namelist())
        if processor_class not in names:
            raise ValueError(f"event-processor artifact lacks SubscribeEventProcessor: {path}")
        if service_entry not in names:
            raise ValueError(f"event-processor artifact lacks Processor service descriptor: {path}")
        providers = [
            line.strip()
            for line in archive.read(service_entry).decode("utf-8").splitlines()
            if line.strip() and not line.strip().startswith("#")
        ]
        if "dev.turboism.eventprocessor.SubscribeEventProcessor" not in providers:
            raise ValueError(
                f"event-processor service descriptor does not register SubscribeEventProcessor: {path}"
            )


def verify_python_sdk_wheel(path: Path, version: str) -> None:
    """Verify the standalone pure-Python turboism_sdk wheel artifact."""
    from turboism_release.artifact_layout import pep440_version

    dist_info = f"turboism_sdk-{pep440_version(version)}.dist-info"
    required = {
        "turboism/__init__.py",
        "turboism/__init__.pyi",
        "turboism/py.typed",
        f"{dist_info}/METADATA",
        f"{dist_info}/WHEEL",
        f"{dist_info}/RECORD",
    }
    with zipfile.ZipFile(path) as archive:
        names = set(archive.namelist())
        missing = sorted(required - names)
        if missing:
            raise ValueError(f"Python SDK wheel {path} is missing required entries: {missing}")


def verify(
    dist: Path,
    version: str,
    release_plugins: Path | None = None,
    windows_stage: Path | None = None,
    channel: str = "stable",
    *,
    include_installer: bool = True,
) -> None:
    """Handle verify for dist, version, release_plugins."""
    expected = release_artifacts(dist, version, channel, include_installer=include_installer)
    expected_names = {path.name for path in expected}
    entries = list(dist.iterdir())
    unsafe = [path for path in entries if path.is_symlink() or not path.is_file()]
    if unsafe:
        raise ValueError(f"release directory contains non-regular entries: {unsafe}")
    actual_names = {path.name for path in entries}
    verify_no_forbidden_cubism_jars(actual_names, f"release directory {dist}")
    if actual_names != expected_names:
        raise ValueError(
            "release directory contents differ\n"
            f"expected: {sorted(expected_names)}\nactual: {sorted(actual_names)}"
        )
    primary = [path for path in expected if not path.name.endswith(".sha256")]
    for artifact in primary:
        if not artifact.is_file() or artifact.is_symlink() or artifact.stat().st_size == 0:
            raise ValueError(f"missing, unsafe, or empty artifact: {artifact}")
        verify_sidecar(artifact)
    if release_plugins is None:
        raise ValueError("release plugin roster is required")
    plugins = release_plugin_modules(release_plugins)
    from turboism_release.artifact_layout import legacy_layout

    if legacy_layout(dist, version):
        verify_zip(dist / f"turboism-{version}-thin.zip", version, full=False, plugins=plugins)
        verify_zip(dist / f"turboism-{version}-full.zip", version, full=True, plugins=plugins)
    else:
        verify_zip(dist / f"turboism-{version}.zip", version, full=True, plugins=plugins)
        verify_optional_engine(dist, version, windows_stage)
    verify_sdk_jar(dist / f"turboism-sdk-{version}.jar", version, windows_stage)
    verify_event_processor_jar(dist / f"turboism-event-processor-{version}.jar")
    from turboism_release.artifact_layout import pep440_version

    verify_python_sdk_wheel(
        dist / f"turboism_sdk-{pep440_version(version)}-py3-none-any.whl", version
    )


COMPAT_SCRIPT_ENGINE_SCRIPT_MARKER = "# turboism-retired-script-engine-compatibility-shim"
COMPAT_SCRIPT_ENGINE_MANIFEST = {
    "format": "turboism.retired-script-engine",
    "schemaVersion": 1,
    "retired": True,
}
GRAAL_HOST_SHIM_MANIFEST_LINE = "Turboism-Framework-Layout-Shim: true"


def verify_optional_engine(dist: Path, version: str, windows_stage: Path | None = None) -> None:
    """Verify SDK payload integrity and retired-GraalJS self-update compatibility shims."""
    del windows_stage
    retired_prefixes = (
        "graal/lib/js-isolate-",
        "graal/lib/polyglot-",
        "graal/lib/truffle-api-",
    )
    archive = dist / f"turboism-{version}.zip"
    with zipfile.ZipFile(archive) as standard:
        names = standard.namelist()
        if len(names) != len(set(names)):
            raise ValueError("standard ZIP contains duplicate entries")
        if any(name.startswith(retired_prefixes) for name in names):
            raise ValueError("standard package contains retired GraalJS host artifacts")
        if f"graal/lib/sdk-{version}.jar" not in names:
            raise ValueError(f"standard package is missing graal/lib/sdk-{version}.jar")
        for shim in ("install-script-engine.ps1", "script-engine.json"):
            if shim not in names:
                raise ValueError(f"standard package is missing compatibility shim: {shim}")
        script_lines = standard.read("install-script-engine.ps1").decode("utf-8").splitlines()
        if not script_lines or script_lines[0] != COMPAT_SCRIPT_ENGINE_SCRIPT_MARKER:
            raise ValueError("standard package contains invalid script-engine compatibility script")
        try:
            manifest = json.loads(standard.read("script-engine.json").decode("utf-8"))
        except (UnicodeError, ValueError) as failure:
            raise ValueError(
                "standard package contains invalid script-engine compatibility manifest"
            ) from failure
        if manifest != COMPAT_SCRIPT_ENGINE_MANIFEST:
            raise ValueError(
                "standard package contains invalid script-engine compatibility manifest"
            )
        expected_shim = f"graal/lib/graal-host-{version}-turboism.jar"
        host_entries = [name for name in names if name.startswith("graal/lib/graal-host-")]
        if host_entries != [expected_shim]:
            raise ValueError(f"standard package is missing compatibility shim: {expected_shim}")
        try:
            with zipfile.ZipFile(io.BytesIO(standard.read(expected_shim))) as shim_jar:
                manifest_text = shim_jar.read("META-INF/MANIFEST.MF").decode("utf-8")
        except (KeyError, UnicodeError, zipfile.BadZipFile) as failure:
            raise ValueError(
                "standard package contains invalid Graal host compatibility shim"
            ) from failure
        if GRAAL_HOST_SHIM_MANIFEST_LINE not in manifest_text.replace("\r\n", "\n").splitlines():
            raise ValueError("standard package contains invalid Graal host compatibility shim")


def artifact_manifest(
    dist: Path,
    version: str,
    release_plugins: Path | None = None,
    windows_stage: Path | None = None,
    channel: str = "stable",
    *,
    include_installer: bool = True,
) -> dict:
    """Return a deterministic manifest without writing into the release dist."""
    verify(
        dist, version, release_plugins, windows_stage, channel, include_installer=include_installer
    )
    artifacts = []
    for path in release_artifacts(dist, version, channel, include_installer=include_installer):
        suffix = ".sha256" if path.name.endswith(".sha256") else path.suffix.lower()
        media_type = {
            ".zip": "application/zip",
            ".exe": "application/octet-stream",
            ".jar": "application/java-archive",
            ".whl": "application/octet-stream",
            ".sha256": "text/plain",
        }[suffix]
        artifacts.append(
            {
                "name": path.name,
                "mediaType": media_type,
                "size": path.stat().st_size,
                "sha256": sha256(path),
            }
        )
    return {
        "format": "turboism.framework-artifacts",
        "schemaVersion": 1,
        "version": version,
        "artifacts": artifacts,
    }


def write_manifest(path: Path, document: dict) -> None:
    """Write manifest."""
    path = path.resolve()
    path.parent.mkdir(parents=True, exist_ok=True)
    descriptor, name = tempfile.mkstemp(prefix=f".{path.name}.", suffix=".tmp", dir=path.parent)
    temporary = Path(name)
    try:
        with os.fdopen(descriptor, "wb") as output:
            output.write(
                json.dumps(
                    document,
                    ensure_ascii=False,
                    allow_nan=False,
                    separators=(",", ":"),
                    sort_keys=True,
                ).encode("utf-8")
                + b"\n"
            )
            output.flush()
            os.fsync(output.fileno())
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)


def main() -> None:
    """CLI entry point for verify-release.py."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True)
    parser.add_argument("--channel", choices=["stable", "beta", "nightly"], default="stable")
    parser.add_argument("--dist", required=True, type=Path)
    parser.add_argument("--release-plugins", required=True, type=Path)
    parser.add_argument(
        "--windows-stage", type=Path, help="optional path to the Windows shared staging directory"
    )
    parser.add_argument(
        "--manifest-output",
        type=Path,
        help="optional output outside dist for a deterministic framework artifact manifest",
    )
    parser.add_argument(
        "--skip-installer",
        action="store_true",
        help="verify only the pre-signing ZIP and developer JARs without the NSIS installer",
    )
    args = parser.parse_args()
    try:
        resolved = args.dist.resolve(), args.version, args.release_plugins.resolve()
        document = artifact_manifest(
            resolved[0],
            resolved[1],
            resolved[2],
            args.windows_stage.resolve() if args.windows_stage is not None else None,
            args.channel,
            include_installer=not args.skip_installer,
        )
        if args.manifest_output is not None:
            write_manifest(args.manifest_output, document)
    except (OSError, ValueError, zipfile.BadZipFile, KeyError) as failure:
        raise SystemExit(f"release verification failed: {failure}") from failure
    print(f"release verification passed: {args.version}")
    if args.manifest_output is not None:
        print(f"release artifact manifest: {args.manifest_output.resolve()}")


if __name__ == "__main__":
    main()
