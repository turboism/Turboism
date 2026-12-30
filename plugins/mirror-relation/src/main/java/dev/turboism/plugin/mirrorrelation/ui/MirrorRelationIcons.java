package dev.turboism.plugin.mirrorrelation.ui;

import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import dev.turboism.sdk.ui.resource.UiRasterImage;

/**
 * Generates crisp procedural 16x16 ARGB icons representing Mirror Relation nodes in the Parts tree.
 */
public final class MirrorRelationIcons {

    private static final int ICON_SIZE = 16;
    private static final int TRANSPARENT = 0x00000000;
    private static final int AXIS_COLOR_ACTIVE = 0xFFFFFFFF;
    private static final int AXIS_COLOR_MUTED = 0xFFB0BEC5;

    private static final int COLOR_ACTIVE_PRIMARY = 0xFF4FC3F7;
    private static final int COLOR_ACTIVE_ACCENT = 0xFF29B6F6;
    private static final int COLOR_PAUSED_PRIMARY = 0xFF90A4AE;
    private static final int COLOR_PAUSED_ACCENT = 0xFF78909C;
    private static final int COLOR_WARNING_PRIMARY = 0xFFFFB74D;
    private static final int COLOR_WARNING_ACCENT = 0xFFFF9800;
    private static final int COLOR_ERROR_PRIMARY = 0xFFEF5350;
    private static final int COLOR_ERROR_ACCENT = 0xFFE53935;

    private static final UiRasterImage ACTIVE = render(COLOR_ACTIVE_PRIMARY, COLOR_ACTIVE_ACCENT, AXIS_COLOR_ACTIVE);
    private static final UiRasterImage PAUSED = render(COLOR_PAUSED_PRIMARY, COLOR_PAUSED_ACCENT, AXIS_COLOR_MUTED);
    private static final UiRasterImage WARNING = render(COLOR_WARNING_PRIMARY, COLOR_WARNING_ACCENT, AXIS_COLOR_ACTIVE);
    private static final UiRasterImage ERROR = render(COLOR_ERROR_PRIMARY, COLOR_ERROR_ACCENT, AXIS_COLOR_ACTIVE);

    private MirrorRelationIcons() {}

    /**
     * Returns the status-specific 16x16 Parts tree icon.
     *
     * @param status Parts tree custom object status
     * @return pre-rendered 16x16 ARGB icon image
     */
    public static UiRasterImage forStatus(final PartsTreeCustomObjectStatus status) {
        return switch (status) {
            case ACTIVE -> ACTIVE;
            case PAUSED -> PAUSED;
            case WARNING -> WARNING;
            case ERROR -> ERROR;
        };
    }

    /** Draws mirrored left/right chevrons flanking a central dashed symmetry axis. */
    private static UiRasterImage render(final int leftColor, final int rightColor, final int axisColor) {
        final int[] pixels = new int[ICON_SIZE * ICON_SIZE];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = TRANSPARENT;
        }
        // Central vertical dashed symmetry plane at columns 7..8.
        for (int y = 1; y < ICON_SIZE - 1; y++) {
            if (y % 3 != 0) {
                pixels[y * ICON_SIZE + 7] = axisColor;
                pixels[y * ICON_SIZE + 8] = axisColor;
            }
        }
        // Left solid mirrored wing (pointing away from axis) and right matching mirrored wing.
        for (int y = 3; y <= 12; y++) {
            final int dy = Math.abs(y - 7);
            final int span = Math.max(1, 5 - dy);
            for (int dx = 0; dx < span; dx++) {
                final int lx = 5 - dx;
                final int rx = 10 + dx;
                if (lx >= 1 && lx <= 5) {
                    pixels[y * ICON_SIZE + lx] = leftColor;
                }
                if (rx >= 10 && rx <= 14) {
                    pixels[y * ICON_SIZE + rx] = rightColor;
                }
            }
        }
        return new UiRasterImage(ICON_SIZE, ICON_SIZE, pixels);
    }
}
