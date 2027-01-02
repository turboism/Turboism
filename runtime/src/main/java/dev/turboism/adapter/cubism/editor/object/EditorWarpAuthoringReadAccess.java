package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.EditorAuthoringGridReader.EmptyGridRowsPolicy;
import dev.turboism.adapter.cubism.editor.object.EditorAuthoringGridReader.Messages;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot.Axis;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot.Form;
import java.util.ArrayList;
import java.util.List;

/** Stored Warp observation, on the Editor thread. No evaluation or mutation selectors. */
public final class EditorWarpAuthoringReadAccess {
    private static final Messages MESSAGES = new Messages(
            "missing Warp identity", "Warp collection is not a list", "Warp coordinate is not a finite float");

    private final EditorAuthoringGridReader gridReader;

    /**
     * Creates a new editor warp authoring read access instance.
     *
     * @param resolver resolver
     */
    public EditorWarpAuthoringReadAccess(final VerifiedMemberResolver resolver) {
        this.gridReader = new EditorAuthoringGridReader(resolver, MESSAGES);
    }

    /**
     * Performs read on the active editor adapter.
     *
     * @param id id
     * @param source source
     * @return read result
     */
    public WarpAuthoringSnapshot read(final DeformerId id, final Object source) {
        EditorAuthoringGridReader.requireEditorThread("stored Warp reads require Editor thread");
        gridReader.requireAuthorized(
                EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                EditorWarpAuthoringSelectorContract.CAPABILITY_IDS,
                EditorWarpAuthoringSelectorContract.READ_ALIASES,
                EditorWarpAuthoringReadAccess::unavailable);
        final String sourceGuid =
                gridReader.guid(gridReader.invoke("cubism.editor-model.deformer-source.guid", source));
        final int rows = EditorAuthoringCoercions.requireInt(
                gridReader.invoke("cubism.editor-model.warp-source.row", source),
                () -> new IllegalStateException("Warp grid size is not an int"));
        final int columns = EditorAuthoringCoercions.requireInt(
                gridReader.invoke("cubism.editor-model.warp-source.col", source),
                () -> new IllegalStateException("Warp grid size is not an int"));
        final boolean quad = EditorAuthoringCoercions.requireBoolean(
                gridReader.invoke("cubism.editor-model.warp-source.quad-transform", source),
                () -> new IllegalStateException("invalid Warp quad flag"));
        final long count = ((long) rows + 1) * ((long) columns + 1);
        final List<?> nativeForms =
                gridReader.list(gridReader.invoke("cubism.editor-model.warp-source.keyforms", source));
        if (rows < 1
                || columns < 1
                || count > WarpAuthoringSnapshot.MAX_CONTROL_SAMPLES
                || nativeForms.size() > WarpAuthoringSnapshot.MAX_CONTROL_SAMPLES / count) {
            throw new IllegalArgumentException("Warp stored control sample budget exceeded");
        }
        final var parsedGrid = gridReader.readGrid(source, Axis::new, "duplicate Warp grid binding");
        final boolean opacityReadable = gridReader.isOpacityReadable(
                EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID, "cubism.editor-model.deformer-form.opacity");
        final boolean colorReadable = gridReader.isColorReadable(
                EditorWarpAuthoringSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.deformer-form.multiply-color",
                "cubism.editor-model.deformer-form.screen-color");
        // Exclude morph-only forms that have no ordinary keyform-grid membership.
        final var formsAndCells = gridReader.readFormsAndCells(
                parsedGrid,
                nativeForms,
                EmptyGridRowsPolicy.SKIP,
                Axis::parameterGuid,
                (formGuid, form) -> new Form(
                        formGuid,
                        points(gridReader.invoke("cubism.editor-model.warp-form.positions", form), count),
                        gridReader.readOptionalOpacity(
                                opacityReadable, "cubism.editor-model.deformer-form.opacity", form),
                        gridReader.readOptionalColor(
                                colorReadable, "cubism.editor-model.deformer-form.multiply-color", form),
                        gridReader.readOptionalColor(
                                colorReadable, "cubism.editor-model.deformer-form.screen-color", form)),
                Coordinate::new,
                Cell::new,
                "foreign Warp grid binding");
        return new WarpAuthoringSnapshot(
                id, sourceGuid, rows, columns, quad, parsedGrid.axes(), formsAndCells.cells(), formsAndCells.forms());
    }

    private static List<Point2> points(final Object raw, final long count) {
        if (!(raw instanceof float[] array) || array.length != count * 2) {
            throw new IllegalStateException("wrong Warp control size");
        }
        final var result = new ArrayList<Point2>(array.length / 2);
        for (int i = 0; i < array.length; i += 2) {
            result.add(new Point2(array[i], array[i + 1]));
        }
        return List.copyOf(result);
    }

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException("verified stored Warp reads are unavailable");
    }
}
