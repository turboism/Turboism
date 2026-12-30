package dev.turboism.plugin.physicsgifrecorder;

import dev.turboism.plugin.physicsgifrecorder.service.GifRecordingController;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.cubism.preview.PreviewFrameService;
import dev.turboism.sdk.cubism.preview.PreviewFrameSource;
import dev.turboism.sdk.plugin.AbstractTurboismPlugin;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import java.util.Optional;

/**
 * Preview GIF and APNG recording plugin for the focused Physics Simulator preview surface.
 */
public final class PhysicsGifRecorderPlugin extends AbstractTurboismPlugin {

    private static final String STATUS_NOTIFICATION_ID = "physics-gif-recorder.gif.export";
    private static final String ACTION_PREFIX = "physics-gif-recorder.gif.";

    private boolean enabled;
    private UiScheduler uiScheduler;
    private PreviewFrameService previewFrames;
    private GifRecordingController recording;
    private PreviewFrameSource bound;
    private Registration focusSubscription;

    @Override
    public synchronized void enable() {
        super.enable();
        if (enabled) return;
        final PluginContext active = context();
        uiScheduler = active.uiScheduler();
        previewFrames = active.services().find(PreviewFrameService.class).orElseGet(PreviewFrameService::unavailable);
        final UiHostCapabilityService hostUi =
                active.services().find(UiHostCapabilityService.class).orElse(null);
        recording =
                new GifRecordingController(active.localization(), active.logger(), uiScheduler, (severity, message) -> {
                    if (hostUi != null) {
                        hostUi.notifyStatus(new StatusNotification(STATUS_NOTIFICATION_ID, severity, message));
                    }
                });
        disposalScope().register(recording);
        registerGifAction(
                "record-pause", "Record / pause / resume GIF", "F7", GifRecordingController.Command.RECORD_PAUSE);
        registerGifAction("pause", "Pause GIF recording", "Shift+F7", GifRecordingController.Command.PAUSE);
        registerGifAction("stop", "Stop and export GIF", "F8", GifRecordingController.Command.STOP);
        registerGifAction("discard", "Discard GIF recording", "F9", GifRecordingController.Command.DISCARD);
        enabled = true;
        focusSubscription = previewFrames.subscribeFocusChanges(this::onPreviewFocusChanged);
        disposalScope().register(focusSubscription);
        active.logger().info("Physics preview GIF recording enabled");
    }

    @Override
    public synchronized void disable() throws Exception {
        if (!enabled) {
            enabled = false;
            super.disable();
            return;
        }
        enabled = false;
        focusSubscription = null;
        recording = null;
        bound = null;
        previewFrames = null;
        super.disable();
    }

    @Override
    public synchronized void shutdown() throws Exception {
        enabled = false;
        focusSubscription = null;
        recording = null;
        bound = null;
        previewFrames = null;
        uiScheduler = null;
        super.shutdown();
    }

    private void registerGifAction(
            final String name,
            final String fallback,
            final String shortcut,
            final GifRecordingController.Command command) {
        final String id = ACTION_PREFIX + name;
        disposalScope()
                .register(context()
                        .actions()
                        .register(
                                id,
                                dev.turboism.sdk.action.ActionRegistry.Action.of(
                                        id,
                                        context().localization().text("gif." + name, fallback),
                                        shortcut,
                                        ignored -> dispatch(command))));
    }

    private synchronized void dispatch(final GifRecordingController.Command command) {
        final GifRecordingController controller = recording;
        if (controller == null || !enabled) return;
        if (bound == null) {
            refreshFocusedPreview();
        }
        controller.command(command);
    }

    private synchronized void onPreviewFocusChanged(final PreviewFocusEvent event) {
        final GifRecordingController controller = recording;
        if (!enabled || controller == null || event == null) return;
        if (event.kind() == PreviewFocusEvent.Kind.CLEARED) {
            unbindCurrent(controller);
            return;
        }
        bindSource(controller, event.source().orElse(null));
    }

    private void refreshFocusedPreview() {
        final GifRecordingController controller = recording;
        final PreviewFrameService service = previewFrames;
        if (!enabled || controller == null || service == null) return;
        Optional<PreviewFrameSource> focused;
        try {
            focused = service.focused();
        } catch (RuntimeException unavailable) {
            focused = Optional.empty();
        }
        bindSource(controller, focused.orElse(null));
    }

    private void bindSource(final GifRecordingController controller, final PreviewFrameSource next) {
        if (next == null) {
            unbindCurrent(controller);
            return;
        }
        if (next == bound) return;
        final PreviewFrameSource previous = bound;
        bound = next;
        if (previous != null) controller.unbind(previous);
        controller.bind(next);
    }

    private void unbindCurrent(final GifRecordingController controller) {
        final PreviewFrameSource stale = bound;
        bound = null;
        if (stale != null) controller.unbind(stale);
    }

    PreviewFrameSource boundSource() {
        return bound;
    }

    GifRecordingController recording() {
        return recording;
    }
}
