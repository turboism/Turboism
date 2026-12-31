package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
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
     * Moves the track to {@code startFrame} using the host's native whole-track shift semantics
     * in one host undo step, synchronizing all coupled track subsystems (track start, audio and
     * nested-scene start frames, float/int/point attribute keyframes and Bezier handles, TimeRemap
     * value offsets, parameter-group frame steps, form animations, motion user-data events, and
     * editable child tracks for group tracks).
     *
     * <p>Equivalent to {@link #shiftStartFrame(int, boolean) shiftStartFrame(startFrame, true)}.
     * When {@code startFrame} equals the track's current start frame, this method is an idempotent
     * no-op and records no undo entry.</p>
     *
     * @param startFrame target first timeline frame occupied by this track
     * @throws IllegalStateException when the track (or any ancestor group) is not editable
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void setStartFrame(final int startFrame) {
        throw new UnsupportedOperationException(
                "Animation track writes are unavailable without exact verified host evidence.");
    }

    /**
     * Shifts this track (and, for group tracks, its editable child tracks) by {@code deltaFrames}
     * frames in one host undo step using the host's native whole-track shift operation.
     *
     * <p>Equivalent to {@link #shiftBy(int, boolean) shiftBy(deltaFrames, true)}. When
     * {@code deltaFrames == 0}, this method is an idempotent no-op and records no undo entry.</p>
     *
     * @param deltaFrames relative frame offset to apply (positive shifts later, negative earlier)
     * @throws IllegalStateException when the track (or any ancestor group) is not editable
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void shiftBy(final int deltaFrames) {
        shiftBy(deltaFrames, true);
    }

    /**
     * Shifts this track by {@code deltaFrames} frames in one host undo step using the host's
     * native whole-track shift operation, synchronizing all coupled track subsystems (track start,
     * audio and nested-scene start frames, float/int/point attribute keyframes and Bezier handles,
     * TimeRemap value offsets, parameter-group frame steps, form animations, and motion user-data
     * events).
     *
     * <p>When {@code deltaFrames == 0}, this method is an idempotent no-op and records no undo
     * entry.</p>
     *
     * @param deltaFrames relative frame offset to apply (positive shifts later, negative earlier)
     * @param includeChildren when {@code true} and this track is a group track, recursively shifts
     *     editable child tracks by the same {@code deltaFrames} inside the same undo step
     * @throws IllegalStateException when the track (or any ancestor group) is not editable
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void shiftBy(final int deltaFrames, final boolean includeChildren) {
        throw new UnsupportedOperationException(
                "Animation track writes are unavailable without exact verified host evidence.");
    }

    /**
     * Shifts this track (and, for group tracks, its editable child tracks) so that its start frame
     * becomes {@code newStartFrame} in one host undo step.
     *
     * <p>Equivalent to {@link #shiftStartFrame(int, boolean) shiftStartFrame(newStartFrame, true)}.
     * When {@code newStartFrame} equals the track's current start frame, this method is an
     * idempotent no-op and records no undo entry.</p>
     *
     * @param newStartFrame target first timeline frame occupied by this track
     * @throws IllegalStateException when the track (or any ancestor group) is not editable
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void shiftStartFrame(final int newStartFrame) {
        shiftStartFrame(newStartFrame, true);
    }

    /**
     * Shifts this track by {@code newStartFrame - currentStartFrame} in one host undo step using
     * the host's native whole-track shift operation.
     *
     * <p>When {@code newStartFrame} equals the track's current start frame, this method is an
     * idempotent no-op and records no undo entry.</p>
     *
     * @param newStartFrame target first timeline frame occupied by this track
     * @param includeChildren when {@code true} and this track is a group track, recursively shifts
     *     editable child tracks by the same offset inside the same undo step
     * @throws IllegalStateException when the track (or any ancestor group) is not editable
     * @throws UnsupportedOperationException when track writes lack exact verified host evidence
     */
    default void shiftStartFrame(final int newStartFrame, final boolean includeChildren) {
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
     * Whether this track is marked as a reference guide track (excluded from rendered output).
     *
     * @return {@code true} if this track is marked as a guide track
     * @throws UnsupportedOperationException when track guide controls lack exact verified host evidence
     */
    default boolean guide() {
        throw new UnsupportedOperationException(
                "Animation track guide controls are unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether this track is marked as a reference guide track in one host undo step.
     *
     * @param guide {@code true} to mark this track as a guide track
     * @throws UnsupportedOperationException when track guide controls lack exact verified host evidence
     */
    default void setGuide(final boolean guide) {
        throw new UnsupportedOperationException(
                "Animation track guide controls are unavailable without exact verified host evidence.");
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
     * Bakes LipSync {@code ATTR_SOUND_LEVEL} keyframes on this motion-exportable track
     * ({@link AnimationTrackKind#LIVE2D_MODEL} or {@link AnimationTrackKind#MOC3}) from the
     * synchronized sound or nested scene track identified by {@code soundTrackGuid} inside a
     * single host undo step.
     *
     * @param soundTrackGuid non-blank guid of the sound or nested scene track supplying {@code MovieSoundLevel}
     * @param volumeType non-null audio volume sampling mode
     * @param startFrame optional inclusive start frame (empty uses the sound track's start frame)
     * @param endFrame optional inclusive end frame (empty uses the sound track's end frame)
     * @param frameStep positive frame interval between baked keyframes (native Cubism default is {@code 2})
     * @param fitCurve whether to apply native Cubism Bezier curve fitting after sampling audio keyframes
     * @return number of persisted keyframes in the baked range on {@code ATTR_SOUND_LEVEL}
     * @throws NullPointerException when {@code volumeType}, {@code startFrame}, or {@code endFrame} is {@code null}
     * @throws IllegalArgumentException when {@code soundTrackGuid} is null/blank, {@code frameStep < 1},
     *     or {@code startFrame > endFrame}
     * @throws IllegalStateException when this track is neither {@link AnimationTrackKind#LIVE2D_MODEL}
     *     nor {@link AnimationTrackKind#MOC3}, has no LipSync effect, or the sound track cannot supply audio levels
     * @throws UnsupportedOperationException when LipSync audio keyframe baking lacks exact verified host evidence
     */
    default int bakeLipSyncKeyframes(
            final String soundTrackGuid,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final int frameStep,
            final boolean fitCurve) {
        if (soundTrackGuid == null || soundTrackGuid.isBlank()) {
            throw new IllegalArgumentException("soundTrackGuid must be non-blank");
        }
        Objects.requireNonNull(volumeType, "volumeType");
        Objects.requireNonNull(startFrame, "startFrame");
        Objects.requireNonNull(endFrame, "endFrame");
        if (frameStep < 1) {
            throw new IllegalArgumentException("frameStep must be >= 1");
        }
        if (startFrame.isPresent() && endFrame.isPresent() && startFrame.getAsInt() > endFrame.getAsInt()) {
            throw new IllegalArgumentException("startFrame must be <= endFrame");
        }
        throw new UnsupportedOperationException(
                "Animation track LipSync audio keyframe baking is unavailable without exact verified host evidence.");
    }

    /**
     * Delegates to {@link #bakeLipSyncKeyframes(String, AnimationLipSyncEffect.VolumeType, OptionalInt, OptionalInt, int, boolean)}
     * with native Cubism Bezier curve fitting enabled ({@code fitCurve = true}).
     *
     * @param soundTrackGuid non-blank guid of the sound or nested scene track
     * @param volumeType non-null audio volume sampling mode
     * @param startFrame optional inclusive start frame
     * @param endFrame optional inclusive end frame
     * @param frameStep positive frame interval between baked keyframes
     * @return number of persisted keyframes in the baked range on {@code ATTR_SOUND_LEVEL}
     */
    default int bakeLipSyncKeyframes(
            final String soundTrackGuid,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final int frameStep) {
        return bakeLipSyncKeyframes(soundTrackGuid, volumeType, startFrame, endFrame, frameStep, true);
    }

    /**
     * Convenience overload baking LipSync {@code ATTR_SOUND_LEVEL} keyframes across the full sound
     * track range using {@link AnimationLipSyncEffect.VolumeType#TRACK_OUTPUT} and the native
     * frame step of {@code 2}.
     *
     * @param soundTrackGuid non-blank guid of the sound or nested scene track supplying {@code MovieSoundLevel}
     * @return number of keyframes written to {@code ATTR_SOUND_LEVEL}
     * @throws IllegalArgumentException when {@code soundTrackGuid} is null or blank
     * @throws IllegalStateException when this track is not motion-exportable or the sound track cannot supply audio levels
     * @throws UnsupportedOperationException when LipSync audio keyframe baking lacks exact verified host evidence
     */
    default int bakeLipSyncKeyframes(final String soundTrackGuid) {
        return bakeLipSyncKeyframes(
                soundTrackGuid,
                AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                OptionalInt.empty(),
                OptionalInt.empty(),
                2);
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
     * Scene-level temporary MotionSync state ({@code CTemporaryMotionSyncSettingMap}) for
     * {@link AnimationTrackKind#LIVE2D_MODEL} and {@link AnimationTrackKind#MOC3} tracks.
     *
     * @return immutable MotionSync state projection for Live2D model or MOC3 tracks, or empty for
     *     non-model track kinds
     * @throws UnsupportedOperationException when this is a {@link AnimationTrackKind#LIVE2D_MODEL}
     *     or {@link AnimationTrackKind#MOC3} track and temporary MotionSync reads lack exact
     *     verified host evidence
     */
    @CubismEditor(from = "5.0.00")
    default Optional<AnimationTrackMotionSyncState> motionSyncState() {
        final AnimationTrackKind trackKind = kind();
        if (trackKind != AnimationTrackKind.LIVE2D_MODEL && trackKind != AnimationTrackKind.MOC3) {
            return Optional.empty();
        }
        throw new UnsupportedOperationException(
                "Animation track temporary MotionSync reads are unavailable without exact verified host evidence.");
    }

    /**
     * Loads temporary MotionSync settings onto this {@link AnimationTrackKind#LIVE2D_MODEL} or
     * {@link AnimationTrackKind#MOC3} track inside a single host undo step.
     *
     * @param settings ordered non-empty list of temporary MotionSync settings to load
     * @return updated track-level MotionSync state projection
     * @throws NullPointerException when {@code settings} or any element is {@code null}
     * @throws IllegalArgumentException when this track is neither
     *     {@link AnimationTrackKind#LIVE2D_MODEL} nor {@link AnimationTrackKind#MOC3}, or when
     *     {@code settings} is empty or contains duplicate setting IDs
     * @throws UnsupportedOperationException when track temporary MotionSync writes lack exact
     *     verified host evidence
     */
    @CubismEditor(from = "5.0.00")
    default AnimationTrackMotionSyncState loadTemporaryMotionSyncSettings(
            final List<MotionSyncSettings.Setting> settings) {
        Objects.requireNonNull(settings, "settings");
        if (settings.isEmpty()) {
            throw new IllegalArgumentException("settings must be non-empty");
        }
        new MotionSyncSettings.DocumentSpec(settings);
        final AnimationTrackKind trackKind = kind();
        if (trackKind != AnimationTrackKind.LIVE2D_MODEL && trackKind != AnimationTrackKind.MOC3) {
            throw new IllegalArgumentException(
                    "Temporary MotionSync settings are only supported on LIVE2D_MODEL and MOC3 tracks, not "
                            + trackKind);
        }
        throw new UnsupportedOperationException(
                "Animation track temporary MotionSync writes are unavailable without exact verified host evidence.");
    }

    /**
     * Reconciles the track's MotionSync source entry identified by {@code settingId} against the
     * model's {@code .cmo3} source set ({@code CTemporaryMotionSyncSettingMap.resetSourceListAndUpdateTargetId})
     * inside a single host undo step.
     *
     * <p>When {@code settingId} refers to a model-seeded entry that has diverged from the model's
     * {@code .cmo3} setting, the host restores the {@code .cmo3} entry in place, promotes the
     * modified copy as a new temporary entry, and returns the updated target setting ID. When
     * {@code settingId} refers to an already-temporary entry or an unchanged model-seeded entry,
     * the host returns {@code settingId} without reordering {@code _sources} or changing
     * {@link AnimationTrackMotionSyncState#accessibleSetting()}.
     *
     * @param settingId non-blank ID of the track MotionSync setting to reconcile
     * @return optional host-returned target setting ID
     * @throws IllegalArgumentException when {@code settingId} is null or blank, when {@code settingId}
     *     is not present on this track, or when this track is neither
     *     {@link AnimationTrackKind#LIVE2D_MODEL} nor {@link AnimationTrackKind#MOC3}
     * @throws UnsupportedOperationException when track temporary MotionSync writes lack exact
     *     verified host evidence
     */
    @CubismEditor(from = "5.0.00")
    default Optional<String> resetTemporaryMotionSyncTarget(final String settingId) {
        if (settingId == null || settingId.isBlank()) {
            throw new IllegalArgumentException("settingId must be non-blank");
        }
        final AnimationTrackKind trackKind = kind();
        if (trackKind != AnimationTrackKind.LIVE2D_MODEL && trackKind != AnimationTrackKind.MOC3) {
            throw new IllegalArgumentException(
                    "Temporary MotionSync settings are only supported on LIVE2D_MODEL and MOC3 tracks, not "
                            + trackKind);
        }
        throw new UnsupportedOperationException(
                "Animation track temporary MotionSync writes are unavailable without exact verified host evidence.");
    }

    /**
     * Removes all temporary MotionSync sources attached to this
     * {@link AnimationTrackKind#LIVE2D_MODEL} or {@link AnimationTrackKind#MOC3} track inside a
     * single host undo step.
     *
     * @throws IllegalArgumentException when this track is neither
     *     {@link AnimationTrackKind#LIVE2D_MODEL} nor {@link AnimationTrackKind#MOC3}
     * @throws UnsupportedOperationException when track temporary MotionSync writes lack exact
     *     verified host evidence
     */
    @CubismEditor(from = "5.0.00")
    default void clearTemporaryMotionSyncSettings() {
        final AnimationTrackKind trackKind = kind();
        if (trackKind != AnimationTrackKind.LIVE2D_MODEL && trackKind != AnimationTrackKind.MOC3) {
            throw new IllegalArgumentException(
                    "Temporary MotionSync settings are only supported on LIVE2D_MODEL and MOC3 tracks, not "
                            + trackKind);
        }
        throw new UnsupportedOperationException(
                "Animation track temporary MotionSync writes are unavailable without exact verified host evidence.");
    }

    /**
     * Runs non-dialog, event-driven asynchronous MotionSync baking for this
     * {@link AnimationTrackKind#LIVE2D_MODEL} or {@link AnimationTrackKind#MOC3} track using the
     * track's accessible MotionSync setting ({@code getAccessibleSource(CTrackGuid)}).
     *
     * @param request non-null track baking request
     * @return completion stage yielding the baked result once analysis and optional EDT commit finish
     * @throws NullPointerException when {@code request} is {@code null}
     * @throws IllegalArgumentException when this track is neither
     *     {@link AnimationTrackKind#LIVE2D_MODEL} nor {@link AnimationTrackKind#MOC3}
     * @throws UnsupportedOperationException when track MotionSync baking lacks exact verified host
     *     evidence
     */
    @CubismEditor(from = "5.0.00")
    default CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final MotionSyncSettings.TrackBakeRequest request) {
        Objects.requireNonNull(request, "request");
        final AnimationTrackKind trackKind = kind();
        if (trackKind != AnimationTrackKind.LIVE2D_MODEL && trackKind != AnimationTrackKind.MOC3) {
            throw new IllegalArgumentException(
                    "Track-level MotionSync baking is only supported on LIVE2D_MODEL and MOC3 tracks, not "
                            + trackKind);
        }
        throw new UnsupportedOperationException(
                "Animation track MotionSync baking is unavailable without exact verified host evidence.");
    }

    /**
     * Runs capability-safe, non-dialog, event-driven asynchronous MotionSync baking for this
     * {@link AnimationTrackKind#LIVE2D_MODEL} or {@link AnimationTrackKind#MOC3} track using a
     * {@link dev.turboism.sdk.ui.UserFileHandle} read grant and the track's accessible MotionSync
     * setting ({@code getAccessibleSource(CTrackGuid)}).
     *
     * @param request non-null capability-safe track baking request
     * @return completion stage yielding the baked result once analysis and optional EDT commit finish
     * @throws NullPointerException when {@code request} is {@code null}
     * @throws IllegalArgumentException when this track is neither
     *     {@link AnimationTrackKind#LIVE2D_MODEL} nor {@link AnimationTrackKind#MOC3}
     * @throws UnsupportedOperationException when track MotionSync baking lacks exact verified host
     *     evidence
     */
    @CubismEditor(from = "5.0.00")
    default CompletionStage<MotionSyncSettings.BakeResult> bakeMotionSyncAsync(
            final MotionSyncSettings.UserFileTrackBakeRequest request) {
        Objects.requireNonNull(request, "request");
        final AnimationTrackKind trackKind = kind();
        if (trackKind != AnimationTrackKind.LIVE2D_MODEL && trackKind != AnimationTrackKind.MOC3) {
            throw new IllegalArgumentException(
                    "Track-level MotionSync baking is only supported on LIVE2D_MODEL and MOC3 tracks, not "
                            + trackKind);
        }
        throw new UnsupportedOperationException(
                "Animation track MotionSync baking is unavailable without exact verified host evidence.");
    }

    /**
     * Returns a track-scoped {@link ParameterControllers} handle bound directly to this track and
     * its owning scene when this track is a {@link AnimationTrackKind#LIVE2D_MODEL} or
     * {@link AnimationTrackKind#MOC3} track implementing {@code IParamCtrlSupportedTrackSource}
     * (Cubism Editor 5.2.00+).
     *
     * <p>Returns {@link Optional#empty()} on Cubism Editor 5.0.00–5.1.03 or for tracks that do
     * not support Parameter Controllers.</p>
     *
     * @return optional track-scoped Parameter Controllers handle
     */
    @CubismEditor(from = "5.2.00")
    default Optional<ParameterControllers> parameterControllers() {
        return Optional.empty();
    }

    /**
     * Timeline Parameter Controller groups effect ({@code CMvEffect_ParamCtrlGroups}) for
     * {@link AnimationTrackKind#LIVE2D_MODEL} and {@link AnimationTrackKind#MOC3} tracks
     * (Cubism Editor 5.2.00+).
     *
     * <p>On Cubism Editor 5.3.00+, each group entry additionally exposes its blend-weight curve
     * attribute projected via {@code CMvEffect_ParamCtrlGroups.findParamCtrlGroupBlendAttr}. On
     * Cubism Editor 5.0.00–5.1.03 or when this track has no {@code CMvEffect_ParamCtrlGroups}
     * effect, returns {@link Optional#empty()}.</p>
     *
     * @return optional Parameter Controller groups timeline effect projection
     */
    @CubismEditor(from = "5.2.00")
    default Optional<AnimationParamCtrlGroupsEffect> paramCtrlGroupsEffect() {
        return Optional.empty();
    }

    /**
     * Live2D parameter groups ({@code CMvEffect_Live2DParameter.getParameterGroupList()}) on this
     * track, in host order.
     *
     * <p>Populated for {@link AnimationTrackKind#LIVE2D_MODEL} and
     * {@link AnimationTrackKind#MOC3} tracks that carry a {@code CMvEffect_Live2DParameter} effect;
     * empty for other track kinds or when no groups exist.</p>
     *
     * @return immutable list of projected animation parameter groups
     */
    @CubismEditor(from = "5.0.00")
    default List<AnimationParameterGroup> parameterGroups() {
        return List.of();
    }

    /**
     * Native non-destructive visual-default frame-step attribute
     * ({@code CMvEffect_VisualDefault.getAttrFrameStep()}), if present on this track.
     *
     * <p>When present, the returned {@link AnimationAttribute} has
     * {@link AnimationAttributeKind#INTEGER} and stores per-keyframe integer step counts directly
     * on the host {@code CMvAttrI} without destructively resampling any float Bezier curves.
     * Compare with {@link AnimationKeyframeBatchOperation.ApplyFrameStep}, which destructively
     * resamples existing keyframes on a curve.</p>
     *
     * @return optional native visual-default frame-step attribute
     */
    @CubismEditor(from = "5.0.00")
    default Optional<AnimationAttribute> visualFrameStepAttribute() {
        return Optional.empty();
    }

    /**
     * Replaces or clears the native non-destructive visual-default frame-step attribute
     * ({@code CMvEffect_VisualDefault.setAttrFrameStep(CMvAttrI)}) on this track inside a host
     * undo transaction.
     *
     * <p>Passing {@code null} clears the visual-default frame-step attribute. Passing a non-null
     * attribute requires an {@link AnimationAttributeKind#INTEGER} attribute backed by a host
     * {@code CMvAttrI} instance. Float Bezier curves on this track are left untouched.</p>
     *
     * @param attribute replacement integer frame-step attribute, or {@code null} to clear
     * @throws IllegalArgumentException when {@code attribute} is non-null and not a host-backed
     *     {@link AnimationAttributeKind#INTEGER} attribute
     * @throws UnsupportedOperationException when this track has no
     *     {@code CMvEffect_VisualDefault} effect or writes are unavailable
     */
    @CubismEditor(from = "5.0.00")
    default void setVisualFrameStepAttribute(final AnimationAttribute attribute) {
        throw new UnsupportedOperationException(
                "Animation track visual frame-step writes are unavailable without exact verified host evidence.");
    }
}
