package dev.turboism.plugin.mcp.domain.keyform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringProjection;
import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class McpOrdinaryKeyformColorsAndGlueTest {

    private static final Color WHITE = new Color(1f, 1f, 1f, 1f);
    private static final Color BLACK = new Color(0f, 0f, 0f, 1f);
    private static final Color TINT = new Color(0.8f, 0.6f, 0.4f, 1f);
    private static final Color GLOW = new Color(0.1f, 0.2f, 0.3f, 0.5f);
    private static final List<Point2> TRI = List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1));
    private static final ArtMeshGeometry GEOM = new ArtMeshGeometry(TRI, TRI, List.of(0, 1, 2));
    private static final List<Map<String, Object>> COORD_1 = List.of(Map.of("parameterGuid", "axis-guid", "value", 1));

    @Test
    void authoringProjectionEmitsColorsOnAllFourObjectKindsAndProjectsGlueSnapshot() {
        final var mesh = new ArtMeshAuthoringSnapshot(
                new ArtMeshId("Mesh1"),
                "m-src",
                GEOM,
                List.of(new ArtMeshAuthoringSnapshot.Axis(
                        "axis-guid", new ParameterId("P"), -1, 0, 1, List.of(0f, 1f))),
                List.of(
                        new ArtMeshAuthoringSnapshot.Cell(
                                "f0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("axis-guid", 0f))),
                        new ArtMeshAuthoringSnapshot.Cell(
                                "f1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("axis-guid", 1f)))),
                List.of(
                        new ArtMeshAuthoringSnapshot.Form(
                                "f0", TRI, 500, Optional.of(1f), Optional.of(WHITE), Optional.of(BLACK)),
                        new ArtMeshAuthoringSnapshot.Form(
                                "f1", TRI, 500, Optional.of(1f), Optional.empty(), Optional.empty())),
                List.of());
        final var meshRows = McpAuthoringProjection.mesh(mesh);
        final var meshForms =
                meshRows.stream().filter(r -> "mesh_form".equals(r.get("kind"))).toList();
        assertEquals(2, meshForms.size());
        assertNotNull(meshForms.get(0).get("multiplyColor"));
        assertNotNull(meshForms.get(0).get("screenColor"));
        assertNull(meshForms.get(1).get("multiplyColor"));
        assertNull(meshForms.get(1).get("screenColor"));

        final var pathPoint = new ArtPathPoint(Optional.empty(), new Point2(0f, 0f), 1f, 1f, BLACK, false);
        final var path = new ArtPathAuthoringSnapshot(
                new ArtPathId("Path1"),
                "ap-src",
                false,
                Optional.empty(),
                Optional.empty(),
                List.of(new ArtPathAuthoringSnapshot.Axis(
                        "axis-guid", new ParameterId("P"), -1, 0, 1, List.of(0f, 1f))),
                List.of(new ArtPathAuthoringSnapshot.Cell(
                        "ap0", List.of(new ArtPathAuthoringSnapshot.Coordinate("axis-guid", 0f)))),
                List.of(new ArtPathAuthoringSnapshot.Form(
                        "ap0", List.of(pathPoint), 500, Optional.of(1f), Optional.of(TINT), Optional.of(GLOW))),
                List.of());
        final var pathForms = McpAuthoringProjection.artPath(path).stream()
                .filter(r -> "art_path_form".equals(r.get("kind")))
                .toList();
        assertEquals(1, pathForms.size());
        assertNotNull(pathForms.get(0).get("multiplyColor"));
        assertNotNull(pathForms.get(0).get("screenColor"));

        final var warp = new WarpAuthoringSnapshot(
                new DeformerId("Warp1"),
                "w-src",
                1,
                1,
                false,
                List.of(new WarpAuthoringSnapshot.Axis("axis-guid", new ParameterId("P"), -1, 0, 1, List.of(0f, 1f))),
                List.of(new WarpAuthoringSnapshot.Cell(
                        "w0", List.of(new WarpAuthoringSnapshot.Coordinate("axis-guid", 0f)))),
                List.of(new WarpAuthoringSnapshot.Form(
                        "w0",
                        List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1), new Point2(1, 1)),
                        Optional.of(0.5f),
                        Optional.of(TINT),
                        Optional.of(GLOW))));
        final var warpForms = McpAuthoringProjection.warp(warp).stream()
                .filter(r -> "warp_form".equals(r.get("kind")))
                .toList();
        assertEquals(1, warpForms.size());
        assertEquals(0.5f, warpForms.get(0).get("opacity"));
        assertNotNull(warpForms.get(0).get("multiplyColor"));
        assertNotNull(warpForms.get(0).get("screenColor"));

        final var rot = new RotationAuthoringSnapshot(
                new DeformerId("Rot1"),
                "r-src",
                0f,
                List.of(new RotationAuthoringSnapshot.Axis(
                        "axis-guid", new ParameterId("P"), -1, 0, 1, List.of(0f, 1f))),
                List.of(new RotationAuthoringSnapshot.Cell(
                        "r0", List.of(new RotationAuthoringSnapshot.Coordinate("axis-guid", 0f)))),
                List.of(new RotationAuthoringSnapshot.Form(
                        "r0",
                        new RotationDeformerForm(0, 0, 0, 1, false, false),
                        Optional.of(0.75f),
                        Optional.of(TINT),
                        Optional.of(GLOW))));
        final var rotForms = McpAuthoringProjection.rotation(rot).stream()
                .filter(r -> "rotation_form".equals(r.get("kind")))
                .toList();
        assertEquals(1, rotForms.size());
        assertEquals(0.75f, rotForms.get(0).get("opacity"));
        assertNotNull(rotForms.get(0).get("multiplyColor"));
        assertNotNull(rotForms.get(0).get("screenColor"));

        final var glue = glueSnapshot();
        final var glueRows = McpAuthoringProjection.glue(glue);
        assertTrue(glueRows.stream().anyMatch(r -> "glue_source".equals(r.get("kind"))));
        assertEquals(
                2,
                glueRows.stream().filter(r -> "glue_form".equals(r.get("kind"))).count());
    }

    @Test
    void keyformWritePlanAndPreviewHandleColorsAndGlueIntensity() {
        final var mesh = new ArtMeshAuthoringSnapshot(
                new ArtMeshId("Mesh1"),
                "m-src",
                GEOM,
                List.of(new ArtMeshAuthoringSnapshot.Axis(
                        "axis-guid", new ParameterId("P"), -1, 0, 1, List.of(0f, 1f))),
                List.of(
                        new ArtMeshAuthoringSnapshot.Cell(
                                "f0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("axis-guid", 0f))),
                        new ArtMeshAuthoringSnapshot.Cell(
                                "f1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("axis-guid", 1f)))),
                List.of(
                        new ArtMeshAuthoringSnapshot.Form(
                                "f0", TRI, 500, Optional.of(1f), Optional.of(WHITE), Optional.of(BLACK)),
                        new ArtMeshAuthoringSnapshot.Form(
                                "f1", TRI, 500, Optional.of(1f), Optional.of(WHITE), Optional.of(BLACK))),
                List.of());
        final var meshEdit = Map.<String, Object>of(
                "formGuid",
                "f1",
                "coordinates",
                COORD_1,
                "multiplyColor",
                Map.of("r", 0.8, "g", 0.6, "b", 0.4, "a", 1.0),
                "screenColor",
                Map.of("r", 0.1, "g", 0.2, "b", 0.3, "a", 0.5));
        final var meshPlan = (McpKeyformWritePlan.Mesh) McpKeyformWritePlan.prepare(mesh, List.of(meshEdit));
        assertEquals(Optional.of(TINT), meshPlan.after().forms().get(1).multiplyColor());
        assertEquals(Optional.of(GLOW), meshPlan.after().forms().get(1).screenColor());
        assertEquals(Optional.of(TINT), meshPlan.values().get(0).multiplyColor());
        assertEquals(Optional.of(GLOW), meshPlan.values().get(0).screenColor());
        final var meshPreview = McpKeyformPreview.summary(meshPlan);
        assertEquals(1, meshPreview.get("requestedForms"));
        assertEquals(1L, meshPreview.get("changedForms"));
        final var meshFormDiffs = (List<?>) meshPreview.get("forms");
        assertEquals(1, meshFormDiffs.size());
        final var changedFields = (List<?>) ((Map<?, ?>) meshFormDiffs.get(0)).get("changedFields");
        assertTrue(changedFields.contains("multiplyColor"));
        assertTrue(changedFields.contains("screenColor"));

        // Glue plan & preview.
        final var glue = glueSnapshot();
        final var glueEdit = Map.<String, Object>of("formGuid", "g1", "coordinates", COORD_1, "intensity", 0.9);
        final var gluePlan = (McpKeyformWritePlan.Glue) McpKeyformWritePlan.prepare(glue, List.of(glueEdit));
        assertEquals(0.9f, gluePlan.after().forms().get(1).intensity());
        assertEquals(Optional.of(0.9f), gluePlan.values().get(0).intensity());
        final var gluePreview = McpKeyformPreview.summary(gluePlan);
        assertEquals(1, gluePreview.get("requestedForms"));
        assertEquals(1L, gluePreview.get("changedForms"));
        final var glueFormDiffs = (List<?>) gluePreview.get("forms");
        assertEquals(1, glueFormDiffs.size());
        assertTrue(((List<?>) ((Map<?, ?>) glueFormDiffs.get(0)).get("changedFields")).contains("intensity"));

        // Default Glue keyform is rejected.
        final var defaultEdit = Map.<String, Object>of(
                "formGuid",
                "g0",
                "coordinates",
                List.of(Map.of("parameterGuid", "axis-guid", "value", 0)),
                "intensity",
                0.2);
        assertThrows(IllegalArgumentException.class, () -> McpKeyformWritePlan.prepare(glue, List.of(defaultEdit)));
    }

    private static GlueAuthoringSnapshot glueSnapshot() {
        return new GlueAuthoringSnapshot(
                new GlueId("Glue1"),
                "g-src",
                "mesh-a",
                "mesh-b",
                List.of(1L, 2L),
                List.of(0.5f, 0.5f),
                List.of(new GlueAuthoringSnapshot.Axis("axis-guid", new ParameterId("P"), -1, 0, 1, List.of(0f, 1f))),
                List.of(
                        new GlueAuthoringSnapshot.Cell(
                                "g0", List.of(new GlueAuthoringSnapshot.Coordinate("axis-guid", 0f))),
                        new GlueAuthoringSnapshot.Cell(
                                "g1", List.of(new GlueAuthoringSnapshot.Coordinate("axis-guid", 1f)))),
                List.of(new GlueAuthoringSnapshot.Form("g0", 0.5f), new GlueAuthoringSnapshot.Form("g1", 0.75f)));
    }
}
