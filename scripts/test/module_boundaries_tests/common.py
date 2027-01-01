#!/usr/bin/env python3
"""Run end-to-end Gradle fixtures for module boundaries and plugin permissions.

The boundary rules themselves are unit-tested in ``buildSrc`` (``dev.turboism.gradle.internal
.boundary``): each source-shaped and bytecode-shaped predicate used to cost a full Gradle build
here, which made the suite 16 builds long and still left the predicates uncovered when it was not
run. What is left is the wiring, which only a real build can prove:

* ``plugin-host-ui-traversal-whitespace``: a violation the buildSrc scanner finds must reach the
  Gradle log through ``checkModuleBoundaries``, in the message the scanner produces.
* ``host-ui-traversal-comment-ok``: a source whose same tokens sit in a comment and a string
  literal must pass, which is what proves ``checkModuleBoundaries`` asks the scanner at all.
"""

from __future__ import annotations

import os
import shutil
import subprocess
import tempfile
from concurrent.futures import (
    ThreadPoolExecutor as ThreadPoolExecutor,
)
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
# The wrapper is a shell script on POSIX and a batch file on Windows; the fixtures run on both.
GRADLEW = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
BOUNDARY_SCRIPT = ROOT / "gradle/module-boundaries.gradle.kts"
BUILDSRC_INTERNAL = ROOT / "buildSrc/src/main/java/dev/turboism/gradle/internal"


def write_buildsrc(root: Path) -> None:
    """The boundary script calls into buildSrc; fixtures replicate the classes it imports."""
    internal = root / "buildSrc/src/main/java/dev/turboism/gradle/internal"
    boundary = internal / "boundary"
    boundary.mkdir(parents=True)
    shutil.copy2(
        BUILDSRC_INTERNAL / "VerificationStamps.java",
        internal / "VerificationStamps.java",
    )
    for source in sorted((BUILDSRC_INTERNAL / "boundary").glob("*.java")):
        shutil.copy2(source, boundary / source.name)


def write_project(
    project: Path,
    source: str = "",
    extra_src_dirs: tuple[str, ...] = (),
    project_deps: tuple[str, ...] = (),
) -> None:
    project.mkdir(parents=True, exist_ok=True)
    extra_block = ""
    if extra_src_dirs:
        lines = "\n".join(f'    java.srcDir("{src_dir}")' for src_dir in extra_src_dirs)
        extra_block = f"\nsourceSets.main {{\n{lines}\n}}\n"
    deps_block = ""
    if project_deps:
        dep_lines = "\n".join(f'    implementation(project("{dep}"))' for dep in project_deps)
        deps_block = f"\ndependencies {{\n{dep_lines}\n}}\n"
    (project / "build.gradle.kts").write_text(
        "plugins {\n    `java-library`\n}\n" + extra_block + deps_block,
        encoding="utf-8",
    )
    if source:
        source_file = project / "src/main/java/Fixture.java"
        source_file.parent.mkdir(parents=True, exist_ok=True)
        source_file.write_text(source, encoding="utf-8")


def write_runtime_source(root: Path, relative: str, source: str) -> None:
    """Write one ``:runtime`` source relative to ``runtime/src/main/java/dev/turboism``.

    The boundary task never compiles ``:runtime``, so these fixtures pin the scanning rules
    without the source having to resolve against a real core package.
    """
    source_file = root / "runtime/src/main/java/dev/turboism" / relative
    source_file.parent.mkdir(parents=True, exist_ok=True)
    source_file.write_text(source, encoding="utf-8")


def write_bootstrap_source(root: Path, relative: str, source: str) -> None:
    """Write one ``:bootstrap`` source relative to ``bootstrap/src/main/java/dev/turboism/bootstrap``."""
    source_file = root / "bootstrap/src/main/java/dev/turboism/bootstrap" / relative
    source_file.parent.mkdir(parents=True, exist_ok=True)
    source_file.write_text(source, encoding="utf-8")


def write_fixture_build(
    root: Path,
    plugin_source: str,
    resource_source: str,
    runtime_sources: tuple[tuple[str, str], ...] = (),
    shared_plugin_sources: tuple[tuple[str, str], ...] = (),
    bootstrap_sources: tuple[tuple[str, str], ...] = (),
    bootstrap_deps: tuple[str, ...] = (":runtime", ":sdk", ":core-contract"),
    event_processor_deps: tuple[str, ...] = (":sdk",),
) -> None:
    policy = root / "gradle/module-boundaries.gradle.kts"
    policy.parent.mkdir()
    policy.write_bytes(BOUNDARY_SCRIPT.read_bytes())
    boundaries_src = ROOT / "gradle/boundaries"
    if boundaries_src.is_dir():
        boundaries_dst = root / "gradle/boundaries"
        boundaries_dst.mkdir()
        for config in sorted(boundaries_src.glob("*.json")):
            shutil.copy2(config, boundaries_dst / config.name)
    write_buildsrc(root)
    (root / "settings.gradle.kts").write_text(
        'rootProject.name = "boundary-fixture"\n'
        'include(":bootstrap", ":event-processor", ":sdk", ":runtime", ":core-contract", '
        '":persistence-core", ":compatibility-policy", ":plugins:fixture")\n'
        # The kernel and admission-policy gates read the consolidated ``core/`` layout, so the
        # fixture projects have to live there too instead of at the top level.
        'project(":persistence-core").projectDir = file("core/persistence")\n'
        'project(":compatibility-policy").projectDir = file("core/compatibility-policy")\n'
        'project(":event-processor").projectDir = file("core/event-processor")\n',
        encoding="utf-8",
    )
    (root / "build.gradle.kts").write_text(
        'tasks.register("checkSdkV4ExactApiCompatibility")\n'
        'apply(from = "gradle/module-boundaries.gradle.kts")\n',
        encoding="utf-8",
    )
    write_project(root / "bootstrap", project_deps=bootstrap_deps)
    write_project(root / "core/event-processor", project_deps=event_processor_deps)
    write_project(root / "sdk")
    write_project(root / "runtime")
    write_project(root / "core-contract")
    # The kernel and admission-policy gates need a minimal, contract-clean tree to pass, and the
    # script depends on their classes, so both are compiled by every fixture.
    write_project(
        root / "core/persistence",
        "package dev.turboism.persistence.config;\n\n"
        "import java.util.List;\n\n"
        "final class Fixture { List<String> values() { return List.of(); } }\n",
    )
    write_project(
        root / "core/compatibility-policy",
        "package dev.turboism.compatibility.policy;\n\n"
        "final class Fixture { boolean admits(final String version) { return "
        'version != null && version.equals("5.3.02"); } }\n',
    )
    extra_src_dirs = ("../shared/helper/src/main/java",) if shared_plugin_sources else ()
    write_project(root / "plugins/fixture", plugin_source, extra_src_dirs=extra_src_dirs)
    for relative, source in shared_plugin_sources:
        shared_file = root / "plugins/shared/helper/src/main/java" / relative
        shared_file.parent.mkdir(parents=True, exist_ok=True)
        shared_file.write_text(source, encoding="utf-8")
    for relative, source in runtime_sources:
        write_runtime_source(root, relative, source)
    for relative, source in bootstrap_sources:
        write_bootstrap_source(root, relative, source)
    if resource_source:
        resource_file = root / "plugins/fixture/src/main/resources/Fixture.java"
        resource_file.parent.mkdir(parents=True, exist_ok=True)
        resource_file.write_text(resource_source, encoding="utf-8")


def run_gradle(
    name: str,
    plugin_source: str,
    *,
    expected: str = "",
    resource_source: str = "",
    runtime_sources: tuple[tuple[str, str], ...] = (),
    shared_plugin_sources: tuple[tuple[str, str], ...] = (),
    bootstrap_sources: tuple[tuple[str, str], ...] = (),
    bootstrap_deps: tuple[str, ...] = (":runtime", ":sdk", ":core-contract"),
    event_processor_deps: tuple[str, ...] = (":sdk",),
) -> None:
    """Run one fixture build; ``expected`` empty means the boundary task must pass."""
    with tempfile.TemporaryDirectory(prefix=f"turboism-boundary-{name}-") as directory:
        root = Path(directory)
        write_fixture_build(
            root,
            plugin_source,
            resource_source,
            runtime_sources,
            shared_plugin_sources,
            bootstrap_sources,
            bootstrap_deps=bootstrap_deps,
            event_processor_deps=event_processor_deps,
        )
        result = subprocess.run(
            [
                str(GRADLEW),
                "-p",
                str(root),
                "--offline",
                "--no-daemon",
                "checkModuleBoundaries",
                "--console=plain",
            ],
            cwd=ROOT,
            text=True,
            capture_output=True,
            check=False,
        )
        output = result.stdout + result.stderr
        if expected:
            if result.returncode == 0:
                raise AssertionError(f"{name}: boundary task unexpectedly passed\n{output}")
            if expected not in output:
                raise AssertionError(f"{name}: expected {expected!r} in Gradle output\n{output}")
            print(f"PASS {name}")
        else:
            if result.returncode != 0:
                raise AssertionError(f"{name}: boundary task unexpectedly failed\n{output}")
            print(f"PASS {name}")


AUDIT_TASK = "checkPluginPermissionAudit"
VOCABULARY = Path("sdk/src/main/resources/dev/turboism/sdk/permission/permission-ids.txt")
WRITE_PERMISSION = "turboism.file.write"
AUDIT_PLUGIN = Path("plugins/fixture")
AUDIT_DESCRIPTOR = Path("src/main/resources/META-INF/turboism/plugin.json")
AUDIT_SHARED_SOURCE = Path("src/shared/java/Shared.java")
AUDIT_PACKAGING = """
val shared = sourceSets.create("shared")
tasks.jar { from(shared.output) }
"""
SHARED_DIGEST = """
class Shared {
    byte[] digest(java.security.MessageDigest digest) { return digest.digest(); }
}
"""
SHARED_WRITER = """
class Shared {
    void write(java.nio.file.Path path) throws java.io.IOException {
        java.nio.file.Files.writeString(path, "fixture");
    }
}
"""


def check_audit_result(root: Path, expected_error: str = "") -> None:
    """Require the audit to report the specific violation that the fixture introduces."""
    result = subprocess.run(
        [str(GRADLEW), "-p", str(root), "--offline", "--console=plain", AUDIT_TASK],
        cwd=ROOT,
        text=True,
        capture_output=True,
        check=False,
    )
    output = result.stdout + result.stderr
    if bool(result.returncode) != bool(expected_error) or expected_error not in output:
        raise AssertionError(f"Unexpected permission audit result for {expected_error!r}\n{output}")


def check_packaged_permissions() -> None:
    """Shared classes and the SDK vocabulary must invalidate a successful plugin audit."""
    with tempfile.TemporaryDirectory(prefix="turboism-permissions-") as directory:
        root = Path(directory)
        write_fixture_build(root, "class Fixture {}", "")
        plugin = root / AUDIT_PLUGIN
        with (plugin / "build.gradle.kts").open("a", encoding="utf-8") as script:
            script.write(AUDIT_PACKAGING)
        descriptor = plugin / AUDIT_DESCRIPTOR
        descriptor.parent.mkdir(parents=True)
        descriptor.write_text('{"permissions": []}', encoding="utf-8")
        vocabulary = root / VOCABULARY
        vocabulary.parent.mkdir(parents=True)
        original = (ROOT / VOCABULARY).read_text(encoding="utf-8")
        vocabulary.write_text(original, encoding="utf-8")
        shared = plugin / AUDIT_SHARED_SOURCE
        shared.parent.mkdir(parents=True)
        shared.write_text(SHARED_DIGEST, encoding="utf-8")
        check_audit_result(root)
        vocabulary.write_text(original.replace(WRITE_PERMISSION, ""), encoding="utf-8")
        check_audit_result(root, "ids the SDK vocabulary does not export")
        vocabulary.write_text(original, encoding="utf-8")
        check_audit_result(root)
        shared.write_text(SHARED_WRITER, encoding="utf-8")
        check_audit_result(root, f"requires declared permission {WRITE_PERMISSION}")
