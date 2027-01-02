package dev.turboism.kernel.lifecycle;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.kernel.logging.KernelLogSink;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single bounded watcher for plugin generations that could not be cleaned up inside their
 * deadline.
 *
 * <p>A generation is retained while a lifecycle worker is still running it or admitted event
 * callbacks have not quiesced: its ClassLoader, scope and registrations must stay valid until the
 * work actually settles. This watcher only probes readiness — worker completion is tracked by the
 * task's {@code workerDone} future, never by Future cancellation — and dispatches the idempotent
 * reclaim step back onto the bounded lifecycle lane. It never invokes plugin code itself and never
 * drives two cleanup passes over the same generation concurrently.</p>
 */
public final class RetainedPluginGenerations {

    private static final long NANOS_PER_MILLI = 1_000_000L;

    private final PluginLifecycleLane lane;
    private final KernelLogSink log;
    private final long retryIntervalNanos;
    private final Object monitor = new Object();
    private final List<RetainedGeneration> entries = new ArrayList<>();
    private final Thread watcher;
    private boolean retired;
    private Runnable whenDrained;
    private boolean drainedFired;

    /**
     * Creates a retained-generations tracker.
     *
     * @param lane lifecycle lane
     * @param policy lifecycle bounds
     * @param log kernel log sink
     */
    public RetainedPluginGenerations(
            final PluginLifecycleLane lane, final LifecycleBounds policy, final KernelLogSink log) {
        this.lane = Objects.requireNonNull(lane, "lane");
        this.log = Objects.requireNonNull(log, "log");
        this.retryIntervalNanos = Objects.requireNonNull(policy, "policy")
                .retentionRetryInterval()
                .toNanos();
        watcher = new Thread(this::run, "turboism-plugin-retention");
        watcher.setDaemon(true);
        watcher.setContextClassLoader(RuntimeThreads.contextClassLoader(RetainedPluginGenerations.class));
        watcher.start();
    }

    /**
     * Tracks one generation whose cleanup could not finish within its deadline.
     *
     * @param generation readiness probes plus the idempotent reclaim step; the step runs on the
     *     lifecycle lane once the in-flight worker has exited, event callbacks have quiesced and
     *     admitted SDK calls have drained
     */
    public void retain(final RetainedGeneration generation) {
        Objects.requireNonNull(generation, "generation");
        synchronized (monitor) {
            entries.add(generation);
            monitor.notifyAll();
        }
        attachListeners(generation);
    }

    private void attachListeners(final RetainedGeneration generation) {
        final CompletableFuture<Void> inFlight = generation.inFlight;
        if (inFlight != null) {
            inFlight.whenComplete((ignored, error) -> signal());
        }
        if (generation.eventOwner != null) {
            generation.eventOwner.whenQuiesced(this::signal);
        }
        if (generation.guard != null) {
            generation.guard.onDrained(this::signal);
        }
    }

    private void signal() {
        synchronized (monitor) {
            monitor.notifyAll();
        }
    }

    /**
     * Returns the daemon watcher thread driving retained-generation reclaim attempts.
     *
     * @return watcher thread
     */
    public Thread watcherThread() {
        return watcher;
    }

    /**
     * Returns the number of currently retained plugin generations.
     *
     * @return retained generation count
     */
    public int retainedCount() {
        synchronized (monitor) {
            return entries.size();
        }
    }

    /**
     * Checks whether all retained generations other than {@code exceptId} are inert.
     *
     * @param exceptId plugin identifier to exclude from the check, or {@code null}
     * @return {@code true} when no retained generation other than {@code exceptId} can still
     *     run lifecycle work — a lane worker in flight, admitted event callbacks pending,
     *     undrained SDK calls, or cleanup stages a re-drive has not attempted yet. A
     *     generation retained solely because a disposal stage failed permanently reports
     *     itself dormant through {@link RetainedGeneration#dormant}: no code of it can still
     *     run, so it does not block the drain barrier the shell close waits behind.
     */
    public boolean drainedExcept(final String exceptId) {
        synchronized (monitor) {
            for (RetainedGeneration generation : entries) {
                if (generation.pluginId.equals(exceptId)) {
                    continue;
                }
                if (!inert(generation)) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * Non-blocking inertness probe; never runs plugin code. Unlike {@link #ready}, a retry
     * backoff does not make a generation "busy", but the {@code dormant} probe does:
     * in-flight-ness alone cannot prove a pending reclaim will not still execute plugin
     * stages, so a generation that has only idle probes left must say so explicitly.
     * Caller holds {@link #monitor}.
     */
    private boolean inert(final RetainedGeneration generation) {
        if (generation.cleanupRunning.get()) {
            return false;
        }
        final CompletableFuture<Void> inFlight = generation.inFlight;
        if (inFlight != null && !inFlight.isDone()) {
            return false;
        }
        if (generation.eventOwner != null && !eventQuiesced(generation.eventOwner)) {
            return false;
        }
        if (generation.guard != null && !generation.guard.drained()) {
            return false;
        }
        return generation.dormant.getAsBoolean();
    }

    /**
     * Retires the watcher: no more generations are expected to arrive. When the set is (or becomes)
     * empty the drain callback runs once — releasing the lane — and the watcher exits. Generations
     * that never quiesce keep the daemon watcher alive for the JVM's remaining life rather than
     * abandoning cleanup that could still complete.
     *
     * @param whenDrained callback invoked once all retained generations have drained
     */
    public void retire(final Runnable whenDrained) {
        synchronized (monitor) {
            retired = true;
            this.whenDrained = Objects.requireNonNull(whenDrained, "whenDrained");
            monitor.notifyAll();
        }
    }

    private void run() {
        while (true) {
            final RetainedGeneration ready;
            synchronized (monitor) {
                if (entries.isEmpty()) {
                    if (retired) {
                        fireDrainedOnce();
                        return;
                    }
                    if (!awaitSignal()) {
                        return;
                    }
                    continue;
                }
                ready = firstReady();
                if (ready == null) {
                    final long minBackoffNanos = minRemainingBackoffNanos();
                    if (minBackoffNanos == Long.MAX_VALUE) {
                        if (!awaitSignal()) {
                            return;
                        }
                    } else if (minBackoffNanos > 0L) {
                        if (!awaitBackoff(minBackoffNanos)) {
                            return;
                        }
                    }
                    continue;
                }
            }
            dispatch(ready);
        }
    }

    /** Caller holds {@link #monitor}. */
    private boolean awaitSignal() {
        try {
            monitor.wait();
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Caller holds {@link #monitor}. */
    private boolean awaitBackoff(final long remainingNanos) {
        final long waitMillis = remainingNanos / NANOS_PER_MILLI;
        final int waitNanos = (int) (remainingNanos % NANOS_PER_MILLI);
        try {
            monitor.wait(waitMillis, waitNanos);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void fireDrainedOnce() {
        if (drainedFired) {
            return;
        }
        drainedFired = true;
        final Runnable callback = whenDrained;
        if (callback != null) {
            try {
                callback.run();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                log.error("plugin-lifecycle", "Retained-generation drain callback failed safely", failure);
            }
        }
    }

    /** Caller holds {@link #monitor}. */
    private RetainedGeneration firstReady() {
        for (RetainedGeneration generation : entries) {
            if (ready(generation)) {
                return generation;
            }
        }
        return null;
    }

    /**
     * Computes the shortest remaining retry backoff across generations whose asynchronous
     * prerequisites are already satisfied. Returns {@link Long#MAX_VALUE} when no generation is
     * waiting solely on retry backoff. Caller holds {@link #monitor}.
     */
    private long minRemainingBackoffNanos() {
        final long now = System.nanoTime();
        long minRemaining = Long.MAX_VALUE;
        for (RetainedGeneration generation : entries) {
            if (!prerequisitesMet(generation)) {
                continue;
            }
            final long remaining = generation.nextAttemptNanos - now;
            if (remaining <= 0L) {
                return 0L;
            }
            if (remaining < minRemaining) {
                minRemaining = remaining;
            }
        }
        return minRemaining;
    }

    /** Non-blocking readiness probes; never runs plugin code. Caller holds {@link #monitor}. */
    private boolean ready(final RetainedGeneration generation) {
        return prerequisitesMet(generation) && System.nanoTime() - generation.nextAttemptNanos >= 0L;
    }

    /** Non-blocking asynchronous prerequisite probes. Caller holds {@link #monitor}. */
    private boolean prerequisitesMet(final RetainedGeneration generation) {
        if (generation.cleanupRunning.get()) {
            return false;
        }
        final CompletableFuture<Void> inFlight = generation.inFlight;
        if (inFlight != null && !inFlight.isDone()) {
            return false;
        }
        if (generation.eventOwner != null && !eventQuiesced(generation.eventOwner)) {
            return false;
        }
        return generation.guard == null || generation.guard.drained();
    }

    private boolean eventQuiesced(final dev.turboism.core.event.RuntimeEventBroker.Owner eventOwner) {
        return switch (eventOwner.lifecycle()) {
            case QUIESCED, CLOSED -> true;
            case CLOSING -> eventOwner.awaitQuiescence(Duration.ZERO);
            // ADMITTED/INITIALIZING/ENABLING/ACTIVE owners have not begun closing; retained
            // generations are fenced to CLOSING before they are tracked, so this is defensive.
            default -> false;
        };
    }

    private void dispatch(final RetainedGeneration generation) {
        if (!generation.cleanupRunning.compareAndSet(false, true)) {
            return;
        }
        final PluginLifecycleLane.Invocation<Boolean> invocation =
                lane.submitRetained(generation.pluginId, "retained-cleanup", generation.reclaim::call);
        if (invocation.rejected) {
            // Saturated lane: back off before this generation can be selected again, or the
            // watcher would busy-spin dispatching a task the queue keeps refusing.
            synchronized (monitor) {
                generation.nextAttemptNanos = System.nanoTime() + retryIntervalNanos;
                generation.cleanupRunning.set(false);
                monitor.notifyAll();
            }
            return;
        }
        generation.inFlight = invocation.workerDone;
        invocation.workerDone.whenComplete((ignored, error) -> signal());
        invocation.result.whenComplete((reclaimed, failure) -> {
            final boolean removed;
            synchronized (monitor) {
                generation.cleanupRunning.set(false);
                if (failure == null && Boolean.TRUE.equals(reclaimed)) {
                    entries.remove(generation);
                    removed = true;
                } else {
                    generation.nextAttemptNanos = System.nanoTime() + retryIntervalNanos;
                    removed = false;
                }
                monitor.notifyAll();
            }
            if (!removed && generation.guard != null && !generation.guard.drained()) {
                generation.guard.onDrained(this::signal);
            }
            if (removed) {
                log.info(generation.pluginId, "Retained plugin generation cleanup succeeded");
            } else if (failure != null) {
                log.error(generation.pluginId, "Retained plugin generation cleanup attempt failed safely", failure);
            }
        });
    }

    /**
     * One retained generation: probes that decide when cleanup may run again and the idempotent
     * reclaim step itself.
     */
    public static final class RetainedGeneration {
        final String pluginId;
        volatile CompletableFuture<Void> inFlight;
        final dev.turboism.core.event.RuntimeEventBroker.Owner eventOwner;
        final PluginGenerationGuard guard;
        final java.util.function.BooleanSupplier dormant;
        final Callable<Boolean> reclaim;
        final AtomicBoolean cleanupRunning = new AtomicBoolean();
        volatile long nextAttemptNanos;

        /**
         * Creates a retained-generation record.
         *
         * @param pluginId plugin identifier
         * @param inFlight workerDone of the lane task currently operating on this generation, or
         *     {@code null} when nothing is running; replaced by the watcher on each dispatch
         * @param eventOwner admitted event owner to quiesce before reclaim, or {@code null}
         * @param guard admission gate whose in-flight SDK calls must drain, or {@code null}
         * @param dormant {@code true} only when the next reclaim pass can no longer execute
         *     lifecycle or plugin stages — every plugin-code-bearing stage already attempted —
         *     so a still-retained generation is inert rather than merely idle between re-drives
         * @param reclaim idempotent cleanup step run on the lifecycle lane; {@code true} reclaims
         *     the generation and removes it, {@code false} keeps it retained for a later attempt
         */
        public RetainedGeneration(
                final String pluginId,
                final CompletableFuture<Void> inFlight,
                final dev.turboism.core.event.RuntimeEventBroker.Owner eventOwner,
                final PluginGenerationGuard guard,
                final java.util.function.BooleanSupplier dormant,
                final Callable<Boolean> reclaim) {
            this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
            this.inFlight = inFlight;
            this.eventOwner = eventOwner;
            this.guard = guard;
            this.dormant = Objects.requireNonNull(dormant, "dormant");
            this.reclaim = Objects.requireNonNull(reclaim, "reclaim");
            this.nextAttemptNanos = System.nanoTime();
        }
    }
}
