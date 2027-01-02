package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.EditorAuthoringGridReader.EmptyGridRowsPolicy;
import dev.turboism.adapter.cubism.editor.object.EditorAuthoringGridReader.Messages;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorRotationAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot.Axis;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.List;

/** Stored Rotation observation, on the Editor thread. No evaluation or mutation selectors. */
public final class EditorRotationAuthoringReadAccess {
    private static final Messages MESSAGES = new Messages(
            "missing Rotation identity",
            "Rotation collection is not a list",
            "Rotation coordinate is not a finite float");

    private final EditorAuthoringGridReader gridReader;

    /**
     * Creates a new editor rotation authoring read access instance.
     *
     * @param resolver resolver
     */
    public EditorRotationAuthoringReadAccess(final VerifiedMemberResolver resolver) {
        this.gridReader = new EditorAuthoringGridReader(resolver, MESSAGES);
    }

    /**
     * Performs read on the active editor adapter.
     *
     * @param id id
     * @param source source
     * @return read result
     */
    public RotationAuthoringSnapshot read(final DeformerId id, final Object source) {
        EditorAuthoringGridReader.requireEditorThread("stored Rotation reads require Editor thread");
        gridReader.requireAuthorized(
                EditorRotationAuthoringSelectorContract.ADAPTER_SLICE_ID,
                EditorRotationAuthoringSelectorContract.CAPABILITY_IDS,
                EditorRotationAuthoringSelectorContract.READ_ALIASES,
                EditorRotationAuthoringReadAccess::unavailable);
        final String sourceGuid =
                gridReader.guid(gridReader.invoke("cubism.editor-model.deformer-source.guid", source));
        final float baseAngle =
                gridReader.number(gridReader.invoke("cubism.editor-model.rotation-source.base-angle", source));
        final List<?> nativeForms =
                gridReader.list(gridReader.invoke("cubism.editor-model.rotation-source.keyforms", source));
        if (nativeForms.size() > RotationAuthoringSnapshot.MAX_FORMS) {
            throw new IllegalArgumentException("Rotation stored form budget exceeded");
        }
        final var parsedGrid = gridReader.readGrid(source, Axis::new, "duplicate Rotation grid binding");
        final boolean opacityReadable = gridReader.isOpacityReadable(
                EditorRotationAuthoringSelectorContract.ADAPTER_SLICE_ID, "cubism.editor-model.deformer-form.opacity");
        final boolean colorReadable = gridReader.isColorReadable(
                EditorRotationAuthoringSelectorContract.ADAPTER_SLICE_ID,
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
                        value(form),
                        gridReader.readOptionalOpacity(
                                opacityReadable, "cubism.editor-model.deformer-form.opacity", form),
                        gridReader.readOptionalColor(
                                colorReadable, "cubism.editor-model.deformer-form.multiply-color", form),
                        gridReader.readOptionalColor(
                                colorReadable, "cubism.editor-model.deformer-form.screen-color", form)),
                Coordinate::new,
                Cell::new,
                "foreign Rotation grid binding");
        return new RotationAuthoringSnapshot(
                id, sourceGuid, baseAngle, parsedGrid.axes(), formsAndCells.cells(), formsAndCells.forms());
    }

    private RotationDeformerForm value(final Object form) {
        return new RotationDeformerForm(
                gridReader.number(gridReader.invoke("cubism.editor-model.rotation-form.angle", form)),
                gridReader.number(gridReader.invoke("cubism.editor-model.rotation-form.origin-x", form)),
                gridReader.number(gridReader.invoke("cubism.editor-model.rotation-form.origin-y", form)),
                gridReader.number(gridReader.invoke("cubism.editor-model.rotation-form.scale", form)),
                flag(gridReader.invoke("cubism.editor-model.rotation-form.reflect-x", form)),
                flag(gridReader.invoke("cubism.editor-model.rotation-form.reflect-y", form)));
    }

    private static boolean flag(final Object raw) {
        return EditorAuthoringCoercions.requireBoolean(
                raw, () -> new IllegalStateException("Rotation reflection is not a boolean"));
    }

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException("verified stored Rotation reads are unavailable");
    }
}
