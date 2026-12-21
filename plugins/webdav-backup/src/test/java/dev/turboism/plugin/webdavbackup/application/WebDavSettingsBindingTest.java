package dev.turboism.plugin.webdavbackup.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.config.ConfigError;
import dev.turboism.sdk.config.ConfigErrorCode;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigMigration;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigRegistrationError;
import dev.turboism.sdk.config.ConfigRegistrationException;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.ConfigValue;
import dev.turboism.sdk.config.ConfigValueSource;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.plugin.Registration;
import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

/** Read-path coverage: the binding only ever turns stored keys into one validated config. */
final class WebDavSettingsBindingTest {

    @Test
    void readFailsClosedBeforeTheBindingIsEnabled() {
        final FakeRegistry registry = new FakeRegistry();
        final WebDavSettingsBinding binding = new WebDavSettingsBinding();
        binding.init(registry).toCompletableFuture().join();

        assertNull(binding.read().toCompletableFuture().join(), "reads stay closed until enable()");
    }

    @Test
    void readMapsEveryStoredKeyIntoTheConfig() {
        final FakeRegistry registry = new FakeRegistry();
        registry.values.put("enabled", true);
        registry.values.put("url", "https://dav.example/remote.php/webdav");
        registry.values.put("username", "alice");
        registry.values.put("password", "s3cret!");
        registry.values.put("remote.path", "/turboism-backup");
        registry.values.put("verify.tls", false);
        registry.values.put("retry.max", 2);
        registry.values.put("retry.base-delay-ms", 800);
        registry.values.put("timeout.seconds", 45);
        registry.values.put("remote.trigger", WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC.name());
        final WebDavSettingsBinding binding = new WebDavSettingsBinding();
        binding.init(registry).toCompletableFuture().join();
        binding.enable();

        assertEquals(
                new WebDavConfig(
                        true,
                        URI.create("https://dav.example/remote.php/webdav"),
                        "alice",
                        "s3cret!",
                        "/turboism-backup",
                        false,
                        2,
                        800,
                        45,
                        WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC),
                binding.read().toCompletableFuture().join());
    }

    @Test
    void readDefaultsAnUnknownTriggerToSaveTriggered() {
        final FakeRegistry registry = new FakeRegistry();
        registry.values.put("remote.trigger", "SOMETHING_ELSE");
        final WebDavSettingsBinding binding = new WebDavSettingsBinding();
        binding.init(registry).toCompletableFuture().join();
        binding.enable();

        final WebDavConfig config = binding.read().toCompletableFuture().join();
        assertEquals(WebDavConfig.RemoteTrigger.SAVE_TRIGGERED, config.remoteTrigger());
    }

    @Test
    void readFailsClosedWhenOneKeyReportsAnError() {
        final FakeRegistry registry = new FakeRegistry();
        registry.unreadableKey = "url";
        final WebDavSettingsBinding binding = new WebDavSettingsBinding();
        binding.init(registry).toCompletableFuture().join();
        binding.enable();

        assertNull(
                binding.read().toCompletableFuture().join(),
                "an unreadable key must disable the target instead of uploading elsewhere");
    }

    @Test
    void readFailsClosedOnAnUnsupportedUrl() {
        final FakeRegistry registry = new FakeRegistry();
        registry.values.put("url", "ftp://dav.example");
        final WebDavSettingsBinding binding = new WebDavSettingsBinding();
        binding.init(registry).toCompletableFuture().join();
        binding.enable();

        assertNull(binding.read().toCompletableFuture().join());
    }

    @Test
    void shutdownReleasesTheRegistrySoLaterReadsFailClosed() {
        final FakeRegistry registry = new FakeRegistry();
        registry.values.put("enabled", true);
        final WebDavSettingsBinding binding = new WebDavSettingsBinding();
        binding.init(registry).toCompletableFuture().join();
        binding.enable();

        binding.shutdown();

        assertNull(binding.read().toCompletableFuture().join());
    }

    @Test
    void initReportsPermissionDeniedWhenSchemaRegistrationIsRefused() {
        final FakeRegistry registry = new FakeRegistry();
        registry.registrationFailure = new ConfigRegistrationException(ConfigRegistrationError.PERMISSION_DENIED);
        final WebDavSettingsBinding binding = new WebDavSettingsBinding();

        assertEquals(
                ConfigBindingResult.PERMISSION_DENIED,
                binding.init(registry).toCompletableFuture().join());
    }

    /** In-memory registry mirroring the typed read contract, with injectable failures. */
    private static final class FakeRegistry implements PluginConfigRegistry {
        final Map<String, Object> values = new HashMap<>();
        String unreadableKey;
        RuntimeException registrationFailure;
        long revision = 1L;

        @Override
        public CompletionStage<Void> registerSchema(final ConfigSchema schema, final List<ConfigMigration> migrations) {
            if (registrationFailure != null) {
                return CompletableFuture.failedFuture(registrationFailure);
            }
            return CompletableFuture.completedFuture(null);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> CompletionStage<ConfigReadResult<T>> read(final ConfigKey<T> key) {
            if (key.name().equals(unreadableKey)) {
                return CompletableFuture.completedFuture(new ConfigReadResult<>(
                        new ConfigValue<>(key.defaultValue(), ConfigValueSource.DEFAULT_UNAVAILABLE, revision),
                        Optional.of(new ConfigError(
                                ConfigErrorCode.RUNTIME_UNAVAILABLE, "store unavailable", key.name()))));
            }
            final T stored = (T) values.getOrDefault(key.name(), key.defaultValue());
            return CompletableFuture.completedFuture(new ConfigReadResult<>(
                    new ConfigValue<>(stored, ConfigValueSource.STORED, revision), Optional.empty()));
        }

        @Override
        public <T> CompletionStage<dev.turboism.sdk.config.ConfigWriteResult> write(
                final ConfigKey<T> key, final T value, final long expectedRevision) {
            throw new AssertionError("the read-only binding must never write");
        }

        @Override
        public Registration readScope(final String relativePath) {
            return () -> {};
        }

        @Override
        public Registration writeScope(final String relativePath) {
            return () -> {};
        }

        @Override
        public Optional<String> readString(final String relativePath, final String key) {
            return Optional.empty();
        }

        @Override
        public void writeString(final String relativePath, final String key, final String value)
                throws PluginConfigException {
            throw new PluginConfigException("not supported");
        }
    }
}
