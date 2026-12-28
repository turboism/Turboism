package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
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

/** Native Parameter Controller authoring and query bridge. */
public final class NativeParameterControllerBridge extends ParameterControllerReadSupport implements AutoCloseable {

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
    private static final String PREVIEW_BAKE_ACTION_NAME = "Turboism: Preview Bake Parameter Controllers";
    private static final String UPSERT_POINT_OPERATION_ID = "cubism.model.parameter-controller.upsert-point";
    private static final String UPSERT_POINT_ACTION_NAME = "Turboism: Upsert Parameter Controller Point";
    private static final String MOVE_POINT_OPERATION_ID = "cubism.model.parameter-controller.move-point";
    private static final String MOVE_POINT_ACTION_NAME = "Turboism: Move Parameter Controller Point";
    private static final String REMOVE_POINT_OPERATION_ID = "cubism.model.parameter-controller.remove-point";
    private static final String REMOVE_POINT_ACTION_NAME = "Turboism: Remove Parameter Controller Point";

    /**
     * Creates a new native parameter controller bridge bound to the given resolver.
     *
     * @param resolver verified member resolver
     */
    public NativeParameterControllerBridge(final VerifiedMemberResolver resolver) {
        super(resolver);
    }

    @Override
    NativeParameterControllerCallSites handles() {
        return super.handles();
    }

    /**
     * Checks whether the given native animation track supports Parameter Controllers.
     *
     * @param resolver verified member resolver
     * @param track native track object
     * @return {@code true} if the track is a Parameter Controller supported track
     */
    public static boolean isParamCtrlSupportedTrack(final VerifiedMemberResolver resolver, final Object track) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.isParamCtrlSupportedTrack(track);
        }
    }

    /**
     * Checks whether the given native animation track supports Parameter Controllers.
     *
     * @param track native track object
     * @return {@code true} if the track is a Parameter Controller supported track
     */
    public boolean isParamCtrlSupportedTrack(final Object track) {
        return super.readIsParamCtrlSupportedTrack(resolver, track);
    }

    /**
     * Performs list controllers on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelSource model source
     * @return list controllers result
     */
    public static List<ParameterControllerMarker> listControllers(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.listControllers(modelSource);
        }
    }

    /**
     * Performs list controllers on the active editor adapter.
     *
     * @param modelSource model source
     * @return list controllers result
     */
    public List<ParameterControllerMarker> listControllers(final Object modelSource) {
        return super.readListControllers(resolver, modelSource);
    }

    /**
     * Lists Parameter Controller markers for a specific animation track.
     *
     * @param resolver verified member resolver
     * @param track native animation track
     * @return immutable list of Parameter Controller markers
     */
    public static List<ParameterControllerMarker> listControllersForTrack(
            final VerifiedMemberResolver resolver, final Object track) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.listControllersForTrack(track);
        }
    }

    /**
     * Lists Parameter Controller markers for a specific animation track.
     *
     * @param track native animation track
     * @return immutable list of Parameter Controller markers
     */
    public List<ParameterControllerMarker> listControllersForTrack(final Object track) {
        return super.readListControllersForTrack(resolver, track);
    }

    /**
     * Performs list points on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelSource model source
     * @return list points result
     */
    public static List<ParameterControllerPoint> listPoints(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.listPoints(modelSource);
        }
    }

    /**
     * Performs list points on the active editor adapter.
     *
     * @param modelSource model source
     * @return list points result
     */
    public List<ParameterControllerPoint> listPoints(final Object modelSource) {
        return super.readListPoints(resolver, modelSource);
    }

    /**
     * Lists Parameter Controller points for a specific animation track.
     *
     * @param resolver verified member resolver
     * @param track native animation track
     * @return immutable list of Parameter Controller points
     */
    public static List<ParameterControllerPoint> listPointsForTrack(
            final VerifiedMemberResolver resolver, final Object track) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.listPointsForTrack(track);
        }
    }

    /**
     * Lists Parameter Controller points for a specific animation track.
     *
     * @param track native animation track
     * @return immutable list of Parameter Controller points
     */
    public List<ParameterControllerPoint> listPointsForTrack(final Object track) {
        return super.readListPointsForTrack(resolver, track);
    }

    /**
     * Performs preview bake on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @return preview bake result
     */
    public static ParameterControllers.PreviewBakeResult previewBake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.previewBake(modelGuard, authoringCoordinator, authoringRuntime, identity, modelSource, model);
        }
    }

    /**
     * Performs preview bake on the active editor adapter.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @return preview bake result
     */
    public ParameterControllers.PreviewBakeResult previewBake(
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model) {
        return super.readPreviewBake(
                resolver, modelGuard, authoringCoordinator, authoringRuntime, identity, modelSource, model);
    }

    /**
     * Runs Parameter Controllers preview bake for a specific animation scene.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @return preview bake result
     */
    public static ParameterControllers.PreviewBakeResult previewBakeForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model) {
        return previewBakeForScene(
                resolver, modelGuard, authoringCoordinator, authoringRuntime, identity, scene, model, null);
    }

    /**
     * Runs Parameter Controllers preview bake for a specific animation scene with an optional
     * post-bake callback invoked on the EDT before semantic commit notification when baking succeeds.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @param afterBakeSucceeded optional callback invoked on the EDT after a successful bake
     * @return preview bake result
     */
    public static ParameterControllers.PreviewBakeResult previewBakeForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final Runnable afterBakeSucceeded) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.previewBakeForScene(
                    modelGuard, authoringCoordinator, authoringRuntime, identity, scene, model, afterBakeSucceeded);
        }
    }

    /**
     * Runs Parameter Controllers preview bake for a specific animation scene.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @return preview bake result
     */
    public ParameterControllers.PreviewBakeResult previewBakeForScene(
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model) {
        return previewBakeForScene(modelGuard, authoringCoordinator, authoringRuntime, identity, scene, model, null);
    }

    /**
     * Runs Parameter Controllers preview bake for a specific animation scene with an optional
     * post-bake callback invoked on the EDT before semantic commit notification when baking succeeds.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @param afterBakeSucceeded optional callback invoked on the EDT after a successful bake
     * @return preview bake result
     */
    public ParameterControllers.PreviewBakeResult previewBakeForScene(
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final Runnable afterBakeSucceeded) {
        return super.readPreviewBakeForScene(
                resolver,
                modelGuard,
                authoringCoordinator,
                authoringRuntime,
                identity,
                scene,
                model,
                afterBakeSucceeded);
    }

    /**
     * Performs upsert point on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param spec spec
     * @return upsert point result
     */
    public static String upsertPoint(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.upsertPoint(modelGuard, authoringRuntime, identity, modelSource, model, spec);
        }
    }

    /**
     * Performs upsert point on the active editor adapter.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param spec spec
     * @return upsert point result
     */
    public String upsertPoint(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        Objects.requireNonNull(spec, "spec");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
        return EditorHostThread.dispatch(UPSERT_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            return upsertPointOnEdt(resolver, modelGuard, authoringRuntime, identity, st.track(), model, spec);
        });
    }

    /**
     * Creates or updates a Parameter Controller point on a specific animation track.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param track native animation track
     * @param model native model object
     * @param spec point specification
     * @return GUID of the created or updated point
     */
    public static String upsertPointForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.upsertPointForTrack(modelGuard, authoringRuntime, identity, track, model, spec);
        }
    }

    /**
     * Creates or updates a Parameter Controller point on a specific animation track.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param track native animation track
     * @param model native model object
     * @param spec point specification
     * @return GUID of the created or updated point
     */
    public String upsertPointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        Objects.requireNonNull(track, "track");
        Objects.requireNonNull(spec, "spec");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
        return EditorHostThread.dispatch(UPSERT_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            return upsertPointOnEdt(resolver, modelGuard, authoringRuntime, identity, track, model, spec);
        });
    }

    private String upsertPointOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object existing = spec.pointGuid() == null ? null : findPointByGuid(resolver, groupSet, spec.pointGuid());
        if (spec.pointGuid() != null && existing == null) {
            throw new NoSuchElementException("Parameter controller point not found: " + spec.pointGuid());
        }
        if (existing != null) {
            requireMatchingPointKind(resolver, existing, spec.kind());
        }
        final String[] resultGuid = new String[1];
        final String subjectId = identity + ":parameter-controller-point:"
                + (spec.pointGuid() != null ? spec.pointGuid() : spec.kind().name());
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(UPSERT_POINT_OPERATION_ID, UPSERT_POINT_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(UPSERT_POINT_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            final Object point;
                            if (existing != null) {
                                point = existing;
                                authoringRuntime.admitSimpleUndo(edit, transactionLabel, point, () -> {});
                                applyPointSpecToHostPoint(resolver, point, spec);
                            } else {
                                point = createHostPoint(resolver, spec);
                                admitUndoIfPresent(
                                        resolver,
                                        edit,
                                        handles().paramCtrlGroupSetAddPoint().invoke(groupSet, point),
                                        transactionLabel);
                            }
                            resultGuid[0] = guidValue(
                                    resolver, handles().paramCtrlPointGuid().invoke(point));
                            handles().paramCtrlGroupSetSetDirty().invoke(groupSet);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() ->
                                resultGuid[0] != null && findPointByGuid(resolver, groupSet, resultGuid[0]) != null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, UPSERT_POINT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
        return resultGuid[0];
    }

    /**
     * Performs move point on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param pointGuid point guid
     * @param position position
     */
    public static void movePoint(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.movePoint(modelGuard, authoringRuntime, identity, modelSource, model, pointGuid, position);
        }
    }

    /**
     * Performs move point on the active editor adapter.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param pointGuid point guid
     * @param position position
     */
    public void movePoint(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        validateMovePointArgs(pointGuid, position, authoringRuntime);
        EditorHostThread.dispatch(MOVE_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            movePointOnEdt(resolver, modelGuard, authoringRuntime, identity, st.track(), model, pointGuid, position);
            return null;
        });
    }

    /**
     * Moves an existing Parameter Controller point on a specific animation track.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param track native animation track
     * @param model native model object
     * @param pointGuid point GUID
     * @param position target point position
     */
    public static void movePointForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.movePointForTrack(modelGuard, authoringRuntime, identity, track, model, pointGuid, position);
        }
    }

    /**
     * Moves an existing Parameter Controller point on a specific animation track.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param track native animation track
     * @param model native model object
     * @param pointGuid point GUID
     * @param position target point position
     */
    public void movePointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        Objects.requireNonNull(track, "track");
        validateMovePointArgs(pointGuid, position, authoringRuntime);
        EditorHostThread.dispatch(MOVE_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            movePointOnEdt(resolver, modelGuard, authoringRuntime, identity, track, model, pointGuid, position);
            return null;
        });
    }

    private void validateMovePointArgs(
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

    private void movePointOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object existing = findPointByGuid(resolver, groupSet, pointGuid);
        if (existing == null) {
            throw new NoSuchElementException("Parameter controller point not found: " + pointGuid);
        }
        final boolean isArtMesh = handles().artMeshParamCtrlPointClass().isInstance(existing);
        final boolean isInstantDrag =
                !isArtMesh && handles().instantDragEditPointClass().isInstance(existing);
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
        final String subjectId = identity + ":parameter-controller-point:" + pointGuid;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(MOVE_POINT_OPERATION_ID, MOVE_POINT_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(MOVE_POINT_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            authoringRuntime.admitSimpleUndo(edit, transactionLabel, existing, () -> {});
                            if (isArtMesh) {
                                if (position.drawableId() != null) {
                                    final Object drawableIdObj =
                                            handles().drawableIdCreate().construct(position.drawableId());
                                    handles()
                                            .artMeshParamCtrlPointSetOwnerArtMeshId()
                                            .invoke(existing, drawableIdObj);
                                }
                                if (position.triangle() != null) {
                                    final Object triObj = createHostTriangle(resolver, position.triangle());
                                    handles().artMeshParamCtrlPointSetTriangle().invoke(existing, triObj);
                                }
                                if (position.canvasPosition() != null) {
                                    final Object recovery = handles()
                                            .artMeshParamCtrlPointRecoveryPoint()
                                            .invoke(existing);
                                    if (recovery != null) {
                                        handles()
                                                .vector2Set()
                                                .invoke(
                                                        recovery,
                                                        Float.valueOf(position.canvasPosition()
                                                                .x()),
                                                        Float.valueOf(position.canvasPosition()
                                                                .y()));
                                    }
                                }
                            } else {
                                final Object canvasPos = handles()
                                        .instantDragEditPointCanvasPos()
                                        .invoke(existing);
                                if (canvasPos != null) {
                                    handles()
                                            .vector2Set()
                                            .invoke(
                                                    canvasPos,
                                                    Float.valueOf(position.canvasPosition()
                                                            .x()),
                                                    Float.valueOf(position.canvasPosition()
                                                            .y()));
                                }
                            }
                            handles().paramCtrlGroupSetSetDirty().invoke(groupSet);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> verifyPointMoved(resolver, groupSet, pointGuid, position))
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, MOVE_POINT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    /**
     * Performs remove point on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param pointGuid point guid
     */
    public static void removePoint(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.removePoint(modelGuard, authoringRuntime, identity, modelSource, model, pointGuid);
        }
    }

    /**
     * Performs remove point on the active editor adapter.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param pointGuid point guid
     */
    public void removePoint(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid) {
        validateRemovePointArgs(pointGuid, authoringRuntime);
        EditorHostThread.dispatch(REMOVE_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            removePointOnEdt(resolver, modelGuard, authoringRuntime, identity, st.track(), model, pointGuid);
            return null;
        });
    }

    /**
     * Removes an unreferenced Parameter Controller point from a specific animation track.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param track native animation track
     * @param model native model object
     * @param pointGuid point GUID to remove
     */
    public static void removePointForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.removePointForTrack(modelGuard, authoringRuntime, identity, track, model, pointGuid);
        }
    }

    /**
     * Removes an unreferenced Parameter Controller point from a specific animation track.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param track native animation track
     * @param model native model object
     * @param pointGuid point GUID to remove
     */
    public void removePointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid) {
        Objects.requireNonNull(track, "track");
        validateRemovePointArgs(pointGuid, authoringRuntime);
        EditorHostThread.dispatch(REMOVE_POINT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            removePointOnEdt(resolver, modelGuard, authoringRuntime, identity, track, model, pointGuid);
            return null;
        });
    }

    private void validateRemovePointArgs(final String pointGuid, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(pointGuid, "pointGuid");
        if (pointGuid.isBlank()) {
            throw new IllegalArgumentException("pointGuid must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller point authoring requires a verified authoring transaction runtime.");
        }
    }

    private void removePointOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object existing = findPointByGuid(resolver, groupSet, pointGuid);
        if (existing == null) {
            throw new NoSuchElementException("Parameter controller point not found: " + pointGuid);
        }
        final String referencingMarker = findReferencingMarkerGuid(resolver, groupSet, pointGuid);
        if (referencingMarker != null) {
            throw new IllegalStateException("Cannot remove Parameter Controller point '"
                    + pointGuid
                    + "' because it is still referenced by controller '"
                    + referencingMarker
                    + "'.");
        }
        final String subjectId = identity + ":parameter-controller-point:" + pointGuid;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(REMOVE_POINT_OPERATION_ID, REMOVE_POINT_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(REMOVE_POINT_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            admitUndoIfPresent(
                                    resolver,
                                    edit,
                                    handles().paramCtrlGroupSetRemovePoint().invoke(groupSet, existing),
                                    transactionLabel);
                            handles().paramCtrlGroupSetSetDirty().invoke(groupSet);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> findPointByGuid(resolver, groupSet, pointGuid) == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_POINT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    /**
     * Performs export json on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelSource model source
     * @return export json result
     */
    public static String exportJson(final VerifiedMemberResolver resolver, final Object modelSource) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.exportJson(modelSource);
        }
    }

    /**
     * Performs export json on the active editor adapter.
     *
     * @param modelSource model source
     * @return export json result
     */
    public String exportJson(final Object modelSource) {
        final Object track = requireModelTrack(resolver, modelSource);
        return exportJsonForTrack(resolver, track);
    }

    /**
     * Exports Parameter Controllers JSON for a specific animation track.
     *
     * @param resolver verified member resolver
     * @param track native animation track
     * @return serialized JSON string
     */
    public static String exportJsonForTrack(final VerifiedMemberResolver resolver, final Object track) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.exportJsonForTrack(track);
        }
    }

    /**
     * Exports Parameter Controllers JSON for a specific animation track.
     *
     * @param track native animation track
     * @return serialized JSON string
     */
    public String exportJsonForTrack(final Object track) {
        return super.readExportJsonForTrack(resolver, track);
    }

    /**
     * Performs upsert controller on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param spec spec
     */
    public static void upsertController(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.upsertController(modelGuard, authoringRuntime, identity, modelSource, model, spec);
        }
    }

    /**
     * Performs upsert controller on the active editor adapter.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param spec spec
     */
    public void upsertController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        validateUpsertControllerArgs(resolver, authoringRuntime, spec);
        EditorHostThread.dispatch(UPSERT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            upsertControllerOnEdt(
                    resolver, modelGuard, authoringRuntime, identity, st.scene(), st.track(), model, spec);
            return null;
        });
    }

    /**
     * Creates or updates a Parameter Controller marker on a specific animation track.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param track native animation track
     * @param model native model object
     * @param spec controller specification
     */
    public static void upsertControllerForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.upsertControllerForTrack(modelGuard, authoringRuntime, identity, scene, track, model, spec);
        }
    }

    /**
     * Creates or updates a Parameter Controller marker on a specific animation track.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param track native animation track
     * @param model native model object
     * @param spec controller specification
     */
    public void upsertControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        validateUpsertControllerArgs(resolver, authoringRuntime, spec);
        EditorHostThread.dispatch(UPSERT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            upsertControllerOnEdt(resolver, modelGuard, authoringRuntime, identity, scene, track, model, spec);
            return null;
        });
    }

    private void validateUpsertControllerArgs(
            final VerifiedMemberResolver resolver,
            final PhysicsAuthoringRuntime authoringRuntime,
            final ParameterControllers.ControllerSpec spec) {
        Objects.requireNonNull(spec, "spec");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
        if (spec.selectLock() != null && !supportsSelectLock(resolver)) {
            throw new UnsupportedOperationException(
                    "Parameter Controller selectLock requires Cubism Editor 5.3+ verified selectors.");
        }
    }

    private void upsertControllerOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object existing =
                spec.controllerGuid() == null ? null : findMarkerByGuid(resolver, groupSet, spec.controllerGuid());
        if (spec.controllerGuid() != null && existing == null) {
            throw new NoSuchElementException("Parameter controller marker not found: " + spec.controllerGuid());
        }
        final Object targetMarker = spec.targetTracking() == null
                ? null
                : resolveTargetMarkerInScene(
                        resolver,
                        scene,
                        track,
                        spec.targetTracking().targetControllerGuid(),
                        spec.targetTracking().targetTrackGuid());
        if (targetMarker != null) {
            final ParameterControllerKind ownerKind = existing != null ? markerKind(resolver, existing) : spec.kind();
            final ParameterControllerKind targetKind = markerKind(resolver, targetMarker);
            resolveAssessorMode(ownerKind, targetKind, spec.targetTracking().mode());
        }
        final List<Object> preResolvedPoints = new ArrayList<>();
        for (final String pointGuid : spec.pointGuids()) {
            final Object pt = findPointByGuid(resolver, groupSet, pointGuid);
            if (pt == null) {
                throw new NoSuchElementException("Parameter controller point not found: " + pointGuid);
            }
            preResolvedPoints.add(pt);
        }
        for (final ParameterControllers.PointSpec inlinePoint : spec.points()) {
            if (inlinePoint.pointGuid() != null) {
                final Object pt = findPointByGuid(resolver, groupSet, inlinePoint.pointGuid());
                if (pt == null) {
                    throw new NoSuchElementException(
                            "Parameter controller point not found: " + inlinePoint.pointGuid());
                }
                requireMatchingPointKind(resolver, pt, inlinePoint.kind());
            }
        }
        final Object[] activeMarker = new Object[1];
        final String[] resultGuid = new String[1];
        final String subjectId = identity + ":parameter-controller:"
                + (spec.controllerGuid() != null ? spec.controllerGuid() : spec.name());

        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(UPSERT_OPERATION_ID, UPSERT_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(UPSERT_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            final List<Object> boundPoints = new ArrayList<>(preResolvedPoints);
                            if (!spec.points().isEmpty()) {
                                for (final ParameterControllers.PointSpec inlinePoint : spec.points()) {
                                    if (inlinePoint.pointGuid() != null) {
                                        final Object existingPt =
                                                findPointByGuid(resolver, groupSet, inlinePoint.pointGuid());
                                        authoringRuntime.admitSimpleUndo(edit, transactionLabel, existingPt, () -> {});
                                        applyPointSpecToHostPoint(resolver, existingPt, inlinePoint);
                                        boundPoints.add(existingPt);
                                    } else {
                                        final Object createdPt = createHostPoint(resolver, inlinePoint);
                                        admitUndoIfPresent(
                                                resolver,
                                                edit,
                                                handles()
                                                        .paramCtrlGroupSetAddPoint()
                                                        .invoke(groupSet, createdPt),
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
                                    applyMarkerPointBindings(resolver, marker, spec.kind(), boundPoints);
                                }
                            } else {
                                if (!boundPoints.isEmpty()) {
                                    final Object trackGuid =
                                            handles().trackSourceGuid().invoke(track);
                                    marker = spec.kind() == ParameterControllerKind.DIRECTION
                                            ? handles()
                                                    .paramCtrlLineMarkerCreateWithPoints()
                                                    .construct(
                                                            trackGuid,
                                                            boundPoints.get(0),
                                                            boundPoints.get(1),
                                                            spec.name())
                                            : handles()
                                                    .paramCtrlSingleMarkerCreateWithPoint()
                                                    .construct(trackGuid, boundPoints.get(0), spec.name());
                                } else {
                                    marker = spec.kind() == ParameterControllerKind.DIRECTION
                                            ? handles()
                                                    .paramCtrlLineMarkerCreate()
                                                    .construct()
                                            : handles()
                                                    .paramCtrlSingleMarkerCreate()
                                                    .construct();
                                }
                                addMarkerAndAttrs(resolver, edit, track, groupSet, marker, transactionLabel);
                            }
                            activeMarker[0] = marker;
                            resultGuid[0] = guidValue(
                                    resolver, handles().paramCtrlMarkerGuid().invoke(marker));

                            handles().paramCtrlMarkerSetName().invoke(marker, spec.name());
                            admitUndoIfPresent(
                                    resolver,
                                    edit,
                                    handles()
                                            .paramCtrlMarkerSetStandAlone()
                                            .invoke(marker, Boolean.valueOf(spec.standAlone())),
                                    transactionLabel);

                            reconcileControlParameters(
                                    resolver, edit, marker, spec.controlParameterIds(), transactionLabel);

                            final Object assessor =
                                    buildTargetAssessor(resolver, marker, targetMarker, spec.targetTracking());
                            admitUndoIfPresent(
                                    resolver,
                                    edit,
                                    handles().paramCtrlMarkerSetTargetAssessor().invoke(marker, assessor),
                                    transactionLabel);

                            if (spec.pointColor() != null) {
                                applyPointColor(
                                        resolver,
                                        edit,
                                        authoringRuntime,
                                        marker,
                                        spec.pointColor(),
                                        existing != null,
                                        transactionLabel);
                            }
                            if (spec.selectLock() != null) {
                                handles().paramCtrlMarkerSetSelectLock().invoke(marker, spec.selectLock());
                            }

                            if (spec.targetTracking() != null && resultGuid[0] != null) {
                                applyWeightAttribute(
                                        resolver,
                                        edit,
                                        track,
                                        resultGuid[0],
                                        spec.targetTracking().weight(),
                                        transactionLabel);
                            }
                            if (!boundPoints.isEmpty()) {
                                handles().paramCtrlGroupSetSetDirty().invoke(groupSet);
                            }
                            refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() ->
                                resultGuid[0] != null && findMarkerByGuid(resolver, groupSet, resultGuid[0]) != null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, UPSERT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    /**
     * Performs remove controller on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param markerId marker id
     */
    public static void removeController(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String markerId) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.removeController(modelGuard, authoringRuntime, identity, modelSource, model, markerId);
        }
    }

    /**
     * Performs remove controller on the active editor adapter.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param markerId marker id
     */
    public void removeController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String markerId) {
        validateRemoveControllerArgs(markerId, authoringRuntime);
        EditorHostThread.dispatch(REMOVE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            removeControllerOnEdt(
                    resolver, modelGuard, authoringRuntime, identity, st.scene(), st.track(), model, markerId);
            return null;
        });
    }

    /**
     * Removes a Parameter Controller marker from a specific animation track.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param track native animation track
     * @param model native model object
     * @param markerId marker GUID to remove
     */
    public static void removeControllerForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String markerId) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.removeControllerForTrack(modelGuard, authoringRuntime, identity, scene, track, model, markerId);
        }
    }

    /**
     * Removes a Parameter Controller marker from a specific animation track.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param track native animation track
     * @param model native model object
     * @param markerId marker GUID to remove
     */
    public void removeControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String markerId) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        validateRemoveControllerArgs(markerId, authoringRuntime);
        EditorHostThread.dispatch(REMOVE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            removeControllerOnEdt(resolver, modelGuard, authoringRuntime, identity, scene, track, model, markerId);
            return null;
        });
    }

    private void validateRemoveControllerArgs(final String markerId, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(markerId, "markerId");
        if (markerId.isBlank()) {
            throw new IllegalArgumentException("markerId must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    private void removeControllerOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String markerId) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object existing = findMarkerByGuid(resolver, groupSet, markerId);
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
                            removeMarkerAndAttrs(resolver, edit, track, groupSet, existing, transactionLabel);
                            refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> findMarkerByGuid(resolver, groupSet, markerId) == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    /**
     * Performs import json on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param json json
     */
    public static void importJson(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String json) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.importJson(modelGuard, authoringRuntime, identity, modelSource, model, json);
        }
    }

    /**
     * Performs import json on the active editor adapter.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param json json
     */
    public void importJson(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String json) {
        validateImportJsonArgs(json, authoringRuntime);
        EditorHostThread.dispatch(IMPORT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final Object track = requireModelTrack(resolver, modelSource);
            importJsonOnEdt(resolver, modelGuard, authoringRuntime, identity, track, model, json);
            return null;
        });
    }

    /**
     * Imports Parameter Controllers JSON into a specific animation track.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param track native animation track
     * @param model native model object
     * @param json serialized JSON payload
     */
    public static void importJsonForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String json) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.importJsonForTrack(modelGuard, authoringRuntime, identity, track, model, json);
        }
    }

    /**
     * Imports Parameter Controllers JSON into a specific animation track.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param track native animation track
     * @param model native model object
     * @param json serialized JSON payload
     */
    public void importJsonForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String json) {
        Objects.requireNonNull(track, "track");
        validateImportJsonArgs(json, authoringRuntime);
        EditorHostThread.dispatch(IMPORT_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            importJsonOnEdt(resolver, modelGuard, authoringRuntime, identity, track, model, json);
            return null;
        });
    }

    private void validateImportJsonArgs(final String json, final PhysicsAuthoringRuntime authoringRuntime) {
        Objects.requireNonNull(json, "json");
        if (json.isBlank()) {
            throw new IllegalArgumentException("Parameter controller JSON must not be blank.");
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Parameter Controller authoring requires a verified authoring transaction runtime.");
        }
    }

    private void importJsonOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String json) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object companion = handles().paramCtrlJsonSerializerCompanion().readStatic();
        if (companion == null) {
            throw new IllegalStateException("Editor parameter controller JSON importer companion is unavailable.");
        }
        final List<String> beforeMarkerSignatures = markerSignatures(resolver, groupSet);
        final boolean[] undoReturned = new boolean[1];
        final String subjectId = identity + ":parameter-controller:import";
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(IMPORT_OPERATION_ID, IMPORT_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(IMPORT_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            final Object importUndo = invokeHeadlessImport(resolver, companion, groupSet, json);
                            undoReturned[0] = importUndo != null;
                            admitUndoIfPresent(resolver, edit, importUndo, transactionLabel);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() ->
                                verifyImportApplied(resolver, groupSet, beforeMarkerSignatures, json, undoReturned[0]))
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, IMPORT_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }

    /**
     * Performs convert to line controller on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param startControllerGuid start controller guid
     * @param endControllerGuid end controller guid
     * @return convert to line controller result
     */
    public static String convertToLineController(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.convertToLineController(
                    modelGuard, authoringRuntime, identity, modelSource, model, startControllerGuid, endControllerGuid);
        }
    }

    /**
     * Performs convert to line controller on the active editor adapter.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param startControllerGuid start controller guid
     * @param endControllerGuid end controller guid
     * @return convert to line controller result
     */
    public String convertToLineController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        validateConvertToLineArgs(startControllerGuid, endControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(CONVERT_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            return convertToLineControllerOnEdt(
                    resolver,
                    modelGuard,
                    authoringRuntime,
                    identity,
                    st.scene(),
                    st.track(),
                    model,
                    startControllerGuid,
                    endControllerGuid);
        });
    }

    /**
     * Converts two single-point controllers on a specific animation track into a line controller.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param track native animation track
     * @param model native model object
     * @param startControllerGuid start controller GUID
     * @param endControllerGuid end controller GUID
     * @return GUID of the created line controller
     */
    public static String convertToLineControllerForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.convertToLineControllerForTrack(
                    modelGuard,
                    authoringRuntime,
                    identity,
                    scene,
                    track,
                    model,
                    startControllerGuid,
                    endControllerGuid);
        }
    }

    /**
     * Converts two single-point controllers on a specific animation track into a line controller.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param track native animation track
     * @param model native model object
     * @param startControllerGuid start controller GUID
     * @param endControllerGuid end controller GUID
     * @return GUID of the created line controller
     */
    public String convertToLineControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        validateConvertToLineArgs(startControllerGuid, endControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(CONVERT_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            return convertToLineControllerOnEdt(
                    resolver,
                    modelGuard,
                    authoringRuntime,
                    identity,
                    scene,
                    track,
                    model,
                    startControllerGuid,
                    endControllerGuid);
        });
    }

    private void validateConvertToLineArgs(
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

    private String convertToLineControllerOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object startMarker = findMarkerByGuid(resolver, groupSet, startControllerGuid);
        if (startMarker == null) {
            throw new NoSuchElementException("Start parameter controller marker not found: " + startControllerGuid);
        }
        final Object endMarker = findMarkerByGuid(resolver, groupSet, endControllerGuid);
        if (endMarker == null) {
            throw new NoSuchElementException("End parameter controller marker not found: " + endControllerGuid);
        }
        if (!handles().paramCtrlSingleMarkerClass().isInstance(startMarker)
                || !handles().paramCtrlSingleMarkerClass().isInstance(endMarker)) {
            throw new IllegalArgumentException(
                    "Converting to a line controller requires two SINGLE_POINT controllers.");
        }
        final Object trackGuid = handles().paramCtrlMarkerTrackGuid().invoke(startMarker);
        final Object startPointGuid = handles().paramCtrlSingleMarkerPointGuid().invoke(startMarker);
        final Object endPointGuid = handles().paramCtrlSingleMarkerPointGuid().invoke(endMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint =
                endPointGuid == null ? null : handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException(
                    "Unable to resolve native start/end controller points for line conversion.");
        }
        final String name = stringOrEmpty(handles().paramCtrlMarkerName().invoke(startMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(handles().paramCtrlMarkerStandAlone().invoke(startMarker));
        final Set<ParameterId> mergedParams = new LinkedHashSet<>(readControlParamIds(resolver, startMarker));
        mergedParams.addAll(readControlParamIds(resolver, endMarker));
        final List<ParameterId> desiredParams = List.copyOf(mergedParams);

        final String[] createdGuid = new String[1];
        final String subjectId =
                identity + ":parameter-controller:convert-to-line:" + startControllerGuid + ":" + endControllerGuid;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(CONVERT_LINE_OPERATION_ID, CONVERT_LINE_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(CONVERT_LINE_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            final Object lineMarker = handles()
                                    .paramCtrlLineMarkerCreateWithPoints()
                                    .construct(trackGuid, startPoint, endPoint, name);
                            removeMarkerAndAttrs(resolver, edit, track, groupSet, startMarker, transactionLabel);
                            removeMarkerAndAttrs(resolver, edit, track, groupSet, endMarker, transactionLabel);
                            addMarkerAndAttrs(resolver, edit, track, groupSet, lineMarker, transactionLabel);
                            admitUndoIfPresent(
                                    resolver,
                                    edit,
                                    handles()
                                            .paramCtrlMarkerSetStandAlone()
                                            .invoke(lineMarker, Boolean.valueOf(standAlone)),
                                    transactionLabel);
                            reconcileControlParameters(resolver, edit, lineMarker, desiredParams, transactionLabel);
                            refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                            createdGuid[0] = guidValue(
                                    resolver, handles().paramCtrlMarkerGuid().invoke(lineMarker));
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> createdGuid[0] != null
                                && findMarkerByGuid(resolver, groupSet, createdGuid[0]) != null
                                && findMarkerByGuid(resolver, groupSet, startControllerGuid) == null
                                && findMarkerByGuid(resolver, groupSet, endControllerGuid) == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, CONVERT_LINE_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
        return createdGuid[0];
    }

    /**
     * Performs split line controller on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param lineControllerGuid line controller guid
     * @return split line controller result
     */
    public static List<String> splitLineController(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.splitLineController(
                    modelGuard, authoringRuntime, identity, modelSource, model, lineControllerGuid);
        }
    }

    /**
     * Performs split line controller on the active editor adapter.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param lineControllerGuid line controller guid
     * @return split line controller result
     */
    public List<String> splitLineController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(SPLIT_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            return splitLineControllerOnEdt(
                    resolver,
                    modelGuard,
                    authoringRuntime,
                    identity,
                    st.scene(),
                    st.track(),
                    model,
                    lineControllerGuid);
        });
    }

    /**
     * Splits a line controller on a specific animation track into two single-point controllers.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param track native animation track
     * @param model native model object
     * @param lineControllerGuid line controller GUID
     * @return two-element list of created single-point controller GUIDs
     */
    public static List<String> splitLineControllerForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.splitLineControllerForTrack(
                    modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid);
        }
    }

    /**
     * Splits a line controller on a specific animation track into two single-point controllers.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param track native animation track
     * @param model native model object
     * @param lineControllerGuid line controller GUID
     * @return two-element list of created single-point controller GUIDs
     */
    public List<String> splitLineControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(SPLIT_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            return splitLineControllerOnEdt(
                    resolver, modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid);
        });
    }

    private void validateLineControllerGuidArgs(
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

    private List<String> splitLineControllerOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object lineMarker = findMarkerByGuid(resolver, groupSet, lineControllerGuid);
        if (lineMarker == null) {
            throw new NoSuchElementException("Line parameter controller marker not found: " + lineControllerGuid);
        }
        if (!handles().paramCtrlLineMarkerClass().isInstance(lineMarker)) {
            throw new IllegalArgumentException(
                    "Splitting requires a DIRECTION (line) parameter controller: " + lineControllerGuid);
        }
        final Object trackGuid = handles().paramCtrlMarkerTrackGuid().invoke(lineMarker);
        final Object startPointGuid =
                handles().paramCtrlLineMarkerStartPointGuid().invoke(lineMarker);
        final Object endPointGuid = handles().paramCtrlLineMarkerEndPointGuid().invoke(lineMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint =
                endPointGuid == null ? null : handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException("Unable to resolve native start/end points for line controller split.");
        }
        final String baseName = stringOrEmpty(handles().paramCtrlMarkerName().invoke(lineMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(handles().paramCtrlMarkerStandAlone().invoke(lineMarker));
        final List<ParameterId> controlParams = readControlParamIds(resolver, lineMarker);

        final String[] createdGuids = new String[2];
        final String subjectId = identity + ":parameter-controller:split-line:" + lineControllerGuid;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(SPLIT_LINE_OPERATION_ID, SPLIT_LINE_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(SPLIT_LINE_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            final Object startSingle = handles()
                                    .paramCtrlSingleMarkerCreateWithPoint()
                                    .construct(trackGuid, startPoint, baseName);
                            final Object endSingle = handles()
                                    .paramCtrlSingleMarkerCreateWithPoint()
                                    .construct(trackGuid, endPoint, baseName);
                            removeMarkerAndAttrs(resolver, edit, track, groupSet, lineMarker, transactionLabel);
                            addMarkerAndAttrs(resolver, edit, track, groupSet, startSingle, transactionLabel);
                            addMarkerAndAttrs(resolver, edit, track, groupSet, endSingle, transactionLabel);
                            admitUndoIfPresent(
                                    resolver,
                                    edit,
                                    handles()
                                            .paramCtrlMarkerSetStandAlone()
                                            .invoke(startSingle, Boolean.valueOf(standAlone)),
                                    transactionLabel);
                            reconcileControlParameters(resolver, edit, startSingle, controlParams, transactionLabel);
                            refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                            createdGuids[0] = guidValue(
                                    resolver, handles().paramCtrlMarkerGuid().invoke(startSingle));
                            createdGuids[1] = guidValue(
                                    resolver, handles().paramCtrlMarkerGuid().invoke(endSingle));
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> createdGuids[0] != null
                                && createdGuids[1] != null
                                && findMarkerByGuid(resolver, groupSet, createdGuids[0]) != null
                                && findMarkerByGuid(resolver, groupSet, createdGuids[1]) != null
                                && findMarkerByGuid(resolver, groupSet, lineControllerGuid) == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, SPLIT_LINE_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
        return List.of(createdGuids[0], createdGuids[1]);
    }

    /**
     * Performs reverse line controller direction on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param lineControllerGuid line controller guid
     * @return reverse line controller direction result
     */
    public static String reverseLineControllerDirection(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.reverseLineControllerDirection(
                    modelGuard, authoringRuntime, identity, modelSource, model, lineControllerGuid);
        }
    }

    /**
     * Performs reverse line controller direction on the active editor adapter.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param lineControllerGuid line controller guid
     * @return reverse line controller direction result
     */
    public String reverseLineControllerDirection(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(REVERSE_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            return reverseLineControllerDirectionOnEdt(
                    resolver,
                    modelGuard,
                    authoringRuntime,
                    identity,
                    st.scene(),
                    st.track(),
                    model,
                    lineControllerGuid);
        });
    }

    /**
     * Reverses a line controller's direction on a specific animation track.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param track native animation track
     * @param model native model object
     * @param lineControllerGuid line controller GUID
     * @return GUID of the replacement reversed line controller
     */
    public static String reverseLineControllerDirectionForTrack(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.reverseLineControllerDirectionForTrack(
                    modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid);
        }
    }

    /**
     * Reverses a line controller's direction on a specific animation track.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param track native animation track
     * @param model native model object
     * @param lineControllerGuid line controller GUID
     * @return GUID of the replacement reversed line controller
     */
    public String reverseLineControllerDirectionForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return EditorHostThread.dispatch(REVERSE_LINE_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            return reverseLineControllerDirectionOnEdt(
                    resolver, modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid);
        });
    }

    private String reverseLineControllerDirectionOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object lineMarker = findMarkerByGuid(resolver, groupSet, lineControllerGuid);
        if (lineMarker == null) {
            throw new NoSuchElementException("Line parameter controller marker not found: " + lineControllerGuid);
        }
        if (!handles().paramCtrlLineMarkerClass().isInstance(lineMarker)) {
            throw new IllegalArgumentException(
                    "Reversing direction requires a DIRECTION (line) parameter controller: " + lineControllerGuid);
        }
        final Object trackGuid = handles().paramCtrlMarkerTrackGuid().invoke(lineMarker);
        final Object startPointGuid =
                handles().paramCtrlLineMarkerStartPointGuid().invoke(lineMarker);
        final Object endPointGuid = handles().paramCtrlLineMarkerEndPointGuid().invoke(lineMarker);
        final Object startPoint = startPointGuid == null
                ? null
                : handles().paramCtrlGroupSetPoint().invoke(groupSet, startPointGuid);
        final Object endPoint =
                endPointGuid == null ? null : handles().paramCtrlGroupSetPoint().invoke(groupSet, endPointGuid);
        if (startPoint == null || endPoint == null) {
            throw new IllegalStateException("Unable to resolve native start/end points for line direction reversal.");
        }
        final String name = stringOrEmpty(handles().paramCtrlMarkerName().invoke(lineMarker));
        final boolean standAlone =
                Boolean.TRUE.equals(handles().paramCtrlMarkerStandAlone().invoke(lineMarker));
        final List<ParameterId> controlParams = readControlParamIds(resolver, lineMarker);
        final Optional<Color> pointColor = readPointColor(resolver, lineMarker);
        final boolean canSelectLock = supportsSelectLock(resolver);
        final Boolean selectLock = canSelectLock
                ? Boolean.valueOf(Boolean.TRUE.equals(
                        handles().paramCtrlMarkerSelectLock().invoke(lineMarker)))
                : null;
        final Map<String, Double> weights = readGroupWeights(resolver, track);
        final Object existingAssessor =
                handles().paramCtrlMarkerTargetAssessor().invoke(lineMarker);
        final ParameterControllerTargetTracking existingTracking =
                readTargetTracking(resolver, existingAssessor, resolveMarkerWeight(weights, lineControllerGuid));
        final Object targetMarker = existingTracking == null
                ? null
                : findTargetMarkerInSceneOrNull(
                        resolver,
                        scene,
                        track,
                        existingTracking.targetControllerGuid(),
                        existingTracking.targetTrackGuid());

        final String[] reversedGuid = new String[1];
        final String subjectId = identity + ":parameter-controller:reverse-line:" + lineControllerGuid;
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(REVERSE_LINE_OPERATION_ID, REVERSE_LINE_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(REVERSE_LINE_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            final Object reversed = handles()
                                    .paramCtrlLineMarkerCreateWithPoints()
                                    .construct(trackGuid, endPoint, startPoint, name);
                            removeMarkerAndAttrs(resolver, edit, track, groupSet, lineMarker, transactionLabel);
                            addMarkerAndAttrs(resolver, edit, track, groupSet, reversed, transactionLabel);
                            admitUndoIfPresent(
                                    resolver,
                                    edit,
                                    handles()
                                            .paramCtrlMarkerSetStandAlone()
                                            .invoke(reversed, Boolean.valueOf(standAlone)),
                                    transactionLabel);
                            reconcileControlParameters(resolver, edit, reversed, controlParams, transactionLabel);
                            if (pointColor.isPresent()) {
                                applyPointColor(
                                        resolver,
                                        edit,
                                        authoringRuntime,
                                        reversed,
                                        pointColor.get(),
                                        false,
                                        transactionLabel);
                            }
                            if (selectLock != null) {
                                handles().paramCtrlMarkerSetSelectLock().invoke(reversed, selectLock);
                            }
                            final String newGuid = guidValue(
                                    resolver, handles().paramCtrlMarkerGuid().invoke(reversed));
                            if (targetMarker != null && existingTracking != null) {
                                final Object assessor =
                                        buildTargetAssessor(resolver, reversed, targetMarker, existingTracking);
                                admitUndoIfPresent(
                                        resolver,
                                        edit,
                                        handles()
                                                .paramCtrlMarkerSetTargetAssessor()
                                                .invoke(reversed, assessor),
                                        transactionLabel);
                                if (newGuid != null) {
                                    applyWeightAttribute(
                                            resolver,
                                            edit,
                                            track,
                                            newGuid,
                                            existingTracking.weight(),
                                            transactionLabel);
                                }
                            }
                            refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                            reversedGuid[0] = newGuid;
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> reversedGuid[0] != null
                                && findMarkerByGuid(resolver, groupSet, reversedGuid[0]) != null
                                && findMarkerByGuid(resolver, groupSet, lineControllerGuid) == null)
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REVERSE_LINE_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
        return reversedGuid[0];
    }

    /**
     * Performs calculation order on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelSource model source
     * @return calculation order result
     */
    public static List<ParameterControllers.CalculationOrderEntry> calculationOrder(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.calculationOrder(modelSource);
        }
    }

    /**
     * Performs calculation order on the active editor adapter.
     *
     * @param modelSource model source
     * @return calculation order result
     */
    public List<ParameterControllers.CalculationOrderEntry> calculationOrder(final Object modelSource) {
        return super.readCalculationOrder(resolver, modelSource);
    }

    /**
     * Lists the Parameter Controller calculation order entries for a specific animation scene.
     *
     * @param resolver verified member resolver
     * @param scene native scene object
     * @return immutable list of calculation order entries
     */
    public static List<ParameterControllers.CalculationOrderEntry> calculationOrderForScene(
            final VerifiedMemberResolver resolver, final Object scene) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.calculationOrderForScene(scene);
        }
    }

    /**
     * Lists the Parameter Controller calculation order entries for a specific animation scene.
     *
     * @param scene native scene object
     * @return immutable list of calculation order entries
     */
    public List<ParameterControllers.CalculationOrderEntry> calculationOrderForScene(final Object scene) {
        return super.readCalculationOrderForScene(resolver, scene);
    }

    /**
     * Performs set calculation order on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param order order
     */
    public static void setCalculationOrder(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.setCalculationOrder(modelGuard, authoringRuntime, identity, modelSource, model, order);
        }
    }

    /**
     * Performs set calculation order on the active editor adapter.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param order order
     */
    public void setCalculationOrder(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        validateSetCalculationOrderArgs(order, authoringRuntime);
        EditorHostThread.dispatch(CALC_ORDER_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final SceneAndTrack st = requireModelSceneAndTrack(resolver, modelSource);
            setCalculationOrderOnEdt(resolver, modelGuard, authoringRuntime, identity, st.scene(), model, order);
            return null;
        });
    }

    /**
     * Updates the Parameter Controller calculation order for a specific animation scene.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @param order requested calculation order updates
     */
    public static void setCalculationOrderForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.setCalculationOrderForScene(modelGuard, authoringRuntime, identity, scene, model, order);
        }
    }

    /**
     * Updates the Parameter Controller calculation order for a specific animation scene.
     *
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @param order requested calculation order updates
     */
    public void setCalculationOrderForScene(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        Objects.requireNonNull(scene, "scene");
        validateSetCalculationOrderArgs(order, authoringRuntime);
        EditorHostThread.dispatch(CALC_ORDER_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            setCalculationOrderOnEdt(resolver, modelGuard, authoringRuntime, identity, scene, model, order);
            return null;
        });
    }

    private void validateSetCalculationOrderArgs(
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

    private void setCalculationOrderOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        final Object calcOrderSet = handles().sceneSourceParamCtrlCalcOrderSet().invoke(scene);
        if (calcOrderSet == null) {
            throw new IllegalStateException("Editor ParamCtrlCalculationOrderSet is unavailable on the scene.");
        }
        final PreparedCalculationOrder prepared = super.prepareCalculationOrder(resolver, scene, calcOrderSet, order);

        final String subjectId = identity + ":parameter-controller:calculation-order";
        authoringRuntime
                .authoringWriter()
                .apply(EditorAuthoringWrite.of(CALC_ORDER_OPERATION_ID, CALC_ORDER_ACTION_NAME)
                        .subject(subjectId)
                        .refusalLabel(CALC_ORDER_REFUSAL_LABEL)
                        .admit((edit, transactionLabel) -> {
                            final Object undo =
                                    handles().paramCtrlCalcOrderSetUndo().invoke(calcOrderSet);
                            admitUndoIfPresent(resolver, edit, undo, transactionLabel);
                            for (final ParameterControllers.CalculationOrderUpdate update : order) {
                                final Object info = prepared.byHeadGuid().get(update.headControllerGuid());
                                handles()
                                        .paramCtrlCalcGroupInfoSetEnabled()
                                        .invoke(info, Boolean.valueOf(update.enabled()));
                            }
                            final Object nativeList =
                                    handles().cArrayListCreate().construct(prepared.reordered());
                            handles().paramCtrlCalcOrderSetSetList().invoke(calcOrderSet, nativeList);
                        })
                        .mutate(() -> {})
                        .verifyApplied(() -> super.verifyCalculationOrderApplied(resolver, scene, calcOrderSet, order))
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, CALC_ORDER_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }
}
