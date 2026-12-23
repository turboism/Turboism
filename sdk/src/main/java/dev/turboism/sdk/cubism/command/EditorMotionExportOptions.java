package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#EXPORT_MOTION}, selecting the target Live2D model
 * track and configuring the 9 native {@code CMotionExporter} parameters.
 *
 * @param targetTrack target Live2D model track inside the active animation scene
 * @param bakeAnimation whether to bake animation curves during export
 * @param startFrame inclusive start frame ({@code >= 0}; {@code 0} uses scene start)
 * @param endFrame inclusive end frame ({@code >= 0}; {@code 0} uses full scene duration)
 * @param fps target frame rate override ({@code >= 0}; {@code 0} uses scene FPS)
 * @param valueDecimalPlaces decimal precision for exported parameter values ({@code >= 0}; {@code 0} uses default)
 * @param timeDecimalPlaces decimal precision for exported timestamps ({@code >= 0}; {@code 0} uses default)
 * @param useBezier whether to preserve Bezier curve segments in the exported motion
 * @param loop whether to mark the exported motion as looping
 * @param exportUserData whether to include user-data events in the exported motion
 */
@CubismEditor
public record EditorMotionExportOptions(
        EditorModelTrackTarget targetTrack,
        boolean bakeAnimation,
        int startFrame,
        int endFrame,
        int fps,
        int valueDecimalPlaces,
        int timeDecimalPlaces,
        boolean useBezier,
        boolean loop,
        boolean exportUserData)
        implements EditorFileCommandOptions {

    /**
     * Validates track target and non-negative numeric bounds.
     *
     * @param targetTrack target Live2D model track inside the active animation scene
     * @param bakeAnimation whether to bake animation curves during export
     * @param startFrame inclusive start frame ({@code >= 0}; {@code 0} uses scene start)
     * @param endFrame inclusive end frame ({@code >= 0}; {@code 0} uses full scene duration)
     * @param fps target frame rate override ({@code >= 0}; {@code 0} uses scene FPS)
     * @param valueDecimalPlaces decimal precision for exported parameter values ({@code >= 0}; {@code 0} uses default)
     * @param timeDecimalPlaces decimal precision for exported timestamps ({@code >= 0}; {@code 0} uses default)
     * @param useBezier whether to preserve Bezier curve segments in the exported motion
     * @param loop whether to mark the exported motion as looping
     * @param exportUserData whether to include user-data events in the exported motion
     * @throws NullPointerException when {@code targetTrack} is {@code null}
     * @throws IllegalArgumentException when any numeric setting is negative or {@code endFrame > 0}
     *     is less than {@code startFrame}
     */
    public EditorMotionExportOptions {
        targetTrack = Objects.requireNonNull(targetTrack, "targetTrack");
        if (startFrame < 0) {
            throw new IllegalArgumentException("startFrame must be >= 0");
        }
        if (endFrame < 0) {
            throw new IllegalArgumentException("endFrame must be >= 0");
        }
        if (endFrame > 0 && startFrame > endFrame) {
            throw new IllegalArgumentException("startFrame must be <= endFrame when endFrame is positive");
        }
        if (fps < 0) {
            throw new IllegalArgumentException("fps must be >= 0");
        }
        if (valueDecimalPlaces < 0) {
            throw new IllegalArgumentException("valueDecimalPlaces must be >= 0");
        }
        if (timeDecimalPlaces < 0) {
            throw new IllegalArgumentException("timeDecimalPlaces must be >= 0");
        }
    }

    /**
     * Returns default motion export options matching the runtime's baseline exporter configuration.
     *
     * @return default motion export options targeting the first Live2D model track
     */
    public static EditorMotionExportOptions defaults() {
        return new EditorMotionExportOptions(EditorModelTrackTarget.first(), false, 0, 0, 0, 0, 0, true, false, true);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.EXPORT_MOTION;
    }
}
