package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * One attribute row captured in an {@link AnimationTemplate}, mirroring Cubism's
 * {@code SelectedAttrRowInfo}.
 *
 * @param attributeId host attribute identifier (for example {@code live2dParam_ParamAngleX})
 * @param keyframes ordered keyframes captured for this attribute row
 * @param rangeMin optional minimum value bound for this row
 * @param rangeMax optional maximum value bound for this row
 * @param orderNumber optional display order index for this row
 */
@CubismEditor
public record AnimationTemplateRow(
        String attributeId,
        List<AnimationKeyframe> keyframes,
        OptionalDouble rangeMin,
        OptionalDouble rangeMax,
        OptionalInt orderNumber) {

    /**
     * Validates and defensively copies the template row fields.
     *
     * @param attributeId host attribute identifier (for example {@code live2dParam_ParamAngleX})
     * @param keyframes ordered keyframes captured for this attribute row
     * @param rangeMin optional minimum value bound for this row
     * @param rangeMax optional maximum value bound for this row
     * @param orderNumber optional display order index for this row
     */
    public AnimationTemplateRow {
        if (attributeId == null || attributeId.isBlank()) {
            throw new IllegalArgumentException("attributeId must be non-blank");
        }
        Objects.requireNonNull(keyframes, "keyframes");
        Objects.requireNonNull(rangeMin, "rangeMin");
        Objects.requireNonNull(rangeMax, "rangeMax");
        Objects.requireNonNull(orderNumber, "orderNumber");
        if (rangeMin.isPresent() && !Double.isFinite(rangeMin.getAsDouble())) {
            throw new IllegalArgumentException("rangeMin must be finite");
        }
        if (rangeMax.isPresent() && !Double.isFinite(rangeMax.getAsDouble())) {
            throw new IllegalArgumentException("rangeMax must be finite");
        }
        keyframes = List.copyOf(keyframes);
    }
}
