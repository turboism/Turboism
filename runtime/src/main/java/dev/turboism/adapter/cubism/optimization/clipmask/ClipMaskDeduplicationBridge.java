package dev.turboism.adapter.cubism.optimization.clipmask;

import dev.turboism.adapter.cubism.optimization.HashMix64;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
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

    public static final String ENABLE_PROPERTY = "turboism.optimization.clipMaskDeduplication";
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
    private final WeakResolvedRendererMap resolvedRenderers = new WeakResolvedRendererMap();
    private final ArrayList<ResolvedClip> touchedClips = new ArrayList<>(64);
    private final Set<Object> noClipThisFrame = Collections.newSetFromMap(new IdentityHashMap<>(64));
    private final Set<Object> heldLeases = Collections.newSetFromMap(new IdentityHashMap<>(64));
    private final ArrayList<Object> heldLeaseList = new ArrayList<>(16);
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
        WeakResolvedRendererMap.ClippingRef clippingRef;
        boolean remove;
        long lastValidatedFrame;
        boolean touchedThisFrame;
        Object[] masks;
        int maskCount;
        long digest;

        ResolvedClip(
                final WeakResolvedRendererMap.ClippingRef clippingRef,
                final boolean remove,
                final long frameGeneration) {
            this.clippingRef = clippingRef;
            this.remove = remove;
            this.lastValidatedFrame = frameGeneration;
            this.masks = EMPTY_MASKS;
            this.maskCount = 0;
            this.digest = 0L;
        }

        Object clipping() {
            final WeakResolvedRendererMap.ClippingRef ref = clippingRef;
            return ref == null ? null : ref.get();
        }

        boolean isClippingCleared() {
            final WeakResolvedRendererMap.ClippingRef ref = clippingRef;
            return ref == null || ref.get() == null;
        }

        void clearClippingRef() {
            final WeakResolvedRendererMap.ClippingRef ref = clippingRef;
            if (ref != null) {
                ref.clear();
                clippingRef = null;
            }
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

    record CachedMaskEntry(Object renderSystem, Object[] masks, Object lease, Object renderTexture, Object scale) {

        boolean matches(final Object expectedRenderSystem, final Object[] expectedMasks, final int maskCount) {
            if (renderSystem != expectedRenderSystem || masks.length != maskCount) {
                return false;
            }
            for (int index = 0; index < maskCount; index++) {
                if (masks[index] != expectedMasks[index]) {
                    return false;
                }
            }
            return true;
        }
    }

    public ClipMaskDeduplicationBridge(final ClassLoader loader, final String cubismVersion)
            throws ReflectiveOperationException {
        this.loader = Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        final HostHandleBinder binder = HostHandleBinder.forVersion("clip-mask-deduplication", cubismVersion, loader);
        final HostHandleBinder loaderBinder = HostHandleBinder.forLoader("clip-mask-deduplication", loader);
        final MethodType objectUnary = MethodType.methodType(Object.class, Object.class);
        final MethodType booleanUnary = MethodType.methodType(boolean.class, Object.class);
        final MethodType intUnary = MethodType.methodType(int.class, Object.class);

        renderSystemLease = binder.field("renderSystemLease");

        clippingType = binder.loadClass("clipping");
        getValidMasks = bindOrReflect(binder, clippingType, "clippingValidMasks", "getClippingVaildMasks", objectUnary);
        isRemove = bindOrReflect(binder, clippingType, "clippingIsRemove", "isRemove", booleanUnary);
        getInvert = bindOrReflect(binder, clippingType, "clippingGetInvert", "getInvert", booleanUnary);

        final Class<?> rendererClass = binder.loadClass("renderer");
        getEntity = bindOrReflect(binder, rendererClass, "rendererGetEntity", "getEntity", objectUnary);
        getCurMaterial = bindOrReflect(binder, rendererClass, "rendererGetCurMaterial", "getCurMaterial", objectUnary);

        final Class<?> entityClass = binder.loadClass("entity");
        final MethodHandle boundComponents = binder.optionalVirtual(entityClass, "entityGetComponents", objectUnary);
        final Class<?> componentsType;
        if (boundComponents != null) {
            getComponents = boundComponents;
            componentsType = binder.optionalClass("components");
        } else {
            final Method componentsMethod = findComponentsGetter(entityClass);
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
        getRenderTexture = bindOrReflect(binder, leaseClass, "leaseGetRenderTexture", "getRenderTexture", objectUnary);

        final Class<?> textureClass = binder.loadClass("renderTexture");
        getTextureWidth = bindOrReflect(binder, textureClass, "textureGetWidth", "getWidth", intUnary);
        getTextureHeight = bindOrReflect(binder, textureClass, "textureGetHeight", "getHeight", intUnary);

        try {
            poolInstance = binder.field("poolInstance").get(null);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException("mask lease pool unavailable", failure);
        }
        final Class<?> poolClass = binder.loadClass("pool");
        final MethodHandle boundPoolRelease =
                binder.optionalVirtual("poolRelease", MethodType.methodType(void.class, Object.class, Object.class));
        poolRelease = boundPoolRelease != null
                ? boundPoolRelease
                : HostHandles.virtual(
                        ReflectAccess.publicMethod(poolClass, "release", leaseClass),
                        MethodType.methodType(void.class, Object.class, Object.class));
    }

    private static MethodHandle bindOrReflect(
            final HostHandleBinder binder,
            final Class<?> owner,
            final String bindingId,
            final String fallbackName,
            final MethodType shape)
            throws ReflectiveOperationException {
        final MethodHandle bound = binder.optionalVirtual(owner, bindingId, shape);
        if (bound != null) {
            return bound;
        }
        return HostHandles.virtual(ReflectAccess.publicMethod(owner, fallbackName), shape);
    }

    private static Method findComponentsGetter(final Class<?> entityClass) throws NoSuchMethodException {
        for (final Method method : entityClass.getMethods()) {
            if (method.getName().equals("getComponents")
                    && method.getParameterCount() == 0
                    && !method.getReturnType().equals(List.class)) {
                return method;
            }
        }
        throw new NoSuchMethodException("getComponents returning non-List Components on GEntity");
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
            final HostHandleBinder binder,
            final HostHandleBinder loaderBinder,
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
        if (!active.get() || renderSystem == null || renderer == null) return false;
        try {
            final ResolvedClip resolved = resolveRenderer(renderer);
            if (resolved == null || resolved.maskCount == 0) return false;
            final Object clipping = resolved.clipping();
            if (clipping == null) return false;

            final CachedMaskEntry cached = frameMask(
                    frameMaskKey(renderSystem, resolved.digest), renderSystem, resolved.masks, resolved.maskCount);
            if (cached != null) {
                final Object curMaterial = getCurMaterial.invokeExact(renderer);
                if (curMaterial != null) {
                    applyMaterialSettings(curMaterial, clipping, cached);
                    renderSystemLease.set(renderSystem, cached.lease());
                    dedupeHits.increment();
                    return true;
                }
            }
            final ClipMaskScissorBridge scissorBridge = scissor;
            if (scissorBridge != null) {
                scissorBridge.beganPass(renderSystem, renderer, resolved.masks, resolved.maskCount);
            }
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            reportFailure("onPassEntry", failure);
            return false;
        }
    }

    /** Record consult on the mask pass' normal exit. */
    private void onPassExit(final Object renderSystem, final Object renderer) {
        final ClipMaskScissorBridge scissorBridge = scissor;
        if (scissorBridge != null) scissorBridge.endedPass();
        if (!active.get() || renderSystem == null || renderer == null) return;
        try {
            final Object lease = renderSystemLease.get(renderSystem);
            if (lease == null) return;
            final ResolvedClip resolved = resolveRenderer(renderer);
            if (resolved == null || resolved.maskCount == 0) return;
            final long frameKey = frameMaskKey(renderSystem, resolved.digest);
            if (frameMask(frameKey, renderSystem, resolved.masks, resolved.maskCount) != null) return;
            if (heldLeases.size() >= MAX_HELD_LEASES) return;
            final Object renderTexture = getRenderTexture.invokeExact(lease);
            if (renderTexture == null) return;
            final int width = (int) getTextureWidth.invokeExact(renderTexture);
            final int height = (int) getTextureHeight.invokeExact(renderTexture);
            if (width <= 0 || height <= 0) return;
            final Object scale = gVector2Constructor.invokeExact(1.0f / (float) width, 1.0f / (float) height);

            final Object[] maskSnapshot = Arrays.copyOf(resolved.masks, resolved.maskCount);
            currentFrameMasks.put(
                    frameKey, new CachedMaskEntry(renderSystem, maskSnapshot, lease, renderTexture, scale));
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
            heldLeaseList.clear();
            heldLeases.clear();
            currentFrameMasks.clear();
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
            resolved = resolvedRenderers.put(renderer, clipping, removed, generation);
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
                resolvedRenderers.updateClipping(renderer, resolved, freshClipping, freshRemoved, generation);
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
                resolvedRenderers.updateClipping(renderer, resolved, freshClipping, freshRemoved, generation);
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

    private void recordNoClip(final Object renderer) {
        if (noClipThisFrame.size() >= MAX_FRAME_RENDERERS) {
            noClipThisFrame.clear();
        }
        noClipThisFrame.add(renderer);
    }

    private static MethodHandle resolveComponentListHandle(
            final HostHandleBinder binder, final Class<?> componentsType) {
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
                        && values[slot].matches(value.renderSystem(), value.masks(), value.masks().length)) {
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

    /**
     * Bounded identity-keyed weak map from host {@code AGRenderer} to {@link ResolvedClip}.
     *
     * <p>Lookups use {@link System#identityHashCode(Object)} and {@code ==} so host
     * {@code equals}/{@code hashCode} are never invoked. Both renderer keys and {@code GClipping}
     * values are weakly referenced and expunged synchronously on render-thread frame boundaries
     * and {@code close()} without timers or polling; {@link #size()} is safe for off-thread
     * diagnostic snapshots.</p>
     */
    private static final class WeakResolvedRendererMap {
        private static final int INITIAL_TABLE_SIZE = 64;
        private static final int MAX_TABLE_SIZE = 8192;

        private Entry[] table = new Entry[INITIAL_TABLE_SIZE];
        private final ReferenceQueue<Object> keyQueue = new ReferenceQueue<>();
        private final ReferenceQueue<Object> clippingQueue = new ReferenceQueue<>();
        private volatile int size;

        int size() {
            return size;
        }

        ResolvedClip get(final Object renderer) {
            if (renderer == null) return null;
            final int hash = System.identityHashCode(renderer);
            final int index = bucketIndex(hash, table.length);
            Entry prev = null;
            Entry cur = table[index];
            while (cur != null) {
                final Entry next = cur.next;
                final Object key = cur.get();
                if (key == null || cur.value == null) {
                    unlinkNode(index, prev, cur, next);
                } else if (cur.hash == hash && key == renderer) {
                    return cur.value;
                } else {
                    prev = cur;
                }
                cur = next;
            }
            return null;
        }

        ResolvedClip put(
                final Object renderer, final Object clipping, final boolean remove, final long frameGeneration) {
            if ((size + 1) * 2 > table.length && table.length < MAX_TABLE_SIZE) {
                grow();
            }
            final int hash = System.identityHashCode(renderer);
            final int index = bucketIndex(hash, table.length);
            Entry prev = null;
            Entry cur = table[index];
            while (cur != null) {
                final Entry next = cur.next;
                final Object key = cur.get();
                if (key == null || cur.value == null) {
                    unlinkNode(index, prev, cur, next);
                } else if (cur.hash == hash && key == renderer) {
                    cur.value.clearClippingRef();
                    cur.value.clippingRef = new ClippingRef(clipping, clippingQueue, cur, cur.value);
                    cur.value.remove = remove;
                    cur.value.lastValidatedFrame = frameGeneration;
                    return cur.value;
                } else {
                    prev = cur;
                }
                cur = next;
            }
            final Entry entry = new Entry(renderer, hash, keyQueue, table[index]);
            final ResolvedClip value = new ResolvedClip(null, remove, frameGeneration);
            value.clippingRef = new ClippingRef(clipping, clippingQueue, entry, value);
            entry.value = value;
            table[index] = entry;
            size = size + 1;
            return value;
        }

        void updateClipping(
                final Object renderer,
                final ResolvedClip resolved,
                final Object clipping,
                final boolean remove,
                final long frameGeneration) {
            if (resolved.clipping() == clipping) {
                resolved.remove = remove;
                resolved.lastValidatedFrame = frameGeneration;
                return;
            }
            final int hash = System.identityHashCode(renderer);
            final int index = bucketIndex(hash, table.length);
            Entry cur = table[index];
            while (cur != null) {
                if (cur.value == resolved && cur.get() == renderer) {
                    resolved.clearClippingRef();
                    resolved.clippingRef = new ClippingRef(clipping, clippingQueue, cur, resolved);
                    resolved.remove = remove;
                    resolved.lastValidatedFrame = frameGeneration;
                    return;
                }
                cur = cur.next;
            }
            put(renderer, clipping, remove, frameGeneration);
        }

        void remove(final Object renderer) {
            if (renderer == null) return;
            final int hash = System.identityHashCode(renderer);
            final int index = bucketIndex(hash, table.length);
            Entry prev = null;
            Entry cur = table[index];
            while (cur != null) {
                final Entry next = cur.next;
                final Object key = cur.get();
                if (key == null || cur.value == null) {
                    unlinkNode(index, prev, cur, next);
                } else if (cur.hash == hash && key == renderer) {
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
            while ((ref = clippingQueue.poll()) != null) {
                if (ref instanceof ClippingRef clippingRef
                        && clippingRef.entry.value == clippingRef.owner
                        && clippingRef.owner.clippingRef == clippingRef) {
                    unlinkEntry(clippingRef.entry);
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
                    if (cur.get() == null || cur.value == null || cur.value.isClippingCleared()) {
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
                    if (cur.value != null) {
                        cur.value.clearMasks();
                        cur.value.clearClippingRef();
                    }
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
            while (clippingQueue.poll() != null) {
                // Drain stale clipping references after clearing the table.
            }
        }

        private void grow() {
            final Entry[] previous = table;
            final Entry[] nextTable = new Entry[previous.length * 2];
            int liveCount = 0;
            for (int index = 0; index < previous.length; index++) {
                Entry cur = previous[index];
                previous[index] = null;
                while (cur != null) {
                    final Entry next = cur.next;
                    if (cur.get() == null || cur.value == null || cur.value.isClippingCleared()) {
                        if (cur.value != null) {
                            cur.value.clearMasks();
                            cur.value.clearClippingRef();
                        }
                        cur.value = null;
                        cur.next = null;
                        cur.clear();
                    } else {
                        final int bucket = bucketIndex(cur.hash, nextTable.length);
                        cur.next = nextTable[bucket];
                        nextTable[bucket] = cur;
                        liveCount++;
                    }
                    cur = next;
                }
            }
            table = nextTable;
            size = liveCount;
        }

        private void unlinkEntry(final Entry target) {
            final int index = bucketIndex(target.hash, table.length);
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
            if (cur.value != null) {
                cur.value.clearMasks();
                cur.value.clearClippingRef();
            }
            cur.value = null;
            cur.next = null;
            cur.clear();
            size = size - 1;
        }

        private static int bucketIndex(final int identityHash, final int tableLength) {
            return (identityHash ^ (identityHash >>> 16)) & (tableLength - 1);
        }

        private static final class Entry extends WeakReference<Object> {
            final int hash;
            ResolvedClip value;
            Entry next;

            Entry(final Object key, final int hash, final ReferenceQueue<Object> queue, final Entry next) {
                super(key, queue);
                this.hash = hash;
                this.next = next;
            }
        }

        private static final class ClippingRef extends WeakReference<Object> {
            final Entry entry;
            final ResolvedClip owner;

            ClippingRef(
                    final Object clipping,
                    final ReferenceQueue<Object> queue,
                    final Entry entry,
                    final ResolvedClip owner) {
                super(clipping, queue);
                this.entry = entry;
                this.owner = owner;
            }
        }
    }
}
