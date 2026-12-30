package dev.turboism.plugin.settingsbinding;

import dev.turboism.sdk.config.ConfigError;
import dev.turboism.sdk.config.ConfigErrorCode;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigMigration;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.sdk.config.PluginConfigRegistry;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Synchronized, revision-chained reader/writer for typed {@link ConfigKey} values backed by
 * {@link PluginConfigRegistry}.
 *
 * <p>Reads fall back to {@link ConfigKey#defaultValue()} on timeout, interruption, or error.
 * Writes retry once after refreshing the tracked revision on
 * {@link ConfigErrorCode#REVISION_CONFLICT}.</p>
 */
public final class ConfigRevisionBridge {

    /** Default per-operation timeout in milliseconds for config registry reads and writes. */
    public static final long DEFAULT_IO_TIMEOUT_MILLIS = 1_500L;

    private final PluginConfigRegistry registry;
    private final long ioTimeoutMillis;
    private final AtomicLong revision = new AtomicLong();

    /**
     * Creates a bridge using {@link #DEFAULT_IO_TIMEOUT_MILLIS} as the registry I/O timeout.
     *
     * @param registry plugin configuration registry backing reads and writes
     */
    public ConfigRevisionBridge(final PluginConfigRegistry registry) {
        this(registry, DEFAULT_IO_TIMEOUT_MILLIS);
    }

    /**
     * Creates a bridge with an explicit registry I/O timeout.
     *
     * @param registry plugin configuration registry backing reads and writes
     * @param ioTimeoutMillis positive timeout in milliseconds for each read or write call
     */
    public ConfigRevisionBridge(final PluginConfigRegistry registry, final long ioTimeoutMillis) {
        this.registry = Objects.requireNonNull(registry, "registry");
        if (ioTimeoutMillis <= 0L) {
            throw new IllegalArgumentException("ioTimeoutMillis must be positive");
        }
        this.ioTimeoutMillis = ioTimeoutMillis;
    }

    /**
     * Registers a configuration schema and its migrations on the underlying registry.
     *
     * @param schema configuration schema to register
     * @param migrations ordered schema migrations
     * @return stage completing once schema registration finishes
     */
    public CompletionStage<Void> registerSchema(final ConfigSchema schema, final List<ConfigMigration> migrations) {
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(migrations, "migrations");
        return registry.registerSchema(schema, migrations);
    }

    /**
     * Reads a single typed key asynchronously and preserves the raw {@link ConfigReadResult},
     * advancing the tracked revision whenever a value is returned.
     *
     * @param <T> value type of the configuration key
     * @param key typed configuration key to read
     * @return stage completing with the raw {@link ConfigReadResult}
     */
    public <T> CompletionStage<ConfigReadResult<T>> readResultAsync(final ConfigKey<T> key) {
        Objects.requireNonNull(key, "key");
        return registry.read(key).thenApply(result -> {
            if (result != null && result.value() != null) {
                revision.accumulateAndGet(result.value().revision(), Math::max);
            }
            return result;
        });
    }

    /**
     * Writes a single typed key synchronously against the currently tracked revision and returns
     * the raw {@link ConfigWriteResult}, updating the tracked revision on success.
     *
     * @param <T> value type of the configuration key
     * @param key typed configuration key to write
     * @param value new value to persist
     * @return raw {@link ConfigWriteResult} from the registry
     */
    public synchronized <T> ConfigWriteResult writeResult(final ConfigKey<T> key, final T value) {
        Objects.requireNonNull(key, "key");
        final ConfigWriteResult result = writeOnce(key, value);
        if (result != null && result.written()) {
            revision.set(result.revision());
        }
        return result;
    }

    /**
     * Writes a single typed key asynchronously against the currently tracked revision and returns
     * the raw {@link ConfigWriteResult}, updating the tracked revision on success.
     *
     * @param <T> value type of the configuration key
     * @param key typed configuration key to write
     * @param value new value to persist
     * @return stage completing with the raw {@link ConfigWriteResult}
     */
    public <T> CompletionStage<ConfigWriteResult> writeResultAsync(final ConfigKey<T> key, final T value) {
        Objects.requireNonNull(key, "key");
        return registry.write(key, value, revision.get()).thenApply(result -> {
            if (result != null && result.written()) {
                revision.set(result.revision());
            }
            return result;
        });
    }

    /**
     * Reads a single typed key from the registry, falling back to its default value on failure.
     *
     * @param <T> value type of the configuration key
     * @param key typed configuration key to read
     * @return stored value when available, or {@link ConfigKey#defaultValue()} on failure or null
     */
    public synchronized <T> T read(final ConfigKey<T> key) {
        Objects.requireNonNull(key, "key");
        try {
            final ConfigReadResult<T> result =
                    registry.read(key).toCompletableFuture().get(ioTimeoutMillis, TimeUnit.MILLISECONDS);
            if (result != null && result.value() != null) {
                revision.set(result.value().revision());
                return result.value().value() != null ? result.value().value() : key.defaultValue();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Fall back to schema default when config read is temporarily unavailable.
        }
        return key.defaultValue();
    }

    /**
     * Reads a single typed key asynchronously from the registry, falling back to its default value
     * on failure. Never blocks the caller thread.
     *
     * @param <T> value type of the configuration key
     * @param key typed configuration key to read
     * @return future completing with the stored value or {@link ConfigKey#defaultValue()} on failure
     */
    public <T> CompletableFuture<T> readAsync(final ConfigKey<T> key) {
        Objects.requireNonNull(key, "key");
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

    /**
     * Writes a single typed key with one automatic retry on {@link ConfigErrorCode#REVISION_CONFLICT}.
     *
     * @param <T> value type of the configuration key
     * @param key typed configuration key to write
     * @param value new value to persist
     * @return {@code true} when the registry accepted and persisted the write
     */
    public synchronized <T> boolean write(final ConfigKey<T> key, final T value) {
        Objects.requireNonNull(key, "key");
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
     * @param <T> value type of the configuration key
     * @param key typed configuration key to write
     * @param value new value to persist
     * @return stage completing with {@code true} when the registry accepted and persisted the write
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

    private static boolean isRevisionConflict(final ConfigWriteResult result) {
        return result != null
                && !result.written()
                && result.error()
                        .map(ConfigError::code)
                        .filter(ConfigErrorCode.REVISION_CONFLICT::equals)
                        .isPresent();
    }

    private <T> ConfigWriteResult writeOnce(final ConfigKey<T> key, final T value) {
        try {
            return registry.write(key, value, revision.get())
                    .toCompletableFuture()
                    .get(ioTimeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception ignored) {
            return null;
        }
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
}
