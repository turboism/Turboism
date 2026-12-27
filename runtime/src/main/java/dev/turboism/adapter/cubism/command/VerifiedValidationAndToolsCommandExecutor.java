package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.DeformerValidationReport;
import dev.turboism.sdk.cubism.model.ModelStatistics;
import dev.turboism.sdk.cubism.model.ParameterMappingReport;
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
                    "convert parameter id of model",
                    Aliases.EXTENDED_PARAMETER_GET_ID,
                    Aliases.EXTENDED_PARAMETER_SET_ID,
                    Aliases.EXTENDED_PARAMETER_ID_CTOR),
            new ScopeSpec(
                    EditorConvertIdModelRequest.TargetScope.PART,
                    "convert part id of model",
                    Aliases.EXTENDED_PART_GET_ID,
                    Aliases.EXTENDED_PART_SET_ID,
                    Aliases.EXTENDED_PART_ID_CTOR),
            new ScopeSpec(
                    EditorConvertIdModelRequest.TargetScope.DEFORMER,
                    "convert deformer id of model",
                    Aliases.EXTENDED_DEFORMER_GET_ID,
                    Aliases.EXTENDED_DEFORMER_SET_ID,
                    Aliases.EXTENDED_DEFORMER_ID_CTOR),
            new ScopeSpec(
                    EditorConvertIdModelRequest.TargetScope.ART_MESH,
                    "convert art mesh id of model",
                    Aliases.EXTENDED_DRAWABLE_GET_ID,
                    Aliases.EXTENDED_DRAWABLE_SET_ID,
                    Aliases.EXTENDED_DRAWABLE_ID_CTOR),
            new ScopeSpec(
                    EditorConvertIdModelRequest.TargetScope.ART_PATH,
                    "convert art path id of model",
                    Aliases.EXTENDED_DRAWABLE_GET_ID,
                    Aliases.EXTENDED_DRAWABLE_SET_ID,
                    Aliases.EXTENDED_DRAWABLE_ID_CTOR),
            new ScopeSpec(
                    EditorConvertIdModelRequest.TargetScope.PARAMETER_GROUP,
                    "convert parameter group id of model",
                    Aliases.EXTENDED_PARAMETER_GROUP_GET_ID,
                    Aliases.EXTENDED_PARAMETER_GROUP_SET_ID,
                    Aliases.EXTENDED_PARAMETER_GROUP_ID_CTOR));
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
        final Object converter = extended.readStaticField(Aliases.EXTENDED_ID_CONVERTER_ENGINE_INSTANCE);
        if (converter == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object modelHandler = extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_HANDLER, context.modelSource());
        if (modelHandler == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String convertAlias = request.direction() == EditorConvertIdModelRequest.Direction.TO_21
                ? Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_TO_21
                : Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_TO_30;
        final Map<EditorConvertIdModelRequest.TargetScope, List<?>> scopeItems =
                loadModelScopeItems(extended, context.modelSource());
        final Object idMap = extended.construct(Aliases.EXTENDED_ID_MAP_CTOR);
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
                    convertAlias));
        }
        if (plannedChanges.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
        final int undoPosBefore = support.undoPosition(context.editMode());
        // @canvas-edit-custom-restoration: convertIdModel tracks per-item ID restorations explicitly
        final Object groupUndo = support.beginCanvasEdit(context, "Convert Model IDs");
        final List<Runnable> restorations = new ArrayList<>(plannedChanges.size());
        final Set<EditorConvertIdModelRequest.TargetScope> modifiedScopes =
                EnumSet.noneOf(EditorConvertIdModelRequest.TargetScope.class);
        try {
            for (PlannedIdChange change : plannedChanges) {
                support.admitSimpleUndo(groupUndo, change.undoLabel(), change.target());
                extended.invoke(change.setIdAlias(), change.target(), change.newId());
                restorations.add(() -> extended.invoke(change.setIdAlias(), change.target(), change.oldId()));
                modifiedScopes.add(change.scope());
            }
            extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES, context.modelSource());
            refreshPanelsAfterIdConversion(extended, context.viewContext(), modifiedScopes);
            support.endCanvasEditAndMarkDirty(context);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore mutated IDs, resync model instances, and roll back Undo group on failure
            throw support.runCleanupOrThrow(failure, () -> {
                try {
                    for (int index = restorations.size() - 1; index >= 0; index--) {
                        restorations.get(index).run();
                    }
                    if (!restorations.isEmpty()) {
                        extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES, context.modelSource());
                        refreshPanelsAfterIdConversion(extended, context.viewContext(), modifiedScopes);
                    }
                } finally {
                    support.rollbackEdit(context.editMode(), undoPosBefore);
                }
            });
        }
    }

    private static Map<EditorConvertIdModelRequest.TargetScope, List<?>> loadModelScopeItems(
            final VerifiedMemberResolver extended, final Object modelSource) {
        final Map<EditorConvertIdModelRequest.TargetScope, List<?>> result =
                new EnumMap<>(EditorConvertIdModelRequest.TargetScope.class);
        result.put(
                EditorConvertIdModelRequest.TargetScope.PARAMETER,
                asList(extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS, modelSource)));
        result.put(
                EditorConvertIdModelRequest.TargetScope.PART,
                asList(extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARTS, modelSource)));
        result.put(
                EditorConvertIdModelRequest.TargetScope.DEFORMER,
                asList(extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_DEFORMERS, modelSource)));
        result.put(
                EditorConvertIdModelRequest.TargetScope.ART_MESH,
                asList(extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_ART_MESHES, modelSource)));
        result.put(
                EditorConvertIdModelRequest.TargetScope.ART_PATH,
                asList(extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_ART_PATHS, modelSource)));
        final Object groupSet = extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_PARAMETER_GROUP_SET, modelSource);
        result.put(
                EditorConvertIdModelRequest.TargetScope.PARAMETER_GROUP,
                groupSet == null
                        ? List.of()
                        : asList(extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_SET_GET_GROUPS, groupSet)));
        return result;
    }

    private static List<?> asList(final Object raw) {
        return raw instanceof List<?> list && !list.isEmpty() ? list : List.of();
    }

    private static void seedReservedIds(
            final VerifiedMemberResolver extended,
            final Map<EditorConvertIdModelRequest.TargetScope, List<?>> scopeItems,
            final EditorConvertIdModelRequest.Direction direction,
            final Set<EditorConvertIdModelRequest.TargetScope> requestedScopes,
            final Object idMap) {
        for (ScopeSpec spec : CONVERT_ID_SCOPES) {
            final boolean inScope = requestedScopes.contains(spec.scope());
            for (Object item : scopeItems.getOrDefault(spec.scope(), List.of())) {
                if (item == null) {
                    continue;
                }
                final Object idObj = extended.invoke(spec.getIdAlias(), item);
                if (idObj == null) {
                    continue;
                }
                final Object rawId = extended.invoke(Aliases.EXTENDED_ID_GET_ID_STRING, idObj);
                if (!(rawId instanceof String idString) || idString.isEmpty()) {
                    continue;
                }
                if (!inScope || isReservedSentinelId(idString) || !needsDirectionConversion(direction, idString)) {
                    extended.invoke(Aliases.EXTENDED_ID_MAP_REGISTER, idMap, idObj);
                }
            }
        }
    }

    private static List<PlannedIdChange> planIdChanges(
            final VerifiedMemberResolver extended,
            final Object converter,
            final Object modelHandler,
            final Object idMap,
            final List<?> items,
            final ScopeSpec spec,
            final EditorConvertIdModelRequest.Direction direction,
            final String convertAlias) {
        if (items.isEmpty()) {
            return List.of();
        }
        final List<PlannedIdChange> changes = new ArrayList<>();
        for (Object item : items) {
            if (item == null) {
                continue;
            }
            final Object oldIdObj = extended.invoke(spec.getIdAlias(), item);
            if (oldIdObj == null) {
                continue;
            }
            final Object rawOldId = extended.invoke(Aliases.EXTENDED_ID_GET_ID_STRING, oldIdObj);
            if (!(rawOldId instanceof String oldId) || oldId.isEmpty() || isReservedSentinelId(oldId)) {
                continue;
            }
            if (!needsDirectionConversion(direction, oldId)) {
                continue;
            }
            final Object rawConverted = extended.invoke(convertAlias, converter, oldId, false);
            if (!(rawConverted instanceof String converted) || converted.isEmpty() || converted.equals(oldId)) {
                extended.invoke(Aliases.EXTENDED_ID_MAP_REGISTER, idMap, oldIdObj);
                continue;
            }
            final Object candidateIdObj = extended.construct(spec.idCtorAlias(), converted);
            final Object uniqueIdObj = extended.invoke(
                    Aliases.EXTENDED_MODEL_HANDLER_CREATE_UNIQUE_ID, modelHandler, candidateIdObj, idMap);
            if (uniqueIdObj == null) {
                extended.invoke(Aliases.EXTENDED_ID_MAP_REGISTER, idMap, oldIdObj);
                continue;
            }
            final Object rawUniqueId = extended.invoke(Aliases.EXTENDED_ID_GET_ID_STRING, uniqueIdObj);
            if (!(rawUniqueId instanceof String uniqueId) || uniqueId.isEmpty() || uniqueId.equals(oldId)) {
                extended.invoke(Aliases.EXTENDED_ID_MAP_REGISTER, idMap, oldIdObj);
                continue;
            }
            changes.add(new PlannedIdChange(
                    spec.scope(), spec.undoLabel(), spec.setIdAlias(), item, oldIdObj, uniqueIdObj));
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

    private static void refreshPanelsAfterIdConversion(
            final VerifiedMemberResolver extended,
            final Object viewContext,
            final Set<EditorConvertIdModelRequest.TargetScope> modifiedScopes) {
        if (viewContext == null || modifiedScopes.isEmpty()) {
            return;
        }
        final Object completePack = extended.invoke(Aliases.EXTENDED_VIEW_CONTEXT_GET_COMPLETE_PACK, viewContext);
        if (completePack == null) {
            return;
        }
        final Object updateManager = extended.invoke(Aliases.EXTENDED_COMPLETE_PACK_GET_UPDATE_MANAGER, completePack);
        if (updateManager == null) {
            return;
        }
        if (modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.PART)
                || modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.ART_MESH)
                || modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.ART_PATH)) {
            extended.invoke(Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_PART, updateManager, true);
        }
        if (modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.DEFORMER)
                || modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.ART_MESH)
                || modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.ART_PATH)) {
            extended.invoke(Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_DEFORMER, updateManager, true);
        }
        if (modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.PARAMETER)
                || modifiedScopes.contains(EditorConvertIdModelRequest.TargetScope.PARAMETER_GROUP)) {
            extended.invoke(Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_PARAMETER, updateManager, false);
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
            final Object viewerSetting =
                    extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_VIEWER_SETTING, context.modelSource());
            if (viewerSetting == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final Object rawParameters =
                    extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS, context.modelSource());
            if (!(rawParameters instanceof List<?> parameters)) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final List<TrackCursorSnapshot> beforeSnapshot = readViewerSettingSnapshot(extended, viewerSetting);
            final List<Object> currentGuids =
                    beforeSnapshot.stream().map(TrackCursorSnapshot::guid).toList();
            final List<Object> expectedGuids = extractParameterGuids(extended, parameters);
            if (currentGuids.equals(expectedGuids)) {
                return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
            }
            return support.executeCanvasSimpleUndoEdit(
                    context,
                    request.commandId(),
                    "Reorganize Track Cursor Settings",
                    undoRegistrar -> {
                        undoRegistrar.admit(viewerSetting);
                        extended.invoke(Aliases.EXTENDED_VIEWER_SETTING_REORGANIZE, viewerSetting, parameters);
                    },
                    () -> {
                        final List<TrackCursorSnapshot> afterSnapshot =
                                readViewerSettingSnapshot(extended, viewerSetting);
                        if (!beforeSnapshot.equals(afterSnapshot)) {
                            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                                    "showViewer reorganize rollback unverified: expected " + beforeSnapshot.size()
                                            + " track cursor settings matching pre-edit state, observed "
                                            + afterSnapshot.size(),
                                    null);
                        }
                    });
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
        extended.invoke(Aliases.EXTENDED_APP_CTRL_SHOW_VIEWER, app);
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private CubismModel resolveActiveModel() {
        try {
            return activeModelSupplier.get();
        } catch (IllegalStateException noActiveModel) {
            return null;
        }
    }

    private static List<TrackCursorSnapshot> readViewerSettingSnapshot(
            final VerifiedMemberResolver extended, final Object viewerSetting) {
        final Object rawSettings =
                extended.invoke(Aliases.EXTENDED_VIEWER_SETTING_GET_TRACK_CURSOR_SETTINGS, viewerSetting);
        if (!(rawSettings instanceof List<?> entries) || entries.isEmpty()) {
            return List.of();
        }
        final List<TrackCursorSnapshot> snapshots = new ArrayList<>(entries.size());
        for (Object entry : entries) {
            if (entry == null) {
                snapshots.add(new TrackCursorSnapshot(null, null, 0));
                continue;
            }
            final Object guid = extended.invoke(Aliases.EXTENDED_TRACK_CURSOR_SETTING_GET_GUID, entry);
            final Object value = extended.invoke(Aliases.EXTENDED_TRACK_CURSOR_SETTING_GET_VALUE, entry);
            final float weight = (Float) extended.invoke(Aliases.EXTENDED_TRACK_CURSOR_SETTING_GET_WEIGHT, entry);
            snapshots.add(new TrackCursorSnapshot(guid, value, Float.floatToIntBits(weight)));
        }
        return List.copyOf(snapshots);
    }

    private static List<Object> extractParameterGuids(final VerifiedMemberResolver extended, final List<?> parameters) {
        if (parameters.isEmpty()) {
            return List.of();
        }
        final List<Object> guids = new ArrayList<>(parameters.size());
        for (Object parameter : parameters) {
            if (parameter == null) {
                continue;
            }
            guids.add(extended.invoke(Aliases.EXTENDED_PARAMETER_GET_GUID, parameter));
        }
        return List.copyOf(guids);
    }

    private record TrackCursorSnapshot(Object guid, Object value, int weightBits) {}

    private record ScopeSpec(
            EditorConvertIdModelRequest.TargetScope scope,
            String undoLabel,
            String getIdAlias,
            String setIdAlias,
            String idCtorAlias) {}

    private record PlannedIdChange(
            EditorConvertIdModelRequest.TargetScope scope,
            String undoLabel,
            String setIdAlias,
            Object target,
            Object oldId,
            Object newId) {}
}
