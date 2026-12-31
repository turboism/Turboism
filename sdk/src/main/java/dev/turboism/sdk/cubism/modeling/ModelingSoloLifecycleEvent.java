package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one programmatic modeling-view solo write operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code ModelingSoloService#update(ModelingSoloUpdateRequest)} (including its convenience
 * single-field setters) applies a solo state mutation on the EDT, so a subscriber holding
 * {@code turboism.cubism.modeling-solo.intercept} may call {@link BeforeVeto#cancel(String)} to
 * reject the write before any host solo mutation occurs. {@link Before} is published synchronously
 * once admitted, while {@link On} and {@link After} are asynchronous observations. Only
 * {@code BeforeVeto} can veto.</p>
 *
 * <p>Native Cubism menu or shortcut solo changes are observed post-hoc via
 * {@link ModelingSoloStateChangedEvent} and do not emit synthetic pre-operation phases.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface ModelingSoloLifecycleEvent extends TurboismEvent
        permits ModelingSoloLifecycleEvent.Before,
                ModelingSoloLifecycleEvent.BeforeVeto,
                ModelingSoloLifecycleEvent.On,
                ModelingSoloLifecycleEvent.After {

    /**
     * Returns the modeling solo write operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns an optional human-readable detail summarizing the requested solo update fields.
     *
     * @return the operation detail, empty when not applicable
     */
    Optional<String> detail();

    /** The modeling solo write operation identity. */
    enum Operation {
        /** Applying a multi-field or general batch update via {@code ModelingSoloUpdateRequest}. */
        UPDATE,
        /** Enabling or disabling modeling-view solo mode. */
        SET_ACTIVE,
        /** Replacing the set of solo target object IDs. */
        SET_TARGET_OBJECTS,
        /** Updating the solo mask RGBA color. */
        SET_MASK_COLOR,
        /** Enabling or disabling Cubism 5.3.00+ solo opacity application. */
        SET_APPLY_OPACITY,
        /** Enabling or disabling Cubism 5.3.00+ solo color application. */
        SET_APPLY_COLOR
    }

    /**
     * State published synchronously when an admitted modeling solo write operation starts.
     *
     * @param operation the operation that is starting
     * @param detail optional summary of requested update fields
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<String> detail) implements ModelingSoloLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param detail optional summary of requested update fields
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.modeling-solo.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the modeling solo write before
     * any host solo mutation begins. When vetoed, no {@link Before}, {@link On}, or {@link After}
     * phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ModelingSoloLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<String> detail;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param detail optional summary of requested update fields
         */
        public BeforeVeto(final Operation operation, final Optional<String> detail) {
            this(operation, detail, null);
        }

        private BeforeVeto(
                final Operation operation, final Optional<String> detail, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.detail = requireNonBlankOptional(detail, "detail");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous modeling solo veto.
         *
         * @param operation the operation that is about to run
         * @param detail optional summary of requested update fields
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation, final Optional<String> detail) {
            return new Callback(operation, detail);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<String> detail() {
            return detail;
        }

        @Override
        public void cancel(final String reason) {
            if (callbackScope != null) {
                callbackScope.requireOpen();
            }
            if (cancellationReason != null) {
                return;
            }
            Objects.requireNonNull(reason, "reason");
            if (reason.isBlank()) {
                throw new IllegalArgumentException("reason must not be blank");
            }
            cancellationReason = reason;
        }

        @Override
        public boolean isCancelled() {
            return cancellationReason != null;
        }

        @Override
        public Optional<String> cancellationReason() {
            return Optional.ofNullable(cancellationReason);
        }

        /** One Runtime-owned mutable callback scope. */
        @CubismEditor(from = "5.0.00")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(final Operation operation, final Optional<String> detail) {
                event = new BeforeVeto(operation, detail, scope);
            }

            /**
             * Returns the cancellable event while this callback scope remains open.
             *
             * @return the event
             */
            public BeforeVeto event() {
                scope.requireOpen();
                return event;
            }

            @Override
            public void close() {
                scope.close();
            }
        }

        private static final class CallbackScope {
            private final Thread ownerThread;
            private boolean open = true;

            private CallbackScope(final Thread ownerThread) {
                this.ownerThread = ownerThread;
            }

            private void requireOpen() {
                if (!open || Thread.currentThread() != ownerThread) {
                    throw new IllegalStateException(
                            "Modeling solo before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                open = false;
            }
        }
    }

    /**
     * State published asynchronously once the modeling solo write has been applied by the host.
     *
     * @param operation the operation that ran
     * @param detail optional summary of requested update fields
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, Optional<String> detail) implements ModelingSoloLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param detail optional summary of requested update fields
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Terminal state published asynchronously once the modeling solo write settles.
     *
     * @param operation the operation that settled
     * @param detail optional summary of requested update fields
     * @param succeeded whether the write completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, Optional<String> detail, boolean succeeded)
            implements ModelingSoloLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param detail optional summary of requested update fields
         * @param succeeded whether the write completed successfully
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    private static Optional<String> requireNonBlankOptional(final Optional<String> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && value.get().isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
