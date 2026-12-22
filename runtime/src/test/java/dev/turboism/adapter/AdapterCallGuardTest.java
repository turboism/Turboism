package dev.turboism.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.ui.AdapterHostException;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class AdapterCallGuardTest {

    private static final String CAPABILITY_ID = "cubism.test.read";
    private static final String FAILURE_MESSAGE = "Host test adapter call failed safely.";

    @Test
    void adapterResultRejectsNullComponentsAndSupportsFactories() {
        assertThrows(NullPointerException.class, () -> new AdapterResult<>(null, Optional.empty()));
        assertThrows(NullPointerException.class, () -> new AdapterResult<>(Optional.empty(), null));
        assertThrows(NullPointerException.class, () -> AdapterResult.available(null));
        assertThrows(NullPointerException.class, () -> AdapterResult.unavailable(null));

        AdapterResult<String> available = AdapterResult.available("ok");
        assertTrue(available.isAvailable());
        assertEquals(Optional.of("ok"), available.value());
        assertEquals(Optional.empty(), available.diagnostic());

        SafeModeDiagnostic diagnostic = SafeModeDiagnostic.adapterUnavailable(CAPABILITY_ID);
        AdapterResult<String> unavailable = AdapterResult.unavailable(diagnostic);
        assertFalse(unavailable.isAvailable());
        assertEquals(Optional.empty(), unavailable.value());
        assertEquals(Optional.of(diagnostic), unavailable.diagnostic());
    }

    @Test
    void callReturnsAdapterUnavailableWhenHostIsAbsent() {
        AtomicBoolean invoked = new AtomicBoolean(false);

        AdapterResult<String> result = AdapterCallGuard.call(
                Optional.<Object>empty(),
                CAPABILITY_ID,
                host -> {
                    invoked.set(true);
                    return true;
                },
                host -> {
                    invoked.set(true);
                    return "value";
                },
                FAILURE_MESSAGE);

        assertFalse(result.isAvailable());
        assertFalse(invoked.get());
        assertEquals(
                SafeModeDiagnostic.Code.ADAPTER_UNAVAILABLE,
                result.diagnostic().orElseThrow().code());
        assertEquals(CAPABILITY_ID, result.diagnostic().orElseThrow().capability());
    }

    @Test
    void callReturnsCapabilityUnavailableWhenCapabilityCheckReturnsFalse() {
        AtomicBoolean invoked = new AtomicBoolean(false);

        AdapterResult<String> result = AdapterCallGuard.call(
                Optional.of("host"),
                CAPABILITY_ID,
                host -> false,
                host -> {
                    invoked.set(true);
                    return "value";
                },
                FAILURE_MESSAGE);

        assertFalse(result.isAvailable());
        assertFalse(invoked.get());
        assertEquals(
                SafeModeDiagnostic.Code.CAPABILITY_UNAVAILABLE,
                result.diagnostic().orElseThrow().code());
        assertEquals(CAPABILITY_ID, result.diagnostic().orElseThrow().capability());
    }

    @Test
    void callReturnsAvailableValueWhenCapabilityIsSupported() {
        AdapterResult<String> result = AdapterCallGuard.call(
                Optional.of("host"), CAPABILITY_ID, host -> true, host -> host + "-ok", FAILURE_MESSAGE);

        assertTrue(result.isAvailable());
        assertEquals(Optional.of("host-ok"), result.value());
        assertEquals(Optional.empty(), result.diagnostic());
    }

    @Test
    void callMapsAdapterHostExceptionToItsDiagnostic() {
        AdapterHostException hostFailure =
                new AdapterHostException(SafeModeDiagnostic.Code.TIMEOUT, CAPABILITY_ID, "internal host timeout");

        AdapterResult<String> result = AdapterCallGuard.call(
                Optional.of("host"),
                CAPABILITY_ID,
                host -> true,
                host -> {
                    throw hostFailure;
                },
                FAILURE_MESSAGE);

        assertFalse(result.isAvailable());
        assertEquals(hostFailure.diagnostic(), result.diagnostic().orElseThrow());
    }

    @Test
    void callMapsUnexpectedRuntimeExceptionToValidationFailureWithGivenMessage() {
        AdapterResult<String> result = AdapterCallGuard.call(
                Optional.of("host"),
                CAPABILITY_ID,
                host -> true,
                host -> {
                    throw new IllegalStateException("sensitive host detail");
                },
                FAILURE_MESSAGE);

        assertFalse(result.isAvailable());
        SafeModeDiagnostic diagnostic = result.diagnostic().orElseThrow();
        assertEquals(SafeModeDiagnostic.Code.VALIDATION_FAILURE, diagnostic.code());
        assertEquals(CAPABILITY_ID, diagnostic.capability());
        assertEquals(FAILURE_MESSAGE, diagnostic.message());
    }
}
