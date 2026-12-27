package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.*;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.BlendShapeOperations.*;
import java.util.*;
import java.util.function.BooleanSupplier;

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

    /** Per-call parameter lookup index; never retained across EDT writes. */
    final class ParameterIndex {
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

    void writeColor(float key, Color color, String colorAlias) {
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

    Map<String, Color> readFormColors(String colorAlias) {
        return EditorHostThread.dispatch(LABEL, () -> {
            current.run();
            EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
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
            ParameterId id = parameterIndex.findId(guidObj);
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
