package dev.turboism.plugin.turbomesh.algorithm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshEngine;
import dev.turboism.plugin.declarativemesh.DeclarativeMeshEngine.SolveResult;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.ConcentricRadialSpec;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.ContourOffsetGridSpec;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.CropUvPoint;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.DensityRegion;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.FeatureAnchoredPatchSpec;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.MedialAxisStripSpec;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.TopologyPrimitive;
import dev.turboism.plugin.declarativemesh.geometry.DistanceField;
import dev.turboism.plugin.declarativemesh.geometry.MeshTopologyValidator.QualityReport;
import dev.turboism.plugin.declarativemesh.geometry.SilhouetteAnalyzer;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshRequest;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.CancellationToken;
import dev.turboism.sdk.plugin.TaskCanceledException;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;
import org.junit.jupiter.api.Test;

final class DeclarativeMeshEngineTest {

    private static final int OPAQUE_WHITE = 0xFFFFFFFF;
    private static final double OUTER_MARGIN_PX = 2.0;
    private static final double VALLEY_CLEARANCE_PX = 6.0;
    private static final double MIN_COVERAGE_RATIO = 0.99;

    @Test
    void concentricRadialHandlesThirtyTwoPetalSerratedFlowerWithoutBridgingValleys() {
        final int size = 256;
        final double cx = 128.0;
        final double cy = 128.0;
        final int petals = 32;
        final double outerR = 104.0;
        final double innerR = 52.0;
        final int[] argb = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                final double dx = (x + 0.5) - cx;
                final double dy = (y + 0.5) - cy;
                final double r = Math.hypot(dx, dy);
                final double theta = Math.atan2(dy, dx);
                // Sharp serrated 32-petal profile with deep concave valleys between adjacent tips.
                final double wave = 0.5 + 0.5 * Math.cos(petals * theta);
                final double sharpWave = Math.pow(wave, 1.8);
                final double boundaryR = innerR + (outerR - innerR) * sharpWave;
                if (r <= boundaryR) {
                    argb[y * size + x] = OPAQUE_WHITE;
                }
            }
        }
        final TexturePixels texture = fullTexture(size, size, argb);
        final ArtMeshGeometry existing = fullQuadGeometry(size, size, false);

        final DeclarativeMeshRecipe recipe = new DeclarativeMeshRecipe(
                DeclarativeMeshRecipe.SCHEMA_VERSION_V1,
                TopologyPrimitive.CONCENTRIC_RADIAL,
                OUTER_MARGIN_PX,
                16,
                2048,
                new ConcentricRadialSpec(null, List.of(0.30, 0.62, 0.85), 1080, 0.05, 4.0, 32, 1.5, true),
                null,
                null,
                null);

        final SolveResult solved = DeclarativeMeshEngine.solve(existing, texture, recipe);
        assertCleanManifold(solved, "32-petal serrated flower");
        assertTrue(
                solved.quality().opaqueCoverageRatio() >= MIN_COVERAGE_RATIO,
                "Outer anti-clipping margin must enclose nearly all raw non-zero alpha pixels, got "
                        + solved.quality().opaqueCoverageRatio());

        final int illegalValleyPixels = countCoveredDeepExteriorPixels(solved, OUTER_MARGIN_PX + VALLEY_CLEARANCE_PX);
        assertEquals(
                0,
                illegalValleyPixels,
                "Constrained Delaunay clipping must not bridge triangles across deep concave petal valleys");

        final SilhouetteAnalyzer.SilhouetteSummary summary = SilhouetteAnalyzer.analyze(solved.context());
        assertTrue(
                summary.estimatedPeakCount() >= 24,
                "Polar envelope should detect sharp petal peaks, got " + summary.estimatedPeakCount());
        assertEquals(TopologyPrimitive.CONCENTRIC_RADIAL, summary.suggestedTopology());
    }

    @Test
    void concentricRadialAdaptsToPerspectiveEllipticalFlower() {
        final int w = 260;
        final int h = 180;
        final double cx = 130.0;
        final double cy = 90.0;
        final int petals = 12;
        final int[] argb = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                final double nx = ((x + 0.5) - cx) / 1.0;
                final double ny = ((y + 0.5) - cy) / 0.58;
                final double r = Math.hypot(nx, ny);
                final double theta = Math.atan2(ny, nx);
                final double boundary = 50.0 + 48.0 * Math.pow(0.5 + 0.5 * Math.cos(petals * theta), 1.5);
                if (r <= boundary) {
                    argb[y * w + x] = OPAQUE_WHITE;
                }
            }
        }
        final SolveResult solved = DeclarativeMeshEngine.solve(
                fullQuadGeometry(w, h, false),
                fullTexture(w, h, argb),
                new DeclarativeMeshRecipe(
                        1,
                        TopologyPrimitive.CONCENTRIC_RADIAL,
                        OUTER_MARGIN_PX,
                        16,
                        2048,
                        ConcentricRadialSpec.defaults(),
                        null,
                        null,
                        null));
        assertCleanManifold(solved, "Perspective elliptical flower");
        assertTrue(solved.quality().opaqueCoverageRatio() >= MIN_COVERAGE_RATIO);
        assertEquals(0, countCoveredDeepExteriorPixels(solved, OUTER_MARGIN_PX + VALLEY_CLEARANCE_PX));
    }

    @Test
    void medialAxisStripHandlesCurvedRibbonTiltedOverFortyFiveDegrees() {
        final int size = 256;
        final int[] argb = new int[size * size];
        final double angleRad = Math.toRadians(55.0);
        final double cosA = Math.cos(angleRad);
        final double sinA = Math.sin(angleRad);
        final double cx = 128.0;
        final double cy = 128.0;
        final double halfLen = 96.0;
        final double halfWidth = 14.0;
        final double curveAmp = 24.0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                final double dx = (x + 0.5) - cx;
                final double dy = (y + 0.5) - cy;
                // Rotate into ribbon frame (u along 55 deg axis, v lateral) with curved S-bend.
                final double u = dx * cosA + dy * sinA;
                final double v = -dx * sinA + dy * cosA;
                if (Math.abs(u) <= halfLen) {
                    final double bend = curveAmp * Math.sin(Math.PI * u / (halfLen * 1.15));
                    if (Math.abs(v - bend) <= halfWidth) {
                        argb[y * size + x] = OPAQUE_WHITE;
                    }
                }
            }
        }
        final TexturePixels texture = fullTexture(size, size, argb);
        final ArtMeshGeometry existing = fullQuadGeometry(size, size, false);

        final DeclarativeMeshRecipe recipe = new DeclarativeMeshRecipe(
                1,
                TopologyPrimitive.MEDIAL_AXIS_STRIP,
                OUTER_MARGIN_PX,
                16,
                2048,
                null,
                new MedialAxisStripSpec(18, List.of(-1.0, -0.5, 0.0, 0.5, 1.0), 3, 0.0),
                null,
                null);

        final SolveResult solved = DeclarativeMeshEngine.solve(existing, texture, recipe);
        assertCleanManifold(solved, "55-degree curved ribbon");
        assertTrue(
                solved.quality().opaqueCoverageRatio() >= MIN_COVERAGE_RATIO,
                "Ribbon strip with anti-clipping margin must enclose raw alpha pixels, got "
                        + solved.quality().opaqueCoverageRatio());
        assertEquals(
                0,
                countCoveredDeepExteriorPixels(solved, OUTER_MARGIN_PX + VALLEY_CLEARANCE_PX),
                "Curved ribbon must not bridge concave exterior background");

        final SilhouetteAnalyzer.SilhouetteSummary summary = SilhouetteAnalyzer.analyze(solved.context());
        assertEquals(TopologyPrimitive.MEDIAL_AXIS_STRIP, summary.suggestedTopology());
    }

    @Test
    void contourOffsetGridClipsConcaveSkirtNotchAndWrapsOuterMargin() {
        final int w = 240;
        final int h = 220;
        final int[] argb = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                final double px = x + 0.5;
                final double py = y + 0.5;
                // Trapezoidal skirt silhouette spanning y in [30, 190].
                if (py >= 30.0 && py <= 190.0) {
                    final double t = (py - 30.0) / 160.0;
                    final double halfSpan = 42.0 + 56.0 * t;
                    if (Math.abs(px - 120.0) <= halfSpan) {
                        // Carve a deep triangular concave notch out of the bottom hem.
                        final double notchHalfW = Math.max(0.0, (py - 115.0) * 0.48);
                        if (py > 115.0 && Math.abs(px - 120.0) < notchHalfW) {
                            continue;
                        }
                        argb[y * w + x] = OPAQUE_WHITE;
                    }
                }
            }
        }
        final SolveResult solved = DeclarativeMeshEngine.solve(
                fullQuadGeometry(w, h, false),
                fullTexture(w, h, argb),
                new DeclarativeMeshRecipe(
                        1,
                        TopologyPrimitive.CONTOUR_OFFSET_GRID,
                        OUTER_MARGIN_PX,
                        16,
                        2048,
                        null,
                        null,
                        new ContourOffsetGridSpec(14.0, 18.0, 1, 3, 1.5),
                        null));
        assertCleanManifold(solved, "Skirt panel with deep concave notch");
        assertTrue(solved.quality().opaqueCoverageRatio() >= MIN_COVERAGE_RATIO);
        assertEquals(
                0,
                countCoveredDeepExteriorPixels(solved, OUTER_MARGIN_PX + VALLEY_CLEARANCE_PX),
                "Skirt mesh must not bridge across its concave hem notch");
    }

    @Test
    void featureAnchoredPatchRefinesDensityInsideNormalizedRoi() {
        final int size = 220;
        final int[] argb = new int[size * size];
        for (int y = 25; y < 195; y++) {
            for (int x = 25; x < 195; x++) {
                argb[y * size + x] = OPAQUE_WHITE;
            }
        }
        final DensityRegion roi = new DensityRegion(0.15, 0.15, 0.45, 0.45, 3.0, false);
        final List<CropUvPoint> crease = List.of(new CropUvPoint(0.20, 0.30), new CropUvPoint(0.80, 0.70));
        final DeclarativeMeshRecipe recipe = new DeclarativeMeshRecipe(
                1,
                TopologyPrimitive.FEATURE_ANCHORED_PATCH,
                OUTER_MARGIN_PX,
                16,
                2048,
                null,
                null,
                null,
                new FeatureAnchoredPatchSpec(
                        new ContourOffsetGridSpec(20.0, 24.0, 1, 2, 1.5), List.of(roi), List.of(crease)));

        final SolveResult solved =
                DeclarativeMeshEngine.solve(fullQuadGeometry(size, size, false), fullTexture(size, size, argb), recipe);
        assertCleanManifold(solved, "Feature-anchored patch");
        assertTrue(solved.quality().opaqueCoverageRatio() >= MIN_COVERAGE_RATIO);

        int insideRoi = 0;
        int insideOppositeCorner = 0;
        final CoordinateFrames frames = solved.context().frames();
        for (final Point2 local : solved.cropLocalVertices()) {
            final Point2 uv = frames.cropLocalToCropUv(local.x(), local.y());
            if (uv.x() >= 0.15 && uv.x() <= 0.45 && uv.y() >= 0.15 && uv.y() <= 0.45) {
                insideRoi++;
            } else if (uv.x() >= 0.55 && uv.x() <= 0.85 && uv.y() >= 0.55 && uv.y() <= 0.85) {
                insideOppositeCorner++;
            }
        }
        assertTrue(
                insideRoi > insideOppositeCorner,
                "Dense ROI must contain more vertices than an equal-area baseline quadrant ("
                        + insideRoi
                        + " vs "
                        + insideOppositeCorner
                        + ")");
    }

    @Test
    void atlasIsolationIgnoresNeighbourTileAndMaintainsCcwWithYFlip() {
        final int atlasSize = 256;
        final int[] argb = new int[atlasSize * atlasSize];
        // Target tile in top-left quadrant: circle centered at (64, 64), radius 42.
        for (int y = 0; y < 128; y++) {
            for (int x = 0; x < 128; x++) {
                if (Math.hypot(x + 0.5 - 64.0, y + 0.5 - 64.0) <= 42.0) {
                    argb[y * atlasSize + x] = OPAQUE_WHITE;
                }
            }
        }
        // Unrelated neighbour tile in bottom-right quadrant that must never contaminate our crop.
        for (int y = 140; y < 245; y++) {
            for (int x = 140; x < 245; x++) {
                argb[y * atlasSize + x] = OPAQUE_WHITE;
            }
        }
        final TexturePixels atlas = fullTexture(atlasSize, atlasSize, argb);
        // Existing mesh covers only UV [0, 0.5]^2 with Y-flipped model coordinates.
        final ArtMeshGeometry subTile = new ArtMeshGeometry(
                List.of(
                        new Point2(0.0F, 128.0F),
                        new Point2(128.0F, 128.0F),
                        new Point2(128.0F, 0.0F),
                        new Point2(0.0F, 0.0F)),
                List.of(new Point2(0.0F, 0.0F), new Point2(0.5F, 0.0F), new Point2(0.5F, 0.5F), new Point2(0.0F, 0.5F)),
                List.of(0, 1, 2, 0, 2, 3));

        final SolveResult solved = DeclarativeMeshEngine.solveAuto(subTile, atlas, OUTER_MARGIN_PX, 16);
        assertCleanManifold(solved, "Atlas sub-tile with Y-flip");
        assertTrue(
                solved.context().frames().cropRect().x()
                                + solved.context().frames().cropRect().width()
                        <= 136,
                "Crop box must remain isolated to target atlas tile");
        for (final Point2 uv : solved.geometry().uvs()) {
            assertTrue(uv.x() <= 0.55F && uv.y() <= 0.55F, "UVs must stay within target tile, got " + uv);
        }
    }

    @Test
    void multiIslandNonAffineMeshExtrapolatesContinuouslyWithoutNonManifoldFolds() {
        final int texSize = 256;
        final int[] argb = new int[texSize * texSize];
        // Primary island in bottom-left UV region (centered at (36, 216), radius 24).
        for (int y = 188; y < 244; y++) {
            for (int x = 8; x < 64; x++) {
                if (Math.hypot(x + 0.5 - 36.0, y + 0.5 - 216.0) <= 24.0) {
                    argb[y * texSize + x] = OPAQUE_WHITE;
                }
            }
        }
        // Secondary small island in top-right UV region mapped to an offset model patch, breaking global affine fit.
        for (int y = 12; y < 32; y++) {
            for (int x = 224; x < 244; x++) {
                if (Math.hypot(x + 0.5 - 234.0, y + 0.5 - 22.0) <= 7.0) {
                    argb[y * texSize + x] = OPAQUE_WHITE;
                }
            }
        }
        final ArtMeshGeometry multiIsland = new ArtMeshGeometry(
                List.of(
                        // Primary island model quad (Y-up model coordinates)
                        new Point2(10.0F, 60.0F),
                        new Point2(62.0F, 60.0F),
                        new Point2(62.0F, 8.0F),
                        new Point2(10.0F, 8.0F),
                        // Secondary distant UV island mapped right next to the primary island in model space
                        new Point2(65.0F, 60.0F),
                        new Point2(85.0F, 60.0F),
                        new Point2(85.0F, 40.0F),
                        new Point2(65.0F, 40.0F)),
                List.of(
                        new Point2(10.0F / texSize, 190.0F / texSize),
                        new Point2(62.0F / texSize, 190.0F / texSize),
                        new Point2(62.0F / texSize, 242.0F / texSize),
                        new Point2(10.0F / texSize, 242.0F / texSize),
                        new Point2(224.0F / texSize, 12.0F / texSize),
                        new Point2(244.0F / texSize, 12.0F / texSize),
                        new Point2(244.0F / texSize, 32.0F / texSize),
                        new Point2(224.0F / texSize, 32.0F / texSize)),
                List.of(0, 1, 2, 0, 2, 3, 4, 5, 6, 4, 6, 7));

        final DeclarativeMeshRecipe radial = DeclarativeMeshRecipe.parseJson("""
                {"schema_version":1,"topology":"concentric_radial","outer_margin_px":2.0,
                 "concentric_radial":{"ring_ratios":[0.35,0.72]}}
                """);
        final SolveResult solved =
                DeclarativeMeshEngine.solve(multiIsland, fullTexture(texSize, texSize, argb), radial);
        assertCleanManifold(solved, "Multi-island non-affine UV mesh");
    }

    @Test
    void hairpinCurvedRibbonFallsBackToSimpleContourWithoutHanging() {
        final int size = 200;
        final int[] argb = new int[size * size];
        // Tight U-shaped hairpin ribbon where unconstrained normal offsets self-intersect at the inner bend.
        for (int y = 24; y < 176; y++) {
            for (int x = 24; x < 176; x++) {
                final double dx = x + 0.5 - 100.0;
                final double dy = y + 0.5 - 120.0;
                final double r = Math.hypot(dx, dy);
                final boolean upperArch = dy <= 0.0 && r >= 22.0 && r <= 54.0;
                final boolean leftLeg = dy > 0.0 && dy <= 52.0 && dx >= -54.0 && dx <= -22.0;
                final boolean rightLeg = dy > 0.0 && dy <= 52.0 && dx >= 22.0 && dx <= 54.0;
                if (upperArch || leftLeg || rightLeg) {
                    argb[y * size + x] = OPAQUE_WHITE;
                }
            }
        }
        final DeclarativeMeshRecipe strip = new DeclarativeMeshRecipe(
                1,
                TopologyPrimitive.MEDIAL_AXIS_STRIP,
                OUTER_MARGIN_PX,
                16,
                2048,
                null,
                new MedialAxisStripSpec(18, List.of(-1.0, 0.0, 1.0), 2, 1.5),
                null,
                null);
        final SolveResult solved =
                DeclarativeMeshEngine.solve(fullQuadGeometry(size, size, false), fullTexture(size, size, argb), strip);
        assertCleanManifold(solved, "Hairpin U-turn ribbon");
        assertTrue(solved.quality().opaqueCoverageRatio() >= MIN_COVERAGE_RATIO);
    }

    @Test
    void semanticAutoMeshAlgorithmPublishesPresetsHandlesJsonOverrideAndRejectsMissingTexture() throws Exception {
        final AutoMeshAlgorithm algorithm = SemanticTopologyAlgorithm.create(bundleLocalization());
        assertEquals(SemanticTopologyAlgorithm.ID, algorithm.id());
        assertFalse(algorithm.presets().isEmpty());
        for (final AlgorithmPreset preset : algorithm.presets()) {
            assertFalse(preset.name().isBlank());
            assertFalse(preset.values().isEmpty());
        }

        final int size = 128;
        final int[] argb = new int[size * size];
        for (int y = 24; y < 104; y++) {
            for (int x = 24; x < 104; x++) {
                if (Math.hypot(x + 0.5 - 64.0, y + 0.5 - 64.0) <= 38.0) {
                    argb[y * size + x] = OPAQUE_WHITE;
                }
            }
        }
        final ArtMeshGeometry quad = translated(fullQuadGeometry(size, size, false), 640.0F, 480.0F);
        final TexturePixels tex = fullTexture(size, size, argb);

        // Auto mode succeeds.
        final AutoMeshResult autoOut = algorithm
                .compute()
                .compute(new AutoMeshRequest("mesh-1", quad, Optional.of(tex), 1, Map.of()), cancellationToken(false));
        final AutoMeshResult.Success success = assertInstanceOf(AutoMeshResult.Success.class, autoOut);
        assertTrue(success.geometry().positions().size() >= 10);
        assertTrue(success.diagnosticSummary().contains("topology="));
        assertSemanticGeometryContract(success.geometry(), size, 640.0F, 480.0F);

        // Explicit Schema v1 JSON recipe override succeeds.
        final String json = """
                {
                  "schema_version": 1,
                  "topology": "concentric_radial",
                  "outer_margin_px": 2.0,
                  "concentric_radial": { "ring_ratios": [0.35, 0.70], "angular_segments": 16 }
                }
                """;
        final AutoMeshResult jsonOut = algorithm
                .compute()
                .compute(
                        new AutoMeshRequest(
                                "mesh-1",
                                quad,
                                Optional.of(tex),
                                1,
                                Map.of(SemanticTopologyAlgorithm.PARAMETER_RECIPE_JSON, json)),
                        cancellationToken(false));
        final AutoMeshResult.Success jsonSuccess = assertInstanceOf(AutoMeshResult.Success.class, jsonOut);
        assertTrue(jsonSuccess.diagnosticSummary().contains("topology=concentric_radial"));

        // Missing texture is cleanly rejected.
        final AutoMeshResult missingTex = algorithm
                .compute()
                .compute(new AutoMeshRequest("mesh-1", quad, Optional.empty(), 1, Map.of()), cancellationToken(false));
        final AutoMeshResult.Rejected noTex = assertInstanceOf(AutoMeshResult.Rejected.class, missingTex);
        assertEquals(SemanticTopologyAlgorithm.REASON_NO_TEXTURE, noTex.reasonCode());

        // Malformed recipe JSON is cleanly rejected.
        final AutoMeshResult badJson = algorithm
                .compute()
                .compute(
                        new AutoMeshRequest(
                                "mesh-1",
                                quad,
                                Optional.of(tex),
                                1,
                                Map.of(SemanticTopologyAlgorithm.PARAMETER_RECIPE_JSON, "{\"topology\":\"unknown\"}")),
                        cancellationToken(false));
        final AutoMeshResult.Rejected badReject = assertInstanceOf(AutoMeshResult.Rejected.class, badJson);
        assertEquals(SemanticTopologyAlgorithm.REASON_PLANNING_FAILED, badReject.reasonCode());

        // Cooperative cancellation returns Cancelled.
        final AutoMeshResult cancelled = algorithm
                .compute()
                .compute(new AutoMeshRequest("mesh-1", quad, Optional.of(tex), 1, Map.of()), cancellationToken(true));
        assertInstanceOf(AutoMeshResult.Cancelled.class, cancelled);
    }

    /**
     * Verifies the semantic result stays in the request's base position space with matching uvs and
     * passes the runtime geometry contract.
     */
    private static void assertSemanticGeometryContract(
            final ArtMeshGeometry geometry, final int rasterSize, final float offsetX, final float offsetY) {
        final List<Point2> positions = geometry.positions();
        final List<Point2> uvs = geometry.uvs();
        final List<Integer> indices = geometry.triangleIndices();
        assertFalse(indices.isEmpty(), "semantic output must carry at least one triangle");
        final boolean[] referenced = new boolean[positions.size()];
        for (int i = 0; i + 2 < indices.size(); i += 3) {
            final int a = indices.get(i);
            final int b = indices.get(i + 1);
            final int c = indices.get(i + 2);
            referenced[a] = true;
            referenced[b] = true;
            referenced[c] = true;
            final Point2 pa = positions.get(a);
            final Point2 pb = positions.get(b);
            final Point2 pc = positions.get(c);
            final double area =
                    Math.abs((pb.x() - pa.x()) * (pc.y() - pa.y()) - (pc.x() - pa.x()) * (pb.y() - pa.y())) * 0.5;
            assertTrue(area > 1.0e-5, "semantic output contains a degenerate triangle: " + area);
        }
        for (int index = 0; index < referenced.length; index++) {
            assertTrue(referenced[index], "semantic output contains unreferenced vertex " + index);
            final Point2 uv = uvs.get(index);
            final Point2 position = positions.get(index);
            assertEquals(offsetX + uv.x() * rasterSize, position.x(), 1.0e-2F, "base x for vertex " + index);
            assertEquals(offsetY + uv.y() * rasterSize, position.y(), 1.0e-2F, "base y for vertex " + index);
        }
    }

    private static ArtMeshGeometry translated(
            final ArtMeshGeometry geometry, final float offsetX, final float offsetY) {
        final List<Point2> shifted = geometry.positions().stream()
                .map(point -> new Point2(point.x() + offsetX, point.y() + offsetY))
                .toList();
        return new ArtMeshGeometry(shifted, geometry.uvs(), geometry.triangleIndices());
    }

    private static void assertCleanManifold(final SolveResult solved, final String label) {
        final QualityReport q = solved.quality();
        assertTrue(q.passed(), label + " failed manifold quality gate: " + q.violations());
        assertEquals(0, q.orphanVertexCount(), label + " must have zero orphan vertices");
        assertEquals(0, q.degenerateTriangleCount(), label + " must have zero degenerate triangles");
        assertEquals(0, q.flippedTriangleCount(), label + " must have zero flipped triangles");
        assertTrue(q.consistentCcwWinding(), label + " must maintain consistent CCW winding");
        assertEquals(0, q.nonManifoldEdgeCount(), label + " must have zero non-manifold edges");
        assertEquals(0, q.duplicateTriangleCount(), label + " must have zero duplicate triangles");
        assertEquals(0, q.selfIntersectingTrianglePairs(), label + " must have zero self-intersecting triangles");
        assertTrue(q.uvBoundsValid(), label + " UVs must stay within [0, 1]");
    }

    /** Counts background pixels far outside the alpha mask that are illegally covered by any mesh triangle. */
    private static int countCoveredDeepExteriorPixels(final SolveResult solved, final double minExteriorDistancePx) {
        final int w = solved.context().width();
        final int h = solved.context().height();
        final double[] distToOpaque =
                DistanceField.distanceToTrue(solved.context().alphaMask(), w, h);
        final boolean[] covered =
                rasterizeTriangles(solved.cropLocalVertices(), solved.geometry().triangleIndices(), w, h);
        int illegal = 0;
        for (int i = 0; i < w * h; i++) {
            if (!solved.context().alphaMask()[i] && distToOpaque[i] > minExteriorDistancePx && covered[i]) {
                illegal++;
            }
        }
        return illegal;
    }

    private static boolean[] rasterizeTriangles(
            final List<Point2> vertices, final List<Integer> indices, final int w, final int h) {
        final boolean[] covered = new boolean[w * h];
        for (int i = 0; i + 2 < indices.size(); i += 3) {
            final Point2 a = vertices.get(indices.get(i));
            final Point2 b = vertices.get(indices.get(i + 1));
            final Point2 c = vertices.get(indices.get(i + 2));
            final double area = (double) (b.x() - a.x()) * (c.y() - a.y()) - (double) (b.y() - a.y()) * (c.x() - a.x());
            if (Math.abs(area) <= 1.0e-8) {
                continue;
            }
            final double sign = area > 0.0 ? 1.0 : -1.0;
            final int minX = Math.max(0, (int) Math.floor(Math.min(a.x(), Math.min(b.x(), c.x()))));
            final int maxX = Math.min(w - 1, (int) Math.ceil(Math.max(a.x(), Math.max(b.x(), c.x()))));
            final int minY = Math.max(0, (int) Math.floor(Math.min(a.y(), Math.min(b.y(), c.y()))));
            final int maxY = Math.min(h - 1, (int) Math.ceil(Math.max(a.y(), Math.max(b.y(), c.y()))));
            for (int y = minY; y <= maxY; y++) {
                final double py = y + 0.5;
                final int row = y * w;
                for (int x = minX; x <= maxX; x++) {
                    final double px = x + 0.5;
                    final double e0 = ((b.x() - a.x()) * (py - a.y()) - (b.y() - a.y()) * (px - a.x())) * sign;
                    final double e1 = ((c.x() - b.x()) * (py - b.y()) - (c.y() - b.y()) * (px - b.x())) * sign;
                    final double e2 = ((a.x() - c.x()) * (py - c.y()) - (a.y() - c.y()) * (px - c.x())) * sign;
                    if (e0 >= -1.0e-4 && e1 >= -1.0e-4 && e2 >= -1.0e-4) {
                        covered[row + x] = true;
                    }
                }
            }
        }
        return covered;
    }

    private static TexturePixels fullTexture(final int w, final int h, final int[] argb) {
        return new TexturePixels(w, h, argb, new double[] {w, 0.0, 0.0, 0.0, h, 0.0});
    }

    private static ArtMeshGeometry fullQuadGeometry(final int w, final int h, final boolean flipY) {
        final List<Point2> pos = flipY
                ? List.of(new Point2(0, h), new Point2(w, h), new Point2(w, 0), new Point2(0, 0))
                : List.of(new Point2(0, 0), new Point2(w, 0), new Point2(w, h), new Point2(0, h));
        final List<Point2> uvs = List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1));
        return new ArtMeshGeometry(pos, uvs, List.of(0, 1, 2, 0, 2, 3));
    }

    private static CancellationToken cancellationToken(final boolean cancelled) {
        return new CancellationToken() {
            @Override
            public boolean isCancellationRequested() {
                return cancelled;
            }

            @Override
            public void checkCanceled() {
                if (cancelled) {
                    throw new TaskCanceledException("cancelled in test");
                }
            }
        };
    }

    private static PluginLocalization bundleLocalization() {
        final ResourceBundle bundle = ResourceBundle.getBundle("META-INF/turboism/i18n/messages", Locale.ENGLISH);
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return bundle.getString(key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(bundle.getString(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return bundle.containsKey(key);
            }
        };
    }
}
