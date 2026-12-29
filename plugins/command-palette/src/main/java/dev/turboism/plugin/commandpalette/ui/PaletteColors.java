package dev.turboism.plugin.commandpalette.ui;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Color;
import java.util.Locale;

/**
 * Theme-aware color and WCAG 2.1 contrast helpers for the command palette.
 *
 * <p>Guarantees that match highlights, secondary identifiers, section headers, and inline
 * error banners remain readable (WCAG AA &ge; 4.5:1) across both dark and light Look and Feel
 * themes.
 */
final class PaletteColors {

    static final double MIN_CONTRAST_RATIO = 4.5;

    private static final Color[] DARK_BG_HIGHLIGHTS = {
        new Color(0x7BD0FF), // bright sky cyan
        new Color(0xFFE083), // warm amber gold
        new Color(0x93C5FD), // light periwinkle blue
        new Color(0x6EE7B7), // bright mint
    };

    private static final Color[] LIGHT_BG_HIGHLIGHTS = {
        new Color(0x0053DB), // deep cobalt blue
        new Color(0x0B6E3B), // deep forest green
        new Color(0x7C2D12), // deep rust
        new Color(0x003EA8), // dark navy
    };

    private static final Color[] SELECTED_HIGHLIGHTS = {
        new Color(0xFFF3B0), // bright pale gold (>= 4.5:1 on #2563EB and dark selections)
        new Color(0xFFE083), // warm amber gold
        new Color(0xFFFFFF), // pure white
        new Color(0x002A78), // deep navy (high contrast on light selections)
        new Color(0x111111), // near-black
    };

    private PaletteColors() {}

    /**
     * Picks a contrast-verified highlight color (&ge; 4.5:1 against {@code background}) for
     * matched characters in a result row.
     */
    static Color highlightColor(final Color background, final Color foreground, final boolean selected) {
        final Color[] candidates;
        if (selected) {
            candidates = SELECTED_HIGHLIGHTS;
        } else {
            candidates = isDark(background) ? DARK_BG_HIGHLIGHTS : LIGHT_BG_HIGHLIGHTS;
        }
        for (final Color candidate : candidates) {
            if (contrastRatio(candidate, background) >= MIN_CONTRAST_RATIO) {
                return candidate;
            }
        }
        if (contrastRatio(foreground, background) >= MIN_CONTRAST_RATIO) {
            return foreground;
        }
        return isDark(background) ? Color.WHITE : Color.BLACK;
    }

    /**
     * Computes a muted yet readable (&ge; 4.5:1) foreground color for secondary metadata such as
     * command IDs and footer hints.
     */
    static Color secondaryForeground(final Color background, final Color foreground, final boolean selected) {
        final double weight = selected ? 0.80 : 0.68;
        return ensureContrast(blend(foreground, background, weight), background, foreground);
    }

    /** Computes a readable (&ge; 4.5:1) muted foreground color for section header labels. */
    static Color sectionHeaderForeground(final Color background, final Color foreground) {
        return ensureContrast(blend(foreground, background, 0.62), background, foreground);
    }

    /** Subtle tinted surface for the inline error banner. */
    static Color bannerBackground(final Color panelBackground) {
        final Color tint = isDark(panelBackground) ? new Color(0x6B1C23) : new Color(0xFDE8E8);
        return blend(tint, panelBackground, isDark(panelBackground) ? 0.55 : 0.85);
    }

    /** Left-edge accent stripe for the inline error banner. */
    static Color bannerAccent(final Color panelBackground) {
        return isDark(panelBackground) ? new Color(0xEEC200) : new Color(0xC81E1E);
    }

    /** High-contrast foreground for text inside the inline error banner. */
    static Color bannerForeground(final Color bannerBackground, final Color panelForeground) {
        if (contrastRatio(panelForeground, bannerBackground) >= MIN_CONTRAST_RATIO) {
            return panelForeground;
        }
        return isDark(bannerBackground) ? new Color(0xF5F5F7) : new Color(0x1F1F22);
    }

    /** Subtle 1px divider color derived from background and foreground. */
    static Color dividerColor(final Color background, final Color foreground) {
        return blend(foreground, background, isDark(background) ? 0.20 : 0.16);
    }

    /** Subtle pill background for inline keyboard shortcut badges. */
    static Color badgeBackground(final Color rowBackground, final Color rowForeground, final boolean selected) {
        if (selected) {
            return isDark(rowBackground)
                    ? blend(Color.BLACK, rowBackground, 0.28)
                    : blend(Color.WHITE, rowBackground, 0.35);
        }
        return blend(rowForeground, rowBackground, isDark(rowBackground) ? 0.14 : 0.08);
    }

    /** Subtle 1px border for inline keyboard shortcut badges. */
    static Color badgeBorder(final Color rowBackground, final Color rowForeground, final boolean selected) {
        final double weight = selected ? 0.38 : (isDark(rowBackground) ? 0.28 : 0.22);
        return blend(rowForeground, rowBackground, weight);
    }

    /** Contrast-verified (&ge; 4.5:1) foreground for text inside an inline shortcut badge. */
    static Color badgeForeground(final Color badgeBackground, final Color rowForeground, final boolean selected) {
        final double weight = selected ? 0.92 : 0.82;
        return ensureContrast(blend(rowForeground, badgeBackground, weight), badgeBackground, rowForeground);
    }

    static boolean isDark(final Color color) {
        return TurboismThemeTokens.isDark(color);
    }

    /** WCAG 2.1 relative luminance in {@code [0.0, 1.0]}. */
    static double relativeLuminance(final Color color) {
        final double r = linearize(color.getRed() / 255.0);
        final double g = linearize(color.getGreen() / 255.0);
        final double b = linearize(color.getBlue() / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    /** WCAG 2.1 contrast ratio in {@code [1.0, 21.0]}. */
    static double contrastRatio(final Color first, final Color second) {
        final double l1 = relativeLuminance(first);
        final double l2 = relativeLuminance(second);
        final double lighter = Math.max(l1, l2);
        final double darker = Math.min(l1, l2);
        return (lighter + 0.05) / (darker + 0.05);
    }

    static String toHex(final Color color) {
        return TurboismThemeTokens.toHex(color).toUpperCase(Locale.ROOT);
    }

    private static Color ensureContrast(final Color preferred, final Color background, final Color fallback) {
        if (contrastRatio(preferred, background) >= MIN_CONTRAST_RATIO) {
            return preferred;
        }
        // Step toward fallback (or white/black) until minimum contrast is reached.
        final Color target = contrastRatio(fallback, background) >= MIN_CONTRAST_RATIO
                ? fallback
                : (isDark(background) ? Color.WHITE : Color.BLACK);
        for (int step = 1; step <= 10; step++) {
            final Color candidate = blend(target, preferred, step / 10.0);
            if (contrastRatio(candidate, background) >= MIN_CONTRAST_RATIO) {
                return candidate;
            }
        }
        return target;
    }

    static Color blend(final Color a, final Color b, final double weightA) {
        final double clamped = Math.max(0.0, Math.min(1.0, weightA));
        final double weightB = 1.0 - clamped;
        final int r = (int) Math.round(a.getRed() * clamped + b.getRed() * weightB);
        final int g = (int) Math.round(a.getGreen() * clamped + b.getGreen() * weightB);
        final int bl = (int) Math.round(a.getBlue() * clamped + b.getBlue() * weightB);
        return new Color(Math.max(0, Math.min(255, r)), Math.max(0, Math.min(255, g)), Math.max(0, Math.min(255, bl)));
    }

    private static double linearize(final double channel) {
        return channel <= 0.03928 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }
}
