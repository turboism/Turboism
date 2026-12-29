package dev.turboism.plugin.uitheme.model;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.UiHostColorMode;
import java.awt.Window;
import java.util.Optional;

/** Factory for creating a {@link ThemeManagerView} on the Swing EDT. */
@FunctionalInterface
public interface ThemeManagerViewFactory {

    /**
     * Creates a theme manager view, or returns {@link Optional#empty()} when headless or unavailable.
     *
     * @param owner the owner window
     * @param localization the plugin localization
     * @param colorMode the host color mode
     * @param actions the action callbacks
     * @return the created view, or empty if unavailable
     */
    Optional<ThemeManagerView> create(
            Window owner, PluginLocalization localization, UiHostColorMode colorMode, ThemeManagerActions actions);
}
