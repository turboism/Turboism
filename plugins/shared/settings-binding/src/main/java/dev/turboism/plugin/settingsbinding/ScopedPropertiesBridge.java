package dev.turboism.plugin.settingsbinding;

import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.Optional;

/**
 * Rollback-safe properties-file bridge backed by {@link PluginConfigRegistry#readScope(String)}
 * and {@link PluginConfigRegistry#writeScope(String)}.
 *
 * <p>Opens both read and write scopes atomically (rolling back the read scope if acquiring the
 * write scope fails) and delegates string reads and writes for a single properties file.</p>
 */
public final class ScopedPropertiesBridge implements AutoCloseable {

    private final PluginConfigRegistry registry;
    private final String file;
    private final Registration readScope;
    private final Registration writeScope;

    private ScopedPropertiesBridge(
            final PluginConfigRegistry registry,
            final String file,
            final Registration readScope,
            final Registration writeScope) {
        this.registry = registry;
        this.file = file;
        this.readScope = readScope;
        this.writeScope = writeScope;
    }

    /**
     * Opens read and write scopes for {@code file} on {@code registry}, rolling back cleanly if
     * scope acquisition fails.
     *
     * @param registry plugin configuration registry
     * @param file properties file path relative to the plugin configuration root
     * @return opened bridge holding both read and write scope registrations
     */
    public static ScopedPropertiesBridge open(final PluginConfigRegistry registry, final String file) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(file, "file");
        Registration read = null;
        Registration write = null;
        try {
            read = registry.readScope(file);
            write = registry.writeScope(file);
            return new ScopedPropertiesBridge(registry, file, read, write);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: DisposableScope closes acquired scopes before rethrow with fatal prioritized
            try (DisposableScope rollback = new DisposableScope()) {
                if (read != null) {
                    rollback.register(read);
                }
                if (write != null) {
                    rollback.register(write);
                }
                rollback.register(() -> {
                    throw failure;
                });
            } catch (Exception rollbackFailure) {
                if (rollbackFailure instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException("ScopedPropertiesBridge open rollback failed", rollbackFailure);
            }
            throw new AssertionError("unreachable", failure);
        }
    }

    /**
     * Reads a string value for {@code key}, returning {@link Optional#empty()} when absent.
     *
     * @param key property key
     * @return optional stored value
     */
    public Optional<String> readOptional(final String key) {
        Objects.requireNonNull(key, "key");
        return registry.readString(file, key);
    }

    /**
     * Reads a string value for {@code key}, returning {@code fallback} when absent.
     *
     * @param key property key
     * @param fallback default value returned when the key is absent
     * @return stored value or {@code fallback}
     */
    public String readString(final String key, final String fallback) {
        return readOptional(key).orElse(fallback);
    }

    /**
     * Writes a string value for {@code key}, normalizing {@code null} to an empty string.
     *
     * @param key property key
     * @param value value to write, or {@code null} to clear
     * @throws PluginConfigException when persistence fails
     */
    public void writeString(final String key, final String value) throws PluginConfigException {
        Objects.requireNonNull(key, "key");
        registry.writeString(file, key, value == null ? "" : value);
    }

    /**
     * Closes both acquired scopes and rethrows {@code failure}, attaching any scope-close
     * exceptions as suppressed exceptions while prioritizing fatal {@link Error}s.
     *
     * @param failure primary failure that triggered rollback
     */
    public void closeAndRethrow(final Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        // @containment-exempt: DisposableScope closes write and read before rethrow with fatal prioritized
        try (DisposableScope rollback = new DisposableScope()) {
            rollback.register(readScope);
            rollback.register(writeScope);
            rollback.register(() -> {
                if (failure instanceof Error error) {
                    throw error;
                }
                if (failure instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException("ScopedPropertiesBridge rollback failed", failure);
            });
        } catch (Exception rollbackFailure) {
            if (rollbackFailure instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("ScopedPropertiesBridge rollback failed", rollbackFailure);
        }
    }

    @Override
    public void close() {
        try (DisposableScope closeScope = new DisposableScope()) {
            closeScope.register(readScope);
            closeScope.register(writeScope);
        } catch (Exception failure) {
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("ScopedPropertiesBridge close failed", failure);
        }
    }
}
