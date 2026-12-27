package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one model-template create, import, delete, or apply operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code NativeModelTemplateBridge} creates, imports, deletes, or applies a model template,
 * so a subscriber holding {@code turboism.cubism.model-template.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the operation. {@link Before} is published
 * synchronously once admitted, while {@link On} and {@link After} are asynchronous observations.
 * Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface ModelTemplateLifecycleEvent extends TurboismEvent
        permits ModelTemplateLifecycleEvent.Before,
                ModelTemplateLifecycleEvent.BeforeVeto,
                ModelTemplateLifecycleEvent.On,
                ModelTemplateLifecycleEvent.After {

    /**
     * Returns the model-template operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the template identifier or file name associated with this operation.
     *
     * @return the template identifier
     */
    String templateId();

    /** The model-template operation identity. */
    enum Operation {
        /** Creating a local model template from the active model. */
        CREATE,
        /** Importing a {@code .cmo3} payload into the local template library. */
        IMPORT,
        /** Deleting a local model template directory. */
        DELETE,
        /** Applying a registered template to the active model. */
        APPLY,
        /** Applying a user-selected {@code .cmo3} template file to the active model. */
        APPLY_FILE
    }

    /**
     * State published synchronously when an admitted model-template operation starts.
     *
     * @param operation the operation that is starting
     * @param templateId the template identifier or file name
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, String templateId) implements ModelTemplateLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param templateId the template identifier
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            templateId = requireNonBlank(templateId, "templateId");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.model-template.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the template operation before
     * local template files or the active model are mutated. When vetoed, no {@link Before},
     * {@link On}, or {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ModelTemplateLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final String templateId;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param templateId the template identifier or file name
         */
        public BeforeVeto(final Operation operation, final String templateId) {
            this(operation, templateId, null);
        }

        private BeforeVeto(final Operation operation, final String templateId, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.templateId = requireNonBlank(templateId, "templateId");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous model-template veto.
         *
         * @param operation the operation that is about to run
         * @param templateId the template identifier or file name
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation, final String templateId) {
            return new Callback(operation, templateId);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public String templateId() {
            return templateId;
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

            private Callback(final Operation operation, final String templateId) {
                event = new BeforeVeto(operation, templateId, scope);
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
                            "Model-template before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the model-template operation took effect.
     *
     * @param operation the operation that ran
     * @param templateId the template identifier or file name
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, String templateId) implements ModelTemplateLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param templateId the template identifier
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            templateId = requireNonBlank(templateId, "templateId");
        }
    }

    /**
     * State published after the model-template operation settled.
     *
     * @param operation the operation that ran
     * @param templateId the template identifier or file name
     * @param succeeded whether the operation reached its requested result
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, String templateId, boolean succeeded) implements ModelTemplateLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param templateId the template identifier
         * @param succeeded whether the operation succeeded
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            templateId = requireNonBlank(templateId, "templateId");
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
