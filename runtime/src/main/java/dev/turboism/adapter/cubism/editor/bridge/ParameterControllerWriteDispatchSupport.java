package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.ScopeKind;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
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

    ParameterControllerLifecycleEvents lifecycleEvents() {
        return lifecycleEvents;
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

    <T> T dispatchForModel(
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

    <T> T dispatchForTarget(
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

    void dispatchVoidForModel(
            final String writeLabel,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model,
            final Consumer<SceneAndTrack> action) {
        dispatchForModel(writeLabel, modelGuard, identity, modelSource, model, st -> {
            action.accept(st);
            return null;
        });
    }

    void dispatchVoidForTarget(
            final String writeLabel,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model,
            final Runnable action) {
        dispatchForTarget(writeLabel, modelGuard, identity, model, () -> {
            action.run();
            return null;
        });
    }

    /**
     * Performs upsert point on the active editor adapter.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param modelSource host model source
     * @param model host model instance
     * @param spec control-point specification
     * @return created or updated point GUID
     */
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

    String upsertPointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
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

    /**
     * Performs move point on the active editor adapter.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param modelSource host model source
     * @param model host model instance
     * @param pointGuid target control-point GUID
     * @param position target control-point position
     */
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
                () -> dispatchVoidForModel(
                        MOVE_POINT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> movePointOnEdt(
                                modelGuard, authoringRuntime, identity, st.track(), model, pointGuid, position)));
    }

    void movePointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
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
                () -> dispatchVoidForTarget(
                        MOVE_POINT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> movePointOnEdt(
                                modelGuard, authoringRuntime, identity, track, model, pointGuid, position)));
    }

    /**
     * Performs remove point on the active editor adapter.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param modelSource host model source
     * @param model host model instance
     * @param pointGuid target control-point GUID
     */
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
                () -> dispatchVoidForModel(
                        REMOVE_POINT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> removePointOnEdt(modelGuard, authoringRuntime, identity, st.track(), model, pointGuid)));
    }

    void removePointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String pointGuid) {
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
                () -> dispatchVoidForTarget(
                        REMOVE_POINT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> removePointOnEdt(modelGuard, authoringRuntime, identity, track, model, pointGuid)));
    }

    /**
     * Performs upsert controller on the active editor adapter.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param modelSource host model source
     * @param model host model instance
     * @param spec controller specification
     */
    public void upsertController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        ParameterControllerLifecycleDispatch.dispatchUpsertController(
                this, modelGuard, authoringRuntime, identity, modelSource, model, spec);
    }

    void upsertControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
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
    public void upsertControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object scene,
            final Object track,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        ParameterControllerLifecycleDispatch.dispatchUpsertControllerForTrack(
                this, modelGuard, authoringRuntime, identity, trackGuid, scene, track, model, spec);
    }

    /**
     * Performs remove controller on the active editor adapter.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param modelSource host model source
     * @param model host model instance
     * @param markerId target controller marker identifier
     */
    public void removeController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String markerId) {
        ParameterControllerLifecycleDispatch.dispatchRemoveController(
                this, modelGuard, authoringRuntime, identity, modelSource, model, markerId);
    }

    void removeControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object track,
            final Object model,
            final String markerId) {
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
    public void removeControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object scene,
            final Object track,
            final Object model,
            final String markerId) {
        ParameterControllerLifecycleDispatch.dispatchRemoveControllerForTrack(
                this, modelGuard, authoringRuntime, identity, trackGuid, scene, track, model, markerId);
    }

    /**
     * Performs import json on the active editor adapter.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param modelSource host model source
     * @param model host model instance
     * @param json serialized {@code .paramctrl3.json} payload
     */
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
                () -> dispatchVoidForTarget(
                        IMPORT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> importJsonOnEdt(
                                modelGuard,
                                authoringRuntime,
                                identity,
                                requireModelTrack(resolver, modelSource),
                                model,
                                json)));
    }

    void importJsonForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object track,
            final Object model,
            final String json) {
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
                () -> dispatchVoidForTarget(
                        IMPORT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> importJsonOnEdt(modelGuard, authoringRuntime, identity, track, model, json)));
    }

    /**
     * Performs convert to line controller on the active editor adapter.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param modelSource host model source
     * @param model host model instance
     * @param startControllerGuid start point controller GUID
     * @param endControllerGuid end point controller GUID
     * @return created line controller GUID
     */
    public String convertToLineController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        return ParameterControllerLifecycleDispatch.dispatchConvertToLineController(
                this,
                modelGuard,
                authoringRuntime,
                identity,
                modelSource,
                model,
                startControllerGuid,
                endControllerGuid);
    }

    String convertToLineControllerForTrack(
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
        return ParameterControllerLifecycleDispatch.dispatchConvertToLineControllerForTrack(
                this,
                modelGuard,
                authoringRuntime,
                identity,
                trackGuid,
                scene,
                track,
                model,
                startControllerGuid,
                endControllerGuid);
    }

    /**
     * Performs split line controller on the active editor adapter.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param modelSource host model source
     * @param model host model instance
     * @param lineControllerGuid target line controller GUID
     * @return resulting point controller GUIDs
     */
    public List<String> splitLineController(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        return ParameterControllerLifecycleDispatch.dispatchSplitLineController(
                this, modelGuard, authoringRuntime, identity, modelSource, model, lineControllerGuid);
    }

    List<String> splitLineControllerForTrack(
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
    public List<String> splitLineControllerForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        return ParameterControllerLifecycleDispatch.dispatchSplitLineControllerForTrack(
                this, modelGuard, authoringRuntime, identity, trackGuid, scene, track, model, lineControllerGuid);
    }

    /**
     * Performs reverse line controller direction on the active editor adapter.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param modelSource host model source
     * @param model host model instance
     * @param lineControllerGuid target line controller GUID
     * @return updated line controller GUID
     */
    public String reverseLineControllerDirection(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        return ParameterControllerLifecycleDispatch.dispatchReverseLineControllerDirection(
                this, modelGuard, authoringRuntime, identity, modelSource, model, lineControllerGuid);
    }

    String reverseLineControllerDirectionForTrack(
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
    public String reverseLineControllerDirectionForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object scene,
            final Object track,
            final Object model,
            final String lineControllerGuid) {
        return ParameterControllerLifecycleDispatch.dispatchReverseLineControllerDirectionForTrack(
                this, modelGuard, authoringRuntime, identity, trackGuid, scene, track, model, lineControllerGuid);
    }

    /**
     * Performs set calculation order on the active editor adapter.
     *
     * @param modelGuard active model guard
     * @param authoringRuntime physics authoring runtime
     * @param identity logical model identity
     * @param modelSource host model source
     * @param model host model instance
     * @param order calculation-order updates
     */
    public void setCalculationOrder(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        ParameterControllerLifecycleDispatch.dispatchSetCalculationOrder(
                this, modelGuard, authoringRuntime, identity, modelSource, model, order);
    }

    void setCalculationOrderForScene(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object scene,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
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
    public void setCalculationOrderForScene(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final Object scene,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        ParameterControllerLifecycleDispatch.dispatchSetCalculationOrderForScene(
                this, modelGuard, authoringRuntime, identity, scopeKind, subjectId, scene, model, order);
    }
}
