package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#IMPORT_MOTION}, selecting the target Live2D model
 * track and configuring keyframe overwrite/overlay behavior, legacy {@code .mtn} curve
 * simplification, and version-mismatch handling.
 *
 * <p>Both overwrite ({@code overwriteExistingKeyframes = true}) and lossless overlay
 * ({@code overwriteExistingKeyframes = false}) modes execute with full Cubism host Undo recording
 * and timeline UI refresh, and synchronize the imported motion's {@code AreBeziersRestricted}
 * metadata onto the active scene's {@code CMvMovieInfo}.</p>
 *
 * @param targetTrack target Live2D model track inside the active animation scene
 * @param overwriteExistingKeyframes {@code true} to replace existing keyframes on the target track,
 *     or {@code false} to perform a lossless overlay merge that preserves uninvolved parameter/part
 *     curves and merges non-overlapping keyframes/segments for shared curves (incoming keyframes
 *     take precedence on timestamp collisions)
 * @param mtnSimplificationThreshold non-negative value tolerance used to decimate redundant linear
 *     samples when normalizing legacy {@code .mtn} motion files ({@code 0.0} disables decimation)
 * @param versionMismatchPolicy policy applied when a {@code .motion3.json} file declares a
 *     {@code Version} outside the host importer's supported range
 */
@CubismEditor
public record EditorMotionImportOptions(
        EditorModelTrackTarget targetTrack,
        boolean overwriteExistingKeyframes,
        double mtnSimplificationThreshold,
        VersionMismatchPolicy versionMismatchPolicy)
        implements EditorFileCommandOptions {

    /** Default simplification tolerance for legacy {@code .mtn} curve normalization. */
    public static final double DEFAULT_MTN_SIMPLIFICATION_THRESHOLD = 0.001d;

    /**
     * Validates track target, simplification threshold, and version mismatch policy.
     *
     * @param targetTrack target Live2D model track inside the active animation scene
     * @param overwriteExistingKeyframes whether to overwrite existing keyframes on the target track
     * @param mtnSimplificationThreshold finite non-negative simplification tolerance for {@code .mtn} files
     * @param versionMismatchPolicy policy for out-of-range {@code .motion3.json} {@code Version} values
     * @throws NullPointerException when {@code targetTrack} or {@code versionMismatchPolicy} is {@code null}
     * @throws IllegalArgumentException when {@code mtnSimplificationThreshold} is negative or non-finite
     */
    public EditorMotionImportOptions {
        targetTrack = Objects.requireNonNull(targetTrack, "targetTrack");
        if (!Double.isFinite(mtnSimplificationThreshold) || mtnSimplificationThreshold < 0.0d) {
            throw new IllegalArgumentException("mtnSimplificationThreshold must be finite and >= 0");
        }
        versionMismatchPolicy = Objects.requireNonNull(versionMismatchPolicy, "versionMismatchPolicy");
    }

    /**
     * Returns default motion import options targeting the first Live2D model track, overwriting
     * existing keyframes, using {@link #DEFAULT_MTN_SIMPLIFICATION_THRESHOLD}, and rejecting
     * unsupported {@code .motion3.json} versions.
     *
     * @return default motion import options
     */
    public static EditorMotionImportOptions defaults() {
        return new EditorMotionImportOptions(
                EditorModelTrackTarget.first(),
                true,
                DEFAULT_MTN_SIMPLIFICATION_THRESHOLD,
                VersionMismatchPolicy.REJECT);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.IMPORT_MOTION;
    }

    /** Policy for handling {@code .motion3.json} files whose {@code Version} falls outside supported bounds. */
    @CubismEditor
    public enum VersionMismatchPolicy {
        /** Reject out-of-range versions without modifying the scene or opening modal dialogs. */
        REJECT,
        /** Allow importing out-of-range versions non-interactively when the host supports continuation. */
        ALLOW
    }
}
