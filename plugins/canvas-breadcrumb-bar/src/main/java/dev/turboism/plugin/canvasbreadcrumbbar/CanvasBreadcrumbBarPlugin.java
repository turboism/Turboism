package dev.turboism.plugin.canvasbreadcrumbbar;

import dev.turboism.plugin.canvasbreadcrumbbar.ui.CanvasBreadcrumbBarController;
import dev.turboism.sdk.plugin.AbstractTurboismPlugin;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;

/**
 * Turboism plugin entrypoint for the Canvas Breadcrumb Bar.
 */
public final class CanvasBreadcrumbBarPlugin extends AbstractTurboismPlugin {

    private PluginLogger logger;
    private CanvasBreadcrumbBarController controller;

    /** Creates a new plugin instance. */
    public CanvasBreadcrumbBarPlugin() {}

    @Override
    public synchronized void init(final PluginContext context) {
        super.init(context);
        this.logger = context.logger();
        logger.info("CanvasBreadcrumbBarPlugin initialized");
    }

    @Override
    public synchronized void enable() {
        super.enable();
        if (controller != null) {
            return;
        }
        final CanvasBreadcrumbBarController next = new CanvasBreadcrumbBarController(context());
        next.start();
        controller = next;
        disposalScope().register(next::close);
        logger.info("CanvasBreadcrumbBarPlugin enabled");
    }

    @Override
    public synchronized void disable() {
        final CanvasBreadcrumbBarController current = controller;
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
            throw new IllegalStateException("CanvasBreadcrumbBarPlugin disable failed", e);
        }
        if (logger != null) {
            logger.info("CanvasBreadcrumbBarPlugin disabled");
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
            throw new IllegalStateException("CanvasBreadcrumbBarPlugin shutdown failed", e);
        }
        if (logger != null) {
            logger.info("CanvasBreadcrumbBarPlugin shutdown");
        }
    }
}
