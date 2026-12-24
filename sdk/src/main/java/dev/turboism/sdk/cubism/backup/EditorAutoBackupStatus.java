package dev.turboism.sdk.cubism.backup;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable per-document auto-backup snapshot (host {@code IFileContent} view).
 *
 * <p>Times are epoch milliseconds. The projection stays privacy-safe like its
 * event counterpart {@link BackupDocumentStatus}: it names the document but
 * never exposes the document's host file path.</p>
 *
 * @param documentName the document name
 * @param lastAutoBackupTimeMillis the last auto backup time millis
 * @param lastSavedTimeMillis the last saved time millis
 * @param modifiedAfterSaving the modified after saving
 */
@CubismEditor
public record EditorAutoBackupStatus(
        String documentName, long lastAutoBackupTimeMillis, long lastSavedTimeMillis, boolean modifiedAfterSaving) {

    /**
     * Creates a new {@code EditorAutoBackupStatus} instance.
     *
     * @param documentName the document name
     * @param lastAutoBackupTimeMillis the last auto backup time millis
     * @param lastSavedTimeMillis the last saved time millis
     * @param modifiedAfterSaving the modified after saving
     */
    public EditorAutoBackupStatus {
        if (documentName == null || documentName.isBlank()) {
            throw new IllegalArgumentException("documentName must not be blank");
        }
    }
}
