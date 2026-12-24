package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.Objects;
import java.util.Optional;

/**
 * Read payload of a {@link EditObjectKind#GLUE} object, matching the official {@code Glue} data
 * block of {@code GetObject}.
 *
 * @param name the name
 * @param parentId the parent ID
 * @param intensity the intensity
 * @param labelColor the label color
 */
@CubismEditor(from = "5.1.02", to = "5.3.99")
public record EditGlueData(String name, Optional<PartId> parentId, double intensity, EditLabelColor labelColor)
        implements EditObjectData {

    /**
     * Creates a new {@code EditGlueData} instance.
     *
     * @param name the name
     * @param parentId the parent ID
     * @param intensity the intensity
     * @param labelColor the label color
     */
    public EditGlueData {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(parentId, "parentId");
        if (!Double.isFinite(intensity)) {
            throw new IllegalArgumentException("intensity must be finite");
        }
        Objects.requireNonNull(labelColor, "labelColor");
    }

    @Override
    public EditObjectKind kind() {
        return EditObjectKind.GLUE;
    }
}
