package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one parameter or parameter-group structural mutation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before a parameter creation, batch create/remove, copy, deletion, rename, definition/metadata
 * update, parameter combination/uncombination, folder creation/removal/rename/description update,
 * or parameter move begins, so a subscriber holding
 * {@code turboism.cubism.parameter-structure.intercept} may call {@link BeforeVeto#cancel(String)}
 * to reject the mutation before host state is modified. {@link Before} is published synchronously
 * once admitted, while {@link On} and {@link After} are asynchronous observations. Only
 * {@code BeforeVeto} can veto.</p>
 *
 * <p>When a structural mutation joins an ambient {@code AuthoringTransaction}, {@link On} and
 * {@link After} ({@code succeeded == true}) reflect completion of that individual structural
 * contribution inside the transaction. If the enclosing transaction subsequently rolls back,
 * subscribers observe the rollback through {@link AuthoringTransactionLifecycleEvent.After}.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface ParameterStructureLifecycleEvent extends TurboismEvent
        permits ParameterStructureLifecycleEvent.Before,
                ParameterStructureLifecycleEvent.BeforeVeto,
                ParameterStructureLifecycleEvent.On,
                ParameterStructureLifecycleEvent.After {

    /**
     * Returns the parameter-structure operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the logical model identity targeted by this mutation.
     *
     * @return the model identity
     */
    String modelIdentity();

    /**
     * Returns the strongly-typed parameter identifiers affected by this mutation.
     *
     * <p>For {@link Operation#COPY_PARAMETER}, {@link BeforeVeto} and {@link Before} contain the
     * source parameter ID ({@code [sourceId]}) because the host allocates the new free ID during
     * the mutation; {@link On} and {@link After} ({@code succeeded == true}) contain both the
     * source and newly created parameter IDs ({@code [sourceId, copiedId]}), while {@link After}
     * ({@code succeeded == false}) contains {@code [sourceId]} if failure occurred before
     * allocation.</p>
     *
     * @return immutable list of affected parameter IDs, empty for group-only operations
     */
    List<ParameterId> parameterIds();

    /**
     * Returns the target or affected parameter-group identifier when applicable.
     *
     * @return the parameter-group ID, empty when not applicable
     */
    Optional<ParameterGroupId> groupId();

    /**
     * Returns the requested parameter-group name for group creation or rename operations.
     *
     * @return the group name, empty when not applicable
     */
    Optional<String> groupName();

    /** The parameter-structure write operation identity. */
    enum Operation {
        /** Creating a single parameter. */
        CREATE_PARAMETER,
        /** Creating a batch of parameters. */
        CREATE_PARAMETERS_BATCH,
        /**
         * Duplicating an existing parameter. {@link BeforeVeto} and {@link Before} report
         * {@code [sourceId]}; {@link On} and successful {@link After} report
         * {@code [sourceId, copiedId]}.
         */
        COPY_PARAMETER,
        /** Removing a single parameter. */
        REMOVE_PARAMETER,
        /** Removing a batch of parameters. */
        REMOVE_PARAMETERS_BATCH,
        /** Creating a new parameter group (folder). */
        CREATE_GROUP,
        /** Removing an existing parameter group (folder). */
        REMOVE_GROUP,
        /** Renaming an existing parameter group (folder). */
        RENAME_GROUP,
        /** Moving a parameter into a target parameter group or index. */
        MOVE_PARAMETER,
        /** Renaming or converting identifiers of one or more parameters. */
        RENAME_PARAMETER,
        /** Updating a parameter definition (name, ID, range, type, repeat, or metadata). */
        UPDATE_PARAMETER_DEFINITION,
        /** Updating the decimal precision of a parameter. */
        SET_PARAMETER_DECIMAL_PLACES,
        /** Updating the description of a parameter. */
        SET_PARAMETER_DESCRIPTION,
        /** Combining two parameters into a paired parameter. */
        COMBINE_PARAMETERS,
        /** Uncombining a combined parameter pair. */
        UNCOMBINE_PARAMETERS,
        /** Updating the description of a parameter group (folder). */
        SET_GROUP_DESCRIPTION
    }

    /**
     * State published synchronously when an admitted parameter-structure operation starts.
     *
     * @param operation the operation that is starting
     * @param modelIdentity the target model identity
     * @param parameterIds the affected parameter IDs
     * @param groupId the target or affected parameter-group ID when applicable
     * @param groupName the requested group name when applicable
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Operation operation,
            String modelIdentity,
            List<ParameterId> parameterIds,
            Optional<ParameterGroupId> groupId,
            Optional<String> groupName)
            implements ParameterStructureLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param parameterIds the affected parameter IDs
         * @param groupId the parameter-group ID
         * @param groupName the group name
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            parameterIds = List.copyOf(Objects.requireNonNull(parameterIds, "parameterIds"));
            groupId = Objects.requireNonNull(groupId, "groupId");
            groupName = requireNonBlankOptional(groupName, "groupName");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.parameter-structure.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the parameter or parameter-group
     * structure edit before the host transaction runs. When vetoed, no {@link Before}, {@link On},
     * or {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ParameterStructureLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final String modelIdentity;
        private final List<ParameterId> parameterIds;
        private final Optional<ParameterGroupId> groupId;
        private final Optional<String> groupName;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param parameterIds the affected parameter IDs
         * @param groupId the target or affected parameter-group ID when applicable
         * @param groupName the requested group name when applicable
         */
        public BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final List<ParameterId> parameterIds,
                final Optional<ParameterGroupId> groupId,
                final Optional<String> groupName) {
            this(operation, modelIdentity, parameterIds, groupId, groupName, null);
        }

        private BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final List<ParameterId> parameterIds,
                final Optional<ParameterGroupId> groupId,
                final Optional<String> groupName,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            this.parameterIds = List.copyOf(Objects.requireNonNull(parameterIds, "parameterIds"));
            this.groupId = Objects.requireNonNull(groupId, "groupId");
            this.groupName = requireNonBlankOptional(groupName, "groupName");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous parameter-structure veto.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param parameterIds the affected parameter IDs
         * @param groupId the target or affected parameter-group ID when applicable
         * @param groupName the requested group name when applicable
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final String modelIdentity,
                final List<ParameterId> parameterIds,
                final Optional<ParameterGroupId> groupId,
                final Optional<String> groupName) {
            return new Callback(operation, modelIdentity, parameterIds, groupId, groupName);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public String modelIdentity() {
            return modelIdentity;
        }

        @Override
        public List<ParameterId> parameterIds() {
            return parameterIds;
        }

        @Override
        public Optional<ParameterGroupId> groupId() {
            return groupId;
        }

        @Override
        public Optional<String> groupName() {
            return groupName;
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
                    final String modelIdentity,
                    final List<ParameterId> parameterIds,
                    final Optional<ParameterGroupId> groupId,
                    final Optional<String> groupName) {
                event = new BeforeVeto(operation, modelIdentity, parameterIds, groupId, groupName, scope);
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
                            "Parameter-structure before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published asynchronously when the parameter-structure mutation took effect.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param parameterIds the affected parameter IDs
     * @param groupId the target or affected parameter-group ID when applicable
     * @param groupName the group name when applicable
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            String modelIdentity,
            List<ParameterId> parameterIds,
            Optional<ParameterGroupId> groupId,
            Optional<String> groupName)
            implements ParameterStructureLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param parameterIds the affected parameter IDs
         * @param groupId the parameter-group ID
         * @param groupName the group name
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            parameterIds = List.copyOf(Objects.requireNonNull(parameterIds, "parameterIds"));
            groupId = Objects.requireNonNull(groupId, "groupId");
            groupName = requireNonBlankOptional(groupName, "groupName");
        }
    }

    /**
     * State published asynchronously after the parameter-structure operation settled.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param parameterIds the affected parameter IDs
     * @param groupId the target or affected parameter-group ID when applicable
     * @param groupName the group name when applicable
     * @param succeeded whether the operation completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            String modelIdentity,
            List<ParameterId> parameterIds,
            Optional<ParameterGroupId> groupId,
            Optional<String> groupName,
            boolean succeeded)
            implements ParameterStructureLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param parameterIds the affected parameter IDs
         * @param groupId the parameter-group ID
         * @param groupName the group name
         * @param succeeded whether the operation succeeded
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            parameterIds = List.copyOf(Objects.requireNonNull(parameterIds, "parameterIds"));
            groupId = Objects.requireNonNull(groupId, "groupId");
            groupName = requireNonBlankOptional(groupName, "groupName");
        }
    }

    private static String requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static Optional<String> requireNonBlankOptional(final Optional<String> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && value.get().isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank when present");
        }
        return value;
    }
}
