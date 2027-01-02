package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.*;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.BlendShapeOperations.*;
import dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/** Blend-shape snapshot, grid, and geometry helpers for {@link NativeBlendShapeBridge}. */
abstract class BlendShapeProjectionSupport extends BlendShapeHostSupport {
    record KeyMeta(String parameterGuid, float value, String formGuid) {}

    record MetadataSnapshot(
            String sourceGuid,
            String baseFormGuid,
            List<String> formGuids,
            List<KeyMeta> keys,
            List<WeightLimit> weightLimits) {}

    record MetadataRead(
            MetadataSnapshot snapshot,
            Map<String, Object> nativeFormsByGuid,
            Object nativeFormList,
            Object nativeTargetSet) {}

    record TargetKeyContext(
            MetadataRead beforeRead, MetadataSnapshot before, String paramGuid, String targetGuid, float key) {}

    /** Parameter lookup index; shared across calls within an active ReadScope and cleared on write. */
    static final class ParameterIndex {
        private Map<Object, ParameterId> idByGuid;
        private Map<ParameterId, Object> sourceById;

        private void ensureLoaded(final BlendShapeHostSupport host) {
            if (idByGuid != null) return;
            var ids = new HashMap<Object, ParameterId>();
            var sources = new HashMap<ParameterId, Object>();
            for (Object p : list(host.call(PARAMETER_LIST, host.call(PARAMETERS, host.model)))) {
                Object definition = host.call(PARAMETER_SOURCE, p);
                Object guid = host.call(PARAMETER_GUID, definition);
                ParameterId id = new ParameterId(text(host.call(ID, host.call(PARAMETER_ID, definition))));
                ids.putIfAbsent(guid, id);
                sources.putIfAbsent(id, definition);
            }
            this.idByGuid = ids;
            this.sourceById = sources;
        }

        ParameterId id(final BlendShapeHostSupport host, final Object guid) {
            ensureLoaded(host);
            ParameterId id = idByGuid.get(guid);
            if (id == null) throw new NoSuchElementException();
            return id;
        }

        ParameterId findId(final BlendShapeHostSupport host, final Object guid) {
            ensureLoaded(host);
            return idByGuid.get(guid);
        }

        Object source(final BlendShapeHostSupport host, final ParameterId id) {
            ensureLoaded(host);
            Object definition = sourceById.get(id);
            if (definition == null) throw new NoSuchElementException();
            return definition;
        }
    }

    ParameterIndex parameterIndex() {
        final EditorObjectReadCore.ReadSnapshotState scope = readSnapshot == null ? null : readSnapshot.get();
        if (scope != null) {
            return scope.cached(ParameterIndex.class, ParameterIndex::new);
        }
        return new ParameterIndex();
    }

    void dispatchForTargetKey(float key, Consumer<TargetKeyContext> action) {
        dispatchForTargetKey(key, true, ctx -> {
            action.accept(ctx);
            return null;
        });
    }

    <R> R dispatchForTargetKey(float key, boolean requireWriteAdmission, Function<TargetKeyContext, R> action) {
        return EditorHostThread.dispatch(LABEL, () -> {
            if (requireWriteAdmission) {
                admitDomain();
            } else {
                current.run();
                EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
            }
            validateNonDefaultKey(key);
            MetadataRead beforeRead = readMetadataWithoutLimits();
            MetadataSnapshot before = beforeRead.snapshot();
            String paramGuid = parameterGuid();
            KeyMeta selected = before.keys().stream()
                    .filter(k -> k.parameterGuid().equals(paramGuid) && k.value() == key)
                    .findFirst()
                    .orElseThrow(NoSuchElementException::new);
            return action.apply(new TargetKeyContext(beforeRead, before, paramGuid, selected.formGuid(), key));
        });
    }

    Object resolveTargetForm(TargetKeyContext ctx) {
        Object targetForm = ctx.beforeRead().nativeFormsByGuid().get(ctx.targetGuid());
        if (targetForm == null) throw new NoSuchElementException();
        return targetForm;
    }

    Object currentEditBaseMap(TargetKeyContext ctx, Object targetSet) {
        Object morphTarget = nativeMorphTarget(targetSet, ctx.paramGuid(), ctx.targetGuid(), ctx.key());
        var selector = resolver.verifiedSelector(MORPH_TARGET_EDIT_BASE_MAP);
        if (selector.kind() == dev.turboism.mapping.verification.StaticSelector.Kind.FIELD) {
            try (var handle = resolver.bindField(MORPH_TARGET_EDIT_BASE_MAP)) {
                return handle.read(morphTarget);
            }
        }
        try (var handle = resolver.bind(MORPH_TARGET_EDIT_BASE_MAP)) {
            return handle.invoke(morphTarget);
        }
    }

    Map<ParameterId, Float> readEditBaseParametersOrEmpty(Object baseMap, ParameterIndex parameterIndex) {
        return baseMap == null ? Map.of() : readEditBaseParameters(baseMap, parameterIndex);
    }

    void mutateEditBaseParameters(
            float key,
            boolean requireBaseMap,
            BiFunction<Object, ParameterIndex, Consumer<Object>> prepareMutation,
            BiPredicate<Object, ParameterIndex> appliedBaseMap) {
        dispatchForTargetKey(key, ctx -> {
            var parameterIndex = new ParameterIndex();
            Object baseMap = currentEditBaseMap(ctx, ctx.beforeRead().nativeTargetSet());
            if (baseMap == null) {
                if (requireBaseMap) throw unavailable("Morph target editBaseParameterMap is unavailable");
                return;
            }
            Consumer<Object> mutation = prepareMutation.apply(baseMap, parameterIndex);
            if (mutation == null) return;
            Map<ParameterId, Float> beforeMap = readEditBaseParameters(baseMap, parameterIndex);
            write(
                    ctx.beforeRead(),
                    () -> {
                        Object currentBaseMap = currentEditBaseMap(ctx, call(TARGET_SET, source));
                        if (currentBaseMap == null) {
                            if (requireBaseMap) throw unavailable("Morph target editBaseParameterMap is unavailable");
                            return;
                        }
                        mutation.accept(currentBaseMap);
                    },
                    () -> appliedBaseMap.test(currentEditBaseMap(ctx, call(TARGET_SET, source)), parameterIndex)
                            && hasExpectedStructure(ctx.before(), nativeForm(ctx.targetGuid()), ctx.targetGuid()),
                    () -> editBaseMapsEqual(
                                    readEditBaseParametersOrEmpty(
                                            currentEditBaseMap(ctx, call(TARGET_SET, source)), parameterIndex),
                                    beforeMap)
                            && readMetadataWithoutLimits().snapshot().equals(ctx.before()));
        });
    }

    <T> Map<String, T> readFormAttributeMap(String readAlias, Function<Object, T> extractor) {
        return EditorHostThread.dispatch(LABEL, () -> {
            current.run();
            EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
            if (readAlias == null) return Map.of();
            var result = new LinkedHashMap<String, T>();
            for (Object form : list(call(formsAlias(), source))) {
                String guid = text(call(FORM_GUID, call(SEMANTIC_FORM_GUID, form)));
                Object raw = call(readAlias, form);
                T value = raw == null ? null : extractor.apply(raw);
                if (value != null) result.put(guid, value);
            }
            return Collections.unmodifiableMap(result);
        });
    }

    static Float finiteFloatOrNull(Object raw) {
        return raw instanceof Number n && Float.isFinite(n.floatValue()) ? n.floatValue() : null;
    }

    void writeFloatFormPropertyWithRollback(float key, float desired, String readAlias, String writeAlias) {
        writeFormPropertyWithRollback(
                key,
                desired,
                form -> number(call(readAlias, form)),
                null,
                targetForm -> call(writeAlias, targetForm, desired),
                (a, b) -> Float.compare(a, b) == 0,
                (a, b) -> Math.abs(a - b) <= OPACITY_TOLERANCE);
    }

    <T> void writeFormPropertyWithRollback(
            float key,
            T desired,
            Function<Object, T> reader,
            String unavailableMessage,
            Consumer<Object> writer,
            BiPredicate<T, T> exactEquals,
            BiPredicate<T, T> appliedMatches) {
        dispatchForTargetKey(key, ctx -> {
            Object targetForm = resolveTargetForm(ctx);
            T currentValue = reader.apply(targetForm);
            if (currentValue == null) {
                throw unavailable(unavailableMessage != null ? unavailableMessage : "Form property is unavailable");
            }
            if (exactEquals.test(currentValue, desired)) return;
            write(
                    ctx.beforeRead(),
                    () -> writer.accept(targetForm),
                    () -> {
                        T updated = reader.apply(targetForm);
                        return updated != null
                                && appliedMatches.test(updated, desired)
                                && hasExpectedStructure(ctx.before(), targetForm, ctx.targetGuid());
                    },
                    () -> {
                        T restored = reader.apply(nativeForm(ctx.targetGuid()));
                        return restored != null
                                && exactEquals.test(restored, currentValue)
                                && readMetadataWithoutLimits().snapshot().equals(ctx.before());
                    });
        });
    }

    public void writeEditBaseParameters(float key, Map<ParameterId, Float> baseParameters) {
        Objects.requireNonNull(baseParameters, "baseParameters");
        final Optional<Float> keyOpt = finiteKey(key);
        var desired = new LinkedHashMap<ParameterId, Float>(baseParameters.size());
        for (Map.Entry<ParameterId, Float> entry : baseParameters.entrySet()) {
            ParameterId pid = Objects.requireNonNull(entry.getKey(), "baseParameters key");
            Float val = Objects.requireNonNull(entry.getValue(), "baseParameters value");
            if (!Float.isFinite(val)) {
                throw invalid("Edit base parameter value must be finite for " + pid.value());
            }
            desired.put(pid, val);
        }
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.WRITE_EDIT_BASE_PARAMETERS,
                keyOpt,
                () -> mutateEditBaseParameters(
                        key,
                        true,
                        (baseMap, parameterIndex) -> {
                            var nativeEntries = new ArrayList<Object>(desired.size());
                            for (Map.Entry<ParameterId, Float> entry : desired.entrySet()) {
                                Object paramSource = parameterIndex.source(this, entry.getKey());
                                float val = entry.getValue();
                                if (val < number(call(MINIMUM, paramSource))
                                        || val > number(call(MAXIMUM, paramSource))) {
                                    throw invalid("Edit base parameter value " + val + " outside range for "
                                            + entry.getKey().value());
                                }
                                nativeEntries.add(
                                        createPair(baseMap, call(PARAMETER_GUID, paramSource), Float.valueOf(val)));
                            }
                            if (editBaseMapsEqual(readEditBaseParameters(baseMap, parameterIndex), desired)) {
                                return null;
                            }
                            return currentBaseMap -> {
                                if (nativeEntries.isEmpty()) call(EDIT_BASE_MAP_CLEAR, currentBaseMap);
                                else call(EDIT_BASE_MAP_SETUP_EXE, currentBaseMap, nativeEntries);
                            };
                        },
                        (currentBaseMap, parameterIndex) -> editBaseMapsClose(
                                readEditBaseParametersOrEmpty(currentBaseMap, parameterIndex), desired)));
    }

    public void clearEditBaseParameters(float key) {
        final Optional<Float> keyOpt = finiteKey(key);
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.CLEAR_EDIT_BASE_PARAMETERS,
                keyOpt,
                () -> mutateEditBaseParameters(
                        key,
                        false,
                        (baseMap, parameterIndex) ->
                                readEditBaseParameters(baseMap, parameterIndex).isEmpty()
                                        ? null
                                        : currentBaseMap -> call(EDIT_BASE_MAP_CLEAR, currentBaseMap),
                        (currentBaseMap, parameterIndex) -> readEditBaseParametersOrEmpty(
                                        currentBaseMap, parameterIndex)
                                .isEmpty()));
    }

    void writeColor(float key, Color color, String colorAlias) {
        writeFormPropertyWithRollback(
                key,
                color,
                form -> {
                    Object hostColor = call(colorAlias, form);
                    return hostColor == null ? null : readColor(hostColor);
                },
                "Form color is unavailable",
                targetForm -> {
                    Object targetColor = call(colorAlias, targetForm);
                    if (targetColor == null) throw unavailable("Form color is unavailable");
                    setHostColor(targetColor, color);
                },
                BlendShapeHostSupport::colorsEqual,
                BlendShapeHostSupport::colorsClose);
    }

    Map<String, Color> readFormColors(String colorAlias) {
        return readFormAttributeMap(colorAlias, this::readColor);
    }

    public void setWeightLimits(List<WeightLimit> limits) {
        List<WeightLimit> input = List.copyOf(limits);
        runBlendShapeLifecycle(
                BlendShapeLifecycleEvent.Operation.SET_WEIGHT_LIMITS,
                Optional.empty(),
                () -> EditorHostThread.dispatch(LABEL, () -> {
                    admitDomain();
                    var parameterIndex = new ParameterIndex();
                    MetadataRead beforeRead = readMetadata(parameterIndex, true);
                    MetadataSnapshot before = beforeRead.snapshot();
                    String paramGuid = parameterGuid();
                    if (input.size() > MAX_KEYS
                            || before.keys().stream()
                                    .noneMatch(k -> k.parameterGuid().equals(paramGuid))) throw invalid();
                    var seen = new HashSet<WeightLimit>();
                    var nativeParameters = new ArrayList<Object>(input.size());
                    for (WeightLimit limit : input) {
                        if (!seen.add(limit) || limit.parameterId().equals(parameterId)) throw invalid();
                        Object constraint = parameterIndex.source(this, limit.parameterId());
                        if (limit.key() < number(call(MINIMUM, constraint))
                                || limit.key() > number(call(MAXIMUM, constraint))) throw invalid();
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
                }));
    }

    void verifySourceIdentity(String expectedSourceGuid) {
        current.run();
        if (!expectedSourceGuid.equals(sourceGuid())) throw new IllegalStateException(STALE);
    }

    boolean hasExpectedStructure(MetadataSnapshot before, Object targetForm, String targetGuid) {
        return sourceGuid().equals(before.sourceGuid())
                && targetGuid.equals(formGuid(targetForm))
                && list(call(formsAlias(), source)).size() == before.formGuids().size()
                && list(call(TARGETS, call(TARGET_SET, source))).size()
                        == before.keys().size();
    }

    String sourceGuid() {
        return text(call(GUID, call(sourceGuidAlias(), source)));
    }

    void admitDomain() {
        current.run();
        EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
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

    void validateKey(float key) {
        if (!Float.isFinite(key) || key < number(call(MINIMUM, parameter)) || key > number(call(MAXIMUM, parameter))) {
            throw invalid("BlendShape key " + key + " outside range for " + parameterId.value());
        }
    }

    void validateNonDefaultKey(float key) {
        validateKey(key);
        float defaultValue = number(call(DEFAULT, parameter));
        float snapEpsilon = number(call(EPSILON, parameter));
        if (Math.abs(key - defaultValue) <= snapEpsilon) {
            throw invalid("BlendShape key " + key + " equals or is within snap epsilon of default " + defaultValue);
        }
    }

    Map<ParameterId, Float> readEditBaseParameters(Object baseMap, ParameterIndex parameterIndex) {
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
            ParameterId id = parameterIndex.findId(this, guidObj);
            if (id != null && valueObj instanceof Number n && Float.isFinite(n.floatValue())) {
                result.put(id, n.floatValue());
            }
        }
        return Collections.unmodifiableMap(result);
    }

    public abstract Snapshot snapshot();

    abstract MetadataRead readMetadata();

    abstract MetadataRead readMetadataWithoutLimits();

    abstract MetadataRead readMetadata(ParameterIndex parameterIndex, boolean includeWeightLimits);

    public abstract void write(float key, Geometry geometry);

    abstract void write(MetadataRead before, Runnable mutation, BooleanSupplier applied, BooleanSupplier restored);
}
