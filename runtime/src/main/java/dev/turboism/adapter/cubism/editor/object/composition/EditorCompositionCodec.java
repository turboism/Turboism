package dev.turboism.adapter.cubism.editor.object.composition;

import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.ColorComposition;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Shared runtime decoder and validator for Cubism host {@code ColorComposition} and
 * {@code AlphaComposition} enum values across Drawable, ArtPath, Part, and Alias adapters.
 */
public final class EditorCompositionCodec {
    private static final Map<String, ColorComposition> COLOR_BY_NAME = Arrays.stream(ColorComposition.values())
            .filter(value -> value != ColorComposition.UNKNOWN)
            .collect(Collectors.toUnmodifiableMap(Enum::name, Function.identity()));

    private static final Map<String, AlphaComposition> ALPHA_BY_NAME = Arrays.stream(AlphaComposition.values())
            .filter(value -> value != AlphaComposition.UNKNOWN)
            .collect(Collectors.toUnmodifiableMap(Enum::name, Function.identity()));

    private EditorCompositionCodec() {}

    /**
     * Decodes a host {@code ColorComposition} enum instance to the version-neutral SDK enum.
     *
     * @param hostColorComposition reflected host enum constant (may be {@code null})
     * @return decoded {@link ColorComposition}, or {@link ColorComposition#UNKNOWN} when absent or unrecognized
     */
    public static ColorComposition decodeColorComposition(final Object hostColorComposition) {
        if (hostColorComposition == null) {
            return ColorComposition.UNKNOWN;
        }
        final String name = hostEnumName(hostColorComposition);
        if (name == null) {
            return ColorComposition.UNKNOWN;
        }
        return COLOR_BY_NAME.getOrDefault(name, ColorComposition.UNKNOWN);
    }

    /**
     * Decodes a host {@code AlphaComposition} enum instance to the version-neutral SDK enum.
     *
     * @param hostAlphaComposition reflected host enum constant (may be {@code null})
     * @return decoded {@link AlphaComposition}, or {@link AlphaComposition#UNKNOWN} when absent or unrecognized
     */
    public static AlphaComposition decodeAlphaComposition(final Object hostAlphaComposition) {
        if (hostAlphaComposition == null) {
            return AlphaComposition.UNKNOWN;
        }
        final String name = hostEnumName(hostAlphaComposition);
        if (name == null) {
            return AlphaComposition.UNKNOWN;
        }
        return ALPHA_BY_NAME.getOrDefault(name, AlphaComposition.UNKNOWN);
    }

    /**
     * Derives the legacy {@link BlendMode} from a {@link ColorComposition} value while preserving
     * backward-compatible semantics for {@code NORMAL}, {@code ADD}, {@code MULTIPLY}, and Cubism
     * 5.3 advanced modes.
     *
     * @param composition color composition value (may be {@code null})
     * @return derived {@link BlendMode}
     */
    public static BlendMode toBlendMode(final ColorComposition composition) {
        if (composition == null || composition == ColorComposition.UNKNOWN) {
            return BlendMode.UNKNOWN;
        }
        return switch (composition) {
            case NORMAL -> BlendMode.NORMAL;
            case ADD -> BlendMode.ADDITIVE;
            case MULTIPLY -> BlendMode.MULTIPLICATIVE;
            case ADD_R2_TSL,
                    ADD_R2,
                    DARKEN,
                    MULTIPLY_R2,
                    COLORBURN_TSL,
                    LINEARBURN_TSL,
                    LIGHTEN,
                    SCREEN,
                    COLORDODGE_TSL,
                    OVERLAY,
                    SOFTLIGHT,
                    HARDLIGHT,
                    LINEARLIGHT_TSL,
                    HSL_HUE,
                    HSL_COLOR -> BlendMode.ADVANCED;
            case UNKNOWN -> BlendMode.UNKNOWN;
        };
    }

    /**
     * Maps a Core or fallback {@link BlendMode} to the lossless subset of {@link ColorComposition}.
     *
     * @param blendMode legacy blend mode (may be {@code null})
     * @return matching {@link ColorComposition}, or {@link ColorComposition#UNKNOWN} when lossy or unknown
     */
    public static ColorComposition colorCompositionFromBlendMode(final BlendMode blendMode) {
        if (blendMode == null) {
            return ColorComposition.UNKNOWN;
        }
        return switch (blendMode) {
            case NORMAL -> ColorComposition.NORMAL;
            case ADDITIVE -> ColorComposition.ADD;
            case MULTIPLICATIVE -> ColorComposition.MULTIPLY;
            case ADVANCED, UNKNOWN -> ColorComposition.UNKNOWN;
        };
    }

    /**
     * Validates that a {@link ColorComposition} argument is non-null and concrete before writing.
     *
     * @param composition requested color composition
     * @return validated concrete {@link ColorComposition}
     * @throws NullPointerException when {@code composition} is {@code null}
     * @throws IllegalArgumentException when {@code composition} is {@link ColorComposition#UNKNOWN}
     */
    public static ColorComposition requireWritableColorComposition(final ColorComposition composition) {
        final ColorComposition checked = Objects.requireNonNull(composition, "composition");
        if (checked == ColorComposition.UNKNOWN) {
            throw new IllegalArgumentException("color composition must be a concrete mode");
        }
        return checked;
    }

    /**
     * Validates that an {@link AlphaComposition} argument is non-null and concrete before writing.
     *
     * @param composition requested alpha composition
     * @return validated concrete {@link AlphaComposition}
     * @throws NullPointerException when {@code composition} is {@code null}
     * @throws IllegalArgumentException when {@code composition} is {@link AlphaComposition#UNKNOWN}
     */
    public static AlphaComposition requireWritableAlphaComposition(final AlphaComposition composition) {
        final AlphaComposition checked = Objects.requireNonNull(composition, "composition");
        if (checked == AlphaComposition.UNKNOWN) {
            throw new IllegalArgumentException("alpha composition must be a concrete mode");
        }
        return checked;
    }

    /**
     * Resolves a host enum constant by name from a prebound {@code values()} call site.
     *
     * @param valuesSite prebound static {@code values()} call site for the host enum
     * @param label human-readable composition kind for error messages
     * @param name exact enum constant name to locate
     * @return matching host enum constant
     * @throws IllegalStateException when the host enum values array is unavailable
     * @throws UnsupportedOperationException when the requested constant is absent on this host
     */
    public static Object resolveHostEnum(
            final VerifiedMethodCallSite valuesSite, final String label, final String name) {
        final Object values = valuesSite.invokeStatic();
        if (!(values instanceof Object[] hostValues)) {
            throw new IllegalStateException("Editor " + label + " host values are unavailable.");
        }
        for (final Object hostValue : hostValues) {
            if (hostValue instanceof Enum<?> mode && name.equals(mode.name())) {
                return hostValue;
            }
        }
        throw new UnsupportedOperationException(label + " " + name + " is not supported by this Cubism host.");
    }

    private static String hostEnumName(final Object hostEnum) {
        if (hostEnum instanceof Enum<?> constant) {
            return constant.name();
        }
        return null;
    }
}
