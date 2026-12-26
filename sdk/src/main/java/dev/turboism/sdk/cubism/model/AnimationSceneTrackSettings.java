package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Snapshot of a nested scene track ({@code CMvTrack_Scene_Source}) configuration on an
 * {@link AnimationTrackKind#SCENE} track.
 *
 * <p>The settings report whether playback clips the referenced scene to its own work area, whether
 * the time remapping curve is active, the referenced scene's frame range and canvas size, and the
 * admissible time remapping bounds. When time remapping is enabled, the track exposes its
 * {@code CMvAttrF} remapping curve as an ordinary {@link AnimationAttribute}; {@link
 * #timeRemapAttributeId()} names that attribute so callers can locate it without guessing host
 * attribute ids.</p>
 *
 * @param workAreaReferenced whether playback is clipped to the referenced scene's work area
 * @param timeRemapped whether the time remapping effect is active on this track
 * @param resourceSceneStartFrame first frame of the referenced scene
 * @param resourceSceneEndFrame last frame of the referenced scene
 * @param resourceSceneDuration duration of the referenced scene in frames
 * @param timeRemapRangeMin lowest admissible time remapping frame value
 * @param timeRemapRangeMax highest admissible time remapping frame value
 * @param resourceSceneSize canvas size of the referenced scene
 * @param timeRemapAttributeId stable attribute id of the time remapping curve, present only while
 *     time remapping is active
 */
@CubismEditor
public record AnimationSceneTrackSettings(
        boolean workAreaReferenced,
        boolean timeRemapped,
        int resourceSceneStartFrame,
        int resourceSceneEndFrame,
        int resourceSceneDuration,
        double timeRemapRangeMin,
        double timeRemapRangeMax,
        SceneSize resourceSceneSize,
        Optional<String> timeRemapAttributeId) {

    /**
     * Validates the nested scene track settings.
     *
     * @param workAreaReferenced whether playback is clipped to the referenced scene's work area
     * @param timeRemapped whether the time remapping effect is active on this track
     * @param resourceSceneStartFrame first frame of the referenced scene
     * @param resourceSceneEndFrame last frame of the referenced scene
     * @param resourceSceneDuration duration of the referenced scene in frames
     * @param timeRemapRangeMin lowest admissible time remapping frame value
     * @param timeRemapRangeMax highest admissible time remapping frame value
     * @param resourceSceneSize canvas size of the referenced scene
     * @param timeRemapAttributeId stable attribute id of the time remapping curve
     * @throws NullPointerException when {@code resourceSceneSize} or {@code timeRemapAttributeId} is
     *     {@code null}
     * @throws IllegalArgumentException when the scene duration is negative, a time remapping bound
     *     is not finite, or a present attribute id is blank
     */
    public AnimationSceneTrackSettings {
        Objects.requireNonNull(resourceSceneSize, "resourceSceneSize");
        Objects.requireNonNull(timeRemapAttributeId, "timeRemapAttributeId");
        if (resourceSceneDuration < 0) {
            throw new IllegalArgumentException("resourceSceneDuration must be >= 0");
        }
        if (!Double.isFinite(timeRemapRangeMin) || !Double.isFinite(timeRemapRangeMax)) {
            throw new IllegalArgumentException("time remapping bounds must be finite");
        }
        if (timeRemapAttributeId.isPresent() && timeRemapAttributeId.get().isBlank()) {
            throw new IllegalArgumentException("timeRemapAttributeId must be non-blank when present");
        }
    }

    /**
     * Canvas size of one referenced scene.
     *
     * @param width canvas width in pixels
     * @param height canvas height in pixels
     */
    @CubismEditor
    public record SceneSize(int width, int height) {

        /**
         * Validates the scene canvas size.
         *
         * @param width canvas width in pixels
         * @param height canvas height in pixels
         * @throws IllegalArgumentException when a dimension is negative
         */
        public SceneSize {
            if (width < 0) {
                throw new IllegalArgumentException("width must be >= 0");
            }
            if (height < 0) {
                throw new IllegalArgumentException("height must be >= 0");
            }
        }
    }
}
