package dev.turboism.adapter.cubism.command.export;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Shared internal helper encapsulating event-driven four-phase lifecycle publication, per-coordinator
 * reentrant thread-scope tracking, file-name sanitization, and optional text normalization.
 *
 * <p>Used by {@link ImportLifecycleCoordinator} and
 * {@code dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator} so both coordinators
 * share a single implementation of synchronous {@code BeforeVeto} short-circuiting, synchronous
 * {@code Before} publication, and asynchronous {@code On}/{@code After} settlement without
 * duplicating state-machine or sanitization code.</p>
 *
 * @param <D> immutable lifecycle descriptor type
 * @param <V> cancellable {@code BeforeVeto} event type
 */
public final class FourPhaseLifecycleSupport<D, V extends TurboismEvent & CancellableEvent> implements AutoCloseable {

    private final ActiveScope activeScope;
    private final boolean detachedBeforePublished;
    private final Class<V> beforeVetoType;
    private final Function<D, RuntimeEventBroker.CancellableCallback> beforeVetoCallbackFactory;
    private final Function<D, ? extends TurboismEvent> beforeEventFactory;
    private final Function<D, ? extends TurboismEvent> onEventFactory;
    private final AfterEventFactory<D> afterEventFactory;
    private volatile RuntimeEventBroker eventBroker;

    /**
     * Creates a four-phase lifecycle helper bound to an independent {@link ActiveScope}.
     *
     * @param activeScope coordinator-owned reentrant thread-scope tracker
     * @param detachedBeforePublished value of {@code beforePublished} returned by {@link #begin}
     *     when no event broker is attached
     * @param beforeVetoType synchronous {@code BeforeVeto} event class
     * @param beforeVetoCallbackFactory opens a scoped {@code BeforeVeto} callback for a descriptor
     * @param beforeEventFactory constructs the synchronous {@code Before} event
     * @param onEventFactory constructs the asynchronous {@code On} event
     * @param afterEventFactory constructs the asynchronous {@code After} event
     */
    public FourPhaseLifecycleSupport(
            final ActiveScope activeScope,
            final boolean detachedBeforePublished,
            final Class<V> beforeVetoType,
            final Function<D, RuntimeEventBroker.CancellableCallback> beforeVetoCallbackFactory,
            final Function<D, ? extends TurboismEvent> beforeEventFactory,
            final Function<D, ? extends TurboismEvent> onEventFactory,
            final AfterEventFactory<D> afterEventFactory) {
        this.activeScope = Objects.requireNonNull(activeScope, "activeScope");
        this.detachedBeforePublished = detachedBeforePublished;
        this.beforeVetoType = Objects.requireNonNull(beforeVetoType, "beforeVetoType");
        this.beforeVetoCallbackFactory = Objects.requireNonNull(beforeVetoCallbackFactory, "beforeVetoCallbackFactory");
        this.beforeEventFactory = Objects.requireNonNull(beforeEventFactory, "beforeEventFactory");
        this.onEventFactory = Objects.requireNonNull(onEventFactory, "onEventFactory");
        this.afterEventFactory = Objects.requireNonNull(afterEventFactory, "afterEventFactory");
    }

    /**
     * Attaches the session event broker used to publish lifecycle events.
     *
     * @param broker runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        this.eventBroker = Objects.requireNonNull(broker, "broker");
    }

    /** Releases the attached session event broker. */
    @Override
    public void close() {
        eventBroker = null;
    }

    /**
     * Runs the synchronous {@code BeforeVeto} check and, if permitted, publishes {@code Before}
     * synchronously on the calling thread.
     *
     * @param descriptor immutable, sanitized lifecycle descriptor
     * @return invocation state tracking veto and settlement status
     */
    public InvocationState<D> begin(final D descriptor) {
        final D checked = Objects.requireNonNull(descriptor, "descriptor");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return new InvocationState<>(checked, Optional.empty(), detachedBeforePublished);
        }
        final Optional<String> veto = publishBeforeVeto(broker, checked);
        if (veto.isPresent()) {
            return new InvocationState<>(checked, veto, false);
        }
        publishBeforeSafely(broker, checked);
        return new InvocationState<>(checked, Optional.empty(), true);
    }

    /**
     * Runs only the synchronous {@code BeforeVeto} check without immediately publishing
     * {@code Before}.
     *
     * @param descriptor immutable, sanitized lifecycle descriptor
     * @return invocation state tracking veto, activation, and settlement status
     */
    public InvocationState<D> beginDeferred(final D descriptor) {
        final D checked = Objects.requireNonNull(descriptor, "descriptor");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return new InvocationState<>(checked, Optional.empty(), false);
        }
        final Optional<String> veto = publishBeforeVeto(broker, checked);
        return new InvocationState<>(checked, veto, false);
    }

    /**
     * Idempotently publishes {@code Before} for a deferred invocation state returned by
     * {@link #beginDeferred}.
     *
     * @param state deferred invocation state to activate
     * @return {@code true} if this call transitioned the invocation to the activated state
     */
    public boolean activateBefore(final InvocationState<D> state) {
        if (state == null || state.isCancelled() || state.isSettled() || !state.tryMarkBeforePublished()) {
            return false;
        }
        final RuntimeEventBroker broker = eventBroker;
        if (broker != null) {
            publishBeforeSafely(broker, state.descriptor());
        }
        return true;
    }

    /**
     * Settles one permitted invocation, publishing {@code On} (when {@code succeeded} is
     * {@code true}) followed by {@code After}.
     *
     * @param state invocation state returned by {@link #begin} or {@link #beginDeferred}
     * @param succeeded whether the operation completed successfully
     * @param failureSummary optional bounded failure summary when {@code succeeded} is {@code false}
     * @param descriptorResolver resolves the final settled descriptor from the base descriptor
     */
    public void complete(
            final InvocationState<D> state,
            final boolean succeeded,
            final Optional<String> failureSummary,
            final UnaryOperator<D> descriptorResolver) {
        if (state == null || state.isCancelled() || !state.isBeforePublished() || !state.tryMarkSettled()) {
            return;
        }
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        final D settledDescriptor =
                Objects.requireNonNull(descriptorResolver.apply(state.descriptor()), "settledDescriptor");
        final Optional<String> normalizedFailure = succeeded ? Optional.empty() : normalizeOptionalText(failureSummary);
        try {
            if (succeeded) {
                broker.publishRuntime(onEventFactory.apply(settledDescriptor));
            }
            broker.publishRuntime(afterEventFactory.create(settledDescriptor, succeeded, normalizedFailure));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Event publication failures must never alter the host operation outcome.
        }
    }

    /**
     * Returns whether this coordinator's lifecycle scope is currently active on the calling thread.
     *
     * @return {@code true} when an outer entry point already owns lifecycle publication
     */
    public boolean isActiveOnCurrentThread() {
        return activeScope.isActiveOnCurrentThread();
    }

    /**
     * Runs {@code action} while marking the current thread as active in this coordinator's scope.
     *
     * @param <T> result type
     * @param action action to run
     * @return result of {@code action}
     */
    public <T> T runWithinActiveScope(final Supplier<T> action) {
        return activeScope.runWithinActiveScope(action);
    }

    /**
     * Adapts a scoped {@link CancellableEvent} callback to {@link RuntimeEventBroker.CancellableCallback}.
     *
     * @param eventSupplier supplies the cancellable event while the callback scope is open
     * @param closer closes the callback scope after delivery
     * @return broker cancellable callback adapter
     */
    public static RuntimeEventBroker.CancellableCallback cancellableCallback(
            final Supplier<? extends CancellableEvent> eventSupplier, final Runnable closer) {
        Objects.requireNonNull(eventSupplier, "eventSupplier");
        Objects.requireNonNull(closer, "closer");
        return new RuntimeEventBroker.CancellableCallback() {
            @Override
            public CancellableEvent event() {
                return eventSupplier.get();
            }

            @Override
            public void close() {
                closer.run();
            }
        };
    }

    /**
     * Extracts a privacy-safe base file name from a {@link Path}, stripping all directory segments.
     *
     * @param path candidate file path
     * @return sanitized base file name, or empty when absent or blank
     */
    public static Optional<String> sanitizeFileName(final Path path) {
        if (path == null) {
            return Optional.empty();
        }
        final Path fileName = path.getFileName();
        return fileName == null ? Optional.empty() : sanitizeFileName(fileName.toString());
    }

    /**
     * Extracts a privacy-safe base file name from a {@link File}, stripping all directory segments.
     *
     * @param file candidate file
     * @return sanitized base file name, or empty when absent or blank
     */
    public static Optional<String> sanitizeFileName(final File file) {
        if (file == null) {
            return Optional.empty();
        }
        return sanitizeFileName(file.getName());
    }

    /**
     * Extracts a privacy-safe base file name from a raw name or path string.
     *
     * @param rawName raw file name or path string
     * @return sanitized base file name, or empty when null or blank
     */
    public static Optional<String> sanitizeFileName(final String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return Optional.empty();
        }
        final int slash = Math.max(rawName.lastIndexOf('/'), rawName.lastIndexOf('\\'));
        final String base = (slash >= 0 ? rawName.substring(slash + 1) : rawName).trim();
        return base.isEmpty() ? Optional.empty() : Optional.of(base);
    }

    /**
     * Normalizes optional text to empty when null or blank.
     *
     * @param value optional text value
     * @return trimmed non-blank optional text, or empty
     */
    public static Optional<String> normalizeOptionalText(final Optional<String> value) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        final String text = value.get().trim();
        return text.isEmpty() ? Optional.empty() : Optional.of(text);
    }

    /**
     * Normalizes a nullable string to a trimmed non-blank {@link Optional}.
     *
     * @param value nullable string value
     * @return trimmed non-blank optional text, or empty
     */
    public static Optional<String> optionalText(final String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value.trim());
    }

    private Optional<String> publishBeforeVeto(final RuntimeEventBroker broker, final D descriptor) {
        return broker.publishRuntimeCancellableScoped(
                beforeVetoType, () -> beforeVetoCallbackFactory.apply(descriptor));
    }

    private void publishBeforeSafely(final RuntimeEventBroker broker, final D descriptor) {
        try {
            broker.publishRuntimeSync(beforeEventFactory.apply(descriptor));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Observational Before failures must not abort a permitted operation.
        }
    }

    /**
     * Factory for constructing asynchronous {@code After} lifecycle settlement events.
     *
     * @param <D> immutable lifecycle descriptor type
     */
    @FunctionalInterface
    public interface AfterEventFactory<D> {
        /**
         * Creates an {@code After} lifecycle event.
         *
         * @param descriptor final settled descriptor
         * @param succeeded whether the operation succeeded
         * @param failureSummary normalized failure summary when {@code succeeded} is {@code false}
         * @return the {@code After} event instance
         */
        TurboismEvent create(D descriptor, boolean succeeded, Optional<String> failureSummary);
    }

    /**
     * Per-coordinator reentrant thread-scope tracker backed by an isolated {@link ThreadLocal}.
     *
     * <p>Each coordinator type must instantiate its own {@code ActiveScope} so interleaved or nested
     * import and export operations on the same thread do not interfere with each other.</p>
     */
    public static final class ActiveScope {
        private final ThreadLocal<Integer> activeDepth = ThreadLocal.withInitial(() -> 0);

        /** Creates a new isolated thread-scope tracker. */
        public ActiveScope() {}

        /**
         * Returns whether this scope is currently active on the calling thread.
         *
         * @return {@code true} when nesting depth on the current thread is positive
         */
        public boolean isActiveOnCurrentThread() {
            final Integer depth = activeDepth.get();
            final boolean active = depth != null && depth > 0;
            if (!active) {
                activeDepth.remove();
            }
            return active;
        }

        /**
         * Executes {@code action} with this scope's nesting depth incremented on the current thread.
         *
         * @param <T> result type
         * @param action action to run
         * @return result of {@code action}
         */
        public <T> T runWithinActiveScope(final Supplier<T> action) {
            Objects.requireNonNull(action, "action");
            final int next = activeDepth.get() + 1;
            activeDepth.set(next);
            try {
                return action.get();
            } finally {
                final int remaining = activeDepth.get() - 1;
                if (remaining <= 0) {
                    activeDepth.remove();
                } else {
                    activeDepth.set(remaining);
                }
            }
        }
    }

    /**
     * Shared atomic state backing a coordinator's invocation handle.
     *
     * @param <D> immutable lifecycle descriptor type
     */
    public static final class InvocationState<D> {
        private final D descriptor;
        private final Optional<String> cancellationReason;
        private final AtomicBoolean beforePublished;
        private final AtomicBoolean settled = new AtomicBoolean();

        private InvocationState(
                final D descriptor, final Optional<String> cancellationReason, final boolean beforePublished) {
            this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
            this.cancellationReason = Objects.requireNonNull(cancellationReason, "cancellationReason");
            this.beforePublished = new AtomicBoolean(beforePublished);
        }

        /**
         * Returns the descriptor published for this invocation.
         *
         * @return immutable descriptor
         */
        public D descriptor() {
            return descriptor;
        }

        /**
         * Returns whether {@code BeforeVeto} cancelled this invocation.
         *
         * @return {@code true} when cancelled
         */
        public boolean isCancelled() {
            return cancellationReason.isPresent();
        }

        /**
         * Returns whether {@code Before} has been published or activated for this invocation.
         *
         * @return {@code true} when {@code Before} was published
         */
        public boolean isBeforePublished() {
            return beforePublished.get();
        }

        /**
         * Returns the first cancellation reason recorded during {@code BeforeVeto}, if any.
         *
         * @return optional cancellation reason
         */
        public Optional<String> cancellationReason() {
            return cancellationReason;
        }

        private boolean isSettled() {
            return settled.get();
        }

        private boolean tryMarkBeforePublished() {
            return beforePublished.compareAndSet(false, true);
        }

        private boolean tryMarkSettled() {
            return settled.compareAndSet(false, true);
        }
    }
}
