package dev.turboism.sdk.ui.window;

import dev.turboism.sdk.ui.window.TurboismThemeTokens.BannerColors;
import dev.turboism.sdk.ui.window.TurboismThemeTokens.HighlightColors;
import java.awt.Color;

/** Package-private palette constants backing {@link TurboismThemeTokens}. */
final class TurboismThemeTokenDefaults {

    static final int DARK_LUMA_THRESHOLD = 128;

    // Surfaces & inputs
    static final Color SURFACE_BG_LIGHT = new Color(0xFFFFFF);
    static final Color SURFACE_BG_DARK = new Color(0x202020);
    static final Color SURFACE_SUBTLE_BG_LIGHT = new Color(0xF4F5F7);
    static final Color SURFACE_SUBTLE_BG_DARK = new Color(0x1B1B1C);
    static final Color CARD_BG_LIGHT = new Color(0xF8F9FA);
    static final Color CARD_BG_DARK = new Color(0x292A2D);
    static final Color CARD_SUBTLE_BG_LIGHT = new Color(0xF1F3F5);
    static final Color CARD_SUBTLE_BG_DARK = new Color(0x1F2024);
    static final Color INPUT_BG_LIGHT = new Color(0xFFFFFF);
    static final Color INPUT_BG_DARK = new Color(0x1B1B1C);

    // Borders
    static final Color BORDER_LIGHT = new Color(0xD0D5DD);
    static final Color BORDER_DARK = new Color(0x44474F);
    static final Color DESTRUCTIVE_BORDER_LIGHT = new Color(0xF1B0B7);
    static final Color DESTRUCTIVE_BORDER_DARK = new Color(0x93000A);

    // Text & semantic foregrounds
    static final Color TEXT_PRIMARY_LIGHT = new Color(0x1F2937);
    static final Color TEXT_PRIMARY_DARK = new Color(0xE5E2E1);
    static final Color TEXT_MUTED_LIGHT = new Color(0x5F6368);
    static final Color TEXT_MUTED_DARK = new Color(0x9AA0A6);
    static final Color LINK_LIGHT = new Color(0x155DFC);
    static final Color LINK_DARK = new Color(0x8AB4F8);
    static final Color SUCCESS_LIGHT = new Color(0x1A7F37);
    static final Color SUCCESS_DARK = new Color(0x93D69A);
    static final Color WARNING_LIGHT = new Color(0x8A5A00);
    static final Color WARNING_DARK = new Color(0xFFD166);
    static final Color ERROR_LIGHT = new Color(0xB00020);
    static final Color ERROR_DARK = new Color(0xFFB4AB);

    // Action accents
    static final Color PRIMARY_BG_LIGHT = new Color(0x155DFC);
    static final Color PRIMARY_FG_LIGHT = Color.WHITE;
    static final Color PRIMARY_BG_DARK = new Color(0x0166BC);
    static final Color PRIMARY_FG_DARK = new Color(0xD7E5FF);
    static final Color SECONDARY_BG_LIGHT = new Color(0xF3F4F6);
    static final Color SECONDARY_FG_LIGHT = new Color(0x1F2937);
    static final Color SECONDARY_BG_DARK = new Color(0x353535);
    static final Color SECONDARY_FG_DARK = new Color(0xE5E2E1);

    // Status banners
    static final BannerColors INFO_BANNER_LIGHT =
            new BannerColors(new Color(0xEFF6FF), new Color(0x1E3A8A), new Color(0x93C5FD));
    static final BannerColors INFO_BANNER_DARK =
            new BannerColors(new Color(0x1F2A38), new Color(0xE5E2E1), new Color(0x4590FD));
    static final BannerColors SUCCESS_BANNER_LIGHT =
            new BannerColors(new Color(0xECFDF5), new Color(0x166534), new Color(0x86EFAC));
    static final BannerColors SUCCESS_BANNER_DARK =
            new BannerColors(new Color(0x1A3324), new Color(0xA7F3D0), new Color(0x2E6F40));
    static final BannerColors WARNING_BANNER_LIGHT =
            new BannerColors(new Color(0xFFFBEB), new Color(0x8A5A00), new Color(0xF5D08A));
    static final BannerColors WARNING_BANNER_DARK =
            new BannerColors(new Color(0x4A3200), new Color(0xFFD166), new Color(0x7A5600));
    static final BannerColors ERROR_BANNER_LIGHT =
            new BannerColors(new Color(0xFEF2F2), new Color(0x991B1B), new Color(0xFCA5A5));
    static final BannerColors ERROR_BANNER_DARK =
            new BannerColors(new Color(0x3A1B1E), new Color(0xFFB4AB), new Color(0x8B3A3E));

    // Table highlight pairs
    static final HighlightColors TABLE_HIGHLIGHT_LIGHT =
            new HighlightColors(new Color(0xFFF4C8), new Color(0x1F2937));
    static final HighlightColors TABLE_HIGHLIGHT_DARK =
            new HighlightColors(new Color(0x4A3B12), new Color(0xFFF3C4));

    // HTML / CSS hex helpers
    static final String CODE_BG_LIGHT_HEX = "#f3f4f6";
    static final String CODE_BG_DARK_HEX = "#34373b";
    static final String TABLE_BORDER_LIGHT_HEX = "#d0d5dd";
    static final String TABLE_BORDER_DARK_HEX = "#636870";
    static final String BLOCKQUOTE_LIGHT_HEX = "#5f6368";
    static final String BLOCKQUOTE_DARK_HEX = "#c3c7cc";
    static final String LINK_LIGHT_HEX = "#155dfc";
    static final String LINK_DARK_HEX = "#8ab4f8";

    private TurboismThemeTokenDefaults() {}
}
