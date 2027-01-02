package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.ScopeKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.Collection;
import java.util.List;

/**
 * Instance-level contract for {@link NativeParameterControllerBridge}, carrying the full
 * Javadoc contract for read, bake, cache, and authoring write operations.
 */
interface ParameterControllerBridgeOperations extends AutoCloseable {

    /**
     * Binds the session lifecycle event publisher used for {@code ParameterControllerLifecycleEvent}
     * notifications and vetoes.
     *
     * @param events lifecycle event publisher
     */
    void bindLifecycleEvents(ParameterControllerLifecycleEvents events);

    /**
     * Checks whether the given native animation track supports Parameter Controllers.
     *
     * @param track native track object
     * @return {@code true} if the track is a Parameter Controller supported track
     */
    boolean isParamCtrlSupportedTrack(Object track);

    /**
     * Performs list controllers on the active editor adapter.
     *
     * @param modelSource model source
     * @return list controllers result
     */
    List<ParameterControllerMarker> listControllers(Object modelSource);

    /**
     * Lists Parameter Controller markers for a specific animation track.
     *
     * @param track native animation track
     * @return immutable list of Parameter Controller markers
     */
    List<ParameterControllerMarker> listControllersForTrack(Object track);

    /**
     * Performs list points on the active editor adapter.
     *
     * @param modelSource model source
     * @return list points result
     */
    List<ParameterControllerPoint> listPoints(Object modelSource);

    /**
     * Lists Parameter Controller points for a specific animation track.
     *
     * @param track native animation track
     * @return immutable list of Parameter Controller points
     */
    List<ParameterControllerPoint> listPointsForTrack(Object track);

    /**
     * Performs headless permanent bake on the active editor adapter for all calculation groups.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @return permanent bake result
     */
    ParameterControllers.PreviewBakeResult bake(
            EditorModelGuard modelGuard,
            EditorAuthoringTransactionCoordinator authoringCoordinator,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model);

    /**
     * Performs headless permanent bake on the active editor adapter for the specified calculation
     * groups identified by {@code headControllerGuids}.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param headControllerGuids non-null collection of head controller GUIDs to bake
     * @return permanent bake result
     */
    ParameterControllers.PreviewBakeResult bake(
            EditorModelGuard modelGuard,
            EditorAuthoringTransactionCoordinator authoringCoordinator,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model,
            Collection<String> headControllerGuids);

    /**
     * Performs preview bake on the active editor adapter (delegates to headless permanent bake).
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @return preview bake result
     */
    ParameterControllers.PreviewBakeResult previewBake(
            EditorModelGuard modelGuard,
            EditorAuthoringTransactionCoordinator authoringCoordinator,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model);

    /**
     * Runs Parameter Controllers headless permanent bake for a specific animation scene.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @return bake result
     */
    ParameterControllers.PreviewBakeResult previewBakeForScene(
            EditorModelGuard modelGuard,
            EditorAuthoringTransactionCoordinator authoringCoordinator,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object model);

    /**
     * Runs Parameter Controllers headless permanent bake for a specific animation scene with an
     * optional post-bake callback invoked on the EDT before semantic commit notification when
     * baking succeeds.
     *
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringRuntime authoring runtime
     * @param identity document identity
     * @param scene native scene object
     * @param model native model object
     * @param afterBakeSucceeded optional callback invoked on the EDT after a successful bake
     * @return bake result
     */
    ParameterControllers.PreviewBakeResult previewBakeForScene(
            EditorModelGuard modelGuard,
            EditorAuthoringTransactionCoordinator authoringCoordinator,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object model,
            Runnable afterBakeSucceeded);

    /**
     * Runs Parameter Controllers headless permanent bake for a specific animation scene, optionally
     * filtered to {@code headControllerGuids}.
     *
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
    ParameterControllers.PreviewBakeResult bakeForScene(
            EditorModelGuard modelGuard,
            EditorAuthoringTransactionCoordinator authoringCoordinator,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object model,
            Collection<String> headControllerGuids,
            Runnable afterBakeSucceeded);

    /**
     * Checks whether the host {@code PreviewSceneCache} has a valid preview cache for {@code frame}
     * on the active model's scene.
     *
     * @param modelSource native model source
     * @param frame zero-based frame index
     * @return {@code true} if cached
     */
    boolean hasPreviewCacheForFrame(Object modelSource, int frame);

    /**
     * Checks whether the host {@code PreviewSceneCache} has a valid preview cache for {@code frame}
     * on a specific animation scene.
     *
     * @param scene native scene source
     * @param frame zero-based frame index
     * @return {@code true} if cached
     */
    boolean hasPreviewCacheForFrameForScene(Object scene, int frame);

    /**
     * Counts cached frames in {@code [startFrame, endFrame]} in the host {@code PreviewSceneCache}
     * for the active model's scene.
     *
     * @param modelSource native model source
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @return count of cached frames
     */
    int countPreviewCachedFrames(Object modelSource, int startFrame, int endFrame);

    /**
     * Counts cached frames in {@code [startFrame, endFrame]} in the host {@code PreviewSceneCache}
     * for a specific animation scene.
     *
     * @param scene native scene source
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @return count of cached frames
     */
    int countPreviewCachedFramesForScene(Object scene, int startFrame, int endFrame);

    /**
     * Refreshes the non-destructive host {@code PreviewSceneCache} for the active model's scene.
     *
     * @param modelGuard model guard
     * @param identity document identity
     * @param modelSource native model source
     * @param model native model
     * @return {@code true} if refresh succeeded
     */
    boolean refreshPreviewCache(EditorModelGuard modelGuard, String identity, Object modelSource, Object model);

    /**
     * Refreshes the non-destructive host {@code PreviewSceneCache} for a specific animation scene.
     *
     * @param modelGuard model guard
     * @param identity document identity
     * @param scene native scene source
     * @param model native model
     * @return {@code true} if refresh succeeded
     */
    boolean refreshPreviewCacheForScene(EditorModelGuard modelGuard, String identity, Object scene, Object model);

    /**
     * Clears the non-destructive host {@code PreviewSceneCache} for the active model's scene.
     *
     * @param modelGuard model guard
     * @param identity document identity
     * @param modelSource native model source
     * @param model native model
     */
    void clearPreviewCache(EditorModelGuard modelGuard, String identity, Object modelSource, Object model);

    /**
     * Clears the non-destructive host {@code PreviewSceneCache} for a specific animation scene.
     *
     * @param modelGuard model guard
     * @param identity document identity
     * @param scene native scene source
     * @param model native model
     */
    void clearPreviewCacheForScene(EditorModelGuard modelGuard, String identity, Object scene, Object model);

    /**
     * Performs export json on the active editor adapter.
     *
     * @param modelSource model source
     * @return export json result
     */
    String exportJson(Object modelSource);

    /**
     * Exports Parameter Controllers JSON for a specific animation track.
     *
     * @param track native animation track
     * @return serialized JSON string
     */
    String exportJsonForTrack(Object track);

    /**
     * Performs calculation order on the active editor adapter.
     *
     * @param modelSource model source
     * @return calculation order result
     */
    List<ParameterControllers.CalculationOrderEntry> calculationOrder(Object modelSource);

    /**
     * Lists the Parameter Controller calculation order entries for a specific animation scene.
     *
     * @param scene native scene object
     * @return immutable list of calculation order entries
     */
    List<ParameterControllers.CalculationOrderEntry> calculationOrderForScene(Object scene);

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
    String upsertPoint(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model,
            ParameterControllers.PointSpec spec);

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
    default String upsertPointForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object track,
            Object model,
            ParameterControllers.PointSpec spec) {
        return upsertPointForTrack(modelGuard, authoringRuntime, identity, identity, track, model, spec);
    }

    /**
     * Creates or updates a Parameter Controller point on a specific animation track with explicit track subject.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param trackGuid animation track GUID subject identifier
     * @param track host animation track
     * @param model host model instance
     * @param spec control-point specification
     * @return created or updated point GUID
     */
    String upsertPointForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            String trackGuid,
            Object track,
            Object model,
            ParameterControllers.PointSpec spec);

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
    void movePoint(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model,
            String pointGuid,
            ParameterControllers.PointPosition position);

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
    default void movePointForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object track,
            Object model,
            String pointGuid,
            ParameterControllers.PointPosition position) {
        movePointForTrack(modelGuard, authoringRuntime, identity, identity, track, model, pointGuid, position);
    }

    /**
     * Moves an existing Parameter Controller point on a specific animation track with explicit track subject.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param trackGuid animation track GUID subject identifier
     * @param track host animation track
     * @param model host model instance
     * @param pointGuid target control-point GUID
     * @param position target control-point position
     */
    void movePointForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            String trackGuid,
            Object track,
            Object model,
            String pointGuid,
            ParameterControllers.PointPosition position);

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
    void removePoint(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model,
            String pointGuid);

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
    default void removePointForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object track,
            Object model,
            String pointGuid) {
        removePointForTrack(modelGuard, authoringRuntime, identity, identity, track, model, pointGuid);
    }

    /**
     * Removes a Parameter Controller point on a specific animation track with explicit track subject.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param trackGuid animation track GUID subject identifier
     * @param track host animation track
     * @param model host model instance
     * @param pointGuid target control-point GUID
     */
    void removePointForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            String trackGuid,
            Object track,
            Object model,
            String pointGuid);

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
    void upsertController(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model,
            ParameterControllers.ControllerSpec spec);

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
    default void upsertControllerForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object track,
            Object model,
            ParameterControllers.ControllerSpec spec) {
        upsertControllerForTrack(modelGuard, authoringRuntime, identity, identity, scene, track, model, spec);
    }

    /**
     * Creates or updates a Parameter Controller on a specific animation track with explicit track subject.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param trackGuid animation track GUID subject identifier
     * @param scene host animation scene
     * @param track host animation track
     * @param model host model instance
     * @param spec controller specification
     */
    void upsertControllerForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            String trackGuid,
            Object scene,
            Object track,
            Object model,
            ParameterControllers.ControllerSpec spec);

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
    void removeController(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model,
            String markerId);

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
    default void removeControllerForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object track,
            Object model,
            String markerId) {
        removeControllerForTrack(modelGuard, authoringRuntime, identity, identity, scene, track, model, markerId);
    }

    /**
     * Removes a Parameter Controller on a specific animation track with explicit track subject.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param trackGuid animation track GUID subject identifier
     * @param scene host animation scene
     * @param track host animation track
     * @param model host model instance
     * @param markerId target controller marker identifier
     */
    void removeControllerForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            String trackGuid,
            Object scene,
            Object track,
            Object model,
            String markerId);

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
    void importJson(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model,
            String json);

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
    default void importJsonForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object track,
            Object model,
            String json) {
        importJsonForTrack(modelGuard, authoringRuntime, identity, identity, track, model, json);
    }

    /**
     * Imports Parameter Controllers JSON into a specific animation track with explicit track subject.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param trackGuid animation track GUID subject identifier
     * @param track host animation track
     * @param model host model instance
     * @param json serialized {@code .paramctrl3.json} payload
     */
    void importJsonForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            String trackGuid,
            Object track,
            Object model,
            String json);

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
    String convertToLineController(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model,
            String startControllerGuid,
            String endControllerGuid);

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
    default String convertToLineControllerForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object track,
            Object model,
            String startControllerGuid,
            String endControllerGuid) {
        return convertToLineControllerForTrack(
                modelGuard,
                authoringRuntime,
                identity,
                identity,
                scene,
                track,
                model,
                startControllerGuid,
                endControllerGuid);
    }

    /**
     * Converts two point Parameter Controllers on a specific animation track with explicit track subject.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param trackGuid animation track GUID subject identifier
     * @param scene host animation scene
     * @param track host animation track
     * @param model host model instance
     * @param startControllerGuid start point controller GUID
     * @param endControllerGuid end point controller GUID
     * @return created line controller GUID
     */
    String convertToLineControllerForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            String trackGuid,
            Object scene,
            Object track,
            Object model,
            String startControllerGuid,
            String endControllerGuid);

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
    List<String> splitLineController(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model,
            String lineControllerGuid);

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
    default List<String> splitLineControllerForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object track,
            Object model,
            String lineControllerGuid) {
        return splitLineControllerForTrack(
                modelGuard, authoringRuntime, identity, identity, scene, track, model, lineControllerGuid);
    }

    /**
     * Splits a line Parameter Controller on a specific animation track with explicit track subject.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param trackGuid animation track GUID subject identifier
     * @param scene host animation scene
     * @param track host animation track
     * @param model host model instance
     * @param lineControllerGuid target line controller GUID
     * @return resulting point controller GUIDs
     */
    List<String> splitLineControllerForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            String trackGuid,
            Object scene,
            Object track,
            Object model,
            String lineControllerGuid);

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
    String reverseLineControllerDirection(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model,
            String lineControllerGuid);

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
    default String reverseLineControllerDirectionForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object track,
            Object model,
            String lineControllerGuid) {
        return reverseLineControllerDirectionForTrack(
                modelGuard, authoringRuntime, identity, identity, scene, track, model, lineControllerGuid);
    }

    /**
     * Reverses the direction of a line Parameter Controller on a specific animation track with explicit track subject.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param trackGuid animation track GUID subject identifier
     * @param scene host animation scene
     * @param track host animation track
     * @param model host model instance
     * @param lineControllerGuid target line controller GUID
     * @return updated line controller GUID
     */
    String reverseLineControllerDirectionForTrack(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            String trackGuid,
            Object scene,
            Object track,
            Object model,
            String lineControllerGuid);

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
    void setCalculationOrder(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object modelSource,
            Object model,
            List<ParameterControllers.CalculationOrderUpdate> order);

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
    default void setCalculationOrderForScene(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object model,
            List<ParameterControllers.CalculationOrderUpdate> order) {
        setCalculationOrderForScene(
                modelGuard, authoringRuntime, identity, ScopeKind.ANIMATION_SCENE, identity, scene, model, order);
    }

    /**
     * Updates the Parameter Controller calculation order for a specific animation scene with explicit scope.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param scopeKind authoring scope kind
     * @param subjectId scoped subject identifier
     * @param scene host animation scene
     * @param model host model instance
     * @param order calculation-order updates
     */
    void setCalculationOrderForScene(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            ScopeKind scopeKind,
            String subjectId,
            Object scene,
            Object model,
            List<ParameterControllers.CalculationOrderUpdate> order);

    @Override
    void close();
}
