package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.EditorAuthoringGridReader.EmptyGridRowsPolicy;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPartKeyformSelectorContract;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Axis;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Cell;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Coordinate;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.Form;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot.MorphKey;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Read-only decoder for stored Cubism 5.3+ offscreen Part authoring snapshots. */
public final class EditorPartAuthoringReadAccess {

    private final VerifiedMemberResolver resolver;
    private final EditorObjectCallSites callSites;
    private final EditorAuthoringGridReader gridReader;

    /**
     * Creates a new editor part authoring read access instance.
     *
     * @param resolver resolver
     */
    public EditorPartAuthoringReadAccess(final VerifiedMemberResolver resolver) {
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
    public PartAuthoringSnapshot read(final PartId id, final Object source) {
        EditorAuthoringGridReader.requireEditorThread("stored authoring reads require the Editor thread");
        gridReader.requireAuthorized(
                EditorPartKeyformSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorPartKeyformSelectorContract.CAPABILITY_ID),
                EditorPartKeyformSelectorContract.READ_ALIASES,
                () -> new UnsupportedOperationException(
                        "verified stored Part authoring reads are unavailable on this Cubism host"));
        final String sourceGuid =
                gridReader.guid(gridReader.invoke("cubism.editor-model.art-mesh-source.guid", source));
        final boolean useOffscreen = resolver.hasAlias("cubism.editor-model.part-source.use-offscreen")
                && Boolean.TRUE.equals(callSites.invoke("cubism.editor-model.part-source.use-offscreen", source));

        final var parsedGrid = gridReader.readGrid(source, Axis::new, "duplicate native grid binding");
        final var nativeForms = gridReader.list(gridReader.invoke("cubism.editor-model.part-source.keyforms", source));
        final var formsAndCells = gridReader.readFormsAndCells(
                parsedGrid,
                nativeForms,
                EmptyGridRowsPolicy.RETAIN,
                Axis::parameterGuid,
                (formGuid, form) -> {
                    final float opacity =
                            gridReader.number(gridReader.invoke("cubism.editor-model.part-form.opacity", form));
                    final Object orderObj = callSites.invoke("cubism.editor-model.part-form.draw-order", form);
                    final Optional<Integer> drawOrder =
                            orderObj instanceof Integer value ? Optional.of(value) : Optional.empty();
                    final Optional<Color> multiplyColor =
                            gridReader.readOptionalColor(true, "cubism.editor-model.part-form.multiply-color", form);
                    final Optional<Color> screenColor =
                            gridReader.readOptionalColor(true, "cubism.editor-model.part-form.screen-color", form);
                    return new Form(formGuid, opacity, drawOrder, multiplyColor, screenColor);
                },
                Coordinate::new,
                Cell::new,
                "cell refers to a foreign grid binding");
        final List<MorphKey> morphKeys = gridReader.readMorphKeys(source, MorphKey::new);

        return new PartAuthoringSnapshot(
                id,
                sourceGuid,
                useOffscreen,
                parsedGrid.axes(),
                formsAndCells.cells(),
                formsAndCells.forms(),
                morphKeys);
    }
}
