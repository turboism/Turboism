package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;

/** Evaluated auto-Yure state and optional write surface of the active model. */
@CubismEditor(from = "5.1.00")
public interface AutoYure {

    /** Returns every evaluated auto-Yure binding in stable model order. */
    List<AutoYureBinding> bindings();

    /**
     * Returns whether the running Cubism Editor host has verified auto-Yure write selectors.
     *
     * <p>When {@code false}, {@link #putBinding} and {@link #removeBinding} fail closed with
     * {@link UnsupportedOperationException}.</p>
     */
    @CubismEditor(from = "5.1.00")
    default boolean writeSupported() {
        return false;
    }

    /**
     * Adds or updates the auto-Yure binding for {@code (deformerId, parameterId)} inside the
     * native Undo envelope.
     *
     * @throws UnsupportedOperationException when verified auto-Yure write selectors are unavailable
     */
    @CubismEditor(from = "5.1.00")
    default void putBinding(final DeformerId deformerId, final ParameterId parameterId, final AutoYureConfig config) {
        throw new UnsupportedOperationException("Auto-Yure binding writes are unavailable on this host.");
    }

    /**
     * Removes the auto-Yure binding for {@code (deformerId, parameterId)} inside the native Undo
     * envelope.
     *
     * @throws UnsupportedOperationException when verified auto-Yure write selectors are unavailable
     */
    @CubismEditor(from = "5.1.00")
    default void removeBinding(final DeformerId deformerId, final ParameterId parameterId) {
        throw new UnsupportedOperationException("Auto-Yure binding removal is unavailable on this host.");
    }
}
