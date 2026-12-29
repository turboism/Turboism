package dev.turboism.adapter.cubism.editor.deformer;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.optimization.HostArtifactTestLoader;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class NativeSkinningBridgeTest {
    private static final String CHECK_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)V";
    private static final String VALIDATE_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)Z";

    @Test
    void structuralVerificationAcceptsValidShapeAndRejectsMismatches() throws Exception {
        final byte[] valid = syntheticSkinningCore(NonInteractiveSkinningCore.OWNER, true);
        final byte[] generated = NonInteractiveSkinningCore.generate(valid);
        assertTrue(generated.length > 0);
        assertThrows(NoSuchMethodException.class, () -> NonInteractiveSkinningCore.generate(new byte[0]));
        assertThrows(
                NoSuchMethodException.class,
                () -> NonInteractiveSkinningCore.generate(syntheticSkinningCore("com/example/Other", true)));
        assertThrows(
                NoSuchMethodException.class,
                () -> NonInteractiveSkinningCore.generate(
                        syntheticSkinningCore(NonInteractiveSkinningCore.OWNER, false)));
    }

    private static byte[] syntheticSkinningCore(final String owner, final boolean includeValidate) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, owner, null, "java/lang/Object", null);
        final MethodVisitor apply =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "a", NonInteractiveSkinningCore.APPLY_DESCRIPTOR, null, null);
        apply.visitCode();
        apply.visitVarInsn(Opcodes.ALOAD, 0);
        apply.visitVarInsn(Opcodes.ALOAD, 1);
        apply.visitVarInsn(Opcodes.ALOAD, 3);
        apply.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, "b", CHECK_DESCRIPTOR, false);
        apply.visitInsn(Opcodes.RETURN);
        apply.visitMaxs(0, 0);
        apply.visitEnd();
        final MethodVisitor warn = writer.visitMethod(Opcodes.ACC_PRIVATE, "b", CHECK_DESCRIPTOR, null, null);
        warn.visitCode();
        warn.visitInsn(Opcodes.RETURN);
        warn.visitMaxs(0, 0);
        warn.visitEnd();
        if (includeValidate) {
            final MethodVisitor validate = writer.visitMethod(Opcodes.ACC_PUBLIC, "c", VALIDATE_DESCRIPTOR, null, null);
            validate.visitCode();
            validate.visitInsn(Opcodes.ICONST_1);
            validate.visitInsn(Opcodes.IRETURN);
            validate.visitMaxs(0, 0);
            validate.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void unavailableHostAndInvalidChainsNeverStartAnEdit() throws Exception {
        final NativeSkinningBridge bridge = unavailableBridge();
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(bridge.inspect().available());
            assertTrue(bridge.inspect().rotationCurveExtensions().isEmpty());
            assertThrows(IllegalArgumentException.class, () -> bridge.apply("mesh", List.of("root")));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> bridge.apply(new SkinningService.ApplyRequest("mesh", List.of("root"))));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> bridge.applyMulti(new SkinningService.MultiApplyRequest(List.of("mesh"), List.of("root"))));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> bridge.applyMulti(
                            new SkinningService.MultiApplyRequest(List.of("mesh", "mesh"), List.of("root", "tip"))));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> bridge.applyMulti(
                            new SkinningService.MultiApplyRequest(List.of("mesh1", "mesh2"), List.of("root", "tip"))));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> bridge.applyFromDeformPath(new SkinningService.DeformPathSkinningRequest("mesh")));
        });
    }

    @Test
    void buildNativeOptionsFailsClosedWhenNativeClassOrFieldsAreMissing() {
        final ClassLoader emptyLoader = new ClassLoader(null) {};
        assertThrows(
                UnsupportedOperationException.class,
                () -> NativeSkinningBridge.buildNativeOptions(
                        emptyLoader,
                        new SkinningService.SkinningOptions(SkinningService.WeightAlgorithm.DISTANCE, 2.0f)));
    }

    @Test
    @ReviewedCubismArtifactTest
    void reviewedArtifactsLinkTheNonInteractiveEntryWithoutHostInitialization() throws Exception {
        final String root = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        assumeTrue(root != null);
        final Path archive = Path.of(root);
        for (String version : List.of("5.0.00", "5.2.00", "5.3.00", "5.3.03", "5.3.05")) {
            final Path directory = archive.resolve(version);
            assertTrue(Files.isDirectory(directory), version);
            try (var loader = HostArtifactTestLoader.open(
                    directory, HostArtifactTestLoader.reviewedJogl(archive).orElse(null))) {
                final Class<?> core = Class.forName(NonInteractiveSkinningCore.OWNER.replace('/', '.'), false, loader);
                final var entry = NonInteractiveSkinningCore.resolve(core);
                assertEquals(6, entry.getParameterCount(), version);
                assertTrue(entry.getDeclaringClass().isHidden(), version);
                assertSame(entry, NonInteractiveSkinningCore.resolve(core));
                assertThrows(NoSuchMethodException.class, () -> NonInteractiveSkinningCore.generate(new byte[0]));

                final Object nativeOptions = NativeSkinningBridge.buildNativeOptions(
                        loader, new SkinningService.SkinningOptions(SkinningService.WeightAlgorithm.DISTANCE, 2.5f));
                final Field algoField = nativeOptions.getClass().getDeclaredField("a");
                algoField.setAccessible(true);
                assertEquals("DISTANCE", ((Enum<?>) algoField.get(nativeOptions)).name(), version);
                final Field powerField = nativeOptions.getClass().getDeclaredField("b");
                powerField.setAccessible(true);
                assertEquals(2.5f, powerField.getFloat(nativeOptions), 0.0001f, version);

                // Verify Deform Path Skinning and CCurveForRotationDeformerExtension bytecode contracts.
                final Class<?> artMeshType =
                        Class.forName("com.live2d.cubism.doc.model.drawable.artMesh.CArtMesh", false, loader);
                final Class<?> modelType = Class.forName("com.live2d.cubism.doc.model.CModel", false, loader);
                final Class<?> groupUndoType = Class.forName("com.live2d.undo.GroupUndo", false, loader);
                final Class<?> controllerExtType = Class.forName(
                        "com.live2d.cubism.doc.model.extension.controller.CControllerExtension", false, loader);
                final Class<?> controllerCurveType = Class.forName(
                        "com.live2d.cubism.doc.model.extension.controller.CControllerCurve", false, loader);
                final Class<?> curveEntryType =
                        Class.forName("com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.b", false, loader);
                assertNotNull(
                        curveEntryType.getDeclaredConstructor(artMeshType, controllerExtType, controllerCurveType),
                        version);
                final Class<?> deformPathCoreType =
                        Class.forName("com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.c", false, loader);
                assertNotNull(deformPathCoreType.getDeclaredField("a"), version);
                assertNotNull(
                        deformPathCoreType.getDeclaredMethod(
                                "a", List.class, int.class, modelType, artMeshType, groupUndoType),
                        version);
                final Class<?> curveExtType = Class.forName(
                        "com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.CCurveForRotationDeformerExtension",
                        false,
                        loader);
                assertNotNull(curveExtType.getDeclaredMethod("getCurveElements"), version);
                final Class<?> curveElementType = Class.forName(
                        "com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.CCurveForRotationDeformerExtension$CurveElement",
                        false,
                        loader);
                assertNotNull(curveElementType.getDeclaredMethod("a"), version);
                assertEquals(
                        float.class, curveElementType.getDeclaredMethod("b").getReturnType(), version);
                assertEquals(
                        boolean.class, curveElementType.getDeclaredMethod("c").getReturnType(), version);
            }
        }
    }

    private static NativeSkinningBridge unavailableBridge() {
        final EditorAuthoringTransactionCoordinator coordinator =
                new EditorAuthoringTransactionCoordinator(new NoopTransactionHost());
        final EditorAuthoringWriter writer = write -> {
            throw new AssertionError("Writer must not be invoked on invalid/unavailable inputs");
        };
        return new NativeSkinningBridge(new ClassLoader(null) {}, writer, coordinator);
    }

    private static final class NoopTransactionHost implements EditorAuthoringTransactionCoordinator.Host {
        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return false;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return HistorySnapshot.unavailable();
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding binding, final String label) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit, final boolean abort) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding binding, final Object edit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void refresh(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final Set<dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement> requirements) {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.Optional<String> committedHistoryEntryId(
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label) {
            return java.util.Optional.empty();
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return code;
        }
    }
}
