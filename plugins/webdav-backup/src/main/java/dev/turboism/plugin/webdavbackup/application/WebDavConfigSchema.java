package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.config.ConfigCodecs;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigSchema;
import java.util.List;

/**
 * Typed keys and schema of {@code backup/webdav.cfg}. The read-only
 * {@link WebDavSettingsBinding} and the Plugin Settings contribution both
 * address this one schema, so the plugin never keeps a second copy of the
 * persisted key names or defaults.
 */
public final class WebDavConfigSchema {

    /** Config id. */
    public static final String CONFIG_ID = "backup.webdav";
    /** Config path. */
    public static final String CONFIG_PATH = "backup/webdav.cfg";
    /** Default url. */
    public static final String DEFAULT_URL = "http://localhost:8080";
    /** Default remote path. */
    public static final String DEFAULT_REMOTE_PATH = "/turboism-backup";
    /** Default retry max. */
    public static final int DEFAULT_RETRY_MAX = 3;
    /** Default retry base delay ms. */
    public static final long DEFAULT_RETRY_BASE_DELAY_MS = 500L;
    /** Default timeout seconds. */
    public static final int DEFAULT_TIMEOUT_SECONDS = 30;

    /** Enabled. */
    public static final ConfigKey<Boolean> ENABLED =
            new ConfigKey<>(CONFIG_ID, "enabled", false, ConfigCodecs.booleanValue(), false);
    /** Url. */
    public static final ConfigKey<String> URL =
            new ConfigKey<>(CONFIG_ID, "url", DEFAULT_URL, ConfigCodecs.stringValue(512), false);
    /** Username. */
    public static final ConfigKey<String> USERNAME =
            new ConfigKey<>(CONFIG_ID, "username", "", ConfigCodecs.stringValue(256), false);
    // Stored as plaintext inside backup/webdav.cfg: the config store offers no
    // stronger credential primitive, so owner-only file permissions (POSIX/ACL)
    // are the protection boundary. The README and the settings hint carry the
    // same trade-off note; the value is never logged.
    /** Password. */
    public static final ConfigKey<String> PASSWORD =
            new ConfigKey<>(CONFIG_ID, "password", "", ConfigCodecs.stringValue(512), false);
    /** Remote path. */
    public static final ConfigKey<String> REMOTE_PATH =
            new ConfigKey<>(CONFIG_ID, "remote.path", DEFAULT_REMOTE_PATH, ConfigCodecs.stringValue(512), false);
    /** Verify tls. */
    public static final ConfigKey<Boolean> VERIFY_TLS =
            new ConfigKey<>(CONFIG_ID, "verify.tls", true, ConfigCodecs.booleanValue(), false);
    /** Retry max. */
    public static final ConfigKey<Integer> RETRY_MAX =
            new ConfigKey<>(CONFIG_ID, "retry.max", DEFAULT_RETRY_MAX, ConfigCodecs.boundedInt(0, 10), true);
    /** Retry base delay ms. */
    public static final ConfigKey<Integer> RETRY_BASE_DELAY_MS = new ConfigKey<>(
            CONFIG_ID,
            "retry.base-delay-ms",
            (int) DEFAULT_RETRY_BASE_DELAY_MS,
            ConfigCodecs.boundedInt(0, 60_000),
            true);
    /** Timeout seconds. */
    public static final ConfigKey<Integer> TIMEOUT_SECONDS = new ConfigKey<>(
            CONFIG_ID, "timeout.seconds", DEFAULT_TIMEOUT_SECONDS, ConfigCodecs.boundedInt(1, 300), true);
    /** Remote trigger. */
    public static final ConfigKey<String> REMOTE_TRIGGER = new ConfigKey<>(
            CONFIG_ID,
            "remote.trigger",
            WebDavConfig.RemoteTrigger.SAVE_TRIGGERED.name(),
            ConfigCodecs.stringValue(32),
            true);

    /** Schema. */
    public static final ConfigSchema SCHEMA = new ConfigSchema(
            CONFIG_ID,
            CONFIG_PATH,
            1,
            List.of(
                    ENABLED,
                    URL,
                    USERNAME,
                    PASSWORD,
                    REMOTE_PATH,
                    VERIFY_TLS,
                    RETRY_MAX,
                    RETRY_BASE_DELAY_MS,
                    TIMEOUT_SECONDS,
                    REMOTE_TRIGGER));

    private WebDavConfigSchema() {}
}
