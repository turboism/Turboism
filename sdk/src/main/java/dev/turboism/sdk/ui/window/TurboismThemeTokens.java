package dev.turboism.sdk.ui.window;

import dev.turboism.sdk.ui.UiHostColorMode;
import java.awt.Color;
import java.awt.Component;
import java.util.Objects;
import javax.swing.UIManager;

/**
 * Shared semantic color tokens for Turboism shell and plugin-owned Swing windows.
 *
 * <p>Like {@link TurboismWindowFactory}, this utility lives in {@code dev.turboism.sdk.ui.window}
 * so {@code dev.turboism.sdk.ui} and {@code UiHostCapabilityService} remain free of AWT and Swing
 * types. Every method is headless-safe and resolves paired Light and Dark palettes dynamically from
 * the active {@link UIManager} surface luminance or an explicit {@link UiHostColorMode}.</p>
 */
public final class TurboismThemeTokens {

    private static final int DARK_LUMA_THRESHOLD = 128;

    // Surfaces & inputs
    private static final Color SURFACE_BG_LIGHT = new Color(0xFFFFFF);
    private static final Color SURFACE_BG_DARK = new Color(0x202020);
    private static final Color SURFACE_SUBTLE_BG_LIGHT = new Color(0xF4F5F7);
    private static final Color SURFACE_SUBTLE_BG_DARK = new Color(0x1B1B1C);
    private static final Color CARD_BG_LIGHT = new Color(0xF8F9FA);
    private static final Color CARD_BG_DARK = new Color(0x292A2D);
    private static final Color CARD_SUBTLE_BG_LIGHT = new Color(0xF1F3F5);
    private static final Color CARD_SUBTLE_BG_DARK = new Color(0x1F2024);
    private static final Color INPUT_BG_LIGHT = new Color(0xFFFFFF);
    private static final Color INPUT_BG_DARK = new Color(0x1B1B1C);

    // Borders
    private static final Color BORDER_LIGHT = new Color(0xD0D5DD);
    private static final Color BORDER_DARK = new Color(0x44474F);
    private static final Color DESTRUCTIVE_BORDER_LIGHT = new Color(0xF1B0B7);
    private static final Color DESTRUCTIVE_BORDER_DARK = new Color(0x93000A);

    // Text & semantic foregrounds
    private static final Color TEXT_PRIMARY_LIGHT = new Color(0x1F2937);
    private static final Color TEXT_PRIMARY_DARK = new Color(0xE5E2E1);
    private static final Color TEXT_MUTED_LIGHT = new Color(0x5F6368);
    private static final Color TEXT_MUTED_DARK = new Color(0x9AA0A6);
    private static final Color LINK_LIGHT = new Color(0x155DFC);
    private static final Color LINK_DARK = new Color(0x8AB4F8);
    private static final Color SUCCESS_LIGHT = new Color(0x1A7F37);
    private static final Color SUCCESS_DARK = new Color(0x93D69A);
    private static final Color WARNING_LIGHT = new Color(0x8A5A00);
    private static final Color WARNING_DARK = new Color(0xFFD166);
    private static final Color ERROR_LIGHT = new Color(0xB00020);
    private static final Color ERROR_DARK = new Color(0xFFB4AB);

    // Action accents
    private static final Color PRIMARY_BG_LIGHT = new Color(0x155DFC);
    private static final Color PRIMARY_FG_LIGHT = Color.WHITE;
    private static final Color PRIMARY_BG_DARK = new Color(0x0166BC);
    private static final Color PRIMARY_FG_DARK = new Color(0xD7E5FF);
    private static final Color SECONDARY_BG_LIGHT = new Color(0xF3F4F6);
    private static final Color SECONDARY_FG_LIGHT = new Color(0x1F2937);
    private static final Color SECONDARY_BG_DARK = new Color(0x353535);
    private static final Color SECONDARY_FG_DARK = new Color(0xE5E2E1);

    // Status banners
    private static final BannerColors INFO_BANNER_LIGHT =
            new BannerColors(new Color(0xEFF6FF), new Color(0x1E3A8A), new Color(0x93C5FD));
    private static final BannerColors INFO_BANNER_DARK =
            new BannerColors(new Color(0x1F2A38), new Color(0xE5E2E1), new Color(0x4590FD));
    private static final BannerColors SUCCESS_BANNER_LIGHT =
            new BannerColors(new Color(0xECFDF5), new Color(0x166534), new Color(0x86EFAC));
    private static final BannerColors SUCCESS_BANNER_DARK =
            new BannerColors(new Color(0x1A3324), new Color(0xA7F3D0), new Color(0x2E6F40));
    private static final BannerColors WARNING_BANNER_LIGHT =
            new BannerColors(new Color(0xFFFBEB), new Color(0x8A5A00), new Color(0xF5D08A));
    private static final BannerColors WARNING_BANNER_DARK =
            new BannerColors(new Color(0x4A3200), new Color(0xFFD166), new Color(0x7A5600));
    private static final BannerColors ERROR_BANNER_LIGHT =
            new BannerColors(new Color(0xFEF2F2), new Color(0x991B1B), new Color(0xFCA5A5));
    private static final BannerColors ERROR_BANNER_DARK =
            new BannerColors(new Color(0x3A1B1E), new Color(0xFFB4AB), new Color(0x8B3A3E));

    // Table highlight pairs
    private static final HighlightColors TABLE_HIGHLIGHT_LIGHT =
            new HighlightColors(new Color(0xFFF4C8), new Color(0x1F2937));
    private static final HighlightColors TABLE_HIGHLIGHT_DARK =
            new HighlightColors(new Color(0x4A3B12), new Color(0xFFF3C4));

    // HTML / CSS hex helpers
    private static final String CODE_BG_LIGHT_HEX = "#f3f4f6";
    private static final String CODE_BG_DARK_HEX = "#34373b";
    private static final String TABLE_BORDER_LIGHT_HEX = "#d0d5dd";
    private static final String TABLE_BORDER_DARK_HEX = "#636870";
    private static final String BLOCKQUOTE_LIGHT_HEX = "#5f6368";
    private static final String BLOCKQUOTE_DARK_HEX = "#c3c7cc";
    private static final String LINK_LIGHT_HEX = "#155dfc";
    private static final String LINK_DARK_HEX = "#8ab4f8";

    /**
     * Semantic color triplet for status banners.
     *
     * @param background the banner fill color
     * @param foreground the contrasting banner text and icon color
     * @param border the banner outline color
     */
    public record BannerColors(Color background, Color foreground, Color border) {
        /**
         * Creates a validated banner color triplet.
         *
         * @param background the banner fill color
         * @param foreground the contrasting banner text and icon color
         * @param border the banner outline color
         */
        public BannerColors {
            Objects.requireNonNull(background, "background");
            Objects.requireNonNull(foreground, "foreground");
            Objects.requireNonNull(border, "border");
        }
    }

    /**
     * Contrasting background and foreground pair for highlighted table rows or list items.
     *
     * @param background the highlight fill color
     * @param foreground the contrasting text color
     */
    public record HighlightColors(Color background, Color foreground) {
        /**
         * Creates a validated highlight color pair.
         *
         * @param background the highlight fill color
         * @param foreground the contrasting text color
         */
        public HighlightColors {
            Objects.requireNonNull(background, "background");
            Objects.requireNonNull(foreground, "foreground");
        }
    }

    private TurboismThemeTokens() {}

    /**
     * Reports whether the active {@link UIManager} surface background is dark.
     *
     * @return {@code true} when the active Look and Feel uses a dark surface
     */
    public static boolean isDark() {
        Color surface = UIManager.getColor("Panel.background");
        if (surface == null) {
            surface = UIManager.getColor("TextPane.background");
        }
        return isDark(surface);
    }

    /**
     * Reports whether a component's current surface background is dark, falling back to
     * {@link #isDark()} when the component or its background is {@code null}.
     *
     * @param component the component to inspect, or {@code null}
     * @return {@code true} when the resolved surface is dark
     */
    public static boolean isDark(final Component component) {
        if (component != null && component.getBackground() != null) {
            return isDark(component.getBackground());
        }
        return isDark();
    }

    /**
     * Reports whether the given color has perceived luminance below the dark threshold.
     *
     * @param color the color to inspect, or {@code null}
     * @return {@code true} when {@code color} is non-null and dark
     */
    public static boolean isDark(final Color color) {
        if (color == null) {
            return false;
        }
        return (color.getRed() * 299 + color.getGreen() * 587 + color.getBlue() * 114) / 1_000 < DARK_LUMA_THRESHOLD;
    }

    /**
     * Reports whether the given {@link UiHostColorMode} is dark, falling back to {@link #isDark()}
     * when {@code mode} is {@code null}.
     *
     * @param mode the explicit color mode, or {@code null} to resolve from {@link UIManager}
     * @return {@code true} for dark mode
     */
    public static boolean isDark(final UiHostColorMode mode) {
        return mode == null ? isDark() : mode == UiHostColorMode.DARK;
    }

    /**
     * Resolves the active {@link UiHostColorMode} from {@link UIManager} surface luminance.
     *
     * @return {@link UiHostColorMode#DARK} when dark, otherwise {@link UiHostColorMode#LIGHT}
     */
    public static UiHostColorMode currentColorMode() {
        return isDark() ? UiHostColorMode.DARK : UiHostColorMode.LIGHT;
    }

    /**
     * Resolves the {@link UiHostColorMode} for a component's current surface background.
     *
     * @param component the component to inspect, or {@code null}
     * @return {@link UiHostColorMode#DARK} when dark, otherwise {@link UiHostColorMode#LIGHT}
     */
    public static UiHostColorMode colorMode(final Component component) {
        return isDark(component) ? UiHostColorMode.DARK : UiHostColorMode.LIGHT;
    }

    /**
     * Returns the primary window surface background for the active theme.
     *
     * @return the primary surface background color
     */
    public static Color surfaceBackground() {
        return surfaceBackground(isDark());
    }

    /**
     * Returns the primary window surface background for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the primary surface background color
     */
    public static Color surfaceBackground(final UiHostColorMode mode) {
        return surfaceBackground(isDark(mode));
    }

    /**
     * Returns the primary window surface background for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the primary surface background color
     */
    public static Color surfaceBackground(final boolean dark) {
        return dark ? SURFACE_BG_DARK : SURFACE_BG_LIGHT;
    }

    /**
     * Returns the subtle secondary panel background for the active theme.
     *
     * @return the subtle panel background color
     */
    public static Color surfaceSubtleBackground() {
        return surfaceSubtleBackground(isDark());
    }

    /**
     * Returns the subtle secondary panel background for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the subtle panel background color
     */
    public static Color surfaceSubtleBackground(final UiHostColorMode mode) {
        return surfaceSubtleBackground(isDark(mode));
    }

    /**
     * Returns the subtle secondary panel background for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the subtle panel background color
     */
    public static Color surfaceSubtleBackground(final boolean dark) {
        return dark ? SURFACE_SUBTLE_BG_DARK : SURFACE_SUBTLE_BG_LIGHT;
    }

    /**
     * Returns the elevated card background for the active theme.
     *
     * @return the card background color
     */
    public static Color cardBackground() {
        return cardBackground(isDark());
    }

    /**
     * Returns the elevated card background for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the card background color
     */
    public static Color cardBackground(final UiHostColorMode mode) {
        return cardBackground(isDark(mode));
    }

    /**
     * Returns the elevated card background for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the card background color
     */
    public static Color cardBackground(final boolean dark) {
        return dark ? CARD_BG_DARK : CARD_BG_LIGHT;
    }

    /**
     * Returns the subtle card strip background for the active theme.
     *
     * @return the subtle card background color
     */
    public static Color cardSubtleBackground() {
        return cardSubtleBackground(isDark());
    }

    /**
     * Returns the subtle card strip background for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the subtle card background color
     */
    public static Color cardSubtleBackground(final UiHostColorMode mode) {
        return cardSubtleBackground(isDark(mode));
    }

    /**
     * Returns the subtle card strip background for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the subtle card background color
     */
    public static Color cardSubtleBackground(final boolean dark) {
        return dark ? CARD_SUBTLE_BG_DARK : CARD_SUBTLE_BG_LIGHT;
    }

    /**
     * Returns the text input and selector background for the active theme.
     *
     * @return the input background color
     */
    public static Color inputBackground() {
        return inputBackground(isDark());
    }

    /**
     * Returns the text input and selector background for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the input background color
     */
    public static Color inputBackground(final UiHostColorMode mode) {
        return inputBackground(isDark(mode));
    }

    /**
     * Returns the text input and selector background for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the input background color
     */
    public static Color inputBackground(final boolean dark) {
        return dark ? INPUT_BG_DARK : INPUT_BG_LIGHT;
    }

    /**
     * Returns the standard divider and control border color for the active theme.
     *
     * @return the border color
     */
    public static Color borderColor() {
        return borderColor(isDark());
    }

    /**
     * Returns the standard divider and control border color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the border color
     */
    public static Color borderColor(final UiHostColorMode mode) {
        return borderColor(isDark(mode));
    }

    /**
     * Returns the standard divider and control border color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the border color
     */
    public static Color borderColor(final boolean dark) {
        return dark ? BORDER_DARK : BORDER_LIGHT;
    }

    /**
     * Returns the destructive action border color for the active theme.
     *
     * @return the destructive border color
     */
    public static Color destructiveBorder() {
        return destructiveBorder(isDark());
    }

    /**
     * Returns the destructive action border color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the destructive border color
     */
    public static Color destructiveBorder(final UiHostColorMode mode) {
        return destructiveBorder(isDark(mode));
    }

    /**
     * Returns the destructive action border color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the destructive border color
     */
    public static Color destructiveBorder(final boolean dark) {
        return dark ? DESTRUCTIVE_BORDER_DARK : DESTRUCTIVE_BORDER_LIGHT;
    }

    /**
     * Returns the primary body text color for the active theme.
     *
     * @return the primary text color
     */
    public static Color textPrimary() {
        return textPrimary(isDark());
    }

    /**
     * Returns the primary body text color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the primary text color
     */
    public static Color textPrimary(final UiHostColorMode mode) {
        return textPrimary(isDark(mode));
    }

    /**
     * Returns the primary body text color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the primary text color
     */
    public static Color textPrimary(final boolean dark) {
        return dark ? TEXT_PRIMARY_DARK : TEXT_PRIMARY_LIGHT;
    }

    /**
     * Returns the secondary/muted text color for the active theme.
     *
     * @return the muted text color
     */
    public static Color textMuted() {
        return textMuted(isDark());
    }

    /**
     * Returns the secondary/muted text color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the muted text color
     */
    public static Color textMuted(final UiHostColorMode mode) {
        return textMuted(isDark(mode));
    }

    /**
     * Returns the secondary/muted text color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the muted text color
     */
    public static Color textMuted(final boolean dark) {
        return dark ? TEXT_MUTED_DARK : TEXT_MUTED_LIGHT;
    }

    /**
     * Returns the hyperlink foreground color for the active theme.
     *
     * @return the link foreground color
     */
    public static Color linkForeground() {
        return linkForeground(isDark());
    }

    /**
     * Returns the hyperlink foreground color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the link foreground color
     */
    public static Color linkForeground(final UiHostColorMode mode) {
        return linkForeground(isDark(mode));
    }

    /**
     * Returns the hyperlink foreground color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the link foreground color
     */
    public static Color linkForeground(final boolean dark) {
        return dark ? LINK_DARK : LINK_LIGHT;
    }

    /**
     * Returns the success status foreground color for the active theme.
     *
     * @return the success foreground color
     */
    public static Color successForeground() {
        return successForeground(isDark());
    }

    /**
     * Returns the success status foreground color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the success foreground color
     */
    public static Color successForeground(final UiHostColorMode mode) {
        return successForeground(isDark(mode));
    }

    /**
     * Returns the success status foreground color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the success foreground color
     */
    public static Color successForeground(final boolean dark) {
        return dark ? SUCCESS_DARK : SUCCESS_LIGHT;
    }

    /**
     * Returns the warning status foreground color for the active theme.
     *
     * @return the warning foreground color
     */
    public static Color warningForeground() {
        return warningForeground(isDark());
    }

    /**
     * Returns the warning status foreground color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the warning foreground color
     */
    public static Color warningForeground(final UiHostColorMode mode) {
        return warningForeground(isDark(mode));
    }

    /**
     * Returns the warning status foreground color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the warning foreground color
     */
    public static Color warningForeground(final boolean dark) {
        return dark ? WARNING_DARK : WARNING_LIGHT;
    }

    /**
     * Returns the error status foreground color for the active theme.
     *
     * @return the error foreground color
     */
    public static Color errorForeground() {
        return errorForeground(isDark());
    }

    /**
     * Returns the error status foreground color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the error foreground color
     */
    public static Color errorForeground(final UiHostColorMode mode) {
        return errorForeground(isDark(mode));
    }

    /**
     * Returns the error status foreground color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the error foreground color
     */
    public static Color errorForeground(final boolean dark) {
        return dark ? ERROR_DARK : ERROR_LIGHT;
    }

    /**
     * Returns the primary action button background color for the active theme.
     *
     * @return the primary action background color
     */
    public static Color primaryActionBackground() {
        return primaryActionBackground(isDark());
    }

    /**
     * Returns the primary action button background color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the primary action background color
     */
    public static Color primaryActionBackground(final UiHostColorMode mode) {
        return primaryActionBackground(isDark(mode));
    }

    /**
     * Returns the primary action button background color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the primary action background color
     */
    public static Color primaryActionBackground(final boolean dark) {
        return dark ? PRIMARY_BG_DARK : PRIMARY_BG_LIGHT;
    }

    /**
     * Returns the primary action button foreground color for the active theme.
     *
     * @return the primary action foreground color
     */
    public static Color primaryActionForeground() {
        return primaryActionForeground(isDark());
    }

    /**
     * Returns the primary action button foreground color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the primary action foreground color
     */
    public static Color primaryActionForeground(final UiHostColorMode mode) {
        return primaryActionForeground(isDark(mode));
    }

    /**
     * Returns the primary action button foreground color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the primary action foreground color
     */
    public static Color primaryActionForeground(final boolean dark) {
        return dark ? PRIMARY_FG_DARK : PRIMARY_FG_LIGHT;
    }

    /**
     * Returns the secondary action button background color for the active theme.
     *
     * @return the secondary action background color
     */
    public static Color secondaryActionBackground() {
        return secondaryActionBackground(isDark());
    }

    /**
     * Returns the secondary action button background color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the secondary action background color
     */
    public static Color secondaryActionBackground(final UiHostColorMode mode) {
        return secondaryActionBackground(isDark(mode));
    }

    /**
     * Returns the secondary action button background color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the secondary action background color
     */
    public static Color secondaryActionBackground(final boolean dark) {
        return dark ? SECONDARY_BG_DARK : SECONDARY_BG_LIGHT;
    }

    /**
     * Returns the secondary action button foreground color for the active theme.
     *
     * @return the secondary action foreground color
     */
    public static Color secondaryActionForeground() {
        return secondaryActionForeground(isDark());
    }

    /**
     * Returns the secondary action button foreground color for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the secondary action foreground color
     */
    public static Color secondaryActionForeground(final UiHostColorMode mode) {
        return secondaryActionForeground(isDark(mode));
    }

    /**
     * Returns the secondary action button foreground color for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the secondary action foreground color
     */
    public static Color secondaryActionForeground(final boolean dark) {
        return dark ? SECONDARY_FG_DARK : SECONDARY_FG_LIGHT;
    }

    /**
     * Returns the informational status banner palette for the active theme.
     *
     * @return the info banner color triplet
     */
    public static BannerColors infoBanner() {
        return infoBanner(isDark());
    }

    /**
     * Returns the informational status banner palette for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the info banner color triplet
     */
    public static BannerColors infoBanner(final UiHostColorMode mode) {
        return infoBanner(isDark(mode));
    }

    /**
     * Returns the informational status banner palette for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the info banner color triplet
     */
    public static BannerColors infoBanner(final boolean dark) {
        return dark ? INFO_BANNER_DARK : INFO_BANNER_LIGHT;
    }

    /**
     * Returns the success status banner palette for the active theme.
     *
     * @return the success banner color triplet
     */
    public static BannerColors successBanner() {
        return successBanner(isDark());
    }

    /**
     * Returns the success status banner palette for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the success banner color triplet
     */
    public static BannerColors successBanner(final UiHostColorMode mode) {
        return successBanner(isDark(mode));
    }

    /**
     * Returns the success status banner palette for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the success banner color triplet
     */
    public static BannerColors successBanner(final boolean dark) {
        return dark ? SUCCESS_BANNER_DARK : SUCCESS_BANNER_LIGHT;
    }

    /**
     * Returns the warning status banner palette for the active theme.
     *
     * @return the warning banner color triplet
     */
    public static BannerColors warningBanner() {
        return warningBanner(isDark());
    }

    /**
     * Returns the warning status banner palette for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the warning banner color triplet
     */
    public static BannerColors warningBanner(final UiHostColorMode mode) {
        return warningBanner(isDark(mode));
    }

    /**
     * Returns the warning status banner palette for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the warning banner color triplet
     */
    public static BannerColors warningBanner(final boolean dark) {
        return dark ? WARNING_BANNER_DARK : WARNING_BANNER_LIGHT;
    }

    /**
     * Returns the error status banner palette for the active theme.
     *
     * @return the error banner color triplet
     */
    public static BannerColors errorBanner() {
        return errorBanner(isDark());
    }

    /**
     * Returns the error status banner palette for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the error banner color triplet
     */
    public static BannerColors errorBanner(final UiHostColorMode mode) {
        return errorBanner(isDark(mode));
    }

    /**
     * Returns the error status banner palette for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the error banner color triplet
     */
    public static BannerColors errorBanner(final boolean dark) {
        return dark ? ERROR_BANNER_DARK : ERROR_BANNER_LIGHT;
    }

    /**
     * Returns the table highlight background and contrasting foreground pair for the active theme.
     *
     * @return the table highlight color pair
     */
    public static HighlightColors tableHighlight() {
        return tableHighlight(isDark());
    }

    /**
     * Returns the table highlight background and contrasting foreground pair for the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the table highlight color pair
     */
    public static HighlightColors tableHighlight(final UiHostColorMode mode) {
        return tableHighlight(isDark(mode));
    }

    /**
     * Returns the table highlight background and contrasting foreground pair for the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the table highlight color pair
     */
    public static HighlightColors tableHighlight(final boolean dark) {
        return dark ? TABLE_HIGHLIGHT_DARK : TABLE_HIGHLIGHT_LIGHT;
    }

    /**
     * Returns the CSS hex string for inline code blocks in the active theme.
     *
     * @return the lowercase CSS hex string
     */
    public static String codeBlockBackgroundHex() {
        return codeBlockBackgroundHex(isDark());
    }

    /**
     * Returns the CSS hex string for inline code blocks in the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the lowercase CSS hex string
     */
    public static String codeBlockBackgroundHex(final UiHostColorMode mode) {
        return codeBlockBackgroundHex(isDark(mode));
    }

    /**
     * Returns the CSS hex string for inline code blocks in the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the lowercase CSS hex string
     */
    public static String codeBlockBackgroundHex(final boolean dark) {
        return dark ? CODE_BG_DARK_HEX : CODE_BG_LIGHT_HEX;
    }

    /**
     * Returns the CSS hex string for HTML table borders in the active theme.
     *
     * @return the lowercase CSS hex string
     */
    public static String tableBorderHex() {
        return tableBorderHex(isDark());
    }

    /**
     * Returns the CSS hex string for HTML table borders in the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the lowercase CSS hex string
     */
    public static String tableBorderHex(final UiHostColorMode mode) {
        return tableBorderHex(isDark(mode));
    }

    /**
     * Returns the CSS hex string for HTML table borders in the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the lowercase CSS hex string
     */
    public static String tableBorderHex(final boolean dark) {
        return dark ? TABLE_BORDER_DARK_HEX : TABLE_BORDER_LIGHT_HEX;
    }

    /**
     * Returns the CSS hex string for HTML blockquotes in the active theme.
     *
     * @return the lowercase CSS hex string
     */
    public static String blockquoteHex() {
        return blockquoteHex(isDark());
    }

    /**
     * Returns the CSS hex string for HTML blockquotes in the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the lowercase CSS hex string
     */
    public static String blockquoteHex(final UiHostColorMode mode) {
        return blockquoteHex(isDark(mode));
    }

    /**
     * Returns the CSS hex string for HTML blockquotes in the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the lowercase CSS hex string
     */
    public static String blockquoteHex(final boolean dark) {
        return dark ? BLOCKQUOTE_DARK_HEX : BLOCKQUOTE_LIGHT_HEX;
    }

    /**
     * Returns the CSS hex string for hyperlinks in the active theme.
     *
     * @return the lowercase CSS hex string
     */
    public static String linkHex() {
        return linkHex(isDark());
    }

    /**
     * Returns the CSS hex string for hyperlinks in the given host color mode.
     *
     * @param mode the host color mode, or {@code null} for the active theme
     * @return the lowercase CSS hex string
     */
    public static String linkHex(final UiHostColorMode mode) {
        return linkHex(isDark(mode));
    }

    /**
     * Returns the CSS hex string for hyperlinks in the given polarity.
     *
     * @param dark {@code true} for dark mode, {@code false} for light mode
     * @return the lowercase CSS hex string
     */
    public static String linkHex(final boolean dark) {
        return dark ? LINK_DARK_HEX : LINK_LIGHT_HEX;
    }

    /**
     * Formats an AWT {@link Color} as a lowercase 6-digit CSS hex string (for example {@code #155dfc}).
     *
     * @param color the color to format
     * @return the lowercase {@code #rrggbb} CSS hex representation
     */
    public static String toHex(final Color color) {
        Objects.requireNonNull(color, "color");
        return String.format("#%06x", color.getRGB() & 0xffffff);
    }
}
