package dev.turboism.adapter.cubism.optimization.atlas.interactive;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Compiles interactive atlas ArtMesh shape lists into deduplicated edge geometries and caches
 * pre-rasterized translucent overlay sprites keyed by linear transform and color state.
 *
 * <p>Caching local screen-aligned sprites eliminates per-frame {@code AffineTransform.createTransformedShape}
 * allocations and repeated Marlin scanline stroking on unchanged pan and tile-translation frames, while
 * viewport frustum culling and chunked bounds preserve interactive speed at deep zoom levels.</p>
 */
final class AtlasInteractiveRenderSpriteCache {

    private static final int EDGE_CHUNK_SEGMENTS = 128;
    private static final int COORDS_PER_EDGE = 4;
    private static final int SPRITE_PADDING_PX = 2;
    private static final int SPRITE_MAX_DIMENSION_PX = 2048;
    private static final int SPRITE_MAX_AREA_PX = 4_194_304;
    private static final int BYTES_PER_PIXEL = 4;
    private static final long MAX_CACHE_BYTES = 64L * 1024L * 1024L;
    private static final int MAX_CACHED_SPRITES = 256;
    private static final float STROKE_DIRECT_LINE_MAX_WIDTH = 1.25f;
    private static final int OPAQUE_ALPHA = 255;
    private static final int INITIAL_SLICE_PATH_CAPACITY = 16;
    private static final int MAX_RETAINED_SCRATCH_EDGES = 16_384;
    private static final int INITIAL_EDGE_TABLE_CAPACITY = 256;
    private static final int MAX_RETAINED_EDGE_TABLE_CAPACITY = 32_768;
    private static final int MAX_EDGE_TABLE_CAPACITY = 1 << 29;
    private static final int SCALE_TIERS_PER_OCTAVE = 8;
    private static final double SCALE_TIER_LOG_FACTOR = SCALE_TIERS_PER_OCTAVE / Math.log(2.0d);
    private static final double SCALE_TIER_EPSILON = 1.0e-9d;
    private static final long LOWER_32_MASK = 0xFFFF_FFFFL;
    private static final int COORDS_BUFFER_SIZE = 6;
    private static final int DEFAULT_STROKE_WIDTH_BITS = Float.floatToRawIntBits(1.0f);
    private static final double MIN_VISIBLE_SPAN_PX = 2.0d;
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
    private static final ThreadLocal<float[]> FINGERPRINT_COORDS =
            ThreadLocal.withInitial(() -> new float[COORDS_BUFFER_SIZE]);
    private static final ThreadLocal<Rectangle> SCRATCH_CLIP = ThreadLocal.withInitial(Rectangle::new);
    private static final ThreadLocal<AffineTransform> SCRATCH_TRANSLATE_TX =
            ThreadLocal.withInitial(AffineTransform::new);
    private static final ThreadLocal<Path2D.Float> SCRATCH_PATH =
            ThreadLocal.withInitial(() -> new Path2D.Float(Path2D.WIND_NON_ZERO, INITIAL_SLICE_PATH_CAPACITY));
    private static final ThreadLocal<PrimitiveEdgeSet> SCRATCH_EDGE_SET =
            ThreadLocal.withInitial(() -> new PrimitiveEdgeSet(INITIAL_EDGE_TABLE_CAPACITY));
    private static final ThreadLocal<SpriteKeyProbe> SPRITE_KEY_PROBE = ThreadLocal.withInitial(SpriteKeyProbe::new);
    private static final float BOUND_INIT_MIN = Float.POSITIVE_INFINITY;
    private static final float BOUND_INIT_MAX = Float.NEGATIVE_INFINITY;
    private static final double SUBPIXEL_EPSILON = 1.0e-4d;
    private static final AffineTransform IDENTITY = new AffineTransform();

    private final WeakIdentityMap<ArrayList<?>, CompiledEntry> compiledByList = new WeakIdentityMap<>();
    private final ReferenceQueue<CachedSprite> spriteRefQueue = new ReferenceQueue<>();
    private final Map<SpriteLookupKey, SpriteSoftRef> spritesByKey = new LinkedHashMap<>(64, 0.75f, true);
    private final AtomicLong geometryEpoch = new AtomicLong(1L);

    private long totalEstimatedBytes;
    private long spriteEvictions;

    /**
     * Advances the monotonic geometry epoch in response to a global host mutation or fallback event.
     *
     * <p>Subsequent epoch-gated renders revalidate cached entries lazily when they enter the viewport
     * before returning to O(1) epoch-matched reuse.</p>
     */
    void markGeometryDirty() {
        geometryEpoch.incrementAndGet();
    }

    /**
     * Marks a single cached layer's shape list dirty so only that layer revalidates when visible,
     * leaving all other layers on the O(1) clean fast path.
     *
     * @param shapes the host {@code drawDataShapes} list belonging to the modified layer
     */
    void markLayerDirty(final ArrayList<?> shapes) {
        if (shapes == null) {
            return;
        }
        final CompiledEntry entry = compiledByList.get(shapes);
        if (entry != null) {
            entry.validatedEpoch = 0L;
        }
    }

    /**
     * Renders interactive shape overlays using cached exact raster sprites when linear scale/rotation holds,
     * or frustum-culled direct drawing at high zoom. Standalone callers default to unconditional per-frame
     * geometry fingerprinting.
     */
    boolean renderOverlay(
            final Graphics2D g2d,
            final ArrayList<?> shapes,
            final AffineTransform currentTx,
            final Color fillColor,
            final Color strokeColor,
            final boolean isIconPass,
            final RenderMetrics metrics) {
        return renderOverlay(g2d, shapes, currentTx, fillColor, strokeColor, isIconPass, metrics, false);
    }

    /**
     * Renders interactive shape overlays with optional event-driven geometry epoch gating and early
     * viewport frustum culling before geometry validation.
     */
    boolean renderOverlay(
            final Graphics2D g2d,
            final ArrayList<?> shapes,
            final AffineTransform currentTx,
            final Color fillColor,
            final Color strokeColor,
            final boolean isIconPass,
            final RenderMetrics metrics,
            final boolean epochGated) {
        if (shapes == null || g2d == null || currentTx == null) {
            return false;
        }
        if (shapes.isEmpty()) {
            evictListEntry(shapes);
            return false;
        }

        // Measure screen-space clip bounds under identity transform so early frustum culling,
        // clip comparisons, and local inverse clipping share the same coordinate basis.
        g2d.setTransform(IDENTITY);
        final Rectangle clipBounds = g2d.getClipBounds(SCRATCH_CLIP.get());
        final float strokeWidth = resolveStrokeWidth(g2d.getStroke());
        final int strokePad = Math.max(1, (int) Math.ceil(strokeWidth)) + SPRITE_PADDING_PX;

        final long currentEpoch = geometryEpoch.get();
        final CompiledEntry existing = compiledByList.get(shapes);
        final CompiledOverlay compiled;
        if (epochGated
                && existing != null
                && existing.validatedEpoch == currentEpoch
                && referencesMatch(existing.elements, shapes)) {
            if (metrics != null) {
                metrics.fingerprintSkips++;
            }
            compiled = existing.overlay;
            if (clipBounds != null
                    && !transformedBoundsIntersectsExpanded(currentTx, compiled.bounds, clipBounds, strokePad)) {
                g2d.setTransform(currentTx);
                if (metrics != null) {
                    metrics.frustumCulled++;
                }
                return true;
            }
        } else {
            if (existing != null
                    && clipBounds != null
                    && isLiveShapesOutsideViewport(shapes, currentTx, clipBounds, strokePad)) {
                g2d.setTransform(currentTx);
                if (metrics != null) {
                    metrics.frustumCulled++;
                }
                return true;
            }
            compiled = compiledOverlay(shapes, existing, currentEpoch, epochGated, metrics);
            if (compiled == null) {
                g2d.setTransform(currentTx);
                return false;
            }
            if (clipBounds != null
                    && !transformedBoundsIntersectsExpanded(currentTx, compiled.bounds, clipBounds, strokePad)) {
                g2d.setTransform(currentTx);
                if (metrics != null) {
                    metrics.frustumCulled++;
                }
                return true;
            }
        }

        if (isIconPass) {
            drawDirectCulled(g2d, compiled, currentTx, clipBounds, fillColor, strokeColor, strokeWidth, strokePad);
            g2d.setTransform(currentTx);
            if (metrics != null) {
                metrics.directDrawn++;
            }
            return true;
        }

        final boolean aaOn = isAntialiased(g2d);
        final int fillArgb = fillColor != null ? fillColor.getRGB() : 0;
        final int strokeArgb = strokeColor != null ? strokeColor.getRGB() : 0;
        final int strokeBits = Float.floatToRawIntBits(strokeWidth);
        final double m00 = currentTx.getScaleX();
        final double m10 = currentTx.getShearY();
        final double m01 = currentTx.getShearX();
        final double m11 = currentTx.getScaleY();
        final boolean quantized = isQuantizableLinearTransform(m00, m10, m01, m11);
        final long keyM00;
        final long keyM10;
        final long keyM01;
        final long keyM11;
        if (quantized) {
            keyM00 = quantizeScaleTier(m00);
            keyM10 = 0L;
            keyM01 = 0L;
            keyM11 = quantizeScaleTier(m11);
        } else {
            keyM00 = Double.doubleToLongBits(m00);
            keyM10 = Double.doubleToLongBits(m10);
            keyM01 = Double.doubleToLongBits(m01);
            keyM11 = Double.doubleToLongBits(m11);
        }

        final CachedSprite hit = lookupSprite(
                compiled, fillArgb, strokeArgb, strokeBits, aaOn, quantized, keyM00, keyM10, keyM01, keyM11);
        if (hit != null) {
            blitSprite(g2d, hit, currentTx);
            g2d.setTransform(currentTx);
            if (metrics != null) {
                metrics.spriteHits++;
            }
            return true;
        }

        final AffineTransform linearTx = new AffineTransform(m00, m10, m01, m11, 0.0d, 0.0d);
        final Rectangle2D linearBounds = transformBounds(linearTx, compiled.bounds);
        final double spanW = linearBounds.getWidth();
        final double spanH = linearBounds.getHeight();
        final int spriteW = (int) Math.ceil(spanW) + SPRITE_PADDING_PX * 2;
        final int spriteH = (int) Math.ceil(spanH) + SPRITE_PADDING_PX * 2;

        if (spanW >= MIN_VISIBLE_SPAN_PX
                && spanH >= MIN_VISIBLE_SPAN_PX
                && spriteW > 0
                && spriteH > 0
                && spriteW <= SPRITE_MAX_DIMENSION_PX
                && spriteH <= SPRITE_MAX_DIMENSION_PX
                && (long) spriteW * spriteH <= SPRITE_MAX_AREA_PX) {
            final SpriteKey key = new SpriteKey(
                    compiled, fillArgb, strokeArgb, strokeBits, aaOn, quantized, keyM00, keyM10, keyM01, keyM11);
            final CachedSprite built = buildSprite(
                    compiled,
                    linearTx,
                    linearBounds,
                    spriteW,
                    spriteH,
                    fillColor,
                    strokeColor,
                    strokeWidth,
                    aaOn,
                    quantized,
                    key);
            if (built != null) {
                blitSprite(g2d, built, currentTx);
                g2d.setTransform(currentTx);
                if (metrics != null) {
                    metrics.spriteBuilds++;
                }
                return true;
            }
        }

        drawDirectCulled(g2d, compiled, currentTx, clipBounds, fillColor, strokeColor, strokeWidth, strokePad);
        g2d.setTransform(currentTx);
        if (metrics != null) {
            metrics.directDrawn++;
        }
        return true;
    }

    /** Clears all compiled shape and raster sprite caches. */
    void clear() {
        geometryEpoch.incrementAndGet();
        compiledByList.clear();
        synchronized (spritesByKey) {
            for (final SpriteSoftRef ref : spritesByKey.values()) {
                ref.key.overlay.clearSpritesLocked();
            }
            spritesByKey.clear();
            totalEstimatedBytes = 0L;
            while (spriteRefQueue.poll() != null) {
                // Drain queued references so cleared SpriteSoftRef entries release their SpriteKey graphs.
            }
        }
    }

    /** Returns the current estimated byte total tracked for cached sprites. */
    long estimatedBytes() {
        synchronized (spritesByKey) {
            drainClearedSprites();
            return totalEstimatedBytes;
        }
    }

    /** Returns the current number of entries in the sprite map. */
    int cachedSpriteCount() {
        synchronized (spritesByKey) {
            drainClearedSprites();
            return spritesByKey.size();
        }
    }

    /** Returns the current number of live compiled overlay entries. */
    int compiledOverlayCount() {
        final List<ArrayList<?>> keys = new ArrayList<>();
        final List<CompiledEntry> values = new ArrayList<>();
        compiledByList.collectEntries(keys, values);
        return keys.size();
    }

    private CompiledOverlay compiledOverlay(
            final ArrayList<?> shapes,
            final CompiledEntry existing,
            final long currentEpoch,
            final boolean epochGated,
            final RenderMetrics metrics) {
        if (shapes.isEmpty()) {
            evictListEntry(shapes);
            return null;
        }
        final boolean dirtyEntry = epochGated && existing != null && existing.validatedEpoch != currentEpoch;
        if (dirtyEntry && metrics != null) {
            metrics.dirtyRevalidations++;
        }
        if (existing != null && referencesMatch(existing.elements, shapes)) {
            final GeometryFingerprint fingerprint = computeFingerprint(shapes);
            if (existing.fingerprint.equals(fingerprint)) {
                existing.validatedEpoch = currentEpoch;
                return existing.overlay;
            }
        }

        final CompiledEntry built = compileEntry(shapes, currentEpoch);
        if (built == null) {
            final CompiledEntry prior = compiledByList.remove(shapes);
            if (prior != null) {
                evictOverlaySprites(prior.overlay);
            }
            if (existing != null && existing != prior) {
                evictOverlaySprites(existing.overlay);
            }
            return null;
        }
        final CompiledEntry prior = compiledByList.put(shapes, built);
        if (prior != null) {
            evictOverlaySprites(prior.overlay);
        }
        if (existing != null && existing != prior) {
            evictOverlaySprites(existing.overlay);
        }
        return built.overlay;
    }

    private void evictListEntry(final ArrayList<?> shapes) {
        final CompiledEntry removed = compiledByList.remove(shapes);
        if (removed != null) {
            evictOverlaySprites(removed.overlay);
        }
    }

    private void evictOverlaySprites(final CompiledOverlay overlay) {
        synchronized (spritesByKey) {
            drainClearedSprites();
            overlay.recentSprite = null;
            final List<SpriteSoftRef> refs = overlay.overlaySprites;
            if (refs.isEmpty()) {
                return;
            }
            for (int i = 0, n = refs.size(); i < n; i++) {
                final SpriteSoftRef ref = refs.get(i);
                if (spritesByKey.remove(ref.key, ref)) {
                    totalEstimatedBytes = Math.max(0L, totalEstimatedBytes - ref.byteCost);
                }
            }
            refs.clear();
        }
    }

    private static boolean isLiveShapesOutsideViewport(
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
        return !transformedBoundsIntersectsExpanded(
                tx, unionMinX, unionMinY, unionMaxX, unionMaxY, clipBounds, strokePad);
    }

    private static boolean referencesMatch(final Object[] snapshot, final ArrayList<?> shapes) {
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

    private static GeometryFingerprint computeFingerprint(final ArrayList<?> shapes) {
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

    private static CompiledEntry compileEntry(final ArrayList<?> shapes, final long validatedEpoch) {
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

    private static boolean isQuantizableLinearTransform(
            final double m00, final double m10, final double m01, final double m11) {
        return m10 == 0.0d && m01 == 0.0d && m00 > 0.0d && m11 > 0.0d && Double.isFinite(m00) && Double.isFinite(m11);
    }

    static int quantizeScaleTier(final double scale) {
        return (int) Math.floor(Math.log(scale) * SCALE_TIER_LOG_FACTOR + SCALE_TIER_EPSILON);
    }

    private CachedSprite lookupSprite(
            final CompiledOverlay compiled,
            final int fillArgb,
            final int strokeArgb,
            final int strokeBits,
            final boolean aaOn,
            final boolean quantized,
            final long m00Bits,
            final long m10Bits,
            final long m01Bits,
            final long m11Bits) {
        final SpriteSoftRef fastRef = compiled.recentSprite;
        if (fastRef != null
                && fastRef.key.matches(
                        compiled,
                        fillArgb,
                        strokeArgb,
                        strokeBits,
                        aaOn,
                        quantized,
                        m00Bits,
                        m10Bits,
                        m01Bits,
                        m11Bits)) {
            final CachedSprite fastSprite = fastRef.get();
            if (fastSprite != null) {
                return fastSprite;
            }
            compiled.clearRecentIfSame(fastRef);
        }
        final SpriteKeyProbe probe = SPRITE_KEY_PROBE.get();
        probe.set(compiled, fillArgb, strokeArgb, strokeBits, aaOn, quantized, m00Bits, m10Bits, m01Bits, m11Bits);
        try {
            synchronized (spritesByKey) {
                drainClearedSprites();
                final SpriteSoftRef ref = spritesByKey.get(probe);
                if (ref == null) {
                    return null;
                }
                final CachedSprite sprite = ref.get();
                if (sprite == null) {
                    if (spritesByKey.remove(ref.key, ref)) {
                        totalEstimatedBytes = Math.max(0L, totalEstimatedBytes - ref.byteCost);
                        compiled.detachSpriteLocked(ref);
                    }
                    return null;
                }
                compiled.recentSprite = ref;
                return sprite;
            }
        } finally {
            probe.clear();
        }
    }

    private CachedSprite buildSprite(
            final CompiledOverlay compiled,
            final AffineTransform linearTx,
            final Rectangle2D linearBounds,
            final int spriteW,
            final int spriteH,
            final Color fillColor,
            final Color strokeColor,
            final float strokeWidth,
            final boolean aaOn,
            final boolean quantized,
            final SpriteKey key) {
        final double originX = Math.floor(linearBounds.getMinX()) - SPRITE_PADDING_PX;
        final double originY = Math.floor(linearBounds.getMinY()) - SPRITE_PADDING_PX;
        final AffineTransform localSpriteTx = new AffineTransform(
                linearTx.getScaleX(),
                linearTx.getShearY(),
                linearTx.getShearX(),
                linearTx.getScaleY(),
                -originX,
                -originY);

        final BufferedImage image = new BufferedImage(spriteW, spriteH, BufferedImage.TYPE_INT_ARGB_PRE);
        final Graphics2D sg = image.createGraphics();
        try {
            sg.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    aaOn ? RenderingHints.VALUE_ANTIALIAS_ON : RenderingHints.VALUE_ANTIALIAS_OFF);
            sg.setStroke(new BasicStroke(strokeWidth));
            drawDirectUnclipped(sg, compiled, localSpriteTx, fillColor, strokeColor, strokeWidth);
        } finally {
            sg.dispose();
        }

        final long byteCost = (long) spriteW * spriteH * BYTES_PER_PIXEL;
        final CachedSprite cached = new CachedSprite(
                image, originX, originY, linearTx.getScaleX(), linearTx.getScaleY(), quantized, byteCost);
        synchronized (spritesByKey) {
            drainClearedSprites();
            final SpriteSoftRef ref = new SpriteSoftRef(key, cached, spriteRefQueue);
            final SpriteSoftRef prev = spritesByKey.put(key, ref);
            if (prev != null) {
                totalEstimatedBytes = Math.max(0L, totalEstimatedBytes - prev.byteCost);
                compiled.detachSpriteLocked(prev);
            }
            compiled.attachSpriteLocked(ref);
            compiled.recentSprite = ref;
            totalEstimatedBytes += byteCost;
            evictIfNeeded();
        }
        return cached;
    }

    private void drainClearedSprites() {
        Reference<? extends CachedSprite> ref;
        while ((ref = spriteRefQueue.poll()) != null) {
            if (ref instanceof SpriteSoftRef cleared && spritesByKey.remove(cleared.key, cleared)) {
                totalEstimatedBytes = Math.max(0L, totalEstimatedBytes - cleared.byteCost);
                cleared.key.overlay.detachSpriteLocked(cleared);
            }
        }
    }

    private void evictIfNeeded() {
        drainClearedSprites();
        if (spritesByKey.size() <= MAX_CACHED_SPRITES && totalEstimatedBytes <= MAX_CACHE_BYTES) {
            return;
        }
        final Iterator<Map.Entry<SpriteLookupKey, SpriteSoftRef>> purgeIt =
                spritesByKey.entrySet().iterator();
        while (purgeIt.hasNext()) {
            final SpriteSoftRef ref = purgeIt.next().getValue();
            if (ref.get() == null) {
                purgeIt.remove();
                totalEstimatedBytes = Math.max(0L, totalEstimatedBytes - ref.byteCost);
                ref.key.overlay.detachSpriteLocked(ref);
            }
        }
        final Iterator<Map.Entry<SpriteLookupKey, SpriteSoftRef>> it =
                spritesByKey.entrySet().iterator();
        while (it.hasNext() && (spritesByKey.size() > MAX_CACHED_SPRITES || totalEstimatedBytes > MAX_CACHE_BYTES)) {
            final SpriteSoftRef ref = it.next().getValue();
            it.remove();
            totalEstimatedBytes = Math.max(0L, totalEstimatedBytes - ref.byteCost);
            ref.key.overlay.detachSpriteLocked(ref);
            spriteEvictions++;
        }
    }

    private static void blitSprite(final Graphics2D g2d, final CachedSprite sprite, final AffineTransform currentTx) {
        final double curScaleX = currentTx.getScaleX();
        final double curScaleY = currentTx.getScaleY();
        if (!sprite.quantized
                || (Double.doubleToRawLongBits(curScaleX) == Double.doubleToRawLongBits(sprite.scaleX)
                        && Double.doubleToRawLongBits(curScaleY) == Double.doubleToRawLongBits(sprite.scaleY))) {
            blitExactSprite(g2d, sprite, currentTx);
            return;
        }
        final double relScaleX = curScaleX / sprite.scaleX;
        final double relScaleY = curScaleY / sprite.scaleY;
        final double drawX = currentTx.getTranslateX() + relScaleX * sprite.originX;
        final double drawY = currentTx.getTranslateY() + relScaleY * sprite.originY;
        final AffineTransform blitTx = SCRATCH_TRANSLATE_TX.get();
        blitTx.setTransform(relScaleX, 0.0d, 0.0d, relScaleY, drawX, drawY);
        final Object prevInterpolation = g2d.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        try {
            g2d.setTransform(blitTx);
            g2d.drawImage(sprite.image, 0, 0, null);
        } finally {
            g2d.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    prevInterpolation != null
                            ? prevInterpolation
                            : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        }
    }

    private static void blitExactSprite(
            final Graphics2D g2d, final CachedSprite sprite, final AffineTransform currentTx) {
        final double drawX = currentTx.getTranslateX() + sprite.originX;
        final double drawY = currentTx.getTranslateY() + sprite.originY;
        final double fracX = drawX - Math.rint(drawX);
        final double fracY = drawY - Math.rint(drawY);
        if (Math.abs(fracX) <= SUBPIXEL_EPSILON && Math.abs(fracY) <= SUBPIXEL_EPSILON) {
            g2d.setTransform(IDENTITY);
            g2d.drawImage(sprite.image, (int) Math.rint(drawX), (int) Math.rint(drawY), null);
        } else {
            final AffineTransform translateTx = SCRATCH_TRANSLATE_TX.get();
            translateTx.setToTranslation(drawX, drawY);
            g2d.setTransform(translateTx);
            g2d.drawImage(sprite.image, 0, 0, null);
        }
    }

    private static void drawDirectUnclipped(
            final Graphics2D g2d,
            final CompiledOverlay compiled,
            final AffineTransform tx,
            final Color fillColor,
            final Color strokeColor,
            final float strokeWidth) {
        if (fillColor != null) {
            g2d.setColor(fillColor);
            g2d.setTransform(tx);
            for (int i = 0, n = compiled.shapeEntries.size(); i < n; i++) {
                g2d.fill(compiled.shapeEntries.get(i).shape);
            }
        }
        if (strokeColor != null) {
            g2d.setColor(strokeColor);
            final int totalEdges = compiled.edgeCoords.length / COORDS_PER_EDGE;
            if (strokeColor.getAlpha() < OPAQUE_ALPHA) {
                // Single-pass Path2D stroke prevents translucent SrcOver alpha accumulation on overlapping edges.
                if (totalEdges > 0) {
                    drawTransformedEdges(g2d, compiled.edgeCoords, 0, totalEdges, tx, null);
                }
            } else {
                drawEdgesRange(g2d, compiled, tx, null, strokeWidth, 0, totalEdges);
            }
            if (!compiled.nonSegmentShapes.isEmpty()) {
                drawTransformedNonSegmentShapes(g2d, compiled.nonSegmentShapes, tx);
            }
        }
    }

    private static void drawDirectCulled(
            final Graphics2D g2d,
            final CompiledOverlay compiled,
            final AffineTransform tx,
            final Rectangle clipBounds,
            final Color fillColor,
            final Color strokeColor,
            final float strokeWidth,
            final int strokePad) {
        if (clipBounds == null) {
            drawDirectUnclipped(g2d, compiled, tx, fillColor, strokeColor, strokeWidth);
            return;
        }
        final Rectangle2D localClip = inverseExpandedClip(tx, clipBounds, strokePad);
        if (fillColor != null) {
            g2d.setColor(fillColor);
            g2d.setTransform(tx);
            for (int i = 0, n = compiled.shapeEntries.size(); i < n; i++) {
                final ShapeEntry entry = compiled.shapeEntries.get(i);
                if (localClip == null || entry.bounds.intersects(localClip)) {
                    g2d.fill(entry.shape);
                }
            }
        }
        if (strokeColor != null) {
            g2d.setColor(strokeColor);
            if (strokeColor.getAlpha() < OPAQUE_ALPHA) {
                drawTranslucentCulledEdges(g2d, compiled, tx, localClip);
            } else {
                final float[] chunks = compiled.chunkBounds;
                final int totalEdges = compiled.edgeCoords.length / COORDS_PER_EDGE;
                final int chunkCount = chunks.length / COORDS_PER_EDGE;
                for (int c = 0; c < chunkCount; c++) {
                    final int bBase = c * COORDS_PER_EDGE;
                    if (localClip != null
                            && !localClip.intersects(
                                    chunks[bBase],
                                    chunks[bBase + 1],
                                    Math.max(SUBPIXEL_EPSILON, chunks[bBase + 2] - chunks[bBase]),
                                    Math.max(SUBPIXEL_EPSILON, chunks[bBase + 3] - chunks[bBase + 1]))) {
                        continue;
                    }
                    final int start = c * EDGE_CHUNK_SEGMENTS;
                    final int end = Math.min(totalEdges, start + EDGE_CHUNK_SEGMENTS);
                    drawEdgesRange(g2d, compiled, tx, localClip, strokeWidth, start, end);
                }
            }
            if (!compiled.nonSegmentShapes.isEmpty()) {
                drawTransformedNonSegmentShapes(g2d, compiled.nonSegmentShapes, tx);
            }
        }
    }

    /** Strokes all visible edges in one pass so translucent strokes never self-composite across segments or chunks. */
    private static void drawTranslucentCulledEdges(
            final Graphics2D g2d,
            final CompiledOverlay compiled,
            final AffineTransform tx,
            final Rectangle2D localClip) {
        final float[] edges = compiled.edgeCoords;
        final int totalEdges = edges.length / COORDS_PER_EDGE;
        if (totalEdges == 0) {
            return;
        }
        if (localClip == null
                || (compiled.bounds.getMinX() >= localClip.getMinX()
                        && compiled.bounds.getMaxX() <= localClip.getMaxX()
                        && compiled.bounds.getMinY() >= localClip.getMinY()
                        && compiled.bounds.getMaxY() <= localClip.getMaxY())) {
            drawTransformedEdges(g2d, edges, 0, totalEdges, tx, null);
            return;
        }

        final float[] chunks = compiled.chunkBounds;
        final int chunkCount = chunks.length / COORDS_PER_EDGE;
        final double minX = localClip.getMinX();
        final double minY = localClip.getMinY();
        final double maxX = localClip.getMaxX();
        final double maxY = localClip.getMaxY();
        final double m00 = tx.getScaleX();
        final double m01 = tx.getShearX();
        final double m02 = tx.getTranslateX();
        final double m10 = tx.getShearY();
        final double m11 = tx.getScaleY();
        final double m12 = tx.getTranslateY();

        final Path2D.Float scratch = SCRATCH_PATH.get();
        scratch.reset();
        int visibleEdges = 0;
        try {
            for (int c = 0; c < chunkCount; c++) {
                final int bBase = c * COORDS_PER_EDGE;
                if (!localClip.intersects(
                        chunks[bBase],
                        chunks[bBase + 1],
                        Math.max(SUBPIXEL_EPSILON, chunks[bBase + 2] - chunks[bBase]),
                        Math.max(SUBPIXEL_EPSILON, chunks[bBase + 3] - chunks[bBase + 1]))) {
                    continue;
                }
                final int start = c * EDGE_CHUNK_SEGMENTS;
                final int end = Math.min(totalEdges, start + EDGE_CHUNK_SEGMENTS);
                for (int e = start; e < end; e++) {
                    final int base = e * COORDS_PER_EDGE;
                    final float x0 = edges[base];
                    final float y0 = edges[base + 1];
                    final float x1 = edges[base + 2];
                    final float y1 = edges[base + 3];
                    if ((x0 < minX && x1 < minX)
                            || (x0 > maxX && x1 > maxX)
                            || (y0 < minY && y1 < minY)
                            || (y0 > maxY && y1 > maxY)) {
                        continue;
                    }
                    scratch.moveTo((float) (m00 * x0 + m01 * y0 + m02), (float) (m10 * x0 + m11 * y0 + m12));
                    scratch.lineTo((float) (m00 * x1 + m01 * y1 + m02), (float) (m10 * x1 + m11 * y1 + m12));
                    visibleEdges++;
                }
            }
            if (visibleEdges > 0) {
                g2d.setTransform(IDENTITY);
                g2d.draw(scratch);
            }
        } finally {
            resetScratchPath(scratch, visibleEdges);
        }
    }

    private static void drawEdgesRange(
            final Graphics2D g2d,
            final CompiledOverlay compiled,
            final AffineTransform tx,
            final Rectangle2D localClip,
            final float strokeWidth,
            final int startEdge,
            final int endEdge) {
        final float[] edges = compiled.edgeCoords;
        if (strokeWidth <= STROKE_DIRECT_LINE_MAX_WIDTH) {
            g2d.setTransform(IDENTITY);
            final double m00 = tx.getScaleX();
            final double m01 = tx.getShearX();
            final double m02 = tx.getTranslateX();
            final double m10 = tx.getShearY();
            final double m11 = tx.getScaleY();
            final double m12 = tx.getTranslateY();
            final double minX = localClip != null ? localClip.getMinX() : 0.0d;
            final double minY = localClip != null ? localClip.getMinY() : 0.0d;
            final double maxX = localClip != null ? localClip.getMaxX() : 0.0d;
            final double maxY = localClip != null ? localClip.getMaxY() : 0.0d;
            final boolean clip = localClip != null;
            for (int e = startEdge; e < endEdge; e++) {
                final int base = e * COORDS_PER_EDGE;
                final float x0 = edges[base];
                final float y0 = edges[base + 1];
                final float x1 = edges[base + 2];
                final float y1 = edges[base + 3];
                if (clip) {
                    if ((x0 < minX && x1 < minX)
                            || (x0 > maxX && x1 > maxX)
                            || (y0 < minY && y1 < minY)
                            || (y0 > maxY && y1 > maxY)) {
                        continue;
                    }
                }
                final int sx0 = (int) Math.rint(m00 * x0 + m01 * y0 + m02);
                final int sy0 = (int) Math.rint(m10 * x0 + m11 * y0 + m12);
                final int sx1 = (int) Math.rint(m00 * x1 + m01 * y1 + m02);
                final int sy1 = (int) Math.rint(m10 * x1 + m11 * y1 + m12);
                g2d.drawLine(sx0, sy0, sx1, sy1);
            }
            return;
        }
        drawTransformedEdges(g2d, edges, startEdge, endEdge, tx, localClip);
    }

    private static void drawTransformedEdges(
            final Graphics2D g2d,
            final float[] edges,
            final int startEdge,
            final int endEdge,
            final AffineTransform tx,
            final Rectangle2D localClip) {
        if (startEdge >= endEdge) {
            return;
        }
        final double m00 = tx.getScaleX();
        final double m01 = tx.getShearX();
        final double m02 = tx.getTranslateX();
        final double m10 = tx.getShearY();
        final double m11 = tx.getScaleY();
        final double m12 = tx.getTranslateY();
        final boolean clip = localClip != null;
        final double minX = clip ? localClip.getMinX() : 0.0d;
        final double minY = clip ? localClip.getMinY() : 0.0d;
        final double maxX = clip ? localClip.getMaxX() : 0.0d;
        final double maxY = clip ? localClip.getMaxY() : 0.0d;

        final Path2D.Float scratch = SCRATCH_PATH.get();
        scratch.reset();
        int addedEdges = 0;
        try {
            for (int e = startEdge; e < endEdge; e++) {
                final int base = e * COORDS_PER_EDGE;
                final float x0 = edges[base];
                final float y0 = edges[base + 1];
                final float x1 = edges[base + 2];
                final float y1 = edges[base + 3];
                if (clip
                        && ((x0 < minX && x1 < minX)
                                || (x0 > maxX && x1 > maxX)
                                || (y0 < minY && y1 < minY)
                                || (y0 > maxY && y1 > maxY))) {
                    continue;
                }
                scratch.moveTo((float) (m00 * x0 + m01 * y0 + m02), (float) (m10 * x0 + m11 * y0 + m12));
                scratch.lineTo((float) (m00 * x1 + m01 * y1 + m02), (float) (m10 * x1 + m11 * y1 + m12));
                addedEdges++;
            }
            if (addedEdges > 0) {
                g2d.setTransform(IDENTITY);
                g2d.draw(scratch);
            }
        } finally {
            resetScratchPath(scratch, addedEdges);
        }
    }

    private static void drawTransformedNonSegmentShapes(
            final Graphics2D g2d, final List<Shape> nonSegmentShapes, final AffineTransform tx) {
        g2d.setTransform(IDENTITY);
        final Path2D.Float scratch = SCRATCH_PATH.get();
        for (int i = 0, n = nonSegmentShapes.size(); i < n; i++) {
            scratch.reset();
            try {
                scratch.append(nonSegmentShapes.get(i).getPathIterator(tx), false);
                g2d.draw(scratch);
            } finally {
                scratch.reset();
            }
        }
    }

    private static void resetScratchPath(final Path2D.Float scratch, final int edgeCount) {
        scratch.reset();
        if (edgeCount > MAX_RETAINED_SCRATCH_EDGES) {
            SCRATCH_PATH.remove();
        }
    }

    private static Rectangle2D transformBounds(final AffineTransform tx, final Rectangle2D bounds) {
        final double x0 = bounds.getMinX();
        final double y0 = bounds.getMinY();
        final double x1 = bounds.getMaxX();
        final double y1 = bounds.getMaxY();

        final double m00 = tx.getScaleX();
        final double m01 = tx.getShearX();
        final double m02 = tx.getTranslateX();
        final double m10 = tx.getShearY();
        final double m11 = tx.getScaleY();
        final double m12 = tx.getTranslateY();

        final double ax = m00 * x0 + m02;
        final double bx = m00 * x1 + m02;
        final double cx = m01 * y0;
        final double dx = m01 * y1;
        final double minX = Math.min(ax, bx) + Math.min(cx, dx);
        final double maxX = Math.max(ax, bx) + Math.max(cx, dx);

        final double ay = m10 * x0 + m12;
        final double by = m10 * x1 + m12;
        final double cy = m11 * y0;
        final double dy = m11 * y1;
        final double minY = Math.min(ay, by) + Math.min(cy, dy);
        final double maxY = Math.max(ay, by) + Math.max(cy, dy);

        return new Rectangle2D.Double(minX, minY, Math.max(0.0d, maxX - minX), Math.max(0.0d, maxY - minY));
    }

    private static boolean transformedBoundsIntersectsExpanded(
            final AffineTransform tx, final Rectangle2D bounds, final Rectangle clip, final int pad) {
        return transformedBoundsIntersectsExpanded(
                tx, bounds.getMinX(), bounds.getMinY(), bounds.getMaxX(), bounds.getMaxY(), clip, pad);
    }

    private static boolean transformedBoundsIntersectsExpanded(
            final AffineTransform tx,
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final Rectangle clip,
            final int pad) {
        final double rw = clip.width + pad * 2.0d;
        final double rh = clip.height + pad * 2.0d;
        if (rw <= 0.0d || rh <= 0.0d) {
            return false;
        }
        final double m00 = tx.getScaleX();
        final double m01 = tx.getShearX();
        final double m02 = tx.getTranslateX();
        final double m10 = tx.getShearY();
        final double m11 = tx.getScaleY();
        final double m12 = tx.getTranslateY();

        final double ax = m00 * x0 + m02;
        final double bx = m00 * x1 + m02;
        final double cx = m01 * y0;
        final double dx = m01 * y1;
        final double minX = Math.min(ax, bx) + Math.min(cx, dx);
        final double maxX = Math.max(ax, bx) + Math.max(cx, dx);
        if (maxX <= minX) {
            return false;
        }

        final double ay = m10 * x0 + m12;
        final double by = m10 * x1 + m12;
        final double cy = m11 * y0;
        final double dy = m11 * y1;
        final double minY = Math.min(ay, by) + Math.min(cy, dy);
        final double maxY = Math.max(ay, by) + Math.max(cy, dy);
        if (maxY <= minY) {
            return false;
        }

        final double rx = clip.x - pad;
        final double ry = clip.y - pad;
        return rx + rw > minX && ry + rh > minY && rx < maxX && ry < maxY;
    }

    private static Rectangle2D inverseExpandedClip(
            final AffineTransform tx, final Rectangle clipBounds, final int pad) {
        final AffineTransform inv;
        try {
            inv = tx.createInverse();
        } catch (final NoninvertibleTransformException ignored) {
            return null;
        }
        final Rectangle2D expanded = new Rectangle2D.Double(
                clipBounds.x - pad, clipBounds.y - pad, clipBounds.width + pad * 2.0d, clipBounds.height + pad * 2.0d);
        return transformBounds(inv, expanded);
    }

    private static float resolveStrokeWidth(final Stroke stroke) {
        if (stroke instanceof BasicStroke bs) {
            return bs.getLineWidth();
        }
        return Float.intBitsToFloat(DEFAULT_STROKE_WIDTH_BITS);
    }

    private static boolean isAntialiased(final Graphics2D g2d) {
        return Objects.equals(g2d.getRenderingHint(RenderingHints.KEY_ANTIALIASING), RenderingHints.VALUE_ANTIALIAS_ON);
    }

    int compiledListCountForTest() {
        final List<ArrayList<?>> keys = new ArrayList<>();
        final List<CompiledEntry> values = new ArrayList<>();
        compiledByList.collectEntries(keys, values);
        return keys.size();
    }

    int cachedSpriteCountForTest() {
        return cachedSpriteCount();
    }

    long totalEstimatedBytesForTest() {
        return estimatedBytes();
    }

    long geometryEpochForTest() {
        return geometryEpoch.get();
    }

    long spriteEvictionCountForTest() {
        synchronized (spritesByKey) {
            return spriteEvictions;
        }
    }

    float[] compiledEdgeCoordsForTest(final ArrayList<?> shapes) {
        final CompiledEntry entry = compiledByList.get(shapes);
        return entry != null ? entry.overlay.edgeCoords.clone() : new float[0];
    }

    /** Tracks cache performance counters during overlay rendering. */
    static final class RenderMetrics {
        long spriteHits;
        long spriteBuilds;
        long directDrawn;
        long frustumCulled;
        long fingerprintSkips;
        long dirtyRevalidations;
    }

    private record GeometryFingerprint(long low, long high) {}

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

    private static final class CompiledEntry {
        private final Object[] elements;
        private final GeometryFingerprint fingerprint;
        private final CompiledOverlay overlay;
        private volatile long validatedEpoch;

        private CompiledEntry(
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

    private record ShapeEntry(Shape shape, Rectangle2D bounds) {}

    private static final class CompiledOverlay {
        private final Rectangle2D.Double bounds;
        private final List<ShapeEntry> shapeEntries;
        private final float[] edgeCoords;
        private final float[] chunkBounds;
        private final List<Shape> nonSegmentShapes;
        private final List<SpriteSoftRef> overlaySprites = new ArrayList<>(2);
        private volatile SpriteSoftRef recentSprite;

        private CompiledOverlay(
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

        private void attachSpriteLocked(final SpriteSoftRef ref) {
            overlaySprites.add(ref);
        }

        private void detachSpriteLocked(final SpriteSoftRef ref) {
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

        private void clearSpritesLocked() {
            recentSprite = null;
            overlaySprites.clear();
        }

        private void clearRecentIfSame(final SpriteSoftRef expected) {
            if (recentSprite == expected) {
                recentSprite = null;
            }
        }
    }

    private interface SpriteLookupKey {
        boolean matches(
                CompiledOverlay overlay,
                int fillArgb,
                int strokeArgb,
                int strokeBits,
                boolean aaOn,
                boolean quantized,
                long m00Bits,
                long m10Bits,
                long m01Bits,
                long m11Bits);
    }

    private static int computeSpriteKeyHash(
            final CompiledOverlay overlay,
            final int fillArgb,
            final int strokeArgb,
            final int strokeBits,
            final boolean aaOn,
            final boolean quantized,
            final long m00Bits,
            final long m10Bits,
            final long m01Bits,
            final long m11Bits) {
        int h = System.identityHashCode(overlay);
        h = 31 * h + fillArgb;
        h = 31 * h + strokeArgb;
        h = 31 * h + strokeBits;
        h = 31 * h + (aaOn ? 1231 : 1237);
        h = 31 * h + (quantized ? 1231 : 1237);
        h = 31 * h + Long.hashCode(m00Bits);
        h = 31 * h + Long.hashCode(m10Bits);
        h = 31 * h + Long.hashCode(m01Bits);
        h = 31 * h + Long.hashCode(m11Bits);
        return h;
    }

    private static final class SpriteKey implements SpriteLookupKey {
        private final CompiledOverlay overlay;
        private final int fillArgb;
        private final int strokeArgb;
        private final int strokeBits;
        private final boolean aaOn;
        private final boolean quantized;
        private final long m00Bits;
        private final long m10Bits;
        private final long m01Bits;
        private final long m11Bits;
        private final int hash;

        private SpriteKey(
                final CompiledOverlay overlay,
                final int fillArgb,
                final int strokeArgb,
                final int strokeBits,
                final boolean aaOn,
                final boolean quantized,
                final long m00Bits,
                final long m10Bits,
                final long m01Bits,
                final long m11Bits) {
            this.overlay = overlay;
            this.fillArgb = fillArgb;
            this.strokeArgb = strokeArgb;
            this.strokeBits = strokeBits;
            this.aaOn = aaOn;
            this.quantized = quantized;
            this.m00Bits = m00Bits;
            this.m10Bits = m10Bits;
            this.m01Bits = m01Bits;
            this.m11Bits = m11Bits;
            this.hash = computeSpriteKeyHash(
                    overlay, fillArgb, strokeArgb, strokeBits, aaOn, quantized, m00Bits, m10Bits, m01Bits, m11Bits);
        }

        @Override
        public boolean matches(
                final CompiledOverlay otherOverlay,
                final int otherFillArgb,
                final int otherStrokeArgb,
                final int otherStrokeBits,
                final boolean otherAaOn,
                final boolean otherQuantized,
                final long otherM00Bits,
                final long otherM10Bits,
                final long otherM01Bits,
                final long otherM11Bits) {
            return overlay == otherOverlay
                    && fillArgb == otherFillArgb
                    && strokeArgb == otherStrokeArgb
                    && strokeBits == otherStrokeBits
                    && aaOn == otherAaOn
                    && quantized == otherQuantized
                    && m00Bits == otherM00Bits
                    && m10Bits == otherM10Bits
                    && m01Bits == otherM01Bits
                    && m11Bits == otherM11Bits;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object obj) {
            return obj == this
                    || (obj instanceof SpriteLookupKey other
                            && other.matches(
                                    overlay,
                                    fillArgb,
                                    strokeArgb,
                                    strokeBits,
                                    aaOn,
                                    quantized,
                                    m00Bits,
                                    m10Bits,
                                    m01Bits,
                                    m11Bits));
        }
    }

    private static final class SpriteKeyProbe implements SpriteLookupKey {
        private CompiledOverlay overlay;
        private int fillArgb;
        private int strokeArgb;
        private int strokeBits;
        private boolean aaOn;
        private boolean quantized;
        private long m00Bits;
        private long m10Bits;
        private long m01Bits;
        private long m11Bits;
        private int hash;

        private void set(
                final CompiledOverlay overlay,
                final int fillArgb,
                final int strokeArgb,
                final int strokeBits,
                final boolean aaOn,
                final boolean quantized,
                final long m00Bits,
                final long m10Bits,
                final long m01Bits,
                final long m11Bits) {
            this.overlay = overlay;
            this.fillArgb = fillArgb;
            this.strokeArgb = strokeArgb;
            this.strokeBits = strokeBits;
            this.aaOn = aaOn;
            this.quantized = quantized;
            this.m00Bits = m00Bits;
            this.m10Bits = m10Bits;
            this.m01Bits = m01Bits;
            this.m11Bits = m11Bits;
            this.hash = computeSpriteKeyHash(
                    overlay, fillArgb, strokeArgb, strokeBits, aaOn, quantized, m00Bits, m10Bits, m01Bits, m11Bits);
        }

        private void clear() {
            this.overlay = null;
            this.hash = 0;
        }

        @Override
        public boolean matches(
                final CompiledOverlay otherOverlay,
                final int otherFillArgb,
                final int otherStrokeArgb,
                final int otherStrokeBits,
                final boolean otherAaOn,
                final boolean otherQuantized,
                final long otherM00Bits,
                final long otherM10Bits,
                final long otherM01Bits,
                final long otherM11Bits) {
            return overlay == otherOverlay
                    && fillArgb == otherFillArgb
                    && strokeArgb == otherStrokeArgb
                    && strokeBits == otherStrokeBits
                    && aaOn == otherAaOn
                    && quantized == otherQuantized
                    && m00Bits == otherM00Bits
                    && m10Bits == otherM10Bits
                    && m01Bits == otherM01Bits
                    && m11Bits == otherM11Bits;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object obj) {
            return obj == this
                    || (obj instanceof SpriteLookupKey other
                            && other.matches(
                                    overlay,
                                    fillArgb,
                                    strokeArgb,
                                    strokeBits,
                                    aaOn,
                                    quantized,
                                    m00Bits,
                                    m10Bits,
                                    m01Bits,
                                    m11Bits));
        }
    }

    private record CachedSprite(
            BufferedImage image,
            double originX,
            double originY,
            double scaleX,
            double scaleY,
            boolean quantized,
            long byteCost) {}

    private static final class SpriteSoftRef extends SoftReference<CachedSprite> {
        private final SpriteKey key;
        private final long byteCost;

        private SpriteSoftRef(
                final SpriteKey key, final CachedSprite sprite, final ReferenceQueue<CachedSprite> queue) {
            super(sprite, queue);
            this.key = key;
            this.byteCost = sprite.byteCost;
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
                data = java.util.Arrays.copyOf(data, Math.max(length + COORDS_PER_EDGE, data.length * 2));
            }
            data[length++] = a;
            data[length++] = b;
            data[length++] = c;
            data[length++] = d;
        }

        float[] toArray() {
            return java.util.Arrays.copyOf(data, length);
        }
    }
}
