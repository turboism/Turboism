package dev.turboism.adapter.cubism.core.composition;

import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import java.util.List;
import java.util.Objects;

/**
 * Immutable value snapshot of one Cubism 5.3 Core offscreen rendering node.
 *
 * @param index zero-based offscreen rendering index
 * @param constantFlag Core constant flag bits
 * @param blendMode compatibility blend mode summary
 * @param colorComposition decoded color composition mode
 * @param alphaComposition decoded alpha composition mode
 * @param opacity evaluated opacity, always finite
 * @param ownerIndex index of the owning part, or -1 when unparented
 * @param multiplyColor multiply color applied to this node
 * @param screenColor screen color applied to this node
 * @param masks indices of drawables masking this node
 */
public record CoreOffscreenRenderingDefinition(
        int index,
        byte constantFlag,
        BlendMode blendMode,
        ColorComposition colorComposition,
        AlphaComposition alphaComposition,
        float opacity,
        int ownerIndex,
        Color multiplyColor,
        Color screenColor,
        List<Integer> masks) {

    /**
     * Creates a new {@code CoreOffscreenRenderingDefinition} instance.
     *
     * @param index zero-based offscreen rendering index
     * @param constantFlag Core constant flag bits
     * @param blendMode compatibility blend mode summary
     * @param colorComposition decoded color composition mode
     * @param alphaComposition decoded alpha composition mode
     * @param opacity evaluated opacity, always finite
     * @param ownerIndex index of the owning part, or -1 when unparented
     * @param multiplyColor multiply color applied to this node
     * @param screenColor screen color applied to this node
     * @param masks indices of drawables masking this node
     */
    public CoreOffscreenRenderingDefinition {
        Objects.requireNonNull(blendMode, "blendMode");
        Objects.requireNonNull(colorComposition, "colorComposition");
        Objects.requireNonNull(alphaComposition, "alphaComposition");
        Objects.requireNonNull(multiplyColor, "multiplyColor");
        Objects.requireNonNull(screenColor, "screenColor");
        masks = List.copyOf(masks);
        if (index < 0 || !Float.isFinite(opacity) || ownerIndex < -1) {
            throw new IllegalArgumentException("invalid Core OffscreenRendering definition");
        }
        for (int maskIndex : masks) {
            if (maskIndex < 0) {
                throw new IllegalArgumentException("invalid Core OffscreenRendering mask index");
            }
        }
    }
}
