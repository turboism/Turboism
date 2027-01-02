package dev.turboism.kernel.wiring;

import dev.turboism.core.io.ConfinedPaths;
import dev.turboism.core.runtime.work.FatalErrors;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Clears the launcher-written startup marker in {@code state/runtime/} once the runtime reaches
 * healthy startup, so subsequent launches do not misclassify a clean session as a startup crash.
 */
public final class StartupCrashMarker {

    /** Name of the launcher-written startup marker file. */
    public static final String MARKER_FILE_NAME = "startup-in-progress.json";

    private StartupCrashMarker() {}

    /**
     * Resolves the normalized startup marker path under {@code turboismHome}.
     *
     * @param turboismHome Turboism home directory
     * @return normalized path to the startup marker file
     */
    public static Path markerPath(final Path turboismHome) {
        final Path home = ConfinedPaths.normalize(Objects.requireNonNull(turboismHome, "turboismHome"));
        return home.resolve("state")
                .resolve("runtime")
                .resolve(MARKER_FILE_NAME)
                .normalize();
    }

    /**
     * Deletes the startup marker if it exists as a regular non-symlink file inside
     * {@code <home>/state/runtime/}. Fails safely via {@code diagnostic} without throwing.
     *
     * @param turboismHome Turboism home directory
     * @param diagnostic sink for non-fatal diagnostic messages
     * @return {@code true} if an existing regular marker file was deleted
     */
    public static boolean clear(final Path turboismHome, final Consumer<String> diagnostic) {
        Objects.requireNonNull(turboismHome, "turboismHome");
        Objects.requireNonNull(diagnostic, "diagnostic");
        final Path home = ConfinedPaths.normalize(turboismHome);
        final Path marker = markerPath(home);
        if (!marker.startsWith(home)) {
            FatalErrors.reportSafely(diagnostic, "STARTUP_MARKER_PATH_REJECTED");
            return false;
        }
        if (!Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        try {
            ConfinedPaths.rejectSymlinkChain(home, marker, ConfinedPaths.SYSTEM_PROBE);
            if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) {
                FatalErrors.reportSafely(diagnostic, "STARTUP_MARKER_NOT_REGULAR_FILE");
                return false;
            }
            return Files.deleteIfExists(marker);
        } catch (IOException | RuntimeException failure) {
            FatalErrors.reportSafely(diagnostic, "STARTUP_MARKER_CLEAR_FAILED: " + failure.getMessage());
            return false;
        }
    }
}
