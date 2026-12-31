package dev.turboism.adapter.cubism.optimization.baking;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Loader-neutral runtime bridge for animation baking acceleration.
 *
 * <p>Publishes JDK functional-interface callbacks into {@link System#getProperties()} so woven
 * Cubism host classes never reference Turboism types directly. Coordinates four baking
 * responsibilities while staying completely isolated from modeling-mode edit bridges:</p>
 * <ul>
 *   <li>Re-entrant baking session lifecycle tracking across Physics-to-Animation, Motion Sync,
 *       and scene baking entry points with fail-closed {@code try/finally} teardown.</li>
 *   <li>Timeline, Graph Editor, and viewport repaint suppression during active bake sessions with
 *       a single coalesced post-bake refresh on completion, cancellation, or error.</li>
 *   <li>Dirty-parameter propagation across consecutive bake frames using exact IEEE-754 bit
 *       equality, falling back to full evaluation whenever structural or form-animation state
 *       changes.</li>
 *   <li>Bake-scoped caching of invariant parameter-to-track and curve-builder lookups to eliminate
 *       repeated linear scans across frames.</li>
 * </ul>
 */
public final class AnimationBakingBridge {

    /** Runtime enable toggle property; {@code "false"} disables acceleration at runtime. */
    public static final String ENABLE_PROPERTY = AnimationBakingTarget.ENABLE_PROPERTY;

    /** Validation override property isolating this optimization in harnesses and tests. */
    public static final String VALIDATION_PROPERTY = AnimationBakingTarget.VALIDATION_PROPERTY;

    /** Property published with {@code "true"} while the bridge slots are active. */
    public static final String ACTIVE_PROPERTY = "turboism.animationBaking.active";

    /** Slot key for entering a baking session: {@code Function<Object, Object>}. */
    public static final String SLOT_ENTER_SESSION = "turboism.animationBaking.slot.enterSession";

    /** Slot key for exiting a baking session: {@code Consumer<Object>}. */
    public static final String SLOT_EXIT_SESSION = "turboism.animationBaking.slot.exitSession";

    /** Slot key for UI repaint suppression: {@code Predicate<Object>}. */
    public static final String SLOT_SUPPRESS_REPAINT = "turboism.animationBaking.slot.suppressRepaint";

    /** Slot key for recording form-animation or structural invalidation: {@code Consumer<Object>}. */
    public static final String SLOT_INVALIDATE_STRUCTURE = "turboism.animationBaking.slot.invalidateStructure";

    /** Slot key for checking whether an animation baking session is active: {@code BooleanSupplier}. */
    public static final String SLOT_IS_BAKING_ACTIVE = "turboism.animationBaking.slot.isBakingActive";

    /** Slot key for double-precision dirty-parameter diffing: {@code MethodHandle (Object, double[], long, boolean)int[]}. */
    public static final String SLOT_COMPUTE_DIRTY_PARAMETERS = "turboism.animationBaking.slot.computeDirtyParameters";

    /** Slot key for float-precision dirty-parameter diffing: {@code MethodHandle (Object, float[], long, boolean)int[]}. */
    public static final String SLOT_COMPUTE_DIRTY_FLOAT_PARAMETERS =
            "turboism.animationBaking.slot.computeDirtyFloatParameters";

    /** Slot key for bake-scoped parameter-track resolution: {@code MethodHandle (Object, Object, Supplier)Object}. */
    public static final String SLOT_RESOLVE_PARAMETER_TRACK = "turboism.animationBaking.slot.resolveParameterTrack";

    /** Slot key for bake-scoped curve-builder resolution: {@code MethodHandle (Object, Object, Supplier)Object}. */
    public static final String SLOT_RESOLVE_CURVE_BUILDER = "turboism.animationBaking.slot.resolveCurveBuilder";

    /** Slot key for zero-allocation parameter-track cache lookup: {@code MethodHandle (Object, Object, Object)Object}. */
    public static final String SLOT_LOOKUP_PARAMETER_TRACK = "turboism.animationBaking.slot.lookupParameterTrack";

    /** Slot key for storing a parameter-track cache entry: {@code MethodHandle (Object, Object, Object)void}. */
    public static final String SLOT_CACHE_PARAMETER_TRACK = "turboism.animationBaking.slot.cacheParameterTrack";

    /** Slot key for zero-allocation curve-builder cache lookup: {@code MethodHandle (Object, Object, Object)Object}. */
    public static final String SLOT_LOOKUP_CURVE_BUILDER = "turboism.animationBaking.slot.lookupCurveBuilder";

    /** Slot key for storing a curve-builder cache entry: {@code MethodHandle (Object, Object, Object)void}. */
    public static final String SLOT_CACHE_CURVE_BUILDER = "turboism.animationBaking.slot.cacheCurveBuilder";

    /** Classification of an active animation baking session. */
    public enum BakeKind {
        /** Physics to animation. */
        PHYSICS_TO_ANIMATION,
        /** Motion sync. */
        MOTION_SYNC,
        /** Scene bake. */
        SCENE_BAKE
    }

    /** Opaque token returned by {@link #enterBakeSession(Object, BakeKind)} and passed to {@link #exitBakeSession}. */
    public static final class SessionToken {
        private final long id;
        private final BakeKind kind;
        private final Object context;
        private final boolean active;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private SessionToken(final long id, final BakeKind kind, final Object context, final boolean active) {
            this.id = id;
            this.kind = kind;
            this.context = context;
            this.active = active;
        }

        /**
         * Unique monotonic identifier of this session entry.
         *
         * @return the id
         */
        public long id() {
            return id;
        }

        /**
         * Kind of baking entry point that opened this session.
         *
         * @return the kind
         */
        public BakeKind kind() {
            return kind;
        }

        /**
         * Host context object associated with this session, if any.
         *
         * @return the context
         */
        public Object context() {
            return context;
        }

        boolean markClosed() {
            return closed.compareAndSet(false, true);
        }
    }

    private static final int[] EMPTY_INT_ARRAY = new int[0];
    private static final Object NULL_VALUE_SENTINEL = new Object();

    private static final AtomicBoolean PUBLISHED = new AtomicBoolean(false);
    private static final AtomicBoolean RUNTIME_ENABLED = new AtomicBoolean(true);
    private static final AtomicInteger ACTIVE_DEPTH = new AtomicInteger(0);
    private static final AtomicLong SESSION_SEQUENCE = new AtomicLong(0L);

    private static final LongAdder SESSIONS_ENTERED = new LongAdder();
    private static final LongAdder SESSIONS_EXITED = new LongAdder();
    private static final LongAdder REPAINTS_SUPPRESSED = new LongAdder();
    private static final LongAdder REPAINTS_FLUSHED = new LongAdder();
    private static final LongAdder FRAMES_EVALUATED = new LongAdder();
    private static final LongAdder DIRTY_FAST_PATHS = new LongAdder();
    private static final LongAdder FULL_FALLBACKS = new LongAdder();
    private static final LongAdder TRACK_CACHE_HITS = new LongAdder();
    private static final LongAdder TRACK_CACHE_MISSES = new LongAdder();
    private static final LongAdder CURVE_CACHE_HITS = new LongAdder();
    private static final LongAdder CURVE_CACHE_MISSES = new LongAdder();
    private static final LongAdder BRIDGE_FAILURES = new LongAdder();

    /**
     * Serializes low-frequency session lifecycle transitions ({@link #enterBakeSession},
     * {@link #exitBakeSession}, {@link #setEnabled}, {@link #refreshFlags}, {@link #publish},
     * {@link #unpublish}, and {@link #resetForTesting}). Never acquired on any baking hot path.
     */
    private static final Object LIFECYCLE_LOCK = new Object();

    private static volatile boolean effectiveEnabled = isEnabled();
    private static volatile boolean bakingActive;
    private static volatile BakeSessionState activeSession;

    private static final Object MISSING_REPAINT_METHOD = new Object();
    private static final ReflectCaches.PerClassCache<Object> REPAINT_METHOD_CACHE =
            ReflectCaches.perClass(AnimationBakingBridge::resolveRepaintMethod);

    private static final MethodHandle MH_COMPUTE_DIRTY_PARAMETERS = bindStatic(
            "computeDirtyParameters",
            MethodType.methodType(int[].class, Object.class, double[].class, long.class, boolean.class));
    private static final MethodHandle MH_COMPUTE_DIRTY_FLOAT_PARAMETERS = bindStatic(
            "computeDirtyFloatParameters",
            MethodType.methodType(int[].class, Object.class, float[].class, long.class, boolean.class));
    private static final MethodHandle MH_RESOLVE_PARAMETER_TRACK = bindStatic(
            "resolveParameterTrack", MethodType.methodType(Object.class, Object.class, Object.class, Supplier.class));
    private static final MethodHandle MH_RESOLVE_CURVE_BUILDER = bindStatic(
            "resolveCurveBuilder", MethodType.methodType(Object.class, Object.class, Object.class, Supplier.class));
    private static final MethodHandle MH_LOOKUP_PARAMETER_TRACK = bindStatic(
            "lookupParameterTrack", MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
    private static final MethodHandle MH_CACHE_PARAMETER_TRACK = bindStatic(
            "cacheParameterTrack", MethodType.methodType(void.class, Object.class, Object.class, Object.class));
    private static final MethodHandle MH_LOOKUP_CURVE_BUILDER = bindStatic(
            "lookupCurveBuilder", MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
    private static final MethodHandle MH_CACHE_CURVE_BUILDER = bindStatic(
            "cacheCurveBuilder", MethodType.methodType(void.class, Object.class, Object.class, Object.class));

    private static volatile Predicate<Object> postBakeFlushHandler = AnimationBakingBridge::invokeRepaintSafely;

    private AnimationBakingBridge() {}

    private static MethodHandle bindStatic(final String name, final MethodType type) {
        try {
            return HostSlotRegistry.bindBridgeStatic(AnimationBakingBridge.class, name, type);
        } catch (final ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /**
     * Publishes all loader-neutral bridge slots into {@link System#getProperties()}.
     *
     * @param enabledByDefault initial runtime enable state
     */
    public static void publish(final boolean enabledByDefault) {
        synchronized (LIFECYCLE_LOCK) {
            RUNTIME_ENABLED.set(enabledByDefault);
            refreshFlagsLocked();
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        HostSlotRegistry.put(
                properties, SLOT_ENTER_SESSION, (Function<Object, Object>) AnimationBakingBridge::enterFromSlot);
        HostSlotRegistry.put(properties, SLOT_EXIT_SESSION, (Consumer<Object>) AnimationBakingBridge::exitBakeSession);
        HostSlotRegistry.put(
                properties, SLOT_SUPPRESS_REPAINT, (Predicate<Object>) AnimationBakingBridge::shouldSuppressRepaint);
        HostSlotRegistry.put(
                properties, SLOT_INVALIDATE_STRUCTURE, (Consumer<Object>) AnimationBakingBridge::invalidateFromSlot);
        HostSlotRegistry.put(
                properties, SLOT_IS_BAKING_ACTIVE, (BooleanSupplier) AnimationBakingBridge::isBakingActive);
        HostSlotRegistry.put(properties, SLOT_COMPUTE_DIRTY_PARAMETERS, MH_COMPUTE_DIRTY_PARAMETERS);
        HostSlotRegistry.put(properties, SLOT_COMPUTE_DIRTY_FLOAT_PARAMETERS, MH_COMPUTE_DIRTY_FLOAT_PARAMETERS);
        HostSlotRegistry.put(properties, SLOT_RESOLVE_PARAMETER_TRACK, MH_RESOLVE_PARAMETER_TRACK);
        HostSlotRegistry.put(properties, SLOT_RESOLVE_CURVE_BUILDER, MH_RESOLVE_CURVE_BUILDER);
        HostSlotRegistry.put(properties, SLOT_LOOKUP_PARAMETER_TRACK, MH_LOOKUP_PARAMETER_TRACK);
        HostSlotRegistry.put(properties, SLOT_CACHE_PARAMETER_TRACK, MH_CACHE_PARAMETER_TRACK);
        HostSlotRegistry.put(properties, SLOT_LOOKUP_CURVE_BUILDER, MH_LOOKUP_CURVE_BUILDER);
        HostSlotRegistry.put(properties, SLOT_CACHE_CURVE_BUILDER, MH_CACHE_CURVE_BUILDER);
        HostSlotRegistry.put(properties, ACTIVE_PROPERTY, Boolean.TRUE.toString());
        PUBLISHED.set(true);
    }

    /** Withdraws all published bridge slots and releases any retained bake-session state. */
    public static void unpublish() {
        PUBLISHED.set(false);
        final Properties properties = HostSlotRegistry.backingProperties();
        HostSlotRegistry.remove(properties, SLOT_ENTER_SESSION);
        HostSlotRegistry.remove(properties, SLOT_EXIT_SESSION);
        HostSlotRegistry.remove(properties, SLOT_SUPPRESS_REPAINT);
        HostSlotRegistry.remove(properties, SLOT_INVALIDATE_STRUCTURE);
        HostSlotRegistry.remove(properties, SLOT_IS_BAKING_ACTIVE);
        HostSlotRegistry.remove(properties, SLOT_COMPUTE_DIRTY_PARAMETERS);
        HostSlotRegistry.remove(properties, SLOT_COMPUTE_DIRTY_FLOAT_PARAMETERS);
        HostSlotRegistry.remove(properties, SLOT_RESOLVE_PARAMETER_TRACK);
        HostSlotRegistry.remove(properties, SLOT_RESOLVE_CURVE_BUILDER);
        HostSlotRegistry.remove(properties, SLOT_LOOKUP_PARAMETER_TRACK);
        HostSlotRegistry.remove(properties, SLOT_CACHE_PARAMETER_TRACK);
        HostSlotRegistry.remove(properties, SLOT_LOOKUP_CURVE_BUILDER);
        HostSlotRegistry.remove(properties, SLOT_CACHE_CURVE_BUILDER);
        HostSlotRegistry.remove(properties, ACTIVE_PROPERTY);
        final BakeSessionState detached;
        synchronized (LIFECYCLE_LOCK) {
            ACTIVE_DEPTH.set(0);
            bakingActive = false;
            detached = activeSession;
            activeSession = null;
            effectiveEnabled = isEnabled();
        }
        releaseSessionState(detached, false);
    }

    /**
     * Returns whether the bridge slots are currently published.
     *
     * @return {@code true} if is published
     */
    public static boolean isPublished() {
        return PUBLISHED.get();
    }

    /**
     * Returns whether animation baking acceleration is currently enabled at runtime.
     *
     * <p>Honors explicit {@link #VALIDATION_PROPERTY} overrides first, then
     * {@link #ENABLE_PROPERTY}, and finally the programmatic runtime toggle.</p>
     *
     * @return {@code true} if is enabled
     */
    public static boolean isEnabled() {
        final String validation = System.getProperty(VALIDATION_PROPERTY);
        if (validation != null && !validation.isBlank()) {
            return Boolean.parseBoolean(validation.trim());
        }
        final String override = System.getProperty(ENABLE_PROPERTY);
        if (override != null && !override.isBlank()) {
            return Boolean.parseBoolean(override.trim());
        }
        return RUNTIME_ENABLED.get();
    }

    /**
     * Refreshes the cached effective enable flag and session active flag from
     * {@link #VALIDATION_PROPERTY}, {@link #ENABLE_PROPERTY}, and the programmatic runtime toggle.
     *
     * <p>Invoke after mutating system properties dynamically so an already-active bake session
     * observes the updated override without polling on the hot path.</p>
     */
    public static void refreshFlags() {
        synchronized (LIFECYCLE_LOCK) {
            refreshFlagsLocked();
        }
    }

    /**
     * Updates the in-process runtime enable toggle.
     *
     * @param enabled {@code true} to enable baking acceleration, {@code false} to bypass it
     */
    public static void setEnabled(final boolean enabled) {
        synchronized (LIFECYCLE_LOCK) {
            RUNTIME_ENABLED.set(enabled);
            refreshFlagsLocked();
        }
    }

    /**
     * Returns whether at least one baking session is currently active.
     *
     * @return {@code true} if is baking active
     */
    public static boolean isBakingActive() {
        return bakingActive;
    }

    /**
     * Returns the current re-entrant baking session nesting depth.
     *
     * @return the active session depth
     */
    public static int activeSessionDepth() {
        return ACTIVE_DEPTH.get();
    }

    /**
     * Enters a baking session. Every call MUST be paired with {@link #exitBakeSession(Object)} in
     * a {@code finally} block so cancellation and exceptions always restore UI and cache state.
     *
     * @param context host scene, controller, or command context (may be {@code null})
     * @param kind baking workflow kind
     * @return session token to pass to {@link #exitBakeSession(Object)}
     */
    public static SessionToken enterBakeSession(final Object context, final BakeKind kind) {
        Objects.requireNonNull(kind, "kind");
        synchronized (LIFECYCLE_LOCK) {
            effectiveEnabled = isEnabled();
            if (!effectiveEnabled) {
                bakingActive = false;
                return new SessionToken(SESSION_SEQUENCE.incrementAndGet(), kind, context, false);
            }
            final SessionToken token = new SessionToken(SESSION_SEQUENCE.incrementAndGet(), kind, context, true);
            final int depth = ACTIVE_DEPTH.incrementAndGet();
            if (depth == 1 || activeSession == null) {
                activeSession = new BakeSessionState();
            }
            bakingActive = true;
            SESSIONS_ENTERED.increment();
            return token;
        }
    }

    /**
     * Exits a previously entered baking session. When the outermost session exits, flushes one
     * coalesced repaint to every suppressed UI component and releases all bake-scoped caches.
     *
     * @param tokenObject token returned by {@link #enterBakeSession(Object, BakeKind)}
     */
    public static void exitBakeSession(final Object tokenObject) {
        if (!(tokenObject instanceof SessionToken token)) {
            return;
        }
        if (!token.active || !token.markClosed()) {
            return;
        }
        final BakeSessionState detached;
        synchronized (LIFECYCLE_LOCK) {
            SESSIONS_EXITED.increment();
            final int remaining = ACTIVE_DEPTH.updateAndGet(depth -> depth > 0 ? depth - 1 : 0);
            if (remaining == 0) {
                bakingActive = false;
                detached = activeSession;
                activeSession = null;
            } else {
                detached = null;
            }
        }
        if (detached != null) {
            releaseSessionState(detached, true);
        }
    }

    /**
     * Returns {@code true} when repaint work for {@code component} should be suppressed because a
     * baking session is active. Records {@code component} for a single post-bake flush on exit.
     *
     * @param component timeline, Graph Editor, or viewport component (may be {@code null})
     * @return {@code true} to suppress intermediate repaint, {@code false} to paint normally
     */
    public static boolean shouldSuppressRepaint(final Object component) {
        try {
            final BakeSessionState session = currentActiveSession();
            if (session == null) {
                return false;
            }
            if (component != null) {
                session.suppressedComponents.add(new IdentityKey(component));
            }
            REPAINTS_SUPPRESSED.increment();
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
            return false;
        }
    }

    /**
     * Evaluates which parameter indices changed since the previous bake frame for {@code modelKey}.
     *
     * <p>Uses exact IEEE-754 bit comparison ({@link Double#doubleToRawLongBits(double)}) so
     * {@code -0.0} vs {@code +0.0} and {@code NaN} transitions are preserved identically. Returns
     * {@code null} when full evaluation is required (not in an active bake session, first frame,
     * parameter count changed, structural revision changed, or form animation is active).</p>
     *
     * @param modelKey identity key for the model or track instance
     * @param parameterValues current frame parameter values in canonical order
     * @param structuralVersion monotonic structural/topology revision counter
     * @param formAnimationActive {@code true} when form-animation state is active on this frame
     * @return dirty parameter indices (possibly empty if no parameter changed), or {@code null} to
     *         require full evaluation
     */
    public static int[] computeDirtyParameters(
            final Object modelKey,
            final double[] parameterValues,
            final long structuralVersion,
            final boolean formAnimationActive) {
        try {
            FRAMES_EVALUATED.increment();
            final BakeSessionState session = currentActiveSession();
            if (session == null || modelKey == null || parameterValues == null) {
                FULL_FALLBACKS.increment();
                return null;
            }
            final IdentityKey key = new IdentityKey(modelKey);
            BakeFrameState state = session.frameStates.get(key);
            if (state == null) {
                state = session.frameStates.computeIfAbsent(key, ignored -> new BakeFrameState());
            }
            synchronized (state) {
                if (formAnimationActive || state.needsFullEvaluation(parameterValues.length, structuralVersion)) {
                    state.recordFull(parameterValues, structuralVersion);
                    FULL_FALLBACKS.increment();
                    return null;
                }
                final int[] dirty = state.diffAndRecord(parameterValues);
                DIRTY_FAST_PATHS.increment();
                return dirty;
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
            FULL_FALLBACKS.increment();
            return null;
        }
    }

    /**
     * Evaluates which single-precision parameter indices changed since the previous bake frame,
     * using exact {@link Float#floatToRawIntBits(float)} comparison.
     *
     * @param modelKey identity key for the model or track instance
     * @param parameterValues current frame float parameter values
     * @param structuralVersion monotonic structural/topology revision counter
     * @param formAnimationActive {@code true} when form-animation state is active on this frame
     * @return dirty parameter indices, or {@code null} to require full evaluation
     */
    public static int[] computeDirtyFloatParameters(
            final Object modelKey,
            final float[] parameterValues,
            final long structuralVersion,
            final boolean formAnimationActive) {
        try {
            FRAMES_EVALUATED.increment();
            final BakeSessionState session = currentActiveSession();
            if (session == null || modelKey == null || parameterValues == null) {
                FULL_FALLBACKS.increment();
                return null;
            }
            final IdentityKey key = new IdentityKey(modelKey);
            BakeFrameState state = session.frameStates.get(key);
            if (state == null) {
                state = session.frameStates.computeIfAbsent(key, ignored -> new BakeFrameState());
            }
            synchronized (state) {
                if (formAnimationActive || state.needsFullFloatEvaluation(parameterValues.length, structuralVersion)) {
                    state.recordFullFloat(parameterValues, structuralVersion);
                    FULL_FALLBACKS.increment();
                    return null;
                }
                final int[] dirty = state.diffAndRecordFloat(parameterValues);
                DIRTY_FAST_PATHS.increment();
                return dirty;
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
            FULL_FALLBACKS.increment();
            return null;
        }
    }

    /**
     * Invalidates structural state for {@code modelKey} (or all models when {@code null}), forcing
     * full evaluation on the next bake frame and clearing cached track/curve lookups.
     *
     * @param modelKey model/track key, or {@code null} to invalidate all tracked models
     */
    public static void invalidateStructuralState(final Object modelKey) {
        try {
            final BakeSessionState session = activeSession;
            if (session == null) {
                return;
            }
            if (modelKey == null) {
                for (final BakeFrameState state : session.frameStates.values()) {
                    synchronized (state) {
                        state.invalidate();
                    }
                }
                session.frameStates.clear();
                session.trackLookupCache.clear();
                session.curveLookupCache.clear();
            } else {
                final IdentityKey key = new IdentityKey(modelKey);
                final BakeFrameState state = session.frameStates.get(key);
                if (state != null) {
                    synchronized (state) {
                        state.invalidate();
                    }
                }
                session.trackLookupCache.remove(modelKey);
                session.curveLookupCache.remove(modelKey);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
        }
    }

    /**
     * Invalidates bake-scoped parameter/frame caches after a Form Animation mutation on
     * {@code trackKey} so subsequent baking evaluations fall back to full evaluation instead of
     * reusing stale form state.
     *
     * @param trackKey Live2D model track source, or {@code null} to invalidate all tracked models
     */
    public static void invalidateForFormAnimationMutation(final Object trackKey) {
        invalidateStructuralState(trackKey);
    }

    /**
     * Resolves a parameter-to-track mapping using the bake-scoped cache, falling back to
     * {@code linearResolver} once per invariant key during an active bake session.
     *
     * @param scopeKey scene or model-track scope owning the lookup table
     * @param parameterKey parameter identifier
     * @param linearResolver stock Cubism linear lookup invoked on cache miss or outside baking
     * @param <T> resolved track or attribute type
     * @return resolved track or attribute (may be {@code null})
     */
    // Bake session cache entries match the Supplier<T> result type for the scope/parameter key.
    @SuppressWarnings("unchecked")
    public static <T> T resolveParameterTrack(
            final Object scopeKey, final Object parameterKey, final Supplier<T> linearResolver) {
        Objects.requireNonNull(linearResolver, "linearResolver");
        final BakeSessionState session = currentActiveSession();
        if (session == null || scopeKey == null || parameterKey == null) {
            return linearResolver.get();
        }
        try {
            final ConcurrentHashMap<Object, Object> scopeCache = session.trackLookupCache.get(scopeKey);
            if (scopeCache != null) {
                final Object cached = scopeCache.get(parameterKey);
                if (cached != null) {
                    TRACK_CACHE_HITS.increment();
                    return cached == NULL_VALUE_SENTINEL ? null : (T) cached;
                }
            }
            TRACK_CACHE_MISSES.increment();
            final T resolved = linearResolver.get();
            if (currentActiveSession() == session) {
                session.trackLookupCache
                        .getOrCreate(scopeKey)
                        .put(parameterKey, resolved == null ? NULL_VALUE_SENTINEL : resolved);
            }
            return resolved;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
            return linearResolver.get();
        }
    }

    /**
     * Resolves a curve-builder mapping using the bake-scoped cache, falling back to
     * {@code linearResolver} once per invariant key during an active bake session.
     *
     * @param scopeKey scene or attribute scope owning the curve builder
     * @param trackKey track or attribute key
     * @param linearResolver stock Cubism lookup invoked on cache miss or outside baking
     * @param <T> resolved curve-builder type
     * @return resolved curve builder (may be {@code null})
     */
    // Bake session cache entries match the Supplier<T> result type for the scope/track key.
    @SuppressWarnings("unchecked")
    public static <T> T resolveCurveBuilder(
            final Object scopeKey, final Object trackKey, final Supplier<T> linearResolver) {
        Objects.requireNonNull(linearResolver, "linearResolver");
        final BakeSessionState session = currentActiveSession();
        if (session == null || scopeKey == null || trackKey == null) {
            return linearResolver.get();
        }
        try {
            final ConcurrentHashMap<Object, Object> scopeCache = session.curveLookupCache.get(scopeKey);
            if (scopeCache != null) {
                final Object cached = scopeCache.get(trackKey);
                if (cached != null) {
                    CURVE_CACHE_HITS.increment();
                    return cached == NULL_VALUE_SENTINEL ? null : (T) cached;
                }
            }
            CURVE_CACHE_MISSES.increment();
            final T resolved = linearResolver.get();
            if (currentActiveSession() == session) {
                session.curveLookupCache
                        .getOrCreate(scopeKey)
                        .put(trackKey, resolved == null ? NULL_VALUE_SENTINEL : resolved);
            }
            return resolved;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
            return linearResolver.get();
        }
    }

    /**
     * Looks up a cached parameter-to-track mapping during an active bake session without allocating
     * a {@link Supplier}.
     *
     * @param scopeKey scene or effect scope owning the lookup table
     * @param parameterKey parameter identifier
     * @param missSentinel unique sentinel returned on cache miss or outside an active bake session
     * @return cached track/attribute (which may be {@code null}), or {@code missSentinel} on miss
     */
    public static Object lookupParameterTrack(
            final Object scopeKey, final Object parameterKey, final Object missSentinel) {
        final BakeSessionState session = currentActiveSession();
        if (session == null || scopeKey == null || parameterKey == null) {
            return missSentinel;
        }
        try {
            final ConcurrentHashMap<Object, Object> scopeCache = session.trackLookupCache.get(scopeKey);
            if (scopeCache != null) {
                final Object cached = scopeCache.get(parameterKey);
                if (cached != null) {
                    TRACK_CACHE_HITS.increment();
                    return cached == NULL_VALUE_SENTINEL ? null : cached;
                }
            }
            TRACK_CACHE_MISSES.increment();
            return missSentinel;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
            return missSentinel;
        }
    }

    /**
     * Looks up a cached curve-builder mapping during an active bake session without allocating a
     * {@link Supplier}.
     *
     * @param scopeKey scene or effect-manager scope owning the lookup table
     * @param trackKey track or attribute key
     * @param missSentinel unique sentinel returned on cache miss or outside an active bake session
     * @return cached curve-builder/attribute (which may be {@code null}), or {@code missSentinel} on miss
     */
    public static Object lookupCurveBuilder(final Object scopeKey, final Object trackKey, final Object missSentinel) {
        final BakeSessionState session = currentActiveSession();
        if (session == null || scopeKey == null || trackKey == null) {
            return missSentinel;
        }
        try {
            final ConcurrentHashMap<Object, Object> scopeCache = session.curveLookupCache.get(scopeKey);
            if (scopeCache != null) {
                final Object cached = scopeCache.get(trackKey);
                if (cached != null) {
                    CURVE_CACHE_HITS.increment();
                    return cached == NULL_VALUE_SENTINEL ? null : cached;
                }
            }
            CURVE_CACHE_MISSES.increment();
            return missSentinel;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
            return missSentinel;
        }
    }

    /**
     * Stores a parameter-to-track mapping into the active bake-scoped cache.
     *
     * @param scopeKey scene or model-track scope
     * @param parameterKey parameter identifier
     * @param track resolved track or attribute
     */
    public static void cacheParameterTrack(final Object scopeKey, final Object parameterKey, final Object track) {
        final BakeSessionState session = currentActiveSession();
        if (session == null || scopeKey == null || parameterKey == null) {
            return;
        }
        try {
            session.trackLookupCache
                    .getOrCreate(scopeKey)
                    .put(parameterKey, track == null ? NULL_VALUE_SENTINEL : track);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
        }
    }

    /**
     * Stores a curve-builder mapping into the active bake-scoped cache.
     *
     * @param scopeKey scene or attribute scope
     * @param trackKey track or attribute key
     * @param curveBuilder resolved curve builder
     */
    public static void cacheCurveBuilder(final Object scopeKey, final Object trackKey, final Object curveBuilder) {
        final BakeSessionState session = currentActiveSession();
        if (session == null || scopeKey == null || trackKey == null) {
            return;
        }
        try {
            session.curveLookupCache
                    .getOrCreate(scopeKey)
                    .put(trackKey, curveBuilder == null ? NULL_VALUE_SENTINEL : curveBuilder);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
        }
    }

    /**
     * Sets a custom post-bake flush handler for tests; pass {@code null} to restore the default
     * reflective {@code repaint()} dispatcher.
     *
     * @param handler flush callback invoked once per suppressed component when baking exits
     */
    public static void setPostBakeFlushHandler(final Consumer<Object> handler) {
        postBakeFlushHandler = handler == null
                ? AnimationBakingBridge::invokeRepaintSafely
                : component -> {
                    handler.accept(component);
                    return true;
                };
    }

    /**
     * Returns an immutable diagnostic snapshot of bridge counters.
     *
     * @return the snapshot
     */
    public static Map<String, Long> snapshot() {
        final Map<String, Long> metrics = new LinkedHashMap<>();
        metrics.put("activeDepth", (long) ACTIVE_DEPTH.get());
        metrics.put("sessionsEntered", SESSIONS_ENTERED.sum());
        metrics.put("sessionsExited", SESSIONS_EXITED.sum());
        metrics.put("repaintsSuppressed", REPAINTS_SUPPRESSED.sum());
        metrics.put("repaintsFlushed", REPAINTS_FLUSHED.sum());
        metrics.put("framesEvaluated", FRAMES_EVALUATED.sum());
        metrics.put("dirtyFastPaths", DIRTY_FAST_PATHS.sum());
        metrics.put("fullFallbacks", FULL_FALLBACKS.sum());
        metrics.put("trackCacheHits", TRACK_CACHE_HITS.sum());
        metrics.put("trackCacheMisses", TRACK_CACHE_MISSES.sum());
        metrics.put("curveCacheHits", CURVE_CACHE_HITS.sum());
        metrics.put("curveCacheMisses", CURVE_CACHE_MISSES.sum());
        metrics.put("bridgeFailures", BRIDGE_FAILURES.sum());
        return Collections.unmodifiableMap(metrics);
    }

    /** Resets counters and active session state for test isolation. */
    public static void resetForTesting() {
        final BakeSessionState detached;
        synchronized (LIFECYCLE_LOCK) {
            ACTIVE_DEPTH.set(0);
            bakingActive = false;
            detached = activeSession;
            activeSession = null;
            effectiveEnabled = isEnabled();
        }
        SESSIONS_ENTERED.reset();
        SESSIONS_EXITED.reset();
        REPAINTS_SUPPRESSED.reset();
        REPAINTS_FLUSHED.reset();
        FRAMES_EVALUATED.reset();
        DIRTY_FAST_PATHS.reset();
        FULL_FALLBACKS.reset();
        TRACK_CACHE_HITS.reset();
        TRACK_CACHE_MISSES.reset();
        CURVE_CACHE_HITS.reset();
        CURVE_CACHE_MISSES.reset();
        BRIDGE_FAILURES.reset();
        postBakeFlushHandler = AnimationBakingBridge::invokeRepaintSafely;
        releaseSessionState(detached, false);
    }

    private static BakeSessionState currentActiveSession() {
        if (!bakingActive) {
            return null;
        }
        return activeSession;
    }

    private static void refreshFlagsLocked() {
        effectiveEnabled = isEnabled();
        bakingActive = activeSession != null && effectiveEnabled;
    }

    private static void invalidateFromSlot(final Object ignoredTrackKey) {
        // Form-animation mutation on a track group invalidates all active bake frame states and
        // lookup caches so parameter sets and lookup scopes fall back to full evaluation.
        invalidateStructuralState(null);
    }

    private static Object enterFromSlot(final Object context) {
        try {
            final BakeKind kind = context instanceof BakeKind explicit ? explicit : BakeKind.SCENE_BAKE;
            return enterBakeSession(context, kind);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
            return null;
        }
    }

    private static void releaseSessionState(final BakeSessionState detached, final boolean flushSuppressed) {
        if (detached == null) {
            return;
        }
        final List<Object> toFlush;
        if (flushSuppressed && !detached.suppressedComponents.isEmpty()) {
            toFlush = new ArrayList<>(detached.suppressedComponents.size());
            for (final IdentityKey key : detached.suppressedComponents) {
                toFlush.add(key.target());
            }
        } else {
            toFlush = List.of();
        }
        detached.clear();
        if (!toFlush.isEmpty()) {
            final Predicate<Object> handler = postBakeFlushHandler;
            for (final Object component : toFlush) {
                try {
                    if (handler.test(component)) {
                        REPAINTS_FLUSHED.increment();
                    }
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    BRIDGE_FAILURES.increment();
                }
            }
        }
    }

    private static Object resolveRepaintMethod(final Class<?> cls) {
        try {
            final HostTableHandleBinder binder =
                    HostTableHandleBinder.forLoader("animation-baking-bridge", cls.getClassLoader());
            final MethodHandle handle =
                    binder.optionalVirtual(cls, "component.repaint", MethodType.methodType(void.class, Object.class));
            return handle != null ? handle : MISSING_REPAINT_METHOD;
        } catch (final HostHandles.HostMemberRefused ignored) {
            return MISSING_REPAINT_METHOD;
        }
    }

    private static boolean invokeRepaintSafely(final Object component) {
        if (component == null) {
            return false;
        }
        try {
            final Object cached = REPAINT_METHOD_CACHE.get(component.getClass());
            if (!(cached instanceof MethodHandle repaint)) {
                BRIDGE_FAILURES.increment();
                return false;
            }
            repaint.invokeExact(component);
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.increment();
            return false;
        }
    }

    /** Identity-equality key wrapper enabling identity-keyed {@link ConcurrentHashMap} containers. */
    private static final class IdentityKey {
        private final Object target;
        private final int hash;

        IdentityKey(final Object target) {
            this.target = target;
            this.hash = System.identityHashCode(target);
        }

        Object target() {
            return target;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            return this == other || (other instanceof IdentityKey key && this.target == key.target);
        }
    }

    /**
     * Lock-free, zero-allocation identity-keyed scope cache for small active scope counts with an
     * overflow {@link ConcurrentHashMap} fallback for sessions exceeding {@link #SMALL_CAPACITY}.
     */
    private static final class IdentityScopeCache {
        private static final int SMALL_CAPACITY = 8;
        private static final ScopeEntry[] EMPTY_ENTRIES = new ScopeEntry[0];

        private static final class ScopeEntry {
            final Object scopeKey;
            final ConcurrentHashMap<Object, Object> values = new ConcurrentHashMap<>();

            ScopeEntry(final Object scopeKey) {
                this.scopeKey = scopeKey;
            }
        }

        private volatile ScopeEntry[] smallEntries = EMPTY_ENTRIES;
        private volatile ConcurrentHashMap<IdentityKey, ScopeEntry> overflowEntries;

        ConcurrentHashMap<Object, Object> get(final Object scopeKey) {
            final ScopeEntry[] entries = smallEntries;
            for (final ScopeEntry entry : entries) {
                if (entry.scopeKey == scopeKey) {
                    return entry.values;
                }
            }
            final ConcurrentHashMap<IdentityKey, ScopeEntry> overflow = overflowEntries;
            if (overflow == null || overflow.isEmpty()) {
                return null;
            }
            final ScopeEntry entry = overflow.get(new IdentityKey(scopeKey));
            return entry == null ? null : entry.values;
        }

        ConcurrentHashMap<Object, Object> getOrCreate(final Object scopeKey) {
            final ConcurrentHashMap<Object, Object> existing = get(scopeKey);
            if (existing != null) {
                return existing;
            }
            synchronized (this) {
                final ScopeEntry[] current = smallEntries;
                for (final ScopeEntry entry : current) {
                    if (entry.scopeKey == scopeKey) {
                        return entry.values;
                    }
                }
                ConcurrentHashMap<IdentityKey, ScopeEntry> overflow = overflowEntries;
                IdentityKey key = null;
                if (overflow != null) {
                    key = new IdentityKey(scopeKey);
                    final ScopeEntry existingOverflow = overflow.get(key);
                    if (existingOverflow != null) {
                        return existingOverflow.values;
                    }
                }
                final ScopeEntry created = new ScopeEntry(scopeKey);
                if (current.length < SMALL_CAPACITY) {
                    final ScopeEntry[] updated = Arrays.copyOf(current, current.length + 1);
                    updated[current.length] = created;
                    smallEntries = updated;
                } else {
                    if (key == null) {
                        key = new IdentityKey(scopeKey);
                    }
                    if (overflow == null) {
                        overflow = new ConcurrentHashMap<>();
                        overflow.put(key, created);
                        overflowEntries = overflow;
                    } else {
                        overflow.put(key, created);
                    }
                }
                return created.values;
            }
        }

        void remove(final Object scopeKey) {
            synchronized (this) {
                final ScopeEntry[] current = smallEntries;
                for (int i = 0; i < current.length; i++) {
                    if (current[i].scopeKey == scopeKey) {
                        final ScopeEntry removed = current[i];
                        final ScopeEntry[] updated;
                        if (current.length == 1) {
                            updated = EMPTY_ENTRIES;
                        } else {
                            updated = new ScopeEntry[current.length - 1];
                            System.arraycopy(current, 0, updated, 0, i);
                            System.arraycopy(current, i + 1, updated, i, current.length - i - 1);
                        }
                        smallEntries = updated;
                        removed.values.clear();
                        return;
                    }
                }
                final ConcurrentHashMap<IdentityKey, ScopeEntry> overflow = overflowEntries;
                if (overflow != null && !overflow.isEmpty()) {
                    final ScopeEntry removed = overflow.remove(new IdentityKey(scopeKey));
                    if (removed != null) {
                        removed.values.clear();
                    }
                }
            }
        }

        void clear() {
            synchronized (this) {
                final ScopeEntry[] current = smallEntries;
                smallEntries = EMPTY_ENTRIES;
                for (final ScopeEntry entry : current) {
                    entry.values.clear();
                }
                final ConcurrentHashMap<IdentityKey, ScopeEntry> overflow = overflowEntries;
                if (overflow != null) {
                    overflowEntries = null;
                    for (final ScopeEntry entry : overflow.values()) {
                        entry.values.clear();
                    }
                    overflow.clear();
                }
            }
        }
    }

    /**
     * Session-scoped lock-free concurrent state published on outermost {@link #enterBakeSession}
     * and atomically detached and cleared on outermost {@link #exitBakeSession}, {@link #unpublish},
     * or {@link #resetForTesting}.
     */
    private static final class BakeSessionState {
        final Set<IdentityKey> suppressedComponents = ConcurrentHashMap.newKeySet();
        final ConcurrentHashMap<IdentityKey, BakeFrameState> frameStates = new ConcurrentHashMap<>();
        final IdentityScopeCache trackLookupCache = new IdentityScopeCache();
        final IdentityScopeCache curveLookupCache = new IdentityScopeCache();

        void clear() {
            suppressedComponents.clear();
            frameStates.clear();
            trackLookupCache.clear();
            curveLookupCache.clear();
        }
    }

    /** Per-model last-evaluated parameter snapshot using exact IEEE-754 raw-bit comparison. */
    private static final class BakeFrameState {
        private long[] previousDoubleBits;
        private int[] previousFloatBits;
        private long structuralVersion = Long.MIN_VALUE;
        private boolean initialized;
        private boolean floatMode;
        private int[] dirtyScratch = EMPTY_INT_ARRAY;

        boolean needsFullEvaluation(final int length, final long version) {
            return !initialized
                    || floatMode
                    || previousDoubleBits == null
                    || previousDoubleBits.length != length
                    || structuralVersion != version;
        }

        boolean needsFullFloatEvaluation(final int length, final long version) {
            return !initialized
                    || !floatMode
                    || previousFloatBits == null
                    || previousFloatBits.length != length
                    || structuralVersion != version;
        }

        void recordFull(final double[] values, final long version) {
            final int length = values.length;
            if (previousDoubleBits == null || previousDoubleBits.length != length) {
                previousDoubleBits = new long[length];
            }
            for (int i = 0; i < length; i++) {
                previousDoubleBits[i] = Double.doubleToRawLongBits(values[i]);
            }
            previousFloatBits = null;
            structuralVersion = version;
            floatMode = false;
            initialized = true;
        }

        void recordFullFloat(final float[] values, final long version) {
            final int length = values.length;
            if (previousFloatBits == null || previousFloatBits.length != length) {
                previousFloatBits = new int[length];
            }
            for (int i = 0; i < length; i++) {
                previousFloatBits[i] = Float.floatToRawIntBits(values[i]);
            }
            previousDoubleBits = null;
            structuralVersion = version;
            floatMode = true;
            initialized = true;
        }

        int[] diffAndRecord(final double[] values) {
            final int length = values.length;
            if (dirtyScratch.length < length) {
                dirtyScratch = new int[length];
            }
            int count = 0;
            for (int i = 0; i < length; i++) {
                final long bits = Double.doubleToRawLongBits(values[i]);
                if (bits != previousDoubleBits[i]) {
                    previousDoubleBits[i] = bits;
                    dirtyScratch[count++] = i;
                }
            }
            return count == 0 ? EMPTY_INT_ARRAY : Arrays.copyOf(dirtyScratch, count);
        }

        int[] diffAndRecordFloat(final float[] values) {
            final int length = values.length;
            if (dirtyScratch.length < length) {
                dirtyScratch = new int[length];
            }
            int count = 0;
            for (int i = 0; i < length; i++) {
                final int bits = Float.floatToRawIntBits(values[i]);
                if (bits != previousFloatBits[i]) {
                    previousFloatBits[i] = bits;
                    dirtyScratch[count++] = i;
                }
            }
            return count == 0 ? EMPTY_INT_ARRAY : Arrays.copyOf(dirtyScratch, count);
        }

        void invalidate() {
            initialized = false;
            previousDoubleBits = null;
            previousFloatBits = null;
            structuralVersion = Long.MIN_VALUE;
        }
    }
}
