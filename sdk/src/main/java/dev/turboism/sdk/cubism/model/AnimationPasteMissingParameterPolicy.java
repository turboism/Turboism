package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Policy controlling how {@link AnimationScene#pasteKeysWithCurves(AnimationBezierKeyPasteRequest)}
 * and {@link AnimationCurveTools#planBezierKeyPaste(AnimationBezierKeyPastePlanRequest)} handle
 * missing or inactive {@code live2dParam_} attributes on {@link AnimationTrackKind#LIVE2D_MODEL}
 * tracks.
 */
@CubismEditor
public enum AnimationPasteMissingParameterPolicy {
    /**
     * Automatically create (when missing) or activate (when inactive) the parameter attribute if
     * the target model defines that parameter; reject the paste with
     * {@link AnimationTimelineEditIssue.EditIssueCode#PARAMETER_NOT_DEFINED} if the target model does not
     * define the parameter.
     */
    AUTO_CREATE_OR_ACTIVATE,
    /**
     * Automatically create or activate the parameter attribute when the target model defines it;
     * skip entries for parameters not defined on the target model and report them in
     * {@code unmatchedParameters}.
     */
    SKIP_UNDEFINED_PARAMETER,
    /**
     * Do not automatically create or activate missing attributes; fail preflight validation when
     * a target attribute is absent.
     */
    FAIL_ON_MISSING_ATTRIBUTE
}
