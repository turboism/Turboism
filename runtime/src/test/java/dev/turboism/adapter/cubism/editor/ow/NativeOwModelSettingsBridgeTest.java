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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
                assertNotNull(profile.v1PhysicsControllerClass());
                assertNotNull(profile.v1PhysicsControllerStepMethod());
                assertNotNull(profile.v1PhysicsSolverClass());
                assertNotNull(profile.v1CopyableHelperClass());
                assertNotNull(profile.v1CopyableDeepCopyMethod());
                assertNotNull(profile.v1PreviewPhysicsControllerField());
                assertNotNull(profile.v1ModelCModelGetter());
                assertNotNull(profile.v1CModelParameterSetGetter());
                assertNotNull(profile.v1ModelPhysicsSettingCopyGetter());
                assertNotNull(profile.v1ModelSetParamFloatMethod());
                assertNotNull(profile.v1PhysicsSetGravityGetter());
                assertNotNull(profile.v1PhysicsSetWindGetter());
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
        final FakeV1PhysicsSet physicsSet = new FakeV1PhysicsSet();
        final FakeV1PhysicsController previewController = new FakeV1PhysicsController(physicsSet);
        final FakeV1PreviewWidget previewWidget = new FakeV1PreviewWidget(previewController);
        final FakeV1Project project = new FakeV1Project(model, new FakeV1Physics(physicsSet));
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, previewWidget, null, null);

        final OwModelSettingsService service =
                new NativeOwModelSettingsBridge(() -> session, earlyV1, v1HostClassLoader(earlyV1));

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
        assertEquals(0.016f, applied.deltaTimeSeconds());
        assertEquals(60, applied.fps());
        assertEquals(1, previewController.stepCount);
        assertEquals(0.016f, previewController.lastDeltaTime);
        assertEquals(physicsSet.gravity, previewController.lastGravity);
        assertEquals(physicsSet.wind, previewController.lastWind);
        assertTrue(previewController.lastParamSet instanceof FakeCParameterSet copied && copied.copied);
        assertEquals(0.42f, model.paramValues.get("ParamHairFront"));
        assertEquals(1.0f, model.paramWeights.get("ParamHairFront"));
        assertEquals(0.0d, previewWidget.physics_lastSystemTime);
        assertEquals(0.0d, previewWidget.physics_lastTime);
        assertTrue(model.updated);

        final ModelSettingsSnapshot updatedModel = service.updateModelSettings(
                new ModelSettingsUpdateRequest(true, false, List.of(new PartSettingUpdate("PartHead", 0.5f))));
        assertTrue(updatedModel.useOldBezier());
        assertEquals(0.5f, updatedModel.parts().get(0).opacity());
    }

    @Test
    void v1ReusesPreviewWidgetPhysicsControllerAcrossConsecutiveSteps() {
        final OwModelSettingsHostProfile v1Profile = latestV1Profile();
        final FakeModel model = new FakeModel();
        final FakeV1PhysicsSet physicsSet = new FakeV1PhysicsSet();
        final FakeV1PhysicsController previewController = new FakeV1PhysicsController(physicsSet);
        final FakeV1PreviewWidget previewWidget = new FakeV1PreviewWidget(previewController);
        final FakeV1Project project = new FakeV1Project(model, new FakeV1Physics(physicsSet));
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, previewWidget, null, null);

        final OwModelSettingsService service =
                new NativeOwModelSettingsBridge(() -> session, v1Profile, v1HostClassLoader(v1Profile));

        final PhysicsApplyResult first = service.applyPhysicsToModel(0.016f);
        final PhysicsApplyResult second = service.applyPhysicsToModel(0.032f);

        assertTrue(first.applied());
        assertTrue(second.applied());
        assertEquals(2, previewController.stepCount);
        assertEquals(0.032f, previewController.lastDeltaTime);
        assertEquals(0.048f, previewController.accumulatedDeltaTime, 1e-6f);
        assertEquals(0.84f, model.paramValues.get("ParamHairFront"), 1e-5f);
        assertEquals(0.0d, previewWidget.physics_lastSystemTime);
        assertEquals(0.0d, previewWidget.physics_lastTime);
    }

    @Test
    void v1FallsBackToWeakCacheWhenPreviewControllerIsAbsent() {
        final OwModelSettingsHostProfile v1Profile = latestV1Profile();
        final FakeModel model = new FakeModel();
        final FakeV1PhysicsSet physicsSetA = new FakeV1PhysicsSet();
        final FakeV1Physics physicsA = new FakeV1Physics(physicsSetA);
        final FakeV1Project projectA = new FakeV1Project(model, physicsA);
        final NativeOwWindowController.LiveOwSession sessionNoPreview =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), projectA, null, null, null);

        final OwModelSettingsService serviceA =
                new NativeOwModelSettingsBridge(() -> sessionNoPreview, v1Profile, v1HostClassLoader(v1Profile));

        final int beforeCreateCount = FakeV1PhysicsController.constructedCount;
        final PhysicsApplyResult step1 = serviceA.applyPhysicsToModel(0.02f);
        final PhysicsApplyResult step2 = serviceA.applyPhysicsToModel(0.02f);

        assertTrue(step1.applied());
        assertTrue(step2.applied());
        assertEquals(beforeCreateCount + 1, FakeV1PhysicsController.constructedCount);
        final FakeV1PhysicsController controllerA = FakeV1PhysicsController.lastConstructed;
        assertNotNull(controllerA);
        assertEquals(2, controllerA.stepCount);
        assertEquals(0.04f, controllerA.accumulatedDeltaTime, 1e-6f);
        assertEquals(model.modelSource, model.physicsSettingSourceCopy.modelSource);

        // Distinct OWData_Physics instance gets its own cached controller rather than sharing state.
        final FakeV1Physics physicsB = new FakeV1Physics(new FakeV1PhysicsSet());
        final FakeV1Project projectB = new FakeV1Project(model, physicsB);
        final FakeV1PreviewWidget emptyPreviewWidget = new FakeV1PreviewWidget(null);
        final NativeOwWindowController.LiveOwSession sessionNullController = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), projectB, emptyPreviewWidget, null, null);
        final OwModelSettingsService serviceB =
                new NativeOwModelSettingsBridge(() -> sessionNullController, v1Profile, v1HostClassLoader(v1Profile));

        final PhysicsApplyResult stepB = serviceB.applyPhysicsToModel(0.01f);
        assertTrue(stepB.applied());
        assertEquals(beforeCreateCount + 2, FakeV1PhysicsController.constructedCount);
        assertEquals(1, FakeV1PhysicsController.lastConstructed.stepCount);
        assertEquals(0.01f, FakeV1PhysicsController.lastConstructed.lastDeltaTime);
    }

    @Test
    void v1ReturnsNotAppliedWhenPhysicsAssetIsNotLoaded() {
        final OwModelSettingsHostProfile v1Profile = latestV1Profile();
        final FakeModel model = new FakeModel();
        final FakeV1Project projectWithoutPhysics = new FakeV1Project(model, null);
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), projectWithoutPhysics, null, null, null);

        final OwModelSettingsService service =
                new NativeOwModelSettingsBridge(() -> session, v1Profile, v1HostClassLoader(v1Profile));

        final PhysicsApplyResult result = service.applyPhysicsToModel(0.016f);
        assertFalse(result.applied());
        assertEquals(0.016f, result.deltaTimeSeconds());
        assertEquals(null, result.fps());
        assertFalse(model.updated);
        assertTrue(model.paramValues.isEmpty());
    }

    @Test
    void v1FailsClosedWhenHostPhysicsClassesAreUnavailable() {
        final OwModelSettingsHostProfile v1Profile = latestV1Profile();
        final FakeModel model = new FakeModel();
        final FakeV1Project project = new FakeV1Project(model, new FakeV1Physics(new FakeV1PhysicsSet()));
        final NativeOwWindowController.LiveOwSession session =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), project, null, null, null);

        final OwModelSettingsService service = new NativeOwModelSettingsBridge(
                () -> session, v1Profile, getClass().getClassLoader());

        assertThrows(IllegalStateException.class, () -> service.applyPhysicsToModel(0.016f));
        assertFalse(model.updated);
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
        final Map<String, Class<?>> mapping = Map.of(
                profile.v1PhysicsControllerClass(), FakeV1PhysicsController.class,
                profile.v1PhysicsSolverClass(), FakeV1PhysicsSolver.class,
                profile.v1CopyableHelperClass(), FakeCopyableHelper.class);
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
        final Object modelSource = new Object();
        final FakeCModel cModel = new FakeCModel();
        final FakeV1PhysicsSet physicsSettingSourceCopy = new FakeV1PhysicsSet();
        final Map<String, Float> paramValues = new LinkedHashMap<>();
        final Map<String, Float> paramWeights = new LinkedHashMap<>();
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

        public FakeCModel getModel() {
            return cModel;
        }

        public Object getModelSource() {
            return modelSource;
        }

        public FakeV1PhysicsSet getPhysicsSettingSourceCopy() {
            return physicsSettingSourceCopy;
        }

        public void setParamFloat(final String paramId, final float value, final float weight) {
            paramValues.put(paramId, value);
            paramWeights.put(paramId, weight);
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

    public static final class FakeCParameterSet {
        final boolean copied;

        FakeCParameterSet(final boolean copied) {
            this.copied = copied;
        }
    }

    public static final class FakeCModel {
        final FakeCParameterSet parameterSet = new FakeCParameterSet(false);

        public FakeCParameterSet getParameterSet() {
            return parameterSet;
        }
    }

    public static final class FakeCopyableHelper {
        public static Object a(final Object copyable, final Object context, final int mask, final Object marker) {
            if (copyable instanceof FakeCParameterSet) {
                return new FakeCParameterSet(true);
            }
            return copyable;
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

    public static final class FakeV1PhysicsSolver {
        public FakeV1PhysicsSolver() {}
    }

    public static final class FakeV1PhysicsController {
        static int constructedCount;
        static FakeV1PhysicsController lastConstructed;

        final Object initialSettings;
        int stepCount;
        float lastDeltaTime;
        float accumulatedDeltaTime;
        Object lastParamSet;
        Object lastGravity;
        Object lastWind;

        public FakeV1PhysicsController(final Object settings) {
            this.initialSettings = settings;
            constructedCount++;
            lastConstructed = this;
        }

        public static void a(
                final FakeV1PhysicsController controller,
                final FakeV1PhysicsSolver solver,
                final Object settingsCopy,
                final Object paramSetCopy,
                final Object gravity,
                final Object wind,
                final float deltaTimeSeconds,
                final Object callback,
                final boolean resetFlag,
                final HashMap<Object, Float> outputParams,
                final Object viewerContext,
                final int defaultMask,
                final Object defaultMarker) {
            controller.stepCount++;
            controller.lastDeltaTime = deltaTimeSeconds;
            controller.accumulatedDeltaTime += deltaTimeSeconds;
            controller.lastParamSet = paramSetCopy;
            controller.lastGravity = gravity;
            controller.lastWind = wind;
            outputParams.put(new FakeParameterId("ParamHairFront"), 0.42f * controller.stepCount);
        }
    }

    public static final class FakeV1PreviewWidget {
        @SuppressWarnings("unused")
        private final FakeV1PhysicsController physicsController;

        double physics_lastSystemTime;
        double physics_lastTime;

        FakeV1PreviewWidget(final FakeV1PhysicsController physicsController) {
            this.physicsController = physicsController;
        }
    }

    public static final class FakeV1PhysicsSet {
        final Object gravity = new Object();
        final Object wind = new Object();
        Object modelSource;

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

        public void set_modelSource(final Object modelSource) {
            this.modelSource = modelSource;
        }
    }

    public static final class FakeV1Physics {
        private final FakeV1PhysicsSet physicsSet;

        FakeV1Physics(final FakeV1PhysicsSet physicsSet) {
            this.physicsSet = physicsSet;
        }

        public String getFilePath() {
            return "/tmp/v1.physics3.json";
        }

        public FakeV1PhysicsSet getPhysicsSet() {
            return physicsSet;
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
