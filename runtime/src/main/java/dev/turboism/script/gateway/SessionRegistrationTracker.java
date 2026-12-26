package dev.turboism.script.gateway;

import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Session-scoped, thread-safe bookkeeping of the reversible {@link Registration} handles a
 * {@link PythonSdkGatewaySession} has exported to the Python worker.
 *
 * <p>The tracker is intentionally independent of {@link ObjectHandleRegistry}: Python
 * {@code weakref.finalize} batches arrive as {@link ObjectHandleRegistry#releaseMany} calls that
 * only drop the cross-language handle mapping, and a registration must survive that because scripts
 * routinely discard the handle they subscribed with. Only the session lifecycle drains the tracker.
 *
 * <p>Every drain returns its snapshot in last-in-first-out close order, so a registration created
 * later is always released before the earlier registration it may depend on. Two closure levels
 * exist: {@link #drainEnablePhase()} releases only the registrations created since
 * {@link #beginEnablePhase()} (a Python plugin's {@code enable()} work), while {@link #drainAll()}
 * releases everything, including {@code init()} work, for plugin shutdown, worker crashes, and
 * one-shot script completion.
 */
final class SessionRegistrationTracker {

    private final Object lock = new Object();
    private final List<Entry> entries = new ArrayList<>();
    private final Map<Registration, Entry> entriesByRegistration = new IdentityHashMap<>();
    private long nextSequence = 1L;
    private long enablePhaseSequence = -1L;
    private boolean closed;

    /**
     * Starts tracking {@code registration} unless the owning session is already closed.
     *
     * @param registration exported registration handle
     * @return {@code true} when the handle is tracked; {@code false} when the session is closing and
     *     the caller must release the handle immediately
     */
    boolean track(final Registration registration) {
        Objects.requireNonNull(registration, "registration");
        synchronized (lock) {
            if (closed) {
                return false;
            }
            if (!entriesByRegistration.containsKey(registration)) {
                final Entry entry = new Entry(nextSequence++, registration);
                entries.add(entry);
                entriesByRegistration.put(registration, entry);
            }
            return true;
        }
    }

    /**
     * Stops tracking {@code registration} after an explicit close or failed export, so long-lived
     * sessions cannot accumulate references to closed handles.
     *
     * @param registration registration handle to remove, or {@code null}
     * @return {@code true} if the handle was still tracked and removed; {@code false} if it was
     *     already untracked or drained
     */
    boolean untrack(final Registration registration) {
        if (registration == null) {
            return false;
        }
        synchronized (lock) {
            final Entry entry = entriesByRegistration.remove(registration);
            if (entry != null) {
                entries.remove(entry);
                return true;
            }
            return false;
        }
    }

    /** Marks the current position as the start of a plugin enable phase. */
    void beginEnablePhase() {
        synchronized (lock) {
            enablePhaseSequence = nextSequence;
        }
    }

    /**
     * Removes and returns every registration created since the last {@link #beginEnablePhase()}.
     *
     * @return registrations to close, in last-in-first-out close order
     */
    List<Registration> drainEnablePhase() {
        synchronized (lock) {
            if (enablePhaseSequence < 0L) {
                return List.of();
            }
            final List<Registration> drained = new ArrayList<>();
            for (int index = entries.size() - 1; index >= 0; index--) {
                final Entry entry = entries.get(index);
                if (entry.sequence() >= enablePhaseSequence) {
                    drained.add(entry.registration());
                    entries.remove(index);
                    entriesByRegistration.remove(entry.registration());
                }
            }
            enablePhaseSequence = -1L;
            return drained;
        }
    }

    /**
     * Removes and returns every tracked registration and refuses any later registration.
     *
     * @return registrations to close, in last-in-first-out close order
     */
    List<Registration> drainAll() {
        synchronized (lock) {
            closed = true;
            final List<Registration> drained = new ArrayList<>(entries.size());
            for (int index = entries.size() - 1; index >= 0; index--) {
                drained.add(entries.get(index).registration());
            }
            entries.clear();
            entriesByRegistration.clear();
            return drained;
        }
    }

    /**
     * Returns the number of live tracked registrations.
     *
     * @return live tracked registration count
     */
    int size() {
        synchronized (lock) {
            return entries.size();
        }
    }

    private record Entry(long sequence, Registration registration) {}
}
