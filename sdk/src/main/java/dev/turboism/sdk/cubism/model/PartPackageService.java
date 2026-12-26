package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.ui.UserFileHandle;
import java.util.Objects;

/**
 * Typed domain service for modal-free inspection, export, and import of Cubism {@code .cmp3}
 * reusable model part packages.
 */
@CubismEditor(from = "5.0.00")
public interface PartPackageService {

    /**
     * Reports whether a live host part-package provider is attached.
     *
     * @return {@code true} when backed by a live Cubism host
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Performs a read-only preflight inspection of an authorized {@code .cmp3} file without
     * mutating the active model or displaying any modal dialog.
     *
     * @param readGrant active {@code READ} user-file grant pointing to a {@code .cmp3} archive
     * @return preflight metadata summary including build compatibility and resource counts
     */
    PartPackageSummary inspect(UserFileHandle readGrant);

    /**
     * Exports the requested Parts from the active modeling document to an authorized {@code .cmp3}
     * destination without modal dialogs.
     *
     * @param writeGrant active {@code WRITE} user-file grant for the target {@code .cmp3} file
     * @param overwritePolicy overwrite policy for an existing destination file
     * @param options typed export options declaring the Part IDs and subtree inclusion flag
     * @return command execution result
     */
    EditorCommandResult exportParts(
            UserFileHandle writeGrant,
            EditorOverwritePolicy overwritePolicy,
            EditorModelPartPackageExportOptions options);

    /**
     * Imports an authorized {@code .cmp3} part package into the active modeling document inside a
     * single native Undo group without modal dialogs.
     *
     * @param readGrant active {@code READ} user-file grant for the source {@code .cmp3} file
     * @param options typed import options declaring optional parent Part and conflict policy
     * @return command execution result
     */
    EditorCommandResult importParts(UserFileHandle readGrant, EditorModelPartPackageImportOptions options);

    /**
     * Returns a fail-closed sentinel when no native part-package provider is installed.
     *
     * @return unavailable sentinel service
     */
    static PartPackageService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Fail-closed sentinel implementation. */
    final class Unavailable implements PartPackageService {
        static final Unavailable INSTANCE = new Unavailable();

        private Unavailable() {}

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public PartPackageSummary inspect(final UserFileHandle readGrant) {
            Objects.requireNonNull(readGrant, "readGrant");
            throw new UnsupportedOperationException("Part package inspection is unavailable.");
        }

        @Override
        public EditorCommandResult exportParts(
                final UserFileHandle writeGrant,
                final EditorOverwritePolicy overwritePolicy,
                final EditorModelPartPackageExportOptions options) {
            Objects.requireNonNull(writeGrant, "writeGrant");
            Objects.requireNonNull(overwritePolicy, "overwritePolicy");
            Objects.requireNonNull(options, "options");
            return new EditorCommandResult(
                    EditorCommandResult.Status.UNAVAILABLE, EditorFileCommand.EXPORT_MODEL_PART_PACKAGE.id());
        }

        @Override
        public EditorCommandResult importParts(
                final UserFileHandle readGrant, final EditorModelPartPackageImportOptions options) {
            Objects.requireNonNull(readGrant, "readGrant");
            Objects.requireNonNull(options, "options");
            return new EditorCommandResult(
                    EditorCommandResult.Status.UNAVAILABLE, EditorFileCommand.IMPORT_MODEL_PART_PACKAGE.id());
        }
    }
}
