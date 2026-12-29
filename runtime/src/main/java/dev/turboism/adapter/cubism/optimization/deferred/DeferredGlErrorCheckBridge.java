package dev.turboism.adapter.cubism.optimization.deferred;

import dev.turboism.adapter.cubism.optimization.DeferredGlErrorAccessors;
import dev.turboism.adapter.cubism.optimization.DeferredGlErrorReporter;
import dev.turboism.adapter.cubism.optimization.DeferredGlFrameState;
import dev.turboism.adapter.cubism.optimization.GlFrameLifecycleHooks;
import dev.turboism.adapter.cubism.optimization.OptimizationProperties;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Owns standalone deferred GL error lifecycle slots when the uniform-location bridge is absent.
 *
 * <p>Deferring per-draw {@code glGetError()} checks inside {@code SGFramework/g.render3d} eliminates
 * synchronous driver flushes even when {@code uploadElision} disables {@code uniformLocationCache}.
 * Frame-end real error results feed {@link GlFrameLifecycleHooks#observeUploadError} so upload
 * elision stays synchronized with real GPU state.</p>
 */
public final class DeferredGlErrorCheckBridge implements AutoCloseable {

    private static final String HOST_GL_IMPL = "jogamp.opengl.gl4.GL4bcImpl";

    private final MethodHandle frameToGl;
    private final MethodHandle glToContext;
    private final MethodHandle currentContext;
    private final MethodHandle contextCreated;
    private final MethodHandle contextHandle;
    private final DeferredGlErrorAccessors deferredAccessors;
    private final Class<?> supportedGlType;
    private final DeferredGlFrameState frameState = new DeferredGlFrameState();
    private final Map<String, Object> callbacks = new LinkedHashMap<>();
    private final Object lifecycleLock = new Object();

    private volatile boolean installed;
    private volatile boolean retired;

    private final AtomicLong frames = new AtomicLong();
    private final AtomicLong completedFrames = new AtomicLong();
    private final AtomicLong rejectedFrames = new AtomicLong();
    private final AtomicLong glErrors = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();

    /**
     * Resolves host JOGL and deferred-error handles on the admitted host loader.
     *
     * @param loader host class loader attested by {@code VerifiedDeferredGlErrorCheckInstaller}
     * @throws ReflectiveOperationException when any required JOGL or host logger member is absent
     */
    public DeferredGlErrorCheckBridge(final ClassLoader loader) throws ReflectiveOperationException {
        this(
                DeferredGlErrorReporter.resolveFrameContext(loader),
                DeferredGlErrorReporter.resolveContextHandle(loader),
                requireDeferredAccessors(loader),
                HostClassCache.load(loader, HOST_GL_IMPL, false));
    }

    /** Creates a bridge from pre-bound handles for deterministic unit tests. */
    DeferredGlErrorCheckBridge(
            final DeferredGlErrorReporter.FrameContextAccessors frameAccessors,
            final DeferredGlErrorAccessors deferredAccessors,
            final Class<?> supportedGlType) {
        this(frameAccessors, null, deferredAccessors, supportedGlType);
    }

    private DeferredGlErrorCheckBridge(
            final DeferredGlErrorReporter.FrameContextAccessors frameAccessors,
            final MethodHandle contextHandle,
            final DeferredGlErrorAccessors deferredAccessors,
            final Class<?> supportedGlType) {
        Objects.requireNonNull(frameAccessors, "frameAccessors");
        this.frameToGl = frameAccessors.frameToGl();
        this.glToContext = frameAccessors.glToContext();
        this.currentContext = frameAccessors.currentContext();
        this.contextCreated = frameAccessors.contextCreated();
        this.contextHandle = contextHandle;
        this.deferredAccessors = Objects.requireNonNull(deferredAccessors, "deferredAccessors");
        this.supportedGlType = supportedGlType;
        try {
            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            callbacks.put(
                    OptimizationProperties.GL_FRAME_BEGIN_PROPERTY,
                    lookup.findVirtual(getClass(), "begin", MethodType.methodType(long.class, Object.class))
                            .bindTo(this));
            callbacks.put(
                    OptimizationProperties.GL_FRAME_END_PROPERTY,
                    lookup.findVirtual(getClass(), "end", MethodType.methodType(void.class, long.class))
                            .bindTo(this));
            callbacks.put(
                    OptimizationProperties.DEFERRED_GL_ERROR_QUERY_PROPERTY,
                    lookup.findVirtual(
                                    getClass(),
                                    "deferQuery",
                                    MethodType.methodType(int.class, Object.class, String.class, boolean.class))
                            .bindTo(this));
            callbacks.put(
                    OptimizationProperties.DEFERRED_GL_ERROR_REPORT_PROPERTY,
                    lookup.findVirtual(getClass(), "consumeReport", MethodType.methodType(Object.class))
                            .bindTo(this));
            callbacks.put(OptimizationProperties.DEFERRED_GL_ERROR_ACTIVE_PROPERTY, frameState.activeSlot());
            callbacks.put(OptimizationProperties.UNIFORM_LOCATION_STATS_PROPERTY, (Supplier<Map<String, Long>>)
                    this::statistics);
        } catch (ReflectiveOperationException impossible) {
            throw new IllegalStateException("deferred error callback signatures unavailable", impossible);
        }
    }

    private static DeferredGlErrorAccessors requireDeferredAccessors(final ClassLoader loader)
            throws ReflectiveOperationException {
        final DeferredGlErrorAccessors resolved = DeferredGlErrorAccessors.resolve(loader);
        if (resolved == null) {
            throw new ReflectiveOperationException("deferred error check report path absent");
        }
        return resolved;
    }

    /**
     * Publishes standalone deferred-check slots atomically, failing if any slot is already occupied.
     */
    public void install() {
        synchronized (lifecycleLock) {
            if (frameState.isClosed() || retired) {
                throw new IllegalStateException("deferred error bridge is closed or retired");
            }
            if (installed) {
                return;
            }
            DeferredGlErrorCheckTransformer.refreshEnabled();
            final Properties properties = HostSlotRegistry.backingProperties();
            synchronized (properties) {
                for (final String key : callbacks.keySet()) {
                    if (properties.containsKey(key)) {
                        throw new IllegalStateException("deferred error callback slot occupied: " + key);
                    }
                }
                frameState.clearActive();
                HostSlotRegistry.putAll(properties, callbacks);
                installed = true;
            }
        }
    }

    /**
     * Opens one frame render scope; returns zero when already inside an active scope or inactive.
     *
     * @param frame Cubism frame argument passed to {@code SGFramework/g.render3d}
     * @return non-zero token matching the subsequent {@link #end(long)}, or {@code 0L}
     */
    public long begin(final Object frame) {
        if (!installed || frameState.isClosed() || retired) {
            return 0L;
        }
        final Thread current = Thread.currentThread();
        if (!frameState.tryBegin(current)) {
            // Preserve the outer render scope on concurrent or re-entrant render3d calls.
            return 0L;
        }
        if (!installed || frameState.isClosed() || retired) {
            frameState.abortBegin(current);
            return 0L;
        }
        // Clear any unconsumed report from a previously aborted frame on this thread before opening a new scope.
        frameState.clearCurrentThreadReport();
        frameState.clearActive();
        final long startEpoch = frameState.invalidationEpoch();
        try {
            final Object gl = (Object) frameToGl.invokeExact(frame);
            final Object context = gl == null ? null : (Object) glToContext.invokeExact(gl);
            final boolean contextValid = context != null
                    && DeferredGlErrorCheckTransformer.isEnabledCached()
                    && (supportedGlType == null || gl.getClass() == supportedGlType)
                    && (boolean) contextCreated.invokeExact(context)
                    && context == (Object) currentContext.invokeExact();
            final long opened = frameState.nextToken();
            frames.incrementAndGet();
            if (!contextValid) {
                rejectedFrames.incrementAndGet();
                GlFrameLifecycleHooks.invalidateUploads();
                GlFrameLifecycleHooks.endShaderUniformFrame();
            } else if (contextHandle != null) {
                final long handle = (long) contextHandle.invokeExact(context);
                if (handle != 0L) {
                    GlFrameLifecycleHooks.beginShaderUniformFrame(gl, context, handle);
                } else {
                    GlFrameLifecycleHooks.endShaderUniformFrame();
                }
            } else {
                GlFrameLifecycleHooks.endShaderUniformFrame();
            }
            frameState.openScope(opened, gl, contextValid, startEpoch);
            if (frameState.invalidationEpoch() != startEpoch || frameState.isClosed() || retired) {
                frameState.invalidateActiveFrame();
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
     * Flushes deferred checkpoints at frame exit by executing one real {@code glGetError()} query.
     *
     * @param scope scope token returned by {@link #begin(Object)}
     */
    public void end(final long scope) {
        final Thread current = Thread.currentThread();
        if (!frameState.isOwnedScope(current, scope)) {
            return;
        }
        final Object gl = frameState.frameGl();
        GlFrameLifecycleHooks.endShaderUniformFrame();
        frameState.clearActive();
        if (!frameState.isClosed() && gl != null && frameState.hasDeferredQueries()) {
            try {
                final int observed = (int) deferredAccessors.glGetError().invokeExact(gl);
                frameState.recordDeferredFrame();
                GlFrameLifecycleHooks.observeUploadError(gl, observed);
                if (observed != 0) {
                    glErrors.incrementAndGet();
                    GlFrameLifecycleHooks.invalidateAllShaderUniforms();
                    frameState.reportDeferredError(deferredAccessors, observed);
                }
            } catch (Throwable queryFailure) {
                FatalErrors.rethrowIfFatal(queryFailure);
                frameState.armFailureReport(queryFailure);
                retire();
            }
            frameState.resetDeferredCheckpoints();
        }
        completedFrames.incrementAndGet();
        frameState.endScope(current, retired);
        GlFrameLifecycleHooks.notifyRenderFrameCompleted();
    }

    /**
     * Records a deferred error-check point inside an active frame, or requests inline fallback.
     *
     * @param gl JOGL {@code GL} instance observed at the shader checkpoint
     * @param context diagnostic label provided to {@code shader/A.a}
     * @param throwing whether the checkpoint requested throwing on nonzero error
     * @return {@code 0} when deferred, or {@link OptimizationProperties#DEFERRED_GL_ERROR_FALLBACK}
     */
    public int deferQuery(final Object gl, final String context, final boolean throwing) {
        if (!installed || retired) {
            frameState.recordFallback();
            return OptimizationProperties.DEFERRED_GL_ERROR_FALLBACK;
        }
        return frameState.deferQuery(Thread.currentThread(), gl, context, throwing);
    }

    /**
     * Returns and clears any pending throwable armed at frame exit for the calling thread.
     *
     * @return armed error exception or {@code null}
     */
    public Object consumeReport() {
        return frameState.consumeReport();
    }

    /**
     * Returns immutable scalar counters for diagnostics and admission tests.
     *
     * @return point-in-time counter snapshot
     */
    public Map<String, Long> statistics() {
        final Map<String, Long> result = new LinkedHashMap<>();
        result.put("active", installed && !frameState.isClosed() && !retired ? 1L : 0L);
        result.put("deferredReady", 1L);
        result.put("frames", frames.get());
        result.put("completedFrames", completedFrames.get());
        result.put("rejectedFrames", rejectedFrames.get());
        result.put("glErrors", glErrors.get());
        result.put("failures", failures.get());
        result.put("deferredChecks", frameState.deferredChecks());
        result.put("deferredFrames", frameState.deferredFrames());
        result.put("deferredErrors", frameState.deferredErrors());
        result.put("deferredThrows", frameState.deferredThrows());
        result.put("deferredFallbacks", frameState.deferredFallbacks());
        return Map.copyOf(result);
    }

    private void retire() {
        synchronized (lifecycleLock) {
            frameState.retire();
            GlFrameLifecycleHooks.invalidateUploads();
            GlFrameLifecycleHooks.invalidateAllShaderUniforms();
            retired = true;
            failures.incrementAndGet();
        }
    }

    @Override
    public void close() {
        synchronized (lifecycleLock) {
            GlFrameLifecycleHooks.endShaderUniformFrame();
            GlFrameLifecycleHooks.invalidateUploads();
            installed = false;
            frameState.close();
            final Properties properties = HostSlotRegistry.backingProperties();
            synchronized (properties) {
                callbacks.forEach((key, value) -> {
                    if (properties.get(key) == value) {
                        HostSlotRegistry.remove(properties, key);
                    }
                });
            }
        }
    }
}
