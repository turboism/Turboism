package dev.turboism.shell;

import java.awt.Color;
import java.awt.Component;
import javax.swing.UIManager;

/**
 * Dynamic semantic color tokens for runtime-owned shell windows.
 *
 * <p>Resolves dark and light palettes on demand from the active {@link UIManager} surface luminance
 * so live look-and-feel switches update cleanly without hardcoded single-theme RGB palettes.</p>
 */
final class ShellThemeTokens {

    private static final int DARK_LUMA_THRESHOLD = 128;

    // Log level & metadata colors
    private static final Color LOG_TRACE_LIGHT = new Color(0x5F6368);
    private static final Color LOG_TRACE_DARK = new Color(0xA0A7B4);
    private static final Color LOG_DEBUG_LIGHT = new Color(0x0057B8);
    private static final Color LOG_DEBUG_DARK = new Color(0x6CB6FF);
    private static final Color LOG_INFO_BADGE_LIGHT = new Color(0x1A7F37);
    private static final Color LOG_INFO_BADGE_DARK = new Color(0x3FB950);
    private static final Color LOG_WARN_LIGHT = new Color(0x8A5A00);
    private static final Color LOG_WARN_DARK = new Color(0xFFD166);
    private static final Color LOG_ERROR_LIGHT = new Color(0xB00020);
    private static final Color LOG_ERROR_DARK = new Color(0xFF6B6B);
    private static final Color LOG_TIMESTAMP_LIGHT = new Color(0x6E7781);
    private static final Color LOG_TIMESTAMP_DARK = new Color(0x8B949E);
    private static final Color LOG_SOURCE_LIGHT = new Color(0x0969DA);
    private static final Color LOG_SOURCE_DARK = new Color(0x79C0FF);

    // Semantic foregrounds
    private static final Color MUTED_LIGHT = new Color(0x5F6368);
    private static final Color MUTED_DARK = new Color(0x9AA0A6);
    private static final Color SUCCESS_LIGHT = new Color(0x1A7F37);
    private static final Color SUCCESS_DARK = new Color(0x93D69A);
    private static final Color WARNING_LIGHT = new Color(0x8A5A00);
    private static final Color WARNING_DARK = new Color(0xFFD166);
    private static final Color ERROR_LIGHT = new Color(0xB00020);
    private static final Color ERROR_DARK = new Color(0xFFB4AB);
    private static final Color LINK_LIGHT = new Color(0x155DFC);
    private static final Color LINK_DARK = new Color(0x8AB4F8);

    // Surfaces & borders
    private static final Color CARD_BG_LIGHT = new Color(0xF8F9FA);
    private static final Color CARD_BG_DARK = new Color(0x292A2D);
    private static final Color CARD_SUBTLE_BG_LIGHT = new Color(0xF1F3F5);
    private static final Color CARD_SUBTLE_BG_DARK = new Color(0x1F2024);
    private static final Color BORDER_LIGHT = new Color(0xD0D5DD);
    private static final Color BORDER_DARK = new Color(0x44474F);

    // Action accents
    private static final Color PRIMARY_BG_LIGHT = new Color(0x155DFC);
    private static final Color PRIMARY_FG_LIGHT = Color.WHITE;
    private static final Color PRIMARY_BG_DARK = new Color(0x0166BC);
    private static final Color PRIMARY_FG_DARK = new Color(0xD7E5FF);
    private static final Color DESTRUCTIVE_BORDER_LIGHT = new Color(0xF1B0B7);
    private static final Color DESTRUCTIVE_BORDER_DARK = new Color(0x93000A);

    // Semantic badge pills
    private static final BadgeColors OFFICIAL_LIGHT =
            new BadgeColors(new Color(0xDCFCE7), new Color(0x166534), new Color(0x86EFAC));
    private static final BadgeColors OFFICIAL_DARK =
            new BadgeColors(new Color(0x084F21), new Color(0xAEF3B4), new Color(0x1E6B3A));

    private static final BadgeColors THIRD_PARTY_LIGHT =
            new BadgeColors(new Color(0xFEE2E2), new Color(0x991B1B), new Color(0xFCA5A5));
    private static final BadgeColors THIRD_PARTY_DARK =
            new BadgeColors(new Color(0x93000A), new Color(0xFFDAD6), new Color(0xB3261E));

    private static final BadgeColors NEUTRAL_LIGHT =
            new BadgeColors(new Color(0xF3F4F6), new Color(0x374151), new Color(0xD0D5DD));
    private static final BadgeColors NEUTRAL_DARK =
            new BadgeColors(new Color(0x343538), new Color(0xC5C6D0), new Color(0x44474F));

    private static final BadgeColors HOT_RELOAD_SUPPORTED_LIGHT =
            new BadgeColors(new Color(0xDCFCE7), new Color(0x166534), new Color(0x86EFAC));
    private static final BadgeColors HOT_RELOAD_SUPPORTED_DARK =
            new BadgeColors(new Color(0x084F21), new Color(0xAEF3B4), new Color(0x1E6B3A));

    private static final BadgeColors HOT_RELOAD_RESTART_LIGHT =
            new BadgeColors(new Color(0xFEF3C7), new Color(0x8A5A00), new Color(0xF5D08A));
    private static final BadgeColors HOT_RELOAD_RESTART_DARK =
            new BadgeColors(new Color(0x4A3200), new Color(0xFFD166), new Color(0x7A5600));

    private static final BadgeColors LIKE_ACTIVE_LIGHT =
            new BadgeColors(new Color(0xFFF1F2), new Color(0xBE123C), new Color(0xFECDD3));
    private static final BadgeColors LIKE_ACTIVE_DARK =
            new BadgeColors(new Color(0x5C1124), new Color(0xFFB4C1), new Color(0x8C1D3B));

    private static final BadgeColors SEGMENT_ACTIVE_LIGHT =
            new BadgeColors(new Color(0xD8E2FF), new Color(0x001A43), new Color(0x9CB1E2));
    private static final BadgeColors SEGMENT_ACTIVE_DARK =
            new BadgeColors(new Color(0x2E436E), new Color(0xD8E2FF), new Color(0x495E8B));

    // README HTML CSS hex constants
    private static final String CODE_BG_LIGHT_HEX = "#f3f4f6";
    private static final String CODE_BG_DARK_HEX = "#34373b";
    private static final String TABLE_BORDER_LIGHT_HEX = "#d0d5dd";
    private static final String TABLE_BORDER_DARK_HEX = "#636870";
    private static final String BLOCKQUOTE_LIGHT_HEX = "#5f6368";
    private static final String BLOCKQUOTE_DARK_HEX = "#c3c7cc";
    private static final String LINK_LIGHT_HEX = "#155dfc";
    private static final String LINK_DARK_HEX = "#8ab4f8";

    record BadgeColors(Color background, Color foreground, Color border) {}

    private ShellThemeTokens() {}

    /** Reports whether the active Look and Feel surface background is dark. */
    static boolean isDark() {
        Color surface = UIManager.getColor("Panel.background");
        if (surface == null) {
            surface = UIManager.getColor("TextPane.background");
        }
        return isDark(surface);
    }

    /** Reports whether a component's current surface background is dark. */
    static boolean isDark(final Component component) {
        if (component != null && component.getBackground() != null) {
            return isDark(component.getBackground());
        }
        return isDark();
    }

    /** Reports whether the given color has perceived luminance below the dark threshold. */
    static boolean isDark(final Color color) {
        if (color == null) {
            return false;
        }
        return (color.getRed() * 299 + color.getGreen() * 587 + color.getBlue() * 114) / 1_000 < DARK_LUMA_THRESHOLD;
    }

    static Color logTrace(final boolean dark) {
        return dark ? LOG_TRACE_DARK : LOG_TRACE_LIGHT;
    }

    static Color logDebug(final boolean dark) {
        return dark ? LOG_DEBUG_DARK : LOG_DEBUG_LIGHT;
    }

    static Color logInfoBadge(final boolean dark) {
        return dark ? LOG_INFO_BADGE_DARK : LOG_INFO_BADGE_LIGHT;
    }

    static Color logWarn(final boolean dark) {
        return dark ? LOG_WARN_DARK : LOG_WARN_LIGHT;
    }

    static Color logError(final boolean dark) {
        return dark ? LOG_ERROR_DARK : LOG_ERROR_LIGHT;
    }

    static Color logTimestamp(final boolean dark) {
        return dark ? LOG_TIMESTAMP_DARK : LOG_TIMESTAMP_LIGHT;
    }

    static Color logSource(final boolean dark) {
        return dark ? LOG_SOURCE_DARK : LOG_SOURCE_LIGHT;
    }

    static Color mutedForeground() {
        return mutedForeground(isDark());
    }

    static Color mutedForeground(final boolean dark) {
        return dark ? MUTED_DARK : MUTED_LIGHT;
    }

    static Color successForeground() {
        return successForeground(isDark());
    }

    static Color successForeground(final boolean dark) {
        return dark ? SUCCESS_DARK : SUCCESS_LIGHT;
    }

    static Color warningForeground() {
        return warningForeground(isDark());
    }

    static Color warningForeground(final boolean dark) {
        return dark ? WARNING_DARK : WARNING_LIGHT;
    }

    static Color errorForeground() {
        return errorForeground(isDark());
    }

    static Color errorForeground(final boolean dark) {
        return dark ? ERROR_DARK : ERROR_LIGHT;
    }

    static Color linkForeground() {
        return linkForeground(isDark());
    }

    static Color linkForeground(final boolean dark) {
        return dark ? LINK_DARK : LINK_LIGHT;
    }

    static Color cardBackground() {
        return cardBackground(isDark());
    }

    static Color cardBackground(final boolean dark) {
        return dark ? CARD_BG_DARK : CARD_BG_LIGHT;
    }

    static Color cardSubtleBackground() {
        return cardSubtleBackground(isDark());
    }

    static Color cardSubtleBackground(final boolean dark) {
        return dark ? CARD_SUBTLE_BG_DARK : CARD_SUBTLE_BG_LIGHT;
    }

    static Color borderColor() {
        return borderColor(isDark());
    }

    static Color borderColor(final boolean dark) {
        return dark ? BORDER_DARK : BORDER_LIGHT;
    }

    static Color primaryActionBackground() {
        return primaryActionBackground(isDark());
    }

    static Color primaryActionBackground(final boolean dark) {
        return dark ? PRIMARY_BG_DARK : PRIMARY_BG_LIGHT;
    }

    static Color primaryActionForeground() {
        return primaryActionForeground(isDark());
    }

    static Color primaryActionForeground(final boolean dark) {
        return dark ? PRIMARY_FG_DARK : PRIMARY_FG_LIGHT;
    }

    static Color destructiveBorder() {
        return destructiveBorder(isDark());
    }

    static Color destructiveBorder(final boolean dark) {
        return dark ? DESTRUCTIVE_BORDER_DARK : DESTRUCTIVE_BORDER_LIGHT;
    }

    static BadgeColors officialBadge() {
        return officialBadge(isDark());
    }

    static BadgeColors officialBadge(final boolean dark) {
        return dark ? OFFICIAL_DARK : OFFICIAL_LIGHT;
    }

    static BadgeColors thirdPartyBadge() {
        return thirdPartyBadge(isDark());
    }

    static BadgeColors thirdPartyBadge(final boolean dark) {
        return dark ? THIRD_PARTY_DARK : THIRD_PARTY_LIGHT;
    }

    static BadgeColors neutralBadge() {
        return neutralBadge(isDark());
    }

    static BadgeColors neutralBadge(final boolean dark) {
        return dark ? NEUTRAL_DARK : NEUTRAL_LIGHT;
    }

    static BadgeColors hotReloadSupportedBadge() {
        return hotReloadSupportedBadge(isDark());
    }

    static BadgeColors hotReloadSupportedBadge(final boolean dark) {
        return dark ? HOT_RELOAD_SUPPORTED_DARK : HOT_RELOAD_SUPPORTED_LIGHT;
    }

    static BadgeColors hotReloadRestartBadge() {
        return hotReloadRestartBadge(isDark());
    }

    static BadgeColors hotReloadRestartBadge(final boolean dark) {
        return dark ? HOT_RELOAD_RESTART_DARK : HOT_RELOAD_RESTART_LIGHT;
    }

    static BadgeColors likeActiveBadge() {
        return likeActiveBadge(isDark());
    }

    static BadgeColors likeActiveBadge(final boolean dark) {
        return dark ? LIKE_ACTIVE_DARK : LIKE_ACTIVE_LIGHT;
    }

    static BadgeColors segmentActiveBadge() {
        return segmentActiveBadge(isDark());
    }

    static BadgeColors segmentActiveBadge(final boolean dark) {
        return dark ? SEGMENT_ACTIVE_DARK : SEGMENT_ACTIVE_LIGHT;
    }

    static String codeBlockBackgroundHex(final boolean dark) {
        return dark ? CODE_BG_DARK_HEX : CODE_BG_LIGHT_HEX;
    }

    static String tableBorderHex(final boolean dark) {
        return dark ? TABLE_BORDER_DARK_HEX : TABLE_BORDER_LIGHT_HEX;
    }

    static String blockquoteHex(final boolean dark) {
        return dark ? BLOCKQUOTE_DARK_HEX : BLOCKQUOTE_LIGHT_HEX;
    }

    static String linkHex(final boolean dark) {
        return dark ? LINK_DARK_HEX : LINK_LIGHT_HEX;
    }

    static String toHex(final Color color) {
        return String.format("#%06x", color.getRGB() & 0xffffff);
    }
}
