package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one animation model-replacement or resource-tree mutation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before an animation model replacement, file-backed resource relink, or resource-tree structure
 * edit begins, so a subscriber holding {@code turboism.cubism.animation-resource.intercept} may
 * call {@link BeforeVeto#cancel(String)} to reject the write before the host undo transaction is
 * opened. {@link Before} is published synchronously once admitted, while {@link On} and
 * {@link After} are asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface AnimationResourceLifecycleEvent extends TurboismEvent
        permits AnimationResourceLifecycleEvent.Before,
                AnimationResourceLifecycleEvent.BeforeVeto,
                AnimationResourceLifecycleEvent.On,
                AnimationResourceLifecycleEvent.After {

    /**
     * Returns the animation-resource operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the target resource or resource-group GUID when known.
     *
     * @return the entry GUID, empty before group creation allocates a GUID or for track-level model replacement
     */
    Optional<String> entryGuid();

    /**
     * Returns the parent or destination resource-group GUID for group creation or entry moves.
     *
     * @return the target group GUID, empty when not applicable
     */
    Optional<String> targetGroupGuid();

    /**
     * Returns the requested display name or replacement file name associated with this operation.
     *
     * @return the target name or file name, empty when not applicable
     */
    Optional<String> targetName();

    /** The animation-resource write operation identity. */
    enum Operation {
        /** Replacing the linked model bound to an animation model track. */
        REPLACE_MODEL,
        /** Relinking a model track's linked model resource file in place. */
        REPLACE_MODEL_RESOURCE,
        /** Renaming an animation resource entry in the resource tree. */
        RENAME_RESOURCE,
        /** Relinking a file-backed animation resource entry in the resource tree. */
        RELINK_RESOURCE,
        /** Creating a new animation resource group in the resource tree. */
        CREATE_GROUP,
        /** Renaming an existing animation resource group in the resource tree. */
        RENAME_GROUP,
        /** Moving a resource entry or group to another parent group or index. */
        MOVE_ENTRY,
        /** Removing an empty animation resource group from the resource tree. */
        REMOVE_GROUP
    }

    /**
     * State published synchronously when an admitted animation-resource operation starts.
     *
     * @param operation the operation that is starting
     * @param entryGuid the target resource or group GUID when known
     * @param targetGroupGuid the parent or destination group GUID when applicable
     * @param targetName the requested display name or replacement file name when applicable
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Operation operation,
            Optional<String> entryGuid,
            Optional<String> targetGroupGuid,
            Optional<String> targetName)
            implements AnimationResourceLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param entryGuid the entry GUID
         * @param targetGroupGuid the target group GUID
         * @param targetName the target name
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            entryGuid = requireNonBlankOptional(entryGuid, "entryGuid");
            targetGroupGuid = requireNonBlankOptional(targetGroupGuid, "targetGroupGuid");
            targetName = requireNonBlankOptional(targetName, "targetName");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.animation-resource.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the animation model replacement
     * or resource-tree edit before any host undo transaction is opened. When vetoed, no
     * {@link Before}, {@link On}, or {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements AnimationResourceLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<String> entryGuid;
        private final Optional<String> targetGroupGuid;
        private final Optional<String> targetName;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param entryGuid the target resource or group GUID when known
         * @param targetGroupGuid the parent or destination group GUID when applicable
         * @param targetName the requested display name or replacement file name when applicable
         */
        public BeforeVeto(
                final Operation operation,
                final Optional<String> entryGuid,
                final Optional<String> targetGroupGuid,
                final Optional<String> targetName) {
            this(operation, entryGuid, targetGroupGuid, targetName, null);
        }

        private BeforeVeto(
                final Operation operation,
                final Optional<String> entryGuid,
                final Optional<String> targetGroupGuid,
                final Optional<String> targetName,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.entryGuid = requireNonBlankOptional(entryGuid, "entryGuid");
            this.targetGroupGuid = requireNonBlankOptional(targetGroupGuid, "targetGroupGuid");
            this.targetName = requireNonBlankOptional(targetName, "targetName");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous animation-resource veto.
         *
         * @param operation the operation that is about to run
         * @param entryGuid the target resource or group GUID when known
         * @param targetGroupGuid the parent or destination group GUID when applicable
         * @param targetName the requested display name or replacement file name when applicable
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final Optional<String> entryGuid,
                final Optional<String> targetGroupGuid,
                final Optional<String> targetName) {
            return new Callback(operation, entryGuid, targetGroupGuid, targetName);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<String> entryGuid() {
            return entryGuid;
        }

        @Override
        public Optional<String> targetGroupGuid() {
            return targetGroupGuid;
        }

        @Override
        public Optional<String> targetName() {
            return targetName;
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

            private Callback(
                    final Operation operation,
                    final Optional<String> entryGuid,
                    final Optional<String> targetGroupGuid,
                    final Optional<String> targetName) {
                event = new BeforeVeto(operation, entryGuid, targetGroupGuid, targetName, scope);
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
                            "Animation-resource before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published asynchronously when the animation-resource mutation took effect.
     *
     * @param operation the operation that ran
     * @param entryGuid the target or newly created resource/group GUID when known
     * @param targetGroupGuid the parent or destination group GUID when applicable
     * @param targetName the display name or replacement file name when applicable
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            Optional<String> entryGuid,
            Optional<String> targetGroupGuid,
            Optional<String> targetName)
            implements AnimationResourceLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param entryGuid the entry GUID
         * @param targetGroupGuid the target group GUID
         * @param targetName the target name
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            entryGuid = requireNonBlankOptional(entryGuid, "entryGuid");
            targetGroupGuid = requireNonBlankOptional(targetGroupGuid, "targetGroupGuid");
            targetName = requireNonBlankOptional(targetName, "targetName");
        }
    }

    /**
     * State published asynchronously after the animation-resource operation settled.
     *
     * @param operation the operation that ran
     * @param entryGuid the target or newly created resource/group GUID when known
     * @param targetGroupGuid the parent or destination group GUID when applicable
     * @param targetName the display name or replacement file name when applicable
     * @param succeeded whether the operation completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            Optional<String> entryGuid,
            Optional<String> targetGroupGuid,
            Optional<String> targetName,
            boolean succeeded)
            implements AnimationResourceLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param entryGuid the entry GUID
         * @param targetGroupGuid the target group GUID
         * @param targetName the target name
         * @param succeeded whether the operation succeeded
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            entryGuid = requireNonBlankOptional(entryGuid, "entryGuid");
            targetGroupGuid = requireNonBlankOptional(targetGroupGuid, "targetGroupGuid");
            targetName = requireNonBlankOptional(targetName, "targetName");
        }
    }

    private static Optional<String> requireNonBlankOptional(final Optional<String> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && value.get().isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank when present");
        }
        return value;
    }
}
