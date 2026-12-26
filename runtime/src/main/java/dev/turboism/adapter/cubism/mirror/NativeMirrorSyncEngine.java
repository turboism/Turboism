package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.EditAction;
import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.EndpointDiff;
import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.FormSnapshot;
import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.ObjectSnapshot;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceBridge;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;

/**
 * Drives near-real-time (~60 FPS) bidirectional mirror synchronization during native Cubism edits,
 * admits destination undoables into the active {@code GroupUndo}, blocks simultaneous edits on
 * both endpoints, and revalidates relation health after undo/redo.
 */
final class NativeMirrorSyncEngine {

    private static final String DIAG_COMPONENT = "mirror-sync";
    private static final String AUTO_SHAPE_BLEND_CLASS_FRAGMENT = "ModelingUtil_AutoShapeBlend";
    private static final int MAX_ANCESTOR_WALK_DEPTH = 64;
    private static final StackWalker STACK_WALKER = StackWalker.getInstance();

    private final MirrorRelationCoordinator coordinator;
    private final NativeMirrorOperations operations;
    private final CubismMirrorHostHandles handles;

    private final ThreadLocal<Integer> syncDepth = ThreadLocal.withInitial(() -> 0);
    private final ThreadLocal<Integer> undoRedoDepth = ThreadLocal.withInitial(() -> 0);
    private final Map<String, EditSessionState> editSessionsByModel = new ConcurrentHashMap<>();
    private final Map<String, Map<String, ObjectSnapshot>> latestBaselinesByModel = new ConcurrentHashMap<>();
    private final AtomicBoolean uiRefreshQueued = new AtomicBoolean();

    NativeMirrorSyncEngine(final MirrorRelationCoordinator coordinator, final NativeMirrorOperations operations) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.operations = Objects.requireNonNull(operations, "operations");
        this.handles = operations.handles();
        this.operations.bindSuppressionHooks(this::enterSync, this::exitSync);
    }

    /** Captures pre-edit snapshots for all active relations on the editing model before mutations occur. */
    void onAfterBeginEdit(final Object editMode, final Object groupUndo) {
        if (editMode == null || groupUndo == null || !coordinator.hasAnyEnabledRelations() || isSuppressed()) {
            return;
        }
        try {
            final Object doc = handles.editModeGetDoc.invokeExact(editMode);
            if (!handles.modelingDocumentClass.isInstance(doc)) {
                return;
            }
            final Object modelSource = handles.docGetModelSource.invokeExact(doc);
            if (modelSource == null) {
                return;
            }
            final String modelGuid = handles.modelIdentity(modelSource);
            final List<MirrorRelationDefinition> relations = coordinator.enabledRelations(modelGuid);
            if (relations.isEmpty()) {
                return;
            }
            final Map<String, Object> objects = indexObjects(modelSource);
            final NativeMirrorOperations.SessionSyncCache syncCache =
                    new NativeMirrorOperations.SessionSyncCache(objects);
            final Map<String, ObjectSnapshot> preEditSnapshots = captureSnapshotsForRelations(
                    objects, relations, latestBaselinesByModel.getOrDefault(modelGuid, Map.of()));
            final Map<String, NativeMirrorOperations.RelationBasis> frozenBases =
                    captureFrozenBases(modelSource, relations, objects, syncCache);
            latestBaselinesByModel.put(modelGuid, preEditSnapshots);
            editSessionsByModel.put(
                    modelGuid,
                    new EditSessionState(
                            groupUndo,
                            objects,
                            preEditSnapshots,
                            frozenBases,
                            isAllowedSimultaneousCommand(),
                            syncCache));
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(DIAG_COMPONENT, "onAfterBeginEdit failed.", failure);
        }
    }

    /**
     * Synchronizes dirty endpoints during interactive drags and blocks simultaneous edits of both
     * linked endpoints inside the same edit tick.
     */
    void onBeforeUpdate(final Object modelSource) {
        if (modelSource == null || !coordinator.hasAnyEnabledRelations() || isSuppressed()) {
            return;
        }
        try {
            final String modelGuid = handles.modelIdentity(modelSource);
            final List<MirrorRelationDefinition> relations = coordinator.enabledRelations(modelGuid);
            if (relations.isEmpty()) {
                return;
            }
            final Object doc = handles.modelSourceGetDocument.invokeExact(modelSource);
            if (doc == null) {
                return;
            }
            final Object editMode = handles.docGetCurrentEditMode.invokeExact(doc);
            if (editMode == null || !(boolean) handles.editModeIsEditing.invokeExact(editMode)) {
                return;
            }
            final Object groupUndo = handles.editModeGetCurrentUndo.invokeExact(editMode);
            if (groupUndo == null) {
                return;
            }

            final EditSessionState session = ensureEditSession(modelGuid, modelSource, relations, groupUndo);
            final Map<String, Object> objects = session.objectsByGuid;
            final Set<String> selectedGuids = readSelectionGuidSet();

            enterSync();
            try {
                boolean mutatedAny = false;
                for (final MirrorRelationDefinition relation : relations) {
                    final Object objA = objects.get(relation.leftGuid());
                    final Object objB = objects.get(relation.rightGuid());
                    if (objA == null || objB == null) {
                        continue;
                    }
                    final boolean leftSelected = selectedGuids.contains(relation.leftGuid());
                    final boolean rightSelected = selectedGuids.contains(relation.rightGuid());
                    final boolean leftHasSelectedAncestor = hasSelectedAncestorDeformer(objects, objA, selectedGuids);
                    final boolean rightHasSelectedAncestor = hasSelectedAncestorDeformer(objects, objB, selectedGuids);
                    if (!leftSelected
                            && !rightSelected
                            && !leftHasSelectedAncestor
                            && !rightHasSelectedAncestor
                            && !session.allowSimultaneousBulkCommand) {
                        continue;
                    }
                    final ObjectSnapshot preA = session.preEditSnapshots.get(relation.leftGuid());
                    final ObjectSnapshot preB = session.preEditSnapshots.get(relation.rightGuid());
                    final ObjectSnapshot lastA = session.lastSyncedSnapshots.get(relation.leftGuid());
                    final ObjectSnapshot lastB = session.lastSyncedSnapshots.get(relation.rightGuid());
                    final ObjectSnapshot curA = captureObjectSnapshot(objA, relation.kind(), lastA);
                    final ObjectSnapshot curB = captureObjectSnapshot(objB, relation.kind(), lastB);

                    final EndpointDiff diffA =
                            MirrorEditClassifier.classifyDelta(preA, lastA, curA, relation.channels());
                    final EndpointDiff diffB =
                            MirrorEditClassifier.classifyDelta(preB, lastB, curB, relation.channels());
                    if (diffA.structureChanged() || diffB.structureChanged()) {
                        session.syncCache.invalidateRelation(relation.relationId());
                    }
                    final boolean bothSelected = leftSelected && rightSelected;
                    final boolean ancestorCompensation = MirrorEditClassifier.isAncestorDeformerCompensation(
                            leftSelected, rightSelected, leftHasSelectedAncestor, rightHasSelectedAncestor);
                    if (ancestorCompensation) {
                        session.ancestorCompensatedRelations.add(relation.relationId());
                        session.lastSyncedSnapshots.put(relation.leftGuid(), curA);
                        session.lastSyncedSnapshots.put(relation.rightGuid(), curB);
                        continue;
                    }
                    final EditAction action = MirrorEditClassifier.decideUpdateAction(
                            diffA, diffB, bothSelected, session.blocked, session.allowSimultaneousBulkCommand);
                    if (action == EditAction.NO_OP) {
                        continue;
                    }
                    if (action == EditAction.PASS_THROUGH) {
                        session.lastSyncedSnapshots.put(relation.leftGuid(), curA);
                        session.lastSyncedSnapshots.put(relation.rightGuid(), curB);
                        continue;
                    }
                    if (action == EditAction.BLOCK_CONFLICT) {
                        final boolean bothDeformed = diffA.deformationChanged() && diffB.deformationChanged();
                        blockSimultaneousEdit(session, relation, objA, objB, bothDeformed);
                        mutatedAny = true;
                        continue;
                    }

                    final boolean fromA = action == EditAction.SYNC_LEFT_TO_RIGHT;
                    final MirrorDirection direction =
                            fromA ? MirrorDirection.LEFT_TO_RIGHT : MirrorDirection.RIGHT_TO_LEFT;
                    final Object srcObj = fromA ? objA : objB;
                    final Object dstObj = fromA ? objB : objA;
                    final List<Object> dirtyForms = fromA ? diffA.dirtySyncForms() : diffB.dirtySyncForms();
                    final boolean structureChanged = fromA ? diffA.structureChanged() : diffB.structureChanged();

                    if (session.admittedDestinationGuids.add(dstGuid(relation, direction))) {
                        operations.admitKeyformUndo(dstObj, groupUndo);
                    }
                    session.touchedDirections.put(relation.relationId(), direction);
                    if (structureChanged) {
                        session.structuralDirtyRelations.add(relation.relationId());
                    }

                    final NativeMirrorOperations.RelationBasis basis =
                            resolveSessionBasis(session, modelSource, relation, objA, objB);
                    for (final Object srcForm : dirtyForms) {
                        if (operations.syncEditedFormFast(
                                modelSource, relation, srcObj, dstObj, srcForm, direction, basis, session.syncCache)) {
                            mutatedAny = true;
                        } else {
                            session.structuralDirtyRelations.add(relation.relationId());
                            session.syncCache.invalidateRelation(relation.relationId());
                        }
                    }
                    session.lastSyncedSnapshots.put(
                            relation.leftGuid(), captureObjectSnapshot(objA, relation.kind(), curA));
                    session.lastSyncedSnapshots.put(
                            relation.rightGuid(), captureObjectSnapshot(objB, relation.kind(), curB));
                }
                if (mutatedAny) {
                    ModelInstanceCoalesceBridge.invalidateCurrentThread();
                }
            } finally {
                exitSync();
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(DIAG_COMPONENT, "onBeforeUpdate failed.", failure);
        }
    }

    /**
     * Reconciles structural parameter/keyform edits into the active {@code GroupUndo} before
     * commitment, or reverts and force-cancels the edit if simultaneous editing was detected.
     *
     * @return true when {@code ACEditMode.endEdit} must force {@code cancel = true}
     */
    boolean onBeforeEndEdit(final Object editMode, final boolean cancel) {
        if (cancel || editMode == null || !coordinator.hasAnyEnabledRelations() || isSuppressed()) {
            return false;
        }
        try {
            final Object doc = handles.editModeGetDoc.invokeExact(editMode);
            if (!handles.modelingDocumentClass.isInstance(doc)) {
                return false;
            }
            final Object modelSource = handles.docGetModelSource.invokeExact(doc);
            if (modelSource == null) {
                return false;
            }
            final String modelGuid = handles.modelIdentity(modelSource);
            final List<MirrorRelationDefinition> relations = coordinator.enabledRelations(modelGuid);
            if (relations.isEmpty()) {
                return false;
            }
            final Object groupUndo = handles.editModeGetCurrentUndo.invokeExact(editMode);
            if (groupUndo == null) {
                return false;
            }

            final EditSessionState activeSession = ensureEditSession(modelGuid, modelSource, relations, groupUndo);
            final Map<String, Object> objects = activeSession.objectsByGuid;
            final Set<String> selectedGuids = readSelectionGuidSet();

            enterSync();
            try {
                if (activeSession.blocked) {
                    revertWholeEditGroup(modelSource, activeSession, groupUndo);
                    return true;
                }
                boolean mutatedAny = false;
                boolean createdParams = false;
                for (final MirrorRelationDefinition relation : relations) {
                    final Object objA = objects.get(relation.leftGuid());
                    final Object objB = objects.get(relation.rightGuid());
                    if (objA == null || objB == null) {
                        continue;
                    }
                    final ObjectSnapshot preA = activeSession.preEditSnapshots.get(relation.leftGuid());
                    final ObjectSnapshot preB = activeSession.preEditSnapshots.get(relation.rightGuid());
                    final ObjectSnapshot lastA = activeSession.lastSyncedSnapshots.get(relation.leftGuid());
                    final ObjectSnapshot lastB = activeSession.lastSyncedSnapshots.get(relation.rightGuid());
                    final ObjectSnapshot curA = captureObjectSnapshot(objA, relation.kind(), lastA);
                    final ObjectSnapshot curB = captureObjectSnapshot(objB, relation.kind(), lastB);

                    final EndpointDiff trailingA =
                            MirrorEditClassifier.classifyDelta(preA, lastA, curA, relation.channels());
                    final EndpointDiff trailingB =
                            MirrorEditClassifier.classifyDelta(preB, lastB, curB, relation.channels());
                    final EndpointDiff sessionA =
                            MirrorEditClassifier.classifyDelta(preA, preA, curA, relation.channels());
                    final EndpointDiff sessionB =
                            MirrorEditClassifier.classifyDelta(preB, preB, curB, relation.channels());
                    final boolean leftSelected = selectedGuids.contains(relation.leftGuid());
                    final boolean rightSelected = selectedGuids.contains(relation.rightGuid());
                    final boolean bothSelected = leftSelected && rightSelected;
                    final boolean ancestorCompensation =
                            activeSession.ancestorCompensatedRelations.contains(relation.relationId())
                                    || MirrorEditClassifier.isAncestorDeformerCompensation(
                                            leftSelected,
                                            rightSelected,
                                            hasSelectedAncestorDeformer(objects, objA, selectedGuids),
                                            hasSelectedAncestorDeformer(objects, objB, selectedGuids));
                    if (ancestorCompensation) {
                        continue;
                    }

                    if (MirrorEditClassifier.shouldBlockAtEndEdit(
                            trailingA,
                            trailingB,
                            sessionA,
                            sessionB,
                            bothSelected,
                            activeSession.allowSimultaneousBulkCommand)) {
                        final boolean bothDeformed = trailingA.deformationChanged() && trailingB.deformationChanged();
                        blockSimultaneousEdit(activeSession, relation, objA, objB, bothDeformed);
                        revertWholeEditGroup(modelSource, activeSession, groupUndo);
                        return true;
                    }
                    if (bothSelected
                            || (activeSession.allowSimultaneousBulkCommand
                                    && ((trailingA.geometryChanged() && trailingB.geometryChanged())
                                            || (sessionA.geometryChanged() && sessionB.geometryChanged())))) {
                        continue;
                    }
                    if ((trailingA.reparented() || trailingB.reparented())
                            && !sessionA.deformationChanged()
                            && !sessionB.deformationChanged()) {
                        continue;
                    }
                    if (!trailingA.deformationChanged()
                            && !trailingB.deformationChanged()
                            && trailingA.anyAttributeChanged()
                            && trailingB.anyAttributeChanged()) {
                        continue;
                    }

                    final boolean structuralChangeA = sessionA.structureChanged();
                    final boolean structuralChangeB = sessionB.structureChanged();
                    final boolean trailingSyncA = trailingA.deformationChanged()
                            || !trailingA.dirtySyncForms().isEmpty();
                    final boolean trailingSyncB = trailingB.deformationChanged()
                            || !trailingB.dirtySyncForms().isEmpty();
                    final boolean needsFullReconcile =
                            activeSession.structuralDirtyRelations.contains(relation.relationId())
                                    || structuralChangeA
                                    || structuralChangeB
                                    || trailingSyncA
                                    || trailingSyncB;
                    if (!needsFullReconcile) {
                        continue;
                    }

                    MirrorDirection direction = activeSession.touchedDirections.get(relation.relationId());
                    if (direction == null) {
                        if (trailingSyncA || structuralChangeA) {
                            direction = MirrorDirection.LEFT_TO_RIGHT;
                        } else if (trailingSyncB || structuralChangeB) {
                            direction = MirrorDirection.RIGHT_TO_LEFT;
                        } else {
                            continue;
                        }
                    }

                    final Object srcObj = direction == MirrorDirection.LEFT_TO_RIGHT ? objA : objB;
                    final Object dstObj = direction == MirrorDirection.LEFT_TO_RIGHT ? objB : objA;
                    if (structuralChangeA
                            || structuralChangeB
                            || activeSession.structuralDirtyRelations.contains(relation.relationId())) {
                        activeSession.syncCache.invalidateRelation(relation.relationId());
                        operations.admitAllEditUndo(dstObj, groupUndo);
                    } else if (activeSession.admittedDestinationGuids.add(dstGuid(relation, direction))) {
                        operations.admitKeyformUndo(dstObj, groupUndo);
                    }

                    final NativeMirrorOperations.RelationBasis basis =
                            resolveSessionBasis(activeSession, modelSource, relation, objA, objB);
                    final List<MirrorParameterRule> autoAdded = new ArrayList<>();
                    final NativeMirrorOperations.SyncCounts counts = operations.reconcileGridAndForms(
                            modelSource,
                            relation,
                            srcObj,
                            dstObj,
                            direction,
                            basis,
                            groupUndo,
                            autoAdded,
                            activeSession.syncCache);
                    if (!autoAdded.isEmpty()) {
                        coordinator.appendAutoMappedRules(relation.modelGuid(), relation.relationId(), autoAdded);
                    }
                    if (counts.parametersCreated() > 0) {
                        createdParams = true;
                    }
                    if (counts.formsUpdated() > 0 || counts.parametersCreated() > 0) {
                        mutatedAny = true;
                    }
                }
                if (mutatedAny) {
                    if (createdParams) {
                        ModelInstanceCoalesceBridge.invalidateCurrentThread();
                        handles.modelSourceUpdateModelInstances.invokeExact(modelSource);
                        schedulePaletteRefresh(false, false, true);
                    } else {
                        operations.updateModelInstancesPreservingParamVersion(modelSource);
                    }
                }
                return false;
            } finally {
                exitSync();
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(DIAG_COMPONENT, "onBeforeEndEdit failed.", failure);
            return false;
        }
    }

    /** Clears per-edit state and refreshes post-edit baselines after an edit completes. */
    void onAfterEndEdit(final Object editMode) {
        if (editMode == null || (editSessionsByModel.isEmpty() && !coordinator.hasAnyRelations())) {
            return;
        }
        try {
            final Object doc = handles.editModeGetDoc.invokeExact(editMode);
            if (!handles.modelingDocumentClass.isInstance(doc)) {
                return;
            }
            final Object modelSource = handles.docGetModelSource.invokeExact(doc);
            if (modelSource == null) {
                return;
            }
            final String modelGuid = handles.modelIdentity(modelSource);
            editSessionsByModel.remove(modelGuid);
            refreshBaselines(modelGuid, modelSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(DIAG_COMPONENT, "onAfterEndEdit failed.", failure);
        }
    }

    /** Suppresses re-entrant mirroring during undo/redo and revalidates relation health upon completion. */
    void onUndoRedoScope(final Object undoManager, final boolean entering) {
        if (!editSessionsByModel.isEmpty()) {
            editSessionsByModel.clear();
        }
        if (entering) {
            undoRedoDepth.set(undoRedoDepth.get() + 1);
            return;
        }
        final int remaining = Math.max(0, undoRedoDepth.get() - 1);
        undoRedoDepth.set(remaining);
        if (remaining == 0 && coordinator.hasAnyRelations()) {
            SwingUtilities.invokeLater(this::refreshAllOpenModelsAndHealth);
        }
    }

    /** Refreshes cached baselines when a relation is newly registered or updated. */
    void primeRelationBaselines(final String modelGuid) {
        final Object doc = handles.findModelDocument(modelGuid);
        if (doc == null) {
            return;
        }
        try {
            final Object modelSource = handles.docGetModelSource.invokeExact(doc);
            if (modelSource != null) {
                refreshBaselines(modelGuid, modelSource);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    void removeModel(final String modelGuid) {
        editSessionsByModel.remove(modelGuid);
        latestBaselinesByModel.remove(modelGuid);
    }

    private void refreshAllOpenModelsAndHealth() {
        if (!coordinator.hasAnyRelations()) {
            return;
        }
        try {
            final Object appCtrl = handles.appCtrlInstance.invokeExact();
            if (appCtrl == null) {
                return;
            }
            // Verified host handle returns List<Object> of open model documents.
            @SuppressWarnings("unchecked")
            final List<Object> docs = (List<Object>) handles.appCtrlGetAllModelDocs.invokeExact(appCtrl);
            if (docs == null) {
                return;
            }
            for (final Object doc : docs) {
                final Object modelSource = handles.docGetModelSource.invokeExact(doc);
                if (modelSource == null) {
                    continue;
                }
                final String modelGuid = handles.modelIdentity(modelSource);
                final List<MirrorRelationDefinition> relations = coordinator.listRelations(modelGuid);
                if (relations.isEmpty()) {
                    continue;
                }
                refreshBaselines(modelGuid, modelSource);
                revalidateRelationHealth(modelGuid, modelSource, relations);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void revalidateRelationHealth(
            final String modelGuid, final Object modelSource, final List<MirrorRelationDefinition> relations)
            throws Throwable {
        final Map<String, Object> objects = indexObjects(modelSource);
        for (final MirrorRelationDefinition relation : relations) {
            final Object objA = objects.get(relation.leftGuid());
            final Object objB = objects.get(relation.rightGuid());
            if (objA == null || objB == null) {
                final MirrorRelationHealthStatus missingStatus = objA == null
                        ? MirrorRelationHealthStatus.MISSING_LEFT
                        : MirrorRelationHealthStatus.MISSING_RIGHT;
                coordinator.notifyHealthChanged(new MirrorRelationHealthEvent(
                        relation.relationId(),
                        modelGuid,
                        missingStatus,
                        "One or both mirrored endpoints are missing."));
                continue;
            }
            final TopologyCheckResult check =
                    operations.validateTopologyObjects(modelSource, objA, objB, relation.axis());
            if (!check.compatible()) {
                coordinator.notifyHealthChanged(new MirrorRelationHealthEvent(
                        relation.relationId(),
                        modelGuid,
                        MirrorRelationHealthStatus.TOPOLOGY_MISMATCH,
                        check.summary()));
            } else {
                coordinator.notifyHealthChanged(new MirrorRelationHealthEvent(
                        relation.relationId(),
                        modelGuid,
                        relation.enabled() ? MirrorRelationHealthStatus.HEALTHY : MirrorRelationHealthStatus.PAUSED,
                        ""));
            }
        }
    }

    private void blockSimultaneousEdit(
            final EditSessionState session,
            final MirrorRelationDefinition relation,
            final Object objA,
            final Object objB,
            final boolean bothMutated)
            throws Throwable {
        session.blocked = true;
        final ObjectSnapshot preA = session.preEditSnapshots.get(relation.leftGuid());
        final ObjectSnapshot preB = session.preEditSnapshots.get(relation.rightGuid());
        restoreObjectSnapshot(objA, relation.kind(), preA);
        restoreObjectSnapshot(objB, relation.kind(), preB);
        session.lastSyncedSnapshots.put(relation.leftGuid(), captureObjectSnapshot(objA, relation.kind(), preA));
        session.lastSyncedSnapshots.put(relation.rightGuid(), captureObjectSnapshot(objB, relation.kind(), preB));
        if (session.notifiedConflictRelations.add(relation.relationId())) {
            final String leftName = objectDisplayName(objA, relation.leftId());
            final String rightName = objectDisplayName(objB, relation.rightId());
            final String reason = bothMutated
                    ? "Simultaneous mutation detected on both mirrored endpoints."
                    : "Both mirrored endpoints are selected during an edit operation.";
            coordinator.notifySimultaneousEditBlocked(
                    new MirrorConflictEvent(relation.relationId(), relation.modelGuid(), leftName, rightName, reason));
        }
    }

    private String objectDisplayName(final Object obj, final String fallback) throws Throwable {
        final String name = (String) handles.controllableGetLocalName.invokeExact(obj);
        if (name != null && !name.isBlank()) {
            return name;
        }
        return fallback.isBlank() ? handles.idString(handles.controllableGetId.invokeExact(obj)) : fallback;
    }

    private void revertWholeEditGroup(final Object modelSource, final EditSessionState session, final Object groupUndo)
            throws Throwable {
        if ((int) handles.groupUndoGetEditCount.invokeExact(groupUndo) > 0) {
            handles.groupUndoUndo.invokeExact(groupUndo);
        }
        final String modelGuid = handles.modelIdentity(modelSource);
        final Map<String, Object> objects = indexObjects(modelSource);
        for (final MirrorRelationDefinition relation : coordinator.enabledRelations(modelGuid)) {
            final Object objA = objects.get(relation.leftGuid());
            final Object objB = objects.get(relation.rightGuid());
            if (objA != null) {
                restoreObjectSnapshot(objA, relation.kind(), session.preEditSnapshots.get(relation.leftGuid()));
            }
            if (objB != null) {
                restoreObjectSnapshot(objB, relation.kind(), session.preEditSnapshots.get(relation.rightGuid()));
            }
        }
        ModelInstanceCoalesceBridge.invalidateCurrentThread();
        handles.modelSourceUpdateModelInstances.invokeExact(modelSource);
    }

    private EditSessionState ensureEditSession(
            final String modelGuid,
            final Object modelSource,
            final List<MirrorRelationDefinition> relations,
            final Object groupUndo)
            throws Throwable {
        final EditSessionState existing = editSessionsByModel.get(modelGuid);
        if (existing != null && existing.groupUndo == groupUndo) {
            return existing;
        }
        final Map<String, Object> objects = indexObjects(modelSource);
        final NativeMirrorOperations.SessionSyncCache syncCache = new NativeMirrorOperations.SessionSyncCache(objects);
        final Map<String, ObjectSnapshot> baseline = latestBaselinesByModel.get(modelGuid);
        final Map<String, ObjectSnapshot> preEdit =
                baseline != null ? new HashMap<>(baseline) : captureSnapshotsForRelations(objects, relations, Map.of());
        final Map<String, NativeMirrorOperations.RelationBasis> frozenBases =
                captureFrozenBases(modelSource, relations, objects, syncCache);
        final EditSessionState created = new EditSessionState(
                groupUndo, objects, preEdit, frozenBases, isAllowedSimultaneousCommand(), syncCache);
        editSessionsByModel.put(modelGuid, created);
        return created;
    }

    /** Limits host references to one edit session because undo can replace objects under the same GUID. */
    private Map<String, Object> indexObjects(final Object modelSource) throws Throwable {
        final List<?> all = (List<?>) handles.modelSourceGetAllObjects.invokeExact(modelSource);
        final Map<String, Object> objects = new HashMap<>();
        if (all != null) {
            for (final Object obj : all) {
                if (obj != null) {
                    objects.putIfAbsent(handles.uuidString(handles.controllableGetGuid.invokeExact(obj)), obj);
                }
            }
        }
        return objects;
    }

    private Map<String, NativeMirrorOperations.RelationBasis> captureFrozenBases(
            final Object modelSource,
            final List<MirrorRelationDefinition> relations,
            final Map<String, Object> objects,
            final NativeMirrorOperations.SessionSyncCache syncCache)
            throws Throwable {
        enterSync();
        try {
            return operations.freezeRelationBases(modelSource, relations, objects, syncCache);
        } finally {
            exitSync();
        }
    }

    private NativeMirrorOperations.RelationBasis resolveSessionBasis(
            final EditSessionState session,
            final Object modelSource,
            final MirrorRelationDefinition relation,
            final Object objA,
            final Object objB) {
        return session.frozenBases.computeIfAbsent(
                relation.relationId(), id -> operations.resolveRelationBasis(modelSource, relation, objA, objB));
    }

    private void refreshBaselines(final String modelGuid, final Object modelSource) throws Throwable {
        final List<MirrorRelationDefinition> relations = coordinator.enabledRelations(modelGuid);
        if (relations.isEmpty()) {
            latestBaselinesByModel.remove(modelGuid);
            return;
        }
        final Map<String, ObjectSnapshot> previous = latestBaselinesByModel.getOrDefault(modelGuid, Map.of());
        latestBaselinesByModel.put(
                modelGuid, captureSnapshotsForRelations(indexObjects(modelSource), relations, previous));
    }

    private Map<String, ObjectSnapshot> captureSnapshotsForRelations(
            final Map<String, Object> objects,
            final List<MirrorRelationDefinition> relations,
            final Map<String, ObjectSnapshot> previous)
            throws Throwable {
        final Map<String, ObjectSnapshot> map = new HashMap<>();
        for (final MirrorRelationDefinition relation : relations) {
            final String leftGuid = relation.leftGuid();
            if (!map.containsKey(leftGuid)) {
                final Object objA = objects.get(leftGuid);
                if (objA != null) {
                    map.put(leftGuid, captureObjectSnapshot(objA, relation.kind(), previous.get(leftGuid)));
                }
            }
            final String rightGuid = relation.rightGuid();
            if (!map.containsKey(rightGuid)) {
                final Object objB = objects.get(rightGuid);
                if (objB != null) {
                    map.put(rightGuid, captureObjectSnapshot(objB, relation.kind(), previous.get(rightGuid)));
                }
            }
        }
        return map;
    }

    private ObjectSnapshot captureObjectSnapshot(
            final Object obj, final MirrorObjectKind kind, final ObjectSnapshot previous) throws Throwable {
        final Map<String, FormSnapshot> forms = new LinkedHashMap<>();
        // Verified host handle returns List<Object> of controllable keyforms.
        @SuppressWarnings("unchecked")
        final List<Object> keyforms = (List<Object>) handles.controllableGetKeyforms.invokeExact(obj);
        if (keyforms != null) {
            for (final Object form : keyforms) {
                if (form != null) {
                    final FormSnapshot snap = captureFormSnapshot(form, kind, previous);
                    forms.put(snap.formGuid(), snap);
                }
            }
        }
        final String structureKey = computeStructureKey(obj);
        final String parentDeformerGuid =
                handles.uuidString(handles.controllableGetTargetDeformerGuid.invokeExact(obj));
        return new ObjectSnapshot(forms, structureKey, parentDeformerGuid);
    }

    /** Host edits can change coordinates in place without a version change. */
    static float[] snapshotPositions(final float[] raw, final FormSnapshot previous) {
        if (raw == null) {
            return null;
        }
        return previous != null && Arrays.equals(raw, previous.positions()) ? previous.positions() : raw.clone();
    }

    private FormSnapshot captureFormSnapshot(
            final Object form, final MirrorObjectKind kind, final ObjectSnapshot previous) throws Throwable {
        final String formGuid = handles.uuidString(handles.formGetGuid.invokeExact(form));
        final int editVersion = (int) handles.formGetEditVersion.invokeExact(form);
        return switch (kind) {
            case ART_MESH -> {
                final float[] raw = (float[]) handles.artMeshFormGetPositions.invokeExact(form);
                final float opacity = (float) handles.drawableFormGetOpacity.invokeExact(form);
                final int drawOrder = (int) handles.drawableFormGetDrawOrder.invokeExact(form);
                yield new FormSnapshot(
                        formGuid,
                        form,
                        editVersion,
                        snapshotPositions(
                                raw, previous == null ? null : previous.forms().get(formGuid)),
                        opacity,
                        drawOrder,
                        0f,
                        0f,
                        0f,
                        1f,
                        false,
                        false);
            }
            case WARP_DEFORMER -> {
                final float[] raw = (float[]) handles.warpFormGetPositions.invokeExact(form);
                final float opacity = (float) handles.deformerFormGetOpacity.invokeExact(form);
                yield new FormSnapshot(
                        formGuid,
                        form,
                        editVersion,
                        snapshotPositions(
                                raw, previous == null ? null : previous.forms().get(formGuid)),
                        opacity,
                        0,
                        0f,
                        0f,
                        0f,
                        1f,
                        false,
                        false);
            }
            case ROTATION_DEFORMER ->
                new FormSnapshot(
                        formGuid,
                        form,
                        editVersion,
                        null,
                        (float) handles.deformerFormGetOpacity.invokeExact(form),
                        0,
                        (float) handles.rotationFormGetOriginX.invokeExact(form),
                        (float) handles.rotationFormGetOriginY.invokeExact(form),
                        (float) handles.rotationFormGetAngle.invokeExact(form),
                        (float) handles.rotationFormGetScale.invokeExact(form),
                        (boolean) handles.rotationFormIsReflectX.invokeExact(form),
                        (boolean) handles.rotationFormIsReflectY.invokeExact(form));
        };
    }

    private void restoreObjectSnapshot(final Object obj, final MirrorObjectKind kind, final ObjectSnapshot snapshot)
            throws Throwable {
        if (obj == null || snapshot == null) {
            return;
        }
        // Verified host handle returns List<Object> of controllable keyforms.
        @SuppressWarnings("unchecked")
        final List<Object> keyforms = (List<Object>) handles.controllableGetKeyforms.invokeExact(obj);
        if (keyforms == null) {
            return;
        }
        for (final Object form : keyforms) {
            final String guid = handles.uuidString(handles.formGetGuid.invokeExact(form));
            final FormSnapshot saved = snapshot.forms().get(guid);
            if (saved == null) {
                continue;
            }
            switch (kind) {
                case ART_MESH -> {
                    if (saved.positions() != null) {
                        handles.artMeshFormSetPositions.invokeExact(
                                form, saved.positions().clone());
                    }
                    handles.drawableFormSetOpacity.invokeExact(form, saved.opacity());
                    handles.drawableFormSetDrawOrder.invokeExact(form, saved.drawOrder());
                }
                case WARP_DEFORMER -> {
                    if (saved.positions() != null) {
                        handles.warpFormSetPositions.invokeExact(
                                form, saved.positions().clone());
                    }
                    handles.deformerFormSetOpacity.invokeExact(form, saved.opacity());
                }
                case ROTATION_DEFORMER -> {
                    handles.rotationFormSetOriginX.invokeExact(form, saved.originX());
                    handles.rotationFormSetOriginY.invokeExact(form, saved.originY());
                    handles.rotationFormSetAngle.invokeExact(form, saved.angle());
                    handles.rotationFormSetScale.invokeExact(form, saved.scale());
                    handles.rotationFormSetReflectX.invokeExact(form, saved.reflectX());
                    handles.rotationFormSetReflectY.invokeExact(form, saved.reflectY());
                    handles.deformerFormSetOpacity.invokeExact(form, saved.opacity());
                }
            }
            handles.formSetUpdated.invokeExact(form);
        }
        if (kind != MirrorObjectKind.ART_MESH) {
            handles.deformerSetUpdatedFlag.invokeExact(obj);
            handles.controllableSetChildrensDirtyFlags.invokeExact(obj);
        }
    }

    private String computeStructureKey(final Object obj) throws Throwable {
        final StringBuilder sb = new StringBuilder();
        final Object grid = handles.controllableGetKeyformGridSource.invokeExact(obj);
        if (grid != null) {
            // Verified host handle returns List<Object> of grid parameter bindings.
            @SuppressWarnings("unchecked")
            final List<Object> bindings = (List<Object>) handles.gridGetBindings.invokeExact(grid);
            if (bindings != null) {
                for (final Object binding : bindings) {
                    sb.append(handles.uuidString(handles.bindingGetParamGuid.invokeExact(binding)))
                            .append(':');
                    // Verified host handle returns List<Float> of binding key values.
                    @SuppressWarnings("unchecked")
                    final List<Float> keys = (List<Float>) handles.bindingGetKeys.invokeExact(binding);
                    if (keys != null) {
                        for (final Float k : keys) {
                            sb.append(k).append(',');
                        }
                    }
                    sb.append(';');
                }
            }
        }
        final Object morphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(obj);
        if (morphSet != null) {
            sb.append('|');
            // Verified host handle returns List<Object> of morph targets.
            @SuppressWarnings("unchecked")
            final List<Object> targets = (List<Object>) handles.morphSetGetTargets.invokeExact(morphSet);
            if (targets != null) {
                for (final Object target : targets) {
                    final Float keyVal = (Float) handles.morphTargetGetKeyValue.invokeExact(target);
                    sb.append(handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target)))
                            .append('=')
                            .append(keyVal)
                            .append(';');
                }
            }
        }
        return sb.toString();
    }

    private Set<String> readSelectionGuidSet() throws Throwable {
        final Object appCtrl = handles.appCtrlInstance.invokeExact();
        if (appCtrl == null) {
            return Set.of();
        }
        final Object updateManager = handles.appCtrlGetUpdateManager.invokeExact(appCtrl);
        if (updateManager == null) {
            return Set.of();
        }
        // Verified host handle returns List<Object> of selected object GUIDs.
        @SuppressWarnings("unchecked")
        final List<Object> guids = (List<Object>) handles.updateManagerGetSelectionGuids.invokeExact(updateManager);
        if (guids == null || guids.isEmpty()) {
            return Set.of();
        }
        final Set<String> set = new HashSet<>(guids.size());
        for (final Object g : guids) {
            set.add(handles.uuidString(g));
        }
        return set;
    }

    private void schedulePaletteRefresh(final boolean parts, final boolean deformers, final boolean params) {
        if (!uiRefreshQueued.compareAndSet(false, true)) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            uiRefreshQueued.set(false);
            handles.refreshEditorUi(parts, deformers, params);
        });
    }

    private static String dstGuid(final MirrorRelationDefinition relation, final MirrorDirection direction) {
        return direction == MirrorDirection.LEFT_TO_RIGHT ? relation.rightGuid() : relation.leftGuid();
    }

    private boolean isSuppressed() {
        return syncDepth.get() > 0 || undoRedoDepth.get() > 0;
    }

    private void enterSync() {
        syncDepth.set(syncDepth.get() + 1);
    }

    private void exitSync() {
        syncDepth.set(Math.max(0, syncDepth.get() - 1));
    }

    private boolean hasSelectedAncestorDeformer(
            final Map<String, Object> objects, final Object controllableObj, final Set<String> selectedGuids)
            throws Throwable {
        if (selectedGuids.isEmpty()) {
            return false;
        }
        Object current = controllableObj;
        for (int depth = 0; depth < MAX_ANCESTOR_WALK_DEPTH && current != null; depth++) {
            final String parentGuid =
                    handles.uuidString(handles.controllableGetTargetDeformerGuid.invokeExact(current));
            if (parentGuid.isEmpty()) {
                return false;
            }
            if (selectedGuids.contains(parentGuid)) {
                return true;
            }
            current = objects.get(parentGuid);
        }
        return false;
    }

    /** Returns the active edit session's last synced snapshot for {@code objectGuid} (for unit tests). */
    ObjectSnapshot lastSyncedSnapshotForTest(final String modelGuid, final String objectGuid) {
        final EditSessionState session = editSessionsByModel.get(modelGuid);
        return session == null ? null : session.lastSyncedSnapshots.get(objectGuid);
    }

    /** Returns true when an active edit session exists for {@code modelGuid} (for unit tests). */
    boolean hasActiveSessionForTest(final String modelGuid) {
        return editSessionsByModel.containsKey(modelGuid);
    }

    private static boolean isAllowedSimultaneousCommand() {
        return STACK_WALKER.walk(
                frames -> frames.anyMatch(frame -> frame.getClassName().contains(AUTO_SHAPE_BLEND_CLASS_FRAGMENT)));
    }

    private static final class EditSessionState {
        final Object groupUndo;
        final Map<String, Object> objectsByGuid;
        final Map<String, ObjectSnapshot> preEditSnapshots;
        final Map<String, ObjectSnapshot> lastSyncedSnapshots;
        final Map<String, NativeMirrorOperations.RelationBasis> frozenBases;
        final boolean allowSimultaneousBulkCommand;
        final NativeMirrorOperations.SessionSyncCache syncCache;
        final Set<String> admittedDestinationGuids = new HashSet<>();
        final Map<String, MirrorDirection> touchedDirections = new HashMap<>();
        final Set<String> structuralDirtyRelations = new HashSet<>();
        final Set<String> ancestorCompensatedRelations = new HashSet<>();
        final Set<String> notifiedConflictRelations = new HashSet<>();
        boolean blocked;

        EditSessionState(
                final Object groupUndo,
                final Map<String, Object> objectsByGuid,
                final Map<String, ObjectSnapshot> preEditSnapshots,
                final Map<String, NativeMirrorOperations.RelationBasis> frozenBases,
                final boolean allowSimultaneousBulkCommand,
                final NativeMirrorOperations.SessionSyncCache syncCache) {
            this.groupUndo = groupUndo;
            this.objectsByGuid = objectsByGuid;
            this.preEditSnapshots = preEditSnapshots;
            this.lastSyncedSnapshots = new HashMap<>(preEditSnapshots);
            this.frozenBases = new HashMap<>(frozenBases);
            this.allowSimultaneousBulkCommand = allowSimultaneousBulkCommand;
            this.syncCache = syncCache;
        }
    }
}
