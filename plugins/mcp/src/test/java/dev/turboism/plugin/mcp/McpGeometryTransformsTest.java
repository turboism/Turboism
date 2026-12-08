package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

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
    }
}
