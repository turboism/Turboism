package dev.turboism.ui.appearance.control;

import dev.turboism.ui.host.EdtDispatch;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;

/** Event-driven Swing EDT coalescer that collapses duplicate off-EDT triggers into a single run. */
final class CoalescedEdtAction {
    private final Runnable action;
    private final AtomicBoolean pending = new AtomicBoolean();

    /**
     * Creates a coalesced EDT action for {@code action}.
     *
     * @param action callback to invoke on the Swing event dispatch thread; must not be {@code null}
     */
    CoalescedEdtAction(final Runnable action) {
        this.action = Objects.requireNonNull(action, "action");
    }

    /**
     * Runs the action inline when called on the EDT, or schedules a single coalesced invocation via
     * {@link SwingUtilities#invokeLater(Runnable)} when called off the EDT.
     */
    void trigger() {
        if (SwingUtilities.isEventDispatchThread()) {
            pending.set(false);
            action.run();
            return;
        }
        if (!pending.compareAndSet(false, true)) return;
        EdtDispatch.postDeferred("coalesced-edt-action", () -> {
            if (pending.compareAndSet(true, false)) {
                action.run();
            }
        });
    }

    /** Cancels any pending off-EDT invocation that has not yet begun running on the EDT. */
    void clearPending() {
        pending.set(false);
    }
}
