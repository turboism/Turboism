package dev.turboism.validation;

import dev.turboism.sdk.cubism.event.CubismActivityChangedEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Event-driven active-model readiness gate for real-host validation probes.
 *
 * <p>Subscribes to {@link ProjectDocumentLifecycleEvent.After},
 * {@link ProjectFileLifecycleEvent.After}, and {@link CubismActivityChangedEvent} on the plugin
 * {@link EventBus} before checking {@link PluginContext#cubism()}{@code .activeModel()}, completing
 * a bounded {@link CompletableFuture} without polling loops, timers, or blocking sleeps.</p>
 */
public final class ActiveModelGate {

    private ActiveModelGate() {}

    /**
     * Waits up to {@code timeoutMillis} for an active {@link CubismModel} to become available on
     * the live host.
     *
     * @param context plugin context providing Cubism facade and event bus access
     * @param timeoutMillis maximum wait duration in milliseconds (must be positive)
     * @return the active model when ready within the timeout, or empty on timeout or interruption
     */
    public static Optional<CubismModel> await(final PluginContext context, final long timeoutMillis) {
        Objects.requireNonNull(context, "context");
        if (timeoutMillis <= 0L) {
            throw new IllegalArgumentException("timeoutMillis must be positive");
        }
        final CompletableFuture<CubismModel> ready = new CompletableFuture<>();
        final Runnable probe = () -> tryComplete(context, ready);
        final EventBus eventBus = context.eventBus();
        try (Registration docAfter =
                        eventBus.subscribe(ProjectDocumentLifecycleEvent.After.class, event -> probe.run());
                Registration fileAfter =
                        eventBus.subscribe(ProjectFileLifecycleEvent.After.class, event -> probe.run());
                Registration activity = eventBus.subscribe(CubismActivityChangedEvent.class, event -> probe.run())) {
            probe.run();
            if (ready.isDone()) {
                return Optional.ofNullable(ready.getNow(null));
            }
            return Optional.ofNullable(ready.get(timeoutMillis, TimeUnit.MILLISECONDS));
        } catch (final TimeoutException timeout) {
            return readActiveModel(context);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (final ExecutionException failure) {
            return Optional.empty();
        }
    }

    private static void tryComplete(final PluginContext context, final CompletableFuture<CubismModel> ready) {
        if (ready.isDone()) {
            return;
        }
        readActiveModel(context).ifPresent(ready::complete);
    }

    private static Optional<CubismModel> readActiveModel(final PluginContext context) {
        try {
            if (context.cubism().activeModel().isEmpty()) {
                return Optional.empty();
            }
            return Optional.ofNullable(context.cubism().model().active());
        } catch (final RuntimeException ignored) {
            // Host model facade may still be initializing when early lifecycle events arrive.
            return Optional.empty();
        }
    }
}
