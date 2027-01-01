package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.List;
import java.util.Objects;

/**
 * EDT-confined authoring write executors for {@link NativeParameterControllerBridge}.
 */
final class ParameterControllerWriteExecutor {

    private static final String UPSERT_OPERATION_ID = "cubism.model.parameter-controller.upsert";
    private static final String UPSERT_ACTION_NAME = "Turboism: Upsert Parameter Controller";
    private static final String REMOVE_OPERATION_ID = "cubism.model.parameter-controller.remove";
    private static final String REMOVE_ACTION_NAME = "Turboism: Remove Parameter Controller";
    private static final String IMPORT_OPERATION_ID = "cubism.model.parameter-controller.import";
    private static final String IMPORT_ACTION_NAME = "Turboism: Import Parameter Controllers";
    private static final String CONVERT_LINE_OPERATION_ID = "cubism.model.parameter-controller.convert-to-line";
    private static final String CONVERT_LINE_ACTION_NAME = "Turboism: Convert to Line Parameter Controller";
    private static final String SPLIT_LINE_OPERATION_ID = "cubism.model.parameter-controller.split-line";
    private static final String SPLIT_LINE_ACTION_NAME = "Turboism: Split Line Parameter Controller";
    private static final String REVERSE_LINE_OPERATION_ID = "cubism.model.parameter-controller.reverse-line-direction";
    private static final String REVERSE_LINE_ACTION_NAME = "Turboism: Reverse Line Parameter Controller Direction";
    private static final String CALC_ORDER_OPERATION_ID = "cubism.model.parameter-controller.set-calculation-order";
    private static final String CALC_ORDER_ACTION_NAME = "Turboism: Set Parameter Controller Calculation Order";
    private static final String UPSERT_POINT_OPERATION_ID = "cubism.model.parameter-controller.upsert-point";
    private static final String UPSERT_POINT_ACTION_NAME = "Turboism: Upsert Parameter Controller Point";
    private static final String MOVE_POINT_OPERATION_ID = "cubism.model.parameter-controller.move-point";
    private static final String MOVE_POINT_ACTION_NAME = "Turboism: Move Parameter Controller Point";
    private static final String REMOVE_POINT_OPERATION_ID = "cubism.model.parameter-controller.remove-point";
    private static final String REMOVE_POINT_ACTION_NAME = "Turboism: Remove Parameter Controller Point";

    private final ParameterControllerHostSupport hostSupport;
    private final ParameterControllerReadSupport readSupport;
    private final ParameterControllerPointOps pointOps;
    private final ParameterControllerLineOps lineOps;
    private final ParameterControllerCrudAndOrderOps crudAndOrderOps;

    ParameterControllerWriteExecutor(
            final ParameterControllerHostSupport hostSupport,
            final ParameterControllerReadSupport readSupport,
            final ParameterControllerPointOps pointOps,
            final ParameterControllerLineOps lineOps,
            final ParameterControllerCrudAndOrderOps crudAndOrderOps) {
        this.hostSupport = Objects.requireNonNull(hostSupport, "hostSupport");
        this.readSupport = Objects.requireNonNull(readSupport, "readSupport");
        this.pointOps = Objects.requireNonNull(pointOps, "pointOps");
        this.lineOps = Objects.requireNonNull(lineOps, "lineOps");
        this.crudAndOrderOps = Objects.requireNonNull(crudAndOrderOps, "crudAndOrderOps");
    }

    String upsertPointOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        final VerifiedMemberResolver resolver = hostSupport.resolver;
        final ParameterControllerPointOps.PreparedUpsertPoint prepared =
                pointOps.prepareUpsertPoint(resolver, track, spec);
        final String[] resultGuid = new String[1];
        final String subjectId = identity + ":parameter-controller-point:"
                + (spec.pointGuid() != null ? spec.pointGuid() : spec.kind().name());
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(UPSERT_POINT_OPERATION_ID, UPSERT_POINT_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(UPSERT_POINT_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> resultGuid[0] = pointOps.admitUpsertPoint(
                                resolver, authoringRuntime, edit, transactionLabel, prepared, spec))
                        .mutate(() -> {})
                        .verifyApplied(() -> resultGuid[0] != null
                                && hostSupport.findPointByGuid(resolver, prepared.groupSet(), resultGuid[0]) != null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, UPSERT_POINT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
        return resultGuid[0];
    }

    void movePointOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        final VerifiedMemberResolver resolver = hostSupport.resolver;
        final ParameterControllerPointOps.PreparedMovePoint prepared =
                pointOps.prepareMovePoint(resolver, track, pointGuid, position);
        final String subjectId = identity + ":parameter-controller-point:" + pointGuid;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(MOVE_POINT_OPERATION_ID, MOVE_POINT_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(MOVE_POINT_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> pointOps.admitMovePoint(
                                resolver, authoringRuntime, edit, transactionLabel, prepared, position))
                        .mutate(() -> {})
                        .verifyApplied(
                                () -> hostSupport.verifyPointMoved(resolver, prepared.groupSet(), pointGuid, position))
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, MOVE_POINT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    void removePointOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid) {
        final VerifiedMemberResolver resolver = hostSupport.resolver;
        final ParameterControllerPointOps.PreparedRemovePoint prepared =
                pointOps.prepareRemovePoint(resolver, track, pointGuid);
        final String subjectId = identity + ":parameter-controller-point:" + pointGuid;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(REMOVE_POINT_OPERATION_ID, REMOVE_POINT_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(REMOVE_POINT_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) ->
                                pointOps.admitRemovePoint(resolver, edit, transactionLabel, prepared))
                        .mutate(() -> {})
                        .verifyApplied(
                                () -> hostSupport.findPointByGuid(resolver, prepared.groupSet(), pointGuid) == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_POINT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    void upsertControllerOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        final VerifiedMemberResolver resolver = hostSupport.resolver;
        final ParameterControllerCrudAndOrderOps.PreparedUpsertController prepared =
                crudAndOrderOps.prepareUpsertController(resolver, scene, track, spec);
        final String[] resultGuid = new String[1];
        final String subjectId = identity + ":parameter-controller:"
                + (spec.controllerGuid() != null ? spec.controllerGuid() : spec.name());
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(UPSERT_OPERATION_ID, UPSERT_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(UPSERT_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> resultGuid[0] = crudAndOrderOps.admitUpsertController(
                                resolver, authoringRuntime, edit, scene, track, transactionLabel, prepared, spec))
                        .mutate(() -> {})
                        .verifyApplied(() -> resultGuid[0] != null
                                && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), resultGuid[0]) != null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, UPSERT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    void removeControllerOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String markerId) {
        final VerifiedMemberResolver resolver = hostSupport.resolver;
        final Object groupSet = hostSupport.requireGroupSet(resolver, track);
        final Object existing = hostSupport.findMarkerByGuid(resolver, groupSet, markerId);
        if (existing == null) {
            return;
        }
        final String subjectId = identity + ":parameter-controller:" + markerId;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(REMOVE_OPERATION_ID, REMOVE_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(REMOVE_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            hostSupport.removeMarkerAndAttrs(
                                    resolver, edit, track, groupSet, existing, transactionLabel);
                            hostSupport.refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> hostSupport.findMarkerByGuid(resolver, groupSet, markerId) == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    void importJsonOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String json) {
        final VerifiedMemberResolver resolver = hostSupport.resolver;
        final Object groupSet = hostSupport.requireGroupSet(resolver, track);
        final Object companion = crudAndOrderOps.requireJsonImporterCompanion();
        final List<String> beforeMarkerSignatures = readSupport.markerSignatures(resolver, groupSet);
        final boolean[] undoReturned = new boolean[1];
        final String subjectId = identity + ":parameter-controller:import";
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(IMPORT_OPERATION_ID, IMPORT_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(IMPORT_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            final Object importUndo =
                                    hostSupport.invokeHeadlessImport(resolver, companion, groupSet, json);
                            undoReturned[0] = importUndo != null;
                            hostSupport.admitUndoIfPresent(resolver, edit, importUndo, transactionLabel);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> readSupport.verifyImportApplied(
                                resolver, groupSet, beforeMarkerSignatures, json, undoReturned[0]))
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, IMPORT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    String convertToLineControllerOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        final VerifiedMemberResolver resolver = hostSupport.resolver;
        final ParameterControllerLineOps.PreparedConvertToLine prepared =
                lineOps.prepareConvertToLine(resolver, track, startControllerGuid, endControllerGuid);
        final String[] createdGuid = new String[1];
        final String subjectId =
                identity + ":parameter-controller:convert-to-line:" + startControllerGuid + ":" + endControllerGuid;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(CONVERT_LINE_OPERATION_ID, CONVERT_LINE_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(CONVERT_LINE_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> createdGuid[0] =
                                lineOps.admitConvertToLine(resolver, edit, scene, track, transactionLabel, prepared))
                        .mutate(() -> {})
                        .verifyApplied(() -> createdGuid[0] != null
                                && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), createdGuid[0]) != null
                                && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), startControllerGuid)
                                        == null
                                && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), endControllerGuid)
                                        == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, CONVERT_LINE_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
        return createdGuid[0];
    }

    List<String> splitLineControllerOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        final VerifiedMemberResolver resolver = hostSupport.resolver;
        final ParameterControllerLineOps.PreparedSplitLine prepared =
                lineOps.prepareSplitLine(resolver, track, lineControllerGuid);
        final String[] createdGuids = new String[2];
        final String subjectId = identity + ":parameter-controller:split-line:" + lineControllerGuid;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(SPLIT_LINE_OPERATION_ID, SPLIT_LINE_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(SPLIT_LINE_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> lineOps.admitSplitLine(
                                resolver, edit, scene, track, transactionLabel, prepared, createdGuids))
                        .mutate(() -> {})
                        .verifyApplied(() -> createdGuids[0] != null
                                && createdGuids[1] != null
                                && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), createdGuids[0]) != null
                                && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), createdGuids[1]) != null
                                && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), lineControllerGuid)
                                        == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, SPLIT_LINE_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
        return List.of(createdGuids[0], createdGuids[1]);
    }

    String reverseLineControllerDirectionOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        final VerifiedMemberResolver resolver = hostSupport.resolver;
        final ParameterControllerLineOps.PreparedReverseLine prepared =
                lineOps.prepareReverseLine(resolver, scene, track, lineControllerGuid);
        final String[] reversedGuid = new String[1];
        final String subjectId = identity + ":parameter-controller:reverse-line:" + lineControllerGuid;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(REVERSE_LINE_OPERATION_ID, REVERSE_LINE_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(REVERSE_LINE_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> reversedGuid[0] = lineOps.admitReverseLine(
                                resolver, authoringRuntime, edit, scene, track, transactionLabel, prepared))
                        .mutate(() -> {})
                        .verifyApplied(() -> reversedGuid[0] != null
                                && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), reversedGuid[0]) != null
                                && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), lineControllerGuid)
                                        == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REVERSE_LINE_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
        return reversedGuid[0];
    }

    void setCalculationOrderOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        final VerifiedMemberResolver resolver = hostSupport.resolver;
        final Object calcOrderSet =
                hostSupport.handles().sceneSourceParamCtrlCalcOrderSet().invoke(scene);
        if (calcOrderSet == null) {
            throw new IllegalStateException("Editor ParamCtrlCalculationOrderSet is unavailable on the scene.");
        }
        final ParameterControllerReadSupport.PreparedCalculationOrder prepared =
                readSupport.prepareCalculationOrder(resolver, scene, calcOrderSet, order);
        final String subjectId = identity + ":parameter-controller:calculation-order";
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(CALC_ORDER_OPERATION_ID, CALC_ORDER_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(CALC_ORDER_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> crudAndOrderOps.admitSetCalculationOrder(
                                resolver, edit, transactionLabel, calcOrderSet, prepared, order))
                        .mutate(() -> {})
                        .verifyApplied(
                                () -> readSupport.verifyCalculationOrderApplied(resolver, scene, calcOrderSet, order))
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, CALC_ORDER_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }
}
