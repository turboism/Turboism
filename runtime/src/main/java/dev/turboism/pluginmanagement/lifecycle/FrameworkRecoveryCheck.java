package dev.turboism.pluginmanagement.lifecycle;

import dev.turboism.update.FrameworkUpdateHealth;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;

/** Checks whether a queued framework update or recovery transaction blocks plugin intent cancellation. */
public final class FrameworkRecoveryCheck {
    private static final List<String> RECOVERY_MARKERS = List.of("pending.json", "journal.json");

    private FrameworkRecoveryCheck() {}

    /**
     * Returns {@code true} when a framework update intent or rollback journal exists (or cannot be verified absent)
     * under {@code home}.
     *
     * @param home Turboism home directory
     * @return {@code true} if framework recovery is pending or uncertain
     */
    public static boolean isPending(final Path home) {
        final Path work = FrameworkUpdateHealth.workDirectory(home);
        for (final String name : RECOVERY_MARKERS) {
            try {
                Files.readAttributes(work.resolve(name), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                return true;
            } catch (java.nio.file.NoSuchFileException absent) {
                // Neither queued framework intent nor a health/rollback transaction may be cancelled here.
            } catch (IOException | RuntimeException uncertain) {
                return true;
            }
        }
        return false;
    }
}
