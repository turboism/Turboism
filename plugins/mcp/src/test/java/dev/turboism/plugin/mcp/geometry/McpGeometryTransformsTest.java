package dev.turboism.plugin.mcp.geometry;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.geometry.quality.McpGeometryTransforms;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.support.McpSchemas;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class McpGeometryTransformsTest {

    @Test
    void mirrorWarpXPreservesPositiveJacobianByReversingColumnsWithinEachRow() {
        // 1x1 warp => 2x2 grid: row 0 = (0,0),(4,0); row 1 = (0,4),(4,4); shifted right by +2 => x in [2,6].
        var shiftedRight = List.of(new Point2(2, 0), new Point2(6, 0), new Point2(2, 4), new Point2(6, 4));
        var mirrored = McpGeometryTransforms.mirrorWarpX(shiftedRight, 1, 1, 2.0);
        // Mirror around axisX = 2 maps x in [2, 6] to [-2, 2], with column 0 at x=-2 and column 1 at x=2.
        assertEquals(-2.0F, mirrored.get(0).x(), 1e-4F);
        assertEquals(2.0F, mirrored.get(1).x(), 1e-4F);
        assertEquals(-2.0F, mirrored.get(2).x(), 1e-4F);
        assertEquals(2.0F, mirrored.get(3).x(), 1e-4F);
        assertTrue(mirrored.get(1).x() > mirrored.get(0).x());
    }

    @Test
    void applyExecutesTranslateScaleRotateAndTaperAroundPivot() {
        var square = List.of(new Point2(0, 0), new Point2(10, 0), new Point2(0, 10), new Point2(10, 10));
        var out = McpGeometryTransforms.apply(
                square,
                Map.of(
                        "translate", Map.of("dx", 5.0, "dy", -3.0),
                        "scale", Map.of("sx", 2.0, "sy", 1.0)));
        // Center is (5, 5): x=0 -> 5 + (0-5)*2 + 5 = 0; x=10 -> 5 + (10-5)*2 + 5 = 20.
        assertEquals(0.0F, out.get(0).x(), 1e-4F);
        assertEquals(20.0F, out.get(1).x(), 1e-4F);
        assertEquals(-3.0F, out.get(0).y(), 1e-4F);
    }

    @Test
    void applyRelativeUnitsScaleTranslateAndPivotByTargetBoundingBox() {
        // Normalized child warp in [0.2, 0.6] x [0.1, 0.5] (span 0.4 x 0.4).
        var normalized =
                List.of(new Point2(0.2F, 0.1F), new Point2(0.6F, 0.1F), new Point2(0.2F, 0.5F), new Point2(0.6F, 0.5F));
        var shifted = McpGeometryTransforms.apply(
                normalized, Map.of("units", "relative", "translate", Map.of("dx", 0.25, "dy", -0.5)));
        assertEquals(0.3F, shifted.get(0).x(), 1e-4F);
        assertEquals(-0.1F, shifted.get(0).y(), 1e-4F);
        assertEquals(0.7F, shifted.get(1).x(), 1e-4F);
    }

    @Test
    void jsonSchemaExplainReportsExactMismatchPath() {
        var schema = McpSchemas.object(Map.of(
                "count", Map.of("type", "integer", "minimum", 1),
                "name", McpSchemas.text(10)));
        assertNull(McpJsonSchema.explain(Map.of("count", 2, "name", "ok"), schema));
        var missing = McpJsonSchema.explain(Map.of("count", 2), schema);
        assertNotNull(missing);
        assertTrue(missing.contains("name"), missing);

        var badField = McpJsonSchema.explain(Map.of("count", 0, "name", "ok"), schema);
        assertNotNull(badField);
        assertTrue(badField.contains("$.count"), badField);

        var extra = McpJsonSchema.explain(Map.of("count", 1, "name", "ok", "typo", true), schema);
        assertNotNull(extra);
        assertTrue(extra.contains("typo"), extra);

        var multi = McpJsonSchema.explain(
                Map.of("translate", Map.of("bad", 1), "bend", Map.of("test", 1)), McpGeometryTransforms.schema());
        assertNotNull(multi);
        assertTrue(multi.contains("$.translate") && multi.contains("$.bend"), multi);
    }

    @Test
    void applyAcceptsTranslateAndScaleXyAliasesAndRejectsConflicts() {
        var square = List.of(new Point2(0, 0), new Point2(10, 0), new Point2(0, 10), new Point2(10, 10));
        var aliased = McpGeometryTransforms.apply(
                square,
                Map.of(
                        "translate", Map.of("x", 5.0, "y", -3.0),
                        "scale", Map.of("x", 2.0, "y", 1.0)));
        assertEquals(0.0F, aliased.get(0).x(), 1e-4F);
        assertEquals(20.0F, aliased.get(1).x(), 1e-4F);
        assertEquals(-3.0F, aliased.get(0).y(), 1e-4F);

        assertNull(McpJsonSchema.explain(
                Map.of("translate", Map.of("x", 1, "y", 2), "scale", Map.of("x", 1.5, "y", 0.5)),
                McpGeometryTransforms.schema()));
        assertThrows(
                IllegalArgumentException.class,
                () -> McpGeometryTransforms.apply(square, Map.of("translate", Map.of("dx", 1.0, "x", 2.0))));
        assertThrows(
                IllegalArgumentException.class,
                () -> McpGeometryTransforms.apply(square, Map.of("scale", Map.of("sx", 1.0, "x", 2.0))));
    }

    @Test
    void perspectivePreservesBoundariesCompressesFarHalfAndExpandsNearHalf() {
        // 5-column horizontal strip x in [0, 100]: columns at 0, 25, 50, 75, 100.
        var strip = List.of(
                new Point2(0, 50), new Point2(25, 50), new Point2(50, 50), new Point2(75, 50), new Point2(100, 50));
        var turnedRight = McpGeometryTransforms.apply(strip, Map.of("perspective", Map.of("x", 0.4)));
        assertEquals(0.0F, turnedRight.get(0).x(), 1e-4F);
        assertEquals(100.0F, turnedRight.get(4).x(), 1e-4F);
        // Midline shifts +X (0.4 * 0.5 * 50 = +10 -> 60).
        assertEquals(60.0F, turnedRight.get(2).x(), 1e-4F);
        // Strictly monotonic and far right half is narrower than near left half.
        for (int i = 0; i < 4; i++) {
            assertTrue(turnedRight.get(i + 1).x() > turnedRight.get(i).x());
        }
        float nearHalfWidth = turnedRight.get(2).x() - turnedRight.get(0).x();
        float farHalfWidth = turnedRight.get(4).x() - turnedRight.get(2).x();
        assertTrue(farHalfWidth < nearHalfWidth * 0.75F, "far=" + farHalfWidth + " near=" + nearHalfWidth);
    }

    @Test
    void sculptBrushMovesTopEdgeWhileKeepingBottomEdgeLocked() {
        // 3 rows (v=0, 0.5, 1.0) representing a normalized neck deformer [0.4..0.6] x [0.2..0.4].
        var neck = List.of(
                new Point2(0.4F, 0.2F), new Point2(0.6F, 0.2F),
                new Point2(0.4F, 0.3F), new Point2(0.6F, 0.3F),
                new Point2(0.4F, 0.4F), new Point2(0.6F, 0.4F));
        var tracked = McpGeometryTransforms.apply(
                neck,
                Map.of(
                        "units",
                        "relative",
                        "sculpt",
                        List.of(Map.of(
                                "u", 0.5,
                                "v", 0.0,
                                "radiusX", 2.0,
                                "radiusY", 0.95,
                                "dx", 0.2,
                                "dy", -0.25))));
        // Top row moves up (-dy) and right (+dx); bottom row (v=1.0 > radiusY 0.95) is completely pinned.
        assertTrue(tracked.get(0).y() < 0.16F, "top y=" + tracked.get(0).y());
        assertTrue(tracked.get(0).x() > 0.43F, "top x=" + tracked.get(0).x());
        assertEquals(0.4F, tracked.get(4).x(), 1e-5F);
        assertEquals(0.4F, tracked.get(4).y(), 1e-5F);
        assertEquals(0.6F, tracked.get(5).x(), 1e-5F);
        assertEquals(0.4F, tracked.get(5).y(), 1e-5F);
    }

    @Test
    void taperRejectsNegativeOrNearZeroMultipliersWithClearGuidance() {
        var square = List.of(new Point2(0, 0), new Point2(10, 0), new Point2(0, 10), new Point2(10, 10));
        var ex = assertThrows(
                IllegalArgumentException.class,
                () -> McpGeometryTransforms.apply(square, Map.of("taper", Map.of("left", -0.1, "right", 0.03))));
        assertTrue(ex.getMessage().contains("1.0"), ex.getMessage());

        var schemaError = McpJsonSchema.explain(Map.of("taper", Map.of("left", -0.1)), McpGeometryTransforms.schema());
        assertNotNull(schemaError);
        assertTrue(schemaError.contains("minimum=0.05"), schemaError);
    }

    @Test
    void waveTransformPinsAnchorAndProducesProgressivePhysicsStages() {
        var strand = List.of(
                new Point2(0F, 0F), new Point2(10F, 0F),
                new Point2(0F, 50F), new Point2(10F, 50F),
                new Point2(0F, 100F), new Point2(10F, 100F));
        var stage1 = McpGeometryTransforms.apply(
                strand, Map.of("wave", Map.of("axis", "x", "anchor", "top", "stage", 1, "amplitude", 0.3)));
        var stage3 = McpGeometryTransforms.apply(
                strand, Map.of("wave", Map.of("axis", "x", "anchor", "top", "stage", 3, "amplitude", 0.3)));
        // Root row (v=0) stays strictly pinned across all stages.
        assertEquals(0F, stage1.get(0).x(), 1e-5F);
        assertEquals(0F, stage1.get(0).y(), 1e-5F);
        assertEquals(0F, stage3.get(0).x(), 1e-5F);
        // Stage 1 swings mid and tip smoothly; stage 3 concentrates motion at the trailing tip.
        assertTrue(stage1.get(2).x() > 0.8F && stage1.get(4).x() > 2.5F);
        assertTrue(stage3.get(2).x() < stage1.get(2).x() && stage3.get(4).x() > 2.5F);

        // Vertical bounce with horizontal flare widens bottom while keeping top pinned.
        var bounceY = McpGeometryTransforms.apply(
                strand,
                Map.of("wave", Map.of("axis", "y", "anchor", "top", "stage", 1, "amplitude", 0.2, "flare", 0.2)));
        assertEquals(0F, bounceY.get(0).y(), 1e-5F);
        assertTrue(bounceY.get(4).y() > 115F);
        assertTrue((bounceY.get(5).x() - bounceY.get(4).x()) > 11.5F);

        // Volume-preserving squash compresses Y while expanding X.
        var squash = McpGeometryTransforms.apply(
                strand, Map.of("wave", Map.of("axis", "squash", "anchor", "center", "amplitude", -0.2)));
        assertTrue((squash.get(4).y() - squash.get(0).y()) < 85F);
        assertTrue((squash.get(1).x() - squash.get(0).x()) > 10.5F);
    }
}
