package dev.turboism.sdk.runtime;

import dev.turboism.sdk.ui.UserFileHandle;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Permission-gated controlled hot-reload and enablement boundary for development plugins.
 *
 * <p>Every operation requires the {@code turboism.plugin.dev.reload} permission. The built-in
 * {@code turboism.core} component, the calling plugin itself, and protected host bridges are
 * fail-closed rejected. Package replacement accepts only an explicit user-granted
 * {@link UserFileHandle} and never exposes host filesystem, staging, or backup paths.</p>
 */
public interface PluginDevReloadService {

    /**
     * Validates and atomically hot-replaces (or hot-loads) a user-authorized local plugin package
     * ({@code .jar} or {@code .zip}) declaring {@code lifecycle.hotReload == true}.
     *
     * <p>If the replacement fails during activation, the runtime rolls back to the previous
     * generation and reports {@link HotReloadOutcome#rolledBack()} as {@code true}.</p>
     *
     * @param packageHandle active {@code READ} user-file grant pointing to the package artifact
     * @return structured hot-reload outcome
     */
    HotReloadOutcome hotReload(UserFileHandle packageHandle);

    /**
     * Updates the enabled state of an installed non-core, non-self plugin and hot-loads or
     * hot-unloads it immediately when supported.
     *
     * @param pluginId unique plugin identifier
     * @param enabled desired enabled state
     * @return structured outcome
     */
    HotReloadOutcome setEnabled(String pluginId, boolean enabled);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} only for the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static PluginDevReloadService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Fail-closed sentinel returned by {@link #unavailable()}. */
    enum Unavailable implements PluginDevReloadService {
        /** Shared unavailable instance. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public HotReloadOutcome hotReload(final UserFileHandle packageHandle) {
            throw unavailable();
        }

        @Override
        public HotReloadOutcome setEnabled(final String pluginId, final boolean enabled) {
            throw unavailable();
        }

        private static UnsupportedOperationException unavailable() {
            return new UnsupportedOperationException("plugin dev reload service is not available");
        }
    }

    /**
     * Structured outcome of a controlled plugin hot-reload or enablement operation.
     *
     * @param accepted whether the requested change succeeded
     * @param code stable machine-readable outcome code
     * @param rolledBack whether a failed replacement was automatically rolled back to the previous generation
     * @param generation active plugin generation after the operation, if loaded
     * @param pluginId affected plugin id, if resolved
     * @param version affected plugin version, if resolved
     * @param message path-free diagnostic summary
     */
    record HotReloadOutcome(
            boolean accepted,
            String code,
            boolean rolledBack,
            OptionalLong generation,
            Optional<String> pluginId,
            Optional<String> version,
            String message) {
        /**
         * Creates a validated {@code HotReloadOutcome}.
         *
         * @param accepted whether accepted
         * @param code outcome code
         * @param rolledBack whether rolled back
         * @param generation optional active generation
         * @param pluginId optional plugin id
         * @param version optional plugin version
         * @param message diagnostic message
         */
        public HotReloadOutcome {
            if (code == null || code.isBlank()) throw new IllegalArgumentException("code must not be blank");
            generation = generation == null ? OptionalLong.empty() : generation;
            pluginId = pluginId == null ? Optional.empty() : pluginId;
            version = version == null ? Optional.empty() : version;
            message = message == null ? "" : message;
        }

        /**
         * Creates a fail-closed rejection outcome.
         *
         * @param code rejection code
         * @param message path-free diagnostic message
         * @return rejected outcome
         */
        public static HotReloadOutcome rejected(final String code, final String message) {
            return new HotReloadOutcome(
                    false, code, false, OptionalLong.empty(), Optional.empty(), Optional.empty(), message);
        }
    }
}
