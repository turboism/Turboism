package dev.turboism.adapter.cubism.core;

import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.ColorComposition;

/**
 * Decodes Cubism Core drawable and offscreen-rendering blend modes.
 *
 * <p>Cubism 5.3+ packs {@code CubismColorBlendType} ({@code 0..17}) in the low byte
 * ({@code value & 0xFF}) and {@code CubismAlphaBlendType} ({@code 0..4}) in the next
 * byte ({@code (value >>> 8) & 0xFF}), with bits 16–31 reserved as zero. Cubism 5.0–5.2
 * exposes only legacy constant flags ({@code BLEND_ADDITIVE=1}, {@code BLEND_MULTIPLICATIVE=2}).</p>
 */
final class CoreBlendModeDecoder {

    private static final int RESERVED_HIGH_BITS_MASK = ~0xFFFF;
    private static final int BYTE_MASK = 0xFF;
    private static final int ALPHA_SHIFT = 8;

    private CoreBlendModeDecoder() {}

    record DecodedBlendMode(
            BlendMode blendMode, ColorComposition colorComposition, AlphaComposition alphaComposition) {}

    static DecodedBlendMode decodeDrawable(
            final int packedValue, final byte constantFlags, final boolean hasBlendModes) {
        if (!hasBlendModes) {
            return decodeLegacyFlags(constantFlags);
        }
        return decodePacked(packedValue, "Core Drawable blend mode");
    }

    static DecodedBlendMode decodeOffscreen(final int packedValue) {
        return decodePacked(packedValue, "Core OffscreenRendering blend mode");
    }

    private static DecodedBlendMode decodeLegacyFlags(final byte constantFlags) {
        final int flags = Byte.toUnsignedInt(constantFlags);
        final boolean additive = (flags & 1) != 0;
        final boolean multiplicative = (flags & 2) != 0;
        if (additive && multiplicative) {
            throw new CoreStructuralValidationException("Core Drawable blend flags are contradictory.");
        }
        if (additive) {
            return new DecodedBlendMode(BlendMode.ADDITIVE, ColorComposition.ADD, AlphaComposition.UNKNOWN);
        }
        if (multiplicative) {
            return new DecodedBlendMode(BlendMode.MULTIPLICATIVE, ColorComposition.MULTIPLY, AlphaComposition.UNKNOWN);
        }
        return new DecodedBlendMode(BlendMode.NORMAL, ColorComposition.NORMAL, AlphaComposition.UNKNOWN);
    }

    private static DecodedBlendMode decodePacked(final int value, final String context) {
        if ((value & RESERVED_HIGH_BITS_MASK) != 0) {
            throw new CoreStructuralValidationException(context + " contains unknown reserved bits.");
        }
        final int colorCode = value & BYTE_MASK;
        final int alphaCode = (value >>> ALPHA_SHIFT) & BYTE_MASK;
        final ColorComposition color = decodeColor(colorCode, context);
        final AlphaComposition alpha = decodeAlpha(alphaCode, context);
        final BlendMode mode;
        if (alpha != AlphaComposition.OVER) {
            mode = BlendMode.ADVANCED;
        } else {
            mode = switch (colorCode) {
                case 0 -> BlendMode.NORMAL;
                case 1 -> BlendMode.ADDITIVE;
                case 2 -> BlendMode.MULTIPLICATIVE;
                default -> BlendMode.ADVANCED;
            };
        }
        return new DecodedBlendMode(mode, color, alpha);
    }

    private static ColorComposition decodeColor(final int colorCode, final String context) {
        return switch (colorCode) {
            case 0 -> ColorComposition.NORMAL;
            case 1 -> ColorComposition.ADD;
            case 2 -> ColorComposition.MULTIPLY;
            case 3 -> ColorComposition.ADD_R2_TSL;
            case 4 -> ColorComposition.ADD_R2;
            case 5 -> ColorComposition.DARKEN;
            case 6 -> ColorComposition.MULTIPLY_R2;
            case 7 -> ColorComposition.COLORBURN_TSL;
            case 8 -> ColorComposition.LINEARBURN_TSL;
            case 9 -> ColorComposition.LIGHTEN;
            case 10 -> ColorComposition.SCREEN;
            case 11 -> ColorComposition.COLORDODGE_TSL;
            case 12 -> ColorComposition.OVERLAY;
            case 13 -> ColorComposition.SOFTLIGHT;
            case 14 -> ColorComposition.HARDLIGHT;
            case 15 -> ColorComposition.LINEARLIGHT_TSL;
            case 16 -> ColorComposition.HSL_HUE;
            case 17 -> ColorComposition.HSL_COLOR;
            default -> throw new CoreStructuralValidationException(context + " contains an unknown color value.");
        };
    }

    private static AlphaComposition decodeAlpha(final int alphaCode, final String context) {
        return switch (alphaCode) {
            case 0 -> AlphaComposition.OVER;
            case 1 -> AlphaComposition.ATOP;
            case 2 -> AlphaComposition.OUT;
            case 3 -> AlphaComposition.CONJOINT;
            case 4 -> AlphaComposition.DISJOINT;
            default -> throw new CoreStructuralValidationException(context + " contains an unknown alpha value.");
        };
    }
}
