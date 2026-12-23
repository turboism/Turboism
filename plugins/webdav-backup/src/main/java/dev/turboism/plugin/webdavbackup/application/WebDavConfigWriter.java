package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.config.ConfigError;
import dev.turboism.sdk.config.ConfigErrorCode;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.sdk.config.PluginConfigRegistry;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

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
    private static final long IO_TIMEOUT_MILLIS = 1_500L;

    /** Explicit intent for updating the stored password key. */
    public enum PasswordUpdate {
        KEEP,
        CLEAR,
        REPLACE
    }

    private final PluginConfigRegistry registry;
    private final AtomicLong revision = new AtomicLong();

    public WebDavConfigWriter(final PluginConfigRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /** Reads a single typed key from the registry, falling back to its default. */
    public synchronized <T> T read(final ConfigKey<T> key) {
        try {
            final ConfigReadResult<T> result =
                    registry.read(key).toCompletableFuture().get(IO_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
            if (result != null && result.value() != null) {
                revision.set(result.value().revision());
                return result.value().value() != null ? result.value().value() : key.defaultValue();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Fall back to schema default when config read is unavailable.
        }
        return key.defaultValue();
    }

    /** Writes a single typed key with one automatic retry on revision conflict. */
    public synchronized <T> boolean write(final ConfigKey<T> key, final T value) {
        ConfigWriteResult result = writeOnce(key, value);
        if (isRevisionConflict(result)) {
            read(key);
            result = writeOnce(key, value);
        }
        if (result != null && result.written()) {
            revision.set(result.revision());
            return true;
        }
        return false;
    }

    /**
     * Writes a single typed key asynchronously with one automatic retry on
     * {@link ConfigErrorCode#REVISION_CONFLICT}. Never blocks the caller thread.
     *
     * @param <T> key value type
     * @param key config key to write
     * @param value new value to store
     * @return stage completing with {@code true} when the write succeeds
     */
    public <T> CompletionStage<Boolean> writeAsync(final ConfigKey<T> key, final T value) {
        Objects.requireNonNull(key, "key");
        return writeOnceAsync(key, value)
                .thenCompose(result -> {
                    if (isRevisionConflict(result)) {
                        return refreshRevisionAsync(key).thenCompose(ignored -> writeOnceAsync(key, value));
                    }
                    return CompletableFuture.completedFuture(result);
                })
                .thenApply(result -> {
                    if (result != null && result.written()) {
                        revision.set(result.revision());
                        return true;
                    }
                    return false;
                });
    }

    /**
     * Reads the current snapshot of all WebDAV settings from the config registry.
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
        final CompletableFuture<Boolean> enabledRead = readValueAsync(WebDavConfigSchema.ENABLED);
        final CompletableFuture<String> urlRead = readValueAsync(WebDavConfigSchema.URL);
        final CompletableFuture<String> usernameRead = readValueAsync(WebDavConfigSchema.USERNAME);
        final CompletableFuture<String> passwordRead = readValueAsync(WebDavConfigSchema.PASSWORD);
        final CompletableFuture<String> remotePathRead = readValueAsync(WebDavConfigSchema.REMOTE_PATH);
        final CompletableFuture<Boolean> verifyTlsRead = readValueAsync(WebDavConfigSchema.VERIFY_TLS);
        final CompletableFuture<Integer> retryMaxRead = readValueAsync(WebDavConfigSchema.RETRY_MAX);
        final CompletableFuture<Integer> retryBaseRead = readValueAsync(WebDavConfigSchema.RETRY_BASE_DELAY_MS);
        final CompletableFuture<Integer> timeoutRead = readValueAsync(WebDavConfigSchema.TIMEOUT_SECONDS);
        final CompletableFuture<String> remoteTriggerRead = readValueAsync(WebDavConfigSchema.REMOTE_TRIGGER);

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
     * chaining key writes with {@code thenCompose}, retrying once on {@link ConfigErrorCode#REVISION_CONFLICT}.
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

    /** True when {@code raw} is an http(s) endpoint without embedded credentials. */
    public static boolean isSupportedUrl(final String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            final URI uri = URI.create(raw.strip());
            final String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            return ("http".equals(scheme) || "https".equals(scheme))
                    && uri.getHost() != null
                    && !uri.getHost().isBlank()
                    && uri.getUserInfo() == null;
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

    /** Truncates {@code raw} to at most {@code maxLength} characters. */
    public static String clampString(final String raw, final int maxLength) {
        return raw.length() > maxLength ? raw.substring(0, maxLength) : raw;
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

    private static boolean isRevisionConflict(final ConfigWriteResult result) {
        return result != null
                && !result.written()
                && result.error()
                        .map(ConfigError::code)
                        .filter(ConfigErrorCode.REVISION_CONFLICT::equals)
                        .isPresent();
    }

    private <T> CompletableFuture<T> readValueAsync(final ConfigKey<T> key) {
        try {
            final CompletionStage<ConfigReadResult<T>> stage = registry.read(key);
            if (stage == null) {
                return CompletableFuture.completedFuture(key.defaultValue());
            }
            return stage.toCompletableFuture().handle((result, failure) -> {
                if (failure == null && result != null && result.value() != null) {
                    revision.accumulateAndGet(result.value().revision(), Math::max);
                    return result.value().value() != null ? result.value().value() : key.defaultValue();
                }
                return key.defaultValue();
            });
        } catch (RuntimeException ignored) {
            return CompletableFuture.completedFuture(key.defaultValue());
        }
    }

    private <T> CompletionStage<Boolean> chainWrite(
            final CompletionStage<Boolean> previous, final ConfigKey<T> key, final T value) {
        return previous.thenCompose(ok ->
                writeAsync(key, value).thenApply(written -> Boolean.TRUE.equals(ok) && Boolean.TRUE.equals(written)));
    }

    private <T> CompletionStage<ConfigWriteResult> writeOnceAsync(final ConfigKey<T> key, final T value) {
        try {
            final CompletionStage<ConfigWriteResult> stage = registry.write(key, value, revision.get());
            if (stage == null) {
                return CompletableFuture.completedFuture(null);
            }
            return stage.handle((result, failure) -> failure == null ? result : null);
        } catch (RuntimeException ignored) {
            return CompletableFuture.completedFuture(null);
        }
    }

    private <T> CompletionStage<Void> refreshRevisionAsync(final ConfigKey<T> key) {
        try {
            final CompletionStage<ConfigReadResult<T>> stage = registry.read(key);
            if (stage == null) {
                return CompletableFuture.completedFuture(null);
            }
            return stage.handle((result, failure) -> {
                if (failure == null && result != null && result.value() != null) {
                    revision.set(result.value().revision());
                }
                return null;
            });
        } catch (RuntimeException ignored) {
            return CompletableFuture.completedFuture(null);
        }
    }

    private <T> ConfigWriteResult writeOnce(final ConfigKey<T> key, final T value) {
        try {
            return registry.write(key, value, revision.get())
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
