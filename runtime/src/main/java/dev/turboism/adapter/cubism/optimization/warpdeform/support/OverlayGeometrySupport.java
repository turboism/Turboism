package dev.turboism.adapter.cubism.optimization.warpdeform.support;

import java.util.Arrays;

/**
 * Pure geometry and color-buffer builders for warp-deformer corner, grid-line, and weight-map overlays.
 */
public final class OverlayGeometrySupport {

    private static final int COORD_STRIDE = 2;
    private static final int COLOR_STRIDE = 4;
    private static final float ZERO_F = 0.0f;
    private static final float WEIGHT_NEIGHBOR_DIVISOR = 4.0f;

    private OverlayGeometrySupport() {}

    /**
     * Populates the 4 corner indicator triangles (24 floats) for a warp grid.
     *
     * @param out destination 24-float array
     * @param pos source grid positions
     * @param col grid column count
     * @param row grid row count
     * @param fx horizontal interpolation fraction
     * @param fy vertical interpolation fraction
     */
    public static void fillCornerPositions(
            final float[] out, final float[] pos, final int col, final int row, final float fx, final float fy) {
        final int stride = col + 1;
        final int nwIdx = 0;
        final int nwS = stride * COORD_STRIDE;
        final int nwE = COORD_STRIDE;
        final int neIdx = col * COORD_STRIDE;
        final int neS = (stride + col) * COORD_STRIDE;
        final int neW = (col - 1) * COORD_STRIDE;
        final int swIdx = (row * stride) * COORD_STRIDE;
        final int swN = ((row - 1) * stride) * COORD_STRIDE;
        final int swE = (row * stride + 1) * COORD_STRIDE;
        final int seIdx = (row * stride + col) * COORD_STRIDE;
        final int seN = ((row - 1) * stride + col) * COORD_STRIDE;
        final int seW = (row * stride + col - 1) * COORD_STRIDE;

        // Triangle 0: NW
        out[0] = pos[nwIdx];
        out[1] = pos[nwIdx + 1];
        out[2] = lerp(pos[nwIdx], pos[nwE], fx);
        out[3] = lerp(pos[nwIdx + 1], pos[nwE + 1], fy);
        out[4] = lerp(pos[nwIdx], pos[nwS], fx);
        out[5] = lerp(pos[nwIdx + 1], pos[nwS + 1], fy);
        // Triangle 1: NE
        out[6] = pos[neIdx];
        out[7] = pos[neIdx + 1];
        out[8] = lerp(pos[neIdx], pos[neS], fx);
        out[9] = lerp(pos[neIdx + 1], pos[neS + 1], fy);
        out[10] = lerp(pos[neIdx], pos[neW], fx);
        out[11] = lerp(pos[neIdx + 1], pos[neW + 1], fy);
        // Triangle 2: SW
        out[12] = pos[swIdx];
        out[13] = pos[swIdx + 1];
        out[14] = lerp(pos[swIdx], pos[swN], fx);
        out[15] = lerp(pos[swIdx + 1], pos[swN + 1], fy);
        out[16] = lerp(pos[swIdx], pos[swE], fx);
        out[17] = lerp(pos[swIdx + 1], pos[swE + 1], fy);
        // Triangle 3: SE
        out[18] = pos[seIdx];
        out[19] = pos[seIdx + 1];
        out[20] = lerp(pos[seIdx], pos[seW], fx);
        out[21] = lerp(pos[seIdx + 1], pos[seW + 1], fy);
        out[22] = lerp(pos[seIdx], pos[seN], fx);
        out[23] = lerp(pos[seIdx + 1], pos[seN + 1], fy);
    }

    private static float lerp(final float a, final float b, final float t) {
        return a + (b - a) * t;
    }

    /**
     * Builds the perimeter (major) line index buffer for a {@code col x row} warp grid.
     *
     * @param col grid column count
     * @param row grid row count
     * @param len expected index buffer length
     * @return line index array
     */
    public static int[] buildMajorLineIndices(final int col, final int row, final int len) {
        final int[] indices = new int[len];
        final int stride = col + 1;
        int idx = 0;
        for (int c = 0; c <= col; c += Math.max(col, 1)) {
            for (int r = 0; r < row; r++) {
                indices[idx++] = c + r * stride;
                indices[idx++] = c + (r + 1) * stride;
            }
            if (col == 0) {
                break;
            }
        }
        for (int r = 0; r <= row; r += Math.max(row, 1)) {
            for (int c = 0; c < col; c++) {
                indices[idx++] = c + r * stride;
                indices[idx++] = c + 1 + r * stride;
            }
            if (row == 0) {
                break;
            }
        }
        return indices;
    }

    /**
     * Builds the full interior (detail) line index buffer for a {@code col x row} warp grid.
     *
     * @param col grid column count
     * @param row grid row count
     * @param len expected index buffer length
     * @return line index array
     */
    public static int[] buildDetailLineIndices(final int col, final int row, final int len) {
        final int[] indices = new int[len];
        final int stride = col + 1;
        int idx = 0;
        for (int c = 0; c <= col; c++) {
            for (int r = 0; r < row; r++) {
                indices[idx++] = c + r * stride;
                indices[idx++] = c + (r + 1) * stride;
            }
        }
        for (int r = 0; r <= row; r++) {
            for (int c = 0; c < col; c++) {
                indices[idx++] = c + r * stride;
                indices[idx++] = c + 1 + r * stride;
            }
        }
        return indices;
    }

    /**
     * Populates triangle-fan mesh positions and indices for a soft-selection weight map.
     *
     * @param pos source grid positions
     * @param col grid column count
     * @param row grid row count
     * @param meshPositions destination mesh vertex positions
     * @param meshIndices destination mesh triangle indices
     */
    public static void fillWeightMapGeometry(
            final float[] pos, final int col, final int row, final float[] meshPositions, final int[] meshIndices) {
        final int colPlus1 = col + 1;
        int posWrite = 0;
        int idxWrite = 0;
        for (int r = 0; r < row; r++) {
            final int rowGridOffset = r * colPlus1;
            final int centersStart = posWrite + colPlus1 * COORD_STRIDE;
            for (int c = 0; c < col; c++) {
                final int tl = rowGridOffset + c;
                final int tr = tl + 1;
                final int bl = tl + colPlus1;
                final int br = bl + 1;

                meshPositions[posWrite++] = pos[tl * COORD_STRIDE];
                meshPositions[posWrite++] = pos[tl * COORD_STRIDE + 1];

                final int centerOut = centersStart + c * COORD_STRIDE;
                meshPositions[centerOut] = (pos[tl * COORD_STRIDE]
                                + pos[tr * COORD_STRIDE]
                                + pos[bl * COORD_STRIDE]
                                + pos[br * COORD_STRIDE])
                        / WEIGHT_NEIGHBOR_DIVISOR;
                meshPositions[centerOut + 1] = (pos[tl * COORD_STRIDE + 1]
                                + pos[tr * COORD_STRIDE + 1]
                                + pos[bl * COORD_STRIDE + 1]
                                + pos[br * COORD_STRIDE + 1])
                        / WEIGHT_NEIGHBOR_DIVISOR;

                final int tlMesh = r * (colPlus1 + col) + c;
                final int trMesh = tlMesh + 1;
                final int centerMesh = tlMesh + colPlus1;
                final int blMesh = centerMesh + col;
                final int brMesh = blMesh + 1;

                meshIndices[idxWrite++] = centerMesh;
                meshIndices[idxWrite++] = tlMesh;
                meshIndices[idxWrite++] = trMesh;
                meshIndices[idxWrite++] = centerMesh;
                meshIndices[idxWrite++] = trMesh;
                meshIndices[idxWrite++] = brMesh;
                meshIndices[idxWrite++] = centerMesh;
                meshIndices[idxWrite++] = brMesh;
                meshIndices[idxWrite++] = blMesh;
                meshIndices[idxWrite++] = centerMesh;
                meshIndices[idxWrite++] = blMesh;
                meshIndices[idxWrite++] = tlMesh;
            }
            final int rightEnd = (rowGridOffset + col) * COORD_STRIDE;
            meshPositions[posWrite++] = pos[rightEnd];
            meshPositions[posWrite++] = pos[rightEnd + 1];
            posWrite += col * COORD_STRIDE;
        }
        final int bottomRowOffset = row * colPlus1 * COORD_STRIDE;
        System.arraycopy(pos, bottomRowOffset, meshPositions, posWrite, colPlus1 * COORD_STRIDE);
    }

    /**
     * Populates premultiplied RGBA vertex colors for a soft-selection weight map.
     *
     * @param weights per-grid-point selection weights
     * @param gridPointCount number of grid points
     * @param meshVertexCount total mesh vertex count including cell centers
     * @param col grid column count
     * @param red base red channel
     * @param green base green channel
     * @param blue base blue channel
     * @param baseAlpha base alpha channel
     * @param colors destination RGBA color buffer
     */
    public static void fillWeightMapColors(
            final float[] weights,
            final int gridPointCount,
            final int meshVertexCount,
            final int col,
            final float red,
            final float green,
            final float blue,
            final float baseAlpha,
            final float[] colors) {
        Arrays.fill(colors, ZERO_F);
        final int colPlus1 = col + 1;
        for (int v = 0; v < gridPointCount; v++) {
            final float raw = weights[v];
            final float alpha = (Float.isNaN(raw) || raw == ZERO_F) ? ZERO_F : raw * baseAlpha;
            final int rowIdx = v / colPlus1;
            final int colIdx = v % colPlus1;
            final int meshIdx = v + rowIdx * col;
            final int colorOff = meshIdx * COLOR_STRIDE;
            colors[colorOff] = red * alpha;
            colors[colorOff + 1] = green * alpha;
            colors[colorOff + 2] = blue * alpha;
            colors[colorOff + 3] = alpha;
            if (alpha == ZERO_F) {
                continue;
            }
            final float delta = alpha / WEIGHT_NEIGHBOR_DIVISOR;
            final int tlCenter = meshIdx - col - 1;
            final int trCenter = meshIdx - col;
            final int blCenter = meshIdx + col;
            final int brCenter = meshIdx + col + 1;
            if (colIdx == 0) {
                accumulateCenterColor(colors, trCenter, meshVertexCount, delta, red, green, blue);
                accumulateCenterColor(colors, brCenter, meshVertexCount, delta, red, green, blue);
            } else if (colIdx == col) {
                accumulateCenterColor(colors, tlCenter, meshVertexCount, delta, red, green, blue);
                accumulateCenterColor(colors, blCenter, meshVertexCount, delta, red, green, blue);
            } else {
                accumulateCenterColor(colors, tlCenter, meshVertexCount, delta, red, green, blue);
                accumulateCenterColor(colors, trCenter, meshVertexCount, delta, red, green, blue);
                accumulateCenterColor(colors, blCenter, meshVertexCount, delta, red, green, blue);
                accumulateCenterColor(colors, brCenter, meshVertexCount, delta, red, green, blue);
            }
        }
    }

    private static void accumulateCenterColor(
            final float[] colors,
            final int vertexIndex,
            final int meshVertexCount,
            final float delta,
            final float red,
            final float green,
            final float blue) {
        if (vertexIndex < 0 || vertexIndex >= meshVertexCount) {
            return;
        }
        final int base = vertexIndex * COLOR_STRIDE;
        final float nextAlpha = colors[base + 3] + delta;
        colors[base] = red * nextAlpha;
        colors[base + 1] = green * nextAlpha;
        colors[base + 2] = blue * nextAlpha;
        colors[base + 3] = nextAlpha;
    }
}
