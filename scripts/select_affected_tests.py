#!/usr/bin/env python3
"""Select Gradle subproject `:test`, plugin `:javadoc`, and root verification gates affected by PR changes.

Reads subproject includes and `projectDir` overrides from `settings.gradle.kts`,
parses subproject build scripts and `buildSrc` convention plugins for inter-module
dependencies and external `java.srcDir(...)` source trees, expands directly
affected subprojects to their transitive reverse dependents, appends `<project>:javadoc`
for every directly or transitively affected `:plugins:*` subproject, and maps non-module
and cross-module contract paths to their corresponding `checkCompletedCommit`
root verification gates via `ROOT_GATE_RULES`.

Falls back (fail-closed) to all subproject `:test` tasks (equivalent to
`@all-module-tests`), all plugin `:javadoc` tasks (equivalent to `@all-plugin-javadoc`),
plus all managed root verification gates when shared build
configuration, `sdk/**`, `core/**`, `plugins/build.gradle.kts`, or an unmapped
`plugins/shared/**` path changes, or when the base diff cannot be computed.

Developers can preview selected tasks locally with:
    python3 scripts/select_affected_tests.py --paths <repo-relative-path> [...]
"""

from __future__ import annotations

import argparse
import posixpath
import re
import subprocess
import sys
from collections import deque
from pathlib import Path
from typing import NamedTuple

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.java_source import strip_kotlin_comments as _strip_kotlin_comments

_ROOT_CANDIDATE = next(
    (
        p
        for p in Path(__file__).resolve().parents
        if (p / "gradle/common-java.gradle.kts").is_file()
        or ((p / "settings.gradle.kts").is_file() and (p / "scripts").is_dir())
    ),
    None,
)
if _ROOT_CANDIDATE is None:
    raise ValueError(f"no Turboism repository root above {Path(__file__).resolve()}")
ROOT: Path = _ROOT_CANDIDATE

ROOT_FALLBACK_FILES = frozenset(
    {
        "build.gradle.kts",
        "settings.gradle.kts",
        "gradle.properties",
        "gradlew",
        "gradlew.bat",
        "plugins/build.gradle.kts",
    }
)

FALLBACK_PREFIXES = (
    "gradle/",
    "buildSrc/",
    "sdk/",
    "core/",
)

PYTHON_SDK_EXACT_PATHS = frozenset(
    {
        "scripts/generate_python_sdk.py",
        "scripts/python-sdk-read-only-manifest.json",
        "scripts/python-sdk-static-permission-manifest.json",
        "scripts/python-sdk-thread-affinity-manifest.json",
        "scripts/test/run_host_tooling_selftest.py",
        "scripts/test/test_generate_python_sdk.py",
        "scripts/test/test_python_event_subscription.py",
        "scripts/test/test_python_worker_sandbox.py",
        "sdk/api-contracts/python-current.json",
    }
)

PYTHON_SDK_PREFIXES = (
    "scripts/python_sdk_gen/",
    "scripts/python_sdk_template/",
    "scripts/sdk-api/",
    "sdk/",
)

PYTHON_RUNTIME_HOST_PREFIXES = (
    "runtime/src/main/java/dev/turboism/script/",
    "runtime/src/test/java/dev/turboism/script/",
)

PYTHON_RUNTIME_HOST_FILE_PREFIXES = (
    "runtime/src/main/java/dev/turboism/kernel/Python",
    "runtime/src/test/java/dev/turboism/kernel/Python",
    "runtime/src/main/java/dev/turboism/pluginmanagement/Python",
    "runtime/src/test/java/dev/turboism/pluginmanagement/Python",
)

PYTHON_SDK_API_TASK = "checkPythonSdkApiCurrent"
PYTHON_SDK_SELFTEST_TASK = "checkPythonSdkSelfTest"
PYTHON_RUNTIME_TEST_TASK = ":runtime:pythonRuntimeTests"
RUNTIME_SWING_UI_TEST_TASK = ":runtime:swingUiTest"

SHARED_PLUGIN_PREFIX = "plugins/shared/"


class RootGateRule(NamedTuple):
    """Declarative POSIX path-matching rule for a `checkCompletedCommit` root gate."""

    exact: frozenset[str] = frozenset()
    prefixes: tuple[str, ...] = ()
    globs: tuple[str, ...] = ()


# Declarative mapping from repo-relative POSIX paths to root `check*` gates that
# belong to `checkCompletedCommit` outside `devCheck` and `checkIntegration`.
# Inputs stay aligned with the Gradle task declarations in `gradle/verification/*.gradle.kts`,
# `gradle/sdk-api.gradle.kts`, and `gradle/image-archive-validation.gradle.kts`.
ROOT_GATE_RULES: dict[str, RootGateRule] = {
    "checkBootstrapReceipt": RootGateRule(
        exact=frozenset(
            {
                "scripts/test/test_bootstrap_receipt.py",
                "packaging/framework-update-layout.json",
                "packaging/windows-installer/bootstrap-receipt.ps1",
                "packaging/windows-installer/assemble-release.sh",
                "packaging/windows-installer/installer.nsi",
                "packaging/windows-installer/configure_turboism.ps1",
                "packaging/windows-installer/launch-cubism-turboism.ps1",
                "runtime/src/main/java/dev/turboism/update/UpdateManifestEntry.java",
            }
        ),
        prefixes=("scripts/release/turboism_release/",),
    ),
    "checkFrameworkUpdateTooling": RootGateRule(
        exact=frozenset(
            {
                ".github/workflows/release.yml",
                ".github/workflows/release-github-only.yml",
                ".github/workflows/framework-nightly-publish.yml",
                ".github/workflows/framework-release-signing.yml",
                "scripts/test/test_release_tooling.py",
                "bootstrap/build.gradle.kts",
                "LICENSE",
            }
        ),
        prefixes=(
            "scripts/release/",
            "packaging/",
        ),
        globs=("scripts/test/test_framework_*.py",),
    ),
    "checkHostToolingSelfTest": RootGateRule(
        prefixes=(
            "scripts/dev/",
            "scripts/test/",
            "scripts/turboism_dev/",
            "compatibility/",
            "scripts/preview/",
            "scripts/python_sdk_template/",
        ),
    ),
    "checkLocalizedChangelogsSelfTest": RootGateRule(
        exact=frozenset(
            {
                "scripts/release/render_localized_changelogs.py",
                "scripts/test/test_render_localized_changelogs.py",
            }
        ),
    ),
    "checkNativeHookHandles": RootGateRule(
        prefixes=("testing/host-validation/image-archive/",),
    ),
    "checkNativeTextureFactorySelection": RootGateRule(
        prefixes=("testing/host-validation/image-archive/",),
    ),
    "checkPerformanceProbeReports": RootGateRule(
        exact=frozenset(
            {
                "scripts/preview/verify-cubism-performance-probe.py",
                "scripts/test/test_image_performance_probe.py",
            }
        ),
    ),
    "checkPluginEventReference": RootGateRule(
        exact=frozenset(
            {
                "scripts/plugin_event_metadata.py",
                "scripts/test/generate_plugin_event_reference.py",
            }
        ),
        globs=("plugins/*/src/main/resources/META-INF/turboism/plugin.json",),
    ),
    "checkSdkApiBaselineTool": RootGateRule(
        exact=frozenset(
            {
                "scripts/test/test_sdk_api_baseline.sh",
            }
        ),
        prefixes=("scripts/sdk-api/",),
        globs=("scripts/test/sdk_api_baseline_selftest*.py",),
    ),
    "checkStructuredChangelogSelfTest": RootGateRule(
        exact=frozenset(
            {
                "distribution/changelog.json",
                "scripts/release/changelog.py",
                "scripts/release/turboism_release/changelog.py",
                "scripts/test/test_structured_changelog.py",
            }
        ),
    ),
    "checkVerificationSources": RootGateRule(
        exact=frozenset(
            {
                "scripts/generate_verification_sources.py",
                "compatibility/cubism/reviewed-releases.json",
                "scripts/preview/reviewed_host_artifacts.py",
            }
        ),
        prefixes=(
            "scripts/verification-sources/",
            "scripts/turboism_dev/",
            "runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes/",
            "runtime/src/main/java/dev/turboism/mapping/verification/",
            "runtime/src/main/java/dev/turboism/adapter/cubism/",
            "runtime/src/main/java/dev/turboism/ui/",
        ),
    ),
}

# Explicit exclusions for `checkCompletedCommit`-only root `check*` gates that are
# intentionally omitted from PR path selection, mapped to a non-empty rationale.
ROOT_GATE_EXCLUSIONS: dict[str, str] = {}

# Declarative mapping from repo-relative POSIX paths to targeted `checkIntegration`
# packaging/layout gates that should also run on pull requests (kept separate from
# `ROOT_GATE_RULES` so `completed_commit_only_root_gates` invariants stay exact).
INTEGRATION_GATE_RULES: dict[str, RootGateRule] = {
    "checkCubismHostValidationLocalTransport": RootGateRule(
        exact=frozenset(
            {
                "scripts/test/test_cubism_host_validation_local_transport.sh",
                "scripts/preview/host-validation-transport.sh",
                "scripts/preview/host-validation-env.sh",
                "scripts/preview/run-cubism-host-validation.sh",
            }
        ),
    ),
    "checkHistoryValidationProbePackaging": RootGateRule(
        exact=frozenset(
            {
                "scripts/test/test_history_validation_probe_packaging.sh",
                "scripts/preview/package-windows-history-panel-validation.sh",
                "scripts/preview/run-history-native-ui-validation.sh",
                "scripts/preview/run-history-primary-validation.sh",
                "scripts/preview/run-cubism-host-validation.sh",
                "scripts/preview/host-validation-env.sh",
                "scripts/preview/host-validation-transport.sh",
            }
        ),
    ),
    "checkPreviewBundleLayout": RootGateRule(
        exact=frozenset(
            {
                "gradle/distribution-preview.gradle.kts",
                "packaging/README-preview.md",
                "scripts/preview/launch-cubism-turboism.bat",
                "scripts/preview/launch-cubism-turboism.ps1",
                "scripts/preview/run-preview.bat",
            }
        ),
        prefixes=("bootstrap/",),
    ),
    "checkPsdClipMaskHostValidationBundle": RootGateRule(
        exact=frozenset(
            {
                "scripts/preview/package-windows-psd-clip-mask-validation.sh",
                "scripts/preview/check-psd-clip-mask-validation-bundle.sh",
                "scripts/preview/windows-psd-clip-mask-validation-plugin.json",
                "scripts/preview/windows-psd-clip-mask-validation-messages.properties",
                "testing/integration-tests/src/test/java/dev/turboism/tests/plugin/WindowsPsdClipMaskValidationProbe.java",
            }
        ),
        prefixes=("plugins/psd-clip-mask-import/",),
    ),
}

_KOTLIN_COMMENT_OR_STRING_RE = re.compile(r'"(?:\\.|[^"\\])*"|/\*[\s\S]*?\*/|//[^\n]*')
_PROJECT_DEP_RE = re.compile(r'\bproject\s*\(\s*(?:path\s*=\s*)?"(:[^"]+)"')
_DEPENDS_ON_CALL_RE = re.compile(r"\bdependsOn\s*\(([^)]*)\)")
_JAR_TASK_REF_RE = re.compile(r'"(:[^"]+):jar"')
_PLUGIN_ID_RE = re.compile(r'\bid\s*\(\s*"([^"]+)"\s*\)')
_JAVA_SRCDIR_ROOT_FILE_RE = re.compile(
    r'\bjava\.srcDir\s*\(\s*rootProject\.file\s*\(\s*"([^"]+)"\s*\)\s*\)'
)
_JAVA_SRCDIR_REL_RE = re.compile(r'\bjava\.srcDir\s*\(\s*(?:file\s*\(\s*)?"([^"]+)"\s*\)?\s*\)')


def _normalize_repo_path(path: str) -> str:
    normalized = path.replace("\\", "/")
    while normalized.startswith("./"):
        normalized = normalized[2:]
    return normalized.rstrip("/")


def _parse_project_refs(script_text: str, known_projects: set[str]) -> set[str]:
    """Extract known Gradle subproject references from a comment-stripped Kotlin build script."""
    deps: set[str] = set()
    for match in _PROJECT_DEP_RE.finditer(script_text):
        candidate = ":" + match.group(1).lstrip(":")
        if candidate in known_projects:
            deps.add(candidate)
    for call_match in _DEPENDS_ON_CALL_RE.finditer(script_text):
        for jar_match in _JAR_TASK_REF_RE.finditer(call_match.group(1)):
            candidate = ":" + jar_match.group(1).lstrip(":")
            if candidate in known_projects:
                deps.add(candidate)
    return deps


def parse_convention_dependencies(root: Path, known_projects: set[str]) -> dict[str, set[str]]:
    """Parse `buildSrc` convention plugins to map plugin IDs to their transitive project deps."""
    conventions_dir = root / "buildSrc" / "src" / "main" / "kotlin"
    if not conventions_dir.is_dir():
        return {}

    direct_deps: dict[str, set[str]] = {}
    applied_plugins: dict[str, set[str]] = {}
    for script_path in sorted(conventions_dir.glob("*.gradle.kts")):
        plugin_id = script_path.name.removesuffix(".gradle.kts")
        stripped = _strip_kotlin_comments(script_path.read_text(encoding="utf-8"))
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
        raw = match.group(1).replace("\\", "/")
        norm = posixpath.normpath(raw).lstrip("./").rstrip("/")
        if norm and norm != "." and not norm.startswith(".."):
            dirs.add(norm)
    for match in _JAVA_SRCDIR_REL_RE.finditer(script_text):
        raw = match.group(1).replace("\\", "/")
        norm = posixpath.normpath(posixpath.join(rel_dir, raw)).lstrip("./").rstrip("/")
        if norm and norm != "." and not norm.startswith(".."):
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
        build_file = root / rel_dir / "build.gradle.kts"
        if not build_file.is_file():
            continue
        stripped = _strip_kotlin_comments(build_file.read_text(encoding="utf-8"))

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
    include_match = re.search(r"\binclude\s*\(([\s\S]*?)\)", settings_text)
    if not include_match:
        raise ValueError("settings.gradle.kts does not declare include(...)")

    included = re.findall(r'"([^"]+)"', include_match.group(1))
    if not included:
        raise ValueError("settings.gradle.kts include(...) declares no subprojects")

    dir_overrides: dict[str, str] = {}
    for match in re.finditer(
        r'project\("([^"]+)"\)\.projectDir\s*=\s*file\("([^"]+)"\)',
        settings_text,
    ):
        gradle_path = ":" + match.group(1).lstrip(":")
        rel_dir = match.group(2).strip("/").replace("\\", "/")
        dir_overrides[gradle_path] = rel_dir

    dir_to_project: dict[str, str] = {}
    for raw in included:
        gradle_path = ":" + raw.lstrip(":")
        default_dir = raw.lstrip(":").replace(":", "/")
        rel_dir = dir_overrides.get(gradle_path, default_dir)
        dir_to_project[rel_dir] = gradle_path
    return dir_to_project


def all_module_test_tasks(dir_to_project: dict[str, str]) -> list[str]:
    """Return sorted `:test` tasks for every subproject (matching `@all-module-tests`)."""
    return sorted(f"{project}:test" for project in dir_to_project.values())


def all_plugin_javadoc_tasks(dir_to_project: dict[str, str]) -> list[str]:
    """Return sorted `:javadoc` tasks for every plugin subproject (matching `@all-plugin-javadoc`)."""
    return sorted(
        f"{project}:javadoc"
        for project in dir_to_project.values()
        if project.startswith(":plugins:")
    )


def all_root_gate_tasks() -> list[str]:
    """Return sorted root verification gate tasks managed by `ROOT_GATE_RULES`."""
    return sorted(ROOT_GATE_RULES)


def all_integration_gate_tasks() -> list[str]:
    """Return sorted `checkIntegration` gate tasks managed by `INTEGRATION_GATE_RULES`."""
    return sorted(INTEGRATION_GATE_RULES)


def all_fallback_tasks(dir_to_project: dict[str, str]) -> list[str]:
    """Return sorted fail-closed fallback tasks: all subproject `:test`, `:runtime:swingUiTest`, plugin `:javadoc`, and managed root/integration gates."""
    return sorted(
        {
            *all_module_test_tasks(dir_to_project),
            RUNTIME_SWING_UI_TEST_TASK,
            *all_plugin_javadoc_tasks(dir_to_project),
            *all_root_gate_tasks(),
            *all_integration_gate_tasks(),
        }
    )


def _glob_matches(pattern: str, path: str) -> bool:
    """Match a normalized POSIX relative path against a segment-aware glob pattern."""
    regex_parts: list[str] = ["^"]
    index = 0
    length = len(pattern)
    while index < length:
        if pattern.startswith("**/", index):
            regex_parts.append("(?:.+/)?")
            index += 3
        elif pattern[index : index + 2] == "**":
            regex_parts.append(".*")
            index += 2
        elif pattern[index] == "*":
            regex_parts.append("[^/]*")
            index += 1
        elif pattern[index] == "?":
            regex_parts.append("[^/]")
            index += 1
        else:
            regex_parts.append(re.escape(pattern[index]))
            index += 1
    regex_parts.append("$")
    return re.match("".join(regex_parts), path) is not None


def _rule_matches_path(rule: RootGateRule, normalized_path: str) -> bool:
    """Return True when a normalized repo-relative POSIX path matches `rule`."""
    if normalized_path in rule.exact:
        return True
    for prefix in rule.prefixes:
        bare = prefix.rstrip("/")
        if normalized_path == bare or normalized_path.startswith(bare + "/"):
            return True
    return any(_glob_matches(pattern, normalized_path) for pattern in rule.globs)


def select_root_gate_tasks(changed_paths: list[str]) -> list[str]:
    """Map changed repo-relative paths to deterministic `checkCompletedCommit` root gate tasks."""
    selected: set[str] = set()
    for raw_path in changed_paths:
        normalized = _normalize_repo_path(raw_path)
        if not normalized:
            continue
        for gate_name, rule in ROOT_GATE_RULES.items():
            if _rule_matches_path(rule, normalized):
                selected.add(gate_name)
    return sorted(selected)


def select_integration_gate_tasks(changed_paths: list[str]) -> list[str]:
    """Map changed repo-relative paths to deterministic `checkIntegration` gate tasks."""
    selected: set[str] = set()
    for raw_path in changed_paths:
        normalized = _normalize_repo_path(raw_path)
        if not normalized:
            continue
        for gate_name, rule in INTEGRATION_GATE_RULES.items():
            if _rule_matches_path(rule, normalized):
                selected.add(gate_name)
    return sorted(selected)


def triggers_all_module_fallback(path: str) -> bool:
    """Return True when a modified path requires running `@all-module-tests` and all managed root gates."""
    normalized = _normalize_repo_path(path)
    if not normalized:
        return False
    if normalized in ROOT_FALLBACK_FILES:
        return True
    if "/" not in normalized and normalized.endswith(".gradle.kts"):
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
        if normalized == prefix.rstrip("/") or normalized.startswith(prefix):
            return True
    return normalized.startswith(PYTHON_RUNTIME_HOST_FILE_PREFIXES)


def _with_python_sdk_tasks(tasks: set[str], *, python_sdk_affected: bool) -> list[str]:
    """Augment selected Gradle tasks with Python SDK gates, deduplicating against broader suites."""
    selected = set(tasks)
    if python_sdk_affected:
        selected.add(PYTHON_SDK_API_TASK)
        if "checkHostToolingSelfTest" not in selected:
            selected.add(PYTHON_SDK_SELFTEST_TASK)
        if ":runtime:test" not in selected:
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
    """Map changed repo-relative paths to deterministic subproject `:test`, Python SDK, and root gate tasks."""
    python_sdk_affected = any(triggers_python_sdk_checks(raw_path) for raw_path in changed_paths)
    for raw_path in changed_paths:
        if triggers_all_module_fallback(raw_path):
            return all_fallback_tasks(dir_to_project)

    if reverse_deps is None or external_src_dirs is None:
        built_reverse_deps, built_external_src_dirs = build_project_graph(root, dir_to_project)
        if reverse_deps is None:
            reverse_deps = built_reverse_deps
        if external_src_dirs is None:
            external_src_dirs = built_external_src_dirs

    # Match longest subproject directory prefix first so nested projects win cleanly.
    ordered_dirs = sorted(dir_to_project.items(), key=lambda item: len(item[0]), reverse=True)
    ordered_src_dirs = sorted(
        external_src_dirs.items(), key=lambda item: len(item[0]), reverse=True
    )

    directly_affected: set[str] = set()
    for raw_path in changed_paths:
        normalized = _normalize_repo_path(raw_path)
        if not normalized:
            continue

        matched_subproject = False
        for rel_dir, gradle_path in ordered_dirs:
            if normalized == rel_dir or normalized.startswith(rel_dir + "/"):
                directly_affected.add(gradle_path)
                matched_subproject = True
                break

        matched_external = False
        for src_dir, consumers in ordered_src_dirs:
            if normalized == src_dir or normalized.startswith(src_dir + "/"):
                directly_affected.update(consumers)
                matched_external = True

        is_shared_plugin_path = normalized == SHARED_PLUGIN_PREFIX.rstrip(
            "/"
        ) or normalized.startswith(SHARED_PLUGIN_PREFIX)
        if is_shared_plugin_path and not matched_external and not matched_subproject:
            return all_fallback_tasks(dir_to_project)

    affected = expand_reverse_dependents(directly_affected, reverse_deps)
    selected_tasks = {f"{project}:test" for project in affected}
    if RUNTIME_PROJECT in affected:
        selected_tasks.add(RUNTIME_SWING_UI_TEST_TASK)
    selected_tasks.update(
        f"{project}:javadoc" for project in affected if project.startswith(":plugins:")
    )
    selected_tasks.update(select_root_gate_tasks(changed_paths))
    selected_tasks.update(select_integration_gate_tasks(changed_paths))
    return _with_python_sdk_tasks(selected_tasks, python_sdk_affected=python_sdk_affected)


def git_changed_paths(root: Path, base: str, head: str) -> list[str] | None:
    """Return paths changed between `base` and `head`, or None on failure (fail closed)."""
    if not base or not base.strip():
        return None
    for diff_spec in (f"{base}...{head}", f"{base}..{head}"):
        result = subprocess.run(
            ["git", "diff", "--no-renames", "--name-only", diff_spec],
            cwd=root,
            capture_output=True,
            text=True,
        )
        if result.returncode == 0:
            return [line.strip() for line in result.stdout.splitlines() if line.strip()]
    return None


PR_FULL_GATES = (":buildSrc:test", ":buildSrc:spotlessCheck", "devCheck")
PR_BASE_GATES = frozenset({"checkRepositoryHygiene", "checkMarkdownLinks"})
PR_TEST_ONLY_GATES = frozenset({"checkDuplicateJavaImports"})
PR_RUNTIME_GATES = frozenset(
    {
        "checkDuplicateJavaImports",
        "checkModuleBoundaries",
        "checkPackageLayout",
        "checkSuppressWarnings",
        "checkThrowableContainment",
        ":runtime:admissionPreflightTest",
        ":runtime:checkHeadlessRuntimeClasspath",
    }
)
PR_PYTHON_SCRIPT_GATES = frozenset(
    {
        "checkFormattingCoverage",
        "checkPythonLint",
        "checkPythonTestTypecheck",
        "checkPythonTypecheck",
        "checkScriptRatchets",
    }
)
PR_PYTHON_SCRIPT_FALLBACK_PREFIXES = (
    "scripts/verification-sources/",
    "scripts/sdk-api/",
    "scripts/python_sdk_gen/",
    "scripts/python_sdk_template/",
    "scripts/release/",
    "scripts/test/java/",
)
PR_PYTHON_SCRIPT_FALLBACK_EXACT = frozenset(
    {
        "scripts/generate_python_sdk.py",
        "scripts/select_affected_tests.py",
    }
)
PR_PLUGIN_GATES = frozenset(
    {
        "checkPluginBoundaries",
        "checkPluginPermissionAudit",
        "checkPluginApiFloors",
        "checkPluginApiRanges",
        "checkGeneratedSubscriberCatalogs",
        "checkArchitectureRules",
        "checkOfficialPluginI18nCompleteness",
        "validatePluginMeta",
        "checkOfficialPluginReadmes",
        "checkCodeQuality",
        "checkDuplicateJavaImports",
        "checkPackageLayout",
        "checkThrowableContainment",
        "checkSuppressWarnings",
    }
)
PR_CHANGELOG_GATES = frozenset({"checkLocalizedChangelogs", "checkStructuredChangelog"})
PR_DOCUMENT = RootGateRule(prefixes=("docs/",), globs=("README*.md", "plugins/*/README*.md"))
PR_CHANGELOG = RootGateRule(
    exact=frozenset({"distribution/changelog.json"}), globs=("docs/*/CHANGELOG.md",)
)
PR_PLUGIN_README = RootGateRule(globs=("plugins/*/README*.md",))
PR_README_GATES = frozenset({"checkOfficialPluginReadmes", "checkPluginApiRanges"})
MARKDOWN_SUFFIX = ".md"
PYTHON_SUFFIX = ".py"
SCRIPTS_PREFIX = "scripts/"
PLUGIN_PROJECT_PREFIX = ":plugins:"
PLUGIN_PRODUCTION = "/src/main/"
PLUGIN_TEST = "/src/test/"
MODULE_TEST_SUFFIX = ":test"
MODULE_FORMAT_SUFFIX = ":spotlessCheck"
RUNTIME_PRODUCTION_PREFIXES = ("runtime/src/main/", "runtime/src/testFixtures/")
RUNTIME_TEST_PREFIX = "runtime/src/test/"
INTEGRATION_TEST_PREFIX = "testing/integration-tests/src/test/"
TEST_SUPPORT_PREFIX = "testing/test-support/src/"
RUNTIME_PROJECT = ":runtime"
INTEGRATION_TESTS_PROJECT = ":testing:integration-tests"


def _is_narrow_python_script(path: str) -> bool:
    """Return True when a Python script change does not affect Java generation or release tooling."""
    return (
        path.startswith(SCRIPTS_PREFIX)
        and path.endswith(PYTHON_SUFFIX)
        and path not in PR_PYTHON_SCRIPT_FALLBACK_EXACT
        and not path.startswith(PR_PYTHON_SCRIPT_FALLBACK_PREFIXES)
    )


def select_pr_tasks(
    changed_paths: list[str] | None, dir_to_project: dict[str, str], *, root: Path = ROOT
) -> list[str]:
    """Allow narrow checks only when every path has a known verification route."""
    paths = [_normalize_repo_path(path) for path in changed_paths or ()]
    plugin_dirs = tuple(
        directory
        for directory, project in dir_to_project.items()
        if project.startswith(PLUGIN_PROJECT_PREFIX)
    )
    production = tuple(directory + PLUGIN_PRODUCTION for directory in plugin_dirs)
    tests = tuple(directory + PLUGIN_TEST for directory in plugin_dirs)
    gates = set(PR_BASE_GATES)
    sources = []
    for path in paths:
        if _rule_matches_path(PR_CHANGELOG, path):
            gates.update(PR_CHANGELOG_GATES)
        elif path.endswith(MARKDOWN_SUFFIX) and _rule_matches_path(PR_DOCUMENT, path):
            if _rule_matches_path(PR_PLUGIN_README, path):
                gates.update(PR_README_GATES)
        elif path.startswith(production):
            gates.update(PR_PLUGIN_GATES)
            sources.append(path)
        elif path.startswith(tests):
            sources.append(path)
        elif path.startswith(RUNTIME_PRODUCTION_PREFIXES):
            gates.update(PR_RUNTIME_GATES)
            sources.append(path)
        elif path.startswith(RUNTIME_TEST_PREFIX):
            gates.update(PR_TEST_ONLY_GATES)
            gates.add(RUNTIME_PROJECT + MODULE_TEST_SUFFIX)
            gates.add(RUNTIME_SWING_UI_TEST_TASK)
            gates.add(RUNTIME_PROJECT + MODULE_FORMAT_SUFFIX)
        elif path.startswith(INTEGRATION_TEST_PREFIX):
            gates.update(PR_TEST_ONLY_GATES)
            gates.add(INTEGRATION_TESTS_PROJECT + MODULE_TEST_SUFFIX)
            gates.add(INTEGRATION_TESTS_PROJECT + MODULE_FORMAT_SUFFIX)
        elif path.startswith(TEST_SUPPORT_PREFIX):
            gates.update(PR_TEST_ONLY_GATES)
            sources.append(path)
        elif _is_narrow_python_script(path):
            gates.update(PR_PYTHON_SCRIPT_GATES)
        else:
            return [*PR_FULL_GATES, *all_fallback_tasks(dir_to_project)]

    if not paths:
        return [*PR_FULL_GATES, *all_fallback_tasks(dir_to_project)]
    if sources:
        affected = select_test_tasks(sources, dir_to_project, root=root)
        gates.update(affected)
        gates.update(
            task.removesuffix(MODULE_TEST_SUFFIX) + MODULE_FORMAT_SUFFIX
            for task in affected
            if task.endswith(MODULE_TEST_SUFFIX)
        )
    gates.update(select_root_gate_tasks(paths))
    gates.update(select_integration_gate_tasks(paths))
    python_sdk_affected = any(triggers_python_sdk_checks(path) for path in paths)
    return _with_python_sdk_tasks(gates, python_sdk_affected=python_sdk_affected)


def main(argv: list[str] | None = None) -> int:
    """CLI entry point for select_affected_tests.py."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT, help="Repository root directory")
    parser.add_argument("--base", default="", help="Base commit SHA to diff against")
    parser.add_argument("--head", default="HEAD", help="Head commit ref (default: HEAD)")
    parser.add_argument(
        "--paths",
        nargs="*",
        default=None,
        help="Explicit repo-relative changed paths (skips git diff; for testing)",
    )
    parser.add_argument(
        "--pr", action="store_true", help="Include the required PR development gates"
    )
    args = parser.parse_args(argv)

    settings_text = (args.root / "settings.gradle.kts").read_text(encoding="utf-8")
    dir_to_project = parse_subprojects(settings_text)

    changed = (
        args.paths if args.paths is not None else git_changed_paths(args.root, args.base, args.head)
    )
    if changed is None:
        print(
            f"select_affected_tests: unable to diff against base {args.base!r}; "
            "falling back to all module tests and managed root gates",
            file=sys.stderr,
        )
    if args.pr:
        tasks = select_pr_tasks(changed, dir_to_project, root=args.root)
    elif changed is None:
        tasks = all_fallback_tasks(dir_to_project)
    else:
        tasks = select_test_tasks(changed, dir_to_project, root=args.root)

    for task in tasks:
        print(task)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
