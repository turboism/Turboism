package dev.turboism.plugin.mcp.domain.common;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.*;
import java.lang.reflect.Proxy;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

public class McpFileGrantDomainTest {
    @Test
    void asyncGrantIsOpaqueAndExactReplayNeverOpensAnotherChooser() {
        var f = new Fixture();
        assertEquals("PENDING", f.request("a").get("state"));
        assertEquals("PENDING", f.request("a").get("state"));
        assertEquals(1, f.calls);
        var handle = new Handle();
        f.grant(handle);
        var result = f.status("a");
        assertEquals("GRANTED", result.get("state"));
        assertNotNull(result.get("grantId"));
        assertNotEquals(handle.id(), result.get("grantId"));
        assertEquals(result, f.request("a"));
        assertEquals(false, result.get("nativeChooserPending"));
        assertFalse(result.toString().contains("secret"));
        assertEquals(1, f.calls);
    }

    @Test
    void nativeGrantMustHaveMatchingModeLifetimeAndActiveState() {
        for (String invalid : List.of("mode", "lifetime", "state")) {
            var f = new Fixture();
            f.request("a");
            var h = new Handle();
            if (invalid.equals("mode")) h.mode = UserFileMode.WRITE;
            if (invalid.equals("lifetime")) h.lifetime = UserFileLifetime.ONE_OPERATION;
            if (invalid.equals("state")) h.state = UserFileHandleState.CLOSED;
            f.grant(h);
            assertEquals("FAILED", f.status("a").get("state"));
            assertEquals(1, h.closes);
        }
    }

    @Test
    void conflictBusyAndCrossSessionDoNotCreateChoosers() {
        var f = new Fixture();
        f.request("a");
        var changed = new LinkedHashMap<>(f.args("a"));
        changed.put("mode", "WRITE");
        assertEquals(
                "OPERATION_ID_CONFLICT",
                f.call(McpFileGrantDomain.REQUEST, changed).get("error"));
        assertEquals("CHOOSER_BUSY", f.request("b").get("error"));
        f.session = "other";
        assertEquals("NOT_FOUND", f.status("a").get("error"));
        assertEquals("NOT_FOUND", f.revoke("a").get("error"));
        assertEquals("CHOOSER_BUSY", f.request("a").get("error"));
        assertEquals(1, f.calls);
    }

    @Test
    void revokePendingDoesNotClaimDialogCancellationAndClosesLateGrant() {
        var f = new Fixture();
        f.request("a");
        var revoked = f.revoke("a");
        assertEquals("REVOKED", revoked.get("state"));
        assertEquals(true, revoked.get("nativeChooserPending"));
        assertEquals(false, revoked.get("hostCancellationConfirmed"));
        assertEquals("CHOOSER_BUSY", f.request("b").get("error"));
        var h = new Handle();
        f.grant(h);
        assertEquals(1, h.revokes);
        assertEquals(1, h.closes);
        assertEquals("REVOKED", f.request("a").get("state"));
        assertEquals("PENDING", f.request("b").get("state"));
        assertEquals(2, f.calls);
    }

    @Test
    void activeRevocationIsIdempotentAndDropsCapability() {
        var f = new Fixture();
        f.request("a");
        var h = new Handle();
        f.grant(h);
        var revoked = f.revoke("a");
        assertNull(revoked.get("grantId"));
        assertEquals(revoked, f.revoke("a"));
        assertEquals(1, h.closes);
        assertEquals(1, h.revokes);
    }

    @Test
    void expiryReleasesActiveAndLateHandlesWithoutRenewal() {
        for (boolean late : List.of(false, true)) {
            var f = new Fixture();
            var initial = f.request("a");
            var h = new Handle();
            if (!late) f.grant(h);
            f.now = f.now.plus(McpFileGrantDomain.TTL);
            f.domain.expire();
            assertEquals("EXPIRED", f.status("a").get("state"));
            assertEquals(initial.get("expiresAt"), f.request("a").get("expiresAt"));
            if (late) f.grant(h);
            assertEquals(1, h.closes);
            assertEquals(1, f.calls);
        }
    }

    @Test
    void sessionCloseRemovesActiveAndDiscardsLateGrant() {
        for (boolean late : List.of(false, true)) {
            var f = new Fixture();
            f.request("a");
            var h = new Handle();
            if (!late) f.grant(h);
            f.domain.dropSession("session");
            assertEquals("NOT_FOUND", f.status("a").get("error"));
            if (late) f.grant(h);
            assertEquals(1, h.closes);
        }
    }

    @Test
    void serverCloseReleasesHandlesAndRejectsNewRequests() {
        for (boolean late : List.of(false, true)) {
            var f = new Fixture();
            f.request("a");
            var h = new Handle();
            if (!late) f.grant(h);
            f.domain.close();
            f.domain.close();
            if (late) f.grant(h);
            assertEquals(1, h.closes);
            assertEquals("UNAVAILABLE", f.request("b").get("error"));
        }
    }

    @Test
    void nativeRevocationAndSpentHandleAreObserved() {
        for (var state : List.of(UserFileHandleState.REVOKED, UserFileHandleState.CLOSED)) {
            var f = new Fixture();
            f.request("a");
            var h = new Handle();
            f.grant(h);
            h.state = state;
            assertEquals(state.name(), f.status("a").get("state"));
            assertNull(f.status("a").get("grantId"));
        }
    }

    @Test
    void unavailableDeniedCanceledAndExceptionalResultsAreSanitized() {
        var f = new Fixture();
        f.available = false;
        assertEquals("UNAVAILABLE", f.request("a").get("error"));
        assertEquals(0, f.calls);
        f.available = true;
        f.request("a");
        f.stage.complete(new UserFileRequestResult(
                UserFileRequestStatus.DENIED,
                Optional.empty(),
                Optional.of(new UserFileError(UserFileErrorCode.PERMISSION_DENIED, "/secret/path token"))));
        assertEquals("DENIED", f.status("a").get("state"));
        assertFalse(f.status("a").toString().contains("secret"));
        f.request("b");
        f.stage.complete(new UserFileRequestResult(UserFileRequestStatus.CANCELED, Optional.empty(), Optional.empty()));
        assertEquals("CANCELED", f.status("b").get("state"));
        f.request("c");
        f.stage.completeExceptionally(new IllegalStateException("/secret/path token"));
        assertEquals("FAILED", f.status("c").get("state"));
        assertFalse(f.status("c").toString().contains("secret"));
    }

    @Test
    void boundedIdentityStoreDoesNotEvictToPermitReplay() {
        var f = new Fixture();
        for (int i = 0; i < McpFileGrantDomain.MAX_REQUESTS; i++) {
            f.request("op" + i);
            f.stage.complete(
                    new UserFileRequestResult(UserFileRequestStatus.CANCELED, Optional.empty(), Optional.empty()));
        }
        assertEquals("RESULT_STORE_FULL", f.request("overflow").get("error"));
        assertEquals("CANCELED", f.request("op0").get("state"));
        assertEquals(McpFileGrantDomain.MAX_REQUESTS, f.calls);
    }

    @Test
    void schemaAndNativeContractRejectPathsAndInvalidFiltersBeforeOpeningUi() {
        var f = new Fixture();
        var path = new LinkedHashMap<>(f.args("a"));
        path.put("path", "/secret/path");
        assertThrows(IllegalArgumentException.class, () -> f.call(McpFileGrantDomain.REQUEST, path));
        for (String ext : List.of("../cmo3", "*.psd", "a/b")) {
            var args = new LinkedHashMap<>(f.args("a"));
            args.put("allowedExtensions", List.of(ext));
            assertEquals(
                    "INVALID_ARGUMENT", f.call(McpFileGrantDomain.REQUEST, args).get("error"));
        }
        assertEquals(0, f.calls);
        f.session = "";
        assertEquals("SESSION_REQUIRED", f.request("a").get("error"));
    }

    @Test
    void syncCompletionAndThrownRequestDoNotLeaveChooserBusy() {
        var f = new Fixture();
        f.throwRequest = true;
        assertEquals("FAILED", f.request("a").get("state"));
        f.throwRequest = false;
        f.immediate = true;
        assertEquals("CANCELED", f.request("b").get("state"));
        assertEquals("CANCELED", f.request("c").get("state"));
    }

    @Test
    void concurrentReplayOpensOnlyOneChooser() throws Exception {
        var f = new Fixture();
        var pool = Executors.newFixedThreadPool(4);
        try {
            var tasks = new ArrayList<Callable<Map<String, Object>>>();
            for (int i = 0; i < 16; i++) tasks.add(() -> f.request("a"));
            for (var result : pool.invokeAll(tasks))
                assertEquals("PENDING", result.get().get("state"));
            assertEquals(1, f.calls);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void cleanupAttemptsCloseEvenIfNativeRevokeThrows() {
        var f = new Fixture();
        f.request("a");
        var h = new Handle();
        h.throwRevoke = true;
        f.grant(h);
        assertEquals("REVOKED", f.revoke("a").get("state"));
        assertEquals(1, h.closes);
        assertNull(f.status("a").get("grantId"));
    }

    @Test
    void consumedLeaseOwnsHandleUntilNativeWorkEnds() {
        var f = new Fixture();
        f.request("a");
        var handle = new Handle();
        f.grant(handle);
        String id = (String) f.status("a").get("grantId");
        assertThrows(IllegalArgumentException.class, () -> f.domain.consume("session", id, UserFileMode.WRITE));
        assertThrows(IllegalStateException.class, () -> f.domain.consume("foreign", id, UserFileMode.READ));
        var lease = f.domain.consume("session", id, UserFileMode.READ);
        assertEquals("CONSUMED", f.status("a").get("state"));
        assertThrows(IllegalStateException.class, () -> f.domain.consume("session", id, UserFileMode.READ));
        f.now = f.now.plus(McpFileGrantDomain.TTL);
        f.domain.expire();
        f.revoke("a");
        f.domain.dropSession("session");
        f.domain.close();
        assertEquals(0, handle.closes);
        assertSame(handle, lease.handle());
        lease.close();
        lease.close();
        assertEquals(1, handle.closes);
        assertThrows(IllegalStateException.class, lease::handle);
    }

    @Test
    void expiredGrantCannotBeConsumed() {
        var f = new Fixture();
        f.request("a");
        var handle = new Handle();
        f.grant(handle);
        String id = (String) f.status("a").get("grantId");
        f.now = f.now.plus(McpFileGrantDomain.TTL);
        assertThrows(IllegalStateException.class, () -> f.domain.consume("session", id, UserFileMode.READ));
        assertEquals(1, handle.closes);
    }

    @Test
    void bundleScopedWriteGrantCallsRequestBundleWriteAndEnforcesMatchingScope() {
        var f = new Fixture();
        var readBundle = new LinkedHashMap<>(f.args("read-bundle"));
        readBundle.put("bundleScoped", true);
        assertEquals(
                "INVALID_ARGUMENT",
                f.call(McpFileGrantDomain.REQUEST, readBundle).get("error"));
        assertEquals(0, f.calls);

        var writeBundle = new LinkedHashMap<>(f.args("write-bundle"));
        writeBundle.put("mode", "WRITE");
        writeBundle.put("allowedExtensions", List.of("moc3"));
        writeBundle.put("bundleScoped", true);
        var pending = f.call(McpFileGrantDomain.REQUEST, writeBundle);
        assertEquals("PENDING", pending.get("state"));
        assertEquals(true, pending.get("bundleScoped"));
        assertEquals(1, f.bundleCalls);

        // Mismatched non-bundle native handle must fail and close handle
        var wrongHandle = new Handle();
        wrongHandle.mode = UserFileMode.WRITE;
        wrongHandle.bundleGrant = false;
        f.grant(wrongHandle);
        assertEquals("FAILED", f.status("write-bundle").get("state"));
        assertEquals(1, wrongHandle.closes);

        // Matching bundle native handle succeeds and enforces bundleScoped on consume
        var writeBundle2 = new LinkedHashMap<>(writeBundle);
        writeBundle2.put("operationId", "write-bundle-2");
        f.call(McpFileGrantDomain.REQUEST, writeBundle2);
        var bundleHandle = new Handle();
        bundleHandle.mode = UserFileMode.WRITE;
        bundleHandle.bundleGrant = true;
        f.grant(bundleHandle);
        var granted = f.status("write-bundle-2");
        assertEquals("GRANTED", granted.get("state"));
        assertEquals(true, granted.get("bundleScoped"));
        String id = (String) granted.get("grantId");

        // Non-bundle consume rejects bundle grant without closing it
        assertThrows(IllegalArgumentException.class, () -> f.domain.consume("session", id, UserFileMode.WRITE));
        assertThrows(
                IllegalArgumentException.class,
                () -> f.domain.consumeAllowedExtensions("session", id, UserFileMode.WRITE, Set.of("moc3")));
        assertEquals(0, bundleHandle.closes);

        // Bundle-scoped consume succeeds
        try (var lease = f.domain.consume("session", id, UserFileMode.WRITE, Set.of("moc3"), true)) {
            assertSame(bundleHandle, lease.handle());
        }
        assertEquals(1, bundleHandle.closes);
    }

    public static class Handle implements UserFileHandle {
        public UserFileMode mode = UserFileMode.READ;
        public UserFileLifetime lifetime = UserFileLifetime.UNTIL_DISABLE;
        public UserFileHandleState state = UserFileHandleState.ACTIVE;
        public boolean bundleGrant;
        public int closes, revokes;
        public boolean throwRevoke;

        public String id() {
            return "secret-native-id";
        }

        public String displayName() {
            throw new AssertionError("do not expose filenames or paths");
        }

        public UserFileMode mode() {
            return mode;
        }

        public UserFileLifetime lifetime() {
            return lifetime;
        }

        public UserFileHandleState state() {
            return state;
        }

        @Override
        public boolean isBundleGrant() {
            return bundleGrant;
        }

        public void revoke() {
            revokes++;
            if (throwRevoke) throw new IllegalStateException("secret");
            state = UserFileHandleState.REVOKED;
        }

        public void close() {
            closes++;
            state = UserFileHandleState.CLOSED;
        }
    }

    public static class Fixture {
        public List<dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot> layers;
        public Instant now = Instant.parse("2026-10-24T00:00:00Z");
        public String session = "session";
        public boolean available = true, throwRequest, immediate;
        public int calls, bundleCalls;
        public CompletableFuture<UserFileRequestResult> stage;
        public final UserFileAccessService service = (UserFileAccessService) Proxy.newProxyInstance(
                UserFileAccessService.class.getClassLoader(),
                new Class<?>[] {UserFileAccessService.class},
                (p, m, a) -> {
                    if (m.getName().equals("isAvailable")) return available;
                    if (m.getName().equals("readPsdLayers") && layers != null)
                        return CompletableFuture.completedFuture(
                                new UserFileReadResult<>(Optional.of(layers), Optional.empty(), false));
                    if (!m.getName().equals("request") && !m.getName().equals("requestBundleWrite"))
                        throw new AssertionError(m.getName());
                    calls++;
                    if (m.getName().equals("requestBundleWrite")) bundleCalls++;
                    if (throwRequest) throw new IllegalStateException("secret");
                    var request = (UserFileRequest) a[0];
                    assertEquals(UserFileLifetime.UNTIL_DISABLE, request.lifetime());
                    stage = new CompletableFuture<>();
                    if (immediate)
                        stage.complete(new UserFileRequestResult(
                                UserFileRequestStatus.CANCELED, Optional.empty(), Optional.empty()));
                    return stage;
                });
        public final McpExecutionBridge execution = new McpExecutionBridge(new UiScheduler() {
            public Registration runOnUiThread(Runnable r) {
                throw new AssertionError("SDK owns chooser scheduling");
            }

            public Registration runOnUiThreadLater(Runnable r, Duration delay) {
                throw new AssertionError();
            }
        });
        public final McpFileGrantDomain domain = new McpFileGrantDomain(service, execution, new Clock() {
            public Instant instant() {
                return now;
            }

            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            public Clock withZone(ZoneId zone) {
                return this;
            }
        });
        public final McpToolCatalog tools = domain.tools();

        public Map<String, Object> args(String op) {
            return Map.of(
                    "operationId",
                    op,
                    "purpose",
                    "Open modeling test copy",
                    "mode",
                    "READ",
                    "allowedExtensions",
                    List.of("cmo3", "psd"));
        }

        public Map<String, Object> request(String op) {
            return call(McpFileGrantDomain.REQUEST, args(op));
        }

        public Map<String, Object> status(String op) {
            return call(McpFileGrantDomain.STATUS, Map.of("operationId", op));
        }

        public Map<String, Object> revoke(String op) {
            return call(McpFileGrantDomain.REVOKE, Map.of("operationId", op));
        }

        @SuppressWarnings("unchecked")
        public Map<String, Object> call(String name, Map<String, Object> args) {
            return (Map<String, Object>) McpRequestRegistry.inSession(session, () -> tools.call(name, args))
                    .get("structuredContent");
        }

        public void grant(Handle handle) {
            stage.complete(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
        }
    }
}
