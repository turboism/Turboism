package dev.turboism.plugin.rotationchainikfk.ui;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Strictly event-driven coalescing task dispatcher that collapses bursts of triggers into at most
 * one queued execution on the target UI dispatcher without timers or polling loops.
 */
public final class CoalescedUiTask {

    private final Consumer<Runnable> dispatcher;
    private final AtomicBoolean pending = new AtomicBoolean();

    /**
     * Creates a coalescing task backed by the given UI dispatcher.
     *
     * @param dispatcher UI task dispatcher (for example {@code SwingUtilities::invokeLater})
     */
    public CoalescedUiTask(final Consumer<Runnable> dispatcher) {
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
    }

    /**
     * Queues {@code task} on the UI dispatcher if no execution is currently pending.
     *
     * @param task runnable to execute once on the dispatcher
     */
    public void enqueue(final Runnable task) {
        Objects.requireNonNull(task, "task");
        if (!pending.compareAndSet(false, true)) {
            return;
        }
        dispatcher.accept(() -> {
            if (!pending.compareAndSet(true, false)) {
                return;
            }
            task.run();
        });
    }

    /** Cancels any pending coalesced execution before it runs. */
    public void cancel() {
        pending.set(false);
    }
}
