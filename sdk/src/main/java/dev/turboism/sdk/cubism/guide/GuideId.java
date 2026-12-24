package dev.turboism.sdk.cubism.guide;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Stable identity of one native modeling guide.
 *
 * <p>The value is the guide GUID stored in the Cubism model source. It stays valid across
 * document saves and plugin re-enables.</p>
 *
 * @param value the non-blank guide GUID text
 */
@CubismEditor(from = "5.0.00")
public record GuideId(String value) {

    /** @throws NullPointerException when {@code value} is null */
    /**
     * @throws IllegalArgumentException when {@code value} is blank
     *
     * @param value the value
     */
    public GuideId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("value must not be blank");
        }
    }

    /**
     * Wraps guide GUID text.
     *
     * @param value non-blank guide GUID text
     * @return the guide identity
     */
    public static GuideId of(final String value) {
        return new GuideId(value);
    }
}
