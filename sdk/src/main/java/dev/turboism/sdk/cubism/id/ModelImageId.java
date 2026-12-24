package dev.turboism.sdk.cubism.id;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Editor-assigned identity of one model image (texture slot) inside a model image group.
 *
 * <p>Distinct from {@link RawImageId}, which names the imported source artwork rather than the
 * texture slot the model draws from. The wrapped string is the host's own opaque handle and is
 * compared verbatim.
 *
 * @param value the host-issued model image identifier, never {@code null}
 */
@CubismEditor
public record ModelImageId(String value) {
    /**
     * Creates a new {@code ModelImageId} instance.
     *
     * @param value the value
     */
    public ModelImageId {
        value = Objects.requireNonNull(value, "value");
    }
}
