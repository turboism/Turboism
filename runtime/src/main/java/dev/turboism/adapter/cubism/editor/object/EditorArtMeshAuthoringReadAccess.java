package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.EditorAuthoringGridReader.EmptyGridRowsPolicy;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtMeshAuthoringReadSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Axis;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.MorphKey;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Read-only decoder. Caller must validate the object and read on the same Editor thread. */
public final class EditorArtMeshAuthoringReadAccess {
    private final EditorAuthoringGridReader gridReader;

    /**
     * Creates a new editor art mesh authoring read access instance.
     *
     * @param resolver resolver
     */
    public EditorArtMeshAuthoringReadAccess(final VerifiedMemberResolver resolver) {
        this.gridReader = new EditorAuthoringGridReader(resolver);
    }

    /**
     * Performs read on the active editor adapter.
     *
     * @param id id
     * @param source source
     * @return read result
     */
    public ArtMeshAuthoringSnapshot read(final ArtMeshId id, final Object source) {
        EditorAuthoringGridReader.requireEditorThread("stored authoring reads require the Editor thread");
        gridReader.requireAuthorized(
                EditorArtMeshAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                EditorArtMeshAuthoringReadSelectorContract.CAPABILITY_IDS,
                EditorArtMeshAuthoringReadSelectorContract.REQUIRED_ALIASES,
                EditorArtMeshAuthoringReadAccess::unavailable);
        final String sourceGuid =
                gridReader.guid(gridReader.invoke("cubism.editor-model.art-mesh-source.guid", source));
        final var sourcePositions = points(gridReader.invoke("cubism.editor-model.art-mesh-source.positions", source));
        final var sourceUvs = points(gridReader.invoke("cubism.editor-model.art-mesh-source.uvs", source));
        final var sourceIndices = indices(gridReader.invoke("cubism.editor-model.art-mesh-source.indices", source));
        final ArtMeshGeometry geometry;
        try {
            geometry = new ArtMeshGeometry(sourcePositions, sourceUvs, sourceIndices);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(
                    "Invalid source geometry for " + id.value()
                            + ": vertices=" + sourcePositions.size() + ", uvs=" + sourceUvs.size()
                            + ", indexCount=" + sourceIndices.size()
                            + ", indexMin="
                            + sourceIndices.stream()
                                    .mapToInt(Integer::intValue)
                                    .min()
                                    .orElse(-1)
                            + ", indexMax="
                            + sourceIndices.stream()
                                    .mapToInt(Integer::intValue)
                                    .max()
                                    .orElse(-1)
                            + "; " + invalid.getMessage(),
                    invalid);
        }
        final var parsedGrid = gridReader.readGrid(source, Axis::new, "duplicate native grid binding");
        // Opacity and colors are additive observations: older verified resolvers may still expose
        // all geometry selectors without these properties. Never substitute evaluated values.
        final boolean opacityReadable = gridReader.isOpacityReadable(
                EditorArtMeshAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.drawable-form.opacity");
        final boolean colorReadable = gridReader.isColorReadable(
                EditorArtMeshAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.drawable-form.multiply-color",
                "cubism.editor-model.drawable-form.screen-color");
        final var nativeForms =
                gridReader.list(gridReader.invoke("cubism.editor-model.art-mesh-source.keyforms", source));
        final var formsAndCells = gridReader.readFormsAndCells(
                parsedGrid,
                nativeForms,
                EmptyGridRowsPolicy.RETAIN,
                Axis::parameterGuid,
                (formGuid, form) -> {
                    final int drawOrder = EditorAuthoringCoercions.requireInt(
                            gridReader.invoke("cubism.editor-model.drawable-form.draw-order", form),
                            () -> new IllegalStateException("stored draw order is not an int"));
                    return new Form(
                            formGuid,
                            points(gridReader.invoke("cubism.editor-model.art-mesh-form.positions", form)),
                            drawOrder,
                            gridReader.readOptionalOpacity(
                                    opacityReadable, "cubism.editor-model.drawable-form.opacity", form),
                            gridReader.readOptionalColor(
                                    colorReadable, "cubism.editor-model.drawable-form.multiply-color", form),
                            gridReader.readOptionalColor(
                                    colorReadable, "cubism.editor-model.drawable-form.screen-color", form));
                },
                Coordinate::new,
                Cell::new,
                "cell refers to a foreign grid binding");
        final List<MorphKey> morphKeys = gridReader.readMorphKeys(source, MorphKey::new);
        return new ArtMeshAuthoringSnapshot(
                id, sourceGuid, geometry, parsedGrid.axes(), formsAndCells.cells(), formsAndCells.forms(), morphKeys);
    }

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException("verified stored ArtMesh authoring reads are unavailable");
    }

    private static List<Point2> points(final Object value) {
        if (!(value instanceof float[] array) || array.length % 2 != 0) {
            throw new IllegalStateException("stored positions are not coordinate pairs");
        }
        final var points = new ArrayList<Point2>(array.length / 2);
        for (int i = 0; i < array.length; i += 2) points.add(new Point2(array[i], array[i + 1]));
        return List.copyOf(points);
    }

    private static List<Integer> indices(final Object value) {
        if (!(value instanceof int[] array)) throw new IllegalStateException("stored indices are not ints");
        return Arrays.stream(array).boxed().toList();
    }
}
