package dev.turboism.adapter;

import dev.turboism.adapter.ui.AdapterHostException;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Shared capability-gating and safe-mode exception-mapping guard for internal host adapters.
 *
 * <p>Every guarded call verifies host presence, probes the capability predicate inside the
 * failure boundary, invokes the host operation, and converts {@link AdapterHostException} or any
 * unexpected {@link RuntimeException} into an unavailable {@link AdapterResult}.</p>
 */
public final class AdapterCallGuard {

    private AdapterCallGuard() {}

    /**
     * Executes a guarded call against an optional host operations binding.
     *
     * @param host the optional live host operations binding, non-null
     * @param capabilityId the capability identifier recorded in diagnostics, non-null
     * @param capabilityCheck predicate probing whether the bound host supports the capability, non-null
     * @param hostCall the host operation to invoke once admitted, non-null
     * @param failureMessage runtime-authored message used if an unexpected {@link RuntimeException} escapes, non-null
     * @param <H> the host operations type
     * @param <T> the carried result value type
     * @return an available result carrying the host value, or an unavailable result carrying the diagnostic
     */
    public static <H, T> AdapterResult<T> call(
            final Optional<H> host,
            final String capabilityId,
            final Predicate<H> capabilityCheck,
            final Function<H, T> hostCall,
            final String failureMessage) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(capabilityId, "capabilityId");
        Objects.requireNonNull(capabilityCheck, "capabilityCheck");
        Objects.requireNonNull(hostCall, "hostCall");
        Objects.requireNonNull(failureMessage, "failureMessage");
        if (host.isEmpty()) {
            return AdapterResult.unavailable(SafeModeDiagnostic.adapterUnavailable(capabilityId));
        }
        final H operations = host.orElseThrow();
        try {
            if (!capabilityCheck.test(operations)) {
                return AdapterResult.unavailable(SafeModeDiagnostic.capabilityUnavailable(capabilityId));
            }
            return AdapterResult.available(hostCall.apply(operations));
        } catch (AdapterHostException exception) {
            return AdapterResult.unavailable(exception.diagnostic());
        } catch (RuntimeException exception) {
            return AdapterResult.unavailable(SafeModeDiagnostic.validationFailure(capabilityId, failureMessage));
        }
    }
}
