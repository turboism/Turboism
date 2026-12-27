package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtMeshMorphSelectorContract;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;
import javax.swing.SwingUtilities;

/** Shared hierarchy-aware deformer morph domain state, validation, and comparison logic. */
abstract class EditorDeformerMorphState<F, P> {
    private static final Set<String> PROTECTION_READ_ALIASES = Set.of(
            "cubism.editor-history.semantic.deformer-form.source",
            "cubism.editor-model.deformer-form.opacity",
            "cubism.editor-model.deformer-form.multiply-color",
            "cubism.editor-model.deformer-form.screen-color");

    final Object source, parent, grid, forms, targets, targetSet, constraints;
    final String sourceGuid, baseGuid;
    final List<Object> extensions, bindingRefs, constraintEntries, formRefs, targetRefs;
    final Set<String> boundParameterGuids, ordinaryGuids;
    final Map<String, Object> ordinaryFormRefs;
    final Map<String, Stored<F>> stored;
    final Map<String, Parameter> parameters;
    final List<Key> keys;
    final EditorExtendedMorphSnapshot extendedMorphSnapshot;

    private final Object deformerMetadata;
    private final Supplier<UnsupportedOperationException> unsupported;

    record Contract(
            String edtMessage,
            String adapterSliceId,
            String writeCapabilityId,
            Set<String> writeAliases,
            Collection<String> readCapabilities,
            Set<String> readAliases,
            String keyformsAlias,
            Supplier<UnsupportedOperationException> unsupported) {}

    @FunctionalInterface
    interface FormParser<F, M> {
        F parse(VerifiedMemberResolver r, Object form, String id, M metadata);
    }

    static void authorize(VerifiedMemberResolver r, Contract contract) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException(contract.edtMessage());
        if (!EditorReviewedGeneration.admits(r)
                || !r.authorizesFeature(
                        EditorArtMeshMorphSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtMeshMorphSelectorContract.CAPABILITY_ID,
                        EditorArtMeshMorphSelectorContract.REQUIRED_ALIASES)
                || !r.authorizesFeature(
                        contract.adapterSliceId(), contract.writeCapabilityId(), contract.writeAliases()))
            throw contract.unsupported().get();
        for (String capability : contract.readCapabilities())
            if (!r.authorizesFeature(contract.adapterSliceId(), capability, contract.readAliases()))
                throw contract.unsupported().get();
        // These protection reads are already reviewed members of the same admitted generation.
        if (!r.authorizesFeature(
                contract.adapterSliceId(), "cubism.editor-history.semantic-read", PROTECTION_READ_ALIASES))
            throw contract.unsupported().get();
    }

    <M> EditorDeformerMorphState(
            VerifiedMemberResolver r,
            Object source,
            Object modelSource,
            Object model,
            Contract contract,
            BiFunction<VerifiedMemberResolver, Object, M> readMetadata,
            ToLongFunction<M> formUnitCount,
            FormParser<F, M> parseForm) {
        authorize(r, contract);
        this.unsupported = contract.unsupported();
        this.source = source;
        if (!Boolean.FALSE.equals(
                call(r, "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy", source)))
            throw failUnsupported();
        final Object extendedMorphSet =
                call(r, "cubism.editor-model.parameter-controllable-source.extended-morph-set", source);
        if (extendedMorphSet != null && !ExtendedInterpolationSync.isSupported(r, source)) throw failUnsupported();
        this.extendedMorphSnapshot = EditorExtendedMorphSnapshot.capture(r, source, extendedMorphSet);
        parent = call(r, "cubism.editor-model.parameter-controllable-source.target-deformer-source", source);
        extensions = list(call(r, "cubism.editor-model.parameter-controllable-source.extensions", source));
        sourceGuid = guid(r, call(r, "cubism.editor-model.deformer-source.guid", source));
        M metadata = readMetadata.apply(r, source);
        this.deformerMetadata = metadata;
        grid = call(r, "cubism.editor-model.parameter-controllable.keyform-grid", source);
        bindingRefs = list(call(r, "cubism.editor-model.keyform-grid.bindings", grid));
        var defaultByBinding = EditorMorphGridSupport.defaultByBinding(r, bindingRefs, unsupported);
        var boundParams = new HashSet<String>();
        for (Object binding : bindingRefs) {
            boundParams.add(guid(r, call(r, "cubism.editor-model.keyform-binding.parameter-guid", binding)));
        }
        boundParameterGuids = Set.copyOf(boundParams);
        forms = call(r, contract.keyformsAlias(), source);
        targetSet = call(r, "cubism.editor-model.parameter-controllable.morph-target-set", source);
        if (call(r, "cubism.editor-model.morph-target-set.owner", targetSet) != source) throw failUnsupported();
        targets = call(r, "cubism.editor-model.morph-target-set.morph-targets", targetSet);
        if (!Boolean.FALSE.equals(call(r, "cubism.editor-model.native-list.immutable", forms))
                || !Boolean.FALSE.equals(call(r, "cubism.editor-model.native-list.immutable", targets)))
            throw failUnsupported();
        constraints = call(r, "cubism.editor-model.morph-target-set.constraints", targetSet);
        constraintEntries = list(call(r, "cubism.editor-model.morph-constraints.entries", constraints));
        formRefs = list(forms);
        targetRefs = list(targets);
        long unitCount = formUnitCount.applyAsLong(metadata);
        if (formRefs.isEmpty() || formRefs.size() > 1_000_000 / unitCount) throw failUnsupported();
        var formMap = new LinkedHashMap<String, Stored<F>>();
        var ordinaryForms = new LinkedHashMap<String, Object>();
        String base = null;
        for (Object form : formRefs) {
            if (call(r, "cubism.editor-history.semantic.deformer-form.source", form) != source) throw failUnsupported();
            Object formGuidObj = call(r, "cubism.editor-history.semantic.form.guid", form);
            String id = formGuid(r, formGuidObj);
            F parsed = parseForm.parse(r, form, id, metadata);
            var state = new Stored<>(
                    parsed,
                    color(r, call(r, "cubism.editor-model.deformer-form.multiply-color", form)),
                    color(r, call(r, "cubism.editor-model.deformer-form.screen-color", form)),
                    nullableText(call(r, "cubism.editor-model.form.name", form)),
                    nullableText(call(r, "cubism.editor-model.form.notes", form)));
            formMap.putIfAbsent(id, state);
            var cells = list(call(r, "cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, formGuidObj));
            if (!cells.isEmpty()) {
                ordinaryForms.putIfAbsent(id, form);
                if (bindingRefs.isEmpty()) {
                    if (base != null || cells.size() != 1) throw failUnsupported();
                    if (!EditorMorphGridSupport.isDefaultGridRow(r, cells.get(0), defaultByBinding, unsupported))
                        throw failUnsupported();
                    base = id;
                } else {
                    for (Object cell : cells) {
                        if (EditorMorphGridSupport.isDefaultGridRow(r, cell, defaultByBinding, unsupported)) {
                            if (base != null && !base.equals(id)) throw failUnsupported();
                            base = id;
                        }
                    }
                }
            }
        }
        if (base == null) throw failUnsupported();
        baseGuid = base;
        ordinaryGuids = Set.copyOf(ordinaryForms.keySet());
        ordinaryFormRefs = Map.copyOf(ordinaryForms);
        stored = Map.copyOf(formMap);
        var ps = new LinkedHashMap<String, Parameter>();
        for (Object p : list(call(
                r,
                "cubism.editor-model.parameter-set.parameters",
                call(r, "cubism.editor-model.model.parameter-set", model)))) {
            Object def = call(r, "cubism.editor-model.parameter.source", p);
            if (call(r, "cubism.editor-model.parameter-source.model-source", def) != modelSource)
                throw failUnsupported();
            String id = guid(r, call(r, "cubism.editor-model.parameter-source.guid", def));
            var parameter = new Parameter(
                    def,
                    text(call(
                            r,
                            "cubism.editor-model.id.value",
                            call(r, "cubism.editor-model.parameter-source.id", def))),
                    nullableText(call(r, "cubism.editor-model.parameter-source.name", def)),
                    bool(call(r, "cubism.editor-model.parameter-source.morph-target", def)),
                    bool(call(r, "cubism.editor-model.parameter-source.repeat", def)),
                    number(call(r, "cubism.editor-model.parameter-source.minimum", def)),
                    number(call(r, "cubism.editor-model.parameter-source.default", def)),
                    number(call(r, "cubism.editor-model.parameter-source.maximum", def)),
                    number(call(r, "cubism.editor-model.parameter-source.snap-epsilon", def)),
                    number(call(r, "cubism.editor-model.parameter.value", p)));
            if (ps.put(id, parameter) != null) throw failUnsupported();
        }
        parameters = Map.copyOf(ps);
        var ks = new ArrayList<Key>();
        for (Object target : targetRefs) {
            if (call(r, "cubism.editor-model.morph-target.owner", target) != source) throw failUnsupported();
            ks.add(new Key(
                    guid(r, call(r, "cubism.editor-model.morph-target.parameter-guid", target)),
                    number(call(r, "cubism.editor-model.morph-target.key-value", target)),
                    formGuid(r, call(r, "cubism.editor-model.morph-target.keyform-guid", target))));
        }
        keys = List.copyOf(ks);
    }

    final <M> M metadata(Class<M> type) {
        return type.cast(deformerMetadata);
    }

    abstract float formOpacity(F form);

    abstract P formPayload(F form);

    Parameter parameter(String guid) {
        Parameter p = parameters.get(guid);
        if (p == null) throw new NoSuchElementException("morph parameter GUID does not exist");
        if (!p.morph
                || p.min >= p.max
                || p.def < p.min
                || p.def > p.max
                || p.epsilon < 0f
                || p.epsilon >= (p.max - p.min)
                || boundParameterGuids.contains(guid)) throw failUnsupported();
        return p;
    }

    void validate() {
        if (formRefs.size() != stored.size()) throw failUnsupported();
        var seenForms = new HashSet<String>(ordinaryGuids);
        var params = new HashMap<String, List<Float>>();
        for (Key key : keys) {
            Parameter p = parameter(key.parameterGuid);
            validateKey(key.value, p);
            var prior = params.computeIfAbsent(key.parameterGuid, ignored -> new ArrayList<>());
            if (prior.stream().anyMatch(v -> Math.abs(v - key.value) <= p.epsilon)
                    || !seenForms.add(key.formGuid)
                    || !stored.containsKey(key.formGuid)) throw failUnsupported();
            prior.add(key.value);
        }
        if (!seenForms.equals(stored.keySet())) throw failUnsupported();
    }

    boolean protectedSame(EditorDeformerMorphState<F, P> other) {
        if (source != other.source
                || parent != other.parent
                || grid != other.grid
                || forms != other.forms
                || targets != other.targets
                || targetSet != other.targetSet
                || constraints != other.constraints
                || !Objects.equals(deformerMetadata, other.deformerMetadata)
                || !sourceGuid.equals(other.sourceGuid)
                || !baseGuid.equals(other.baseGuid)
                || !ordinaryGuids.equals(other.ordinaryGuids)
                || !identities(extensions, other.extensions)
                || !identities(bindingRefs, other.bindingRefs)
                || !identities(constraintEntries, other.constraintEntries)
                || !parameters.equals(other.parameters)
                || !extendedMorphSnapshot.settingsEqual(other.extendedMorphSnapshot)) return false;
        for (String oid : ordinaryGuids) {
            if (ordinaryFormRefs.get(oid) != other.ordinaryFormRefs.get(oid)
                    || !stored.get(oid).equals(other.stored.get(oid))) return false;
        }
        return true;
    }

    boolean sameValues(EditorDeformerMorphState<F, P> other) {
        return protectedSame(other) && stored.equals(other.stored) && keys.equals(other.keys);
    }

    boolean same(EditorDeformerMorphState<F, P> other) {
        return sameValues(other)
                && extendedMorphSnapshot.equals(other.extendedMorphSnapshot)
                && identities(formRefs, other.formRefs)
                && identities(targetRefs, other.targetRefs);
    }

    boolean created(
            EditorDeformerMorphState<F, P> other,
            String parameter,
            float key,
            P payload,
            float opacity,
            Object returned) {
        other.validate();
        if (!protectedSame(other)
                || other.formRefs.size() != formRefs.size() + 1
                || other.targetRefs.size() != targetRefs.size() + 1
                || other.keys.size() != keys.size() + 1
                || other.targetRefs.get(targetRefs.size()) != returned) return false;
        if (!keys.equals(other.keys.subList(0, keys.size()))
                || !identities(formRefs, other.formRefs.subList(0, formRefs.size()))
                || !identities(targetRefs, other.targetRefs.subList(0, targetRefs.size()))) return false;
        for (var e : stored.entrySet()) if (!e.getValue().equals(other.stored.get(e.getKey()))) return false;
        Key added = other.keys.get(keys.size());
        if (!added.parameterGuid.equals(parameter) || added.value != key || stored.containsKey(added.formGuid))
            return false;
        Stored<F> value = other.stored.get(added.formGuid), base = stored.get(baseGuid);
        return formOpacity(value.form) == opacity
                && formPayload(value.form).equals(payload)
                && value.multiply.equals(base.multiply)
                && value.screen.equals(base.screen);
    }

    static void validateKey(float key, Parameter p) {
        if (!Float.isFinite(key) || Math.abs(key - p.def) <= p.epsilon || key < p.min || key > p.max)
            throw new IllegalArgumentException("morph key outside range or too close to default value");
    }

    record Key(String parameterGuid, float value, String formGuid) {}

    record Stored<F>(F form, List<Float> multiply, List<Float> screen, String name, String notes) {}

    record Parameter(
            Object source,
            String id,
            String name,
            boolean morph,
            boolean repeat,
            float min,
            float def,
            float max,
            float epsilon,
            float value) {}

    private static boolean identities(List<?> a, List<?> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
        return true;
    }

    static Object call(VerifiedMemberResolver r, String alias, Object owner, Object... args) {
        return r.invoke(alias, Objects.requireNonNull(owner, alias), args);
    }

    static float number(Object v, Supplier<UnsupportedOperationException> failure) {
        return EditorAuthoringCoercions.requireFiniteFloat(v, failure);
    }

    static int integer(Object v, Supplier<UnsupportedOperationException> failure) {
        return EditorAuthoringCoercions.requireInt(v, failure);
    }

    static boolean bool(Object v, Supplier<UnsupportedOperationException> failure) {
        return EditorAuthoringCoercions.requireBoolean(v, failure);
    }

    private UnsupportedOperationException failUnsupported() {
        return unsupported.get();
    }

    private String guid(VerifiedMemberResolver r, Object value) {
        return text(call(r, "cubism.editor-model.guid.value", value));
    }

    private String formGuid(VerifiedMemberResolver r, Object value) {
        return text(call(r, "cubism.editor-model.form-guid.value", value));
    }

    private List<Float> color(VerifiedMemberResolver r, Object c) {
        return List.of(
                number(call(r, "cubism.editor-model.float-color.red", c)),
                number(call(r, "cubism.editor-model.float-color.green", c)),
                number(call(r, "cubism.editor-model.float-color.blue", c)),
                number(call(r, "cubism.editor-model.float-color.alpha", c)));
    }

    private List<Object> list(Object value) {
        return EditorAuthoringCoercions.mutableList(value, unsupported);
    }

    private float number(Object v) {
        return number(v, unsupported);
    }

    private boolean bool(Object v) {
        return bool(v, unsupported);
    }

    private String nullableText(Object v) {
        return EditorAuthoringCoercions.optionalText(v, unsupported);
    }

    private String text(Object v) {
        return EditorAuthoringCoercions.requireText(v, unsupported);
    }
}
