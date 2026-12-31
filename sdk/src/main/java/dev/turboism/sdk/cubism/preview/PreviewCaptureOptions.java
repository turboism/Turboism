package dev.turboism.sdk.cubism.preview;

import dev.turboism.sdk.CubismEditor;

/**
 * Options controlling how a {@link PreviewFrameSource} reads pixels from the host preview
 * framebuffer.
 *
 * @param includeAlpha {@code true} to read the alpha channel (RGBA) from the framebuffer, or
 *     {@code false} to read opaque RGB pixels only
 */
@CubismEditor
public record PreviewCaptureOptions(boolean includeAlpha) {

    private static final PreviewCaptureOptions DEFAULTS = new PreviewCaptureOptions(true);
    private static final PreviewCaptureOptions OPAQUE = new PreviewCaptureOptions(false);

    /**
     * Returns the default capture options, which preserve the alpha channel.
     *
     * @return default capture options with alpha readback enabled
     */
    public static PreviewCaptureOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns capture options that preserve the framebuffer alpha channel (RGBA).
     *
     * @return capture options with {@code includeAlpha = true}
     */
    public static PreviewCaptureOptions withAlpha() {
        return DEFAULTS;
    }

    /**
     * Returns capture options that read opaque RGB pixels without an alpha channel.
     *
     * @return capture options with {@code includeAlpha = false}
     */
    public static PreviewCaptureOptions opaque() {
        return OPAQUE;
    }
}
