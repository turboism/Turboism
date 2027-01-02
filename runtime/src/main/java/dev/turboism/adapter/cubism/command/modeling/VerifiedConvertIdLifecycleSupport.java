package dev.turboism.adapter.cubism.command.modeling;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorConvertIdModelRequest;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Aggregated per-scope {@code BeforeVeto} and lifecycle coordinator for {@code CONVERT_ID_MODEL}.
 *
 * <p>Emits at most one {@code BeforeVeto} per non-empty target scope ({@code PART}, {@code
 * DEFORMER}, {@code ART_MESH}, {@code ART_PATH}, {@code PARAMETER}, {@code PARAMETER_GROUP})
 * before any host {@code setId} write executes, preventing O(N) IPC storms while preserving
 * fail-closed veto semantics.</p>
 */
public final class VerifiedConvertIdLifecycleSupport {

    private static final List<EditorConvertIdModelRequest.TargetScope> SCOPE_ORDER = List.of(
            EditorConvertIdModelRequest.TargetScope.PARAMETER,
            EditorConvertIdModelRequest.TargetScope.PART,
            EditorConvertIdModelRequest.TargetScope.DEFORMER,
            EditorConvertIdModelRequest.TargetScope.ART_MESH,
            EditorConvertIdModelRequest.TargetScope.ART_PATH,
            EditorConvertIdModelRequest.TargetScope.PARAMETER_GROUP);

    private VerifiedConvertIdLifecycleSupport() {}

    /**
     * Evaluates aggregated per-scope {@code BeforeVeto} checks and executes {@code writeOp}
     * wrapped in matching {@code Before}/{@code On}/{@code After} phases when admitted.
     *
     * @param request the ID conversion request
     * @param plannedChanges the non-empty list of planned ID changes
     * @param scopeOf extracts the target scope for each planned change
     * @param parameterIdsExtractor extracts parameter IDs from parameter-scope planned changes
     * @param objectLifecycle optional model-object lifecycle hook
     * @param paramLifecycle optional parameter-structure lifecycle hook
     * @param modelIdentity optional canonical model identity
     * @param writeOp the underlying host ID write operation
     * @param <T> the planned change element type
     * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
     */
    public static <T> EditorCommandResult execute(
            final EditorConvertIdModelRequest request,
            final List<T> plannedChanges,
            final Function<T, EditorConvertIdModelRequest.TargetScope> scopeOf,
            final Function<List<T>, List<ParameterId>> parameterIdsExtractor,
            final EditorCommandLifecycleHooks.ModelObjectLifecycle objectLifecycle,
            final EditorCommandLifecycleHooks.ParameterStructureLifecycle paramLifecycle,
            final String modelIdentity,
            final Supplier<EditorCommandResult> writeOp) {
        final Map<EditorConvertIdModelRequest.TargetScope, List<T>> grouped =
                new EnumMap<>(EditorConvertIdModelRequest.TargetScope.class);
        for (T change : plannedChanges) {
            grouped.computeIfAbsent(scopeOf.apply(change), ignored -> new ArrayList<>())
                    .add(change);
        }
        final boolean publishObjectEvents = objectLifecycle != null && !objectLifecycle.isActiveOnCurrentThread();
        final String detailPrefix = "convertIdModel:" + request.direction() + ":count=";

        final List<ModelObjectKind> admittedObjectKinds = new ArrayList<>();
        final List<Optional<String>> admittedObjectDetails = new ArrayList<>();
        List<ParameterId> admittedParamIds = List.of();
        Optional<String> admittedGroupDetail = Optional.empty();
        boolean hasParameterScope = false;
        boolean hasParameterGroupScope = false;

        for (EditorConvertIdModelRequest.TargetScope scope : SCOPE_ORDER) {
            final List<T> scopeChanges = grouped.get(scope);
            if (scopeChanges == null || scopeChanges.isEmpty()) {
                continue;
            }
            final Optional<String> detail = Optional.of(detailPrefix + scopeChanges.size());
            final ModelObjectKind objectKind = modelObjectKindOf(scope);
            if (objectKind != null) {
                if (publishObjectEvents) {
                    if (objectLifecycle.vetoRename(objectKind, detail).isPresent()) {
                        return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
                    }
                    admittedObjectKinds.add(objectKind);
                    admittedObjectDetails.add(detail);
                }
            } else if (scope == EditorConvertIdModelRequest.TargetScope.PARAMETER) {
                if (paramLifecycle != null) {
                    final List<ParameterId> paramIds = parameterIdsExtractor.apply(scopeChanges);
                    if (paramLifecycle
                            .veto(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                    modelIdentity,
                                    paramIds,
                                    Optional.empty())
                            .isPresent()) {
                        return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
                    }
                    hasParameterScope = true;
                    admittedParamIds = paramIds;
                }
            } else if (scope == EditorConvertIdModelRequest.TargetScope.PARAMETER_GROUP) {
                if (paramLifecycle != null) {
                    if (paramLifecycle
                            .veto(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_GROUP,
                                    modelIdentity,
                                    List.of(),
                                    detail)
                            .isPresent()) {
                        return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
                    }
                    hasParameterGroupScope = true;
                    admittedGroupDetail = detail;
                }
            }
        }

        final boolean emitParamScope = hasParameterScope;
        final List<ParameterId> paramIdsForEvents = admittedParamIds;
        final boolean emitGroupScope = hasParameterGroupScope;
        final Optional<String> groupDetailForEvents = admittedGroupDetail;

        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    for (int i = 0; i < admittedObjectKinds.size(); i++) {
                        objectLifecycle.beforeRename(admittedObjectKinds.get(i), admittedObjectDetails.get(i));
                    }
                    if (emitParamScope) {
                        paramLifecycle.before(
                                ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                modelIdentity,
                                paramIdsForEvents,
                                Optional.empty());
                    }
                    if (emitGroupScope) {
                        paramLifecycle.before(
                                ParameterStructureLifecycleEvent.Operation.RENAME_GROUP,
                                modelIdentity,
                                List.of(),
                                groupDetailForEvents);
                    }
                    boolean succeeded = false;
                    try {
                        final EditorCommandResult result = !admittedObjectKinds.isEmpty()
                                ? objectLifecycle.runWithinActiveScope(writeOp)
                                : writeOp.get();
                        succeeded = result != null && result.executed();
                        if (succeeded) {
                            for (int i = 0; i < admittedObjectKinds.size(); i++) {
                                objectLifecycle.onRename(admittedObjectKinds.get(i), admittedObjectDetails.get(i));
                            }
                            if (emitParamScope) {
                                paramLifecycle.on(
                                        ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                        modelIdentity,
                                        paramIdsForEvents,
                                        Optional.empty());
                            }
                            if (emitGroupScope) {
                                paramLifecycle.on(
                                        ParameterStructureLifecycleEvent.Operation.RENAME_GROUP,
                                        modelIdentity,
                                        List.of(),
                                        groupDetailForEvents);
                            }
                        }
                        return result;
                    } finally {
                        for (int i = 0; i < admittedObjectKinds.size(); i++) {
                            objectLifecycle.afterRename(
                                    admittedObjectKinds.get(i), succeeded, admittedObjectDetails.get(i));
                        }
                        if (emitParamScope) {
                            paramLifecycle.after(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                    modelIdentity,
                                    paramIdsForEvents,
                                    Optional.empty(),
                                    succeeded);
                        }
                        if (emitGroupScope) {
                            paramLifecycle.after(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_GROUP,
                                    modelIdentity,
                                    List.of(),
                                    groupDetailForEvents,
                                    succeeded);
                        }
                    }
                },
                result -> result != null && result.executed());
    }

    private static ModelObjectKind modelObjectKindOf(final EditorConvertIdModelRequest.TargetScope scope) {
        return switch (scope) {
            case PART -> ModelObjectKind.PART;
            case DEFORMER -> ModelObjectKind.WARP_DEFORMER;
            case ART_MESH -> ModelObjectKind.ART_MESH;
            case ART_PATH -> ModelObjectKind.ART_PATH;
            case PARAMETER, PARAMETER_GROUP -> null;
        };
    }
}
