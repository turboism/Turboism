package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one Glue mutation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before direct {@code Glue} write boundaries mutate state, so a subscriber holding
 * {@code turboism.cubism.glue.intercept} may call {@link BeforeVeto#cancel(String)} to refuse
 * the operation before the model is mutated. {@link Before} is published synchronously once the
 * operation is admitted, while {@link On} and {@link After} are asynchronous observations. Native
 * host UI edits observed post-hoc through history ingress emit {@link On} and {@link After}
 * only.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface GlueLifecycleEvent extends TurboismEvent
        permits GlueLifecycleEvent.Before,
                GlueLifecycleEvent.BeforeVeto,
                GlueLifecycleEvent.On,
                GlueLifecycleEvent.After {

    /**
     * Returns the Glue operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the target Glue identifier when known.
     *
     * @return the Glue ID, empty when unavailable
     */
    Optional<GlueId> glueId();

    /** The Glue mutation operation identity. */
    enum Operation {
        /** Setting Glue intensity. */
        SET_INTENSITY,
        /** Setting Glue drawable A. */
        SET_DRAWABLE_A,
        /** Setting Glue drawable B. */
        SET_DRAWABLE_B,
        /** Setting Glue vertex bindings. */
        SET_VERTEX_BINDINGS,
        /** Setting stored keyform intensity on a Glue ordinary keyform. */
        SET_KEYFORM_INTENSITY,
        /** Batch-writing ordinary keyform values on a Glue. */
        SET_ORDINARY_KEYFORM_VALUES
    }

    /**
     * State published synchronously when an admitted Glue operation starts.
     *
     * @param operation the operation that is starting
     * @param glueId the target Glue ID when known
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<GlueId> glueId) implements GlueLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param glueId the target Glue ID
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            glueId = Objects.requireNonNull(glueId, "glueId");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.glue.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the Glue write before the model
     * is mutated. When vetoed, no {@link Before}, {@link On}, or {@link After} phase is published
     * for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements GlueLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<GlueId> glueId;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param glueId the target Glue ID when known
         */
        public BeforeVeto(final Operation operation, final Optional<GlueId> glueId) {
            this(operation, glueId, null);
        }

        private BeforeVeto(
                final Operation operation, final Optional<GlueId> glueId, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.glueId = Objects.requireNonNull(glueId, "glueId");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous Glue veto.
         *
         * @param operation the operation that is about to run
         * @param glueId the target Glue ID when known
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation, final Optional<GlueId> glueId) {
            return new Callback(operation, glueId);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<GlueId> glueId() {
            return glueId;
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

            private Callback(final Operation operation, final Optional<GlueId> glueId) {
                event = new BeforeVeto(operation, glueId, scope);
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
                    throw new IllegalStateException("Glue before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the Glue operation took effect.
     *
     * @param operation the operation that ran
     * @param glueId the target Glue ID when known
     * @param resultSummary concise summary of the applied change
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, Optional<GlueId> glueId, Optional<String> resultSummary)
            implements GlueLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param glueId the target Glue ID
         * @param resultSummary the result summary
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            glueId = Objects.requireNonNull(glueId, "glueId");
            resultSummary = Objects.requireNonNull(resultSummary, "resultSummary");
        }
    }

    /**
     * State published after the Glue operation settled.
     *
     * @param operation the operation that ran
     * @param glueId the target Glue ID when known
     * @param succeeded whether the operation reached its requested result
     * @param resultSummary concise outcome or failure summary
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, Optional<GlueId> glueId, boolean succeeded, Optional<String> resultSummary)
            implements GlueLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param glueId the target Glue ID
         * @param succeeded whether the operation succeeded
         * @param resultSummary the result summary
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            glueId = Objects.requireNonNull(glueId, "glueId");
            resultSummary = Objects.requireNonNull(resultSummary, "resultSummary");
        }
    }
}
