package dev.turboism.shell.service;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.EmbeddedPanelId;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.image.BufferedImage;
import java.net.URL;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.imageio.ImageIO;

/**
 * Builds the framework shell's entry points into the Editor: the Turboism embedded panel, the main
 * toolbar button, and the Turboism menu items (settings, plugin management, logs, about).
 *
 * <p>Each {@code register*} method contributes exactly one item and hands back its
 * {@link Registration}; the service keeps no list of what it registered, so the caller owns
 * unregistration. Menu labels are resolved through {@link PluginLocalization} at registration time,
 * falling back to an English literal when the catalog has no entry for the key, so a missing
 * translation never surfaces a raw resource key to the user.
 *
 * <p>Registration and activation reach into the host UI and are expected to run on the Cubism host
 * thread.
 */
public final class MainToolbarHomeEntryService {

    /** Action id. */
    public static final String ACTION_ID = "turboism.core.open";
    /** English compatibility value; external consumers must never see a raw resource key. */
    public static final String ACTION_LABEL = "Open Turboism";
    /** Internal catalog key for the home action label; used only by production localization. */
    public static final String ACTION_LABEL_KEY = "main-toolbar.home.action";

    /** Market action id. */
    public static final String MARKET_ACTION_ID = "turboism.core.market.open";
    /** Market menu label key. */
    public static final String MARKET_MENU_LABEL_KEY = "main-toolbar.market-menu.label";
    /** Plugin settings action id. */
    public static final String PLUGIN_SETTINGS_ACTION_ID = "turboism.core.plugin-settings.open";
    /** Plugin settings menu label key. */
    public static final String PLUGIN_SETTINGS_MENU_LABEL_KEY = "main-toolbar.plugin-settings-menu.label";
    /** Settings action id. */
    public static final String SETTINGS_ACTION_ID = "turboism.core.settings.open";
    /** Plugins action id. */
    public static final String PLUGINS_ACTION_ID = "turboism.core.plugins.open";
    /** Logs action id. */
    public static final String LOGS_ACTION_ID = "turboism.core.logs.open";
    /** Keybindings action id. */
    public static final String KEYBINDINGS_ACTION_ID = "turboism.core.keybindings.open";
    /** About action id. */
    public static final String ABOUT_ACTION_ID = "turboism.core.about.open";
    /** Guide action id. */
    public static final String GUIDE_ACTION_ID = "turboism.core.guide.open";
    /** Install action id. */
    public static final String INSTALL_ACTION_ID = "turboism.core.plugins.install";
    /** Turboism panel id. */
    public static final EmbeddedPanelId TURBOISM_PANEL_ID = EmbeddedPanelId.of("turboism.panel.main");

    private static final String CONTRIBUTION_ID = "turboism.core.home-entry";
    private static final String LABEL_KEY = "main-toolbar.home.aria-label";
    private static final String TOOLTIP_KEY = "main-toolbar.home.tooltip";
    private static final String SETTINGS_MENU_LABEL_KEY = "main-toolbar.settings-menu.label";
    private static final String PLUGINS_MENU_LABEL_KEY = "main-toolbar.plugins-menu.label";
    private static final String LOGS_MENU_LABEL_KEY = "main-toolbar.logs-menu.label";
    private static final String KEYBINDINGS_MENU_LABEL_KEY = "main-toolbar.keybindings-menu.label";
    private static final String ABOUT_MENU_LABEL_KEY = "main-toolbar.about-menu.label";
    private static final String TURBOISM_MENU_ROOT_KEY = "main-toolbar.menu-root.label";
    private static final String TURBOISM_PANEL_TITLE_KEY = "common.turboism";
    private static final String ICON_RESOURCE_PATH = "icons/main-toolbar-home.png";
    private static final String INSTALLER_ICON_RESOURCE_PATH = "icons/main-toolbar-installer.png";
    private static final int ORDER = 10;

    private final UiHostCapabilityService uiHost;
    private final MainToolbarRegistry mainToolbar;
    private final MenuRegistry menus;
    private final PluginLocalization localization;
    private final RuntimeSettingsService runtimeSettings;
    private final CorePluginManagement plugins;

    /**
     * Creates a new {@code MainToolbarHomeEntryService} instance.
     *
     * @param uiHost the ui host
     * @param mainToolbar the main toolbar
     * @param menus the menus
     * @param localization the localization
     */
    public MainToolbarHomeEntryService(
            final UiHostCapabilityService uiHost,
            final MainToolbarRegistry mainToolbar,
            final MenuRegistry menus,
            final PluginLocalization localization) {
        this(
                uiHost,
                mainToolbar,
                menus,
                localization,
                new RuntimeSettingsService() {
                    private RuntimeSettings settings = new RuntimeSettings(false, "INFO", true, true, true);

                    @Override
                    public RuntimeSettings read() {
                        return settings;
                    }

                    @Override
                    public RuntimeSettings save(final RuntimeSettings value) {
                        settings = value;
                        return value;
                    }

                    @Override
                    public DockCleanupResult cleanEmptyDocks() {
                        return new DockCleanupResult("Empty dock cleanup completed.");
                    }
                },
                new CorePluginManagement() {
                    @Override
                    public List<PluginInfo> plugins() {
                        return List.of();
                    }

                    @Override
                    public OperationResult install() {
                        return OperationResult.rejected("Unavailable");
                    }

                    @Override
                    public OperationResult uninstall(final String id) {
                        return OperationResult.rejected("Unavailable");
                    }

                    @Override
                    public OperationResult setEnabled(final String id, final boolean enabled) {
                        return OperationResult.rejected("Unavailable");
                    }
                });
    }

    /**
     * Creates a new {@code MainToolbarHomeEntryService} instance.
     *
     * @param uiHost the ui host
     * @param mainToolbar the main toolbar
     * @param menus the menus
     * @param localization the localization
     * @param runtimeSettings the runtime settings
     * @param plugins the plugins
     */
    public MainToolbarHomeEntryService(
            final UiHostCapabilityService uiHost,
            final MainToolbarRegistry mainToolbar,
            final MenuRegistry menus,
            final PluginLocalization localization,
            final RuntimeSettingsService runtimeSettings,
            final CorePluginManagement plugins) {
        this.uiHost = Objects.requireNonNull(uiHost, "uiHost");
        this.mainToolbar = Objects.requireNonNull(mainToolbar, "mainToolbar");
        this.menus = Objects.requireNonNull(menus, "menus");
        this.localization = Objects.requireNonNull(localization, "localization");
        this.runtimeSettings = Objects.requireNonNull(runtimeSettings, "runtimeSettings");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
    }

    /**
     * Contributes the Turboism embedded panel to the right-hand dock, initially empty.
     *
     * @return the panel registration; closing it removes the panel from the host
     */
    public Registration registerTurboismPanel() {
        return uiHost.contributeEmbeddedPanel(new EmbeddedPanelContribution(
                TURBOISM_PANEL_ID.value(), localized(TURBOISM_PANEL_TITLE_KEY, "Turboism"), "right", 0, panelView()));
    }

    /**
     * Contributes the Turboism button to the main toolbar, after the host-owned Home group divider.
     *
     * @return the button registration; closing it removes the button from the toolbar
     */
    public Registration registerHomeEntry() {
        final boolean textIcon = runtimeSettings.read().useTextIcon();
        installWindowIcon(textIcon);
        final MainToolbarRegistry.IconVariants icons = textIcon
                ? new MainToolbarRegistry.IconVariants(
                        ICON_RESOURCE_PATH,
                        Optional.of("icons/main-toolbar-home-hover.png"),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())
                : MainToolbarRegistry.IconVariants.normal(INSTALLER_ICON_RESOURCE_PATH);
        return mainToolbar.contributeButton(new MainToolbarRegistry.MainToolbarButtonContribution(
                CONTRIBUTION_ID,
                ACTION_ID,
                LABEL_KEY,
                TOOLTIP_KEY,
                icons,
                MainToolbarRegistry.Placement.after(MainToolbarRegistry.Anchor.HOST_HOME_ENTRY),
                ORDER));
    }

    /**
     * Contributes the Plugin Market item under the Turboism menu.
     *
     * @return the menu registration; closing it removes the item
     */
    public Registration registerPluginMarketMenu() {
        return menu(localization.text(MARKET_MENU_LABEL_KEY), MARKET_ACTION_ID, ORDER);
    }

    /**
     * Contributes the plugin-management item under the Turboism menu, ordered after Market.
     *
     * @return the menu registration; closing it removes the item
     */
    public Registration registerPluginManagementMenu() {
        return menu(localization.text(PLUGINS_MENU_LABEL_KEY), PLUGINS_ACTION_ID, ORDER + 1);
    }

    /**
     * Contributes the Plugin Settings item under the Turboism menu, ordered after plugin management.
     *
     * @return the menu registration; closing it removes the item
     */
    public Registration registerPluginSettingsMenu() {
        return menu(localization.text(PLUGIN_SETTINGS_MENU_LABEL_KEY), PLUGIN_SETTINGS_ACTION_ID, ORDER + 2);
    }

    /**
     * Contributes the Settings item under the Turboism menu.
     *
     * @return the menu registration; closing it removes the item
     */
    public Registration registerSettingsMenu() {
        return menu(localization.text(SETTINGS_MENU_LABEL_KEY), SETTINGS_ACTION_ID, ORDER + 11);
    }

    /**
     * Contributes the Keybindings item under the Turboism menu.
     *
     * @return the menu registration; closing it removes the item
     */
    public Registration registerKeybindingsMenu() {
        return menu(localization.text(KEYBINDINGS_MENU_LABEL_KEY), KEYBINDINGS_ACTION_ID, ORDER + 12);
    }

    /**
     * Contributes the Logs item under the Turboism menu.
     *
     * @return the menu registration; closing it removes the item
     */
    public Registration registerLogsMenu() {
        return menu(localization.text(LOGS_MENU_LABEL_KEY), LOGS_ACTION_ID, ORDER + 13);
    }

    /**
     * Contributes the About item under the Turboism menu, last of the core items.
     *
     * @return the menu registration; closing it removes the item
     */
    public Registration registerAboutMenu() {
        return menu(localization.text(ABOUT_MENU_LABEL_KEY), ABOUT_ACTION_ID, ORDER + 80);
    }

    /**
     * Applies the toolbar button's icon choice to every plugin-owned window.
     *
     * <p>The assets live on the shell's classpath, so the image is resolved
     * relative to this class (including when loaded through Boot-Class-Path)
     * and handed to {@link TurboismWindowFactory} as a process-wide override.
     * Branding is best-effort: a missing or corrupt
     * asset leaves the bundled default icon in place.</p>
     */
    private void installWindowIcon(final boolean textIcon) {
        try {
            final String path = textIcon ? ICON_RESOURCE_PATH : INSTALLER_ICON_RESOURCE_PATH;
            final URL url = MainToolbarHomeEntryService.class.getResource("/" + path);
            if (url == null) {
                return;
            }
            final BufferedImage icon = ImageIO.read(url);
            if (icon != null && icon.getWidth() > 0 && icon.getHeight() > 0) {
                TurboismWindowFactory.installWindowIcon(icon);
            }
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // window branding must never block the toolbar contribution
        }
    }

    private Registration menu(final String label, final String actionId, final int order) {
        final String menuPath = localized(TURBOISM_MENU_ROOT_KEY, "Plugins") + "/" + label;
        return menus.contribute(new MenuRegistry.MenuContribution() {
            @Override
            public String menuPath() {
                return menuPath;
            }

            @Override
            public String actionId() {
                return actionId;
            }

            @Override
            public int order() {
                return order;
            }
        });
    }

    private String localized(final String key, final String fallback) {
        final String value = localization.text(key);
        return key.equals(value) ? fallback : value;
    }

    /**
     * Brings the Turboism panel to the front of its dock.
     *
     * <p>Only activates an already-contributed panel; it does not register one, so calling this
     * before {@link #registerTurboismPanel()} has no panel to show.
     */
    public void openTurboismPanel() {
        uiHost.activateEmbeddedPanel(TURBOISM_PANEL_ID);
    }

    private static PanelView panelView() {
        return PanelView.column(PanelView.text(""));
    }
}
