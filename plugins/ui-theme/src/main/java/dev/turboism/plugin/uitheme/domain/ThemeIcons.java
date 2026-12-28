package dev.turboism.plugin.uitheme.domain;

/**
 * Which icon set a theme pairs with - the light or the dark variant. Independent of
 * {@link ThemeBase}, so a light-based theme may still ask for dark icons.
 */
public enum ThemeIcons {
    /** Light. */
    LIGHT,
    /** Dark. */
    DARK
}
