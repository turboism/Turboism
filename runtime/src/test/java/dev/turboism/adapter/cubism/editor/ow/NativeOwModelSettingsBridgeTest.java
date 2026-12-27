package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsCapabilities;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsUpdateRequest;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PartSettingUpdate;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PhysicsApplyResult;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PhysicsSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureSettingsUpdateRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeOwModelSettingsBridgeTest {

    @Test
    void hostProfileCoversAllTwentyOneReviewedCubismVersionsWithTextureCapabilitySplit() {
        final Set<String> reviewed = ReviewedHostArtifacts.reviewedCubismVersions();
        assertEquals(21, reviewed.size());
        assertEquals(reviewed, OwModelSettingsHostProfile.reviewedVersions());

        int v1Count = 0;
        int v2Count = 0;
        int textureUnsupportedCount = 0;
        int textureSupportedCount = 0;
        for (final String version : reviewed) {
            final OwModelSettingsHostProfile profile = OwModelSettingsHostProfile.requireVersion(version);
            assertEquals(version, profile.version());
            assertNotNull(profile.projectModelGetter());
            assertNotNull(profile.modelUpdateMethod());
            if (profile.isV1()) {
                v1Count++;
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
        }
        assertEquals(11, v1Count);
        assertEquals(10, v2Count);
        assertEquals(3, textureUnsupportedCount);
        assertEquals(18, textureSupportedCount);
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

        final FakeModel model = new FakeModel();
        final FakeV1Project project = new FakeV1Project(model, new FakeV1Physics());
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);

        final OwModelSettingsService service = new NativeOwModelSettingsBridge(
                () -> session, earlyV1, getClass().getClassLoader());

        final ModelSettingsCapabilities caps = service.capabilities();
        assertTrue(caps.modelSettingsSupported());
        assertTrue(caps.partSettingsSupported());
        assertTrue(caps.physicsSettingsSupported());
        assertFalse(caps.textureSettingsSupported());
        assertFalse(caps.unavailableReason().isBlank());

        final TextureSettingsSnapshot texRead = service.readTextureSettings();
        assertFalse(texRead.textureSettingsSupported());
        assertFalse(texRead.unsupportedReason().isBlank());

        final TextureSettingsSnapshot texUpdate =
                service.updateTextureSettings(new TextureSettingsUpdateRequest(true, null, null));
        assertFalse(texUpdate.textureSettingsSupported());

        final PhysicsSettingsSnapshot physics = service.readPhysics();
        assertTrue(physics.loaded());
        assertEquals(60, physics.fps());

        final PhysicsApplyResult applied = service.applyPhysicsToModel(0.016f);
        assertTrue(applied.applied());
        assertTrue(model.updated);

        final ModelSettingsSnapshot updatedModel = service.updateModelSettings(
                new ModelSettingsUpdateRequest(true, false, List.of(new PartSettingUpdate("PartHead", 0.5f))));
        assertTrue(updatedModel.useOldBezier());
        assertEquals(0.5f, updatedModel.parts().get(0).opacity());
    }

    @Test
    void v2ReadsAndUpdatesPhysicsModelAndTextureSettings(@TempDir final Path tempDir) throws Exception {
        final OwModelSettingsHostProfile profile = latestV2Profile();
        assertTrue(profile.textureSettingsSupported());

        final Path replacementPng = Files.writeString(tempDir.resolve("tex_new.png"), "png");
        final FakeModel model = new FakeModel();
        final FakeV2PhysicsEntry physicsEntry = new FakeV2PhysicsEntry();
        final FakeV2AppProject appProject = new FakeV2AppProject(physicsEntry);
        final FakeV2Project project = new FakeV2Project(model, appProject);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, new Object(), null, null);

        final NativeOwModelSettingsBridge bridge = new NativeOwModelSettingsBridge(
                () -> session, profile, getClass().getClassLoader());

        final ModelSettingsCapabilities caps = bridge.capabilities();
        assertTrue(caps.textureSettingsSupported());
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

        final TextureSettingsSnapshot texUpdated =
                NativeOwModelSettingsBridge.updateTextureSettingsResolved(bridge, true, 0, replacementPng);
        assertTrue(texUpdated.textureSettingsSupported());
        assertTrue(texUpdated.textures().get(0).filePath().endsWith("tex_new.png"));
    }

    private static OwModelSettingsHostProfile latestV2Profile() {
        return ReviewedHostArtifacts.reviewedCubismVersions().stream()
                .sorted()
                .map(OwModelSettingsHostProfile::requireVersion)
                .filter(OwModelSettingsHostProfile::isV2)
                .reduce((first, second) -> second)
                .orElseThrow();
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

    public static final class FakeTexture {
        private String filePath;

        FakeTexture(final String filePath) {
            this.filePath = filePath;
        }

        public String getFilePath() {
            return filePath;
        }

        public void setFilePath(final String filePath) {
            this.filePath = filePath;
        }
    }

    public static final class FakeModel {
        private final List<FakePart> parts = new ArrayList<>(List.of(new FakePart("PartHead", "Head", 1.0f)));
        private final List<FakeTexture> textures = new ArrayList<>(List.of(new FakeTexture("/tmp/tex_00.png")));
        private final Object sdkForJavaModel = new Object();
        private boolean useOldBezier;
        boolean updated;
        boolean partsReset;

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
        boolean dirty;

        FakeV2Project(final FakeModel model, final FakeV2AppProject appProject) {
            this.model = model;
            this.appProject = appProject;
        }

        public FakeModel getModel() {
            return model;
        }

        public FakeV2AppProject getOwProject() {
            return appProject;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
        }
    }

    public static final class FakeV1PhysicsSet {
        public int getSettingFPS() {
            return 60;
        }

        public List<Object> getSources() {
            return List.of();
        }
    }

    public static final class FakeV1Physics {
        public String getFilePath() {
            return "/tmp/v1.physics3.json";
        }

        public FakeV1PhysicsSet getPhysicsSet() {
            return new FakeV1PhysicsSet();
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

        public FakeV1Physics getPhysics() {
            return physics;
        }

        public void setDirty(final boolean dirty) {
            this.dirty = dirty;
        }
    }
}
