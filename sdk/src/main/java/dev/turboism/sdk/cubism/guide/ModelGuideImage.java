package dev.turboism.sdk.cubism.guide;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of one non-exported Model Guide Image on the active modeling canvas.
 *
 * @param id stable guide image identifier
 * @param name display name of the guide image part
 * @param visible whether the guide image is currently visible on the canvas
 * @param opacity guide image opacity in {@code [0.0, 1.0]}
 * @param transform current 2D canvas transform
 * @param width source image width in pixels ({@code >= 0})
 * @param height source image height in pixels ({@code >= 0})
 * @param artMeshId optional backing ArtMesh identifier when present
 */
@CubismEditor({"5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"})
public record ModelGuideImage(
        GuideImageId id,
        String name,
        boolean visible,
        float opacity,
        ModelGuideImageTransform transform,
        int width,
        int height,
        Optional<String> artMeshId) {

    /**
     * Validates fields and normalizes optional backing ArtMesh identifier.
     *
     * @param id stable guide image identifier
     * @param name display name of the guide image part
     * @param visible whether the guide image is currently visible on the canvas
     * @param opacity guide image opacity in {@code [0.0, 1.0]}
     * @param transform current 2D canvas transform
     * @param width source image width in pixels ({@code >= 0})
     * @param height source image height in pixels ({@code >= 0})
     * @param artMeshId optional backing ArtMesh identifier when present
     */
    public ModelGuideImage {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        if (!Float.isFinite(opacity) || opacity < 0.0f || opacity > 1.0f) {
            throw new IllegalArgumentException("opacity must be finite and in [0.0, 1.0]: " + opacity);
        }
        Objects.requireNonNull(transform, "transform");
        if (width < 0) {
            throw new IllegalArgumentException("width must be >= 0: " + width);
        }
        if (height < 0) {
            throw new IllegalArgumentException("height must be >= 0: " + height);
        }
        artMeshId = artMeshId == null ? Optional.empty() : artMeshId.filter(s -> !s.isBlank());
    }
}
