package dev.turboism.adapter.cubism.mirror;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredResult;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationListener;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncResult;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Permission-checked, plugin-scoped runtime facade for {@link ObjectMirrorRelationService}.
 */
public final class RuntimeObjectMirrorRelationService
        implements ObjectMirrorRelationService, DeferredSemanticLifecycleScope.VetoGuarded {

    private static final String OP_READ = "cubism.mirror-relation.read";
    private static final String OP_WRITE = "cubism.mirror-relation.write";
    private static final int BROKER_SUBSCRIPTION_COUNT = 3;

    /**
     * Callback seam bridging an admitted mirror-relation write into the session's semantic
     * operation lifecycle coordinator without coupling {@code adapter.cubism.mirror} to
     * {@code adapter.cubism.lifecycle}.
     */
    @FunctionalInterface
    public interface SemanticLifecycleRunner {
        /**
         * Wraps an admitted mirror-relation write in semantic lifecycle phases.
         *
         * @param operation semantic Cubism operation constant
         * @param origin origin of the semantic operation
         * @param subjectId optional subject identifier
         * @param admittedOutcome supplier executing the admitted write and returning {@code true}
         *     when confirmed
         */
        void run(
                CubismOperation operation,
                CubismOperationOrigin origin,
                Optional<String> subjectId,
                BooleanSupplier admittedOutcome);
    }

    private final String pluginId;
    private final PermissionChecker permissions;
    private final MirrorRelationCoordinator coordinator;
    private final DisposableScope scope;
    private final RuntimeEventBroker eventBroker;
    private final PluginEventOwnerKey eventOwner;
    private final SemanticLifecycleRunner semanticLifecycle;
    private final MirrorRelationLifecycleEvents lifecycleEvents;
    private final Function<DuplicateMirroredRequest, DuplicateMirroredResult> duplicateWriter;
    private final BiFunction<MirrorRelationDefinition, MirrorDirection, MirrorSyncResult> syncWriter;
    private final BiConsumer<String, List<String>> selectWriter;

    /**
     * Creates a plugin-scoped mirror relation facade tied to {@code scope} and bridging
     * {@link MirrorRelationListener} callbacks through {@code eventBroker} under {@code eventOwner}.
     *
     * @param pluginId owning plugin identifier
     * @param permissions permission checker for the owning plugin
     * @param coordinator session-owned mirror relation coordinator
     * @param scope plugin lifecycle scope cleaning up registrations on unload
     * @param eventBroker session event broker used for asynchronous listener delivery
     * @param eventOwner admitted plugin generation owner key for unload-barrier isolation
     */
    public RuntimeObjectMirrorRelationService(
            final String pluginId,
            final PermissionChecker permissions,
            final MirrorRelationCoordinator coordinator,
            final DisposableScope scope,
            final RuntimeEventBroker eventBroker,
            final PluginEventOwnerKey eventOwner) {
        this(
                pluginId,
                permissions,
                coordinator,
                scope,
                eventBroker,
                eventOwner,
                null,
                new MirrorRelationLifecycleEvents());
    }

    /**
     * Creates a plugin-scoped mirror relation facade with session-owned semantic and domain
     * lifecycle event publishers.
     *
     * @param pluginId owning plugin identifier
     * @param permissions permission checker for the owning plugin
     * @param coordinator session-owned mirror relation coordinator
     * @param scope plugin lifecycle scope cleaning up registrations on unload
     * @param eventBroker session event broker used for asynchronous listener delivery
     * @param eventOwner admitted plugin generation owner key for unload-barrier isolation
     * @param semanticLifecycle optional session semantic operation lifecycle runner
     * @param lifecycleEvents session mirror relation lifecycle event publisher
     */
    public RuntimeObjectMirrorRelationService(
            final String pluginId,
            final PermissionChecker permissions,
            final MirrorRelationCoordinator coordinator,
            final DisposableScope scope,
            final RuntimeEventBroker eventBroker,
            final PluginEventOwnerKey eventOwner,
            final SemanticLifecycleRunner semanticLifecycle,
            final MirrorRelationLifecycleEvents lifecycleEvents) {
        this(
                pluginId,
                permissions,
                coordinator,
                scope,
                eventBroker,
                eventOwner,
                semanticLifecycle,
                lifecycleEvents,
                Objects.requireNonNull(coordinator, "coordinator")::duplicateMirrored,
                coordinator::syncNow,
                coordinator::selectTargets);
    }

    RuntimeObjectMirrorRelationService(
            final String pluginId,
            final PermissionChecker permissions,
            final MirrorRelationCoordinator coordinator,
            final DisposableScope scope,
            final RuntimeEventBroker eventBroker,
            final PluginEventOwnerKey eventOwner,
            final SemanticLifecycleRunner semanticLifecycle,
            final MirrorRelationLifecycleEvents lifecycleEvents,
            final Function<DuplicateMirroredRequest, DuplicateMirroredResult> duplicateWriter,
            final BiFunction<MirrorRelationDefinition, MirrorDirection, MirrorSyncResult> syncWriter,
            final BiConsumer<String, List<String>> selectWriter) {
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
        this.eventOwner = Objects.requireNonNull(eventOwner, "eventOwner");
        this.semanticLifecycle = semanticLifecycle;
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
        this.duplicateWriter = Objects.requireNonNull(duplicateWriter, "duplicateWriter");
        this.syncWriter = Objects.requireNonNull(syncWriter, "syncWriter");
        this.selectWriter = Objects.requireNonNull(selectWriter, "selectWriter");
        this.scope.register(() -> coordinator.clearPlugin(pluginId));
    }

    @Override
    public boolean isAvailable() {
        return coordinator.isAvailable();
    }

    @Override
    public TopologyCheckResult validateTopology(
            final String modelGuid,
            final MirrorRelationTarget left,
            final MirrorRelationTarget right,
            final MirrorAxisSpec axis) {
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, OP_READ);
        return coordinator.validateTopology(modelGuid, left, right, axis);
    }

    @Override
    public DuplicateMirroredResult duplicateMirrored(final DuplicateMirroredRequest request) {
        Objects.requireNonNull(request, "request");
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_WRITE);
        final Optional<String> detail =
                MirrorRelationLifecycleEvents.nonBlankOptional(request.sourceGuid() + "->" + request.mirroredName());
        return executeVetoGuardedWrite(
                MirrorRelationLifecycleEvent.Operation.DUPLICATE_MIRRORED,
                CubismOperation.DUPLICATE_MIRRORED_OBJECT,
                request.modelGuid(),
                Optional.empty(),
                detail,
                MirrorRelationLifecycleEvents.nonBlankOptional(request.sourceGuid()),
                reason -> DuplicateMirroredResult.failed("Duplicate mirrored object vetoed by subscriber: " + reason),
                () -> duplicateWriter.apply(request),
                result -> result != null && result.succeeded());
    }

    @Override
    public MirrorSyncResult syncNow(final MirrorRelationDefinition relation, final MirrorDirection direction) {
        Objects.requireNonNull(relation, "relation");
        Objects.requireNonNull(direction, "direction");
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_WRITE);
        final Optional<String> relationId = MirrorRelationLifecycleEvents.nonBlankOptional(relation.relationId());
        return executeVetoGuardedWrite(
                MirrorRelationLifecycleEvent.Operation.SYNC_NOW,
                CubismOperation.SYNC_MIRROR_RELATION,
                relation.modelGuid(),
                relationId,
                Optional.of(direction.name()),
                relationId,
                reason -> MirrorSyncResult.failed("Mirror relation sync vetoed by subscriber: " + reason),
                () -> syncWriter.apply(relation, direction),
                result -> result != null && result.succeeded());
    }

    @Override
    public Registration activateRelation(
            final MirrorRelationDefinition relation, final MirrorRelationListener listener) {
        Objects.requireNonNull(relation, "relation");
        Objects.requireNonNull(listener, "listener");
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_WRITE);
        final Optional<String> relationId = MirrorRelationLifecycleEvents.nonBlankOptional(relation.relationId());
        final Optional<String> detail = MirrorRelationLifecycleEvents.nonBlankOptional(relation.displayName());
        return executeVetoGuardedWrite(
                MirrorRelationLifecycleEvent.Operation.ACTIVATE_RELATION,
                CubismOperation.ACTIVATE_MIRROR_RELATION,
                relation.modelGuid(),
                relationId,
                detail,
                relationId,
                reason -> {
                    throw new LifecycleOperationVetoedException("Activate mirror relation", reason);
                },
                () -> activateRelationAdmitted(relation, listener),
                Objects::nonNull);
    }

    private Registration activateRelationAdmitted(
            final MirrorRelationDefinition relation, final MirrorRelationListener listener) {
        final String modelGuid = relation.modelGuid();
        final String relationId = relation.relationId();
        final Object registrationToken = new Object();
        final AtomicBoolean closed = new AtomicBoolean();
        final List<Registration> brokerRegistrations = new ArrayList<>(BROKER_SUBSCRIPTION_COUNT);
        final AtomicReference<Registration> coordinatorRegistration = new AtomicReference<>();
        final AtomicReference<Registration> scopeRegistration = new AtomicReference<>();
        final Registration composite;
        try {
            // Use subscribeInternal so legacy plugins holding only TURBOISM_CUBISM_MODEL_WRITE
            // (without TURBOISM_CUBISM_MODEL_OBSERVE) continue to receive their own relation
            // callbacks via the plugin's async mailbox, slow-callback diagnostics, and unload barrier.
            brokerRegistrations.add(eventBroker.subscribeInternal(
                    eventOwner, MirrorConflictEvent.class, EventPriority.NORMAL, event -> {
                        if (!closed.get()
                                && modelGuid.equals(event.modelGuid())
                                && relationId.equals(event.relationId())
                                && coordinator.isRegistrationActive(modelGuid, relationId, registrationToken)) {
                            listener.onSimultaneousEditBlocked(event);
                        }
                    }));
            brokerRegistrations.add(eventBroker.subscribeInternal(
                    eventOwner, MirrorRelationHealthEvent.class, EventPriority.NORMAL, event -> {
                        if (!closed.get()
                                && modelGuid.equals(event.modelGuid())
                                && relationId.equals(event.relationId())
                                && coordinator.isRegistrationActive(modelGuid, relationId, registrationToken)) {
                            listener.onHealthChanged(event);
                        }
                    }));
            brokerRegistrations.add(eventBroker.subscribeInternal(
                    eventOwner, MirrorParametersAutoMappedEvent.class, EventPriority.NORMAL, event -> {
                        if (!closed.get()
                                && modelGuid.equals(event.modelGuid())
                                && relationId.equals(event.relationId())
                                && coordinator.isRegistrationActive(modelGuid, relationId, registrationToken)) {
                            listener.onParametersAutoMapped(event.relationId(), event.updatedRules());
                        }
                    }));
            final List<Registration> committedBrokerRegistrations = List.copyOf(brokerRegistrations);
            composite = () -> {
                if (!closed.compareAndSet(false, true)) {
                    return;
                }
                final Throwable failure = closeAllMergingFailures(
                        coordinatorRegistration.getAndSet(null), committedBrokerRegistrations, null);
                if (failure != null) {
                    throw FatalErrors.propagate(failure);
                }
            };
            final Runnable retireOnReplace = () -> {
                final Registration handle = scopeRegistration.getAndSet(null);
                if (handle != null) {
                    handle.close();
                } else {
                    composite.close();
                }
            };
            coordinatorRegistration.set(
                    coordinator.activateRelation(pluginId, relation, registrationToken, retireOnReplace));
            final Registration scopeHandle = scope.register(composite);
            scopeRegistration.set(scopeHandle);
            if (closed.get()) {
                scopeHandle.close();
            }
        } catch (final Throwable failure) {
            // @containment-exempt: roll back partial registrations before rethrowing activation failure
            closed.set(true);
            throw FatalErrors.propagate(
                    closeAllMergingFailures(coordinatorRegistration.getAndSet(null), brokerRegistrations, failure));
        }
        return () -> {
            final Registration handle = scopeRegistration.getAndSet(null);
            if (handle != null) {
                handle.close();
            }
            composite.close();
        };
    }

    private static Throwable closeAllMergingFailures(
            final Registration coordinatorRegistration,
            final List<Registration> brokerRegistrations,
            final Throwable primaryFailure) {
        Throwable merged = primaryFailure;
        if (coordinatorRegistration != null) {
            try {
                coordinatorRegistration.close();
            } catch (final Throwable closeFailure) {
                // @containment-exempt: release mirror relation and broker subscriptions before propagating
                merged = FatalErrors.mergeForCleanup(merged, closeFailure);
            }
        }
        for (int i = brokerRegistrations.size() - 1; i >= 0; i--) {
            try {
                brokerRegistrations.get(i).close();
            } catch (final Throwable closeFailure) {
                // @containment-exempt: release every mirror relation and broker subscription before propagating
                merged = FatalErrors.mergeForCleanup(merged, closeFailure);
            }
        }
        return merged;
    }

    @Override
    public void updateRelation(final MirrorRelationDefinition relation) {
        Objects.requireNonNull(relation, "relation");
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_WRITE);
        final Optional<String> relationId = MirrorRelationLifecycleEvents.nonBlankOptional(relation.relationId());
        final Optional<String> detail = MirrorRelationLifecycleEvents.nonBlankOptional(relation.displayName());
        executeVetoGuardedWrite(
                MirrorRelationLifecycleEvent.Operation.UPDATE_RELATION,
                CubismOperation.UPDATE_MIRROR_RELATION,
                relation.modelGuid(),
                relationId,
                detail,
                relationId,
                reason -> {
                    throw new LifecycleOperationVetoedException("Update mirror relation", reason);
                },
                () -> {
                    coordinator.updateRelation(pluginId, relation);
                    return Boolean.TRUE;
                },
                Boolean::booleanValue);
    }

    @Override
    public List<MirrorBoundParameterInfo> inspectBoundParameters(
            final String modelGuid, final MirrorObjectKind kind, final String objectGuid) {
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, OP_READ);
        return coordinator.inspectBoundParameters(modelGuid, kind, objectGuid);
    }

    @Override
    public List<MirrorBoundParameterInfo> listModelParameters(final String modelGuid) {
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, OP_READ);
        return coordinator.listModelParameters(modelGuid);
    }

    @Override
    public MirrorRelationTarget resolveTarget(
            final String modelGuid, final MirrorObjectKind kind, final String objectIdOrGuid) {
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, OP_READ);
        return coordinator.resolveTarget(modelGuid, kind, objectIdOrGuid);
    }

    @Override
    public void selectTargets(final String modelGuid, final List<String> objectGuids) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        if (modelGuid.isBlank()) {
            throw new IllegalArgumentException("modelGuid must not be blank");
        }
        Objects.requireNonNull(objectGuids, "objectGuids");
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_WRITE);
        executeVetoGuardedWrite(
                MirrorRelationLifecycleEvent.Operation.SELECT_TARGETS,
                CubismOperation.CHANGE_SELECTION,
                modelGuid,
                Optional.empty(),
                Optional.of("count=" + objectGuids.size()),
                MirrorRelationLifecycleEvents.nonBlankOptional(modelGuid),
                reason -> {
                    throw new LifecycleOperationVetoedException("Select mirror targets", reason);
                },
                () -> {
                    selectWriter.accept(modelGuid, objectGuids);
                    return Boolean.TRUE;
                },
                Boolean::booleanValue);
    }

    private <T> T executeVetoGuardedWrite(
            final MirrorRelationLifecycleEvent.Operation domainOperation,
            final CubismOperation semanticOperation,
            final String modelGuid,
            final Optional<String> relationId,
            final Optional<String> detail,
            final Optional<String> semanticSubjectId,
            final Function<String, T> onVetoed,
            final Supplier<T> hostWrite,
            final Predicate<T> succeededPredicate) {
        if (lifecycleEvents.isActiveOnCurrentThread()) {
            return hostWrite.get();
        }
        final Supplier<T> guardedAction = () -> {
            final Optional<String> vetoReason = lifecycleEvents.veto(domainOperation, modelGuid, relationId, detail);
            if (vetoReason.isPresent()) {
                return onVetoed.apply(vetoReason.get());
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        lifecycleEvents.before(domainOperation, modelGuid, relationId, detail);
                        boolean succeeded = false;
                        try {
                            final T result = lifecycleEvents.runWithinActiveScope(hostWrite);
                            succeeded = succeededPredicate.test(result);
                            if (succeeded) {
                                lifecycleEvents.on(domainOperation, modelGuid, relationId, detail);
                            }
                            return result;
                        } finally {
                            lifecycleEvents.after(domainOperation, modelGuid, relationId, detail, succeeded);
                        }
                    },
                    succeededPredicate);
        };
        if (semanticLifecycle != null) {
            return DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admittedOutcome -> semanticLifecycle.run(
                            semanticOperation, CubismOperationOrigin.TURBOISM_API, semanticSubjectId, admittedOutcome),
                    guardedAction);
        }
        return guardedAction.get();
    }
}
