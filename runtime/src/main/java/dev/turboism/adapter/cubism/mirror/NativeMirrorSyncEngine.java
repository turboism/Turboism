package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.EditAction;
import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.EndpointDiff;
import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.FormSnapshot;
import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.ObjectSnapshot;
import dev.turboism.adapter.cubism.mirror.MirrorEditClassifier.StructureSnapshot;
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
    private static final Object[] EMPTY_OBJECT_ARRAY = new Object[0];
    private static final String[] EMPTY_STRING_ARRAY = new String[0];
    private static final float[][] EMPTY_FLOAT_MATRIX = new float[0][];
    private static final Float[] EMPTY_BOXED_FLOAT_ARRAY = new Float[0];

    private static final byte SEL_LEFT = 1;
    private static final byte SEL_RIGHT = 1 << 1;
    private static final byte SEL_LEFT_ANCESTOR = 1 << 2;
    private static final byte SEL_RIGHT_ANCESTOR = 1 << 3;
    private static final byte SEL_ANY = SEL_LEFT | SEL_RIGHT | SEL_LEFT_ANCESTOR | SEL_RIGHT_ANCESTOR;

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
            final Map<String, ObjectSnapshot> preEditSnapshots =
                    reuseOrCaptureSnapshotsForRelations(objects, relations, latestBaselinesByModel.get(modelGuid));
            final boolean allowSimultaneousBulkCommand = isAllowedSimultaneousCommand();
            final List<Object> rawSelection = readRawSelectionGuids();
            final EditSessionState session = new EditSessionState(
                    groupUndo, objects, preEditSnapshots, Map.of(), allowSimultaneousBulkCommand, syncCache);
            final byte[] selectionFlags = resolveRelationSelectionFlags(session, relations, rawSelection, objects);
            final List<MirrorRelationDefinition> activeRelations =
                    collectActiveRelations(relations, selectionFlags, allowSimultaneousBulkCommand);
            if (!activeRelations.isEmpty()) {
                session.frozenBases.putAll(captureFrozenBases(modelSource, activeRelations, objects, syncCache));
            }
            latestBaselinesByModel.put(modelGuid, preEditSnapshots);
            editSessionsByModel.put(modelGuid, session);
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
            final List<Object> rawSelection = readRawSelectionGuids();
            final byte[] selectionFlags = resolveRelationSelectionFlags(session, relations, rawSelection, objects);
            final Object modelInstance = handles.modelSourceGetCurrentInstance != null
                    ? handles.modelSourceGetCurrentInstance.invokeExact(modelSource)
                    : null;

            enterSync();
            try {
                boolean mutatedAny = false;
                for (int i = 0; i < relations.size(); i++) {
                    final byte flags = selectionFlags[i];
                    if ((flags & SEL_ANY) == 0 && !session.allowSimultaneousBulkCommand) {
                        continue;
                    }
                    final MirrorRelationDefinition relation = relations.get(i);
                    final Object objA = objects.get(relation.leftGuid());
                    final Object objB = objects.get(relation.rightGuid());
                    if (objA == null || objB == null) {
                        continue;
                    }
                    final boolean leftSelected = (flags & SEL_LEFT) != 0;
                    final boolean rightSelected = (flags & SEL_RIGHT) != 0;
                    final boolean leftHasSelectedAncestor = (flags & SEL_LEFT_ANCESTOR) != 0;
                    final boolean rightHasSelectedAncestor = (flags & SEL_RIGHT_ANCESTOR) != 0;

                    final ObjectSnapshot preA = session.preEditSnapshots.get(relation.leftGuid());
                    final ObjectSnapshot preB = session.preEditSnapshots.get(relation.rightGuid());
                    final ObjectSnapshot lastA = session.lastSyncedSnapshots.get(relation.leftGuid());
                    final ObjectSnapshot lastB = session.lastSyncedSnapshots.get(relation.rightGuid());
                    final UpdateCapture capA = captureForUpdate(
                            modelInstance, objA, relation.kind(), lastA, session.allowSimultaneousBulkCommand);
                    final UpdateCapture capB = captureForUpdate(
                            modelInstance, objB, relation.kind(), lastB, session.allowSimultaneousBulkCommand);
                    final ObjectSnapshot curA = capA.snapshot();
                    final ObjectSnapshot curB = capB.snapshot();

                    final EndpointDiff diffA = capA.singleUpdatedForm() != null
                            ? MirrorEditClassifier.classifySingleFormDelta(
                                    preA,
                                    lastA,
                                    curA,
                                    capA.singlePrevForm(),
                                    capA.singleUpdatedForm(),
                                    relation.channels())
                            : MirrorEditClassifier.classifyDelta(preA, lastA, curA, relation.channels(), true);
                    final EndpointDiff diffB = capB.singleUpdatedForm() != null
                            ? MirrorEditClassifier.classifySingleFormDelta(
                                    preB,
                                    lastB,
                                    curB,
                                    capB.singlePrevForm(),
                                    capB.singleUpdatedForm(),
                                    relation.channels())
                            : MirrorEditClassifier.classifyDelta(preB, lastB, curB, relation.channels(), true);
                    if (diffA.reparented() || diffB.reparented()) {
                        session.invalidateSelectionCache();
                    }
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
                    Object firstMutatedDstForm = null;
                    List<Object> mutatedDstForms = null;
                    for (final Object srcForm : dirtyForms) {
                        final Object dstForm = operations.syncEditedFormFastReturningTarget(
                                modelSource, relation, srcObj, dstObj, srcForm, direction, basis, session.syncCache);
                        if (dstForm != null) {
                            mutatedAny = true;
                            if (firstMutatedDstForm == null) {
                                firstMutatedDstForm = dstForm;
                            } else {
                                if (mutatedDstForms == null) {
                                    mutatedDstForms = new ArrayList<>();
                                    mutatedDstForms.add(firstMutatedDstForm);
                                }
                                mutatedDstForms.add(dstForm);
                            }
                        } else {
                            session.structuralDirtyRelations.add(relation.relationId());
                            session.syncCache.invalidateRelation(relation.relationId());
                        }
                    }
                    final String srcGuid = fromA ? relation.leftGuid() : relation.rightGuid();
                    final String dstGuid = fromA ? relation.rightGuid() : relation.leftGuid();
                    final ObjectSnapshot curSrc = fromA ? curA : curB;
                    final ObjectSnapshot curDst = fromA ? curB : curA;
                    session.lastSyncedSnapshots.put(srcGuid, curSrc);
                    if (mutatedDstForms != null) {
                        session.lastSyncedSnapshots.put(
                                dstGuid, refreshMutatedFormsSnapshot(dstObj, curDst, mutatedDstForms, relation.kind()));
                    } else if (firstMutatedDstForm != null) {
                        session.lastSyncedSnapshots.put(
                                dstGuid,
                                refreshSingleFormSnapshot(dstObj, curDst, firstMutatedDstForm, relation.kind()));
                    } else {
                        session.lastSyncedSnapshots.put(dstGuid, curDst);
                    }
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
                            MirrorEditClassifier.classifyDelta(preA, lastA, curA, relation.channels(), true);
                    final EndpointDiff trailingB =
                            MirrorEditClassifier.classifyDelta(preB, lastB, curB, relation.channels(), true);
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
                        activeSession.lastSyncedSnapshots.put(relation.leftGuid(), curA);
                        activeSession.lastSyncedSnapshots.put(relation.rightGuid(), curB);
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
                        activeSession.lastSyncedSnapshots.put(relation.leftGuid(), curA);
                        activeSession.lastSyncedSnapshots.put(relation.rightGuid(), curB);
                        continue;
                    }
                    if ((trailingA.reparented() || trailingB.reparented())
                            && !sessionA.deformationChanged()
                            && !sessionB.deformationChanged()) {
                        activeSession.lastSyncedSnapshots.put(relation.leftGuid(), curA);
                        activeSession.lastSyncedSnapshots.put(relation.rightGuid(), curB);
                        continue;
                    }
                    if (!trailingA.deformationChanged()
                            && !trailingB.deformationChanged()
                            && trailingA.anyAttributeChanged()
                            && trailingB.anyAttributeChanged()) {
                        activeSession.lastSyncedSnapshots.put(relation.leftGuid(), curA);
                        activeSession.lastSyncedSnapshots.put(relation.rightGuid(), curB);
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
                        activeSession.lastSyncedSnapshots.put(relation.leftGuid(), curA);
                        activeSession.lastSyncedSnapshots.put(relation.rightGuid(), curB);
                        continue;
                    }

                    MirrorDirection direction = activeSession.touchedDirections.get(relation.relationId());
                    if (direction == null) {
                        if (trailingSyncA || structuralChangeA) {
                            direction = MirrorDirection.LEFT_TO_RIGHT;
                        } else if (trailingSyncB || structuralChangeB) {
                            direction = MirrorDirection.RIGHT_TO_LEFT;
                        } else {
                            activeSession.lastSyncedSnapshots.put(relation.leftGuid(), curA);
                            activeSession.lastSyncedSnapshots.put(relation.rightGuid(), curB);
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
                    activeSession.lastSyncedSnapshots.put(
                            relation.leftGuid(), captureObjectSnapshot(objA, relation.kind(), curA));
                    activeSession.lastSyncedSnapshots.put(
                            relation.rightGuid(), captureObjectSnapshot(objB, relation.kind(), curB));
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
                activeSession.endEditCommitted = true;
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
            final EditSessionState ended = editSessionsByModel.remove(modelGuid);
            if (coordinator.enabledRelations(modelGuid).isEmpty()) {
                latestBaselinesByModel.remove(modelGuid);
            } else if (ended != null && ended.endEditCommitted && !ended.blocked) {
                latestBaselinesByModel.put(modelGuid, ended.lastSyncedSnapshots);
            } else {
                latestBaselinesByModel.remove(modelGuid);
            }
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
        if (entering && !latestBaselinesByModel.isEmpty()) {
            latestBaselinesByModel.clear();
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
        final Map<String, ObjectSnapshot> preEdit =
                reuseOrCaptureSnapshotsForRelations(objects, relations, latestBaselinesByModel.get(modelGuid));
        final boolean allowSimultaneousBulkCommand = isAllowedSimultaneousCommand();
        final List<Object> rawSelection = readRawSelectionGuids();
        final EditSessionState created =
                new EditSessionState(groupUndo, objects, preEdit, Map.of(), allowSimultaneousBulkCommand, syncCache);
        final byte[] selectionFlags = resolveRelationSelectionFlags(created, relations, rawSelection, objects);
        final List<MirrorRelationDefinition> activeRelations =
                collectActiveRelations(relations, selectionFlags, allowSimultaneousBulkCommand);
        if (!activeRelations.isEmpty()) {
            created.frozenBases.putAll(captureFrozenBases(modelSource, activeRelations, objects, syncCache));
        }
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

    private Map<String, ObjectSnapshot> reuseOrCaptureSnapshotsForRelations(
            final Map<String, Object> objects,
            final List<MirrorRelationDefinition> relations,
            final Map<String, ObjectSnapshot> existingBaselines)
            throws Throwable {
        final Map<String, ObjectSnapshot> map = new HashMap<>();
        for (final MirrorRelationDefinition relation : relations) {
            final String leftGuid = relation.leftGuid();
            if (!map.containsKey(leftGuid)) {
                final Object objA = objects.get(leftGuid);
                if (objA != null) {
                    final ObjectSnapshot reused = existingBaselines == null ? null : existingBaselines.get(leftGuid);
                    map.put(leftGuid, reused != null ? reused : captureObjectSnapshot(objA, relation.kind(), null));
                }
            }
            final String rightGuid = relation.rightGuid();
            if (!map.containsKey(rightGuid)) {
                final Object objB = objects.get(rightGuid);
                if (objB != null) {
                    final ObjectSnapshot reused = existingBaselines == null ? null : existingBaselines.get(rightGuid);
                    map.put(rightGuid, reused != null ? reused : captureObjectSnapshot(objB, relation.kind(), null));
                }
            }
        }
        return map;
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

    private UpdateCapture captureForUpdate(
            final Object modelInstance,
            final Object obj,
            final MirrorObjectKind kind,
            final ObjectSnapshot last,
            final boolean allowSimultaneousBulkCommand)
            throws Throwable {
        if (!allowSimultaneousBulkCommand && last != null && matchesStructure(obj, last.structure())) {
            // Verified host handle returns List<Object> of controllable keyforms.
            @SuppressWarnings("unchecked")
            final List<Object> keyforms = (List<Object>) handles.controllableGetKeyforms.invokeExact(obj);
            if (keyforms != null && keyforms.size() == last.forms().size()) {
                final Object activeForm = resolveActiveKeyform(modelInstance, obj);
                if (activeForm != null) {
                    final String activeFormGuid = handles.uuidString(handles.formGetGuid.invokeExact(activeForm));
                    final FormSnapshot prevForm = last.forms().get(activeFormGuid);
                    if (prevForm != null) {
                        final Object rawParent = handles.controllableGetTargetDeformerGuid.invokeExact(obj);
                        final boolean parentSame = Objects.equals(rawParent, last.parentDeformerGuidObj());
                        final String parentGuid =
                                parentSame ? last.parentDeformerGuid() : handles.uuidString(rawParent);
                        final FormSnapshot updatedForm =
                                captureFormSnapshotIfChanged(activeForm, activeFormGuid, kind, prevForm);
                        if (MirrorEditClassifier.sameInstance(updatedForm, prevForm) && parentSame) {
                            return new UpdateCapture(last, null, null);
                        }
                        final Map<String, FormSnapshot> nextForms;
                        if (MirrorEditClassifier.sameInstance(updatedForm, prevForm)) {
                            nextForms = last.forms();
                        } else {
                            nextForms = new HashMap<>(last.forms());
                            nextForms.put(activeFormGuid, updatedForm);
                        }
                        final ObjectSnapshot nextSnap =
                                new ObjectSnapshot(nextForms, last.structure(), rawParent, parentGuid);
                        return new UpdateCapture(nextSnap, prevForm, updatedForm);
                    }
                }
            }
        }
        return new UpdateCapture(captureObjectSnapshot(obj, kind, last), null, null);
    }

    private Object resolveActiveKeyform(final Object modelInstance, final Object obj) throws Throwable {
        if (modelInstance == null || handles.modelGetObjectByGuid == null) {
            return null;
        }
        final Object guidObj = handles.controllableGetGuid.invokeExact(obj);
        if (guidObj == null) {
            return null;
        }
        final Object instance = handles.modelGetObjectByGuid.invokeExact(modelInstance, guidObj);
        if (instance == null) {
            return null;
        }
        Object activeForm = handles.instanceGetCurrentKeyform != null
                ? handles.instanceGetCurrentKeyform.invokeExact(instance)
                : null;
        if (activeForm == null && handles.instanceGetCurrentGridKeyform != null) {
            activeForm = handles.instanceGetCurrentGridKeyform.invokeExact(instance);
        }
        return activeForm;
    }

    private ObjectSnapshot refreshSingleFormSnapshot(
            final Object obj, final ObjectSnapshot base, final Object mutatedForm, final MirrorObjectKind kind)
            throws Throwable {
        if (base == null) {
            return captureObjectSnapshot(obj, kind, null);
        }
        final String formGuid = handles.uuidString(handles.formGetGuid.invokeExact(mutatedForm));
        final FormSnapshot prevForm = base.forms().get(formGuid);
        final FormSnapshot updated = captureFormSnapshotIfChanged(mutatedForm, formGuid, kind, prevForm);
        if (MirrorEditClassifier.sameInstance(updated, prevForm)) {
            return base;
        }
        final Map<String, FormSnapshot> nextForms = new HashMap<>(base.forms());
        nextForms.put(formGuid, updated);
        return new ObjectSnapshot(nextForms, base.structure(), base.parentDeformerGuidObj(), base.parentDeformerGuid());
    }

    private ObjectSnapshot refreshMutatedFormsSnapshot(
            final Object obj, final ObjectSnapshot base, final List<Object> mutatedForms, final MirrorObjectKind kind)
            throws Throwable {
        if (base == null) {
            return captureObjectSnapshot(obj, kind, null);
        }
        Map<String, FormSnapshot> nextForms = null;
        for (final Object mutatedForm : mutatedForms) {
            final String formGuid = handles.uuidString(handles.formGetGuid.invokeExact(mutatedForm));
            final FormSnapshot prevForm = (nextForms != null ? nextForms : base.forms()).get(formGuid);
            final FormSnapshot updated = captureFormSnapshotIfChanged(mutatedForm, formGuid, kind, prevForm);
            if (!MirrorEditClassifier.sameInstance(updated, prevForm)) {
                if (nextForms == null) {
                    nextForms = new HashMap<>(base.forms());
                }
                nextForms.put(formGuid, updated);
            }
        }
        if (nextForms == null) {
            return base;
        }
        return new ObjectSnapshot(nextForms, base.structure(), base.parentDeformerGuidObj(), base.parentDeformerGuid());
    }

    private ObjectSnapshot captureObjectSnapshot(
            final Object obj, final MirrorObjectKind kind, final ObjectSnapshot previous) throws Throwable {
        final StructureSnapshot structure = previous != null && matchesStructure(obj, previous.structure())
                ? previous.structure()
                : captureStructureSnapshot(obj);
        final Object rawParent = handles.controllableGetTargetDeformerGuid.invokeExact(obj);
        final boolean parentSame = previous != null && Objects.equals(rawParent, previous.parentDeformerGuidObj());
        final String parentDeformerGuid = parentSame ? previous.parentDeformerGuid() : handles.uuidString(rawParent);

        // Verified host handle returns List<Object> of controllable keyforms.
        @SuppressWarnings("unchecked")
        final List<Object> keyforms = (List<Object>) handles.controllableGetKeyforms.invokeExact(obj);
        final Map<String, FormSnapshot> forms = new LinkedHashMap<>();
        boolean anyFormChanged = previous == null
                || keyforms == null
                || keyforms.size() != previous.forms().size();
        if (keyforms != null) {
            for (final Object form : keyforms) {
                if (form != null) {
                    final String formGuid = handles.uuidString(handles.formGetGuid.invokeExact(form));
                    final FormSnapshot prevForm =
                            previous == null ? null : previous.forms().get(formGuid);
                    final FormSnapshot snap = captureFormSnapshotIfChanged(form, formGuid, kind, prevForm);
                    if (!MirrorEditClassifier.sameInstance(snap, prevForm)) {
                        anyFormChanged = true;
                    }
                    forms.put(formGuid, snap);
                }
            }
        }
        if (previous != null
                && !anyFormChanged
                && parentSame
                && MirrorEditClassifier.sameInstance(structure, previous.structure())) {
            return previous;
        }
        return new ObjectSnapshot(forms, structure, rawParent, parentDeformerGuid);
    }

    /** Host edits can change coordinates in place without a version change. */
    static float[] snapshotPositions(final float[] raw, final FormSnapshot previous) {
        if (raw == null) {
            return null;
        }
        return previous != null && !MirrorEditClassifier.positionsDiffer(raw, previous.positions())
                ? previous.positions()
                : raw.clone();
    }

    private FormSnapshot captureFormSnapshotIfChanged(
            final Object form, final String formGuid, final MirrorObjectKind kind, final FormSnapshot previous)
            throws Throwable {
        final int editVersion = (int) handles.formGetEditVersion.invokeExact(form);
        return switch (kind) {
            case ART_MESH -> {
                final float[] raw = (float[]) handles.artMeshFormGetPositions.invokeExact(form);
                final float opacity = (float) handles.drawableFormGetOpacity.invokeExact(form);
                final int drawOrder = (int) handles.drawableFormGetDrawOrder.invokeExact(form);
                final float[] positions = snapshotPositions(raw, previous);
                if (previous != null
                        && previous.formRef() == form
                        && previous.editVersion() == editVersion
                        && previous.positions() == positions
                        && previous.drawOrder() == drawOrder
                        && Math.abs(previous.opacity() - opacity) <= MirrorEditClassifier.FLOAT_DIFF_EPSILON) {
                    yield previous;
                }
                yield new FormSnapshot(
                        formGuid, form, editVersion, positions, opacity, drawOrder, 0f, 0f, 0f, 1f, false, false);
            }
            case WARP_DEFORMER -> {
                final float[] raw = (float[]) handles.warpFormGetPositions.invokeExact(form);
                final float opacity = (float) handles.deformerFormGetOpacity.invokeExact(form);
                final float[] positions = snapshotPositions(raw, previous);
                if (previous != null
                        && previous.formRef() == form
                        && previous.editVersion() == editVersion
                        && previous.positions() == positions
                        && Math.abs(previous.opacity() - opacity) <= MirrorEditClassifier.FLOAT_DIFF_EPSILON) {
                    yield previous;
                }
                yield new FormSnapshot(
                        formGuid, form, editVersion, positions, opacity, 0, 0f, 0f, 0f, 1f, false, false);
            }
            case ROTATION_DEFORMER -> {
                final float opacity = (float) handles.deformerFormGetOpacity.invokeExact(form);
                final float originX = (float) handles.rotationFormGetOriginX.invokeExact(form);
                final float originY = (float) handles.rotationFormGetOriginY.invokeExact(form);
                final float angle = (float) handles.rotationFormGetAngle.invokeExact(form);
                final float scale = (float) handles.rotationFormGetScale.invokeExact(form);
                final boolean reflectX = (boolean) handles.rotationFormIsReflectX.invokeExact(form);
                final boolean reflectY = (boolean) handles.rotationFormIsReflectY.invokeExact(form);
                if (previous != null
                        && previous.formRef() == form
                        && previous.editVersion() == editVersion
                        && Math.abs(previous.opacity() - opacity) <= MirrorEditClassifier.FLOAT_DIFF_EPSILON
                        && Math.abs(previous.originX() - originX) <= MirrorEditClassifier.FLOAT_DIFF_EPSILON
                        && Math.abs(previous.originY() - originY) <= MirrorEditClassifier.FLOAT_DIFF_EPSILON
                        && Math.abs(previous.angle() - angle) <= MirrorEditClassifier.FLOAT_DIFF_EPSILON
                        && Math.abs(previous.scale() - scale) <= MirrorEditClassifier.FLOAT_DIFF_EPSILON
                        && previous.reflectX() == reflectX
                        && previous.reflectY() == reflectY) {
                    yield previous;
                }
                yield new FormSnapshot(
                        formGuid,
                        form,
                        editVersion,
                        null,
                        opacity,
                        0,
                        originX,
                        originY,
                        angle,
                        scale,
                        reflectX,
                        reflectY);
            }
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

    private boolean matchesStructure(final Object obj, final StructureSnapshot previous) throws Throwable {
        if (previous == null || previous.legacyKey != null) {
            return false;
        }
        final Object grid = handles.controllableGetKeyformGridSource.invokeExact(obj);
        final List<Object> bindings;
        if (grid != null) {
            // Verified host handle returns List<Object> of grid parameter bindings.
            @SuppressWarnings("unchecked")
            final List<Object> rawBindings = (List<Object>) handles.gridGetBindings.invokeExact(grid);
            bindings = rawBindings;
        } else {
            bindings = null;
        }
        final int bindingCount = bindings == null ? 0 : bindings.size();
        if (bindingCount != previous.bindingParamGuidObjs.length) {
            return false;
        }
        for (int i = 0; i < bindingCount; i++) {
            final Object binding = bindings.get(i);
            final Object paramGuidObj = handles.bindingGetParamGuid.invokeExact(binding);
            if (!guidMatches(paramGuidObj, previous.bindingParamGuidObjs[i], previous.bindingParamGuidStrs[i])) {
                return false;
            }
            // Verified host handle returns List<Float> of binding key values.
            @SuppressWarnings("unchecked")
            final List<Float> keys = (List<Float>) handles.bindingGetKeys.invokeExact(binding);
            final float[] prevKeys = previous.bindingKeys[i];
            final int keyCount = keys == null ? 0 : keys.size();
            if (keyCount != prevKeys.length) {
                return false;
            }
            for (int j = 0; j < keyCount; j++) {
                final Float k = keys.get(j);
                final float kv = k == null ? Float.NaN : k;
                if (Float.floatToIntBits(kv) != Float.floatToIntBits(prevKeys[j])) {
                    return false;
                }
            }
        }

        final Object morphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(obj);
        final List<Object> targets;
        if (morphSet != null) {
            // Verified host handle returns List<Object> of morph targets.
            @SuppressWarnings("unchecked")
            final List<Object> rawTargets = (List<Object>) handles.morphSetGetTargets.invokeExact(morphSet);
            targets = rawTargets;
        } else {
            targets = null;
        }
        final int targetCount = targets == null ? 0 : targets.size();
        if (targetCount != previous.morphTargetParamGuidObjs.length) {
            return false;
        }
        for (int i = 0; i < targetCount; i++) {
            final Object target = targets.get(i);
            final Object paramGuidObj = handles.morphTargetGetParamGuid.invokeExact(target);
            if (!guidMatches(
                    paramGuidObj, previous.morphTargetParamGuidObjs[i], previous.morphTargetParamGuidStrs[i])) {
                return false;
            }
            final Float keyVal = (Float) handles.morphTargetGetKeyValue.invokeExact(target);
            if (!Objects.equals(keyVal, previous.morphTargetKeyValues[i])) {
                return false;
            }
        }
        return true;
    }

    private boolean guidMatches(final Object currentObj, final Object prevObj, final String prevStr) throws Throwable {
        if (currentObj == prevObj) {
            return true;
        }
        if (currentObj != null && currentObj.equals(prevObj)) {
            return true;
        }
        return handles.uuidString(currentObj).equals(prevStr);
    }

    private StructureSnapshot captureStructureSnapshot(final Object obj) throws Throwable {
        final Object grid = handles.controllableGetKeyformGridSource.invokeExact(obj);
        final Object[] bindingGuidObjs;
        final String[] bindingGuidStrs;
        final float[][] bindingKeys;
        if (grid != null) {
            // Verified host handle returns List<Object> of grid parameter bindings.
            @SuppressWarnings("unchecked")
            final List<Object> bindings = (List<Object>) handles.gridGetBindings.invokeExact(grid);
            if (bindings != null && !bindings.isEmpty()) {
                final int count = bindings.size();
                bindingGuidObjs = new Object[count];
                bindingGuidStrs = new String[count];
                bindingKeys = new float[count][];
                for (int i = 0; i < count; i++) {
                    final Object binding = bindings.get(i);
                    final Object guidObj = handles.bindingGetParamGuid.invokeExact(binding);
                    bindingGuidObjs[i] = guidObj;
                    bindingGuidStrs[i] = handles.uuidString(guidObj);
                    // Verified host handle returns List<Float> of binding key values.
                    @SuppressWarnings("unchecked")
                    final List<Float> keys = (List<Float>) handles.bindingGetKeys.invokeExact(binding);
                    if (keys != null && !keys.isEmpty()) {
                        final float[] keyArr = new float[keys.size()];
                        for (int j = 0; j < keys.size(); j++) {
                            final Float k = keys.get(j);
                            keyArr[j] = k == null ? Float.NaN : k;
                        }
                        bindingKeys[i] = keyArr;
                    } else {
                        bindingKeys[i] = new float[0];
                    }
                }
            } else {
                bindingGuidObjs = EMPTY_OBJECT_ARRAY;
                bindingGuidStrs = EMPTY_STRING_ARRAY;
                bindingKeys = EMPTY_FLOAT_MATRIX;
            }
        } else {
            bindingGuidObjs = EMPTY_OBJECT_ARRAY;
            bindingGuidStrs = EMPTY_STRING_ARRAY;
            bindingKeys = EMPTY_FLOAT_MATRIX;
        }

        final Object morphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(obj);
        final Object[] morphGuidObjs;
        final String[] morphGuidStrs;
        final Float[] morphKeyValues;
        if (morphSet != null) {
            // Verified host handle returns List<Object> of morph targets.
            @SuppressWarnings("unchecked")
            final List<Object> targets = (List<Object>) handles.morphSetGetTargets.invokeExact(morphSet);
            if (targets != null && !targets.isEmpty()) {
                final int count = targets.size();
                morphGuidObjs = new Object[count];
                morphGuidStrs = new String[count];
                morphKeyValues = new Float[count];
                for (int i = 0; i < count; i++) {
                    final Object target = targets.get(i);
                    final Object guidObj = handles.morphTargetGetParamGuid.invokeExact(target);
                    morphGuidObjs[i] = guidObj;
                    morphGuidStrs[i] = handles.uuidString(guidObj);
                    morphKeyValues[i] = (Float) handles.morphTargetGetKeyValue.invokeExact(target);
                }
            } else {
                morphGuidObjs = EMPTY_OBJECT_ARRAY;
                morphGuidStrs = EMPTY_STRING_ARRAY;
                morphKeyValues = EMPTY_BOXED_FLOAT_ARRAY;
            }
        } else {
            morphGuidObjs = EMPTY_OBJECT_ARRAY;
            morphGuidStrs = EMPTY_STRING_ARRAY;
            morphKeyValues = EMPTY_BOXED_FLOAT_ARRAY;
        }

        if (bindingGuidObjs.length == 0 && morphGuidObjs.length == 0) {
            return StructureSnapshot.EMPTY;
        }
        return new StructureSnapshot(
                bindingGuidObjs, bindingGuidStrs, bindingKeys, morphGuidObjs, morphGuidStrs, morphKeyValues);
    }

    private List<Object> readRawSelectionGuids() throws Throwable {
        final Object appCtrl = handles.appCtrlInstance.invokeExact();
        if (appCtrl == null) {
            return List.of();
        }
        final Object updateManager = handles.appCtrlGetUpdateManager.invokeExact(appCtrl);
        if (updateManager == null) {
            return List.of();
        }
        // Verified host handle returns List<Object> of selected object GUIDs.
        @SuppressWarnings("unchecked")
        final List<Object> guids = (List<Object>) handles.updateManagerGetSelectionGuids.invokeExact(updateManager);
        return guids == null ? List.of() : guids;
    }

    private Set<String> readSelectionGuidSet() throws Throwable {
        final List<Object> guids = readRawSelectionGuids();
        if (guids.isEmpty()) {
            return Set.of();
        }
        final Set<String> set = new HashSet<>(guids.size());
        for (final Object g : guids) {
            set.add(handles.uuidString(g));
        }
        return set;
    }

    private byte[] resolveRelationSelectionFlags(
            final EditSessionState session,
            final List<MirrorRelationDefinition> relations,
            final List<Object> rawSelection,
            final Map<String, Object> objects)
            throws Throwable {
        if (session.selectionCacheValid(relations, rawSelection)) {
            return session.cachedSelectionFlags;
        }
        final int rawSize = rawSelection.size();
        final Object[] rawCopy = rawSize == 0 ? EMPTY_OBJECT_ARRAY : new Object[rawSize];
        final Set<String> selectedGuids;
        if (rawSize == 0) {
            selectedGuids = Set.of();
        } else {
            selectedGuids = new HashSet<>(rawSize);
            for (int i = 0; i < rawSize; i++) {
                final Object g = rawSelection.get(i);
                rawCopy[i] = g;
                selectedGuids.add(handles.uuidString(g));
            }
        }
        final int relCount = relations.size();
        final byte[] flags = new byte[relCount];
        final String[] relIds = new String[relCount];
        for (int i = 0; i < relCount; i++) {
            final MirrorRelationDefinition relation = relations.get(i);
            relIds[i] = relation.relationId();
            if (selectedGuids.isEmpty()) {
                continue;
            }
            final Object objA = objects.get(relation.leftGuid());
            final Object objB = objects.get(relation.rightGuid());
            if (objA == null || objB == null) {
                continue;
            }
            byte f = 0;
            if (selectedGuids.contains(relation.leftGuid())) {
                f |= SEL_LEFT;
            }
            if (selectedGuids.contains(relation.rightGuid())) {
                f |= SEL_RIGHT;
            }
            if (hasSelectedAncestorDeformer(objects, objA, selectedGuids)) {
                f |= SEL_LEFT_ANCESTOR;
            }
            if (hasSelectedAncestorDeformer(objects, objB, selectedGuids)) {
                f |= SEL_RIGHT_ANCESTOR;
            }
            flags[i] = f;
        }
        session.updateSelectionCache(rawCopy, relations, relIds, flags);
        return flags;
    }

    private static List<MirrorRelationDefinition> collectActiveRelations(
            final List<MirrorRelationDefinition> relations,
            final byte[] selectionFlags,
            final boolean allowSimultaneousBulkCommand) {
        if (allowSimultaneousBulkCommand) {
            return relations;
        }
        List<MirrorRelationDefinition> active = null;
        for (int i = 0; i < relations.size(); i++) {
            if ((selectionFlags[i] & SEL_ANY) != 0) {
                if (active == null) {
                    active = new ArrayList<>();
                }
                active.add(relations.get(i));
            }
        }
        return active == null ? List.of() : active;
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

    private record UpdateCapture(
            ObjectSnapshot snapshot, FormSnapshot singlePrevForm, FormSnapshot singleUpdatedForm) {}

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
        boolean endEditCommitted;

        private Object[] cachedRawSelection;
        private List<MirrorRelationDefinition> cachedSelectionRelationsRef;
        private String[] cachedSelectionRelationIds;
        byte[] cachedSelectionFlags;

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

        boolean selectionCacheValid(final List<MirrorRelationDefinition> relations, final List<Object> rawSelection) {
            if (cachedRawSelection == null || cachedSelectionFlags == null) {
                return false;
            }
            if (rawSelection.size() != cachedRawSelection.length) {
                return false;
            }
            for (int i = 0; i < cachedRawSelection.length; i++) {
                if (!Objects.equals(rawSelection.get(i), cachedRawSelection[i])) {
                    return false;
                }
            }
            if (relations == cachedSelectionRelationsRef) {
                return true;
            }
            if (cachedSelectionRelationIds == null || relations.size() != cachedSelectionRelationIds.length) {
                return false;
            }
            for (int i = 0; i < cachedSelectionRelationIds.length; i++) {
                if (!relations.get(i).relationId().equals(cachedSelectionRelationIds[i])) {
                    return false;
                }
            }
            cachedSelectionRelationsRef = relations;
            return true;
        }

        void updateSelectionCache(
                final Object[] rawSelection,
                final List<MirrorRelationDefinition> relations,
                final String[] relationIds,
                final byte[] flags) {
            this.cachedRawSelection = rawSelection;
            this.cachedSelectionRelationsRef = relations;
            this.cachedSelectionRelationIds = relationIds;
            this.cachedSelectionFlags = flags;
        }

        void invalidateSelectionCache() {
            this.cachedRawSelection = null;
            this.cachedSelectionRelationsRef = null;
            this.cachedSelectionRelationIds = null;
            this.cachedSelectionFlags = null;
        }
    }
}
