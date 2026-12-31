package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Read-only projection of one scene inside an {@link AnimationDocument}. */
@CubismEditor
public interface AnimationScene {

    /**
     * Scene name shown in the scene list.
     *
     * @return the name
     */
    String name();

    /**
     * Host-assigned scene guid string.
     *
     * @return the guid
     */
    String guid();

    /**
     * User tag attached to the scene, when set.
     *
     * @return an optional tag
     */
    Optional<String> tag();

    /**
     * Scene markers as frame → label, in marker order.
     *
     * @return the markers
     */
    Map<Integer, String> markers();

    /**
     * First timeline frame of the scene.
     *
     * @return the start frame
     */
    int startFrame();

    /**
     * Scene length in frames.
     *
     * @return the duration frames
     */
    int durationFrames();

    /**
     * Timeline frames per second.
     *
     * @return the frames per second
     */
    double framesPerSecond();

    /**
     * Output frame width in pixels.
     *
     * @return the width
     */
    int width();

    /**
     * Output frame height in pixels.
     *
     * @return the height
     */
    int height();

    /**
     * Whether the scene loops during playback.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean loopMotion();

    /**
     * Work-area start frame.
     *
     * @return the workspace start frame
     */
    int workspaceStartFrame();

    /**
     * Work-area end frame.
     *
     * @return the workspace end frame
     */
    int workspaceEndFrame();

    /**
     * Root-level timeline tracks in display order.
     *
     * @return the tracks
     */
    List<AnimationTrack> tracks();

    /**
     * Current playhead position in frames, read from the first live scene
     * instance.
     *
     * @throws IllegalStateException when the scene has no live instance
     * @throws UnsupportedOperationException when playback state access lacks
     *         exact verified host evidence
     * @return the playhead frame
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
     * @param frame the frame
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
     * @return {@code true} if the operation succeeded, otherwise {@code false}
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
     * @return the default curve type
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
     * @param curveType the curve type
     */
    default void setDefaultCurveType(final AnimationCurveType curveType) {
        java.util.Objects.requireNonNull(curveType, "curveType");
        throw new UnsupportedOperationException(
                "Animation scene curve defaults are unavailable without exact verified host evidence.");
    }

    /**
     * The curve type the host applies to freshly created part opacity keyframes
     * on this scene.
     *
     * @return the default part curve type
     * @throws UnsupportedOperationException when scene part curve defaults lack
     *         exact verified host evidence
     */
    default AnimationCurveType defaultPartCurveType() {
        throw new UnsupportedOperationException(
                "Animation scene part curve defaults are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the curve type the host applies to freshly created part opacity
     * keyframes on this scene, in one host undo step.
     *
     * @param curveType non-null default part curve type
     * @throws NullPointerException when {@code curveType} is {@code null}
     * @throws UnsupportedOperationException when scene part curve defaults lack
     *         exact verified host evidence
     */
    default void setDefaultPartCurveType(final AnimationCurveType curveType) {
        java.util.Objects.requireNonNull(curveType, "curveType");
        throw new UnsupportedOperationException(
                "Animation scene part curve defaults are unavailable without exact verified host evidence.");
    }

    /**
     * Whether timeline markers on this scene are locked against accidental edits.
     *
     * @return {@code true} if scene markers are locked
     * @throws UnsupportedOperationException when scene marker lock controls lack
     *         exact verified host evidence
     */
    default boolean lockMarker() {
        throw new UnsupportedOperationException(
                "Animation scene marker lock controls are unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether timeline markers on this scene are locked in one host undo step.
     *
     * @param lockMarker {@code true} to lock scene markers
     * @throws UnsupportedOperationException when scene marker lock controls lack
     *         exact verified host evidence
     */
    default void setLockMarker(final boolean lockMarker) {
        throw new UnsupportedOperationException(
                "Animation scene marker lock controls are unavailable without exact verified host evidence.");
    }

    /**
     * Whether frame freeze mode is active on this scene.
     *
     * @return {@code true} if freeze mode is enabled
     * @throws UnsupportedOperationException when scene freeze controls lack
     *         exact verified host evidence
     */
    default boolean freezeMode() {
        throw new UnsupportedOperationException(
                "Animation scene freeze controls are unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether frame freeze mode is active on this scene in one host undo step.
     *
     * @param freezeMode {@code true} to enable freeze mode
     * @throws UnsupportedOperationException when scene freeze controls lack
     *         exact verified host evidence
     */
    default void setFreezeMode(final boolean freezeMode) {
        throw new UnsupportedOperationException(
                "Animation scene freeze controls are unavailable without exact verified host evidence.");
    }

    /**
     * Frame index held when freeze mode is active on this scene.
     *
     * @return the freeze frame position
     * @throws UnsupportedOperationException when scene freeze controls lack
     *         exact verified host evidence
     */
    default int freezePos() {
        throw new UnsupportedOperationException(
                "Animation scene freeze controls are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the frame index held when freeze mode is active on this scene in one host undo step.
     *
     * @param freezePos freeze frame position
     * @throws UnsupportedOperationException when scene freeze controls lack
     *         exact verified host evidence
     */
    default void setFreezePos(final int freezePos) {
        throw new UnsupportedOperationException(
                "Animation scene freeze controls are unavailable without exact verified host evidence.");
    }

    /**
     * Whether the scene's canvas aspect ratio is locked when resizing width or height.
     *
     * @return {@code true} if canvas aspect ratio is locked
     * @throws UnsupportedOperationException when scene aspect lock controls lack
     *         exact verified host evidence
     */
    default boolean fixAspect() {
        throw new UnsupportedOperationException(
                "Animation scene aspect lock controls are unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether the scene's canvas aspect ratio is locked in one host undo step.
     *
     * @param fixAspect {@code true} to lock canvas aspect ratio
     * @throws UnsupportedOperationException when scene aspect lock controls lack
     *         exact verified host evidence
     */
    default void setFixAspect(final boolean fixAspect) {
        throw new UnsupportedOperationException(
                "Animation scene aspect lock controls are unavailable without exact verified host evidence.");
    }

    /**
     * Whether this scene is included when exporting motion files ({@code .motion3.json}).
     *
     * @return {@code true} if motion export is enabled for this scene
     * @throws UnsupportedOperationException when scene export controls lack
     *         exact verified host evidence
     */
    default boolean exportMotionFile() {
        throw new UnsupportedOperationException(
                "Animation scene motion export controls are unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether this scene is included when exporting motion files in one host undo step.
     *
     * @param exportMotionFile {@code true} to enable motion file export for this scene
     * @throws UnsupportedOperationException when scene export controls lack
     *         exact verified host evidence
     */
    default void setExportMotionFile(final boolean exportMotionFile) {
        throw new UnsupportedOperationException(
                "Animation scene motion export controls are unavailable without exact verified host evidence.");
    }

    /**
     * Whether loop-motion edit assist is enabled on this scene (Cubism Editor 5.2.00+).
     *
     * @return {@code true} if loop-motion edit assist is enabled
     * @throws UnsupportedOperationException when the host version or capability contract does not
     *         support loop-motion edit assist
     */
    @CubismEditor(from = "5.2.00")
    default boolean loopMotionEditAssist() {
        throw new UnsupportedOperationException(
                "Animation scene loop motion edit assist requires Cubism Editor 5.2.00 or later.");
    }

    /**
     * Sets whether loop-motion edit assist is enabled on this scene in one host undo step
     * (Cubism Editor 5.2.00+).
     *
     * @param loopMotionEditAssist {@code true} to enable loop-motion edit assist
     * @throws UnsupportedOperationException when the host version or capability contract does not
     *         support loop-motion edit assist
     */
    @CubismEditor(from = "5.2.00")
    default void setLoopMotionEditAssist(final boolean loopMotionEditAssist) {
        throw new UnsupportedOperationException(
                "Animation scene loop motion edit assist requires Cubism Editor 5.2.00 or later.");
    }

    /**
     * Default fade-in duration in milliseconds configured on this scene.
     *
     * @return non-negative fade-in duration in milliseconds
     * @throws UnsupportedOperationException when scene fade metadata lacks exact verified host evidence
     */
    default int fadeInMillis() {
        throw new UnsupportedOperationException(
                "Animation scene fade-in duration access is unavailable without exact verified host evidence.");
    }

    /**
     * Sets the default fade-in duration in milliseconds on this scene in one host undo step.
     *
     * @param fadeInMillis non-negative fade-in duration in milliseconds
     * @throws IllegalArgumentException when {@code fadeInMillis < 0}
     * @throws UnsupportedOperationException when scene fade metadata writes lack exact verified host evidence
     */
    default void setFadeInMillis(final int fadeInMillis) {
        if (fadeInMillis < 0) {
            throw new IllegalArgumentException("fadeInMillis must be >= 0");
        }
        throw new UnsupportedOperationException(
                "Animation scene fade-in duration writes are unavailable without exact verified host evidence.");
    }

    /**
     * Default fade-out duration in milliseconds configured on this scene.
     *
     * @return non-negative fade-out duration in milliseconds
     * @throws UnsupportedOperationException when scene fade metadata lacks exact verified host evidence
     */
    default int fadeOutMillis() {
        throw new UnsupportedOperationException(
                "Animation scene fade-out duration access is unavailable without exact verified host evidence.");
    }

    /**
     * Sets the default fade-out duration in milliseconds on this scene in one host undo step.
     *
     * @param fadeOutMillis non-negative fade-out duration in milliseconds
     * @throws IllegalArgumentException when {@code fadeOutMillis < 0}
     * @throws UnsupportedOperationException when scene fade metadata writes lack exact verified host evidence
     */
    default void setFadeOutMillis(final int fadeOutMillis) {
        if (fadeOutMillis < 0) {
            throw new IllegalArgumentException("fadeOutMillis must be >= 0");
        }
        throw new UnsupportedOperationException(
                "Animation scene fade-out duration writes are unavailable without exact verified host evidence.");
    }

    /**
     * Whether Bezier handles on this scene are restricted to each segment's time interval.
     *
     * @return {@code true} if Bezier handles are restricted
     * @throws UnsupportedOperationException when scene Bezier restriction controls lack exact verified host evidence
     */
    default boolean bezierRestricted() {
        throw new UnsupportedOperationException(
                "Animation scene Bezier restriction access is unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether Bezier handles on this scene are restricted in one host undo step.
     *
     * @param bezierRestricted {@code true} to restrict Bezier handles
     * @throws UnsupportedOperationException when scene Bezier restriction controls lack exact verified host evidence
     */
    default void setBezierRestricted(final boolean bezierRestricted) {
        throw new UnsupportedOperationException(
                "Animation scene Bezier restriction writes are unavailable without exact verified host evidence.");
    }

    /**
     * Canvas background color configured on this scene.
     *
     * @return immutable RGBA background color
     * @throws UnsupportedOperationException when scene background color access lacks exact verified host evidence
     */
    default Color background() {
        throw new UnsupportedOperationException(
                "Animation scene background color access is unavailable without exact verified host evidence.");
    }

    /**
     * Sets the canvas background color on this scene in one host undo step.
     *
     * @param background non-null RGBA color with channels in {@code [0.0, 1.0]}
     * @throws NullPointerException when {@code background} is {@code null}
     * @throws IllegalArgumentException when any RGBA channel is outside {@code [0.0, 1.0]}
     * @throws UnsupportedOperationException when scene background color writes lack exact verified host evidence
     */
    default void setBackground(final Color background) {
        java.util.Objects.requireNonNull(background, "background");
        if (background.red() < 0.0f
                || background.red() > 1.0f
                || background.green() < 0.0f
                || background.green() > 1.0f
                || background.blue() < 0.0f
                || background.blue() > 1.0f
                || background.alpha() < 0.0f
                || background.alpha() > 1.0f) {
            throw new IllegalArgumentException("background color channels must be in [0.0, 1.0]");
        }
        throw new UnsupportedOperationException(
                "Animation scene background color writes are unavailable without exact verified host evidence.");
    }

    /**
     * Frame index base ({@code 0}-based or {@code 1}-based) configured on this scene.
     *
     * @return the frame index type
     * @throws UnsupportedOperationException when scene frame index type access lacks exact verified host evidence
     */
    default AnimationFrameIndexType frameIndexType() {
        throw new UnsupportedOperationException(
                "Animation scene frame index type access is unavailable without exact verified host evidence.");
    }

    /**
     * Sets the frame index base on this scene in one host undo step.
     *
     * @param frameIndexType non-null frame index type
     * @throws NullPointerException when {@code frameIndexType} is {@code null}
     * @throws UnsupportedOperationException when scene frame index type writes lack exact verified host evidence
     */
    default void setFrameIndexType(final AnimationFrameIndexType frameIndexType) {
        java.util.Objects.requireNonNull(frameIndexType, "frameIndexType");
        throw new UnsupportedOperationException(
                "Animation scene frame index type writes are unavailable without exact verified host evidence.");
    }

    /**
     * Target export environment configured on this scene.
     *
     * @return the scene target version
     * @throws UnsupportedOperationException when scene target version access lacks exact verified host evidence
     */
    default AnimationTargetVersion targetVersion() {
        throw new UnsupportedOperationException(
                "Animation scene target version access is unavailable without exact verified host evidence.");
    }

    /**
     * Sets the target export environment on this scene in one host undo step.
     *
     * @param targetVersion non-null animation target version
     * @throws NullPointerException when {@code targetVersion} is {@code null}
     * @throws UnsupportedOperationException when scene target version writes lack exact verified host evidence
     */
    default void setTargetVersion(final AnimationTargetVersion targetVersion) {
        java.util.Objects.requireNonNull(targetVersion, "targetVersion");
        throw new UnsupportedOperationException(
                "Animation scene target version writes are unavailable without exact verified host evidence.");
    }

    /**
     * Whether scene duration is locked against automatic changes (Cubism Editor 5.3.00+).
     *
     * @return {@code true} if duration lock is enabled
     * @throws UnsupportedOperationException when the host version or capability contract does not
     *         support duration lock
     */
    @CubismEditor(from = "5.3.00")
    default boolean durationLock() {
        throw new UnsupportedOperationException(
                "Animation scene duration lock requires Cubism Editor 5.3.00 or later.");
    }

    /**
     * Sets whether scene duration is locked in one host undo step (Cubism Editor 5.3.00+).
     *
     * @param durationLock {@code true} to lock scene duration
     * @throws UnsupportedOperationException when the host version or capability contract does not
     *         support duration lock
     */
    @CubismEditor(from = "5.3.00")
    default void setDurationLock(final boolean durationLock) {
        throw new UnsupportedOperationException(
                "Animation scene duration lock requires Cubism Editor 5.3.00 or later.");
    }

    /**
     * Renames this scene in one host undo step.
     *
     * @throws IllegalArgumentException when the name is blank
     * @throws UnsupportedOperationException when scene writes lack exact
     *         verified host evidence
     * @param name the name
     */
    default void rename(final String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("scene name must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation scene renaming is unavailable without exact verified host evidence.");
    }

    /**
     * Sets the scene's start frame in one host undo step.
     *
     * @param startFrame first timeline frame of the scene
     * @throws UnsupportedOperationException when scene timing writes lack exact verified host evidence
     */
    default void setStartFrame(final int startFrame) {
        throw new UnsupportedOperationException(
                "Animation scene timing writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the scene's duration in frames in one host undo step.
     *
     * @param durationFrames positive scene length in frames
     * @throws IllegalArgumentException when {@code durationFrames} is not positive
     * @throws UnsupportedOperationException when scene timing writes lack exact verified host evidence
     */
    default void setDurationFrames(final int durationFrames) {
        if (durationFrames <= 0) {
            throw new IllegalArgumentException("durationFrames must be > 0");
        }
        throw new UnsupportedOperationException(
                "Animation scene timing writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the scene's frames-per-second rate in one host undo step.
     *
     * @param framesPerSecond finite positive timeline frame rate
     * @throws IllegalArgumentException when {@code framesPerSecond} is not finite and positive
     * @throws UnsupportedOperationException when scene timing writes lack exact verified host evidence
     */
    default void setFramesPerSecond(final double framesPerSecond) {
        if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0) {
            throw new IllegalArgumentException("framesPerSecond must be finite and > 0");
        }
        throw new UnsupportedOperationException(
                "Animation scene timing writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the scene's output canvas width in pixels in one host undo step.
     *
     * @param width positive canvas width in pixels
     * @throws IllegalArgumentException when {@code width} is not positive
     * @throws UnsupportedOperationException when scene canvas writes lack exact verified host evidence
     */
    default void setWidth(final int width) {
        if (width <= 0) {
            throw new IllegalArgumentException("width must be > 0");
        }
        throw new UnsupportedOperationException(
                "Animation scene canvas writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the scene's output canvas height in pixels in one host undo step.
     *
     * @param height positive canvas height in pixels
     * @throws IllegalArgumentException when {@code height} is not positive
     * @throws UnsupportedOperationException when scene canvas writes lack exact verified host evidence
     */
    default void setHeight(final int height) {
        if (height <= 0) {
            throw new IllegalArgumentException("height must be > 0");
        }
        throw new UnsupportedOperationException(
                "Animation scene canvas writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether the scene loops during playback in one host undo step.
     *
     * @param loopMotion {@code true} to enable looping playback
     * @throws UnsupportedOperationException when scene looping writes lack exact verified host evidence
     */
    default void setLoopMotion(final boolean loopMotion) {
        throw new UnsupportedOperationException(
                "Animation scene looping writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the scene's work-area frame range in one host undo step.
     *
     * @param startFrame inclusive work-area start frame
     * @param endFrame inclusive work-area end frame ({@code >= startFrame})
     * @throws IllegalArgumentException when {@code startFrame > endFrame}
     * @throws UnsupportedOperationException when scene work-area writes lack exact verified host evidence
     */
    default void setWorkspaceRange(final int startFrame, final int endFrame) {
        if (startFrame > endFrame) {
            throw new IllegalArgumentException("startFrame must be <= endFrame");
        }
        throw new UnsupportedOperationException(
                "Animation scene work-area writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets or clears (when {@code null} or blank) the scene's user tag in one host undo step.
     *
     * @param tag tag string, or {@code null}/blank to clear
     * @throws UnsupportedOperationException when scene tag writes lack exact verified host evidence
     */
    default void setTag(final String tag) {
        throw new UnsupportedOperationException(
                "Animation scene tag writes are unavailable without exact verified host evidence.");
    }

    /**
     * Sets or replaces the marker label at {@code frame} in one host undo step.
     *
     * @param frame frame index for the marker
     * @param label non-blank marker label
     * @throws IllegalArgumentException when {@code label} is null or blank
     * @throws UnsupportedOperationException when scene marker writes lack exact verified host evidence
     */
    default void setMarker(final int frame, final String label) {
        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException("marker label must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation scene marker writes are unavailable without exact verified host evidence.");
    }

    /**
     * Removes the marker at {@code frame}, if present, in one host undo step.
     *
     * @param frame frame index of the marker to remove
     * @throws UnsupportedOperationException when scene marker writes lack exact verified host evidence
     */
    default void removeMarker(final int frame) {
        throw new UnsupportedOperationException(
                "Animation scene marker writes are unavailable without exact verified host evidence.");
    }

    /**
     * Adds a new root-level group track named {@code name} in one host undo step and returns its projection.
     *
     * @param name non-blank group track name
     * @return the newly created group track projection
     * @throws IllegalArgumentException when {@code name} is null or blank
     * @throws UnsupportedOperationException when scene track management lacks exact verified host evidence
     */
    default AnimationTrack addGroupTrack(final String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation scene track management is unavailable without exact verified host evidence.");
    }

    /**
     * Adds a new root-level track of {@code kind} named {@code name} in one host undo step and returns its projection.
     *
     * <p>Supported kinds are {@link AnimationTrackKind#GROUP}, {@link AnimationTrackKind#LIVE2D_MODEL},
     * {@link AnimationTrackKind#SOUND}, {@link AnimationTrackKind#SCENE}, {@link AnimationTrackKind#IMAGE},
     * {@link AnimationTrackKind#GUIDE_IMAGE}, {@link AnimationTrackKind#TEXT}, and
     * {@link AnimationTrackKind#MOC3}.</p>
     *
     * @param kind track kind to create (must not be {@code null} or {@link AnimationTrackKind#OTHER})
     * @param name non-blank track name
     * @return the newly created track projection
     * @throws IllegalArgumentException when {@code kind} is {@code null} or {@link AnimationTrackKind#OTHER}, or {@code name} is null or blank
     * @throws UnsupportedOperationException when scene track management lacks exact verified host evidence
     */
    default AnimationTrack addTrack(final AnimationTrackKind kind, final String name) {
        if (kind == null || kind == AnimationTrackKind.OTHER) {
            throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        if (kind == AnimationTrackKind.GROUP) {
            return addGroupTrack(name);
        }
        throw new UnsupportedOperationException(
                "Animation scene track management is unavailable without exact verified host evidence.");
    }

    /**
     * Adds a new root-level track of {@code kind} named {@code name} and binds {@code assetBinding}
     * to it inside a single host undo step.
     *
     * @param kind track kind to create (must not be {@code null} or {@link AnimationTrackKind#OTHER})
     * @param name non-blank track name
     * @param assetBinding typed asset binding compatible with {@code kind}
     * @return the newly created and bound track projection
     * @throws IllegalArgumentException when arguments are invalid or incompatible with {@code kind}
     * @throws UnsupportedOperationException when track asset binding lacks exact verified host evidence
     */
    default AnimationTrack addTrack(
            final AnimationTrackKind kind, final String name, final AnimationTrackAssetBinding assetBinding) {
        if (kind == null || kind == AnimationTrackKind.OTHER) {
            throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        java.util.Objects.requireNonNull(assetBinding, "assetBinding");
        throw new UnsupportedOperationException(
                "Animation track asset binding is unavailable without exact verified host evidence.");
    }

    /**
     * Removes the track identified by {@code trackGuid} from this scene in one host undo step.
     *
     * @param trackGuid non-blank guid of the track to remove
     * @throws IllegalArgumentException when {@code trackGuid} is null or blank
     * @throws UnsupportedOperationException when scene track management lacks exact verified host evidence
     */
    default void removeTrack(final String trackGuid) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation scene track management is unavailable without exact verified host evidence.");
    }

    /**
     * Reorders the root-level track identified by {@code trackGuid} to {@code targetIndex} in one
     * host undo step.
     *
     * @param trackGuid non-blank guid of the track to move
     * @param targetIndex zero-based destination index in root track order
     * @throws IllegalArgumentException when {@code trackGuid} is null/blank or {@code targetIndex} is negative
     * @throws UnsupportedOperationException when scene track management lacks exact verified host evidence
     */
    default void reorderTrack(final String trackGuid, final int targetIndex) {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank");
        }
        if (targetIndex < 0) {
            throw new IllegalArgumentException("targetIndex must be >= 0");
        }
        throw new UnsupportedOperationException(
                "Animation scene track management is unavailable without exact verified host evidence.");
    }

    /**
     * Captures a reusable {@link AnimationTemplate} backed by Cubism's {@code AnimationTemplateData}
     * over the inclusive frame range {@code [startFrame, endFrame]}.
     *
     * @param trackGuid optional track guid to scope capture to one track subtree, or {@code null} for all tracks in this scene
     * @param startFrame inclusive start frame of the template range
     * @param endFrame inclusive end frame of the template range ({@code >= startFrame})
     * @return captured animation template payload
     * @throws IllegalArgumentException when {@code startFrame > endFrame} or {@code trackGuid} is blank
     * @throws UnsupportedOperationException when animation template reads lack exact verified host evidence
     */
    default AnimationTemplate captureTemplate(final String trackGuid, final int startFrame, final int endFrame) {
        if (trackGuid != null && trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank when provided");
        }
        if (startFrame > endFrame) {
            throw new IllegalArgumentException("startFrame must be <= endFrame");
        }
        throw new UnsupportedOperationException(
                "Animation scene template capture is unavailable without exact verified host evidence.");
    }

    /**
     * Applies an {@link AnimationTemplate} backed by Cubism's {@code AnimationTemplateData} onto
     * matching attributes in this scene (or one track subtree) starting at {@code targetStartFrame}
     * inside a single native undo step.
     *
     * @param template non-null animation template to apply
     * @param targetTrackGuid optional track guid to scope application to one track subtree, or {@code null} for all tracks in this scene
     * @param targetStartFrame timeline frame where {@code template.startFrame()} lands
     * @param replaceExisting when {@code true}, clears existing keyframes on matched attributes before writing template keys
     * @return summary of matched attributes, written keyframes, and unmatched attribute ids
     * @throws NullPointerException when {@code template} is {@code null}
     * @throws IllegalArgumentException when {@code targetTrackGuid} is blank
     * @throws UnsupportedOperationException when animation template writes lack exact verified host evidence
     */
    default AnimationTemplateApplyResult applyTemplate(
            final AnimationTemplate template,
            final String targetTrackGuid,
            final int targetStartFrame,
            final boolean replaceExisting) {
        java.util.Objects.requireNonNull(template, "template");
        if (targetTrackGuid != null && targetTrackGuid.isBlank()) {
            throw new IllegalArgumentException("targetTrackGuid must be non-blank when provided");
        }
        throw new UnsupportedOperationException(
                "Animation scene template application is unavailable without exact verified host evidence.");
    }

    /**
     * Maximum number of batch operations (and materialized frame-step keyframes) allowed in a
     * single {@link #applyKeyframeBatch(List)} call.
     */
    int MAX_KEYFRAME_BATCH_OPERATIONS = 4096;

    /**
     * Applies up to {@value #MAX_KEYFRAME_BATCH_OPERATIONS} keyframe, curve-type, Bezier handle,
     * easing preset, handle-tidying, and frame-step operations across any tracks and attributes in
     * this scene inside a single atomic native Undo transaction.
     *
     * <p>All target attributes, kinds, editability flags, frame references, and operation budgets
     * are validated before opening the native edit mode so invalid requests fail fast without
     * polluting the Undo stack. Any runtime or postcondition failure rolls back the entire batch.</p>
     *
     * @param operations ordered list of batch operations (size {@code 0..4096}, no {@code null} elements)
     * @return summary of applied operations, affected attributes, and materialized keyframes
     * @throws NullPointerException when {@code operations} or any element is {@code null}
     * @throws IllegalArgumentException when {@code operations.size() > MAX_KEYFRAME_BATCH_OPERATIONS}
     *         or any operation fails preflight validation
     * @throws UnsupportedOperationException when timeline batch writes lack exact verified host evidence
     */
    default AnimationKeyframeBatchResult applyKeyframeBatch(final List<AnimationKeyframeBatchOperation> operations) {
        java.util.Objects.requireNonNull(operations, "operations");
        if (operations.size() > MAX_KEYFRAME_BATCH_OPERATIONS) {
            throw new IllegalArgumentException("batch operation count (" + operations.size() + ") exceeds maximum of "
                    + MAX_KEYFRAME_BATCH_OPERATIONS);
        }
        for (final AnimationKeyframeBatchOperation operation : operations) {
            java.util.Objects.requireNonNull(operation, "operation");
        }
        throw new UnsupportedOperationException(
                "Animation scene keyframe batch writing is unavailable without exact verified host evidence.");
    }

    /**
     * Computes a side-effect-free selection retiming plan against this scene.
     * @param request non-null selection retime request
     * @return deterministic retime plan including any preflight validation issues
     * @throws NullPointerException when {@code request} is {@code null}
     */
    default AnimationSelectionRetimePlan planSelectionRetime(final AnimationSelectionRetimeRequest request) {
        return AnimationScenePlanSupport.planSelectionRetime(this, request);
    }

    /**
     * Atomically retimes an explicit multi-track selection around {@code request.fixedEnd()} in one Undo transaction.
     * @param request non-null selection retime request
     * @return summary of affected attributes, moved keyframes, markers, and user-data events
     * @throws NullPointerException when {@code request} is {@code null}
     * @throws AnimationTimelineEditException when preflight validation fails
     * @throws UnsupportedOperationException when timeline writes lack exact verified host evidence
     */
    default AnimationSelectionRetimeResult retimeSelection(final AnimationSelectionRetimeRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException(
                "Animation scene selection retiming is unavailable without exact verified host evidence.");
    }

    /**
     * Computes a side-effect-free offset paste plan for keyframes with Bezier segments or easing presets.
     * @param request non-null Bezier key paste request
     * @return deterministic paste plan including auto-creation flags, unmatched parameters, and any issues
     * @throws NullPointerException when {@code request} is {@code null}
     */
    default AnimationBezierKeyPastePlan planBezierKeyPaste(final AnimationBezierKeyPasteRequest request) {
        return AnimationScenePlanSupport.planBezierKeyPaste(this, request);
    }

    /**
     * Atomically pastes keyframes with Bezier segments or easing metadata at {@code request.offsetFrame()} in one Undo transaction.
     * @param request non-null Bezier key paste request
     * @return summary of affected attributes, written keyframes, created/activated attributes, and unmatched parameters
     * @throws NullPointerException when {@code request} is {@code null}
     * @throws AnimationTimelineEditException when preflight validation fails
     * @throws UnsupportedOperationException when timeline writes lack exact verified host evidence
     */
    default AnimationBezierKeyPasteResult pasteKeysWithCurves(final AnimationBezierKeyPasteRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException(
                "Animation scene Bezier key pasting is unavailable without exact verified host evidence.");
    }

    /**
     * Computes a side-effect-free cyclic loop phase-wrapping offset plan against this scene.
     * @param request non-null cyclic phase offset request
     * @return deterministic cyclic phase offset plan including seam continuity reports and any issues
     * @throws NullPointerException when {@code request} is {@code null}
     */
    default AnimationCyclicPhaseOffsetPlan planCyclicPhaseOffset(final AnimationCyclicPhaseOffsetRequest request) {
        return AnimationScenePlanSupport.planCyclicPhaseOffset(this, request);
    }

    /**
     * Atomically applies cyclic loop phase-wrapping offsets across {@code [loopStartFrame, loopEndFrame]} in one Undo transaction.
     * @param request non-null cyclic phase offset request
     * @return summary of affected attributes, moved keyframes, boundary insertions, and seam continuity
     * @throws NullPointerException when {@code request} is {@code null}
     * @throws AnimationTimelineEditException when preflight validation fails
     * @throws UnsupportedOperationException when timeline writes lack exact verified host evidence
     */
    default AnimationCyclicPhaseOffsetResult applyCyclicPhaseOffset(final AnimationCyclicPhaseOffsetRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException(
                "Animation scene cyclic phase offset is unavailable without exact verified host evidence.");
    }

    /**
     * Returns all tracks in this scene that support Parameter Controllers (Cubism Editor 5.2.00+).
     * @return immutable list of Parameter-Controller-capable tracks in this scene
     */
    @CubismEditor(from = "5.2.00")
    default List<AnimationTrack> parameterControllerTracks() {
        return List.of();
    }

    /**
     * Returns the ordered Parameter Controller calculation groups for this scene (Cubism Editor 5.2.00+).
     * @return immutable list of calculation order entries in execution order
     */
    @CubismEditor(from = "5.2.00")
    default List<ParameterControllers.CalculationOrderEntry> parameterControllerCalculationOrder() {
        return List.of();
    }

    /**
     * Reorders or toggles Parameter Controller calculation groups in one Undo step (Cubism Editor 5.2.00+).
     * @param order non-null ordered list of calculation-order updates
     * @throws NullPointerException when {@code order} is {@code null}
     * @throws UnsupportedOperationException when host version is earlier than 5.2.00 or lacks verified write evidence
     */
    @CubismEditor(from = "5.2.00")
    default void setParameterControllerCalculationOrder(final List<ParameterControllers.CalculationOrderUpdate> order) {
        java.util.Objects.requireNonNull(order, "order");
        throw new UnsupportedOperationException(
                "Animation scene Parameter Controller calculation order writes require Cubism Editor 5.2.00 or later.");
    }

    /**
     * Executes a headless permanent Parameter Controller bake into this scene's timeline, baking
     * all calculation groups in host execution order (Cubism Editor 5.2.00+).
     *
     * <p><strong>Warning:</strong> This operation permanently overwrites target parameter timeline
     * keyframes in {@code CMutableSequence}. Use
     * {@link #refreshParameterControllerPreviewCache()},
     * {@link #hasParameterControllerPreviewCacheForFrame(int)},
     * {@link #countParameterControllerPreviewCachedFrames(int, int)}, and
     * {@link #clearParameterControllerPreviewCache()} for non-destructive preview caching.
     *
     * @return immutable summary of the permanent bake execution
     * @throws UnsupportedOperationException when host version is earlier than 5.2.00 or lacks verified write evidence
     */
    @CubismEditor(from = "5.2.00")
    default ParameterControllers.PreviewBakeResult bakeParameterControllers() {
        throw new UnsupportedOperationException(
                "Animation scene Parameter Controller bake requires Cubism Editor 5.2.00 or later.");
    }

    /**
     * Executes a headless permanent Parameter Controller bake into this scene's timeline for the
     * specified calculation groups identified by {@code headControllerGuids}, preserving host
     * execution order and deduplicating repeated GUIDs (Cubism Editor 5.2.00+).
     *
     * <p><strong>Warning:</strong> This operation permanently overwrites target parameter timeline
     * keyframes in {@code CMutableSequence}.
     *
     * @param headControllerGuids non-null collection of non-blank head controller GUIDs to bake
     * @return immutable summary of the permanent bake execution
     * @throws NullPointerException when {@code headControllerGuids} is {@code null}
     * @throws IllegalArgumentException when any element is {@code null}, blank, or does not match
     *     an available calculation group in this scene
     * @throws UnsupportedOperationException when host version is earlier than 5.2.00 or lacks verified write evidence
     */
    @CubismEditor(from = "5.2.00")
    default ParameterControllers.PreviewBakeResult bakeParameterControllers(
            final Collection<String> headControllerGuids) {
        java.util.Objects.requireNonNull(headControllerGuids, "headControllerGuids");
        throw new UnsupportedOperationException(
                "Animation scene Parameter Controller bake requires Cubism Editor 5.2.00 or later.");
    }

    /**
     * Executes a headless permanent Parameter Controller bake into this scene's timeline (Cubism Editor 5.2.00+).
     *
     * <p><strong>Warning:</strong> Despite the historical name, this operation permanently
     * overwrites target parameter timeline keyframes in {@code CMutableSequence}.
     *
     * @return immutable summary of the permanent bake execution
     * @throws UnsupportedOperationException when host version is earlier than 5.2.00 or lacks verified write evidence
     * @deprecated Use {@link #bakeParameterControllers()} or
     *     {@link #bakeParameterControllers(Collection)} for permanent timeline baking, or
     *     {@link #refreshParameterControllerPreviewCache()} for non-destructive preview caching.
     */
    @Deprecated(since = "0.70.20", forRemoval = false)
    @CubismEditor(from = "5.2.00")
    default ParameterControllers.PreviewBakeResult previewBakeParameterControllers() {
        throw new UnsupportedOperationException(
                "Animation scene Parameter Controller preview bake requires Cubism Editor 5.2.00 or later.");
    }

    /**
     * Checks whether the host {@code PreviewSceneCache} holds a valid non-destructive preview
     * cache entry for {@code frame} in this scene without modifying timeline keyframes
     * (Cubism Editor 5.2.00+).
     *
     * @param frame zero-based timeline frame index
     * @return {@code true} if a valid preview cache exists for {@code frame}
     * @throws UnsupportedOperationException when host version is earlier than 5.2.00 or lacks verified read evidence
     */
    @CubismEditor(from = "5.2.00")
    default boolean hasParameterControllerPreviewCacheForFrame(final int frame) {
        throw new UnsupportedOperationException(
                "Animation scene Parameter Controller preview cache inspection requires Cubism Editor 5.2.00 or later.");
    }

    /**
     * Counts how many frames in the inclusive range {@code [startFrame, endFrame]} have a valid
     * non-destructive entry in the host {@code PreviewSceneCache} for this scene without modifying
     * timeline keyframes (Cubism Editor 5.2.00+).
     *
     * @param startFrame inclusive start frame index
     * @param endFrame inclusive end frame index (must be {@code >= startFrame})
     * @return number of frames in {@code [startFrame, endFrame]} with a valid preview cache
     * @throws IllegalArgumentException when {@code endFrame < startFrame}
     * @throws UnsupportedOperationException when host version is earlier than 5.2.00 or lacks verified read evidence
     */
    @CubismEditor(from = "5.2.00")
    default int countParameterControllerPreviewCachedFrames(final int startFrame, final int endFrame) {
        if (endFrame < startFrame) {
            throw new IllegalArgumentException(
                    "endFrame (" + endFrame + ") must be >= startFrame (" + startFrame + ")");
        }
        throw new UnsupportedOperationException(
                "Animation scene Parameter Controller preview cache inspection requires Cubism Editor 5.2.00 or later.");
    }

    /**
     * Refreshes the non-destructive host {@code PreviewSceneCache} for this scene's active
     * instance without writing permanent timeline keyframes to {@code CMutableSequence}
     * (Cubism Editor 5.2.00+).
     *
     * @return {@code true} if the host preview cache refresh succeeded
     * @throws UnsupportedOperationException when host version is earlier than 5.2.00 or lacks verified write evidence
     */
    @CubismEditor(from = "5.2.00")
    default boolean refreshParameterControllerPreviewCache() {
        throw new UnsupportedOperationException(
                "Animation scene Parameter Controller preview cache refresh requires Cubism Editor 5.2.00 or later.");
    }

    /**
     * Clears the non-destructive host {@code PreviewSceneCache} for this scene without modifying
     * permanent timeline keyframes (Cubism Editor 5.2.00+).
     *
     * @throws UnsupportedOperationException when host version is earlier than 5.2.00 or lacks verified write evidence
     */
    @CubismEditor(from = "5.2.00")
    default void clearParameterControllerPreviewCache() {
        throw new UnsupportedOperationException(
                "Animation scene Parameter Controller preview cache invalidation requires Cubism Editor 5.2.00 or later.");
    }
}
