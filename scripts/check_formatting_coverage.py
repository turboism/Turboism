#!/usr/bin/env python3
"""Fail-closed formatting coverage guard for tracked Python and Java sources.

Ensures every git-tracked `.py` and `.java` file in the repository is either:
  1. Covered by an active formatting gate (`ruff format --check` for Python,
     or Spotless `palantirJavaFormat` for Java), OR
  2. Located inside the explicitly registered historical exemption boundary
     (`validation/`).

Any newly introduced top-level or non-subproject directory containing `.py` or
`.java` files fails this gate until it is added to the active formatting gates
(or explicitly exempted).
"""

from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path, PurePosixPath

from check_python_lint import ACTIVE_FORMAT_DIRS, HISTORICAL_FORMAT_EXEMPT_DIRS
from turboism_dev.paths import repo_root

ROOT = repo_root()

HISTORICAL_JAVA_EXEMPT_PREFIXES: tuple[str, ...] = ("validation/",)

# Root build.gradle.kts Spotless Java + javaTemplates target prefixes/patterns.
ROOT_SPOTLESS_JAVA_PREFIXES: tuple[str, ...] = (
    "packaging/java-installer/",
    "scripts/sdk-api/",
    "scripts/test/",
    "scripts/verification-sources/templates/",
    "testing/host-validation/",
    "plugins/turbo-mesh/prototypes/",
)

# Direct Java files in scripts/ (e.g. scripts/SdkApiRefs.java) matched by `scripts/*.java`.
ROOT_SPOTLESS_JAVA_DIRECT_DIRS: tuple[str, ...] = ("scripts",)

# Shared plugin source trees attached to plugin subprojects' Spotless targets.
SHARED_PLUGIN_JAVA_RE = re.compile(r"^plugins/shared/[^/]+/src/.*\.java$")


def parse_subproject_dirs(settings_text: str) -> tuple[str, ...]:
    """Extract Gradle subproject root directories from settings.gradle.kts."""
    include_match = re.search(r"\binclude\s*\(([\s\S]*?)\)", settings_text)
    if not include_match:
        raise ValueError("settings.gradle.kts: could not locate include(...) block")

    included = re.findall(r'"([^"]+)"', include_match.group(1))
    overrides: dict[str, str] = {}
    for match in re.finditer(
        r'project\(\s*"(?::)?([^"]+)"\s*\)\.projectDir\s*=\s*file\(\s*"([^"]+)"\s*\)',
        settings_text,
    ):
        overrides[match.group(1).lstrip(":")] = match.group(2).strip("/")

    dirs: list[str] = []
    for raw in included:
        key = raw.lstrip(":")
        if key in overrides:
            dirs.append(overrides[key])
        else:
            dirs.append(key.replace(":", "/"))
    return tuple(sorted(set(dirs)))


def classify_python_path(rel_path: str) -> str:
    """Classify a repo-relative `.py` path as 'active', 'exempt', or 'uncovered'."""
    if any(rel_path.startswith(prefix) for prefix in ACTIVE_FORMAT_DIRS):
        return "active"
    if any(rel_path.startswith(prefix) for prefix in HISTORICAL_FORMAT_EXEMPT_DIRS):
        return "exempt"
    return "uncovered"


def classify_java_path(rel_path: str, subproject_dirs: tuple[str, ...]) -> str:
    """Classify a repo-relative `.java` path as 'active', 'exempt', or 'uncovered'."""
    if any(rel_path.startswith(prefix) for prefix in HISTORICAL_JAVA_EXEMPT_PREFIXES):
        return "exempt"
    if rel_path.startswith("buildSrc/src/"):
        return "active"
    for project_dir in subproject_dirs:
        if rel_path.startswith(f"{project_dir}/src/"):
            return "active"
    if SHARED_PLUGIN_JAVA_RE.match(rel_path):
        return "active"
    if any(rel_path.startswith(prefix) for prefix in ROOT_SPOTLESS_JAVA_PREFIXES):
        return "active"
    parent = str(PurePosixPath(rel_path).parent)
    if parent in ROOT_SPOTLESS_JAVA_DIRECT_DIRS:
        return "active"
    return "uncovered"


def find_uncovered_paths(
    tracked_paths: list[str],
    subproject_dirs: tuple[str, ...],
) -> tuple[list[str], list[str]]:
    """Return (uncovered_python, uncovered_java) lists for the given tracked paths."""
    uncovered_py: list[str] = []
    uncovered_java: list[str] = []
    for path in tracked_paths:
        if path.endswith(".py"):
            if classify_python_path(path) == "uncovered":
                uncovered_py.append(path)
        elif path.endswith(".java"):
            if classify_java_path(path, subproject_dirs) == "uncovered":
                uncovered_java.append(path)
    return sorted(uncovered_py), sorted(uncovered_java)


def git_tracked_sources(root: Path) -> list[str]:
    result = subprocess.run(
        ["git", "ls-files", "-z", "*.py", "*.java"],
        cwd=root,
        capture_output=True,
        check=True,
    )
    raw = result.stdout.decode("utf-8")
    return [entry for entry in raw.split("\0") if entry]


def main(root: Path = ROOT) -> int:
    settings_path = root / "settings.gradle.kts"
    subproject_dirs = parse_subproject_dirs(settings_path.read_text(encoding="utf-8"))
    tracked = git_tracked_sources(root)
    uncovered_py, uncovered_java = find_uncovered_paths(tracked, subproject_dirs)

    if uncovered_py or uncovered_java:
        print(
            "checkFormattingCoverage: found tracked source files outside active formatting "
            "gates and outside the registered historical exemption boundary (validation/):",
            file=sys.stderr,
        )
        for path in uncovered_py:
            print(f"  [python] {path}", file=sys.stderr)
        for path in uncovered_java:
            print(f"  [java]   {path}", file=sys.stderr)
        print(
            "Add the directory to scripts/check_python_lint.py (Python) or root build.gradle.kts "
            "spotless {} (Java), and update scripts/check_formatting_coverage.py accordingly.",
            file=sys.stderr,
        )
        return 1

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
