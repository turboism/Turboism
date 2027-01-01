package dev.turboism.plugin.frameanimation.ui;

import java.util.Objects;

/**
 * Structured outcome returned by the host import handler to {@link FrameAnimationDialog}.
 */
public sealed interface ImportOutcome permits ImportOutcome.Success, ImportOutcome.Failure {

    /**
     * Reports whether the import committed successfully.
     *
     * @return {@code true} when the import succeeded
     */
    boolean isSuccess();

    /**
     * Returns the singleton successful import outcome.
     *
     * @return a {@link Success} outcome
     */
    static Success success() {
        return Success.INSTANCE;
    }

    /**
     * Creates a failed import outcome carrying a localized error message.
     *
     * @param message localized error message for inline display in the wizard
     * @return a {@link Failure} outcome
     */
    static Failure failure(final String message) {
        return new Failure(message);
    }

    /**
     * Indicates that the host authoring transaction committed successfully.
     */
    record Success() implements ImportOutcome {
        static final Success INSTANCE = new Success();

        @Override
        public boolean isSuccess() {
            return true;
        }
    }

    /**
     * Indicates that the import failed or aborted and carries a localized failure reason.
     *
     * @param message localized error message
     */
    record Failure(String message) implements ImportOutcome {
        /**
         * Creates a validated failure outcome.
         *
         * @param message localized error message
         */
        public Failure {
            Objects.requireNonNull(message, "message");
            message = message.strip();
            if (message.isEmpty()) {
                throw new IllegalArgumentException("message must not be blank");
            }
        }

        @Override
        public boolean isSuccess() {
            return false;
        }
    }
}
