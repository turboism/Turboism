package dev.turboism.sdk.cubism.backup;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable auto-backup settings projection of the host's auto-backup manager
 * ({@code com.live2d.cubism.util.a}, CEAutobackupManager).
 *
 * <p>{@code backupDirDisplay} is host-read-only: it renders the directory the
 * host writes {@code <name>_backup<yyyy_MMdd_HHmm>.cmo3} artifacts into and is
 * never mutated through this API. It is a display string for UI and logs only —
 * it carries no access capability, and callers must not resolve it into file
 * operations; artifact access goes through {@link BackupArtifactHandle}. It is
 * empty when the host did not expose a backup directory (fail closed).</p>
 *
 * @param enabled the enabled
 * @param intervalMinutes the interval minutes
 * @param maxMB the max mb
 * @param backupDirDisplay the backup dir display
 */
@CubismEditor
public record EditorAutoBackupSettings(
        boolean enabled, int intervalMinutes, int maxMB, Optional<String> backupDirDisplay) {

    /** Constant for min interval minutes. */
    public static final int MIN_INTERVAL_MINUTES = 1;
    /** Constant for max interval minutes. */
    public static final int MAX_INTERVAL_MINUTES = 1440;
    /** Constant for min max mb. */
    public static final int MIN_MAX_MB = 1;
    /** Constant for max max mb. */
    public static final int MAX_MAX_MB = 1_048_576;

    /**
     * Creates a new {@code EditorAutoBackupSettings} instance.
     *
     * @param enabled the enabled
     * @param intervalMinutes the interval minutes
     * @param maxMB the max mb
     * @param backupDirDisplay the backup dir display
     */
    public EditorAutoBackupSettings {
        if (intervalMinutes < MIN_INTERVAL_MINUTES || intervalMinutes > MAX_INTERVAL_MINUTES) {
            throw new IllegalArgumentException("intervalMinutes must be within [" + MIN_INTERVAL_MINUTES + ", "
                    + MAX_INTERVAL_MINUTES + "], got " + intervalMinutes);
        }
        if (maxMB < MIN_MAX_MB || maxMB > MAX_MAX_MB) {
            throw new IllegalArgumentException(
                    "maxMB must be within [" + MIN_MAX_MB + ", " + MAX_MAX_MB + "], got " + maxMB);
        }
        backupDirDisplay = Objects.requireNonNull(backupDirDisplay, "backupDirDisplay");
    }

    /**
     * Defaults mirrored from the host manager (interval 5 min, 50 MB cap, disabled).
     *
     * @return the defaults
     */
    public static EditorAutoBackupSettings defaults() {
        return new EditorAutoBackupSettings(false, 5, 50, Optional.empty());
    }
}
