package dev.turboism.adapter.cubism.optimization.baking;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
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

    /** Slot key for dirty-parameter check: {@code Function<Object, Object>} returning {@code int[]} or {@code null}. */
    public static final String SLOT_DIRTY_PARAMS = "turboism.animationBaking.slot.dirtyParams";

    /** Slot key for cached parameter-to-track lookup: {@code BiFunction<Object, Object, Object>}. */
    public static final String SLOT_LOOKUP_TRACK = "turboism.animationBaking.slot.lookupTrack";

    /** Slot key for cached curve-builder lookup: {@code BiFunction<Object, Object, Object>}. */
    public static final String SLOT_LOOKUP_CURVE = "turboism.animationBaking.slot.lookupCurve";

    /** Slot key for storing a parameter-to-track cache entry: {@code Consumer<Object>} with {@code Object[]{scope, key, value}}. */
    public static final String SLOT_STORE_TRACK = "turboism.animationBaking.slot.storeTrack";

    /** Slot key for storing a curve-builder cache entry: {@code Consumer<Object>} with {@code Object[]{scope, key, value}}. */
    public static final String SLOT_STORE_CURVE = "turboism.animationBaking.slot.storeCurve";

    /** Slot key for recording form-animation or structural invalidation: {@code Consumer<Object>}. */
    public static final String SLOT_INVALIDATE_STRUCTURE = "turboism.animationBaking.slot.invalidateStructure";

    /** Classification of an active animation baking session. */
    public enum BakeKind {
        PHYSICS_TO_ANIMATION,
        MOTION_SYNC,
        SCENE_BAKE
    }

    /** Opaque token returned by {@link #enterBakeSession(Object, BakeKind)} and passed to {@link #exitBakeSession}. */
    public static final class SessionToken {
        private final long id;
        private final BakeKind kind;
        private final Object context;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private SessionToken(final long id, final BakeKind kind, final Object context) {
            this.id = id;
            this.kind = kind;
            this.context = context;
        }

        /** Unique monotonic identifier of this session entry. */
        public long id() {
            return id;
        }

        /** Kind of baking entry point that opened this session. */
        public BakeKind kind() {
            return kind;
        }

        /** Host context object associated with this session, if any. */
        public Object context() {
            return context;
        }

        boolean markClosed() {
            return closed.compareAndSet(false, true);
        }
    }

    private static final int[] EMPTY_INT_ARRAY = new int[0];

    private static final AtomicBoolean PUBLISHED = new AtomicBoolean(false);
    private static final AtomicBoolean RUNTIME_ENABLED = new AtomicBoolean(true);
    private static final AtomicInteger ACTIVE_DEPTH = new AtomicInteger(0);
    private static final AtomicLong SESSION_SEQUENCE = new AtomicLong(0L);

    private static final AtomicLong SESSIONS_ENTERED = new AtomicLong(0L);
    private static final AtomicLong SESSIONS_EXITED = new AtomicLong(0L);
    private static final AtomicLong REPAINTS_SUPPRESSED = new AtomicLong(0L);
    private static final AtomicLong REPAINTS_FLUSHED = new AtomicLong(0L);
    private static final AtomicLong FRAMES_EVALUATED = new AtomicLong(0L);
    private static final AtomicLong DIRTY_FAST_PATHS = new AtomicLong(0L);
    private static final AtomicLong FULL_FALLBACKS = new AtomicLong(0L);
    private static final AtomicLong TRACK_CACHE_HITS = new AtomicLong(0L);
    private static final AtomicLong TRACK_CACHE_MISSES = new AtomicLong(0L);
    private static final AtomicLong CURVE_CACHE_HITS = new AtomicLong(0L);
    private static final AtomicLong CURVE_CACHE_MISSES = new AtomicLong(0L);
    private static final AtomicLong BRIDGE_FAILURES = new AtomicLong(0L);

    private static final Object LOCK = new Object();
    private static final Set<Object> SUPPRESSED_COMPONENTS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<Object, BakeFrameState> FRAME_STATES = new IdentityHashMap<>();
    private static final Map<Object, Map<Object, Object>> TRACK_LOOKUP_CACHE = new IdentityHashMap<>();
    private static final Map<Object, Map<Object, Object>> CURVE_LOOKUP_CACHE = new IdentityHashMap<>();
    private static final Object MISSING_REPAINT_METHOD = new Object();
    private static final Map<Class<?>, Object> REPAINT_METHOD_CACHE = new ConcurrentHashMap<>();

    private static volatile Predicate<Object> postBakeFlushHandler = AnimationBakingBridge::invokeRepaintSafely;

    private AnimationBakingBridge() {}

    /**
     * Publishes all loader-neutral bridge slots into {@link System#getProperties()}.
     *
     * @param enabledByDefault initial runtime enable state
     */
    public static void publish(final boolean enabledByDefault) {
        RUNTIME_ENABLED.set(enabledByDefault);
        final Properties properties = System.getProperties();
        properties.put(SLOT_ENTER_SESSION, (Function<Object, Object>) AnimationBakingBridge::enterFromSlot);
        properties.put(SLOT_EXIT_SESSION, (Consumer<Object>) AnimationBakingBridge::exitBakeSession);
        properties.put(SLOT_SUPPRESS_REPAINT, (Predicate<Object>) AnimationBakingBridge::shouldSuppressRepaint);
        properties.put(SLOT_DIRTY_PARAMS, (Function<Object, Object>) AnimationBakingBridge::computeDirtyFromSlot);
        properties.put(SLOT_LOOKUP_TRACK, (BiFunction<Object, Object, Object>) AnimationBakingBridge::lookupTrack);
        properties.put(SLOT_LOOKUP_CURVE, (BiFunction<Object, Object, Object>) AnimationBakingBridge::lookupCurve);
        properties.put(SLOT_STORE_TRACK, (Consumer<Object>) AnimationBakingBridge::storeTrackFromSlot);
        properties.put(SLOT_STORE_CURVE, (Consumer<Object>) AnimationBakingBridge::storeCurveFromSlot);
        properties.put(SLOT_INVALIDATE_STRUCTURE, (Consumer<Object>) AnimationBakingBridge::invalidateStructuralState);
        properties.put(ACTIVE_PROPERTY, Boolean.TRUE.toString());
        PUBLISHED.set(true);
    }

    /** Withdraws all published bridge slots and releases any retained bake-session state. */
    public static void unpublish() {
        PUBLISHED.set(false);
        final Properties properties = System.getProperties();
        properties.remove(SLOT_ENTER_SESSION);
        properties.remove(SLOT_EXIT_SESSION);
        properties.remove(SLOT_SUPPRESS_REPAINT);
        properties.remove(SLOT_DIRTY_PARAMS);
        properties.remove(SLOT_LOOKUP_TRACK);
        properties.remove(SLOT_LOOKUP_CURVE);
        properties.remove(SLOT_STORE_TRACK);
        properties.remove(SLOT_STORE_CURVE);
        properties.remove(SLOT_INVALIDATE_STRUCTURE);
        properties.remove(ACTIVE_PROPERTY);
        resetSessionState(false);
    }

    /** Returns whether the bridge slots are currently published. */
    public static boolean isPublished() {
        return PUBLISHED.get();
    }

    /**
     * Returns whether animation baking acceleration is currently enabled at runtime.
     *
     * <p>Honors explicit {@link #VALIDATION_PROPERTY} overrides first, then
     * {@link #ENABLE_PROPERTY}, and finally the programmatic runtime toggle.</p>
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
     * Updates the in-process runtime enable toggle.
     *
     * @param enabled {@code true} to enable baking acceleration, {@code false} to bypass it
     */
    public static void setEnabled(final boolean enabled) {
        RUNTIME_ENABLED.set(enabled);
    }

    /** Returns whether at least one baking session is currently active. */
    public static boolean isBakingActive() {
        return ACTIVE_DEPTH.get() > 0 && isEnabled();
    }

    /** Returns the current re-entrant baking session nesting depth. */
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
        final SessionToken token = new SessionToken(SESSION_SEQUENCE.incrementAndGet(), kind, context);
        if (!isEnabled()) {
            return token;
        }
        ACTIVE_DEPTH.incrementAndGet();
        SESSIONS_ENTERED.incrementAndGet();
        return token;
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
        if (!token.markClosed()) {
            return;
        }
        SESSIONS_EXITED.incrementAndGet();
        final int remaining = ACTIVE_DEPTH.updateAndGet(depth -> depth > 0 ? depth - 1 : 0);
        if (remaining == 0) {
            resetSessionState(true);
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
            if (!isBakingActive()) {
                return false;
            }
            if (component != null) {
                synchronized (LOCK) {
                    SUPPRESSED_COMPONENTS.add(component);
                }
            }
            REPAINTS_SUPPRESSED.incrementAndGet();
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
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
            FRAMES_EVALUATED.incrementAndGet();
            if (!isBakingActive() || modelKey == null || parameterValues == null) {
                FULL_FALLBACKS.incrementAndGet();
                return null;
            }
            synchronized (LOCK) {
                final BakeFrameState state = FRAME_STATES.computeIfAbsent(modelKey, ignored -> new BakeFrameState());
                if (formAnimationActive || state.needsFullEvaluation(parameterValues.length, structuralVersion)) {
                    state.recordFull(parameterValues, structuralVersion);
                    FULL_FALLBACKS.incrementAndGet();
                    return null;
                }
                final int[] dirty = state.diffAndRecord(parameterValues);
                DIRTY_FAST_PATHS.incrementAndGet();
                return dirty;
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
            FULL_FALLBACKS.incrementAndGet();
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
            FRAMES_EVALUATED.incrementAndGet();
            if (!isBakingActive() || modelKey == null || parameterValues == null) {
                FULL_FALLBACKS.incrementAndGet();
                return null;
            }
            synchronized (LOCK) {
                final BakeFrameState state = FRAME_STATES.computeIfAbsent(modelKey, ignored -> new BakeFrameState());
                if (formAnimationActive || state.needsFullFloatEvaluation(parameterValues.length, structuralVersion)) {
                    state.recordFullFloat(parameterValues, structuralVersion);
                    FULL_FALLBACKS.incrementAndGet();
                    return null;
                }
                final int[] dirty = state.diffAndRecordFloat(parameterValues);
                DIRTY_FAST_PATHS.incrementAndGet();
                return dirty;
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
            FULL_FALLBACKS.incrementAndGet();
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
            synchronized (LOCK) {
                if (modelKey == null) {
                    FRAME_STATES.clear();
                    TRACK_LOOKUP_CACHE.clear();
                    CURVE_LOOKUP_CACHE.clear();
                } else {
                    final BakeFrameState state = FRAME_STATES.get(modelKey);
                    if (state != null) {
                        state.invalidate();
                    }
                    TRACK_LOOKUP_CACHE.remove(modelKey);
                    CURVE_LOOKUP_CACHE.remove(modelKey);
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
        }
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
    @SuppressWarnings("unchecked")
    public static <T> T resolveParameterTrack(
            final Object scopeKey, final Object parameterKey, final Supplier<T> linearResolver) {
        Objects.requireNonNull(linearResolver, "linearResolver");
        if (!isBakingActive() || scopeKey == null || parameterKey == null) {
            return linearResolver.get();
        }
        try {
            synchronized (LOCK) {
                final Map<Object, Object> scopeCache = TRACK_LOOKUP_CACHE.get(scopeKey);
                if (scopeCache != null && scopeCache.containsKey(parameterKey)) {
                    TRACK_CACHE_HITS.incrementAndGet();
                    return (T) scopeCache.get(parameterKey);
                }
            }
            TRACK_CACHE_MISSES.incrementAndGet();
            final T resolved = linearResolver.get();
            synchronized (LOCK) {
                if (isBakingActive()) {
                    TRACK_LOOKUP_CACHE
                            .computeIfAbsent(scopeKey, ignored -> new HashMap<>())
                            .put(parameterKey, resolved);
                }
            }
            return resolved;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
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
    @SuppressWarnings("unchecked")
    public static <T> T resolveCurveBuilder(
            final Object scopeKey, final Object trackKey, final Supplier<T> linearResolver) {
        Objects.requireNonNull(linearResolver, "linearResolver");
        if (!isBakingActive() || scopeKey == null || trackKey == null) {
            return linearResolver.get();
        }
        try {
            synchronized (LOCK) {
                final Map<Object, Object> scopeCache = CURVE_LOOKUP_CACHE.get(scopeKey);
                if (scopeCache != null && scopeCache.containsKey(trackKey)) {
                    CURVE_CACHE_HITS.incrementAndGet();
                    return (T) scopeCache.get(trackKey);
                }
            }
            CURVE_CACHE_MISSES.incrementAndGet();
            final T resolved = linearResolver.get();
            synchronized (LOCK) {
                if (isBakingActive()) {
                    CURVE_LOOKUP_CACHE
                            .computeIfAbsent(scopeKey, ignored -> new HashMap<>())
                            .put(trackKey, resolved);
                }
            }
            return resolved;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
            return linearResolver.get();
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
        if (!isBakingActive() || scopeKey == null || parameterKey == null) {
            return;
        }
        synchronized (LOCK) {
            TRACK_LOOKUP_CACHE
                    .computeIfAbsent(scopeKey, ignored -> new HashMap<>())
                    .put(parameterKey, track);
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
        if (!isBakingActive() || scopeKey == null || trackKey == null) {
            return;
        }
        synchronized (LOCK) {
            CURVE_LOOKUP_CACHE
                    .computeIfAbsent(scopeKey, ignored -> new HashMap<>())
                    .put(trackKey, curveBuilder);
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

    /** Returns an immutable diagnostic snapshot of bridge counters. */
    public static Map<String, Long> snapshot() {
        final Map<String, Long> metrics = new LinkedHashMap<>();
        metrics.put("activeDepth", (long) ACTIVE_DEPTH.get());
        metrics.put("sessionsEntered", SESSIONS_ENTERED.get());
        metrics.put("sessionsExited", SESSIONS_EXITED.get());
        metrics.put("repaintsSuppressed", REPAINTS_SUPPRESSED.get());
        metrics.put("repaintsFlushed", REPAINTS_FLUSHED.get());
        metrics.put("framesEvaluated", FRAMES_EVALUATED.get());
        metrics.put("dirtyFastPaths", DIRTY_FAST_PATHS.get());
        metrics.put("fullFallbacks", FULL_FALLBACKS.get());
        metrics.put("trackCacheHits", TRACK_CACHE_HITS.get());
        metrics.put("trackCacheMisses", TRACK_CACHE_MISSES.get());
        metrics.put("curveCacheHits", CURVE_CACHE_HITS.get());
        metrics.put("curveCacheMisses", CURVE_CACHE_MISSES.get());
        metrics.put("bridgeFailures", BRIDGE_FAILURES.get());
        return Collections.unmodifiableMap(metrics);
    }

    /** Resets counters and active session state for test isolation. */
    public static void resetForTesting() {
        ACTIVE_DEPTH.set(0);
        SESSIONS_ENTERED.set(0L);
        SESSIONS_EXITED.set(0L);
        REPAINTS_SUPPRESSED.set(0L);
        REPAINTS_FLUSHED.set(0L);
        FRAMES_EVALUATED.set(0L);
        DIRTY_FAST_PATHS.set(0L);
        FULL_FALLBACKS.set(0L);
        TRACK_CACHE_HITS.set(0L);
        TRACK_CACHE_MISSES.set(0L);
        CURVE_CACHE_HITS.set(0L);
        CURVE_CACHE_MISSES.set(0L);
        BRIDGE_FAILURES.set(0L);
        postBakeFlushHandler = AnimationBakingBridge::invokeRepaintSafely;
        resetSessionState(false);
    }

    private static Object enterFromSlot(final Object context) {
        try {
            final BakeKind kind = context instanceof BakeKind explicit ? explicit : BakeKind.SCENE_BAKE;
            return enterBakeSession(context, kind);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
            return null;
        }
    }

    private static Object computeDirtyFromSlot(final Object payload) {
        if (!(payload instanceof Object[] args) || args.length < 4) {
            return null;
        }
        final Object modelKey = args[0];
        final long structuralVersion = args[2] instanceof Number n ? n.longValue() : 0L;
        final boolean formAnimationActive = args[3] instanceof Boolean b && b;
        if (args[1] instanceof double[] doubles) {
            return computeDirtyParameters(modelKey, doubles, structuralVersion, formAnimationActive);
        }
        if (args[1] instanceof float[] floats) {
            return computeDirtyFloatParameters(modelKey, floats, structuralVersion, formAnimationActive);
        }
        return null;
    }

    private static Object lookupTrack(final Object scopeKey, final Object parameterKey) {
        try {
            if (!isBakingActive() || scopeKey == null || parameterKey == null) {
                return null;
            }
            synchronized (LOCK) {
                final Map<Object, Object> scopeCache = TRACK_LOOKUP_CACHE.get(scopeKey);
                if (scopeCache != null && scopeCache.containsKey(parameterKey)) {
                    TRACK_CACHE_HITS.incrementAndGet();
                    return scopeCache.get(parameterKey);
                }
            }
            TRACK_CACHE_MISSES.incrementAndGet();
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
            return null;
        }
    }

    private static Object lookupCurve(final Object scopeKey, final Object trackKey) {
        try {
            if (!isBakingActive() || scopeKey == null || trackKey == null) {
                return null;
            }
            synchronized (LOCK) {
                final Map<Object, Object> scopeCache = CURVE_LOOKUP_CACHE.get(scopeKey);
                if (scopeCache != null && scopeCache.containsKey(trackKey)) {
                    CURVE_CACHE_HITS.incrementAndGet();
                    return scopeCache.get(trackKey);
                }
            }
            CURVE_CACHE_MISSES.incrementAndGet();
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
            return null;
        }
    }

    private static void storeTrackFromSlot(final Object payload) {
        try {
            if (payload instanceof Object[] args && args.length >= 3) {
                cacheParameterTrack(args[0], args[1], args[2]);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
        }
    }

    private static void storeCurveFromSlot(final Object payload) {
        try {
            if (payload instanceof Object[] args && args.length >= 3) {
                cacheCurveBuilder(args[0], args[1], args[2]);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
        }
    }

    private static void resetSessionState(final boolean flushSuppressed) {
        final Object[] toFlush;
        synchronized (LOCK) {
            toFlush = flushSuppressed && !SUPPRESSED_COMPONENTS.isEmpty()
                    ? SUPPRESSED_COMPONENTS.toArray()
                    : new Object[0];
            SUPPRESSED_COMPONENTS.clear();
            FRAME_STATES.clear();
            TRACK_LOOKUP_CACHE.clear();
            CURVE_LOOKUP_CACHE.clear();
        }
        if (toFlush.length > 0) {
            final Predicate<Object> handler = postBakeFlushHandler;
            for (final Object component : toFlush) {
                try {
                    if (handler.test(component)) {
                        REPAINTS_FLUSHED.incrementAndGet();
                    }
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    BRIDGE_FAILURES.incrementAndGet();
                }
            }
        }
    }

    private static boolean invokeRepaintSafely(final Object component) {
        if (component == null) {
            return false;
        }
        try {
            final Object cached = REPAINT_METHOD_CACHE.computeIfAbsent(component.getClass(), cls -> {
                try {
                    return cls.getMethod("repaint");
                } catch (final NoSuchMethodException ignored) {
                    return MISSING_REPAINT_METHOD;
                }
            });
            if (!(cached instanceof Method repaint)) {
                BRIDGE_FAILURES.incrementAndGet();
                return false;
            }
            repaint.invoke(component);
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            BRIDGE_FAILURES.incrementAndGet();
            return false;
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
