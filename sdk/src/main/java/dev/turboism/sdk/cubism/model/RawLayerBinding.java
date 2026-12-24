package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.RawLayerId;
import java.util.Objects;

/**
 * A model-image input's ordered connection to one raw layer entry.
 *
 * @param rawImageId the raw image ID
 * @param rawLayerId the raw layer ID
 * @param inputOrder the input order
 * @param transformAvailability the transform availability
 * @param clippingAvailability the clipping availability
 */
@CubismEditor
public record RawLayerBinding(
        RawImageId rawImageId,
        RawLayerId rawLayerId,
        int inputOrder,
        DetailAvailability transformAvailability,
        DetailAvailability clippingAvailability) {
    /**
     * Creates a new {@code RawLayerBinding} instance.
     *
     * @param rawImageId the raw image ID
     * @param rawLayerId the raw layer ID
     * @param inputOrder the input order
     * @param transformAvailability the transform availability
     * @param clippingAvailability the clipping availability
     */
    public RawLayerBinding {
        rawImageId = Objects.requireNonNull(rawImageId, "rawImageId");
        rawLayerId = Objects.requireNonNull(rawLayerId, "rawLayerId");
        if (inputOrder < 0) throw new IllegalArgumentException("inputOrder must not be negative");
        transformAvailability = Objects.requireNonNull(transformAvailability, "transformAvailability");
        clippingAvailability = Objects.requireNonNull(clippingAvailability, "clippingAvailability");
    }

    /**
     * Returns the bound raw-layer identity, not the owning raw-image ID.
     *
     * @return the ID
     */
    public RawLayerId id() {
        return rawLayerId;
    }

    /** Whether the adapter observed the associated transform or clipping detail. */
    public enum DetailAvailability {
        /** Available option. */
        AVAILABLE,
        /** Unknown option. */
        UNKNOWN,
        /** Unavailable option. */
        UNAVAILABLE
    }
}
