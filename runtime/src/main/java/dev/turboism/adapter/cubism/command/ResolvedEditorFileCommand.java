package dev.turboism.adapter.cubism.command;

import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import java.nio.file.Path;
import java.util.Objects;

/** Runtime-only resolved file command; paths never cross the SDK boundary. */
public record ResolvedEditorFileCommand(
        EditorFileCommand command, Path file, EditorOverwritePolicy overwritePolicy, boolean bundleScoped) {
    public ResolvedEditorFileCommand(
            final EditorFileCommand command, final Path file, final EditorOverwritePolicy overwritePolicy) {
        this(command, file, overwritePolicy, false);
    }

    /**
     * Validates and normalizes a resolved file command.
     *
     * @param command the SDK file command to execute
     * @param file the resolved filesystem target path
     * @param overwritePolicy the overwrite policy applied to the target path
     * @param bundleScoped whether the grant authorizes multi-file bundle output inside the target directory
     */
    public ResolvedEditorFileCommand {
        command = Objects.requireNonNull(command, "command");
        file = Objects.requireNonNull(file, "file").toAbsolutePath().normalize();
        overwritePolicy = Objects.requireNonNull(overwritePolicy, "overwritePolicy");
    }

    /**
     * @return the id of the underlying SDK command, so a result can be correlated back to the
     *     plugin request that produced it
     */
    public String commandId() {
        return command.id();
    }
}
