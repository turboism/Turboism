package dev.turboism.plugin.webdavbackup.application;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable record of a single WebDAV backup or upload attempt displayed in
 * the WebDAV Backup window. Never stores or exposes credentials.
 *
 * @param id the id
 * @param timestamp the timestamp
 * @param fileName the file name
 * @param sizeBytes the size bytes
 * @param status the status
 * @param detail the detail
 * @param retryable whether retryable is enabled
 */
public record WebDavSyncEvent(
        long id, Instant timestamp, String fileName, long sizeBytes, Status status, String detail, boolean retryable) {

    /** Outcome of a recorded sync event. */
    public enum Status {
        /** Success. */
        SUCCESS,
        /** Failed. */
        FAILED
    }

    /**
     * Creates a new {@code WebDavSyncEvent} instance.
     *
     * @param id the id
     * @param timestamp the timestamp
     * @param fileName the file name
     * @param sizeBytes the size bytes
     * @param status the status
     * @param detail the detail
     * @param retryable whether retryable is enabled
     */
    public WebDavSyncEvent {
        Objects.requireNonNull(timestamp, "timestamp");
        fileName = fileName == null || fileName.isBlank() ? "backup" : fileName;
        sizeBytes = Math.max(0L, sizeBytes);
        Objects.requireNonNull(status, "status");
        detail = detail == null ? "" : detail;
    }
}
