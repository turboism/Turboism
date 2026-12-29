package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * One animated attribute on an {@link AnimationTrack}: an effect slot that
 * carries a keyed value sequence.
 */
@CubismEditor
public interface AnimationAttribute {

    /**
     * Host attribute identifier, opaque and stable within the scene.
     *
     * @return the ID
     */
    String id();

    /**
     * Display name of the attribute.
     *
     * @return the name
     */
    String name();

    /**
     * Host-assigned guid string for this attribute.
     *
     * @return the guid
     */
    String guid();

    /**
     * Identifier of the effect that owns this attribute.
     *
     * @return the effect ID
     */
    String effectId();

    /**
     * The model parameter this attribute animates, when it belongs to the
     * track's Live2D parameter effect. Joined by the host's
     * {@code live2dParam_}-prefixed attribute id convention.
     *
     * @return an optional parameter ID
     */
    Optional<ParameterId> parameterId();

    /**
     * The model part whose opacity this attribute animates, when it belongs to the
     * track's Live2D part opacity effect. Joined by the host's
     * {@code live2DPartsOpacity_}-prefixed attribute id convention.
     *
     * @return the animated part identifier, if present
     */
    default Optional<PartId> partId() {
        return Optional.empty();
    }

    /**
     * The value kind this attribute carries (float, integer, or point).
     *
     * @return the kind
     */
    AnimationAttributeKind kind();

    /**
     * Whether the attribute is enabled on the timeline.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean active();

    /**
     * Whether the host allows editing this attribute's keys.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean editable();

    /**
     * Sets whether this attribute is enabled on the timeline in one host undo step.
     *
     * @param active {@code true} to enable the attribute
     * @throws UnsupportedOperationException when attribute flag writes lack exact verified host evidence
     */
    default void setActive(final boolean active) {
        throw unavailable("Animation attribute flag editing");
    }

    /**
     * Sets whether this attribute is unlocked for editing on the timeline in one host undo step.
     *
     * @param editable {@code true} to allow editing; {@code false} to freeze/lock the attribute
     * @throws UnsupportedOperationException when attribute flag writes lack exact verified host evidence
     */
    default void setEditable(final boolean editable) {
        throw unavailable("Animation attribute flag editing");
    }

    /**
     * Keyframes in frame order; empty when the attribute carries no keys.
     *
     * @return the keyframes
     */
    List<AnimationKeyframe> keyframes();

    /**
     * Inserts or overwrites a scalar keyframe on a {@link AnimationAttributeKind#FLOAT}
     * or {@link AnimationAttributeKind#INTEGER} attribute. The existing curve type is
     * kept when the key already exists on a float attribute.
     *
     * @throws IllegalArgumentException when the value is not finite or the
     *         attribute is not scalar
     * @throws UnsupportedOperationException when timeline writes lack exact
     *         verified host evidence
     * @param frame the frame
     * @param value the value
     */
    default void setKeyframe(final int frame, final double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("keyframe value must be finite");
        }
        throw unavailable("Animation attribute keyframe writing");
    }

    /**
     * Inserts or overwrites multiple scalar keyframes on a {@link AnimationAttributeKind#FLOAT}
     * or {@link AnimationAttributeKind#INTEGER} attribute in one host undo step.
     *
     * <p>The existing curve type is kept when a key already exists on a float attribute.
     * Implementations commit every entry inside a single native timeline transaction and return
     * the number of keyframes written.</p>
     *
     * @param keyframesByFrame ordered map from timeline frame index to finite scalar value
     * @return number of keyframes written
     * @throws NullPointerException when {@code keyframesByFrame} or any key/value is {@code null}
     * @throws IllegalArgumentException when any value is not finite or the attribute is not scalar
     * @throws UnsupportedOperationException when timeline writes lack exact verified host evidence
     */
    default int setKeyframes(final Map<Integer, Double> keyframesByFrame) {
        Objects.requireNonNull(keyframesByFrame, "keyframesByFrame");
        for (final Map.Entry<Integer, Double> entry : keyframesByFrame.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "frame");
            final Double value = Objects.requireNonNull(entry.getValue(), "value");
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("keyframe value must be finite");
            }
        }
        throw unavailable("Animation attribute keyframe writing");
    }

    /**
     * Inserts or overwrites a scalar keyframe with an explicit curve type on a
     * {@link AnimationAttributeKind#FLOAT} attribute.
     *
     * @param frame the frame
     * @param value the value
     * @param curveType the curve type
     */
    default void setKeyframe(final int frame, final double value, final AnimationCurveType curveType) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("keyframe value must be finite");
        }
        Objects.requireNonNull(curveType, "curveType");
        throw unavailable("Animation attribute keyframe writing");
    }

    /**
     * Inserts or overwrites a keyframe on a
     * {@link AnimationAttributeKind#POINT} attribute.
     *
     * @param frame the frame
     * @param x the x
     * @param y the y
     */
    default void setKeyframe(final int frame, final float x, final float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("keyframe coordinates must be finite");
        }
        throw unavailable("Animation attribute keyframe writing");
    }

    /**
     * Inserts or overwrites a keyframe on a {@link AnimationAttributeKind#POINT} attribute and sets
     * its spatial corner flag ({@code CPtTNS.setCorner$cubism}) in one host undo step.
     *
     * @param frame the frame
     * @param x finite X coordinate
     * @param y finite Y coordinate
     * @param corner {@code true} for a sharp spatial corner, {@code false} for a smooth path point
     * @throws IllegalArgumentException when coordinates are not finite or the attribute is not a point attribute
     * @throws UnsupportedOperationException when timeline writes lack exact verified host evidence
     */
    default void setKeyframe(final int frame, final float x, final float y, final boolean corner) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("keyframe coordinates must be finite");
        }
        throw unavailable("Animation attribute keyframe writing");
    }

    /**
     * Removes the keyframe at {@code frame}; absent keys are ignored.
     *
     * @param frame the frame
     */
    default void removeKeyframe(final int frame) {
        throw unavailable("Animation attribute keyframe removal");
    }

    /**
     * Shifts every keyframe by {@code frameDelta} frames in one undo step.
     * Curve types and stored bezier handles move with their keys. Returns the
     * number of keys moved.
     *
     * @param frameDelta the frame delta
     * @return the resulting {@code int}
     */
    default int offsetKeyframes(final int frameDelta) {
        throw unavailable("Animation attribute keyframe offset");
    }

    /**
     * Rescales every keyframe position around {@code originFrame} in one undo
     * step: {@code frame' = origin + round((frame - origin) * factor)}. Keys
     * that collide on a target frame collapse in insertion order. Returns the
     * number of source keys processed.
     *
     * @param factor the factor
     * @param originFrame the origin frame
     * @return the scale keyframe times
     */
    default int scaleKeyframeTimes(final double factor, final int originFrame) {
        if (!Double.isFinite(factor) || factor <= 0.0) {
            throw new IllegalArgumentException("scale factor must be positive and finite");
        }
        throw unavailable("Animation attribute keyframe scaling");
    }

    /**
     * Rounds every keyframe position onto the {@code stepFrames} grid in one
     * undo step. Colliding keys collapse in insertion order. Returns the number
     * of source keys processed.
     *
     * @param stepFrames the step frames
     * @return the quantize keyframes
     */
    default int quantizeKeyframes(final int stepFrames) {
        if (stepFrames <= 0) {
            throw new IllegalArgumentException("step must be positive");
        }
        throw unavailable("Animation attribute keyframe quantization");
    }

    /**
     * Copies every keyframe (value, curve type, stored bezier handles) from
     * {@code source} onto this attribute in one undo step. Both attributes must
     * share the same {@link AnimationAttributeKind}. When {@code replace} is
     * true the target's existing keys are removed first. Returns the number of
     * keys copied.
     *
     * @param source the source
     * @param replace the replace
     * @return the copy keyframes from
     */
    default int copyKeyframesFrom(final AnimationAttribute source, final boolean replace) {
        Objects.requireNonNull(source, "source");
        throw unavailable("Animation attribute keyframe copying");
    }

    /**
     * Applies {@code curveType} to every keyframe on this
     * {@link AnimationAttributeKind#FLOAT} attribute in one undo step. Returns
     * the number of keys retargeted.
     *
     * @param curveType the curve type
     * @return the apply curve type
     */
    default int applyCurveType(final AnimationCurveType curveType) {
        Objects.requireNonNull(curveType, "curveType");
        throw unavailable("Animation attribute curve type assignment");
    }

    /**
     * Applies {@code curveType} to every keyframe whose frame lies inside
     * {@code [fromFrame, toFrame]} in one undo step. Returns the number of keys
     * retargeted.
     *
     * @param curveType the curve type
     * @param fromFrame the from frame
     * @param toFrame the to frame
     * @return the apply curve type
     */
    default int applyCurveType(final AnimationCurveType curveType, final int fromFrame, final int toFrame) {
        Objects.requireNonNull(curveType, "curveType");
        if (fromFrame > toFrame) {
            throw new IllegalArgumentException("fromFrame must be <= toFrame");
        }
        throw unavailable("Animation attribute curve type assignment");
    }

    /**
     * Writes a keyframe at {@code frame} holding the parameter's current
     * evaluated value — recording-style input from preview adjustments. Only
     * {@link AnimationAttributeKind#FLOAT} attributes joined to a model
     * parameter can record.
     *
     * @throws IllegalStateException when the attribute has no parameter
     *         binding or the scene has no live instance
     * @throws UnsupportedOperationException when evaluated-value recording
     *         lacks exact verified host evidence
     * @param frame the frame
     * @param curveType the curve type
     */
    default void recordKeyframe(final int frame, final AnimationCurveType curveType) {
        Objects.requireNonNull(curveType, "curveType");
        throw unavailable("Animation attribute evaluated-value recording");
    }

    /**
     * Bakes the parameter's evaluated values into keyframes over
     * {@code [fromFrame, toFrame]} stepping by {@code stepFrames}, in one undo
     * step. Each step positions the scene instance at the frame, evaluates the
     * track tree (physics and paramCtrl included), and writes the resulting
     * parameter value. Returns the number of keys written.
     *
     * @throws IllegalArgumentException when the range is inverted or the step
     *         is not positive
     * @throws IllegalStateException when the attribute has no parameter
     *         binding or the scene has no live instance
     * @throws UnsupportedOperationException when evaluated baking lacks exact
     *         verified host evidence
     * @param fromFrame the from frame
     * @param toFrame the to frame
     * @param stepFrames the step frames
     * @param curveType the curve type
     * @return the bake evaluated
     */
    default int bakeEvaluated(
            final int fromFrame, final int toFrame, final int stepFrames, final AnimationCurveType curveType) {
        Objects.requireNonNull(curveType, "curveType");
        if (fromFrame > toFrame) {
            throw new IllegalArgumentException("fromFrame must be <= toFrame");
        }
        if (stepFrames <= 0) {
            throw new IllegalArgumentException("step must be positive");
        }
        throw unavailable("Animation attribute evaluated baking");
    }

    /**
     * Updates the incoming and/or outgoing Bezier control handles of the
     * keyframe at {@code frame} on a {@link AnimationAttributeKind#FLOAT}
     * attribute in one host undo step. A {@code null} handle argument leaves
     * that side unchanged; at least one handle must be non-null.
     *
     * @throws IllegalArgumentException when both handles are {@code null} or
     *         the attribute is not a float attribute
     * @throws IllegalStateException when no keyframe or Bezier point exists at
     *         {@code frame}
     * @throws UnsupportedOperationException when Bezier handle writes lack
     *         exact verified host evidence
     * @param frame the frame
     * @param inHandle the in handle
     * @param outHandle the out handle
     */
    default void setBezierHandles(
            final int frame, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
        if (inHandle == null && outHandle == null) {
            throw new IllegalArgumentException("at least one bezier handle must be non-null");
        }
        throw unavailable("Animation attribute bezier handle editing");
    }

    /**
     * Updates the incoming Bezier control handle of the keyframe at
     * {@code frame} in one host undo step.
     *
     * @param frame the frame
     * @param handle the handle
     */
    default void setInHandle(final int frame, final AnimationBezierHandle handle) {
        setBezierHandles(frame, Objects.requireNonNull(handle, "handle"), null);
    }

    /**
     * Updates the outgoing Bezier control handle of the keyframe at
     * {@code frame} in one host undo step.
     *
     * @param frame the frame
     * @param handle the handle
     */
    default void setOutHandle(final int frame, final AnimationBezierHandle handle) {
        setBezierHandles(frame, null, Objects.requireNonNull(handle, "handle"));
    }

    /**
     * Sets whether the Bezier smooth-handle lock ({@code CBezierPt.setForceFixSmoothHandle}) is
     * enabled on the keyframe at {@code frame} of a {@link AnimationAttributeKind#FLOAT} attribute
     * in one host undo step.
     *
     * @param frame timeline frame index of the existing keyframe
     * @param forceFixSmoothHandle {@code true} to lock smooth handles collinear
     * @throws IllegalArgumentException when the attribute is not a float attribute or no keyframe exists at {@code frame}
     * @throws IllegalStateException when the attribute is not writable or its sequence is not mutable
     * @throws UnsupportedOperationException when Bezier smooth-handle lock writes lack exact verified host evidence
     */
    default void setForceFixSmoothHandle(final int frame, final boolean forceFixSmoothHandle) {
        throw unavailable("Animation attribute bezier smooth handle lock editing");
    }

    /**
     * Sets whether the spatial corner flag ({@code CPtTNS.setCorner$cubism}) is enabled on the
     * existing keyframe at {@code frame} of a {@link AnimationAttributeKind#POINT} attribute in
     * one host undo step.
     *
     * @param frame timeline frame index of the existing keyframe
     * @param corner {@code true} for a sharp spatial corner, {@code false} for a smooth path point
     * @throws IllegalArgumentException when the attribute is not a point attribute
     * @throws IllegalStateException when no keyframe exists at {@code frame} or the attribute is not writable
     * @throws UnsupportedOperationException when point corner writes lack exact verified host evidence
     */
    default void setPointCorner(final int frame, final boolean corner) {
        throw unavailable("Animation attribute point corner editing");
    }

    /**
     * Native fade-in duration stored on this attribute via {@code ICMvAttr} option
     * {@code OPTION_KEY_FADE_IN_MSEC}, in milliseconds.
     *
     * @return fade-in duration in milliseconds when explicitly set on this attribute, or empty otherwise
     */
    default OptionalInt fadeInMillis() {
        return OptionalInt.empty();
    }

    /**
     * Native fade-out duration stored on this attribute via {@code ICMvAttr} option
     * {@code OPTION_KEY_FADE_OUT_MSEC}, in milliseconds.
     *
     * @return fade-out duration in milliseconds when explicitly set on this attribute, or empty otherwise
     */
    default OptionalInt fadeOutMillis() {
        return OptionalInt.empty();
    }

    /**
     * Updates or clears this attribute's native fade-in and fade-out durations (in milliseconds) in
     * one host undo step. Passing {@link OptionalInt#empty()} clears the corresponding option key.
     *
     * @param fadeInMillis optional non-negative fade-in duration in milliseconds
     * @param fadeOutMillis optional non-negative fade-out duration in milliseconds
     * @throws NullPointerException when either optional is {@code null}
     * @throws IllegalArgumentException when either duration is negative
     * @throws UnsupportedOperationException when native fade writes lack exact verified host evidence
     */
    default void setFadeMillis(final OptionalInt fadeInMillis, final OptionalInt fadeOutMillis) {
        Objects.requireNonNull(fadeInMillis, "fadeInMillis");
        Objects.requireNonNull(fadeOutMillis, "fadeOutMillis");
        if (fadeInMillis.isPresent() && fadeInMillis.getAsInt() < 0) {
            throw new IllegalArgumentException("fadeInMillis must be >= 0");
        }
        if (fadeOutMillis.isPresent() && fadeOutMillis.getAsInt() < 0) {
            throw new IllegalArgumentException("fadeOutMillis must be >= 0");
        }
        throw unavailable("Animation attribute fade editing");
    }

    /**
     * Updates or clears this attribute's native fade-in duration (in milliseconds) in one host undo
     * step, preserving the current fade-out setting.
     *
     * @param fadeInMillis optional non-negative fade-in duration in milliseconds
     * @throws NullPointerException when {@code fadeInMillis} is {@code null}
     * @throws IllegalArgumentException when {@code fadeInMillis} is negative
     * @throws UnsupportedOperationException when native fade writes lack exact verified host evidence
     */
    default void setFadeInMillis(final OptionalInt fadeInMillis) {
        Objects.requireNonNull(fadeInMillis, "fadeInMillis");
        if (fadeInMillis.isPresent() && fadeInMillis.getAsInt() < 0) {
            throw new IllegalArgumentException("fadeInMillis must be >= 0");
        }
        setFadeMillis(fadeInMillis, fadeOutMillis());
    }

    /**
     * Updates or clears this attribute's native fade-out duration (in milliseconds) in one host
     * undo step, preserving the current fade-in setting.
     *
     * @param fadeOutMillis optional non-negative fade-out duration in milliseconds
     * @throws NullPointerException when {@code fadeOutMillis} is {@code null}
     * @throws IllegalArgumentException when {@code fadeOutMillis} is negative
     * @throws UnsupportedOperationException when native fade writes lack exact verified host evidence
     */
    default void setFadeOutMillis(final OptionalInt fadeOutMillis) {
        Objects.requireNonNull(fadeOutMillis, "fadeOutMillis");
        if (fadeOutMillis.isPresent() && fadeOutMillis.getAsInt() < 0) {
            throw new IllegalArgumentException("fadeOutMillis must be >= 0");
        }
        setFadeMillis(fadeInMillis(), fadeOutMillis);
    }

    /**
     * Queries pre-write editing capabilities for this attribute's curve intervals based on its
     * {@link #kind()}, {@link #active()}, {@link #editable()}, and host sequence mutability.
     *
     * @return pre-write interval capability descriptor for this attribute
     */
    default AnimationIntervalCapabilities intervalCapabilities() {
        return AnimationIntervalCapabilities.evaluate(
                kind(), active(), editable(), kind() == AnimationAttributeKind.FLOAT);
    }

    /**
     * Queries pre-write editing capabilities for the specific interval {@code [startFrame, endFrame]}
     * on this attribute.
     *
     * @param startFrame interval start frame
     * @param endFrame interval end frame
     * @return pre-write interval capability descriptor for {@code [startFrame, endFrame]}
     */
    default AnimationIntervalCapabilities intervalCapabilities(final int startFrame, final int endFrame) {
        return AnimationIntervalCapabilities.evaluateInterval(
                kind(), active(), editable(), kind() == AnimationAttributeKind.FLOAT, startFrame, endFrame);
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable without exact verified host evidence.");
    }
}
