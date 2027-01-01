package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Instance-level write entrypoints and EDT dispatch orchestration for
 * {@link NativeParameterControllerBridge}.
 */
final class ParameterControllerWriteDispatchSupport {

    private final ParameterControllerHostSupport hostSupport;
    private final ParameterControllerPointOps pointOps;
    private final ParameterControllerLineOps lineOps;
    private final ParameterControllerCrudAndOrderOps crudAndOrderOps;
    private final ParameterControllerWriteExecutor writeExecutor;

    ParameterControllerWriteDispatchSupport(
            final ParameterControllerHostSupport hostSupport,
            final ParameterControllerPointOps pointOps,
            final ParameterControllerLineOps lineOps,
            final ParameterControllerCrudAndOrderOps crudAndOrderOps,
            final ParameterControllerWriteExecutor writeExecutor) {
        this.hostSupport = Objects.requireNonNull(hostSupport, "hostSupport");
        this.pointOps = Objects.requireNonNull(pointOps, "pointOps");
        this.lineOps = Objects.requireNonNull(lineOps, "lineOps");
        this.crudAndOrderOps = Objects.requireNonNull(crudAndOrderOps, "crudAndOrderOps");
        this.writeExecutor = Objects.requireNonNull(writeExecutor, "writeExecutor");
    }

    private <T> T dispatchForModel(
            final String writeLabel,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model,
            final Function<ParameterControllerHostSupport.SceneAndTrack, T> action) {
        return EditorHostThread.dispatch(writeLabel, () -> {
            modelGuard.requireCurrent(identity, model);
            return action.apply(hostSupport.requireModelSceneAndTrack(hostSupport.resolver, modelSource));
        });
    }

    private <T> T dispatchForTarget(
            final String writeLabel,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final Supplier<T> action) {
        return EditorHostThread.dispatch(writeLabel, () -> {
            modelGuard.requireCurrent(identity, model);
            return action.get();
        });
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
        pointOps.validateUpsertPointArgs(spec, authoringRuntime);
        return dispatchForModel(
                UPSERT_POINT_WRITE_LABEL,
                modelGuard,
                identity,
                modelSource,
                model,
                st -> writeExecutor.upsertPointOnEdt(modelGuard, authoringRuntime, identity, st.track(), model, spec));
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
        pointOps.validateUpsertPointArgs(spec, authoringRuntime);
        return dispatchForTarget(
                UPSERT_POINT_WRITE_LABEL,
                modelGuard,
                identity,
                model,
                () -> writeExecutor.upsertPointOnEdt(modelGuard, authoringRuntime, identity, track, model, spec));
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
        pointOps.validateMovePointArgs(pointGuid, position, authoringRuntime);
        dispatchForModel(MOVE_POINT_WRITE_LABEL, modelGuard, identity, modelSource, model, st -> {
            writeExecutor.movePointOnEdt(
                    modelGuard, authoringRuntime, identity, st.track(), model, pointGuid, position);
            return null;
        });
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
        pointOps.validateMovePointArgs(pointGuid, position, authoringRuntime);
        dispatchForTarget(MOVE_POINT_WRITE_LABEL, modelGuard, identity, model, () -> {
            writeExecutor.movePointOnEdt(modelGuard, authoringRuntime, identity, track, model, pointGuid, position);
            return null;
        });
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
        pointOps.validateRemovePointArgs(pointGuid, authoringRuntime);
        dispatchForModel(REMOVE_POINT_WRITE_LABEL, modelGuard, identity, modelSource, model, st -> {
            writeExecutor.removePointOnEdt(modelGuard, authoringRuntime, identity, st.track(), model, pointGuid);
            return null;
        });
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
        pointOps.validateRemovePointArgs(pointGuid, authoringRuntime);
        dispatchForTarget(REMOVE_POINT_WRITE_LABEL, modelGuard, identity, model, () -> {
            writeExecutor.removePointOnEdt(modelGuard, authoringRuntime, identity, track, model, pointGuid);
            return null;
        });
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
        crudAndOrderOps.validateUpsertControllerArgs(hostSupport.resolver, authoringRuntime, spec);
        dispatchForModel(UPSERT_WRITE_LABEL, modelGuard, identity, modelSource, model, st -> {
            writeExecutor.upsertControllerOnEdt(
                    modelGuard, authoringRuntime, identity, st.scene(), st.track(), model, spec);
            return null;
        });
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
        crudAndOrderOps.validateUpsertControllerArgs(hostSupport.resolver, authoringRuntime, spec);
        dispatchForTarget(UPSERT_WRITE_LABEL, modelGuard, identity, model, () -> {
            writeExecutor.upsertControllerOnEdt(modelGuard, authoringRuntime, identity, scene, track, model, spec);
            return null;
        });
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
        crudAndOrderOps.validateRemoveControllerArgs(markerId, authoringRuntime);
        dispatchForModel(REMOVE_WRITE_LABEL, modelGuard, identity, modelSource, model, st -> {
            writeExecutor.removeControllerOnEdt(
                    modelGuard, authoringRuntime, identity, st.scene(), st.track(), model, markerId);
            return null;
        });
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
        crudAndOrderOps.validateRemoveControllerArgs(markerId, authoringRuntime);
        dispatchForTarget(REMOVE_WRITE_LABEL, modelGuard, identity, model, () -> {
            writeExecutor.removeControllerOnEdt(modelGuard, authoringRuntime, identity, scene, track, model, markerId);
            return null;
        });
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
        crudAndOrderOps.validateImportJsonArgs(json, authoringRuntime);
        dispatchForTarget(IMPORT_WRITE_LABEL, modelGuard, identity, model, () -> {
            writeExecutor.importJsonOnEdt(
                    modelGuard,
                    authoringRuntime,
                    identity,
                    hostSupport.requireModelTrack(hostSupport.resolver, modelSource),
                    model,
                    json);
            return null;
        });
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
        crudAndOrderOps.validateImportJsonArgs(json, authoringRuntime);
        dispatchForTarget(IMPORT_WRITE_LABEL, modelGuard, identity, model, () -> {
            writeExecutor.importJsonOnEdt(modelGuard, authoringRuntime, identity, track, model, json);
            return null;
        });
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
        lineOps.validateConvertToLineArgs(startControllerGuid, endControllerGuid, authoringRuntime);
        return dispatchForModel(
                CONVERT_LINE_WRITE_LABEL,
                modelGuard,
                identity,
                modelSource,
                model,
                st -> writeExecutor.convertToLineControllerOnEdt(
                        modelGuard,
                        authoringRuntime,
                        identity,
                        st.scene(),
                        st.track(),
                        model,
                        startControllerGuid,
                        endControllerGuid));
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
        lineOps.validateConvertToLineArgs(startControllerGuid, endControllerGuid, authoringRuntime);
        return dispatchForTarget(
                CONVERT_LINE_WRITE_LABEL,
                modelGuard,
                identity,
                model,
                () -> writeExecutor.convertToLineControllerOnEdt(
                        modelGuard,
                        authoringRuntime,
                        identity,
                        scene,
                        track,
                        model,
                        startControllerGuid,
                        endControllerGuid));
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
        lineOps.validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return dispatchForModel(
                SPLIT_LINE_WRITE_LABEL,
                modelGuard,
                identity,
                modelSource,
                model,
                st -> writeExecutor.splitLineControllerOnEdt(
                        modelGuard, authoringRuntime, identity, st.scene(), st.track(), model, lineControllerGuid));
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
        lineOps.validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return dispatchForTarget(
                SPLIT_LINE_WRITE_LABEL,
                modelGuard,
                identity,
                model,
                () -> writeExecutor.splitLineControllerOnEdt(
                        modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid));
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
        lineOps.validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return dispatchForModel(
                REVERSE_LINE_WRITE_LABEL,
                modelGuard,
                identity,
                modelSource,
                model,
                st -> writeExecutor.reverseLineControllerDirectionOnEdt(
                        modelGuard, authoringRuntime, identity, st.scene(), st.track(), model, lineControllerGuid));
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
        lineOps.validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return dispatchForTarget(
                REVERSE_LINE_WRITE_LABEL,
                modelGuard,
                identity,
                model,
                () -> writeExecutor.reverseLineControllerDirectionOnEdt(
                        modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid));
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
        crudAndOrderOps.validateSetCalculationOrderArgs(order, authoringRuntime);
        dispatchForModel(CALC_ORDER_WRITE_LABEL, modelGuard, identity, modelSource, model, st -> {
            writeExecutor.setCalculationOrderOnEdt(modelGuard, authoringRuntime, identity, st.scene(), model, order);
            return null;
        });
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
        crudAndOrderOps.validateSetCalculationOrderArgs(order, authoringRuntime);
        dispatchForTarget(CALC_ORDER_WRITE_LABEL, modelGuard, identity, model, () -> {
            writeExecutor.setCalculationOrderOnEdt(modelGuard, authoringRuntime, identity, scene, model, order);
            return null;
        });
    }
}
