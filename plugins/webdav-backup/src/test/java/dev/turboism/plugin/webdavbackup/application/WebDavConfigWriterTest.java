package dev.turboism.plugin.webdavbackup.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.config.ConfigError;
import dev.turboism.sdk.config.ConfigErrorCode;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.test.config.InMemoryConfigRegistry;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class WebDavConfigWriterTest {

    @Test
    void webDavConfigSchemaMarksCredentialsAndEndpointsNonPortable() {
        assertFalse(WebDavConfigSchema.ENABLED.portable());
        assertFalse(WebDavConfigSchema.URL.portable());
        assertFalse(WebDavConfigSchema.USERNAME.portable());
        assertFalse(WebDavConfigSchema.PASSWORD.portable());
        assertFalse(WebDavConfigSchema.REMOTE_PATH.portable());
        assertFalse(WebDavConfigSchema.VERIFY_TLS.portable());

        assertTrue(WebDavConfigSchema.RETRY_MAX.portable());
        assertTrue(WebDavConfigSchema.RETRY_BASE_DELAY_MS.portable());
        assertTrue(WebDavConfigSchema.TIMEOUT_SECONDS.portable());
        assertTrue(WebDavConfigSchema.REMOTE_TRIGGER.portable());
    }

    @Test
    void readConfigAsyncFansOutAllTenReadsWithoutBlockingCaller() throws Exception {
        final CompletableFuture<Void> releaseReads = new CompletableFuture<>();
        final List<ConfigKey<?>> startedReads = new CopyOnWriteArrayList<>();
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry() {
            @Override
            public <T> CompletionStage<ConfigReadResult<T>> read(final ConfigKey<T> key) {
                startedReads.add(key);
                final CompletionStage<ConfigReadResult<T>> immediate = super.read(key);
                return releaseReads.thenCompose(ignored -> immediate);
            }
        };
        registry.set(WebDavConfigSchema.ENABLED, true)
                .set(WebDavConfigSchema.URL, "  https://dav.example.com/root  ")
                .set(WebDavConfigSchema.USERNAME, "artist")
                .set(WebDavConfigSchema.PASSWORD, "secret-value")
                .set(WebDavConfigSchema.REMOTE_PATH, "models/live2d/")
                .set(WebDavConfigSchema.VERIFY_TLS, false)
                .set(WebDavConfigSchema.RETRY_MAX, 99)
                .set(WebDavConfigSchema.RETRY_BASE_DELAY_MS, 250)
                .set(WebDavConfigSchema.TIMEOUT_SECONDS, 45)
                .set(WebDavConfigSchema.REMOTE_TRIGGER, WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC.name());

        final WebDavConfigWriter writer = new WebDavConfigWriter(registry);
        final CompletableFuture<WebDavConfig> stage = writer.readConfigAsync().toCompletableFuture();

        assertFalse(stage.isDone(), "readConfigAsync must not block the caller thread");
        assertEquals(10, startedReads.size(), "readConfigAsync must fan out all 10 config reads concurrently");

        releaseReads.complete(null);
        final WebDavConfig loaded = stage.get(5, TimeUnit.SECONDS);

        assertTrue(loaded.enabled());
        assertEquals(URI.create("https://dav.example.com/root"), loaded.url());
        assertEquals("artist", loaded.username());
        assertEquals("secret-value", loaded.password());
        assertEquals("/models/live2d", loaded.remotePath());
        assertFalse(loaded.verifyTls());
        assertEquals(WebDavConfigSchema.DEFAULT_RETRY_MAX, loaded.retryMax());
        assertEquals(250L, loaded.retryBaseDelayMs());
        assertEquals(45, loaded.timeoutSeconds());
        assertEquals(WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC, loaded.remoteTrigger());
    }

    @Test
    void saveWindowSettingsAsyncSupportsKeepClearAndReplaceAndClampsValues() throws Exception {
        final InMemoryConfigRegistry registry =
                new InMemoryConfigRegistry().set(WebDavConfigSchema.PASSWORD, "initial-secret");
        final WebDavConfigWriter writer = new WebDavConfigWriter(registry);

        // 1. KEEP preserves existing password and clamps username
        final String longUsername = "u".repeat(WebDavConfigWriter.MAX_USERNAME_LENGTH + 20);
        assertTrue(writer.saveWindowSettingsAsync(
                        true,
                        "  https://dav.example.com/dav  ",
                        longUsername,
                        WebDavConfigWriter.PasswordUpdate.KEEP,
                        null,
                        "backups/team/",
                        true,
                        WebDavConfig.RemoteTrigger.SAVE_TRIGGERED,
                        30)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS));
        assertEquals("initial-secret", registry.get(WebDavConfigSchema.PASSWORD).orElseThrow());
        assertEquals(
                WebDavConfigWriter.MAX_USERNAME_LENGTH,
                registry.get(WebDavConfigSchema.USERNAME).orElseThrow().length());
        assertEquals(
                "/backups/team", registry.get(WebDavConfigSchema.REMOTE_PATH).orElseThrow());

        // 2. CLEAR writes empty string
        assertTrue(writer.saveWindowSettingsAsync(
                        true,
                        "https://dav.example.com/dav",
                        "artist",
                        WebDavConfigWriter.PasswordUpdate.CLEAR,
                        "",
                        "/backups/team",
                        false,
                        WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC,
                        60)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS));
        assertEquals("", registry.get(WebDavConfigSchema.PASSWORD).orElseThrow());
        assertFalse(registry.get(WebDavConfigSchema.VERIFY_TLS).orElseThrow());
        assertEquals(
                WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC.name(),
                registry.get(WebDavConfigSchema.REMOTE_TRIGGER).orElseThrow());

        // 3. REPLACE writes clamped new password
        final String longPassword = "p".repeat(WebDavConfigWriter.MAX_PASSWORD_LENGTH + 15);
        assertTrue(writer.saveWindowSettingsAsync(
                        true,
                        "https://dav.example.com/dav",
                        "artist",
                        WebDavConfigWriter.PasswordUpdate.REPLACE,
                        longPassword,
                        "/backups/team",
                        true,
                        WebDavConfig.RemoteTrigger.SAVE_TRIGGERED,
                        15)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS));
        assertEquals(
                WebDavConfigWriter.MAX_PASSWORD_LENGTH,
                registry.get(WebDavConfigSchema.PASSWORD).orElseThrow().length());
    }

    @Test
    void saveWindowSettingsAsyncRetriesOnceOnRevisionConflict() throws Exception {
        final AtomicInteger conflictCount = new AtomicInteger();
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry() {
            @Override
            public <T> CompletionStage<ConfigWriteResult> write(
                    final ConfigKey<T> key, final T value, final long expectedRevision) {
                final CompletionStage<ConfigWriteResult> result = super.write(key, value, expectedRevision);
                return result.thenApply(writeResult -> {
                    if (!writeResult.written()
                            && writeResult
                                    .error()
                                    .map(ConfigError::code)
                                    .filter(ConfigErrorCode.REVISION_CONFLICT::equals)
                                    .isPresent()) {
                        conflictCount.incrementAndGet();
                    }
                    return writeResult;
                });
            }
        };
        // Advance registry revision so the writer's initial revision (0) is stale.
        registry.revision.set(5L);

        final WebDavConfigWriter writer = new WebDavConfigWriter(registry);
        final boolean saved = writer.saveWindowSettingsAsync(
                        true,
                        "https://dav.example.com/dav",
                        "artist",
                        WebDavConfigWriter.PasswordUpdate.REPLACE,
                        "updated-secret",
                        "/backups",
                        true,
                        WebDavConfig.RemoteTrigger.SAVE_TRIGGERED,
                        30)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS);

        assertTrue(saved, "saveWindowSettingsAsync must recover from a single REVISION_CONFLICT");
        assertEquals(1, conflictCount.get(), "exactly one revision conflict retry should occur on the first key");
        assertEquals("updated-secret", registry.get(WebDavConfigSchema.PASSWORD).orElseThrow());
        assertEquals("artist", registry.get(WebDavConfigSchema.USERNAME).orElseThrow());
    }

    @Test
    void writeAsyncReturnsFalseWhenRetryAlsoFails() throws Exception {
        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry() {
            @Override
            public <T> CompletionStage<ConfigWriteResult> write(
                    final ConfigKey<T> key, final T value, final long expectedRevision) {
                return CompletableFuture.completedFuture(new ConfigWriteResult(
                        false,
                        revision(),
                        Optional.of(new ConfigError(
                                ConfigErrorCode.REVISION_CONFLICT, "persistent conflict", key.name()))));
            }
        };

        final WebDavConfigWriter writer = new WebDavConfigWriter(registry);
        final boolean written = writer.writeAsync(WebDavConfigSchema.USERNAME, "artist")
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS);

        assertFalse(written, "writeAsync must fail cleanly when the retry also encounters REVISION_CONFLICT");
    }
}
