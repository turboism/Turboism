package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable adapter-owned projection of one evaluated Core parameter.
 *
 * <p>The numeric Core parameter-type code is preserved verbatim; the adapter does not
 * invent enum names or clamp the current value.</p>
 *
 * <p>This record belongs to the detached {@link OwnedModel} plane, which is a Turboism-owned model
 * not attached to an Editor document. It is not the write handle for the open Editor model;
 * use {@link dev.turboism.sdk.cubism.model.Parameter} for that.
 */
@CubismEditor
public record OwnedParameter(
        String id,
        int typeNumber,
        float minimumValue,
        float maximumValue,
        float defaultValue,
        float currentValue,
        List<Float> keyValues,
        Optional<Boolean> repeat) {

    public OwnedParameter {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        CoreModelContracts.requireFinite(minimumValue, "minimumValue");
        CoreModelContracts.requireFinite(maximumValue, "maximumValue");
        CoreModelContracts.requireFinite(defaultValue, "defaultValue");
        CoreModelContracts.requireFinite(currentValue, "currentValue");
        keyValues = List.copyOf(Objects.requireNonNull(keyValues, "keyValues"));
        for (Float keyValue : keyValues) {
            Objects.requireNonNull(keyValue, "keyValues element");
            CoreModelContracts.requireFinite(keyValue, "keyValues element");
        }
        repeat = Objects.requireNonNull(repeat, "repeat");
    }
}
