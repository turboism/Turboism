package dev.turboism.adapter.cubism.optimization.atlas;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.invoke.WrongMethodTypeException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * Package-private collaborator for {@link TextureAtlasPreviewImages} that precomputes read-only
 * {@code CModelImage.getFilteredImage()} evaluations off-EDT and binds results safely on EDT.
 */
final class TextureAtlasFilteredImagePreloader {

    private static final String LOG_COMPONENT = "texture-atlas-preview";
    private static final String FILTER_PRECOMPUTE_FAILED =
            "Off-EDT filtered image precomputation failed, falling back to EDT";
    private static final String HOST_BINDING_TABLE = "atlas-preview-images";
    private static final String MODEL_SOURCE_CLASS = "com.live2d.cubism.doc.model.CModelSource";
    private static final String MODEL_IMAGE_CLASS = "com.live2d.cubism.doc.model.texture.modelImage.CModelImage";
    private static final int FILTER_STATE_PENDING = 0;
    private static final int FILTER_STATE_RUNNING = 1;
    private static final int FILTER_STATE_DONE = 2;
    private static final int FILTER_STATE_CLAIMED_BY_EDT = 3;

    private static final ReflectCaches.PerClassCache<Optional<FilteredImageHost>> FILTER_HOST =
            ReflectCaches.perClass(FilteredImageHost::bindForModelImage);

    private static final ReflectCaches.PerClassCache<Optional<ModelSourceTraversal>> MODEL_SOURCE_TRAVERSAL =
            ReflectCaches.perClass(ModelSourceTraversal::bind);

    private final IdentityHashMap<Object, FilteredImageTask> precomputedFilteredImages = new IdentityHashMap<>();
    private final ConcurrentLinkedQueue<Future<?>> filteredImageFutures = new ConcurrentLinkedQueue<>();

    /**
     * Resolves {@code CModelImage.getFilteredImage()} on EDT, consuming an off-EDT precomputed
     * filtered image when available and safely falling back to {@code getFilteredImage()} otherwise.
     */
    static Object resolve(
            final Object modelImage,
            final TextureAtlasFilteredImagePreloader activePreloader,
            final BooleanSupplier isSessionActive)
            throws Throwable {
        Objects.requireNonNull(modelImage, "modelImage");
        final FilteredImageHost filterHost =
                FILTER_HOST.get(modelImage.getClass()).orElseThrow(IllegalStateException::new);
        if (activePreloader == null) {
            return filterHost.getFilteredImage(modelImage);
        }
        return activePreloader.consumeOrCompute(filterHost, modelImage, isSessionActive);
    }

    /**
     * Precomputes read-only {@code CModelImage.getFilteredImage()} filter graphs off-EDT for
     * model images in {@code modelSource} that satisfy thread-safety preconditions.
     */
    void preload(final Object modelSource, final BooleanSupplier isSessionActive) {
        if (modelSource == null || !isSessionActive.getAsBoolean()) {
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
        final ExecutorService pool = TextureAtlasPreviewImages.sharedPool(
                filterHost.modelImageClass().getClassLoader());
        for (int i = 0; i < modelImages.size(); i++) {
            final Object modelImage = modelImages.get(i);
            if (!isSessionActive.getAsBoolean() || precomputedFilteredImages.containsKey(modelImage)) {
                continue;
            }
            if (!isEligibleForOffEdtFilter(filterHost, modelImage)) {
                continue;
            }
            final FilteredImageTask task = new FilteredImageTask();
            precomputedFilteredImages.put(modelImage, task);
            try {
                final Future<?> workerFuture =
                        pool.submit(() -> runFilteredImageWorker(filterHost, modelImage, task, isSessionActive));
                filteredImageFutures.add(workerFuture);
            } catch (RejectedExecutionException rejected) {
                precomputedFilteredImages.remove(modelImage);
                RuntimeDiagnostics.error(LOG_COMPONENT, FILTER_PRECOMPUTE_FAILED, rejected);
                break;
            }
        }
    }

    void cancelAll() {
        precomputedFilteredImages.clear();
        Future<?> workerFuture;
        while ((workerFuture = filteredImageFutures.poll()) != null) {
            workerFuture.cancel(true);
        }
    }

    private boolean isEligibleForOffEdtFilter(final FilteredImageHost filterHost, final Object modelImage) {
        try {
            // Skip already-cached images (already O(1) on EDT).
            if (filterHost.rawFilteredImage(modelImage) != null) {
                return false;
            }
            // Warm _materialLocalToCanvasTransform on EDT before submitting off-EDT filter evaluation
            // so TAE_DataModel's subsequent EDT transform reads hit the cached field instead of sharing inputFilterEnv.
            if (filterHost.rawLocalToCanvasTransform(modelImage) == null) {
                if (!filterHost.warmLocalToCanvasTransformOnEdt(modelImage)
                        || filterHost.rawLocalToCanvasTransform(modelImage) == null) {
                    return false;
                }
            }
            return filterHost.inputFilter(modelImage) != null && filterHost.inputFilterEnv(modelImage) != null;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private void runFilteredImageWorker(
            final FilteredImageHost filterHost,
            final Object modelImage,
            final FilteredImageTask task,
            final BooleanSupplier isSessionActive) {
        if (!isSessionActive.getAsBoolean() || Thread.currentThread().isInterrupted()) {
            task.future().cancel(false);
            return;
        }
        if (!task.state().compareAndSet(FILTER_STATE_PENDING, FILTER_STATE_RUNNING)) {
            task.future().cancel(false);
            return;
        }
        try {
            final Object filtered = filterHost.evaluateFilterReadOnly(modelImage);
            if (!isSessionActive.getAsBoolean() || Thread.currentThread().isInterrupted()) {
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

    private Object consumeOrCompute(
            final FilteredImageHost filterHost, final Object modelImage, final BooleanSupplier isSessionActive)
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
            if (precomputed != null && isSessionActive.getAsBoolean()) {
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
            final Throwable cause = TextureAtlasPreviewImages.unwrapCause(failure);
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
                final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(HOST_BINDING_TABLE, loader);
                return Optional.of(new ModelSourceTraversal(
                        binder.virtual(modelSourceClass, "modelSourceGetTextureManager", OBJ_TO_OBJ),
                        binder.virtual("textureManagerGetTextureAtlases", OBJ_TO_OBJ),
                        binder.virtual("textureAtlasGetModelImages", OBJ_TO_OBJ),
                        binder.virtual("modelImageEntryGetModelImage", OBJ_TO_OBJ)));
            } catch (HostHandles.HostMemberRefused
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
            MethodHandle getLocalToCanvasTransformHandle,
            MethodHandle setFilteredImageHandle,
            MethodHandle getInputFilterHandle,
            MethodHandle getInputFilterEnvHandle,
            MethodHandle requestOutputValueHandle,
            Object outputImageResourceKey) {
        private static final MethodType ZERO_TO_OBJ = MethodType.methodType(Object.class);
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
                final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(HOST_BINDING_TABLE, loader);
                final MethodHandle getFiltered =
                        binder.virtual(modelImageClass, "modelImageGetFilteredImage", OBJ_TO_OBJ);

                MethodHandle rawFiltered = null;
                MethodHandle rawTransform = null;
                MethodHandle getTransform = null;
                MethodHandle setFiltered = null;
                MethodHandle getInputFilter = null;
                MethodHandle getInputFilterEnv = null;
                MethodHandle requestOutput = null;
                Object outputKey = null;

                try {
                    rawFiltered = binder.getter(modelImageClass, "modelImageRawFilteredImage", OBJ_TO_OBJ);
                    rawTransform = binder.getter(modelImageClass, "modelImageRawLocalToCanvasTransform", OBJ_TO_OBJ);
                    setFiltered = binder.virtual(modelImageClass, "modelImageSetFilteredImage", OBJ_OBJ_TO_VOID);
                    getInputFilter = binder.virtual(modelImageClass, "modelImageGetInputFilter", OBJ_TO_OBJ);
                    getInputFilterEnv = binder.virtual(modelImageClass, "modelImageGetInputFilterEnv", OBJ_TO_OBJ);
                    requestOutput = binder.virtual("filterSetRequestOutputValue", REQUEST_OUTPUT_TYPE);
                    final MethodHandle outputKeyGetter =
                            binder.getter("modelImageFilterEnvOutputImageResource", ZERO_TO_OBJ);
                    outputKey = outputKeyGetter.invokeExact();
                    try {
                        getTransform =
                                binder.virtual(modelImageClass, "modelImageGetLocalToCanvasTransform", OBJ_TO_OBJ);
                    } catch (HostHandles.HostMemberRefused
                            | LinkageError
                            | SecurityException
                            | WrongMethodTypeException unavailable) {
                        // Optional transform warmup unavailable; uncached transforms will fall back to EDT.
                        getTransform = null;
                    }
                } catch (Throwable ignored) {
                    FatalErrors.rethrowIfFatal(ignored);
                    // Read-only off-EDT filter path unavailable; fall back safely to getFilteredImage() on EDT.
                    rawFiltered = null;
                    rawTransform = null;
                    getTransform = null;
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
                        getTransform,
                        setFiltered,
                        getInputFilter,
                        getInputFilterEnv,
                        requestOutput,
                        outputKey));
            } catch (HostHandles.HostMemberRefused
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

        boolean warmLocalToCanvasTransformOnEdt(final Object modelImage) throws Throwable {
            if (getLocalToCanvasTransformHandle == null) {
                return false;
            }
            final Object transform = getLocalToCanvasTransformHandle.invokeExact(modelImage);
            return transform != null;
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
}
