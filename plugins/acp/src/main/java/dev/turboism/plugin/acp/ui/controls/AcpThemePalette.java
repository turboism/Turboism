package dev.turboism.plugin.acp.ui.controls;

import java.awt.Color;
import java.util.Objects;
import java.util.function.Supplier;

/** Dynamic semantic color palette read on paint so live theme switches update every control. */
public record AcpThemePalette(
        Supplier<Color> backgroundSupplier,
        Supplier<Color> surfaceSupplier,
        Supplier<Color> foregroundSupplier,
        Supplier<Color> mutedSupplier,
        Supplier<Color> borderSupplier,
        Supplier<Color> accentSupplier,
        Supplier<Color> selectedSessionSupplier,
        Supplier<Color> inputBackgroundSupplier,
        Supplier<Color> inputOutlineSupplier,
        Supplier<Color> messageSurfaceSupplier,
        Supplier<Color> inkSupplier,
        Supplier<Color> highlightSupplier,
        Supplier<Color> selectionBackgroundSupplier,
        Supplier<Color> selectionForegroundSupplier) {

    public AcpThemePalette {
        Objects.requireNonNull(backgroundSupplier, "backgroundSupplier");
        Objects.requireNonNull(surfaceSupplier, "surfaceSupplier");
        Objects.requireNonNull(foregroundSupplier, "foregroundSupplier");
        Objects.requireNonNull(mutedSupplier, "mutedSupplier");
        Objects.requireNonNull(borderSupplier, "borderSupplier");
        Objects.requireNonNull(accentSupplier, "accentSupplier");
        Objects.requireNonNull(selectedSessionSupplier, "selectedSessionSupplier");
        Objects.requireNonNull(inputBackgroundSupplier, "inputBackgroundSupplier");
        Objects.requireNonNull(inputOutlineSupplier, "inputOutlineSupplier");
        Objects.requireNonNull(messageSurfaceSupplier, "messageSurfaceSupplier");
        Objects.requireNonNull(inkSupplier, "inkSupplier");
        Objects.requireNonNull(highlightSupplier, "highlightSupplier");
        Objects.requireNonNull(selectionBackgroundSupplier, "selectionBackgroundSupplier");
        Objects.requireNonNull(selectionForegroundSupplier, "selectionForegroundSupplier");
    }

    public Color background() {
        return backgroundSupplier.get();
    }

    public Color surface() {
        return surfaceSupplier.get();
    }

    public Color foreground() {
        return foregroundSupplier.get();
    }

    public Color muted() {
        return mutedSupplier.get();
    }

    public Color border() {
        return borderSupplier.get();
    }

    public Color accent() {
        return accentSupplier.get();
    }

    public Color selectedSession() {
        return selectedSessionSupplier.get();
    }

    public Color inputBackground() {
        return inputBackgroundSupplier.get();
    }

    public Color inputOutline() {
        return inputOutlineSupplier.get();
    }

    public Color messageSurface() {
        return messageSurfaceSupplier.get();
    }

    public Color ink() {
        return inkSupplier.get();
    }

    public Color highlight() {
        return highlightSupplier.get();
    }

    public Color selectionBackground() {
        return selectionBackgroundSupplier.get();
    }

    public Color selectionForeground() {
        return selectionForegroundSupplier.get();
    }

    public static Color withAlpha(final Color base, final int alpha) {
        return new Color(base.getRed(), base.getGreen(), base.getBlue(), Math.max(0, Math.min(255, alpha)));
    }

    public static Color contrastingForeground(final Color fill) {
        final double luminance = (0.299 * fill.getRed() + 0.587 * fill.getGreen() + 0.114 * fill.getBlue()) / 255.0;
        return luminance > 0.58 ? new Color(0x18181B) : Color.WHITE;
    }
}
