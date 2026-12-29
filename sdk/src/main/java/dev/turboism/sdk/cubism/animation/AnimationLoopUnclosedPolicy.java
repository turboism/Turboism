package dev.turboism.sdk.cubism.animation;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;

/**
 * Policy controlling how {@link AnimationCurveTools#planCyclicPhaseOffset(AnimationCyclicPhaseOffsetPlanRequest)}
 * handles a target attribute whose evaluated values at {@code loopStartFrame} and
 * {@code loopEndFrame} do not match within {@link AnimationCurveTools#DEFAULT_LOOP_VALUE_TOLERANCE}.
 */
@CubismEditor
public enum AnimationLoopUnclosedPolicy {
    /**
     * Reject the unclosed attribute with an {@link AnimationTimelineEditIssue.EditIssueCode#LOOP_NOT_CLOSED}
     * preflight diagnostic before opening any write transaction.
     */
    FAIL,
    /**
     * Close the loop seam deterministically via
     * {@link AnimationCurveTools#closeScalarLoop(java.util.List, int, int, AnimationCurveTools.LoopAnchor, boolean)}
     * before performing cyclic phase wrapping.
     */
    AUTO_CLOSE
}
