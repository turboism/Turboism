package dev.turboism.adapter.cubism.optimization.atlas;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.WrongMethodTypeException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Precomputes read-only {@code CModelImage.getFilteredImage()} evaluations and decodes/downscales
 * atlas layer preview images concurrently off the event dispatch thread, backfilling
 * {@code previewImg} fields asynchronously via coalesced EDT drain batches.
 *
 * <p>Completed preview tasks are enqueued into a lock-free pending queue gated by a single atomic
 * {@link EventQueue#invokeLater} scheduling flag so that concurrent worker completions drain in
 * one EDT pass and trigger at most one list and panel repaint per drain batch.</p>
 */
public final class TextureAtlasPreviewImages implements AutoCloseable {

    static final int MAX_WORKERS_CAP = 12;
    private static final int MIN_WORKERS = 2;
    private static final int MAX_QUEUE_CAPACITY = 65_536;
    private static final Duration IDLE_KEEP_ALIVE = Duration.ofSeconds(30);
    private static final String WORKER_NAME = "turboism-texture-atlas-preview";
    private static final String LOG_COMPONENT = "texture-atlas-preview";
    private static final String SCALE_FAILED = "Parallel preview scaling failed, rebuilding on EDT";
    private static final String FILTER_PRECOMPUTE_FAILED =
            "Off-EDT filtered image precomputation failed, falling back to EDT";
    private static final String HOST_BINDING_TABLE = "atlas-preview-images";
    private static final String GRAPHICS_PACKAGE = "com.live2d.graphics.";
    private static final String IMAGE_RESOURCE_CLASS = GRAPHICS_PACKAGE + "CImageResource";
    private static final String WRITABLE_IMAGE_CLASS = GRAPHICS_PACKAGE + "CWritableImage";
    private static final String COLOR_TYPE_CLASS = GRAPHICS_PACKAGE + OptimizationAtlasHostNames.COLOR_TYPE_CLASS;
    private static final String MODEL_SOURCE_CLASS = "com.live2d.cubism.doc.model.CModelSource";
    private static final String MODEL_IMAGE_CLASS = "com.live2d.cubism.doc.model.texture.modelImage.CModelImage";
    private static final String FILTER_ENV_CLASS =
            "com.live2d.cubism.doc.model.extension.textureInput.inputFilter.ModelImageFilterEnv";
    private static final String FILTER_VALUE_CLASS = GRAPHICS_PACKAGE + "filter.FilterValue";
    private static final String FILTER_BASE_ENV_CLASS = GRAPHICS_PACKAGE + "filter.FilterEnv";
    private static final String DATA_MODEL_CLASS = "com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.TAE_DataModel";
    private static final String EDIT_LAYER_CLASS =
            "com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.TAE__EditLayer_ModelImage";
    private static final String GET_IMAGE_METHOD = "getImage";
    private static final String CREATE_SCALED_METHOD = hostSymbol("writableImage.createScaled");
    private static final String GET_BUFFERED_IMAGE_METHOD = hostSymbol("writableImage.getJBufferedImage");
    private static final String GET_TEXTURE_MANAGER_METHOD = hostSymbol("modelSource.getTextureManager");
    private static final String GET_TEXTURE_ATLASES_METHOD = hostSymbol("textureManager.getTextureAtlases");
    private static final String GET_MODEL_IMAGES_METHOD = hostSymbol("textureAtlas.getModelImages");
    private static final String ENTRY_GET_MODEL_IMAGE_METHOD = hostSymbol("modelImageEntry.getModelImage");
    private static final String MODEL_IMAGE_FILTERED_FIELD = hostSymbol("modelImage.filteredImageField");
    private static final String MODEL_IMAGE_TRANSFORM_FIELD =
            hostSymbol("modelImage.materialLocalToCanvasTransformField");
    private static final String MODEL_IMAGE_GET_FILTERED_METHOD = hostSymbol("modelImage.getFilteredImage");
    private static final String MODEL_IMAGE_SET_FILTERED_METHOD = hostSymbol("modelImage.setFilteredImage");
    private static final String MODEL_IMAGE_GET_INPUT_FILTER_METHOD = hostSymbol("modelImage.getInputFilter");
    private static final String MODEL_IMAGE_GET_INPUT_FILTER_ENV_METHOD = hostSymbol("modelImage.getInputFilterEnv");
    private static final String FILTER_ENV_OUTPUT_IMAGE_FIELD =
            hostSymbol("modelImageFilterEnv.outputImageResourceField");
    private static final String FILTER_SET_REQUEST_OUTPUT_METHOD = hostSymbol("filterSet.requestOutputValue");
    private static final int FILTER_STATE_PENDING = 0;
    private static final int FILTER_STATE_RUNNING = 1;
    private static final int FILTER_STATE_DONE = 2;
    private static final int FILTER_STATE_CLAIMED_BY_EDT = 3;

    private static final Map<ClassLoader, ThreadPoolExecutor> SHARED_POOLS = new WeakHashMap<>();

    private static final AtomicLong NEXT_GENERATION = new AtomicLong();
    private static final Object ACTIVE_SESSIONS_LOCK = new Object();
    private static final Set<TextureAtlasPreviewImages> ACTIVE_SESSIONS =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private static volatile Consumer<Runnable> edtPoster = EventQueue::invokeLater;

    private static final ReflectCaches.PerClassCache<Optional<Host>> HOST = ReflectCaches.perClass(Host::bind);

    private static final ReflectCaches.PerClassCache<Optional<FilteredImageHost>> FILTER_HOST =
            ReflectCaches.perClass(FilteredImageHost::bindForModelImage);

    private static final ReflectCaches.PerClassCache<Optional<ModelSourceTraversal>> MODEL_SOURCE_TRAVERSAL =
            ReflectCaches.perClass(ModelSourceTraversal::bind);

    private static final ReflectCaches.PerClassCache<Optional<UiAccessor>> UI_ACCESSOR =
            ReflectCaches.perClass(UiAccessor::bind);

    private static final ReflectCaches.PerClassCache<Optional<MethodHandle>> LAYER_SET_DIRTY =
            ReflectCaches.perClass(TextureAtlasPreviewImages::bindLayerSetDirty);

    private final long generation;
    private final WeakReference<Object> modelRef;
    private final IdentityHashMap<Object, List<DedupeEntry>> deduplicated = new IdentityHashMap<>();
    private final IdentityHashMap<Object, FilteredImageTask> precomputedFilteredImages = new IdentityHashMap<>();
    private final ConcurrentLinkedQueue<Future<?>> filteredImageFutures = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Future<?>> submittedFutures = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<CompletableFuture<BufferedImage>> resultFutures = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<PendingPreview> pendingApplies = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean drainScheduled = new AtomicBoolean();
    private final AtomicInteger remainingCallbacks = new AtomicInteger();
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final AtomicBoolean listenerRegistered = new AtomicBoolean();
    private final CompletableFuture<Void> completionFuture = new CompletableFuture<>();
    private final AtomicReference<WeakReference<Window>> boundWindowRef = new AtomicReference<>();
    private final AWTEventListener windowCloseListener = this::onAwtWindowEvent;
    private ExecutorService executor;
    private boolean assignedAnyPreview;

    /** Test-friendly UI host hook avoiding heuristic reflection for synthetic fixtures. */
    interface UiHost {
        Component atlasPanel();

        default Component modelImageList() {
            return null;
        }

        default void refreshModelImageList() {}
    }

    TextureAtlasPreviewImages(final Object model) {
        this.generation = NEXT_GENERATION.incrementAndGet();
        this.modelRef = model == null ? null : new WeakReference<>(model);
    }

    /** Cancels any active asynchronous preview session belonging to the same model or atlas window. */
    static void cancelActiveAsyncSessionFor(final Object model) {
        final Window targetWindow = resolveWindow(model);
        final List<TextureAtlasPreviewImages> toCancel = new ArrayList<>();
        synchronized (ACTIVE_SESSIONS_LOCK) {
            final var it = ACTIVE_SESSIONS.iterator();
            while (it.hasNext()) {
                final TextureAtlasPreviewImages session = it.next();
                final Object existingModel = session.currentModel();
                final Window existingWindow = session.currentBoundWindow();
                final boolean sameModel = model != null && existingModel == model;
                final boolean sameWindow = targetWindow != null && existingWindow == targetWindow;
                final boolean collectedModel = session.modelRef != null && existingModel == null;
                if (sameModel || sameWindow || collectedModel) {
                    it.remove();
                    toCancel.add(session);
                }
            }
        }
        for (final TextureAtlasPreviewImages session : toCancel) {
            session.close();
        }
    }

    /** Cancels all active asynchronous preview sessions (used by tests for teardown). */
    static void cancelActiveAsyncSession() {
        final List<TextureAtlasPreviewImages> toCancel;
        synchronized (ACTIVE_SESSIONS_LOCK) {
            toCancel = new ArrayList<>(ACTIVE_SESSIONS);
            ACTIVE_SESSIONS.clear();
        }
        for (final TextureAtlasPreviewImages session : toCancel) {
            session.close();
        }
    }

    static TextureAtlasPreviewImages activeAsyncSessionForTest() {
        synchronized (ACTIVE_SESSIONS_LOCK) {
            return ACTIVE_SESSIONS.isEmpty() ? null : ACTIVE_SESSIONS.iterator().next();
        }
    }

    static TextureAtlasPreviewImages activeAsyncSessionForTest(final Object model) {
        synchronized (ACTIVE_SESSIONS_LOCK) {
            for (final TextureAtlasPreviewImages session : ACTIVE_SESSIONS) {
                if (session.currentModel() == model) {
                    return session;
                }
            }
            return null;
        }
    }

    static int activeAsyncSessionCountForTest() {
        synchronized (ACTIVE_SESSIONS_LOCK) {
            return ACTIVE_SESSIONS.size();
        }
    }

    static boolean canBindUiAccessorForTest(final Class<?> modelClass) {
        return modelClass != null && UI_ACCESSOR.get(modelClass).isPresent();
    }

    static void setEdtPosterForTest(final Consumer<Runnable> poster) {
        edtPoster = Objects.requireNonNull(poster, "poster");
    }

    static void resetEdtPosterForTest() {
        edtPoster = EventQueue::invokeLater;
    }

    private static void postEdt(final Runnable task) {
        edtPoster.accept(task);
    }

    static boolean awaitActiveAsyncSessionForTest(final long timeout, final TimeUnit unit)
            throws InterruptedException, ExecutionException {
        final List<TextureAtlasPreviewImages> snapshot;
        synchronized (ACTIVE_SESSIONS_LOCK) {
            snapshot = new ArrayList<>(ACTIVE_SESSIONS);
        }
        if (snapshot.isEmpty()) {
            return true;
        }
        final long deadlineNanos = System.nanoTime() + unit.toNanos(timeout);
        for (final TextureAtlasPreviewImages active : snapshot) {
            final long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0L) {
                return false;
            }
            try {
                active.completionFuture.get(remainingNanos, TimeUnit.NANOSECONDS);
            } catch (TimeoutException timedOut) {
                return false;
            }
        }
        return true;
    }

    /**
     * Resolves {@code CModelImage.getFilteredImage()} on EDT, consuming an off-EDT precomputed
     * filtered image when available and safely falling back to {@code getFilteredImage()} otherwise.
     *
     * @param modelImage the model image
     * @return the filtered {@code CImageResource}
     * @throws java.lang.Throwable if an error occurs
     */
    public static Object resolveFilteredImage(final Object modelImage) throws Throwable {
        Objects.requireNonNull(modelImage, "modelImage");
        final FilteredImageHost filterHost =
                FILTER_HOST.get(modelImage.getClass()).orElseThrow(IllegalStateException::new);
        final TextureAtlasPreviewImages batch = TextureAtlasLoading.previewBatch();
        if (batch == null) {
            return filterHost.getFilteredImage(modelImage);
        }
        return batch.consumeOrComputeFilteredImage(filterHost, modelImage);
    }

    /**
     * Precomputes read-only {@code CModelImage.getFilteredImage()} filter graphs off-EDT for
     * model images in {@code modelSource} that satisfy thread-safety preconditions.
     */
    void preloadFilteredImages(final Object modelSource) {
        if (modelSource == null || !isSessionActive()) {
            return;
        }
        final Optional<ModelSourceTraversal> traversalOpt = MODEL_SOURCE_TRAVERSAL.get(modelSource.getClass());
        if (traversalOpt.isEmpty()) {
            return;
        }
        final List<Object> modelImages;
        try {
            modelImages = traversalOpt.get().collectDistinctModelImages(modelSource);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(LOG_COMPONENT, FILTER_PRECOMPUTE_FAILED, failure);
            return;
        }
        if (modelImages.isEmpty()) {
            return;
        }
        final Optional<FilteredImageHost> filterHostOpt =
                FILTER_HOST.get(modelImages.get(0).getClass());
        if (filterHostOpt.isEmpty()) {
            return;
        }
        final FilteredImageHost filterHost = filterHostOpt.get();
        if (!filterHost.supportsReadOnlyOffEdt()) {
            return;
        }
        final ExecutorService pool = sharedPool(filterHost.modelImageClass().getClassLoader());
        for (int i = 0; i < modelImages.size(); i++) {
            final Object modelImage = modelImages.get(i);
            if (!isSessionActive() || precomputedFilteredImages.containsKey(modelImage)) {
                continue;
            }
            if (!isEligibleForOffEdtFilter(filterHost, modelImage)) {
                continue;
            }
            final FilteredImageTask task = new FilteredImageTask();
            precomputedFilteredImages.put(modelImage, task);
            try {
                final Future<?> workerFuture = pool.submit(() -> runFilteredImageWorker(filterHost, modelImage, task));
                filteredImageFutures.add(workerFuture);
            } catch (RejectedExecutionException rejected) {
                precomputedFilteredImages.remove(modelImage);
                RuntimeDiagnostics.error(LOG_COMPONENT, FILTER_PRECOMPUTE_FAILED, rejected);
                break;
            }
        }
    }

    private boolean isEligibleForOffEdtFilter(final FilteredImageHost filterHost, final Object modelImage) {
        try {
            // Skip already-cached images (already O(1) on EDT) and skip images whose transform is uncached
            // because TAE_DataModel calls getModelImageLocalToCanvasTransform() on EDT which shares inputFilterEnv.
            if (filterHost.rawFilteredImage(modelImage) != null) {
                return false;
            }
            if (filterHost.rawLocalToCanvasTransform(modelImage) == null) {
                return false;
            }
            return filterHost.inputFilter(modelImage) != null && filterHost.inputFilterEnv(modelImage) != null;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private void runFilteredImageWorker(
            final FilteredImageHost filterHost, final Object modelImage, final FilteredImageTask task) {
        if (!isSessionActive() || Thread.currentThread().isInterrupted()) {
            task.future().cancel(false);
            return;
        }
        if (!task.state().compareAndSet(FILTER_STATE_PENDING, FILTER_STATE_RUNNING)) {
            task.future().cancel(false);
            return;
        }
        try {
            final Object filtered = filterHost.evaluateFilterReadOnly(modelImage);
            if (!isSessionActive() || Thread.currentThread().isInterrupted()) {
                task.future().cancel(false);
                return;
            }
            task.future().complete(filtered);
            task.state().set(FILTER_STATE_DONE);
        } catch (Throwable failure) {
            // @containment-exempt: settle future before rethrowIfFatal so EDT fallback observes error cleanly
            task.future().completeExceptionally(failure);
            task.state().set(FILTER_STATE_DONE);
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private Object consumeOrComputeFilteredImage(final FilteredImageHost filterHost, final Object modelImage)
            throws Throwable {
        final FilteredImageTask task = precomputedFilteredImages.remove(modelImage);
        if (task == null) {
            return filterHost.getFilteredImage(modelImage);
        }
        if (task.state().compareAndSet(FILTER_STATE_PENDING, FILTER_STATE_CLAIMED_BY_EDT)) {
            task.future().cancel(false);
            return filterHost.getFilteredImage(modelImage);
        }
        try {
            final Object precomputed = task.future().isDone()
                    ? task.future().getNow(null)
                    : task.future().get();
            if (precomputed != null && isSessionActive()) {
                if (filterHost.rawFilteredImage(modelImage) == null) {
                    filterHost.setFilteredImageOnEdt(modelImage, precomputed);
                }
                final Object bound = filterHost.rawFilteredImage(modelImage);
                if (bound != null) {
                    return bound;
                }
            }
        } catch (CancellationException cancelledFailure) {
            // Fall through to EDT native computation.
        } catch (ExecutionException | CompletionException failure) {
            final Throwable cause = unwrapCause(failure);
            FatalErrors.rethrowIfFatal(cause);
            RuntimeDiagnostics.error(LOG_COMPONENT, FILTER_PRECOMPUTE_FAILED, cause);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            RuntimeDiagnostics.error(LOG_COMPONENT, FILTER_PRECOMPUTE_FAILED, interrupted);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(LOG_COMPONENT, FILTER_PRECOMPUTE_FAILED, failure);
        }
        return filterHost.getFilteredImage(modelImage);
    }

    private void cancelFilteredImagePrecomputation() {
        precomputedFilteredImages.clear();
        Future<?> workerFuture;
        while ((workerFuture = filteredImageFutures.poll()) != null) {
            workerFuture.cancel(true);
        }
    }

    /**
     * Schedules preview generation within an active open session, or builds synchronously outside it.
     *
     * @param layer the layer
     * @param srcImage the src image
     * @param width the width
     * @param height the height
     * @param colorType the color type
     * @return the acquire or schedule
     * @throws java.lang.Throwable if an error occurs
     */
    public static Object acquireOrSchedule(
            final Object layer, final Object srcImage, final int width, final int height, final Object colorType)
            throws Throwable {
        Objects.requireNonNull(srcImage, "srcImage");
        final Host bound = HOST.get(srcImage.getClass()).orElseThrow(IllegalStateException::new);
        final TextureAtlasPreviewImages batch = TextureAtlasLoading.previewBatch();
        if (batch == null || layer == null || !TextureAtlasLoading.hasLayerSetPreview(layer)) {
            return bound.buildSync(srcImage, width, height, colorType);
        }
        return batch.submit(bound, layer, srcImage, width, height, colorType);
    }

    static ThreadPoolExecutor sharedPool(final ClassLoader loader) {
        synchronized (SHARED_POOLS) {
            ThreadPoolExecutor pool = SHARED_POOLS.get(loader);
            if (pool == null || pool.isShutdown()) {
                pool = createSharedPool(loader);
                SHARED_POOLS.put(loader, pool);
            }
            return pool;
        }
    }

    private static ThreadPoolExecutor createSharedPool(final ClassLoader loader) {
        final int cpus = Runtime.getRuntime().availableProcessors();
        final int workers = Math.min(MAX_WORKERS_CAP, Math.max(MIN_WORKERS, cpus - 1));
        return RuntimeThreads.boundedElasticLane(
                workers,
                RuntimeThreads.linkedQueue(MAX_QUEUE_CAPACITY),
                IDLE_KEEP_ALIVE,
                weakLoaderDaemonThreads(WORKER_NAME, loader));
    }

    private static ThreadFactory weakLoaderDaemonThreads(final String prefix, final ClassLoader loader) {
        final ThreadFactory base = RuntimeThreads.daemonThreads(prefix);
        final WeakReference<ClassLoader> loaderRef = new WeakReference<>(loader);
        return runnable -> {
            final Thread thread = base.newThread(runnable);
            final ClassLoader resolved = loaderRef.get();
            if (resolved != null) {
                thread.setContextClassLoader(resolved);
            }
            return thread;
        };
    }

    boolean hasPending() {
        return remainingCallbacks.get() > 0 && !cancelled.get();
    }

    long generation() {
        return generation;
    }

    private boolean isSessionActive() {
        return !cancelled.get();
    }

    /** Hands off in-flight preview tasks to complete asynchronously after {@code TAE_DataModel} returns. */
    void handoffAsync() {
        cancelFilteredImagePrecomputation();
        deduplicated.clear();
        executor = null;
        if (!hasPending() || !isSessionActive()) {
            close();
            return;
        }
        final Object model = currentModel();
        final Window window = resolveWindow(model);
        if (window != null) {
            boundWindowRef.set(new WeakReference<>(window));
        }
        cancelActiveAsyncSessionFor(model);
        synchronized (ACTIVE_SESSIONS_LOCK) {
            if (!cancelled.get()) {
                ACTIVE_SESSIONS.add(this);
            }
        }
        registerWindowListener();
    }

    private Object submit(
            final Host bound,
            final Object layer,
            final Object srcImage,
            final int width,
            final int height,
            final Object colorType)
            throws Throwable {
        final CompletableFuture<BufferedImage> future;
        try {
            future = reuseOrSubmit(bound, srcImage, width, height, colorType);
        } catch (RejectedExecutionException rejected) {
            RuntimeDiagnostics.error(LOG_COMPONENT, SCALE_FAILED, rejected);
            return bound.buildSync(srcImage, width, height, colorType);
        }
        final WeakReference<Object> layerRef = new WeakReference<>(layer);
        final WeakReference<Object> srcImageRef = new WeakReference<>(srcImage);
        remainingCallbacks.incrementAndGet();
        future.whenComplete((bufferedImage, failure) ->
                onWorkerComplete(bound, layerRef, srcImageRef, width, height, colorType, bufferedImage, failure));
        return null;
    }

    private CompletableFuture<BufferedImage> reuseOrSubmit(
            final Host bound, final Object srcImage, final int width, final int height, final Object colorType) {
        final List<DedupeEntry> entries = deduplicated.computeIfAbsent(srcImage, ignored -> new ArrayList<>(1));
        for (int i = 0; i < entries.size(); i++) {
            final DedupeEntry entry = entries.get(i);
            if (entry.matches(width, height, colorType)) {
                return entry.future();
            }
        }
        final ExecutorService pool = ensureExecutor(bound);
        final CompletableFuture<BufferedImage> resultFuture = new CompletableFuture<>();
        final Future<?> workerFuture = pool.submit(() -> {
            if (!isSessionActive() || Thread.currentThread().isInterrupted()) {
                resultFuture.cancel(false);
                return;
            }
            try {
                final BufferedImage scaled = bound.buildScaledBuffer(srcImage, width, height, colorType);
                if (!isSessionActive() || Thread.currentThread().isInterrupted()) {
                    resultFuture.cancel(false);
                    return;
                }
                resultFuture.complete(scaled);
            } catch (Throwable failure) {
                // @containment-exempt: settle future before rethrowIfFatal so fatal Error reaches caller before pool
                // rethrow
                resultFuture.completeExceptionally(failure);
                FatalErrors.rethrowIfFatal(failure);
            }
        });
        submittedFutures.add(workerFuture);
        resultFutures.add(resultFuture);
        entries.add(new DedupeEntry(width, height, colorType, resultFuture));
        return resultFuture;
    }

    private void onWorkerComplete(
            final Host bound,
            final WeakReference<Object> layerRef,
            final WeakReference<Object> srcImageRef,
            final int width,
            final int height,
            final Object colorType,
            final BufferedImage bufferedImage,
            final Throwable failure) {
        if (!isSessionActive()) {
            if (remainingCallbacks.decrementAndGet() == 0) {
                completeAndCleanup();
            }
            return;
        }
        pendingApplies.add(
                new PendingPreview(bound, layerRef, srcImageRef, width, height, colorType, bufferedImage, failure));
        scheduleDrainIfNeeded();
    }

    private void scheduleDrainIfNeeded() {
        if (drainScheduled.compareAndSet(false, true)) {
            postEdt(this::drainPendingOnEdt);
        }
    }

    private void drainPendingOnEdt() {
        boolean completedSession = false;
        try {
            boolean appliedAnyInBatch = false;
            PendingPreview item;
            while ((item = pendingApplies.poll()) != null) {
                try {
                    if (!isSessionActive()) {
                        pendingApplies.clear();
                        return;
                    }
                    final Window window = ensureBoundWindow();
                    if (window != null && !window.isDisplayable()) {
                        pendingApplies.clear();
                        close();
                        return;
                    }
                    if (applySingleOnEdt(item)) {
                        appliedAnyInBatch = true;
                    }
                } finally {
                    if (remainingCallbacks.decrementAndGet() == 0) {
                        completedSession = true;
                    }
                }
            }
            if (completedSession) {
                completeAndCleanup();
            } else if (appliedAnyInBatch && isSessionActive()) {
                requestIncrementalRepaint();
            }
        } finally {
            drainScheduled.set(false);
            if (!pendingApplies.isEmpty()) {
                if (isSessionActive()) {
                    scheduleDrainIfNeeded();
                } else {
                    pendingApplies.clear();
                }
            }
        }
    }

    private boolean applySingleOnEdt(final PendingPreview item) {
        final Object layer = item.layerRef().get();
        if (layer == null) {
            return false;
        }
        final Host bound = item.bound();
        Object writable = null;
        if (item.failure() != null) {
            final Throwable cause = unwrapCause(item.failure());
            if (cause instanceof CancellationException || cause instanceof InterruptedException) {
                return false;
            }
            FatalErrors.rethrowIfFatal(cause);
            RuntimeDiagnostics.error(LOG_COMPONENT, SCALE_FAILED, cause);
            final Object srcImage = item.srcImageRef().get();
            if (srcImage != null) {
                writable = fallbackSync(bound, srcImage, item.width(), item.height(), item.colorType());
            }
        } else if (item.bufferedImage() != null) {
            try {
                writable = bound.wrapBufferedImage(item.bufferedImage());
            } catch (Throwable wrapFailure) {
                FatalErrors.rethrowIfFatal(wrapFailure);
                RuntimeDiagnostics.error(LOG_COMPONENT, SCALE_FAILED, wrapFailure);
                final Object srcImage = item.srcImageRef().get();
                if (srcImage != null) {
                    writable = fallbackSync(bound, srcImage, item.width(), item.height(), item.colorType());
                }
            }
        }
        if (writable != null && isSessionActive()) {
            try {
                TextureAtlasLoading.assignLayerPreview(layer, writable);
                assignedAnyPreview = true;
                markLayerDirty(layer);
                return true;
            } catch (Throwable assignFailure) {
                FatalErrors.rethrowIfFatal(assignFailure);
                RuntimeDiagnostics.error(LOG_COMPONENT, SCALE_FAILED, assignFailure);
            }
        }
        return false;
    }

    private static Throwable unwrapCause(final Throwable failure) {
        Throwable current = failure;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private Object currentModel() {
        return modelRef == null ? null : modelRef.get();
    }

    private Window currentBoundWindow() {
        final WeakReference<Window> existingRef = boundWindowRef.get();
        return existingRef == null ? null : existingRef.get();
    }

    private Window ensureBoundWindow() {
        final Window existing = currentBoundWindow();
        if (existing != null) {
            return existing;
        }
        final Window resolved = resolveWindow(currentModel());
        if (resolved != null) {
            boundWindowRef.set(new WeakReference<>(resolved));
        }
        return resolved;
    }

    private void requestIncrementalRepaint() {
        final Object model = currentModel();
        if (model == null) return;
        final Component panel = resolvePanel(model);
        if (panel == null || !panel.isDisplayable()) return;
        final Object list = resolveList(model);
        if (list instanceof Component listComp && listComp.isShowing()) {
            listComp.repaint();
        }
        if (panel.isShowing()) {
            panel.repaint();
        }
    }

    private void refreshModelImageListOnEdt() {
        final Object model = currentModel();
        if (model == null) return;
        if (model instanceof UiHost host) {
            host.refreshModelImageList();
            requestIncrementalRepaint();
            return;
        }
        final Object list = resolveList(model);
        if (list != null) {
            try {
                if (!TextureAtlasUiListDelegate.tryUpdateList(list)) {
                    final Optional<UiAccessor> accessor = UI_ACCESSOR.get(model.getClass());
                    if (accessor.isPresent()) {
                        accessor.get().updateList(list);
                    }
                }
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
            if (list instanceof Component listComp && listComp.isDisplayable()) {
                listComp.repaint();
            }
        }
        final Component panel = resolvePanel(model);
        if (panel != null && panel.isDisplayable()) {
            panel.repaint();
        }
    }

    private static void markLayerDirty(final Object layer) {
        if (layer == null || !EDIT_LAYER_CLASS.equals(layer.getClass().getName())) {
            return;
        }
        final Optional<MethodHandle> setDirty = LAYER_SET_DIRTY.get(layer.getClass());
        if (setDirty.isEmpty()) {
            return;
        }
        try {
            setDirty.get().invokeExact(layer);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static Optional<MethodHandle> bindLayerSetDirty(final Class<?> layerClass) {
        if (!EDIT_LAYER_CLASS.equals(layerClass.getName())) {
            return Optional.empty();
        }
        try {
            final HostTableHandleBinder binder =
                    HostTableHandleBinder.forLoader(HOST_BINDING_TABLE, layerClass.getClassLoader());
            return Optional.of(
                    binder.virtual(layerClass, "editLayerSetDirty", MethodType.methodType(void.class, Object.class)));
        } catch (HostHandles.HostMemberRefused | LinkageError | RuntimeException failure) {
            return Optional.empty();
        }
    }

    private void registerWindowListener() {
        if (GraphicsEnvironment.isHeadless()) return;
        if (!listenerRegistered.compareAndSet(false, true)) return;
        try {
            Toolkit.getDefaultToolkit().addAWTEventListener(windowCloseListener, AWTEvent.WINDOW_EVENT_MASK);
        } catch (HeadlessException | SecurityException ignored) {
            listenerRegistered.set(false);
        }
    }

    private void unregisterWindowListener() {
        if (!listenerRegistered.compareAndSet(true, false)) return;
        if (GraphicsEnvironment.isHeadless()) return;
        try {
            Toolkit.getDefaultToolkit().removeAWTEventListener(windowCloseListener);
        } catch (HeadlessException | SecurityException ignored) {
            // Best-effort cleanup.
        }
    }

    private void onAwtWindowEvent(final AWTEvent event) {
        if (cancelled.get() || !(event instanceof WindowEvent windowEvent)) {
            return;
        }
        final int id = windowEvent.getID();
        if (id != WindowEvent.WINDOW_OPENED && id != WindowEvent.WINDOW_CLOSING && id != WindowEvent.WINDOW_CLOSED) {
            return;
        }
        final Object model = currentModel();
        if (model == null) {
            close();
            return;
        }
        final Window target = windowEvent.getWindow();
        if (target == null) return;
        Window known = currentBoundWindow();
        if (known == null) {
            known = resolveWindow(model);
            if (known != null) {
                boundWindowRef.set(new WeakReference<>(known));
            }
        }
        if (known == target && (id == WindowEvent.WINDOW_CLOSING || id == WindowEvent.WINDOW_CLOSED)) {
            close();
        }
    }

    private ExecutorService ensureExecutor(final Host bound) {
        if (executor == null) {
            executor = sharedPool(bound.imageResourceClass().getClassLoader());
        }
        return executor;
    }

    private static Object fallbackSync(
            final Host bound, final Object srcImage, final int width, final int height, final Object colorType) {
        try {
            return bound.buildSync(srcImage, width, height, colorType);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(LOG_COMPONENT, SCALE_FAILED, failure);
            return null;
        }
    }

    private static void unregisterSession(final TextureAtlasPreviewImages session) {
        synchronized (ACTIVE_SESSIONS_LOCK) {
            ACTIVE_SESSIONS.remove(session);
        }
    }

    private void completeAndCleanup() {
        if (!EventQueue.isDispatchThread()) {
            postEdt(this::completeAndCleanup);
            return;
        }
        if (!cancelled.get() && assignedAnyPreview) {
            refreshModelImageListOnEdt();
        }
        unregisterSession(this);
        cleanupEdtState();
        pendingApplies.clear();
        submittedFutures.clear();
        resultFutures.clear();
        boundWindowRef.set(null);
        completionFuture.complete(null);
    }

    private void cleanupEdtState() {
        unregisterWindowListener();
        cancelFilteredImagePrecomputation();
        deduplicated.clear();
        executor = null;
    }

    @Override
    public void close() {
        cancelled.set(true);
        unregisterSession(this);
        pendingApplies.clear();
        cancelFilteredImagePrecomputation();
        Future<?> workerFuture;
        while ((workerFuture = submittedFutures.poll()) != null) {
            workerFuture.cancel(true);
        }
        CompletableFuture<BufferedImage> resultFuture;
        while ((resultFuture = resultFutures.poll()) != null) {
            resultFuture.cancel(false);
        }
        boundWindowRef.set(null);
        if (EventQueue.isDispatchThread()) {
            cleanupEdtState();
        } else {
            postEdt(this::cleanupEdtState);
        }
        completionFuture.complete(null);
    }

    private static Component resolvePanel(final Object model) {
        if (model == null) return null;
        if (model instanceof Component comp) return comp;
        if (model instanceof UiHost host) return host.atlasPanel();
        final Optional<UiAccessor> accessor = UI_ACCESSOR.get(model.getClass());
        if (accessor.isEmpty()) return null;
        try {
            return accessor.get().panel(model);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static Object resolveList(final Object model) {
        if (model == null || model instanceof Component) return null;
        if (model instanceof UiHost host) return host.modelImageList();
        final Optional<UiAccessor> accessor = UI_ACCESSOR.get(model.getClass());
        if (accessor.isEmpty()) return null;
        try {
            return accessor.get().list(model);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static Window resolveWindow(final Object model) {
        if (model == null) return null;
        if (model instanceof Window window) return window;
        final Component panel = resolvePanel(model);
        return panel == null ? null : SwingUtilities.getWindowAncestor(panel);
    }

    private record DedupeEntry(int width, int height, Object colorType, CompletableFuture<BufferedImage> future) {
        boolean matches(final int w, final int h, final Object type) {
            return width == w && height == h && Objects.equals(colorType, type);
        }
    }

    private record PendingPreview(
            Host bound,
            WeakReference<Object> layerRef,
            WeakReference<Object> srcImageRef,
            int width,
            int height,
            Object colorType,
            BufferedImage bufferedImage,
            Throwable failure) {}

    private record FilteredImageTask(AtomicInteger state, CompletableFuture<Object> future) {
        FilteredImageTask() {
            this(new AtomicInteger(FILTER_STATE_PENDING), new CompletableFuture<>());
        }
    }

    private record ModelSourceTraversal(
            MethodHandle getTextureManager,
            MethodHandle getTextureAtlases,
            MethodHandle getModelImages,
            MethodHandle entryGetModelImage) {
        private static final MethodType OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);

        static Optional<ModelSourceTraversal> bind(final Class<?> modelSourceClass) {
            try {
                final ClassLoader loader = modelSourceClass.getClassLoader();
                if (loader == null || !MODEL_SOURCE_CLASS.equals(modelSourceClass.getName())) {
                    return Optional.empty();
                }
                final Method getTexMgr = HostHandleBinder.publicMethod(modelSourceClass, GET_TEXTURE_MANAGER_METHOD);
                final Class<?> texMgrClass = getTexMgr.getReturnType();
                final Method getAtlases = HostHandleBinder.publicMethod(texMgrClass, GET_TEXTURE_ATLASES_METHOD);
                final Class<?> atlasClass =
                        loader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas");
                final Method getModelImages = HostHandleBinder.publicMethod(atlasClass, GET_MODEL_IMAGES_METHOD);
                final Class<?> entryClass = loader.loadClass(
                        "com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas$ModelImageEntry");
                final Method entryGetModelImage =
                        HostHandleBinder.publicMethod(entryClass, ENTRY_GET_MODEL_IMAGE_METHOD);
                return Optional.of(new ModelSourceTraversal(
                        HostHandleBinder.virtual(getTexMgr, OBJ_TO_OBJ),
                        HostHandleBinder.virtual(getAtlases, OBJ_TO_OBJ),
                        HostHandleBinder.virtual(getModelImages, OBJ_TO_OBJ),
                        HostHandleBinder.virtual(entryGetModelImage, OBJ_TO_OBJ)));
            } catch (ReflectiveOperationException
                    | LinkageError
                    | SecurityException
                    | WrongMethodTypeException failure) {
                return Optional.empty();
            }
        }

        List<Object> collectDistinctModelImages(final Object modelSource) throws Throwable {
            final Object textureManager = getTextureManager.invokeExact(modelSource);
            if (textureManager == null) {
                return List.of();
            }
            final Object atlasesObj = getTextureAtlases.invokeExact(textureManager);
            if (!(atlasesObj instanceof Iterable<?> atlases)) {
                return List.of();
            }
            final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            final List<Object> result = new ArrayList<>();
            for (final Object atlas : atlases) {
                if (atlas == null) continue;
                final Object entriesObj = getModelImages.invokeExact(atlas);
                if (!(entriesObj instanceof Iterable<?> entries)) continue;
                for (final Object entry : entries) {
                    if (entry == null) continue;
                    final Object modelImage = entryGetModelImage.invokeExact(entry);
                    if (modelImage != null && seen.add(modelImage)) {
                        result.add(modelImage);
                    }
                }
            }
            return result;
        }
    }

    private record FilteredImageHost(
            Class<?> modelImageClass,
            MethodHandle getFilteredImageHandle,
            MethodHandle rawFilteredImageGetter,
            MethodHandle rawLocalToCanvasTransformGetter,
            MethodHandle setFilteredImageHandle,
            MethodHandle getInputFilterHandle,
            MethodHandle getInputFilterEnvHandle,
            MethodHandle requestOutputValueHandle,
            Object outputImageResourceKey) {
        private static final MethodType OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);
        private static final MethodType OBJ_OBJ_TO_VOID = MethodType.methodType(void.class, Object.class, Object.class);
        private static final MethodType REQUEST_OUTPUT_TYPE =
                MethodType.methodType(Object.class, Object.class, Object.class, Object.class);

        static Optional<FilteredImageHost> bindForModelImage(final Class<?> modelImageClass) {
            try {
                final ClassLoader loader = modelImageClass.getClassLoader();
                if (loader == null || !MODEL_IMAGE_CLASS.equals(modelImageClass.getName())) {
                    return Optional.empty();
                }
                final MethodHandle getFiltered = HostHandleBinder.virtual(
                        HostHandleBinder.publicMethod(modelImageClass, MODEL_IMAGE_GET_FILTERED_METHOD), OBJ_TO_OBJ);

                MethodHandle rawFiltered = null;
                MethodHandle rawTransform = null;
                MethodHandle setFiltered = null;
                MethodHandle getInputFilter = null;
                MethodHandle getInputFilterEnv = null;
                MethodHandle requestOutput = null;
                Object outputKey = null;

                try {
                    rawFiltered = HostHandleBinder.declaredFieldGetter(modelImageClass, MODEL_IMAGE_FILTERED_FIELD)
                            .asType(OBJ_TO_OBJ);
                    rawTransform = HostHandleBinder.declaredFieldGetter(modelImageClass, MODEL_IMAGE_TRANSFORM_FIELD)
                            .asType(OBJ_TO_OBJ);

                    final Class<?> imageResClass = loader.loadClass(IMAGE_RESOURCE_CLASS);
                    setFiltered = HostHandleBinder.declaredMethod(
                                    modelImageClass, MODEL_IMAGE_SET_FILTERED_METHOD, imageResClass)
                            .asType(OBJ_OBJ_TO_VOID);

                    final Method inputFilterMethod =
                            HostHandleBinder.publicMethod(modelImageClass, MODEL_IMAGE_GET_INPUT_FILTER_METHOD);
                    getInputFilter = HostHandleBinder.virtual(inputFilterMethod, OBJ_TO_OBJ);

                    final Method inputFilterEnvMethod =
                            HostHandleBinder.publicMethod(modelImageClass, MODEL_IMAGE_GET_INPUT_FILTER_ENV_METHOD);
                    getInputFilterEnv = HostHandleBinder.virtual(inputFilterEnvMethod, OBJ_TO_OBJ);

                    final Class<?> filterValueClass = loader.loadClass(FILTER_VALUE_CLASS);
                    final Class<?> filterBaseEnvClass = loader.loadClass(FILTER_BASE_ENV_CLASS);
                    final Method reqMethod = HostHandleBinder.publicMethod(
                            inputFilterMethod.getReturnType(),
                            FILTER_SET_REQUEST_OUTPUT_METHOD,
                            filterValueClass,
                            filterBaseEnvClass);
                    requestOutput = HostHandleBinder.virtual(reqMethod, REQUEST_OUTPUT_TYPE);

                    final Class<?> filterEnvClass = loader.loadClass(FILTER_ENV_CLASS);
                    final Field outputField =
                            HostHandleBinder.declaredField(filterEnvClass, FILTER_ENV_OUTPUT_IMAGE_FIELD);
                    outputKey = outputField.get(null);
                } catch (ReflectiveOperationException
                        | LinkageError
                        | SecurityException
                        | WrongMethodTypeException ignored) {
                    // Read-only off-EDT filter path unavailable; fall back safely to getFilteredImage() on EDT.
                    rawFiltered = null;
                    rawTransform = null;
                    setFiltered = null;
                    getInputFilter = null;
                    getInputFilterEnv = null;
                    requestOutput = null;
                    outputKey = null;
                }

                return Optional.of(new FilteredImageHost(
                        modelImageClass,
                        getFiltered,
                        rawFiltered,
                        rawTransform,
                        setFiltered,
                        getInputFilter,
                        getInputFilterEnv,
                        requestOutput,
                        outputKey));
            } catch (ReflectiveOperationException
                    | LinkageError
                    | SecurityException
                    | WrongMethodTypeException failure) {
                return Optional.empty();
            }
        }

        boolean supportsReadOnlyOffEdt() {
            return rawFilteredImageGetter != null
                    && rawLocalToCanvasTransformGetter != null
                    && setFilteredImageHandle != null
                    && getInputFilterHandle != null
                    && getInputFilterEnvHandle != null
                    && requestOutputValueHandle != null
                    && outputImageResourceKey != null;
        }

        Object getFilteredImage(final Object modelImage) throws Throwable {
            return getFilteredImageHandle.invokeExact(modelImage);
        }

        Object rawFilteredImage(final Object modelImage) throws Throwable {
            return rawFilteredImageGetter.invokeExact(modelImage);
        }

        Object rawLocalToCanvasTransform(final Object modelImage) throws Throwable {
            return rawLocalToCanvasTransformGetter.invokeExact(modelImage);
        }

        Object inputFilter(final Object modelImage) throws Throwable {
            return getInputFilterHandle.invokeExact(modelImage);
        }

        Object inputFilterEnv(final Object modelImage) throws Throwable {
            return getInputFilterEnvHandle.invokeExact(modelImage);
        }

        Object evaluateFilterReadOnly(final Object modelImage) throws Throwable {
            final Object filter = getInputFilterHandle.invokeExact(modelImage);
            final Object env = getInputFilterEnvHandle.invokeExact(modelImage);
            return requestOutputValueHandle.invokeExact(filter, outputImageResourceKey, env);
        }

        void setFilteredImageOnEdt(final Object modelImage, final Object filteredImage) throws Throwable {
            setFilteredImageHandle.invokeExact(modelImage, filteredImage);
        }
    }

    private record UiAccessor(MethodHandle panelGetter, MethodHandle listGetter, MethodHandle updateListHandle) {
        private static final MethodType COMPONENT_GETTER = MethodType.methodType(Component.class, Object.class);
        private static final MethodType OBJECT_GETTER = MethodType.methodType(Object.class, Object.class);
        private static final MethodType VOID_UNARY = MethodType.methodType(void.class, Object.class);

        static Optional<UiAccessor> bind(final Class<?> modelClass) {
            if (!DATA_MODEL_CLASS.equals(modelClass.getName())) {
                return Optional.empty();
            }
            try {
                final HostTableHandleBinder binder =
                        HostTableHandleBinder.forLoader(HOST_BINDING_TABLE, modelClass.getClassLoader());
                final MethodHandle panelHandle = binder.virtual(modelClass, "dataModelPanel", COMPONENT_GETTER);
                final MethodHandle listHandle = binder.virtual(modelClass, "dataModelImageList", OBJECT_GETTER);
                final MethodHandle updateHandle = binder.virtual("modelImageListUpdateList", VOID_UNARY);
                return Optional.of(new UiAccessor(panelHandle, listHandle, updateHandle));
            } catch (HostHandles.HostMemberRefused | LinkageError | RuntimeException failure) {
                return Optional.empty();
            }
        }

        Component panel(final Object model) throws Throwable {
            return (Component) panelGetter.invokeExact(model);
        }

        Object list(final Object model) throws Throwable {
            if (panel(model) == null) {
                return null;
            }
            return listGetter.invokeExact(model);
        }

        void updateList(final Object list) throws Throwable {
            updateListHandle.invokeExact(list);
        }
    }

    private record Host(
            Class<?> imageResourceClass,
            MethodHandle getImage,
            MethodHandle createScaled,
            MethodHandle getBufferedImage,
            MethodHandle newWritableImage) {
        private static final MethodType OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);
        private static final MethodType CREATE_SCALED_TYPE =
                MethodType.methodType(Object.class, Object.class, int.class, int.class, Object.class);
        private static final MethodType OBJ_TO_BUFFERED = MethodType.methodType(BufferedImage.class, Object.class);
        private static final MethodType BUFFERED_TO_OBJ = MethodType.methodType(Object.class, BufferedImage.class);

        static Optional<Host> bind(final Class<?> srcImageClass) {
            try {
                final ClassLoader loader = srcImageClass.getClassLoader();
                if (loader == null || !IMAGE_RESOURCE_CLASS.equals(srcImageClass.getName())) {
                    return Optional.empty();
                }
                final MethodHandles.Lookup lookup = MethodHandles.lookup();
                final Class<?> writableClass = loader.loadClass(WRITABLE_IMAGE_CLASS);
                final Class<?> colorTypeClass = loader.loadClass(COLOR_TYPE_CLASS);
                return Optional.of(new Host(
                        srcImageClass,
                        lookup.unreflect(HostHandleBinder.publicMethod(srcImageClass, GET_IMAGE_METHOD))
                                .asType(OBJ_TO_OBJ),
                        lookup.unreflect(HostHandleBinder.publicMethod(
                                        writableClass, CREATE_SCALED_METHOD, int.class, int.class, colorTypeClass))
                                .asType(CREATE_SCALED_TYPE),
                        lookup.unreflect(HostHandleBinder.publicMethod(writableClass, GET_BUFFERED_IMAGE_METHOD))
                                .asType(OBJ_TO_BUFFERED),
                        lookup.unreflectConstructor(
                                        HostHandleBinder.publicConstructor(writableClass, BufferedImage.class))
                                .asType(BUFFERED_TO_OBJ)));
            } catch (ReflectiveOperationException
                    | LinkageError
                    | SecurityException
                    | WrongMethodTypeException failure) {
                return Optional.empty();
            }
        }

        Object buildSync(final Object srcImage, final int width, final int height, final Object colorType)
                throws Throwable {
            final Object full = getImage.invokeExact(srcImage);
            return createScaled.invokeExact(full, width, height, colorType);
        }

        BufferedImage buildScaledBuffer(
                final Object srcImage, final int width, final int height, final Object colorType) throws Exception {
            try {
                final Object scaledWritable = buildSync(srcImage, width, height, colorType);
                return (BufferedImage) getBufferedImage.invokeExact(scaledWritable);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw failure instanceof Exception ex ? ex : new IllegalStateException(failure);
            }
        }

        Object wrapBufferedImage(final BufferedImage bufferedImage) throws Throwable {
            return newWritableImage.invokeExact(bufferedImage);
        }
    }
}
