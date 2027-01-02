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
        Exception aggregated = null;
        if (current != null) {
            try {
                current.close();
            } catch (Exception e) {
                aggregated = e;
            }
        }
        try {
            super.disable();
        } catch (Exception e) {
            if (aggregated == null) {
                aggregated = e;
            } else if (aggregated != e) {
                aggregated.addSuppressed(e);
            }
        }
        if (aggregated != null && logger != null) {
            logger.error("ViewportTempSnapshotBarPlugin disable encountered cleanup failure", aggregated);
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
            if (logger != null) {
                logger.error("ViewportTempSnapshotBarPlugin shutdown encountered cleanup failure", e);
            }
        }
        if (logger != null) {
            logger.info("ViewportTempSnapshotBarPlugin shutdown");
        }
    }
}
