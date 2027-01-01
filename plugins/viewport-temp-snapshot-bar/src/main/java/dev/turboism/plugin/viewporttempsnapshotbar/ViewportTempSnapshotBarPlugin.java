package dev.turboism.plugin.viewporttempsnapshotbar;

import dev.turboism.plugin.viewporttempsnapshotbar.ui.ViewportTempSnapshotBarController;
import dev.turboism.sdk.plugin.AbstractTurboismPlugin;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;

/**
 * Turboism plugin entrypoint for the Viewport Temp Snapshot Bar.
 */
public final class ViewportTempSnapshotBarPlugin extends AbstractTurboismPlugin {

    private PluginLogger logger;
    private ViewportTempSnapshotBarController controller;

    /** Creates a new plugin instance. */
    public ViewportTempSnapshotBarPlugin() {}

    @Override
    public synchronized void init(final PluginContext context) {
        super.init(context);
        this.logger = context.logger();
        logger.info("ViewportTempSnapshotBarPlugin initialized");
    }

    @Override
    public synchronized void enable() {
        super.enable();
        if (controller != null) {
            return;
        }
        final ViewportTempSnapshotBarController next = new ViewportTempSnapshotBarController(context());
        next.start();
        controller = next;
        disposalScope().register(next::close);
        logger.info("ViewportTempSnapshotBarPlugin enabled");
    }

    @Override
    public synchronized void disable() {
        final ViewportTempSnapshotBarController current = controller;
        controller = null;
        if (current != null) {
            current.close();
        }
        try {
            super.disable();
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("ViewportTempSnapshotBarPlugin disable failed", e);
        }
        if (logger != null) {
            logger.info("ViewportTempSnapshotBarPlugin disabled");
        }
    }

    @Override
    public synchronized void shutdown() {
        disable();
        try {
            super.shutdown();
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("ViewportTempSnapshotBarPlugin shutdown failed", e);
        }
        if (logger != null) {
            logger.info("ViewportTempSnapshotBarPlugin shutdown");
        }
    }
}
