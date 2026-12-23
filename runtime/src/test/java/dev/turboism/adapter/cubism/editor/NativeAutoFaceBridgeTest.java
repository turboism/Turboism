package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoFace;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest;
import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRequest;
import dev.turboism.sdk.cubism.model.AutoFacePartSlot;
import dev.turboism.sdk.cubism.model.PartId;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeAutoFaceBridgeTest {

    @Test
    void modelStatusDetectsLocalOnnxFilesWithoutNetworkOrOrtInitialization(@TempDir final Path tempDir)
            throws Exception {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, tempDir.toString());

            final AutoFaceModelStatus missingAll = NativeAutoFaceBridge.modelStatus();
            assertFalse(missingAll.ready());
            assertFalse(missingAll.xyModelPresent());
            assertFalse(missingAll.fourCornerModelPresent());
            assertEquals(
                    List.of(
                            NativeAutoFaceBridge.XY_MODEL_RELATIVE_PATH,
                            NativeAutoFaceBridge.FOUR_CORNER_MODEL_RELATIVE_PATH),
                    missingAll.missingModelFiles());

            final Path aiDir = tempDir.resolve("data/AI");
            Files.createDirectories(aiDir);
            Files.writeString(aiDir.resolve("face_deformer_xy.onnx"), "stub-xy");

            final AutoFaceModelStatus onlyXy = NativeAutoFaceBridge.modelStatus();
            assertFalse(onlyXy.ready());
            assertTrue(onlyXy.xyModelPresent());
            assertFalse(onlyXy.fourCornerModelPresent());
            assertEquals(List.of(NativeAutoFaceBridge.FOUR_CORNER_MODEL_RELATIVE_PATH), onlyXy.missingModelFiles());

            Files.writeString(aiDir.resolve("face_deformer_4corner.onnx"), "stub-4corner");
            final AutoFaceModelStatus ready = NativeAutoFaceBridge.modelStatus();
            assertTrue(ready.ready());
            assertTrue(ready.xyModelPresent());
            assertTrue(ready.fourCornerModelPresent());
            assertTrue(ready.missingModelFiles().isEmpty());
        } finally {
            if (previous == null) {
                System.clearProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
            } else {
                System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, previous);
            }
        }
    }

    @Test
    void generateMotionFailsClosedWhenLocalOnnxFilesAreMissing(@TempDir final Path tempDir) throws Exception {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, tempDir.toString());
            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    "fixture",
                    Set.of("cubism.editor-model.objects.read"),
                    Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                    List.of(EditorTestFixtures.method(
                            "cubism.editor-model.objects.read.dummy",
                            Object.class,
                            "toString",
                            "()Ljava/lang/String;")),
                    NativeAutoFaceBridgeTest.class.getClassLoader());
            final AutoFaceMotionRequest xyOnly = new AutoFaceMotionRequest(
                    Map.of(AutoFacePartSlot.FACE, new DeformerId("WarpFace")),
                    new ParameterId("ParamAngleX"),
                    new ParameterId("ParamAngleY"),
                    false);
            final IllegalStateException missingXy = assertThrows(
                    IllegalStateException.class,
                    () -> NativeAutoFaceBridge.generateMotion(
                            resolver, (id, m) -> {}, null, "model-1", new Object(), new Object(), xyOnly));
            assertTrue(missingXy.getMessage().contains("ONNX"));

            // Create only XY model and request 4-corner generation -> must still fail closed
            final Path aiDir = tempDir.resolve("data/AI");
            Files.createDirectories(aiDir);
            Files.writeString(aiDir.resolve("face_deformer_xy.onnx"), "stub-xy");
            final AutoFaceMotionRequest withCorners = new AutoFaceMotionRequest(
                    Map.of(AutoFacePartSlot.FACE, new DeformerId("WarpFace")),
                    new ParameterId("ParamAngleX"),
                    new ParameterId("ParamAngleY"),
                    true);
            final IllegalStateException missing4Corner = assertThrows(
                    IllegalStateException.class,
                    () -> NativeAutoFaceBridge.generateMotion(
                            resolver, (id, m) -> {}, null, "model-1", new Object(), new Object(), withCorners));
            assertTrue(missing4Corner.getMessage().contains("4-corner"));
        } finally {
            if (previous == null) {
                System.clearProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
            } else {
                System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, previous);
            }
        }
    }

    @Test
    void failsClosedWhenAutoFaceWriteCapabilityIsNotAuthorized(@TempDir final Path tempDir) {
        final String previous = System.getProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
        try {
            System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, tempDir.toString());
            final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                    "5.3.05",
                    "fixture",
                    Set.of("cubism.editor-model.objects.read"),
                    Map.of("cubism.editor-model.objects.read", List.of("cubism.editor-model.objects.read.dummy")),
                    List.of(EditorTestFixtures.method(
                            "cubism.editor-model.objects.read.dummy",
                            Object.class,
                            "toString",
                            "()Ljava/lang/String;")),
                    NativeAutoFaceBridgeTest.class.getClassLoader());
            final EditorDocumentReadAccess access = new EditorDocumentReadAccess(resolver, (id, m) -> {}, null, null);
            final AutoFace autoFace = access.autoFace("model-1", new Object(), new Object());

            assertFalse(autoFace.modelStatus().ready());
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> autoFace.generateDeformers(
                            new AutoFaceDeformerRequest(Map.of(AutoFacePartSlot.FACE, new PartId("PartFace")))));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> autoFace.generateMotion(new AutoFaceMotionRequest(
                            Map.of(AutoFacePartSlot.FACE, new DeformerId("WarpFace")),
                            new ParameterId("ParamAngleX"),
                            new ParameterId("ParamAngleY"),
                            false)));
        } finally {
            if (previous == null) {
                System.clearProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY);
            } else {
                System.setProperty(NativeAutoFaceBridge.DATA_DIR_PROPERTY, previous);
            }
        }
    }
}
