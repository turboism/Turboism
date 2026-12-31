#!/usr/bin/env python3
"""Fail-closed formatting and lint coverage guard for tracked repository assets.

Ensures every git-tracked `.py`, `.java`, `.gradle.kts`, `.json`, and Shell script file
in the repository is either:
  1. Covered by an active formatting/lint gate (`ruff format --check` for Python,
     Spotless `palantirJavaFormat` for Java, Spotless `ktfmt` for Gradle Kotlin DSL,
     Spotless `json` / `jsonManaged` for JSON, or `scripts/check_shell_lint.sh`
     (`shellcheck` + `shfmt -i 2`) for Shell), OR
  2. Located inside an explicitly registered minimal exemption boundary
     (`validation/` for Python/Java/Gradle/Shell formatting; `gradlew` for Shell formatting;
     `testing/fixtures/` and `validation/` for JSON).

Any newly introduced directory or unmapped asset fails this gate until it is added to
the active formatting/lint gates (or explicitly exempted).
"""

from __future__ import annotations

import fnmatch
import re
import subprocess
import sys
from pathlib import Path, PurePosixPath

from check_python_lint import ACTIVE_FORMAT_DIRS, HISTORICAL_FORMAT_EXEMPT_DIRS
from turboism_dev.paths import repo_root

ROOT = repo_root()

HISTORICAL_JAVA_EXEMPT_PREFIXES: tuple[str, ...] = ()
HISTORICAL_GRADLE_KTS_EXEMPT_PREFIXES: tuple[str, ...] = ("validation/",)
EXPLICIT_JSON_EXEMPT_PREFIXES: tuple[str, ...] = (
    "testing/fixtures/",
    "validation/acp-auto-modeling-capability-audit/fixtures/",
    "validation/atlas-nesting-host-probe/compatibility-evidence.json",
    "validation/cubism-version-matrix/",
    "validation/issue-50-updater/",
    "validation/parameter-lock/",
    "validation/texture-atlas-current-page/",
    "validation/triangulation-tlindex/",
)

# Root build.gradle.kts Spotless Java + javaTemplates target prefixes/patterns.
ROOT_SPOTLESS_JAVA_PREFIXES: tuple[str, ...] = (
    "packaging/java-installer/",
    "scripts/sdk-api/",
    "scripts/test/",
    "scripts/verification-sources/templates/",
    "testing/host-validation/",
    "plugins/turbo-mesh/prototypes/",
    "validation/",
)

# Direct Java files in scripts/ (e.g. scripts/SdkApiRefs.java) matched by `scripts/*.java`.
ROOT_SPOTLESS_JAVA_DIRECT_DIRS: tuple[str, ...] = ("scripts",)

# Shared plugin source trees attached to plugin subprojects' Spotless targets.
SHARED_PLUGIN_JAVA_RE = re.compile(r"^plugins/shared/[^/]+/src/.*\.java$")

# Root build.gradle.kts Spotless kotlinGradle target prefixes.
ROOT_SPOTLESS_GRADLE_KTS_PREFIXES: tuple[str, ...] = (
    "gradle/",
    "packaging/",
)

# Intermediate container projects that apply `turboism.java-conventions` (and thus Spotless ktfmt).
INTERMEDIATE_GRADLE_KTS_PROJECTS: tuple[str, ...] = (
    "plugins",
    "plugins/shared",
    "testing",
)

# Root build.gradle.kts Spotless `jsonManaged` explicit targets (generator-managed JSON trees).
ROOT_SPOTLESS_JSON_MANAGED_PREFIXES: tuple[str, ...] = (
    "compatibility/cubism/",
    "distribution/release-notes/",
)
ROOT_SPOTLESS_JSON_MANAGED_EXACT: frozenset[str] = frozenset(
    {
        "distribution/changelog.json",
        "distribution/beta-changelog.json",
        "docs/architecture/dependency-inventory.json",
        "packaging/market-plugins.json",
        "sdk/api-contracts/python-current.json",
    }
)

# Shell extensions that must be discovered by scripts/check_shell_lint.sh.
SHELL_LINT_ACTIVE_EXTENSIONS: tuple[str, ...] = (".sh", ".command")
SHELL_UNCOVERED_EXTENSIONS: tuple[str, ...] = (".bash", ".zsh", ".ksh", ".dash", ".ash")
POSIX_SHELL_SHEBANG_RE = re.compile(
    r"^#!\s*(?:/\S*/)?(?:env\s+(?:-S\s+)?)?(?:sh|bash|dash|ksh|ash)(?:\s|$)"
)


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


def parse_root_json_excludes(build_gradle_text: str) -> tuple[str, ...]:
    """Extract targetExclude(...) glob patterns from root build.gradle.kts spotless { json { ... } }."""
    json_block = re.search(
        r"\bjson\s*\{([\s\S]*?)\n    \}",
        build_gradle_text,
    )
    if not json_block:
        raise ValueError("build.gradle.kts: could not locate spotless json { ... } block")
    exclude_match = re.search(r"targetExclude\s*\(([\s\S]*?)\)", json_block.group(1))
    if not exclude_match:
        return ()
    return tuple(re.findall(r'"([^"]+)"', exclude_match.group(1)))


def _glob_matches(rel_path: str, pattern: str) -> bool:
    """Match a repo-relative POSIX path against a Gradle/Spotless glob pattern."""
    if pattern.endswith("/**"):
        prefix = pattern[:-2]  # keep trailing "/"
        if rel_path.startswith(prefix):
            return True
    if pattern.startswith("**/") and pattern.endswith("/**"):
        mid = pattern[3:-3]
        if f"/{mid}/" in f"/{rel_path}":
            return True
    regex = re.escape(pattern)
    regex = regex.replace(r"\*\*/", "(?:.*/)?")
    regex = regex.replace(r"\*\*", ".*")
    regex = regex.replace(r"\*", "[^/]*")
    return re.fullmatch(regex, rel_path) is not None or fnmatch.fnmatchcase(rel_path, pattern)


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


def classify_gradle_kts_path(rel_path: str, subproject_dirs: tuple[str, ...]) -> str:
    """Classify a repo-relative `.gradle.kts` path as 'active', 'exempt', or 'uncovered'."""
    if any(rel_path.startswith(prefix) for prefix in HISTORICAL_GRADLE_KTS_EXEMPT_PREFIXES):
        return "exempt"
    # Root *.gradle.kts (build.gradle.kts, settings.gradle.kts, validation.gradle.kts, ...)
    if "/" not in rel_path and rel_path.endswith(".gradle.kts"):
        return "active"
    # Root Spotless kotlinGradle targets: gradle/**/*.gradle.kts, packaging/**/*.gradle.kts
    if any(rel_path.startswith(prefix) for prefix in ROOT_SPOTLESS_GRADLE_KTS_PREFIXES):
        return "active"
    # buildSrc Spotless kotlinGradle targets: buildSrc/*.gradle.kts, buildSrc/src/**/*.gradle.kts
    if rel_path.startswith("buildSrc/") and (
        rel_path.count("/") == 1 or rel_path.startswith("buildSrc/src/")
    ):
        return "active"
    # Subproject and intermediate-aggregator build.gradle.kts files
    for project_dir in (*subproject_dirs, *INTERMEDIATE_GRADLE_KTS_PROJECTS):
        if rel_path == f"{project_dir}/build.gradle.kts":
            return "active"
    return "uncovered"


def classify_json_path(
    rel_path: str,
    subproject_dirs: tuple[str, ...],
    root_json_excludes: tuple[str, ...] = (),
) -> str:
    """Classify a repo-relative `.json` path as 'active', 'exempt', or 'uncovered'."""
    if any(rel_path.startswith(prefix) for prefix in EXPLICIT_JSON_EXEMPT_PREFIXES):
        return "exempt"
    # Subproject src/** JSON resources are formatted by each subproject's Spotless json target.
    for project_dir in subproject_dirs:
        if rel_path.startswith(f"{project_dir}/src/"):
            return "active"
    if re.match(r"^plugins/shared/[^/]+/src/.*\.json$", rel_path):
        return "active"
    # Generator-managed JSON trees covered by root Spotless `jsonManaged`.
    if rel_path in ROOT_SPOTLESS_JSON_MANAGED_EXACT or any(
        rel_path.startswith(prefix) for prefix in ROOT_SPOTLESS_JSON_MANAGED_PREFIXES
    ):
        return "active"
    # Any remaining JSON file not excluded by root Spotless `json` is actively formatted.
    if any(_glob_matches(rel_path, pattern) for pattern in root_json_excludes):
        return "uncovered"
    return "active"


def classify_shell_path(rel_path: str, has_posix_shebang: bool = False) -> str:
    """Classify a repo-relative shell script path as 'active' or 'uncovered'."""
    if rel_path.endswith(SHELL_LINT_ACTIVE_EXTENSIONS) or has_posix_shebang:
        return "active"
    if rel_path.endswith(SHELL_UNCOVERED_EXTENSIONS):
        return "uncovered"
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


def find_all_uncovered_paths(
    tracked_paths: list[str],
    subproject_dirs: tuple[str, ...],
    root_json_excludes: tuple[str, ...] = (),
    shebang_shell_paths: set[str] | None = None,
) -> dict[str, list[str]]:
    """Return uncovered tracked paths grouped by asset category."""
    shebang_set = shebang_shell_paths or set()
    uncovered: dict[str, list[str]] = {
        "python": [],
        "java": [],
        "gradle_kts": [],
        "json": [],
        "shell": [],
    }
    for path in tracked_paths:
        if path.endswith(".py"):
            if classify_python_path(path) == "uncovered":
                uncovered["python"].append(path)
        elif path.endswith(".java"):
            if classify_java_path(path, subproject_dirs) == "uncovered":
                uncovered["java"].append(path)
        elif path.endswith(".gradle.kts"):
            if classify_gradle_kts_path(path, subproject_dirs) == "uncovered":
                uncovered["gradle_kts"].append(path)
        elif path.endswith(".json"):
            if classify_json_path(path, subproject_dirs, root_json_excludes) == "uncovered":
                uncovered["json"].append(path)
        elif (
            path.endswith(SHELL_LINT_ACTIVE_EXTENSIONS)
            or path.endswith(SHELL_UNCOVERED_EXTENSIONS)
            or path in shebang_set
        ):
            if classify_shell_path(path, has_posix_shebang=path in shebang_set) == "uncovered":
                uncovered["shell"].append(path)
    return {key: sorted(paths) for key, paths in uncovered.items()}


def git_tracked_files(root: Path) -> list[str]:
    """Handle git tracked files for root."""
    result = subprocess.run(
        ["git", "ls-files", "-z"],
        cwd=root,
        capture_output=True,
        check=True,
    )
    raw = result.stdout.decode("utf-8")
    return [entry for entry in raw.split("\0") if entry]


def detect_posix_shebang_paths(root: Path, tracked_paths: list[str]) -> set[str]:
    """Handle detect posix shebang paths for root, tracked_paths."""
    found: set[str] = set()
    for rel in tracked_paths:
        if rel.endswith(SHELL_LINT_ACTIVE_EXTENSIONS):
            continue
        file_path = root / rel
        if not file_path.is_file():
            continue
        try:
            with file_path.open("rb") as fh:
                head = fh.read(256)
        except OSError:
            continue
        if not head.startswith(b"#!"):
            continue
        first_line = head.splitlines()[0].decode("utf-8", errors="ignore").rstrip("\r")
        if POSIX_SHELL_SHEBANG_RE.match(first_line):
            found.add(rel)
    return found


def list_tracked_formatting_inputs(
    tracked_paths: list[str],
    shebang_shell_paths: set[str],
) -> list[str]:
    """Return sorted Gradle input tokens for all tracked files evaluated by this guard.

    Encodes POSIX-shebang presence so adding or removing a shebang on an existing
    extensionless or shell-extension file invalidates cached task outputs.
    """
    tokens: list[str] = []
    for path in tracked_paths:
        has_shebang = path in shebang_shell_paths
        if (
            path.endswith((".py", ".java", ".gradle.kts", ".json"))
            or path.endswith(SHELL_LINT_ACTIVE_EXTENSIONS)
            or path.endswith(SHELL_UNCOVERED_EXTENSIONS)
            or has_shebang
        ):
            tokens.append(f"shebang:{path}" if has_shebang else path)
    return sorted(set(tokens))


def main(root: Path = ROOT, argv: list[str] | None = None) -> int:
    """CLI entry point for check_formatting_coverage.py."""
    args = sys.argv[1:] if argv is None else argv
    tracked = git_tracked_files(root)
    shebang_shells = detect_posix_shebang_paths(root, tracked)
    if args == ["--list-inputs"]:
        for token in list_tracked_formatting_inputs(tracked, shebang_shells):
            sys.stdout.write(token + "\0")
        return 0

    settings_path = root / "settings.gradle.kts"
    build_gradle_path = root / "build.gradle.kts"
    subproject_dirs = parse_subproject_dirs(settings_path.read_text(encoding="utf-8"))
    root_json_excludes = parse_root_json_excludes(build_gradle_path.read_text(encoding="utf-8"))
    uncovered = find_all_uncovered_paths(
        tracked,
        subproject_dirs,
        root_json_excludes=root_json_excludes,
        shebang_shell_paths=shebang_shells,
    )

    if any(uncovered.values()):
        print(
            "checkFormattingCoverage: found tracked files outside active formatting/lint "
            "gates and outside registered exemption boundaries:",
            file=sys.stderr,
        )
        for category, paths in uncovered.items():
            for path in paths:
                print(f"  [{category}] {path}", file=sys.stderr)
        print(
            "Add the path to the active formatting/lint gate (scripts/check_python_lint.py, "
            "root/subproject spotless {}, or scripts/check_shell_lint.sh [shellcheck + shfmt]) "
            "and update scripts/check_formatting_coverage.py accordingly.",
            file=sys.stderr,
        )
        return 1

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
