package dev.turboism.update.discovery;

import dev.turboism.internal.core.CoreUpdateService.Snapshot;
import dev.turboism.internal.core.CoreUpdateService.Status;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Future;

/** Factory and scheduling-delay helpers for framework update discovery snapshots. */
public final class UpdateSnapshotFactory {

    private UpdateSnapshotFactory() {}

    /**
     * Builds a {@link Status#CHECKING} snapshot.
     *
     * @param installedVersion installed framework version string
     * @param userInitiated whether triggered by an explicit user action
     * @return checking snapshot
     */
    public static Snapshot checking(final String installedVersion, final boolean userInitiated) {
        return new Snapshot(
                Status.CHECKING, installedVersion, Optional.empty(), OptionalLong.empty(), userInitiated, false);
    }

    /**
     * Builds a {@link Status#UNAVAILABLE} snapshot.
     *
     * @param installedVersion installed framework version string
     * @param userInitiated whether triggered by an explicit user action
     * @return unavailable snapshot
     */
    public static Snapshot unavailable(final String installedVersion, final boolean userInitiated) {
        return new Snapshot(
                Status.UNAVAILABLE, installedVersion, Optional.empty(), OptionalLong.empty(), userInitiated, false);
    }

    /**
     * Builds a {@link Status#DISABLED} snapshot.
     *
     * @param installedVersion installed framework version string
     * @param userInitiated whether triggered by an explicit user action
     * @return disabled snapshot
     */
    public static Snapshot disabled(final String installedVersion, final boolean userInitiated) {
        return new Snapshot(
                Status.DISABLED, installedVersion, Optional.empty(), OptionalLong.empty(), userInitiated, false);
    }

    /**
     * Builds a {@link Status#CLOSED} snapshot.
     *
     * @param installedVersion installed framework version string
     * @return closed snapshot
     */
    public static Snapshot closed(final String installedVersion) {
        return new Snapshot(Status.CLOSED, installedVersion, Optional.empty(), OptionalLong.empty(), false, false);
    }

    /**
     * Builds a {@link Status#UP_TO_DATE} snapshot carrying optional localized release notes.
     *
     * @param installedVersion installed framework version string
     * @param userInitiated whether triggered by an explicit user action
     * @param releaseNotes release notes map for the installed build, or empty map
     * @return up-to-date snapshot
     */
    public static Snapshot upToDate(
            final String installedVersion, final boolean userInitiated, final Map<String, String> releaseNotes) {
        return new Snapshot(
                Status.UP_TO_DATE,
                installedVersion,
                Optional.empty(),
                OptionalLong.empty(),
                userInitiated,
                false,
                Optional.empty(),
                Optional.empty(),
                releaseNotes);
    }

    /**
     * Computes the delay until the next automatic check based on the last attempt timestamp.
     *
     * @param lastAutomaticAttempt last persisted automatic attempt instant
     * @param clock time source
     * @param automaticInterval recurring automatic check interval
     * @param dueDelay fallback delay when the interval has already elapsed
     * @return delay before the next automatic check
     */
    public static Duration nextAutomaticDelay(
            final Optional<Instant> lastAutomaticAttempt,
            final Clock clock,
            final Duration automaticInterval,
            final Duration dueDelay) {
        return lastAutomaticAttempt
                .map(value -> remainingUntil(clock, value.plus(automaticInterval), dueDelay))
                .orElse(dueDelay);
    }

    private static Duration remainingUntil(final Clock clock, final Instant target, final Duration dueDelay) {
        final Duration remaining = Duration.between(clock.instant(), target);
        return remaining.isNegative() || remaining.isZero() ? dueDelay : remaining;
    }

    /**
     * Best-effort cancellation for an in-flight {@link CompletionStage} exposing {@link Future}.
     *
     * @param stage nullable completion stage to cancel
     */
    public static void cancelStage(final CompletionStage<?> stage) {
        if (stage instanceof Future<?> future) {
            try {
                future.cancel(true);
            } catch (RuntimeException ignored) {
                // Some CompletionStage implementations expose a non-cancellable Future view.
            }
        }
    }
}
