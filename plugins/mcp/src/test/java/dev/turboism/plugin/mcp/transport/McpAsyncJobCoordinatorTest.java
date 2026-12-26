package dev.turboism.plugin.mcp.transport;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.support.McpWriteResults;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class McpAsyncJobCoordinatorTest {

    @Test
    void resultAwaitsOutsideLockAndWakesWhenJobCompletes() throws Exception {
        final Object lock = new Object();
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final ExecutorService caller = Executors.newSingleThreadExecutor();
        try (McpAsyncJobCoordinator<TestJob> coordinator =
                new McpAsyncJobCoordinator<>(lock, worker, event -> {}, McpAsyncJobCoordinatorTest::formatJob)) {
            final var key = new McpAsyncJobCoordinator.JobKey("session-a", "op-1");
            final TestJob job = new TestJob(key);
            coordinator.put(key, job);

            final CountDownLatch started = new CountDownLatch(1);
            final Future<Map<String, Object>> resultFuture =
                    caller.submit(() -> McpRequestRegistry.inSession("session-a", () -> {
                        started.countDown();
                        return coordinator.result(Map.of("operationId", "op-1", "awaitTimeoutMs", 5_000));
                    }));

            assertTrue(started.await(2, TimeUnit.SECONDS));
            // Wait until the caller thread has entered McpJobAwait.await and attached its completion dependent.
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (job.completed.getNumberOfDependents() == 0 && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertTrue(job.completed.getNumberOfDependents() > 0, "result() should attach completion listener");

            // Acquiring the shared lock while result() is awaiting proves the lock is NOT held across
            // McpJobAwait.await.
            synchronized (lock) {
                job.outcome = "APPLIED";
                job.completedAt = "2026-12-25T00:00:00Z";
                job.completed.complete(null);
            }

            final Map<String, Object> envelope = resultFuture.get(5, TimeUnit.SECONDS);
            final Map<?, ?> payload = structured(envelope);
            assertEquals("op-1", payload.get("operationId"));
            assertEquals("APPLIED", payload.get("outcome"));
            assertNotNull(payload.get("completedAt"));
        } finally {
            caller.shutdownNow();
            worker.shutdownNow();
        }
    }

    @Test
    void resultAndCancelReturnExpectedErrorEnvelopes() {
        final Object lock = new Object();
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final McpAsyncJobCoordinator<TestJob> coordinator =
                new McpAsyncJobCoordinator<>(lock, worker, event -> {}, McpAsyncJobCoordinatorTest::formatJob);
        try {
            final Map<?, ?> invalidTimeout = McpRequestRegistry.inSession(
                    "session-a",
                    () -> structured(coordinator.result(Map.of("operationId", "op-1", "awaitTimeoutMs", -1))));
            assertEquals(false, invalidTimeout.get("ok"));
            assertEquals("INVALID_ARGUMENT", invalidTimeout.get("error"));

            final Map<?, ?> missingResult = McpRequestRegistry.inSession(
                    "session-a", () -> structured(coordinator.result(Map.of("operationId", "missing"))));
            assertEquals(false, missingResult.get("ok"));
            assertEquals("NOT_FOUND", missingResult.get("error"));

            final Map<?, ?> missingCancel = McpRequestRegistry.inSession(
                    "session-a", () -> structured(coordinator.cancel(Map.of("operationId", "missing"))));
            assertEquals(false, missingCancel.get("ok"));
            assertEquals("NOT_FOUND", missingCancel.get("error"));

            final var runningKey = new McpAsyncJobCoordinator.JobKey("session-a", "op-running");
            final TestJob runningJob = new TestJob(runningKey);
            coordinator.put(runningKey, runningJob);

            final var doneKey = new McpAsyncJobCoordinator.JobKey("session-a", "op-done");
            final TestJob doneJob = new TestJob(doneKey);
            doneJob.completedAt = "2026-12-25T00:00:00Z";
            doneJob.completed.complete(null);
            coordinator.put(doneKey, doneJob);

            final Map<?, ?> cancelled = McpRequestRegistry.inSession(
                    "session-a", () -> structured(coordinator.cancel(Map.of("operationId", "op-running"))));
            assertEquals(true, cancelled.get("cancelRequested"));
            assertTrue(runningJob.isCancelRequested());

            final Map<?, ?> alreadyDone = McpRequestRegistry.inSession(
                    "session-a", () -> structured(coordinator.cancel(Map.of("operationId", "op-done"))));
            assertEquals(false, alreadyDone.get("cancelRequested"));
            assertFalse(doneJob.isCancelRequested());

            coordinator.close();

            final Map<?, ?> closedResult = McpRequestRegistry.inSession(
                    "session-a", () -> structured(coordinator.result(Map.of("operationId", "op-running"))));
            assertEquals("UNAVAILABLE", closedResult.get("error"));

            final Map<?, ?> closedCancel = McpRequestRegistry.inSession(
                    "session-a", () -> structured(coordinator.cancel(Map.of("operationId", "op-running"))));
            assertEquals("UNAVAILABLE", closedCancel.get("error"));
        } finally {
            coordinator.close();
        }
    }

    @Test
    void dropSessionAndCloseRunCallbacksCompleteFuturesAndShutdownWorker() {
        final Object lock = new Object();
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final List<String> droppedSessions = new ArrayList<>();
        final AtomicInteger closeCallbacks = new AtomicInteger();

        final McpAsyncJobCoordinator<TestJob> coordinator = new McpAsyncJobCoordinator<>(
                lock,
                worker,
                event -> {},
                McpAsyncJobCoordinatorTest::formatJob,
                droppedSessions::add,
                closeCallbacks::incrementAndGet);
        try {
            final var s1Key = new McpAsyncJobCoordinator.JobKey("s1", "op-1");
            final var s2Key = new McpAsyncJobCoordinator.JobKey("s2", "op-2");
            final TestJob s1Job = new TestJob(s1Key);
            final TestJob s2Job = new TestJob(s2Key);
            coordinator.put(s1Key, s1Job);
            coordinator.put(s2Key, s2Job);

            coordinator.dropSession("s1");

            assertEquals(List.of("s1"), droppedSessions);
            assertNull(coordinator.get(s1Key));
            assertTrue(s1Job.isCancelRequested());
            assertTrue(s1Job.completed().isDone());
            assertTrue(coordinator.isStopped(s1Key, s1Job));

            assertEquals(s2Job, coordinator.get(s2Key));
            assertFalse(s2Job.isCancelRequested());
            assertFalse(s2Job.completed().isDone());
            assertFalse(coordinator.isStopped(s2Key, s2Job));

            coordinator.close();
            coordinator.close();

            assertEquals(1, closeCallbacks.get());
            assertTrue(coordinator.isClosed());
            assertTrue(s2Job.isCancelRequested());
            assertTrue(s2Job.completed().isDone());
            assertTrue(worker.isShutdown());
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void emitJobEventIsolatesObserverFailuresAndSkipsBlankSessions() {
        final Object lock = new Object();
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final List<McpJobEvent> delivered = new ArrayList<>();
        try (McpAsyncJobCoordinator<TestJob> coordinator = new McpAsyncJobCoordinator<>(
                lock,
                worker,
                event -> {
                    delivered.add(event);
                    throw new IllegalStateException("listener boom");
                },
                McpAsyncJobCoordinatorTest::formatJob)) {
            assertDoesNotThrow(() -> coordinator.emitJobEvent(null));
            assertDoesNotThrow(() ->
                    coordinator.emitJobEvent(new McpJobEvent("   ", "atlas.apply", "op-0", "APPLIED", "OK", true)));
            assertTrue(delivered.isEmpty());

            final McpJobEvent valid = new McpJobEvent("session-a", "atlas.apply", "op-1", "APPLIED", "OK", true);
            assertDoesNotThrow(() -> coordinator.emitJobEvent(valid));
            assertEquals(List.of(valid), delivered);
        }
    }

    private static Map<String, Object> formatJob(final TestJob job) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("operationId", job.key.id());
        out.put("outcome", job.outcome);
        out.put("completedAt", job.completedAt);
        out.put("cancelRequested", job.cancelRequested);
        return McpWriteResults.envelope(out);
    }

    private static Map<?, ?> structured(final Map<String, Object> envelope) {
        return (Map<?, ?>) envelope.get("structuredContent");
    }

    private static final class TestJob implements McpAsyncJobState {
        final McpAsyncJobCoordinator.JobKey key;
        final CompletableFuture<Void> completed = new CompletableFuture<>();
        String outcome = "RUNNING";
        String completedAt;
        boolean cancelRequested;

        TestJob(final McpAsyncJobCoordinator.JobKey key) {
            this.key = key;
        }

        @Override
        public CompletableFuture<Void> completed() {
            return completed;
        }

        @Override
        public boolean isCompleted() {
            return completedAt != null;
        }

        @Override
        public boolean isCancelRequested() {
            return cancelRequested;
        }

        @Override
        public void requestCancel() {
            cancelRequested = true;
        }
    }
}
