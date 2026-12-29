package dev.turboism.adapter.cubism.optimization.modelopen;

import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

/**
 * Coordinates an event-driven unified memory budget across archive prefetching, background PNG
 * decoding, RGBA pre-packing, and pooled direct texture buffers during model open.
 *
 * <p>Pipeline stages follow a strict unidirectional order: upstream archive prefetching is capped
 * below the unified ceiling so downstream decode and texture upload always retain guaranteed
 * headroom, while texture upload consumption and document-load teardown immediately release bytes
 * and wake blocked workers via {@link Condition#signalAll()}.
 */
final class ModelOpenMemoryBudget {

    static final long MIN_TOTAL_BUDGET_BYTES = 128L * 1024L * 1024L;
    static final long MAX_TOTAL_BUDGET_BYTES = 384L * 1024L * 1024L;
    private static final long HEAP_BUDGET_DIVISOR = 8L;
    private static final long PREFETCH_CEILING_DIVISOR = 2L;

    private static final ModelOpenMemoryBudget SHARED = new ModelOpenMemoryBudget(
            computeDefaultMaxTotalBytes(Runtime.getRuntime().maxMemory()));
    private static volatile ModelOpenMemoryBudget activeBudget = SHARED;

    private final long maxTotalBytes;
    private final long maxPrefetchCeilingBytes;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition budgetAvailable = this.lock.newCondition();

    private long archivePrefetchBytes;
    private long imageDecodeBytes;
    private long texturePrepackBytes;
    private long directPoolBytes;
    private long peakTotalBytes;

    ModelOpenMemoryBudget(final long maxTotalBytes) {
        if (maxTotalBytes <= 0L) {
            throw new IllegalArgumentException("maxTotalBytes must be positive: " + maxTotalBytes);
        }
        this.maxTotalBytes = maxTotalBytes;
        this.maxPrefetchCeilingBytes = Math.max(1L, maxTotalBytes / PREFETCH_CEILING_DIVISOR);
    }

    static ModelOpenMemoryBudget shared() {
        return activeBudget;
    }

    static void setSharedForTest(final ModelOpenMemoryBudget budget) {
        activeBudget = budget != null ? budget : SHARED;
    }

    static long computeDefaultMaxTotalBytes(final long maxHeapBytes) {
        if (maxHeapBytes <= 0L) {
            return MIN_TOTAL_BUDGET_BYTES;
        }
        final long heapScaled = maxHeapBytes / HEAP_BUDGET_DIVISOR;
        return Math.min(MAX_TOTAL_BUDGET_BYTES, Math.max(MIN_TOTAL_BUDGET_BYTES, heapScaled));
    }

    long maxTotalBytes() {
        return this.maxTotalBytes;
    }

    long maxPrefetchCeilingBytes() {
        return this.maxPrefetchCeilingBytes;
    }

    long archivePrefetchBytes() {
        this.lock.lock();
        try {
            return this.archivePrefetchBytes;
        } finally {
            this.lock.unlock();
        }
    }

    long imageDecodeBytes() {
        this.lock.lock();
        try {
            return this.imageDecodeBytes;
        } finally {
            this.lock.unlock();
        }
    }

    long texturePrepackBytes() {
        this.lock.lock();
        try {
            return this.texturePrepackBytes;
        } finally {
            this.lock.unlock();
        }
    }

    long directPoolBytes() {
        this.lock.lock();
        try {
            return this.directPoolBytes;
        } finally {
            this.lock.unlock();
        }
    }

    long totalUsedBytes() {
        this.lock.lock();
        try {
            return totalUsedLocked();
        } finally {
            this.lock.unlock();
        }
    }

    long peakTotalBytes() {
        this.lock.lock();
        try {
            return this.peakTotalBytes;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Waits in an event-driven manner for upstream archive prefetch budget, respecting both the
     * unified cap and the prefetch ceiling so downstream stages never starve.
     *
     * @param bytes positive byte count to reserve
     * @param cancelled returns {@code true} when the prefetch session has been closed
     * @return {@code true} if reserved, {@code false} if cancelled, interrupted, or oversized
     */
    boolean acquireArchivePrefetch(final long bytes, final BooleanSupplier cancelled) {
        if (bytes <= 0L) {
            return !cancelled.getAsBoolean();
        }
        if (bytes > this.maxTotalBytes) {
            return false;
        }
        this.lock.lock();
        try {
            while (!cancelled.getAsBoolean()) {
                final long total = totalUsedLocked();
                final boolean fitsTotal = total + bytes <= this.maxTotalBytes;
                final boolean fitsCeiling = this.archivePrefetchBytes + bytes <= this.maxPrefetchCeilingBytes
                        || (this.archivePrefetchBytes == 0L && bytes > this.maxPrefetchCeilingBytes);
                if (fitsTotal && fitsCeiling) {
                    this.archivePrefetchBytes += bytes;
                    recordPeakLocked();
                    return true;
                }
                try {
                    this.budgetAvailable.await();
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return false;
        } finally {
            this.lock.unlock();
        }
    }

    void releaseArchivePrefetch(final long bytes) {
        if (bytes <= 0L) {
            return;
        }
        this.lock.lock();
        try {
            this.archivePrefetchBytes = Math.max(0L, this.archivePrefetchBytes - bytes);
            this.budgetAvailable.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Attempts a non-blocking expansion of an already-acquired archive prefetch reservation after
     * ZIP inflation reveals a larger uncompressed payload.
     *
     * @param extraBytes positive byte delta above the initial compressed estimate
     * @return {@code true} if the delta fits within the unified budget
     */
    boolean tryExpandArchivePrefetch(final long extraBytes) {
        if (extraBytes <= 0L) {
            return true;
        }
        this.lock.lock();
        try {
            if (totalUsedLocked() + extraBytes > this.maxTotalBytes) {
                return false;
            }
            this.archivePrefetchBytes += extraBytes;
            recordPeakLocked();
            return true;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Waits in an event-driven manner for midstream image decode budget while the owning load
     * session remains active.
     *
     * @param bytes positive decoded ARGB byte count to reserve
     * @param loadSessionId load session identifier (or {@link ModelOpenFlowBridge#NO_LOAD_SESSION})
     * @return {@code true} if reserved, {@code false} if the load session closed or interrupted
     */
    boolean acquireImageDecode(final long bytes, final long loadSessionId) {
        if (bytes <= 0L) {
            return ModelOpenFlowBridge.isLoadSessionActive(loadSessionId);
        }
        this.lock.lock();
        try {
            while (ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                final long total = totalUsedLocked();
                final boolean fits = bytes <= this.maxTotalBytes ? total + bytes <= this.maxTotalBytes : total == 0L;
                if (fits) {
                    this.imageDecodeBytes += bytes;
                    recordPeakLocked();
                    return true;
                }
                try {
                    this.budgetAvailable.await();
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return false;
        } finally {
            this.lock.unlock();
        }
    }

    void releaseImageDecode(final long bytes) {
        if (bytes <= 0L) {
            return;
        }
        this.lock.lock();
        try {
            this.imageDecodeBytes = Math.max(0L, this.imageDecodeBytes - bytes);
            this.budgetAvailable.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Atomically converts held image-decode quota into off-heap RGBA pre-pack quota without
     * exposing an intermediate released window to competing decode workers.
     *
     * @param heldDecodeBytes decode bytes currently owned by the caller
     * @param requiredPrepackBytes target pre-packed RGBA bytes required
     * @param loadSessionId load session identifier
     * @return {@code true} if ownership transferred to texture pre-pack; {@code false} if the
     *     session closed or the padded delta would exceed the unified limit (caller retains
     *     {@code heldDecodeBytes})
     */
    boolean transferDecodeToPrepack(
            final long heldDecodeBytes, final long requiredPrepackBytes, final long loadSessionId) {
        if (requiredPrepackBytes <= 0L) {
            return false;
        }
        this.lock.lock();
        try {
            if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                return false;
            }
            final long effectiveHeld = Math.max(0L, heldDecodeBytes);
            final long netDelta = requiredPrepackBytes - effectiveHeld;
            if (netDelta > 0L && totalUsedLocked() + netDelta > this.maxTotalBytes) {
                return false;
            }
            if (effectiveHeld > 0L) {
                this.imageDecodeBytes = Math.max(0L, this.imageDecodeBytes - effectiveHeld);
            }
            this.texturePrepackBytes += requiredPrepackBytes;
            recordPeakLocked();
            if (netDelta < 0L) {
                this.budgetAvailable.signalAll();
            }
            return true;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Attempts a non-blocking reservation for off-heap RGBA pre-packing.
     *
     * @param requiredPrepackBytes target pre-packed RGBA bytes
     * @param loadSessionId load session identifier
     * @return {@code true} if reserved within the unified budget while the session is active
     */
    boolean tryReserveTexturePrepack(final long requiredPrepackBytes, final long loadSessionId) {
        if (requiredPrepackBytes <= 0L) {
            return false;
        }
        this.lock.lock();
        try {
            if (!ModelOpenFlowBridge.isLoadSessionActive(loadSessionId)) {
                return false;
            }
            if (totalUsedLocked() + requiredPrepackBytes > this.maxTotalBytes) {
                return false;
            }
            this.texturePrepackBytes += requiredPrepackBytes;
            recordPeakLocked();
            return true;
        } finally {
            this.lock.unlock();
        }
    }

    void releaseTexturePrepack(final long bytes) {
        if (bytes <= 0L) {
            return;
        }
        this.lock.lock();
        try {
            this.texturePrepackBytes = Math.max(0L, this.texturePrepackBytes - bytes);
            this.budgetAvailable.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    boolean tryReserveDirectPool(final long bytes) {
        if (bytes <= 0L) {
            return true;
        }
        this.lock.lock();
        try {
            if (totalUsedLocked() + bytes > this.maxTotalBytes) {
                return false;
            }
            this.directPoolBytes += bytes;
            recordPeakLocked();
            return true;
        } finally {
            this.lock.unlock();
        }
    }

    boolean trySwapDirectPool(final long evictedBytes, final long addedBytes) {
        final long effectiveEvicted = Math.max(0L, evictedBytes);
        final long effectiveAdded = Math.max(0L, addedBytes);
        this.lock.lock();
        try {
            final long netDelta = effectiveAdded - effectiveEvicted;
            if (netDelta > 0L && totalUsedLocked() + netDelta > this.maxTotalBytes) {
                return false;
            }
            this.directPoolBytes = Math.max(0L, this.directPoolBytes - effectiveEvicted) + effectiveAdded;
            recordPeakLocked();
            if (netDelta < 0L) {
                this.budgetAvailable.signalAll();
            }
            return true;
        } finally {
            this.lock.unlock();
        }
    }

    void releaseDirectPool(final long bytes) {
        if (bytes <= 0L) {
            return;
        }
        this.lock.lock();
        try {
            this.directPoolBytes = Math.max(0L, this.directPoolBytes - bytes);
            this.budgetAvailable.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /** Wakes all workers waiting on budget availability (e.g. when a load session closes). */
    void signalAll() {
        this.lock.lock();
        try {
            this.budgetAvailable.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    private long totalUsedLocked() {
        return this.archivePrefetchBytes + this.imageDecodeBytes + this.texturePrepackBytes + this.directPoolBytes;
    }

    private void recordPeakLocked() {
        final long total = totalUsedLocked();
        if (total > this.peakTotalBytes) {
            this.peakTotalBytes = total;
        }
    }
}
