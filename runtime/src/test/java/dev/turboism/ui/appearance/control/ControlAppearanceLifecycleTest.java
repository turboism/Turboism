package dev.turboism.ui.appearance.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.awt.Color;
import javax.swing.JLabel;
import org.junit.jupiter.api.Test;

class ControlAppearanceLifecycleTest {

    @Test
    void activeOverrideSnapshotFollowsRegistrationsScopesAndRevocations() {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        final PaletteAppearanceCoordinator.Scope scope = scope(4);
        assertFalse(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));

        coordinator.reconcile(scope);
        assertFalse(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));

        final Registration registration =
                register(coordinator, scope, PaletteAppearanceCoordinator.Palette.DEFORMER_PART);
        assertTrue(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));
        assertFalse(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER));
        assertFalse(active(coordinator, 5, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));

        coordinator.replaceHostGeneration(5);
        assertTrue(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));
        assertFalse(active(coordinator, 5, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));
        coordinator.replaceHostGeneration(4);

        coordinator.deactivate();
        assertFalse(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));
        coordinator.reconcile(scope);
        assertTrue(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));

        coordinator.reconcile(scope("other", 4));
        assertFalse(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));
        coordinator.reconcile(scope);
        assertTrue(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));

        registration.close();
        assertFalse(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER_PART));

        register(coordinator, scope, PaletteAppearanceCoordinator.Palette.PART);
        assertTrue(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.PART));
        coordinator.removeContent("content");
        assertFalse(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.PART));

        register(coordinator, scope, PaletteAppearanceCoordinator.Palette.PARAMETER);
        assertTrue(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.PARAMETER));
        coordinator.removePlugin("plugin", 1);
        assertFalse(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.PARAMETER));

        register(coordinator, scope, PaletteAppearanceCoordinator.Palette.DEFORMER);
        assertTrue(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER));
        coordinator.invalidate();
        assertFalse(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER));

        coordinator.reconcile(scope);
        register(coordinator, scope, PaletteAppearanceCoordinator.Palette.DEFORMER);
        assertTrue(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER));
        coordinator.close();
        assertFalse(active(coordinator, 4, PaletteAppearanceCoordinator.Palette.DEFORMER));
    }

    @Test
    void staleHostGenerationFailsClosedBeforeTouchingTheRenderer() throws Exception {
        final PaletteAppearanceCoordinator coordinator = new PaletteAppearanceCoordinator();
        final PaletteAppearanceCoordinator.Scope scope = scope(4);
        coordinator.reconcile(scope);
        coordinator.register(
                "plugin",
                1,
                scope,
                PaletteAppearanceCoordinator.Palette.DEFORMER_PART,
                "WarpA",
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                new UiColor(1.0F, 0.0F, 0.0F, 1.0F));
        final DeformerTreeControlAppearanceProvider provider = new DeformerTreeControlAppearanceProvider(coordinator);
        final JLabel renderer = new JLabel();
        final Color nativeColor = Color.BLACK;
        renderer.setForeground(nativeColor);

        render(provider, 3, renderer);
        assertEquals(nativeColor, renderer.getForeground());

        render(provider, 4, renderer);
        assertEquals(Color.RED, renderer.getForeground());

        coordinator.invalidate();
        renderer.setForeground(nativeColor);
        render(provider, 4, renderer);
        assertEquals(nativeColor, renderer.getForeground());
        provider.close();
    }

    private static Registration register(
            final PaletteAppearanceCoordinator coordinator,
            final PaletteAppearanceCoordinator.Scope scope,
            final PaletteAppearanceCoordinator.Palette palette) {
        return coordinator.register(
                "plugin",
                1,
                scope,
                palette,
                "WarpA",
                PaletteAppearanceCoordinator.Property.TEXT_COLOR,
                new UiColor(1.0F, 0.0F, 0.0F, 1.0F));
    }

    private static boolean active(
            final PaletteAppearanceCoordinator coordinator,
            final long hostGeneration,
            final PaletteAppearanceCoordinator.Palette palette) {
        return coordinator.hasActiveOverrides(hostGeneration, palette);
    }

    private static PaletteAppearanceCoordinator.Scope scope(final long hostGeneration) {
        return scope("content", hostGeneration);
    }

    private static PaletteAppearanceCoordinator.Scope scope(final String content, final long hostGeneration) {
        return new PaletteAppearanceCoordinator.Scope(content, 1, "model", 1, hostGeneration, 1);
    }

    private static void render(
            final DeformerTreeControlAppearanceProvider provider, final long generation, final JLabel renderer)
            throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> provider.apply(generation, "WarpA", renderer, false, false));
    }
}
