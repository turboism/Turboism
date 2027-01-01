package dev.turboism.adapter.cubism.optimization.psd;

import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Orchestrates bounded parallel PSD layer channel decompression, edge bleed, and thumbnail
 * icon precomputation across independent layers while keeping host document state sequential.
 */
public final class PsdLayerDecodeBridge {

    private static final int MIN_PARALLEL_LAYERS = 2;
    private static final int MIN_PARALLEL_BYTES = 131_072;
    private static final int COMP_RAW = 0;
    private static final int COMP_RLE = 1;
    private static final int COMP_ZIP_PRED = 3;
    private static final int UINT16_BYTES = 2;
    private static final int ICON_SIZE_16 = 16;
    private static final int ICON_SIZE_64 = 64;
    private static final int BYTE_MASK = 0xFF;
    private static final int SHIFT_HIGH_BYTE = 8;

    private static final String HOST_BINDING_TABLE = "psd-layer-decode";

    private static final ThreadLocal<WorkerCaptureState> WORKER_CAPTURE = new ThreadLocal<>();
    private static final ThreadLocal<IdentityHashMap<BufferedImage, Object[]>> PREPARED_ICONS = new ThreadLocal<>();

    private static final Object HANDLES_LOCK = new Object();
    private static final ReflectCaches.PerClassLoaderCache<DecodeHandles> HANDLES_BY_LOADER =
            ReflectCaches.perClassLoader();
    private static volatile DecodeHandles lastHandles;

    private PsdLayerDecodeBridge() {}

    /**
     * Captures a prebuilt layer image off-thread or constructs {@code LDImage} on the caller thread.
     *
     * <p>Prevents worker threads from mutating {@code LDImage.cacheList} and {@code createdCount}
     * concurrently while preserving exact caller-thread registration order.
     *
     * @param image finalized ARGB layer image
     * @param layerOwner host layer instance whose class loader provides {@code LDImage}
     * @return new {@code LDImage} instance on caller thread, or {@code null} when captured off-thread
     */
    public static Object createOrCaptureWorkerLdImage(final BufferedImage image, final Object layerOwner) {
        final WorkerCaptureState capture = WORKER_CAPTURE.get();
        if (capture != null) {
            capture.capturedImage = image;
            return null;
        }
        final ClassLoader loader = layerOwner != null
                ? layerOwner.getClass().getClassLoader()
                : Thread.currentThread().getContextClassLoader();
        final DecodeHandles handles = resolveHandlesFromLoader(loader);
        if (handles == null) {
            throw new IllegalStateException("LDImage constructor handles unavailable");
        }
        try {
            return handles.newLdImage.invoke(image);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new IllegalStateException("LDImage creation failed", failure);
        }
    }

    /**
     * Scans layer channel byte offsets sequentially and decodes independent layers in parallel.
     *
     * <p>Returns {@code false} cleanly without advancing {@code psdReader} if boundaries cannot be
     * verified or debug logging is enabled, allowing sequential fallback.
     *
     * @param layerInfo host {@code layer.k} instance holding parsed layer records
     * @param psdReader host {@code com.live2d.graphics.psd.b} positioned at layer 0 channel data
     * @return {@code true} if all layers decoded in parallel and reader advanced to end offset
     */
    public static boolean tryDecodeAllLayersParallel(final Object layerInfo, final Object psdReader) {
        if (layerInfo == null || psdReader == null || WORKER_CAPTURE.get() != null) {
            return false;
        }
        final DecodeHandles handles =
                resolveHandlesFromLoader(psdReader.getClass().getClassLoader());
        if (handles == null) {
            return false;
        }
        try {
            final boolean flagC = (boolean) handles.readerFlagC.invoke(psdReader);
            if (!flagC) {
                // Sequential fallback preserves ordered debug hex logging when active.
                return false;
            }
            // Verified host PSD layerInfo handle returns List<Object>.
            @SuppressWarnings("unchecked")
            final List<Object> layers = (List<Object>) handles.layerInfoList.invoke(layerInfo);
            final int layerCount = layers.size();
            if (layerCount < MIN_PARALLEL_LAYERS) {
                return false;
            }
            final Object dataReader = handles.wrapperDataReader.invoke(psdReader);
            final byte[] rawBytes = (byte[]) handles.streamBytes.invoke(dataReader);
            final int initialPos = (int) handles.streamPosGet.invoke(dataReader);
            if (rawBytes == null || initialPos < 0 || initialPos > rawBytes.length) {
                return false;
            }

            final int[] layerOffsets = new int[layerCount + 1];
            if (!scanLayerChannelRanges(handles, rawBytes, initialPos, layers, layerOffsets)) {
                return false;
            }
            final int endPos = layerOffsets[layerCount];
            if (endPos - initialPos < MIN_PARALLEL_BYTES) {
                return false;
            }

            final Object psdDoc = handles.readerPsdDoc.invoke(psdReader);
            final boolean flagD = (boolean) handles.readerFlagD.invoke(psdReader);
            final int[] orderedIndices = sortIndicesByPayloadDesc(layerOffsets, layerCount);
            final BufferedImage[] prebuiltImages = new BufferedImage[layerCount];
            final AtomicInteger cursor = new AtomicInteger(0);
            final int taskCount = Math.min(PsdImageOps.workerCount(), layerCount);

            final List<Callable<Void>> tasks = new ArrayList<>(taskCount);
            for (int w = 0; w < taskCount; w++) {
                tasks.add(() -> {
                    final WorkerCaptureState state = new WorkerCaptureState();
                    WORKER_CAPTURE.set(state);
                    try {
                        while (true) {
                            final int slot = cursor.getAndIncrement();
                            if (slot >= layerCount) {
                                break;
                            }
                            final int layerIdx = orderedIndices[slot];
                            final Object layer = layers.get(layerIdx);
                            try {
                                final Object workerB = handles.newPsdReader.invoke(rawBytes, psdDoc);
                                handles.readerSetFlagC.invoke(workerB, flagC);
                                handles.readerSetFlagD.invoke(workerB, flagD);
                                final Object workerData = handles.wrapperDataReader.invoke(workerB);
                                handles.streamPosSet.invoke(workerData, layerOffsets[layerIdx]);

                                state.capturedImage = null;
                                handles.decodeChannels.invoke(handles.channelCompanionInstance, workerB, layer);
                                handles.assembleLayer.invoke(layer, workerB);
                            } catch (final Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                throw new IllegalStateException("Worker layer decode failed", failure);
                            }
                            prebuiltImages[layerIdx] = state.capturedImage;
                            state.capturedImage = null;
                        }
                        return null;
                    } finally {
                        WORKER_CAPTURE.remove();
                    }
                });
            }

            final List<Future<Void>> futures = PsdImageOps.workerPool().invokeAll(tasks);
            for (final Future<Void> future : futures) {
                future.get();
            }

            // Instantiate LDImage entries deterministically on the caller thread in layer order.
            for (int i = 0; i < layerCount; i++) {
                final BufferedImage img = prebuiltImages[i];
                if (img != null) {
                    final Object ldImage = handles.newLdImage.invoke(img);
                    handles.layerLdImageSet.invoke(layers.get(i), ldImage);
                }
            }
            handles.streamPosSet.invoke(dataReader, endPos);
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Computes 16x16 and 64x64 {@code CWritableImage} thumbnails in parallel before sequential
     * {@code CLayer} construction in {@code CLayeredImage.<init>}.
     *
     * @param rawLayers raw {@code layer.o[]} or {@code layer.n[]} array from {@code CPsdDocument}
     */
    public static void prepareLayerIcons(final Object[] rawLayers) {
        clearPreparedLayerIcons();
        if (rawLayers == null || rawLayers.length < MIN_PARALLEL_LAYERS) {
            return;
        }
        final DecodeHandles handles =
                resolveHandlesFromLoader(rawLayers[0].getClass().getClassLoader());
        if (handles == null || !handles.supportsIcons()) {
            return;
        }
        try {
            final List<Object> leafItems = new ArrayList<>();
            for (final Object layer : rawLayers) {
                if (layer == null) {
                    continue;
                }
                if (handles.layerType.invoke(layer) != handles.leafEnumValue) {
                    continue;
                }
                final int w = (int) handles.layerWidth.invoke(layer);
                final int h = (int) handles.layerHeight.invoke(layer);
                if (w <= 0 || h <= 0) {
                    continue;
                }
                final Object ldImage = handles.layerLdImageGet.invoke(layer);
                if (ldImage == null) {
                    continue;
                }
                final BufferedImage buf = (BufferedImage) handles.ldImageBuf.invoke(ldImage);
                if (buf != null) {
                    leafItems.add(buf);
                }
            }
            if (leafItems.size() < MIN_PARALLEL_LAYERS) {
                return;
            }
            final int count = leafItems.size();
            final BufferedImage[] sources = leafItems.toArray(new BufferedImage[0]);
            final Object[][] results = new Object[count][];
            final AtomicInteger next = new AtomicInteger(0);
            final int taskCount = Math.min(PsdImageOps.workerCount(), count);
            final List<Callable<Void>> tasks = new ArrayList<>(taskCount);
            for (int w = 0; w < taskCount; w++) {
                tasks.add(() -> {
                    while (true) {
                        final int idx = next.getAndIncrement();
                        if (idx >= count) {
                            break;
                        }
                        final BufferedImage srcBuf = sources[idx];
                        try {
                            final Object writable = handles.newWritableFromBuffered.invoke(srcBuf);
                            final Object icon16 =
                                    handles.createFit.invoke(writable, ICON_SIZE_16, ICON_SIZE_16, handles.colorTypeA);
                            final Object icon64 =
                                    handles.createFit.invoke(writable, ICON_SIZE_64, ICON_SIZE_64, handles.colorTypeA);
                            results[idx] = new Object[] {icon16, icon64};
                        } catch (final Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            throw new IllegalStateException("Icon creation failed", failure);
                        }
                    }
                    return null;
                });
            }
            final List<Future<Void>> futures = PsdImageOps.workerPool().invokeAll(tasks);
            for (final Future<Void> future : futures) {
                future.get();
            }
            final IdentityHashMap<BufferedImage, Object[]> cache = new IdentityHashMap<>(count);
            for (int i = 0; i < count; i++) {
                if (results[i] != null) {
                    cache.put(sources[i], results[i]);
                }
            }
            PREPARED_ICONS.set(cache);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            PREPARED_ICONS.remove();
        }
    }

    /**
     * Releases precomputed thread-local layer thumbnails once {@code CLayeredImage} construction
     * finishes or throws.
     */
    public static void clearPreparedLayerIcons() {
        PREPARED_ICONS.remove();
    }

    static boolean isWorkerCaptureActive() {
        return WORKER_CAPTURE.get() != null;
    }

    static boolean hasPreparedLayerIconsForTest() {
        return PREPARED_ICONS.get() != null;
    }

    static void seedPreparedLayerIconsForTest(final BufferedImage key, final Object icon16, final Object icon64) {
        final IdentityHashMap<BufferedImage, Object[]> cache = new IdentityHashMap<>(1);
        cache.put(key, new Object[] {icon16, icon64});
        PREPARED_ICONS.set(cache);
    }

    /**
     * Returns a precomputed icon when available, falling back to {@code CWritableImage.createFit}.
     *
     * @param writableImg source {@code CWritableImage} inside {@code CLayer.setupIcon}
     * @param targetWidth requested icon width
     * @param targetHeight requested icon height
     * @param colorType host {@code com.live2d.graphics.n} color format
     * @return fit icon {@code CWritableImage}
     */
    public static Object consumeOrCreateFit(
            final Object writableImg, final int targetWidth, final int targetHeight, final Object colorType) {
        final Object precomputed = consumePreparedIcon(writableImg, targetWidth, targetHeight);
        if (precomputed != null) {
            return precomputed;
        }
        final DecodeHandles handles =
                resolveHandlesFromLoader(writableImg.getClass().getClassLoader());
        if (handles == null || handles.createFit == null) {
            throw new IllegalStateException("CWritableImage.createFit handle unavailable");
        }
        try {
            return handles.createFit.invoke(writableImg, targetWidth, targetHeight, colorType);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new IllegalStateException("CWritableImage.createFit invocation failed", failure);
        }
    }

    /**
     * Returns a precomputed fit icon when available, matching {@code CWritableImage.createFit}.
     *
     * @param writableImg source {@code CWritableImage} inside {@code CLayer.setupIcon}
     * @param targetWidth requested icon width ({@code 16} or {@code 64})
     * @param targetHeight requested icon height ({@code 16} or {@code 64})
     * @return precomputed icon {@code CWritableImage}, or {@code null} to compute directly
     */
    public static Object consumePreparedIcon(final Object writableImg, final int targetWidth, final int targetHeight) {
        final IdentityHashMap<BufferedImage, Object[]> map = PREPARED_ICONS.get();
        if (map == null || writableImg == null) {
            return null;
        }
        final DecodeHandles handles =
                resolveHandlesFromLoader(writableImg.getClass().getClassLoader());
        if (handles == null || handles.getJBufferedImage == null) {
            return null;
        }
        try {
            final BufferedImage key = (BufferedImage) handles.getJBufferedImage.invoke(writableImg);
            final Object[] pair = map.get(key);
            if (pair == null) {
                return null;
            }
            if (targetWidth == ICON_SIZE_16 && targetHeight == ICON_SIZE_16) {
                return pair[0];
            }
            if (targetWidth == ICON_SIZE_64 && targetHeight == ICON_SIZE_64) {
                return pair[1];
            }
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    static int[] sortIndicesByPayloadDesc(final int[] layerOffsets, final int layerCount) {
        final Integer[] boxed = new Integer[layerCount];
        for (int i = 0; i < layerCount; i++) {
            boxed[i] = i;
        }
        Arrays.sort(boxed, (a, b) -> {
            final int sizeA = layerOffsets[a + 1] - layerOffsets[a];
            final int sizeB = layerOffsets[b + 1] - layerOffsets[b];
            return Integer.compare(sizeB, sizeA);
        });
        final int[] result = new int[layerCount];
        for (int i = 0; i < layerCount; i++) {
            result[i] = boxed[i];
        }
        return result;
    }

    static boolean scanLayerChannelRanges(
            final DecodeHandles handles,
            final byte[] stream,
            final int startPos,
            final List<Object> layers,
            final int[] layerOffsets)
            throws Throwable {
        int pos = startPos;
        final int count = layers.size();
        for (int i = 0; i < count; i++) {
            layerOffsets[i] = pos;
            final Object layer = layers.get(i);
            final int w = (int) handles.layerWidth.invoke(layer);
            final int h = (int) handles.layerHeight.invoke(layer);
            final int chCount = (int) handles.layerChannelCount.invoke(layer);
            final Object layerMeta = handles.layerMetaGetter.invoke(layer);
            if (layerMeta == null || w < 0 || h < 0 || chCount < 0) {
                return false;
            }
            // Verified host PSD layerMeta handle returns List<Object> of channel metadata.
            @SuppressWarnings("unchecked")
            final List<Object> channels = (List<Object>) handles.metaChannelList.invoke(layerMeta);
            if (channels == null || channels.size() < chCount) {
                return false;
            }
            for (int c = 0; c < chCount; c++) {
                final Object chMeta = channels.get(c);
                final boolean isMask = (boolean) handles.channelIsMask.invoke(chMeta);
                final int cw;
                final int ch;
                if (isMask) {
                    final Object maskInfo = handles.metaMaskInfo.invoke(layerMeta);
                    if (maskInfo == null) {
                        return false;
                    }
                    final Rectangle rect = (Rectangle) handles.maskRect.invoke(maskInfo);
                    cw = rect.width;
                    ch = rect.height;
                } else {
                    cw = w;
                    ch = h;
                }
                if (pos + UINT16_BYTES > stream.length) {
                    return false;
                }
                final int compression = ((stream[pos] & BYTE_MASK) << SHIFT_HIGH_BYTE) | (stream[pos + 1] & BYTE_MASK);
                pos += UINT16_BYTES;
                if (compression == COMP_RAW) {
                    final long rawLen = (long) cw * ch;
                    if (rawLen < 0 || rawLen > stream.length - pos) {
                        return false;
                    }
                    pos += (int) rawLen;
                } else if (compression == COMP_ZIP_PRED) {
                    final int zipLen = (int) handles.channelDataLength.invoke(chMeta) - UINT16_BYTES;
                    if (zipLen < 0 || zipLen > stream.length - pos) {
                        return false;
                    }
                    pos += zipLen;
                } else if (compression == COMP_RLE) {
                    final long headerBytes = (long) ch * UINT16_BYTES;
                    if (ch < 0 || headerBytes > stream.length - pos) {
                        return false;
                    }
                    long rleTotal = 0L;
                    for (int row = 0; row < ch; row++) {
                        final int rowLen =
                                ((stream[pos] & BYTE_MASK) << SHIFT_HIGH_BYTE) | (stream[pos + 1] & BYTE_MASK);
                        pos += UINT16_BYTES;
                        rleTotal += rowLen;
                    }
                    if (rleTotal > stream.length - pos) {
                        return false;
                    }
                    pos += (int) rleTotal;
                } else {
                    return false;
                }
            }
        }
        layerOffsets[count] = pos;
        return true;
    }

    private static DecodeHandles resolveHandlesFromLoader(final ClassLoader loader) {
        if (loader == null) {
            return null;
        }
        final DecodeHandles cached = lastHandles;
        if (cached != null && cached.loader == loader) {
            return cached;
        }
        synchronized (HANDLES_LOCK) {
            final DecodeHandles mapped = HANDLES_BY_LOADER.getOrNull(loader);
            if (mapped != null) {
                lastHandles = mapped;
                return mapped;
            }
            try {
                final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(HOST_BINDING_TABLE, loader);
                final Object leafEnumValue = binder.getter("leafEnumValue", MethodType.methodType(Object.class))
                        .invoke();
                final MethodHandle wrapperDataReader =
                        binder.getter("wrapperDataReader", MethodType.methodType(Object.class, Object.class));
                final MethodHandle readerFlagC =
                        binder.getter("readerFlagC", MethodType.methodType(boolean.class, Object.class));
                final MethodHandle streamBytes =
                        binder.getter("streamBytes", MethodType.methodType(byte[].class, Object.class));
                final MethodHandle streamPosGet =
                        binder.getter("streamPosGet", MethodType.methodType(int.class, Object.class));
                final MethodHandle streamPosSet =
                        binder.setter("streamPosSet", MethodType.methodType(void.class, Object.class, int.class));

                final MethodHandle layerInfoList =
                        binder.virtual("layerInfoList", MethodType.methodType(List.class, Object.class));
                final MethodHandle readerPsdDoc =
                        binder.virtual("readerPsdDoc", MethodType.methodType(Object.class, Object.class));
                final MethodHandle readerFlagD =
                        binder.virtual("readerFlagD", MethodType.methodType(boolean.class, Object.class));
                final MethodHandle readerSetFlagC = binder.virtual(
                        "readerSetFlagC", MethodType.methodType(void.class, Object.class, boolean.class));
                final MethodHandle readerSetFlagD = binder.virtual(
                        "readerSetFlagD", MethodType.methodType(void.class, Object.class, boolean.class));
                final MethodHandle newPsdReader = binder.construct(
                        "newPsdReader", MethodType.methodType(Object.class, byte[].class, Object.class));

                final Object channelCompanionInstance = binder.getter(
                                "channelCompanionInstance", MethodType.methodType(Object.class))
                        .invoke();
                final MethodHandle decodeChannels = binder.virtual(
                        "decodeChannels", MethodType.methodType(void.class, Object.class, Object.class, Object.class));
                final MethodHandle assembleLayer =
                        binder.virtual("assembleLayer", MethodType.methodType(void.class, Object.class, Object.class));
                final MethodHandle layerWidth =
                        binder.virtual("layerWidth", MethodType.methodType(int.class, Object.class));
                final MethodHandle layerHeight =
                        binder.virtual("layerHeight", MethodType.methodType(int.class, Object.class));
                final MethodHandle layerChannelCount =
                        binder.virtual("layerChannelCount", MethodType.methodType(int.class, Object.class));
                final MethodHandle layerType =
                        binder.virtual("layerType", MethodType.methodType(Object.class, Object.class));

                final MethodHandle layerMetaGetter =
                        binder.virtual("layerMetaGetter", MethodType.methodType(Object.class, Object.class));
                final MethodHandle metaChannelList =
                        binder.virtual("metaChannelList", MethodType.methodType(List.class, Object.class));
                final MethodHandle metaMaskInfo =
                        binder.virtual("metaMaskInfo", MethodType.methodType(Object.class, Object.class));
                final MethodHandle maskRect =
                        binder.virtual("maskRect", MethodType.methodType(Rectangle.class, Object.class));

                final MethodHandle channelIsMask =
                        binder.virtual("channelIsMask", MethodType.methodType(boolean.class, Object.class));
                final MethodHandle channelDataLength =
                        binder.virtual("channelDataLength", MethodType.methodType(int.class, Object.class));

                final MethodHandle newLdImage =
                        binder.construct("newLdImage", MethodType.methodType(Object.class, BufferedImage.class));
                final MethodHandle layerLdImageGet =
                        binder.getter("layerLdImageGet", MethodType.methodType(Object.class, Object.class));
                final MethodHandle layerLdImageSet =
                        binder.setter("layerLdImageSet", MethodType.methodType(void.class, Object.class, Object.class));
                final MethodHandle ldImageBuf =
                        binder.getter("ldImageBuf", MethodType.methodType(BufferedImage.class, Object.class));

                final MethodHandle newWritableFromBuffered = binder.optionalConstruct(
                        "newWritableFromBuffered", MethodType.methodType(Object.class, BufferedImage.class));
                final MethodHandle createFit = binder.optionalVirtual(
                        "createFit",
                        MethodType.methodType(Object.class, Object.class, int.class, int.class, Object.class));
                final MethodHandle getJBufferedImage = binder.optionalVirtual(
                        "getJBufferedImage", MethodType.methodType(BufferedImage.class, Object.class));
                Object colorTypeA = null;
                final MethodHandle colorTypeCompanionGetter =
                        binder.optionalGetter("colorTypeCompanionInstance", MethodType.methodType(Object.class));
                final MethodHandle colorTypeAGetter =
                        binder.optionalVirtual("colorTypeA", MethodType.methodType(Object.class, Object.class));
                if (colorTypeCompanionGetter != null && colorTypeAGetter != null) {
                    final Object companion = colorTypeCompanionGetter.invoke();
                    if (companion != null) {
                        colorTypeA = colorTypeAGetter.invoke(companion);
                    }
                }

                final DecodeHandles created = new DecodeHandles(
                        loader,
                        wrapperDataReader,
                        readerFlagC,
                        streamBytes,
                        streamPosGet,
                        streamPosSet,
                        layerInfoList,
                        readerPsdDoc,
                        readerFlagD,
                        readerSetFlagC,
                        readerSetFlagD,
                        newPsdReader,
                        channelCompanionInstance,
                        decodeChannels,
                        assembleLayer,
                        layerWidth,
                        layerHeight,
                        layerChannelCount,
                        layerType,
                        leafEnumValue,
                        layerMetaGetter,
                        metaChannelList,
                        metaMaskInfo,
                        maskRect,
                        channelIsMask,
                        channelDataLength,
                        newLdImage,
                        layerLdImageGet,
                        layerLdImageSet,
                        ldImageBuf,
                        newWritableFromBuffered,
                        createFit,
                        getJBufferedImage,
                        colorTypeA);
                HANDLES_BY_LOADER.putIfAbsent(loader, created);
                lastHandles = created;
                return created;
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return null;
            }
        }
    }

    private static final class WorkerCaptureState {
        BufferedImage capturedImage;
    }

    private record DecodeHandles(
            ClassLoader loader,
            MethodHandle wrapperDataReader,
            MethodHandle readerFlagC,
            MethodHandle streamBytes,
            MethodHandle streamPosGet,
            MethodHandle streamPosSet,
            MethodHandle layerInfoList,
            MethodHandle readerPsdDoc,
            MethodHandle readerFlagD,
            MethodHandle readerSetFlagC,
            MethodHandle readerSetFlagD,
            MethodHandle newPsdReader,
            Object channelCompanionInstance,
            MethodHandle decodeChannels,
            MethodHandle assembleLayer,
            MethodHandle layerWidth,
            MethodHandle layerHeight,
            MethodHandle layerChannelCount,
            MethodHandle layerType,
            Object leafEnumValue,
            MethodHandle layerMetaGetter,
            MethodHandle metaChannelList,
            MethodHandle metaMaskInfo,
            MethodHandle maskRect,
            MethodHandle channelIsMask,
            MethodHandle channelDataLength,
            MethodHandle newLdImage,
            MethodHandle layerLdImageGet,
            MethodHandle layerLdImageSet,
            MethodHandle ldImageBuf,
            MethodHandle newWritableFromBuffered,
            MethodHandle createFit,
            MethodHandle getJBufferedImage,
            Object colorTypeA) {

        boolean supportsIcons() {
            return newWritableFromBuffered != null
                    && createFit != null
                    && getJBufferedImage != null
                    && colorTypeA != null;
        }
    }
}
