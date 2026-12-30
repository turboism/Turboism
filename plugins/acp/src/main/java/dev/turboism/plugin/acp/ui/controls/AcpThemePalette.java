package dev.turboism.plugin.acp.ui.controls;

import java.awt.Color;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Dynamic semantic color palette read on paint so live theme switches update every control.
 *
 * @param backgroundSupplier supplier for primary background color
 * @param surfaceSupplier supplier for elevated surface color
 * @param foregroundSupplier supplier for primary foreground text color
 * @param mutedSupplier supplier for muted/secondary foreground color
 * @param borderSupplier supplier for border color
 * @param accentSupplier supplier for accent color
 * @param selectedSessionSupplier supplier for selected session highlight color
 * @param inputBackgroundSupplier supplier for input field background color
 * @param inputOutlineSupplier supplier for input field outline color
 * @param messageSurfaceSupplier supplier for message card surface color
 * @param inkSupplier supplier for ink color
 * @param highlightSupplier supplier for highlight color
 * @param selectionBackgroundSupplier supplier for text selection background color
 * @param selectionForegroundSupplier supplier for text selection foreground color
 */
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

    /**
     * Validates that all color suppliers are non-null.
     *
     * @param backgroundSupplier supplier for primary background color
     * @param surfaceSupplier supplier for elevated surface color
     * @param foregroundSupplier supplier for primary foreground text color
     * @param mutedSupplier supplier for muted/secondary foreground color
     * @param borderSupplier supplier for border color
     * @param accentSupplier supplier for accent color
     * @param selectedSessionSupplier supplier for selected session highlight color
     * @param inputBackgroundSupplier supplier for input field background color
     * @param inputOutlineSupplier supplier for input field outline color
     * @param messageSurfaceSupplier supplier for message card surface color
     * @param inkSupplier supplier for ink color
     * @param highlightSupplier supplier for highlight color
     * @param selectionBackgroundSupplier supplier for text selection background color
     * @param selectionForegroundSupplier supplier for text selection foreground color
     */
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

    /**
     * Returns the current background color.
     *
     * @return background color
     */
    public Color background() {
        return backgroundSupplier.get();
    }

    /**
     * Returns the current surface color.
     *
     * @return surface color
     */
    public Color surface() {
        return surfaceSupplier.get();
    }

    /**
     * Returns the current foreground color.
     *
     * @return foreground color
     */
    public Color foreground() {
        return foregroundSupplier.get();
    }

    /**
     * Returns the current muted text color.
     *
     * @return muted color
     */
    public Color muted() {
        return mutedSupplier.get();
    }

    /**
     * Returns the current border color.
     *
     * @return border color
     */
    public Color border() {
        return borderSupplier.get();
    }

    /**
     * Returns the current accent color.
     *
     * @return accent color
     */
    public Color accent() {
        return accentSupplier.get();
    }

    /**
     * Returns the current selected session background color.
     *
     * @return selected session color
     */
    public Color selectedSession() {
        return selectedSessionSupplier.get();
    }

    /**
     * Returns the current input background color.
     *
     * @return input background color
     */
    public Color inputBackground() {
        return inputBackgroundSupplier.get();
    }

    /**
     * Returns the current input outline color.
     *
     * @return input outline color
     */
    public Color inputOutline() {
        return inputOutlineSupplier.get();
    }

    /**
     * Returns the current message surface color.
     *
     * @return message surface color
     */
    public Color messageSurface() {
        return messageSurfaceSupplier.get();
    }

    /**
     * Returns the current ink color.
     *
     * @return ink color
     */
    public Color ink() {
        return inkSupplier.get();
    }

    /**
     * Returns the current highlight color.
     *
     * @return highlight color
     */
    public Color highlight() {
        return highlightSupplier.get();
    }

    /**
     * Returns the current selection background color.
     *
     * @return selection background color
     */
    public Color selectionBackground() {
        return selectionBackgroundSupplier.get();
    }

    /**
     * Returns the current selection foreground color.
     *
     * @return selection foreground color
     */
    public Color selectionForeground() {
        return selectionForegroundSupplier.get();
    }

    /**
     * Returns a copy of {@code base} with the given clamped alpha channel.
     *
     * @param base source color
     * @param alpha alpha channel in {@code [0, 255]}
     * @return color with applied alpha
     */
    public static Color withAlpha(final Color base, final int alpha) {
        return new Color(base.getRed(), base.getGreen(), base.getBlue(), Math.max(0, Math.min(255, alpha)));
    }

    /**
     * Picks a high-contrast foreground color (dark ink or white) for the given fill color.
     *
     * @param fill background fill color
     * @return contrasting foreground color
     */
    public static Color contrastingForeground(final Color fill) {
        final double luminance = (0.299 * fill.getRed() + 0.587 * fill.getGreen() + 0.114 * fill.getBlue()) / 255.0;
        return luminance > 0.58 ? new Color(0x18181B) : Color.WHITE;
    }
}
