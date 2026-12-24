package dev.turboism.sdk.cubism.backup;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Privacy-safe document status included in a backup completion observation.
 *
 * <p>Unlike the command/query {@link EditorAutoBackupStatus}, this event projection
 * omits the host document path.</p>
 *
 * @param documentName the document name
 * @param lastAutoBackupTimeMillis the last auto backup time millis
 * @param lastSavedTimeMillis the last saved time millis
 * @param modifiedAfterSaving the modified after saving
 */
@CubismEditor
public record BackupDocumentStatus(
        String documentName, long lastAutoBackupTimeMillis, long lastSavedTimeMillis, boolean modifiedAfterSaving) {
    /**
     * Creates a new {@code BackupDocumentStatus} instance.
     *
     * @param documentName the document name
     * @param lastAutoBackupTimeMillis the last auto backup time millis
     * @param lastSavedTimeMillis the last saved time millis
     * @param modifiedAfterSaving the modified after saving
     */
    public BackupDocumentStatus {
        Objects.requireNonNull(documentName, "documentName");
        if (documentName.isBlank()) {
            throw new IllegalArgumentException("documentName must not be blank");
        }
    }
}
