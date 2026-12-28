package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.plugin.settingsbinding.ConfigRevisionBridge;
import dev.turboism.plugin.settingsbinding.SettingsContributionSupport;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsChangeValidator;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds the WebDAV endpoint controls the plugin contributes to the shared
 * Plugin Settings window: connection settings first, then the sync policy.
 *
 * <p>Each control binds one typed key of {@link WebDavConfigSchema}; the write
 * path is revision-chained and the runtime publishes a config-changed event, so
 * the plugin rebuilds its sync target without a dialog-owned save callback.
 * Passwords are never rendered or typed in plaintext here; a note directs users
 * to the dedicated WebDAV Backup window for masked credential entry.</p>
 */
public final class WebDavSettingsContribution {

    /** Tab id. */
    public static final String TAB_ID = "webdav-backup";

    private static final String CONTROL_ID_PREFIX = "webdav-backup.";
    private static final int ORDER_STEP = 10;
    private static final int TEXT_COLUMNS_MEDIUM = 28;
    private static final int TEXT_COLUMNS_WIDE = 36;
    private static final String INVALID_TITLE_KEY = "settings.invalid.title";

    private WebDavSettingsContribution() {}

    /**
     * Builds the ordered settings contributions for {@code backup/webdav.cfg}.
     *
     * @param localization the plugin catalog used for every label
     * @param config the runtime config registry the controls read and write
     * @return immutable ordered contributions for the WebDAV settings tab
     */
    public static List<SettingsContribution> build(
            final PluginLocalization localization, final PluginConfigRegistry config) {
        Objects.requireNonNull(localization, "localization");
        Objects.requireNonNull(config, "config");
        final ConfigRevisionBridge bridge = new ConfigRevisionBridge(config);
        final String invalidTitle = localization.text(INVALID_TITLE_KEY);
        final SettingsTab tab = new SettingsTab(TAB_ID, localization.text("settings.tab.title"));
        final SettingsContributionSupport controls = new SettingsContributionSupport(tab, CONTROL_ID_PREFIX, bridge);
        final List<SettingsContribution> out = new ArrayList<>();
        int order = 0;

        out.add(controls.section(
                order += ORDER_STEP,
                "webdav-backup.section.connection",
                localization.text("settings.section.connection")));
        out.add(controls.toggle(
                order += ORDER_STEP, WebDavConfigSchema.ENABLED, localization.text("settings.enabled")));
        out.add(controls.text(
                order += ORDER_STEP,
                WebDavConfigSchema.URL,
                localization.text("settings.url"),
                TEXT_COLUMNS_WIDE,
                value -> WebDavConfigWriter.clampString(
                        value == null ? "" : value.strip(), WebDavConfigWriter.MAX_URL_LENGTH),
                urlValidator(invalidTitle, localization.text("settings.invalid.url"))));
        out.add(controls.text(
                order += ORDER_STEP,
                WebDavConfigSchema.USERNAME,
                localization.text("settings.username"),
                TEXT_COLUMNS_MEDIUM,
                value -> WebDavConfigWriter.clampString(
                        value == null ? "" : value.strip(), WebDavConfigWriter.MAX_USERNAME_LENGTH),
                SettingsChangeValidator.acceptAll()));
        out.add(controls.note(
                order += ORDER_STEP, "webdav-backup.password-hint", localization.text("settings.password.hint")));
        out.add(controls.text(
                order += ORDER_STEP,
                WebDavConfigSchema.REMOTE_PATH,
                localization.text("settings.remote-path"),
                TEXT_COLUMNS_WIDE,
                WebDavConfig::normalizePath,
                remotePathValidator(invalidTitle, localization.text("settings.invalid.remote-path"))));
        out.add(controls.toggle(
                order += ORDER_STEP, WebDavConfigSchema.VERIFY_TLS, localization.text("settings.verify-tls")));
        out.add(controls.note(
                order += ORDER_STEP, "webdav-backup.verify-tls-hint", localization.text("settings.verify-tls.hint")));

        out.add(controls.section(
                order += ORDER_STEP, "webdav-backup.section.sync", localization.text("settings.section.sync")));
        out.add(controls.boundedIntText(
                order += ORDER_STEP,
                WebDavConfigSchema.RETRY_MAX,
                0,
                10,
                localization.text("settings.retry-max"),
                invalidTitle,
                localization.text("settings.invalid.retry-max")));
        out.add(controls.boundedIntText(
                order += ORDER_STEP,
                WebDavConfigSchema.RETRY_BASE_DELAY_MS,
                0,
                60_000,
                localization.text("settings.retry-base-delay"),
                invalidTitle,
                localization.text("settings.invalid.retry-base-delay")));
        out.add(controls.boundedIntText(
                order += ORDER_STEP,
                WebDavConfigSchema.TIMEOUT_SECONDS,
                1,
                300,
                localization.text("settings.timeout"),
                invalidTitle,
                localization.text("settings.invalid.timeout")));
        out.add(controls.choice(
                order += ORDER_STEP,
                WebDavConfigSchema.REMOTE_TRIGGER,
                localization.text("settings.remote-trigger"),
                List.of(
                        new SettingsControl.Option(
                                WebDavConfig.RemoteTrigger.SAVE_TRIGGERED.name(),
                                remoteTriggerLabel(localization, WebDavConfig.RemoteTrigger.SAVE_TRIGGERED)),
                        new SettingsControl.Option(
                                WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC.name(),
                                remoteTriggerLabel(localization, WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC)))));
        out.add(controls.note(
                order += ORDER_STEP, "webdav-backup.storage-hint", localization.text("settings.storage.hint")));

        return List.copyOf(out);
    }

    /** Localized selector label for one trigger mode; falls back to the enum name. */
    static String remoteTriggerLabel(final PluginLocalization localization, final WebDavConfig.RemoteTrigger trigger) {
        final String key =
                switch (trigger) {
                    case SAVE_TRIGGERED -> "settings.remote-trigger.save-triggered";
                    case AUTO_BACKUP_SYNC -> "settings.remote-trigger.auto-backup-sync";
                };
        return localization == null ? trigger.name() : localization.text(key, trigger.name());
    }

    private static SettingsChangeValidator<String> urlValidator(final String title, final String message) {
        return (previous, proposed) -> isSupportedUrl(proposed)
                ? SettingsChangeDecision.allow()
                : SettingsChangeDecision.rejected(title, message);
    }

    /** True when {@code raw} is an http(s) endpoint without embedded credentials. */
    static boolean isSupportedUrl(final String raw) {
        return WebDavConfigWriter.isSupportedUrl(raw, false);
    }

    private static SettingsChangeValidator<String> remotePathValidator(final String title, final String message) {
        return (previous, proposed) -> isSupportedRemotePath(proposed)
                ? SettingsChangeDecision.allow()
                : SettingsChangeDecision.rejected(title, message);
    }

    /** True when {@code raw} stays inside the collection root once normalized. */
    static boolean isSupportedRemotePath(final String raw) {
        return WebDavConfigWriter.isSupportedRemotePath(raw);
    }
}
