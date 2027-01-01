package dev.turboism.plugin.mcp.domain.session.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpEventBusBridge;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpEventBroker;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthState;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthorizedClient;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkStatus;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult.Status;
import dev.turboism.sdk.cubism.externalapp.ExternalAppSessionSummary;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

final class McpExternalAppLinkDomainTest {

    @Test
    void readAndWriteToolsDispatchAndNeverEchoRawTokens() {
        final StubExternalAppLinkService service = new StubExternalAppLinkService();
        final McpExternalAppLinkDomain domain =
                new McpExternalAppLinkDomain(stubCubism(service), new McpExecutionBridge(new FakeDirectUiScheduler()));
        final McpToolCatalog tools = domain.tools();

        // Start server via write tool.
        final Map<String, Object> startResult = tools.call(
                McpExternalAppLinkDomain.WRITE_TOOL, Map.of("action", "start", "port", 22035, "allowRemote", true));
        assertFalse(Boolean.TRUE.equals(startResult.get("isError")));
        @SuppressWarnings("unchecked")
        final Map<String, Object> startBody = (Map<String, Object>) startResult.get("structuredContent");
        assertEquals("OK", startBody.get("resultStatus"));

        // Grant auth with raw token and ensure raw token is never echoed in output.
        final String rawToken = "super-secret-client-token-999999";
        final Map<String, Object> setAuthResult = tools.call(
                McpExternalAppLinkDomain.WRITE_TOOL,
                Map.of(
                        "action",
                        "set_auth",
                        "clientToken",
                        rawToken,
                        "origin",
                        "https://app.test",
                        "authorized",
                        true));
        assertFalse(Boolean.TRUE.equals(setAuthResult.get("isError")));
        assertFalse(String.valueOf(setAuthResult).contains(rawToken), "write output must never leak raw token");

        // Read status, active sessions, authorized clients, and get_auth.
        final Map<String, Object> statusResult =
                tools.call(McpExternalAppLinkDomain.READ_TOOL, Map.of("action", "status"));
        assertFalse(Boolean.TRUE.equals(statusResult.get("isError")));

        final Map<String, Object> sessionsResult =
                tools.call(McpExternalAppLinkDomain.READ_TOOL, Map.of("action", "active_sessions"));
        assertFalse(Boolean.TRUE.equals(sessionsResult.get("isError")));
        assertFalse(String.valueOf(sessionsResult).contains(rawToken));

        final Map<String, Object> clientsResult =
                tools.call(McpExternalAppLinkDomain.READ_TOOL, Map.of("action", "list_authorized_clients"));
        assertFalse(Boolean.TRUE.equals(clientsResult.get("isError")));
        assertFalse(String.valueOf(clientsResult).contains(rawToken));
        assertTrue(String.valueOf(clientsResult).contains("supe...9999"));

        final Map<String, Object> authResult = tools.call(
                McpExternalAppLinkDomain.READ_TOOL,
                Map.of("action", "get_auth", "clientToken", rawToken, "origin", "https://app.test"));
        assertFalse(Boolean.TRUE.equals(authResult.get("isError")));
        assertFalse(String.valueOf(authResult).contains(rawToken));

        // Read resource URI.
        final List<Map<String, Object>> resourceContents =
                domain.resources().read(McpExternalAppLinkDomain.STATUS_RESOURCE);
        assertEquals(1, resourceContents.size());
        final String resourceJson = String.valueOf(resourceContents.get(0).get("text"));
        assertTrue(resourceJson.contains("\"connected\":true"));
        assertTrue(resourceJson.contains("\"port\":22035"));
        assertFalse(resourceJson.contains(rawToken));
    }

    @Test
    void eventBusBridgePushesResourceUpdatedOnExternalAppLinkStateChangedEvent() throws Exception {
        final RecordingEventBus eventBus = new RecordingEventBus();
        final ExecutorService reader = Executors.newSingleThreadExecutor();
        try (McpEventBroker broker = new McpEventBroker();
                McpEventBusBridge bridge = McpEventBusBridge.attach(eventBus, broker)) {
            broker.subscribe("session-ext", McpExternalAppLinkDomain.STATUS_RESOURCE);
            final McpEventBroker.StreamHandle stream = ((McpEventBroker.OpenResult.Opened)
                            broker.openStream("session-ext", OptionalLong.empty()))
                    .handle();
            final Future<McpEventBroker.StreamFrame> pending = reader.submit(stream::take);

            final ExternalAppLinkStatus status = new ExternalAppLinkStatus(true, true, 22033, false, 1, "5.3.05");
            eventBus.publish(new ExternalAppLinkStateChangedEvent(
                    status,
                    List.of(new ExternalAppSessionSummary("s1", "Demo", "abcd...wxyz", "", true, true)),
                    Instant.parse("2026-06-01T12:00:00Z")));

            final McpEventBroker.StreamFrame frame = pending.get(5, TimeUnit.SECONDS);
            assertNotNull(frame);
            assertEquals(McpEventBroker.FrameKind.EVENT, frame.kind());
            assertTrue(frame.data().contains("notifications/resources/updated"));
            assertTrue(frame.data().contains(McpExternalAppLinkDomain.STATUS_RESOURCE));
        } finally {
            reader.shutdownNow();
        }
    }

    private static CubismFacade stubCubism(final ExternalAppLinkService service) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("externalAppLink".equals(method.getName())) {
                        return service;
                    }
                    throw new UnsupportedOperationException("Unexpected CubismFacade call: " + method.getName());
                });
    }

    private static final class StubExternalAppLinkService implements ExternalAppLinkService {
        private boolean connected;
        private int port = 22033;
        private boolean allowRemote;
        private final Map<String, ExternalAppAuthorizedClient> clients = new LinkedHashMap<>();

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public ExternalAppLinkStatus status() {
            return new ExternalAppLinkStatus(true, connected, port, allowRemote, connected ? 1 : 0, "5.3.05");
        }

        @Override
        public List<ExternalAppSessionSummary> activeSessions() {
            if (!connected) {
                return List.of();
            }
            return List.of(new ExternalAppSessionSummary(
                    "sess-1", "TestClient", "supe...9999", "https://app.test", true, true));
        }

        @Override
        public ExternalAppOperationResult start(final ExternalAppLinkConfig config) {
            this.port = config.port();
            this.allowRemote = config.allowRemoteConnections();
            this.connected = true;
            return new ExternalAppOperationResult(Status.OK, "Started", status());
        }

        @Override
        public ExternalAppOperationResult stop() {
            this.connected = false;
            return new ExternalAppOperationResult(Status.OK, "Stopped", status());
        }

        @Override
        public ExternalAppOperationResult restart(final ExternalAppLinkConfig config) {
            this.port = config.port();
            this.allowRemote = config.allowRemoteConnections();
            this.connected = true;
            return new ExternalAppOperationResult(Status.OK, "Restarted", status());
        }

        @Override
        public ExternalAppAuthState getAuth(final String clientToken, final String origin) {
            final ExternalAppAuthorizedClient client = clients.get(clientToken);
            return new ExternalAppAuthState(true, client != null, client != null && client.authorized(), "");
        }

        @Override
        public ExternalAppOperationResult setAuth(
                final String clientToken, final String origin, final boolean authorized) {
            clients.put(
                    clientToken,
                    new ExternalAppAuthorizedClient(
                            clientToken,
                            ExternalAppAuthorizedClient.maskToken(clientToken),
                            origin,
                            authorized,
                            !authorized,
                            1700000000000L));
            return new ExternalAppOperationResult(
                    Status.OK, "Updated " + ExternalAppAuthorizedClient.maskToken(clientToken), status());
        }

        @Override
        public ExternalAppOperationResult revokeAuth(final String clientToken, final String origin) {
            return setAuth(clientToken, origin, false);
        }

        @Override
        public ExternalAppOperationResult saveAuth() {
            return new ExternalAppOperationResult(Status.OK, "Saved", status());
        }

        @Override
        public ExternalAppOperationResult clearOldAuth() {
            return new ExternalAppOperationResult(Status.OK, "Cleared old", status());
        }

        @Override
        public ExternalAppOperationResult resetAuth() {
            clients.clear();
            return new ExternalAppOperationResult(Status.OK, "Reset", status());
        }

        @Override
        public List<ExternalAppAuthorizedClient> listAuthorizedClients() {
            return List.copyOf(clients.values());
        }
    }
}
