package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class OrdinaryKeyformColorsAndGlueContractTest {

    @Test
    void artMeshAndArtPathAndDeformerFormRecordsPreserveOptionalColorsAndCompatibilityConstructors() {
        final Color multiply = new Color(0.8f, 0.7f, 0.6f, 1.0f);
        final Color screen = new Color(0.1f, 0.2f, 0.3f, 0.5f);

        final var meshCompat =
                new ArtMeshAuthoringSnapshot.Form("f1", List.of(new Point2(1f, 2f)), 500, Optional.of(0.5f));
        assertEquals(Optional.empty(), meshCompat.multiplyColor());
        assertEquals(Optional.empty(), meshCompat.screenColor());
        final var meshFull = new ArtMeshAuthoringSnapshot.Form(
                "f1", List.of(new Point2(1f, 2f)), 500, Optional.of(0.5f), Optional.of(multiply), Optional.of(screen));
        assertEquals(Optional.of(multiply), meshFull.multiplyColor());
        assertEquals(Optional.of(screen), meshFull.screenColor());

        final var pathPoint =
                new ArtPathPoint(Optional.empty(), new Point2(0f, 0f), 1f, 1f, new Color(0f, 0f, 0f, 1f), false);
        final var pathCompat = new ArtPathAuthoringSnapshot.Form("p1", List.of(pathPoint), 400, Optional.of(0.75f));
        assertEquals(Optional.empty(), pathCompat.multiplyColor());
        assertEquals(Optional.empty(), pathCompat.screenColor());
        final var pathFull = new ArtPathAuthoringSnapshot.Form(
                "p1", List.of(pathPoint), 400, Optional.of(0.75f), Optional.of(multiply), Optional.of(screen));
        assertEquals(Optional.of(multiply), pathFull.multiplyColor());
        assertEquals(Optional.of(screen), pathFull.screenColor());

        final var warpCompat = new WarpAuthoringSnapshot.Form("w1", List.of(new Point2(0f, 0f)), Optional.of(0.9f));
        assertEquals(Optional.empty(), warpCompat.multiplyColor());
        assertEquals(Optional.empty(), warpCompat.screenColor());
        final var warpFull = new WarpAuthoringSnapshot.Form(
                "w1", List.of(new Point2(0f, 0f)), Optional.of(0.9f), Optional.of(multiply), Optional.of(screen));
        assertEquals(Optional.of(multiply), warpFull.multiplyColor());
        assertEquals(Optional.of(screen), warpFull.screenColor());

        final var rotForm = new RotationDeformerForm(0f, 0f, 10f, 1f, false, false);
        final var rotCompat = new RotationAuthoringSnapshot.Form("r1", rotForm, Optional.of(1f));
        assertEquals(Optional.empty(), rotCompat.multiplyColor());
        assertEquals(Optional.empty(), rotCompat.screenColor());
        final var rotFull = new RotationAuthoringSnapshot.Form(
                "r1", rotForm, Optional.of(1f), Optional.of(multiply), Optional.of(screen));
        assertEquals(Optional.of(multiply), rotFull.multiplyColor());
        assertEquals(Optional.of(screen), rotFull.screenColor());
    }

    @Test
    void keyformValuesAcceptColorOnlyWritesAndRejectInvalidChannelsOrEmpty() {
        final Color valid = new Color(0.25f, 0.5f, 0.75f, 1.0f);
        final Color outOfRange = new Color(1.1f, 0.5f, 0.5f, 1.0f);
        final Color negative = new Color(0.5f, -0.01f, 0.5f, 1.0f);

        final var meshCoord = List.of(new ArtMeshAuthoringSnapshot.Coordinate("p1", 1f));
        final var meshValues = new ArtMeshKeyformValues(
                meshCoord,
                "f1",
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(valid),
                Optional.empty());
        assertEquals(Optional.of(valid), meshValues.multiplyColor());
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtMeshKeyformValues(
                        meshCoord,
                        "f1",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtMeshKeyformValues(
                        meshCoord,
                        "f1",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(outOfRange),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtMeshKeyformValues(
                        meshCoord,
                        "f1",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(negative)));

        final var warpCoord = List.of(new WarpAuthoringSnapshot.Coordinate("p1", 1f));
        final var warpValues = new WarpKeyformValues(
                warpCoord, "w1", Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(valid));
        assertEquals(Optional.of(valid), warpValues.screenColor());
        assertThrows(
                IllegalArgumentException.class,
                () -> new WarpKeyformValues(
                        warpCoord, "w1", Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WarpKeyformValues(
                        warpCoord,
                        "w1",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(outOfRange),
                        Optional.empty()));

        final var rotCoord = List.of(new RotationAuthoringSnapshot.Coordinate("p1", 1f));
        final var rotValues = new RotationKeyformValues(
                rotCoord, "r1", Optional.empty(), Optional.empty(), Optional.of(valid), Optional.empty());
        assertEquals(Optional.of(valid), rotValues.multiplyColor());
        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationKeyformValues(
                        rotCoord, "r1", Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RotationKeyformValues(
                        rotCoord, "r1", Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(outOfRange)));

        final var pathCoord = List.of(new ArtPathAuthoringSnapshot.Coordinate("p1", 1f));
        final var pathValues = new ArtPathKeyformValues(
                pathCoord,
                "ap1",
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(valid),
                Optional.of(valid));
        assertEquals(Optional.of(valid), pathValues.multiplyColor());
        assertEquals(Optional.of(valid), pathValues.screenColor());
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathKeyformValues(
                        pathCoord,
                        "ap1",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ArtPathKeyformValues(
                        pathCoord,
                        "ap1",
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(negative),
                        Optional.empty()));
    }

    @Test
    void glueAuthoringSnapshotAndKeyformValuesValidateInvariants() {
        final var axis = new GlueAuthoringSnapshot.Axis(
                "p1", new ParameterId("ParamAngleX"), -30f, 0f, 30f, List.of(-30f, 0f, 30f));
        final var cell0 = new GlueAuthoringSnapshot.Cell("g0", List.of(new GlueAuthoringSnapshot.Coordinate("p1", 0f)));
        final var cell1 =
                new GlueAuthoringSnapshot.Cell("g1", List.of(new GlueAuthoringSnapshot.Coordinate("p1", 30f)));
        final var form0 = new GlueAuthoringSnapshot.Form("g0", 0.5f);
        final var form1 = new GlueAuthoringSnapshot.Form("g1", 1.0f);

        final var snapshot = new GlueAuthoringSnapshot(
                new GlueId("Glue1"),
                "src-1",
                "mesh-a",
                "mesh-b",
                List.of(10L, 20L),
                List.of(0.5f, 0.5f),
                List.of(axis),
                List.of(cell0, cell1),
                List.of(form0, form1));
        assertEquals(new GlueId("Glue1"), snapshot.glueId());
        assertEquals(2, snapshot.forms().size());

        // Mismatched vertex binding / weight lengths fail.
        assertThrows(
                IllegalArgumentException.class,
                () -> new GlueAuthoringSnapshot(
                        new GlueId("Glue1"),
                        "src-1",
                        "mesh-a",
                        "mesh-b",
                        List.of(10L),
                        List.of(0.5f),
                        List.of(axis),
                        List.of(cell0),
                        List.of(form0)));

        // Unknown formGuid in cell fails.
        assertThrows(
                IllegalArgumentException.class,
                () -> new GlueAuthoringSnapshot(
                        new GlueId("Glue1"),
                        "src-1",
                        "mesh-a",
                        "mesh-b",
                        List.of(),
                        List.of(),
                        List.of(axis),
                        List.of(new GlueAuthoringSnapshot.Cell(
                                "missing", List.of(new GlueAuthoringSnapshot.Coordinate("p1", 0f)))),
                        List.of(form0)));

        // GlueKeyformValues validation.
        final var values = new GlueKeyformValues(cell1.coordinates(), "g1", Optional.of(0.75f));
        assertEquals(Optional.of(0.75f), values.intensity());
        assertThrows(
                IllegalArgumentException.class,
                () -> new GlueKeyformValues(cell1.coordinates(), "g1", Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new GlueKeyformValues(cell1.coordinates(), "g1", Optional.of(-0.1f)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new GlueKeyformValues(cell1.coordinates(), "g1", Optional.of(1.1f)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new GlueKeyformValues(cell1.coordinates(), "g1", Optional.of(Float.NaN)));

        // OrdinaryKeyformWriteSupport.Operation exposes all new constants.
        assertTrue(OrdinaryKeyformWriteSupport.Operation.valueOf("ART_MESH_VALUES_WITH_COLORS") != null);
        assertTrue(OrdinaryKeyformWriteSupport.Operation.valueOf("WARP_VALUES_WITH_COLORS") != null);
        assertTrue(OrdinaryKeyformWriteSupport.Operation.valueOf("ROTATION_VALUES_WITH_COLORS") != null);
        assertTrue(OrdinaryKeyformWriteSupport.Operation.valueOf("ART_PATH_VALUES_WITH_COLORS") != null);
        assertTrue(OrdinaryKeyformWriteSupport.Operation.valueOf("GLUE_VALUES") != null);
    }
}
