package dev.turboism.exportsettings;

import java.util.Arrays;

/**
 * Stateless UV-triangle rasterization and exact Euclidean distance-transform utilities shared by
 * texture-atlas scrambling and visible texture-gutter watermarking.
 */
final class Moc3UvMaskUtils {

    static final int FLOATS_PER_UV = 2;
    static final int INDICES_PER_TRIANGLE = 3;

    private static final float PIXEL_CENTER_OFFSET = 0.5f;
    private static final float EDGE_EPSILON = 1e-4f;
    private static final int DISTANCE_INFINITY = 100_000_000;
    private static final int VERTICAL_INFINITY_STEPS = 10_000;
    private static final double PARABOLA_DENOMINATOR_SCALE = 2.0;

    private Moc3UvMaskUtils() {}

    /**
     * Rasterizes all triangles of one ArtMesh into {@code mask} over the sub-rectangle
     * {@code [offsetX, offsetX + maskW) x [offsetY, offsetY + maskH)} in atlas pixel space.
     */
    static void rasterizeMeshTriangles(
            final boolean[] mask,
            final int maskW,
            final int maskH,
            final int offsetX,
            final int offsetY,
            final int uvBegin,
            final int idxBegin,
            final int idxCount,
            final float[] uvs,
            final int[] indices,
            final int atlasW,
            final int atlasH) {
        for (int t = 0; t + INDICES_PER_TRIANGLE - 1 < idxCount; t += INDICES_PER_TRIANGLE) {
            final int i0 = indices[idxBegin + t];
            final int i1 = indices[idxBegin + t + 1];
            final int i2 = indices[idxBegin + t + 2];
            final int o0 = uvBegin + i0 * FLOATS_PER_UV;
            final int o1 = uvBegin + i1 * FLOATS_PER_UV;
            final int o2 = uvBegin + i2 * FLOATS_PER_UV;
            if (o0 < 0 || o0 + 1 >= uvs.length || o1 < 0 || o1 + 1 >= uvs.length || o2 < 0 || o2 + 1 >= uvs.length) {
                continue;
            }
            final float x0 = uvs[o0] * atlasW - offsetX;
            final float y0 = uvs[o0 + 1] * atlasH - offsetY;
            final float x1 = uvs[o1] * atlasW - offsetX;
            final float y1 = uvs[o1 + 1] * atlasH - offsetY;
            final float x2 = uvs[o2] * atlasW - offsetX;
            final float y2 = uvs[o2 + 1] * atlasH - offsetY;
            rasterizeTriangle(mask, maskW, maskH, x0, y0, x1, y1, x2, y2);
        }
    }

    /** Rasterizes a single triangle into {@code mask} using pixel-center sampling with edge tolerance. */
    static void rasterizeTriangle(
            final boolean[] mask,
            final int maskW,
            final int maskH,
            final float x0,
            final float y0,
            final float x1,
            final float y1,
            final float x2,
            final float y2) {
        final int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        final int maxX = Math.min(maskW - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        final int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        final int maxY = Math.min(maskH - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));

        for (int y = minY; y <= maxY; y++) {
            final float py = y + PIXEL_CENTER_OFFSET;
            final int row = y * maskW;
            for (int x = minX; x <= maxX; x++) {
                final float px = x + PIXEL_CENTER_OFFSET;
                if (pointInTriangleOrEdge(px, py, x0, y0, x1, y1, x2, y2)) {
                    mask[row + x] = true;
                }
            }
        }
    }

    /** Dilates a binary mask by {@code radius} four-connected steps to preserve antialiased borders. */
    static boolean[] dilateMask(final boolean[] mask, final int width, final int height, final int radius) {
        boolean[] current = mask;
        for (int step = 0; step < radius; step++) {
            final boolean[] next = Arrays.copyOf(current, current.length);
            for (int y = 0; y < height; y++) {
                final int row = y * width;
                for (int x = 0; x < width; x++) {
                    if (current[row + x]) {
                        continue;
                    }
                    if ((x > 0 && current[row + x - 1])
                            || (x + 1 < width && current[row + x + 1])
                            || (y > 0 && current[row - width + x])
                            || (y + 1 < height && current[row + width + x])) {
                        next[row + x] = true;
                    }
                }
            }
            current = next;
        }
        return current;
    }

    /**
     * Computes exact squared Euclidean distance from every pixel to the nearest {@code true} pixel
     * in {@code forbidden} using a separable two-pass transform.
     */
    static int[] squaredDistanceTransform(final boolean[] forbidden, final int width, final int height) {
        final int size = width * height;
        final int[] distSq = new int[size];

        // Pass 1 computes vertical squared distance per column via top-down and bottom-up sweeps.
        final int[] colDist = new int[height];
        for (int x = 0; x < width; x++) {
            int d = VERTICAL_INFINITY_STEPS;
            for (int y = 0; y < height; y++) {
                if (forbidden[y * width + x]) {
                    d = 0;
                } else if (d < VERTICAL_INFINITY_STEPS) {
                    d++;
                }
                colDist[y] = d;
            }
            d = VERTICAL_INFINITY_STEPS;
            for (int y = height - 1; y >= 0; y--) {
                if (forbidden[y * width + x]) {
                    d = 0;
                } else if (d < VERTICAL_INFINITY_STEPS) {
                    d++;
                }
                final int best = Math.min(colDist[y], d);
                distSq[y * width + x] = best >= VERTICAL_INFINITY_STEPS ? DISTANCE_INFINITY : best * best;
            }
        }

        // Pass 2 computes the exact 1D lower envelope of parabolas along each row.
        final int[] rowInput = new int[width];
        final int[] v = new int[width];
        final double[] z = new double[width + 1];
        for (int y = 0; y < height; y++) {
            final int rowOffset = y * width;
            System.arraycopy(distSq, rowOffset, rowInput, 0, width);

            int k = -1;
            for (int q = 0; q < width; q++) {
                final int fq = rowInput[q];
                if (fq >= DISTANCE_INFINITY) {
                    continue;
                }
                if (k < 0) {
                    k = 0;
                    v[0] = q;
                    z[0] = Double.NEGATIVE_INFINITY;
                    z[1] = Double.POSITIVE_INFINITY;
                    continue;
                }
                double s = intersectParabolas(q, fq, v[k], rowInput[v[k]]);
                while (s <= z[k]) {
                    k--;
                    if (k < 0) {
                        break;
                    }
                    s = intersectParabolas(q, fq, v[k], rowInput[v[k]]);
                }
                k++;
                v[k] = q;
                z[k] = k == 0 ? Double.NEGATIVE_INFINITY : s;
                z[k + 1] = Double.POSITIVE_INFINITY;
            }

            if (k < 0) {
                Arrays.fill(distSq, rowOffset, rowOffset + width, DISTANCE_INFINITY);
                continue;
            }

            int envelopeIndex = 0;
            for (int x = 0; x < width; x++) {
                while (z[envelopeIndex + 1] < x) {
                    envelopeIndex++;
                }
                final int dx = x - v[envelopeIndex];
                distSq[rowOffset + x] = dx * dx + rowInput[v[envelopeIndex]];
            }
        }
        return distSq;
    }

    private static double intersectParabolas(final int q, final int fq, final int p, final int fp) {
        return ((fq + (double) q * q) - (fp + (double) p * p)) / (PARABOLA_DENOMINATOR_SCALE * (q - p));
    }

    private static boolean pointInTriangleOrEdge(
            final float px,
            final float py,
            final float x0,
            final float y0,
            final float x1,
            final float y1,
            final float x2,
            final float y2) {
        final float d1 = edgeCross(px, py, x0, y0, x1, y1);
        final float d2 = edgeCross(px, py, x1, y1, x2, y2);
        final float d3 = edgeCross(px, py, x2, y2, x0, y0);
        final boolean hasNeg = (d1 < -EDGE_EPSILON) || (d2 < -EDGE_EPSILON) || (d3 < -EDGE_EPSILON);
        final boolean hasPos = (d1 > EDGE_EPSILON) || (d2 > EDGE_EPSILON) || (d3 > EDGE_EPSILON);
        return !(hasNeg && hasPos);
    }

    private static float edgeCross(
            final float px, final float py, final float ax, final float ay, final float bx, final float by) {
        return (px - bx) * (ay - by) - (ax - bx) * (py - by);
    }
}
