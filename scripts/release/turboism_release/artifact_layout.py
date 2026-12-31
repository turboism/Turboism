"""Canonical release layouts; previously published full/thin files stay readable."""

import re
from pathlib import Path

PRODUCT_PRIMARY = (
    "TurboismInstaller-{version}.exe",
    "turboism-{version}.zip",
)
LEGACY_PRODUCT_PRIMARY = (
    "turboism-{version}-thin.zip",
    "turboism-{version}-full.zip",
    "TurboismInstaller-{version}-full.exe",
    "TurboismInstaller-{version}-thin.exe",
)
DEVELOPER_PRIMARY = (
    "turboism-sdk-{version}.jar",
    "turboism-event-processor-{version}.jar",
    "turboism_sdk-{pep440_version}-py3-none-any.whl",
)

_NIGHTLY_RE = re.compile(r"^(.+)-0\.nightly\.([1-9]\d*)$")
_PRERELEASE_RE = re.compile(r"^(.+)-(alpha|beta|rc)\.(0|[1-9]\d*)$")
_PRERELEASE_MAP = {"alpha": "a", "beta": "b", "rc": "rc"}


def pep440_version(version: str) -> str:
    """Convert a Turboism release version into its canonical PEP 440 wheel version."""
    cleaned = version.strip()
    if cleaned.endswith("-SNAPSHOT"):
        return cleaned[: -len("-SNAPSHOT")] + ".dev0"
    nightly = _NIGHTLY_RE.fullmatch(cleaned)
    if nightly:
        return f"{nightly.group(1)}.dev{nightly.group(2)}"
    pre = _PRERELEASE_RE.fullmatch(cleaned)
    if pre:
        return f"{pre.group(1)}{_PRERELEASE_MAP[pre.group(2)]}{pre.group(3)}"
    return cleaned


def format_artifact_name(pattern: str, version: str) -> str:
    """Format artifact name."""
    return pattern.format(version=version, pep440_version=pep440_version(version))


def legacy_layout(dist: Path, version: str) -> bool:
    """Handle legacy layout for dist, version."""
    if any((dist / name.format(version=version)).exists() for name in PRODUCT_PRIMARY[1:]):
        return False
    return any((dist / name.format(version=version)).exists() for name in LEGACY_PRODUCT_PRIMARY)


def product_primary(dist: Path, version: str) -> tuple[str, ...]:
    """Handle product primary for dist, version."""
    return LEGACY_PRODUCT_PRIMARY if legacy_layout(dist, version) else PRODUCT_PRIMARY


def portable_archives(dist: Path, version: str) -> list[Path]:
    """Handle portable archives for dist, version."""
    suffixes = ("-full", "-thin") if legacy_layout(dist, version) else ("",)
    return [dist / f"turboism-{version}{suffix}.zip" for suffix in suffixes]
