package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable snapshot of the typography, color, and stroke styling properties on a Cubism Editor
 * {@link AnimationTrackKind#TEXT} track's {@code TextLayer}.
 *
 * @param fontName font family or logical font name (non-blank)
 * @param fontStyle AWT font style bitmask ({@link #FONT_STYLE_PLAIN}, {@link #FONT_STYLE_BOLD},
 *     {@link #FONT_STYLE_ITALIC}, or {@link #FONT_STYLE_BOLD_ITALIC})
 * @param fontSize font size in points (finite, {@code > 0})
 * @param fillColor normalized RGBA fill color with channels in {@code [0, 1]}
 * @param strokeColor normalized RGBA stroke (outline) color with channels in {@code [0, 1]}
 * @param strokeWidth stroke outline width (finite, {@code >= 0})
 * @param lineFeed line spacing percentage (finite, {@code >= 0})
 * @param verticalLine {@code true} for vertical text layout, {@code false} for horizontal
 * @param textAlign text alignment mode
 * @param cap stroke end-cap style ({@link #CAP_BUTT}, {@link #CAP_ROUND}, or {@link #CAP_SQUARE})
 * @param join stroke line-join style ({@link #JOIN_MITER}, {@link #JOIN_ROUND}, or {@link #JOIN_BEVEL})
 * @param miterLimit stroke miter limit (finite, either {@link #DEFAULT_MITER_LIMIT} {@code -1.0f}
 *     for the host default or {@code >= 1.0f})
 */
@CubismEditor
public record AnimationTextStyle(
        String fontName,
        int fontStyle,
        float fontSize,
        Color fillColor,
        Color strokeColor,
        float strokeWidth,
        float lineFeed,
        boolean verticalLine,
        TextAlignment textAlign,
        int cap,
        int join,
        float miterLimit) {

    /** Plain font style bitmask ({@code java.awt.Font.PLAIN}). */
    public static final int FONT_STYLE_PLAIN = 0;

    /** Bold font style bitmask ({@code java.awt.Font.BOLD}). */
    public static final int FONT_STYLE_BOLD = 1;

    /** Italic font style bitmask ({@code java.awt.Font.ITALIC}). */
    public static final int FONT_STYLE_ITALIC = 2;

    /** Bold + italic font style bitmask ({@code Font.BOLD | Font.ITALIC}). */
    public static final int FONT_STYLE_BOLD_ITALIC = FONT_STYLE_BOLD | FONT_STYLE_ITALIC;

    /** Butt stroke end cap ({@code java.awt.BasicStroke.CAP_BUTT}). */
    public static final int CAP_BUTT = 0;

    /** Round stroke end cap ({@code java.awt.BasicStroke.CAP_ROUND}). */
    public static final int CAP_ROUND = 1;

    /** Square stroke end cap ({@code java.awt.BasicStroke.CAP_SQUARE}). */
    public static final int CAP_SQUARE = 2;

    /** Miter stroke join ({@code java.awt.BasicStroke.JOIN_MITER}). */
    public static final int JOIN_MITER = 0;

    /** Round stroke join ({@code java.awt.BasicStroke.JOIN_ROUND}). */
    public static final int JOIN_ROUND = 1;

    /** Bevel stroke join ({@code java.awt.BasicStroke.JOIN_BEVEL}). */
    public static final int JOIN_BEVEL = 2;

    /** Host default sentinel value for {@link #miterLimit()}. */
    public static final float DEFAULT_MITER_LIMIT = -1.0f;

    /**
     * Validates all text style fields against Cubism Editor {@code TextLayer} invariants.
     *
     * @param fontName font family or logical font name
     * @param fontStyle AWT font style bitmask in {@code [0, 3]}
     * @param fontSize font size ({@code > 0})
     * @param fillColor normalized RGBA fill color
     * @param strokeColor normalized RGBA stroke color
     * @param strokeWidth stroke width ({@code >= 0})
     * @param lineFeed line spacing percentage ({@code >= 0})
     * @param verticalLine whether vertical layout is enabled
     * @param textAlign text alignment
     * @param cap stroke cap constant in {@code [0, 2]}
     * @param join stroke join constant in {@code [0, 2]}
     * @param miterLimit stroke miter limit ({@code -1.0f} or {@code >= 1.0f})
     * @throws NullPointerException when {@code fillColor}, {@code strokeColor}, or {@code textAlign} is {@code null}
     * @throws IllegalArgumentException when any field violates its domain bounds
     */
    public AnimationTextStyle {
        if (fontName == null || fontName.isBlank()) {
            throw new IllegalArgumentException("fontName must be non-blank");
        }
        if (fontStyle < FONT_STYLE_PLAIN || fontStyle > FONT_STYLE_BOLD_ITALIC) {
            throw new IllegalArgumentException("fontStyle must be in [0, 3]: " + fontStyle);
        }
        if (!Float.isFinite(fontSize) || fontSize <= 0.0f) {
            throw new IllegalArgumentException("fontSize must be finite and > 0: " + fontSize);
        }
        fillColor = requireNormalizedColor(fillColor, "fillColor");
        strokeColor = requireNormalizedColor(strokeColor, "strokeColor");
        if (!Float.isFinite(strokeWidth) || strokeWidth < 0.0f) {
            throw new IllegalArgumentException("strokeWidth must be finite and >= 0: " + strokeWidth);
        }
        if (!Float.isFinite(lineFeed) || lineFeed < 0.0f) {
            throw new IllegalArgumentException("lineFeed must be finite and >= 0: " + lineFeed);
        }
        textAlign = Objects.requireNonNull(textAlign, "textAlign");
        if (cap < CAP_BUTT || cap > CAP_SQUARE) {
            throw new IllegalArgumentException("cap must be in [0, 2]: " + cap);
        }
        if (join < JOIN_MITER || join > JOIN_BEVEL) {
            throw new IllegalArgumentException("join must be in [0, 2]: " + join);
        }
        if (!Float.isFinite(miterLimit) || (miterLimit != DEFAULT_MITER_LIMIT && miterLimit < 1.0f)) {
            throw new IllegalArgumentException("miterLimit must be -1.0 or >= 1.0: " + miterLimit);
        }
    }

    private static Color requireNormalizedColor(final Color color, final String name) {
        Objects.requireNonNull(color, name);
        requireUnitChannel(color.red(), name + ".red");
        requireUnitChannel(color.green(), name + ".green");
        requireUnitChannel(color.blue(), name + ".blue");
        requireUnitChannel(color.alpha(), name + ".alpha");
        return color;
    }

    private static void requireUnitChannel(final float channel, final String name) {
        if (!Float.isFinite(channel) || channel < 0.0f || channel > 1.0f) {
            throw new IllegalArgumentException(name + " must be in [0.0, 1.0]: " + channel);
        }
    }

    /**
     * Text alignment mode corresponding to {@code jp.noids.design.layer.core.TextLayer} constants.
     */
    @CubismEditor
    public enum TextAlignment {
        /** Left alignment (horizontal) or top alignment (vertical), host code {@code 0}. */
        ALIGN_LEFT_OR_TOP(0),
        /** Center alignment, host code {@code 1}. */
        ALIGN_CENTER(1),
        /** Right alignment (horizontal) or bottom alignment (vertical), host code {@code 2}. */
        ALIGN_RIGHT_OR_BOTTOM(2);

        private final int hostCode;

        TextAlignment(final int hostCode) {
            this.hostCode = hostCode;
        }

        /**
         * Returns the Cubism Editor {@code TextLayer} integer alignment constant.
         *
         * @return integer host alignment code ({@code 0}, {@code 1}, or {@code 2})
         */
        public int hostCode() {
            return hostCode;
        }

        /**
         * Resolves a {@code TextLayer} integer alignment constant to a {@link TextAlignment}.
         *
         * @param hostCode integer host alignment code
         * @return matching {@link TextAlignment}
         * @throws IllegalArgumentException when {@code hostCode} is not {@code 0}, {@code 1}, or {@code 2}
         */
        public static TextAlignment fromHostCode(final int hostCode) {
            return switch (hostCode) {
                case 0 -> ALIGN_LEFT_OR_TOP;
                case 1 -> ALIGN_CENTER;
                case 2 -> ALIGN_RIGHT_OR_BOTTOM;
                default -> throw new IllegalArgumentException("Unsupported TextLayer alignment code: " + hostCode);
            };
        }
    }
}
