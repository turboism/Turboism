package dev.turboism.diagnostics;

import java.util.Objects;
import java.util.Optional;

/**
 * The outcome of one guarded adapter call: either the observed or produced {@code value} or the
 * {@link SafeModeDiagnostic} explaining why it is absent.
 *
 * @param value the observed or produced value, empty when the call was unavailable; never null
 * @param diagnostic why no value could be supplied, empty when the call succeeded; never null
 * @param <T> the carried value type
 */
public record AdapterResult<T>(Optional<T> value, Optional<SafeModeDiagnostic> diagnostic) {
    /**
     * Creates a new {@code AdapterResult} instance.
     *
     * @param value the value
     * @param diagnostic the diagnostic
     */
    public AdapterResult {
        value = Objects.requireNonNull(value, "value");
        diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
    }

    /**
     * A result carrying a value the host actually supplied.
     *
     * @param value the host-produced value; must be non-null, since it is wrapped with
     *              {@link Optional#of}
     * @param <T>   the carried value type
     * @return an available result with no diagnostic
     * @throws NullPointerException if {@code value} is null
     */
    public static <T> AdapterResult<T> available(final T value) {
        return new AdapterResult<>(Optional.of(value), Optional.empty());
    }

    /**
     * A result carrying no value, only the reason the host could not be called or read.
     *
     * <p>This is how an unsupported host version, a missing capability, or a failed host call is
     * reported; the adapter does not throw for those.</p>
     *
     * @param diagnostic why the value is unavailable, non-null
     * @param <T>        the value type that would have been carried
     * @return an unavailable result
     */
    public static <T> AdapterResult<T> unavailable(final SafeModeDiagnostic diagnostic) {
        return new AdapterResult<>(Optional.empty(), Optional.of(diagnostic));
    }

    /**
     * @return {@code true} only when a value is present and no diagnostic was recorded; the two
     *         are mutually exclusive for results built through the factory methods
     */
    public boolean isAvailable() {
        return value.isPresent() && diagnostic.isEmpty();
    }
}
