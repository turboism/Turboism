package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPhysicsBakeSelectorContract;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class NativePhysicsBakeBridgeTest {

    @Test
    void failsClosedWhenPhysicsBakeCapabilityIsUnverified() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver unverified = host.resolver(Set.of("cubism.editor-model.physics.read"));
        final var request = defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false);

        assertThrows(
                UnsupportedOperationException.class,
                () -> NativePhysicsBakeBridge.bake(
                        unverified, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request));
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, host.editMode.beginCount);
    }

    @Test
    void bakesTwoLoopOptimalCurveWithBreathExclusionSceneBackupAndSingleUndo() {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = false;
        host.sceneTime.frame = 17;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(5),
                Set.of(),
                Set.of(),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                true);

        final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

        // Two-loop settle pass: Pass 1 = (5 - 0 + 1) + 100 = 106 frames, Pass 2 = 6 frames -> 112 steps.
        assertEquals(112, FakePhysicsControllerCompanion.stepCalls);
        // ParamBreath was excluded (only ParamHairFront and ParamRibbon should be baked).
        assertEquals(
                Set.of(new ParameterId("ParamHairFront"), new ParameterId("ParamRibbon")),
                result.keyframeCountsByParameter().keySet());
        // Optimal curve optimizer invoked once per baked output attribute.
        assertEquals(1, host.hairAttr.sequence.optimizeCount);
        assertEquals(1, host.ribbonAttr.sequence.optimizeCount);
        assertEquals(0, host.breathAttr.sequence.optimizeCount);
        // Optimal curve reduced 6 frames -> 3 points each (simulated by FakeMutableSequenceCompanion).
        assertEquals(3, result.keyframeCountsByParameter().get(new ParameterId("ParamHairFront")));
        assertEquals(6, result.totalKeyframesWritten());

        // Single native Undo step wrapping backup + both output attributes.
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.endCount);
        assertFalse(host.editMode.lastCanceled);
        // 1 LambdaUndo for _COPY backup + 2 SimpleUndo entries for the 2 baked attributes.
        assertEquals(3, host.editMode.lastEdit.undos.size());
        assertTrue(result.backupSceneGuid().isPresent());
        assertEquals(2, host.animation.scenes.size());
        assertEquals("Scene1_COPY", host.animation.scenes.get(1).sceneName);

        // Playhead & AnimationBakingBridge session restored in finally.
        assertEquals(17, host.sceneTime.frame);
        assertEquals(1, host.sceneTime.setFrameCalls);
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(1, host.simModel.loadParamsCalls);
    }

    @Test
    void respectsGroupFilterEveryFrameModeAndIncludeBreathToggle() {
        final FakeHost host = new FakeHost();
        host.movieInfo.loopMotion = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(4),
                Set.of("GroupBreath"),
                Set.of(),
                Optional.of(30.0),
                true,
                PhysicsSettings.CurveMode.EVERY_FRAME,
                false);

        final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

        // Loop motion: Pass 1 = 5 frames, Pass 2 = 5 frames -> 10 steps.
        assertEquals(10, FakePhysicsControllerCompanion.stepCalls);
        assertEquals(
                Set.of(new ParameterId("ParamBreath")),
                result.keyframeCountsByParameter().keySet());
        assertEquals(0, host.breathAttr.sequence.optimizeCount);
        assertEquals(5, result.totalKeyframesWritten());
        assertTrue(result.backupSceneGuid().isEmpty());
        assertEquals(1, host.editMode.beginCount);
        assertEquals(1, host.editMode.lastEdit.undos.size());
    }

    @Test
    void partialRangeBakePreservesOutOfRangeKeyframes() {
        final FakeHost host = new FakeHost();
        host.movieInfo.startFrame = 0;
        host.movieInfo.duration = 31;
        host.movieInfo.loopMotion = true;
        host.hairAttr.sequence.points.put(2, 0.25);
        host.hairAttr.sequence.points.put(12, 9.5);
        host.hairAttr.sequence.points.put(25, -0.75);
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        final var request = new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(10),
                Optional.of(15),
                Set.of(),
                Set.of(new ParameterId("ParamHairFront")),
                Optional.of(30.0),
                false,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                false);

        final PhysicsSettings.PhysicsBakeResult result = NativePhysicsBakeBridge.bake(
                resolver, (id, m) -> {}, null, "model-1", host.modelSource, host.model, request);

        assertEquals(0, host.hairAttr.sequence.clearCount);
        assertEquals(0, host.hairAttr.sequence.optimizeCount);
        assertEquals(0.25, host.hairAttr.sequence.points.get(2));
        assertEquals(-0.75, host.hairAttr.sequence.points.get(25));
        assertTrue(host.hairAttr.sequence.points.containsKey(10));
        assertTrue(host.hairAttr.sequence.points.containsKey(15));
        assertFalse(Double.valueOf(9.5).equals(host.hairAttr.sequence.points.get(12)));
        assertEquals(6, result.keyframeCountsByParameter().get(new ParameterId("ParamHairFront")));
        assertEquals(6, result.totalKeyframesWritten());
    }

    @Test
    void restoresPlayheadAndBakingSessionOnSimulationFailure() {
        final FakeHost host = new FakeHost();
        host.sceneTime.frame = 42;
        FakePhysicsControllerCompanion.failOnStep = true;
        final VerifiedMemberResolver resolver = host.resolver(Set.of(EditorPhysicsBakeSelectorContract.CAPABILITY_ID));

        try {
            assertThrows(
                    RuntimeException.class,
                    () -> NativePhysicsBakeBridge.bake(
                            resolver,
                            (id, m) -> {},
                            null,
                            "model-1",
                            host.modelSource,
                            host.model,
                            defaultRequest(false, PhysicsSettings.CurveMode.OPTIMAL_CURVE, false)));
        } finally {
            FakePhysicsControllerCompanion.failOnStep = false;
        }

        // Playhead, model parameters, and AnimationBakingBridge state MUST be restored even on failure.
        assertEquals(42, host.sceneTime.frame);
        assertEquals(1, host.sceneTime.setFrameCalls);
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(1, host.simModel.loadParamsCalls);
        assertEquals(0, host.editMode.beginCount);
    }

    private static PhysicsSettings.PhysicsBakeRequest defaultRequest(
            final boolean includeBreath, final PhysicsSettings.CurveMode mode, final boolean backup) {
        return new PhysicsSettings.PhysicsBakeRequest(
                new PhysicsSettings.PhysicsBakeTarget("Anim1", "scene-1", "track-1"),
                Optional.of(0),
                Optional.of(3),
                Set.of(),
                Set.of(),
                Optional.of(30.0),
                includeBreath,
                mode,
                backup);
    }

    // ------------------------------------------------------------------
    // Minimal typed fake host matching EditorPhysicsBakeSelectorContract
    // ------------------------------------------------------------------

    public static final class FakeGuid {
        static final AtomicInteger SEQ = new AtomicInteger(1);
        final String value;

        public FakeGuid() {
            this("generated-guid-" + SEQ.getAndIncrement());
        }

        FakeGuid(final String value) {
            this.value = value;
        }

        public String getGuid() {
            return value;
        }
    }

    public static final class FakeId {
        final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String getId() {
            return value;
        }
    }

    public enum FakeRenderType {
        NORMAL
    }

    public static final class FakeNoopCallback {
        public static final FakeNoopCallback INSTANCE = new FakeNoopCallback();
    }

    public static final class FakePhysicsEngine {
        int ticks;

        public FakePhysicsEngine() {}
    }

    public static final class FakePhysicsControllerCompanion {
        public static final FakePhysicsControllerCompanion INSTANCE = new FakePhysicsControllerCompanion();
        static int stepCalls;
        static boolean failOnStep;

        public void step(
                final FakePhysicsEngine engine,
                final FakePhysicsSettingsSet settingsSet,
                final FakeParameterSet paramSet,
                final Object gravity,
                final Object wind,
                final float dt,
                final Object callback,
                final boolean flag,
                final HashMap<?, ?> outputMap,
                final Object viewer) {
            if (failOnStep) {
                throw new IllegalStateException("simulated physics failure");
            }
            stepCalls++;
            engine.ticks++;
            final float drive = paramSet.valueOf("ParamAngleX");
            for (final FakeParameter param : paramSet.parameters) {
                final String id = param.id.value;
                if ("ParamHairFront".equals(id) || "ParamRibbon".equals(id) || "ParamBreath".equals(id)) {
                    param.setValue(drive * 0.5f + engine.ticks * 0.01f);
                }
            }
        }
    }

    public static final class FakeMutableSequenceCompanion {
        public static final FakeMutableSequenceCompanion INSTANCE = new FakeMutableSequenceCompanion();

        public void optimize(final FakeMutableSequence sequence, final Object progress) {
            sequence.optimizeCount++;
            if (sequence.points.size() > 3) {
                final var reduced = new LinkedHashMap<Integer, Double>();
                int count = 0;
                for (final var entry : sequence.points.entrySet()) {
                    if (count < 3) {
                        reduced.put(entry.getKey(), entry.getValue());
                    }
                    count++;
                }
                sequence.points.clear();
                sequence.points.putAll(reduced);
            }
        }
    }

    public static final class FakeMutableSequence {
        final Map<Integer, Double> points = new LinkedHashMap<>();
        int clearCount;
        int optimizeCount;
        int forceUpdateCount;

        public void clear() {
            clearCount++;
            points.clear();
        }

        public double getDoubleValue(final int frame) {
            return points.getOrDefault(frame, (double) frame);
        }

        public void setDoubleValueAuto(final int frame, final double value) {
            points.put(frame, value);
        }

        public Object[] getPoints() {
            return points.keySet().toArray();
        }

        public void forceUpdate() {
            forceUpdateCount++;
        }
    }

    public static final class FakeAttrF {
        final FakeId id;
        final FakeMutableSequence sequence = new FakeMutableSequence();

        FakeAttrF(final String id) {
            this.id = new FakeId(id);
        }

        public FakeId getId() {
            return id;
        }

        public FakeMutableSequence getValueData() {
            return sequence;
        }

        public int[] getKeyFrames() {
            return sequence.points.keySet().stream().mapToInt(Integer::intValue).toArray();
        }

        public void removeValueAuto(final int frame) {
            sequence.points.remove(frame);
        }
    }

    public static final class FakeEffectParameter {
        final Object[] attrs;

        FakeEffectParameter(final Object... attrs) {
            this.attrs = attrs;
        }

        public Object[] getAttrs() {
            return attrs;
        }
    }

    public static final class FakeEffectManager {
        final Object[] effects;

        FakeEffectManager(final Object... effects) {
            this.effects = effects;
        }

        public Object[] getEffects() {
            return effects;
        }
    }

    public static final class FakeTrack {
        final FakeGuid guid;
        final FakeEffectManager effectManager;
        final List<FakeTrack> children;

        FakeTrack(final String guid, final FakeEffectManager effectManager, final List<FakeTrack> children) {
            this.guid = new FakeGuid(guid);
            this.effectManager = effectManager;
            this.children = children;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public List<FakeTrack> getChildren() {
            return children;
        }

        public FakeEffectManager getEffectManager() {
            return effectManager;
        }
    }

    public static final class FakeMovieInfo {
        int startFrame = 0;
        int duration = 10;
        double fps = 30.0;
        boolean loopMotion = false;

        public int getStartFrame() {
            return startFrame;
        }

        public int getDuration() {
            return duration;
        }

        public double getFps() {
            return fps;
        }

        public boolean isLoopMotion() {
            return loopMotion;
        }
    }

    public static final class FakeSceneTime {
        int frame;
        int setFrameCalls;

        public int getFrame() {
            return frame;
        }

        public void setFrame(final int frame) {
            this.frame = frame;
            this.setFrameCalls++;
        }
    }

    public static final class FakeSceneInstance {
        final FakeSceneTime time;

        FakeSceneInstance(final FakeSceneTime time) {
            this.time = time;
        }

        public FakeSceneTime getCurrentTime() {
            return time;
        }
    }

    public static final class FakeSceneSource {
        FakeGuid guid;
        String sceneName;
        final FakeMovieInfo movieInfo;
        final FakeTrack rootTrack;
        final List<FakeSceneInstance> instances;

        FakeSceneSource(
                final String guid,
                final String sceneName,
                final FakeMovieInfo movieInfo,
                final FakeTrack rootTrack,
                final List<FakeSceneInstance> instances) {
            this.guid = new FakeGuid(guid);
            this.sceneName = sceneName;
            this.movieInfo = movieInfo;
            this.rootTrack = rootTrack;
            this.instances = instances;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public void setGuid(final FakeGuid guid) {
            this.guid = guid;
        }

        public String getSceneName() {
            return sceneName;
        }

        public void setSceneName(final String name) {
            this.sceneName = name;
        }

        public FakeMovieInfo getMovieInfo() {
            return movieInfo;
        }

        public FakeTrack getRootTrack() {
            return rootTrack;
        }

        public List<FakeSceneInstance> getSceneInstances() {
            return instances;
        }

        public FakeSceneSource deepCopy(final Object[] ignored) {
            return new FakeSceneSource(guid.value, sceneName, movieInfo, rootTrack, List.of());
        }
    }

    public interface FakeUndoListener {
        void onUndo(Object event);
    }

    @FunctionalInterface
    public interface FakeAction {
        void run();
    }

    public static final class FakeUndo {
        final String label;
        final List<FakeUndoListener> listeners = new ArrayList<>();

        public FakeUndo(final String label, final Object target, final Object extra) {
            this.label = label;
        }

        public FakeUndo(
                final String label,
                final Object target,
                final FakeAction undoFn,
                final FakeAction redoFn,
                final Object extra) {
            this.label = label;
        }

        public void addListener(final FakeUndoListener listener) {
            listeners.add(listener);
        }
    }

    public static final class FakeGroupUndo {
        final List<Object> undos = new ArrayList<>();

        public boolean addEdit(final Object undo, final boolean flag) {
            undos.add(undo);
            return true;
        }
    }

    public static final class FakeEditMode {
        int beginCount;
        int endCount;
        boolean lastCanceled;
        FakeGroupUndo lastEdit;

        public FakeGroupUndo beginEdit(final String label) {
            beginCount++;
            lastEdit = new FakeGroupUndo();
            return lastEdit;
        }

        public void endEdit(final boolean cancel, final Object extra) {
            endCount++;
            lastCanceled = cancel;
        }
    }

    public static final class FakeCompletePack {
        int updateProjectCalls;
        int repaintCalls;

        public void updateProject() {
            updateProjectCalls++;
        }

        public void repaintCanvas(final boolean immediate) {
            repaintCalls++;
        }
    }

    public static final class FakeSceneDoc {
        final FakeSceneSource source;
        final FakeEditMode editMode;
        final FakeCompletePack completePack;
        int updateModifiedCalls;

        FakeSceneDoc(final FakeSceneSource source, final FakeEditMode editMode, final FakeCompletePack completePack) {
            this.source = source;
            this.editMode = editMode;
            this.completePack = completePack;
        }

        public FakeSceneSource getSceneSource() {
            return source;
        }

        public FakeEditMode getCurrentEditMode() {
            return editMode;
        }

        public FakeCompletePack getCompletePack() {
            return completePack;
        }

        public void updateModified() {
            updateModifiedCalls++;
        }
    }

    public static final class FakeAnimation {
        final String name;
        final List<FakeSceneSource> scenes = new ArrayList<>();

        FakeAnimation(final String name, final FakeSceneSource scene) {
            this.name = name;
            this.scenes.add(scene);
        }

        public String getName() {
            return name;
        }

        public List<FakeSceneSource> getScenes() {
            return scenes;
        }
    }

    public static final class FakeAnimationFileContent {
        final FakeAnimation animation;
        final List<FakeSceneDoc> sceneDocs = new ArrayList<>();

        FakeAnimationFileContent(final FakeAnimation animation, final FakeSceneDoc doc) {
            this.animation = animation;
            this.sceneDocs.add(doc);
        }

        public FakeAnimation getAnimation() {
            return animation;
        }

        public List<FakeSceneDoc> getSceneDocs() {
            return sceneDocs;
        }

        public void addScene(final FakeSceneSource scene, final boolean activate) {
            animation.scenes.add(scene);
        }

        public void deleteScene(final FakeSceneDoc doc) {
            sceneDocs.remove(doc);
            animation.scenes.remove(doc.source);
        }
    }

    public static final class FakeProject {
        final List<Object> children;

        FakeProject(final List<Object> children) {
            this.children = children;
        }

        public List<Object> getChildren() {
            return children;
        }
    }

    public static final class FakeModelingDocument {
        final FakeProject project;

        FakeModelingDocument(final FakeProject project) {
            this.project = project;
        }

        public FakeProject getProject() {
            return project;
        }
    }

    public static final class FakeAppCtrl {
        static FakeAppCtrl CURRENT;
        final FakeModelingDocument currentDoc;

        FakeAppCtrl(final FakeModelingDocument currentDoc) {
            this.currentDoc = currentDoc;
        }

        public static FakeAppCtrl getInstance() {
            return CURRENT;
        }

        public FakeModelingDocument getCurrentDocument() {
            return currentDoc;
        }

        public FakeProject getCurrentProject() {
            return currentDoc.getProject();
        }
    }

    public static final class FakeParamSource {
        final FakeGuid guid;
        final float defaultValue;

        FakeParamSource(final String guid, final float defaultValue) {
            this.guid = new FakeGuid(guid);
            this.defaultValue = defaultValue;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public float getDefaultValue() {
            return defaultValue;
        }
    }

    public static final class FakeParameter {
        final FakeId id;
        final FakeParamSource source;
        float value;

        FakeParameter(final String id, final String guid, final float defaultValue) {
            this.id = new FakeId(id);
            this.source = new FakeParamSource(guid, defaultValue);
            this.value = defaultValue;
        }

        public FakeId getId() {
            return id;
        }

        public FakeParamSource getSource() {
            return source;
        }

        public float getValue() {
            return value;
        }

        public void setValue(final float value) {
            this.value = value;
        }
    }

    public static final class FakeParameterSet {
        final List<FakeParameter> parameters;

        FakeParameterSet(final List<FakeParameter> parameters) {
            this.parameters = parameters;
        }

        public List<FakeParameter> getParameters() {
            return parameters;
        }

        float valueOf(final String id) {
            for (final FakeParameter p : parameters) {
                if (id.equals(p.id.value)) {
                    return p.value;
                }
            }
            return 0f;
        }
    }

    public static final class FakeModel {
        final FakeParameterSet paramSet;
        int loadParamsCalls;

        FakeModel(final FakeParameterSet paramSet) {
            this.paramSet = paramSet;
        }

        public FakeParameterSet getParameterSet() {
            return paramSet;
        }

        public HashMap<Object, Object> saveParameters(final HashMap<Object, Object> target) {
            return target;
        }

        public void loadParameters(final HashMap<Object, Object> saved) {
            loadParamsCalls++;
        }
    }

    public static final class FakePhysicsOutput {
        final FakeGuid dest;

        FakePhysicsOutput(final String destGuid) {
            this.dest = new FakeGuid(destGuid);
        }

        public FakeGuid getDestination() {
            return dest;
        }
    }

    public static final class FakePhysicsGroup {
        final FakeId id;
        final String name;
        final boolean enabled;
        final List<FakePhysicsOutput> outputs;

        FakePhysicsGroup(
                final String id, final String name, final boolean enabled, final List<FakePhysicsOutput> outputs) {
            this.id = new FakeId(id);
            this.name = name;
            this.enabled = enabled;
            this.outputs = outputs;
        }

        public FakeId getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public boolean getEnable() {
            return enabled;
        }

        public List<FakePhysicsOutput> getOutputs() {
            return outputs;
        }
    }

    public static final class FakePhysicsSettingsSet {
        final List<FakePhysicsGroup> sources;

        FakePhysicsSettingsSet(final List<FakePhysicsGroup> sources) {
            this.sources = sources;
        }

        public List<FakePhysicsGroup> getSources() {
            return sources;
        }

        public Object getGravity() {
            return new Object();
        }

        public Object getWind() {
            return new Object();
        }

        public float getSettingFps() {
            return 30.0f;
        }
    }

    public static final class FakeModelSource {
        final FakePhysicsSettingsSet physicsSet;
        final FakeModel simModel;

        FakeModelSource(final FakePhysicsSettingsSet physicsSet, final FakeModel simModel) {
            this.physicsSet = physicsSet;
            this.simModel = simModel;
        }

        public FakePhysicsSettingsSet getPhysicsSettingsSourceSet() {
            return physicsSet;
        }

        public FakeModel createModelInstance(final FakeRenderType renderType) {
            return simModel;
        }
    }

    private static final class FakeHost {
        final FakeAttrF angleAttr = new FakeAttrF("live2dParam_ParamAngleX");
        final FakeAttrF hairAttr = new FakeAttrF("live2dParam_ParamHairFront");
        final FakeAttrF ribbonAttr = new FakeAttrF("live2dParam_ParamRibbon");
        final FakeAttrF breathAttr = new FakeAttrF("live2dParam_ParamBreath");
        final FakeMovieInfo movieInfo = new FakeMovieInfo();
        final FakeSceneTime sceneTime = new FakeSceneTime();
        final FakeEditMode editMode = new FakeEditMode();
        final FakeCompletePack completePack = new FakeCompletePack();
        final FakeAnimation animation;
        final FakeModel simModel;
        final FakeModelSource modelSource;
        final Object model = new Object();

        FakeHost() {
            FakePhysicsControllerCompanion.stepCalls = 0;
            FakePhysicsControllerCompanion.failOnStep = false;
            final FakeTrack modelTrack = new FakeTrack(
                    "track-1",
                    new FakeEffectManager(new FakeEffectParameter(angleAttr, hairAttr, ribbonAttr, breathAttr)),
                    List.of());
            final FakeTrack rootTrack = new FakeTrack("root-1", null, List.of(modelTrack));
            final FakeSceneSource scene = new FakeSceneSource(
                    "scene-1", "Scene1", movieInfo, rootTrack, List.of(new FakeSceneInstance(sceneTime)));
            final FakeSceneDoc sceneDoc = new FakeSceneDoc(scene, editMode, completePack);
            this.animation = new FakeAnimation("Anim1", scene);
            final FakeAnimationFileContent animContent = new FakeAnimationFileContent(animation, sceneDoc);
            final FakeModelingDocument modelingDoc = new FakeModelingDocument(new FakeProject(List.of(animContent)));
            FakeAppCtrl.CURRENT = new FakeAppCtrl(modelingDoc);

            final FakeParameterSet paramSet = new FakeParameterSet(List.of(
                    new FakeParameter("ParamAngleX", "pg-angle", 0f),
                    new FakeParameter("ParamHairFront", "pg-hair", 0f),
                    new FakeParameter("ParamRibbon", "pg-ribbon", 0f),
                    new FakeParameter("ParamBreath", "pg-breath", 0.5f)));
            this.simModel = new FakeModel(paramSet);
            final FakePhysicsSettingsSet physicsSet = new FakePhysicsSettingsSet(List.of(
                    new FakePhysicsGroup(
                            "GroupHair",
                            "Hair",
                            true,
                            List.of(new FakePhysicsOutput("pg-hair"), new FakePhysicsOutput("pg-ribbon"))),
                    new FakePhysicsGroup("GroupBreath", "Breath", true, List.of(new FakePhysicsOutput("pg-breath"))),
                    new FakePhysicsGroup(
                            "GroupDisabled", "Disabled", false, List.of(new FakePhysicsOutput("pg-hair")))));
            this.modelSource = new FakeModelSource(physicsSet, simModel);
        }

        VerifiedMemberResolver resolver(final Set<String> capabilities) {
            final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
            // Populate every alias in REQUIRED_ALIASES so authorizesFeature passes cleanly.
            for (final String alias : EditorPhysicsBakeSelectorContract.REQUIRED_ALIASES) {
                selectors.put(alias, clazz("t." + alias, alias, internal(Object.class), 1, 0));
            }
            selectors.put(
                    "cubism.editor-model.app-controller.instance",
                    method(
                            "cubism.editor-model.app-controller.instance",
                            FakeAppCtrl.class,
                            "getInstance",
                            "()L" + internal(FakeAppCtrl.class) + ";",
                            9,
                            0));
            selectors.put(
                    "cubism.editor-model.app-controller.current-document",
                    method(
                            "cubism.editor-model.app-controller.current-document",
                            FakeAppCtrl.class,
                            "getCurrentDocument",
                            "()L" + internal(FakeModelingDocument.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.app-controller.current-project",
                    method(
                            "cubism.editor-model.app-controller.current-project",
                            FakeAppCtrl.class,
                            "getCurrentProject",
                            "()L" + internal(FakeProject.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.project.children",
                    method(
                            "cubism.editor-model.project.children",
                            FakeProject.class,
                            "getChildren",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation-file-content.class",
                    clazz(
                            "t.afc",
                            "cubism.editor-model.animation-file-content.class",
                            internal(FakeAnimationFileContent.class),
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.animation-file-content.animation",
                    method(
                            "cubism.editor-model.animation-file-content.animation",
                            FakeAnimationFileContent.class,
                            "getAnimation",
                            "()L" + internal(FakeAnimation.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation-file-content.scene-docs",
                    method(
                            "cubism.editor-model.animation-file-content.scene-docs",
                            FakeAnimationFileContent.class,
                            "getSceneDocs",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation-file-content.add-scene",
                    method(
                            "cubism.editor-model.animation-file-content.add-scene",
                            FakeAnimationFileContent.class,
                            "addScene",
                            "(L" + internal(FakeSceneSource.class) + ";Z)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation-file-content.delete-scene",
                    method(
                            "cubism.editor-model.animation-file-content.delete-scene",
                            FakeAnimationFileContent.class,
                            "deleteScene",
                            "(L" + internal(FakeSceneDoc.class) + ";)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation.class",
                    clazz("t.anim", "cubism.editor-model.animation.class", internal(FakeAnimation.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.animation.name",
                    method(
                            "cubism.editor-model.animation.name",
                            FakeAnimation.class,
                            "getName",
                            "()Ljava/lang/String;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.animation.scenes",
                    method(
                            "cubism.editor-model.animation.scenes",
                            FakeAnimation.class,
                            "getScenes",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.class",
                    clazz("t.scene", "cubism.editor-model.scene-source.class", internal(FakeSceneSource.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.scene-source.guid",
                    method(
                            "cubism.editor-model.scene-source.guid",
                            FakeSceneSource.class,
                            "getGuid",
                            "()L" + internal(FakeGuid.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.set-guid",
                    method(
                            "cubism.editor-model.scene-source.set-guid",
                            FakeSceneSource.class,
                            "setGuid",
                            "(L" + internal(FakeGuid.class) + ";)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.scene-name",
                    method(
                            "cubism.editor-model.scene-source.scene-name",
                            FakeSceneSource.class,
                            "getSceneName",
                            "()Ljava/lang/String;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.set-scene-name",
                    method(
                            "cubism.editor-model.scene-source.set-scene-name",
                            FakeSceneSource.class,
                            "setSceneName",
                            "(Ljava/lang/String;)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.movie-info",
                    method(
                            "cubism.editor-model.scene-source.movie-info",
                            FakeSceneSource.class,
                            "getMovieInfo",
                            "()L" + internal(FakeMovieInfo.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.root-track",
                    method(
                            "cubism.editor-model.scene-source.root-track",
                            FakeSceneSource.class,
                            "getRootTrack",
                            "()L" + internal(FakeTrack.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.scene-instances",
                    method(
                            "cubism.editor-model.scene-source.scene-instances",
                            FakeSceneSource.class,
                            "getSceneInstances",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-source.deep-copy",
                    method(
                            "cubism.editor-model.scene-source.deep-copy",
                            FakeSceneSource.class,
                            "deepCopy",
                            "([Ljava/lang/Object;)L" + internal(FakeSceneSource.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-guid.create",
                    constructor("cubism.editor-model.scene-guid.create", FakeGuid.class, "()V", 1, 0));
            selectors.put(
                    "cubism.editor-model.scene-document.class",
                    clazz("t.sdoc", "cubism.editor-model.scene-document.class", internal(FakeSceneDoc.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.scene-document.scene-source",
                    method(
                            "cubism.editor-model.scene-document.scene-source",
                            FakeSceneDoc.class,
                            "getSceneSource",
                            "()L" + internal(FakeSceneSource.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-document.current-edit-mode",
                    method(
                            "cubism.editor-model.scene-document.current-edit-mode",
                            FakeSceneDoc.class,
                            "getCurrentEditMode",
                            "()L" + internal(FakeEditMode.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-document.complete-pack",
                    method(
                            "cubism.editor-model.scene-document.complete-pack",
                            FakeSceneDoc.class,
                            "getCompletePack",
                            "()L" + internal(FakeCompletePack.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-document.update-modified",
                    method(
                            "cubism.editor-model.scene-document.update-modified",
                            FakeSceneDoc.class,
                            "updateModified",
                            "()V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-instance.class",
                    clazz("t.si", "cubism.editor-model.scene-instance.class", internal(FakeSceneInstance.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.scene-instance.current-time",
                    method(
                            "cubism.editor-model.scene-instance.current-time",
                            FakeSceneInstance.class,
                            "getCurrentTime",
                            "()L" + internal(FakeSceneTime.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.scene-time.frame",
                    method("cubism.editor-model.scene-time.frame", FakeSceneTime.class, "getFrame", "()I", 1, 8));
            selectors.put(
                    "cubism.editor-model.scene-time.set-frame",
                    method("cubism.editor-model.scene-time.set-frame", FakeSceneTime.class, "setFrame", "(I)V", 1, 8));
            selectors.put(
                    "cubism.editor-model.movie-info.start-frame",
                    method(
                            "cubism.editor-model.movie-info.start-frame",
                            FakeMovieInfo.class,
                            "getStartFrame",
                            "()I",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.movie-info.duration",
                    method("cubism.editor-model.movie-info.duration", FakeMovieInfo.class, "getDuration", "()I", 1, 8));
            selectors.put(
                    "cubism.editor-model.movie-info.fps",
                    method("cubism.editor-model.movie-info.fps", FakeMovieInfo.class, "getFps", "()D", 1, 8));
            selectors.put(
                    "cubism.editor-model.movie-info.loop-motion",
                    method(
                            "cubism.editor-model.movie-info.loop-motion",
                            FakeMovieInfo.class,
                            "isLoopMotion",
                            "()Z",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.track-group.class",
                    clazz("t.tg", "cubism.editor-model.track-group.class", internal(FakeTrack.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.track-group.children",
                    method(
                            "cubism.editor-model.track-group.children",
                            FakeTrack.class,
                            "getChildren",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.track-source.guid",
                    method(
                            "cubism.editor-model.track-source.guid",
                            FakeTrack.class,
                            "getGuid",
                            "()L" + internal(FakeGuid.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.track-source.effect-manager",
                    method(
                            "cubism.editor-model.track-source.effect-manager",
                            FakeTrack.class,
                            "getEffectManager",
                            "()L" + internal(FakeEffectManager.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.effect-manager.effects",
                    method(
                            "cubism.editor-model.effect-manager.effects",
                            FakeEffectManager.class,
                            "getEffects",
                            "()[Ljava/lang/Object;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.effect-parameter.class",
                    clazz(
                            "t.ep",
                            "cubism.editor-model.effect-parameter.class",
                            internal(FakeEffectParameter.class),
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.effect.attrs",
                    method(
                            "cubism.editor-model.effect.attrs",
                            FakeEffectParameter.class,
                            "getAttrs",
                            "()[Ljava/lang/Object;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.attr-f.class",
                    clazz("t.af", "cubism.editor-model.attr-f.class", internal(FakeAttrF.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.attr.id",
                    method(
                            "cubism.editor-model.attr.id",
                            FakeAttrF.class,
                            "getId",
                            "()L" + internal(FakeId.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.attr-f.value-data",
                    method(
                            "cubism.editor-model.attr-f.value-data",
                            FakeAttrF.class,
                            "getValueData",
                            "()L" + internal(FakeMutableSequence.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.attr.key-frames",
                    method("cubism.editor-model.attr.key-frames", FakeAttrF.class, "getKeyFrames", "()[I", 1, 8));
            selectors.put(
                    "cubism.editor-model.attr.remove-value-auto",
                    method(
                            "cubism.editor-model.attr.remove-value-auto",
                            FakeAttrF.class,
                            "removeValueAuto",
                            "(I)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.class",
                    clazz(
                            "t.ms",
                            "cubism.editor-model.mutable-sequence.class",
                            internal(FakeMutableSequence.class),
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.companion",
                    field(
                            "cubism.editor-model.mutable-sequence.companion",
                            FakeMutableSequenceCompanion.class,
                            "INSTANCE",
                            "L" + internal(FakeMutableSequenceCompanion.class) + ";",
                            25,
                            0));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.optimize-curve",
                    method(
                            "cubism.editor-model.mutable-sequence.optimize-curve",
                            FakeMutableSequenceCompanion.class,
                            "optimize",
                            "(L" + internal(FakeMutableSequence.class) + ";Ljava/lang/Object;)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.clear",
                    method(
                            "cubism.editor-model.mutable-sequence.clear",
                            FakeMutableSequence.class,
                            "clear",
                            "()V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.double-value",
                    method(
                            "cubism.editor-model.mutable-sequence.double-value",
                            FakeMutableSequence.class,
                            "getDoubleValue",
                            "(I)D",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.set-double-value-auto",
                    method(
                            "cubism.editor-model.mutable-sequence.set-double-value-auto",
                            FakeMutableSequence.class,
                            "setDoubleValueAuto",
                            "(ID)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.points",
                    method(
                            "cubism.editor-model.mutable-sequence.points",
                            FakeMutableSequence.class,
                            "getPoints",
                            "()[Ljava/lang/Object;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.mutable-sequence.force-update",
                    method(
                            "cubism.editor-model.mutable-sequence.force-update",
                            FakeMutableSequence.class,
                            "forceUpdate",
                            "()V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.edit-mode-base.begin",
                    method(
                            "cubism.editor-model.edit-mode-base.begin",
                            FakeEditMode.class,
                            "beginEdit",
                            "(Ljava/lang/String;)L" + internal(FakeGroupUndo.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.edit-mode-base.end",
                    method(
                            "cubism.editor-model.edit-mode-base.end",
                            FakeEditMode.class,
                            "endEdit",
                            "(ZLjava/lang/Object;)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.simple-undo.create",
                    constructor(
                            "cubism.editor-model.simple-undo.create",
                            FakeUndo.class,
                            "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.lambda-undo.create",
                    constructor(
                            "cubism.editor-model.lambda-undo.create",
                            FakeUndo.class,
                            "(Ljava/lang/String;Ljava/lang/Object;L"
                                    + internal(FakeAction.class)
                                    + ";L"
                                    + internal(FakeAction.class)
                                    + ";Ljava/lang/Object;)V",
                            1,
                            0));
            selectors.put(
                    "cubism.editor-model.undo.add",
                    method(
                            "cubism.editor-model.undo.add",
                            FakeGroupUndo.class,
                            "addEdit",
                            "(Ljava/lang/Object;Z)Z",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.undo.add-listener",
                    method(
                            "cubism.editor-model.undo.add-listener",
                            FakeUndo.class,
                            "addListener",
                            "(L" + internal(FakeUndoListener.class) + ";)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.undo-listener.class",
                    clazz("t.ul", "cubism.editor-model.undo-listener.class", internal(FakeUndoListener.class), 1, 0));
            selectors.put(
                    "cubism.editor-model.complete-pack.update-project",
                    method(
                            "cubism.editor-model.complete-pack.update-project",
                            FakeCompletePack.class,
                            "updateProject",
                            "()V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.complete-pack.repaint-canvas",
                    method(
                            "cubism.editor-model.complete-pack.repaint-canvas",
                            FakeCompletePack.class,
                            "repaintCanvas",
                            "(Z)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.model-source.create-model-instance",
                    method(
                            "cubism.editor-model.model-source.create-model-instance",
                            FakeModelSource.class,
                            "createModelInstance",
                            "(L" + internal(FakeRenderType.class) + ";)L" + internal(FakeModel.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.render-type.normal",
                    field(
                            "cubism.editor-model.render-type.normal",
                            FakeRenderType.class,
                            "NORMAL",
                            "L" + internal(FakeRenderType.class) + ";",
                            25,
                            0));
            selectors.put(
                    "cubism.editor-model.model.save-parameters",
                    method(
                            "cubism.editor-model.model.save-parameters",
                            FakeModel.class,
                            "saveParameters",
                            "(Ljava/util/HashMap;)Ljava/util/HashMap;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.model.load-parameters",
                    method(
                            "cubism.editor-model.model.load-parameters",
                            FakeModel.class,
                            "loadParameters",
                            "(Ljava/util/HashMap;)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.model.parameter-set",
                    method(
                            "cubism.editor-model.model.parameter-set",
                            FakeModel.class,
                            "getParameterSet",
                            "()L" + internal(FakeParameterSet.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.parameter-set.parameters",
                    method(
                            "cubism.editor-model.parameter-set.parameters",
                            FakeParameterSet.class,
                            "getParameters",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.parameter.id",
                    method(
                            "cubism.editor-model.parameter.id",
                            FakeParameter.class,
                            "getId",
                            "()L" + internal(FakeId.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.parameter.value",
                    method("cubism.editor-model.parameter.value", FakeParameter.class, "getValue", "()F", 1, 8));
            selectors.put(
                    "cubism.editor-model.parameter.set-value",
                    method("cubism.editor-model.parameter.set-value", FakeParameter.class, "setValue", "(F)V", 1, 8));
            selectors.put(
                    "cubism.editor-model.parameter.source",
                    method(
                            "cubism.editor-model.parameter.source",
                            FakeParameter.class,
                            "getSource",
                            "()L" + internal(FakeParamSource.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.parameter-source.default",
                    method(
                            "cubism.editor-model.parameter-source.default",
                            FakeParamSource.class,
                            "getDefaultValue",
                            "()F",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.parameter-source.guid",
                    method(
                            "cubism.editor-model.parameter-source.guid",
                            FakeParamSource.class,
                            "getGuid",
                            "()L" + internal(FakeGuid.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.model-source.physics-settings-source-set",
                    method(
                            "cubism.editor-model.model-source.physics-settings-source-set",
                            FakeModelSource.class,
                            "getPhysicsSettingsSourceSet",
                            "()L" + internal(FakePhysicsSettingsSet.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source-set.sources",
                    method(
                            "cubism.editor-model.physics-settings-source-set.sources",
                            FakePhysicsSettingsSet.class,
                            "getSources",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source-set.gravity",
                    method(
                            "cubism.editor-model.physics-settings-source-set.gravity",
                            FakePhysicsSettingsSet.class,
                            "getGravity",
                            "()Ljava/lang/Object;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source-set.wind",
                    method(
                            "cubism.editor-model.physics-settings-source-set.wind",
                            FakePhysicsSettingsSet.class,
                            "getWind",
                            "()Ljava/lang/Object;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source-set.setting-fps",
                    method(
                            "cubism.editor-model.physics-settings-source-set.setting-fps",
                            FakePhysicsSettingsSet.class,
                            "getSettingFps",
                            "()F",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source.id",
                    method(
                            "cubism.editor-model.physics-settings-source.id",
                            FakePhysicsGroup.class,
                            "getId",
                            "()L" + internal(FakeId.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source.name",
                    method(
                            "cubism.editor-model.physics-settings-source.name",
                            FakePhysicsGroup.class,
                            "getName",
                            "()Ljava/lang/String;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source.enable",
                    method(
                            "cubism.editor-model.physics-settings-source.enable",
                            FakePhysicsGroup.class,
                            "getEnable",
                            "()Z",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-settings-source.outputs",
                    method(
                            "cubism.editor-model.physics-settings-source.outputs",
                            FakePhysicsGroup.class,
                            "getOutputs",
                            "()Ljava/util/List;",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-output.destination",
                    method(
                            "cubism.editor-model.physics-output.destination",
                            FakePhysicsOutput.class,
                            "getDestination",
                            "()L" + internal(FakeGuid.class) + ";",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-controller.companion",
                    field(
                            "cubism.editor-model.physics-controller.companion",
                            FakePhysicsControllerCompanion.class,
                            "INSTANCE",
                            "L" + internal(FakePhysicsControllerCompanion.class) + ";",
                            25,
                            0));
            selectors.put(
                    "cubism.editor-model.physics-controller.step",
                    method(
                            "cubism.editor-model.physics-controller.step",
                            FakePhysicsControllerCompanion.class,
                            "step",
                            "(L"
                                    + internal(FakePhysicsEngine.class)
                                    + ";L"
                                    + internal(FakePhysicsSettingsSet.class)
                                    + ";L"
                                    + internal(FakeParameterSet.class)
                                    + ";Ljava/lang/Object;Ljava/lang/Object;FLjava/lang/Object;ZLjava/util/HashMap;Ljava/lang/Object;)V",
                            1,
                            8));
            selectors.put(
                    "cubism.editor-model.physics-engine.create",
                    constructor("cubism.editor-model.physics-engine.create", FakePhysicsEngine.class, "()V", 1, 0));
            selectors.put(
                    "cubism.editor-model.physics-bake.noop-callback",
                    field(
                            "cubism.editor-model.physics-bake.noop-callback",
                            FakeNoopCallback.class,
                            "INSTANCE",
                            "L" + internal(FakeNoopCallback.class) + ";",
                            25,
                            0));
            selectors.put(
                    "cubism.editor-model.id.value",
                    method("cubism.editor-model.id.value", FakeId.class, "getId", "()Ljava/lang/String;", 1, 8));
            selectors.put(
                    "cubism.editor-model.guid.value",
                    method("cubism.editor-model.guid.value", FakeGuid.class, "getGuid", "()Ljava/lang/String;", 1, 8));

            return TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorPhysicsBakeSelectorContract.ADAPTER_SLICE_ID,
                    capabilities,
                    List.copyOf(selectors.values()),
                    FakeHost.class.getClassLoader());
        }
    }

    private static StaticSelector clazz(
            final String mappingId,
            final String alias,
            final String ownerInternalName,
            final int required,
            final int forbidden) {
        return new StaticSelector(
                mappingId, alias, StaticSelector.Kind.CLASS, ownerInternalName, "", "", required, forbidden);
    }

    private static StaticSelector method(
            final String alias,
            final Class<?> owner,
            final String name,
            final String descriptor,
            final int required,
            final int forbidden) {
        return new StaticSelector(
                "t." + alias,
                alias,
                StaticSelector.Kind.METHOD,
                internal(owner),
                name,
                descriptor,
                required,
                forbidden);
    }

    private static StaticSelector field(
            final String alias,
            final Class<?> owner,
            final String name,
            final String descriptor,
            final int required,
            final int forbidden) {
        return new StaticSelector(
                "t." + alias, alias, StaticSelector.Kind.FIELD, internal(owner), name, descriptor, required, forbidden);
    }

    private static StaticSelector constructor(
            final String alias,
            final Class<?> owner,
            final String descriptor,
            final int required,
            final int forbidden) {
        return new StaticSelector(
                "t." + alias,
                alias,
                StaticSelector.Kind.CONSTRUCTOR,
                internal(owner),
                "<init>",
                descriptor,
                required,
                forbidden);
    }
}
