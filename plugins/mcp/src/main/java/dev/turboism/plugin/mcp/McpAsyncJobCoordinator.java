package dev.turboism.plugin.mcp;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Composition-based lifecycle coordinator for event-driven asynchronous MCP job domains.
 *
 * <p>Encapsulates safe job-event emission, two-phase lock-free result awaiting via
 * {@link McpJobAwait}, cancellation marking, session cleanup, and resource shutdown while
 * synchronizing on the owning domain's monitor.
 */
final class McpAsyncJobCoordinator<J extends McpAsyncJobState> implements AutoCloseable {

    record JobKey(String session, String id) {}

    private final Object lock;
    private final ExecutorService worker;
    private final Consumer<McpJobEvent> jobObserver;
    private final Function<J, Map<String, Object>> output;
    private final Consumer<String> onDropSession;
    private final Runnable onClose;
    private final Map<JobKey, J> jobs = new HashMap<>();
    private boolean closed;

    McpAsyncJobCoordinator(
            final Object lock,
            final ExecutorService worker,
            final Consumer<McpJobEvent> jobObserver,
            final Function<J, Map<String, Object>> output) {
        this(lock, worker, jobObserver, output, session -> {}, () -> {});
    }

    McpAsyncJobCoordinator(
            final Object lock,
            final ExecutorService worker,
            final Consumer<McpJobEvent> jobObserver,
            final Function<J, Map<String, Object>> output,
            final Consumer<String> onDropSession,
            final Runnable onClose) {
        this.lock = Objects.requireNonNull(lock, "lock");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.jobObserver = Objects.requireNonNull(jobObserver, "jobObserver");
        this.output = Objects.requireNonNull(output, "output");
        this.onDropSession = Objects.requireNonNull(onDropSession, "onDropSession");
        this.onClose = Objects.requireNonNull(onClose, "onClose");
    }

    boolean isClosed() {
        synchronized (lock) {
            return closed;
        }
    }

    J get(final JobKey key) {
        synchronized (lock) {
            return jobs.get(key);
        }
    }

    void put(final JobKey key, final J job) {
        synchronized (lock) {
            jobs.put(key, job);
        }
    }

    boolean isStopped(final JobKey key, final J job) {
        synchronized (lock) {
            return closed || job.isCancelRequested() || jobs.get(key) != job;
        }
    }

    long sessionJobCount(final String session) {
        synchronized (lock) {
            return McpWriteResults.sessionEntryCount(jobs, JobKey::session, session);
        }
    }

    void execute(final Runnable task) {
        worker.execute(task);
    }

    void emitJobEvent(final McpJobEvent event) {
        if (event == null || event.sessionId().isBlank()) return;
        try {
            jobObserver.accept(event);
        } catch (RuntimeException ignored) {
            // Never let notification listeners disrupt async job completion.
        }
    }

    Map<String, Object> result(final Map<String, Object> args) {
        final int awaitTimeoutMs;
        try {
            awaitTimeoutMs = McpJobAwait.parseTimeoutMs(args);
        } catch (IllegalArgumentException invalid) {
            return error("INVALID_ARGUMENT");
        }
        final JobKey key = new JobKey(McpRequestRegistry.currentSessionId(), (String) args.get("operationId"));
        final CompletableFuture<Void> completion;
        synchronized (lock) {
            if (closed) return error("UNAVAILABLE");
            final J job = jobs.get(key);
            if (job == null) return error("NOT_FOUND");
            completion = job.completed();
            if (awaitTimeoutMs <= 0 || completion.isDone()) {
                return output.apply(job);
            }
        }
        McpJobAwait.await(completion, awaitTimeoutMs);
        synchronized (lock) {
            if (closed) return error("UNAVAILABLE");
            final J current = jobs.get(key);
            return current == null ? error("NOT_FOUND") : output.apply(current);
        }
    }

    Map<String, Object> cancel(final Map<String, Object> args) {
        synchronized (lock) {
            if (closed) return error("UNAVAILABLE");
            final J job = jobs.get(new JobKey(McpRequestRegistry.currentSessionId(), (String) args.get("operationId")));
            if (job == null) return error("NOT_FOUND");
            if (!job.isCompleted()) {
                job.requestCancel();
            }
            return output.apply(job);
        }
    }

    void dropSession(final String session) {
        synchronized (lock) {
            onDropSession.accept(session);
            jobs.entrySet().removeIf(entry -> {
                if (!entry.getKey().session().equals(session)) return false;
                entry.getValue().requestCancel();
                entry.getValue().completed().complete(null);
                return true;
            });
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            if (closed) return;
            closed = true;
            onClose.run();
            jobs.values().forEach(job -> {
                job.requestCancel();
                job.completed().complete(null);
            });
            worker.shutdown();
        }
    }

    private static Map<String, Object> error(final String code) {
        return McpWriteResults.envelope(Map.of("ok", false, "error", code));
    }
}
