package dev.turboism.pluginmanagement.update;

import dev.turboism.core.plugin.PluginHotReloadPort;
import dev.turboism.update.UpdateFileSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/** Executes optional hot-reload replacement for staged plugin updates with temporary-directory cleanup. */
public final class PluginHotApplyHelper {

    private PluginHotApplyHelper() {}

    /** Functional extractor for staged Python ZIP artifacts into a temporary directory. */
    @FunctionalInterface
    public interface ZipExtractor {
        /**
         * Extracts {@code stagedArchive} into {@code extractDir} and returns the extracted plugin directory.
         *
         * @param stagedArchive staged ZIP path
         * @param extractDir temporary extraction directory
         * @return extracted plugin artifact path
         * @throws IOException if extraction fails
         */
        Path extract(Path stagedArchive, Path extractDir) throws IOException;
    }

    /** Result of attempting a hot-reload replacement. */
    public enum Result {
        /** Plugin was hot-reloaded in place and staged intent should be consumed. */
        HOT_APPLIED,
        /** Hot-reload failed and rolled back cleanly; staged intent should be consumed. */
        ROLLED_BACK,
        /** Hot-reload was not applicable or deferred; staged intent remains for next restart. */
        DEFERRED
    }

    /**
     * Attempts to hot-apply a staged plugin artifact without requiring a restart.
     *
     * @param coordinator hot-reload coordinator
     * @param home Turboism home directory
     * @param pluginId target plugin identifier
     * @param isZip whether the staged artifact is a Python ZIP
     * @param stagedArtifact staged JAR or ZIP path
     * @param target installed plugin target path
     * @param zipExtractor extractor for Python ZIP artifacts
     * @param diagnostic diagnostic consumer
     * @return hot-apply result
     */
    public static Result tryHotApply(
            final PluginHotReloadPort coordinator,
            final Path home,
            final String pluginId,
            final boolean isZip,
            final Path stagedArtifact,
            final Path target,
            final ZipExtractor zipExtractor,
            final Consumer<String> diagnostic) {
        Path extractTempDir = null;
        try {
            final Path candidateArtifact;
            if (isZip) {
                final Path stagingRoot = home.resolve("state/runtime/plugin-management");
                Files.createDirectories(stagingRoot);
                extractTempDir = Files.createTempDirectory(stagingRoot, ".py-hot-extract-");
                candidateArtifact = zipExtractor.extract(stagedArtifact, extractTempDir);
            } else {
                candidateArtifact = stagedArtifact;
            }
            if (coordinator.isHotReloadSafe(candidateArtifact)) {
                final var reloadRes = coordinator.hotReplace(pluginId, candidateArtifact, target);
                if (reloadRes.succeeded()) {
                    return Result.HOT_APPLIED;
                }
                if (reloadRes.rolledBack() && "HOT_RELOAD_FAILED".equals(reloadRes.code())) {
                    return Result.ROLLED_BACK;
                }
            }
        } catch (IOException | RuntimeException hotFailure) {
            diagnostic.accept("PLUGIN_UPDATE_HOT_APPLY_DEFERRED");
        } finally {
            if (extractTempDir != null) {
                try {
                    UpdateFileSupport.deleteDirectoryTree(extractTempDir);
                } catch (IOException ignored) {
                    // Best-effort cleanup of temporary extraction directory.
                }
            }
        }
        return Result.DEFERRED;
    }
}
