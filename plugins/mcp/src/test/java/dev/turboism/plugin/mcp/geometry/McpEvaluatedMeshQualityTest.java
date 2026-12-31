package dev.turboism.plugin.mcp.geometry;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.geometry.quality.McpEvaluatedMeshQuality;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class McpEvaluatedMeshQualityTest {

    @Test
    void identityMeshReportsZeroStrainUnityStretchAndNoProblems() {
        // Equilateral-ish right triangle: (0,0), (1,0), (0,1)
        final float[] rest = {0f, 0f, 1f, 0f, 0f, 1f};
        final float[] eval = {0f, 0f, 1f, 0f, 0f, 1f};
        final int[] indices = {0, 1, 2};

        final var report = McpEvaluatedMeshQuality.evaluateMesh(
                "mesh-1", "Mesh 1", eval, rest, indices, McpEvaluatedMeshQuality.Thresholds.defaults(), 8, null);

        assertEquals(1, report.evaluatedTriangleCount());
        assertEquals(0, report.flippedTriangles());
        assertEquals(0, report.degenerateTriangles());
        assertEquals(0, report.highStrainTriangles());
        assertEquals(1.0, report.maxEdgeStretch(), 1e-6);
        assertEquals(0.0, report.maxStrain(), 1e-6);
        assertEquals(0.0, report.meanStrain(), 1e-6);
        assertEquals(45.0, report.minAngleDegrees(), 1e-4);
        assertTrue(report.maxAspectRatio() >= 1.0 && report.maxAspectRatio() < 1.5);
        assertFalse(report.hasProblem(McpEvaluatedMeshQuality.Thresholds.defaults()));
        assertTrue(report.worstTriangleIndices().isEmpty());
    }

    @Test
    void flippedTriangleIsDetectedWithMaxStrainAndHighestRanking() {
        final float[] rest = {0f, 0f, 1f, 0f, 0f, 1f, 2f, 0f, 3f, 0f, 2f, 1f};
        // Triangle 0 is clean; Triangle 1 has vertices 4 and 5 swapped -> reversed winding
        final float[] eval = {0f, 0f, 1f, 0f, 0f, 1f, 2f, 0f, 2f, 1f, 3f, 0f};
        final int[] indices = {0, 1, 2, 3, 4, 5};

        final List<Boolean> invertedFlags = new ArrayList<>();
        final var report = McpEvaluatedMeshQuality.evaluateMesh(
                "mesh-flip",
                "Flip",
                eval,
                rest,
                indices,
                McpEvaluatedMeshQuality.Thresholds.defaults(),
                4,
                (triIdx, i0, i1, i2, inverted, degenerate, strain, stretch, minAngle, aspect) ->
                        invertedFlags.add(inverted));

        assertEquals(2, report.evaluatedTriangleCount());
        assertEquals(1, report.flippedTriangles());
        assertEquals(0, report.degenerateTriangles());
        assertEquals(1, report.highStrainTriangles());
        assertEquals(1.0, report.maxStrain(), 1e-6);
        assertEquals(0.5, report.meanStrain(), 1e-6);
        assertEquals(List.of(false, true), invertedFlags);
        assertEquals(List.of(1), report.worstTriangleIndices());
        assertTrue(report.hasProblem(McpEvaluatedMeshQuality.Thresholds.defaults()));
    }

    @Test
    void degenerateCollapsedTriangleIsDetectedWithoutDoubleCountingAsFlipped() {
        final float[] rest = {0f, 0f, 10f, 0f, 0f, 10f};
        // Collinear vertices -> zero area
        final float[] eval = {0f, 0f, 10f, 0f, 5f, 0f};
        final int[] indices = {0, 1, 2};

        final var report = McpEvaluatedMeshQuality.evaluateMesh(
                "mesh-deg", "Degenerate", eval, rest, indices, McpEvaluatedMeshQuality.Thresholds.defaults(), 4, null);

        assertEquals(1, report.evaluatedTriangleCount());
        assertEquals(0, report.flippedTriangles());
        assertEquals(1, report.degenerateTriangles());
        assertEquals(0.0, report.minAngleDegrees(), 1e-4);
        assertEquals(McpEvaluatedMeshQuality.MAX_FINITE_ASPECT_RATIO, report.maxAspectRatio(), 1e-3);
        assertEquals(List.of(0), report.worstTriangleIndices());
        assertTrue(report.hasProblem(McpEvaluatedMeshQuality.Thresholds.defaults()));
    }

    @Test
    void edgeStretchAndLogStrainMatchRasterizerDefinition() {
        final float[] rest = {0f, 0f, 1f, 0f, 0f, 1f};
        // Stretch X by 3.0 -> edge (0,1) ratio = 3.0, log2(3.0) > 1.0 -> normalized strain clamps to 1.0
        final float[] eval = {0f, 0f, 3f, 0f, 0f, 1f};
        final int[] indices = {0, 1, 2};

        final var report = McpEvaluatedMeshQuality.evaluateMesh(
                "mesh-stretch",
                "Stretch",
                eval,
                rest,
                indices,
                new McpEvaluatedMeshQuality.Thresholds(2.5, 1e-5, 5.0, 20.0),
                4,
                null);

        assertEquals(0, report.flippedTriangles());
        assertEquals(0, report.degenerateTriangles());
        assertEquals(3.0, report.maxEdgeStretch(), 1e-5);
        assertEquals(1.0, report.maxStrain(), 1e-6);
        assertEquals(1, report.highStrainTriangles());
        assertEquals(List.of(0), report.worstTriangleIndices());
        assertTrue(report.hasProblem(McpEvaluatedMeshQuality.Thresholds.defaults()));

        // Moderate 1.5x stretch -> strain = |ln(1.5)| / ln(2) ~ 0.58496
        final float[] evalMod = {0f, 0f, 1.5f, 0f, 0f, 1f};
        final var modReport = McpEvaluatedMeshQuality.evaluateMesh(
                "mesh-mod", "Mod", evalMod, rest, indices, McpEvaluatedMeshQuality.Thresholds.defaults(), 4, null);
        assertEquals(1.5, modReport.maxEdgeStretch(), 1e-5);
        assertEquals(Math.log(1.5) / Math.log(2.0), modReport.maxStrain(), 1e-5);
        assertEquals(1, modReport.highStrainTriangles());
        assertFalse(modReport.hasProblem(McpEvaluatedMeshQuality.Thresholds.defaults()));
    }

    @Test
    void equilateralTriangleHas60DegreeMinAngleAndUnityAspectRatio() {
        final float h = (float) (Math.sqrt(3.0) / 2.0);
        final float[] rest = {0f, 0f, 1f, 0f, 0.5f, h};
        final int[] indices = {0, 1, 2};

        final var report = McpEvaluatedMeshQuality.evaluateMesh(
                "mesh-eq", "Equilateral", rest, rest, indices, McpEvaluatedMeshQuality.Thresholds.defaults(), 4, null);

        assertEquals(60.0, report.minAngleDegrees(), 1e-3);
        assertEquals(1.0, report.maxAspectRatio(), 1e-3);
    }

    @Test
    void worstTriangleIndicesRespectsCapAndRanksFlippedBeforeDegenerateBeforeStretch() {
        // 3 triangles: tri 0 = 3x stretched, tri 1 = degenerate, tri 2 = flipped
        final float[] rest = {
            0f, 0f, 1f, 0f, 0f, 1f, // tri 0
            10f, 0f, 11f, 0f, 10f, 1f, // tri 1
            20f, 0f, 21f, 0f, 20f, 1f // tri 2
        };
        final float[] eval = {
            0f, 0f, 3f, 0f, 0f, 1f, // tri 0: stretched
            10f, 0f, 11f, 0f, 10.5f, 0f, // tri 1: degenerate
            20f, 0f, 20f, 1f, 21f, 0f // tri 2: flipped
        };
        final int[] indices = {0, 1, 2, 3, 4, 5, 6, 7, 8};

        final var report = McpEvaluatedMeshQuality.evaluateMesh(
                "mesh-rank", "Rank", eval, rest, indices, McpEvaluatedMeshQuality.Thresholds.defaults(), 2, null);

        assertEquals(List.of(2, 1), report.worstTriangleIndices());
    }

    @Test
    void sliverTriangleTriggersHasProblemViaMinAngleAndMaxAspectRatioWithoutFlipOrStretch() {
        // Rest triangle is already very thin (base 100, height 1.5 -> minAngle ~ 1.7 deg, aspect > 20),
        // evaluated identically so flipped=0, degenerate=0, maxEdgeStretch=1.0, strain=0.0.
        final float[] rest = {0f, 0f, 100f, 0f, 50f, 1.5f};
        final int[] indices = {0, 1, 2};
        final var thresholds = new McpEvaluatedMeshQuality.Thresholds(2.5, 1e-5, 5.0, 20.0);

        final var report =
                McpEvaluatedMeshQuality.evaluateMesh("mesh-sliver", "Sliver", rest, rest, indices, thresholds, 4, null);

        assertEquals(0, report.flippedTriangles());
        assertEquals(0, report.degenerateTriangles());
        assertEquals(1.0, report.maxEdgeStretch(), 1e-6);
        assertTrue(report.minAngleDegrees() < 5.0, "Expected minAngle < 5 deg, got " + report.minAngleDegrees());
        assertTrue(report.maxAspectRatio() > 20.0, "Expected aspectRatio > 20, got " + report.maxAspectRatio());
        assertTrue(report.hasProblem(thresholds), "Sliver triangle must trigger hasProblem");
        assertEquals(List.of(0), report.worstTriangleIndices());
    }
}
