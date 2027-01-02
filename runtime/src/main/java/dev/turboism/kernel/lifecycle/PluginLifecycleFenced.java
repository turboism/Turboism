package dev.turboism.kernel.lifecycle;

/**
 * Raised inside a lifecycle task when its generation lease was fenced after a deadline. The
 * generation must stop admitting work; anything already running unwinds through the normal
 * failure path.
 */
public final class PluginLifecycleFenced extends RuntimeException {

    /**
     * Creates a fenced-generation exception for {@code pluginId}.
     *
     * @param pluginId plugin identifier
     */
    public PluginLifecycleFenced(final String pluginId) {
        super("Plugin lifecycle generation was fenced after its deadline: " + pluginId);
    }
}
