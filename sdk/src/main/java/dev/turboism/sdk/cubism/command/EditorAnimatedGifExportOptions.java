package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#EXPORT_ANIMATED_GIF}, configuring canvas
 * dimensions, frame rate, frame range, transparency, looping, quality, and scene scope.
 *
 * @param width output GIF width in pixels ({@code 0} uses scene width)
 * @param height output GIF height in pixels ({@code 0} uses scene height)
 * @param fps output frames per second ({@code 0.0} uses scene FPS)
 * @param startFrame inclusive start frame ({@code >= 0}; {@code 0} uses scene start)
 * @param endFrame inclusive end frame ({@code >= 0}; {@code 0} uses full scene duration)
 * @param transparentBackground whether to export with transparent background
 * @param loop whether the exported GIF loops infinitely
 * @param quality palette/dithering quality in {@code [1, 100]}
 * @param sceneScope target scene selection scope (defaults to {@link EditorSceneExportScope#activeScene()})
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
        EditorSceneExportScope sceneScope)
        implements EditorFileCommandOptions {

    /**
     * Creates animated GIF export options targeting the currently active scene.
     *
     * @param width output GIF width in pixels
     * @param height output GIF height in pixels
     * @param fps output frames per second
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param transparentBackground whether to export with transparent background
     * @param loop whether the exported GIF loops infinitely
     * @param quality palette/dithering quality in {@code [1, 100]}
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
                EditorSceneExportScope.activeScene());
    }

    /**
     * Validates animated GIF export dimensions, frame range, quality, and scene scope.
     *
     * @param width output GIF width in pixels
     * @param height output GIF height in pixels
     * @param fps output frames per second
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param transparentBackground whether to export with transparent background
     * @param loop whether the exported GIF loops infinitely
     * @param quality palette/dithering quality in {@code [1, 100]}
     * @param sceneScope target scene selection scope
     */
    public EditorAnimatedGifExportOptions {
        sceneScope = Objects.requireNonNull(sceneScope, "sceneScope");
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
        if (quality < 1 || quality > 100) {
            throw new IllegalArgumentException("quality must be between 1 and 100");
        }
    }

    /**
     * Returns default animated GIF export options (scene dimensions and FPS, full range,
     * transparent background disabled, looping enabled, quality 80).
     *
     * @return default animated GIF export options
     */
    public static EditorAnimatedGifExportOptions defaults() {
        return new EditorAnimatedGifExportOptions(0, 0, 0.0, 0, 0, false, true, 80);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.EXPORT_ANIMATED_GIF;
    }
}
