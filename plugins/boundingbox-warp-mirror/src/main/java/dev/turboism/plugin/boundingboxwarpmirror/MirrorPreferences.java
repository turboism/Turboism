package dev.turboism.plugin.boundingboxwarpmirror;

import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.Objects;

/** Persists the mirror dialog preserve-descendants option across invocations and sessions. */
final class MirrorPreferences {

    static final String CONFIG_FILE = "boundingbox-warp-mirror.properties";
    static final String PRESERVE_DESCENDANTS_KEY = "preserveDescendants";
    static final boolean DEFAULT_PRESERVE_DESCENDANTS = true;

    private static final String TRUE_VALUE = "true";
    private static final String FALSE_VALUE = "false";

    private volatile boolean preserveDescendants = DEFAULT_PRESERVE_DESCENDANTS;
    private PluginConfigRegistry config = PluginConfigRegistry.unavailable();
    private PluginLogger logger;
    private boolean configScoped;

    /** Opens config scopes within the plugin disposal scope and loads the saved state. */
    void enable(
            final PluginConfigRegistry configRegistry, final DisposableScope scope, final PluginLogger pluginLogger) {
        this.config = Objects.requireNonNull(configRegistry, "configRegistry");
        Objects.requireNonNull(scope, "scope");
        this.logger = Objects.requireNonNull(pluginLogger, "pluginLogger");
        this.configScoped = false;
        if (!config.isAvailable()) {
            return;
        }
        try {
            scope.register(config.readScope(CONFIG_FILE));
            scope.register(config.writeScope(CONFIG_FILE));
            this.configScoped = true;
            this.preserveDescendants = readPersistedValue();
        } catch (RuntimeException unavailable) {
            this.configScoped = false;
            logger.warn("Warp mirror config persistence unavailable: "
                    + unavailable.getClass().getSimpleName());
        }
    }

    /** Clears active config scope tracking when the plugin disables. */
    void disable() {
        this.configScoped = false;
    }

    /** Returns the preserve-descendants state loaded at plugin enable and updated on toggle events. */
    boolean preserveDescendants() {
        return preserveDescendants;
    }

    /** Persists the toggled preserve-descendants state in memory and plugin configuration. */
    void savePreserveDescendants(final boolean value) {
        preserveDescendants = value;
        if (!configScoped) {
            return;
        }
        try {
            config.writeString(CONFIG_FILE, PRESERVE_DESCENDANTS_KEY, Boolean.toString(value));
        } catch (PluginConfigException | RuntimeException failure) {
            if (logger != null) {
                logger.warn("Could not save warp mirror preserveDescendants preference: " + failure.getMessage());
            }
        }
    }

    private boolean readPersistedValue() {
        try {
            return config.readString(CONFIG_FILE, PRESERVE_DESCENDANTS_KEY)
                    .map(String::strip)
                    .map(MirrorPreferences::parseBoolean)
                    .orElse(preserveDescendants);
        } catch (RuntimeException failure) {
            if (logger != null) {
                logger.warn("Could not read warp mirror preserveDescendants preference: " + failure.getMessage());
            }
            return preserveDescendants;
        }
    }

    private static boolean parseBoolean(final String raw) {
        if (FALSE_VALUE.equalsIgnoreCase(raw)) {
            return false;
        }
        if (TRUE_VALUE.equalsIgnoreCase(raw)) {
            return true;
        }
        return DEFAULT_PRESERVE_DESCENDANTS;
    }
}
