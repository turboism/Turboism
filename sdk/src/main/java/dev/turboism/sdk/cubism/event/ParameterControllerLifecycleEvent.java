package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one Cubism 5.2+ Parameter Controller authoring mutation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before a Parameter Controller control-point edit, controller upsert/removal, JSON import, line
 * conversion/split/direction-reversal, or calculation-order update begins, so a subscriber holding
 * {@code turboism.cubism.parameter-controller.intercept} may call {@link BeforeVeto#cancel(String)}
 * to reject the mutation before host state is modified. {@link Before} is published synchronously
 * once admitted, while {@link On} and {@link After} are asynchronous observations. Only
 * {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.2.00")
public sealed interface ParameterControllerLifecycleEvent extends TurboismEvent
        permits ParameterControllerLifecycleEvent.Before,
                ParameterControllerLifecycleEvent.BeforeVeto,
                ParameterControllerLifecycleEvent.On,
                ParameterControllerLifecycleEvent.After {

    /**
     * Returns the Parameter Controller write operation this state describes.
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
     * Returns the scope in which this Parameter Controller mutation was invoked.
     *
     * @return the scope kind
     */
    ScopeKind scopeKind();

    /**
     * Returns the identifier of the scoped subject: the model identity for {@link ScopeKind#MODEL},
     * the animation track GUID for {@link ScopeKind#ANIMATION_TRACK}, or the animation scene GUID
     * for {@link ScopeKind#ANIMATION_SCENE}.
     *
     * @return the non-blank subject identifier
     */
    String subjectId();

    /**
     * Returns the affected Parameter Controller GUIDs for this mutation.
     *
     * <p>For operations that allocate new controller GUIDs ({@link Operation#UPSERT_CONTROLLER},
     * {@link Operation#CONVERT_TO_LINE_CONTROLLER}, {@link Operation#SPLIT_LINE_CONTROLLER},
     * {@link Operation#REVERSE_LINE_CONTROLLER_DIRECTION}), {@link BeforeVeto} and {@link Before}
     * report the input GUIDs, while {@link On} and successful {@link After} backfill the newly
     * created or updated controller GUIDs.</p>
     *
     * @return immutable list of affected controller GUIDs, empty when not applicable
     */
    List<String> controllerGuids();

    /**
     * Returns the affected control-point GUID when applicable.
     *
     * <p>For {@link Operation#UPSERT_POINT}, {@link BeforeVeto} and {@link Before} report the
     * requested point GUID (if any), while {@link On} and successful {@link After} backfill the
     * normalized created or updated point GUID.</p>
     *
     * @return the point GUID, empty when not applicable
     */
    Optional<String> pointGuid();

    /**
     * Returns the number of calculation-order entries for {@link Operation#SET_CALCULATION_ORDER}.
     *
     * @return the calculation-order entry count, empty for other operations
     */
    Optional<Integer> calculationOrderCount();

    /** The Parameter Controller write operation identity. */
    enum Operation {
        /** Creating or updating a Parameter Controller control point. */
        UPSERT_POINT,
        /** Moving an existing Parameter Controller control point. */
        MOVE_POINT,
        /** Removing an existing Parameter Controller control point. */
        REMOVE_POINT,
        /** Creating or updating a Parameter Controller. */
        UPSERT_CONTROLLER,
        /** Removing an existing Parameter Controller. */
        REMOVE_CONTROLLER,
        /** Importing a {@code .paramctrl3.json} document. */
        IMPORT_JSON,
        /** Converting two single-point controllers into one line controller. */
        CONVERT_TO_LINE_CONTROLLER,
        /** Splitting a line controller into two single-point controllers. */
        SPLIT_LINE_CONTROLLER,
        /** Reversing the direction of a line controller. */
        REVERSE_LINE_CONTROLLER_DIRECTION,
        /** Updating Parameter Controller calculation order. */
        SET_CALCULATION_ORDER
    }

    /** The authoring scope targeted by a Parameter Controller mutation. */
    enum ScopeKind {
        /** Active animation model scope via {@code Model.parameterControllers()}. */
        MODEL,
        /** Explicit animation model track scope via {@code AnimationTrack.parameterControllers()}. */
        ANIMATION_TRACK,
        /** Animation scene scope via {@code AnimationScene.setParameterControllerCalculationOrder(...)}. */
        ANIMATION_SCENE
    }

    /**
     * State published synchronously when an admitted Parameter Controller operation starts.
     *
     * @param operation the operation that is starting
     * @param modelIdentity the target model identity
     * @param scopeKind the authoring scope kind
     * @param subjectId the scoped subject identifier
     * @param controllerGuids the affected controller GUIDs
     * @param pointGuid the affected control-point GUID when applicable
     * @param calculationOrderCount the calculation-order entry count when applicable
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Operation operation,
            String modelIdentity,
            ScopeKind scopeKind,
            String subjectId,
            List<String> controllerGuids,
            Optional<String> pointGuid,
            Optional<Integer> calculationOrderCount)
            implements ParameterControllerLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param scopeKind the scope kind
         * @param subjectId the subject identifier
         * @param controllerGuids the affected controller GUIDs
         * @param pointGuid the affected control-point GUID
         * @param calculationOrderCount the calculation-order entry count
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            scopeKind = Objects.requireNonNull(scopeKind, "scopeKind");
            subjectId = requireNonBlank(subjectId, "subjectId");
            controllerGuids = copyNonBlankList(controllerGuids, "controllerGuids");
            pointGuid = requireNonBlankOptional(pointGuid, "pointGuid");
            calculationOrderCount = requireNonNegativeOptional(calculationOrderCount, "calculationOrderCount");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.parameter-controller.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the Parameter Controller edit
     * before the host mutation runs. When vetoed, no {@link Before}, {@link On}, or {@link After}
     * phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ParameterControllerLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final String modelIdentity;
        private final ScopeKind scopeKind;
        private final String subjectId;
        private final List<String> controllerGuids;
        private final Optional<String> pointGuid;
        private final Optional<Integer> calculationOrderCount;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param scopeKind the authoring scope kind
         * @param subjectId the scoped subject identifier
         * @param controllerGuids the affected controller GUIDs
         * @param pointGuid the affected control-point GUID when applicable
         * @param calculationOrderCount the calculation-order entry count when applicable
         */
        public BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final ScopeKind scopeKind,
                final String subjectId,
                final List<String> controllerGuids,
                final Optional<String> pointGuid,
                final Optional<Integer> calculationOrderCount) {
            this(
                    operation,
                    modelIdentity,
                    scopeKind,
                    subjectId,
                    controllerGuids,
                    pointGuid,
                    calculationOrderCount,
                    null);
        }

        private BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final ScopeKind scopeKind,
                final String subjectId,
                final List<String> controllerGuids,
                final Optional<String> pointGuid,
                final Optional<Integer> calculationOrderCount,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            this.scopeKind = Objects.requireNonNull(scopeKind, "scopeKind");
            this.subjectId = requireNonBlank(subjectId, "subjectId");
            this.controllerGuids = copyNonBlankList(controllerGuids, "controllerGuids");
            this.pointGuid = requireNonBlankOptional(pointGuid, "pointGuid");
            this.calculationOrderCount = requireNonNegativeOptional(calculationOrderCount, "calculationOrderCount");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous Parameter Controller veto.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param scopeKind the authoring scope kind
         * @param subjectId the scoped subject identifier
         * @param controllerGuids the affected controller GUIDs
         * @param pointGuid the affected control-point GUID when applicable
         * @param calculationOrderCount the calculation-order entry count when applicable
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final String modelIdentity,
                final ScopeKind scopeKind,
                final String subjectId,
                final List<String> controllerGuids,
                final Optional<String> pointGuid,
                final Optional<Integer> calculationOrderCount) {
            return new Callback(
                    operation, modelIdentity, scopeKind, subjectId, controllerGuids, pointGuid, calculationOrderCount);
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
        public ScopeKind scopeKind() {
            return scopeKind;
        }

        @Override
        public String subjectId() {
            return subjectId;
        }

        @Override
        public List<String> controllerGuids() {
            return controllerGuids;
        }

        @Override
        public Optional<String> pointGuid() {
            return pointGuid;
        }

        @Override
        public Optional<Integer> calculationOrderCount() {
            return calculationOrderCount;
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
        @CubismEditor(from = "5.2.00")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(
                    final Operation operation,
                    final String modelIdentity,
                    final ScopeKind scopeKind,
                    final String subjectId,
                    final List<String> controllerGuids,
                    final Optional<String> pointGuid,
                    final Optional<Integer> calculationOrderCount) {
                event = new BeforeVeto(
                        operation,
                        modelIdentity,
                        scopeKind,
                        subjectId,
                        controllerGuids,
                        pointGuid,
                        calculationOrderCount,
                        scope);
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
                            "Parameter-controller before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published asynchronously when the Parameter Controller mutation took effect.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param scopeKind the authoring scope kind
     * @param subjectId the scoped subject identifier
     * @param controllerGuids the affected controller GUIDs
     * @param pointGuid the affected control-point GUID when applicable
     * @param calculationOrderCount the calculation-order entry count when applicable
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            String modelIdentity,
            ScopeKind scopeKind,
            String subjectId,
            List<String> controllerGuids,
            Optional<String> pointGuid,
            Optional<Integer> calculationOrderCount)
            implements ParameterControllerLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param scopeKind the scope kind
         * @param subjectId the subject identifier
         * @param controllerGuids the affected controller GUIDs
         * @param pointGuid the affected control-point GUID
         * @param calculationOrderCount the calculation-order entry count
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            scopeKind = Objects.requireNonNull(scopeKind, "scopeKind");
            subjectId = requireNonBlank(subjectId, "subjectId");
            controllerGuids = copyNonBlankList(controllerGuids, "controllerGuids");
            pointGuid = requireNonBlankOptional(pointGuid, "pointGuid");
            calculationOrderCount = requireNonNegativeOptional(calculationOrderCount, "calculationOrderCount");
        }
    }

    /**
     * State published asynchronously after the Parameter Controller operation settled.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param scopeKind the authoring scope kind
     * @param subjectId the scoped subject identifier
     * @param controllerGuids the affected controller GUIDs
     * @param pointGuid the affected control-point GUID when applicable
     * @param calculationOrderCount the calculation-order entry count when applicable
     * @param succeeded whether the operation completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            String modelIdentity,
            ScopeKind scopeKind,
            String subjectId,
            List<String> controllerGuids,
            Optional<String> pointGuid,
            Optional<Integer> calculationOrderCount,
            boolean succeeded)
            implements ParameterControllerLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param scopeKind the scope kind
         * @param subjectId the subject identifier
         * @param controllerGuids the affected controller GUIDs
         * @param pointGuid the affected control-point GUID
         * @param calculationOrderCount the calculation-order entry count
         * @param succeeded whether the operation succeeded
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            scopeKind = Objects.requireNonNull(scopeKind, "scopeKind");
            subjectId = requireNonBlank(subjectId, "subjectId");
            controllerGuids = copyNonBlankList(controllerGuids, "controllerGuids");
            pointGuid = requireNonBlankOptional(pointGuid, "pointGuid");
            calculationOrderCount = requireNonNegativeOptional(calculationOrderCount, "calculationOrderCount");
        }
    }

    private static String requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static List<String> copyNonBlankList(final List<String> values, final String name) {
        Objects.requireNonNull(values, name);
        for (final String value : values) {
            requireNonBlank(value, name + " element");
        }
        return List.copyOf(values);
    }

    private static Optional<String> requireNonBlankOptional(final Optional<String> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && value.get().isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank when present");
        }
        return value;
    }

    private static Optional<Integer> requireNonNegativeOptional(final Optional<Integer> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && value.get() < 0) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return value;
    }
}
