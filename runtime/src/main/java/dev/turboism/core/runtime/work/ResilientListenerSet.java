package dev.turboism.core.runtime.work;

import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Thread-safe, fault-isolated listener collection for runtime-internal callbacks.
 *
 * <p>Provides idempotent {@link Registration} handles, lock-free snapshot traversal on
 * notification, {@link FatalErrors#rethrowIfFatal(Throwable)} propagation for fatal JVM errors,
 * warning-level logging for containable callback failures, and snapshot-then-clear semantics on
 * {@link #close()} / {@link #closeAndNotify(Consumer)}.</p>
 *
 * @param <L> listener callback type
 */
public final class ResilientListenerSet<L> {

    private static final System.Logger LOG = System.getLogger(ResilientListenerSet.class.getName());
    private static final Registration NOOP_REGISTRATION = () -> {};

    private final String ownerName;
    private final Object lifecycleLock = new Object();
    private final CopyOnWriteArrayList<Entry<L>> entries = new CopyOnWriteArrayList<>();
    private volatile boolean closed;

    /**
     * Creates a new resilient listener set labeled with {@code ownerName} for failure diagnostics.
     *
     * @param ownerName descriptive owner/site identifier used in warning logs
     */
    public ResilientListenerSet(final String ownerName) {
        this.ownerName = Objects.requireNonNull(ownerName, "ownerName");
    }

    /**
     * Registers {@code listener} unless this set is already closed.
     *
     * @param listener listener to register, never {@code null}
     * @return idempotent registration handle that removes this listener entry when closed
     */
    public Registration add(final L listener) {
        Objects.requireNonNull(listener, "listener");
        final Entry<L> entry;
        synchronized (lifecycleLock) {
            if (closed) {
                return NOOP_REGISTRATION;
            }
            entry = new Entry<>(listener);
            entries.add(entry);
        }
        return createRegistration(entry);
    }

    /**
     * Registers {@code listener} if this set is open, or invokes {@code invoker} immediately in
     * fault isolation if this set is already closed.
     *
     * @param listener listener to register or invoke immediately
     * @param invoker callback invocation action used if already closed
     * @return idempotent registration handle (no-op if already closed)
     */
    public Registration addOrInvokeIfClosed(final L listener, final Consumer<L> invoker) {
        Objects.requireNonNull(listener, "listener");
        Objects.requireNonNull(invoker, "invoker");
        final Entry<L> entry;
        synchronized (lifecycleLock) {
            if (closed) {
                entry = null;
            } else {
                entry = new Entry<>(listener);
                entries.add(entry);
            }
        }
        if (entry == null) {
            invokeSafely(listener, invoker);
            return NOOP_REGISTRATION;
        }
        return createRegistration(entry);
    }

    /**
     * Removes the first entry matching {@code listener}, for legacy callers without a
     * {@link Registration} handle.
     *
     * @param listener listener to remove
     * @return {@code true} if a matching listener was removed
     */
    public boolean remove(final L listener) {
        if (listener == null) {
            return false;
        }
        for (final Entry<L> entry : entries) {
            if (entry.listener.equals(listener) && entries.remove(entry)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Notifies every currently registered listener using a snapshot traversal.
     *
     * <p>Containable failures are isolated and logged so remaining listeners still run; fatal JVM
     * errors propagate via {@link FatalErrors#rethrowIfFatal(Throwable)}.</p>
     *
     * @param invoker invocation action applied to each listener
     */
    public void notifyAll(final Consumer<L> invoker) {
        Objects.requireNonNull(invoker, "invoker");
        for (final Entry<L> entry : entries) {
            invokeSafely(entry.listener, invoker);
        }
    }

    /**
     * Marks this set closed and clears all registered listeners without invoking them.
     */
    public void close() {
        synchronized (lifecycleLock) {
            closed = true;
            entries.clear();
        }
    }

    /**
     * Marks this set closed, snapshots and clears all registered listeners atomically, and then
     * invokes {@code invoker} for each snapshotted listener with fault isolation.
     *
     * @param invoker invocation action applied to each snapshotted listener
     */
    public void closeAndNotify(final Consumer<L> invoker) {
        Objects.requireNonNull(invoker, "invoker");
        final List<Entry<L>> snapshot;
        synchronized (lifecycleLock) {
            closed = true;
            snapshot = List.copyOf(entries);
            entries.clear();
        }
        for (final Entry<L> entry : snapshot) {
            invokeSafely(entry.listener, invoker);
        }
    }

    /**
     * Invokes {@code invoker} on a single listener with {@link FatalErrors#rethrowIfFatal(Throwable)}
     * protection and warning logging on non-fatal failures.
     *
     * @param listener target listener
     * @param invoker invocation action
     */
    public void invokeSafely(final L listener, final Consumer<L> invoker) {
        Objects.requireNonNull(listener, "listener");
        Objects.requireNonNull(invoker, "invoker");
        try {
            invoker.accept(listener);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            LOG.log(System.Logger.Level.WARNING, "Listener callback failed in " + ownerName, failure);
        }
    }

    /**
     * Reports whether this listener set has been closed.
     *
     * @return {@code true} after {@link #close()} or {@link #closeAndNotify(Consumer)} has completed
     */
    public boolean isClosed() {
        return closed;
    }

    /**
     * Reports whether this listener set currently holds no listeners.
     *
     * @return {@code true} when no listeners are registered
     */
    public boolean isEmpty() {
        return entries.isEmpty();
    }

    private Registration createRegistration(final Entry<L> entry) {
        final AtomicBoolean removed = new AtomicBoolean();
        return () -> {
            if (removed.compareAndSet(false, true)) {
                entries.remove(entry);
            }
        };
    }

    private static final class Entry<L> {
        private final L listener;

        private Entry(final L listener) {
            this.listener = listener;
        }
    }
}
