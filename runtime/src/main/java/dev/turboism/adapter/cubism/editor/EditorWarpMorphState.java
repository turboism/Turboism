package dev.turboism.adapter.cubism.editor;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtMeshMorphSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpMorphSnapshot;
import java.util.*;
import javax.swing.SwingUtilities;

/** A separate neutral-Warp morph domain. Ordinary Warp and root-ArtMesh guards stay unchanged. */
final class EditorWarpMorphState {
    final Object source, parent, grid, forms, targets, targetSet, constraints;
    final int rows, columns;
    final boolean quad;
    final String sourceGuid, baseGuid;
    final List<Object> extensions, bindingRefs, constraintEntries, formRefs, targetRefs;
    final Set<String> boundParameterGuids, ordinaryGuids;
    final Map<String, Object> ordinaryFormRefs;
    final Map<String, Stored> stored;
    final Map<String, Parameter> parameters;
    final List<Key> keys;

    static void authorize(VerifiedMemberResolver r) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Warp morph requires EDT");
        if (!EditorReviewedGeneration.admits(r)
                || !r.authorizesFeature(
                        EditorArtMeshMorphSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtMeshMorphSelectorContract.CAPABILITY_ID,
                        EditorArtMeshMorphSelectorContract.REQUIRED_ALIASES)
                || !r.authorizesFeature(
                        EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                        EditorWarpAuthoringSelectorContract.WRITE_CAPABILITY_ID,
                        EditorObjectWriteSelectorContract.WARP_REQUIRED_ALIASES)) throw unsupported();
        for (String capability : EditorWarpAuthoringSelectorContract.CAPABILITY_IDS)
            if (!r.authorizesFeature(
                    EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                    capability,
                    EditorWarpAuthoringSelectorContract.READ_ALIASES)) throw unsupported();
        // These protection reads are already reviewed members of the same admitted generation.
        if (!r.authorizesFeature(
                EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-history.semantic-read",
                Set.of(
                        "cubism.editor-history.semantic.deformer-form.source",
                        "cubism.editor-model.deformer-form.opacity",
                        "cubism.editor-model.deformer-form.multiply-color",
                        "cubism.editor-model.deformer-form.screen-color"))) throw unsupported();
    }

    EditorWarpMorphState(VerifiedMemberResolver r, Object source, Object modelSource, Object model) {
        authorize(r);
        this.source = source;
        if (!Boolean.FALSE.equals(
                        call(r, "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy", source))
                || call(r, "cubism.editor-model.parameter-controllable-source.extended-morph-set", source) != null)
            throw unsupported();
        parent = call(r, "cubism.editor-model.parameter-controllable-source.target-deformer-source", source);
        extensions = list(call(r, "cubism.editor-model.parameter-controllable-source.extensions", source));
        sourceGuid = guid(r, call(r, "cubism.editor-model.deformer-source.guid", source));
        rows = integer(call(r, "cubism.editor-model.warp-source.row", source));
        columns = integer(call(r, "cubism.editor-model.warp-source.col", source));
        quad = bool(call(r, "cubism.editor-model.warp-source.quad-transform", source));
        long count = ((long) rows + 1) * ((long) columns + 1);
        if (rows < 1 || columns < 1 || count > 1_000_000) throw unsupported();
        grid = call(r, "cubism.editor-model.parameter-controllable.keyform-grid", source);
        bindingRefs = list(call(r, "cubism.editor-model.keyform-grid.bindings", grid));
        var defaultByBinding =
                EditorMorphGridSupport.defaultByBinding(r, bindingRefs, EditorWarpMorphState::unsupported);
        var boundParams = new HashSet<String>();
        for (Object binding : bindingRefs) {
            boundParams.add(guid(r, call(r, "cubism.editor-model.keyform-binding.parameter-guid", binding)));
        }
        boundParameterGuids = Set.copyOf(boundParams);
        forms = call(r, "cubism.editor-model.warp-source.keyforms", source);
        targetSet = call(r, "cubism.editor-model.parameter-controllable.morph-target-set", source);
        if (call(r, "cubism.editor-model.morph-target-set.owner", targetSet) != source) throw unsupported();
        targets = call(r, "cubism.editor-model.morph-target-set.morph-targets", targetSet);
        if (!Boolean.FALSE.equals(call(r, "cubism.editor-model.native-list.immutable", forms))
                || !Boolean.FALSE.equals(call(r, "cubism.editor-model.native-list.immutable", targets)))
            throw unsupported();
        constraints = call(r, "cubism.editor-model.morph-target-set.constraints", targetSet);
        constraintEntries = list(call(r, "cubism.editor-model.morph-constraints.entries", constraints));
        formRefs = list(forms);
        targetRefs = list(targets);
        if (formRefs.isEmpty() || formRefs.size() > 1_000_000 / count) throw unsupported();
        var formMap = new LinkedHashMap<String, Stored>();
        var ordinaryForms = new LinkedHashMap<String, Object>();
        String base = null;
        for (Object form : formRefs) {
            if (call(r, "cubism.editor-history.semantic.deformer-form.source", form) != source) throw unsupported();
            Object formGuidObj = call(r, "cubism.editor-history.semantic.form.guid", form);
            String id = formGuid(r, formGuidObj);
            Object raw = call(r, "cubism.editor-model.warp-form.positions", form);
            if (!(raw instanceof float[] values) || values.length != count * 2) throw unsupported();
            var points = new ArrayList<Point2>();
            for (int i = 0; i < values.length; i += 2) points.add(new Point2(values[i], values[i + 1]));
            var state = new Stored(
                    new WarpMorphSnapshot.Form(
                            id, points, number(call(r, "cubism.editor-model.deformer-form.opacity", form))),
                    color(r, call(r, "cubism.editor-model.deformer-form.multiply-color", form)),
                    color(r, call(r, "cubism.editor-model.deformer-form.screen-color", form)),
                    nullableText(call(r, "cubism.editor-model.form.name", form)),
                    nullableText(call(r, "cubism.editor-model.form.notes", form)));
            formMap.putIfAbsent(id, state);
            var cells = list(call(r, "cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, formGuidObj));
            if (!cells.isEmpty()) {
                ordinaryForms.putIfAbsent(id, form);
                if (bindingRefs.isEmpty()) {
                    if (base != null || cells.size() != 1) throw unsupported();
                    if (!EditorMorphGridSupport.isDefaultGridRow(
                            r, cells.get(0), defaultByBinding, EditorWarpMorphState::unsupported)) throw unsupported();
                    base = id;
                } else {
                    for (Object cell : cells) {
                        if (EditorMorphGridSupport.isDefaultGridRow(
                                r, cell, defaultByBinding, EditorWarpMorphState::unsupported)) {
                            if (base != null && !base.equals(id)) throw unsupported();
                            base = id;
                        }
                    }
                }
            }
        }
        if (base == null) throw unsupported();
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
            if (call(r, "cubism.editor-model.parameter-source.model-source", def) != modelSource) throw unsupported();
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
            if (ps.put(id, parameter) != null) throw unsupported();
        }
        parameters = Map.copyOf(ps);
        var ks = new ArrayList<Key>();
        for (Object target : targetRefs) {
            if (call(r, "cubism.editor-model.morph-target.owner", target) != source) throw unsupported();
            ks.add(new Key(
                    guid(r, call(r, "cubism.editor-model.morph-target.parameter-guid", target)),
                    number(call(r, "cubism.editor-model.morph-target.key-value", target)),
                    formGuid(r, call(r, "cubism.editor-model.morph-target.keyform-guid", target))));
        }
        keys = List.copyOf(ks);
    }

    Parameter parameter(String guid) {
        Parameter p = parameters.get(guid);
        if (p == null) throw new NoSuchElementException("morph parameter GUID does not exist");
        if (!p.morph
                || p.min >= p.max
                || p.def < p.min
                || p.def > p.max
                || p.epsilon < 0f
                || p.epsilon >= (p.max - p.min)
                || boundParameterGuids.contains(guid)) throw unsupported();
        return p;
    }

    void validate() {
        if (formRefs.size() != stored.size()) throw unsupported();
        var forms = new HashSet<String>(ordinaryGuids);
        var params = new HashMap<String, List<Float>>();
        for (Key key : keys) {
            Parameter p = parameter(key.parameterGuid);
            validateKey(key.value, p);
            var prior = params.computeIfAbsent(key.parameterGuid, ignored -> new ArrayList<>());
            if (prior.stream().anyMatch(v -> Math.abs(v - key.value) <= p.epsilon)
                    || !forms.add(key.formGuid)
                    || !stored.containsKey(key.formGuid)) throw unsupported();
            prior.add(key.value);
        }
        if (!forms.equals(stored.keySet())) throw unsupported();
    }

    WarpMorphSnapshot snapshot(DeformerId id) {
        validate();
        return new WarpMorphSnapshot(
                id,
                sourceGuid,
                stored.get(baseGuid).form,
                keys.stream()
                        .map(k -> new WarpMorphSnapshot.Key(k.parameterGuid, k.value, stored.get(k.formGuid).form))
                        .toList());
    }

    boolean protectedSame(EditorWarpMorphState other) {
        if (source != other.source
                || parent != other.parent
                || grid != other.grid
                || forms != other.forms
                || targets != other.targets
                || targetSet != other.targetSet
                || constraints != other.constraints
                || rows != other.rows
                || columns != other.columns
                || quad != other.quad
                || !sourceGuid.equals(other.sourceGuid)
                || !baseGuid.equals(other.baseGuid)
                || !ordinaryGuids.equals(other.ordinaryGuids)
                || !identities(extensions, other.extensions)
                || !identities(bindingRefs, other.bindingRefs)
                || !identities(constraintEntries, other.constraintEntries)
                || !parameters.equals(other.parameters)) return false;
        for (String oid : ordinaryGuids) {
            if (ordinaryFormRefs.get(oid) != other.ordinaryFormRefs.get(oid)
                    || !stored.get(oid).equals(other.stored.get(oid))) return false;
        }
        return true;
    }

    boolean sameValues(EditorWarpMorphState other) {
        return protectedSame(other) && stored.equals(other.stored) && keys.equals(other.keys);
    }

    boolean same(EditorWarpMorphState other) {
        return sameValues(other) && identities(formRefs, other.formRefs) && identities(targetRefs, other.targetRefs);
    }

    boolean created(
            EditorWarpMorphState other,
            String parameter,
            float key,
            List<Point2> points,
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
        Stored value = other.stored.get(added.formGuid), base = stored.get(baseGuid);
        return value.form.opacity() == opacity
                && value.form.controlPoints().equals(points)
                && value.multiply.equals(base.multiply)
                && value.screen.equals(base.screen);
    }

    static void validateKey(float key, Parameter p) {
        if (!Float.isFinite(key) || Math.abs(key - p.def) <= p.epsilon || key < p.min || key > p.max)
            throw new IllegalArgumentException("morph key outside range or too close to default value");
    }

    record Key(String parameterGuid, float value, String formGuid) {}

    record Stored(WarpMorphSnapshot.Form form, List<Float> multiply, List<Float> screen, String name, String notes) {}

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

    private static String guid(VerifiedMemberResolver r, Object value) {
        return text(call(r, "cubism.editor-model.guid.value", value));
    }

    private static String formGuid(VerifiedMemberResolver r, Object value) {
        return text(call(r, "cubism.editor-model.form-guid.value", value));
    }

    private static List<Float> color(VerifiedMemberResolver r, Object c) {
        return List.of(
                number(call(r, "cubism.editor-model.float-color.red", c)),
                number(call(r, "cubism.editor-model.float-color.green", c)),
                number(call(r, "cubism.editor-model.float-color.blue", c)),
                number(call(r, "cubism.editor-model.float-color.alpha", c)));
    }

    private static List<Object> list(Object value) {
        return EditorAuthoringCoercions.mutableList(value, EditorWarpMorphState::unsupported);
    }

    private static float number(Object v) {
        return EditorAuthoringCoercions.requireFiniteFloat(v, EditorWarpMorphState::unsupported);
    }

    private static int integer(Object v) {
        return EditorAuthoringCoercions.requireInt(v, EditorWarpMorphState::unsupported);
    }

    private static boolean bool(Object v) {
        return EditorAuthoringCoercions.requireBoolean(v, EditorWarpMorphState::unsupported);
    }

    private static String nullableText(Object v) {
        return EditorAuthoringCoercions.optionalText(v, EditorWarpMorphState::unsupported);
    }

    private static String text(Object v) {
        return EditorAuthoringCoercions.requireText(v, EditorWarpMorphState::unsupported);
    }

    static UnsupportedOperationException unsupported() {
        return new UnsupportedOperationException("unsupported neutral Warp opacity morph domain");
    }
}
