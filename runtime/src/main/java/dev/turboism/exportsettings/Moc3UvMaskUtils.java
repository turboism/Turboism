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

    /** Dilates a binary mask by {@code radius} four-connected steps using at most two ping-pong buffers. */
    static boolean[] dilateMask(final boolean[] mask, final int width, final int height, final int radius) {
        if (radius <= 0) {
            return mask;
        }
        boolean[] current = mask;
        boolean[] next = new boolean[mask.length];
        boolean[] spare = null;
        for (int step = 0; step < radius; step++) {
            for (int y = 0; y < height; y++) {
                final int row = y * width;
                for (int x = 0; x < width; x++) {
                    final int idx = row + x;
                    next[idx] = current[idx]
                            || (x > 0 && current[idx - 1])
                            || (x + 1 < width && current[idx + 1])
                            || (y > 0 && current[idx - width])
                            || (y + 1 < height && current[idx + width]);
                }
            }
            if (step == 0) {
                current = next;
                if (radius > 1) {
                    spare = new boolean[mask.length];
                    next = spare;
                }
            } else {
                final boolean[] previous = current;
                current = next;
                next = previous;
            }
        }
        return current;
    }

    /**
     * Computes exact squared Euclidean distance to the nearest {@code true} pixel in
     * {@code forbidden}, capped at {@code capSq} (where {@code 1 <= capSq <= Byte.MAX_VALUE}),
     * using cache-friendly row-major sweeps.
     */
    static byte[] cappedSquaredDistanceTransform(
            final boolean[] forbidden, final int width, final int height, final int capSq) {
        if (capSq < 1 || capSq > Byte.MAX_VALUE) {
            throw new IllegalArgumentException("capSq must be in [1, 127]: " + capSq);
        }
        final int size = width * height;
        final byte[] result = new byte[size];
        if (size == 0) {
            return result;
        }
        final int maxRadius = (int) Math.ceil(Math.sqrt(capSq));
        final byte maxRadiusByte = (byte) maxRadius;
        final byte capByte = (byte) capSq;

        // Pass 1 computes vertical distance in pure row-major order to avoid power-of-two stride misses.
        for (int x = 0; x < width; x++) {
            result[x] = forbidden[x] ? 0 : maxRadiusByte;
        }
        for (int y = 1; y < height; y++) {
            final int row = y * width;
            final int prev = row - width;
            for (int x = 0; x < width; x++) {
                if (forbidden[row + x]) {
                    result[row + x] = 0;
                } else {
                    final int up = result[prev + x] + 1;
                    result[row + x] = up < maxRadius ? (byte) up : maxRadiusByte;
                }
            }
        }
        for (int y = height - 2; y >= 0; y--) {
            final int row = y * width;
            final int next = row + width;
            for (int x = 0; x < width; x++) {
                final int cur = result[row + x];
                final int down = result[next + x] + 1;
                if (down < cur) {
                    result[row + x] = (byte) down;
                }
            }
        }

        // Pass 2 computes the exact 1D lower envelope of parabolas along each row, skipping distant sites.
        final byte[] rowVDist = new byte[width];
        final int[] v = new int[width];
        final double[] z = new double[width + 1];
        for (int y = 0; y < height; y++) {
            final int rowOffset = y * width;
            System.arraycopy(result, rowOffset, rowVDist, 0, width);

            int k = -1;
            for (int q = 0; q < width; q++) {
                final int dy = rowVDist[q];
                if (dy >= maxRadius) {
                    continue;
                }
                final int fq = dy * dy;
                if (k < 0) {
                    k = 0;
                    v[0] = q;
                    z[0] = Double.NEGATIVE_INFINITY;
                    z[1] = Double.POSITIVE_INFINITY;
                    continue;
                }
                int pv = v[k];
                int pDy = rowVDist[pv];
                double s = intersectParabolas(q, fq, pv, pDy * pDy);
                while (s <= z[k]) {
                    k--;
                    if (k < 0) {
                        break;
                    }
                    pv = v[k];
                    pDy = rowVDist[pv];
                    s = intersectParabolas(q, fq, pv, pDy * pDy);
                }
                k++;
                v[k] = q;
                z[k] = k == 0 ? Double.NEGATIVE_INFINITY : s;
                z[k + 1] = Double.POSITIVE_INFINITY;
            }

            if (k < 0) {
                Arrays.fill(result, rowOffset, rowOffset + width, capByte);
                continue;
            }

            int envelopeIndex = 0;
            for (int x = 0; x < width; x++) {
                while (z[envelopeIndex + 1] < x) {
                    envelopeIndex++;
                }
                final int vx = v[envelopeIndex];
                final int dx = x - vx;
                if (dx >= maxRadius || dx <= -maxRadius) {
                    result[rowOffset + x] = capByte;
                } else {
                    final int dy = rowVDist[vx];
                    final int distSq = dx * dx + dy * dy;
                    result[rowOffset + x] = distSq < capSq ? (byte) distSq : capByte;
                }
            }
        }
        return result;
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
