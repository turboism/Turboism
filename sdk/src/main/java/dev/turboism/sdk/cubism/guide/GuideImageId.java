package dev.turboism.sdk.cubism.guide;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Stable identifier for a Model Guide Image on a modeling document.
 *
 * @param value non-blank guide image identifier
 */
@CubismEditor({"5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"})
public record GuideImageId(String value) {

    /**
     * Validates that the identifier is non-null and non-blank.
     *
     * @param value non-blank guide image identifier
     */
    public GuideImageId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("GuideImageId value must not be blank");
        }
    }

    /**
     * Creates a {@link GuideImageId} from a non-blank string value.
     *
     * @param value non-blank guide image identifier
     * @return new guide image identifier
     */
    public static GuideImageId of(final String value) {
        return new GuideImageId(value);
    }
}
