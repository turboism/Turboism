package dev.turboism.adapter.cubism.optimization.clipmask;

import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.RandomAccess;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Scissor-limited clears for clipping-mask render textures.
 *
 * <p>The host clears each pooled grayscale mask attachment with an unscissored
 * {@code glClear(GL_COLOR_BUFFER_BIT)} before drawing the mask meshes. The mask
 * geometry usually covers a tiny fraction of the canvas, so this bridge narrows the
 * clear to the union of the mask's screen-space bounding box and whatever the same
 * pooled texture still had written by an earlier pass. The dirty rectangle is tracked
 * per {@code GRenderTexture} and invalidated when its GL name, size or context
 * changes; the first use of a texture therefore keeps the original full clear.</p>
 *
 * <p>The woven bytes stay loader-neutral: {@code rendering/e|d.a(AGRenderer, a, CRect)}
 * reports its pass through {@link ClipMaskDeduplicationBridge} before the mask clear,
 * runs the {@code Function<Object, Consumer<Boolean>>} slot in {@link #CLEAR_PROPERTY} right
 * before {@code glClear}, and runs the returned restore action right after it with
 * {@code Boolean.TRUE} on normal return or {@code Boolean.FALSE} if {@code glClear} throws.
 * All host objects stay inside this bridge.</p>
 *
 * <p>Camera zoom and pan change the projection every frame, so this bridge keeps its
 * cost off the per-drawable path: host members are resolved once into
 * {@link MethodHandle}s (see {@link HostHandles}), the viewport is read from the
 * driver at most once per mask-texture size per frame instead of once per clear, and
 * the mask silhouettes' local bounds, their projected rectangles and the camera
 * matrices are memoized for the duration of one frame. Those memoized values are
 * camera- and pose-invariant within a single scene render — the host updates the
 * model before it renders and does not mutate mesh positions or component lists
 * during the pass — and are dropped at every frame boundary, so a pan or zoom is
 * never measured against a previous frame's geometry.</p>
 */
public final class ClipMaskScissorBridge implements AutoCloseable {

    /**
     * Default-enabled production switch. The hook is installed with the clip-mask
     * optimization; this property is only a diagnostic escape hatch.
     */
    public static final String ENABLE_PROPERTY = "turboism.optimization.clipMaskScissorClear";

    /**
     * Slot for the {@code Function<Object, Consumer<Boolean>>} bracketing the mask {@code glClear}:
     * the argument is the host render context, the result is the restore action to run
     * after the clear with {@code Boolean.TRUE} on normal return or {@code Boolean.FALSE} when
     * {@code glClear} throws, or {@code null} when nothing was changed and nothing is owed.
     */
    public static final String CLEAR_PROPERTY = "turboism.clip-mask-scissor.clear";

    /** Payload-free statistics slot. */
    public static final String STATS_PROPERTY = "turboism.clip-mask-scissor.stats";

    private static final int GL_SCISSOR_BOX = 0x0C10;
    private static final int GL_SCISSOR_TEST = 0x0C11;
    private static final int GL_VIEWPORT = 0x0BA2;
    private static final int MAX_TEXTURE_STATES = 128;
    private static final int MAX_FRAME_ENTRIES = 512;

    private static final Set<ClipMaskScissorBridge> LIVE_BRIDGES =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static volatile boolean configuredDefault = true;
    private static volatile boolean resolvedEnabled = computeEnabled();

    private final HostHandles.HostField renderSystemLease;
    private final MethodHandle contextCamera;
    private final MethodHandle rendererEntity;
    private final MethodHandle entityComponents;
    private final MethodHandle entityRenderer;
    private final MethodHandle entityTransform;
    private final MethodHandle clippingValidMasks;
    private final MethodHandle transformLocalToWorld;
    private final MethodHandle meshContainer;
    private final MethodHandle mesh;
    private final MethodHandle meshPositions;
    private final MethodHandle meshStep;
    private final MethodHandle cameraProjection;
    private final MethodHandle cameraWorldToCamera;
    private final MethodHandle matrixValues;
    private final MethodHandle leaseGl;
    private final MethodHandle leaseTexture;
    private final MethodHandle textureWidth;
    private final MethodHandle textureHeight;
    private final MethodHandle textureGlName;
    private final MethodHandle glGetIntegerv;
    private final MethodHandle glIsEnabled;
    private final MethodHandle glEnable;
    private final MethodHandle glDisable;
    private final MethodHandle glScissor;

    private final Class<?> clippingType;
    private final Class<?> meshRendererType;

    /** Per-frame memo: mask mesh -> local-space bounds. */
    private final Map<Object, float[]> localBoundsByMesh = new IdentityHashMap<>();
    /** Per-frame memo: mask entity -> screen rectangle plus the camera and viewport it was projected with. */
    private final Map<Object, ProjectedRect> rectByMaskEntity = new IdentityHashMap<>();
    /** Per-frame memo: camera -> {projection, worldToCamera} values. */
    private final Map<Object, float[][]> matricesByCamera = new IdentityHashMap<>();

    private final ArrayDeque<float[]> localBoundsPool = new ArrayDeque<>();
    private final ArrayDeque<ProjectedRect> projectedRectPool = new ArrayDeque<>();
    private final ArrayDeque<float[][]> cameraMatricesPool = new ArrayDeque<>();

    private final WeakDirtyTextureMap dirtyTextures = new WeakDirtyTextureMap();
    private final int[] viewport = new int[4];
    private final int[] clearRect = new int[ClipMaskScissorGeometry.RECT_VALUES];
    private final int[] currentRect = new int[ClipMaskScissorGeometry.RECT_VALUES];
    private final int[] projectedRect = new int[ClipMaskScissorGeometry.RECT_VALUES];
    private final float[] localBounds = new float[6];
    private final float[] screenBox = new float[4];

    private final AtomicBoolean active = new AtomicBoolean();
    private final LongAdder clearPasses = new LongAdder();
    private final LongAdder scissorPasses = new LongAdder();
    private final LongAdder fullClearPasses = new LongAdder();
    private final LongAdder clearedPixels = new LongAdder();
    private final LongAdder baselinePixels = new LongAdder();
    private final LongAdder failures = new LongAdder();

    private final Function<Object, Consumer<Boolean>> clearConsult = this::beforeClear;
    private final Consumer<Boolean> afterClearAction = this::afterClear;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;

    private final PendingClear pending = new PendingClear();
    private Object currentRenderSystem;
    private Object currentRenderer;
    private Object[] currentMasks;
    private int currentMaskCount;
    private Object viewportGl;
    private int viewportTextureWidth = -1;
    private int viewportTextureHeight = -1;
    private boolean viewportValid;
    private Object scissorStateGl;
    private int scissorStateTextureWidth = -1;
    private int scissorStateTextureHeight = -1;
    private boolean scissorStateValid;
    private boolean cachedScissorEnabled;
    private final int[] cachedScissorBox = new int[4];
    private boolean pendingActive;
    private volatile boolean enabled = resolvedEnabled;
    private Properties installedProperties;
    private boolean reportedFailure;

    /**
     * @param loader        admitted host loader
     * @param cubismVersion exact reviewed Cubism version
     * @throws ReflectiveOperationException when a reviewed host member is absent
     */
    public ClipMaskScissorBridge(final ClassLoader loader, final String cubismVersion)
            throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        final String renderSystemOwner = ClipMaskDeduplicationTarget.renderSystemOwner(cubismVersion);
        final Class<?> renderSystemType = HostHandles.load(loader, renderSystemOwner);
        renderSystemLease = HostHandles.field(renderSystemType, OptimizationRenderHostNames.RENDER_SYSTEM_LEASE2);

        final Class<?> contextType = HostHandles.load(loader, OptimizationRenderHostNames.CONTEXT_TYPE);
        contextCamera = accessor(
                contextType,
                OptimizationRenderHostNames.CONTEXT_CAMERA,
                MethodType.methodType(Object.class, Object.class));

        final Class<?> rendererType = HostHandles.load(loader, "com/live2d/graphics3d/component/AGRenderer");
        rendererEntity = accessor(rendererType, "getEntity", MethodType.methodType(Object.class, Object.class));

        final Class<?> entityType = HostHandles.load(loader, "com/live2d/graphics3d/entity/GEntity");
        Method componentsGetter = null;
        for (final Method method : entityType.getMethods()) {
            if (method.getName().equals("getComponents")
                    && method.getParameterCount() == 0
                    && !method.getReturnType().equals(List.class)) {
                componentsGetter = method;
                break;
            }
        }
        if (componentsGetter == null) {
            throw new NoSuchMethodException("getComponents returning non-List Components on GEntity");
        }
        entityComponents = HostHandles.virtual(componentsGetter, MethodType.methodType(Object.class, Object.class));
        entityRenderer = accessor(entityType, "getRenderer", MethodType.methodType(Object.class, Object.class));
        entityTransform = accessor(entityType, "getTransform", MethodType.methodType(Object.class, Object.class));

        clippingType = HostHandles.load(loader, "com/live2d/graphics3d/component/GClipping");
        clippingValidMasks =
                accessor(clippingType, "getClippingVaildMasks", MethodType.methodType(Object.class, Object.class));

        final Class<?> transformType = HostHandles.load(loader, "com/live2d/graphics3d/component/GTransform");
        transformLocalToWorld =
                accessor(transformType, "getLocalToWorldMatrix", MethodType.methodType(Object.class, Object.class));

        meshRendererType = HostHandles.load(loader, "com/live2d/graphics3d/component/GMeshRenderer");
        meshContainer =
                accessor(meshRendererType, "getMeshContainer", MethodType.methodType(Object.class, Object.class));
        final Class<?> meshContainerType = HostHandles.load(loader, "com/live2d/graphics3d/component/GMeshContainer");
        mesh = accessor(meshContainerType, "getMesh", MethodType.methodType(Object.class, Object.class));
        final Class<?> meshType = HostHandles.load(loader, OptimizationRenderHostNames.MESH_TYPE);
        meshPositions = accessor(meshType, "getPositions", MethodType.methodType(float[].class, Object.class));
        meshStep = accessor(meshType, "getStep", MethodType.methodType(int.class, Object.class));

        final Class<?> cameraType = HostHandles.load(loader, "com/live2d/graphics3d/GCamera");
        cameraProjection =
                accessor(cameraType, "getProjectionMatrix", MethodType.methodType(Object.class, Object.class));
        cameraWorldToCamera =
                accessor(cameraType, "getWorldToCameraMatrix", MethodType.methodType(Object.class, Object.class));
        final Class<?> matrixType = HostHandles.load(loader, "com/live2d/graphics3d/type/GMatrix44");
        matrixValues = accessor(
                matrixType,
                OptimizationRenderHostNames.MATRIX_VALUES,
                MethodType.methodType(float[].class, Object.class));

        final Class<?> leaseType = renderSystemLease.type();
        leaseGl = accessor(
                leaseType, OptimizationRenderHostNames.LEASE_GL, MethodType.methodType(Object.class, Object.class));
        leaseTexture = accessor(
                leaseType,
                OptimizationRenderHostNames.LEASE_TEXTURE,
                MethodType.methodType(Object.class, Object.class));
        final Class<?> textureType = HostHandles.load(loader, "com/live2d/graphics3d/texture/GRenderTexture");
        textureWidth = accessor(textureType, "getWidth", MethodType.methodType(int.class, Object.class));
        textureHeight = accessor(textureType, "getHeight", MethodType.methodType(int.class, Object.class));
        textureGlName = accessor(textureType, "getGlTextureName", MethodType.methodType(int.class, Object.class));

        final Class<?> glType = HostHandles.load(loader, "com/jogamp/opengl/GL");
        glGetIntegerv = accessor(
                glType,
                "glGetIntegerv",
                MethodType.methodType(void.class, Object.class, int.class, int[].class, int.class),
                int.class,
                int[].class,
                int.class);
        glIsEnabled = accessor(
                glType, "glIsEnabled", MethodType.methodType(boolean.class, Object.class, int.class), int.class);
        glEnable = accessor(glType, "glEnable", MethodType.methodType(void.class, Object.class, int.class), int.class);
        glDisable =
                accessor(glType, "glDisable", MethodType.methodType(void.class, Object.class, int.class), int.class);
        glScissor = accessor(
                glType,
                "glScissor",
                MethodType.methodType(void.class, Object.class, int.class, int.class, int.class, int.class),
                int.class,
                int.class,
                int.class,
                int.class);
    }

    /**
     * Resolves one reviewed member whose parameter types are pinned but whose return type is checked by
     * the bridge's call shape.
     *
     * <p>The member is discovered by name and exact parameter types (as the reviewed layout declares it)
     * and opened through {@link HostHandles}, so the discovered descriptor decides which overload is
     * bound and the unreflection is the one opening policy.</p>
     */
    private static MethodHandle accessor(
            final Class<?> owner, final String name, final MethodType shape, final Class<?>... parameters)
            throws ReflectiveOperationException {
        return HostHandles.virtual(ReflectAccess.publicMethod(owner, name, parameters), shape);
    }

    /** Sets the startup-configured default when the diagnostic property is absent. */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        refreshEnabled();
    }

    /**
     * Re-evaluates {@link #ENABLE_PROPERTY} against {@code configuredDefault} and synchronizes
     * all active scissor bridges.
     *
     * @return updated activation state
     */
    public static boolean refreshEnabled() {
        final boolean current = computeEnabled();
        resolvedEnabled = current;
        synchronized (LIVE_BRIDGES) {
            for (final ClipMaskScissorBridge bridge : LIVE_BRIDGES) {
                bridge.enabled = current;
            }
        }
        return current;
    }

    /** True unless the diagnostic property explicitly disables scissor clears. */
    public static boolean enabledByPreference() {
        return computeEnabled();
    }

    private static boolean computeEnabled() {
        final String value = System.getProperty(ENABLE_PROPERTY);
        return value == null ? configuredDefault : Boolean.parseBoolean(value);
    }

    /** Rejects occupied slots rather than replacing another installation. */
    public synchronized void install() {
        if (!active.compareAndSet(false, true)) {
            throw new IllegalStateException("clip mask scissor bridge already active");
        }
        enabled = refreshEnabled();
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(CLEAR_PROPERTY) || properties.containsKey(STATS_PROPERTY)) {
                active.set(false);
                throw new IllegalStateException("clip mask scissor slots occupied");
            }
            LIVE_BRIDGES.add(this);
            enabled = resolvedEnabled;
            HostSlotRegistry.put(properties, CLEAR_PROPERTY, clearConsult);
            HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
            installedProperties = properties;
        }
    }

    @Override
    public synchronized void close() {
        if (!active.compareAndSet(true, false)) return;
        LIVE_BRIDGES.remove(this);
        abortPending();
        pending.reset();
        currentRenderSystem = null;
        currentRenderer = null;
        currentMasks = null;
        currentMaskCount = 0;
        dropFrameCaches();
        clearFramePools();
        dirtyTextures.clear();
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                HostSlotRegistry.remove(properties, CLEAR_PROPERTY, clearConsult);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
            }
        }
    }

    /** Reads the installed bridge's counters without holding a host object. */
    public static Map<String, Long> installedSnapshot() {
        final Object slot = HostSlotRegistry.get(STATS_PROPERTY);
        if (!(slot instanceof Supplier<?> supplier)) return Map.of();
        try {
            final Object value = supplier.get();
            if (!(value instanceof Map<?, ?> map)) return Map.of();
            final java.util.LinkedHashMap<String, Long> copy = new java.util.LinkedHashMap<>();
            map.forEach((key, count) -> {
                if (key instanceof String name && count instanceof Number number) {
                    copy.put(name, number.longValue());
                }
            });
            return Map.copyOf(copy);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Map.of();
        }
    }

    /** Work and bandwidth counters; no per-frame timing is inferred from them. */
    public Map<String, Long> snapshot() {
        final Map<String, Long> map = new LinkedHashMap<>();
        final long baseline = baselinePixels.sum();
        final long cleared = clearedPixels.sum();
        final long saved = Math.max(0L, baseline - cleared);
        map.put("active", active.get() ? 1L : 0L);
        map.put("enabled", (active.get() ? enabled : enabledByPreference()) ? 1L : 0L);
        map.put("clearPasses", clearPasses.sum());
        map.put("scissorPasses", scissorPasses.sum());
        map.put("fullClearPasses", fullClearPasses.sum());
        map.put("clearedPixels", cleared);
        map.put("baselinePixels", baseline);
        map.put("savedPixels", saved);
        map.put("savedPermille", baseline == 0L ? 0L : (saved * 1000L) / baseline);
        map.put("trackedTextures", (long) dirtyTextures.size());
        map.put("cachedMeshes", (long) localBoundsByMesh.size());
        map.put("cachedRects", (long) rectByMaskEntity.size());
        map.put("failures", failures.sum());
        return Map.copyOf(map);
    }

    /**
     * Entry of the woven mask pass, called through
     * {@link ClipMaskDeduplicationBridge} on a deduplication miss.
     *
     * @param renderSystem host render system owning the pooled mask attachment
     * @param renderer     clipped renderer whose mask pass is about to run
     */
    void beganPass(final Object renderSystem, final Object renderer) {
        beganPass(renderSystem, renderer, null, 0);
    }

    /**
     * Entry of the woven mask pass with a pre-resolved valid-mask snapshot.
     *
     * @param renderSystem host render system owning the pooled mask attachment
     * @param renderer     clipped renderer whose mask pass is about to run
     * @param masks        pre-resolved valid-mask snapshot array, or {@code null} to resolve lazily
     * @param maskCount    number of valid entries in {@code masks}
     */
    void beganPass(final Object renderSystem, final Object renderer, final Object[] masks, final int maskCount) {
        if (!active.get()) return;
        abortPending();
        currentRenderSystem = renderSystem;
        currentRenderer = renderer;
        if (masks != null && maskCount > 0 && maskCount <= masks.length) {
            currentMasks = masks;
            currentMaskCount = maskCount;
        } else {
            currentMasks = null;
            currentMaskCount = 0;
        }
    }

    /** Normal exit of the woven mask pass. */
    void endedPass() {
        abortPending();
        currentRenderSystem = null;
        currentRenderer = null;
        currentMasks = null;
        currentMaskCount = 0;
    }

    /**
     * Frame boundary: everything measured in this frame is pose- and camera-specific, so the
     * memoized silhouettes, projected rectangles, camera matrices and the cached viewport are
     * dropped here rather than trusted into a pan, zoom or model update.
     */
    void endedFrame() {
        abortPending();
        currentRenderSystem = null;
        currentRenderer = null;
        currentMasks = null;
        currentMaskCount = 0;
        dropFrameCaches();
        dirtyTextures.expungeAll();
    }

    /**
     * Woven consult immediately before the mask attachment's {@code glClear}.
     *
     * @param context host render context carrying the camera
     * @return the restore action to run right after the clear, or {@code null} when the clear
     *     must stay untouched
     */
    private Consumer<Boolean> beforeClear(final Object context) {
        if (!active.get()) return null;
        if (!enabled) {
            abortPending();
            dirtyTextures.clear();
            return null;
        }
        final Object renderSystem = currentRenderSystem;
        final Object renderer = currentRenderer;
        if (renderSystem == null || renderer == null || context == null) return null;
        abortPending();
        dirtyTextures.expunge();
        pending.reset();
        pendingActive = true;
        try {
            prepareClear(renderSystem, renderer, context);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observeFailure(failure);
            invalidatePending();
        }
        return afterClearAction;
    }

    private void prepareClear(final Object renderSystem, final Object renderer, final Object context) throws Throwable {
        final Object lease = renderSystemLease.get(renderSystem);
        if (lease == null) {
            invalidatePending();
            return;
        }
        final Object gl = leaseGl.invokeExact(lease);
        final Object texture = leaseTexture.invokeExact(lease);
        if (gl == null || texture == null) {
            invalidatePending();
            return;
        }
        final int width = (int) textureWidth.invokeExact(texture);
        final int height = (int) textureHeight.invokeExact(texture);
        final int glName = (int) textureGlName.invokeExact(texture);
        pending.gl = gl;
        pending.texture = texture;
        pending.textureGlName = glName;
        pending.textureWidth = width;
        pending.textureHeight = height;

        if (!ensureViewport(gl, width, height)) {
            invalidatePending();
            return;
        }
        pending.baselinePixels = (long) viewport[2] * viewport[3];
        final int[] bounds = maskBounds(context, renderer);
        if (bounds == null) {
            invalidatePending();
            return;
        }
        ClipMaskScissorGeometry.copy(bounds, pending.currentRect);

        final DirtyTexture previous = dirtyTextures.get(texture);
        final boolean reusable = previous != null && previous.matches(gl, glName, width, height);
        if (reusable) {
            ClipMaskScissorGeometry.union(previous.rect, bounds, clearRect);
        } else {
            ClipMaskScissorGeometry.copy(bounds, clearRect);
        }
        pending.fullClear = !reusable || ClipMaskScissorGeometry.coversViewport(clearRect, viewport);
        if (pending.fullClear) {
            pending.clearPixels = pending.baselinePixels;
            if (!disableScissorForFullClear(gl)) invalidatePending();
            return;
        }
        pending.clearPixels = ClipMaskScissorGeometry.area(clearRect);
        if (!applyScissor(gl)) invalidatePending();
    }

    private void afterClear(final Boolean succeeded) {
        if (!Boolean.TRUE.equals(succeeded)) {
            abortPending();
            return;
        }
        if (!pendingActive) return;
        pendingActive = false;
        try {
            restoreScissor();
            if (pending.invalid) {
                dropDirty(pending);
                countClear(0L, false, pending.baselinePixels);
                return;
            }
            rememberDirty();
            countClear(pending.clearPixels, !pending.fullClear, pending.baselinePixels);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            invalidateScissorState();
            observeFailure(failure);
        } finally {
            pending.reset();
        }
    }

    private void countClear(final long cleared, final boolean scissored, final long baseline) {
        clearPasses.increment();
        if (scissored) {
            scissorPasses.increment();
            clearedPixels.add(cleared);
            baselinePixels.add(baseline);
            return;
        }
        fullClearPasses.increment();
        clearedPixels.add(baseline);
        baselinePixels.add(baseline);
    }

    /**
     * Reads the driver's viewport once per mask-texture size and GL context per frame.
     *
     * <p>The rect math assumes the mask attachment's viewport matches the attachment, so a
     * different render target (or a resized one) always re-reads. The frame boundary drops the
     * cache as well, bounding any stale value to the frame it was read in.</p>
     */
    private boolean ensureViewport(final Object gl, final int width, final int height) throws Throwable {
        if (viewportValid && viewportGl == gl && viewportTextureWidth == width && viewportTextureHeight == height) {
            return true;
        }
        final boolean wasValid = viewportValid;
        final int previousX = viewport[0];
        final int previousY = viewport[1];
        final int previousWidth = viewport[2];
        final int previousHeight = viewport[3];
        viewportValid = false;
        viewportGl = null;
        viewportTextureWidth = -1;
        viewportTextureHeight = -1;
        viewport[0] = 0;
        viewport[1] = 0;
        viewport[2] = 0;
        viewport[3] = 0;
        glGetIntegerv.invokeExact(gl, GL_VIEWPORT, viewport, 0);
        if (viewport[2] <= 0 || viewport[3] <= 0) {
            viewport[2] = 0;
            viewport[3] = 0;
            invalidateScissorState();
            clearProjectedRects();
            return false;
        }
        if (!wasValid
                || viewport[0] != previousX
                || viewport[1] != previousY
                || viewport[2] != previousWidth
                || viewport[3] != previousHeight) {
            clearProjectedRects();
        }
        viewportGl = gl;
        viewportTextureWidth = width;
        viewportTextureHeight = height;
        viewportValid = true;
        return true;
    }

    /**
     * Unions the projected screen bounds of every mask of this pass.
     *
     * @return the shared {@link #currentRect} scratch, or {@code null} when any mask cannot be
     *     projected and the caller has to keep the full clear
     */
    private int[] maskBounds(final Object context, final Object renderer) throws Throwable {
        final Object[] snapshotMasks = currentMasks;
        final int snapshotCount = currentMaskCount;
        if (snapshotMasks != null) {
            if (snapshotCount <= 0 || snapshotCount > snapshotMasks.length) return null;
            final Object camera = contextCamera.invokeExact(context);
            if (camera == null) return null;
            final float[][] matrices = cameraMatrices(camera);
            if (matrices == null) return null;
            for (int index = 0; index < snapshotCount; index++) {
                final Object mask = snapshotMasks[index];
                if (mask == null || !projectMask(mask, camera, matrices)) return null;
                if (index == 0) {
                    ClipMaskScissorGeometry.copy(projectedRect, currentRect);
                } else {
                    ClipMaskScissorGeometry.union(currentRect, projectedRect, currentRect);
                }
            }
            return currentRect;
        }

        final Object clipping = clippingOf(renderer);
        if (clipping == null) return null;
        final Object masksValue = clippingValidMasks.invokeExact(clipping);
        if (!(masksValue instanceof List<?> masks) || masks.isEmpty()) return null;
        final Object camera = contextCamera.invokeExact(context);
        if (camera == null) return null;
        final float[][] matrices = cameraMatrices(camera);
        if (matrices == null) return null;

        if (masks instanceof RandomAccess) {
            for (int index = 0, size = masks.size(); index < size; index++) {
                final Object mask = masks.get(index);
                if (mask == null || !projectMask(mask, camera, matrices)) return null;
                if (index == 0) {
                    ClipMaskScissorGeometry.copy(projectedRect, currentRect);
                } else {
                    ClipMaskScissorGeometry.union(currentRect, projectedRect, currentRect);
                }
            }
            return currentRect;
        }

        boolean any = false;
        for (final Object mask : masks) {
            if (mask == null) return null;
            if (!projectMask(mask, camera, matrices)) return null;
            if (!any) {
                ClipMaskScissorGeometry.copy(projectedRect, currentRect);
                any = true;
            } else {
                ClipMaskScissorGeometry.union(currentRect, projectedRect, currentRect);
            }
        }
        return any ? currentRect : null;
    }

    /**
     * Projects one mask entity, reusing the rectangle already computed for it in this frame.
     *
     * <p>Writes {@link #projectedRect}. A mask silhouette is shared by every clipped renderer
     * that names it, so this memo removes the repeated vertex scan and matrix work for the
     * second and later mask sets of the same frame.</p>
     */
    private boolean projectMask(final Object mask, final Object camera, final float[][] matrices) throws Throwable {
        final Object maskRenderer = entityRenderer.invokeExact(mask);
        if (maskRenderer == null || !meshRendererType.isInstance(maskRenderer)) return false;
        final ProjectedRect memo = rectByMaskEntity.get(maskRenderer);
        if (memo != null && memo.matches(camera, viewport)) {
            ClipMaskScissorGeometry.copy(memo.rect, projectedRect);
            return true;
        }
        if (!projectRenderer(maskRenderer, matrices)) return false;
        if (memo == null) {
            if (rectByMaskEntity.size() >= MAX_FRAME_ENTRIES) clearProjectedRects();
            rectByMaskEntity.put(maskRenderer, borrowProjectedRect(camera, viewport, projectedRect));
        } else {
            memo.update(camera, viewport, projectedRect);
        }
        return true;
    }

    /** Projects one mask mesh renderer into {@link #projectedRect}. */
    private boolean projectRenderer(final Object renderer, final float[][] matrices) throws Throwable {
        final Object entity = rendererEntity.invokeExact(renderer);
        if (entity == null) return false;
        final Object transform = entityTransform.invokeExact(entity);
        final float[] localToWorld;
        if (transform == null) {
            localToWorld = IDENTITY;
        } else {
            final Object matrix = transformLocalToWorld.invokeExact(transform);
            if (matrix == null) return false;
            localToWorld = (float[]) matrixValues.invokeExact(matrix);
            if (localToWorld == null) return false;
        }

        final Object container = meshContainer.invokeExact(renderer);
        if (container == null) return false;
        final Object meshObject = mesh.invokeExact(container);
        if (meshObject == null) return false;
        final float[] bounds = localBoundsOf(meshObject);
        if (bounds == null) return false;
        if (!ClipMaskScissorGeometry.projectBox(bounds, localToWorld, matrices[1], matrices[0], viewport, screenBox)) {
            return false;
        }
        ClipMaskScissorGeometry.screenToRect(screenBox, projectedRect, viewport);
        return true;
    }

    /**
     * Local-space bounds of a mask mesh, scanned at most once per mesh per frame.
     *
     * <p>The host deforms meshes during its model update, which completes before the scene is
     * rendered, so a mesh's positions are fixed for the frame and the scan result can be reused
     * by every mask pass that draws it.</p>
     */
    private float[] localBoundsOf(final Object meshObject) throws Throwable {
        final float[] cached = localBoundsByMesh.get(meshObject);
        if (cached != null) return cached;
        final float[] positions = (float[]) meshPositions.invokeExact(meshObject);
        if (positions == null) return null;
        final int step = (int) meshStep.invokeExact(meshObject);
        if (!ClipMaskScissorGeometry.localBounds(positions, step, localBounds)) return null;
        if (localBoundsByMesh.size() >= MAX_FRAME_ENTRIES) clearLocalBounds();
        final float[] bounds = borrowLocalBounds(localBounds);
        localBoundsByMesh.put(meshObject, bounds);
        return bounds;
    }

    private float[][] cameraMatrices(final Object camera) throws Throwable {
        final float[][] cached = matricesByCamera.get(camera);
        if (cached != null) return cached;
        final Object projection = cameraProjection.invokeExact(camera);
        final Object worldToCamera = cameraWorldToCamera.invokeExact(camera);
        if (projection == null || worldToCamera == null) return null;
        final float[] projectionValues = (float[]) matrixValues.invokeExact(projection);
        final float[] viewValues = (float[]) matrixValues.invokeExact(worldToCamera);
        if (projectionValues == null || viewValues == null) return null;
        if (matricesByCamera.size() >= MAX_FRAME_ENTRIES) clearCameraMatrices();
        final float[][] entry = borrowCameraMatrices(projectionValues, viewValues);
        matricesByCamera.put(camera, entry);
        return entry;
    }

    private Object clippingOf(final Object renderer) throws Throwable {
        final Object entity = rendererEntity.invokeExact(renderer);
        if (entity == null) return null;
        final Object components = entityComponents.invokeExact(entity);
        if (components instanceof List<?> list && components instanceof RandomAccess) {
            for (int index = 0, size = list.size(); index < size; index++) {
                final Object component = list.get(index);
                if (clippingType.isInstance(component)) return component;
            }
            return null;
        }
        if (!(components instanceof Iterable<?> iterable)) return null;
        for (final Object component : iterable) {
            if (clippingType.isInstance(component)) return component;
        }
        return null;
    }

    private void loadScissorState(final Object gl, final int width, final int height) throws Throwable {
        if (!scissorStateValid
                || scissorStateGl != gl
                || scissorStateTextureWidth != width
                || scissorStateTextureHeight != height) {
            invalidateScissorState();
            final boolean wasEnabled = (boolean) glIsEnabled.invokeExact(gl, GL_SCISSOR_TEST);
            if (wasEnabled) {
                glGetIntegerv.invokeExact(gl, GL_SCISSOR_BOX, cachedScissorBox, 0);
            }
            cachedScissorEnabled = wasEnabled;
            scissorStateGl = gl;
            scissorStateTextureWidth = width;
            scissorStateTextureHeight = height;
            scissorStateValid = true;
        }
        pending.previousScissorEnabled = cachedScissorEnabled;
        if (cachedScissorEnabled) {
            pending.previousBox[0] = cachedScissorBox[0];
            pending.previousBox[1] = cachedScissorBox[1];
            pending.previousBox[2] = cachedScissorBox[2];
            pending.previousBox[3] = cachedScissorBox[3];
        }
    }

    private void invalidateScissorState() {
        scissorStateValid = false;
        scissorStateGl = null;
        scissorStateTextureWidth = -1;
        scissorStateTextureHeight = -1;
        cachedScissorEnabled = false;
        cachedScissorBox[0] = 0;
        cachedScissorBox[1] = 0;
        cachedScissorBox[2] = 0;
        cachedScissorBox[3] = 0;
    }

    private boolean applyScissor(final Object gl) throws Throwable {
        final int width = clearRect[2] - clearRect[0];
        final int height = clearRect[3] - clearRect[1];
        if (width < 0 || height < 0) return false;
        loadScissorState(gl, pending.textureWidth, pending.textureHeight);
        glEnable.invokeExact(gl, GL_SCISSOR_TEST);
        pending.scissorChanged = true;
        glScissor.invokeExact(gl, clearRect[0], clearRect[1], width, height);
        return true;
    }

    private boolean disableScissorForFullClear(final Object gl) throws Throwable {
        loadScissorState(gl, pending.textureWidth, pending.textureHeight);
        if (!pending.previousScissorEnabled) return true;
        glDisable.invokeExact(gl, GL_SCISSOR_TEST);
        pending.scissorChanged = true;
        return true;
    }

    private void restoreScissor() throws Throwable {
        if (!pending.scissorChanged) return;
        pending.scissorChanged = false;
        final Object gl = pending.gl;
        if (gl == null) return;
        if (pending.previousScissorEnabled) {
            glEnable.invokeExact(gl, GL_SCISSOR_TEST);
            if (pending.previousBox[2] >= 0 && pending.previousBox[3] >= 0) {
                glScissor.invokeExact(
                        gl,
                        pending.previousBox[0],
                        pending.previousBox[1],
                        pending.previousBox[2],
                        pending.previousBox[3]);
            }
        } else {
            glDisable.invokeExact(gl, GL_SCISSOR_TEST);
        }
    }

    private void rememberDirty() {
        dirtyTextures.expunge();
        final Object texture = pending.texture;
        if (texture == null || pending.gl == null) return;
        if (ClipMaskScissorGeometry.isEmpty(pending.currentRect)) {
            dirtyTextures.remove(texture);
            return;
        }
        final DirtyTexture previous = dirtyTextures.get(texture);
        if (previous != null
                && previous.matches(pending.gl, pending.textureGlName, pending.textureWidth, pending.textureHeight)) {
            ClipMaskScissorGeometry.copy(pending.currentRect, previous.rect);
            return;
        }
        if (dirtyTextures.size() >= MAX_TEXTURE_STATES) {
            dirtyTextures.expungeAll();
            if (dirtyTextures.size() >= MAX_TEXTURE_STATES) dirtyTextures.clear();
        }
        dirtyTextures.put(
                texture,
                pending.gl,
                pending.textureGlName,
                pending.textureWidth,
                pending.textureHeight,
                pending.currentRect);
    }

    private void dropDirty(final PendingClear clear) {
        if (clear.texture == null) return;
        // We do not know how far the interrupted pass got; a full clear next
        // time is cheaper than trusting a dirty rectangle we could not update.
        dirtyTextures.remove(clear.texture);
    }

    private void invalidatePending() {
        pending.invalid = true;
        invalidateScissorState();
    }

    private void abortPending() {
        if (!pendingActive) return;
        pendingActive = false;
        invalidateScissorState();
        try {
            dropDirty(pending);
            if (!pending.scissorChanged) return;
            restoreScissor();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            observeFailure(failure);
        } finally {
            pending.reset();
        }
    }

    private void dropFrameCaches() {
        viewportValid = false;
        viewportGl = null;
        viewportTextureWidth = -1;
        viewportTextureHeight = -1;
        invalidateScissorState();
        clearLocalBounds();
        clearProjectedRects();
        clearCameraMatrices();
    }

    private ProjectedRect borrowProjectedRect(final Object camera, final int[] viewport, final int[] source) {
        final ProjectedRect pooled = projectedRectPool.pollLast();
        if (pooled != null) {
            pooled.update(camera, viewport, source);
            return pooled;
        }
        return new ProjectedRect(camera, viewport, source);
    }

    private float[] borrowLocalBounds(final float[] source) {
        float[] pooled = localBoundsPool.pollLast();
        if (pooled == null) {
            pooled = new float[6];
        }
        System.arraycopy(source, 0, pooled, 0, 6);
        return pooled;
    }

    private float[][] borrowCameraMatrices(final float[] projectionValues, final float[] viewValues) {
        float[][] pooled = cameraMatricesPool.pollLast();
        if (pooled == null) {
            pooled = new float[2][];
        }
        pooled[0] = projectionValues;
        pooled[1] = viewValues;
        return pooled;
    }

    private void clearLocalBounds() {
        if (localBoundsByMesh.isEmpty()) return;
        for (final float[] bounds : localBoundsByMesh.values()) {
            if (localBoundsPool.size() < MAX_FRAME_ENTRIES) {
                localBoundsPool.addLast(bounds);
            }
        }
        localBoundsByMesh.clear();
    }

    private void clearProjectedRects() {
        if (rectByMaskEntity.isEmpty()) return;
        for (final ProjectedRect entry : rectByMaskEntity.values()) {
            entry.reset();
            if (projectedRectPool.size() < MAX_FRAME_ENTRIES) {
                projectedRectPool.addLast(entry);
            }
        }
        rectByMaskEntity.clear();
    }

    private void clearCameraMatrices() {
        if (matricesByCamera.isEmpty()) return;
        for (final float[][] pair : matricesByCamera.values()) {
            pair[0] = null;
            pair[1] = null;
            if (cameraMatricesPool.size() < MAX_FRAME_ENTRIES) {
                cameraMatricesPool.addLast(pair);
            }
        }
        matricesByCamera.clear();
    }

    private void clearFramePools() {
        localBoundsPool.clear();
        projectedRectPool.clear();
        cameraMatricesPool.clear();
    }

    private void observeFailure(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        failures.increment();
        if (!reportedFailure) {
            reportedFailure = true;
            final Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException invoked
                            && invoked.getTargetException() != null
                    ? invoked.getTargetException()
                    : failure;
            System.err.println("[ClipMaskScissor] Observer failure: " + cause);
            cause.printStackTrace(System.err);
        }
    }

    private static final float[] IDENTITY = {
        1.0f, 0.0f, 0.0f, 0.0f,
        0.0f, 1.0f, 0.0f, 0.0f,
        0.0f, 0.0f, 1.0f, 0.0f,
        0.0f, 0.0f, 0.0f, 1.0f
    };

    /** One projected mask rectangle plus the camera and viewport it was projected with. */
    private static final class ProjectedRect {
        private Object camera;
        private int viewportX;
        private int viewportY;
        private int viewportWidth;
        private int viewportHeight;
        private final int[] rect = new int[ClipMaskScissorGeometry.RECT_VALUES];

        ProjectedRect(final Object camera, final int[] viewport, final int[] source) {
            this.camera = camera;
            this.viewportX = viewport[0];
            this.viewportY = viewport[1];
            this.viewportWidth = viewport[2];
            this.viewportHeight = viewport[3];
            ClipMaskScissorGeometry.copy(source, rect);
        }

        boolean matches(final Object camera, final int[] viewport) {
            return this.camera == camera
                    && this.viewportX == viewport[0]
                    && this.viewportY == viewport[1]
                    && this.viewportWidth == viewport[2]
                    && this.viewportHeight == viewport[3];
        }

        void update(final Object camera, final int[] viewport, final int[] source) {
            this.camera = camera;
            this.viewportX = viewport[0];
            this.viewportY = viewport[1];
            this.viewportWidth = viewport[2];
            this.viewportHeight = viewport[3];
            ClipMaskScissorGeometry.copy(source, rect);
        }

        void reset() {
            this.camera = null;
            this.viewportX = 0;
            this.viewportY = 0;
            this.viewportWidth = 0;
            this.viewportHeight = 0;
        }
    }

    /**
     * Identity-keyed weak map from host {@code GRenderTexture} to {@link DirtyTexture}.
     *
     * <p>Lookups use {@link System#identityHashCode(Object)} and {@code ==} so host
     * {@code equals}/{@code hashCode} are never invoked. Stale texture keys and cleared GL
     * contexts are expunged synchronously on render-thread event boundaries and {@code close()}
     * without timers or polling; {@link #size()} is safe for off-thread diagnostic snapshots.</p>
     */
    private static final class WeakDirtyTextureMap {
        private static final int TABLE_SIZE = 256;
        private static final int TABLE_MASK = TABLE_SIZE - 1;

        private final Entry[] table = new Entry[TABLE_SIZE];
        private final ReferenceQueue<Object> keyQueue = new ReferenceQueue<>();
        private final ReferenceQueue<Object> glQueue = new ReferenceQueue<>();
        private volatile int size;

        int size() {
            return size;
        }

        DirtyTexture get(final Object texture) {
            if (texture == null) return null;
            final int hash = System.identityHashCode(texture);
            final int index = bucketIndex(hash);
            Entry prev = null;
            Entry cur = table[index];
            while (cur != null) {
                final Entry next = cur.next;
                final Object key = cur.get();
                if (key == null || cur.value == null || cur.value.isGlCleared()) {
                    unlinkNode(index, prev, cur, next);
                } else if (cur.hash == hash && key == texture) {
                    return cur.value;
                } else {
                    prev = cur;
                }
                cur = next;
            }
            return null;
        }

        void put(
                final Object texture,
                final Object gl,
                final int glTextureName,
                final int width,
                final int height,
                final int[] source) {
            final int hash = System.identityHashCode(texture);
            final int index = bucketIndex(hash);
            Entry prev = null;
            Entry cur = table[index];
            while (cur != null) {
                final Entry next = cur.next;
                final Object key = cur.get();
                if (key == null || cur.value == null || cur.value.isGlCleared()) {
                    unlinkNode(index, prev, cur, next);
                } else if (cur.hash == hash && key == texture) {
                    cur.value.glRef.clear();
                    cur.value = new DirtyTexture(gl, glQueue, cur, glTextureName, width, height, source);
                    return;
                } else {
                    prev = cur;
                }
                cur = next;
            }
            final Entry entry = new Entry(texture, hash, keyQueue, table[index]);
            entry.value = new DirtyTexture(gl, glQueue, entry, glTextureName, width, height, source);
            table[index] = entry;
            size = size + 1;
        }

        void remove(final Object texture) {
            if (texture == null) return;
            final int hash = System.identityHashCode(texture);
            final int index = bucketIndex(hash);
            Entry prev = null;
            Entry cur = table[index];
            while (cur != null) {
                final Entry next = cur.next;
                final Object key = cur.get();
                if (key == null || cur.value == null || cur.value.isGlCleared()) {
                    unlinkNode(index, prev, cur, next);
                } else if (cur.hash == hash && key == texture) {
                    unlinkNode(index, prev, cur, next);
                    return;
                } else {
                    prev = cur;
                }
                cur = next;
            }
        }

        void expunge() {
            Reference<?> ref;
            while ((ref = keyQueue.poll()) != null) {
                if (ref instanceof Entry entry) {
                    unlinkEntry(entry);
                }
            }
            while ((ref = glQueue.poll()) != null) {
                if (ref instanceof GlRef glRef && glRef.entry.value == glRef.owner) {
                    unlinkEntry(glRef.entry);
                }
            }
        }

        void expungeAll() {
            expunge();
            if (size == 0) return;
            for (int index = 0; index < table.length; index++) {
                Entry prev = null;
                Entry cur = table[index];
                while (cur != null) {
                    final Entry next = cur.next;
                    if (cur.get() == null || cur.value == null || cur.value.isGlCleared()) {
                        unlinkNode(index, prev, cur, next);
                    } else {
                        prev = cur;
                    }
                    cur = next;
                }
            }
        }

        void clear() {
            for (int index = 0; index < table.length; index++) {
                Entry cur = table[index];
                table[index] = null;
                while (cur != null) {
                    final Entry next = cur.next;
                    if (cur.value != null) cur.value.glRef.clear();
                    cur.value = null;
                    cur.next = null;
                    cur.clear();
                    cur = next;
                }
            }
            size = 0;
            while (keyQueue.poll() != null) {
                // Drain stale key references after clearing the table.
            }
            while (glQueue.poll() != null) {
                // Drain stale GL references after clearing the table.
            }
        }

        private void unlinkEntry(final Entry target) {
            final int index = bucketIndex(target.hash);
            Entry prev = null;
            Entry cur = table[index];
            while (cur != null) {
                final Entry next = cur.next;
                if (cur == target) {
                    unlinkNode(index, prev, cur, next);
                    return;
                }
                prev = cur;
                cur = next;
            }
        }

        private void unlinkNode(final int index, final Entry prev, final Entry cur, final Entry next) {
            if (prev == null) {
                table[index] = next;
            } else {
                prev.next = next;
            }
            if (cur.value != null) cur.value.glRef.clear();
            cur.value = null;
            cur.next = null;
            cur.clear();
            size = size - 1;
        }

        private static int bucketIndex(final int identityHash) {
            return (identityHash ^ (identityHash >>> 16)) & TABLE_MASK;
        }

        private static final class Entry extends WeakReference<Object> {
            final int hash;
            DirtyTexture value;
            Entry next;

            Entry(final Object key, final int hash, final ReferenceQueue<Object> queue, final Entry next) {
                super(key, queue);
                this.hash = hash;
                this.next = next;
            }
        }

        private static final class GlRef extends WeakReference<Object> {
            final Entry entry;
            final DirtyTexture owner;

            GlRef(final Object gl, final ReferenceQueue<Object> queue, final Entry entry, final DirtyTexture owner) {
                super(gl, queue);
                this.entry = entry;
                this.owner = owner;
            }
        }
    }

    private static final class DirtyTexture {
        final WeakDirtyTextureMap.GlRef glRef;
        final int glTextureName;
        final int width;
        final int height;
        final int[] rect;

        DirtyTexture(
                final Object gl,
                final ReferenceQueue<Object> glQueue,
                final WeakDirtyTextureMap.Entry entry,
                final int glTextureName,
                final int width,
                final int height,
                final int[] source) {
            this.glRef = new WeakDirtyTextureMap.GlRef(gl, glQueue, entry, this);
            this.glTextureName = glTextureName;
            this.width = width;
            this.height = height;
            this.rect = new int[ClipMaskScissorGeometry.RECT_VALUES];
            ClipMaskScissorGeometry.copy(source, this.rect);
        }

        boolean isGlCleared() {
            return glRef.get() == null;
        }

        boolean matches(final Object gl, final int glTextureName, final int width, final int height) {
            return gl != null
                    && this.glRef.get() == gl
                    && this.glTextureName == glTextureName
                    && this.width == width
                    && this.height == height;
        }
    }

    /** Reused scratch for one mask clear, so the mask path allocates nothing per pass. */
    private static final class PendingClear {
        final int[] currentRect = new int[ClipMaskScissorGeometry.RECT_VALUES];
        final int[] previousBox = new int[4];
        Object gl;
        Object texture;
        int textureGlName;
        int textureWidth;
        int textureHeight;
        long baselinePixels;
        long clearPixels;
        boolean fullClear;
        boolean invalid;
        boolean scissorChanged;
        boolean previousScissorEnabled;

        void reset() {
            gl = null;
            texture = null;
            textureGlName = 0;
            textureWidth = 0;
            textureHeight = 0;
            baselinePixels = 0L;
            clearPixels = 0L;
            fullClear = false;
            invalid = false;
            scissorChanged = false;
            previousScissorEnabled = false;
        }
    }
}
