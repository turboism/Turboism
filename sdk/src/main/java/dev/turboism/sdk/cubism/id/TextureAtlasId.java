package dev.turboism.sdk.cubism.id;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Editor-assigned identity of one texture atlas belonging to a model.
 *
 * <p>The wrapped string is the host's own opaque handle, compared verbatim. It survives layout
 * edits to the atlas, but not the atlas being deleted and recreated by the host.
 *
 * @param value the host-issued texture atlas identifier, never {@code null}
 */
@CubismEditor
public record TextureAtlasId(String value) {
    /**
     * Creates a new {@code TextureAtlasId} instance.
     *
     * @param value the value
     */
    public TextureAtlasId {
        value = Objects.requireNonNull(value, "value");
    }
}
