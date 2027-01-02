package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.ScopeKind;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Instance-level write entrypoints, four-phase lifecycle orchestration, and EDT dispatch for
 * {@link NativeParameterControllerBridge}.
 */
abstract class ParameterControllerWriteDispatchSupport extends ParameterControllerReadSupport {

    private volatile ParameterControllerLifecycleEvents lifecycleEvents = new ParameterControllerLifecycleEvents();

    ParameterControllerWriteDispatchSupport(final VerifiedMemberResolver resolver) {
        super(resolver);
    }

    /**
     * Binds the session lifecycle event publisher used for {@code ParameterControllerLifecycleEvent}
     * notifications and vetoes.
     *
     * @param events lifecycle event publisher
     */
    public void bindLifecycleEvents(final ParameterControllerLifecycleEvents events) {
        this.lifecycleEvents = Objects.requireNonNull(events, "events");
    }

    abstract ParameterControllerPointOps pointOps();

    abstract ParameterControllerLineOps lineOps();

    abstract ParameterControllerCrudAndOrderOps crudAndOrderOps();

    abstract String upsertPointOnEdt(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object track,
            Object model,
            ParameterControllers.PointSpec spec);

    abstract void movePointOnEdt(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object track,
            Object model,
            String pointGuid,
            ParameterControllers.PointPosition position);

    abstract void removePointOnEdt(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object track,
            Object model,
            String pointGuid);

    abstract String upsertControllerOnEdt(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object track,
            Object model,
            ParameterControllers.ControllerSpec spec);

    abstract void removeControllerOnEdt(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object track,
            Object model,
            String markerId);

    abstract void importJsonOnEdt(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object track,
            Object model,
            String json);

    abstract String convertToLineControllerOnEdt(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object track,
            Object model,
            String startControllerGuid,
            String endControllerGuid);

    abstract List<String> splitLineControllerOnEdt(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object track,
            Object model,
            String lineControllerGuid);

    abstract String reverseLineControllerDirectionOnEdt(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object track,
            Object model,
            String lineControllerGuid);

    abstract void setCalculationOrderOnEdt(
            EditorModelGuard modelGuard,
            PhysicsAuthoringRuntime authoringRuntime,
            String identity,
            Object scene,
            Object model,
            List<ParameterControllers.CalculationOrderUpdate> order);

    private <T> T dispatchForModel(
            final String writeLabel,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model,
            final Function<SceneAndTrack, T> action) {
        return EditorHostThread.dispatch(writeLabel, () -> {
            modelGuard.requireCurrent(identity, model);
            return action.apply(requireModelSceneAndTrack(resolver, modelSource));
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

    /** Performs upsert point on the active editor adapter. */
    public String upsertPoint(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        pointOps().validateUpsertPointArgs(spec, authoringRuntime);
        return ParameterControllerLifecycleDispatch.upsertPoint(
                lifecycleEvents,
                identity,
                ScopeKind.MODEL,
                identity,
                spec,
                UPSERT_POINT_WRITE_LABEL,
                () -> dispatchForModel(
                        UPSERT_POINT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> upsertPointOnEdt(modelGuard, authoringRuntime, identity, st.track(), model, spec)));
    }

    /** Creates or updates a Parameter Controller point on a specific animation track. */
    public String upsertPointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        return upsertPointForTrack(modelGuard, authoringRuntime, identity, identity, track, model, spec);
    }

    /** Creates or updates a Parameter Controller point on a specific animation track with explicit track subject. */
    public String upsertPointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        Objects.requireNonNull(track, "track");
        pointOps().validateUpsertPointArgs(spec, authoringRuntime);
        return ParameterControllerLifecycleDispatch.upsertPoint(
                lifecycleEvents,
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                spec,
                UPSERT_POINT_WRITE_LABEL,
                () -> dispatchForTarget(
                        UPSERT_POINT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> upsertPointOnEdt(modelGuard, authoringRuntime, identity, track, model, spec)));
    }

    /** Performs move point on the active editor adapter. */
    public void movePoint(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        pointOps().validateMovePointArgs(pointGuid, position, authoringRuntime);
        ParameterControllerLifecycleDispatch.movePoint(
                lifecycleEvents,
                identity,
                ScopeKind.MODEL,
                identity,
                pointGuid,
                MOVE_POINT_WRITE_LABEL,
                () -> dispatchForModel(MOVE_POINT_WRITE_LABEL, modelGuard, identity, modelSource, model, st -> {
                    movePointOnEdt(modelGuard, authoringRuntime, identity, st.track(), model, pointGuid, position);
                    return null;
                }));
    }

    /** Moves an existing Parameter Controller point on a specific animation track. */
    public void movePointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        movePointForTrack(modelGuard, authoringRuntime, identity, identity, track, model, pointGuid, position);
    }

    /** Moves an existing Parameter Controller point on a specific animation track with explicit track subject. */
    public void movePointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object track,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        Objects.requireNonNull(track, "track");
        pointOps().validateMovePointArgs(pointGuid, position, authoringRuntime);
        ParameterControllerLifecycleDispatch.movePoint(
                lifecycleEvents,
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                pointGuid,
                MOVE_POINT_WRITE_LABEL,
                () -> dispatchForTarget(MOVE_POINT_WRITE_LABEL, modelGuard, identity, model, () -> {
                    movePointOnEdt(modelGuard, authoringRuntime, identity, track, model, pointGuid, position);
                    return null;
                }));
    }

    /** Performs remove point on the active editor adapter. */
    public void removePoint(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid) {
        pointOps().validateRemovePointArgs(pointGuid, authoringRuntime);
        ParameterControllerLifecycleDispatch.removePoint(
                lifecycleEvents,
                identity,
                ScopeKind.MODEL,
                identity,
                pointGuid,
                REMOVE_POINT_WRITE_LABEL,
                () -> dispatchForModel(REMOVE_POINT_WRITE_LABEL, modelGuard, identity, modelSource, model, st -> {
                    removePointOnEdt(modelGuard, authoringRuntime, identity, st.track(), model, pointGuid);
                    return null;
                }));
    }

    /** Removes a Parameter Controller point on a specific animation track. */
    public void removePointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid) {
        removePointForTrack(modelGuard, authoringRuntime, identity, identity, track, model, pointGuid);
    }

    /** Removes a Parameter Controller point on a specific animation track with explicit track subject. */
    public void removePointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object track,
            final Object model,
            final String pointGuid) {
        Objects.requireNonNull(track, "track");
        pointOps().validateRemovePointArgs(pointGuid, authoringRuntime);
        ParameterControllerLifecycleDispatch.removePoint(
                lifecycleEvents,
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                pointGuid,
                REMOVE_POINT_WRITE_LABEL,
                () -> dispatchForTarget(REMOVE_POINT_WRITE_LABEL, modelGuard, identity, model, () -> {
                    removePointOnEdt(modelGuard, authoringRuntime, identity, track, model, pointGuid);
                    return null;
                }));
    }

    /** Performs upsert controller on the active editor adapter. */
    public void upsertController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        crudAndOrderOps().validateUpsertControllerArgs(resolver, authoringRuntime, spec);
        ParameterControllerLifecycleDispatch.upsertController(
                lifecycleEvents,
                identity,
                ScopeKind.MODEL,
                identity,
                spec,
                UPSERT_WRITE_LABEL,
                () -> dispatchForModel(
                        UPSERT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> upsertControllerOnEdt(
                                modelGuard, authoringRuntime, identity, st.scene(), st.track(), model, spec)));
    }

    /** Creates or updates a Parameter Controller on a specific animation track. */
    public void upsertControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        upsertControllerForTrack(modelGuard, authoringRuntime, identity, identity, scene, track, model, spec);
    }

    /** Creates or updates a Parameter Controller on a specific animation track with explicit track subject. */
    public void upsertControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        crudAndOrderOps().validateUpsertControllerArgs(resolver, authoringRuntime, spec);
        ParameterControllerLifecycleDispatch.upsertController(
                lifecycleEvents,
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                spec,
                UPSERT_WRITE_LABEL,
                () -> dispatchForTarget(
                        UPSERT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> upsertControllerOnEdt(
                                modelGuard, authoringRuntime, identity, scene, track, model, spec)));
    }

    /** Performs remove controller on the active editor adapter. */
    public void removeController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String markerId) {
        crudAndOrderOps().validateRemoveControllerArgs(markerId, authoringRuntime);
        ParameterControllerLifecycleDispatch.removeController(
                lifecycleEvents,
                identity,
                ScopeKind.MODEL,
                identity,
                markerId,
                REMOVE_WRITE_LABEL,
                () -> dispatchForModel(REMOVE_WRITE_LABEL, modelGuard, identity, modelSource, model, st -> {
                    removeControllerOnEdt(
                            modelGuard, authoringRuntime, identity, st.scene(), st.track(), model, markerId);
                    return null;
                }));
    }

    /** Removes a Parameter Controller on a specific animation track. */
    public void removeControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String markerId) {
        removeControllerForTrack(modelGuard, authoringRuntime, identity, identity, scene, track, model, markerId);
    }

    /** Removes a Parameter Controller on a specific animation track with explicit track subject. */
    public void removeControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object scene,
            final Object track,
            final Object model,
            final String markerId) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        crudAndOrderOps().validateRemoveControllerArgs(markerId, authoringRuntime);
        ParameterControllerLifecycleDispatch.removeController(
                lifecycleEvents,
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                markerId,
                REMOVE_WRITE_LABEL,
                () -> dispatchForTarget(REMOVE_WRITE_LABEL, modelGuard, identity, model, () -> {
                    removeControllerOnEdt(modelGuard, authoringRuntime, identity, scene, track, model, markerId);
                    return null;
                }));
    }

    /** Performs import json on the active editor adapter. */
    public void importJson(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String json) {
        crudAndOrderOps().validateImportJsonArgs(json, authoringRuntime);
        ParameterControllerLifecycleDispatch.importJson(
                lifecycleEvents,
                identity,
                ScopeKind.MODEL,
                identity,
                IMPORT_WRITE_LABEL,
                () -> dispatchForTarget(IMPORT_WRITE_LABEL, modelGuard, identity, model, () -> {
                    importJsonOnEdt(
                            modelGuard,
                            authoringRuntime,
                            identity,
                            requireModelTrack(resolver, modelSource),
                            model,
                            json);
                    return null;
                }));
    }

    /** Imports Parameter Controllers JSON into a specific animation track. */
    public void importJsonForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String json) {
        importJsonForTrack(modelGuard, authoringRuntime, identity, identity, track, model, json);
    }

    /** Imports Parameter Controllers JSON into a specific animation track with explicit track subject. */
    public void importJsonForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object track,
            final Object model,
            final String json) {
        Objects.requireNonNull(track, "track");
        crudAndOrderOps().validateImportJsonArgs(json, authoringRuntime);
        ParameterControllerLifecycleDispatch.importJson(
                lifecycleEvents,
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                IMPORT_WRITE_LABEL,
                () -> dispatchForTarget(IMPORT_WRITE_LABEL, modelGuard, identity, model, () -> {
                    importJsonOnEdt(modelGuard, authoringRuntime, identity, track, model, json);
                    return null;
                }));
    }

    /** Performs convert to line controller on the active editor adapter. */
    public String convertToLineController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        lineOps().validateConvertToLineArgs(startControllerGuid, endControllerGuid, authoringRuntime);
        return ParameterControllerLifecycleDispatch.convertToLineController(
                lifecycleEvents,
                identity,
                ScopeKind.MODEL,
                identity,
                startControllerGuid,
                endControllerGuid,
                CONVERT_LINE_WRITE_LABEL,
                () -> dispatchForModel(
                        CONVERT_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> convertToLineControllerOnEdt(
                                modelGuard,
                                authoringRuntime,
                                identity,
                                st.scene(),
                                st.track(),
                                model,
                                startControllerGuid,
                                endControllerGuid)));
    }

    /** Converts two point Parameter Controllers on a specific animation track into a line controller. */
    public String convertToLineControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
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

    /** Converts two point Parameter Controllers on a specific animation track with explicit track subject. */
    public String convertToLineControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object scene,
            final Object track,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        lineOps().validateConvertToLineArgs(startControllerGuid, endControllerGuid, authoringRuntime);
        return ParameterControllerLifecycleDispatch.convertToLineController(
                lifecycleEvents,
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                startControllerGuid,
                endControllerGuid,
                CONVERT_LINE_WRITE_LABEL,
                () -> dispatchForTarget(
                        CONVERT_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> convertToLineControllerOnEdt(
                                modelGuard,
                                authoringRuntime,
                                identity,
                                scene,
                                track,
                                model,
                                startControllerGuid,
                                endControllerGuid)));
    }

    /** Performs split line controller on the active editor adapter. */
    public List<String> splitLineController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        lineOps().validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return ParameterControllerLifecycleDispatch.splitLineController(
                lifecycleEvents,
                identity,
                ScopeKind.MODEL,
                identity,
                lineControllerGuid,
                SPLIT_LINE_WRITE_LABEL,
                () -> dispatchForModel(
                        SPLIT_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> splitLineControllerOnEdt(
                                modelGuard,
                                authoringRuntime,
                                identity,
                                st.scene(),
                                st.track(),
                                model,
                                lineControllerGuid)));
    }

    /** Splits a line Parameter Controller on a specific animation track. */
    public List<String> splitLineControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        return splitLineControllerForTrack(
                modelGuard, authoringRuntime, identity, identity, scene, track, model, lineControllerGuid);
    }

    /** Splits a line Parameter Controller on a specific animation track with explicit track subject. */
    public List<String> splitLineControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        lineOps().validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return ParameterControllerLifecycleDispatch.splitLineController(
                lifecycleEvents,
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                lineControllerGuid,
                SPLIT_LINE_WRITE_LABEL,
                () -> dispatchForTarget(
                        SPLIT_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> splitLineControllerOnEdt(
                                modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid)));
    }

    /** Performs reverse line controller direction on the active editor adapter. */
    public String reverseLineControllerDirection(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        lineOps().validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return ParameterControllerLifecycleDispatch.reverseLineControllerDirection(
                lifecycleEvents,
                identity,
                ScopeKind.MODEL,
                identity,
                lineControllerGuid,
                REVERSE_LINE_WRITE_LABEL,
                () -> dispatchForModel(
                        REVERSE_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> reverseLineControllerDirectionOnEdt(
                                modelGuard,
                                authoringRuntime,
                                identity,
                                st.scene(),
                                st.track(),
                                model,
                                lineControllerGuid)));
    }

    /** Reverses the direction of a line Parameter Controller on a specific animation track. */
    public String reverseLineControllerDirectionForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        return reverseLineControllerDirectionForTrack(
                modelGuard, authoringRuntime, identity, identity, scene, track, model, lineControllerGuid);
    }

    /** Reverses the direction of a line Parameter Controller on a specific animation track with explicit track subject. */
    public String reverseLineControllerDirectionForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(track, "track");
        lineOps().validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return ParameterControllerLifecycleDispatch.reverseLineControllerDirection(
                lifecycleEvents,
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                lineControllerGuid,
                REVERSE_LINE_WRITE_LABEL,
                () -> dispatchForTarget(
                        REVERSE_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> reverseLineControllerDirectionOnEdt(
                                modelGuard, authoringRuntime, identity, scene, track, model, lineControllerGuid)));
    }

    /** Performs set calculation order on the active editor adapter. */
    public void setCalculationOrder(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        crudAndOrderOps().validateSetCalculationOrderArgs(order, authoringRuntime);
        ParameterControllerLifecycleDispatch.setCalculationOrder(
                lifecycleEvents,
                identity,
                ScopeKind.MODEL,
                identity,
                order,
                CALC_ORDER_WRITE_LABEL,
                () -> dispatchForModel(CALC_ORDER_WRITE_LABEL, modelGuard, identity, modelSource, model, st -> {
                    setCalculationOrderOnEdt(modelGuard, authoringRuntime, identity, st.scene(), model, order);
                    return null;
                }));
    }

    /** Updates the Parameter Controller calculation order for a specific animation scene. */
    public void setCalculationOrderForScene(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        setCalculationOrderForScene(
                modelGuard, authoringRuntime, identity, ScopeKind.ANIMATION_SCENE, identity, scene, model, order);
    }

    /** Updates the Parameter Controller calculation order for a specific animation scene with explicit scope. */
    public void setCalculationOrderForScene(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final Object scene,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        Objects.requireNonNull(scopeKind, "scopeKind");
        Objects.requireNonNull(scene, "scene");
        crudAndOrderOps().validateSetCalculationOrderArgs(order, authoringRuntime);
        ParameterControllerLifecycleDispatch.setCalculationOrder(
                lifecycleEvents,
                identity,
                scopeKind,
                subjectId,
                order,
                CALC_ORDER_WRITE_LABEL,
                () -> dispatchForTarget(CALC_ORDER_WRITE_LABEL, modelGuard, identity, model, () -> {
                    setCalculationOrderOnEdt(modelGuard, authoringRuntime, identity, scene, model, order);
                    return null;
                }));
    }
}
