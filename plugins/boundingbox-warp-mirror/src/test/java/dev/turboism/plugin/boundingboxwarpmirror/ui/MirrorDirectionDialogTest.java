package dev.turboism.plugin.boundingboxwarpmirror.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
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

    @Test
    void centersDialogOnAnchorInsideUsableBounds() {
        final MirrorDirectionDialog.Anchor anchor =
                new MirrorDirectionDialog.Anchor(new Point(800, 500), new Rectangle(0, 0, 1920, 1040));

        final Point location = MirrorDirectionDialog.resolveDialogLocation(anchor, new Dimension(280, 240));

        assertEquals(new Point(660, 380), location);
    }

    @Test
    void clampsDialogLocationInsideUsableMonitorBounds() {
        final Rectangle leftMonitor = new Rectangle(-1920, 40, 1920, 1000);
        final Dimension dialogSize = new Dimension(280, 240);

        final Point nearTopLeft = MirrorDirectionDialog.resolveDialogLocation(
                new MirrorDirectionDialog.Anchor(new Point(-1900, 60), leftMonitor), dialogSize);
        final Point nearBottomRight = MirrorDirectionDialog.resolveDialogLocation(
                new MirrorDirectionDialog.Anchor(new Point(-10, 1030), leftMonitor), dialogSize);

        assertEquals(new Point(-1920, 40), nearTopLeft);
        assertEquals(new Point(-280, 800), nearBottomRight);
    }

    @Test
    void centersDialogWithoutClampingWhenScreenBoundsUnavailable() {
        final MirrorDirectionDialog.Anchor anchor = new MirrorDirectionDialog.Anchor(new Point(100, 80), null);

        final Point location = MirrorDirectionDialog.resolveDialogLocation(anchor, new Dimension(280, 240));

        assertEquals(new Point(-40, -40), location);
    }
}
