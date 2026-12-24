package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Summary of applying an {@link AnimationTemplate} to an {@link AnimationScene}.
 *
 * @param matchedAttributes number of target attributes matched by template rows
 * @param writtenKeyframes total number of keyframes written across matched attributes
 * @param unmatchedAttributeIds template row attribute identifiers that had no matching attribute in the target scope
 */
@CubismEditor
public record AnimationTemplateApplyResult(
        int matchedAttributes, int writtenKeyframes, List<String> unmatchedAttributeIds) {

    /**
     * Validates and defensively copies the template apply result fields.
     *
     * @param matchedAttributes number of target attributes matched by template rows
     * @param writtenKeyframes total number of keyframes written across matched attributes
     * @param unmatchedAttributeIds template row attribute identifiers that had no matching attribute in the target scope
     */
    public AnimationTemplateApplyResult {
        if (matchedAttributes < 0) {
            throw new IllegalArgumentException("matchedAttributes must be >= 0");
        }
        if (writtenKeyframes < 0) {
            throw new IllegalArgumentException("writtenKeyframes must be >= 0");
        }
        Objects.requireNonNull(unmatchedAttributeIds, "unmatchedAttributeIds");
        unmatchedAttributeIds = List.copyOf(unmatchedAttributeIds);
    }
}
