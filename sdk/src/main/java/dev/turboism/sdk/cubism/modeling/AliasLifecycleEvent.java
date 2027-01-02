package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one Alias mutation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before direct {@code Alias} write boundaries mutate state, so a subscriber holding
 * {@code turboism.cubism.alias.intercept} may call {@link BeforeVeto#cancel(String)} to refuse
 * the operation before the model is mutated. {@link Before} is published synchronously once the
 * operation is admitted, while {@link On} and {@link After} are asynchronous observations. Native
 * host UI edits observed post-hoc through history ingress emit {@link On} and {@link After}
 * only.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface AliasLifecycleEvent extends TurboismEvent
        permits AliasLifecycleEvent.Before,
                AliasLifecycleEvent.BeforeVeto,
                AliasLifecycleEvent.On,
                AliasLifecycleEvent.After {

    /**
     * Returns the Alias operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the target Alias identifier when known.
     *
     * @return the Alias ID, empty when unavailable
     */
    Optional<AliasId> aliasId();

    /** The Alias mutation operation identity. */
    enum Operation {
        /** Setting the Alias reference object. */
        SET_REFERENCE_OBJECT,
        /** Setting Alias visibility. */
        SET_VISIBLE,
        /** Setting Alias lock state. */
        SET_LOCKED,
        /** Setting Alias opacity. */
        SET_OPACITY,
        /** Setting Alias draw order. */
        SET_DRAW_ORDER,
        /** Setting Alias use-offscreen flag. */
        SET_USE_OFFSCREEN,
        /** Setting Alias invert clipping mask flag. */
        SET_INVERT_CLIPPING_MASK,
        /** Setting Alias clipping mask IDs. */
        SET_MASK_IDS,
        /** Setting Alias color composition mode. */
        SET_COLOR_COMPOSITION,
        /** Setting Alias alpha composition mode. */
        SET_ALPHA_COMPOSITION,
        /** Setting Alias multiply color. */
        SET_MULTIPLY_COLOR,
        /** Setting Alias screen color. */
        SET_SCREEN_COLOR,
        /** Setting stored keyform opacity on an Alias ordinary keyform. */
        SET_KEYFORM_OPACITY,
        /** Setting stored keyform draw order on an Alias ordinary keyform. */
        SET_KEYFORM_DRAW_ORDER,
        /** Setting stored keyform multiply color on an Alias ordinary keyform. */
        SET_KEYFORM_MULTIPLY_COLOR,
        /** Setting stored keyform screen color on an Alias ordinary keyform. */
        SET_KEYFORM_SCREEN_COLOR,
        /** Batch-writing ordinary keyform values on an Alias. */
        SET_ORDINARY_KEYFORM_VALUES
    }

    /**
     * State published synchronously when an admitted Alias operation starts.
     *
     * @param operation the operation that is starting
     * @param aliasId the target Alias ID when known
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<AliasId> aliasId) implements AliasLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param aliasId the target Alias ID
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            aliasId = Objects.requireNonNull(aliasId, "aliasId");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.alias.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the Alias write before the model
     * is mutated. When vetoed, no {@link Before}, {@link On}, or {@link After} phase is published
     * for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements AliasLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<AliasId> aliasId;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param aliasId the target Alias ID when known
         */
        public BeforeVeto(final Operation operation, final Optional<AliasId> aliasId) {
            this(operation, aliasId, null);
        }

        private BeforeVeto(
                final Operation operation, final Optional<AliasId> aliasId, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.aliasId = Objects.requireNonNull(aliasId, "aliasId");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous Alias veto.
         *
         * @param operation the operation that is about to run
         * @param aliasId the target Alias ID when known
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation, final Optional<AliasId> aliasId) {
            return new Callback(operation, aliasId);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<AliasId> aliasId() {
            return aliasId;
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
        @CubismEditor(from = "5.0.00", to = "5.3.99")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(final Operation operation, final Optional<AliasId> aliasId) {
                event = new BeforeVeto(operation, aliasId, scope);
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
                    throw new IllegalStateException("Alias before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the Alias operation took effect.
     *
     * @param operation the operation that ran
     * @param aliasId the target Alias ID when known
     * @param resultSummary concise summary of the applied change
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, Optional<AliasId> aliasId, Optional<String> resultSummary)
            implements AliasLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param aliasId the target Alias ID
         * @param resultSummary the result summary
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            aliasId = Objects.requireNonNull(aliasId, "aliasId");
            resultSummary = Objects.requireNonNull(resultSummary, "resultSummary");
        }
    }

    /**
     * State published after the Alias operation settled.
     *
     * @param operation the operation that ran
     * @param aliasId the target Alias ID when known
     * @param succeeded whether the operation reached its requested result
     * @param resultSummary concise outcome or failure summary
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, Optional<AliasId> aliasId, boolean succeeded, Optional<String> resultSummary)
            implements AliasLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param aliasId the target Alias ID
         * @param succeeded whether the operation succeeded
         * @param resultSummary the result summary
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            aliasId = Objects.requireNonNull(aliasId, "aliasId");
            resultSummary = Objects.requireNonNull(resultSummary, "resultSummary");
        }
    }
}
