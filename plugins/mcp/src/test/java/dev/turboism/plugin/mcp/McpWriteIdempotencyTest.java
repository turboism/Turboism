package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.json.Json;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpWriteIdempotencyTest {

    private static final String WRITE_TOOL = "turboism.test.write";
    private static final String READ_TOOL = "turboism.test.read";

    @Test
    void replaysCompletedWriteOutcomeWithoutReexecutingTool() {
        final AtomicInteger calls = new AtomicInteger();
        final McpProtocol protocol = protocol(
                new McpRequestRegistry(),
                args -> toolResult(Map.of("ok", true, "seq", calls.incrementAndGet(), "args", args), false),
                args -> toolResult(Map.of("ok", true), false));

        final Map<String, Object> firstArgs = new LinkedHashMap<>();
        firstArgs.put("a", 1);
        firstArgs.put("b", "x");
        final Map<String, Object> reorderedArgs = new LinkedHashMap<>();
        reorderedArgs.put("b", "x");
        reorderedArgs.put("a", 1);

        final McpProtocol.Outcome first = protocol.handle(toolCall(42, WRITE_TOOL, firstArgs), "session-1");
        final McpProtocol.Outcome replay = protocol.handle(toolCall(42L, WRITE_TOOL, reorderedArgs), "session-1");

        assertEquals(200, first.status());
        assertEquals(200, replay.status());
        assertEquals(1, calls.get());
        assertEquals(structured(first), structured(replay));
        assertEquals(1, ((Number) structured(replay).get("seq")).intValue());
    }

    @Test
    void replaysCompletedBusinessFailureOutcomeWithoutReexecutingTool() {
        final AtomicInteger calls = new AtomicInteger();
        final McpProtocol protocol = protocol(
                new McpRequestRegistry(),
                args -> toolResult(
                        Map.of(
                                "ok",
                                false,
                                "seq",
                                calls.incrementAndGet(),
                                "error",
                                Map.of("code", "STALE_STATE", "message", "revision mismatch")),
                        true),
                args -> toolResult(Map.of("ok", true), false));

        final McpProtocol.Outcome first = protocol.handle(toolCall("w-err", WRITE_TOOL, Map.of("a", 1)), "session-1");
        final McpProtocol.Outcome replay = protocol.handle(toolCall("w-err", WRITE_TOOL, Map.of("a", 1)), "session-1");

        assertEquals(1, calls.get());
        assertEquals(structured(first), structured(replay));
        assertEquals(false, structured(replay).get("ok"));
    }

    @Test
    void concurrentDuplicateWriteAwaitsInFlightAndSharesOutcome() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final McpProtocol protocol = protocol(
                new McpRequestRegistry(),
                args -> {
                    final int seq = calls.incrementAndGet();
                    entered.countDown();
                    try {
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                    return toolResult(Map.of("ok", true, "seq", seq), false);
                },
                args -> toolResult(Map.of("ok", true), false));

        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Map<String, Object> request = toolCall("in-flight-1", WRITE_TOOL, Map.of("a", 7));
            final Future<McpProtocol.Outcome> first = pool.submit(() -> protocol.handle(request, "session-1"));
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            final Future<McpProtocol.Outcome> second = pool.submit(() -> protocol.handle(request, "session-1"));
            release.countDown();

            final McpProtocol.Outcome firstOutcome = first.get(5, TimeUnit.SECONDS);
            final McpProtocol.Outcome secondOutcome = second.get(5, TimeUnit.SECONDS);
            assertEquals(1, calls.get());
            assertEquals(structured(firstOutcome), structured(secondOutcome));
            assertEquals(1, ((Number) structured(secondOutcome).get("seq")).intValue());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void conflictingPayloadWithSameRequestIdReturnsIdempotencyConflict() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final McpProtocol protocol = protocol(
                new McpRequestRegistry(),
                args -> {
                    final int seq = calls.incrementAndGet();
                    entered.countDown();
                    try {
                        assertTrue(release.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                    return toolResult(Map.of("ok", true, "seq", seq), false);
                },
                args -> toolResult(Map.of("ok", true), false));

        final ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            final Future<McpProtocol.Outcome> first =
                    pool.submit(() -> protocol.handle(toolCall(99, WRITE_TOOL, Map.of("a", 1)), "session-1"));
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            // Conflict while in-flight.
            final McpProtocol.Outcome inFlightConflict =
                    protocol.handle(toolCall(99, WRITE_TOOL, Map.of("a", 2)), "session-1");
            assertIdempotencyConflict(inFlightConflict);

            release.countDown();
            final McpProtocol.Outcome completed = first.get(5, TimeUnit.SECONDS);
            assertEquals(true, structured(completed).get("ok"));

            // Conflict after completion.
            final McpProtocol.Outcome completedConflict =
                    protocol.handle(toolCall(99, WRITE_TOOL, Map.of("a", 3)), "session-1");
            assertIdempotencyConflict(completedConflict);
            assertEquals(1, calls.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void readOnlyToolsNeverReturnStaleCachedSnapshots() {
        final AtomicInteger readCalls = new AtomicInteger();
        final McpProtocol protocol = protocol(
                new McpRequestRegistry(),
                args -> toolResult(Map.of("ok", true), false),
                args -> toolResult(Map.of("ok", true, "snapshot", readCalls.incrementAndGet()), false));

        final McpProtocol.Outcome first = protocol.handle(toolCall(7, READ_TOOL, Map.of()), "session-1");
        final McpProtocol.Outcome second = protocol.handle(toolCall(7, READ_TOOL, Map.of()), "session-1");

        assertEquals(2, readCalls.get());
        assertEquals(1, ((Number) structured(first).get("snapshot")).intValue());
        assertEquals(2, ((Number) structured(second).get("snapshot")).intValue());
    }

    @Test
    void preExecutionSchemaFailuresAreNotCached() {
        final AtomicInteger calls = new AtomicInteger();
        final McpProtocol protocol = protocol(
                new McpRequestRegistry(),
                args -> toolResult(Map.of("ok", true, "seq", calls.incrementAndGet()), false),
                args -> toolResult(Map.of("ok", true), false));

        // Missing required integer property "a" -> SchemaMismatch (-32602), not cached.
        final McpProtocol.Outcome rejected = protocol.handle(toolCall(11, WRITE_TOOL, Map.of("a", "bad")), "session-1");
        final Map<?, ?> error = assertInstanceOf(Map.class, rejected.body().get("error"));
        assertEquals(-32602, ((Number) error.get("code")).intValue());
        assertEquals(0, calls.get());

        // Retrying with the same id and valid arguments succeeds.
        final McpProtocol.Outcome accepted = protocol.handle(toolCall(11, WRITE_TOOL, Map.of("a", 5)), "session-1");
        assertEquals(1, calls.get());
        assertEquals(true, structured(accepted).get("ok"));
    }

    @Test
    void sessionsAreStrictlyIsolated() {
        final AtomicInteger calls = new AtomicInteger();
        final McpProtocol protocol = protocol(
                new McpRequestRegistry(),
                args -> toolResult(Map.of("ok", true, "seq", calls.incrementAndGet()), false),
                args -> toolResult(Map.of("ok", true), false));

        final McpProtocol.Outcome a = protocol.handle(toolCall("same-id", WRITE_TOOL, Map.of("a", 1)), "session-a");
        final McpProtocol.Outcome b = protocol.handle(toolCall("same-id", WRITE_TOOL, Map.of("a", 2)), "session-b");

        assertEquals(2, calls.get());
        assertEquals(1, ((Number) structured(a).get("seq")).intValue());
        assertEquals(2, ((Number) structured(b).get("seq")).intValue());
    }

    @Test
    void evictsLeastRecentlyUsedEntriesWhenOverSessionCapacity() {
        final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        final McpRequestRegistry requests =
                new McpRequestRegistry(clock, 2, 64 * 1024, 1024 * 1024, Duration.ofMinutes(30));
        final AtomicInteger calls = new AtomicInteger();
        final McpProtocol protocol = protocol(
                requests,
                args -> toolResult(Map.of("ok", true, "seq", calls.incrementAndGet()), false),
                args -> toolResult(Map.of("ok", true), false));

        protocol.handle(toolCall(1, WRITE_TOOL, Map.of("a", 1)), "s1");
        protocol.handle(toolCall(2, WRITE_TOOL, Map.of("a", 2)), "s1");
        // Access 1 so 2 becomes least recently used.
        final McpProtocol.Outcome replay1 = protocol.handle(toolCall(1, WRITE_TOOL, Map.of("a", 1)), "s1");
        assertEquals(1, ((Number) structured(replay1).get("seq")).intValue());
        assertEquals(2, calls.get());

        // Inserting 3 evicts 2.
        protocol.handle(toolCall(3, WRITE_TOOL, Map.of("a", 3)), "s1");
        assertEquals(3, calls.get());
        assertEquals(2, requests.completedCount("s1"));

        // 1 is still cached; 2 was evicted so it executes again.
        assertEquals(
                1,
                ((Number) structured(protocol.handle(toolCall(1, WRITE_TOOL, Map.of("a", 1)), "s1"))
                                .get("seq"))
                        .intValue());
        assertEquals(3, calls.get());

        final McpProtocol.Outcome reexecuted2 = protocol.handle(toolCall(2, WRITE_TOOL, Map.of("a", 2)), "s1");
        assertEquals(4, calls.get());
        assertEquals(4, ((Number) structured(reexecuted2).get("seq")).intValue());
    }

    @Test
    void expiresCompletedEntriesLazilyUsingInjectedClock() {
        final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        final McpRequestRegistry requests =
                new McpRequestRegistry(clock, 16, 64 * 1024, 1024 * 1024, Duration.ofMinutes(5));
        final AtomicInteger calls = new AtomicInteger();
        final McpProtocol protocol = protocol(
                requests,
                args -> toolResult(Map.of("ok", true, "seq", calls.incrementAndGet()), false),
                args -> toolResult(Map.of("ok", true), false));

        protocol.handle(toolCall(1, WRITE_TOOL, Map.of("a", 1)), "s1");
        assertEquals(1, requests.completedCount("s1"));

        clock.advance(Duration.ofMinutes(4));
        final McpProtocol.Outcome stillCached = protocol.handle(toolCall(1, WRITE_TOOL, Map.of("a", 1)), "s1");
        assertEquals(1, calls.get());
        assertEquals(1, ((Number) structured(stillCached).get("seq")).intValue());

        clock.advance(Duration.ofMinutes(2));
        assertEquals(0, requests.completedCount("s1"));

        final McpProtocol.Outcome fresh = protocol.handle(toolCall(1, WRITE_TOOL, Map.of("a", 1)), "s1");
        assertEquals(2, calls.get());
        assertEquals(2, ((Number) structured(fresh).get("seq")).intValue());
    }

    @Test
    void degradesOversizedResponseWhileReturningFullOutcomeToOriginalCaller() {
        final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        final McpRequestRegistry requests = new McpRequestRegistry(clock, 16, 256, 8192, Duration.ofMinutes(30));
        final AtomicInteger calls = new AtomicInteger();
        final String largePayload = "x".repeat(2048);
        final McpProtocol protocol = protocol(
                requests,
                args -> toolResult(Map.of("ok", true, "seq", calls.incrementAndGet(), "blob", largePayload), false),
                args -> toolResult(Map.of("ok", true), false));

        final McpProtocol.Outcome original = protocol.handle(toolCall(50, WRITE_TOOL, Map.of("a", 1)), "s1");
        assertEquals(1, calls.get());
        assertEquals(largePayload, structured(original).get("blob"));
        assertTrue(requests.completedBytes("s1") < largePayload.length());

        final McpProtocol.Outcome replay = protocol.handle(toolCall(50, WRITE_TOOL, Map.of("a", 1)), "s1");
        assertEquals(1, calls.get());
        final Map<?, ?> degraded = structured(replay);
        assertEquals(false, degraded.get("ok"));
        assertEquals(true, degraded.get("replayed"));
        assertEquals(false, degraded.get("replayable"));
        assertEquals(true, degraded.get("originalOk"));
        final Map<?, ?> error = assertInstanceOf(Map.class, degraded.get("error"));
        assertEquals("REPLAY_PAYLOAD_TOO_LARGE", error.get("code"));
    }

    @Test
    void sessionExpiryCallbackDropsRequestRegistryCache() {
        final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        final McpRequestRegistry requests = new McpRequestRegistry(clock);
        final McpSessionRegistry sessions =
                new McpSessionRegistry(Duration.ofMinutes(10), clock, requests::dropSession);
        final McpProtocol protocol = protocol(
                requests, args -> toolResult(Map.of("ok", true), false), args -> toolResult(Map.of("ok", true), false));

        final McpSessionRegistry.Session session = sessions.create(McpProtocol.VERSION);
        protocol.handle(toolCall(1, WRITE_TOOL, Map.of("a", 1)), session.id());
        assertEquals(1, requests.completedCount(session.id()));

        clock.advance(Duration.ofMinutes(11));
        assertFalse(sessions.find(session.id()).isPresent());
        assertEquals(0, requests.completedCount(session.id()));
    }

    private static void assertIdempotencyConflict(final McpProtocol.Outcome outcome) {
        assertEquals(200, outcome.status());
        final Map<?, ?> error = assertInstanceOf(Map.class, outcome.body().get("error"));
        assertEquals(-32602, ((Number) error.get("code")).intValue());
        final Map<?, ?> data = assertInstanceOf(Map.class, error.get("data"));
        assertEquals("IDEMPOTENCY_CONFLICT", data.get("code"));
        assertTrue(data.get("recovery") instanceof String recovery && !recovery.isBlank());
    }

    private static McpProtocol protocol(
            final McpRequestRegistry requests,
            final McpRegisteredTool.Handler writeHandler,
            final McpRegisteredTool.Handler readHandler) {
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());
        final Map<String, Object> writeInput = Map.of(
                "type",
                "object",
                "properties",
                Map.of("a", Map.of("type", "integer"), "b", Map.of("type", "string")),
                "additionalProperties",
                false);
        final Map<String, Object> outputSchema = Map.of("type", "object", "additionalProperties", true);
        final McpRegisteredTool writeTool = McpRegisteredTool.typed(
                Map.of(
                        "name", WRITE_TOOL,
                        "title", "Test Write",
                        "description", "Synthetic write tool",
                        "inputSchema", writeInput,
                        "outputSchema", outputSchema),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.unscoped(),
                execution,
                writeHandler);
        final McpRegisteredTool readTool = McpRegisteredTool.typed(
                Map.of(
                        "name",
                        READ_TOOL,
                        "title",
                        "Test Read",
                        "description",
                        "Synthetic read tool",
                        "inputSchema",
                        Map.of("type", "object"),
                        "outputSchema",
                        outputSchema),
                McpOperationEffect.READ,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.unscoped(),
                execution,
                readHandler);
        return McpProtocol.forCatalogs(
                McpToolCatalog.of(List.of(writeTool, readTool)),
                McpResourceCatalog.empty(),
                McpPromptCatalog.defaults(),
                requests);
    }

    private static Map<String, Object> toolCall(final Object id, final String name, final Map<String, Object> args) {
        return Map.of(
                "jsonrpc", "2.0", "id", id, "method", "tools/call", "params", Map.of("name", name, "arguments", args));
    }

    private static Map<String, Object> toolResult(final Map<String, Object> structured, final boolean isError) {
        return Map.of(
                "content", List.of(Map.of("type", "text", "text", Json.stringify(structured))),
                "structuredContent", structured,
                "isError", isError);
    }

    private static Map<?, ?> structured(final McpProtocol.Outcome outcome) {
        final Map<?, ?> result = assertInstanceOf(Map.class, outcome.body().get("result"));
        return assertInstanceOf(Map.class, result.get("structuredContent"));
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        private MutableClock(final Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        private void advance(final Duration delta) {
            current.updateAndGet(now -> now.plus(delta));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
