package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.EditorAuthoringGridReader.EmptyGridRowsPolicy;
import dev.turboism.adapter.cubism.editor.object.EditorAuthoringGridReader.Messages;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorGlueAuthoringReadSelectorContract;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Axis;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.GlueId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Stored Glue authoring observation, on the Editor thread. No evaluation or mutation selectors. */
public final class EditorGlueAuthoringReadAccess {
    private static final Messages MESSAGES =
            new Messages("Glue text is invalid", "Glue collection is invalid", "Glue numeric value is invalid");

    private final EditorAuthoringGridReader gridReader;

    /**
     * Creates a new editor glue authoring read access instance.
     *
     * @param resolver resolver
     */
    public EditorGlueAuthoringReadAccess(final VerifiedMemberResolver resolver) {
        this.gridReader = new EditorAuthoringGridReader(resolver, MESSAGES);
    }

    /**
     * Performs is authorized on the active editor adapter.
     *
     * @return is authorized result
     */
    public boolean isAuthorized() {
        return gridReader.isAuthorized(
                EditorGlueAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                EditorGlueAuthoringReadSelectorContract.CAPABILITY_IDS,
                EditorGlueAuthoringReadSelectorContract.REQUIRED_ALIASES);
    }

    /**
     * Performs read on the active editor adapter.
     *
     * @param id id
     * @param source source
     * @return read result
     */
    public GlueAuthoringSnapshot read(final GlueId id, final Object source) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(source, "source");
        EditorAuthoringGridReader.requireEditorThread("stored Glue reads require the Editor thread");
        if (!isAuthorized()) {
            throw unavailable();
        }
        final String sourceGuid =
                gridReader.guid(gridReader.invoke("cubism.editor-model.parameter-controllable-source.guid", source));
        final Object targetA = gridReader.invoke("cubism.editor-model.glue-source.target-art-mesh-a", source);
        final Object targetB = gridReader.invoke("cubism.editor-model.glue-source.target-art-mesh-b", source);
        if (targetA == null || targetB == null) {
            throw new IllegalStateException("Glue target ArtMesh is missing");
        }
        final String drawableAGuid =
                gridReader.guid(gridReader.invoke("cubism.editor-model.art-mesh-source.guid", targetA));
        final String drawableBGuid =
                gridReader.guid(gridReader.invoke("cubism.editor-model.art-mesh-source.guid", targetB));
        final List<Long> bindVertexUids =
                longArray(gridReader.invoke("cubism.editor-model.glue-source.bind-vertex-uids", source));
        final List<Float> weights = floatArray(gridReader.invoke("cubism.editor-model.glue-source.weights", source));
        final List<?> nativeForms =
                gridReader.list(gridReader.invoke("cubism.editor-model.glue-source.keyforms", source));
        if (nativeForms.size() > GlueAuthoringSnapshot.MAX_FORMS) {
            throw new IllegalArgumentException("Glue stored form budget exceeded");
        }
        final var parsedGrid = gridReader.readGrid(source, Axis::new, "duplicate Glue grid binding");
        final var formsAndCells = gridReader.readFormsAndCells(
                parsedGrid,
                nativeForms,
                EmptyGridRowsPolicy.SKIP,
                Axis::parameterGuid,
                (formGuid, form) -> new Form(
                        formGuid,
                        gridReader.number(gridReader.invoke("cubism.editor-model.glue-form.intensity", form))),
                Coordinate::new,
                Cell::new,
                "foreign Glue grid binding");
        return new GlueAuthoringSnapshot(
                id,
                sourceGuid,
                drawableAGuid,
                drawableBGuid,
                bindVertexUids,
                weights,
                parsedGrid.axes(),
                formsAndCells.cells(),
                formsAndCells.forms());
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

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException("Stored Glue authoring reads require exact verified host evidence.");
    }
}
