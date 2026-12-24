package dev.turboism.adapter.cubism.editor;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorGlueAuthoringReadSelectorContract;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Axis;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.GlueId;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import javax.swing.SwingUtilities;

/** Stored Glue authoring observation, on the Editor thread. No evaluation or mutation selectors. */
final class EditorGlueAuthoringReadAccess {

    private final VerifiedMemberResolver resolver;

    EditorGlueAuthoringReadAccess(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    boolean isAuthorized() {
        if (!EditorReviewedGeneration.admits(resolver)) {
            return false;
        }
        for (String capability : EditorGlueAuthoringReadSelectorContract.CAPABILITY_IDS) {
            if (!resolver.authorizesFeature(
                    EditorGlueAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                    capability,
                    EditorGlueAuthoringReadSelectorContract.REQUIRED_ALIASES)) {
                return false;
            }
        }
        return true;
    }

    GlueAuthoringSnapshot read(final GlueId id, final Object source) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(source, "source");
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("stored Glue reads require the Editor thread");
        }
        if (!isAuthorized()) {
            throw unavailable();
        }
        final String sourceGuid =
                guid(resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", source));
        final Object targetA = resolver.invoke("cubism.editor-model.glue-source.target-art-mesh-a", source);
        final Object targetB = resolver.invoke("cubism.editor-model.glue-source.target-art-mesh-b", source);
        if (targetA == null || targetB == null) {
            throw new IllegalStateException("Glue target ArtMesh is missing");
        }
        final String drawableAGuid = guid(resolver.invoke("cubism.editor-model.art-mesh-source.guid", targetA));
        final String drawableBGuid = guid(resolver.invoke("cubism.editor-model.art-mesh-source.guid", targetB));
        final List<Long> bindVertexUids =
                longArray(resolver.invoke("cubism.editor-model.glue-source.bind-vertex-uids", source));
        final List<Float> weights = floatArray(resolver.invoke("cubism.editor-model.glue-source.weights", source));
        final List<?> nativeForms = list(resolver.invoke("cubism.editor-model.glue-source.keyforms", source));
        if (nativeForms.size() > GlueAuthoringSnapshot.MAX_FORMS) {
            throw new IllegalArgumentException("Glue stored form budget exceeded");
        }
        final Object grid = resolver.invoke("cubism.editor-model.parameter-controllable.keyform-grid", source);
        final var axes = new ArrayList<Axis>();
        final var byBinding = new IdentityHashMap<Object, Axis>();
        for (Object binding : list(resolver.invoke("cubism.editor-model.keyform-grid.bindings", grid))) {
            final Object parameter =
                    resolver.invoke("cubism.editor-history.semantic.keyform-binding.parameter", binding);
            final var keys = new ArrayList<Float>();
            for (Object key : list(resolver.invoke("cubism.editor-model.keyform-binding.keys", binding))) {
                keys.add(number(key));
            }
            final Axis axis = new Axis(
                    guid(resolver.invoke("cubism.editor-model.keyform-binding.parameter-guid", binding)),
                    new ParameterId(text(resolver.invoke(
                            "cubism.editor-model.id.value",
                            resolver.invoke("cubism.editor-model.keyform-binding.parameter-id", binding)))),
                    number(resolver.invoke("cubism.editor-model.parameter-source.minimum", parameter)),
                    number(resolver.invoke("cubism.editor-model.parameter-source.default", parameter)),
                    number(resolver.invoke("cubism.editor-model.parameter-source.maximum", parameter)),
                    keys);
            axes.add(axis);
            if (byBinding.put(binding, axis) != null) {
                throw new IllegalStateException("duplicate Glue grid binding");
            }
        }
        final var forms = new ArrayList<Form>();
        final var cells = new ArrayList<Cell>();
        for (Object form : nativeForms) {
            final Object nativeGuid = resolver.invoke("cubism.editor-history.semantic.form.guid", form);
            final List<?> gridRows = list(
                    resolver.invoke("cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, nativeGuid));
            if (gridRows.isEmpty()) continue;
            final String formGuid = formGuid(nativeGuid);
            forms.add(new Form(formGuid, number(resolver.invoke("cubism.editor-model.glue-form.intensity", form))));
            for (Object row : gridRows) {
                final Object access = resolver.invoke("cubism.editor-history.semantic.keyform-on-grid.access-key", row);
                final var coordinates = new ArrayList<Coordinate>();
                for (Object coordinate : list(
                        resolver.invoke("cubism.editor-history.semantic.keyform-access-key.coordinates", access))) {
                    final Object binding =
                            resolver.invoke("cubism.editor-history.semantic.key-on-parameter.binding", coordinate);
                    final Axis axis = byBinding.get(binding);
                    if (axis == null) {
                        throw new IllegalStateException("foreign Glue grid binding");
                    }
                    coordinates.add(new Coordinate(
                            axis.parameterGuid(),
                            number(resolver.invoke(
                                    "cubism.editor-history.semantic.key-on-parameter.value", coordinate))));
                }
                cells.add(new Cell(formGuid, coordinates));
            }
        }
        return new GlueAuthoringSnapshot(
                id, sourceGuid, drawableAGuid, drawableBGuid, bindVertexUids, weights, axes, cells, forms);
    }

    private String guid(final Object raw) {
        return text(resolver.invoke("cubism.editor-model.guid.value", raw));
    }

    private String formGuid(final Object raw) {
        return text(resolver.invoke("cubism.editor-model.form-guid.value", raw));
    }

    private static List<Long> longArray(final Object raw) {
        if (!(raw instanceof long[] values)) {
            throw new IllegalStateException("Glue bindVertexUids is not a long[]");
        }
        final var result = new ArrayList<Long>(values.length);
        for (long value : values) {
            result.add(value);
        }
        return result;
    }

    private static List<Float> floatArray(final Object raw) {
        if (!(raw instanceof float[] values)) {
            throw new IllegalStateException("Glue weights is not a float[]");
        }
        final var result = new ArrayList<Float>(values.length);
        for (float value : values) {
            if (!Float.isFinite(value)) {
                throw new IllegalStateException("Glue weight is nonfinite");
            }
            result.add(value);
        }
        return result;
    }

    private static float number(final Object raw) {
        return EditorAuthoringCoercions.requireFiniteFloat(
                raw, () -> new IllegalStateException("Glue numeric value is invalid"));
    }

    private static String text(final Object raw) {
        return EditorAuthoringCoercions.requireText(raw, () -> new IllegalStateException("Glue text is invalid"));
    }

    private static List<?> list(final Object raw) {
        return EditorAuthoringCoercions.copyList(raw, () -> new IllegalStateException("Glue collection is invalid"));
    }

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException("Stored Glue authoring reads require exact verified host evidence.");
    }
}
