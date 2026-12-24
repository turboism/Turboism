package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import java.util.Objects;

/**
 * The result of reading one palette object ({@code GetObject}): its identity plus the typed
 * property payload.
 *
 * @param object the editor-assigned object id that was read
 * @param data the typed property payload; its {@link EditObjectData#kind()} is the official
 *     {@code Type} of the result
 */
@CubismEditor(from = "5.1.00", to = "5.3.99")
public record EditObjectSnapshot(ModelObjectId object, EditObjectData data) {

    /**
     * Creates a new {@code EditObjectSnapshot} instance.
     *
     * @param object the object
     * @param data the data
     */
    public EditObjectSnapshot {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(data, "data");
    }
}
