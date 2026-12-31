package dev.turboism.adapter.cubism.mesh;

import dev.turboism.sdk.cubism.mesh.SelectionMode;
import dev.turboism.sdk.cubism.model.Point2;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionListener;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/** Runtime-owned selection brush for one exact custom-tool activation lease. */
public final class SelectionBrushRoute implements AutoCloseable {
    private static final int MIN_RADIUS_PIXELS = 8;
    private static final int MAX_RADIUS_PIXELS = 128;
    private static final String ESCAPE_ACTION_KEY = "turboism:selection-brush-deactivate";

    private final Host host;
    private final BrushOverlayPanel overlay;
    private final MeshCanvasOverlayController overlayController;
    private final BrushStrokeAccumulator stroke = new BrushStrokeAccumulator();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile int radiusPixels = 32;
    private SelectionMode lockedStrokeMode = SelectionMode.ADD;
    private boolean projectionFailureReported;
    private boolean inputFailureReported;
    private boolean strokeFailed;
    private boolean forwarding;
    private int lastX;
    private int lastY;

    private final MouseAdapter mouse = new MouseAdapter() {
        @Override
        public void mousePressed(final MouseEvent event) {
            if (event.getButton() == MouseEvent.BUTTON1) {
                if (operational()) {
                    host.invalidateNativeControls();
                    if (!capturesInputAt(event.getX(), event.getY())) {
                        forward(event);
                        return;
                    }
                }
                event.consume();
                primaryPress(event);
            } else {
                forward(event);
            }
        }

        @Override
        public void mouseReleased(final MouseEvent event) {
            if (event.getButton() == MouseEvent.BUTTON1) {
                event.consume();
                primaryRelease();
            } else {
                forward(event);
            }
        }

        @Override
        public void mouseClicked(final MouseEvent event) {
            if (event.getButton() == MouseEvent.BUTTON1) event.consume();
            else forward(event);
        }

        @Override
        public void mouseEntered(final MouseEvent event) {
            host.invalidateNativeControls();
            forward(event);
        }

        @Override
        public void mouseExited(final MouseEvent event) {
            forward(event);
        }
    };

    private final MouseMotionListener motion = new MouseMotionListener() {
        @Override
        public void mouseDragged(final MouseEvent event) {
            if (stroke.active() || (event.getModifiersEx() & InputEvent.BUTTON1_DOWN_MASK) != 0) {
                event.consume();
                primaryDrag(event);
            } else {
                forward(event);
            }
        }

        @Override
        public void mouseMoved(final MouseEvent event) {
            forward(event);
        }
    };

    private final MouseWheelListener wheel = this::forward;

    /**
     * Creates a new {@code SelectionBrushRoute} instance.
     *
     * @param host the host
     */
    public SelectionBrushRoute(final Host host) {
        this.host = Objects.requireNonNull(host, "host");
        this.overlay = new BrushOverlayPanel(this::capturesInputAt);
        this.overlayController = MeshCanvasOverlayController.builder(overlay, ESCAPE_ACTION_KEY)
                .installOperationName("selection brush UI update")
                .cleanupOperationName("selection brush cleanup")
                .mouseListeners(mouse, motion, wheel)
                .operational(this::operational)
                .onEscapePressed(this::cancelStroke)
                .onEscapeDeactivate(() -> {
                    cancelStroke();
                    host.deactivate();
                })
                .onPositioned(() -> {
                    host.invalidateNativeControls();
                    reportOverlayGeometry("position");
                })
                .onBoundsChanged(host::invalidateNativeControls)
                .onHierarchyChanged(host::invalidateNativeControls)
                .onCleanupState(() -> {
                    stroke.cancel();
                    host.endStroke();
                    host.invalidateNativeControls();
                    overlay.clearTrail();
                })
                .allowOwnedFocusedWindow(false)
                .verifyEscapeBindingOwnership(true)
                .revalidateOnCleanup(true)
                .build();
    }

    /** Attaches this activation's overlay and input listeners to its current native canvas. */
    public void install() {
        requireOpen();
        if (!host.revalidate()) throw new IllegalStateException("selection-brush activation lease is stale");
        overlayController.install(host::component);
    }

    /**
     * Returns the component-pixel radius; stale or closed activations reject access.
     *
     * @return the radius pixels
     */
    public int radiusPixels() {
        requireCurrent();
        return radiusPixels;
    }

    /**
     * Sets the next stroke's radius within 8–128 component pixels.
     *
     * @param radiusPixels the radius pixels
     */
    public void setRadiusPixels(final int radiusPixels) {
        requireCurrent();
        if (radiusPixels < MIN_RADIUS_PIXELS || radiusPixels > MAX_RADIUS_PIXELS) {
            throw new IllegalArgumentException("radiusPixels must be within [8, 128]");
        }
        this.radiusPixels = radiusPixels;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        overlayController.cleanupEventually();
    }

    /**
     * Exposes the runtime-owned overlay to adapter regression tests, never to plugins.
     *
     * @return the overlay for tests
     */
    public JComponent overlayForTests() {
        return overlay;
    }

    /**
     * Reports transient preview visibility for adapter regression tests.
     *
     * @return {@code true} if preview visible for tests succeeds
     */
    public boolean previewVisibleForTests() {
        return overlay.previewVisible();
    }

    private void primaryPress(final MouseEvent event) {
        if (!operational()) return;
        final int snapshotRadius = radiusPixels;
        lastX = event.getX();
        lastY = event.getY();
        // The stroke and its preview are started first and independently of the mesh data: the
        // overlay radius is measured in component pixels, so it needs no vertex positions. Starting
        // the preview only after a successful projection meant any projection failure cancelled the
        // whole stroke, so the operator saw no trail at all and no reason for it.
        stroke.press(snapshotRadius);
        projectionFailureReported = false;
        strokeFailed = false;
        overlay.begin(lastX, lastY, snapshotRadius);

        try {
            final SelectionMode snapshotMode = host.selectionMode(
                    (event.getModifiersEx() & InputEvent.SHIFT_DOWN_MASK) != 0,
                    (event.getModifiersEx() & InputEvent.CTRL_DOWN_MASK) != 0,
                    (event.getModifiersEx() & InputEvent.ALT_DOWN_MASK) != 0);
            lockedStrokeMode = snapshotMode == null ? SelectionMode.ADD : snapshotMode;
            host.beginStroke();
            final float[] flatVertices = host.projectedVerticesFlat();
            if (flatVertices != null) {
                stroke.addHitsInCircle(flatVertices, lastX, lastY, snapshotRadius);
            } else {
                stroke.addHitsInCircle(host.projectedVertices(), lastX, lastY, snapshotRadius);
            }
            traceInput("press", event);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            strokeFailed = true;
            // Hit testing is best effort; the stroke keeps its preview and simply commits nothing.
            reportProjectionFailure("press", failure);
        }
    }

    private void primaryDrag(final MouseEvent event) {
        if (!stroke.active()) return;
        if (!operational()) {
            cancelStroke();
            return;
        }
        final int x = event.getX();
        final int y = event.getY();
        final int snapshotRadius = stroke.radiusPixels();
        // Extend the preview first for the same reason as the press: the trail must follow the
        // pointer even when the mesh data cannot be consulted.
        overlay.append(x, y);
        if (!strokeFailed) {
            try {
                final float[] flatVertices = host.projectedVerticesFlat();
                if (flatVertices != null) {
                    stroke.addHitsWithinStroke(flatVertices, lastX, lastY, x, y, snapshotRadius);
                } else {
                    stroke.addHitsWithinStroke(host.projectedVertices(), lastX, lastY, x, y, snapshotRadius);
                }
            } catch (Throwable failure) {
                dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
                strokeFailed = true;
                reportProjectionFailure("drag", failure);
            }
        }
        lastX = x;
        lastY = y;
        traceInput("drag", event);
    }

    private void traceInput(final String phase, final MouseEvent event) {
        if ("selection-brush".equals(System.getProperty("turboism.meshEditValidation.mode"))) {
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "selection-brush",
                    "input phase=" + phase + " x=" + event.getX() + " y=" + event.getY()
                            + " modifiers=" + event.getModifiersEx() + " radius=" + stroke.radiusPixels()
                            + " mode=" + lockedStrokeMode);
        }
    }

    /**
     * Reports one bounded projection failure per stroke.
     *
     * <p>Hit testing must never break the interaction, but a silent failure is what let an earlier
     * defect present as "the overlay does nothing". Only the phase, the exception class, and a
     * bounded message are disclosed, and at most once per stroke.</p>
     */
    private void reportProjectionFailure(final String phase, final Throwable failure) {
        if (projectionFailureReported) return;
        projectionFailureReported = true;
        try {
            final String detail = failure.getMessage();
            dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                    "selection-brush",
                    "phase=" + phase + " stroke rejected failure="
                            + failure.getClass().getSimpleName() + " detail="
                            + (detail == null || detail.isBlank()
                                    ? "none"
                                    : detail.length() <= 160 ? detail : detail.substring(0, 160)));
        } catch (Throwable ignored) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(ignored);
            // Diagnostics must never affect input handling.
        }
    }

    private void primaryRelease() {
        final List<Integer> hits = stroke.release();
        if ("selection-brush".equals(System.getProperty("turboism.meshEditValidation.mode"))) {
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "selection-brush",
                    "input phase=release hitCount=" + hits.size() + " mode=" + lockedStrokeMode + " failed="
                            + strokeFailed);
        }
        try {
            if (!strokeFailed && !hits.isEmpty() && operational()) host.commitSelection(hits, lockedStrokeMode);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            reportProjectionFailure("commit", failure);
            // Selection failure is contained at the runtime-owned host input boundary.
        } finally {
            host.endStroke();
            overlay.clearTrail();
            strokeFailed = false;
        }
    }

    private void cancelStroke() {
        stroke.cancel();
        host.endStroke();
        overlay.clearTrail();
    }

    private boolean operational() {
        if (closed.get() || !overlayController.isInstalled()) return false;
        try {
            return host.revalidate();
        } catch (Throwable ignored) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(ignored);
            return false;
        }
    }

    private boolean capturesInputAt(final int x, final int y) {
        if (!operational()) return false;
        if (overlayController.isNavigationPressed() && !stroke.active()) return false;
        try {
            return !host.nativeControlAt(x, y);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            if (!inputFailureReported) {
                inputFailureReported = true;
                try {
                    dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                            "selection-brush",
                            "native control region unavailable; input stays native failure="
                                    + failure.getClass().getSimpleName());
                } catch (Throwable ignored) {
                    dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(ignored);
                    // Diagnostics must never affect the native input path.
                }
            }
            return false;
        }
    }

    private void requireOpen() {
        if (closed.get()) throw new IllegalStateException("selection brush is closed");
    }

    private void requireCurrent() {
        requireOpen();
        if (!host.revalidate()) throw new IllegalStateException("selection-brush activation lease is stale");
    }

    /**
     * Records the overlay's real placement.
     *
     * <p>Whether the brush receives pointer input depends on placement, not on activation: a
     * zero-sized overlay, an overlay that is not showing, or a heavyweight sibling that paints and
     * takes input above it all produce the same user-visible symptom as "the tool does nothing".
     * {@code atCentre} names the component that would actually receive a mouse press at the
     * overlay's centre, and {@code lightweight} says whether that component is a Swing (lightweight)
     * component, because a heavyweight AWT canvas there removes both the preview and the input.</p>
     */
    private void reportOverlayGeometry(final String phase) {
        try {
            final JComponent targetComponent = overlayController.component();
            final java.awt.Container parent = overlay.getParent();
            final java.awt.Component atCentre = targetComponent == null
                    ? null
                    : targetComponent.getComponentAt(
                            Math.max(0, targetComponent.getWidth() / 2), Math.max(0, targetComponent.getHeight() / 2));
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "selection-brush",
                    "overlay " + phase
                            + " bounds=" + overlay.getWidth() + "x" + overlay.getHeight()
                            + " showing=" + overlay.isShowing()
                            + " visible=" + overlay.isVisible()
                            + " z=" + (parent == null ? "-1" : parent.getComponentZOrder(overlay))
                            + " onTop=" + (overlay == atCentre)
                            + " component="
                            + (targetComponent == null
                                    ? "none"
                                    : targetComponent.getClass().getName() + "@" + targetComponent.getWidth() + "x"
                                            + targetComponent.getHeight())
                            + " atCentre="
                            + (atCentre == null ? "none" : atCentre.getClass().getName())
                            + " lightweight="
                            + (atCentre == null ? "unknown" : String.valueOf(atCentre.isLightweight())));
        } catch (Throwable ignored) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(ignored);
            // Diagnostics must never affect input handling.
        }
    }

    private void forward(final MouseWheelEvent event) {
        final JComponent targetComponent = overlayController.component();
        if (forwarding || targetComponent == null) return;
        forwarding = true;
        try {
            final Point point = SwingUtilities.convertPoint(overlay, event.getPoint(), targetComponent);
            event.consume();
            targetComponent.dispatchEvent(new MouseWheelEvent(
                    targetComponent,
                    event.getID(),
                    event.getWhen(),
                    event.getModifiersEx(),
                    point.x,
                    point.y,
                    event.getClickCount(),
                    event.isPopupTrigger(),
                    event.getScrollType(),
                    event.getScrollAmount(),
                    event.getWheelRotation()));
        } finally {
            forwarding = false;
        }
    }

    private void forward(final MouseEvent event) {
        final JComponent targetComponent = overlayController.component();
        if (forwarding || targetComponent == null) return;
        forwarding = true;
        try {
            final Point point = SwingUtilities.convertPoint(overlay, event.getPoint(), targetComponent);
            event.consume();
            targetComponent.dispatchEvent(new MouseEvent(
                    targetComponent,
                    event.getID(),
                    event.getWhen(),
                    event.getModifiersEx(),
                    point.x,
                    point.y,
                    event.getClickCount(),
                    event.isPopupTrigger(),
                    event.getButton()));
        } finally {
            forwarding = false;
        }
    }

    /** Internal target adapter shared by temporary mesh and ordinary modeling selections. */
    public interface Host {
        /** Locks the candidate snapshot at primary press. */
        default void beginStroke() {}

        /** Releases the snapshot after completion or cancellation. */
        default void endStroke() {}

        /**
         * Returns the native canvas peer whose component coordinates define the brush.
         *
         * @return the component
         */
        JComponent component();

        /**
         * Reports native controls that must receive the original canvas input.
         *
         * @param x the x-coordinate
         * @param y the y-coordinate
         * @return {@code true} if native control at succeeds
         */
        default boolean nativeControlAt(final int x, final int y) {
            return false;
        }

        /**
         * Invalidates any cached native control bounds after layout, hierarchy, or pointer entry changes.
         */
        default void invalidateNativeControls() {}

        /**
         * Returns press-snapshot candidate positions in canvas-component pixels.
         *
         * @return the projected vertices
         */
        List<Point2> projectedVertices();

        /**
         * Returns press-snapshot candidate positions as flat XY pairs ({@code vertexCount * 2}) in
         * canvas-component pixels, or {@code null} to fall back to {@link #projectedVertices()}.
         *
         * @return flat projected XY pairs, or {@code null} when unsupported
         */
        default float[] projectedVerticesFlat() {
            return null;
        }

        /**
         * Commits candidate ordinals once, after the stroke releases.
         *
         * @param indices the indices
         * @param mode the mode
         */
        void commitSelection(List<Integer> indices, SelectionMode mode);

        /**
         * Resolves the press-time modifier combination to the tool's selection mode.
         *
         * @param shiftDown whether shift down is enabled
         * @param controlDown whether control down is enabled
         * @param altDown whether alt down is enabled
         * @return the selection mode
         */
        SelectionMode selectionMode(boolean shiftDown, boolean controlDown, boolean altDown);

        /**
         * Checks activation identity and any locked target snapshot before input or mutation.
         *
         * @return {@code true} if revalidate succeeds
         */
        boolean revalidate();

        /** Revokes the exact activation and all its owned state. */
        void deactivate();
    }
}
