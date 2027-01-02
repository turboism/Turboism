package dev.turboism.adapter.cubism.externalapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.mapping.verification.ExternalAppIntegrationVerificationManifest;
import dev.turboism.mapping.verification.IntegrationExternalAppAliases;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent.Operation;
import dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthState;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthorizedClient;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult.Status;
import dev.turboism.sdk.cubism.externalapp.ExternalAppSessionSummary;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

final class RuntimeExternalAppLinkServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-06-01T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    @BeforeEach
    void resetSyntheticHost() {
        SyntheticHost.reset();
    }

    @Test
    void failClosedWhenResolverIsNullOrUnauthorized() {
        final RuntimeExternalAppLinkService service = new RuntimeExternalAppLinkService(null, null, null, FIXED_CLOCK);

        assertFalse(service.isAvailable());
        assertFalse(service.installCallbackBridge());
        assertFalse(service.status().available());
        assertEquals(List.of(), service.activeSessions());
        assertEquals(List.of(), service.listAuthorizedClients());
        assertEquals(
                Status.UNAVAILABLE,
                service.start(new ExternalAppLinkConfig(22033, false)).status());
        assertEquals(Status.UNAVAILABLE, service.stop().status());
        assertEquals(
                Status.UNAVAILABLE,
                service.restart(new ExternalAppLinkConfig(22033, false)).status());
        assertFalse(service.getAuth("token-1234567890", null).available());
        assertEquals(
                Status.UNAVAILABLE,
                service.setAuth("token-1234567890", null, true).status());
        assertEquals(
                Status.UNAVAILABLE, service.revokeAuth("token-1234567890", null).status());
        assertEquals(Status.UNAVAILABLE, service.saveAuth().status());
        assertEquals(Status.UNAVAILABLE, service.clearOldAuth().status());
        assertEquals(Status.UNAVAILABLE, service.resetAuth().status());
    }

    @Test
    void startStopRestartAndRollbackRestorePriorConfigurationAndRunningState() {
        final VerifiedMemberResolver resolver = createResolver("5.3.05", true);
        final VerifiedMemberResolver configResolver = createConfigResolver("5.3.05");
        final RuntimeExternalAppLinkService service =
                new RuntimeExternalAppLinkService(resolver, configResolver, null, FIXED_CLOCK);

        assertTrue(service.isAvailable());
        assertEquals(Status.NOT_CONNECTED, service.stop().status());

        // Start succeeds and applies port + remote policy + config persistence.
        final ExternalAppOperationResult started = service.start(new ExternalAppLinkConfig(23000, true));
        assertEquals(Status.OK, started.status(), started.message());
        assertTrue(started.snapshot().connected());
        assertEquals(23000, started.snapshot().port());
        assertTrue(started.snapshot().allowRemoteConnections());
        assertEquals(Boolean.TRUE, SyntheticConfig.INSTANCE.values.get("CExternalAppSettingDialog.RemoteConnect"));

        // Starting when already connected returns ALREADY_CONNECTED without altering port.
        final ExternalAppOperationResult already = service.start(new ExternalAppLinkConfig(24000, false));
        assertEquals(Status.ALREADY_CONNECTED, already.status());
        assertEquals(23000, SyntheticHost.SERVER.port);

        // Restart failure rolls back port, remote flag, config, AND restarts the previously-running server.
        SyntheticHost.SERVER.failOnPort = 25000;
        final ExternalAppOperationResult failedRestart = service.restart(new ExternalAppLinkConfig(25000, false));
        assertEquals(Status.FAILED, failedRestart.status());
        assertTrue(SyntheticHost.SERVER.connected, "rollback must restore prior running state");
        assertEquals(23000, SyntheticHost.SERVER.port, "rollback must restore prior port");
        assertTrue(SyntheticHost.remoteConnect, "rollback must restore prior remote policy");
        assertEquals(
                Boolean.TRUE,
                SyntheticConfig.INSTANCE.values.get("CExternalAppSettingDialog.RemoteConnect"),
                "rollback must restore persisted remote config");

        // Successful restart updates port and remote flag.
        SyntheticHost.SERVER.failOnPort = -1;
        final ExternalAppOperationResult restarted = service.restart(new ExternalAppLinkConfig(24000, false));
        assertEquals(Status.OK, restarted.status());
        assertTrue(restarted.snapshot().connected());
        assertEquals(24000, restarted.snapshot().port());
        assertFalse(restarted.snapshot().allowRemoteConnections());

        // Stop succeeds.
        final ExternalAppOperationResult stopped = service.stop();
        assertEquals(Status.OK, stopped.status());
        assertFalse(stopped.snapshot().connected());

        // Start failure when previously stopped rolls back port/remote/config and leaves server stopped.
        SyntheticHost.SERVER.failOnPort = 25000;
        final ExternalAppOperationResult failedStart = service.start(new ExternalAppLinkConfig(25000, true));
        assertEquals(Status.FAILED, failedStart.status());
        assertFalse(SyntheticHost.SERVER.connected, "failed start from stopped state must stay stopped");
        assertEquals(24000, SyntheticHost.SERVER.port);
        assertFalse(SyntheticHost.remoteConnect);
    }

    @Test
    void callbackBridgeChainsPreExistingHostCallbackEmitsEventAndRestoresOnClose() {
        final AtomicInteger existingCalls = new AtomicInteger();
        final SyntheticFunction0 preExisting = () -> {
            existingCalls.incrementAndGet();
            return null;
        };
        SyntheticHost.SERVER.callback = preExisting;
        SyntheticHost.SERVER.sessions.add(new SyntheticSession(
                "sess-1", "SampleApp", "raw-secret-token-12345", "https://origin.test", true, true));

        final List<ExternalAppLinkStateChangedEvent> events = new ArrayList<>();
        final VerifiedMemberResolver resolver = createResolver("5.3.05", true);
        final RuntimeExternalAppLinkService service =
                new RuntimeExternalAppLinkService(resolver, null, events::add, FIXED_CLOCK);

        assertTrue(service.installCallbackBridge());
        assertTrue(SyntheticHost.SERVER.callback != preExisting);

        // Trigger the installed callback as the Cubism host does when state/sessions change.
        SyntheticHost.SERVER.connected = true;
        SyntheticHost.SERVER.callback.invoke();

        assertEquals(1, existingCalls.get(), "pre-existing host callback must still be invoked");
        assertEquals(1, events.size(), "state-change event must be published");
        final ExternalAppLinkStateChangedEvent event = events.get(0);
        assertEquals(FIXED_NOW, event.occurredAt());
        assertTrue(event.status().connected());
        assertEquals(1, event.activeSessions().size());
        final ExternalAppSessionSummary summary = event.activeSessions().get(0);
        assertEquals("sess-1", summary.sessionId());
        assertEquals("SampleApp", summary.clientName());
        assertEquals("raw-...2345", summary.maskedToken());
        assertEquals("https://origin.test", summary.origin());
        assertTrue(summary.authorized());
        assertTrue(summary.connected());

        // Closing restores the original host callback.
        service.close();
        assertSame(preExisting, SyntheticHost.SERVER.callback);
    }

    @Test
    void callbackBridgeSurvivesHostSetCallbackOverwritesNullsAndRestoresLatestHostCallbackOnClose() {
        final AtomicInteger cb0Calls = new AtomicInteger();
        final AtomicInteger cb1Calls = new AtomicInteger();
        final AtomicInteger cb2Calls = new AtomicInteger();
        final SyntheticFunction0 cb0 = () -> {
            cb0Calls.incrementAndGet();
            return null;
        };
        final SyntheticFunction0 cb1 = () -> {
            cb1Calls.incrementAndGet();
            return null;
        };
        final SyntheticFunction0 cb2 = () -> {
            cb2Calls.incrementAndGet();
            return null;
        };
        SyntheticHost.SERVER.callback = cb0;

        final List<ExternalAppLinkStateChangedEvent> events = new ArrayList<>();
        final VerifiedMemberResolver resolver = createResolver("5.3.05", true);
        final RuntimeExternalAppLinkService service =
                new RuntimeExternalAppLinkService(resolver, null, events::add, FIXED_CLOCK);

        assertTrue(service.installCallbackBridge());
        final SyntheticFunction0 proxy = SyntheticHost.SERVER.callback;
        assertTrue(proxy != cb0);

        // Host overwrites callback with cb1 through woven SET_CALLBACK bridge.
        SyntheticHost.SERVER.setCallback(cb1);
        assertSame(proxy, SyntheticHost.SERVER.callback, "must preserve single proxy without double-wrapping");
        SyntheticHost.SERVER.callback.invoke();
        assertEquals(0, cb0Calls.get());
        assertEquals(1, cb1Calls.get());
        assertEquals(1, events.size());

        // Host clears callback with null.
        SyntheticHost.SERVER.setCallback(null);
        assertSame(proxy, SyntheticHost.SERVER.callback, "null overwrite must preserve proxy");
        SyntheticHost.SERVER.callback.invoke();
        assertEquals(1, cb1Calls.get());
        assertEquals(2, events.size());

        // Host sets cb2, then re-passes proxy itself (idempotent).
        SyntheticHost.SERVER.setCallback(cb2);
        SyntheticHost.SERVER.setCallback(proxy);
        assertSame(proxy, SyntheticHost.SERVER.callback);
        SyntheticHost.SERVER.callback.invoke();
        assertEquals(1, cb2Calls.get());
        assertEquals(3, events.size());

        // Closing restores cb2 cleanly.
        service.close();
        assertSame(cb2, SyntheticHost.SERVER.callback);
        SyntheticHost.SERVER.callback.invoke();
        assertEquals(2, cb2Calls.get());
        assertEquals(3, events.size());
    }

    @Test
    void v2AuthSupportsOriginScopedCrudSaveClearOldAndReset() {
        final VerifiedMemberResolver resolver = createResolver("5.3.05", true);
        final RuntimeExternalAppLinkService service =
                new RuntimeExternalAppLinkService(resolver, null, null, FIXED_CLOCK);

        final String token = "v2-secret-token-abcdef";
        final String origin = "https://client.example";

        final ExternalAppAuthState initial = service.getAuth(token, origin);
        assertTrue(initial.available());
        assertFalse(initial.known());
        assertFalse(initial.authorized());

        final ExternalAppOperationResult granted = service.setAuth(token, origin, true);
        assertEquals(Status.OK, granted.status());
        assertFalse(granted.message().contains(token), "result message must not echo raw token");

        final ExternalAppAuthState afterGrant = service.getAuth(token, origin);
        assertTrue(afterGrant.known());
        assertTrue(afterGrant.authorized());

        final List<ExternalAppAuthorizedClient> clients = service.listAuthorizedClients();
        assertEquals(1, clients.size());
        assertEquals("v2-s...cdef", clients.get(0).maskedToken());
        assertEquals(origin, clients.get(0).origin());
        assertTrue(clients.get(0).authorized());

        final ExternalAppOperationResult revoked = service.revokeAuth(token, origin);
        assertEquals(Status.OK, revoked.status());
        assertFalse(service.getAuth(token, origin).authorized());
        assertEquals(1, SyntheticAuthManager.INSTANCE.saveCalls);

        assertEquals(Status.OK, service.saveAuth().status());
        assertEquals(2, SyntheticAuthManager.INSTANCE.saveCalls);

        assertEquals(Status.OK, service.clearOldAuth().status());
        assertEquals(1, SyntheticAuthManager.INSTANCE.clearOldCalls);

        assertEquals(Status.OK, service.resetAuth().status());
        assertEquals(1, SyntheticAuthManager.INSTANCE.resetCalls);
        assertTrue(service.listAuthorizedClients().isEmpty());
    }

    @Test
    void v1AuthUsesTwoArgSetGetAndResetReturnsUnsupportedVersionWithoutCallingClear() {
        final VerifiedMemberResolver resolver = createResolver("5.1.01", false);
        final RuntimeExternalAppLinkService service =
                new RuntimeExternalAppLinkService(resolver, null, null, FIXED_CLOCK);

        final String token = "v1-secret-token-123456";
        assertEquals(
                Status.OK,
                service.setAuth(token, "https://ignored.example", true).status());
        final ExternalAppAuthState state = service.getAuth(token, "https://ignored.example");
        assertTrue(state.available());
        assertTrue(state.known());
        assertTrue(state.authorized());

        final List<ExternalAppAuthorizedClient> clients = service.listAuthorizedClients();
        assertEquals(1, clients.size());
        assertEquals("", clients.get(0).origin());

        final ExternalAppOperationResult resetResult = service.resetAuth();
        assertEquals(Status.UNSUPPORTED_VERSION, resetResult.status());
        assertEquals(0, SyntheticAuthManager.INSTANCE.resetCalls);
        assertEquals(0, SyntheticAuthManager.INSTANCE.clearCalls);
        assertEquals(1, service.listAuthorizedClients().size(), "v1 resetAuth must not wipe auth table");
    }

    @Test
    void allEightWriteOperationsPublishOrderedLifecycleEventsWithRedactedTokens() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observer = broker.admit("extapp.lifecycle.observer");
            observer.activate();

            final List<ExternalAppLinkLifecycleEvent> received = Collections.synchronizedList(new ArrayList<>());
            final AtomicReference<java.util.concurrent.CountDownLatch> afterLatch =
                    new AtomicReference<>(new java.util.concurrent.CountDownLatch(1));
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.BeforeVeto.class, received::add);
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.Before.class, received::add);
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.On.class, received::add);
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.After.class, event -> {
                received.add(event);
                afterLatch.get().countDown();
            });

            final VerifiedMemberResolver resolver = createResolver("5.3.05", true);
            final RuntimeExternalAppLinkService service =
                    new RuntimeExternalAppLinkService(resolver, null, null, () -> broker, FIXED_CLOCK);

            final String rawToken = "super-secret-client-token-9999";
            final String expectedMasked = ExternalAppAuthorizedClient.maskToken(rawToken);
            final String origin = "https://app.example";

            // 1. START
            received.clear();
            afterLatch.set(new java.util.concurrent.CountDownLatch(1));
            assertEquals(
                    Status.OK,
                    service.start(new ExternalAppLinkConfig(23001, true)).status());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "timed out waiting for START After");
            assertOrderedSuccessPhases(received, Operation.START);
            assertEquals(23001, received.get(0).descriptor().targetPort().orElseThrow());
            assertEquals(
                    Boolean.TRUE,
                    received.get(0).descriptor().allowRemoteConnections().orElseThrow());

            // 2. RESTART
            received.clear();
            afterLatch.set(new java.util.concurrent.CountDownLatch(1));
            assertEquals(
                    Status.OK,
                    service.restart(new ExternalAppLinkConfig(23002, false)).status());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "timed out waiting for RESTART After");
            assertOrderedSuccessPhases(received, Operation.RESTART);
            assertEquals(23002, received.get(0).descriptor().targetPort().orElseThrow());
            assertEquals(
                    Boolean.FALSE,
                    received.get(0).descriptor().allowRemoteConnections().orElseThrow());

            // 3. STOP
            received.clear();
            afterLatch.set(new java.util.concurrent.CountDownLatch(1));
            assertEquals(Status.OK, service.stop().status());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "timed out waiting for STOP After");
            assertOrderedSuccessPhases(received, Operation.STOP);

            // 4. SET_AUTH
            received.clear();
            afterLatch.set(new java.util.concurrent.CountDownLatch(1));
            assertEquals(Status.OK, service.setAuth(rawToken, origin, true).status());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "timed out waiting for SET_AUTH After");
            assertOrderedSuccessPhases(received, Operation.SET_AUTH);
            assertEquals(
                    expectedMasked,
                    received.get(0).descriptor().maskedClientToken().orElseThrow());
            assertEquals(origin, received.get(0).descriptor().origin().orElseThrow());
            assertEquals(Boolean.TRUE, received.get(0).descriptor().authorized().orElseThrow());
            for (final ExternalAppLinkLifecycleEvent event : received) {
                assertFalse(
                        event.toString().contains(rawToken), "plaintext token must never appear in lifecycle event");
            }

            // 5. REVOKE_AUTH (must emit single REVOKE_AUTH lifecycle, never nested SET_AUTH/SAVE_AUTH)
            received.clear();
            afterLatch.set(new java.util.concurrent.CountDownLatch(1));
            assertEquals(Status.OK, service.revokeAuth(rawToken, origin).status());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "timed out waiting for REVOKE_AUTH After");
            assertOrderedSuccessPhases(received, Operation.REVOKE_AUTH);
            assertEquals(
                    expectedMasked,
                    received.get(0).descriptor().maskedClientToken().orElseThrow());
            assertEquals(
                    Boolean.FALSE, received.get(0).descriptor().authorized().orElseThrow());
            for (final ExternalAppLinkLifecycleEvent event : received) {
                assertFalse(event.toString().contains(rawToken), "plaintext token must never appear in revoke event");
            }

            // 6. SAVE_AUTH
            received.clear();
            afterLatch.set(new java.util.concurrent.CountDownLatch(1));
            assertEquals(Status.OK, service.saveAuth().status());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "timed out waiting for SAVE_AUTH After");
            assertOrderedSuccessPhases(received, Operation.SAVE_AUTH);

            // 7. CLEAR_OLD_AUTH
            received.clear();
            afterLatch.set(new java.util.concurrent.CountDownLatch(1));
            assertEquals(Status.OK, service.clearOldAuth().status());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "timed out waiting for CLEAR_OLD_AUTH After");
            assertOrderedSuccessPhases(received, Operation.CLEAR_OLD_AUTH);

            // 8. RESET_AUTH
            received.clear();
            afterLatch.set(new java.util.concurrent.CountDownLatch(1));
            assertEquals(Status.OK, service.resetAuth().status());
            assertTrue(afterLatch.get().await(5, TimeUnit.SECONDS), "timed out waiting for RESET_AUTH After");
            assertOrderedSuccessPhases(received, Operation.RESET_AUTH);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoShortCircuitsHostExecutionAndSuppressesBeforeOnAfterForAllEightOperations() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observer = broker.admit("extapp.veto.observer");
            observer.activate();

            final List<ExternalAppLinkLifecycleEvent> received = Collections.synchronizedList(new ArrayList<>());
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.BeforeVeto.class, event -> {
                received.add(event);
                event.cancel("Blocked by policy: " + event.descriptor().operation());
            });
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.Before.class, received::add);
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.On.class, received::add);
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.After.class, received::add);

            final VerifiedMemberResolver resolver = createResolver("5.3.05", true);
            final RuntimeExternalAppLinkService service =
                    new RuntimeExternalAppLinkService(resolver, null, null, () -> broker, FIXED_CLOCK);

            // Seed connected=false and known auth entry so we can verify host state is untouched.
            final String token = "veto-secret-token-12345";
            SyntheticAuthManager.INSTANCE.setAuth(token, "https://app.example", true);

            // 1. START vetoed
            received.clear();
            final ExternalAppOperationResult startRes = service.start(new ExternalAppLinkConfig(23100, true));
            assertVetoed(startRes, Operation.START, received);
            assertFalse(SyntheticHost.SERVER.connected);
            assertEquals(22033, SyntheticHost.SERVER.port);

            // 2. STOP vetoed
            SyntheticHost.SERVER.connected = true;
            received.clear();
            final ExternalAppOperationResult stopRes = service.stop();
            assertVetoed(stopRes, Operation.STOP, received);
            assertTrue(SyntheticHost.SERVER.connected);

            // 3. RESTART vetoed
            received.clear();
            final ExternalAppOperationResult restartRes = service.restart(new ExternalAppLinkConfig(23200, true));
            assertVetoed(restartRes, Operation.RESTART, received);
            assertEquals(22033, SyntheticHost.SERVER.port);

            // 4. SET_AUTH vetoed
            received.clear();
            final ExternalAppOperationResult setAuthRes = service.setAuth(token, "https://app.example", false);
            assertVetoed(setAuthRes, Operation.SET_AUTH, received);
            assertTrue(SyntheticAuthManager.INSTANCE.getAuth(token, "https://app.example"));

            // 5. REVOKE_AUTH vetoed
            received.clear();
            final ExternalAppOperationResult revokeRes = service.revokeAuth(token, "https://app.example");
            assertVetoed(revokeRes, Operation.REVOKE_AUTH, received);
            assertTrue(SyntheticAuthManager.INSTANCE.getAuth(token, "https://app.example"));
            assertEquals(0, SyntheticAuthManager.INSTANCE.saveCalls);

            // 6. SAVE_AUTH vetoed
            received.clear();
            final ExternalAppOperationResult saveRes = service.saveAuth();
            assertVetoed(saveRes, Operation.SAVE_AUTH, received);
            assertEquals(0, SyntheticAuthManager.INSTANCE.saveCalls);

            // 7. CLEAR_OLD_AUTH vetoed
            received.clear();
            final ExternalAppOperationResult clearOldRes = service.clearOldAuth();
            assertVetoed(clearOldRes, Operation.CLEAR_OLD_AUTH, received);
            assertEquals(0, SyntheticAuthManager.INSTANCE.clearOldCalls);

            // 8. RESET_AUTH vetoed
            received.clear();
            final ExternalAppOperationResult resetRes = service.resetAuth();
            assertVetoed(resetRes, Operation.RESET_AUTH, received);
            assertEquals(0, SyntheticAuthManager.INSTANCE.resetCalls);
            assertFalse(SyntheticAuthManager.INSTANCE.data.apps.isEmpty());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void failedOrNonOkOperationsSkipOnAndStillEmitAfterAndEnforceBeforeVetoCallbackScope() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observer = broker.admit("extapp.failure.observer");
            observer.activate();

            final List<ExternalAppLinkLifecycleEvent> received = Collections.synchronizedList(new ArrayList<>());
            final java.util.concurrent.CountDownLatch afterLatch = new java.util.concurrent.CountDownLatch(1);
            final AtomicReference<ExternalAppLinkLifecycleEvent.BeforeVeto> capturedVeto = new AtomicReference<>();
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.BeforeVeto.class, event -> {
                received.add(event);
                capturedVeto.set(event);
                // Off-thread cancel while scope is open must throw IllegalStateException.
                final Throwable offThread = CompletableFuture.supplyAsync(() -> {
                            try {
                                event.cancel("off-thread");
                                return null;
                            } catch (Throwable failure) {
                                return failure;
                            }
                        })
                        .join();
                assertTrue(offThread instanceof IllegalStateException, "off-thread cancel must fail closed");
            });
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.Before.class, received::add);
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.On.class, received::add);
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.After.class, event -> {
                received.add(event);
                afterLatch.countDown();
            });

            final VerifiedMemberResolver resolver = createResolver("5.3.05", true);
            final RuntimeExternalAppLinkService service =
                    new RuntimeExternalAppLinkService(resolver, null, null, () -> broker, FIXED_CLOCK);

            // Calling stop() when not connected returns NOT_CONNECTED -> BeforeVeto, Before, After (no On).
            final ExternalAppOperationResult notConnected = service.stop();
            assertEquals(Status.NOT_CONNECTED, notConnected.status());
            assertTrue(afterLatch.await(5, TimeUnit.SECONDS), "timed out waiting for NOT_CONNECTED After");
            assertEquals(3, received.size());
            assertTrue(received.get(0) instanceof ExternalAppLinkLifecycleEvent.BeforeVeto);
            assertTrue(received.get(1) instanceof ExternalAppLinkLifecycleEvent.Before);
            assertTrue(received.get(2) instanceof ExternalAppLinkLifecycleEvent.After);
            final ExternalAppLinkLifecycleEvent.After after = (ExternalAppLinkLifecycleEvent.After) received.get(2);
            assertFalse(after.succeeded());
            assertEquals(Status.NOT_CONNECTED, after.result().status());

            // Post-close cancel on captured BeforeVeto must throw IllegalStateException.
            assertThrows(IllegalStateException.class, () -> capturedVeto.get().cancel("too-late"));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void startStopRestartDoNotHoldLifecycleLockDuringBeforeVetoOrBeforeCallbacks() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observer = broker.admit("extapp.deadlock.observer");
            observer.activate();

            final VerifiedMemberResolver resolver = createResolver("5.3.05", true);
            final RuntimeExternalAppLinkService service =
                    new RuntimeExternalAppLinkService(resolver, null, null, () -> broker, FIXED_CLOCK);

            final AtomicInteger crossThreadChecks = new AtomicInteger();
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.BeforeVeto.class, event -> {
                // Another thread acquiring lifecycleLock (via close()) must never deadlock.
                CompletableFuture.runAsync(service::close)
                        .orTimeout(3, TimeUnit.SECONDS)
                        .join();
                assertNotNull(service.status());
                crossThreadChecks.incrementAndGet();
            });
            broker.subscribe(observer.key(), ExternalAppLinkLifecycleEvent.Before.class, event -> {
                // Another thread acquiring lifecycleLock (via close()) must never deadlock.
                CompletableFuture.runAsync(service::close)
                        .orTimeout(3, TimeUnit.SECONDS)
                        .join();
                assertNotNull(service.status());
                crossThreadChecks.incrementAndGet();
            });

            assertEquals(
                    Status.OK,
                    service.start(new ExternalAppLinkConfig(23050, false)).status());
            assertEquals(
                    Status.OK,
                    service.restart(new ExternalAppLinkConfig(23051, false)).status());
            assertEquals(Status.OK, service.stop().status());
            assertEquals(6, crossThreadChecks.get(), "every BeforeVeto and Before must run outside lifecycleLock");
        } finally {
            scheduler.shutdown();
        }
    }

    private static void assertOrderedSuccessPhases(
            final List<ExternalAppLinkLifecycleEvent> events, final Operation expectedOp) {
        assertEquals(4, events.size(), "expected BeforeVeto, Before, On, After for " + expectedOp);
        assertTrue(events.get(0) instanceof ExternalAppLinkLifecycleEvent.BeforeVeto);
        assertTrue(events.get(1) instanceof ExternalAppLinkLifecycleEvent.Before);
        assertTrue(events.get(2) instanceof ExternalAppLinkLifecycleEvent.On);
        assertTrue(events.get(3) instanceof ExternalAppLinkLifecycleEvent.After);
        for (final ExternalAppLinkLifecycleEvent event : events) {
            assertEquals(expectedOp, event.descriptor().operation());
        }
        final ExternalAppLinkLifecycleEvent.After after = (ExternalAppLinkLifecycleEvent.After) events.get(3);
        assertTrue(after.succeeded());
        assertEquals(Status.OK, after.result().status());
    }

    private static void assertVetoed(
            final ExternalAppOperationResult result,
            final Operation expectedOp,
            final List<ExternalAppLinkLifecycleEvent> events) {
        assertEquals(Status.CANCELLED, result.status());
        assertTrue(result.message().contains("Blocked by policy: " + expectedOp), result.message());
        assertEquals(1, events.size(), "vetoed operation must not publish Before, On, or After");
        assertTrue(events.get(0) instanceof ExternalAppLinkLifecycleEvent.BeforeVeto);
        assertEquals(expectedOp, events.get(0).descriptor().operation());
    }

    private static VerifiedMemberResolver createResolver(final String version, final boolean v2Auth) {
        final String manager = internalName(SyntheticManager.class);
        final String server = internalName(SyntheticServer.class);
        final String companion = internalName(SyntheticCompanion.class);
        final String session = internalName(SyntheticSession.class);
        final String authMgr = internalName(SyntheticAuthManager.class);
        final String authData = internalName(SyntheticAuthData.class);
        final String authEntry = internalName(SyntheticAuthEntry.class);
        final String fn0 = internalName(SyntheticFunction0.class);

        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(StaticSelector.field(
                IntegrationExternalAppAliases.MANAGER,
                manager,
                "INSTANCE",
                "L" + manager + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.INSTANCE,
                manager,
                "getInstance",
                "()L" + server + ";",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.STOP, manager, "stop", "()V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.START, server, "start", "()V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.CONNECTED, server, "isConnected", "()Z", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.GET_PORT, server, "getPort", "()I", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SET_PORT, server, "setPort", "(I)V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSIONS,
                server,
                "getSessions",
                "()Ljava/util/List;",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.field(
                IntegrationExternalAppAliases.CALLBACK_FIELD,
                server,
                "callback",
                "L" + fn0 + ";",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SET_CALLBACK,
                server,
                "setCallback",
                "(L" + fn0 + ";)V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.field(
                IntegrationExternalAppAliases.COMPANION,
                server,
                "COMPANION",
                "L" + companion + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(StaticSelector.staticMethod(
                IntegrationExternalAppAliases.GET_REMOTE,
                server,
                "isRemoteConnect",
                "()Z",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SET_REMOTE,
                companion,
                "setRemoteConnect",
                "(Z)V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSION_ID,
                session,
                "getId",
                "()Ljava/lang/String;",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSION_NAME,
                session,
                "getName",
                "()Ljava/lang/String;",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSION_TOKEN,
                session,
                "getToken",
                "()Ljava/lang/String;",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSION_AUTHORIZED,
                session,
                "isAuthorized",
                "()Z",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.SESSION_CONNECTED,
                session,
                "isConnected",
                "()Z",
                StaticSelector.ACCESS_PUBLIC));
        if (v2Auth) {
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.SESSION_ORIGIN,
                    session,
                    "getOrigin",
                    "()Ljava/lang/String;",
                    StaticSelector.ACCESS_PUBLIC));
        }

        // Auth selectors
        selectors.add(StaticSelector.field(
                IntegrationExternalAppAliases.AUTH_INSTANCE,
                authMgr,
                "INSTANCE",
                "L" + authMgr + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_EXISTS,
                authMgr,
                "isExist",
                "(Ljava/lang/String;)Z",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_SAVE, authMgr, "save", "()V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_LOAD, authMgr, "load", "()V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_CLEAR, authMgr, "clear", "()V", StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_CLEAR_OLD,
                authMgr,
                "clearOldData",
                "()V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_GET_DATA,
                authMgr,
                "getData",
                "()L" + authData + ";",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_DATA_GET_APPS,
                authData,
                "getApps",
                "()Ljava/util/Map;",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_ENTRY_ACCESS_TIME,
                authEntry,
                "getAccessTime",
                "()J",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_ENTRY_AUTHORIZED,
                authEntry,
                "isAuthorized",
                "()Z",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.method(
                IntegrationExternalAppAliases.AUTH_ENTRY_UNAUTHORIZED,
                authEntry,
                "isUnauthorized",
                "()Z",
                StaticSelector.ACCESS_PUBLIC));

        if (v2Auth) {
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_GET_V2,
                    authMgr,
                    "getAuth",
                    "(Ljava/lang/String;Ljava/lang/String;)Z",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_SET_V2,
                    authMgr,
                    "setAuth",
                    "(Ljava/lang/String;Ljava/lang/String;Z)V",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_RESET, authMgr, "reset", "()V", StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_ENTRY_ORIGIN,
                    authEntry,
                    "getOrigin",
                    "()Ljava/lang/String;",
                    StaticSelector.ACCESS_PUBLIC));
        } else {
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_GET_V1,
                    authMgr,
                    "getAuth",
                    "(Ljava/lang/String;)Z",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(StaticSelector.method(
                    IntegrationExternalAppAliases.AUTH_SET_V1,
                    authMgr,
                    "setAuth",
                    "(Ljava/lang/String;Z)V",
                    StaticSelector.ACCESS_PUBLIC));
        }

        return TestVerifiedResolvers.create(
                version,
                ExternalAppIntegrationVerificationManifest.ADAPTER_SLICE_ID,
                Set.of(ExternalAppIntegrationVerificationManifest.CAPABILITY_ID),
                Map.of(ExternalAppIntegrationVerificationManifest.CAPABILITY_ID, List.of("structure")),
                selectors,
                RuntimeExternalAppLinkServiceTest.class.getClassLoader());
    }

    private static VerifiedMemberResolver createConfigResolver(final String version) {
        final String cfg = internalName(SyntheticConfig.class);
        final List<StaticSelector> selectors = List.of(
                StaticSelector.field(
                        "cubism.editor-command.config.instance",
                        cfg,
                        "INSTANCE",
                        "L" + cfg + ";",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.method(
                        "cubism.editor-command.config.read",
                        cfg,
                        "read",
                        "(Ljava/lang/String;Z)Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC),
                StaticSelector.method(
                        "cubism.editor-command.config.write",
                        cfg,
                        "write",
                        "(Ljava/lang/String;Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC));
        return TestVerifiedResolvers.create(
                version,
                "editor-top-menu",
                Set.of("cubism.editor-command.config"),
                Map.of("cubism.editor-command.config", List.of("structure")),
                selectors,
                RuntimeExternalAppLinkServiceTest.class.getClassLoader());
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    @FunctionalInterface
    public interface SyntheticFunction0 {
        Object invoke();
    }

    public static final class SyntheticHost {
        static final SyntheticServer SERVER = new SyntheticServer();
        static boolean remoteConnect;

        static void reset() {
            SERVER.connected = false;
            SERVER.port = 22033;
            SERVER.failOnPort = -1;
            SERVER.callback = null;
            SERVER.sessions.clear();
            remoteConnect = false;
            SyntheticAuthManager.INSTANCE.resetState();
            SyntheticConfig.INSTANCE.values.clear();
        }
    }

    public static final class SyntheticManager {
        public static final SyntheticManager INSTANCE = new SyntheticManager();

        public SyntheticServer getInstance() {
            return SyntheticHost.SERVER;
        }

        public void stop() {
            SyntheticHost.SERVER.connected = false;
        }
    }

    public static final class SyntheticCompanion {
        public void setRemoteConnect(final boolean allow) {
            SyntheticHost.remoteConnect = allow;
        }
    }

    public static final class SyntheticServer {
        public static final SyntheticCompanion COMPANION = new SyntheticCompanion();

        public boolean connected;
        public int port = 22033;
        public int failOnPort = -1;
        public SyntheticFunction0 callback;
        public final List<SyntheticSession> sessions = new ArrayList<>();

        public void start() {
            if (port == failOnPort) {
                throw new IllegalStateException("Bind failed on port " + port);
            }
            connected = true;
        }

        public boolean isConnected() {
            return connected;
        }

        public int getPort() {
            return port;
        }

        public void setPort(final int port) {
            this.port = port;
        }

        public List<SyntheticSession> getSessions() {
            return List.copyOf(sessions);
        }

        public void setCallback(final SyntheticFunction0 callback) {
            this.callback = (SyntheticFunction0) ExternalAppCallbackBridge.interceptSetCallback(this, callback);
        }

        public static boolean isRemoteConnect() {
            return SyntheticHost.remoteConnect;
        }
    }

    public static final class SyntheticSession {
        private final String id;
        private final String name;
        private final String token;
        private final String origin;
        private final boolean authorized;
        private final boolean connected;

        public SyntheticSession(
                final String id,
                final String name,
                final String token,
                final String origin,
                final boolean authorized,
                final boolean connected) {
            this.id = id;
            this.name = name;
            this.token = token;
            this.origin = origin;
            this.authorized = authorized;
            this.connected = connected;
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public String getToken() {
            return token;
        }

        public String getOrigin() {
            return origin;
        }

        public boolean isAuthorized() {
            return authorized;
        }

        public boolean isConnected() {
            return connected;
        }
    }

    public static final class SyntheticAuthEntry {
        public long accessTime = 1700000000000L;
        public boolean authorized;
        public boolean unauthorized;
        public String origin = "";

        public long getAccessTime() {
            return accessTime;
        }

        public boolean isAuthorized() {
            return authorized;
        }

        public boolean isUnauthorized() {
            return unauthorized;
        }

        public String getOrigin() {
            return origin;
        }
    }

    public static final class SyntheticAuthData {
        public final Map<String, SyntheticAuthEntry> apps = new LinkedHashMap<>();

        public Map<String, SyntheticAuthEntry> getApps() {
            return apps;
        }
    }

    public static final class SyntheticAuthManager {
        public static final SyntheticAuthManager INSTANCE = new SyntheticAuthManager();

        public final SyntheticAuthData data = new SyntheticAuthData();
        public int saveCalls;
        public int clearOldCalls;
        public int resetCalls;
        public int clearCalls;

        void resetState() {
            data.apps.clear();
            saveCalls = 0;
            clearOldCalls = 0;
            resetCalls = 0;
            clearCalls = 0;
        }

        public boolean isExist(final String token) {
            return data.apps.containsKey(token);
        }

        public boolean getAuth(final String token) {
            final SyntheticAuthEntry entry = data.apps.get(token);
            return entry != null && entry.authorized;
        }

        public boolean getAuth(final String token, final String origin) {
            final SyntheticAuthEntry entry = data.apps.get(token);
            if (entry == null || !entry.authorized) {
                return false;
            }
            return origin == null || origin.isEmpty() || origin.equals(entry.origin);
        }

        public void setAuth(final String token, final boolean authorized) {
            final SyntheticAuthEntry entry = data.apps.computeIfAbsent(token, k -> new SyntheticAuthEntry());
            entry.authorized = authorized;
            entry.unauthorized = !authorized;
        }

        public void setAuth(final String token, final String origin, final boolean authorized) {
            final SyntheticAuthEntry entry = data.apps.computeIfAbsent(token, k -> new SyntheticAuthEntry());
            entry.origin = origin == null ? "" : origin;
            entry.authorized = authorized;
            entry.unauthorized = !authorized;
        }

        public void save() {
            saveCalls++;
        }

        public void load() {}

        public void clearOldData() {
            clearOldCalls++;
        }

        public void reset() {
            resetCalls++;
            data.apps.clear();
        }

        public void clear() {
            clearCalls++;
            data.apps.clear();
        }

        public SyntheticAuthData getData() {
            return data;
        }
    }

    public static final class SyntheticConfig {
        public static final SyntheticConfig INSTANCE = new SyntheticConfig();
        public final Map<String, Object> values = new LinkedHashMap<>();

        public Object read(final String key, final boolean defaultValue) {
            return values.getOrDefault(key, defaultValue);
        }

        public void write(final String key, final Object value) {
            if (value == null) {
                values.remove(key);
            } else {
                values.put(key, value);
            }
        }
    }
}
