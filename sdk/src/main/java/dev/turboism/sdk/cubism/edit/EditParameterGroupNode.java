package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import java.util.List;
import java.util.Objects;

/**
 * A parameter group in the parameter-structure tree, matching the official {@code Group} entry of
 * {@code GetParameterStructure} — also the root type of the returned tree.
 *
 * @param id the ID
 * @param name the name
 * @param labelColor the label color
 * @param children the children
 */
@CubismEditor(from = "5.1.00", to = "5.3.99")
public record EditParameterGroupNode(
        ParameterGroupId id, String name, EditLabelColor labelColor, List<EditParameterStructureEntry> children)
        implements EditParameterStructureEntry {

    /**
     * Creates a new {@code EditParameterGroupNode} instance.
     *
     * @param id the ID
     * @param name the name
     * @param labelColor the label color
     * @param children the children
     */
    public EditParameterGroupNode {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(labelColor, "labelColor");
        children = List.copyOf(Objects.requireNonNull(children, "children"));
    }
}
