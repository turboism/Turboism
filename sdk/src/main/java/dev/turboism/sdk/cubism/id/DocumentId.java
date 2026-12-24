package dev.turboism.sdk.cubism.id;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Opaque identity of one Cubism Editor document.
 *
 * @param value the value
 */
@CubismEditor
public record DocumentId(String value) {
    /**
     * Creates a new {@code DocumentId} instance.
     *
     * @param value the value
     */
    public DocumentId {
        value = Objects.requireNonNull(value, "value");
    }
}
