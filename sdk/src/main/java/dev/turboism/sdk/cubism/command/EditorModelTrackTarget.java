package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Identifies a target model track inside an active animation scene.
 *
 * <p>At most one of {@link #trackIndex()} or {@link #trackId()} may be specified. When both are
 * empty, the runtime selects the first eligible track in scene order.</p>
 *
 * <p>Eligible tracks depend on the command:</p>
 * <ul>
 *   <li>Motion import/export commands ({@link EditorFileCommand#EXPORT_MOTION},
 *       {@link EditorFileCommand#IMPORT_MOTION}) match all motion-exportable tracks
 *       ({@code LIVE2D_MODEL} and {@code MOC3}) in scene order. In mixed scenes containing both
 *       kinds, {@link #byIndex(int)} indexes into the combined scene-order list of motion-exportable
 *       tracks.</li>
 *   <li>Source-model commands ({@link EditorFileCommand#REPLACE_MODEL},
 *       {@link EditorFileCommand#REPLACE_MODEL_RESOURCE},
 *       {@link EditorParameterizedCommand#CREATE_SCENE_FROM_SOUNDS}) match {@code LIVE2D_MODEL}
 *       tracks only.</li>
 * </ul>
 *
 * @param trackIndex optional zero-based index among eligible model tracks in scene order
 * @param trackId optional non-blank track GUID or track name matching an eligible model track
 */
@CubismEditor
public record EditorModelTrackTarget(OptionalInt trackIndex, Optional<String> trackId) {

    /**
     * Validates track selector bounds and mutual exclusivity.
     *
     * @param trackIndex optional zero-based index among eligible model tracks in scene order
     * @param trackId optional non-blank track GUID or track name matching an eligible model track
     * @throws NullPointerException when {@code trackIndex} or {@code trackId} is {@code null}
     * @throws IllegalArgumentException when both selectors are present, {@code trackIndex} is
     *     negative, or {@code trackId} is blank
     */
    public EditorModelTrackTarget {
        Objects.requireNonNull(trackIndex, "trackIndex");
        Objects.requireNonNull(trackId, "trackId");
        if (trackIndex.isPresent() && trackIndex.getAsInt() < 0) {
            throw new IllegalArgumentException("trackIndex must be >= 0");
        }
        if (trackId.isPresent() && trackId.get().isBlank()) {
            throw new IllegalArgumentException("trackId must not be blank");
        }
        if (trackIndex.isPresent() && trackId.isPresent()) {
            throw new IllegalArgumentException("specify at most one of trackIndex or trackId");
        }
    }

    /**
     * Returns the default selector targeting the first eligible model track in scene order.
     *
     * @return selector matching the first eligible model track
     */
    public static EditorModelTrackTarget first() {
        return new EditorModelTrackTarget(OptionalInt.empty(), Optional.empty());
    }

    /**
     * Returns a selector targeting the eligible model track at zero-based {@code trackIndex} in
     * scene order.
     *
     * @param trackIndex zero-based eligible model track index ({@code >= 0})
     * @return index-based track selector
     */
    public static EditorModelTrackTarget byIndex(final int trackIndex) {
        return new EditorModelTrackTarget(OptionalInt.of(trackIndex), Optional.empty());
    }

    /**
     * Returns a selector targeting the eligible model track matching {@code trackId} (GUID or name).
     *
     * @param trackId non-blank track GUID or track name
     * @return identifier-based track selector
     */
    public static EditorModelTrackTarget byId(final String trackId) {
        return new EditorModelTrackTarget(OptionalInt.empty(), Optional.of(Objects.requireNonNull(trackId, "trackId")));
    }
}
