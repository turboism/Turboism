package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Pre-write capability metadata describing which curve, easing preset, frame-step, and Bezier
 * handle operations an {@link AnimationAttribute} (or a specific interval on it) supports.
 *
 * @param supportsInterpolation whether per-keyframe interpolation curve types can be written
 * @param supportsEasingPreset whether {@link AnimationEasingPreset} can be applied to intervals
 * @param supportsFrameStep whether frame-stepped {@link AnimationCurveType#STEP} sampling is supported
 * @param supportsHandleTools whether Bezier handle edits and handle tidying are supported
 * @param readOnlyReason optional human-readable explanation when editing is unsupported or restricted
 */
@CubismEditor
public record AnimationIntervalCapabilities(
        boolean supportsInterpolation,
        boolean supportsEasingPreset,
        boolean supportsFrameStep,
        boolean supportsHandleTools,
        Optional<String> readOnlyReason) {

    /**
     * Validates that {@code readOnlyReason} is non-null.
     *
     * @param supportsInterpolation whether per-keyframe interpolation curve types can be written
     * @param supportsEasingPreset whether easing presets can be applied
     * @param supportsFrameStep whether frame stepping is supported
     * @param supportsHandleTools whether Bezier handle tools are supported
     * @param readOnlyReason optional reason explaining why editing is unavailable
     */
    public AnimationIntervalCapabilities {
        Objects.requireNonNull(readOnlyReason, "readOnlyReason");
    }

    /**
     * Computes interval capabilities for an attribute from its kind, active/editable flags, and
     * whether its underlying host sequence is mutable.
     *
     * @param kind attribute value kind
     * @param active whether the attribute is active on the timeline
     * @param editable whether the attribute is unlocked for editing
     * @param mutableSequence whether the attribute exposes a mutable Bezier/curve sequence
     * @return computed capability descriptor
     * @throws NullPointerException when {@code kind} is {@code null}
     */
    public static AnimationIntervalCapabilities evaluate(
            final AnimationAttributeKind kind,
            final boolean active,
            final boolean editable,
            final boolean mutableSequence) {
        Objects.requireNonNull(kind, "kind");
        if (!editable) {
            return unsupported("Attribute is read-only (editable=false).");
        }
        if (!active) {
            return unsupported("Attribute is inactive (active=false).");
        }
        return switch (kind) {
            case FLOAT ->
                mutableSequence
                        ? new AnimationIntervalCapabilities(true, true, true, true, Optional.empty())
                        : unsupported("Float attribute does not expose a mutable curve sequence.");
            case INTEGER -> unsupported("Integer attributes do not support curve interpolation or Bezier handles.");
            case POINT -> unsupported("Point attributes do not support scalar curve interpolation or Bezier handles.");
            case OTHER -> unsupported("Attribute kind OTHER does not support curve authoring.");
        };
    }

    /**
     * Computes interval capabilities for a specific frame range {@code [startFrame, endFrame]} on an
     * attribute.
     *
     * @param kind attribute value kind
     * @param active whether the attribute is active on the timeline
     * @param editable whether the attribute is unlocked for editing
     * @param mutableSequence whether the attribute exposes a mutable Bezier/curve sequence
     * @param startFrame interval start frame
     * @param endFrame interval end frame
     * @return computed capability descriptor
     * @throws NullPointerException when {@code kind} is {@code null}
     */
    public static AnimationIntervalCapabilities evaluateInterval(
            final AnimationAttributeKind kind,
            final boolean active,
            final boolean editable,
            final boolean mutableSequence,
            final int startFrame,
            final int endFrame) {
        final AnimationIntervalCapabilities base = evaluate(kind, active, editable, mutableSequence);
        if (base.readOnlyReason().isPresent()) {
            return base;
        }
        if (startFrame >= endFrame) {
            return unsupported("Invalid interval: startFrame (" + startFrame + ") must be strictly less than endFrame ("
                    + endFrame + ").");
        }
        return base;
    }

    private static AnimationIntervalCapabilities unsupported(final String reason) {
        return new AnimationIntervalCapabilities(false, false, false, false, Optional.of(reason));
    }
}
