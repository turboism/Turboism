package dev.turboism.sdk.cubism.guide;

import dev.turboism.sdk.CubismEditor;
import java.util.Optional;

/**
 * Partial update for an existing Model Guide Image's visibility, opacity, and transform.
 *
 * @param visible optional new visibility state
 * @param opacity optional new opacity in {@code [0.0, 1.0]}
 * @param transform optional new 2D canvas transform
 */
@CubismEditor({"5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"})
public record ModelGuideImageUpdate(
        Optional<Boolean> visible, Optional<Float> opacity, Optional<ModelGuideImageTransform> transform) {

    /**
     * Normalizes null optionals and validates opacity when present.
     *
     * @param visible optional new visibility state
     * @param opacity optional new opacity in {@code [0.0, 1.0]}
     * @param transform optional new 2D canvas transform
     */
    public ModelGuideImageUpdate {
        visible = visible == null ? Optional.empty() : visible;
        opacity = opacity == null ? Optional.empty() : opacity;
        transform = transform == null ? Optional.empty() : transform;
        opacity.ifPresent(value -> {
            if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
                throw new IllegalArgumentException("opacity must be finite and in [0.0, 1.0]: " + value);
            }
        });
    }
}
