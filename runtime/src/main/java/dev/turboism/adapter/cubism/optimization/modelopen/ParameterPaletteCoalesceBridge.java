package dev.turboism.adapter.cubism.optimization.modelopen;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Coalesces redundant post-load Parameter Palette structure rebuild bursts on the Swing EDT while
 * preserving immediate execution during interactive non-structural edits.
 */
public final class ParameterPaletteCoalesceBridge {

    private static final int MAX_TRACKED_CONTROLLERS = 32;

    private static final ThreadLocal<Boolean> DIRECT_FLUSH_ACTIVE = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final ThreadLocal<Boolean> FORCE_ARG_OVERRIDE = new ThreadLocal<>();

    private static final Object LOCK = new Object();
    private static final AtomicInteger ACTIVE_LOAD_DEPTH = new AtomicInteger();
    private static final Map<Object, PendingTarget> PENDING_TARGETS = new LinkedHashMap<>();

    private static volatile boolean postLoadFlushPending;
    private static boolean flushScheduled;
    private static Consumer<Boolean> testUpdateManagerExecutor;

    private ParameterPaletteCoalesceBridge() {}

    /**
     * Marks entry into document loading so intermediate parameter rebuilds batch until load completes.
     */
    public static void beginDocumentLoad() {
        synchronized (LOCK) {
            ACTIVE_LOAD_DEPTH.incrementAndGet();
            postLoadFlushPending = false;
        }
    }

    /**
     * Marks completion of document loading, releases all retained off-heap texture buffers
     * (pre-packed RGBA cache, direct buffer pool, and transient fallback buffer) when the
     * outermost load completes, and posts a single EDT flush for queued Parameter Palette updates.
     */
    public static void endDocumentLoad() {
        final boolean outermostCompleted;
        synchronized (LOCK) {
            final int remainingDepth = ACTIVE_LOAD_DEPTH.updateAndGet(depth -> depth > 0 ? depth - 1 : 0);
            outermostCompleted = remainingDepth == 0;
            if (outermostCompleted && !PENDING_TARGETS.isEmpty()) {
                postLoadFlushPending = true;
                scheduleEdtFlushLocked();
            }
        }
        if (outermostCompleted) {
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    /**
     * Returns whether the current thread is executing an internal coalesced flush directly.
     *
     * @return {@code true} when running the direct un-delayed controller rebuild
     */
    public static boolean isDirectFlushActive() {
        return Boolean.TRUE.equals(DIRECT_FLUSH_ACTIVE.get());
    }

    /**
     * Returns the effective {@code forceStructure} boolean for an internal direct flush invocation.
     *
     * @param originalArg bytecode argument passed on the bypassed branch
     * @return coalesced force flag during flush, or {@code originalArg} otherwise
     */
    public static boolean effectiveForceArgument(final boolean originalArg) {
        final Boolean override = FORCE_ARG_OVERRIDE.get();
        return override != null ? override.booleanValue() : originalArg;
    }

    /**
     * Intercepts {@code CEUpdateManager.updateParameter(boolean)} to coalesce burst rebuilds on the
     * EDT during document load or rapid structural updates.
     *
     * @param updateManager host {@code CEUpdateManager} instance (or test harness double)
     * @param forceStructure whether full structure rebuild was requested
     * @return {@code true} if handled/queued by the coalescer; {@code false} to execute synchronously
     */
    public static boolean tryInterceptUpdateParameter(final Object updateManager, final boolean forceStructure) {
        if (updateManager == null || isDirectFlushActive()) {
            return false;
        }
        if (!forceStructure && !isCoalescingWindowActive()) {
            return false;
        }
        synchronized (LOCK) {
            final int loadDepth = ACTIVE_LOAD_DEPTH.get();
            if (!forceStructure && loadDepth == 0 && !postLoadFlushPending) {
                return false;
            }
            enqueueTargetLocked(updateManager, TargetKind.UPDATE_MANAGER, forceStructure);
            if (loadDepth == 0) {
                scheduleEdtFlushLocked();
            }
        }
        return true;
    }

    /**
     * Intercepts direct Parameter Palette controller update calls inside coalesced listener paths.
     *
     * @param controller host palette controller instance ({@code k}, {@code m}, or {@code s})
     * @param forceStructure whether full structure rebuild was requested
     * @return {@code true} if deferred into the post-load EDT flush; {@code false} to execute immediately
     */
    public static boolean tryDeferControllerUpdate(final Object controller, final boolean forceStructure) {
        if (controller == null || isDirectFlushActive() || !isCoalescingWindowActive()) {
            return false;
        }
        synchronized (LOCK) {
            final int loadDepth = ACTIVE_LOAD_DEPTH.get();
            if (loadDepth == 0 && !postLoadFlushPending) {
                return false;
            }
            enqueueTargetLocked(controller, TargetKind.CONTROLLER, forceStructure);
            if (loadDepth == 0) {
                scheduleEdtFlushLocked();
            }
        }
        return true;
    }

    /**
     * Flushes all currently pending coalesced updates synchronously on the caller/EDT thread.
     */
    public static void flushNow() {
        final PendingTarget[] targets;
        synchronized (LOCK) {
            flushScheduled = false;
            postLoadFlushPending = false;
            if (PENDING_TARGETS.isEmpty()) {
                return;
            }
            targets = PENDING_TARGETS.values().toArray(new PendingTarget[0]);
            PENDING_TARGETS.clear();
        }
        dispatchTargets(targets);
    }

    static boolean isCoalescingWindowActive() {
        return ACTIVE_LOAD_DEPTH.get() > 0 || postLoadFlushPending;
    }

    static int activeLoadDepthForTest() {
        return ACTIVE_LOAD_DEPTH.get();
    }

    static void resetForTest(final Consumer<Boolean> executor) {
        synchronized (LOCK) {
            flushScheduled = false;
            postLoadFlushPending = false;
            PENDING_TARGETS.clear();
            ACTIVE_LOAD_DEPTH.set(0);
            testUpdateManagerExecutor = executor;
        }
    }

    private static void enqueueTargetLocked(final Object target, final TargetKind kind, final boolean force) {
        pruneCollectedTargetsLocked();
        final IdentityKey key = new IdentityKey(target);
        final PendingTarget existing = PENDING_TARGETS.get(key);
        if (existing != null) {
            existing.forceStructure |= force;
            return;
        }
        if (PENDING_TARGETS.size() >= MAX_TRACKED_CONTROLLERS) {
            final Iterator<Object> it = PENDING_TARGETS.keySet().iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        PENDING_TARGETS.put(key, new PendingTarget(target, kind, force));
    }

    private static void pruneCollectedTargetsLocked() {
        PENDING_TARGETS.entrySet().removeIf(entry -> ((IdentityKey) entry.getKey()).ref.get() == null);
    }

    private static void scheduleEdtFlushLocked() {
        if (flushScheduled) {
            return;
        }
        flushScheduled = true;
        SwingUtilities.invokeLater(ParameterPaletteCoalesceBridge::runScheduledEdtFlush);
    }

    private static void runScheduledEdtFlush() {
        final PendingTarget[] targets;
        synchronized (LOCK) {
            flushScheduled = false;
            if (ACTIVE_LOAD_DEPTH.get() > 0) {
                return;
            }
            postLoadFlushPending = false;
            if (PENDING_TARGETS.isEmpty()) {
                return;
            }
            targets = PENDING_TARGETS.values().toArray(new PendingTarget[0]);
            PENDING_TARGETS.clear();
        }
        dispatchTargets(targets);
    }

    private static void dispatchTargets(final PendingTarget[] targets) {
        for (final PendingTarget pending : targets) {
            final Object target = pending.ref.get();
            if (target == null) {
                continue;
            }
            final boolean force = pending.forceStructure;
            if (pending.kind == TargetKind.UPDATE_MANAGER && testUpdateManagerExecutor != null) {
                invokeDirectWithFlags(() -> testUpdateManagerExecutor.accept(force), force);
                continue;
            }
            try {
                if (pending.kind == TargetKind.UPDATE_MANAGER) {
                    final var method = HostHandleBinder.publicMethod(
                            target.getClass(), hostSymbol("updateManager.updateParameter"), boolean.class);
                    invokeDirectWithFlags(
                            () -> {
                                try {
                                    HostHandleBinder.invokeMethod(method, target, force);
                                } catch (final IllegalAccessException | InvocationTargetException failure) {
                                    throw new IllegalStateException(failure);
                                }
                            },
                            force);
                } else {
                    final var method = HostHandleBinder.publicMethod(
                            target.getClass(), OptimizationModelHostNames.TARGET_METHOD_A, boolean.class);
                    invokeDirectWithFlags(
                            () -> {
                                try {
                                    HostHandleBinder.invokeMethod(method, target, force);
                                } catch (final IllegalAccessException | InvocationTargetException failure) {
                                    throw new IllegalStateException(failure);
                                }
                            },
                            force);
                }
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }

    private static void invokeDirectWithFlags(final Runnable action, final boolean force) {
        final Boolean prevDirect = DIRECT_FLUSH_ACTIVE.get();
        final Boolean prevForce = FORCE_ARG_OVERRIDE.get();
        DIRECT_FLUSH_ACTIVE.set(Boolean.TRUE);
        FORCE_ARG_OVERRIDE.set(Boolean.valueOf(force));
        try {
            action.run();
        } finally {
            DIRECT_FLUSH_ACTIVE.set(prevDirect);
            if (prevForce == null) {
                FORCE_ARG_OVERRIDE.remove();
            } else {
                FORCE_ARG_OVERRIDE.set(prevForce);
            }
        }
    }

    private enum TargetKind {
        UPDATE_MANAGER,
        CONTROLLER
    }

    private static final class PendingTarget {
        final WeakReference<Object> ref;
        final TargetKind kind;
        boolean forceStructure;

        PendingTarget(final Object target, final TargetKind kind, final boolean forceStructure) {
            this.ref = new WeakReference<>(target);
            this.kind = kind;
            this.forceStructure = forceStructure;
        }
    }

    private static final class IdentityKey {
        final WeakReference<Object> ref;
        final int identityHash;

        IdentityKey(final Object target) {
            this.ref = new WeakReference<>(target);
            this.identityHash = System.identityHashCode(target);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof IdentityKey other)) {
                return false;
            }
            final Object self = ref.get();
            return self != null && self == other.ref.get();
        }
    }
}
