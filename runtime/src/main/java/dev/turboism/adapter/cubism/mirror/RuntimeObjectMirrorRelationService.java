package dev.turboism.adapter.cubism.mirror;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredResult;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationListener;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncResult;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Objects;

/**
 * Permission-checked, plugin-scoped runtime facade for {@link ObjectMirrorRelationService}.
 */
public final class RuntimeObjectMirrorRelationService implements ObjectMirrorRelationService {

    private static final String OP_READ = "cubism.mirror-relation.read";
    private static final String OP_WRITE = "cubism.mirror-relation.write";

    private final String pluginId;
    private final PermissionChecker permissions;
    private final MirrorRelationCoordinator coordinator;
    private final DisposableScope scope;

    /**
     * Creates a plugin-scoped mirror relation facade tied to {@code scope}.
     *
     * @param pluginId owning plugin identifier
     * @param permissions permission checker for the owning plugin
     * @param coordinator session-owned mirror relation coordinator
     * @param scope plugin lifecycle scope cleaning up registrations on unload
     */
    public RuntimeObjectMirrorRelationService(
            final String pluginId,
            final PermissionChecker permissions,
            final MirrorRelationCoordinator coordinator,
            final DisposableScope scope) {
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.scope = Objects.requireNonNull(scope, "scope");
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
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_WRITE);
        final Registration reg = coordinator.activateRelation(pluginId, relation, listener);
        scope.register(reg);
        return reg;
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
