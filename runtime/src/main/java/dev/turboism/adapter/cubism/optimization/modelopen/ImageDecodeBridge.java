package dev.turboism.adapter.cubism.optimization.modelopen;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.AbstractQueue;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/**
 * Accelerates PNG image decoding with memory-cached streams, fast pixel format conversion, and a
 * bounded background pre-decode pool with pixel budget control.
 */
public final class ImageDecodeBridge {

    private static final int SHIFT_ALPHA = 24;
    private static final int SHIFT_RED = 16;
    private static final int SHIFT_GREEN = 8;
    private static final int BYTE_MASK = 0xFF;
    private static final int OPAQUE_ALPHA = 0xFF00_0000;
    private static final int ABGR_PIXEL_STRIDE = 4;
    private static final int BGR_PIXEL_STRIDE = 3;
    private static final int[] EXPECTED_ABGR_BANDS = {3, 2, 1, 0};
    private static final int[] EXPECTED_BGR_BANDS = {2, 1, 0};

    private static final int MIN_POOL_THREADS = 2;
    private static final int MAX_POOL_THREADS = 6;
    static final int MAX_PREDECODE_QUEUE_CAPACITY = 2_048;
    static final int TIER_RENDER_CRITICAL = 0;
    static final int TIER_ACTIVE_PREPACK = 1;
    static final int TIER_BACKGROUND_MODEL_IMAGE = 2;
    private static final long GL_UPLOAD_YIELD_SLICE_MILLIS = 50L;
    private static final int MAX_GL_UPLOAD_YIELD_SLICES = 40;
    private static final int PRIORITY_QUEUE_INITIAL_CAPACITY = 64;
    private static final long MIN_IN_FLIGHT_PIXELS = 33_554_432L;
    private static final long MAX_IN_FLIGHT_PIXELS_CAP = 201_326_592L;
    private static final long ARGB_BYTES_PER_PIXEL = 4L;
    private static final long HEAP_BUDGET_DIVISOR = 8L;
    private static final long BYTES_PER_BUDGET_PIXEL = ARGB_BYTES_PER_PIXEL * HEAP_BUDGET_DIVISOR;
    private static final int MIN_PREDECODE_WIDTH = 1;
    private static final String PREDECODE_THREAD_NAME = "turboism-png-predecode";

    private static final String CLASS_MODEL_IMAGE = "com.live2d.cubism.doc.model.texture.modelImage.CModelImage";
    private static final String METHOD_GET_TEXTURE_MANAGER = "getTextureManager";
    private static final String METHOD_GET_ALL_ART_MESHES = "getAllArtMeshes";
    private static final String METHOD_GET_TEXTURE_INPUT_EXTENSION = "getTextureInputExtension";
    private static final String METHOD_GET_TEXTURE = "getTexture";
    private static final String METHOD_GET_SRC_IMAGE_RESOURCE = "getSrcImageResource";
    private static final String METHOD_GET_MIPMAP_LEVEL = "getMipmapLevel";
    private static final String METHOD_GET_JBUFFERED_IMAGE = "getJBufferedImage";
    private static final String METHOD_GET_TEXTURE_ATLASES = "getTextureAtlases";
    private static final String METHOD_GET_CACHED_ATLAS_IMAGE = "getCachedAtlasImage";
    private static final String METHOD_GET_ALL_MODEL_IMAGES = "getAllModelImages";
    private static final String METHOD_GET_GUID = "getGuid";
    private static final String METHOD_GET_MODEL_IMAGE_GUID = "getModelImageGuid";
    private static final String METHOD_GET_MODEL_IMAGE_OR_NULL = "getModelImageOrNull";
    private static final String FIELD_MODEL_IMAGE_GUID = "_modelImageGuid";
    private static final String METHOD_GET_FILTERED_IMAGE = "getFilteredImage";
    private static final String FIELD_FILTERED_IMAGE = hostSymbol("modelImage.filteredImageField");
    private static final String FIELD_IS_MODEL_IMAGE_MODE = "isTextureInputModelImageMode";
    private static final String FIELD_CURRENT_TEXTURE_INPUT_DATA = "currentTextureInputData";
    private static final String FIELD_IS_PREMULTIPLIED = "isPremultiplied";
    private static final int DEFAULT_MIPMAP_LEVEL = 0;
    private static final boolean DEFAULT_PREMULTIPLIED = true;
    private static final int GUID_MAP_CAPACITY_MULTIPLIER = 2;
    private static final String METHOD_GET_TEXTURE_LIST = "getTextureList";
    private static final String METHOD_GET_CHILDREN = "getChildren";
    private static final String METHOD_GET_IMAGE_RESOURCE = "getImageResource";
    private static final String METHOD_IS_DISPOSED = "isDisposed";
    private static final String METHOD_GET_WIDTH = "getWidth";
    private static final String METHOD_GET_HEIGHT = "getHeight";
    private static final String METHOD_GET_IMAGE_OR_NULL = hostSymbol("cImageResource.getImageOrNullIfDisposed");
    private static final String METHOD_NEEDS_PREDECODE = "turboism$needsPredecode";

    private static final Set<BoundedPriorityBlockingQueue> ACTIVE_PREDECODE_QUEUES =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Set<Object> SCHEDULED_RESOURCES =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<Object, PrepackSpec> PREPACK_SPECS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final AtomicLong PREDECODE_SEQUENCE = new AtomicLong();

    private static final ReflectCaches.PerClassCache<Optional<ModelSourceHandles>> MODEL_SOURCE_HANDLES =
            ReflectCaches.perClass(type -> {
                return Optional.ofNullable(resolveModelSourceHandles(type));
            });

    private static final ReflectCaches.PerClassCache<Optional<ArtMeshHandles>> ART_MESH_HANDLES =
            ReflectCaches.perClass(type -> {
                return Optional.ofNullable(resolveArtMeshHandles(type));
            });

    private static final ReflectCaches.PerClassCache<Optional<MethodHandle>> TEXTURE_INPUT_DATA_GETTERS =
            ReflectCaches.perClass(type -> {
                return Optional.ofNullable(resolveDeclaredFieldGetter(type, FIELD_CURRENT_TEXTURE_INPUT_DATA));
            });

    private static final ReflectCaches.PerClassCache<Optional<MethodHandle>> INPUT_DATA_MODEL_IMAGE_GETTERS =
            ReflectCaches.perClass(type -> {
                return Optional.ofNullable(resolveModelImageAccessor(type));
            });

    private static final ReflectCaches.PerClassCache<Optional<MethodHandle>> INPUT_DATA_MODEL_IMAGE_GUID_GETTERS =
            ReflectCaches.perClass(type -> {
                return Optional.ofNullable(resolveModelImageGuidAccessor(type));
            });

    private static final ReflectCaches.PerClassCache<Optional<GTextureHandles>> GTEXTURE_HANDLES =
            ReflectCaches.perClass(type -> {
                return Optional.ofNullable(resolveGTextureHandles(type));
            });

    private static final ReflectCaches.PerClassCache<Optional<MethodHandle>> BUFFERED_IMAGE_GETTERS =
            ReflectCaches.perClass(type -> {
                return Optional.ofNullable(resolveBufferedImageGetter(type));
            });

    private static volatile ExecutorService predecodeExecutor;
    private static volatile PredecodeHandles cachedHandles;
    private static volatile ImageResourceHandles cachedResourceHandles;

    private ImageDecodeBridge() {}

    private static final ThreadLocal<PreparedPng> PREPARED = new ThreadLocal<>();

    /** Keeps the native image request on the editor thread while workers decode private PNG data. */
    public static final class PreparedPng {
        private final byte[] bytes;
        private final BufferedImage pixels;

        private PreparedPng(byte[] bytes) {
            this.bytes = bytes;
            pixels = FastPngDecoder.tryDecodeToIntArgb(bytes);
        }

        /**
         * Offers the pixels to one matching ARGB request during this native read.
         *
         * @param <T> the element or value type
         * @param read the read
         * @return the during
         */
        public <T> T during(java.util.function.Supplier<T> read) {
            final var previous = PREPARED.get();
            PREPARED.set(this);
            try {
                return read.get();
            } finally {
                if (previous == null) PREPARED.remove();
                else PREPARED.set(previous);
            }
        }
    }

    /**
     * Takes ownership of an isolated byte array for one registration.
     *
     * @param bytes the bytes
     * @return the prepare png
     */
    public static PreparedPng preparePng(byte[] bytes) {
        return new PreparedPng(bytes);
    }

    private static BufferedImage decodeArgb(byte[] bytes) {
        final var prepared = PREPARED.get();
        if (prepared != null && Arrays.equals(bytes, prepared.bytes)) {
            PREPARED.remove();
            return prepared.pixels;
        }
        return FastPngDecoder.tryDecodeToIntArgb(bytes);
    }

    /**
     * Reads a buffered image, wrapping owned in-memory streams in {@link MemoryCacheImageInputStream}
     * without changing global {@link ImageIO} cache settings.
     *
     * @param activeStream effective stream (possibly progress-wrapped) passed to ImageIO
     * @param originalStream original input stream argument supplied to {@code getBufferedImage}
     * @return decoded raw {@code BufferedImage}, or {@code null} if no reader matched
     * @throws IOException when decoding fails
     */
    public static BufferedImage readBufferedImage(final InputStream activeStream, final InputStream originalStream)
            throws IOException {
        return readBufferedImage(activeStream, originalStream, -1);
    }

    /**
     * Wraps an immutable image payload in a {@link ByteArrayInputStream} so unread callers can
     * decode directly without copying the backing array.
     *
     * @param imageBytes immutable encoded image payload
     * @return {@link ByteArrayInputStream} backed directly by {@code imageBytes}
     */
    public static ByteArrayInputStream wrapImmutableImageBytes(final byte[] imageBytes) {
        return new ReadOnlyByteArrayInputStream(imageBytes);
    }

    /**
     * Decodes a buffered image directly into {@code TYPE_INT_ARGB} for eligible in-memory PNG
     * streams, falling back to {@link ImageIO} with memory-cached streams otherwise.
     *
     * @param activeStream effective stream (possibly progress-wrapped) passed to ImageIO
     * @param originalStream original input stream argument supplied to {@code getBufferedImage}
     * @param targetType requested {@link BufferedImage} type, or {@code -1} to preserve source type
     * @return decoded {@code BufferedImage}, or {@code null} if no reader matched
     * @throws IOException when decoding fails
     */
    public static BufferedImage readBufferedImage(
            final InputStream activeStream, final InputStream originalStream, final int targetType) throws IOException {
        if (originalStream instanceof ByteArrayInputStream && activeStream != null) {
            if (targetType == BufferedImage.TYPE_INT_ARGB) {
                final byte[] rawBytes = extractRawBytes(activeStream);
                final BufferedImage direct = decodeArgb(rawBytes);
                if (direct != null) {
                    return direct;
                }
                try (MemoryCacheImageInputStream memoryStream =
                        new TrackedMemoryImageInputStream(new ByteArrayInputStream(rawBytes))) {
                    return ImageIO.read(memoryStream);
                }
            }
            try (MemoryCacheImageInputStream memoryStream = new TrackedMemoryImageInputStream(activeStream)) {
                return ImageIO.read(memoryStream);
            }
        }
        return ImageIO.read(activeStream);
    }

    static byte[] extractRawBytes(final InputStream stream) throws IOException {
        if (stream instanceof ReadOnlyByteArrayInputStream readOnlyStream) {
            final byte[] direct = readOnlyStream.claimUnreadBackingArray();
            if (direct != null) {
                return direct;
            }
        }
        return ArchiveReadBridge.readAllBytes(stream);
    }

    /**
     * Converts {@code TYPE_4BYTE_ABGR} or {@code TYPE_3BYTE_BGR} images directly to
     * {@code TYPE_INT_ARGB}, bypassing AWT {@code Graphics2D.drawImage} overhead.
     *
     * @param src decoded source {@code BufferedImage}
     * @param targetType requested {@code BufferedImage} type, or {@code -1} to keep original
     * @return converted image, {@code src} when unchanged, or {@code null} to run the native path
     */
    public static BufferedImage tryConvertToIntArgb(final BufferedImage src, final int targetType) {
        if (src == null) {
            return null;
        }
        final int srcType = src.getType();
        if (targetType == -1 || srcType == targetType) {
            return src;
        }
        if (targetType != BufferedImage.TYPE_INT_ARGB) {
            return null;
        }
        if (srcType != BufferedImage.TYPE_4BYTE_ABGR && srcType != BufferedImage.TYPE_3BYTE_BGR) {
            return null;
        }
        final int width = src.getWidth();
        final int height = src.getHeight();
        if (width <= 0 || height <= 0 || src.isAlphaPremultiplied()) {
            return null;
        }
        if (src.getColorModel() == null || !src.getColorModel().getColorSpace().isCS_sRGB()) {
            return null;
        }
        final WritableRaster raster = src.getRaster();
        if (raster == null
                || !(raster.getSampleModel() instanceof ComponentSampleModel sm)
                || !(raster.getDataBuffer() instanceof DataBufferByte db)
                || db.getNumBanks() != 1) {
            return null;
        }
        final int expectedStride = srcType == BufferedImage.TYPE_4BYTE_ABGR ? ABGR_PIXEL_STRIDE : BGR_PIXEL_STRIDE;
        final int[] expectedBands = srcType == BufferedImage.TYPE_4BYTE_ABGR ? EXPECTED_ABGR_BANDS : EXPECTED_BGR_BANDS;
        if (sm.getPixelStride() != expectedStride || !Arrays.equals(sm.getBandOffsets(), expectedBands)) {
            return null;
        }

        final BufferedImage dst = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] dstInts = ((DataBufferInt) dst.getRaster().getDataBuffer()).getData();
        final byte[] srcBytes = db.getData();
        final int scanStride = sm.getScanlineStride();
        final int baseOffset = db.getOffset()
                - raster.getSampleModelTranslateY() * scanStride
                - raster.getSampleModelTranslateX() * expectedStride;
        if (baseOffset < 0) {
            return null;
        }

        if (srcType == BufferedImage.TYPE_4BYTE_ABGR) {
            convertAbgrToArgb(srcBytes, dstInts, baseOffset, scanStride, width, height);
        } else {
            convertBgrToArgb(srcBytes, dstInts, baseOffset, scanStride, width, height);
        }
        src.flush();
        return dst;
    }

    /**
     * Submits undecoded texture images from a deserialized {@code CTextureManager} to a bounded
     * background worker pool so PNG decode overlaps model setup off the EDT.
     *
     * @param textureManager Cubism {@code CTextureManager} instance, nullable
     */
    public static void scheduleTextureManagerPredecode(final Object textureManager) {
        scheduleTextureManagerPredecode(textureManager, true);
    }

    /**
     * Submits undecoded texture images from a deserialized {@code CTextureManager} to a bounded
     * background worker pool.
     *
     * @param textureManager Cubism {@code CTextureManager} instance, nullable
     * @param allowLazyModelImageFilter {@code false} before {@code CModelSource.setup()} to read
     *     only already-deserialized {@code CModelImage._filteredImage} fields without triggering
     *     lazy filter evaluation
     */
    public static void scheduleTextureManagerPredecode(
            final Object textureManager, final boolean allowLazyModelImageFilter) {
        scheduleTextureManagerPredecode(textureManager, allowLazyModelImageFilter, null);
    }

    /**
     * Submits active render textures for {@code modelSource} using the texture manager's active
     * rendering mode, avoiding wasted decode work on unused atlases or unbound model images.
     *
     * @param modelSource Cubism {@code CModelSource} instance, nullable
     * @param afterSetup {@code true} after {@code CModelSource.setup()} has created {@code GTexture2D}
     *     bindings, {@code false} before setup
     */
    public static void scheduleModelSourcePredecode(final Object modelSource, final boolean afterSetup) {
        scheduleModelSourcePredecode(modelSource, afterSetup, ModelOpenFlowBridge.NO_LOAD_SESSION, null);
    }

    /**
     * Submits active render textures for {@code modelSource} bound to {@code loadSessionId} so
     * tasks are aborted and purged once that load session closes.
     *
     * @param modelSource Cubism {@code CModelSource} instance, nullable
     * @param afterSetup {@code true} after {@code CModelSource.setup()} has created {@code GTexture2D}
     *     bindings, {@code false} before setup
     * @param loadSessionId active load session generation, or {@link ModelOpenFlowBridge#NO_LOAD_SESSION}
     */
    public static void scheduleModelSourcePredecode(
            final Object modelSource, final boolean afterSetup, final long loadSessionId) {
        scheduleModelSourcePredecode(modelSource, afterSetup, loadSessionId, null);
    }

    static void scheduleModelSourcePredecode(
            final Object modelSource, final boolean afterSetup, final ExecutorService executorOverride) {
        scheduleModelSourcePredecode(modelSource, afterSetup, ModelOpenFlowBridge.NO_LOAD_SESSION, executorOverride);
    }

    static void scheduleModelSourcePredecode(
            final Object modelSource,
            final boolean afterSetup,
            final long loadSessionId,
            final ExecutorService executorOverride) {
        if (modelSource == null || !ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
            return;
        }
        final ModelSourceHandles modelHandles =
                MODEL_SOURCE_HANDLES.get(modelSource.getClass()).orElse(null);
        if (modelHandles == null) {
            return;
        }
        final Object textureManager;
        try {
            textureManager = modelHandles.getTextureManager.invoke(modelSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return;
        }
        if (textureManager == null) {
            return;
        }
        final PredecodeHandles handles = resolveHandles(textureManager);
        if (handles == null) {
            return;
        }
        final Boolean modelImageMode = readModelImageMode(textureManager, handles);
        if (Boolean.FALSE.equals(modelImageMode)) {
            final List<Object> renderCritical = new ArrayList<>();
            try {
                collectAtlasResources(textureManager, handles, renderCritical);
                collectTextureListResources(textureManager, handles, renderCritical);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return;
            }
            if (renderCritical.isEmpty() || !ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                return;
            }
            final ExecutorService pool = executorOverride != null ? executorOverride : getOrCreatePool(handles.loader);
            for (final Object resource : renderCritical) {
                if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                    return;
                }
                enqueueResource(resource, TIER_RENDER_CRITICAL, null, loadSessionId, handles.resourceHandles, pool);
            }
            return;
        }

        final List<Object> renderCritical = new ArrayList<>();
        final Map<Object, ActiveTextureSpec> activeTextures = afterSetup ? new IdentityHashMap<>() : null;
        try {
            collectTextureListResources(textureManager, handles, renderCritical);
            if (!afterSetup) {
                collectPreSetupArtMeshResources(modelSource, textureManager, modelHandles, handles, renderCritical);
            } else {
                collectPostSetupArtMeshResources(modelSource, modelHandles, activeTextures);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return;
        }
        if ((renderCritical.isEmpty() && (activeTextures == null || activeTextures.isEmpty()))
                || !ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
            return;
        }
        final ExecutorService pool = executorOverride != null ? executorOverride : getOrCreatePool(handles.loader);
        for (final Object resource : renderCritical) {
            if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                return;
            }
            enqueueResource(resource, TIER_RENDER_CRITICAL, null, loadSessionId, handles.resourceHandles, pool);
        }
        if (activeTextures != null) {
            final List<Map.Entry<Object, PrepackSpec>> prepackEntries = new ArrayList<>(activeTextures.size());
            for (final Map.Entry<Object, ActiveTextureSpec> entry : activeTextures.entrySet()) {
                if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                    return;
                }
                final Object resource = entry.getKey();
                final ActiveTextureSpec activeSpec = entry.getValue();
                // Schedule pure PNG decode in Tier 0 first so pre-packing never delays undecoded render textures.
                enqueueResource(resource, TIER_RENDER_CRITICAL, null, loadSessionId, handles.resourceHandles, pool);
                if (activeSpec.premultiplied) {
                    prepackEntries.add(Map.entry(resource, registerPrepackSpec(resource, activeSpec.mipmapLevel)));
                }
            }
            for (final Map.Entry<Object, PrepackSpec> entry : prepackEntries) {
                if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                    return;
                }
                enqueuePrepackTask(entry.getKey(), entry.getValue(), loadSessionId, handles.resourceHandles, pool);
            }
        }
    }

    /**
     * Purges queued pre-decode and pre-pack tasks belonging to {@code closedSessionId} (or any
     * inactive load session) from active priority queues.
     *
     * @param closedSessionId session generation being closed
     * @return number of queued tasks removed
     */
    static int cancelLoadSessionTasks(final long closedSessionId) {
        final List<BoundedPriorityBlockingQueue> snapshot;
        synchronized (ACTIVE_PREDECODE_QUEUES) {
            if (ACTIVE_PREDECODE_QUEUES.isEmpty()) {
                return 0;
            }
            snapshot = new ArrayList<>(ACTIVE_PREDECODE_QUEUES);
        }
        int removed = 0;
        for (final BoundedPriorityBlockingQueue queue : snapshot) {
            removed += queue.removeLoadSessionTasks(closedSessionId);
        }
        return removed;
    }

    static void scheduleTextureManagerPredecode(
            final Object textureManager,
            final boolean allowLazyModelImageFilter,
            final ExecutorService executorOverride) {
        if (textureManager == null) {
            return;
        }
        final PredecodeHandles handles = resolveHandles(textureManager);
        if (handles == null) {
            return;
        }
        final List<Object> renderCritical = new ArrayList<>();
        final List<Object> backgroundImages = new ArrayList<>();
        try {
            final boolean hasModeField = handles.getIsTextureInputModelImageMode != null;
            final Boolean modelImageMode = hasModeField ? readModelImageMode(textureManager, handles) : null;
            final boolean includeAtlases = !hasModeField || Boolean.FALSE.equals(modelImageMode);
            final boolean includeModelImages = !hasModeField || !Boolean.FALSE.equals(modelImageMode);
            if (includeAtlases) {
                collectAtlasResources(textureManager, handles, renderCritical);
            }
            collectTextureListResources(textureManager, handles, renderCritical);
            if (includeModelImages) {
                collectModelImageResources(textureManager, handles, allowLazyModelImageFilter, backgroundImages);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return;
        }
        if (renderCritical.isEmpty() && backgroundImages.isEmpty()) {
            return;
        }
        final ExecutorService pool = executorOverride != null ? executorOverride : getOrCreatePool(handles.loader);
        for (final Object resource : renderCritical) {
            enqueueResource(
                    resource,
                    TIER_RENDER_CRITICAL,
                    null,
                    ModelOpenFlowBridge.NO_LOAD_SESSION,
                    handles.resourceHandles,
                    pool);
        }
        for (final Object resource : backgroundImages) {
            enqueueResource(
                    resource,
                    TIER_BACKGROUND_MODEL_IMAGE,
                    null,
                    ModelOpenFlowBridge.NO_LOAD_SESSION,
                    handles.resourceHandles,
                    pool);
        }
    }

    /**
     * Submits a single deserialized {@code CImageResource} to the bounded background pre-decode
     * pool using the shared deduplication set and heap-aware pixel budget.
     *
     * @param imageResource Cubism {@code CImageResource} instance, nullable
     */
    public static void scheduleImageResourcePredecode(final Object imageResource) {
        scheduleImageResourcePredecode(imageResource, TIER_BACKGROUND_MODEL_IMAGE, null);
    }

    static void scheduleImageResourcePredecode(
            final Object imageResource, final int tier, final ExecutorService executorOverride) {
        if (imageResource == null) {
            return;
        }
        final ImageResourceHandles handles = resolveResourceHandles(imageResource.getClass());
        if (handles == null) {
            return;
        }
        final ExecutorService pool = executorOverride != null ? executorOverride : getOrCreatePool(handles.loader);
        enqueueResource(imageResource, tier, null, ModelOpenFlowBridge.NO_LOAD_SESSION, handles, pool);
    }

    private static Boolean readModelImageMode(final Object textureManager, final PredecodeHandles handles) {
        if (handles.getIsTextureInputModelImageMode == null) {
            return null;
        }
        try {
            final Object value = handles.getIsTextureInputModelImageMode.invoke(textureManager);
            return value instanceof Boolean mode ? mode : null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static void collectPreSetupArtMeshResources(
            final Object modelSource,
            final Object textureManager,
            final ModelSourceHandles modelHandles,
            final PredecodeHandles handles,
            final List<Object> out)
            throws Throwable {
        if (modelHandles.getAllArtMeshes == null || handles.getRawFilteredImage == null) {
            return;
        }
        final Object artMeshes = modelHandles.getAllArtMeshes.invoke(modelSource);
        if (!(artMeshes instanceof Iterable<?> meshes)) {
            return;
        }
        Map<Object, Object> modelImagesByGuid = null;
        if (handles.getAllModelImages != null && handles.getModelImageGuid != null) {
            final Object allModelImages = handles.getAllModelImages.invoke(textureManager);
            if (allModelImages instanceof List<?> list && !list.isEmpty()) {
                modelImagesByGuid = new HashMap<>(list.size() * GUID_MAP_CAPACITY_MULTIPLIER);
                for (final Object candidate : list) {
                    if (candidate != null) {
                        final Object guid = handles.getModelImageGuid.invoke(candidate);
                        if (guid != null) {
                            modelImagesByGuid.putIfAbsent(guid, candidate);
                        }
                    }
                }
            }
        }
        for (final Object mesh : meshes) {
            if (mesh == null) {
                continue;
            }
            try {
                final ArtMeshHandles meshHandles =
                        ART_MESH_HANDLES.get(mesh.getClass()).orElse(null);
                if (meshHandles == null || meshHandles.getTextureInputExtension == null) {
                    continue;
                }
                final Object extension = meshHandles.getTextureInputExtension.invoke(mesh);
                if (extension == null) {
                    continue;
                }
                final MethodHandle inputDataGetter =
                        TEXTURE_INPUT_DATA_GETTERS.get(extension.getClass()).orElse(null);
                if (inputDataGetter == null) {
                    continue;
                }
                final Object inputData = inputDataGetter.invoke(extension);
                if (inputData == null) {
                    continue;
                }
                Object modelImage = null;
                if (modelImagesByGuid != null) {
                    final MethodHandle guidGetter = INPUT_DATA_MODEL_IMAGE_GUID_GETTERS
                            .get(inputData.getClass())
                            .orElse(null);
                    if (guidGetter != null) {
                        final Object guid = guidGetter.invoke(inputData);
                        if (guid != null) {
                            modelImage = modelImagesByGuid.get(guid);
                        }
                    }
                }
                if (modelImage == null) {
                    final MethodHandle modelImageGetter = INPUT_DATA_MODEL_IMAGE_GETTERS
                            .get(inputData.getClass())
                            .orElse(null);
                    if (modelImageGetter != null) {
                        modelImage = modelImageGetter.invoke(inputData);
                    }
                }
                if (modelImage == null) {
                    continue;
                }
                final Object resource = handles.getRawFilteredImage.invoke(modelImage);
                if (resource != null) {
                    out.add(resource);
                }
            } catch (final Throwable perMeshFailure) {
                FatalErrors.rethrowIfFatal(perMeshFailure);
            }
        }
    }

    private static void collectPostSetupArtMeshResources(
            final Object modelSource, final ModelSourceHandles modelHandles, final Map<Object, ActiveTextureSpec> out)
            throws Throwable {
        if (modelHandles.getAllArtMeshes == null) {
            return;
        }
        final Object artMeshes = modelHandles.getAllArtMeshes.invoke(modelSource);
        if (!(artMeshes instanceof Iterable<?> meshes)) {
            return;
        }
        for (final Object mesh : meshes) {
            if (mesh == null) {
                continue;
            }
            final ArtMeshHandles meshHandles =
                    ART_MESH_HANDLES.get(mesh.getClass()).orElse(null);
            if (meshHandles == null || meshHandles.getTexture == null) {
                continue;
            }
            final Object texture = meshHandles.getTexture.invoke(mesh);
            if (texture == null) {
                continue;
            }
            final GTextureHandles texHandles =
                    GTEXTURE_HANDLES.get(texture.getClass()).orElse(null);
            if (texHandles == null || texHandles.getSrcImageResource == null) {
                continue;
            }
            final Object resource = texHandles.getSrcImageResource.invoke(texture);
            if (resource == null || out.containsKey(resource)) {
                continue;
            }
            final int mipmapLevel = texHandles.getMipmapLevel != null
                    ? (int) texHandles.getMipmapLevel.invoke(texture)
                    : DEFAULT_MIPMAP_LEVEL;
            final boolean premultiplied = texHandles.getIsPremultiplied != null
                    ? (boolean) texHandles.getIsPremultiplied.invoke(texture)
                    : DEFAULT_PREMULTIPLIED;
            out.put(resource, new ActiveTextureSpec(mipmapLevel, premultiplied));
        }
    }

    private static PrepackSpec registerPrepackSpec(final Object resource, final int mipmapLevel) {
        synchronized (PREPACK_SPECS) {
            final PrepackSpec existing = PREPACK_SPECS.get(resource);
            if (existing != null) {
                return existing;
            }
            final PrepackSpec created = new PrepackSpec(mipmapLevel);
            PREPACK_SPECS.put(resource, created);
            return created;
        }
    }

    private static void collectAtlasResources(
            final Object textureManager, final PredecodeHandles handles, final List<Object> out) throws Throwable {
        if (handles.getTextureAtlases == null || handles.getCachedAtlasImage == null) {
            return;
        }
        final Object atlases = handles.getTextureAtlases.invoke(textureManager);
        if (atlases instanceof List<?> list) {
            for (final Object atlas : list) {
                if (atlas != null) {
                    final Object res = handles.getCachedAtlasImage.invoke(atlas);
                    if (res != null) {
                        out.add(res);
                    }
                }
            }
        }
    }

    private static void collectModelImageResources(
            final Object textureManager,
            final PredecodeHandles handles,
            final boolean allowLazyModelImageFilter,
            final List<Object> out)
            throws Throwable {
        final MethodHandle imageGetter =
                allowLazyModelImageFilter ? handles.getFilteredImage : handles.getRawFilteredImage;
        if (handles.getAllModelImages == null || imageGetter == null) {
            return;
        }
        final Object modelImages = handles.getAllModelImages.invoke(textureManager);
        if (modelImages instanceof List<?> list) {
            for (final Object modelImage : list) {
                if (modelImage != null) {
                    final Object res = imageGetter.invoke(modelImage);
                    if (res != null) {
                        out.add(res);
                    }
                }
            }
        }
    }

    private static void collectTextureListResources(
            final Object textureManager, final PredecodeHandles handles, final List<Object> out) throws Throwable {
        if (handles.getTextureList == null
                || handles.getTextureGroupChildren == null
                || handles.getTextureImageResource == null) {
            return;
        }
        final Object group = handles.getTextureList.invoke(textureManager);
        if (group == null) {
            return;
        }
        final Object children = handles.getTextureGroupChildren.invoke(group);
        if (children instanceof List<?> list) {
            for (final Object texImage : list) {
                if (texImage != null) {
                    final Object res = handles.getTextureImageResource.invoke(texImage);
                    if (res != null) {
                        out.add(res);
                    }
                }
            }
        }
    }

    static void schedulePredecodeWithPrepackForTest(
            final Object imageResource,
            final int mipmapLevel,
            final long loadSessionId,
            final ExecutorService executorOverride) {
        if (imageResource == null || !ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
            return;
        }
        final ImageResourceHandles handles = resolveResourceHandles(imageResource.getClass());
        if (handles == null) {
            return;
        }
        final ExecutorService pool = executorOverride != null ? executorOverride : getOrCreatePool(handles.loader);
        enqueueResource(
                imageResource,
                TIER_RENDER_CRITICAL,
                registerPrepackSpec(imageResource, mipmapLevel),
                loadSessionId,
                handles,
                pool);
    }

    private static void enqueueResource(
            final Object resource,
            final int tier,
            final PrepackSpec prepackSpec,
            final long loadSessionId,
            final ImageResourceHandles handles,
            final ExecutorService pool) {
        if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
            return;
        }
        final boolean newlyScheduled = SCHEDULED_RESOURCES.add(resource);
        if (!newlyScheduled && (prepackSpec == null || prepackSpec.prepacked.get())) {
            return;
        }
        try {
            if ((boolean) handles.isDisposed.invoke(resource)) {
                return;
            }
            if (prepackSpec == null
                    && handles.needsPredecode != null
                    && !(boolean) handles.needsPredecode.invoke(resource)) {
                return;
            }
            final int width = (int) handles.getWidth.invoke(resource);
            final int height = (int) handles.getHeight.invoke(resource);
            if (width < MIN_PREDECODE_WIDTH || height < MIN_PREDECODE_WIDTH) {
                return;
            }
            final long pixels = (long) width * height;
            final Runnable onCancel = newlyScheduled ? () -> SCHEDULED_RESOURCES.remove(resource) : null;
            pool.execute(new PrioritizedPredecodeTask(
                    tier,
                    PREDECODE_SEQUENCE.getAndIncrement(),
                    loadSessionId,
                    () -> runPredecodeTask(resource, pixels, tier, prepackSpec, loadSessionId, handles),
                    onCancel));
        } catch (final RejectedExecutionException rejected) {
            if (newlyScheduled) {
                SCHEDULED_RESOURCES.remove(resource);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static void enqueuePrepackTask(
            final Object resource,
            final PrepackSpec prepackSpec,
            final long loadSessionId,
            final ImageResourceHandles handles,
            final ExecutorService pool) {
        if (prepackSpec == null
                || prepackSpec.prepacked.get()
                || !ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
            return;
        }
        try {
            if ((boolean) handles.isDisposed.invoke(resource)) {
                return;
            }
            pool.execute(new PrioritizedPredecodeTask(
                    TIER_ACTIVE_PREPACK,
                    PREDECODE_SEQUENCE.getAndIncrement(),
                    loadSessionId,
                    () -> runPrepackOnlyTask(resource, prepackSpec, loadSessionId, handles),
                    null));
        } catch (final RejectedExecutionException ignored) {
            // Best-effort pre-packing falls back cleanly to on-demand packing during GL upload.
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static void runPrepackOnlyTask(
            final Object resource,
            final PrepackSpec prepackSpec,
            final long loadSessionId,
            final ImageResourceHandles handles) {
        if (prepackSpec.prepacked.get() || !ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
            return;
        }
        try {
            if ((boolean) handles.isDisposed.invoke(resource)
                    || !ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                return;
            }
            final Object decoded = handles.getImageOrNullIfDisposed.invoke(resource);
            if (decoded != null
                    && ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)
                    && prepackSpec.prepacked.compareAndSet(false, true)) {
                prepackDecodedImage(decoded, prepackSpec.mipmapLevel, loadSessionId, 0L);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static void runPredecodeTask(
            final Object resource,
            final long pixels,
            final int tier,
            final PrepackSpec prepackSpec,
            final long loadSessionId,
            final ImageResourceHandles handles) {
        try {
            if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)
                    || (boolean) handles.isDisposed.invoke(resource)) {
                return;
            }
            final boolean needsPrepack = prepackSpec != null && !prepackSpec.prepacked.get();
            if (!needsPrepack && handles.needsPredecode != null && !(boolean) handles.needsPredecode.invoke(resource)) {
                return;
            }
            if (tier >= TIER_BACKGROUND_MODEL_IMAGE) {
                yieldForActiveGlUploads();
                if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)
                        || (boolean) handles.isDisposed.invoke(resource)) {
                    return;
                }
                if (!needsPrepack
                        && handles.needsPredecode != null
                        && !(boolean) handles.needsPredecode.invoke(resource)) {
                    return;
                }
            }
            final long decodeBytes = pixels * ARGB_BYTES_PER_PIXEL;
            final ModelOpenMemoryBudget budget = ModelOpenMemoryBudget.shared();
            if (!budget.acquireImageDecode(decodeBytes, loadSessionId)) {
                return;
            }
            long heldDecodeBytes = decodeBytes;
            try {
                if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)
                        || (boolean) handles.isDisposed.invoke(resource)) {
                    return;
                }
                final Object decoded = handles.getImageOrNullIfDisposed.invoke(resource);
                if (decoded != null
                        && prepackSpec != null
                        && ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)
                        && prepackSpec.prepacked.compareAndSet(false, true)) {
                    if (prepackDecodedImage(decoded, prepackSpec.mipmapLevel, loadSessionId, heldDecodeBytes)) {
                        heldDecodeBytes = 0L;
                    }
                }
            } finally {
                if (heldDecodeBytes > 0L) {
                    budget.releaseImageDecode(heldDecodeBytes);
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    static void prepackDecodedImage(final Object writableImage, final int mipmapLevel) {
        prepackDecodedImage(writableImage, mipmapLevel, ModelOpenFlowBridge.NO_LOAD_SESSION, 0L);
    }

    static boolean prepackDecodedImage(
            final Object writableImage, final int mipmapLevel, final long loadSessionId, final long heldDecodeBytes) {
        if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
            return false;
        }
        try {
            final MethodHandle getter =
                    BUFFERED_IMAGE_GETTERS.get(writableImage.getClass()).orElse(null);
            if (getter == null) {
                return false;
            }
            final Object rawImage = getter.invoke(writableImage);
            if (!(rawImage instanceof BufferedImage buffered)
                    || !ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                return false;
            }
            final int w = buffered.getWidth();
            final int h = buffered.getHeight();
            final boolean validAlign = mipmapLevel > 0 && (mipmapLevel & (mipmapLevel - 1)) == 0;
            final int dstW = validAlign ? DirectTextureUploadBridge.alignDimensionUp(w, mipmapLevel) : w;
            final int dstH = validAlign ? DirectTextureUploadBridge.alignDimensionUp(h, mipmapLevel) : h;
            return DirectTextureUploadBridge.offerPrepackedRgba(
                    buffered, dstW, dstH, false, loadSessionId, heldDecodeBytes);
        } catch (final OutOfMemoryError ignored) {
            DirectTextureUploadBridge.recordPrepackOomSkip();
            return false;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private static void yieldForActiveGlUploads() {
        for (int slice = 0;
                slice < MAX_GL_UPLOAD_YIELD_SLICES && DirectTextureUploadBridge.hasActiveGlUpload();
                slice++) {
            if (DirectTextureUploadBridge.awaitGlUploadIdle(GL_UPLOAD_YIELD_SLICE_MILLIS)) {
                return;
            }
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
        }
    }

    private static ExecutorService getOrCreatePool(final ClassLoader preferredLoader) {
        final ExecutorService existing = predecodeExecutor;
        if (existing != null) {
            return existing;
        }
        synchronized (ImageDecodeBridge.class) {
            if (predecodeExecutor == null) {
                final int workers = computeWorkerCount(Runtime.getRuntime().availableProcessors());
                predecodeExecutor = createPredecodePool(workers, MAX_PREDECODE_QUEUE_CAPACITY, preferredLoader);
            }
            return predecodeExecutor;
        }
    }

    static ExecutorService createPredecodePool(
            final int workers, final int queueCapacity, final ClassLoader preferredLoader) {
        final ClassLoader contextLoader =
                preferredLoader != null ? preferredLoader : RuntimeThreads.contextClassLoader(ImageDecodeBridge.class);
        final BoundedPriorityBlockingQueue queue = new BoundedPriorityBlockingQueue(queueCapacity);
        ACTIVE_PREDECODE_QUEUES.add(queue);
        return RuntimeThreads.fixedLane(
                workers, queue, RuntimeThreads.daemonThreads(PREDECODE_THREAD_NAME, contextLoader));
    }

    static int computeWorkerCount(final int cpuCount) {
        return Math.min(MAX_POOL_THREADS, Math.max(MIN_POOL_THREADS, cpuCount - 1));
    }

    static long computeMaxInFlightPixels(final long maxHeapBytes) {
        if (maxHeapBytes <= 0L) {
            return MIN_IN_FLIGHT_PIXELS;
        }
        final long heapScaled = maxHeapBytes / BYTES_PER_BUDGET_PIXEL;
        return Math.min(MAX_IN_FLIGHT_PIXELS_CAP, Math.max(MIN_IN_FLIGHT_PIXELS, heapScaled));
    }

    private static void convertAbgrToArgb(
            final byte[] src,
            final int[] dst,
            final int baseOffset,
            final int scanStride,
            final int width,
            final int height) {
        if (baseOffset == 0 && scanStride == width * ABGR_PIXEL_STRIDE) {
            final int total = width * height;
            int s = 0;
            for (int i = 0; i < total; i++, s += ABGR_PIXEL_STRIDE) {
                dst[i] = ((src[s] & BYTE_MASK) << SHIFT_ALPHA)
                        | ((src[s + 3] & BYTE_MASK) << SHIFT_RED)
                        | ((src[s + 2] & BYTE_MASK) << SHIFT_GREEN)
                        | (src[s + 1] & BYTE_MASK);
            }
            return;
        }
        int dstIdx = 0;
        for (int y = 0; y < height; y++) {
            int s = baseOffset + y * scanStride;
            for (int x = 0; x < width; x++, s += ABGR_PIXEL_STRIDE) {
                dst[dstIdx++] = ((src[s] & BYTE_MASK) << SHIFT_ALPHA)
                        | ((src[s + 3] & BYTE_MASK) << SHIFT_RED)
                        | ((src[s + 2] & BYTE_MASK) << SHIFT_GREEN)
                        | (src[s + 1] & BYTE_MASK);
            }
        }
    }

    private static void convertBgrToArgb(
            final byte[] src,
            final int[] dst,
            final int baseOffset,
            final int scanStride,
            final int width,
            final int height) {
        if (baseOffset == 0 && scanStride == width * BGR_PIXEL_STRIDE) {
            final int total = width * height;
            int s = 0;
            for (int i = 0; i < total; i++, s += BGR_PIXEL_STRIDE) {
                dst[i] = OPAQUE_ALPHA
                        | ((src[s + 2] & BYTE_MASK) << SHIFT_RED)
                        | ((src[s + 1] & BYTE_MASK) << SHIFT_GREEN)
                        | (src[s] & BYTE_MASK);
            }
            return;
        }
        int dstIdx = 0;
        for (int y = 0; y < height; y++) {
            int s = baseOffset + y * scanStride;
            for (int x = 0; x < width; x++, s += BGR_PIXEL_STRIDE) {
                dst[dstIdx++] = OPAQUE_ALPHA
                        | ((src[s + 2] & BYTE_MASK) << SHIFT_RED)
                        | ((src[s + 1] & BYTE_MASK) << SHIFT_GREEN)
                        | (src[s] & BYTE_MASK);
            }
        }
    }

    private static PredecodeHandles resolveHandles(final Object textureManager) {
        final PredecodeHandles current = cachedHandles;
        final ClassLoader loader = textureManager.getClass().getClassLoader();
        if (current != null && current.loader == loader) {
            return current;
        }
        try {
            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final Class<?> managerClass = textureManager.getClass();
            final Class<?> atlasClass = HostClassCache.load(
                    loader, "com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas", false);
            final Class<?> modelImageClass =
                    HostClassCache.load(loader, "com.live2d.cubism.doc.model.texture.modelImage.CModelImage", false);
            final Class<?> texGroupClass =
                    HostClassCache.load(loader, "com.live2d.cubism.doc.model.texture.TextureImageGroup", false);
            final Class<?> texImageClass =
                    HostClassCache.load(loader, "com.live2d.cubism.doc.model.texture.CTextureImage", false);
            final Class<?> imageResClass = HostClassCache.load(loader, "com.live2d.graphics.CImageResource", false);
            final Class<?> arrayListClass = HostClassCache.load(loader, "com.live2d.type.CArrayList", false);
            final ImageResourceHandles resourceHandles = resolveResourceHandles(imageResClass);
            if (resourceHandles == null) {
                return null;
            }

            final MethodHandle getTextureAtlases =
                    lookup.findVirtual(managerClass, METHOD_GET_TEXTURE_ATLASES, MethodType.methodType(List.class));
            final MethodHandle getCachedAtlasImage =
                    lookup.findVirtual(atlasClass, METHOD_GET_CACHED_ATLAS_IMAGE, MethodType.methodType(imageResClass));
            final MethodHandle getAllModelImages =
                    lookup.findVirtual(managerClass, METHOD_GET_ALL_MODEL_IMAGES, MethodType.methodType(List.class));
            final MethodHandle getFilteredImage = lookup.findVirtual(
                    modelImageClass, METHOD_GET_FILTERED_IMAGE, MethodType.methodType(imageResClass));
            MethodHandle getRawFilteredImage = null;
            try {
                final Field filteredImageField = HostHandleBinder.declaredField(modelImageClass, FIELD_FILTERED_IMAGE);
                filteredImageField.setAccessible(true);
                getRawFilteredImage = MethodHandles.lookup().unreflectGetter(filteredImageField);
            } catch (final NoSuchFieldException | IllegalAccessException | RuntimeException ignored) {
                // Skip pre-setup model images when direct field access is unavailable.
            }
            final MethodHandle getTextureList =
                    lookup.findVirtual(managerClass, METHOD_GET_TEXTURE_LIST, MethodType.methodType(texGroupClass));
            final MethodHandle getTextureGroupChildren =
                    lookup.findVirtual(texGroupClass, METHOD_GET_CHILDREN, MethodType.methodType(arrayListClass));
            final MethodHandle getTextureImageResource =
                    lookup.findVirtual(texImageClass, METHOD_GET_IMAGE_RESOURCE, MethodType.methodType(imageResClass));
            final MethodHandle getIsTextureInputModelImageMode =
                    resolveDeclaredFieldGetter(managerClass, FIELD_IS_MODEL_IMAGE_MODE);
            final MethodHandle getModelImageGuid = resolveZeroArgMethod(modelImageClass, METHOD_GET_GUID);

            final PredecodeHandles resolved = new PredecodeHandles(
                    loader,
                    getTextureAtlases,
                    getCachedAtlasImage,
                    getAllModelImages,
                    getModelImageGuid,
                    getFilteredImage,
                    getRawFilteredImage,
                    getTextureList,
                    getTextureGroupChildren,
                    getTextureImageResource,
                    getIsTextureInputModelImageMode,
                    resourceHandles);
            cachedHandles = resolved;
            return resolved;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static ImageResourceHandles resolveResourceHandles(final Class<?> imageResClass) {
        final ImageResourceHandles current = cachedResourceHandles;
        final ClassLoader loader = imageResClass.getClassLoader();
        if (current != null && current.loader == loader && current.resourceClass == imageResClass) {
            return current;
        }
        try {
            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final MethodHandle isDisposed =
                    lookup.findVirtual(imageResClass, METHOD_IS_DISPOSED, MethodType.methodType(boolean.class));
            final MethodHandle getWidth =
                    lookup.findVirtual(imageResClass, METHOD_GET_WIDTH, MethodType.methodType(int.class));
            final MethodHandle getHeight =
                    lookup.findVirtual(imageResClass, METHOD_GET_HEIGHT, MethodType.methodType(int.class));
            final MethodHandle getImageOrNull = resolveGetImageHandle(lookup, imageResClass, loader);
            MethodHandle needsPredecode = null;
            try {
                needsPredecode =
                        lookup.findVirtual(imageResClass, METHOD_NEEDS_PREDECODE, MethodType.methodType(boolean.class));
            } catch (final NoSuchMethodException | IllegalAccessException ignored) {
                // Optional fast precheck added by ImageDecodePatcher.
            }
            final ImageResourceHandles resolved = new ImageResourceHandles(
                    loader, imageResClass, isDisposed, getWidth, getHeight, getImageOrNull, needsPredecode);
            cachedResourceHandles = resolved;
            return resolved;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static MethodHandle resolveGetImageHandle(
            final MethodHandles.Lookup lookup, final Class<?> imageResClass, final ClassLoader loader)
            throws ReflectiveOperationException {
        try {
            final Class<?> writableClass = HostClassCache.load(loader, "com.live2d.graphics.CWritableImage", false);
            return lookup.findVirtual(imageResClass, METHOD_GET_IMAGE_OR_NULL, MethodType.methodType(writableClass));
        } catch (final ClassNotFoundException | NoSuchMethodException ignored) {
            final Method method = HostHandleBinder.publicMethod(imageResClass, METHOD_GET_IMAGE_OR_NULL);
            return lookup.unreflect(method);
        }
    }

    private static final class ReadOnlyByteArrayInputStream extends ByteArrayInputStream {

        private final byte[] backing;

        private ReadOnlyByteArrayInputStream(final byte[] bytes) {
            super(bytes);
            this.backing = bytes;
        }

        private byte[] claimUnreadBackingArray() {
            if (this.pos != 0 || this.count != this.backing.length) {
                return null;
            }
            this.pos = this.count;
            return this.backing;
        }
    }

    private static final class TrackedMemoryImageInputStream extends MemoryCacheImageInputStream {

        private boolean closed;

        private TrackedMemoryImageInputStream(final InputStream stream) {
            super(stream);
        }

        @Override
        public void close() throws IOException {
            // ImageIO.read closes the stream when a reader matched; guard against double-close.
            if (!this.closed) {
                this.closed = true;
                super.close();
            }
        }
    }

    private static final class PrioritizedPredecodeTask implements Runnable, Comparable<PrioritizedPredecodeTask> {

        private final int tier;
        private final long sequence;
        private final long loadSessionId;
        private final Runnable delegate;
        private final Runnable onCancel;

        private PrioritizedPredecodeTask(
                final int tier,
                final long sequence,
                final long loadSessionId,
                final Runnable delegate,
                final Runnable onCancel) {
            this.tier = tier;
            this.sequence = sequence;
            this.loadSessionId = loadSessionId;
            this.delegate = delegate;
            this.onCancel = onCancel;
        }

        private boolean belongsToClosedSession(final long closedSessionId) {
            if (this.loadSessionId <= ModelOpenFlowBridge.NO_LOAD_SESSION) {
                return false;
            }
            return this.loadSessionId == closedSessionId
                    || !ModelOpenFlowBridge.isLoadSessionActive(this.loadSessionId);
        }

        private void cancel() {
            if (this.onCancel != null) {
                this.onCancel.run();
            }
        }

        @Override
        public void run() {
            if (!ModelOpenFlowBridge.isLoadSessionActive(this.loadSessionId)) {
                cancel();
                return;
            }
            this.delegate.run();
        }

        @Override
        public int compareTo(final PrioritizedPredecodeTask other) {
            final int tierComparison = Integer.compare(this.tier, other.tier);
            if (tierComparison != 0) {
                return tierComparison;
            }
            return Long.compare(this.sequence, other.sequence);
        }
    }

    /**
     * Bounded priority queue that enforces {@code capacity} on offer while dequeuing lower-tier
     * render-critical tasks ahead of background model-image tasks.
     */
    private static final class BoundedPriorityBlockingQueue extends AbstractQueue<Runnable>
            implements BlockingQueue<Runnable> {

        private final int capacity;
        private final ReentrantLock lock = new ReentrantLock();
        private final Condition notEmpty = this.lock.newCondition();
        private final Condition notFull = this.lock.newCondition();
        private final PriorityQueue<Runnable> heap;

        private BoundedPriorityBlockingQueue(final int capacity) {
            if (capacity < 1) {
                throw new IllegalArgumentException("capacity must be positive: " + capacity);
            }
            this.capacity = capacity;
            this.heap = new PriorityQueue<>(
                    Math.min(capacity, PRIORITY_QUEUE_INITIAL_CAPACITY), BoundedPriorityBlockingQueue::compareTasks);
        }

        private static int compareTasks(final Runnable left, final Runnable right) {
            final boolean leftPrioritized = left instanceof PrioritizedPredecodeTask;
            final boolean rightPrioritized = right instanceof PrioritizedPredecodeTask;
            if (leftPrioritized && rightPrioritized) {
                return ((PrioritizedPredecodeTask) left).compareTo((PrioritizedPredecodeTask) right);
            }
            if (leftPrioritized) {
                return -1;
            }
            if (rightPrioritized) {
                return 1;
            }
            return 0;
        }

        @Override
        public boolean offer(final Runnable task) {
            Objects.requireNonNull(task, "task");
            this.lock.lock();
            try {
                if (this.heap.size() >= this.capacity) {
                    return false;
                }
                this.heap.offer(task);
                this.notEmpty.signal();
                return true;
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public void put(final Runnable task) throws InterruptedException {
            Objects.requireNonNull(task, "task");
            this.lock.lockInterruptibly();
            try {
                while (this.heap.size() >= this.capacity) {
                    this.notFull.await();
                }
                this.heap.offer(task);
                this.notEmpty.signal();
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public boolean offer(final Runnable task, final long timeout, final TimeUnit unit) throws InterruptedException {
            Objects.requireNonNull(task, "task");
            long remainingNanos = unit.toNanos(timeout);
            this.lock.lockInterruptibly();
            try {
                while (this.heap.size() >= this.capacity) {
                    if (remainingNanos <= 0L) {
                        return false;
                    }
                    remainingNanos = this.notFull.awaitNanos(remainingNanos);
                }
                this.heap.offer(task);
                this.notEmpty.signal();
                return true;
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public Runnable take() throws InterruptedException {
            this.lock.lockInterruptibly();
            try {
                while (this.heap.isEmpty()) {
                    this.notEmpty.await();
                }
                final Runnable next = this.heap.poll();
                this.notFull.signal();
                return next;
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public Runnable poll() {
            this.lock.lock();
            try {
                final Runnable next = this.heap.poll();
                if (next != null) {
                    this.notFull.signal();
                }
                return next;
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public Runnable poll(final long timeout, final TimeUnit unit) throws InterruptedException {
            long remainingNanos = unit.toNanos(timeout);
            this.lock.lockInterruptibly();
            try {
                while (this.heap.isEmpty()) {
                    if (remainingNanos <= 0L) {
                        return null;
                    }
                    remainingNanos = this.notEmpty.awaitNanos(remainingNanos);
                }
                final Runnable next = this.heap.poll();
                this.notFull.signal();
                return next;
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public Runnable peek() {
            this.lock.lock();
            try {
                return this.heap.peek();
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public int size() {
            this.lock.lock();
            try {
                return this.heap.size();
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public int remainingCapacity() {
            this.lock.lock();
            try {
                return Math.max(0, this.capacity - this.heap.size());
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public boolean remove(final Object item) {
            this.lock.lock();
            try {
                final boolean removed = this.heap.remove(item);
                if (removed) {
                    this.notFull.signal();
                }
                return removed;
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public boolean contains(final Object item) {
            this.lock.lock();
            try {
                return this.heap.contains(item);
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public void clear() {
            this.lock.lock();
            try {
                this.heap.clear();
                this.notFull.signalAll();
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public int drainTo(final Collection<? super Runnable> target) {
            return drainTo(target, Integer.MAX_VALUE);
        }

        @Override
        public int drainTo(final Collection<? super Runnable> target, final int maxElements) {
            Objects.requireNonNull(target, "target");
            if (target == this) {
                throw new IllegalArgumentException("Cannot drain queue into itself");
            }
            if (maxElements <= 0) {
                return 0;
            }
            this.lock.lock();
            try {
                int moved = 0;
                while (moved < maxElements && !this.heap.isEmpty()) {
                    target.add(this.heap.poll());
                    moved++;
                }
                if (moved > 0) {
                    this.notFull.signalAll();
                }
                return moved;
            } finally {
                this.lock.unlock();
            }
        }

        @Override
        public Iterator<Runnable> iterator() {
            this.lock.lock();
            try {
                return new ArrayList<>(this.heap).iterator();
            } finally {
                this.lock.unlock();
            }
        }

        private int removeLoadSessionTasks(final long closedSessionId) {
            List<PrioritizedPredecodeTask> cancelled = null;
            this.lock.lock();
            try {
                if (this.heap.isEmpty()) {
                    return 0;
                }
                final Iterator<Runnable> iterator = this.heap.iterator();
                while (iterator.hasNext()) {
                    final Runnable item = iterator.next();
                    if (item instanceof PrioritizedPredecodeTask task && task.belongsToClosedSession(closedSessionId)) {
                        iterator.remove();
                        if (cancelled == null) {
                            cancelled = new ArrayList<>();
                        }
                        cancelled.add(task);
                    }
                }
                if (cancelled != null) {
                    this.notFull.signalAll();
                }
            } finally {
                this.lock.unlock();
            }
            if (cancelled == null) {
                return 0;
            }
            for (final PrioritizedPredecodeTask task : cancelled) {
                task.cancel();
            }
            return cancelled.size();
        }
    }

    private static ModelSourceHandles resolveModelSourceHandles(final Class<?> modelSourceClass) {
        final MethodHandle getTextureManager = resolveZeroArgMethod(modelSourceClass, METHOD_GET_TEXTURE_MANAGER);
        if (getTextureManager == null) {
            return null;
        }
        final MethodHandle getAllArtMeshes = resolveZeroArgMethod(modelSourceClass, METHOD_GET_ALL_ART_MESHES);
        return new ModelSourceHandles(getTextureManager, getAllArtMeshes);
    }

    private static ArtMeshHandles resolveArtMeshHandles(final Class<?> artMeshClass) {
        final MethodHandle getTextureInputExtension =
                resolveZeroArgMethod(artMeshClass, METHOD_GET_TEXTURE_INPUT_EXTENSION);
        final MethodHandle getTexture = resolveZeroArgMethod(artMeshClass, METHOD_GET_TEXTURE);
        if (getTextureInputExtension == null && getTexture == null) {
            return null;
        }
        return new ArtMeshHandles(getTextureInputExtension, getTexture);
    }

    private static GTextureHandles resolveGTextureHandles(final Class<?> textureClass) {
        final MethodHandle getSrcImageResource = resolveZeroArgMethod(textureClass, METHOD_GET_SRC_IMAGE_RESOURCE);
        if (getSrcImageResource == null) {
            return null;
        }
        final MethodHandle getMipmapLevel = resolveZeroArgMethod(textureClass, METHOD_GET_MIPMAP_LEVEL);
        final MethodHandle getIsPremultiplied = resolveDeclaredFieldGetter(textureClass, FIELD_IS_PREMULTIPLIED);
        return new GTextureHandles(getSrcImageResource, getMipmapLevel, getIsPremultiplied);
    }

    private static MethodHandle resolveBufferedImageGetter(final Class<?> writableImageClass) {
        return resolveZeroArgMethod(writableImageClass, METHOD_GET_JBUFFERED_IMAGE);
    }

    private static MethodHandle resolveModelImageAccessor(final Class<?> inputDataClass) {
        final Class<?> modelImageClass;
        try {
            modelImageClass = HostClassCache.load(inputDataClass.getClassLoader(), CLASS_MODEL_IMAGE, false);
        } catch (final ClassNotFoundException ignored) {
            return null;
        }
        for (final Field field : HostHandleBinder.declaredFieldsUp(inputDataClass)) {
            if (modelImageClass.isAssignableFrom(field.getType())) {
                try {
                    HostHandleBinder.open(field);
                    return MethodHandles.lookup().unreflectGetter(field);
                } catch (final IllegalAccessException | RuntimeException ignored) {
                    // Continue scanning remaining fields and getters.
                }
            }
        }
        final MethodHandle nullableGetter = resolveZeroArgMethod(inputDataClass, METHOD_GET_MODEL_IMAGE_OR_NULL);
        if (nullableGetter != null
                && modelImageClass.isAssignableFrom(nullableGetter.type().returnType())) {
            return nullableGetter;
        }
        for (final Method method : inputDataClass.getMethods()) {
            if (method.getParameterCount() == 0 && modelImageClass.isAssignableFrom(method.getReturnType())) {
                try {
                    return MethodHandles.publicLookup().unreflect(method);
                } catch (final IllegalAccessException | RuntimeException ignored) {
                    // Continue scanning remaining getters.
                }
            }
        }
        return null;
    }

    private static MethodHandle resolveModelImageGuidAccessor(final Class<?> inputDataClass) {
        final MethodHandle methodGetter = resolveZeroArgMethod(inputDataClass, METHOD_GET_MODEL_IMAGE_GUID);
        if (methodGetter != null) {
            return methodGetter;
        }
        return resolveDeclaredFieldGetter(inputDataClass, FIELD_MODEL_IMAGE_GUID);
    }

    private static MethodHandle resolveZeroArgMethod(final Class<?> targetClass, final String methodName) {
        try {
            final Method method = HostHandleBinder.publicMethod(targetClass, methodName);
            return MethodHandles.publicLookup().unreflect(method);
        } catch (final NoSuchMethodException | IllegalAccessException | RuntimeException ignored) {
            return null;
        }
    }

    private static MethodHandle resolveDeclaredFieldGetter(final Class<?> targetClass, final String fieldName) {
        return HostHandleBinder.optionalDeclaredFieldGetterUp(targetClass, fieldName)
                .orElse(null);
    }

    private record ActiveTextureSpec(int mipmapLevel, boolean premultiplied) {}

    private static final class PrepackSpec {
        private final int mipmapLevel;
        private final AtomicBoolean prepacked = new AtomicBoolean();

        private PrepackSpec(final int mipmapLevel) {
            this.mipmapLevel = mipmapLevel;
        }
    }

    private record ModelSourceHandles(MethodHandle getTextureManager, MethodHandle getAllArtMeshes) {}

    private record ArtMeshHandles(MethodHandle getTextureInputExtension, MethodHandle getTexture) {}

    private record GTextureHandles(
            MethodHandle getSrcImageResource, MethodHandle getMipmapLevel, MethodHandle getIsPremultiplied) {}

    private record ImageResourceHandles(
            ClassLoader loader,
            Class<?> resourceClass,
            MethodHandle isDisposed,
            MethodHandle getWidth,
            MethodHandle getHeight,
            MethodHandle getImageOrNullIfDisposed,
            MethodHandle needsPredecode) {}

    private record PredecodeHandles(
            ClassLoader loader,
            MethodHandle getTextureAtlases,
            MethodHandle getCachedAtlasImage,
            MethodHandle getAllModelImages,
            MethodHandle getModelImageGuid,
            MethodHandle getFilteredImage,
            MethodHandle getRawFilteredImage,
            MethodHandle getTextureList,
            MethodHandle getTextureGroupChildren,
            MethodHandle getTextureImageResource,
            MethodHandle getIsTextureInputModelImageMode,
            ImageResourceHandles resourceHandles) {}
}
