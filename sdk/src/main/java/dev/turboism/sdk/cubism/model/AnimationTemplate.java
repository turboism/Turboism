package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Reusable animation template payload backed by Cubism's {@code AnimationTemplateData}.
 *
 * @param startFrame inclusive start frame of the captured template range
 * @param endFrame inclusive end frame of the captured template range ({@code >= startFrame})
 * @param rows ordered attribute rows containing template keyframes
 */
@CubismEditor
public record AnimationTemplate(int startFrame, int endFrame, List<AnimationTemplateRow> rows) {

    /**
     * Validates and defensively copies the animation template fields.
     *
     * @param startFrame inclusive start frame of the captured template range
     * @param endFrame inclusive end frame of the captured template range ({@code >= startFrame})
     * @param rows ordered attribute rows containing template keyframes
     */
    public AnimationTemplate {
        if (startFrame > endFrame) {
            throw new IllegalArgumentException("startFrame must be <= endFrame");
        }
        Objects.requireNonNull(rows, "rows");
        rows = List.copyOf(rows);
    }
}
