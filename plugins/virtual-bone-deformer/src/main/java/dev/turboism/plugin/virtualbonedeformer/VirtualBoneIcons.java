package dev.turboism.plugin.virtualbonedeformer;

import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectStatus;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import dev.turboism.sdk.ui.resource.UiRasterImage;

/**
 * Generates crisp procedural 16x16 ARGB icons representing Virtual Bone nodes in the Parts tree.
 */
final class VirtualBoneIcons {

    private static final int ICON_SIZE = 16;
    private static final int TRANSPARENT = 0x00000000;
    private static final int JOINT_HIGHLIGHT = 0xFFFFFFFF;
    private static final int JOINT_MUTED = 0xFFCFD8DC;

    private static final int COLOR_ACTIVE_BODY = 0xFF26C6DA;
    private static final int COLOR_ACTIVE_OUTLINE = 0xFF00838F;
    private static final int COLOR_PAUSED_BODY = 0xFF90A4AE;
    private static final int COLOR_PAUSED_OUTLINE = 0xFF607D8B;
    private static final int COLOR_WARNING_BODY = 0xFFFFB74D;
    private static final int COLOR_WARNING_OUTLINE = 0xFFEF6C00;
    private static final int COLOR_ERROR_BODY = 0xFFEF5350;
    private static final int COLOR_ERROR_OUTLINE = 0xFFC62828;

    private static final UiRasterImage ACTIVE = render(COLOR_ACTIVE_BODY, COLOR_ACTIVE_OUTLINE, JOINT_HIGHLIGHT);
    private static final UiRasterImage PAUSED = render(COLOR_PAUSED_BODY, COLOR_PAUSED_OUTLINE, JOINT_MUTED);
    private static final UiRasterImage WARNING = render(COLOR_WARNING_BODY, COLOR_WARNING_OUTLINE, JOINT_HIGHLIGHT);
    private static final UiRasterImage ERROR = render(COLOR_ERROR_BODY, COLOR_ERROR_OUTLINE, JOINT_HIGHLIGHT);

    private VirtualBoneIcons() {}

    /** Returns the status-specific 16x16 Parts tree icon for a virtual bone node. */
    static UiRasterImage forStatus(final PartsTreeCustomObjectStatus status) {
        return switch (status) {
            case ACTIVE -> ACTIVE;
            case PAUSED -> PAUSED;
            case WARNING -> WARNING;
            case ERROR -> ERROR;
        };
    }

    /** Returns the status-specific 16x16 Deformer tree icon for a virtual bone node. */
    static UiRasterImage forStatus(final DeformerTreeCustomObjectStatus status) {
        return switch (status) {
            case ACTIVE -> ACTIVE;
            case PAUSED -> PAUSED;
            case WARNING -> WARNING;
            case ERROR -> ERROR;
        };
    }

    /** Draws a Spine-style diagonal bone wedge with a root joint ring. */
    private static UiRasterImage render(final int bodyColor, final int outlineColor, final int jointColor) {
        final int[] pixels = new int[ICON_SIZE * ICON_SIZE];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = TRANSPARENT;
        }
        // Diagonal tapered bone shaft from (3, 12) toward tip (13, 2).
        for (int step = 0; step <= 10; step++) {
            final int cx = 3 + step;
            final int cy = 12 - step;
            final int halfWidth = step < 3 ? 2 : (step < 7 ? 1 : 0);
            for (int dy = -halfWidth; dy <= halfWidth; dy++) {
                for (int dx = -halfWidth; dx <= halfWidth; dx++) {
                    if (Math.abs(dx) + Math.abs(dy) <= halfWidth) {
                        final int px = cx + dx;
                        final int py = cy + dy;
                        if (px >= 1 && px < ICON_SIZE - 1 && py >= 1 && py < ICON_SIZE - 1) {
                            final boolean edge = Math.abs(dx) + Math.abs(dy) == halfWidth;
                            pixels[py * ICON_SIZE + px] = edge ? outlineColor : bodyColor;
                        }
                    }
                }
            }
        }
        // Root joint highlight centered at (3, 12).
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                final int px = 3 + dx;
                final int py = 12 + dy;
                if (px >= 1 && px < ICON_SIZE - 1 && py >= 1 && py < ICON_SIZE - 1) {
                    pixels[py * ICON_SIZE + px] = jointColor;
                }
            }
        }
        return new UiRasterImage(ICON_SIZE, ICON_SIZE, pixels);
    }
}
