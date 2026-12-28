package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.mesh.MeshMirrorGeometry;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceBridge;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredResult;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncResult;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import java.lang.invoke.MethodHandle;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
    private final MirrorPoseAndParamSupport poseParam;
    private final MirrorFormSyncHelper formSync;
    private final MirrorDuplicateHelper duplicateHelper;
    private volatile Runnable suppressionEnter = () -> {};
    private volatile Runnable suppressionExit = () -> {};

    NativeMirrorOperations(final CubismMirrorHostHandles handles) {
        this(handles, () -> null);
    }

    NativeMirrorOperations(
            final CubismMirrorHostHandles handles, final Supplier<EditorAuthoringWriter> authoringWriter) {
        this.handles = Objects.requireNonNull(handles, "handles");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        this.poseParam = new MirrorPoseAndParamSupport(this.handles, this);
        this.formSync = new MirrorFormSyncHelper(this.handles, this, this.poseParam);
        this.duplicateHelper = new MirrorDuplicateHelper(this.handles, this, this.poseParam, this.formSync);
    }

    MirrorDuplicateHelper duplicateHelper() {
        return duplicateHelper;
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
            return poseParam.readAllParameters(modelSource);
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
            return poseParam.readBoundParameters(modelSource, obj);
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
                    final float[] leftCanvas = poseParam.canvasBasePositions(modelSource, left);
                    final float[] rightCanvas = poseParam.canvasBasePositions(modelSource, right);
                    final int[] leftIdx = (int[]) handles.artMeshGetIndices.invokeExact(left);
                    final int[] rightIdx = (int[]) handles.artMeshGetIndices.invokeExact(right);
                    yield MirrorTopologyValidator.validateArtMesh(
                            leftCanvas, leftIdx, rightCanvas, rightIdx, axis, canvasCenter[0], canvasCenter[1]);
                }
                case WARP_DEFORMER -> {
                    final int leftRow = (int) handles.warpGetRow.invokeExact(left);
                    final int leftCol = (int) handles.warpGetCol.invokeExact(left);
                    final boolean leftQuad = (boolean) handles.warpIsQuadTransform.invokeExact(left);
                    final float[] leftCanvas = poseParam.canvasBasePositions(modelSource, left);
                    final int rightRow = (int) handles.warpGetRow.invokeExact(right);
                    final int rightCol = (int) handles.warpGetCol.invokeExact(right);
                    final boolean rightQuad = (boolean) handles.warpIsQuadTransform.invokeExact(right);
                    final float[] rightCanvas = poseParam.canvasBasePositions(modelSource, right);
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
                                outcome.set(duplicateHelper.executeDuplicateMirrored(
                                        request, modelSource, sourceA, kind, groupUndo));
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
                final DuplicateMirroredResult result = duplicateHelper.executeDuplicateMirrored(
                        request, modelSource, sourceA, kind, groupUndo, createdParams);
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
        final List<MirrorParameterRule> mergedRules =
                MirrorPoseAndParamSupport.mergeRules(definition.parameterRules(), addedRules);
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
        final float[] canvasA = poseParam.canvasBasePositions(modelSource, objA);
        final float[] canvasB = poseParam.canvasBasePositions(modelSource, objB);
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
                ancestors.addAll(poseParam.collectAncestorBoundParamGuids(modelSource, left, objects));
                ancestors.addAll(poseParam.collectAncestorBoundParamGuids(modelSource, right, objects));
            }
        }
        final ParameterIndex paramIndex =
                ancestors.isEmpty() ? null : poseParam.resolveParameterIndex(modelSource, sessionCache);
        final Map<String, Float> defaults = poseParam.defaultPoseForParams(modelSource, ancestors, paramIndex);
        final MirrorPoseAndParamSupport.PoseEvaluator pose =
                poseParam.preparePoseEvaluator(modelSource, null, null, defaults, Map.of(), ancestors, Set.of());
        final Map<String, RelationBasis> bases = new HashMap<>();
        final float[] center = handles.canvasCenter(modelSource);
        try {
            pose.applySrcOverridesIfPresent();
            final Object model = handles.modelSourceGetCurrentInstance.invokeExact(modelSource);
            for (final MirrorRelationDefinition relation : relations) {
                final Object left = objects.get(relation.leftGuid());
                final Object right = objects.get(relation.rightGuid());
                if (left != null && right != null) {
                    final float[] a = handles.toCanvasPoints(
                            poseParam.resolveParentTransform(model, left), poseParam.localBasePositions(left));
                    final float[] b = handles.toCanvasPoints(
                            poseParam.resolveParentTransform(model, right), poseParam.localBasePositions(right));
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

    float readBaseRotationFormAngle(final Object obj, final MirrorObjectKind kind) {
        if (kind != MirrorObjectKind.ROTATION_DEFORMER || obj == null) {
            return 0.0f;
        }
        try {
            final Object form = poseParam.resolveBaseKeyform(obj);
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
            final List<MirrorParameterRule> addedRules)
            throws Throwable {
        return formSync.reconcileGridAndForms(
                modelSource, definition, srcObj, dstObj, direction, basis, groupUndo, addedRules);
    }

    SyncCounts reconcileGridAndForms(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final MirrorDirection direction,
            final RelationBasis basis,
            final Object groupUndo,
            final List<MirrorParameterRule> addedRules,
            final SessionSyncCache sessionCache)
            throws Throwable {
        return formSync.reconcileGridAndForms(
                modelSource, definition, srcObj, dstObj, direction, basis, groupUndo, addedRules, sessionCache);
    }

    boolean syncEditedFormFast(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final MirrorDirection direction,
            final RelationBasis basis) {
        return formSync.syncEditedFormFast(modelSource, definition, srcObj, dstObj, srcForm, direction, basis);
    }

    boolean syncEditedFormFast(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final MirrorDirection direction,
            final RelationBasis basis,
            final SessionSyncCache sessionCache) {
        return formSync.syncEditedFormFast(
                modelSource, definition, srcObj, dstObj, srcForm, direction, basis, sessionCache);
    }

    Object syncEditedFormFastReturningTarget(
            final Object modelSource,
            final MirrorRelationDefinition definition,
            final Object srcObj,
            final Object dstObj,
            final Object srcForm,
            final MirrorDirection direction,
            final RelationBasis basis,
            final SessionSyncCache sessionCache) {
        return formSync.syncEditedFormFastReturningTarget(
                modelSource, definition, srcObj, dstObj, srcForm, direction, basis, sessionCache);
    }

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
        formSync.mirrorSingleForm(
                modelSource, definition, srcObj, dstObj, srcForm, dstForm, direction, basis, srcPose, dstPose);
    }

    static Map<String, Float> computePoseOverrides(
            final Map<String, Float> targetPose,
            final Set<String> ancestorParams,
            final Map<String, Float> liveValues) {
        return MirrorPoseAndParamSupport.computePoseOverrides(targetPose, ancestorParams, liveValues);
    }

    ParameterIndex indexParameters(final Object modelSource) throws Throwable {
        return poseParam.indexParameters(modelSource);
    }

    MirrorBoundParameterInfo toParamInfo(final Object paramSource, final List<Float> keys) throws Throwable {
        return poseParam.toParamInfo(paramSource, keys);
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
    private void endEdit(final Object editMode, final boolean cancel) throws Throwable {
        final boolean committed = (boolean) handles.editModeEndEdit.invokeExact(editMode, cancel, (Object) null);
        if (!committed && !cancel) {
            // Host may return false when the active undo group recorded zero mutations.
        }
    }

    void appendUndo(final Object groupUndo, final Object undoable) throws Throwable {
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
        private final Map<String, MirrorPoseAndParamSupport.RelationSyncCache> relationCaches = new HashMap<>();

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

        MirrorPoseAndParamSupport.RelationSyncCache relationCache(final String relationId) {
            return relationCaches.computeIfAbsent(
                    relationId, ignored -> new MirrorPoseAndParamSupport.RelationSyncCache());
        }

        void invalidateRelation(final String relationId) {
            relationCaches.remove(relationId);
        }
    }
}
