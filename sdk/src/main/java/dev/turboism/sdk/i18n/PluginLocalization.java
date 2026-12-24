package dev.turboism.sdk.i18n;

import java.util.Locale;

/**
 * Plugin-scoped localization catalog.
 *
 * <p>The runtime owns locale selection, catalog isolation, fallback, formatting,
 * and diagnostics. Implementations must not expose resource-bundle or runtime
 * implementation types through this API.</p>
 */
public interface PluginLocalization {

    /**
     * Returns the locale this catalog resolved to.
     *
     * @return the locale
     */
    Locale locale();

    /**
     * Returns the localized text for {@code key}, falling back according to the runtime's
     * catalog fallback rules.
     *
     * @param key the key
     * @return the text
     */
    String text(String key);

    /**
     * Returns the localized text for {@code key}, or {@code fallback} when the key is
     * absent, resolves to a blank value, or this catalog is the {@link #unavailable()}
     * sentinel. This member never throws for a missing catalog or key: a {@code null}
     * or blank {@code key} has no translation and yields {@code fallback}. A
     * {@code null} {@code fallback} is permitted and simply makes the fallback
     * value {@code null}.
     *
     * @param key the catalog key to resolve; {@code null} or blank yields {@code fallback}
     * @param fallback the value returned when no usable translation exists; may be {@code null}
     * @return the localized text, or {@code fallback}
     */
    default String text(final String key, final String fallback) {
        if (key == null || key.isBlank() || !isAvailable() || !contains(key)) {
            return fallback;
        }
        final String value = text(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    /**
     * Returns the localized text for {@code key} with {@code arguments} applied.
     *
     * @param key the key
     * @param arguments the arguments
     * @return the format
     */
    String format(String key, Object... arguments);

    /**
     * Returns whether {@code key} is present in this catalog.
     *
     * @param key the key
     * @return {@code true} if contains, otherwise {@code false}
     */
    boolean contains(String key);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} only for the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static PluginLocalization unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: unsupported calls throw a stable {@link UnsupportedOperationException}. */
    enum Unavailable implements PluginLocalization {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Locale locale() {
            throw unavailable();
        }

        @Override
        public String text(final String key) {
            throw unavailable();
        }

        @Override
        public String format(final String key, final Object... arguments) {
            throw unavailable();
        }

        @Override
        public boolean contains(final String key) {
            throw unavailable();
        }

        private static UnsupportedOperationException unavailable() {
            return new UnsupportedOperationException("localization service is not available");
        }
    }
}
