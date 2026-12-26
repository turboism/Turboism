package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class AnimationTextStyleTest {

    private static final Color WHITE = new Color(1.0F, 1.0F, 1.0F, 1.0F);
    private static final Color BLACK = new Color(0.0F, 0.0F, 0.0F, 1.0F);

    private static AnimationTextStyle validStyle() {
        return new AnimationTextStyle(
                "SansSerif",
                AnimationTextStyle.FONT_STYLE_BOLD,
                36.0F,
                WHITE,
                BLACK,
                2.5F,
                120.0F,
                false,
                AnimationTextStyle.TextAlignment.ALIGN_CENTER,
                AnimationTextStyle.CAP_ROUND,
                AnimationTextStyle.JOIN_ROUND,
                AnimationTextStyle.DEFAULT_MITER_LIMIT);
    }

    @Test
    void acceptsValidBoundsAndDefaultMiterLimit() {
        final AnimationTextStyle style = validStyle();
        assertEquals("SansSerif", style.fontName());
        assertEquals(AnimationTextStyle.FONT_STYLE_BOLD, style.fontStyle());
        assertEquals(36.0F, style.fontSize());
        assertEquals(WHITE, style.fillColor());
        assertEquals(BLACK, style.strokeColor());
        assertEquals(2.5F, style.strokeWidth());
        assertEquals(120.0F, style.lineFeed());
        assertEquals(false, style.verticalLine());
        assertEquals(AnimationTextStyle.TextAlignment.ALIGN_CENTER, style.textAlign());
        assertEquals(AnimationTextStyle.CAP_ROUND, style.cap());
        assertEquals(AnimationTextStyle.JOIN_ROUND, style.join());
        assertEquals(-1.0F, style.miterLimit());

        final AnimationTextStyle customMiter = new AnimationTextStyle(
                "Dialog",
                AnimationTextStyle.FONT_STYLE_BOLD_ITALIC,
                1.0F,
                new Color(0.0F, 0.5F, 1.0F, 0.25F),
                new Color(1.0F, 0.0F, 0.5F, 0.0F),
                0.0F,
                0.0F,
                true,
                AnimationTextStyle.TextAlignment.ALIGN_RIGHT_OR_BOTTOM,
                AnimationTextStyle.CAP_SQUARE,
                AnimationTextStyle.JOIN_BEVEL,
                10.0F);
        assertEquals(10.0F, customMiter.miterLimit());
        assertTrue(customMiter.verticalLine());
    }

    @Test
    void rejectsInvalidBoundsAndNulls() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        null,
                        0,
                        12.0F,
                        WHITE,
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "   ",
                        0,
                        12.0F,
                        WHITE,
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        -1,
                        12.0F,
                        WHITE,
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        4,
                        12.0F,
                        WHITE,
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        0.0F,
                        WHITE,
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        Float.NaN,
                        WHITE,
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                NullPointerException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        12.0F,
                        null,
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        12.0F,
                        new Color(1.1F, 0.0F, 0.0F, 1.0F),
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                NullPointerException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        12.0F,
                        WHITE,
                        null,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        12.0F,
                        WHITE,
                        new Color(0.0F, -0.1F, 0.0F, 1.0F),
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        12.0F,
                        WHITE,
                        BLACK,
                        -0.5F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        12.0F,
                        WHITE,
                        BLACK,
                        0.0F,
                        -1.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        -1.0F));
        assertThrows(
                NullPointerException.class,
                () -> new AnimationTextStyle(
                        "SansSerif", 0, 12.0F, WHITE, BLACK, 0.0F, 100.0F, false, null, 0, 0, -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        12.0F,
                        WHITE,
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        3,
                        0,
                        -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        12.0F,
                        WHITE,
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        -1,
                        -1.0F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        12.0F,
                        WHITE,
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        0.5F));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AnimationTextStyle(
                        "SansSerif",
                        0,
                        12.0F,
                        WHITE,
                        BLACK,
                        0.0F,
                        100.0F,
                        false,
                        AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP,
                        0,
                        0,
                        Float.POSITIVE_INFINITY));
    }

    @Test
    void textAlignmentMapsHostCodesBidirectionally() {
        assertEquals(0, AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP.hostCode());
        assertEquals(1, AnimationTextStyle.TextAlignment.ALIGN_CENTER.hostCode());
        assertEquals(2, AnimationTextStyle.TextAlignment.ALIGN_RIGHT_OR_BOTTOM.hostCode());
        assertEquals(
                AnimationTextStyle.TextAlignment.ALIGN_LEFT_OR_TOP, AnimationTextStyle.TextAlignment.fromHostCode(0));
        assertEquals(AnimationTextStyle.TextAlignment.ALIGN_CENTER, AnimationTextStyle.TextAlignment.fromHostCode(1));
        assertEquals(
                AnimationTextStyle.TextAlignment.ALIGN_RIGHT_OR_BOTTOM,
                AnimationTextStyle.TextAlignment.fromHostCode(2));
        assertThrows(IllegalArgumentException.class, () -> AnimationTextStyle.TextAlignment.fromHostCode(-1));
        assertThrows(IllegalArgumentException.class, () -> AnimationTextStyle.TextAlignment.fromHostCode(3));
    }

    @Test
    void textAssetBindingSupportsBackwardCompatibleAndStyledOverloads() {
        final AnimationTrackAssetBinding.TextAsset plain = new AnimationTrackAssetBinding.TextAsset("Hello");
        assertEquals("Hello", plain.text());
        assertEquals(Optional.empty(), plain.style());

        final AnimationTextStyle style = validStyle();
        final AnimationTrackAssetBinding.TextAsset styled = AnimationTrackAssetBinding.ofText("Styled", style);
        assertEquals("Styled", styled.text());
        assertEquals(Optional.of(style), styled.style());

        assertThrows(NullPointerException.class, () -> new AnimationTrackAssetBinding.TextAsset("Plain", null));
        assertThrows(NullPointerException.class, () -> AnimationTrackAssetBinding.ofText("Plain", null));
    }
}
