package dev.turboism.ui;

import java.awt.Color;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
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

    /** Returns the most suitable showing owner window for a modal Swing dialog. */
    public static Window activeOwner() {
        final Window active =
                KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        if (active != null && active.isShowing()) {
            return active;
        }
        final Window[] windows = Window.getWindows();
        for (Window window : windows) {
            if (window.isShowing() && window.isActive()) {
                return window;
            }
        }
        // Keep a stable owner when a dialog opens immediately after another dialog closes.
        for (Window window : windows) {
            if (window instanceof Frame frame && frame.isShowing()) {
                return frame;
            }
        }
        for (int index = windows.length - 1; index >= 0; index--) {
            final Window window = windows[index];
            if (window.isShowing()) {
                return window;
            }
        }
        return null;
    }

    /** Parses a #RRGGBB hex string into a Color, or returns null when invalid. */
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

    /** Formats a Color as an uppercase #RRGGBB hex string using Locale.ROOT. */
    public static String formatHexColor(final Color color) {
        Objects.requireNonNull(color, "color");
        return String.format(Locale.ROOT, HEX_COLOR_FORMAT, color.getRed(), color.getGreen(), color.getBlue());
    }

    /** Normalizes a #RRGGBB hex string to uppercase, falling back to #000000 when invalid. */
    public static String normalizeHexColor(final String value) {
        final Color color = parseHexColor(value);
        return color == null ? DEFAULT_HEX_COLOR : formatHexColor(color);
    }
}
