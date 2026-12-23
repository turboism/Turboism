package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** One track on an {@link AnimationScene} timeline. */
@CubismEditor
public interface AnimationTrack {

    /** Host-assigned track guid string. */
    String guid();

    /** Track name shown on the timeline. */
    String name();

    /** The track's timeline role (for example Live2D model, scene reference, or group). */
    AnimationTrackKind kind();

    /** First frame occupied by this track, in scene frames. */
    int startFrame();

    /** Track length in frames. */
    int durationFrames();

    /** Frame positions where this track's placement has explicit keys. */
    List<Integer> keyframeFrames();

    /** Whether the track contributes to the rendered output. */
    boolean visible();

    /** Whether the host allows editing this track. */
    boolean editable();

    /** Whether the track is muted; a muted track does not contribute to scene playback. */
    boolean muted();

    /** Whether the track's content repeats after its duration. */
    boolean repeat();

    /**
     * Child tracks in display order. Non-{@link AnimationTrackKind#GROUP}
     * tracks return an empty list.
     */
    List<AnimationTrack> children();

    /** Animated attributes contributed by this track's effects. */
    List<AnimationAttribute> attributes();

    /** Guid of the linked model source, for {@link AnimationTrackKind#LIVE2D_MODEL}. */
    Optional<String> linkedModelGuid();

    /** Guid of the referenced scene, for {@link AnimationTrackKind#SCENE}. */
    Optional<String> linkedSceneGuid();

    /**
     * Motion user-data events keyed by frame on this track (distinct from scene timeline markers).
     *
     * @return frame-to-event-value map for this track
     */
    default Map<Integer, String> userDataEvents() {
        return Map.of();
    }

    /**
     * Sets the track's display name in one host undo step.
     *
     * @param name non-blank track name
     * @throws IllegalArgumentException when {@code name} is null or blank
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void setName(final String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation track writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the track's start frame in one host undo step.
     *
     * @param startFrame first timeline frame occupied by this track
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void setStartFrame(final int startFrame) {
        throw new UnsupportedOperationException(
                "Animation track writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the track's duration in frames in one host undo step.
     *
     * @param durationFrames positive track length in frames
     * @throws IllegalArgumentException when {@code durationFrames} is not positive
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void setDurationFrames(final int durationFrames) {
        if (durationFrames <= 0) {
            throw new IllegalArgumentException("durationFrames must be > 0");
        }
        throw new UnsupportedOperationException(
                "Animation track writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether the track is visible in one host undo step.
     *
     * @param visible {@code true} to make the track visible
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void setVisible(final boolean visible) {
        throw new UnsupportedOperationException(
                "Animation track writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether the track is editable in one host undo step.
     *
     * @param editable {@code true} to unlock the track for editing
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void setEditable(final boolean editable) {
        throw new UnsupportedOperationException(
                "Animation track writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether the track is muted in one host undo step.
     *
     * @param muted {@code true} to mute the track
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void setMuted(final boolean muted) {
        throw new UnsupportedOperationException(
                "Animation track writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether the track repeats after its duration in one host undo step.
     *
     * @param repeat {@code true} to enable repeat playback
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void setRepeat(final boolean repeat) {
        throw new UnsupportedOperationException(
                "Animation track writes are unavailable without exact verified host evidence.");
    }

    /**
     * Adds a new child group track named {@code name} under this group track in one host undo step.
     *
     * @param name non-blank child group track name
     * @return the newly created child group track projection
     * @throws IllegalArgumentException when {@code name} is null or blank
     * @throws IllegalStateException when this track is not a {@link AnimationTrackKind#GROUP}
     * @throws UnsupportedOperationException when track hierarchy writes lack exact verified host evidence
     */
    default AnimationTrack addChildGroup(final String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation track hierarchy writes are unavailable without exact verified host evidence.");
    }

    /**
     * Moves the child track identified by {@code childTrackGuid} to {@code targetIndex} under this
     * group track in one host undo step.
     *
     * @param childTrackGuid non-blank guid of the child track to move
     * @param targetIndex zero-based destination index among children
     * @throws IllegalArgumentException when {@code childTrackGuid} is null/blank or {@code targetIndex} is negative
     * @throws IllegalStateException when this track is not a {@link AnimationTrackKind#GROUP}
     * @throws UnsupportedOperationException when track hierarchy writes lack exact verified host evidence
     */
    default void moveChild(final String childTrackGuid, final int targetIndex) {
        if (childTrackGuid == null || childTrackGuid.isBlank()) {
            throw new IllegalArgumentException("childTrackGuid must be non-blank");
        }
        if (targetIndex < 0) {
            throw new IllegalArgumentException("targetIndex must be >= 0");
        }
        throw new UnsupportedOperationException(
                "Animation track hierarchy writes are unavailable without exact verified host evidence.");
    }

    /**
     * Removes the child track identified by {@code childTrackGuid} from this group track in one
     * host undo step.
     *
     * @param childTrackGuid non-blank guid of the child track to remove
     * @throws IllegalArgumentException when {@code childTrackGuid} is null or blank
     * @throws IllegalStateException when this track is not a {@link AnimationTrackKind#GROUP}
     * @throws UnsupportedOperationException when track hierarchy writes lack exact verified host evidence
     */
    default void removeChild(final String childTrackGuid) {
        if (childTrackGuid == null || childTrackGuid.isBlank()) {
            throw new IllegalArgumentException("childTrackGuid must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation track hierarchy writes are unavailable without exact verified host evidence.");
    }
}
