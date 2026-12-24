package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DeformerContainmentValidatorTest {

    private static WarpEvaluationSnapshot unitSquareWarp(final String id) {
        // 1x1 grid -> 2x2 = 4 control points covering [0, 10] x [0, 10]
        final List<Point2> pts =
                List.of(new Point2(0f, 0f), new Point2(10f, 0f), new Point2(0f, 10f), new Point2(10f, 10f));
        return new WarpEvaluationSnapshot(
                new DeformerId(id), id, 1, 1, false, pts, pts, Optional.empty(), true, false, true, true);
    }

    @Test
    void reportsNoViolationsWhenAllChildPointsAreInsideOrOnBoundary() {
        final WarpEvaluationSnapshot parent = unitSquareWarp("D_Parent");
        final DeformerContainmentReport report = DeformerContainmentValidator.validateChildPoints(
                parent,
                "art_mesh",
                "ArtMesh1",
                List.of(new Point2(5f, 5f), new Point2(0f, 0f), new Point2(10f, 10f), new Point2(10f, 5f)),
                10);

        assertTrue(report.contained());
        assertEquals(new DeformerId("D_Parent"), report.parentDeformerId());
        assertEquals(1, report.checkedChildCount());
        assertEquals(4, report.checkedVertexCount());
        assertEquals(0, report.outOfBoundsVertexCount());
        assertTrue(report.violations().isEmpty());
    }

    @Test
    void reportsViolationsWithDistanceAndRespectsMaxViolationsCap() {
        final WarpEvaluationSnapshot parent = unitSquareWarp("D_Parent");
        final DeformerContainmentReport report = DeformerContainmentValidator.validateChildPoints(
                parent,
                "art_mesh",
                "ArtMesh1",
                List.of(new Point2(5f, 5f), new Point2(12f, 5f), new Point2(-3f, 5f), new Point2(5f, 15f)),
                2);

        assertFalse(report.contained());
        assertEquals(4, report.checkedVertexCount());
        assertEquals(3, report.outOfBoundsVertexCount());
        assertEquals(2, report.violations().size());

        final DeformerContainmentViolation first = report.violations().get(0);
        assertEquals("art_mesh", first.childKind());
        assertEquals("ArtMesh1", first.childId());
        assertEquals(1, first.vertexIndex());
        assertEquals(2.0, first.distanceOutside(), 1e-4);

        final DeformerContainmentViolation second = report.violations().get(1);
        assertEquals(2, second.vertexIndex());
        assertEquals(3.0, second.distanceOutside(), 1e-4);
    }

    @Test
    void handlesNonRectangularShearedWarpDeformer() {
        // Parallelogram: (0,0), (10,0), (5,10), (15,10)
        final List<Point2> pts =
                List.of(new Point2(0f, 0f), new Point2(10f, 0f), new Point2(5f, 10f), new Point2(15f, 10f));
        final WarpEvaluationSnapshot parent = new WarpEvaluationSnapshot(
                new DeformerId("D_Shear"), "D_Shear", 1, 1, false, pts, pts, Optional.empty(), true, false, true, true);

        final DeformerContainmentReport inside = DeformerContainmentValidator.validateChildPoints(
                parent, "warp_deformer", "D_Child", List.of(new Point2(12f, 8f)), 10);
        assertTrue(inside.contained());

        // (1, 9) is inside the AABB [0,15]x[0,10], but outside the sheared parallelogram
        final DeformerContainmentReport outside = DeformerContainmentValidator.validateChildPoints(
                parent, "warp_deformer", "D_Child", List.of(new Point2(1f, 9f)), 10);
        assertFalse(outside.contained());
        assertEquals(1, outside.outOfBoundsVertexCount());
        assertTrue(outside.violations().get(0).distanceOutside() > 1.0);
    }

    @Test
    void rejectsNonPositiveMaxViolations() {
        final WarpEvaluationSnapshot parent = unitSquareWarp("D_Parent");
        assertThrows(
                IllegalArgumentException.class,
                () -> DeformerContainmentValidator.validateChildPoints(parent, "art_mesh", "ArtMesh1", List.of(), 0));
    }
}
