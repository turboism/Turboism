#!/usr/bin/env python3
"""Read exact reviewed Cubism facts from reviewed-releases.json.

Tree snapshots keep the repository-relative JSON path; flat runners stage a
sibling reviewed-releases.json. Missing or malformed input fails closed.

Usage: reviewed_host_artifacts.py sha256 VERSION | versions
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path
from typing import NamedTuple

SOURCE_RELATIVE = "compatibility/cubism/reviewed-releases.json"
SOURCE_NAME = Path(SOURCE_RELATIVE).name


def default_source() -> Path:
    """Tree-relative source when present, else the flat sibling copy, else the tree path."""
    here = Path(__file__).resolve()
    tree = next(
        (
            parent / SOURCE_RELATIVE
            for parent in here.parents
            if (parent / SOURCE_RELATIVE).is_file()
        ),
        None,
    )
    flat = here.with_name(SOURCE_NAME)
    if tree is not None:
        return tree
    if flat.is_file():
        return flat
    repo = next(
        (
            parent
            for parent in here.parents
            if (parent / "gradle/common-java.gradle.kts").is_file()
            or ((parent / "settings.gradle.kts").is_file() and (parent / "scripts").is_dir())
        ),
        None,
    )
    return (repo / SOURCE_RELATIVE) if repo is not None else flat


DEFAULT_SOURCE = default_source()


class ReviewedArtifact(NamedTuple):
    """One reviewed Editor jar identity."""

    version: str
    size: int
    sha256: str


def unique_object(pairs: list) -> dict:
    """Handle unique object for pairs."""
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"duplicate JSON key: {key}")
        result[key] = value
    return result


def load_document(source: Path = DEFAULT_SOURCE) -> dict:
    """Validate the canonical table and optional dependency pins; preserve release order."""
    try:
        document = json.loads(source.read_text(encoding="utf-8"), object_pairs_hook=unique_object)
    except (OSError, ValueError) as failure:
        raise ValueError(f"reviewed release source unreadable: {source}: {failure}") from failure
    if (
        not isinstance(document, dict)
        or not {"format", "releases"} <= set(document)
        or not set(document) <= {"format", "releases", "dependencies"}
        or document["format"] != "turboism.reviewed-releases/v1"
    ):
        raise ValueError("invalid reviewed releases format")
    releases = document["releases"]
    if not isinstance(releases, list) or not releases:
        raise ValueError("empty reviewed releases")
    previous: tuple[int, ...] = (-1, -1, -1)
    digests = set()
    codes = set()
    for release in releases:
        if (
            not isinstance(release, dict)
            or not {
                "version",
                "build",
                "artifact",
                "core",
                "fullRuntime",
                "hostLabel",
            }
            <= set(release)
            or not set(release)
            <= {
                "version",
                "build",
                "artifact",
                "companionArtifacts",
                "core",
                "fullRuntime",
                "hostLabel",
            }
        ):
            raise ValueError("invalid release fields")
        version = release["version"]
        if not isinstance(version, str) or not re.fullmatch(
            r"[1-9]\d*\.(?:0|[1-9]\d*)\.\d{2}", version
        ):
            raise ValueError(f"invalid exact version: {version!r}")
        key = tuple(map(int, version.split(".")))
        if key <= previous or compact(version) in codes:
            raise ValueError("reviewed versions must be unique and strictly increasing")
        previous = key
        codes.add(compact(version))
        if type(release["build"]) is not int or not 0 < release["build"] <= 2147483647:
            raise ValueError(f"invalid build: {version}")
        artifact = release["artifact"]
        if (
            not isinstance(artifact, dict)
            or set(artifact) != {"name", "size", "sha256"}
            or artifact["name"] != "Live2D_Cubism.jar"
        ):
            raise ValueError(f"invalid artifact: {version}")
        if type(artifact["size"]) is not int or not 0 < artifact["size"] <= 9223372036854775807:
            raise ValueError(f"invalid artifact size: {version}")
        digest = artifact["sha256"]
        if (
            not isinstance(digest, str)
            or not re.fullmatch(r"[0-9a-f]{64}", digest)
            or digest in digests
        ):
            raise ValueError(f"invalid or duplicate artifact sha256: {version}")
        digests.add(digest)
        if "companionArtifacts" in release:
            companions = release["companionArtifacts"]
            if not isinstance(companions, list) or not companions:
                raise ValueError(f"invalid companionArtifacts: {version}")
            seen_companion_names: set[str] = set()
            for comp in companions:
                if not isinstance(comp, dict) or set(comp) != {"name", "size", "sha256"}:
                    raise ValueError(f"invalid companion artifact fields: {version}")
                comp_name = comp["name"]
                if (
                    not isinstance(comp_name, str)
                    or not comp_name.strip()
                    or not comp_name.endswith(".jar")
                    or any(c in comp_name for c in "/\\\r\n")
                    or comp_name == "Live2D_Cubism.jar"
                    or comp_name in seen_companion_names
                ):
                    raise ValueError(f"invalid or duplicate companion artifact name: {version}")
                seen_companion_names.add(comp_name)
                if type(comp["size"]) is not int or not 0 < comp["size"] <= 9223372036854775807:
                    raise ValueError(f"invalid companion artifact size: {version}/{comp_name}")
                if not isinstance(comp["sha256"], str) or not re.fullmatch(
                    r"[0-9a-f]{64}", comp["sha256"]
                ):
                    raise ValueError(f"invalid companion artifact sha256: {version}/{comp_name}")
        core = release["core"]
        if (
            not isinstance(core, dict)
            or set(core) != {"major", "minor", "patch"}
            or any(type(v) is not int or not 0 <= v <= 2147483647 for v in core.values())
        ):
            raise ValueError(f"invalid Core tuple: {version}")
        if type(release["fullRuntime"]) is not bool:
            raise ValueError(f"invalid fullRuntime: {version}")
        label = release["hostLabel"]
        if (
            not isinstance(label, str)
            or not label.strip()
            or any(c in label for c in "/\\\r\n")
            or label in {".", ".."}
        ):
            raise ValueError(f"invalid hostLabel: {version}")
    if "dependencies" in document:
        dependencies = document["dependencies"]
        if not isinstance(dependencies, dict) or not dependencies:
            raise ValueError("invalid dependencies block")
        for key, dep in dependencies.items():
            if not isinstance(key, str) or not re.fullmatch(r"[A-Z][A-Z0-9_]*", key):
                raise ValueError(f"invalid dependency key: {key!r}")
            if not isinstance(dep, dict) or set(dep) != {"name", "size", "sha256"}:
                raise ValueError(f"invalid dependency fields: {key}")
            if not isinstance(dep["name"], str) or not dep["name"].strip():
                raise ValueError(f"invalid dependency name: {key}")
            if type(dep["size"]) is not int or not 0 < dep["size"] <= 9223372036854775807:
                raise ValueError(f"invalid dependency size: {key}")
            if not isinstance(dep["sha256"], str) or not re.fullmatch(
                r"[0-9a-f]{64}", dep["sha256"]
            ):
                raise ValueError(f"invalid dependency sha256: {key}")
    return document


def load_releases(source: Path = DEFAULT_SOURCE) -> list[dict]:
    """Validate the canonical table; preserve its strictly increasing order."""
    return load_document(source)["releases"]


def load_dependencies(source: Path = DEFAULT_SOURCE) -> dict[str, ReviewedArtifact]:
    """Return pinned non-Editor dependency digests from reviewed-releases.json."""
    document = load_document(source)
    dependencies = document.get("dependencies")
    if not dependencies or "CUBISM_5_3_03_JOGL" not in dependencies:
        raise ValueError("missing CUBISM_5_3_03_JOGL dependency pin")
    return {
        key: ReviewedArtifact(dep["name"], dep["size"], dep["sha256"])
        for key, dep in dependencies.items()
    }


def load(source: Path = DEFAULT_SOURCE) -> dict[str, ReviewedArtifact]:
    """Return reviewed artifacts keyed by exact dotted version, oldest first."""
    return {
        r["version"]: ReviewedArtifact(r["version"], r["artifact"]["size"], r["artifact"]["sha256"])
        for r in load_releases(source)
    }


def dotted(version: str) -> str:
    """Normalize ``5303`` or ``5.3.03`` to the dotted form."""
    if re.fullmatch(r"5\d{3}", version):
        return f"{version[0]}.{version[1]}.{version[2:]}"
    return version


def compact(version: str) -> str:
    """Normalize ``5.3.03`` to the compact code ``5303``."""
    major, minor, patch = version.split(".")
    return f"{major}{minor}{patch}"


def sha256(version: str, source: Path = DEFAULT_SOURCE) -> str:
    """Return the reviewed jar SHA-256 for a version, failing closed when unreviewed."""
    artifact = load(source).get(dotted(version))
    if artifact is None:
        raise SystemExit(f"unreviewed Cubism version: {version}")
    return artifact.sha256


def main(argv: list[str]) -> int:
    """CLI entry point for reviewed_host_artifacts.py."""
    if len(argv) == 3 and argv[1] == "sha256":
        print(sha256(argv[2]))
        return 0
    if len(argv) == 2 and argv[1] == "source":
        load_releases()  # Validate before exposing a file to stage.
        print(DEFAULT_SOURCE)
        return 0
    if len(argv) == 2 and argv[1] == "versions":
        print(" ".join(compact(version) for version in load()))
        return 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
