package dev.turboism.bootstrap.pipeline;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.weave.HookInstrumentation;
import dev.turboism.core.runtime.work.FatalErrors;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Owns the install handles returned by {@link HookContributor} instances.
 *
 * <p>The agent records each successful install here. On the process-exit
 * path only handles flagged {@link HookContributor#closesOnProcessExit()}
 * close (before {@code runtime.closeForProcessExit()}); on a full shutdown
 * every enrolled handle closes before the preview runtime, in reverse
 * install order. Flagged handles report
 * {@code cleanup=COMPLETE phase=...} exactly like the hand-wired agent.</p>
 *
 * <p>Enrollment on the premain and bootstrap threads races the JVM
 * shutdown-hook close pass, so entries live in a {@link CopyOnWriteArrayList}.
 * Each close pass walks a snapshot and atomically claims entries, so a handle
 * enrolled mid-pass stays enrolled and racing passes never close the same
 * handle twice. A successful close removes the entry; a failed close keeps it
 * retryable without treating it as an active binding.</p>
 */
public final class HookRegistry {

    private final List<Entry> entries = new CopyOnWriteArrayList<>();

    /** Creates an empty hook registry. */
    public HookRegistry() {}

    /**
     * Enrolls an installed hook handle.
     *
     * @param contributor the contributor that produced the handle
     * @param handle the close handle; never {@code null}
     */
    public void enroll(final HookContributor contributor, final AutoCloseable handle) {
        Objects.requireNonNull(handle, "handle");
        entries.add(new Entry(contributor.id(), handle, contributor.closesOnProcessExit(), contributor.phase()));
    }

    /**
     * Checks whether a hook with the given identity is actively enrolled.
     *
     * @param id hook contributor identity
     * @return {@code true} when a hook with this identity is actively enrolled
     */
    public boolean contains(final String id) {
        return entries.stream().anyMatch(entry -> entry.id.equals(id) && entry.isActive());
    }

    /**
     * Closes a failed binding without disabling independent installed hooks.
     *
     * @param id hook contributor identity to close
     * @param warn receives one message per failed close
     * @param info receives the {@code cleanup=COMPLETE} protocol lines
     */
    public void closeHook(final String id, final Consumer<String> warn, final Consumer<String> info) {
        closeMatching(warn, info, false, "binding-failure", entry -> entry.id.equals(id));
    }

    /**
     * Closes only the handles installed in the given phase. Successful handles
     * leave the registry; failed handles stay retryable. Used by the bootstrap
     * failure path to tear down the runtime-dependent hooks without touching
     * premain host fixes.
     *
     * @param phase the phase whose handles close
     * @param warn receives one message per failed close
     * @param info receives the {@code cleanup=COMPLETE} protocol lines
     */
    public void closePhase(
            final HookContributor.Phase phase, final Consumer<String> warn, final Consumer<String> info) {
        closeMatching(warn, info, false, "bootstrap-failure", entry -> entry.phase == phase);
    }

    /**
     * Closes only the handles flagged {@link HookContributor#closesOnProcessExit()}.
     * Successful handles leave the registry; failed handles stay retryable. Each
     * close is isolated: a failing hook is reported and the rest still close.
     *
     * @param warn receives one message per failed close
     * @param info receives the {@code cleanup=COMPLETE} protocol lines
     */
    public void closeOnProcessExit(final Consumer<String> warn, final Consumer<String> info) {
        closeMatching(warn, info, true, "process-exit");
    }

    /**
     * Closes every remaining handle in reverse install order. Successful handles
     * leave the registry; failed handles stay retryable.
     *
     * @param warn receives one message per failed close
     * @param info receives the {@code cleanup=COMPLETE} protocol lines
     */
    public void closeAll(final Consumer<String> warn, final Consumer<String> info) {
        closeMatching(warn, info, false, "runtime-close");
    }

    private void closeMatching(
            final Consumer<String> warn,
            final Consumer<String> info,
            final boolean processExitOnly,
            final String phase) {
        closeMatching(warn, info, processExitOnly, phase, entry -> true);
    }

    private void closeMatching(
            final Consumer<String> warn,
            final Consumer<String> info,
            final boolean processExitOnly,
            final String phase,
            final java.util.function.Predicate<Entry> filter) {
        final List<Entry> snapshot = new ArrayList<>(entries);
        final List<Entry> deferredEntries = new ArrayList<>();
        try (BatchRetransform.RestoreBatch restoreBatch =
                BatchRetransform.beginRestoreBatch(HookInstrumentation::unwrapBase)) {
            for (int index = snapshot.size() - 1; index >= 0; index--) {
                final Entry entry = snapshot.get(index);
                if (processExitOnly && !entry.processExit) {
                    continue;
                }
                if (!filter.test(entry) || !entry.tryBeginClose()) {
                    continue;
                }
                restoreBatch.beginOwner(entry);
                try {
                    entry.handle.close();
                    if (restoreBatch.endOwner()) {
                        deferredEntries.add(entry);
                    } else {
                        settleClosed(entry, info, phase);
                    }
                } catch (Throwable failure) {
                    // @containment-exempt: retains the retryable entry before rethrowing fatal JVM conditions
                    restoreBatch.endOwner();
                    restoreBatch.discardOwner(entry);
                    entry.state.compareAndSet(Entry.CLOSING, Entry.RETRY);
                    FatalErrors.rethrowIfFatal(failure);
                    warn.accept("Turboism hook cleanup failed safely: " + entry.id + " phase=" + phase);
                }
            }
            if (!deferredEntries.isEmpty()) {
                try {
                    restoreBatch.flush(owner -> settleClosed((Entry) owner, info, phase), owner -> {
                        final Entry failed = (Entry) owner;
                        failed.state.compareAndSet(Entry.CLOSING, Entry.RETRY);
                        warn.accept("Turboism hook cleanup failed safely: " + failed.id + " phase=" + phase);
                    });
                } finally {
                    for (final Entry pending : deferredEntries) {
                        pending.state.compareAndSet(Entry.CLOSING, Entry.RETRY);
                    }
                }
            }
        }
    }

    private void settleClosed(final Entry entry, final Consumer<String> info, final String phase) {
        entry.state.set(Entry.CLOSED);
        entries.remove(entry);
        if (entry.processExit) {
            info.accept(entry.id + " cleanup=COMPLETE phase=" + phase);
        }
    }

    private static final class Entry {
        private static final int ACTIVE = 0;
        private static final int CLOSING = 1;
        private static final int RETRY = 2;
        private static final int CLOSED = 3;

        private final String id;
        private final AutoCloseable handle;
        private final boolean processExit;
        private final HookContributor.Phase phase;
        private final AtomicInteger state = new AtomicInteger(ACTIVE);

        private Entry(
                final String id,
                final AutoCloseable handle,
                final boolean processExit,
                final HookContributor.Phase phase) {
            this.id = id;
            this.handle = handle;
            this.processExit = processExit;
            this.phase = phase;
        }

        private boolean isActive() {
            return state.get() == ACTIVE;
        }

        /** Claims this entry for one close pass so racing passes skip it. */
        private boolean tryBeginClose() {
            while (true) {
                final int current = state.get();
                if (current != ACTIVE && current != RETRY) {
                    return false;
                }
                if (state.compareAndSet(current, CLOSING)) {
                    return true;
                }
            }
        }
    }
}
