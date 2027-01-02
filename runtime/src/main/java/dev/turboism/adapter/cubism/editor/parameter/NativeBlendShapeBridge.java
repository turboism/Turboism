package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.*;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.BlendShapeOperations.*;
import dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Preserves ordinary geometry while native morph writes join the existing authoring transaction. */
final class NativeBlendShapeBridge extends BlendShapeProjectionSupport
        implements BlendShapeOperations, DeferredSemanticLifecycleScope.VetoGuarded {

    static final String OPERATION = "cubism.object.blend-shapes";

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
        this(
                resolver,
                target,
                parameterId,
                source,
                parameter,
                modelSource,
                model,
                current,
                writer,
                coordinator,
                binding,
                null);
    }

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
            Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            GeneratedEditorParameterCallSites sharedCallSites) {
        this(
                resolver,
                target,
                parameterId,
                source,
                parameter,
                modelSource,
                model,
                current,
                writer,
                coordinator,
                binding,
                sharedCallSites,
                "unknown",
                BlendShapeLifecycleEvents.disabled(),
                null);
    }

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
            Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            GeneratedEditorParameterCallSites sharedCallSites,
            Supplier<EditorObjectReadCore.ReadSnapshotState> readSnapshot) {
        this(
                resolver,
                target,
                parameterId,
                source,
                parameter,
                modelSource,
                model,
                current,
                writer,
                coordinator,
                binding,
                sharedCallSites,
                "unknown",
                BlendShapeLifecycleEvents.disabled(),
                readSnapshot);
    }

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
            Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            GeneratedEditorParameterCallSites sharedCallSites,
            String modelIdentity,
            BlendShapeLifecycleEvents blendShapeLifecycleEvents,
            Supplier<EditorObjectReadCore.ReadSnapshotState> readSnapshot) {
        this.resolver = resolver;
        this.paramCallSites = sharedCallSites;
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
        this.modelIdentity = modelIdentity != null && !modelIdentity.isBlank() ? modelIdentity : "unknown";
        this.blendShapeLifecycleEvents =
                blendShapeLifecycleEvents != null ? blendShapeLifecycleEvents : BlendShapeLifecycleEvents.disabled();
        this.readSnapshot = readSnapshot;
    }

    @Override
    public Snapshot snapshot() {
        return EditorHostThread.dispatch(LABEL, this::read);
    }

    @Override
    public Metadata metadata() {
        return EditorHostThread.dispatch(LABEL, this::readPublicMetadata);
    }

    @Override
    public List<WeightLimit> weightLimits() {
        return EditorHostThread.dispatch(LABEL, () -> {
            current.run();
            EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
            Object set = call(TARGET_SET, source);
            return List.copyOf(readWeightLimits(set, parameterIndex()));
        });
    }

    @Override
    public ParameterInterpolation interpolation() {
        return EditorHostThread.dispatch("Cubism BlendShape interpolation read", () -> {
            current.run();
            return new EditorParameterInterpolationAccess(resolver, writer, paramHandles())
                    .readBlendShape(source, call(PARAMETER_GUID, parameter));
        });
    }

    @Override
    public ParameterInterpolationDiagnostics interpolationDiagnostics() {
        return EditorHostThread.dispatch("Cubism BlendShape interpolation diagnostics read", () -> {
            current.run();
            return new EditorParameterInterpolationAccess(resolver, writer, paramHandles())
                    .readBlendShapeDiagnostics(source, call(PARAMETER_GUID, parameter));
        });
    }

    @Override
    public void setInterpolation(ParameterInterpolation settings) {
        Objects.requireNonNull(settings, "settings");
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.SET_INTERPOLATION,
                Optional.empty(),
                () -> EditorHostThread.dispatch("Cubism BlendShape interpolation write", () -> {
                    current.run();
                    new EditorParameterInterpolationAccess(resolver, writer, paramHandles())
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
                }));
    }

    @Override
    public void removeInterpolation() {
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.REMOVE_INTERPOLATION,
                Optional.empty(),
                () -> EditorHostThread.dispatch("Cubism BlendShape interpolation remove", () -> {
                    current.run();
                    new EditorParameterInterpolationAccess(resolver, writer, paramHandles())
                            .removeBlendShape(
                                    source,
                                    modelSource,
                                    target,
                                    call(PARAMETER_GUID, parameter),
                                    current,
                                    coordinator,
                                    Objects.requireNonNull(binding.get(), "authoring binding"));
                    return null;
                }));
    }

    @Override
    public void bakeExtendedInterpolation() {
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.BAKE_EXTENDED_INTERPOLATION,
                Optional.empty(),
                () -> EditorHostThread.dispatch("Cubism BlendShape interpolation bake", () -> {
                    current.run();
                    new EditorParameterInterpolationAccess(resolver, writer, paramHandles())
                            .bakeBlendShape(
                                    source,
                                    modelSource,
                                    target,
                                    current,
                                    coordinator,
                                    Objects.requireNonNull(binding.get(), "authoring binding"));
                    return null;
                }));
    }

    private record MorphTraversal<F>(
            Object rawForms, Object targetSet, Map<String, F> formsByGuid, List<KeyMeta> keys, String baseFormGuid) {}

    private <F> MorphTraversal<F> traverseMorphState(boolean resolveBase, BiFunction<String, Object, F> formMapper) {
        current.run();
        EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
        Object set = call(TARGET_SET, source);
        Object rawForms = call(formsAlias(), source);
        var nativeForms = list(rawForms);
        if (nativeForms.size() > MAX_POINTS) throw unavailable("Keyform count exceeds budget");
        var formsByGuid = new LinkedHashMap<String, F>(nativeForms.size());
        var nativeGuidObjects = resolveBase ? new LinkedHashMap<String, Object>(nativeForms.size()) : null;
        for (Object form : nativeForms) {
            Object guidObj = call(SEMANTIC_FORM_GUID, form);
            String guid = text(call(FORM_GUID, guidObj));
            F mapped = formMapper.apply(guid, form);
            if (formsByGuid.put(guid, mapped) != null) throw unavailable("Duplicate keyform guid");
            if (nativeGuidObjects != null) {
                nativeGuidObjects.put(guid, guidObj);
            }
        }
        var morphGuids = new HashSet<String>();
        var keys = new ArrayList<KeyMeta>();
        for (Object key : list(call(TARGETS, set))) {
            String formGuid = text(call(FORM_GUID, call(KEY_FORM, key)));
            if (!formsByGuid.containsKey(formGuid)) {
                throw unavailable("Morph target references missing keyform " + formGuid);
            }
            morphGuids.add(formGuid);
            keys.add(new KeyMeta(text(call(GUID, call(KEY_GUID, key))), number(call(KEY_VALUE, key)), formGuid));
        }
        String baseFormGuid;
        if (resolveBase) {
            baseFormGuid = resolveBaseFormGuid(List.copyOf(formsByGuid.keySet()), nativeGuidObjects, morphGuids);
        } else {
            if (formsByGuid.size() <= morphGuids.size()) {
                throw unavailable("Source has no ordinary base keyform");
            }
            baseFormGuid = "";
        }
        return new MorphTraversal<>(rawForms, set, formsByGuid, List.copyOf(keys), baseFormGuid);
    }

    Snapshot read() {
        int[] samples = {FIRST_INDEX};
        MorphTraversal<Form> state = traverseMorphState(true, (guid, form) -> {
            Form value = new Form(guid, readGeometry(form));
            samples[0] = Math.addExact(
                    samples[0],
                    Math.max(SINGLE_ENTRY, value.geometry().positions().size()));
            if (samples[0] > MAX_POINTS) throw unavailable("Total keyform sample budget exceeded");
            return value;
        });
        var keys = state.keys().stream()
                .map(k -> new Key(
                        k.parameterGuid(), k.value(), state.formsByGuid().get(k.formGuid())))
                .toList();
        Form base = state.formsByGuid().get(state.baseFormGuid());
        var limits = readWeightLimits(state.targetSet(), parameterIndex());
        return new Snapshot(sourceGuid(), base, keys, limits);
    }

    private Metadata readPublicMetadata() {
        MetadataSnapshot snap = readMetadata(parameterIndex(), true).snapshot();
        var keys = snap.keys().stream()
                .map(k -> new KeyMetadata(k.parameterGuid(), k.value(), k.formGuid()))
                .toList();
        return new Metadata(snap.sourceGuid(), snap.baseFormGuid(), keys, snap.weightLimits());
    }

    @Override
    MetadataRead readMetadata() {
        return readMetadata(parameterIndex(), true);
    }

    @Override
    MetadataRead readMetadataWithoutLimits() {
        return readMetadata(null, false);
    }

    /** Reads structural blend-shape metadata without decoding keyform vertex arrays. */
    @Override
    MetadataRead readMetadata(ParameterIndex parameterIndex, boolean includeWeightLimits) {
        MorphTraversal<Object> state = traverseMorphState(includeWeightLimits, (guid, form) -> form);
        var limits = includeWeightLimits ? readWeightLimits(state.targetSet(), parameterIndex) : List.<WeightLimit>of();
        var snapshot = new MetadataSnapshot(
                sourceGuid(),
                state.baseFormGuid(),
                List.copyOf(state.formsByGuid().keySet()),
                state.keys(),
                List.copyOf(limits));
        return new MetadataRead(snapshot, state.formsByGuid(), state.rawForms(), state.targetSet());
    }

    List<WeightLimit> readWeightLimits(Object set, ParameterIndex parameterIndex) {
        var limits = new ArrayList<WeightLimit>();
        Object nativeGuid = call(PARAMETER_GUID, parameter);
        for (Object constraint : list(call(ENTRIES, call(CONSTRAINTS, set)))) {
            if (nativeGuid.equals(invoke(constraint, MORPH_GUID_GETTER))) {
                Object guid = invoke(constraint, CONSTRAINT_GUID_GETTER);
                limits.add(new WeightLimit(
                        parameterIndex.id(this, guid),
                        number(invoke(constraint, CONSTRAINT_KEY_GETTER)),
                        number(invoke(constraint, WEIGHT_GETTER))));
            }
        }
        return limits;
    }

    /** Resolves the invariant base keyform excluding morph targets so appending morph keys never shifts base. */
    String resolveBaseFormGuid(List<String> formGuids, Map<String, Object> nativeGuidObjects, Set<String> morphGuids) {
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
    String resolveDefaultGridFormGuid(List<String> ordinary, Map<String, Object> nativeGuidObjects) {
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
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.BIND,
                Optional.empty(),
                () -> EditorHostThread.dispatch(LABEL, () -> {
                    admitDomain();
                    float defaultValue = number(call(DEFAULT, parameter));
                    long defaultCount =
                            input.stream().filter(key -> key == defaultValue).count();
                    if (input.size() < COMPONENTS || input.size() > MAX_KEYS || defaultCount != SINGLE_ENTRY) {
                        throw invalid(
                                "bind requires 2..64 keys including exactly one default key (" + defaultValue + ")");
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
                                        throw invalid("Native canAddKey rejected key=" + key + " on " + target.id()
                                                + " for " + parameterId.value());
                                    }
                                    Object result = call(
                                            CREATE,
                                            paramHandles()
                                                    .morphAuthoringUtilsInstance()
                                                    .readStatic(),
                                            model,
                                            source,
                                            key,
                                            call(PARAMETER_GUID, parameter),
                                            null);
                                    if (result == null) {
                                        throw unavailable("Native morph createKey returned null for key=" + key + " on "
                                                + target.id());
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
                                                .filter(key ->
                                                        !key.parameterGuid().equals(guid))
                                                .toList()
                                                .equals(before.keys().stream()
                                                        .filter(key -> !key.parameterGuid()
                                                                .equals(guid))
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
                }));
    }

    @Override
    public void deleteKey(float key) {
        final Optional<Float> keyOpt = finiteKey(key);
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.DELETE_KEY,
                keyOpt,
                () -> EditorHostThread.dispatch(LABEL, () -> {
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
                                if (lastKeyForParameter
                                        && !before.weightLimits().isEmpty()) {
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
                }));
    }

    @Override
    public void unbind() {
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.UNBIND,
                Optional.empty(),
                () -> EditorHostThread.dispatch(LABEL, () -> {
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
                }));
    }

    @Override
    public void moveKey(float fromKey, float toKey) {
        final Optional<Float> fromKeyOpt = finiteKey(fromKey);
        finiteKey(toKey);
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.MOVE_KEY,
                fromKeyOpt,
                () -> EditorHostThread.dispatch(LABEL, () -> {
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
                            throw invalid(
                                    "BlendShape target key " + toKey + " collides with existing key " + other.value());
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
                                Object utils = paramHandles()
                                        .morphTargetUtilsInstance()
                                        .readStatic();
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
                }));
    }

    @Override
    public void write(float key, Geometry geometry) {
        Objects.requireNonNull(geometry);
        final Optional<Float> keyOpt = finiteKey(key);
        if (isAttributeOnlyTarget()) {
            throw unavailable("Geometry writes are not supported on attribute-only target: " + target.type());
        }
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.WRITE_GEOMETRY,
                keyOpt,
                () -> dispatchForTargetKey(key, ctx -> {
                    Object targetForm = resolveTargetForm(ctx);
                    Geometry old = readGeometry(targetForm);
                    if ((old.rotation() == null) != (geometry.rotation() == null)
                            || old.positions().size() != geometry.positions().size()) throw invalid();
                    Geometry expected = normalizeExpectedGeometry(old, geometry);
                    if (old.equals(expected)) return;
                    write(
                            ctx.beforeRead(),
                            () -> setGeometry(targetForm, expected),
                            () -> hasExpectedStructure(ctx.before(), targetForm, ctx.targetGuid())
                                    && readGeometry(targetForm).equals(expected),
                            () -> readMetadataWithoutLimits().snapshot().equals(ctx.before())
                                    && readGeometry(nativeForm(ctx.targetGuid()))
                                            .equals(old));
                }));
    }

    @Override
    public void writeOpacity(float key, float opacity) {
        final Optional<Float> keyOpt = finiteKey(key);
        if (!Float.isFinite(opacity) || opacity < ZERO || opacity > MAX_OPACITY) throw invalid();
        String opacityGetter = opacityReadAlias();
        String opacitySetter = opacityWriteAlias();
        if (opacityGetter == null || opacitySetter == null) {
            throw unavailable("Opacity is not supported on target " + target.type() + " in this Cubism Editor version");
        }
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.WRITE_OPACITY,
                keyOpt,
                () -> writeFloatFormPropertyWithRollback(key, opacity, opacityGetter, opacitySetter));
    }

    @Override
    public Map<String, Float> formOpacities() {
        return readFormAttributeMap(opacityReadAlias(), BlendShapeProjectionSupport::finiteFloatOrNull);
    }

    @Override
    public void writeDrawOrder(float key, int drawOrder) {
        final Optional<Float> keyOpt = finiteKey(key);
        String drawOrderGetter = drawOrderReadAlias();
        String drawOrderSetter = drawOrderWriteAlias();
        if (drawOrderGetter == null || drawOrderSetter == null) {
            throw unavailable(
                    "Draw order is not supported on target " + target.type() + " in this Cubism Editor version");
        }
        if (drawOrder < MIN_DRAW_ORDER || drawOrder > MAX_DRAW_ORDER) {
            throw invalid("BlendShape draw order must be between 0 and 1000: " + drawOrder);
        }
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.WRITE_DRAW_ORDER,
                keyOpt,
                () -> writeFormPropertyWithRollback(
                        key,
                        drawOrder,
                        form -> intValue(call(drawOrderGetter, form)),
                        null,
                        targetForm -> call(drawOrderSetter, targetForm, drawOrder),
                        Integer::equals,
                        Integer::equals));
    }

    @Override
    public Map<String, Integer> formDrawOrders() {
        return readFormAttributeMap(drawOrderReadAlias(), raw -> raw instanceof Integer order ? order : null);
    }

    @Override
    public void writeMultiplyColor(float key, Color color) {
        final Optional<Float> keyOpt = finiteKey(key);
        final Color checkedColor = Objects.requireNonNull(color, "color");
        String alias = multiplyColorAlias();
        if (alias == null) {
            throw unavailable(
                    "Multiply color is not supported on target " + target.type() + " in this Cubism Editor version");
        }
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.WRITE_MULTIPLY_COLOR,
                keyOpt,
                () -> writeColor(key, checkedColor, alias));
    }

    @Override
    public Map<String, Color> formMultiplyColors() {
        return readFormColors(multiplyColorAlias());
    }

    @Override
    public void writeScreenColor(float key, Color color) {
        final Optional<Float> keyOpt = finiteKey(key);
        final Color checkedColor = Objects.requireNonNull(color, "color");
        String alias = screenColorAlias();
        if (alias == null) {
            throw unavailable(
                    "Screen color is not supported on target " + target.type() + " in this Cubism Editor version");
        }
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.WRITE_SCREEN_COLOR,
                keyOpt,
                () -> writeColor(key, checkedColor, alias));
    }

    @Override
    public Map<String, Color> formScreenColors() {
        return readFormColors(screenColorAlias());
    }

    @Override
    public void writeGlueIntensity(float key, float intensity) {
        final Optional<Float> keyOpt = finiteKey(key);
        if (target.type() != ParameterBindingTargetType.GLUE) {
            throw unavailable("Glue intensity is only supported on Glue targets: " + target.id());
        }
        if (!Float.isFinite(intensity) || intensity < ZERO || intensity > MAX_OPACITY) {
            throw invalid("BlendShape glue intensity must be within [0, 1]: " + intensity);
        }
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.WRITE_GLUE_INTENSITY,
                keyOpt,
                () -> writeFloatFormPropertyWithRollback(key, intensity, GLUE_FORM_INTENSITY, GLUE_FORM_SET_INTENSITY));
    }

    @Override
    public Map<String, Float> formGlueIntensities() {
        if (target.type() != ParameterBindingTargetType.GLUE) {
            return Map.of();
        }
        return readFormAttributeMap(GLUE_FORM_INTENSITY, BlendShapeProjectionSupport::finiteFloatOrNull);
    }

    @Override
    public Map<ParameterId, Float> editBaseParameters(float key) {
        return dispatchForTargetKey(key, false, ctx -> {
            Object baseMap = currentEditBaseMap(ctx, ctx.beforeRead().nativeTargetSet());
            return readEditBaseParametersOrEmpty(baseMap, parameterIndex());
        });
    }

    @Override
    public void captureEditBaseParameters(float key) {
        final Optional<Float> keyOpt = finiteKey(key);
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.CAPTURE_EDIT_BASE_PARAMETERS,
                keyOpt,
                () -> mutateEditBaseParameters(
                        key,
                        true,
                        (baseMap, parameterIndex) -> currentBaseMap ->
                                call(EDIT_BASE_MAP_SETUP, currentBaseMap, source, call(PARAMETERS, model)),
                        (currentBaseMap, parameterIndex) -> currentBaseMap != null));
    }

    @Override
    void write(MetadataRead before, Runnable mutation, BooleanSupplier applied, BooleanSupplier restored) {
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
}
