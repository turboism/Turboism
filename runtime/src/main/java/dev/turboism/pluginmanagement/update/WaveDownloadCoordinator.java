package dev.turboism.pluginmanagement.update;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/** Bounded parallel download wave executor with cancellation and temp-file cleanup on abort. */
public final class WaveDownloadCoordinator {

    private WaveDownloadCoordinator() {}

    /**
     * Executes a wave of downloads on {@code executor}, cancelling controls and cleaning up partial results
     * if interrupted or aborted.
     *
     * @param items planned wave items
     * @param controls parallel cancellation controls matching {@code items}
     * @param worker per-item download worker
     * @param canceller cancellation callback for each control
     * @param cleanup cleanup callback for any late-finishing aborted item
     * @param executor bounded download executor
     * @param <T> input item type
     * @param <C> cancellation control type
     * @param <R> result type
     * @return ordered wave results, or empty list on interruption/failure
     */
    public static <T, C, R> List<R> executeWave(
            final List<T> items,
            final List<C> controls,
            final BiFunction<T, C, R> worker,
            final Consumer<C> canceller,
            final Consumer<R> cleanup,
            final Executor executor) {
        final List<CompletableFuture<R>> tasks = new ArrayList<>(items.size());
        try {
            if (items.size() == 1) {
                return List.of(worker.apply(items.get(0), controls.get(0)));
            }
            for (int i = 0; i < items.size(); i++) {
                final T item = items.get(i);
                final C control = controls.get(i);
                tasks.add(CompletableFuture.supplyAsync(() -> worker.apply(item, control), executor));
            }
            CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).get();
            final List<R> results = new ArrayList<>(tasks.size());
            for (CompletableFuture<R> task : tasks) {
                results.add(task.join());
            }
            return results;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            abortTasks(controls, tasks, canceller, cleanup);
            return List.of();
        } catch (ExecutionException | RuntimeException failure) {
            abortTasks(controls, tasks, canceller, cleanup);
            return List.of();
        }
    }

    /**
     * Deletes a temporary file if non-null, swallowing cleanup I/O failures.
     *
     * @param tempFile nullable path to delete
     */
    public static void deleteTempFileQuietly(final Path tempFile) {
        if (tempFile != null) {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException ignored) {
                // Best-effort cleanup of temp artifact.
            }
        }
    }

    private static <C, R> void abortTasks(
            final List<C> controls,
            final List<CompletableFuture<R>> tasks,
            final Consumer<C> canceller,
            final Consumer<R> cleanup) {
        for (C control : controls) {
            canceller.accept(control);
        }
        for (CompletableFuture<R> task : tasks) {
            task.cancel(true);
            task.whenComplete((result, error) -> {
                if (result != null) {
                    cleanup.accept(result);
                }
            });
        }
    }
}
