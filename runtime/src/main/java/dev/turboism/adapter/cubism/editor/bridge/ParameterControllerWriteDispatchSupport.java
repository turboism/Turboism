package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.ParameterControllerAliases.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.ScopeKind;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Instance-level write entrypoints, four-phase lifecycle orchestration, and EDT-confined write
 * execution for {@link NativeParameterControllerBridge}.
 */
final class ParameterControllerWriteDispatchSupport {

    private static final String UPSERT_OPERATION_ID = "cubism.model.parameter-controller.upsert";
    private static final String REMOVE_OPERATION_ID = "cubism.model.parameter-controller.remove";
    private static final String IMPORT_OPERATION_ID = "cubism.model.parameter-controller.import";
    private static final String CONVERT_LINE_OPERATION_ID = "cubism.model.parameter-controller.convert-to-line";
    private static final String SPLIT_LINE_OPERATION_ID = "cubism.model.parameter-controller.split-line";
    private static final String REVERSE_LINE_OPERATION_ID = "cubism.model.parameter-controller.reverse-line-direction";
    private static final String CALC_ORDER_OPERATION_ID = "cubism.model.parameter-controller.set-calculation-order";
    private static final String UPSERT_POINT_OPERATION_ID = "cubism.model.parameter-controller.upsert-point";
    private static final String MOVE_POINT_OPERATION_ID = "cubism.model.parameter-controller.move-point";
    private static final String REMOVE_POINT_OPERATION_ID = "cubism.model.parameter-controller.remove-point";

    /** EDT-confined mutation strategy, pluggable in unit tests without subclassing. */
    interface WriteExecutor {
        String upsertPointOnEdt(
                EditorModelGuard modelGuard,
                PhysicsAuthoringRuntime authoringRuntime,
                String identity,
                Object track,
                Object model,
                ParameterControllers.PointSpec spec);

        void movePointOnEdt(
                EditorModelGuard modelGuard,
                PhysicsAuthoringRuntime authoringRuntime,
                String identity,
                Object track,
                Object model,
                String pointGuid,
                ParameterControllers.PointPosition position);

        void removePointOnEdt(
                EditorModelGuard modelGuard,
                PhysicsAuthoringRuntime authoringRuntime,
                String identity,
                Object track,
                Object model,
                String pointGuid);

        String upsertControllerOnEdt(
                EditorModelGuard modelGuard,
                PhysicsAuthoringRuntime authoringRuntime,
                String identity,
                Object scene,
                Object track,
                Object model,
                ParameterControllers.ControllerSpec spec);

        void removeControllerOnEdt(
                EditorModelGuard modelGuard,
                PhysicsAuthoringRuntime authoringRuntime,
                String identity,
                Object scene,
                Object track,
                Object model,
                String markerId);

        void importJsonOnEdt(
                EditorModelGuard modelGuard,
                PhysicsAuthoringRuntime authoringRuntime,
                String identity,
                Object track,
                Object model,
                String json);

        String convertToLineControllerOnEdt(
                EditorModelGuard modelGuard,
                PhysicsAuthoringRuntime authoringRuntime,
                String identity,
                Object scene,
                Object track,
                Object model,
                String startControllerGuid,
                String endControllerGuid);

        List<String> splitLineControllerOnEdt(
                EditorModelGuard modelGuard,
                PhysicsAuthoringRuntime authoringRuntime,
                String identity,
                Object scene,
                Object track,
                Object model,
                String lineControllerGuid);

        String reverseLineControllerDirectionOnEdt(
                EditorModelGuard modelGuard,
                PhysicsAuthoringRuntime authoringRuntime,
                String identity,
                Object scene,
                Object track,
                Object model,
                String lineControllerGuid);

        void setCalculationOrderOnEdt(
                EditorModelGuard modelGuard,
                PhysicsAuthoringRuntime authoringRuntime,
                String identity,
                Object scene,
                Object model,
                List<ParameterControllers.CalculationOrderUpdate> order);
    }

    private final ParameterControllerHostSupport hostSupport;
    private final ParameterControllerAuthoringOps authoringOps;
    private final WriteExecutor writeExecutor;
    private final Function<Object, ParameterControllerHostSupport.SceneAndTrack> modelSceneAndTrackResolver;
    private volatile ParameterControllerLifecycleEvents lifecycleEvents = new ParameterControllerLifecycleEvents();

    ParameterControllerWriteDispatchSupport(
            final ParameterControllerHostSupport hostSupport,
            final ParameterControllerReadSupport readSupport,
            final ParameterControllerAuthoringOps authoringOps) {
        this(
                hostSupport,
                authoringOps,
                new HostWriteExecutor(hostSupport, readSupport, authoringOps),
                modelSource -> hostSupport.requireModelSceneAndTrack(hostSupport.resolver, modelSource));
    }

    ParameterControllerWriteDispatchSupport(
            final ParameterControllerHostSupport hostSupport,
            final ParameterControllerAuthoringOps authoringOps,
            final WriteExecutor writeExecutor,
            final Function<Object, ParameterControllerHostSupport.SceneAndTrack> modelSceneAndTrackResolver) {
        this.hostSupport = Objects.requireNonNull(hostSupport, "hostSupport");
        this.authoringOps = Objects.requireNonNull(authoringOps, "authoringOps");
        this.writeExecutor = Objects.requireNonNull(writeExecutor, "writeExecutor");
        this.modelSceneAndTrackResolver =
                Objects.requireNonNull(modelSceneAndTrackResolver, "modelSceneAndTrackResolver");
    }

    void bindLifecycleEvents(final ParameterControllerLifecycleEvents events) {
        this.lifecycleEvents = Objects.requireNonNull(events, "events");
    }

    ParameterControllerLifecycleEvents lifecycleEvents() {
        return lifecycleEvents;
    }

    VerifiedMemberResolver resolver() {
        return hostSupport.resolver;
    }

    ParameterControllerAuthoringOps authoringOps() {
        return authoringOps;
    }

    WriteExecutor writeExecutor() {
        return writeExecutor;
    }

    <T> T dispatchForModel(
            final String writeLabel,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model,
            final Function<ParameterControllerHostSupport.SceneAndTrack, T> action) {
        return EditorHostThread.dispatch(writeLabel, () -> {
            modelGuard.requireCurrent(identity, model);
            return action.apply(modelSceneAndTrackResolver.apply(modelSource));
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
            final Consumer<ParameterControllerHostSupport.SceneAndTrack> action) {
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

    public String upsertPoint(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        authoringOps.validateUpsertPointArgs(spec, authoringRuntime);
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
                        st -> writeExecutor.upsertPointOnEdt(
                                modelGuard, authoringRuntime, identity, st.track(), model, spec)));
    }

    public String upsertPointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object track,
            final Object model,
            final ParameterControllers.PointSpec spec) {
        Objects.requireNonNull(track, "track");
        authoringOps.validateUpsertPointArgs(spec, authoringRuntime);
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
                        () -> writeExecutor.upsertPointOnEdt(
                                modelGuard, authoringRuntime, identity, track, model, spec)));
    }

    public void movePoint(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid,
            final ParameterControllers.PointPosition position) {
        authoringOps.validateMovePointArgs(pointGuid, position, authoringRuntime);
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
                        st -> writeExecutor.movePointOnEdt(
                                modelGuard, authoringRuntime, identity, st.track(), model, pointGuid, position)));
    }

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
        authoringOps.validateMovePointArgs(pointGuid, position, authoringRuntime);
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
                        () -> writeExecutor.movePointOnEdt(
                                modelGuard, authoringRuntime, identity, track, model, pointGuid, position)));
    }

    public void removePoint(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String pointGuid) {
        authoringOps.validateRemovePointArgs(pointGuid, authoringRuntime);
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
                        st -> writeExecutor.removePointOnEdt(
                                modelGuard, authoringRuntime, identity, st.track(), model, pointGuid)));
    }

    public void removePointForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object track,
            final Object model,
            final String pointGuid) {
        Objects.requireNonNull(track, "track");
        authoringOps.validateRemovePointArgs(pointGuid, authoringRuntime);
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
                        () -> writeExecutor.removePointOnEdt(
                                modelGuard, authoringRuntime, identity, track, model, pointGuid)));
    }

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

    public void importJson(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String json) {
        authoringOps.validateImportJsonArgs(json, authoringRuntime);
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
                        () -> writeExecutor.importJsonOnEdt(
                                modelGuard,
                                authoringRuntime,
                                identity,
                                modelSceneAndTrackResolver.apply(modelSource).track(),
                                model,
                                json)));
    }

    public void importJsonForTrack(
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final String trackGuid,
            final Object track,
            final Object model,
            final String json) {
        Objects.requireNonNull(track, "track");
        authoringOps.validateImportJsonArgs(json, authoringRuntime);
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
                        () -> writeExecutor.importJsonOnEdt(
                                modelGuard, authoringRuntime, identity, track, model, json)));
    }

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

    private static final class HostWriteExecutor implements WriteExecutor {

        private final ParameterControllerHostSupport hostSupport;
        private final ParameterControllerReadSupport readSupport;
        private final ParameterControllerAuthoringOps authoringOps;

        HostWriteExecutor(
                final ParameterControllerHostSupport hostSupport,
                final ParameterControllerReadSupport readSupport,
                final ParameterControllerAuthoringOps authoringOps) {
            this.hostSupport = Objects.requireNonNull(hostSupport, "hostSupport");
            this.readSupport = Objects.requireNonNull(readSupport, "readSupport");
            this.authoringOps = Objects.requireNonNull(authoringOps, "authoringOps");
        }

        @Override
        public String upsertPointOnEdt(
                final EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object track,
                final Object model,
                final ParameterControllers.PointSpec spec) {
            final VerifiedMemberResolver resolver = hostSupport.resolver;
            final ParameterControllerAuthoringOps.PreparedUpsertPoint prepared =
                    authoringOps.prepareUpsertPoint(resolver, track, spec);
            final String[] resultGuid = new String[1];
            final String subjectId = identity + ":parameter-controller-point:"
                    + (spec.pointGuid() != null ? spec.pointGuid() : spec.kind().name());
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(UPSERT_POINT_OPERATION_ID, UPSERT_POINT_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(UPSERT_POINT_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> resultGuid[0] = authoringOps.admitUpsertPoint(
                                    resolver, authoringRuntime, edit, transactionLabel, prepared, spec))
                            .mutate(() -> {})
                            .verifyApplied(() -> resultGuid[0] != null
                                    && hostSupport.findPointByGuid(resolver, prepared.groupSet(), resultGuid[0])
                                            != null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, UPSERT_POINT_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return resultGuid[0];
        }

        @Override
        public void movePointOnEdt(
                final EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object track,
                final Object model,
                final String pointGuid,
                final ParameterControllers.PointPosition position) {
            final VerifiedMemberResolver resolver = hostSupport.resolver;
            final ParameterControllerAuthoringOps.PreparedMovePoint prepared =
                    authoringOps.prepareMovePoint(resolver, track, pointGuid, position);
            final String subjectId = identity + ":parameter-controller-point:" + pointGuid;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(MOVE_POINT_OPERATION_ID, MOVE_POINT_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(MOVE_POINT_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> authoringOps.admitMovePoint(
                                    resolver, authoringRuntime, edit, transactionLabel, prepared, position))
                            .mutate(() -> {})
                            .verifyApplied(() ->
                                    hostSupport.verifyPointMoved(resolver, prepared.groupSet(), pointGuid, position))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, MOVE_POINT_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
        }

        @Override
        public void removePointOnEdt(
                final EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object track,
                final Object model,
                final String pointGuid) {
            final VerifiedMemberResolver resolver = hostSupport.resolver;
            final ParameterControllerAuthoringOps.PreparedRemovePoint prepared =
                    authoringOps.prepareRemovePoint(resolver, track, pointGuid);
            final String subjectId = identity + ":parameter-controller-point:" + pointGuid;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(REMOVE_POINT_OPERATION_ID, REMOVE_POINT_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(REMOVE_POINT_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) ->
                                    authoringOps.admitRemovePoint(resolver, edit, transactionLabel, prepared))
                            .mutate(() -> {})
                            .verifyApplied(
                                    () -> hostSupport.findPointByGuid(resolver, prepared.groupSet(), pointGuid) == null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_POINT_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
        }

        @Override
        public String upsertControllerOnEdt(
                final EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object scene,
                final Object track,
                final Object model,
                final ParameterControllers.ControllerSpec spec) {
            final VerifiedMemberResolver resolver = hostSupport.resolver;
            final ParameterControllerAuthoringOps.PreparedUpsertController prepared =
                    authoringOps.prepareUpsertController(resolver, scene, track, spec);
            final String[] resultGuid = new String[1];
            final String subjectId = identity + ":parameter-controller:"
                    + (spec.controllerGuid() != null ? spec.controllerGuid() : spec.name());
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(UPSERT_OPERATION_ID, UPSERT_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(UPSERT_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> resultGuid[0] = authoringOps.admitUpsertController(
                                    resolver, authoringRuntime, edit, scene, track, transactionLabel, prepared, spec))
                            .mutate(() -> {})
                            .verifyApplied(() -> resultGuid[0] != null
                                    && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), resultGuid[0])
                                            != null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, UPSERT_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return resultGuid[0];
        }

        @Override
        public void removeControllerOnEdt(
                final EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object scene,
                final Object track,
                final Object model,
                final String markerId) {
            final VerifiedMemberResolver resolver = hostSupport.resolver;
            final Object groupSet = hostSupport.requireGroupSet(resolver, track);
            final Object existing = hostSupport.findMarkerByGuid(resolver, groupSet, markerId);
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
                                hostSupport.removeMarkerAndAttrs(
                                        resolver, edit, track, groupSet, existing, transactionLabel);
                                hostSupport.refreshCalcOrderAndAdmitUndo(resolver, edit, scene, transactionLabel);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> hostSupport.findMarkerByGuid(resolver, groupSet, markerId) == null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REMOVE_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
        }

        @Override
        public void importJsonOnEdt(
                final EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object track,
                final Object model,
                final String json) {
            final VerifiedMemberResolver resolver = hostSupport.resolver;
            final Object groupSet = hostSupport.requireGroupSet(resolver, track);
            final Object companion = authoringOps.requireJsonImporterCompanion();
            final List<String> beforeMarkerSignatures = readSupport.markerSignatures(resolver, groupSet);
            final boolean[] undoReturned = new boolean[1];
            final String subjectId = identity + ":parameter-controller:import";
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(IMPORT_OPERATION_ID, IMPORT_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(IMPORT_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                final Object importUndo =
                                        hostSupport.invokeHeadlessImport(resolver, companion, groupSet, json);
                                undoReturned[0] = importUndo != null;
                                hostSupport.admitUndoIfPresent(resolver, edit, importUndo, transactionLabel);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> readSupport.verifyImportApplied(
                                    resolver, groupSet, beforeMarkerSignatures, json, undoReturned[0]))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, IMPORT_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
        }

        @Override
        public String convertToLineControllerOnEdt(
                final EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object scene,
                final Object track,
                final Object model,
                final String startControllerGuid,
                final String endControllerGuid) {
            final VerifiedMemberResolver resolver = hostSupport.resolver;
            final ParameterControllerAuthoringOps.PreparedConvertToLine prepared =
                    authoringOps.prepareConvertToLine(resolver, track, startControllerGuid, endControllerGuid);
            final String[] createdGuid = new String[1];
            final String subjectId =
                    identity + ":parameter-controller:convert-to-line:" + startControllerGuid + ":" + endControllerGuid;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(CONVERT_LINE_OPERATION_ID, CONVERT_LINE_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(CONVERT_LINE_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> createdGuid[0] = authoringOps.admitConvertToLine(
                                    resolver, edit, scene, track, transactionLabel, prepared))
                            .mutate(() -> {})
                            .verifyApplied(() -> createdGuid[0] != null
                                    && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), createdGuid[0])
                                            != null
                                    && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), startControllerGuid)
                                            == null
                                    && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), endControllerGuid)
                                            == null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, CONVERT_LINE_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return createdGuid[0];
        }

        @Override
        public List<String> splitLineControllerOnEdt(
                final EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object scene,
                final Object track,
                final Object model,
                final String lineControllerGuid) {
            final VerifiedMemberResolver resolver = hostSupport.resolver;
            final ParameterControllerAuthoringOps.PreparedSplitLine prepared =
                    authoringOps.prepareSplitLine(resolver, track, lineControllerGuid);
            final String[] createdGuids = new String[2];
            final String subjectId = identity + ":parameter-controller:split-line:" + lineControllerGuid;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(SPLIT_LINE_OPERATION_ID, SPLIT_LINE_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(SPLIT_LINE_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> authoringOps.admitSplitLine(
                                    resolver, edit, scene, track, transactionLabel, prepared, createdGuids))
                            .mutate(() -> {})
                            .verifyApplied(() -> createdGuids[0] != null
                                    && createdGuids[1] != null
                                    && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), createdGuids[0])
                                            != null
                                    && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), createdGuids[1])
                                            != null
                                    && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), lineControllerGuid)
                                            == null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, SPLIT_LINE_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return List.of(createdGuids[0], createdGuids[1]);
        }

        @Override
        public String reverseLineControllerDirectionOnEdt(
                final EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object scene,
                final Object track,
                final Object model,
                final String lineControllerGuid) {
            final VerifiedMemberResolver resolver = hostSupport.resolver;
            final ParameterControllerAuthoringOps.PreparedReverseLine prepared =
                    authoringOps.prepareReverseLine(resolver, scene, track, lineControllerGuid);
            final String[] reversedGuid = new String[1];
            final String subjectId = identity + ":parameter-controller:reverse-line:" + lineControllerGuid;
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(REVERSE_LINE_OPERATION_ID, REVERSE_LINE_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(REVERSE_LINE_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> reversedGuid[0] = authoringOps.admitReverseLine(
                                    resolver, authoringRuntime, edit, scene, track, transactionLabel, prepared))
                            .mutate(() -> {})
                            .verifyApplied(() -> reversedGuid[0] != null
                                    && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), reversedGuid[0])
                                            != null
                                    && hostSupport.findMarkerByGuid(resolver, prepared.groupSet(), lineControllerGuid)
                                            == null)
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, REVERSE_LINE_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return reversedGuid[0];
        }

        @Override
        public void setCalculationOrderOnEdt(
                final EditorModelGuard modelGuard,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object scene,
                final Object model,
                final List<ParameterControllers.CalculationOrderUpdate> order) {
            final VerifiedMemberResolver resolver = hostSupport.resolver;
            final Object calcOrderSet =
                    hostSupport.handles().sceneSourceParamCtrlCalcOrderSet().invoke(scene);
            if (calcOrderSet == null) {
                throw new IllegalStateException("Editor ParamCtrlCalculationOrderSet is unavailable on the scene.");
            }
            final ParameterControllerReadSupport.PreparedCalculationOrder prepared =
                    readSupport.prepareCalculationOrder(resolver, scene, calcOrderSet, order);
            final String subjectId = identity + ":parameter-controller:calculation-order";
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(CALC_ORDER_OPERATION_ID, CALC_ORDER_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(CALC_ORDER_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> authoringOps.admitSetCalculationOrder(
                                    resolver, edit, transactionLabel, calcOrderSet, prepared, order))
                            .mutate(() -> {})
                            .verifyApplied(() ->
                                    readSupport.verifyCalculationOrderApplied(resolver, scene, calcOrderSet, order))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, CALC_ORDER_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
        }
    }
}
