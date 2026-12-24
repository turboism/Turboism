package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;

/** Read-only scalar parameter definitions in stable model order. */
@CubismEditor(from = "5.0.00")
public interface ParameterDefinitions {

    /**
     * Returns every parameter definition in stable model order.
     *
     * @return the all
     */
    List<ParameterDefinition> all();

    /**
     * Returns the definition for {@code id}.
     *
     * @throws java.util.NoSuchElementException when the ID is absent
     * @param id the ID
     * @return the find
     */
    ParameterDefinition find(ParameterId id);
}
