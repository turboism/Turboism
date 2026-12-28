package dev.turboism.plugin.mcp.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpPromptCatalog;
import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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

    @Test
    void preCommitCancellationBeforeHostSubmissionIsNotCachedAndCanBeRetried() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<Runnable> queued = new AtomicReference<>();
        final CountDownLatch scheduled = new CountDownLatch(1);
        final AtomicBoolean directNext = new AtomicBoolean();
        final UiScheduler scheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                if (directNext.get()) {
                    work.run();
                } else {
                    queued.set(work);
                    scheduled.countDown();
                }
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                throw new UnsupportedOperationException();
            }
        };
        final McpRequestRegistry requests = new McpRequestRegistry();
        final McpExecutionBridge execution = new McpExecutionBridge(scheduler);
        final McpProtocol protocol = uiWriteProtocol(
                requests, execution, args -> toolResult(Map.of("ok", true, "seq", calls.incrementAndGet()), false));

        final ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            final Future<McpProtocol.Outcome> first =
                    pool.submit(() -> protocol.handle(toolCall(71, WRITE_TOOL, Map.of("a", 1)), "s-cancel"));
            assertTrue(scheduled.await(5, TimeUnit.SECONDS));
            assertTrue(requests.cancel("s-cancel", 71));

            final McpProtocol.Outcome cancelledOutcome = first.get(5, TimeUnit.SECONDS);
            final Map<?, ?> cancelledStructured = structured(cancelledOutcome);
            assertEquals(false, cancelledStructured.get("ok"));
            final Map<?, ?> cancelledError = assertInstanceOf(Map.class, cancelledStructured.get("error"));
            assertEquals("CANCELLED", cancelledError.get("code"));

            // Running the stale queued task must be a no-op because it was cancelled pre-commit.
            queued.get().run();
            assertEquals(0, calls.get());
            assertEquals(0, requests.completedCount("s-cancel"));

            // Retrying with the same id executes cleanly.
            directNext.set(true);
            final McpProtocol.Outcome retried = protocol.handle(toolCall(71, WRITE_TOOL, Map.of("a", 1)), "s-cancel");
            assertEquals(1, calls.get());
            assertEquals(true, structured(retried).get("ok"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void postCommitCancellationCachesUnknownOutcomeForWaitersAndBlocksRetry() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch committed = new CountDownLatch(1);
        final CountDownLatch releaseThrow = new CountDownLatch(1);
        final McpRequestRegistry requests = new McpRequestRegistry();
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());
        final McpProtocol protocol = protocol(
                requests,
                args -> {
                    // Simulate a host write committed via the UI bridge, followed by a post-commit
                    // CancellationException.
                    execution.ui(() -> {
                        calls.incrementAndGet();
                        return "committed";
                    });
                    committed.countDown();
                    try {
                        assertTrue(releaseThrow.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                    throw new CancellationException("cancelled after commit");
                },
                args -> toolResult(Map.of("ok", true), false));

        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Map<String, Object> req = toolCall(72, WRITE_TOOL, Map.of("a", 1));
            final Future<McpProtocol.Outcome> primary = pool.submit(() -> protocol.handle(req, "s-post"));
            assertTrue(committed.await(5, TimeUnit.SECONDS));

            final Future<McpProtocol.Outcome> waiter = pool.submit(() -> protocol.handle(req, "s-post"));
            releaseThrow.countDown();

            final McpProtocol.Outcome primaryOutcome = primary.get(5, TimeUnit.SECONDS);
            final McpProtocol.Outcome waiterOutcome = waiter.get(5, TimeUnit.SECONDS);

            for (McpProtocol.Outcome outcome : List.of(primaryOutcome, waiterOutcome)) {
                final Map<?, ?> body = structured(outcome);
                assertEquals(false, body.get("ok"));
                assertEquals("OUTCOME_UNKNOWN", body.get("outcome"));
                assertEquals(false, body.get("retryable"));
                final Map<?, ?> error = assertInstanceOf(Map.class, body.get("error"));
                assertEquals("OUTCOME_UNKNOWN", error.get("code"));
            }

            // A subsequent retry with the same id replays OUTCOME_UNKNOWN and MUST NOT re-execute the write.
            final McpProtocol.Outcome retry = protocol.handle(req, "s-post");
            assertEquals(1, calls.get());
            assertEquals("OUTCOME_UNKNOWN", structured(retry).get("outcome"));
            assertEquals(false, structured(retry).get("retryable"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void unsolicitedDirectCancellationCachesNonRetryableReceiptAndBlocksRetry() {
        final AtomicInteger calls = new AtomicInteger();
        final McpProtocol protocol = protocol(
                new McpRequestRegistry(),
                args -> {
                    calls.incrementAndGet();
                    throw new CancellationException("unsolicited");
                },
                args -> toolResult(Map.of("ok", true), false));

        final Map<String, Object> req = toolCall(73, WRITE_TOOL, Map.of("a", 1));
        final McpProtocol.Outcome first = protocol.handle(req, "s-direct");
        assertEquals(1, calls.get());
        assertEquals("OUTCOME_UNKNOWN", structured(first).get("outcome"));
        assertEquals(false, structured(first).get("retryable"));
        final Map<?, ?> error = assertInstanceOf(Map.class, structured(first).get("error"));
        assertEquals("CANCELLED", error.get("code"));

        final McpProtocol.Outcome retry = protocol.handle(req, "s-direct");
        assertEquals(1, calls.get());
        assertEquals(structured(first), structured(retry));
    }

    @Test
    void inFlightWaiterTimesOutBoundedWithoutAbortingUnderlyingWrite() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final McpRequestRegistry requests = new McpRequestRegistry(
                Clock.systemUTC(), 16, 64 * 1024, 1024 * 1024, Duration.ofMinutes(30), Duration.ofMillis(100));
        final McpProtocol protocol = protocol(
                requests,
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
            final Map<String, Object> req = toolCall("bounded-wait", WRITE_TOOL, Map.of("a", 9));
            final Future<McpProtocol.Outcome> primary = pool.submit(() -> protocol.handle(req, "s-wait"));
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            final McpProtocol.Outcome timedOut = protocol.handle(req, "s-wait");
            final Map<?, ?> error = assertInstanceOf(Map.class, timedOut.body().get("error"));
            assertEquals(-32000, ((Number) error.get("code")).intValue());
            final Map<?, ?> data = assertInstanceOf(Map.class, error.get("data"));
            assertEquals("REQUEST_IN_FLIGHT", data.get("code"));
            assertEquals(true, data.get("retryWithSameId"));

            // Underlying write was not aborted and still completes normally.
            release.countDown();
            final McpProtocol.Outcome primaryOutcome = primary.get(5, TimeUnit.SECONDS);
            assertEquals(true, structured(primaryOutcome).get("ok"));
            assertEquals(1, calls.get());

            // Subsequent retry recovers the cached receipt with 1 total write.
            final McpProtocol.Outcome replay = protocol.handle(req, "s-wait");
            assertEquals(1, calls.get());
            assertEquals(structured(primaryOutcome), structured(replay));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void interruptedInFlightWaiterDoesNotAbortUnderlyingWrite() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final McpRequestRegistry requests = new McpRequestRegistry();
        final McpProtocol protocol = protocol(
                requests,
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
            final Map<String, Object> req = toolCall("interrupt-wait", WRITE_TOOL, Map.of("a", 3));
            final Future<McpProtocol.Outcome> primary = pool.submit(() -> protocol.handle(req, "s-int"));
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            final AtomicReference<McpProtocol.Outcome> waiterOutcome = new AtomicReference<>();
            final AtomicBoolean interruptPreserved = new AtomicBoolean();
            final Thread waiterThread = new Thread(() -> {
                waiterOutcome.set(protocol.handle(req, "s-int"));
                interruptPreserved.set(Thread.currentThread().isInterrupted());
            });
            waiterThread.start();
            // Wait until waiter enters inFlight wait, then interrupt it.
            Thread.sleep(50L);
            waiterThread.interrupt();
            waiterThread.join(5_000);
            assertFalse(waiterThread.isAlive());
            assertTrue(interruptPreserved.get());
            final Map<?, ?> error =
                    assertInstanceOf(Map.class, waiterOutcome.get().body().get("error"));
            final Map<?, ?> data = assertInstanceOf(Map.class, error.get("data"));
            assertEquals("REQUEST_IN_FLIGHT", data.get("code"));

            release.countDown();
            final McpProtocol.Outcome primaryOutcome = primary.get(5, TimeUnit.SECONDS);
            assertEquals(true, structured(primaryOutcome).get("ok"));
            assertEquals(1, calls.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void dropSessionClearsActiveTokensAndFailsPendingInFlightWaiters() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final McpRequestRegistry requests = new McpRequestRegistry();
        final McpProtocol protocol = protocol(
                requests,
                args -> {
                    entered.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return toolResult(Map.of("ok", true), false);
                },
                args -> toolResult(Map.of("ok", true), false));

        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Map<String, Object> req = toolCall("drop-1", WRITE_TOOL, Map.of("a", 1));
            final Future<McpProtocol.Outcome> primary = pool.submit(() -> protocol.handle(req, "s-drop"));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(1, requests.activeCount("s-drop"));
            assertEquals(1, requests.inFlightCount("s-drop"));

            final Future<McpProtocol.Outcome> waiter = pool.submit(() -> protocol.handle(req, "s-drop"));
            Thread.sleep(50L);

            requests.dropSession("s-drop");
            assertEquals(0, requests.activeCount("s-drop"));
            assertEquals(0, requests.inFlightCount("s-drop"));

            final McpProtocol.Outcome waiterOutcome = waiter.get(5, TimeUnit.SECONDS);
            final Map<?, ?> error =
                    assertInstanceOf(Map.class, waiterOutcome.body().get("error"));
            assertEquals(-32000, ((Number) error.get("code")).intValue());
            final Map<?, ?> data = assertInstanceOf(Map.class, error.get("data"));
            assertEquals("SESSION_CLOSED", data.get("code"));

            release.countDown();
            primary.get(5, TimeUnit.SECONDS);
            assertEquals(0, requests.completedCount("s-drop"));
            assertEquals(0, requests.activeCount("s-drop"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void normalizesEquivalentJsonNumericRepresentationsAndResponseId() {
        final AtomicInteger calls = new AtomicInteger();
        final McpProtocol protocol = numericWriteProtocol(
                new McpRequestRegistry(),
                args -> toolResult(Map.of("ok", true, "seq", calls.incrementAndGet()), false));

        final Map<String, Object> firstArgs = Map.of(
                "a", new BigDecimal("1.0"),
                "d", new BigDecimal("0.50"),
                "z", -0.0d);
        final Map<String, Object> secondArgs = Map.of("a", 1, "d", 0.5d, "z", 0L);

        final McpProtocol.Outcome first =
                protocol.handle(toolCall(new BigDecimal("42.0"), WRITE_TOOL, firstArgs), "s-num");
        final McpProtocol.Outcome replay = protocol.handle(toolCall(42, WRITE_TOOL, secondArgs), "s-num");

        assertEquals(1, calls.get());
        assertEquals(42L, first.body().get("id"));
        assertEquals(42L, replay.body().get("id"));
        assertEquals(structured(first), structured(replay));
        assertTrue(Json.stringify(replay.body()).contains("\"id\":42,"));
    }

    private static McpProtocol uiWriteProtocol(
            final McpRequestRegistry requests,
            final McpExecutionBridge execution,
            final McpRegisteredTool.Handler writeHandler) {
        final Map<String, Object> writeInput = Map.of(
                "type", "object", "properties", Map.of("a", Map.of("type", "integer")), "additionalProperties", false);
        final Map<String, Object> outputSchema = Map.of("type", "object", "additionalProperties", true);
        final McpRegisteredTool writeTool = McpRegisteredTool.typed(
                Map.of(
                        "name", WRITE_TOOL,
                        "title", "Test UI Write",
                        "description", "Synthetic UI write tool",
                        "inputSchema", writeInput,
                        "outputSchema", outputSchema),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                false,
                McpVersionSupport.unscoped(),
                execution,
                writeHandler);
        return McpProtocol.forCatalogs(
                McpToolCatalog.of(List.of(writeTool)),
                McpResourceCatalog.empty(),
                McpPromptCatalog.defaults(),
                requests);
    }

    private static McpProtocol numericWriteProtocol(
            final McpRequestRegistry requests, final McpRegisteredTool.Handler writeHandler) {
        final McpExecutionBridge execution = new McpExecutionBridge(FakeDirectUiScheduler.direct());
        final Map<String, Object> writeInput = Map.of(
                "type",
                "object",
                "properties",
                Map.of(
                        "a", Map.of("type", "number"),
                        "d", Map.of("type", "number"),
                        "z", Map.of("type", "number")),
                "additionalProperties",
                false);
        final Map<String, Object> outputSchema = Map.of("type", "object", "additionalProperties", true);
        final McpRegisteredTool writeTool = McpRegisteredTool.typed(
                Map.of(
                        "name", WRITE_TOOL,
                        "title", "Test Numeric Write",
                        "description", "Synthetic numeric write tool",
                        "inputSchema", writeInput,
                        "outputSchema", outputSchema),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.unscoped(),
                execution,
                writeHandler);
        return McpProtocol.forCatalogs(
                McpToolCatalog.of(List.of(writeTool)),
                McpResourceCatalog.empty(),
                McpPromptCatalog.defaults(),
                requests);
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
