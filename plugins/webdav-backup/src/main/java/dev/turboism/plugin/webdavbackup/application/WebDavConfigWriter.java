package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.plugin.settingsbinding.ConfigRevisionBridge;
import dev.turboism.plugin.settingsbinding.SettingsContributionSupport;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.PluginConfigRegistry;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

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

    /** Max url length. */
    public static final int MAX_URL_LENGTH = 512;
    /** Max username length. */
    public static final int MAX_USERNAME_LENGTH = 256;
    /** Max password length. */
    public static final int MAX_PASSWORD_LENGTH = 512;

    /** Explicit intent for updating the stored password key. */
    public enum PasswordUpdate {
        /** Keep. */
        KEEP,
        /** Clear. */
        CLEAR,
        /** Replace. */
        REPLACE
    }

    private final ConfigRevisionBridge bridge;

    /**
     * Creates a new {@code WebDavConfigWriter} instance.
     *
     * @param registry the registry
     */
    public WebDavConfigWriter(final PluginConfigRegistry registry) {
        this.bridge = new ConfigRevisionBridge(Objects.requireNonNull(registry, "registry"));
    }

    /**
     * Reads a single typed key from the registry, falling back to its default.
     *
     * @param <T> the element or value type
     * @param key the key
     * @return the read
     */
    public synchronized <T> T read(final ConfigKey<T> key) {
        return bridge.read(key);
    }

    /**
     * Writes a single typed key with one automatic retry on revision conflict.
     *
     * @param <T> the element or value type
     * @param key the key
     * @param value the value
     * @return {@code true} if write succeeds
     */
    public synchronized <T> boolean write(final ConfigKey<T> key, final T value) {
        return bridge.write(key, value);
    }

    /**
     * Writes a single typed key asynchronously with one automatic retry on
     * {@link dev.turboism.sdk.config.ConfigErrorCode#REVISION_CONFLICT}. Never blocks the caller thread.
     *
     * @param <T> key value type
     * @param key config key to write
     * @param value new value to store
     * @return stage completing with {@code true} when the write succeeds
     */
    public <T> CompletionStage<Boolean> writeAsync(final ConfigKey<T> key, final T value) {
        return bridge.writeAsync(key, value);
    }

    /**
     * Reads the current snapshot of all WebDAV settings from the config registry.
     *
     * @return the read config
     */
    public synchronized WebDavConfig readConfig() {
        return buildConfig(
                read(WebDavConfigSchema.ENABLED),
                read(WebDavConfigSchema.URL),
                read(WebDavConfigSchema.USERNAME),
                read(WebDavConfigSchema.PASSWORD),
                read(WebDavConfigSchema.REMOTE_PATH),
                read(WebDavConfigSchema.VERIFY_TLS),
                read(WebDavConfigSchema.RETRY_MAX),
                read(WebDavConfigSchema.RETRY_BASE_DELAY_MS),
                read(WebDavConfigSchema.TIMEOUT_SECONDS),
                read(WebDavConfigSchema.REMOTE_TRIGGER));
    }

    /**
     * Reads the current snapshot of all WebDAV settings asynchronously by fanning out
     * all 10 key reads concurrently with {@link CompletableFuture#allOf(CompletableFuture[])}.
     * Individual read failures fall back to schema defaults. Never blocks the caller thread.
     *
     * @return stage completing with the validated WebDAV configuration snapshot
     */
    public CompletionStage<WebDavConfig> readConfigAsync() {
        final CompletableFuture<Boolean> enabledRead = bridge.readAsync(WebDavConfigSchema.ENABLED);
        final CompletableFuture<String> urlRead = bridge.readAsync(WebDavConfigSchema.URL);
        final CompletableFuture<String> usernameRead = bridge.readAsync(WebDavConfigSchema.USERNAME);
        final CompletableFuture<String> passwordRead = bridge.readAsync(WebDavConfigSchema.PASSWORD);
        final CompletableFuture<String> remotePathRead = bridge.readAsync(WebDavConfigSchema.REMOTE_PATH);
        final CompletableFuture<Boolean> verifyTlsRead = bridge.readAsync(WebDavConfigSchema.VERIFY_TLS);
        final CompletableFuture<Integer> retryMaxRead = bridge.readAsync(WebDavConfigSchema.RETRY_MAX);
        final CompletableFuture<Integer> retryBaseRead = bridge.readAsync(WebDavConfigSchema.RETRY_BASE_DELAY_MS);
        final CompletableFuture<Integer> timeoutRead = bridge.readAsync(WebDavConfigSchema.TIMEOUT_SECONDS);
        final CompletableFuture<String> remoteTriggerRead = bridge.readAsync(WebDavConfigSchema.REMOTE_TRIGGER);

        return CompletableFuture.allOf(
                        enabledRead,
                        urlRead,
                        usernameRead,
                        passwordRead,
                        remotePathRead,
                        verifyTlsRead,
                        retryMaxRead,
                        retryBaseRead,
                        timeoutRead,
                        remoteTriggerRead)
                .thenApply(ignored -> buildConfig(
                        enabledRead.join(),
                        urlRead.join(),
                        usernameRead.join(),
                        passwordRead.join(),
                        remotePathRead.join(),
                        verifyTlsRead.join(),
                        retryMaxRead.join(),
                        retryBaseRead.join(),
                        timeoutRead.join(),
                        remoteTriggerRead.join()));
    }

    /**
     * Saves the window's editable settings into {@link WebDavConfigSchema}.
     * Preserves {@link WebDavConfigSchema#PASSWORD} when {@code passwordUpdate} is {@link PasswordUpdate#KEEP},
     * writes {@code ""} when {@link PasswordUpdate#CLEAR}, and writes the new clamped password when
     * {@link PasswordUpdate#REPLACE}.
     *
     * @param enabled whether enabled is enabled
     * @param url the url
     * @param username the username
     * @param passwordUpdate the password update
     * @param newPassword the new password
     * @param remotePath the remote path
     * @param verifyTls whether verify tls is enabled
     * @param remoteTrigger the remote trigger
     * @param timeoutSeconds the timeout seconds
     * @return {@code true} if save window settings succeeds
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

    /**
     * Saves the window's editable settings into {@link WebDavConfigSchema} asynchronously by
     * chaining key writes with {@code thenCompose}, retrying once on
     * {@link dev.turboism.sdk.config.ConfigErrorCode#REVISION_CONFLICT}.
     * Preserves {@link WebDavConfigSchema#PASSWORD} when {@code passwordUpdate} is {@link PasswordUpdate#KEEP},
     * writes {@code ""} when {@link PasswordUpdate#CLEAR}, and writes the new clamped password when
     * {@link PasswordUpdate#REPLACE}. Never blocks the caller thread.
     *
     * @param enabled whether remote backup sync is enabled
     * @param url WebDAV endpoint URL
     * @param username WebDAV account username
     * @param passwordUpdate explicit password update mode
     * @param newPassword replacement password when {@code passwordUpdate} is {@link PasswordUpdate#REPLACE}
     * @param remotePath destination collection path on the WebDAV server
     * @param verifyTls whether TLS certificates must be verified
     * @param remoteTrigger trigger mode controlling when uploads run
     * @param timeoutSeconds network timeout in seconds
     * @return stage completing with {@code true} when every key write succeeds
     */
    public CompletionStage<Boolean> saveWindowSettingsAsync(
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
        final String clampedUrl = clampString(url == null ? "" : url.strip(), MAX_URL_LENGTH);
        final String clampedUsername = clampString(username == null ? "" : username.strip(), MAX_USERNAME_LENGTH);
        final String normalizedPath = WebDavConfig.normalizePath(remotePath == null ? "" : remotePath);

        CompletionStage<Boolean> chain = CompletableFuture.completedFuture(Boolean.TRUE);
        chain = chainWrite(chain, WebDavConfigSchema.ENABLED, enabled);
        chain = chainWrite(chain, WebDavConfigSchema.URL, clampedUrl);
        chain = chainWrite(chain, WebDavConfigSchema.USERNAME, clampedUsername);
        switch (passwordUpdate) {
            case KEEP -> {
                // Preserve stored credential untouched.
            }
            case CLEAR -> chain = chainWrite(chain, WebDavConfigSchema.PASSWORD, "");
            case REPLACE -> {
                final String sanitized = newPassword == null ? "" : clampString(newPassword, MAX_PASSWORD_LENGTH);
                chain = chainWrite(chain, WebDavConfigSchema.PASSWORD, sanitized);
            }
        }
        chain = chainWrite(chain, WebDavConfigSchema.REMOTE_PATH, normalizedPath);
        chain = chainWrite(chain, WebDavConfigSchema.VERIFY_TLS, verifyTls);
        chain = chainWrite(chain, WebDavConfigSchema.REMOTE_TRIGGER, remoteTrigger.name());
        chain = chainWrite(chain, WebDavConfigSchema.TIMEOUT_SECONDS, timeoutSeconds);
        return chain;
    }

    /**
     * True when {@code raw} is an http(s) endpoint with a non-blank host and no embedded credentials.
     *
     * @param raw the raw
     * @return {@code true} if is supported url
     */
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

    /**
     * True when {@code raw} stays inside the collection root once normalized.
     *
     * @param raw the raw
     * @return {@code true} if is supported remote path
     */
    public static boolean isSupportedRemotePath(final String raw) {
        try {
            WebDavConfig.normalizePath(raw == null ? "" : raw);
            return true;
        } catch (IllegalArgumentException | NullPointerException rejected) {
            return false;
        }
    }

    /**
     * Parses an integer within {@code [min, max]}, returning {@code null} when invalid.
     *
     * @param raw the raw
     * @param min the min
     * @param max the max
     * @return the parse bounded int or null
     */
    public static Integer parseBoundedIntOrNull(final String raw, final int min, final int max) {
        return SettingsContributionSupport.parseBoundedIntOrNull(raw, min, max);
    }

    /**
     * Truncates {@code raw} to at most {@code maxLength} characters.
     *
     * @param raw the raw
     * @param maxLength the max length
     * @return the clamp string
     */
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

    private static WebDavConfig buildConfig(
            final Boolean enabledValue,
            final String rawUrl,
            final String rawUsername,
            final String rawPassword,
            final String rawPathValue,
            final Boolean verifyTlsValue,
            final Integer rawRetryMax,
            final Integer rawRetryBaseDelayMs,
            final Integer rawTimeoutSeconds,
            final String rawTrigger) {
        final boolean enabled = Boolean.TRUE.equals(enabledValue);
        final URI url =
                isSupportedUrl(rawUrl) ? URI.create(rawUrl.strip()) : URI.create(WebDavConfigSchema.DEFAULT_URL);
        final String username = Objects.toString(rawUsername, "");
        final String password = Objects.toString(rawPassword, "");
        final String rawPath = Objects.toString(rawPathValue, WebDavConfigSchema.DEFAULT_REMOTE_PATH);
        final String remotePath = isSupportedRemotePath(rawPath)
                ? WebDavConfig.normalizePath(rawPath)
                : WebDavConfigSchema.DEFAULT_REMOTE_PATH;
        final boolean verifyTls = Boolean.TRUE.equals(verifyTlsValue);
        final int retryMax = clampInt(rawRetryMax, 0, 10, WebDavConfigSchema.DEFAULT_RETRY_MAX);
        final int retryBaseDelayMs =
                clampInt(rawRetryBaseDelayMs, 0, 60_000, (int) WebDavConfigSchema.DEFAULT_RETRY_BASE_DELAY_MS);
        final int timeoutSeconds = clampInt(rawTimeoutSeconds, 1, 300, WebDavConfigSchema.DEFAULT_TIMEOUT_SECONDS);
        final WebDavConfig.RemoteTrigger trigger = parseTrigger(rawTrigger);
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

    private <T> CompletionStage<Boolean> chainWrite(
            final CompletionStage<Boolean> previous, final ConfigKey<T> key, final T value) {
        return previous.thenCompose(ok ->
                writeAsync(key, value).thenApply(written -> Boolean.TRUE.equals(ok) && Boolean.TRUE.equals(written)));
    }
}
