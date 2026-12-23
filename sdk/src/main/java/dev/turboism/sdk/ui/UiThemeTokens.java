package dev.turboism.sdk.ui;

import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable semantic theme color token snapshot for toolkit-neutral plugin UI and HTML rendering.
 *
 * <p>Every color token is a canonical lowercase 6-digit CSS hex string ({@code #rrggbb}) matching
 * Turboism's paired Light and Dark theme palettes without exposing AWT or Swing types.</p>
 *
 * @param mode the color polarity this snapshot represents
 * @param surfaceBackground primary window/panel surface background
 * @param surfaceSubtleBackground recessed or secondary surface background
 * @param cardBackground card container fill
 * @param cardSubtleBackground recessed card container fill
 * @param inputBackground text input and editor field background
 * @param borderColor standard hairline border color
 * @param destructiveBorder outline color for destructive actions or error inputs
 * @param textPrimary primary readable body and heading text color
 * @param textMuted secondary/caption text color
 * @param linkForeground hyperlink foreground color
 * @param successForeground positive/success status text color
 * @param warningForeground warning status text color
 * @param errorForeground error/destructive status text color
 * @param primaryActionBackground primary call-to-action button fill
 * @param primaryActionForeground primary call-to-action button text color
 * @param secondaryActionBackground secondary button fill
 * @param secondaryActionForeground secondary button text color
 * @param infoBanner informational status banner colors
 * @param successBanner success status banner colors
 * @param warningBanner warning status banner colors
 * @param errorBanner error status banner colors
 * @param tableHighlight highlighted table row or list item colors
 * @param codeBlockBackgroundHex CSS hex color for HTML inline/block code backgrounds
 * @param tableBorderHex CSS hex color for HTML table borders
 * @param blockquoteHex CSS hex color for HTML blockquotes
 * @param linkHex CSS hex color for HTML hyperlinks
 */
public record UiThemeTokens(
        UiHostColorMode mode,
        String surfaceBackground,
        String surfaceSubtleBackground,
        String cardBackground,
        String cardSubtleBackground,
        String inputBackground,
        String borderColor,
        String destructiveBorder,
        String textPrimary,
        String textMuted,
        String linkForeground,
        String successForeground,
        String warningForeground,
        String errorForeground,
        String primaryActionBackground,
        String primaryActionForeground,
        String secondaryActionBackground,
        String secondaryActionForeground,
        BannerTokens infoBanner,
        BannerTokens successBanner,
        BannerTokens warningBanner,
        BannerTokens errorBanner,
        HighlightTokens tableHighlight,
        String codeBlockBackgroundHex,
        String tableBorderHex,
        String blockquoteHex,
        String linkHex) {

    private static final Pattern CANONICAL_HEX = Pattern.compile("^#[0-9a-f]{6}$");

    /** Paired Light mode semantic theme token snapshot. */
    public static final UiThemeTokens LIGHT = new UiThemeTokens(
            UiHostColorMode.LIGHT,
            "#ffffff",
            "#f4f5f7",
            "#f8f9fa",
            "#f1f3f5",
            "#ffffff",
            "#d0d5dd",
            "#f1b0b7",
            "#1f2937",
            "#5f6368",
            "#155dfc",
            "#1a7f37",
            "#8a5a00",
            "#b00020",
            "#155dfc",
            "#ffffff",
            "#f3f4f6",
            "#1f2937",
            new BannerTokens("#eff6ff", "#1e3a8a", "#93c5fd"),
            new BannerTokens("#ecfdf5", "#166534", "#86efac"),
            new BannerTokens("#fffbeb", "#8a5a00", "#f5d08a"),
            new BannerTokens("#fef2f2", "#991b1b", "#fca5a5"),
            new HighlightTokens("#fff4c8", "#1f2937"),
            "#f3f4f6",
            "#d0d5dd",
            "#5f6368",
            "#155dfc");

    /** Paired Dark mode semantic theme token snapshot. */
    public static final UiThemeTokens DARK = new UiThemeTokens(
            UiHostColorMode.DARK,
            "#202020",
            "#1b1b1c",
            "#292a2d",
            "#1f2024",
            "#1b1b1c",
            "#44474f",
            "#93000a",
            "#e5e2e1",
            "#9aa0a6",
            "#8ab4f8",
            "#93d69a",
            "#ffd166",
            "#ffb4ab",
            "#0166bc",
            "#d7e5ff",
            "#353535",
            "#e5e2e1",
            new BannerTokens("#1f2a38", "#e5e2e1", "#4590fd"),
            new BannerTokens("#1a3324", "#a7f3d0", "#2e6f40"),
            new BannerTokens("#4a3200", "#ffd166", "#7a5600"),
            new BannerTokens("#3a1b1e", "#ffb4ab", "#8b3a3e"),
            new HighlightTokens("#4a3b12", "#fff3c4"),
            "#34373b",
            "#636870",
            "#c3c7cc",
            "#8ab4f8");

    /**
     * Semantic color triplet for status banners.
     *
     * @param background banner fill hex color ({@code #rrggbb})
     * @param foreground contrasting banner text and icon hex color ({@code #rrggbb})
     * @param border banner outline hex color ({@code #rrggbb})
     */
    public record BannerTokens(String background, String foreground, String border) {
        /**
         * Validates that all three hex tokens are canonical lowercase {@code #rrggbb} strings.
         *
         * @param background banner fill hex color ({@code #rrggbb})
         * @param foreground contrasting banner text and icon hex color ({@code #rrggbb})
         * @param border banner outline hex color ({@code #rrggbb})
         */
        public BannerTokens {
            background = requireHex(background, "background");
            foreground = requireHex(foreground, "foreground");
            border = requireHex(border, "border");
        }
    }

    /**
     * Contrasting background and foreground hex color pair for highlighted table rows or list items.
     *
     * @param background highlight fill hex color ({@code #rrggbb})
     * @param foreground contrasting text hex color ({@code #rrggbb})
     */
    public record HighlightTokens(String background, String foreground) {
        /**
         * Validates that both hex tokens are canonical lowercase {@code #rrggbb} strings.
         *
         * @param background highlight fill hex color ({@code #rrggbb})
         * @param foreground contrasting text hex color ({@code #rrggbb})
         */
        public HighlightTokens {
            background = requireHex(background, "background");
            foreground = requireHex(foreground, "foreground");
        }
    }

    /**
     * Validates that every token field is non-null and uses canonical lowercase {@code #rrggbb} hex format.
     *
     * @param mode the color polarity this snapshot represents
     * @param surfaceBackground primary window/panel surface background
     * @param surfaceSubtleBackground recessed or secondary surface background
     * @param cardBackground card container fill
     * @param cardSubtleBackground recessed card container fill
     * @param inputBackground text input and editor field background
     * @param borderColor standard hairline border color
     * @param destructiveBorder outline color for destructive actions or error inputs
     * @param textPrimary primary readable body and heading text color
     * @param textMuted secondary/caption text color
     * @param linkForeground hyperlink foreground color
     * @param successForeground positive/success status text color
     * @param warningForeground warning status text color
     * @param errorForeground error/destructive status text color
     * @param primaryActionBackground primary call-to-action button fill
     * @param primaryActionForeground primary call-to-action button text color
     * @param secondaryActionBackground secondary button fill
     * @param secondaryActionForeground secondary button text color
     * @param infoBanner informational status banner colors
     * @param successBanner success status banner colors
     * @param warningBanner warning status banner colors
     * @param errorBanner error status banner colors
     * @param tableHighlight highlighted table row or list item colors
     * @param codeBlockBackgroundHex CSS hex color for HTML inline/block code backgrounds
     * @param tableBorderHex CSS hex color for HTML table borders
     * @param blockquoteHex CSS hex color for HTML blockquotes
     * @param linkHex CSS hex color for HTML hyperlinks
     */
    public UiThemeTokens {
        Objects.requireNonNull(mode, "mode");
        surfaceBackground = requireHex(surfaceBackground, "surfaceBackground");
        surfaceSubtleBackground = requireHex(surfaceSubtleBackground, "surfaceSubtleBackground");
        cardBackground = requireHex(cardBackground, "cardBackground");
        cardSubtleBackground = requireHex(cardSubtleBackground, "cardSubtleBackground");
        inputBackground = requireHex(inputBackground, "inputBackground");
        borderColor = requireHex(borderColor, "borderColor");
        destructiveBorder = requireHex(destructiveBorder, "destructiveBorder");
        textPrimary = requireHex(textPrimary, "textPrimary");
        textMuted = requireHex(textMuted, "textMuted");
        linkForeground = requireHex(linkForeground, "linkForeground");
        successForeground = requireHex(successForeground, "successForeground");
        warningForeground = requireHex(warningForeground, "warningForeground");
        errorForeground = requireHex(errorForeground, "errorForeground");
        primaryActionBackground = requireHex(primaryActionBackground, "primaryActionBackground");
        primaryActionForeground = requireHex(primaryActionForeground, "primaryActionForeground");
        secondaryActionBackground = requireHex(secondaryActionBackground, "secondaryActionBackground");
        secondaryActionForeground = requireHex(secondaryActionForeground, "secondaryActionForeground");
        Objects.requireNonNull(infoBanner, "infoBanner");
        Objects.requireNonNull(successBanner, "successBanner");
        Objects.requireNonNull(warningBanner, "warningBanner");
        Objects.requireNonNull(errorBanner, "errorBanner");
        Objects.requireNonNull(tableHighlight, "tableHighlight");
        codeBlockBackgroundHex = requireHex(codeBlockBackgroundHex, "codeBlockBackgroundHex");
        tableBorderHex = requireHex(tableBorderHex, "tableBorderHex");
        blockquoteHex = requireHex(blockquoteHex, "blockquoteHex");
        linkHex = requireHex(linkHex, "linkHex");
    }

    /**
     * Returns the built-in theme token snapshot for the requested color mode, defaulting to {@link #LIGHT}.
     *
     * @param mode target color mode, or {@code null} for Light mode
     * @return immutable theme token snapshot
     */
    public static UiThemeTokens forMode(final UiHostColorMode mode) {
        return mode == UiHostColorMode.DARK ? DARK : LIGHT;
    }

    /**
     * Reports whether this snapshot represents Dark mode.
     *
     * @return {@code true} when {@link #mode()} is {@link UiHostColorMode#DARK}
     */
    public boolean isDark() {
        return mode == UiHostColorMode.DARK;
    }

    /**
     * Converts a canonical {@code #rrggbb} hex string into an opaque toolkit-neutral {@link UiColor}.
     *
     * @param hex canonical lowercase 6-digit hex string (for example {@code #155dfc})
     * @return equivalent opaque {@link UiColor}
     * @throws IllegalArgumentException when {@code hex} is not a canonical {@code #rrggbb} string
     */
    public static UiColor toUiColor(final String hex) {
        final String valid = requireHex(hex, "hex");
        final int rgb = Integer.parseInt(valid.substring(1), 16);
        final float red = ((rgb >> 16) & 0xff) / 255.0F;
        final float green = ((rgb >> 8) & 0xff) / 255.0F;
        final float blue = (rgb & 0xff) / 255.0F;
        return new UiColor(red, green, blue, 1.0F);
    }

    private static String requireHex(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (!CANONICAL_HEX.matcher(value).matches()) {
            throw new IllegalArgumentException(name + " must be a canonical lowercase #rrggbb hex string: " + value);
        }
        return value;
    }
}
