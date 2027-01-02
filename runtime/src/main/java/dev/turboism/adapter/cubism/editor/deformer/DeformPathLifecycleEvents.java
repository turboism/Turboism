package dev.turboism.adapter.cubism.editor.deformer;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.deformpath.DeformPathLifecycleEvent;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Session-scoped publisher for {@link DeformPathLifecycleEvent} states emitted by
 * {@link NativeDeformPathBridge}.
 *
 * <p>Reuses {@link RuntimeLifecycleEventPublisher} for broker attachment, session-close detachment,
 * synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code On}/{@code After}
 * publication, and guards against nested reentrant publication on the same thread.</p>
 */
public final class DeformPathLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Deform path lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned deform path observations and vetoes.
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
     * Reports whether the current thread is already inside an active deform-path lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested deform-path write
     * calls on the same thread do not double-publish {@link DeformPathLifecycleEvent} phases.
     *
     * @param <T> return type of {@code action}
     * @param action work to execute inside the active scope
     * @return value returned by {@code action}
     */
    public <T> T runWithinActiveScope(final Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        final int previous = ACTIVE_DEPTH.get();
        ACTIVE_DEPTH.set(previous + 1);
        try {
            return action.get();
        } finally {
            if (previous == 0) {
                ACTIVE_DEPTH.remove();
            } else {
                ACTIVE_DEPTH.set(previous);
            }
        }
    }

    @FunctionalInterface
    interface TargetUpdateAction {
        DeformPathService.TargetUpdatedCurve run() throws ReflectiveOperationException;
    }

    DeformPathService.TargetUpdatedCurve runTargetPointsUpdate(
            final DeformPathLifecycleEvent.Operation operation,
            final DeformPathService.TargetUpdatePointsRequest request,
            final Optional<String> resolvedCurveId,
            final boolean propagate,
            final String hostFailureMessage,
            final TargetUpdateAction action) {
        final Optional<String> detail = Optional.of(
                operation == DeformPathLifecycleEvent.Operation.UPDATE_POINTS
                        ? "deform-path:update-points"
                        : "deform-path:update-target-points");
        return runVetoedLifecycle(
                operation,
                request.target().type(),
                request.target().id(),
                resolvedCurveId,
                request.points().size(),
                propagate,
                detail,
                () -> {
                    try {
                        return action.run();
                    } catch (ReflectiveOperationException | LinkageError failure) {
                        throw new IllegalStateException(hostFailureMessage, failure);
                    }
                },
                Objects::nonNull,
                updated -> updated == null ? Optional.empty() : Optional.ofNullable(updated.curveId()));
    }

    /**
     * Consults the synchronous {@link DeformPathLifecycleEvent.BeforeVeto} state.
     *
     * @param operation deform path update operation
     * @param targetType target object family
     * @param targetId target object identifier
     * @param curveId optional curve identifier
     * @param pointCount number of control points
     * @param propagateDeformation whether deformation propagation is active
     * @param detail optional operation detail
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final DeformPathLifecycleEvent.Operation operation,
            final DeformPathService.TargetType targetType,
            final String targetId,
            final Optional<String> curveId,
            final int pointCount,
            final boolean propagateDeformation,
            final Optional<String> detail) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(targetType, "targetType");
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(curveId, "curveId");
        Objects.requireNonNull(detail, "detail");
        return publisher.veto(DeformPathLifecycleEvent.BeforeVeto.class, () -> {
            final DeformPathLifecycleEvent.BeforeVeto.Callback callback =
                    DeformPathLifecycleEvent.BeforeVeto.openCallback(
                            operation, targetType, targetId, curveId, pointCount, propagateDeformation, detail);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public DeformPathLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted deform path update is starting.
     *
     * @param operation deform path update operation
     * @param targetType target object family
     * @param targetId target object identifier
     * @param curveId optional curve identifier
     * @param pointCount number of control points
     * @param propagateDeformation whether deformation propagation is active
     * @param detail optional operation detail
     */
    public void before(
            final DeformPathLifecycleEvent.Operation operation,
            final DeformPathService.TargetType targetType,
            final String targetId,
            final Optional<String> curveId,
            final int pointCount,
            final boolean propagateDeformation,
            final Optional<String> detail) {
        publisher.publishSync(new DeformPathLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(targetType, "targetType"),
                Objects.requireNonNull(targetId, "targetId"),
                Objects.requireNonNull(curveId, "curveId"),
                pointCount,
                propagateDeformation,
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a deform path update succeeded on the host.
     *
     * @param operation deform path update operation
     * @param targetType target object family
     * @param targetId target object identifier
     * @param curveId optional curve identifier
     * @param pointCount number of control points
     * @param propagateDeformation whether deformation propagation is active
     * @param detail optional operation detail
     */
    public void on(
            final DeformPathLifecycleEvent.Operation operation,
            final DeformPathService.TargetType targetType,
            final String targetId,
            final Optional<String> curveId,
            final int pointCount,
            final boolean propagateDeformation,
            final Optional<String> detail) {
        publisher.publish(new DeformPathLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(targetType, "targetType"),
                Objects.requireNonNull(targetId, "targetId"),
                Objects.requireNonNull(curveId, "curveId"),
                pointCount,
                propagateDeformation,
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a deform path update settled.
     *
     * @param operation deform path update operation
     * @param targetType target object family
     * @param targetId target object identifier
     * @param curveId optional curve identifier
     * @param pointCount number of control points
     * @param propagateDeformation whether deformation propagation is active
     * @param detail optional operation detail
     * @param succeeded whether the update completed successfully
     */
    public void after(
            final DeformPathLifecycleEvent.Operation operation,
            final DeformPathService.TargetType targetType,
            final String targetId,
            final Optional<String> curveId,
            final int pointCount,
            final boolean propagateDeformation,
            final Optional<String> detail,
            final boolean succeeded) {
        publisher.publish(new DeformPathLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(targetType, "targetType"),
                Objects.requireNonNull(targetId, "targetId"),
                Objects.requireNonNull(curveId, "curveId"),
                pointCount,
                propagateDeformation,
                Objects.requireNonNull(detail, "detail"),
                succeeded));
    }

    /**
     * Executes a deform path update under the full {@code BeforeVeto -> Before -> On -> After}
     * lifecycle and enters any active {@link DeferredSemanticLifecycleScope} only after synchronous
     * veto admission.
     *
     * @param <T> result type of {@code action}
     * @param operation deform path update operation
     * @param targetType target object family
     * @param targetId target object identifier
     * @param curveId optional curve identifier before execution
     * @param pointCount number of control points
     * @param propagateDeformation whether deformation propagation is active
     * @param detail optional operation detail
     * @param action mutation action to execute once admitted
     * @param confirmedPredicate predicate deciding whether the result confirms the mutation
     * @param afterCurveIdExtractor extractor for resolved curve identifier after mutation
     * @return value returned by {@code action}
     */
    public <T> T runVetoedLifecycle(
            final DeformPathLifecycleEvent.Operation operation,
            final DeformPathService.TargetType targetType,
            final String targetId,
            final Optional<String> curveId,
            final int pointCount,
            final boolean propagateDeformation,
            final Optional<String> detail,
            final Supplier<T> action,
            final Predicate<T> confirmedPredicate,
            final Function<T, Optional<String>> afterCurveIdExtractor) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(confirmedPredicate, "confirmedPredicate");
        Objects.requireNonNull(afterCurveIdExtractor, "afterCurveIdExtractor");
        if (isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, confirmedPredicate);
        }
        final Optional<String> vetoReason =
                veto(operation, targetType, targetId, curveId, pointCount, propagateDeformation, detail);
        if (vetoReason.isPresent()) {
            throw new LifecycleOperationVetoedException("deform-path", vetoReason.get());
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    before(operation, targetType, targetId, curveId, pointCount, propagateDeformation, detail);
                    boolean succeeded = false;
                    Optional<String> finalCurveId = curveId;
                    try {
                        final T result = runWithinActiveScope(action);
                        final Optional<String> extracted = afterCurveIdExtractor.apply(result);
                        if (extracted != null
                                && extracted.isPresent()
                                && !extracted.get().isBlank()) {
                            finalCurveId = extracted;
                        }
                        if (confirmedPredicate.test(result)) {
                            on(operation, targetType, targetId, finalCurveId, pointCount, propagateDeformation, detail);
                            succeeded = true;
                        }
                        return result;
                    } finally {
                        after(
                                operation,
                                targetType,
                                targetId,
                                finalCurveId,
                                pointCount,
                                propagateDeformation,
                                detail,
                                succeeded);
                    }
                },
                confirmedPredicate);
    }

    /**
     * Returns a detached publisher instance for standalone services and tests without a session broker.
     *
     * @return a detached publisher
     */
    public static DeformPathLifecycleEvents disabled() {
        return new DeformPathLifecycleEvents();
    }
}
