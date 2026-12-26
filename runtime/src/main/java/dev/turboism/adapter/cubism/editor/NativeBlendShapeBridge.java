package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.*;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.BlendShapeOperations.*;
import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Preserves ordinary geometry while native morph writes join the existing authoring transaction. */
final class NativeBlendShapeBridge implements BlendShapeOperations {
    private static final int SINGLE_ENTRY = 1;
    private static final int FIRST_INDEX = 0;

    private static final String ROTATION_FORM_ANGLE = "cubism.editor-model.rotation-form.angle";
    private static final String ROTATION_FORM_ORIGIN_X = "cubism.editor-model.rotation-form.origin-x";
    private static final String ROTATION_FORM_ORIGIN_Y = "cubism.editor-model.rotation-form.origin-y";
    private static final String ROTATION_FORM_SCALE = "cubism.editor-model.rotation-form.scale";
    private static final String ROTATION_FORM_REFLECT_X = "cubism.editor-model.rotation-form.reflect-x";
    private static final String ROTATION_FORM_REFLECT_Y = "cubism.editor-model.rotation-form.reflect-y";
    private static final String ART_MESH_FORM_POSITIONS = "cubism.editor-model.art-mesh-form.positions";
    private static final String ART_PATH_FORM_POSITIONS = "cubism.editor-model.art-path-form.positions";
    private static final String ART_PATH_SOURCE_KEYFORMS = "cubism.editor-model.art-path-source.keyforms";
    private static final String ART_PATH_POINT_ID = "cubism.editor-model.art-path-point.id";
    private static final String ART_PATH_POINT_CURVE_POS = "cubism.editor-model.art-path-point.curve-position";
    private static final String ART_PATH_POINT_WIDTH = "cubism.editor-model.art-path-point.width";
    private static final String ART_PATH_POINT_SET_WIDTH = "cubism.editor-model.art-path-point.set-width";
    private static final String ART_PATH_POINT_OPACITY = "cubism.editor-model.art-path-point.opacity";
    private static final String ART_PATH_POINT_SET_OPACITY = "cubism.editor-model.art-path-point.set-opacity";
    private static final String ART_PATH_POINT_COLOR = "cubism.editor-model.art-path-point.color";
    private static final String ART_PATH_POINT_CORNER = "cubism.editor-model.art-path-point.corner";
    private static final String ART_PATH_POINT_SET_CORNER = "cubism.editor-model.art-path-point.set-corner";
    private static final String SPLINE_CURVE_POINT_POINT = "cubism.editor-model.spline-curve-point.point";
    private static final String SPLINE_CURVE_POINT_SET_POINT = "cubism.editor-model.spline-curve-point.set-point";
    private static final String VECTOR_X = "cubism.editor-model.vector.x";
    private static final String VECTOR_Y = "cubism.editor-model.vector.y";
    private static final String VECTOR_CREATE = "cubism.editor-model.vector.create";
    private static final String WARP_FORM_POSITIONS = "cubism.editor-model.warp-form.positions";
    private static final String ROTATION_FORM_SET_ANGLE = "cubism.editor-model.rotation-form.set-angle";
    private static final String ROTATION_FORM_SET_ORIGIN_X = "cubism.editor-model.rotation-form.set-origin-x";
    private static final String ROTATION_FORM_SET_ORIGIN_Y = "cubism.editor-model.rotation-form.set-origin-y";
    private static final String ROTATION_FORM_SET_SCALE = "cubism.editor-model.rotation-form.set-scale";
    private static final String ROTATION_FORM_SET_REFLECT_X = "cubism.editor-model.rotation-form.set-reflect-x";
    private static final String ROTATION_FORM_SET_REFLECT_Y = "cubism.editor-model.rotation-form.set-reflect-y";
    private static final String ART_MESH_FORM_SET_POSITIONS = "cubism.editor-model.art-mesh-form.set-positions";
    private static final String WARP_FORM_SET_POSITIONS = "cubism.editor-model.warp-form.set-positions";
    private static final String DRAWABLE_FORM_OPACITY = "cubism.editor-model.drawable-form.opacity";
    private static final String DRAWABLE_FORM_SET_OPACITY = "cubism.editor-model.drawable-form.set-opacity";
    private static final String DRAWABLE_FORM_DRAW_ORDER = "cubism.editor-model.drawable-form.draw-order";
    private static final String DRAWABLE_FORM_SET_DRAW_ORDER = "cubism.editor-model.drawable-form.set-draw-order";
    private static final String DRAWABLE_FORM_MULTIPLY_COLOR = "cubism.editor-model.drawable-form.multiply-color";
    private static final String DRAWABLE_FORM_SCREEN_COLOR = "cubism.editor-model.drawable-form.screen-color";
    private static final String DEFORMER_FORM_OPACITY = "cubism.editor-model.deformer-form.opacity";
    private static final String DEFORMER_FORM_SET_OPACITY = "cubism.editor-model.deformer-form.set-opacity";
    private static final String DEFORMER_FORM_MULTIPLY_COLOR = "cubism.editor-model.deformer-form.multiply-color";
    private static final String DEFORMER_FORM_SCREEN_COLOR = "cubism.editor-model.deformer-form.screen-color";
    private static final String FLOAT_COLOR_RED = "cubism.editor-model.float-color.red";
    private static final String FLOAT_COLOR_GREEN = "cubism.editor-model.float-color.green";
    private static final String FLOAT_COLOR_BLUE = "cubism.editor-model.float-color.blue";
    private static final String FLOAT_COLOR_ALPHA = "cubism.editor-model.float-color.alpha";
    private static final String FLOAT_COLOR_SET_RED = "cubism.editor-model.float-color.set-red";
    private static final String FLOAT_COLOR_SET_GREEN = "cubism.editor-model.float-color.set-green";
    private static final String FLOAT_COLOR_SET_BLUE = "cubism.editor-model.float-color.set-blue";
    private static final String FLOAT_COLOR_SET_ALPHA = "cubism.editor-model.float-color.set-alpha";
    private static final String ART_MESH_SOURCE_KEYFORMS = "cubism.editor-model.art-mesh-source.keyforms";
    private static final String WARP_SOURCE_KEYFORMS = "cubism.editor-model.warp-source.keyforms";
    private static final String ROTATION_SOURCE_KEYFORMS = "cubism.editor-model.rotation-source.keyforms";
    private static final String GLUE_SOURCE_KEYFORMS = "cubism.editor-model.glue-source.keyforms";
    private static final String GLUE_FORM_INTENSITY = "cubism.editor-model.glue-form.intensity";
    private static final String GLUE_FORM_SET_INTENSITY = "cubism.editor-model.glue-form.set-intensity";
    private static final String PART_SOURCE_KEYFORMS = "cubism.editor-model.part-source.keyforms";
    private static final String PART_FORM_DRAW_ORDER = "cubism.editor-model.part-form.draw-order";
    private static final String PART_FORM_SET_DRAW_ORDER = "cubism.editor-model.part-form.set-draw-order";
    private static final String PART_FORM_OPACITY = "cubism.editor-model.part-form.opacity";
    private static final String PART_FORM_SET_OPACITY = "cubism.editor-model.part-form.set-opacity";
    private static final String PART_FORM_MULTIPLY_COLOR = "cubism.editor-model.part-form.multiply-color";
    private static final String PART_FORM_SCREEN_COLOR = "cubism.editor-model.part-form.screen-color";
    private static final String ALIAS_SOURCE_KEYFORMS = "cubism.editor-model.alias-source.keyforms";
    private static final String ALIAS_FORM_OPACITY = "cubism.editor-model.alias-form.opacity";
    private static final String ALIAS_FORM_SET_OPACITY = "cubism.editor-model.alias-form.set-opacity";
    private static final String ALIAS_FORM_DRAW_ORDER = "cubism.editor-model.alias-form.draw-order";
    private static final String ALIAS_FORM_SET_DRAW_ORDER = "cubism.editor-model.alias-form.set-draw-order";
    private static final String ALIAS_FORM_MULTIPLY_COLOR = "cubism.editor-model.alias-form.multiply-color";
    private static final String ALIAS_FORM_SCREEN_COLOR = "cubism.editor-model.alias-form.screen-color";
    private static final String PARAMETER_CONTROLLABLE_SOURCE_GUID =
            "cubism.editor-model.parameter-controllable-source.guid";
    private static final String MORPH_TARGET_EDIT_BASE_MAP = "cubism.editor-model.morph-target.edit-base-parameter-map";
    private static final String EDIT_BASE_MAP_CURRENT_ENTRIES =
            "cubism.editor-model.morph-target-edit-base-map.current-entries";
    private static final String EDIT_BASE_MAP_SETUP = "cubism.editor-model.morph-target-edit-base-map.setup";
    private static final String EDIT_BASE_MAP_SETUP_EXE = "cubism.editor-model.morph-target-edit-base-map.setup-exe";
    private static final String EDIT_BASE_MAP_CLEAR = "cubism.editor-model.morph-target-edit-base-map.clear";

    private static final String LABEL = "Edit blend shapes";
    private static final String OPERATION = "cubism.object.blend-shapes";
    private static final String SEMANTIC_FORM_GUID = "cubism.editor-history.semantic.form.guid";
    private static final String GUID = "cubism.editor-model.guid.value",
            FORM_GUID = "cubism.editor-model.form-guid.value";
    private static final String TARGET_SET = "cubism.editor-model.parameter-controllable.morph-target-set";
    private static final String TARGETS = "cubism.editor-model.morph-target-set.morph-targets";
    private static final String TARGET_REMOVE = "cubism.editor-model.morph-target-set.remove";
    private static final String CONSTRAINTS = "cubism.editor-model.morph-target-set.constraints";
    private static final String ENTRIES = "cubism.editor-model.morph-constraints.entries";
    private static final String KEY_GUID = "cubism.editor-model.morph-target.parameter-guid",
            KEY_VALUE = "cubism.editor-model.morph-target.key-value";
    private static final String KEY_FORM = "cubism.editor-model.morph-target.keyform-guid";
    private static final String MORPH_TARGET_UTILS = "cubism.editor-model.morph-target-utils.instance";
    private static final String MORPH_TARGET_CHANGE_PARAMETER = "cubism.editor-model.morph-target.change-parameter";
    private static final String PARAMETER_GUID = "cubism.editor-model.parameter-source.guid";
    private static final String MINIMUM = "cubism.editor-model.parameter-source.minimum",
            MAXIMUM = "cubism.editor-model.parameter-source.maximum";
    private static final String DEFAULT = "cubism.editor-model.parameter-source.default",
            EPSILON = "cubism.editor-model.parameter-source.snap-epsilon";
    private static final String MORPH = "cubism.editor-model.parameter-source.morph-target",
            REPEAT = "cubism.editor-model.parameter-source.repeat";
    private static final String GRID = "cubism.editor-model.parameter-controllable.keyform-grid",
            BINDINGS = "cubism.editor-model.keyform-grid.bindings";
    private static final String GRID_FORMS_FOR_GUID = "cubism.editor-history.semantic.keyform-grid.forms-for-guid",
            GRID_ACCESS_KEY = "cubism.editor-history.semantic.keyform-on-grid.access-key",
            GRID_COORDINATES = "cubism.editor-history.semantic.keyform-access-key.coordinates",
            GRID_COORD_BINDING = "cubism.editor-history.semantic.key-on-parameter.binding",
            GRID_COORD_VALUE = "cubism.editor-history.semantic.key-on-parameter.value",
            BINDING_PARAMETER = "cubism.editor-history.semantic.keyform-binding.parameter";
    private static final float COORD_TOLERANCE = 1e-4f;
    private static final String LOCKED = "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy";
    private static final String EXTENDED = "cubism.editor-model.parameter-controllable-source.extended-morph-set";
    private static final String EXTENSIONS = "cubism.editor-model.parameter-controllable-source.extensions";
    private static final String EXTENSION_CLASS = "cubism.editor-model.extended-interpolation.class";
    private static final String CAN_ADD = "cubism.editor-model.morph-target-set.can-add-key";
    private static final String UTILS = "cubism.editor-model.morph-authoring-utils.instance",
            CREATE = "cubism.editor-model.morph-authoring-utils.create-key";
    private static final String UPDATE = "cubism.editor-model.model-source.update-instances";
    private static final String APP = "cubism.editor-model.app-controller.instance",
            PACK = "cubism.editor-model.app-controller.complete-pack";
    private static final String PARTS = "cubism.editor-model.complete-pack.update-part-palette",
            DEFORMERS = "cubism.editor-model.complete-pack.update-deformer-palette";
    private static final String CANVAS = "cubism.editor-model.complete-pack.repaint-canvas";
    private static final String PARAMETERS = "cubism.editor-model.model.parameter-set",
            PARAMETER_LIST = "cubism.editor-model.parameter-set.parameters";
    private static final String PARAMETER_SOURCE = "cubism.editor-model.parameter.source",
            PARAMETER_ID = "cubism.editor-model.parameter-source.id";
    private static final String ID = "cubism.editor-model.id.value";
    private static final String CONSTRAINT_TYPE =
            "com.live2d.cubism.doc.model.morphTarget.MorphTargetBlendWeightConstraint";
    private static final String CONSTRAINT_SET_TYPE =
            "com.live2d.cubism.doc.model.morphTarget.MorphTargetBlendWeightConstraintSet";
    private static final String MORPH_GUID_GETTER = "getMorphTargetParameterGuid",
            CONSTRAINT_GUID_GETTER = "getConstraintParameterGuid";
    private static final String CONSTRAINT_KEY_GETTER = "getConstraintParameterValue", WEIGHT_GETTER = "getBlendWeight";
    private static final String REMOVE = "removeByMorphTargetParameter", TRY_ADD = "tryAdd";
    private static final String UNAVAILABLE = "Unsupported native blend authoring domain.",
            INVALID = "Invalid blend authoring input.";
    private static final String STALE = "Blend authoring source changed.",
            NATIVE_FAILURE = "Native blend operation failed.";
    private static final float ZERO = 0f, MAX_OPACITY = 1.0f, OPACITY_TOLERANCE = 1e-5f, COLOR_TOLERANCE = 1e-5f;
    private static final int MIN_DRAW_ORDER = 0, MAX_DRAW_ORDER = 1000;
    private static final int MAX_KEYS = 64, MAX_POINTS = 32768, COMPONENTS = 2;
    private final VerifiedMemberResolver resolver;
    private final ParameterBindingTarget target;
    private final ParameterId parameterId;
    private final Object source, parameter, modelSource, model;
    private final Runnable current;
    private final EditorAuthoringWriter writer;
    private final EditorAuthoringTransactionCoordinator coordinator;
    private final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding;

    NativeBlendShapeBridge(
            VerifiedMemberResolver resolver,
            ParameterBindingTarget target,
            ParameterId parameterId,
            Object source,
            Object parameter,
            Object modelSource,
            Object model,
            Runnable current,
            EditorAuthoringWriter writer,
            EditorAuthoringTransactionCoordinator coordinator,
            Supplier<EditorAuthoringTransactionCoordinator.Binding> binding) {
        this.resolver = resolver;
        this.target = target;
        this.parameterId = parameterId;
        this.source = source;
        this.parameter = parameter;
        this.modelSource = modelSource;
        this.model = model;
        this.current = current;
        this.writer = writer;
        this.coordinator = coordinator;
        this.binding = binding;
    }

    @Override
    public Snapshot snapshot() {
        return EditorHostThread.dispatch(LABEL, this::read);
    }

    @Override
    public ParameterInterpolation interpolation() {
        return EditorHostThread.dispatch("Cubism BlendShape interpolation read", () -> {
            current.run();
            return new EditorParameterInterpolationAccess(resolver, writer)
                    .readBlendShape(source, call(PARAMETER_GUID, parameter));
        });
    }

    @Override
    public ParameterInterpolationDiagnostics interpolationDiagnostics() {
        return EditorHostThread.dispatch("Cubism BlendShape interpolation diagnostics read", () -> {
            current.run();
            return new EditorParameterInterpolationAccess(resolver, writer)
                    .readBlendShapeDiagnostics(source, call(PARAMETER_GUID, parameter));
        });
    }

    @Override
    public void setInterpolation(ParameterInterpolation settings) {
        Objects.requireNonNull(settings, "settings");
        EditorHostThread.dispatch("Cubism BlendShape interpolation write", () -> {
            current.run();
            new EditorParameterInterpolationAccess(resolver, writer)
                    .writeBlendShape(
                            source,
                            modelSource,
                            target,
                            call(PARAMETER_GUID, parameter),
                            settings,
                            current,
                            coordinator,
                            Objects.requireNonNull(binding.get(), "authoring binding"));
            return null;
        });
    }

    @Override
    public void removeInterpolation() {
        EditorHostThread.dispatch("Cubism BlendShape interpolation remove", () -> {
            current.run();
            new EditorParameterInterpolationAccess(resolver, writer)
                    .removeBlendShape(
                            source,
                            modelSource,
                            target,
                            call(PARAMETER_GUID, parameter),
                            current,
                            coordinator,
                            Objects.requireNonNull(binding.get(), "authoring binding"));
            return null;
        });
    }

    @Override
    public void bakeExtendedInterpolation() {
        EditorHostThread.dispatch("Cubism BlendShape interpolation bake", () -> {
            current.run();
            new EditorParameterInterpolationAccess(resolver, writer)
                    .bakeBlendShape(
                            source,
                            modelSource,
                            target,
                            current,
                            coordinator,
                            Objects.requireNonNull(binding.get(), "authoring binding"));
            return null;
        });
    }

    private Snapshot read() {
        current.run();
        EditorArtMeshMorphState.requireAuthorized(resolver);
        Object set = call(TARGET_SET, source);
        var forms = new LinkedHashMap<String, Form>();
        var nativeGuidObjects = new LinkedHashMap<String, Object>();
        var nativeForms = list(call(formsAlias(), source));
        if (nativeForms.size() > MAX_POINTS) throw unavailable("Keyform count exceeds budget");
        int samples = FIRST_INDEX;
        for (Object form : nativeForms) {
            Object guidObj = call(SEMANTIC_FORM_GUID, form);
            String guid = text(call(FORM_GUID, guidObj));
            Form value = new Form(guid, readGeometry(form));
            samples = Math.addExact(
                    samples, Math.max(SINGLE_ENTRY, value.geometry().positions().size()));
            if (samples > MAX_POINTS) throw unavailable("Total keyform sample budget exceeded");
            if (forms.put(guid, value) != null) throw unavailable("Duplicate keyform guid");
            nativeGuidObjects.put(guid, guidObj);
        }
        var morphGuids = new HashSet<String>();
        var keys = new ArrayList<Key>();
        for (Object key : list(call(TARGETS, set))) {
            String formGuid = text(call(FORM_GUID, call(KEY_FORM, key)));
            var value = forms.get(formGuid);
            if (value == null) throw unavailable("Morph target references missing keyform " + formGuid);
            morphGuids.add(formGuid);
            keys.add(new Key(text(call(GUID, call(KEY_GUID, key))), number(call(KEY_VALUE, key)), value));
        }
        Form base = forms.get(resolveBaseFormGuid(List.copyOf(forms.keySet()), nativeGuidObjects, morphGuids));
        var limits = readWeightLimits(set, new ParameterIndex());
        return new Snapshot(sourceGuid(), base, keys, limits);
    }

    private MetadataRead readMetadata() {
        return readMetadata(new ParameterIndex(), true);
    }

    private MetadataRead readMetadataWithoutLimits() {
        return readMetadata(null, false);
    }

    /** Reads structural blend-shape metadata without decoding keyform vertex arrays. */
    private MetadataRead readMetadata(ParameterIndex parameterIndex, boolean includeWeightLimits) {
        current.run();
        EditorArtMeshMorphState.requireAuthorized(resolver);
        Object set = call(TARGET_SET, source);
        Object rawForms = call(formsAlias(), source);
        var nativeForms = list(rawForms);
        if (nativeForms.size() > MAX_POINTS) throw unavailable("Keyform count exceeds budget");
        var formGuids = new ArrayList<String>(nativeForms.size());
        var nativeByGuid = new LinkedHashMap<String, Object>(nativeForms.size());
        var nativeGuidObjects = includeWeightLimits ? new LinkedHashMap<String, Object>(nativeForms.size()) : null;
        for (Object form : nativeForms) {
            Object guidObj = call(SEMANTIC_FORM_GUID, form);
            String guid = text(call(FORM_GUID, guidObj));
            if (nativeByGuid.put(guid, form) != null) throw unavailable("Duplicate keyform guid");
            formGuids.add(guid);
            if (nativeGuidObjects != null) {
                nativeGuidObjects.put(guid, guidObj);
            }
        }
        var morphGuids = new HashSet<String>();
        var keys = new ArrayList<KeyMeta>();
        for (Object key : list(call(TARGETS, set))) {
            String formGuid = text(call(FORM_GUID, call(KEY_FORM, key)));
            if (!nativeByGuid.containsKey(formGuid)) {
                throw unavailable("Morph target references missing keyform " + formGuid);
            }
            morphGuids.add(formGuid);
            keys.add(new KeyMeta(text(call(GUID, call(KEY_GUID, key))), number(call(KEY_VALUE, key)), formGuid));
        }
        String baseFormGuid;
        if (includeWeightLimits) {
            baseFormGuid = resolveBaseFormGuid(formGuids, nativeGuidObjects, morphGuids);
        } else {
            if (formGuids.size() <= morphGuids.size()) {
                throw unavailable("Source has no ordinary base keyform");
            }
            baseFormGuid = "";
        }
        var limits = includeWeightLimits ? readWeightLimits(set, parameterIndex) : List.<WeightLimit>of();
        var snapshot = new MetadataSnapshot(
                sourceGuid(), baseFormGuid, List.copyOf(formGuids), List.copyOf(keys), List.copyOf(limits));
        return new MetadataRead(snapshot, nativeByGuid, rawForms, set);
    }

    private List<WeightLimit> readWeightLimits(Object set, ParameterIndex parameterIndex) {
        var limits = new ArrayList<WeightLimit>();
        Object nativeGuid = call(PARAMETER_GUID, parameter);
        for (Object constraint : list(call(ENTRIES, call(CONSTRAINTS, set)))) {
            if (nativeGuid.equals(invoke(constraint, MORPH_GUID_GETTER))) {
                Object guid = invoke(constraint, CONSTRAINT_GUID_GETTER);
                limits.add(new WeightLimit(
                        parameterIndex.id(guid),
                        number(invoke(constraint, CONSTRAINT_KEY_GETTER)),
                        number(invoke(constraint, WEIGHT_GETTER))));
            }
        }
        return limits;
    }

    /** Resolves the invariant base keyform excluding morph targets so appending morph keys never shifts base. */
    private String resolveBaseFormGuid(
            List<String> formGuids, Map<String, Object> nativeGuidObjects, Set<String> morphGuids) {
        var ordinary = new ArrayList<String>();
        for (String formGuid : formGuids) {
            if (!morphGuids.contains(formGuid)) {
                ordinary.add(formGuid);
            }
        }
        if (ordinary.isEmpty()) {
            throw unavailable("Source has no ordinary base keyform");
        }
        if (ordinary.size() == SINGLE_ENTRY) {
            return ordinary.get(FIRST_INDEX);
        }
        String gridBase = resolveDefaultGridFormGuid(ordinary, nativeGuidObjects);
        if (gridBase != null) {
            return gridBase;
        }
        return ordinary.get(ordinary.size() / COMPONENTS);
    }

    /** Finds the ordinary keyform matching the default-coordinate grid cell when semantic grid selectors exist. */
    private String resolveDefaultGridFormGuid(List<String> ordinary, Map<String, Object> nativeGuidObjects) {
        try {
            Object grid = call(GRID, source);
            var defaultByBinding = EditorMorphGridSupport.defaultByBinding(
                    resolver, list(call(BINDINGS, grid)), NativeBlendShapeBridge::unavailable);
            for (String candidate : ordinary) {
                Object formGuidObj = nativeGuidObjects.get(candidate);
                for (Object row : list(call(GRID_FORMS_FOR_GUID, grid, formGuidObj))) {
                    if (EditorMorphGridSupport.isDefaultGridRow(
                            resolver, row, defaultByBinding, NativeBlendShapeBridge::unavailable)) {
                        return candidate;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Fall back to middle ordinary form when grid coordinate selectors are absent in mock fixtures.
        }
        return null;
    }

    @Override
    public void bind(List<Float> keys) {
        List<Float> input = List.copyOf(keys);
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            float defaultValue = number(call(DEFAULT, parameter));
            long defaultCount =
                    input.stream().filter(key -> key == defaultValue).count();
            if (input.size() < COMPONENTS || input.size() > MAX_KEYS || defaultCount != SINGLE_ENTRY) {
                throw invalid("bind requires 2..64 keys including exactly one default key (" + defaultValue + ")");
            }
            MetadataRead beforeRead = readMetadata();
            MetadataSnapshot before = beforeRead.snapshot();
            String guid = parameterGuid();
            float snapEpsilon = number(call(EPSILON, parameter));
            var existingForGuid = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(guid))
                    .map(KeyMeta::value)
                    .toList();
            var seen = new ArrayList<Float>();
            for (float key : input) {
                validateKey(key);
                if (seen.stream().anyMatch(previous -> Math.abs(previous - key) <= snapEpsilon)) {
                    throw invalid("Duplicate or too-close key in bind: " + key);
                }
                seen.add(key);
            }
            var added = input.stream()
                    .filter(key -> key != defaultValue)
                    .filter(key -> existingForGuid.stream().noneMatch(e -> Math.abs(e - key) <= snapEpsilon))
                    .sorted()
                    .toList();
            if (added.isEmpty()) return null;
            var expectedValuesForGuid = new ArrayList<>(existingForGuid);
            expectedValuesForGuid.addAll(added);
            expectedValuesForGuid.sort(Float::compare);
            write(
                    beforeRead,
                    () -> {
                        for (float key : added) {
                            Object set = call(TARGET_SET, source);
                            if (!Boolean.TRUE.equals(call(CAN_ADD, set, parameter, key))) {
                                throw invalid("Native canAddKey rejected key=" + key + " on " + target.id() + " for "
                                        + parameterId.value());
                            }
                            Object result = call(
                                    CREATE,
                                    resolver.readStaticField(UTILS),
                                    model,
                                    source,
                                    key,
                                    call(PARAMETER_GUID, parameter),
                                    null);
                            if (result == null) {
                                throw unavailable(
                                        "Native morph createKey returned null for key=" + key + " on " + target.id());
                            }
                        }
                    },
                    () -> {
                        var after = readMetadata().snapshot();
                        var afterForGuid = after.keys().stream()
                                .filter(key -> key.parameterGuid().equals(guid))
                                .toList();
                        return after.baseFormGuid().equals(before.baseFormGuid())
                                && after.sourceGuid().equals(before.sourceGuid())
                                && after.weightLimits().equals(before.weightLimits())
                                && after.keys().stream()
                                        .filter(key -> !key.parameterGuid().equals(guid))
                                        .toList()
                                        .equals(before.keys().stream()
                                                .filter(key ->
                                                        !key.parameterGuid().equals(guid))
                                                .toList())
                                && afterForGuid.stream()
                                        .map(KeyMeta::value)
                                        .sorted()
                                        .toList()
                                        .equals(expectedValuesForGuid)
                                && afterForGuid.stream()
                                                .map(KeyMeta::formGuid)
                                                .distinct()
                                                .count()
                                        == expectedValuesForGuid.size();
                    },
                    () -> readMetadata().snapshot().equals(before));
            return null;
        });
    }

    @Override
    public void deleteKey(float key) {
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            validateNonDefaultKey(key);
            MetadataRead beforeRead = readMetadata();
            MetadataSnapshot before = beforeRead.snapshot();
            String guid = parameterGuid();
            KeyMeta selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(guid) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            String targetFormGuid = selected.formGuid();
            boolean lastKeyForParameter = before.keys().stream()
                            .filter(k -> k.parameterGuid().equals(guid))
                            .count()
                    == SINGLE_ENTRY;
            var expectedKeys = new ArrayList<>(before.keys());
            expectedKeys.remove(selected);
            var expectedLimits = lastKeyForParameter ? List.<WeightLimit>of() : before.weightLimits();
            boolean formBecomesOrphan =
                    expectedKeys.stream().noneMatch(k -> k.formGuid().equals(targetFormGuid));
            var expectedFormGuids = formBecomesOrphan
                    ? before.formGuids().stream()
                            .filter(g -> !g.equals(targetFormGuid))
                            .toList()
                    : before.formGuids();
            write(
                    beforeRead,
                    () -> {
                        Object set = call(TARGET_SET, source);
                        Object nativeTarget = nativeMorphTarget(set, guid, targetFormGuid, key);
                        call(TARGET_REMOVE, set, nativeTarget);
                        removeOrphanedForms(set, Set.of(targetFormGuid));
                        if (lastKeyForParameter && !before.weightLimits().isEmpty()) {
                            invoke(call(CONSTRAINTS, set), REMOVE, call(PARAMETER_GUID, parameter));
                        }
                    },
                    () -> readMetadata()
                            .snapshot()
                            .equals(new MetadataSnapshot(
                                    before.sourceGuid(),
                                    before.baseFormGuid(),
                                    expectedFormGuids,
                                    expectedKeys,
                                    expectedLimits)),
                    () -> readMetadata().snapshot().equals(before));
            return null;
        });
    }

    @Override
    public void unbind() {
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            MetadataRead beforeRead = readMetadata();
            MetadataSnapshot before = beforeRead.snapshot();
            String guid = parameterGuid();
            var toRemove = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(guid))
                    .toList();
            if (toRemove.isEmpty() && before.weightLimits().isEmpty()) return null;
            var removedFormGuids = new HashSet<String>();
            for (KeyMeta k : toRemove) {
                removedFormGuids.add(k.formGuid());
            }
            var expectedKeys = before.keys().stream()
                    .filter(k -> !k.parameterGuid().equals(guid))
                    .toList();
            var orphanFormGuids = new HashSet<>(removedFormGuids);
            for (KeyMeta k : expectedKeys) {
                orphanFormGuids.remove(k.formGuid());
            }
            var expectedFormGuids = before.formGuids().stream()
                    .filter(g -> !orphanFormGuids.contains(g))
                    .toList();
            write(
                    beforeRead,
                    () -> {
                        Object set = call(TARGET_SET, source);
                        var matchingTargets = new ArrayList<Object>();
                        for (Object t : list(call(TARGETS, set))) {
                            if (guid.equals(text(call(GUID, call(KEY_GUID, t))))) {
                                matchingTargets.add(t);
                            }
                        }
                        for (Object t : matchingTargets) {
                            call(TARGET_REMOVE, set, t);
                        }
                        removeOrphanedForms(set, removedFormGuids);
                        if (!before.weightLimits().isEmpty()) {
                            invoke(call(CONSTRAINTS, set), REMOVE, call(PARAMETER_GUID, parameter));
                        }
                    },
                    () -> readMetadata()
                            .snapshot()
                            .equals(new MetadataSnapshot(
                                    before.sourceGuid(),
                                    before.baseFormGuid(),
                                    expectedFormGuids,
                                    expectedKeys,
                                    List.of())),
                    () -> readMetadata().snapshot().equals(before));
            return null;
        });
    }

    @Override
    public void moveKey(float fromKey, float toKey) {
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            validateNonDefaultKey(fromKey);
            validateNonDefaultKey(toKey);
            MetadataRead beforeRead = readMetadata();
            MetadataSnapshot before = beforeRead.snapshot();
            String guid = parameterGuid();
            KeyMeta selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(guid) && k.value() == fromKey)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            if (Float.compare(fromKey, toKey) == 0) return null;
            float snapEpsilon = number(call(EPSILON, parameter));
            for (KeyMeta other : before.keys()) {
                if (!other.equals(selected)
                        && other.parameterGuid().equals(guid)
                        && Math.abs(other.value() - toKey) <= snapEpsilon) {
                    throw invalid("BlendShape target key " + toKey + " collides with existing key " + other.value());
                }
            }
            String targetFormGuid = selected.formGuid();
            var expected = new KeyMeta(selected.parameterGuid(), toKey, selected.formGuid());
            var desired = new ArrayList<>(before.keys());
            desired.set(desired.indexOf(selected), expected);
            write(
                    beforeRead,
                    () -> {
                        Object set = call(TARGET_SET, source);
                        Object nativeTarget = nativeMorphTarget(set, guid, targetFormGuid, fromKey);
                        Object utils = resolver.readStaticField(MORPH_TARGET_UTILS);
                        call(
                                MORPH_TARGET_CHANGE_PARAMETER,
                                utils,
                                nativeTarget,
                                call(PARAMETER_GUID, parameter),
                                Float.valueOf(toKey));
                    },
                    () -> readMetadata()
                            .snapshot()
                            .equals(new MetadataSnapshot(
                                    before.sourceGuid(),
                                    before.baseFormGuid(),
                                    before.formGuids(),
                                    desired,
                                    before.weightLimits())),
                    () -> readMetadata().snapshot().equals(before));
            return null;
        });
    }

    @Override
    public void write(float key, Geometry geometry) {
        Objects.requireNonNull(geometry);
        if (isAttributeOnlyTarget()) {
            throw unavailable("Geometry writes are not supported on attribute-only target: " + target.type());
        }
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            validateNonDefaultKey(key);
            MetadataRead beforeRead = readMetadataWithoutLimits();
            MetadataSnapshot before = beforeRead.snapshot();
            String paramGuid = parameterGuid();
            KeyMeta selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(paramGuid) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            String targetGuid = selected.formGuid();
            Object targetForm = beforeRead.nativeFormsByGuid().get(targetGuid);
            if (targetForm == null) throw new NoSuchElementException();
            Geometry old = readGeometry(targetForm);
            if ((old.rotation() == null) != (geometry.rotation() == null)
                    || old.positions().size() != geometry.positions().size()) throw invalid();
            Geometry expected = normalizeExpectedGeometry(old, geometry);
            if (old.equals(expected)) return null;
            write(
                    beforeRead,
                    () -> setGeometry(targetForm, expected),
                    () -> hasExpectedStructure(before, targetForm, targetGuid)
                            && readGeometry(targetForm).equals(expected),
                    () -> readMetadataWithoutLimits().snapshot().equals(before)
                            && readGeometry(nativeForm(targetGuid)).equals(old));
            return null;
        });
    }

    @Override
    public void writeOpacity(float key, float opacity) {
        if (!Float.isFinite(opacity) || opacity < ZERO || opacity > MAX_OPACITY) throw invalid();
        String opacityGetter = opacityReadAlias();
        String opacitySetter = opacityWriteAlias();
        if (opacityGetter == null || opacitySetter == null) {
            throw unavailable("Opacity is not supported on target " + target.type() + " in this Cubism Editor version");
        }
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            validateNonDefaultKey(key);
            MetadataRead beforeRead = readMetadataWithoutLimits();
            MetadataSnapshot before = beforeRead.snapshot();
            String paramGuid = parameterGuid();
            KeyMeta selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(paramGuid) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            String targetGuid = selected.formGuid();
            Object targetForm = beforeRead.nativeFormsByGuid().get(targetGuid);
            if (targetForm == null) throw new NoSuchElementException();
            float currentOpacity = number(call(opacityGetter, targetForm));
            if (Float.compare(currentOpacity, opacity) == 0) return null;
            write(
                    beforeRead,
                    () -> call(opacitySetter, targetForm, opacity),
                    () -> {
                        float updated = number(call(opacityGetter, targetForm));
                        return Math.abs(updated - opacity) <= OPACITY_TOLERANCE
                                && hasExpectedStructure(before, targetForm, targetGuid);
                    },
                    () -> Float.compare(number(call(opacityGetter, nativeForm(targetGuid))), currentOpacity) == 0
                            && readMetadataWithoutLimits().snapshot().equals(before));
            return null;
        });
    }

    @Override
    public Map<String, Float> formOpacities() {
        return EditorHostThread.dispatch(LABEL, () -> {
            current.run();
            EditorArtMeshMorphState.requireAuthorized(resolver);
            String opacityGetter = opacityReadAlias();
            if (opacityGetter == null) {
                return Map.of();
            }
            var result = new LinkedHashMap<String, Float>();
            for (Object form : list(call(formsAlias(), source))) {
                String guid = text(call(FORM_GUID, call(SEMANTIC_FORM_GUID, form)));
                Object raw = call(opacityGetter, form);
                if (raw instanceof Number n && Float.isFinite(n.floatValue())) {
                    result.put(guid, n.floatValue());
                }
            }
            return Collections.unmodifiableMap(result);
        });
    }

    @Override
    public void writeDrawOrder(float key, int drawOrder) {
        String drawOrderGetter = drawOrderReadAlias();
        String drawOrderSetter = drawOrderWriteAlias();
        if (drawOrderGetter == null || drawOrderSetter == null) {
            throw unavailable(
                    "Draw order is not supported on target " + target.type() + " in this Cubism Editor version");
        }
        if (drawOrder < MIN_DRAW_ORDER || drawOrder > MAX_DRAW_ORDER) {
            throw invalid("BlendShape draw order must be between 0 and 1000: " + drawOrder);
        }
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            validateNonDefaultKey(key);
            MetadataRead beforeRead = readMetadataWithoutLimits();
            MetadataSnapshot before = beforeRead.snapshot();
            String paramGuid = parameterGuid();
            KeyMeta selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(paramGuid) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            String targetGuid = selected.formGuid();
            Object targetForm = beforeRead.nativeFormsByGuid().get(targetGuid);
            if (targetForm == null) throw new NoSuchElementException();
            int currentOrder = intValue(call(drawOrderGetter, targetForm));
            if (currentOrder == drawOrder) return null;
            write(
                    beforeRead,
                    () -> call(drawOrderSetter, targetForm, drawOrder),
                    () -> {
                        int updated = intValue(call(drawOrderGetter, targetForm));
                        return updated == drawOrder && hasExpectedStructure(before, targetForm, targetGuid);
                    },
                    () -> intValue(call(drawOrderGetter, nativeForm(targetGuid))) == currentOrder
                            && readMetadataWithoutLimits().snapshot().equals(before));
            return null;
        });
    }

    @Override
    public Map<String, Integer> formDrawOrders() {
        return EditorHostThread.dispatch(LABEL, () -> {
            current.run();
            EditorArtMeshMorphState.requireAuthorized(resolver);
            String drawOrderGetter = drawOrderReadAlias();
            if (drawOrderGetter == null) {
                return Map.of();
            }
            var result = new LinkedHashMap<String, Integer>();
            for (Object form : list(call(formsAlias(), source))) {
                String guid = text(call(FORM_GUID, call(SEMANTIC_FORM_GUID, form)));
                Object raw = call(drawOrderGetter, form);
                if (raw instanceof Integer order) {
                    result.put(guid, order);
                }
            }
            return Collections.unmodifiableMap(result);
        });
    }

    @Override
    public void writeMultiplyColor(float key, Color color) {
        String alias = multiplyColorAlias();
        if (alias == null) {
            throw unavailable(
                    "Multiply color is not supported on target " + target.type() + " in this Cubism Editor version");
        }
        writeColor(key, Objects.requireNonNull(color, "color"), alias);
    }

    @Override
    public Map<String, Color> formMultiplyColors() {
        return readFormColors(multiplyColorAlias());
    }

    @Override
    public void writeScreenColor(float key, Color color) {
        String alias = screenColorAlias();
        if (alias == null) {
            throw unavailable(
                    "Screen color is not supported on target " + target.type() + " in this Cubism Editor version");
        }
        writeColor(key, Objects.requireNonNull(color, "color"), alias);
    }

    @Override
    public Map<String, Color> formScreenColors() {
        return readFormColors(screenColorAlias());
    }

    @Override
    public void writeGlueIntensity(float key, float intensity) {
        if (target.type() != ParameterBindingTargetType.GLUE) {
            throw unavailable("Glue intensity is only supported on Glue targets: " + target.id());
        }
        if (!Float.isFinite(intensity) || intensity < ZERO || intensity > MAX_OPACITY) {
            throw invalid("BlendShape glue intensity must be within [0, 1]: " + intensity);
        }
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            validateNonDefaultKey(key);
            MetadataRead beforeRead = readMetadataWithoutLimits();
            MetadataSnapshot before = beforeRead.snapshot();
            String paramGuid = parameterGuid();
            KeyMeta selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(paramGuid) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            String targetGuid = selected.formGuid();
            Object targetForm = beforeRead.nativeFormsByGuid().get(targetGuid);
            if (targetForm == null) throw new NoSuchElementException();
            float currentIntensity = number(call(GLUE_FORM_INTENSITY, targetForm));
            if (Float.compare(currentIntensity, intensity) == 0) return null;
            write(
                    beforeRead,
                    () -> call(GLUE_FORM_SET_INTENSITY, targetForm, intensity),
                    () -> {
                        float updated = number(call(GLUE_FORM_INTENSITY, targetForm));
                        return Math.abs(updated - intensity) <= OPACITY_TOLERANCE
                                && hasExpectedStructure(before, targetForm, targetGuid);
                    },
                    () -> Float.compare(number(call(GLUE_FORM_INTENSITY, nativeForm(targetGuid))), currentIntensity)
                                    == 0
                            && readMetadataWithoutLimits().snapshot().equals(before));
            return null;
        });
    }

    @Override
    public Map<String, Float> formGlueIntensities() {
        if (target.type() != ParameterBindingTargetType.GLUE) {
            return Map.of();
        }
        return EditorHostThread.dispatch(LABEL, () -> {
            current.run();
            EditorArtMeshMorphState.requireAuthorized(resolver);
            var result = new LinkedHashMap<String, Float>();
            for (Object form : list(call(formsAlias(), source))) {
                String guid = text(call(FORM_GUID, call(SEMANTIC_FORM_GUID, form)));
                Object raw = call(GLUE_FORM_INTENSITY, form);
                if (raw instanceof Number n && Float.isFinite(n.floatValue())) {
                    result.put(guid, n.floatValue());
                }
            }
            return Collections.unmodifiableMap(result);
        });
    }

    @Override
    public Map<ParameterId, Float> editBaseParameters(float key) {
        return EditorHostThread.dispatch(LABEL, () -> {
            current.run();
            EditorArtMeshMorphState.requireAuthorized(resolver);
            validateNonDefaultKey(key);
            MetadataRead meta = readMetadataWithoutLimits();
            String paramGuid = parameterGuid();
            KeyMeta selected = meta.snapshot().keys().stream()
                    .filter(k -> k.parameterGuid().equals(paramGuid) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            Object nativeTarget = nativeMorphTarget(meta.nativeTargetSet(), paramGuid, selected.formGuid(), key);
            Object baseMap = call(MORPH_TARGET_EDIT_BASE_MAP, nativeTarget);
            if (baseMap == null) {
                return Map.of();
            }
            return readEditBaseParameters(baseMap, new ParameterIndex());
        });
    }

    @Override
    public void captureEditBaseParameters(float key) {
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            validateNonDefaultKey(key);
            var parameterIndex = new ParameterIndex();
            MetadataRead beforeRead = readMetadataWithoutLimits();
            MetadataSnapshot before = beforeRead.snapshot();
            String paramGuid = parameterGuid();
            KeyMeta selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(paramGuid) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            String targetGuid = selected.formGuid();
            Object nativeTarget = nativeMorphTarget(beforeRead.nativeTargetSet(), paramGuid, targetGuid, key);
            Object baseMap = call(MORPH_TARGET_EDIT_BASE_MAP, nativeTarget);
            if (baseMap == null) {
                throw unavailable("Morph target editBaseParameterMap is unavailable");
            }
            Map<ParameterId, Float> beforeMap = readEditBaseParameters(baseMap, parameterIndex);
            write(
                    beforeRead,
                    () -> {
                        Object currentTarget = nativeMorphTarget(call(TARGET_SET, source), paramGuid, targetGuid, key);
                        Object currentBaseMap = call(MORPH_TARGET_EDIT_BASE_MAP, currentTarget);
                        if (currentBaseMap == null) {
                            throw unavailable("Morph target editBaseParameterMap is unavailable");
                        }
                        call(EDIT_BASE_MAP_SETUP, currentBaseMap, source, call(PARAMETERS, model));
                    },
                    () -> {
                        Object currentTarget = nativeMorphTarget(call(TARGET_SET, source), paramGuid, targetGuid, key);
                        return call(MORPH_TARGET_EDIT_BASE_MAP, currentTarget) != null
                                && hasExpectedStructure(before, nativeForm(targetGuid), targetGuid);
                    },
                    () -> {
                        Object currentTarget = nativeMorphTarget(call(TARGET_SET, source), paramGuid, targetGuid, key);
                        Object currentBaseMap = call(MORPH_TARGET_EDIT_BASE_MAP, currentTarget);
                        Map<ParameterId, Float> restoredMap = currentBaseMap == null
                                ? Map.of()
                                : readEditBaseParameters(currentBaseMap, parameterIndex);
                        return editBaseMapsEqual(restoredMap, beforeMap)
                                && readMetadataWithoutLimits().snapshot().equals(before);
                    });
            return null;
        });
    }

    @Override
    public void writeEditBaseParameters(float key, Map<ParameterId, Float> baseParameters) {
        Objects.requireNonNull(baseParameters, "baseParameters");
        var desired = new LinkedHashMap<ParameterId, Float>(baseParameters.size());
        for (Map.Entry<ParameterId, Float> entry : baseParameters.entrySet()) {
            ParameterId pid = Objects.requireNonNull(entry.getKey(), "baseParameters key");
            Float val = Objects.requireNonNull(entry.getValue(), "baseParameters value");
            if (!Float.isFinite(val)) {
                throw invalid("Edit base parameter value must be finite for " + pid.value());
            }
            desired.put(pid, val);
        }
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            validateNonDefaultKey(key);
            var parameterIndex = new ParameterIndex();
            MetadataRead beforeRead = readMetadataWithoutLimits();
            MetadataSnapshot before = beforeRead.snapshot();
            String paramGuid = parameterGuid();
            KeyMeta selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(paramGuid) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            String targetGuid = selected.formGuid();
            Object nativeTarget = nativeMorphTarget(beforeRead.nativeTargetSet(), paramGuid, targetGuid, key);
            Object baseMap = call(MORPH_TARGET_EDIT_BASE_MAP, nativeTarget);
            if (baseMap == null) {
                throw unavailable("Morph target editBaseParameterMap is unavailable");
            }
            var nativeEntries = new ArrayList<Object>(desired.size());
            for (Map.Entry<ParameterId, Float> entry : desired.entrySet()) {
                Object paramSource = parameterIndex.source(entry.getKey());
                float val = entry.getValue();
                if (val < number(call(MINIMUM, paramSource)) || val > number(call(MAXIMUM, paramSource))) {
                    throw invalid("Edit base parameter value " + val + " outside range for "
                            + entry.getKey().value());
                }
                nativeEntries.add(createPair(baseMap, call(PARAMETER_GUID, paramSource), Float.valueOf(val)));
            }
            Map<ParameterId, Float> beforeMap = readEditBaseParameters(baseMap, parameterIndex);
            if (editBaseMapsEqual(beforeMap, desired)) return null;
            write(
                    beforeRead,
                    () -> {
                        Object currentTarget = nativeMorphTarget(call(TARGET_SET, source), paramGuid, targetGuid, key);
                        Object currentBaseMap = call(MORPH_TARGET_EDIT_BASE_MAP, currentTarget);
                        if (currentBaseMap == null) {
                            throw unavailable("Morph target editBaseParameterMap is unavailable");
                        }
                        if (nativeEntries.isEmpty()) {
                            call(EDIT_BASE_MAP_CLEAR, currentBaseMap);
                        } else {
                            call(EDIT_BASE_MAP_SETUP_EXE, currentBaseMap, nativeEntries);
                        }
                    },
                    () -> {
                        Object currentTarget = nativeMorphTarget(call(TARGET_SET, source), paramGuid, targetGuid, key);
                        Object currentBaseMap = call(MORPH_TARGET_EDIT_BASE_MAP, currentTarget);
                        Map<ParameterId, Float> actual = currentBaseMap == null
                                ? Map.of()
                                : readEditBaseParameters(currentBaseMap, parameterIndex);
                        return editBaseMapsClose(actual, desired)
                                && hasExpectedStructure(before, nativeForm(targetGuid), targetGuid);
                    },
                    () -> {
                        Object currentTarget = nativeMorphTarget(call(TARGET_SET, source), paramGuid, targetGuid, key);
                        Object currentBaseMap = call(MORPH_TARGET_EDIT_BASE_MAP, currentTarget);
                        Map<ParameterId, Float> restoredMap = currentBaseMap == null
                                ? Map.of()
                                : readEditBaseParameters(currentBaseMap, parameterIndex);
                        return editBaseMapsEqual(restoredMap, beforeMap)
                                && readMetadataWithoutLimits().snapshot().equals(before);
                    });
            return null;
        });
    }

    @Override
    public void clearEditBaseParameters(float key) {
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            validateNonDefaultKey(key);
            var parameterIndex = new ParameterIndex();
            MetadataRead beforeRead = readMetadataWithoutLimits();
            MetadataSnapshot before = beforeRead.snapshot();
            String paramGuid = parameterGuid();
            KeyMeta selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(paramGuid) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            String targetGuid = selected.formGuid();
            Object nativeTarget = nativeMorphTarget(beforeRead.nativeTargetSet(), paramGuid, targetGuid, key);
            Object baseMap = call(MORPH_TARGET_EDIT_BASE_MAP, nativeTarget);
            if (baseMap == null) return null;
            Map<ParameterId, Float> beforeMap = readEditBaseParameters(baseMap, parameterIndex);
            if (beforeMap.isEmpty()) return null;
            write(
                    beforeRead,
                    () -> {
                        Object currentTarget = nativeMorphTarget(call(TARGET_SET, source), paramGuid, targetGuid, key);
                        Object currentBaseMap = call(MORPH_TARGET_EDIT_BASE_MAP, currentTarget);
                        if (currentBaseMap != null) {
                            call(EDIT_BASE_MAP_CLEAR, currentBaseMap);
                        }
                    },
                    () -> {
                        Object currentTarget = nativeMorphTarget(call(TARGET_SET, source), paramGuid, targetGuid, key);
                        Object currentBaseMap = call(MORPH_TARGET_EDIT_BASE_MAP, currentTarget);
                        Map<ParameterId, Float> actual = currentBaseMap == null
                                ? Map.of()
                                : readEditBaseParameters(currentBaseMap, parameterIndex);
                        return actual.isEmpty() && hasExpectedStructure(before, nativeForm(targetGuid), targetGuid);
                    },
                    () -> {
                        Object currentTarget = nativeMorphTarget(call(TARGET_SET, source), paramGuid, targetGuid, key);
                        Object currentBaseMap = call(MORPH_TARGET_EDIT_BASE_MAP, currentTarget);
                        Map<ParameterId, Float> restoredMap = currentBaseMap == null
                                ? Map.of()
                                : readEditBaseParameters(currentBaseMap, parameterIndex);
                        return editBaseMapsEqual(restoredMap, beforeMap)
                                && readMetadataWithoutLimits().snapshot().equals(before);
                    });
            return null;
        });
    }

    private void writeColor(float key, Color color, String colorAlias) {
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            validateNonDefaultKey(key);
            MetadataRead beforeRead = readMetadataWithoutLimits();
            MetadataSnapshot before = beforeRead.snapshot();
            String paramGuid = parameterGuid();
            KeyMeta selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(paramGuid) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            String targetGuid = selected.formGuid();
            Object targetForm = beforeRead.nativeFormsByGuid().get(targetGuid);
            if (targetForm == null) throw new NoSuchElementException();
            Object hostColor = call(colorAlias, targetForm);
            if (hostColor == null) throw unavailable("Form color is unavailable");
            Color currentColor = readColor(hostColor);
            if (colorsEqual(currentColor, color)) return null;
            write(
                    beforeRead,
                    () -> {
                        Object targetColor = call(colorAlias, targetForm);
                        if (targetColor == null) throw unavailable("Form color is unavailable");
                        setHostColor(targetColor, color);
                    },
                    () -> {
                        Object updatedColor = call(colorAlias, targetForm);
                        return updatedColor != null
                                && colorsClose(readColor(updatedColor), color)
                                && hasExpectedStructure(before, targetForm, targetGuid);
                    },
                    () -> {
                        Object restoredColor = call(colorAlias, nativeForm(targetGuid));
                        return restoredColor != null
                                && colorsEqual(readColor(restoredColor), currentColor)
                                && readMetadataWithoutLimits().snapshot().equals(before);
                    });
            return null;
        });
    }

    private Map<String, Color> readFormColors(String colorAlias) {
        return EditorHostThread.dispatch(LABEL, () -> {
            current.run();
            EditorArtMeshMorphState.requireAuthorized(resolver);
            if (colorAlias == null) {
                return Map.of();
            }
            var result = new LinkedHashMap<String, Color>();
            for (Object form : list(call(formsAlias(), source))) {
                String guid = text(call(FORM_GUID, call(SEMANTIC_FORM_GUID, form)));
                Object raw = call(colorAlias, form);
                if (raw != null) {
                    result.put(guid, readColor(raw));
                }
            }
            return Collections.unmodifiableMap(result);
        });
    }

    @Override
    public void setWeightLimits(List<WeightLimit> limits) {
        List<WeightLimit> input = List.copyOf(limits);
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            var parameterIndex = new ParameterIndex();
            MetadataRead beforeRead = readMetadata(parameterIndex, true);
            MetadataSnapshot before = beforeRead.snapshot();
            String paramGuid = parameterGuid();
            if (input.size() > MAX_KEYS
                    || before.keys().stream().noneMatch(k -> k.parameterGuid().equals(paramGuid))) throw invalid();
            var seen = new HashSet<WeightLimit>();
            var nativeParameters = new ArrayList<Object>(input.size());
            for (WeightLimit limit : input) {
                if (!seen.add(limit) || limit.parameterId().equals(parameterId)) throw invalid();
                Object constraint = parameterIndex.source(limit.parameterId());
                if (limit.key() < number(call(MINIMUM, constraint)) || limit.key() > number(call(MAXIMUM, constraint)))
                    throw invalid();
                nativeParameters.add(call(PARAMETER_GUID, constraint));
            }
            if (before.weightLimits().equals(input)) return null;
            Object constraints = call(CONSTRAINTS, beforeRead.nativeTargetSet());
            Object guid = call(PARAMETER_GUID, parameter);
            write(
                    beforeRead,
                    () -> {
                        invoke(constraints, REMOVE, guid);
                        for (int index = FIRST_INDEX; index < input.size(); index++) {
                            var limit = input.get(index);
                            if (!Boolean.TRUE.equals(invoke(
                                    constraints,
                                    TRY_ADD,
                                    guid,
                                    nativeParameters.get(index),
                                    limit.key(),
                                    limit.weight()))) throw invalid();
                        }
                    },
                    () -> readMetadata(parameterIndex, true)
                            .snapshot()
                            .equals(new MetadataSnapshot(
                                    before.sourceGuid(),
                                    before.baseFormGuid(),
                                    before.formGuids(),
                                    before.keys(),
                                    input)),
                    () -> readMetadata(parameterIndex, true).snapshot().equals(before));
            return null;
        });
    }

    private void write(MetadataRead before, Runnable mutation, BooleanSupplier applied, BooleanSupplier restored) {
        String expectedSourceGuid = before.snapshot().sourceGuid();
        var undo = new EditorArtMeshMorphUndo(
                resolver, source, before.nativeFormList(), before.nativeTargetSet(), current, this::refresh);
        writer.apply(EditorAuthoringWrite.of(OPERATION, LABEL)
                .subject(target.id())
                .admit((edit, label) -> {
                    verifySourceIdentity(expectedSourceGuid);
                    undo.admit(edit, label);
                })
                .mutate(() -> {
                    admitDomain();
                    verifySourceIdentity(expectedSourceGuid);
                    mutation.run();
                    ExtendedInterpolationSync.rebuild(resolver, source);
                    coordinator.evaluateStoredSource(binding.get(), modelSource, () -> call(UPDATE, modelSource));
                })
                .verifyApplied(applied)
                .compensate(undo::restore)
                .restored(restored)
                .refresh(Set.of(
                        EditorRefreshRequirement.PARAMETER_PALETTE,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.DEFORMER_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private void verifySourceIdentity(String expectedSourceGuid) {
        current.run();
        if (!expectedSourceGuid.equals(sourceGuid())) throw new IllegalStateException(STALE);
    }

    private boolean hasExpectedStructure(MetadataSnapshot before, Object targetForm, String targetGuid) {
        return sourceGuid().equals(before.sourceGuid())
                && targetGuid.equals(formGuid(targetForm))
                && list(call(formsAlias(), source)).size() == before.formGuids().size()
                && list(call(TARGETS, call(TARGET_SET, source))).size()
                        == before.keys().size();
    }

    private String sourceGuid() {
        return text(call(GUID, call(sourceGuidAlias(), source)));
    }

    private String formGuid(Object nativeForm) {
        return text(call(FORM_GUID, call(SEMANTIC_FORM_GUID, nativeForm)));
    }

    private void admitDomain() {
        current.run();
        EditorArtMeshMorphState.requireAuthorized(resolver);
        if (!Boolean.TRUE.equals(call(MORPH, parameter))) {
            throw unavailable("Parameter is not a BlendShape morph target: " + parameterId.value());
        }
        float min = number(call(MINIMUM, parameter));
        float def = number(call(DEFAULT, parameter));
        float max = number(call(MAXIMUM, parameter));
        float snapEpsilon = number(call(EPSILON, parameter));
        if (min >= max || def < min || def > max || snapEpsilon < ZERO || snapEpsilon >= (max - min)) {
            throw unavailable("Invalid BlendShape parameter range or default: " + parameterId.value());
        }
        if (!Boolean.FALSE.equals(call(LOCKED, source))) {
            throw unavailable("Target is locked in hierarchy: " + target.id());
        }
        if (call(EXTENDED, source) != null && !ExtendedInterpolationSync.isSupported(resolver, source)) {
            throw unavailable("Target has unsupported extended morph set: " + target.id());
        }
    }

    private void validateKey(float key) {
        if (!Float.isFinite(key) || key < number(call(MINIMUM, parameter)) || key > number(call(MAXIMUM, parameter))) {
            throw invalid("BlendShape key " + key + " outside range for " + parameterId.value());
        }
    }

    private void validateNonDefaultKey(float key) {
        validateKey(key);
        float defaultValue = number(call(DEFAULT, parameter));
        float snapEpsilon = number(call(EPSILON, parameter));
        if (Math.abs(key - defaultValue) <= snapEpsilon) {
            throw invalid("BlendShape key " + key + " equals or is within snap epsilon of default " + defaultValue);
        }
    }

    private String parameterGuid() {
        return text(call(GUID, call(PARAMETER_GUID, parameter)));
    }

    private Object nativeForm(String guid) {
        for (Object form : list(call(formsAlias(), source))) if (guid.equals(formGuid(form))) return form;
        throw new NoSuchElementException();
    }

    private Object nativeMorphTarget(Object set, String paramGuid, String formGuid, float key) {
        for (Object entry : list(call(TARGETS, set))) {
            if (paramGuid.equals(text(call(GUID, call(KEY_GUID, entry))))
                    && formGuid.equals(text(call(FORM_GUID, call(KEY_FORM, entry))))
                    && Float.compare(number(call(KEY_VALUE, entry)), key) == 0) {
                return entry;
            }
        }
        throw new NoSuchElementException();
    }

    private void removeOrphanedForms(Object set, Set<String> candidateFormGuids) {
        var remainingFormGuids = new HashSet<String>();
        for (Object remaining : list(call(TARGETS, set))) {
            remainingFormGuids.add(text(call(FORM_GUID, call(KEY_FORM, remaining))));
        }
        var toRemove = new HashSet<>(candidateFormGuids);
        toRemove.removeAll(remainingFormGuids);
        if (!toRemove.isEmpty()) {
            list(call(formsAlias(), source))
                    .removeIf(form -> toRemove.contains(text(call(FORM_GUID, call(SEMANTIC_FORM_GUID, form)))));
        }
    }

    private Color readColor(Object hostColor) {
        return new Color(
                number(call(FLOAT_COLOR_RED, hostColor)),
                number(call(FLOAT_COLOR_GREEN, hostColor)),
                number(call(FLOAT_COLOR_BLUE, hostColor)),
                number(call(FLOAT_COLOR_ALPHA, hostColor)));
    }

    private void setHostColor(Object hostColor, Color color) {
        call(FLOAT_COLOR_SET_RED, hostColor, Float.valueOf(color.red()));
        call(FLOAT_COLOR_SET_GREEN, hostColor, Float.valueOf(color.green()));
        call(FLOAT_COLOR_SET_BLUE, hostColor, Float.valueOf(color.blue()));
        call(FLOAT_COLOR_SET_ALPHA, hostColor, Float.valueOf(color.alpha()));
    }

    private static boolean colorsEqual(Color a, Color b) {
        return Float.compare(a.red(), b.red()) == 0
                && Float.compare(a.green(), b.green()) == 0
                && Float.compare(a.blue(), b.blue()) == 0
                && Float.compare(a.alpha(), b.alpha()) == 0;
    }

    private static boolean colorsClose(Color a, Color b) {
        return Math.abs(a.red() - b.red()) <= COLOR_TOLERANCE
                && Math.abs(a.green() - b.green()) <= COLOR_TOLERANCE
                && Math.abs(a.blue() - b.blue()) <= COLOR_TOLERANCE
                && Math.abs(a.alpha() - b.alpha()) <= COLOR_TOLERANCE;
    }

    private Geometry readGeometry(Object nativeForm) {
        if (isAttributeOnlyTarget()) {
            return Geometry.attributeOnly();
        }
        if (target.type() == ParameterBindingTargetType.ROTATION_DEFORMER) {
            return new Geometry(
                    List.of(),
                    new RotationDeformerForm(
                            number(call(ROTATION_FORM_ANGLE, nativeForm)),
                            number(call(ROTATION_FORM_ORIGIN_X, nativeForm)),
                            number(call(ROTATION_FORM_ORIGIN_Y, nativeForm)),
                            number(call(ROTATION_FORM_SCALE, nativeForm)),
                            Boolean.TRUE.equals(call(ROTATION_FORM_REFLECT_X, nativeForm)),
                            Boolean.TRUE.equals(call(ROTATION_FORM_REFLECT_Y, nativeForm))));
        } else if (target.type() == ParameterBindingTargetType.ART_PATH) {
            List<?> rawPoints = list(call(ART_PATH_FORM_POSITIONS, nativeForm));
            if (rawPoints.size() > MAX_POINTS) throw unavailable();
            boolean fullAttributes = resolver.hasAlias(ART_PATH_POINT_WIDTH)
                    && resolver.hasAlias(ART_PATH_POINT_OPACITY)
                    && resolver.hasAlias(ART_PATH_POINT_COLOR)
                    && resolver.hasAlias(ART_PATH_POINT_CORNER);
            if (fullAttributes) {
                var artPathPoints = new ArrayList<ArtPathPoint>(rawPoints.size());
                for (Object point : rawPoints) {
                    Optional<String> pointId = Optional.empty();
                    if (resolver.hasAlias(ART_PATH_POINT_ID)) {
                        Object rawId = call(ART_PATH_POINT_ID, point);
                        if (rawId instanceof String idText && !idText.isBlank()) {
                            pointId = Optional.of(idText.trim());
                        }
                    }
                    Object curvePos = call(ART_PATH_POINT_CURVE_POS, point);
                    Object vec = call(SPLINE_CURVE_POINT_POINT, curvePos);
                    Point2 position = new Point2(number(call(VECTOR_X, vec)), number(call(VECTOR_Y, vec)));
                    float width = number(call(ART_PATH_POINT_WIDTH, point));
                    float opacity = number(call(ART_PATH_POINT_OPACITY, point));
                    Color color = readColor(call(ART_PATH_POINT_COLOR, point));
                    boolean corner = Boolean.TRUE.equals(call(ART_PATH_POINT_CORNER, point));
                    artPathPoints.add(new ArtPathPoint(pointId, position, width, opacity, color, corner));
                }
                return Geometry.artPath(artPathPoints);
            }
            var points = new ArrayList<Point2>(rawPoints.size());
            for (Object point : rawPoints) {
                Object curvePos = call(ART_PATH_POINT_CURVE_POS, point);
                Object vec = call(SPLINE_CURVE_POINT_POINT, curvePos);
                points.add(new Point2(number(call(VECTOR_X, vec)), number(call(VECTOR_Y, vec))));
            }
            return new Geometry(points, null);
        }
        Object raw = call(
                target.type() == ParameterBindingTargetType.ART_MESH ? ART_MESH_FORM_POSITIONS : WARP_FORM_POSITIONS,
                nativeForm);
        if (!(raw instanceof float[] values)
                || values.length > MAX_POINTS * COMPONENTS
                || values.length % COMPONENTS != FIRST_INDEX) throw unavailable();
        var points = new ArrayList<Point2>(values.length / COMPONENTS);
        for (int index = FIRST_INDEX; index < values.length; index += COMPONENTS)
            points.add(new Point2(values[index], values[index + SINGLE_ENTRY]));
        return new Geometry(points, null);
    }

    private void setGeometry(Object form, Geometry geometry) {
        if (geometry.rotation() != null) {
            var r = geometry.rotation();
            call(ROTATION_FORM_SET_ANGLE, form, r.angle());
            call(ROTATION_FORM_SET_ORIGIN_X, form, r.originX());
            call(ROTATION_FORM_SET_ORIGIN_Y, form, r.originY());
            call(ROTATION_FORM_SET_SCALE, form, r.scale());
            call(ROTATION_FORM_SET_REFLECT_X, form, r.reflectedX());
            call(ROTATION_FORM_SET_REFLECT_Y, form, r.reflectedY());
        } else if (target.type() == ParameterBindingTargetType.ART_PATH) {
            List<?> rawPoints = list(call(ART_PATH_FORM_POSITIONS, form));
            if (rawPoints.size() != geometry.positions().size()) throw unavailable();
            boolean writeFullAttributes = !geometry.artPathPoints().isEmpty()
                    && resolver.hasAlias(ART_PATH_POINT_SET_WIDTH)
                    && resolver.hasAlias(ART_PATH_POINT_SET_OPACITY)
                    && resolver.hasAlias(ART_PATH_POINT_COLOR)
                    && resolver.hasAlias(ART_PATH_POINT_SET_CORNER);
            for (int index = FIRST_INDEX; index < rawPoints.size(); index++) {
                Object nativePoint = rawPoints.get(index);
                Point2 pos = geometry.positions().get(index);
                Object curvePos = call(ART_PATH_POINT_CURVE_POS, nativePoint);
                Object vec = resolver.construct(VECTOR_CREATE, Float.valueOf(pos.x()), Float.valueOf(pos.y()));
                call(SPLINE_CURVE_POINT_SET_POINT, curvePos, vec);
                if (writeFullAttributes) {
                    ArtPathPoint point = geometry.artPathPoints().get(index);
                    call(ART_PATH_POINT_SET_WIDTH, nativePoint, Float.valueOf(point.width()));
                    call(ART_PATH_POINT_SET_OPACITY, nativePoint, Float.valueOf(point.opacity()));
                    setHostColor(call(ART_PATH_POINT_COLOR, nativePoint), point.color());
                    call(ART_PATH_POINT_SET_CORNER, nativePoint, Boolean.valueOf(point.corner()));
                }
            }
        } else {
            float[] positions = new float[geometry.positions().size() * COMPONENTS];
            for (int index = FIRST_INDEX; index < geometry.positions().size(); index++) {
                positions[index * COMPONENTS] = geometry.positions().get(index).x();
                positions[index * COMPONENTS + SINGLE_ENTRY] =
                        geometry.positions().get(index).y();
            }
            call(
                    target.type() == ParameterBindingTargetType.ART_MESH
                            ? ART_MESH_FORM_SET_POSITIONS
                            : WARP_FORM_SET_POSITIONS,
                    form,
                    positions);
        }
    }

    private Geometry normalizeExpectedGeometry(Geometry old, Geometry requested) {
        if (target.type() != ParameterBindingTargetType.ART_PATH
                || old.artPathPoints().isEmpty()) {
            return requested;
        }
        var existing = old.artPathPoints();
        if (requested.artPathPoints().isEmpty()) {
            var updated = new ArrayList<ArtPathPoint>(existing.size());
            for (int index = FIRST_INDEX; index < existing.size(); index++) {
                ArtPathPoint prev = existing.get(index);
                updated.add(new ArtPathPoint(
                        prev.pointId(),
                        requested.positions().get(index),
                        prev.width(),
                        prev.opacity(),
                        prev.color(),
                        prev.corner()));
            }
            return Geometry.artPath(updated);
        }
        var normalized = new ArrayList<ArtPathPoint>(existing.size());
        for (int index = FIRST_INDEX; index < existing.size(); index++) {
            ArtPathPoint req = requested.artPathPoints().get(index);
            normalized.add(new ArtPathPoint(
                    existing.get(index).pointId(),
                    req.position(),
                    req.width(),
                    req.opacity(),
                    req.color(),
                    req.corner()));
        }
        return Geometry.artPath(normalized);
    }

    private Map<ParameterId, Float> readEditBaseParameters(Object baseMap, ParameterIndex parameterIndex) {
        Object rawEntries = call(EDIT_BASE_MAP_CURRENT_ENTRIES, baseMap);
        if (rawEntries == null) {
            return Map.of();
        }
        if (!(rawEntries instanceof Iterable<?> entries)) {
            throw unavailable("Unexpected editBaseParameterMap entries type: "
                    + rawEntries.getClass().getName());
        }
        var result = new LinkedHashMap<ParameterId, Float>();
        for (Object entry : entries) {
            Object guidObj;
            Object valueObj;
            if (entry instanceof Map.Entry<?, ?> mapEntry) {
                guidObj = mapEntry.getKey();
                valueObj = mapEntry.getValue();
            } else {
                guidObj = readPairComponent(entry, "getFirst");
                valueObj = readPairComponent(entry, "getSecond");
            }
            if (guidObj == null) {
                continue;
            }
            ParameterId id = parameterIndex.findId(guidObj);
            if (id != null && valueObj instanceof Number n && Float.isFinite(n.floatValue())) {
                result.put(id, n.floatValue());
            }
        }
        return Collections.unmodifiableMap(result);
    }

    private static Object readPairComponent(Object entry, String getter) {
        try {
            return MethodHandleCache.method(entry.getClass(), getter).invoke(entry);
        } catch (IllegalAccessException | NoSuchMethodException failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException(NATIVE_FAILURE, failure.getCause());
        }
    }

    private static Object createPair(Object baseMap, Object first, Float second) {
        try {
            Class<?> pairClass =
                    Class.forName("kotlin.Pair", false, baseMap.getClass().getClassLoader());
            return ReflectAccess.publicConstructor(pairClass, Object.class, Object.class)
                    .newInstance(first, second);
        } catch (ClassNotFoundException ignored) {
            return Map.entry(first, second);
        } catch (ReflectiveOperationException failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        }
    }

    private static boolean editBaseMapsEqual(Map<ParameterId, Float> a, Map<ParameterId, Float> b) {
        if (a.size() != b.size()) return false;
        for (Map.Entry<ParameterId, Float> entry : a.entrySet()) {
            Float other = b.get(entry.getKey());
            if (other == null || Float.compare(entry.getValue(), other) != 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean editBaseMapsClose(Map<ParameterId, Float> a, Map<ParameterId, Float> b) {
        if (a.size() != b.size()) return false;
        for (Map.Entry<ParameterId, Float> entry : a.entrySet()) {
            Float other = b.get(entry.getKey());
            if (other == null || Math.abs(entry.getValue() - other) > OPACITY_TOLERANCE) {
                return false;
            }
        }
        return true;
    }

    private boolean isAttributeOnlyTarget() {
        return switch (target.type()) {
            case GLUE, PART, ALIAS -> true;
            case ART_MESH, ART_PATH, WARP_DEFORMER, ROTATION_DEFORMER -> false;
        };
    }

    private String formsAlias() {
        return switch (target.type()) {
            case ART_MESH -> ART_MESH_SOURCE_KEYFORMS;
            case ART_PATH -> ART_PATH_SOURCE_KEYFORMS;
            case WARP_DEFORMER -> WARP_SOURCE_KEYFORMS;
            case ROTATION_DEFORMER -> ROTATION_SOURCE_KEYFORMS;
            case GLUE -> GLUE_SOURCE_KEYFORMS;
            case PART -> PART_SOURCE_KEYFORMS;
            case ALIAS -> requireAlias(ALIAS_SOURCE_KEYFORMS, "Alias BlendShape targets require Cubism Editor 5.3.00+");
        };
    }

    private String requireAlias(String alias, String detail) {
        if (!resolver.hasAlias(alias)) {
            throw unavailable(detail);
        }
        return alias;
    }

    private String optionalAlias(String alias) {
        return resolver.hasAlias(alias) ? alias : null;
    }

    private String sourceGuidAlias() {
        return PARAMETER_CONTROLLABLE_SOURCE_GUID;
    }

    private String opacityReadAlias() {
        return switch (target.type()) {
            case ART_MESH, ART_PATH -> DRAWABLE_FORM_OPACITY;
            case WARP_DEFORMER, ROTATION_DEFORMER -> DEFORMER_FORM_OPACITY;
            case PART -> optionalAlias(PART_FORM_OPACITY);
            case ALIAS -> optionalAlias(ALIAS_FORM_OPACITY);
            case GLUE -> null;
        };
    }

    private String opacityWriteAlias() {
        return switch (target.type()) {
            case ART_MESH, ART_PATH -> DRAWABLE_FORM_SET_OPACITY;
            case WARP_DEFORMER, ROTATION_DEFORMER -> DEFORMER_FORM_SET_OPACITY;
            case PART -> optionalAlias(PART_FORM_SET_OPACITY);
            case ALIAS -> optionalAlias(ALIAS_FORM_SET_OPACITY);
            case GLUE -> null;
        };
    }

    private String drawOrderReadAlias() {
        return switch (target.type()) {
            case ART_MESH, ART_PATH -> DRAWABLE_FORM_DRAW_ORDER;
            case PART -> PART_FORM_DRAW_ORDER;
            case ALIAS -> optionalAlias(ALIAS_FORM_DRAW_ORDER);
            case WARP_DEFORMER, ROTATION_DEFORMER, GLUE -> null;
        };
    }

    private String drawOrderWriteAlias() {
        return switch (target.type()) {
            case ART_MESH, ART_PATH -> DRAWABLE_FORM_SET_DRAW_ORDER;
            case PART -> PART_FORM_SET_DRAW_ORDER;
            case ALIAS -> optionalAlias(ALIAS_FORM_SET_DRAW_ORDER);
            case WARP_DEFORMER, ROTATION_DEFORMER, GLUE -> null;
        };
    }

    private String multiplyColorAlias() {
        return switch (target.type()) {
            case ART_MESH, ART_PATH -> DRAWABLE_FORM_MULTIPLY_COLOR;
            case WARP_DEFORMER, ROTATION_DEFORMER -> DEFORMER_FORM_MULTIPLY_COLOR;
            case PART -> optionalAlias(PART_FORM_MULTIPLY_COLOR);
            case ALIAS -> optionalAlias(ALIAS_FORM_MULTIPLY_COLOR);
            case GLUE -> null;
        };
    }

    private String screenColorAlias() {
        return switch (target.type()) {
            case ART_MESH, ART_PATH -> DRAWABLE_FORM_SCREEN_COLOR;
            case WARP_DEFORMER, ROTATION_DEFORMER -> DEFORMER_FORM_SCREEN_COLOR;
            case PART -> optionalAlias(PART_FORM_SCREEN_COLOR);
            case ALIAS -> optionalAlias(ALIAS_FORM_SCREEN_COLOR);
            case GLUE -> null;
        };
    }

    private static int intValue(Object raw) {
        return EditorAuthoringCoercions.requireInt(raw, NativeBlendShapeBridge::unavailable);
    }

    private void refresh() {
        current.run();
        call(UPDATE, modelSource);
        Object pack = call(PACK, resolver.invokeStatic(APP));
        call(PARTS, pack, Boolean.TRUE);
        call(DEFORMERS, pack, Boolean.TRUE);
        call(CANVAS, pack, Boolean.TRUE);
    }

    private Object call(String alias, Object receiver, Object... args) {
        return resolver.invoke(alias, receiver, args);
    }

    private static List<?> list(Object raw) {
        return EditorAuthoringCoercions.liveList(raw, NativeBlendShapeBridge::unavailable);
    }

    private static float number(Object raw) {
        return EditorAuthoringCoercions.requireFiniteNumber(raw, NativeBlendShapeBridge::unavailable);
    }

    private static String text(Object raw) {
        return EditorAuthoringCoercions.requireText(raw, NativeBlendShapeBridge::unavailable);
    }

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException(UNAVAILABLE);
    }

    private static UnsupportedOperationException unavailable(final String detail) {
        return new UnsupportedOperationException(UNAVAILABLE + " (" + detail + ")");
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException(INVALID);
    }

    private static IllegalArgumentException invalid(final String detail) {
        return new IllegalArgumentException(INVALID + " (" + detail + ")");
    }

    /** Exact reviewed host methods cover weight constraints absent from the selector catalog. */
    private static Object invoke(Object receiver, String name, Object... args) {
        String expectedType = name.equals(REMOVE) || name.equals(TRY_ADD) ? CONSTRAINT_SET_TYPE : CONSTRAINT_TYPE;
        if (!receiver.getClass().getName().equals(expectedType)) throw unavailable();
        try {
            Class<?>[] types = Arrays.stream(args)
                    .map(arg -> arg instanceof Float ? float.class : arg.getClass())
                    .toArray(Class<?>[]::new);
            return MethodHandleCache.method(receiver.getClass(), name, types).invoke(receiver, args);
        } catch (IllegalAccessException | NoSuchMethodException failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException(NATIVE_FAILURE, failure.getCause());
        }
    }

    private record KeyMeta(String parameterGuid, float value, String formGuid) {}

    private record MetadataSnapshot(
            String sourceGuid,
            String baseFormGuid,
            List<String> formGuids,
            List<KeyMeta> keys,
            List<WeightLimit> weightLimits) {}

    private record MetadataRead(
            MetadataSnapshot snapshot,
            Map<String, Object> nativeFormsByGuid,
            Object nativeFormList,
            Object nativeTargetSet) {}

    /** Per-call parameter lookup index; never retained across EDT writes. */
    private final class ParameterIndex {
        private Map<Object, ParameterId> idByGuid;
        private Map<ParameterId, Object> sourceById;

        private void ensureLoaded() {
            if (idByGuid != null) return;
            var ids = new HashMap<Object, ParameterId>();
            var sources = new HashMap<ParameterId, Object>();
            for (Object p : list(call(PARAMETER_LIST, call(PARAMETERS, model)))) {
                Object definition = call(PARAMETER_SOURCE, p);
                Object guid = call(PARAMETER_GUID, definition);
                ParameterId id = new ParameterId(text(call(ID, call(PARAMETER_ID, definition))));
                ids.putIfAbsent(guid, id);
                sources.putIfAbsent(id, definition);
            }
            this.idByGuid = ids;
            this.sourceById = sources;
        }

        ParameterId id(Object guid) {
            ensureLoaded();
            ParameterId id = idByGuid.get(guid);
            if (id == null) throw new NoSuchElementException();
            return id;
        }

        ParameterId findId(Object guid) {
            ensureLoaded();
            return idByGuid.get(guid);
        }

        Object source(ParameterId id) {
            ensureLoaded();
            Object definition = sourceById.get(id);
            if (definition == null) throw new NoSuchElementException();
            return definition;
        }
    }
}
