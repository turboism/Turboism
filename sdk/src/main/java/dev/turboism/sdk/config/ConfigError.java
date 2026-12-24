package dev.turboism.sdk.config;

import java.util.Objects;

/**
 * A single config failure, reported alongside a fallback value rather than thrown.
 *
 * <p>All three components are mandatory: the compact constructor rejects {@code null} and rejects
 * blank text for {@code message} and {@code key}.
 *
 * @param code the machine-readable classification callers should branch on
 * @param message human-readable detail, never blank
 * @param key the config key the failure is attributed to, never blank
 */
public record ConfigError(ConfigErrorCode code, String message, String key) {
    /**
     * Creates a new {@code ConfigError} instance.
     *
     * @param code the code
     * @param message the detail message
     * @param key the key
     */
    public ConfigError {
        code = Objects.requireNonNull(code, "code");
        message = ConfigContracts.requireText(message, "message");
        key = ConfigContracts.requireText(key, "key");
    }
}
