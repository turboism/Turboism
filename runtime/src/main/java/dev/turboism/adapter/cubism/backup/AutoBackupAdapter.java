package dev.turboism.adapter.cubism.backup;

import java.io.File;
import java.util.List;
import java.util.Objects;

/**
 * Adapter seam for the host auto-backup manager (CEAutobackupManager).
 *
 * <p>The connected adapter dispatches every host operation onto the host UI
 * thread (EDT) and delegates to the exact-version verified
 * {@link HostOperations}. The safe-mode adapter fails closed: every operation
 * throws {@link UnsupportedOperationException} and never touches the host.</p>
 */
public interface AutoBackupAdapter {

    /**
     * Reads the current host settings snapshot (enabled / interval / maxMB / backupDir).
     *
     * @return the settings
     */
    Snapshot settings();

    /**
     * Applies the target settings through the manager setters and reads the
     * result back. Throws on any mutation or readback failure; the caller is
     * responsible for rollback using the observed original snapshot.
     *
     * @param target the target
     * @return the apply settings
     */
    Snapshot applySettings(Snapshot target);

    /**
     * Per-document backup snapshot for every file content of the current pack.
     *
     * @return the documents
     */
    List<Document> documents();

    /** Idempotent pack attach followed by the host's updateAutoBackup trigger. */
    void triggerBackupNow();

    /**
     * Produces the save-triggered backup artifact as a silent pure file copy of
     * the matched pack file content: {@code <name>_backup<yyyy_MMdd_HHmmss>.<ext>}
     * under a temporary {@code turboism-backup-} directory (the host already
     * wrote the document to its original file by the time the save hook fires;
     * no host saveDocument/UI is involved, and no file remains in the host
     * backup directory — the plugin uploads and discards the temp artifact
     * through its {@code BackupArtifactHandle}).
     * Matching prefers the saved document's UID list (modeling
     * {@code getDocumentUID}, animation {@code getSceneDocs} scene UIDs; game-data
     * has no UID mapping) and falls back to name/path matching. Returns the
     * produced artifact, or {@code null} when no pack file content matches the
     * given saved file (the caller fails closed); a missing source or failed
     * copy throws.
     *
     * @param matchFile the match file
     * @param documentUids the document uids
     * @param timestampMillis the timestamp millis
     * @return the save document for
     */
    File saveDocumentFor(File matchFile, List<String> documentUids, long timestampMillis);

    /**
     * @return {@code true} while a live host auto-backup manager backs this
     *         adapter; {@code false} for the safe-mode adapter
     */
    boolean available();

    /**
     * An adapter for when no host auto-backup manager is attached.
     *
     * @return the fail-closed adapter whose every operation throws
     *         {@link UnsupportedOperationException}
     */
    static AutoBackupAdapter safeMode() {
        return SafeMode.INSTANCE;
    }

    /**
     * An adapter that dispatches every operation onto the host UI thread and delegates to
     * the given verified host operations.
     *
     * @param host the exact-version verified host operations, non-null
     * @return an adapter bound to that host
     * @throws NullPointerException if {@code host} is null
     */
    static AutoBackupAdapter connected(final HostOperations host) {
        Objects.requireNonNull(host, "host");
        return new VerifiedDispatchAutoBackupAdapter(host);
    }

    /**
     * Immutable host settings snapshot; {@code backupDir} may be null (fail closed).
     *
     * @param enabled whether enabled is enabled
     * @param intervalMinutes the interval minutes
     * @param maxMB the max mb
     * @param backupDir the backup dir
     */
    record Snapshot(boolean enabled, int intervalMinutes, int maxMB, File backupDir) {

        /**
         * Creates a new {@code Snapshot} instance.
         *
         * @param enabled whether enabled is enabled
         * @param intervalMinutes the interval minutes
         * @param maxMB the max mb
         * @param backupDir the backup dir
         */
        public Snapshot {
            if (intervalMinutes < 0) {
                throw new IllegalArgumentException("intervalMinutes must not be negative");
            }
            if (maxMB < 0) {
                throw new IllegalArgumentException("maxMB must not be negative");
            }
        }
    }

    /**
     * Immutable per-document host snapshot; {@code file} may be null (fail closed).
     *
     * @param name the name
     * @param file the file
     * @param lastAutoBackupTimeMillis the last auto backup time millis
     * @param lastSavedTimeMillis the last saved time millis
     * @param modifiedAfterSaving whether modified after saving is enabled
     */
    record Document(
            String name,
            File file,
            long lastAutoBackupTimeMillis,
            long lastSavedTimeMillis,
            boolean modifiedAfterSaving) {

        /**
         * Creates a new {@code Document} instance.
         *
         * @param name the name
         * @param file the file
         * @param lastAutoBackupTimeMillis the last auto backup time millis
         * @param lastSavedTimeMillis the last saved time millis
         * @param modifiedAfterSaving whether modified after saving is enabled
         */
        public Document {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("document name must not be blank");
            }
        }
    }

    /** Exact-version verified primitive host operations (no dispatch, no orchestration). */
    interface HostOperations {

        /**
         * @return the current host settings snapshot
         */
        Snapshot settings();

        /**
         * @param target the settings to apply through the manager setters
         * @return the settings read back after the mutation
         */
        Snapshot applySettings(Snapshot target);

        /**
         * @return the per-document backup snapshot for every file content of the current pack
         */
        List<Document> documents();

        /**
         * Attaches the current pack idempotently, then triggers the host's
         * updateAutoBackup.
         */
        void triggerBackupNow();

        /**
         * Resolves the host source {@link File} for one matched pack file content
         * without performing any disk copy; see {@link AutoBackupAdapter#saveDocumentFor}.
         *
         * @param matchFile the saved file used for fallback name/path matching
         * @param documentUids the saved document UIDs preferred for matching
         * @return the matched source file, or {@code null} when no pack file content matches
         */
        File resolveDocumentFile(File matchFile, List<String> documentUids);
    }

    /**
     * Fail-closed adapter used when no host is attached: every operation throws
     * {@link UnsupportedOperationException} and nothing is ever called on the host.
     */
    enum SafeMode implements AutoBackupAdapter {
        /** The single fail-closed instance. */
        INSTANCE;

        @Override
        public Snapshot settings() {
            throw new UnsupportedOperationException("auto-backup is not available");
        }

        @Override
        public Snapshot applySettings(final Snapshot target) {
            Objects.requireNonNull(target, "target");
            throw new UnsupportedOperationException("auto-backup is not available");
        }

        @Override
        public List<Document> documents() {
            throw new UnsupportedOperationException("auto-backup is not available");
        }

        @Override
        public void triggerBackupNow() {
            throw new UnsupportedOperationException("auto-backup is not available");
        }

        @Override
        public File saveDocumentFor(final File matchFile, final List<String> documentUids, final long timestampMillis) {
            Objects.requireNonNull(matchFile, "matchFile");
            Objects.requireNonNull(documentUids, "documentUids");
            throw new UnsupportedOperationException("auto-backup is not available");
        }

        @Override
        public boolean available() {
            return false;
        }
    }
}
