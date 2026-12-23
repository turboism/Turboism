package dev.turboism.sdk.ui.window;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.UiHostColorMode;
import java.awt.Color;
import javax.swing.JPanel;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;

/** Headless-safe unit tests for {@link TurboismThemeTokens}. */
class TurboismThemeTokensTest {

    @Test
    void detectsDarkPolarityFromColorComponentUiManagerAndHostColorMode() {
        assertTrue(TurboismThemeTokens.isDark(new Color(0x202020)));
        assertFalse(TurboismThemeTokens.isDark(new Color(0xFFFFFF)));
        assertFalse(TurboismThemeTokens.isDark((Color) null));

        final JPanel darkPanel = new JPanel();
        darkPanel.setBackground(new Color(0x1E1E1E));
        assertTrue(TurboismThemeTokens.isDark(darkPanel));
        assertEquals(UiHostColorMode.DARK, TurboismThemeTokens.colorMode(darkPanel));

        final JPanel lightPanel = new JPanel();
        lightPanel.setBackground(new Color(0xFAFAFA));
        assertFalse(TurboismThemeTokens.isDark(lightPanel));
        assertEquals(UiHostColorMode.LIGHT, TurboismThemeTokens.colorMode(lightPanel));

        assertTrue(TurboismThemeTokens.isDark(UiHostColorMode.DARK));
        assertFalse(TurboismThemeTokens.isDark(UiHostColorMode.LIGHT));

        final Object previousPanelBg = UIManager.get("Panel.background");
        try {
            UIManager.put("Panel.background", new Color(0x1B1B1C));
            assertTrue(TurboismThemeTokens.isDark());
            assertEquals(UiHostColorMode.DARK, TurboismThemeTokens.currentColorMode());
            assertTrue(TurboismThemeTokens.isDark((UiHostColorMode) null));

            UIManager.put("Panel.background", new Color(0xF5F5F5));
            assertFalse(TurboismThemeTokens.isDark());
            assertEquals(UiHostColorMode.LIGHT, TurboismThemeTokens.currentColorMode());
            assertFalse(TurboismThemeTokens.isDark((UiHostColorMode) null));
        } finally {
            UIManager.put("Panel.background", previousPanelBg);
        }
    }

    @Test
    void resolvesDistinctLightAndDarkSemanticPalettesWithContrastingPairs() {
        assertNotEquals(
                TurboismThemeTokens.surfaceBackground(UiHostColorMode.LIGHT),
                TurboismThemeTokens.surfaceBackground(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.surfaceSubtleBackground(UiHostColorMode.LIGHT),
                TurboismThemeTokens.surfaceSubtleBackground(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.inputBackground(UiHostColorMode.LIGHT),
                TurboismThemeTokens.inputBackground(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.borderColor(UiHostColorMode.LIGHT),
                TurboismThemeTokens.borderColor(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.textPrimary(UiHostColorMode.LIGHT),
                TurboismThemeTokens.textPrimary(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.textMuted(UiHostColorMode.LIGHT),
                TurboismThemeTokens.textMuted(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.linkForeground(UiHostColorMode.LIGHT),
                TurboismThemeTokens.linkForeground(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.warningForeground(UiHostColorMode.LIGHT),
                TurboismThemeTokens.warningForeground(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.errorForeground(UiHostColorMode.LIGHT),
                TurboismThemeTokens.errorForeground(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.primaryActionBackground(UiHostColorMode.LIGHT),
                TurboismThemeTokens.primaryActionBackground(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.secondaryActionBackground(UiHostColorMode.LIGHT),
                TurboismThemeTokens.secondaryActionBackground(UiHostColorMode.DARK));

        assertFalse(TurboismThemeTokens.isDark(TurboismThemeTokens.surfaceBackground(UiHostColorMode.LIGHT)));
        assertTrue(TurboismThemeTokens.isDark(TurboismThemeTokens.textPrimary(UiHostColorMode.LIGHT)));
        assertTrue(TurboismThemeTokens.isDark(TurboismThemeTokens.surfaceBackground(UiHostColorMode.DARK)));
        assertFalse(TurboismThemeTokens.isDark(TurboismThemeTokens.textPrimary(UiHostColorMode.DARK)));

        final TurboismThemeTokens.HighlightColors lightHighlight =
                TurboismThemeTokens.tableHighlight(UiHostColorMode.LIGHT);
        assertFalse(TurboismThemeTokens.isDark(lightHighlight.background()));
        assertTrue(TurboismThemeTokens.isDark(lightHighlight.foreground()));

        final TurboismThemeTokens.HighlightColors darkHighlight =
                TurboismThemeTokens.tableHighlight(UiHostColorMode.DARK);
        assertTrue(TurboismThemeTokens.isDark(darkHighlight.background()));
        assertFalse(TurboismThemeTokens.isDark(darkHighlight.foreground()));

        for (UiHostColorMode mode : UiHostColorMode.values()) {
            final boolean dark = mode == UiHostColorMode.DARK;
            assertBannerPolarity(TurboismThemeTokens.infoBanner(mode), dark);
            assertBannerPolarity(TurboismThemeTokens.successBanner(mode), dark);
            assertBannerPolarity(TurboismThemeTokens.warningBanner(mode), dark);
            assertBannerPolarity(TurboismThemeTokens.errorBanner(mode), dark);
        }
    }

    @Test
    void formatsCssHexHelpersForLightAndDarkModes() {
        assertEquals("#155dfc", TurboismThemeTokens.toHex(new Color(0x155DFC)));
        assertEquals("#000000", TurboismThemeTokens.toHex(Color.BLACK));
        assertThrows(NullPointerException.class, () -> TurboismThemeTokens.toHex(null));

        assertEquals("#155dfc", TurboismThemeTokens.linkHex(UiHostColorMode.LIGHT));
        assertEquals("#8ab4f8", TurboismThemeTokens.linkHex(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.codeBlockBackgroundHex(UiHostColorMode.LIGHT),
                TurboismThemeTokens.codeBlockBackgroundHex(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.tableBorderHex(UiHostColorMode.LIGHT),
                TurboismThemeTokens.tableBorderHex(UiHostColorMode.DARK));
        assertNotEquals(
                TurboismThemeTokens.blockquoteHex(UiHostColorMode.LIGHT),
                TurboismThemeTokens.blockquoteHex(UiHostColorMode.DARK));
    }

    private static void assertBannerPolarity(final TurboismThemeTokens.BannerColors banner, final boolean dark) {
        assertEquals(dark, TurboismThemeTokens.isDark(banner.background()));
        assertEquals(!dark, TurboismThemeTokens.isDark(banner.foreground()));
    }
}
