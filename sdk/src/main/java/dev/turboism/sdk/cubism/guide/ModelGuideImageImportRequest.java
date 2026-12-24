package dev.turboism.sdk.cubism.guide;

import dev.turboism.sdk.CubismEditor;
import java.util.Arrays;
import java.util.Objects;

/**
 * Request to import an image as a non-exported Model Guide Image on the active modeling document.
 *
 * @param name display name for the new guide image
 * @param imageBytes encoded PNG or JPEG image bytes (defensively copied)
 * @param visible initial visibility on the modeling canvas
 * @param opacity initial opacity in {@code [0.0, 1.0]}
 * @param transform initial 2D canvas transform ({@code null} defaults to {@link ModelGuideImageTransform#identity()})
 */
@CubismEditor({"5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"})
public record ModelGuideImageImportRequest(
        String name, byte[] imageBytes, boolean visible, float opacity, ModelGuideImageTransform transform) {

    /**
     * Validates non-blank name, non-empty image bytes, opacity bounds, and defensively copies bytes.
     *
     * @param name display name for the new guide image
     * @param imageBytes encoded PNG or JPEG image bytes
     * @param visible initial visibility on the modeling canvas
     * @param opacity initial opacity in {@code [0.0, 1.0]}
     * @param transform initial 2D canvas transform
     */
    public ModelGuideImageImportRequest {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        Objects.requireNonNull(imageBytes, "imageBytes");
        if (imageBytes.length == 0) {
            throw new IllegalArgumentException("imageBytes must not be empty");
        }
        imageBytes = imageBytes.clone();
        if (!Float.isFinite(opacity) || opacity < 0.0f || opacity > 1.0f) {
            throw new IllegalArgumentException("opacity must be finite and in [0.0, 1.0]: " + opacity);
        }
        transform = transform == null ? ModelGuideImageTransform.identity() : transform;
    }

    /**
     * Returns a defensive copy of the encoded image bytes.
     *
     * @return a copy of the encoded PNG or JPEG image bytes
     */
    @Override
    public byte[] imageBytes() {
        return imageBytes.clone();
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ModelGuideImageImportRequest that)) {
            return false;
        }
        return visible == that.visible
                && Float.compare(that.opacity, opacity) == 0
                && name.equals(that.name)
                && Arrays.equals(imageBytes, that.imageBytes)
                && transform.equals(that.transform);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(name, visible, opacity, transform);
        result = 31 * result + Arrays.hashCode(imageBytes);
        return result;
    }
}
