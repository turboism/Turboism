package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import java.util.Objects;

/** Validated file-backed Editor command without exposing a filesystem path. */
@CubismEditor
public record EditorFileCommandRequest(
        EditorFileCommand command, UserFileHandle file, EditorOverwritePolicy overwritePolicy) {
    public EditorFileCommandRequest {
        command = Objects.requireNonNull(command, "command");
        file = Objects.requireNonNull(file, "file");
        overwritePolicy = Objects.requireNonNull(overwritePolicy, "overwritePolicy");
        if (file.state() != UserFileHandleState.ACTIVE) {
            throw new IllegalArgumentException("file grant must be active");
        }
        if (file.mode() != command.mode()) {
            throw new IllegalArgumentException("file grant mode does not match command");
        }
        if (command == EditorFileCommand.EXPORT_EMBEDDED_MODEL && !file.isBundleGrant()) {
            throw new IllegalArgumentException("EXPORT_EMBEDDED_MODEL requires a bundle-scoped write grant");
        }
        if (command != EditorFileCommand.EXPORT_EMBEDDED_MODEL && file.isBundleGrant()) {
            throw new IllegalArgumentException("bundle-scoped write grant is only valid for EXPORT_EMBEDDED_MODEL");
        }
    }

    /** @return the host command identifier of the requested file command, for logging and dispatch */
    public String commandId() {
        return command.id();
    }
}
