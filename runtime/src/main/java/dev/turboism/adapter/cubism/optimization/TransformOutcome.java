package dev.turboism.adapter.cubism.optimization;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe holder for a {@link java.lang.instrument.ClassFileTransformer}'s latest outcome enum
 * value and optional diagnostic text.
 *
 * @param <E> transformer-specific outcome enum type
 */
public final class TransformOutcome<E extends Enum<E>> {

    private final AtomicReference<E> outcome;
    private final AtomicReference<String> diagnostic = new AtomicReference<>("");

    /**
     * Creates a tracker initialized to {@code initialOutcome} with empty diagnostic text.
     *
     * @param initialOutcome starting outcome value before any target class is seen
     */
    public TransformOutcome(final E initialOutcome) {
        this.outcome = new AtomicReference<>(Objects.requireNonNull(initialOutcome, "initialOutcome"));
    }

    /**
     * Returns the latest recorded outcome.
     *
     * @return the outcome
     */
    public E outcome() {
        return outcome.get();
    }

    /**
     * Returns the latest recorded diagnostic text, or the empty string when none is set.
     *
     * @return the diagnostic
     */
    public String diagnostic() {
        return diagnostic.get();
    }

    /**
     * Updates the outcome without modifying the stored diagnostic text.
     *
     * @param nextOutcome the next outcome
     */
    public void set(final E nextOutcome) {
        outcome.set(Objects.requireNonNull(nextOutcome, "nextOutcome"));
    }

    /**
     * Updates both the outcome and diagnostic text ({@code null} is normalized to {@code ""}).
     *
     * @param nextOutcome the next outcome
     * @param nextDiagnostic the next diagnostic
     */
    public void record(final E nextOutcome, final String nextDiagnostic) {
        outcome.set(Objects.requireNonNull(nextOutcome, "nextOutcome"));
        diagnostic.set(nextDiagnostic == null ? "" : nextDiagnostic);
    }

    /**
     * Stores {@code nextDiagnostic} only if the current diagnostic text is empty.
     *
     * @param nextDiagnostic the next diagnostic
     */
    public void setDiagnosticIfEmpty(final String nextDiagnostic) {
        diagnostic.compareAndSet("", nextDiagnostic == null ? "" : nextDiagnostic);
    }

    /**
     * Atomically updates the outcome to {@code updated} if the current value equals {@code expected}.
     *
     * @param expected the expected
     * @param updated the updated
     * @return {@code true} if compare and set succeeds
     */
    public boolean compareAndSet(final E expected, final E updated) {
        return outcome.compareAndSet(
                Objects.requireNonNull(expected, "expected"), Objects.requireNonNull(updated, "updated"));
    }
}
