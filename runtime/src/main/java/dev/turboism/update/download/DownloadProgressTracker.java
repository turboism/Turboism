package dev.turboism.update.download;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Thread-safe progress aggregation and emission throttling state machine for staged framework
 * update downloads.
 */
public final class DownloadProgressTracker {
    private static final long PROGRESS_EMIT_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(50);
    private static final long PROGRESS_EMIT_MIN_DELTA_BYTES = 262_144L;

    /**
     * Computed progress snapshot ready to forward to a progress consumer.
     *
     * @param safeReceived clamped received bytes for the current resource
     * @param safeTotal clamped total bytes for the current resource
     * @param verified verified bytes for the current resource
     * @param taskVerified verified bytes across the entire update task
     * @param taskTotal total expanded bytes across the entire update task
     * @param downloadReceived monotonic network bytes received across the task
     * @param downloadTotal planned network bytes across the task
     */
    public record Snapshot(
            long safeReceived,
            long safeTotal,
            long verified,
            long taskVerified,
            long taskTotal,
            long downloadReceived,
            long downloadTotal) {}

    private final Object lock = new Object();
    private final Set<String> verifiedObjects = new HashSet<>();
    private final Map<String, Long> nonReuseBytesByHash = new HashMap<>();
    private final Map<String, Long> plannedDownloadBytes = new LinkedHashMap<>();
    private final Set<String> completedDownloads = new HashSet<>();
    private final Map<String, Long> activeDownloadReceivedByHash = new HashMap<>();
    private final Map<String, Long> lastEmittedReceivingBytesByHash = new HashMap<>();
    private final Map<String, Long> lastEmittedReceivingNanosByHash = new HashMap<>();
    private boolean planInitialized;
    private long taskTotal;
    private long reusedBytes;
    private long verifiedNonReuseBytes;
    private long completedDownloadBytes;
    private long totalDownloadBytes;
    private long maxEmittedDownloadReceived;
    private int unresolvedDeltas;

    /** Resets all tracked progress state for a fresh download attempt. */
    public void reset() {
        synchronized (lock) {
            verifiedObjects.clear();
            nonReuseBytesByHash.clear();
            plannedDownloadBytes.clear();
            completedDownloads.clear();
            activeDownloadReceivedByHash.clear();
            lastEmittedReceivingBytesByHash.clear();
            lastEmittedReceivingNanosByHash.clear();
            planInitialized = false;
            taskTotal = 0L;
            reusedBytes = 0L;
            verifiedNonReuseBytes = 0L;
            completedDownloadBytes = 0L;
            totalDownloadBytes = 0L;
            maxEmittedDownloadReceived = 0L;
            unresolvedDeltas = 0;
        }
    }

    /**
     * Initializes tracking counters from a freshly computed delta plan.
     *
     * @param totalTaskBytes total expanded target bytes
     * @param reusedTaskBytes bytes already satisfied by local reuse
     * @param nonReuseBytes per-hash non-reused target bytes
     * @param plannedDownloads per-hash initially planned download bytes
     */
    public void initializePlan(
            final long totalTaskBytes,
            final long reusedTaskBytes,
            final Map<String, Long> nonReuseBytes,
            final Map<String, Long> plannedDownloads) {
        synchronized (lock) {
            planInitialized = true;
            taskTotal = totalTaskBytes;
            reusedBytes = reusedTaskBytes;
            verifiedNonReuseBytes = 0L;
            completedDownloadBytes = 0L;
            totalDownloadBytes = 0L;
            maxEmittedDownloadReceived = 0L;
            unresolvedDeltas = 0;
            nonReuseBytesByHash.clear();
            nonReuseBytesByHash.putAll(nonReuseBytes);
            activeDownloadReceivedByHash.clear();
            plannedDownloadBytes.putAll(plannedDownloads);
        }
    }

    /**
     * Removes a hash from planned network downloads (e.g. already verified in cache or seeded locally).
     *
     * @param hash object SHA-256 hash
     */
    public void removePlannedDownload(final String hash) {
        synchronized (lock) {
            plannedDownloadBytes.remove(hash);
        }
    }

    /**
     * Sets the initial count of pending delta resolutions and recomputes total download bytes if zero.
     *
     * @param pendingDeltas number of pending delta probes
     */
    public void setUnresolvedDeltas(final int pendingDeltas) {
        synchronized (lock) {
            unresolvedDeltas = pendingDeltas;
            if (unresolvedDeltas == 0) {
                recomputeDownloadTotalLocked();
            }
        }
    }

    /**
     * Updates the planned network bytes for a hash during delta planning.
     *
     * @param hash object SHA-256 hash
     * @param networkBytes planned network bytes for this object
     */
    public void updatePlannedDownload(final String hash, final long networkBytes) {
        synchronized (lock) {
            plannedDownloadBytes.put(hash, networkBytes);
        }
    }

    /**
     * Records that a delta object has resolved to a known network byte count.
     *
     * @param hash object SHA-256 hash
     * @param networkBytes resolved network bytes
     * @param clearActiveReceived whether to clear previously reported active received bytes
     */
    public void resolveDelta(final String hash, final long networkBytes, final boolean clearActiveReceived) {
        synchronized (lock) {
            plannedDownloadBytes.put(hash, networkBytes);
            if (clearActiveReceived) {
                activeDownloadReceivedByHash.remove(hash);
            }
            if (unresolvedDeltas > 0 && --unresolvedDeltas == 0) {
                recomputeDownloadTotalLocked();
            }
        }
    }

    /** Forces all deltas resolved and recomputes the final planned download total. */
    public void finalizeDownloadTotal() {
        synchronized (lock) {
            unresolvedDeltas = 0;
            recomputeDownloadTotalLocked();
        }
    }

    /**
     * Returns the current total planned download bytes.
     *
     * @return total download bytes
     */
    public long totalDownloadBytes() {
        synchronized (lock) {
            return totalDownloadBytes;
        }
    }

    /**
     * Records a progress update and, if not throttled, invokes {@code emitter} while holding the
     * tracker lock to preserve emission order across concurrent worker threads.
     *
     * @param hash object SHA-256 hash (or empty for task-level events)
     * @param received reported received bytes
     * @param total reported total bytes
     * @param isVerified whether the event phase is {@code VERIFIED}
     * @param isReceiving whether the event phase is {@code RECEIVING}
     * @param isRestartOrRetry whether the event phase is {@code RESTARTING} or {@code RETRYING}
     * @param activeCheck cancellation check executed under lock before mutating state
     * @param emitter consumer invoked with the computed snapshot when not throttled
     */
    public void recordAndEmit(
            final String hash,
            final long received,
            final long total,
            final boolean isVerified,
            final boolean isReceiving,
            final boolean isRestartOrRetry,
            final Runnable activeCheck,
            final java.util.function.Consumer<Snapshot> emitter) {
        final long safeTotal = Math.max(0L, total);
        final long safeReceived = Math.min(Math.max(0L, received), safeTotal);
        synchronized (lock) {
            final Optional<Snapshot> snapshot = recordAndSnapshotLocked(
                    hash, safeReceived, safeTotal, isVerified, isReceiving, isRestartOrRetry, activeCheck);
            snapshot.ifPresent(emitter);
        }
    }

    /**
     * Records a progress update and returns a snapshot if not throttled.
     *
     * @param hash object SHA-256 hash (or empty for task-level events)
     * @param received reported received bytes
     * @param total reported total bytes
     * @param isVerified whether the event phase is {@code VERIFIED}
     * @param isReceiving whether the event phase is {@code RECEIVING}
     * @param isRestartOrRetry whether the event phase is {@code RESTARTING} or {@code RETRYING}
     * @param activeCheck cancellation check executed under lock before mutating state
     * @return computed snapshot, or empty if throttled
     */
    public Optional<Snapshot> recordAndSnapshot(
            final String hash,
            final long received,
            final long total,
            final boolean isVerified,
            final boolean isReceiving,
            final boolean isRestartOrRetry,
            final Runnable activeCheck) {
        final long safeTotal = Math.max(0L, total);
        final long safeReceived = Math.min(Math.max(0L, received), safeTotal);
        synchronized (lock) {
            return recordAndSnapshotLocked(
                    hash, safeReceived, safeTotal, isVerified, isReceiving, isRestartOrRetry, activeCheck);
        }
    }

    private Optional<Snapshot> recordAndSnapshotLocked(
            final String hash,
            final long safeReceived,
            final long safeTotal,
            final boolean isVerified,
            final boolean isReceiving,
            final boolean isRestartOrRetry,
            final Runnable activeCheck) {
        activeCheck.run();
        if (isVerified && planInitialized && verifiedObjects.add(hash)) {
            verifiedNonReuseBytes += nonReuseBytesByHash.getOrDefault(hash, 0L);
        }
        if (plannedDownloadBytes.containsKey(hash)) {
            final long planned = plannedDownloadBytes.get(hash);
            if (isVerified) {
                if (completedDownloads.add(hash)) {
                    completedDownloadBytes += planned;
                }
                activeDownloadReceivedByHash.remove(hash);
            } else if (isReceiving) {
                final long clamped = Math.min(safeReceived, planned);
                activeDownloadReceivedByHash.merge(hash, clamped, Math::max);
            } else if (isRestartOrRetry) {
                activeDownloadReceivedByHash.put(hash, Math.min(safeReceived, planned));
            }
        }
        if (isReceiving && safeReceived > 0L && safeReceived < safeTotal) {
            final Long previousBytes = lastEmittedReceivingBytesByHash.get(hash);
            if (previousBytes != null && previousBytes > 0L) {
                final long now = System.nanoTime();
                final long previousNanos = lastEmittedReceivingNanosByHash.getOrDefault(hash, 0L);
                if (now - previousNanos < PROGRESS_EMIT_INTERVAL_NANOS
                        && safeReceived - previousBytes < PROGRESS_EMIT_MIN_DELTA_BYTES) {
                    return Optional.empty();
                }
                lastEmittedReceivingNanosByHash.put(hash, now);
                lastEmittedReceivingBytesByHash.put(hash, safeReceived);
            } else {
                lastEmittedReceivingBytesByHash.put(hash, safeReceived);
                lastEmittedReceivingNanosByHash.put(hash, System.nanoTime());
            }
        } else if (isReceiving) {
            lastEmittedReceivingBytesByHash.put(hash, safeReceived);
            lastEmittedReceivingNanosByHash.put(hash, System.nanoTime());
        } else {
            lastEmittedReceivingBytesByHash.remove(hash);
            lastEmittedReceivingNanosByHash.remove(hash);
        }
        final long verified = !planInitialized ? 0L : reusedBytes + verifiedNonReuseBytes;
        long downloaded = completedDownloadBytes;
        for (final var entry : activeDownloadReceivedByHash.entrySet()) {
            final String activeHash = entry.getKey();
            if (!completedDownloads.contains(activeHash)) {
                downloaded += Math.min(entry.getValue(), plannedDownloadBytes.getOrDefault(activeHash, 0L));
            }
        }
        downloaded = Math.min(downloaded, totalDownloadBytes);
        if (downloaded < maxEmittedDownloadReceived) {
            downloaded = Math.min(maxEmittedDownloadReceived, totalDownloadBytes);
        } else {
            maxEmittedDownloadReceived = downloaded;
        }
        return Optional.of(new Snapshot(
                safeReceived,
                safeTotal,
                isVerified ? safeTotal : 0L,
                verified,
                taskTotal,
                downloaded,
                totalDownloadBytes));
    }

    private void recomputeDownloadTotalLocked() {
        long sum = 0L;
        for (final long bytes : plannedDownloadBytes.values()) {
            sum += bytes;
        }
        totalDownloadBytes = sum;
    }
}
