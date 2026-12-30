package dev.turboism.plugin.commandpalette.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.commandpalette.domain.CommandMatcher;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Color;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;

class PaletteColorsTest {

    @Test
    void contrastVerifiedTokensPassWcagAaAcrossDarkAndLightThemes() {
        // Dark theme palette (matching Cubism Studio dark surface)
        assertThemeContrast(
                new Color(0x1F1F22), // List.background
                new Color(0xE4E1E6), // List.foreground
                new Color(0x2563EB), // List.selectionBackground
                new Color(0xEEEFFF)); // List.selectionForeground

        // Light theme palette
        assertThemeContrast(
                new Color(0xFFFFFF), // List.background
                new Color(0x1C1C1E), // List.foreground
                new Color(0x2563EB), // List.selectionBackground
                new Color(0xFFFFFF)); // List.selectionForeground

        // Light theme with pale selection background (e.g. macOS/Metal light)
        assertThemeContrast(new Color(0xFFFFFF), new Color(0x111111), new Color(0xB8CFE5), new Color(0x000000));
    }

    @Test
    void isDarkMatchesTurboismThemeTokensAcrossLuminanceBoundary() {
        final Color[] samples = {
            new Color(0x1F1F22),
            new Color(127, 127, 127),
            new Color(128, 128, 128),
            new Color(135, 135, 135),
            new Color(0xFFFFFF),
            new Color(255, 110, 255),
        };
        for (final Color sample : samples) {
            assertEquals(
                    TurboismThemeTokens.isDark(sample),
                    PaletteColors.isDark(sample),
                    "PaletteColors.isDark must match TurboismThemeTokens.isDark for " + sample);
        }
    }

    private static void assertThemeContrast(
            final Color listBg, final Color listFg, final Color selBg, final Color selFg) {
        final Color unselectedHighlight = PaletteColors.highlightColor(listBg, listFg, false);
        assertTrue(
                PaletteColors.contrastRatio(unselectedHighlight, listBg) >= PaletteColors.MIN_CONTRAST_RATIO,
                "unselected highlight contrast must be >= 4.5");

        final Color selectedHighlight = PaletteColors.highlightColor(selBg, selFg, true);
        assertTrue(
                PaletteColors.contrastRatio(selectedHighlight, selBg) >= PaletteColors.MIN_CONTRAST_RATIO,
                "selected highlight contrast must be >= 4.5");

        final Color secondary = PaletteColors.secondaryForeground(listBg, listFg, false);
        assertTrue(
                PaletteColors.contrastRatio(secondary, listBg) >= PaletteColors.MIN_CONTRAST_RATIO,
                "unselected secondary foreground contrast must be >= 4.5");

        final Color selectedSecondary = PaletteColors.secondaryForeground(selBg, selFg, true);
        assertTrue(
                PaletteColors.contrastRatio(selectedSecondary, selBg) >= PaletteColors.MIN_CONTRAST_RATIO,
                "selected secondary foreground contrast must be >= 4.5");

        final Color headerFg = PaletteColors.sectionHeaderForeground(listBg, listFg);
        assertTrue(
                PaletteColors.contrastRatio(headerFg, listBg) >= PaletteColors.MIN_CONTRAST_RATIO,
                "section header contrast must be >= 4.5");

        final Color bannerBg = PaletteColors.bannerBackground(listBg);
        final Color bannerFg = PaletteColors.bannerForeground(bannerBg, listFg);
        assertTrue(
                PaletteColors.contrastRatio(bannerFg, bannerBg) >= PaletteColors.MIN_CONTRAST_RATIO,
                "error banner text contrast must be >= 4.5");

        final Color badgeBg = PaletteColors.badgeBackground(listBg, listFg, false);
        final Color badgeFg = PaletteColors.badgeForeground(badgeBg, listFg, false);
        assertTrue(
                PaletteColors.contrastRatio(badgeFg, badgeBg) >= PaletteColors.MIN_CONTRAST_RATIO,
                "unselected shortcut badge contrast must be >= 4.5");

        final Color selBadgeBg = PaletteColors.badgeBackground(selBg, selFg, true);
        final Color selBadgeFg = PaletteColors.badgeForeground(selBadgeBg, selFg, true);
        assertTrue(
                PaletteColors.contrastRatio(selBadgeFg, selBadgeBg) >= PaletteColors.MIN_CONTRAST_RATIO,
                "selected shortcut badge contrast must be >= 4.5");
    }

    @Test
    void matchRendererUsesSelectionForegroundAndContrastVerifiedHighlight() throws Exception {
        final Object prevBg = UIManager.get("List.background");
        final Object prevFg = UIManager.get("List.foreground");
        final Object prevSelBg = UIManager.get("List.selectionBackground");
        final Object prevSelFg = UIManager.get("List.selectionForeground");
        try {
            final Color darkBg = new Color(0x1F1F22);
            final Color darkFg = new Color(0xE4E1E6);
            final Color selBg = new Color(0x2563EB);
            final Color selFg = new Color(0xEEEFFF);
            UIManager.put("List.background", darkBg);
            UIManager.put("List.foreground", darkFg);
            UIManager.put("List.selectionBackground", selBg);
            UIManager.put("List.selectionForeground", selFg);

            SwingUtilities.invokeAndWait(() -> {
                final PaletteMatchRenderer renderer = new PaletteMatchRenderer();
                final CommandMatcher.Entry entry = CommandMatcher.Entry.command(
                        EditorCommand.CREATE_WARP_HANDLER, "create.warp.handler", "Create Warp Handle");
                final CommandMatcher.Match match =
                        new CommandMatcher.Match(entry, 0, new int[] {7, 8, 9, 10}, new int[0]);
                final JList<CommandMatcher.Match> list = new JList<>();

                renderer.getListCellRendererComponent(list, match, 0, true, false);
                assertEquals(selBg, renderer.renderedBackground());
                assertEquals(selFg, renderer.renderedNameForeground());
                final String expectedSelHex = PaletteColors.toHex(PaletteColors.highlightColor(selBg, selFg, true));
                assertTrue(
                        renderer.renderedNameText().contains(expectedSelHex),
                        "selected row should use contrast-verified highlight hex " + expectedSelHex);

                renderer.getListCellRendererComponent(list, match, 0, false, false);
                assertEquals(darkBg, renderer.renderedBackground());
                assertEquals(darkFg, renderer.renderedNameForeground());
                final String expectedUnselHex =
                        PaletteColors.toHex(PaletteColors.highlightColor(darkBg, darkFg, false));
                assertTrue(
                        renderer.renderedNameText().contains(expectedUnselHex),
                        "unselected row should use contrast-verified highlight hex " + expectedUnselHex);
                assertFalse(renderer.isShortcutBadgeVisible());
                assertFalse(renderer.isPinIndicatorVisible());

                // Action with shortcut and pinned state
                final CommandMatcher.Entry shellEntry = CommandMatcher.Entry.action(
                        "turboism.core", "turboism.core.settings.open", "Settings", "Ctrl+Alt+S");
                final CommandMatcher.Match shellMatch = new CommandMatcher.Match(shellEntry, 0, new int[0], new int[0]);
                renderer.applyMatch(shellMatch, false, true);
                assertTrue(renderer.isPinIndicatorVisible());
                assertTrue(renderer.isShortcutBadgeVisible());
                assertEquals("Ctrl+Alt+S", renderer.renderedShortcutText());
                assertTrue(
                        PaletteColors.contrastRatio(
                                        renderer.renderedShortcutForeground(), renderer.renderedShortcutBackground())
                                >= PaletteColors.MIN_CONTRAST_RATIO,
                        "rendered shortcut badge must meet WCAG AA contrast");

                // Unpinned row without shortcut hides both indicators
                renderer.applyMatch(match, false, false);
                assertFalse(renderer.isPinIndicatorVisible());
                assertFalse(renderer.isShortcutBadgeVisible());
                assertEquals("", renderer.renderedShortcutText());
            });
        } finally {
            UIManager.put("List.background", prevBg);
            UIManager.put("List.foreground", prevFg);
            UIManager.put("List.selectionBackground", prevSelBg);
            UIManager.put("List.selectionForeground", prevSelFg);
        }
    }
}
