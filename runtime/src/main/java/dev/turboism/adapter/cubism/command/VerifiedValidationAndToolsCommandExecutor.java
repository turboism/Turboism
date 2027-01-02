package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleHooks;
import dev.turboism.adapter.cubism.command.modeling.VerifiedConvertIdLifecycleSupport;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorConvertIdModelRequest;
import dev.turboism.sdk.cubism.command.EditorDeformerValidationResult;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsResult;
import dev.turboism.sdk.cubism.command.EditorParameterMappingValidationResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorShowViewerRequest;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.DeformerValidationReport;
import dev.turboism.sdk.cubism.model.ModelStatistics;
import dev.turboism.sdk.cubism.model.ParameterMappingReport;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Domain-scoped headless executor for validation, conversion, statistics, and viewer commands:
 * {@code VALIDATE_DEFORMER_DIALOG}, {@code VALIDATE_PARAMETER_MAPPING_DIALOG},
 * {@code CONVERT_ID_MODEL}, {@code MODELING_STATISTICS}, and {@code SHOW_VIEWER}.
 *
 * <p>All commands are gated on the independent {@link EditorCommandExtendedVerificationManifest}
 * slice and resolve exact version-verified host delegates with zero hardcoded obfuscated names,
 * zero modal Swing dialogs, and zero timer/polling constructs.</p>
 */
final class VerifiedValidationAndToolsCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.VALIDATE_DEFORMER_DIALOG,
            EditorParameterizedCommand.VALIDATE_PARAMETER_MAPPING_DIALOG,
            EditorParameterizedCommand.CONVERT_ID_MODEL,
            EditorParameterizedCommand.MODELING_STATISTICS,
            EditorParameterizedCommand.SHOW_VIEWER);

    private static final Set<String> VALIDATE_DEFORMER_ALIASES =
            Set.of(Aliases.EXTENDED_MAIN_FRAME_VIEW_CTRL, Aliases.EXTENDED_VALIDATE_DEFORMER_DIALOG);
    private static final Set<String> VALIDATE_PARAMETER_MAPPING_ALIASES =
            Set.of(Aliases.EXTENDED_MAIN_FRAME_VIEW_CTRL, Aliases.EXTENDED_VALIDATE_PARAMETER_MAPPING_DIALOG);
    private static final Set<String> CONVERT_ID_MODEL_ALIASES = Set.of(
            Aliases.EXTENDED_ID_CONVERTER_ENGINE_INSTANCE,
            Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_TO_21,
            Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_TO_30,
            Aliases.EXTENDED_MODEL_SOURCE_GET_HANDLER,
            Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES,
            Aliases.EXTENDED_MODEL_HANDLER_CREATE_UNIQUE_ID,
            Aliases.EXTENDED_ID_MAP_CTOR,
            Aliases.EXTENDED_ID_MAP_REGISTER,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARTS,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_DEFORMERS,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_ART_MESHES,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_ART_PATHS,
            Aliases.EXTENDED_MODEL_SOURCE_GET_PARAMETER_GROUP_SET,
            Aliases.EXTENDED_PARAMETER_GROUP_SET_GET_GROUPS,
            Aliases.EXTENDED_PARAMETER_GET_ID,
            Aliases.EXTENDED_PARAMETER_SET_ID,
            Aliases.EXTENDED_PARAMETER_ID_CTOR,
            Aliases.EXTENDED_PART_GET_ID,
            Aliases.EXTENDED_PART_SET_ID,
            Aliases.EXTENDED_PART_ID_CTOR,
            Aliases.EXTENDED_DEFORMER_GET_ID,
            Aliases.EXTENDED_DEFORMER_SET_ID,
            Aliases.EXTENDED_DEFORMER_ID_CTOR,
            Aliases.EXTENDED_DRAWABLE_GET_ID,
            Aliases.EXTENDED_DRAWABLE_SET_ID,
            Aliases.EXTENDED_DRAWABLE_ID_CTOR,
            Aliases.EXTENDED_PARAMETER_GROUP_GET_ID,
            Aliases.EXTENDED_PARAMETER_GROUP_SET_ID,
            Aliases.EXTENDED_PARAMETER_GROUP_ID_CTOR,
            Aliases.EXTENDED_ID_GET_ID_STRING,
            Aliases.EXTENDED_VIEW_CONTEXT_GET_COMPLETE_PACK,
            Aliases.EXTENDED_COMPLETE_PACK_GET_UPDATE_MANAGER,
            Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_PART,
            Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_DEFORMER,
            Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_PARAMETER);

    private static final List<ScopeSpec> CONVERT_ID_SCOPES = List.of(
            new ScopeSpec(
                    EditorConvertIdModelRequest.TargetScope.PARAMETER,
                    GeneratedCommandExtendedCallSites::extendedParameterGetId,
                    GeneratedCommandExtendedCallSites::extendedParameterSetId,
                    GeneratedCommandExtendedCallSites::extendedParameterIdCtor),
            new ScopeSpec(
                    EditorConvertIdModelRequest.TargetScope.PART,
                    GeneratedCommandExtendedCallSites::extendedPartGetId,
                    GeneratedCommandExtendedCallSites::extendedPartSetId,
                    GeneratedCommandExtendedCallSites::extendedPartIdCtor),
            new ScopeSpec(
                    EditorConvertIdModelRequest.TargetScope.DEFORMER,
                    GeneratedCommandExtendedCallSites::extendedDeformerGetId,
                    GeneratedCommandExtendedCallSites::extendedDeformerSetId,
                    GeneratedCommandExtendedCallSites::extendedDeformerIdCtor),
            new ScopeSpec(
                    EditorConvertIdModelRequest.TargetScope.ART_MESH,
                    GeneratedCommandExtendedCallSites::extendedDrawableGetId,
                    GeneratedCommandExtendedCallSites::extendedDrawableSetId,
                    GeneratedCommandExtendedCallSites::extendedDrawableIdCtor),
            new ScopeSpec(
                    EditorConvertIdModelRequest.TargetScope.ART_PATH,
                    GeneratedCommandExtendedCallSites::extendedDrawableGetId,
                    GeneratedCommandExtendedCallSites::extendedDrawableSetId,
                    GeneratedCommandExtendedCallSites::extendedDrawableIdCtor),
            new ScopeSpec(
                    EditorConvertIdModelRequest.TargetScope.PARAMETER_GROUP,
                    GeneratedCommandExtendedCallSites::extendedParameterGroupGetId,
                    GeneratedCommandExtendedCallSites::extendedParameterGroupSetId,
                    GeneratedCommandExtendedCallSites::extendedParameterGroupIdCtor));
    private static final Set<String> MODELING_STATISTICS_ALIASES =
            Set.of(Aliases.EXTENDED_MODELING_STATISTICS_SET_AUTO_UPDATE);
    private static final Set<String> SHOW_VIEWER_REORGANIZE_ALIASES = Set.of(
            Aliases.EXTENDED_MODEL_SOURCE_GET_VIEWER_SETTING,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
            Aliases.EXTENDED_PARAMETER_GET_GUID,
            Aliases.EXTENDED_VIEWER_SETTING_GET_TRACK_CURSOR_SETTINGS,
            Aliases.EXTENDED_TRACK_CURSOR_SETTING_GET_GUID,
            Aliases.EXTENDED_TRACK_CURSOR_SETTING_GET_VALUE,
            Aliases.EXTENDED_TRACK_CURSOR_SETTING_GET_WEIGHT,
            Aliases.EXTENDED_VIEWER_SETTING_REORGANIZE);
    private static final Set<String> SHOW_VIEWER_LAUNCH_ALIASES = Set.of(Aliases.EXTENDED_APP_CTRL_SHOW_VIEWER);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver extendedCommandResolver;
    private final Supplier<CubismModel> activeModelSupplier;
    private final BooleanSupplier headlessChecker;
    private volatile EditorCommandLifecycleHooks.ModelObjectLifecycle modelObjectLifecycle;
    private volatile ParameterStructureLifecycleEvents parameterStructureLifecycleEvents;
    private volatile Supplier<String> modelIdentitySupplier;
    private volatile EditorCommandLifecycleHooks.ModelingCommandLifecycle modelingCommandLifecycle;

    VerifiedValidationAndToolsCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver extendedCommandResolver) {
        this(support, extendedCommandResolver, null, GraphicsEnvironment::isHeadless);
    }

    VerifiedValidationAndToolsCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver extendedCommandResolver,
            final Supplier<CubismModel> activeModelSupplier) {
        this(support, extendedCommandResolver, activeModelSupplier, GraphicsEnvironment::isHeadless);
    }

    VerifiedValidationAndToolsCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver extendedCommandResolver,
            final Supplier<CubismModel> activeModelSupplier,
            final BooleanSupplier headlessChecker) {
        this.support = Objects.requireNonNull(support, "support");
        this.extendedCommandResolver = extendedCommandResolver;
        this.activeModelSupplier = activeModelSupplier;
        this.headlessChecker = headlessChecker == null ? GraphicsEnvironment::isHeadless : headlessChecker;
    }

    void bindModelObjectLifecycle(final EditorCommandLifecycleHooks.ModelObjectLifecycle lifecycle) {
        this.modelObjectLifecycle = lifecycle;
    }

    void bindParameterStructureLifecycleEvents(
            final ParameterStructureLifecycleEvents events, final Supplier<String> modelIdentitySupplier) {
        this.parameterStructureLifecycleEvents = Objects.requireNonNull(events, "events");
        this.modelIdentitySupplier = modelIdentitySupplier;
    }

    void bindModelingCommandLifecycle(final EditorCommandLifecycleHooks.ModelingCommandLifecycle lifecycle) {
        this.modelingCommandLifecycle = lifecycle;
    }

    private EditorCommandResult executeWithModelingLifecycle(
            final ModelingCommandLifecycleEvent.Operation operation,
            final Optional<String> detail,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        return EditorCommandLifecycleHooks.executeWithModelingLifecycle(
                modelingCommandLifecycle, operation, detail, commandId, action);
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        return switch (request.command()) {
            case VALIDATE_DEFORMER_DIALOG ->
                executeDeformerValidation((EditorValidateDeformerDialogRequest) request)
                        .commandResult();
            case VALIDATE_PARAMETER_MAPPING_DIALOG ->
                executeParameterMappingValidation((EditorValidateParameterMappingDialogRequest) request)
                        .commandResult();
            case CONVERT_ID_MODEL -> convertIdModel((EditorConvertIdModelRequest) request);
            case MODELING_STATISTICS ->
                executeModelingStatistics((EditorModelingStatisticsRequest) request)
                        .commandResult();
            case SHOW_VIEWER -> showViewer((EditorShowViewerRequest) request);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    EditorDeformerValidationResult executeDeformerValidation(final EditorValidateDeformerDialogRequest request) {
        Objects.requireNonNull(request, "request");
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        VALIDATE_DEFORMER_ALIASES)) {
            return deformerValidationResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return deformerValidationResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        if (activeModelSupplier == null) {
            return deformerValidationResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        final CubismModel model = resolveActiveModel();
        if (model == null) {
            return deformerValidationResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final DeformerValidationReport report = model.validateDeformers();
        if (report == null) {
            return deformerValidationResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        return new EditorDeformerValidationResult(
                new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()), Optional.of(report));
    }

    EditorParameterMappingValidationResult executeParameterMappingValidation(
            final EditorValidateParameterMappingDialogRequest request) {
        Objects.requireNonNull(request, "request");
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        VALIDATE_PARAMETER_MAPPING_ALIASES)) {
            return parameterMappingResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return parameterMappingResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        if (activeModelSupplier == null) {
            return parameterMappingResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        final CubismModel model = resolveActiveModel();
        if (model == null) {
            return parameterMappingResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final ParameterMappingReport report = model.validateParameterMappings();
        if (report == null) {
            return parameterMappingResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        return new EditorParameterMappingValidationResult(
                new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()), Optional.of(report));
    }

    EditorModelingStatisticsResult executeModelingStatistics(final EditorModelingStatisticsRequest request) {
        Objects.requireNonNull(request, "request");
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        MODELING_STATISTICS_ALIASES)) {
            return modelingStatisticsResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return modelingStatisticsResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        if (activeModelSupplier == null) {
            return modelingStatisticsResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        final CubismModel model = resolveActiveModel();
        if (model == null) {
            return modelingStatisticsResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final ModelStatistics statistics = model.statistics();
        if (statistics == null) {
            return modelingStatisticsResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        return new EditorModelingStatisticsResult(
                new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()),
                Optional.of(statistics));
    }

    private static EditorDeformerValidationResult deformerValidationResult(
            final EditorCommandResult.Status status, final String commandId) {
        return new EditorDeformerValidationResult(new EditorCommandResult(status, commandId), Optional.empty());
    }

    private static EditorParameterMappingValidationResult parameterMappingResult(
            final EditorCommandResult.Status status, final String commandId) {
        return new EditorParameterMappingValidationResult(new EditorCommandResult(status, commandId), Optional.empty());
    }

    private static EditorModelingStatisticsResult modelingStatisticsResult(
            final EditorCommandResult.Status status, final String commandId) {
        return new EditorModelingStatisticsResult(new EditorCommandResult(status, commandId), Optional.empty());
    }

    private EditorCommandResult convertIdModel(final EditorConvertIdModelRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        CONVERT_ID_MODEL_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        support.requireModelingContextSelectors();
        support.requireCanvasEditSelectors();
        support.requireSimpleUndoSelectors();
        VerifiedCommandSupport.requireResolvable(extended, CONVERT_ID_MODEL_ALIASES.toArray(String[]::new));
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object converter = support.extendedCallSites(extended)
                .extendedIdConverterEngineInstance()
                .readStatic();
        if (converter == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object modelHandler = support.extendedCallSites(extended)
                .extendedModelSourceGetHandler()
                .invoke(context.modelSource());
        if (modelHandler == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Function<GeneratedCommandExtendedCallSites, VerifiedMethodCallSite> convertCallSite =
                request.direction() == EditorConvertIdModelRequest.Direction.TO_21
                        ? GeneratedCommandExtendedCallSites::extendedIdConverterEngineConvertTo21
                        : GeneratedCommandExtendedCallSites::extendedIdConverterEngineConvertTo30;
        final Map<EditorConvertIdModelRequest.TargetScope, List<?>> scopeItems =
                loadModelScopeItems(extended, context.modelSource());
        final Object idMap =
                support.extendedCallSites(extended).extendedIdMapCtor().construct();
        seedReservedIds(extended, scopeItems, request.direction(), request.scopes(), idMap);
        final List<PlannedIdChange> plannedChanges = new ArrayList<>();
        for (ScopeSpec spec : CONVERT_ID_SCOPES) {
            if (!request.scopes().contains(spec.scope())) {
                continue;
            }
            plannedChanges.addAll(planIdChanges(
                    extended,
                    converter,
                    modelHandler,
                    idMap,
                    scopeItems.getOrDefault(spec.scope(), List.of()),
                    spec,
                    request.direction(),
                    convertCallSite));
        }
        if (plannedChanges.isEmpty()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()),
                    EditorCommandResult::executed);
        }
        return VerifiedConvertIdLifecycleSupport.execute(
                request,
                plannedChanges,
                PlannedIdChange::scope,
                changes -> extractParameterIds(extended, changes),
                modelObjectLifecycle,
                adaptParameterStructureLifecycle(parameterStructureLifecycleEvents),
                resolveModelIdentity(context.modelSource()),
                () -> applyPlannedIdChanges(extended, context, request, plannedChanges));
    }

    static EditorCommandLifecycleHooks.ParameterStructureLifecycle adaptParameterStructureLifecycle(
            final ParameterStructureLifecycleEvents events) {
        if (events == null) {
            return null;
        }
        return new EditorCommandLifecycleHooks.ParameterStructureLifecycle() {
            @Override
            public Optional<String> veto(
                    final dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.Operation operation,
                    final String modelIdentity,
                    final List<ParameterId> parameterIds,
                    final Optional<String> detail) {
                return events.veto(operation, modelIdentity, parameterIds, Optional.empty(), detail);
            }

            @Override
            public void before(
                    final dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.Operation operation,
                    final String modelIdentity,
                    final List<ParameterId> parameterIds,
                    final Optional<String> detail) {
                events.before(operation, modelIdentity, parameterIds, Optional.empty(), detail);
            }

            @Override
            public void on(
                    final dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.Operation operation,
                    final String modelIdentity,
                    final List<ParameterId> parameterIds,
                    final Optional<String> detail) {
                events.on(operation, modelIdentity, parameterIds, Optional.empty(), detail);
            }

            @Override
            public void after(
                    final dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.Operation operation,
                    final String modelIdentity,
                    final List<ParameterId> parameterIds,
                    final Optional<String> detail,
                    final boolean succeeded) {
                events.after(operation, modelIdentity, parameterIds, Optional.empty(), detail, succeeded);
            }
        };
    }

    private EditorCommandResult applyPlannedIdChanges(
            final VerifiedMemberResolver extended,
            final VerifiedCommandSupport.ModelingContext context,
            final EditorConvertIdModelRequest request,
            final List<PlannedIdChange> plannedChanges) {
        final List<PlannedIdChange> appliedChanges = new ArrayList<>(plannedChanges.size());
        final Set<EditorConvertIdModelRequest.TargetScope> modifiedScopes =
                EnumSet.noneOf(EditorConvertIdModelRequest.TargetScope.class);
        return support.executeCanvasSimpleUndoEdit(
                context,
                request.commandId(),
                "Convert Model IDs",
                undoRegistrar -> {
                    final GeneratedCommandExtendedCallSites extendedSites = support.extendedCallSites(extended);
                    for (PlannedIdChange change : plannedChanges) {
                        undoRegistrar.admit(change.target());
                        change.setId().apply(extendedSites).invoke(change.target(), change.newId());
                        appliedChanges.add(change);
                        modifiedScopes.add(change.scope());
                    }
                    extendedSites.extendedModelSourceUpdateInstances().invoke(context.modelSource());
                    refreshPanelsAfterIdConversion(extended, context.viewContext(), modifiedScopes);
                },
                () -> {
                    if (!appliedChanges.isEmpty()) {
                        final GeneratedCommandExtendedCallSites extendedSites = support.extendedCallSites(extended);
                        for (int index = appliedChanges.size() - 1; index >= 0; index--) {
                            final PlannedIdChange change = appliedChanges.get(index);
                            final Object observedIdObj =
                                    change.getId().apply(extendedSites).invoke(change.target());
                            final Object observedId = observedIdObj == null
                                    ? null
                                    : support.extendedCallSites(extended)
                                            .extendedIdGetIdString()
                                            .invoke(observedIdObj);
                            final Object expectedId = support.extendedCallSites(extended)
                                    .extendedIdGetIdString()
                                    .invoke(change.oldId());
                            if (!Objects.equals(expectedId, observedId)) {
                                throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                                        "convertIdModel rollback unverified: expected " + expectedId + " but observed "
                                                + observedId,
                                        null);
                            }
                        }
                        support.extendedCallSites(extended)
                                .extendedModelSourceUpdateInstances()
                                .invoke(context.modelSource());
                        refreshPanelsAfterIdConversion(extended, context.viewContext(), modifiedScopes);
                    }
                });
    }

    private List<ParameterId> extractParameterIds(
            final VerifiedMemberResolver extended, final List<PlannedIdChange> parameterChanges) {
        final GeneratedCommandExtendedCallSites extendedSites = support.extendedCallSites(extended);
        final List<ParameterId> ids = new ArrayList<>(parameterChanges.size());
        for (PlannedIdChange change : parameterChanges) {
            final Object raw = extendedSites.extendedIdGetIdString().invoke(change.oldId());
            if (raw instanceof String idString && !idString.isBlank()) {
                ids.add(new ParameterId(idString));
            }
        }
        return List.copyOf(ids);
    }

    private String resolveModelIdentity(final Object modelSource) {
        final Supplier<String> supplier = this.modelIdentitySupplier;
        if (supplier != null) {
            try {
                final String identity = supplier.get();
                if (identity != null && !identity.isBlank()) {
                    return identity;
                }
            } catch (final RuntimeException ignored) {
                // Fall back to process-local model identity when the canonical supplier is unavailable.
            }
        }
        return "editor-model:" + Integer.toHexString(System.identityHashCode(modelSource));
    }

    private Map<EditorConvertIdModelRequest.TargetScope, List<?>> loadModelScopeItems(
            final VerifiedMemberResolver extended, final Object modelSource) {
        final Map<EditorConvertIdModelRequest.TargetScope, List<?>> result =
                new EnumMap<>(EditorConvertIdModelRequest.TargetScope.class);
        result.put(
                EditorConvertIdModelRequest.TargetScope.PARAMETER,
                asList(support.extendedCallSites(extended)
                        .extendedModelSourceGetAllParameters()
                        .invoke(modelSource)));
        result.put(
                EditorConvertIdModelRequest.TargetScope.PART,
                asList(support.extendedCallSites(extended)
                        .extendedModelSourceGetAllParts()
                        .invoke(modelSource)));
        result.put(
                EditorConvertIdModelRequest.TargetScope.DEFORMER,
                asList(support.extendedCallSites(extended)
                        .extendedModelSourceGetAllDeformers()
                        .invoke(modelSource)));
        result.put(
                EditorConvertIdModelRequest.TargetScope.ART_MESH,
                asList(support.extendedCallSites(extended)
                        .extendedModelSourceGetAllArtMeshes()
                        .invoke(modelSource)));
        result.put(
                EditorConvertIdModelRequest.TargetScope.ART_PATH,
                asList(support.extendedCallSites(extended)
                        .extendedModelSourceGetAllArtPaths()
                        .invoke(modelSource)));
        final Object groupSet = support.extendedCallSites(extended)
                .extendedModelSourceGetParameterGroupSet()
                .invoke(modelSource);
        result.put(
                EditorConvertIdModelRequest.TargetScope.PARAMETER_GROUP,
                groupSet == null
                        ? List.of()
                        : asList(support.extendedCallSites(extended)
                                .extendedParameterGroupSetGetGroups()
                                .invoke(groupSet)));
        return result;
    }

    private static List<?> asList(final Object raw) {
        return raw instanceof List<?> list && !list.isEmpty() ? list : List.of();
    }

    private void seedReservedIds(
            final VerifiedMemberResolver extended,
            final Map<EditorConvertIdModelRequest.TargetScope, List<?>> scopeItems,
            final EditorConvertIdModelRequest.Direction direction,
            final Set<EditorConvertIdModelRequest.TargetScope> requestedScopes,
            final Object idMap) {
        final GeneratedCommandExtendedCallSites extendedSites = support.extendedCallSites(extended);
        for (ScopeSpec spec : CONVERT_ID_SCOPES) {
            final boolean inScope = requestedScopes.contains(spec.scope());
            for (Object item : scopeItems.getOrDefault(spec.scope(), List.of())) {
                if (item == null) {
                    continue;
                }
                final Object idObj = spec.getId().apply(extendedSites).invoke(item);
                if (idObj == null) {
                    continue;
                }
                final Object rawId = support.extendedCallSites(extended)
                        .extendedIdGetIdString()
                        .invoke(idObj);
                if (!(rawId instanceof String idString) || idString.isEmpty()) {
                    continue;
                }
                if (!inScope || isReservedSentinelId(idString) || !needsDirectionConversion(direction, idString)) {
                    support.extendedCallSites(extended).extendedIdMapRegister().invoke(idMap, idObj);
                }
            }
        }
    }

    private List<PlannedIdChange> planIdChanges(
            final VerifiedMemberResolver extended,
            final Object converter,
            final Object modelHandler,
            final Object idMap,
            final List<?> items,
            final ScopeSpec spec,
            final EditorConvertIdModelRequest.Direction direction,
            final Function<GeneratedCommandExtendedCallSites, VerifiedMethodCallSite> convertCallSite) {
        if (items.isEmpty()) {
            return List.of();
        }
        final GeneratedCommandExtendedCallSites extendedSites = support.extendedCallSites(extended);
        final List<PlannedIdChange> changes = new ArrayList<>();
        for (Object item : items) {
            if (item == null) {
                continue;
            }
            final Object oldIdObj = spec.getId().apply(extendedSites).invoke(item);
            if (oldIdObj == null) {
                continue;
            }
            final Object rawOldId = extendedSites.extendedIdGetIdString().invoke(oldIdObj);
            if (!(rawOldId instanceof String oldId) || oldId.isEmpty() || isReservedSentinelId(oldId)) {
                continue;
            }
            if (!needsDirectionConversion(direction, oldId)) {
                continue;
            }
            final Object rawConverted = convertCallSite.apply(extendedSites).invoke(converter, oldId, false);
            if (!(rawConverted instanceof String converted) || converted.isEmpty() || converted.equals(oldId)) {
                extendedSites.extendedIdMapRegister().invoke(idMap, oldIdObj);
                continue;
            }
            final Object candidateIdObj = spec.idCtor().apply(extendedSites).construct(converted);
            final Object uniqueIdObj =
                    extendedSites.extendedModelHandlerCreateUniqueId().invoke(modelHandler, candidateIdObj, idMap);
            if (uniqueIdObj == null) {
                extendedSites.extendedIdMapRegister().invoke(idMap, oldIdObj);
                continue;
            }
            final Object rawUniqueId = extendedSites.extendedIdGetIdString().invoke(uniqueIdObj);
            if (!(rawUniqueId instanceof String uniqueId) || uniqueId.isEmpty() || uniqueId.equals(oldId)) {
                extendedSites.extendedIdMapRegister().invoke(idMap, oldIdObj);
                continue;
            }
            changes.add(new PlannedIdChange(spec.scope(), spec.getId(), spec.setId(), item, oldIdObj, uniqueIdObj));
        }
        return changes;
    }

    private static boolean isReservedSentinelId(final String id) {
        return id.length() > 4 && id.startsWith("__") && id.endsWith("__");
    }

    /**
     * Mirrors native {@code CubismIdConverter.a(CubismIdConvertTarget, String, boolean)} across
     * Cubism 5.0.00–5.3.05: {@code To30} only converts IDs with no lowercase characters, while
     * {@code To21} only converts IDs containing at least one lowercase character.
     */
    private static boolean needsDirectionConversion(
            final EditorConvertIdModelRequest.Direction direction, final String id) {
        final boolean hasLower = hasLowerCase(id);
        return direction == EditorConvertIdModelRequest.Direction.TO_21 ? hasLower : !hasLower;
    }

    private static boolean hasLowerCase(final String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isLowerCase(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private void refreshPanelsAfterIdConversion(
            final VerifiedMemberResolver extended,
            final Object viewContext,
            final Set<EditorConvertIdModelRequest.TargetScope> modifiedScopes) {
        if (viewContext == null || modifiedScopes.isEmpty()) {
            return;
        }
        final Object completePack = support.extendedCallSites(extended)
                .extendedViewContextGetCompletePack()
                .invoke(viewContext);
        if (completePack == null) {
            return;
        }
        final Object updateManager = support.extendedCallSites(extended)
                .extendedCompletePackGetUpdateManager()
                .invoke(completePack);
        if (updateManager == null) {
            return;
        }
        if (modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.PART)
                || modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.ART_MESH)
                || modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.ART_PATH)) {
            support.extendedCallSites(extended)
                    .extendedUpdateManagerUpdatePart()
                    .invoke(updateManager, true);
        }
        if (modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.DEFORMER)
                || modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.ART_MESH)
                || modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.ART_PATH)) {
            support.extendedCallSites(extended)
                    .extendedUpdateManagerUpdateDeformer()
                    .invoke(updateManager, true);
        }
        if (modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.PARAMETER)
                || modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.PARAMETER_GROUP)) {
            support.extendedCallSites(extended)
                    .extendedUpdateManagerUpdateParameter()
                    .invoke(updateManager, false);
        }
    }

    private EditorCommandResult showViewer(final EditorShowViewerRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (request.reorganizeTrackCursorSettings()) {
            if (extended == null
                    || !extended.authorizesFeature(
                            EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                            EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                            SHOW_VIEWER_REORGANIZE_ALIASES)) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
            }
            if (!request.command().supports(extended.cubismVersion())) {
                return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
            }
            support.requireModelingContextSelectors();
            support.requireCanvasEditSelectors();
            support.requireSimpleUndoSelectors();
            VerifiedCommandSupport.requireResolvable(extended, SHOW_VIEWER_REORGANIZE_ALIASES.toArray(String[]::new));
            final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
            if (support.isCanvasEditing(context.editMode())) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final Object viewerSetting = support.extendedCallSites(extended)
                    .extendedModelSourceGetViewerSetting()
                    .invoke(context.modelSource());
            if (viewerSetting == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final Object rawParameters = support.extendedCallSites(extended)
                    .extendedModelSourceGetAllParameters()
                    .invoke(context.modelSource());
            if (!(rawParameters instanceof List<?> parameters)) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final List<TrackCursorSnapshot> beforeSnapshot = readViewerSettingSnapshot(extended, viewerSetting);
            final List<Object> currentGuids =
                    beforeSnapshot.stream().map(TrackCursorSnapshot::guid).toList();
            final List<Object> expectedGuids = extractParameterGuids(extended, parameters);
            if (currentGuids.equals(expectedGuids)) {
                return DeferredSemanticLifecycleScope.enterIfPresent(
                        () -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()),
                        EditorCommandResult::executed);
            }
            return executeWithModelingLifecycle(
                    ModelingCommandLifecycleEvent.Operation.REORGANIZE_VIEWER_TRACK_CURSOR_SETTINGS,
                    Optional.of("parameters=" + parameters.size()),
                    request.commandId(),
                    () -> support.executeCanvasSimpleUndoEdit(
                            context,
                            request.commandId(),
                            "Reorganize Track Cursor Settings",
                            undoRegistrar -> {
                                undoRegistrar.admit(viewerSetting);
                                support.extendedCallSites(extended)
                                        .extendedViewerSettingReorganize()
                                        .invoke(viewerSetting, parameters);
                            },
                            () -> {
                                final List<TrackCursorSnapshot> afterSnapshot =
                                        readViewerSettingSnapshot(extended, viewerSetting);
                                if (!beforeSnapshot.equals(afterSnapshot)) {
                                    throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                                            "showViewer reorganize rollback unverified: expected "
                                                    + beforeSnapshot.size()
                                                    + " track cursor settings matching pre-edit state, observed "
                                                    + afterSnapshot.size(),
                                            null);
                                }
                            }));
        }
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        SHOW_VIEWER_LAUNCH_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        if (headlessChecker.getAsBoolean()) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        support.requireResolvable(support.appInstanceAlias());
        VerifiedCommandSupport.requireResolvable(extended, Aliases.EXTENDED_APP_CTRL_SHOW_VIEWER);
        final Object app = support.appInstance();
        if (app == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        support.extendedCallSites(extended).extendedAppCtrlShowViewer().invoke(app);
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private CubismModel resolveActiveModel() {
        try {
            return activeModelSupplier.get();
        } catch (IllegalStateException noActiveModel) {
            return null;
        }
    }

    private List<TrackCursorSnapshot> readViewerSettingSnapshot(
            final VerifiedMemberResolver extended, final Object viewerSetting) {
        final Object rawSettings = support.extendedCallSites(extended)
                .extendedViewerSettingGetTrackCursorSettings()
                .invoke(viewerSetting);
        if (!(rawSettings instanceof List<?> entries) || entries.isEmpty()) {
            return List.of();
        }
        final List<TrackCursorSnapshot> snapshots = new ArrayList<>(entries.size());
        for (Object entry : entries) {
            if (entry == null) {
                snapshots.add(new TrackCursorSnapshot(null, null, 0));
                continue;
            }
            final Object guid = support.extendedCallSites(extended)
                    .extendedTrackCursorSettingGetGuid()
                    .invoke(entry);
            final Object value = support.extendedCallSites(extended)
                    .extendedTrackCursorSettingGetValue()
                    .invoke(entry);
            final float weight = (Float) support.extendedCallSites(extended)
                    .extendedTrackCursorSettingGetWeight()
                    .invoke(entry);
            snapshots.add(new TrackCursorSnapshot(guid, value, Float.floatToIntBits(weight)));
        }
        return List.copyOf(snapshots);
    }

    private List<Object> extractParameterGuids(final VerifiedMemberResolver extended, final List<?> parameters) {
        if (parameters.isEmpty()) {
            return List.of();
        }
        final List<Object> guids = new ArrayList<>(parameters.size());
        for (Object parameter : parameters) {
            if (parameter == null) {
                continue;
            }
            guids.add(support.extendedCallSites(extended)
                    .extendedParameterGetGuid()
                    .invoke(parameter));
        }
        return List.copyOf(guids);
    }

    private record TrackCursorSnapshot(Object guid, Object value, int weightBits) {}

    private record ScopeSpec(
            EditorConvertIdModelRequest.TargetScope scope,
            Function<GeneratedCommandExtendedCallSites, VerifiedMethodCallSite> getId,
            Function<GeneratedCommandExtendedCallSites, VerifiedMethodCallSite> setId,
            Function<GeneratedCommandExtendedCallSites, VerifiedConstructorCallSite> idCtor) {}

    private record PlannedIdChange(
            EditorConvertIdModelRequest.TargetScope scope,
            Function<GeneratedCommandExtendedCallSites, VerifiedMethodCallSite> getId,
            Function<GeneratedCommandExtendedCallSites, VerifiedMethodCallSite> setId,
            Object target,
            Object oldId,
            Object newId) {}
}
