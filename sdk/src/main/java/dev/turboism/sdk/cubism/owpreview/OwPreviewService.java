package dev.turboism.sdk.cubism.owpreview;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Exposes native Cubism Original Workflow ({@code OWViewer}) preview canvas controls across
 * reviewed Cubism Editor versions ({@code 5.0.00} through {@code 5.3.05}).
 *
 * <p>Supports both legacy ({@code 5.0.00} through {@code 5.2.02}) and modern ({@code 5.2.03}
 * through {@code 5.3.05}) {@code OWPreviewWidget} host contracts via explicit capability
 * probing and graceful degradation when a host version lacks a specific operation (such as
 * {@code getCameraScale()} prior to {@code 5.3.05}, {@code showFullModel()} or
 * {@code setOnCameraScaleChanged} prior to {@code 5.2.03}, or FPS configuration on
 * {@code 5.1.00} through {@code 5.2.02}).</p>
 *
 * <p>All operations are strictly event-driven or on-demand and fail closed with
 * {@link IllegalStateException} when {@code OWViewer} is closed or no OW project is loaded.</p>
 */
@CubismEditor(from = "5.0.00")
public interface OwPreviewService {

    /**
     * Queries host capability support for OWViewer preview canvas operations on the active
     * Cubism Editor version.
     *
     * @return immutable capability snapshot
     */
    PreviewCapabilities capabilities();

    /**
     * Reads a point-in-time snapshot of the preview canvas state, including current background
     * color, translucent mode (when readable), camera scale (on {@code 5.3.05+}), and capabilities.
     *
     * @return immutable preview state snapshot
     */
    PreviewStateSnapshot readState();

    /**
     * Reads the current camera scale factor on {@code 5.3.05+}. On earlier releases returns an
     * explicit unsupported result ({@code supported == false}) without throwing reflection errors.
     *
     * @return camera scale read result
     */
    CameraScaleReadResult getCameraScale();

    /**
     * Sets the preview canvas camera scale factor.
     *
     * @param scale positive finite scale factor
     * @return action result indicating whether the scale was applied
     */
    PreviewActionResult setCameraScale(float scale);

    /**
     * Frames the full model in the preview viewport ({@code 5.2.03+}). On earlier releases returns
     * explicit capability degradation ({@code supported == false}).
     *
     * @return action result
     */
    PreviewActionResult showFullModel();

    /**
     * Centers the preview camera on the model canvas.
     *
     * @return action result
     */
    PreviewActionResult centerCamera();

    /**
     * Clears residual mouse motion tracking state on the preview canvas.
     *
     * @return action result
     */
    PreviewActionResult clearMouseMotion();

    /**
     * Reads the current preview background color(s).
     *
     * @return immutable background color snapshot
     */
    BackgroundColorSnapshot readBackgroundColor();

    /**
     * Sets the preview background color used in normal (opaque) rendering mode.
     *
     * @param color target RGBA color
     * @return refreshed background color snapshot
     */
    BackgroundColorSnapshot setBackgroundColor(ColorRgba color);

    /**
     * Sets the temporary preview background color used in translucent rendering mode.
     *
     * @param color target RGBA color
     * @return refreshed background color snapshot
     */
    BackgroundColorSnapshot setTranslucentBackgroundColor(ColorRgba color);

    /**
     * Enables or disables translucent background mode on the preview canvas.
     *
     * @param translucent {@code true} to enable translucent mode, {@code false} for normal opaque mode
     * @return action result
     */
    PreviewActionResult setTranslucent(boolean translucent);

    /**
     * Sets the target preview rendering frame rate when supported by the active Cubism release
     * ({@code 5.0.00} through {@code 5.0.06} via {@code updateFps}, and {@code 5.2.03} through
     * {@code 5.3.05} via {@code setFps}). Returns explicit capability degradation on releases
     * where FPS control is absent ({@code 5.1.00} through {@code 5.2.02}).
     *
     * @param fps positive target frames per second
     * @return action result
     */
    PreviewActionResult setFps(int fps);

    /**
     * Registers an event-driven listener for preview camera scale changes via
     * {@code OWPreviewWidget#setOnCameraScaleChanged} ({@code 5.2.03+}). On earlier releases
     * returns an inactive subscription with an explicit degradation reason.
     *
     * @param listener callback invoked when the preview camera scale changes
     * @return closeable subscription handle
     */
    CameraScaleSubscription onCameraScaleChanged(CameraScaleListener listener);

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static OwPreviewService unavailable() {
        return UnavailableOwPreviewService.INSTANCE;
    }

    /** Event-driven listener notified when the OWViewer preview camera scale changes. */
    @FunctionalInterface
    interface CameraScaleListener {

        /**
         * Invoked when the preview camera scale changes.
         *
         * @param scale updated camera scale factor
         */
        void onCameraScaleChanged(float scale);
    }

    /** Closeable subscription handle for {@link #onCameraScaleChanged(CameraScaleListener)}. */
    interface CameraScaleSubscription extends AutoCloseable {

        /**
         * Returns whether the listener is actively attached to the host preview widget.
         *
         * @return {@code true} when active, {@code false} when degraded or closed
         */
        boolean active();

        /**
         * Returns the human-readable reason when the subscription is inactive, or empty string.
         *
         * @return unavailability reason or empty string
         */
        String unavailableReason();

        /** Detaches the listener cleanly. Idempotent. */
        @Override
        void close();
    }

    /**
     * Immutable RGBA color value with 8-bit integer channels in {@code [0, 255]}.
     *
     * @param red red channel in {@code [0, 255]}
     * @param green green channel in {@code [0, 255]}
     * @param blue blue channel in {@code [0, 255]}
     * @param alpha alpha channel in {@code [0, 255]}
     */
    record ColorRgba(int red, int green, int blue, int alpha) {

        /**
         * Validates RGBA channel bounds.
         *
         * @param red red channel
         * @param green green channel
         * @param blue blue channel
         * @param alpha alpha channel
         */
        public ColorRgba {
            validateChannel("red", red);
            validateChannel("green", green);
            validateChannel("blue", blue);
            validateChannel("alpha", alpha);
        }

        /**
         * Creates an opaque color with {@code alpha == 255}.
         *
         * @param red red channel in {@code [0, 255]}
         * @param green green channel in {@code [0, 255]}
         * @param blue blue channel in {@code [0, 255]}
         * @return opaque RGBA color
         */
        public static ColorRgba rgb(final int red, final int green, final int blue) {
            return new ColorRgba(red, green, blue, 255);
        }

        private static void validateChannel(final String name, final int value) {
            if (value < 0 || value > 255) {
                throw new IllegalArgumentException(name + " must be within [0, 255], got: " + value);
            }
        }
    }

    /**
     * Capability flags for OWViewer preview canvas controls on the active host version.
     *
     * @param cameraScaleWriteSupported whether setting camera scale is supported
     * @param cameraScaleReadSupported whether reading {@code OWPreviewWidget#getCameraScale()} is supported ({@code 5.3.05+})
     * @param showFullModelSupported whether {@code showFullModel()} is supported ({@code 5.2.03+})
     * @param centerCameraSupported whether centering the camera is supported
     * @param clearMouseMotionSupported whether {@code clearMouseMotion()} is supported
     * @param backgroundColorSupported whether normal background color read/write is supported
     * @param translucentBackgroundColorSupported whether translucent background color write is supported
     * @param translucentModeSupported whether {@code setTranslucent(boolean)} is supported
     * @param fpsSupported whether setting target FPS is supported ({@code 5.0.00–5.0.06} and {@code 5.2.03–5.3.05})
     * @param cameraScaleListenerSupported whether {@code setOnCameraScaleChanged} callback is supported ({@code 5.2.03+})
     * @param unavailableReason human-readable summary of degraded capabilities, or empty string
     */
    record PreviewCapabilities(
            boolean cameraScaleWriteSupported,
            boolean cameraScaleReadSupported,
            boolean showFullModelSupported,
            boolean centerCameraSupported,
            boolean clearMouseMotionSupported,
            boolean backgroundColorSupported,
            boolean translucentBackgroundColorSupported,
            boolean translucentModeSupported,
            boolean fpsSupported,
            boolean cameraScaleListenerSupported,
            String unavailableReason) {

        /**
         * Normalizes optional degradation reason.
         *
         * @param cameraScaleWriteSupported camera scale write support
         * @param cameraScaleReadSupported camera scale read support
         * @param showFullModelSupported show full model support
         * @param centerCameraSupported center camera support
         * @param clearMouseMotionSupported clear mouse motion support
         * @param backgroundColorSupported normal background color support
         * @param translucentBackgroundColorSupported translucent background color support
         * @param translucentModeSupported translucent mode toggle support
         * @param fpsSupported target FPS support
         * @param cameraScaleListenerSupported camera scale listener support
         * @param unavailableReason degradation reason
         */
        public PreviewCapabilities {
            unavailableReason = unavailableReason == null ? "" : unavailableReason;
        }
    }

    /**
     * Immutable snapshot of the current preview canvas state.
     *
     * @param cameraScale current camera scale when readable ({@code 5.3.05+}), or {@code null}
     * @param backgroundColor current background color when readable, or {@code null}
     * @param translucent current translucent mode when readable, or {@code null}
     * @param capabilities active host preview capabilities
     */
    record PreviewStateSnapshot(
            Float cameraScale, ColorRgba backgroundColor, Boolean translucent, PreviewCapabilities capabilities) {

        /**
         * Validates non-null capabilities.
         *
         * @param cameraScale current camera scale
         * @param backgroundColor current background color
         * @param translucent current translucent mode
         * @param capabilities active host capabilities
         */
        public PreviewStateSnapshot {
            Objects.requireNonNull(capabilities, "capabilities");
        }
    }

    /**
     * Result of reading the preview camera scale.
     *
     * @param supported whether {@code getCameraScale()} is supported on the active host version
     * @param scale current camera scale when supported, or {@code null}
     * @param unavailableReason human-readable degradation reason when unsupported, or empty string
     */
    record CameraScaleReadResult(boolean supported, Float scale, String unavailableReason) {

        /**
         * Normalizes optional reason string.
         *
         * @param supported support flag
         * @param scale scale value
         * @param unavailableReason degradation reason
         */
        public CameraScaleReadResult {
            unavailableReason = unavailableReason == null ? "" : unavailableReason;
        }
    }

    /**
     * Immutable result of a preview canvas control action.
     *
     * @param supported whether the operation is supported on the active host version
     * @param applied whether the operation was applied to the live preview widget
     * @param unavailableReason human-readable degradation reason when unsupported, or empty string
     */
    record PreviewActionResult(boolean supported, boolean applied, String unavailableReason) {

        /**
         * Normalizes optional reason string.
         *
         * @param supported support flag
         * @param applied applied flag
         * @param unavailableReason degradation reason
         */
        public PreviewActionResult {
            unavailableReason = unavailableReason == null ? "" : unavailableReason;
        }

        /**
         * Creates a successful applied action result.
         *
         * @return applied action result
         */
        public static PreviewActionResult ok() {
            return new PreviewActionResult(true, true, "");
        }

        /**
         * Creates an explicit capability degradation result.
         *
         * @param reason human-readable reason
         * @return unsupported action result
         */
        public static PreviewActionResult unsupported(final String reason) {
            return new PreviewActionResult(false, false, reason);
        }
    }

    /**
     * Immutable snapshot of preview background color configuration.
     *
     * @param supported whether background color access is supported
     * @param currentColor active background color reported by the preview widget, or {@code null}
     * @param normalColor normal/opaque background color when readable, or {@code null}
     * @param translucentColor translucent-mode temporary background color when readable, or {@code null}
     * @param unavailableReason human-readable degradation reason when unsupported, or empty string
     */
    record BackgroundColorSnapshot(
            boolean supported,
            ColorRgba currentColor,
            ColorRgba normalColor,
            ColorRgba translucentColor,
            String unavailableReason) {

        /**
         * Normalizes optional reason string.
         *
         * @param supported support flag
         * @param currentColor active background color
         * @param normalColor normal mode background color
         * @param translucentColor translucent mode background color
         * @param unavailableReason degradation reason
         */
        public BackgroundColorSnapshot {
            unavailableReason = unavailableReason == null ? "" : unavailableReason;
        }
    }
}

enum UnavailableOwPreviewService implements OwPreviewService {
    INSTANCE;

    private static IllegalStateException unavailableError(final String operation) {
        return new IllegalStateException(
                "Original Workflow Preview service is unavailable (no active OWViewer session): " + operation);
    }

    @Override
    public PreviewCapabilities capabilities() {
        throw unavailableError("capabilities");
    }

    @Override
    public PreviewStateSnapshot readState() {
        throw unavailableError("readState");
    }

    @Override
    public CameraScaleReadResult getCameraScale() {
        throw unavailableError("getCameraScale");
    }

    @Override
    public PreviewActionResult setCameraScale(final float scale) {
        throw unavailableError("setCameraScale");
    }

    @Override
    public PreviewActionResult showFullModel() {
        throw unavailableError("showFullModel");
    }

    @Override
    public PreviewActionResult centerCamera() {
        throw unavailableError("centerCamera");
    }

    @Override
    public PreviewActionResult clearMouseMotion() {
        throw unavailableError("clearMouseMotion");
    }

    @Override
    public BackgroundColorSnapshot readBackgroundColor() {
        throw unavailableError("readBackgroundColor");
    }

    @Override
    public BackgroundColorSnapshot setBackgroundColor(final ColorRgba color) {
        throw unavailableError("setBackgroundColor");
    }

    @Override
    public BackgroundColorSnapshot setTranslucentBackgroundColor(final ColorRgba color) {
        throw unavailableError("setTranslucentBackgroundColor");
    }

    @Override
    public PreviewActionResult setTranslucent(final boolean translucent) {
        throw unavailableError("setTranslucent");
    }

    @Override
    public PreviewActionResult setFps(final int fps) {
        throw unavailableError("setFps");
    }

    @Override
    public CameraScaleSubscription onCameraScaleChanged(final CameraScaleListener listener) {
        throw unavailableError("onCameraScaleChanged");
    }
}
