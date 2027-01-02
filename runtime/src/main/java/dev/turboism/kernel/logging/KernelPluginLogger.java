package dev.turboism.kernel.logging;

import dev.turboism.sdk.plugin.PluginLogger;
import java.util.Objects;

/**
 * Plugin-facing {@link PluginLogger} adapter that forwards records to a {@link KernelLogSink}
 * tagged with the owning plugin's identifier.
 */
public final class KernelPluginLogger implements PluginLogger {

    private final KernelLogSink log;
    private final String pluginId;

    /**
     * Creates a plugin logger bound to the given kernel log sink and plugin identifier.
     *
     * @param log target kernel log sink
     * @param pluginId owning plugin identifier used as the log component
     */
    public KernelPluginLogger(final KernelLogSink log, final String pluginId) {
        this.log = Objects.requireNonNull(log, "log");
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
    }

    @Override
    public void debug(final String message) {
        log.debug(pluginId, message);
    }

    @Override
    public void info(final String message) {
        log.info(pluginId, message);
    }

    @Override
    public void warn(final String message) {
        log.warn(pluginId, message);
    }

    @Override
    public void error(final String message) {
        log.error(pluginId, message, null);
    }

    @Override
    public void error(final String message, final Throwable throwable) {
        log.error(pluginId, message, throwable);
    }
}
