package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry;
import dev.turboism.plugin.webdavbackup.webdav.WebDavSyncTarget;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

/**
 * Downloads a remote WebDAV backup into a temporary file first, verifies byte
 * completeness, and publishes it to a non-destructive copy path without ever
 * overwriting an existing local file.
 */
public final class RemoteBackupRestoreWriter {

    private static final int MAX_UNIQUE_SUFFIX_ATTEMPTS = 10_000;

    /**
     * Outcome of a completed safe copy restore.
     *
     * @param savedPath final local path where the restored copy was written
     * @param fileName final local filename (may carry a unique {@code -copy-N} suffix)
     * @param bytesWritten total bytes verified and written to disk
     */
    public record RestoredCopy(Path savedPath, String fileName, long bytesWritten) {

        /**
         * Validates the record components.
         *
         * @param savedPath non-null final file path
         * @param fileName non-null final filename
         * @param bytesWritten non-negative byte count
         */
        public RestoredCopy {
            Objects.requireNonNull(savedPath, "savedPath");
            Objects.requireNonNull(fileName, "fileName");
            if (bytesWritten < 0L) {
                throw new IllegalArgumentException("bytesWritten must be non-negative: " + bytesWritten);
            }
        }
    }

    private RemoteBackupRestoreWriter() {}

    /**
     * Streams {@code entry} from {@code target} into a temporary file inside
     * {@code targetDirectory}, verifies byte completeness, and moves/links it
     * to a non-colliding filename. Any partial temporary file is removed on
     * failure.
     *
     * @param target configured WebDAV client
     * @param entry remote backup entry to download
     * @param targetDirectory destination directory where the copy will be saved
     * @return details of the saved local copy
     * @throws IOException if directory creation, streaming, completeness verification, or final placement fails
     */
    public static RestoredCopy restoreCopy(
            final WebDavSyncTarget target, final RemoteBackupEntry entry, final Path targetDirectory)
            throws IOException {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(targetDirectory, "targetDirectory");

        final String safeFileName = WebDavSyncTarget.validateRemoteFileName(entry.fileName());
        final Path normalizedDir = targetDirectory.toAbsolutePath().normalize();
        Files.createDirectories(normalizedDir);

        final Path tempFile = Files.createTempFile(normalizedDir, ".webdav-restore-", ".tmp");
        boolean published = false;
        try {
            final long bytesWritten = target.download(
                    safeFileName,
                    () -> Files.newOutputStream(
                            tempFile,
                            StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING,
                            StandardOpenOption.WRITE));
            if (entry.sizeBytes() >= 0L && bytesWritten != entry.sizeBytes()) {
                throw new IOException("webdav restore size mismatch: expected=" + entry.sizeBytes() + " actual="
                        + bytesWritten + " file=" + safeFileName);
            }
            final Path finalPath = publishNonDestructive(tempFile, normalizedDir, safeFileName);
            published = true;
            return new RestoredCopy(finalPath, finalPath.getFileName().toString(), bytesWritten);
        } finally {
            if (!published) {
                deleteQuietly(tempFile);
            }
        }
    }

    /**
     * Publishes {@code tempFile} into {@code targetDir} without ever
     * overwriting an existing file. Prefers atomic hard-link + unlink (which
     * fails closed with {@link FileAlreadyExistsException} on collision), with
     * a fallback to non-replacing {@link Files#move} when hard links are
     * unsupported by the filesystem.
     */
    private static Path publishNonDestructive(final Path tempFile, final Path targetDir, final String baseFileName)
            throws IOException {
        boolean hardLinksSupported = true;
        for (int attempt = 0; attempt < MAX_UNIQUE_SUFFIX_ATTEMPTS; attempt++) {
            final String candidateName = suffixedFileName(baseFileName, attempt);
            final Path candidate = targetDir.resolve(candidateName).normalize();
            if (!candidate.getParent().equals(targetDir)) {
                throw new IllegalArgumentException("invalid remote file name: escapes target directory");
            }
            if (hardLinksSupported) {
                try {
                    Files.createLink(candidate, tempFile);
                    deleteQuietly(tempFile);
                    return candidate;
                } catch (FileAlreadyExistsException collision) {
                    continue;
                } catch (UnsupportedOperationException | SecurityException | IOException linkUnsupported) {
                    // Fall back to non-replacing move on filesystems without hard-link support.
                    hardLinksSupported = false;
                }
            }
            try {
                Files.move(tempFile, candidate);
                return candidate;
            } catch (FileAlreadyExistsException collision) {
                // Existing file is preserved; try the next unique suffix.
            }
        }
        throw new IOException("webdav restore could not allocate a unique filename for " + baseFileName);
    }

    static String suffixedFileName(final String baseFileName, final int attempt) {
        if (attempt <= 0) {
            return baseFileName;
        }
        final int dot = baseFileName.lastIndexOf('.');
        if (dot > 0 && dot < baseFileName.length() - 1) {
            return baseFileName.substring(0, dot) + "-copy-" + attempt + baseFileName.substring(dot);
        }
        return baseFileName + "-copy-" + attempt;
    }

    private static void deleteQuietly(final Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Best-effort temporary file cleanup.
        }
    }
}
