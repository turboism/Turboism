package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.NoSuchElementException;

/** Keyform Morph Targets of one Editor object, in stable host order. */
@CubismEditor
public interface MorphTargets {

    /**
     * Returns all Morph Targets in stable host order.
     *
     * @return the all
     */
    List<MorphTarget> all();

    /**
     * Finds the Morph Target bound to the exact parameter.
     *
     * @throws NoSuchElementException when the parameter has no Morph Target
     * @param id the ID
     * @return the find
     */
    MorphTarget find(ParameterId id);

    /**
     * Returns the Morph Target bound to the exact parameter, or empty.
     *
     * @param id the ID
     * @return an optional find by ID
     */
    default java.util.Optional<MorphTarget> findById(final ParameterId id) {
        java.util.Objects.requireNonNull(id, "id");
        return all().stream().filter(target -> target.parameterId().equals(id)).findFirst();
    }

    /**
     * Reads native extended interpolation diagnostics for one BlendShape morph target on this
     * object; implementations without verified support fail closed.
     *
     * @param id the parameter ID
     * @return the interpolation diagnostics
     */
    @CubismEditor(from = "5.0.00")
    default ParameterInterpolationDiagnostics interpolationDiagnostics(final ParameterId id) {
        throw new UnsupportedOperationException("Native morph target interpolation diagnostics are unavailable.");
    }
}
