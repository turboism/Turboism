package dev.turboism.pluginmanagement.lifecycle;

import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.core.lifecycle.PluginLifecycleState;
import java.nio.file.Path;
import java.util.Set;

/**
 * Persisted plugin enablement wrapper and lifecycle state name adapter for plugin management.
 */
public final class PluginEnablementStore {

    /** Canonical lifecycle state name for newly discovered plugins. */
    public static final String DISCOVERED_STATE = PluginLifecycleState.DISCOVERED.name();

    private final RuntimeConfigRepository config;

    /**
     * Creates an enablement store rooted at the normalized Turboism home directory.
     *
     * @param normalizedHome normalized Turboism home directory
     */
    public PluginEnablementStore(final Path normalizedHome) {
        this.config = new RuntimeConfigRepository(normalizedHome, ignored -> {});
    }

    /**
     * Returns the set of plugin IDs currently disabled in persisted configuration.
     *
     * @return set of disabled plugin IDs
     */
    public Set<String> disabledPlugins() {
        return config.disabledPlugins();
    }

    /**
     * Updates whether {@code pluginId} is enabled in persisted configuration.
     *
     * @param pluginId target plugin identifier
     * @param enabled {@code true} to enable, {@code false} to disable
     */
    public void setPluginEnabled(final String pluginId, final boolean enabled) {
        config.setPluginEnabled(pluginId, enabled);
    }

    RuntimeConfigRepository repository() {
        return config;
    }
}
