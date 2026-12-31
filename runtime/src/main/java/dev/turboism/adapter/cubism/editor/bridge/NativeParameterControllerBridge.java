package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.Collection;
import java.util.List;

/** Native Parameter Controller authoring and query bridge. */
public final class NativeParameterControllerBridge extends ParameterControllerWriteDispatchSupport
        implements AutoCloseable {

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

    private final ParameterControllerPointOps pointOps = new ParameterControllerPointOps(this);
    private final ParameterControllerLineOps lineOps = new ParameterControllerLineOps(this);
    private final ParameterControllerCrudAndOrderOps crudAndOrderOps = new ParameterControllerCrudAndOrderOps(this);

    /**
     * Creates a new native parameter controller bridge bound to the given resolver.
     *
     * @param resolver verified member resolver
     */
    public NativeParameterControllerBridge(final VerifiedMemberResolver resolver) {
        super(resolver);
    }

    @Override
    GeneratedParameterControllerCallSites handles() {
        return super.handles();
    }

    @Override
    ParameterControllerPointOps pointOps() {
        return pointOps;
    }

    @Override
    ParameterControllerLineOps lineOps() {
        return lineOps;
    }

    @Override
    ParameterControllerCrudAndOrderOps crudAndOrderOps() {
        return crudAndOrderOps;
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
     * Performs headless permanent bake on the active editor adapter for all calculation groups.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @return permanent bake result
     */
    public static ParameterControllers.PreviewBakeResult bake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.bake(modelGuard, authoringCoordinator, authoringRuntime, identity, modelSource, model);
        }
    }

    /**
     * Performs headless permanent bake on the active editor adapter for the specified calculation
     * groups identified by {@code headControllerGuids}.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param headControllerGuids non-null collection of head controller GUIDs
     * @return permanent bake result
     */
    public static ParameterControllers.PreviewBakeResult bake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final Collection<String> headControllerGuids) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.bake(
                    modelGuard,
                    authoringCoordinator,
                    authoringRuntime,
                    identity,
                    modelSource,
                    model,
                    headControllerGuids);
        }
    }

    /**
     * Performs preview bake on the active editor adapter (delegates to headless permanent bake).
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
        return bake(resolver, modelGuard, authoringCoordinator, authoringRuntime, identity, modelSource, model);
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
        return bakeForScene(
                resolver, modelGuard, authoringCoordinator, authoringRuntime, identity, scene, model, null, null);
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
        return bakeForScene(
                resolver,
                modelGuard,
                authoringCoordinator,
                authoringRuntime,
                identity,
                scene,
                model,
                null,
                afterBakeSucceeded);
    }

    /**
     * Runs Parameter Controllers headless permanent bake for a specific animation scene, optionally
     * filtered to {@code headControllerGuids}.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @param headControllerGuids optional collection of head controller GUIDs ({@code null} bakes all)
     * @param afterBakeSucceeded optional callback invoked on the EDT after a successful bake
     * @return bake result
     */
    public static ParameterControllers.PreviewBakeResult bakeForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final Collection<String> headControllerGuids,
            final Runnable afterBakeSucceeded) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.bakeForScene(
                    modelGuard,
                    authoringCoordinator,
                    authoringRuntime,
                    identity,
                    scene,
                    model,
                    headControllerGuids,
                    afterBakeSucceeded);
        }
    }

    /**
     * Checks whether the host {@code PreviewSceneCache} has a valid preview cache for {@code frame}
     * on a specific animation scene.
     *
     * @param resolver verified member resolver
     * @param scene native scene object
     * @param frame zero-based frame index
     * @return {@code true} if cached
     */
    public static boolean hasPreviewCacheForFrameForScene(
            final VerifiedMemberResolver resolver, final Object scene, final int frame) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.hasPreviewCacheForFrameForScene(scene, frame);
        }
    }

    /**
     * Counts frames in {@code [startFrame, endFrame]} with a valid host {@code PreviewSceneCache}
     * entry for a specific animation scene.
     *
     * @param resolver verified member resolver
     * @param scene native scene object
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @return cached frame count
     */
    public static int countPreviewCachedFramesForScene(
            final VerifiedMemberResolver resolver, final Object scene, final int startFrame, final int endFrame) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.countPreviewCachedFramesForScene(scene, startFrame, endFrame);
        }
    }

    /**
     * Refreshes the non-destructive host {@code PreviewSceneCache} for a specific animation scene.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @return {@code true} if refresh succeeded
     */
    public static boolean refreshPreviewCacheForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object scene,
            final Object model) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            return bridge.refreshPreviewCacheForScene(modelGuard, identity, scene, model);
        }
    }

    /**
     * Clears the non-destructive host {@code PreviewSceneCache} for a specific animation scene.
     *
     * @param resolver verified member resolver
     * @param modelGuard model guard
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     */
    public static void clearPreviewCacheForScene(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object scene,
            final Object model) {
        try (NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(resolver)) {
            bridge.clearPreviewCacheForScene(modelGuard, identity, scene, model);
        }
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

    @Override
    String upsertPointOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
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
                                && findPointByGuid(resolver, prepared.groupSet(), resultGuid[0]) != null)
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

    @Override
    void movePointOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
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
                        .verifyApplied(() -> verifyPointMoved(resolver, prepared.groupSet(), pointGuid, position))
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

    @Override
    void removePointOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid) {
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
                        .verifyApplied(() -> findPointByGuid(resolver, prepared.groupSet(), pointGuid) == null)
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

    @Override
    void upsertControllerOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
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
                                && findMarkerByGuid(resolver, prepared.groupSet(), resultGuid[0]) != null)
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

    @Override
    void removeControllerOnEdt(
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

    @Override
    void importJsonOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String json) {
        final Object groupSet = requireGroupSet(resolver, track);
        final Object companion = crudAndOrderOps.requireJsonImporterCompanion();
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

    @Override
    String convertToLineControllerOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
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
                                && findMarkerByGuid(resolver, prepared.groupSet(), createdGuid[0]) != null
                                && findMarkerByGuid(resolver, prepared.groupSet(), startControllerGuid) == null
                                && findMarkerByGuid(resolver, prepared.groupSet(), endControllerGuid) == null)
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

    @Override
    List<String> splitLineControllerOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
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
                                && findMarkerByGuid(resolver, prepared.groupSet(), createdGuids[0]) != null
                                && findMarkerByGuid(resolver, prepared.groupSet(), createdGuids[1]) != null
                                && findMarkerByGuid(resolver, prepared.groupSet(), lineControllerGuid) == null)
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

    @Override
    String reverseLineControllerDirectionOnEdt(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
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
                                && findMarkerByGuid(resolver, prepared.groupSet(), reversedGuid[0]) != null
                                && findMarkerByGuid(resolver, prepared.groupSet(), lineControllerGuid) == null)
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

    @Override
    void setCalculationOrderOnEdt(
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
                        .admit((edit, transactionLabel) -> crudAndOrderOps.admitSetCalculationOrder(
                                resolver, edit, transactionLabel, calcOrderSet, prepared, order))
                        .mutate(() -> {})
                        .verifyApplied(() -> super.verifyCalculationOrderApplied(resolver, scene, calcOrderSet, order))
                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                        .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, CALC_ORDER_ACTION_NAME))
                        .build());
        modelGuard.requireCurrent(identity, model);
    }
}
