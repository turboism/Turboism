package dev.turboism.plugin.mainviewimelock;

import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;

/** Persists IME lock preferences and registers controls in the Plugin Settings window. */
final class MainViewImeLockSettings {

    static final String CONFIG_FILE = "main-view-ime-lock.properties";
    static final String ENABLED_KEY = "enabled";
    static final String SCOPE_KEY = "scope";
    static final boolean DEFAULT_ENABLED = true;

    private static final String SETTINGS_TAB_ID = "main-view-ime-lock";
    private static final String ENABLED_CONTROL_ID = "main-view-ime-lock.enabled";
    private static final String SCOPE_CONTROL_ID = "main-view-ime-lock.scope";
    private static final String NOTE_CONTROL_ID = "main-view-ime-lock.note";

    private static final String KEY_SETTINGS_TITLE = "settings.title";
    private static final String KEY_SETTINGS_ENABLED = "settings.enabled";
    private static final String KEY_SETTINGS_SCOPE = "settings.scope";
    private static final String KEY_SCOPE_CANVAS_ONLY = "settings.scope.canvasOnly";
    private static final String KEY_SCOPE_MAIN_WINDOW = "settings.scope.mainWindow";
    private static final String KEY_SCOPE_ALL_CUBISM = "settings.scope.allCubismWindows";
    private static final String KEY_SETTINGS_NOTE = "settings.note";

    private final PluginContext context;
    private final BiConsumer<Boolean, MainViewImePolicy.Scope> onPolicyChanged;

    MainViewImeLockSettings(
            final PluginContext context, final BiConsumer<Boolean, MainViewImePolicy.Scope> onPolicyChanged) {
        this.context = Objects.requireNonNull(context, "context");
        this.onPolicyChanged = Objects.requireNonNull(onPolicyChanged, "onPolicyChanged");
    }

    /** Registers config scopes and Plugin Settings controls within the plugin disposal scope. */
    void enable(final PluginLocalization localization) {
        context.disposableScope().register(context.config().readScope(CONFIG_FILE));
        context.disposableScope().register(context.config().writeScope(CONFIG_FILE));
        final UiHostCapabilityService ui = context.services().require(UiHostCapabilityService.class);
        final SettingsTab tab = new SettingsTab(SETTINGS_TAB_ID, localization.text(KEY_SETTINGS_TITLE));
        context.disposableScope()
                .register(ui.contributeSettings(new SettingsContribution(
                        ENABLED_CONTROL_ID,
                        tab,
                        new SettingsControl.Toggle(
                                ENABLED_CONTROL_ID,
                                localization.text(KEY_SETTINGS_ENABLED),
                                SettingsBinding.of(this::isEnabled, this::saveEnabled)))));
        context.disposableScope()
                .register(ui.contributeSettings(new SettingsContribution(
                        SCOPE_CONTROL_ID,
                        tab,
                        new SettingsControl.Choice(
                                SCOPE_CONTROL_ID,
                                localization.text(KEY_SETTINGS_SCOPE),
                                scopeOptions(localization),
                                SettingsBinding.of(this::scopeConfigValue, this::saveScope)))));
        context.disposableScope()
                .register(ui.contributeSettings(new SettingsContribution(
                        NOTE_CONTROL_ID,
                        tab,
                        new SettingsControl.Note(NOTE_CONTROL_ID, localization.text(KEY_SETTINGS_NOTE)))));
    }

    /** Reads the persisted toggle state, defaulting to enabled when absent or malformed. */
    boolean isEnabled() {
        return context.config()
                .readString(CONFIG_FILE, ENABLED_KEY)
                .map(String::strip)
                .map(MainViewImeLockSettings::parseBoolean)
                .orElse(DEFAULT_ENABLED);
    }

    /** Reads the persisted scope policy, defaulting to main-window non-text mode. */
    MainViewImePolicy.Scope scope() {
        return context.config()
                .readString(CONFIG_FILE, SCOPE_KEY)
                .map(MainViewImePolicy.Scope::fromConfigValue)
                .orElse(MainViewImePolicy.Scope.MAIN_WINDOW_NON_TEXT);
    }

    private String scopeConfigValue() {
        return scope().configValue();
    }

    private void saveEnabled(final Boolean value) {
        final boolean enabled = value != null ? value : DEFAULT_ENABLED;
        try {
            context.config().writeString(CONFIG_FILE, ENABLED_KEY, Boolean.toString(enabled));
        } catch (PluginConfigException failure) {
            throw new IllegalStateException("Could not save main-view IME lock preference", failure);
        }
        onPolicyChanged.accept(enabled, scope());
    }

    private void saveScope(final String rawScope) {
        final MainViewImePolicy.Scope scope = MainViewImePolicy.Scope.fromConfigValue(rawScope);
        try {
            context.config().writeString(CONFIG_FILE, SCOPE_KEY, scope.configValue());
        } catch (PluginConfigException failure) {
            throw new IllegalStateException("Could not save main-view IME lock scope", failure);
        }
        onPolicyChanged.accept(isEnabled(), scope);
    }

    private static List<SettingsControl.Option> scopeOptions(final PluginLocalization localization) {
        return List.of(
                new SettingsControl.Option(
                        MainViewImePolicy.Scope.MAIN_WINDOW_NON_TEXT.configValue(),
                        localization.text(KEY_SCOPE_MAIN_WINDOW)),
                new SettingsControl.Option(
                        MainViewImePolicy.Scope.CANVAS_ONLY.configValue(), localization.text(KEY_SCOPE_CANVAS_ONLY)),
                new SettingsControl.Option(
                        MainViewImePolicy.Scope.ALL_CUBISM_WINDOWS.configValue(),
                        localization.text(KEY_SCOPE_ALL_CUBISM)));
    }

    private static boolean parseBoolean(final String raw) {
        if ("false".equalsIgnoreCase(raw)) {
            return false;
        }
        if ("true".equalsIgnoreCase(raw)) {
            return true;
        }
        return DEFAULT_ENABLED;
    }
}
