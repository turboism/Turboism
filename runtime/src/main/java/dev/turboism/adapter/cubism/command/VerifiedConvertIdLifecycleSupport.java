package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorConvertIdModelRequest;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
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
final class VerifiedConvertIdLifecycleSupport {

    private static final List<EditorConvertIdModelRequest.TargetScope> SCOPE_ORDER = List.of(
            EditorConvertIdModelRequest.TargetScope.PARAMETER,
            EditorConvertIdModelRequest.TargetScope.PART,
            EditorConvertIdModelRequest.TargetScope.DEFORMER,
            EditorConvertIdModelRequest.TargetScope.ART_MESH,
            EditorConvertIdModelRequest.TargetScope.ART_PATH,
            EditorConvertIdModelRequest.TargetScope.PARAMETER_GROUP);

    private VerifiedConvertIdLifecycleSupport() {}

    static <T> EditorCommandResult execute(
            final EditorConvertIdModelRequest request,
            final List<T> plannedChanges,
            final Function<T, EditorConvertIdModelRequest.TargetScope> scopeOf,
            final Function<List<T>, List<ParameterId>> parameterIdsExtractor,
            final ModelObjectLifecycleEvents objectEvents,
            final ParameterStructureLifecycleEvents paramEvents,
            final String modelIdentity,
            final Supplier<EditorCommandResult> writeOp) {
        final Map<EditorConvertIdModelRequest.TargetScope, List<T>> grouped =
                new EnumMap<>(EditorConvertIdModelRequest.TargetScope.class);
        for (T change : plannedChanges) {
            grouped.computeIfAbsent(scopeOf.apply(change), ignored -> new ArrayList<>())
                    .add(change);
        }
        final boolean publishObjectEvents = objectEvents != null && !objectEvents.isActiveOnCurrentThread();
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
                    if (objectEvents
                            .veto(
                                    ModelObjectLifecycleEvent.Operation.RENAME,
                                    objectKind,
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty(),
                                    detail)
                            .isPresent()) {
                        return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
                    }
                    admittedObjectKinds.add(objectKind);
                    admittedObjectDetails.add(detail);
                }
            } else if (scope == EditorConvertIdModelRequest.TargetScope.PARAMETER) {
                if (paramEvents != null) {
                    final List<ParameterId> paramIds = parameterIdsExtractor.apply(scopeChanges);
                    if (paramEvents
                            .veto(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                    modelIdentity,
                                    paramIds,
                                    Optional.empty(),
                                    Optional.empty())
                            .isPresent()) {
                        return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
                    }
                    hasParameterScope = true;
                    admittedParamIds = paramIds;
                }
            } else if (scope == EditorConvertIdModelRequest.TargetScope.PARAMETER_GROUP) {
                if (paramEvents != null) {
                    if (paramEvents
                            .veto(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_GROUP,
                                    modelIdentity,
                                    List.of(),
                                    Optional.empty(),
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
                        objectEvents.before(
                                ModelObjectLifecycleEvent.Operation.RENAME,
                                admittedObjectKinds.get(i),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                admittedObjectDetails.get(i));
                    }
                    if (emitParamScope) {
                        paramEvents.before(
                                ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                modelIdentity,
                                paramIdsForEvents,
                                Optional.empty(),
                                Optional.empty());
                    }
                    if (emitGroupScope) {
                        paramEvents.before(
                                ParameterStructureLifecycleEvent.Operation.RENAME_GROUP,
                                modelIdentity,
                                List.of(),
                                Optional.empty(),
                                groupDetailForEvents);
                    }
                    boolean succeeded = false;
                    try {
                        final EditorCommandResult result = !admittedObjectKinds.isEmpty()
                                ? objectEvents.runWithinActiveScope(writeOp)
                                : writeOp.get();
                        succeeded = result != null && result.executed();
                        if (succeeded) {
                            for (int i = 0; i < admittedObjectKinds.size(); i++) {
                                objectEvents.on(
                                        ModelObjectLifecycleEvent.Operation.RENAME,
                                        admittedObjectKinds.get(i),
                                        Optional.empty(),
                                        Optional.empty(),
                                        Optional.empty(),
                                        admittedObjectDetails.get(i));
                            }
                            if (emitParamScope) {
                                paramEvents.on(
                                        ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                        modelIdentity,
                                        paramIdsForEvents,
                                        Optional.empty(),
                                        Optional.empty());
                            }
                            if (emitGroupScope) {
                                paramEvents.on(
                                        ParameterStructureLifecycleEvent.Operation.RENAME_GROUP,
                                        modelIdentity,
                                        List.of(),
                                        Optional.empty(),
                                        groupDetailForEvents);
                            }
                        }
                        return result;
                    } finally {
                        for (int i = 0; i < admittedObjectKinds.size(); i++) {
                            objectEvents.after(
                                    ModelObjectLifecycleEvent.Operation.RENAME,
                                    admittedObjectKinds.get(i),
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty(),
                                    succeeded,
                                    admittedObjectDetails.get(i));
                        }
                        if (emitParamScope) {
                            paramEvents.after(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                    modelIdentity,
                                    paramIdsForEvents,
                                    Optional.empty(),
                                    Optional.empty(),
                                    succeeded);
                        }
                        if (emitGroupScope) {
                            paramEvents.after(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_GROUP,
                                    modelIdentity,
                                    List.of(),
                                    Optional.empty(),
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
