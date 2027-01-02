package dev.turboism.shell.shared;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Color;
import java.awt.Component;

/**
 * Dynamic semantic color tokens for runtime-owned shell windows.
 *
 * <p>Delegates shared semantic colors and polarity resolution to {@link TurboismThemeTokens} while
 * keeping runtime-only log level and marketplace badge palettes local.</p>
 */
public final class ShellThemeTokens {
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
    private static final BadgeColors WARNING_BANNER_LIGHT =
            new BadgeColors(new Color(0xFEF3C7), new Color(0x8A5A00), new Color(0xF5D08A));
    private static final BadgeColors WARNING_BANNER_DARK =
            new BadgeColors(new Color(0x4A3200), new Color(0xFFD166), new Color(0x7A5600));

    /** Shell UI badge colors type. */
    public record BadgeColors(Color background, Color foreground, Color border) {}

    private ShellThemeTokens() {}
    /**
     * Reports whether the active Look and Feel surface background is dark.
     *
     * @return the result
     */
    public static boolean isDark() {
        return TurboismThemeTokens.isDark();
    }
    /**
     * Reports whether a component's current surface background is dark.
     *
     * @param component the component
     * @return the result
     */
    public static boolean isDark(final Component component) {
        return TurboismThemeTokens.isDark(component);
    }
    /**
     * Reports whether the given color has perceived luminance below the dark threshold.
     *
     * @param color the color
     * @return the result
     */
    public static boolean isDark(final Color color) {
        return TurboismThemeTokens.isDark(color);
    }

    /**
     * Handles log trace.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color logTrace(final boolean dark) {
        return dark ? LOG_TRACE_DARK : LOG_TRACE_LIGHT;
    }

    /**
     * Handles log debug.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color logDebug(final boolean dark) {
        return dark ? LOG_DEBUG_DARK : LOG_DEBUG_LIGHT;
    }

    /**
     * Handles log info badge.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color logInfoBadge(final boolean dark) {
        return dark ? LOG_INFO_BADGE_DARK : LOG_INFO_BADGE_LIGHT;
    }

    /**
     * Handles log warn.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color logWarn(final boolean dark) {
        return dark ? LOG_WARN_DARK : LOG_WARN_LIGHT;
    }

    /**
     * Handles log error.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color logError(final boolean dark) {
        return dark ? LOG_ERROR_DARK : LOG_ERROR_LIGHT;
    }

    /**
     * Handles log timestamp.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color logTimestamp(final boolean dark) {
        return dark ? LOG_TIMESTAMP_DARK : LOG_TIMESTAMP_LIGHT;
    }

    /**
     * Handles log source.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color logSource(final boolean dark) {
        return dark ? LOG_SOURCE_DARK : LOG_SOURCE_LIGHT;
    }

    /**
     * Handles muted foreground.
     *
     * @return the result
     */
    public static Color mutedForeground() {
        return TurboismThemeTokens.textMuted();
    }

    /**
     * Handles muted foreground.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color mutedForeground(final boolean dark) {
        return TurboismThemeTokens.textMuted(dark);
    }

    /**
     * Handles success foreground.
     *
     * @return the result
     */
    public static Color successForeground() {
        return TurboismThemeTokens.successForeground();
    }

    /**
     * Handles success foreground.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color successForeground(final boolean dark) {
        return TurboismThemeTokens.successForeground(dark);
    }

    /**
     * Handles warning foreground.
     *
     * @return the result
     */
    public static Color warningForeground() {
        return TurboismThemeTokens.warningForeground();
    }

    /**
     * Handles warning foreground.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color warningForeground(final boolean dark) {
        return TurboismThemeTokens.warningForeground(dark);
    }

    /**
     * Handles error foreground.
     *
     * @return the result
     */
    public static Color errorForeground() {
        return TurboismThemeTokens.errorForeground();
    }

    /**
     * Handles error foreground.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color errorForeground(final boolean dark) {
        return TurboismThemeTokens.errorForeground(dark);
    }

    /**
     * Handles link foreground.
     *
     * @return the result
     */
    public static Color linkForeground() {
        return TurboismThemeTokens.linkForeground();
    }

    /**
     * Handles link foreground.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color linkForeground(final boolean dark) {
        return TurboismThemeTokens.linkForeground(dark);
    }

    /**
     * Handles card background.
     *
     * @return the result
     */
    public static Color cardBackground() {
        return TurboismThemeTokens.cardBackground();
    }

    /**
     * Handles card background.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color cardBackground(final boolean dark) {
        return TurboismThemeTokens.cardBackground(dark);
    }

    /**
     * Handles card subtle background.
     *
     * @return the result
     */
    public static Color cardSubtleBackground() {
        return TurboismThemeTokens.cardSubtleBackground();
    }

    /**
     * Handles card subtle background.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color cardSubtleBackground(final boolean dark) {
        return TurboismThemeTokens.cardSubtleBackground(dark);
    }

    /**
     * Handles border color.
     *
     * @return the result
     */
    public static Color borderColor() {
        return TurboismThemeTokens.borderColor();
    }

    /**
     * Handles border color.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color borderColor(final boolean dark) {
        return TurboismThemeTokens.borderColor(dark);
    }

    /**
     * Handles primary action background.
     *
     * @return the result
     */
    public static Color primaryActionBackground() {
        return TurboismThemeTokens.primaryActionBackground();
    }

    /**
     * Handles primary action background.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color primaryActionBackground(final boolean dark) {
        return TurboismThemeTokens.primaryActionBackground(dark);
    }

    /**
     * Handles primary action foreground.
     *
     * @return the result
     */
    public static Color primaryActionForeground() {
        return TurboismThemeTokens.primaryActionForeground();
    }

    /**
     * Handles primary action foreground.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color primaryActionForeground(final boolean dark) {
        return TurboismThemeTokens.primaryActionForeground(dark);
    }

    /**
     * Handles destructive border.
     *
     * @return the result
     */
    public static Color destructiveBorder() {
        return TurboismThemeTokens.destructiveBorder();
    }

    /**
     * Handles destructive border.
     *
     * @param dark the dark
     * @return the result
     */
    public static Color destructiveBorder(final boolean dark) {
        return TurboismThemeTokens.destructiveBorder(dark);
    }

    /**
     * Handles official badge.
     *
     * @return the result
     */
    public static BadgeColors officialBadge() {
        return officialBadge(isDark());
    }

    /**
     * Handles official badge.
     *
     * @param dark the dark
     * @return the result
     */
    public static BadgeColors officialBadge(final boolean dark) {
        return dark ? OFFICIAL_DARK : OFFICIAL_LIGHT;
    }

    /**
     * Handles third party badge.
     *
     * @return the result
     */
    public static BadgeColors thirdPartyBadge() {
        return thirdPartyBadge(isDark());
    }

    /**
     * Handles third party badge.
     *
     * @param dark the dark
     * @return the result
     */
    public static BadgeColors thirdPartyBadge(final boolean dark) {
        return dark ? THIRD_PARTY_DARK : THIRD_PARTY_LIGHT;
    }

    /**
     * Handles neutral badge.
     *
     * @return the result
     */
    public static BadgeColors neutralBadge() {
        return neutralBadge(isDark());
    }

    /**
     * Handles neutral badge.
     *
     * @param dark the dark
     * @return the result
     */
    public static BadgeColors neutralBadge(final boolean dark) {
        return dark ? NEUTRAL_DARK : NEUTRAL_LIGHT;
    }

    /**
     * Handles hot reload supported badge.
     *
     * @return the result
     */
    public static BadgeColors hotReloadSupportedBadge() {
        return hotReloadSupportedBadge(isDark());
    }

    /**
     * Handles hot reload supported badge.
     *
     * @param dark the dark
     * @return the result
     */
    public static BadgeColors hotReloadSupportedBadge(final boolean dark) {
        return dark ? HOT_RELOAD_SUPPORTED_DARK : HOT_RELOAD_SUPPORTED_LIGHT;
    }

    /**
     * Handles hot reload restart badge.
     *
     * @return the result
     */
    public static BadgeColors hotReloadRestartBadge() {
        return hotReloadRestartBadge(isDark());
    }

    /**
     * Handles hot reload restart badge.
     *
     * @param dark the dark
     * @return the result
     */
    public static BadgeColors hotReloadRestartBadge(final boolean dark) {
        return dark ? HOT_RELOAD_RESTART_DARK : HOT_RELOAD_RESTART_LIGHT;
    }

    /**
     * Handles like active badge.
     *
     * @return the result
     */
    public static BadgeColors likeActiveBadge() {
        return likeActiveBadge(isDark());
    }

    /**
     * Handles like active badge.
     *
     * @param dark the dark
     * @return the result
     */
    public static BadgeColors likeActiveBadge(final boolean dark) {
        return dark ? LIKE_ACTIVE_DARK : LIKE_ACTIVE_LIGHT;
    }

    /**
     * Handles segment active badge.
     *
     * @return the result
     */
    public static BadgeColors segmentActiveBadge() {
        return segmentActiveBadge(isDark());
    }

    /**
     * Handles segment active badge.
     *
     * @param dark the dark
     * @return the result
     */
    public static BadgeColors segmentActiveBadge(final boolean dark) {
        return dark ? SEGMENT_ACTIVE_DARK : SEGMENT_ACTIVE_LIGHT;
    }

    /**
     * Returns warning banner badge colors for the active Look and Feel polarity.
     *
     * @return the warning banner colors
     */
    public static BadgeColors warningBanner() {
        return warningBanner(isDark());
    }

    /**
     * Returns warning banner badge colors for the requested theme polarity.
     *
     * @param dark whether dark theme colors should be returned
     * @return the warning banner colors
     */
    public static BadgeColors warningBanner(final boolean dark) {
        return dark ? WARNING_BANNER_DARK : WARNING_BANNER_LIGHT;
    }

    /**
     * Handles code block background hex.
     *
     * @param dark the dark
     * @return the result
     */
    public static String codeBlockBackgroundHex(final boolean dark) {
        return TurboismThemeTokens.codeBlockBackgroundHex(dark);
    }

    /**
     * Handles table border hex.
     *
     * @param dark the dark
     * @return the result
     */
    public static String tableBorderHex(final boolean dark) {
        return TurboismThemeTokens.tableBorderHex(dark);
    }

    /**
     * Handles blockquote hex.
     *
     * @param dark the dark
     * @return the result
     */
    public static String blockquoteHex(final boolean dark) {
        return TurboismThemeTokens.blockquoteHex(dark);
    }

    /**
     * Handles link hex.
     *
     * @param dark the dark
     * @return the result
     */
    public static String linkHex(final boolean dark) {
        return TurboismThemeTokens.linkHex(dark);
    }

    /**
     * Handles to hex.
     *
     * @param color the color
     * @return the result
     */
    public static String toHex(final Color color) {
        return TurboismThemeTokens.toHex(color);
    }
}
