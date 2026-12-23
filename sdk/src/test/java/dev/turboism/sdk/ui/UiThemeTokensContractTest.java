package dev.turboism.sdk.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.appearance.UiColor;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import org.junit.jupiter.api.Test;

class UiThemeTokensContractTest {

    @Test
    void lightAndDarkSnapshotsMatchTurboismThemeTokensIdentically() {
        assertMatchesWindowTokens(UiHostColorMode.LIGHT, UiThemeTokens.forMode(UiHostColorMode.LIGHT));
        assertMatchesWindowTokens(UiHostColorMode.DARK, UiThemeTokens.forMode(UiHostColorMode.DARK));
        assertFalse(UiThemeTokens.LIGHT.isDark());
        assertTrue(UiThemeTokens.DARK.isDark());
    }

    @Test
    void unavailableServiceReturnsLightTokensByDefaultAndRespectsExplicitMode() {
        final UiHostCapabilityService unavailable = UiHostCapabilityService.unavailable();
        assertEquals(UiThemeTokens.LIGHT, unavailable.themeTokens());
        assertEquals(UiThemeTokens.LIGHT, unavailable.themeTokens(null));
        assertEquals(UiThemeTokens.LIGHT, unavailable.themeTokens(UiHostColorMode.LIGHT));
        assertEquals(UiThemeTokens.DARK, unavailable.themeTokens(UiHostColorMode.DARK));
    }

    @Test
    void validatesHexStringsAndConvertsToUiColor() {
        assertThrows(
                IllegalArgumentException.class, () -> new UiThemeTokens.BannerTokens("#FFFFFF", "#000000", "#111111"));
        assertThrows(IllegalArgumentException.class, () -> new UiThemeTokens.HighlightTokens("not-a-color", "#000000"));
        assertThrows(IllegalArgumentException.class, () -> UiThemeTokens.toUiColor("#12345"));

        final UiColor accent = UiThemeTokens.toUiColor("#155dfc");
        assertEquals(0x15 / 255.0F, accent.red(), 1e-6F);
        assertEquals(0x5d / 255.0F, accent.green(), 1e-6F);
        assertEquals(0xfc / 255.0F, accent.blue(), 1e-6F);
        assertEquals(1.0F, accent.alpha(), 1e-6F);
    }

    private static void assertMatchesWindowTokens(final UiHostColorMode mode, final UiThemeTokens tokens) {
        assertEquals(mode, tokens.mode());
        assertEquals(
                TurboismThemeTokens.toHex(TurboismThemeTokens.surfaceBackground(mode)), tokens.surfaceBackground());
        assertEquals(
                TurboismThemeTokens.toHex(TurboismThemeTokens.surfaceSubtleBackground(mode)),
                tokens.surfaceSubtleBackground());
        assertEquals(TurboismThemeTokens.toHex(TurboismThemeTokens.cardBackground(mode)), tokens.cardBackground());
        assertEquals(
                TurboismThemeTokens.toHex(TurboismThemeTokens.cardSubtleBackground(mode)),
                tokens.cardSubtleBackground());
        assertEquals(TurboismThemeTokens.toHex(TurboismThemeTokens.inputBackground(mode)), tokens.inputBackground());
        assertEquals(TurboismThemeTokens.toHex(TurboismThemeTokens.borderColor(mode)), tokens.borderColor());
        assertEquals(
                TurboismThemeTokens.toHex(TurboismThemeTokens.destructiveBorder(mode)), tokens.destructiveBorder());
        assertEquals(TurboismThemeTokens.toHex(TurboismThemeTokens.textPrimary(mode)), tokens.textPrimary());
        assertEquals(TurboismThemeTokens.toHex(TurboismThemeTokens.textMuted(mode)), tokens.textMuted());
        assertEquals(TurboismThemeTokens.toHex(TurboismThemeTokens.linkForeground(mode)), tokens.linkForeground());
        assertEquals(
                TurboismThemeTokens.toHex(TurboismThemeTokens.successForeground(mode)), tokens.successForeground());
        assertEquals(
                TurboismThemeTokens.toHex(TurboismThemeTokens.warningForeground(mode)), tokens.warningForeground());
        assertEquals(TurboismThemeTokens.toHex(TurboismThemeTokens.errorForeground(mode)), tokens.errorForeground());
        assertEquals(
                TurboismThemeTokens.toHex(TurboismThemeTokens.primaryActionBackground(mode)),
                tokens.primaryActionBackground());
        assertEquals(
                TurboismThemeTokens.toHex(TurboismThemeTokens.primaryActionForeground(mode)),
                tokens.primaryActionForeground());
        assertEquals(
                TurboismThemeTokens.toHex(TurboismThemeTokens.secondaryActionBackground(mode)),
                tokens.secondaryActionBackground());
        assertEquals(
                TurboismThemeTokens.toHex(TurboismThemeTokens.secondaryActionForeground(mode)),
                tokens.secondaryActionForeground());
        assertBanner(TurboismThemeTokens.infoBanner(mode), tokens.infoBanner());
        assertBanner(TurboismThemeTokens.successBanner(mode), tokens.successBanner());
        assertBanner(TurboismThemeTokens.warningBanner(mode), tokens.warningBanner());
        assertBanner(TurboismThemeTokens.errorBanner(mode), tokens.errorBanner());
        assertEquals(
                TurboismThemeTokens.toHex(
                        TurboismThemeTokens.tableHighlight(mode).background()),
                tokens.tableHighlight().background());
        assertEquals(
                TurboismThemeTokens.toHex(
                        TurboismThemeTokens.tableHighlight(mode).foreground()),
                tokens.tableHighlight().foreground());
        assertEquals(TurboismThemeTokens.codeBlockBackgroundHex(mode), tokens.codeBlockBackgroundHex());
        assertEquals(TurboismThemeTokens.tableBorderHex(mode), tokens.tableBorderHex());
        assertEquals(TurboismThemeTokens.blockquoteHex(mode), tokens.blockquoteHex());
        assertEquals(TurboismThemeTokens.linkHex(mode), tokens.linkHex());
    }

    private static void assertBanner(
            final TurboismThemeTokens.BannerColors expected, final UiThemeTokens.BannerTokens actual) {
        assertEquals(TurboismThemeTokens.toHex(expected.background()), actual.background());
        assertEquals(TurboismThemeTokens.toHex(expected.foreground()), actual.foreground());
        assertEquals(TurboismThemeTokens.toHex(expected.border()), actual.border());
    }
}
