package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#EXPORT_VIDEO}, configuring canvas
 * dimensions, frame rate, frame range, transparency, quality, audio inclusion, and container
 * format.
 *
 * @param width output video width in pixels ({@code 0} uses scene width)
 * @param height output video height in pixels ({@code 0} uses scene height)
 * @param fps output frames per second ({@code 0.0} uses scene FPS)
 * @param startFrame inclusive start frame ({@code >= 0}; {@code 0} uses scene start)
 * @param endFrame inclusive end frame ({@code >= 0}; {@code 0} uses full scene duration)
 * @param transparentBackground whether to preserve transparent background when supported by format
 * @param quality video encoding quality in {@code [1, 100]}
 * @param includeAudio whether to mix and mux active unmuted audio tracks into the exported video
 * @param format target video container format
 * @param sceneScope target scene selection scope (defaults to {@link EditorSceneExportScope#activeScene()})
 */
@CubismEditor
public record EditorVideoExportOptions(
        int width,
        int height,
        double fps,
        int startFrame,
        int endFrame,
        boolean transparentBackground,
        int quality,
        boolean includeAudio,
        VideoFormat format,
        EditorSceneExportScope sceneScope)
        implements EditorFileCommandOptions {

    /** Supported native Cubism video output container formats. */
    @CubismEditor
    public enum VideoFormat {
        /** MPEG-4 Part 14 video container ({@code .mp4}). */
        MP4,
        /** QuickTime movie container ({@code .mov}). */
        MOV,
        /** WebM video container ({@code .webm}). */
        WEBM
    }

    /**
     * Creates video export options targeting the currently active scene.
     *
     * @param width output video width in pixels
     * @param height output video height in pixels
     * @param fps output frames per second
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param transparentBackground whether to preserve transparent background
     * @param quality video encoding quality in {@code [1, 100]}
     * @param includeAudio whether to mux active unmuted audio tracks
     * @param format target video container format
     */
    public EditorVideoExportOptions(
            final int width,
            final int height,
            final double fps,
            final int startFrame,
            final int endFrame,
            final boolean transparentBackground,
            final int quality,
            final boolean includeAudio,
            final VideoFormat format) {
        this(
                width,
                height,
                fps,
                startFrame,
                endFrame,
                transparentBackground,
                quality,
                includeAudio,
                format,
                EditorSceneExportScope.activeScene());
    }

    /**
     * Validates video export dimensions, frame range, quality, container format, and scene scope.
     *
     * @param width output video width in pixels
     * @param height output video height in pixels
     * @param fps output frames per second
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @param transparentBackground whether to preserve transparent background
     * @param quality video encoding quality in {@code [1, 100]}
     * @param includeAudio whether to mux active unmuted audio tracks
     * @param format target video container format
     * @param sceneScope target scene selection scope
     */
    public EditorVideoExportOptions {
        format = Objects.requireNonNull(format, "format");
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
     * Returns default video export options (scene dimensions and FPS, full range, opaque MP4,
     * high quality, video-only without audio muxing).
     *
     * @return default video export options
     */
    public static EditorVideoExportOptions defaults() {
        return new EditorVideoExportOptions(0, 0, 0.0, 0, 0, false, 90, false, VideoFormat.MP4);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.EXPORT_VIDEO;
    }
}
