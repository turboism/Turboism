package dev.turboism.adapter.cubism.optimization.atlas;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.AlphaComposite;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.RecursiveAction;

/**
 * Orchestrates fast direct-{@code int[]} tile compositing and conflict-free wave parallelization
 * for {@code CTextureAtlas.setupCacheImage$cubism} without static references to host Cubism types.
 */
public final class AtlasTilePageCompositor {

    private static final double CUBISM_DOWNSCALE_THRESHOLD = 0.45;
    private static final int EDGE_FILL_DISTANCE = 3;
    private static final int EXACT_GRID_PAD_PX = 0;
    private static final int FILTERED_EDGE_PAD_PX = 3;
    private static final int UNFILTERED_PAD_PX = 1;
    private static final int MIN_PARALLEL_WAVE_TILES = 2;
    private static final long PARALLEL_WAVE_AREA_THRESHOLD = 262_144L;
    private static final int MATRIX_SIZE = 6;
    private static final double MATRIX_EPSILON = 1e-6;
    private static final String CLASS_WRITABLE_IMAGE = "com.live2d.graphics.CWritableImage";
    private static final String CLASS_COLOR_TYPE = OptimizationAtlasHostNames.CLASS_COLOR_TYPE;
    private static final String FIELD_ARGB_TYPE = OptimizationAtlasHostNames.FIELD_ARGB_TYPE;
    private static final String CLASS_PROGRESS = OptimizationAtlasHostNames.CLASS_PROGRESS2;
    private static final String CLASS_GRAPHICS_HINTS = OptimizationAtlasHostNames.CLASS_GRAPHICS_HINTS;

    private static final ThreadLocal<IdentityHashMap<Object, Object>> PREBAKED_IMAGES = new ThreadLocal<>();
    private static final ThreadLocal<Integer> MULTI_PAGE_WORKER_DEPTH = ThreadLocal.withInitial(() -> 0);

    private static final ReflectCaches.PerClassCache<Optional<AtlasHostHandles>> ATLAS_HANDLES =
            ReflectCaches.perClass(atlasClass -> {
                return Optional.ofNullable(AtlasHostHandles.resolve(atlasClass));
            });

    private static final ReflectCaches.PerClassCache<Optional<MethodHandle>> HINT_BICUBIC_HANDLE =
            ReflectCaches.perClass(hostClass -> {
                return Optional.ofNullable(resolveBicubicHintHandle(hostClass.getClassLoader()));
            });

    private AtlasTilePageCompositor() {}

    /** Marks the current thread as inside an outer multi-page worker so inner tile waves stay serial. */
    public static void enterMultiPageWorker() {
        MULTI_PAGE_WORKER_DEPTH.set(MULTI_PAGE_WORKER_DEPTH.get() + 1);
    }

    /** Clears the outer multi-page worker marker on completion. */
    public static void exitMultiPageWorker() {
        final int depth = MULTI_PAGE_WORKER_DEPTH.get();
        if (depth <= 1) {
            MULTI_PAGE_WORKER_DEPTH.remove();
        } else {
            MULTI_PAGE_WORKER_DEPTH.set(depth - 1);
        }
    }

    static boolean inMultiPageWorker() {
        return MULTI_PAGE_WORKER_DEPTH.get() > 0;
    }

    /**
     * Stores a pre-baked {@code CWritableImage} for {@code atlas} until owner commit consumes it.
     *
     * @param atlas the atlas
     * @param writableImage the writable image
     */
    public static void putPrebakedImage(final Object atlas, final Object writableImage) {
        if (atlas == null || writableImage == null) {
            return;
        }
        IdentityHashMap<Object, Object> map = PREBAKED_IMAGES.get();
        if (map == null) {
            map = new IdentityHashMap<>();
            PREBAKED_IMAGES.set(map);
        }
        map.put(atlas, writableImage);
    }

    /**
     * Consumes and returns a previously pre-baked {@code CWritableImage} for {@code atlas}, or {@code null}.
     *
     * @param atlas the atlas
     * @return the consume prebaked image
     */
    public static Object consumePrebakedImage(final Object atlas) {
        final IdentityHashMap<Object, Object> map = PREBAKED_IMAGES.get();
        if (map == null || atlas == null) {
            return null;
        }
        final Object img = map.remove(atlas);
        if (map.isEmpty()) {
            PREBAKED_IMAGES.remove();
        }
        return img;
    }

    /**
     * Flushes and clears any unconsumed pre-baked images when aborting or canceling a batch.
     *
     * @param hostClass the host class
     */
    public static void clearPrebakedImages(final Class<?> hostClass) {
        final IdentityHashMap<Object, Object> map = PREBAKED_IMAGES.get();
        if (map == null) {
            return;
        }
        PREBAKED_IMAGES.remove();
        final AtlasHostHandles h =
                hostClass != null ? ATLAS_HANDLES.get(hostClass).orElse(null) : null;
        if (h == null) {
            return;
        }
        for (final Object writable : map.values()) {
            h.flushSafely(writable);
        }
    }

    /**
     * Flushes one {@code CWritableImage} safely on cancellation or fallback.
     *
     * @param hostClass the host class
     * @param writableImage the writable image
     */
    public static void flushWritableImage(final Class<?> hostClass, final Object writableImage) {
        if (hostClass == null || writableImage == null) {
            return;
        }
        final AtlasHostHandles h = ATLAS_HANDLES.get(hostClass).orElse(null);
        if (h != null) {
            h.flushSafely(writableImage);
        }
    }

    /**
     * Intercepts {@code CTextureAtlas.setupCacheImage$cubism(boolean, progress)}, consuming any
     * worker-prebaked page buffer or compositing tiles directly before committing on the caller.
     *
     * @param atlasClass the atlas class
     * @param atlas the atlas
     * @param edgeFill whether edge fill is enabled
     * @param progress the progress
     * @param commitHandle the commit handle
     * @param origHandle the orig handle
     * @throws java.lang.Throwable if an error occurs
     */
    public static void setupCacheImage(
            final Class<?> atlasClass,
            final Object atlas,
            final boolean edgeFill,
            final Object progress,
            final MethodHandle commitHandle,
            final MethodHandle origHandle)
            throws Throwable {
        final AtlasHostHandles h = ATLAS_HANDLES.get(atlasClass).orElse(null);
        if (h == null) {
            origHandle.invoke(atlas, edgeFill, progress);
            return;
        }

        final Object prebaked = consumePrebakedImage(atlas);
        if (prebaked != null) {
            final Object activeProgress = h.unwrapProgress(progress);
            final List<?> entries = h.getModelImages(atlas);
            final int total = entries != null ? entries.size() : 0;
            final String atlasName = h.getAtlasName(atlas);
            h.progressStart(activeProgress, total, atlasName + " Setup Image...");
            if (total > 0) {
                h.progressStep(activeProgress, total);
            }
            commitHandle.invoke(atlas, prebaked, activeProgress);
            return;
        }

        final Object activeProgress = h.unwrapProgress(progress);
        final Object baked = bakeAtlasWritableImage(atlasClass, atlas, edgeFill, activeProgress, true);
        if (baked == null) {
            origHandle.invoke(atlas, edgeFill, progress);
            return;
        }
        commitHandle.invoke(atlas, baked, activeProgress);
    }

    /**
     * Fast path for {@code com.live2d.util.{d,e,f}/g.a(BufferedImage, Graphics, BufferedImage,
     * int, int, double, boolean)} when an exact grid blit bypasses Java2D {@code UtCache} scratch
     * buffers cleanly.
     *
     * @param helperClass the helper class
     * @param helperInstance the helper instance
     * @param dst the dst
     * @param pageGraphics the page graphics
     * @param src the src
     * @param x the x-coordinate
     * @param y the y-coordinate
     * @param threshold the threshold
     * @param edgeFill whether edge fill is enabled
     * @param origDraw the orig draw
     * @throws java.lang.Throwable if an error occurs
     */
    public static void drawTileWithEdgeFillOrFallback(
            final Class<?> helperClass,
            final Object helperInstance,
            final BufferedImage dst,
            final Graphics pageGraphics,
            final BufferedImage src,
            final int x,
            final int y,
            final double threshold,
            final boolean edgeFill,
            final MethodHandle origDraw)
            throws Throwable {
        if (pageGraphics instanceof Graphics2D g2d && src != null && dst != null) {
            final AffineTransform current = g2d.getTransform();
            final double[] m = new double[MATRIX_SIZE];
            current.getMatrix(m);
            final double scaleX = Math.hypot(m[0], m[1]);
            final double scaleY = scaleX > MATRIX_EPSILON ? Math.abs(m[0] * m[3] - m[1] * m[2]) / scaleX : 0.0;
            final double minScale = Math.min(scaleX, scaleY);
            if (minScale > threshold
                    && DirectArgbTileBlitter.isExactGridBlit(current, x, y)
                    && isSrcOverComposite(g2d)) {
                if (edgeFill) {
                    synchronized (src) {
                        if (!DirectEdgeFillOp.tryEdgeFill(src, EDGE_FILL_DISTANCE)) {
                            synchronized (dst) {
                                origDraw.invoke(helperInstance, dst, pageGraphics, src, x, y, threshold, true);
                            }
                            return;
                        }
                    }
                }
                if (DirectArgbTileBlitter.tryBlit(dst, g2d, src, x, y)) {
                    return;
                }
            }
        }
        origDraw.invoke(helperInstance, dst, pageGraphics, src, x, y, threshold, edgeFill);
    }

    /**
     * Bakes a complete {@code CWritableImage} for {@code atlas} purely in CPU memory without
     * mutating {@code CTextureAtlas.cachedAtlasImage}, {@code CImageResource.cacheList}, or
     * {@code CCachedImageManager}. Returns {@code null} only if handles cannot resolve.
     *
     * @param atlasClass the atlas class
     * @param atlas the atlas
     * @param edgeFill whether edge fill is enabled
     * @param unwrappedProgress the unwrapped progress
     * @param allowParallelTiles whether allow parallel tiles
     * @return the bake atlas writable image
     */
    public static Object bakeAtlasWritableImage(
            final Class<?> atlasClass,
            final Object atlas,
            final boolean edgeFill,
            final Object unwrappedProgress,
            final boolean allowParallelTiles) {
        return bakeAtlasWritableImage(atlasClass, atlas, edgeFill, unwrappedProgress, allowParallelTiles, null);
    }

    static Object bakeAtlasWritableImage(
            final Class<?> atlasClass,
            final Object atlas,
            final boolean edgeFill,
            final Object unwrappedProgress,
            final boolean allowParallelTiles,
            final Set<BufferedImage> modifiedSourcesOut) {
        final AtlasHostHandles h = ATLAS_HANDLES.get(atlasClass).orElse(null);
        if (h == null || atlas == null) {
            return null;
        }
        final PrewarmedPage prepared = resolveAndPrewarmPage(h, atlas, edgeFill, false, newPrewarmCache());
        if (prepared == null) {
            return null;
        }
        return bakePreparedPage(
                atlasClass, h, prepared, edgeFill, unwrappedProgress, allowParallelTiles, modifiedSourcesOut);
    }

    /**
     * Bakes a previously owner-thread-prewarmed page purely in CPU memory so worker threads never
     * call {@code CModelImage.getFilteredImage()} or {@code ModelImageEntry.calcModelImageLocalToAtlasTransform()}.
     *
     * @param atlasClass the atlas class
     * @param prewarmedPage the prewarmed page
     * @param allowParallelTiles whether allow parallel tiles
     * @return the bake prewarmed writable image
     */
    public static Object bakePrewarmedWritableImage(
            final Class<?> atlasClass, final Object prewarmedPage, final boolean allowParallelTiles) {
        return bakePrewarmedWritableImage(atlasClass, prewarmedPage, allowParallelTiles, null);
    }

    static Object bakePrewarmedWritableImage(
            final Class<?> atlasClass,
            final Object prewarmedPage,
            final boolean allowParallelTiles,
            final Set<BufferedImage> modifiedSourcesOut) {
        if (!(prewarmedPage instanceof PrewarmedPage page)) {
            return null;
        }
        final AtlasHostHandles h = ATLAS_HANDLES.get(atlasClass).orElse(null);
        if (h == null) {
            return null;
        }
        return bakePreparedPage(atlasClass, h, page, page.edgeFill, null, allowParallelTiles, modifiedSourcesOut);
    }

    /**
     * Creates a single-batch owner-thread deduplication cache so shared {@code CModelImage} and
     * {@code CImageResource} instances across pages are resolved at most once.
     *
     * @return fresh per-batch prewarm cache
     */
    public static PrewarmCache newPrewarmCache() {
        return new PrewarmCache();
    }

    /**
     * Pre-warms every model image, filtered buffer, and affine transform referenced by {@code atlas}.
     *
     * @param atlasClass the atlas class
     * @param atlas the atlas
     * @param edgeFill whether edge fill is enabled
     * @return the prewarm atlas inputs
     */
    public static Object prewarmAtlasInputs(final Class<?> atlasClass, final Object atlas, final boolean edgeFill) {
        return prewarmAtlasInputs(atlasClass, atlas, edgeFill, null);
    }

    /**
     * Pre-warms every model image, filtered buffer, and affine transform referenced by {@code atlas},
     * deduplicating shared {@code CModelImage} and {@code CImageResource} resolutions via {@code cache}.
     *
     * @param atlasClass host {@code CTextureAtlas} class
     * @param atlas target atlas page instance
     * @param edgeFill whether edge fill is enabled for this page
     * @param cache optional owner-thread cross-page deduplication cache
     * @return opaque prewarmed page snapshot for {@link #bakePrewarmedWritableImage}, or {@code null}
     */
    public static Object prewarmAtlasInputs(
            final Class<?> atlasClass, final Object atlas, final boolean edgeFill, final PrewarmCache cache) {
        final AtlasHostHandles h = ATLAS_HANDLES.get(atlasClass).orElse(null);
        if (h == null || atlas == null) {
            return null;
        }
        return resolveAndPrewarmPage(h, atlas, edgeFill, false, cache != null ? cache : newPrewarmCache());
    }

    private static PrewarmedPage resolveAndPrewarmPage(
            final AtlasHostHandles h,
            final Object atlas,
            final boolean edgeFill,
            final boolean applyEdgeFillNow,
            final PrewarmCache cache) {
        try {
            final int pageW = h.getWidth(atlas);
            final int pageH = h.getHeight(atlas);
            final String atlasName = h.getAtlasName(atlas);
            final Object modelSource = h.getModelSource(atlas);
            final Object textureManager = h.getTextureManager(modelSource);
            final List<?> entries = h.getModelImages(atlas);
            final List<TileWork> tiles = new ArrayList<>(entries.size());
            final Map<BufferedImage, Boolean> visited = applyEdgeFillNow ? new IdentityHashMap<>() : null;
            int totalEntryCount = entries.size();
            for (final Object entry : entries) {
                final TileWork work = resolveTileWork(h, textureManager, entry, pageW, pageH, edgeFill, cache);
                if (work == null) {
                    continue;
                }
                if (applyEdgeFillNow && edgeFill && !work.downscales && visited.put(work.srcBi, Boolean.TRUE) == null) {
                    synchronized (work.srcBi) {
                        if (!DirectEdgeFillOp.tryEdgeFill(work.srcBi, EDGE_FILL_DISTANCE)) {
                            h.invokeHostEdgeFill(work.srcBi, EDGE_FILL_DISTANCE);
                        }
                    }
                }
                tiles.add(work);
            }
            return new PrewarmedPage(pageW, pageH, atlasName, totalEntryCount, edgeFill, tiles);
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static Object bakePreparedPage(
            final Class<?> atlasClass,
            final AtlasHostHandles h,
            final PrewarmedPage page,
            final boolean edgeFill,
            final Object unwrappedProgress,
            final boolean allowParallelTiles,
            final Set<BufferedImage> modifiedSourcesOut) {
        try {
            final int pageW = page.pageW;
            final int pageH = page.pageH;
            final List<TileWork> tiles = page.tiles;
            if (unwrappedProgress != null) {
                h.progressStart(unwrappedProgress, page.totalEntryCount, page.atlasName + " Setup Image...");
                final int skipped = page.totalEntryCount - tiles.size();
                if (skipped > 0) {
                    h.progressStep(unwrappedProgress, skipped);
                }
            }

            final Object targetWritable = h.newWritableImage(pageW, pageH);
            h.fillWritableImage(targetWritable, 0);
            final BufferedImage dstBi = h.getJBufferedImage(targetWritable);
            if (dstBi == null) {
                h.flushSafely(targetWritable);
                return null;
            }

            final Map<BufferedImage, Boolean> edgeFilledSources = new IdentityHashMap<>();
            for (final TileWork work : tiles) {
                if (edgeFill) {
                    if (!work.downscales) {
                        edgeFilledSources.putIfAbsent(work.srcBi, Boolean.TRUE);
                    } else if (modifiedSourcesOut != null) {
                        modifiedSourcesOut.add(work.srcBi);
                    }
                }
            }

            // Pre-apply idempotent edge-fill once per unique source image before any parallel wave reads it.
            prefillEdgeFillSources(h, edgeFilledSources, allowParallelTiles, modifiedSourcesOut);

            final MethodHandle bicubicHint = HINT_BICUBIC_HANDLE.get(atlasClass).orElse(null);
            if (!allowParallelTiles || inMultiPageWorker() || tiles.size() < MIN_PARALLEL_WAVE_TILES) {
                if (!tiles.isEmpty()) {
                    executeAllTilesSerial(
                            h,
                            targetWritable,
                            dstBi,
                            tiles,
                            edgeFill,
                            edgeFilledSources,
                            bicubicHint,
                            unwrappedProgress);
                }
            } else {
                final List<DisjointTileWavePlanner.TileBounds> bounds = new ArrayList<>(tiles.size());
                for (final TileWork work : tiles) {
                    bounds.add(work.bounds);
                }
                final List<int[]> waves = DisjointTileWavePlanner.planWaves(bounds);

                for (final int[] wave : waves) {
                    if (shouldParallelizeWave(allowParallelTiles, tiles, wave, edgeFill, edgeFilledSources)) {
                        executeWaveParallel(
                                h, targetWritable, dstBi, tiles, wave, edgeFill, edgeFilledSources, bicubicHint);
                    } else {
                        executeWaveSerial(
                                h, targetWritable, dstBi, tiles, wave, edgeFill, edgeFilledSources, bicubicHint);
                    }
                    if (unwrappedProgress != null) {
                        for (final int idx : wave) {
                            final String imgName = tiles.get(idx).modelImageName;
                            if (imgName != null) {
                                h.progressText(unwrappedProgress, "draw " + imgName);
                            }
                            h.progressStep(unwrappedProgress, 1);
                        }
                    }
                }
            }

            if (edgeFill) {
                if (!DirectEdgeFillOp.tryEdgeFill(
                        dstBi, EDGE_FILL_DISTANCE, allowParallelTiles && !inMultiPageWorker())) {
                    h.invokeHostEdgeFill(dstBi, EDGE_FILL_DISTANCE);
                }
            }
            return targetWritable;
        } catch (final RuntimeException | Error failure) {
            throw failure;
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private record PrewarmedPage(
            int pageW, int pageH, String atlasName, int totalEntryCount, boolean edgeFill, List<TileWork> tiles) {}

    private static TileWork resolveTileWork(
            final AtlasHostHandles h,
            final Object textureManager,
            final Object entry,
            final int pageW,
            final int pageH,
            final boolean edgeFill,
            final PrewarmCache cache)
            throws Throwable {
        final Object guid = h.getEntryGuid(entry);
        final Object modelImage = h.getModelImage(textureManager, guid);
        if (modelImage == null) {
            return null;
        }
        final ResolvedModelImage resolvedModel = resolveModelImage(h, modelImage, cache);
        if (resolvedModel.filtered == null) {
            return null;
        }
        final ResolvedResource resolvedResource = resolveImageResource(h, resolvedModel.filtered, cache);
        final BufferedImage srcBi = resolvedResource.srcBi;
        if (srcBi == null) {
            return null;
        }
        final Object cAffine = h.calcTransform(entry);
        if (!(cAffine instanceof AffineTransform transform)) {
            return null;
        }

        final double[] m = new double[MATRIX_SIZE];
        transform.getMatrix(m);
        final double scaleX = Math.hypot(m[0], m[1]);
        final double scaleY = scaleX > MATRIX_EPSILON ? Math.abs(m[0] * m[3] - m[1] * m[2]) / scaleX : 0.0;
        final double minScale = Math.min(scaleX, scaleY);
        final boolean downscales = edgeFill && minScale <= CUBISM_DOWNSCALE_THRESHOLD;
        final boolean exactGrid = DirectArgbTileBlitter.isExactGridBlit(transform, 0, 0);
        final int padPx = exactGrid ? EXACT_GRID_PAD_PX : (edgeFill ? FILTERED_EDGE_PAD_PX : UNFILTERED_PAD_PX);
        final DisjointTileWavePlanner.TileBounds box = DisjointTileWavePlanner.computeClippedBounds(
                srcBi.getWidth(), srcBi.getHeight(), transform, padPx, pageW, pageH);
        if (box.isEmpty()) {
            return null;
        }
        return new TileWork(
                resolvedModel.name,
                resolvedResource.srcWritable,
                srcBi,
                cAffine,
                transform,
                box,
                exactGrid,
                downscales);
    }

    private static ResolvedModelImage resolveModelImage(
            final AtlasHostHandles h, final Object modelImage, final PrewarmCache cache) throws Throwable {
        if (cache != null) {
            final ResolvedModelImage cached = cache.modelImages.get(modelImage);
            if (cached != null) {
                return cached;
            }
        }
        final String modelImageName = h.getModelImageName(modelImage);
        final Object filtered = h.getFilteredImage(modelImage);
        final ResolvedModelImage resolved = new ResolvedModelImage(modelImageName, filtered);
        if (cache != null) {
            cache.modelImages.put(modelImage, resolved);
        }
        return resolved;
    }

    private static ResolvedResource resolveImageResource(
            final AtlasHostHandles h, final Object filtered, final PrewarmCache cache) throws Throwable {
        if (cache != null) {
            final ResolvedResource cached = cache.imageResources.get(filtered);
            if (cached != null) {
                return cached;
            }
        }
        final Object srcWritable = h.getResourceImage(filtered);
        final BufferedImage srcBi = h.getJBufferedImage(srcWritable);
        final ResolvedResource resolved = new ResolvedResource(srcWritable, srcBi);
        if (cache != null) {
            cache.imageResources.put(filtered, resolved);
        }
        return resolved;
    }

    /**
     * Owner-thread deduplication cache for a single multi-page prewarm batch, ensuring shared
     * {@code CModelImage} and {@code CImageResource} instances resolve at most once across pages.
     */
    public static final class PrewarmCache {
        private final IdentityHashMap<Object, ResolvedModelImage> modelImages = new IdentityHashMap<>();
        private final IdentityHashMap<Object, ResolvedResource> imageResources = new IdentityHashMap<>();

        private PrewarmCache() {}
    }

    private record ResolvedModelImage(String name, Object filtered) {}

    private record ResolvedResource(Object srcWritable, BufferedImage srcBi) {}

    private static void prefillEdgeFillSources(
            final AtlasHostHandles h,
            final Map<BufferedImage, Boolean> edgeFilledSources,
            final boolean allowParallel,
            final Set<BufferedImage> modifiedSourcesOut)
            throws Throwable {
        final int sourceCount = edgeFilledSources.size();
        if (sourceCount == 0) {
            return;
        }
        if (!allowParallel || inMultiPageWorker() || sourceCount <= 1) {
            final boolean allowInternalParallel = allowParallel && !inMultiPageWorker();
            for (final BufferedImage srcBi : edgeFilledSources.keySet()) {
                prefillSingleSource(h, srcBi, allowInternalParallel, modifiedSourcesOut);
            }
            return;
        }
        final boolean allowInternalParallel = sourceCount < ForkJoinPool.getCommonPoolParallelism();
        final List<ForkJoinTask<Void>> tasks = new ArrayList<>(sourceCount);
        for (final BufferedImage srcBi : edgeFilledSources.keySet()) {
            tasks.add(new RecursiveAction() {
                @Override
                protected void compute() {
                    try {
                        prefillSingleSource(h, srcBi, allowInternalParallel, modifiedSourcesOut);
                    } catch (final Throwable t) {
                        FatalErrors.rethrowIfFatal(t);
                        rethrowUnchecked(t);
                    }
                }
            });
        }
        ForkJoinTask.invokeAll(tasks);
    }

    private static void prefillSingleSource(
            final AtlasHostHandles h,
            final BufferedImage srcBi,
            final boolean allowInternalParallel,
            final Set<BufferedImage> modifiedSourcesOut)
            throws Throwable {
        synchronized (srcBi) {
            final DirectEdgeFillOp.EdgeFillOutcome outcome =
                    DirectEdgeFillOp.tryEdgeFillTrackingMutation(srcBi, EDGE_FILL_DISTANCE, allowInternalParallel);
            if (outcome == DirectEdgeFillOp.EdgeFillOutcome.UNSUPPORTED) {
                h.invokeHostEdgeFill(srcBi, EDGE_FILL_DISTANCE);
                if (modifiedSourcesOut != null) {
                    modifiedSourcesOut.add(srcBi);
                }
            } else if (outcome == DirectEdgeFillOp.EdgeFillOutcome.MODIFIED && modifiedSourcesOut != null) {
                modifiedSourcesOut.add(srcBi);
            }
        }
    }

    static boolean shouldParallelizeWave(
            final boolean allowParallelTiles,
            final List<TileWork> tiles,
            final int[] wave,
            final boolean edgeFill,
            final Map<BufferedImage, Boolean> edgeFilledSources) {
        if (!allowParallelTiles || inMultiPageWorker() || wave.length < MIN_PARALLEL_WAVE_TILES) {
            return false;
        }
        long area = 0L;
        for (final int idx : wave) {
            area += tiles.get(idx).bounds.areaPx();
        }
        if (area < PARALLEL_WAVE_AREA_THRESHOLD) {
            return false;
        }
        // Reject parallel wave only when a shared source has at least one mutable fallback tile
        // (downscaling or not pre-edge-filled); pre-filled non-downscaling tiles are read-only.
        final IdentityHashMap<BufferedImage, Boolean> seenMutable = new IdentityHashMap<>(wave.length);
        for (final int idx : wave) {
            final TileWork work = tiles.get(idx);
            final boolean mutableFallback = edgeFill && (work.downscales || !edgeFilledSources.containsKey(work.srcBi));
            final Boolean priorMutable = seenMutable.get(work.srcBi);
            if (priorMutable != null) {
                if (priorMutable || mutableFallback) {
                    return false;
                }
            } else {
                seenMutable.put(work.srcBi, mutableFallback);
            }
        }
        return true;
    }

    private static void executeAllTilesSerial(
            final AtlasHostHandles h,
            final Object targetWritable,
            final BufferedImage dstBi,
            final List<TileWork> tiles,
            final boolean edgeFill,
            final Map<BufferedImage, Boolean> edgeFilledSources,
            final MethodHandle bicubicHint,
            final Object unwrappedProgress)
            throws Throwable {
        final Object uiG = h.getWritableGraphics(targetWritable);
        final Graphics2D g2d = h.unwrapGraphics2D(uiG);
        try {
            h.enableBicubic(uiG);
            for (final TileWork work : tiles) {
                drawSingleTile(
                        h, targetWritable, uiG, g2d, dstBi, work, edgeFill, edgeFilledSources, false, bicubicHint);
                if (unwrappedProgress != null) {
                    if (work.modelImageName != null) {
                        h.progressText(unwrappedProgress, "draw " + work.modelImageName);
                    }
                    h.progressStep(unwrappedProgress, 1);
                }
            }
        } finally {
            h.disposeUiG(uiG);
        }
    }

    private static void executeWaveSerial(
            final AtlasHostHandles h,
            final Object targetWritable,
            final BufferedImage dstBi,
            final List<TileWork> tiles,
            final int[] wave,
            final boolean edgeFill,
            final Map<BufferedImage, Boolean> edgeFilledSources,
            final MethodHandle bicubicHint)
            throws Throwable {
        final Object uiG = h.getWritableGraphics(targetWritable);
        final Graphics2D g2d = h.unwrapGraphics2D(uiG);
        try {
            h.enableBicubic(uiG);
            for (final int idx : wave) {
                drawSingleTile(
                        h,
                        targetWritable,
                        uiG,
                        g2d,
                        dstBi,
                        tiles.get(idx),
                        edgeFill,
                        edgeFilledSources,
                        false,
                        bicubicHint);
            }
        } finally {
            h.disposeUiG(uiG);
        }
    }

    private static void executeWaveParallel(
            final AtlasHostHandles h,
            final Object targetWritable,
            final BufferedImage dstBi,
            final List<TileWork> tiles,
            final int[] wave,
            final boolean edgeFill,
            final Map<BufferedImage, Boolean> edgeFilledSources,
            final MethodHandle bicubicHint) {
        final List<ForkJoinTask<Void>> tasks = new ArrayList<>(wave.length);
        for (final int idx : wave) {
            final TileWork work = tiles.get(idx);
            tasks.add(new RecursiveAction() {
                @Override
                protected void compute() {
                    final Graphics2D tileG = dstBi.createGraphics();
                    try {
                        applyBicubicHint(tileG, bicubicHint);
                        final DisjointTileWavePlanner.TileBounds b = work.bounds;
                        tileG.setClip(new Rectangle(b.x0(), b.y0(), b.x1() - b.x0(), b.y1() - b.y0()));
                        tileG.setTransform(work.transform);
                        if (DirectArgbTileBlitter.tryBlit(dstBi, tileG, work.srcBi, 0, 0)) {
                            return;
                        }
                        if (edgeFill) {
                            final boolean preFilled = !work.downscales && edgeFilledSources.containsKey(work.srcBi);
                            final BufferedImage previous =
                                    preFilled ? DirectEdgeFillOp.enterPreEdgeFilledSource(work.srcBi) : null;
                            try {
                                h.invokeHostDrawViaG(dstBi, tileG, work.srcBi, CUBISM_DOWNSCALE_THRESHOLD, true);
                            } finally {
                                if (preFilled) {
                                    DirectEdgeFillOp.exitPreEdgeFilledSource(previous);
                                }
                            }
                        } else {
                            tileG.drawImage(work.srcBi, 0, 0, null);
                        }
                    } catch (final Throwable t) {
                        FatalErrors.rethrowIfFatal(t);
                        rethrowUnchecked(t);
                    } finally {
                        tileG.dispose();
                    }
                }
            });
        }
        ForkJoinTask.invokeAll(tasks);
    }

    private static void drawSingleTile(
            final AtlasHostHandles h,
            final Object targetWritable,
            final Object uiG,
            final Graphics2D g2d,
            final BufferedImage dstBi,
            final TileWork work,
            final boolean edgeFill,
            final Map<BufferedImage, Boolean> edgeFilledSources,
            final boolean clipToBounds,
            final MethodHandle bicubicHint)
            throws Throwable {
        if (work.exactGrid) {
            g2d.setTransform(work.transform);
            if (clipToBounds) {
                final DisjointTileWavePlanner.TileBounds b = work.bounds;
                g2d.setClip(new Rectangle(b.x0(), b.y0(), b.x1() - b.x0(), b.y1() - b.y0()));
            }
            if (DirectArgbTileBlitter.tryBlit(dstBi, g2d, work.srcBi, 0, 0)) {
                return;
            }
        }
        h.setUiGTransform(uiG, work.cAffine);
        if (edgeFill) {
            final boolean preFilled = !work.downscales && edgeFilledSources.containsKey(work.srcBi);
            final BufferedImage previous = preFilled ? DirectEdgeFillOp.enterPreEdgeFilledSource(work.srcBi) : null;
            try {
                h.invokeHostHelperDraw(targetWritable, uiG, work.srcWritable);
            } finally {
                if (preFilled) {
                    DirectEdgeFillOp.exitPreEdgeFilledSource(previous);
                }
            }
        } else {
            if (!DirectArgbTileBlitter.tryBlit(dstBi, g2d, work.srcBi, 0, 0)) {
                h.invokeUiGDrawImage(uiG, work.srcWritable);
            }
        }
    }

    private static void applyBicubicHint(final Graphics2D g2d, final MethodHandle hintHandle) {
        if (hintHandle != null) {
            try {
                hintHandle.invokeExact((Graphics) g2d);
                return;
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Fall through to explicit bicubic hint.
            }
        }
        g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    }

    private static MethodHandle resolveBicubicHintHandle(final ClassLoader loader) {
        try {
            final Class<?> hintsClass = HostClassCache.load(loader, CLASS_GRAPHICS_HINTS, false);
            final Method m = HostHandleBinder.publicMethod(
                    hintsClass, OptimizationAtlasHostNames.HINTS_METHOD_A, Graphics.class);
            return MethodHandles.lookup().unreflect(m).asType(MethodType.methodType(void.class, Graphics.class));
        } catch (final ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    private static boolean isSrcOverComposite(final Graphics2D g2d) {
        return g2d.getComposite() instanceof AlphaComposite ac && ac.getRule() == AlphaComposite.SRC_OVER;
    }

    private static void rethrowUnchecked(final Throwable t) {
        if (t instanceof RuntimeException rt) {
            throw rt;
        }
        if (t instanceof Error err) {
            throw err;
        }
        throw new IllegalStateException(t);
    }

    record TileWork(
            String modelImageName,
            Object srcWritable,
            BufferedImage srcBi,
            Object cAffine,
            AffineTransform transform,
            DisjointTileWavePlanner.TileBounds bounds,
            boolean exactGrid,
            boolean downscales) {}

    private static final class AtlasHostHandles {
        private final MethodHandle getWidth;
        private final MethodHandle getHeight;
        private final MethodHandle getModelImages;
        private final MethodHandle getName;
        private final MethodHandle getModelSource;
        private final MethodHandle getTextureManager;
        private final MethodHandle getModelImage;
        private final MethodHandle getEntryGuid;
        private final MethodHandle calcTransform;
        private final MethodHandle getFilteredImage;
        private final MethodHandle getModelImageName;
        private final MethodHandle getResourceImage;
        private final MethodHandle getJBufferedImage;
        private final MethodHandle newWritableImage;
        private final Object argbType;
        private final MethodHandle fillWritable;
        private final MethodHandle getGraphics;
        private final MethodHandle unwrapGraphics2D;
        private final MethodHandle enableBicubic;
        private final MethodHandle setUiGTransform;
        private final MethodHandle drawUiGImage;
        private final MethodHandle disposeUiG;
        private final MethodHandle flushWritable;
        private final MethodHandle unwrapProgress;
        private final MethodHandle progressStart;
        private final MethodHandle progressText;
        private final MethodHandle progressStep;
        private final Object helperInstance;
        private final MethodHandle helperDrawTile;
        private final MethodHandle helperEdgeFill;
        private final Object gInstance;
        private final MethodHandle gDrawBuffered;

        private AtlasHostHandles(
                final MethodHandle getWidth,
                final MethodHandle getHeight,
                final MethodHandle getModelImages,
                final MethodHandle getName,
                final MethodHandle getModelSource,
                final MethodHandle getTextureManager,
                final MethodHandle getModelImage,
                final MethodHandle getEntryGuid,
                final MethodHandle calcTransform,
                final MethodHandle getFilteredImage,
                final MethodHandle getModelImageName,
                final MethodHandle getResourceImage,
                final MethodHandle getJBufferedImage,
                final MethodHandle newWritableImage,
                final Object argbType,
                final MethodHandle fillWritable,
                final MethodHandle getGraphics,
                final MethodHandle unwrapGraphics2D,
                final MethodHandle enableBicubic,
                final MethodHandle setUiGTransform,
                final MethodHandle drawUiGImage,
                final MethodHandle disposeUiG,
                final MethodHandle flushWritable,
                final MethodHandle unwrapProgress,
                final MethodHandle progressStart,
                final MethodHandle progressText,
                final MethodHandle progressStep,
                final Object helperInstance,
                final MethodHandle helperDrawTile,
                final MethodHandle helperEdgeFill,
                final Object gInstance,
                final MethodHandle gDrawBuffered) {
            this.getWidth = getWidth;
            this.getHeight = getHeight;
            this.getModelImages = getModelImages;
            this.getName = getName;
            this.getModelSource = getModelSource;
            this.getTextureManager = getTextureManager;
            this.getModelImage = getModelImage;
            this.getEntryGuid = getEntryGuid;
            this.calcTransform = calcTransform;
            this.getFilteredImage = getFilteredImage;
            this.getModelImageName = getModelImageName;
            this.getResourceImage = getResourceImage;
            this.getJBufferedImage = getJBufferedImage;
            this.newWritableImage = newWritableImage;
            this.argbType = argbType;
            this.fillWritable = fillWritable;
            this.getGraphics = getGraphics;
            this.unwrapGraphics2D = unwrapGraphics2D;
            this.enableBicubic = enableBicubic;
            this.setUiGTransform = setUiGTransform;
            this.drawUiGImage = drawUiGImage;
            this.disposeUiG = disposeUiG;
            this.flushWritable = flushWritable;
            this.unwrapProgress = unwrapProgress;
            this.progressStart = progressStart;
            this.progressText = progressText;
            this.progressStep = progressStep;
            this.helperInstance = helperInstance;
            this.helperDrawTile = helperDrawTile;
            this.helperEdgeFill = helperEdgeFill;
            this.gInstance = gInstance;
            this.gDrawBuffered = gDrawBuffered;
        }

        static AtlasHostHandles resolve(final Class<?> atlasClass) {
            try {
                final ClassLoader loader = atlasClass.getClassLoader();
                final MethodHandles.Lookup lookup = MethodHandles.lookup();
                final Class<?> writableClass = HostClassCache.load(loader, CLASS_WRITABLE_IMAGE, false);
                final Class<?> colorTypeClass = HostClassCache.load(loader, CLASS_COLOR_TYPE, false);
                final Field argbField = HostHandleBinder.publicField(colorTypeClass, FIELD_ARGB_TYPE);
                final Object argbType = argbField.get(null);
                final Constructor<?> wiCtor =
                        HostHandleBinder.publicConstructor(writableClass, int.class, int.class, colorTypeClass);

                final Method getModelImagesM =
                        HostHandleBinder.publicMethod(atlasClass, hostSymbol("textureAtlas.getModelImages"));
                final Method getModelSourceM =
                        HostHandleBinder.publicMethod(atlasClass, hostSymbol("textureAtlas.getModelSource"));
                final Class<?> modelSourceClass = getModelSourceM.getReturnType();
                final Method getTexMgrM =
                        HostHandleBinder.publicMethod(modelSourceClass, hostSymbol("modelSource.getTextureManager"));
                final Class<?> texMgrClass = getTexMgrM.getReturnType();

                final Class<?> entryClass =
                        HostClassCache.load(loader, atlasClass.getName() + "$ModelImageEntry", false);
                final Method getEntryGuidM =
                        HostHandleBinder.publicMethod(entryClass, hostSymbol("modelImageEntry.getModelImageGuid"));
                final Method calcTransformM = HostHandleBinder.publicMethod(
                        entryClass, hostSymbol("modelImageEntry.calcModelImageLocalToAtlasTransform"));
                final Method getModelImageM = HostHandleBinder.publicMethod(
                        texMgrClass, hostSymbol("textureManager.getModelImage"), getEntryGuidM.getReturnType());
                final Class<?> modelImageClass = getModelImageM.getReturnType();
                final Method getFilteredM =
                        HostHandleBinder.publicMethod(modelImageClass, hostSymbol("modelImage.getFilteredImage"));
                final Class<?> imgResClass = getFilteredM.getReturnType();
                final Method getResImgM =
                        HostHandleBinder.publicMethod(imgResClass, hostSymbol("imageResource.getImage"));
                final Method getJBufM =
                        HostHandleBinder.publicMethod(writableClass, hostSymbol("writableImage.getJBufferedImage"));
                final Method getGraphicsM =
                        HostHandleBinder.publicMethod(writableClass, hostSymbol("writableImage.getGraphics"));
                final Class<?> uiGClass = getGraphicsM.getReturnType();
                final Class<?> cImageClass = writableClass.getSuperclass();

                final Class<?> progressClass = HostClassCache.load(loader, CLASS_PROGRESS, false);
                final Object progressCompanion = HostHandleBinder.publicField(
                                progressClass, OptimizationAtlasHostNames.PROGRESS_COMPANION)
                        .get(null);
                final Method unwrapM = HostHandleBinder.publicMethod(
                        progressCompanion.getClass(), OptimizationAtlasHostNames.UNWRAP_M, progressClass);

                Class<?> edgeHelperClass = null;
                ReflectiveOperationException lastEdgeHelperError = null;
                for (final String candidate : OptimizationAtlasHostNames.classEdgeHelperValues()) {
                    try {
                        final Class<?> resolved = HostClassCache.load(loader, candidate, false);
                        HostHandleBinder.publicMethod(
                                resolved,
                                OptimizationAtlasHostNames.EDGE_HELPER_METHOD_A,
                                writableClass,
                                uiGClass,
                                writableClass,
                                int.class,
                                int.class,
                                boolean.class);
                        edgeHelperClass = resolved;
                        break;
                    } catch (final ClassNotFoundException | NoSuchMethodException missing) {
                        lastEdgeHelperError = missing;
                    }
                }
                if (edgeHelperClass == null) {
                    throw lastEdgeHelperError != null
                            ? lastEdgeHelperError
                            : new ClassNotFoundException("No reviewed edge helper class found");
                }
                final Object helperInstance = HostHandleBinder.publicField(
                                edgeHelperClass, OptimizationAtlasHostNames.HELPER_INSTANCE)
                        .get(null);
                final Method helperDrawM = HostHandleBinder.publicMethod(
                        edgeHelperClass,
                        OptimizationAtlasHostNames.EDGE_HELPER_METHOD_A,
                        writableClass,
                        uiGClass,
                        writableClass,
                        int.class,
                        int.class,
                        boolean.class);
                final Method helperEdgeM = HostHandleBinder.publicMethod(
                        edgeHelperClass, OptimizationAtlasHostNames.HELPER_EDGE_M, BufferedImage.class, int.class);

                Class<?> gClass = null;
                for (final String candidate : List.of(
                        OptimizationAtlasHostNames.recursiveActionHostClassDefault(),
                        OptimizationAtlasHostNames.recursiveActionHostClass2Default(),
                        OptimizationAtlasHostNames.recursiveActionHostClass3Default())) {
                    try {
                        final Class<?> c = HostClassCache.load(loader, candidate, false);
                        HostHandleBinder.publicMethod(
                                c,
                                OptimizationAtlasHostNames.C_METHOD_A,
                                BufferedImage.class,
                                Graphics.class,
                                BufferedImage.class,
                                int.class,
                                int.class,
                                double.class,
                                boolean.class);
                        gClass = c;
                        break;
                    } catch (final ClassNotFoundException | NoSuchMethodException ignored) {
                        // Try next version candidate.
                    }
                }
                final Object gInstance = gClass != null
                        ? HostHandleBinder.publicField(gClass, OptimizationAtlasHostNames.G_INSTANCE)
                                .get(null)
                        : null;
                final Method gDrawM = gClass != null
                        ? HostHandleBinder.publicMethod(
                                gClass,
                                OptimizationAtlasHostNames.G_DRAW_M,
                                BufferedImage.class,
                                Graphics.class,
                                BufferedImage.class,
                                int.class,
                                int.class,
                                double.class,
                                boolean.class)
                        : null;

                final MethodType objToInt = MethodType.methodType(int.class, Object.class);
                final MethodType objToObj = MethodType.methodType(Object.class, Object.class);
                final MethodType objToStr = MethodType.methodType(String.class, Object.class);
                final MethodType objToVoid = MethodType.methodType(void.class, Object.class);
                final MethodType objObjToObj = MethodType.methodType(Object.class, Object.class, Object.class);
                final MethodType objObjToVoid = MethodType.methodType(void.class, Object.class, Object.class);
                final MethodType objIntToVoid = MethodType.methodType(void.class, Object.class, int.class);

                return new AtlasHostHandles(
                        lookup.unreflect(HostHandleBinder.publicMethod(atlasClass, hostSymbol("textureAtlas.getWidth")))
                                .asType(objToInt),
                        lookup.unreflect(
                                        HostHandleBinder.publicMethod(atlasClass, hostSymbol("textureAtlas.getHeight")))
                                .asType(objToInt),
                        lookup.unreflect(getModelImagesM).asType(objToObj),
                        lookup.unreflect(HostHandleBinder.publicMethod(atlasClass, hostSymbol("textureAtlas.getName")))
                                .asType(objToStr),
                        lookup.unreflect(getModelSourceM).asType(objToObj),
                        lookup.unreflect(getTexMgrM).asType(objToObj),
                        lookup.unreflect(getModelImageM).asType(objObjToObj),
                        lookup.unreflect(getEntryGuidM).asType(objToObj),
                        lookup.unreflect(calcTransformM).asType(objToObj),
                        lookup.unreflect(getFilteredM).asType(objToObj),
                        lookup.unreflect(HostHandleBinder.publicMethod(
                                        modelImageClass, hostSymbol("modelImage.getName")))
                                .asType(objToStr),
                        lookup.unreflect(getResImgM).asType(objToObj),
                        lookup.unreflect(getJBufM).asType(MethodType.methodType(BufferedImage.class, Object.class)),
                        lookup.unreflectConstructor(wiCtor)
                                .asType(MethodType.methodType(Object.class, int.class, int.class, Object.class)),
                        argbType,
                        lookup.unreflect(HostHandleBinder.publicMethod(
                                        writableClass, hostSymbol("writableImage.fill"), int.class))
                                .asType(objIntToVoid),
                        lookup.unreflect(getGraphicsM).asType(objToObj),
                        lookup.unreflect(HostHandleBinder.publicMethod(
                                        uiGClass, OptimizationAtlasHostNames.UI_G_METHOD_A))
                                .asType(MethodType.methodType(Graphics2D.class, Object.class)),
                        lookup.unreflect(HostHandleBinder.publicMethod(
                                        uiGClass, OptimizationAtlasHostNames.UI_G_METHOD_E))
                                .asType(objToVoid),
                        lookup.unreflect(HostHandleBinder.publicMethod(
                                        uiGClass,
                                        OptimizationAtlasHostNames.UI_G_METHOD_A2,
                                        calcTransformM.getReturnType()))
                                .asType(objObjToVoid),
                        lookup.unreflect(HostHandleBinder.publicMethod(
                                        uiGClass,
                                        OptimizationAtlasHostNames.UI_G_METHOD_A3,
                                        cImageClass,
                                        int.class,
                                        int.class))
                                .asType(MethodType.methodType(
                                        void.class, Object.class, Object.class, int.class, int.class)),
                        lookup.unreflect(HostHandleBinder.publicMethod(
                                        uiGClass, OptimizationAtlasHostNames.UI_G_METHOD_D))
                                .asType(objToVoid),
                        lookup.unreflect(
                                        HostHandleBinder.publicMethod(writableClass, hostSymbol("writableImage.flush")))
                                .asType(objToVoid),
                        lookup.unreflect(unwrapM).bindTo(progressCompanion).asType(objToObj),
                        lookup.unreflect(HostHandleBinder.publicMethod(
                                        progressClass,
                                        OptimizationAtlasHostNames.PROGRESS_METHOD_A,
                                        int.class,
                                        String.class,
                                        boolean.class))
                                .asType(MethodType.methodType(
                                        void.class, Object.class, int.class, String.class, boolean.class)),
                        lookup.unreflect(HostHandleBinder.publicMethod(
                                        progressClass, OptimizationAtlasHostNames.PROGRESS_METHOD_A2, String.class))
                                .asType(MethodType.methodType(void.class, Object.class, String.class)),
                        lookup.unreflect(HostHandleBinder.publicMethod(
                                        progressClass, OptimizationAtlasHostNames.PROGRESS_METHOD_B2, int.class))
                                .asType(objIntToVoid),
                        helperInstance,
                        lookup.unreflect(helperDrawM)
                                .asType(MethodType.methodType(
                                        void.class,
                                        Object.class,
                                        Object.class,
                                        Object.class,
                                        Object.class,
                                        int.class,
                                        int.class,
                                        boolean.class)),
                        lookup.unreflect(helperEdgeM)
                                .asType(MethodType.methodType(
                                        void.class, Object.class, BufferedImage.class, int.class)),
                        gInstance,
                        gDrawM != null
                                ? lookup.unreflect(gDrawM)
                                        .asType(MethodType.methodType(
                                                void.class,
                                                Object.class,
                                                BufferedImage.class,
                                                Graphics.class,
                                                BufferedImage.class,
                                                int.class,
                                                int.class,
                                                double.class,
                                                boolean.class))
                                : null);
            } catch (final ReflectiveOperationException | LinkageError failure) {
                return null;
            }
        }

        int getWidth(final Object atlas) throws Throwable {
            return (int) getWidth.invokeExact(atlas);
        }

        int getHeight(final Object atlas) throws Throwable {
            return (int) getHeight.invokeExact(atlas);
        }

        List<?> getModelImages(final Object atlas) throws Throwable {
            final Object list = getModelImages.invokeExact(atlas);
            return list instanceof List<?> raw ? raw : Collections.emptyList();
        }

        String getAtlasName(final Object atlas) throws Throwable {
            return (String) getName.invokeExact(atlas);
        }

        Object getModelSource(final Object atlas) throws Throwable {
            return getModelSource.invokeExact(atlas);
        }

        Object getTextureManager(final Object modelSource) throws Throwable {
            return getTextureManager.invokeExact(modelSource);
        }

        Object getEntryGuid(final Object entry) throws Throwable {
            return getEntryGuid.invokeExact(entry);
        }

        Object getModelImage(final Object textureManager, final Object guid) throws Throwable {
            return getModelImage.invokeExact(textureManager, guid);
        }

        String getModelImageName(final Object modelImage) throws Throwable {
            return (String) getModelImageName.invokeExact(modelImage);
        }

        Object calcTransform(final Object entry) throws Throwable {
            return calcTransform.invokeExact(entry);
        }

        Object getFilteredImage(final Object modelImage) throws Throwable {
            return getFilteredImage.invokeExact(modelImage);
        }

        Object getResourceImage(final Object imageResource) throws Throwable {
            return getResourceImage.invokeExact(imageResource);
        }

        BufferedImage getJBufferedImage(final Object writable) throws Throwable {
            return writable == null ? null : (BufferedImage) getJBufferedImage.invokeExact(writable);
        }

        Object newWritableImage(final int w, final int h) throws Throwable {
            return newWritableImage.invokeExact(w, h, argbType);
        }

        void fillWritableImage(final Object writable, final int color) throws Throwable {
            fillWritable.invokeExact(writable, color);
        }

        Object getWritableGraphics(final Object writable) throws Throwable {
            return getGraphics.invokeExact(writable);
        }

        Graphics2D unwrapGraphics2D(final Object uiG) throws Throwable {
            return (Graphics2D) unwrapGraphics2D.invokeExact(uiG);
        }

        void enableBicubic(final Object uiG) throws Throwable {
            enableBicubic.invokeExact(uiG);
        }

        void setUiGTransform(final Object uiG, final Object cAffine) throws Throwable {
            setUiGTransform.invokeExact(uiG, cAffine);
        }

        void invokeUiGDrawImage(final Object uiG, final Object writable) throws Throwable {
            drawUiGImage.invokeExact(uiG, writable, 0, 0);
        }

        void disposeUiG(final Object uiG) {
            try {
                disposeUiG.invokeExact(uiG);
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort graphics disposal.
            }
        }

        void flushSafely(final Object writable) {
            if (writable == null) {
                return;
            }
            try {
                flushWritable.invokeExact(writable);
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort cleanup on abort.
            }
        }

        Object unwrapProgress(final Object progress) throws Throwable {
            return unwrapProgress.invokeExact(progress);
        }

        void progressStart(final Object progress, final int max, final String title) throws Throwable {
            progressStart.invokeExact(progress, max, title, false);
        }

        void progressText(final Object progress, final String text) throws Throwable {
            progressText.invokeExact(progress, text);
        }

        void progressStep(final Object progress, final int steps) throws Throwable {
            progressStep.invokeExact(progress, steps);
        }

        void invokeHostHelperDraw(final Object dstWi, final Object uiG, final Object srcWi) throws Throwable {
            helperDrawTile.invokeExact(helperInstance, dstWi, uiG, srcWi, 0, 0, true);
        }

        void invokeHostEdgeFill(final BufferedImage img, final int dist) throws Throwable {
            helperEdgeFill.invokeExact(helperInstance, img, dist);
        }

        void invokeHostDrawViaG(
                final BufferedImage dst,
                final Graphics2D g2d,
                final BufferedImage src,
                final double threshold,
                final boolean edgeFill)
                throws Throwable {
            if (gDrawBuffered != null && gInstance != null) {
                gDrawBuffered.invokeExact(gInstance, dst, (Graphics) g2d, src, 0, 0, threshold, edgeFill);
            } else {
                g2d.drawImage(src, 0, 0, null);
            }
        }
    }
}
