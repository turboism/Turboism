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
    private static final String HOST_BINDING_TABLE = "atlas-preview-images";
    private static final String GRAPHICS_PACKAGE = "com.live2d.graphics.";
    private static final String IMAGE_RESOURCE_CLASS = GRAPHICS_PACKAGE + "CImageResource";
    private static final String WRITABLE_IMAGE_CLASS = GRAPHICS_PACKAGE + "CWritableImage";
    private static final String COLOR_TYPE_CLASS = GRAPHICS_PACKAGE + OptimizationAtlasHostNames.COLOR_TYPE_CLASS;
    private static final String DATA_MODEL_CLASS = "com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.TAE_DataModel";
    private static final String EDIT_LAYER_CLASS =
            "com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.TAE__EditLayer_ModelImage";
    private static final String GET_IMAGE_METHOD = "getImage";
    private static final String CREATE_SCALED_METHOD = hostSymbol("writableImage.createScaled");
    private static final String GET_BUFFERED_IMAGE_METHOD = hostSymbol("writableImage.getJBufferedImage");

    private static final Map<ClassLoader, ThreadPoolExecutor> SHARED_POOLS = new WeakHashMap<>();

    private static final AtomicLong NEXT_GENERATION = new AtomicLong();
    private static final Object ACTIVE_SESSIONS_LOCK = new Object();
    private static final Set<TextureAtlasPreviewImages> ACTIVE_SESSIONS =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private static volatile Consumer<Runnable> edtPoster = EventQueue::invokeLater;

    private static final ReflectCaches.PerClassCache<Optional<Host>> HOST = ReflectCaches.perClass(Host::bind);

    private static final ReflectCaches.PerClassCache<Optional<UiAccessor>> UI_ACCESSOR =
            ReflectCaches.perClass(UiAccessor::bind);

    private static final ReflectCaches.PerClassCache<Optional<MethodHandle>> LAYER_SET_DIRTY =
            ReflectCaches.perClass(TextureAtlasPreviewImages::bindLayerSetDirty);

    private final long generation;
    private final WeakReference<Object> modelRef;
    private final IdentityHashMap<Object, List<DedupeEntry>> deduplicated = new IdentityHashMap<>();
    private final TextureAtlasFilteredImagePreloader filteredImagePreloader = new TextureAtlasFilteredImagePreloader();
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
        final TextureAtlasPreviewImages batch = TextureAtlasLoading.previewBatch();
        return TextureAtlasFilteredImagePreloader.resolve(
                modelImage,
                batch == null ? null : batch.filteredImagePreloader,
                batch == null ? () -> false : batch::isSessionActive);
    }

    /**
     * Precomputes read-only {@code CModelImage.getFilteredImage()} filter graphs off-EDT for
     * model images in {@code modelSource} that satisfy thread-safety preconditions.
     */
    void preloadFilteredImages(final Object modelSource) {
        filteredImagePreloader.preload(modelSource, this::isSessionActive);
    }

    private void cancelFilteredImagePrecomputation() {
        filteredImagePreloader.cancelAll();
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

    static Throwable unwrapCause(final Throwable failure) {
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
