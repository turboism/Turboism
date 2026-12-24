package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.List;
import java.util.Objects;

/**
 * Detached geometry and opacity blend shapes on a Rotation Deformer.
 *
 * @param deformerId the deformer ID
 * @param sourceGuid the source guid
 * @param base the base
 * @param keys the keys
 */
@CubismEditor(from = "5.0.00")
public record RotationMorphSnapshot(DeformerId deformerId, String sourceGuid, Form base, List<Key> keys) {
    /**
     * Creates a new {@code RotationMorphSnapshot} instance.
     *
     * @param deformerId the deformer ID
     * @param sourceGuid the source guid
     * @param base the base
     * @param keys the keys
     */
    public RotationMorphSnapshot {
        Objects.requireNonNull(deformerId, "deformerId");
        identity(sourceGuid);
        Objects.requireNonNull(base, "base");
        keys = List.copyOf(keys);
    }

    /**
     * One stored absolute Rotation Deformer form.
     *
     * @param formGuid the form guid
     * @param form the form
     * @param opacity the opacity
     */
    public record Form(String formGuid, RotationDeformerForm form, float opacity) {
        /**
         * Creates a new {@code Form} instance.
         *
         * @param formGuid the form guid
         * @param form the form
         * @param opacity the opacity
         */
        public Form {
            identity(formGuid);
            Objects.requireNonNull(form, "form");
            validateOpacity(opacity);
        }
    }

    /**
     * One non-basic key, addressed by native parameter GUID.
     *
     * @param parameterGuid the parameter guid
     * @param keyValue the key value
     * @param form the form
     */
    public record Key(String parameterGuid, float keyValue, Form form) {
        /**
         * Creates a new {@code Key} instance.
         *
         * @param parameterGuid the parameter guid
         * @param keyValue the key value
         * @param form the form
         */
        public Key {
            identity(parameterGuid);
            if (!Float.isFinite(keyValue)) {
                throw new IllegalArgumentException("finite morph key required");
            }
            Objects.requireNonNull(form, "form");
        }
    }

    private static void identity(final String value) {
        if (Objects.requireNonNull(value, "identity").isBlank()) {
            throw new IllegalArgumentException("blank identity");
        }
    }

    private static void validateOpacity(final float value) {
        if (!Float.isFinite(value) || value < 0f || value > 1f) {
            throw new IllegalArgumentException("opacity outside 0..1");
        }
    }
}
