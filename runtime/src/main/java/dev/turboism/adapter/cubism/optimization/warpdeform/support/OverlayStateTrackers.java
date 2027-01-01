package dev.turboism.adapter.cubism.optimization.warpdeform.support;

import java.util.Arrays;

/**
 * Per-entity geometry and color upload change trackers for warp-deformer edit overlays.
 */
public final class OverlayStateTrackers {

    /** Number of float coordinates for four 2D corner triangles (4 * 3 * 2). */
    public static final int CORNER_POSITION_FLOATS = 24;

    private OverlayStateTrackers() {}

    /** Tracks last uploaded corner triangle geometry and material color. */
    public static final class CornerOverlayState {

        private final float[] lastPositions = new float[CORNER_POSITION_FLOATS];
        private float[] lastHostPositions;
        private int[] lastHostIndices;
        private boolean hasColor;
        private float lastR;
        private float lastG;
        private float lastB;
        private float lastA;

        /** Creates an empty corner overlay state tracker. */
        public CornerOverlayState() {}

        /**
         * Returns whether the host arrays and candidate corner positions match the last upload.
         *
         * @param hostPos host position array reference
         * @param hostIdx host index array reference
         * @param candidate newly computed corner positions
         * @return {@code true} when geometry upload can be elided
         */
        public boolean matchesGeometry(final float[] hostPos, final int[] hostIdx, final float[] candidate) {
            return lastHostPositions == hostPos
                    && lastHostIndices == hostIdx
                    && Arrays.equals(lastPositions, candidate);
        }

        /**
         * Records uploaded corner geometry arrays and coordinates.
         *
         * @param hostPos host position array reference
         * @param hostIdx host index array reference
         * @param candidate uploaded corner positions
         */
        public void recordGeometry(final float[] hostPos, final int[] hostIdx, final float[] candidate) {
            lastHostPositions = hostPos;
            lastHostIndices = hostIdx;
            System.arraycopy(candidate, 0, lastPositions, 0, CORNER_POSITION_FLOATS);
        }

        /**
         * Returns whether the RGBA color matches the last applied material color.
         *
         * @param r red channel
         * @param g green channel
         * @param b blue channel
         * @param a alpha channel
         * @return {@code true} when color update can be elided
         */
        public boolean matchesColor(final float r, final float g, final float b, final float a) {
            return hasColor
                    && Float.floatToIntBits(lastR) == Float.floatToIntBits(r)
                    && Float.floatToIntBits(lastG) == Float.floatToIntBits(g)
                    && Float.floatToIntBits(lastB) == Float.floatToIntBits(b)
                    && Float.floatToIntBits(lastA) == Float.floatToIntBits(a);
        }

        /**
         * Records the last applied RGBA material color.
         *
         * @param r red channel
         * @param g green channel
         * @param b blue channel
         * @param a alpha channel
         */
        public void recordColor(final float r, final float g, final float b, final float a) {
            hasColor = true;
            lastR = r;
            lastG = g;
            lastB = b;
            lastA = a;
        }
    }

    /** Tracks last uploaded major/detail grid line positions and material color. */
    public static final class LineOverlayState {

        private float[] lastPositions;
        private int lastCol = -1;
        private int lastRow = -1;
        private boolean hasColor;
        private float lastR;
        private float lastG;
        private float lastB;
        private float lastA;

        /** Creates an empty line overlay state tracker. */
        public LineOverlayState() {}

        /**
         * Returns whether line positions and grid dimensions match the last upload.
         *
         * @param pos vertex positions
         * @param col column count
         * @param row row count
         * @return {@code true} when upload can be elided
         */
        public boolean matchesPositions(final float[] pos, final int col, final int row) {
            return lastCol == col && lastRow == row && lastPositions != null && Arrays.equals(lastPositions, pos);
        }

        /**
         * Records uploaded line positions and grid dimensions.
         *
         * @param pos vertex positions
         * @param col column count
         * @param row row count
         */
        public void recordPositions(final float[] pos, final int col, final int row) {
            lastCol = col;
            lastRow = row;
            if (lastPositions == null || lastPositions.length != pos.length) {
                lastPositions = new float[pos.length];
            }
            System.arraycopy(pos, 0, lastPositions, 0, pos.length);
        }

        /**
         * Returns whether the RGBA color matches the last applied material color.
         *
         * @param r red channel
         * @param g green channel
         * @param b blue channel
         * @param a alpha channel
         * @return {@code true} when color update can be elided
         */
        public boolean matchesColor(final float r, final float g, final float b, final float a) {
            return hasColor
                    && Float.floatToIntBits(lastR) == Float.floatToIntBits(r)
                    && Float.floatToIntBits(lastG) == Float.floatToIntBits(g)
                    && Float.floatToIntBits(lastB) == Float.floatToIntBits(b)
                    && Float.floatToIntBits(lastA) == Float.floatToIntBits(a);
        }

        /**
         * Records the last applied RGBA material color.
         *
         * @param r red channel
         * @param g green channel
         * @param b blue channel
         * @param a alpha channel
         */
        public void recordColor(final float r, final float g, final float b, final float a) {
            hasColor = true;
            lastR = r;
            lastG = g;
            lastB = b;
            lastA = a;
        }
    }

    /** Tracks last uploaded float buffer snapshot for selected-point buffer elision. */
    public static final class FloatArraySnapshot {

        private float[] snapshot;

        /** Creates an empty float array snapshot. */
        public FloatArraySnapshot() {}

        /**
         * Compares {@code current} with the recorded snapshot and updates the snapshot on mismatch.
         *
         * @param current current float array contents
         * @return {@code true} when contents were unchanged
         */
        public boolean matchesAndUpdate(final float[] current) {
            if (snapshot != null && Arrays.equals(snapshot, current)) {
                return true;
            }
            if (snapshot == null || snapshot.length != current.length) {
                snapshot = new float[current.length];
            }
            System.arraycopy(current, 0, snapshot, 0, current.length);
            return false;
        }
    }

    /** Tracks last uploaded soft-selection weight-map mesh geometry, colors, and material init. */
    public static final class WeightMapOverlayState {

        private float[] lastHostMeshPositions;
        private int[] lastHostMeshIndices;
        private float[] lastHostMeshColors;
        private float[] lastPositions;
        private int lastCol = -1;
        private int lastRow = -1;
        private float[] lastWeights;
        private int lastWeightCount = -1;
        private float lastR;
        private float lastG;
        private float lastB;
        private float lastA;
        private boolean materialInitialized;

        /** Creates an empty weight-map overlay state tracker. */
        public WeightMapOverlayState() {}

        /**
         * Returns whether material initialization has already completed.
         *
         * @return {@code true} when material color was initialized
         */
        public boolean isMaterialInitialized() {
            return materialInitialized;
        }

        /** Marks material initialization as complete. */
        public void markMaterialInitialized() {
            this.materialInitialized = true;
        }

        /**
         * Returns whether index array identity and grid dimensions match the last upload.
         *
         * @param hostIndices host index array reference
         * @param col column count
         * @param row row count
         * @return {@code true} when index upload can be elided
         */
        public boolean matchesDimensions(final int[] hostIndices, final int col, final int row) {
            return lastHostMeshIndices == hostIndices && lastCol == col && lastRow == row;
        }

        /**
         * Returns whether mesh geometry arrays and source grid positions match the last upload.
         *
         * @param hostPositions host mesh positions array reference
         * @param hostIndices host mesh indices array reference
         * @param pos source grid positions
         * @param col column count
         * @param row row count
         * @return {@code true} when geometry upload can be elided
         */
        public boolean matchesGeometry(
                final float[] hostPositions, final int[] hostIndices, final float[] pos, final int col, final int row) {
            return lastHostMeshPositions == hostPositions
                    && lastHostMeshIndices == hostIndices
                    && lastCol == col
                    && lastRow == row
                    && lastPositions != null
                    && Arrays.equals(lastPositions, pos);
        }

        /**
         * Records uploaded mesh geometry arrays and source grid positions.
         *
         * @param hostPositions host mesh positions array reference
         * @param hostIndices host mesh indices array reference
         * @param pos source grid positions
         * @param col column count
         * @param row row count
         */
        public void recordGeometry(
                final float[] hostPositions, final int[] hostIndices, final float[] pos, final int col, final int row) {
            lastHostMeshPositions = hostPositions;
            lastHostMeshIndices = hostIndices;
            lastCol = col;
            lastRow = row;
            if (lastPositions == null || lastPositions.length != pos.length) {
                lastPositions = new float[pos.length];
            }
            System.arraycopy(pos, 0, lastPositions, 0, pos.length);
        }

        /**
         * Returns whether color buffer identity, point weights, and base RGBA match the last upload.
         *
         * @param hostColors host mesh colors array reference
         * @param weights current point weights
         * @param weightCount active weight count
         * @param r base red channel
         * @param g base green channel
         * @param b base blue channel
         * @param a base alpha channel
         * @return {@code true} when color upload can be elided
         */
        public boolean matchesColors(
                final float[] hostColors,
                final float[] weights,
                final int weightCount,
                final float r,
                final float g,
                final float b,
                final float a) {
            if (lastHostMeshColors != hostColors
                    || lastWeights == null
                    || lastWeightCount != weightCount
                    || Float.floatToIntBits(lastR) != Float.floatToIntBits(r)
                    || Float.floatToIntBits(lastG) != Float.floatToIntBits(g)
                    || Float.floatToIntBits(lastB) != Float.floatToIntBits(b)
                    || Float.floatToIntBits(lastA) != Float.floatToIntBits(a)) {
                return false;
            }
            return Arrays.equals(lastWeights, 0, weightCount, weights, 0, weightCount);
        }

        /**
         * Records uploaded color buffer identity, point weights, and base RGBA.
         *
         * @param hostColors host mesh colors array reference
         * @param weights current point weights
         * @param weightCount active weight count
         * @param r base red channel
         * @param g base green channel
         * @param b base blue channel
         * @param a base alpha channel
         */
        public void recordColors(
                final float[] hostColors,
                final float[] weights,
                final int weightCount,
                final float r,
                final float g,
                final float b,
                final float a) {
            lastHostMeshColors = hostColors;
            lastWeightCount = weightCount;
            if (lastWeights == null || lastWeights.length < weightCount) {
                lastWeights = new float[weightCount];
            }
            System.arraycopy(weights, 0, lastWeights, 0, weightCount);
            lastR = r;
            lastG = g;
            lastB = b;
            lastA = a;
        }
    }
}
