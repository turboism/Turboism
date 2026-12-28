package dev.turboism.adapter.cubism.optimization.atlas;

import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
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
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Decodes and downscales atlas layer preview images concurrently off the event dispatch thread
 * and backfills {@code previewImg} fields asynchronously via EDT completion callbacks.
 *
 * <p>{@code CModelImage.getFilteredImage()} still runs sequentially on EDT; only thread-safe
 * {@code CImageResource.getImage()} decoding and BICUBIC scaling run in background workers.
 * Each completed preview is applied on EDT via {@link EventQueue#invokeLater} guarded by a
 * session generation token and window-close cancellation.</p>
 */
public final class TextureAtlasPreviewImages implements AutoCloseable {

    static final int MAX_WORKERS_CAP = 12;
    private static final int MIN_WORKERS = 2;
    private static final int MAX_QUEUE_CAPACITY = 65_536;
    private static final Duration IDLE_KEEP_ALIVE = Duration.ofSeconds(30);
    private static final String WORKER_NAME = "turboism-texture-atlas-preview";
    private static final String LOG_COMPONENT = "texture-atlas-preview";
    private static final String SCALE_FAILED = "Parallel preview scaling failed, rebuilding on EDT";
    private static final String GRAPHICS_PACKAGE = "com.live2d.graphics.";
    private static final String IMAGE_RESOURCE_CLASS = GRAPHICS_PACKAGE + "CImageResource";
    private static final String WRITABLE_IMAGE_CLASS = GRAPHICS_PACKAGE + "CWritableImage";
    private static final String COLOR_TYPE_CLASS = GRAPHICS_PACKAGE + OptimizationAtlasHostNames.COLOR_TYPE_CLASS;
    private static final String MODEL_IMAGE_LIST_CLASS =
            "com.live2d.cubism.doc.modeling.ui.atlasEditor.modelImageList.TAE_ModelImageList";
    private static final String GET_IMAGE_METHOD = "getImage";
    private static final String CREATE_SCALED_METHOD = "createScaled";
    private static final String GET_BUFFERED_IMAGE_METHOD = "getJBufferedImage";

    private static final Map<ClassLoader, ThreadPoolExecutor> SHARED_POOLS = new WeakHashMap<>();

    private static final AtomicLong NEXT_GENERATION = new AtomicLong();
    private static final AtomicLong ACTIVE_GENERATION = new AtomicLong();
    private static final AtomicReference<TextureAtlasPreviewImages> ACTIVE_ASYNC_SESSION = new AtomicReference<>();

    private static final ReflectCaches.PerClassCache<Optional<Host>> HOST = ReflectCaches.perClass(Host::bind);

    private static final ReflectCaches.PerClassCache<Optional<UiAccessor>> UI_ACCESSOR =
            ReflectCaches.perClass(UiAccessor::bind);

    private final long generation;
    private final WeakReference<Object> modelRef;
    private final IdentityHashMap<Object, List<DedupeEntry>> deduplicated = new IdentityHashMap<>();
    private final ConcurrentLinkedQueue<CompletableFuture<BufferedImage>> submittedFutures =
            new ConcurrentLinkedQueue<>();
    private final AtomicInteger remainingCallbacks = new AtomicInteger();
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final AtomicBoolean listenerRegistered = new AtomicBoolean();
    private final CompletableFuture<Void> completionFuture = new CompletableFuture<>();
    private final AtomicReference<WeakReference<Window>> boundWindowRef = new AtomicReference<>();
    private final AWTEventListener windowCloseListener = this::onAwtWindowEvent;
    private ExecutorService executor;

    TextureAtlasPreviewImages(final Object model) {
        this.generation = NEXT_GENERATION.incrementAndGet();
        ACTIVE_GENERATION.set(this.generation);
        this.modelRef = model == null ? null : new WeakReference<>(model);
    }

    /** Cancels any active asynchronous preview session from a previous atlas open or model switch. */
    static void cancelActiveAsyncSession() {
        final TextureAtlasPreviewImages previous = ACTIVE_ASYNC_SESSION.getAndSet(null);
        if (previous != null) {
            previous.close();
        }
    }

    static TextureAtlasPreviewImages activeAsyncSessionForTest() {
        return ACTIVE_ASYNC_SESSION.get();
    }

    static boolean awaitActiveAsyncSessionForTest(final long timeout, final TimeUnit unit)
            throws InterruptedException, ExecutionException {
        final TextureAtlasPreviewImages active = ACTIVE_ASYNC_SESSION.get();
        if (active == null) {
            return true;
        }
        try {
            active.completionFuture.get(timeout, unit);
            return true;
        } catch (TimeoutException timedOut) {
            return false;
        }
    }

    /** Schedules preview generation within an active open session, or builds synchronously outside it. */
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
        return !cancelled.get() && ACTIVE_GENERATION.get() == generation;
    }

    /** Hands off in-flight preview tasks to complete asynchronously after {@code TAE_DataModel} returns. */
    void handoffAsync() {
        deduplicated.clear();
        executor = null;
        if (!hasPending() || !isSessionActive()) {
            close();
            return;
        }
        final TextureAtlasPreviewImages previous = ACTIVE_ASYNC_SESSION.getAndSet(this);
        if (previous != null && previous != this) {
            previous.close();
        }
        final Window window = resolveWindow(currentModel());
        if (window != null) {
            boundWindowRef.set(new WeakReference<>(window));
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
        final CompletableFuture<BufferedImage> future = CompletableFuture.supplyAsync(
                () -> {
                    if (!isSessionActive()) {
                        throw new CancellationException("Preview session cancelled");
                    }
                    try {
                        return bound.buildScaledBuffer(srcImage, width, height, colorType);
                    } catch (Exception failure) {
                        throw new CompletionException(failure);
                    }
                },
                pool);
        submittedFutures.add(future);
        entries.add(new DedupeEntry(width, height, colorType, future));
        return future;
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
        EventQueue.invokeLater(
                () -> applyOnEdt(bound, layerRef, srcImageRef, width, height, colorType, bufferedImage, failure));
    }

    private void applyOnEdt(
            final Host bound,
            final WeakReference<Object> layerRef,
            final WeakReference<Object> srcImageRef,
            final int width,
            final int height,
            final Object colorType,
            final BufferedImage bufferedImage,
            final Throwable failure) {
        try {
            if (!isSessionActive()) {
                return;
            }
            final Window window = ensureBoundWindow();
            if (window != null && !window.isDisplayable()) {
                close();
                return;
            }
            final Object layer = layerRef.get();
            if (layer == null) {
                return;
            }
            Object writable = null;
            if (failure != null) {
                final Throwable cause = unwrapCause(failure);
                if (cause instanceof CancellationException) {
                    return;
                }
                FatalErrors.rethrowIfFatal(cause);
                RuntimeDiagnostics.error(LOG_COMPONENT, SCALE_FAILED, cause);
                final Object srcImage = srcImageRef.get();
                if (srcImage != null) {
                    writable = fallbackSync(bound, srcImage, width, height, colorType);
                }
            } else if (bufferedImage != null) {
                try {
                    writable = bound.wrapBufferedImage(bufferedImage);
                } catch (Throwable wrapFailure) {
                    FatalErrors.rethrowIfFatal(wrapFailure);
                    RuntimeDiagnostics.error(LOG_COMPONENT, SCALE_FAILED, wrapFailure);
                    final Object srcImage = srcImageRef.get();
                    if (srcImage != null) {
                        writable = fallbackSync(bound, srcImage, width, height, colorType);
                    }
                }
            }
            if (writable != null && isSessionActive()) {
                try {
                    TextureAtlasLoading.assignLayerPreview(layer, writable);
                    requestIncrementalRepaint();
                } catch (Throwable assignFailure) {
                    FatalErrors.rethrowIfFatal(assignFailure);
                    RuntimeDiagnostics.error(LOG_COMPONENT, SCALE_FAILED, assignFailure);
                }
            }
        } finally {
            if (remainingCallbacks.decrementAndGet() == 0) {
                completeAndCleanup();
            }
        }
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

    private Window ensureBoundWindow() {
        final WeakReference<Window> existingRef = boundWindowRef.get();
        final Window existing = existingRef == null ? null : existingRef.get();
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
        final Component list = resolveList(model);
        if (list != null && list.isShowing()) {
            list.repaint();
        }
        if (panel.isShowing()) {
            panel.repaint();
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
        final WeakReference<Window> existingRef = boundWindowRef.get();
        Window known = existingRef == null ? null : existingRef.get();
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

    private void completeAndCleanup() {
        ACTIVE_ASYNC_SESSION.compareAndSet(this, null);
        unregisterWindowListener();
        submittedFutures.clear();
        deduplicated.clear();
        boundWindowRef.set(null);
        executor = null;
        completionFuture.complete(null);
    }

    @Override
    public void close() {
        cancelled.set(true);
        ACTIVE_ASYNC_SESSION.compareAndSet(this, null);
        unregisterWindowListener();
        CompletableFuture<BufferedImage> future;
        while ((future = submittedFutures.poll()) != null) {
            future.cancel(true);
        }
        deduplicated.clear();
        boundWindowRef.set(null);
        executor = null;
        completionFuture.complete(null);
    }

    private static Component resolvePanel(final Object model) {
        if (model == null) return null;
        if (model instanceof Component comp) return comp;
        final Optional<UiAccessor> accessor = UI_ACCESSOR.get(model.getClass());
        if (accessor.isEmpty()) return null;
        try {
            return accessor.get().panel(model);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static Component resolveList(final Object model) {
        if (model == null || model instanceof Component) return null;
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

    private record UiAccessor(MethodHandle panelGetter, MethodHandle listGetter) {
        private static final MethodType COMPONENT_GETTER = MethodType.methodType(Component.class, Object.class);

        static Optional<UiAccessor> bind(final Class<?> modelClass) {
            try {
                Method panelMethod = null;
                Method listMethod = null;
                for (final Method method : modelClass.getMethods()) {
                    if (Modifier.isStatic(method.getModifiers()) || method.getParameterCount() != 0) {
                        continue;
                    }
                    final Class<?> ret = method.getReturnType();
                    if (MODEL_IMAGE_LIST_CLASS.equals(ret.getName())) {
                        listMethod = method;
                    } else if (JPanel.class.isAssignableFrom(ret)) {
                        if (panelMethod != null) {
                            panelMethod = null;
                            break;
                        }
                        panelMethod = method;
                    }
                }
                if (panelMethod == null) {
                    return Optional.empty();
                }
                final MethodHandles.Lookup lookup = MethodHandles.lookup();
                final MethodHandle panelHandle = lookup.unreflect(panelMethod).asType(COMPONENT_GETTER);
                final MethodHandle listHandle =
                        listMethod == null ? null : lookup.unreflect(listMethod).asType(COMPONENT_GETTER);
                return Optional.of(new UiAccessor(panelHandle, listHandle));
            } catch (ReflectiveOperationException
                    | LinkageError
                    | SecurityException
                    | WrongMethodTypeException failure) {
                return Optional.empty();
            }
        }

        Component panel(final Object model) throws Throwable {
            return (Component) panelGetter.invokeExact(model);
        }

        Component list(final Object model) throws Throwable {
            return listGetter == null ? null : (Component) listGetter.invokeExact(model);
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
                        lookup.unreflect(ReflectAccess.publicMethod(srcImageClass, GET_IMAGE_METHOD))
                                .asType(OBJ_TO_OBJ),
                        lookup.unreflect(ReflectAccess.publicMethod(
                                        writableClass, CREATE_SCALED_METHOD, int.class, int.class, colorTypeClass))
                                .asType(CREATE_SCALED_TYPE),
                        lookup.unreflect(ReflectAccess.publicMethod(writableClass, GET_BUFFERED_IMAGE_METHOD))
                                .asType(OBJ_TO_BUFFERED),
                        lookup.unreflectConstructor(ReflectAccess.publicConstructor(writableClass, BufferedImage.class))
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
