package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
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
        F parse(GeneratedEditorWarpCallSites sites, Object form, String id, M metadata);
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

    private record Captured<F>(
            Object parent,
            Object grid,
            Object forms,
            Object targets,
            Object targetSet,
            Object constraints,
            String sourceGuid,
            String baseGuid,
            List<Object> extensions,
            List<Object> bindingRefs,
            List<Object> constraintEntries,
            List<Object> formRefs,
            List<Object> targetRefs,
            Set<String> boundParameterGuids,
            Set<String> ordinaryGuids,
            Map<String, Object> ordinaryFormRefs,
            Map<String, Stored<F>> stored,
            Map<String, Parameter> parameters,
            List<Key> keys,
            EditorExtendedMorphSnapshot extendedMorphSnapshot,
            Object deformerMetadata) {}

    <M> EditorDeformerMorphState(
            VerifiedMemberResolver r,
            Object source,
            Object modelSource,
            Object model,
            Contract contract,
            BiFunction<GeneratedEditorWarpCallSites, Object, M> readMetadata,
            ToLongFunction<M> formUnitCount,
            FormParser<F, M> parseForm) {
        authorize(r, contract);
        this.unsupported = contract.unsupported();
        this.source = source;
        final Captured<F> captured = EditorDeformerEvaluationSupport.withWarpSites(r, sites -> {
            if (!Boolean.FALSE.equals(call(sites.parameterControllableSourceLockedInHierarchy(), source)))
                throw failUnsupported();
            final Object extendedMorphSet = call(sites.parameterControllableSourceExtendedMorphSet(), source);
            if (extendedMorphSet != null && !ExtendedInterpolationSync.isSupported(r, source)) throw failUnsupported();
            final EditorExtendedMorphSnapshot extSnapshot =
                    EditorExtendedMorphSnapshot.capture(r, source, extendedMorphSet);
            final Object parentVal = call(sites.parameterControllableSourceTargetDeformerSource(), source);
            final List<Object> extensionsVal = list(call(sites.parameterControllableSourceExtensions(), source));
            final String sourceGuidVal = guid(sites, call(sites.deformerSourceGuid(), source));
            final M metadata = readMetadata.apply(sites, source);
            final Object gridVal = call(sites.parameterControllableKeyformGrid(), source);
            final List<Object> bindingRefsVal = list(call(sites.keyformGridBindings(), gridVal));
            var defaultByBinding = EditorMorphGridSupport.defaultByBinding(r, bindingRefsVal, unsupported);
            var boundParams = new HashSet<String>();
            for (Object binding : bindingRefsVal) {
                boundParams.add(guid(sites, call(sites.keyformBindingParameterGuid(), binding)));
            }
            final Set<String> boundParameterGuidsVal = Set.copyOf(boundParams);
            final Object formsVal =
                    switch (contract.keyformsAlias()) {
                        case "cubism.editor-model.warp-source.keyforms" -> call(sites.warpSourceKeyforms(), source);
                        case "cubism.editor-model.rotation-source.keyforms" ->
                            call(sites.rotationSourceKeyforms(), source);
                        default ->
                            throw new IllegalArgumentException(
                                    "Unsupported keyforms alias: " + contract.keyformsAlias());
                    };
            final Object targetSetVal = call(sites.parameterControllableMorphTargetSet(), source);
            if (call(sites.morphTargetSetOwner(), targetSetVal) != source) throw failUnsupported();
            final Object targetsVal = call(sites.morphTargetSetMorphTargets(), targetSetVal);
            if (!Boolean.FALSE.equals(call(sites.nativeListImmutable(), formsVal))
                    || !Boolean.FALSE.equals(call(sites.nativeListImmutable(), targetsVal))) throw failUnsupported();
            final Object constraintsVal = call(sites.morphTargetSetConstraints(), targetSetVal);
            final List<Object> constraintEntriesVal = list(call(sites.morphConstraintsEntries(), constraintsVal));
            final List<Object> formRefsVal = list(formsVal);
            final List<Object> targetRefsVal = list(targetsVal);
            long unitCount = formUnitCount.applyAsLong(metadata);
            if (formRefsVal.isEmpty() || formRefsVal.size() > 1_000_000 / unitCount) throw failUnsupported();
            var formMap = new LinkedHashMap<String, Stored<F>>();
            var ordinaryForms = new LinkedHashMap<String, Object>();
            String base = null;
            for (Object form : formRefsVal) {
                if (call(sites.deformerFormSource(), form) != source) throw failUnsupported();
                Object formGuidObj = call(sites.formGuid(), form);
                String id = formGuid(sites, formGuidObj);
                F parsed = parseForm.parse(sites, form, id, metadata);
                var state = new Stored<>(
                        parsed,
                        color(sites, call(sites.deformerFormMultiplyColor(), form)),
                        color(sites, call(sites.deformerFormScreenColor(), form)),
                        nullableText(call(sites.formName(), form)),
                        nullableText(call(sites.formNotes(), form)));
                formMap.putIfAbsent(id, state);
                var cells = list(call(sites.keyformGridFormsForGuid(), gridVal, formGuidObj));
                if (!cells.isEmpty()) {
                    ordinaryForms.putIfAbsent(id, form);
                    if (bindingRefsVal.isEmpty()) {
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
            var ps = new LinkedHashMap<String, Parameter>();
            for (Object p : list(call(sites.parameterSetParameters(), call(sites.modelParameterSet(), model)))) {
                Object def = call(sites.parameterSource(), p);
                if (call(sites.parameterSourceModelSource(), def) != modelSource) throw failUnsupported();
                String id = guid(sites, call(sites.parameterSourceGuid(), def));
                var parameter = new Parameter(
                        def,
                        text(call(sites.idValue(), call(sites.parameterSourceId(), def))),
                        nullableText(call(sites.parameterSourceName(), def)),
                        bool(call(sites.parameterSourceMorphTarget(), def)),
                        bool(call(sites.parameterSourceRepeat(), def)),
                        number(call(sites.parameterSourceMinimum(), def)),
                        number(call(sites.parameterSourceDefault(), def)),
                        number(call(sites.parameterSourceMaximum(), def)),
                        number(call(sites.parameterSourceSnapEpsilon(), def)),
                        number(call(sites.parameterValue(), p)));
                if (ps.put(id, parameter) != null) throw failUnsupported();
            }
            var ks = new ArrayList<Key>();
            for (Object target : targetRefsVal) {
                if (call(sites.morphTargetOwner(), target) != source) throw failUnsupported();
                ks.add(new Key(
                        guid(sites, call(sites.morphTargetParameterGuid(), target)),
                        number(call(sites.morphTargetKeyValue(), target)),
                        formGuid(sites, call(sites.morphTargetKeyformGuid(), target))));
            }
            return new Captured<>(
                    parentVal,
                    gridVal,
                    formsVal,
                    targetsVal,
                    targetSetVal,
                    constraintsVal,
                    sourceGuidVal,
                    base,
                    extensionsVal,
                    bindingRefsVal,
                    constraintEntriesVal,
                    formRefsVal,
                    targetRefsVal,
                    boundParameterGuidsVal,
                    Set.copyOf(ordinaryForms.keySet()),
                    Map.copyOf(ordinaryForms),
                    Map.copyOf(formMap),
                    Map.copyOf(ps),
                    List.copyOf(ks),
                    extSnapshot,
                    metadata);
        });
        this.parent = captured.parent();
        this.grid = captured.grid();
        this.forms = captured.forms();
        this.targets = captured.targets();
        this.targetSet = captured.targetSet();
        this.constraints = captured.constraints();
        this.sourceGuid = captured.sourceGuid();
        this.baseGuid = captured.baseGuid();
        this.extensions = captured.extensions();
        this.bindingRefs = captured.bindingRefs();
        this.constraintEntries = captured.constraintEntries();
        this.formRefs = captured.formRefs();
        this.targetRefs = captured.targetRefs();
        this.boundParameterGuids = captured.boundParameterGuids();
        this.ordinaryGuids = captured.ordinaryGuids();
        this.ordinaryFormRefs = captured.ordinaryFormRefs();
        this.stored = captured.stored();
        this.parameters = captured.parameters();
        this.keys = captured.keys();
        this.extendedMorphSnapshot = captured.extendedMorphSnapshot();
        this.deformerMetadata = captured.deformerMetadata();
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

    static Object call(VerifiedMethodCallSite site, Object owner, Object... args) {
        return site.invoke(Objects.requireNonNull(owner, "owner"), args);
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

    private String guid(GeneratedEditorWarpCallSites sites, Object value) {
        return text(call(sites.guidValue(), value));
    }

    private String formGuid(GeneratedEditorWarpCallSites sites, Object value) {
        return text(call(sites.formGuidValue(), value));
    }

    private List<Float> color(GeneratedEditorWarpCallSites sites, Object c) {
        return List.of(
                number(call(sites.floatColorRed(), c)),
                number(call(sites.floatColorGreen(), c)),
                number(call(sites.floatColorBlue(), c)),
                number(call(sites.floatColorAlpha(), c)));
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
