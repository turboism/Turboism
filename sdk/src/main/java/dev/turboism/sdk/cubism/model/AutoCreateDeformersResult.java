package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable result of automatic deformer hierarchy creation.
 *
 * @param createdDeformers map from generated anatomical slot to the created deformer ID
 */
@CubismEditor(from = "5.1.00")
public record AutoCreateDeformersResult(Map<AutoDeformerSlot, DeformerId> createdDeformers) {

    /**
     * Creates a new {@code AutoCreateDeformersResult} instance.
     *
     * @param createdDeformers map from generated anatomical slot to the created deformer ID
     */
    public AutoCreateDeformersResult {
        Objects.requireNonNull(createdDeformers, "createdDeformers");
        final EnumMap<AutoDeformerSlot, DeformerId> copy = new EnumMap<>(AutoDeformerSlot.class);
        for (final Map.Entry<AutoDeformerSlot, DeformerId> entry : createdDeformers.entrySet()) {
            copy.put(
                    Objects.requireNonNull(entry.getKey(), "slot"),
                    Objects.requireNonNull(entry.getValue(), "deformerId"));
        }
        createdDeformers = Collections.unmodifiableMap(copy);
    }
}
