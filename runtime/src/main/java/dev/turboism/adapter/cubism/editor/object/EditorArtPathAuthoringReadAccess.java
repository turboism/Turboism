package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.EditorAuthoringGridReader.EmptyGridRowsPolicy;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringReadSelectorContract;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Axis;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot.MorphKey;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Read-only decoder for stored Cubism 5.0+ ArtPath authoring snapshots. Caller must validate on the Editor thread. */
public final class EditorArtPathAuthoringReadAccess {
    private final VerifiedMemberResolver resolver;
    private final EditorObjectCallSites callSites;
    private final EditorAuthoringGridReader gridReader;

    /**
     * Creates a new editor art path authoring read access instance.
     *
     * @param resolver resolver
     */
    public EditorArtPathAuthoringReadAccess(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.callSites = EditorObjectCallSites.open(this.resolver);
        this.gridReader = new EditorAuthoringGridReader(this.resolver);
    }

    /**
     * Performs read on the active editor adapter.
     *
     * @param id id
     * @param source source
     * @return read result
     */
    public ArtPathAuthoringSnapshot read(final ArtPathId id, final Object source) {
        EditorAuthoringGridReader.requireEditorThread("stored authoring reads require the Editor thread");
        gridReader.requireAuthorized(
                EditorArtPathAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                EditorArtPathAuthoringReadSelectorContract.CAPABILITY_IDS,
                EditorArtPathAuthoringReadSelectorContract.REQUIRED_ALIASES,
                EditorArtPathAuthoringReadAccess::unavailable);
        final String sourceGuid =
                gridReader.guid(gridReader.invoke("cubism.editor-model.art-mesh-source.guid", source));
        final boolean closed =
                Boolean.TRUE.equals(gridReader.invoke("cubism.editor-model.art-path-source.closed", source));
        final Optional<String> brushGuid = optionalGuid(callSites.invoke(
                "cubism.editor-model.art-path-source.brush-guid", Objects.requireNonNull(source, "source")));
        final Optional<String> curveType =
                optionalEnumName(callSites.invoke("cubism.editor-model.art-path-source.line-algorithm", source));

        final var parsedGrid = gridReader.readGrid(source, Axis::new, "duplicate native grid binding");
        final boolean opacityReadable = gridReader.isOpacityReadable(
                EditorArtPathAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.drawable-form.opacity");
        final boolean colorReadable = gridReader.isColorReadable(
                EditorArtPathAuthoringReadSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.drawable-form.multiply-color",
                "cubism.editor-model.drawable-form.screen-color");
        final var nativeForms =
                gridReader.list(gridReader.invoke("cubism.editor-model.art-path-source.keyforms", source));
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
                            controlPoints(form),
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

        return new ArtPathAuthoringSnapshot(
                id,
                sourceGuid,
                closed,
                brushGuid,
                curveType,
                parsedGrid.axes(),
                formsAndCells.cells(),
                formsAndCells.forms(),
                morphKeys);
    }

    private List<ArtPathPoint> controlPoints(final Object form) {
        final List<?> rawPoints =
                gridReader.list(gridReader.invoke("cubism.editor-model.art-path-form.positions", form));
        final var result = new ArrayList<ArtPathPoint>(rawPoints.size());
        for (final Object point : rawPoints) {
            if (!callSites.isInstance("cubism.editor-model.art-path-point.class", point)) {
                throw new IllegalStateException("stored ArtPath control point type is invalid");
            }
            final Object rawPointId = callSites.invoke("cubism.editor-model.art-path-point.id", point);
            final Optional<String> pointId = (rawPointId instanceof String value && !value.isBlank())
                    ? Optional.of(value.trim())
                    : Optional.empty();
            final Object curvePos = gridReader.invoke("cubism.editor-model.art-path-point.curve-position", point);
            final Object vec = gridReader.invoke("cubism.editor-model.spline-curve-point.point", curvePos);
            final float x = gridReader.number(gridReader.invoke("cubism.editor-model.vector.x", vec));
            final float y = gridReader.number(gridReader.invoke("cubism.editor-model.vector.y", vec));
            final float width = gridReader.number(gridReader.invoke("cubism.editor-model.art-path-point.width", point));
            final float opacity =
                    gridReader.number(gridReader.invoke("cubism.editor-model.art-path-point.opacity", point));
            final Color color =
                    gridReader.readColor(gridReader.invoke("cubism.editor-model.art-path-point.color", point));
            final boolean corner =
                    Boolean.TRUE.equals(gridReader.invoke("cubism.editor-model.art-path-point.corner", point));
            result.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return List.copyOf(result);
    }

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException("verified stored ArtPath authoring reads are unavailable");
    }

    private Optional<String> optionalGuid(final Object value) {
        if (value == null) {
            return Optional.empty();
        }
        final Object raw = callSites.invoke("cubism.editor-model.guid.value", value);
        if (!(raw instanceof String text) || text.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(text);
    }

    private static Optional<String> optionalEnumName(final Object value) {
        if (value == null) {
            return Optional.empty();
        }
        final String name = value instanceof Enum<?> enumValue ? enumValue.name() : value.toString();
        return name == null || name.isBlank() ? Optional.empty() : Optional.of(name);
    }
}
