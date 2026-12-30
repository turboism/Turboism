package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#EXPORT_PNG_SEQUENCE}, configuring canvas
 * dimensions, frame rate, frame range, transparency, quality, sequence numbering,
 * Cubism 5.2+ physics/MotionSync evaluation, and scene scope.
 *
 * <p>Setting {@code applyPhysicsAndMotionSync} to {@code true} requires Cubism Editor 5.2.00 or
 * newer; on Cubism Editor 5.0.00–5.1.03 (whose native 5-argument render context constructor has
 * no physics/MotionSync flag), the executor fails closed with
 * {@link EditorCommandResult.Status#UNAVAILABLE}.</p>
 *
 * @param width output image width in pixels ({@code 0} uses scene width)
 * @param height output image height in pixels ({@code 0} uses scene height)
 * @param fps output frames per second ({@code 0.0} uses scene FPS)
 * @param startFrame inclusive start frame ({@code >= 0}; {@code 0} uses scene start)
 * @param endFrame inclusive end frame ({@code >= 0}; {@code 0} uses full scene duration)
 * @param transparentBackground whether to preserve transparent background alpha
 * @param quality compression quality hint in {@code [1, 100]}
 * @param zeroPadDigits number of digits for frame sequence numbering in {@code [1, 8]}
 * @param sceneScope target scene selection scope (defaults to {@link EditorSceneExportScope#activeScene()})
 * @param applyPhysicsAndMotionSync whether to apply physics and MotionSync on Cubism 5.2+
 *     (default {@code false}; fails closed with {@code UNAVAILABLE} on Cubism 5.0–5.1)
 */
@CubismEditor
public record EditorPngSequenceExportOptions(
        int width,
        int height,
        double fps,
        int startFrame,
        int endFrame,
        boolean transparentBackground,
        int quality,
        int zeroPadDigits,
        EditorSceneExportScope sceneScope,
        boolean applyPhysicsAndMotionSync)
        implements EditorFileCommandOptions {

    /**
     * Creates PNG sequence export options targeting the currently active scene with
     * {@code applyPhysicsAndMotionSync} disabled.
     *
     * @param width output image width in pixels
     * @param height output image height in pixels
     * @param fps output frames per second
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param transparentBackground whether to preserve transparent background alpha
     * @param quality compression quality hint in {@code [1, 100]}
     * @param zeroPadDigits number of digits for frame sequence numbering in {@code [1, 8]}
     */
    public EditorPngSequenceExportOptions(
            final int width,
            final int height,
            final double fps,
            final int startFrame,
            final int endFrame,
            final boolean transparentBackground,
            final int quality,
            final int zeroPadDigits) {
        this(
                width,
                height,
                fps,
                startFrame,
                endFrame,
                transparentBackground,
                quality,
                zeroPadDigits,
                EditorSceneExportScope.activeScene(),
                false);
    }

    /**
     * Creates PNG sequence export options with an explicit scene export scope and
     * {@code applyPhysicsAndMotionSync} disabled.
     *
     * @param width output image width in pixels
     * @param height output image height in pixels
     * @param fps output frames per second
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param transparentBackground whether to preserve transparent background alpha
     * @param quality compression quality hint in {@code [1, 100]}
     * @param zeroPadDigits number of digits for frame sequence numbering in {@code [1, 8]}
     * @param sceneScope target scene selection scope
     */
    public EditorPngSequenceExportOptions(
            final int width,
            final int height,
            final double fps,
            final int startFrame,
            final int endFrame,
            final boolean transparentBackground,
            final int quality,
            final int zeroPadDigits,
            final EditorSceneExportScope sceneScope) {
        this(
                width,
                height,
                fps,
                startFrame,
                endFrame,
                transparentBackground,
                quality,
                zeroPadDigits,
                sceneScope,
                false);
    }

    /**
     * Creates PNG sequence export options targeting the currently active scene with an explicit
     * Cubism 5.2+ physics/MotionSync setting.
     *
     * @param width output image width in pixels
     * @param height output image height in pixels
     * @param fps output frames per second
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param transparentBackground whether to preserve transparent background alpha
     * @param quality compression quality hint in {@code [1, 100]}
     * @param zeroPadDigits number of digits for frame sequence numbering in {@code [1, 8]}
     * @param applyPhysicsAndMotionSync whether to apply physics and MotionSync on Cubism 5.2+
     */
    public EditorPngSequenceExportOptions(
            final int width,
            final int height,
            final double fps,
            final int startFrame,
            final int endFrame,
            final boolean transparentBackground,
            final int quality,
            final int zeroPadDigits,
            final boolean applyPhysicsAndMotionSync) {
        this(
                width,
                height,
                fps,
                startFrame,
                endFrame,
                transparentBackground,
                quality,
                zeroPadDigits,
                EditorSceneExportScope.activeScene(),
                applyPhysicsAndMotionSync);
    }

    /**
     * Validates PNG sequence export dimensions, frame range, quality, digit padding, and scene scope.
     *
     * @param width output image width in pixels
     * @param height output image height in pixels
     * @param fps output frames per second
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param transparentBackground whether to preserve transparent background alpha
     * @param quality compression quality hint in {@code [1, 100]}
     * @param zeroPadDigits number of digits for frame sequence numbering in {@code [1, 8]}
     * @param sceneScope target scene selection scope
     * @param applyPhysicsAndMotionSync whether to apply physics and MotionSync on Cubism 5.2+
     */
    public EditorPngSequenceExportOptions {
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
        if (zeroPadDigits < 1 || zeroPadDigits > 8) {
            throw new IllegalArgumentException("zeroPadDigits must be between 1 and 8");
        }
    }

    /**
     * Returns default PNG sequence export options (scene dimensions and FPS, full range,
     * transparent background enabled, quality 100, 4-digit frame padding).
     *
     * @return default PNG sequence export options
     */
    public static EditorPngSequenceExportOptions defaults() {
        return new EditorPngSequenceExportOptions(0, 0, 0.0, 0, 0, true, 100, 4);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.EXPORT_PNG_SEQUENCE;
    }
}
