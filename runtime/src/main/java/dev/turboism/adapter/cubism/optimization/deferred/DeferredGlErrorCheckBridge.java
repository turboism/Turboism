package dev.turboism.adapter.cubism.optimization.deferred;

import dev.turboism.adapter.cubism.optimization.DeferredGlErrorAccessors;
import dev.turboism.adapter.cubism.optimization.DeferredGlErrorReporter;
import dev.turboism.adapter.cubism.optimization.GlFrameLifecycleHooks;
import dev.turboism.adapter.cubism.optimization.OptimizationProperties;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicReference;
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
    private final AtomicReference<Object[]> deferredActive = new AtomicReference<>();
    private final Map<Thread, Throwable> deferredReports = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<String, Object> callbacks = new LinkedHashMap<>();

    private boolean installed;
    private boolean closed;
    private boolean retired;
    private boolean frameContextValid;
    private Thread frameOwner;
    private Object frameGl;
    private long nextToken;
    private long token;
    private long frames;
    private long completedFrames;
    private long rejectedFrames;
    private long glErrors;
    private long failures;
    private long deferredChecks;
    private long deferredFrames;
    private long deferredErrors;
    private long deferredThrows;
    private long deferredFallbacks;
    private int deferredQueries;
    private String deferredContext;
    private boolean deferredThrowSite;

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
                Class.forName(HOST_GL_IMPL, false, loader));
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
            callbacks.put(OptimizationProperties.DEFERRED_GL_ERROR_ACTIVE_PROPERTY, deferredActive);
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
    public synchronized void install() {
        if (closed || retired) {
            throw new IllegalStateException("deferred error bridge is closed or retired");
        }
        if (installed) {
            return;
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            for (final String key : callbacks.keySet()) {
                if (properties.containsKey(key)) {
                    throw new IllegalStateException("deferred error callback slot occupied: " + key);
                }
            }
            deferredActive.set(null);
            properties.putAll(callbacks);
            installed = true;
        }
    }

    /**
     * Opens one frame render scope; returns zero when already inside an active scope or inactive.
     *
     * @param frame Cubism frame argument passed to {@code SGFramework/g.render3d}
     * @return non-zero token matching the subsequent {@link #end(long)}, or {@code 0L}
     */
    public synchronized long begin(final Object frame) {
        if (!installed || closed || retired || token != 0L) {
            // Preserve the outer render scope on concurrent or re-entrant render3d calls.
            return 0L;
        }
        // Clear any unconsumed report from a previously aborted frame on this thread before opening a new scope.
        deferredReports.remove(Thread.currentThread());
        deferredActive.set(null);
        try {
            final Object gl = (Object) frameToGl.invokeExact(frame);
            final Object context = gl == null ? null : (Object) glToContext.invokeExact(gl);
            final boolean contextValid = context != null
                    && DeferredGlErrorCheckTransformer.enabledByPreference()
                    && (supportedGlType == null || gl.getClass() == supportedGlType)
                    && (boolean) contextCreated.invokeExact(context)
                    && context == (Object) currentContext.invokeExact();
            long opened = ++nextToken;
            if (opened == 0L) {
                opened = ++nextToken;
            }
            frames++;
            if (!contextValid) {
                rejectedFrames++;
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
            token = opened;
            frameOwner = Thread.currentThread();
            frameGl = gl;
            frameContextValid = contextValid;
            deferredQueries = 0;
            deferredContext = null;
            deferredThrowSite = false;
            return opened;
        } catch (Throwable problem) {
            FatalErrors.rethrowIfFatal(problem);
            retire();
            return 0L;
        }
    }

    /**
     * Flushes deferred checkpoints at frame exit by executing one real {@code glGetError()} query.
     *
     * @param scope scope token returned by {@link #begin(Object)}
     */
    public synchronized void end(final long scope) {
        if (frameOwner != Thread.currentThread() || scope == 0L || scope != token) {
            return;
        }
        GlFrameLifecycleHooks.endShaderUniformFrame();
        deferredActive.set(null);
        if (deferredQueries > 0) {
            try {
                final int observed = (int) deferredAccessors.glGetError().invokeExact(frameGl);
                deferredFrames++;
                GlFrameLifecycleHooks.observeUploadError(frameGl, observed);
                if (observed != 0) {
                    glErrors++;
                    deferredErrors++;
                    GlFrameLifecycleHooks.invalidateAllShaderUniforms();
                    final Throwable report = DeferredGlErrorReporter.buildReport(
                            deferredAccessors, observed, deferredContext, deferredThrowSite);
                    if (report != null) {
                        deferredReports.put(Thread.currentThread(), report);
                        deferredThrows++;
                    }
                }
            } catch (Throwable queryFailure) {
                FatalErrors.rethrowIfFatal(queryFailure);
                deferredReports.put(Thread.currentThread(), queryFailure);
                deferredThrows++;
                retire();
            }
            deferredQueries = 0;
            deferredContext = null;
            deferredThrowSite = false;
        }
        completedFrames++;
        frameOwner = null;
        frameGl = null;
        frameContextValid = false;
        token = 0L;
    }

    /**
     * Records a deferred error-check point inside an active frame, or requests inline fallback.
     *
     * @param gl JOGL {@code GL} instance observed at the shader checkpoint
     * @param context diagnostic label provided to {@code shader/A.a}
     * @param throwing whether the checkpoint requested throwing on nonzero error
     * @return {@code 0} when deferred, or {@link OptimizationProperties#DEFERRED_GL_ERROR_FALLBACK}
     */
    public synchronized int deferQuery(final Object gl, final String context, final boolean throwing) {
        if (!installed
                || closed
                || retired
                || !frameContextValid
                || frameOwner != Thread.currentThread()
                || gl != frameGl
                || token == 0L) {
            deferredFallbacks++;
            return OptimizationProperties.DEFERRED_GL_ERROR_FALLBACK;
        }
        deferredChecks++;
        deferredQueries++;
        if (deferredQueries == 1) {
            deferredContext = context;
            deferredThrowSite = throwing;
        } else if (throwing && !deferredThrowSite) {
            deferredContext = context;
            deferredThrowSite = true;
        }
        // Enable inline fast-path deferral after the first checkpoint opens this frame.
        deferredActive.set(new Object[] {frameOwner, frameGl, deferredThrowSite ? Boolean.TRUE : null});
        return 0;
    }

    /**
     * Returns and clears any pending throwable armed at frame exit for the calling thread.
     *
     * @return armed error exception or {@code null}
     */
    public synchronized Object consumeReport() {
        return deferredReports.remove(Thread.currentThread());
    }

    /**
     * Returns immutable scalar counters for diagnostics and admission tests.
     *
     * @return point-in-time counter snapshot
     */
    public synchronized Map<String, Long> statistics() {
        final Map<String, Long> result = new LinkedHashMap<>();
        result.put("active", installed && !closed && !retired ? 1L : 0L);
        result.put("deferredReady", 1L);
        result.put("frames", frames);
        result.put("completedFrames", completedFrames);
        result.put("rejectedFrames", rejectedFrames);
        result.put("glErrors", glErrors);
        result.put("failures", failures);
        result.put("deferredChecks", deferredChecks);
        result.put("deferredFrames", deferredFrames);
        result.put("deferredErrors", deferredErrors);
        result.put("deferredThrows", deferredThrows);
        result.put("deferredFallbacks", deferredFallbacks);
        return Map.copyOf(result);
    }

    private void retire() {
        deferredActive.set(null);
        GlFrameLifecycleHooks.invalidateUploads();
        GlFrameLifecycleHooks.invalidateAllShaderUniforms();
        frameContextValid = false;
        retired = true;
        failures++;
    }

    @Override
    public synchronized void close() {
        GlFrameLifecycleHooks.endShaderUniformFrame();
        deferredActive.set(null);
        GlFrameLifecycleHooks.invalidateUploads();
        closed = true;
        installed = false;
        frameContextValid = false;
        frameOwner = null;
        frameGl = null;
        token = 0L;
        deferredQueries = 0;
        deferredContext = null;
        deferredThrowSite = false;
        deferredReports.clear();
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            callbacks.forEach((key, value) -> {
                if (properties.get(key) == value) {
                    properties.remove(key);
                }
            });
        }
    }
}
