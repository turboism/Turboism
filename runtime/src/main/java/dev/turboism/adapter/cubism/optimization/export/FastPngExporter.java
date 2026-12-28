package dev.turboism.adapter.cubism.optimization.export;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.DownscaleFastOp;
import dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp;
import dev.turboism.adapter.cubism.optimization.FastPngEncoder;
import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.adapter.cubism.optimization.PreparedPngExportHook;
import dev.turboism.adapter.cubism.optimization.RuntimeExportScope;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/**
 * Coordinates parallel per-page atlas downscaling, edge processing, and lossless PNG encoding.
 *
 * <p>Renders every exported atlas page while leaving path formatting, JSON metadata, and ordering
 * entirely in the host's control. Two further contracts hold here:</p>
 *
 * <ul>
 *   <li>Clean atlas pages start rendering before the MOC3 build, so PNG encoding overlaps it. The
 *       speculative payload is used only when the exported pages are the same image instances.</li>
 *   <li>Prepared payloads reach {@code exporter.b$a.a} as the page byte array itself, so a page never
 *       crosses a {@code ByteArrayOutputStream} buffer or its defensive copy.</li>
 * </ul>
 */
public final class FastPngExporter {

    private static final int EDGE_CLEAN_RADIUS = 3;
    private static final int EDGE_EXTEND_THRESHOLD = 8;
    private static final int SCALE_ONE = 1;
    private static final int MIN_EDGE_EXTEND_DIMENSION = 2;
    private static final int NO_PADDING = 0;
    private static final int MAX_POOL_THREADS = 8;
    private static final int MIN_PARALLEL_PAGES = 2;
    private static final int WORK_QUEUE_CAPACITY = 256;
    private static final Duration WORKER_IDLE_KEEP_ALIVE = Duration.ofSeconds(30L);
    private static final String WORKER_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-png-export";
    private static final String DIALOG_SETTING_TYPE =
            "com.live2d.cubism.doc.model.exporter.CModelExportSettingDialogData";
    private static final String TEXTURE_SCALE_METHOD =
            hostSymbol("cModelExportSettingDialogData.getExportTextureScale");
    private static final String TO_MOC_SETTING_METHOD = hostSymbol("cModelExportSettingDialogData.toMocSetting");
    private static final String EXTEND_EDGE_METHOD = hostSymbol("mocExportSetting.getEnableExtendEdgeColor");
    private static final String PAGE_IMAGE_METHOD = hostSymbol("writableImage.getJBufferedImage");
    private static final String PAGE_WRITE_METHOD = hostSymbol("cWritableImage.writeImageAsPng");
    private static final ExecutorService WORKER_POOL = createWorkerPool();
    private static final ExportByteBudget DEFAULT_BUDGET = ExportByteBudget.createDefault();
    private static final BufferedImage[] SPECULATIVE_MATCHED = new BufferedImage[0];

    private static final ThreadLocal<PreparedBatch> ACTIVE_BATCH = new ThreadLocal<>();
    private static final ThreadLocal<SpeculativeBatch> SPECULATIVE_BATCH = new ThreadLocal<>();

    private static volatile ExportHandles cachedHandles;
    private static volatile ContractHandles cachedContract;
    private static volatile WritableHandles cachedWritable;

    static {
        PreparedPngExportHook.registerPreparedPngConsumer(FastPngExporter::tryConsumePreparedPng);
    }

    private FastPngExporter() {}

    /**
     * Starts speculative clean-atlas PNG encoding so it overlaps the MOC3 build of this export.
     *
     * <p>Returns immediately and never fails the export: any host shape this code cannot resolve
     * leaves no speculative state behind, and {@link #enterAndPrepare} then renders inline.</p>
     *
     * @param sourceModel source {@code CModelSource} that the export clones for texture extraction
     * @param exportManager host {@code exporter.b} that owns the pending export settings
     */
    public static void prestartFromSourceModel(final Object sourceModel, final Object exportManager) {
        prestartFromSourceModel(sourceModel, exportManager, WORKER_POOL);
    }

    static void prestartFromSourceModel(
            final Object sourceModel, final Object exportManager, final ExecutorService executor) {
        prestartFromSourceModel(sourceModel, exportManager, executor, DEFAULT_BUDGET);
    }

    static void prestartFromSourceModel(
            final Object sourceModel,
            final Object exportManager,
            final ExecutorService executor,
            final ExportByteBudget budget) {
        if (sourceModel == null || exportManager == null || ACTIVE_BATCH.get() != null) {
            return;
        }
        cancelSpeculative();
        if (Thread.currentThread().isInterrupted()) {
            return;
        }
        try {
            final ContractHandles contract = resolveContractHandles(exportManager.getClass());
            final Object dialogData = HostHandleBinder.invokeMethod(contract.getSetting, exportManager);
            if (dialogData == null) {
                return;
            }
            final int scale = (int) HostHandleBinder.invokeMethod(contract.getTextureScale, dialogData);
            if (scale < SCALE_ONE) {
                return;
            }
            final Object mocSetting = HostHandleBinder.invokeMethod(contract.toMocSetting, dialogData);
            if (mocSetting == null) {
                return;
            }
            final boolean extendEdgeColor =
                    (boolean) HostHandleBinder.invokeMethod(contract.getEnableExtendEdgeColor, mocSetting);
            final BufferedImage[] sources = RuntimeExportScope.tryCaptureCleanAtlasImages(sourceModel);
            if (sources == null) {
                return;
            }
            final ExecutorService targetExecutor = executor != null ? executor : WORKER_POOL;
            final ExportByteBudget targetBudget = budget != null ? budget : DEFAULT_BUDGET;
            final ExportByteBudget.BudgetPhase speculativePhase = targetBudget.newSpeculativePhase();
            SPECULATIVE_BATCH.set(new SpeculativeBatch(
                    sources,
                    scale,
                    extendEdgeColor,
                    submitPages(targetExecutor, sources, scale, extendEdgeColor, targetBudget, speculativePhase),
                    speculativePhase));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            cancelSpeculative();
        }
    }

    /**
     * Pre-decodes and concurrently renders/encodes PNG payloads for all atlas pages if eligible.
     *
     * <p>Joins the speculative payload started by {@link #prestartFromSourceModel(Object, Object)}
     * only when every exported page is the same image instance and the export settings match.
     * When no speculative batch matches, each page decodes and encodes end-to-end on one worker
     * task so slow pages never block faster pages from starting PNG encoding.</p>
     *
     * @param exportPack host export bundle containing textures and {@code CMocExportSetting}
     * @param scale integer downscale factor ({@code >= 1})
     * @param writeTextures whether the current export call emits texture PNGs
     */
    public static void enterAndPrepare(final Object exportPack, final int scale, final boolean writeTextures) {
        enterAndPrepare(exportPack, scale, writeTextures, WORKER_POOL);
    }

    static void enterAndPrepare(
            final Object exportPack, final int scale, final boolean writeTextures, final ExecutorService executor) {
        enterAndPrepare(exportPack, scale, writeTextures, executor, DEFAULT_BUDGET);
    }

    static void enterAndPrepare(
            final Object exportPack,
            final int scale,
            final boolean writeTextures,
            final ExecutorService executor,
            final ExportByteBudget budget) {
        if (ACTIVE_BATCH.get() != null) {
            return;
        }
        final PreparedBatch batch = new PreparedBatch();
        ACTIVE_BATCH.set(batch);
        final SpeculativeBatch speculative = SPECULATIVE_BATCH.get();
        SPECULATIVE_BATCH.remove();
        boolean speculativeConsumed = false;
        try {
            if (!writeTextures || exportPack == null || scale <= 0) {
                return;
            }
            if (Thread.interrupted()) {
                throw new InterruptedException("PNG export preparation interrupted");
            }
            final ExportHandles h = resolveHandles(exportPack.getClass());
            final Object listObj = HostHandleBinder.invokeMethod(h.getTextureResources, exportPack);
            if (!(listObj instanceof List<?> resources) || resources.isEmpty()) {
                return;
            }
            final Object setting = HostHandleBinder.invokeMethod(h.getSetting, exportPack);
            final boolean extendEdgeColor =
                    (boolean) HostHandleBinder.invokeMethod(h.getEnableExtendEdgeColor, setting);
            final ExportByteBudget targetBudget = budget != null ? budget : DEFAULT_BUDGET;

            final BufferedImage[] prefetched = tryMatchSpeculative(speculative, h, resources, scale, extendEdgeColor);
            if (prefetched == SPECULATIVE_MATCHED) {
                // Immediately unlock full export budget for waiting speculative workers once MOC3 build finishes.
                speculative.promoteToFullBudget();
                final byte[][] speculativePages = speculative.tryJoin();
                if (speculativePages != null) {
                    speculativeConsumed = true;
                    batch.pages = speculativePages;
                    batch.cursor = 0;
                    return;
                }
                cancel(speculative);
                if (Thread.currentThread().isInterrupted()) {
                    batch.pages = null;
                    return;
                }
                final ExecutorService targetExecutor = executor != null ? executor : WORKER_POOL;
                batch.pages = renderResourcesInParallel(
                        targetExecutor, h, resources, speculative.sources, scale, extendEdgeColor, targetBudget);
            } else {
                cancel(speculative);
                final ExecutorService targetExecutor = executor != null ? executor : WORKER_POOL;
                batch.pages = renderResourcesInParallel(
                        targetExecutor, h, resources, prefetched, scale, extendEdgeColor, targetBudget);
            }
            batch.cursor = 0;
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            batch.pages = null;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            batch.pages = null;
        } finally {
            if (!speculativeConsumed) {
                cancel(speculative);
            }
        }
    }

    /**
     * Releases any prepared or speculative page payloads held for the current export invocation.
     */
    public static void exit() {
        ACTIVE_BATCH.remove();
        cancelSpeculative();
    }

    /**
     * Returns whether the current export page slot has a pre-encoded PNG ready on this thread.
     *
     * @return {@code true} when intermediate downscale/edge work should be skipped for this page
     */
    public static boolean isCurrentPagePrepared() {
        final PreparedBatch batch = ACTIVE_BATCH.get();
        return batch != null
                && batch.pages != null
                && batch.cursor < batch.pages.length
                && batch.pages[batch.cursor] != null;
    }

    /**
     * Writes the pre-encoded PNG payload for the active page slot if available.
     *
     * @param output target stream from {@code CWritableImage.writeImageAsPng}
     * @return {@code true} if the prepared payload was written, {@code false} for fallback
     * @throws IOException if writing to {@code output} fails
     */
    public static boolean tryConsumePreparedPng(final OutputStream output) throws IOException {
        final PreparedBatch batch = ACTIVE_BATCH.get();
        if (batch == null || batch.suppressPreparedConsume) {
            return false;
        }
        final byte[] encoded = tryTakePreparedPngBytes();
        if (encoded == null) {
            return false;
        }
        output.write(encoded);
        return true;
    }

    /**
     * Hands one exported atlas page to the caller without an intermediate stream.
     *
     * <p>Replaces {@code CWritableImage.writeImageAsPng(OutputStream)} inside
     * {@code exporter.b$a.a}. A prepared page becomes the page byte array itself, so the payload
     * never enters the caller's {@code ByteArrayOutputStream}.</p>
     *
     * @param writable host {@code CWritableImage} of the page
     * @param output stream owned by the export method, written only by the fallback path
     */
    public static void writeExportPagePng(final Object writable, final OutputStream output) {
        final PreparedBatch batch = ACTIVE_BATCH.get();
        if (batch == null) {
            writeHostPng(writable, output);
            return;
        }
        final byte[] prepared = tryTakePreparedPngBytes();
        if (prepared != null) {
            batch.pendingBytes = prepared;
            return;
        }
        final byte[] encoded = encodePageDirectly(writable);
        if (encoded != null) {
            batch.pendingBytes = encoded;
            return;
        }
        batch.suppressPreparedConsume = true;
        try {
            writeHostPng(writable, output);
        } finally {
            batch.suppressPreparedConsume = false;
        }
    }

    /**
     * Takes the pre-encoded PNG of the current page slot and advances the slot cursor.
     *
     * @return prepared PNG bytes, or {@code null} when the slot is absent or cannot be encoded
     */
    public static byte[] tryTakePreparedPngBytes() {
        final PreparedBatch batch = ACTIVE_BATCH.get();
        if (batch == null || batch.pages == null || batch.cursor >= batch.pages.length) {
            return null;
        }
        final byte[] encoded = batch.pages[batch.cursor];
        batch.pages[batch.cursor] = null;
        batch.cursor++;
        return encoded;
    }

    /**
     * Hands over the PNG payload of the current page without a second copy.
     *
     * <p>Replaces {@code ByteArrayOutputStream.toByteArray()} inside {@code exporter.b$a.a}. The
     * prepared payload wins because the caller's stream stays empty.</p>
     *
     * @param stream stream written by the unpatched page path
     * @return prepared payload when available, otherwise the stream contents
     */
    public static byte[] finishPngByteArray(final ByteArrayOutputStream stream) {
        final PreparedBatch batch = ACTIVE_BATCH.get();
        if (batch != null && batch.pendingBytes != null) {
            final byte[] prepared = batch.pendingBytes;
            batch.pendingBytes = null;
            return prepared;
        }
        return stream.toByteArray();
    }

    /**
     * Renders and encodes one atlas page for the requested export settings.
     *
     * @param source source page image, must be a plain {@code TYPE_INT_ARGB} raster to be encoded
     * @param scale integer downscale factor ({@code >= 1})
     * @param extendEdgeColor whether the host extends edge color instead of cleaning sprite edges
     * @return encoded PNG payload, or {@code null} when the host fallback must run for this page
     * @throws IOException if PNG serialization fails
     */
    static byte[] renderAndEncodePage(final BufferedImage source, final int scale, final boolean extendEdgeColor)
            throws IOException {
        return renderAndEncodePage(source, scale, extendEdgeColor, true, false);
    }

    static byte[] renderAndEncodePage(
            final BufferedImage source,
            final int scale,
            final boolean extendEdgeColor,
            final boolean allowInnerParallel,
            final boolean checkInterrupt)
            throws IOException {
        try {
            return renderAndEncodePage(
                    source, scale, extendEdgeColor, allowInnerParallel, checkInterrupt, DEFAULT_BUDGET, null);
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    static byte[] renderAndEncodePage(
            final BufferedImage source,
            final int scale,
            final boolean extendEdgeColor,
            final boolean allowInnerParallel,
            final boolean checkInterrupt,
            final ExportByteBudget budget,
            final ExportByteBudget.BudgetPhase budgetPhase)
            throws IOException, InterruptedException {
        final int[] srcPixels = FastPngEncoder.extractIntArgbData(source);
        if (srcPixels == null) {
            return null;
        }
        if (checkInterrupt && Thread.currentThread().isInterrupted()) {
            return null;
        }
        final int srcW = source.getWidth();
        final int srcH = source.getHeight();

        final int dstW = scale == SCALE_ONE ? srcW : (srcW / scale) + (srcW % scale != 0 ? 1 : 0);
        final int dstH = scale == SCALE_ONE ? srcH : (srcH / scale) + (srcH % scale != 0 ? 1 : 0);

        final ExportByteBudget.Permit permit;
        if (budget != null) {
            final long estimatedBytes = ExportByteBudget.estimatePageBytes(dstW, dstH, scale, extendEdgeColor);
            permit = checkInterrupt
                    ? budget.acquireInterruptibly(estimatedBytes, budgetPhase)
                    : budget.acquireUninterruptibly(estimatedBytes, budgetPhase);
        } else {
            permit = null;
        }
        try {
            if (checkInterrupt && Thread.currentThread().isInterrupted()) {
                return null;
            }
            // Enable inner strip and op parallelism whenever the budget serializes this page exclusively.
            final boolean effectiveInnerParallel = allowInnerParallel || (permit != null && permit.isExclusive());
            if (extendEdgeColor && dstW >= MIN_EDGE_EXTEND_DIMENSION && dstH >= MIN_EDGE_EXTEND_DIMENSION) {
                final int[] working = new int[dstW * dstH];
                if (scale == SCALE_ONE) {
                    System.arraycopy(srcPixels, 0, working, 0, working.length);
                } else {
                    DownscaleFastOp.downscaleBox(
                            scale,
                            srcPixels,
                            srcW,
                            srcH,
                            working,
                            dstW,
                            dstH,
                            NO_PADDING,
                            effectiveInnerParallel,
                            checkInterrupt);
                }
                if (checkInterrupt && Thread.currentThread().isInterrupted()) {
                    return null;
                }
                if (!EdgeExtendFastOp.extendEdgeColorPixels(
                        working, dstW, dstH, EDGE_EXTEND_THRESHOLD, null, effectiveInnerParallel, checkInterrupt)) {
                    return null;
                }
                if (checkInterrupt && Thread.currentThread().isInterrupted()) {
                    return null;
                }
                return FastPngEncoder.encodeArgbToBytes(working, dstW, dstH, effectiveInnerParallel, checkInterrupt);
            }

            final int[] inputPixels = prepareInputPixels(
                    srcPixels, srcW, srcH, dstW, dstH, scale, effectiveInnerParallel, checkInterrupt);
            if (inputPixels == null) {
                return null;
            }
            if (extendEdgeColor) {
                return FastPngEncoder.encodeArgbToBytes(
                        inputPixels, dstW, dstH, effectiveInnerParallel, checkInterrupt);
            }

            return encodeCleanedWhitePage(inputPixels, dstW, dstH, effectiveInnerParallel, checkInterrupt);
        } finally {
            if (permit != null) {
                permit.release();
            }
        }
    }

    private static int[] prepareInputPixels(
            final int[] srcPixels,
            final int srcW,
            final int srcH,
            final int dstW,
            final int dstH,
            final int scale,
            final boolean allowInnerParallel,
            final boolean checkInterrupt) {
        if (scale == SCALE_ONE) {
            return srcPixels;
        }
        final int[] downscaled = new int[dstW * dstH];
        DownscaleFastOp.downscaleBox(
                scale, srcPixels, srcW, srcH, downscaled, dstW, dstH, NO_PADDING, allowInnerParallel, checkInterrupt);
        if (checkInterrupt && Thread.currentThread().isInterrupted()) {
            return null;
        }
        return downscaled;
    }

    private static byte[] encodeCleanedWhitePage(
            final int[] inputPixels,
            final int width,
            final int height,
            final boolean allowInnerParallel,
            final boolean checkInterrupt)
            throws IOException {
        final EdgeCleanFastOp.WhiteBandPlan plan =
                EdgeCleanFastOp.prepareWhiteBandPlan(inputPixels, width, height, EDGE_CLEAN_RADIUS);
        final int[] parallelStripBounds =
                allowInnerParallel ? plan.computeAlignedStripBounds(FastPngEncoder.targetStripCount()) : null;
        return FastPngEncoder.encodeRgbaToBytes(
                width,
                height,
                (yStart, yEnd) -> createWhiteBandRowEncoder(plan, width, yStart, yEnd, checkInterrupt),
                parallelStripBounds,
                allowInnerParallel,
                checkInterrupt);
    }

    private static FastPngEncoder.RowEncoder createWhiteBandRowEncoder(
            final EdgeCleanFastOp.WhiteBandPlan plan,
            final int width,
            final int yStart,
            final int yEnd,
            final boolean checkInterrupt) {
        final int maxBandRows = plan.maxBandRowsInRange(yStart, yEnd);
        final EdgeCleanFastOp.WhiteBandScratch scratch = plan.createScratch(maxBandRows);
        final int[] bandOut = new int[maxBandRows * width];
        final boolean resetTailScratch = plan.usesBandedMedianReset();
        return new FastPngEncoder.RowEncoder() {
            private int bandStart = -1;
            private int bandEnd = -1;

            @Override
            public void encodeRow(final int y, final byte[] row) {
                if (y >= bandEnd || y < bandStart) {
                    bandStart = y;
                    bandEnd = plan.nextBandEnd(y, yEnd);
                    final Thread interruptTarget = checkInterrupt ? Thread.currentThread() : null;
                    plan.cleanBand(bandStart, bandEnd, bandOut, scratch, resetTailScratch, interruptTarget);
                    if (interruptTarget != null && interruptTarget.isInterrupted()) {
                        return;
                    }
                }
                FastPngEncoder.encodeArgbSubFilteredRow(bandOut, (y - bandStart) * width, width, row);
            }
        };
    }

    private static BufferedImage[] tryMatchSpeculative(
            final SpeculativeBatch speculative,
            final ExportHandles handles,
            final List<?> resources,
            final int scale,
            final boolean extendEdgeColor)
            throws Exception {
        if (speculative == null || !speculative.matchesConfig(resources.size(), scale, extendEdgeColor)) {
            return null;
        }
        final int count = resources.size();
        final BufferedImage[] prefetched = new BufferedImage[count];
        final IdentityHashMap<Object, BufferedImage> decodedCache = new IdentityHashMap<>(count);
        for (int i = 0; i < count; i++) {
            if (Thread.interrupted()) {
                throw new InterruptedException("PNG export speculative validation interrupted");
            }
            final Object res = resources.get(i);
            final BufferedImage source;
            if (res != null && decodedCache.containsKey(res)) {
                source = decodedCache.get(res);
            } else {
                source = decodeResourceImage(handles, res);
                if (res != null) {
                    decodedCache.put(res, source);
                }
            }
            prefetched[i] = source;
            if (!speculative.matchesPage(i, source)) {
                return prefetched;
            }
        }
        return SPECULATIVE_MATCHED;
    }

    private static BufferedImage decodeResourceImage(final ExportHandles handles, final Object resource)
            throws Exception {
        if (resource == null) {
            return null;
        }
        final Object wi = HostHandleBinder.invokeMethod(handles.resGetImage, resource);
        final Object buf = wi == null ? null : HostHandleBinder.invokeMethod(handles.wiGetBufferedImage, wi);
        return buf instanceof BufferedImage bi ? bi : null;
    }

    private static byte[] decodeAndEncodePage(
            final ExportHandles handles,
            final Object resource,
            final BufferedImage prefetchedSource,
            final int scale,
            final boolean extendEdgeColor,
            final boolean allowInnerParallel,
            final ExportByteBudget budget)
            throws Exception {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("PNG export page decode interrupted");
        }
        final BufferedImage source =
                prefetchedSource != null ? prefetchedSource : decodeResourceImage(handles, resource);
        return renderAndEncodePageChecked(source, scale, extendEdgeColor, allowInnerParallel, budget, null);
    }

    private static byte[] renderAndEncodePageChecked(
            final BufferedImage source,
            final int scale,
            final boolean extendEdgeColor,
            final boolean allowInnerParallel,
            final ExportByteBudget budget,
            final ExportByteBudget.BudgetPhase budgetPhase)
            throws IOException, InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("PNG export page encode interrupted");
        }
        final byte[] encoded =
                renderAndEncodePage(source, scale, extendEdgeColor, allowInnerParallel, true, budget, budgetPhase);
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("PNG export page encode interrupted");
        }
        return encoded;
    }

    private static int countDistinctPages(final BufferedImage[] sources) {
        if (sources.length < MIN_PARALLEL_PAGES) {
            return sources.length == 1 && sources[0] != null ? 1 : 0;
        }
        final IdentityHashMap<BufferedImage, Boolean> unique = new IdentityHashMap<>(sources.length);
        for (final BufferedImage page : sources) {
            if (page != null) {
                unique.put(page, Boolean.TRUE);
                if (unique.size() >= MIN_PARALLEL_PAGES) {
                    return unique.size();
                }
            }
        }
        return unique.size();
    }

    private static int countDistinctResources(final List<?> resources) {
        if (resources.size() < MIN_PARALLEL_PAGES) {
            return resources.size() == 1 && resources.get(0) != null ? 1 : 0;
        }
        final IdentityHashMap<Object, Boolean> unique = new IdentityHashMap<>(resources.size());
        for (final Object resource : resources) {
            if (resource != null) {
                unique.put(resource, Boolean.TRUE);
                if (unique.size() >= MIN_PARALLEL_PAGES) {
                    return unique.size();
                }
            }
        }
        return unique.size();
    }

    private static List<Future<byte[]>> submitPages(
            final ExecutorService executor,
            final BufferedImage[] sources,
            final int scale,
            final boolean extendEdgeColor,
            final ExportByteBudget budget,
            final ExportByteBudget.BudgetPhase budgetPhase) {
        final boolean allowInnerParallel = countDistinctPages(sources) < MIN_PARALLEL_PAGES;
        final List<Future<byte[]>> pageFutures = new ArrayList<>(sources.length);
        final List<Future<byte[]>> submittedFutures = new ArrayList<>(sources.length);
        final IdentityHashMap<BufferedImage, Future<byte[]>> deduplicated = new IdentityHashMap<>(sources.length);
        boolean completed = false;
        try {
            for (final BufferedImage page : sources) {
                if (page != null) {
                    final Future<byte[]> existing = deduplicated.get(page);
                    if (existing != null) {
                        pageFutures.add(existing);
                        continue;
                    }
                }
                final Future<byte[]> future = executor.submit(() -> renderAndEncodePageChecked(
                        page, scale, extendEdgeColor, allowInnerParallel, budget, budgetPhase));
                submittedFutures.add(future);
                pageFutures.add(future);
                if (page != null) {
                    deduplicated.put(page, future);
                }
            }
            completed = true;
            return pageFutures;
        } finally {
            if (!completed) {
                cancelIncomplete(submittedFutures);
            }
        }
    }

    private static byte[][] renderResourcesInParallel(
            final ExecutorService executor,
            final ExportHandles handles,
            final List<?> resources,
            final BufferedImage[] prefetched,
            final int scale,
            final boolean extendEdgeColor,
            final ExportByteBudget budget)
            throws Exception {
        final int count = resources.size();
        final byte[][] pages = new byte[count][];
        if (countDistinctResources(resources) < MIN_PARALLEL_PAGES) {
            if (Thread.interrupted()) {
                throw new InterruptedException("PNG export interrupted");
            }
            Object decodedResource = null;
            byte[] decodedBytes = null;
            for (int i = 0; i < count; i++) {
                final Object res = resources.get(i);
                if (res == null) {
                    continue;
                }
                if (res != decodedResource) {
                    final BufferedImage knownSource = prefetched != null ? prefetched[i] : null;
                    decodedBytes = decodeAndEncodePage(handles, res, knownSource, scale, extendEdgeColor, true, budget);
                    decodedResource = res;
                }
                pages[i] = decodedBytes;
            }
            return pages;
        }
        final List<Future<byte[]>> pageFutures = new ArrayList<>(count);
        final List<Future<byte[]>> submittedFutures = new ArrayList<>(count);
        final IdentityHashMap<Object, Future<byte[]>> deduplicated = new IdentityHashMap<>(count);
        try {
            for (int i = 0; i < count; i++) {
                if (Thread.interrupted()) {
                    throw new InterruptedException("PNG export submission interrupted");
                }
                final Object res = resources.get(i);
                final BufferedImage knownSource = prefetched != null ? prefetched[i] : null;
                if (res != null) {
                    final Future<byte[]> existing = deduplicated.get(res);
                    if (existing != null) {
                        pageFutures.add(existing);
                        continue;
                    }
                }
                final Future<byte[]> future = executor.submit(
                        () -> decodeAndEncodePage(handles, res, knownSource, scale, extendEdgeColor, false, budget));
                submittedFutures.add(future);
                pageFutures.add(future);
                if (res != null) {
                    deduplicated.put(res, future);
                }
            }
            for (int i = 0; i < count; i++) {
                if (Thread.interrupted()) {
                    throw new InterruptedException("PNG export await interrupted");
                }
                try {
                    pages[i] = pageFutures.get(i).get();
                } catch (ExecutionException failure) {
                    FatalErrors.rethrowIfFatal(failure.getCause());
                    throw failure;
                }
            }
            return pages;
        } finally {
            cancelIncomplete(submittedFutures);
        }
    }

    private static void cancelIncomplete(final List<Future<byte[]>> futures) {
        for (final Future<byte[]> future : futures) {
            if (!future.isDone()) {
                future.cancel(true);
            }
        }
    }

    private static void cancel(final SpeculativeBatch speculative) {
        if (speculative != null) {
            speculative.cancel();
        }
    }

    /**
     * Cancels any unconsumed speculative atlas encoding batch held for the current thread.
     *
     * <p>Leaves any active export batch untouched so nested or completed export paths only release
     * pending speculative work.</p>
     */
    public static void cancelSpeculative() {
        final SpeculativeBatch speculative = SPECULATIVE_BATCH.get();
        if (speculative == null) {
            return;
        }
        SPECULATIVE_BATCH.remove();
        speculative.cancel();
    }

    /**
     * Encodes one page with the same lossless encoder that {@code UtImage.saveImage_exe} uses.
     *
     * <p>Produces the payload the host would write through its patched PNG path, so the export keeps
     * byte-identical textures while skipping the caller's stream buffer.</p>
     *
     * @param writable host {@code CWritableImage} of the page
     * @return encoded payload, or {@code null} when the host fallback must encode this page
     */
    private static byte[] encodePageDirectly(final Object writable) {
        try {
            final Object image =
                    HostHandleBinder.invokeMethod(resolveWritableHandles(writable.getClass()).getPageImage, writable);
            if (!(image instanceof BufferedImage buffered)) {
                return null;
            }
            return FastPngEncoder.encodeLosslessIfSupported(buffered);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static void writeHostPng(final Object writable, final OutputStream output) {
        try {
            HostHandleBinder.invokeMethod(resolveWritableHandles(writable.getClass()).writePage, writable, output);
        } catch (InvocationTargetException failure) {
            rethrowUnchecked(failure.getCause());
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void rethrowUnchecked(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException(failure);
    }

    private static ExecutorService createWorkerPool() {
        final int threads = Math.max(
                MIN_PARALLEL_PAGES,
                Math.min(MAX_POOL_THREADS, Runtime.getRuntime().availableProcessors()));
        return RuntimeThreads.boundedElasticLane(
                threads,
                WORK_QUEUE_CAPACITY,
                WORKER_IDLE_KEEP_ALIVE,
                RuntimeThreads.daemonThreads(WORKER_PREFIX, RuntimeThreads.contextClassLoader(FastPngExporter.class)));
    }

    private static ExportHandles resolveHandles(final Class<?> bundleClass) throws Exception {
        ExportHandles cached = cachedHandles;
        if (cached != null && cached.bundleClass == bundleClass) {
            return cached;
        }
        synchronized (FastPngExporter.class) {
            cached = cachedHandles;
            if (cached != null && cached.bundleClass == bundleClass) {
                return cached;
            }
            cached = new ExportHandles(bundleClass);
            cachedHandles = cached;
            return cached;
        }
    }

    private static ContractHandles resolveContractHandles(final Class<?> managerClass) throws Exception {
        ContractHandles cached = cachedContract;
        if (cached != null && cached.managerClass == managerClass) {
            return cached;
        }
        synchronized (FastPngExporter.class) {
            cached = cachedContract;
            if (cached != null && cached.managerClass == managerClass) {
                return cached;
            }
            cached = new ContractHandles(managerClass);
            cachedContract = cached;
            return cached;
        }
    }

    private static WritableHandles resolveWritableHandles(final Class<?> writableClass) throws Exception {
        WritableHandles cached = cachedWritable;
        if (cached != null && cached.writableClass == writableClass) {
            return cached;
        }
        synchronized (FastPngExporter.class) {
            cached = cachedWritable;
            if (cached != null && cached.writableClass == writableClass) {
                return cached;
            }
            cached = new WritableHandles(writableClass);
            cachedWritable = cached;
            return cached;
        }
    }

    static final class PreparedBatch {
        byte[][] pages;
        byte[] pendingBytes;
        int cursor;
        boolean suppressPreparedConsume;
    }

    static final class SpeculativeBatch {
        private final BufferedImage[] sources;
        private final int scale;
        private final boolean extendEdgeColor;
        private final List<Future<byte[]>> pages;
        private final ExportByteBudget.BudgetPhase budgetPhase;

        SpeculativeBatch(
                final BufferedImage[] sources,
                final int scale,
                final boolean extendEdgeColor,
                final List<Future<byte[]>> pages) {
            this(sources, scale, extendEdgeColor, pages, null);
        }

        SpeculativeBatch(
                final BufferedImage[] sources,
                final int scale,
                final boolean extendEdgeColor,
                final List<Future<byte[]>> pages,
                final ExportByteBudget.BudgetPhase budgetPhase) {
            this.sources = sources;
            this.scale = scale;
            this.extendEdgeColor = extendEdgeColor;
            this.pages = pages;
            this.budgetPhase = budgetPhase;
        }

        void promoteToFullBudget() {
            if (budgetPhase != null) {
                budgetPhase.promoteToFull();
            }
        }

        boolean matchesConfig(final int candidateCount, final int candidateScale, final boolean candidateEdge) {
            return candidateScale == scale && candidateEdge == extendEdgeColor && candidateCount == sources.length;
        }

        boolean matchesPage(final int index, final BufferedImage candidate) {
            return sources[index] == candidate;
        }

        boolean matches(final BufferedImage[] candidates, final int candidateScale, final boolean candidateEdge) {
            if (!matchesConfig(candidates.length, candidateScale, candidateEdge)) {
                return false;
            }
            for (int i = 0; i < sources.length; i++) {
                if (!matchesPage(i, candidates[i])) {
                    return false;
                }
            }
            return true;
        }

        byte[][] tryJoin() {
            boolean completed = false;
            try {
                final byte[][] prepared = new byte[pages.size()][];
                for (int i = 0; i < pages.size(); i++) {
                    if (Thread.interrupted()) {
                        throw new InterruptedException("Speculative PNG export await interrupted");
                    }
                    prepared[i] = pages.get(i).get();
                }
                completed = true;
                return prepared;
            } catch (InterruptedException interruption) {
                Thread.currentThread().interrupt();
                return null;
            } catch (ExecutionException failure) {
                FatalErrors.rethrowIfFatal(failure.getCause());
                return null;
            } finally {
                if (!completed) {
                    cancel();
                }
            }
        }

        void cancel() {
            cancelIncomplete(pages);
        }
    }

    private static final class ExportHandles {
        private final Class<?> bundleClass;
        private final Method getTextureResources;
        private final Method getSetting;
        private final Method getEnableExtendEdgeColor;
        private final Method resGetImage;
        private final Method wiGetBufferedImage;

        ExportHandles(final Class<?> bundleClass) throws NoSuchMethodException, ClassNotFoundException {
            this.bundleClass = bundleClass;
            final ClassLoader loader = bundleClass.getClassLoader();
            this.getTextureResources =
                    HostHandleBinder.publicMethod(bundleClass, OptimizationPersistenceHostNames.GET_TEXTURE_RESOURCES);
            this.getSetting = HostHandleBinder.publicMethod(bundleClass, OptimizationPersistenceHostNames.GET_SETTING);
            this.getEnableExtendEdgeColor =
                    HostHandleBinder.publicMethod(this.getSetting.getReturnType(), EXTEND_EDGE_METHOD);

            final Class<?> resClass = HostClassCache.load(loader, "com.live2d.graphics.CImageResource", false);
            this.resGetImage = HostHandleBinder.publicMethod(resClass, hostSymbol("imageResource.getImage"));
            final Class<?> wiClass = HostClassCache.load(loader, "com.live2d.graphics.CWritableImage", false);
            this.wiGetBufferedImage = HostHandleBinder.publicMethod(wiClass, PAGE_IMAGE_METHOD);
        }
    }

    private static final class ContractHandles {
        private final Class<?> managerClass;
        private final Method getSetting;
        private final Method getTextureScale;
        private final Method toMocSetting;
        private final Method getEnableExtendEdgeColor;

        ContractHandles(final Class<?> managerClass) throws NoSuchMethodException {
            this.managerClass = managerClass;
            this.getSetting = findSettingGetter(managerClass);
            final Class<?> dialogType = this.getSetting.getReturnType();
            this.getTextureScale = HostHandleBinder.publicMethod(dialogType, TEXTURE_SCALE_METHOD);
            this.toMocSetting = HostHandleBinder.publicMethod(dialogType, TO_MOC_SETTING_METHOD);
            this.getEnableExtendEdgeColor =
                    HostHandleBinder.publicMethod(this.toMocSetting.getReturnType(), EXTEND_EDGE_METHOD);
        }

        private static Method findSettingGetter(final Class<?> managerClass) throws NoSuchMethodException {
            for (final Method method : managerClass.getMethods()) {
                if (method.getParameterCount() == 0
                        && DIALOG_SETTING_TYPE.equals(method.getReturnType().getName())) {
                    return method;
                }
            }
            throw new NoSuchMethodException(DIALOG_SETTING_TYPE);
        }
    }

    private static final class WritableHandles {
        private final Class<?> writableClass;
        private final Method getPageImage;
        private final Method writePage;

        WritableHandles(final Class<?> writableClass) throws NoSuchMethodException {
            this.writableClass = writableClass;
            this.getPageImage = HostHandleBinder.publicMethod(writableClass, PAGE_IMAGE_METHOD);
            this.writePage = HostHandleBinder.publicMethod(writableClass, PAGE_WRITE_METHOD, OutputStream.class);
        }
    }
}
