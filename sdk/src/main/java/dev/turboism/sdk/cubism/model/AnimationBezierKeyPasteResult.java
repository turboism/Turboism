package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Summary returned by {@link AnimationScene#pasteKeysWithCurves(AnimationBezierKeyPasteRequest)}.
 *
 * @param offsetFrame applied frame offset
 * @param affectedAttributes count of attributes written
 * @param writtenKeyframes total count of keyframes written
 * @param createdAttributes count of missing {@code live2dParam_} attributes auto-created
 * @param activatedAttributes count of inactive attributes activated
 * @param unmatchedParameters parameters skipped under {@link AnimationPasteMissingParameterPolicy#SKIP_UNDEFINED_PARAMETER}
 */
@CubismEditor
public record AnimationBezierKeyPasteResult(
        int offsetFrame,
        int affectedAttributes,
        int writtenKeyframes,
        int createdAttributes,
        int activatedAttributes,
        List<AnimationBezierKeyPastePlan.UnmatchedParameter> unmatchedParameters) {

    /**
     * Validates and copies result fields.
     *
     * @param offsetFrame applied frame offset
     * @param affectedAttributes count of attributes written
     * @param writtenKeyframes total count of keyframes written
     * @param createdAttributes count of missing {@code live2dParam_} attributes auto-created
     * @param activatedAttributes count of inactive attributes activated
     * @param unmatchedParameters parameters skipped under {@link AnimationPasteMissingParameterPolicy#SKIP_UNDEFINED_PARAMETER}
     */
    public AnimationBezierKeyPasteResult {
        if (affectedAttributes < 0 || writtenKeyframes < 0 || createdAttributes < 0 || activatedAttributes < 0) {
            throw new IllegalArgumentException("counts must be non-negative");
        }
        Objects.requireNonNull(unmatchedParameters, "unmatchedParameters");
        unmatchedParameters = List.copyOf(unmatchedParameters);
    }
}
