#!/usr/bin/env python3
"""Integration tests for Gradle module boundary checks."""

from __future__ import annotations

import sys
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from module_boundaries_tests.common import (
    ThreadPoolExecutor,
    check_packaged_permissions,
    run_gradle,
)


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
                    "import dev.turboism.adapter.cubism.weaving.HostClassWriters;\n\n"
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
                    "import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;\n\n"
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
