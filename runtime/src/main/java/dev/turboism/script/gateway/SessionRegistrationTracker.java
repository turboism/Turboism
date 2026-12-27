package dev.turboism.script.gateway;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Session-scoped, thread-safe bookkeeping of the session-owned {@link AutoCloseable} handles a
 * {@link PythonSdkGatewaySession} has exported to the Python worker.
 *
 * <p>The tracker is intentionally independent of {@link ObjectHandleRegistry}: Python
 * {@code weakref.finalize} batches arrive as {@link ObjectHandleRegistry#releaseMany} calls that
 * only drop the cross-language handle mapping, and a tracked subscription or registration must
 * survive that because scripts routinely discard the handle they subscribed with. Only the session
 * lifecycle (or an explicit guest-side close/unregister) drains or untracks the handle.
 *
 * <p>Every drain returns its snapshot in last-in-first-out close order, so a handle created later
 * (such as an {@code OwnedModel} instantiated from an {@code OwnedMoc}) is always released before
 * the earlier handle it may depend on. Two closure levels exist: {@link #drainEnablePhase()}
 * releases only the handles created since {@link #beginEnablePhase()} (a Python plugin's
 * {@code enable()} work), while {@link #drainAll()} releases everything, including {@code init()}
 * work, for plugin shutdown, worker crashes, and one-shot script completion.
 */
final class SessionRegistrationTracker {

    private final Object lock = new Object();
    private final List<Entry> entries = new ArrayList<>();
    private final Map<AutoCloseable, Entry> entriesByCloseable = new IdentityHashMap<>();
    private long nextSequence = 1L;
    private long enablePhaseSequence = -1L;
    private boolean closed;

    /**
     * Starts tracking {@code closeable} unless the owning session is already closed.
     *
     * @param closeable exported session-owned closeable handle
     * @return {@code true} when the handle is tracked; {@code false} when the session is closing and
     *     the caller must release the handle immediately
     */
    boolean track(final AutoCloseable closeable) {
        return track(closeable, List.of());
    }

    /**
     * Starts tracking {@code closeable} along with any Python callback IDs associated with it
     * unless the owning session is already closed.
     *
     * @param closeable exported session-owned closeable handle
     * @param callbackIds Python callback IDs bound to {@code closeable}, may be empty
     * @return {@code true} when the handle is tracked; {@code false} when the session is closing and
     *     the caller must release the handle immediately
     */
    boolean track(final AutoCloseable closeable, final List<Integer> callbackIds) {
        Objects.requireNonNull(closeable, "closeable");
        final List<Integer> normalizedCallbacks =
                callbackIds == null || callbackIds.isEmpty() ? List.of() : List.copyOf(callbackIds);
        synchronized (lock) {
            if (closed) {
                return false;
            }
            if (!entriesByCloseable.containsKey(closeable)) {
                final Entry entry = new Entry(nextSequence++, closeable, normalizedCallbacks);
                entries.add(entry);
                entriesByCloseable.put(closeable, entry);
            }
            return true;
        }
    }

    /**
     * Stops tracking {@code closeable} after an explicit close/unregister or failed export, so
     * long-lived sessions cannot accumulate references to closed handles.
     *
     * @param closeable closeable handle to remove, or {@code null}
     * @return {@code true} if the handle was still tracked and removed; {@code false} if it was
     *     already untracked or drained
     */
    boolean untrack(final AutoCloseable closeable) {
        return untrackEntry(closeable) != null;
    }

    /**
     * Stops tracking {@code closeable} and returns its tracked entry (including associated Python
     * callback IDs), or {@code null} if it was already untracked or drained.
     *
     * @param closeable closeable handle to remove, or {@code null}
     * @return removed entry, or {@code null} if not tracked
     */
    TrackedEntry untrackEntry(final AutoCloseable closeable) {
        if (closeable == null) {
            return null;
        }
        synchronized (lock) {
            final Entry entry = entriesByCloseable.remove(closeable);
            if (entry != null) {
                entries.remove(entry);
                return new TrackedEntry(entry.closeable(), entry.callbackIds());
            }
            return null;
        }
    }

    /** Marks the current position as the start of a plugin enable phase. */
    void beginEnablePhase() {
        synchronized (lock) {
            enablePhaseSequence = nextSequence;
        }
    }

    /**
     * Removes and returns every tracked handle created since the last {@link #beginEnablePhase()}.
     *
     * @return tracked entries to close, in last-in-first-out close order
     */
    List<TrackedEntry> drainEnablePhase() {
        synchronized (lock) {
            if (enablePhaseSequence < 0L) {
                return List.of();
            }
            final List<TrackedEntry> drained = new ArrayList<>();
            for (int index = entries.size() - 1; index >= 0; index--) {
                final Entry entry = entries.get(index);
                if (entry.sequence() >= enablePhaseSequence) {
                    drained.add(new TrackedEntry(entry.closeable(), entry.callbackIds()));
                    entries.remove(index);
                    entriesByCloseable.remove(entry.closeable());
                }
            }
            enablePhaseSequence = -1L;
            return drained;
        }
    }

    /**
     * Removes and returns every tracked handle and refuses any later tracking.
     *
     * @return tracked entries to close, in last-in-first-out close order
     */
    List<TrackedEntry> drainAll() {
        synchronized (lock) {
            closed = true;
            final List<TrackedEntry> drained = new ArrayList<>(entries.size());
            for (int index = entries.size() - 1; index >= 0; index--) {
                final Entry entry = entries.get(index);
                drained.add(new TrackedEntry(entry.closeable(), entry.callbackIds()));
            }
            entries.clear();
            entriesByCloseable.clear();
            return drained;
        }
    }

    /**
     * Returns the number of live tracked handles.
     *
     * @return live tracked handle count
     */
    int size() {
        synchronized (lock) {
            return entries.size();
        }
    }

    record TrackedEntry(AutoCloseable closeable, List<Integer> callbackIds) {}

    private record Entry(long sequence, AutoCloseable closeable, List<Integer> callbackIds) {}
}
