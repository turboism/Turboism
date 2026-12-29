package dev.turboism.sdk.ui.settings;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Plugin-owned read/write binding used by one declarative settings control.
 *
 * @param <T> the value type
 */
public interface SettingsBinding<T> {

    /**
     * Returns the current value shown by the control.
     *
     * @return the read
     */
    T read();

    /**
     * Applies a value accepted by the control's validator.
     *
     * @param value the value
     */
    void write(T value);

    /**
     * Returns the optional default value for this setting, used to offer reset-to-default actions.
     *
     * @return the default value, or empty when no default is declared
     */
    default Optional<T> defaultValue() {
        return Optional.empty();
    }

    /**
     * Creates a binding backed by {@code reader} and {@code writer}.
     *
     * @param <T> the value type
     * @param reader the reader
     * @param writer the writer
     * @return the resulting {@code SettingsBinding}
     */
    static <T> SettingsBinding<T> of(final Supplier<? extends T> reader, final Consumer<? super T> writer) {
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(writer, "writer");
        return new SettingsBinding<>() {
            @Override
            public T read() {
                return reader.get();
            }

            @Override
            public void write(final T value) {
                writer.accept(value);
            }
        };
    }

    /**
     * Creates a binding backed by {@code reader}, {@code writer}, and a declared {@code defaultValue}.
     *
     * @param <T> the value type
     * @param reader the reader
     * @param writer the writer
     * @param defaultValue the default value used for reset-to-default actions
     * @return the resulting {@code SettingsBinding}
     */
    static <T> SettingsBinding<T> of(
            final Supplier<? extends T> reader, final Consumer<? super T> writer, final T defaultValue) {
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(writer, "writer");
        final Optional<T> declaredDefault = Optional.of(Objects.requireNonNull(defaultValue, "defaultValue"));
        return new SettingsBinding<>() {
            @Override
            public T read() {
                return reader.get();
            }

            @Override
            public void write(final T value) {
                writer.accept(value);
            }

            @Override
            public Optional<T> defaultValue() {
                return declaredDefault;
            }
        };
    }
}
