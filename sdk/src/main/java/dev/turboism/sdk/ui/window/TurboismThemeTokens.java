package dev.turboism.sdk.ui.window;

import static dev.turboism.sdk.ui.window.TurboismThemeTokenDefaults.*;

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

    /**
     * Linearly blends two opaque RGB colors using {@code firstWeight} clamped to {@code [0.0, 1.0]}.
     *
     * <p>A weight of {@code 1.0} returns {@code first} (opaque RGB) and a weight of {@code 0.0}
     * returns {@code second} (opaque RGB).</p>
     *
     * @param first the first color to blend
     * @param second the second color to blend
     * @param firstWeight weight applied to {@code first}, clamped to {@code [0.0, 1.0]}
     * @return the blended opaque RGB color
     */
    public static Color blend(final Color first, final Color second, final double firstWeight) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        final double clamped = Math.max(0.0, Math.min(1.0, firstWeight));
        final double secondWeight = 1.0 - clamped;
        final int r = (int) Math.round(first.getRed() * clamped + second.getRed() * secondWeight);
        final int g = (int) Math.round(first.getGreen() * clamped + second.getGreen() * secondWeight);
        final int b = (int) Math.round(first.getBlue() * clamped + second.getBlue() * secondWeight);
        return new Color(Math.max(0, Math.min(255, r)), Math.max(0, Math.min(255, g)), Math.max(0, Math.min(255, b)));
    }

    /**
     * Resolves a semantic color from {@link UIManager}, trying {@code primaryKey}, then
     * {@code fallbackKey}, and finally returning {@code defaultValue} when neither is defined.
     *
     * @param primaryKey preferred {@link UIManager} color key, or {@code null}
     * @param fallbackKey secondary {@link UIManager} color key, or {@code null}
     * @param defaultValue fallback color returned when neither key resolves
     * @return the resolved color, or {@code defaultValue}
     */
    public static Color resolveColor(final String primaryKey, final String fallbackKey, final Color defaultValue) {
        if (primaryKey != null) {
            final Color primary = UIManager.getColor(primaryKey);
            if (primary != null) {
                return primary;
            }
        }
        if (fallbackKey != null) {
            final Color fallback = UIManager.getColor(fallbackKey);
            if (fallback != null) {
                return fallback;
            }
        }
        return defaultValue;
    }
}
