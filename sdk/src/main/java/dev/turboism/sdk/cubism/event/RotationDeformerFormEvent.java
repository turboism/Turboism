package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the Rotation Deformer form replacement event family. */
@CubismEditor
public sealed interface RotationDeformerFormEvent extends TurboismEvent
        permits RotationDeformerFormEvent.Before, RotationDeformerFormEvent.On, RotationDeformerFormEvent.After {

    /**
     * Returns the detached Rotation Deformer projection participating in the operation.
     *
     * @return the deformer
     */
    RotationDeformer deformer();

    /** Synchronous state published before the host form replacement. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements RotationDeformerFormEvent, CancellableEvent {
        private final RotationDeformer deformer;
        private final RotationDeformerForm requestedForm;
        private final CallbackScope callbackScope;
        private RotationDeformerForm form;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param deformer the deformer
         * @param requestedForm the requested form
         * @param form the form
         */
        public Before(
                final RotationDeformer deformer,
                final RotationDeformerForm requestedForm,
                final RotationDeformerForm form) {
            this(deformer, requestedForm, form, null);
        }

        private Before(
                final RotationDeformer deformer,
                final RotationDeformerForm requestedForm,
                final RotationDeformerForm form,
                final CallbackScope callbackScope) {
            this.deformer = Objects.requireNonNull(deformer, "deformer");
            this.requestedForm = Objects.requireNonNull(requestedForm, "requestedForm");
            this.form = Objects.requireNonNull(form, "form");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted form edit.
         *
         * @param deformer the deformer
         * @param requestedForm the requested form
         * @param form the form
         * @return the open callback
         */
        public static Callback openCallback(
                final RotationDeformer deformer,
                final RotationDeformerForm requestedForm,
                final RotationDeformerForm form) {
            return new Callback(deformer, requestedForm, form);
        }

        @Override
        public RotationDeformer deformer() {
            return deformer;
        }
        /**
         * Returns the form value originally requested by the write call.
         *
         * @return the requested form
         */
        public RotationDeformerForm requestedForm() {
            return requestedForm;
        }
        /**
         * Returns the candidate form value that will be applied.
         *
         * @return the form
         */
        public RotationDeformerForm form() {
            return form;
        }

        /**
         * Replaces the candidate form value for the current callback.
         *
         * @param form the form
         */
        public void setForm(final RotationDeformerForm form) {
            if (callbackScope != null) callbackScope.requireOpen();
            this.form = Objects.requireNonNull(form, "form");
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
            private final Before event;

            private Callback(
                    final RotationDeformer deformer,
                    final RotationDeformerForm requestedForm,
                    final RotationDeformerForm form) {
                event = new Before(deformer, requestedForm, form, scope);
            }

            /**
             * Returns the mutable event while this callback scope remains open.
             *
             * @return the event
             */
            public Before event() {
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
                            "Rotation form before-event mutation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published after a successful form replacement that changed the value.
     *
     * @param deformer the deformer
     * @param oldForm the old form
     * @param newForm the new form
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(RotationDeformer deformer, RotationDeformerForm oldForm, RotationDeformerForm newForm)
            implements RotationDeformerFormEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param deformer the deformer
         * @param oldForm the old form
         * @param newForm the new form
         */
        public On {
            deformer = Objects.requireNonNull(deformer, "deformer");
            oldForm = Objects.requireNonNull(oldForm, "oldForm");
            newForm = Objects.requireNonNull(newForm, "newForm");
        }
    }

    /**
     * State published after every successful form replacement.
     *
     * @param deformer the deformer
     * @param finalForm the final form
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(RotationDeformer deformer, RotationDeformerForm finalForm) implements RotationDeformerFormEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param deformer the deformer
         * @param finalForm the final form
         */
        public After {
            deformer = Objects.requireNonNull(deformer, "deformer");
            finalForm = Objects.requireNonNull(finalForm, "finalForm");
        }
    }
}
