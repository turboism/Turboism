package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Sanitized result of one semantic Editor command invocation.
 *
 * @param status the status
 * @param commandId the command ID
 */
@CubismEditor
public record EditorCommandResult(Status status, String commandId) {
    /**
     * Creates a new {@code EditorCommandResult} instance.
     *
     * @param status the status
     * @param commandId the command ID
     */
    public EditorCommandResult {
        status = Objects.requireNonNull(status, "status");
        commandId = requireText(commandId, "commandId");
    }

    /**
     * @return whether the invocation completed with {@link Status#EXECUTED}; a legitimate
     *     no-op still reports {@code EXECUTED}, while a non-executed status — in
     *     particular {@code FAILED} — does not prove the host applied no effects or that
     *     a retry is safe
     */
    public boolean executed() {
        return status == Status.EXECUTED;
    }

    /**
     * Outcome of one command invocation. {@code EXECUTED} means the host carried the
     * command out, which can include a recognized no-op; it does not by itself imply a
     * document change, dirty state or an Undo entry.
     */
    @CubismEditor
    public enum Status {
        /** Executed option. */
        EXECUTED,
        /** Unavailable option. */
        UNAVAILABLE,
        /** Invalid state option. */
        INVALID_STATE,
        /** Unsupported version option. */
        UNSUPPORTED_VERSION,
        /** Permission denied option. */
        PERMISSION_DENIED,
        /** Rejected option. */
        REJECTED,
        /** Failed option. */
        FAILED
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) throw new IllegalArgumentException(name + " must not be blank");
        return value;
    }
}
