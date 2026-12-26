package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        final Map<String, McpMeshRasterizer.PickMesh> masks = new LinkedHashMap<>();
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
        final Map<String, McpMeshRasterizer.PickMesh> masks = Map.of(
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
        final Map<String, McpMeshRasterizer.PickMesh> masks = new LinkedHashMap<>();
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
        final Map<String, McpMeshRasterizer.PickMesh> masks = new LinkedHashMap<>();
        masks.put("mask-a", maskQuad("mask-a", 200, -1.0, -1.0, 3.0));
        masks.put("mask-overlap", maskQuad("mask-overlap", 60, -0.5, -0.5, 2.0));
        final List<String> maskIds = List.of("mask-a", "mask-overlap");
        final List<McpMeshRasterizer.PickMesh> meshes = List.of(
                clipped("body", 3, 0, quad(0.0, 0.0, 1.0, 1.0), maskIds, false),
                clipped("hair", 2, 1, quad(0.0, 0.0, 1.0, 1.0), maskIds, false),
                clipped("iris", 1, 2, quad(0.0, 0.0, 1.0, 1.0), maskIds, true));

        McpClippingMaskBuffer.resetSamplingCounts();
        final double raw = McpClippingMaskBuffer.evaluateModelPointRawCoverage(0.5, 0.5, maskIds, masks);
        assertTrue(raw > 0.0 && raw < 1.0, "fixture must produce a partial coverage, was " + raw);
        McpClippingMaskBuffer.resetSamplingCounts();

        final List<McpMeshRasterizer.PickPointResult> results = McpMeshRasterizer.pickPoints(
                meshes,
                masks,
                Set.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of(new McpMeshRasterizer.PickQueryPoint(0.5, 0.5)),
                null,
                0.0,
                true,
                4);

        assertEquals(1, results.size());
        final List<McpMeshRasterizer.PickHit> hits = results.get(0).hits();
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
        final List<McpMeshRasterizer.PickPointResult> twoPoints = McpMeshRasterizer.pickPoints(
                meshes,
                masks,
                Set.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of(new McpMeshRasterizer.PickQueryPoint(0.5, 0.5), new McpMeshRasterizer.PickQueryPoint(0.6, 0.6)),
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
        final Map<String, McpMeshRasterizer.PickMesh> masks = Map.of(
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
        final List<McpMeshRasterizer.PickMesh> meshes = List.of(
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
        final List<McpMeshRasterizer.PickPointResult> results = McpMeshRasterizer.pickPoints(
                meshes,
                masks,
                Set.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of(new McpMeshRasterizer.PickQueryPoint(-0.5, -0.5)),
                null,
                1.0,
                true,
                4);

        final List<McpMeshRasterizer.PickHit> hits = results.get(0).hits();
        assertEquals(2, hits.size(), "both meshes must be picked");
        final McpMeshRasterizer.PickHit exact = hit(hits, "exact");
        assertEquals(-0.5, exact.hitModelX(), EXACT);
        assertEquals(-0.5, exact.hitModelY(), EXACT);
        assertEquals(0.0, exact.effectiveAlpha(), EXACT, "the mask does not cover the query point");
        final McpMeshRasterizer.PickHit radius = hit(hits, "radius");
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
            final List<McpMeshRasterizer.PickPointResult> withBounds = pickFixture(radiusModel, true);
            final List<McpMeshRasterizer.PickPointResult> withoutBounds = pickFixture(radiusModel, false);
            assertEquals(3, withBounds.size());
            assertEquals(
                    withBounds,
                    withoutBounds,
                    "mask bounds rejection must not change hits, radiusModel=" + radiusModel);
            assertNotEquals(0, totalHitCount(withBounds), "fixture must actually hit something");
        }
    }

    private static List<McpMeshRasterizer.PickPointResult> pickFixture(
            final double radiusModel, final boolean withMaskBounds) {
        final Map<String, McpMeshRasterizer.PickMesh> masks = new LinkedHashMap<>();
        masks.put("mask-a", boundedOptional(maskQuad("mask-a", 200, -1.0, -1.0, 3.0), withMaskBounds));
        masks.put("mask-overlap", boundedOptional(maskQuad("mask-overlap", 60, -0.5, -0.5, 2.0), withMaskBounds));
        final List<McpMeshRasterizer.PickMesh> meshes = List.of(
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
                        new McpMeshRasterizer.PickQueryPoint(0.5, 0.5),
                        new McpMeshRasterizer.PickQueryPoint(1.2, 0.3),
                        new McpMeshRasterizer.PickQueryPoint(-3.0, -3.0)),
                null,
                radiusModel,
                true,
                4);
    }

    private static McpMeshRasterizer.PickMesh boundedOptional(
            final McpMeshRasterizer.PickMesh mesh, final boolean withBounds) {
        if (withBounds) {
            return mesh;
        }
        return new McpMeshRasterizer.PickMesh(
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

    private static int totalHitCount(final List<McpMeshRasterizer.PickPointResult> results) {
        int total = 0;
        for (McpMeshRasterizer.PickPointResult result : results) {
            total += result.hits().size();
        }
        return total;
    }

    private static McpMeshRasterizer.PickHit hit(final List<McpMeshRasterizer.PickHit> hits, final String artMeshId) {
        for (McpMeshRasterizer.PickHit hit : hits) {
            if (artMeshId.equals(hit.artMeshId())) {
                return hit;
            }
        }
        throw new AssertionError("no hit for " + artMeshId + " in " + hits);
    }

    private static int totalTriangleCount(final Map<String, McpMeshRasterizer.PickMesh> masks) {
        int total = 0;
        for (McpMeshRasterizer.PickMesh mask : masks.values()) {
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
            final Map<String, McpMeshRasterizer.PickMesh> meshesById,
            final boolean invertedMask) {
        if (maskIds == null || maskIds.isEmpty()) {
            return 1.0;
        }
        double coverage = 0.0;
        final double[] texCoord = new double[2];
        for (String maskId : maskIds) {
            final McpMeshRasterizer.PickMesh maskMesh = meshesById.get(maskId);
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
            final double mx, final double my, final McpMeshRasterizer.PickMesh mesh, final double[] texCoord) {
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

    private static McpMeshRasterizer.PickMesh maskQuad(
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

    private static McpMeshRasterizer.PickMesh clipped(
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

    private static McpMeshRasterizer.PickMesh mesh(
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
        return new McpMeshRasterizer.PickMesh(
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
}
