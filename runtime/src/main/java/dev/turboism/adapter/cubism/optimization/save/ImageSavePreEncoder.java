package dev.turboism.adapter.cubism.optimization.save;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.image.BufferedImage;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Concurrently pre-encodes dirty {@code CImageResource} buffers before {@code UUSerialize}
 * traverses and serializes a model source.
 */
public final class ImageSavePreEncoder {

    private static final String MODEL_SOURCE_CLASS = "com.live2d.cubism.doc.model.CModelSource";
    private static final String IMAGE_RESOURCE_CLASS = "com.live2d.graphics.CImageResource";
    private static final String WRITABLE_IMAGE_CLASS = "com.live2d.graphics.CWritableImage";
    private static final String TEXTURE_MANAGER_CLASS = "com.live2d.cubism.doc.model.texture.CTextureManager";
    private static final String TEXTURE_ATLAS_CLASS = "com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas";
    private static final String MODEL_IMAGE_CLASS = "com.live2d.cubism.doc.model.texture.modelImage.CModelImage";
    private static final String TEXTURE_GROUP_CLASS = "com.live2d.cubism.doc.model.texture.TextureImageGroup";
    private static final String TEXTURE_IMAGE_CLASS = "com.live2d.cubism.doc.model.texture.CTextureImage";
    private static final String LAYERED_WRAPPER_CLASS = "com.live2d.cubism.doc.model.texture.LayeredImageWrapper";
    private static final String LAYERED_IMAGE_CLASS = "com.live2d.cubism.doc.resources.CLayeredImage";
    private static final String LAYER_SET_CLASS = "com.live2d.cubism.doc.resources.LayerSet";
    private static final String LAYER_CLASS = "com.live2d.cubism.doc.resources.CLayer";
    private static final String HOST_BINDING_TABLE = "atlas-preview-images";
    private static final String RAW_FILTERED_IMAGE_BINDING = "modelImageRawFilteredImage";

    private static final int MIN_PARALLEL_RESOURCES = 2;
    private static final int MIN_POOL_THREADS = 2;
    private static final int MAX_POOL_THREADS = 6;
    private static final int MAX_QUEUE_CAPACITY = 4096;
    static final long LARGE_ATLAS_PIXEL_THRESHOLD = 16_777_216L;
    static final int MAX_LARGE_ATLAS_CONCURRENCY = 3;
    static final long MAX_LARGE_ATLAS_IN_FLIGHT_PIXELS = 67_108_864L;
    private static final long MAX_REGULAR_IN_FLIGHT_PIXELS = 64_000_000L;
    private static final long HEAP_RESERVE_BYTES = 128L * 1024L * 1024L;
    private static final long BYTES_PER_IN_FLIGHT_PIXEL = 8L;
    private static final String WORKER_THREAD_PREFIX = "save-png-encode";

    private static final Object BUDGET_LOCK = new Object();
    private static long regularInFlightPixels;
    private static long largeAtlasInFlightPixels;
    private static int largeAtlasInFlightCount;
    private static final AtomicLong IN_FLIGHT_PIXELS = new AtomicLong();
    private static volatile SaveHandles cachedHandles;
    private static volatile ExecutorService encodePool;

    private ImageSavePreEncoder() {}

    /**
     * Pre-encodes dirty image resources reachable from {@code rootObject} when at least two
     * resources lack serialized PNG bytes.
     *
     * @param rootObject serialized model or document root passed into {@code UUSerialize.serialize_exe}
     */
    public static void preEncodeBeforeSerialize(final Object rootObject) {
        preEncodeBeforeSerialize(rootObject, null, ImageSavePreEncoder::defaultAvailableHeapBytes);
    }

    static void preEncodeBeforeSerialize(final Object rootObject, final ExecutorService overridePool) {
        preEncodeBeforeSerialize(rootObject, overridePool, ImageSavePreEncoder::defaultAvailableHeapBytes);
    }

    static void preEncodeBeforeSerialize(
            final Object rootObject, final ExecutorService overridePool, final LongSupplier availableHeapBytes) {
        if (rootObject == null
                || !MODEL_SOURCE_CLASS.equals(rootObject.getClass().getName())) {
            return;
        }
        final SaveHandles handles = resolveHandles(rootObject.getClass().getClassLoader());
        if (handles == null) {
            return;
        }
        final List<PendingEncode> candidates = collectDirtyResources(rootObject, handles);
        if (candidates.size() < MIN_PARALLEL_RESOURCES) {
            return;
        }
        final List<PendingEncode> regularCandidates = new ArrayList<>(candidates.size());
        final List<PendingEncode> largeAtlasCandidates = new ArrayList<>();
        for (final PendingEncode candidate : candidates) {
            if (candidate.pixels >= LARGE_ATLAS_PIXEL_THRESHOLD) {
                largeAtlasCandidates.add(candidate);
            } else {
                regularCandidates.add(candidate);
            }
        }
        final LongSupplier heapSupplier =
                availableHeapBytes != null ? availableHeapBytes : ImageSavePreEncoder::defaultAvailableHeapBytes;
        final List<Future<byte[]>> regularFutures = new ArrayList<>(regularCandidates.size());
        final List<Future<byte[]>> largeAtlasFutures = new ArrayList<>(largeAtlasCandidates.size());
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        long addedByteCount = 0L;
        try {
            final ExecutorService pool = overridePool != null ? overridePool : getOrCreatePool(handles.loader);
            for (final PendingEncode largeTask : largeAtlasCandidates) {
                if (isCancelledOrInterrupted(cancelled)) {
                    cancelled.set(true);
                    break;
                }
                try {
                    largeAtlasFutures.add(
                            pool.submit(() -> encodeLargeAtlasCandidate(largeTask, handles, cancelled, heapSupplier)));
                } catch (final RejectedExecutionException saturated) {
                    if (isCancelledOrInterrupted(cancelled)) {
                        cancelled.set(true);
                        break;
                    }
                    largeAtlasFutures.add(CompletableFuture.completedFuture(
                            encodeLargeAtlasCandidate(largeTask, handles, cancelled, heapSupplier)));
                }
            }
            for (final PendingEncode task : regularCandidates) {
                if (isCancelledOrInterrupted(cancelled)) {
                    cancelled.set(true);
                    break;
                }
                try {
                    regularFutures.add(
                            pool.submit(() -> encodeRegularCandidate(task, handles, cancelled, heapSupplier)));
                } catch (final RejectedExecutionException saturated) {
                    if (isCancelledOrInterrupted(cancelled)) {
                        cancelled.set(true);
                        break;
                    }
                    regularFutures.add(CompletableFuture.completedFuture(
                            encodeRegularCandidate(task, handles, cancelled, heapSupplier)));
                }
            }
            addedByteCount += collectAndWriteBack(largeAtlasCandidates, largeAtlasFutures, handles, cancelled);
            addedByteCount += collectAndWriteBack(regularCandidates, regularFutures, handles, cancelled);
        } finally {
            cancelled.set(true);
            cancelPendingFutures(regularFutures, largeAtlasFutures);
        }
        if (addedByteCount > 0L && handles.getByteDataBytes != null && handles.setByteDataBytes != null) {
            try {
                final int currentBytes = (int) handles.getByteDataBytes.invoke();
                handles.setByteDataBytes.invoke((int) Math.min(Integer.MAX_VALUE, currentBytes + addedByteCount));
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }

    private static long collectAndWriteBack(
            final List<PendingEncode> candidates,
            final List<Future<byte[]>> futures,
            final SaveHandles handles,
            final AtomicBoolean cancelled) {
        long addedByteCount = 0L;
        for (int i = 0; i < futures.size(); i++) {
            if (cancelled.get()) {
                break;
            }
            final byte[] encoded;
            try {
                encoded = futures.get(i).get();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                cancelled.set(true);
                break;
            } catch (final ExecutionException failed) {
                if (failed.getCause() != null) {
                    FatalErrors.rethrowIfFatal(failed.getCause());
                }
                continue;
            } catch (final CancellationException ignored) {
                continue;
            }
            if (encoded == null || cancelled.get()) {
                continue;
            }
            addedByteCount += writeBackEncoded(candidates.get(i).resource, encoded, handles);
        }
        return addedByteCount;
    }

    private static long writeBackEncoded(final Object resource, final byte[] encoded, final SaveHandles handles) {
        synchronized (resource) {
            try {
                if (!(boolean) handles.isDisposed.invoke(resource)
                        && (byte[]) handles.getImageFileBuf.invoke(resource) == null) {
                    handles.setImageFileBuf.invoke(resource, encoded);
                    return encoded.length;
                }
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        return 0L;
    }

    private static void cancelPendingFutures(
            final List<Future<byte[]>> regularFutures, final List<Future<byte[]>> largeAtlasFutures) {
        boolean cancelledAny = cancelFutureList(regularFutures);
        cancelledAny |= cancelFutureList(largeAtlasFutures);
        if (cancelledAny) {
            synchronized (BUDGET_LOCK) {
                BUDGET_LOCK.notifyAll();
            }
        }
    }

    private static boolean cancelFutureList(final List<Future<byte[]>> futures) {
        boolean cancelledAny = false;
        for (final Future<byte[]> future : futures) {
            if (!future.isDone()) {
                future.cancel(true);
                cancelledAny = true;
            }
        }
        return cancelledAny;
    }

    private static boolean isCancelledOrInterrupted(final AtomicBoolean cancelled) {
        return cancelled.get() || Thread.currentThread().isInterrupted();
    }

    private static byte[] encodeRegularCandidate(
            final PendingEncode candidate,
            final SaveHandles handles,
            final AtomicBoolean cancelled,
            final LongSupplier availableHeapBytes) {
        if (isCancelledOrInterrupted(cancelled)) {
            return null;
        }
        final long pixels = candidate.pixels;
        if (!acquireRegularPixelBudget(pixels, cancelled, availableHeapBytes)) {
            return null;
        }
        IN_FLIGHT_PIXELS.addAndGet(pixels);
        try {
            if (isCancelledOrInterrupted(cancelled)) {
                return null;
            }
            final byte[] fast = ImageSaveFastPngSupport.encodePngSequentialIfSupported(candidate.bufferedImage);
            if (fast != null) {
                return fast;
            }
            if (isCancelledOrInterrupted(cancelled)) {
                return null;
            }
            return (byte[]) handles.getPngBytes.invoke(candidate.writableImage);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        } finally {
            IN_FLIGHT_PIXELS.addAndGet(-pixels);
            releaseRegularPixelBudget(pixels);
        }
    }

    private static byte[] encodeLargeAtlasCandidate(
            final PendingEncode candidate,
            final SaveHandles handles,
            final AtomicBoolean cancelled,
            final LongSupplier availableHeapBytes) {
        if (isCancelledOrInterrupted(cancelled)) {
            return null;
        }
        final long pixels = candidate.pixels;
        if (!acquireLargeAtlasBudget(pixels, cancelled, availableHeapBytes)) {
            return null;
        }
        IN_FLIGHT_PIXELS.addAndGet(pixels);
        try {
            if (isCancelledOrInterrupted(cancelled)) {
                return null;
            }
            final byte[] fast = ImageSaveFastPngSupport.encodePngInterruptibleIfSupported(candidate.bufferedImage);
            if (fast != null) {
                return fast;
            }
            if (isCancelledOrInterrupted(cancelled)) {
                return null;
            }
            return (byte[]) handles.getPngBytes.invoke(candidate.writableImage);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        } finally {
            IN_FLIGHT_PIXELS.addAndGet(-pixels);
            releaseLargeAtlasBudget(pixels);
        }
    }

    private static List<PendingEncode> collectDirtyResources(final Object modelSource, final SaveHandles handles) {
        final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        final List<Object> resources = new ArrayList<>();
        try {
            final Object textureManager = handles.getTextureManager.invoke(modelSource);
            if (textureManager == null) {
                return List.of();
            }
            collectFromList(
                    handles.getTextureAtlases.invoke(textureManager), handles.getCachedAtlasImage, seen, resources);
            collectFromList(
                    handles.getAllModelImages.invoke(textureManager), handles.getRawFilteredImage, seen, resources);
            if (handles.getTextureList != null && handles.getTextureGroupChildren != null) {
                final Object texGroup = handles.getTextureList.invoke(textureManager);
                if (texGroup != null) {
                    collectFromList(
                            handles.getTextureGroupChildren.invoke(texGroup),
                            handles.getTextureImageResource,
                            seen,
                            resources);
                }
            }
            if (handles.getRawImages != null
                    && handles.getWrappedLayeredImage != null
                    && handles.getLayerSet != null
                    && handles.getLayerEntryList != null
                    && handles.getLayerImageResource != null) {
                final Object rawImages = handles.getRawImages.invoke(textureManager);
                if (rawImages instanceof List<?> wrapperList) {
                    for (final Object wrapper : wrapperList) {
                        if (wrapper == null) {
                            continue;
                        }
                        final Object layered = handles.getWrappedLayeredImage.invoke(wrapper);
                        if (layered == null) {
                            continue;
                        }
                        final Object layerSet = handles.getLayerSet.invoke(layered);
                        if (layerSet == null) {
                            continue;
                        }
                        collectLayerList(
                                handles.getLayerEntryList.invoke(layerSet),
                                handles.layerClass,
                                handles.getLayerImageResource,
                                seen,
                                resources);
                    }
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return List.of();
        }
        if (resources.isEmpty()) {
            return List.of();
        }
        final List<PendingEncode> dirty = new ArrayList<>(resources.size());
        for (final Object resource : resources) {
            synchronized (resource) {
                try {
                    if ((boolean) handles.isDisposed.invoke(resource)) {
                        continue;
                    }
                    if ((byte[]) handles.getImageFileBuf.invoke(resource) != null) {
                        continue;
                    }
                    final Object writable = handles.getImageOrNull.invoke(resource);
                    if (writable == null) {
                        continue;
                    }
                    final BufferedImage bi = (BufferedImage) handles.getJBufferedImage.invoke(writable);
                    if (bi == null || bi.getWidth() <= 0 || bi.getHeight() <= 0) {
                        continue;
                    }
                    dirty.add(new PendingEncode(resource, writable, bi, (long) bi.getWidth() * bi.getHeight()));
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                }
            }
        }
        return dirty;
    }

    private static void collectFromList(
            final Object maybeList, final MethodHandle getter, final Set<Object> seen, final List<Object> out)
            throws Throwable {
        if (getter == null || !(maybeList instanceof List<?> items)) {
            return;
        }
        for (final Object item : items) {
            if (item == null) {
                continue;
            }
            final Object resource = getter.invoke(item);
            if (resource != null && seen.add(resource)) {
                out.add(resource);
            }
        }
    }

    private static void collectLayerList(
            final Object maybeList,
            final Class<?> layerClass,
            final MethodHandle getter,
            final Set<Object> seen,
            final List<Object> out)
            throws Throwable {
        if (layerClass == null || !(maybeList instanceof List<?> entries)) {
            return;
        }
        for (final Object entry : entries) {
            if (layerClass.isInstance(entry)) {
                final Object resource = getter.invoke(entry);
                if (resource != null && seen.add(resource)) {
                    out.add(resource);
                }
            }
        }
    }

    private static boolean acquireRegularPixelBudget(
            final long pixels, final AtomicBoolean cancelled, final LongSupplier availableHeapBytes) {
        synchronized (BUDGET_LOCK) {
            while (!isCancelledOrInterrupted(cancelled)
                    && regularInFlightPixels > 0L
                    && regularInFlightPixels + pixels > effectiveRegularPixelBudget(availableHeapBytes.getAsLong())) {
                try {
                    BUDGET_LOCK.wait();
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            if (isCancelledOrInterrupted(cancelled)) {
                return false;
            }
            regularInFlightPixels += pixels;
            return true;
        }
    }

    private static void releaseRegularPixelBudget(final long pixels) {
        synchronized (BUDGET_LOCK) {
            regularInFlightPixels = Math.max(0L, regularInFlightPixels - pixels);
            BUDGET_LOCK.notifyAll();
        }
    }

    private static boolean acquireLargeAtlasBudget(
            final long pixels, final AtomicBoolean cancelled, final LongSupplier availableHeapBytes) {
        synchronized (BUDGET_LOCK) {
            while (!isCancelledOrInterrupted(cancelled)
                    && largeAtlasInFlightCount > 0
                    && (largeAtlasInFlightCount >= MAX_LARGE_ATLAS_CONCURRENCY
                            || largeAtlasInFlightPixels + pixels
                                    > effectiveLargeAtlasPixelBudget(availableHeapBytes.getAsLong()))) {
                try {
                    BUDGET_LOCK.wait();
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            if (isCancelledOrInterrupted(cancelled)) {
                return false;
            }
            largeAtlasInFlightCount++;
            largeAtlasInFlightPixels += pixels;
            return true;
        }
    }

    private static void releaseLargeAtlasBudget(final long pixels) {
        synchronized (BUDGET_LOCK) {
            largeAtlasInFlightCount = Math.max(0, largeAtlasInFlightCount - 1);
            largeAtlasInFlightPixels = Math.max(0L, largeAtlasInFlightPixels - pixels);
            BUDGET_LOCK.notifyAll();
        }
    }

    static long effectiveRegularPixelBudget(final long availableHeapBytes) {
        return Math.min(MAX_REGULAR_IN_FLIGHT_PIXELS, dynamicHeapPixelBudget(availableHeapBytes));
    }

    static long effectiveLargeAtlasPixelBudget(final long availableHeapBytes) {
        return Math.min(MAX_LARGE_ATLAS_IN_FLIGHT_PIXELS, dynamicHeapPixelBudget(availableHeapBytes));
    }

    private static long dynamicHeapPixelBudget(final long availableHeapBytes) {
        final long usableBytes = Math.max(0L, availableHeapBytes - HEAP_RESERVE_BYTES);
        return usableBytes / BYTES_PER_IN_FLIGHT_PIXEL;
    }

    private static long defaultAvailableHeapBytes() {
        final Runtime runtime = Runtime.getRuntime();
        final long maxMemory = runtime.maxMemory();
        if (maxMemory == Long.MAX_VALUE) {
            return runtime.freeMemory();
        }
        final long usedMemory = runtime.totalMemory() - runtime.freeMemory();
        return Math.max(0L, maxMemory - usedMemory);
    }

    static long currentInFlightPixels() {
        return IN_FLIGHT_PIXELS.get();
    }

    private static ExecutorService getOrCreatePool(final ClassLoader loader) {
        final ExecutorService existing = encodePool;
        if (existing != null) {
            return existing;
        }
        synchronized (ImageSavePreEncoder.class) {
            if (encodePool == null) {
                final int cpus = Runtime.getRuntime().availableProcessors();
                final int workers = Math.min(MAX_POOL_THREADS, Math.max(MIN_POOL_THREADS, cpus - 1));
                final ClassLoader effective =
                        loader != null ? loader : RuntimeThreads.contextClassLoader(ImageSavePreEncoder.class);
                encodePool = RuntimeThreads.fixedLane(
                        workers, MAX_QUEUE_CAPACITY, RuntimeThreads.daemonThreads(WORKER_THREAD_PREFIX, effective));
            }
            return encodePool;
        }
    }

    private static SaveHandles resolveHandles(final ClassLoader loader) {
        final SaveHandles current = cachedHandles;
        if (current != null && current.loader == loader) {
            return current;
        }
        synchronized (ImageSavePreEncoder.class) {
            final SaveHandles recheck = cachedHandles;
            if (recheck != null && recheck.loader == loader) {
                return recheck;
            }
            final SaveHandles created = buildHandles(loader);
            if (created != null) {
                cachedHandles = created;
            }
            return created;
        }
    }

    private static SaveHandles buildHandles(final ClassLoader loader) {
        try {
            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final Class<?> modelSourceClass = HostClassCache.load(loader, MODEL_SOURCE_CLASS, false);
            final Class<?> textureManagerClass = HostClassCache.load(loader, TEXTURE_MANAGER_CLASS, false);
            final Class<?> textureAtlasClass = HostClassCache.load(loader, TEXTURE_ATLAS_CLASS, false);
            final Class<?> modelImageClass = HostClassCache.load(loader, MODEL_IMAGE_CLASS, false);
            final Class<?> textureGroupClass = HostClassCache.load(loader, TEXTURE_GROUP_CLASS, false);
            final Class<?> textureImageClass = HostClassCache.load(loader, TEXTURE_IMAGE_CLASS, false);
            final Class<?> wrapperClass = HostClassCache.load(loader, LAYERED_WRAPPER_CLASS, false);
            final Class<?> layeredClass = HostClassCache.load(loader, LAYERED_IMAGE_CLASS, false);
            final Class<?> layerSetClass = HostClassCache.load(loader, LAYER_SET_CLASS, false);
            final Class<?> layerClass = HostClassCache.load(loader, LAYER_CLASS, false);
            final Class<?> resourceClass = HostClassCache.load(loader, IMAGE_RESOURCE_CLASS, false);
            final Class<?> writableClass = HostClassCache.load(loader, WRITABLE_IMAGE_CLASS, false);

            return new SaveHandles(
                    loader,
                    lookup.findVirtual(
                            modelSourceClass, "getTextureManager", MethodType.methodType(textureManagerClass)),
                    lookup.findVirtual(textureManagerClass, "getTextureAtlases", MethodType.methodType(List.class)),
                    lookup.findVirtual(textureAtlasClass, "getCachedAtlasImage", MethodType.methodType(resourceClass)),
                    lookup.findVirtual(textureManagerClass, "getAllModelImages", MethodType.methodType(List.class)),
                    resolveOptionalRawFilteredImageGetter(loader, modelImageClass),
                    findOptionalVirtual(lookup, textureManagerClass, "getTextureList", textureGroupClass),
                    findOptionalVirtual(
                            lookup,
                            textureGroupClass,
                            "getChildren",
                            HostClassCache.load(loader, "com.live2d.type.CArrayList", false)),
                    findOptionalVirtual(lookup, textureImageClass, "getImageResource", resourceClass),
                    findOptionalVirtual(lookup, textureManagerClass, "getRawImages", List.class),
                    findOptionalVirtual(lookup, wrapperClass, "getImage", layeredClass),
                    findOptionalVirtual(lookup, layeredClass, "getLayerSet", layerSetClass),
                    findOptionalVirtual(lookup, layerSetClass, "getLayerEntryList", List.class),
                    layerClass,
                    findOptionalVirtual(lookup, layerClass, "getImageResource", resourceClass),
                    lookup.findVirtual(resourceClass, "isDisposed", MethodType.methodType(boolean.class)),
                    lookup.findStatic(
                            resourceClass,
                            "access$getImageFileBuf$p",
                            MethodType.methodType(byte[].class, resourceClass)),
                    lookup.findStatic(
                            resourceClass,
                            "access$setImageFileBuf$p",
                            MethodType.methodType(void.class, resourceClass, byte[].class)),
                    findOptionalStatic(
                            lookup, resourceClass, "access$getByteDataBytes$cp", MethodType.methodType(int.class)),
                    findOptionalStatic(
                            lookup,
                            resourceClass,
                            "access$setByteDataBytes$cp",
                            MethodType.methodType(void.class, int.class)),
                    lookup.findVirtual(resourceClass, "getImageOrNullIfDisposed", MethodType.methodType(writableClass)),
                    lookup.findVirtual(writableClass, "getJBufferedImage", MethodType.methodType(BufferedImage.class)),
                    lookup.findVirtual(writableClass, "getPngBytes", MethodType.methodType(byte[].class)));
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static MethodHandle resolveOptionalRawFilteredImageGetter(
            final ClassLoader loader, final Class<?> modelImageClass) {
        try {
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(HOST_BINDING_TABLE, loader);
            return binder.getter(
                    modelImageClass, RAW_FILTERED_IMAGE_BINDING, MethodType.methodType(Object.class, Object.class));
        } catch (final HostHandles.HostMemberRefused | RuntimeException ignored) {
            // Skip model image filtered resources when direct field access is unavailable.
            return null;
        }
    }

    private static MethodHandle findOptionalVirtual(
            final MethodHandles.Lookup lookup, final Class<?> owner, final String name, final Class<?> returnType) {
        try {
            return lookup.findVirtual(owner, name, MethodType.methodType(returnType));
        } catch (final NoSuchMethodException | IllegalAccessException ignored) {
            return null;
        }
    }

    private static MethodHandle findOptionalStatic(
            final MethodHandles.Lookup lookup, final Class<?> owner, final String name, final MethodType type) {
        try {
            return lookup.findStatic(owner, name, type);
        } catch (final NoSuchMethodException | IllegalAccessException ignored) {
            return null;
        }
    }

    private record PendingEncode(Object resource, Object writableImage, BufferedImage bufferedImage, long pixels) {}

    private record SaveHandles(
            ClassLoader loader,
            MethodHandle getTextureManager,
            MethodHandle getTextureAtlases,
            MethodHandle getCachedAtlasImage,
            MethodHandle getAllModelImages,
            MethodHandle getRawFilteredImage,
            MethodHandle getTextureList,
            MethodHandle getTextureGroupChildren,
            MethodHandle getTextureImageResource,
            MethodHandle getRawImages,
            MethodHandle getWrappedLayeredImage,
            MethodHandle getLayerSet,
            MethodHandle getLayerEntryList,
            Class<?> layerClass,
            MethodHandle getLayerImageResource,
            MethodHandle isDisposed,
            MethodHandle getImageFileBuf,
            MethodHandle setImageFileBuf,
            MethodHandle getByteDataBytes,
            MethodHandle setByteDataBytes,
            MethodHandle getImageOrNull,
            MethodHandle getJBufferedImage,
            MethodHandle getPngBytes) {}
}
