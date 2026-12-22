package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.config.ConfigError;
import dev.turboism.sdk.config.ConfigErrorCode;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsAction;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsChangeValidator;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Builds the WebDAV endpoint controls the plugin contributes to the shared
 * Plugin Settings window: connection settings first, then the sync policy.
 *
 * <p>Each control binds one typed key of {@link WebDavConfigSchema}; the write
 * path is revision-chained and the runtime publishes a config-changed event, so
 * the plugin rebuilds its sync target without a dialog-owned save callback.
 * The stored password is never displayed: the control shows
 * {@link #PASSWORD_PLACEHOLDER} once a password is saved, and an empty or
 * placeholder value keeps it.</p>
 */
public final class WebDavSettingsContribution {

    public static final String TAB_ID = "webdav-backup";
    public static final String TEST_CONNECTION_CONTROL_ID = "webdav-backup.test-connection";

    /** Placeholder shown while a password is already stored. */
    static final String PASSWORD_PLACEHOLDER = "********";

    private static final String CONTROL_ID_PREFIX = "webdav-backup.";
    private static final int ORDER_STEP = 10;
    private static final int TEXT_COLUMNS_SHORT = 10;
    private static final int TEXT_COLUMNS_MEDIUM = 28;
    private static final int TEXT_COLUMNS_WIDE = 36;
    private static final long IO_TIMEOUT_MILLIS = 1_500L;
    private static final int MAX_URL_LENGTH = 512;
    private static final int MAX_USERNAME_LENGTH = 256;
    private static final int MAX_PASSWORD_LENGTH = 512;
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
        return build(localization, config, null);
    }

    /**
     * Builds the ordered settings contributions for {@code backup/webdav.cfg}, optionally including
     * an inline connection-test action inside the Connection section.
     *
     * @param localization the plugin catalog used for every label
     * @param config the runtime config registry the controls read and write
     * @param testConnectionAction optional inline action to probe the saved WebDAV endpoint
     * @return immutable ordered contributions for the WebDAV settings tab
     */
    public static List<SettingsContribution> build(
            final PluginLocalization localization,
            final PluginConfigRegistry config,
            final SettingsAction testConnectionAction) {
        Objects.requireNonNull(localization, "localization");
        Objects.requireNonNull(config, "config");
        final RevisionBridge bridge = new RevisionBridge(config);
        final String invalidTitle = localization.text(INVALID_TITLE_KEY);
        final SettingsTab tab = new SettingsTab(TAB_ID, localization.text("settings.tab.title"));
        final List<SettingsContribution> out = new ArrayList<>();
        int order = 0;

        out.add(section(
                tab,
                order += ORDER_STEP,
                "webdav-backup.section.connection",
                localization.text("settings.section.connection")));
        out.add(toggle(
                tab, order += ORDER_STEP, WebDavConfigSchema.ENABLED, localization.text("settings.enabled"), bridge));
        out.add(text(
                tab,
                order += ORDER_STEP,
                WebDavConfigSchema.URL,
                localization.text("settings.url"),
                TEXT_COLUMNS_WIDE,
                MAX_URL_LENGTH,
                bridge,
                urlValidator(invalidTitle, localization.text("settings.invalid.url"))));
        out.add(text(
                tab,
                order += ORDER_STEP,
                WebDavConfigSchema.USERNAME,
                localization.text("settings.username"),
                TEXT_COLUMNS_MEDIUM,
                MAX_USERNAME_LENGTH,
                bridge,
                SettingsChangeValidator.acceptAll()));
        out.add(password(tab, order += ORDER_STEP, localization, bridge));
        out.add(note(
                tab, order += ORDER_STEP, "webdav-backup.password-hint", localization.text("settings.password.hint")));
        out.add(text(
                tab,
                order += ORDER_STEP,
                WebDavConfigSchema.REMOTE_PATH,
                localization.text("settings.remote-path"),
                TEXT_COLUMNS_WIDE,
                bridge,
                WebDavConfig::normalizePath,
                remotePathValidator(invalidTitle, localization.text("settings.invalid.remote-path"))));
        out.add(toggle(
                tab,
                order += ORDER_STEP,
                WebDavConfigSchema.VERIFY_TLS,
                localization.text("settings.verify-tls"),
                bridge));
        out.add(note(
                tab,
                order += ORDER_STEP,
                "webdav-backup.verify-tls-hint",
                localization.text("settings.verify-tls.hint")));
        if (testConnectionAction != null) {
            out.add(new SettingsContribution(
                    TEST_CONNECTION_CONTROL_ID,
                    tab,
                    OptionalInt.of(order += ORDER_STEP),
                    new SettingsControl.Action(
                            TEST_CONNECTION_CONTROL_ID,
                            localization.text("settings.test-connection"),
                            testConnectionAction)));
        }

        out.add(section(
                tab, order += ORDER_STEP, "webdav-backup.section.sync", localization.text("settings.section.sync")));
        out.add(boundedIntText(
                tab,
                order += ORDER_STEP,
                WebDavConfigSchema.RETRY_MAX,
                0,
                10,
                localization.text("settings.retry-max"),
                invalidTitle,
                localization.text("settings.invalid.retry-max"),
                bridge));
        out.add(boundedIntText(
                tab,
                order += ORDER_STEP,
                WebDavConfigSchema.RETRY_BASE_DELAY_MS,
                0,
                60_000,
                localization.text("settings.retry-base-delay"),
                invalidTitle,
                localization.text("settings.invalid.retry-base-delay"),
                bridge));
        out.add(boundedIntText(
                tab,
                order += ORDER_STEP,
                WebDavConfigSchema.TIMEOUT_SECONDS,
                1,
                300,
                localization.text("settings.timeout"),
                invalidTitle,
                localization.text("settings.invalid.timeout"),
                bridge));
        out.add(remoteTriggerChoice(tab, order += ORDER_STEP, localization, bridge));
        out.add(note(
                tab, order += ORDER_STEP, "webdav-backup.storage-hint", localization.text("settings.storage.hint")));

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

    private static SettingsContribution section(
            final SettingsTab tab, final int order, final String id, final String title) {
        return new SettingsContribution(id, tab, OptionalInt.of(order), new SettingsControl.Note(id, title));
    }

    private static SettingsContribution note(
            final SettingsTab tab, final int order, final String id, final String text) {
        return new SettingsContribution(id, tab, OptionalInt.of(order), new SettingsControl.Note(id, text));
    }

    private static SettingsContribution toggle(
            final SettingsTab tab,
            final int order,
            final ConfigKey<Boolean> key,
            final String label,
            final RevisionBridge bridge) {
        final String id = controlId(key);
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Toggle(
                        id, label, new KeyBinding<>(key, bridge, Function.identity(), Boolean.TRUE::equals)));
    }

    private static SettingsContribution text(
            final SettingsTab tab,
            final int order,
            final ConfigKey<String> key,
            final String label,
            final int columns,
            final int maxLength,
            final RevisionBridge bridge,
            final SettingsChangeValidator<String> validator) {
        return text(
                tab,
                order,
                key,
                label,
                columns,
                bridge,
                value -> clampString(value == null ? "" : value.strip(), maxLength),
                validator);
    }

    private static SettingsContribution text(
            final SettingsTab tab,
            final int order,
            final ConfigKey<String> key,
            final String label,
            final int columns,
            final RevisionBridge bridge,
            final Function<? super String, ? extends String> parse,
            final SettingsChangeValidator<String> validator) {
        final String id = controlId(key);
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Text(
                        id,
                        label,
                        columns,
                        new KeyBinding<>(key, bridge, value -> value == null ? "" : value, parse),
                        validator));
    }

    private static String clampString(final String raw, final int maxLength) {
        return raw.length() > maxLength ? raw.substring(0, maxLength) : raw;
    }

    /**
     * The password control: it shows the stored password only as a placeholder and
     * writes a new value, so a reopened settings page never reveals the credential.
     */
    private static SettingsContribution password(
            final SettingsTab tab,
            final int order,
            final PluginLocalization localization,
            final RevisionBridge bridge) {
        final String id = controlId(WebDavConfigSchema.PASSWORD);
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Password(
                        id,
                        localization.text("settings.password"),
                        TEXT_COLUMNS_MEDIUM,
                        new PasswordBinding(bridge),
                        localization.text("settings.password.clear")));
    }

    private static SettingsContribution boundedIntText(
            final SettingsTab tab,
            final int order,
            final ConfigKey<Integer> key,
            final int min,
            final int max,
            final String label,
            final String errorTitle,
            final String errorMessage,
            final RevisionBridge bridge) {
        final String id = controlId(key);
        final SettingsChangeValidator<String> validator =
                (previous, proposed) -> parseBoundedIntOrNull(proposed, min, max) != null
                        ? SettingsChangeDecision.allow()
                        : SettingsChangeDecision.rejected(errorTitle, errorMessage);
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Text(
                        id,
                        label,
                        TEXT_COLUMNS_SHORT,
                        new KeyBinding<>(
                                key,
                                bridge,
                                value -> Integer.toString(value == null ? key.defaultValue() : value),
                                value -> {
                                    final Integer parsed = parseBoundedIntOrNull(value, min, max);
                                    return parsed != null ? parsed : key.defaultValue();
                                }),
                        validator));
    }

    private static SettingsContribution remoteTriggerChoice(
            final SettingsTab tab,
            final int order,
            final PluginLocalization localization,
            final RevisionBridge bridge) {
        final String id = controlId(WebDavConfigSchema.REMOTE_TRIGGER);
        final List<SettingsControl.Option> options = List.of(
                new SettingsControl.Option(
                        WebDavConfig.RemoteTrigger.SAVE_TRIGGERED.name(),
                        remoteTriggerLabel(localization, WebDavConfig.RemoteTrigger.SAVE_TRIGGERED)),
                new SettingsControl.Option(
                        WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC.name(),
                        remoteTriggerLabel(localization, WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC)));
        final String fallback = WebDavConfig.RemoteTrigger.SAVE_TRIGGERED.name();
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Choice(
                        id,
                        localization.text("settings.remote-trigger"),
                        options,
                        new KeyBinding<>(
                                WebDavConfigSchema.REMOTE_TRIGGER,
                                bridge,
                                value -> isKnownTrigger(value) ? value : fallback,
                                value -> isKnownTrigger(value) ? value : fallback)));
    }

    private static boolean isKnownTrigger(final String value) {
        if (value == null) {
            return false;
        }
        for (WebDavConfig.RemoteTrigger trigger : WebDavConfig.RemoteTrigger.values()) {
            if (trigger.name().equals(value)) {
                return true;
            }
        }
        return false;
    }

    private static SettingsChangeValidator<String> urlValidator(final String title, final String message) {
        return (previous, proposed) -> isSupportedUrl(proposed)
                ? SettingsChangeDecision.allow()
                : SettingsChangeDecision.rejected(title, message);
    }

    /** True when {@code raw} is an http(s) endpoint without embedded credentials. */
    static boolean isSupportedUrl(final String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            final URI uri = URI.create(raw.strip());
            final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
            return ("http".equals(scheme) || "https".equals(scheme)) && uri.getUserInfo() == null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static SettingsChangeValidator<String> remotePathValidator(final String title, final String message) {
        return (previous, proposed) -> isSupportedRemotePath(proposed)
                ? SettingsChangeDecision.allow()
                : SettingsChangeDecision.rejected(title, message);
    }

    /** True when {@code raw} stays inside the collection root once normalized. */
    static boolean isSupportedRemotePath(final String raw) {
        try {
            WebDavConfig.normalizePath(raw == null ? "" : raw);
            return true;
        } catch (IllegalArgumentException | NullPointerException rejected) {
            return false;
        }
    }

    private static Integer parseBoundedIntOrNull(final String raw, final int min, final int max) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            final int parsed = Integer.parseInt(raw.strip());
            return (parsed >= min && parsed <= max) ? parsed : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static String controlId(final ConfigKey<?> key) {
        return CONTROL_ID_PREFIX + key.name();
    }

    private static final class KeyBinding<T, U> implements SettingsBinding<U> {
        private final ConfigKey<T> key;
        private final RevisionBridge bridge;
        private final Function<? super T, ? extends U> display;
        private final Function<? super U, ? extends T> parse;
        private U initial;
        private boolean initialized;

        private KeyBinding(
                final ConfigKey<T> key,
                final RevisionBridge bridge,
                final Function<? super T, ? extends U> display,
                final Function<? super U, ? extends T> parse) {
            this.key = key;
            this.bridge = bridge;
            this.display = display;
            this.parse = parse;
        }

        @Override
        public synchronized U read() {
            initial = display.apply(bridge.read(key));
            initialized = true;
            return initial;
        }

        @Override
        public synchronized void write(final U value) {
            if (!initialized) {
                read();
            }
            if (Objects.equals(initial, value)) {
                return;
            }
            bridge.write(key, parse.apply(value));
            initial = value;
        }
    }

    /** Shows a placeholder instead of the stored password and keeps it when left unchanged. */
    private static final class PasswordBinding implements SettingsBinding<String> {
        private final RevisionBridge bridge;
        private String stored = "";
        private String initial = "";
        private boolean initialized;

        private PasswordBinding(final RevisionBridge bridge) {
            this.bridge = bridge;
        }

        @Override
        public synchronized String read() {
            stored = Objects.toString(bridge.read(WebDavConfigSchema.PASSWORD), "");
            initial = stored.isEmpty() ? "" : PASSWORD_PLACEHOLDER;
            initialized = true;
            return initial;
        }

        @Override
        public synchronized void write(final String value) {
            if (!initialized) {
                read();
            }
            if (value == null || PASSWORD_PLACEHOLDER.equals(value)) {
                return; // keep the stored credential when left untouched
            }
            final String next = value.isBlank() ? "" : clampString(value.strip(), MAX_PASSWORD_LENGTH);
            if (next.equals(stored)) {
                return;
            }
            bridge.write(WebDavConfigSchema.PASSWORD, next);
            stored = next;
            initial = stored.isEmpty() ? "" : PASSWORD_PLACEHOLDER;
        }
    }

    private static final class RevisionBridge {
        private final PluginConfigRegistry registry;
        private long revision;

        private RevisionBridge(final PluginConfigRegistry registry) {
            this.registry = registry;
        }

        synchronized <T> T read(final ConfigKey<T> key) {
            try {
                final ConfigReadResult<T> result =
                        registry.read(key).toCompletableFuture().get(IO_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
                if (result != null && result.value() != null) {
                    revision = result.value().revision();
                    return result.value().value() != null ? result.value().value() : key.defaultValue();
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (Exception ignored) {
                // Fall back to the schema default when the config read is unavailable.
            }
            return key.defaultValue();
        }

        synchronized <T> void write(final ConfigKey<T> key, final T value) {
            ConfigWriteResult result = writeOnce(key, value);
            if (result != null
                    && !result.written()
                    && result.error()
                            .map(ConfigError::code)
                            .filter(ConfigErrorCode.REVISION_CONFLICT::equals)
                            .isPresent()) {
                read(key);
                result = writeOnce(key, value);
            }
            if (result != null && result.written()) {
                revision = result.revision();
            }
        }

        private <T> ConfigWriteResult writeOnce(final ConfigKey<T> key, final T value) {
            try {
                return registry.write(key, value, revision)
                        .toCompletableFuture()
                        .get(IO_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return null;
            } catch (Exception ignored) {
                return null;
            }
        }
    }
}
