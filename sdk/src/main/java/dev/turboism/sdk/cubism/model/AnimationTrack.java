package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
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
     * Renames this track in one host undo step.
     *
     * @throws IllegalArgumentException when {@code name} is null or blank
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void rename(final String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation track renaming is unavailable without exact verified host evidence.");
    }

    /**
     * Sets the first frame occupied by this track in one host undo step.
     *
     * @throws UnsupportedOperationException when track timing writes lack exact verified host evidence
     */
    default void setStartFrame(final int startFrame) {
        throw new UnsupportedOperationException(
                "Animation track start-frame editing is unavailable without exact verified host evidence.");
    }

    /**
     * Sets this track's length in frames in one host undo step.
     *
     * @throws IllegalArgumentException when {@code durationFrames} is not positive
     * @throws UnsupportedOperationException when track timing writes lack exact verified host evidence
     */
    default void setDurationFrames(final int durationFrames) {
        if (durationFrames <= 0) {
            throw new IllegalArgumentException("durationFrames must be positive");
        }
        throw new UnsupportedOperationException(
                "Animation track duration editing is unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether this track contributes to rendered output in one host undo step.
     *
     * @throws UnsupportedOperationException when track flag writes lack exact verified host evidence
     */
    default void setVisible(final boolean visible) {
        throw new UnsupportedOperationException(
                "Animation track visibility editing is unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether this track is muted during playback in one host undo step.
     *
     * @throws UnsupportedOperationException when track flag writes lack exact verified host evidence
     */
    default void setMuted(final boolean muted) {
        throw new UnsupportedOperationException(
                "Animation track mute editing is unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether this track repeats after its duration in one host undo step.
     *
     * @throws UnsupportedOperationException when track flag writes lack exact verified host evidence
     */
    default void setRepeat(final boolean repeat) {
        throw new UnsupportedOperationException(
                "Animation track repeat editing is unavailable without exact verified host evidence.");
    }

    /**
     * Moves this track into the {@link AnimationTrackKind#GROUP} track identified
     * by {@code targetGroupGuid}, or back to the scene root when
     * {@code targetGroupGuid} is {@code null}, in one host undo step.
     *
     * @throws IllegalArgumentException when {@code targetGroupGuid} is non-null and blank
     * @throws UnsupportedOperationException when track hierarchy writes lack exact verified host evidence
     */
    default void moveToGroup(final String targetGroupGuid) {
        if (targetGroupGuid != null && targetGroupGuid.isBlank()) {
            throw new IllegalArgumentException("targetGroupGuid must be null or non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation track hierarchy editing is unavailable without exact verified host evidence.");
    }
}
