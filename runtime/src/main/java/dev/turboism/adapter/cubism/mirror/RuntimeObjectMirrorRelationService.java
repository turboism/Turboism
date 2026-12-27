package dev.turboism.adapter.cubism.mirror;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.PermissionChecker;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Permission-checked, plugin-scoped runtime facade for {@link ObjectMirrorRelationService}.
 */
public final class RuntimeObjectMirrorRelationService implements ObjectMirrorRelationService {

    private static final String OP_READ = "cubism.mirror-relation.read";
    private static final String OP_WRITE = "cubism.mirror-relation.write";
    private static final int BROKER_SUBSCRIPTION_COUNT = 3;

    private final String pluginId;
    private final PermissionChecker permissions;
    private final MirrorRelationCoordinator coordinator;
    private final DisposableScope scope;
    private final RuntimeEventBroker eventBroker;
    private final PluginEventOwnerKey eventOwner;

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
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
        this.eventOwner = Objects.requireNonNull(eventOwner, "eventOwner");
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
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_WRITE);
        return coordinator.duplicateMirrored(request);
    }

    @Override
    public MirrorSyncResult syncNow(final MirrorRelationDefinition relation, final MirrorDirection direction) {
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_WRITE);
        return coordinator.syncNow(relation, direction);
    }

    @Override
    public Registration activateRelation(
            final MirrorRelationDefinition relation, final MirrorRelationListener listener) {
        Objects.requireNonNull(relation, "relation");
        Objects.requireNonNull(listener, "listener");
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_WRITE);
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
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_WRITE);
        coordinator.updateRelation(pluginId, relation);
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
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_WRITE);
        coordinator.selectTargets(modelGuid, objectGuids);
    }
}
