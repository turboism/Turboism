package dev.turboism.plugin.paletteflyout;

import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Persists per-panel sidebar visibility toggles and registers them in Plugin Settings.
 *
 * <p>Every discovered palette defaults to visible until the user explicitly hides it.</p>
 */
final class PaletteFlyoutSettings {

    static final String CONFIG_FILE = "palette-flyout.properties";
    static final String VISIBLE_KEY_PREFIX = "visible.";
    static final boolean DEFAULT_VISIBLE = true;

    private static final String SETTINGS_TAB_ID = "palette-flyout";
    private static final String NOTE_CONTROL_ID = "palette-flyout.note";
    private static final String TOGGLE_ID_PREFIX = "palette-flyout.visible.";
    private static final String KEY_SETTINGS_TITLE = "palette.flyout.settings.title";
    private static final String KEY_SETTINGS_NOTE = "palette.flyout.settings.note";
    private static final int MAX_CONTROL_ID_LENGTH = 128;

    private final PluginContext context;
    private final PluginLogger logger;
    private final Runnable onVisibilityChanged;
    private final List<Registration> scopeRegistrations = new ArrayList<>();
    private final List<Registration> controlRegistrations = new ArrayList<>();
    private List<PaletteTabInfo> contributedSettingsTabs = List.of();
    private boolean configReady;

    PaletteFlyoutSettings(final PluginContext context, final Runnable onVisibilityChanged) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.onVisibilityChanged = Objects.requireNonNull(onVisibilityChanged, "onVisibilityChanged");
    }

    /** Opens plugin config scopes for reading and writing sidebar panel visibility. */
    synchronized void enable() {
        final PluginConfigRegistry config = context.config();
        if (config == null) {
            configReady = false;
            return;
        }
        try {
            registerScope(config.readScope(CONFIG_FILE));
            registerScope(config.writeScope(CONFIG_FILE));
            configReady = true;
        } catch (RuntimeException failure) {
            closeScopes();
            configReady = false;
            logger.warn("PaletteFlyoutSettings config scope setup failed safely: " + failure.getMessage());
        }
    }

    /** Closes all contributed settings controls and config scopes. */
    synchronized void disable() {
        clearControls();
        contributedSettingsTabs = List.of();
        closeScopes();
        configReady = false;
    }

    /** Reconciles Plugin Settings toggle controls against the discovered palette tabs. */
    synchronized void syncTabControls(
            final UiHostCapabilityService uiHost,
            final List<PaletteTabInfo> discoveredTabs,
            final PluginLocalization localization) {
        if (uiHost == null || discoveredTabs.equals(contributedSettingsTabs)) {
            return;
        }
        clearControls();
        contributedSettingsTabs = List.copyOf(discoveredTabs);
        if (discoveredTabs.isEmpty()) {
            return;
        }
        final SettingsTab tab = new SettingsTab(SETTINGS_TAB_ID, localization.text(KEY_SETTINGS_TITLE));
        registerControl(uiHost.contributeSettings(new SettingsContribution(
                NOTE_CONTROL_ID,
                tab,
                new SettingsControl.Note(NOTE_CONTROL_ID, localization.text(KEY_SETTINGS_NOTE)))));
        for (final PaletteTabInfo info : discoveredTabs) {
            final String controlId = controlIdFor(info.paletteId());
            registerControl(uiHost.contributeSettings(new SettingsContribution(
                    controlId,
                    tab,
                    new SettingsControl.Toggle(
                            controlId,
                            info.title(),
                            SettingsBinding.of(
                                    () -> isVisible(info.paletteId()),
                                    value -> saveVisible(info.paletteId(), value))))));
        }
    }

    /** Returns whether the given palette should appear in the right sidebar strip. */
    boolean isVisible(final String paletteId) {
        final PluginConfigRegistry config = context.config();
        if (!configReady || config == null || paletteId == null || paletteId.isBlank()) {
            return DEFAULT_VISIBLE;
        }
        try {
            return config.readString(CONFIG_FILE, configKeyFor(paletteId))
                    .map(String::strip)
                    .map(PaletteFlyoutSettings::parseBoolean)
                    .orElse(DEFAULT_VISIBLE);
        } catch (RuntimeException failure) {
            return DEFAULT_VISIBLE;
        }
    }

    static String configKeyFor(final String paletteId) {
        return VISIBLE_KEY_PREFIX + PaletteIconCatalog.buttonIdFor(paletteId);
    }

    static String controlIdFor(final String paletteId) {
        final String raw = TOGGLE_ID_PREFIX + PaletteIconCatalog.buttonIdFor(paletteId);
        return raw.length() <= MAX_CONTROL_ID_LENGTH ? raw : raw.substring(0, MAX_CONTROL_ID_LENGTH);
    }

    private void saveVisible(final String paletteId, final Boolean value) {
        final boolean visible = value != null ? value : DEFAULT_VISIBLE;
        final PluginConfigRegistry config = context.config();
        if (configReady && config != null) {
            try {
                config.writeString(CONFIG_FILE, configKeyFor(paletteId), Boolean.toString(visible));
            } catch (PluginConfigException failure) {
                throw new IllegalStateException("Could not save sidebar panel visibility preference", failure);
            }
        }
        onVisibilityChanged.run();
    }

    private void registerScope(final Registration registration) {
        if (registration != null) {
            scopeRegistrations.add(registration);
        }
    }

    private void registerControl(final Registration registration) {
        if (registration != null) {
            controlRegistrations.add(registration);
        }
    }

    private void clearControls() {
        for (int index = controlRegistrations.size() - 1; index >= 0; index--) {
            try {
                controlRegistrations.get(index).close();
            } catch (RuntimeException ignored) {
                // Best-effort settings cleanup.
            }
        }
        controlRegistrations.clear();
    }

    private void closeScopes() {
        for (int index = scopeRegistrations.size() - 1; index >= 0; index--) {
            try {
                scopeRegistrations.get(index).close();
            } catch (RuntimeException ignored) {
                // Best-effort config scope cleanup.
            }
        }
        scopeRegistrations.clear();
    }

    private static boolean parseBoolean(final String raw) {
        if ("false".equalsIgnoreCase(raw)) {
            return false;
        }
        if ("true".equalsIgnoreCase(raw)) {
            return true;
        }
        return DEFAULT_VISIBLE;
    }
}
