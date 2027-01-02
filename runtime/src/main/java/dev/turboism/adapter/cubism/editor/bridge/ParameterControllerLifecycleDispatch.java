package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.Operation;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent.ScopeKind;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Shared four-phase lifecycle dispatch helpers for Parameter Controller bridge mutations.
 */
public final class ParameterControllerLifecycleDispatch {

    private ParameterControllerLifecycleDispatch() {}

    /**
     * Normalizes a scoped subject identifier, falling back to {@code fallbackIdentity} when blank.
     *
     * @param subjectId explicit track or scene subject identifier, may be {@code null}
     * @param fallbackIdentity model identity fallback
     * @return non-blank subject identifier
     */
    public static String normalizedSubject(final String subjectId, final String fallbackIdentity) {
        return subjectId != null && !subjectId.isBlank() ? subjectId : fallbackIdentity;
    }

    private static Optional<String> optionalNonBlank(final String value) {
        return value != null && !value.isBlank() ? Optional.of(value) : Optional.empty();
    }

    private static List<String> singletonOrEmpty(final String value) {
        return value != null && !value.isBlank() ? List.of(value) : List.of();
    }

    /**
     * Runs four-phase lifecycle orchestration for {@link Operation#UPSERT_POINT}.
     *
     * @param events lifecycle event dispatcher
     * @param identity owning model identity
     * @param scopeKind target lifecycle scope kind
     * @param subjectId explicit track or scene subject identifier, may be {@code null}
     * @param spec point upsert specification
     * @param label human-readable operation label
     * @param action host mutation supplier returning the point GUID
     * @return resolved point GUID
     */
    public static String upsertPoint(
            final ParameterControllerLifecycleEvents events,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final ParameterControllers.PointSpec spec,
            final String label,
            final Supplier<String> action) {
        final Optional<String> beforePointGuid = optionalNonBlank(spec.pointGuid());
        return events.runVetoedLifecycle(
                Operation.UPSERT_POINT,
                identity,
                scopeKind,
                normalizedSubject(subjectId, identity),
                List.of(),
                beforePointGuid,
                Optional.empty(),
                label,
                action,
                ignored -> List.of(),
                result -> optionalNonBlank(result).or(() -> beforePointGuid));
    }

    /**
     * Runs four-phase lifecycle orchestration for {@link Operation#MOVE_POINT}.
     *
     * @param events lifecycle event dispatcher
     * @param identity owning model identity
     * @param scopeKind target lifecycle scope kind
     * @param subjectId explicit track or scene subject identifier, may be {@code null}
     * @param pointGuid target point GUID
     * @param label human-readable operation label
     * @param action host mutation action
     */
    public static void movePoint(
            final ParameterControllerLifecycleEvents events,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final String pointGuid,
            final String label,
            final Runnable action) {
        events.runVetoedVoidLifecycle(
                Operation.MOVE_POINT,
                identity,
                scopeKind,
                normalizedSubject(subjectId, identity),
                List.of(),
                Optional.of(pointGuid),
                Optional.empty(),
                label,
                action);
    }

    /**
     * Runs four-phase lifecycle orchestration for {@link Operation#REMOVE_POINT}.
     *
     * @param events lifecycle event dispatcher
     * @param identity owning model identity
     * @param scopeKind target lifecycle scope kind
     * @param subjectId explicit track or scene subject identifier, may be {@code null}
     * @param pointGuid target point GUID
     * @param label human-readable operation label
     * @param action host mutation action
     */
    public static void removePoint(
            final ParameterControllerLifecycleEvents events,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final String pointGuid,
            final String label,
            final Runnable action) {
        events.runVetoedVoidLifecycle(
                Operation.REMOVE_POINT,
                identity,
                scopeKind,
                normalizedSubject(subjectId, identity),
                List.of(),
                Optional.of(pointGuid),
                Optional.empty(),
                label,
                action);
    }

    /**
     * Runs four-phase lifecycle orchestration for {@link Operation#UPSERT_CONTROLLER}.
     *
     * @param events lifecycle event dispatcher
     * @param identity owning model identity
     * @param scopeKind target lifecycle scope kind
     * @param subjectId explicit track or scene subject identifier, may be {@code null}
     * @param spec controller upsert specification
     * @param label human-readable operation label
     * @param action host mutation supplier returning the controller GUID
     */
    public static void upsertController(
            final ParameterControllerLifecycleEvents events,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final ParameterControllers.ControllerSpec spec,
            final String label,
            final Supplier<String> action) {
        final List<String> beforeGuids = singletonOrEmpty(spec.controllerGuid());
        events.runVetoedLifecycle(
                Operation.UPSERT_CONTROLLER,
                identity,
                scopeKind,
                normalizedSubject(subjectId, identity),
                beforeGuids,
                Optional.empty(),
                Optional.empty(),
                label,
                action,
                result -> {
                    final List<String> resolved = singletonOrEmpty(result);
                    return resolved.isEmpty() ? beforeGuids : resolved;
                },
                ignored -> Optional.empty());
    }

    /**
     * Runs four-phase lifecycle orchestration for {@link Operation#REMOVE_CONTROLLER}.
     *
     * @param events lifecycle event dispatcher
     * @param identity owning model identity
     * @param scopeKind target lifecycle scope kind
     * @param subjectId explicit track or scene subject identifier, may be {@code null}
     * @param markerId target controller marker identifier
     * @param label human-readable operation label
     * @param action host mutation action
     */
    public static void removeController(
            final ParameterControllerLifecycleEvents events,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final String markerId,
            final String label,
            final Runnable action) {
        events.runVetoedVoidLifecycle(
                Operation.REMOVE_CONTROLLER,
                identity,
                scopeKind,
                normalizedSubject(subjectId, identity),
                singletonOrEmpty(markerId),
                Optional.empty(),
                Optional.empty(),
                label,
                action);
    }

    /**
     * Runs four-phase lifecycle orchestration for {@link Operation#IMPORT_JSON}.
     *
     * @param events lifecycle event dispatcher
     * @param identity owning model identity
     * @param scopeKind target lifecycle scope kind
     * @param subjectId explicit track or scene subject identifier, may be {@code null}
     * @param label human-readable operation label
     * @param action host mutation action
     */
    public static void importJson(
            final ParameterControllerLifecycleEvents events,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final String label,
            final Runnable action) {
        events.runVetoedVoidLifecycle(
                Operation.IMPORT_JSON,
                identity,
                scopeKind,
                normalizedSubject(subjectId, identity),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                label,
                action);
    }

    /**
     * Runs four-phase lifecycle orchestration for {@link Operation#CONVERT_TO_LINE_CONTROLLER}.
     *
     * @param events lifecycle event dispatcher
     * @param identity owning model identity
     * @param scopeKind target lifecycle scope kind
     * @param subjectId explicit track or scene subject identifier, may be {@code null}
     * @param startControllerGuid start controller GUID
     * @param endControllerGuid end controller GUID
     * @param label human-readable operation label
     * @param action host mutation supplier returning the created line controller GUID
     * @return created line controller GUID
     */
    public static String convertToLineController(
            final ParameterControllerLifecycleEvents events,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final String startControllerGuid,
            final String endControllerGuid,
            final String label,
            final Supplier<String> action) {
        final List<String> beforeGuids = List.of(startControllerGuid, endControllerGuid);
        return events.runVetoedLifecycle(
                Operation.CONVERT_TO_LINE_CONTROLLER,
                identity,
                scopeKind,
                normalizedSubject(subjectId, identity),
                beforeGuids,
                Optional.empty(),
                Optional.empty(),
                label,
                action,
                result -> {
                    final List<String> resolved = singletonOrEmpty(result);
                    return resolved.isEmpty() ? beforeGuids : resolved;
                },
                ignored -> Optional.empty());
    }

    /**
     * Runs four-phase lifecycle orchestration for {@link Operation#SPLIT_LINE_CONTROLLER}.
     *
     * @param events lifecycle event dispatcher
     * @param identity owning model identity
     * @param scopeKind target lifecycle scope kind
     * @param subjectId explicit track or scene subject identifier, may be {@code null}
     * @param lineControllerGuid target line controller GUID
     * @param label human-readable operation label
     * @param action host mutation supplier returning resulting controller GUIDs
     * @return resulting controller GUIDs
     */
    public static List<String> splitLineController(
            final ParameterControllerLifecycleEvents events,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final String lineControllerGuid,
            final String label,
            final Supplier<List<String>> action) {
        final List<String> beforeGuids = singletonOrEmpty(lineControllerGuid);
        return events.runVetoedLifecycle(
                Operation.SPLIT_LINE_CONTROLLER,
                identity,
                scopeKind,
                normalizedSubject(subjectId, identity),
                beforeGuids,
                Optional.empty(),
                Optional.empty(),
                label,
                action,
                result -> result != null && !result.isEmpty() ? result : beforeGuids,
                ignored -> Optional.empty());
    }

    /**
     * Runs four-phase lifecycle orchestration for {@link Operation#REVERSE_LINE_CONTROLLER_DIRECTION}.
     *
     * @param events lifecycle event dispatcher
     * @param identity owning model identity
     * @param scopeKind target lifecycle scope kind
     * @param subjectId explicit track or scene subject identifier, may be {@code null}
     * @param lineControllerGuid target line controller GUID
     * @param label human-readable operation label
     * @param action host mutation supplier returning the reversed controller GUID
     * @return reversed controller GUID
     */
    public static String reverseLineControllerDirection(
            final ParameterControllerLifecycleEvents events,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final String lineControllerGuid,
            final String label,
            final Supplier<String> action) {
        final List<String> beforeGuids = singletonOrEmpty(lineControllerGuid);
        return events.runVetoedLifecycle(
                Operation.REVERSE_LINE_CONTROLLER_DIRECTION,
                identity,
                scopeKind,
                normalizedSubject(subjectId, identity),
                beforeGuids,
                Optional.empty(),
                Optional.empty(),
                label,
                action,
                result -> {
                    final List<String> resolved = singletonOrEmpty(result);
                    return resolved.isEmpty() ? beforeGuids : resolved;
                },
                ignored -> Optional.empty());
    }

    /**
     * Runs four-phase lifecycle orchestration for {@link Operation#SET_CALCULATION_ORDER}.
     *
     * @param events lifecycle event dispatcher
     * @param identity owning model identity
     * @param scopeKind target lifecycle scope kind
     * @param subjectId explicit track or scene subject identifier, may be {@code null}
     * @param order requested calculation order updates
     * @param label human-readable operation label
     * @param action host mutation action
     */
    public static void setCalculationOrder(
            final ParameterControllerLifecycleEvents events,
            final String identity,
            final ScopeKind scopeKind,
            final String subjectId,
            final List<ParameterControllers.CalculationOrderUpdate> order,
            final String label,
            final Runnable action) {
        final List<String> headGuids = order.stream()
                .map(ParameterControllers.CalculationOrderUpdate::headControllerGuid)
                .toList();
        events.runVetoedVoidLifecycle(
                Operation.SET_CALCULATION_ORDER,
                identity,
                scopeKind,
                normalizedSubject(subjectId, identity),
                headGuids,
                Optional.empty(),
                Optional.of(order.size()),
                label,
                action);
    }

    static void dispatchUpsertController(
            final ParameterControllerWriteDispatchSupport support,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final ParameterControllers.ControllerSpec spec) {
        support.authoringOps().validateUpsertControllerArgs(support.resolver(), authoringRuntime, spec);
        upsertController(
                support.lifecycleEvents(),
                identity,
                ScopeKind.MODEL,
                identity,
                spec,
                ParameterControllerAliases.UPSERT_WRITE_LABEL,
                () -> support.dispatchForModel(
                        ParameterControllerAliases.UPSERT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> support.writeExecutor()
                                .upsertControllerOnEdt(
                                        modelGuard, authoringRuntime, identity, st.scene(), st.track(), model, spec)));
    }

    static void dispatchUpsertControllerForTrack(
            final ParameterControllerWriteDispatchSupport support,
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
        support.authoringOps().validateUpsertControllerArgs(support.resolver(), authoringRuntime, spec);
        upsertController(
                support.lifecycleEvents(),
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                spec,
                ParameterControllerAliases.UPSERT_WRITE_LABEL,
                () -> support.dispatchForTarget(
                        ParameterControllerAliases.UPSERT_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> support.writeExecutor()
                                .upsertControllerOnEdt(
                                        modelGuard, authoringRuntime, identity, scene, track, model, spec)));
    }

    static void dispatchRemoveController(
            final ParameterControllerWriteDispatchSupport support,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String markerId) {
        support.authoringOps().validateRemoveControllerArgs(markerId, authoringRuntime);
        removeController(
                support.lifecycleEvents(),
                identity,
                ScopeKind.MODEL,
                identity,
                markerId,
                ParameterControllerAliases.REMOVE_WRITE_LABEL,
                () -> support.dispatchVoidForModel(
                        ParameterControllerAliases.REMOVE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> support.writeExecutor()
                                .removeControllerOnEdt(
                                        modelGuard,
                                        authoringRuntime,
                                        identity,
                                        st.scene(),
                                        st.track(),
                                        model,
                                        markerId)));
    }

    static void dispatchRemoveControllerForTrack(
            final ParameterControllerWriteDispatchSupport support,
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
        support.authoringOps().validateRemoveControllerArgs(markerId, authoringRuntime);
        removeController(
                support.lifecycleEvents(),
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                markerId,
                ParameterControllerAliases.REMOVE_WRITE_LABEL,
                () -> support.dispatchVoidForTarget(
                        ParameterControllerAliases.REMOVE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> support.writeExecutor()
                                .removeControllerOnEdt(
                                        modelGuard, authoringRuntime, identity, scene, track, model, markerId)));
    }

    static String dispatchConvertToLineController(
            final ParameterControllerWriteDispatchSupport support,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String startControllerGuid,
            final String endControllerGuid) {
        support.authoringOps().validateConvertToLineArgs(startControllerGuid, endControllerGuid, authoringRuntime);
        return convertToLineController(
                support.lifecycleEvents(),
                identity,
                ScopeKind.MODEL,
                identity,
                startControllerGuid,
                endControllerGuid,
                ParameterControllerAliases.CONVERT_LINE_WRITE_LABEL,
                () -> support.dispatchForModel(
                        ParameterControllerAliases.CONVERT_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> support.writeExecutor()
                                .convertToLineControllerOnEdt(
                                        modelGuard,
                                        authoringRuntime,
                                        identity,
                                        st.scene(),
                                        st.track(),
                                        model,
                                        startControllerGuid,
                                        endControllerGuid)));
    }

    static String dispatchConvertToLineControllerForTrack(
            final ParameterControllerWriteDispatchSupport support,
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
        support.authoringOps().validateConvertToLineArgs(startControllerGuid, endControllerGuid, authoringRuntime);
        return convertToLineController(
                support.lifecycleEvents(),
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                startControllerGuid,
                endControllerGuid,
                ParameterControllerAliases.CONVERT_LINE_WRITE_LABEL,
                () -> support.dispatchForTarget(
                        ParameterControllerAliases.CONVERT_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> support.writeExecutor()
                                .convertToLineControllerOnEdt(
                                        modelGuard,
                                        authoringRuntime,
                                        identity,
                                        scene,
                                        track,
                                        model,
                                        startControllerGuid,
                                        endControllerGuid)));
    }

    static List<String> dispatchSplitLineController(
            final ParameterControllerWriteDispatchSupport support,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        support.authoringOps().validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return splitLineController(
                support.lifecycleEvents(),
                identity,
                ScopeKind.MODEL,
                identity,
                lineControllerGuid,
                ParameterControllerAliases.SPLIT_LINE_WRITE_LABEL,
                () -> support.dispatchForModel(
                        ParameterControllerAliases.SPLIT_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> support.writeExecutor()
                                .splitLineControllerOnEdt(
                                        modelGuard,
                                        authoringRuntime,
                                        identity,
                                        st.scene(),
                                        st.track(),
                                        model,
                                        lineControllerGuid)));
    }

    static List<String> dispatchSplitLineControllerForTrack(
            final ParameterControllerWriteDispatchSupport support,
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
        support.authoringOps().validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return splitLineController(
                support.lifecycleEvents(),
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                lineControllerGuid,
                ParameterControllerAliases.SPLIT_LINE_WRITE_LABEL,
                () -> support.dispatchForTarget(
                        ParameterControllerAliases.SPLIT_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> support.writeExecutor()
                                .splitLineControllerOnEdt(
                                        modelGuard,
                                        authoringRuntime,
                                        identity,
                                        scene,
                                        track,
                                        model,
                                        lineControllerGuid)));
    }

    static String dispatchReverseLineControllerDirection(
            final ParameterControllerWriteDispatchSupport support,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final String lineControllerGuid) {
        support.authoringOps().validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return reverseLineControllerDirection(
                support.lifecycleEvents(),
                identity,
                ScopeKind.MODEL,
                identity,
                lineControllerGuid,
                ParameterControllerAliases.REVERSE_LINE_WRITE_LABEL,
                () -> support.dispatchForModel(
                        ParameterControllerAliases.REVERSE_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> support.writeExecutor()
                                .reverseLineControllerDirectionOnEdt(
                                        modelGuard,
                                        authoringRuntime,
                                        identity,
                                        st.scene(),
                                        st.track(),
                                        model,
                                        lineControllerGuid)));
    }

    static String dispatchReverseLineControllerDirectionForTrack(
            final ParameterControllerWriteDispatchSupport support,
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
        support.authoringOps().validateLineControllerGuidArgs(lineControllerGuid, authoringRuntime);
        return reverseLineControllerDirection(
                support.lifecycleEvents(),
                identity,
                ScopeKind.ANIMATION_TRACK,
                trackGuid,
                lineControllerGuid,
                ParameterControllerAliases.REVERSE_LINE_WRITE_LABEL,
                () -> support.dispatchForTarget(
                        ParameterControllerAliases.REVERSE_LINE_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> support.writeExecutor()
                                .reverseLineControllerDirectionOnEdt(
                                        modelGuard,
                                        authoringRuntime,
                                        identity,
                                        scene,
                                        track,
                                        model,
                                        lineControllerGuid)));
    }

    static void dispatchSetCalculationOrder(
            final ParameterControllerWriteDispatchSupport support,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final List<ParameterControllers.CalculationOrderUpdate> order) {
        support.authoringOps().validateSetCalculationOrderArgs(order, authoringRuntime);
        setCalculationOrder(
                support.lifecycleEvents(),
                identity,
                ScopeKind.MODEL,
                identity,
                order,
                ParameterControllerAliases.CALC_ORDER_WRITE_LABEL,
                () -> support.dispatchVoidForModel(
                        ParameterControllerAliases.CALC_ORDER_WRITE_LABEL,
                        modelGuard,
                        identity,
                        modelSource,
                        model,
                        st -> support.writeExecutor()
                                .setCalculationOrderOnEdt(
                                        modelGuard, authoringRuntime, identity, st.scene(), model, order)));
    }

    static void dispatchSetCalculationOrderForScene(
            final ParameterControllerWriteDispatchSupport support,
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
        support.authoringOps().validateSetCalculationOrderArgs(order, authoringRuntime);
        setCalculationOrder(
                support.lifecycleEvents(),
                identity,
                scopeKind,
                subjectId,
                order,
                ParameterControllerAliases.CALC_ORDER_WRITE_LABEL,
                () -> support.dispatchVoidForTarget(
                        ParameterControllerAliases.CALC_ORDER_WRITE_LABEL,
                        modelGuard,
                        identity,
                        model,
                        () -> support.writeExecutor()
                                .setCalculationOrderOnEdt(
                                        modelGuard, authoringRuntime, identity, scene, model, order)));
    }
}
