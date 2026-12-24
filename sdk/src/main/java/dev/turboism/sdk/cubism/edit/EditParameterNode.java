package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.Objects;

/**
 * A parameter leaf in the parameter-structure tree, matching the official {@code Parameter} entry
 * of {@code GetParameterStructure}.
 *
 * <p>This is a protocol DTO of the incubating edit-session surface, not a value handle. Ordinary
 * value writes use {@link dev.turboism.sdk.cubism.model.Parameter#setValue(float)}.
 *
 * @param id the ID
 * @param name the name
 * @param min the min
 * @param defaultValue the default value
 * @param max the max
 * @param repeat the repeat
 * @param blendShape the blend shape
 */
@CubismEditor(from = "5.1.00", to = "5.3.99")
public record EditParameterNode(
        ParameterId id, String name, double min, double defaultValue, double max, boolean repeat, boolean blendShape)
        implements EditParameterStructureEntry {

    /**
     * Creates a new {@code EditParameterNode} instance.
     *
     * @param id the ID
     * @param name the name
     * @param min the min
     * @param defaultValue the default value
     * @param max the max
     * @param repeat the repeat
     * @param blendShape the blend shape
     */
    public EditParameterNode {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        if (!Double.isFinite(min) || !Double.isFinite(defaultValue) || !Double.isFinite(max)) {
            throw new IllegalArgumentException("min, defaultValue, max must be finite");
        }
    }
}
