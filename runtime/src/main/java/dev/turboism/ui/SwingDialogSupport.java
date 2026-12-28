package dev.turboism.ui;

import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.Color;
import java.awt.Window;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Provides shared Swing dialog owner lookup and #RRGGBB hex color helpers. */
public final class SwingDialogSupport {
    private static final Pattern HEX_COLOR_PATTERN = Pattern.compile("#[0-9A-Fa-f]{6}");
    private static final String HEX_COLOR_FORMAT = "#%02X%02X%02X";
    private static final String DEFAULT_HEX_COLOR = "#000000";
    private static final int HEX_PREFIX_LENGTH = 1;
    private static final int HEX_RADIX = 16;
    private static final int RED_SHIFT = 16;
    private static final int GREEN_SHIFT = 8;
    private static final int CHANNEL_MASK = 0xFF;

    private SwingDialogSupport() {}

    /**
     * Returns the most suitable showing owner window for a modal Swing dialog.
     *
     * @return the active owner
     */
    public static Window activeOwner() {
        return TurboismWindowFactory.editorOwner();
    }

    /**
     * Parses a #RRGGBB hex string into a Color, or returns null when invalid.
     *
     * @param hex the hex
     * @return the parse hex color
     */
    public static Color parseHexColor(final String hex) {
        if (hex == null || !HEX_COLOR_PATTERN.matcher(hex).matches()) {
            return null;
        }
        try {
            final int value = Integer.parseInt(hex.substring(HEX_PREFIX_LENGTH), HEX_RADIX);
            return new Color(
                    (value >> RED_SHIFT) & CHANNEL_MASK, (value >> GREEN_SHIFT) & CHANNEL_MASK, value & CHANNEL_MASK);
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    /**
     * Formats a Color as an uppercase #RRGGBB hex string using Locale.ROOT.
     *
     * @param color the color
     * @return the format hex color
     */
    public static String formatHexColor(final Color color) {
        Objects.requireNonNull(color, "color");
        return String.format(Locale.ROOT, HEX_COLOR_FORMAT, color.getRed(), color.getGreen(), color.getBlue());
    }

    /**
     * Normalizes a #RRGGBB hex string to uppercase, falling back to #000000 when invalid.
     *
     * @param value the value
     * @return the normalize hex color
     */
    public static String normalizeHexColor(final String value) {
        final Color color = parseHexColor(value);
        return color == null ? DEFAULT_HEX_COLOR : formatHexColor(color);
    }
}
