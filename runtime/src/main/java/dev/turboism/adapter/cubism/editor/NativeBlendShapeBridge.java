package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.*;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.BlendShapeOperations.*;
import java.lang.reflect.InvocationTargetException;
import java.util.*;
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
    private static final String WARP_FORM_POSITIONS = "cubism.editor-model.warp-form.positions";
    private static final String ROTATION_FORM_SET_ANGLE = "cubism.editor-model.rotation-form.set-angle";
    private static final String ROTATION_FORM_SET_ORIGIN_X = "cubism.editor-model.rotation-form.set-origin-x";
    private static final String ROTATION_FORM_SET_ORIGIN_Y = "cubism.editor-model.rotation-form.set-origin-y";
    private static final String ROTATION_FORM_SET_SCALE = "cubism.editor-model.rotation-form.set-scale";
    private static final String ROTATION_FORM_SET_REFLECT_X = "cubism.editor-model.rotation-form.set-reflect-x";
    private static final String ROTATION_FORM_SET_REFLECT_Y = "cubism.editor-model.rotation-form.set-reflect-y";
    private static final String ART_MESH_FORM_SET_POSITIONS = "cubism.editor-model.art-mesh-form.set-positions";
    private static final String WARP_FORM_SET_POSITIONS = "cubism.editor-model.warp-form.set-positions";
    private static final String ART_MESH_SOURCE_KEYFORMS = "cubism.editor-model.art-mesh-source.keyforms";
    private static final String WARP_SOURCE_KEYFORMS = "cubism.editor-model.warp-source.keyforms";
    private static final String ROTATION_SOURCE_KEYFORMS = "cubism.editor-model.rotation-source.keyforms";
    private static final String ART_MESH_SOURCE_GUID = "cubism.editor-model.art-mesh-source.guid";
    private static final String DEFORMER_SOURCE_GUID = "cubism.editor-model.deformer-source.guid";

    private static final String LABEL = "Edit blend shapes";
    private static final String OPERATION = "cubism.object.blend-shapes";
    private static final String SEMANTIC_FORM_GUID = "cubism.editor-history.semantic.form.guid";
    private static final String GUID = "cubism.editor-model.guid.value",
            FORM_GUID = "cubism.editor-model.form-guid.value";
    private static final String TARGET_SET = "cubism.editor-model.parameter-controllable.morph-target-set";
    private static final String TARGETS = "cubism.editor-model.morph-target-set.morph-targets";
    private static final String CONSTRAINTS = "cubism.editor-model.morph-target-set.constraints";
    private static final String ENTRIES = "cubism.editor-model.morph-constraints.entries";
    private static final String KEY_GUID = "cubism.editor-model.morph-target.parameter-guid",
            KEY_VALUE = "cubism.editor-model.morph-target.key-value";
    private static final String KEY_FORM = "cubism.editor-model.morph-target.keyform-guid";
    private static final String PARAMETER_GUID = "cubism.editor-model.parameter-source.guid";
    private static final String MINIMUM = "cubism.editor-model.parameter-source.minimum",
            MAXIMUM = "cubism.editor-model.parameter-source.maximum";
    private static final String DEFAULT = "cubism.editor-model.parameter-source.default",
            EPSILON = "cubism.editor-model.parameter-source.snap-epsilon";
    private static final String MORPH = "cubism.editor-model.parameter-source.morph-target",
            REPEAT = "cubism.editor-model.parameter-source.repeat";
    private static final String GRID = "cubism.editor-model.parameter-controllable.keyform-grid",
            BINDINGS = "cubism.editor-model.keyform-grid.bindings";
    private static final String BASE = "cubism.editor-model.parameter-controllable-source.default-key-form";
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
    private static final float ZERO = 0f;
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

    private Snapshot read() {
        current.run();
        EditorArtMeshMorphState.requireAuthorized(resolver);
        Object set = call(TARGET_SET, source);
        var forms = new HashMap<String, Form>();
        var nativeForms = list(call(formsAlias(), source));
        if (nativeForms.size() > MAX_POINTS) throw unavailable();
        int samples = FIRST_INDEX;
        for (Object form : nativeForms) {
            Form value = form(form);
            samples = Math.addExact(
                    samples, Math.max(SINGLE_ENTRY, value.geometry().positions().size()));
            if (samples > MAX_POINTS) throw unavailable();
            if (forms.put(value.formGuid(), value) != null) throw unavailable();
        }
        Form base = form(call(BASE, source));
        var keys = new ArrayList<Key>();
        for (Object key : list(call(TARGETS, set))) {
            var value = forms.get(text(call(FORM_GUID, call(KEY_FORM, key))));
            if (value == null || value.formGuid().equals(base.formGuid())) throw unavailable();
            keys.add(new Key(text(call(GUID, call(KEY_GUID, key))), number(call(KEY_VALUE, key)), value));
        }
        if (list(call(BINDINGS, call(GRID, source))).isEmpty()
                && (forms.size() != keys.size() + SINGLE_ENTRY
                        || keys.stream()
                                        .map(k -> k.form().formGuid())
                                        .distinct()
                                        .count()
                                != keys.size())) throw unavailable();
        var limits = new ArrayList<WeightLimit>();
        Object nativeGuid = call(PARAMETER_GUID, parameter);
        for (Object constraint : list(call(ENTRIES, call(CONSTRAINTS, set)))) {
            if (nativeGuid.equals(invoke(constraint, MORPH_GUID_GETTER))) {
                Object guid = invoke(constraint, CONSTRAINT_GUID_GETTER);
                limits.add(new WeightLimit(
                        parameterId(guid),
                        number(invoke(constraint, CONSTRAINT_KEY_GETTER)),
                        number(invoke(constraint, WEIGHT_GETTER))));
            }
        }
        return new Snapshot(text(call(GUID, call(sourceGuidAlias(), source))), base, keys, limits);
    }

    @Override
    public void bind(List<Float> keys) {
        List<Float> input = List.copyOf(keys);
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            if (input.size() < COMPONENTS
                    || input.size() > MAX_KEYS
                    || Collections.frequency(input, ZERO) != SINGLE_ENTRY) throw invalid();
            var before = read();
            String guid = parameterGuid();
            if (before.keys().stream().anyMatch(k -> k.parameterGuid().equals(guid))) throw invalid();
            var seen = new ArrayList<Float>();
            for (float key : input) {
                validateKey(key);
                if (seen.stream().anyMatch(previous -> Math.abs(previous - key) <= number(call(EPSILON, parameter))))
                    throw invalid();
                seen.add(key);
            }
            var added = input.stream().filter(key -> key != ZERO).sorted().toList();
            write(
                    before,
                    () -> {
                        for (float key : added) {
                            Object set = call(TARGET_SET, source);
                            if (!Boolean.TRUE.equals(call(CAN_ADD, set, parameter, key))) throw invalid();
                            Object result = call(
                                    CREATE,
                                    resolver.readStaticField(UTILS),
                                    model,
                                    source,
                                    key,
                                    call(PARAMETER_GUID, parameter),
                                    null);
                            if (result == null) throw unavailable();
                        }
                    },
                    () -> {
                        var after = read();
                        var created = after.keys().stream()
                                .filter(key -> key.parameterGuid().equals(guid))
                                .toList();
                        return after.base().equals(before.base())
                                && after.sourceGuid().equals(before.sourceGuid())
                                && after.weightLimits().equals(before.weightLimits())
                                && after.keys().stream()
                                        .filter(key -> !key.parameterGuid().equals(guid))
                                        .toList()
                                        .equals(before.keys())
                                && created.stream()
                                        .map(Key::value)
                                        .sorted()
                                        .toList()
                                        .equals(added)
                                && created.stream()
                                                .map(k -> k.form().formGuid())
                                                .distinct()
                                                .count()
                                        == added.size();
                    });
            return null;
        });
    }

    @Override
    public void write(float key, Geometry geometry) {
        Objects.requireNonNull(geometry);
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            validateKey(key);
            if (key == ZERO) throw invalid();
            Snapshot before = read();
            Key selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(parameterGuid()) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            Geometry old = selected.form().geometry();
            if ((old.rotation() == null) != (geometry.rotation() == null)
                    || old.positions().size() != geometry.positions().size()) throw invalid();
            if (old.equals(geometry)) return null;
            write(before, () -> setGeometry(nativeForm(selected.form().formGuid()), geometry), () -> {
                var expected = new Key(
                        selected.parameterGuid(), key, new Form(selected.form().formGuid(), geometry));
                var desired = new ArrayList<>(before.keys());
                desired.set(desired.indexOf(selected), expected);
                return read().equals(new Snapshot(before.sourceGuid(), before.base(), desired, before.weightLimits()));
            });
            return null;
        });
    }

    @Override
    public void setWeightLimits(List<WeightLimit> limits) {
        List<WeightLimit> input = List.copyOf(limits);
        EditorHostThread.dispatch(LABEL, () -> {
            admitDomain();
            Snapshot before = read();
            if (input.size() > MAX_KEYS
                    || before.keys().stream().noneMatch(k -> k.parameterGuid().equals(parameterGuid())))
                throw invalid();
            var seen = new HashSet<WeightLimit>();
            var nativeParameters = new ArrayList<Object>();
            for (WeightLimit limit : input) {
                if (!seen.add(limit) || limit.parameterId().equals(parameterId)) throw invalid();
                Object constraint = parameterSource(limit.parameterId());
                if (limit.key() < number(call(MINIMUM, constraint)) || limit.key() > number(call(MAXIMUM, constraint)))
                    throw invalid();
                nativeParameters.add(call(PARAMETER_GUID, constraint));
            }
            if (before.weightLimits().equals(input)) return null;
            Object constraints = call(CONSTRAINTS, call(TARGET_SET, source));
            Object guid = call(PARAMETER_GUID, parameter);
            write(
                    before,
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
                    () -> read().equals(new Snapshot(before.sourceGuid(), before.base(), before.keys(), input)));
            return null;
        });
    }

    private void write(Snapshot before, Runnable mutation, java.util.function.BooleanSupplier applied) {
        var undo = new EditorArtMeshMorphUndo(
                resolver, call(formsAlias(), source), call(TARGET_SET, source), current, this::refresh);
        writer.apply(EditorAuthoringWrite.of(OPERATION, LABEL)
                .subject(target.id())
                .admit((edit, label) -> {
                    if (!read().equals(before)) throw new IllegalStateException(STALE);
                    undo.admit(edit, label);
                })
                .mutate(() -> {
                    admitDomain();
                    if (!read().equals(before)) throw new IllegalStateException(STALE);
                    mutation.run();
                    coordinator.evaluateStoredSource(binding.get(), modelSource, () -> call(UPDATE, modelSource));
                })
                .verifyApplied(applied)
                .compensate(undo::restore)
                .restored(() -> read().equals(before))
                .refresh(Set.of(
                        EditorRefreshRequirement.PARAMETER_PALETTE,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.DEFORMER_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private void admitDomain() {
        current.run();
        EditorArtMeshMorphState.requireAuthorized(resolver);
        if (!Boolean.TRUE.equals(call(MORPH, parameter))
                || !Boolean.FALSE.equals(call(REPEAT, parameter))
                || number(call(DEFAULT, parameter)) != ZERO
                || !Boolean.FALSE.equals(call(LOCKED, source))
                || call(EXTENDED, source) != null
                || !list(call(BINDINGS, call(GRID, source))).isEmpty()) throw unavailable();
        for (Object extension : list(call(EXTENSIONS, source)))
            if (resolver.isInstance(EXTENSION_CLASS, extension)) throw unavailable();
    }

    private void validateKey(float key) {
        if (!Float.isFinite(key) || key < number(call(MINIMUM, parameter)) || key > number(call(MAXIMUM, parameter)))
            throw invalid();
    }

    private String parameterGuid() {
        return text(call(GUID, call(PARAMETER_GUID, parameter)));
    }

    private ParameterId parameterId(Object guid) {
        for (Object p : list(call(PARAMETER_LIST, call(PARAMETERS, model)))) {
            Object definition = call(PARAMETER_SOURCE, p);
            if (guid.equals(call(PARAMETER_GUID, definition)))
                return new ParameterId(text(call(ID, call(PARAMETER_ID, definition))));
        }
        throw new NoSuchElementException();
    }

    private Object parameterSource(ParameterId id) {
        for (Object p : list(call(PARAMETER_LIST, call(PARAMETERS, model)))) {
            Object definition = call(PARAMETER_SOURCE, p);
            if (id.value().equals(text(call(ID, call(PARAMETER_ID, definition))))) return definition;
        }
        throw new NoSuchElementException();
    }

    private Object nativeForm(String guid) {
        for (Object form : list(call(formsAlias(), source)))
            if (guid.equals(text(call(FORM_GUID, call(SEMANTIC_FORM_GUID, form))))) return form;
        throw new NoSuchElementException();
    }

    private Form form(Object nativeForm) {
        String guid = text(call(FORM_GUID, call(SEMANTIC_FORM_GUID, nativeForm)));
        Geometry geometry;
        if (target.type() == ParameterBindingTargetType.ROTATION_DEFORMER) {
            geometry = new Geometry(
                    List.of(),
                    new RotationDeformerForm(
                            number(call(ROTATION_FORM_ANGLE, nativeForm)),
                            number(call(ROTATION_FORM_ORIGIN_X, nativeForm)),
                            number(call(ROTATION_FORM_ORIGIN_Y, nativeForm)),
                            number(call(ROTATION_FORM_SCALE, nativeForm)),
                            Boolean.TRUE.equals(call(ROTATION_FORM_REFLECT_X, nativeForm)),
                            Boolean.TRUE.equals(call(ROTATION_FORM_REFLECT_Y, nativeForm))));
        } else {
            Object raw = call(
                    target.type() == ParameterBindingTargetType.ART_MESH
                            ? ART_MESH_FORM_POSITIONS
                            : WARP_FORM_POSITIONS,
                    nativeForm);
            if (!(raw instanceof float[] values)
                    || values.length > MAX_POINTS * COMPONENTS
                    || values.length % COMPONENTS != FIRST_INDEX) throw unavailable();
            var points = new ArrayList<Point2>();
            for (int index = FIRST_INDEX; index < values.length; index += COMPONENTS)
                points.add(new Point2(values[index], values[index + SINGLE_ENTRY]));
            geometry = new Geometry(points, null);
        }
        return new Form(guid, geometry);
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

    private String formsAlias() {
        return switch (target.type()) {
            case ART_MESH -> ART_MESH_SOURCE_KEYFORMS;
            case WARP_DEFORMER -> WARP_SOURCE_KEYFORMS;
            case ROTATION_DEFORMER -> ROTATION_SOURCE_KEYFORMS;
            default -> throw unavailable();
        };
    }

    private String sourceGuidAlias() {
        return target.type() == ParameterBindingTargetType.ART_MESH ? ART_MESH_SOURCE_GUID : DEFORMER_SOURCE_GUID;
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
        if (raw instanceof List<?> values) return values;
        throw unavailable();
    }

    private static float number(Object raw) {
        if (raw instanceof Number value && Float.isFinite(value.floatValue())) return value.floatValue();
        throw unavailable();
    }

    private static String text(Object raw) {
        if (raw instanceof String value && !value.isBlank()) return value;
        throw unavailable();
    }

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException(UNAVAILABLE);
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException(INVALID);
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
}
