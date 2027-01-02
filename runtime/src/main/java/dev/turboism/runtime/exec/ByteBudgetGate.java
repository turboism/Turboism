package dev.turboism.runtime.exec;

import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Pure event-driven byte-budget admission primitive backed by a fair {@link ReentrantLock} and
 * {@link Condition}.
 *
 * <p>Supports optional two-tier speculative-to-full budget promotion, oversized-request
 * anti-starvation drain, and optional single-slot exclusive admission tracking without timers or
 * polling loops. Deliberately free of {@code dev.turboism} imports so any package in
 * {@code :runtime} may reuse it without violating package boundaries.</p>
 */
public final class ByteBudgetGate {

    /** Minimum default heap-proportional byte budget (32 MiB). */
    public static final long MIN_DEFAULT_BUDGET_BYTES = 32L * 1024L * 1024L;

    /** Maximum default heap-proportional byte budget (192 MiB). */
    public static final long MAX_DEFAULT_BUDGET_BYTES = 192L * 1024L * 1024L;

    private static final long FALLBACK_MAX_HEAP_BYTES = 2L * 1024L * 1024L * 1024L;
    private static final int DEFAULT_BUDGET_HEAP_DIVISOR = 16;

    private final ReentrantLock lock = new ReentrantLock(true);
    private final Condition budgetChanged = lock.newCondition();
    private final long fullBudgetBytes;
    private final long speculativeBudgetBytes;
    private final long exclusiveBudgetDivisor;

    private long inFlightBytes;
    private long peakInFlightBytes;
    private int fullExclusiveWaiters;
    private int exclusiveInFlight;

    /**
     * Creates a single-tier byte-budget gate whose speculative budget equals {@code limitBytes}.
     *
     * @param limitBytes maximum concurrent in-flight bytes for normal requests; must be positive
     * @param exclusiveBudgetDivisor divisor applied to the active limit to determine whether an
     *     admitted request claims the single exclusive slot, or {@code 0} to disable exclusive
     *     tracking; must be non-negative
     * @throws IllegalArgumentException if {@code limitBytes <= 0} or
     *     {@code exclusiveBudgetDivisor < 0}
     */
    public ByteBudgetGate(final long limitBytes, final long exclusiveBudgetDivisor) {
        this(limitBytes, limitBytes, exclusiveBudgetDivisor);
    }

    /**
     * Creates a two-tier byte-budget gate supporting a tighter speculative cap that can be
     * atomically promoted to {@code fullBudgetBytes}.
     *
     * @param fullBudgetBytes full concurrent byte limit; must be positive
     * @param speculativeBudgetBytes tighter speculative byte limit; must be in
     *     {@code (0, fullBudgetBytes]}
     * @param exclusiveBudgetDivisor divisor applied to the active limit to determine whether an
     *     admitted request claims the single exclusive slot, or {@code 0} to disable exclusive
     *     tracking; must be non-negative
     * @throws IllegalArgumentException if any argument is outside its valid range
     */
    public ByteBudgetGate(
            final long fullBudgetBytes, final long speculativeBudgetBytes, final long exclusiveBudgetDivisor) {
        if (fullBudgetBytes <= 0L) {
            throw new IllegalArgumentException("fullBudgetBytes must be positive: " + fullBudgetBytes);
        }
        if (speculativeBudgetBytes <= 0L || speculativeBudgetBytes > fullBudgetBytes) {
            throw new IllegalArgumentException(
                    "speculativeBudgetBytes must be in (0, fullBudgetBytes]: " + speculativeBudgetBytes);
        }
        if (exclusiveBudgetDivisor < 0L) {
            throw new IllegalArgumentException(
                    "exclusiveBudgetDivisor must be non-negative: " + exclusiveBudgetDivisor);
        }
        this.fullBudgetBytes = fullBudgetBytes;
        this.speculativeBudgetBytes = speculativeBudgetBytes;
        this.exclusiveBudgetDivisor = exclusiveBudgetDivisor;
    }

    /**
     * Computes the default heap-proportional byte limit for the current JVM maximum heap size.
     *
     * @return clamped default byte budget in [{@link #MIN_DEFAULT_BUDGET_BYTES},
     *     {@link #MAX_DEFAULT_BUDGET_BYTES}]
     */
    public static long defaultLimitBytes() {
        return defaultLimitBytesForMaxHeap(Runtime.getRuntime().maxMemory());
    }

    /**
     * Computes the default heap-proportional byte limit for the specified maximum heap size using
     * {@code clamp(effectiveHeap / 16, 32 MiB, 192 MiB)}, falling back to a 2 GiB heap estimate
     * when {@code maxHeapBytes <= 0} or {@code maxHeapBytes == Long.MAX_VALUE}.
     *
     * @param maxHeapBytes reported maximum heap size in bytes
     * @return clamped default byte budget in [{@link #MIN_DEFAULT_BUDGET_BYTES},
     *     {@link #MAX_DEFAULT_BUDGET_BYTES}]
     */
    public static long defaultLimitBytesForMaxHeap(final long maxHeapBytes) {
        final long effectiveHeap =
                (maxHeapBytes <= 0L || maxHeapBytes == Long.MAX_VALUE) ? FALLBACK_MAX_HEAP_BYTES : maxHeapBytes;
        return clamp(effectiveHeap / DEFAULT_BUDGET_HEAP_DIVISOR, MIN_DEFAULT_BUDGET_BYTES, MAX_DEFAULT_BUDGET_BYTES);
    }

    /**
     * Creates a new speculative phase handle bound to this gate.
     *
     * @return a speculative phase handle starting under {@link #speculativeBudgetBytes()}
     */
    public BudgetPhase newSpeculativePhase() {
        return new BudgetPhase(this);
    }

    /**
     * Acquires a permit for {@code bytes} under the full budget, waiting interruptibly until
     * capacity is available.
     *
     * @param bytes estimated working-set bytes to reserve; values {@code <= 0} return
     *     {@link Permit#NOOP}
     * @return a scoped permit that must be released when the guarded work completes
     * @throws InterruptedException if the calling thread is interrupted while waiting
     */
    public Permit acquireInterruptibly(final long bytes) throws InterruptedException {
        return acquireInterruptibly(bytes, null);
    }

    /**
     * Acquires a permit for {@code bytes} under the active limit of {@code phase} (or the full
     * budget when {@code phase} is {@code null}), waiting interruptibly until capacity is
     * available.
     *
     * @param bytes estimated working-set bytes to reserve; values {@code <= 0} return
     *     {@link Permit#NOOP}
     * @param phase optional speculative phase handle created by this gate, or {@code null}
     * @return a scoped permit that must be released when the guarded work completes
     * @throws IllegalArgumentException if {@code phase} belongs to a different gate
     * @throws InterruptedException if the calling thread is interrupted while waiting
     */
    public Permit acquireInterruptibly(final long bytes, final BudgetPhase phase) throws InterruptedException {
        validatePhaseOwner(phase);
        if (bytes <= 0L) {
            return Permit.NOOP;
        }
        lock.lockInterruptibly();
        boolean countedFullExclusive = false;
        boolean acquired = false;
        try {
            if (bytes > fullBudgetBytes) {
                fullExclusiveWaiters++;
                countedFullExclusive = true;
            }
            while (!canAdmitLocked(bytes, phase, countedFullExclusive)) {
                budgetChanged.await();
            }
            final boolean exclusive = claimExclusiveLocked(bytes, phase);
            inFlightBytes += bytes;
            if (inFlightBytes > peakInFlightBytes) {
                peakInFlightBytes = inFlightBytes;
            }
            acquired = true;
            return new Permit(this, bytes, exclusive);
        } finally {
            if (countedFullExclusive) {
                fullExclusiveWaiters--;
                if (!acquired) {
                    budgetChanged.signalAll();
                }
            }
            lock.unlock();
        }
    }

    /**
     * Acquires a permit for {@code bytes} under the active limit of {@code phase} (or the full
     * budget when {@code phase} is {@code null}), waiting uninterruptibly until capacity is
     * available.
     *
     * @param bytes estimated working-set bytes to reserve; values {@code <= 0} return
     *     {@link Permit#NOOP}
     * @param phase optional speculative phase handle created by this gate, or {@code null}
     * @return a scoped permit that must be released when the guarded work completes
     * @throws IllegalArgumentException if {@code phase} belongs to a different gate
     */
    public Permit acquireUninterruptibly(final long bytes, final BudgetPhase phase) {
        validatePhaseOwner(phase);
        if (bytes <= 0L) {
            return Permit.NOOP;
        }
        lock.lock();
        boolean countedFullExclusive = false;
        boolean acquired = false;
        try {
            if (bytes > fullBudgetBytes) {
                fullExclusiveWaiters++;
                countedFullExclusive = true;
            }
            while (!canAdmitLocked(bytes, phase, countedFullExclusive)) {
                budgetChanged.awaitUninterruptibly();
            }
            final boolean exclusive = claimExclusiveLocked(bytes, phase);
            inFlightBytes += bytes;
            if (inFlightBytes > peakInFlightBytes) {
                peakInFlightBytes = inFlightBytes;
            }
            acquired = true;
            return new Permit(this, bytes, exclusive);
        } finally {
            if (countedFullExclusive) {
                fullExclusiveWaiters--;
                if (!acquired) {
                    budgetChanged.signalAll();
                }
            }
            lock.unlock();
        }
    }

    /**
     * Returns the configured full budget limit in bytes.
     *
     * @return full budget limit in bytes
     */
    public long fullBudgetBytes() {
        return fullBudgetBytes;
    }

    /**
     * Returns the configured speculative budget limit in bytes.
     *
     * @return speculative budget limit in bytes
     */
    public long speculativeBudgetBytes() {
        return speculativeBudgetBytes;
    }

    /**
     * Returns the current number of reserved in-flight bytes.
     *
     * @return current in-flight bytes
     */
    public long inFlightBytes() {
        lock.lock();
        try {
            return inFlightBytes;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns the peak number of concurrently reserved in-flight bytes observed by this gate.
     *
     * @return peak in-flight bytes
     */
    public long peakInFlightBytes() {
        lock.lock();
        try {
            return peakInFlightBytes;
        } finally {
            lock.unlock();
        }
    }

    private void validatePhaseOwner(final BudgetPhase phase) {
        if (phase != null && phase.owner != this) {
            throw new IllegalArgumentException("BudgetPhase does not belong to this ByteBudgetGate");
        }
    }

    private boolean claimExclusiveLocked(final long bytes, final BudgetPhase phase) {
        if (exclusiveBudgetDivisor <= 0L) {
            return false;
        }
        final long limit = activeLimitLocked(phase);
        // Grant exclusivity to at most one in-flight permit at a time, even across phase promotion.
        if (exclusiveInFlight == 0 && bytes > (limit / exclusiveBudgetDivisor)) {
            exclusiveInFlight++;
            return true;
        }
        return false;
    }

    private long activeLimitLocked(final BudgetPhase phase) {
        return (phase != null && phase.speculative) ? speculativeBudgetBytes : fullBudgetBytes;
    }

    private boolean canAdmitLocked(final long bytes, final BudgetPhase phase, final boolean isFullExclusive) {
        final long limit = activeLimitLocked(phase);
        if (bytes > limit) {
            // Oversized request waits until all other in-flight work finishes, then runs exclusively.
            return inFlightBytes == 0L;
        }
        if (!isFullExclusive && fullExclusiveWaiters > 0) {
            // Yield to genuinely oversized requests waiting for exclusive drain so they cannot starve.
            return false;
        }
        return inFlightBytes <= limit - bytes;
    }

    private void release(final long bytes, final boolean exclusive) {
        lock.lock();
        try {
            if (exclusive) {
                exclusiveInFlight = Math.max(0, exclusiveInFlight - 1);
            }
            inFlightBytes = Math.max(0L, inFlightBytes - bytes);
            budgetChanged.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private void promotePhase(final BudgetPhase phase) {
        lock.lock();
        try {
            if (phase.speculative) {
                phase.speculative = false;
                budgetChanged.signalAll();
            }
        } finally {
            lock.unlock();
        }
    }

    private static long clamp(final long value, final long min, final long max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Tracks whether a speculative batch is still subject to the tighter speculative byte cap.
     */
    public static final class BudgetPhase {
        private final ByteBudgetGate owner;
        private boolean speculative = true;

        private BudgetPhase(final ByteBudgetGate owner) {
            this.owner = owner;
        }

        /**
         * Atomically promotes this phase to the full budget limit and wakes any waiting threads.
         */
        public void promoteToFull() {
            owner.promotePhase(this);
        }
    }

    /**
     * Scoped budget permit released in a {@code finally} block when guarded work exits.
     */
    public static final class Permit {
        /** Shared no-op permit returned for non-positive byte requests. */
        public static final Permit NOOP = new Permit(null, 0L, false);

        private final ByteBudgetGate owner;
        private final long bytes;
        private final boolean exclusive;
        private boolean released;

        private Permit(final ByteBudgetGate owner, final long bytes, final boolean exclusive) {
            this.owner = owner;
            this.bytes = bytes;
            this.exclusive = exclusive;
        }

        /**
         * Returns {@code true} when budget admission granted the sole exclusive slot to this
         * permit.
         *
         * @return {@code true} if this permit holds the exclusive slot
         */
        public boolean isExclusive() {
            return exclusive;
        }

        /**
         * Idempotently returns this permit's reserved bytes and exclusive slot (if held) to the
         * owning gate and wakes waiting threads.
         */
        public void release() {
            if (released || owner == null || bytes <= 0L) {
                return;
            }
            released = true;
            owner.release(bytes, exclusive);
        }
    }
}
