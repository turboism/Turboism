package dev.turboism.adapter.cubism.editor.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.ui.surface.SectionTone;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.lang.reflect.Field;
import javax.swing.Timer;
import org.junit.jupiter.api.Test;

final class NativePhysicsParameterPanelSurfaceTest {

    @Test
    void resolvesPairedLightAndDarkPalettesWithContrastingTones() {
        final NativePhysicsParameterPanelSurface.Palette light =
                NativePhysicsParameterPanelSurface.resolvePalette(false);
        final NativePhysicsParameterPanelSurface.Palette dark = NativePhysicsParameterPanelSurface.resolvePalette(true);

        assertEquals(TurboismThemeTokens.surfaceSubtleBackground(false), light.outerBackground());
        assertEquals(TurboismThemeTokens.surfaceSubtleBackground(true), dark.outerBackground());
        assertFalse(TurboismThemeTokens.isDark(light.outerBackground()));
        assertTrue(TurboismThemeTokens.isDark(dark.outerBackground()));

        for (final SectionTone tone : SectionTone.values()) {
            final NativePhysicsParameterPanelSurface.ToneColors lightTone = light.colorsFor(tone);
            final NativePhysicsParameterPanelSurface.ToneColors darkTone = dark.colorsFor(tone);
            assertFalse(TurboismThemeTokens.isDark(lightTone.background()), "light background for " + tone);
            assertTrue(TurboismThemeTokens.isDark(lightTone.text()), "light text contrast for " + tone);
            assertTrue(TurboismThemeTokens.isDark(darkTone.background()), "dark background for " + tone);
            assertFalse(TurboismThemeTokens.isDark(darkTone.text()), "dark text contrast for " + tone);
        }
    }

    @Test
    void declaresNoSwingTimerFields() {
        for (final Field field : NativePhysicsParameterPanelSurface.class.getDeclaredFields()) {
            assertFalse(
                    Timer.class.isAssignableFrom(field.getType()),
                    "NativePhysicsParameterPanelSurface must not hold a javax.swing.Timer field: " + field.getName());
        }
    }
}
