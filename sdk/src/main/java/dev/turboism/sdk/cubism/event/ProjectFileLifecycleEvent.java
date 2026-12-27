package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed lifecycle states shared by model and animation project-file operations. */
@CubismEditor
public sealed interface ProjectFileLifecycleEvent extends TurboismEvent
        permits ProjectFileLifecycleEvent.Before,
                ProjectFileLifecycleEvent.BeforeVeto,
                ProjectFileLifecycleEvent.On,
                ProjectFileLifecycleEvent.After {

    /**
     * Returns the project-file operation this lifecycle event describes.
     *
     * @return the operation
     */
    ProjectFileOperation operation();

    /**
     * State published synchronously before the file operation proceeds.
     *
     * @param operation the operation
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER)
    record Before(ProjectFileOperation operation) implements ProjectFileLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }

    /**
     * Synchronous pre-operation veto state. Subscribers granted project-intercept permission may
     * call {@link #cancel(String)} within the callback scope to abort the file operation before
     * the host executes it.
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ProjectFileLifecycleEvent, CancellableEvent {

        private final ProjectFileOperation operation;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the project-file operation
         */
        public BeforeVeto(final ProjectFileOperation operation) {
            this(operation, null);
        }

        private BeforeVeto(final ProjectFileOperation operation, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous project-file veto.
         *
         * @param operation the project-file operation
         * @return the callback scope and its event
         */
        public static Callback openCallback(final ProjectFileOperation operation) {
            return new Callback(operation);
        }

        @Override
        public ProjectFileOperation operation() {
            return operation;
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

            private Callback(final ProjectFileOperation operation) {
                event = new BeforeVeto(operation, scope);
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
                            "Project file before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the operation completes with the affected project content.
     *
     * @param operation the operation
     * @param content the content
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER)
    record On(ProjectFileOperation operation, ProjectContentSnapshot content) implements ProjectFileLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param content the content
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            content = Objects.requireNonNull(content, "content");
        }
    }

    /**
     * State published after the file operation resolved with {@code result}.
     *
     * @param result the result
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_LIFECYCLE_BARRIER)
    record After(ProjectFileOperationResult result) implements ProjectFileLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param result the result
         */
        public After {
            result = Objects.requireNonNull(result, "result");
        }

        @Override
        public ProjectFileOperation operation() {
            return result.request();
        }
    }
}
