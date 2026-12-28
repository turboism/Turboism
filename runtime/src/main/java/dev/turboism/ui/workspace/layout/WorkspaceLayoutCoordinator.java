package dev.turboism.ui.workspace.layout;

import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutSnapshot;
import dev.turboism.ui.host.EdtDispatch;
import java.util.Objects;
import java.util.Optional;

/**
 * Serializes the layout host read against connect/disconnect/close and the AWT EDT, mirroring
 * {@link dev.turboism.ui.workspace.WorkspaceCoordinator}. A read always resolves the current
 * provider under the monitor at the EDT execution point, so a provider replaced or
 * disconnected during the read can never hand back a stale snapshot.
 */
public final class WorkspaceLayoutCoordinator implements AutoCloseable {

    private static final WorkspaceLayoutSnapshot UNAVAILABLE = new WorkspaceLayoutSnapshot(
            WorkspaceLayoutSnapshot.Availability.UNAVAILABLE,
            Optional.empty(),
            Optional.of("workspace.layout.provider.unavailable"));

    private final Object monitor = new Object();
    private WorkspaceLayoutHostProvider provider;
    private boolean closed;

    /**
     * Installs the provider that subsequent reads resolve against, replacing any previous one.
     *
     * @param value the host provider to read layout through
     * @throws NullPointerException if {@code value} is null
     * @throws IllegalStateException if the coordinator has been closed; a closed coordinator never
     *     accepts a provider again
     */
    public void connect(final WorkspaceLayoutHostProvider value) {
        synchronized (monitor) {
            requireOpen();
            provider = Objects.requireNonNull(value, "provider");
        }
    }

    /**
     * Removes the provider, but only if it is still the installed one — a disconnect from a
     * superseded provider is ignored rather than clearing its replacement. Safe to call after
     * close, and safe to call for a provider that was never connected: both are no-ops.
     *
     * @param value the provider being withdrawn
     */
    public void disconnect(final WorkspaceLayoutHostProvider value) {
        synchronized (monitor) {
            if (provider == value) {
                provider = null;
            }
        }
    }

    /**
     * @return {@code true} while the coordinator is open with a host provider
     *         installed — the only state in which a layout read observes the
     *         host instead of returning the unavailable snapshot
     */
    public boolean isAvailable() {
        synchronized (monitor) {
            return !closed && provider != null;
        }
    }

    /**
     * Provider identity selection, the host read, and the snapshot are serialized against
     * connect/disconnect/close by holding the monitor at the EDT execution point. The monitor
     * is never held while dispatching to or waiting for the EDT, so a caller thread blocked in
     * {@link #dispatchOnEdt} cannot deadlock a concurrent disconnect.
     *
     * @return the current
     */
    public WorkspaceLayoutSnapshot current() {
        try {
            return dispatchOnEdt(() -> {
                synchronized (monitor) {
                    if (closed) {
                        return UNAVAILABLE;
                    }
                    final WorkspaceLayoutHostProvider active = provider;
                    if (active == null) {
                        return UNAVAILABLE;
                    }
                    final WorkspaceLayoutSnapshot snapshot = active.readLayout();
                    // A read that reentrantly replaces/disconnects the provider must not
                    // return stale state.
                    return provider == active && !closed ? snapshot : UNAVAILABLE;
                }
            });
        } catch (RuntimeException exception) {
            return UNAVAILABLE;
        }
    }

    @Override
    public void close() {
        synchronized (monitor) {
            closed = true;
            provider = null;
        }
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("Workspace layout coordinator is closed");
        }
    }

    /** Runs the task on the AWT EDT and rethrows its failures on the caller thread. */
    static <T> T dispatchOnEdt(final Task<T> task) {
        return EdtDispatch.call("workspace layout EDT operation", task::run);
    }

    @FunctionalInterface
    interface Task<T> {
        T run();
    }
}
