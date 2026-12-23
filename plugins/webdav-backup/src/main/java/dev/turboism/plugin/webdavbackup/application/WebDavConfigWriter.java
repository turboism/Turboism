package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.plugin.settingsbinding.ConfigRevisionBridge;
import dev.turboism.plugin.settingsbinding.SettingsContributionSupport;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.PluginConfigRegistry;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;

/**
 * Revision-chained reader/writer for {@link WebDavConfigSchema} used by both
 * {@link WebDavSettingsContribution} and {@code WebDavBackupWindow}.
 *
 * <p>Password updates follow explicit semantics:
 * <ul>
 *   <li>{@link PasswordUpdate#KEEP} preserves the stored password untouched.</li>
 *   <li>{@link PasswordUpdate#CLEAR} writes an empty string to {@link WebDavConfigSchema#PASSWORD}.</li>
 *   <li>{@link PasswordUpdate#REPLACE} writes the new password (clamped to 512 characters).</li>
 * </ul>
 */
public final class WebDavConfigWriter {

    public static final int MAX_URL_LENGTH = 512;
    public static final int MAX_USERNAME_LENGTH = 256;
    public static final int MAX_PASSWORD_LENGTH = 512;

    /** Explicit intent for updating the stored password key. */
    public enum PasswordUpdate {
        KEEP,
        CLEAR,
        REPLACE
    }

    private final ConfigRevisionBridge bridge;

    public WebDavConfigWriter(final PluginConfigRegistry registry) {
        this.bridge = new ConfigRevisionBridge(Objects.requireNonNull(registry, "registry"));
    }

    /** Reads a single typed key from the registry, falling back to its default. */
    public synchronized <T> T read(final ConfigKey<T> key) {
        return bridge.read(key);
    }

    /** Writes a single typed key with one automatic retry on revision conflict. */
    public synchronized <T> boolean write(final ConfigKey<T> key, final T value) {
        return bridge.write(key, value);
    }

    /**
     * Reads the current snapshot of all WebDAV settings from the config registry.
     */
    public synchronized WebDavConfig readConfig() {
        final boolean enabled = Boolean.TRUE.equals(read(WebDavConfigSchema.ENABLED));
        final String rawUrl = read(WebDavConfigSchema.URL);
        final URI url =
                isSupportedUrl(rawUrl) ? URI.create(rawUrl.strip()) : URI.create(WebDavConfigSchema.DEFAULT_URL);
        final String username = Objects.toString(read(WebDavConfigSchema.USERNAME), "");
        final String password = Objects.toString(read(WebDavConfigSchema.PASSWORD), "");
        final String rawPath =
                Objects.toString(read(WebDavConfigSchema.REMOTE_PATH), WebDavConfigSchema.DEFAULT_REMOTE_PATH);
        final String remotePath = isSupportedRemotePath(rawPath)
                ? WebDavConfig.normalizePath(rawPath)
                : WebDavConfigSchema.DEFAULT_REMOTE_PATH;
        final boolean verifyTls = Boolean.TRUE.equals(read(WebDavConfigSchema.VERIFY_TLS));
        final int retryMax = clampInt(read(WebDavConfigSchema.RETRY_MAX), 0, 10, WebDavConfigSchema.DEFAULT_RETRY_MAX);
        final int retryBaseDelayMs = clampInt(read(WebDavConfigSchema.RETRY_BASE_DELAY_MS), 0, 60_000, (int)
                WebDavConfigSchema.DEFAULT_RETRY_BASE_DELAY_MS);
        final int timeoutSeconds =
                clampInt(read(WebDavConfigSchema.TIMEOUT_SECONDS), 1, 300, WebDavConfigSchema.DEFAULT_TIMEOUT_SECONDS);
        final WebDavConfig.RemoteTrigger trigger = parseTrigger(read(WebDavConfigSchema.REMOTE_TRIGGER));
        return new WebDavConfig(
                enabled,
                url,
                username,
                password,
                remotePath,
                verifyTls,
                retryMax,
                retryBaseDelayMs,
                timeoutSeconds,
                trigger);
    }

    /**
     * Saves the window's editable settings into {@link WebDavConfigSchema}.
     * Preserves {@link WebDavConfigSchema#PASSWORD} when {@code passwordUpdate} is {@link PasswordUpdate#KEEP},
     * writes {@code ""} when {@link PasswordUpdate#CLEAR}, and writes the new clamped password when
     * {@link PasswordUpdate#REPLACE}.
     */
    public synchronized boolean saveWindowSettings(
            final boolean enabled,
            final String url,
            final String username,
            final PasswordUpdate passwordUpdate,
            final String newPassword,
            final String remotePath,
            final boolean verifyTls,
            final WebDavConfig.RemoteTrigger remoteTrigger,
            final int timeoutSeconds) {
        Objects.requireNonNull(passwordUpdate, "passwordUpdate");
        Objects.requireNonNull(remoteTrigger, "remoteTrigger");
        boolean ok = true;
        ok &= write(WebDavConfigSchema.ENABLED, enabled);
        ok &= write(WebDavConfigSchema.URL, clampString(url == null ? "" : url.strip(), MAX_URL_LENGTH));
        ok &= write(
                WebDavConfigSchema.USERNAME,
                clampString(username == null ? "" : username.strip(), MAX_USERNAME_LENGTH));
        switch (passwordUpdate) {
            case KEEP -> {
                // Preserve stored credential untouched.
            }
            case CLEAR -> ok &= write(WebDavConfigSchema.PASSWORD, "");
            case REPLACE -> {
                final String sanitized = newPassword == null ? "" : clampString(newPassword, MAX_PASSWORD_LENGTH);
                ok &= write(WebDavConfigSchema.PASSWORD, sanitized);
            }
        }
        ok &= write(WebDavConfigSchema.REMOTE_PATH, WebDavConfig.normalizePath(remotePath == null ? "" : remotePath));
        ok &= write(WebDavConfigSchema.VERIFY_TLS, verifyTls);
        ok &= write(WebDavConfigSchema.REMOTE_TRIGGER, remoteTrigger.name());
        ok &= write(WebDavConfigSchema.TIMEOUT_SECONDS, timeoutSeconds);
        return ok;
    }

    /** True when {@code raw} is an http(s) endpoint with a non-blank host and no embedded credentials. */
    public static boolean isSupportedUrl(final String raw) {
        return isSupportedUrl(raw, true);
    }

    /**
     * True when {@code raw} is an http(s) endpoint without embedded credentials, optionally
     * requiring a non-blank host.
     */
    static boolean isSupportedUrl(final String raw, final boolean requireHost) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            final URI uri = URI.create(raw.strip());
            final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            final boolean supportedScheme = "http".equals(scheme) || "https".equals(scheme);
            final boolean validHost =
                    !requireHost || (uri.getHost() != null && !uri.getHost().isBlank());
            return supportedScheme && validHost && uri.getUserInfo() == null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /** True when {@code raw} stays inside the collection root once normalized. */
    public static boolean isSupportedRemotePath(final String raw) {
        try {
            WebDavConfig.normalizePath(raw == null ? "" : raw);
            return true;
        } catch (IllegalArgumentException | NullPointerException rejected) {
            return false;
        }
    }

    /** Parses an integer within {@code [min, max]}, returning {@code null} when invalid. */
    public static Integer parseBoundedIntOrNull(final String raw, final int min, final int max) {
        return SettingsContributionSupport.parseBoundedIntOrNull(raw, min, max);
    }

    /** Truncates {@code raw} to at most {@code maxLength} characters. */
    public static String clampString(final String raw, final int maxLength) {
        return SettingsContributionSupport.clampString(raw, maxLength);
    }

    private static int clampInt(final Integer value, final int min, final int max, final int fallback) {
        if (value == null || value < min || value > max) {
            return fallback;
        }
        return value;
    }

    private static WebDavConfig.RemoteTrigger parseTrigger(final String value) {
        if (value == null || value.isBlank()) {
            return WebDavConfig.RemoteTrigger.SAVE_TRIGGERED;
        }
        try {
            return WebDavConfig.RemoteTrigger.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return WebDavConfig.RemoteTrigger.SAVE_TRIGGERED;
        }
    }
}
