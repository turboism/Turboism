package dev.turboism.plugin.modeltemplateworkbench.ui;

import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.ui.UiScheduler;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * Package-private event-driven async coordinator for {@link ModelTemplateWorkbenchDialog}.
 *
 * <p>Owns the dialog's single-thread daemon worker, monotonic generation tokens for catalog and
 * preview cancellation, lifecycle-fenced EDT dispatch via {@link UiScheduler}, and self-mutation
 * coalescing so dialog-initiated mutations do not trigger duplicate catalog scans.</p>
 */
final class TemplateWorkbenchAsyncCoordinator {

    private final UiScheduler uiScheduler;
    private final BooleanSupplier generationActive;
    private final BooleanSupplier dialogDisplayable;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "model-template-workbench-worker");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicLong catalogGeneration = new AtomicLong();
    private final AtomicLong previewGeneration = new AtomicLong();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicInteger pendingAsyncTasks = new AtomicInteger(0);

    private final Object mutationLock = new Object();
    private final Map<ModelTemplateLifecycleEvent.Operation, Integer> inFlightSelfMutations =
            new EnumMap<>(ModelTemplateLifecycleEvent.Operation.class);
    private final Map<ModelTemplateLifecycleEvent.Operation, Integer> consumedInFlightSelfEvents =
            new EnumMap<>(ModelTemplateLifecycleEvent.Operation.class);
    private final List<PendingSelfMutation> pendingSelfMutations = new ArrayList<>();

    TemplateWorkbenchAsyncCoordinator(
            final UiScheduler uiScheduler,
            final BooleanSupplier generationActive,
            final BooleanSupplier dialogDisplayable) {
        this.uiScheduler = Objects.requireNonNull(uiScheduler, "uiScheduler");
        this.generationActive = Objects.requireNonNull(generationActive, "generationActive");
        this.dialogDisplayable = Objects.requireNonNull(dialogDisplayable, "dialogDisplayable");
    }

    long nextCatalogGeneration() {
        previewGeneration.incrementAndGet();
        return catalogGeneration.incrementAndGet();
    }

    boolean isCurrentCatalogGeneration(final long generation) {
        return catalogGeneration.get() == generation;
    }

    long nextPreviewGeneration() {
        return previewGeneration.incrementAndGet();
    }

    void cancelPendingPreview() {
        previewGeneration.incrementAndGet();
    }

    boolean isCurrentPreviewGeneration(final long generation) {
        return previewGeneration.get() == generation;
    }

    boolean hasPendingAsyncWorkForTest() {
        return pendingAsyncTasks.get() > 0;
    }

    CompletableFuture<Void> drainWorkerForTest() {
        final CompletableFuture<Void> barrier = new CompletableFuture<>();
        if (closed.get() || worker.isShutdown()) {
            barrier.complete(null);
            return barrier;
        }
        try {
            worker.execute(() -> barrier.complete(null));
        } catch (final RejectedExecutionException ignored) {
            barrier.complete(null);
        }
        return barrier;
    }

    void closeAndCancelWork() {
        if (closed.compareAndSet(false, true)) {
            catalogGeneration.incrementAndGet();
            previewGeneration.incrementAndGet();
            worker.shutdownNow();
            synchronized (mutationLock) {
                inFlightSelfMutations.clear();
                consumedInFlightSelfEvents.clear();
                pendingSelfMutations.clear();
            }
        }
    }

    boolean isActive() {
        return !closed.get() && generationActive.getAsBoolean() && dialogDisplayable.getAsBoolean();
    }

    void submitAsyncTask(final Runnable workerTask) {
        if (closed.get() || !generationActive.getAsBoolean() || worker.isShutdown()) {
            return;
        }
        pendingAsyncTasks.incrementAndGet();
        try {
            worker.execute(() -> {
                try {
                    if (closed.get() || !generationActive.getAsBoolean()) {
                        return;
                    }
                    workerTask.run();
                } finally {
                    pendingAsyncTasks.decrementAndGet();
                }
            });
        } catch (final RejectedExecutionException ignored) {
            pendingAsyncTasks.decrementAndGet();
        }
    }

    void dispatchAsyncResult(final Runnable edtTask) {
        if (closed.get() || !generationActive.getAsBoolean()) {
            return;
        }
        pendingAsyncTasks.incrementAndGet();
        try {
            uiScheduler.runOnUiThread(() -> {
                try {
                    if (isActive()) {
                        edtTask.run();
                    }
                } finally {
                    pendingAsyncTasks.decrementAndGet();
                }
            });
        } catch (final RuntimeException ex) {
            pendingAsyncTasks.decrementAndGet();
            throw ex;
        }
    }

    void dispatchIfActive(final Runnable task) {
        if (closed.get() || !generationActive.getAsBoolean()) {
            return;
        }
        uiScheduler.runOnUiThread(() -> {
            if (isActive()) {
                task.run();
            }
        });
    }

    void beginSelfMutation(final ModelTemplateLifecycleEvent.Operation operation) {
        synchronized (mutationLock) {
            inFlightSelfMutations.merge(operation, 1, Integer::sum);
        }
    }

    void endSelfMutation(
            final ModelTemplateLifecycleEvent.Operation operation, final String templateId, final boolean succeeded) {
        synchronized (mutationLock) {
            final int remaining = Math.max(0, inFlightSelfMutations.getOrDefault(operation, 0) - 1);
            if (remaining == 0) {
                inFlightSelfMutations.remove(operation);
            } else {
                inFlightSelfMutations.put(operation, remaining);
            }
            final int consumed = consumedInFlightSelfEvents.getOrDefault(operation, 0);
            if (consumed > 0) {
                if (consumed == 1) {
                    consumedInFlightSelfEvents.remove(operation);
                } else {
                    consumedInFlightSelfEvents.put(operation, consumed - 1);
                }
            } else if (succeeded && templateId != null && !templateId.isBlank()) {
                pendingSelfMutations.add(new PendingSelfMutation(operation, templateId));
            }
        }
    }

    boolean consumeSelfMutationEvent(final ModelTemplateLifecycleEvent.Operation operation, final String templateId) {
        synchronized (mutationLock) {
            if (inFlightSelfMutations.getOrDefault(operation, 0) > 0) {
                consumedInFlightSelfEvents.merge(operation, 1, Integer::sum);
                return true;
            }
            if (templateId != null) {
                for (int i = 0; i < pendingSelfMutations.size(); i++) {
                    final PendingSelfMutation pending = pendingSelfMutations.get(i);
                    if (pending.operation() == operation && templateId.equals(pending.templateId())) {
                        pendingSelfMutations.remove(i);
                        return true;
                    }
                }
            }
            return false;
        }
    }

    void clearPendingSelfMutation(final ModelTemplateLifecycleEvent.Operation operation, final String templateId) {
        if (templateId == null) {
            return;
        }
        synchronized (mutationLock) {
            for (int i = 0; i < pendingSelfMutations.size(); i++) {
                final PendingSelfMutation pending = pendingSelfMutations.get(i);
                if (pending.operation() == operation && templateId.equals(pending.templateId())) {
                    pendingSelfMutations.remove(i);
                    return;
                }
            }
        }
    }

    private record PendingSelfMutation(ModelTemplateLifecycleEvent.Operation operation, String templateId) {}
}
