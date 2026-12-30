package dev.turboism.plugin.boundingboxwarpmirror;

import dev.turboism.plugin.settingsbinding.ScopedPropertiesBridge;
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
    private ScopedPropertiesBridge properties;
    private PluginLogger logger;

    /** Opens config scopes within the plugin disposal scope and loads the saved state. */
    void enable(
            final PluginConfigRegistry configRegistry, final DisposableScope scope, final PluginLogger pluginLogger) {
        Objects.requireNonNull(configRegistry, "configRegistry");
        Objects.requireNonNull(scope, "scope");
        this.logger = Objects.requireNonNull(pluginLogger, "pluginLogger");
        this.properties = null;
        if (!configRegistry.isAvailable()) {
            return;
        }
        try {
            final ScopedPropertiesBridge bridge = ScopedPropertiesBridge.open(configRegistry, CONFIG_FILE);
            scope.register(bridge::close);
            this.properties = bridge;
            this.preserveDescendants = readPersistedValue();
        } catch (RuntimeException unavailable) {
            this.properties = null;
            logger.warn("Warp mirror config persistence unavailable: "
                    + unavailable.getClass().getSimpleName());
        }
    }

    /** Clears active config scope tracking when the plugin disables. */
    void disable() {
        this.properties = null;
    }

    /** Returns the preserve-descendants state loaded at plugin enable and updated on toggle events. */
    boolean preserveDescendants() {
        return preserveDescendants;
    }

    /** Persists the toggled preserve-descendants state in memory and plugin configuration. */
    void savePreserveDescendants(final boolean value) {
        preserveDescendants = value;
        final ScopedPropertiesBridge bridge = this.properties;
        if (bridge == null) {
            return;
        }
        try {
            bridge.writeString(PRESERVE_DESCENDANTS_KEY, Boolean.toString(value));
        } catch (PluginConfigException | RuntimeException failure) {
            if (logger != null) {
                logger.warn("Could not save warp mirror preserveDescendants preference: " + failure.getMessage());
            }
        }
    }

    private boolean readPersistedValue() {
        final ScopedPropertiesBridge bridge = this.properties;
        if (bridge == null) {
            return preserveDescendants;
        }
        try {
            return bridge.readOptional(PRESERVE_DESCENDANTS_KEY)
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
