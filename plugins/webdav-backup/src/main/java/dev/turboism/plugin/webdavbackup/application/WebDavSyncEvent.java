package dev.turboism.plugin.webdavbackup.application;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable record of a single WebDAV backup or upload attempt displayed in
 * the WebDAV Backup window. Never stores or exposes credentials.
 */
public record WebDavSyncEvent(
        long id, Instant timestamp, String fileName, long sizeBytes, Status status, String detail, boolean retryable) {

    /** Outcome of a recorded sync event. */
    public enum Status {
        SUCCESS,
        FAILED
    }

    public WebDavSyncEvent {
        Objects.requireNonNull(timestamp, "timestamp");
        fileName = fileName == null || fileName.isBlank() ? "backup" : fileName;
        sizeBytes = Math.max(0L, sizeBytes);
        Objects.requireNonNull(status, "status");
        detail = detail == null ? "" : detail;
    }
}
