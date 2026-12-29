package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable operation submitted to {@link AnimationScene#applyKeyframeBatch(java.util.List)} for
 * atomic multi-track execution inside one host Undo transaction.
 */
@CubismEditor
public sealed interface AnimationKeyframeBatchOperation
        permits AnimationKeyframeBatchOperation.SetScalar,
                AnimationKeyframeBatchOperation.SetPoint,
                AnimationKeyframeBatchOperation.SetPointCorner,
                AnimationKeyframeBatchOperation.RemoveKeyframe,
                AnimationKeyframeBatchOperation.SetCurveType,
                AnimationKeyframeBatchOperation.SetBezierHandles,
                AnimationKeyframeBatchOperation.SetForceFixSmoothHandle,
                AnimationKeyframeBatchOperation.ApplyEasingPreset,
                AnimationKeyframeBatchOperation.TidyHandles,
                AnimationKeyframeBatchOperation.ApplyFrameStep,
                AnimationKeyframeBatchOperation.CloseLoop {

    /**
     * Target {@link AnimationAttribute#guid()} within the scene.
     *
     * @return non-blank attribute guid
     */
    String attributeGuid();

    /**
     * Inserts or overwrites a scalar keyframe on a {@link AnimationAttributeKind#FLOAT} or
     * {@link AnimationAttributeKind#INTEGER} attribute.
     *
     * @param attributeGuid target attribute guid
     * @param frame timeline frame index
     * @param value finite scalar value
     * @param curveType optional outgoing curve type (allowed only on {@link AnimationAttributeKind#FLOAT})
     */
    @CubismEditor
    record SetScalar(String attributeGuid, int frame, double value, Optional<AnimationCurveType> curveType)
            implements AnimationKeyframeBatchOperation {

        /**
         * Validates scalar keyframe operation parameters.
         *
         * @param attributeGuid non-blank attribute guid
         * @param frame timeline frame index
         * @param value finite scalar value
         * @param curveType non-null optional curve type
         */
        public SetScalar {
            requireNonBlank(attributeGuid, "attributeGuid");
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("keyframe value must be finite");
            }
            Objects.requireNonNull(curveType, "curveType");
        }
    }

    /**
     * Inserts or overwrites a two-dimensional point keyframe on a
     * {@link AnimationAttributeKind#POINT} attribute, optionally setting its spatial corner flag.
     *
     * @param attributeGuid target attribute guid
     * @param frame timeline frame index
     * @param x finite X coordinate
     * @param y finite Y coordinate
     * @param pointCorner optional spatial corner flag ({@code CPtTNS.setCorner$cubism}); when
     *        empty, existing keyframe corner state is preserved and new keyframes keep host default
     */
    @CubismEditor
    record SetPoint(String attributeGuid, int frame, float x, float y, Optional<Boolean> pointCorner)
            implements AnimationKeyframeBatchOperation {

        /**
         * Validates point keyframe operation parameters.
         *
         * @param attributeGuid non-blank attribute guid
         * @param frame timeline frame index
         * @param x finite X coordinate
         * @param y finite Y coordinate
         * @param pointCorner non-null optional spatial corner flag
         */
        public SetPoint {
            requireNonBlank(attributeGuid, "attributeGuid");
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                throw new IllegalArgumentException("keyframe coordinates must be finite");
            }
            Objects.requireNonNull(pointCorner, "pointCorner");
        }

        /**
         * Creates a point keyframe operation without an explicit spatial corner override.
         *
         * @param attributeGuid non-blank attribute guid
         * @param frame timeline frame index
         * @param x finite X coordinate
         * @param y finite Y coordinate
         */
        public SetPoint(final String attributeGuid, final int frame, final float x, final float y) {
            this(attributeGuid, frame, x, y, Optional.empty());
        }
    }

    /**
     * Sets the spatial corner flag ({@code CPtTNS.setCorner$cubism}) on an existing keyframe of a
     * {@link AnimationAttributeKind#POINT} attribute.
     *
     * @param attributeGuid target attribute guid
     * @param frame timeline frame index of the existing keyframe
     * @param corner {@code true} for a sharp spatial corner, {@code false} for a smooth path point
     */
    @CubismEditor
    record SetPointCorner(String attributeGuid, int frame, boolean corner) implements AnimationKeyframeBatchOperation {

        /**
         * Validates point corner update parameters.
         *
         * @param attributeGuid non-blank attribute guid
         * @param frame timeline frame index
         * @param corner spatial corner flag
         */
        public SetPointCorner {
            requireNonBlank(attributeGuid, "attributeGuid");
        }
    }

    /**
     * Removes the keyframe at {@code frame}; absent keys are ignored.
     *
     * @param attributeGuid target attribute guid
     * @param frame timeline frame index to remove
     */
    @CubismEditor
    record RemoveKeyframe(String attributeGuid, int frame) implements AnimationKeyframeBatchOperation {

        /**
         * Validates keyframe removal parameters.
         *
         * @param attributeGuid non-blank attribute guid
         * @param frame timeline frame index
         */
        public RemoveKeyframe {
            requireNonBlank(attributeGuid, "attributeGuid");
        }
    }

    /**
     * Sets the outgoing interpolation curve type for an existing keyframe on a
     * {@link AnimationAttributeKind#FLOAT} attribute.
     *
     * @param attributeGuid target attribute guid
     * @param frame timeline frame index of the existing keyframe
     * @param curveType outgoing curve type to apply
     */
    @CubismEditor
    record SetCurveType(String attributeGuid, int frame, AnimationCurveType curveType)
            implements AnimationKeyframeBatchOperation {

        /**
         * Validates curve type assignment parameters.
         *
         * @param attributeGuid non-blank attribute guid
         * @param frame timeline frame index
         * @param curveType non-null curve type
         */
        public SetCurveType {
            requireNonBlank(attributeGuid, "attributeGuid");
            Objects.requireNonNull(curveType, "curveType");
        }
    }

    /**
     * Updates incoming and/or outgoing Bezier control handles on an existing keyframe of a
     * {@link AnimationAttributeKind#FLOAT} attribute.
     *
     * @param attributeGuid target attribute guid
     * @param frame timeline frame index of the existing keyframe
     * @param inHandle optional incoming handle update
     * @param outHandle optional outgoing handle update
     */
    @CubismEditor
    record SetBezierHandles(
            String attributeGuid,
            int frame,
            Optional<AnimationBezierHandle> inHandle,
            Optional<AnimationBezierHandle> outHandle)
            implements AnimationKeyframeBatchOperation {

        /**
         * Validates Bezier handle update parameters.
         *
         * @param attributeGuid non-blank attribute guid
         * @param frame timeline frame index
         * @param inHandle non-null optional incoming handle
         * @param outHandle non-null optional outgoing handle
         */
        public SetBezierHandles {
            requireNonBlank(attributeGuid, "attributeGuid");
            Objects.requireNonNull(inHandle, "inHandle");
            Objects.requireNonNull(outHandle, "outHandle");
            if (inHandle.isEmpty() && outHandle.isEmpty()) {
                throw new IllegalArgumentException("at least one of inHandle or outHandle must be present");
            }
        }
    }

    /**
     * Sets whether the Bezier smooth-handle lock ({@code CBezierPt.setForceFixSmoothHandle}) is
     * enabled on an existing keyframe of a {@link AnimationAttributeKind#FLOAT} attribute.
     *
     * @param attributeGuid target attribute guid
     * @param frame timeline frame index of the existing keyframe
     * @param forceFixSmoothHandle {@code true} to lock smooth handles collinear
     */
    @CubismEditor
    record SetForceFixSmoothHandle(String attributeGuid, int frame, boolean forceFixSmoothHandle)
            implements AnimationKeyframeBatchOperation {

        /**
         * Validates Bezier smooth-handle lock update parameters.
         *
         * @param attributeGuid non-blank attribute guid
         * @param frame timeline frame index
         * @param forceFixSmoothHandle smooth-handle lock flag
         */
        public SetForceFixSmoothHandle {
            requireNonBlank(attributeGuid, "attributeGuid");
        }
    }

    /**
     * Applies a named {@link AnimationEasingPreset} onto the interval {@code [startFrame, endFrame]}
     * of a {@link AnimationAttributeKind#FLOAT} attribute, setting {@code startFrame}'s curve type
     * to {@link AnimationCurveType#BEZIER} and writing the mapped outgoing/incoming handles.
     *
     * @param attributeGuid target attribute guid
     * @param startFrame interval start keyframe index
     * @param endFrame interval end keyframe index ({@code > startFrame})
     * @param preset easing preset to apply
     */
    @CubismEditor
    record ApplyEasingPreset(String attributeGuid, int startFrame, int endFrame, AnimationEasingPreset preset)
            implements AnimationKeyframeBatchOperation {

        /**
         * Validates easing preset operation parameters.
         *
         * @param attributeGuid non-blank attribute guid
         * @param startFrame interval start keyframe index
         * @param endFrame interval end keyframe index
         * @param preset non-null easing preset
         */
        public ApplyEasingPreset {
            requireNonBlank(attributeGuid, "attributeGuid");
            if (startFrame >= endFrame) {
                throw new IllegalArgumentException(
                        "startFrame (" + startFrame + ") must be strictly less than endFrame (" + endFrame + ")");
            }
            Objects.requireNonNull(preset, "preset");
        }
    }

    /**
     * Clamps out-of-range Bezier handles on the interval {@code [startFrame, endFrame]} of a
     * {@link AnimationAttributeKind#FLOAT} attribute so the segment stays time-monotonic.
     *
     * @param attributeGuid target attribute guid
     * @param startFrame interval start keyframe index
     * @param endFrame interval end keyframe index ({@code > startFrame})
     */
    @CubismEditor
    record TidyHandles(String attributeGuid, int startFrame, int endFrame) implements AnimationKeyframeBatchOperation {

        /**
         * Validates handle tidying parameters.
         *
         * @param attributeGuid non-blank attribute guid
         * @param startFrame interval start keyframe index
         * @param endFrame interval end keyframe index
         */
        public TidyHandles {
            requireNonBlank(attributeGuid, "attributeGuid");
            if (startFrame >= endFrame) {
                throw new IllegalArgumentException(
                        "startFrame (" + startFrame + ") must be strictly less than endFrame (" + endFrame + ")");
            }
        }
    }

    /**
     * Destructively samples the underlying float interpolation curve on {@code [startFrame, endFrame)}
     * every {@code stepFrames} frames ({@code >= 2}) and overwrites keyframes with native
     * {@link AnimationCurveType#STEP} keyframes.
     *
     * <p><strong>Destructive vs. native non-destructive frame stepping:</strong> This batch operation
     * bakes sampled values directly into the float parameter curve, replacing existing Bezier
     * segments in {@code [startFrame, endFrame)}. For non-destructive frame stepping (コマ打ち) that
     * preserves original float Bezier curves and integrates with Cubism's native
     * {@code UndoAddOrRemove_StepFrame} undo step, use
     * {@link AnimationParameterGroup#getOrCreateFrameStepAttribute()} or
     * {@link AnimationTrack#visualFrameStepAttribute()} instead.</p>
     *
     * @param attributeGuid target attribute guid
     * @param startFrame interval start keyframe index
     * @param endFrame interval end keyframe index ({@code > startFrame})
     * @param stepFrames stepping stride in frames ({@code >= 2})
     */
    @CubismEditor
    record ApplyFrameStep(String attributeGuid, int startFrame, int endFrame, int stepFrames)
            implements AnimationKeyframeBatchOperation {

        /**
         * Validates frame-step operation parameters.
         *
         * @param attributeGuid non-blank attribute guid
         * @param startFrame interval start keyframe index
         * @param endFrame interval end keyframe index
         * @param stepFrames stepping stride ({@code >= 2})
         */
        public ApplyFrameStep {
            requireNonBlank(attributeGuid, "attributeGuid");
            if (startFrame >= endFrame) {
                throw new IllegalArgumentException(
                        "startFrame (" + startFrame + ") must be strictly less than endFrame (" + endFrame + ")");
            }
            if (stepFrames < 2) {
                throw new IllegalArgumentException("stepFrames must be >= 2, got " + stepFrames);
            }
        }
    }

    /**
     * Closes an animation loop on {@code [startFrame, endFrame]} by unifying boundary values for
     * {@link AnimationAttributeKind#FLOAT}, {@link AnimationAttributeKind#INTEGER}, or
     * {@link AnimationAttributeKind#POINT} attributes according to {@code anchor} and, when
     * {@code alignTangents} is {@code true} on {@link AnimationAttributeKind#FLOAT} attributes with
     * {@link AnimationCurveType#BEZIER} or {@link AnimationCurveType#SMOOTH} segments, aligning the
     * outgoing start handle and incoming end handle to a shared C1 tangent slope.
     *
     * @param attributeGuid target attribute guid
     * @param startFrame inclusive loop start frame ({@code < endFrame})
     * @param endFrame inclusive loop end frame ({@code > startFrame})
     * @param anchor boundary anchoring strategy
     * @param alignTangents {@code true} to align cross-seam C1 Bezier handles on float curves
     */
    @CubismEditor
    record CloseLoop(
            String attributeGuid,
            int startFrame,
            int endFrame,
            AnimationCurveTools.LoopAnchor anchor,
            boolean alignTangents)
            implements AnimationKeyframeBatchOperation {

        /**
         * Validates loop closure operation parameters.
         *
         * @param attributeGuid non-blank attribute guid
         * @param startFrame loop start frame ({@code < endFrame})
         * @param endFrame loop end frame ({@code > startFrame})
         * @param anchor non-null boundary anchoring strategy
         * @param alignTangents whether to align cross-seam C1 Bezier handles
         */
        public CloseLoop {
            requireNonBlank(attributeGuid, "attributeGuid");
            if (startFrame >= endFrame) {
                throw new IllegalArgumentException(
                        "startFrame (" + startFrame + ") must be strictly less than endFrame (" + endFrame + ")");
            }
            Objects.requireNonNull(anchor, "anchor");
        }

        /**
         * Creates a loop closure operation with C1 tangent alignment enabled.
         *
         * @param attributeGuid non-blank attribute guid
         * @param startFrame loop start frame ({@code < endFrame})
         * @param endFrame loop end frame ({@code > startFrame})
         * @param anchor non-null boundary anchoring strategy
         */
        public CloseLoop(
                final String attributeGuid,
                final int startFrame,
                final int endFrame,
                final AnimationCurveTools.LoopAnchor anchor) {
            this(attributeGuid, startFrame, endFrame, anchor, true);
        }
    }

    private static void requireNonBlank(final String value, final String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must be non-blank");
        }
    }
}
