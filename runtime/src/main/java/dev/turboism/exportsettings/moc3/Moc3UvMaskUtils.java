package dev.turboism.exportsettings.moc3;

import java.util.Arrays;

/**
 * Stateless UV-triangle rasterization and exact Euclidean distance-transform utilities shared by
 * texture-atlas scrambling and visible texture-gutter watermarking.
 */
public final class Moc3UvMaskUtils {

    /** Number of float components per UV coordinate (u, v). */
    public static final int FLOATS_PER_UV = 2;
    /** Number of vertex indices per triangle. */
    public static final int INDICES_PER_TRIANGLE = 3;

    private static final float PIXEL_CENTER_OFFSET = 0.5f;
    private static final float EDGE_EPSILON = 1e-4f;
    private static final double PARABOLA_DENOMINATOR_SCALE = 2.0;

    private Moc3UvMaskUtils() {}

    /**
     * Rasterizes all triangles of one ArtMesh into {@code mask} over the sub-rectangle
     * {@code [offsetX, offsetX + maskW) x [offsetY, offsetY + maskH)} in atlas pixel space.
     *
     * @param mask output occupancy mask of length {@code maskW * maskH}
     * @param maskW width of {@code mask} in pixels
     * @param maskH height of {@code mask} in pixels
     * @param offsetX X origin of {@code mask} in atlas pixel coordinates
     * @param offsetY Y origin of {@code mask} in atlas pixel coordinates
     * @param uvBegin starting float offset in {@code uvs} for this mesh
     * @param idxBegin starting index offset in {@code indices} for this mesh
     * @param idxCount number of triangle vertex indices in this mesh
     * @param uvs flat UV float buffer for the model
     * @param indices flat triangle index buffer for the model
     * @param atlasW full atlas width in pixels
     * @param atlasH full atlas height in pixels
     */
    public static void rasterizeMeshTriangles(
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

    /**
     * Rasterizes a single triangle into {@code mask} using pixel-center sampling with edge tolerance.
     *
     * @param mask output occupancy mask of length {@code maskW * maskH}
     * @param maskW width of {@code mask} in pixels
     * @param maskH height of {@code mask} in pixels
     * @param x0 first vertex X coordinate
     * @param y0 first vertex Y coordinate
     * @param x1 second vertex X coordinate
     * @param y1 second vertex Y coordinate
     * @param x2 third vertex X coordinate
     * @param y2 third vertex Y coordinate
     */
    public static void rasterizeTriangle(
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

    /**
     * Dilates a binary mask by {@code radius} four-connected steps using at most two ping-pong buffers.
     *
     * @param mask input binary mask
     * @param width mask width in pixels
     * @param height mask height in pixels
     * @param radius number of dilation steps
     * @return dilated binary mask
     */
    public static boolean[] dilateMask(final boolean[] mask, final int width, final int height, final int radius) {
        if (radius <= 0) {
            return mask;
        }
        return dilateMask(mask, width, height, radius, new MaskWorkspace());
    }

    /**
     * Dilates a binary mask by {@code radius} four-connected steps without mutating {@code mask},
     * reusing ping-pong scratch buffers inside {@code workspace} and returning an exact-length copy.
     *
     * @param mask input binary mask
     * @param width mask width in pixels
     * @param height mask height in pixels
     * @param radius number of dilation steps
     * @param workspace reusable ping-pong buffer workspace
     * @return dilated binary mask copy
     */
    public static boolean[] dilateMask(
            final boolean[] mask, final int width, final int height, final int radius, final MaskWorkspace workspace) {
        if (radius <= 0) {
            return mask;
        }
        final int area = width * height;
        if (area <= 0) {
            return new boolean[0];
        }
        workspace.ensureCapacity(area);
        boolean[] current = workspace.bufA;
        boolean[] next = workspace.bufB;
        dilateStep(mask, current, width, height);
        for (int step = 1; step < radius; step++) {
            dilateStep(current, next, width, height);
            final boolean[] previous = current;
            current = next;
            next = previous;
        }
        return Arrays.copyOf(current, area);
    }

    /**
     * Dilates the primary buffer ({@link MaskWorkspace#primary()}) by {@code radius} four-connected
     * steps using ping-pong reuse inside {@code workspace}. The returned array is owned by
     * {@code workspace} and valid in {@code [0, width * height)} until the next workspace operation.
     *
     * @param workspace workspace whose primary buffer holds the input mask
     * @param width mask width in pixels
     * @param height mask height in pixels
     * @param radius number of dilation steps
     * @return workspace-owned buffer containing the dilated mask
     */
    public static boolean[] dilateWorkspaceMask(
            final MaskWorkspace workspace, final int width, final int height, final int radius) {
        final int area = width * height;
        if (area <= 0) {
            return workspace.bufA;
        }
        workspace.ensureCapacity(area);
        if (radius <= 0) {
            return workspace.bufA;
        }
        boolean[] current = workspace.bufA;
        boolean[] next = workspace.bufB;
        for (int step = 0; step < radius; step++) {
            dilateStep(current, next, width, height);
            final boolean[] previous = current;
            current = next;
            next = previous;
        }
        return current;
    }

    private static void dilateStep(final boolean[] source, final boolean[] target, final int width, final int height) {
        for (int y = 0; y < height; y++) {
            final int row = y * width;
            for (int x = 0; x < width; x++) {
                final int idx = row + x;
                target[idx] = source[idx]
                        || (x > 0 && source[idx - 1])
                        || (x + 1 < width && source[idx + 1])
                        || (y > 0 && source[idx - width])
                        || (y + 1 < height && source[idx + width]);
            }
        }
    }

    /**
     * Computes exact squared Euclidean distance to the nearest {@code true} pixel in
     * {@code forbidden}, capped at {@code capSq} (where {@code 1 <= capSq <= Byte.MAX_VALUE}),
     * using cache-friendly row-major sweeps.
     *
     * @param forbidden occupancy mask of forbidden pixels
     * @param width mask width in pixels
     * @param height mask height in pixels
     * @param capSq maximum squared distance cap in {@code [1, 127]}
     * @return per-pixel capped squared distance array
     */
    public static byte[] cappedSquaredDistanceTransform(
            final boolean[] forbidden, final int width, final int height, final int capSq) {
        if (capSq < 1 || capSq > Byte.MAX_VALUE) {
            throw new IllegalArgumentException("capSq must be in [1, 127]: " + capSq);
        }
        final int size = width * height;
        if (size == 0) {
            return new byte[0];
        }
        return cappedSquaredDistanceTransform(forbidden, width, height, capSq, new DistanceTransformWorkspace());
    }

    /**
     * Computes exact squared Euclidean distance to the nearest {@code true} pixel in
     * {@code forbidden}, capped at {@code capSq} (where {@code 1 <= capSq <= Byte.MAX_VALUE}),
     * reusing scratch and output buffers from {@code workspace}. The returned array is owned by
     * {@code workspace} and valid in {@code [0, width * height)} until the next call.
     *
     * @param forbidden occupancy mask of forbidden pixels
     * @param width mask width in pixels
     * @param height mask height in pixels
     * @param capSq maximum squared distance cap in {@code [1, 127]}
     * @param workspace reusable distance-transform scratch workspace
     * @return workspace-owned per-pixel capped squared distance array
     */
    public static byte[] cappedSquaredDistanceTransform(
            final boolean[] forbidden,
            final int width,
            final int height,
            final int capSq,
            final DistanceTransformWorkspace workspace) {
        if (capSq < 1 || capSq > Byte.MAX_VALUE) {
            throw new IllegalArgumentException("capSq must be in [1, 127]: " + capSq);
        }
        final int size = width * height;
        if (size == 0) {
            return workspace.distSq;
        }
        workspace.ensureCapacity(width, size);
        final byte[] result = workspace.distSq;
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
        final byte[] rowVDist = workspace.rowVDist;
        final int[] v = workspace.parabolaV;
        final double[] z = workspace.parabolaZ;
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

    /** Reusable ping-pong boolean mask buffers avoiding per-ArtMesh temporary array allocations. */
    public static final class MaskWorkspace {
        private static final boolean[] EMPTY = new boolean[0];

        boolean[] bufA = EMPTY;
        boolean[] bufB = EMPTY;
        private int allocationCount;

        /** Creates an empty reusable mask workspace. */
        public MaskWorkspace() {}

        /**
         * Ensures both internal ping-pong buffers can hold at least {@code requiredSize} elements.
         *
         * @param requiredSize minimum required buffer length
         */
        public void ensureCapacity(final int requiredSize) {
            if (bufA.length < requiredSize) {
                bufA = new boolean[requiredSize];
                bufB = new boolean[requiredSize];
                allocationCount += 2;
            }
        }

        /**
         * Clears the first {@code requiredSize} entries of the primary buffer and returns it.
         *
         * @param requiredSize number of entries to clear and make available
         * @return cleared primary buffer
         */
        public boolean[] clearPrimary(final int requiredSize) {
            ensureCapacity(requiredSize);
            Arrays.fill(bufA, 0, requiredSize, false);
            return bufA;
        }

        /**
         * Returns the primary workspace buffer.
         *
         * @return primary boolean buffer
         */
        public boolean[] primary() {
            return bufA;
        }

        /**
         * Returns the cumulative number of backing arrays allocated by this workspace.
         *
         * @return allocation count
         */
        public int allocationCount() {
            return allocationCount;
        }
    }

    /** Reusable buffers for {@link #cappedSquaredDistanceTransform} across multiple atlas pages. */
    public static final class DistanceTransformWorkspace {
        private static final byte[] EMPTY_BYTES = new byte[0];
        private static final int[] EMPTY_INTS = new int[0];
        private static final double[] EMPTY_DOUBLES = new double[0];

        byte[] distSq = EMPTY_BYTES;
        byte[] rowVDist = EMPTY_BYTES;
        int[] parabolaV = EMPTY_INTS;
        double[] parabolaZ = EMPTY_DOUBLES;
        private int distSqAllocations;

        /** Creates an empty reusable distance-transform workspace. */
        public DistanceTransformWorkspace() {}

        /**
         * Ensures output and per-row scratch arrays can accommodate {@code width} and {@code size}.
         *
         * @param width atlas row width in pixels
         * @param size total pixel count ({@code width * height})
         */
        public void ensureCapacity(final int width, final int size) {
            if (distSq.length < size) {
                distSq = new byte[size];
                distSqAllocations++;
            }
            if (rowVDist.length < width) {
                rowVDist = new byte[width];
                parabolaV = new int[width];
                parabolaZ = new double[width + 1];
            }
        }

        /**
         * Returns the number of times the {@code distSq} output buffer has been allocated.
         *
         * @return allocation count for {@code distSq}
         */
        public int distSqAllocations() {
            return distSqAllocations;
        }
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
