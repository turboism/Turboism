#!/usr/bin/env python3
"""Select Gradle subproject `:test` tasks affected by pull request file changes.

Reads subproject includes and `projectDir` overrides from `settings.gradle.kts`,
maps changed paths to their owning Gradle subproject `:test` tasks, and falls
back to all subproject `:test` tasks (equivalent to `@all-module-tests`) when
shared build configuration, `sdk/**`, or `core/**` changes, or when the base
diff cannot be computed.
"""
from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

ROOT_FALLBACK_FILES = frozenset({
    'build.gradle.kts',
    'settings.gradle.kts',
    'gradle.properties',
    'gradlew',
    'gradlew.bat',
})

FALLBACK_PREFIXES = (
    'gradle/',
    'buildSrc/',
    'sdk/',
    'core/',
)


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
    normalized = path.replace('\\', '/').lstrip('./')
    if not normalized:
        return False
    if normalized in ROOT_FALLBACK_FILES:
        return True
    if '/' not in normalized and normalized.endswith('.gradle.kts'):
        return True
    return normalized.startswith(FALLBACK_PREFIXES)


def select_test_tasks(changed_paths: list[str], dir_to_project: dict[str, str]) -> list[str]:
    """Map changed repo-relative paths to deterministic Gradle `:test` tasks."""
    for raw_path in changed_paths:
        if triggers_all_module_fallback(raw_path):
            return all_module_test_tasks(dir_to_project)

    # Match longest subproject directory prefix first so nested projects win cleanly.
    ordered_dirs = sorted(dir_to_project.items(), key=lambda item: len(item[0]), reverse=True)
    selected: set[str] = set()
    for raw_path in changed_paths:
        normalized = raw_path.replace('\\', '/').lstrip('./')
        if not normalized:
            continue
        for rel_dir, gradle_path in ordered_dirs:
            if normalized == rel_dir or normalized.startswith(rel_dir + '/'):
                selected.add(f'{gradle_path}:test')
                break
    return sorted(selected)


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
        tasks = select_test_tasks(args.paths, dir_to_project)
    else:
        changed = git_changed_paths(args.root, args.base, args.head)
        if changed is None:
            print(
                f'select_affected_tests: unable to diff against base {args.base!r}; '
                'falling back to all module tests',
                file=sys.stderr,
            )
            tasks = all_module_test_tasks(dir_to_project)
        else:
            tasks = select_test_tasks(changed, dir_to_project)

    for task in tasks:
        print(task)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
