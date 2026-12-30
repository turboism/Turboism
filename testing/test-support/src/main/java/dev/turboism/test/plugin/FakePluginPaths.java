package dev.turboism.test.plugin;

import dev.turboism.sdk.plugin.PluginPaths;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable {@link PluginPaths} test double.
 *
 * <p>The deprecated {@code logsDir()} stays unimplemented on purpose: production plugins must write
 * diagnostics through {@link dev.turboism.sdk.plugin.PluginContext#logger()}, so a fixture that
 * reaches for a log directory must fail instead of silently passing.
 */
public final class FakePluginPaths implements PluginPaths {

    private final Path dataDir;
    private final Path configDir;
    private final Path stateDir;
    private final Path cacheDir;

    private FakePluginPaths(final Path dataDir, final Path configDir, final Path stateDir, final Path cacheDir) {
        this.dataDir = Objects.requireNonNull(dataDir, "dataDir");
        this.configDir = Objects.requireNonNull(configDir, "configDir");
        this.stateDir = Objects.requireNonNull(stateDir, "stateDir");
        this.cacheDir = Objects.requireNonNull(cacheDir, "cacheDir");
    }

    /**
     * Returns paths whose data, config, state and cache directories all resolve to {@code dataDir}.
     *
     * @param dataDir directory used for all path categories
     * @return immutable test paths backed by {@code dataDir}
     */
    public static FakePluginPaths of(final Path dataDir) {
        return new FakePluginPaths(dataDir, dataDir, dataDir, dataDir);
    }

    /**
     * Returns paths that share {@code dataDir} as config directory and use the supplied siblings.
     *
     * @param dataDir directory used for both data and config files
     * @param stateDir directory used for plugin state files
     * @param cacheDir directory used for plugin cache files
     * @return immutable test paths configured with the supplied directories
     */
    public static FakePluginPaths of(final Path dataDir, final Path stateDir, final Path cacheDir) {
        return new FakePluginPaths(dataDir, dataDir, stateDir, cacheDir);
    }

    /**
     * Starts a builder that declares each directory explicitly.
     *
     * @param dataDir base data directory
     * @return new builder seeded with {@code dataDir}
     */
    public static Builder builder(final Path dataDir) {
        return new Builder(dataDir);
    }

    @Override
    public Path dataDir() {
        return dataDir;
    }

    @Override
    public Path configDir() {
        return configDir;
    }

    @Override
    public Path stateDir() {
        return stateDir;
    }

    @Override
    public Path cacheDir() {
        return cacheDir;
    }

    /** Builder for fixtures that need a config directory distinct from the data directory. */
    public static final class Builder {

        private final Path dataDir;
        private Path configDir;
        private Path stateDir;
        private Path cacheDir;

        private Builder(final Path dataDir) {
            this.dataDir = Objects.requireNonNull(dataDir, "dataDir");
            this.configDir = dataDir;
            this.stateDir = dataDir;
            this.cacheDir = dataDir;
        }

        /**
         * Overrides the config directory.
         *
         * @param configDir config directory to report
         * @return this builder
         */
        public Builder configDir(final Path configDir) {
            this.configDir = Objects.requireNonNull(configDir, "configDir");
            return this;
        }

        /**
         * Overrides the state directory.
         *
         * @param stateDir state directory to report
         * @return this builder
         */
        public Builder stateDir(final Path stateDir) {
            this.stateDir = Objects.requireNonNull(stateDir, "stateDir");
            return this;
        }

        /**
         * Overrides the cache directory.
         *
         * @param cacheDir cache directory to report
         * @return this builder
         */
        public Builder cacheDir(final Path cacheDir) {
            this.cacheDir = Objects.requireNonNull(cacheDir, "cacheDir");
            return this;
        }

        /**
         * Builds the configured {@link FakePluginPaths} instance.
         *
         * @return immutable plugin paths test double
         */
        public FakePluginPaths build() {
            return new FakePluginPaths(dataDir, configDir, stateDir, cacheDir);
        }
    }
}
