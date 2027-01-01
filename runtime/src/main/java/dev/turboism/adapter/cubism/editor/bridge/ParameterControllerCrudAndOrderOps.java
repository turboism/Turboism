package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;

/**
 * Validation, pre-flight resolution, and native host mutation helpers for Parameter Controller
 * CRUD, JSON import, and calculation-order operations.
 */
final class ParameterControllerCrudAndOrderOps {

    record PreparedUpsertController(
            Object groupSet, Object existing, Object targetMarker, List<Object> preResolvedPoints) {}

    private final ParameterControllerHostSupport bridge;

    ParameterControllerCrudAndOrderOps(final ParameterControllerHostSupport hostSupport) {
        this.bridge = Objects.requireNonNull(hostSupport, "hostSupport");
    }

    void validateUpsertControllerArgs(
            final VerifiedMemberResolver resolver,
            final PhysicsAuthoringRuntime authoringRuntime,
            final ParameterControllers.ControllerSpec spec) {
        Objects.requireNonNull(spec, "spec");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
        if (spec.selectLock() != null && !bridge.supportsSelectLock(resolver)) {
            throw new UnsupportedOperationException(
                    "Parameter Controller selectLock requires Cubism Editor 5.3+ verified selectors.");
        }
    }

    PreparedUpsertController prepareUpsertController(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object track,
            final ParameterControllers.ControllerSpec spec) {
        final Object groupSet = bridge.requireGroupSet(resolver, track);
        final Object existing = spec.controllerGuid() == null
                ? null
                : bridge.findMarkerByGuid(resolver, groupSet, spec.controllerGuid());
        if (spec.controllerGuid() != null && existing == null) {
            throw new NoSuchElementException("Parameter controller marker not found: " + spec.controllerGuid());
        }
        final Object targetMarker = spec.targetTracking() == null
                ? null
                : bridge.resolveTargetMarkerInScene(
                        resolver,
                        scene,
                        track,
                        spec.targetTracking().targetControllerGuid(),
                        spec.targetTracking().targetTrackGuid());
        if (targetMarker != null) {
            final ParameterControllerKind ownerKind =
                    existing != null ? bridge.markerKind(resolver, existing) : spec.kind();
            final ParameterControllerKind targetKind = bridge.markerKind(resolver, targetMarker);
            bridge.resolveAssessorMode(
                    ownerKind, targetKind, spec.targetTracking().mode());
        }
        final List<Object> preResolvedPoints = new ArrayList<>();
        for (final String pointGuid : spec.pointGuids()) {
            final Object pt = bridge.findPointByGuid(resolver, groupSet, pointGuid);
            if (pt == null) {
                throw new NoSuchElementException("Parameter controller point not found: " + pointGuid);
            }
            preResolvedPoints.add(pt);
        }
        for (final ParameterControllers.PointSpec inlinePoint : spec.points()) {
            if (inlinePoint.pointGuid() != null) {
                final Object pt = bridge.findPointByGuid(resolver, groupSet, inlinePoint.pointGuid());
                if (pt == null) {
                    throw new NoSuchElementException(
                            "Parameter controller point not found: " + inlinePoint.pointGuid());
                }
                bridge.requireMatchingPointKind(resolver, pt, inlinePoint.kind());
            }
        }
        return new PreparedUpsertController(groupSet, existing, targetMarker, preResolvedPoints);
    }

    String admitUpsertController(
            final VerifiedMemberResolver resolver,
            final PhysicsAuthoringRuntime authoringRuntime,
            final Object edit,
            final Object scene,
            final Object track,
            final String transactionLabel,
            final PreparedUpsertController prepared,
            final ParameterControllers.ControllerSpec spec) {
        final Object groupSet = prepared.groupSet();
        final Object existing = prepared.existing();
        final List<Object> boundPoints = new ArrayList<>(prepared.preResolvedPoints());
        if (!spec.points().isEmpty()) {
            for (final ParameterControllers.PointSpec inlinePoint : spec.points()) {
                if (inlinePoint.pointGuid() != null) {
                    final Object existingPt = bridge.findPointByGuid(resolver, groupSet, inlinePoint.pointGuid());
                    authoringRuntime.admitSimpleUndo(edit, transactionLabel, existingPt, () -> {});
                    bridge.applyPointSpecToHostPoint(resolver, existingPt, inlinePoint);
                    boundPoints.add(existingPt);
                } else {
                    final Object createdPt = bridge.createHostPoint(resolver, inlinePoint);
                    bridge.admitUndoIfPresent(
                            resolver,
                            edit,
                            bridge.handles().paramCtrlGroupSetAddPoint().invoke(groupSet, createdPt),
                            transactionLabel);
                    boundPoints.add(createdPt);
                }
            }
        }
        final Object marker;
        if (existing != null) {
            marker = existing;
            authoringRuntime.admitSimpleUndo(edit, transactionLabel, marker, () -> {});
            if (!boundPoints.isEmpty()) {
                bridge.applyMarkerPointBindings(resolver, marker, spec.kind(), boundPoints);
            }
        } else {
            if (!boundPoints.isEmpty()) {
                final Object trackGuid = bridge.handles().trackSourceGuid().invoke(track);
                marker = spec.kind() == ParameterControllerKind.DIRECTION
                        ? bridge.handles()
                                .paramCtrlLineMarkerCreateWithPoints()
                                .construct(trackGuid, boundPoints.get(0), boundPoints.get(1), spec.name())
                        : bridge.handles()
                                .paramCtrlSingleMarkerCreateWithPoint()
                                .construct(trackGuid, boundPoints.get(0), spec.name());
            } else {
                marker = spec.kind() == ParameterControllerKind.DIRECTION
                        ? bridge.handles().paramCtrlLineMarkerCreate().construct()
                        : bridge.handles().paramCtrlSingleMarkerCreate().construct();
            }
            bridge.addMarkerAndAttrs(resolver, edit, track, groupSet, marker, transactionLabel);
        }
        final String resultGuid = bridge.guidValue(
                resolver, bridge.handles().paramCtrlMarkerGuid().invoke(marker));

        bridge.handles().paramCtrlMarkerSetName().invoke(marker, spec.name());
        bridge.admitUndoIfPresent(
                resolver,
                edit,
                bridge.handles().paramCtrlMarkerSetStandAlone().invoke(marker, Boolean.valueOf(spec.standAlone())),
                transactionLabel);

        bridge.reconcileControlParameters(resolver, edit, marker, spec.controlParameterIds(), transactionLabel);

        final Object assessor =
                bridge.buildTargetAssessor(resolver, marker, prepared.targetMarker(), spec.targetTracking());
        bridge.admitUndoIfPresent(
                resolver,
                edit,
                bridge.handles().paramCtrlMarkerSetTargetAssessor().invoke(marker, assessor),
                transactionLabel);

        if (spec.pointColor() != null) {
            bridge.applyPointColor(
                    resolver, edit, authoringRuntime, marker, spec.pointColor(), existing != null, transactionLabel);
        }
        if (spec.selectLock() != null) {
            bridge.handles().paramCtrlMarkerSetSelectLock().invoke(marker, spec.selectLock());
        }

        if (spec.targetTracking() != null && resultGuid != null) {
            bridge.applyWeightAttribute(
                    resolver, edit, track, resultGuid, spec.targetTracking().weight(), transactionLabel);
        }
        if (!boundPoints.isEmpty()) {
            bridge.handles().paramCtrlGroupSetSetDirty().invoke(groupSet);
        }
        bridge.refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
        return resultGuid;
    }

    void validateRemoveControllerArgs(final String markerId, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(markerId, "markerId");
        if (markerId.isBlank()) {
            throw new IllegalArgumentException("markerId must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    void validateImportJsonArgs(final String json, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(json, "json");
        if (json.isBlank()) {
            throw new IllegalArgumentException("Parameter controller JSON must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    Object requireJsonImporterCompanion() {
        final Object companion =
                bridge.handles().paramCtrlJsonSerializerCompanion().readStatic();
        if (companion == null) {
            throw new IllegalStateException("Editor parameter controller JSON importer companion is unavailable.");
        }
        return companion;
    }

    void validateSetCalculationOrderArgs(
            final List<ParameterControllers.CalculationOrderUpdate> order,
            final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(order, "order");
        final Set<String> seen = new HashSet<>();
        for (final ParameterControllers.CalculationOrderUpdate update : order) {
            Objects.requireNonNull(update, "order entry");
            if (!seen.add(update.headControllerGuid())) {
                throw new IllegalArgumentException(
                        "Duplicate headControllerGuid in calculation order update: " + update.headControllerGuid());
            }
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    void admitSetCalculationOrder(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final String transactionLabel,
            final Object calcOrderSet,
            final ParameterControllerReadSupport.PreparedCalculationOrder prepared,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        final Object undo = bridge.handles().paramCtrlCalcOrderSetUndo().invoke(calcOrderSet);
        bridge.admitUndoIfPresent(resolver, edit, undo, transactionLabel);
        for (final ParameterControllers.CalculationOrderUpdate update : order) {
            final Object info = prepared.byHeadGuid().get(update.headControllerGuid());
            bridge.handles().paramCtrlCalcGroupInfoSetEnabled().invoke(info, Boolean.valueOf(update.enabled()));
        }
        final Object nativeList = bridge.handles().cArrayListCreate().construct(prepared.reordered());
        bridge.handles().paramCtrlCalcOrderSetSetList().invoke(calcOrderSet, nativeList);
    }
}
