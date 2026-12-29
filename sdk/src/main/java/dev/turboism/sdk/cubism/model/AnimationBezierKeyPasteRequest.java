package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Scene-level request for {@link AnimationScene#pasteKeysWithCurves(AnimationBezierKeyPasteRequest)}
 * and {@link AnimationScene#planBezierKeyPaste(AnimationBezierKeyPasteRequest)}.
 *
 * @param entries keyframe entries to paste with optional incoming Bezier segments or easing presets
 * @param offsetFrame signed frame offset added to every entry's {@code sourceFrame}
 * @param replaceExistingInRange when {@code true}, clears existing keys within each attribute's pasted {@code [minTargetFrame, maxTargetFrame]} range
 * @param missingParameterPolicy policy controlling missing or inactive {@code live2dParam_} attributes
 */
@CubismEditor
public record AnimationBezierKeyPasteRequest(
        List<AnimationPasteKeyEntry> entries,
        int offsetFrame,
        boolean replaceExistingInRange,
        AnimationPasteMissingParameterPolicy missingParameterPolicy) {

    /**
     * Validates and copies request fields.
     *
     * @param entries keyframe entries to paste with optional incoming Bezier segments or easing presets
     * @param offsetFrame signed frame offset added to every entry's {@code sourceFrame}
     * @param replaceExistingInRange when {@code true}, clears existing keys within each attribute's pasted range
     * @param missingParameterPolicy policy controlling missing or inactive {@code live2dParam_} attributes
     */
    public AnimationBezierKeyPasteRequest {
        Objects.requireNonNull(entries, "entries");
        Objects.requireNonNull(missingParameterPolicy, "missingParameterPolicy");
        entries = List.copyOf(entries);
    }

    /**
     * Convenience constructor defaulting to {@code replaceExistingInRange = false} and
     * {@link AnimationPasteMissingParameterPolicy#AUTO_CREATE_OR_ACTIVATE}.
     *
     * @param entries keyframe entries to paste
     * @param offsetFrame signed frame offset
     */
    public AnimationBezierKeyPasteRequest(final List<AnimationPasteKeyEntry> entries, final int offsetFrame) {
        this(entries, offsetFrame, false, AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE);
    }
}
