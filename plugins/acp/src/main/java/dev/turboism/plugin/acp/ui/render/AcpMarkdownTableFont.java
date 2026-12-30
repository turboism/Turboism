package dev.turboism.plugin.acp.ui.render;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;

/**
 * Resolves and caches aligned monospace table fonts and glyph sets so box-drawn Markdown tables
 * stay aligned across mixed ASCII and CJK content.
 */
public final class AcpMarkdownTableFont {

    /** Unicode box-drawing horizontal bar glyph. */
    public static final String BOX_HORIZONTAL = "─";

    private static final int TABLE_FONT_DEFAULT_SIZE = 12;
    private static final int TABLE_FONT_MIN_SIZE = 8;
    private static final int TABLE_FONT_MAX_SIZE = 20;
    private static final int FULLWIDTH_ASCII_START = 0xFF01;
    private static final int FULLWIDTH_ASCII_END = 0xFF60;
    private static final int FULLWIDTH_SYMBOL_START = 0xFFE0;
    private static final int FULLWIDTH_SYMBOL_END = 0xFFE6;
    private static final int EMOJI_RANGE_START = 0x1F300;
    private static final int EMOJI_RANGE_END = 0x1FAFF;
    private static final int MISC_SYMBOL_START = 0x2600;
    private static final int MISC_SYMBOL_END = 0x27BF;
    private static final int WIDE_CHAR_COLUMNS = 2;
    private static final int NARROW_CHAR_COLUMNS = 1;

    private static final String BOX_TOP_LEFT = "┌";
    private static final String BOX_TOP_TEE = "┬";
    private static final String BOX_TOP_RIGHT = "┐";
    private static final String BOX_MID_LEFT = "├";
    private static final String BOX_MID_CROSS = "┼";
    private static final String BOX_MID_RIGHT = "┤";
    private static final String BOX_BOT_LEFT = "└";
    private static final String BOX_BOT_TEE = "┴";
    private static final String BOX_BOT_RIGHT = "┘";
    private static final String BOX_VERTICAL = "│";
    private static final String ASCII_JOIN = "+";
    private static final String ASCII_HORIZONTAL = "-";
    private static final String ASCII_VERTICAL = "|";
    private static final String ASCII_PROBE_GLYPHS = " " + ASCII_JOIN + ASCII_HORIZONTAL + ASCII_VERTICAL;
    private static final String CJK_PROBE_GLYPH = "中";
    private static final String FULLWIDTH_PROBE_GLYPHS = "，（）：；";
    private static final String BOX_PROBE_GLYPHS = BOX_TOP_LEFT
            + BOX_TOP_TEE
            + BOX_TOP_RIGHT
            + BOX_MID_LEFT
            + BOX_MID_CROSS
            + BOX_MID_RIGHT
            + BOX_BOT_LEFT
            + BOX_BOT_TEE
            + BOX_BOT_RIGHT
            + BOX_HORIZONTAL
            + BOX_VERTICAL;

    private static final List<String> TABLE_FONT_CANDIDATES = List.of(
            "Sarasa Mono SC",
            "Sarasa Mono TC",
            "Sarasa Mono J",
            "Sarasa Mono",
            "Sarasa Fixed SC",
            "Noto Sans Mono CJK SC",
            "Noto Sans Mono CJK TC",
            "Noto Sans Mono CJK HK",
            "Noto Sans Mono CJK JP",
            "Noto Sans Mono CJK KR",
            "Source Han Mono SC",
            "WenQuanYi Zen Hei Mono",
            "WenQuanYi Micro Hei Mono",
            "MS Gothic",
            "MS UI Gothic",
            "NSimSun",
            "新宋体",
            "SimSun",
            "宋体",
            "MS Mincho",
            "MingLiU",
            "MingLiU-ExtB",
            "PMingLiU",
            "SimSun-ExtB");

    private static final Set<Character.UnicodeBlock> WIDE_UNICODE_BLOCKS = Set.of(
            Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION,
            Character.UnicodeBlock.CJK_COMPATIBILITY,
            Character.UnicodeBlock.CJK_COMPATIBILITY_FORMS,
            Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS,
            Character.UnicodeBlock.CJK_RADICALS_SUPPLEMENT,
            Character.UnicodeBlock.KANGXI_RADICALS,
            Character.UnicodeBlock.ENCLOSED_CJK_LETTERS_AND_MONTHS);

    private static final Map<Integer, ResolvedFont> TABLE_FONTS = new ConcurrentHashMap<>();

    private AcpMarkdownTableFont() {}

    /**
     * Resolves the aligned table font size for the given base text attributes.
     *
     * @param base base paragraph attribute set
     * @return resolved monospace font size in points
     */
    public static int tableFontSize(final SimpleAttributeSet base) {
        final int requested = Math.round(StyleConstants.getFontSize(base));
        return resolve(requested > 0 ? requested : TABLE_FONT_DEFAULT_SIZE).size();
    }

    /**
     * Resolves and caches an aligned table font for the requested point size.
     *
     * @param size desired font size in points
     * @return resolved font metrics and box-drawing glyph set
     */
    public static ResolvedFont resolve(final int size) {
        final int resolved = Math.max(1, size);
        ResolvedFont cached = TABLE_FONTS.get(resolved);
        if (cached == null) {
            cached = resolveTableFont(resolved);
            TABLE_FONTS.put(resolved, cached);
        }
        return cached;
    }

    /**
     * Computes the display column width of {@code text} under the resolved table font.
     *
     * @param text string to measure
     * @param size requested table font size in points
     * @return total display column width
     */
    public static int tableDisplayWidth(final String text, final int size) {
        final ResolvedFont tableFont = resolve(size);
        int width = 0;
        for (int offset = 0; offset < text.length(); ) {
            final int codePoint = text.codePointAt(offset);
            width += tableFont.columnsFor(codePoint);
            offset += Character.charCount(codePoint);
        }
        return width;
    }

    /**
     * Returns whether the given font family and size have exact 2:1 CJK-to-ASCII cell alignment.
     *
     * @param family font family name
     * @param size font size in points
     * @return {@code true} if the font metrics satisfy table alignment invariants
     */
    public static boolean isAlignedTableFont(final String family, final int size) {
        final Font font = new Font(family, Font.PLAIN, Math.max(1, size));
        return alignedMetrics(font, metricsOf(font));
    }

    /**
     * Returns the fallback East Asian display column width (0, 1, or 2) for a Unicode code point.
     *
     * @param codePoint Unicode code point
     * @return display column width
     */
    public static int codePointDisplayWidth(final int codePoint) {
        final int type = Character.getType(codePoint);
        if (type == Character.NON_SPACING_MARK
                || type == Character.ENCLOSING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.FORMAT
                || Character.isISOControl(codePoint)) {
            return 0;
        }
        final Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
        if (script == Character.UnicodeScript.HAN
                || script == Character.UnicodeScript.HIRAGANA
                || script == Character.UnicodeScript.KATAKANA
                || script == Character.UnicodeScript.HANGUL
                || script == Character.UnicodeScript.BOPOMOFO
                || Character.isIdeographic(codePoint)) {
            return WIDE_CHAR_COLUMNS;
        }
        final Character.UnicodeBlock block = Character.UnicodeBlock.of(codePoint);
        if ((block != null && WIDE_UNICODE_BLOCKS.contains(block))
                || (codePoint >= FULLWIDTH_ASCII_START && codePoint <= FULLWIDTH_ASCII_END)
                || (codePoint >= FULLWIDTH_SYMBOL_START && codePoint <= FULLWIDTH_SYMBOL_END)
                || (codePoint >= EMOJI_RANGE_START && codePoint <= EMOJI_RANGE_END)
                || (codePoint >= MISC_SYMBOL_START && codePoint <= MISC_SYMBOL_END)) {
            return WIDE_CHAR_COLUMNS;
        }
        return NARROW_CHAR_COLUMNS;
    }

    private static ResolvedFont resolveTableFont(final int requestedSize) {
        final List<Integer> sizes = candidateTableFontSizes(requestedSize);
        final List<String> families = tableFontCandidates();
        for (int size : sizes) {
            for (String family : families) {
                final ResolvedFont candidate = probeTableFont(family, size);
                if (candidate != null) return candidate;
            }
        }
        final List<String> installed = installedFontFamilies();
        for (int size : sizes) {
            for (String family : installed) {
                if (families.contains(family)) continue;
                final ResolvedFont candidate = probeTableFont(family, size);
                if (candidate != null) return candidate;
            }
        }
        final int fallbackSize = Math.max(TABLE_FONT_MIN_SIZE, Math.min(TABLE_FONT_MAX_SIZE, requestedSize));
        final Font fallbackFont = new Font(Font.MONOSPACED, Font.PLAIN, fallbackSize);
        final FontMetrics fallbackMetrics = metricsOf(fallbackFont);
        final int fallbackUnit = Math.max(1, fallbackMetrics.charWidth('M'));
        return new ResolvedFont(Font.MONOSPACED, fallbackSize, Glyphs.ASCII, 1, fallbackUnit, fallbackMetrics);
    }

    private static List<Integer> candidateTableFontSizes(final int requestedSize) {
        final int clamped = Math.max(TABLE_FONT_MIN_SIZE, Math.min(TABLE_FONT_MAX_SIZE, requestedSize));
        final List<Integer> sizes = new ArrayList<>();
        final int maxDelta = TABLE_FONT_MAX_SIZE - TABLE_FONT_MIN_SIZE;
        for (int delta = 0; delta <= maxDelta; delta++) {
            if (delta == 0) {
                sizes.add(clamped);
                continue;
            }
            final int lower = clamped - delta;
            final int upper = clamped + delta;
            if (lower >= TABLE_FONT_MIN_SIZE) sizes.add(lower);
            if (upper <= TABLE_FONT_MAX_SIZE) sizes.add(upper);
        }
        return sizes;
    }

    private static ResolvedFont probeTableFont(final String family, final int size) {
        final Font font = new Font(family, Font.PLAIN, size);
        final FontMetrics metrics = metricsOf(font);
        if (!alignedMetrics(font, metrics)) {
            return null;
        }
        final int unit = metrics.charWidth(' ');
        final int boxColumns = boxGlyphColumns(font, metrics, unit);
        if (boxColumns > 0) {
            return new ResolvedFont(family, size, Glyphs.BOXED, boxColumns, unit, metrics);
        }
        if (supportsAsciiGlyphs(font, metrics, unit)) {
            return new ResolvedFont(family, size, Glyphs.ASCII, 1, unit, metrics);
        }
        return null;
    }

    private static List<String> tableFontCandidates() {
        final Set<String> installed = new HashSet<>(installedFontFamilies());
        final List<String> families = new ArrayList<>();
        families.add(Font.MONOSPACED);
        for (String candidate : TABLE_FONT_CANDIDATES) {
            if (installed.contains(candidate)) families.add(candidate);
        }
        return families;
    }

    private static List<String> installedFontFamilies() {
        return new ArrayList<>(
                List.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
    }

    private static boolean alignedMetrics(final Font font, final FontMetrics metrics) {
        final int unit = metrics.charWidth(' ');
        if (unit <= 0) {
            return false;
        }
        if (font.canDisplayUpTo(CJK_PROBE_GLYPH + FULLWIDTH_PROBE_GLYPHS) != -1) {
            return false;
        }
        for (int codePoint = '!'; codePoint <= '~'; codePoint++) {
            if (!font.canDisplay(codePoint) || metrics.charWidth(codePoint) != unit) {
                return false;
            }
        }
        if (metrics.charWidth(CJK_PROBE_GLYPH.charAt(0)) != WIDE_CHAR_COLUMNS * unit) {
            return false;
        }
        for (int index = 0; index < FULLWIDTH_PROBE_GLYPHS.length(); index++) {
            if (metrics.charWidth(FULLWIDTH_PROBE_GLYPHS.charAt(index)) != WIDE_CHAR_COLUMNS * unit) {
                return false;
            }
        }
        return true;
    }

    private static int boxGlyphColumns(final Font font, final FontMetrics metrics, final int unit) {
        if (font.canDisplayUpTo(BOX_PROBE_GLYPHS) != -1) {
            return 0;
        }
        boolean singleColumn = true;
        boolean doubleColumn = true;
        for (int index = 0; index < BOX_PROBE_GLYPHS.length(); index++) {
            final int width = metrics.charWidth(BOX_PROBE_GLYPHS.charAt(index));
            if (width != unit) singleColumn = false;
            if (width != WIDE_CHAR_COLUMNS * unit) doubleColumn = false;
        }
        if (singleColumn) return 1;
        if (doubleColumn) return WIDE_CHAR_COLUMNS;
        return 0;
    }

    private static boolean supportsAsciiGlyphs(final Font font, final FontMetrics metrics, final int unit) {
        final String glyphs = ASCII_PROBE_GLYPHS.strip();
        if (font.canDisplayUpTo(glyphs) != -1) {
            return false;
        }
        for (int index = 0; index < glyphs.length(); index++) {
            if (metrics.charWidth(glyphs.charAt(index)) != unit) {
                return false;
            }
        }
        return true;
    }

    private static FontMetrics metricsOf(final Font font) {
        return new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
                .createGraphics()
                .getFontMetrics(font);
    }

    private static boolean isZeroWidthCodePoint(final int codePoint) {
        final int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK
                || type == Character.ENCLOSING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.FORMAT
                || Character.isISOControl(codePoint);
    }

    /**
     * Resolved monospace table font along with its box-drawing glyphs and advance metrics.
     *
     * @param family resolved font family name
     * @param size resolved font size in points
     * @param glyphs box-drawing or ASCII border glyph set
     * @param borderColumns column width of a single border glyph
     * @param unitWidth pixel advance of a single narrow column
     * @param metrics AWT font metrics for the resolved font
     */
    public record ResolvedFont(
            String family, int size, Glyphs glyphs, int borderColumns, int unitWidth, FontMetrics metrics) {
        /**
         * Validates that required font fields are non-null.
         *
         * @param family resolved font family name
         * @param size resolved font size in points
         * @param glyphs box-drawing or ASCII border glyph set
         * @param borderColumns column width of a single border glyph
         * @param unitWidth pixel advance of a single narrow column
         * @param metrics AWT font metrics for the resolved font
         */
        public ResolvedFont {
            Objects.requireNonNull(family, "family");
            Objects.requireNonNull(glyphs, "glyphs");
            Objects.requireNonNull(metrics, "metrics");
        }

        /**
         * Returns the display column count occupied by {@code codePoint} in this font.
         *
         * @param codePoint Unicode code point
         * @return column count ({@code 0} for zero-width marks, otherwise at least {@code 1})
         */
        public int columnsFor(final int codePoint) {
            if (isZeroWidthCodePoint(codePoint)) {
                return 0;
            }
            final int width = metrics.charWidth(codePoint);
            if (width <= 0) {
                return codePointDisplayWidth(codePoint);
            }
            return Math.max(1, (width + unitWidth - 1) / unitWidth);
        }
    }

    /**
     * Set of border characters used to draw Markdown tables.
     *
     * @param boxed whether Unicode box-drawing glyphs are used
     * @param topLeft top-left corner glyph
     * @param topTee top T-junction glyph
     * @param topRight top-right corner glyph
     * @param midLeft middle-left T-junction glyph
     * @param midCross interior cross junction glyph
     * @param midRight middle-right T-junction glyph
     * @param bottomLeft bottom-left corner glyph
     * @param bottomTee bottom T-junction glyph
     * @param bottomRight bottom-right corner glyph
     * @param horizontal horizontal rule glyph
     * @param vertical vertical border glyph
     */
    public record Glyphs(
            boolean boxed,
            String topLeft,
            String topTee,
            String topRight,
            String midLeft,
            String midCross,
            String midRight,
            String bottomLeft,
            String bottomTee,
            String bottomRight,
            String horizontal,
            String vertical) {
        /** Unicode box-drawing glyph set. */
        public static final Glyphs BOXED = new Glyphs(
                true,
                BOX_TOP_LEFT,
                BOX_TOP_TEE,
                BOX_TOP_RIGHT,
                BOX_MID_LEFT,
                BOX_MID_CROSS,
                BOX_MID_RIGHT,
                BOX_BOT_LEFT,
                BOX_BOT_TEE,
                BOX_BOT_RIGHT,
                BOX_HORIZONTAL,
                BOX_VERTICAL);
        /** Fallback ASCII border glyph set. */
        public static final Glyphs ASCII = new Glyphs(
                false,
                ASCII_JOIN,
                ASCII_JOIN,
                ASCII_JOIN,
                ASCII_JOIN,
                ASCII_JOIN,
                ASCII_JOIN,
                ASCII_JOIN,
                ASCII_JOIN,
                ASCII_JOIN,
                ASCII_HORIZONTAL,
                ASCII_VERTICAL);
    }
}
