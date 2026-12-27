package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.EditorExitResult;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of one Cubism Editor exit request. */
@CubismEditor
public sealed interface EditorExitEvent extends TurboismEvent
        permits EditorExitEvent.Before, EditorExitEvent.BeforeVeto, EditorExitEvent.On, EditorExitEvent.After {

    /**
     * Returns the snapshot of the Editor instance this event concerns.
     *
     * @return the editor
     */
    EditorLifecycleSnapshot editor();

    /**
     * State published synchronously before the exit request proceeds.
     *
     * @param editor the editor
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER)
    record Before(EditorLifecycleSnapshot editor) implements EditorExitEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param editor the editor
         */
        public Before {
            editor = Objects.requireNonNull(editor, "editor");
        }
    }

    /**
     * Synchronous pre-exit veto state. Subscribers granted editor-intercept permission may call
     * {@link #cancel(String)} within the callback scope to block editor exit.
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements EditorExitEvent, CancellableEvent {

        private final EditorLifecycleSnapshot editor;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param editor the editor snapshot
         */
        public BeforeVeto(final EditorLifecycleSnapshot editor) {
            this(editor, null);
        }

        private BeforeVeto(final EditorLifecycleSnapshot editor, final CallbackScope callbackScope) {
            this.editor = Objects.requireNonNull(editor, "editor");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous editor-exit veto.
         *
         * @param editor the editor snapshot
         * @return the callback scope and its event
         */
        public static Callback openCallback(final EditorLifecycleSnapshot editor) {
            return new Callback(editor);
        }

        @Override
        public EditorLifecycleSnapshot editor() {
            return editor;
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

            private Callback(final EditorLifecycleSnapshot editor) {
                event = new BeforeVeto(editor, scope);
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
                            "Editor exit before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the exit request is accepted.
     *
     * @param editor the editor
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER)
    record On(EditorLifecycleSnapshot editor) implements EditorExitEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param editor the editor
         */
        public On {
            editor = Objects.requireNonNull(editor, "editor");
        }
    }

    /**
     * State published after the exit request resolved with {@code result}.
     *
     * @param result the result
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER)
    record After(EditorExitResult result) implements EditorExitEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param result the result
         */
        public After {
            result = Objects.requireNonNull(result, "result");
        }

        @Override
        public EditorLifecycleSnapshot editor() {
            return result.editor();
        }
    }
}
