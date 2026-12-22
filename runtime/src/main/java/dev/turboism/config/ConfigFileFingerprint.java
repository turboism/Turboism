package dev.turboism.config;

import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Objects;

/** Stat fingerprint for cached config files with racy-stat protection against same-tick overwrites. */
record ConfigFileFingerprint(FileTime lastModifiedTime, long size, Object fileKey, long observedAtMillis) {

    // Exceeds coarse POSIX and NTFS mtime ticks so same-tick in-place writes bypass stale cache entries.
    private static final long RACY_STAT_SETTLE_WINDOW_MS = 50L;

    static ConfigFileFingerprint observe(final BasicFileAttributes attributes) {
        return new ConfigFileFingerprint(
                attributes.lastModifiedTime(), attributes.size(), attributes.fileKey(), System.currentTimeMillis());
    }

    boolean matchesSettled(final ConfigFileFingerprint current) {
        if (current == null
                || size != current.size
                || !Objects.equals(lastModifiedTime, current.lastModifiedTime)
                || !Objects.equals(fileKey, current.fileKey)) {
            return false;
        }
        return observedAtMillis - lastModifiedTime.toMillis() >= RACY_STAT_SETTLE_WINDOW_MS;
    }
}
