package dev.turboism.plugin.webdavbackup.webdav;

import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable metadata for one remote backup file returned by a WebDAV
 * {@code PROPFIND} ({@code Depth: 1}) listing.
 *
 * @param fileName validated single-segment remote filename (never blank or path-traversing)
 * @param sizeBytes file size in bytes, or {@code -1L} when the server omitted {@code getcontentlength}
 * @param lastModified last-modified timestamp when reported by the server, or empty when omitted
 */
public record RemoteBackupEntry(String fileName, long sizeBytes, Optional<Instant> lastModified) {

    /** Comparator ordering entries newest-first, with unknown timestamps last and filename tie-breaking. */
    public static final Comparator<RemoteBackupEntry> NEWEST_FIRST = Comparator.comparing(
                    (RemoteBackupEntry entry) -> entry.lastModified().orElse(null),
                    Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(RemoteBackupEntry::fileName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(RemoteBackupEntry::fileName);

    /**
     * Validates the record components.
     *
     * @param fileName validated single-segment remote filename
     * @param sizeBytes byte size ({@code -1L} when unknown, otherwise non-negative)
     * @param lastModified optional last-modified instant
     */
    public RemoteBackupEntry {
        fileName = WebDavSyncTarget.validateRemoteFileName(fileName);
        if (sizeBytes < -1L) {
            throw new IllegalArgumentException("sizeBytes must be >= -1: " + sizeBytes);
        }
        lastModified = Objects.requireNonNull(lastModified, "lastModified");
    }
}
