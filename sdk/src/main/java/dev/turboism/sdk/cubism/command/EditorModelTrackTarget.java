package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Identifies a target Live2D model track inside an active animation scene.
 *
 * <p>At most one of {@link #trackIndex()} or {@link #trackId()} may be specified. When both are
 * empty, the runtime selects the first Live2D model track in scene order.</p>
 *
 * @param trackIndex optional zero-based index among Live2D model tracks in the active scene
 * @param trackId optional non-blank track GUID or track name matching a Live2D model track
 */
@CubismEditor
public record EditorModelTrackTarget(OptionalInt trackIndex, Optional<String> trackId) {

    /**
     * Validates track selector bounds and mutual exclusivity.
     *
     * @param trackIndex optional zero-based index among Live2D model tracks in the active scene
     * @param trackId optional non-blank track GUID or track name matching a Live2D model track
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
     * Returns the default selector targeting the first Live2D model track in scene order.
     *
     * @return selector matching the first Live2D model track
     */
    public static EditorModelTrackTarget first() {
        return new EditorModelTrackTarget(OptionalInt.empty(), Optional.empty());
    }

    /**
     * Returns a selector targeting the Live2D model track at zero-based {@code trackIndex}.
     *
     * @param trackIndex zero-based Live2D model track index ({@code >= 0})
     * @return index-based track selector
     */
    public static EditorModelTrackTarget byIndex(final int trackIndex) {
        return new EditorModelTrackTarget(OptionalInt.of(trackIndex), Optional.empty());
    }

    /**
     * Returns a selector targeting the Live2D model track matching {@code trackId} (GUID or name).
     *
     * @param trackId non-blank track GUID or track name
     * @return identifier-based track selector
     */
    public static EditorModelTrackTarget byId(final String trackId) {
        return new EditorModelTrackTarget(OptionalInt.empty(), Optional.of(Objects.requireNonNull(trackId, "trackId")));
    }
}
