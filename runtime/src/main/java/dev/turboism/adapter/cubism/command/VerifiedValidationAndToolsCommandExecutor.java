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
import java.util.List;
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
            Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_PARAMETER_ID,
            Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_PART_ID,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARTS,
            Aliases.EXTENDED_PARAMETER_GET_ID,
            Aliases.EXTENDED_PARAMETER_SET_ID,
            Aliases.EXTENDED_PARAMETER_ID_CTOR,
            Aliases.EXTENDED_PART_GET_ID,
            Aliases.EXTENDED_PART_SET_ID,
            Aliases.EXTENDED_PART_ID_CTOR,
            Aliases.EXTENDED_ID_GET_ID_STRING);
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
        VerifiedCommandSupport.requireResolvable(extended, CONVERT_ID_MODEL_ALIASES.toArray(String[]::new));
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object converter = extended.readStaticField(Aliases.EXTENDED_ID_CONVERTER_ENGINE_INSTANCE);
        if (converter == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<PlannedIdChange> parameterChanges = planIdChanges(
                extended,
                converter,
                extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS, context.modelSource()),
                Aliases.EXTENDED_PARAMETER_GET_ID,
                Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_PARAMETER_ID,
                Aliases.EXTENDED_PARAMETER_ID_CTOR);
        final List<PlannedIdChange> partChanges = planIdChanges(
                extended,
                converter,
                extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARTS, context.modelSource()),
                Aliases.EXTENDED_PART_GET_ID,
                Aliases.EXTENDED_ID_CONVERTER_ENGINE_CONVERT_PART_ID,
                Aliases.EXTENDED_PART_ID_CTOR);
        final int undoPosBefore = support.undoPosition(context.editMode());
        // @canvas-edit-custom-restoration: convertIdModel tracks per-item ID restorations explicitly
        support.beginCanvasEdit(context, "Convert Model IDs");
        final List<Runnable> restorations = new ArrayList<>(parameterChanges.size() + partChanges.size());
        try {
            for (PlannedIdChange change : parameterChanges) {
                extended.invoke(Aliases.EXTENDED_PARAMETER_SET_ID, change.target(), change.newId());
                restorations.add(
                        () -> extended.invoke(Aliases.EXTENDED_PARAMETER_SET_ID, change.target(), change.oldId()));
            }
            for (PlannedIdChange change : partChanges) {
                extended.invoke(Aliases.EXTENDED_PART_SET_ID, change.target(), change.newId());
                restorations.add(() -> extended.invoke(Aliases.EXTENDED_PART_SET_ID, change.target(), change.oldId()));
            }
            support.endCanvasEditAndMarkDirty(context);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore mutated IDs and roll back Undo group on failure
            throw support.runCleanupOrThrow(failure, () -> {
                try {
                    for (int index = restorations.size() - 1; index >= 0; index--) {
                        restorations.get(index).run();
                    }
                } finally {
                    support.rollbackEdit(context.editMode(), undoPosBefore);
                }
            });
        }
    }

    private static List<PlannedIdChange> planIdChanges(
            final VerifiedMemberResolver extended,
            final Object converter,
            final Object rawItems,
            final String getIdAlias,
            final String convertAlias,
            final String idCtorAlias) {
        if (!(rawItems instanceof List<?> items) || items.isEmpty()) {
            return List.of();
        }
        final List<PlannedIdChange> changes = new ArrayList<>();
        for (Object item : items) {
            if (item == null) {
                continue;
            }
            final Object oldIdObj = extended.invoke(getIdAlias, item);
            if (oldIdObj == null) {
                continue;
            }
            final Object rawOldId = extended.invoke(Aliases.EXTENDED_ID_GET_ID_STRING, oldIdObj);
            if (!(rawOldId instanceof String oldId) || oldId.isEmpty()) {
                continue;
            }
            final Object rawConverted = extended.invoke(convertAlias, converter, oldId, false);
            if (!(rawConverted instanceof String converted) || converted.isEmpty() || converted.equals(oldId)) {
                continue;
            }
            final Object newIdObj = extended.construct(idCtorAlias, converted);
            changes.add(new PlannedIdChange(item, oldIdObj, newIdObj));
        }
        return changes;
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

    private record PlannedIdChange(Object target, Object oldId, Object newId) {}
}
