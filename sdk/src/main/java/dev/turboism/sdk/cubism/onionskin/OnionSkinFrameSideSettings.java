package dev.turboism.sdk.cubism.onionskin;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable Onion Skin frame-range, opacity drop-off, and tint settings for either past or future poses.
 *
 * @param frameCount number of frames or ghosts sampled on this side; finite and {@code >= 0}
 * @param opacityDropOff opacity drop-off level in {@code [0, 10]}
 * @param tintColor RGBA tint color applied to ghosts on this side
 */
@CubismEditor(from = "5.0.00")
public record OnionSkinFrameSideSettings(float frameCount, int opacityDropOff, OnionSkinColor tintColor) {

    /** Minimum valid opacity drop-off level. */
    public static final int MIN_OPACITY_DROP_OFF = 0;

    /** Maximum valid opacity drop-off level. */
    public static final int MAX_OPACITY_DROP_OFF = 10;

    /**
     * Validates finite non-negative frame count, drop-off range, and non-null tint color.
     *
     * @param frameCount number of frames or ghosts sampled on this side
     * @param opacityDropOff opacity drop-off level in {@code [0, 10]}
     * @param tintColor RGBA tint color applied to ghosts on this side
     */
    public OnionSkinFrameSideSettings {
        if (!Float.isFinite(frameCount) || frameCount < 0.0f) {
            throw new IllegalArgumentException("frameCount must be finite and >= 0: " + frameCount);
        }
        if (opacityDropOff < MIN_OPACITY_DROP_OFF || opacityDropOff > MAX_OPACITY_DROP_OFF) {
            throw new IllegalArgumentException("opacityDropOff must be in [0, 10]: " + opacityDropOff);
        }
        Objects.requireNonNull(tintColor, "tintColor");
    }
}
