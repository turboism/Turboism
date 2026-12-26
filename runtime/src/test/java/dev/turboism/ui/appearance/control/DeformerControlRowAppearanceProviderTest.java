package dev.turboism.ui.appearance.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.awt.Color;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JLabel;
import org.junit.jupiter.api.Test;

class DeformerControlRowAppearanceProviderTest {
    @Test
    void controlRowUsesDeformerPaletteSeparateFromDeformerTreePalette() throws Exception {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        final PaletteAppearanceCoordinator.Scope scope =
                new PaletteAppearanceCoordinator.Scope("content", 1, "model", 1, 9, 1);
        coordinator.reconcile(scope);
        coordinator.register(
                "plugin",
                1,
                scope,
                PaletteAppearanceCoordinator.Palette.DEFORMER_PART,
                "WarpA",
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                new UiColor(0.1F, 0.2F, 0.3F, 1.0F));
        coordinator.register(
                "plugin",
                1,
                scope,
                PaletteAppearanceCoordinator.Palette.DEFORMER,
                "WarpA",
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                new UiColor(0x77 / 255.0F, 0x88 / 255.0F, 0x99 / 255.0F, 1.0F));
        final DeformerControlRowAppearanceProvider provider = new DeformerControlRowAppearanceProvider(coordinator);
        final JLabel label = new JLabel();
        label.setForeground(Color.BLACK);

        javax.swing.SwingUtilities.invokeAndWait(() -> provider.apply(9, "WarpA", label));

        assertEquals(new Color(0x77, 0x88, 0x99), label.getForeground());
        javax.swing.SwingUtilities.invokeAndWait(provider::close);
        assertEquals(Color.BLACK, label.getForeground());
    }

    @Test
    void hasWorkTracksOverridesAndOutstandingRestores() throws Exception {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        final PaletteAppearanceCoordinator.Scope scope =
                new PaletteAppearanceCoordinator.Scope("content", 1, "model", 1, 9, 1);
        coordinator.reconcile(scope);
        final DeformerControlRowAppearanceProvider provider = new DeformerControlRowAppearanceProvider(coordinator);
        final JLabel label = new JLabel();
        label.setForeground(Color.BLACK);

        assertFalse(provider.hasWork(9));

        final Registration registration = coordinator.register(
                "plugin",
                1,
                scope,
                PaletteAppearanceCoordinator.Palette.DEFORMER,
                "WarpA",
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                new UiColor(0x77 / 255.0F, 0x88 / 255.0F, 0x99 / 255.0F, 1.0F));
        assertTrue(provider.hasWork(9));
        assertFalse(provider.hasWork(8));

        javax.swing.SwingUtilities.invokeAndWait(() -> provider.apply(9, "WarpA", label));
        assertEquals(new Color(0x77, 0x88, 0x99), label.getForeground());

        final AtomicBoolean workWhileRestoreIsPending = new AtomicBoolean();
        final AtomicReference<Color> foregroundWhileRestoreIsPending = new AtomicReference<>();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            registration.close();
            // The revoked style is still tracked until the scheduled restore has actually run.
            workWhileRestoreIsPending.set(provider.hasWork(9));
            foregroundWhileRestoreIsPending.set(label.getForeground());
        });
        assertTrue(workWhileRestoreIsPending.get());
        assertEquals(new Color(0x77, 0x88, 0x99), foregroundWhileRestoreIsPending.get());

        javax.swing.SwingUtilities.invokeAndWait(() -> {});
        assertFalse(provider.hasWork(9));
        assertEquals(Color.BLACK, label.getForeground());
        javax.swing.SwingUtilities.invokeAndWait(provider::close);
    }
}
