package dev.turboism.adapter.cubism.optimization;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Shared lock-free per-frame deferred GL error state for standalone and uniform-location bridges.
 *
 * <p>Coordinates single-active-scope ownership via an {@link AtomicReference} owner CAS and a
 * monotonic invalidation epoch, caches an immutable {@code Object[3]} fast-path snapshot pair per
 * {@code (owner, gl)} identity to eliminate per-frame heap allocations, and isolates armed frame-end
 * error reports in a {@link ThreadLocal} guarded by an instance-level {@code closed} flag so
 * terminated threads are never strongly retained.</p>
 */
public final class DeferredGlFrameState {

    private static final class SnapshotCache {
        final Object gl;
        final Object[] nonThrowSnapshot;
        final Object[] throwSnapshot;

        SnapshotCache(final Thread owner, final Object gl) {
            this.gl = gl;
            this.nonThrowSnapshot = new Object[] {owner, gl, null};
            this.throwSnapshot = new Object[] {owner, gl, Boolean.TRUE};
        }
    }

    private final AtomicReference<Object[]> deferredActive = new AtomicReference<>();
    private final AtomicReference<Thread> activeOwner = new AtomicReference<>();
    private final AtomicLong tokenSequence = new AtomicLong();
    private final AtomicLong invalidationEpoch = new AtomicLong();
    private final ThreadLocal<Throwable> deferredReports = new ThreadLocal<>();
    private final AtomicInteger pendingReports = new AtomicInteger();

    private final AtomicLong deferredChecks = new AtomicLong();
    private final AtomicLong deferredFrames = new AtomicLong();
    private final AtomicLong deferredErrors = new AtomicLong();
    private final AtomicLong deferredThrows = new AtomicLong();
    private final AtomicLong deferredFallbacks = new AtomicLong();

    private volatile ThreadLocal<SnapshotCache> snapshotCache = new ThreadLocal<>();
    private volatile boolean closed;
    private volatile boolean frameContextValid;
    private volatile Object frameGl;
    private volatile long token;
    private volatile long frameEpoch;

    private int deferredQueries;
    private String deferredContext;
    private boolean deferredThrowSite;

    /** Creates an empty deferred frame state with no active owner or cached snapshots. */
    public DeferredGlFrameState() {}

    /**
     * Returns the published {@link AtomicReference} holding the inline fast-path {@code Object[3]}
     * snapshot ({@code {ownerThread, frameGl, throwArmed}}).
     *
     * @return published active-state reference
     */
    public AtomicReference<Object[]> activeSlot() {
        return deferredActive;
    }

    /** Clears the published inline fast-path snapshot immediately. */
    public void clearActive() {
        deferredActive.set(null);
    }

    /**
     * Attempts to acquire exclusive ownership of the single active outer render scope.
     *
     * @param owner calling render thread
     * @return {@code true} if {@code owner} acquired the outer scope; {@code false} if already active
     */
    public boolean tryBegin(final Thread owner) {
        return !closed && activeOwner.compareAndSet(null, owner);
    }

    /**
     * Releases an in-progress scope acquisition that failed before opening a frame token.
     *
     * @param owner calling render thread
     */
    public void abortBegin(final Thread owner) {
        deferredActive.set(null);
        frameContextValid = false;
        frameGl = null;
        token = 0L;
        deferredQueries = 0;
        deferredContext = null;
        deferredThrowSite = false;
        activeOwner.compareAndSet(owner, null);
    }

    /**
     * Returns the next non-zero monotonically increasing scope token.
     *
     * @return non-zero scope token
     */
    public long nextToken() {
        long next = tokenSequence.incrementAndGet();
        if (next == 0L) {
            next = tokenSequence.incrementAndGet();
        }
        return next;
    }

    /**
     * Returns the current invalidation epoch for lock-free concurrent invalidation detection.
     *
     * @return monotonic invalidation epoch
     */
    public long invalidationEpoch() {
        return invalidationEpoch.get();
    }

    /**
     * Advances the invalidation epoch, invalidates any active frame context, and clears the inline
     * fast-path slot.
     */
    public void invalidateActiveFrame() {
        invalidationEpoch.incrementAndGet();
        frameContextValid = false;
        deferredActive.set(null);
    }

    /**
     * Publishes the opened frame scope metadata after {@link #tryBegin(Thread)} succeeded.
     *
     * @param scopeToken non-zero scope token
     * @param gl frame {@code GL} instance, or {@code null}
     * @param contextValid whether the frame context passed admission checks
     * @param startEpoch invalidation epoch sampled before context checks
     */
    public void openScope(final long scopeToken, final Object gl, final boolean contextValid, final long startEpoch) {
        this.frameEpoch = startEpoch;
        this.frameGl = gl;
        this.frameContextValid = contextValid;
        this.deferredQueries = 0;
        this.deferredContext = null;
        this.deferredThrowSite = false;
        this.token = scopeToken;
    }

    /**
     * Returns whether {@code caller} currently owns the active render scope matching {@code scope}.
     *
     * @param caller calling thread
     * @param scope scope token passed to {@code end(long)}
     * @return {@code true} when {@code caller} owns {@code scope}
     */
    public boolean isOwnedScope(final Thread caller, final long scope) {
        return scope != 0L && activeOwner.get() == caller && scope == token;
    }

    /**
     * Returns whether {@code caller} currently owns the active outer render scope.
     *
     * @param caller calling thread
     * @return {@code true} when {@code caller} is the active owner
     */
    public boolean isActiveOwner(final Thread caller) {
        return activeOwner.get() == caller;
    }

    /**
     * Returns whether any thread currently owns an active outer render scope.
     *
     * @return {@code true} when an outer scope is active
     */
    public boolean hasActiveOwner() {
        return activeOwner.get() != null;
    }

    /**
     * Returns whether the current frame has not been invalidated since it opened.
     *
     * @return {@code true} when {@link #invalidationEpoch()} still matches the frame's opening epoch
     */
    public boolean isEpochCurrent() {
        return invalidationEpoch.get() == frameEpoch;
    }

    /**
     * Returns whether {@code caller} owns a valid active frame bound to exact {@code gl}.
     *
     * @param caller calling thread
     * @param gl JOGL {@code GL} instance
     * @return {@code true} when the active frame is valid and matches {@code caller} and {@code gl}
     */
    public boolean isActiveContext(final Thread caller, final Object gl) {
        return !closed
                && frameContextValid
                && activeOwner.get() == caller
                && frameGl == gl
                && token != 0L
                && invalidationEpoch.get() == frameEpoch;
    }

    /**
     * Returns the {@code GL} instance bound to the currently active frame, or {@code null}.
     *
     * @return active frame {@code GL} instance
     */
    public Object frameGl() {
        return frameGl;
    }

    /**
     * Returns whether at least one deferred error-check checkpoint was recorded in the active frame.
     *
     * @return {@code true} when frame-end {@code glGetError()} flush is required
     */
    public boolean hasDeferredQueries() {
        return deferredQueries > 0;
    }

    /** Resets per-frame deferred checkpoint tracking fields. */
    public void resetDeferredCheckpoints() {
        deferredQueries = 0;
        deferredContext = null;
        deferredThrowSite = false;
    }

    /**
     * Completes and releases the active frame scope owned by {@code caller}.
     *
     * @param caller owning thread
     * @param clearSnapshots whether to drop cached {@code Object[3]} snapshots (e.g. when closed or retired)
     */
    public void endScope(final Thread caller, final boolean clearSnapshots) {
        deferredActive.set(null);
        deferredQueries = 0;
        deferredContext = null;
        deferredThrowSite = false;
        frameContextValid = false;
        frameGl = null;
        token = 0L;
        if (clearSnapshots || closed) {
            clearCachedSnapshots();
        }
        activeOwner.compareAndSet(caller, null);
    }

    /**
     * Records a deferred error-check checkpoint for the active frame and publishes a reused
     * immutable {@code Object[3]} snapshot, or requests inline fallback on out-of-scope or
     * concurrently invalidated frames.
     *
     * @param caller calling thread
     * @param gl JOGL {@code GL} instance observed at the shader checkpoint
     * @param context diagnostic label provided to the shader helper
     * @param throwing whether the checkpoint requested throwing on nonzero error
     * @return {@code 0} when deferred, or {@link OptimizationProperties#DEFERRED_GL_ERROR_FALLBACK}
     */
    public int deferQuery(final Thread caller, final Object gl, final String context, final boolean throwing) {
        final long expectedEpoch = frameEpoch;
        if (closed
                || !frameContextValid
                || activeOwner.get() != caller
                || gl != frameGl
                || token == 0L
                || invalidationEpoch.get() != expectedEpoch) {
            deferredFallbacks.incrementAndGet();
            return OptimizationProperties.DEFERRED_GL_ERROR_FALLBACK;
        }
        final int previousQueries = deferredQueries;
        final String previousContext = deferredContext;
        final boolean previousThrowSite = deferredThrowSite;

        final int nextQueries = previousQueries + 1;
        final String nextContext;
        final boolean nextThrowSite;
        if (nextQueries == 1) {
            nextContext = context;
            nextThrowSite = throwing;
        } else if (throwing && !previousThrowSite) {
            nextContext = context;
            nextThrowSite = true;
        } else {
            nextContext = previousContext;
            nextThrowSite = previousThrowSite;
        }
        deferredQueries = nextQueries;
        deferredContext = nextContext;
        deferredThrowSite = nextThrowSite;

        final ThreadLocal<SnapshotCache> cacheSlot = snapshotCache;
        if (cacheSlot == null) {
            deferredQueries = previousQueries;
            deferredContext = previousContext;
            deferredThrowSite = previousThrowSite;
            deferredFallbacks.incrementAndGet();
            return OptimizationProperties.DEFERRED_GL_ERROR_FALLBACK;
        }
        SnapshotCache cache = cacheSlot.get();
        if (cache == null || cache.gl != gl) {
            cache = new SnapshotCache(caller, gl);
            cacheSlot.set(cache);
        }
        final Object[] snapshot = nextThrowSite ? cache.throwSnapshot : cache.nonThrowSnapshot;
        deferredActive.set(snapshot);

        // Dekker store-load barrier: ensure concurrent invalidation/retire/close cannot leave a stale snapshot active.
        if (closed || !frameContextValid || invalidationEpoch.get() != expectedEpoch) {
            deferredActive.set(null);
            deferredQueries = previousQueries;
            deferredContext = previousContext;
            deferredThrowSite = previousThrowSite;
            if (closed) {
                clearCachedSnapshots();
            }
            deferredFallbacks.incrementAndGet();
            return OptimizationProperties.DEFERRED_GL_ERROR_FALLBACK;
        }
        deferredChecks.incrementAndGet();
        return 0;
    }

    /** Records an inline fallback decision made before delegating to {@link #deferQuery}. */
    public void recordFallback() {
        deferredFallbacks.incrementAndGet();
    }

    /** Increments the count of frames that executed a real frame-end deferred {@code glGetError()}. */
    public void recordDeferredFrame() {
        deferredFrames.incrementAndGet();
    }

    /**
     * Logs and optionally arms a host-equivalent report for a nonzero frame-end GL error.
     *
     * @param accessors host error logger and {@code GLException} accessors, or {@code null}
     * @param observed nonzero OpenGL error code
     */
    public void reportDeferredError(final DeferredGlErrorAccessors accessors, final int observed) {
        if (observed == 0) {
            return;
        }
        deferredErrors.incrementAndGet();
        final Throwable report =
                DeferredGlErrorReporter.buildReport(accessors, observed, deferredContext, deferredThrowSite);
        if (report != null) {
            armReport(report);
        }
    }

    /**
     * Arms an unexpected frame-end query failure so the host frame exit rethrows it unchanged.
     *
     * @param queryFailure throwable thrown by the frame-end {@code glGetError()} invocation
     */
    public void armFailureReport(final Throwable queryFailure) {
        Objects.requireNonNull(queryFailure, "queryFailure");
        armReport(queryFailure);
    }

    private void armReport(final Throwable report) {
        if (closed) {
            return;
        }
        final Throwable prior = deferredReports.get();
        deferredReports.set(report);
        if (prior == null) {
            pendingReports.incrementAndGet();
        }
        if (closed) {
            final Throwable armed = deferredReports.get();
            deferredReports.remove();
            if (armed != null) {
                pendingReports.decrementAndGet();
            }
            return;
        }
        deferredThrows.incrementAndGet();
    }

    /** Clears any unconsumed report for the calling thread without locking or allocating in steady state. */
    public void clearCurrentThreadReport() {
        if (pendingReports.get() == 0) {
            return;
        }
        final Throwable existing = deferredReports.get();
        deferredReports.remove();
        if (existing != null) {
            pendingReports.decrementAndGet();
        }
    }

    /**
     * Returns and clears any pending throwable armed for the calling thread.
     *
     * @return armed error throwable, or {@code null}
     */
    public Throwable consumeReport() {
        if (pendingReports.get() == 0) {
            return null;
        }
        final Throwable report = deferredReports.get();
        deferredReports.remove();
        if (report != null) {
            pendingReports.decrementAndGet();
        }
        return closed ? null : report;
    }

    /** Clears cached snapshots and invalidates active deferral on bridge retirement. */
    public void retire() {
        invalidationEpoch.incrementAndGet();
        frameContextValid = false;
        deferredActive.set(null);
        clearCachedSnapshots();
    }

    /** Marks the state closed, clears cached snapshots, and disarms any pending report on the calling thread. */
    public void close() {
        closed = true;
        invalidationEpoch.incrementAndGet();
        frameContextValid = false;
        deferredActive.set(null);
        clearCachedSnapshots();
        frameGl = null;
        token = 0L;
        activeOwner.set(null);
        clearCurrentThreadReport();
    }

    private void clearCachedSnapshots() {
        final ThreadLocal<SnapshotCache> prior = snapshotCache;
        if (prior != null) {
            prior.remove();
            snapshotCache = null;
        }
    }

    /**
     * Returns whether {@link #close()} has been invoked.
     *
     * @return {@code true} when this state has been closed
     */
    public boolean isClosed() {
        return closed;
    }

    /**
     * Returns total deferred checkpoints recorded.
     *
     * @return count of deferred error-check checkpoints
     */
    public long deferredChecks() {
        return deferredChecks.get();
    }

    /**
     * Returns total frames that executed a real frame-end deferred {@code glGetError()}.
     *
     * @return count of frames flushed with a deferred error check
     */
    public long deferredFrames() {
        return deferredFrames.get();
    }

    /**
     * Returns total nonzero deferred GL errors observed at frame end.
     *
     * @return count of nonzero deferred GL errors
     */
    public long deferredErrors() {
        return deferredErrors.get();
    }

    /**
     * Returns total frame-end throwables armed for rethrow.
     *
     * @return count of armed frame-end throwables
     */
    public long deferredThrows() {
        return deferredThrows.get();
    }

    /**
     * Returns total checkpoints that fell back to inline {@code glGetError()}.
     *
     * @return count of inline fallback checkpoints
     */
    public long deferredFallbacks() {
        return deferredFallbacks.get();
    }
}
