package dev.turboism.plugin.mcp.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins the clipping-mask CPU picking bounds rejection and the same-point coverage reuse: coverage
 * must stay identical to the full triangle scan while mask and triangle evaluations drop.
 */
final class McpClippingMaskBufferTest {

    private static final double EXACT = 0.0;
    private static final double MIN_AREA_EPSILON = 1.0e-7;
    private static final int ALPHA_SHIFT = 24;
    private static final int CHANNEL_MASK = 0xFF;
    private static final double CHANNEL_SCALE = 255.0;
    private static final int GRID_COLS = 16;
    private static final int GRID_ROWS = 16;
    private static final int GRID_TRIANGLE_COUNT = GRID_COLS * GRID_ROWS * 2;
    private static final double GRID_SIZE = 4.0;
    private static final int[] QUAD_INDICES = {0, 1, 2, 0, 2, 3};
    private static final int[] TRIANGLE_INDICES = {0, 1, 2};

    /**
     * Four sixteen-by-sixteen masks (512 triangles each) placed in four quadrants: a point far away
     * is outside every mask, so no mask geometry has to be walked at all.
     */
    @Test
    void skipsEveryMaskWhenThePointIsOutsideAllMaskBounds() {
        final Map<String, McpRasterPickTypes.PickMesh> masks = new LinkedHashMap<>();
        final List<String> maskIds = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            final String id = "mask-" + i;
            final double originX = (i % 2) * (GRID_SIZE + 1.0);
            final double originY = (i / 2) * (GRID_SIZE + 1.0);
            final float[] positions = gridPositions(originX, originY);
            masks.put(
                    id,
                    mesh(
                            id,
                            1,
                            i,
                            positions,
                            new float[positions.length],
                            gridIndices(),
                            null,
                            List.of(),
                            false,
                            bounds(positions)));
            maskIds.add(id);
        }
        assertEquals(4 * GRID_TRIANGLE_COUNT, totalTriangleCount(masks), "fixture must be a full-canvas walk");

        McpClippingMaskBuffer.resetSamplingCounts();
        final double outside = McpClippingMaskBuffer.evaluateModelPointRawCoverage(-500.0, -500.0, maskIds, masks);
        assertEquals(0.0, outside, EXACT, "a point outside every mask is fully uncovered");
        assertEquals(
                0L,
                McpClippingMaskBuffer.maskGeometryWalkCount(),
                "a point outside every mask bound must not walk any mask triangle");
        assertEquals(0L, McpClippingMaskBuffer.triangleAreaTestCount(), "no triangle area math may run");

        // Control: the same sampler does walk triangles for a point inside a mask, so the zero above
        // is a rejection rather than an inert counter.
        McpClippingMaskBuffer.resetSamplingCounts();
        final double inside = McpClippingMaskBuffer.evaluateModelPointRawCoverage(2.1, 2.3, List.of("mask-0"), masks);
        assertEquals(1.0, inside, EXACT);
        assertEquals(1L, McpClippingMaskBuffer.maskGeometryWalkCount());
        // Only the cell triangle that covers the point is area-tested: sampling then short-circuits
        // on full alpha instead of touching the other 511 triangles.
        assertEquals(1L, McpClippingMaskBuffer.triangleAreaTestCount(), "one covering triangle, then full alpha");
    }

    /**
     * Without a precomputed mask bound (the 12-argument convenience constructor) the mesh-level
     * rejection is skipped, and the triangle-level rejection alone removes all 512 area tests.
     */
    @Test
    void fallsBackToTriangleBoundsWhenAMaskHasNoPrecomputedBounds() {
        final float[] positions = gridPositions(0.0, 0.0);
        final String id = "mask-no-bounds";
        final Map<String, McpRasterPickTypes.PickMesh> masks = Map.of(
                id,
                mesh(id, 1, 0, positions, new float[positions.length], gridIndices(), null, List.of(), false, null));

        McpClippingMaskBuffer.resetSamplingCounts();
        final double outside = McpClippingMaskBuffer.evaluateModelPointRawCoverage(-500.0, -500.0, List.of(id), masks);
        assertEquals(0.0, outside, EXACT);
        assertEquals(1L, McpClippingMaskBuffer.maskGeometryWalkCount(), "the geometry walk still happens");
        assertEquals(
                0L,
                McpClippingMaskBuffer.triangleAreaTestCount(),
                "triangle bounds alone reject every one of the 512 triangles");

        McpClippingMaskBuffer.resetSamplingCounts();
        assertEquals(1.0, McpClippingMaskBuffer.evaluateModelPointRawCoverage(2.1, 2.3, List.of(id), masks), EXACT);
        assertEquals(1L, McpClippingMaskBuffer.maskGeometryWalkCount());
        // Only the cell triangle that covers the point is area-tested: sampling then short-circuits
        // on full alpha instead of touching the other 511 triangles.
        assertEquals(1L, McpClippingMaskBuffer.triangleAreaTestCount(), "one covering triangle, then full alpha");
    }

    /**
     * The rejection is invisible in the result: coverage matches the full triangle scan at interior
     * points, on vertices and edges, just outside an edge, and for Porter-Duff unions of textured
     * and inverted masks with and without precomputed bounds.
     */
    @Test
    void matchesTheFullScanReferenceAtVerticesEdgesAndInterior() {
        final float[] gridPositions = gridPositions(-1.0, -1.0);
        final float[] gridUvs = gridUvs(gridPositions, -1.0, -1.0);
        final TexturePixels gradient = gradientAlphaTexture(8);
        final Map<String, McpRasterPickTypes.PickMesh> masks = new LinkedHashMap<>();
        masks.put(
                "mask-grid",
                mesh(
                        "mask-grid",
                        1,
                        0,
                        gridPositions,
                        gridUvs,
                        gridIndices(),
                        gradient,
                        List.of(),
                        false,
                        bounds(gridPositions)));
        masks.put(
                "mask-grid-no-bounds",
                mesh(
                        "mask-grid-no-bounds",
                        1,
                        1,
                        gridPositions,
                        gridUvs,
                        gridIndices(),
                        gradient,
                        List.of(),
                        false,
                        null));
        final float[] overlap = quad(-0.5, -0.5, 1.5, 1.5);
        masks.put(
                "mask-overlap",
                mesh(
                        "mask-overlap",
                        1,
                        2,
                        overlap,
                        new float[overlap.length],
                        QUAD_INDICES,
                        uniformAlphaTexture(96),
                        List.of(),
                        false,
                        bounds(overlap)));

        final List<List<String>> groups = List.of(
                List.of("mask-grid"),
                List.of("mask-grid-no-bounds"),
                List.of("mask-grid", "mask-overlap"),
                List.of("mask-overlap", "mask-grid-no-bounds"));
        // Coordinates cover vertices, shared edges, cell interiors and points just outside the mesh.
        final double[] coords = {
            -2.0,
            -1.0000001,
            -1.0,
            -0.9999999,
            -0.75,
            -0.5,
            0.0,
            0.125,
            0.25,
            0.5,
            0.75,
            1.0,
            1.5,
            2.0,
            2.5,
            3.0,
            3.0000001,
            3.5,
            4.0
        };
        int compared = 0;
        for (List<String> maskIds : groups) {
            for (boolean invertedMask : new boolean[] {false, true}) {
                for (double y : coords) {
                    for (double x : coords) {
                        final double expected = referenceCoverage(x, y, maskIds, masks, invertedMask);
                        final double actual =
                                McpClippingMaskBuffer.evaluateModelPointCoverage(x, y, maskIds, invertedMask, masks);
                        assertEquals(
                                expected,
                                actual,
                                EXACT,
                                "coverage mismatch for " + maskIds + " inverted=" + invertedMask + " at " + x + ","
                                        + y);
                        compared++;
                    }
                }
            }
        }
        assertEquals(4 * 2 * coords.length * coords.length, compared);
    }

    /**
     * Three meshes clipped by the same two masks at one query point evaluate that mask group once,
     * and the inverted mesh reuses the same un-inverted coverage instead of re-evaluating it.
     */
    @Test
    void reusesSharedMaskCoverageForOneQueryPoint() {
        final Map<String, McpRasterPickTypes.PickMesh> masks = new LinkedHashMap<>();
        masks.put("mask-a", maskQuad("mask-a", 200, -1.0, -1.0, 3.0));
        masks.put("mask-overlap", maskQuad("mask-overlap", 60, -0.5, -0.5, 2.0));
        final List<String> maskIds = List.of("mask-a", "mask-overlap");
        final List<McpRasterPickTypes.PickMesh> meshes = List.of(
                clipped("body", 3, 0, quad(0.0, 0.0, 1.0, 1.0), maskIds, false),
                clipped("hair", 2, 1, quad(0.0, 0.0, 1.0, 1.0), maskIds, false),
                clipped("iris", 1, 2, quad(0.0, 0.0, 1.0, 1.0), maskIds, true));

        McpClippingMaskBuffer.resetSamplingCounts();
        final double raw = McpClippingMaskBuffer.evaluateModelPointRawCoverage(0.5, 0.5, maskIds, masks);
        assertTrue(raw > 0.0 && raw < 1.0, "fixture must produce a partial coverage, was " + raw);
        McpClippingMaskBuffer.resetSamplingCounts();

        final List<McpRasterPickTypes.PickPointResult> results = McpMeshRasterizer.pickPoints(
                meshes,
                masks,
                Set.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of(new McpRasterPickTypes.PickQueryPoint(0.5, 0.5)),
                null,
                0.0,
                true,
                4);

        assertEquals(1, results.size());
        final List<McpRasterPickTypes.PickHit> hits = results.get(0).hits();
        assertEquals(3, hits.size(), "three clipped meshes must still be hit");
        assertEquals(raw, hit(hits, "body").effectiveAlpha(), EXACT);
        assertEquals(raw, hit(hits, "hair").effectiveAlpha(), EXACT);
        assertEquals(
                McpClippingMaskBuffer.invertCoverage(raw),
                hit(hits, "iris").effectiveAlpha(),
                EXACT,
                "the inverted mesh shares the cached coverage");
        assertEquals(
                2L,
                McpClippingMaskBuffer.maskGeometryWalkCount(),
                "one walk per mask for the whole point, not one per mesh x mask (6)");

        // A second query point must re-evaluate the group: the cache lives for exactly one point.
        McpClippingMaskBuffer.resetSamplingCounts();
        final List<McpRasterPickTypes.PickPointResult> twoPoints = McpMeshRasterizer.pickPoints(
                meshes,
                masks,
                Set.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of(
                        new McpRasterPickTypes.PickQueryPoint(0.5, 0.5),
                        new McpRasterPickTypes.PickQueryPoint(0.6, 0.6)),
                null,
                0.0,
                true,
                4);
        assertEquals(2, twoPoints.size());
        assertEquals(
                4L,
                McpClippingMaskBuffer.maskGeometryWalkCount(),
                "two masks per point, and the second point must not reuse the first point's coverage");
    }

    /**
     * A radius pick evaluates coverage at the point it actually hit, never at the query point: two
     * meshes sharing one mask group must each see their own point even though one mesh caches.
     */
    @Test
    void evaluatesRadiusPicksAtTheHitPointInsteadOfTheQueryPoint() {
        final float[] maskPositions = quad(-0.1, -0.1, 0.5, 0.5);
        final String maskId = "mask-origin";
        final Map<String, McpRasterPickTypes.PickMesh> masks = Map.of(
                maskId,
                mesh(
                        maskId,
                        1,
                        0,
                        maskPositions,
                        new float[maskPositions.length],
                        QUAD_INDICES,
                        null,
                        List.of(),
                        false,
                        bounds(maskPositions)));
        final List<String> maskIds = List.of(maskId);
        assertEquals(0.0, McpClippingMaskBuffer.evaluateModelPointRawCoverage(-0.5, -0.5, maskIds, masks), EXACT);
        assertEquals(1.0, McpClippingMaskBuffer.evaluateModelPointRawCoverage(0.0, 0.0, maskIds, masks), EXACT);

        final float[] exactPositions = quad(-1.0, -1.0, -0.4, -0.4);
        final float[] radiusPositions = {0.0F, 0.0F, 1.0F, 0.0F, 0.0F, 1.0F};
        final List<McpRasterPickTypes.PickMesh> meshes = List.of(
                mesh(
                        "exact",
                        2,
                        0,
                        exactPositions,
                        new float[exactPositions.length],
                        QUAD_INDICES,
                        null,
                        maskIds,
                        false,
                        bounds(exactPositions)),
                mesh(
                        "radius",
                        1,
                        1,
                        radiusPositions,
                        new float[radiusPositions.length],
                        TRIANGLE_INDICES,
                        null,
                        maskIds,
                        false,
                        bounds(radiusPositions)));

        McpClippingMaskBuffer.resetSamplingCounts();
        final List<McpRasterPickTypes.PickPointResult> results = McpMeshRasterizer.pickPoints(
                meshes,
                masks,
                Set.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of(new McpRasterPickTypes.PickQueryPoint(-0.5, -0.5)),
                null,
                1.0,
                true,
                4);

        final List<McpRasterPickTypes.PickHit> hits = results.get(0).hits();
        assertEquals(2, hits.size(), "both meshes must be picked");
        final McpRasterPickTypes.PickHit exact = hit(hits, "exact");
        assertEquals(-0.5, exact.hitModelX(), EXACT);
        assertEquals(-0.5, exact.hitModelY(), EXACT);
        assertEquals(0.0, exact.effectiveAlpha(), EXACT, "the mask does not cover the query point");
        final McpRasterPickTypes.PickHit radius = hit(hits, "radius");
        assertEquals(0.0, radius.hitModelX(), EXACT);
        assertEquals(0.0, radius.hitModelY(), EXACT);
        assertEquals(Math.sqrt(0.5), radius.distanceModel(), EXACT);
        assertEquals(
                1.0,
                radius.effectiveAlpha(),
                EXACT,
                "the radius hit is covered by the mask at its own hit point, not at the query point");
        assertEquals(
                1L,
                McpClippingMaskBuffer.maskGeometryWalkCount(),
                "the exact hit's mask is rejected by its own bounds, and the radius hit walks it once");
    }

    /**
     * Precomputed mask bounds are an optimisation only: picking returns exactly the same ordered
     * hits with and without them, for exact and radius queries alike.
     */
    @Test
    void producesIdenticalPickResultsWithAndWithoutPrecomputedMaskBounds() {
        for (double radiusModel : new double[] {0.0, 0.75}) {
            final List<McpRasterPickTypes.PickPointResult> withBounds = pickFixture(radiusModel, true);
            final List<McpRasterPickTypes.PickPointResult> withoutBounds = pickFixture(radiusModel, false);
            assertEquals(3, withBounds.size());
            assertEquals(
                    withBounds,
                    withoutBounds,
                    "mask bounds rejection must not change hits, radiusModel=" + radiusModel);
            assertNotEquals(0, totalHitCount(withBounds), "fixture must actually hit something");
        }
    }

    private static List<McpRasterPickTypes.PickPointResult> pickFixture(
            final double radiusModel, final boolean withMaskBounds) {
        final Map<String, McpRasterPickTypes.PickMesh> masks = new LinkedHashMap<>();
        masks.put("mask-a", boundedOptional(maskQuad("mask-a", 200, -1.0, -1.0, 3.0), withMaskBounds));
        masks.put("mask-overlap", boundedOptional(maskQuad("mask-overlap", 60, -0.5, -0.5, 2.0), withMaskBounds));
        final List<McpRasterPickTypes.PickMesh> meshes = List.of(
                clipped("body", 3, 0, quad(0.0, 0.0, 1.0, 1.0), List.of("mask-a"), false),
                clipped("hair", 2, 1, quad(0.25, 0.25, 1.25, 1.25), List.of("mask-a", "mask-overlap"), false),
                clipped("iris", 1, 2, quad(0.4, 0.4, 1.1, 1.1), List.of("mask-overlap"), true));
        return McpMeshRasterizer.pickPoints(
                meshes,
                masks,
                Set.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of(
                        new McpRasterPickTypes.PickQueryPoint(0.5, 0.5),
                        new McpRasterPickTypes.PickQueryPoint(1.2, 0.3),
                        new McpRasterPickTypes.PickQueryPoint(-3.0, -3.0)),
                null,
                radiusModel,
                true,
                4);
    }

    private static McpRasterPickTypes.PickMesh boundedOptional(
            final McpRasterPickTypes.PickMesh mesh, final boolean withBounds) {
        if (withBounds) {
            return mesh;
        }
        return new McpRasterPickTypes.PickMesh(
                mesh.id(),
                mesh.name(),
                mesh.parentDeformerId(),
                mesh.parentPartId(),
                mesh.drawOrder(),
                mesh.stableOrder(),
                mesh.opacity(),
                mesh.visibleInHierarchy(),
                mesh.positions(),
                mesh.uvs(),
                mesh.indices(),
                mesh.pixels(),
                mesh.maskIds(),
                mesh.invertedMask(),
                null);
    }

    private static int totalHitCount(final List<McpRasterPickTypes.PickPointResult> results) {
        int total = 0;
        for (McpRasterPickTypes.PickPointResult result : results) {
            total += result.hits().size();
        }
        return total;
    }

    private static McpRasterPickTypes.PickHit hit(final List<McpRasterPickTypes.PickHit> hits, final String artMeshId) {
        for (McpRasterPickTypes.PickHit hit : hits) {
            if (artMeshId.equals(hit.artMeshId())) {
                return hit;
            }
        }
        throw new AssertionError("no hit for " + artMeshId + " in " + hits);
    }

    private static int totalTriangleCount(final Map<String, McpRasterPickTypes.PickMesh> masks) {
        int total = 0;
        for (McpRasterPickTypes.PickMesh mask : masks.values()) {
            total += mask.indices().length / 3;
        }
        return total;
    }

    /**
     * The pre-optimisation sampling body, kept verbatim as the oracle: full triangle scan, no
     * bounding-box rejection.
     */
    private static double referenceCoverage(
            final double mx,
            final double my,
            final List<String> maskIds,
            final Map<String, McpRasterPickTypes.PickMesh> meshesById,
            final boolean invertedMask) {
        if (maskIds == null || maskIds.isEmpty()) {
            return 1.0;
        }
        double coverage = 0.0;
        final double[] texCoord = new double[2];
        for (String maskId : maskIds) {
            final McpRasterPickTypes.PickMesh maskMesh = meshesById.get(maskId);
            if (maskMesh == null) {
                continue;
            }
            final double a = referenceMeshAlpha(mx, my, maskMesh, texCoord);
            if (a > 0.0) {
                coverage = coverage + a * (1.0 - coverage);
                if (coverage >= 1.0 - 1.0e-6) {
                    coverage = 1.0;
                    break;
                }
            }
        }
        return invertedMask ? Math.max(0.0, Math.min(1.0, 1.0 - coverage)) : coverage;
    }

    private static double referenceMeshAlpha(
            final double mx, final double my, final McpRasterPickTypes.PickMesh mesh, final double[] texCoord) {
        final float[] pos = mesh.positions();
        final float[] uvs = mesh.uvs();
        final int[] indices = mesh.indices();
        final int vertexCount = pos.length / 2;
        final int uvCount = uvs.length / 2;
        if (vertexCount < 3 || indices.length < 3) {
            return 0.0;
        }
        final TexturePixels pixels = mesh.pixels();
        double maxAlpha = 0.0;
        for (int t = 0; t + 2 < indices.length; t += 3) {
            final int i0 = indices[t];
            final int i1 = indices[t + 1];
            final int i2 = indices[t + 2];
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                continue;
            }
            final double x0 = pos[i0 * 2];
            final double y0 = pos[i0 * 2 + 1];
            final double x1 = pos[i1 * 2];
            final double y1 = pos[i1 * 2 + 1];
            final double x2 = pos[i2 * 2];
            final double y2 = pos[i2 * 2 + 1];
            final double area = referenceEdge(x0, y0, x1, y1, x2, y2);
            if (!Double.isFinite(area) || Math.abs(area) < MIN_AREA_EPSILON) {
                continue;
            }
            final double invArea = 1.0 / area;
            final double w0 = referenceEdge(x1, y1, x2, y2, mx, my) * invArea;
            if (w0 < -MIN_AREA_EPSILON) {
                continue;
            }
            final double w1 = referenceEdge(x2, y2, x0, y0, mx, my) * invArea;
            if (w1 < -MIN_AREA_EPSILON) {
                continue;
            }
            final double w2 = 1.0 - w0 - w1;
            if (w2 < -MIN_AREA_EPSILON) {
                continue;
            }
            final double a;
            if (pixels != null && i0 < uvCount && i1 < uvCount && i2 < uvCount) {
                final double u = w0 * uvs[i0 * 2] + w1 * uvs[i1 * 2] + w2 * uvs[i2 * 2];
                final double v = w0 * uvs[i0 * 2 + 1] + w1 * uvs[i1 * 2 + 1] + w2 * uvs[i2 * 2 + 1];
                pixels.uvToPixel(u, v, texCoord);
                final int sampled = McpMeshRasterizer.sampleBilinear(pixels, texCoord[0], texCoord[1]);
                a = ((sampled >>> ALPHA_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
            } else {
                a = 1.0;
            }
            if (a > maxAlpha) {
                maxAlpha = a;
                if (maxAlpha >= 1.0 - 1.0e-6) {
                    return 1.0;
                }
            }
        }
        return maxAlpha;
    }

    private static double referenceEdge(
            final double ax, final double ay, final double bx, final double by, final double px, final double py) {
        return (px - ax) * (by - ay) - (py - ay) * (bx - ax);
    }

    private static McpRasterPickTypes.PickMesh maskQuad(
            final String id, final int alpha, final double x0, final double y0, final double size) {
        final float[] positions = quad(x0, y0, x0 + size, y0 + size);
        return mesh(
                id,
                1,
                0,
                positions,
                new float[positions.length],
                QUAD_INDICES,
                uniformAlphaTexture(alpha),
                List.of(),
                false,
                bounds(positions));
    }

    private static McpRasterPickTypes.PickMesh clipped(
            final String id,
            final int drawOrder,
            final int stableOrder,
            final float[] positions,
            final List<String> maskIds,
            final boolean invertedMask) {
        return mesh(
                id,
                drawOrder,
                stableOrder,
                positions,
                new float[positions.length],
                positions.length == 8 ? QUAD_INDICES : TRIANGLE_INDICES,
                null,
                maskIds,
                invertedMask,
                bounds(positions));
    }

    private static McpRasterPickTypes.PickMesh mesh(
            final String id,
            final int drawOrder,
            final int stableOrder,
            final float[] positions,
            final float[] uvs,
            final int[] indices,
            final TexturePixels pixels,
            final List<String> maskIds,
            final boolean invertedMask,
            final double[] aabb) {
        return new McpRasterPickTypes.PickMesh(
                id,
                id,
                null,
                null,
                drawOrder,
                stableOrder,
                1.0F,
                true,
                positions,
                uvs,
                indices,
                pixels,
                maskIds,
                invertedMask,
                aabb);
    }

    private static double[] bounds(final float[] positions) {
        return McpMeshRasterizer.computePositionAabb(positions);
    }

    private static float[] quad(final double x0, final double y0, final double x1, final double y1) {
        return new float[] {
            (float) x0, (float) y0, (float) x1, (float) y0, (float) x1, (float) y1, (float) x0, (float) y1
        };
    }

    private static float[] gridPositions(final double originX, final double originY) {
        final float[] positions = new float[(GRID_COLS + 1) * (GRID_ROWS + 1) * 2];
        int p = 0;
        for (int row = 0; row <= GRID_ROWS; row++) {
            for (int col = 0; col <= GRID_COLS; col++) {
                positions[p++] = (float) (originX + GRID_SIZE * col / GRID_COLS);
                positions[p++] = (float) (originY + GRID_SIZE * row / GRID_ROWS);
            }
        }
        return positions;
    }

    private static float[] gridUvs(final float[] positions, final double originX, final double originY) {
        final float[] uvs = new float[positions.length];
        for (int i = 0; i + 1 < positions.length; i += 2) {
            uvs[i] = (float) ((positions[i] - originX) / GRID_SIZE);
            uvs[i + 1] = (float) ((positions[i + 1] - originY) / GRID_SIZE);
        }
        return uvs;
    }

    private static int[] gridIndices() {
        final int[] indices = new int[GRID_TRIANGLE_COUNT * 3];
        int t = 0;
        for (int row = 0; row < GRID_ROWS; row++) {
            for (int col = 0; col < GRID_COLS; col++) {
                final int lowerLeft = row * (GRID_COLS + 1) + col;
                final int lowerRight = lowerLeft + 1;
                final int upperLeft = lowerLeft + GRID_COLS + 1;
                final int upperRight = upperLeft + 1;
                indices[t++] = lowerLeft;
                indices[t++] = lowerRight;
                indices[t++] = upperRight;
                indices[t++] = lowerLeft;
                indices[t++] = upperRight;
                indices[t++] = upperLeft;
            }
        }
        return indices;
    }

    private static TexturePixels uniformAlphaTexture(final int alpha) {
        final int size = 8;
        final int[] argb = new int[size * size];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = alpha << ALPHA_SHIFT;
        }
        return new TexturePixels(size, size, argb);
    }

    private static TexturePixels gradientAlphaTexture(final int size) {
        final int[] argb = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                argb[y * size + x] = (x * 255 / (size - 1)) << ALPHA_SHIFT;
            }
        }
        return new TexturePixels(size, size, argb);
    }

    /**
     * Verifies pixel-for-pixel equivalence between cropped {@link McpClippingMaskBuffer.MaskLayer}
     * rasterization and full-canvas reference rasterization across local, boundary-straddling,
     * completely offscreen, and multi-mask Porter-Duff union scenarios.
     */
    @Test
    void croppedMaskMatchesFullCanvasReferenceForLocalBoundaryAndUnionMasks() {
        final int width = 64;
        final int height = 48;
        final double scale = 1.0;
        final double offsetX = 0.0;
        final double offsetY = 0.0;
        final double minModelX = 0.0;
        final double minModelY = 0.0;

        final Map<String, McpMeshRasterizer.RenderMesh> meshes = new LinkedHashMap<>();
        meshes.put("local", renderMaskQuad("local", 12.2, 8.7, 28.4, 24.1, gradientAlphaTexture(8)));
        meshes.put("straddle-neg", renderMaskQuad("straddle-neg", -10.5, -6.2, 15.3, 18.8, uniformAlphaTexture(140)));
        meshes.put("straddle-pos", renderMaskQuad("straddle-pos", 50.1, 35.4, 80.7, 65.9, uniformAlphaTexture(180)));
        meshes.put("straddle-all", renderMaskQuad("straddle-all", -20.0, -20.0, 90.0, 90.0, uniformAlphaTexture(90)));
        meshes.put("offscreen-neg", renderMaskQuad("offscreen-neg", -40.0, -40.0, -5.0, -5.0, null));
        meshes.put("offscreen-pos", renderMaskQuad("offscreen-pos", 70.0, 60.0, 90.0, 80.0, null));
        meshes.put(
                "degenerate",
                new McpMeshRasterizer.RenderMesh(
                        "degenerate",
                        "degenerate",
                        null,
                        0,
                        0,
                        1.0F,
                        true,
                        new float[] {10.0F, 10.0F, 20.0F, 10.0F, 30.0F, 10.0F},
                        new float[] {0.0F, 0.0F, 0.5F, 0.0F, 1.0F, 0.0F},
                        TRIANGLE_INDICES,
                        null,
                        BlendMode.NORMAL,
                        null,
                        null,
                        List.of(),
                        false));

        final McpClippingMaskBuffer buffer =
                new McpClippingMaskBuffer(width, height, scale, offsetX, offsetY, minModelX, minModelY, meshes);

        assertNull(buffer.resolveMaskAlpha(null), "null maskIds means no clipping mask");
        assertNull(buffer.resolveMaskAlpha(List.of()), "empty maskIds means no clipping mask");

        final McpClippingMaskBuffer.MaskLayer local = buffer.resolveMaskAlpha(List.of("local"));
        assertNotNull(local);
        assertTrue(local.byteSize() > 0 && local.byteSize() < width * height, "local mask must be cropped");
        assertMatchesFullCanvasReference(
                local, List.of("local"), width, height, scale, offsetX, offsetY, minModelX, minModelY, meshes);

        for (String id : List.of("straddle-neg", "straddle-pos", "straddle-all")) {
            final McpClippingMaskBuffer.MaskLayer layer = buffer.resolveMaskAlpha(List.of(id));
            assertNotNull(layer);
            assertMatchesFullCanvasReference(
                    layer, List.of(id), width, height, scale, offsetX, offsetY, minModelX, minModelY, meshes);
        }

        for (List<String> emptyGroup : List.of(
                List.of("offscreen-neg"),
                List.of("offscreen-pos"),
                List.of("degenerate"),
                List.of("missing-id"),
                List.of("offscreen-neg", "offscreen-pos"))) {
            final McpClippingMaskBuffer.MaskLayer empty = buffer.resolveMaskAlpha(emptyGroup);
            assertSame(McpClippingMaskBuffer.MaskLayer.EMPTY, empty, "offscreen/empty mask must reuse EMPTY");
            assertEquals(0, empty.byteSize(), "EMPTY mask must allocate 0 bytes");
            assertMatchesFullCanvasReference(
                    empty, emptyGroup, width, height, scale, offsetX, offsetY, minModelX, minModelY, meshes);
        }

        final List<String> unionIds = List.of("local", "straddle-neg", "offscreen-pos");
        final McpClippingMaskBuffer.MaskLayer union = buffer.resolveMaskAlpha(unionIds);
        assertNotNull(union);
        assertTrue(union.byteSize() < width * height, "union of partial masks must stay cropped");
        assertMatchesFullCanvasReference(
                union, unionIds, width, height, scale, offsetX, offsetY, minModelX, minModelY, meshes);
    }

    /**
     * Verifies {@code invertedMask} semantics for both local masks and completely offscreen masks
     * ({@link McpClippingMaskBuffer.MaskLayer#EMPTY}) through {@link McpMeshRasterizer#rasterizeToViewport}
     * on both {@link McpMeshRasterizer.RenderMesh} and {@link McpMeshRasterizer.RenderArtPath}.
     */
    @Test
    void invertedAndNonInvertedMasksRenderCorrectlyForLocalAndOffscreenMasks() {
        final int size = 32;
        final McpRenderGeometry.Crop crop = new McpRenderGeometry.Crop(0, 0, size, size);
        final TexturePixels opaqueRed = solidColorTexture(4, 0xFFFF0000);

        final McpMeshRasterizer.RenderMesh localMask = renderMaskQuad("mask-local", 8.0, 8.0, 24.0, 24.0, null);
        final McpMeshRasterizer.RenderMesh offscreenMask = renderMaskQuad("mask-off", 100.0, 100.0, 120.0, 120.0, null);

        final McpMeshRasterizer.RenderMesh clippedLocal =
                renderColorQuad("mesh", 1, 0, 0.0, 0.0, size, size, opaqueRed, List.of("mask-local"), false);
        final McpMeshRasterizer.RenderMesh invertedLocal =
                renderColorQuad("mesh", 1, 0, 0.0, 0.0, size, size, opaqueRed, List.of("mask-local"), true);
        final McpMeshRasterizer.RenderMesh clippedOffscreen =
                renderColorQuad("mesh", 1, 0, 0.0, 0.0, size, size, opaqueRed, List.of("mask-off"), false);
        final McpMeshRasterizer.RenderMesh invertedOffscreen =
                renderColorQuad("mesh", 1, 0, 0.0, 0.0, size, size, opaqueRed, List.of("mask-off"), true);
        final McpMeshRasterizer.RenderMesh unmasked =
                renderColorQuad("mesh", 1, 0, 0.0, 0.0, size, size, opaqueRed, List.of(), false);

        final BufferedImage imgClippedLocal = McpMeshRasterizer.rasterizeToViewport(
                List.of(localMask, clippedLocal), size, size, crop, 0.0, 0.0, size, size);
        final BufferedImage imgInvertedLocal = McpMeshRasterizer.rasterizeToViewport(
                List.of(localMask, invertedLocal), size, size, crop, 0.0, 0.0, size, size);
        assertEquals(255, (imgClippedLocal.getRGB(16, 16) >>> ALPHA_SHIFT) & CHANNEL_MASK);
        assertEquals(0, (imgClippedLocal.getRGB(2, 2) >>> ALPHA_SHIFT) & CHANNEL_MASK);
        assertEquals(0, (imgInvertedLocal.getRGB(16, 16) >>> ALPHA_SHIFT) & CHANNEL_MASK);
        assertEquals(255, (imgInvertedLocal.getRGB(2, 2) >>> ALPHA_SHIFT) & CHANNEL_MASK);

        // Offscreen mask (MaskLayer.EMPTY): non-inverted clips everything; inverted keeps everything.
        final BufferedImage imgClippedOff = McpMeshRasterizer.rasterizeToViewport(
                List.of(offscreenMask, clippedOffscreen), size, size, crop, 0.0, 0.0, size, size);
        final BufferedImage imgInvertedOff = McpMeshRasterizer.rasterizeToViewport(
                List.of(offscreenMask, invertedOffscreen), size, size, crop, 0.0, 0.0, size, size);
        final BufferedImage imgUnmasked = McpMeshRasterizer.rasterizeToViewport(
                List.of(offscreenMask, unmasked), size, size, crop, 0.0, 0.0, size, size);
        for (int py = 0; py < size; py++) {
            for (int px = 0; px < size; px++) {
                assertEquals(
                        0,
                        (imgClippedOff.getRGB(px, py) >>> ALPHA_SHIFT) & CHANNEL_MASK,
                        "offscreen non-inverted mask must clip pixel " + px + "," + py);
                assertEquals(
                        imgUnmasked.getRGB(px, py),
                        imgInvertedOff.getRGB(px, py),
                        "offscreen inverted mask must match unmasked pixel " + px + "," + py);
            }
        }

        // ArtPath clipped by offscreen mask (non-inverted vs inverted).
        final List<ArtPathPoint> strokePts = List.of(
                new ArtPathPoint(
                        Optional.empty(), new Point2(4.0F, 16.0F), 4.0F, 1.0F, new Color(0F, 1F, 0F, 1F), false),
                new ArtPathPoint(
                        Optional.empty(), new Point2(28.0F, 16.0F), 4.0F, 1.0F, new Color(0F, 1F, 0F, 1F), false));
        final McpMeshRasterizer.RenderArtPath pathClippedOff = new McpMeshRasterizer.RenderArtPath(
                "p1",
                "p1",
                null,
                2,
                0,
                1.0F,
                true,
                false,
                "linear",
                strokePts,
                BlendMode.NORMAL,
                null,
                null,
                List.of("mask-off"),
                false);
        final McpMeshRasterizer.RenderArtPath pathInvertedOff = new McpMeshRasterizer.RenderArtPath(
                "p2",
                "p2",
                null,
                2,
                0,
                1.0F,
                true,
                false,
                "linear",
                strokePts,
                BlendMode.NORMAL,
                null,
                null,
                List.of("mask-off"),
                true);
        final BufferedImage imgPathClippedOff = McpMeshRasterizer.rasterizeToViewport(
                List.of(offscreenMask), List.of(pathClippedOff), size, size, crop, 0.0, 0.0, size, size);
        final BufferedImage imgPathInvertedOff = McpMeshRasterizer.rasterizeToViewport(
                List.of(offscreenMask), List.of(pathInvertedOff), size, size, crop, 0.0, 0.0, size, size);
        assertEquals(0, (imgPathClippedOff.getRGB(16, 16) >>> ALPHA_SHIFT) & CHANNEL_MASK);
        assertEquals(255, (imgPathInvertedOff.getRGB(16, 16) >>> ALPHA_SHIFT) & CHANNEL_MASK);
    }

    /**
     * Interleaving more than 16 local mask groups on a large canvas must not thrash the cache and
     * must stay far below the full-canvas allocation footprint.
     */
    @Test
    void interleavedAccessAcrossMoreThanSixteenLocalMasksDoesNotThrash() {
        final int width = 512;
        final int height = 512;
        final int maskCount = 24;
        final Map<String, McpMeshRasterizer.RenderMesh> meshes = new LinkedHashMap<>();
        final List<List<String>> groups = new ArrayList<>(maskCount);
        for (int i = 0; i < maskCount; i++) {
            final String id = "local-mask-" + i;
            final double x0 = (i % 6) * 60.0 + 10.0;
            final double y0 = (i / 6) * 60.0 + 10.0;
            meshes.put(id, renderMaskQuad(id, x0, y0, x0 + 20.0, y0 + 20.0, null));
            groups.add(List.of(id));
        }

        final McpClippingMaskBuffer buffer = new McpClippingMaskBuffer(width, height, 1.0, 0.0, 0.0, 0.0, 0.0, meshes);

        for (int round = 0; round < 3; round++) {
            for (List<String> group : groups) {
                final McpClippingMaskBuffer.MaskLayer layer = buffer.resolveMaskAlpha(group);
                assertNotNull(layer);
                assertTrue(layer.byteSize() > 0 && layer.byteSize() <= 22 * 22);
            }
        }

        assertEquals(maskCount, buffer.cachedMaskCount(), "all 24 local masks must remain cached");
        assertEquals(maskCount, buffer.cacheMissCount(), "each mask group must rasterize exactly once");
        assertEquals(maskCount * 2L, buffer.cacheHitCount(), "subsequent interleaved rounds must hit 100%");
        assertTrue(
                buffer.cachedBytes() <= McpClippingMaskBuffer.MAX_CACHE_BYTES,
                "cached bytes must remain within budget");
        assertTrue(
                buffer.cachedBytes() < (long) width * height,
                "24 cropped masks should use less memory than a single 512x512 full-canvas mask");
    }

    /**
     * Verifies LRU eviction under a byte budget, preservation of a single entry exceeding the
     * budget, and the safety entry cap for zero-byte {@link McpClippingMaskBuffer.MaskLayer#EMPTY}
     * entries.
     */
    @Test
    void byteBudgetEvictsLeastRecentlyUsedAndRetainsSingleOversizedEntry() {
        final int width = 128;
        final int height = 128;
        final Map<String, McpMeshRasterizer.RenderMesh> meshes = new LinkedHashMap<>();
        // Each small mask spans [x0, x0 + 15] -> 16x16 = 256 bytes.
        meshes.put("m0", renderMaskQuad("m0", 10.0, 10.0, 25.0, 25.0, null));
        meshes.put("m1", renderMaskQuad("m1", 30.0, 10.0, 45.0, 25.0, null));
        meshes.put("m2", renderMaskQuad("m2", 50.0, 10.0, 65.0, 25.0, null));
        // Oversized mask spans [0, 39] -> 40x40 = 1600 bytes (> 600 byte budget).
        meshes.put("big", renderMaskQuad("big", 0.0, 0.0, 39.0, 39.0, null));

        final long byteBudget = 600L;
        final int maxEntries = 4;
        final McpClippingMaskBuffer buffer =
                new McpClippingMaskBuffer(width, height, 1.0, 0.0, 0.0, 0.0, 0.0, meshes, byteBudget, maxEntries);

        final McpClippingMaskBuffer.MaskLayer l0 = buffer.resolveMaskAlpha(List.of("m0"));
        final McpClippingMaskBuffer.MaskLayer l1 = buffer.resolveMaskAlpha(List.of("m1"));
        assertEquals(256, l0.byteSize());
        assertEquals(256, l1.byteSize());
        assertEquals(2, buffer.cachedMaskCount());
        assertEquals(512L, buffer.cachedBytes());

        // Touch m0 so m1 becomes least recently used.
        assertSame(l0, buffer.resolveMaskAlpha(List.of("m0")));
        assertEquals(1L, buffer.cacheHitCount());

        // Adding m2 (256B) would reach 768B > 600B, so m1 (LRU) must be evicted while m0 stays.
        final McpClippingMaskBuffer.MaskLayer l2 = buffer.resolveMaskAlpha(List.of("m2"));
        assertEquals(256, l2.byteSize());
        assertEquals(2, buffer.cachedMaskCount());
        assertEquals(512L, buffer.cachedBytes());
        assertTrue(buffer.cachedBytes() <= byteBudget);

        // m0 is still a cache hit; m1 was evicted and is a miss.
        final long missesBefore = buffer.cacheMissCount();
        assertSame(l0, buffer.resolveMaskAlpha(List.of("m0")));
        assertEquals(missesBefore, buffer.cacheMissCount(), "m0 must still be cached");
        buffer.resolveMaskAlpha(List.of("m1"));
        assertEquals(missesBefore + 1L, buffer.cacheMissCount(), "m1 must have been evicted");

        // A single mask larger than byteBudget evicts older entries but stays cached itself.
        final McpClippingMaskBuffer.MaskLayer big = buffer.resolveMaskAlpha(List.of("big"));
        assertEquals(1600, big.byteSize());
        assertEquals(1, buffer.cachedMaskCount());
        assertEquals(1600L, buffer.cachedBytes());
        final long hitsBeforeBig = buffer.cacheHitCount();
        assertSame(big, buffer.resolveMaskAlpha(List.of("big")));
        assertEquals(hitsBeforeBig + 1L, buffer.cacheHitCount(), "single oversized entry must stay cached");

        // Zero-byte EMPTY entries are still bounded by maxCachedMasks.
        for (int i = 0; i < maxEntries + 3; i++) {
            assertSame(McpClippingMaskBuffer.MaskLayer.EMPTY, buffer.resolveMaskAlpha(List.of("missing-" + i)));
        }
        assertEquals(maxEntries, buffer.cachedMaskCount(), "entry cap must bound zero-byte EMPTY entries");
        assertEquals(0L, buffer.cachedBytes());
    }

    private static McpMeshRasterizer.RenderMesh renderMaskQuad(
            final String id,
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final TexturePixels pixels) {
        final float[] positions = quad(x0, y0, x1, y1);
        final float[] uvs = {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F};
        return new McpMeshRasterizer.RenderMesh(
                id,
                id,
                null,
                0,
                0,
                1.0F,
                false,
                positions,
                uvs,
                QUAD_INDICES,
                pixels,
                BlendMode.NORMAL,
                null,
                null,
                List.of(),
                false);
    }

    private static McpMeshRasterizer.RenderMesh renderColorQuad(
            final String id,
            final int drawOrder,
            final int stableOrder,
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final TexturePixels pixels,
            final List<String> maskIds,
            final boolean invertedMask) {
        final float[] positions = quad(x0, y0, x1, y1);
        final float[] uvs = {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F};
        return new McpMeshRasterizer.RenderMesh(
                id,
                id,
                null,
                drawOrder,
                stableOrder,
                1.0F,
                true,
                positions,
                uvs,
                QUAD_INDICES,
                pixels,
                BlendMode.NORMAL,
                null,
                null,
                maskIds,
                invertedMask);
    }

    private static TexturePixels solidColorTexture(final int size, final int argbColor) {
        final int[] argb = new int[size * size];
        java.util.Arrays.fill(argb, argbColor);
        return new TexturePixels(size, size, argb);
    }

    private static void assertMatchesFullCanvasReference(
            final McpClippingMaskBuffer.MaskLayer actual,
            final List<String> maskIds,
            final int width,
            final int height,
            final double scale,
            final double offsetX,
            final double offsetY,
            final double minModelX,
            final double minModelY,
            final Map<String, McpMeshRasterizer.RenderMesh> meshesById) {
        final byte[] expected = referenceFullCanvasMask(
                maskIds, width, height, scale, offsetX, offsetY, minModelX, minModelY, meshesById);
        for (int py = 0; py < height; py++) {
            for (int px = 0; px < width; px++) {
                final int expAlpha = expected[py * width + px] & CHANNEL_MASK;
                final int actAlpha = actual.sampleAlpha(px, py);
                assertEquals(expAlpha, actAlpha, "alpha mismatch for " + maskIds + " at (" + px + "," + py + ")");
            }
        }
    }

    /**
     * Pre-optimization full-canvas mask rasterizer kept as pixel-for-pixel oracle.
     */
    private static byte[] referenceFullCanvasMask(
            final List<String> maskIds,
            final int width,
            final int height,
            final double scale,
            final double offsetX,
            final double offsetY,
            final double minModelX,
            final double minModelY,
            final Map<String, McpMeshRasterizer.RenderMesh> meshesById) {
        final byte[] alphaBuf = new byte[width * height];
        final double[] texCoord = new double[2];
        for (String maskId : maskIds) {
            final McpMeshRasterizer.RenderMesh maskMesh = meshesById.get(maskId);
            if (maskMesh == null) {
                continue;
            }
            final float[] pos = maskMesh.positions();
            final float[] uvs = maskMesh.uvs();
            final int[] indices = maskMesh.indices();
            final int vertexCount = pos.length / 2;
            final int uvCount = uvs.length / 2;
            if (vertexCount < 3 || indices.length < 3) {
                continue;
            }
            final double[] sx = new double[vertexCount];
            final double[] sy = new double[vertexCount];
            for (int v = 0; v < vertexCount; v++) {
                sx[v] = offsetX + (pos[v * 2] - minModelX) * scale;
                sy[v] = offsetY + (pos[v * 2 + 1] - minModelY) * scale;
            }
            final TexturePixels pixels = maskMesh.pixels();
            for (int t = 0; t + 2 < indices.length; t += 3) {
                final int i0 = indices[t];
                final int i1 = indices[t + 1];
                final int i2 = indices[t + 2];
                if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                    continue;
                }
                final double x0 = sx[i0];
                final double y0 = sy[i0];
                final double x1 = sx[i1];
                final double y1 = sy[i1];
                final double x2 = sx[i2];
                final double y2 = sy[i2];
                final double area = referenceEdge(x0, y0, x1, y1, x2, y2);
                if (!Double.isFinite(area) || Math.abs(area) < MIN_AREA_EPSILON) {
                    continue;
                }
                final boolean hasUvs = pixels != null && i0 < uvCount && i1 < uvCount && i2 < uvCount;
                final int minPx = Math.max(0, Math.min(width - 1, (int) Math.floor(Math.min(x0, Math.min(x1, x2)))));
                final int maxPx = Math.max(0, Math.min(width - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2)))));
                final int minPy = Math.max(0, Math.min(height - 1, (int) Math.floor(Math.min(y0, Math.min(y1, y2)))));
                final int maxPy = Math.max(0, Math.min(height - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2)))));
                final double invArea = 1.0 / area;
                for (int py = minPy; py <= maxPy; py++) {
                    final double sampleY = py + 0.5;
                    final int rowOffset = py * width;
                    for (int px = minPx; px <= maxPx; px++) {
                        final double sampleX = px + 0.5;
                        final double w0 = referenceEdge(x1, y1, x2, y2, sampleX, sampleY) * invArea;
                        if (w0 < -MIN_AREA_EPSILON) {
                            continue;
                        }
                        final double w1 = referenceEdge(x2, y2, x0, y0, sampleX, sampleY) * invArea;
                        if (w1 < -MIN_AREA_EPSILON) {
                            continue;
                        }
                        final double w2 = 1.0 - w0 - w1;
                        if (w2 < -MIN_AREA_EPSILON) {
                            continue;
                        }
                        final double srcA;
                        if (hasUvs) {
                            final double u = w0 * uvs[i0 * 2] + w1 * uvs[i1 * 2] + w2 * uvs[i2 * 2];
                            final double v = w0 * uvs[i0 * 2 + 1] + w1 * uvs[i1 * 2 + 1] + w2 * uvs[i2 * 2 + 1];
                            pixels.uvToPixel(u, v, texCoord);
                            final int sampled = McpMeshRasterizer.sampleBilinear(pixels, texCoord[0], texCoord[1]);
                            srcA = ((sampled >>> ALPHA_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
                        } else {
                            srcA = 1.0;
                        }
                        if (srcA <= 0.0) {
                            continue;
                        }
                        final int idx = rowOffset + px;
                        final double dstA = (alphaBuf[idx] & CHANNEL_MASK) / CHANNEL_SCALE;
                        final double outA = srcA + dstA * (1.0 - srcA);
                        alphaBuf[idx] = (byte) Math.max(0, Math.min(255, (int) Math.round(outA * CHANNEL_SCALE)));
                    }
                }
            }
        }
        return alphaBuf;
    }
}
