package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.HashMix64;

/**
 * Provides fast array fingerprinting, point-digest mixing, and spatial grid sizing helpers for
 * mesh editing accelerators.
 */
final class MeshArrayFingerprint {

    private static final int SHIFT_TOP = 30;
    private static final double MIN_CELL_DIMENSION = 1.0e-4;
    private static final int MIN_GRID_SIDE = 4;
    private static final int MAX_GRID_SIDE = 96;

    private MeshArrayFingerprint() {}

    /**
     * Computes a deterministic 64-bit digest over a position array and an index array.
     *
     * <p>Detects in-place array edits without allocating or mutating caller state.
     *
     * @param positions flat vertex coordinates
     * @param indices triangle or edge index array
     * @param step coordinate stride per vertex
     * @return combined 64-bit content digest
     */
    static long fingerprint(final float[] positions, final int[] indices, final int step) {
        long hash = HashMix64.mix(HashMix64.SPLITMIX_GAMMA ^ (((long) positions.length) << SHIFT_TOP) ^ step);
        hash = HashMix64.fingerprintFloats(hash, positions);
        hash = HashMix64.mix(hash ^ indices.length);
        return HashMix64.fingerprintInts(hash, indices);
    }

    /**
     * Mixes one editable-mesh point's coordinates and tag into a running 64-bit digest.
     *
     * @param hash prior running digest
     * @param x point x-coordinate
     * @param y point y-coordinate
     * @param tag point identifier or index bits
     * @return updated 64-bit digest
     */
    static long mixPoint(final long hash, final float x, final float y, final long tag) {
        final long xy = (Float.floatToRawIntBits(x) & HashMix64.LOW_INT_MASK)
                | ((Float.floatToRawIntBits(y) & HashMix64.LOW_INT_MASK) << Integer.SIZE);
        return HashMix64.mix(hash ^ xy ^ tag);
    }

    /**
     * Computes a uniform grid resolution matching domain aspect ratio and primitive count.
     *
     * @param spanX domain width
     * @param spanY domain height
     * @param itemCount total indexed geometric primitives
     * @return packed {@code [gridWidth, gridHeight]}
     */
    static int[] gridDimensions(final double spanX, final double spanY, final int itemCount) {
        final double safeX = Math.max(spanX, MIN_CELL_DIMENSION);
        final double safeY = Math.max(spanY, MIN_CELL_DIMENSION);
        final double area = safeX * safeY;
        final double targetCellSize = Math.sqrt(area / Math.max(1, itemCount));
        final double clampedCell = Math.max(targetCellSize, MIN_CELL_DIMENSION);
        final int width = clamp((int) Math.ceil(safeX / clampedCell), MIN_GRID_SIDE, MAX_GRID_SIDE);
        final int height = clamp((int) Math.ceil(safeY / clampedCell), MIN_GRID_SIDE, MAX_GRID_SIDE);
        return new int[] {width, height};
    }

    /**
     * Finalizes a 64-bit integer mixing step.
     *
     * @param value input bits
     * @return well-distributed 64-bit hash
     */
    static long mix(final long value) {
        return HashMix64.mix(value);
    }

    private static int clamp(final int value, final int min, final int max) {
        if (value < min) {
            return min;
        }
        return Math.min(value, max);
    }
}
