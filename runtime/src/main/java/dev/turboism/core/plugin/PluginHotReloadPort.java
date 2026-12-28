package dev.turboism.core.plugin;

import java.nio.file.Path;
import java.util.OptionalLong;

/**
 * Narrow runtime contract for verified plugin hot-load, hot-unload, and hot-replace operations.
 *
 * <p>Consumed by {@code dev.turboism.pluginmanagement} and implemented by
 * {@code dev.turboism.kernel.PluginHotReloadCoordinator}, keeping plugin management independent of
 * the kernel composition layer.</p>
 */
public interface PluginHotReloadPort {

    /**
     * Clears any recorded runtime crash fault for {@code pluginId}.
     *
     * @param pluginId unique plugin identifier
     */
    void clearCrashFault(String pluginId);

    /**
     * Probes whether the candidate plugin artifact is proven safe for hot lifecycle operations.
     *
     * @param artifactPath path to the plugin JAR or Python plugin directory
     * @return {@code true} only when all safety assertions hold
     */
    boolean isHotReloadSafe(Path artifactPath);

    /**
     * Reports whether a plugin generation with {@code pluginId} is currently loaded.
     *
     * @param pluginId unique plugin identifier
     * @return {@code true} when currently loaded
     */
    boolean isLoaded(String pluginId);

    /**
     * Returns the monotonic active generation number for {@code pluginId}, or empty when not loaded.
     *
     * @param pluginId unique plugin identifier
     * @return active generation number, or empty
     */
    default OptionalLong activeGeneration(final String pluginId) {
        return OptionalLong.empty();
    }

    /**
     * Hot-loads a single verified plugin artifact into the live runtime.
     *
     * @param artifactPath path to the plugin JAR or Python plugin directory
     * @return structured outcome
     */
    HotReloadResult hotLoad(Path artifactPath);

    /**
     * Hot-unloads a currently loaded plugin generation.
     *
     * @param pluginId unique plugin identifier
     * @return structured outcome
     */
    HotReloadResult hotUnload(String pluginId);

    /**
     * Atomically replaces an installed plugin artifact and hot-reloads it, rolling back on failure.
     *
     * @param pluginId unique plugin identifier
     * @param stagedArtifact staged replacement artifact
     * @param installedTarget installed target path
     * @return structured outcome
     */
    HotReloadResult hotReplace(String pluginId, Path stagedArtifact, Path installedTarget);

    /**
     * Structured outcome of a hot lifecycle operation.
     *
     * @param succeeded whether succeeded is enabled
     * @param rolledBack whether rolled back is enabled
     * @param code the code
     * @param message the message
     */
    record HotReloadResult(boolean succeeded, boolean rolledBack, String code, String message) {

        /**
         * Creates a successful hot-reload outcome.
         *
         * @return applied hot-reload outcome
         */
        public static HotReloadResult success() {
            return new HotReloadResult(true, false, "APPLIED", "Applied immediately.");
        }

        /**
         * Creates a failed hot-reload outcome without rollback.
         *
         * @param code machine-readable failure code
         * @param message human-readable failure message
         * @return failed hot-reload outcome
         */
        public static HotReloadResult failed(final String code, final String message) {
            return new HotReloadResult(false, false, code, message);
        }

        /**
         * Creates a failed hot-reload outcome whose previous generation was restored.
         *
         * @param code machine-readable rollback code
         * @param message human-readable rollback message
         * @return rolled-back hot-reload outcome
         */
        public static HotReloadResult rolledBack(final String code, final String message) {
            return new HotReloadResult(false, true, code, message);
        }

        /**
         * Creates a fail-closed rejection outcome before lifecycle mutation.
         *
         * @param code machine-readable rejection code
         * @param message human-readable rejection message
         * @return rejected hot-reload outcome
         */
        public static HotReloadResult rejected(final String code, final String message) {
            return new HotReloadResult(false, false, code, message);
        }
    }
}
