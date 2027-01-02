package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Publishes {@link ParameterControllerLifecycleEvent} states for Parameter Controller authoring
 * operations across model, animation-track, and animation-scene scopes.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class ParameterControllerLifecycleEvents {

    private static final Map<Object, ParameterControllerLifecycleEvents> TIMELINE_BINDINGS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Parameter-controller lifecycle events");

    /**
     * Associates a timeline access handle with its session Parameter Controller lifecycle publisher.
     *
     * @param timelineAccess timeline access instance
     * @param events lifecycle event publisher, or {@code null} to clear
     * @param <T> timeline access type
     * @return {@code timelineAccess} for fluent chaining
     */
    public static <T> T bindTimelineAccess(final T timelineAccess, final ParameterControllerLifecycleEvents events) {
        if (timelineAccess != null) {
            if (events == null) {
                TIMELINE_BINDINGS.remove(timelineAccess);
            } else {
                TIMELINE_BINDINGS.put(timelineAccess, events);
            }
        }
        return timelineAccess;
    }

    /**
     * Returns the lifecycle publisher associated with {@code timelineAccess}, if any.
     *
     * @param timelineAccess timeline access instance
     * @return bound lifecycle publisher, or {@code null} when unbound
     */
    public static ParameterControllerLifecycleEvents forTimelineAccess(final Object timelineAccess) {
        return timelineAccess == null ? null : TIMELINE_BINDINGS.get(timelineAccess);
    }

    /**
     * Attaches the session broker used for runtime-owned Parameter Controller observations and
     * vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    /** Disconnects the currently attached session broker on session close or detach. */
    public void detachEventBroker() {
        publisher.detachEventBroker();
    }

    /**
     * Consults the synchronous {@link ParameterControllerLifecycleEvent.BeforeVeto} state.
     *
     * @param operation Parameter Controller operation kind
     * @param modelIdentity target model identity
     * @param scopeKind authoring scope kind
     * @param subjectId scoped subject identifier
     * @param controllerGuids affected controller GUIDs
     * @param pointGuid affected control-point GUID when applicable
     * @param calculationOrderCount calculation-order entry count when applicable
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final ParameterControllerLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterControllerLifecycleEvent.ScopeKind scopeKind,
            final String subjectId,
            final List<String> controllerGuids,
            final Optional<String> pointGuid,
            final Optional<Integer> calculationOrderCount) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(scopeKind, "scopeKind");
        Objects.requireNonNull(subjectId, "subjectId");
        Objects.requireNonNull(controllerGuids, "controllerGuids");
        Objects.requireNonNull(pointGuid, "pointGuid");
        Objects.requireNonNull(calculationOrderCount, "calculationOrderCount");
        return publisher.veto(ParameterControllerLifecycleEvent.BeforeVeto.class, () -> {
            final ParameterControllerLifecycleEvent.BeforeVeto.Callback callback =
                    ParameterControllerLifecycleEvent.BeforeVeto.openCallback(
                            operation,
                            modelIdentity,
                            scopeKind,
                            subjectId,
                            controllerGuids,
                            pointGuid,
                            calculationOrderCount);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ParameterControllerLifecycleEvent.BeforeVeto event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
    }

    /**
     * Announces synchronously that an admitted Parameter Controller mutation is starting.
     *
     * @param operation Parameter Controller operation kind
     * @param modelIdentity target model identity
     * @param scopeKind authoring scope kind
     * @param subjectId scoped subject identifier
     * @param controllerGuids affected controller GUIDs
     * @param pointGuid affected control-point GUID when applicable
     * @param calculationOrderCount calculation-order entry count when applicable
     */
    public void before(
            final ParameterControllerLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterControllerLifecycleEvent.ScopeKind scopeKind,
            final String subjectId,
            final List<String> controllerGuids,
            final Optional<String> pointGuid,
            final Optional<Integer> calculationOrderCount) {
        publisher.publishSync(new ParameterControllerLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(scopeKind, "scopeKind"),
                Objects.requireNonNull(subjectId, "subjectId"),
                Objects.requireNonNull(controllerGuids, "controllerGuids"),
                Objects.requireNonNull(pointGuid, "pointGuid"),
                Objects.requireNonNull(calculationOrderCount, "calculationOrderCount")));
    }

    /**
     * Announces asynchronously that a Parameter Controller mutation took effect.
     *
     * @param operation Parameter Controller operation kind
     * @param modelIdentity target model identity
     * @param scopeKind authoring scope kind
     * @param subjectId scoped subject identifier
     * @param controllerGuids affected controller GUIDs
     * @param pointGuid affected control-point GUID when applicable
     * @param calculationOrderCount calculation-order entry count when applicable
     */
    public void on(
            final ParameterControllerLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterControllerLifecycleEvent.ScopeKind scopeKind,
            final String subjectId,
            final List<String> controllerGuids,
            final Optional<String> pointGuid,
            final Optional<Integer> calculationOrderCount) {
        publisher.publish(new ParameterControllerLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(scopeKind, "scopeKind"),
                Objects.requireNonNull(subjectId, "subjectId"),
                Objects.requireNonNull(controllerGuids, "controllerGuids"),
                Objects.requireNonNull(pointGuid, "pointGuid"),
                Objects.requireNonNull(calculationOrderCount, "calculationOrderCount")));
    }

    /**
     * Announces asynchronously that a Parameter Controller operation settled.
     *
     * @param operation Parameter Controller operation kind
     * @param modelIdentity target model identity
     * @param scopeKind authoring scope kind
     * @param subjectId scoped subject identifier
     * @param controllerGuids affected controller GUIDs
     * @param pointGuid affected control-point GUID when applicable
     * @param calculationOrderCount calculation-order entry count when applicable
     * @param succeeded whether the operation completed successfully
     */
    public void after(
            final ParameterControllerLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterControllerLifecycleEvent.ScopeKind scopeKind,
            final String subjectId,
            final List<String> controllerGuids,
            final Optional<String> pointGuid,
            final Optional<Integer> calculationOrderCount,
            final boolean succeeded) {
        publisher.publish(new ParameterControllerLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(scopeKind, "scopeKind"),
                Objects.requireNonNull(subjectId, "subjectId"),
                Objects.requireNonNull(controllerGuids, "controllerGuids"),
                Objects.requireNonNull(pointGuid, "pointGuid"),
                Objects.requireNonNull(calculationOrderCount, "calculationOrderCount"),
                succeeded));
    }

    /**
     * Consults {@link ParameterControllerLifecycleEvent.BeforeVeto} synchronously and throws
     * {@link ParameterControllerVetoedException} if a subscriber cancels the operation.
     *
     * @param operation Parameter Controller operation kind
     * @param modelIdentity target model identity
     * @param scopeKind authoring scope kind
     * @param subjectId scoped subject identifier
     * @param controllerGuids affected controller GUIDs
     * @param pointGuid affected control-point GUID when applicable
     * @param calculationOrderCount calculation-order entry count when applicable
     * @param operationLabel human-readable operation label for the veto exception message
     * @throws ParameterControllerVetoedException if a subscriber vetoes the operation
     */
    public void vetoOrThrow(
            final ParameterControllerLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterControllerLifecycleEvent.ScopeKind scopeKind,
            final String subjectId,
            final List<String> controllerGuids,
            final Optional<String> pointGuid,
            final Optional<Integer> calculationOrderCount,
            final String operationLabel) {
        Objects.requireNonNull(operationLabel, "operationLabel");
        final Optional<String> vetoReason =
                veto(operation, modelIdentity, scopeKind, subjectId, controllerGuids, pointGuid, calculationOrderCount);
        if (vetoReason.isPresent()) {
            throw new ParameterControllerVetoedException(operationLabel, vetoReason.get());
        }
    }

    /**
     * Executes a void Parameter Controller mutation under the full {@code BeforeVeto -> Before ->
     * On -> After} lifecycle and enters any active {@link DeferredSemanticLifecycleScope} only
     * after synchronous veto admission.
     *
     * @param operation Parameter Controller operation kind
     * @param modelIdentity target model identity
     * @param scopeKind authoring scope kind
     * @param subjectId scoped subject identifier
     * @param controllerGuids affected controller GUIDs
     * @param pointGuid affected control-point GUID when applicable
     * @param calculationOrderCount calculation-order entry count when applicable
     * @param operationLabel human-readable operation label for the veto exception message
     * @param action the mutation action to execute once admitted
     * @throws ParameterControllerVetoedException if a subscriber vetoes the operation
     */
    public void runVetoedVoidLifecycle(
            final ParameterControllerLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterControllerLifecycleEvent.ScopeKind scopeKind,
            final String subjectId,
            final List<String> controllerGuids,
            final Optional<String> pointGuid,
            final Optional<Integer> calculationOrderCount,
            final String operationLabel,
            final Runnable action) {
        Objects.requireNonNull(action, "action");
        runVetoedLifecycle(
                operation,
                modelIdentity,
                scopeKind,
                subjectId,
                controllerGuids,
                pointGuid,
                calculationOrderCount,
                operationLabel,
                () -> {
                    action.run();
                    return null;
                },
                ignored -> controllerGuids,
                ignored -> pointGuid);
    }

    /**
     * Executes a value-returning Parameter Controller mutation under the full {@code BeforeVeto ->
     * Before -> On -> After} lifecycle with optional GUID backfill on {@code On} and successful
     * {@code After}, entering any active {@link DeferredSemanticLifecycleScope} only after
     * synchronous veto admission.
     *
     * @param <T> result type of {@code action}
     * @param operation Parameter Controller operation kind
     * @param modelIdentity target model identity
     * @param scopeKind authoring scope kind
     * @param subjectId scoped subject identifier
     * @param beforeControllerGuids controller GUIDs reported before mutation (and on failed {@code After})
     * @param beforePointGuid point GUID reported before mutation (and on failed {@code After})
     * @param calculationOrderCount calculation-order entry count when applicable
     * @param operationLabel human-readable operation label for the veto exception message
     * @param action the mutation action to execute once admitted
     * @param afterControllerGuids mapper producing settled controller GUIDs from the result
     * @param afterPointGuid mapper producing settled point GUID from the result
     * @return the value returned by {@code action}
     * @throws ParameterControllerVetoedException if a subscriber vetoes the operation
     */
    public <T> T runVetoedLifecycle(
            final ParameterControllerLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterControllerLifecycleEvent.ScopeKind scopeKind,
            final String subjectId,
            final List<String> beforeControllerGuids,
            final Optional<String> beforePointGuid,
            final Optional<Integer> calculationOrderCount,
            final String operationLabel,
            final Supplier<T> action,
            final Function<T, List<String>> afterControllerGuids,
            final Function<T, Optional<String>> afterPointGuid) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(afterControllerGuids, "afterControllerGuids");
        Objects.requireNonNull(afterPointGuid, "afterPointGuid");
        vetoOrThrow(
                operation,
                modelIdentity,
                scopeKind,
                subjectId,
                beforeControllerGuids,
                beforePointGuid,
                calculationOrderCount,
                operationLabel);
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    before(
                            operation,
                            modelIdentity,
                            scopeKind,
                            subjectId,
                            beforeControllerGuids,
                            beforePointGuid,
                            calculationOrderCount);
                    boolean succeeded = false;
                    List<String> settledControllerGuids = beforeControllerGuids;
                    Optional<String> settledPointGuid = beforePointGuid;
                    try {
                        final T result = action.get();
                        final List<String> updatedControllerGuids = afterControllerGuids.apply(result);
                        if (updatedControllerGuids != null) {
                            settledControllerGuids = updatedControllerGuids;
                        }
                        final Optional<String> updatedPointGuid = afterPointGuid.apply(result);
                        if (updatedPointGuid != null) {
                            settledPointGuid = updatedPointGuid;
                        }
                        on(
                                operation,
                                modelIdentity,
                                scopeKind,
                                subjectId,
                                settledControllerGuids,
                                settledPointGuid,
                                calculationOrderCount);
                        succeeded = true;
                        return result;
                    } finally {
                        after(
                                operation,
                                modelIdentity,
                                scopeKind,
                                subjectId,
                                settledControllerGuids,
                                settledPointGuid,
                                calculationOrderCount,
                                succeeded);
                    }
                },
                ignored -> true);
    }
}
