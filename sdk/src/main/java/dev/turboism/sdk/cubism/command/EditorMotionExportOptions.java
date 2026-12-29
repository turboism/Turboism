package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#EXPORT_MOTION}, selecting the target Live2D model
 * track and configuring the 9 native Cubism motion exporter dialog parameters.
 *
 * @param targetTrack target Live2D model track inside the active animation scene
 * @param outputWorkArea {@code true} to export only the scene work area, or {@code false} to export
 *     the full scene duration
 * @param parameterExportMode curve export filter for Live2D model parameters
 * @param partOpacityExportMode curve export filter for Live2D part opacity tracks
 * @param modelOpacityExportMode curve export filter for model opacity
 * @param lipSyncExportMode curve export filter for lip-sync tracks
 * @param eyeBlinkExportMode curve export filter for eye-blink tracks
 * @param exportEvents {@code true} to include scene events (user data) in the exported motion
 * @param bakeLipSyncAndEyeBlink {@code true} to bake lip-sync and eye-blinking into motion curves
 * @param applyFrameStepping {@code true} to apply scene frame stepping during export
 * @param sceneScope target scene selection scope (defaults to {@link EditorSceneExportScope#activeScene()})
 */
@CubismEditor
public record EditorMotionExportOptions(
        EditorModelTrackTarget targetTrack,
        boolean outputWorkArea,
        ParameterExportMode parameterExportMode,
        PartOpacityExportMode partOpacityExportMode,
        CurveExportMode modelOpacityExportMode,
        CurveExportMode lipSyncExportMode,
        CurveExportMode eyeBlinkExportMode,
        boolean exportEvents,
        boolean bakeLipSyncAndEyeBlink,
        boolean applyFrameStepping,
        EditorSceneExportScope sceneScope)
        implements EditorFileCommandOptions {

    /**
     * Creates motion export options targeting the currently active scene.
     *
     * @param targetTrack target Live2D model track inside the active animation scene
     * @param outputWorkArea whether to export only the scene work area
     * @param parameterExportMode curve export filter for Live2D model parameters
     * @param partOpacityExportMode curve export filter for Live2D part opacity tracks
     * @param modelOpacityExportMode curve export filter for model opacity
     * @param lipSyncExportMode curve export filter for lip-sync tracks
     * @param eyeBlinkExportMode curve export filter for eye-blink tracks
     * @param exportEvents whether to export scene events
     * @param bakeLipSyncAndEyeBlink whether to bake lip-sync and eye-blinking into motion curves
     * @param applyFrameStepping whether to apply frame stepping during export
     */
    public EditorMotionExportOptions(
            final EditorModelTrackTarget targetTrack,
            final boolean outputWorkArea,
            final ParameterExportMode parameterExportMode,
            final PartOpacityExportMode partOpacityExportMode,
            final CurveExportMode modelOpacityExportMode,
            final CurveExportMode lipSyncExportMode,
            final CurveExportMode eyeBlinkExportMode,
            final boolean exportEvents,
            final boolean bakeLipSyncAndEyeBlink,
            final boolean applyFrameStepping) {
        this(
                targetTrack,
                outputWorkArea,
                parameterExportMode,
                partOpacityExportMode,
                modelOpacityExportMode,
                lipSyncExportMode,
                eyeBlinkExportMode,
                exportEvents,
                bakeLipSyncAndEyeBlink,
                applyFrameStepping,
                EditorSceneExportScope.activeScene());
    }

    /**
     * Validates track target, required curve export mode enums, and scene export scope.
     *
     * @param targetTrack target Live2D model track inside the active animation scene
     * @param outputWorkArea whether to export only the scene work area
     * @param parameterExportMode curve export filter for Live2D model parameters
     * @param partOpacityExportMode curve export filter for Live2D part opacity tracks
     * @param modelOpacityExportMode curve export filter for model opacity
     * @param lipSyncExportMode curve export filter for lip-sync tracks
     * @param eyeBlinkExportMode curve export filter for eye-blink tracks
     * @param exportEvents whether to export scene events
     * @param bakeLipSyncAndEyeBlink whether to bake lip-sync and eye-blinking into motion curves
     * @param applyFrameStepping whether to apply frame stepping during export
     * @param sceneScope target scene selection scope
     * @throws NullPointerException when {@code targetTrack}, {@code sceneScope}, or any export mode enum is {@code null}
     */
    public EditorMotionExportOptions {
        targetTrack = Objects.requireNonNull(targetTrack, "targetTrack");
        parameterExportMode = Objects.requireNonNull(parameterExportMode, "parameterExportMode");
        partOpacityExportMode = Objects.requireNonNull(partOpacityExportMode, "partOpacityExportMode");
        modelOpacityExportMode = Objects.requireNonNull(modelOpacityExportMode, "modelOpacityExportMode");
        lipSyncExportMode = Objects.requireNonNull(lipSyncExportMode, "lipSyncExportMode");
        eyeBlinkExportMode = Objects.requireNonNull(eyeBlinkExportMode, "eyeBlinkExportMode");
        sceneScope = Objects.requireNonNull(sceneScope, "sceneScope");
    }

    /**
     * Returns default motion export options matching Cubism Editor's lossless baseline dialog
     * configuration: full scene duration, all curves exported, events enabled, lip-sync/eye-blink
     * baking disabled, and frame stepping disabled.
     *
     * @return default motion export options targeting the first Live2D model track
     */
    public static EditorMotionExportOptions defaults() {
        return new EditorMotionExportOptions(
                EditorModelTrackTarget.first(),
                false,
                ParameterExportMode.ALL_PARAMETERS,
                PartOpacityExportMode.ALL_PARTS,
                CurveExportMode.EXPORT,
                CurveExportMode.EXPORT,
                CurveExportMode.EXPORT,
                true,
                false,
                false);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.EXPORT_MOTION;
    }

    /** Native Cubism parameter curve export mode (dialog indices 0 through 5). */
    @CubismEditor
    public enum ParameterExportMode {
        /** Export all Live2D model parameters (native index 0). */
        ALL_PARAMETERS,
        /** Export only parameters whose value changes across the scene (native index 1). */
        PARAMETERS_WITH_TRANSITION,
        /** Export only parameters that have at least one keyframe (native index 2). */
        KEYED_PARAMETERS,
        /** Export only non-shy parameters (native index 3). */
        NON_SHY_PARAMETERS,
        /** Export only non-frozen parameters (native index 4). */
        NON_FREEZE_PARAMETERS,
        /** Do not export parameter curves (native index 5). */
        NOT_OUTPUT
    }

    /** Native Cubism part opacity curve export mode (dialog indices 0 through 4). */
    @CubismEditor
    public enum PartOpacityExportMode {
        /** Export all part opacity curves (native index 0). */
        ALL_PARTS,
        /** Export only parts whose opacity changes across the scene (native index 1). */
        PARTS_WITH_TRANSITION,
        /** Export only parts that have at least one keyframe (native index 2). */
        KEYED_PARTS,
        /** Export only non-shy parts (native index 3). */
        NON_SHY_PARTS,
        /** Do not export part opacity curves (native index 4). */
        NOT_OUTPUT
    }

    /**
     * Native Cubism curve export mode shared by model opacity, lip-sync, and eye-blink tracks
     * (dialog indices 0 through 2).
     */
    @CubismEditor
    public enum CurveExportMode {
        /** Always export the curve (native index 0). */
        EXPORT,
        /** Export the curve only when at least one keyframe exists (native index 1). */
        ONLY_WHEN_KEY_EXISTS,
        /** Do not export the curve (native index 2). */
        NOT_OUTPUT
    }
}
