#!/usr/bin/env python3
"""Select Gradle subproject `:test` tasks affected by pull request file changes.

Reads subproject includes and `projectDir` overrides from `settings.gradle.kts`,
parses subproject build scripts and `buildSrc` convention plugins for inter-module
dependencies and external `java.srcDir(...)` source trees, expands directly
affected subprojects to their transitive reverse dependents, and falls back to
all subproject `:test` tasks (equivalent to `@all-module-tests`) when shared
build configuration, `sdk/**`, `core/**`, `plugins/build.gradle.kts`, or an
unmapped `plugins/shared/**` path changes, or when the base diff cannot be
computed.
"""
from __future__ import annotations

import argparse
import posixpath
import re
import subprocess
import sys
from collections import deque
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

ROOT_FALLBACK_FILES = frozenset({
    'build.gradle.kts',
    'settings.gradle.kts',
    'gradle.properties',
    'gradlew',
    'gradlew.bat',
    'plugins/build.gradle.kts',
})

FALLBACK_PREFIXES = (
    'gradle/',
    'buildSrc/',
    'sdk/',
    'core/',
)

PYTHON_SDK_EXACT_PATHS = frozenset({
    'scripts/generate_python_sdk.py',
    'scripts/test/run_host_tooling_selftest.py',
    'scripts/test/test_generate_python_sdk.py',
    'scripts/test/test_python_worker_sandbox.py',
    'sdk/api-contracts/python-current.json',
})

PYTHON_SDK_PREFIXES = (
    'scripts/python_sdk_template/',
    'scripts/sdk-api/',
    'sdk/',
)

PYTHON_RUNTIME_HOST_PREFIXES = (
    'runtime/src/main/java/dev/turboism/script/',
    'runtime/src/test/java/dev/turboism/script/',
)

PYTHON_RUNTIME_HOST_FILE_PREFIXES = (
    'runtime/src/main/java/dev/turboism/kernel/Python',
    'runtime/src/test/java/dev/turboism/kernel/Python',
    'runtime/src/main/java/dev/turboism/pluginmanagement/Python',
    'runtime/src/test/java/dev/turboism/pluginmanagement/Python',
)

PYTHON_SDK_UNIT_AND_API_TASKS = (
    'checkPythonSdkApiCurrent',
    'checkPythonSdkSelfTest',
)

PYTHON_RUNTIME_TEST_TASK = ':runtime:pythonRuntimeTests'

SHARED_PLUGIN_PREFIX = 'plugins/shared/'

_KOTLIN_COMMENT_OR_STRING_RE = re.compile(
    r'"(?:\\.|[^"\\])*"|/\*[\s\S]*?\*/|//[^\n]*'
)
_PROJECT_DEP_RE = re.compile(
    r'\bproject\s*\(\s*(?:path\s*=\s*)?"(:[^"]+)"'
)
_DEPENDS_ON_CALL_RE = re.compile(r'\bdependsOn\s*\(([^)]*)\)')
_JAR_TASK_REF_RE = re.compile(r'"(:[^"]+):jar"')
_PLUGIN_ID_RE = re.compile(r'\bid\s*\(\s*"([^"]+)"\s*\)')
_JAVA_SRCDIR_ROOT_FILE_RE = re.compile(
    r'\bjava\.srcDir\s*\(\s*rootProject\.file\s*\(\s*"([^"]+)"\s*\)\s*\)'
)
_JAVA_SRCDIR_REL_RE = re.compile(
    r'\bjava\.srcDir\s*\(\s*(?:file\s*\(\s*)?"([^"]+)"\s*\)?\s*\)'
)


def _strip_kotlin_comments(text: str) -> str:
    """Remove `//` and `/* ... */` comments while preserving quoted string literals."""
    def _replace(match: re.Match[str]) -> str:
        token = match.group(0)
        return token if token.startswith('"') else ' '

    return _KOTLIN_COMMENT_OR_STRING_RE.sub(_replace, text)


def _normalize_repo_path(path: str) -> str:
    normalized = path.replace('\\', '/')
    while normalized.startswith('./'):
        normalized = normalized[2:]
    return normalized.rstrip('/')


def _parse_project_refs(script_text: str, known_projects: set[str]) -> set[str]:
    """Extract known Gradle subproject references from a comment-stripped Kotlin build script."""
    deps: set[str] = set()
    for match in _PROJECT_DEP_RE.finditer(script_text):
        candidate = ':' + match.group(1).lstrip(':')
        if candidate in known_projects:
            deps.add(candidate)
    for call_match in _DEPENDS_ON_CALL_RE.finditer(script_text):
        for jar_match in _JAR_TASK_REF_RE.finditer(call_match.group(1)):
            candidate = ':' + jar_match.group(1).lstrip(':')
            if candidate in known_projects:
                deps.add(candidate)
    return deps


def parse_convention_dependencies(root: Path, known_projects: set[str]) -> dict[str, set[str]]:
    """Parse `buildSrc` convention plugins to map plugin IDs to their transitive project deps."""
    conventions_dir = root / 'buildSrc' / 'src' / 'main' / 'kotlin'
    if not conventions_dir.is_dir():
        return {}

    direct_deps: dict[str, set[str]] = {}
    applied_plugins: dict[str, set[str]] = {}
    for script_path in sorted(conventions_dir.glob('*.gradle.kts')):
        plugin_id = script_path.name.removesuffix('.gradle.kts')
        stripped = _strip_kotlin_comments(script_path.read_text(encoding='utf-8'))
        direct_deps[plugin_id] = _parse_project_refs(stripped, known_projects)
        applied_plugins[plugin_id] = set(_PLUGIN_ID_RE.findall(stripped))

    resolved: dict[str, set[str]] = {}
    for plugin_id in direct_deps:
        deps: set[str] = set()
        visited: set[str] = {plugin_id}
        queue: deque[str] = deque([plugin_id])
        while queue:
            current = queue.popleft()
            deps.update(direct_deps.get(current, ()))
            for child in sorted(applied_plugins.get(current, ())):
                if child in direct_deps and child not in visited:
                    visited.add(child)
                    queue.append(child)
        resolved[plugin_id] = deps
    return resolved


def _parse_external_src_dirs(script_text: str, rel_dir: str) -> set[str]:
    """Extract normalized repo-relative directories declared via `java.srcDir(...)`."""
    dirs: set[str] = set()
    for match in _JAVA_SRCDIR_ROOT_FILE_RE.finditer(script_text):
        raw = match.group(1).replace('\\', '/')
        norm = posixpath.normpath(raw).lstrip('./').rstrip('/')
        if norm and norm != '.' and not norm.startswith('..'):
            dirs.add(norm)
    for match in _JAVA_SRCDIR_REL_RE.finditer(script_text):
        raw = match.group(1).replace('\\', '/')
        norm = posixpath.normpath(posixpath.join(rel_dir, raw)).lstrip('./').rstrip('/')
        if norm and norm != '.' and not norm.startswith('..'):
            dirs.add(norm)
    return dirs


def build_project_graph(
    root: Path,
    dir_to_project: dict[str, str],
) -> tuple[dict[str, set[str]], dict[str, set[str]]]:
    """Build `(reverse_deps, external_src_dirs)` by statically parsing subproject build scripts."""
    known_projects = set(dir_to_project.values())
    convention_deps = parse_convention_dependencies(root, known_projects)
    reverse_deps: dict[str, set[str]] = {project: set() for project in known_projects}
    external_src_dirs: dict[str, set[str]] = {}

    for rel_dir, gradle_path in sorted(dir_to_project.items()):
        build_file = root / rel_dir / 'build.gradle.kts'
        if not build_file.is_file():
            continue
        stripped = _strip_kotlin_comments(build_file.read_text(encoding='utf-8'))

        deps = _parse_project_refs(stripped, known_projects)
        for plugin_id in _PLUGIN_ID_RE.findall(stripped):
            deps.update(convention_deps.get(plugin_id, ()))

        for dep in deps:
            if dep != gradle_path:
                reverse_deps.setdefault(dep, set()).add(gradle_path)

        for src_dir in _parse_external_src_dirs(stripped, rel_dir):
            external_src_dirs.setdefault(src_dir, set()).add(gradle_path)

    return reverse_deps, external_src_dirs


def expand_reverse_dependents(
    initial: set[str],
    reverse_deps: dict[str, set[str]],
) -> set[str]:
    """Return `initial` plus all transitive reverse dependents in deterministic order."""
    affected = set(initial)
    queue: deque[str] = deque(sorted(initial))
    while queue:
        current = queue.popleft()
        for dependent in sorted(reverse_deps.get(current, ())):
            if dependent not in affected:
                affected.add(dependent)
                queue.append(dependent)
    return affected


def parse_subprojects(settings_text: str) -> dict[str, str]:
    """Return a mapping of relative project directory (posix) -> Gradle path (e.g. `:plugins:demo`)."""
    include_match = re.search(r'\binclude\s*\(([\s\S]*?)\)', settings_text)
    if not include_match:
        raise ValueError('settings.gradle.kts does not declare include(...)')

    included = re.findall(r'"([^"]+)"', include_match.group(1))
    if not included:
        raise ValueError('settings.gradle.kts include(...) declares no subprojects')

    dir_overrides: dict[str, str] = {}
    for match in re.finditer(
        r'project\("([^"]+)"\)\.projectDir\s*=\s*file\("([^"]+)"\)',
        settings_text,
    ):
        gradle_path = ':' + match.group(1).lstrip(':')
        rel_dir = match.group(2).strip('/').replace('\\', '/')
        dir_overrides[gradle_path] = rel_dir

    dir_to_project: dict[str, str] = {}
    for raw in included:
        gradle_path = ':' + raw.lstrip(':')
        default_dir = raw.lstrip(':').replace(':', '/')
        rel_dir = dir_overrides.get(gradle_path, default_dir)
        dir_to_project[rel_dir] = gradle_path
    return dir_to_project


def all_module_test_tasks(dir_to_project: dict[str, str]) -> list[str]:
    """Return sorted `:test` tasks for every subproject (matching `@all-module-tests`)."""
    return sorted(f'{project}:test' for project in dir_to_project.values())


def triggers_all_module_fallback(path: str) -> bool:
    """Return True when a modified path requires running `@all-module-tests`."""
    normalized = _normalize_repo_path(path)
    if not normalized:
        return False
    if normalized in ROOT_FALLBACK_FILES:
        return True
    if '/' not in normalized and normalized.endswith('.gradle.kts'):
        return True
    return normalized.startswith(FALLBACK_PREFIXES)


def triggers_python_sdk_checks(path: str) -> bool:
    """Return True when a modified path affects Python SDK generation, contracts, or runtime."""
    normalized = _normalize_repo_path(path)
    if not normalized:
        return False
    if normalized in PYTHON_SDK_EXACT_PATHS:
        return True
    for prefix in PYTHON_SDK_PREFIXES + PYTHON_RUNTIME_HOST_PREFIXES:
        if normalized == prefix.rstrip('/') or normalized.startswith(prefix):
            return True
    return normalized.startswith(PYTHON_RUNTIME_HOST_FILE_PREFIXES)


def _with_python_sdk_tasks(tasks: set[str], *, python_sdk_affected: bool) -> list[str]:
    """Augment selected Gradle tasks with Python SDK gates, deduplicating against `:runtime:test`."""
    selected = set(tasks)
    if python_sdk_affected:
        selected.update(PYTHON_SDK_UNIT_AND_API_TASKS)
        if ':runtime:test' not in selected:
            selected.add(PYTHON_RUNTIME_TEST_TASK)
    return sorted(selected)


def select_test_tasks(
    changed_paths: list[str],
    dir_to_project: dict[str, str],
    *,
    root: Path = ROOT,
    reverse_deps: dict[str, set[str]] | None = None,
    external_src_dirs: dict[str, set[str]] | None = None,
) -> list[str]:
    """Map changed repo-relative paths to deterministic Gradle test and Python SDK gate tasks."""
    python_sdk_affected = any(triggers_python_sdk_checks(raw_path) for raw_path in changed_paths)
    for raw_path in changed_paths:
        if triggers_all_module_fallback(raw_path):
            return _with_python_sdk_tasks(
                set(all_module_test_tasks(dir_to_project)),
                python_sdk_affected=python_sdk_affected,
            )

    if reverse_deps is None or external_src_dirs is None:
        built_reverse_deps, built_external_src_dirs = build_project_graph(root, dir_to_project)
        if reverse_deps is None:
            reverse_deps = built_reverse_deps
        if external_src_dirs is None:
            external_src_dirs = built_external_src_dirs

    # Match longest subproject directory prefix first so nested projects win cleanly.
    ordered_dirs = sorted(dir_to_project.items(), key=lambda item: len(item[0]), reverse=True)
    ordered_src_dirs = sorted(external_src_dirs.items(), key=lambda item: len(item[0]), reverse=True)

    directly_affected: set[str] = set()
    for raw_path in changed_paths:
        normalized = _normalize_repo_path(raw_path)
        if not normalized:
            continue

        matched_subproject = False
        for rel_dir, gradle_path in ordered_dirs:
            if normalized == rel_dir or normalized.startswith(rel_dir + '/'):
                directly_affected.add(gradle_path)
                matched_subproject = True
                break

        matched_external = False
        for src_dir, consumers in ordered_src_dirs:
            if normalized == src_dir or normalized.startswith(src_dir + '/'):
                directly_affected.update(consumers)
                matched_external = True

        is_shared_plugin_path = (
            normalized == SHARED_PLUGIN_PREFIX.rstrip('/')
            or normalized.startswith(SHARED_PLUGIN_PREFIX)
        )
        if is_shared_plugin_path and not matched_external and not matched_subproject:
            return _with_python_sdk_tasks(
                set(all_module_test_tasks(dir_to_project)),
                python_sdk_affected=python_sdk_affected,
            )

    affected = expand_reverse_dependents(directly_affected, reverse_deps)
    return _with_python_sdk_tasks(
        {f'{project}:test' for project in affected},
        python_sdk_affected=python_sdk_affected,
    )


def git_changed_paths(root: Path, base: str, head: str) -> list[str] | None:
    """Return paths changed between `base` and `head`, or None on failure (fail closed)."""
    if not base or not base.strip():
        return None
    for diff_spec in (f'{base}...{head}', f'{base}..{head}'):
        result = subprocess.run(
            ['git', 'diff', '--name-only', diff_spec],
            cwd=root,
            capture_output=True,
            text=True,
        )
        if result.returncode == 0:
            return [line.strip() for line in result.stdout.splitlines() if line.strip()]
    return None


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=ROOT, help='Repository root directory')
    parser.add_argument('--base', default='', help='Base commit SHA to diff against')
    parser.add_argument('--head', default='HEAD', help='Head commit ref (default: HEAD)')
    parser.add_argument(
        '--paths',
        nargs='*',
        default=None,
        help='Explicit repo-relative changed paths (skips git diff; for testing)',
    )
    args = parser.parse_args(argv)

    settings_text = (args.root / 'settings.gradle.kts').read_text(encoding='utf-8')
    dir_to_project = parse_subprojects(settings_text)

    if args.paths is not None:
        tasks = select_test_tasks(args.paths, dir_to_project, root=args.root)
    else:
        changed = git_changed_paths(args.root, args.base, args.head)
        if changed is None:
            print(
                f'select_affected_tests: unable to diff against base {args.base!r}; '
                'falling back to all module tests and Python SDK gates',
                file=sys.stderr,
            )
            tasks = _with_python_sdk_tasks(
                set(all_module_test_tasks(dir_to_project)),
                python_sdk_affected=True,
            )
        else:
            tasks = select_test_tasks(changed, dir_to_project, root=args.root)

    for task in tasks:
        print(task)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
