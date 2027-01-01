package dev.turboism.pluginmanagement.update;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.delivery.schedule.PeriodicCheckScheduler;
import dev.turboism.delivery.schedule.PeriodicUpdateDefaults;
import dev.turboism.delivery.schedule.SnapshotEventBroadcaster;
import dev.turboism.sdk.plugin.Registration;
import java.time.Duration;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Facade combining {@link PeriodicCheckScheduler} and {@link SnapshotEventBroadcaster} for
 * background plugin auto-updates.
 *
 * @param <S> immutable auto-updater snapshot type
 */
public final class PluginAutoUpdateScheduleSupport<S> {

    /** Default delay after shell startup before the first automatic plugin update check (15s). */
    public static final Duration STARTUP_DELAY = PeriodicUpdateDefaults.STARTUP_DELAY;

    /** Default interval between recurring automatic plugin update checks (24h). */
    public static final Duration AUTOMATIC_INTERVAL = PeriodicUpdateDefaults.AUTOMATIC_INTERVAL;

    /**
     * Generation/state delivery gate for snapshot broadcasts.
     *
     * @param <S> snapshot type
     */
    @FunctionalInterface
    public interface SnapshotGate<S> {
        /**
         * Returns {@code true} if {@code snapshot} for {@code expectedGeneration} is still current.
         *
         * @param snapshot snapshot candidate
         * @param expectedGeneration generation captured when the snapshot was produced
         * @return {@code true} to allow delivery
         */
        boolean isCurrent(S snapshot, long expectedGeneration);
    }

    private final PeriodicCheckScheduler periodicScheduler;
    private final SnapshotEventBroadcaster<S> broadcaster;

    /**
     * Creates a scheduling and snapshot-broadcast coordinator.
     *
     * @param scheduler runtime event scheduler
     * @param timerRejectedDiagnostic diagnostic code emitted on timer rejection
     * @param diagnostic diagnostic consumer
     * @param internalOwnerId stable internal event broker owner ID
     * @param snapshotType runtime class token for type-safe snapshot delivery
     * @param gate delivery gate checking snapshot generation currency
     */
    public PluginAutoUpdateScheduleSupport(
            final RuntimeScheduler scheduler,
            final String timerRejectedDiagnostic,
            final Consumer<String> diagnostic,
            final String internalOwnerId,
            final Class<S> snapshotType,
            final SnapshotGate<S> gate) {
        this.periodicScheduler = new PeriodicCheckScheduler(scheduler, timerRejectedDiagnostic, diagnostic);
        this.broadcaster = new SnapshotEventBroadcaster<>(internalOwnerId, snapshotType, gate::isCurrent, true, null);
    }

    /**
     * Validates a non-negative duration.
     *
     * @param value duration to validate
     * @param name parameter name
     * @return validated duration
     */
    public static Duration requireNonNegative(final Duration value, final String name) {
        return PeriodicUpdateDefaults.requireNonNegative(value, name);
    }

    /**
     * Validates a strictly positive duration.
     *
     * @param value duration to validate
     * @param name parameter name
     * @return validated duration
     */
    public static Duration requirePositive(final Duration value, final String name) {
        return PeriodicUpdateDefaults.requirePositive(value, name);
    }

    /**
     * Schedules a single-shot check if {@code canSchedule} evaluates to {@code true}.
     *
     * @param delay single-shot delay
     * @param canSchedule eligibility gate
     * @param task callback invoked when the timer fires
     */
    public void scheduleIfEligible(final Duration delay, final BooleanSupplier canSchedule, final Runnable task) {
        periodicScheduler.scheduleIfEligible(delay, canSchedule, task);
    }

    /**
     * Returns whether a periodic check timer is currently pending.
     *
     * @return {@code true} if a timer is armed
     */
    public boolean hasPendingTimer() {
        return periodicScheduler.hasPendingTimer();
    }

    /** Cancels any pending periodic check timer. */
    public void cancelTimer() {
        periodicScheduler.cancel();
    }

    /**
     * Attaches a session event broker and migrates active subscriptions.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        broadcaster.attachEventBroker(broker);
    }

    /**
     * Subscribes a listener to snapshot broadcasts.
     *
     * @param listener snapshot consumer
     * @return registration handle
     */
    public Registration subscribe(final Consumer<S> listener) {
        return broadcaster.subscribe(listener);
    }

    /**
     * Synchronously publishes a snapshot if it passes the delivery gate.
     *
     * @param snapshot snapshot candidate
     * @param expectedGeneration generation associated with {@code snapshot}
     */
    public void publish(final S snapshot, final long expectedGeneration) {
        broadcaster.publish(snapshot, expectedGeneration);
    }

    /**
     * Closes the broadcaster and returns detached registrations to close outside caller locks.
     *
     * @return detached registrations
     */
    public List<Registration> closeAndDetach() {
        return broadcaster.closeAndDetach();
    }
}
