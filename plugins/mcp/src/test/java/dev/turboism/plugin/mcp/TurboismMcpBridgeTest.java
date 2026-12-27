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
}
