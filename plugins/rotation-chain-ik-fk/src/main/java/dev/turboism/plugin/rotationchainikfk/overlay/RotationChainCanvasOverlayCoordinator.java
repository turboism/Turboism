package dev.turboism.plugin.rotationchainikfk.overlay;

import dev.turboism.plugin.rotationchainikfk.overlay.IkCanvasDragController.DragOutcome;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayCapabilityStatus;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.CanvasPointerButton;
import dev.turboism.sdk.ui.CanvasPointerDisposition;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Coordinates interactive host canvas overlay surface lifecycle, scene publication, and pointer
 * event translation for {@code rotation-chain-ik-fk}.
 */
public final class RotationChainCanvasOverlayCoordinator {

    private Registration overlayRegistration;
    private volatile CanvasOverlaySurface overlaySurface;
    private volatile boolean ready;

    /** Creates an unbound overlay coordinator. */
    public RotationChainCanvasOverlayCoordinator() {}

    /**
     * Returns whether a live {@link CanvasOverlaySurface} is currently attached.
     *
     * @return {@code true} when interactive host canvas rendering and pointer dispatch are active
     */
    public boolean isReady() {
        return ready;
    }

    /**
     * Registers either an interactive {@link CanvasOverlaySurface} (when the host bridge is ready)
     * or falls back to a passive overlay contribution.
     *
     * @param context plugin context for disposable scope registration
     * @param uiHost host UI capability service
     * @param logger plugin logger
     * @param overlayId overlay contribution identifier
     * @param overlayAnchor overlay anchor identifier
     * @param overlayPriority overlay stacking priority
     * @param isDisabled supplier returning {@code true} when the owning plugin is disabled
     * @param onPress handler invoked for primary pointer presses
     * @param onMove handler invoked for pointer moves/drags
     * @param onRelease handler invoked for pointer releases
     * @param onCancel handler invoked for Escape/cancel events
     */
    public void register(
            final PluginContext context,
            final UiHostCapabilityService uiHost,
            final PluginLogger logger,
            final String overlayId,
            final String overlayAnchor,
            final int overlayPriority,
            final BooleanSupplier isDisabled,
            final Function<Point2, DragOutcome> onPress,
            final Function<Point2, DragOutcome> onMove,
            final Function<Point2, DragOutcome> onRelease,
            final Supplier<DragOutcome> onCancel) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(uiHost, "uiHost");
        Objects.requireNonNull(logger, "logger");
        if (!uiHost.isAvailable()) {
            this.ready = false;
            return;
        }
        final OverlayContribution contribution = new OverlayContribution(overlayId, overlayAnchor, overlayPriority);
        try {
            final CanvasOverlayCapabilityStatus capabilities = uiHost.canvasOverlayCapabilities();
            if (capabilities != null && capabilities.isReady()) {
                final CanvasOverlaySurface surface = uiHost.openCanvasOverlay(contribution);
                surface.setPointerListener(new PointerListener(isDisabled, onPress, onMove, onRelease, onCancel));
                this.overlaySurface = surface;
                this.overlayRegistration = surface;
                this.ready = true;
                context.disposableScope().register(surface);
                return;
            }
        } catch (final UnsupportedOperationException | IllegalStateException ex) {
            this.overlaySurface = null;
            this.ready = false;
            logger.debug("Interactive canvas overlay surface unavailable: " + ex.getMessage());
        }
        this.ready = false;
        try {
            this.overlayRegistration = uiHost.contributeOverlay(contribution);
            context.disposableScope().register(this.overlayRegistration);
        } catch (final UnsupportedOperationException ex) {
            logger.debug("Canvas overlay contribution unavailable: " + ex.getMessage());
        }
    }

    /**
     * Publishes an {@link IkOverlayScene} to the attached {@link CanvasOverlaySurface}, if any.
     *
     * @param scene overlay scene to publish (null publishes an empty scene)
     * @param logger plugin logger for reporting publish failures
     */
    public void publish(final IkOverlayScene scene, final PluginLogger logger) {
        final CanvasOverlaySurface surface = this.overlaySurface;
        if (surface == null) {
            return;
        }
        try {
            surface.setScene(scene == null ? CanvasOverlayScene.EMPTY : scene.toCanvasOverlayScene());
        } catch (final RuntimeException failure) {
            if (logger != null) {
                logger.warn("Failed to publish IK overlay scene: " + failure.getMessage());
            }
        }
    }

    /** Closes any active overlay registration and resets readiness state. */
    public void close() {
        final Registration registration = this.overlayRegistration;
        this.overlayRegistration = null;
        this.overlaySurface = null;
        this.ready = false;
        if (registration != null) {
            try {
                registration.close();
            } catch (final RuntimeException ignored) {
                // Best-effort cleanup during plugin disable.
            }
        }
    }

    private static CanvasPointerDisposition toDisposition(final DragOutcome outcome) {
        if (outcome == null) {
            return CanvasPointerDisposition.IGNORED;
        }
        return switch (outcome.kind()) {
            case DRAG_STARTED, PREVIEWED, COMMITTED -> CanvasPointerDisposition.CONSUMED;
            case YIELDED -> CanvasPointerDisposition.YIELDED;
            case IGNORED, CANCELLED -> CanvasPointerDisposition.IGNORED;
        };
    }

    private static final class PointerListener implements CanvasOverlayPointerListener {

        private final BooleanSupplier isDisabled;
        private final Function<Point2, DragOutcome> onPress;
        private final Function<Point2, DragOutcome> onMove;
        private final Function<Point2, DragOutcome> onRelease;
        private final Supplier<DragOutcome> onCancel;

        private PointerListener(
                final BooleanSupplier isDisabled,
                final Function<Point2, DragOutcome> onPress,
                final Function<Point2, DragOutcome> onMove,
                final Function<Point2, DragOutcome> onRelease,
                final Supplier<DragOutcome> onCancel) {
            this.isDisabled = isDisabled;
            this.onPress = onPress;
            this.onMove = onMove;
            this.onRelease = onRelease;
            this.onCancel = onCancel;
        }

        @Override
        public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
            if (isDisabled.getAsBoolean() || event.button() != CanvasPointerButton.PRIMARY) {
                return CanvasPointerDisposition.IGNORED;
            }
            return toDisposition(onPress.apply(event.canvasPosition()));
        }

        @Override
        public CanvasPointerDisposition onPointerMove(final CanvasPointerEvent event) {
            if (isDisabled.getAsBoolean()) {
                return CanvasPointerDisposition.IGNORED;
            }
            return toDisposition(onMove.apply(event.canvasPosition()));
        }

        @Override
        public CanvasPointerDisposition onPointerRelease(final CanvasPointerEvent event) {
            if (isDisabled.getAsBoolean()) {
                return CanvasPointerDisposition.IGNORED;
            }
            return toDisposition(onRelease.apply(event.canvasPosition()));
        }

        @Override
        public boolean onDragCancel() {
            if (isDisabled.getAsBoolean()) {
                return false;
            }
            return onCancel.get().consumed();
        }
    }
}
