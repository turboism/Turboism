package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsCapabilities;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsUpdateRequest;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PartSettingUpdate;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PhysicsApplyResult;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PhysicsSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureEdgeColorExtendRequest;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureEdgeColorExtendResult;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureSettingsUpdateRequest;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class NativeOwModelSettingsBridgeTest {

    @Test
    void hostProfileCoversAllTwentyOneReviewedCubismVersionsWithTextureCapabilitySplit() {
        final Set<String> reviewed = ReviewedHostArtifacts.reviewedCubismVersions();
        assertTrue(!reviewed.isEmpty());
        assertEquals(reviewed, OwModelSettingsHostProfile.reviewedVersions());

        int v1Count = 0;
        int v2Count = 0;
        int textureUnsupportedCount = 0;
        int textureSupportedCount = 0;
        int edgeColorUnsupportedCount = 0;
        int edgeColorSupportedCount = 0;
        for (final String version : reviewed) {
            final OwModelSettingsHostProfile profile = OwModelSettingsHostProfile.requireVersion(version);
            assertEquals(version, profile.version());
            assertNotNull(profile.projectBaseDirGetter());
            assertNotNull(profile.projectModelGetter());
            assertNotNull(profile.modelUpdateMethod());
            assertNotNull(profile.textureGpuGetter());
            assertNotNull(profile.gpuTextureClass());
            assertNotNull(profile.gpuTextureLoadMethod());
            assertNotNull(profile.gpuTextureReinitMethod());
            assertNotNull(profile.writableImageClass());
            assertNotNull(profile.writableImageCompanionField());
            assertNotNull(profile.writableImageCompanionClass());
            assertNotNull(profile.writableImageLoadMethod());
            assertNotNull(profile.imageResourceClass());
            if (profile.isV1()) {
                v1Count++;
                assertNotNull(profile.v1PhysicsControllerClass());
                assertNotNull(profile.v1PhysicsControllerStepMethod());
                assertNotNull(profile.v1PhysicsSolverClass());
                assertNotNull(profile.v1CopyableHelperClass());
                assertNotNull(profile.v1CopyableCopyMethod());
                assertNotNull(profile.v1PreviewWidgetClass());
                assertNotNull(profile.v1PreviewWidgetPhysicsControllerField());
                assertNotNull(profile.v1ModelCoreGetter());
                assertNotNull(profile.v1CoreModelParameterSetGetter());
                assertNotNull(profile.v1ModelPhysicsSettingCopyGetter());
                assertNotNull(profile.v1PhysicsSetGravityGetter());
                assertNotNull(profile.v1PhysicsSetWindGetter());
                assertNotNull(profile.v1ModelSetParamFloatMethod());
                assertNotNull(profile.v1ParameterIdStringGetter());
            } else {
                assertTrue(profile.isV2());
                v2Count++;
            }
            if (profile.textureSettingsSupported()) {
                textureSupportedCount++;
                assertNotNull(profile.textureSettingWidgetClass());
            } else {
                textureUnsupportedCount++;
            }
            if (profile.edgeColorExtensionSupported()) {
                edgeColorSupportedCount++;
                assertNotNull(profile.edgeColorHelperClass());
                assertNotNull(profile.edgeColorHelperInstanceField());
                assertNotNull(profile.edgeColorExtendMethod());
            } else {
                edgeColorUnsupportedCount++;
            }
        }
        assertEquals(11, v1Count);
        assertEquals(10, v2Count);
        assertEquals(3, textureUnsupportedCount);
        assertEquals(18, textureSupportedCount);
        assertEquals(3, edgeColorUnsupportedCount);
        assertEquals(18, edgeColorSupportedCount);
    }

    @Test
    void failsClosedWhenViewerClosedOrProjectMissing() {
        final OwModelSettingsHostProfile profile = latestV2Profile();
        final OwModelSettingsService closed =
                new NativeOwModelSettingsBridge(() -> null, profile, getClass().getClassLoader());
        assertThrows(IllegalStateException.class, closed::capabilities);
        assertThrows(IllegalStateException.class, closed::readPhysics);
        assertThrows(IllegalStateException.class, () -> closed.applyPhysicsToModel(0.016f));
        assertThrows(IllegalStateException.class, closed::readModelSettings);
        assertThrows(IllegalStateException.class, closed::readTextureSettings);
    }

    @Test
    void earlyV1DegradesTextureSettingsCleanlyWhileModelPartsAndPhysicsStillWork() {
        final OwModelSettingsHostProfile earlyV1 = ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .sorted()
                .map(OwModelSettingsHostProfile::requireVersion)
                .filter(p -> !p.textureSettingsSupported())
                .findFirst()
                .orElseThrow();
        assertTrue(earlyV1.isV1());
        assertFalse(earlyV1.textureSettingsSupported());

        final FakeV1PhysicsSet physicsSet = new FakeV1PhysicsSet();
        final FakeModel model = new FakeModel(physicsSet);
        final FakeV1Physics v1Physics = new FakeV1Physics(physicsSet);
        final FakeV1Project project = new FakeV1Project(model, v1Physics);
        final FakeV1PhysicsController previewController = new FakeV1PhysicsController(physicsSet);
        final FakeV1PreviewWidget previewWidget = new FakeV1PreviewWidget(previewController);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, previewWidget, null, null);

        final OwModelSettingsService service =
                new NativeOwModelSettingsBridge(() -> session, earlyV1, v1HostClassLoader(earlyV1));

        final ModelSettingsCapabilities caps = service.capabilities();
        assertTrue(caps.modelSettingsSupported());
        assertTrue(caps.partSettingsSupported());
        assertTrue(caps.physicsSettingsSupported());
        assertFalse(caps.textureSettingsSupported());
        assertFalse(caps.edgeColorExtensionSupported());
        assertFalse(caps.unavailableReason().isBlank());

        final TextureSettingsSnapshot texRead = service.readTextureSettings();
        assertFalse(texRead.textureSettingsSupported());
        assertFalse(texRead.unsupportedReason().isBlank());

        final TextureSettingsSnapshot texUpdate =
                service.updateTextureSettings(new TextureSettingsUpdateRequest(true, null, null));
        assertFalse(texUpdate.textureSettingsSupported());

        final TextureEdgeColorExtendResult edgeColorDegraded =
                service.extendTextureEdgeColor(new TextureEdgeColorExtendRequest(0));
        assertFalse(edgeColorDegraded.supported());
        assertFalse(edgeColorDegraded.unsupportedReason().isBlank());
        assertEquals(0, edgeColorDegraded.textureIndex());
        assertEquals(TextureEdgeColorExtendRequest.DEFAULT_EXTEND_PIXELS, edgeColorDegraded.extendPixels());
        assertFalse(edgeColorDegraded.reloadedGpuTexture());

        final PhysicsSettingsSnapshot physics = service.readPhysics();
        assertTrue(physics.loaded());
        assertEquals(60, physics.fps());

        final PhysicsApplyResult applied = service.applyPhysicsToModel(0.016f);
        assertTrue(applied.applied());
        assertEquals(0.016f, applied.deltaTimeSeconds());
        assertEquals(60, applied.fps());
        assertEquals(1, previewController.stepCount);
        assertEquals(0.016f, previewController.lastDeltaTime);
        assertEquals(704, previewController.lastDefaultMask);
        assertSame(physicsSet.gravity, previewController.lastGravity);
        assertSame(physicsSet.wind, previewController.lastWind);
        assertNotNull(previewController.lastCopiedParamSet);
        assertTrue(previewController.lastCopiedParamSet.copied);
        assertEquals(0.42f, model.writtenParams.get("ParamHairFront"));
        assertEquals(1.0f, model.writtenWeights.get("ParamHairFront"));
        assertTrue(model.updated);
        assertEquals(12.5, previewWidget.physics_lastTime);
        assertEquals(99.5, previewWidget.physics_lastSystemTime);

        final ModelSettingsSnapshot updatedModel = service.updateModelSettings(
                new ModelSettingsUpdateRequest(true, false, List.of(new PartSettingUpdate("PartHead", 0.5f))));
        assertTrue(updatedModel.useOldBezier());
        assertEquals(0.5f, updatedModel.parts().get(0).opacity());
    }

    @Test
    void v1FallsBackToWeaklyCachedControllerWhenPreviewControllerUnavailable() {
        final OwModelSettingsHostProfile lateV1 = latestV1Profile();
        final FakeV1PhysicsSet physicsSet = new FakeV1PhysicsSet();
        final FakeModel model = new FakeModel(physicsSet);
        final FakeV1Physics v1Physics = new FakeV1Physics(physicsSet);
        final FakeV1Project project = new FakeV1Project(model, v1Physics);
        final FakeV1PreviewWidget emptyPreviewWidget = new FakeV1PreviewWidget(null);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, emptyPreviewWidget, null, null);
        final ClassLoader loader = v1HostClassLoader(lateV1);

        final int beforeConstructed = FakeV1PhysicsController.constructedCount;
        final OwModelSettingsService firstBridge = new NativeOwModelSettingsBridge(() -> session, lateV1, loader);
        final PhysicsApplyResult first = firstBridge.applyPhysicsToModel(0.016f);
        assertTrue(first.applied());
        assertEquals(60, first.fps());
        assertEquals(beforeConstructed + 1, FakeV1PhysicsController.constructedCount);
        final FakeV1PhysicsController created = FakeV1PhysicsController.lastConstructed;
        assertNotNull(created);
        assertSame(model.modelSource, physicsSet.get_modelSource());
        assertEquals(1, created.stepCount);
        assertEquals(0.016f, created.lastDeltaTime);
        assertEquals(0.42f, model.writtenParams.get("ParamHairFront"));

        // A second bridge instance (matching LiveDelegatingModelSettingsService) reuses the cached controller.
        final OwModelSettingsService secondBridge = new NativeOwModelSettingsBridge(() -> session, lateV1, loader);
        final PhysicsApplyResult second = secondBridge.applyPhysicsToModel(0.032f);
        assertTrue(second.applied());
        assertEquals(beforeConstructed + 1, FakeV1PhysicsController.constructedCount);
        assertEquals(2, created.stepCount);
        assertEquals(0.032f, created.lastDeltaTime);
    }

    @Test
    void v1FallbackCacheIsolatesDistinctPhysicsInstancesByIdentity() {
        final OwModelSettingsHostProfile lateV1 = latestV1Profile();
        final ClassLoader loader = v1HostClassLoader(lateV1);

        final FakeV1PhysicsSet physicsSetA = new FakeV1PhysicsSet();
        final FakeModel modelA = new FakeModel(physicsSetA);
        final FakeV1Physics physicsA = new FakeV1Physics(physicsSetA, "shared-collision-key");
        final FakeV1Project projectA = new FakeV1Project(modelA, physicsA);
        final NativeOwWindowController.LiveOwSession sessionA = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), projectA, new FakeV1PreviewWidget(null), null, null);

        final FakeV1PhysicsSet physicsSetB = new FakeV1PhysicsSet();
        final FakeModel modelB = new FakeModel(physicsSetB);
        final FakeV1Physics physicsB = new FakeV1Physics(physicsSetB, "shared-collision-key");
        final FakeV1Project projectB = new FakeV1Project(modelB, physicsB);
        final NativeOwWindowController.LiveOwSession sessionB = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), projectB, new FakeV1PreviewWidget(null), null, null);

        // Distinct instances that compare equal via equals/hashCode must still get isolated controllers.
        assertEquals(physicsA, physicsB);
        assertEquals(physicsA.hashCode(), physicsB.hashCode());
        assertNotSame(physicsA, physicsB);

        final int beforeConstructed = FakeV1PhysicsController.constructedCount;
        final OwModelSettingsService bridgeA = new NativeOwModelSettingsBridge(() -> sessionA, lateV1, loader);
        final OwModelSettingsService bridgeB = new NativeOwModelSettingsBridge(() -> sessionB, lateV1, loader);

        assertTrue(bridgeA.applyPhysicsToModel(0.016f).applied());
        final FakeV1PhysicsController controllerA = FakeV1PhysicsController.lastConstructed;
        assertNotNull(controllerA);
        assertEquals(beforeConstructed + 1, FakeV1PhysicsController.constructedCount);

        assertTrue(bridgeB.applyPhysicsToModel(0.024f).applied());
        final FakeV1PhysicsController controllerB = FakeV1PhysicsController.lastConstructed;
        assertNotNull(controllerB);
        assertEquals(beforeConstructed + 2, FakeV1PhysicsController.constructedCount);
        assertNotSame(controllerA, controllerB);

        assertEquals(1, controllerA.stepCount);
        assertEquals(0.016f, controllerA.lastDeltaTime);
        assertEquals(1, controllerB.stepCount);
        assertEquals(0.024f, controllerB.lastDeltaTime);

        // Subsequent step on A reuses controllerA without affecting controllerB.
        assertTrue(bridgeA.applyPhysicsToModel(0.032f).applied());
        assertEquals(beforeConstructed + 2, FakeV1PhysicsController.constructedCount);
        assertEquals(2, controllerA.stepCount);
        assertEquals(0.032f, controllerA.lastDeltaTime);
        assertEquals(1, controllerB.stepCount);
    }

    @Test
    void v1PreviewControllerAccumulatesConsecutiveStepsWithoutTouchingClocks() {
        final OwModelSettingsHostProfile lateV1 = latestV1Profile();
        final FakeV1PhysicsSet physicsSet = new FakeV1PhysicsSet();
        final FakeModel model = new FakeModel(physicsSet);
        final FakeV1Physics v1Physics = new FakeV1Physics(physicsSet);
        final FakeV1Project project = new FakeV1Project(model, v1Physics);
        final FakeV1PhysicsController previewController = new FakeV1PhysicsController(physicsSet);
        final FakeV1PreviewWidget previewWidget = new FakeV1PreviewWidget(previewController);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, previewWidget, null, null);
        final OwModelSettingsService service =
                new NativeOwModelSettingsBridge(() -> session, lateV1, v1HostClassLoader(lateV1));

        final int beforeConstructed = FakeV1PhysicsController.constructedCount;

        final PhysicsApplyResult step1 = service.applyPhysicsToModel(0.016f);
        assertTrue(step1.applied());
        assertEquals(1, previewController.stepCount);
        assertEquals(0.016f, previewController.lastDeltaTime);
        assertEquals(0.42f, model.writtenParams.get("ParamHairFront"), 1e-6f);
        assertEquals(1.0f, model.writtenWeights.get("ParamHairFront"));

        final PhysicsApplyResult step2 = service.applyPhysicsToModel(0.020f);
        assertTrue(step2.applied());
        assertEquals(2, previewController.stepCount);
        assertEquals(0.020f, previewController.lastDeltaTime);
        assertEquals(0.84f, model.writtenParams.get("ParamHairFront"), 1e-6f);
        assertEquals(1.0f, model.writtenWeights.get("ParamHairFront"));

        final PhysicsApplyResult step3 = service.applyPhysicsToModel(0.032f);
        assertTrue(step3.applied());
        assertEquals(3, previewController.stepCount);
        assertEquals(0.032f, previewController.lastDeltaTime);
        assertEquals(1.26f, model.writtenParams.get("ParamHairFront"), 1e-6f);
        assertEquals(1.0f, model.writtenWeights.get("ParamHairFront"));

        assertEquals(beforeConstructed, FakeV1PhysicsController.constructedCount);
        assertEquals(12.5, previewWidget.physics_lastTime);
        assertEquals(99.5, previewWidget.physics_lastSystemTime);
    }

    @Test
    void v1ReturnsAppliedFalseWhenNoPhysicsAssetLoaded() {
        final OwModelSettingsHostProfile v1 = latestV1Profile();
        final FakeModel model = new FakeModel(null);
        final FakeV1Project noPhysicsProject = new FakeV1Project(model, null);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), noPhysicsProject, null, null, null);
        final OwModelSettingsService service =
                new NativeOwModelSettingsBridge(() -> session, v1, v1HostClassLoader(v1));

        final PhysicsApplyResult result = service.applyPhysicsToModel(0.016f);
        assertFalse(result.applied());
        assertEquals(0.016f, result.deltaTimeSeconds());
        assertNull(result.fps());
        assertFalse(model.updated);
        assertTrue(model.writtenParams.isEmpty());

        final FakeV1Project emptySetProject = new FakeV1Project(model, new FakeV1Physics(null));
        final NativeOwWindowController.LiveOwSession emptySetSession = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), emptySetProject, null, null, null);
        final OwModelSettingsService emptySetService =
                new NativeOwModelSettingsBridge(() -> emptySetSession, v1, v1HostClassLoader(v1));
        final PhysicsApplyResult emptySetResult = emptySetService.applyPhysicsToModel(0.016f);
        assertFalse(emptySetResult.applied());
        assertNull(emptySetResult.fps());
        assertFalse(model.updated);
    }

    @Test
    void v1FailsClosedWhenRequiredHostPhysicsClassesUnavailable() {
        final OwModelSettingsHostProfile v1 = latestV1Profile();
        final FakeV1PhysicsSet physicsSet = new FakeV1PhysicsSet();
        final FakeModel model = new FakeModel(physicsSet);
        final FakeV1Project project = new FakeV1Project(model, new FakeV1Physics(physicsSet));
        final NativeOwWindowController.LiveOwSession session =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), project, null, null, null);
        final OwModelSettingsService service =
                new NativeOwModelSettingsBridge(() -> session, v1, getClass().getClassLoader());

        assertThrows(IllegalStateException.class, () -> service.applyPhysicsToModel(0.016f));
        assertFalse(model.updated);
    }

    @Test
    void v2ReadsAndUpdatesPhysicsModelAndTextureSettings(@TempDir final Path tempDir) throws Exception {
        final OwModelSettingsHostProfile profile = latestV2Profile();
        assertTrue(profile.textureSettingsSupported());
        assertTrue(profile.edgeColorExtensionSupported());

        final Path texturesDir = Files.createDirectories(tempDir.resolve("textures"));
        final Path replacementPng = writeTestPng(texturesDir.resolve("tex_new.png"), 0x80FF0000);
        final List<String> events = new ArrayList<>();
        resetTextureHostFakes(events);
        final FakeModel model = new FakeModel(null, events);
        final FakeV2PhysicsEntry physicsEntry = new FakeV2PhysicsEntry();
        final FakeV2AppProject appProject = new FakeV2AppProject(physicsEntry);
        final FakeV2Project project = new FakeV2Project(model, appProject, tempDir.toString(), events);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);

        final NativeOwModelSettingsBridge bridge =
                new NativeOwModelSettingsBridge(() -> session, profile, textureHostClassLoader(profile));

        final ModelSettingsCapabilities caps = bridge.capabilities();
        assertTrue(caps.textureSettingsSupported());
        assertTrue(caps.edgeColorExtensionSupported());
        assertEquals("", caps.unavailableReason());

        final PhysicsSettingsSnapshot physics = bridge.readPhysics();
        assertTrue(physics.loaded());
        assertEquals(60, physics.fps());
        assertEquals(1, physics.settingCount());

        final PhysicsApplyResult applied = bridge.applyPhysicsToModel(0.016f);
        assertTrue(applied.applied());
        assertEquals(0.016f, physicsEntry.lastDeltaTime);

        final ModelSettingsSnapshot modelSettings = bridge.updateModelSettings(
                new ModelSettingsUpdateRequest(true, true, List.of(new PartSettingUpdate("PartHead", 0.75f))));
        assertTrue(modelSettings.useOldBezier());
        assertTrue(model.partsReset);
        assertEquals(0.75f, modelSettings.parts().get(0).opacity());

        final TextureSettingsSnapshot texRead = bridge.readTextureSettings();
        assertTrue(texRead.textureSettingsSupported());
        assertEquals(1, texRead.textures().size());

        events.clear();
        final TextureSettingsSnapshot texUpdated =
                NativeOwModelSettingsBridge.updateTextureSettingsResolved(bridge, true, 0, replacementPng);
        assertTrue(texUpdated.textureSettingsSupported());
        assertEquals("textures/tex_new.png", texUpdated.textures().get(0).filePath());
        assertEquals(
                List.of(
                        "texture.setFilePath:textures/tex_new.png",
                        "writableImage.load:" + replacementPng.toAbsolutePath().normalize(),
                        "imageResource.init:mask=6",
                        "gpuTexture.loadTexture",
                        "gpuTexture.reinitTexture",
                        "model.updateModel",
                        "project.setDirty:true"),
                events);
    }

    @Test
    void textureReplacementRelativizesParentPathAndRejectsCrossRootPaths(@TempDir final Path tempDir) throws Exception {
        final OwModelSettingsHostProfile profile = latestV2Profile();
        final Path projectDir = Files.createDirectories(tempDir.resolve("project"));
        final Path sharedPng = writeTestPng(tempDir.resolve("shared").resolve("alt.png"), 0xFF00FF00);
        final List<String> events = new ArrayList<>();
        resetTextureHostFakes(events);
        final FakeModel model = new FakeModel(null, events);
        final FakeV2Project project =
                new FakeV2Project(model, new FakeV2AppProject(new FakeV2PhysicsEntry()), projectDir.toString(), events);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);
        final NativeOwModelSettingsBridge bridge =
                new NativeOwModelSettingsBridge(() -> session, profile, textureHostClassLoader(profile));

        final TextureSettingsSnapshot updated =
                NativeOwModelSettingsBridge.updateTextureSettingsResolved(bridge, null, 0, sharedPng);
        assertEquals("../shared/alt.png", updated.textures().get(0).filePath());
        assertTrue(events.contains("gpuTexture.loadTexture"));
        assertTrue(events.contains("gpuTexture.reinitTexture"));

        final Path zipFile = tempDir.resolve("other-root.zip");
        try (FileSystem zipFs =
                FileSystems.newFileSystem(URI.create("jar:" + zipFile.toUri()), Map.of("create", "true"))) {
            final Path zipEntry = zipFs.getPath("/tex.png");
            final IllegalArgumentException error = assertThrows(
                    IllegalArgumentException.class,
                    () -> NativeOwModelSettingsBridge.relativizeToBaseDir(projectDir, zipEntry));
            assertTrue(error.getMessage().contains("different root"));
        }
    }

    @Test
    void extendTextureEdgeColorWritesAtomicallyReloadsGpuTextureAndRejectsPathEscape(@TempDir final Path tempDir)
            throws Exception {
        final OwModelSettingsHostProfile profile = latestV2Profile();
        final Path texturesDir = Files.createDirectories(tempDir.resolve("textures"));
        final Path texPng = writeTestPng(texturesDir.resolve("tex_00.png"), 0x00112233);
        final List<String> events = new ArrayList<>();
        resetTextureHostFakes(events);

        final FakeModel model = new FakeModel(null, events);
        model.getTextures().set(0, new FakeTexture("textures/tex_00.png", events));
        final FakeV2Project project =
                new FakeV2Project(model, new FakeV2AppProject(new FakeV2PhysicsEntry()), tempDir.toString(), events);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);
        final NativeOwModelSettingsBridge bridge =
                new NativeOwModelSettingsBridge(() -> session, profile, textureHostClassLoader(profile));

        final TextureEdgeColorExtendResult defaultResult =
                bridge.extendTextureEdgeColor(new TextureEdgeColorExtendRequest(0));
        assertTrue(defaultResult.supported());
        assertEquals("", defaultResult.unsupportedReason());
        assertEquals(0, defaultResult.textureIndex());
        assertEquals("textures/tex_00.png", defaultResult.filePath());
        assertEquals(8, defaultResult.extendPixels());
        assertTrue(defaultResult.reloadedGpuTexture());
        assertEquals(8, FakeEdgeColorHelper.lastExtendPixels);
        assertEquals(4, FakeEdgeColorHelper.lastDefaultMask);
        assertEquals(
                List.of(
                        "edgeColor.extend:8",
                        "writableImage.load:" + texPng.toRealPath(),
                        "imageResource.init:mask=6",
                        "gpuTexture.loadTexture",
                        "gpuTexture.reinitTexture",
                        "model.updateModel",
                        "project.setDirty:true"),
                events);
        final BufferedImage written = ImageIO.read(texPng.toFile());
        assertEquals(0xFF445566, written.getRGB(0, 0));

        events.clear();
        final TextureEdgeColorExtendResult customResult =
                bridge.extendTextureEdgeColor(new TextureEdgeColorExtendRequest(0, 12));
        assertTrue(customResult.supported());
        assertEquals(12, customResult.extendPixels());
        assertEquals(12, FakeEdgeColorHelper.lastExtendPixels);

        // Path traversal outside baseDir must be rejected before any write.
        model.getTextures().set(0, new FakeTexture("../../outside.png", events));
        assertThrows(
                IllegalArgumentException.class,
                () -> bridge.extendTextureEdgeColor(new TextureEdgeColorExtendRequest(0)));
    }

    @Test
    void extendTextureEdgeColorReloadsGpuTextureInMemoryWithoutDiskReread(@TempDir final Path tempDir)
            throws Exception {
        final OwModelSettingsHostProfile profile = latestV2Profile();
        final Path texturesDir = Files.createDirectories(tempDir.resolve("textures"));
        final Path texPng = writeTestPng(texturesDir.resolve("tex_00.png"), 0x00112233);
        final List<String> events = new ArrayList<>();
        resetTextureHostFakes(events);

        final FakeModel model = new FakeModel(null, events);
        model.getTextures().set(0, new FakeTexture("textures/tex_00.png", events));
        final FakeV2Project project =
                new FakeV2Project(model, new FakeV2AppProject(new FakeV2PhysicsEntry()), tempDir.toString(), events);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);
        final NativeOwModelSettingsBridge bridge =
                new NativeOwModelSettingsBridge(() -> session, profile, textureHostClassLoader(profile, true));

        final TextureEdgeColorExtendResult result =
                bridge.extendTextureEdgeColor(new TextureEdgeColorExtendRequest(0, 6));
        assertTrue(result.supported());
        assertTrue(result.reloadedGpuTexture());
        assertEquals(6, result.extendPixels());
        assertEquals(
                List.of(
                        "edgeColor.extend:6",
                        "writableImage.fromBufferedImage:type=" + BufferedImage.TYPE_INT_ARGB + ",rgb00=0xFF445566",
                        "imageResource.init:mask=6",
                        "gpuTexture.loadTexture",
                        "gpuTexture.reinitTexture",
                        "model.updateModel",
                        "project.setDirty:true"),
                events);
        final BufferedImage written = ImageIO.read(texPng.toFile());
        assertEquals(0xFF445566, written.getRGB(0, 0));
    }

    @Test
    void writePngAtomicallyUsesFastEncoderAndFallsBackForUnsupportedTypes(@TempDir final Path tempDir)
            throws Exception {
        final Path argbPath = tempDir.resolve("argb.png");
        final BufferedImage argb = new BufferedImage(6, 5, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 5; y++) {
            for (int x = 0; x < 6; x++) {
                argb.setRGB(x, y, ((0x30 * (y + 1)) << 24) | (x * 40 << 16) | (y * 50 << 8) | 0x77);
            }
        }
        NativeOwModelSettingsBridge.writePngAtomically(argbPath, argb);
        final byte[] writtenBytes = Files.readAllBytes(argbPath);
        final byte[] fastExpected = dev.turboism.core.io.png.FastPngEncoder.encodeLosslessIfSupported(argb);
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                fastExpected, writtenBytes, "writePngAtomically should use FastPngEncoder for TYPE_INT_ARGB");

        final Path grayPath = tempDir.resolve("gray.png");
        final BufferedImage gray = new BufferedImage(5, 4, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 5; x++) {
                final int v = (x * 35 + y * 25) & 0xFF;
                gray.setRGB(x, y, (0xFF << 24) | (v << 16) | (v << 8) | v);
            }
        }
        NativeOwModelSettingsBridge.writePngAtomically(grayPath, gray);
        final BufferedImage decodedGray = ImageIO.read(grayPath.toFile());
        assertNotNull(decodedGray);
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 5; x++) {
                assertEquals(gray.getRGB(x, y), decodedGray.getRGB(x, y));
            }
        }
        // Verify no leftover temp files remain.
        try (var entries = Files.list(tempDir)) {
            assertEquals(2L, entries.count());
        }
    }

    @Test
    void extendTextureEdgeColorOffloadsIoAndComputeOffEdtWhileKeepingHostAndGpuOnEdt(@TempDir final Path tempDir)
            throws Exception {
        assertFalse(SwingUtilities.isEventDispatchThread());
        final OwModelSettingsHostProfile profile = latestV2Profile();
        final Path texturesDir = Files.createDirectories(tempDir.resolve("textures"));
        final Path texPng = writeTestPng(texturesDir.resolve("tex_00.png"), 0x00112233);
        final List<String> events = new ArrayList<>();
        final List<String> threadLog = new ArrayList<>();
        resetTextureHostFakes(events, threadLog);

        final FakeModel model = new FakeModel(null, events, threadLog);
        model.getTextures().set(0, new FakeTexture("textures/tex_00.png", events, threadLog));
        final FakeV2Project project = new FakeV2Project(
                model, new FakeV2AppProject(new FakeV2PhysicsEntry()), tempDir.toString(), events, threadLog);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);
        final NativeOwModelSettingsBridge bridge = new NativeOwModelSettingsBridge(
                () -> {
                    threadLog.add("session.supply:edt=" + SwingUtilities.isEventDispatchThread());
                    return session;
                },
                profile,
                textureHostClassLoader(profile, true));

        final TextureEdgeColorExtendResult result =
                bridge.extendTextureEdgeColor(new TextureEdgeColorExtendRequest(0, 6));
        assertTrue(result.supported());
        assertTrue(result.reloadedGpuTexture());
        assertEquals(6, result.extendPixels());

        assertTrue(threadLog.contains("session.supply:edt=true"));
        assertTrue(threadLog.contains("edgeColor.extend:edt=false"));
        assertTrue(threadLog.contains("writableImage.fromBufferedImage:edt=false"));
        assertTrue(threadLog.contains("imageResource.init:edt=true"));
        assertTrue(threadLog.contains("gpuTexture.loadTexture:edt=true"));
        assertTrue(threadLog.contains("gpuTexture.reinitTexture:edt=true"));
        assertTrue(threadLog.contains("model.updateModel:edt=true"));
        assertTrue(threadLog.contains("project.setDirty:edt=true"));
        assertFalse(threadLog.contains("edgeColor.extend:edt=true"));
        assertFalse(threadLog.contains("writableImage.fromBufferedImage:edt=true"));
        assertFalse(threadLog.contains("gpuTexture.loadTexture:edt=false"));
        assertFalse(threadLog.contains("model.updateModel:edt=false"));
        final BufferedImage written = ImageIO.read(texPng.toFile());
        assertEquals(0xFF445566, written.getRGB(0, 0));
    }

    @Test
    void updateTextureSettingsWithReplacementPathOffloadsDecodeOffEdtWhileKeepingCommitOnEdt(
            @TempDir final Path tempDir) throws Exception {
        assertFalse(SwingUtilities.isEventDispatchThread());
        final OwModelSettingsHostProfile profile = latestV2Profile();
        final Path texturesDir = Files.createDirectories(tempDir.resolve("textures"));
        final Path replacementPng = writeTestPng(texturesDir.resolve("tex_new.png"), 0x80FF0000);
        final List<String> events = new ArrayList<>();
        final List<String> threadLog = new ArrayList<>();
        resetTextureHostFakes(events, threadLog);

        final FakeModel model = new FakeModel(null, events, threadLog);
        final FakeV2Project project = new FakeV2Project(
                model, new FakeV2AppProject(new FakeV2PhysicsEntry()), tempDir.toString(), events, threadLog);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);
        final NativeOwModelSettingsBridge bridge = new NativeOwModelSettingsBridge(
                () -> {
                    threadLog.add("session.supply:edt=" + SwingUtilities.isEventDispatchThread());
                    return session;
                },
                profile,
                textureHostClassLoader(profile, true));

        final TextureSettingsSnapshot updated =
                NativeOwModelSettingsBridge.updateTextureSettingsResolved(bridge, true, 0, replacementPng);
        assertTrue(updated.textureSettingsSupported());
        assertEquals("textures/tex_new.png", updated.textures().get(0).filePath());

        assertTrue(threadLog.contains("session.supply:edt=true"));
        assertTrue(threadLog.contains("writableImage.fromBufferedImage:edt=false"));
        assertTrue(threadLog.contains("texture.setFilePath:edt=true"));
        assertTrue(threadLog.contains("imageResource.init:edt=true"));
        assertTrue(threadLog.contains("gpuTexture.loadTexture:edt=true"));
        assertTrue(threadLog.contains("gpuTexture.reinitTexture:edt=true"));
        assertTrue(threadLog.contains("model.updateModel:edt=true"));
        assertTrue(threadLog.contains("project.setDirty:edt=true"));
        assertFalse(events.stream().anyMatch(e -> e.startsWith("writableImage.load:")));
        assertFalse(threadLog.contains("writableImage.fromBufferedImage:edt=true"));
        assertFalse(threadLog.contains("gpuTexture.loadTexture:edt=false"));
    }

    @Test
    void extendAndUpdateTextureSucceedWhenInvokedDirectlyOnEdtWithoutDeadlock(@TempDir final Path tempDir)
            throws Exception {
        final OwModelSettingsHostProfile profile = latestV2Profile();
        final Path texturesDir = Files.createDirectories(tempDir.resolve("textures"));
        final Path texPng = writeTestPng(texturesDir.resolve("tex_00.png"), 0x00112233);
        final Path replacementPng = writeTestPng(texturesDir.resolve("tex_new.png"), 0xFF223344);
        final List<String> events = new ArrayList<>();
        resetTextureHostFakes(events);

        final FakeModel model = new FakeModel(null, events);
        model.getTextures().set(0, new FakeTexture("textures/tex_00.png", events));
        final FakeV2Project project =
                new FakeV2Project(model, new FakeV2AppProject(new FakeV2PhysicsEntry()), tempDir.toString(), events);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);
        final NativeOwModelSettingsBridge bridge =
                new NativeOwModelSettingsBridge(() -> session, profile, textureHostClassLoader(profile, true));

        final AtomicReference<TextureEdgeColorExtendResult> edgeResult = new AtomicReference<>();
        final AtomicReference<TextureSettingsSnapshot> updateResult = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(SwingUtilities.isEventDispatchThread());
            edgeResult.set(bridge.extendTextureEdgeColor(new TextureEdgeColorExtendRequest(0, 4)));
            updateResult.set(
                    NativeOwModelSettingsBridge.updateTextureSettingsResolved(bridge, true, 0, replacementPng));
        });

        assertNotNull(edgeResult.get());
        assertTrue(edgeResult.get().reloadedGpuTexture());
        assertNotNull(updateResult.get());
        assertEquals(
                "textures/tex_new.png", updateResult.get().textures().get(0).filePath());
        assertEquals(0xFF445566, ImageIO.read(texPng.toFile()).getRGB(0, 0));
    }

    @Test
    void extendTextureEdgeColorRejectsStaleCommitWhenModelOrSlotChangesDuringPhase2(@TempDir final Path tempDir)
            throws Exception {
        final OwModelSettingsHostProfile profile = latestV2Profile();
        final Path texturesDir = Files.createDirectories(tempDir.resolve("textures"));
        writeTestPng(texturesDir.resolve("tex_00.png"), 0x00112233);
        final List<String> events = new ArrayList<>();
        resetTextureHostFakes(events);

        final FakeModel initialModel = new FakeModel(null, events);
        initialModel.getTextures().set(0, new FakeTexture("textures/tex_00.png", events));
        final FakeV2Project initialProject = new FakeV2Project(
                initialModel, new FakeV2AppProject(new FakeV2PhysicsEntry()), tempDir.toString(), events);
        final FakeModel switchedModel = new FakeModel(null, events);
        final FakeV2Project switchedProject = new FakeV2Project(
                switchedModel, new FakeV2AppProject(new FakeV2PhysicsEntry()), tempDir.toString(), events);
        final AtomicReference<NativeOwWindowController.LiveOwSession> activeSession =
                new AtomicReference<>(new NativeOwWindowController.LiveOwSession(
                        new Object(), new Object(), initialProject, new Object(), null, null));

        final NativeOwModelSettingsBridge bridge =
                new NativeOwModelSettingsBridge(activeSession::get, profile, textureHostClassLoader(profile, true));

        // Case 1: Model/project switches while Phase 2 is running.
        FakeEdgeColorHelper.onExtendHook = () -> activeSession.set(new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), switchedProject, new Object(), null, null));
        final IllegalStateException modelSwitchError = assertThrows(
                IllegalStateException.class,
                () -> bridge.extendTextureEdgeColor(new TextureEdgeColorExtendRequest(0, 4)));
        assertTrue(modelSwitchError.getMessage().contains("changed"));
        assertFalse(events.contains("gpuTexture.loadTexture"));
        assertFalse(events.contains("model.updateModel"));
        assertFalse(events.contains("project.setDirty:true"));

        // Case 2: Same model, but texture slot filePath changes while Phase 2 is running.
        events.clear();
        resetTextureHostFakes(events);
        final FakeTexture slot0 = new FakeTexture("textures/tex_00.png", events);
        initialModel.getTextures().set(0, slot0);
        activeSession.set(new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), initialProject, new Object(), null, null));
        FakeEdgeColorHelper.onExtendHook = () -> slot0.setFilePath("textures/other.png");
        final IllegalStateException slotChangeError = assertThrows(
                IllegalStateException.class,
                () -> bridge.extendTextureEdgeColor(new TextureEdgeColorExtendRequest(0, 4)));
        assertTrue(slotChangeError.getMessage().contains("changed"));
        assertFalse(events.contains("gpuTexture.loadTexture"));
        assertFalse(events.contains("model.updateModel"));
        assertFalse(events.contains("project.setDirty:true"));
    }

    @Test
    void updateTextureSettingsRejectsStaleCommitWhenModelOrSlotChangesDuringPhase2(@TempDir final Path tempDir)
            throws Exception {
        final OwModelSettingsHostProfile profile = latestV2Profile();
        final Path texturesDir = Files.createDirectories(tempDir.resolve("textures"));
        final Path replacementPng = writeTestPng(texturesDir.resolve("tex_new.png"), 0x80FF0000);
        final List<String> events = new ArrayList<>();
        resetTextureHostFakes(events);

        final FakeModel initialModel = new FakeModel(null, events);
        final FakeV2Project initialProject = new FakeV2Project(
                initialModel, new FakeV2AppProject(new FakeV2PhysicsEntry()), tempDir.toString(), events);
        final FakeModel switchedModel = new FakeModel(null, events);
        final FakeV2Project switchedProject = new FakeV2Project(
                switchedModel, new FakeV2AppProject(new FakeV2PhysicsEntry()), tempDir.toString(), events);
        final AtomicReference<NativeOwWindowController.LiveOwSession> activeSession =
                new AtomicReference<>(new NativeOwWindowController.LiveOwSession(
                        new Object(), new Object(), initialProject, new Object(), null, null));

        final NativeOwModelSettingsBridge bridge =
                new NativeOwModelSettingsBridge(activeSession::get, profile, textureHostClassLoader(profile, true));

        // Model switches during Phase 2 in-memory image construction.
        TextureHostEventSink.onWritableImageFromBufferedImageHook =
                () -> activeSession.set(new NativeOwWindowController.LiveOwSession(
                        new Object(), new Object(), switchedProject, new Object(), null, null));
        final IllegalStateException modelSwitchError = assertThrows(
                IllegalStateException.class,
                () -> NativeOwModelSettingsBridge.updateTextureSettingsResolved(bridge, true, 0, replacementPng));
        assertTrue(modelSwitchError.getMessage().contains("changed"));
        assertFalse(events.contains("texture.setFilePath:textures/tex_new.png"));
        assertFalse(events.contains("gpuTexture.loadTexture"));
        assertFalse(events.contains("model.updateModel"));
        assertFalse(events.contains("project.setDirty:true"));

        // Slot filePath changes during Phase 2.
        events.clear();
        resetTextureHostFakes(events);
        final FakeTexture slot0 = new FakeTexture("textures/tex_00.png", events);
        initialModel.getTextures().set(0, slot0);
        activeSession.set(new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), initialProject, new Object(), null, null));
        TextureHostEventSink.onWritableImageFromBufferedImageHook = () -> slot0.setFilePath("textures/mutated.png");
        final IllegalStateException slotChangeError = assertThrows(
                IllegalStateException.class,
                () -> NativeOwModelSettingsBridge.updateTextureSettingsResolved(bridge, true, 0, replacementPng));
        assertTrue(slotChangeError.getMessage().contains("changed"));
        assertFalse(events.contains("texture.setFilePath:textures/tex_new.png"));
        assertFalse(events.contains("gpuTexture.loadTexture"));
        assertFalse(events.contains("model.updateModel"));
        assertFalse(events.contains("project.setDirty:true"));
    }

    @Test
    void readPngAsArgbNormalizesFourByteAbgrOnceWithoutSecondCopyInEnsureIntArgb(@TempDir final Path tempDir)
            throws Exception {
        final Path png = tempDir.resolve("abgr.png");
        final BufferedImage abgr = new BufferedImage(4, 4, BufferedImage.TYPE_4BYTE_ABGR);
        abgr.setRGB(0, 0, 0x80123456);
        abgr.setRGB(3, 3, 0xFFABCDEF);
        assertTrue(ImageIO.write(abgr, "png", png.toFile()));

        final BufferedImage rawDecoded = ImageIO.read(png.toFile());
        assertNotNull(rawDecoded);
        assertEquals(BufferedImage.TYPE_4BYTE_ABGR, rawDecoded.getType());

        final BufferedImage normalized = NativeOwModelSettingsBridge.readPngAsArgb(png);
        assertEquals(BufferedImage.TYPE_INT_ARGB, normalized.getType());
        assertEquals(0x80123456, normalized.getRGB(0, 0));
        assertEquals(0xFFABCDEF, normalized.getRGB(3, 3));
        assertSame(normalized, NativeOwModelSettingsBridge.ensureIntArgb(normalized));
    }

    private static Path writeTestPng(final Path target, final int argbPixel) throws Exception {
        Files.createDirectories(target.getParent());
        final BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, argbPixel);
        assertTrue(ImageIO.write(img, "png", target.toFile()));
        return target;
    }

    private static void resetTextureHostFakes(final List<String> events) {
        resetTextureHostFakes(events, null);
    }

    private static void resetTextureHostFakes(final List<String> events, final List<String> threadLog) {
        TextureHostEventSink.events = events;
        TextureHostEventSink.threadLog = threadLog;
        TextureHostEventSink.onWritableImageFromBufferedImageHook = null;
        FakeEdgeColorHelper.events = events;
        FakeEdgeColorHelper.threadLog = threadLog;
        FakeEdgeColorHelper.onExtendHook = null;
        FakeEdgeColorHelper.lastExtendPixels = -1;
        FakeEdgeColorHelper.lastDefaultMask = -1;
    }

    private static ClassLoader textureHostClassLoader(final OwModelSettingsHostProfile profile) {
        return textureHostClassLoader(profile, false);
    }

    private static ClassLoader textureHostClassLoader(
            final OwModelSettingsHostProfile profile, final boolean includeWritableImageBufferedImageCtor) {
        final Map<String, Class<?>> mapping = new LinkedHashMap<>();
        if (profile.edgeColorHelperClass() != null) {
            mapping.put(profile.edgeColorHelperClass(), FakeEdgeColorHelper.class);
        }
        final Map<String, byte[]> bytecode = new LinkedHashMap<>();
        bytecode.put("com.live2d.graphics.n", syntheticEmptyClassBytes("com/live2d/graphics/n"));
        bytecode.put(
                "kotlin.jvm.internal.DefaultConstructorMarker",
                syntheticEmptyClassBytes("kotlin/jvm/internal/DefaultConstructorMarker"));
        bytecode.put(
                "com.live2d.graphics.CWritableImage",
                syntheticWritableImageBytes(includeWritableImageBufferedImageCtor));
        bytecode.put("com.live2d.graphics.CWritableImage$b", syntheticWritableImageCompanionBytes());
        bytecode.put("com.live2d.graphics.CImageResource", syntheticImageResourceBytes());
        return new ClassLoader(NativeOwModelSettingsBridgeTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                final Class<?> mapped = mapping.get(name);
                if (mapped != null) {
                    return mapped;
                }
                if (bytecode.containsKey(name)) {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            final byte[] bytes = bytecode.get(name);
                            loaded = defineClass(name, bytes, 0, bytes.length);
                        }
                        if (resolve) {
                            resolveClass(loaded);
                        }
                        return loaded;
                    }
                }
                return super.loadClass(name, resolve);
            }
        };
    }

    private static byte[] syntheticEmptyClassBytes(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticWritableImageBytes(final boolean includeBufferedImageCtor) {
        final String owner = "com/live2d/graphics/CWritableImage";
        final String companion = "com/live2d/graphics/CWritableImage$b";
        final String sink = TextureHostEventSink.class.getName().replace('.', '/');
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, owner, null, "java/lang/Object", null);
        final FieldVisitor fv = cw.visitField(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                "Companion",
                "L" + companion + ";",
                null,
                null);
        fv.visitEnd();
        final MethodVisitor clinit = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitTypeInsn(Opcodes.NEW, companion);
        clinit.visitInsn(Opcodes.DUP);
        clinit.visitMethodInsn(Opcodes.INVOKESPECIAL, companion, "<init>", "()V", false);
        clinit.visitFieldInsn(Opcodes.PUTSTATIC, owner, "Companion", "L" + companion + ";");
        clinit.visitInsn(Opcodes.RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        if (includeBufferedImageCtor) {
            final MethodVisitor imgInit =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/awt/image/BufferedImage;)V", null, null);
            imgInit.visitCode();
            imgInit.visitVarInsn(Opcodes.ALOAD, 0);
            imgInit.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            imgInit.visitVarInsn(Opcodes.ALOAD, 1);
            imgInit.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    sink,
                    "onWritableImageFromBufferedImage",
                    "(Ljava/awt/image/BufferedImage;)V",
                    false);
            imgInit.visitInsn(Opcodes.RETURN);
            imgInit.visitMaxs(0, 0);
            imgInit.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticWritableImageCompanionBytes() {
        final String owner = "com/live2d/graphics/CWritableImage$b";
        final String image = "com/live2d/graphics/CWritableImage";
        final String sink = TextureHostEventSink.class.getName().replace('.', '/');
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, owner, null, "java/lang/Object", null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        final MethodVisitor load = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "a",
                "(L" + owner + ";Ljava/io/File;Lcom/live2d/graphics/n;ILjava/lang/Object;)L" + image + ";",
                null,
                null);
        load.visitCode();
        load.visitVarInsn(Opcodes.ALOAD, 0);
        load.visitVarInsn(Opcodes.ALOAD, 1);
        load.visitVarInsn(Opcodes.ILOAD, 3);
        load.visitMethodInsn(
                Opcodes.INVOKESTATIC, sink, "onWritableImageLoad", "(Ljava/lang/Object;Ljava/io/File;I)V", false);
        load.visitTypeInsn(Opcodes.NEW, image);
        load.visitInsn(Opcodes.DUP);
        load.visitMethodInsn(Opcodes.INVOKESPECIAL, image, "<init>", "()V", false);
        load.visitInsn(Opcodes.ARETURN);
        load.visitMaxs(0, 0);
        load.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] syntheticImageResourceBytes() {
        final String owner = "com/live2d/graphics/CImageResource";
        final String sink = TextureHostEventSink.class.getName().replace('.', '/');
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, owner, null, "java/lang/Object", null);
        final MethodVisitor init = cw.visitMethod(
                Opcodes.ACC_PUBLIC,
                "<init>",
                "(Lcom/live2d/graphics/CWritableImage;Lcom/live2d/graphics/n;ZILkotlin/jvm/internal/DefaultConstructorMarker;)V",
                null,
                null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitVarInsn(Opcodes.ILOAD, 3);
        init.visitVarInsn(Opcodes.ILOAD, 4);
        init.visitMethodInsn(Opcodes.INVOKESTATIC, sink, "onImageResourceInit", "(Ljava/lang/Object;ZI)V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    public static final class TextureHostEventSink {
        static List<String> events;
        static List<String> threadLog;
        static Runnable onWritableImageFromBufferedImageHook;

        public static void onWritableImageLoad(final Object companion, final File file, final int defaultMask) {
            assertNotNull(companion);
            assertEquals(2, defaultMask);
            if (events != null) {
                events.add(
                        "writableImage.load:" + file.toPath().toAbsolutePath().normalize());
            }
            if (threadLog != null) {
                threadLog.add("writableImage.load:edt=" + SwingUtilities.isEventDispatchThread());
            }
        }

        public static void onWritableImageFromBufferedImage(final BufferedImage image) {
            assertNotNull(image);
            if (events != null) {
                events.add(String.format(
                        "writableImage.fromBufferedImage:type=%d,rgb00=0x%08X", image.getType(), image.getRGB(0, 0)));
            }
            if (threadLog != null) {
                threadLog.add("writableImage.fromBufferedImage:edt=" + SwingUtilities.isEventDispatchThread());
            }
            if (onWritableImageFromBufferedImageHook != null) {
                onWritableImageFromBufferedImageHook.run();
            }
        }

        public static void onImageResourceInit(final Object image, final boolean unmanaged, final int defaultMask) {
            assertNotNull(image);
            assertFalse(unmanaged);
            if (events != null) {
                events.add("imageResource.init:mask=" + defaultMask);
            }
            if (threadLog != null) {
                threadLog.add("imageResource.init:edt=" + SwingUtilities.isEventDispatchThread());
            }
        }
    }

    private static OwModelSettingsHostProfile latestV1Profile() {
        return ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .sorted()
                .map(OwModelSettingsHostProfile::requireVersion)
                .filter(OwModelSettingsHostProfile::isV1)
                .reduce((first, second) -> second)
                .orElseThrow();
    }

    private static OwModelSettingsHostProfile latestV2Profile() {
        return ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .sorted()
                .map(OwModelSettingsHostProfile::requireVersion)
                .filter(OwModelSettingsHostProfile::isV2)
                .reduce((first, second) -> second)
                .orElseThrow();
    }

    private static ClassLoader v1HostClassLoader(final OwModelSettingsHostProfile profile) {
        final Map<String, Class<?>> mapping = new LinkedHashMap<>();
        mapping.put(profile.v1PhysicsControllerClass(), FakeV1PhysicsController.class);
        mapping.put(profile.v1PhysicsSolverClass(), FakeV1PhysicsSolver.class);
        mapping.put(profile.v1CopyableHelperClass(), FakeCopyableHelper.class);
        return new ClassLoader(NativeOwModelSettingsBridgeTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                final Class<?> mapped = mapping.get(name);
                if (mapped != null) {
                    return mapped;
                }
                return super.loadClass(name, resolve);
            }
        };
    }

    public static final class FakePart {
        private final String id;
        private final String name;
        private float opacity;

        FakePart(final String id, final String name, final float opacity) {
            this.id = id;
            this.name = name;
            this.opacity = opacity;
        }

        public String a() {
            return id;
        }

        public String b() {
            return name;
        }

        public float c() {
            return opacity;
        }

        public void a(final float opacity) {
            this.opacity = opacity;
        }
    }

    public static final class FakeGTexture2D {
        private final List<String> events;
        private final List<String> threadLog;
        Object lastLoadedResource;
        int reinitCount;

        FakeGTexture2D(final List<String> events, final List<String> threadLog) {
            this.events = events;
            this.threadLog = threadLog;
        }

        public void loadTexture(final Object resource) {
            this.lastLoadedResource = resource;
            if (events != null) {
                events.add("gpuTexture.loadTexture");
            }
            if (threadLog != null) {
                threadLog.add("gpuTexture.loadTexture:edt=" + SwingUtilities.isEventDispatchThread());
            }
        }

        public void reinitTexture() {
            this.reinitCount++;
            if (events != null) {
                events.add("gpuTexture.reinitTexture");
            }
            if (threadLog != null) {
                threadLog.add("gpuTexture.reinitTexture:edt=" + SwingUtilities.isEventDispatchThread());
            }
        }
    }

    public static final class FakeEdgeColorHelper {
        public static final FakeEdgeColorHelper a = new FakeEdgeColorHelper();
        static List<String> events;
        static List<String> threadLog;
        static Runnable onExtendHook;
        static int lastExtendPixels = -1;
        static int lastDefaultMask = -1;

        public static void a(
                final FakeEdgeColorHelper instance,
                final BufferedImage image,
                final int extendPixels,
                final Object progressCallback,
                final int defaultMask,
                final Object marker) {
            assertNotNull(instance);
            assertNotNull(image);
            lastExtendPixels = extendPixels;
            lastDefaultMask = defaultMask;
            image.setRGB(0, 0, 0xFF445566);
            if (events != null) {
                events.add("edgeColor.extend:" + extendPixels);
            }
            if (threadLog != null) {
                threadLog.add("edgeColor.extend:edt=" + SwingUtilities.isEventDispatchThread());
            }
            if (onExtendHook != null) {
                onExtendHook.run();
            }
        }
    }

    public static final class FakeTexture {
        private String filePath;
        private final List<String> events;
        private final List<String> threadLog;
        private FakeGTexture2D lazyTexture;

        FakeTexture(final String filePath) {
            this(filePath, null, null);
        }

        FakeTexture(final String filePath, final List<String> events) {
            this(filePath, events, null);
        }

        FakeTexture(final String filePath, final List<String> events, final List<String> threadLog) {
            this.filePath = filePath;
            this.events = events;
            this.threadLog = threadLog;
        }

        public String getFilePath() {
            return filePath;
        }

        public void setFilePath(final String filePath) {
            this.filePath = filePath;
            if (events != null) {
                events.add("texture.setFilePath:" + filePath);
            }
            if (threadLog != null) {
                threadLog.add("texture.setFilePath:edt=" + SwingUtilities.isEventDispatchThread());
            }
        }

        public FakeGTexture2D getTexture() {
            if (lazyTexture == null) {
                lazyTexture = new FakeGTexture2D(events, threadLog);
            }
            return lazyTexture;
        }
    }

    public static final class FakeModel {
        private final List<FakePart> parts = new ArrayList<>(List.of(new FakePart("PartHead", "Head", 1.0f)));
        private final List<FakeTexture> textures;
        private final List<String> events;
        private final List<String> threadLog;
        private final Object sdkForJavaModel = new Object();
        private final FakeCoreModel coreModel = new FakeCoreModel();
        final Object modelSource = new Object();
        private final FakeV1PhysicsSet physicsSettingSourceCopy;
        final Map<String, Float> writtenParams = new LinkedHashMap<>();
        final Map<String, Float> writtenWeights = new LinkedHashMap<>();
        private boolean useOldBezier;
        boolean updated;
        boolean partsReset;

        FakeModel() {
            this(null, null, null);
        }

        FakeModel(final FakeV1PhysicsSet physicsSettingSourceCopy) {
            this(physicsSettingSourceCopy, null, null);
        }

        FakeModel(final FakeV1PhysicsSet physicsSettingSourceCopy, final List<String> events) {
            this(physicsSettingSourceCopy, events, null);
        }

        FakeModel(
                final FakeV1PhysicsSet physicsSettingSourceCopy,
                final List<String> events,
                final List<String> threadLog) {
            this.physicsSettingSourceCopy = physicsSettingSourceCopy;
            this.events = events;
            this.threadLog = threadLog;
            this.textures = new ArrayList<>(List.of(new FakeTexture("textures/tex_00.png", events, threadLog)));
        }

        public FakeCoreModel getModel() {
            return coreModel;
        }

        public Object getModelSource() {
            return modelSource;
        }

        public FakeV1PhysicsSet getPhysicsSettingSourceCopy() {
            return physicsSettingSourceCopy;
        }

        public void setParamFloat(final String paramId, final float value, final float weight) {
            writtenParams.put(paramId, value);
            writtenWeights.put(paramId, weight);
        }

        public String getFilePath() {
            return "/tmp/model.moc3";
        }

        public int getCanvasWidth() {
            return 2048;
        }

        public int getCanvasHeight() {
            return 2048;
        }

        public boolean getModelUseOldBezier() {
            return useOldBezier;
        }

        public void setModelUseOldBezier(final boolean value) {
            this.useOldBezier = value;
        }

        public List<FakePart> getParts() {
            return parts;
        }

        public List<FakeTexture> getTextures() {
            return textures;
        }

        public void resetPartsOpacity() {
            this.partsReset = true;
            for (final FakePart part : parts) {
                part.a(1.0f);
            }
        }

        public void setPartsOpacity(final String partId, final float opacity) {
            for (final FakePart part : parts) {
                if (part.a().equals(partId)) {
                    part.a(opacity);
                }
            }
        }

        public Object getSdkForJavaModel() {
            return sdkForJavaModel;
        }

        public void updateModel() {
            this.updated = true;
            if (events != null) {
                events.add("model.updateModel");
            }
            if (threadLog != null) {
                threadLog.add("model.updateModel:edt=" + SwingUtilities.isEventDispatchThread());
            }
        }

        public void updateMipmap(final boolean enabled) {}
    }

    public static final class FakeV2PhysicsFileInfo {
        public String a() {
            return "/tmp/model.physics3.json";
        }
    }

    public static final class FakeV2PhysicsSetting {
        public String a() {
            return "PhysicsSetting1";
        }
    }

    public static final class FakeV2PhysicsEntry {
        float lastDeltaTime;

        public static FakeV2PhysicsFileInfo access$getFileInfo$p(final FakeV2PhysicsEntry self) {
            return new FakeV2PhysicsFileInfo();
        }

        public FakeV2PhysicsFileInfo access$getFileInfo$p() {
            return new FakeV2PhysicsFileInfo();
        }

        public int getFps() {
            return 60;
        }

        public java.util.Iterator<FakeV2PhysicsSetting> getSettingIterator() {
            return List.of(new FakeV2PhysicsSetting()).iterator();
        }

        public void applyPhysicsToModel(final Object sdkModel, final float deltaTimeSeconds) {
            this.lastDeltaTime = deltaTimeSeconds;
        }
    }

    public static final class FakeV2PhysicsHolder {
        private final FakeV2PhysicsEntry entry;

        FakeV2PhysicsHolder(final FakeV2PhysicsEntry entry) {
            this.entry = entry;
        }

        public FakeV2PhysicsEntry a() {
            return entry;
        }
    }

    public static final class FakeV2AppProject {
        private final FakeV2PhysicsHolder physicsHolder;

        FakeV2AppProject(final FakeV2PhysicsEntry physicsEntry) {
            this.physicsHolder = new FakeV2PhysicsHolder(physicsEntry);
        }

        public FakeV2PhysicsHolder e() {
            return physicsHolder;
        }
    }

    public static final class FakeV2Project {
        private final FakeModel model;
        private final FakeV2AppProject appProject;
        private final String baseDir;
        private final List<String> events;
        private final List<String> threadLog;
        boolean dirty;

        FakeV2Project(final FakeModel model, final FakeV2AppProject appProject) {
            this(model, appProject, "/tmp/ow-project", null, null);
        }

        FakeV2Project(
                final FakeModel model,
                final FakeV2AppProject appProject,
                final String baseDir,
                final List<String> events) {
            this(model, appProject, baseDir, events, null);
        }

        FakeV2Project(
                final FakeModel model,
                final FakeV2AppProject appProject,
                final String baseDir,
                final List<String> events,
                final List<String> threadLog) {
            this.model = model;
            this.appProject = appProject;
            this.baseDir = baseDir;
            this.events = events;
            this.threadLog = threadLog;
        }

        public String getBaseDir() {
            return baseDir;
        }

        public FakeModel getModel() {
            return model;
        }

        public FakeV2AppProject getOwProject() {
            return appProject;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
            if (events != null) {
                events.add("project.setDirty:" + dirty);
            }
            if (threadLog != null) {
                threadLog.add("project.setDirty:edt=" + SwingUtilities.isEventDispatchThread());
            }
        }
    }

    public static final class FakeParameterId {
        private final String idString;

        FakeParameterId(final String idString) {
            this.idString = idString;
        }

        public String getIdString() {
            return idString;
        }
    }

    public static final class FakeParameterSet {
        final boolean copied;

        FakeParameterSet(final boolean copied) {
            this.copied = copied;
        }
    }

    public static final class FakeCoreModel {
        private final FakeParameterSet parameterSet = new FakeParameterSet(false);

        public FakeParameterSet getParameterSet() {
            return parameterSet;
        }
    }

    public static final class FakeCopyableHelper {
        public static FakeParameterSet a(
                final Object copyable, final Object context, final int mask, final Object marker) {
            assertEquals(1, mask);
            return new FakeParameterSet(true);
        }
    }

    public static final class FakeV1PhysicsSolver {
        public FakeV1PhysicsSolver() {}
    }

    public static final class FakeV1PhysicsController {
        static int constructedCount;
        static FakeV1PhysicsController lastConstructed;

        final FakeV1PhysicsSet settings;
        int stepCount;
        float lastDeltaTime;
        int lastDefaultMask;
        Object lastGravity;
        Object lastWind;
        FakeParameterSet lastCopiedParamSet;

        public FakeV1PhysicsController(final FakeV1PhysicsSet settings) {
            this.settings = settings;
            constructedCount++;
            lastConstructed = this;
        }

        public static void a(
                final FakeV1PhysicsController controller,
                final FakeV1PhysicsSolver solver,
                final FakeV1PhysicsSet settingsCopy,
                final FakeParameterSet copiedParamSet,
                final Object gravity,
                final Object wind,
                final float deltaTimeSeconds,
                final Object callback,
                final boolean flag,
                final HashMap<Object, Object> outputParams,
                final Object viewer,
                final int defaultMask,
                final Object marker) {
            assertNotNull(controller);
            assertNotNull(solver);
            assertNotNull(settingsCopy);
            assertNotNull(copiedParamSet);
            controller.stepCount++;
            controller.lastDeltaTime = deltaTimeSeconds;
            controller.lastDefaultMask = defaultMask;
            controller.lastGravity = gravity;
            controller.lastWind = wind;
            controller.lastCopiedParamSet = copiedParamSet;
            outputParams.put(new FakeParameterId("ParamHairFront"), 0.42f * controller.stepCount);
        }
    }

    public static final class FakeV1PreviewWidget {
        @SuppressWarnings("unused")
        private final FakeV1PhysicsController physicsController;

        double physics_lastTime = 12.5;
        double physics_lastSystemTime = 99.5;

        FakeV1PreviewWidget(final FakeV1PhysicsController physicsController) {
            this.physicsController = physicsController;
        }
    }

    public static final class FakeV1PhysicsSet {
        final Object gravity = new Object();
        final Object wind = new Object();
        private Object modelSource;

        public int getSettingFPS() {
            return 60;
        }

        public List<Object> getSources() {
            return List.of();
        }

        public Object getGravity() {
            return gravity;
        }

        public Object getWind() {
            return wind;
        }

        public Object get_modelSource() {
            return modelSource;
        }

        public void set_modelSource(final Object modelSource) {
            this.modelSource = modelSource;
        }
    }

    public static final class FakeV1Physics {
        private final FakeV1PhysicsSet physicsSet;
        private final String equalityKey;

        FakeV1Physics(final FakeV1PhysicsSet physicsSet) {
            this(physicsSet, null);
        }

        FakeV1Physics(final FakeV1PhysicsSet physicsSet, final String equalityKey) {
            this.physicsSet = physicsSet;
            this.equalityKey = equalityKey;
        }

        public String getFilePath() {
            return "/tmp/v1.physics3.json";
        }

        public FakeV1PhysicsSet getPhysicsSet() {
            return physicsSet;
        }

        @Override
        public boolean equals(final Object other) {
            if (equalityKey == null) {
                return super.equals(other);
            }
            return other instanceof FakeV1Physics that && equalityKey.equals(that.equalityKey);
        }

        @Override
        public int hashCode() {
            return equalityKey == null ? super.hashCode() : equalityKey.hashCode();
        }
    }

    public static final class FakeV1Project {
        private final FakeModel model;
        private final FakeV1Physics physics;
        boolean dirty;

        FakeV1Project(final FakeModel model, final FakeV1Physics physics) {
            this.model = model;
            this.physics = physics;
        }

        public FakeModel getModel() {
            return model;
        }

        public String getBaseDir() {
            return "/tmp/ow-v1-project";
        }

        public FakeV1Physics getPhysics() {
            return physics;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
        }
    }
}
