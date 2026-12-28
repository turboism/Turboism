package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.mesh.MeshMirrorGeometry;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceBridge;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredResult;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.mirror.MirrorSyncResult;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.cubism.model.PartId;
import java.lang.invoke.MethodHandle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Executes native Cubism Mirror Relation reads, topology checks, mirrored duplication, parameter
 * mapping, and full or single-form synchronization inside unified host undo envelopes.
 */
final class NativeMirrorOperations {

    private static final float KEY_MATCH_EPSILON = MirrorGridIndex.KEY_MATCH_EPSILON;
    private static final int APPEND_INDEX = -1;
    private static final String UNDO_DUPLICATE_LABEL = "Mirror Duplicate";
    private static final String UNDO_SYNC_LABEL = "Mirror Sync";
    private static final String SELECTION_SOURCE_TOKEN = "turboism.mirror-relation";

    private final CubismMirrorHostHandles handles;
    private final Supplier<EditorAuthoringWriter> authoringWriter;
    private volatile Runnable suppressionEnter = () -> {};
    private volatile Runnable suppressionExit = () -> {};

    NativeMirrorOperations(final CubismMirrorHostHandles handles) {
        this(handles, () -> null);
    }

    NativeMirrorOperations(
            final CubismMirrorHostHandles handles, final Supplier<EditorAuthoringWriter> authoringWriter) {
        this.handles = Objects.requireNonNull(handles, "handles");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
    }

    void bindSuppressionHooks(final Runnable enter, final Runnable exit) {
        this.suppressionEnter = Objects.requireNonNull(enter, "enter");
        this.suppressionExit = Objects.requireNonNull(exit, "exit");
    }

    CubismMirrorHostHandles handles() {
        return handles;
    }

    /** Resolves a live target descriptor by GUID or ID, returning null when absent or mismatched. */
    MirrorRelationTarget resolveTarget(
            final String modelGuid, final MirrorObjectKind expectedKind, final String objectIdOrGuid) {
        final Object doc = handles.findModelDocument(modelGuid);
        if (doc == null) {
            return null;
        }
        try {
            final Object modelSource = handles.docGetModelSource.invokeExact(doc);
            final Object obj = handles.findObjectByIdOrGuid(modelSource, objectIdOrGuid);
            if (obj == null) {
                return null;
            }
            final MirrorRelationTarget target = toTarget(obj);
            if (target == null || (expectedKind != null && target.kind() != expectedKind)) {
                return null;
            }
            return target;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to resolve mirror target.", failure);
        }
    }

    /** Lists all parameters declared on the open model. */
    List<MirrorBoundParameterInfo> listModelParameters(final String modelGuid) {
        final Object doc = handles.findModelDocument(modelGuid);
        if (doc == null) {
            return List.of();
        }
        try {
            final Object modelSource = handles.docGetModelSource.invokeExact(doc);
            return readAllParameters(modelSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to list model parameters.", failure);
        }
    }

    /** Inspects all normal and BlendShape parameters bound to one target object. */
    List<MirrorBoundParameterInfo> inspectBoundParameters(final String modelGuid, final String objectGuid) {
        final Object doc = handles.findModelDocument(modelGuid);
        if (doc == null) {
            return List.of();
        }
        try {
            final Object modelSource = handles.docGetModelSource.invokeExact(doc);
            final Object obj = handles.findObjectByGuid(modelSource, objectGuid);
            if (obj == null) {
                return List.of();
            }
            return readBoundParameters(modelSource, obj);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to inspect bound parameters.", failure);
        }
    }

    /** Validates strict 1:1 point-line topology compatibility between two live objects. */
    TopologyCheckResult validateTopology(
            final String modelGuid,
            final MirrorRelationTarget leftTarget,
            final MirrorRelationTarget rightTarget,
            final MirrorAxisSpec axis) {
        if (leftTarget.objectGuid().equals(rightTarget.objectGuid())) {
            return TopologyCheckResult.incompatible(
                    "Cannot link an object to itself.",
                    "Select two distinct Cubism objects to establish a Mirror Relation.",
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0);
        }
        if (leftTarget.kind() != rightTarget.kind()) {
            return TopologyCheckResult.incompatible(
                    "Object types do not match.",
                    "Mirror Relations require two ArtMeshes, two Warp Deformers, or two Rotation Deformers.",
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0);
        }
        final Object doc = handles.findModelDocument(modelGuid);
        if (doc == null) {
            return TopologyCheckResult.incompatible(
                    "Model document is not open.", "Open the model before checking topology.", 0, 0, 0, 0, 0, 0, 0, 0);
        }
        try {
            final Object modelSource = handles.docGetModelSource.invokeExact(doc);
            final Object left = handles.findObjectByGuid(modelSource, leftTarget.objectGuid());
            final Object right = handles.findObjectByGuid(modelSource, rightTarget.objectGuid());
            if (left == null || right == null) {
                return TopologyCheckResult.incompatible(
                        "One or both target objects no longer exist.",
                        "Verify both objects are still present in the active model.",
                        0,
                        0,
                        0,
                        0,
                        0,
                        0,
                        0,
                        0);
            }
            return validateTopologyObjects(modelSource, left, right, axis);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to validate topology.", failure);
        }
    }

    TopologyCheckResult validateTopologyObjects(
            final Object modelSource, final Object left, final Object right, final MirrorAxisSpec axis) {
        try {
            final MirrorObjectKind leftKind = kindOf(left);
            final MirrorObjectKind rightKind = kindOf(right);
            if (leftKind == null || rightKind == null || leftKind != rightKind) {
                return TopologyCheckResult.incompatible(
                        "Object types do not match.",
                        "Mirror Relations require two ArtMeshes, two Warp Deformers, or two Rotation Deformers.",
                        0,
                        0,
                        0,
                        0,
                        0,
                        0,
                        0,
                        0);
            }
            final float[] canvasCenter = handles.canvasCenter(modelSource);
            return switch (leftKind) {
                case ART_MESH -> {
                    final float[] leftCanvas = canvasBasePositions(modelSource, left);
                    final float[] rightCanvas = canvasBasePositions(modelSource, right);
                    final int[] leftIdx = (int[]) handles.artMeshGetIndices.invokeExact(left);
                    final int[] rightIdx = (int[]) handles.artMeshGetIndices.invokeExact(right);
                    yield MirrorTopologyValidator.validateArtMesh(
                            leftCanvas, leftIdx, rightCanvas, rightIdx, axis, canvasCenter[0], canvasCenter[1]);
                }
                case WARP_DEFORMER -> {
                    final int leftRow = (int) handles.warpGetRow.invokeExact(left);
                    final int leftCol = (int) handles.warpGetCol.invokeExact(left);
                    final boolean leftQuad = (boolean) handles.warpIsQuadTransform.invokeExact(left);
                    final float[] leftCanvas = canvasBasePositions(modelSource, left);
                    final int rightRow = (int) handles.warpGetRow.invokeExact(right);
                    final int rightCol = (int) handles.warpGetCol.invokeExact(right);
                    final boolean rightQuad = (boolean) handles.warpIsQuadTransform.invokeExact(right);
                    final float[] rightCanvas = canvasBasePositions(modelSource, right);
                    yield MirrorTopologyValidator.validateWarpDeformer(
                            leftRow,
                            leftCol,
                            leftQuad,
                            leftCanvas.length / 2,
                            leftCanvas,
                            rightRow,
                            rightCol,
                            rightQuad,
                            rightCanvas.length / 2,
                            rightCanvas,
                            axis,
                            canvasCenter[0],
                            canvasCenter[1]);
                }
                case ROTATION_DEFORMER -> MirrorTopologyValidator.validateRotationDeformer(true, true);
            };
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to validate live object topology.", failure);
        }
    }

    /** Entry 1: duplicates source A into mirrored object B with full native fidelity in one undo step. */
    DuplicateMirroredResult duplicateMirrored(final DuplicateMirroredRequest request) {
        final Object doc = handles.findModelDocument(request.modelGuid());
        if (doc == null) {
            return DuplicateMirroredResult.failed("Modeling document is not open.");
        }
        try {
            suppressionEnter.run();
            final Object modelSource = handles.docGetModelSource.invokeExact(doc);
            final Object sourceA = handles.findObjectByGuid(modelSource, request.sourceGuid());
            if (sourceA == null) {
                return DuplicateMirroredResult.failed("Source object not found.");
            }
            final MirrorObjectKind kind = kindOf(sourceA);
            if (kind == null || kind != request.kind()) {
                return DuplicateMirroredResult.failed("Unsupported or mismatched source object kind.");
            }
            final EditorAuthoringWriter writer = authoringWriter.get();
            if (writer != null) {
                final AtomicReference<DuplicateMirroredResult> outcome = new AtomicReference<>();
                writer.apply(EditorAuthoringWrite.of("turboism.cubism.mirror.duplicate-mirrored", UNDO_DUPLICATE_LABEL)
                        .subject(request.modelGuid() + ":mirror-duplicate:" + request.sourceGuid())
                        .refusalLabel("ObjectMirrorRelationService.duplicateMirrored")
                        .admit((groupUndo, label) -> {
                            try {
                                outcome.set(executeDuplicateMirrored(request, modelSource, sourceA, kind, groupUndo));
                            } catch (final Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                throw CubismMirrorHostHandles.rethrow("Failed to create mirrored duplicate.", failure);
                            }
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> {
                            final DuplicateMirroredResult result = outcome.get();
                            return result != null
                                    && result.succeeded()
                                    && !result.createdGuid().isEmpty()
                                    && handles.findObjectByGuid(modelSource, result.createdGuid()) != null;
                        })
                        .refresh(EnumSet.of(
                                EditorRefreshRequirement.MODEL_INSTANCES,
                                EditorRefreshRequirement.PART_PALETTE,
                                EditorRefreshRequirement.DEFORMER_PALETTE,
                                EditorRefreshRequirement.PARAMETER_PALETTE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY))
                        .build());
                return outcome.get();
            }
            final Object editMode = handles.docGetCurrentEditMode.invokeExact(doc);
            final boolean openedEdit = editMode != null && !(boolean) handles.editModeIsEditing.invokeExact(editMode);
            final Object groupUndo = openedEdit
                    ? handles.editModeBeginEdit.invokeExact(editMode, UNDO_DUPLICATE_LABEL)
                    : (editMode != null ? handles.editModeGetCurrentUndo.invokeExact(editMode) : null);

            boolean committed = false;
            try {
                final List<String> createdParams = new ArrayList<>();
                final DuplicateMirroredResult result =
                        executeDuplicateMirrored(request, modelSource, sourceA, kind, groupUndo, createdParams);
                handles.modelSourceUpdateModelInstances.invokeExact(modelSource);
                if (openedEdit) {
                    endEdit(editMode, false);
                }
                committed = true;
                handles.refreshEditorUi(true, true, !createdParams.isEmpty());
                return result;
            } finally {
                if (openedEdit && !committed) {
                    try {
                        if (groupUndo != null && (int) handles.groupUndoGetEditCount.invokeExact(groupUndo) > 0) {
                            handles.groupUndoUndo.invokeExact(groupUndo);
                        }
                        endEdit(editMode, true);
                    } catch (final Throwable ignored) {
                        FatalErrors.rethrowIfFatal(ignored);
                        // Best-effort rollback of abandoned edit group.
                    }
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to create mirrored duplicate.", failure);
        } finally {
            suppressionExit.run();
        }
    }

    private DuplicateMirroredResult executeDuplicateMirrored(
            final DuplicateMirroredRequest request,
            final Object modelSource,
            final Object sourceA,
            final MirrorObjectKind kind,
            final Object groupUndo)
            throws Throwable {
        return executeDuplicateMirrored(request, modelSource, sourceA, kind, groupUndo, new ArrayList<>());
    }

    private DuplicateMirroredResult executeDuplicateMirrored(
            final DuplicateMirroredRequest request,
            final Object modelSource,
            final Object sourceA,
            final MirrorObjectKind kind,
            final Object groupUndo,
            final List<String> createdParams)
            throws Throwable {
        final List<MirrorParameterRule> resolvedRules =
                materializeCounterpartParameters(modelSource, request.parameterRules(), groupUndo, createdParams);

        final Object copyB = handles.deepDuplicate(sourceA);
        assignUniqueIdAndName(modelSource, copyB, kind, request.mirroredName());

        final Object targetPart = resolveTargetPart(modelSource, sourceA, request.targetPartId());
        if (targetPart != null) {
            // PartHandler.addPartChild registers and undoes both Part membership and CModelSource ownership.
            final Object partHandler = handles.partGetHandler.invokeExact(targetPart);
            final Object addPartUndo = handles.partHandlerAddChild.invokeExact(partHandler, copyB, APPEND_INDEX);
            appendUndo(groupUndo, addPartUndo);
        } else {
            final Object modelHandler = handles.modelSourceGetHandler.invokeExact(modelSource);
            final Object addObjUndo =
                    handles.modelHandlerAddControllable.invokeExact(modelHandler, copyB, APPEND_INDEX);
            appendUndo(groupUndo, addObjUndo);
        }

        final float[] sourceCanvasBase = canvasBasePositions(modelSource, sourceA);
        final float[] canvasCenter = handles.canvasCenter(modelSource);
        final MeshMirrorGeometry.Line axisLine = MirrorGeometryMath.resolveAxisLine(
                request.axis(), canvasCenter[0], canvasCenter[1], sourceCanvasBase, null);

        mirrorSourceBaseGeometry(sourceA, copyB, kind, axisLine, request);
        remapClonedBindings(modelSource, copyB, resolvedRules);

        final TopologyCheckResult topology = buildDuplicateTopology(sourceA, kind, request.axis());
        final MirrorRelationTarget targetA = toTarget(sourceA);
        final MirrorRelationTarget targetB = toTarget(copyB);
        final MirrorRelationDefinition tempDefinition = new MirrorRelationDefinition(
                "dup-init",
                request.modelGuid(),
                request.mirroredName(),
                kind,
                targetA.objectGuid(),
                targetB.objectGuid(),
                targetA.objectId(),
                targetB.objectId(),
                request.targetPartId(),
                request.axis(),
                topology.vertexMapAtoB(),
                resolvedRules,
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                false,
                request.channels(),
                true);

        final RelationBasis dupBasis = buildDuplicateBasis(
                modelSource,
                sourceA,
                copyB,
                kind,
                axisLine,
                sourceCanvasBase,
                request.axis().mirrorPosition());
        reconcileGridAndForms(
                modelSource,
                tempDefinition,
                sourceA,
                copyB,
                MirrorDirection.LEFT_TO_RIGHT,
                dupBasis,
                groupUndo,
                new ArrayList<>());

        ModelInstanceCoalesceBridge.invalidateCurrentThread();
        return new DuplicateMirroredResult(
                true,
                "Created mirrored partner " + targetB.displayName() + ".",
                targetB.objectGuid(),
                targetB.objectId(),
                targetB.displayName(),
                resolvedRules,
                topology.vertexMapAtoB());
    }

    /** Executes a full one-shot synchronization from one side to the other inside one undo step. */
    MirrorSyncResult syncNow(final MirrorRelationDefinition definition, final MirrorDirection direction) {
        final Object doc = handles.findModelDocument(definition.modelGuid());
        if (doc == null) {
            return MirrorSyncResult.failed("Modeling document is not open.");
        }
        try {
            suppressionEnter.run();
            final Object modelSource = handles.docGetModelSource.invokeExact(doc);
            final Object objA = handles.findObjectByGuid(modelSource, definition.leftGuid());
            final Object objB = handles.findObjectByGuid(modelSource, definition.rightGuid());
            if (objA == null || objB == null) {
                return MirrorSyncResult.failed("One or both linked objects are missing.");
            }
            final Object srcObj = direction == MirrorDirection.LEFT_TO_RIGHT ? objA : objB;
            final Object dstObj = direction == MirrorDirection.LEFT_TO_RIGHT ? objB : objA;

            final EditorAuthoringWriter writer = authoringWriter.get();
            if (writer != null) {
                final AtomicReference<MirrorSyncResult> outcome = new AtomicReference<>();
                writer.apply(EditorAuthoringWrite.of("turboism.cubism.mirror.sync-now", UNDO_SYNC_LABEL)
                        .subject(definition.modelGuid() + ":mirror-sync:" + definition.relationId())
                        .refusalLabel("ObjectMirrorRelationService.syncNow")
                        .admit((groupUndo, label) -> {
                            try {
                                outcome.set(executeSyncNow(
                                                modelSource,
                                                definition,
                                                objA,
                                                objB,
                                                srcObj,
                                                dstObj,
                                                direction,
                                                groupUndo)
                                        .result());
                            } catch (final Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                throw CubismMirrorHostHandles.rethrow("Failed to execute full mirror sync.", failure);
                            }
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> verifySyncNowApplied(outcome.get(), modelSource, definition, direction))
                        .refresh(EnumSet.of(
                                EditorRefreshRequirement.MODEL_INSTANCES,
                                EditorRefreshRequirement.PARAMETER_PALETTE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY))
                        .build());
                return outcome.get();
            }

            final Object editMode = handles.docGetCurrentEditMode.invokeExact(doc);
            final boolean openedEdit = editMode != null && !(boolean) handles.editModeIsEditing.invokeExact(editMode);
            final Object groupUndo = openedEdit
                    ? handles.editModeBeginEdit.invokeExact(editMode, UNDO_SYNC_LABEL)
                    : (editMode != null ? handles.editModeGetCurrentUndo.invokeExact(editMode) : null);

            boolean committed = false;
            try {
                final SyncOutcome syncOutcome =
                        executeSyncNow(modelSource, definition, objA, objB, srcObj, dstObj, direction, groupUndo);
                handles.modelSourceUpdateModelInstances.invokeExact(modelSource);
                if (openedEdit) {
                    endEdit(editMode, false);
                }
                committed = true;
                handles.refreshEditorUi(false, false, syncOutcome.parametersCreated() > 0);
                return syncOutcome.result();
            } finally {
                if (openedEdit && !committed) {
                    try {
                        if (groupUndo != null && (int) handles.groupUndoGetEditCount.invokeExact(groupUndo) > 0) {
                            handles.groupUndoUndo.invokeExact(groupUndo);
                        }
                        endEdit(editMode, true);
                    } catch (final Throwable ignored) {
                        FatalErrors.rethrowIfFatal(ignored);
                        // Best-effort rollback of abandoned sync group.
                    }
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to execute full mirror sync.", failure);
        } finally {
            suppressionExit.run();
        }
    }

    private boolean verifySyncNowApplied(
            final MirrorSyncResult result,
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final MirrorDirection direction) {
        if (result == null || !result.succeeded()) {
            return false;
        }
        final String dstGuid =
                direction == MirrorDirection.LEFT_TO_RIGHT ? definition.rightGuid() : definition.leftGuid();
        try {
            return handles.findObjectByGuid(modelSource, dstGuid) != null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private record SyncOutcome(MirrorSyncResult result, int parametersCreated) {}

    private SyncOutcome executeSyncNow(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object objA,
            final Object objB,
            final Object srcObj,
            final Object dstObj,
            final MirrorDirection direction,
            final Object groupUndo)
            throws Throwable {
        admitAllEditUndo(dstObj, groupUndo);
        final RelationBasis basis = resolveRelationBasis(modelSource, definition, objA, objB);
        final List<MirrorParameterRule> addedRules = new ArrayList<>();
        final SyncCounts counts =
                reconcileGridAndForms(modelSource, definition, srcObj, dstObj, direction, basis, groupUndo, addedRules);
        ModelInstanceCoalesceBridge.invalidateCurrentThread();
        final List<MirrorParameterRule> mergedRules = mergeRules(definition.parameterRules(), addedRules);
        return new SyncOutcome(
                new MirrorSyncResult(
                        true, "Synchronized " + counts.formsUpdated + " keyforms.", counts.formsUpdated, mergedRules),
                counts.parametersCreated);
    }

    /** Selects the specified object GUIDs in Cubism's active editor selection. */
    void selectTargets(final String modelGuid, final List<String> objectGuids) {
        final Object doc = handles.findModelDocument(modelGuid);
        if (doc == null) {
            return;
        }
        try {
            final Object appCtrl = handles.appCtrlInstance.invokeExact();
            final Object modelSource = handles.docGetModelSource.invokeExact(doc);
            if (appCtrl == null || modelSource == null) {
                return;
            }
            final Object updateManager = handles.appCtrlGetUpdateManager.invokeExact(appCtrl);
            if (updateManager == null) {
                return;
            }
            final List<Object> guids = new ArrayList<>();
            for (final String guidStr : objectGuids) {
                final Object obj = handles.findObjectByGuid(modelSource, guidStr);
                if (obj != null) {
                    guids.add(handles.controllableGetGuid.invokeExact(obj));
                }
            }
            handles.updateManagerSetSelection.invokeExact(
                    updateManager, (Object) SELECTION_SOURCE_TOKEN, guids, true, true);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to select mirror targets.", failure);
        }
    }

    /** Captures the live reflection axis and rest-pose canvas bases for a relation pair. */
    RelationBasis resolveRelationBasis(
            final Object modelSource, final MirrorRelationDefinition definition, final Object objA, final Object objB) {
        final float[] canvasCenter = handles.canvasCenter(modelSource);
        final float[] canvasA = canvasBasePositions(modelSource, objA);
        final float[] canvasB = canvasBasePositions(modelSource, objB);
        return relationBasis(definition, objA, objB, canvasCenter, canvasA, canvasB);
    }

    /** Each parent transform depends on its ancestors. One shared rest pose avoids repeated model updates. */
    Map<String, RelationBasis> freezeRelationBases(
            final Object modelSource, final List<MirrorRelationDefinition> relations, final Map<String, Object> objects)
            throws Throwable {
        return freezeRelationBases(modelSource, relations, objects, null);
    }

    /** Each parent transform depends on its ancestors. One shared rest pose avoids repeated model updates. */
    Map<String, RelationBasis> freezeRelationBases(
            final Object modelSource,
            final List<MirrorRelationDefinition> relations,
            final Map<String, Object> objects,
            final SessionSyncCache sessionCache)
            throws Throwable {
        final Set<String> ancestors = new HashSet<>();
        for (final MirrorRelationDefinition relation : relations) {
            final Object left = objects.get(relation.leftGuid());
            final Object right = objects.get(relation.rightGuid());
            if (left != null && right != null) {
                ancestors.addAll(collectAncestorBoundParamGuids(modelSource, left, objects));
                ancestors.addAll(collectAncestorBoundParamGuids(modelSource, right, objects));
            }
        }
        final ParameterIndex paramIndex = ancestors.isEmpty() ? null : resolveParameterIndex(modelSource, sessionCache);
        final Map<String, Float> defaults = defaultPoseForParams(modelSource, ancestors, paramIndex);
        final PoseEvaluator pose =
                preparePoseEvaluator(modelSource, null, null, defaults, Map.of(), ancestors, Set.of());
        final Map<String, RelationBasis> bases = new HashMap<>();
        final float[] center = handles.canvasCenter(modelSource);
        try {
            if (!pose.srcOverrides.isEmpty()) {
                pose.applyOverrides(pose.srcOverrides);
            }
            final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
            for (final MirrorRelationDefinition relation : relations) {
                final Object left = objects.get(relation.leftGuid());
                final Object right = objects.get(relation.rightGuid());
                if (left != null && right != null) {
                    final float[] a =
                            handles.toCanvasPoints(resolveParentTransform(model, left), localBasePositions(left));
                    final float[] b =
                            handles.toCanvasPoints(resolveParentTransform(model, right), localBasePositions(right));
                    bases.put(relation.relationId(), relationBasis(relation, left, right, center, a, b));
                }
            }
            return bases;
        } finally {
            pose.restore();
        }
    }

    private RelationBasis relationBasis(
            final MirrorRelationDefinition definition,
            final Object objA,
            final Object objB,
            final float[] canvasCenter,
            final float[] canvasA,
            final float[] canvasB) {
        final MeshMirrorGeometry.Line axisLine = MirrorGeometryMath.resolveAxisLine(
                definition.axis(), canvasCenter[0], canvasCenter[1], canvasA, canvasB);
        final float baseAngleA = readBaseRotationFormAngle(objA, definition.kind());
        final float baseAngleB = readBaseRotationFormAngle(objB, definition.kind());
        return new RelationBasis(axisLine, canvasA, canvasB, baseAngleA, baseAngleB);
    }

    private RelationBasis buildDuplicateBasis(
            final Object modelSource,
            final Object sourceA,
            final Object copyB,
            final MirrorObjectKind kind,
            final MeshMirrorGeometry.Line axisLine,
            final float[] sourceCanvasBase,
            final boolean mirrorPosition) {
        final float baseAngleA = readBaseRotationFormAngle(sourceA, kind);
        if (mirrorPosition) {
            return new RelationBasis(
                    axisLine, sourceCanvasBase, canvasBasePositions(modelSource, copyB), baseAngleA, baseAngleA);
        }
        final float[] shift = MirrorGeometryMath.reflectedCentroidShift(axisLine, sourceCanvasBase);
        final float[] shiftedBaseB = MirrorGeometryMath.translatePoints(sourceCanvasBase, shift[0], shift[1]);
        return new RelationBasis(axisLine, sourceCanvasBase, shiftedBaseB, baseAngleA, baseAngleA);
    }

    private float readBaseRotationFormAngle(final Object obj, final MirrorObjectKind kind) {
        if (kind != MirrorObjectKind.ROTATION_DEFORMER || obj == null) {
            return 0.0f;
        }
        try {
            final Object form = resolveBaseKeyform(obj);
            return form == null ? 0.0f : (float) handles.rotationFormGetAngle.invokeExact(form);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return 0.0f;
        }
    }

    /**
     * Reconciles bound parameters, grid keys, BlendShapes, and every keyform from {@code srcObj}
     * to {@code dstObj}, admitting new parameter undoables into {@code groupUndo}.
     */
    SyncCounts reconcileGridAndForms(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final MirrorDirection direction,
            final RelationBasis basis,
            final Object groupUndo,
            final List<MirrorParameterRule> autoAddedRulesOut) {
        return reconcileGridAndForms(
                modelSource, definition, srcObj, dstObj, direction, basis, groupUndo, autoAddedRulesOut, null);
    }

    /**
     * Reconciles bound parameters, grid keys, BlendShapes, and every keyform from {@code srcObj}
     * to {@code dstObj}, reusing optional session indexes and quantized grid lookups.
     */
    SyncCounts reconcileGridAndForms(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final MirrorDirection direction,
            final RelationBasis basis,
            final Object groupUndo,
            final List<MirrorParameterRule> autoAddedRulesOut,
            final SessionSyncCache sessionCache) {
        try {
            final Object srcGrid = handles.controllableGetKeyformGridSource.invokeExact(srcObj);
            final Object dstGrid = handles.controllableGetKeyformGridSource.invokeExact(dstObj);
            final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
            final Object paramSet = model == null ? null : handles.modelGetParameterSet.invokeExact(model);
            final ParameterIndex paramIndex = resolveParameterIndex(modelSource, sessionCache);
            final Map<String, Object> objectsByGuid = sessionCache == null ? null : sessionCache.objectsByGuid();

            final Map<String, DirectedParamMapping> mappingBySrcGuid = buildDirectedParamMap(
                    modelSource, definition, srcObj, direction, groupUndo, autoAddedRulesOut, paramIndex);

            int createdParams = 0;
            for (final MirrorParameterRule added : autoAddedRulesOut) {
                if (added.mode() == MirrorParameterMode.CREATE_COUNTERPART) {
                    createdParams++;
                }
            }
            if (!autoAddedRulesOut.isEmpty() && sessionCache != null) {
                sessionCache.invalidateRelation(definition.relationId());
            }

            boolean dstGridMutated = false;
            if (srcGrid != null && dstGrid != null) {
                final Set<String> expectedDstParamGuids = new HashSet<>();
                // Verified host handle returns List<Object> of grid parameter bindings.
                @SuppressWarnings("unchecked")
                final List<Object> srcBindings = (List<Object>) handles.gridGetBindings.invokeExact(srcGrid);
                if (srcBindings != null) {
                    for (final Object binding : srcBindings) {
                        final Object srcParamGuidObj = handles.bindingGetParamGuid.invokeExact(binding);
                        final String srcParamGuid = handles.uuidString(srcParamGuidObj);
                        final DirectedParamMapping mapping = mappingBySrcGuid.get(srcParamGuid);
                        if (mapping == null || mapping.ignored) {
                            continue;
                        }
                        expectedDstParamGuids.add(mapping.dstParamGuidStr);
                        // Verified host handle returns List<Float> of binding key values.
                        @SuppressWarnings("unchecked")
                        final List<Float> srcKeys = (List<Float>) handles.bindingGetKeys.invokeExact(binding);
                        final List<Float> targetKeys = mapSortedKeyList(srcKeys, mapping);
                        if (syncBindingKeys(dstGrid, mapping.dstParamGuidObj, targetKeys)) {
                            dstGridMutated = true;
                        }
                    }
                }
                // Verified host handle returns List<Object> of destination grid bindings.
                @SuppressWarnings("unchecked")
                final List<Object> dstBindings =
                        new ArrayList<>((List<Object>) handles.gridGetBindings.invokeExact(dstGrid));
                for (final Object dstBinding : dstBindings) {
                    final Object dstParamGuidObj = handles.bindingGetParamGuid.invokeExact(dstBinding);
                    final String dstParamGuidStr = handles.uuidString(dstParamGuidObj);
                    if (!expectedDstParamGuids.contains(dstParamGuidStr)
                            && isManagedDestinationParam(mappingBySrcGuid, dstParamGuidStr)
                            && paramSet != null) {
                        handles.gridRemoveAllKey.invokeExact(dstGrid, paramSet, dstParamGuidObj);
                        dstGridMutated = true;
                    }
                }
                handles.gridSetDirtyFlag.invokeExact(dstGrid, true);
            }
            if (dstGridMutated && sessionCache != null) {
                sessionCache.invalidateRelation(definition.relationId());
            }

            int updatedForms = 0;
            if (srcGrid != null && dstGrid != null) {
                final MirrorGridIndex srcGridIndex =
                        resolveGridIndex(srcObj, srcGrid, definition.relationId(), direction, true, sessionCache);
                final MirrorGridIndex dstGridIndex =
                        resolveGridIndex(dstObj, dstGrid, definition.relationId(), direction, false, sessionCache);
                if (srcGridIndex.isEmpty() && dstGridIndex.isEmpty()) {
                    final Object srcDefault = handles.controllableGetDefaultKeyForm.invokeExact(srcObj);
                    final Object dstDefault = handles.controllableGetDefaultKeyForm.invokeExact(dstObj);
                    if (srcDefault != null && dstDefault != null) {
                        mirrorSingleForm(
                                modelSource,
                                definition,
                                srcObj,
                                dstObj,
                                srcDefault,
                                dstDefault,
                                direction,
                                basis,
                                Map.of(),
                                Map.of(),
                                objectsByGuid);
                        updatedForms++;
                    }
                } else {
                    for (final MirrorGridIndex.GridFormEntry srcEntry : srcGridIndex.entries()) {
                        final Map<String, Float> mappedCoords = mapGridCoordinates(srcEntry.coords(), mappingBySrcGuid);
                        final Object dstForm = dstGridIndex.findMatchingForm(mappedCoords);
                        if (dstForm != null) {
                            mirrorSingleForm(
                                    modelSource,
                                    definition,
                                    srcObj,
                                    dstObj,
                                    srcEntry.form(),
                                    dstForm,
                                    direction,
                                    basis,
                                    srcEntry.coords(),
                                    mappedCoords,
                                    objectsByGuid);
                            updatedForms++;
                        }
                    }
                }
            }

            if (definition.channels().blendShapes()) {
                updatedForms += reconcileMorphTargets(
                        modelSource, definition, srcObj, dstObj, direction, basis, mappingBySrcGuid, objectsByGuid);
            }

            return new SyncCounts(updatedForms, createdParams);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to reconcile mirrored keyforms.", failure);
        }
    }

    /**
     * Mirrors a single edited keyform (grid form or BlendShape form) from {@code srcObj} onto its
     * counterpart form on {@code dstObj} for ~60 FPS interactive drags.
     */
    boolean syncEditedFormFast(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final MirrorDirection direction,
            final RelationBasis basis) {
        return syncEditedFormFast(modelSource, definition, srcObj, dstObj, srcForm, direction, basis, null);
    }

    /**
     * Mirrors a single edited keyform (grid form or BlendShape form) from {@code srcObj} onto its
     * counterpart form on {@code dstObj} using optional session parameter and quantized grid caches.
     */
    boolean syncEditedFormFast(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final MirrorDirection direction,
            final RelationBasis basis,
            final SessionSyncCache sessionCache) {
        return syncEditedFormFastReturningTarget(
                        modelSource, definition, srcObj, dstObj, srcForm, direction, basis, sessionCache)
                != null;
    }

    /**
     * Mirrors a single edited keyform (grid form or BlendShape form) from {@code srcObj} onto its
     * counterpart form on {@code dstObj} and returns the mutated destination {@code ACForm}, or
     * {@code null} when no counterpart form could be resolved.
     */
    Object syncEditedFormFastReturningTarget(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final MirrorDirection direction,
            final RelationBasis basis,
            final SessionSyncCache sessionCache) {
        try {
            final Map<String, DirectedParamMapping> mapping =
                    resolveFastDirectedParamMap(modelSource, definition, srcObj, direction, sessionCache);
            final Map<String, Object> objectsByGuid = sessionCache == null ? null : sessionCache.objectsByGuid();
            final String srcFormGuid = handles.uuidString(handles.formGetGuid.invokeExact(srcForm));

            if (definition.channels().blendShapes()) {
                final Object srcMorphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(srcObj);
                final Object dstMorphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(dstObj);
                if (srcMorphSet != null && dstMorphSet != null) {
                    // Verified host handle returns List<Object> of morph targets.
                    @SuppressWarnings("unchecked")
                    final List<Object> srcTargets = (List<Object>) handles.morphSetGetTargets.invokeExact(srcMorphSet);
                    if (srcTargets != null) {
                        for (final Object target : srcTargets) {
                            final Object form = handles.morphTargetGetKeyform.invokeExact(target);
                            if (form != null
                                    && srcFormGuid.equals(handles.uuidString(handles.formGetGuid.invokeExact(form)))) {
                                final String srcParamGuid =
                                        handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target));
                                final Float srcKey = (Float) handles.morphTargetGetKeyValue.invokeExact(target);
                                final DirectedParamMapping pm = mapping.get(srcParamGuid);
                                if (pm == null || pm.ignored || srcKey == null) {
                                    return null;
                                }
                                final float dstKey = mapKey(srcKey, pm);
                                final Object dstForm = handles.morphSetFindKeyform.invokeExact(
                                        dstMorphSet, pm.dstParamGuidObj, dstKey);
                                if (dstForm != null) {
                                    mirrorSingleForm(
                                            modelSource,
                                            definition,
                                            srcObj,
                                            dstObj,
                                            srcForm,
                                            dstForm,
                                            direction,
                                            basis,
                                            Map.of(srcParamGuid, srcKey),
                                            Map.of(pm.dstParamGuidStr, dstKey),
                                            objectsByGuid);
                                    return dstForm;
                                }
                                return null;
                            }
                        }
                    }
                }
            }

            final Object srcGrid = handles.controllableGetKeyformGridSource.invokeExact(srcObj);
            final Object dstGrid = handles.controllableGetKeyformGridSource.invokeExact(dstObj);
            MirrorGridIndex srcGridIndex = null;
            MirrorGridIndex dstGridIndex = null;
            if (srcGrid != null && dstGrid != null) {
                srcGridIndex =
                        resolveGridIndex(srcObj, srcGrid, definition.relationId(), direction, true, sessionCache);
                dstGridIndex =
                        resolveGridIndex(dstObj, dstGrid, definition.relationId(), direction, false, sessionCache);
                final MirrorGridIndex.GridFormEntry entry = srcGridIndex.findByFormGuid(srcFormGuid);
                if (entry != null) {
                    final Map<String, Float> mapped = mapGridCoordinates(entry.coords(), mapping);
                    final Object dstForm = dstGridIndex.findMatchingForm(mapped);
                    if (dstForm != null) {
                        mirrorSingleForm(
                                modelSource,
                                definition,
                                srcObj,
                                dstObj,
                                srcForm,
                                dstForm,
                                direction,
                                basis,
                                entry.coords(),
                                mapped,
                                objectsByGuid);
                        return dstForm;
                    }
                    return null;
                }
            }

            final Object srcDefault = resolveBaseKeyform(srcObj, srcGridIndex);
            final Object dstDefault = resolveBaseKeyform(dstObj, dstGridIndex);
            if (srcDefault != null
                    && dstDefault != null
                    && srcFormGuid.equals(handles.uuidString(handles.formGetGuid.invokeExact(srcDefault)))) {
                mirrorSingleForm(
                        modelSource,
                        definition,
                        srcObj,
                        dstObj,
                        srcForm,
                        dstDefault,
                        direction,
                        basis,
                        Map.of(),
                        Map.of(),
                        objectsByGuid);
                return dstDefault;
            }
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed fast form mirror sync.", failure);
        }
    }

    /**
     * Mirrors or translates geometry, opacity, and draw order from {@code srcForm} onto {@code dstForm},
     * evaluating parent deformer transforms at {@code srcPose} and {@code dstPose} when ancestor
     * deformers share parameters with the mirrored objects.
     */
    void mirrorSingleForm(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final Object dstForm,
            final MirrorDirection direction,
            final RelationBasis basis,
            final Map<String, Float> srcPose,
            final Map<String, Float> dstPose) {
        mirrorSingleForm(
                modelSource, definition, srcObj, dstObj, srcForm, dstForm, direction, basis, srcPose, dstPose, null);
    }

    private void mirrorSingleForm(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final Object dstForm,
            final MirrorDirection direction,
            final RelationBasis basis,
            final Map<String, Float> srcPose,
            final Map<String, Float> dstPose,
            final Map<String, Object> objectsByGuid) {
        try {
            final MirrorSyncChannels channels = definition.channels();
            final boolean mirrorPosition = definition.axis().mirrorPosition();
            final float[] srcBaseCanvas =
                    direction == MirrorDirection.LEFT_TO_RIGHT ? basis.baseCanvasA() : basis.baseCanvasB();
            final float[] dstBaseCanvas =
                    direction == MirrorDirection.LEFT_TO_RIGHT ? basis.baseCanvasB() : basis.baseCanvasA();

            final PoseEvaluator poseEval =
                    preparePoseEvaluator(modelSource, srcObj, dstObj, srcPose, dstPose, objectsByGuid);
            try {
                switch (definition.kind()) {
                    case ART_MESH -> {
                        if (channels.geometry()) {
                            final float[] srcLocal = (float[]) handles.artMeshFormGetPositions.invokeExact(srcForm);
                            final float[] dstExisting = (float[]) handles.artMeshFormGetPositions.invokeExact(dstForm);
                            if (srcLocal != null && dstExisting != null && srcLocal.length == dstExisting.length) {
                                final int vertexCount = srcLocal.length / 2;
                                final int[] map = resolveVertexMap(definition, direction, vertexCount);
                                final float[] srcCanvas = poseEval.toSrcCanvas(srcLocal);
                                final float[] dstCanvas = mirrorPosition
                                        ? MirrorGeometryMath.reflectMappedPositions(basis.axisLine(), srcCanvas, map)
                                        : MirrorGeometryMath.translateMappedPositions(
                                                srcCanvas, srcBaseCanvas, dstBaseCanvas, map);
                                final float[] dstLocal = poseEval.toDstLocal(dstCanvas);
                                handles.artMeshFormSetPositions.invokeExact(dstForm, dstLocal);
                            }
                        }
                        if (channels.opacity()) {
                            final float opacity = (float) handles.drawableFormGetOpacity.invokeExact(srcForm);
                            handles.drawableFormSetOpacity.invokeExact(dstForm, opacity);
                        }
                        if (channels.drawOrder()) {
                            final int drawOrder = (int) handles.drawableFormGetDrawOrder.invokeExact(srcForm);
                            handles.drawableFormSetDrawOrder.invokeExact(dstForm, drawOrder);
                        }
                        handles.formSetUpdated.invokeExact(dstForm);
                    }
                    case WARP_DEFORMER -> {
                        if (channels.geometry()) {
                            final int rows = (int) handles.warpGetRow.invokeExact(srcObj);
                            final int cols = (int) handles.warpGetCol.invokeExact(srcObj);
                            final float[] srcLocal = (float[]) handles.warpFormGetPositions.invokeExact(srcForm);
                            final float[] dstExisting = (float[]) handles.warpFormGetPositions.invokeExact(dstForm);
                            if (srcLocal != null && dstExisting != null && srcLocal.length == dstExisting.length) {
                                final int pointCount = srcLocal.length / 2;
                                final int[] map = resolveWarpVertexMap(definition, direction, rows, cols, pointCount);
                                final float[] srcCanvas = poseEval.toSrcCanvas(srcLocal);
                                final float[] dstCanvas = mirrorPosition
                                        ? MirrorGeometryMath.reflectMappedPositions(basis.axisLine(), srcCanvas, map)
                                        : MirrorGeometryMath.translateMappedPositions(
                                                srcCanvas, srcBaseCanvas, dstBaseCanvas, map);
                                final float[] dstLocal = poseEval.toDstLocal(dstCanvas);
                                handles.warpFormSetPositions.invokeExact(dstForm, dstLocal);
                            }
                        }
                        if (channels.opacity()) {
                            final float opacity = (float) handles.deformerFormGetOpacity.invokeExact(srcForm);
                            handles.deformerFormSetOpacity.invokeExact(dstForm, opacity);
                        }
                        handles.formSetUpdated.invokeExact(dstForm);
                        handles.deformerSetUpdatedFlag.invokeExact(dstObj);
                        handles.controllableSetChildrensDirtyFlags.invokeExact(dstObj);
                    }
                    case ROTATION_DEFORMER -> {
                        if (channels.geometry()) {
                            final float ox = (float) handles.rotationFormGetOriginX.invokeExact(srcForm);
                            final float oy = (float) handles.rotationFormGetOriginY.invokeExact(srcForm);
                            final float angle = (float) handles.rotationFormGetAngle.invokeExact(srcForm);
                            final float scale = (float) handles.rotationFormGetScale.invokeExact(srcForm);
                            final boolean rx = (boolean) handles.rotationFormIsReflectX.invokeExact(srcForm);
                            final boolean ry = (boolean) handles.rotationFormIsReflectY.invokeExact(srcForm);
                            final float srcBase = (float) handles.rotationGetBaseAngle.invokeExact(srcObj);
                            final float dstBase = (float) handles.rotationGetBaseAngle.invokeExact(dstObj);

                            final float[] originCanvas = poseEval.toSrcCanvas(new float[] {ox, oy});
                            final MirrorGeometryMath.MirroredRotation synced;
                            if (mirrorPosition) {
                                synced = MirrorGeometryMath.reflectRotation(
                                        basis.axisLine(),
                                        originCanvas[0],
                                        originCanvas[1],
                                        angle,
                                        srcBase,
                                        dstBase,
                                        scale,
                                        rx,
                                        ry);
                            } else {
                                final float srcBaseOX = srcBaseCanvas.length >= 2 ? srcBaseCanvas[0] : originCanvas[0];
                                final float srcBaseOY = srcBaseCanvas.length >= 2 ? srcBaseCanvas[1] : originCanvas[1];
                                final float dstBaseOX = dstBaseCanvas.length >= 2 ? dstBaseCanvas[0] : originCanvas[0];
                                final float dstBaseOY = dstBaseCanvas.length >= 2 ? dstBaseCanvas[1] : originCanvas[1];
                                final float srcFormBaseAngle = direction == MirrorDirection.LEFT_TO_RIGHT
                                        ? basis.baseAngleA()
                                        : basis.baseAngleB();
                                final float dstFormBaseAngle = direction == MirrorDirection.LEFT_TO_RIGHT
                                        ? basis.baseAngleB()
                                        : basis.baseAngleA();
                                synced = MirrorGeometryMath.translateRotation(
                                        originCanvas[0],
                                        originCanvas[1],
                                        srcBaseOX,
                                        srcBaseOY,
                                        dstBaseOX,
                                        dstBaseOY,
                                        angle,
                                        srcFormBaseAngle,
                                        dstFormBaseAngle,
                                        scale,
                                        rx,
                                        ry);
                            }
                            final float[] dstOriginLocal =
                                    poseEval.toDstLocal(new float[] {synced.originX(), synced.originY()});
                            handles.rotationFormSetOriginX.invokeExact(dstForm, dstOriginLocal[0]);
                            handles.rotationFormSetOriginY.invokeExact(dstForm, dstOriginLocal[1]);
                            handles.rotationFormSetAngle.invokeExact(dstForm, synced.angle());
                            handles.rotationFormSetScale.invokeExact(dstForm, synced.scale());
                            handles.rotationFormSetReflectX.invokeExact(dstForm, synced.reflectX());
                            handles.rotationFormSetReflectY.invokeExact(dstForm, synced.reflectY());
                        }
                        if (channels.opacity()) {
                            final float opacity = (float) handles.deformerFormGetOpacity.invokeExact(srcForm);
                            handles.deformerFormSetOpacity.invokeExact(dstForm, opacity);
                        }
                        handles.formSetUpdated.invokeExact(dstForm);
                        handles.deformerSetUpdatedFlag.invokeExact(dstObj);
                        handles.controllableSetChildrensDirtyFlags.invokeExact(dstObj);
                    }
                }
            } finally {
                poseEval.restore();
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to mirror single form.", failure);
        }
    }

    /** Admits a destination keyform undo snapshot into an active native {@code GroupUndo}. */
    void admitKeyformUndo(final Object dstObj, final Object groupUndo) {
        if (dstObj == null || groupUndo == null) {
            return;
        }
        try {
            final Object handler = handles.controllableGetHandler.invokeExact(dstObj);
            if (handler != null) {
                final Object undoable = handles.handlerCreateUndoKeyform.invokeExact(handler, UNDO_SYNC_LABEL);
                appendUndo(groupUndo, undoable);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to admit destination keyform undo.", failure);
        }
    }

    /** Admits a full destination edit undo snapshot (grid + keyforms + morph targets) into {@code GroupUndo}. */
    void admitAllEditUndo(final Object dstObj, final Object groupUndo) {
        if (dstObj == null || groupUndo == null) {
            return;
        }
        try {
            final Object handler = handles.controllableGetHandler.invokeExact(dstObj);
            if (handler != null) {
                final Object undoable = handles.handlerCreateUndoAll.invokeExact(handler, UNDO_SYNC_LABEL);
                appendUndo(groupUndo, undoable);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to admit full destination undo.", failure);
        }
    }

    MirrorObjectKind kindOf(final Object controllableSource) {
        if (controllableSource == null) {
            return null;
        }
        if (handles.artMeshSourceClass.isInstance(controllableSource)) {
            return MirrorObjectKind.ART_MESH;
        }
        if (handles.warpSourceClass.isInstance(controllableSource)) {
            return MirrorObjectKind.WARP_DEFORMER;
        }
        if (handles.rotationSourceClass.isInstance(controllableSource)) {
            return MirrorObjectKind.ROTATION_DEFORMER;
        }
        return null;
    }

    MirrorRelationTarget toTarget(final Object controllableSource) throws Throwable {
        final MirrorObjectKind kind = kindOf(controllableSource);
        if (kind == null) {
            return null;
        }
        final String guid = handles.uuidString(handles.controllableGetGuid.invokeExact(controllableSource));
        final String id = handles.idString(handles.controllableGetId.invokeExact(controllableSource));
        final String localName = (String) handles.controllableGetLocalName.invokeExact(controllableSource);
        final String name = (localName == null || localName.isBlank()) ? id : localName;
        return new MirrorRelationTarget(kind, guid, id, name);
    }

    private int reconcileMorphTargets(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final MirrorDirection direction,
            final RelationBasis basis,
            final Map<String, DirectedParamMapping> mappingBySrcGuid,
            final Map<String, Object> objectsByGuid)
            throws Throwable {
        final Object srcMorphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(srcObj);
        final Object dstMorphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(dstObj);
        if (srcMorphSet == null || dstMorphSet == null) {
            return 0;
        }
        // Verified host handle returns List<Object> of source morph targets.
        @SuppressWarnings("unchecked")
        final List<Object> srcTargets = (List<Object>) handles.morphSetGetTargets.invokeExact(srcMorphSet);
        if (srcTargets == null) {
            return 0;
        }
        // Verified host handle returns List<Object> of destination morph targets.
        @SuppressWarnings("unchecked")
        final List<Object> existing = (List<Object>) handles.morphSetGetTargets.invokeExact(dstMorphSet);
        final List<Object> previous = List.copyOf(existing);
        final Set<Object> retained = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<String> incomplete = new HashSet<>();
        int updated = 0;
        for (final Object target : srcTargets) {
            final String srcParamGuid = handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target));
            final DirectedParamMapping mapping = mappingBySrcGuid.get(srcParamGuid);
            if (mapping == null || mapping.ignored) {
                continue;
            }
            final Float srcKey = (Float) handles.morphTargetGetKeyValue.invokeExact(target);
            final Object srcForm = handles.morphTargetGetKeyform.invokeExact(target);
            if (srcKey == null || srcForm == null) {
                incomplete.add(mapping.dstParamGuidStr);
                continue;
            }
            final float dstKey = mapKey(srcKey, mapping);
            final Object match = handles.morphSetFindKeyform.invokeExact(dstMorphSet, mapping.dstParamGuidObj, dstKey);
            final Object dstForm = match != null ? match : handles.duplicateForm(resolveBaseKeyform(dstObj));
            mirrorSingleForm(
                    modelSource,
                    definition,
                    srcObj,
                    dstObj,
                    srcForm,
                    dstForm,
                    direction,
                    basis,
                    Map.of(srcParamGuid, srcKey),
                    Map.of(mapping.dstParamGuidStr, dstKey),
                    objectsByGuid);
            if (match == null) {
                final Object created =
                        HostHandleBinder.newInstance(handles.morphTargetCtor, dstForm, mapping.dstParamGuidObj, dstKey);
                handles.morphTargetSetup.invokeExact(created, dstObj);
                keyforms(dstObj).add(dstForm);
                handles.morphSetAdd.invokeExact(dstMorphSet, created);
            }
            retained.add(dstForm);
            updated++;
        }
        for (final Object target : previous) {
            final String guid = handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target));
            final Object form = handles.morphTargetGetKeyform.invokeExact(target);
            if (form != null
                    && !retained.contains(form)
                    && !incomplete.contains(guid)
                    && isManagedDestinationParam(mappingBySrcGuid, guid)) {
                removeMorphTarget(dstObj, dstMorphSet, target, form);
                updated++;
            }
        }
        return updated;
    }

    /** Keeps the editable mesh in image coordinates so texture updates retain the original sampling points. */
    private void mirrorSourceBaseGeometry(
            final Object sourceA,
            final Object copyB,
            final MirrorObjectKind kind,
            final MeshMirrorGeometry.Line axisLine,
            final DuplicateMirroredRequest request)
            throws Throwable {
        if (!request.axis().mirrorPosition()) {
            return;
        }
        if (kind == MirrorObjectKind.ART_MESH && request.channels().geometry()) {
            final int[] indices = (int[]) handles.artMeshGetIndices.invokeExact(sourceA);
            if (indices != null) {
                handles.artMeshSetIndices.invokeExact(copyB, flipTriangleWinding(indices));
            }
        } else if (kind == MirrorObjectKind.ROTATION_DEFORMER) {
            final float baseAngle = (float) handles.rotationGetBaseAngle.invokeExact(sourceA);
            final float reflectedBase = MirrorGeometryMath.reflectBaseAngle(axisLine, baseAngle);
            handles.rotationSetBaseAngle.invokeExact(copyB, reflectedBase);
        }
    }

    /** Reverses triangle winding so mirrored ArtMeshes retain front-facing orientation under culling. */
    private static int[] flipTriangleWinding(final int[] indices) {
        final int[] flipped = indices.clone();
        for (int i = 0; i + 2 < flipped.length; i += 3) {
            final int tmp = flipped[i + 1];
            flipped[i + 1] = flipped[i + 2];
            flipped[i + 2] = tmp;
        }
        return flipped;
    }

    /** Remaps or strips cloned parameter bindings on a freshly duplicated object before form mirroring. */
    private void remapClonedBindings(
            final Object modelSource, final Object copyB, final List<MirrorParameterRule> rules) throws Throwable {
        final Object grid = handles.controllableGetKeyformGridSource.invokeExact(copyB);
        final Object morphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(copyB);
        final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
        final Object paramSet = model == null ? null : handles.modelGetParameterSet.invokeExact(model);

        for (final MirrorParameterRule rule : rules) {
            final Object srcParam = handles.findParameterById(modelSource, rule.sourceParameterId());
            if (srcParam == null) {
                continue;
            }
            final Object srcGuidObj = handles.paramSourceGetGuid.invokeExact(srcParam);
            if (rule.mode() == MirrorParameterMode.UNMAPPED) {
                if (grid != null && paramSet != null) {
                    handles.gridRemoveAllKey.invokeExact(grid, paramSet, srcGuidObj);
                }
                removeMorphTargetsForParam(copyB, morphSet, handles.uuidString(srcGuidObj));
                continue;
            }
            final String dstId = rule.mode() == MirrorParameterMode.SAME_PARAMETER
                    ? rule.sourceParameterId()
                    : rule.targetParameterId();
            final Object dstParam = handles.findParameterById(modelSource, dstId);
            if (dstParam == null) {
                continue;
            }
            final Object dstGuidObj = handles.paramSourceGetGuid.invokeExact(dstParam);
            final boolean changedParam = !handles.uuidString(srcGuidObj).equals(handles.uuidString(dstGuidObj));
            if (changedParam) {
                if (grid != null && handles.gridFindBinding.invokeExact(grid, srcGuidObj) != null) {
                    handles.gridChangeParameter.invokeExact(grid, srcGuidObj, dstGuidObj);
                }
                if (morphSet != null) {
                    handles.morphSetReplaceParameter.invokeExact(morphSet, srcGuidObj, dstGuidObj);
                }
            }
            if (rule.invertValues() && morphSet != null) {
                invertMorphTargetsForParam(morphSet, dstGuidObj, srcParam, dstParam);
            }
        }
    }

    // Verified host handle returns List<Object> of controllable keyforms.
    @SuppressWarnings("unchecked")
    private List<Object> keyforms(final Object owner) throws Throwable {
        return (List<Object>) handles.controllableGetKeyforms.invokeExact(owner);
    }

    /** Cubism stores the form on its owner and only the form GUID on the morph target. */
    private void removeMorphTarget(final Object owner, final Object morphSet, final Object target, final Object form)
            throws Throwable {
        handles.morphSetRemove.invokeExact(morphSet, target);
        if (form != null) {
            keyforms(owner).remove(form);
        }
    }

    private void removeMorphTargetsForParam(final Object owner, final Object morphSet, final String paramGuidStr)
            throws Throwable {
        if (morphSet == null) {
            return;
        }
        // Verified host handle returns List<Object> of morph targets.
        @SuppressWarnings("unchecked")
        final List<Object> existing = new ArrayList<>((List<Object>) handles.morphSetGetTargets.invokeExact(morphSet));
        for (final Object target : existing) {
            if (paramGuidStr.equals(handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target)))) {
                removeMorphTarget(owner, morphSet, target, handles.morphTargetGetKeyform.invokeExact(target));
            }
        }
    }

    private void invertMorphTargetsForParam(
            final Object morphSet, final Object dstGuidObj, final Object srcParam, final Object dstParam)
            throws Throwable {
        final String dstGuidStr = handles.uuidString(dstGuidObj);
        final float srcMin = (float) handles.paramSourceGetMin.invokeExact(srcParam);
        final float srcMax = (float) handles.paramSourceGetMax.invokeExact(srcParam);
        final float dstMin = (float) handles.paramSourceGetMin.invokeExact(dstParam);
        final float dstMax = (float) handles.paramSourceGetMax.invokeExact(dstParam);
        // Verified host handle returns List<Object> of morph targets.
        @SuppressWarnings("unchecked")
        final List<Object> targets = (List<Object>) handles.morphSetGetTargets.invokeExact(morphSet);
        if (targets == null) {
            return;
        }
        for (final Object target : targets) {
            if (dstGuidStr.equals(handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target)))) {
                final Float current = (Float) handles.morphTargetGetKeyValue.invokeExact(target);
                if (current != null) {
                    final float mapped =
                            MirrorParameterMapper.mapKeyValue(current, srcMin, srcMax, dstMin, dstMax, true);
                    if (handles.morphTargetSetParamAndKey != null) {
                        handles.morphTargetSetParamAndKey.invokeExact(target, dstGuidObj, Float.valueOf(mapped));
                    } else if (handles.morphTargetBind5000 != null) {
                        final Object keyform = handles.morphTargetGetKeyform.invokeExact(target);
                        handles.morphTargetBind5000.invokeExact(target, dstGuidObj, Float.valueOf(mapped), keyform);
                    } else {
                        throw new IllegalStateException(
                                "Neither morphTargetSetParamAndKey nor morphTargetBind5000 is bound");
                    }
                }
            }
        }
    }

    private TopologyCheckResult buildDuplicateTopology(
            final Object sourceA, final MirrorObjectKind kind, final MirrorAxisSpec axis) throws Throwable {
        return switch (kind) {
            case ART_MESH -> {
                final float[] pos = (float[]) handles.artMeshGetPositions.invokeExact(sourceA);
                final int[] idx = (int[]) handles.artMeshGetIndices.invokeExact(sourceA);
                final int vertices = pos == null ? 0 : pos.length / 2;
                final int triangles = idx == null ? 0 : idx.length / 3;
                final List<Integer> identity = new ArrayList<>(vertices);
                for (int i = 0; i < vertices; i++) {
                    identity.add(i);
                }
                yield new TopologyCheckResult(
                        true,
                        "Mirrored ArtMesh duplicate verified (" + vertices + " vertices, " + triangles + " triangles).",
                        "",
                        vertices,
                        vertices,
                        0,
                        0,
                        triangles,
                        triangles,
                        0,
                        0,
                        List.copyOf(identity));
            }
            case WARP_DEFORMER -> {
                final int rows = (int) handles.warpGetRow.invokeExact(sourceA);
                final int cols = (int) handles.warpGetCol.invokeExact(sourceA);
                final boolean quad = (boolean) handles.warpIsQuadTransform.invokeExact(sourceA);
                final int points = (rows + 1) * (cols + 1);
                yield MirrorTopologyValidator.validateWarpDeformer(
                        rows, cols, quad, points, rows, cols, quad, points, axis);
            }
            case ROTATION_DEFORMER -> MirrorTopologyValidator.validateRotationDeformer(true, true);
        };
    }

    private List<MirrorParameterRule> materializeCounterpartParameters(
            final Object modelSource,
            final List<MirrorParameterRule> requestedRules,
            final Object groupUndo,
            final List<String> createdParamsOut)
            throws Throwable {
        final List<MirrorParameterRule> resolved = new ArrayList<>(requestedRules.size());
        boolean createdAny = false;
        for (final MirrorParameterRule rule : requestedRules) {
            if (rule.mode() != MirrorParameterMode.CREATE_COUNTERPART) {
                resolved.add(rule);
                continue;
            }
            final Object srcParam = handles.findParameterById(modelSource, rule.sourceParameterId());
            if (srcParam == null) {
                resolved.add(MirrorParameterRule.sameParameter(
                        rule.sourceParameterId(), rule.invertValues(), rule.blendShape()));
                continue;
            }
            final String desiredId = rule.targetParameterId().isBlank()
                    ? MirrorParameterMapper.suggestCounterpart(rule.sourceParameterId())
                            .orElse(rule.sourceParameterId() + "_Mirror")
                    : rule.targetParameterId();
            final Object existingTarget = handles.findParameterById(modelSource, desiredId);
            if (existingTarget != null) {
                resolved.add(MirrorParameterRule.existingCounterpart(
                        rule.sourceParameterId(), desiredId, rule.invertValues(), rule.blendShape()));
                continue;
            }
            final String uniqueId = uniqueParameterId(modelSource, desiredId);
            final String newName = rule.newParameterName().isBlank()
                    ? MirrorParameterMapper.suggestCounterpart(
                                    (String) handles.paramSourceGetName.invokeExact(srcParam))
                            .orElse(uniqueId)
                    : rule.newParameterName();
            createCounterpartParameter(modelSource, srcParam, uniqueId, newName, groupUndo);
            createdParamsOut.add(uniqueId);
            createdAny = true;
            resolved.add(new MirrorParameterRule(
                    rule.sourceParameterId(),
                    uniqueId,
                    MirrorParameterMode.EXISTING_COUNTERPART,
                    rule.invertValues(),
                    newName,
                    rule.newMinValue(),
                    rule.newDefaultValue(),
                    rule.newMaxValue(),
                    rule.blendShape()));
        }
        if (createdAny) {
            handles.modelSourceUpdateParamInstanceKeepValue.invokeExact(modelSource);
        }
        return List.copyOf(resolved);
    }

    private Object createCounterpartParameter(
            final Object modelSource,
            final Object templateParam,
            final String newId,
            final String newName,
            final Object groupUndo)
            throws Throwable {
        final Object newParam = HostHandleBinder.newInstance(handles.paramSourceCtor);
        handles.paramSourceSetId.invokeExact(newParam, HostHandleBinder.newInstance(handles.paramIdCtor, newId));
        handles.paramSourceSetGuid.invokeExact(
                newParam, HostHandleBinder.newInstance(handles.paramGuidCtor, UUID.randomUUID()));
        handles.paramSourceSetName.invokeExact(newParam, newName);
        handles.paramSourceSetMin.invokeExact(newParam, (float) handles.paramSourceGetMin.invokeExact(templateParam));
        handles.paramSourceSetMax.invokeExact(newParam, (float) handles.paramSourceGetMax.invokeExact(templateParam));
        handles.paramSourceSetDefault.invokeExact(
                newParam, (float) handles.paramSourceGetDefault.invokeExact(templateParam));
        handles.paramSourceSetRepeat.invokeExact(
                newParam, (boolean) handles.paramSourceIsRepeat.invokeExact(templateParam));
        handles.paramSourceSetParamType.invokeExact(
                newParam, handles.paramSourceGetParamType.invokeExact(templateParam));

        Object group = handles.paramSourceGetParentGroup.invokeExact(templateParam);
        if (group == null) {
            group = handles.modelSourceGetRootParameterGroup.invokeExact(modelSource);
        }
        final Object modelHandler = handles.modelSourceGetHandler.invokeExact(modelSource);
        final Object undoable =
                handles.modelHandlerAddParameter.invokeExact(modelHandler, group, newParam, APPEND_INDEX);
        appendUndo(groupUndo, undoable);
        return newParam;
    }

    private void assignUniqueIdAndName(
            final Object modelSource, final Object copyB, final MirrorObjectKind kind, final String mirroredName)
            throws Throwable {
        final String baseId = handles.idString(handles.controllableGetId.invokeExact(copyB));
        final String suggested =
                MirrorParameterMapper.suggestCounterpart(baseId).orElse(baseId + "_Mirror");
        final String uniqueId = uniqueObjectId(modelSource, suggested);
        if (kind == MirrorObjectKind.ART_MESH) {
            handles.drawableSetId.invokeExact(copyB, HostHandleBinder.newInstance(handles.drawableIdCtor, uniqueId));
        } else {
            handles.deformerSetId.invokeExact(copyB, HostHandleBinder.newInstance(handles.deformerIdCtor, uniqueId));
        }
        handles.controllableSetLocalName.invokeExact(copyB, mirroredName);
    }

    private String uniqueObjectId(final Object modelSource, final String baseId) throws Throwable {
        final Set<String> used = new HashSet<>();
        // Verified host handle returns List<Object> of controllable model objects.
        @SuppressWarnings("unchecked")
        final List<Object> objects = (List<Object>) handles.modelSourceGetAllObjects.invokeExact(modelSource);
        if (objects != null) {
            for (final Object obj : objects) {
                used.add(handles.idString(handles.controllableGetId.invokeExact(obj)));
            }
        }
        return makeUnique(baseId, used);
    }

    private String uniqueParameterId(final Object modelSource, final String baseId) throws Throwable {
        final Set<String> used = new HashSet<>();
        final Object paramSet = handles.modelSourceGetParameterSourceSet.invokeExact(modelSource);
        if (paramSet != null) {
            // Verified host handle returns List<Object> of parameter sources.
            @SuppressWarnings("unchecked")
            final List<Object> sources = (List<Object>) handles.paramSetGetSources.invokeExact(paramSet);
            if (sources != null) {
                for (final Object param : sources) {
                    used.add(handles.idString(handles.paramSourceGetId.invokeExact(param)));
                }
            }
        }
        return makeUnique(baseId, used);
    }

    private static String makeUnique(final String candidate, final Set<String> used) {
        final String sanitized = candidate.replaceAll("[^A-Za-z0-9_]", "_");
        final String base = sanitized.isEmpty() ? "MirrorObj" : sanitized;
        if (!used.contains(base)) {
            return base;
        }
        int suffix = 2;
        while (used.contains(base + "_" + suffix)) {
            suffix++;
        }
        return base + "_" + suffix;
    }

    private Object resolveTargetPart(
            final Object modelSource, final Object sourceA, final Optional<PartId> targetPartId) throws Throwable {
        if (targetPartId != null && targetPartId.isPresent()) {
            final Object found =
                    handles.findPartById(modelSource, targetPartId.get().value());
            if (found != null) {
                return found;
            }
        }
        final Object sourceParent = handles.controllableGetParent.invokeExact(sourceA);
        if (sourceParent != null) {
            return sourceParent;
        }
        return handles.modelSourceGetRootPart.invokeExact(modelSource);
    }

    private Map<String, DirectedParamMapping> buildDirectedParamMap(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final MirrorDirection direction,
            final Object groupUndo,
            final List<MirrorParameterRule> autoAddedOut,
            final ParameterIndex paramIndex)
            throws Throwable {
        final Map<String, DirectedParamMapping> map =
                buildExistingDirectedParamMap(modelSource, definition, direction, paramIndex);
        final List<MirrorBoundParameterInfo> srcBound = readBoundParameters(modelSource, srcObj, paramIndex);
        List<MirrorBoundParameterInfo> allParams = null;
        boolean createdAny = false;

        for (final MirrorBoundParameterInfo bound : srcBound) {
            if (map.containsKey(bound.parameterGuid())) {
                continue;
            }
            if (allParams == null) {
                allParams = paramIndex != null ? paramIndex.allParameters(this) : readAllParameters(modelSource);
            }
            final MirrorParameterRule autoRule = MirrorParameterMapper.buildDefaultRule(
                    bound,
                    allParams,
                    definition.defaultParamPolicy(),
                    definition.axis(),
                    definition.defaultInvertNewParams());
            final MirrorParameterRule materialized;
            if (autoRule.mode() == MirrorParameterMode.CREATE_COUNTERPART) {
                final Object srcParam = findParameterById(modelSource, bound.parameterId(), paramIndex);
                if (srcParam != null) {
                    final String uniqueId = paramIndex != null
                            ? makeUnique(autoRule.targetParameterId(), paramIndex.byId.keySet())
                            : uniqueParameterId(modelSource, autoRule.targetParameterId());
                    final String name = autoRule.newParameterName().isBlank() ? uniqueId : autoRule.newParameterName();
                    final Object createdParam =
                            createCounterpartParameter(modelSource, srcParam, uniqueId, name, groupUndo);
                    if (paramIndex != null && createdParam != null) {
                        paramIndex.register(
                                uniqueId,
                                handles.uuidString(handles.paramSourceGetGuid.invokeExact(createdParam)),
                                createdParam);
                        allParams = null;
                    }
                    createdAny = true;
                    materialized = new MirrorParameterRule(
                            bound.parameterId(),
                            uniqueId,
                            MirrorParameterMode.CREATE_COUNTERPART,
                            autoRule.invertValues(),
                            name,
                            bound.minValue(),
                            bound.defaultValue(),
                            bound.maxValue(),
                            bound.blendShape());
                } else {
                    materialized = autoRule;
                }
            } else {
                materialized = autoRule;
            }

            autoAddedOut.add(normalizeRuleToLeftToRight(materialized, direction));

            final DirectedParamMapping entry = resolveSingleDirectedMapping(
                    modelSource,
                    bound.parameterId(),
                    materialized.mode() == MirrorParameterMode.SAME_PARAMETER
                            ? bound.parameterId()
                            : materialized.targetParameterId(),
                    materialized.mode() == MirrorParameterMode.UNMAPPED,
                    materialized.invertValues(),
                    paramIndex);
            if (entry != null) {
                map.put(entry.srcParamGuidStr, entry);
            }
        }
        if (createdAny) {
            handles.modelSourceUpdateParamInstanceKeepValue.invokeExact(modelSource);
        }
        return map;
    }

    private static MirrorParameterRule normalizeRuleToLeftToRight(
            final MirrorParameterRule directedRule, final MirrorDirection direction) {
        if (direction == MirrorDirection.LEFT_TO_RIGHT
                || directedRule.mode() == MirrorParameterMode.SAME_PARAMETER
                || directedRule.mode() == MirrorParameterMode.UNMAPPED) {
            return directedRule;
        }
        return new MirrorParameterRule(
                directedRule.targetParameterId(),
                directedRule.sourceParameterId(),
                MirrorParameterMode.EXISTING_COUNTERPART,
                directedRule.invertValues(),
                directedRule.newParameterName(),
                directedRule.newMinValue(),
                directedRule.newDefaultValue(),
                directedRule.newMaxValue(),
                directedRule.blendShape());
    }

    private static List<MirrorParameterRule> mergeRules(
            final List<MirrorParameterRule> base, final List<MirrorParameterRule> added) {
        if (added.isEmpty()) {
            return base;
        }
        final Map<String, MirrorParameterRule> merged = new LinkedHashMap<>();
        for (final MirrorParameterRule r : base) {
            merged.put(r.sourceParameterId(), r);
        }
        for (final MirrorParameterRule r : added) {
            merged.putIfAbsent(r.sourceParameterId(), r);
        }
        return List.copyOf(merged.values());
    }

    private Map<String, DirectedParamMapping> resolveFastDirectedParamMap(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final MirrorDirection direction,
            final SessionSyncCache sessionCache)
            throws Throwable {
        if (sessionCache != null) {
            final RelationSyncCache relationCache = sessionCache.relationCache(definition.relationId());
            final Map<String, DirectedParamMapping> cached = relationCache.paramMap(direction);
            if (cached != null) {
                return cached;
            }
            final ParameterIndex paramIndex = sessionCache.parameterIndex(this, modelSource);
            final Map<String, DirectedParamMapping> built =
                    buildFastDirectedParamMap(modelSource, definition, srcObj, direction, paramIndex);
            relationCache.setParamMap(direction, built);
            return built;
        }
        final ParameterIndex paramIndex = indexParameters(modelSource);
        return buildFastDirectedParamMap(modelSource, definition, srcObj, direction, paramIndex);
    }

    private Map<String, DirectedParamMapping> buildFastDirectedParamMap(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final MirrorDirection direction,
            final ParameterIndex paramIndex)
            throws Throwable {
        final Map<String, DirectedParamMapping> map =
                buildExistingDirectedParamMap(modelSource, definition, direction, paramIndex);
        final List<MirrorBoundParameterInfo> srcBound = readBoundParameters(modelSource, srcObj, paramIndex);
        boolean needsAllParams = false;
        for (final MirrorBoundParameterInfo bound : srcBound) {
            if (!map.containsKey(bound.parameterGuid())) {
                needsAllParams = true;
                break;
            }
        }
        if (!needsAllParams) {
            return map;
        }
        final List<MirrorBoundParameterInfo> allParams =
                paramIndex != null ? paramIndex.allParameters(this) : readAllParameters(modelSource);
        for (final MirrorBoundParameterInfo bound : srcBound) {
            if (map.containsKey(bound.parameterGuid())) {
                continue;
            }
            final MirrorParameterRule inferred = MirrorParameterMapper.buildDefaultRule(
                    bound,
                    allParams,
                    definition.defaultParamPolicy(),
                    definition.axis(),
                    definition.defaultInvertNewParams());
            if (inferred.mode() == MirrorParameterMode.CREATE_COUNTERPART) {
                continue;
            }
            final String dstId = inferred.mode() == MirrorParameterMode.SAME_PARAMETER
                    ? bound.parameterId()
                    : inferred.targetParameterId();
            final DirectedParamMapping entry = resolveSingleDirectedMapping(
                    modelSource,
                    bound.parameterId(),
                    dstId,
                    inferred.mode() == MirrorParameterMode.UNMAPPED,
                    inferred.invertValues(),
                    paramIndex);
            if (entry != null) {
                map.put(entry.srcParamGuidStr, entry);
            }
        }
        return map;
    }

    private Map<String, DirectedParamMapping> buildExistingDirectedParamMap(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final MirrorDirection direction,
            final ParameterIndex paramIndex)
            throws Throwable {
        final Map<String, DirectedParamMapping> map = new HashMap<>();
        for (final MirrorParameterRule rule : definition.parameterRules()) {
            final String srcId;
            final String dstId;
            final boolean ignored = rule.mode() == MirrorParameterMode.UNMAPPED;
            if (direction == MirrorDirection.LEFT_TO_RIGHT) {
                srcId = rule.sourceParameterId();
                dstId = rule.mode() == MirrorParameterMode.SAME_PARAMETER ? srcId : rule.targetParameterId();
            } else {
                srcId = rule.mode() == MirrorParameterMode.SAME_PARAMETER
                        ? rule.sourceParameterId()
                        : rule.targetParameterId();
                dstId = rule.sourceParameterId();
            }
            if (srcId == null || srcId.isBlank()) {
                continue;
            }
            final DirectedParamMapping entry =
                    resolveSingleDirectedMapping(modelSource, srcId, dstId, ignored, rule.invertValues(), paramIndex);
            if (entry != null) {
                map.put(entry.srcParamGuidStr, entry);
            }
        }
        return map;
    }

    private DirectedParamMapping resolveSingleDirectedMapping(
            final Object modelSource,
            final String srcParamId,
            final String dstParamId,
            final boolean ignored,
            final boolean invert,
            final ParameterIndex paramIndex)
            throws Throwable {
        final Object srcParam = findParameterById(modelSource, srcParamId, paramIndex);
        if (srcParam == null) {
            return null;
        }
        final Object srcGuidObj = handles.paramSourceGetGuid.invokeExact(srcParam);
        final String srcGuidStr = handles.uuidString(srcGuidObj);
        if (ignored) {
            return new DirectedParamMapping(srcGuidStr, null, "", 0f, 1f, 0f, 1f, false, true);
        }
        final Object dstParam = findParameterById(modelSource, dstParamId, paramIndex);
        if (dstParam == null) {
            return null;
        }
        final Object dstGuidObj = handles.paramSourceGetGuid.invokeExact(dstParam);
        final String dstGuidStr = handles.uuidString(dstGuidObj);
        return new DirectedParamMapping(
                srcGuidStr,
                dstGuidObj,
                dstGuidStr,
                (float) handles.paramSourceGetMin.invokeExact(srcParam),
                (float) handles.paramSourceGetMax.invokeExact(srcParam),
                (float) handles.paramSourceGetMin.invokeExact(dstParam),
                (float) handles.paramSourceGetMax.invokeExact(dstParam),
                invert,
                false);
    }

    private Object findParameterById(final Object modelSource, final String paramId, final ParameterIndex paramIndex) {
        if (paramId == null || paramId.isBlank()) {
            return null;
        }
        return paramIndex != null ? paramIndex.findById(paramId) : handles.findParameterById(modelSource, paramId);
    }

    private Object findParameterByGuid(
            final Object modelSource, final String paramGuid, final ParameterIndex paramIndex) {
        if (paramGuid == null || paramGuid.isBlank()) {
            return null;
        }
        return paramIndex != null
                ? paramIndex.findByGuid(paramGuid)
                : handles.findParameterByGuidString(modelSource, paramGuid);
    }

    private static float mapKey(final float value, final DirectedParamMapping mapping) {
        return MirrorParameterMapper.mapKeyValue(
                value, mapping.srcMin, mapping.srcMax, mapping.dstMin, mapping.dstMax, mapping.invert);
    }

    private static List<Float> mapSortedKeyList(final List<Float> srcKeys, final DirectedParamMapping mapping) {
        if (srcKeys == null || srcKeys.isEmpty()) {
            return List.of();
        }
        final List<Float> mapped = new ArrayList<>(srcKeys.size());
        for (final Float k : srcKeys) {
            if (k != null) {
                mapped.add(mapKey(k, mapping));
            }
        }
        mapped.sort(Comparator.naturalOrder());
        final List<Float> unique = new ArrayList<>(mapped.size());
        for (final float val : mapped) {
            if (unique.isEmpty() || Math.abs(unique.get(unique.size() - 1) - val) > KEY_MATCH_EPSILON) {
                unique.add(val);
            }
        }
        return unique;
    }

    private boolean syncBindingKeys(final Object dstGrid, final Object dstParamGuidObj, final List<Float> expectedKeys)
            throws Throwable {
        final Object existingBinding = handles.gridFindBinding.invokeExact(dstGrid, dstParamGuidObj);
        final List<Float> existingKeys = new ArrayList<>();
        if (existingBinding != null) {
            // Verified host handle returns List<Float> of existing binding key values.
            @SuppressWarnings("unchecked")
            final List<Float> raw = (List<Float>) handles.bindingGetKeys.invokeExact(existingBinding);
            if (raw != null) {
                existingKeys.addAll(raw);
            }
        }
        boolean mutated = false;
        for (final float targetKey : expectedKeys) {
            if (!containsNear(existingKeys, targetKey)) {
                handles.gridAddKey.invokeExact(dstGrid, targetKey, dstParamGuidObj);
                mutated = true;
            }
        }
        for (final float currentKey : existingKeys) {
            if (!containsNear(expectedKeys, currentKey)) {
                handles.gridRemoveKey.invokeExact(dstGrid, currentKey, dstParamGuidObj);
                mutated = true;
            }
        }
        return mutated;
    }

    private static boolean containsNear(final List<Float> values, final float target) {
        for (final float v : values) {
            if (Math.abs(v - target) <= KEY_MATCH_EPSILON) {
                return true;
            }
        }
        return false;
    }

    private static boolean isManagedDestinationParam(
            final Map<String, DirectedParamMapping> mappings, final String dstGuidStr) {
        for (final DirectedParamMapping mapping : mappings.values()) {
            if (!mapping.ignored && dstGuidStr.equals(mapping.dstParamGuidStr)) {
                return true;
            }
        }
        return false;
    }

    private MirrorGridIndex resolveGridIndex(
            final Object ownerObj,
            final Object gridSource,
            final String relationId,
            final MirrorDirection direction,
            final boolean isSource,
            final SessionSyncCache sessionCache)
            throws Throwable {
        if (sessionCache != null) {
            final RelationSyncCache relationCache = sessionCache.relationCache(relationId);
            final MirrorGridIndex cached =
                    isSource ? relationCache.srcGridIndex(direction) : relationCache.dstGridIndex(direction);
            if (cached != null) {
                return cached;
            }
            final MirrorGridIndex built = MirrorGridIndex.build(readGridEntries(ownerObj, gridSource));
            if (isSource) {
                relationCache.setSrcGridIndex(direction, built);
            } else {
                relationCache.setDstGridIndex(direction, built);
            }
            return built;
        }
        return MirrorGridIndex.build(readGridEntries(ownerObj, gridSource));
    }

    private List<MirrorGridIndex.GridFormEntry> readGridEntries(final Object ownerObj, final Object gridSource)
            throws Throwable {
        // Verified host handle returns List<Object> of grid keyforms.
        @SuppressWarnings("unchecked")
        final List<Object> onGrid = (List<Object>) handles.gridGetKeyformsOnGrid.invokeExact(gridSource);
        if (onGrid == null || onGrid.isEmpty()) {
            return List.of();
        }
        final List<MirrorGridIndex.GridFormEntry> entries = new ArrayList<>(onGrid.size());
        for (final Object item : onGrid) {
            final Object accessKey = handles.keyformOnGridGetAccessKey.invokeExact(item);
            final Object formGuidObj = handles.keyformOnGridGetFormGuid.invokeExact(item);
            final Object form = handles.controllableGetKeyFormByGuid.invokeExact(ownerObj, formGuidObj);
            if (form == null) {
                continue;
            }
            final Map<String, Float> coords = new LinkedHashMap<>();
            if (accessKey != null) {
                // Verified host handle returns List<Object> of parameter-key coordinates.
                @SuppressWarnings("unchecked")
                final List<Object> keyList = (List<Object>) handles.accessKeyGetList.invokeExact(accessKey);
                if (keyList != null) {
                    for (final Object kop : keyList) {
                        final String pGuid = handles.uuidString(handles.keyOnParamGetParamGuid.invokeExact(kop));
                        final float val = (float) handles.keyOnParamGetValue.invokeExact(kop);
                        coords.put(pGuid, val);
                    }
                }
            }
            entries.add(new MirrorGridIndex.GridFormEntry(handles.uuidString(formGuidObj), form, coords));
        }
        return entries;
    }

    private static Map<String, Float> mapGridCoordinates(
            final Map<String, Float> srcCoords, final Map<String, DirectedParamMapping> mapping) {
        final Map<String, Float> out = new LinkedHashMap<>();
        for (final Map.Entry<String, Float> entry : srcCoords.entrySet()) {
            final DirectedParamMapping pm = mapping.get(entry.getKey());
            if (pm != null && !pm.ignored) {
                out.put(pm.dstParamGuidStr, mapKey(entry.getValue(), pm));
            }
        }
        return out;
    }

    private int[] resolveWarpVertexMap(
            final MirrorRelationDefinition definition,
            final MirrorDirection direction,
            final int rows,
            final int cols,
            final int pointCount) {
        final List<Integer> stored = definition.vertexMapAtoB();
        if (stored.size() != pointCount) {
            return definition.axis().mirrorPosition()
                    ? MirrorGeometryMath.warpGridMirrorMap(
                            rows, cols, definition.axis().isPrimarilyVertical())
                    : MirrorGeometryMath.identityMap(pointCount);
        }
        return resolveVertexMap(definition, direction, pointCount);
    }

    private int[] resolveVertexMap(
            final MirrorRelationDefinition definition, final MirrorDirection direction, final int vertexCount) {
        final List<Integer> stored = definition.vertexMapAtoB();
        if (stored.size() != vertexCount) {
            final int[] identity = new int[vertexCount];
            for (int i = 0; i < vertexCount; i++) {
                identity[i] = i;
            }
            return identity;
        }
        final int[] map = new int[vertexCount];
        for (int i = 0; i < vertexCount; i++) {
            map[i] = stored.get(i);
        }
        return direction == MirrorDirection.LEFT_TO_RIGHT ? map : MirrorGeometryMath.invertBijection(map);
    }

    private Object resolveParentTransform(final Object model, final Object controllableSource) throws Throwable {
        if (model == null || controllableSource == null) {
            return null;
        }
        final Object parentDeformerGuid = handles.controllableGetTargetDeformerGuid.invokeExact(controllableSource);
        if (parentDeformerGuid == null) {
            return null;
        }
        return handles.modelGetDeformerTransform.invokeExact(model, parentDeformerGuid);
    }

    /** Computes ancestor-bound parameter overrides whose target pose value differs from the live model. */
    static Map<String, Float> computePoseOverrides(
            final Map<String, Float> desiredPose,
            final Set<String> ancestorParamGuids,
            final Map<String, Float> liveValues) {
        if (desiredPose == null
                || desiredPose.isEmpty()
                || ancestorParamGuids == null
                || ancestorParamGuids.isEmpty()) {
            return Map.of();
        }
        final Map<String, Float> overrides = new LinkedHashMap<>();
        for (final Map.Entry<String, Float> entry : desiredPose.entrySet()) {
            final String paramGuid = entry.getKey();
            final Float desired = entry.getValue();
            if (desired == null || !ancestorParamGuids.contains(paramGuid)) {
                continue;
            }
            final Float live = liveValues.get(paramGuid);
            if (live == null || Math.abs(live - desired) > KEY_MATCH_EPSILON) {
                overrides.put(paramGuid, desired);
            }
        }
        return overrides.isEmpty() ? Map.of() : overrides;
    }

    private Set<String> collectAncestorBoundParamGuids(final Object modelSource, final Object controllableSource)
            throws Throwable {
        return collectAncestorBoundParamGuids(modelSource, controllableSource, null);
    }

    private Set<String> collectAncestorBoundParamGuids(
            final Object modelSource, final Object controllableSource, final Map<String, Object> objects)
            throws Throwable {
        if (modelSource == null || controllableSource == null) {
            return Set.of();
        }
        Object parentGuidObj = handles.controllableGetTargetDeformerGuid.invokeExact(controllableSource);
        if (parentGuidObj == null) {
            return Set.of();
        }
        final Set<String> paramGuids = new HashSet<>();
        final Set<String> visitedDeformers = new HashSet<>();
        while (parentGuidObj != null) {
            final String parentGuidStr = handles.uuidString(parentGuidObj);
            if (parentGuidStr.isBlank() || !visitedDeformers.add(parentGuidStr)) {
                break;
            }
            final Object parentObj =
                    objects == null ? handles.findObjectByGuid(modelSource, parentGuidStr) : objects.get(parentGuidStr);
            if (parentObj == null) {
                break;
            }
            final Object grid = handles.controllableGetKeyformGridSource.invokeExact(parentObj);
            if (grid != null) {
                // Verified host handle returns List<Object> of grid parameter bindings.
                @SuppressWarnings("unchecked")
                final List<Object> bindings = (List<Object>) handles.gridGetBindings.invokeExact(grid);
                if (bindings != null) {
                    for (final Object binding : bindings) {
                        final String guid = handles.uuidString(handles.bindingGetParamGuid.invokeExact(binding));
                        if (!guid.isBlank()) {
                            paramGuids.add(guid);
                        }
                    }
                }
            }
            final Object morphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(parentObj);
            if (morphSet != null) {
                // Verified host handle returns List<Object> of morph targets.
                @SuppressWarnings("unchecked")
                final List<Object> targets = (List<Object>) handles.morphSetGetTargets.invokeExact(morphSet);
                if (targets != null) {
                    for (final Object target : targets) {
                        final String guid = handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target));
                        if (!guid.isBlank()) {
                            paramGuids.add(guid);
                        }
                    }
                }
            }
            parentGuidObj = handles.controllableGetTargetDeformerGuid.invokeExact(parentObj);
        }
        return paramGuids;
    }

    private PoseEvaluator preparePoseEvaluator(
            final Object modelSource,
            final Object srcObj,
            final Object dstObj,
            final Map<String, Float> srcPose,
            final Map<String, Float> dstPose)
            throws Throwable {
        return preparePoseEvaluator(modelSource, srcObj, dstObj, srcPose, dstPose, (Map<String, Object>) null);
    }

    private PoseEvaluator preparePoseEvaluator(
            final Object modelSource,
            final Object srcObj,
            final Object dstObj,
            final Map<String, Float> srcPose,
            final Map<String, Float> dstPose,
            final Map<String, Object> objectsByGuid)
            throws Throwable {
        final Set<String> srcAncestorParams = (srcPose == null || srcPose.isEmpty())
                ? Set.of()
                : collectAncestorBoundParamGuids(modelSource, srcObj, objectsByGuid);
        final Set<String> dstAncestorParams = (dstPose == null || dstPose.isEmpty())
                ? Set.of()
                : collectAncestorBoundParamGuids(modelSource, dstObj, objectsByGuid);
        return preparePoseEvaluator(
                modelSource, srcObj, dstObj, srcPose, dstPose, srcAncestorParams, dstAncestorParams);
    }

    private PoseEvaluator preparePoseEvaluator(
            final Object modelSource,
            final Object srcObj,
            final Object dstObj,
            final Map<String, Float> srcPose,
            final Map<String, Float> dstPose,
            final Set<String> srcAncestorParams,
            final Set<String> dstAncestorParams)
            throws Throwable {
        final Set<String> candidateGuids = new HashSet<>();
        if (srcPose != null) {
            for (final String guid : srcPose.keySet()) {
                if (srcAncestorParams.contains(guid)) {
                    candidateGuids.add(guid);
                }
            }
        }
        if (dstPose != null) {
            for (final String guid : dstPose.keySet()) {
                if (dstAncestorParams.contains(guid)) {
                    candidateGuids.add(guid);
                }
            }
        }
        if (candidateGuids.isEmpty()) {
            return new PoseEvaluator(modelSource, srcObj, dstObj, null, 0, Map.of(), Map.of(), Map.of(), Map.of());
        }

        final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
        final Object paramSet = model == null ? null : handles.modelGetParameterSet.invokeExact(model);
        if (paramSet == null) {
            return new PoseEvaluator(modelSource, srcObj, dstObj, null, 0, Map.of(), Map.of(), Map.of(), Map.of());
        }
        final int savedUpdateVersion = (int) handles.runtimeParamSetGetUpdateVersion.invokeExact(paramSet);

        final Map<String, Object> runtimeParams = new LinkedHashMap<>();
        final Map<String, Float> savedValues = new LinkedHashMap<>();
        for (final String guidStr : candidateGuids) {
            final Object paramSource = handles.findParameterByGuidString(modelSource, guidStr);
            if (paramSource == null) {
                continue;
            }
            final Object paramGuidObj = handles.paramSourceGetGuid.invokeExact(paramSource);
            final Object runtimeParam = handles.runtimeParamSetGetByGuid.invokeExact(paramSet, paramGuidObj);
            if (runtimeParam != null) {
                runtimeParams.put(guidStr, runtimeParam);
                savedValues.put(guidStr, (float) handles.runtimeParamGetValue.invokeExact(runtimeParam));
            }
        }

        final Map<String, Float> srcOverrides = computePoseOverrides(srcPose, srcAncestorParams, savedValues);
        final Map<String, Float> dstOverrides = computePoseOverrides(dstPose, dstAncestorParams, savedValues);
        return new PoseEvaluator(
                modelSource,
                srcObj,
                dstObj,
                paramSet,
                savedUpdateVersion,
                runtimeParams,
                savedValues,
                srcOverrides,
                dstOverrides);
    }

    private Map<String, Float> defaultPoseForParams(final Object modelSource, final Set<String> paramGuids)
            throws Throwable {
        return defaultPoseForParams(modelSource, paramGuids, null);
    }

    private Map<String, Float> defaultPoseForParams(
            final Object modelSource, final Set<String> paramGuids, final ParameterIndex paramIndex) throws Throwable {
        if (paramGuids.isEmpty()) {
            return Map.of();
        }
        final Map<String, Float> defaults = new LinkedHashMap<>(paramGuids.size());
        for (final String guidStr : paramGuids) {
            final Object paramSource = findParameterByGuid(modelSource, guidStr, paramIndex);
            if (paramSource != null) {
                defaults.put(guidStr, (float) handles.paramSourceGetDefault.invokeExact(paramSource));
            }
        }
        return defaults;
    }

    private float[] localBasePositions(final Object controllableSource) throws Throwable {
        final MirrorObjectKind kind = kindOf(controllableSource);
        return switch (kind) {
            case ART_MESH, WARP_DEFORMER -> formPositions(resolveBaseKeyform(controllableSource), kind);
            case ROTATION_DEFORMER -> {
                final Object form = resolveBaseKeyform(controllableSource);
                yield form == null
                        ? new float[0]
                        : new float[] {
                            (float) handles.rotationFormGetOriginX.invokeExact(form),
                            (float) handles.rotationFormGetOriginY.invokeExact(form)
                        };
            }
        };
    }

    private float[] canvasBasePositions(final Object modelSource, final Object controllableSource) {
        try {
            final float[] local = localBasePositions(controllableSource);
            final Set<String> ancestorParams = collectAncestorBoundParamGuids(modelSource, controllableSource);
            final Map<String, Float> restPose = defaultPoseForParams(modelSource, ancestorParams);
            final PoseEvaluator poseEval =
                    preparePoseEvaluator(modelSource, controllableSource, null, restPose, Map.of());
            try {
                return poseEval.toSrcCanvas(local);
            } finally {
                poseEval.restore();
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw CubismMirrorHostHandles.rethrow("Failed to read canvas base positions.", failure);
        }
    }

    private final class PoseEvaluator {
        private final Object modelSource;
        private final Object srcObj;
        private final Object dstObj;
        private final Object paramSet;
        private final int savedUpdateVersion;
        private final Map<String, Object> runtimeParams;
        private final Map<String, Float> savedValues;
        private final Map<String, Float> srcOverrides;
        private final Map<String, Float> dstOverrides;
        private boolean poseMutated;

        PoseEvaluator(
                final Object modelSource,
                final Object srcObj,
                final Object dstObj,
                final Object paramSet,
                final int savedUpdateVersion,
                final Map<String, Object> runtimeParams,
                final Map<String, Float> savedValues,
                final Map<String, Float> srcOverrides,
                final Map<String, Float> dstOverrides) {
            this.modelSource = modelSource;
            this.srcObj = srcObj;
            this.dstObj = dstObj;
            this.paramSet = paramSet;
            this.savedUpdateVersion = savedUpdateVersion;
            this.runtimeParams = runtimeParams;
            this.savedValues = savedValues;
            this.srcOverrides = srcOverrides;
            this.dstOverrides = dstOverrides;
        }

        float[] toSrcCanvas(final float[] localPoints) throws Throwable {
            if (!srcOverrides.isEmpty()) {
                applyOverrides(srcOverrides);
            }
            final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
            final Object transform = resolveParentTransform(model, srcObj);
            return handles.toCanvasPoints(transform, localPoints);
        }

        float[] toDstLocal(final float[] canvasPoints) throws Throwable {
            if (poseMutated || !dstOverrides.isEmpty()) {
                applyOverrides(dstOverrides);
            }
            final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
            final Object transform = resolveParentTransform(model, dstObj);
            return handles.toLocalPoints(transform, canvasPoints);
        }

        void restore() throws Throwable {
            if (!poseMutated) {
                return;
            }
            poseMutated = false;
            restoreParameterValuesAndRefresh(
                    paramSet,
                    savedUpdateVersion,
                    runtimeParams,
                    savedValues,
                    handles.runtimeParamSetValue,
                    handles.runtimeParamSetSetUpdateVersion,
                    () -> {
                        ModelInstanceCoalesceBridge.invalidateCurrentThread();
                        handles.modelSourceUpdateModelInstances.invokeExact(modelSource);
                    });
        }

        private void applyOverrides(final Map<String, Float> overrides) throws Throwable {
            poseMutated = true;
            for (final Map.Entry<String, Float> entry : savedValues.entrySet()) {
                final Object param = runtimeParams.get(entry.getKey());
                if (param != null) {
                    final float target = overrides.getOrDefault(entry.getKey(), entry.getValue());
                    handles.runtimeParamSetValue.invokeExact(param, target);
                }
            }
            ModelInstanceCoalesceBridge.invalidateCurrentThread();
            handles.modelSourceUpdateModelInstances.invokeExact(modelSource);
        }
    }

    @FunctionalInterface
    interface ThrowingAction {
        void run() throws Throwable;
    }

    /**
     * Refreshes model instances while preserving {@code CParameterSet.updateVersion} so
     * {@code CModel.reinitModelInstance} does not reset the active bounding box transform.
     */
    void updateModelInstancesPreservingParamVersion(final Object modelSource) throws Throwable {
        final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
        final Object paramSet = model == null ? null : handles.modelGetParameterSet.invokeExact(model);
        final int savedUpdateVersion =
                paramSet == null ? 0 : (int) handles.runtimeParamSetGetUpdateVersion.invokeExact(paramSet);
        try {
            ModelInstanceCoalesceBridge.invalidateCurrentThread();
            handles.modelSourceUpdateModelInstances.invokeExact(modelSource);
        } finally {
            if (paramSet != null) {
                handles.runtimeParamSetSetUpdateVersion.invokeExact(paramSet, savedUpdateVersion);
            }
        }
    }

    /**
     * Restores temporarily overridden parameter values, refreshes model instances, and resets
     * {@code CParameterSet.updateVersion} after reinitialization so the bounding box stays intact.
     */
    static void restoreParameterValuesAndRefresh(
            final Object paramSet,
            final int savedUpdateVersion,
            final Map<String, Object> runtimeParams,
            final Map<String, Float> savedValues,
            final MethodHandle setValueHandle,
            final MethodHandle setUpdateVersionHandle,
            final ThrowingAction refreshModelInstances)
            throws Throwable {
        try {
            for (final Map.Entry<String, Float> entry : savedValues.entrySet()) {
                final Object param = runtimeParams.get(entry.getKey());
                if (param != null) {
                    setValueHandle.invokeExact(param, entry.getValue().floatValue());
                }
            }
            if (refreshModelInstances != null) {
                refreshModelInstances.run();
            }
        } finally {
            if (paramSet != null) {
                setUpdateVersionHandle.invokeExact(paramSet, savedUpdateVersion);
            }
        }
    }

    /**
     * Resolves the rest-pose base keyform on the parameter grid, avoiding BlendShape morph targets
     * that {@code getDefaultKeyForm()} can return via {@code keyforms.get(size / 2)}.
     */
    private Object resolveBaseKeyform(final Object controllableSource) throws Throwable {
        return resolveBaseKeyform(controllableSource, null);
    }

    private Object resolveBaseKeyform(final Object controllableSource, final MirrorGridIndex cachedGridIndex)
            throws Throwable {
        if (controllableSource == null) {
            return null;
        }
        final List<MirrorGridIndex.GridFormEntry> entries;
        if (cachedGridIndex != null) {
            entries = cachedGridIndex.entries();
        } else {
            final Object grid = handles.controllableGetKeyformGridSource.invokeExact(controllableSource);
            entries = grid != null ? readGridEntries(controllableSource, grid) : List.of();
        }
        if (!entries.isEmpty()) {
            for (final MirrorGridIndex.GridFormEntry entry : entries) {
                if (entry.coords().isEmpty()) {
                    return entry.form();
                }
            }
            return entries.get(entries.size() / 2).form();
        }
        return handles.controllableGetDefaultKeyForm.invokeExact(controllableSource);
    }

    private float[] formPositions(final Object form, final MirrorObjectKind kind) throws Throwable {
        if (form == null) {
            return new float[0];
        }
        final float[] raw = kind == MirrorObjectKind.ART_MESH
                ? (float[]) handles.artMeshFormGetPositions.invokeExact(form)
                : (float[]) handles.warpFormGetPositions.invokeExact(form);
        return raw == null ? new float[0] : raw;
    }

    private List<MirrorBoundParameterInfo> readAllParameters(final Object modelSource) throws Throwable {
        final Object paramSet = handles.modelSourceGetParameterSourceSet.invokeExact(modelSource);
        if (paramSet == null) {
            return List.of();
        }
        // Verified host handle returns List<Object> of parameter sources.
        @SuppressWarnings("unchecked")
        final List<Object> sources = (List<Object>) handles.paramSetGetSources.invokeExact(paramSet);
        if (sources == null) {
            return List.of();
        }
        final List<MirrorBoundParameterInfo> result = new ArrayList<>(sources.size());
        for (final Object p : sources) {
            if (p != null) {
                result.add(toParamInfo(p, List.of()));
            }
        }
        return List.copyOf(result);
    }

    private List<MirrorBoundParameterInfo> readBoundParameters(final Object modelSource, final Object obj)
            throws Throwable {
        return readBoundParameters(modelSource, obj, null);
    }

    private List<MirrorBoundParameterInfo> readBoundParameters(
            final Object modelSource, final Object obj, final ParameterIndex paramIndex) throws Throwable {
        final Map<String, List<Float>> keysByParamGuid = new LinkedHashMap<>();
        final Object grid = handles.controllableGetKeyformGridSource.invokeExact(obj);
        if (grid != null) {
            // Verified host handle returns List<Object> of grid parameter bindings.
            @SuppressWarnings("unchecked")
            final List<Object> bindings = (List<Object>) handles.gridGetBindings.invokeExact(grid);
            if (bindings != null) {
                for (final Object binding : bindings) {
                    final String guid = handles.uuidString(handles.bindingGetParamGuid.invokeExact(binding));
                    // Verified host handle returns List<Float> of binding key values.
                    @SuppressWarnings("unchecked")
                    final List<Float> keys = (List<Float>) handles.bindingGetKeys.invokeExact(binding);
                    keysByParamGuid.put(guid, keys == null ? List.of() : List.copyOf(keys));
                }
            }
        }
        final Object morphSet = handles.controllableGetKeyformMorphTargetSet.invokeExact(obj);
        if (morphSet != null) {
            // Verified host handle returns List<Object> of morph targets.
            @SuppressWarnings("unchecked")
            final List<Object> targets = (List<Object>) handles.morphSetGetTargets.invokeExact(morphSet);
            if (targets != null) {
                for (final Object target : targets) {
                    final String guid = handles.uuidString(handles.morphTargetGetParamGuid.invokeExact(target));
                    final Float key = (Float) handles.morphTargetGetKeyValue.invokeExact(target);
                    final List<Float> list = new ArrayList<>(keysByParamGuid.getOrDefault(guid, List.of()));
                    if (key != null && !containsNear(list, key)) {
                        list.add(key);
                        list.sort(Comparator.naturalOrder());
                    }
                    keysByParamGuid.put(guid, List.copyOf(list));
                }
            }
        }

        final List<MirrorBoundParameterInfo> out = new ArrayList<>(keysByParamGuid.size());
        for (final Map.Entry<String, List<Float>> entry : keysByParamGuid.entrySet()) {
            final Object p = findParameterByGuid(modelSource, entry.getKey(), paramIndex);
            if (p != null) {
                out.add(toParamInfo(p, entry.getValue()));
            }
        }
        return List.copyOf(out);
    }

    private ParameterIndex resolveParameterIndex(final Object modelSource, final SessionSyncCache sessionCache)
            throws Throwable {
        return sessionCache != null ? sessionCache.parameterIndex(this, modelSource) : indexParameters(modelSource);
    }

    /** Indexes all model parameters by ID and GUID in a single pass for session reuse. */
    ParameterIndex indexParameters(final Object modelSource) throws Throwable {
        final Object paramSet = handles.modelSourceGetParameterSourceSet.invokeExact(modelSource);
        if (paramSet == null) {
            return new ParameterIndex(Map.of(), Map.of(), List.of());
        }
        // Verified host handle returns List<Object> of parameter sources.
        @SuppressWarnings("unchecked")
        final List<Object> sources = (List<Object>) handles.paramSetGetSources.invokeExact(paramSet);
        if (sources == null || sources.isEmpty()) {
            return new ParameterIndex(Map.of(), Map.of(), List.of());
        }
        final Map<String, Object> byId = new HashMap<>(sources.size() * 2);
        final Map<String, Object> byGuid = new HashMap<>(sources.size() * 2);
        final List<Object> ordered = new ArrayList<>(sources.size());
        for (final Object param : sources) {
            if (param == null) {
                continue;
            }
            ordered.add(param);
            final String id = handles.idString(handles.paramSourceGetId.invokeExact(param));
            if (!id.isEmpty()) {
                byId.putIfAbsent(id, param);
            }
            final String guid = handles.uuidString(handles.paramSourceGetGuid.invokeExact(param));
            if (!guid.isEmpty()) {
                byGuid.putIfAbsent(guid, param);
            }
        }
        return new ParameterIndex(byId, byGuid, ordered);
    }

    private MirrorBoundParameterInfo toParamInfo(final Object paramSource, final List<Float> keys) throws Throwable {
        return new MirrorBoundParameterInfo(
                handles.idString(handles.paramSourceGetId.invokeExact(paramSource)),
                handles.uuidString(handles.paramSourceGetGuid.invokeExact(paramSource)),
                (String) handles.paramSourceGetName.invokeExact(paramSource),
                (float) handles.paramSourceGetMin.invokeExact(paramSource),
                (float) handles.paramSourceGetDefault.invokeExact(paramSource),
                (float) handles.paramSourceGetMax.invokeExact(paramSource),
                (boolean) handles.paramSourceIsMorphTarget.invokeExact(paramSource),
                keys);
    }

    private void endEdit(final Object editMode, final boolean cancel) throws Throwable {
        final boolean committed = (boolean) handles.editModeEndEdit.invokeExact(editMode, cancel, (Object) null);
        if (!committed && !cancel) {
            // Host may return false when the active undo group recorded zero mutations.
        }
    }

    private void appendUndo(final Object groupUndo, final Object undoable) throws Throwable {
        if (groupUndo != null && undoable != null) {
            handles.groupUndoPlusAssign.invokeExact(groupUndo, undoable);
        }
    }

    record RelationBasis(
            MeshMirrorGeometry.Line axisLine,
            float[] baseCanvasA,
            float[] baseCanvasB,
            float baseAngleA,
            float baseAngleB) {}

    record SyncCounts(int formsUpdated, int parametersCreated) {}

    /** Single-pass parameter ID and GUID index scoped to one active edit session. */
    static final class ParameterIndex {
        final Map<String, Object> byId;
        final Map<String, Object> byGuid;
        final List<Object> orderedSources;
        private List<MirrorBoundParameterInfo> allParamsCache;

        ParameterIndex(
                final Map<String, Object> byId, final Map<String, Object> byGuid, final List<Object> orderedSources) {
            this.byId = new HashMap<>(byId);
            this.byGuid = new HashMap<>(byGuid);
            this.orderedSources = new ArrayList<>(orderedSources);
        }

        Object findById(final String paramId) {
            return byId.get(paramId);
        }

        Object findByGuid(final String paramGuid) {
            return byGuid.get(paramGuid);
        }

        void register(final String paramId, final String paramGuid, final Object paramSource) {
            if (paramSource == null) {
                return;
            }
            if (paramId != null && !paramId.isEmpty()) {
                byId.put(paramId, paramSource);
            }
            if (paramGuid != null && !paramGuid.isEmpty()) {
                byGuid.put(paramGuid, paramSource);
            }
            orderedSources.add(paramSource);
            allParamsCache = null;
        }

        List<MirrorBoundParameterInfo> allParameters(final NativeMirrorOperations ops) throws Throwable {
            if (allParamsCache != null) {
                return allParamsCache;
            }
            if (orderedSources.isEmpty()) {
                allParamsCache = List.of();
                return allParamsCache;
            }
            final List<MirrorBoundParameterInfo> result = new ArrayList<>(orderedSources.size());
            for (final Object param : orderedSources) {
                result.add(ops.toParamInfo(param, List.of()));
            }
            allParamsCache = List.copyOf(result);
            return allParamsCache;
        }
    }

    /** Per-edit-session cache of object/parameter indexes and per-relation parameter/grid maps. */
    static final class SessionSyncCache {
        private final Map<String, Object> objectsByGuid;
        private ParameterIndex parameterIndex;
        private final Map<String, RelationSyncCache> relationCaches = new HashMap<>();

        SessionSyncCache(final Map<String, Object> objectsByGuid) {
            this.objectsByGuid = Objects.requireNonNull(objectsByGuid, "objectsByGuid");
        }

        Map<String, Object> objectsByGuid() {
            return objectsByGuid;
        }

        ParameterIndex parameterIndex(final NativeMirrorOperations ops, final Object modelSource) throws Throwable {
            if (parameterIndex == null) {
                parameterIndex = ops.indexParameters(modelSource);
            }
            return parameterIndex;
        }

        RelationSyncCache relationCache(final String relationId) {
            return relationCaches.computeIfAbsent(relationId, ignored -> new RelationSyncCache());
        }

        void invalidateRelation(final String relationId) {
            relationCaches.remove(relationId);
        }
    }

    private static final class RelationSyncCache {
        private Map<String, DirectedParamMapping> leftToRightParamMap;
        private Map<String, DirectedParamMapping> rightToLeftParamMap;
        private MirrorGridIndex leftGridIndex;
        private MirrorGridIndex rightGridIndex;

        Map<String, DirectedParamMapping> paramMap(final MirrorDirection direction) {
            return direction == MirrorDirection.LEFT_TO_RIGHT ? leftToRightParamMap : rightToLeftParamMap;
        }

        void setParamMap(final MirrorDirection direction, final Map<String, DirectedParamMapping> map) {
            if (direction == MirrorDirection.LEFT_TO_RIGHT) {
                leftToRightParamMap = map;
            } else {
                rightToLeftParamMap = map;
            }
        }

        MirrorGridIndex srcGridIndex(final MirrorDirection direction) {
            return direction == MirrorDirection.LEFT_TO_RIGHT ? leftGridIndex : rightGridIndex;
        }

        void setSrcGridIndex(final MirrorDirection direction, final MirrorGridIndex index) {
            if (direction == MirrorDirection.LEFT_TO_RIGHT) {
                leftGridIndex = index;
            } else {
                rightGridIndex = index;
            }
        }

        MirrorGridIndex dstGridIndex(final MirrorDirection direction) {
            return direction == MirrorDirection.LEFT_TO_RIGHT ? rightGridIndex : leftGridIndex;
        }

        void setDstGridIndex(final MirrorDirection direction, final MirrorGridIndex index) {
            if (direction == MirrorDirection.LEFT_TO_RIGHT) {
                rightGridIndex = index;
            } else {
                leftGridIndex = index;
            }
        }
    }

    private record DirectedParamMapping(
            String srcParamGuidStr,
            Object dstParamGuidObj,
            String dstParamGuidStr,
            float srcMin,
            float srcMax,
            float dstMin,
            float dstMax,
            boolean invert,
            boolean ignored) {}
}
