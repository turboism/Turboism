package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures.Id;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Shared native document, physics, and animation graph for editor access contracts. */
public final class EditorDocumentTestFixtures {
    private EditorDocumentTestFixtures() {}

    public static final class Fixture {
        public final Document document = new Document();
    }

    public static final class Host {
        static final Host INSTANCE = new Host();
        static Document document;
        static Project project;

        public static void setDocument(final Document doc) {
            document = doc;
        }

        public static Host instance() {
            return INSTANCE;
        }

        public Document currentDocument() {
            return document;
        }

        public Project currentProject() {
            if (project == null || project.document != document) {
                project = new Project(document);
            }
            return project;
        }
    }

    public static final class Project {
        final Document document;
        final AnimationFileContent animation;
        final AnimationFileContent decoy;

        Project(final Document document) {
            this.document = document;
            this.animation =
                    new AnimationFileContent(new ModelSource("model-a-reloaded"), document.file(), "Animation A");
            this.decoy = new AnimationFileContent(
                    new ModelSource("model-b"), new java.io.File("probe-model-b.cmo3"), "Decoy Animation");
        }

        public List<Object> children() {
            return List.of(document, animation, decoy);
        }

        public AnimationFileContent animation() {
            return animation;
        }
    }

    public static final class Document {
        final ModelSource source = new ModelSource();
        final UndoManager undoManager = new UndoManager();
        final java.io.File file = new java.io.File("probe-model-a.cmo3");

        public ModelSource modelSource() {
            return source;
        }

        public UndoManager undoManager() {
            return undoManager;
        }

        public java.io.File file() {
            return file;
        }
    }

    public static class HistoryEntry {
        final String name;

        HistoryEntry(final String name) {
            this.name = name;
        }

        public String presentationName() {
            return name;
        }

        public boolean significant() {
            return true;
        }
    }

    public static final class UndoManager {
        final List<HistoryEntry> entries = new ArrayList<>();
        int position;

        public List<HistoryEntry> entries() {
            return entries;
        }

        public int position() {
            return position;
        }

        public boolean canUndo() {
            return position > 0;
        }

        public boolean canRedo() {
            return position < entries.size();
        }
    }

    public static final class ModelSource {
        final WarpSource warp = new WarpSource();
        final ParameterHolder parameter = new ParameterHolder();
        final PhysicsSettingsSourceSet physics = new PhysicsSettingsSourceSet();
        final Id guid;

        ModelSource() {
            this("model-a");
        }

        ModelSource(final String guid) {
            this.guid = new Id(guid);
        }

        public String sourceType() {
            return "model-source";
        }

        public Id guid() {
            return guid;
        }

        final Model instance = new Model();

        public Model currentInstance() {
            return instance;
        }

        public List<WarpSource> allDeformers() {
            return List.of(warp);
        }

        public List<ParameterHolder> allParameters() {
            return List.of(parameter);
        }

        public PhysicsSettingsSourceSet physicsSettingsSourceSet() {
            return physics;
        }
    }

    public static final class Model {
        final ParameterSet parameterSet = new ParameterSet();

        public ParameterSet parameterSet() {
            return parameterSet;
        }
    }

    public static final class ParameterSet {
        final ParameterHolder parameter = new ParameterHolder();

        public List<ParameterHolder> parameters() {
            return List.of(parameter);
        }
    }

    public static class ObjectSource {
        final Id id = new Id("source");
        final List<Object> extensions = new ArrayList<>();

        public Id id() {
            return id;
        }

        public List<Object> extensions() {
            return extensions;
        }
    }

    public static final class WarpSource extends ObjectSource {
        final AutoYureConfigExtension autoYure = new AutoYureConfigExtension();
        final Id warpId = new Id("WarpFace");

        WarpSource() {
            extensions.add(autoYure);
        }

        @Override
        public Id id() {
            return warpId;
        }
    }

    public static final class AutoYureConfigExtension {
        final Map<Id, AutoYureConfig> configs = new LinkedHashMap<>();

        AutoYureConfigExtension() {
            configs.put(new Id("guid:ParamAngleX"), new AutoYureConfig());
        }

        public Map<Id, AutoYureConfig> paramToConfigMap() {
            return configs;
        }
    }

    public static final class AutoYureConfig {
        public YureDeformConfig left() {
            return new YureDeformConfig(10.0F, 20.0F, 1.5F, 1.0);
        }

        public YureDeformConfig right() {
            return new YureDeformConfig(30.0F, 40.0F, 2.5F, 2.0);
        }

        public boolean syncLeftRight() {
            return true;
        }

        public YureRootDirection rootDirection() {
            return YureRootDirection.TOP;
        }

        public boolean isFlip() {
            return true;
        }
    }

    public enum YureRootDirection {
        TOP,
        RIGHT,
        BOTTOM,
        LEFT
    }

    public static final class YureDeformConfig {
        final float scalePercentX;
        final float scalePercentY;
        final float expandScale;
        final double decayLevel;

        YureDeformConfig(final float x, final float y, final float expand, final double decay) {
            this.scalePercentX = x;
            this.scalePercentY = y;
            this.expandScale = expand;
            this.decayLevel = decay;
        }

        public float scalePercentX() {
            return scalePercentX;
        }

        public float scalePercentY() {
            return scalePercentY;
        }

        public float expandScale() {
            return expandScale;
        }

        public double decayLevel() {
            return decayLevel;
        }
    }

    public static final class ParameterSource {
        final Id guid = new Id("guid:ParamAngleX");

        public Id guid() {
            return guid;
        }
    }

    public static final class ParameterHolder {
        final ParameterSource parameterSource = new ParameterSource();
        float value = 7.5F;

        public String parameterType() {
            return "parameter";
        }

        public ParameterSource source() {
            return parameterSource;
        }

        public Id id() {
            return new Id("ParamAngleX");
        }

        public float value() {
            return value;
        }
    }

    public static final class PhysicsSettingsSourceSet {
        public GVector2 gravity() {
            return new GVector2(0.0F, -1.0F);
        }

        public GVector2 wind() {
            return new GVector2(0.5F, 0.0F);
        }

        public Integer settingFps() {
            return 60;
        }

        public List<PhysicsSettingsSourceDoc> sources() {
            return List.of(new PhysicsSettingsSourceDoc());
        }
    }

    public static final class GVector2 {
        final float x;
        final float y;

        public GVector2(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float x() {
            return x;
        }

        public float y() {
            return y;
        }
    }

    public static final class PhysicsSettingsSourceDoc {
        public Id id() {
            return new Id("PhysicsA");
        }

        public String name() {
            return "Physics A";
        }

        public float totalAngle() {
            return 90.0F;
        }

        public List<Object> inputs() {
            return List.of(new Object(), new Object());
        }

        public List<Object> outputs() {
            return List.of(new Object());
        }

        public List<Object> vertices() {
            return List.of(
                    new Object(),
                    new Object(),
                    new Object(),
                    new Object(),
                    new Object(),
                    new Object(),
                    new Object(),
                    new Object());
        }
    }

    public static final class AnimationFileContent {
        final Animation animation;
        final List<SceneDocument> sceneDocs = new ArrayList<>();
        SceneDocument currentSceneDoc;

        AnimationFileContent(final ModelSource linked, final java.io.File linkedFile, final String name) {
            this.animation = new Animation(linked, linkedFile, name);
            for (SceneSource scene : animation.scenes()) {
                sceneDocs.add(new SceneDocument(scene, animation));
            }
            currentSceneDoc = sceneDocs.get(0);
        }

        public Animation animation() {
            return animation;
        }

        public List<SceneDocument> sceneDocs() {
            return sceneDocs;
        }

        public SceneDocument currentSceneDoc() {
            return currentSceneDoc;
        }

        public void setCurrentSceneDoc(final SceneDocument doc) {
            currentSceneDoc = doc;
        }

        public SceneDocument addScene(final SceneSource scene, final boolean activate) {
            if (!animation.scenes.contains(scene)) {
                animation.scenes.add(scene);
            }
            final SceneDocument doc = new SceneDocument(scene, animation);
            sceneDocs.add(doc);
            if (activate) {
                currentSceneDoc = doc;
                animation.setCurrentScene(scene);
            }
            return doc;
        }

        public void deleteScene(final SceneDocument doc) {
            sceneDocs.remove(doc);
            animation.scenes.remove(doc.sceneSource);
            if (currentSceneDoc == doc || animation.currentScene == doc.sceneSource) {
                currentSceneDoc = sceneDocs.isEmpty() ? null : sceneDocs.get(0);
                animation.setCurrentScene(currentSceneDoc == null ? null : currentSceneDoc.sceneSource);
            }
        }
    }

    public static final class SceneDocument {
        final SceneSource sceneSource;
        final Animation animation;
        final SceneEditMode editMode = new SceneEditMode();
        final CompletePack completePack = new CompletePack();
        final List<ViewContext> viewContexts = List.of(new ViewContext());
        boolean modified;

        SceneDocument(final SceneSource sceneSource, final Animation animation) {
            this.sceneSource = sceneSource;
            this.animation = animation;
        }

        public Animation animation() {
            return animation;
        }

        public List<ViewContext> viewContexts() {
            return viewContexts;
        }

        public SceneSource sceneSource() {
            return sceneSource;
        }

        public SceneEditMode currentEditMode() {
            return editMode;
        }

        public CompletePack completePack() {
            return completePack;
        }

        public void updateModified() {
            modified = true;
        }

        public int getWidth() {
            return sceneSource.canvasPixelWidth;
        }

        public int getHeight() {
            return sceneSource.canvasPixelHeight;
        }

        public void setWidth(final int width) {
            sceneSource.canvasPixelWidth = width;
        }

        public void setHeight(final int height) {
            sceneSource.canvasPixelHeight = height;
        }

        public MovieInfo movieInfo() {
            return sceneSource.movieInfo();
        }
    }

    public static class EditModeBase {
        GroupUndo current;
        GroupUndo lastCommitted;
        int began;
        int ended;
        boolean lastCancelled;

        public GroupUndo begin(final String name) {
            began++;
            current = new GroupUndo();
            return current;
        }

        public boolean end(final boolean cancelled, final Object fn) {
            ended++;
            lastCancelled = cancelled;
            if (cancelled && current != null) {
                current.undo();
            } else if (!cancelled) {
                lastCommitted = current;
            }
            current = null;
            return true;
        }

        public void undoLastCommitted() {
            if (lastCommitted != null) {
                lastCommitted.undo();
            }
        }
    }

    public static final class SceneEditMode extends EditModeBase {}

    public static final class CompletePack {
        int projectUpdates;
        int repaints;

        public void updateProject() {
            projectUpdates++;
        }

        public void repaint(final boolean all) {
            repaints++;
        }
    }

    public interface Listener {
        void changed(Object event);
    }

    public static class Undo {
        final List<Listener> listeners = new ArrayList<>();

        public boolean addListener(final Listener listener) {
            return listeners.add(listener);
        }

        public void undo() {}

        public void redo() {}
    }

    public static final class GroupUndo extends Undo {
        final List<Undo> edits = new ArrayList<>();

        public boolean add(final Undo undo, final boolean unused) {
            return edits.add(undo);
        }

        @Override
        public void undo() {
            for (int index = edits.size() - 1; index >= 0; index--) {
                edits.get(index).undo();
            }
        }

        @Override
        public void redo() {
            for (Undo edit : edits) {
                edit.redo();
            }
        }
    }

    public interface UndoAction {
        Object invoke(Object target);
    }

    public static final class LambdaUndo extends Undo {
        final String label;
        final Object target;
        final UndoAction undoAction;
        final UndoAction redoAction;

        public LambdaUndo(
                final String label,
                final Object target,
                final UndoAction undoAction,
                final UndoAction redoAction,
                final Object unused) {
            this.label = label;
            this.target = target;
            this.undoAction = undoAction;
            this.redoAction = redoAction;
        }

        @Override
        public void undo() {
            undoAction.invoke(target);
        }

        public void redo() {
            redoAction.invoke(target);
        }
    }

    public static final class SimpleUndo extends Undo {
        final Object target;
        final Object snapshot;
        Object afterSnapshot;

        public SimpleUndo(final String label, final Object target, final Object copier) {
            this.target = target;
            // Mirrors the real SimpleUndo: list targets are not restorable —
            // the host prints a warning telling callers to use ListUndo.
            if (target instanceof Attr attribute) {
                this.snapshot = attribute.snapshot();
            } else if (target instanceof SceneSource scene) {
                this.snapshot = scene.snapshotBasic();
            } else if (target instanceof MovieInfo info) {
                this.snapshot = info.snapshot();
            } else if (target instanceof TrackSource track) {
                this.snapshot = track.snapshot();
            } else if (target instanceof Effect effect) {
                this.snapshot = effect.snapshotAttrs();
            } else {
                this.snapshot = null;
            }
        }

        @Override
        public void undo() {
            if (target instanceof Attr attribute) {
                this.afterSnapshot = attribute.snapshot();
                attribute.restore(snapshot);
            } else if (target instanceof SceneSource scene) {
                this.afterSnapshot = scene.snapshotBasic();
                scene.restoreBasic(snapshot);
            } else if (target instanceof MovieInfo info) {
                this.afterSnapshot = info.snapshot();
                info.restore(snapshot);
            } else if (target instanceof TrackSource track) {
                this.afterSnapshot = track.snapshot();
                track.restore(snapshot);
            } else if (target instanceof Effect effect) {
                this.afterSnapshot = effect.snapshotAttrs();
                effect.restoreAttrs(snapshot);
            }
        }

        @Override
        public void redo() {
            if (afterSnapshot == null) {
                return;
            }
            if (target instanceof Attr attribute) {
                attribute.restore(afterSnapshot);
            } else if (target instanceof SceneSource scene) {
                scene.restoreBasic(afterSnapshot);
            } else if (target instanceof MovieInfo info) {
                info.restore(afterSnapshot);
            } else if (target instanceof TrackSource track) {
                track.restore(afterSnapshot);
            } else if (target instanceof Effect effect) {
                effect.restoreAttrs(afterSnapshot);
            }
        }
    }

    /**
     * Mirrors the real {@code SceneHandler.a(label)}: wraps a
     * {@code SceneSourceBasicData_forUndo} DTO inside a SimpleUndo so scene
     * name/curve-type edits roll back through the scene's own fields.
     */
    public static final class SceneHandler {
        final SceneSource scene;

        public SceneHandler(final SceneSource scene) {
            this.scene = scene;
        }

        public Undo a(final String label) {
            return new SceneBasicDataUndo(scene);
        }
    }

    static final class SceneBasicDataUndo extends Undo {
        final SceneSource scene;
        final Object snapshot;
        Object afterSnapshot;

        SceneBasicDataUndo(final SceneSource scene) {
            this.scene = scene;
            this.snapshot = scene.snapshotBasic();
        }

        @Override
        public void undo() {
            this.afterSnapshot = scene.snapshotBasic();
            scene.restoreBasic(snapshot);
            for (final Listener listener : listeners) {
                listener.changed(this);
            }
        }

        @Override
        public void redo() {
            if (afterSnapshot != null) {
                scene.restoreBasic(afterSnapshot);
                for (final Listener listener : listeners) {
                    listener.changed(this);
                }
            }
        }
    }

    public enum HostAnimTargetVersion {
        UNSELECTED,
        FOR_MOVIE,
        FOR_UNITY_SDK,
        FOR_SDK,
        FOR_AE_PLUGIN
    }

    public enum HostFrameIndexType {
        ZERO_INDEX,
        ONE_INDEX
    }

    public static final class HostColor {
        private final int r;
        private final int g;
        private final int b;
        private final int a;

        public HostColor(final float r, final float g, final float b, final float a) {
            this.r = Math.round(r * 255.0F);
            this.g = Math.round(g * 255.0F);
            this.b = Math.round(b * 255.0F);
            this.a = Math.round(a * 255.0F);
        }

        public float getRed() {
            return r / 255.0F;
        }

        public float getGreen() {
            return g / 255.0F;
        }

        public float getBlue() {
            return b / 255.0F;
        }

        public float getAlpha() {
            return a / 255.0F;
        }
    }

    public static final class Animation {
        final String name;
        final List<SceneSource> scenes;
        SceneSource currentScene;
        HostAnimTargetVersion targetVersion = HostAnimTargetVersion.FOR_SDK;
        boolean smoothCurveLegacyMode;

        Animation(final ModelSource linked, final java.io.File linkedFile, final String name) {
            this.name = name;
            this.scenes = new ArrayList<>(List.of(sceneOne(linked, linkedFile), sceneTwo()));
            this.currentScene = scenes.get(1);
        }

        public String name() {
            return name;
        }

        public List<SceneSource> scenes() {
            return List.copyOf(scenes);
        }

        public List<SceneSource> rawScenes() {
            return scenes;
        }

        public SceneSource currentScene() {
            return currentScene;
        }

        public void setCurrentScene(final SceneSource scene) {
            currentScene = scene;
        }

        public HostAnimTargetVersion targetVersion() {
            return targetVersion;
        }

        public void setTargetVersion(final HostAnimTargetVersion targetVersion) {
            this.targetVersion = targetVersion;
        }

        public boolean isSmoothCurveLegacyMode() {
            return smoothCurveLegacyMode;
        }

        public void setSmoothCurveLegacyMode(final boolean smoothCurveLegacyMode) {
            this.smoothCurveLegacyMode = smoothCurveLegacyMode;
        }

        static SceneSource sceneOne(final ModelSource linked, final java.io.File linkedFile) {
            final MutableSequence sequence = new MutableSequence(
                    Map.of(0, CurveType.LINEAR, 30, CurveType.BEZIER, 60, CurveType.STEP),
                    Map.of(30, new BezierPt(new CtrlPt(24.5F, 0.4, false), new CtrlPt(36.0F, 0.6, true))));
            final ModelTrack modelTrack = new ModelTrack(
                    "track-model",
                    "Model A",
                    new int[] {0, 60, 120},
                    linked,
                    linkedFile,
                    new EffectManager(
                            new ParamEffect(
                                    "effect-param",
                                    "Live2D Parameters",
                                    new AttrF(
                                            "live2dParam_ParamAngleX",
                                            "Angle X",
                                            "attr-guid-1",
                                            new int[] {0, 30, 60},
                                            Map.of(0, 0.0, 30, 0.5, 60, 1.0),
                                            sequence)),
                            new Effect(
                                    "effect-visual",
                                    "Placement",
                                    new AttrI(
                                            "frameStep",
                                            "Frame Step",
                                            "attr-guid-2",
                                            new int[] {0, 120},
                                            Map.of(0, 0, 120, 2))),
                            new EyeBlinkEffect(
                                    "effect-eyeblink",
                                    "EyeBlink",
                                    List.of(new Id("live2dParam_ParamEyeLOpen")),
                                    false,
                                    false),
                            new LipSyncEffect(
                                    "effect-lipsync",
                                    "LipSync",
                                    List.of(new Id("live2dParam_ParamMouthOpenY")),
                                    null,
                                    false,
                                    true),
                            new FormEditEffect("effect-formedit", "FormEdit", true, false, false)));
            final GroupTrack subGroup = new GroupTrack(
                    "track-group",
                    "Nested",
                    new ImageTrack(
                            "track-image",
                            "Sprite",
                            new int[] {0, 120},
                            new EffectManager(new Effect(
                                    "effect-layout",
                                    "Layout",
                                    new AttrPt(
                                            "position",
                                            "Position",
                                            "attr-guid-3",
                                            new int[] {0, 120},
                                            Map.of(0, new GVector2(0.0F, 0.0F), 120, new GVector2(10.0F, 5.0F)))))));
            return new SceneSource(
                    "Scene 1",
                    "scene-guid-1",
                    "intro",
                    new LinkedHashMap<>(Map.of(0, "start", 60, "peak")),
                    new MovieInfo(0, 120, 30.0, 1920, 1080, true, 10, 100),
                    new GroupTrack(
                            "track-root",
                            "Root",
                            modelTrack,
                            subGroup,
                            new SceneTrack("track-scene", "Scene Ref", "scene-guid-2"),
                            new SoundTrack("track-sound", "Voice", new int[] {10, 40})));
        }

        static SceneSource sceneTwo() {
            return new SceneSource(
                    "Scene 2",
                    "scene-guid-2",
                    "",
                    new LinkedHashMap<>(),
                    new MovieInfo(0, 60, 24.0, 800, 600, false, 0, 60),
                    new GroupTrack(
                            "track-root-2",
                            "Root",
                            new TextTrack(
                                    "track-text",
                                    "Caption",
                                    new int[] {0, 60},
                                    new EffectManager(new ParamEffect(
                                            "effect-param-2",
                                            "Live2D Parameters",
                                            new AttrF(
                                                    "live2dParam_ParamAngleY",
                                                    "Angle Y",
                                                    "attr-guid-4",
                                                    new int[] {10, 50},
                                                    Map.of(10, 1.0, 50, 2.0),
                                                    new MutableSequence(
                                                            Map.of(10, CurveType.SMOOTH, 50, CurveType.SMOOTH),
                                                            Map.of())))))));
        }
    }

    public static final class SceneGuid extends Id {
        private static int counter = 100;

        public SceneGuid() {
            super("scene-guid-gen-" + (++counter));
        }
    }

    public static final class TrackGuid extends Id {
        private static int counter = 100;

        public TrackGuid() {
            super("track-guid-gen-" + (++counter));
        }

        public TrackGuid(final java.util.UUID value) {
            super(value.toString());
        }
    }

    public static class SceneSource {
        String sceneName;
        Id guid;
        String tag;
        HashMap<Integer, String> marker;
        final MovieInfo movieInfo;
        final GroupTrack rootTrack;
        final SceneInstance sceneInstance;
        CurveType defaultCurveType = CurveType.LINEAR;
        CurveType defaultPartCurveType = CurveType.LINEAR;
        boolean lockMarker;
        boolean freezeMode;
        int freezePos;
        boolean fixAspect;
        boolean exportMotionFile = true;
        boolean loopMotionEditAssist;
        HostAnimTargetVersion targetVersion = HostAnimTargetVersion.FOR_SDK;

        public SceneSource(final Animation animation, final String sceneName) {
            this(
                    sceneName,
                    new SceneGuid().value(),
                    null,
                    new LinkedHashMap<>(),
                    new MovieInfo(0, 60, 30.0, 800, 600, false, 0, 60),
                    new GroupTrack("track-root-" + sceneName, "Root"));
        }

        SceneSource(final String sceneName) {
            this(
                    sceneName,
                    "scene-guid-" + sceneName,
                    null,
                    new LinkedHashMap<>(),
                    new MovieInfo(0, 60, 30.0, 800, 600, false, 0, 60),
                    new GroupTrack("track-root-" + sceneName, "Root"));
        }

        SceneSource(
                final String sceneName,
                final String guid,
                final String tag,
                final HashMap<Integer, String> marker,
                final MovieInfo movieInfo,
                final GroupTrack rootTrack) {
            this.sceneName = sceneName;
            this.guid = new Id(guid);
            this.tag = tag;
            this.marker = marker;
            this.movieInfo = movieInfo;
            this.canvasPixelWidth = movieInfo.width;
            this.canvasPixelHeight = movieInfo.height;
            this.rootTrack = rootTrack;
            this.sceneInstance = new SceneInstance(this);
        }

        int canvasPixelWidth;
        int canvasPixelHeight;

        public SceneSource deepCopy(final Object unused) {
            return new SceneSource(
                    sceneName,
                    guid.value(),
                    tag,
                    new LinkedHashMap<>(marker),
                    new MovieInfo(
                            movieInfo.startFrame,
                            movieInfo.duration,
                            movieInfo.fps,
                            movieInfo.width,
                            movieInfo.height,
                            movieInfo.loopMotion,
                            movieInfo.workspaceStart,
                            movieInfo.workspaceEnd),
                    new GroupTrack(rootTrack.guid.value() + "-copy", rootTrack.name));
        }

        public List<SceneInstance> sceneInstances() {
            return List.of(sceneInstance);
        }

        public CurveType defaultCurveType() {
            return defaultCurveType;
        }

        public void setDefaultCurveType(final CurveType curveType) {
            this.defaultCurveType = curveType;
        }

        public CurveType defaultPartCurveType() {
            return defaultPartCurveType;
        }

        public void setDefaultPartCurveType(final CurveType curveType) {
            this.defaultPartCurveType = curveType;
        }

        public boolean isLockMarker() {
            return lockMarker;
        }

        public void setLockMarker(final boolean lockMarker) {
            this.lockMarker = lockMarker;
        }

        public boolean isFreezeMode() {
            return freezeMode;
        }

        public void setFreezeMode(final boolean freezeMode) {
            this.freezeMode = freezeMode;
        }

        public int freezePos() {
            return freezePos;
        }

        public void setFreezePos(final int freezePos) {
            this.freezePos = freezePos;
        }

        public boolean isFixAspect() {
            return fixAspect;
        }

        public void setFixAspect(final boolean fixAspect) {
            this.fixAspect = fixAspect;
        }

        public boolean isExportMotionFile() {
            return exportMotionFile;
        }

        public void setExportMotionFile(final boolean exportMotionFile) {
            this.exportMotionFile = exportMotionFile;
        }

        public boolean isLoopMotionEditAssist() {
            return loopMotionEditAssist;
        }

        public void setLoopMotionEditAssist(final boolean loopMotionEditAssist) {
            this.loopMotionEditAssist = loopMotionEditAssist;
        }

        public HostAnimTargetVersion targetVersion() {
            return targetVersion;
        }

        public void setTargetVersion(final HostAnimTargetVersion targetVersion) {
            this.targetVersion = targetVersion;
        }

        public String sceneName() {
            return sceneName;
        }

        public void setSceneName(final String name) {
            this.sceneName = name;
        }

        public Id guid() {
            return guid;
        }

        public void setGuid(final Id guid) {
            this.guid = guid;
        }

        public String tag() {
            return tag;
        }

        public void setTag(final String tag) {
            this.tag = tag;
        }

        public HashMap<Integer, String> marker() {
            return marker;
        }

        public void setMarker(final HashMap<Integer, String> marker) {
            this.marker = new LinkedHashMap<>(marker);
        }

        public MovieInfo movieInfo() {
            return movieInfo;
        }

        public GroupTrack rootTrack() {
            return rootTrack;
        }

        Object snapshotBasic() {
            return new Object[] {
                sceneName,
                defaultCurveType,
                tag,
                new LinkedHashMap<>(marker),
                defaultPartCurveType,
                lockMarker,
                fixAspect,
                exportMotionFile,
                loopMotionEditAssist,
                targetVersion,
                movieInfo.snapshot(),
                canvasPixelWidth,
                canvasPixelHeight
            };
        }

        @SuppressWarnings("unchecked")
        void restoreBasic(final Object snap) {
            final Object[] arr = (Object[]) snap;
            this.sceneName = (String) arr[0];
            this.defaultCurveType = (CurveType) arr[1];
            this.tag = (String) arr[2];
            this.marker = new LinkedHashMap<>((Map<Integer, String>) arr[3]);
            this.defaultPartCurveType = (CurveType) arr[4];
            this.lockMarker = (Boolean) arr[5];
            this.fixAspect = (Boolean) arr[6];
            this.exportMotionFile = (Boolean) arr[7];
            this.loopMotionEditAssist = (Boolean) arr[8];
            this.targetVersion = (HostAnimTargetVersion) arr[9];
            this.movieInfo.restore(arr[10]);
            this.canvasPixelWidth = (Integer) arr[11];
            this.canvasPixelHeight = (Integer) arr[12];
        }
    }

    public static final class MovieInfo {
        int startFrame;
        int duration;
        double fps;
        int width;
        int height;
        boolean loopMotion;
        int workspaceStart;
        int workspaceEnd;
        int fadeInMsec = 500;
        int fadeOutMsec = 500;
        boolean bezierRestricted = true;
        HostColor backgroundColor = new HostColor(0.2F, 0.4F, 0.6F, 1.0F);
        HostFrameIndexType frameIndexType = HostFrameIndexType.ZERO_INDEX;
        boolean durationLock;

        MovieInfo(
                final int startFrame,
                final int duration,
                final double fps,
                final int width,
                final int height,
                final boolean loopMotion,
                final int workspaceStart,
                final int workspaceEnd) {
            this.startFrame = startFrame;
            this.duration = duration;
            this.fps = fps;
            this.width = width;
            this.height = height;
            this.loopMotion = loopMotion;
            this.workspaceStart = workspaceStart;
            this.workspaceEnd = workspaceEnd;
        }

        public int startFrame() {
            return startFrame;
        }

        public void setStartFrame(final int value) {
            this.startFrame = value;
        }

        public int duration() {
            return duration;
        }

        public void setDuration(final int value) {
            this.duration = value;
        }

        public double fps() {
            return fps;
        }

        public void setFps(final double value) {
            this.fps = value;
        }

        public int width() {
            return width;
        }

        public void setWidth(final int value) {
            this.width = value;
        }

        public int height() {
            return height;
        }

        public void setHeight(final int value) {
            this.height = value;
        }

        public boolean isLoopMotion() {
            return loopMotion;
        }

        public void setLoopMotion(final boolean value) {
            this.loopMotion = value;
        }

        public int workspaceStart() {
            return workspaceStart;
        }

        public void setWorkspaceStart(final int value) {
            this.workspaceStart = value;
        }

        public int workspaceEnd() {
            return workspaceEnd;
        }

        public void setWorkspaceEnd(final int value) {
            this.workspaceEnd = value;
        }

        public GVector2 center() {
            return new GVector2(width / 2.0F, height / 2.0F);
        }

        public int fadeInMsec() {
            return fadeInMsec;
        }

        public void setFadeInMsec(final int fadeInMsec) {
            this.fadeInMsec = fadeInMsec;
        }

        public int fadeOutMsec() {
            return fadeOutMsec;
        }

        public void setFadeOutMsec(final int fadeOutMsec) {
            this.fadeOutMsec = fadeOutMsec;
        }

        public boolean isBezierRestricted() {
            return bezierRestricted;
        }

        public void setBezierRestricted(final boolean bezierRestricted) {
            this.bezierRestricted = bezierRestricted;
        }

        public HostColor backgroundColor() {
            return backgroundColor;
        }

        public void setBackgroundColor(final HostColor backgroundColor) {
            this.backgroundColor = backgroundColor;
        }

        public HostFrameIndexType frameIndexType() {
            return frameIndexType;
        }

        public void setFrameIndexType(final HostFrameIndexType frameIndexType) {
            this.frameIndexType = frameIndexType;
        }

        public boolean isDurationLock() {
            return durationLock;
        }

        public void setDurationLock(final boolean durationLock) {
            this.durationLock = durationLock;
        }

        Object snapshot() {
            return new Object[] {
                startFrame,
                duration,
                fps,
                width,
                height,
                loopMotion,
                workspaceStart,
                workspaceEnd,
                fadeInMsec,
                fadeOutMsec,
                bezierRestricted,
                backgroundColor,
                frameIndexType,
                durationLock
            };
        }

        void restore(final Object snap) {
            final Object[] arr = (Object[]) snap;
            this.startFrame = (Integer) arr[0];
            this.duration = (Integer) arr[1];
            this.fps = (Double) arr[2];
            this.width = (Integer) arr[3];
            this.height = (Integer) arr[4];
            this.loopMotion = (Boolean) arr[5];
            this.workspaceStart = (Integer) arr[6];
            this.workspaceEnd = (Integer) arr[7];
            this.fadeInMsec = (Integer) arr[8];
            this.fadeOutMsec = (Integer) arr[9];
            this.bezierRestricted = (Boolean) arr[10];
            this.backgroundColor = (HostColor) arr[11];
            this.frameIndexType = (HostFrameIndexType) arr[12];
            this.durationLock = (Boolean) arr[13];
        }
    }

    public static class TrackSource {
        Id guid;
        String name;
        int start = 0;
        int duration = 120;
        boolean editable = true;
        boolean visible = true;
        boolean mute = false;
        boolean repeat = false;
        boolean guide = false;
        boolean soloSwitch = false;
        int internalOffset = 0;
        GVector2 originPoint = new GVector2(0.0F, 0.0F);
        final int[] keyFrames;
        final EffectManager effectManager;
        HashMap<Integer, String> userData = new LinkedHashMap<>();
        TrackSource parent;
        SceneSource sceneSource;
        VisualDefaultEffect visualEffect;
        SoundDefaultEffect soundEffect;
        boolean dirty;

        TrackSource(final String guid, final String name, final int[] keyFrames, final EffectManager effectManager) {
            this.guid = new Id(guid);
            this.name = name;
            this.keyFrames = keyFrames;
            this.effectManager = effectManager;
            for (Effect effect : effectManager.effectList()) {
                for (Attr attribute : effect.attrList()) {
                    attribute.track = this;
                }
            }
        }

        public String name() {
            return name;
        }

        public void setName(final String value) {
            this.name = value;
        }

        public Id guid() {
            return guid;
        }

        public void setGuid(final Id value) {
            this.guid = value;
        }

        public int start() {
            return start;
        }

        public void setStart(final int value) {
            this.start = value;
        }

        public int duration() {
            return duration;
        }

        public int end() {
            return start + duration;
        }

        public void setDuration(final int value) {
            this.duration = value;
        }

        public boolean editable() {
            return editable;
        }

        public void setEditable(final boolean value) {
            this.editable = value;
        }

        public boolean visible() {
            return visible;
        }

        public void setVisible(final boolean value) {
            this.visible = value;
        }

        public boolean mute() {
            return mute;
        }

        public void setMute(final boolean value) {
            this.mute = value;
        }

        public boolean repeat() {
            return repeat;
        }

        public void setRepeat(final boolean value) {
            this.repeat = value;
        }

        public boolean guide() {
            return guide;
        }

        public void setGuide(final boolean value) {
            this.guide = value;
        }

        public boolean soloSwitch() {
            return soloSwitch;
        }

        public void setSoloSwitch(final boolean value) {
            this.soloSwitch = value;
        }

        public boolean isSoloOrVisible() {
            return soloSwitch || visible;
        }

        public int internalOffset() {
            return internalOffset;
        }

        public void setInternalOffset(final int value) {
            this.internalOffset = value;
        }

        protected final GVector2 getOriginPoint() {
            return originPoint;
        }

        protected final void setOriginPoint(final GVector2 value) {
            this.originPoint = value;
        }

        public int[] keyFrames() {
            return keyFrames;
        }

        public EffectManager effectManager() {
            return effectManager;
        }

        public HashMap<Integer, String> userData() {
            return userData;
        }

        public void setUserData(final HashMap<Integer, String> value) {
            this.userData = value == null ? new LinkedHashMap<>() : new LinkedHashMap<>(value);
        }

        public TrackSource parent() {
            return parent;
        }

        public void setup(final SceneSource scene) {
            this.sceneSource = scene;
        }

        public void setupVisualHandler(final GVector2 pos, final GVector2 rot, final GVector2 scale) {
            if (this.visualEffect == null) {
                this.visualEffect = new VisualDefaultEffect(pos, rot, scale);
                effectManager.addEffect(this.visualEffect);
            }
        }

        public void setupSoundHandler() {
            if (this.soundEffect == null) {
                this.soundEffect = new SoundDefaultEffect();
                effectManager.addEffect(this.soundEffect);
            }
        }

        public VisualDefaultEffect visualEffect() {
            return visualEffect;
        }

        public SoundDefaultEffect soundEffect() {
            return soundEffect;
        }

        public void setDirty() {
            this.dirty = true;
        }

        public TrackHandler getHandler() {
            return new TrackHandler(this);
        }

        Object snapshot() {
            return new Object[] {
                name,
                start,
                duration,
                editable,
                visible,
                mute,
                repeat,
                new LinkedHashMap<>(userData),
                soloSwitch,
                internalOffset,
                visualEffect,
                soundEffect,
                dirty,
                guide
            };
        }

        @SuppressWarnings("unchecked")
        void restore(final Object snap) {
            final Object[] arr = (Object[]) snap;
            this.name = (String) arr[0];
            this.start = (Integer) arr[1];
            this.duration = (Integer) arr[2];
            this.editable = (Boolean) arr[3];
            this.visible = (Boolean) arr[4];
            this.mute = (Boolean) arr[5];
            this.repeat = (Boolean) arr[6];
            this.userData = new LinkedHashMap<>((Map<Integer, String>) arr[7]);
            this.soloSwitch = (Boolean) arr[8];
            this.internalOffset = (Integer) arr[9];
            this.visualEffect = (VisualDefaultEffect) arr[10];
            this.soundEffect = (SoundDefaultEffect) arr[11];
            this.dirty = (Boolean) arr[12];
            this.guide = (Boolean) arr[13];
        }
    }

    public static class GroupTrack extends TrackSource {
        final List<TrackSource> childTracks;

        public GroupTrack(final SceneSource scene, final String name, final Id guid) {
            this(guid.value(), name);
        }

        GroupTrack(final String guid, final String name, final TrackSource... children) {
            super(guid, name, new int[0], new EffectManager());
            this.childTracks = new ArrayList<>(List.of(children));
            for (TrackSource child : this.childTracks) {
                child.parent = this;
            }
        }

        public List<TrackSource> childTracks() {
            return childTracks;
        }

        public List<TrackSource> getLinkValidChildTracks() {
            return childTracks;
        }

        public void addChild(final TrackSource child, final int index, final boolean notify) {
            child.parent = this;
            childTracks.add(Math.min(index, childTracks.size()), child);
        }

        public boolean removeChild(final TrackSource child, final boolean notify) {
            final boolean removed = childTracks.remove(child);
            if (removed && child.parent == this) {
                child.parent = null;
            }
            return removed;
        }
    }

    public static final class TrackHandler {
        private final TrackSource track;

        TrackHandler(final TrackSource track) {
            this.track = track;
        }

        public Undo createSequenceUndo(final String label) {
            return new SimpleUndo(label, track, null);
        }

        public Undo createBasicDataUndo(final String label) {
            return new SimpleUndo(label, track, null);
        }
    }

    public static final class TrackShiftUtils {
        public static final TrackShiftUtils INSTANCE = new TrackShiftUtils();

        public void shiftTrack(final TrackSource track, final int delta, final boolean includeChildren) {
            if (!track.editable) {
                return;
            }
            for (TrackSource p = track.parent; p != null; p = p.parent) {
                if (!p.editable) {
                    return;
                }
            }
            track.setStart(track.start() + delta);
            if (includeChildren && track instanceof GroupTrack group) {
                for (TrackSource child : group.childTracks()) {
                    shiftTrack(child, delta, true);
                }
            }
        }
    }

    public interface MotionExportableTrack {
        EyeBlinkEffect eyeBlink();

        LipSyncEffect lipSync();

        ParamEffect keyParam();
    }

    public static final class TimelineEffectBaker {
        public static final TimelineEffectBaker INSTANCE = new TimelineEffectBaker();

        private TimelineEffectBaker() {}

        public void bakeLipSync(final MotionExportableTrack track) {
            final LipSyncEffect effect = track.lipSync();
            final ParamEffect keyParam = track.keyParam();
            if (effect == null || keyParam == null) {
                return;
            }
            bakeFromSourceAttr(effect.soundLevelAttr, effect.paramAttrIds(), keyParam);
        }

        public void bakeEyeBlink(final MotionExportableTrack track) {
            final EyeBlinkEffect effect = track.eyeBlink();
            final ParamEffect keyParam = track.keyParam();
            if (effect == null || keyParam == null) {
                return;
            }
            final AttrF source = effect.blinkAttr;
            bakeFromSourceAttr(source, effect.paramAttrIds(), keyParam);
        }

        private static void bakeFromSourceAttr(
                final AttrF source, final List<Id> targetAttrIds, final ParamEffect keyParam) {
            if (source == null || targetAttrIds == null) {
                return;
            }
            final int[] frames = source.keyFrames();
            for (final Id attrId : targetAttrIds) {
                if (attrId == null) {
                    continue;
                }
                final Attr target = keyParam.getAttr(attrId.value());
                if (target instanceof AttrF targetF) {
                    targetF.clearValue();
                    for (final int frame : frames) {
                        final double val = source.valueData != null && source.valueData.doubleValues.containsKey(frame)
                                ? source.valueData.getDoubleValue(frame)
                                : ((Number) source.values.getOrDefault(frame, 0.0)).doubleValue();
                        targetF.setValueAuto(frame, val);
                    }
                }
            }
        }
    }

    public static final class ModelTrack extends TrackSource implements MotionExportableTrack {
        final ModelSource model;
        ResourceFile resourceRef;
        final FormAnimationSet formAnimationSet = new FormAnimationSet();

        public ModelTrack(final SceneSource scene, final String name) {
            super(new TrackGuid().value(), name, new int[0], new EffectManager());
            this.model = null;
            this.resourceRef = null;
        }

        ModelTrack(
                final String guid,
                final String name,
                final int[] keyFrames,
                final ModelSource model,
                final java.io.File srcFile,
                final EffectManager effectManager) {
            super(guid, name, keyFrames, effectManager);
            this.model = model;
            this.resourceRef = new ResourceFile(srcFile);
        }

        public ModelSource model() {
            return model;
        }

        public ResourceFile resourceRef() {
            return resourceRef;
        }

        public FormAnimationSet formAnimationSet() {
            return formAnimationSet;
        }

        public EyeBlinkEffect eyeBlink() {
            for (Effect e : effectManager.effectList()) {
                if (e instanceof EyeBlinkEffect eb) {
                    return eb;
                }
            }
            return null;
        }

        public LipSyncEffect lipSync() {
            for (Effect e : effectManager.effectList()) {
                if (e instanceof LipSyncEffect ls) {
                    return ls;
                }
            }
            return null;
        }

        @Override
        public ParamEffect keyParam() {
            for (Effect e : effectManager.effectList()) {
                if (e instanceof ParamEffect pe) {
                    return pe;
                }
            }
            return null;
        }

        public FormEditEffect formEdit() {
            for (Effect e : effectManager.effectList()) {
                if (e instanceof FormEditEffect fe) {
                    return fe;
                }
            }
            return null;
        }

        public void setModel(final ResourceLinkedModel linked) {
            this.resourceRef = new ResourceFile(linked.file);
        }
    }

    public static final class FormAnimationSet {
        final java.util.Map<Object, FormKeyForms> globalFormMap = new java.util.LinkedHashMap<>();
        final java.util.Map<Object, FormKeyForms> localFormMap = new java.util.LinkedHashMap<>();
        final java.util.Map<String, java.util.function.Supplier<FormObject>> formFactories =
                new java.util.LinkedHashMap<>();
        int updateTrackInstanceCalls;
        int prepareUndoCalls;
        int resetKeyFrameCalls;
        int formMapCalls;
        int formMapOnEdtCalls;
        final java.util.List<Boolean> createKeyFrameIsUpdatedArgs = new java.util.ArrayList<>();
        boolean sameTopology = true;

        public java.util.Map<Object, FormKeyForms> formMap(final boolean isLocal) {
            formMapCalls++;
            if (javax.swing.SwingUtilities.isEventDispatchThread()) {
                formMapOnEdtCalls++;
            }
            return isLocal ? localFormMap : globalFormMap;
        }

        public FormObject createKeyFrame(
                final ParamControllableGuid guid,
                final int frame,
                final boolean isUpdated,
                final boolean local,
                final boolean editAttr,
                final boolean clearTmp) {
            createKeyFrameIsUpdatedArgs.add(isUpdated);
            final java.util.Map<Object, FormKeyForms> map = formMap(local);
            FormKeyForms track = map.values().stream()
                    .filter(candidate -> candidate.guid.value().equals(guid.value()))
                    .findFirst()
                    .orElse(null);
            if (track == null) {
                track = new FormKeyForms(guid.value(), guid.value(), new java.util.ArrayList<>());
                map.put(guid, track);
            }
            for (FormFrame existing : track.keyframes) {
                if (existing.pos == frame) {
                    if (isUpdated) {
                        existing.targetForm.setUpdated();
                    }
                    return existing.targetForm;
                }
            }
            final FormObject form;
            final FormObject origForm;
            if (!track.keyframes.isEmpty()) {
                final FormFrame previous = track.keyframes.get(track.keyframes.size() - 1);
                form = previous.targetForm.copy();
                origForm = previous.originalForm.copy();
            } else if (formFactories.containsKey(guid.value())) {
                final java.util.function.Supplier<FormObject> factory = formFactories.get(guid.value());
                form = factory.get();
                origForm = factory.get();
            } else {
                final java.util.List<PointRef> pts = new java.util.ArrayList<>();
                final java.util.List<PointRef> origPts = new java.util.ArrayList<>();
                pts.add(new PointRef(0.0f, 0.0f));
                pts.add(new PointRef(1.0f, 1.0f));
                origPts.add(new PointRef(0.0f, 0.0f));
                origPts.add(new PointRef(1.0f, 1.0f));
                form = new FormObject(pts);
                origForm = new FormObject(origPts);
            }
            if (isUpdated) {
                form.setUpdated();
            }
            track.keyframes.add(new FormFrame(frame, form, origForm));
            return form;
        }

        public void removeKeyFrame(final ParamControllableGuid guid, final int frame, final boolean local) {
            final FormKeyForms track = formMap(local).values().stream()
                    .filter(candidate -> candidate.guid.value().equals(guid.value()))
                    .findFirst()
                    .orElse(null);
            if (track != null) {
                track.keyframes.removeIf(kf -> kf.pos == frame);
            }
        }

        public void resetKeyFrame(final ParamControllableGuid guid, final int frame, final boolean local) {
            resetKeyFrameCalls++;
            final FormKeyForms track = formMap(local).values().stream()
                    .filter(candidate -> candidate.guid.value().equals(guid.value()))
                    .findFirst()
                    .orElse(null);
            if (track != null) {
                for (FormFrame kf : track.keyframes) {
                    if (kf.pos == frame) {
                        kf.targetForm.copyFrom(kf.originalForm);
                    }
                }
            }
        }

        public boolean isSameTopology(final Id guid, final boolean local) {
            return sameTopology;
        }

        public void updateTrackInstance(final int frame, final boolean force) {
            updateTrackInstanceCalls++;
        }

        private java.util.Map<Object, FormKeyForms> snapshotMap(final java.util.Map<Object, FormKeyForms> source) {
            final java.util.Map<Object, FormKeyForms> copy = new java.util.LinkedHashMap<>();
            for (var entry : source.entrySet()) {
                final FormKeyForms track = entry.getValue();
                final java.util.List<FormFrame> frames = new java.util.ArrayList<>(track.keyframes.size());
                for (FormFrame kf : track.keyframes) {
                    frames.add(new FormFrame(kf.pos, kf.targetForm.copy(), kf.originalForm.copy()));
                }
                final FormKeyForms trackCopy = new FormKeyForms(track.guid.value(), track.name, frames);
                trackCopy.parentDeformerGuid = track.parentDeformerGuid;
                copy.put(entry.getKey(), trackCopy);
            }
            return copy;
        }

        private void restoreMap(
                final java.util.Map<Object, FormKeyForms> target, final java.util.Map<Object, FormKeyForms> snapshot) {
            target.clear();
            target.putAll(snapshotMap(snapshot));
        }

        public Undo prepareUndo() {
            prepareUndoCalls++;
            final var beforeGlobal = snapshotMap(globalFormMap);
            final var beforeLocal = snapshotMap(localFormMap);
            return new Undo() {
                private java.util.Map<Object, FormKeyForms> afterGlobal;
                private java.util.Map<Object, FormKeyForms> afterLocal;

                @Override
                public void undo() {
                    afterGlobal = snapshotMap(globalFormMap);
                    afterLocal = snapshotMap(localFormMap);
                    restoreMap(globalFormMap, beforeGlobal);
                    restoreMap(localFormMap, beforeLocal);
                }

                @Override
                public void redo() {
                    if (afterGlobal != null && afterLocal != null) {
                        restoreMap(globalFormMap, afterGlobal);
                        restoreMap(localFormMap, afterLocal);
                    }
                }
            };
        }
    }

    public static final class FormKeyForms {
        final Id guid;
        final String name;
        final java.util.List<FormFrame> keyframes;
        Id parentDeformerGuid = new Id("parent-deformer-1");
        final AttrF timeRemapping;
        int interpolatedFormCalls;

        FormKeyForms(final String guid, final String name, final java.util.List<FormFrame> keyframes) {
            this.guid = new Id(guid);
            this.name = name;
            this.keyframes = keyframes;
            this.timeRemapping = new AttrF(
                    "timeRemap_" + guid,
                    "Time Remapping",
                    "attr-timeremap-" + guid,
                    new int[] {0, 10},
                    Map.of(0, 0.0, 10, 1.0),
                    new MutableSequence(Map.of(0, CurveType.LINEAR, 10, CurveType.LINEAR), Map.of()));
        }

        public Id guid() {
            return guid;
        }

        public String name() {
            return name;
        }

        public java.util.List<FormFrame> keyframes() {
            return keyframes;
        }

        public AttrF timeRemapping() {
            return timeRemapping;
        }

        public Id parentDeformerGuid() {
            return parentDeformerGuid;
        }

        public FormObject interpolatedForm(final int frame, final FormObject dst) {
            interpolatedFormCalls++;
            if (keyframes.isEmpty()) {
                return null;
            }
            FormFrame prev = keyframes.get(0);
            FormFrame next = keyframes.get(keyframes.size() - 1);
            for (FormFrame kf : keyframes) {
                if (kf.pos <= frame) {
                    prev = kf;
                }
                if (kf.pos >= frame) {
                    next = kf;
                    break;
                }
            }
            if (prev.pos == next.pos) {
                return prev.targetForm.copy();
            }
            final float t = (frame - prev.pos) / (float) (next.pos - prev.pos);
            return prev.targetForm.interpolateWith(next.targetForm, t);
        }
    }

    public static final class FormFrame {
        final int pos;
        final FormObject targetForm;
        final FormObject originalForm;

        FormFrame(final int pos, final FormObject targetForm) {
            this(pos, targetForm, targetForm);
        }

        FormFrame(final int pos, final FormObject targetForm, final FormObject originalForm) {
            this.pos = pos;
            this.targetForm = targetForm;
            this.originalForm = originalForm;
        }

        public int pos() {
            return pos;
        }

        public FormObject targetForm() {
            return targetForm;
        }

        public FormObject originalForm() {
            return originalForm;
        }
    }

    public static class FormObject {
        final java.util.List<PointRef> points;
        boolean updated;
        int setUpdatedCalls;

        FormObject(final java.util.List<PointRef> points) {
            this.points = points;
        }

        public java.util.List<PointRef> allPointRef() {
            return points;
        }

        public void setUpdated() {
            this.updated = true;
            this.setUpdatedCalls++;
        }

        java.util.List<PointRef> copyPoints() {
            final java.util.List<PointRef> copy = new java.util.ArrayList<>();
            for (PointRef p : points) {
                copy.add(new PointRef(p.pos.x, p.pos.y));
            }
            return copy;
        }

        java.util.List<PointRef> interpolatePoints(final FormObject other, final float t) {
            final java.util.List<PointRef> interp = new java.util.ArrayList<>();
            for (int i = 0; i < points.size() && i < other.points.size(); i++) {
                final GVector2 a = points.get(i).pos;
                final GVector2 b = other.points.get(i).pos;
                interp.add(new PointRef(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t));
            }
            return interp;
        }

        FormObject copy() {
            return new FormObject(copyPoints());
        }

        void copyFrom(final FormObject other) {
            for (int i = 0; i < points.size() && i < other.points.size(); i++) {
                final GVector2 orig = other.points.get(i).pos;
                points.get(i).pos = new GVector2(orig.x, orig.y);
            }
        }

        FormObject interpolateWith(final FormObject other, final float t) {
            return new FormObject(interpolatePoints(other, t));
        }
    }

    public static final class FloatColor {
        float red;
        float green;
        float blue;
        float alpha;

        FloatColor(final float red, final float green, final float blue, final float alpha) {
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.alpha = alpha;
        }

        public float red() {
            return red;
        }

        public float green() {
            return green;
        }

        public float blue() {
            return blue;
        }

        public float alpha() {
            return alpha;
        }

        public void setRed(final float red) {
            this.red = red;
        }

        public void setGreen(final float green) {
            this.green = green;
        }

        public void setBlue(final float blue) {
            this.blue = blue;
        }

        public void setAlpha(final float alpha) {
            this.alpha = alpha;
        }

        FloatColor copy() {
            return new FloatColor(red, green, blue, alpha);
        }

        void copyFrom(final FloatColor other) {
            this.red = other.red;
            this.green = other.green;
            this.blue = other.blue;
            this.alpha = other.alpha;
        }

        FloatColor interpolateWith(final FloatColor other, final float t) {
            return new FloatColor(
                    red + (other.red - red) * t,
                    green + (other.green - green) * t,
                    blue + (other.blue - blue) * t,
                    alpha + (other.alpha - alpha) * t);
        }
    }

    public static class DrawableFormObject extends FormObject {
        int drawOrder;
        float opacity;
        final FloatColor multiplyColor;
        final FloatColor screenColor;

        DrawableFormObject(
                final java.util.List<PointRef> points,
                final int drawOrder,
                final float opacity,
                final FloatColor multiplyColor,
                final FloatColor screenColor) {
            super(points);
            this.drawOrder = drawOrder;
            this.opacity = opacity;
            this.multiplyColor = multiplyColor;
            this.screenColor = screenColor;
        }

        public int drawOrder() {
            return drawOrder;
        }

        public void setDrawOrder(final int drawOrder) {
            this.drawOrder = drawOrder;
        }

        public float opacity() {
            return opacity;
        }

        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        public FloatColor multiplyColor() {
            return multiplyColor;
        }

        public FloatColor screenColor() {
            return screenColor;
        }

        @Override
        FormObject copy() {
            return new DrawableFormObject(copyPoints(), drawOrder, opacity, multiplyColor.copy(), screenColor.copy());
        }

        @Override
        void copyFrom(final FormObject other) {
            super.copyFrom(other);
            if (other instanceof DrawableFormObject drawable) {
                this.drawOrder = drawable.drawOrder;
                this.opacity = drawable.opacity;
                this.multiplyColor.copyFrom(drawable.multiplyColor);
                this.screenColor.copyFrom(drawable.screenColor);
            }
        }

        @Override
        FormObject interpolateWith(final FormObject other, final float t) {
            if (other instanceof DrawableFormObject drawable) {
                return new DrawableFormObject(
                        interpolatePoints(other, t),
                        Math.round(drawOrder + (drawable.drawOrder - drawOrder) * t),
                        opacity + (drawable.opacity - opacity) * t,
                        multiplyColor.interpolateWith(drawable.multiplyColor, t),
                        screenColor.interpolateWith(drawable.screenColor, t));
            }
            return super.interpolateWith(other, t);
        }
    }

    public static final class SplineCurvePointFixture {
        GVector2 point;

        SplineCurvePointFixture(final float x, final float y) {
            this.point = new GVector2(x, y);
        }

        public GVector2 point() {
            return point;
        }

        public void setPoint(final GVector2 point) {
            this.point = point;
        }
    }

    public static final class ArtPathPointFixture {
        final Id id;
        final SplineCurvePointFixture curvePosition;
        float width;
        float opacity;
        final FloatColor color;
        boolean corner;

        ArtPathPointFixture(
                final String id,
                final float x,
                final float y,
                final float width,
                final float opacity,
                final FloatColor color,
                final boolean corner) {
            this.id = new Id(id);
            this.curvePosition = new SplineCurvePointFixture(x, y);
            this.width = width;
            this.opacity = opacity;
            this.color = color;
            this.corner = corner;
        }

        public Id id() {
            return id;
        }

        public SplineCurvePointFixture curvePosition() {
            return curvePosition;
        }

        public float width() {
            return width;
        }

        public void setWidth(final float width) {
            this.width = width;
        }

        public float opacity() {
            return opacity;
        }

        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        public FloatColor color() {
            return color;
        }

        public boolean corner() {
            return corner;
        }

        public void setCorner(final boolean corner) {
            this.corner = corner;
        }

        ArtPathPointFixture copy() {
            return new ArtPathPointFixture(
                    id.value(), curvePosition.point.x, curvePosition.point.y, width, opacity, color.copy(), corner);
        }

        void copyFrom(final ArtPathPointFixture other) {
            this.curvePosition.point = new GVector2(other.curvePosition.point.x, other.curvePosition.point.y);
            this.width = other.width;
            this.opacity = other.opacity;
            this.color.copyFrom(other.color);
            this.corner = other.corner;
        }

        ArtPathPointFixture interpolateWith(final ArtPathPointFixture other, final float t) {
            return new ArtPathPointFixture(
                    id.value(),
                    curvePosition.point.x + (other.curvePosition.point.x - curvePosition.point.x) * t,
                    curvePosition.point.y + (other.curvePosition.point.y - curvePosition.point.y) * t,
                    width + (other.width - width) * t,
                    opacity + (other.opacity - opacity) * t,
                    color.interpolateWith(other.color, t),
                    t < 0.5f ? corner : other.corner);
        }
    }

    public static final class ArtPathFormObject extends DrawableFormObject {
        final java.util.List<ArtPathPointFixture> positions;

        ArtPathFormObject(
                final java.util.List<PointRef> points,
                final int drawOrder,
                final float opacity,
                final FloatColor multiplyColor,
                final FloatColor screenColor,
                final java.util.List<ArtPathPointFixture> positions) {
            super(points, drawOrder, opacity, multiplyColor, screenColor);
            this.positions = positions;
        }

        public java.util.List<ArtPathPointFixture> positions() {
            return positions;
        }

        @Override
        FormObject copy() {
            final java.util.List<ArtPathPointFixture> copiedPositions = new java.util.ArrayList<>();
            for (ArtPathPointFixture p : positions) {
                copiedPositions.add(p.copy());
            }
            return new ArtPathFormObject(
                    copyPoints(), drawOrder, opacity, multiplyColor.copy(), screenColor.copy(), copiedPositions);
        }

        @Override
        void copyFrom(final FormObject other) {
            super.copyFrom(other);
            if (other instanceof ArtPathFormObject artPath) {
                for (int i = 0; i < positions.size() && i < artPath.positions.size(); i++) {
                    positions.get(i).copyFrom(artPath.positions.get(i));
                }
            }
        }

        @Override
        FormObject interpolateWith(final FormObject other, final float t) {
            if (other instanceof ArtPathFormObject artPath) {
                final java.util.List<ArtPathPointFixture> interpPositions = new java.util.ArrayList<>();
                for (int i = 0; i < positions.size() && i < artPath.positions.size(); i++) {
                    interpPositions.add(positions.get(i).interpolateWith(artPath.positions.get(i), t));
                }
                return new ArtPathFormObject(
                        interpolatePoints(other, t),
                        Math.round(drawOrder + (artPath.drawOrder - drawOrder) * t),
                        opacity + (artPath.opacity - opacity) * t,
                        multiplyColor.interpolateWith(artPath.multiplyColor, t),
                        screenColor.interpolateWith(artPath.screenColor, t),
                        interpPositions);
            }
            return super.interpolateWith(other, t);
        }
    }

    public static class DeformerFormObject extends FormObject {
        float opacity;
        final FloatColor multiplyColor;
        final FloatColor screenColor;

        DeformerFormObject(
                final java.util.List<PointRef> points,
                final float opacity,
                final FloatColor multiplyColor,
                final FloatColor screenColor) {
            super(points);
            this.opacity = opacity;
            this.multiplyColor = multiplyColor;
            this.screenColor = screenColor;
        }

        public float opacity() {
            return opacity;
        }

        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        public FloatColor multiplyColor() {
            return multiplyColor;
        }

        public FloatColor screenColor() {
            return screenColor;
        }

        @Override
        FormObject copy() {
            return new DeformerFormObject(copyPoints(), opacity, multiplyColor.copy(), screenColor.copy());
        }

        @Override
        void copyFrom(final FormObject other) {
            super.copyFrom(other);
            if (other instanceof DeformerFormObject deformer) {
                this.opacity = deformer.opacity;
                this.multiplyColor.copyFrom(deformer.multiplyColor);
                this.screenColor.copyFrom(deformer.screenColor);
            }
        }

        @Override
        FormObject interpolateWith(final FormObject other, final float t) {
            if (other instanceof DeformerFormObject deformer) {
                return new DeformerFormObject(
                        interpolatePoints(other, t),
                        opacity + (deformer.opacity - opacity) * t,
                        multiplyColor.interpolateWith(deformer.multiplyColor, t),
                        screenColor.interpolateWith(deformer.screenColor, t));
            }
            return super.interpolateWith(other, t);
        }
    }

    public static final class RotationDeformerFormObject extends DeformerFormObject {
        float angle;
        float originX;
        float originY;
        float scale;
        boolean reflectX;
        boolean reflectY;

        RotationDeformerFormObject(
                final java.util.List<PointRef> points,
                final float opacity,
                final FloatColor multiplyColor,
                final FloatColor screenColor,
                final float angle,
                final float originX,
                final float originY,
                final float scale,
                final boolean reflectX,
                final boolean reflectY) {
            super(points, opacity, multiplyColor, screenColor);
            this.angle = angle;
            this.originX = originX;
            this.originY = originY;
            this.scale = scale;
            this.reflectX = reflectX;
            this.reflectY = reflectY;
        }

        public float angle() {
            return angle;
        }

        public void setAngle(final float angle) {
            this.angle = angle;
        }

        public float originX() {
            return originX;
        }

        public void setOriginX(final float originX) {
            this.originX = originX;
        }

        public float originY() {
            return originY;
        }

        public void setOriginY(final float originY) {
            this.originY = originY;
        }

        public float scale() {
            return scale;
        }

        public void setScale(final float scale) {
            this.scale = scale;
        }

        public boolean reflectX() {
            return reflectX;
        }

        public void setReflectX(final boolean reflectX) {
            this.reflectX = reflectX;
        }

        public boolean reflectY() {
            return reflectY;
        }

        public void setReflectY(final boolean reflectY) {
            this.reflectY = reflectY;
        }

        @Override
        FormObject copy() {
            return new RotationDeformerFormObject(
                    copyPoints(),
                    opacity,
                    multiplyColor.copy(),
                    screenColor.copy(),
                    angle,
                    originX,
                    originY,
                    scale,
                    reflectX,
                    reflectY);
        }

        @Override
        void copyFrom(final FormObject other) {
            super.copyFrom(other);
            if (other instanceof RotationDeformerFormObject rotation) {
                this.angle = rotation.angle;
                this.originX = rotation.originX;
                this.originY = rotation.originY;
                this.scale = rotation.scale;
                this.reflectX = rotation.reflectX;
                this.reflectY = rotation.reflectY;
            }
        }

        @Override
        FormObject interpolateWith(final FormObject other, final float t) {
            if (other instanceof RotationDeformerFormObject rotation) {
                return new RotationDeformerFormObject(
                        interpolatePoints(other, t),
                        opacity + (rotation.opacity - opacity) * t,
                        multiplyColor.interpolateWith(rotation.multiplyColor, t),
                        screenColor.interpolateWith(rotation.screenColor, t),
                        angle + (rotation.angle - angle) * t,
                        originX + (rotation.originX - originX) * t,
                        originY + (rotation.originY - originY) * t,
                        scale + (rotation.scale - scale) * t,
                        t < 0.5f ? reflectX : rotation.reflectX,
                        t < 0.5f ? reflectY : rotation.reflectY);
            }
            return super.interpolateWith(other, t);
        }
    }

    public static final class PointRef {
        GVector2 pos;

        PointRef(final float x, final float y) {
            this.pos = new GVector2(x, y);
        }

        public GVector2 pos() {
            return pos;
        }

        public void moveToLocal(final GVector2 target, final float weight) {
            this.pos = new GVector2(target.x, target.y);
        }
    }

    public static final class ParamControllableGuid extends Id {
        public ParamControllableGuid(final java.util.UUID value) {
            super(value.toString());
        }
    }

    public static final class ResourceLinkedSound {
        final java.io.File file;

        public ResourceLinkedSound(final java.io.File file) {
            this.file = file;
        }
    }

    public static final class ResourceLinkedImage {
        final java.io.File file;

        public ResourceLinkedImage(final java.io.File file) {
            this.file = file;
        }
    }

    public static final class ResourceLinkedGuideImages {
        final java.io.File file;

        public ResourceLinkedGuideImages() {
            this.file = null;
        }

        public ResourceLinkedGuideImages(final java.io.File file) {
            this.file = file;
        }
    }

    public static final class ResourceLinkedModel {
        final java.io.File file;

        public ResourceLinkedModel(final java.io.File file) {
            this.file = file;
        }
    }

    public static final class ResourceLinkedMoc3 {
        final java.io.File file;

        public ResourceLinkedMoc3(final java.io.File file) {
            this.file = file;
        }
    }

    public static final class LDColor {
        final int r;
        final int g;
        final int b;
        final int a;

        public LDColor(final int r, final int g, final int b, final int a) {
            this.r = Math.max(0, Math.min(255, r));
            this.g = Math.max(0, Math.min(255, g));
            this.b = Math.max(0, Math.min(255, b));
            this.a = Math.max(0, Math.min(255, a));
        }

        public float red01() {
            return r / 255.0F;
        }

        public float green01() {
            return g / 255.0F;
        }

        public float blue01() {
            return b / 255.0F;
        }

        public float alpha01() {
            return a / 255.0F;
        }
    }

    public static final class TextLayer {
        String text = "";
        java.awt.Font font = new java.awt.Font("Dialog", java.awt.Font.PLAIN, 12);
        float fontSize = 12.0F;
        LDColor fillColor = new LDColor(255, 255, 255, 255);
        LDColor drawColor = new LDColor(0, 0, 0, 255);
        float strokeWidth = 0.0F;
        float lineFeed = 100.0F;
        boolean verticalLine = false;
        int textAlign = 0;
        int cap = 0;
        int join = 0;
        float miterLimit = -1.0F;
        boolean dirty = false;
        final List<String> callOrder = new ArrayList<>();

        public static TextLayer createSample(final String text) {
            final TextLayer layer = new TextLayer();
            layer.text = text;
            return layer;
        }

        public String text() {
            return text;
        }

        public void setText(final String text) {
            this.text = text;
        }

        public java.awt.Font font() {
            return font;
        }

        public void setFont(final java.awt.Font font) {
            callOrder.add("setFont");
            this.font = font == null ? null : font.deriveFont(this.fontSize);
        }

        public float fontSize() {
            return fontSize;
        }

        public void setFontSize(final float fontSize) {
            callOrder.add("setFontSize");
            this.fontSize = fontSize;
        }

        public LDColor fillColor() {
            return fillColor;
        }

        public void setFillColor(final LDColor fillColor) {
            this.fillColor = fillColor;
        }

        public LDColor drawColor() {
            return drawColor;
        }

        public void setDrawColor(final LDColor drawColor) {
            this.drawColor = drawColor;
        }

        public float strokeWidth() {
            return strokeWidth;
        }

        public void setStrokeWidth(final float strokeWidth) {
            this.strokeWidth = strokeWidth;
        }

        public float lineFeed() {
            return lineFeed;
        }

        public void setLineFeed(final float lineFeed) {
            this.lineFeed = lineFeed;
        }

        public boolean verticalLine() {
            return verticalLine;
        }

        public void setVerticalLine(final boolean verticalLine) {
            this.verticalLine = verticalLine;
        }

        public int textAlign() {
            return textAlign;
        }

        public void setTextAlign(final int textAlign) {
            this.textAlign = textAlign;
        }

        public int cap() {
            return cap;
        }

        public void setCap(final int cap) {
            this.cap = cap;
        }

        public int join() {
            return join;
        }

        public void setJoin(final int join) {
            this.join = join;
        }

        public float miterLimit() {
            return miterLimit;
        }

        public void setMiterLimit(final float miterLimit) {
            this.miterLimit = miterLimit;
        }

        public void setDirty() {
            this.dirty = true;
        }

        Object snapshot() {
            return new Object[] {
                text,
                font,
                fontSize,
                fillColor,
                drawColor,
                strokeWidth,
                lineFeed,
                verticalLine,
                textAlign,
                cap,
                join,
                miterLimit,
                dirty
            };
        }

        void restore(final Object snap) {
            final Object[] arr = (Object[]) snap;
            this.text = (String) arr[0];
            this.font = (java.awt.Font) arr[1];
            this.fontSize = (Float) arr[2];
            this.fillColor = (LDColor) arr[3];
            this.drawColor = (LDColor) arr[4];
            this.strokeWidth = (Float) arr[5];
            this.lineFeed = (Float) arr[6];
            this.verticalLine = (Boolean) arr[7];
            this.textAlign = (Integer) arr[8];
            this.cap = (Integer) arr[9];
            this.join = (Integer) arr[10];
            this.miterLimit = (Float) arr[11];
            this.dirty = (Boolean) arr[12];
        }
    }

    public static final class ResourceFile {
        final java.io.File srcFile;

        ResourceFile(final java.io.File srcFile) {
            this.srcFile = srcFile;
        }

        public java.io.File srcFile() {
            return srcFile;
        }
    }

    public interface Progress {
        boolean isCanceled();
    }

    public static final class MovieSoundLevel {
        final java.util.function.DoubleUnaryOperator sampler;

        public MovieSoundLevel(final java.util.function.DoubleUnaryOperator sampler) {
            this.sampler = sampler;
        }

        public float getLevel01(final double timeSec) {
            return (float) sampler.applyAsDouble(timeSec);
        }
    }

    public interface SoundTrackLike {
        int getSoundStartFrame();

        boolean isSoundMuted();
    }

    public static final class SceneTrack extends TrackSource implements SoundTrackLike {
        Id resourceGuid;
        boolean lastResetEffects;
        boolean workAreaReferenced;
        SceneTrackEffect sceneTrackEffect;
        int resourceSceneStartFrame;
        int resourceSceneEndFrame;
        int resourceSceneDuration;
        double timeRemapRangeMin;
        double timeRemapRangeMax;
        CSize resourceSceneSize = new CSize(0, 0);
        boolean soundMuted;
        int soundStartFrame;
        MovieSoundLevel movieSoundLevel = new MovieSoundLevel(t -> Math.min(1.0, Math.max(0.0, 0.25 + t * 0.5)));

        public SceneTrack() {
            super("scene-track", "", new int[0], new EffectManager());
            this.resourceGuid = null;
        }

        SceneTrack(final String guid, final String name, final String sceneGuid) {
            super(guid, name, new int[0], new EffectManager());
            this.resourceGuid = new Id(sceneGuid);
        }

        @Override
        public int getSoundStartFrame() {
            return soundStartFrame;
        }

        @Override
        public boolean isSoundMuted() {
            return soundMuted;
        }

        public MovieSoundLevel getSoundLevel(final Progress progress) {
            return movieSoundLevel;
        }

        public Id resourceGuid() {
            return resourceGuid;
        }

        public void replaceScene(final Id guid, final boolean resetEffects) {
            this.resourceGuid = guid;
            this.lastResetEffects = resetEffects;
            if (resetEffects) {
                removeTimeRemapEffect();
            }
        }

        public boolean isWorkAreaReferenced() {
            return workAreaReferenced;
        }

        public void setWorkAreaReferenced(final boolean referenced) {
            this.workAreaReferenced = referenced;
        }

        public boolean isTimeRemapped() {
            return sceneTrackEffect != null;
        }

        public int getResourceSceneStartFrame() {
            return resourceSceneStartFrame;
        }

        public int getResourceSceneEndFrame() {
            return resourceSceneEndFrame;
        }

        public int getResourceSceneDuration() {
            return resourceSceneDuration;
        }

        public double getTimeRemapRangeMin() {
            return timeRemapRangeMin;
        }

        public double getTimeRemapRangeMax() {
            return timeRemapRangeMax;
        }

        public CSize getResourceSceneSize() {
            return resourceSceneSize;
        }

        public void addTimeRemapEffect(final boolean updateDuration) {
            final SceneTrackEffect effect = new SceneTrackEffect();
            effect.attrFrameNo.track = this;
            this.sceneTrackEffect = effect;
            effectManager.addEffect(effect);
            if (updateDuration) {
                this.duration = resourceSceneEndFrame - start + 1;
            }
        }

        public void removeTimeRemapEffect() {
            if (sceneTrackEffect != null) {
                effectManager.removeEffect(sceneTrackEffect);
            }
            this.sceneTrackEffect = null;
        }

        public SceneTrackEffect sceneTrackEffect() {
            return sceneTrackEffect;
        }

        @Override
        Object snapshot() {
            return new Object[] {
                super.snapshot(),
                workAreaReferenced,
                sceneTrackEffect,
                resourceSceneStartFrame,
                resourceSceneEndFrame,
                resourceSceneDuration,
                timeRemapRangeMin,
                timeRemapRangeMax,
                resourceSceneSize
            };
        }

        @Override
        void restore(final Object snap) {
            final Object[] values = (Object[]) snap;
            super.restore(values[0]);
            workAreaReferenced = (Boolean) values[1];
            sceneTrackEffect = (SceneTrackEffect) values[2];
            resourceSceneStartFrame = (Integer) values[3];
            resourceSceneEndFrame = (Integer) values[4];
            resourceSceneDuration = (Integer) values[5];
            timeRemapRangeMin = (Double) values[6];
            timeRemapRangeMax = (Double) values[7];
            resourceSceneSize = (CSize) values[8];
            if (sceneTrackEffect == null) {
                effects().removeIf(effect -> effect instanceof SceneTrackEffect);
            } else if (!effects().contains(sceneTrackEffect)) {
                effectManager.addEffect(sceneTrackEffect);
            }
        }

        private List<Effect> effects() {
            return effectManager.effects;
        }
    }

    public static final class SceneTrackEffect extends Effect {
        final AttrF attrFrameNo;

        SceneTrackEffect() {
            this(new AttrF(
                    "sceneFrameNo",
                    "Scene Frame No",
                    "attr-guid-scene-remap",
                    new int[] {0},
                    Map.of(0, 0.0),
                    new MutableSequence(Map.of(0, CurveType.LINEAR), Map.of())));
        }

        private SceneTrackEffect(final AttrF attrFrameNo) {
            super("effect-scene-track", "Scene Track", attrFrameNo);
            this.attrFrameNo = attrFrameNo;
        }

        public AttrF attrFrameNo() {
            return attrFrameNo;
        }
    }

    public static final class CSize {
        int width;
        int height;

        public CSize(final int width, final int height) {
            this.width = width;
            this.height = height;
        }

        public int getWidth() {
            return width;
        }

        public int getHeight() {
            return height;
        }
    }

    public static class ImageTrack extends TrackSource {
        ResourceLinkedImage resource;
        boolean setImageCalled;
        boolean replaceResourceCalled;

        public ImageTrack() {
            super("image-track", "", new int[0], new EffectManager());
            this.duration = 0;
        }

        ImageTrack(final String guid, final String name, final int[] keyFrames, final EffectManager effectManager) {
            super(guid, name, keyFrames, effectManager);
            setupVisualHandler(new GVector2(0.0F, 0.0F), new GVector2(0.0F, 0.0F), new GVector2(1.0F, 1.0F));
        }

        public void setImage(final ResourceLinkedImage resource, final MovieInfo movieInfo, final GVector2 center) {
            this.resource = resource;
            this.setImageCalled = true;
            setupVisualHandler(center, new GVector2(0.0F, 0.0F), new GVector2(1.0F, 1.0F));
            this.duration = Math.max(1, (int) Math.round(movieInfo.fps() * 5.0));
        }

        public void replaceResource(final ResourceLinkedImage resource) {
            this.resource = resource;
            this.replaceResourceCalled = true;
        }
    }

    public static final class GuideImageTrack extends TrackSource {
        ResourceLinkedGuideImages resource;
        GuideImageDefaultEffect guideImageEffect;
        boolean setGuideImagesCalled;
        boolean replaceResourceCalled;

        public GuideImageTrack() {
            super("guide-image-track", "", new int[0], new EffectManager());
            this.duration = 0;
        }

        GuideImageTrack(final String guid, final String name) {
            super(guid, name, new int[0], new EffectManager());
            this.resource = new ResourceLinkedGuideImages();
            setupVisualHandler(new GVector2(0.0F, 0.0F), new GVector2(0.0F, 0.0F), new GVector2(1.0F, 1.0F));
            this.guideImageEffect = new GuideImageDefaultEffect(this);
            effectManager.addEffect(this.guideImageEffect);
        }

        public void setGuideImages(
                final ResourceLinkedGuideImages resource, final MovieInfo movieInfo, final GVector2 center) {
            this.resource = resource;
            this.setGuideImagesCalled = true;
            setupVisualHandler(center, new GVector2(0.0F, 0.0F), new GVector2(1.0F, 1.0F));
            this.duration = Math.max(1, (int) Math.round(movieInfo.fps() * 5.0));
        }

        public void replaceResource(final ResourceLinkedGuideImages resource) {
            this.resource = resource;
            this.replaceResourceCalled = true;
        }

        public GuideImageDefaultEffect guideImageEffect() {
            return guideImageEffect;
        }

        public void setGuideImageEffect(final GuideImageDefaultEffect effect) {
            this.guideImageEffect = effect;
        }

        public void simulateReinit() {
            if (resource == null) {
                throw new NullPointerException("GuideImageTrack resource is null during reinit");
            }
            if (guideImageEffect == null) {
                throw new NullPointerException("GuideImageTrack guideImageEffect is null during reinit");
            }
        }

        @Override
        Object snapshot() {
            return new Object[] {super.snapshot(), resource, guideImageEffect};
        }

        @Override
        void restore(final Object snap) {
            final Object[] arr = (Object[]) snap;
            super.restore(arr[0]);
            this.resource = (ResourceLinkedGuideImages) arr[1];
            this.guideImageEffect = (GuideImageDefaultEffect) arr[2];
        }
    }

    public static final class TextTrack extends TrackSource {
        TextLayer textLayer;
        boolean setLayoutCalled;

        public TextTrack() {
            super("text-track", "", new int[0], new EffectManager());
            this.duration = 0;
            this.textLayer = null;
        }

        TextTrack(final String guid, final String name, final int[] keyFrames) {
            this(guid, name, keyFrames, new EffectManager());
        }

        TextTrack(final String guid, final String name, final int[] keyFrames, final EffectManager effectManager) {
            super(guid, name, keyFrames, effectManager);
            this.textLayer = new TextLayer();
            setupVisualHandler(new GVector2(0.0F, 0.0F), new GVector2(0.0F, 0.0F), new GVector2(1.0F, 1.0F));
        }

        public TextLayer textLayer() {
            return textLayer;
        }

        public void setTextLayer(final TextLayer textLayer) {
            this.textLayer = textLayer;
        }

        public void setLayout(final MovieInfo movieInfo, final GVector2 center) {
            this.setLayoutCalled = true;
            setupVisualHandler(center, new GVector2(0.0F, 0.0F), new GVector2(1.0F, 1.0F));
            this.duration = Math.max(1, (int) Math.round(movieInfo.fps() * 5.0));
        }

        public void simulateCreateTrackInstance() {
            if (textLayer == null) {
                throw new NullPointerException("TextTrack textLayer is null during CMvTrack_Text_Instance.<init>");
            }
            if (visualEffect == null) {
                throw new NullPointerException("TextTrack visualEffect is null during CMvTrack_Text_Instance.<init>");
            }
        }

        @Override
        Object snapshot() {
            return new Object[] {
                super.snapshot(), textLayer, textLayer == null ? null : textLayer.snapshot(), setLayoutCalled
            };
        }

        @Override
        void restore(final Object snap) {
            final Object[] arr = (Object[]) snap;
            super.restore(arr[0]);
            this.textLayer = (TextLayer) arr[1];
            if (this.textLayer != null && arr[2] != null) {
                this.textLayer.restore(arr[2]);
            }
            this.setLayoutCalled = (Boolean) arr[3];
        }
    }

    public static final class Moc3Track extends TrackSource implements MotionExportableTrack {
        ResourceLinkedMoc3 resource;

        public Moc3Track(final SceneSource scene, final String name) {
            super(new TrackGuid().value(), name, new int[0], defaultMoc3Effects());
        }

        Moc3Track(final String guid, final String name) {
            super(guid, name, new int[0], defaultMoc3Effects());
        }

        private static EffectManager defaultMoc3Effects() {
            final EffectManager manager = new EffectManager();
            manager.effects.add(new EyeBlinkEffect(
                    "effect-moc3-eyeblink",
                    "EyeBlink",
                    java.util.List.of(new Id("live2dParam_ParamEyeLOpen")),
                    false,
                    false));
            manager.effects.add(new LipSyncEffect(
                    "effect-moc3-lipsync",
                    "LipSync",
                    java.util.List.of(new Id("live2dParam_ParamMouthOpenY")),
                    null,
                    false,
                    true));
            return manager;
        }

        @Override
        public EyeBlinkEffect eyeBlink() {
            for (Effect e : effectManager.effectList()) {
                if (e instanceof EyeBlinkEffect eb) {
                    return eb;
                }
            }
            return null;
        }

        @Override
        public LipSyncEffect lipSync() {
            for (Effect e : effectManager.effectList()) {
                if (e instanceof LipSyncEffect ls) {
                    return ls;
                }
            }
            return null;
        }

        @Override
        public ParamEffect keyParam() {
            for (Effect e : effectManager.effectList()) {
                if (e instanceof ParamEffect pe) {
                    return pe;
                }
            }
            return null;
        }

        public void setMoc3(final ResourceLinkedMoc3 resource) {
            this.resource = resource;
        }
    }

    public static final class SoundTrack extends TrackSource implements SoundTrackLike {
        ResourceLinkedSound resource;
        boolean setMovieCalled;
        boolean replaceResourceCalled;
        int resourceDurationFrames = 75;
        boolean soundMuted;
        int soundStartFrame;
        MovieSoundLevel movieSoundLevel = new MovieSoundLevel(t -> Math.min(1.0, Math.max(0.0, 0.2 + t * 0.4)));

        public SoundTrack() {
            super("sound-track", "", new int[0], new EffectManager());
            this.duration = 0;
        }

        SoundTrack(final String guid, final String name, final int[] keyFrames) {
            super(guid, name, keyFrames, new EffectManager());
            setupSoundHandler();
        }

        @Override
        public int getSoundStartFrame() {
            return soundStartFrame;
        }

        @Override
        public boolean isSoundMuted() {
            return soundMuted;
        }

        public MovieSoundLevel getSoundLevel(final Progress progress) {
            return movieSoundLevel;
        }

        public void setMovie(final ResourceLinkedSound resource, final MovieInfo movieInfo, final GVector2 center) {
            this.resource = resource;
            this.setMovieCalled = true;
            setupSoundHandler();
            this.duration = resourceDuration(movieInfo);
        }

        public int resourceDuration(final MovieInfo movieInfo) {
            return resourceDurationFrames;
        }

        public void replaceResource(final ResourceLinkedSound resource) {
            this.resource = resource;
            this.replaceResourceCalled = true;
        }
    }

    public static final class VisualDefaultEffect extends Effect {
        final GVector2 pos;
        final GVector2 rot;
        final GVector2 scale;
        AttrI attrFrameStep;

        VisualDefaultEffect(final GVector2 pos, final GVector2 rot, final GVector2 scale) {
            super("effect-visual-default", "Visual");
            this.pos = pos;
            this.rot = rot;
            this.scale = scale;
        }

        public AttrI attrFrameStep() {
            return attrFrameStep;
        }

        public void setAttrFrameStep(final AttrI attr) {
            this.attrFrameStep = attr;
        }
    }

    public static final class SoundDefaultEffect extends Effect {
        public AttrF attrVolume = new AttrF(
                "VOLUME",
                "Volume",
                "attr-sound-volume",
                new int[] {0},
                new TreeMap<>(Map.of(0, 0.0)),
                new MutableSequence(Map.of(), Map.of()));

        SoundDefaultEffect() {
            super("effect-sound-default", "Sound");
        }
    }

    public static final class GuideImageDefaultEffect extends Effect {
        final GuideImageTrack track;

        public GuideImageDefaultEffect(final GuideImageTrack track) {
            super("effect-guide-image-default", "GuideImage");
            this.track = track;
        }
    }

    public static final class EffectManager {
        final List<Effect> effects = new ArrayList<>();

        EffectManager(final Effect... effects) {
            this.effects.addAll(List.of(effects));
        }

        public Effect[] effectList() {
            return effects.toArray(new Effect[0]);
        }

        public void addEffect(final Effect effect) {
            effects.add(effect);
        }

        void removeEffect(final Effect effect) {
            effects.remove(effect);
        }
    }

    public static class Effect {
        final Id id;
        String name;
        boolean active = true;
        final Attr[] attrList;

        Effect(final String id, final String name, final Attr... attrs) {
            this.id = new Id(id);
            this.name = name;
            this.attrList = attrs;
        }

        public Id id() {
            return id;
        }

        public String name() {
            return name;
        }

        public void setName(final String name) {
            this.name = name;
        }

        public boolean active() {
            return active;
        }

        public void setActive(final boolean active) {
            this.active = active;
        }

        public Attr[] attrList() {
            return attrList;
        }

        Object snapshotAttrs() {
            final Attr[] current = attrList();
            final Object[] snaps = new Object[current.length];
            for (int i = 0; i < current.length; i++) {
                snaps[i] = current[i] == null ? null : current[i].snapshot();
            }
            return snaps;
        }

        void restoreAttrs(final Object raw) {
            if (!(raw instanceof Object[] snaps)) {
                return;
            }
            final Attr[] current = attrList();
            for (int i = 0; i < Math.min(current.length, snaps.length); i++) {
                if (current[i] != null && snaps[i] != null) {
                    current[i].restore(snaps[i]);
                }
            }
        }

        public Attr getAttr(final String attrId) {
            if (attrId == null) {
                return null;
            }
            for (final Attr attr : attrList) {
                if (attr != null && attrId.equals(attr.id().value())) {
                    return attr;
                }
            }
            return null;
        }
    }

    public static final class FormEditEffect extends Effect {
        boolean applyEditResult;
        boolean localFormAnimation;
        boolean flattenView;

        FormEditEffect(
                final String id,
                final String name,
                final boolean applyEditResult,
                final boolean localFormAnimation,
                final boolean flattenView) {
            super(id, name);
            this.applyEditResult = applyEditResult;
            this.localFormAnimation = localFormAnimation;
            this.flattenView = flattenView;
        }

        public boolean isApplyEditResult() {
            return applyEditResult;
        }

        public void setApplyEditResult(final boolean value) {
            this.applyEditResult = value;
        }

        public boolean isLocalFormAnimation() {
            return localFormAnimation;
        }

        public void setLocalFormAnimation(final boolean value) {
            this.localFormAnimation = value;
        }

        public boolean isFlattenView() {
            return flattenView;
        }

        public void setFlattenView(final boolean value) {
            this.flattenView = value;
        }
    }

    public static final class EyeBlinkEffect extends Effect {
        List<Id> paramAttrIds;
        public boolean invert;
        public boolean relative;
        AttrF blinkAttr;

        EyeBlinkEffect(
                final String id,
                final String name,
                final List<Id> paramAttrIds,
                final boolean invert,
                final boolean relative) {
            super(id, name);
            this.paramAttrIds = new ArrayList<>(paramAttrIds);
            this.invert = invert;
            this.relative = relative;
        }

        @Override
        public Attr[] attrList() {
            return blinkAttr != null ? new Attr[] {blinkAttr} : super.attrList();
        }

        public List<Id> paramAttrIds() {
            return paramAttrIds;
        }

        public void setParamAttrIds(final List<Id> ids) {
            this.paramAttrIds = new ArrayList<>(ids);
        }

        @Override
        public String name() {
            return super.name();
        }

        @Override
        public void setName(final String name) {
            super.setName(name);
        }
    }

    public static final class LipSyncEffect extends Effect {
        List<Id> paramAttrIds;
        public Id syncTrackGuid;
        boolean invert;
        boolean relative;
        final AttrF soundLevelAttr;
        boolean exposeSoundLevelInAttrList;

        LipSyncEffect(
                final String id,
                final String name,
                final List<Id> paramAttrIds,
                final Id syncTrackGuid,
                final boolean invert,
                final boolean relative) {
            this(
                    id,
                    name,
                    paramAttrIds,
                    syncTrackGuid,
                    invert,
                    relative,
                    new AttrF(
                            "SOUND_LEVEL",
                            "SoundLevel",
                            "attr-lip-sync-sound-level",
                            new int[0],
                            new TreeMap<>(),
                            new MutableSequence(Map.of(), Map.of())));
        }

        private LipSyncEffect(
                final String id,
                final String name,
                final List<Id> paramAttrIds,
                final Id syncTrackGuid,
                final boolean invert,
                final boolean relative,
                final AttrF soundLevelAttr) {
            super(id, name);
            this.paramAttrIds = new ArrayList<>(paramAttrIds);
            this.syncTrackGuid = syncTrackGuid;
            this.invert = invert;
            this.relative = relative;
            this.soundLevelAttr = soundLevelAttr;
        }

        @Override
        public Attr[] attrList() {
            return exposeSoundLevelInAttrList ? new Attr[] {soundLevelAttr} : super.attrList();
        }

        @Override
        public Attr getAttr(final String attrId) {
            if ("SOUND_LEVEL".equals(attrId)) {
                return soundLevelAttr;
            }
            return super.getAttr(attrId);
        }

        public static String attrSoundLevel() {
            return "SOUND_LEVEL";
        }

        public static int volumeTypeTrackOutput() {
            return 0;
        }

        public static int volumeTypeSoundSource() {
            return 1;
        }

        public List<Id> paramAttrIds() {
            return paramAttrIds;
        }

        public void setParamAttrIds(final List<Id> ids) {
            this.paramAttrIds = new ArrayList<>(ids);
        }

        @Override
        public String name() {
            return super.name();
        }

        @Override
        public void setName(final String name) {
            super.setName(name);
        }

        public boolean isInvert() {
            return invert;
        }

        public void setInvert(final boolean invert) {
            this.invert = invert;
        }

        public boolean isRelative() {
            return relative;
        }

        public void setRelative(final boolean relative) {
            this.relative = relative;
        }
    }

    public static final class ParamEffect extends Effect {
        final List<ParameterGroup> parameterGroups = new ArrayList<>();

        ParamEffect(final String id, final String name, final Attr... attrs) {
            super(id, name, attrs);
        }

        public List<ParameterGroup> parameterGroupList() {
            return parameterGroups;
        }
    }

    public static final class ParameterGroup {
        final Id id;
        final Id guid;
        boolean shyMode;
        boolean freezeMode;
        Boolean expanded = Boolean.TRUE;
        AttrI attrFrameStep;

        ParameterGroup(final String id, final String guid) {
            this.id = new Id(id);
            this.guid = new Id(guid);
        }

        public Id id() {
            return id;
        }

        public Id guid() {
            return guid;
        }

        public boolean isShyMode() {
            return shyMode;
        }

        public void setShyMode(final boolean shyMode) {
            this.shyMode = shyMode;
        }

        public boolean isFreezeMode() {
            return freezeMode;
        }

        public void setFreezeMode(final boolean freezeMode) {
            this.freezeMode = freezeMode;
        }

        public Boolean expanded() {
            return expanded;
        }

        public void setExpanded(final Boolean expanded) {
            this.expanded = expanded;
        }

        public AttrI attrFrameStep() {
            return attrFrameStep;
        }

        public AttrI getOrCreateFrameStepAttr() {
            if (attrFrameStep == null) {
                attrFrameStep = new AttrI("StepFrame", "StepFrame", "step-" + guid.value, new int[0], Map.of());
            }
            return attrFrameStep;
        }

        public void setFrameStepAttr(final AttrI attr) {
            this.attrFrameStep = attr;
        }

        public void deleteFrameStepAttr() {
            this.attrFrameStep = null;
        }
    }

    public static final class UndoAddOrRemoveStepFrame extends Undo {
        final ParameterGroup group;
        final AttrI attr;
        final boolean added;

        public UndoAddOrRemoveStepFrame(final ParameterGroup group, final AttrI attr, final boolean added) {
            this.group = group;
            this.attr = attr;
            this.added = added;
        }

        @Override
        public void undo() {
            if (added) {
                group.deleteFrameStepAttr();
            } else {
                group.setFrameStepAttr(attr);
            }
        }

        @Override
        public void redo() {
            if (added) {
                group.setFrameStepAttr(attr);
            } else {
                group.deleteFrameStepAttr();
            }
        }
    }

    public static final class PartsVisibleEffect extends Effect {
        PartsVisibleEffect(final String id, final String name, final Attr... attrs) {
            super(id, name, attrs);
        }
    }

    public static final class AdaptType {
        private static final AdaptType Undefined = new AdaptType("Undefined");
        private static final AdaptType Absolute = new AdaptType("Absolute");
        private static final AdaptType Relative = new AdaptType("Relative");
        private final String text;

        private AdaptType(final String text) {
            this.text = text;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof AdaptType that && java.util.Objects.equals(this.text, that.text);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hashCode(text);
        }
    }

    public static class Attr {
        public static final String OPTION_KEY_FADE_IN_MSEC = "FadeInMsec";
        public static final String OPTION_KEY_FADE_OUT_MSEC = "FadeOutMsec";
        final Id id;
        final String name;
        final Id guid;
        final TreeMap<Integer, Object> values;
        public final java.util.Map<String, Object> optionParam = new java.util.LinkedHashMap<>();
        TrackSource track;
        boolean active = true;
        boolean freezeMode = false;
        boolean externalFreeze = false;
        boolean shyMode = false;
        AdaptType adaptType = AdaptType.Undefined;
        boolean failWrites;

        Attr(
                final String id,
                final String name,
                final String guid,
                final int[] keyFrames,
                final Map<Integer, Object> values) {
            this.id = new Id(id);
            this.name = name;
            this.guid = new Id(guid);
            this.values = new TreeMap<>(values);
        }

        public Object getOptionParam(final String key) {
            return optionParam.get(key);
        }

        public void setOptionParam(final String key, final Object val) {
            failIfRequested();
            optionParam.put(key, val);
        }

        public void clearValue() {
            failIfRequested();
            values.clear();
        }

        public Id id() {
            return id;
        }

        public String name() {
            return name;
        }

        public Id guid() {
            return guid;
        }

        public boolean active() {
            return active;
        }

        public void setActive(final boolean value) {
            this.active = value;
        }

        public boolean editable() {
            return !freezeMode && !externalFreeze;
        }

        public boolean isFreezeMode() {
            return freezeMode;
        }

        public void setFreezeMode(final boolean value) {
            this.freezeMode = value;
        }

        public boolean isShyMode() {
            return shyMode;
        }

        public void setShyMode(final boolean value) {
            this.shyMode = value;
        }

        public AdaptType getAdaptType() {
            return adaptType;
        }

        public void setAdaptType(final AdaptType value) {
            this.adaptType = java.util.Objects.requireNonNull(value, "adaptType");
        }

        public int[] keyFrames() {
            return values.keySet().stream().mapToInt(Integer::intValue).toArray();
        }

        public Object value(final int frame) {
            return values.get(frame);
        }

        public TrackSource track() {
            return track;
        }

        public void setValueAuto(final int frame, final Object value) {
            failIfRequested();
            values.put(frame, value);
        }

        public void removeValueAuto(final int frame) {
            values.remove(frame);
        }

        void failIfRequested() {
            if (failWrites) {
                throw new IllegalStateException("host mutation rejected");
            }
        }

        Object snapshot() {
            return new Object[] {
                new TreeMap<>(values),
                active,
                freezeMode,
                new java.util.LinkedHashMap<>(optionParam),
                shyMode,
                adaptType
            };
        }

        void restore(final Object snapshot) {
            final Object[] state = (Object[]) snapshot;
            values.clear();
            @SuppressWarnings("unchecked")
            final TreeMap<Integer, Object> restored = (TreeMap<Integer, Object>) state[0];
            values.putAll(restored);
            this.active = (Boolean) state[1];
            this.freezeMode = (Boolean) state[2];
            optionParam.clear();
            @SuppressWarnings("unchecked")
            final java.util.Map<String, Object> restoredOptions = (java.util.Map<String, Object>) state[3];
            optionParam.putAll(restoredOptions);
            this.shyMode = (Boolean) state[4];
            this.adaptType = (AdaptType) state[5];
        }
    }

    public static final class AttrF extends Attr {
        final MutableSequence valueData;
        boolean readOnly;
        boolean repeat;
        double repeatMin = -30.0;
        double repeatMax = 30.0;

        AttrF(
                final String id,
                final String name,
                final String guid,
                final int[] keyFrames,
                final Map<Integer, Object> values,
                final MutableSequence valueData) {
            super(id, name, guid, keyFrames, values);
            this.valueData = valueData;
        }

        public MutableSequence valueData() {
            return valueData;
        }

        @Override
        public void clearValue() {
            super.clearValue();
            if (valueData != null) {
                valueData.clear();
            }
        }

        @Override
        public int[] keyFrames() {
            if (valueData != null && !valueData.doubleValues.isEmpty()) {
                return valueData.doubleValues.keySet().stream()
                        .mapToInt(Integer::intValue)
                        .toArray();
            }
            return super.keyFrames();
        }

        public boolean isReadOnly() {
            return readOnly;
        }

        public void setReadOnly(final boolean value) {
            this.readOnly = value;
        }

        public boolean isRepeat() {
            return repeat;
        }

        public void setRepeat(final boolean value) {
            this.repeat = value;
        }

        public double getRepeatMin() {
            return repeatMin;
        }

        public void setRepeatMin(final double value) {
            this.repeatMin = value;
        }

        public double getRepeatMax() {
            return repeatMax;
        }

        public void setRepeatMax(final double value) {
            this.repeatMax = value;
        }

        public void setValueAndCurveType(final int frame, final double value, final CurveType curveType) {
            failIfRequested();
            values.put(frame, value);
            valueData.curveTypes.put(frame, curveType);
            valueData.points.computeIfAbsent(
                    frame,
                    key -> new BezierPt(
                            new CtrlPt(frame - 5.0F, value, false), new CtrlPt(frame + 5.0F, value, false)));
        }

        @Override
        public void setValueAuto(final int frame, final Object value) {
            failIfRequested();
            values.put(frame, value);
            valueData.curveTypes.putIfAbsent(frame, CurveType.LINEAR);
            valueData.points.computeIfAbsent(
                    frame,
                    key -> new BezierPt(
                            new CtrlPt(frame - 5.0F, ((Number) value).doubleValue(), false),
                            new CtrlPt(frame + 5.0F, ((Number) value).doubleValue(), false)));
        }

        @Override
        public void removeValueAuto(final int frame) {
            values.remove(frame);
            valueData.curveTypes.remove(frame);
            valueData.points.remove(frame);
        }

        @Override
        Object snapshot() {
            return new Object[] {super.snapshot(), valueData.snapshot(), readOnly, repeat, repeatMin, repeatMax};
        }

        @Override
        void restore(final Object snapshot) {
            final Object[] state = (Object[]) snapshot;
            super.restore(state[0]);
            valueData.restore(state[1]);
            this.readOnly = (Boolean) state[2];
            this.repeat = (Boolean) state[3];
            this.repeatMin = (Double) state[4];
            this.repeatMax = (Double) state[5];
        }
    }

    public static final class AttrI extends Attr {
        AttrI(
                final String id,
                final String name,
                final String guid,
                final int[] keyFrames,
                final Map<Integer, Object> values) {
            super(id, name, guid, keyFrames, values);
        }

        public void setValueAuto(final int frame, final double value) {
            failIfRequested();
            values.put(frame, value);
        }
    }

    public static final class AttrPt extends Attr {
        final XyTnsSequence valueData;

        AttrPt(
                final String id,
                final String name,
                final String guid,
                final int[] keyFrames,
                final Map<Integer, Object> values) {
            super(id, name, guid, keyFrames, values);
            this.valueData = new XyTnsSequence();
            for (final int frame : this.values.keySet()) {
                this.valueData.points.put(frame, new PtTns(frame, false));
            }
        }

        public XyTnsSequence valueData() {
            return valueData;
        }

        public void setValueAuto(final int frame, final float x, final float y) {
            failIfRequested();
            values.put(frame, new GVector2(x, y));
            valueData.points.computeIfAbsent(frame, key -> new PtTns(key, false));
        }

        @Override
        public void removeValueAuto(final int frame) {
            values.remove(frame);
            valueData.points.remove(frame);
        }

        @Override
        Object snapshot() {
            return new Object[] {new TreeMap<>(values), valueData.snapshot(), active, freezeMode};
        }

        @Override
        void restore(final Object snapshot) {
            final Object[] state = (Object[]) snapshot;
            values.clear();
            @SuppressWarnings("unchecked")
            final TreeMap<Integer, Object> restored = (TreeMap<Integer, Object>) state[0];
            values.putAll(restored);
            valueData.restore(state[1]);
            this.active = (Boolean) state[2];
            this.freezeMode = (Boolean) state[3];
        }
    }

    public static final class XyTnsSequence {
        final Map<Integer, PtTns> points = new TreeMap<>();
        int dirtyCalls;

        public List<PtTns> points() {
            return new ArrayList<>(points.values());
        }

        public void setDirty() {
            dirtyCalls++;
        }

        Object snapshot() {
            final Map<Integer, PtTns> copies = new TreeMap<>();
            points.forEach((frame, pt) -> copies.put(frame, pt.copy()));
            return copies;
        }

        void restore(final Object snapshot) {
            points.clear();
            @SuppressWarnings("unchecked")
            final Map<Integer, PtTns> restored = (Map<Integer, PtTns>) snapshot;
            restored.forEach((frame, pt) -> points.put(frame, pt.copy()));
        }
    }

    public static final class PtTns {
        final int frame;
        boolean corner;

        PtTns(final int frame, final boolean corner) {
            this.frame = frame;
            this.corner = corner;
        }

        public int frame() {
            return frame;
        }

        public boolean isCorner() {
            return corner;
        }

        public void setCorner(final boolean corner) {
            this.corner = corner;
        }

        PtTns copy() {
            return new PtTns(frame, corner);
        }
    }

    public static final class MutableSequenceCompanion {
        public void optimizeCurve(final MutableSequence sequence, final Object progress) {
            sequence.optimizeCurveCount++;
            if (sequence.doubleValues.size() <= 2) {
                return;
            }
            final List<Map.Entry<Integer, Double>> entries = new ArrayList<>(sequence.doubleValues.entrySet());
            final Map<Integer, Double> fitted = new LinkedHashMap<>();
            fitted.put(entries.get(0).getKey(), entries.get(0).getValue());
            for (int i = 1; i < entries.size() - 1; i++) {
                final double prev = entries.get(i - 1).getValue();
                final double curr = entries.get(i).getValue();
                final double next = entries.get(i + 1).getValue();
                if (Math.abs(curr - 0.5 * (prev + next)) > 1e-4) {
                    fitted.put(entries.get(i).getKey(), curr);
                }
            }
            final Map.Entry<Integer, Double> last = entries.get(entries.size() - 1);
            fitted.put(last.getKey(), last.getValue());

            sequence.doubleValues.clear();
            sequence.points.clear();
            sequence.curveTypes.clear();
            final List<Map.Entry<Integer, Double>> fittedList = new ArrayList<>(fitted.entrySet());
            for (int i = 0; i < fittedList.size(); i++) {
                final int frame = fittedList.get(i).getKey();
                final double val = fittedList.get(i).getValue();
                sequence.doubleValues.put(frame, val);
                final CtrlPt prev = new CtrlPt(frame - 1.5F, val - 0.05, false);
                final CtrlPt next = new CtrlPt(frame + 1.5F, val + 0.05, false);
                sequence.points.put(frame, new BezierPt(frame, val, prev, next, false));
                if (i < fittedList.size() - 1) {
                    sequence.curveTypes.put(frame, CurveType.BEZIER);
                }
            }
        }
    }

    public static final class MutableSequence {
        public static final MutableSequenceCompanion Companion = new MutableSequenceCompanion();
        final Map<Integer, CurveType> curveTypes;
        final Map<Integer, BezierPt> points;
        final Map<Integer, Double> doubleValues = new TreeMap<>();
        int forceUpdates;
        int optimizeCurveCount;
        boolean failWrites;

        public MutableSequence(final Object attr, final double baseValue) {
            this.curveTypes = new LinkedHashMap<>();
            this.points = new LinkedHashMap<>();
        }

        MutableSequence(final Map<Integer, CurveType> curveTypes, final Map<Integer, BezierPt> points) {
            this.curveTypes = new LinkedHashMap<>(curveTypes);
            this.points = new LinkedHashMap<>(points);
        }

        public double getDoubleValue(final int frame) {
            return doubleValues.getOrDefault(frame, 0.0);
        }

        public void setDoubleValueAuto(final int frame, final double value) {
            if (failWrites) {
                throw new IllegalStateException("host mutation rejected");
            }
            doubleValues.put(frame, value);
            final BezierPt existing = points.get(frame);
            if (existing == null) {
                points.put(
                        frame,
                        new BezierPt(
                                frame,
                                value,
                                new CtrlPt(frame - 1.0F, value, false),
                                new CtrlPt(frame + 1.0F, value, false),
                                false));
            } else {
                existing.frame = frame;
                existing.value = value;
            }
        }

        public boolean removeDoubleValueAuto(final int frame) {
            if (failWrites) {
                throw new IllegalStateException("host mutation rejected");
            }
            points.remove(frame);
            curveTypes.remove(frame);
            return doubleValues.remove(frame) != null;
        }

        public void clear() {
            if (failWrites) {
                throw new IllegalStateException("host mutation rejected");
            }
            doubleValues.clear();
            points.clear();
            curveTypes.clear();
        }

        public BezierPt[] points() {
            final List<Integer> sortedFrames = new ArrayList<>(points.keySet());
            sortedFrames.sort(Integer::compareTo);
            final BezierPt[] result = new BezierPt[sortedFrames.size()];
            for (int i = 0; i < sortedFrames.size(); i++) {
                result[i] = points.get(sortedFrames.get(i));
            }
            return result;
        }

        public CurveType curveType(final int frame) {
            return curveTypes.get(frame);
        }

        public BezierPt point(final int frame) {
            return points.get(frame);
        }

        public void setCurveType(final int frame, final CurveType curveType) {
            if (failWrites) {
                throw new IllegalStateException("host mutation rejected");
            }
            curveTypes.put(frame, curveType);
        }

        public void forceUpdate() {
            forceUpdates++;
        }

        Object snapshot() {
            final Map<Integer, BezierPt> pointCopies = new LinkedHashMap<>();
            points.forEach((frame, point) -> pointCopies.put(
                    frame,
                    new BezierPt(
                            point.frame,
                            point.value,
                            point.prev() == null ? null : point.prev().copy(),
                            point.next() == null ? null : point.next().copy(),
                            point.forceFixSmoothHandle())));
            return new Object[] {new LinkedHashMap<>(curveTypes), pointCopies, new TreeMap<>(doubleValues)};
        }

        void restore(final Object snapshot) {
            final Object[] state = (Object[]) snapshot;
            curveTypes.clear();
            @SuppressWarnings("unchecked")
            final Map<Integer, CurveType> restoredTypes = (Map<Integer, CurveType>) state[0];
            curveTypes.putAll(restoredTypes);
            points.clear();
            @SuppressWarnings("unchecked")
            final Map<Integer, BezierPt> restoredPoints = (Map<Integer, BezierPt>) state[1];
            points.putAll(restoredPoints);
            doubleValues.clear();
            @SuppressWarnings("unchecked")
            final Map<Integer, Double> restoredDoubles = (Map<Integer, Double>) state[2];
            doubleValues.putAll(restoredDoubles);
        }
    }

    public static final class BezierPt {
        int frame;
        double value;
        final CtrlPt prev;
        final CtrlPt next;
        boolean forceFixSmoothHandle;

        BezierPt(final CtrlPt prev, final CtrlPt next) {
            this(0, 0.0, prev, next, false);
        }

        BezierPt(final CtrlPt prev, final CtrlPt next, final boolean forceFixSmoothHandle) {
            this(0, 0.0, prev, next, forceFixSmoothHandle);
        }

        BezierPt(
                final int frame,
                final double value,
                final CtrlPt prev,
                final CtrlPt next,
                final boolean forceFixSmoothHandle) {
            this.frame = frame;
            this.value = value;
            this.prev = prev;
            this.next = next;
            this.forceFixSmoothHandle = forceFixSmoothHandle;
        }

        public int pos() {
            return frame;
        }

        public double doubleValue() {
            return value;
        }

        public CtrlPt prev() {
            return prev;
        }

        public CtrlPt next() {
            return next;
        }

        public boolean forceFixSmoothHandle() {
            return forceFixSmoothHandle;
        }

        public void setForceFixSmoothHandle(final boolean value) {
            this.forceFixSmoothHandle = value;
        }
    }

    public static final class CtrlPt {
        float posF;
        double value;
        boolean corner;

        CtrlPt(final float posF, final double value, final boolean corner) {
            this.posF = posF;
            this.value = value;
            this.corner = corner;
        }

        public float posF() {
            return posF;
        }

        public double doubleValue() {
            return value;
        }

        public boolean corner() {
            return corner;
        }

        public void setPos(final float pos) {
            this.posF = pos;
        }

        public void setValue(final double newValue) {
            this.value = newValue;
        }

        public void setCorner(final boolean isCorner) {
            this.corner = isCorner;
        }

        CtrlPt copy() {
            return new CtrlPt(posF, value, corner);
        }
    }

    public enum CurveType {
        LINEAR,
        BEZIER,
        SMOOTH,
        STEP,
        INVERSE_STEP
    }

    public static final class ViewContext {}

    public static final class EvalFlags {
        final boolean includePreview;

        public EvalFlags(final boolean includePreview) {
            this.includePreview = includePreview;
        }
    }

    public static final class SceneTime {
        int frame;

        public int frame() {
            return frame;
        }

        public void frame(final int newFrame) {
            this.frame = newFrame;
        }
    }

    public static final class SceneInstance {
        final SceneTime currentTime = new SceneTime();
        final GroupTrackInstance rootTrack;

        SceneInstance(final SceneSource source) {
            final List<TrackInstance> children = new ArrayList<>();
            for (TrackSource child : source.rootTrack().childTracks()) {
                children.add(
                        child instanceof ModelTrack model ? new ModelTrackInstance(model) : new TrackInstance(child));
            }
            this.rootTrack = new GroupTrackInstance(source.rootTrack(), children);
        }

        public SceneTime currentTime() {
            return currentTime;
        }

        public GroupTrackInstance rootTrack() {
            return rootTrack;
        }

        public List<TrackInstance> allTracks() {
            return rootTrack.children;
        }
    }

    public static class TrackInstance {
        final TrackSource source;

        TrackInstance(final TrackSource source) {
            this.source = source;
        }

        public TrackSource source() {
            return source;
        }

        public void update(final Object viewContext, final SceneTime time, final EvalFlags flags) {}
    }

    public static final class GroupTrackInstance extends TrackInstance {
        final List<TrackInstance> children;

        GroupTrackInstance(final TrackSource source, final List<TrackInstance> children) {
            super(source);
            this.children = children;
        }

        @Override
        public void update(final Object viewContext, final SceneTime time, final EvalFlags flags) {
            for (TrackInstance child : children) {
                child.update(viewContext, time, flags);
            }
        }
    }

    public static final class ModelTrackInstance extends TrackInstance {
        final Model modelInstance = new Model();
        int evaluations;

        ModelTrackInstance(final TrackSource source) {
            super(source);
        }

        public Model modelInstance() {
            return modelInstance;
        }

        @Override
        public void update(final Object viewContext, final SceneTime time, final EvalFlags flags) {
            evaluations++;
            modelInstance.parameterSet().parameters().get(0).value = time.frame() * 0.5F;
        }
    }

    public static final class SelectedAttrRowInfo {
        final Id attrId;
        final List<Integer> keyframes;
        final List<Object> values;
        final List<Object> points;
        final List<Object> types;
        final List<Object> bezierHandles;
        final Object rangeMin;
        final Object rangeMax;
        final int orderNumber;

        public SelectedAttrRowInfo(
                final Id attrId,
                final List<Integer> keyframes,
                final List<Object> values,
                final List<Object> points,
                final List<Object> types,
                final List<Object> bezierHandles,
                final Object rangeMin,
                final Object rangeMax,
                final int orderNumber) {
            this.attrId = attrId;
            this.keyframes = keyframes;
            this.values = values;
            this.points = points;
            this.types = types;
            this.bezierHandles = bezierHandles;
            this.rangeMin = rangeMin;
            this.rangeMax = rangeMax;
            this.orderNumber = orderNumber;
        }

        public Id attrId() {
            return attrId;
        }

        public List<Integer> keyframes() {
            return keyframes;
        }

        public List<Object> values() {
            return values;
        }

        public List<Object> points() {
            return points;
        }

        public List<Object> types() {
            return types;
        }

        public List<Object> bezierHandles() {
            return bezierHandles;
        }

        public Object rangeMin() {
            return rangeMin;
        }

        public Object rangeMax() {
            return rangeMax;
        }

        public int orderNumber() {
            return orderNumber;
        }
    }

    public static final class CArrayList<E> extends ArrayList<E> {
        public CArrayList() {}
    }

    public static final class AnimationTemplateData {
        public final List<SelectedAttrRowInfo> rows;
        public final int start;
        public final int end;

        public AnimationTemplateData(final List<SelectedAttrRowInfo> rows, final int start, final int end) {
            this.rows = rows;
            this.start = start;
            this.end = end;
        }
    }
}
