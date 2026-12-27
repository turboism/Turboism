package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileMode;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletionStage;

/** One track on an {@link AnimationScene} timeline. */
@CubismEditor
public interface AnimationTrack {

    /**
     * Host-assigned track guid string.
     *
     * @return the guid
     */
    String guid();

    /**
     * Track name shown on the timeline.
     *
     * @return the name
     */
    String name();

    /**
     * The track's timeline role (for example Live2D model, scene reference, or group).
     *
     * @return the kind
     */
    AnimationTrackKind kind();

    /**
     * First frame occupied by this track, in scene frames.
     *
     * @return the start frame
     */
    int startFrame();

    /**
     * Track length in frames.
     *
     * @return the duration frames
     */
    int durationFrames();

    /**
     * Frame positions where this track's placement has explicit keys.
     *
     * @return the keyframe frames
     */
    List<Integer> keyframeFrames();

    /**
     * Whether the track contributes to the rendered output.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean visible();

    /**
     * Whether the host allows editing this track.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean editable();

    /**
     * Whether the track is muted; a muted track does not contribute to scene playback.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean muted();

    /**
     * Whether the track's content repeats after its duration.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean repeat();

    /**
     * Child tracks in display order. Non-{@link AnimationTrackKind#GROUP}
     * tracks return an empty list.
     *
     * @return the children
     */
    List<AnimationTrack> children();

    /**
     * Animated attributes contributed by this track's effects.
     *
     * @return the attributes
     */
    List<AnimationAttribute> attributes();

    /**
     * Guid of the linked model source, for {@link AnimationTrackKind#LIVE2D_MODEL}.
     *
     * @return an optional linked model guid
     */
    Optional<String> linkedModelGuid();

    /**
     * Guid of the referenced scene, for {@link AnimationTrackKind#SCENE}.
     *
     * @return an optional linked scene guid
     */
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
     * Sets or replaces the motion user-data event value at {@code frame} on this track in one host undo step.
     *
     * @param frame frame index for the user-data event
     * @param value non-blank event payload text
     * @throws IllegalArgumentException when {@code value} is null or blank
     * @throws UnsupportedOperationException when track user-data writes lack exact verified host evidence
     */
    default void setUserDataEvent(final int frame, final String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("user data event value must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation track user-data writes are unavailable without exact verified host evidence.");
    }

    /**
     * Removes the motion user-data event at {@code frame} from this track, if present, in one host undo step.
     *
     * @param frame frame index of the user-data event to remove
     * @throws UnsupportedOperationException when track user-data writes lack exact verified host evidence
     */
    default void removeUserDataEvent(final int frame) {
        throw new UnsupportedOperationException(
                "Animation track user-data writes are unavailable without exact verified host evidence.");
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
     * Whether this track's solo isolation switch is enabled.
     *
     * @return {@code true} if the track's solo switch is enabled
     * @throws UnsupportedOperationException when track solo controls lack exact verified host evidence
     */
    default boolean soloSwitch() {
        throw new UnsupportedOperationException(
                "Animation track solo controls are unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether this track's solo isolation switch is enabled in one host undo step.
     *
     * @param soloSwitch {@code true} to enable solo isolation on this track
     * @throws UnsupportedOperationException when track solo controls lack exact verified host evidence
     */
    default void setSoloSwitch(final boolean soloSwitch) {
        throw new UnsupportedOperationException(
                "Animation track solo controls are unavailable without exact verified host evidence.");
    }

    /**
     * Effective visibility state taking scene-level solo isolation into account.
     *
     * @return {@code true} if this track is effectively visible after solo resolution
     * @throws UnsupportedOperationException when track solo controls lack exact verified host evidence
     */
    default boolean soloOrVisible() {
        throw new UnsupportedOperationException(
                "Animation track solo controls are unavailable without exact verified host evidence.");
    }

    /**
     * Internal frame offset into the track's source content (for example audio or linked scene alignment).
     *
     * @return the internal offset in frames
     * @throws UnsupportedOperationException when track internal offset controls lack exact verified host evidence
     */
    default int internalOffset() {
        throw new UnsupportedOperationException(
                "Animation track internal offset controls are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the track's internal frame offset in one host undo step.
     *
     * @param internalOffset internal offset in frames
     * @throws UnsupportedOperationException when track internal offset controls lack exact verified host evidence
     */
    default void setInternalOffset(final int internalOffset) {
        throw new UnsupportedOperationException(
                "Animation track internal offset controls are unavailable without exact verified host evidence.");
    }

    /**
     * Track origin point in scene coordinates, returned as an immutable Turboism {@link Point2}.
     *
     * @return the track origin point
     * @throws UnsupportedOperationException when track origin controls lack exact verified host evidence
     */
    default Point2 originPoint() {
        throw new UnsupportedOperationException(
                "Animation track origin controls are unavailable without exact verified host evidence.");
    }

    /**
     * Sets the track origin point in scene coordinates in one host undo step.
     *
     * @param originPoint non-null finite origin point
     * @throws NullPointerException when {@code originPoint} is {@code null}
     * @throws IllegalArgumentException when {@code originPoint} coordinates are not finite
     * @throws UnsupportedOperationException when track origin controls lack exact verified host evidence
     */
    default void setOriginPoint(final Point2 originPoint) {
        Objects.requireNonNull(originPoint, "originPoint");
        ModelContracts.requireFinite(originPoint.x(), "originPoint.x");
        ModelContracts.requireFinite(originPoint.y(), "originPoint.y");
        throw new UnsupportedOperationException(
                "Animation track origin controls are unavailable without exact verified host evidence.");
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
     * Adds a new child track of {@code kind} named {@code name} under this group track in one host undo step.
     *
     * <p>Supported kinds are {@link AnimationTrackKind#GROUP}, {@link AnimationTrackKind#LIVE2D_MODEL},
     * {@link AnimationTrackKind#SOUND}, {@link AnimationTrackKind#SCENE}, {@link AnimationTrackKind#IMAGE},
     * {@link AnimationTrackKind#GUIDE_IMAGE}, {@link AnimationTrackKind#TEXT}, and
     * {@link AnimationTrackKind#MOC3}.</p>
     *
     * @param kind child track kind to create (must not be {@code null} or {@link AnimationTrackKind#OTHER})
     * @param name non-blank child track name
     * @return the newly created child track projection
     * @throws IllegalArgumentException when {@code kind} is {@code null} or {@link AnimationTrackKind#OTHER}, or {@code name} is null or blank
     * @throws IllegalStateException when this track is not a {@link AnimationTrackKind#GROUP}
     * @throws UnsupportedOperationException when track hierarchy writes lack exact verified host evidence
     */
    default AnimationTrack addChildTrack(final AnimationTrackKind kind, final String name) {
        if (kind == null || kind == AnimationTrackKind.OTHER) {
            throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        if (kind == AnimationTrackKind.GROUP) {
            return addChildGroup(name);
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

    /**
     * Form Animation projection for {@link AnimationTrackKind#LIVE2D_MODEL} tracks.
     *
     * @return Form Animation projection when this track is a Live2D model track and host evidence
     *     is available, or empty for non-model tracks
     */
    default Optional<AnimationFormAnimation> formAnimation() {
        return Optional.empty();
    }

    /**
     * Current text payload for {@link AnimationTrackKind#TEXT} tracks.
     *
     * @return current text content when this is a text track with a text layer, or empty otherwise
     */
    default Optional<String> textContent() {
        return Optional.empty();
    }

    /**
     * Current typography, color, and stroke style snapshot for {@link AnimationTrackKind#TEXT}
     * tracks.
     *
     * @return current text style when this is a text track with a text layer and verified host
     *     evidence, or empty otherwise
     */
    default Optional<AnimationTextStyle> textStyle() {
        return Optional.empty();
    }

    /**
     * Updates all typography, color, and stroke style properties on this
     * {@link AnimationTrackKind#TEXT} track inside a single host undo step and marks the text layer
     * and track dirty for repaint.
     *
     * @param style non-null typed text style to apply
     * @throws NullPointerException when {@code style} is {@code null}
     * @throws IllegalStateException when this track is not a {@link AnimationTrackKind#TEXT} track
     * @throws UnsupportedOperationException when text style writes lack exact verified host evidence
     */
    default void setTextStyle(final AnimationTextStyle style) {
        Objects.requireNonNull(style, "style");
        throw new UnsupportedOperationException(
                "Animation text style writes are unavailable without exact verified host evidence.");
    }

    /**
     * Adds a new child track of {@code kind} named {@code name} under this group track and binds
     * {@code assetBinding} to it inside a single host undo step.
     *
     * @param kind child track kind to create (must not be {@code null} or {@link AnimationTrackKind#OTHER})
     * @param name non-blank child track name
     * @param assetBinding typed asset binding matching {@code kind}
     * @return the newly created and bound child track projection
     * @throws IllegalArgumentException when arguments are invalid or incompatible with {@code kind}
     * @throws IllegalStateException when this track is not a {@link AnimationTrackKind#GROUP}
     * @throws UnsupportedOperationException when track asset binding lacks exact verified host evidence
     */
    default AnimationTrack addChildTrack(
            final AnimationTrackKind kind, final String name, final AnimationTrackAssetBinding assetBinding) {
        if (kind == null || kind == AnimationTrackKind.OTHER) {
            throw new IllegalArgumentException("track kind must be a supported AnimationTrackKind");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("track name must be non-blank");
        }
        Objects.requireNonNull(assetBinding, "assetBinding");
        throw new UnsupportedOperationException(
                "Animation track asset binding is unavailable without exact verified host evidence.");
    }

    /**
     * Binds or replaces the underlying asset, text payload, or linked scene on this track inside a
     * single host undo step.
     *
     * @param assetBinding typed asset binding compatible with this track's {@link #kind()}
     * @throws IllegalArgumentException when {@code assetBinding} is null or incompatible with {@link #kind()}
     * @throws UnsupportedOperationException when track asset binding lacks exact verified host evidence
     */
    default void bindAsset(final AnimationTrackAssetBinding assetBinding) {
        Objects.requireNonNull(assetBinding, "assetBinding");
        throw new UnsupportedOperationException(
                "Animation track asset binding is unavailable without exact verified host evidence.");
    }

    /**
     * Writes scalar keyframes across multiple parameter attributes on this track — and optionally
     * updates the track duration — inside one host undo step.
     *
     * <p>Parameters not present among this track's attributes (or mapped to empty frame maps) are
     * skipped. When {@code durationFrames} is present, it must be positive and is applied in the
     * same undo step as the keyframe mutations so a single host Undo reverts both duration and
     * keyframes together.</p>
     *
     * @param parameterKeyframes ordered map from {@link ParameterId} to frame-to-value keyframe maps
     * @param durationFrames optional positive track duration in frames to apply in the same undo step
     * @return total number of keyframes written across matched parameter attributes
     * @throws NullPointerException when {@code parameterKeyframes}, {@code durationFrames}, or any entry is {@code null}
     * @throws IllegalArgumentException when {@code durationFrames} is present and {@code <= 0}, or any keyframe value is not finite
     * @throws UnsupportedOperationException when track batch keyframe writes lack exact verified host evidence
     */
    default int setParameterKeyframes(
            final Map<ParameterId, Map<Integer, Double>> parameterKeyframes, final OptionalInt durationFrames) {
        Objects.requireNonNull(parameterKeyframes, "parameterKeyframes");
        Objects.requireNonNull(durationFrames, "durationFrames");
        if (durationFrames.isPresent() && durationFrames.getAsInt() <= 0) {
            throw new IllegalArgumentException("durationFrames must be > 0");
        }
        for (final Map.Entry<ParameterId, Map<Integer, Double>> entry : parameterKeyframes.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "parameterId");
            final Map<Integer, Double> frames = Objects.requireNonNull(entry.getValue(), "keyframes");
            for (final Map.Entry<Integer, Double> kf : frames.entrySet()) {
                Objects.requireNonNull(kf.getKey(), "frame");
                final Double value = Objects.requireNonNull(kf.getValue(), "value");
                if (!Double.isFinite(value)) {
                    throw new IllegalArgumentException("keyframe value must be finite");
                }
            }
        }
        throw new UnsupportedOperationException(
                "Animation track batch keyframe writes are unavailable without exact verified host evidence.");
    }

    /**
     * Timeline EyeBlink effect ({@code CMvEffect_EyeBlink}) for motion-exportable model tracks
     * ({@link AnimationTrackKind#LIVE2D_MODEL} and {@link AnimationTrackKind#MOC3}).
     *
     * @return EyeBlink effect configuration when this is a motion-exportable track with an EyeBlink
     *     effect, or empty otherwise
     */
    default Optional<AnimationEyeBlinkEffect> eyeBlinkEffect() {
        return Optional.empty();
    }

    /**
     * Updates the timeline EyeBlink effect ({@code CMvEffect_EyeBlink}) on a motion-exportable
     * track ({@link AnimationTrackKind#LIVE2D_MODEL} or {@link AnimationTrackKind#MOC3}) in one
     * host undo step.
     *
     * @param effect non-null EyeBlink effect configuration to apply
     * @throws NullPointerException when {@code effect} is {@code null}
     * @throws IllegalStateException when this track is neither {@link AnimationTrackKind#LIVE2D_MODEL}
     *     nor {@link AnimationTrackKind#MOC3}, or has no EyeBlink effect
     * @throws UnsupportedOperationException when timeline effect writes lack exact verified host evidence
     */
    default void setEyeBlinkEffect(final AnimationEyeBlinkEffect effect) {
        Objects.requireNonNull(effect, "effect");
        throw new UnsupportedOperationException(
                "Animation track EyeBlink effect writes are unavailable without exact verified host evidence.");
    }

    /**
     * Timeline LipSync effect ({@code CMvEffect_LipSync}) for motion-exportable model tracks
     * ({@link AnimationTrackKind#LIVE2D_MODEL} and {@link AnimationTrackKind#MOC3}).
     *
     * @return LipSync effect configuration when this is a motion-exportable track with a LipSync
     *     effect, or empty otherwise
     */
    default Optional<AnimationLipSyncEffect> lipSyncEffect() {
        return Optional.empty();
    }

    /**
     * Updates the timeline LipSync effect ({@code CMvEffect_LipSync}) on a motion-exportable track
     * ({@link AnimationTrackKind#LIVE2D_MODEL} or {@link AnimationTrackKind#MOC3}) in one host undo
     * step.
     *
     * @param effect non-null LipSync effect configuration to apply
     * @throws NullPointerException when {@code effect} is {@code null}
     * @throws IllegalStateException when this track is neither {@link AnimationTrackKind#LIVE2D_MODEL}
     *     nor {@link AnimationTrackKind#MOC3}, or has no LipSync effect
     * @throws UnsupportedOperationException when timeline effect writes lack exact verified host evidence
     */
    default void setLipSyncEffect(final AnimationLipSyncEffect effect) {
        Objects.requireNonNull(effect, "effect");
        throw new UnsupportedOperationException(
                "Animation track LipSync effect writes are unavailable without exact verified host evidence.");
    }

    /**
     * Timeline Form Animation edit effect ({@code CMvEffect_FormEdit}) for
     * {@link AnimationTrackKind#LIVE2D_MODEL} tracks.
     *
     * @return FormEdit effect configuration when this is a Live2D model track with a FormEdit effect, or empty otherwise
     */
    default Optional<AnimationFormEditEffect> formEditEffect() {
        return Optional.empty();
    }

    /**
     * Updates the timeline Form Animation edit effect ({@code CMvEffect_FormEdit}) on a
     * {@link AnimationTrackKind#LIVE2D_MODEL} track in one host undo step.
     *
     * @param effect non-null FormEdit effect configuration to apply
     * @throws NullPointerException when {@code effect} is {@code null}
     * @throws IllegalStateException when this track is not a {@link AnimationTrackKind#LIVE2D_MODEL} or has no FormEdit effect
     * @throws UnsupportedOperationException when timeline effect writes lack exact verified host evidence
     */
    default void setFormEditEffect(final AnimationFormEditEffect effect) {
        Objects.requireNonNull(effect, "effect");
        throw new UnsupportedOperationException(
                "Animation track FormEdit effect writes are unavailable without exact verified host evidence.");
    }

    /**
     * Nested scene track configuration ({@code CMvTrack_Scene_Source}) for
     * {@link AnimationTrackKind#SCENE} tracks: work-area clipping, time remapping state, the
     * referenced scene's frame range and canvas size, and the admissible remapping bounds.
     *
     * @return scene track settings when this is a scene track with host evidence, or empty otherwise
     */
    default Optional<AnimationSceneTrackSettings> sceneTrackSettings() {
        return Optional.empty();
    }

    /**
     * Sets whether playback is clipped to the referenced scene's work area on a
     * {@link AnimationTrackKind#SCENE} track in one host undo step.
     *
     * @param referenced {@code true} to play only the referenced scene's work area
     * @throws IllegalStateException when this track is not a {@link AnimationTrackKind#SCENE} track
     * @throws UnsupportedOperationException when scene track writes lack exact verified host evidence
     */
    default void setWorkAreaReferenced(final boolean referenced) {
        throw new UnsupportedOperationException(
                "Animation scene track work-area writes are unavailable without exact verified host evidence.");
    }

    /**
     * Enables or disables the time remapping effect on a {@link AnimationTrackKind#SCENE} track in
     * one host undo step.
     *
     * <p>While time remapping is enabled, the remapping curve is projected as a regular
     * {@link AnimationAttribute} named by {@link AnimationSceneTrackSettings#timeRemapAttributeId()},
     * so the existing keyframe writes edit it without a modal host dialog.</p>
     *
     * @param enabled {@code true} to add the time remapping effect, {@code false} to remove it
     * @throws IllegalStateException when this track is not a {@link AnimationTrackKind#SCENE} track
     * @throws UnsupportedOperationException when scene track writes lack exact verified host evidence
     */
    default void setTimeRemapped(final boolean enabled) {
        throw new UnsupportedOperationException(
                "Animation scene track time remapping writes are unavailable without exact verified host evidence.");
    }

    /**
     * Reads the track-level temporary MotionSync state ({@code CTemporaryMotionSyncSettingMap})
     * for {@link AnimationTrackKind#LIVE2D_MODEL} and {@link AnimationTrackKind#MOC3} tracks.
     *
     * <p>Non-model tracks return {@link Optional#empty()} when backed by a verified host.</p>
     *
     * @return track-level MotionSync state when this is a {@link AnimationTrackKind#LIVE2D_MODEL}
     *     or {@link AnimationTrackKind#MOC3} track, or empty for non-model tracks
     * @throws UnsupportedOperationException when temporary MotionSync reads lack exact verified host evidence
     */
    @CubismEditor(from = "5.0.00")
    default Optional<AnimationTrackMotionSyncState> motionSyncState() {
        throw new UnsupportedOperationException(
                "Animation track temporary MotionSync reads are unavailable without exact verified host evidence.");
    }

    /**
     * Loads temporary MotionSync settings onto this {@link AnimationTrackKind#LIVE2D_MODEL} or
     * {@link AnimationTrackKind#MOC3} track ({@code loadSourcesToTemporarySetting}) in one native
     * Editor Undo step without modifying any source {@code .cmo3} model.
     *
     * @param settings non-empty list of MotionSync settings to load as temporary overrides
     * @return updated track-level MotionSync state
     * @throws NullPointerException when {@code settings} or any element is {@code null}
     * @throws IllegalArgumentException when {@code settings} is empty or this track is neither
     *     {@link AnimationTrackKind#LIVE2D_MODEL} nor {@link AnimationTrackKind#MOC3}
     * @throws UnsupportedOperationException when temporary MotionSync writes lack exact verified host evidence
     */
    @CubismEditor(from = "5.0.00")
    default AnimationTrackMotionSyncState loadTemporaryMotionSyncSettings(
            final List<MotionSyncSettings.Setting> settings) {
        Objects.requireNonNull(settings, "settings");
        if (settings.isEmpty()) {
            throw new IllegalArgumentException("settings must be non-empty");
        }
        for (final MotionSyncSettings.Setting setting : settings) {
            Objects.requireNonNull(setting, "setting");
        }
        throw new UnsupportedOperationException(
                "Animation track temporary MotionSync writes are unavailable without exact verified host evidence.");
    }

    /**
     * Resets the track's MotionSync source list and updates the active target setting ID
     * ({@code resetSourceListAndUpdateTargetId}) in one native Editor Undo step.
     *
     * @param settingId non-blank ID of a MotionSync setting present in this track's referred sources
     * @return updated active MotionSync setting ID string
     * @throws IllegalArgumentException when {@code settingId} is null/blank, not found on this track,
     *     or this track is neither {@link AnimationTrackKind#LIVE2D_MODEL} nor
     *     {@link AnimationTrackKind#MOC3}
     * @throws UnsupportedOperationException when temporary MotionSync writes lack exact verified host evidence
     */
    @CubismEditor(from = "5.0.00")
    default String selectMotionSyncSetting(final String settingId) {
        if (settingId == null || settingId.isBlank()) {
            throw new IllegalArgumentException("settingId must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation track temporary MotionSync writes are unavailable without exact verified host evidence.");
    }

    /**
     * Removes all temporary MotionSync settings on this track ({@code removeAllTemporarySources})
     * in one native Editor Undo step, restoring a {@link AnimationTrackKind#LIVE2D_MODEL} track to
     * its source {@code .cmo3} defaults.
     *
     * @return updated track-level MotionSync state after clearing temporary overrides
     * @throws IllegalArgumentException when this track is neither
     *     {@link AnimationTrackKind#LIVE2D_MODEL} nor {@link AnimationTrackKind#MOC3}
     * @throws UnsupportedOperationException when temporary MotionSync writes lack exact verified host evidence
     */
    @CubismEditor(from = "5.0.00")
    default AnimationTrackMotionSyncState clearTemporaryMotionSyncSettings() {
        throw new UnsupportedOperationException(
                "Animation track temporary MotionSync writes are unavailable without exact verified host evidence.");
    }

    /**
     * Performs event-driven asynchronous non-dialog MotionSync baking directly against this
     * {@link AnimationTrackKind#LIVE2D_MODEL} or {@link AnimationTrackKind#MOC3} track using its
     * currently accessible setting ({@code getAccessibleSource(CTrackGuid)}) without modifying any
     * source {@code .cmo3} model.
     *
     * @param audioFile path to the local audio file to analyze
     * @param framesPerSecond target timeline FPS (finite, {@code > 0})
     * @param startFrame first timeline frame for baked keyframes ({@code >= 0})
     * @param options baking options
     * @return completion stage yielding baked parameter keyframes and write summary
     * @throws NullPointerException when {@code audioFile} or {@code options} is {@code null}
     * @throws IllegalArgumentException when {@code framesPerSecond} is not finite/{@code > 0},
     *     {@code startFrame < 0}, {@code audioFile} is unreadable, or this track is neither
     *     {@link AnimationTrackKind#LIVE2D_MODEL} nor {@link AnimationTrackKind#MOC3}
     * @throws UnsupportedOperationException when track-level MotionSync baking lacks exact verified host evidence
     */
    @CubismEditor(from = "5.0.00")
    default CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final Path audioFile,
            final double framesPerSecond,
            final int startFrame,
            final MotionSyncSettings.BakeOptions options) {
        Objects.requireNonNull(audioFile, "audioFile");
        if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0) {
            throw new IllegalArgumentException("framesPerSecond must be finite and > 0");
        }
        if (startFrame < 0) {
            throw new IllegalArgumentException("startFrame must be >= 0");
        }
        Objects.requireNonNull(options, "options");
        throw new UnsupportedOperationException(
                "Animation track MotionSync baking is unavailable without exact verified host evidence.");
    }

    /**
     * Performs capability-safe event-driven asynchronous non-dialog MotionSync baking directly
     * against this {@link AnimationTrackKind#LIVE2D_MODEL} or {@link AnimationTrackKind#MOC3}
     * track using an opaque {@link UserFileHandle} read grant and the track's currently accessible
     * setting ({@code getAccessibleSource(CTrackGuid)}).
     *
     * @param audioFile active {@link UserFileMode#READ} grant for the audio file to analyze
     * @param framesPerSecond target timeline FPS (finite, {@code > 0})
     * @param startFrame first timeline frame for baked keyframes ({@code >= 0})
     * @param options baking options
     * @return completion stage yielding baked parameter keyframes and write summary
     * @throws NullPointerException when {@code audioFile} or {@code options} is {@code null}
     * @throws IllegalArgumentException when {@code audioFile} is inactive or not {@link UserFileMode#READ},
     *     {@code framesPerSecond} is not finite/{@code > 0}, {@code startFrame < 0}, or this track
     *     is neither {@link AnimationTrackKind#LIVE2D_MODEL} nor {@link AnimationTrackKind#MOC3}
     * @throws UnsupportedOperationException when track-level MotionSync baking lacks exact verified host evidence
     */
    @CubismEditor(from = "5.0.00")
    default CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final UserFileHandle audioFile,
            final double framesPerSecond,
            final int startFrame,
            final MotionSyncSettings.BakeOptions options) {
        Objects.requireNonNull(audioFile, "audioFile");
        if (audioFile.state() != UserFileHandleState.ACTIVE) {
            throw new IllegalArgumentException("audioFile grant must be active");
        }
        if (audioFile.mode() != UserFileMode.READ) {
            throw new IllegalArgumentException("audioFile grant mode must be READ");
        }
        if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0) {
            throw new IllegalArgumentException("framesPerSecond must be finite and > 0");
        }
        if (startFrame < 0) {
            throw new IllegalArgumentException("startFrame must be >= 0");
        }
        Objects.requireNonNull(options, "options");
        throw new UnsupportedOperationException(
                "Animation track MotionSync baking is unavailable without exact verified host evidence.");
    }
}
