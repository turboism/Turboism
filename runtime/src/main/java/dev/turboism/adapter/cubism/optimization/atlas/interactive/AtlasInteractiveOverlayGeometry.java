package dev.turboism.adapter.cubism.optimization.atlas.interactive;

import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Fingerprints, deduplicates, and compiles interactive atlas ArtMesh shape lists into packed
 * edge geometry and chunk bounds for {@link AtlasInteractiveRenderSpriteCache}.
 */
final class AtlasInteractiveOverlayGeometry {

    static final int EDGE_CHUNK_SEGMENTS = 128;
    static final int COORDS_PER_EDGE = 4;

    private static final int INITIAL_EDGE_TABLE_CAPACITY = 256;
    private static final int MAX_RETAINED_EDGE_TABLE_CAPACITY = 32_768;
    private static final int MAX_EDGE_TABLE_CAPACITY = 1 << 29;
    private static final long LOWER_32_MASK = 0xFFFF_FFFFL;
    private static final int COORDS_BUFFER_SIZE = 6;
    private static final long EDGE_HASH_PRIME = 0x9E3779B97F4A7C15L;
    private static final long FINGERPRINT_SEED_LO = 0x9E3779B97F4A7C15L;
    private static final long FINGERPRINT_SEED_HI = 0xBF58476D1CE4E5B9L;
    private static final long FINGERPRINT_MUL_LO = 0xBF58476D1CE4E5B9L;
    private static final long FINGERPRINT_MUL_HI = 0x94D049BB133111EBL;
    private static final long FINGERPRINT_FINAL_MUL_1 = 0xFF51AFD7ED558CCDL;
    private static final long FINGERPRINT_FINAL_MUL_2 = 0xC4CEB9FE1A85EC53L;
    private static final int FINGERPRINT_SHIFT_LO = 31;
    private static final int FINGERPRINT_SHIFT_HI = 29;
    private static final int FINGERPRINT_FINAL_SHIFT = 33;
    private static final int FINGERPRINT_NON_SHAPE_TAG = 0x517CC1B7;
    private static final int FINGERPRINT_SHAPE_START_TAG = 0x27D4EB2D;
    private static final int FINGERPRINT_SHAPE_END_TAG = 0x165667B1;
    private static final int FINGERPRINT_RECT_TAG = 0x3C6EF372;
    private static final int FINGERPRINT_LINE_TAG = 0x6A09E667;
    private static final int FINGERPRINT_ELLIPSE_TAG = 0x5BE0CD19;
    private static final int FINGERPRINT_ROUND_RECT_TAG = 0x1F83D9AB;
    private static final int LONG_HIGH_WORD_SHIFT = 32;
    private static final int MOVE_OR_LINE_COORD_COUNT = 2;
    private static final int QUAD_COORD_COUNT = 4;
    private static final int CUBIC_COORD_COUNT = 6;
    private static final float BOUND_INIT_MIN = Float.POSITIVE_INFINITY;
    private static final float BOUND_INIT_MAX = Float.NEGATIVE_INFINITY;

    private static final ThreadLocal<float[]> FINGERPRINT_COORDS =
            ThreadLocal.withInitial(() -> new float[COORDS_BUFFER_SIZE]);
    private static final ThreadLocal<PrimitiveEdgeSet> SCRATCH_EDGE_SET =
            ThreadLocal.withInitial(() -> new PrimitiveEdgeSet(INITIAL_EDGE_TABLE_CAPACITY));

    private AtlasInteractiveOverlayGeometry() {}

    static boolean isLiveShapesOutsideViewport(
            final ArrayList<?> shapes, final AffineTransform tx, final Rectangle clipBounds, final int strokePad) {
        double unionMinX = Double.POSITIVE_INFINITY;
        double unionMinY = Double.POSITIVE_INFINITY;
        double unionMaxX = Double.NEGATIVE_INFINITY;
        double unionMaxY = Double.NEGATIVE_INFINITY;
        boolean hasBounds = false;
        for (int i = 0, n = shapes.size(); i < n; i++) {
            final Object item = shapes.get(i);
            if (!(item instanceof Shape shape)) {
                continue;
            }
            final Rectangle2D b = shape.getBounds2D();
            if (b.isEmpty() && b.getWidth() == 0.0d && b.getHeight() == 0.0d) {
                continue;
            }
            unionMinX = Math.min(unionMinX, b.getMinX());
            unionMinY = Math.min(unionMinY, b.getMinY());
            unionMaxX = Math.max(unionMaxX, b.getMaxX());
            unionMaxY = Math.max(unionMaxY, b.getMaxY());
            hasBounds = true;
        }
        if (!hasBounds
                || !Double.isFinite(unionMinX)
                || !Double.isFinite(unionMinY)
                || !Double.isFinite(unionMaxX)
                || !Double.isFinite(unionMaxY)) {
            return false;
        }
        return !AtlasInteractiveOverlayRenderer.transformedBoundsIntersectsExpanded(
                tx, unionMinX, unionMinY, unionMaxX, unionMaxY, clipBounds, strokePad);
    }

    static boolean referencesMatch(final Object[] snapshot, final ArrayList<?> shapes) {
        final int len = snapshot.length;
        if (len != shapes.size()) {
            return false;
        }
        for (int i = 0; i < len; i++) {
            if (snapshot[i] != shapes.get(i)) {
                return false;
            }
        }
        return true;
    }

    static GeometryFingerprint computeFingerprint(final ArrayList<?> shapes) {
        final float[] coords = FINGERPRINT_COORDS.get();
        final int size = shapes.size();
        final FingerprintHasher hasher = new FingerprintHasher(size);

        for (int i = 0; i < size; i++) {
            final Object item = shapes.get(i);
            if (!(item instanceof Shape shape)) {
                hasher.mixInt(FINGERPRINT_NON_SHAPE_TAG);
                continue;
            }
            if (!fingerprintPrimitiveShape(shape, hasher)) {
                fingerprintGeneralShape(shape, coords, hasher);
            }
        }

        return hasher.finish();
    }

    private static boolean fingerprintPrimitiveShape(final Shape shape, final FingerprintHasher hasher) {
        if (shape instanceof Rectangle2D rect) {
            hasher.mixInt(FINGERPRINT_RECT_TAG);
            hasher.mixDouble(rect.getX());
            hasher.mixDouble(rect.getY());
            hasher.mixDouble(rect.getWidth());
            hasher.mixDouble(rect.getHeight());
            return true;
        }
        if (shape instanceof Line2D line) {
            hasher.mixInt(FINGERPRINT_LINE_TAG);
            hasher.mixDouble(line.getX1());
            hasher.mixDouble(line.getY1());
            hasher.mixDouble(line.getX2());
            hasher.mixDouble(line.getY2());
            return true;
        }
        if (shape instanceof Ellipse2D ellipse) {
            hasher.mixInt(FINGERPRINT_ELLIPSE_TAG);
            hasher.mixDouble(ellipse.getX());
            hasher.mixDouble(ellipse.getY());
            hasher.mixDouble(ellipse.getWidth());
            hasher.mixDouble(ellipse.getHeight());
            return true;
        }
        if (shape instanceof RoundRectangle2D roundRect) {
            hasher.mixInt(FINGERPRINT_ROUND_RECT_TAG);
            hasher.mixDouble(roundRect.getX());
            hasher.mixDouble(roundRect.getY());
            hasher.mixDouble(roundRect.getWidth());
            hasher.mixDouble(roundRect.getHeight());
            hasher.mixDouble(roundRect.getArcWidth());
            hasher.mixDouble(roundRect.getArcHeight());
            return true;
        }
        return false;
    }

    private static void fingerprintGeneralShape(
            final Shape shape, final float[] coords, final FingerprintHasher hasher) {
        final PathIterator it = shape.getPathIterator(null);
        hasher.mixInt(FINGERPRINT_SHAPE_START_TAG);
        hasher.mixInt(it.getWindingRule());
        while (!it.isDone()) {
            final int seg = it.currentSegment(coords);
            mixSegment(hasher, seg, coords);
            it.next();
        }
        hasher.mixInt(FINGERPRINT_SHAPE_END_TAG);
    }

    private static void mixSegment(final FingerprintHasher hasher, final int seg, final float[] coords) {
        hasher.mixInt(seg);
        final int coordCount = segmentCoordCount(seg);
        for (int c = 0; c < coordCount; c++) {
            hasher.mixFloat(coords[c]);
        }
    }

    private static int segmentCoordCount(final int segmentType) {
        return switch (segmentType) {
            case PathIterator.SEG_MOVETO, PathIterator.SEG_LINETO -> MOVE_OR_LINE_COORD_COUNT;
            case PathIterator.SEG_QUADTO -> QUAD_COORD_COUNT;
            case PathIterator.SEG_CUBICTO -> CUBIC_COORD_COUNT;
            default -> 0;
        };
    }

    private static long mixLo(final long state, final int value) {
        long z = (state ^ value) * FINGERPRINT_MUL_LO;
        z ^= z >>> FINGERPRINT_SHIFT_LO;
        return z;
    }

    private static long mixHi(final long state, final int value) {
        long z = (state + value) * FINGERPRINT_MUL_HI;
        z ^= z >>> FINGERPRINT_SHIFT_HI;
        return z;
    }

    private static long finalize64(final long value) {
        long z = (value ^ (value >>> FINGERPRINT_FINAL_SHIFT)) * FINGERPRINT_FINAL_MUL_1;
        z = (z ^ (z >>> FINGERPRINT_FINAL_SHIFT)) * FINGERPRINT_FINAL_MUL_2;
        return z ^ (z >>> FINGERPRINT_FINAL_SHIFT);
    }

    static CompiledEntry compileEntry(final ArrayList<?> shapes, final long validatedEpoch) {
        final Object[] snapshot = shapes.toArray();
        final int size = snapshot.length;
        if (size == 0) {
            return null;
        }
        final List<ShapeEntry> shapeEntries = new ArrayList<>(size);
        final List<Shape> nonSegmentShapes = new ArrayList<>(0);
        final PrimitiveEdgeSet seenEdges = SCRATCH_EDGE_SET.get();
        seenEdges.reset();
        final FloatArray edgeCoords = new FloatArray(Math.max(64, size * 128));
        final FingerprintHasher hasher = new FingerprintHasher(size);

        double unionMinX = Double.POSITIVE_INFINITY;
        double unionMinY = Double.POSITIVE_INFINITY;
        double unionMaxX = Double.NEGATIVE_INFINITY;
        double unionMaxY = Double.NEGATIVE_INFINITY;

        final float[] coords = FINGERPRINT_COORDS.get();
        try {
            for (final Object item : snapshot) {
                if (!(item instanceof Shape shape)) {
                    hasher.mixInt(FINGERPRINT_NON_SHAPE_TAG);
                    continue;
                }
                final boolean primitiveFingerprinted = fingerprintPrimitiveShape(shape, hasher);
                final Rectangle2D b = shape.getBounds2D();
                if (b.isEmpty() && b.getWidth() == 0.0d && b.getHeight() == 0.0d) {
                    if (!primitiveFingerprinted) {
                        fingerprintGeneralShape(shape, coords, hasher);
                    }
                    continue;
                }
                unionMinX = Math.min(unionMinX, b.getMinX());
                unionMinY = Math.min(unionMinY, b.getMinY());
                unionMaxX = Math.max(unionMaxX, b.getMaxX());
                unionMaxY = Math.max(unionMaxY, b.getMaxY());
                shapeEntries.add(new ShapeEntry(shape, b));

                final boolean segmentsOnly =
                        extractSegments(shape, coords, seenEdges, edgeCoords, primitiveFingerprinted ? null : hasher);
                if (!segmentsOnly) {
                    nonSegmentShapes.add(shape);
                }
            }
        } finally {
            seenEdges.reset();
        }

        if (shapeEntries.isEmpty() || !Double.isFinite(unionMinX)) {
            return null;
        }

        final float[] packedEdges = edgeCoords.toArray();
        final float[] chunkBounds = buildChunkBounds(packedEdges);
        final Rectangle2D.Double unionBounds = new Rectangle2D.Double(
                unionMinX, unionMinY, Math.max(0.0d, unionMaxX - unionMinX), Math.max(0.0d, unionMaxY - unionMinY));
        final CompiledOverlay overlay = new CompiledOverlay(
                unionBounds, List.copyOf(shapeEntries), packedEdges, chunkBounds, List.copyOf(nonSegmentShapes));
        return new CompiledEntry(snapshot, hasher.finish(), overlay, validatedEpoch);
    }

    private static boolean extractSegments(
            final Shape shape,
            final float[] coords,
            final PrimitiveEdgeSet seenEdges,
            final FloatArray edgeCoords,
            final FingerprintHasher hasher) {
        final PathIterator it = shape.getPathIterator(null);
        if (hasher != null) {
            hasher.mixInt(FINGERPRINT_SHAPE_START_TAG);
            hasher.mixInt(it.getWindingRule());
        }
        float startX = 0.0f;
        float startY = 0.0f;
        float prevX = 0.0f;
        float prevY = 0.0f;
        boolean hasCurrent = false;
        boolean allLinear = true;

        while (!it.isDone()) {
            final int seg = it.currentSegment(coords);
            if (hasher != null) {
                mixSegment(hasher, seg, coords);
            }
            switch (seg) {
                case PathIterator.SEG_MOVETO -> {
                    startX = coords[0];
                    startY = coords[1];
                    prevX = startX;
                    prevY = startY;
                    hasCurrent = true;
                }
                case PathIterator.SEG_LINETO -> {
                    if (hasCurrent) {
                        appendUniqueEdge(prevX, prevY, coords[0], coords[1], seenEdges, edgeCoords);
                    }
                    prevX = coords[0];
                    prevY = coords[1];
                    hasCurrent = true;
                }
                case PathIterator.SEG_CLOSE -> {
                    if (hasCurrent) {
                        appendUniqueEdge(prevX, prevY, startX, startY, seenEdges, edgeCoords);
                        prevX = startX;
                        prevY = startY;
                    }
                }
                default -> allLinear = false;
            }
            it.next();
        }
        if (hasher != null) {
            hasher.mixInt(FINGERPRINT_SHAPE_END_TAG);
        }
        return allLinear;
    }

    private static void appendUniqueEdge(
            final float x0,
            final float y0,
            final float x1,
            final float y1,
            final PrimitiveEdgeSet seenEdges,
            final FloatArray edgeCoords) {
        if (x0 == x1 && y0 == y1) {
            return;
        }
        final int ix0 = Float.floatToIntBits(x0 == 0.0f ? 0.0f : x0);
        final int iy0 = Float.floatToIntBits(y0 == 0.0f ? 0.0f : y0);
        final int ix1 = Float.floatToIntBits(x1 == 0.0f ? 0.0f : x1);
        final int iy1 = Float.floatToIntBits(y1 == 0.0f ? 0.0f : y1);
        final boolean firstLess = ix0 < ix1 || (ix0 == ix1 && iy0 <= iy1);
        final long endpointA;
        final long endpointB;
        if (firstLess) {
            endpointA = packEndpoint(ix0, iy0);
            endpointB = packEndpoint(ix1, iy1);
        } else {
            endpointA = packEndpoint(ix1, iy1);
            endpointB = packEndpoint(ix0, iy0);
        }
        if (seenEdges.add(endpointA, endpointB)) {
            edgeCoords.add(x0, y0, x1, y1);
        }
    }

    private static long packEndpoint(final int ix, final int iy) {
        return (((long) ix) << LONG_HIGH_WORD_SHIFT) | (iy & LOWER_32_MASK);
    }

    private static float[] buildChunkBounds(final float[] packedEdges) {
        final int totalEdges = packedEdges.length / COORDS_PER_EDGE;
        final int chunkCount = (totalEdges + EDGE_CHUNK_SEGMENTS - 1) / EDGE_CHUNK_SEGMENTS;
        final float[] bounds = new float[chunkCount * COORDS_PER_EDGE];
        for (int c = 0; c < chunkCount; c++) {
            final int startEdge = c * EDGE_CHUNK_SEGMENTS;
            final int endEdge = Math.min(totalEdges, startEdge + EDGE_CHUNK_SEGMENTS);
            float minX = BOUND_INIT_MIN;
            float minY = BOUND_INIT_MIN;
            float maxX = BOUND_INIT_MAX;
            float maxY = BOUND_INIT_MAX;
            for (int e = startEdge; e < endEdge; e++) {
                final int base = e * COORDS_PER_EDGE;
                final float x0 = packedEdges[base];
                final float y0 = packedEdges[base + 1];
                final float x1 = packedEdges[base + 2];
                final float y1 = packedEdges[base + 3];
                minX = Math.min(minX, Math.min(x0, x1));
                minY = Math.min(minY, Math.min(y0, y1));
                maxX = Math.max(maxX, Math.max(x0, x1));
                maxY = Math.max(maxY, Math.max(y0, y1));
            }
            final int bBase = c * COORDS_PER_EDGE;
            bounds[bBase] = minX;
            bounds[bBase + 1] = minY;
            bounds[bBase + 2] = maxX;
            bounds[bBase + 3] = maxY;
        }
        return bounds;
    }

    record GeometryFingerprint(long low, long high) {}

    private static final class FingerprintHasher {
        private long lo;
        private long hi;

        private FingerprintHasher(final int size) {
            this.lo = mixLo(FINGERPRINT_SEED_LO, size);
            this.hi = mixHi(FINGERPRINT_SEED_HI, size);
        }

        private void mixInt(final int value) {
            lo = mixLo(lo, value);
            hi = mixHi(hi, value);
        }

        private void mixFloat(final float value) {
            mixInt(Float.floatToIntBits(value == 0.0f ? 0.0f : value));
        }

        private void mixDouble(final double value) {
            final long bits = Double.doubleToLongBits(value == 0.0d ? 0.0d : value);
            mixInt((int) bits);
            mixInt((int) (bits >>> LONG_HIGH_WORD_SHIFT));
        }

        private GeometryFingerprint finish() {
            final long finalLo = finalize64(lo ^ hi);
            final long finalHi = finalize64(hi ^ finalLo);
            return new GeometryFingerprint(finalLo, finalHi);
        }
    }

    static final class CompiledEntry {
        final Object[] elements;
        final GeometryFingerprint fingerprint;
        final CompiledOverlay overlay;
        volatile long validatedEpoch;

        CompiledEntry(
                final Object[] elements,
                final GeometryFingerprint fingerprint,
                final CompiledOverlay overlay,
                final long validatedEpoch) {
            this.elements = elements;
            this.fingerprint = fingerprint;
            this.overlay = overlay;
            this.validatedEpoch = validatedEpoch;
        }
    }

    record ShapeEntry(Shape shape, Rectangle2D bounds) {}

    static final class CompiledOverlay {
        final Rectangle2D.Double bounds;
        final List<ShapeEntry> shapeEntries;
        final float[] edgeCoords;
        final float[] chunkBounds;
        final List<Shape> nonSegmentShapes;
        final List<AtlasInteractiveRenderSpriteCache.SpriteSoftRef> overlaySprites = new ArrayList<>(2);
        volatile AtlasInteractiveRenderSpriteCache.SpriteSoftRef recentSprite;

        CompiledOverlay(
                final Rectangle2D.Double bounds,
                final List<ShapeEntry> shapeEntries,
                final float[] edgeCoords,
                final float[] chunkBounds,
                final List<Shape> nonSegmentShapes) {
            this.bounds = bounds;
            this.shapeEntries = shapeEntries;
            this.edgeCoords = edgeCoords;
            this.chunkBounds = chunkBounds;
            this.nonSegmentShapes = nonSegmentShapes;
        }

        void attachSpriteLocked(final AtlasInteractiveRenderSpriteCache.SpriteSoftRef ref) {
            overlaySprites.add(ref);
        }

        void detachSpriteLocked(final AtlasInteractiveRenderSpriteCache.SpriteSoftRef ref) {
            if (recentSprite == ref) {
                recentSprite = null;
            }
            for (int i = overlaySprites.size() - 1; i >= 0; i--) {
                if (overlaySprites.get(i) == ref) {
                    final int last = overlaySprites.size() - 1;
                    if (i != last) {
                        overlaySprites.set(i, overlaySprites.get(last));
                    }
                    overlaySprites.remove(last);
                    return;
                }
            }
        }

        void clearSpritesLocked() {
            recentSprite = null;
            overlaySprites.clear();
        }

        void clearRecentIfSame(final AtlasInteractiveRenderSpriteCache.SpriteSoftRef expected) {
            if (recentSprite == expected) {
                recentSprite = null;
            }
        }
    }

    /**
     * Unboxed open-addressing hash set for canonicalized 128-bit edge endpoint pairs {@code (a, b)}.
     *
     * <p>The all-zero pair {@code (0L, 0L)} is reserved as the empty slot sentinel because zero-length
     * edges (including {@code (0.0f, 0.0f) -> (0.0f, 0.0f)} after {@code -0.0f} normalization) are
     * filtered out before insertion.</p>
     */
    private static final class PrimitiveEdgeSet {
        private long[] table;
        private int mask;
        private int size;
        private int threshold;

        private PrimitiveEdgeSet(final int initialCapacity) {
            final int cap = Integer.highestOneBit(Math.max(16, initialCapacity) - 1) << 1;
            this.table = new long[cap << 1];
            this.mask = cap - 1;
            this.threshold = cap >>> 1;
        }

        private boolean add(final long a, final long b) {
            if (size >= threshold) {
                rehash();
            }
            int slot = hashSlot(a, b, mask);
            while (true) {
                final int idx = slot << 1;
                final long ea = table[idx];
                final long eb = table[idx + 1];
                if (ea == 0L && eb == 0L) {
                    table[idx] = a;
                    table[idx + 1] = b;
                    size++;
                    return true;
                }
                if (ea == a && eb == b) {
                    return false;
                }
                slot = (slot + 1) & mask;
            }
        }

        private void rehash() {
            final int oldCap = table.length >>> 1;
            if (oldCap >= MAX_EDGE_TABLE_CAPACITY) {
                throw new IllegalStateException("Edge deduplication table exceeded maximum capacity");
            }
            final int newCap = oldCap << 1;
            final int newMask = newCap - 1;
            final long[] newTable = new long[newCap << 1];
            for (int i = 0; i < table.length; i += 2) {
                final long a = table[i];
                final long b = table[i + 1];
                if (a == 0L && b == 0L) {
                    continue;
                }
                int slot = hashSlot(a, b, newMask);
                while (true) {
                    final int idx = slot << 1;
                    if (newTable[idx] == 0L && newTable[idx + 1] == 0L) {
                        newTable[idx] = a;
                        newTable[idx + 1] = b;
                        break;
                    }
                    slot = (slot + 1) & newMask;
                }
            }
            this.table = newTable;
            this.mask = newMask;
            this.threshold = newCap >>> 1;
        }

        private void reset() {
            if (size == 0) {
                return;
            }
            final int currentCap = table.length >>> 1;
            if (currentCap > MAX_RETAINED_EDGE_TABLE_CAPACITY) {
                this.table = new long[INITIAL_EDGE_TABLE_CAPACITY << 1];
                this.mask = INITIAL_EDGE_TABLE_CAPACITY - 1;
                this.threshold = INITIAL_EDGE_TABLE_CAPACITY >>> 1;
            } else {
                Arrays.fill(table, 0L);
            }
            this.size = 0;
        }

        private static int hashSlot(final long a, final long b, final int mask) {
            long h = a * EDGE_HASH_PRIME ^ b;
            h ^= h >>> FINGERPRINT_FINAL_SHIFT;
            h *= FINGERPRINT_FINAL_MUL_1;
            h ^= h >>> FINGERPRINT_FINAL_SHIFT;
            return ((int) h) & mask;
        }
    }

    private static final class FloatArray {
        private float[] data;
        private int length;

        FloatArray(final int initialCapacity) {
            this.data = new float[initialCapacity];
        }

        void add(final float a, final float b, final float c, final float d) {
            if (length + COORDS_PER_EDGE > data.length) {
                data = Arrays.copyOf(data, Math.max(length + COORDS_PER_EDGE, data.length * 2));
            }
            data[length++] = a;
            data[length++] = b;
            data[length++] = c;
            data[length++] = d;
        }

        float[] toArray() {
            return Arrays.copyOf(data, length);
        }
    }
}
