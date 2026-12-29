package dev.turboism.shell.service;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.runtime.RuntimeSettings;
import java.util.Locale;

/** Settings update and fallback localization helpers for {@code CoreShell}. */
public final class CoreShellSupport {

    private static final String NEW_USER_GUIDE_LABEL_KEY = "settings.new-user-guide";

    private CoreShellSupport() {}

    /**
     * Applies one UI settings-action value to the given {@link RuntimeSettings} snapshot.
     *
     * @param settings current settings snapshot
     * @param action action context carrying the UI event value
     * @param field settings field identifier
     * @return updated settings snapshot
     */
    public static RuntimeSettings applySettingsFieldUpdate(
            final RuntimeSettings settings, final ActionRegistry.ActionContext action, final String field) {
        final UiActionEvent.Value value = action.uiEvent()
                .orElseThrow(() -> new IllegalArgumentException("settings action requires a UI event"))
                .value();
        return switch (field) {
            case "safe-mode" ->
                new RuntimeSettings(
                        ((UiActionEvent.ToggleValue) value).value(),
                        settings.logLevel(),
                        settings.maxLogStorageMiB(),
                        settings.skipStartupUpdateCheck(),
                        settings.skipStartupSplash(),
                        settings.skipStartupInformation(),
                        settings.separateExportSaveDirectory(),
                        settings.locale(),
                        settings.useTextIcon());
            case "log-level" ->
                new RuntimeSettings(
                        settings.safeMode(),
                        ((UiActionEvent.SelectionValue) value).value(),
                        settings.maxLogStorageMiB(),
                        settings.skipStartupUpdateCheck(),
                        settings.skipStartupSplash(),
                        settings.skipStartupInformation(),
                        settings.separateExportSaveDirectory(),
                        settings.locale(),
                        settings.useTextIcon());
            case "skip-update" ->
                new RuntimeSettings(
                        settings.safeMode(),
                        settings.logLevel(),
                        settings.maxLogStorageMiB(),
                        ((UiActionEvent.ToggleValue) value).value(),
                        settings.skipStartupSplash(),
                        settings.skipStartupInformation(),
                        settings.separateExportSaveDirectory(),
                        settings.locale(),
                        settings.useTextIcon());
            case "skip-splash" ->
                new RuntimeSettings(
                        settings.safeMode(),
                        settings.logLevel(),
                        settings.maxLogStorageMiB(),
                        settings.skipStartupUpdateCheck(),
                        ((UiActionEvent.ToggleValue) value).value(),
                        settings.skipStartupInformation(),
                        settings.separateExportSaveDirectory(),
                        settings.locale(),
                        settings.useTextIcon());
            case "skip-information" ->
                new RuntimeSettings(
                        settings.safeMode(),
                        settings.logLevel(),
                        settings.maxLogStorageMiB(),
                        settings.skipStartupUpdateCheck(),
                        settings.skipStartupSplash(),
                        ((UiActionEvent.ToggleValue) value).value(),
                        settings.separateExportSaveDirectory(),
                        settings.locale(),
                        settings.useTextIcon());
            case "separate-export-save-directory" ->
                new RuntimeSettings(
                        settings.safeMode(),
                        settings.logLevel(),
                        settings.maxLogStorageMiB(),
                        settings.skipStartupUpdateCheck(),
                        settings.skipStartupSplash(),
                        settings.skipStartupInformation(),
                        ((UiActionEvent.ToggleValue) value).value(),
                        settings.locale(),
                        settings.useTextIcon());
            case "use-text-icon" ->
                new RuntimeSettings(
                        settings.safeMode(),
                        settings.logLevel(),
                        settings.maxLogStorageMiB(),
                        settings.skipStartupUpdateCheck(),
                        settings.skipStartupSplash(),
                        settings.skipStartupInformation(),
                        settings.separateExportSaveDirectory(),
                        settings.locale(),
                        ((UiActionEvent.ToggleValue) value).value());
            default -> throw new IllegalArgumentException("unknown settings field: " + field);
        };
    }

    /**
     * Returns the context's localization service when available, or a built-in English fallback.
     *
     * @param context plugin context supplying localization
     * @return available localization service or English fallback
     */
    public static PluginLocalization localization(final PluginContext context) {
        final PluginLocalization service = context.localization();
        if (service.isAvailable()) {
            return service;
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return switch (key) {
                    case "common.turboism" -> "Turboism";
                    case "main-toolbar.menu-root.label" -> "Turboism";
                    case "main-toolbar.home.action" -> "Open Turboism";
                    case "main-toolbar.settings-menu.label" -> "Settings";
                    case "main-toolbar.plugins-menu.label" -> "Plugin Management";
                    case "context-menu.panel-tab.float" -> "Float";
                    case "main-toolbar.logs-menu.label" -> "Logs";
                    case "main-toolbar.keybindings-menu.label" -> "Keybindings";
                    case "main-toolbar.about-menu.label" -> "About";
                    case NEW_USER_GUIDE_LABEL_KEY -> "New User Guide";
                    case "settings.save" -> "Save";
                    case "settings.use-text-icon" -> "Use text icon";
                    case "plugins.operation-failed" -> "Plugin operation failed safely.";
                    default -> key;
                };
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return switch (key) {
                    case "plugins.enable" -> "Enable " + arguments[0];
                    case "plugins.disable" -> "Disable " + arguments[0];
                    case "plugins.uninstall" -> "Uninstall " + arguments[0];
                    default -> text(key);
                };
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
    }
}
