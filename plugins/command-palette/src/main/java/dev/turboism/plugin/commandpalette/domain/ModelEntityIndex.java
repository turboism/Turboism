package dev.turboism.plugin.commandpalette.domain;

import dev.turboism.sdk.plugin.CancellationToken;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskSubmission;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Event-driven, lazy cache of active model entities for the Command Palette.
 *
 * <p>Stores only immutable {@link CommandMatcher.Entry} value records — never host model, document,
 * or Swing references. Refreshes on demand only when marked dirty by lifecycle events or when the
 * palette opens after invalidation, with zero timers or background polling threads.
 */
public final class ModelEntityIndex {

    private static final String REFRESH_TASK_ID_PREFIX = "command-palette.model-entity-index.";

    private final Object lock = new Object();
    private final AtomicLong generation = new AtomicLong();
    private final AtomicBoolean refreshInFlight = new AtomicBoolean();
    private final AtomicLong taskSequence = new AtomicLong();
    private volatile boolean dirty = true;
    private volatile CommandCatalog.ModelEntitySnapshot cached = CommandCatalog.ModelEntitySnapshot.NO_MODEL;

    /** Marks the cached index dirty so the next read refreshes from the active document. */
    public void invalidate() {
        synchronized (lock) {
            generation.incrementAndGet();
            dirty = true;
        }
    }

    /** Clears all cached entries and resets active-model status (called on document close or teardown). */
    public void clear() {
        synchronized (lock) {
            generation.incrementAndGet();
            cached = CommandCatalog.ModelEntitySnapshot.NO_MODEL;
            dirty = true;
        }
    }

    /**
     * Reports whether the index will rebuild on the next {@link #entries(PluginContext)} call.
     *
     * @return {@code true} if dirty
     */
    public boolean isDirty() {
        return dirty;
    }

    /**
     * Returns the monotonic invalidation generation counter for this index.
     *
     * @return current generation
     */
    public long generation() {
        return generation.get();
    }

    /**
     * Returns the currently cached model entity snapshot without blocking or querying host services.
     *
     * @return last cached immutable snapshot
     */
    public CommandCatalog.ModelEntitySnapshot cachedSnapshot() {
        return cached;
    }

    /** Returns the last cached active-model availability status without querying host services. */
    CommandCatalog.ModelEntityStatus status() {
        return cached.status();
    }

    /**
     * Reports whether the last cached snapshot observed an active modeling document.
     *
     * @return {@code true} if an active model was observed
     */
    public boolean hasActiveModel() {
        return cached.hasActiveModel();
    }

    /**
     * Returns the current model entity entries, rebuilding from {@code context} only when dirty.
     *
     * @param context plugin context used to query model objects and parameters
     * @return immutable list of model entity palette entries
     */
    public List<CommandMatcher.Entry> entries(final PluginContext context) {
        return snapshot(context).entries();
    }

    /**
     * Returns the current model entity snapshot, rebuilding from {@code context} only when dirty.
     *
     * @param context plugin context used to query model objects and parameters
     * @return immutable snapshot of model entity entries and active-model availability
     */
    public CommandCatalog.ModelEntitySnapshot snapshot(final PluginContext context) {
        Objects.requireNonNull(context, "context");
        if (!dirty) {
            return cached;
        }
        synchronized (lock) {
            if (!dirty) {
                return cached;
            }
            final long targetGeneration = generation.get();
            final CommandCatalog.ModelEntitySnapshot rebuilt = CommandCatalog.modelEntitySnapshot(context);
            if (generation.get() == targetGeneration) {
                cached = rebuilt;
                dirty = false;
                return rebuilt;
            }
            return cached;
        }
    }

    /**
     * Submits a single-flight one-shot background rebuild via {@link PluginTaskScheduler} when this
     * index is dirty and the scheduler is available. Results whose generation was invalidated by
     * {@link #invalidate()} or {@link #clear()} while in flight are discarded.
     *
     * @param context plugin context providing host services and task scheduler
     * @param onRefreshed optional callback invoked after a fresh snapshot is committed
     * @return {@code true} if a rebuild task was submitted or is already in flight, {@code false}
     *     when clean, when the scheduler is unavailable, or when submission was rejected
     */
    public boolean refreshAsync(final PluginContext context, final Runnable onRefreshed) {
        Objects.requireNonNull(context, "context");
        if (!dirty) {
            return false;
        }
        final PluginTaskScheduler scheduler = context.tasks();
        if (scheduler == null || !scheduler.isAvailable()) {
            return false;
        }
        if (!refreshInFlight.compareAndSet(false, true)) {
            return true;
        }
        final long targetGeneration = generation.get();
        final TaskId taskId = new TaskId(REFRESH_TASK_ID_PREFIX + taskSequence.incrementAndGet());
        final PluginTaskRequest request = new PluginTaskRequest(
                taskId,
                PluginTaskKind.COMPUTE,
                PluginTaskPriority.NORMAL,
                cancellationToken -> runAsyncRefresh(context, targetGeneration, cancellationToken, onRefreshed));
        final TaskSubmission submission;
        try {
            submission = scheduler.submit(request);
        } catch (RuntimeException failure) {
            refreshInFlight.set(false);
            return false;
        }
        if (submission == null || !submission.accepted()) {
            refreshInFlight.set(false);
            return false;
        }
        return true;
    }

    private void runAsyncRefresh(
            final PluginContext context,
            final long targetGeneration,
            final CancellationToken cancellationToken,
            final Runnable onRefreshed) {
        boolean applied = false;
        try {
            if (cancellationToken.isCancellationRequested() || generation.get() != targetGeneration) {
                return;
            }
            final CommandCatalog.ModelEntitySnapshot rebuilt = CommandCatalog.modelEntitySnapshot(context);
            if (cancellationToken.isCancellationRequested()) {
                return;
            }
            synchronized (lock) {
                if (generation.get() == targetGeneration) {
                    cached = rebuilt;
                    dirty = false;
                    applied = true;
                }
            }
        } finally {
            refreshInFlight.set(false);
        }
        if (applied && onRefreshed != null) {
            onRefreshed.run();
        }
    }
}
