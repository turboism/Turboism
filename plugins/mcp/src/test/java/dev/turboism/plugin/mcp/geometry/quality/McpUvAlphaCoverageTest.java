package dev.turboism.plugin.mcp.geometry.quality;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.psd.UvAlphaCoverageEvaluator;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

final class McpUvAlphaCoverageTest {

    private static final ModelId MODEL = new ModelId("model-1");

    @Test
    void fullCoverageOnModelImageProducesZeroUncoveredAndNoFindings() {
        final int[] argb = solidArgb(16, 16, 0xFF336699);
        final TexturePixels pixels = new TexturePixels(16, 16, argb);
        final ArtMeshGeometry quad = quad(0f, 0f, 1f, 1f);

        final McpUvAlphaCoverage.Report report = McpUvAlphaCoverage.analyze(
                quad, Optional.of(pixels), modelImage("mesh-1", "img-1"), McpUvAlphaCoverage.Thresholds.defaults(), 24);

        assertEquals(McpUvAlphaCoverage.Status.ANALYZED, report.status());
        assertEquals(McpUvAlphaCoverage.CoverageScope.MODEL_IMAGE_FULL, report.coverageScope());
        assertEquals(8, report.alphaThreshold());
        assertEquals(1, report.pixelStep());
        assertEquals(256, report.sampledPixels());
        assertEquals(256, report.opaquePixels());
        assertEquals(256, report.coveredPixels());
        assertEquals(0, report.transparentCoveredPixels());
        assertEquals(0, report.uncoveredOpaquePixels());
        assertEquals(0.0, report.uncoveredOpaqueFraction(), 1e-9);
        assertEquals(0.0, report.transparentCoverageFraction(), 1e-9);
        assertEquals(0, report.outOfBoundsTriangles());
        assertTrue(report.scanlinesTested() > 0);
        assertTrue(report.pixelCellsTested() >= report.sampledPixels());
        assertEquals(0, report.findingCount());
        assertTrue(report.findings().isEmpty());
        assertTrue(McpJsonSchema.validates(report.toSummaryMap(), McpUvAlphaCoverage.summarySchema()));
    }

    @Test
    void missingCornerTriangleDetectsUncoveredOpaquePixels() {
        final int[] argb = solidArgb(16, 16, 0xFFFF0000);
        final TexturePixels pixels = new TexturePixels(16, 16, argb);
        // Only lower-right half of the quad (1 triangle instead of 2) -> half the pixels uncovered
        final ArtMeshGeometry halfQuad = new ArtMeshGeometry(
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f)),
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f)),
                List.of(0, 1, 2));

        final McpUvAlphaCoverage.Report report = McpUvAlphaCoverage.analyze(
                halfQuad,
                Optional.of(pixels),
                modelImage("mesh-1", "img-1"),
                McpUvAlphaCoverage.Thresholds.defaults(),
                24);

        assertEquals(McpUvAlphaCoverage.Status.ANALYZED, report.status());
        assertTrue(report.uncoveredOpaquePixels() >= 100 && report.uncoveredOpaquePixels() <= 140);
        assertEquals((double) report.uncoveredOpaquePixels() / 256.0, report.uncoveredOpaqueFraction(), 1e-9);
        assertTrue(codes(report).contains("UNCOVERED_OPAQUE_PIXELS"));
        assertEquals(0, report.outOfBoundsTriangles());
    }

    @Test
    void oversizedTransparentMarginDetectsExcessiveTransparentCoverage() {
        // 16x16 image with only a 4x4 opaque square in the center (16/256 = 6.25% opaque, 93.75% transparent)
        final int[] argb = new int[16 * 16];
        fillRect(argb, 16, 6, 6, 10, 10, 0xFF00FF00);
        final TexturePixels pixels = new TexturePixels(16, 16, argb);
        final ArtMeshGeometry fullQuad = quad(0f, 0f, 1f, 1f);

        final McpUvAlphaCoverage.Report report = McpUvAlphaCoverage.analyze(
                fullQuad,
                Optional.of(pixels),
                modelImage("mesh-1", "img-1"),
                McpUvAlphaCoverage.Thresholds.defaults(),
                24);

        assertEquals(McpUvAlphaCoverage.Status.ANALYZED, report.status());
        assertEquals(16, report.opaquePixels());
        assertEquals(0, report.uncoveredOpaquePixels());
        assertEquals(240, report.transparentCoveredPixels());
        assertEquals(240.0 / 256.0, report.transparentCoverageFraction(), 1e-9);
        assertEquals(Set.of("EXCESSIVE_TRANSPARENT_COVERAGE"), codes(report));
    }

    @Test
    void outOfBoundsUvVerticesProduceStructuredFindingWithTriangleIndex() {
        final int[] argb = solidArgb(16, 16, 0xFFFFFFFF);
        final TexturePixels pixels = new TexturePixels(16, 16, argb);
        final ArtMeshGeometry oob = new ArtMeshGeometry(
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f)),
                List.of(new Point2(0f, 0f), new Point2(1.25f, 0f), new Point2(1f, 1f), new Point2(0f, 1f)),
                List.of(0, 1, 2, 0, 2, 3));

        final McpUvAlphaCoverage.Report report = McpUvAlphaCoverage.analyze(
                oob, Optional.of(pixels), modelImage("mesh-1", "img-1"), McpUvAlphaCoverage.Thresholds.defaults(), 24);

        assertEquals(1, report.outOfBoundsTriangles());
        final Map<String, Object> finding = report.findings().stream()
                .filter(f -> "UV_OUT_OF_BOUNDS".equals(f.get("code")))
                .findFirst()
                .orElseThrow();
        assertEquals("uv", finding.get("scope"));
        assertEquals(0, finding.get("triangleIndex"));
        assertEquals(List.of(0, 1, 2), finding.get("indices"));
        assertEquals(0.25, ((Number) finding.get("observed")).doubleValue(), 1e-6);
        assertEquals(0.0, ((Number) finding.get("threshold")).doubleValue(), 1e-9);
    }

    @Test
    void nonIdentityUvToPixelAffineAlignsWithMipmapPaddedRaster() {
        // Simulate a 100x80 raster inside a 128x128 mipmap-padded cached canvas with an offset:
        // u in [0.1, 0.725] maps to px in [0, 100], v in [0.2, 0.825] maps to py in [0, 80]
        final int width = 100;
        final int height = 80;
        final int[] argb = solidArgb(width, height, 0xFF112233);
        final double scaleX = width / 0.625;
        final double scaleY = height / 0.625;
        final double offsetX = -0.1 * scaleX;
        final double offsetY = -0.2 * scaleY;
        final double[] uvToPixel = new double[] {scaleX, 0.0, offsetX, 0.0, scaleY, offsetY};
        final TexturePixels pixels = new TexturePixels(width, height, argb, uvToPixel);
        final ArtMeshGeometry paddedQuad = quad(0.1f, 0.2f, 0.725f, 0.825f);

        final McpUvAlphaCoverage.Report report = McpUvAlphaCoverage.analyze(
                paddedQuad,
                Optional.of(pixels),
                modelImage("mesh-padded", "img-padded"),
                McpUvAlphaCoverage.Thresholds.defaults(),
                24);

        assertEquals(McpUvAlphaCoverage.Status.ANALYZED, report.status());
        assertEquals(0, report.uncoveredOpaquePixels());
        assertEquals(0, report.outOfBoundsTriangles());
        assertEquals(0.0, report.uncoveredOpaqueFraction(), 1e-9);
        assertEquals(0.0, report.transparentCoverageFraction(), 1e-9);
        assertEquals(0, report.findingCount());
    }

    @Test
    void textureAtlasRegionIsolatesCoverageToPaddedUvBounds() {
        // 64x64 atlas with two separate opaque parts:
        // Part A at [4..20, 4..20], Part B at [40..60, 40..60].
        final int[] argb = new int[64 * 64];
        fillRect(argb, 64, 4, 4, 20, 20, 0xFFFF0000);
        fillRect(argb, 64, 40, 40, 60, 60, 0xFF0000FF);
        final TexturePixels atlas = new TexturePixels(64, 64, argb);
        final ArtMeshGeometry partAMesh = quad(4f / 64f, 4f / 64f, 20f / 64f, 20f / 64f);

        final McpUvAlphaCoverage.Report report = McpUvAlphaCoverage.analyze(
                partAMesh,
                Optional.of(atlas),
                atlasRegion("part-a", "atlas-0"),
                McpUvAlphaCoverage.Thresholds.defaults(),
                24);

        assertEquals(McpUvAlphaCoverage.Status.ANALYZED, report.status());
        assertEquals(McpUvAlphaCoverage.CoverageScope.ATLAS_UV_BOUNDS, report.coverageScope());
        assertEquals(16 * 16, report.opaquePixels(), "Part B pixels elsewhere on atlas must not be counted");
        assertEquals(0, report.uncoveredOpaquePixels());
        assertEquals(0.0, report.uncoveredOpaqueFraction(), 1e-9);
        assertEquals(0, report.findingCount());
    }

    @Test
    void downsamplesLargeTextureToAtMost256LongestSide() {
        final int width = 512;
        final int height = 256;
        final int[] argb = solidArgb(width, height, 0xFF888888);
        final TexturePixels pixels = new TexturePixels(width, height, argb);

        final McpUvAlphaCoverage.Report report = McpUvAlphaCoverage.analyze(
                quad(0f, 0f, 1f, 1f),
                Optional.of(pixels),
                modelImage("mesh-big", "img-big"),
                McpUvAlphaCoverage.Thresholds.defaults(),
                24);

        assertEquals(2, report.pixelStep());
        assertEquals(256 * 128, report.sampledPixels());
        assertEquals(0, report.uncoveredOpaquePixels());
        assertEquals(0, report.findingCount());
    }

    @Test
    void unavailableTextureReturnsStructuredSkippedStatus() {
        final McpUvAlphaCoverage.Report report = McpUvAlphaCoverage.analyze(
                quad(0f, 0f, 1f, 1f),
                Optional.empty(),
                modelImage("mesh-1", "img-1"),
                McpUvAlphaCoverage.Thresholds.defaults(),
                24);

        assertEquals(McpUvAlphaCoverage.Status.TEXTURE_UNAVAILABLE, report.status());
        assertTrue(report.textureUnavailable());
        assertEquals(0, report.sampledPixels());
        assertEquals(0, report.findingCount());
        assertTrue(McpJsonSchema.validates(report.toSummaryMap(), McpUvAlphaCoverage.summarySchema()));
    }

    @Test
    void pixelCellBudgetExhaustionStopsImmediatelyAndMarksBudgetExceeded() {
        final int[] argb = solidArgb(64, 64, 0xFFFFFFFF);
        final TexturePixels pixels = new TexturePixels(64, 64, argb);
        final List<Integer> manyTriangles = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            manyTriangles.addAll(List.of(0, 1, 2, 0, 2, 3));
        }
        final ArtMeshGeometry dense = new ArtMeshGeometry(
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f)),
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f)),
                manyTriangles);

        final long tinyBudget = 25L;
        final McpUvAlphaCoverage.Report report = McpUvAlphaCoverage.analyze(
                dense,
                Optional.of(pixels),
                modelImage("mesh-dense", "img-dense"),
                McpUvAlphaCoverage.Thresholds.defaults(),
                24,
                tinyBudget);

        assertEquals(McpUvAlphaCoverage.Status.BUDGET_EXCEEDED, report.status());
        assertTrue(report.budgetExceeded());
        assertEquals(tinyBudget, report.pixelCellsTested());
        assertEquals(1L, report.scanlinesTested());
        assertTrue(McpJsonSchema.validates(report.toSummaryMap(), McpUvAlphaCoverage.summarySchema()));
    }

    @Test
    void skipsOutOfBoundsTriangleVertexIndicesCleanly() {
        final int[] argb = solidArgb(16, 16, 0xFF336699);
        final TexturePixels pixels = new TexturePixels(16, 16, argb);
        final List<Point2> uvs =
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f));
        // Mix malformed triangles (-1, 99) with valid triangles (0,1,2) and (0,2,3)
        final List<Integer> malformedIndices = List.of(-1, 1, 2, 0, 99, 2, 0, 1, 2, 0, 2, 3);

        final McpUvAlphaCoverage.Report modelReport = McpUvAlphaCoverage.analyze(
                uvs,
                malformedIndices,
                Optional.of(pixels),
                modelImage("mesh-malformed", "img-1"),
                McpUvAlphaCoverage.Thresholds.defaults(),
                24,
                McpUvAlphaCoverage.DEFAULT_PIXEL_TEST_BUDGET);
        assertEquals(McpUvAlphaCoverage.Status.ANALYZED, modelReport.status());
        assertEquals(0, modelReport.uncoveredOpaquePixels());
        assertEquals(0, modelReport.outOfBoundsTriangles());

        final McpUvAlphaCoverage.Report atlasReport = McpUvAlphaCoverage.analyze(
                uvs,
                malformedIndices,
                Optional.of(pixels),
                atlasRegion("mesh-malformed", "atlas-0"),
                McpUvAlphaCoverage.Thresholds.defaults(),
                24,
                McpUvAlphaCoverage.DEFAULT_PIXEL_TEST_BUDGET);
        assertEquals(McpUvAlphaCoverage.Status.ANALYZED, atlasReport.status());
        assertEquals(McpUvAlphaCoverage.CoverageScope.ATLAS_UV_BOUNDS, atlasReport.coverageScope());
        assertEquals(0, atlasReport.uncoveredOpaquePixels());
        assertEquals(0, atlasReport.outOfBoundsTriangles());
    }

    @Test
    void rejectsInvalidThresholds() {
        assertThrows(IllegalArgumentException.class, () -> new McpUvAlphaCoverage.Thresholds(0, 0.01, 0.35));
        assertThrows(IllegalArgumentException.class, () -> new McpUvAlphaCoverage.Thresholds(256, 0.01, 0.35));
        assertThrows(IllegalArgumentException.class, () -> new McpUvAlphaCoverage.Thresholds(8, -0.01, 0.35));
        assertThrows(IllegalArgumentException.class, () -> new McpUvAlphaCoverage.Thresholds(8, 0.01, 1.01));
        assertThrows(IllegalArgumentException.class, () -> new McpUvAlphaCoverage.Thresholds(8, Double.NaN, 0.35));
        assertThrows(
                IllegalArgumentException.class, () -> McpUvAlphaCoverage.Thresholds.parse(Map.of("unknownField", 1)));
    }

    @Test
    void matchesSharedPsdEvaluatorAcrossScopesDegenerateTrianglesAndBudgetExhaustion() {
        final McpUvAlphaCoverage.Thresholds thresholds = McpUvAlphaCoverage.Thresholds.defaults();

        // 1. MODEL_IMAGE_FULL with partial opaque region + transparent margin
        final int[] modelArgb = new int[32 * 32];
        fillRect(modelArgb, 32, 4, 4, 24, 24, 0xFF44AA88);
        final TexturePixels modelTex = new TexturePixels(32, 32, modelArgb);
        final ArtMeshGeometry partialMesh = quad(0f, 0f, 0.75f, 0.75f);
        assertMatchesSharedEvaluator(
                "mesh-model",
                partialMesh,
                modelTex,
                modelImage("mesh-model", "img-1"),
                UvAlphaCoverageEvaluator.CoverageScope.MODEL_IMAGE_FULL,
                thresholds,
                McpUvAlphaCoverage.DEFAULT_PIXEL_TEST_BUDGET);

        // 2. ATLAS_UV_BOUNDS with separate opaque island elsewhere in the atlas
        final int[] atlasArgb = new int[64 * 64];
        fillRect(atlasArgb, 64, 6, 6, 18, 18, 0xFFFF0000);
        fillRect(atlasArgb, 64, 40, 40, 58, 58, 0xFF0000FF);
        final TexturePixels atlasTex = new TexturePixels(64, 64, atlasArgb);
        final ArtMeshGeometry atlasMesh = quad(4f / 64f, 4f / 64f, 20f / 64f, 20f / 64f);
        assertMatchesSharedEvaluator(
                "mesh-atlas",
                atlasMesh,
                atlasTex,
                atlasRegion("mesh-atlas", "atlas-0"),
                UvAlphaCoverageEvaluator.CoverageScope.ATLAS_UV_BOUNDS,
                thresholds,
                McpUvAlphaCoverage.DEFAULT_PIXEL_TEST_BUDGET);

        // 3. Degenerate (zero-area) triangle
        final List<Point2> collinear = List.of(new Point2(0f, 0f), new Point2(0.5f, 0.5f), new Point2(1f, 1f));
        final ArtMeshGeometry degenerateMesh = new ArtMeshGeometry(collinear, collinear, List.of(0, 1, 2));
        assertMatchesSharedEvaluator(
                "mesh-degenerate",
                degenerateMesh,
                modelTex,
                modelImage("mesh-degenerate", "img-1"),
                UvAlphaCoverageEvaluator.CoverageScope.MODEL_IMAGE_FULL,
                thresholds,
                McpUvAlphaCoverage.DEFAULT_PIXEL_TEST_BUDGET);

        // 4. BUDGET_EXCEEDED
        assertMatchesSharedEvaluator(
                "mesh-budget",
                partialMesh,
                modelTex,
                modelImage("mesh-budget", "img-1"),
                UvAlphaCoverageEvaluator.CoverageScope.MODEL_IMAGE_FULL,
                thresholds,
                25L);
    }

    private static void assertMatchesSharedEvaluator(
            final String meshId,
            final ArtMeshGeometry geometry,
            final TexturePixels pixels,
            final Optional<ArtMeshTextureInput> textureInput,
            final UvAlphaCoverageEvaluator.CoverageScope expectedScope,
            final McpUvAlphaCoverage.Thresholds thresholds,
            final long budget) {
        final McpUvAlphaCoverage.Report mcpReport =
                McpUvAlphaCoverage.analyze(geometry, Optional.of(pixels), textureInput, thresholds, 24, budget);
        final UvAlphaCoverageEvaluator.MeshReport psdReport = UvAlphaCoverageEvaluator.analyzeMesh(
                new ArtMeshId(meshId),
                geometry,
                pixels,
                expectedScope,
                thresholds.alphaThreshold(),
                thresholds.maximumUncoveredOpaqueFraction(),
                budget);
        final UvAlphaCoverageEvaluator.RasterMetrics rasterMetrics = UvAlphaCoverageEvaluator.evaluateRaster(
                geometry, pixels, expectedScope, thresholds.alphaThreshold(), budget);

        assertEquals(psdReport.status().name(), mcpReport.status().name());
        assertEquals(psdReport.coverageScope().name(), mcpReport.coverageScope().name());
        assertEquals(psdReport.sampledPixels(), mcpReport.sampledPixels());
        assertEquals(psdReport.coveredPixels(), mcpReport.coveredPixels());
        assertEquals(psdReport.opaquePixels(), mcpReport.opaquePixels());
        assertEquals(psdReport.uncoveredOpaquePixels(), mcpReport.uncoveredOpaquePixels());
        assertEquals(psdReport.uncoveredOpaqueFraction(), mcpReport.uncoveredOpaqueFraction(), 1e-12);
        assertEquals(psdReport.pixelCellsTested(), mcpReport.pixelCellsTested());
        assertEquals(rasterMetrics.pixelStep(), mcpReport.pixelStep());
        assertEquals(rasterMetrics.transparentCoveredPixels(), mcpReport.transparentCoveredPixels());
        assertEquals(rasterMetrics.scanlinesTested(), mcpReport.scanlinesTested());
        assertEquals(rasterMetrics.budgetExceeded(), mcpReport.budgetExceeded());
    }

    private static ArtMeshGeometry quad(final float u0, final float v0, final float u1, final float v1) {
        final List<Point2> pts =
                List.of(new Point2(u0, v0), new Point2(u1, v0), new Point2(u1, v1), new Point2(u0, v1));
        return new ArtMeshGeometry(pts, pts, List.of(0, 1, 2, 0, 2, 3));
    }

    private static int[] solidArgb(final int width, final int height, final int color) {
        final int[] argb = new int[width * height];
        Arrays.fill(argb, color);
        return argb;
    }

    private static void fillRect(
            final int[] argb,
            final int width,
            final int x0,
            final int y0,
            final int x1,
            final int y1,
            final int color) {
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                argb[y * width + x] = color;
            }
        }
    }

    private static Optional<ArtMeshTextureInput> modelImage(final String meshId, final String imageId) {
        return Optional.of(new ArtMeshTextureInput(
                new ArtMeshId(meshId),
                MODEL,
                1L,
                ArtMeshTextureInput.Kind.MODEL_IMAGE,
                Optional.of(new ModelImageId(imageId)),
                Optional.empty()));
    }

    private static Optional<ArtMeshTextureInput> atlasRegion(final String meshId, final String atlasId) {
        return Optional.of(new ArtMeshTextureInput(
                new ArtMeshId(meshId),
                MODEL,
                1L,
                ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                Optional.empty(),
                Optional.of(new TextureAtlasId(atlasId))));
    }

    private static Set<String> codes(final McpUvAlphaCoverage.Report report) {
        return report.findings().stream().map(f -> (String) f.get("code")).collect(Collectors.toSet());
    }
}
