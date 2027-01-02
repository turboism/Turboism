package dev.turboism.plugin.mcp.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpServerLauncher;
import dev.turboism.plugin.mcp.support.McpCallTargetResolver;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.layout.WorkspaceLayoutService;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class McpPortFallbackAndRegistryTest {

    private static final String LEGACY_CONNECTION_FILE = "mcp-connection.json";

    @Test
    void fallsBackToNextFreePortWhenPreferredPortIsOccupied(@TempDir final Path stateDir) throws Exception {
        try (ServerSocket blocker = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            final int occupiedPort = blocker.getLocalPort();
            final McpHttpServer server = startServer(stateDir, occupiedPort, true, 16);
            try {
                assertNotEquals(occupiedPort, server.endpoint().getPort());
                assertTrue(server.endpoint().getPort() > occupiedPort);
                assertEquals(occupiedPort, server.preferredPort());
                assertTrue(server.portFallback());

                final Path instanceFile =
                        stateDir.resolve(McpInstanceRegistry.INSTANCES_DIR_NAME).resolve(server.instanceId() + ".json");
                assertTrue(Files.isRegularFile(instanceFile));
                final Map<String, ?> record = Json.parseObject(Files.readAllBytes(instanceFile));
                assertEquals(server.instanceId(), record.get("instanceId"));
                assertEquals(occupiedPort, ((Number) record.get("preferredPort")).intValue());
                assertEquals(Boolean.TRUE, record.get("portFallback"));
                assertEquals(server.endpoint().toString(), record.get("endpoint"));

                final Map<String, ?> legacy =
                        Json.parseObject(Files.readAllBytes(stateDir.resolve(LEGACY_CONNECTION_FILE)));
                assertEquals(server.instanceId(), legacy.get("instanceId"));
                assertEquals(occupiedPort, ((Number) legacy.get("preferredPort")).intValue());
                assertEquals(Boolean.TRUE, legacy.get("portFallback"));
            } finally {
                server.close();
            }
        }
    }

    @Test
    void failsWhenAutoPortFallbackDisabledAndPreferredPortIsOccupied(@TempDir final Path stateDir) throws Exception {
        try (ServerSocket blocker = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            final int occupiedPort = blocker.getLocalPort();
            final McpHttpServer.McpStartupFailure failure = assertThrows(
                    McpHttpServer.McpStartupFailure.class, () -> startServer(stateDir, occupiedPort, false, 16));
            assertEquals("HTTP server create/bind", failure.stage());
        }
    }

    @Test
    void failsWhenProbeWindowIsExhausted(@TempDir final Path stateDir) throws Exception {
        try (ServerSocket blocker = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            final int occupiedPort = blocker.getLocalPort();
            final McpHttpServer.McpStartupFailure failure = assertThrows(
                    McpHttpServer.McpStartupFailure.class, () -> startServer(stateDir, occupiedPort, true, 0));
            assertEquals("HTTP server create/bind", failure.stage());
        }
    }

    @Test
    void concurrentServersCoexistAndClosingOlderPreservesSurvivorLegacyConnection(@TempDir final Path stateDir)
            throws Exception {
        final int preferredPort;
        try (ServerSocket probe = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            preferredPort = probe.getLocalPort();
        }
        final McpHttpServer first = startServer(stateDir, preferredPort, true, 32);
        McpHttpServer second = null;
        try {
            second = startServer(stateDir, preferredPort, true, 32);

            assertNotEquals(first.endpoint().getPort(), second.endpoint().getPort());
            assertNotEquals(first.instanceId(), second.instanceId());
            assertFalse(first.portFallback());
            assertTrue(second.portFallback());

            final Path firstFile =
                    stateDir.resolve(McpInstanceRegistry.INSTANCES_DIR_NAME).resolve(first.instanceId() + ".json");
            final Path secondFile =
                    stateDir.resolve(McpInstanceRegistry.INSTANCES_DIR_NAME).resolve(second.instanceId() + ".json");
            assertTrue(Files.isRegularFile(firstFile));
            assertTrue(Files.isRegularFile(secondFile));

            // Second server started later, so legacy mcp-connection.json currently points to second.
            final Map<String, ?> legacyBefore =
                    Json.parseObject(Files.readAllBytes(stateDir.resolve(LEGACY_CONNECTION_FILE)));
            assertEquals(second.endpoint().toString(), legacyBefore.get("endpoint"));

            // Closing first deletes first's instance file but MUST NOT delete second's legacy mcp-connection.json.
            first.close();
            assertTrue(Files.notExists(firstFile));
            assertTrue(Files.isRegularFile(secondFile));
            assertTrue(Files.isRegularFile(stateDir.resolve(LEGACY_CONNECTION_FILE)));

            final Map<String, ?> legacyAfterFirstClose =
                    Json.parseObject(Files.readAllBytes(stateDir.resolve(LEGACY_CONNECTION_FILE)));
            assertEquals(second.endpoint().toString(), legacyAfterFirstClose.get("endpoint"));

            // Closing second deletes second's instance file and its owned mcp-connection.json.
            second.close();
            assertTrue(Files.notExists(secondFile));
            assertTrue(Files.notExists(stateDir.resolve(LEGACY_CONNECTION_FILE)));
        } finally {
            first.close();
            if (second != null) {
                second.close();
            }
        }
    }

    @Test
    void registryReclaimsDeadPidAndStaleStartInstantWhilePreservingLiveInstance(@TempDir final Path stateDir)
            throws Exception {
        final Path instancesDir = Files.createDirectory(stateDir.resolve(McpInstanceRegistry.INSTANCES_DIR_NAME));
        final long livePid = ProcessHandle.current().pid();
        final String liveStart = McpInstanceRegistry.currentProcessStartInstant();

        final McpInstanceRegistry.InstanceRecord liveRecord = new McpInstanceRegistry.InstanceRecord(
                "inst-live",
                livePid,
                liveStart,
                "http://127.0.0.1:43123/mcp",
                43123,
                false,
                McpProtocol.VERSION,
                Map.of(),
                Map.of(),
                "2026-12-27T00:00:00Z",
                "2026-12-27T00:05:00Z",
                null);
        McpInstanceRegistry.publishInstance(stateDir, liveRecord, ignored -> {});

        Files.writeString(
                instancesDir.resolve("inst-dead-pid.json"),
                "{\"instanceId\":\"inst-dead-pid\",\"pid\":99999999,\"processStartInstant\":\"2020-01-01T00:00:00Z\","
                        + "\"endpoint\":\"http://127.0.0.1:43150/mcp\",\"preferredPort\":43123,"
                        + "\"portFallback\":true,\"startedAt\":\"2020-01-01T00:00:00Z\","
                        + "\"lastActiveAt\":\"2020-01-01T00:00:00Z\"}",
                StandardCharsets.UTF_8);

        Files.writeString(
                instancesDir.resolve("inst-reused-pid.json"),
                "{\"instanceId\":\"inst-reused-pid\",\"pid\":"
                        + livePid
                        + ",\"processStartInstant\":\"2020-01-01T00:00:00Z\","
                        + "\"endpoint\":\"http://127.0.0.1:43151/mcp\",\"preferredPort\":43123,"
                        + "\"portFallback\":true,\"startedAt\":\"2020-01-01T00:00:00Z\","
                        + "\"lastActiveAt\":\"2020-01-01T00:00:00Z\"}",
                StandardCharsets.UTF_8);

        final List<McpInstanceRegistry.InstanceRecord> live = McpInstanceRegistry.listLiveInstances(stateDir);
        assertEquals(1, live.size());
        assertEquals("inst-live", live.get(0).instanceId());
        assertTrue(Files.exists(instancesDir.resolve("inst-live.json")));
        assertTrue(Files.notExists(instancesDir.resolve("inst-dead-pid.json")));
        assertTrue(Files.notExists(instancesDir.resolve("inst-reused-pid.json")));
    }

    @Test
    void registryIsProcessAliveMatchesResolverAcrossEdgeCases() {
        assertFalse(McpInstanceRegistry.isProcessAlive(0L, null));
        assertFalse(McpInstanceRegistry.isProcessAlive(-42L, "2026-01-01T00:00:00Z"));
        assertEquals(McpCallTargetResolver.isProcessAlive(0L, null), McpInstanceRegistry.isProcessAlive(0L, null));
        assertEquals(
                McpCallTargetResolver.isProcessAlive(-42L, "2026-01-01T00:00:00Z"),
                McpInstanceRegistry.isProcessAlive(-42L, "2026-01-01T00:00:00Z"));

        final long livePid = ProcessHandle.current().pid();
        assertTrue(McpInstanceRegistry.isProcessAlive(livePid, null));
        assertTrue(McpInstanceRegistry.isProcessAlive(livePid, "   "));
        assertFalse(McpInstanceRegistry.isProcessAlive(livePid, "not-an-instant"));
        assertEquals(
                McpCallTargetResolver.isProcessAlive(livePid, "not-an-instant"),
                McpInstanceRegistry.isProcessAlive(livePid, "not-an-instant"));

        final Optional<Instant> startOpt = ProcessHandle.current().info().startInstant();
        if (startOpt.isPresent()) {
            final Instant start = startOpt.get();
            final String withinTolerance = start.plusMillis(McpCallTargetResolver.START_INSTANT_TOLERANCE_MILLIS)
                    .toString();
            final String beyondTolerance = start.plusMillis(McpCallTargetResolver.START_INSTANT_TOLERANCE_MILLIS + 1L)
                    .toString();
            assertTrue(McpInstanceRegistry.isProcessAlive(livePid, withinTolerance));
            assertEquals(
                    McpCallTargetResolver.isProcessAlive(livePid, withinTolerance),
                    McpInstanceRegistry.isProcessAlive(livePid, withinTolerance));
            assertFalse(McpInstanceRegistry.isProcessAlive(livePid, beyondTolerance));
            assertEquals(
                    McpCallTargetResolver.isProcessAlive(livePid, beyondTolerance),
                    McpInstanceRegistry.isProcessAlive(livePid, beyondTolerance));
        }
    }

    @Test
    void documentLifecycleEventUpdatesInstanceRegistryWithoutPolling(@TempDir final Path stateDir) throws Exception {
        final McpHttpServerTestFixtures.FakeReadServices fakeServices =
                new McpHttpServerTestFixtures.FakeReadServices();
        final DocumentSnapshot initialDoc = new DocumentSnapshot(
                "doc-1",
                "Initial.cmo3",
                "models/Initial.cmo3",
                Optional.empty(),
                Optional.empty(),
                DocumentKind.MODEL,
                Optional.empty(),
                Optional.empty());
        fakeServices.cubism.document(initialDoc);

        final RecordingEventBus eventBus = new RecordingEventBus();
        final McpServerLauncher.Dependencies deps = new McpServerLauncher.Dependencies(
                new McpHttpServerTestFixtures.CapturingLogger(),
                new McpHttpServerTestFixtures.MutableObjects(),
                fakeServices.hierarchy,
                fakeServices.selection,
                fakeServices.read,
                fakeServices.clipMasks,
                fakeServices.cubism,
                CubismHistory.unavailable(),
                WorkspaceService.unavailable(),
                WorkspaceLayoutService.unavailable(),
                McpServerLauncher.Dependencies.emptyDiagnostics(),
                EditorCommandService.unavailable(),
                new FakeDirectUiScheduler(),
                stateDir,
                0,
                McpHttpServer.DEFAULT_REQUESTS_PER_MINUTE,
                false,
                UserFileAccessService.unavailable(),
                McpHttpServer.DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES,
                ObjectMirrorRelationService.unavailable(),
                ArtMeshMirrorService.unavailable(),
                AutoMeshAlgorithmRegistry.unavailable(),
                MeshEditService.unavailable(),
                eventBus,
                true,
                16);

        final McpHttpServer server = McpServerLauncher.start(deps);
        try {
            final Path instanceFile =
                    stateDir.resolve(McpInstanceRegistry.INSTANCES_DIR_NAME).resolve(server.instanceId() + ".json");
            final Map<String, ?> before = Json.parseObject(Files.readAllBytes(instanceFile));
            @SuppressWarnings("unchecked")
            final Map<String, ?> docBefore = (Map<String, ?>) before.get("activeDocument");
            assertEquals("doc-1", docBefore.get("documentId"));
            assertEquals("Initial.cmo3", docBefore.get("name"));

            // Switch active document and fire ProjectDocumentLifecycleEvent.After
            final DocumentSnapshot switchedDoc = new DocumentSnapshot(
                    "doc-2",
                    "Switched.cmo3",
                    "models/Switched.cmo3",
                    Optional.empty(),
                    Optional.empty(),
                    DocumentKind.MODEL,
                    Optional.empty(),
                    Optional.empty());
            fakeServices.cubism.document(switchedDoc);
            eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                    true,
                    Optional.of("doc-2"),
                    Optional.of(DocumentKind.MODEL)));

            final Map<String, ?> after = Json.parseObject(Files.readAllBytes(instanceFile));
            @SuppressWarnings("unchecked")
            final Map<String, ?> docAfter = (Map<String, ?>) after.get("activeDocument");
            assertEquals("doc-2", docAfter.get("documentId"));
            assertEquals("Switched.cmo3", docAfter.get("name"));
            assertEquals("models/Switched.cmo3", docAfter.get("relativePath"));
        } finally {
            server.close();
        }
    }

    private static McpHttpServer startServer(
            final Path stateDir, final int preferredPort, final boolean autoPortFallback, final int maxPortProbeCount)
            throws IOException {
        final McpHttpServerTestFixtures.FakeReadServices reads = new McpHttpServerTestFixtures.FakeReadServices();
        final McpServerLauncher.Dependencies deps = new McpServerLauncher.Dependencies(
                        new McpHttpServerTestFixtures.CapturingLogger(),
                        new McpHttpServerTestFixtures.MutableObjects(),
                        reads.hierarchy,
                        reads.selection,
                        reads.read,
                        reads.clipMasks,
                        reads.cubism,
                        CubismHistory.unavailable(),
                        WorkspaceService.unavailable(),
                        WorkspaceLayoutService.unavailable(),
                        McpServerLauncher.Dependencies.emptyDiagnostics(),
                        EditorCommandService.unavailable(),
                        new FakeDirectUiScheduler(),
                        stateDir,
                        preferredPort,
                        McpHttpServer.DEFAULT_REQUESTS_PER_MINUTE,
                        false,
                        UserFileAccessService.unavailable(),
                        McpHttpServer.DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES)
                .withPortFallback(autoPortFallback, maxPortProbeCount);
        return McpServerLauncher.start(deps);
    }
}
