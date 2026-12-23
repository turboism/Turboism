package dev.turboism.sdk.cubism.id;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Editor-assigned identity of a single ArtPath inside a Cubism 5 model.
 *
 * <p>The wrapped string is the host's own opaque handle: it is compared verbatim and is only
 * meaningful within the model it was read from. Holding an id does not keep the ArtPath alive, and
 * the id is not re-validated when the host mutates the model.
 *
 * @param value the host-issued ArtPath identifier, never {@code null}
 */
@CubismEditor(from = "5.1.00")
public record ArtPathId(String value) {
    /**
     * Validates that the host-issued ArtPath identifier is non-null.
     *
     * @param value host-issued ArtPath identifier
     */
    public ArtPathId {
        value = Objects.requireNonNull(value, "value");
    }
}
