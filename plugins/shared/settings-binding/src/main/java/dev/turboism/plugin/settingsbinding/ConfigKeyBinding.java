package dev.turboism.plugin.settingsbinding;

import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Synchronized {@link SettingsBinding} backed by a {@link ConfigRevisionBridge} that tracks the
 * last read/written display value so unchanged writes are skipped.
 *
 * @param <T> stored configuration value type
 * @param <U> UI control display value type
 */
public final class ConfigKeyBinding<T, U> implements SettingsBinding<U> {

    private final ConfigKey<T> key;
    private final ConfigRevisionBridge bridge;
    private final Function<? super T, ? extends U> display;
    private final Function<? super U, ? extends T> parse;
    private U initial;
    private boolean initialized;

    /**
     * Creates a dirty-checked settings binding for a typed configuration key.
     *
     * @param key typed configuration key to bind
     * @param bridge revision-chained bridge used for registry reads and writes
     * @param display converts a stored configuration value into the UI display value
     * @param parse converts an edited UI display value back into the stored configuration value
     */
    public ConfigKeyBinding(
            final ConfigKey<T> key,
            final ConfigRevisionBridge bridge,
            final Function<? super T, ? extends U> display,
            final Function<? super U, ? extends T> parse) {
        this.key = Objects.requireNonNull(key, "key");
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.display = Objects.requireNonNull(display, "display");
        this.parse = Objects.requireNonNull(parse, "parse");
    }

    @Override
    public synchronized U read() {
        initial = display.apply(bridge.read(key));
        initialized = true;
        return initial;
    }

    @Override
    public synchronized void write(final U value) {
        if (!initialized) {
            read();
        }
        if (Objects.equals(initial, value)) {
            return;
        }
        bridge.write(key, parse.apply(value));
        initial = value;
    }

    @Override
    public Optional<U> defaultValue() {
        return Optional.ofNullable(display.apply(key.defaultValue()));
    }
}
