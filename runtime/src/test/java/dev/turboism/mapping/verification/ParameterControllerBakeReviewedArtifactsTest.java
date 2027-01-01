package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies Parameter Controller permanent bake (headless Boolean.FALSE path), CFrame pre-guard,
 * and non-destructive PreviewSceneCache bytecode contracts across all 21 reviewed Cubism Editor
 * JARs (5.0.00 through 5.3.05).
 */
@ReviewedCubismArtifactTest
final class ParameterControllerBakeReviewedArtifactsTest {

    private static final String BAKE_UTILS_INTERNAL = "com/live2d/cubism/doc/animation/paramCtrl/ParamCtrlBakeUtils";
    private static final List<String> BAKE_AND_PREVIEW_ALIASES = List.of(
            "cubism.editor-model.param-ctrl-bake-utils.instance",
            "cubism.editor-model.param-ctrl-bake-utils.bake-groups",
            "cubism.editor-model.param-ctrl-bake-utils.preview-bake",
            "cubism.editor-model.param-ctrl-bake-utils.clear-preview-cache",
            "cubism.editor-model.param-ctrl-bake-utils.preview-cache-frame",
            "cubism.editor-model.param-ctrl-bake-utils.preview-cache-range",
            "cubism.editor-model.param-ctrl-bake-utils.refresh-preview-cache",
            "cubism.editor-model.param-ctrl-bake-utils.refresh-preview-cache-frame",
            "cubism.editor-model.editor-window-holder.instance",
            "cubism.editor-model.editor-window-holder.active-frame");

    @TestFactory
    Stream<DynamicTest> everyReviewedVersionMatchesParameterControllerBakeAndPreviewCacheContract() {
        final String root = System.getProperty("turboism.cubismRefRoot", "");
        assumeTrue(!root.isBlank(), "Run :runtime:reviewedCubismArtifactTest with TURBOISM_CUBISM_REF_ROOT set");
        return ReviewedHostArtifacts.all().stream().map(artifact -> {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            return DynamicTest.dynamicTest(version, () -> verifyVersion(Path.of(root), version));
        });
    }

    private void verifyVersion(final Path root, final String version) throws Exception {
        final Path artifact = root.resolve(version).resolve("Live2D_Cubism.jar");
        final Path recordPath = EditorSelectorContractTestPaths.projectRoot()
                .resolve("build/generated/verification/cubism-" + version + "-editor-model.json");
        final StaticVerificationRecord record =
                new StaticVerificationRecordLoader().load(recordPath).record();
        assertEquals(version, record.cubismVersion());
        assertTrue(
                new StaticVerificationCli().verify(recordPath, artifact).allSelectorsVerified(),
                version + " editor-model verification record must verify cleanly");

        final boolean supportsParamCtrl = version.startsWith("5.2.") || version.startsWith("5.3.");
        try (var jar = new JarFile(artifact.toFile())) {
            if (!supportsParamCtrl) {
                assertNull(
                        jar.getJarEntry(BAKE_UTILS_INTERNAL + ".class"),
                        version + " must not contain ParamCtrlBakeUtils");
                for (final String alias : BAKE_AND_PREVIEW_ALIASES) {
                    assertFalse(
                            hasSelector(record, alias), version + " must not authorize " + alias + " before 5.2.00");
                }
                return;
            }

            // 5.2.00 through 5.3.05: all 10 aliases must be verified and present in the JAR.
            for (final String alias : BAKE_AND_PREVIEW_ALIASES) {
                assertTrue(hasSelector(record, alias), version + " must authorize " + alias);
            }

            final StaticSelector bakeSel = selector(record, "cubism.editor-model.param-ctrl-bake-utils.preview-bake");
            final StaticSelector clearSel =
                    selector(record, "cubism.editor-model.param-ctrl-bake-utils.clear-preview-cache");
            final StaticSelector frameSel =
                    selector(record, "cubism.editor-model.param-ctrl-bake-utils.preview-cache-frame");
            final StaticSelector rangeSel =
                    selector(record, "cubism.editor-model.param-ctrl-bake-utils.preview-cache-range");
            final StaticSelector refreshSel =
                    selector(record, "cubism.editor-model.param-ctrl-bake-utils.refresh-preview-cache");
            final StaticSelector refreshFrameSel =
                    selector(record, "cubism.editor-model.param-ctrl-bake-utils.refresh-preview-cache-frame");
            final StaticSelector holderFrameSel =
                    selector(record, "cubism.editor-model.editor-window-holder.active-frame");

            final byte[] bakeUtilsBytes = bytes(jar, BAKE_UTILS_INTERNAL);
            final Set<String> declared = declaredMethods(bakeUtilsBytes);
            assertTrue(declared.contains(bakeSel.memberName() + bakeSel.descriptor()), version + " bake method");
            assertTrue(declared.contains(clearSel.memberName() + clearSel.descriptor()), version + " clear cache");
            assertTrue(declared.contains(frameSel.memberName() + frameSel.descriptor()), version + " frame cache");
            assertTrue(declared.contains(rangeSel.memberName() + rangeSel.descriptor()), version + " range cache");
            assertTrue(declared.contains(refreshSel.memberName() + refreshSel.descriptor()), version + " refresh");
            assertTrue(
                    declared.contains(refreshFrameSel.memberName() + refreshFrameSel.descriptor()),
                    version + " headless per-frame refresh");

            final String expectedFrameCall = holderFrameSel.ownerInternalName()
                    + "."
                    + holderFrameSel.memberName()
                    + holderFrameSel.descriptor();

            // Permanent bake method checks B.H() (CFrame) and contains the headless synchronous
            // UUMainThreadProgress.invokeNow() branch (c() on com/live2d/util/aE or aG).
            final Set<String> bakeCalls = methodCalls(bakeUtilsBytes, bakeSel.memberName(), bakeSel.descriptor());
            assertTrue(
                    bakeCalls.contains(expectedFrameCall),
                    version + " bake method must guard against active CFrame via " + expectedFrameCall);
            assertTrue(
                    bakeCalls.stream()
                            .anyMatch(c -> c.matches("com/live2d/util/a[EG]\\.c\\(\\)Lcom/live2d/util/a[EG]\\$c;")),
                    version + " bake method must contain synchronous headless invokeNow() branch");

            // Legacy refresh preview cache checks B.H() (CFrame) and is no longer bound by runtime.
            final Set<String> refreshCalls =
                    methodCalls(bakeUtilsBytes, refreshSel.memberName(), refreshSel.descriptor());
            assertTrue(
                    refreshCalls.contains(expectedFrameCall),
                    version + " legacy refreshPreviewCache guards against active CFrame via " + expectedFrameCall);

            // Headless per-frame refresh (ParamCtrlBakeUtils.a(scene.a, int):PreviewFrameCache) must never
            // reference CFrame (com/live2d/util/B.H), progress/modal helpers (com/live2d/util/aE, aG),
            // modal window (com/live2d/ui/window/m), javax/swing/Timer, or permanent keyframes (CMutableSequence).
            final Set<String> refreshFrameRefs = methodBytecodeReferences(
                    bakeUtilsBytes, refreshFrameSel.memberName(), refreshFrameSel.descriptor());
            assertFalse(
                    refreshFrameRefs.contains(expectedFrameCall)
                            || refreshFrameRefs.stream().anyMatch(r -> r.contains("com/live2d/util/B.H")),
                    version + " refresh-preview-cache-frame must not reference CFrame (com/live2d/util/B.H)");
            assertFalse(
                    refreshFrameRefs.stream()
                            .anyMatch(r -> r.contains("com/live2d/util/aE") || r.contains("com/live2d/util/aG")),
                    version + " refresh-preview-cache-frame must not reference modal progress helpers (aE/aG)");
            assertFalse(
                    refreshFrameRefs.stream().anyMatch(r -> r.contains("com/live2d/ui/window/m")),
                    version + " refresh-preview-cache-frame must not reference modal window com/live2d/ui/window/m");
            assertFalse(
                    refreshFrameRefs.stream().anyMatch(r -> r.contains("javax/swing/Timer")),
                    version + " refresh-preview-cache-frame must not reference javax/swing/Timer");
            assertFalse(
                    refreshFrameRefs.stream().anyMatch(r -> r.contains("CMutableSequence")),
                    version + " refresh-preview-cache-frame must not write permanent keyframes (CMutableSequence)");

            // Preview cache query & clear methods never write permanent keyframes.
            for (final StaticSelector nonDestructive : List.of(clearSel, frameSel, rangeSel)) {
                final Set<String> calls =
                        methodCalls(bakeUtilsBytes, nonDestructive.memberName(), nonDestructive.descriptor());
                assertFalse(
                        calls.stream().anyMatch(c -> c.contains("CMutableSequence")),
                        version + " " + nonDestructive.alias() + " must not write permanent keyframes");
            }
        }
    }

    private static boolean hasSelector(final StaticVerificationRecord record, final String alias) {
        return record.selectors().stream().anyMatch(s -> s.alias().equals(alias));
    }

    private static StaticSelector selector(final StaticVerificationRecord record, final String alias) {
        return record.selectors().stream()
                .filter(s -> s.alias().equals(alias))
                .findFirst()
                .orElseThrow();
    }

    private static byte[] bytes(final JarFile jar, final String owner) throws Exception {
        final var entry = jar.getJarEntry(owner + ".class");
        assertNotNull(entry, owner);
        try (var input = jar.getInputStream(entry)) {
            return input.readAllBytes();
        }
    }

    private static Set<String> declaredMethods(final byte[] bytes) {
        final Set<String> methods = new HashSet<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                methods.add(name + descriptor);
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return methods;
    }

    private static Set<String> methodCalls(final byte[] bytes, final String target, final String targetDescriptor) {
        final Set<String> calls = new HashSet<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!name.equals(target) || !descriptor.equals(targetDescriptor)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String name,
                                            final String descriptor,
                                            final boolean isInterface) {
                                        calls.add(owner + "." + name + descriptor);
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return calls;
    }

    private static Set<String> methodBytecodeReferences(
            final byte[] bytes, final String target, final String targetDescriptor) {
        final Set<String> refs = new HashSet<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!name.equals(target) || !descriptor.equals(targetDescriptor)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String name,
                                            final String descriptor,
                                            final boolean isInterface) {
                                        refs.add(owner + "." + name + descriptor);
                                    }

                                    @Override
                                    public void visitFieldInsn(
                                            final int opcode,
                                            final String owner,
                                            final String name,
                                            final String descriptor) {
                                        refs.add(owner + "." + name + ":" + descriptor);
                                    }

                                    @Override
                                    public void visitTypeInsn(final int opcode, final String type) {
                                        refs.add(type);
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return refs;
    }
}
