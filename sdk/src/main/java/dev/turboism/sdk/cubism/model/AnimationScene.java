package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Read-only projection of one scene inside an {@link AnimationDocument}. */
@CubismEditor
public interface AnimationScene {

    /** Scene name shown in the scene list. */
    String name();

    /** Host-assigned scene guid string. */
    String guid();

    /** User tag attached to the scene, when set. */
    Optional<String> tag();

    /** Scene markers as frame → label, in marker order. */
    Map<Integer, String> markers();

    /** First timeline frame of the scene. */
    int startFrame();

    /** Scene length in frames. */
    int durationFrames();

    /** Timeline frames per second. */
    double framesPerSecond();

    /** Output frame width in pixels. */
    int width();

    /** Output frame height in pixels. */
    int height();

    /** Whether the scene loops during playback. */
    boolean loopMotion();

    /** Work-area start frame. */
    int workspaceStartFrame();

    /** Work-area end frame. */
    int workspaceEndFrame();

    /** Root-level timeline tracks in display order. */
    List<AnimationTrack> tracks();

    /**
     * Current playhead position in frames, read from the first live scene
     * instance.
     *
     * @throws IllegalStateException when the scene has no live instance
     * @throws UnsupportedOperationException when playback state access lacks
     *         exact verified host evidence
     */
    default int playheadFrame() {
        throw new UnsupportedOperationException(
                "Animation scene playhead access is unavailable without exact verified host evidence.");
    }

    /**
     * Moves the playhead to {@code frame} on every live scene instance and
     * repaints the canvas. Playhead position is view state, not an undoable
     * document edit.
     *
     * @throws UnsupportedOperationException when playback control lacks exact
     *         verified host evidence
     */
    default void seekTo(final int frame) {
        throw new UnsupportedOperationException(
                "Animation scene playback control is unavailable without exact verified host evidence.");
    }

    /**
     * Whether this scene is the animation file's current scene document.
     *
     * @throws UnsupportedOperationException when scene management lacks exact
     *         verified host evidence
     */
    default boolean current() {
        throw new UnsupportedOperationException(
                "Animation scene activation state is unavailable without exact verified host evidence.");
    }

    /**
     * Makes this scene the animation's current scene. Scene activation is
     * view state, not an undoable document edit.
     *
     * @throws UnsupportedOperationException when scene management lacks exact
     *         verified host evidence
     */
    default void activate() {
        throw new UnsupportedOperationException(
                "Animation scene activation is unavailable without exact verified host evidence.");
    }

    /**
     * The curve type the host applies to freshly created parameter keyframes
     * on this scene.
     *
     * @throws UnsupportedOperationException when scene curve defaults lack
     *         exact verified host evidence
     */
    default AnimationCurveType defaultCurveType() {
        throw new UnsupportedOperationException(
                "Animation scene curve defaults are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the curve type the host applies to freshly created parameter
     * keyframes on this scene, in one host undo step.
     *
     * @throws UnsupportedOperationException when scene curve defaults lack
     *         exact verified host evidence
     */
    default void setDefaultCurveType(final AnimationCurveType curveType) {
        java.util.Objects.requireNonNull(curveType, "curveType");
        throw new UnsupportedOperationException(
                "Animation scene curve defaults are unavailable without exact verified host evidence.");
    }

    /**
     * Renames this scene in one host undo step.
     *
     * @throws IllegalArgumentException when the name is blank
     * @throws UnsupportedOperationException when scene writes lack exact
     *         verified host evidence
     */
    default void rename(final String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("scene name must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation scene renaming is unavailable without exact verified host evidence.");
    }

    /**
     * Sets or clears the user tag attached to this scene in one host undo step.
     * Passing {@code null} or a blank string clears the tag.
     *
     * @throws UnsupportedOperationException when scene tag writes lack exact verified host evidence
     */
    default void setTag(final String tag) {
        throw new UnsupportedOperationException(
                "Animation scene tag editing is unavailable without exact verified host evidence.");
    }

    /**
     * Inserts or updates a scene marker at {@code frame} in one host undo step.
     *
     * @throws IllegalArgumentException when {@code label} is null or blank
     * @throws UnsupportedOperationException when scene marker writes lack exact verified host evidence
     */
    default void setMarker(final int frame, final String label) {
        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException("marker label must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation scene marker editing is unavailable without exact verified host evidence.");
    }

    /**
     * Removes the scene marker at {@code frame} in one host undo step.
     *
     * @throws UnsupportedOperationException when scene marker writes lack exact verified host evidence
     */
    default void removeMarker(final int frame) {
        throw new UnsupportedOperationException(
                "Animation scene marker editing is unavailable without exact verified host evidence.");
    }

    /**
     * Removes every marker from this scene in one host undo step.
     *
     * @throws UnsupportedOperationException when scene marker writes lack exact verified host evidence
     */
    default void clearMarkers() {
        throw new UnsupportedOperationException(
                "Animation scene marker editing is unavailable without exact verified host evidence.");
    }

    /**
     * Updates the scene length in frames in one host undo step.
     *
     * @throws IllegalArgumentException when {@code durationFrames} is not positive
     * @throws UnsupportedOperationException when scene timing writes lack exact verified host evidence
     */
    default void setDurationFrames(final int durationFrames) {
        if (durationFrames <= 0) {
            throw new IllegalArgumentException("durationFrames must be positive");
        }
        throw new UnsupportedOperationException(
                "Animation scene duration editing is unavailable without exact verified host evidence.");
    }

    /**
     * Updates the scene frame rate in frames per second in one host undo step.
     *
     * @throws IllegalArgumentException when {@code framesPerSecond} is not finite or not positive
     * @throws UnsupportedOperationException when scene frame-rate writes lack exact verified host evidence
     */
    default void setFramesPerSecond(final double framesPerSecond) {
        if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0) {
            throw new IllegalArgumentException("framesPerSecond must be finite and positive");
        }
        throw new UnsupportedOperationException(
                "Animation scene frame-rate editing is unavailable without exact verified host evidence.");
    }

    /**
     * Updates the scene output canvas dimensions in pixels in one host undo step.
     *
     * @throws IllegalArgumentException when {@code width} or {@code height} is not positive
     * @throws UnsupportedOperationException when scene canvas writes lack exact verified host evidence
     */
    default void setCanvasSize(final int width, final int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("canvas width and height must be positive");
        }
        throw new UnsupportedOperationException(
                "Animation scene canvas editing is unavailable without exact verified host evidence.");
    }

    /**
     * Updates whether this scene loops during playback in one host undo step.
     *
     * @throws UnsupportedOperationException when scene loop writes lack exact verified host evidence
     */
    default void setLoopMotion(final boolean loopMotion) {
        throw new UnsupportedOperationException(
                "Animation scene loop editing is unavailable without exact verified host evidence.");
    }

    /**
     * Updates the scene work-area frame range {@code [startFrame, endFrame]} in one host undo step.
     *
     * @throws IllegalArgumentException when {@code startFrame > endFrame}
     * @throws UnsupportedOperationException when scene workspace-range writes lack exact verified host evidence
     */
    default void setWorkspaceRange(final int startFrame, final int endFrame) {
        if (startFrame > endFrame) {
            throw new IllegalArgumentException("workspace startFrame must be <= endFrame");
        }
        throw new UnsupportedOperationException(
                "Animation scene workspace-range editing is unavailable without exact verified host evidence.");
    }

    /**
     * Creates a new root-level track of {@code kind} named {@code name} on this
     * scene in one host undo step.
     *
     * @throws IllegalArgumentException when {@code name} is null or blank
     * @throws NullPointerException when {@code kind} is null
     * @throws UnsupportedOperationException when track creation lacks exact verified host evidence
     */
    default AnimationTrack createTrack(final String name, final AnimationTrackKind kind) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        java.util.Objects.requireNonNull(kind, "kind");
        throw new UnsupportedOperationException(
                "Animation track creation is unavailable without exact verified host evidence.");
    }

    /**
     * Removes the track identified by {@code trackGuid} from this scene in one
     * host undo step.
     *
     * @throws IllegalArgumentException when {@code trackGuid} is null or blank
     * @throws UnsupportedOperationException when track removal lacks exact verified host evidence
     */
    default void removeTrack(final String trackGuid) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation track removal is unavailable without exact verified host evidence.");
    }
}
