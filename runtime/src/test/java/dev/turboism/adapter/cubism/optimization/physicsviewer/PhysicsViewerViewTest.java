package dev.turboism.adapter.cubism.optimization.physicsviewer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Pins the reviewed physics-viewer facts, the render-rate cap policy and the local-slot reader. */
final class PhysicsViewerViewTest {

    private static final String CAP_OVERRIDE = PhysicsViewerBridge.GL_FPS_CAP_OVERRIDE_PROPERTY;
    private static final String VALIDATION = PhysicsViewerBridge.VALIDATION_PROPERTY;
    private static final String CUBISM_5_1_00 = "5.1.00";
    private static final String CUBISM_5_3_04 = "5.3.04";
    private static final String FPS_APPLY_5_1_00 = "A";
    private static final String FPS_APPLY_CURRENT = "B";
    private static final int SYNTHETIC_LOCALS = 9;

    @AfterEach
    void clearOverrides() {
        System.clearProperty(CAP_OVERRIDE);
        System.clearProperty(VALIDATION);
        PhysicsViewerBridge.setConfiguredDefault(true);
    }

    @Test
    void tableCoversEveryReviewedVersionWithBothRewrittenOwners() {
        final Map<String, List<String>> table = PhysicsViewerTarget.targetClassesByVersion();
        assertEquals(ReviewedHostArtifacts.reviewedCubismVersions(), table.keySet());
        for (final var entry : table.entrySet()) {
            assertTrue(entry.getValue().contains(PhysicsViewerTarget.VIEWER_OWNER), entry.getKey());
            assertTrue(
                    entry.getValue()
                            .contains(TargetClassTable.value(
                                    PhysicsViewerTarget.TARGET_CLASSES_RESOURCE,
                                    entry.getKey(),
                                    "attributePanelOwner")),
                    entry.getKey());
        }
    }

    @Test
    void reviewedGenerationBindsTheReviewedFrameRateMethod() {
        final PhysicsViewerTarget legacy =
                PhysicsViewerTarget.forReviewedVersion(CUBISM_5_1_00).orElseThrow();
        final PhysicsViewerTarget current =
                PhysicsViewerTarget.forReviewedVersion(CUBISM_5_3_04).orElseThrow();
        assertEquals(FPS_APPLY_5_1_00, legacy.fpsApplyMethod());
        assertEquals(FPS_APPLY_CURRENT, current.fpsApplyMethod());
        assertEquals(PhysicsViewerTarget.VIEWER_OWNER, current.viewerOwner());
        assertEquals(List.of(current.viewerOwner(), current.attributePanelOwner()), current.rewrittenOwners());
        assertTrue(legacy.contractClasses().containsAll(legacy.rewrittenOwners()));
    }

    @Test
    void everyReviewedGenerationDeclaresEveryRequiredValue() {
        int admitted = 0;
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final var resolved = PhysicsViewerTarget.forReviewedVersion(version);
            if (resolved.isEmpty()) {
                continue;
            }
            admitted++;
            final PhysicsViewerTarget target = resolved.orElseThrow();
            assertEquals(version, target.version());
            assertFalse(target.fpsApplyMethod().isBlank(), version);
            assertFalse(target.parameterMapMethod().isBlank(), version);
            assertFalse(target.rowValueGetter().isBlank(), version);
            assertFalse(target.rowValueSetter().isBlank(), version);
        }
        assertTrue(admitted >= 16, "expected 5.0.05 through 5.3.05 admitted");
    }

    @Test
    void renderRateCapDefaultsToTheBoundedValue() {
        assertEquals(PhysicsViewerBridge.DEFAULT_GL_FPS_CAP, PhysicsViewerBridge.glFpsCap());
    }

    @Test
    void renderRateCapReadsTheOperatorOverride() {
        System.setProperty(CAP_OVERRIDE, "45");
        PhysicsViewerBridge.refreshEnabled();
        assertEquals(45, PhysicsViewerBridge.glFpsCap());
    }

    @Test
    void renderRateCapFallsBackOnMalformedOverride() {
        System.setProperty(CAP_OVERRIDE, "not-a-number");
        PhysicsViewerBridge.refreshEnabled();
        assertEquals(PhysicsViewerBridge.DEFAULT_GL_FPS_CAP, PhysicsViewerBridge.glFpsCap());
    }

    @Test
    void inactiveBridgePublishesAnIdentityCap() {
        try (PhysicsViewerBridge bridge = new PhysicsViewerBridge()) {
            bridge.install();
            assertEquals(PhysicsViewerBridge.glFpsCap(), publishedCap());
            System.setProperty(VALIDATION, "false");
            PhysicsViewerBridge.refreshEnabled();
            assertEquals(Integer.MAX_VALUE, publishedCap(), "an inactive bridge must not cap the host");
        }
    }

    private static int publishedCap() {
        final Object slot = System.getProperties().get(PhysicsViewerBridge.GL_FPS_CAP_PROPERTY);
        return ((java.util.function.IntSupplier) slot).getAsInt();
    }

    @Test
    void closingTheBridgeRestoresEveryPublishedSlot() {
        final Object activeBefore = System.getProperties().get(PhysicsViewerBridge.ACTIVE_PROPERTY);
        final Object capBefore = System.getProperties().get(PhysicsViewerBridge.GL_FPS_CAP_PROPERTY);
        final PhysicsViewerBridge bridge = new PhysicsViewerBridge();
        bridge.install();
        assertTrue(System.getProperties().containsKey(PhysicsViewerBridge.ACTIVE_PROPERTY));
        bridge.close();
        assertEquals(activeBefore, System.getProperties().get(PhysicsViewerBridge.ACTIVE_PROPERTY));
        assertEquals(capBefore, System.getProperties().get(PhysicsViewerBridge.GL_FPS_CAP_PROPERTY));
    }

    @Test
    void localSlotReaderReportsTheDeclaredCount() {
        final byte[] bytes = syntheticClass();
        final String owner = "com/example/Synthetic";
        assertEquals(SYNTHETIC_LOCALS, PhysicsViewerTransformer.localSlots(bytes, owner, "run", "(I)V"));
        assertEquals(-1, PhysicsViewerTransformer.localSlots(bytes, owner, "absent", "()V"));
        assertEquals(-1, PhysicsViewerTransformer.localSlots(bytes, "com/example/Other", "run", "(I)V"));
    }

    @Test
    void unreviewedArtifactResolvesNoTarget(@TempDir final Path tempDir) throws IOException {
        final Path foreign = Files.write(tempDir.resolve("foreign.jar"), new byte[] {1, 2, 3});
        assertTrue(PhysicsViewerTarget.of(HostArtifactDigest.from(foreign)).isEmpty());
    }

    private static byte[] syntheticClass() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/example/Synthetic", null, "java/lang/Object", null);
        final MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(0, 0);
        constructor.visitEnd();
        final MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "run", "(I)V", null, null);
        method.visitCode();
        method.visitVarInsn(Opcodes.ILOAD, 1);
        method.visitVarInsn(Opcodes.ISTORE, SYNTHETIC_LOCALS - 1);
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }
}
