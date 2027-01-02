package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import java.util.Objects;

/**
 * Defers a host static read until runtime so class initialization cannot cache translations early.
 */
public final class HostLazyValue {

    /**
     * Functional reader supplying a host singleton or static field value.
     */
    @FunctionalInterface
    public interface LazyReader {
        /**
         * Reads the underlying host value.
         *
         * @return the resolved host object, or {@code null}
         * @throws Throwable if host reflective access fails
         */
        Object read() throws Throwable;
    }

    private final LazyReader reader;
    private volatile Object value;
    private volatile boolean resolved;

    private HostLazyValue(final LazyReader reader) {
        this.reader = Objects.requireNonNull(reader, "reader");
    }

    /**
     * Creates a required lazy value that rejects {@code null} results.
     *
     * @param label diagnostic label for error messages
     * @param reader host value reader
     * @return lazy value wrapper
     */
    public static HostLazyValue required(final String label, final LazyReader reader) {
        return new HostLazyValue(() -> Objects.requireNonNull(reader.read(), label));
    }

    /**
     * Creates a nullable lazy value.
     *
     * @param reader host value reader
     * @return lazy value wrapper
     */
    public static HostLazyValue nullable(final LazyReader reader) {
        return new HostLazyValue(reader);
    }

    /**
     * Creates a lazy value that always resolves to {@code null}.
     *
     * @return empty lazy value wrapper
     */
    public static HostLazyValue missing() {
        return new HostLazyValue(() -> null);
    }

    /**
     * Resolves and caches the host value on first call.
     *
     * @return cached host value
     * @throws Throwable if host reflective access fails
     */
    public Object get() throws Throwable {
        if (!resolved) {
            synchronized (this) {
                if (!resolved) {
                    value = reader.read();
                    resolved = true;
                }
            }
        }
        return value;
    }
}
