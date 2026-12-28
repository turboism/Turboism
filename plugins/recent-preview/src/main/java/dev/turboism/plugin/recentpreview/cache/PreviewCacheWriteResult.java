package dev.turboism.plugin.recentpreview.cache;

/** Outcome of one plugin cache write attempt. */
public enum PreviewCacheWriteResult {
    /** Stored. */
    STORED,
    /** Image write failed. */
    IMAGE_WRITE_FAILED,
    /** Index write failed. */
    INDEX_WRITE_FAILED,
    /** Recent file unavailable. */
    RECENT_FILE_UNAVAILABLE,
    /** Disabled. */
    DISABLED
}
