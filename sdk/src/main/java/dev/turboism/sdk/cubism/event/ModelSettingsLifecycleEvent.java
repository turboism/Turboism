package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states for programmatic model-level settings writes on {@code CubismModel}.
 *
 * <p>{@link BeforeVeto} is dispatched synchronously on the calling thread inside a callback scope
 * before the underlying host write runs, allowing subscribers holding
 * {@code turboism.cubism.model.intercept} to cancel the mutation via {@link BeforeVeto#cancel(String)}.
 * When vetoed, the host write is aborted and no {@link Before}, {@link On}, or {@link After} state
 * is published. Once admitted, {@link Before} is published synchronously while {@link On} and
 * {@link After} are delivered asynchronously.</p>
 */
@CubismEditor
public sealed interface ModelSettingsLifecycleEvent extends TurboismEvent
        permits ModelSettingsLifecycleEvent.BeforeVeto,
                ModelSettingsLifecycleEvent.Before,
                ModelSettingsLifecycleEvent.On,
                ModelSettingsLifecycleEvent.After {

    /**
     * Returns the model settings write operation.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the identifier of the target model.
     *
     * @return the target model id
     */
    String targetId();

    /** Model settings write operations covered by this lifecycle event. */
    enum Operation {
        /** Setting the model display name. */
        SET_NAME,
        /** Setting the model default-keyform-locked flag. */
        SET_DEFAULT_KEYFORM_LOCKED,
        /** Setting the model edit level. */
        SET_EDIT_LEVEL,
        /** Setting the model target Cubism version. */
        SET_TARGET_VERSION
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.model.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the settings write before any
     * host state is mutated.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ModelSettingsLifecycleEvent, CancellableEvent {
        private final Operation operation;
        private final String targetId;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation
         * @param targetId the target model id
         */
        public BeforeVeto(final Operation operation, final String targetId) {
            this(operation, targetId, null);
        }

        private BeforeVeto(
                final Operation operation, final String targetId, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.targetId = Objects.requireNonNull(targetId, "targetId");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous veto.
         *
         * @param operation the operation
         * @param targetId the target model id
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation, final String targetId) {
            return new Callback(operation, targetId);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public String targetId() {
            return targetId;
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
        @CubismEditor
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(final Operation operation, final String targetId) {
                event = new BeforeVeto(operation, targetId, scope);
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
                            "Model settings before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published synchronously when an admitted model settings write starts.
     *
     * @param operation the operation
     * @param targetId the target model id
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, String targetId) implements ModelSettingsLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param targetId the target model id
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            targetId = Objects.requireNonNull(targetId, "targetId");
        }
    }

    /**
     * State published asynchronously when the model settings write succeeded.
     *
     * @param operation the operation
     * @param targetId the target model id
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, String targetId) implements ModelSettingsLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param targetId the target model id
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            targetId = Objects.requireNonNull(targetId, "targetId");
        }
    }

    /**
     * State published asynchronously after the model settings write settled.
     *
     * @param operation the operation
     * @param targetId the target model id
     * @param succeeded whether the write completed without error
     * @param durationNanos wall-clock duration of the host write in nanoseconds
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, String targetId, boolean succeeded, long durationNanos)
            implements ModelSettingsLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param targetId the target model id
         * @param succeeded whether the write completed without error
         * @param durationNanos wall-clock duration of the host write in nanoseconds
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            targetId = Objects.requireNonNull(targetId, "targetId");
            if (durationNanos < 0L) {
                throw new IllegalArgumentException("durationNanos must not be negative");
            }
        }
    }
}
