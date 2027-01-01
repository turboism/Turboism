package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Validation, pre-flight resolution, and native host mutation helpers for Parameter Controller
 * point operations ({@code upsert-point}, {@code move-point}, {@code remove-point}).
 */
final class ParameterControllerPointOps {

    record PreparedUpsertPoint(Object groupSet, Object existing) {}

    record PreparedMovePoint(Object groupSet, Object existing, boolean artMesh) {}

    record PreparedRemovePoint(Object groupSet, Object existing) {}

    private final ParameterControllerHostSupport bridge;

    ParameterControllerPointOps(final ParameterControllerHostSupport hostSupport) {
        this.bridge = Objects.requireNonNull(hostSupport, "hostSupport");
    }

    void validateUpsertPointArgs(
            final ParameterControllers.PointSpec spec, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(spec, "spec");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
    }

    PreparedUpsertPoint prepareUpsertPoint(
            final VerifiedMemberResolver resolver, final Object track, final ParameterControllers.PointSpec spec) {
        final Object groupSet = bridge.requireGroupSet(resolver, track);
        final Object existing =
                spec.pointGuid() == null ? null : bridge.findPointByGuid(resolver, groupSet, spec.pointGuid());
        if (spec.pointGuid() != null && existing == null) {
            throw new NoSuchElementException("Parameter controller point not found: " + spec.pointGuid());
        }
        if (existing != null) {
            bridge.requireMatchingPointKind(resolver, existing, spec.kind());
        }
        return new PreparedUpsertPoint(groupSet, existing);
    }

    String admitUpsertPoint(
            final VerifiedMemberResolver resolver,
            final PhysicsAuthoringRuntime authoringRuntime,
            final Object edit,
            final String transactionLabel,
            final PreparedUpsertPoint prepared,
            final ParameterControllers.PointSpec spec) {
        final Object point;
        if (prepared.existing() != null) {
            point = prepared.existing();
            authoringRuntime.admitSimpleUndo(edit, transactionLabel, point, () -> {});
            bridge.applyPointSpecToHostPoint(resolver, point, spec);
        } else {
            point = bridge.createHostPoint(resolver, spec);
            bridge.admitUndoIfPresent(
                    resolver,
                    edit,
                    bridge.handles().paramCtrlGroupSetAddPoint().invoke(prepared.groupSet(), point),
                    transactionLabel);
        }
        final String guid =
                bridge.guidValue(resolver, bridge.handles().paramCtrlPointGuid().invoke(point));
        bridge.handles().paramCtrlGroupSetSetDirty().invoke(prepared.groupSet());
        return guid;
    }

    void validateMovePointArgs(
            final String pointGuid,
            final ParameterControllers.PointPosition position,
            final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(pointGuid, "pointGuid");
        Objects.requireNonNull(position, "position");
        if (pointGuid.isBlank()) {
            throw new IllegalArgumentException("pointGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
    }

    PreparedMovePoint prepareMovePoint(
            final VerifiedMemberResolver resolver,
            final Object track,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        final Object groupSet = bridge.requireGroupSet(resolver, track);
        final Object existing = bridge.findPointByGuid(resolver, groupSet, pointGuid);
        if (existing == null) {
            throw new NoSuchElementException("Parameter controller point not found: " + pointGuid);
        }
        final boolean isArtMesh = bridge.handles().artMeshParamCtrlPointClass().isInstance(existing);
        final boolean isInstantDrag =
                !isArtMesh && bridge.handles().instantDragEditPointClass().isInstance(existing);
        if (!isArtMesh && !isInstantDrag) {
            throw new UnsupportedOperationException(
                    "Cannot move unsupported Parameter Controller point subtype: " + pointGuid);
        }
        if (isInstantDrag) {
            if (position.drawableId() != null || position.triangle() != null) {
                throw new IllegalArgumentException(
                        "INSTANT_DRAG points only support canvasPosition updates, not drawableId or triangle.");
            }
            if (position.canvasPosition() == null) {
                throw new IllegalArgumentException("INSTANT_DRAG move requires non-null canvasPosition.");
            }
        }
        return new PreparedMovePoint(groupSet, existing, isArtMesh);
    }

    void admitMovePoint(
            final VerifiedMemberResolver resolver,
            final PhysicsAuthoringRuntime authoringRuntime,
            final Object edit,
            final String transactionLabel,
            final PreparedMovePoint prepared,
            final ParameterControllers.PointPosition position) {
        authoringRuntime.admitSimpleUndo(edit, transactionLabel, prepared.existing(), () -> {});
        if (prepared.artMesh()) {
            if (position.drawableId() != null) {
                final Object drawableIdObj = bridge.handles().drawableIdCreate().construct(position.drawableId());
                bridge.handles().artMeshParamCtrlPointSetOwnerArtMeshId().invoke(prepared.existing(), drawableIdObj);
            }
            if (position.triangle() != null) {
                final Object triObj = bridge.createHostTriangle(resolver, position.triangle());
                bridge.handles().artMeshParamCtrlPointSetTriangle().invoke(prepared.existing(), triObj);
            }
            if (position.canvasPosition() != null) {
                final Object recovery =
                        bridge.handles().artMeshParamCtrlPointRecoveryPoint().invoke(prepared.existing());
                if (recovery != null) {
                    bridge.handles()
                            .vector2Set()
                            .invoke(
                                    recovery,
                                    Float.valueOf(position.canvasPosition().x()),
                                    Float.valueOf(position.canvasPosition().y()));
                }
            }
        } else {
            final Object canvasPos =
                    bridge.handles().instantDragEditPointCanvasPos().invoke(prepared.existing());
            if (canvasPos != null) {
                bridge.handles()
                        .vector2Set()
                        .invoke(
                                canvasPos,
                                Float.valueOf(position.canvasPosition().x()),
                                Float.valueOf(position.canvasPosition().y()));
            }
        }
        bridge.handles().paramCtrlGroupSetSetDirty().invoke(prepared.groupSet());
    }

    void validateRemovePointArgs(final String pointGuid, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(pointGuid, "pointGuid");
        if (pointGuid.isBlank()) {
            throw new IllegalArgumentException("pointGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
    }

    PreparedRemovePoint prepareRemovePoint(
            final VerifiedMemberResolver resolver, final Object track, final String pointGuid) {
        final Object groupSet = bridge.requireGroupSet(resolver, track);
        final Object existing = bridge.findPointByGuid(resolver, groupSet, pointGuid);
        if (existing == null) {
            throw new NoSuchElementException("Parameter controller point not found: " + pointGuid);
        }
        final String referencingMarker = bridge.findReferencingMarkerGuid(resolver, groupSet, pointGuid);
        if (referencingMarker != null) {
            throw new IllegalStateException("Cannot remove Parameter Controller point '"
                    + pointGuid
                    + "' because it is still referenced by controller '"
                    + referencingMarker
                    + "'.");
        }
        return new PreparedRemovePoint(groupSet, existing);
    }

    void admitRemovePoint(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String transactionLabel,
            final PreparedRemovePoint prepared) {
        bridge.admitUndoIfPresent(
                resolver,
                edit,
                bridge.handles().paramCtrlGroupSetRemovePoint().invoke(prepared.groupSet(), prepared.existing()),
                transactionLabel);
        bridge.handles().paramCtrlGroupSetSetDirty().invoke(prepared.groupSet());
    }
}
