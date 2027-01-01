package dev.turboism.delivery.schedule;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.RuntimeTimerHandle;
import dev.turboism.core.runtime.RuntimeTimerSubmission;
import java.time.Duration;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Event-driven single-shot periodic check scheduler backed by {@link RuntimeScheduler}.
 *
 * <p>Tracks at most one pending {@link RuntimeTimerHandle} at a time, cancels any prior timer before
 * scheduling a new single-shot check, enforces caller-supplied automatic-update enablement gates
 * (such as {@code UpdatePreferencesStore} toggles and Safe Mode checks), and reports scheduler
 * rejections via a diagnostic code.</p>
 */
public final class PeriodicCheckScheduler {

    private final RuntimeScheduler scheduler;
    private final String timerRejectedDiagnostic;
    private final Consumer<String> diagnostic;
    private RuntimeTimerHandle activeTimer;

    /**
     * Creates a single-shot periodic check scheduler.
     *
     * @param scheduler runtime event scheduler
     * @param timerRejectedDiagnostic diagnostic code emitted when {@link RuntimeScheduler} rejects submission
     * @param diagnostic diagnostic consumer
     */
    public PeriodicCheckScheduler(
            final RuntimeScheduler scheduler,
            final String timerRejectedDiagnostic,
            final Consumer<String> diagnostic) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.timerRejectedDiagnostic = Objects.requireNonNull(timerRejectedDiagnostic, "timerRejectedDiagnostic");
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
    }

    /**
     * Cancels any active timer and schedules a single-shot check after {@code delay} if {@code canSchedule}
     * evaluates to {@code true}. Must be invoked while holding the caller's state lock.
     *
     * @param delay single-shot delay before invoking {@code task}
     * @param canSchedule gate checking started/not-closed/preference-enabled/not-safe-mode state
     * @param task callback invoked when the single-shot timer fires
     */
    public void scheduleIfEligible(final Duration delay, final BooleanSupplier canSchedule, final Runnable task) {
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(canSchedule, "canSchedule");
        Objects.requireNonNull(task, "task");
        cancel();
        if (!canSchedule.getAsBoolean()) {
            return;
        }
        final RuntimeTimerSubmission submission;
        try {
            // ast-grep-ignore: no-self-rescheduling-timer (single-shot event-driven periodic update check)
            submission = scheduler.schedule(delay, task);
        } catch (RuntimeException rejected) {
            diagnostic.accept(timerRejectedDiagnostic);
            return;
        }
        if (submission.accepted()) {
            activeTimer = submission.handle();
        } else {
            diagnostic.accept(timerRejectedDiagnostic);
        }
    }

    /**
     * Returns whether a single-shot timer is currently armed. Must be called under caller lock.
     *
     * @return {@code true} if an automatic check timer is pending
     */
    public boolean hasPendingTimer() {
        return activeTimer != null;
    }

    /** Cancels and clears any pending timer without propagating runtime cancellation errors. */
    public void cancel() {
        final RuntimeTimerHandle timer = activeTimer;
        activeTimer = null;
        if (timer != null) {
            try {
                timer.cancel();
            } catch (RuntimeException ignored) {
                // Best-effort timer cancellation.
            }
        }
    }
}
