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
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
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


def main() -> None:
    tasks = [
        check_packaged_permissions,
        lambda: run_gradle(
            "runtime-host-package-literal",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "ui/Fixture.java",
                    'package dev.turboism.ui;\nclass Fixture { String owner = "com.live2d.fixture.Host"; }\n',
                ),
            ),
            expected="Forbidden runtime host-package literal",
        ),
        lambda: run_gradle(
            "plugin-host-ui-traversal-whitespace",
            "import javax.swing.SwingUtilities;\n"
            "class Fixture { void inspect(javax.swing.JComponent c) "
            "{ java.awt.Window w = SwingUtilities . getWindowAncestor(c); } }\n",
            expected="must not discover or mutate host UI trees",
        ),
        lambda: run_gradle(
            "host-ui-traversal-comment-ok",
            "class Fixture { // SwingUtilities.getWindowAncestor( stays a comment\n"
            '    String note = "SwingUtilities.getRoot(";\n}\n',
        ),
        # ``:runtime`` top-level packages are exhaustively classified: a package no layer
        # names cannot silently sit outside the layering contract.
        lambda: run_gradle(
            "runtime-unclassified-top-package",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "rogue/Fixture.java",
                    "package dev.turboism.rogue;\n\nclass Fixture {}\n",
                ),
            ),
            expected="Unclassified :runtime top-level package dev.turboism.rogue",
        ),
        # ``dev.turboism.runtime.log`` is the leaf the MODULE_CONTRACTS entry promises: importing
        # ``core.*`` from there must fail even though ``core`` may import ``runtime.log``.
        lambda: run_gradle(
            "runtime-log-upward-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "runtime/log/Fixture.java",
                    "package dev.turboism.runtime.log;\n\n"
                    "import dev.turboism.core.plugin.PluginContext;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime layering violation in runtime/.../runtime/log/Fixture.java",
        ),
        # ``core.schema`` sits below ``core.descriptor``: the manifest reader reports its
        # findings through the schema vocabulary, so the schema package may never import back.
        lambda: run_gradle(
            "core-schema-descriptor-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "core/schema/Fixture.java",
                    "package dev.turboism.core.schema;\n\n"
                    "import dev.turboism.core.descriptor.PluginDescriptorParser;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../core/schema/Fixture.java",
        ),
        # A core source that imports a composition layer needs no exemption: the plugin
        # service wiring lives in ``kernel.context``, so ``core`` stays below every surface.
        lambda: run_gradle(
            "core-composition-layer-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "core/plugin/Fixture.java",
                    "package dev.turboism.core.plugin;\n\n"
                    "import dev.turboism.adapter.host.RuntimeHostAdapterAccess;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime layering violation in runtime/.../core/plugin/Fixture.java",
        ),
        # ``core`` stays below feature packages, and ``config``/``ui`` stay below ``adapter``
        # so the top-level ``:runtime`` package graph remains strictly acyclic.
        lambda: run_gradle(
            "ui-adapter-upward-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "ui/Fixture.java",
                    "package dev.turboism.ui;\n\n"
                    "import dev.turboism.adapter.cubism.CubismFacadeImpl;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime layering violation in runtime/.../ui/Fixture.java",
        ),
        lambda: run_gradle(
            "config-ui-upward-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "config/Fixture.java",
                    "package dev.turboism.config;\n\n"
                    "import dev.turboism.ui.settings.SettingsContributionStore;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime layering violation in runtime/.../config/Fixture.java",
        ),
        lambda: run_gradle(
            "ui-bytecode-instrumentation-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "ui/Fixture.java",
                    "package dev.turboism.ui;\n\n"
                    "import org.objectweb.asm.ClassWriter;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime bytecode boundary violation in runtime/.../ui/Fixture.java",
        ),
        lambda: run_gradle(
            "adapter-class-writer-bypass",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/Fixture.java",
                    "package dev.turboism.adapter.cubism;\n\n"
                    "import org.objectweb.asm.ClassWriter;\n\n"
                    "final class Fixture {\n"
                    "    ClassWriter writer(Object reader) {\n"
                    "        return new ClassWriter(0) {\n"
                    "            @Override protected ClassLoader getClassLoader() { return null; }\n"
                    "        };\n"
                    "    }\n"
                    "}\n",
                ),
            ),
            expected="Runtime bytecode boundary violation in runtime/src/main/java/dev/turboism/adapter/cubism/Fixture.java:7",
        ),
        lambda: run_gradle(
            "adapter-bytecode-canonical-owner-ok",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/bytecode/AdapterBytecode.java",
                    "package dev.turboism.adapter.bytecode;\n\n"
                    "import org.objectweb.asm.ClassReader;\n"
                    "import org.objectweb.asm.ClassWriter;\n\n"
                    "public final class AdapterBytecode {\n"
                    "    static final class Custom extends ClassWriter {\n"
                    "        Custom() { super(0); }\n"
                    "        @Override protected String getCommonSuperClass(String a, String b) { return a; }\n"
                    "    }\n"
                    "    public static ClassReader newClassReader(byte[] raw) { return new ClassReader(raw); }\n"
                    "    public static ClassWriter newRawWriter(ClassReader r) { return new ClassWriter(r, 0); }\n"
                    "}\n",
                ),
                (
                    "adapter/cubism/CommentOnly.java",
                    "package dev.turboism.adapter.cubism;\n\n"
                    "/** Mentions new ClassReader(raw), new ClassWriter(0), getCommonSuperClass, extends ClassWriter. */\n"
                    "final class CommentOnly {}\n",
                ),
            ),
        ),
        lambda: run_gradle(
            "adapter-plain-class-writer-rejected",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/PlainWriter.java",
                    "package dev.turboism.adapter.cubism;\n\n"
                    "import org.objectweb.asm.ClassReader;\n"
                    "import org.objectweb.asm.ClassWriter;\n\n"
                    "final class PlainWriter {\n"
                    "    ClassWriter writer(ClassReader reader) {\n"
                    "        return new ClassWriter(reader, 0);\n"
                    "    }\n"
                    "}\n",
                ),
            ),
            expected="Runtime bytecode boundary violation in runtime/src/main/java/dev/turboism/adapter/cubism/PlainWriter.java:8",
        ),
        lambda: run_gradle(
            "adapter-direct-class-reader-rejected",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/jdk/DirectReader.java",
                    "package dev.turboism.adapter.jdk;\n\n"
                    "import org.objectweb.asm.ClassReader;\n\n"
                    "final class DirectReader {\n"
                    "    ClassReader reader(byte[] raw) {\n"
                    "        return new ClassReader(raw);\n"
                    "    }\n"
                    "}\n",
                ),
            ),
            expected="Runtime bytecode boundary violation in runtime/src/main/java/dev/turboism/adapter/jdk/DirectReader.java:7",
        ),
        lambda: run_gradle(
            "adapter-bytecode-leaf-forbids-cubism-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/bytecode/Leak.java",
                    "package dev.turboism.adapter.bytecode;\n\n"
                    "import dev.turboism.adapter.cubism.optimization.HostClassWriters;\n\n"
                    "final class Leak {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../adapter/bytecode/Leak.java",
        ),
        # Six documented intra-package contracts enforced by ``runtimeSubPackageRules``:
        lambda: run_gradle(
            "kernel-report-upward-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "kernel/report/Fixture.java",
                    "package dev.turboism.kernel.report;\n\n"
                    "import dev.turboism.kernel.LocalPluginRuntime;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../kernel/report/Fixture.java",
        ),
        lambda: run_gradle(
            "adapter-to-adapter-host-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/Fixture.java",
                    "package dev.turboism.adapter.cubism;\n\n"
                    "import dev.turboism.adapter.host.RuntimeHostAdapterAccess;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../adapter/cubism/Fixture.java",
        ),
        lambda: run_gradle(
            "core-runtime-contract-upward-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "core/runtime/contract/Fixture.java",
                    "package dev.turboism.core.runtime.contract;\n\n"
                    "import dev.turboism.core.runtime.RuntimeScheduler;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../core/runtime/contract/Fixture.java",
        ),
        lambda: run_gradle(
            "core-runtime-work-upward-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "core/runtime/work/Fixture.java",
                    "package dev.turboism.core.runtime.work;\n\n"
                    "import dev.turboism.core.runtime.RuntimeScheduler;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../core/runtime/work/Fixture.java",
        ),
        lambda: run_gradle(
            "editor-host-upward-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/editor/host/Fixture.java",
                    "package dev.turboism.adapter.cubism.editor.host;\n\n"
                    "import dev.turboism.adapter.cubism.editor.EditorFacade;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../adapter/cubism/editor/host/Fixture.java",
        ),
        lambda: run_gradle(
            "editor-transaction-upward-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/editor/transaction/Fixture.java",
                    "package dev.turboism.adapter.cubism.editor.transaction;\n\n"
                    "import dev.turboism.adapter.cubism.editor.history.EditorHistoryPort;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../adapter/cubism/editor/transaction/Fixture.java",
        ),
        lambda: run_gradle(
            "mapping-selector-verification-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "mapping/selector/Fixture.java",
                    "package dev.turboism.mapping.selector;\n\n"
                    "import dev.turboism.mapping.verification.VerifiedMemberResolver;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../mapping/selector/Fixture.java",
        ),
        lambda: run_gradle(
            "ui-filter-palette-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "ui/filter/Fixture.java",
                    "package dev.turboism.ui.filter;\n\n"
                    "import dev.turboism.ui.palette.LogPalettePanel;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../ui/filter/Fixture.java",
        ),
        lambda: run_gradle(
            "ui-toolbar-palette-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "ui/toolbar/Fixture.java",
                    "package dev.turboism.ui.toolbar;\n\n"
                    "import dev.turboism.ui.palette.LogPalettePanel;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../ui/toolbar/Fixture.java",
        ),
        lambda: run_gradle(
            "adapter-ui-mesh-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/mesh/UnwaivedFixture.java",
                    "package dev.turboism.adapter.cubism.mesh;\n\n"
                    "import dev.turboism.ui.mesh.MeshToolToolbarCoordinator;\n\n"
                    "final class UnwaivedFixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../adapter/cubism/mesh/UnwaivedFixture.java",
        ),
        # Project-dependency boundary gates for :bootstrap and :event-processor.
        lambda: run_gradle(
            "bootstrap-allowed-deps-ok",
            "class Fixture {}\n",
            bootstrap_deps=(":runtime", ":sdk", ":core-contract"),
        ),
        lambda: run_gradle(
            "bootstrap-plugin-dep-rejected",
            "class Fixture {}\n",
            bootstrap_deps=(":runtime", ":sdk", ":core-contract", ":plugins:fixture"),
            expected="Bootstrap :bootstrap may not depend on project component :plugins:fixture",
        ),
        lambda: run_gradle(
            "event-processor-allowed-deps-ok",
            "class Fixture {}\n",
            event_processor_deps=(":sdk",),
        ),
        lambda: run_gradle(
            "event-processor-runtime-dep-rejected",
            "class Fixture {}\n",
            event_processor_deps=(":sdk", ":runtime"),
            expected="Event-processor :event-processor may not depend on project component :runtime",
        ),
        # Exhaustive classification, sibling isolation, and one-way root for ``adapter/cubism/optimization/``.
        lambda: run_gradle(
            "optimization-unclassified-subpackage",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/optimization/rogue/Fixture.java",
                    "package dev.turboism.adapter.cubism.optimization.rogue;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Unclassified :runtime optimization sub-package dev.turboism.adapter.cubism.optimization.rogue",
        ),
        lambda: run_gradle(
            "optimization-sibling-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/optimization/camera/Fixture.java",
                    "package dev.turboism.adapter.cubism.optimization.camera;\n\n"
                    "import dev.turboism.adapter.cubism.optimization.shader.ShaderHelper;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../adapter/cubism/optimization/camera/Fixture.java",
        ),
        lambda: run_gradle(
            "optimization-root-subpackage-import-rejected",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/optimization/Fixture.java",
                    "package dev.turboism.adapter.cubism.optimization;\n\n"
                    "import dev.turboism.adapter.cubism.optimization.shader.ShaderHelper;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../adapter/cubism/optimization/Fixture.java",
        ),
        # Inline fully-qualified references in :runtime must be caught across top-package,
        # bytecode, and sub-package rules, while comments/strings stay ignored.
        lambda: run_gradle(
            "runtime-inline-fqn-layering-violation",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/host/Fixture.java",
                    "package dev.turboism.adapter.host;\n\n"
                    "final class Fixture {\n"
                    '    void run() { dev.turboism.kernel.RecentPreviewDiagnostics.emit("x"); }\n'
                    "}\n",
                ),
            ),
            expected="Runtime layering violation in runtime/.../adapter/host/Fixture.java:4",
        ),
        lambda: run_gradle(
            "runtime-inline-fqn-bytecode-violation",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "ui/Fixture.java",
                    "package dev.turboism.ui;\n\n"
                    "final class Fixture {\n"
                    "    Object cw() { return new org.objectweb.asm.ClassWriter(0); }\n"
                    "}\n",
                ),
            ),
            expected="Runtime bytecode boundary violation in runtime/.../ui/Fixture.java:4",
        ),
        lambda: run_gradle(
            "runtime-inline-fqn-subpackage-violation",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/optimization/startup/Fixture.java",
                    "package dev.turboism.adapter.cubism.optimization.startup;\n\n"
                    "final class Fixture {\n"
                    "    Object o() { return dev.turboism.adapter.cubism.optimization.triangulation.TriangulationDefinitionLifecycle.ownedBy(null); }\n"
                    "}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../adapter/cubism/optimization/startup/Fixture.java:4",
        ),
        lambda: run_gradle(
            "runtime-inline-fqn-comment-and-string-ok",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "ui/Fixture.java",
                    "package dev.turboism.ui;\n\n"
                    "/** dev.turboism.adapter.host.HostSession */\n"
                    "final class Fixture {\n"
                    "    // org.objectweb.asm.ClassWriter\n"
                    '    String note = "dev.turboism.kernel.RecentPreviewDiagnostics";\n'
                    "}\n",
                ),
            ),
        ),
        # Shared plugin sources attached via java.srcDir must be scanned by checkModuleBoundaries.
        lambda: run_gradle(
            "shared-plugin-srcdir-violation",
            "class Fixture {}\n",
            shared_plugin_sources=(
                (
                    "dev/turboism/plugin/helper/SharedHelper.java",
                    "package dev.turboism.plugin.helper;\n\n"
                    "final class SharedHelper {\n"
                    "    Object bad() { return dev.turboism.core.mesh.MeshOps.apply(); }\n"
                    "}\n",
                ),
            ),
            expected="Forbidden fully-qualified reference 'dev.turboism.core.mesh.MeshOps.apply'",
        ),
        # Tightened adapter.cubism sub-package boundaries and :bootstrap inline FQN scanning.
        lambda: run_gradle(
            "cubism-editor-ow-to-editor-rejected",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/editor/ow/Fixture.java",
                    "package dev.turboism.adapter.cubism.editor.ow;\n\n"
                    "import dev.turboism.adapter.cubism.editor.EditorMocExportAccess;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../adapter/cubism/editor/ow/Fixture.java",
        ),
        lambda: run_gradle(
            "cubism-editor-physics-to-editor-rejected",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/editor/physics/Fixture.java",
                    "package dev.turboism.adapter.cubism.editor.physics;\n\n"
                    "import dev.turboism.adapter.cubism.editor.EditorParameterCombinedAccess;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../adapter/cubism/editor/physics/Fixture.java",
        ),
        lambda: run_gradle(
            "cubism-mesh-to-modeling-rejected",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/mesh/Fixture.java",
                    "package dev.turboism.adapter.cubism.mesh;\n\n"
                    "import dev.turboism.adapter.cubism.modeling.NativeModelingToolBridge;\n\n"
                    "final class Fixture {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../adapter/cubism/mesh/Fixture.java",
        ),
        lambda: run_gradle(
            "bootstrap-inline-fqn-contributor-violation",
            "class Fixture {}\n",
            bootstrap_sources=(
                (
                    "RootFixture.java",
                    "package dev.turboism.bootstrap;\n\n"
                    "final class RootFixture {\n"
                    "    void run() { dev.turboism.bootstrap.contributor.SecretContributor.install(); }\n"
                    "}\n",
                ),
            ),
            expected="bootstrap/src/main/java/dev/turboism/bootstrap/RootFixture.java:4: :bootstrap root must discover contributors via META-INF/turboism/hooks",
        ),
        lambda: run_gradle(
            "bootstrap-inline-fqn-comment-and-string-ok",
            "class Fixture {}\n",
            bootstrap_sources=(
                (
                    "RootFixture.java",
                    "package dev.turboism.bootstrap;\n\n"
                    "/** dev.turboism.bootstrap.contributor.SecretContributor */\n"
                    "final class RootFixture {\n"
                    "    // dev.turboism.bootstrap.contributor.SecretContributor.install();\n"
                    '    String note = "dev.turboism.bootstrap.contributor.SecretContributor";\n'
                    "}\n",
                ),
            ),
        ),
        lambda: run_gradle(
            "bootstrap-installer-to-contributor-rejected",
            "class Fixture {}\n",
            bootstrap_sources=(
                (
                    "installer/FixtureInstaller.java",
                    "package dev.turboism.bootstrap.installer;\n\n"
                    "import dev.turboism.bootstrap.contributor.SecretContributor;\n\n"
                    "final class FixtureInstaller {}\n",
                ),
            ),
            expected="bootstrap/src/main/java/dev/turboism/bootstrap/installer/FixtureInstaller.java:3: :bootstrap installer sub-package must not reference dev.turboism.bootstrap.contributor.SecretContributor",
        ),
        lambda: run_gradle(
            "bootstrap-carrier-to-installer-rejected",
            "class Fixture {}\n",
            bootstrap_sources=(
                (
                    "carrier/FixtureCarrier.java",
                    "package dev.turboism.bootstrap.carrier;\n\n"
                    "import dev.turboism.bootstrap.installer.VerifiedFooInstaller;\n\n"
                    "final class FixtureCarrier {}\n",
                ),
            ),
            expected="bootstrap/src/main/java/dev/turboism/bootstrap/carrier/FixtureCarrier.java:3: :bootstrap carrier sub-package is a pure leaf and must not reference dev.turboism.bootstrap.installer.VerifiedFooInstaller",
        ),
        lambda: run_gradle(
            "bootstrap-startup-to-installer-rejected",
            "class Fixture {}\n",
            bootstrap_sources=(
                (
                    "startup/FixtureStartup.java",
                    "package dev.turboism.bootstrap.startup;\n\n"
                    "import dev.turboism.bootstrap.installer.VerifiedFooInstaller;\n\n"
                    "final class FixtureStartup {}\n",
                ),
            ),
            expected="bootstrap/src/main/java/dev/turboism/bootstrap/startup/FixtureStartup.java:3: :bootstrap startup sub-package is a pure leaf and must not reference dev.turboism.bootstrap.installer.VerifiedFooInstaller",
        ),
        lambda: run_gradle(
            "bootstrap-root-file-count-ratchet-rejected",
            "class Fixture {}\n",
            bootstrap_sources=tuple(
                (
                    f"RootFile{i:02d}.java",
                    f"package dev.turboism.bootstrap;\n\nfinal class RootFile{i:02d} {{}}\n",
                )
                for i in range(49)
            ),
            expected="Bootstrap root package file-count ratchet exceeded: bootstrap/src/main/java/dev/turboism/bootstrap contains 49 direct .java files (limit: 48)",
        ),
        lambda: run_gradle(
            "bootstrap-root-line-count-ratchet-rejected",
            "class Fixture {}\n",
            bootstrap_sources=(
                (
                    "OversizedRootAssembler.java",
                    "package dev.turboism.bootstrap;\n\n"
                    "final class OversizedRootAssembler {\n" + ("    // line\n" * 985) + "}\n",
                ),
            ),
            expected="Bootstrap root package line-count ratchet exceeded: bootstrap/src/main/java/dev/turboism/bootstrap/OversizedRootAssembler.java has 989 lines (limit: 985)",
        ),
        # Positive cases: excluded source prefixes, allowed target prefixes, and shared root
        # optimization imports must all pass cleanly with zero waivers.
        lambda: run_gradle(
            "runtime-subpackage-allowed-ok",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "kernel/report/Fixture.java",
                    "package dev.turboism.kernel.report;\n\n"
                    "import dev.turboism.kernel.report.KernelReportDocuments;\n\n"
                    "final class Fixture {}\n",
                ),
                (
                    "adapter/host/Fixture.java",
                    "package dev.turboism.adapter.host;\n\n"
                    "import dev.turboism.adapter.host.RuntimeHostAdapterAccess;\n\n"
                    "final class Fixture {}\n",
                ),
                (
                    "core/runtime/work/Fixture.java",
                    "package dev.turboism.core.runtime.work;\n\n"
                    "import dev.turboism.core.runtime.contract.PluginTask;\n"
                    "import dev.turboism.core.runtime.work.FatalErrors;\n\n"
                    "final class Fixture {}\n",
                ),
                (
                    "adapter/cubism/editor/transaction/Fixture.java",
                    "package dev.turboism.adapter.cubism.editor.transaction;\n\n"
                    "import dev.turboism.adapter.cubism.editor.host.EditorHostThread;\n\n"
                    "final class Fixture {}\n",
                ),
                (
                    "adapter/cubism/optimization/camera/Fixture.java",
                    "package dev.turboism.adapter.cubism.optimization.camera;\n\n"
                    "import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter;\n"
                    "import dev.turboism.adapter.cubism.optimization.camera.CameraHelper;\n\n"
                    "final class Fixture {}\n",
                ),
                (
                    "adapter/cubism/mesh/MeshToolCoordinator.java",
                    "package dev.turboism.adapter.cubism.mesh;\n\n"
                    "import dev.turboism.ui.contribution.MeshToolToolbarCoordinator;\n\n"
                    "final class MeshToolCoordinator {}\n",
                ),
                (
                    "adapter/cubism/editor/RootFacadeOk.java",
                    "package dev.turboism.adapter.cubism.editor;\n\nfinal class RootFacadeOk {}\n",
                ),
                (
                    "adapter/cubism/editor/object/SubPackageLongFileOk.java",
                    "package dev.turboism.adapter.cubism.editor.object;\n\n"
                    "final class SubPackageLongFileOk {\n" + ("    // line\n" * 1005) + "}\n",
                ),
                (
                    "adapter/cubism/CubismRootFacadeOk.java",
                    "package dev.turboism.adapter.cubism;\n\nfinal class CubismRootFacadeOk {}\n",
                ),
                (
                    "adapter/cubism/permission/PermissionFixtureOk.java",
                    "package dev.turboism.adapter.cubism.permission;\n\nfinal class PermissionFixtureOk {}\n",
                ),
                (
                    "adapter/cubism/workspace/WorkspaceFixtureOk.java",
                    "package dev.turboism.adapter.cubism.workspace;\n\nfinal class WorkspaceFixtureOk {}\n",
                ),
                (
                    "script/gateway/GatewayUsesShmOk.java",
                    "package dev.turboism.script.gateway;\n\n"
                    "import dev.turboism.script.shm.SharedMemoryArena;\n\n"
                    "final class GatewayUsesShmOk {}\n",
                ),
                (
                    "script/host/HostUsesLowerLayersOk.java",
                    "package dev.turboism.script.host;\n\n"
                    "import dev.turboism.script.gateway.PythonSdkGatewaySession;\n"
                    "import dev.turboism.script.msgpack.MessagePackCodec;\n"
                    "import dev.turboism.script.shm.SharedMemoryArena;\n\n"
                    "final class HostUsesLowerLayersOk {}\n",
                ),
            ),
        ),
        lambda: run_gradle(
            "script-shm-leaf-forbids-msgpack-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "script/shm/Leak.java",
                    "package dev.turboism.script.shm;\n\n"
                    "import dev.turboism.script.msgpack.MessagePackCodec;\n\n"
                    "final class Leak {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../script/shm/Leak.java",
        ),
        lambda: run_gradle(
            "script-msgpack-leaf-forbids-shm-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "script/msgpack/Leak.java",
                    "package dev.turboism.script.msgpack;\n\n"
                    "import dev.turboism.script.shm.SharedMemoryArena;\n\n"
                    "final class Leak {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../script/msgpack/Leak.java",
        ),
        lambda: run_gradle(
            "script-gateway-forbids-host-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "script/gateway/Leak.java",
                    "package dev.turboism.script.gateway;\n\n"
                    "import dev.turboism.script.host.PythonHostManager;\n\n"
                    "final class Leak {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../script/gateway/Leak.java",
        ),
        lambda: run_gradle(
            "script-gateway-forbids-msgpack-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "script/gateway/LeakMsgpack.java",
                    "package dev.turboism.script.gateway;\n\n"
                    "import dev.turboism.script.msgpack.MessagePackCodec;\n\n"
                    "final class LeakMsgpack {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../script/gateway/LeakMsgpack.java",
        ),
        lambda: run_gradle(
            "script-host-forbids-script-root-import",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "script/host/LeakRoot.java",
                    "package dev.turboism.script.host;\n\n"
                    "import dev.turboism.script.RuntimeScriptService;\n\n"
                    "final class LeakRoot {}\n",
                ),
            ),
            expected="Runtime sub-package violation in runtime/.../script/host/LeakRoot.java",
        ),
        lambda: run_gradle(
            "script-package-line-count-ratchet-rejected",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "script/gateway/OversizedGateway.java",
                    "package dev.turboism.script.gateway;\n\n"
                    "final class OversizedGateway {\n" + ("    // line\n" * 1000) + "}\n",
                ),
            ),
            expected="Script package line-count ratchet exceeded: runtime/src/main/java/dev/turboism/script/gateway/OversizedGateway.java has 1004 lines (limit: 1000)",
        ),
        lambda: run_gradle(
            "editor-root-file-count-ratchet-rejected",
            "class Fixture {}\n",
            runtime_sources=tuple(
                (
                    f"adapter/cubism/editor/RootFile{i:02d}.java",
                    f"package dev.turboism.adapter.cubism.editor;\n\nfinal class RootFile{i:02d} {{}}\n",
                )
                for i in range(26)
            ),
            expected="Editor root package file-count ratchet exceeded: runtime/src/main/java/dev/turboism/adapter/cubism/editor contains 26 direct .java files (limit: 25)",
        ),
        lambda: run_gradle(
            "editor-root-line-count-ratchet-rejected",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/editor/OversizedRootFacade.java",
                    "package dev.turboism.adapter.cubism.editor;\n\n"
                    "final class OversizedRootFacade {\n" + ("    // line\n" * 1000) + "}\n",
                ),
            ),
            expected="Editor root package line-count ratchet exceeded: runtime/src/main/java/dev/turboism/adapter/cubism/editor/OversizedRootFacade.java has 1004 lines (limit: 1000)",
        ),
        lambda: run_gradle(
            "cubism-root-file-count-ratchet-rejected",
            "class Fixture {}\n",
            runtime_sources=tuple(
                (
                    f"adapter/cubism/CubismRootFile{i:02d}.java",
                    f"package dev.turboism.adapter.cubism;\n\nfinal class CubismRootFile{i:02d} {{}}\n",
                )
                for i in range(21)
            ),
            expected="Cubism root package file-count ratchet exceeded: runtime/src/main/java/dev/turboism/adapter/cubism contains 21 direct .java files (limit: 20)",
        ),
        lambda: run_gradle(
            "cubism-root-line-count-ratchet-rejected",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/OversizedCubismRootFacade.java",
                    "package dev.turboism.adapter.cubism;\n\n"
                    "final class OversizedCubismRootFacade {\n" + ("    // line\n" * 1000) + "}\n",
                ),
            ),
            expected="Cubism root package line-count ratchet exceeded: runtime/src/main/java/dev/turboism/adapter/cubism/OversizedCubismRootFacade.java has 1004 lines (limit: 1000)",
        ),
        lambda: run_gradle(
            "cubism-sub-package-line-count-ratchet-rejected",
            "class Fixture {}\n",
            runtime_sources=(
                (
                    "adapter/cubism/command/OversizedSubPackageMonolith.java",
                    "package dev.turboism.adapter.cubism.command;\n\n"
                    "final class OversizedSubPackageMonolith {\n"
                    + ("    // line\n" * 2950)
                    + "}\n",
                ),
            ),
            expected="Cubism sub-package line-count ratchet exceeded: runtime/src/main/java/dev/turboism/adapter/cubism/command/OversizedSubPackageMonolith.java has 2954 lines (limit: 2950)",
        ),
    ]
    with ThreadPoolExecutor(max_workers=min(len(tasks), 4)) as executor:
        for _ in executor.map(lambda fn: fn(), tasks):
            pass


if __name__ == "__main__":
    main()
