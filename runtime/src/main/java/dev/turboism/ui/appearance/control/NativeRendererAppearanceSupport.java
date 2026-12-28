package dev.turboism.ui.appearance.control;

import dev.turboism.sdk.plugin.Registration;
import java.awt.Component;
import java.util.Objects;
import javax.swing.SwingUtilities;

/** Shared lifecycle, style tracking, and coalesced EDT restore support for native renderer providers. */
final class NativeRendererAppearanceSupport implements AutoCloseable {
    private final PaletteAppearanceCoordinator coordinator;
    private final PaletteAppearanceCoordinator.Palette[] palettes;
    private final NativeStyleTracker styles = new NativeStyleTracker();
    private final CoalescedEdtAction restoreAction = new CoalescedEdtAction(this::runRestore);
    private final Registration changeSubscription;

    /**
     * Creates renderer appearance support subscribed to {@code coordinator} for the given palettes.
     *
     * @param coordinator palette coordinator supplying resolved styles and change notifications
     * @param palettes non-empty palettes checked by {@link #hasWork(long)}
     */
    NativeRendererAppearanceSupport(
            final PaletteAppearanceCoordinator coordinator, final PaletteAppearanceCoordinator.Palette... palettes) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        Objects.requireNonNull(palettes, "palettes");
        if (palettes.length == 0) {
            throw new IllegalArgumentException("palettes must not be empty");
        }
        final PaletteAppearanceCoordinator.Palette[] copy = palettes.clone();
        for (final PaletteAppearanceCoordinator.Palette palette : copy) {
            Objects.requireNonNull(palette, "palette");
        }
        this.palettes = copy;
        this.changeSubscription = coordinator.onChange(this::restore);
    }

    Component apply(
            final long hostGeneration,
            final PaletteAppearanceCoordinator.Palette palette,
            final String id,
            final Component component) {
        Objects.requireNonNull(palette, "palette");
        Objects.requireNonNull(id, "id");
        final Component target = Objects.requireNonNull(component, "component");
        if (!SwingUtilities.isEventDispatchThread()) return target;
        styles.apply(target, coordinator.resolveCurrent(hostGeneration, palette, id));
        return target;
    }

    void restoreRenderer(final Component component) {
        styles.restoreRenderer(component);
    }

    boolean hasWork(final long hostGeneration) {
        if (styles.hasTrackedStyles()) return true;
        for (final PaletteAppearanceCoordinator.Palette palette : palettes) {
            if (coordinator.hasActiveOverrides(hostGeneration, palette)) return true;
        }
        return false;
    }

    void restore() {
        restoreAction.trigger();
    }

    private void runRestore() {
        styles.restoreAll();
        PaletteTableRepaint.request();
    }

    @Override
    public void close() {
        changeSubscription.close();
        restore();
    }
}
