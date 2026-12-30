package dev.turboism.adapter.cubism.optimization.uniform;

import dev.turboism.adapter.cubism.optimization.DeferredGlErrorAccessors;
import dev.turboism.adapter.cubism.optimization.DeferredGlErrorReporter;
import dev.turboism.adapter.cubism.optimization.DeferredGlFrameState;
import dev.turboism.adapter.cubism.optimization.GlFrameLifecycleHooks;
import dev.turboism.adapter.cubism.optimization.OptimizationProperties;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Typed, loader-neutral callback owner for an explicitly admitted render lifecycle.
 *
 * <p>The bridge performs no GL query, draw or write itself. It observes native
 * results and uses cached public context accessors. Shared contexts require explicit
 * complete mutation coverage; noncurrent, uncreated or failed contexts remain native. Installation of these callbacks alone does
 * not establish lifecycle coverage; the verified installer must install all
 * corresponding transforms before exposing the enabled render path.</p>
 */
public final class UniformLocationHookBridge implements AutoCloseable {
    /** Opt-in preference sampled per frame; exact host and safety admission still apply. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.uniformLocationCache";
    /** Diagnostic mode retaining native queries and comparing cached results. */
    public static final String SHADOW_PROPERTY = "turboism.uniform-location.shadow";
    /** Typed {@code (Object)long} render-scope entry callback. */
    public static final String BEGIN_PROPERTY = OptimizationProperties.GL_FRAME_BEGIN_PROPERTY;
    /** Typed {@code (long)void} render-scope completion callback. */
    public static final String END_PROPERTY = OptimizationProperties.GL_FRAME_END_PROPERTY;
    /** Typed {@code (Object,int)void} native error result callback. */
    public static final String ERROR_PROPERTY = "turboism.uniform-location.error";
    /** Synthetic validation result; cannot confirm uploads or pending uniform locations. */
    public static final String SYNTHETIC_ERROR_PROPERTY = "turboism.uniform-location.synthetic-error";
    /** Typed {@code ()void} conservative program mutation callback. */
    public static final String INVALIDATE_PROPERTY = "turboism.uniform-location.invalidate";
    /** Typed {@code ()long} entry around covered native program mutations. */
    public static final String MUTATION_BEGIN_PROPERTY = "turboism.uniform-location.mutation.begin";
    /** Typed {@code (long)void} completion on normal and exceptional mutation exits. */
    public static final String MUTATION_END_PROPERTY = "turboism.uniform-location.mutation.end";
    /**
     * Typed {@code (Object,String,boolean)int} deferred error-check checkpoint.
     * Installed by the deferred-GL-error transform on the shader helper: inside
     * an owned frame it records the checkpoint and returns {@code GL_NO_ERROR}
     * without a native query; anywhere else it returns
     * {@link #DEFERRED_FALLBACK}, which the emitted code replaces with the
     * real inline {@code glGetError} — the native call then runs exactly once
     * and its own exception propagates unchanged.
     */
    public static final String DEFER_QUERY_PROPERTY = OptimizationProperties.DEFERRED_GL_ERROR_QUERY_PROPERTY;
    /**
     * Return value telling the emitted checkpoint to run the real
     * {@code glGetError} inline. {@code glGetError} never produces a negative
     * value, so {@link Integer#MIN_VALUE} cannot collide with a real result.
     */
    public static final int DEFERRED_FALLBACK = OptimizationProperties.DEFERRED_GL_ERROR_FALLBACK;
    /**
     * Typed {@code ()Object} frame-exit report consult: returns the throwable the
     * frame-end deferred check armed (host-equivalent error reporting), or null.
     */
    public static final String DEFER_REPORT_PROPERTY = OptimizationProperties.DEFERRED_GL_ERROR_REPORT_PROPERTY;
    /**
     * Published {@link AtomicReference} holding {@code {ownerThread, frameGl, throwArmed}} to guard the inline fast
     * path.
     */
    public static final String DEFER_ACTIVE_PROPERTY = OptimizationProperties.DEFERRED_GL_ERROR_ACTIVE_PROPERTY;
    /** Loader-neutral supplier of scalar diagnostics. */
    public static final String STATS_PROPERTY = OptimizationProperties.UNIFORM_LOCATION_STATS_PROPERTY;

    private final FrameUniformLocationCache cache = new FrameUniformLocationCache(4096);
    private final MethodHandle frameToGl, glToContext, currentContext, contextShared, contextCreated;
    private final MethodHandle contextHandle;
    private final DeferredGlErrorAccessors deferredAccessors;
    private final DeferredGlFrameState frameState = new DeferredGlFrameState();
    private final Map<String, Object> callbacks = new LinkedHashMap<>();
    private final Map<Long, Thread> mutations = new LinkedHashMap<>();
    private final AtomicInteger mutationsInFlight = new AtomicInteger();
    private final Object lifecycleLock = new Object();

    private long nextMutation;
    private volatile boolean mutationCoverage;
    private Class<?> supportedGlType;
    private volatile boolean installed, retired, frameSupported;
    private volatile Object frameContext;
    private boolean shadow;
    private volatile Object cachedSharedContext;
    private volatile boolean cachedContextShared;
    private long frameQueries, frameHits, frameNativeResults;

    private final AtomicLong frames = new AtomicLong();
    private final AtomicLong completedFrames = new AtomicLong();
    private final AtomicLong rejectedFrames = new AtomicLong();
    private final AtomicLong sharedFrames = new AtomicLong();
    private final AtomicLong queries = new AtomicLong();
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong nativeResults = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();
    private final AtomicLong glErrors = new AtomicLong();
    private final AtomicLong invalidations = new AtomicLong();
    private final AtomicLong shadowQueries = new AtomicLong();
    private final AtomicLong shadowMismatches = new AtomicLong();

    /**
     * Set once an owned deferred checkpoint is observed. With complete
     * program-mutation coverage, the uniform cache may keep
     * entries across frame boundaries (pending entries are confirmed only by
     * the real frame-end query, never by the checkpoint's synthetic zero).
     */
    private volatile boolean deferredMode;

    private String expectedName;
    private int expectedProgram, expectedLocation;
    private boolean expected;

    /**
     * Resolves public host/context accessors once without initializing the Editor.
     *
     * @param loader the host loader attested by the verified installer
     * @throws ReflectiveOperationException when the required accessor shape is absent
     */
    public UniformLocationHookBridge(ClassLoader loader) throws ReflectiveOperationException {
        this(
                accessors(loader),
                DeferredGlErrorReporter.resolveContextHandle(loader),
                DeferredGlErrorAccessors.resolve(loader));
        supportedGlType = HostClassCache.load(loader, "jogamp.opengl.gl4.GL4bcImpl", false);
    }

    private UniformLocationHookBridge(MethodHandle[] accessors) {
        this(accessors, null, null);
    }

    private UniformLocationHookBridge(
            MethodHandle[] accessors, MethodHandle handle, DeferredGlErrorAccessors deferred) {
        this(accessors[0], accessors[1], accessors[2], accessors[3], accessors[4], handle, deferred);
    }

    UniformLocationHookBridge(
            MethodHandle frame, MethodHandle context, MethodHandle current, MethodHandle shared, MethodHandle created) {
        this(frame, context, current, shared, created, null, null);
    }

    UniformLocationHookBridge(
            MethodHandle frame,
            MethodHandle context,
            MethodHandle current,
            MethodHandle shared,
            MethodHandle created,
            DeferredGlErrorAccessors deferred) {
        this(frame, context, current, shared, created, null, deferred);
    }

    UniformLocationHookBridge(
            MethodHandle frame,
            MethodHandle context,
            MethodHandle current,
            MethodHandle shared,
            MethodHandle created,
            MethodHandle handle,
            DeferredGlErrorAccessors deferred) {
        frameToGl = Objects.requireNonNull(frame, "frame");
        glToContext = Objects.requireNonNull(context, "context");
        currentContext = Objects.requireNonNull(current, "current");
        contextShared = Objects.requireNonNull(shared, "shared");
        contextCreated = Objects.requireNonNull(created, "created");
        contextHandle = handle;
        deferredAccessors = deferred;
        try {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            callbacks.put(
                    UniformLocationCallSiteTransformer.LOOKUP_PROPERTY,
                    lookup.findVirtual(
                                    getClass(),
                                    "lookup",
                                    MethodType.methodType(int.class, Object.class, int.class, String.class))
                            .bindTo(this));
            callbacks.put(
                    UniformLocationCallSiteTransformer.RECORD_PROPERTY,
                    lookup.findVirtual(
                                    getClass(),
                                    "record",
                                    MethodType.methodType(void.class, Object.class, int.class, String.class, int.class))
                            .bindTo(this));
            callbacks.put(
                    BEGIN_PROPERTY,
                    lookup.findVirtual(getClass(), "begin", MethodType.methodType(long.class, Object.class))
                            .bindTo(this));
            callbacks.put(
                    END_PROPERTY,
                    lookup.findVirtual(getClass(), "end", MethodType.methodType(void.class, long.class))
                            .bindTo(this));
            callbacks.put(
                    ERROR_PROPERTY,
                    lookup.findVirtual(getClass(), "error", MethodType.methodType(void.class, Object.class, int.class))
                            .bindTo(this));
            callbacks.put(
                    SYNTHETIC_ERROR_PROPERTY,
                    lookup.findVirtual(
                                    getClass(),
                                    "syntheticError",
                                    MethodType.methodType(void.class, Object.class, int.class))
                            .bindTo(this));
            callbacks.put(
                    INVALIDATE_PROPERTY,
                    lookup.findVirtual(getClass(), "invalidate", MethodType.methodType(void.class))
                            .bindTo(this));
            callbacks.put(
                    MUTATION_BEGIN_PROPERTY,
                    lookup.findVirtual(getClass(), "beginMutation", MethodType.methodType(long.class))
                            .bindTo(this));
            callbacks.put(
                    MUTATION_END_PROPERTY,
                    lookup.findVirtual(getClass(), "endMutation", MethodType.methodType(void.class, long.class))
                            .bindTo(this));
            callbacks.put(
                    DEFER_QUERY_PROPERTY,
                    lookup.findVirtual(
                                    getClass(),
                                    "deferQuery",
                                    MethodType.methodType(int.class, Object.class, String.class, boolean.class))
                            .bindTo(this));
            callbacks.put(
                    DEFER_REPORT_PROPERTY,
                    lookup.findVirtual(getClass(), "consumeReport", MethodType.methodType(Object.class))
                            .bindTo(this));
            callbacks.put(DEFER_ACTIVE_PROPERTY, frameState.activeSlot());
            callbacks.put(STATS_PROPERTY, (Supplier<Map<String, Long>>) this::statistics);
        } catch (ReflectiveOperationException impossible) {
            throw new IllegalStateException("uniform callback signatures unavailable", impossible);
        }
    }

    /**
     * Resolves the reviewed frame and GL-context accessors through {@link HostHandles}.
     *
     * @param loader the host loader attested by the verified installer
     * @throws ReflectiveOperationException when the required accessor shape is absent
     */
    private static MethodHandle[] accessors(ClassLoader loader) throws ReflectiveOperationException {
        DeferredGlErrorReporter.FrameContextAccessors resolved = DeferredGlErrorReporter.resolveFrameContext(loader);
        return new MethodHandle[] {
            resolved.frameToGl(),
            resolved.glToContext(),
            resolved.currentContext(),
            resolved.contextShared(),
            resolved.contextCreated()
        };
    }

    static List<String> slots() {
        return List.of(
                UniformLocationCallSiteTransformer.LOOKUP_PROPERTY,
                UniformLocationCallSiteTransformer.RECORD_PROPERTY,
                BEGIN_PROPERTY,
                END_PROPERTY,
                ERROR_PROPERTY,
                SYNTHETIC_ERROR_PROPERTY,
                INVALIDATE_PROPERTY,
                MUTATION_BEGIN_PROPERTY,
                MUTATION_END_PROPERTY,
                DEFER_QUERY_PROPERTY,
                DEFER_REPORT_PROPERTY,
                DEFER_ACTIVE_PROPERTY,
                STATS_PROPERTY);
    }

    private static volatile boolean configuredDefault = false;
    private static volatile boolean resolvedEnabled = computeEnabled();
    private static volatile boolean resolvedShadow = computeShadow();

    /**
     * Updates the persisted-config fallback used when {@link #ENABLE_PROPERTY} is unset and refreshes cached flags.
     *
     * @param enabled whether enabled is enabled
     */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        refreshEnabled();
    }

    /**
     * Re-evaluates {@link #ENABLE_PROPERTY} and {@link #SHADOW_PROPERTY} against
     * {@code configuredDefault} and updates the cached flags read on the per-frame render path.
     *
     * @return updated activation state for {@link #ENABLE_PROPERTY}
     */
    public static boolean refreshEnabled() {
        final boolean enabled = computeEnabled();
        resolvedEnabled = enabled;
        resolvedShadow = computeShadow();
        return enabled;
    }

    /**
     * Returns the opt-in preference; absent or malformed overrides do not enable reuse.
     *
     * @return {@code true} if enabled by preference succeeds
     */
    public static boolean enabledByPreference() {
        return computeEnabled();
    }

    private static boolean computeEnabled() {
        final String explicit = System.getProperty(ENABLE_PROPERTY);
        return explicit == null ? configuredDefault : Boolean.parseBoolean(explicit);
    }

    private static boolean computeShadow() {
        return Boolean.getBoolean(SHADOW_PROPERTY);
    }

    /** Confirms complete, installer-attested shared program mutation coverage. */
    public void confirmMutationCoverage() {
        synchronized (lifecycleLock) {
            if (installed || frameState.isClosed() || retired) {
                throw new IllegalStateException("mutation coverage must precede publication");
            }
            mutationCoverage = true;
        }
    }

    /**
     * Opens a program-mutation scope; zero means caching is not installed.
     *
     * @return the begin mutation
     */
    public long beginMutation() {
        synchronized (lifecycleLock) {
            if (!installed || frameState.isClosed() || retired) return 0L;
            try {
                if (mutations.size() >= 4096 || nextMutation == Long.MAX_VALUE) {
                    retireLocked();
                    return 0L;
                }
                long opened = ++nextMutation;
                mutations.put(opened, Thread.currentThread());
                mutationsInFlight.set(mutations.size());
                invalidateLocked();
                return opened;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                retireLocked();
                return 0L;
            }
        }
    }

    /**
     * Completes a matching native mutation on its owner thread.
     *
     * @param scope the scope
     */
    public void endMutation(long scope) {
        synchronized (lifecycleLock) {
            if (scope == 0L || frameState.isClosed()) return;
            if (mutations.get(scope) != Thread.currentThread()) {
                retireLocked();
                return;
            }
            mutations.remove(scope);
            mutationsInFlight.set(mutations.size());
            // Do not revive a retired frame. A new frame must establish new native results.
            invalidateLocked();
        }
    }

    /** Publishes all owned slots atomically, rejecting collisions without overwriting. */
    public void install() {
        synchronized (lifecycleLock) {
            if (frameState.isClosed() || retired)
                throw new IllegalStateException("uniform bridge is closed or retired");
            if (installed) return;
            refreshEnabled();
            Properties properties = HostSlotRegistry.backingProperties();
            synchronized (properties) {
                for (String key : callbacks.keySet())
                    if (properties.containsKey(key)) {
                        throw new IllegalStateException("uniform callback slot occupied: " + key);
                    }
                frameState.clearActive();
                HostSlotRegistry.putAll(properties, callbacks);
                installed = true;
            }
        }
    }

    /**
     * Opens an explicitly scoped render invocation; zero means no nested ownership.
     *
     * @param frame the frame
     * @return the begin
     */
    public long begin(Object frame) {
        if (!installed || frameState.isClosed() || retired) {
            return 0L;
        }
        final Thread current = Thread.currentThread();
        if (!frameState.tryBegin(current)) {
            return 0L;
        }
        if (!installed || frameState.isClosed() || retired) {
            frameState.abortBegin(current);
            return 0L;
        }
        GlFrameLifecycleHooks.invalidateUploads();
        frameState.clearActive();
        // A report armed by an aborted frame must not be consumed by a later
        // render3d return on the same thread; any new scope entry disarms it.
        frameState.clearCurrentThreadReport();
        final long startEpoch = frameState.invalidationEpoch();
        try {
            Object gl = (Object) frameToGl.invokeExact(frame);
            Object context = (Object) glToContext.invokeExact(gl);
            boolean shared;
            if (context == null) {
                shared = false;
            } else if (mutationCoverage) {
                if (context == cachedSharedContext) {
                    shared = cachedContextShared;
                } else {
                    shared = (boolean) contextShared.invokeExact(context);
                    cachedSharedContext = context;
                    cachedContextShared = shared;
                }
            } else {
                shared = (boolean) contextShared.invokeExact(context);
            }
            boolean contextValid = context != null
                    && (!shared || mutationCoverage)
                    && mutationsInFlight.get() == 0
                    && (supportedGlType == null || gl.getClass() == supportedGlType)
                    && (boolean) contextCreated.invokeExact(context)
                    && context == (Object) currentContext.invokeExact();
            boolean supported = resolvedEnabled && contextValid;
            long opened = cache.begin(context, supported, deferredMode && mutationCoverage);
            frames.incrementAndGet();
            if (opened == 0L) {
                frameState.abortBegin(current);
                return 0L;
            }
            if (contextValid && contextHandle != null) {
                final long handle = (long) contextHandle.invokeExact(context);
                if (handle != 0L) {
                    GlFrameLifecycleHooks.beginShaderUniformFrame(gl, context, handle);
                } else {
                    GlFrameLifecycleHooks.endShaderUniformFrame();
                }
            } else {
                GlFrameLifecycleHooks.endShaderUniformFrame();
            }
            if (!supported) rejectedFrames.incrementAndGet();
            if (shared) sharedFrames.incrementAndGet();
            shadow = resolvedShadow;
            expected = false;
            frameSupported = supported;
            frameContext = supported ? context : null;
            frameQueries = 0L;
            frameHits = 0L;
            frameNativeResults = 0L;
            frameState.openScope(opened, gl, contextValid, startEpoch);
            if (frameState.invalidationEpoch() != startEpoch
                    || mutationsInFlight.get() > 0
                    || frameState.isClosed()
                    || retired) {
                frameSupported = false;
                frameContext = null;
                frameState.invalidateActiveFrame();
                cache.invalidate();
            }
            return opened;
        } catch (Throwable problem) {
            FatalErrors.rethrowIfFatal(problem);
            retire();
            frameState.abortBegin(current);
            return 0L;
        }
    }

    /**
     * Releases only the matching render token and its retained host references.
     *
     * @param scope the scope
     */
    public void end(long scope) {
        final Thread current = Thread.currentThread();
        if (!frameState.isOwnedScope(current, scope)) return;
        final Object gl = frameState.frameGl();
        GlFrameLifecycleHooks.endShaderUniformFrame();
        frameState.clearActive();
        // Deferred error checking: the frame's checkpoints skipped their native
        // queries, so this frame boundary performs the one real glGetError the
        // host would have consumed at its first deferred checkpoint. A clean
        // result confirms the frame's pending locations — they stay usable in
        // the next frame — while a nonzero result invalidates the whole cache
        // and arms the host-equivalent report, which the frame-exit emission
        // rethrows after this callback.
        boolean deferredClean = false;
        if (!frameState.isClosed() && gl != null && frameState.hasDeferredQueries()) {
            try {
                int observed = (int) deferredAccessors.glGetError().invokeExact(gl);
                frameState.recordDeferredFrame();
                GlFrameLifecycleHooks.observeUploadError(gl, observed);
                if (observed == 0) {
                    deferredClean = true;
                } else {
                    glErrors.incrementAndGet();
                    frameSupported = false;
                    frameContext = null;
                    cache.invalidate();
                    frameState.reportDeferredError(deferredAccessors, observed);
                }
            } catch (Throwable queryFailure) {
                FatalErrors.rethrowIfFatal(queryFailure);
                // The real frame-end query itself failed: never swallow it —
                // retire the cache and arm the original throwable so the
                // emitted frame-exit consult rethrows it unchanged.
                frameState.armFailureReport(queryFailure);
                retire();
            }
            frameState.resetDeferredCheckpoints();
        }
        GlFrameLifecycleHooks.invalidateUploads();
        cache.end(scope, !frameState.isClosed() && deferredClean && canRetainDeferredResults(gl));
        flushFrameCounters();
        completedFrames.incrementAndGet();
        frameSupported = false;
        frameContext = null;
        expected = false;
        expectedName = null;
        frameState.endScope(current, retired);
        GlFrameLifecycleHooks.notifyRenderFrameCompleted();
    }

    private boolean canRetainDeferredResults(final Object gl) {
        if (!frameSupported || !mutationCoverage || gl == null) return false;
        try {
            return ownedContext(gl) != null;
        } catch (Throwable observerFailure) {
            FatalErrors.rethrowIfFatal(observerFailure);
            retire();
            return false;
        }
    }

    private Object ownedContext(Object gl) throws Throwable {
        if (!installed
                || frameState.isClosed()
                || retired
                || !frameSupported
                || !frameState.isActiveOwner(Thread.currentThread())
                || !frameState.isEpochCurrent()) return null;
        Object context = (Object) glToContext.invokeExact(gl);
        if (gl != frameState.frameGl()
                || context == null
                || context != (Object) currentContext.invokeExact()
                // With complete mutation coverage both shared and unshared contexts
                // are admitted. JOGL isShared() allocates a temporary weak key; do not
                // repeat that irrelevant query for every shader error check.
                || (!mutationCoverage && (boolean) contextShared.invokeExact(context))
                || mutationsInFlight.get() > 0
                || !(boolean) contextCreated.invokeExact(context)) {
            invalidate();
            return null;
        }
        return context;
    }

    private Object fastOwnedContext(final Thread caller, final Object gl) {
        if (!installed || !frameSupported || retired) return null;
        if (frameState.isActiveContext(caller, gl)) {
            final Object context = frameContext;
            if (context != null && mutationsInFlight.get() == 0) {
                return context;
            }
            invalidate();
            return null;
        }
        if (frameState.isActiveOwner(caller)
                && !frameState.isClosed()
                && frameState.isEpochCurrent()
                && gl != frameState.frameGl()) {
            invalidate();
        }
        return null;
    }

    private void flushFrameCounters() {
        final long q = frameQueries;
        if (q != 0L) {
            frameQueries = 0L;
            queries.addAndGet(q);
        }
        final long h = frameHits;
        if (h != 0L) {
            frameHits = 0L;
            hits.addAndGet(h);
        }
        final long n = frameNativeResults;
        if (n != 0L) {
            frameNativeResults = 0L;
            nativeResults.addAndGet(n);
        }
    }

    /**
     * Returns a confirmed location or {@link Integer#MIN_VALUE} to retain the native query.
     *
     * @param gl the gl
     * @param program the program
     * @param name the name
     * @return the lookup
     */
    public int lookup(Object gl, int program, String name) {
        final Thread caller = Thread.currentThread();
        final Object context = fastOwnedContext(caller, gl);
        if (context == null) {
            queries.incrementAndGet();
            if (frameState.isActiveOwner(caller)) {
                expected = false;
            }
            return FrameUniformLocationCache.MISS;
        }
        frameQueries++;
        expected = false;
        try {
            int found = cache.lookup(caller, context, program, name);
            if (found == FrameUniformLocationCache.MISS) return found;
            frameHits++;
            if (!shadow) return found;
            expected = true;
            expectedName = name;
            expectedProgram = program;
            expectedLocation = found;
            shadowQueries.incrementAndGet();
            return FrameUniformLocationCache.MISS;
        } catch (Throwable problem) {
            FatalErrors.rethrowIfFatal(problem);
            retire();
            return FrameUniformLocationCache.MISS;
        }
    }

    /**
     * Records an original native result without assuming that normal return proves GL success.
     *
     * @param gl the gl
     * @param program the program
     * @param name the name
     * @param result the result
     */
    public void record(Object gl, int program, String name, int result) {
        final Thread caller = Thread.currentThread();
        final Object context = fastOwnedContext(caller, gl);
        if (context == null) {
            nativeResults.incrementAndGet();
            return;
        }
        frameNativeResults++;
        try {
            if (expected
                    && expectedProgram == program
                    && Objects.equals(expectedName, name)
                    && expectedLocation != result) {
                shadowMismatches.incrementAndGet();
                retire();
                return;
            }
            expected = false;
            expectedName = null;
            cache.record(caller, context, program, name, result);
        } catch (Throwable problem) {
            FatalErrors.rethrowIfFatal(problem);
            retire();
        }
    }

    /**
     * Observes an existing error result from the current frame's exact GL context.
     *
     * @param gl the gl
     * @param error the error
     */
    public void error(Object gl, int error) {
        if (error != 0) {
            frameState.invalidateActiveFrame();
            GlFrameLifecycleHooks.endShaderUniformFrame();
        }
        if (error != 0
                || (!deferredMode && installed && !retired && frameState.isActiveContext(Thread.currentThread(), gl))) {
            GlFrameLifecycleHooks.observeUploadError(gl, error);
        }
        // A real out-of-frame error must also discard deferred carry-over.
        if (error != 0 && !frameState.hasActiveOwner()) {
            glErrors.incrementAndGet();
            invalidate();
            return;
        }
        try {
            Object context = ownedContext(gl);
            if (context == null) return;
            // Inside a deferred frame every checkpoint zero is synthetic — the
            // real query only happens at the frame boundary. A synthetic zero
            // must not confirm pending locations: an invalid location (-1)
            // would otherwise become hittable mid-frame on nothing but the
            // checkpoint's constant return. Real errors still invalidate.
            if (deferredMode && error == 0) return;
            if (error != 0) {
                glErrors.incrementAndGet();
                frameSupported = false;
                frameContext = null;
                frameState.invalidateActiveFrame();
            }
            cache.checkedError(context, error);
        } catch (Throwable problem) {
            FatalErrors.rethrowIfFatal(problem);
            retire();
        }
    }

    /**
     * A removed validation query supplies no evidence of GPU success.
     *
     * @param gl the gl
     * @param error the error
     */
    public void syntheticError(Object gl, int error) {
        GlFrameLifecycleHooks.invalidateUploads();
        if (error != 0) error(gl, error);
    }

    /**
     * Deferred error-check checkpoint emitted by the deferred-GL-error
     * transform. Inside the owned render frame it records the checkpoint —
     * promoting throw state and replacing the report context if a later
     * checkpoint passes {@code throwing=true} — and returns {@code GL_NO_ERROR}
     * without a native query. The returned zero still flows through the
     * uniform lifecycle transform's emitted error callback, but the bridge
     * suppresses that synthetic confirmation — pending locations are promoted
     * only by the frame-end real query, so a stale or invalid location can
     * never become hittable mid-frame on a constant return.
     *
     * <p>Outside the frame, after close/retire, or without resolved accessors
     * it returns {@link #DEFERRED_FALLBACK} instead of running the query
     * itself: the emitted code then performs the real {@code glGetError}
     * inline exactly once and its own exception propagates unchanged. The
     * emitted catch still re-runs the inline query if this callback itself
     * fails, because an observer failure must not reach the host.</p>
     *
     * @param gl the gl
     * @param context the context
     * @param throwing whether throwing is enabled
     * @return the defer query
     */
    public int deferQuery(Object gl, String context, boolean throwing) {
        if (!installed || retired || deferredAccessors == null) {
            frameState.recordFallback();
            return DEFERRED_FALLBACK;
        }
        final int result = frameState.deferQuery(Thread.currentThread(), gl, context, throwing);
        if (result == 0) {
            deferredMode = true;
        }
        return result;
    }

    /**
     * Frame-exit report consult emitted at every {@code render3d} RETURN. The
     * throwable armed by the frame-end deferred check is consumed once by the
     * owning thread; a frame that aborted before its consult leaves nothing
     * behind because {@link #begin} clears the calling thread's armed state.
     *
     * @return the consume report
     */
    public Object consumeReport() {
        return frameState.consumeReport();
    }

    /** Conservatively retires the current frame on any covered program mutation. */
    public void invalidate() {
        synchronized (lifecycleLock) {
            invalidateLocked();
        }
    }

    private void invalidateLocked() {
        frameState.invalidateActiveFrame();
        GlFrameLifecycleHooks.invalidateUploads();
        GlFrameLifecycleHooks.invalidateAllShaderUniforms();
        cache.invalidate();
        frameSupported = false;
        frameContext = null;
        if (frameState.isActiveOwner(Thread.currentThread())) {
            flushFrameCounters();
        }
        expected = false;
        expectedName = null;
        invalidations.incrementAndGet();
    }

    /** Permanently disables reuse after a failed lifecycle transform or callback. */
    public void retire() {
        synchronized (lifecycleLock) {
            retireLocked();
        }
    }

    private void retireLocked() {
        frameState.retire();
        GlFrameLifecycleHooks.invalidateUploads();
        GlFrameLifecycleHooks.invalidateAllShaderUniforms();
        cache.invalidate();
        frameSupported = false;
        frameContext = null;
        if (frameState.isActiveOwner(Thread.currentThread())) {
            flushFrameCounters();
        }
        retired = true;
        cachedSharedContext = null;
        cachedContextShared = false;
        expected = false;
        expectedName = null;
        failures.incrementAndGet();
    }

    /**
     * Returns scalar diagnostics only, never live host objects.
     *
     * @return the statistics
     */
    public Map<String, Long> statistics() {
        final boolean activeOwner = frameState.isActiveOwner(Thread.currentThread());
        Map<String, Long> result = new LinkedHashMap<>();
        result.put("active", installed && !frameState.isClosed() && !retired ? 1L : 0L);
        result.put("frames", frames.get());
        result.put("completedFrames", completedFrames.get());
        result.put("rejectedFrames", rejectedFrames.get());
        result.put("sharedFrames", sharedFrames.get());
        result.put("queries", queries.get() + (activeOwner ? frameQueries : 0L));
        result.put("hits", hits.get() + (activeOwner ? frameHits : 0L));
        result.put("nativeResults", nativeResults.get() + (activeOwner ? frameNativeResults : 0L));
        result.put("glErrors", glErrors.get());
        result.put("failures", failures.get());
        result.put("invalidations", invalidations.get());
        result.put("shadowQueries", shadowQueries.get());
        result.put("shadowMismatches", shadowMismatches.get());
        result.put("deferredChecks", frameState.deferredChecks());
        result.put("deferredFrames", frameState.deferredFrames());
        result.put("deferredErrors", frameState.deferredErrors());
        result.put("deferredThrows", frameState.deferredThrows());
        result.put("deferredFallbacks", frameState.deferredFallbacks());
        result.put("deferredReady", deferredAccessors != null ? 1L : 0L);
        result.put("retained", (long) cache.retained());
        result.put("mutationCoverage", mutationCoverage ? 1L : 0L);
        result.put("mutationsInFlight", (long) mutationsInFlight.get());
        return Map.copyOf(result);
    }

    @Override
    public void close() {
        synchronized (lifecycleLock) {
            GlFrameLifecycleHooks.endShaderUniformFrame();
            GlFrameLifecycleHooks.invalidateUploads();
            installed = false;
            configuredDefault = false;
            refreshEnabled();
            frameSupported = false;
            frameContext = null;
            if (frameState.isActiveOwner(Thread.currentThread()) || !frameState.hasActiveOwner()) {
                flushFrameCounters();
            }
            cachedSharedContext = null;
            cachedContextShared = false;
            cache.close();
            mutations.clear();
            mutationsInFlight.set(0);
            expected = false;
            expectedName = null;
            frameState.close();
            Properties properties = HostSlotRegistry.backingProperties();
            synchronized (properties) {
                callbacks.forEach((key, value) -> {
                    if (properties.get(key) == value) HostSlotRegistry.remove(properties, key);
                });
            }
        }
    }
}
