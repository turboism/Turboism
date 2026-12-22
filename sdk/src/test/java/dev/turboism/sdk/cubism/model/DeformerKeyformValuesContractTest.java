package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DeformerKeyformValuesContractTest {
    private static final List<Point2> POINTS = List.of(new Point2(0, 0), new Point2(1, 0));
    private static final RotationDeformerForm ROTATION_FORM = new RotationDeformerForm(15F, 1F, 2F, 1F, false, false);

    @Test
    void warpAuthoringSnapshotFormCompatibilityAndOpacityValidation() {
        final var legacy = new WarpAuthoringSnapshot.Form("f0", POINTS);
        assertEquals(Optional.empty(), legacy.opacity());
        assertEquals("f0", legacy.formGuid());
        assertEquals(POINTS, legacy.controlPoints());

        final var withOpacity = new WarpAuthoringSnapshot.Form("f0", POINTS, Optional.of(0.5F));
        assertEquals(Optional.of(0.5F), withOpacity.opacity());

        assertThrows(NullPointerException.class, () -> new WarpAuthoringSnapshot.Form("f0", POINTS, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WarpAuthoringSnapshot.Form("f0", POINTS, Optional.of(Float.NaN)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WarpAuthoringSnapshot.Form("f0", POINTS, Optional.of(Float.POSITIVE_INFINITY)));
    }

    @Test
    void rotationAuthoringSnapshotFormCompatibilityAndOpacityValidation() {
        final var legacy = new RotationAuthoringSnapshot.Form("f0", ROTATION_FORM);
        assertEquals(Optional.empty(), legacy.opacity());
        assertEquals("f0", legacy.formGuid());
        assertEquals(ROTATION_FORM, legacy.value());

        final var withOpacity = new RotationAuthoringSnapshot.Form("f0", ROTATION_FORM, Optional.of(0.25F));
        assertEquals(Optional.of(0.25F), withOpacity.opacity());

        assertThrows(NullPointerException.class, () -> new RotationAuthoringSnapshot.Form("f0", ROTATION_FORM, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationAuthoringSnapshot.Form("f0", ROTATION_FORM, Optional.of(Float.NaN)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationAuthoringSnapshot.Form("f0", ROTATION_FORM, Optional.of(Float.POSITIVE_INFINITY)));
    }

    @Test
    void warpKeyformValuesValidatesFieldsAndRequiresAtLeastOneValue() {
        final var coords = List.of(new WarpAuthoringSnapshot.Coordinate("x", 1F));
        final var positionsOnly = new WarpKeyformValues(coords, "f1", Optional.of(POINTS), Optional.empty());
        assertEquals(Optional.of(POINTS), positionsOnly.controlPoints());
        assertEquals(Optional.empty(), positionsOnly.opacity());

        final var opacityOnly = new WarpKeyformValues(coords, "f1", Optional.empty(), Optional.of(0.75F));
        assertEquals(Optional.empty(), opacityOnly.controlPoints());
        assertEquals(Optional.of(0.75F), opacityOnly.opacity());

        assertThrows(
                IllegalArgumentException.class,
                () -> new WarpKeyformValues(coords, "f1", Optional.empty(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WarpKeyformValues(coords, " ", Optional.empty(), Optional.of(0.5F)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WarpKeyformValues(coords, "f1", Optional.empty(), Optional.of(-0.1F)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WarpKeyformValues(coords, "f1", Optional.empty(), Optional.of(1.1F)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WarpKeyformValues(coords, "f1", Optional.empty(), Optional.of(Float.NaN)));
    }

    @Test
    void rotationKeyformValuesValidatesFieldsAndRequiresAtLeastOneValue() {
        final var coords = List.of(new RotationAuthoringSnapshot.Coordinate("x", 1F));
        final var formOnly = new RotationKeyformValues(coords, "f1", Optional.of(ROTATION_FORM), Optional.empty());
        assertEquals(Optional.of(ROTATION_FORM), formOnly.value());
        assertEquals(Optional.empty(), formOnly.opacity());

        final var opacityOnly = new RotationKeyformValues(coords, "f1", Optional.empty(), Optional.of(0.5F));
        assertEquals(Optional.empty(), opacityOnly.value());
        assertEquals(Optional.of(0.5F), opacityOnly.opacity());

        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationKeyformValues(coords, "f1", Optional.empty(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationKeyformValues(coords, "", Optional.empty(), Optional.of(0.5F)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationKeyformValues(coords, "f1", Optional.empty(), Optional.of(-0.1F)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationKeyformValues(coords, "f1", Optional.empty(), Optional.of(1.1F)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationKeyformValues(coords, "f1", Optional.empty(), Optional.of(Float.NEGATIVE_INFINITY)));
    }
}
