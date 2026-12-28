package dev.turboism.adapter.cubism;

import java.util.Objects;

/**
 * Runtime-private target identity for the verified native label-color seam.
 *
 * @param palette the palette
 * @param objectId the object id
 */
public record NativeLabelColorTarget(Palette palette, String objectId) {

    /** The host palette an {@link NativeLabelColorTarget#objectId()} belongs to. */
    public enum Palette {
        /** Part. */
        PART,
        /** Deformer. */
        DEFORMER,
        /** Art mesh. */
        ART_MESH,
        /** Parameter group. */
        PARAMETER_GROUP
    }

    /**
     * Creates a new {@code NativeLabelColorTarget} instance.
     *
     * @param palette the palette
     * @param objectId the object id
     */
    public NativeLabelColorTarget {
        palette = Objects.requireNonNull(palette, "palette");
        Objects.requireNonNull(objectId, "objectId");
        if (objectId.isBlank()) throw new IllegalArgumentException("objectId must not be blank");
    }
}
