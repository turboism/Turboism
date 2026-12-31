package dev.turboism.adapter.cubism.optimization.atlas.interactive;

import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayGeometry.compileEntry;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayGeometry.computeFingerprint;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayGeometry.isLiveShapesOutsideViewport;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayGeometry.referencesMatch;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayRenderer.IDENTITY;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayRenderer.blitSprite;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayRenderer.drawDirectCulled;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayRenderer.drawDirectUnclipped;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayRenderer.isAntialiased;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayRenderer.resolveStrokeWidth;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayRenderer.transformBounds;
import static dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayRenderer.transformedBoundsIntersectsExpanded;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayGeometry.CompiledEntry;
import dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayGeometry.CompiledOverlay;
import dev.turboism.adapter.cubism.optimization.atlas.interactive.AtlasInteractiveOverlayGeometry.GeometryFingerprint;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    private static final int SPRITE_PADDING_PX = 2;
    private static final int SPRITE_MAX_DIMENSION_PX = 2048;
    private static final int SPRITE_MAX_AREA_PX = 4_194_304;
    private static final int BYTES_PER_PIXEL = 4;
    private static final long MAX_CACHE_BYTES = 64L * 1024L * 1024L;
    private static final int MAX_CACHED_SPRITES = 256;
    private static final int SCALE_TIERS_PER_OCTAVE = 8;
    private static final double SCALE_TIER_LOG_FACTOR = SCALE_TIERS_PER_OCTAVE / Math.log(2.0d);
    private static final double SCALE_TIER_EPSILON = 1.0e-9d;
    private static final double MIN_VISIBLE_SPAN_PX = 2.0d;
    private static final ThreadLocal<Rectangle> SCRATCH_CLIP = ThreadLocal.withInitial(Rectangle::new);
    private static final ThreadLocal<SpriteKeyProbe> SPRITE_KEY_PROBE = ThreadLocal.withInitial(SpriteKeyProbe::new);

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

    record CachedSprite(
            BufferedImage image,
            double originX,
            double originY,
            double scaleX,
            double scaleY,
            boolean quantized,
            long byteCost) {}

    static final class SpriteSoftRef extends SoftReference<CachedSprite> {
        private final SpriteKey key;
        private final long byteCost;

        private SpriteSoftRef(
                final SpriteKey key, final CachedSprite sprite, final ReferenceQueue<CachedSprite> queue) {
            super(sprite, queue);
            this.key = key;
            this.byteCost = sprite.byteCost;
        }
    }
}
