package dev.turboism.plugin.boundingboxwarpmirror.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import org.junit.jupiter.api.Test;

final class MirrorDirectionDialogTest {

    @Test
    void resolvesPairedLightAndDarkDirectionColorsWithExpectedPolarity() {
        final MirrorDirectionDialog.DirectionColors light = MirrorDirectionDialog.resolveColors(false);
        final MirrorDirectionDialog.DirectionColors dark = MirrorDirectionDialog.resolveColors(true);

        assertEquals(TurboismThemeTokens.cardBackground(false), light.defaultBackground());
        assertEquals(TurboismThemeTokens.infoBanner(false).background(), light.hoverBackground());
        assertEquals(TurboismThemeTokens.errorBanner(false).background(), light.selectedBackground());
        assertEquals(TurboismThemeTokens.borderColor(false), light.defaultBorder());
        assertEquals(TurboismThemeTokens.errorForeground(false), light.selectedBorder());

        assertEquals(TurboismThemeTokens.cardBackground(true), dark.defaultBackground());
        assertEquals(TurboismThemeTokens.infoBanner(true).background(), dark.hoverBackground());
        assertEquals(TurboismThemeTokens.errorBanner(true).background(), dark.selectedBackground());
        assertEquals(TurboismThemeTokens.borderColor(true), dark.defaultBorder());
        assertEquals(TurboismThemeTokens.errorForeground(true), dark.selectedBorder());

        assertFalse(TurboismThemeTokens.isDark(light.defaultBackground()));
        assertFalse(TurboismThemeTokens.isDark(light.hoverBackground()));
        assertFalse(TurboismThemeTokens.isDark(light.selectedBackground()));
        assertTrue(TurboismThemeTokens.isDark(light.selectedBorder()));

        assertTrue(TurboismThemeTokens.isDark(dark.defaultBackground()));
        assertTrue(TurboismThemeTokens.isDark(dark.hoverBackground()));
        assertTrue(TurboismThemeTokens.isDark(dark.selectedBackground()));
        assertFalse(TurboismThemeTokens.isDark(dark.selectedBorder()));

        assertNotEquals(light.defaultBackground(), light.hoverBackground());
        assertNotEquals(light.defaultBackground(), light.selectedBackground());
        assertNotEquals(dark.defaultBackground(), dark.hoverBackground());
        assertNotEquals(dark.defaultBackground(), dark.selectedBackground());
    }
}
