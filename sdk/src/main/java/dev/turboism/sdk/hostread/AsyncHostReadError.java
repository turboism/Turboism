package dev.turboism.sdk.hostread;

import java.util.Objects;

/**
 * Terminal failure detail attached to a rejected submission or a non-successful
 * {@link AsyncHostReadResult}.
 *
 * <p>The message is intended for diagnostics and logs, not for end-user display; it is bounded
 * to 256 characters so a misbehaving host cannot flood a report or a log sink.
 *
 * @param code machine-readable classification the caller is expected to branch on
 * @param message human-readable detail, never blank and never longer than 256 characters
 */
public record AsyncHostReadError(AsyncHostReadErrorCode code, String message) {
    private static final int MAX_MESSAGE_LENGTH = 256;

    /**
     * Creates a new {@code AsyncHostReadError} instance.
     *
     * @param code the code
     * @param message the detail message
     */
    public AsyncHostReadError {
        code = Objects.requireNonNull(code, "code");
        message = Objects.requireNonNull(message, "message");
        if (message.isBlank() || message.length() > MAX_MESSAGE_LENGTH) {
            throw new IllegalArgumentException(
                    "message must be non-blank and at most " + MAX_MESSAGE_LENGTH + " characters");
        }
    }
}
