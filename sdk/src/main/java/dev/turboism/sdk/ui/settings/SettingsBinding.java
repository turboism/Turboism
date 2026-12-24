package dev.turboism.sdk.ui.settings;

import java.util.Objects;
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
}
