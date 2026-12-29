package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.*;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.BlendShapeOperations.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Preserves ordinary geometry while native morph writes join the existing authoring transaction. */
final class NativeBlendShapeBridge extends BlendShapeProjectionSupport implements BlendShapeOperations {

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
            EditorParameterCallSites sharedCallSites) {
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
    }

    @Override
    public Snapshot snapshot() {
        return EditorHostThread.dispatch(LABEL, this::read);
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
        EditorHostThread.dispatch("Cubism BlendShape interpolation write", () -> {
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
        });
    }

    @Override
    public void removeInterpolation() {
        EditorHostThread.dispatch("Cubism BlendShape interpolation remove", () -> {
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
        });
    }

    @Override
    public void bakeExtendedInterpolation() {
        EditorHostThread.dispatch("Cubism BlendShape interpolation bake", () -> {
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
        });
    }

    Snapshot read() {
        current.run();
        EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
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

    @Override
    MetadataRead readMetadata() {
        return readMetadata(new ParameterIndex(), true);
    }

    @Override
    MetadataRead readMetadataWithoutLimits() {
        return readMetadata(null, false);
    }

    /** Reads structural blend-shape metadata without decoding keyform vertex arrays. */
    @Override
    MetadataRead readMetadata(ParameterIndex parameterIndex, boolean includeWeightLimits) {
        current.run();
        EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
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

    List<WeightLimit> readWeightLimits(Object set, ParameterIndex parameterIndex) {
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
                                    paramHandles().morphAuthoringUtilsInstance().readStatic(),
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
                        Object utils = paramHandles().morphTargetUtilsInstance().readStatic();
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
            EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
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
            EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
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
            EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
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
            EditorMorphGridSupport.requireArtMeshMorphAuthorized(resolver);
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
