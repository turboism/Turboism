"""Declarative version-range expansion and family record resolution.

Expands open/closed Cubism version ranges against
``compatibility/cubism/reviewed-releases.json`` and resolves declarative
``recordSpecs`` / ``packSpecs`` entries in
``scripts/verification-sources/families/*.json`` while preserving backward
compatibility with explicit ``records`` / ``packs`` lists.
"""

from __future__ import annotations

from collections.abc import Sequence
from pathlib import Path
from typing import Any

from .json_io import read_json

REVIEWED_RELEASES_RELATIVE = Path("compatibility/cubism/reviewed-releases.json")

# Range grammar: spans join with a comma, closed spans separate endpoints with a
# hyphen, and a trailing hyphen keeps the span open to the newest release.
SPAN_SEPARATOR = ","
RANGE_SEPARATOR = "-"
OPEN_RANGE_SUFFIX = "-"


def load_reviewed_versions(root: Path) -> list[str]:
    """Return the ordered list of reviewed Cubism versions from reviewed-releases.json."""
    path = root / REVIEWED_RELEASES_RELATIVE
    document = read_json(path)
    releases = document.get("releases") if isinstance(document, dict) else None
    if not isinstance(releases, list) or not releases:
        raise ValueError(f"{path}: missing or empty 'releases' list")
    versions: list[str] = []
    for entry in releases:
        version = entry.get("version") if isinstance(entry, dict) else None
        if not isinstance(version, str) or not version:
            raise ValueError(f"{path}: release entry missing string 'version'")
        versions.append(version)
    return versions


def span_bounds(span: str, versions: Sequence[str]) -> tuple[int, int]:
    """Resolve one span to inclusive positions in the reviewed release list.

    A trailing hyphen keeps the span open to the newest admitted release, so a
    source states "still supported" instead of naming today's last version.
    """
    if not versions:
        raise ValueError(f"cannot expand range {span!r} against empty version list")
    if span.endswith(OPEN_RANGE_SUFFIX):
        start_version, stop_version = span[:-1], versions[-1]
    else:
        ends = span.split(RANGE_SEPARATOR)
        if len(ends) != 2:
            raise ValueError(f"unknown range endpoint: {span}")
        start_version, stop_version = ends
    if start_version not in versions or stop_version not in versions:
        raise ValueError(f"unknown range endpoint: {span}")
    start, stop = versions.index(start_version), versions.index(stop_version)
    if start > stop:
        raise ValueError(f"reversed range: {span}")
    return start, stop


def expand_ranges(spec: str, versions: Sequence[str]) -> list[str]:
    """Expand a comma-separated range specification against the reviewed version list."""
    if not isinstance(spec, str) or not spec.strip():
        raise ValueError(f"invalid version range spec: {spec!r}")
    result: list[str] = []
    for span in spec.split(SPAN_SEPARATOR):
        if not span.endswith(OPEN_RANGE_SUFFIX) and RANGE_SEPARATOR not in span:
            if span not in versions:
                raise ValueError(f"unknown range endpoint: {span}")
            result.append(span)
            continue
        start, stop = span_bounds(span, versions)
        result.extend(versions[start : stop + 1])
    if len(set(result)) != len(result):
        raise ValueError(f"overlapping ranges: {spec}")
    return result


def _span_text(group: list[int], versions: Sequence[str]) -> str:
    """Render one contiguous group as a single version, a span, or an open span."""
    first, last = versions[group[0]], versions[group[-1]]
    if len(group) == 1:
        return first
    if group[-1] == len(versions) - 1:
        return f"{first}{OPEN_RANGE_SUFFIX}"
    return f"{first}{RANGE_SEPARATOR}{last}"


def ranges(selected: Sequence[str], versions: Sequence[str]) -> str:
    """Collapse selected versions into spans; a supported tail stays open.

    A group that reaches the newest admitted release and holds at least two
    versions renders as ``<first>-``. Admitting a release then never rewrites
    the sources of every family that still supports the newest host.
    """
    indices = sorted(versions.index(v) for v in selected)
    groups: list[list[int]] = []
    for index in indices:
        if groups and index == groups[-1][-1] + 1:
            groups[-1].append(index)
        else:
            groups.append([index])
    return SPAN_SEPARATOR.join(_span_text(g, versions) for g in groups)


def _expand_specs(
    specs: Any,
    reviewed_versions: Sequence[str],
    *,
    field_name: str,
) -> list[str]:
    """Expand a list of ``{slug|slugs, versions}`` objects into sorted filenames."""
    if not isinstance(specs, list):
        raise ValueError(f"{field_name} must be a list")
    resolved: set[str] = set()
    for index, entry in enumerate(specs):
        if not isinstance(entry, dict):
            raise ValueError(f"{field_name}[{index}] must be an object")
        version_spec = entry.get("versions")
        if not isinstance(version_spec, str) or not version_spec.strip():
            raise ValueError(f"{field_name}[{index}].versions must be a non-empty string")
        slug = entry.get("slug")
        slugs = entry.get("slugs")
        if slug is not None and slugs is not None:
            raise ValueError(f"{field_name}[{index}] must not set both 'slug' and 'slugs'")
        if slug is not None:
            if not isinstance(slug, str) or not slug:
                raise ValueError(f"{field_name}[{index}].slug must be a non-empty string")
            target_slugs = [slug]
        elif slugs is not None:
            if (
                not isinstance(slugs, list)
                or not slugs
                or not all(isinstance(s, str) and s for s in slugs)
            ):
                raise ValueError(f"{field_name}[{index}].slugs must be a non-empty list of strings")
            target_slugs = slugs
        else:
            raise ValueError(f"{field_name}[{index}] must specify 'slug' or 'slugs'")
        expanded_versions = expand_ranges(version_spec, reviewed_versions)
        for target_slug in target_slugs:
            for version in expanded_versions:
                resolved.add(f"cubism-{version}-{target_slug}.json")
    return sorted(resolved)


def resolve_family_records(
    document: dict[str, Any],
    reviewed_versions: Sequence[str] | None = None,
    *,
    root: Path | None = None,
) -> list[str]:
    """Resolve a family document's bound verification record filenames.

    Supports declarative ``recordSpecs`` expanded against ``reviewed_versions``
    (or loaded from ``root``), as well as legacy explicit ``records`` lists for
    backward compatibility.
    """
    explicit = document.get("records")
    specs = document.get("recordSpecs")
    if explicit is not None and not isinstance(explicit, list):
        raise ValueError("family 'records' must be a list when present")
    if specs is None:
        return [str(item) for item in (explicit or ())]
    versions = (
        list(reviewed_versions)
        if reviewed_versions is not None
        else (load_reviewed_versions(root) if root is not None else None)
    )
    if versions is None:
        raise ValueError("reviewed_versions or root is required to expand recordSpecs")
    expanded = set(_expand_specs(specs, versions, field_name="recordSpecs"))
    if explicit:
        expanded.update(str(item) for item in explicit)
    return sorted(expanded)


def resolve_family_packs(
    document: dict[str, Any],
    reviewed_versions: Sequence[str] | None = None,
    *,
    root: Path | None = None,
) -> list[str]:
    """Resolve a family document's bound DRAFT pack filenames.

    Supports declarative ``packSpecs`` expanded against ``reviewed_versions``
    (or loaded from ``root``), as well as legacy explicit ``packs`` lists for
    backward compatibility.
    """
    explicit = document.get("packs")
    specs = document.get("packSpecs")
    if explicit is not None and not isinstance(explicit, list):
        raise ValueError("family 'packs' must be a list when present")
    if specs is None:
        return [str(item) for item in (explicit or ())]
    versions = (
        list(reviewed_versions)
        if reviewed_versions is not None
        else (load_reviewed_versions(root) if root is not None else None)
    )
    if versions is None:
        raise ValueError("reviewed_versions or root is required to expand packSpecs")
    expanded = set(_expand_specs(specs, versions, field_name="packSpecs"))
    if explicit:
        expanded.update(str(item) for item in explicit)
    return sorted(expanded)
