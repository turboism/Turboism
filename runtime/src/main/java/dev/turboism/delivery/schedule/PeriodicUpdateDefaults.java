package dev.turboism.delivery.schedule;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Shared timing constants and duration validation helpers for periodic runtime update services. */
public final class PeriodicUpdateDefaults {

    /** Default delay after startup before the first automatic update check runs (15 seconds). */
    public static final Duration STARTUP_DELAY = Duration.ofSeconds(15);

    /** Default interval between recurring automatic update checks within a session (24 hours). */
    public static final Duration AUTOMATIC_INTERVAL = Duration.ofHours(24);

    private PeriodicUpdateDefaults() {}

    /**
     * Validates that {@code value} is non-null and non-negative.
     *
     * @param value duration to validate
     * @param name parameter name for error messages
     * @return validated duration
     */
    public static Duration requireNonNegative(final Duration value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return value;
    }

    /**
     * Validates that {@code value} is non-null and strictly positive.
     *
     * @param value duration to validate
     * @param name parameter name for error messages
     * @return validated duration
     */
    public static Duration requirePositive(final Duration value, final String name) {
        requireNonNegative(value, name);
        if (value.isZero()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    /**
     * Returns the remaining positive delay until {@code target}, or {@code dueDelay} if {@code target}
     * is now or in the past.
     *
     * @param clock time source
     * @param target target instant for the next check
     * @param dueDelay fallback delay when already due
     * @return positive delay until the next scheduled check
     */
    public static Duration remainingUntil(final Clock clock, final Instant target, final Duration dueDelay) {
        Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(dueDelay, "dueDelay");
        final Duration remaining = Duration.between(clock.instant(), target);
        return remaining.isNegative() || remaining.isZero() ? dueDelay : remaining;
    }
}
