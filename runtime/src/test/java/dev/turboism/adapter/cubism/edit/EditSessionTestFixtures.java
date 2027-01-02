package dev.turboism.adapter.cubism.edit;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.sdk.cubism.edit.EditAlphaBlend;
import dev.turboism.sdk.cubism.edit.EditColorBlend;
import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditSessionOptions;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.DocumentId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/** Shared scripted host, operation routing, and object graph for edit-session contracts. */
final class EditSessionTestFixtures {
    private EditSessionTestFixtures() {}

    static final DocumentId DOCUMENT = new DocumentId("document-1");

    static final class Fixture {
        final AtomicBoolean editScopeGate = new AtomicBoolean();
        final FakeOpsAccess access = new FakeOpsAccess();
        final FakeOpsHost host = new FakeOpsHost(access);
        final MeshSource mesh;
        final MeshSource other;
        final ArtPathSource artPath;
        final PartSource rootPart;
        final PartSource subPart;
        final GlueSource glue;
        final ParamSource paramSource;
        final WarpSource warp;
        final RotSource rot;
        final Group rootGroup;
        final Group childGroup;
        final RuntimeEditSessionManager manager = new RuntimeEditSessionManager(
                host,
                editScopeGate,
                context -> new EditSessionUiLock() {
                    @Override
                    public void engage(final boolean silent) {}

                    @Override
                    public void log(final String message) {}

                    @Override
                    public void progress(final double value) {}

                    @Override
                    public void disengage() {}
                },
                EditSessionRecoveries.PREFER_REVERT_WHEN_VERIFIED);

        Fixture() {
            mesh = new MeshSource("mesh1", "g-mesh");
            other = new MeshSource("other", "g-other");
            artPath = new ArtPathSource("path1", "g-path");
            rootPart = new PartSource("root-part", "g-root");
            rootPart.children.add(mesh);
            subPart = new PartSource("sub-part", "g-sub");
            subPart.parent = rootPart;
            glue = new GlueSource("glue1", "g-glue");
            paramSource = new ParamSource("AngleZ", "pg1", "Angle Z", 0.0, 0.0, 30.0);
            childGroup = new Group("group-a", "Group A");
            rootGroup = new Group("root-group", "Root");
            childGroup.parent = rootGroup;
            rootGroup.children.add(childGroup);
            rootGroup.children.add(paramSource);
            warp = new WarpSource("warp1", "g-warp");
            rot = new RotSource("rot1", "g-rot");
            rot.targetDeformer = warp;

            rootPart.name = "RootPartName";
            rootPart.enableDrawOrderGroup = true;
            rootPart.sketch = true;
            rootPart.clipGuids = new ArrayList<>(List.of(other.guid));
            rootPart.reverseMask = true;
            rootPart.colorBlend = COLOR_BLEND_VALUES[EditColorBlend.MULTIPLY.ordinal()];
            rootPart.alphaBlend = ALPHA_BLEND_VALUES[EditAlphaBlend.ATOP.ordinal()];
            final PartForm rootForm = new PartForm();
            rootForm.drawOrder = 7;
            rootForm.opacity = 0.5;
            rootForm.multiply = new FloatColor("#AABBCC");
            rootForm.screen = new FloatColor("#112233");
            rootPart.form = rootForm;
            subPart.name = "SubPartName";
            subPart.colorBlend = COLOR_BLEND_VALUES[EditColorBlend.NORMAL.ordinal()];
            subPart.alphaBlend = ALPHA_BLEND_VALUES[EditAlphaBlend.OVER.ordinal()];
            subPart.form = new PartForm();

            mesh.name = "MeshName";
            mesh.parent = subPart;
            mesh.targetDeformerId = warp.id;
            mesh.clipGuids = new ArrayList<>(List.of(other.guid));
            mesh.reverseMask = true;
            mesh.culling = true;
            mesh.positions = new float[] {0, 0, 1, 0, 0, 1, 1, 1};
            mesh.colorBlend = COLOR_BLEND_VALUES[EditColorBlend.ADD.ordinal()];
            mesh.alphaBlend = ALPHA_BLEND_VALUES[EditAlphaBlend.OUT.ordinal()];
            final DrawableForm meshForm = new DrawableForm();
            meshForm.drawOrder = 3;
            meshForm.opacity = 0.8;
            meshForm.multiply = new FloatColor("#102030");
            meshForm.screen = new FloatColor("#405060");
            mesh.form = meshForm;
            other.name = "OtherName";
            other.colorBlend = COLOR_BLEND_VALUES[EditColorBlend.NORMAL.ordinal()];
            other.alphaBlend = ALPHA_BLEND_VALUES[EditAlphaBlend.OVER.ordinal()];
            other.form = new DrawableForm();

            artPath.name = "ArtPathName";
            artPath.parent = subPart;
            artPath.targetDeformerId = warp.id;
            artPath.brushGuid = new HostGuid("brush-guid-1");
            artPath.curveType = "CUBIC_BEZIER";
            final ArtPathForm artPathForm = new ArtPathForm();
            artPathForm.opacity = 0.75;
            artPathForm.drawOrder = 420;
            artPathForm.points = List.of(new ArtPathPoint(), new ArtPathPoint(), new ArtPathPoint());
            artPath.form = artPathForm;

            warp.name = "WarpName";
            warp.parent = subPart;
            warp.col = 2;
            warp.row = 3;
            warp.extensions = new ArrayList<>(List.of(new BezierExt(3, 9, 9), new BezierExt(2, 4, 5)));
            final WarpForm warpForm = new WarpForm();
            warpForm.opacity = 0.25;
            warpForm.multiply = new FloatColor("#0A0B0C");
            warpForm.screen = new FloatColor("#0D0E0F");
            warpForm.positions = new float[] {
                10, 20, 0, 0, 50, 20,
                0, 0, 0, 0, 0, 0,
                0, 0, 0, 0, 0, 0,
                10, 60, 0, 0, 50, 60,
            };
            warp.form = warpForm;
            warp.keyforms.add(warpForm);

            rot.name = "RotName";
            rot.targetDeformerId = warp.id;
            rot.baseAngle = 10.0;
            final RotForm rotForm = new RotForm();
            rotForm.angle = 45.0;
            rotForm.scale = 1.5;
            rotForm.opacity = 0.75;
            rotForm.multiply = new FloatColor("#222222");
            rotForm.screen = new FloatColor("#333333");
            rotForm.originX = 3.0;
            rotForm.originY = 4.0;
            rot.form = rotForm;

            glue.name = "GlueName";
            glue.parent = subPart;
            final GlueForm glueForm = new GlueForm();
            glueForm.intensity = 0.65f;
            glue.form = glueForm;

            access.script(mesh, other, artPath, rootPart, subPart, glue, paramSource, rootGroup, List.of(warp, rot));
        }

        EditSession open() throws EditSessionException {
            return manager.open(host.binding, DOCUMENT, EditSessionOptions.defaults());
        }

        ParamSource addMorphParameter(final String id, final String guid) {
            final ParamSource morph = new ParamSource(id, guid, id, 0.0, 0.0, 1.0);
            morph.morphTarget = true;
            rootGroup.children.add(morph);
            access.paramSourcesByGuid.put(morph.guid, morph);
            access.params.add(new Param(morph));
            return morph;
        }
    }

    // ------------------------------------------------------------------
    // fake host object model
    // ------------------------------------------------------------------

    record HostId(String value) {}

    record HostGuid(String value) {}

    static class HostSource {
        HostId id;
        HostGuid guid;
        String name;
        Object handler = new Handler();
        Object grid = new KeyformGrid();
        MorphTargetSet morphTargetSet = new MorphTargetSet();
        final List<Object> keyforms = new ArrayList<>();
        Object targetDeformer;
        Object targetDeformerId;
        Object labelColor;
        Object parent;
        Object form;
        List<Object> extensions = new ArrayList<>();
        List<Object> clipGuids = new ArrayList<>();
        boolean enableDrawOrderGroup;
        boolean sketch;
        boolean offscreen;
        boolean reverseMask;
        boolean culling;
        float[] positions = new float[0];
        Object colorBlend;
        Object alphaBlend;

        HostSource(final String id, final String guid) {
            this.id = new HostId(id);
            this.guid = new HostGuid(guid);
            this.name = id;
        }
    }

    static final class KeyformBinding {
        final HostGuid paramGuid;
        final List<Float> keys = new ArrayList<>();
        final Map<Float, String> keyShapes = new java.util.LinkedHashMap<>();

        KeyformBinding(final HostGuid paramGuid, final float... initialKeys) {
            this.paramGuid = paramGuid;
            for (final float k : initialKeys) {
                this.keys.add(k);
                this.keyShapes.put(k, "shape@" + k);
            }
        }
    }

    static final class FakeForm {
        final HostGuid guid;
        final String shapeTag;

        FakeForm(final HostGuid guid, final String shapeTag) {
            this.guid = guid;
            this.shapeTag = shapeTag;
        }
    }

    static final class MorphTarget {
        HostGuid paramGuid;
        float keyValue;
        final HostGuid keyformGuid;

        MorphTarget(final HostGuid paramGuid, final float keyValue, final HostGuid keyformGuid) {
            this.paramGuid = paramGuid;
            this.keyValue = keyValue;
            this.keyformGuid = keyformGuid;
        }
    }

    static final class MorphConstraintSet {
        final List<HostGuid> removedParameters = new ArrayList<>();

        public void removeByMorphTargetParameter(final HostGuid paramGuid) {
            removedParameters.add(paramGuid);
        }
    }

    static final class MorphTargetSet {
        final List<MorphTarget> targets = new ArrayList<>();
        final MorphConstraintSet constraintSet = new MorphConstraintSet();
    }

    static final class FakeExtendedInterpolationExt {
        boolean enabled;
        final List<Object> normalForms = new ArrayList<>();
        final List<Object> morphForms = new ArrayList<>();
        int setupCalls;
        int updateCalls;
        final List<String> events = new ArrayList<>();

        FakeExtendedInterpolationExt() {}

        FakeExtendedInterpolationExt(final boolean enabled) {
            this.enabled = enabled;
        }
    }

    static final class KeyformGrid {
        final List<KeyformBinding> bindings = new ArrayList<>();

        KeyformBinding find(final HostGuid guid) {
            for (final KeyformBinding binding : bindings) {
                if (binding.paramGuid.equals(guid)) {
                    return binding;
                }
            }
            return null;
        }
    }

    static final class MeshSource extends HostSource {
        MeshSource(final String id, final String guid) {
            super(id, guid);
        }
    }

    static final class PartSource extends HostSource {
        final List<Object> children = new ArrayList<>();
        int defaultOrder;

        PartSource(final String id, final String guid) {
            super(id, guid);
            handler = new PartHandler(this);
            morphTargetSet = null;
        }
    }

    static final class WarpSource extends HostSource {
        int col;
        int row;

        WarpSource(final String id, final String guid) {
            super(id, guid);
        }
    }

    static final class RotSource extends HostSource {
        double baseAngle;

        RotSource(final String id, final String guid) {
            super(id, guid);
        }
    }

    static final class GlueSource extends HostSource {
        GlueSource(final String id, final String guid) {
            super(id, guid);
            morphTargetSet = null;
        }
    }

    static final class ArtPathSource extends HostSource {
        Object brushGuid;
        Object curveType;
        String userData;

        ArtPathSource(final String id, final String guid) {
            super(id, guid);
        }
    }

    static final class ArtPathForm extends DrawableForm {
        List<Object> points = List.of();
    }

    static final class ArtPathPoint {}

    /** Fake {@code CGlueForm}: only the verified {@code getIntensity} member is scripted. */
    static final class GlueForm {
        float intensity;
    }

    /** A live model instance: {@code *.source} resolves back to the scripted source. */
    static class HostInstance {
        final HostSource source;

        HostInstance(final HostSource source) {
            this.source = source;
        }
    }

    static final class PartInstance extends HostInstance {
        PartInstance(final HostSource source) {
            super(source);
        }
    }

    static final class MeshInstance extends HostInstance {
        MeshInstance(final HostSource source) {
            super(source);
        }
    }

    static final class WarpInstance extends HostInstance {
        WarpInstance(final HostSource source) {
            super(source);
        }
    }

    static final class RotInstance extends HostInstance {
        RotInstance(final HostSource source) {
            super(source);
        }
    }

    static final class GlueInstance extends HostInstance {
        GlueInstance(final HostSource source) {
            super(source);
        }
    }

    static final class ArtPathInstance extends HostInstance {
        ArtPathInstance(final HostSource source) {
            super(source);
        }
    }

    /** Fake {@code CFloatColor}. */
    static final class FloatColor {
        final String hex;
        float r;
        float g;
        float b;
        float a = 1.0f;

        FloatColor(final String hex) {
            this.hex = hex;
        }
    }

    /** Fake {@code CWarpDeformerBezierExtension}. */
    static final class BezierExt {
        final int editLevel;
        int col;
        int row;

        BezierExt(final int editLevel, final int col, final int row) {
            this.editLevel = editLevel;
            this.col = col;
            this.row = row;
        }
    }

    static final class PartForm {
        int drawOrder;
        double opacity;
        Object multiply = new FloatColor("#FFFFFF");
        Object screen = new FloatColor("#000000");
    }

    static class DrawableForm {
        int drawOrder;
        double opacity;
        Object multiply;
        Object screen;
        float[] positions;
    }

    static class DeformerForm {
        double opacity;
        Object multiply;
        Object screen;
    }

    static final class WarpForm extends DeformerForm {
        float[] positions = new float[0];
    }

    static final class RotForm extends DeformerForm {
        double angle;
        double scale;
        double originX;
        double originY;
    }

    /** Host {@code ColorComposition} constants, in the 5.3.x declaration order. */
    static final Object[] COLOR_BLEND_VALUES;

    /** Host {@code AlphaComposition} constants, in declaration order. */
    static final Object[] ALPHA_BLEND_VALUES;

    static {
        COLOR_BLEND_VALUES = new Object[EditColorBlend.values().length];
        for (int i = 0; i < COLOR_BLEND_VALUES.length; i++) {
            COLOR_BLEND_VALUES[i] = new Object();
        }
        ALPHA_BLEND_VALUES = new Object[EditAlphaBlend.values().length];
        for (int i = 0; i < ALPHA_BLEND_VALUES.length; i++) {
            ALPHA_BLEND_VALUES[i] = new Object();
        }
    }

    static final class Handler {}

    static final class PartHandler {
        final PartSource owner;

        PartHandler(final PartSource owner) {
            this.owner = owner;
        }
    }

    static final class GroupHandler {
        final Group owner;

        GroupHandler(final Group owner) {
            this.owner = owner;
        }
    }

    static final class LabelColor {}

    static final class Param {
        final ParamSource source;
        float value;

        Param(final ParamSource source) {
            this.source = source;
        }
    }

    static final class ParamSource {
        final HostId id;
        final HostGuid guid;
        final String name;
        final double minimum;
        final double defaultValue;
        final double maximum;
        boolean morphTarget;

        ParamSource(
                final String id,
                final String guid,
                final String name,
                final double minimum,
                final double defaultValue,
                final double maximum) {
            this.id = new HostId(id);
            this.guid = new HostGuid(guid);
            this.name = name;
            this.minimum = minimum;
            this.defaultValue = defaultValue;
            this.maximum = maximum;
        }
    }

    static final class Group {
        HostId id;
        final HostGuid guid;
        String name;
        Group parent;
        final GroupHandler handler;
        final List<Object> children = new ArrayList<>();

        Group(final String id, final String name) {
            this.id = new HostId(id);
            this.guid = new HostGuid("g-" + id);
            this.name = name;
            this.handler = new GroupHandler(this);
        }
    }

    // ------------------------------------------------------------------
    // scripted member surface
    // ------------------------------------------------------------------

    /**
     * Scripted {@link EditSessionOpsAccess}: member calls dispatch through an alias handler
     * table and every call is recorded. {@code authorizesFeature} admits everything unless a
     * capability is explicitly denied — the fail-closed tests assert no member call survives a
     * denied gate.
     */
    static final class UndoRedoEntry implements Runnable {
        private final Runnable undoAction;
        private final Runnable redoAction;

        UndoRedoEntry(final Runnable undoAction, final Runnable redoAction) {
            this.undoAction = undoAction;
            this.redoAction = redoAction;
        }

        @Override
        public void run() {
            undoAction.run();
        }

        void redo() {
            redoAction.run();
        }
    }

    static final class FakeOpsAccess implements EditSessionOpsAccess {
        record Call(String alias, Object target, List<Object> arguments) {}

        final Object document = new Object();
        final Object modelSource = new Object();
        final Object model = new Object();
        final Object app = new Object();
        final Object mainFrame = new Object();
        final Object palette = new Object();
        final Object paletteView = new Object();
        final Object operation = new Object();
        final Object validator = new Object();
        final Object updateManager = new Object();
        final Object pack = new Object();
        final Object modelHandler = new Object();
        final Object paramSet = new Object();
        Param param;
        final List<Param> params = new ArrayList<>();
        final Object undo = new Object();
        final Object selector = new Object();
        final Object morphAuthoringUtils = new Object();
        final Object morphTargetUtils = new Object();
        final Map<HostGuid, ParamSource> paramSourcesByGuid = new HashMap<>();
        final List<Runnable> undoReplayListeners = new ArrayList<>();
        final List<Object> deformerInstances = new ArrayList<>();
        int nextMorphFormId = 1;
        int nextDeformerGuid = 1;
        final List<Object> objects = new ArrayList<>();
        final List<Object> artPaths = new ArrayList<>();
        final List<Object> glues = new ArrayList<>();
        final List<Runnable> recordedUndos = new ArrayList<>();
        final List<UndoRedoEntry> undoneEntries = new ArrayList<>();
        List<Object> deformers = new ArrayList<>();
        List<Object> selectionGuids = List.of();

        final Map<String, BiFunction<Object, Object[], Object>> handlers = new HashMap<>();
        final Map<String, java.util.function.Function<Object[], Object>> staticHandlers = new HashMap<>();
        final Map<String, java.util.function.Function<Object[], Object>> constructorHandlers = new HashMap<>();
        final Map<String, Predicate<Object>> instanceChecks = new HashMap<>();
        final Map<String, Object> staticFields = new HashMap<>();
        final List<Call> calls = new ArrayList<>();
        boolean denyAll;
        final Set<String> denied = new HashSet<>();
        final Set<String> deniedAliases = new HashSet<>();

        void script(
                final HostSource mesh,
                final HostSource other,
                final HostSource artPath,
                final PartSource rootPart,
                final PartSource subPart,
                final GlueSource glue,
                final ParamSource paramSource,
                final Group rootGroup,
                final List<Object> deformerList) {
            objects.add(mesh);
            objects.add(other);
            objects.add(rootPart);
            objects.add(subPart);
            objects.addAll(deformerList);
            deformers = new ArrayList<>(deformerList);
            artPaths.add(artPath);
            glues.add(glue);
            param = new Param(paramSource);
            params.add(param);
            paramSourcesByGuid.put(paramSource.guid, paramSource);

            final List<Object> partInstances = List.of(new PartInstance(rootPart), new PartInstance(subPart));
            final List<Object> meshInstances = List.of(new MeshInstance(mesh), new MeshInstance(other));
            for (final Object deformer : deformerList) {
                deformerInstances.add(
                        deformer instanceof WarpSource
                                ? new WarpInstance((HostSource) deformer)
                                : new RotInstance((HostSource) deformer));
            }
            final Map<String, Object> instancesById = new HashMap<>();
            instancesById.put(glue.id.value(), new GlueInstance(glue));
            instancesById.put(artPath.id.value(), new ArtPathInstance(artPath));

            on("cubism.editor-model.model-source.all-objects", (t, a) -> objects);
            on("cubism.editor-model.model-source.all-deformers", (t, a) -> deformers);
            on("cubism.editor-model.model-source.all-art-meshes", (t, a) -> List.of(mesh, other));
            on("cubism.editor-model.model-source.all-art-paths", (t, a) -> artPaths);
            on("cubism.editor-model.model-source.all-glues", (t, a) -> glues);
            on("cubism.editor-model.model.get-object", (t, a) -> instancesById.get(((HostId) a[0]).value()));
            on("cubism.editor-model.model-source.parts", (t, a) -> List.of(rootPart, subPart));
            on("cubism.editor-model.model-source.root-part", (t, a) -> rootPart);
            on("cubism.editor-model.model-source.root-parameter-group", (t, a) -> rootGroup);
            on("cubism.editor-model.model-source.handler", (t, a) -> modelHandler);
            on("cubism.editor-model.model-source.update-instances", (t, a) -> null);
            on("cubism.editor-model.model.parameter-set", (t, a) -> paramSet);
            on("cubism.editor-model.parameter-set.parameters", (t, a) -> params);
            on("cubism.editor-model.parameter.source", (t, a) -> ((Param) t).source);
            on("cubism.editor-model.parameter.value", (t, a) -> Float.valueOf(((Param) t).value));
            on("cubism.editor-model.parameter-operation.set-value", (t, a) -> {
                final float val = ((Number) a[1]).floatValue();
                if (a[0] instanceof Param p) {
                    p.value = val;
                } else {
                    for (final Param p : params) {
                        if (p.source == a[0]) {
                            p.value = val;
                            return null;
                        }
                    }
                    param.value = val;
                }
                return null;
            });
            on("cubism.editor-model.parameter-source.id", (t, a) -> ((ParamSource) t).id);
            on("cubism.editor-model.parameter-source.guid", (t, a) -> ((ParamSource) t).guid);
            on("cubism.editor-model.parameter-source.name", (t, a) -> ((ParamSource) t).name);
            on("cubism.editor-model.parameter-source.minimum", (t, a) -> ((ParamSource) t).minimum);
            on("cubism.editor-model.parameter-source.default", (t, a) -> ((ParamSource) t).defaultValue);
            on("cubism.editor-model.parameter-source.maximum", (t, a) -> ((ParamSource) t).maximum);
            on("cubism.editor-model.parameter-source.repeat", (t, a) -> Boolean.FALSE);
            on(
                    "cubism.editor-model.parameter-source.morph-target",
                    (t, a) -> Boolean.valueOf(((ParamSource) t).morphTarget));
            on("cubism.editor-model.parameter-controllable-source.id", (t, a) -> ((HostSource) t).id);
            on("cubism.editor-model.parameter-controllable-source.guid", (t, a) -> ((HostSource) t).guid);
            on("cubism.editor-model.parameter-controllable-source.local-name", (t, a) -> ((HostSource) t).name);
            on("cubism.editor-model.parameter-controllable-source.handler", (t, a) -> ((HostSource) t).handler);
            on(
                    "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                    (t, a) -> ((HostSource) t).targetDeformer);
            on("cubism.editor-model.parameter-controllable-source.label-color", (t, a) -> ((HostSource) t).labelColor);
            on("cubism.editor-model.parameter-controllable-source.name-or-id-string", (t, a) -> ((HostSource) t).name);
            on(
                    "cubism.editor-model.parameter-controllable-source.target-deformer-id",
                    (t, a) -> ((HostSource) t).targetDeformerId);
            on("cubism.editor-model.parameter-controllable-source.extensions", (t, a) -> ((HostSource) t).extensions);
            on("cubism.editor-model.parameter-controllable-source.add-extension", (t, a) -> {
                final HostSource hs = (HostSource) t;
                final Object ext = a[0];
                final int idx = a.length > 1 && a[1] instanceof Number n ? n.intValue() : -1;
                if (idx >= 0 && idx <= hs.extensions.size()) {
                    hs.extensions.add(idx, ext);
                } else {
                    hs.extensions.add(ext);
                }
                return null;
            });
            on("cubism.editor-model.parameter-controllable-source.set-target-deformer-guid", (t, a) -> {
                final HostSource hs = (HostSource) t;
                final HostGuid targetGuid = (HostGuid) a[0];
                hs.targetDeformer = null;
                for (final Object d : deformers) {
                    if (d instanceof HostSource ds && targetGuid != null && targetGuid.equals(ds.guid)) {
                        hs.targetDeformer = ds;
                        hs.targetDeformerId = ds.id;
                        break;
                    }
                }
                return null;
            });
            on("cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid", (t, a) -> undo);
            on("cubism.editor-model.art-mesh-form.positions", (t, a) -> ((DrawableForm) t).positions);
            on(
                    "cubism.editor-model.parameter-controllable.interpolated-form",
                    (t, a) -> ((HostInstance) t).source.form);
            on("cubism.editor-model.part-source.parent", (t, a) -> ((HostSource) t).parent);
            on("cubism.editor-model.float-color.hex-rgb", (t, a) -> ((FloatColor) t).hex);
            on("cubism.editor-model.float-color.red", (t, a) -> Float.valueOf(((FloatColor) t).r));
            on("cubism.editor-model.float-color.green", (t, a) -> Float.valueOf(((FloatColor) t).g));
            on("cubism.editor-model.float-color.blue", (t, a) -> Float.valueOf(((FloatColor) t).b));
            on("cubism.editor-model.float-color.alpha", (t, a) -> Float.valueOf(((FloatColor) t).a));
            on("cubism.editor-model.float-color.set-red", (t, a) -> {
                ((FloatColor) t).r = ((Number) a[0]).floatValue();
                return null;
            });
            on("cubism.editor-model.float-color.set-green", (t, a) -> {
                ((FloatColor) t).g = ((Number) a[0]).floatValue();
                return null;
            });
            on("cubism.editor-model.float-color.set-blue", (t, a) -> {
                ((FloatColor) t).b = ((Number) a[0]).floatValue();
                return null;
            });
            on("cubism.editor-model.float-color.set-alpha", (t, a) -> {
                ((FloatColor) t).a = ((Number) a[0]).floatValue();
                return null;
            });
            on("cubism.editor-model.id-list.clear", (t, a) -> {
                ((List<?>) t).clear();
                return null;
            });
            on("cubism.editor-model.id-list.add-all", (t, a) -> {
                @SuppressWarnings("unchecked")
                final List<Object> list = (List<Object>) t;
                list.addAll((java.util.Collection<?>) a[0]);
                return Boolean.TRUE;
            });
            on("cubism.editor-model.model-source.target-version", (t, a) -> Integer.valueOf(50302));
            on("cubism.editor-model.target-version.number", (t, a) -> t);
            on("cubism.editor-model.part.current-keyform", (t, a) -> ((HostInstance) t).source.form);
            on("cubism.editor-model.art-mesh.current-keyform", (t, a) -> ((HostInstance) t).source.form);
            on("cubism.editor-model.deformer.current-keyform", (t, a) -> ((HostInstance) t).source.form);
            on("cubism.editor-model.part-form.set-draw-order", (t, a) -> {
                ((PartForm) t).drawOrder = ((Number) a[0]).intValue();
                return null;
            });
            on("cubism.editor-model.part-form.set-opacity", (t, a) -> {
                ((PartForm) t).opacity = ((Number) a[0]).floatValue();
                return null;
            });
            on("cubism.editor-model.drawable-form.set-draw-order", (t, a) -> {
                ((DrawableForm) t).drawOrder = ((Number) a[0]).intValue();
                return null;
            });
            on("cubism.editor-model.drawable-form.set-opacity", (t, a) -> {
                ((DrawableForm) t).opacity = ((Number) a[0]).floatValue();
                return null;
            });
            on("cubism.editor-model.deformer-form.set-opacity", (t, a) -> {
                ((DeformerForm) t).opacity = ((Number) a[0]).floatValue();
                return null;
            });
            on("cubism.editor-model.rotation-form.set-angle", (t, a) -> {
                ((RotForm) t).angle = ((Number) a[0]).floatValue();
                return null;
            });
            on("cubism.editor-model.rotation-form.set-scale", (t, a) -> {
                ((RotForm) t).scale = ((Number) a[0]).floatValue();
                return null;
            });
            on("cubism.editor-model.part-source.set-enable-draw-order-group", (t, a) -> {
                ((HostSource) t).enableDrawOrderGroup = (Boolean) a[0];
                return null;
            });
            on("cubism.editor-model.part-source.set-use-offscreen", (t, a) -> {
                ((HostSource) t).offscreen = (Boolean) a[0];
                return null;
            });
            on("cubism.editor-model.part-source.set-invert-clipping-mask", (t, a) -> {
                ((HostSource) t).reverseMask = (Boolean) a[0];
                return null;
            });
            on("cubism.editor-model.part-source.set-color-composition", (t, a) -> {
                ((HostSource) t).colorBlend = a[0];
                return null;
            });
            on("cubism.editor-model.part-source.set-alpha-composition", (t, a) -> {
                ((HostSource) t).alphaBlend = a[0];
                return null;
            });
            on("cubism.editor-model.part-source.set-sketch", (t, a) -> {
                ((HostSource) t).sketch = (Boolean) a[0];
                return null;
            });
            on("cubism.editor-model.part-source.remove-child", (t, a) -> {
                final PartSource parent = (PartSource) t;
                final boolean removed = parent.children.remove(a[0]);
                if (a[0] instanceof HostSource child && child.parent == parent) {
                    child.parent = null;
                }
                return Boolean.valueOf(removed);
            });
            on("cubism.editor-model.art-mesh-source.set-color-composition", (t, a) -> {
                ((HostSource) t).colorBlend = a[0];
                return null;
            });
            on("cubism.editor-model.art-mesh-source.set-alpha-composition", (t, a) -> {
                ((HostSource) t).alphaBlend = a[0];
                return null;
            });
            on("cubism.editor-model.warp-bezier-extension.set-bezier-col", (t, a) -> {
                ((BezierExt) t).col = ((Number) a[0]).intValue();
                return null;
            });
            on("cubism.editor-model.warp-bezier-extension.set-bezier-row", (t, a) -> {
                ((BezierExt) t).row = ((Number) a[0]).intValue();
                return null;
            });
            on("cubism.editor-model.warp-source.set-col", (t, a) -> {
                ((WarpSource) t).col = ((Number) a[0]).intValue();
                return null;
            });
            on("cubism.editor-model.warp-source.set-row", (t, a) -> {
                ((WarpSource) t).row = ((Number) a[0]).intValue();
                return null;
            });
            on("cubism.editor-model.warp-source.set-quad-transform", (t, a) -> null);
            on("cubism.editor-model.warp-source.keyforms", (t, a) -> ((WarpSource) t).keyforms);
            on("cubism.editor-model.warp-form.set-positions", (t, a) -> {
                ((WarpForm) t).positions = (float[]) a[0];
                return null;
            });
            on("cubism.editor-model.form.set-updated", (t, a) -> null);
            on("cubism.editor-model.deformer-source.set-updated-flag", (t, a) -> null);
            on("cubism.editor-model.modeling-document.selector", (t, a) -> selector);
            on("cubism.editor-model.selector.clear-sub-selection", (t, a) -> null);
            on(
                    "cubism.editor-model.extended-interpolation.enabled",
                    (t, a) -> ((FakeExtendedInterpolationExt) t).enabled);
            on(
                    "cubism.editor-model.extended-interpolation.forms",
                    (t, a) -> ((FakeExtendedInterpolationExt) t).normalForms);
            on(
                    "cubism.editor-model.extended-interpolation.morph-forms",
                    (t, a) -> ((FakeExtendedInterpolationExt) t).morphForms);
            on("cubism.editor-model.deformer-source.set-id", (t, a) -> {
                ((HostSource) t).id = (HostId) a[0];
                return null;
            });
            on("cubism.editor-model.deformer-source.set-guid", (t, a) -> {
                ((HostSource) t).guid = (HostGuid) a[0];
                return null;
            });
            on("cubism.editor-model.deformer-source.set-target-deformer-id", (t, a) -> {
                ((HostSource) t).targetDeformerId = a[0];
                return null;
            });
            on("cubism.editor-model.glue-source.set-id", (t, a) -> {
                ((HostSource) t).id = (HostId) a[0];
                return null;
            });
            on("cubism.editor-model.glue-form.set-intensity", (t, a) -> {
                ((GlueForm) t).intensity = ((Number) a[0]).floatValue();
                return null;
            });
            on(
                    "cubism.editor-model.part-source.enable-draw-order-group",
                    (t, a) -> ((HostSource) t).enableDrawOrderGroup);
            on("cubism.editor-model.part-source.sketch", (t, a) -> ((HostSource) t).sketch);
            on("cubism.editor-model.part-source.use-offscreen", (t, a) -> ((HostSource) t).offscreen);
            on("cubism.editor-model.part-source.clip-guid-list", (t, a) -> ((HostSource) t).clipGuids);
            on("cubism.editor-model.part-source.invert-clipping-mask", (t, a) -> ((HostSource) t).reverseMask);
            on("cubism.editor-model.part-source.color-composition", (t, a) -> ((HostSource) t).colorBlend);
            on("cubism.editor-model.part-source.alpha-composition", (t, a) -> ((HostSource) t).alphaBlend);
            on("cubism.editor-model.part-form.draw-order", (t, a) -> ((PartForm) t).drawOrder);
            on("cubism.editor-model.part-form.opacity", (t, a) -> ((PartForm) t).opacity);
            on("cubism.editor-model.part-form.multiply-color", (t, a) -> ((PartForm) t).multiply);
            on("cubism.editor-model.part-form.screen-color", (t, a) -> ((PartForm) t).screen);
            on("cubism.editor-model.art-mesh-source.clip-guid-list", (t, a) -> ((HostSource) t).clipGuids);
            on("cubism.editor-model.art-mesh-source.inverted-mask", (t, a) -> ((HostSource) t).reverseMask);
            on("cubism.editor-model.art-mesh-source.color-composition", (t, a) -> ((HostSource) t).colorBlend);
            on("cubism.editor-model.art-mesh-source.alpha-composition", (t, a) -> ((HostSource) t).alphaBlend);
            on("cubism.editor-model.art-mesh-source.culling", (t, a) -> ((HostSource) t).culling);
            on("cubism.editor-model.art-mesh-source.positions", (t, a) -> ((HostSource) t).positions);
            on("cubism.editor-model.drawable-form.draw-order", (t, a) -> ((DrawableForm) t).drawOrder);
            on("cubism.editor-model.drawable-form.opacity", (t, a) -> ((DrawableForm) t).opacity);
            on("cubism.editor-model.drawable-form.multiply-color", (t, a) -> ((DrawableForm) t).multiply);
            on("cubism.editor-model.drawable-form.screen-color", (t, a) -> ((DrawableForm) t).screen);
            on("cubism.editor-model.warp-source.col", (t, a) -> ((WarpSource) t).col);
            on("cubism.editor-model.warp-source.row", (t, a) -> ((WarpSource) t).row);
            on("cubism.editor-model.warp-form.positions", (t, a) -> ((WarpForm) t).positions);
            on("cubism.editor-model.deformer-form.opacity", (t, a) -> ((DeformerForm) t).opacity);
            on("cubism.editor-model.deformer-form.multiply-color", (t, a) -> ((DeformerForm) t).multiply);
            on("cubism.editor-model.deformer-form.screen-color", (t, a) -> ((DeformerForm) t).screen);
            on("cubism.editor-model.warp-bezier-extension.edit-level", (t, a) -> ((BezierExt) t).editLevel);
            on("cubism.editor-model.warp-bezier-extension.bezier-col", (t, a) -> ((BezierExt) t).col);
            on("cubism.editor-model.warp-bezier-extension.bezier-row", (t, a) -> ((BezierExt) t).row);
            on("cubism.editor-model.rotation-form.angle", (t, a) -> ((RotForm) t).angle);
            on("cubism.editor-model.rotation-form.scale", (t, a) -> ((RotForm) t).scale);
            on("cubism.editor-model.rotation-form.origin-x", (t, a) -> ((RotForm) t).originX);
            on("cubism.editor-model.rotation-form.origin-y", (t, a) -> ((RotForm) t).originY);
            on("cubism.editor-model.rotation-form.set-angle", (t, a) -> {
                ((RotForm) t).angle = ((Number) a[0]).doubleValue();
                return null;
            });
            on("cubism.editor-model.rotation-form.set-scale", (t, a) -> {
                ((RotForm) t).scale = ((Number) a[0]).doubleValue();
                return null;
            });
            on("cubism.editor-model.rotation-form.set-origin-x", (t, a) -> {
                ((RotForm) t).originX = ((Number) a[0]).doubleValue();
                return null;
            });
            on("cubism.editor-model.rotation-form.set-origin-y", (t, a) -> {
                ((RotForm) t).originY = ((Number) a[0]).doubleValue();
                return null;
            });
            on("cubism.editor-model.rotation-form.set-reflect-x", (t, a) -> null);
            on("cubism.editor-model.rotation-form.set-reflect-y", (t, a) -> null);
            on("cubism.editor-model.rotation-source.base-angle", (t, a) -> ((RotSource) t).baseAngle);
            on("cubism.editor-model.rotation-source.set-base-angle", (t, a) -> {
                ((RotSource) t).baseAngle = ((Number) a[0]).doubleValue();
                return null;
            });
            on("cubism.editor-model.model.parts", (t, a) -> partInstances);
            on("cubism.editor-model.part.source", (t, a) -> ((HostInstance) t).source);
            on("cubism.editor-model.model.all-art-meshes", (t, a) -> meshInstances);
            on("cubism.editor-model.art-mesh.source", (t, a) -> ((HostInstance) t).source);
            on("cubism.editor-model.model.all-deformers", (t, a) -> deformerInstances);
            on("cubism.editor-model.deformer.source", (t, a) -> ((HostInstance) t).source);
            on("cubism.editor-model.parameter-controllable-source.set-local-name", (t, a) -> null);
            on("cubism.editor-model.parameter-controllable.keyform-grid", (t, a) -> ((HostSource) t).grid);
            on("cubism.editor-model.parameter-controllable-handler" + ".create-undo-for-all-edit", (t, a) -> undo);
            on("cubism.editor-model.undo.add", (t, a) -> {
                if (a.length > 0 && a[0] instanceof Runnable runnable) {
                    recordedUndos.add(runnable);
                }
                return Boolean.TRUE;
            });
            on("cubism.editor-model.id.value", (t, a) -> ((HostId) t).value());
            on("cubism.editor-model.part-id.value", (t, a) -> ((HostId) t).value());
            on("cubism.editor-model.guid.value", (t, a) -> ((HostGuid) t).value());
            on("cubism.editor-model.keyform-grid.add-key", (t, a) -> {
                if (t instanceof KeyformGrid grid) {
                    final float value = ((Number) a[0]).floatValue();
                    final HostGuid guid = (HostGuid) a[1];
                    KeyformBinding b = grid.find(guid);
                    if (b == null) {
                        b = new KeyformBinding(guid);
                        grid.bindings.add(b);
                    }
                    b.keys.add(value);
                    b.keys.sort(Float::compare);
                    b.keyShapes.putIfAbsent(value, "shape@" + value);
                }
                return null;
            });
            on("cubism.editor-model.keyform-grid.remove-key", (t, a) -> {
                if (t instanceof KeyformGrid grid) {
                    final float value = ((Number) a[0]).floatValue();
                    final HostGuid guid = (HostGuid) a[1];
                    final KeyformBinding b = grid.find(guid);
                    if (b != null) {
                        b.keys.removeIf(k -> Math.abs(k - value) <= 1.0e-4f);
                        b.keyShapes.keySet().removeIf(k -> Math.abs(k - value) <= 1.0e-4f);
                    }
                }
                return null;
            });
            on("cubism.editor-model.keyform-grid.rearrange-keys", (t, a) -> {
                if (t instanceof KeyformGrid grid) {
                    final HostGuid guid = (HostGuid) a[0];
                    final KeyformBinding b = grid.find(guid);
                    if (b != null) {
                        final List<?> rawBefore = (List<?>) a[1];
                        final List<?> rawAfter = (List<?>) a[2];
                        final List<Float> before = new ArrayList<>(rawBefore.size());
                        for (final Object k : rawBefore) {
                            before.add(((Number) k).floatValue());
                        }
                        final List<Float> after = new ArrayList<>(rawAfter.size());
                        for (final Object k : rawAfter) {
                            after.add(((Number) k).floatValue());
                        }
                        final List<Float> nextKeys = new ArrayList<>(b.keys.size());
                        final Map<Float, String> nextShapes = new java.util.LinkedHashMap<>();
                        for (final float existing : b.keys) {
                            int idx = -1;
                            for (int i = 0; i < before.size(); i++) {
                                if (Math.abs(before.get(i) - existing) <= 1.0e-4f) {
                                    idx = i;
                                    break;
                                }
                            }
                            final float mapped = idx >= 0 ? after.get(idx) : existing;
                            nextKeys.add(mapped);
                            nextShapes.put(mapped, b.keyShapes.getOrDefault(existing, "shape@" + existing));
                        }
                        nextKeys.sort(Float::compare);
                        b.keys.clear();
                        b.keys.addAll(nextKeys);
                        b.keyShapes.clear();
                        b.keyShapes.putAll(nextShapes);
                    }
                }
                return null;
            });
            on(
                    "cubism.editor-model.keyform-grid.bindings",
                    (t, a) -> t instanceof KeyformGrid grid ? grid.bindings : List.of());
            on(
                    "cubism.editor-model.keyform-grid.find-binding",
                    (t, a) -> t instanceof KeyformGrid grid ? grid.find((HostGuid) a[0]) : null);
            on("cubism.editor-model.keyform-binding.keys", (t, a) -> ((KeyformBinding) t).keys);
            on("cubism.editor-model.keyform-binding.parameter-guid", (t, a) -> ((KeyformBinding) t).paramGuid);
            on("cubism.editor-model.keyform-binding.parameter-id", (t, a) -> {
                final ParamSource ps = paramSourcesByGuid.get(((KeyformBinding) t).paramGuid);
                return ps != null ? ps.id : new HostId(((KeyformBinding) t).paramGuid.value());
            });
            on(
                    "cubism.editor-model.parameter-controllable.morph-target-set",
                    (t, a) -> ((HostSource) t).morphTargetSet);
            on("cubism.editor-model.morph-target-set.morph-targets", (t, a) -> ((MorphTargetSet) t).targets);
            on("cubism.editor-model.morph-target-set.can-add-key", (t, a) -> {
                final MorphTargetSet set = (MorphTargetSet) t;
                final ParamSource ps = (ParamSource) a[0];
                final float key = ((Number) a[1]).floatValue();
                for (final MorphTarget mt : set.targets) {
                    if (mt.paramGuid.equals(ps.guid) && Math.abs(mt.keyValue - key) <= 1.0e-4f) {
                        return Boolean.FALSE;
                    }
                }
                return Boolean.TRUE;
            });
            on("cubism.editor-model.morph-target-set.create-undo", (t, a) -> undo);
            on(
                    "cubism.editor-model.morph-target-set.remove",
                    (t, a) -> Boolean.valueOf(((MorphTargetSet) t).targets.remove(a[0])));
            on("cubism.editor-model.morph-target-set.constraints", (t, a) -> ((MorphTargetSet) t).constraintSet);
            on("cubism.editor-model.morph-target.parameter-guid", (t, a) -> ((MorphTarget) t).paramGuid);
            on("cubism.editor-model.morph-target.key-value", (t, a) -> Float.valueOf(((MorphTarget) t).keyValue));
            on("cubism.editor-model.morph-target.keyform-guid", (t, a) -> ((MorphTarget) t).keyformGuid);
            on("cubism.editor-model.morph-authoring-utils.create-key", (t, a) -> {
                final HostSource src = (HostSource) a[1];
                final float key = ((Number) a[2]).floatValue();
                final HostGuid pGuid = (HostGuid) a[3];
                if (src.morphTargetSet == null) {
                    return null;
                }
                final HostGuid formGuid = new HostGuid("morph-form-" + nextMorphFormId++);
                src.keyforms.add(new FakeForm(formGuid, "morph@" + key));
                final MorphTarget created = new MorphTarget(pGuid, key, formGuid);
                src.morphTargetSet.targets.add(created);
                return created;
            });
            on("cubism.editor-model.morph-target.change-parameter", (t, a) -> {
                final MorphTarget mt = (MorphTarget) a[0];
                mt.paramGuid = (HostGuid) a[1];
                mt.keyValue = ((Number) a[2]).floatValue();
                return undo;
            });
            on("cubism.editor-model.art-mesh-source.keyforms", (t, a) -> ((HostSource) t).keyforms);
            on("cubism.editor-model.rotation-source.keyforms", (t, a) -> ((HostSource) t).keyforms);
            on("cubism.editor-model.glue-source.keyforms", (t, a) -> ((HostSource) t).keyforms);
            on("cubism.editor-model.art-path-source.keyforms", (t, a) -> ((HostSource) t).keyforms);
            on("cubism.editor-history.semantic.form.guid", (t, a) -> ((FakeForm) t).guid);
            on("cubism.editor-model.form-guid.value", (t, a) -> ((HostGuid) t).value());
            on("cubism.editor-model.extended-interpolation.setup-forms", (t, a) -> {
                final FakeExtendedInterpolationExt ext = (FakeExtendedInterpolationExt) t;
                ext.setupCalls++;
                ext.events.add("setup");
                return null;
            });
            on("cubism.editor-model.extended-interpolation.update-forms", (t, a) -> {
                final FakeExtendedInterpolationExt ext = (FakeExtendedInterpolationExt) t;
                ext.updateCalls++;
                ext.events.add("update");
                return null;
            });
            on("cubism.editor-model.keyform-grid-source.set-initial-keyform", (t, a) -> null);
            on("cubism.editor-model.keyform-grid-source.import-cubism21", (t, a) -> null);
            on("cubism.editor-model.parameter-controllable-source.set-keyform-grid-source", (t, a) -> {
                ((HostSource) t).grid = a[0];
                return null;
            });
            on("cubism.editor-model.c-array-list.add", (t, a) -> Boolean.valueOf(((List<Object>) t).add(a[0])));
            on("cubism.editor-model.part-source.keyforms", (t, a) -> ((PartSource) t).keyforms);
            on("cubism.editor-model.part-source.id", (t, a) -> ((PartSource) t).id);
            on("cubism.editor-model.part-source.children", (t, a) -> ((PartSource) t).children);
            on("cubism.editor-model.part-source.handler", (t, a) -> ((PartSource) t).handler);
            on("cubism.editor-model.part-handler.add-part-child", (t, a) -> {
                final PartSource target = ((PartHandler) t).owner;
                final Object child = a[0];
                final PartSource previousParent =
                        child instanceof HostSource hs && hs.parent instanceof PartSource prev ? prev : null;
                final int previousIndex = previousParent != null ? previousParent.children.indexOf(child) : -1;
                if (child instanceof HostSource hs) {
                    if (previousParent != null) {
                        previousParent.children.remove(hs);
                    }
                    hs.parent = target;
                }
                target.children.remove(child);
                if (a.length > 1 && a[1] instanceof Integer idx && idx >= 0 && idx <= target.children.size()) {
                    target.children.add(idx, child);
                } else {
                    target.children.add(child);
                }
                return (Runnable) () -> {
                    target.children.remove(child);
                    if (child instanceof HostSource hs) {
                        hs.parent = previousParent;
                    }
                    if (previousParent != null) {
                        if (previousIndex >= 0 && previousIndex <= previousParent.children.size()) {
                            previousParent.children.add(previousIndex, child);
                        } else {
                            previousParent.children.add(child);
                        }
                    }
                };
            });
            on("cubism.editor-model.part-source.set-id", (t, a) -> null);
            on("cubism.editor-model.part-source.set-guid", (t, a) -> null);
            on("cubism.editor-model.part-source.set-local-name", (t, a) -> null);
            on("cubism.editor-model.part-source.set-default-order", (t, a) -> {
                ((PartSource) t).defaultOrder = ((Number) a[0]).intValue();
                return null;
            });
            on("cubism.editor-model.parameter-group.children", (t, a) -> ((Group) t).children);
            on("cubism.editor-model.parameter-group.id", (t, a) -> ((Group) t).id);
            on("cubism.editor-model.parameter-group.guid", (t, a) -> ((Group) t).guid);
            on("cubism.editor-model.parameter-group.name", (t, a) -> ((Group) t).name);
            on("cubism.editor-model.parameter-group.parent", (t, a) -> ((Group) t).parent);
            on("cubism.editor-model.parameter-group.set-id", (t, a) -> {
                ((Group) t).id = (HostId) a[0];
                return null;
            });
            on("cubism.editor-model.parameter-group.set-name", (t, a) -> {
                ((Group) t).name = (String) a[0];
                return null;
            });
            on("cubism.editor-model.parameter-group.remove", (t, a) -> {
                final Group g = (Group) t;
                final boolean removed = g.children.removeIf(c -> (c instanceof Group cg && cg.guid.equals(a[0]))
                        || (c instanceof ParamSource ps && ps.guid.equals(a[0])));
                return Boolean.valueOf(removed);
            });
            on("cubism.editor-model.parameter-group.label-color", (t, a) -> null);
            on("cubism.editor-model.parameter-group.handler", (t, a) -> ((Group) t).handler);
            on("cubism.editor-model.parameter-group-handler.add-group-child", (t, a) -> {
                final Group target = ((GroupHandler) t).owner;
                final Group child = (Group) a[0];
                child.parent = target;
                target.children.remove(child);
                if (a.length > 1 && a[1] instanceof Integer idx && idx >= 0 && idx <= target.children.size()) {
                    target.children.add(idx, child);
                } else {
                    target.children.add(child);
                }
                return undo;
            });
            on("cubism.editor-model.deformer-source.guid", (t, a) -> ((HostSource) t).guid);
            on("cubism.editor-model.deformer-source.set-local-name", (t, a) -> null);
            on("cubism.editor-model.glue-source.set-local-name", (t, a) -> null);
            on("cubism.editor-model.glue-source.local-name", (t, a) -> ((HostSource) t).name);
            on("cubism.editor-model.glue.current-keyform", (t, a) -> ((HostInstance) t).source.form);
            on("cubism.editor-model.glue-form.intensity", (t, a) -> ((GlueForm) t).intensity);
            on("cubism.editor-model.art-path-source.brush-guid", (t, a) -> ((ArtPathSource) t).brushGuid);
            on("cubism.editor-model.art-path-source.line-algorithm", (t, a) -> ((ArtPathSource) t).curveType);
            on(
                    "cubism.editor-model.art-path-source.line-alignment",
                    (t, a) -> dev.turboism.sdk.cubism.model.ArtPathLineAlignment.CENTER);
            on("cubism.editor-model.art-path-source.div-num", (t, a) -> 20);
            on("cubism.editor-model.art-path-source.color-composition", (t, a) -> ((HostSource) t).colorBlend);
            on("cubism.editor-model.art-path-source.user-data", (t, a) -> ((ArtPathSource) t).userData);
            on("cubism.editor-model.art-path-source.default-key-form", (t, a) -> ((ArtPathSource) t).form);
            on("cubism.editor-model.art-path.current-keyform", (t, a) -> ((HostInstance) t).source.form);
            on("cubism.editor-model.art-path-form.positions", (t, a) -> ((ArtPathForm) t).points);
            on("cubism.editor-model.update-manager.selection-guid-list", (t, a) -> selectionGuids);
            on("cubism.editor-model.update-manager.set-selection", (t, a) -> null);
            on("cubism.editor-model.app-controller.update-manager", (t, a) -> updateManager);
            on("cubism.editor-model.app-controller.complete-pack", (t, a) -> pack);
            on("cubism.editor-model.complete-pack.update-parameter", (t, a) -> null);
            on("cubism.editor-model.complete-pack.update-part-palette", (t, a) -> null);
            on("cubism.editor-model.complete-pack.update-deformer-palette", (t, a) -> null);
            on("cubism.editor-model.complete-pack.repaint-canvas", (t, a) -> null);
            on("cubism.editor-model.modeling-document.mark-dirty", (t, a) -> null);
            on("cubism.editor-model.model-handler.remove-objects", (t, a) -> undo);
            on("cubism.editor-model.model-handler.add-source-undo", (t, a) -> {
                final Object source = a[0];
                final boolean duplicateGuid = source instanceof HostSource hs && hasSourceWithGuid(hs.guid);
                HostInstance addedDeformerInstance = null;
                if (!duplicateGuid) {
                    if (a.length > 1 && a[1] instanceof Integer idx && idx >= 0 && idx <= objects.size()) {
                        objects.add(idx, source);
                    } else {
                        objects.add(source);
                    }
                    if (source instanceof WarpSource ws) {
                        deformers.add(ws);
                        addedDeformerInstance = new WarpInstance(ws);
                        deformerInstances.add(addedDeformerInstance);
                    } else if (source instanceof RotSource rs) {
                        deformers.add(rs);
                        addedDeformerInstance = new RotInstance(rs);
                        deformerInstances.add(addedDeformerInstance);
                    }
                }
                final HostInstance toRemoveInstance = addedDeformerInstance;
                return (Runnable) () -> {
                    objects.remove(source);
                    artPaths.remove(source);
                    glues.remove(source);
                    deformers.remove(source);
                    if (toRemoveInstance != null) {
                        deformerInstances.remove(toRemoveInstance);
                    }
                };
            });
            on("cubism.editor-model.parameter-group-handler.add-parameter-child", (t, a) -> undo);
            on("cubism.editor-model.app-controller.main-frame", (t, a) -> mainFrame);
            on("cubism.editor-model.main-frame.parameter-palette", (t, a) -> palette);
            on("cubism.editor-model.parameter-palette.view", (t, a) -> paletteView);
            on("cubism.editor-model.parameter-palette-view.operation", (t, a) -> operation);
            on("cubism.editor-model.parameter-validator.valid-id", (t, a) -> Boolean.TRUE);
            on("cubism.editor-model.parameter-validator.keys-outside-range", (t, a) -> Boolean.FALSE);
            on("cubism.editor-model.parameter-validator.allow-repeat", (t, a) -> Boolean.TRUE);
            on("cubism.editor-model.parameter-validator.default-change-affects-morph-target", (t, a) -> Boolean.FALSE);
            on("cubism.editor-model.form.set-guid", (t, a) -> null);
            on("cubism.editor-model.parameter-source.set-name", (t, a) -> null);
            on("cubism.editor-model.parameter-source.set-minimum", (t, a) -> null);
            on("cubism.editor-model.parameter-source.set-maximum", (t, a) -> null);
            on("cubism.editor-model.parameter-source.set-default", (t, a) -> null);
            on("cubism.editor-model.parameter-source.set-repeat", (t, a) -> null);
            on("cubism.editor-model.parameter-source.set-id", (t, a) -> null);

            onStatic("cubism.editor-model.app-controller.instance", a -> app);
            onStatic("cubism.editor-model.parameter-operation.validator", a -> validator);
            onStatic("cubism.editor-model.model-handler.create-free-id-default", a -> a[1]);
            onStatic("cubism.editor-model.model-source.verify", a -> null);
            onStatic("cubism.editor-model.color-composition.values", a -> COLOR_BLEND_VALUES);
            onStatic("cubism.editor-model.alpha-composition.values", a -> ALPHA_BLEND_VALUES);
            onStatic("cubism.editor-model.coord-type.canvas", a -> "CANVAS");
            staticFields.put(
                    "cubism.editor-model.alpha-composition.over", ALPHA_BLEND_VALUES[EditAlphaBlend.OVER.ordinal()]);
            staticFields.put(
                    "cubism.editor-model.alpha-composition.atop", ALPHA_BLEND_VALUES[EditAlphaBlend.ATOP.ordinal()]);
            staticFields.put(
                    "cubism.editor-model.alpha-composition.out", ALPHA_BLEND_VALUES[EditAlphaBlend.OUT.ordinal()]);
            staticFields.put(
                    "cubism.editor-model.alpha-composition.conjoint",
                    ALPHA_BLEND_VALUES[EditAlphaBlend.CONJOINT.ordinal()]);
            staticFields.put(
                    "cubism.editor-model.alpha-composition.disjoint",
                    ALPHA_BLEND_VALUES[EditAlphaBlend.DISJOINT.ordinal()]);
            staticFields.put("cubism.editor-model.morph-authoring-utils.instance", morphAuthoringUtils);
            staticFields.put("cubism.editor-model.morph-target-utils.instance", morphTargetUtils);

            onConstruct("cubism.editor-model.parameter-id.create", a -> new HostId((String) a[0]));
            onConstruct("cubism.editor-model.glue-id.create", a -> new HostId((String) a[0]));
            onConstruct("cubism.editor-model.deformer-id.create", a -> new HostId((String) a[0]));
            onConstruct("cubism.editor-model.deformer-guid.create", a -> new HostGuid("g-def-new"));
            onConstruct(
                    "cubism.editor-model.warp-source.create",
                    a -> new WarpSource("WarpDeformer", "g-warp-new-" + nextDeformerGuid++));
            onConstruct(
                    "cubism.editor-model.warp-bezier-extension.create",
                    a -> new BezierExt(
                            ((Number) a[3]).intValue(), ((Number) a[1]).intValue(), ((Number) a[2]).intValue()));
            onConstruct("cubism.editor-model.warp-form.create", a -> new WarpForm());
            onConstruct(
                    "cubism.editor-model.rotation-source.create",
                    a -> new RotSource("RotationDeformer", "g-rot-new-" + nextDeformerGuid++));
            onConstruct("cubism.editor-model.rotation-form.create", a -> new RotForm());
            onConstruct(
                    "cubism.editor-model.parameter-source.create",
                    a -> new ParamSource("created", "g-created", (String) a[1], 0.0, 0.0, 1.0));
            onConstruct("cubism.editor-model.parameter-group-id.create", a -> new HostId((String) a[0]));
            onConstruct("cubism.editor-model.parameter-group-guid.create", a -> new HostGuid("g-new"));
            onConstruct("cubism.editor-model.part-source.create", a -> new PartSource("created", "g-created"));
            onConstruct("cubism.editor-model.part-id.create", a -> new HostId((String) a[0]));
            onConstruct("cubism.editor-model.part-guid.create", a -> new HostGuid("g-new"));
            onConstruct("cubism.editor-model.part-form.create", a -> new PartForm());
            onConstruct("cubism.editor-model.form-guid.create", a -> new HostGuid("g-form"));
            onConstruct("cubism.editor-model.keyform-grid-source.create", a -> new Object());
            onConstruct("cubism.editor-model.simple-undo.create", a -> {
                if (a.length > 1 && a[1] instanceof BezierExt ext) {
                    final int oldCol = ext.col;
                    final int oldRow = ext.row;
                    final int[] redoState = new int[] {oldCol, oldRow};
                    return new UndoRedoEntry(
                            () -> {
                                redoState[0] = ext.col;
                                redoState[1] = ext.row;
                                ext.col = oldCol;
                                ext.row = oldRow;
                            },
                            () -> {
                                ext.col = redoState[0];
                                ext.row = redoState[1];
                            });
                }
                return undo;
            });

            isInstanceOf("cubism.editor-model.part-source.class", PartSource.class);
            isInstanceOf("cubism.editor-model.art-mesh-source.class", MeshSource.class);
            instanceChecks.put(
                    "cubism.editor-model.deformer-source.class",
                    v -> v instanceof WarpSource || v instanceof RotSource);
            isInstanceOf("cubism.editor-model.warp-source.class", WarpSource.class);
            isInstanceOf("cubism.editor-model.rotation-source.class", RotSource.class);
            isInstanceOf("cubism.editor-model.glue-source.class", GlueSource.class);
            isInstanceOf("cubism.editor-model.art-path-source.class", ArtPathSource.class);
            isInstanceOf("cubism.editor-model.art-path.class", ArtPathInstance.class);
            isInstanceOf("cubism.editor-model.art-path-form.class", ArtPathForm.class);
            isInstanceOf("cubism.editor-model.art-path-point.class", ArtPathPoint.class);
            isInstanceOf("cubism.editor-model.part.class", PartInstance.class);
            isInstanceOf("cubism.editor-model.art-mesh.class", MeshInstance.class);
            isInstanceOf("cubism.editor-model.warp.class", WarpInstance.class);
            isInstanceOf("cubism.editor-model.rotation.class", RotInstance.class);
            isInstanceOf("cubism.editor-model.warp-bezier-extension.class", BezierExt.class);
            isInstanceOf("cubism.editor-model.parameter-group.class", Group.class);
            isInstanceOf("cubism.editor-model.parameter-source.class", ParamSource.class);
            isInstanceOf("cubism.editor-model.parameter-group-handler.class", GroupHandler.class);
            isInstanceOf("cubism.editor-model.parameter-controllable-handler.class", Handler.class);
            isInstanceOf("cubism.editor-model.part-handler.class", PartHandler.class);
            isInstanceOf("cubism.editor-model.label-color.class", LabelColor.class);
            isInstanceOf("cubism.editor-model.keyform-binding.class", KeyformBinding.class);
            isInstanceOf("cubism.editor-model.morph-target-set.class", MorphTargetSet.class);
            isInstanceOf("cubism.editor-model.extended-interpolation.class", FakeExtendedInterpolationExt.class);
        }

        void denyAll() {
            denyAll = true;
        }

        void deny(final String capabilityId) {
            denied.add(capabilityId);
        }

        void denyAlias(final String alias) {
            deniedAliases.add(alias);
        }

        @Override
        public Object document() {
            return document;
        }

        @Override
        public Object modelSource() {
            return modelSource;
        }

        @Override
        public Object model() {
            return model;
        }

        @Override
        public boolean authorizesFeature(final String capabilityId, final Set<String> aliases) {
            return !denyAll
                    && !denied.contains(capabilityId)
                    && deniedAliases.stream().noneMatch(aliases::contains);
        }

        @Override
        public Object invoke(final String alias, final Object target, final Object... arguments) {
            calls.add(new Call(alias, target, java.util.Arrays.asList(arguments)));
            final BiFunction<Object, Object[], Object> handler = handlers.get(alias);
            if (handler == null) {
                throw new AssertionError("unscripted member call: " + alias);
            }
            return handler.apply(target, arguments);
        }

        @Override
        public Object invokeStatic(final String alias, final Object... arguments) {
            calls.add(new Call(alias, null, java.util.Arrays.asList(arguments)));
            final var handler = staticHandlers.get(alias);
            if (handler == null) {
                throw new AssertionError("unscripted static call: " + alias);
            }
            return handler.apply(arguments);
        }

        @Override
        public Object construct(final String alias, final Object... arguments) {
            calls.add(new Call(alias, null, java.util.Arrays.asList(arguments)));
            final var handler = constructorHandlers.get(alias);
            if (handler == null) {
                throw new AssertionError("unscripted constructor: " + alias);
            }
            return handler.apply(arguments);
        }

        @Override
        public Object readStaticField(final String alias) {
            return staticFields.get(alias);
        }

        @Override
        public boolean isInstance(final String alias, final Object value) {
            final Predicate<Object> check = instanceChecks.get(alias);
            return check != null && check.test(value);
        }

        @Override
        public void removeMorphConstraints(final Object constraintSet, final Object parameterGuid) {
            if (constraintSet instanceof MorphConstraintSet set && parameterGuid instanceof HostGuid guid) {
                set.removeByMorphTargetParameter(guid);
            }
        }

        @Override
        public void registerExtendedInterpolationUndoListener(final Object editToken, final Object controllableSource) {
            undoReplayListeners.add(() -> rebuildExtendedInterpolation(controllableSource));
        }

        void replayUndoListeners() {
            for (final Runnable listener : undoReplayListeners) {
                listener.run();
            }
        }

        void on(final String alias, final BiFunction<Object, Object[], Object> handler) {
            handlers.put(alias, handler);
        }

        void onStatic(final String alias, final java.util.function.Function<Object[], Object> handler) {
            staticHandlers.put(alias, handler);
        }

        void onConstruct(final String alias, final java.util.function.Function<Object[], Object> handler) {
            constructorHandlers.put(alias, handler);
        }

        void isInstanceOf(final String alias, final Class<?> type) {
            instanceChecks.put(alias, type::isInstance);
        }

        boolean called(final String alias) {
            return calls.stream().anyMatch(call -> call.alias().equals(alias));
        }

        boolean constructed(final String alias) {
            return called(alias);
        }

        List<Call> callsOf(final String alias) {
            return calls.stream().filter(call -> call.alias().equals(alias)).toList();
        }

        int indexOf(final String alias) {
            for (int i = 0; i < calls.size(); i++) {
                if (calls.get(i).alias().equals(alias)) {
                    return i;
                }
            }
            return -1;
        }

        boolean hasSourceWithGuid(final HostGuid guid) {
            if (guid == null) {
                return false;
            }
            for (final List<Object> collection : List.of(objects, artPaths, glues)) {
                for (final Object entry : collection) {
                    if (entry instanceof HostSource hs && guid.equals(hs.guid)) {
                        return true;
                    }
                }
            }
            return false;
        }

        void undoAll() {
            undoneEntries.clear();
            for (int i = recordedUndos.size() - 1; i >= 0; i--) {
                final Runnable entry = recordedUndos.get(i);
                entry.run();
                if (entry instanceof UndoRedoEntry undoRedo) {
                    undoneEntries.add(undoRedo);
                }
            }
            recordedUndos.clear();
        }

        void redoAll() {
            for (int i = undoneEntries.size() - 1; i >= 0; i--) {
                undoneEntries.get(i).redo();
            }
            undoneEntries.clear();
        }

        List<String> memberCalls() {
            return calls.stream().map(Call::alias).toList();
        }
    }

    /**
     * Fake session host: the lifecycle members mirror {@code RuntimeEditSessionManagerTest}'s
     * fake; {@link #opsAccess} hands out the scripted member surface so routed operations can
     * run. {@link #dispatch} records labels and runs inline.
     *
     * <p>The host models the native edit-mode/history semantics the session relies on:
     * {@code beginEdit} installs the returned token as the current undo group (a second
     * {@code beginEdit} REPLACES it without closing the first — exactly like the host's
     * deferred palette edits), {@code endEdit(false)} commits the current group as one history
     * entry, {@code endEdit(true)} discards it, {@code revert()} pops the entry at the cursor,
     * and {@code undoRedoTo} only moves the cursor. Session operations never call
     * {@code beginEdit}/{@code endEdit}, so an open session must leave the history position and
     * entry list untouched.</p>
     */
    static final class FakeOpsHost implements EditorEditSessionHost {
        final EditorAuthoringTransactionCoordinator.Binding binding = new EditorAuthoringTransactionCoordinator.Binding(
                "plugin.test", "document-1", 1, "model-1", 1, Thread.currentThread());
        final Object editToken = new Object();
        final List<Object> entries = new ArrayList<>();
        final List<String> revertedLabels = new ArrayList<>();
        final List<Integer> cursorMoves = new ArrayList<>();
        int position;
        Object currentGroup;
        boolean revertVerified;
        final FakeOpsAccess access;
        final List<String> dispatchLabels = new ArrayList<>();

        FakeOpsHost(final FakeOpsAccess access) {
            this.access = access;
        }

        List<String> opsDispatchLabels() {
            return dispatchLabels.stream()
                    .filter(label -> !label.equals("edit-session.open")
                            && !label.equals("edit-session.close")
                            && !label.equals("edit-session.cancel"))
                    .toList();
        }

        /**
         * Simulates a host-side edit displacing the session's undo group: a foreign {@code
         * GroupUndo} replaces {@code currentGroup} (native {@code beginEdit} semantics); with
         * {@code commit} it is additionally pushed to history, as the foreign edit's own
         * {@code endEdit(false)} would.
         */
        void displaceSessionGroup(final boolean commit) {
            final Object foreign = new Object();
            currentGroup = foreign;
            if (commit) {
                entries.subList(position, entries.size()).clear();
                entries.add(foreign);
                position = entries.size();
                currentGroup = null;
            }
        }

        HistorySnapshot snapshot() {
            final List<HistoryEntry> rows = new ArrayList<>();
            for (int i = 0; i < entries.size(); i++) {
                // Labels carry the entry's identity: a foreign entry occupying a
                // pre-session slot must not compare equal to the entry it replaced.
                rows.add(new HistoryEntry(i, "entry-" + System.identityHashCode(entries.get(i)), true));
            }
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1,
                    7,
                    position,
                    rows,
                    position > 0,
                    position < entries.size());
        }

        @Override
        public Optional<EditorAuthoringTransactionCoordinator.Binding> currentBinding(final String pluginId) {
            return Optional.of(binding);
        }

        @Override
        public boolean isCurrent(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return true;
        }

        @Override
        public boolean admits(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return true;
        }

        @Override
        public HistorySnapshot history(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return snapshot();
        }

        @Override
        public Object beginEdit(final EditorAuthoringTransactionCoordinator.Binding expected, final String label) {
            currentGroup = editToken;
            return editToken;
        }

        @Override
        public void endEdit(
                final EditorAuthoringTransactionCoordinator.Binding expected, final Object edit, final boolean cancel) {
            if (!cancel && currentGroup != null) {
                entries.subList(position, entries.size()).clear();
                entries.add(currentGroup);
                position = entries.size();
            }
            currentGroup = null;
        }

        @Override
        public Object currentEditGroup(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return currentGroup;
        }

        @Override
        public void undoEditGroup(final EditorAuthoringTransactionCoordinator.Binding expected, final Object edit) {}

        @Override
        public void undoGroup(final EditorAuthoringTransactionCoordinator.Binding expected, final Object group) {}

        @Override
        public void undoRedoTo(final EditorAuthoringTransactionCoordinator.Binding expected, final int target) {
            cursorMoves.add(target);
            position = Math.min(target, entries.size());
        }

        @Override
        public boolean undoRevertVerified(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return revertVerified;
        }

        @Override
        public void revert(final EditorAuthoringTransactionCoordinator.Binding expected) {
            revertedLabels.add("revert");
            if (position > 0) {
                // CUndoManager.revert: undo the entry at the cursor, then drop it and every
                // entry above — position and the entry list both shrink.
                entries.subList(position - 1, entries.size()).clear();
                position--;
            }
        }

        @Override
        public Optional<Object> mainWindow(final EditorAuthoringTransactionCoordinator.Binding expected) {
            return Optional.empty();
        }

        @Override
        public void refreshAfterSession(final EditorAuthoringTransactionCoordinator.Binding expected) {}

        @Override
        public <T> T dispatch(final String label, final HostTask<T> task) throws EditSessionException {
            dispatchLabels.add(label);
            return task.run();
        }

        @Override
        public EditSessionOpsAccess opsAccess(final EditorAuthoringTransactionCoordinator.Binding binding) {
            return access;
        }

        @Override
        public String diagnosticId(final String code, final Throwable failure) {
            return code + ":fake";
        }
    }
}
