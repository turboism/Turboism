package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import java.util.Objects;
import java.util.Optional;

/**
 * Validated file-backed Editor command without exposing a filesystem path.
 *
 * @param command the typed file command to invoke
 * @param file active opaque user-file grant matching {@code command.mode()}
 * @param overwritePolicy overwrite policy applied for write commands
 * @param options optional command-specific typed options; must match {@code command} when present
 */
@CubismEditor
public record EditorFileCommandRequest(
        EditorFileCommand command,
        UserFileHandle file,
        EditorOverwritePolicy overwritePolicy,
        Optional<EditorFileCommandOptions> options) {

    /**
     * Creates a validated file command request using default command options.
     *
     * @param command the typed file command to invoke
     * @param file active opaque user-file grant matching {@code command.mode()}
     * @param overwritePolicy overwrite policy applied for write commands
     */
    public EditorFileCommandRequest(
            final EditorFileCommand command, final UserFileHandle file, final EditorOverwritePolicy overwritePolicy) {
        this(command, file, overwritePolicy, Optional.empty());
    }

    /**
     * Creates a new {@code EditorFileCommandRequest} instance.
     *
     * @param command the command
     * @param file the file
     * @param overwritePolicy the overwrite policy
     * @param options the options
     */
    public EditorFileCommandRequest {
        command = Objects.requireNonNull(command, "command");
        file = Objects.requireNonNull(file, "file");
        overwritePolicy = Objects.requireNonNull(overwritePolicy, "overwritePolicy");
        options = Objects.requireNonNull(options, "options");
        if (file.state() != UserFileHandleState.ACTIVE) {
            throw new IllegalArgumentException("file grant must be active");
        }
        if (file.mode() != command.mode()) {
            throw new IllegalArgumentException("file grant mode does not match command");
        }
        final boolean requiresBundle =
                command == EditorFileCommand.EXPORT_EMBEDDED_MODEL || command == EditorFileCommand.EXPORT_PNG_SEQUENCE;
        if (requiresBundle && !file.isBundleGrant()) {
            throw new IllegalArgumentException(command + " requires a bundle-scoped write grant");
        }
        if (!requiresBundle && file.isBundleGrant()) {
            throw new IllegalArgumentException(
                    "bundle-scoped write grant is only valid for EXPORT_EMBEDDED_MODEL and EXPORT_PNG_SEQUENCE");
        }
        if (options.isPresent() && !options.get().supports(command)) {
            throw new IllegalArgumentException(
                    "options " + options.get().getClass().getSimpleName() + " are not valid for command " + command);
        }
    }

    /** @return the host command identifier of the requested file command, for logging and dispatch */
    public String commandId() {
        return command.id();
    }
}
