package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Validation, pre-flight resolution, and native host mutation helpers for Parameter Controller
 * point, CRUD, JSON import, line conversion, and calculation-order authoring operations.
 */
final class ParameterControllerAuthoringOps {

    record PreparedUpsertPoint(Object groupSet, Object existing) {}

    record PreparedMovePoint(Object groupSet, Object existing, boolean artMesh) {}

    record PreparedRemovePoint(Object groupSet, Object existing) {}

    record PreparedUpsertController(
            Object groupSet, Object existing, Object targetMarker, List<Object> preResolvedPoints) {}

    record PreparedConvertToLine(
            Object groupSet,
            Object startMarker,
            Object endMarker,
            Object trackGuid,
            Object startPoint,
            Object endPoint,
            String name,
            boolean standAlone,
            List<ParameterId> desiredParams) {}

    record PreparedSplitLine(
            Object groupSet,
            Object lineMarker,
            Object trackGuid,
            Object startPoint,
            Object endPoint,
            String baseName,
            boolean standAlone,
            List<ParameterId> controlParams) {}

    record PreparedReverseLine(
            Object groupSet,
            Object lineMarker,
            Object trackGuid,
            Object startPoint,
            Object endPoint,
            String name,
            boolean standAlone,
            List<ParameterId> controlParams,
            Optional<Color> pointColor,
            Boolean selectLock,
            ParameterControllerTargetTracking existingTracking,
            Object targetMarker) {}

    private final ParameterControllerHostSupport bridge;

    ParameterControllerAuthoringOps(final ParameterControllerHostSupport hostSupport) {
        this.bridge = Objects.requireNonNull(hostSupport, "hostSupport");
    }

    // -------------------------------------------------------------------------
    // Point operations
    // -------------------------------------------------------------------------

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

    // -------------------------------------------------------------------------
    // Controller CRUD, JSON import, and calculation-order operations
    // -------------------------------------------------------------------------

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

    // -------------------------------------------------------------------------
    // Line operations
    // -------------------------------------------------------------------------

    void validateConvertToLineArgs(
            final String startControllerGuid,
            final String endControllerGuid,
            final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(startControllerGuid, "startControllerGuid");
        Objects.requireNonNull(endControllerGuid, "endControllerGuid");
        if (startControllerGuid.isBlank() || endControllerGuid.isBlank()) {
            throw new IllegalArgumentException("startControllerGuid and endControllerGuid must be non-blank.");
        }
        if (startControllerGuid.equals(endControllerGuid)) {
            throw new IllegalArgumentException(
                    "startControllerGuid and endControllerGuid must reference two distinct controllers.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    PreparedConvertToLine prepareConvertToLine(
            final VerifiedMemberResolver resolver,
            final Object track,
            final String startControllerGuid,
            final String endControllerGuid) {
        final Object groupSet = bridge.requireGroupSet(resolver, track);
        final Object startMarker = bridge.findMarkerByGuid(resolver, groupSet, startControllerGuid);
        if (startMarker == null) {
            throw new NoSuchElementException("Start parameter controller marker not found: " + startControllerGuid);
        }
        final Object endMarker = bridge.findMarkerByGuid(resolver, groupSet, endControllerGuid);
        if (endMarker == null) {
            throw new NoSuchElementException("End parameter controller marker not found: " + endControllerGuid);
        }
        if (!bridge.handles().paramCtrlSingleMarkerClass().isInstance(startMarker)
                || !bridge.handles().paramCtrlSingleMarkerClass().isInstance(endMarker)) {
            throw new IllegalArgumentException(
                    "Converting to a line controller requires two SINGLE_POINT controllers.");
        }
        final Object trackGuid = bridge.handles().paramCtrlMarkerTrackGuid().invoke(startMarker);
        final Object startPointGuid =
                bridge.handles().paramCtrlSingleMarkerPointGuid().invoke(startMarker);
        final Object endPointGuid =
                bridge.handles().paramCtrlSingleMarkerPointGuid().invoke(endMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint = endPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException(
                    "Unable to resolve native start/end controller points for line conversion.");
        }
        final String name =
                bridge.stringOrEmpty(bridge.handles().paramCtrlMarkerName().invoke(startMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(bridge.handles().paramCtrlMarkerStandAlone().invoke(startMarker));
        final Set<ParameterId> mergedParams = new LinkedHashSet<>(bridge.readControlParamIds(resolver, startMarker));
        mergedParams.addAll(bridge.readControlParamIds(resolver, endMarker));
        return new PreparedConvertToLine(
                groupSet,
                startMarker,
                endMarker,
                trackGuid,
                startPoint,
                endPoint,
                name,
                standAlone,
                List.copyOf(mergedParams));
    }

    String admitConvertToLine(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object scene,
            final Object track,
            final String transactionLabel,
            final PreparedConvertToLine prepared) {
        final Object lineMarker = bridge.handles()
                .paramCtrlLineMarkerCreateWithPoints()
                .construct(prepared.trackGuid(), prepared.startPoint(), prepared.endPoint(), prepared.name());
        bridge.removeMarkerAndAttrs(
                resolver, edit, track, prepared.groupSet(), prepared.startMarker(), transactionLabel);
        bridge.removeMarkerAndAttrs(resolver, edit, track, prepared.groupSet(), prepared.endMarker(), transactionLabel);
        bridge.addMarkerAndAttrs(resolver, edit, track, prepared.groupSet(), lineMarker, transactionLabel);
        bridge.admitUndoIfPresent(
                resolver,
                edit,
                bridge.handles()
                        .paramCtrlMarkerSetStandAlone()
                        .invoke(lineMarker, Boolean.valueOf(prepared.standAlone())),
                transactionLabel);
        bridge.reconcileControlParameters(resolver, edit, lineMarker, prepared.desiredParams(), transactionLabel);
        bridge.refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
        return bridge.guidValue(resolver, bridge.handles().paramCtrlMarkerGuid().invoke(lineMarker));
    }

    void validateLineControllerGuidArgs(
            final String lineControllerGuid, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(lineControllerGuid, "lineControllerGuid");
        if (lineControllerGuid.isBlank()) {
            throw new IllegalArgumentException("lineControllerGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    PreparedSplitLine prepareSplitLine(
            final VerifiedMemberResolver resolver, final Object track, final String lineControllerGuid) {
        final Object groupSet = bridge.requireGroupSet(resolver, track);
        final Object lineMarker = bridge.findMarkerByGuid(resolver, groupSet, lineControllerGuid);
        if (lineMarker == null) {
            throw new NoSuchElementException("Line parameter controller marker not found: " + lineControllerGuid);
        }
        if (!bridge.handles().paramCtrlLineMarkerClass().isInstance(lineMarker)) {
            throw new IllegalArgumentException(
                    "Splitting requires a DIRECTION (line) parameter controller: " + lineControllerGuid);
        }
        final Object trackGuid = bridge.handles().paramCtrlMarkerTrackGuid().invoke(lineMarker);
        final Object startPointGuid =
                bridge.handles().paramCtrlLineMarkerStartPointGuid().invoke(lineMarker);
        final Object endPointGuid =
                bridge.handles().paramCtrlLineMarkerEndPointGuid().invoke(lineMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint = endPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException("Unable to resolve native start/end points for line controller split.");
        }
        final String baseName =
                bridge.stringOrEmpty(bridge.handles().paramCtrlMarkerName().invoke(lineMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(bridge.handles().paramCtrlMarkerStandAlone().invoke(lineMarker));
        final List<ParameterId> controlParams = bridge.readControlParamIds(resolver, lineMarker);
        return new PreparedSplitLine(
                groupSet, lineMarker, trackGuid, startPoint, endPoint, baseName, standAlone, controlParams);
    }

    void admitSplitLine(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object scene,
            final Object track,
            final String transactionLabel,
            final PreparedSplitLine prepared,
            final String[] createdGuids) {
        final Object startSingle = bridge.handles()
                .paramCtrlSingleMarkerCreateWithPoint()
                .construct(prepared.trackGuid(), prepared.startPoint(), prepared.baseName());
        final Object endSingle = bridge.handles()
                .paramCtrlSingleMarkerCreateWithPoint()
                .construct(prepared.trackGuid(), prepared.endPoint(), prepared.baseName());
        bridge.removeMarkerAndAttrs(
                resolver, edit, track, prepared.groupSet(), prepared.lineMarker(), transactionLabel);
        bridge.addMarkerAndAttrs(resolver, edit, track, prepared.groupSet(), startSingle, transactionLabel);
        bridge.addMarkerAndAttrs(resolver, edit, track, prepared.groupSet(), endSingle, transactionLabel);
        bridge.admitUndoIfPresent(
                resolver,
                edit,
                bridge.handles()
                        .paramCtrlMarkerSetStandAlone()
                        .invoke(startSingle, Boolean.valueOf(prepared.standAlone())),
                transactionLabel);
        bridge.reconcileControlParameters(resolver, edit, startSingle, prepared.controlParams(), transactionLabel);
        bridge.refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
        createdGuids[0] = bridge.guidValue(
                resolver, bridge.handles().paramCtrlMarkerGuid().invoke(startSingle));
        createdGuids[1] = bridge.guidValue(
                resolver, bridge.handles().paramCtrlMarkerGuid().invoke(endSingle));
    }

    PreparedReverseLine prepareReverseLine(
            final VerifiedMemberResolver resolver,
            final Object scene,
            final Object track,
            final String lineControllerGuid) {
        final Object groupSet = bridge.requireGroupSet(resolver, track);
        final Object lineMarker = bridge.findMarkerByGuid(resolver, groupSet, lineControllerGuid);
        if (lineMarker == null) {
            throw new NoSuchElementException("Line parameter controller marker not found: " + lineControllerGuid);
        }
        if (!bridge.handles().paramCtrlLineMarkerClass().isInstance(lineMarker)) {
            throw new IllegalArgumentException(
                    "Reversing direction requires a DIRECTION (line) parameter controller: " + lineControllerGuid);
        }
        final Object trackGuid = bridge.handles().paramCtrlMarkerTrackGuid().invoke(lineMarker);
        final Object startPointGuid =
                bridge.handles().paramCtrlLineMarkerStartPointGuid().invoke(lineMarker);
        final Object endPointGuid =
                bridge.handles().paramCtrlLineMarkerEndPointGuid().invoke(lineMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint = endPointGuid == null
                ? null
                : bridge.handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException("Unable to resolve native start/end points for line direction reversal.");
        }
        final String name =
                bridge.stringOrEmpty(bridge.handles().paramCtrlMarkerName().invoke(lineMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(bridge.handles().paramCtrlMarkerStandAlone().invoke(lineMarker));
        final List<ParameterId> controlParams = bridge.readControlParamIds(resolver, lineMarker);
        final Optional<Color> pointColor = bridge.readPointColor(resolver, lineMarker);
        final boolean canSelectLock = bridge.supportsSelectLock(resolver);
        final Boolean selectLock = canSelectLock
                ? Boolean.valueOf(Boolean.TRUE.equals(
                        bridge.handles().paramCtrlMarkerSelectLock().invoke(lineMarker)))
                : null;
        final Map<String, Double> weights = bridge.readGroupWeights(resolver, track);
        final Object existingAssessor =
                bridge.handles().paramCtrlMarkerTargetAssessor().invoke(lineMarker);
        final ParameterControllerTargetTracking existingTracking = bridge.readTargetTracking(
                resolver, existingAssessor, bridge.resolveMarkerWeight(weights, lineControllerGuid));
        final Object targetMarker = existingTracking == null
                ? null
                : bridge.findTargetMarkerInSceneOrNull(
                        resolver,
                        scene,
                        track,
                        existingTracking.targetControllerGuid(),
                        existingTracking.targetTrackGuid());
        return new PreparedReverseLine(
                groupSet,
                lineMarker,
                trackGuid,
                startPoint,
                endPoint,
                name,
                standAlone,
                controlParams,
                pointColor,
                selectLock,
                existingTracking,
                targetMarker);
    }

    String admitReverseLine(
            final VerifiedMemberResolver resolver,
            final PhysicsAuthoringRuntime authoringRuntime,
            final Object edit,
            final Object scene,
            final Object track,
            final String transactionLabel,
            final PreparedReverseLine prepared) {
        final Object reversed = bridge.handles()
                .paramCtrlLineMarkerCreateWithPoints()
                .construct(prepared.trackGuid(), prepared.endPoint(), prepared.startPoint(), prepared.name());
        bridge.removeMarkerAndAttrs(
                resolver, edit, track, prepared.groupSet(), prepared.lineMarker(), transactionLabel);
        bridge.addMarkerAndAttrs(resolver, edit, track, prepared.groupSet(), reversed, transactionLabel);
        bridge.admitUndoIfPresent(
                resolver,
                edit,
                bridge.handles()
                        .paramCtrlMarkerSetStandAlone()
                        .invoke(reversed, Boolean.valueOf(prepared.standAlone())),
                transactionLabel);
        bridge.reconcileControlParameters(resolver, edit, reversed, prepared.controlParams(), transactionLabel);
        if (prepared.pointColor().isPresent()) {
            bridge.applyPointColor(
                    resolver,
                    edit,
                    authoringRuntime,
                    reversed,
                    prepared.pointColor().get(),
                    false,
                    transactionLabel);
        }
        if (prepared.selectLock() != null) {
            bridge.handles().paramCtrlMarkerSetSelectLock().invoke(reversed, prepared.selectLock());
        }
        final String newGuid = bridge.guidValue(
                resolver, bridge.handles().paramCtrlMarkerGuid().invoke(reversed));
        if (prepared.targetMarker() != null && prepared.existingTracking() != null) {
            final Object assessor = bridge.buildTargetAssessor(
                    resolver, reversed, prepared.targetMarker(), prepared.existingTracking());
            bridge.admitUndoIfPresent(
                    resolver,
                    edit,
                    bridge.handles().paramCtrlMarkerSetTargetAssessor().invoke(reversed, assessor),
                    transactionLabel);
            if (newGuid != null) {
                bridge.applyWeightAttribute(
                        resolver,
                        edit,
                        track,
                        newGuid,
                        prepared.existingTracking().weight(),
                        transactionLabel);
            }
        }
        bridge.refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
        return newGuid;
    }
}
