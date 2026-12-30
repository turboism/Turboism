package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import java.util.List;
import java.util.Objects;

/**
 * Immutable adapter-owned projection of one evaluated Cubism 5.3 Core offscreen rendering node.
 *
 * @param index zero-based offscreen rendering index
 * @param constantFlag Core constant flag bits
 * @param blendMode compatibility blend mode summary
 * @param colorComposition decoded color composition mode
 * @param alphaComposition decoded alpha composition mode
 * @param opacity evaluated opacity, always finite
 * @param ownerIndex index of the owning part, or {@code -1} when unparented
 * @param multiplyColor multiply color applied to this offscreen rendering node
 * @param screenColor screen color applied to this offscreen rendering node
 * @param masks indices of drawables masking this offscreen rendering node
 */
@CubismEditor(from = "5.3.00")
public record OwnedOffscreenRendering(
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
     * Creates a new {@code OwnedOffscreenRendering} instance.
     *
     * @param index zero-based offscreen rendering index
     * @param constantFlag Core constant flag bits
     * @param blendMode compatibility blend mode summary
     * @param colorComposition decoded color composition mode
     * @param alphaComposition decoded alpha composition mode
     * @param opacity evaluated opacity, always finite
     * @param ownerIndex index of the owning part, or {@code -1} when unparented
     * @param multiplyColor multiply color applied to this offscreen rendering node
     * @param screenColor screen color applied to this offscreen rendering node
     * @param masks indices of drawables masking this offscreen rendering node
     */
    public OwnedOffscreenRendering {
        Objects.requireNonNull(blendMode, "blendMode");
        Objects.requireNonNull(colorComposition, "colorComposition");
        Objects.requireNonNull(alphaComposition, "alphaComposition");
        Objects.requireNonNull(multiplyColor, "multiplyColor");
        Objects.requireNonNull(screenColor, "screenColor");
        masks = List.copyOf(masks);
        if (index < 0 || !Float.isFinite(opacity) || ownerIndex < -1) {
            throw new IllegalArgumentException("invalid OwnedOffscreenRendering definition");
        }
        for (int maskIndex : masks) {
            if (maskIndex < 0) {
                throw new IllegalArgumentException("mask index must not be negative");
            }
        }
    }
}
