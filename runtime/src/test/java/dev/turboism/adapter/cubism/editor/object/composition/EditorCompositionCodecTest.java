package dev.turboism.adapter.cubism.editor.object.composition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.ColorComposition;
import org.junit.jupiter.api.Test;

final class EditorCompositionCodecTest {

    enum HostColor53 {
        NORMAL,
        ADD,
        MULTIPLY,
        ADD_R2_TSL,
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
        HSL_COLOR,
        FUTURE_UNKNOWN
    }

    enum HostAlpha53 {
        OVER,
        ATOP,
        OUT,
        CONJOINT,
        DISJOINT,
        FUTURE_UNKNOWN
    }

    @Test
    void decodesAll18ColorCompositionsAndDerivesBackwardCompatibleBlendModes() {
        int concreteCount = 0;
        for (ColorComposition expected : ColorComposition.values()) {
            if (expected == ColorComposition.UNKNOWN) {
                continue;
            }
            concreteCount++;
            final HostColor53 host = HostColor53.valueOf(expected.name());
            final ColorComposition decoded = EditorCompositionCodec.decodeColorComposition(host);
            assertEquals(expected, decoded);

            final BlendMode expectedBlend =
                    switch (expected) {
                        case NORMAL -> BlendMode.NORMAL;
                        case ADD -> BlendMode.ADDITIVE;
                        case MULTIPLY -> BlendMode.MULTIPLICATIVE;
                        default -> BlendMode.ADVANCED;
                    };
            assertEquals(expectedBlend, EditorCompositionCodec.toBlendMode(decoded));
        }
        assertEquals(18, concreteCount);
        assertEquals(ColorComposition.UNKNOWN, EditorCompositionCodec.decodeColorComposition(null));
        assertEquals(ColorComposition.UNKNOWN, EditorCompositionCodec.decodeColorComposition("NORMAL"));
        assertEquals(
                ColorComposition.UNKNOWN, EditorCompositionCodec.decodeColorComposition(HostColor53.FUTURE_UNKNOWN));
        assertEquals(BlendMode.UNKNOWN, EditorCompositionCodec.toBlendMode(null));
        assertEquals(BlendMode.UNKNOWN, EditorCompositionCodec.toBlendMode(ColorComposition.UNKNOWN));
    }

    @Test
    void decodesAll5AlphaCompositionsAndHandlesUnknown() {
        int concreteCount = 0;
        for (AlphaComposition expected : AlphaComposition.values()) {
            if (expected == AlphaComposition.UNKNOWN) {
                continue;
            }
            concreteCount++;
            final HostAlpha53 host = HostAlpha53.valueOf(expected.name());
            assertEquals(expected, EditorCompositionCodec.decodeAlphaComposition(host));
        }
        assertEquals(5, concreteCount);
        assertEquals(AlphaComposition.UNKNOWN, EditorCompositionCodec.decodeAlphaComposition(null));
        assertEquals(AlphaComposition.UNKNOWN, EditorCompositionCodec.decodeAlphaComposition("OVER"));
        assertEquals(
                AlphaComposition.UNKNOWN, EditorCompositionCodec.decodeAlphaComposition(HostAlpha53.FUTURE_UNKNOWN));
    }

    @Test
    void mapsCoreBlendModeLosslesslyForLegacyModesAndUnknownForAdvanced() {
        assertEquals(ColorComposition.NORMAL, EditorCompositionCodec.colorCompositionFromBlendMode(BlendMode.NORMAL));
        assertEquals(ColorComposition.ADD, EditorCompositionCodec.colorCompositionFromBlendMode(BlendMode.ADDITIVE));
        assertEquals(
                ColorComposition.MULTIPLY,
                EditorCompositionCodec.colorCompositionFromBlendMode(BlendMode.MULTIPLICATIVE));
        assertEquals(
                ColorComposition.UNKNOWN, EditorCompositionCodec.colorCompositionFromBlendMode(BlendMode.ADVANCED));
        assertEquals(ColorComposition.UNKNOWN, EditorCompositionCodec.colorCompositionFromBlendMode(BlendMode.UNKNOWN));
        assertEquals(ColorComposition.UNKNOWN, EditorCompositionCodec.colorCompositionFromBlendMode(null));
    }

    @Test
    void rejectsNullAndUnknownCompositionWrites() {
        assertThrows(NullPointerException.class, () -> EditorCompositionCodec.requireWritableColorComposition(null));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorCompositionCodec.requireWritableColorComposition(ColorComposition.UNKNOWN));
        assertEquals(
                ColorComposition.SCREEN,
                EditorCompositionCodec.requireWritableColorComposition(ColorComposition.SCREEN));

        assertThrows(NullPointerException.class, () -> EditorCompositionCodec.requireWritableAlphaComposition(null));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorCompositionCodec.requireWritableAlphaComposition(AlphaComposition.UNKNOWN));
        assertEquals(
                AlphaComposition.CONJOINT,
                EditorCompositionCodec.requireWritableAlphaComposition(AlphaComposition.CONJOINT));
    }
}
