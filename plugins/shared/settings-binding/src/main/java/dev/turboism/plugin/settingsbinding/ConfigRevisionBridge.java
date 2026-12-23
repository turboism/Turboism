package dev.turboism.plugin.settingsbinding;

import dev.turboism.sdk.config.ConfigError;
import dev.turboism.sdk.config.ConfigErrorCode;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.sdk.config.PluginConfigRegistry;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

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
    private long revision;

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
                revision = result.value().revision();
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
            return true;
        }
        return false;
    }

    private <T> ConfigWriteResult writeOnce(final ConfigKey<T> key, final T value) {
        try {
            return registry.write(key, value, revision)
                    .toCompletableFuture()
                    .get(ioTimeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception ignored) {
            return null;
        }
    }
}
