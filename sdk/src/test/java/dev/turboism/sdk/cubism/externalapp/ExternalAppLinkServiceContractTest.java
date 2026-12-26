package dev.turboism.sdk.cubism.externalapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ExternalAppLinkServiceContractTest {

    @Test
    void configValidatesPortRange() {
        assertEquals(new ExternalAppLinkConfig(22033, false), new ExternalAppLinkConfig(22033, false));
        assertThrows(IllegalArgumentException.class, () -> new ExternalAppLinkConfig(0, false));
        assertThrows(IllegalArgumentException.class, () -> new ExternalAppLinkConfig(-1, false));
        assertThrows(IllegalArgumentException.class, () -> new ExternalAppLinkConfig(65536, true));
    }

    @Test
    void authorizedClientMasksRawTokenAndRedactsToString() {
        final String rawToken = "secret-token-value-9876543210";
        final ExternalAppAuthorizedClient client =
                new ExternalAppAuthorizedClient(rawToken, null, "https://app.example", true, false, 1700000000000L);

        assertEquals("secr...3210", client.maskedToken());
        assertEquals("***", ExternalAppAuthorizedClient.maskToken("short"));
        assertEquals("", ExternalAppAuthorizedClient.maskToken(""));
        assertEquals("", ExternalAppAuthorizedClient.maskToken(null));
        assertFalse(client.toString().contains(rawToken), "toString must never leak raw clientToken");
        assertTrue(client.toString().contains("secr...3210"));
    }

    @Test
    void unavailableSentinelFailsClosedForAllOperations() {
        final ExternalAppLinkService service = ExternalAppLinkService.unavailable();

        assertFalse(service.isAvailable());
        assertFalse(service.status().available());
        assertFalse(service.status().connected());
        assertEquals(List.of(), service.activeSessions());
        assertEquals(List.of(), service.listAuthorizedClients());

        final ExternalAppLinkConfig config = new ExternalAppLinkConfig(22033, false);
        assertEquals(
                ExternalAppOperationResult.Status.UNAVAILABLE,
                service.start(config).status());
        assertFalse(service.start(config).succeeded());
        assertEquals(
                ExternalAppOperationResult.Status.UNAVAILABLE, service.stop().status());
        assertEquals(
                ExternalAppOperationResult.Status.UNAVAILABLE,
                service.restart(config).status());

        final ExternalAppAuthState auth = service.getAuth("token-1234567890", null);
        assertFalse(auth.available());
        assertFalse(auth.known());
        assertFalse(auth.authorized());

        assertEquals(
                ExternalAppOperationResult.Status.UNAVAILABLE,
                service.setAuth("token-1234567890", null, true).status());
        assertEquals(
                ExternalAppOperationResult.Status.UNAVAILABLE,
                service.revokeAuth("token-1234567890", null).status());
        assertEquals(
                ExternalAppOperationResult.Status.UNAVAILABLE,
                service.saveAuth().status());
        assertEquals(
                ExternalAppOperationResult.Status.UNAVAILABLE,
                service.clearOldAuth().status());
        assertEquals(
                ExternalAppOperationResult.Status.UNAVAILABLE,
                service.resetAuth().status());
    }

    @Test
    void stateChangedEventDefensivelyCopiesSessions() {
        final List<ExternalAppSessionSummary> mutable = new ArrayList<>();
        mutable.add(new ExternalAppSessionSummary("s1", "ClientA", "abcd...wxyz", "", true, true));
        final Instant now = Instant.parse("2026-01-01T00:00:00Z");
        final ExternalAppLinkStatus status = new ExternalAppLinkStatus(true, true, 22033, false, 1, "5.3.05");

        final ExternalAppLinkStateChangedEvent event = new ExternalAppLinkStateChangedEvent(status, mutable, now);
        mutable.clear();

        assertEquals(1, event.activeSessions().size());
        assertEquals("s1", event.activeSessions().get(0).sessionId());
        assertEquals(now, event.occurredAt());
        assertThrows(
                UnsupportedOperationException.class,
                () -> event.activeSessions().clear());
    }
}
