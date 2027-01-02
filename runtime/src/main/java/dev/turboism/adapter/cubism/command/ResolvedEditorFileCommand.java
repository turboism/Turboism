package dev.turboism.adapter.cubism.command;

import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Runtime-only resolved file command; paths never cross the SDK boundary.
 *
 * @param command the command
 * @param file the file
 * @param overwritePolicy the overwrite policy
 * @param bundleScoped whether bundle scoped is enabled
 * @param options the options
 */
public record ResolvedEditorFileCommand(
        EditorFileCommand command,
        Path file,
        EditorOverwritePolicy overwritePolicy,
        boolean bundleScoped,
        Optional<EditorFileCommandOptions> options) {
    /**
     * Creates a single-file resolved command with default command options.
     *
     * @param command the SDK file command to execute
     * @param file the resolved filesystem target path
     * @param overwritePolicy the overwrite policy applied to the target path
     */
    public ResolvedEditorFileCommand(
            final EditorFileCommand command, final Path file, final EditorOverwritePolicy overwritePolicy) {
        this(command, file, overwritePolicy, false, Optional.empty());
    }

    /**
     * Creates a resolved command with explicit bundle scope and default command options.
     *
     * @param command the SDK file command to execute
     * @param file the resolved filesystem target path
     * @param overwritePolicy the overwrite policy applied to the target path
     * @param bundleScoped whether the grant authorizes multi-file bundle output inside the target directory
     */
    public ResolvedEditorFileCommand(
            final EditorFileCommand command,
            final Path file,
            final EditorOverwritePolicy overwritePolicy,
            final boolean bundleScoped) {
        this(command, file, overwritePolicy, bundleScoped, Optional.empty());
    }

    /**
     * Validates and normalizes a resolved file command.
     *
     * @param command the SDK file command to execute
     * @param file the resolved filesystem target path
     * @param overwritePolicy the overwrite policy applied to the target path
     * @param bundleScoped whether the grant authorizes multi-file bundle output inside the target directory
     * @param options optional command-specific typed options; must match {@code command} when present
     */
    public ResolvedEditorFileCommand {
        command = Objects.requireNonNull(command, "command");
        file = Objects.requireNonNull(file, "file").toAbsolutePath().normalize();
        overwritePolicy = Objects.requireNonNull(overwritePolicy, "overwritePolicy");
        options = Objects.requireNonNull(options, "options");
        if (options.isPresent() && !options.get().supports(command)) {
            throw new IllegalArgumentException(
                    "options " + options.get().getClass().getSimpleName() + " are not valid for command " + command);
        }
    }

    /**
     * @return the id of the underlying SDK command, so a result can be correlated back to the
     *     plugin request that produced it
     */
    public String commandId() {
        return command.id();
    }

    boolean isOffEdtCommand() {
        return command == EditorFileCommand.OPEN
                || command == EditorFileCommand.REIMPORT_PSD
                || command == EditorFileCommand.IMPORT_MOTION
                || command == EditorFileCommand.EXPORT_MOTION
                || command == EditorFileCommand.EXPORT_MODEL_PART_PACKAGE
                || command == EditorFileCommand.IMPORT_MODEL_PART_PACKAGE
                || command == EditorFileCommand.EXPORT_PNG_SEQUENCE
                || command == EditorFileCommand.EXPORT_EMBEDDED_MODEL
                || command == EditorFileCommand.REPLACE_MODEL
                || command == EditorFileCommand.REPLACE_MODEL_RESOURCE;
    }
}
