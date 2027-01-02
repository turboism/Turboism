package dev.turboism.plugin.viewportsolobar;

import dev.turboism.plugin.viewportsolobar.ui.RestPosePreviewController;
import dev.turboism.plugin.viewportsolobar.ui.ViewportSoloBarController;
import dev.turboism.sdk.plugin.AbstractTurboismPlugin;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;

/**
 * Turboism plugin entrypoint for the Viewport Solo Bar and Rest Pose Preview toggle.
 */
public final class ViewportSoloBarPlugin extends AbstractTurboismPlugin {

    private PluginLogger logger;
    private ViewportSoloBarController controller;
    private RestPosePreviewController restPoseController;

    /** Creates a new plugin instance. */
    public ViewportSoloBarPlugin() {}

    @Override
    public synchronized void init(final PluginContext context) {
        super.init(context);
        this.logger = context.logger();
        logger.info("ViewportSoloBarPlugin initialized");
    }

    @Override
    public synchronized void enable() {
        super.enable();
        if (controller != null) {
            return;
        }
        final ViewportSoloBarController next = new ViewportSoloBarController(context());
        next.start();
        controller = next;
        disposalScope().register(next::close);

        final RestPosePreviewController nextRestPose = new RestPosePreviewController(context());
        nextRestPose.start();
        restPoseController = nextRestPose;
        disposalScope().register(nextRestPose::close);

        logger.info("ViewportSoloBarPlugin enabled");
    }

    @Override
    public synchronized void disable() {
        final RestPosePreviewController currentRestPose = restPoseController;
        restPoseController = null;
        if (currentRestPose != null) {
            currentRestPose.close();
        }
        final ViewportSoloBarController current = controller;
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
            throw new IllegalStateException("ViewportSoloBarPlugin disable failed", e);
        }
        if (logger != null) {
            logger.info("ViewportSoloBarPlugin disabled");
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
            throw new IllegalStateException("ViewportSoloBarPlugin shutdown failed", e);
        }
        if (logger != null) {
            logger.info("ViewportSoloBarPlugin shutdown");
        }
    }
}
