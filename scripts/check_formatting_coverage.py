#!/usr/bin/env python3
"""Fail-closed formatting coverage guard for tracked Python and Java sources.

Every tracked `.py` and `.java` file in the repository must either fall under a
configured formatting gate (Ruff format for active Python directories; Spotless for
subprojects, buildSrc, wired plugins/shared sources, and root non-subproject Java
targets) or under the explicitly registered historical exemption (`validation/`).

Any newly introduced top-level or non-subproject source directory outside `validation/`
fails this gate until it is explicitly wired into Ruff/Spotless.
"""

from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path

from turboism_dev.paths import repo_root

ROOT = repo_root()

ACTIVE_PYTHON_PREFIXES = ("scripts/", "packaging/", "plugins/", "testing/")
HISTORICAL_EXEMPT_PYTHON_PREFIXES = ("validation/",)

ROOT_SPOTLESS_JAVA_PREFIXES = (
    "packaging/java-installer/",
    "scripts/sdk-api/",
    "scripts/test/",
    "scripts/verification-sources/templates/",
    "testing/host-validation/",
    "plugins/turbo-mesh/prototypes/",
)
ROOT_SPOTLESS_JAVA_EXACT = frozenset({"scripts/SdkApiRefs.java"})
HISTORICAL_EXEMPT_JAVA_PREFIXES = ("validation/",)

INCLUDE_CALL_RE = re.compile(r"include\s*\(([\s\S]*?)\)")
QUOTED_STR_RE = re.compile(r'"([^"]+)"')
PROJECT_DIR_RE = re.compile(r'project\("([^"]+)"\)\.projectDir\s*=\s*file\("([^"]+)"\)')
SHARED_SPOTLESS_TARGET_RE = re.compile(r'"\.\./shared/([\w-]+)/src/\*\*/\*\.java"')


def tracked_sources(root: Path) -> tuple[list[str], list[str]]:
    output = subprocess.check_output(
        ["git", "ls-files", "-z", "*.py", "*.java"],
        cwd=root,
    )
    py_files: list[str] = []
    java_files: list[str] = []
    for raw in output.split(b"\0"):
        if not raw:
            continue
        path = raw.decode("utf-8")
        if path.endswith(".py"):
            py_files.append(path)
        elif path.endswith(".java"):
            java_files.append(path)
    return sorted(py_files), sorted(java_files)


def subproject_java_prefixes(root: Path) -> tuple[str, ...]:
    settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
    overrides = {
        match.group(1).lstrip(":"): match.group(2).rstrip("/")
        for match in PROJECT_DIR_RE.finditer(settings)
    }
    prefixes: set[str] = {"buildSrc/src/"}
    for block in INCLUDE_CALL_RE.findall(settings):
        for entry in QUOTED_STR_RE.findall(block):
            normalized = entry.lstrip(":")
            directory = overrides.get(normalized, normalized.replace(":", "/"))
            prefixes.add(f"{directory}/src/")
    return tuple(sorted(prefixes))


def shared_plugin_spotless_prefixes(root: Path) -> tuple[str, ...]:
    prefixes: set[str] = set()
    for build_file in sorted((root / "plugins").glob("*/build.gradle.kts")):
        text = build_file.read_text(encoding="utf-8")
        for match in SHARED_SPOTLESS_TARGET_RE.finditer(text):
            prefixes.add(f"plugins/shared/{match.group(1)}/src/")
    return tuple(sorted(prefixes))


def find_uncovered_python(paths: list[str]) -> list[str]:
    allowed = ACTIVE_PYTHON_PREFIXES + HISTORICAL_EXEMPT_PYTHON_PREFIXES
    return [path for path in paths if not path.startswith(allowed)]


def find_uncovered_java(
    paths: list[str],
    subproject_prefixes: tuple[str, ...],
    shared_prefixes: tuple[str, ...],
) -> list[str]:
    allowed = (
        subproject_prefixes
        + shared_prefixes
        + ROOT_SPOTLESS_JAVA_PREFIXES
        + HISTORICAL_EXEMPT_JAVA_PREFIXES
    )
    return [
        path
        for path in paths
        if path not in ROOT_SPOTLESS_JAVA_EXACT and not path.startswith(allowed)
    ]


def check_repository(root: Path) -> list[str]:
    py_files, java_files = tracked_sources(root)
    sub_prefixes = subproject_java_prefixes(root)
    shared_prefixes = shared_plugin_spotless_prefixes(root)

    errors: list[str] = []
    uncovered_py = find_uncovered_python(py_files)
    if uncovered_py:
        errors.append(
            "Uncovered tracked Python files outside active Ruff format dirs "
            f"{list(ACTIVE_PYTHON_PREFIXES)} and historical exemption "
            f"{list(HISTORICAL_EXEMPT_PYTHON_PREFIXES)}:\n  " + "\n  ".join(uncovered_py)
        )

    uncovered_java = find_uncovered_java(java_files, sub_prefixes, shared_prefixes)
    if uncovered_java:
        errors.append(
            "Uncovered tracked Java files outside Spotless targets and historical exemption "
            f"{list(HISTORICAL_EXEMPT_JAVA_PREFIXES)}:\n  " + "\n  ".join(uncovered_java)
        )
    return errors


def main() -> int:
    errors = check_repository(ROOT)
    if errors:
        for error in errors:
            print(f"checkFormattingCoverage: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
