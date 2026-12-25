package dev.turboism.sdk.plugin;

import java.nio.file.Path;

/**
 * Persistent and runtime paths available to a plugin.
 */
public interface PluginPaths {

    /**
     * Persistent plugin settings.
     *
     * @return the config dir
     */
    default Path configDir() {
        return dataDir();
    }

    /**
     * Returns the plugin's persistent data directory.
     *
     * @return the data dir
     */
    Path dataDir();

    /**
     * @deprecated Plugins must write diagnostic records through {@link PluginContext#logger()}.
     *     Direct filesystem access to runtime logs is not available.
     * @return no path; this compatibility method always fails closed
     * @throws UnsupportedOperationException on every call
     */
    @Deprecated(since = "0.43.3", forRemoval = true)
    default Path logsDir() {
        throw new UnsupportedOperationException("direct plugin log paths are unavailable; use PluginContext.logger()");
    }

    /**
     * Returns the plugin's session or host-lifetime state directory.
     *
     * @return the state dir
     */
    Path stateDir();

    /**
     * Returns the plugin's disposable cache directory.
     *
     * @return the cache dir
     */
    Path cacheDir();
}
