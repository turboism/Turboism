package dev.turboism.sdk.config;

/**
 * Identifies one typed config entry within a registered {@link ConfigSchema}.
 *
 * <p>This is a plain carrier: it performs no validation of its own. Legality of the identifiers,
 * codec and default value is checked when the owning schema is registered.
 *
 * @param configId the schema this key belongs to
 * @param name the key name as it appears in the persisted document
 * @param defaultValue the value returned when no usable stored value exists
 * @param codec the codec describing how the value is encoded
 * @param portable whether this key is explicitly safe to include in portable profile bundles (default {@code false})
 * @param <T> the value type
 */
public record ConfigKey<T>(String configId, String name, T defaultValue, ConfigCodec<T> codec, boolean portable) {

    /**
     * Creates a non-portable config key (fail-closed default: {@code portable = false}).
     *
     * @param configId the schema this key belongs to
     * @param name the key name as it appears in the persisted document
     * @param defaultValue the value returned when no usable stored value exists
     * @param codec the codec describing how the value is encoded
     */
    public ConfigKey(final String configId, final String name, final T defaultValue, final ConfigCodec<T> codec) {
        this(configId, name, defaultValue, codec, false);
    }
}
