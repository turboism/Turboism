package dev.turboism.plugin.externalpsdedit.ui;

import dev.turboism.plugin.settingsbinding.SettingsContributionSupport;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.FileChooserRequest;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.util.List;

/** Plugin-owned editor preference; document paths remain owned by the runtime PSD handle. */
public final class ExternalPsdEditSettings {
    /** Configuration file name storing external PSD editor preferences. */
    public static final String CONFIG = "external-editor.properties";
    /** Property key storing the configured external editor executable path. */
    public static final String APPLICATION = "applicationPath";
    /** Machine-local executable path keys are explicitly non-portable across workstations. */
    public static final java.util.Set<String> NON_PORTABLE_KEYS = java.util.Set.of(APPLICATION, "application");

    private final PluginContext context;

    /**
     * Creates the settings controller for the external PSD edit plugin.
     *
     * @param context plugin context providing config and UI host services
     */
    public ExternalPsdEditSettings(final PluginContext context) {
        this.context = context;
    }

    /**
     * Registers config read/write scopes and contributes the external editor settings UI tab.
     *
     * @param localization plugin localization bundle
     */
    public void enable(final PluginLocalization localization) {
        context.disposableScope().register(context.config().readScope(CONFIG));
        context.disposableScope().register(context.config().writeScope(CONFIG));
        final UiHostCapabilityService ui = context.services().require(UiHostCapabilityService.class);
        final SettingsTab tab =
                new SettingsTab("external-psd-edit", localization.text("external-psd-edit.settings.title"));
        final SettingsContributionSupport support = new SettingsContributionSupport(tab, "external-psd-edit.");
        context.disposableScope()
                .register(ui.contributeSettings(support.filePath(
                        "external-psd-edit.application",
                        localization.text("external-psd-edit.settings.application"),
                        36,
                        SettingsBinding.of(this::applicationPath, this::saveApplicationPath, ""),
                        localization.text("external-psd-edit.settings.browse"),
                        () -> ui.requestFile(new FileChooserRequest(
                                "external-psd-edit.application",
                                localization.text("external-psd-edit.settings.choose"),
                                List.of("exe"))))));
        context.disposableScope()
                .register(ui.contributeSettings(support.note(
                        "external-psd-edit.application-note", localization.text("external-psd-edit.settings.note"))));
    }

    /**
     * Returns the configured external editor application path, or an empty string if unset.
     *
     * @return stripped application path
     */
    public String applicationPath() {
        return context.config().readString(CONFIG, APPLICATION).orElse("").strip();
    }

    private void saveApplicationPath(final String value) {
        try {
            context.config().writeString(CONFIG, APPLICATION, value.strip());
        } catch (PluginConfigException failure) {
            throw new IllegalStateException("Could not save the external PSD editor", failure);
        }
    }
}
