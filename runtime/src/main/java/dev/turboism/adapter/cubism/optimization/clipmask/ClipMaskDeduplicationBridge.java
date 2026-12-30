package dev.turboism.adapter.cubism.optimization.clipmask;

import dev.turboism.adapter.cubism.optimization.HashMix64;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.RandomAccess;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Loader-neutral bridge for the zero-quality-loss clipping-mask deduplication optimization.
 *
 * <p>Inside {@code rendering/e.a(AGRenderer, a, CRect)} (and its 5.0-5.2 counterpart
 * {@code rendering/d}), the woven bytecode consults JDK functional-interface slots in
 * {@link System#getProperties()}:</p>
 *
 * <ul>
 *   <li>{@link #DEDUPE_PROPERTY} - {@code BiPredicate<Object, Object>} receiving
 *       {@code (renderSystem, renderer)} at mask-pass entry. On a dedupe hit, applies the
 *       cached mask texture and uniforms to {@code renderer.getCurMaterial()}, sets
 *       {@code renderSystem.f}, and returns {@code true} so the host skips FBO allocation,
 *       bind, clear and draws. On a miss it starts the scissor pass of
 *       {@link ClipMaskScissorBridge} and returns {@code false}: one slot carries both
 *       decisions, so a mask pass costs one property lookup at entry instead of two.</li>
 *   <li>{@link #RECORD_PROPERTY} - {@code BiConsumer<Object, Object>} receiving
 *       {@code (renderSystem, renderer)} on miss return. Records {@code renderSystem.f} and
 *       keeps it alive for later passes in the same frame, then ends the scissor pass.</li>
 *   <li>{@link #RELEASE_PROPERTY} - {@code Predicate<Object>} receiving {@code renderSystem}.
 *       In {@code endClipping}, suppresses releasing {@code renderSystem.f} to the pool
 *       mid-frame if it is held in the dedupe cache.</li>
 *   <li>{@link #FRAME_PROPERTY} - {@code Runnable} at {@code CEViewContext.renderScene_exe}
 *       exit, releasing all held mask textures to the pool and dropping every per-frame
 *       cache of both bridges.</li>
 *   <li>{@link #STATS_PROPERTY} - {@code Supplier<Map<String, Long>>} reporting hits,
 *       misses and frames.</li>
 * </ul>
 *
 * <p>Every host member is resolved once into a {@link MethodHandle} (see
 * {@link HostHandles}). Renderer-to-{@code GClipping} bindings and reusable mask-snapshot buffers
 * live in a bounded identity weak cache across frames so steady-state frames avoid repeating the
 * linear component walk or reallocating {@code Object[]} snapshots, while each frame validates
 * {@code isRemove} once and clears strong mask-entity references at the frame boundary. Mask
 * digests live in a primitive-keyed per-frame table so no consult boxes a {@link Long} and no
 * rendered mask texture is ever reused across frames.</p>
 */
public final class ClipMaskDeduplicationBridge implements AutoCloseable {

    /** Enable property. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.clipMaskDeduplication";
    /** Validation property. */
    public static final String VALIDATION_PROPERTY = "turboism.validation.clipMaskDeduplication";

    /** Slot for the {@code BiPredicate<Object, Object>} mask-pass entry consult. */
    public static final String DEDUPE_PROPERTY = "turboism.clip-mask-dedupe.consult";

    /** Slot for the {@code BiConsumer<Object, Object>} mask-pass exit consult. */
    public static final String RECORD_PROPERTY = "turboism.clip-mask-dedupe.record";

    /** Slot for the {@code Predicate<Object>} end-clipping release consult. */
    public static final String RELEASE_PROPERTY = "turboism.clip-mask-dedupe.release";

    /** Slot for the {@code Runnable} frame-render entry depth bracket. */
    public static final String FRAME_ENTER_PROPERTY = "turboism.clip-mask-dedupe.frame-enter";

    /** Slot for the {@code Runnable} frame boundary. */
    public static final String FRAME_PROPERTY = "turboism.clip-mask-dedupe.frame";

    /** Payload-free statistics slot. */
    public static final String STATS_PROPERTY = "turboism.clip-mask-dedupe.stats";

    private static final int MAX_HELD_LEASES = 128;
    private static final int MAX_FRAME_RENDERERS = 4096;
    private static final int MAX_CACHED_SCALES = 16;
    private static final long DIGEST_LENGTH_MULTIPLIER = 31L;
    private static final Object[] EMPTY_MASKS = new Object[0];

    private static volatile ClipMaskDeduplicationBridge current;

    private final ClassLoader loader;

    // Resolved host members
    private final Class<?> clippingType;
    private final MethodHandle getValidMasks;
    private final MethodHandle isRemove;
    private final MethodHandle getInvert;
    private final MethodHandle getEntity;
    private final MethodHandle getComponents;
    private final MethodHandle getComponentList;
    private final MethodHandle getCurMaterial;
    private final MethodHandle setTexture;
    private final MethodHandle setVector2;
    private final MethodHandle setFloat;
    private final MethodHandle gVector2Constructor;
    private final Object zeroOffsetVector;

    private final MethodHandle getRenderTexture;
    private final MethodHandle getTextureWidth;
    private final MethodHandle getTextureHeight;

    private final HostHandles.HostField renderSystemLease;
    private final Object poolInstance;
    private final MethodHandle poolRelease;

    // Per-frame and cross-frame caches (host rendering is single-threaded)
    final DigestTable currentFrameMasks = new DigestTable(64);
    final ArrayDeque<CachedMaskEntry> maskEntryPool = new ArrayDeque<>(16);
    private final DualWeakIdentityMap<ResolvedClip> resolvedRenderers =
            new DualWeakIdentityMap<>(ResolvedClip.class, 64, 8192, ResolvedClip::onEvict);
    private final ArrayList<ResolvedClip> touchedClips = new ArrayList<>(64);
    private final Set<Object> noClipThisFrame = Collections.newSetFromMap(new IdentityHashMap<>(64));
    private final Set<Object> heldLeases = Collections.newSetFromMap(new IdentityHashMap<>(64));
    private final ArrayList<Object> heldLeaseList = new ArrayList<>(16);
    private final long[] scaleKeys = new long[MAX_CACHED_SCALES];
    private final Object[] scaleValues = new Object[MAX_CACHED_SCALES];
    private int scaleCacheSize;
    private int nextScaleEvictIndex;
    private Object pendingRenderSystem;
    private Object pendingRenderer;
    private ResolvedClip pendingResolved;
    private long pendingFrameKey;
    private boolean pendingValid;
    private final ThreadLocal<int[]> renderDepth = ThreadLocal.withInitial(() -> new int[1]);
    private long frameGeneration = 1L;

    // Metrics
    private final LongAdder frames = new LongAdder();
    private final LongAdder dedupeHits = new LongAdder();
    private final LongAdder dedupeMisses = new LongAdder();
    private final LongAdder distinctMaskSets = new LongAdder();
    private final LongAdder failures = new LongAdder();
    private final AtomicLong heldPeak = new AtomicLong();

    private final AtomicBoolean active = new AtomicBoolean();
    private Properties installedProperties;
    private ClipMaskScissorBridge scissor;

    private final BiPredicate<Object, Object> passEntry = this::onPassEntry;
    private final BiConsumer<Object, Object> passExit = this::onPassExit;
    private final Predicate<Object> releaseConsult = this::onReleaseConsult;
    private final Runnable frameEnter = this::onFrameEnter;
    private final Runnable frameBoundary = this::onFrameBoundaryExit;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;

    /**
     * One renderer's cross-frame structural clip state and reusable mask-snapshot buffer.
     *
     * <p>The {@code GClipping} component is held weakly so host reverse references cannot keep an
     * {@code AGRenderer} alive. {@link #lastValidatedFrame} ensures {@code isRemove} is checked
     * once per frame; {@link #masks} retains its allocated capacity across frames while its active
     * slots are nulled at every frame boundary so no strong {@code GEntity} reference survives.</p>
     */
    private static final class ResolvedClip {
        DualWeakIdentityMap.SecondaryRef clippingRef;
        boolean remove;
        long lastValidatedFrame;
        boolean touchedThisFrame;
        Object[] masks;
        int maskCount;
        long digest;

        ResolvedClip(final boolean remove, final long frameGeneration) {
            this.remove = remove;
            this.lastValidatedFrame = frameGeneration;
            this.masks = EMPTY_MASKS;
            this.maskCount = 0;
            this.digest = 0L;
        }

        Object clipping() {
            final DualWeakIdentityMap.SecondaryRef ref = clippingRef;
            return ref == null ? null : ref.get();
        }

        void onEvict() {
            clearMasks();
            clippingRef = null;
        }

        void clearMasks() {
            if (maskCount > 0) {
                Arrays.fill(masks, 0, maskCount, null);
                maskCount = 0;
            }
            digest = 0L;
            touchedThisFrame = false;
        }
    }

    static final class CachedMaskEntry {
        private Object renderSystem;
        private Object[] masks;
        private int maskCount;
        private Object lease;
        private Object renderTexture;
        private Object scale;

        CachedMaskEntry() {
            this.masks = EMPTY_MASKS;
        }

        CachedMaskEntry(
                final Object renderSystem,
                final Object[] masks,
                final Object lease,
                final Object renderTexture,
                final Object scale) {
            this.renderSystem = renderSystem;
            this.masks = masks == null ? EMPTY_MASKS : masks;
            this.maskCount = this.masks.length;
            this.lease = lease;
            this.renderTexture = renderTexture;
            this.scale = scale;
        }

        Object renderSystem() {
            return renderSystem;
        }

        Object[] masks() {
            return masks;
        }

        int maskCount() {
            return maskCount;
        }

        Object lease() {
            return lease;
        }

        Object renderTexture() {
            return renderTexture;
        }

        Object scale() {
            return scale;
        }

        void populate(
                final Object renderSystem,
                final Object[] sourceMasks,
                final int count,
                final Object lease,
                final Object renderTexture,
                final Object scale) {
            this.renderSystem = renderSystem;
            if (masks.length < count) {
                masks = new Object[count];
            } else if (maskCount > count) {
                Arrays.fill(masks, count, maskCount, null);
            }
            if (count > 0) {
                System.arraycopy(sourceMasks, 0, masks, 0, count);
            }
            this.maskCount = count;
            this.lease = lease;
            this.renderTexture = renderTexture;
            this.scale = scale;
        }

        void reset() {
            renderSystem = null;
            if (maskCount > 0) {
                Arrays.fill(masks, 0, maskCount, null);
                maskCount = 0;
            }
            lease = null;
            renderTexture = null;
            scale = null;
        }

        boolean matches(final Object expectedRenderSystem, final Object[] expectedMasks, final int expectedMaskCount) {
            if (renderSystem != expectedRenderSystem || maskCount != expectedMaskCount) {
                return false;
            }
            for (int index = 0; index < expectedMaskCount; index++) {
                if (masks[index] != expectedMasks[index]) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * Creates a new {@code ClipMaskDeduplicationBridge} instance.
     *
     * @param loader the loader
     * @param cubismVersion the cubism version
     * @throws java.lang.ReflectiveOperationException if an error occurs
     */
    public ClipMaskDeduplicationBridge(final ClassLoader loader, final String cubismVersion)
            throws ReflectiveOperationException {
        this.loader = Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        final HostTableHandleBinder binder =
                HostTableHandleBinder.forVersion("clip-mask-deduplication", cubismVersion, loader);
        final HostTableHandleBinder loaderBinder = HostTableHandleBinder.forLoader("clip-mask-deduplication", loader);
        final MethodType objectUnary = MethodType.methodType(Object.class, Object.class);
        final MethodType booleanUnary = MethodType.methodType(boolean.class, Object.class);
        final MethodType intUnary = MethodType.methodType(int.class, Object.class);

        renderSystemLease = binder.field("renderSystemLease");

        clippingType = binder.loadClass("clipping");
        getValidMasks = binder.virtual(clippingType, "clippingValidMasks", objectUnary);
        isRemove = binder.virtual(clippingType, "clippingIsRemove", booleanUnary);
        getInvert = binder.virtual(clippingType, "clippingGetInvert", booleanUnary);

        final Class<?> rendererClass = binder.loadClass("renderer");
        getEntity = binder.virtual(rendererClass, "rendererGetEntity", objectUnary);
        getCurMaterial = binder.virtual(rendererClass, "rendererGetCurMaterial", objectUnary);

        final Class<?> entityClass = binder.loadClass("entity");
        final MethodHandle boundComponents = binder.optionalVirtual(entityClass, "entityGetComponents", objectUnary);
        final Class<?> componentsType;
        if (boundComponents != null) {
            getComponents = boundComponents;
            componentsType = binder.optionalClass("components");
        } else {
            final Method componentsMethod = ClipMaskHostHandles.findComponentsGetter(entityClass);
            getComponents = HostHandles.virtual(componentsMethod, objectUnary);
            componentsType = componentsMethod.getReturnType();
        }
        getComponentList = resolveComponentListHandle(binder, componentsType);

        setTexture = binder.virtual(
                "materialSetTexture", MethodType.methodType(void.class, Object.class, String.class, Object.class));
        setVector2 = materialSetter(
                binder,
                loaderBinder,
                "materialSetVector2WithUnit",
                "materialSetVector2",
                MethodType.methodType(void.class, Object.class, String.class, Object.class, Object.class),
                MethodType.methodType(void.class, Object.class, String.class, Object.class));
        setFloat = materialSetter(
                binder,
                loaderBinder,
                "materialSetFloatWithUnit",
                "materialSetFloat",
                MethodType.methodType(void.class, Object.class, String.class, float.class, Object.class),
                MethodType.methodType(void.class, Object.class, String.class, float.class));

        gVector2Constructor =
                binder.construct("gVector2Ctor", MethodType.methodType(Object.class, float.class, float.class));
        zeroOffsetVector = open(gVector2Constructor, 0.0f, 0.0f);

        final Class<?> leaseClass = renderSystemLease.type();
        getRenderTexture = binder.virtual(leaseClass, "leaseGetRenderTexture", objectUnary);

        final Class<?> textureClass = binder.loadClass("renderTexture");
        getTextureWidth = binder.virtual(textureClass, "textureGetWidth", intUnary);
        getTextureHeight = binder.virtual(textureClass, "textureGetHeight", intUnary);

        try {
            poolInstance = binder.field("poolInstance").get(null);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException("mask lease pool unavailable", failure);
        }
        poolRelease = binder.virtual("poolRelease", MethodType.methodType(void.class, Object.class, Object.class));
    }

    /**
     * Resolves a reviewed material uniform setter across the admitted host families.
     *
     * <p>Cubism 5.3 declares {@code setFloat(String, float, Integer)} and
     * {@code setVector2(String, GVector2, Integer)}; 5.0-5.2 declare the same setters without the
     * trailing render unit. Both adapt to one four-argument call shape — the missing unit is
     * dropped by the handle — so the dedupe hit path stays a single {@code invokeExact} on every
     * version instead of refusing the optimization on the older families.</p>
     */
    private static MethodHandle materialSetter(
            final HostTableHandleBinder binder,
            final HostTableHandleBinder loaderBinder,
            final String withUnitBindingId,
            final String plainBindingId,
            final MethodType fourArgShape,
            final MethodType threeArgShape)
            throws ReflectiveOperationException {
        final MethodHandle withUnit = binder.optionalVirtual(withUnitBindingId, fourArgShape);
        if (withUnit != null) {
            return withUnit;
        }
        MethodHandle plain = binder.optionalVirtual(plainBindingId, threeArgShape);
        if (plain == null) {
            plain = loaderBinder.optionalVirtual(plainBindingId, threeArgShape);
        }
        if (plain == null) {
            throw new NoSuchMethodException(withUnitBindingId + " / " + plainBindingId);
        }
        return MethodHandles.dropArguments(plain, plain.type().parameterCount(), Object.class)
                .asType(fourArgShape);
    }

    /** Resolves the reviewed zero offset vector once, failing the bridge when the host refuses it. */
    private static Object open(final MethodHandle constructor, final float x, final float y)
            throws ReflectiveOperationException {
        try {
            return (Object) constructor.invokeExact(x, y);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException("GVector2 constructor refused", failure);
        }
    }

    /** {@return true when either the explicit system property or the validation flag is enabled} */
    public static boolean enabledByPreference() {
        final String explicit = System.getProperty(ENABLE_PROPERTY);
        if (explicit != null) return Boolean.parseBoolean(explicit);
        return Boolean.getBoolean(VALIDATION_PROPERTY);
    }

    /**
     * Attaches the scissor-limit bridge so its mask-pass state follows the dedupe decision: a
     * pass begins only when the dedupe misses, and it ends on the pass' normal exit.
     *
     * @param scissorBridge installed scissor bridge, or {@code null} when it was refused
     */
    public void attachScissorBridge(final ClipMaskScissorBridge scissorBridge) {
        this.scissor = scissorBridge;
    }

    /** Rejects occupied slots rather than replacing another installation. */
    public synchronized void install() {
        if (!active.compareAndSet(false, true)) {
            throw new IllegalStateException("clip mask deduplication bridge already active");
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(DEDUPE_PROPERTY)
                    || properties.containsKey(RECORD_PROPERTY)
                    || properties.containsKey(RELEASE_PROPERTY)
                    || properties.containsKey(FRAME_ENTER_PROPERTY)
                    || properties.containsKey(FRAME_PROPERTY)) {
                active.set(false);
                throw new IllegalStateException("clip mask deduplication slots occupied");
            }
            HostSlotRegistry.put(properties, DEDUPE_PROPERTY, passEntry);
            HostSlotRegistry.put(properties, RECORD_PROPERTY, passExit);
            HostSlotRegistry.put(properties, RELEASE_PROPERTY, releaseConsult);
            HostSlotRegistry.put(properties, FRAME_ENTER_PROPERTY, frameEnter);
            HostSlotRegistry.put(properties, FRAME_PROPERTY, frameBoundary);
            HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
            installedProperties = properties;
        }
        current = this;
    }

    @Override
    public synchronized void close() {
        if (!active.compareAndSet(true, false)) return;
        if (installedProperties != null) {
            synchronized (installedProperties) {
                installedProperties.remove(DEDUPE_PROPERTY, passEntry);
                installedProperties.remove(RECORD_PROPERTY, passExit);
                installedProperties.remove(RELEASE_PROPERTY, releaseConsult);
                installedProperties.remove(FRAME_ENTER_PROPERTY, frameEnter);
                installedProperties.remove(FRAME_PROPERTY, frameBoundary);
                installedProperties.remove(STATS_PROPERTY, statistics);
                installedProperties = null;
            }
        }
        onFrameBoundary();
        clearPendingPass();
        maskEntryPool.clear();
        clearScaleCache();
        resolvedRenderers.clear();
        renderDepth.remove();
        if (current == this) current = null;
    }

    /** {@return the currently installed bridge, or {@code null}} */
    public static ClipMaskDeduplicationBridge current() {
        return current;
    }

    /** {@return a point-in-time copy of counters} */
    public Map<String, Long> snapshot() {
        final Map<String, Long> map = new LinkedHashMap<>();
        map.put("active", active.get() ? 1L : 0L);
        map.put("frames", frames.sum());
        map.put("dedupeHits", dedupeHits.sum());
        map.put("dedupeMisses", dedupeMisses.sum());
        map.put("distinctMaskSets", distinctMaskSets.sum());
        map.put("heldPeak", heldPeak.get());
        map.put("cachedRenderers", (long) resolvedRenderers.size());
        map.put("failures", failures.sum());
        return Map.copyOf(map);
    }

    /**
     * Entry consult of the woven mask pass.
     *
     * @return {@code true} if a cached mask was applied and the mask pass should be skipped
     */
    private boolean onPassEntry(final Object renderSystem, final Object renderer) {
        clearPendingPass();
        if (!active.get() || renderSystem == null || renderer == null) return false;
        try {
            final ResolvedClip resolved = resolveRenderer(renderer);
            if (resolved == null || resolved.maskCount == 0) return false;
            final Object clipping = resolved.clipping();
            if (clipping == null) return false;

            final long frameKey = frameMaskKey(renderSystem, resolved.digest);
            final CachedMaskEntry cached = frameMask(frameKey, renderSystem, resolved.masks, resolved.maskCount);
            if (cached != null) {
                final Object curMaterial = getCurMaterial.invokeExact(renderer);
                if (curMaterial != null) {
                    applyMaterialSettings(curMaterial, clipping, cached);
                    renderSystemLease.set(renderSystem, cached.lease());
                    dedupeHits.increment();
                    return true;
                }
            } else {
                pendingRenderSystem = renderSystem;
                pendingRenderer = renderer;
                pendingResolved = resolved;
                pendingFrameKey = frameKey;
                pendingValid = true;
            }
            final ClipMaskScissorBridge scissorBridge = scissor;
            if (scissorBridge != null) {
                scissorBridge.beganPass(renderSystem, renderer, resolved.masks, resolved.maskCount);
            }
            return false;
        } catch (Throwable failure) {
            clearPendingPass();
            FatalErrors.rethrowIfFatal(failure);
            reportFailure("onPassEntry", failure);
            return false;
        }
    }

    /** Record consult on the mask pass' normal exit. */
    private void onPassExit(final Object renderSystem, final Object renderer) {
        final boolean matchedPending =
                pendingValid && pendingRenderSystem == renderSystem && pendingRenderer == renderer;
        final ResolvedClip pendingClip = matchedPending ? pendingResolved : null;
        final long pendingKey = matchedPending ? pendingFrameKey : 0L;
        clearPendingPass();

        final ClipMaskScissorBridge scissorBridge = scissor;
        if (scissorBridge != null) scissorBridge.endedPass();
        if (!active.get() || renderSystem == null || renderer == null) return;
        try {
            final Object lease = renderSystemLease.get(renderSystem);
            if (lease == null) return;
            final ResolvedClip resolved;
            final long frameKey;
            if (pendingClip != null) {
                resolved = pendingClip;
                if (resolved.maskCount == 0) return;
                frameKey = pendingKey;
            } else {
                resolved = resolveRenderer(renderer);
                if (resolved == null || resolved.maskCount == 0) return;
                frameKey = frameMaskKey(renderSystem, resolved.digest);
                if (frameMask(frameKey, renderSystem, resolved.masks, resolved.maskCount) != null) return;
            }
            if (heldLeases.size() >= MAX_HELD_LEASES) return;
            final Object renderTexture = getRenderTexture.invokeExact(lease);
            if (renderTexture == null) return;
            final int width = (int) getTextureWidth.invokeExact(renderTexture);
            final int height = (int) getTextureHeight.invokeExact(renderTexture);
            if (width <= 0 || height <= 0) return;
            final Object scale = resolveScaleVector(width, height);

            final CachedMaskEntry entry =
                    borrowMaskEntry(renderSystem, resolved.masks, resolved.maskCount, lease, renderTexture, scale);
            currentFrameMasks.put(frameKey, entry);
            if (heldLeases.add(lease)) {
                heldLeaseList.add(lease);
            }
            distinctMaskSets.increment();
            heldPeak.getAndUpdate(peak -> Math.max(peak, heldLeases.size()));
            dedupeMisses.increment();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
        }
    }

    /**
     * Consult in {@code endClipping}: if the lease is held in dedupe cache, suppresses
     * returning it to the pool mid-frame and only clears {@code renderSystem.f}.
     */
    private boolean onReleaseConsult(final Object renderSystem) {
        if (!active.get() || renderSystem == null) return false;
        try {
            final Object lease = renderSystemLease.get(renderSystem);
            if (lease != null && heldLeases.contains(lease)) {
                renderSystemLease.set(renderSystem, null);
                return true; // Suppress pool release!
            }
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return false;
        }
    }

    /**
     * Frame boundary: releases all held leases back to the pool and drops every per-frame cache.
     */
    private void onFrameEnter() {
        renderDepth.get()[0]++;
    }

    private void onFrameBoundaryExit() {
        final int[] depth = renderDepth.get();
        if (depth[0] > 0) {
            depth[0]--;
        }
        if (depth[0] == 0) {
            onFrameBoundary();
        }
    }

    private void onFrameBoundary() {
        final ClipMaskScissorBridge scissorBridge = scissor;
        try {
            for (int index = 0, count = heldLeaseList.size(); index < count; index++) {
                final Object lease = heldLeaseList.get(index);
                try {
                    poolRelease.invokeExact(poolInstance, lease);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    failures.increment();
                }
            }
        } finally {
            clearPendingPass();
            heldLeaseList.clear();
            heldLeases.clear();
            currentFrameMasks.clearAndRecycle(maskEntryPool, MAX_HELD_LEASES);
            for (int index = 0, count = touchedClips.size(); index < count; index++) {
                touchedClips.get(index).clearMasks();
            }
            touchedClips.clear();
            noClipThisFrame.clear();
            resolvedRenderers.expungeAll();
            frameGeneration++;
            frames.increment();
            if (scissorBridge != null) scissorBridge.endedFrame();
        }
    }

    private void clearPendingPass() {
        pendingRenderSystem = null;
        pendingRenderer = null;
        pendingResolved = null;
        pendingFrameKey = 0L;
        pendingValid = false;
    }

    private Object resolveScaleVector(final int width, final int height) throws Throwable {
        final long sizeKey = (((long) width) << 32) | (height & 0xFFFFFFFFL);
        for (int index = 0; index < scaleCacheSize; index++) {
            if (scaleKeys[index] == sizeKey) {
                return scaleValues[index];
            }
        }
        final Object scale = gVector2Constructor.invokeExact(1.0f / (float) width, 1.0f / (float) height);
        if (scaleCacheSize < MAX_CACHED_SCALES) {
            scaleKeys[scaleCacheSize] = sizeKey;
            scaleValues[scaleCacheSize] = scale;
            scaleCacheSize++;
        } else {
            scaleKeys[nextScaleEvictIndex] = sizeKey;
            scaleValues[nextScaleEvictIndex] = scale;
            nextScaleEvictIndex = (nextScaleEvictIndex + 1) % MAX_CACHED_SCALES;
        }
        return scale;
    }

    private void clearScaleCache() {
        if (scaleCacheSize > 0) {
            Arrays.fill(scaleValues, 0, scaleCacheSize, null);
            Arrays.fill(scaleKeys, 0, scaleCacheSize, 0L);
            scaleCacheSize = 0;
        }
        nextScaleEvictIndex = 0;
    }

    private CachedMaskEntry borrowMaskEntry(
            final Object renderSystem,
            final Object[] sourceMasks,
            final int maskCount,
            final Object lease,
            final Object renderTexture,
            final Object scale) {
        CachedMaskEntry entry = maskEntryPool.pollLast();
        if (entry == null) {
            entry = new CachedMaskEntry();
        }
        entry.populate(renderSystem, sourceMasks, maskCount, lease, renderTexture, scale);
        return entry;
    }

    /**
     * Resolves the renderer's clipping component via the cross-frame weak cache and refreshes its
     * mask digest.
     *
     * <p>Each cached entry validates {@code clippingRef.get() != null} and {@code !isRemove} once
     * per frame generation; if the clipping was collected or marked removed, this falls back to
     * {@link #findClipping(Object)} immediately to pick up a replaced component. Renderers without
     * a clipping component are memoized only for the current frame so newly added clipping
     * components take effect on the next frame. The mask list is re-read on every consult and
     * compared against the reused snapshot array without iterators.</p>
     */
    private ResolvedClip resolveRenderer(final Object renderer) throws Throwable {
        final long generation = frameGeneration;
        ResolvedClip resolved = resolvedRenderers.get(renderer);
        Object clipping;
        if (resolved == null) {
            if (noClipThisFrame.contains(renderer)) return null;
            clipping = findClipping(renderer);
            if (clipping == null) {
                recordNoClip(renderer);
                return null;
            }
            final boolean removed = (boolean) isRemove.invokeExact(clipping);
            if (resolvedRenderers.size() >= MAX_FRAME_RENDERERS) {
                resolvedRenderers.expungeAll();
                if (resolvedRenderers.size() >= MAX_FRAME_RENDERERS) {
                    resolvedRenderers.clear();
                }
            }
            resolved = new ResolvedClip(removed, generation);
            resolved.clippingRef = resolvedRenderers.put(renderer, clipping, resolved);
            if (removed) return null;
        } else if (resolved.lastValidatedFrame != generation) {
            clipping = resolved.clipping();
            if (clipping == null || (boolean) isRemove.invokeExact(clipping)) {
                final Object freshClipping = findClipping(renderer);
                if (freshClipping == null) {
                    resolvedRenderers.remove(renderer);
                    recordNoClip(renderer);
                    return null;
                }
                final boolean freshRemoved =
                        (freshClipping == clipping) || (boolean) isRemove.invokeExact(freshClipping);
                updateResolvedClipping(renderer, resolved, freshClipping, freshRemoved, generation);
                if (freshRemoved) {
                    resolved.clearMasks();
                    return null;
                }
                clipping = freshClipping;
            } else {
                resolved.remove = false;
                resolved.lastValidatedFrame = generation;
            }
        } else {
            if (resolved.remove) return null;
            clipping = resolved.clipping();
            if (clipping == null) {
                final Object freshClipping = findClipping(renderer);
                if (freshClipping == null) {
                    resolvedRenderers.remove(renderer);
                    recordNoClip(renderer);
                    return null;
                }
                final boolean freshRemoved = (boolean) isRemove.invokeExact(freshClipping);
                updateResolvedClipping(renderer, resolved, freshClipping, freshRemoved, generation);
                if (freshRemoved) {
                    resolved.clearMasks();
                    return null;
                }
                clipping = freshClipping;
            }
        }

        final Object masksValue = getValidMasks.invokeExact(clipping);
        final List<?> masks = masksValue instanceof List<?> list ? list : List.of();
        if (!masksMatch(masks, resolved.masks, resolved.maskCount)) {
            snapshotMasks(masks, resolved);
            if (resolved.maskCount > 0 && !resolved.touchedThisFrame) {
                resolved.touchedThisFrame = true;
                touchedClips.add(resolved);
            }
            resolved.digest = digestOf(masks);
        }
        return resolved;
    }

    private void updateResolvedClipping(
            final Object renderer,
            final ResolvedClip resolved,
            final Object clipping,
            final boolean remove,
            final long generation) {
        if (resolved.clipping() == clipping) {
            resolved.remove = remove;
            resolved.lastValidatedFrame = generation;
            return;
        }
        DualWeakIdentityMap.SecondaryRef ref = resolvedRenderers.updateSecondary(renderer, resolved, clipping);
        if (ref == null) {
            ref = resolvedRenderers.put(renderer, clipping, resolved);
        }
        resolved.clippingRef = ref;
        resolved.remove = remove;
        resolved.lastValidatedFrame = generation;
    }

    private void recordNoClip(final Object renderer) {
        if (noClipThisFrame.size() >= MAX_FRAME_RENDERERS) {
            noClipThisFrame.clear();
        }
        noClipThisFrame.add(renderer);
    }

    private static MethodHandle resolveComponentListHandle(
            final HostTableHandleBinder binder, final Class<?> componentsType) {
        if (componentsType == null) {
            return null;
        }
        try {
            return binder.optionalVirtual(
                    componentsType, "componentsGetList", MethodType.methodType(Object.class, Object.class));
        } catch (ReflectiveOperationException ignored) {
            // Test stubs may implement Iterable directly on the components container.
            return null;
        }
    }

    private Object findClipping(final Object renderer) throws Throwable {
        final Object entity = getEntity.invokeExact(renderer);
        if (entity == null) return null;
        final Object components = getComponents.invokeExact(entity);
        if (components == null) return null;
        final Object container = getComponentList != null ? getComponentList.invokeExact(components) : components;
        if (container instanceof List<?> list && container instanceof RandomAccess) {
            for (int index = 0, size = list.size(); index < size; index++) {
                final Object component = list.get(index);
                if (clippingType.isInstance(component)) return component;
            }
            return null;
        }
        if (container instanceof Iterable<?> iterable) {
            for (final Object component : iterable) {
                if (clippingType.isInstance(component)) return component;
            }
        }
        return null;
    }

    private void applyMaterialSettings(final Object curMaterial, final Object clipping, final CachedMaskEntry cached)
            throws Throwable {
        setTexture.invokeExact(curMaterial, "_ClippingMaskTex", cached.renderTexture());
        setTexture.invokeExact(curMaterial, "_MainTex", cached.renderTexture());
        setVector2.invokeExact(curMaterial, "clippingMaskOffset", zeroOffsetVector, (Object) null);
        setVector2.invokeExact(curMaterial, "clippingMaskScale", cached.scale(), (Object) null);
        setFloat.invokeExact(curMaterial, "clippingMaskMin", 0.0f, (Object) null);

        final boolean invert = (boolean) getInvert.invokeExact(clipping);
        setFloat.invokeExact(curMaterial, "invertClippingMask", invert ? 1.0f : 0.0f, (Object) null);
    }

    private void reportFailure(final String site, final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        failures.increment();
        if (failures.sum() == 1L) {
            System.err.println("[ClipMaskDedupe] Failure in " + site + ": " + failure);
            failure.printStackTrace(System.err);
        }
    }

    private CachedMaskEntry frameMask(
            final long digest, final Object renderSystem, final Object[] masks, final int maskCount) {
        return currentFrameMasks.get(digest, renderSystem, masks, maskCount);
    }

    static long frameMaskKey(final Object renderSystem, final long digest) {
        return HashMix64.fnv1a(digest, System.identityHashCode(renderSystem) * HashMix64.SPLITMIX_GAMMA);
    }

    private static boolean masksMatch(final List<?> masks, final Object[] snapshot, final int count) {
        if (masks.size() != count) return false;
        if (masks instanceof RandomAccess) {
            for (int index = 0; index < count; index++) {
                final Object item = masks.get(index);
                final Object cached = snapshot[index];
                if (item != cached && !Objects.equals(item, cached)) return false;
            }
            return true;
        }
        int index = 0;
        for (final Object item : masks) {
            final Object cached = snapshot[index++];
            if (item != cached && !Objects.equals(item, cached)) return false;
        }
        return true;
    }

    private static void snapshotMasks(final List<?> masks, final ResolvedClip resolved) {
        final int count = masks.size();
        if (count == 0) {
            if (resolved.maskCount > 0) {
                Arrays.fill(resolved.masks, 0, resolved.maskCount, null);
                resolved.maskCount = 0;
            }
            return;
        }
        if (resolved.masks.length < count) {
            resolved.masks = new Object[count];
        } else if (resolved.maskCount > count) {
            Arrays.fill(resolved.masks, count, resolved.maskCount, null);
        }
        if (masks instanceof RandomAccess) {
            for (int index = 0; index < count; index++) {
                resolved.masks[index] = masks.get(index);
            }
        } else {
            int index = 0;
            for (final Object item : masks) {
                resolved.masks[index++] = item;
            }
        }
        resolved.maskCount = count;
    }

    static long digestOf(final List<?> masks) {
        long digest = HashMix64.SPLITMIX_GAMMA;
        if (masks instanceof RandomAccess) {
            for (int index = 0, size = masks.size(); index < size; index++) {
                digest = HashMix64.fnv1a(digest, System.identityHashCode(masks.get(index)));
            }
        } else {
            for (final Object mask : masks) {
                digest = HashMix64.fnv1a(digest, System.identityHashCode(mask));
            }
        }
        return (digest * DIGEST_LENGTH_MULTIPLIER) + masks.size();
    }

    /**
     * Open-addressed {@code long -> Object} table for one frame's mask digests.
     *
     * <p>Every mask pass of a deduplicated model consults this table, so a
     * {@code HashMap<Long, ...>} would box a {@link Long} per lookup. Keys are probed linearly
     * and the table is sized for the frame's distinct mask sets.</p>
     */
    static final class DigestTable {

        private long[] keys;
        private CachedMaskEntry[] values;
        private boolean[] used;
        private int size;

        DigestTable(final int capacity) {
            final int table = Integer.highestOneBit(Math.max(4, capacity - 1)) * 2;
            keys = new long[table];
            values = new CachedMaskEntry[table];
            used = new boolean[table];
        }

        CachedMaskEntry get(final long digest, final Object renderSystem, final Object[] masks, final int maskCount) {
            final int mask = keys.length - 1;
            int slot = hash(digest) & mask;
            while (used[slot]) {
                final CachedMaskEntry entry = values[slot];
                if (keys[slot] == digest && entry.matches(renderSystem, masks, maskCount)) {
                    return entry;
                }
                slot = (slot + 1) & mask;
            }
            return null;
        }

        void put(final long digest, final CachedMaskEntry value) {
            if ((size + 1) * 2 > keys.length) grow();
            final int mask = keys.length - 1;
            int slot = hash(digest) & mask;
            while (used[slot]) {
                if (keys[slot] == digest
                        && values[slot].matches(value.renderSystem(), value.masks(), value.maskCount())) {
                    values[slot] = value;
                    return;
                }
                slot = (slot + 1) & mask;
            }
            used[slot] = true;
            keys[slot] = digest;
            values[slot] = value;
            size++;
        }

        void clear() {
            if (size == 0) return;
            Arrays.fill(used, false);
            Arrays.fill(values, null);
            size = 0;
        }

        void clearAndRecycle(final ArrayDeque<CachedMaskEntry> pool, final int maxPoolSize) {
            if (size == 0) return;
            for (int index = 0; index < used.length; index++) {
                if (!used[index]) continue;
                final CachedMaskEntry entry = values[index];
                used[index] = false;
                values[index] = null;
                if (entry != null) {
                    entry.reset();
                    if (pool != null && pool.size() < maxPoolSize) {
                        pool.addLast(entry);
                    }
                }
            }
            size = 0;
        }

        private void grow() {
            final long[] previousKeys = keys;
            final CachedMaskEntry[] previousValues = values;
            final boolean[] previousUsed = used;
            keys = new long[previousKeys.length * 2];
            values = new CachedMaskEntry[keys.length];
            used = new boolean[keys.length];
            size = 0;
            for (int index = 0; index < previousUsed.length; index++) {
                if (previousUsed[index]) put(previousKeys[index], previousValues[index]);
            }
        }

        private static int hash(final long digest) {
            return (int) (digest ^ (digest >>> 32)) * 0x9E3779B1;
        }
    }
}
