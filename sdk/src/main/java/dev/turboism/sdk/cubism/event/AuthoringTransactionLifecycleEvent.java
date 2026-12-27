package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one Editor authoring transaction.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before the coordinator acquires {@code editScopeGate} for a regular or dry-run root transaction,
 * so a subscriber holding {@code turboism.cubism.authoring-transaction.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the transaction before it enters the host edit scope.
 * {@link Before} is published synchronously once the transaction is admitted, while {@link On} and
 * {@link After} are asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 *
 * <p>Rollback, dry-run rewind, and error recovery paths never publish {@link BeforeVeto}, so
 * transaction cleanup and {@code editScopeGate} release cannot be blocked.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface AuthoringTransactionLifecycleEvent extends TurboismEvent
        permits AuthoringTransactionLifecycleEvent.Before,
                AuthoringTransactionLifecycleEvent.BeforeVeto,
                AuthoringTransactionLifecycleEvent.On,
                AuthoringTransactionLifecycleEvent.After {

    /**
     * Returns whether this lifecycle state describes a regular or dry-run transaction.
     *
     * @return the transaction kind
     */
    Kind kind();

    /**
     * Returns the identifier of the plugin that owns this transaction.
     *
     * @return the plugin ID
     */
    String pluginId();

    /**
     * Returns the human-readable label of this transaction.
     *
     * @return the transaction label
     */
    String label();

    /** The authoring transaction execution kind. */
    enum Kind {
        /** A regular authoring transaction that commits mutations into native Undo history. */
        EXECUTE,
        /** A dry-run authoring transaction that unconditionally rolls back mutations. */
        DRY_RUN
    }

    /**
     * State published synchronously when an admitted authoring transaction starts.
     *
     * @param kind whether the transaction is regular or dry-run
     * @param pluginId the owning plugin identifier
     * @param label the transaction label
     * @param transactionId the runtime-assigned transaction identifier
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Kind kind, String pluginId, String label, String transactionId)
            implements AuthoringTransactionLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param kind the transaction kind
         * @param pluginId the plugin ID
         * @param label the transaction label
         * @param transactionId the transaction ID
         */
        public Before {
            kind = Objects.requireNonNull(kind, "kind");
            pluginId = requireNonBlank(pluginId, "pluginId");
            label = requireNonBlank(label, "label");
            transactionId = requireNonBlank(transactionId, "transactionId");
        }
    }

    /**
     * Synchronous pre-transaction veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.authoring-transaction.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the transaction before the
     * coordinator acquires the shared edit scope gate. When vetoed, no {@link Before}, {@link On},
     * or {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements AuthoringTransactionLifecycleEvent, CancellableEvent {

        private final Kind kind;
        private final String pluginId;
        private final String label;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param kind whether the transaction is regular or dry-run
         * @param pluginId the owning plugin identifier
         * @param label the transaction label
         */
        public BeforeVeto(final Kind kind, final String pluginId, final String label) {
            this(kind, pluginId, label, null);
        }

        private BeforeVeto(
                final Kind kind, final String pluginId, final String label, final CallbackScope callbackScope) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.pluginId = requireNonBlank(pluginId, "pluginId");
            this.label = requireNonBlank(label, "label");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous authoring-transaction veto.
         *
         * @param kind whether the transaction is regular or dry-run
         * @param pluginId the owning plugin identifier
         * @param label the transaction label
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Kind kind, final String pluginId, final String label) {
            return new Callback(kind, pluginId, label);
        }

        @Override
        public Kind kind() {
            return kind;
        }

        @Override
        public String pluginId() {
            return pluginId;
        }

        @Override
        public String label() {
            return label;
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

            private Callback(final Kind kind, final String pluginId, final String label) {
                event = new BeforeVeto(kind, pluginId, label, scope);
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
                            "Authoring-transaction before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the authoring transaction reached its commit, no-change, or rollback outcome.
     *
     * @param kind whether the transaction is regular or dry-run
     * @param pluginId the owning plugin identifier
     * @param label the transaction label
     * @param transactionId the runtime-assigned transaction identifier
     * @param outcome the transaction outcome
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Kind kind, String pluginId, String label, String transactionId, AuthoringTransactionOutcome outcome)
            implements AuthoringTransactionLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param kind the transaction kind
         * @param pluginId the plugin ID
         * @param label the transaction label
         * @param transactionId the transaction ID
         * @param outcome the transaction outcome
         */
        public On {
            kind = Objects.requireNonNull(kind, "kind");
            pluginId = requireNonBlank(pluginId, "pluginId");
            label = requireNonBlank(label, "label");
            transactionId = requireNonBlank(transactionId, "transactionId");
            outcome = Objects.requireNonNull(outcome, "outcome");
        }
    }

    /**
     * State published after the authoring transaction settled and released its ambient scope.
     *
     * @param kind whether the transaction is regular or dry-run
     * @param pluginId the owning plugin identifier
     * @param label the transaction label
     * @param transactionId the runtime-assigned transaction identifier
     * @param outcome the transaction outcome
     * @param succeeded whether the transaction completed without rollback or recovery failure
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Kind kind,
            String pluginId,
            String label,
            String transactionId,
            AuthoringTransactionOutcome outcome,
            boolean succeeded)
            implements AuthoringTransactionLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param kind the transaction kind
         * @param pluginId the plugin ID
         * @param label the transaction label
         * @param transactionId the transaction ID
         * @param outcome the transaction outcome
         * @param succeeded whether the transaction succeeded
         */
        public After {
            kind = Objects.requireNonNull(kind, "kind");
            pluginId = requireNonBlank(pluginId, "pluginId");
            label = requireNonBlank(label, "label");
            transactionId = requireNonBlank(transactionId, "transactionId");
            outcome = Objects.requireNonNull(outcome, "outcome");
        }
    }

    private static String requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
