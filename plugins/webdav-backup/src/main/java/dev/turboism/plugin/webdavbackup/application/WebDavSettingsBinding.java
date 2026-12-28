package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigRegistrationError;
import dev.turboism.sdk.config.ConfigRegistrationException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Reads the {@code backup/webdav.cfg} plugin configuration into a validated
 * {@link WebDavConfig}. The binding only reads; the Plugin Settings contribution
 * owns every write. The password value is held in memory and never logged.
 */
public final class WebDavSettingsBinding {

    private volatile PluginConfigRegistry registry;
    private volatile boolean initialized;
    private volatile boolean enabled;

    /**
     * Binds this plugin to the runtime config registry and registers the WebDAV settings schema. The
     * binding only becomes readable once registration succeeds; a registration failure is mapped to a
     * binding result rather than propagated, so a runtime without config support leaves the plugin
     * inert instead of failing to load. Reads stay disabled until {@link #enable()} is called.
     *
     * @param value the runtime-supplied config registry
     * @return the registration outcome — {@code APPLIED} on success, otherwise the mapped failure
     * @throws NullPointerException when {@code value} is null
     */
    public CompletionStage<ConfigBindingResult> init(final PluginConfigRegistry value) {
        final PluginConfigRegistry activeRegistry = Objects.requireNonNull(value, "value");
        registry = activeRegistry;
        try {
            return activeRegistry
                    .registerSchema(WebDavConfigSchema.SCHEMA, List.of())
                    .handle((ignored, failure) -> {
                        if (failure == null) {
                            initialized = true;
                            return ConfigBindingResult.APPLIED;
                        }
                        return registration(unwrap(failure));
                    });
        } catch (RuntimeException failure) {
            return completedResult(registration(failure));
        }
    }

    /**
     * Reads the bound configuration; fails closed (returns {@code null}, target
     * disabled) on any read/parse/validation error. Never logs the password.
     *
     * @return the read
     */
    public CompletionStage<WebDavConfig> read() {
        final PluginConfigRegistry activeRegistry = registry;
        if (!initialized || activeRegistry == null || !enabled) {
            return completedConfig(null);
        }
        final CompletableFuture<ConfigReadResult<Boolean>> enabledRead =
                activeRegistry.read(WebDavConfigSchema.ENABLED).toCompletableFuture();
        final CompletableFuture<ConfigReadResult<String>> urlRead =
                activeRegistry.read(WebDavConfigSchema.URL).toCompletableFuture();
        final CompletableFuture<ConfigReadResult<String>> usernameRead =
                activeRegistry.read(WebDavConfigSchema.USERNAME).toCompletableFuture();
        final CompletableFuture<ConfigReadResult<String>> passwordRead =
                activeRegistry.read(WebDavConfigSchema.PASSWORD).toCompletableFuture();
        final CompletableFuture<ConfigReadResult<String>> remotePathRead =
                activeRegistry.read(WebDavConfigSchema.REMOTE_PATH).toCompletableFuture();
        final CompletableFuture<ConfigReadResult<Boolean>> verifyTlsRead =
                activeRegistry.read(WebDavConfigSchema.VERIFY_TLS).toCompletableFuture();
        final CompletableFuture<ConfigReadResult<Integer>> retryMaxRead =
                activeRegistry.read(WebDavConfigSchema.RETRY_MAX).toCompletableFuture();
        final CompletableFuture<ConfigReadResult<Integer>> retryBaseRead =
                activeRegistry.read(WebDavConfigSchema.RETRY_BASE_DELAY_MS).toCompletableFuture();
        final CompletableFuture<ConfigReadResult<Integer>> timeoutRead =
                activeRegistry.read(WebDavConfigSchema.TIMEOUT_SECONDS).toCompletableFuture();
        final CompletableFuture<ConfigReadResult<String>> remoteTriggerRead =
                activeRegistry.read(WebDavConfigSchema.REMOTE_TRIGGER).toCompletableFuture();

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
                .thenApply(ignored -> toConfig(
                        enabledRead.join(),
                        urlRead.join(),
                        usernameRead.join(),
                        passwordRead.join(),
                        remotePathRead.join(),
                        verifyTlsRead.join(),
                        retryMaxRead.join(),
                        retryBaseRead.join(),
                        timeoutRead.join(),
                        remoteTriggerRead.join()))
                .exceptionally(failure -> null);
    }

    /**
     * Reports whether schema registration has completed and the binding is ready to read config.
     *
     * @return {@code true} once {@link #init(PluginConfigRegistry)} has applied the schema and
     *     before {@link #shutdown()}
     */
    public boolean isInitialized() {
        return initialized;
    }

    /** Permits configuration reads. Until this is called {@code read()} fails closed with no config. */
    public void enable() {
        enabled = true;
    }

    /** Suspends configuration reads without discarding the registry binding; re-enabling resumes it. */
    public void disable() {
        enabled = false;
    }

    /**
     * Releases the registry reference and returns the binding to its uninitialised, disabled state.
     * A later {@code init} is required before configuration can be read again.
     */
    public void shutdown() {
        disable();
        initialized = false;
        registry = null;
    }

    private static WebDavConfig toConfig(
            final ConfigReadResult<Boolean> enabledRead,
            final ConfigReadResult<String> urlRead,
            final ConfigReadResult<String> usernameRead,
            final ConfigReadResult<String> passwordRead,
            final ConfigReadResult<String> remotePathRead,
            final ConfigReadResult<Boolean> verifyTlsRead,
            final ConfigReadResult<Integer> retryMaxRead,
            final ConfigReadResult<Integer> retryBaseRead,
            final ConfigReadResult<Integer> timeoutRead,
            final ConfigReadResult<String> remoteTriggerRead) {
        for (ConfigReadResult<?> read : List.of(
                enabledRead,
                urlRead,
                usernameRead,
                passwordRead,
                remotePathRead,
                verifyTlsRead,
                retryMaxRead,
                retryBaseRead,
                timeoutRead,
                remoteTriggerRead)) {
            if (read.error().isPresent()) {
                return null; // fail closed: an unreadable key disables the target
            }
        }
        final URI url;
        try {
            url = URI.create(urlRead.value().value());
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        try {
            return new WebDavConfig(
                    enabledRead.value().value(),
                    url,
                    usernameRead.value().value(),
                    passwordRead.value().value(),
                    remotePathRead.value().value(),
                    verifyTlsRead.value().value(),
                    retryMaxRead.value().value(),
                    retryBaseRead.value().value(),
                    timeoutRead.value().value(),
                    parseRemoteTrigger(remoteTriggerRead.value().value()));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static WebDavConfig.RemoteTrigger parseRemoteTrigger(final String value) {
        if (value == null || value.isBlank()) {
            return WebDavConfig.RemoteTrigger.SAVE_TRIGGERED;
        }
        try {
            return WebDavConfig.RemoteTrigger.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return WebDavConfig.RemoteTrigger.SAVE_TRIGGERED;
        }
    }

    private static ConfigBindingResult registration(final Throwable failure) {
        return failure instanceof ConfigRegistrationException registration
                        && registration.error() == ConfigRegistrationError.PERMISSION_DENIED
                ? ConfigBindingResult.PERMISSION_DENIED
                : ConfigBindingResult.RUNTIME_UNAVAILABLE;
    }

    private static Throwable unwrap(final Throwable value) {
        return value.getCause() == null ? value : value.getCause();
    }

    private static CompletionStage<WebDavConfig> completedConfig(final WebDavConfig value) {
        return CompletableFuture.completedStage(value);
    }

    private static CompletionStage<ConfigBindingResult> completedResult(final ConfigBindingResult value) {
        return CompletableFuture.completedStage(value);
    }
}
