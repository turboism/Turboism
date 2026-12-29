package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Typed options for {@link EditorFileCommand#EXPORT_ANIMATED_GIF}, configuring canvas
 * dimensions, frame rate, frame range, transparency, looping, palette quantization, dithering,
 * anti-aliasing supersampling, frame optimization, and Cubism 5.2+ physics/MotionSync evaluation.
 *
 * <p>Setting {@code applyPhysicsAndMotionSync} to {@code true} requires Cubism Editor 5.2.00 or
 * newer; on Cubism Editor 5.0.00–5.1.03 (whose native 19-argument GIF export contract has no
 * physics/MotionSync flag), the executor fails closed with
 * {@link EditorCommandResult.Status#UNAVAILABLE}.</p>
 *
 * @param width output GIF width in pixels ({@code 0} uses scene width)
 * @param height output GIF height in pixels ({@code 0} uses scene height)
 * @param fps output frames per second ({@code 0.0} uses scene FPS)
 * @param startFrame inclusive start frame ({@code >= 0}; {@code 0} uses scene start)
 * @param endFrame inclusive end frame ({@code >= 0}; {@code 0} uses full scene duration)
 * @param transparentBackground whether to export with transparent background
 * @param loop whether the exported GIF loops infinitely
 * @param quality legacy quality hint in {@code [1, 100]} retained for backward compatibility;
 *     when using the 8-parameter constructor, monotonically mapped into {@code colorCount}
 * @param colorCount palette color count in {@code [2, 256]} (default {@code 256})
 * @param dither whether to enable palette dithering during GIF encoding (default {@code false})
 * @param supersampling whether to enable 2× anti-aliasing supersampling (default {@code false})
 * @param frameOptimization whether to enable inter-frame optimization (default {@code false})
 * @param applyPhysicsAndMotionSync whether to apply physics and MotionSync on Cubism 5.2+
 *     (default {@code false}; fails closed with {@code UNAVAILABLE} on Cubism 5.0–5.1)
 */
@CubismEditor
public record EditorAnimatedGifExportOptions(
        int width,
        int height,
        double fps,
        int startFrame,
        int endFrame,
        boolean transparentBackground,
        boolean loop,
        int quality,
        int colorCount,
        boolean dither,
        boolean supersampling,
        boolean frameOptimization,
        boolean applyPhysicsAndMotionSync)
        implements EditorFileCommandOptions {

    private static final int MIN_QUALITY = 1;
    private static final int MAX_QUALITY = 100;
    private static final int DEFAULT_QUALITY = 80;
    private static final int MIN_COLOR_COUNT = 2;
    private static final int MAX_COLOR_COUNT = 256;

    /**
     * Creates animated GIF export options from the legacy 8-parameter signature, monotonically
     * mapping {@code quality} ({@code [1, 100]}) into {@code colorCount} ({@code [2, 256]}) and
     * defaulting {@code dither}, {@code supersampling}, {@code frameOptimization}, and
     * {@code applyPhysicsAndMotionSync} to {@code false}.
     *
     * @param width output GIF width in pixels
     * @param height output GIF height in pixels
     * @param fps output frames per second
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param transparentBackground whether to export with transparent background
     * @param loop whether the exported GIF loops infinitely
     * @param quality legacy quality hint in {@code [1, 100]}
     */
    public EditorAnimatedGifExportOptions(
            final int width,
            final int height,
            final double fps,
            final int startFrame,
            final int endFrame,
            final boolean transparentBackground,
            final boolean loop,
            final int quality) {
        this(
                width,
                height,
                fps,
                startFrame,
                endFrame,
                transparentBackground,
                loop,
                quality,
                mapLegacyQualityToColorCount(quality),
                false,
                false,
                false,
                false);
    }

    /**
     * Validates animated GIF export dimensions, frame range, legacy quality, and palette color count.
     *
     * @param width output GIF width in pixels
     * @param height output GIF height in pixels
     * @param fps output frames per second
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param transparentBackground whether to export with transparent background
     * @param loop whether the exported GIF loops infinitely
     * @param quality legacy quality hint in {@code [1, 100]}
     * @param colorCount palette color count in {@code [2, 256]}
     * @param dither whether to enable palette dithering
     * @param supersampling whether to enable 2× anti-aliasing supersampling
     * @param frameOptimization whether to enable inter-frame optimization
     * @param applyPhysicsAndMotionSync whether to apply physics and MotionSync on Cubism 5.2+
     */
    public EditorAnimatedGifExportOptions {
        if (width < 0) {
            throw new IllegalArgumentException("width must be >= 0");
        }
        if (height < 0) {
            throw new IllegalArgumentException("height must be >= 0");
        }
        if (!Double.isFinite(fps) || fps < 0.0) {
            throw new IllegalArgumentException("fps must be finite and >= 0");
        }
        if (startFrame < 0) {
            throw new IllegalArgumentException("startFrame must be >= 0");
        }
        if (endFrame < 0) {
            throw new IllegalArgumentException("endFrame must be >= 0");
        }
        if (endFrame > 0 && startFrame > endFrame) {
            throw new IllegalArgumentException("startFrame must be <= endFrame when endFrame is positive");
        }
        if (quality < MIN_QUALITY || quality > MAX_QUALITY) {
            throw new IllegalArgumentException("quality must be between 1 and 100");
        }
        if (colorCount < MIN_COLOR_COUNT || colorCount > MAX_COLOR_COUNT) {
            throw new IllegalArgumentException("colorCount must be between 2 and 256");
        }
    }

    private static int mapLegacyQualityToColorCount(final int quality) {
        if (quality < MIN_QUALITY || quality > MAX_QUALITY) {
            throw new IllegalArgumentException("quality must be between 1 and 100");
        }
        final double ratio = (double) (quality - MIN_QUALITY) / (double) (MAX_QUALITY - MIN_QUALITY);
        return MIN_COLOR_COUNT + (int) Math.round(ratio * (MAX_COLOR_COUNT - MIN_COLOR_COUNT));
    }

    /**
     * Returns default animated GIF export options (scene dimensions and FPS, full range,
     * transparent background disabled, looping enabled, legacy quality 80, palette color count
     * 256, and optional dithering/supersampling/frame-optimization/physics flags disabled).
     *
     * @return default animated GIF export options
     */
    public static EditorAnimatedGifExportOptions defaults() {
        return new EditorAnimatedGifExportOptions(
                0, 0, 0.0, 0, 0, false, true, DEFAULT_QUALITY, MAX_COLOR_COUNT, false, false, false, false);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.EXPORT_ANIMATED_GIF;
    }
}
