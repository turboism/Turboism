package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TurboismMcpBridgeTest {

    @Test
    void awaitEndpointWakesViaWatchServiceWhenConnectionFileAppears(@TempDir final Path stateDir) throws Exception {
        final CompletableFuture<String> result = CompletableFuture.supplyAsync(() -> {
            try {
                return TurboismMcpBridge.awaitEndpoint(stateDir, Duration.ofSeconds(5));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        });

        // Give WatchService registration a brief moment before creating the connection file.
        final long startNanos = System.nanoTime();
        Thread.sleep(50L);
        Files.writeString(
                stateDir.resolve("mcp-connection.json"),
                "{\"endpoint\":\"http://127.0.0.1:43210/mcp\"}",
                StandardCharsets.UTF_8);

        final String endpoint = result.get(4, TimeUnit.SECONDS);
        assertEquals("http://127.0.0.1:43210/mcp", endpoint);
        assertTrue(
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos) < 2_500L,
                "WatchService wakeup should complete promptly");
    }

    @Test
    void awaitEndpointReturnsImmediatelyWhenFileAlreadyExists(@TempDir final Path stateDir) throws Exception {
        Files.writeString(
                stateDir.resolve("mcp-connection.json"),
                "{\"endpoint\":\"http://127.0.0.1:43211/mcp\"}",
                StandardCharsets.UTF_8);
        assertEquals("http://127.0.0.1:43211/mcp", TurboismMcpBridge.awaitEndpoint(stateDir, Duration.ofSeconds(2)));
    }

    @Test
    void awaitEndpointRespectsBoundedTimeout(@TempDir final Path stateDir) {
        final long startNanos = System.nanoTime();
        assertThrows(
                IllegalStateException.class, () -> TurboismMcpBridge.awaitEndpoint(stateDir, Duration.ofMillis(120)));
        final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        assertTrue(elapsedMs >= 100L && elapsedMs < 2_000L, "expected bounded timeout, elapsed=" + elapsedMs + "ms");
    }

    @Test
    void transportInterruptedErrorProvidesStructuredSameIdRecoveryGuidance() {
        final String payload = TurboismMcpBridge.transportInterruptedError("\"req-9\"", "sess-abc");
        final var parsed = dev.turboism.sdk.json.Json.parseObject(payload.getBytes(StandardCharsets.UTF_8));
        assertEquals("2.0", parsed.get("jsonrpc"));
        assertEquals("req-9", parsed.get("id"));
        final var error = (java.util.Map<?, ?>) parsed.get("error");
        assertEquals(-32000, ((Number) error.get("code")).intValue());
        final var data = (java.util.Map<?, ?>) error.get("data");
        assertEquals("OUTCOME_UNKNOWN", data.get("code"));
        assertEquals(Boolean.TRUE, data.get("retryWithSameId"));
        assertEquals("sess-abc", data.get("sessionId"));
        assertTrue(data.get("recovery") instanceof String recovery && recovery.contains("same id"));
    }

    @Test
    void parseArgumentsSupportsFlagsEnvVarsAndAcpArgOrder(@TempDir final Path stateDir) {
        final Path accessFile = stateDir.resolve("project-access");
        final TurboismMcpBridge.BridgeOptions acpOptions = TurboismMcpBridge.parseArguments(
                new String[] {
                    stateDir.toString(), "--instance", "inst-123", accessFile.toString(), "--portable-tool-names"
                },
                java.util.Map.of());
        assertEquals(stateDir.toAbsolutePath().normalize(), acpOptions.stateDir);
        assertEquals(accessFile, acpOptions.accessFile);
        assertTrue(acpOptions.portableNames);
        assertEquals("inst-123", acpOptions.selector.instance);

        final TurboismMcpBridge.BridgeOptions envOptions = TurboismMcpBridge.parseArguments(
                new String[] {stateDir.toString()},
                java.util.Map.of(
                        "TURBOISM_MCP_PROJECT", "HeroModel",
                        "TURBOISM_MCP_ENDPOINT", "http://127.0.0.1:43125/mcp"));
        assertEquals("HeroModel", envOptions.selector.project);
        assertEquals("http://127.0.0.1:43125/mcp", envOptions.selector.endpoint);

        final TurboismMcpBridge.BridgeOptions overrideOptions = TurboismMcpBridge.parseArguments(
                new String[] {
                    stateDir.toString(),
                    "--project=OverrideModel",
                    "--list-instances",
                    "--tool-shape=grouped",
                    "--tool-scope=modeling",
                    "--strict-scope"
                },
                java.util.Map.of("TURBOISM_MCP_PROJECT", "EnvModel"));
        assertEquals("OverrideModel", overrideOptions.selector.project);
        assertTrue(overrideOptions.listInstances);
        assertEquals("grouped", overrideOptions.toolShape);
        assertEquals("modeling", overrideOptions.toolScope);
        assertTrue(overrideOptions.strictScope);
    }

    @Test
    void endpointValidationAcceptsLoopbackAndRejectsNonLoopback() {
        assertEquals(
                "http://127.0.0.1:43123/mcp", TurboismMcpBridge.validateLoopbackEndpoint("http://127.0.0.1:43123/mcp"));
        assertEquals(
                "http://localhost:43124/mcp", TurboismMcpBridge.validateLoopbackEndpoint("http://localhost:43124/mcp"));
        assertEquals("http://[::1]:43125/mcp", TurboismMcpBridge.validateLoopbackEndpoint("http://[::1]:43125/mcp"));

        assertThrows(
                IllegalArgumentException.class,
                () -> TurboismMcpBridge.validateLoopbackEndpoint("http://192.168.1.5:43123/mcp"));
        assertThrows(
                IllegalArgumentException.class,
                () -> TurboismMcpBridge.validateLoopbackEndpoint("https://127.0.0.1:43123/mcp"));
        assertThrows(
                IllegalArgumentException.class,
                () -> TurboismMcpBridge.validateLoopbackEndpoint("http://127.0.0.1:43123/other"));
        assertThrows(
                IllegalArgumentException.class,
                () -> TurboismMcpBridge.validateLoopbackEndpoint("http://user:pass@127.0.0.1:43123/mcp"));
        assertThrows(
                IllegalArgumentException.class,
                () -> TurboismMcpBridge.validateLoopbackEndpoint("http://127.0.0.1:43123/mcp?foo=bar"));
    }

    @Test
    void multiInstanceRoutingSupportsInstanceProjectLatestActiveAndListInstances(@TempDir final Path stateDir)
            throws Exception {
        final Path instancesDir = Files.createDirectory(stateDir.resolve("instances"));
        final long currentPid = ProcessHandle.current().pid();
        final String startInstant = ProcessHandle.current()
                .info()
                .startInstant()
                .map(java.time.Instant::toString)
                .orElse("");

        final String olderRecord = "{"
                + "\"instanceId\":\"inst-older\","
                + "\"pid\":" + currentPid + ","
                + "\"processStartInstant\":\"" + startInstant + "\","
                + "\"endpoint\":\"http://127.0.0.1:43123/mcp\","
                + "\"port\":43123,"
                + "\"preferredPort\":43123,"
                + "\"portFallback\":false,"
                + "\"startedAt\":\"2026-12-27T01:00:00Z\","
                + "\"lastActiveAt\":\"2026-12-27T01:05:00Z\","
                + "\"activeDocument\":{\"documentId\":\"doc-alpha\",\"name\":\"Alpha.cmo3\",\"relativePath\":\"models/Alpha.cmo3\"}"
                + "}";
        final String newerRecord = "{"
                + "\"instanceId\":\"inst-newer\","
                + "\"pid\":" + currentPid + ","
                + "\"processStartInstant\":\"" + startInstant + "\","
                + "\"endpoint\":\"http://127.0.0.1:43124/mcp\","
                + "\"port\":43124,"
                + "\"preferredPort\":43123,"
                + "\"portFallback\":true,"
                + "\"startedAt\":\"2026-12-27T01:02:00Z\","
                + "\"lastActiveAt\":\"2026-12-27T01:10:00Z\","
                + "\"activeDocument\":{\"documentId\":\"doc-beta\",\"name\":\"Beta.cmo3\",\"relativePath\":\"models/Beta.cmo3\"}"
                + "}";
        final String deadRecord = "{"
                + "\"instanceId\":\"inst-dead\","
                + "\"pid\":99999999,"
                + "\"processStartInstant\":\"2020-01-01T00:00:00Z\","
                + "\"endpoint\":\"http://127.0.0.1:43199/mcp\","
                + "\"port\":43199,"
                + "\"preferredPort\":43123,"
                + "\"portFallback\":true,"
                + "\"startedAt\":\"2020-01-01T00:00:00Z\","
                + "\"lastActiveAt\":\"2020-01-01T00:00:00Z\""
                + "}";

        Files.writeString(instancesDir.resolve("inst-older.json"), olderRecord, StandardCharsets.UTF_8);
        Files.writeString(instancesDir.resolve("inst-newer.json"), newerRecord, StandardCharsets.UTF_8);
        Files.writeString(instancesDir.resolve("inst-dead.json"), deadRecord, StandardCharsets.UTF_8);

        // --list-instances returns only live instances sorted by lastActiveAt desc and reclaims dead file
        final var live = TurboismMcpBridge.discoverLiveInstancesWithFallback(stateDir);
        assertEquals(2, live.size());
        assertEquals("inst-newer", live.get(0).instanceId);
        assertEquals("inst-older", live.get(1).instanceId);
        assertTrue(Files.notExists(instancesDir.resolve("inst-dead.json")));

        final String json = TurboismMcpBridge.formatInstancesJson(live);
        assertTrue(json.contains("\"inst-newer\""));
        assertTrue(json.contains("\"Beta.cmo3\""));

        // Explicit --instance
        assertEquals(
                "http://127.0.0.1:43123/mcp",
                TurboismMcpBridge.awaitEndpoint(
                        stateDir,
                        new TurboismMcpBridge.TargetSelector(null, "inst-older", null),
                        Duration.ofSeconds(2)));

        // Explicit --project by name, relativePath, or documentId
        assertEquals(
                "http://127.0.0.1:43123/mcp",
                TurboismMcpBridge.awaitEndpoint(
                        stateDir, new TurboismMcpBridge.TargetSelector(null, null, "alpha"), Duration.ofSeconds(2)));
        assertEquals(
                "http://127.0.0.1:43124/mcp",
                TurboismMcpBridge.awaitEndpoint(
                        stateDir, new TurboismMcpBridge.TargetSelector(null, null, "doc-beta"), Duration.ofSeconds(2)));

        // Explicit --endpoint wins over discovery
        assertEquals(
                "http://127.0.0.1:43199/mcp",
                TurboismMcpBridge.awaitEndpoint(
                        stateDir,
                        new TurboismMcpBridge.TargetSelector("http://127.0.0.1:43199/mcp", "inst-older", "alpha"),
                        Duration.ofSeconds(2)));

        // Default with multiple live instances routes to latest lastActiveAt
        assertEquals("http://127.0.0.1:43124/mcp", TurboismMcpBridge.awaitEndpoint(stateDir, Duration.ofSeconds(2)));
    }

    @Test
    void awaitEndpointWakesViaWatchServiceWhenInstanceFileAppears(@TempDir final Path stateDir) throws Exception {
        final Path instancesDir = Files.createDirectory(stateDir.resolve("instances"));
        final long currentPid = ProcessHandle.current().pid();
        final String startInstant = ProcessHandle.current()
                .info()
                .startInstant()
                .map(java.time.Instant::toString)
                .orElse("");

        final CompletableFuture<String> result = CompletableFuture.supplyAsync(() -> {
            try {
                return TurboismMcpBridge.awaitEndpoint(
                        stateDir,
                        new TurboismMcpBridge.TargetSelector(null, "inst-watch", null),
                        Duration.ofSeconds(5));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        });

        final long startNanos = System.nanoTime();
        Thread.sleep(50L);
        Files.writeString(
                instancesDir.resolve("inst-watch.json"),
                "{\"instanceId\":\"inst-watch\",\"pid\":"
                        + currentPid
                        + ",\"processStartInstant\":\""
                        + startInstant
                        + "\",\"endpoint\":\"http://127.0.0.1:43255/mcp\",\"port\":43255,"
                        + "\"preferredPort\":43123,\"portFallback\":true,"
                        + "\"startedAt\":\"2026-12-27T01:00:00Z\",\"lastActiveAt\":\"2026-12-27T01:00:00Z\"}",
                StandardCharsets.UTF_8);

        assertEquals("http://127.0.0.1:43255/mcp", result.get(4, TimeUnit.SECONDS));
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos) < 2_500L);
    }

    @Test
    void multiInstanceNoticePreservesBridgeAndCliPrefixes(@TempDir final Path stateDir) throws Exception {
        final Path instancesDir = Files.createDirectory(stateDir.resolve("instances"));
        final long currentPid = ProcessHandle.current().pid();
        final String startInstant = ProcessHandle.current()
                .info()
                .startInstant()
                .map(java.time.Instant::toString)
                .orElse("");

        Files.writeString(
                instancesDir.resolve("inst-1.json"),
                "{\"instanceId\":\"inst-1\",\"pid\":" + currentPid + ",\"processStartInstant\":\"" + startInstant
                        + "\",\"endpoint\":\"http://127.0.0.1:43301/mcp\",\"lastActiveAt\":\"2026-12-27T01:00:00Z\"}",
                StandardCharsets.UTF_8);
        Files.writeString(
                instancesDir.resolve("inst-2.json"),
                "{\"instanceId\":\"inst-2\",\"pid\":" + currentPid + ",\"processStartInstant\":\"" + startInstant
                        + "\",\"endpoint\":\"http://127.0.0.1:43302/mcp\",\"lastActiveAt\":\"2026-12-27T02:00:00Z\"}",
                StandardCharsets.UTF_8);

        final var bridgeBytes = new java.io.ByteArrayOutputStream();
        final String bridgeEndpoint = TurboismMcpBridge.resolveEndpoint(
                stateDir,
                TurboismMcpBridge.TargetSelector.NONE,
                new java.io.PrintStream(bridgeBytes, true, StandardCharsets.UTF_8));
        assertEquals("http://127.0.0.1:43302/mcp", bridgeEndpoint);
        final String bridgeNotice = bridgeBytes.toString(StandardCharsets.UTF_8);
        assertTrue(
                bridgeNotice.startsWith("turboism-mcp-bridge: multiple live Cubism MCP instances detected;"),
                "unexpected bridge notice: " + bridgeNotice);

        final var cliBytes = new java.io.ByteArrayOutputStream();
        final String cliEndpoint = dev.turboism.plugin.mcp.support.McpCallTargetResolver.resolveEndpoint(
                stateDir,
                dev.turboism.plugin.mcp.support.McpCallTargetResolver.TargetSelector.NONE,
                new java.io.PrintStream(cliBytes, true, StandardCharsets.UTF_8));
        assertEquals("http://127.0.0.1:43302/mcp", cliEndpoint);
        final String cliNotice = cliBytes.toString(StandardCharsets.UTF_8);
        assertTrue(
                cliNotice.startsWith("turboism-mcp-call: multiple live Cubism MCP instances detected;"),
                "unexpected cli notice: " + cliNotice);
    }
}
