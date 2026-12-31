package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks;
import dev.turboism.adapter.cubism.editor.EditorMocExportAccess;
import dev.turboism.adapter.cubism.editor.EditorMocExportBundleLayout;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceVetoedException;
import dev.turboism.adapter.cubism.editor.timeline.EditorAnimationModelReplacementService;
import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.DocumentArchiveExportVetoedException;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.io.TempFiles;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.selector.EditorMocExportSelectorContract;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCsvEncoding;
import dev.turboism.sdk.cubism.command.EditorCsvModelIdsExportOptions;
import dev.turboism.sdk.cubism.command.EditorCsvModelIdsImportOptions;
import dev.turboism.sdk.cubism.command.EditorCsvParameterExportOptions;
import dev.turboism.sdk.cubism.command.EditorCsvParameterImportOptions;
import dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommandOptions;
import dev.turboism.sdk.cubism.command.EditorModelTrackSelectionOptions;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorSceneImportOptions;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocExportType;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Package-private executor for CSV ID/parameter snapshots, scene imports, templates, physics, and
 * model replacement commands.
 */
final class VerifiedSnapshotCommandExecutor {

    private static final String CSV_MODEL_IDS_OP = "cubism.file.csv-import-model-ids";
    private static final String CSV_PARAM_IDS_OP = "cubism.file.csv-import-model-ids-parameter";
    private static final int NIZIMA_ZIP_BUFFER_BYTES = 64 * 1024;
    private static final String NIZIMA_TEMP_ZIP_PREFIX = ".turboism-nizima-";
    private static final String NIZIMA_TEMP_ZIP_SUFFIX = ".zip";
    private static final FileTime DETERMINISTIC_ZIP_TIME = FileTime.fromMillis(0L);
    private static final Set<String> PRECOMPRESSED_ZIP_EXTENSIONS = Set.of(".cmo3", ".png", ".zip");

    @FunctionalInterface
    interface AtomicFileMover {
        void move(Path source, Path target) throws IOException;
    }

    private static final AtomicFileMover DEFAULT_ATOMIC_MOVER = (source, target) -> {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    };

    private final VerifiedEditorFileCommandOperations ops;
    private volatile VerifiedSceneImportCallSites sceneImportHandles;
    private volatile VerifiedCsvEngineCallSites csvEngineHandles;

    VerifiedSnapshotCommandExecutor(final VerifiedEditorFileCommandOperations ops) {
        this.ops = ops;
    }

    private VerifiedCsvEngineCallSites csvEngineHandles() {
        VerifiedCsvEngineCallSites existing = csvEngineHandles;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            existing = csvEngineHandles;
            if (existing == null) {
                existing = VerifiedCsvEngineCallSites.bind(ops.resolver);
                csvEngineHandles = existing;
            }
            return existing;
        }
    }

    private VerifiedSceneImportCallSites sceneImportHandles() {
        VerifiedSceneImportCallSites existing = sceneImportHandles;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            existing = sceneImportHandles;
            if (existing == null) {
                existing = VerifiedSceneImportCallSites.bind(ops.resolver);
                sceneImportHandles = existing;
            }
            return existing;
        }
    }

    private boolean hasNativeCsvCoreAliases() {
        return ops.hasAll(
                        ops.appInstanceAlias,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                        CSV_INSTANCE,
                        CSV_OBJECT_HEADER,
                        CSV_PARAM_HEADER,
                        CSV_TYPE_HANDLERS,
                        CSV_COLLECT_OBJECT_ROWS,
                        CSV_PARSE_OBJECT_ROW,
                        CSV_PARSE_PARAM_ROW,
                        CSV_APPLY_PARAM_GROUP,
                        CSV_APPLY_PARAM,
                        CSV_REFRESH_DOCUMENT,
                        CSV_OBJECT_ROW_GUID,
                        CSV_OBJECT_ROW_TYPE,
                        CSV_OBJECT_ROW_ID,
                        CSV_OBJECT_ROW_NAME,
                        CSV_PARAM_ROW_GUID,
                        CSV_PARAM_ROW_TYPE,
                        CSV_PARAM_ROW_ID,
                        CSV_PARAM_ROW_NAME,
                        CSV_PARAM_ROW_MIN,
                        CSV_PARAM_ROW_DEFAULT,
                        CSV_PARAM_ROW_MAX,
                        CSV_HANDLER_APPLY,
                        MODEL_ROOT_PART,
                        PART_CHILDREN,
                        MODEL_ALL_OBJECTS,
                        OBJECT_GET_ID,
                        OBJECT_GET_GUID,
                        FILE_GUID_VALUE,
                        MODEL_HANDLER,
                        MODEL_HANDLER_ID_TABLE,
                        ID_TABLE_ALL_IDS,
                        ID_VALIDATOR_INSTANCE,
                        ID_VALIDATOR_IS_VALID,
                        PARAM_SET_COMPANION,
                        PARAM_SET_GROUPS,
                        PARAM_SET_PARAMS,
                        PARAM_GROUP_GUID_COMPANION,
                        PARAM_GROUP_GUID_ROOT,
                        PARAM_GROUP_GUID,
                        PARAM_GROUP_ID,
                        PARAM_GROUP_ID_STRING,
                        PARAM_GROUP_NAME,
                        PARAM_GROUP_LABEL_COLOR,
                        PARAM_GROUP_VISIBILITY_COLOR,
                        LABEL_COLOR_TYPE,
                        PARAM_GUID,
                        PARAM_GET_ID,
                        PARAM_ID_STRING,
                        PARAM_GET_NAME,
                        PARAM_PARENT_GROUP,
                        PARAM_GET_MIN,
                        PARAM_GET_DEFAULT,
                        PARAM_GET_MAX,
                        PARAM_IS_REPEAT,
                        PARAM_GET_DESCRIPTION,
                        MODELING_DOC_EDIT_MODE,
                        MODELING_DOC_COMPLETE_PACK,
                        COMPLETE_PACK_UPDATE_PARAMETER,
                        FILE_SCENE_EDIT_MODE_IS_EDITING,
                        FILE_SCENE_EDIT_MODE_BEGIN_EDIT,
                        FILE_SCENE_EDIT_MODE_END_EDIT,
                        GROUP_UNDO_UNDO)
                && (ops.resolver.hasAlias(CSV_FILTER_CREATE_V53) || ops.resolver.hasAlias(CSV_FILTER_CREATE_V50));
    }

    EditorCommandResult csvExportModelIds(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final Optional<EditorFileCommandOptions> rawOpts = command.options();
        final EditorCsvModelIdsExportOptions explicitOpts;
        if (rawOpts.isPresent()) {
            if (!(rawOpts.get() instanceof EditorCsvModelIdsExportOptions typed)) {
                return rejected(command);
            }
            explicitOpts = typed;
        } else {
            explicitOpts = null;
        }
        final EditorCsvEncoding encoding = explicitOpts == null ? EditorCsvEncoding.UTF_8 : explicitOpts.encoding();
        final String cubismVersion = ops.resolver.cubismVersion();
        if (cubismVersion == null || !encoding.supports(cubismVersion)) {
            return unsupportedVersion(command);
        }
        if (explicitOpts != null
                && explicitOpts.includeAliases()
                && !EditorCsvModelIdsExportOptions.ALIAS_SUPPORTED_VERSIONS.contains(cubismVersion)) {
            return unsupportedVersion(command);
        }
        if (!hasNativeCsvCoreAliases()) {
            return unavailable(command);
        }
        final ActiveModelingContext ctx = ops.activeModelingContext();
        if (ctx == null) return invalidState(command);
        try {
            final VerifiedCsvEngineCallSites handles = csvEngineHandles();
            final boolean includeParts = explicitOpts == null || explicitOpts.includeParts();
            final boolean includeArtMeshes = explicitOpts == null || explicitOpts.includeArtMeshes();
            final boolean includeArtPaths = explicitOpts == null || explicitOpts.includeArtPaths();
            final boolean includeWarpDeformers = explicitOpts == null || explicitOpts.includeWarpDeformers();
            final boolean includeRotationDeformers = explicitOpts == null || explicitOpts.includeRotationDeformers();
            final boolean includeGlues = explicitOpts == null || explicitOpts.includeGlues();
            final boolean includeAliases =
                    explicitOpts == null ? handles.supportsAliasFilter() : explicitOpts.includeAliases();
            final Object filter = handles.createFilter(
                    includeParts,
                    includeArtMeshes,
                    includeArtPaths,
                    includeWarpDeformers,
                    includeRotationDeformers,
                    includeGlues,
                    includeAliases);
            final Object rootPart = handles.modelRootPart.invoke(ctx.modelSource());
            if (rootPart == null) return failed(command);
            final Object rawChildren = handles.partChildren.invoke(rootPart);
            if (!(rawChildren instanceof List<?> children)) return failed(command);
            final Object rawHeader = handles.csvObjectHeader.readStatic();
            if (!(rawHeader instanceof String[] header)) return failed(command);
            final ArrayList<String[]> rows = new ArrayList<>();
            rows.add(header);
            handles.csvCollectObjectRows.invokeStatic(filter, rows, children);
            return writeBytes(command, CsvWireCodec.encode(rows, encoding.charset()));
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    EditorCommandResult csvImportModelIds(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final Optional<EditorFileCommandOptions> rawOpts = command.options();
        final EditorCsvEncoding encoding;
        if (rawOpts.isPresent()) {
            if (!(rawOpts.get() instanceof EditorCsvModelIdsImportOptions typed)) {
                return rejected(command);
            }
            encoding = typed.encoding();
        } else {
            encoding = EditorCsvEncoding.UTF_8;
        }
        final String cubismVersion = ops.resolver.cubismVersion();
        if (cubismVersion == null || !encoding.supports(cubismVersion)) {
            return unsupportedVersion(command);
        }
        if (ops.authoringWriter == null || !hasNativeCsvCoreAliases()) {
            return unavailable(command);
        }
        final ActiveModelingContext ctx = ops.activeModelingContext();
        if (ctx == null) return invalidState(command);
        final List<String[]> rawRows;
        try {
            rawRows = CsvWireCodec.read(command.file(), encoding.charset());
        } catch (IOException | IllegalArgumentException readFailure) {
            return failed(command);
        }
        if (rawRows.isEmpty()) {
            return executed(command);
        }
        try {
            final VerifiedCsvEngineCallSites handles = csvEngineHandles();
            final Object csvInstance = handles.csvInstance.readStatic();
            final Object rawHeader = handles.csvObjectHeader.readStatic();
            final Object rawHandlers = handles.csvTypeHandlers.readStatic();
            final Object idValidator = handles.idValidatorInstance.readStatic();
            if (csvInstance == null
                    || !(rawHeader instanceof String[] header)
                    || !(rawHandlers instanceof Map<?, ?> typeHandlers)
                    || idValidator == null) {
                return failed(command);
            }

            final Object rawObjects = handles.modelAllObjects.invoke(ctx.modelSource());
            if (!(rawObjects instanceof List<?> allObjects)) return failed(command);
            final Map<UUID, String> existingIdByGuid = new HashMap<>();
            for (final Object obj : allObjects) {
                if (obj == null) continue;
                final UUID uuid = extractGuidUuid(handles, handles.objectGetGuid.invoke(obj));
                if (uuid != null) {
                    final Object idObj = handles.objectGetId.invoke(obj);
                    existingIdByGuid.put(uuid, idObj == null ? "" : idObj.toString());
                }
            }

            final Set<String> resultingIds = collectAllModelIds(handles, ctx.modelSource());
            final int startIndex = isNativeHeaderRow(rawRows.get(0), header) ? 1 : 0;
            final List<PlannedObjectRow> planned = new ArrayList<>();
            final Set<UUID> seenGuids = new HashSet<>();
            final List<String> newIds = new ArrayList<>();

            for (int i = startIndex; i < rawRows.size(); i++) {
                final String[] row = rawRows.get(i);
                final Object parsedRow = handles.csvParseObjectRow.invoke(csvInstance, i, row);
                if (parsedRow == null) return failed(command);
                final Object rawGuid = handles.objectRowGuid.invoke(parsedRow);
                final Object rawType = handles.objectRowType.invoke(parsedRow);
                final Object rawId = handles.objectRowId.invoke(parsedRow);
                final Object rawName = handles.objectRowName.invoke(parsedRow);
                if (!(rawGuid instanceof UUID guid)
                        || !(rawType instanceof String type)
                        || !(rawId instanceof String newId)
                        || !(rawName instanceof String newName)) {
                    return failed(command);
                }
                if (!existingIdByGuid.containsKey(guid) || !seenGuids.add(guid)) {
                    return failed(command);
                }
                final Object handler = typeHandlers.get(type);
                if (handler == null) return failed(command);
                if (newId.isBlank()
                        || newName.isBlank()
                        || !Boolean.TRUE.equals(handles.idValidatorIsValid.invoke(idValidator, newId, true))) {
                    return failed(command);
                }
                final String oldId = existingIdByGuid.get(guid);
                if (oldId != null && !oldId.isEmpty()) {
                    resultingIds.remove(oldId);
                }
                newIds.add(newId);
                planned.add(new PlannedObjectRow(handler, parsedRow, guid, newId, newName));
            }
            for (final String newId : newIds) {
                if (!resultingIds.add(newId)) {
                    return failed(command);
                }
            }
            if (planned.isEmpty()) {
                return executed(command);
            }

            final AtomicReference<Object> editRef = new AtomicReference<>();
            ops.authoringWriter.apply(EditorAuthoringWrite.of(CSV_MODEL_IDS_OP, CSV_NATIVE_UNDO_LABEL)
                    .subject("csv:model-ids")
                    .refusalLabel(CSV_NATIVE_UNDO_LABEL)
                    .admit((edit, label) -> {
                        if (edit == null) {
                            throw new IllegalStateException("Editor authoring edit group is unavailable.");
                        }
                        editRef.set(edit);
                    })
                    .mutate(() -> {
                        final Object groupUndo = editRef.get();
                        for (final PlannedObjectRow entry : planned) {
                            handles.handlerApply.invoke(
                                    entry.handler(), ctx.modelSource(), entry.parsedRow(), groupUndo);
                        }
                    })
                    .verifyApplied(() -> allObjectCsvRowsApplied(handles, ctx.modelSource(), planned))
                    .refresh(EnumSet.of(
                            EditorRefreshRequirement.MODEL_INSTANCES,
                            EditorRefreshRequirement.PART_PALETTE,
                            EditorRefreshRequirement.DEFORMER_PALETTE,
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY))
                    .afterCommit(() ->
                            handles.csvRefreshDocument.invoke(csvInstance, ctx.modelingDocument(), ctx.viewContext()))
                    .build());
            return executed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    EditorCommandResult csvExportModelIdsParameter(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final Optional<EditorFileCommandOptions> rawOpts = command.options();
        final EditorCsvEncoding encoding;
        if (rawOpts.isPresent()) {
            if (!(rawOpts.get() instanceof EditorCsvParameterExportOptions typed)) {
                return rejected(command);
            }
            encoding = typed.encoding();
        } else {
            encoding = EditorCsvEncoding.UTF_8;
        }
        final String cubismVersion = ops.resolver.cubismVersion();
        if (cubismVersion == null || !encoding.supports(cubismVersion)) {
            return unsupportedVersion(command);
        }
        if (!hasNativeCsvCoreAliases()) {
            return unavailable(command);
        }
        final ActiveModelingContext ctx = ops.activeModelingContext();
        if (ctx == null) return invalidState(command);
        try {
            final VerifiedCsvEngineCallSites handles = csvEngineHandles();
            final Object rawHeader = handles.csvParamHeader.readStatic();
            final Object paramSetCompanion = handles.paramSetCompanion.readStatic();
            final Object paramGroupGuidCompanion = handles.paramGroupGuidCompanion.readStatic();
            if (!(rawHeader instanceof String[] header)
                    || paramSetCompanion == null
                    || paramGroupGuidCompanion == null) {
                return failed(command);
            }
            final Object rootGroupGuid = handles.paramGroupGuidRoot.invoke(paramGroupGuidCompanion);
            final Object rawGroups = handles.paramSetGroups.invoke(paramSetCompanion, ctx.modelSource());
            final Object rawParams = handles.paramSetParams.invoke(paramSetCompanion, ctx.modelSource());
            if (!(rawGroups instanceof List<?> groups) || !(rawParams instanceof List<?> params)) {
                return failed(command);
            }
            final List<String[]> rows = new ArrayList<>(1 + groups.size() + params.size());
            rows.add(header);
            for (final Object group : groups) {
                if (group == null) continue;
                final Object groupGuid = handles.paramGroupGuid.invoke(group);
                if (Objects.equals(groupGuid, rootGroupGuid)) continue;
                final String guidText = extractGuidString(handles, groupGuid);
                final Object groupIdObj = handles.paramGroupId.invoke(group);
                final String groupId =
                        groupIdObj == null ? "" : stringOrEmpty(handles.paramGroupIdString.invoke(groupIdObj));
                final String groupName = stringOrEmpty(handles.paramGroupName.invoke(group));
                final Object labelColor = handles.paramGroupLabelColor.invoke(group);
                final Object labelType = labelColor == null ? null : handles.labelColorType.invoke(labelColor);
                final Object visColor = handles.paramGroupVisibilityColor.invoke(group);
                final String labelColorText = (labelType == null || visColor == null) ? "" : labelType + ":" + visColor;
                rows.add(new String[] {
                    guidText, "PARAMETER_GROUP", groupId, groupName, "", "", "", "", "", "", labelColorText
                });
            }
            for (final Object param : params) {
                if (param == null) continue;
                final String guidText = extractGuidString(handles, handles.paramGuid.invoke(param));
                final Object paramIdObj = handles.paramGetId.invoke(param);
                final String paramId =
                        paramIdObj == null ? "" : stringOrEmpty(handles.paramIdString.invoke(paramIdObj));
                final String paramName = stringOrEmpty(handles.paramGetName.invoke(param));
                final Object parentGroup = handles.paramParentGroup.invoke(param);
                final String parentGroupId;
                if (parentGroup != null) {
                    final Object pgIdObj = handles.paramGroupId.invoke(parentGroup);
                    parentGroupId = pgIdObj == null ? "" : stringOrEmpty(handles.paramGroupIdString.invoke(pgIdObj));
                } else {
                    parentGroupId = "";
                }
                final Object min = handles.paramGetMin.invoke(param);
                final Object def = handles.paramGetDefault.invoke(param);
                final Object max = handles.paramGetMax.invoke(param);
                final Object repeat = handles.paramIsRepeat.invoke(param);
                final String desc = stringOrEmpty(handles.paramGetDescription.invoke(param));
                rows.add(new String[] {
                    guidText,
                    "PARAMETER",
                    paramId,
                    paramName,
                    parentGroupId,
                    String.valueOf(min),
                    String.valueOf(def),
                    String.valueOf(max),
                    String.valueOf(repeat),
                    desc,
                    ""
                });
            }
            return writeBytes(command, CsvWireCodec.encode(rows, encoding.charset()));
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    EditorCommandResult csvImportModelIdsParameter(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final Optional<EditorFileCommandOptions> rawOpts = command.options();
        final EditorCsvEncoding encoding;
        if (rawOpts.isPresent()) {
            if (!(rawOpts.get() instanceof EditorCsvParameterImportOptions typed)) {
                return rejected(command);
            }
            encoding = typed.encoding();
        } else {
            encoding = EditorCsvEncoding.UTF_8;
        }
        final String cubismVersion = ops.resolver.cubismVersion();
        if (cubismVersion == null || !encoding.supports(cubismVersion)) {
            return unsupportedVersion(command);
        }
        if (ops.authoringWriter == null || !hasNativeCsvCoreAliases()) {
            return unavailable(command);
        }
        final ActiveModelingContext ctx = ops.activeModelingContext();
        if (ctx == null) return invalidState(command);
        final List<String[]> rawRows;
        try {
            rawRows = CsvWireCodec.read(command.file(), encoding.charset());
        } catch (IOException | IllegalArgumentException readFailure) {
            return failed(command);
        }
        if (rawRows.isEmpty()) {
            return executed(command);
        }
        try {
            final VerifiedCsvEngineCallSites handles = csvEngineHandles();
            final Object csvInstance = handles.csvInstance.readStatic();
            final Object rawHeader = handles.csvParamHeader.readStatic();
            final Object idValidator = handles.idValidatorInstance.readStatic();
            final Object paramSetCompanion = handles.paramSetCompanion.readStatic();
            if (csvInstance == null
                    || !(rawHeader instanceof String[] header)
                    || idValidator == null
                    || paramSetCompanion == null) {
                return failed(command);
            }

            final Map<UUID, String> existingGroupIdByGuid = new HashMap<>();
            final Object rawGroups = handles.paramSetGroups.invoke(paramSetCompanion, ctx.modelSource());
            if (rawGroups instanceof List<?> groups) {
                for (final Object group : groups) {
                    if (group == null) continue;
                    final UUID uuid = extractGuidUuid(handles, handles.paramGroupGuid.invoke(group));
                    if (uuid != null) {
                        final Object idObj = handles.paramGroupId.invoke(group);
                        existingGroupIdByGuid.put(
                                uuid, idObj == null ? "" : stringOrEmpty(handles.paramGroupIdString.invoke(idObj)));
                    }
                }
            }
            final Map<UUID, String> existingParamIdByGuid = new HashMap<>();
            final Object rawParams = handles.paramSetParams.invoke(paramSetCompanion, ctx.modelSource());
            if (rawParams instanceof List<?> params) {
                for (final Object param : params) {
                    if (param == null) continue;
                    final UUID uuid = extractGuidUuid(handles, handles.paramGuid.invoke(param));
                    if (uuid != null) {
                        final Object idObj = handles.paramGetId.invoke(param);
                        existingParamIdByGuid.put(
                                uuid, idObj == null ? "" : stringOrEmpty(handles.paramIdString.invoke(idObj)));
                    }
                }
            }

            final Set<String> resultingIds = collectAllModelIds(handles, ctx.modelSource());
            final int startIndex = isNativeHeaderRow(rawRows.get(0), header) ? 1 : 0;
            final List<PlannedParamCsvRow> groupRows = new ArrayList<>();
            final List<PlannedParamCsvRow> paramRows = new ArrayList<>();
            final List<String> newIds = new ArrayList<>();
            final Set<UUID> seenGuids = new HashSet<>();

            for (int i = startIndex; i < rawRows.size(); i++) {
                final String[] row = rawRows.get(i);
                final Object parsedRow = handles.csvParseParamRow.invoke(csvInstance, i, row, false);
                if (parsedRow == null) return failed(command);
                final Object rawGuid = handles.paramRowGuid.invoke(parsedRow);
                final Object rawType = handles.paramRowType.invoke(parsedRow);
                final Object rawId = handles.paramRowId.invoke(parsedRow);
                final Object rawName = handles.paramRowName.invoke(parsedRow);
                if (!(rawType instanceof String type)
                        || !(rawId instanceof String newId)
                        || !(rawName instanceof String newName)) {
                    return failed(command);
                }
                if (rawGuid != null && !(rawGuid instanceof UUID)) {
                    return failed(command);
                }
                final UUID guid = (UUID) rawGuid;
                if (guid != null && !seenGuids.add(guid)) {
                    return failed(command);
                }
                if (newId.isBlank()
                        || newName.isBlank()
                        || !Boolean.TRUE.equals(handles.idValidatorIsValid.invoke(idValidator, newId, true))) {
                    return failed(command);
                }
                if ("PARAMETER_GROUP".equals(type)) {
                    if (guid != null) {
                        final String oldId = existingGroupIdByGuid.get(guid);
                        if (oldId != null && !oldId.isEmpty()) {
                            resultingIds.remove(oldId);
                        }
                    }
                    groupRows.add(new PlannedParamCsvRow(parsedRow, newId, newName));
                } else if ("PARAMETER".equals(type)) {
                    final float min = ((Number) handles.paramRowMin.invoke(parsedRow)).floatValue();
                    final float def = ((Number) handles.paramRowDefault.invoke(parsedRow)).floatValue();
                    final float max = ((Number) handles.paramRowMax.invoke(parsedRow)).floatValue();
                    if (!Float.isFinite(min)
                            || !Float.isFinite(def)
                            || !Float.isFinite(max)
                            || !(min < max)
                            || def < min
                            || def > max) {
                        return failed(command);
                    }
                    if (guid != null) {
                        final String oldId = existingParamIdByGuid.get(guid);
                        if (oldId != null && !oldId.isEmpty()) {
                            resultingIds.remove(oldId);
                        }
                    }
                    paramRows.add(new PlannedParamCsvRow(parsedRow, newId, newName));
                } else {
                    return failed(command);
                }
                newIds.add(newId);
            }
            for (final String newId : newIds) {
                if (!resultingIds.add(newId)) {
                    return failed(command);
                }
            }
            if (groupRows.isEmpty() && paramRows.isEmpty()) {
                return executed(command);
            }

            final AtomicReference<Object> editRef = new AtomicReference<>();
            ops.authoringWriter.apply(EditorAuthoringWrite.of(CSV_PARAM_IDS_OP, CSV_NATIVE_UNDO_LABEL)
                    .subject("csv:parameter-ids")
                    .refusalLabel(CSV_NATIVE_UNDO_LABEL)
                    .admit((edit, label) -> {
                        if (edit == null) {
                            throw new IllegalStateException("Editor authoring edit group is unavailable.");
                        }
                        editRef.set(edit);
                    })
                    .mutate(() -> {
                        final Object groupUndo = editRef.get();
                        for (final PlannedParamCsvRow groupRow : groupRows) {
                            handles.csvApplyParamGroup.invoke(
                                    csvInstance, groupRow.parsedRow(), ctx.modelSource(), groupUndo);
                        }
                        for (final PlannedParamCsvRow paramRow : paramRows) {
                            handles.csvApplyParam.invoke(
                                    csvInstance, paramRow.parsedRow(), ctx.modelSource(), groupUndo);
                        }
                    })
                    .verifyApplied(() -> allParameterCsvRowsApplied(
                            handles, paramSetCompanion, ctx.modelSource(), groupRows, paramRows))
                    .refresh(EnumSet.of(
                            EditorRefreshRequirement.MODEL_INSTANCES,
                            EditorRefreshRequirement.PARAMETER_PALETTE,
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY))
                    .afterCommit(() -> {
                        final Object completePack = handles.modelingDocCompletePack.invoke(ctx.modelingDocument());
                        if (completePack != null) {
                            handles.completePackUpdateParameter.invoke(completePack, true);
                        }
                        handles.csvRefreshDocument.invoke(csvInstance, ctx.modelingDocument(), ctx.viewContext());
                    })
                    .build());
            return executed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    private static Set<String> collectAllModelIds(final VerifiedCsvEngineCallSites handles, final Object modelSource) {
        final Set<String> ids = new HashSet<>();
        final Object handler = handles.modelHandler.invoke(modelSource);
        if (handler == null) return ids;
        final Object idTable = handles.modelHandlerIdTable.invoke(handler);
        if (idTable == null) return ids;
        final Object rawIds = handles.idTableAllIds.invoke(idTable);
        if (rawIds instanceof List<?> list) {
            for (final Object id : list) {
                if (id != null) {
                    ids.add(id.toString());
                }
            }
        }
        return ids;
    }

    private static String extractGuidString(final VerifiedCsvEngineCallSites handles, final Object guidObj) {
        if (guidObj == null) return "";
        final Object value = handles.guidValue.invoke(guidObj);
        return value == null ? "" : value.toString();
    }

    private static UUID extractGuidUuid(final VerifiedCsvEngineCallSites handles, final Object guidObj) {
        final String text = extractGuidString(handles, guidObj);
        if (text.isBlank()) return null;
        try {
            return UUID.fromString(text.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static boolean isNativeHeaderRow(final String[] row, final String[] header) {
        if (row == null || row.length == 0 || header == null || header.length == 0) {
            return false;
        }
        return header[0].equalsIgnoreCase(row[0].trim())
                || ("GUID".equalsIgnoreCase(row[0].trim())
                        && row.length >= 2
                        && "Types".equalsIgnoreCase(row[1].trim()));
    }

    private static boolean allObjectCsvRowsApplied(
            final VerifiedCsvEngineCallSites handles, final Object modelSource, final List<PlannedObjectRow> planned) {
        final Object rawObjects = handles.modelAllObjects.invoke(modelSource);
        if (!(rawObjects instanceof List<?> allObjects)) return false;
        final Map<UUID, Object> byGuid = new HashMap<>();
        for (final Object obj : allObjects) {
            if (obj == null) continue;
            final UUID uuid = extractGuidUuid(handles, handles.objectGetGuid.invoke(obj));
            if (uuid != null) {
                byGuid.put(uuid, obj);
            }
        }
        for (final PlannedObjectRow entry : planned) {
            final Object obj = byGuid.get(entry.guid());
            if (obj == null) return false;
            final String actualId = stringOrEmpty(handles.objectGetId.invoke(obj));
            final String actualName = stringOrEmpty(handles.objectGetName.invoke(obj));
            if (!entry.expectedId().equals(actualId) || !entry.expectedName().equals(actualName)) {
                return false;
            }
        }
        return true;
    }

    private static boolean allParameterCsvRowsApplied(
            final VerifiedCsvEngineCallSites handles,
            final Object paramSetCompanion,
            final Object modelSource,
            final List<PlannedParamCsvRow> groupRows,
            final List<PlannedParamCsvRow> paramRows) {
        if (!groupRows.isEmpty()) {
            final Object rawGroups = handles.paramSetGroups.invoke(paramSetCompanion, modelSource);
            if (!(rawGroups instanceof List<?> groups)) return false;
            final Map<String, String> nameByGroupId = new HashMap<>();
            for (final Object group : groups) {
                if (group == null) continue;
                final Object idObj = handles.paramGroupId.invoke(group);
                final String id = idObj == null ? "" : stringOrEmpty(handles.paramGroupIdString.invoke(idObj));
                nameByGroupId.put(id, stringOrEmpty(handles.paramGroupName.invoke(group)));
            }
            for (final PlannedParamCsvRow expected : groupRows) {
                if (!expected.expectedName().equals(nameByGroupId.get(expected.expectedId()))) {
                    return false;
                }
            }
        }
        if (!paramRows.isEmpty()) {
            final Object rawParams = handles.paramSetParams.invoke(paramSetCompanion, modelSource);
            if (!(rawParams instanceof List<?> params)) return false;
            final Map<String, String> nameByParamId = new HashMap<>();
            for (final Object param : params) {
                if (param == null) continue;
                final Object idObj = handles.paramGetId.invoke(param);
                final String id = idObj == null ? "" : stringOrEmpty(handles.paramIdString.invoke(idObj));
                nameByParamId.put(id, stringOrEmpty(handles.paramGetName.invoke(param)));
            }
            for (final PlannedParamCsvRow expected : paramRows) {
                if (!expected.expectedName().equals(nameByParamId.get(expected.expectedId()))) {
                    return false;
                }
            }
        }
        return true;
    }

    private record PlannedObjectRow(
            Object handler, Object parsedRow, UUID guid, String expectedId, String expectedName) {}

    private record PlannedParamCsvRow(Object parsedRow, String expectedId, String expectedName) {}

    private static EditorCommandResult writeBytes(final ResolvedEditorFileCommand command, final byte[] bytes) {
        try {
            Files.write(command.file(), bytes);
            return executed(command);
        } catch (IOException failure) {
            return failed(command);
        }
    }

    EditorCommandResult importSceneFromAnimation(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.sceneContext.hasSceneContentAliases()
                || !ops.hasAll(
                        SERIALIZE_INSTANCE,
                        SERIALIZE_GET_XML_FROM_FILE,
                        SERIALIZE_READ_XML,
                        ANIMATION_CLASS,
                        ANIMATION_SCENES,
                        IMPORT_SCENE_INSTANCE,
                        IMPORT_SCENE_REBIND_RESOURCES,
                        COPY_PARAM_MODE_NEW_GUID,
                        COPY_PARAM_CREATE,
                        COPY_PARAM_DRIVE,
                        SCENE_SOURCE_DEEP_COPY,
                        SCENE_SOURCE_SCENE_NAME,
                        SCENE_SOURCE_GUID,
                        SCENE_SOURCE_TAG,
                        SCENE_SOURCE_SET_TAG,
                        FILE_GUID_VALUE,
                        ANIMATION_CONTENT_ADD_SCENE,
                        ANIMATION_CONTENT_SCENE_DOCS,
                        ANIMATION_CONTENT_DELETE_SCENE,
                        ANIMATION_CONTENT_COMPLETE_PACK,
                        COMPLETE_PACK_UPDATE_MANAGER,
                        UPDATE_MANAGER_UPDATE_SCENE,
                        ANIMATION_CONTENT_UPDATE_LAST_MODIFIED,
                        FILE_SCENE_DOC_EDIT_MODE,
                        FILE_SCENE_EDIT_MODE_IS_EDITING,
                        FILE_SCENE_EDIT_MODE_BEGIN_EDIT,
                        FILE_SCENE_EDIT_MODE_END_EDIT,
                        FILE_GROUP_UNDO_ADD_EDIT,
                        FILE_UNDO_FACTORY_INSTANCE,
                        FILE_UNDO_FACTORY_CREATE)) {
            return unavailable(command);
        }
        final VerifiedSceneImportCallSites importSites;
        try {
            importSites = sceneImportHandles();
        } catch (VerifiedAccessException failure) {
            return unavailable(command);
        }
        final EditorSceneImportOptions options =
                command.options().orElse(null) instanceof EditorSceneImportOptions sceneOptions
                        ? sceneOptions
                        : EditorSceneImportOptions.defaults();
        final Object sceneDoc = ops.activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final Object content = ops.sceneContext.animationContent(sceneDoc);
        if (content == null) return invalidState(command);
        final Object editMode = importSites.sceneDocEditMode.invoke(sceneDoc);
        if (editMode == null) return failed(command);
        if (Boolean.TRUE.equals(importSites.sceneEditModeIsEditing.invoke(editMode))) {
            return invalidState(command);
        }
        final Object importer = importSites.importSceneInstance.readStatic();
        final Object serializer = importSites.serializeInstance.readStatic();
        final Object newGuidMode = importSites.copyParamModeNewGuid.readStatic();
        final Object undoFactory = importSites.undoFactoryInstance.readStatic();
        if (importer == null || serializer == null || newGuidMode == null || undoFactory == null) {
            return unavailable(command);
        }
        final List<Object> sourceScenes;
        try {
            final Object xmlDoc = importSites.serializeGetXmlFromFile.invoke(
                    serializer, command.file().toFile());
            if (xmlDoc == null) {
                return failed(command);
            }
            final Object deserialized = importSites.serializeReadXml.invoke(serializer, xmlDoc, new HashMap<>());
            if (deserialized == null || !importSites.animationClass.isInstance(deserialized)) {
                return failed(command);
            }
            final Object rawScenes = importSites.animationScenes.invoke(deserialized);
            if (!(rawScenes instanceof List<?> sceneList) || sceneList.isEmpty()) {
                return invalidState(command);
            }
            final List<Object> validated = new ArrayList<>(sceneList.size());
            for (final Object scene : sceneList) {
                if (scene == null) {
                    return failed(command);
                }
                validated.add(scene);
            }
            sourceScenes = List.copyOf(validated);
        } catch (RuntimeException failure) {
            return failed(command);
        }
        final List<Object> selectedScenes;
        try {
            selectedScenes = filterScenesForImport(importSites, sourceScenes, options);
            if (selectedScenes == null) {
                return failed(command);
            }
        } catch (RuntimeException failure) {
            return failed(command);
        }
        final List<Object> copiedScenes = new ArrayList<>(selectedScenes.size());
        try {
            for (final Object sourceScene : selectedScenes) {
                importSites.importSceneRebindResources.invoke(importer, sourceScene, content);
                final Object copyParam = importSites.copyParamCreate.construct(newGuidMode, Boolean.FALSE);
                if (copyParam == null) {
                    return failed(command);
                }
                final Object copyCallback = ops.resolver.createFunctionalArgumentProxy(
                        COPY_PARAM_DRIVE, 0, ignored -> importSites.sceneSourceDeepCopy.invoke(sourceScene, copyParam));
                final Object copiedScene = importSites.copyParamDrive.invoke(copyParam, copyCallback);
                if (copiedScene == null) {
                    return failed(command);
                }
                applySceneTagSuffixIfPresent(importSites, copiedScene, options.tagSuffix());
                copiedScenes.add(copiedScene);
            }
        } catch (RuntimeException failure) {
            return failed(command);
        }
        final List<Object> immutableCopiedScenes = List.copyOf(copiedScenes);
        final boolean openImportedScenes = options.openImportedScenes();
        final Set<Object> existingSceneDocs = snapshotSceneDocs(importSites, content);
        boolean editBegun = false;
        try {
            final Object groupUndo = importSites.sceneEditModeBeginEdit.invoke(editMode, IMPORT_SCENE_UNDO_LABEL);
            if (groupUndo == null) {
                return failed(command);
            }
            editBegun = true;
            for (final Object copiedScene : immutableCopiedScenes) {
                importSites.animationContentAddScene.invoke(content, copiedScene, Boolean.valueOf(openImportedScenes));
            }
            final List<Object> trackedAddedDocs =
                    new ArrayList<>(collectAddedSceneDocs(importSites, content, existingSceneDocs));
            final Runnable undoAction = () -> {
                for (int i = trackedAddedDocs.size() - 1; i >= 0; i--) {
                    importSites.animationContentDeleteScene.invoke(content, trackedAddedDocs.get(i));
                }
                trackedAddedDocs.clear();
            };
            final Runnable redoAction = () -> {
                final Set<Object> beforeRedo = snapshotSceneDocs(importSites, content);
                for (final Object copiedScene : immutableCopiedScenes) {
                    importSites.animationContentAddScene.invoke(
                            content, copiedScene, Boolean.valueOf(openImportedScenes));
                }
                trackedAddedDocs.clear();
                trackedAddedDocs.addAll(collectAddedSceneDocs(importSites, content, beforeRedo));
            };
            final Object redoProxy =
                    ops.resolver.createFunctionalArgumentProxy(FILE_UNDO_FACTORY_CREATE, 2, ignored -> {
                        redoAction.run();
                        return null;
                    });
            final Object undoProxy =
                    ops.resolver.createFunctionalArgumentProxy(FILE_UNDO_FACTORY_CREATE, 3, ignored -> {
                        undoAction.run();
                        return null;
                    });
            final Object updatedProxy =
                    ops.resolver.createFunctionalArgumentProxy(FILE_UNDO_FACTORY_CREATE, 4, ignored -> {
                        refreshAnimationScenesAndDirty(importSites, content);
                        return null;
                    });
            final Object undoable = importSites.undoFactoryCreate.invoke(
                    undoFactory, IMPORT_SCENE_UNDO_LABEL, Boolean.FALSE, redoProxy, undoProxy, updatedProxy);
            if (undoable == null) {
                throw new IllegalStateException("Animation undo factory returned null undoable");
            }
            final Object accepted = importSites.groupUndoAddEdit.invoke(groupUndo, undoable, Boolean.TRUE);
            EditorAuthoringWrite.requireUndoAccepted(accepted, IMPORT_SCENE_UNDO_LABEL);
            final Object ended = importSites.sceneEditModeEndEdit.invoke(editMode, Boolean.FALSE, null);
            if (!Boolean.TRUE.equals(ended)) {
                throw new IllegalStateException("Animation endEdit did not commit undo group");
            }
            editBegun = false;
            refreshAnimationScenesAndDirty(importSites, content);
            return executed(command);
        } catch (RuntimeException failure) {
            rollbackAddedSceneDocs(importSites, content, existingSceneDocs);
            if (editBegun) {
                cancelOpenAnimationEdit(importSites, editMode);
            }
            return failed(command);
        }
    }

    private List<Object> filterScenesForImport(
            final VerifiedSceneImportCallSites importSites,
            final List<Object> sourceScenes,
            final EditorSceneImportOptions options) {
        final Set<String> requestedNames = new LinkedHashSet<>(options.sceneNames());
        final Set<String> requestedGuids = new LinkedHashSet<>(options.sceneGuids());
        if (requestedNames.isEmpty() && requestedGuids.isEmpty()) {
            return sourceScenes;
        }
        final Set<String> matchedNames = new LinkedHashSet<>();
        final Set<String> matchedGuids = new LinkedHashSet<>();
        final List<Object> selected = new ArrayList<>();
        for (final Object scene : sourceScenes) {
            boolean matched = false;
            if (!requestedNames.isEmpty()) {
                final Object rawName = importSites.sceneSourceSceneName.invoke(scene);
                if (rawName instanceof String name && requestedNames.contains(name)) {
                    matchedNames.add(name);
                    matched = true;
                }
            }
            if (!requestedGuids.isEmpty()) {
                final String guid = readSceneGuidString(importSites, scene);
                if (guid != null && requestedGuids.contains(guid)) {
                    matchedGuids.add(guid);
                    matched = true;
                }
            }
            if (matched) {
                selected.add(scene);
            }
        }
        if (selected.isEmpty()
                || !matchedNames.containsAll(requestedNames)
                || !matchedGuids.containsAll(requestedGuids)) {
            return null;
        }
        return List.copyOf(selected);
    }

    private String readSceneGuidString(final VerifiedSceneImportCallSites importSites, final Object scene) {
        final Object rawGuid = importSites.sceneSourceGuid.invoke(scene);
        if (rawGuid == null) {
            return null;
        }
        final Object unwrapped = importSites.guidValue.invoke(rawGuid);
        return unwrapped instanceof String guid ? guid : null;
    }

    private void applySceneTagSuffixIfPresent(
            final VerifiedSceneImportCallSites importSites,
            final Object copiedScene,
            final Optional<String> tagSuffix) {
        if (tagSuffix.isEmpty()) {
            return;
        }
        final String suffix = tagSuffix.get();
        final Object rawTag = importSites.sceneSourceTag.invoke(copiedScene);
        final String existingTag = rawTag instanceof String tag ? tag : "";
        final String updatedTag = existingTag.isBlank() ? suffix : existingTag + " " + suffix;
        importSites.sceneSourceSetTag.invoke(copiedScene, updatedTag);
    }

    private void refreshAnimationScenesAndDirty(final VerifiedSceneImportCallSites importSites, final Object content) {
        final Object completePack = importSites.animationContentCompletePack.invoke(content);
        if (completePack != null) {
            final Object updateManager = importSites.completePackUpdateManager.invoke(completePack);
            if (updateManager != null) {
                importSites.updateManagerUpdateScene.invoke(updateManager, content);
            }
        }
        importSites.animationContentUpdateLastModified.invoke(content);
    }

    private void cancelOpenAnimationEdit(final VerifiedSceneImportCallSites importSites, final Object editMode) {
        try {
            if (Boolean.TRUE.equals(importSites.sceneEditModeIsEditing.invoke(editMode))) {
                importSites.sceneEditModeEndEdit.invoke(editMode, Boolean.TRUE, null);
            }
        } catch (RuntimeException ignored) {
            // Best-effort cleanup before reporting FAILED.
        }
    }

    private List<Object> collectAddedSceneDocs(
            final VerifiedSceneImportCallSites importSites, final Object content, final Set<Object> existingSceneDocs) {
        final Object rawDocs = importSites.animationContentSceneDocs.invoke(content);
        if (!(rawDocs instanceof List<?> currentDocs)) {
            return List.of();
        }
        final List<Object> addedDocs = new ArrayList<>();
        for (final Object doc : currentDocs) {
            if (doc != null && !existingSceneDocs.contains(doc)) {
                addedDocs.add(doc);
            }
        }
        return addedDocs;
    }

    private Set<Object> snapshotSceneDocs(final VerifiedSceneImportCallSites importSites, final Object content) {
        final Set<Object> snapshot = Collections.newSetFromMap(new IdentityHashMap<>());
        final Object rawDocs = importSites.animationContentSceneDocs.invoke(content);
        if (rawDocs instanceof List<?> docs) {
            snapshot.addAll(docs);
        }
        return snapshot;
    }

    private void rollbackAddedSceneDocs(
            final VerifiedSceneImportCallSites importSites, final Object content, final Set<Object> existingSceneDocs) {
        try {
            final List<Object> addedDocs = collectAddedSceneDocs(importSites, content, existingSceneDocs);
            for (int i = addedDocs.size() - 1; i >= 0; i--) {
                importSites.animationContentDeleteScene.invoke(content, addedDocs.get(i));
            }
        } catch (RuntimeException ignored) {
            // Best-effort rollback before reporting FAILED.
        }
    }

    EditorCommandResult exportAsTemplate(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final NativeModelTemplateBridge.ExportTarget target;
        if (command.bundleScoped()) {
            final Path bundleRoot = command.file().getParent();
            if (bundleRoot == null) return rejected(command);
            final String baseName = deriveTemplateBaseName(command.file());
            final Path modelFile = command.file();
            final Path thumbnailFile = bundleRoot.resolve(TEMPLATE_THUMBNAIL_FILE);
            final Path metadataFile = bundleRoot.resolve(baseName + ".json");
            if (!EditorFileUsePointGuard.admitBundleWrite(bundleRoot, modelFile, command.overwritePolicy())
                            .allowed()
                    || !EditorFileUsePointGuard.admitBundleWrite(bundleRoot, thumbnailFile, command.overwritePolicy())
                            .allowed()
                    || !EditorFileUsePointGuard.admitBundleWrite(bundleRoot, metadataFile, command.overwritePolicy())
                            .allowed()) {
                return rejected(command);
            }
            target = NativeModelTemplateBridge.ExportTarget.bundle(modelFile, baseName, thumbnailFile, metadataFile);
        } else {
            target = NativeModelTemplateBridge.ExportTarget.singleFile(command.file());
        }
        try {
            ops.templateExporter.accept(target);
            if (!Files.isRegularFile(target.modelFile()) || Files.size(target.modelFile()) <= 0L) {
                return failed(command);
            }
            if (target.bundleScoped()
                    && (!Files.isRegularFile(target.metadataFile()) || Files.size(target.metadataFile()) <= 0L)) {
                return failed(command);
            }
            return executed(command);
        } catch (UnsupportedOperationException unavailable) {
            return unavailable(command);
        } catch (IllegalStateException invalidState) {
            return invalidState(command);
        } catch (UncheckedIOException | IllegalArgumentException | IOException failure) {
            return failed(command);
        }
    }

    EditorCommandResult exportEmbeddedModel(final ResolvedEditorFileCommand command) {
        if (!command.bundleScoped() || !ops.admit(command)) return rejected(command);
        final Path bundleRoot = command.file().getParent();
        if (bundleRoot == null) return rejected(command);
        if (ops.editorModelResolver == null
                || !ops.editorModelResolver.authorizesFeature(
                        EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.REQUIRED_ALIASES)
                || !ops.hasAll(
                        ops.appInstanceAlias,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE)) {
            return unavailable(command);
        }
        final Object source = ops.activeModelSource();
        if (source == null) return invalidState(command);
        final Object currentModel = ops.callSites(ops.editorModelResolver)
                .modelSourceCurrentInstance()
                .invoke(source);
        if (currentModel == null) return invalidState(command);
        final boolean extendEdge =
                ops.editorModelResolver.hasAlias(EditorMocExportSelectorContract.SET_EXTEND_EDGE_ALIAS);
        final boolean includeDisplayInfo = ops.editorModelResolver.authorizesFeature(
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID,
                EditorMocExportSelectorContract.DISPLAY_INFO_ALIASES);
        final boolean includeModelJson =
                hasAllIn(ops.editorModelResolver, EditorMocExportSelectorContract.MODEL_JSON_ALIASES);
        final boolean includePhysicsJson =
                hasAllIn(ops.editorModelResolver, EditorMocExportSelectorContract.PHYSICS_JSON_ALIASES);
        final Path fileName = command.file().getFileName();
        if (fileName == null) return rejected(command);
        final String mocFileName = fileName.toString();
        final String baseName = deriveBundleBaseName(command.file());
        final CubismMocExportSettings settings =
                command.options().orElse(null) instanceof EditorEmbeddedModelExportOptions embeddedOptions
                        ? embeddedOptions.settings()
                        : new CubismMocExportSettings(
                                0f,
                                0f,
                                100f,
                                false,
                                false,
                                false,
                                false,
                                extendEdge,
                                includeDisplayInfo,
                                Optional.empty(),
                                includeModelJson,
                                includePhysicsJson);
        final EditorMocExportAccess access = new EditorMocExportAccess(ops.editorModelResolver);
        if (settings.exportType().orElse(CubismMocExportType.SDK) == CubismMocExportType.NIZIMA) {
            return exportEmbeddedModelNizima(command, bundleRoot, baseName, source, currentModel, settings, access);
        }
        final Path effectiveMocPath = RuntimeModelExportHooks.resolveEffectivePath(command.file());
        final String effectiveMocFileName = RuntimeModelExportHooks.effectiveFileName(effectiveMocPath, mocFileName);
        final CubismMocExport export = access.exportMoc(baseName, effectiveMocFileName, source, currentModel, settings);
        final EditorMocExportBundleLayout layout =
                EditorMocExportBundleLayout.fromExport(baseName, effectiveMocFileName, export);
        final Map<Path, byte[]> companionOutputs = new LinkedHashMap<>();
        final List<CubismExportTexture> textures = export.textures();
        try {
            final byte[][] encodedTextures = encodeTexturesPng(textures);
            for (int i = 0; i < textures.size(); i++) {
                final String relPath = layout.texturePaths().get(i);
                companionOutputs.put(EditorMocExportBundleLayout.resolve(bundleRoot, relPath), encodedTextures[i]);
            }
        } catch (IOException failure) {
            return failed(command);
        }
        layout.companionJsonFiles(export)
                .forEach((rel, json) -> companionOutputs.put(
                        EditorMocExportBundleLayout.resolve(bundleRoot, rel), json.getBytes(StandardCharsets.UTF_8)));
        final Predicate<Path> writeAdmitter = outputPath -> EditorFileUsePointGuard.admitBundleWrite(
                        bundleRoot, outputPath, command.overwritePolicy())
                .allowed();
        if (!RuntimeModelExportHooks.allAdmitted(effectiveMocPath, companionOutputs.keySet(), writeAdmitter)) {
            return rejected(command);
        }
        try {
            final ActiveModelingContext ctx = ops.activeModelingContext();
            final String documentId = ctx != null && ctx.modelingDocument() != null
                    ? dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge.resolveModelDocumentId(
                            ctx.modelingDocument())
                    : (baseName != null && !baseName.isBlank() ? baseName : "model");
            if (!RuntimeModelExportHooks.writeExportBundle(
                    documentId, command.file(), effectiveMocPath, export.moc3(), companionOutputs, writeAdmitter)) {
                return rejected(command);
            }
        } catch (DocumentArchiveExportVetoedException vetoed) {
            return rejected(command);
        } catch (IOException failure) {
            return failed(command);
        }
        return executed(command);
    }

    private EditorCommandResult exportEmbeddedModelNizima(
            final ResolvedEditorFileCommand command,
            final Path bundleRoot,
            final String baseName,
            final Object source,
            final Object currentModel,
            final CubismMocExportSettings settings,
            final EditorMocExportAccess access) {
        final CubismMocExport export;
        try {
            export = access.exportMoc(baseName, null, source, currentModel, settings);
        } catch (IllegalStateException invalidState) {
            return invalidState(command);
        } catch (UncheckedIOException | IllegalArgumentException failure) {
            return failed(command);
        }
        final CubismMocExport.NizimaBundle bundle = export.nizimaBundle().orElse(null);
        if (bundle == null) {
            return failed(command);
        }
        final EditorMocExportBundleLayout.NizimaThreeBundleLayout threeLayout;
        try {
            threeLayout = EditorMocExportBundleLayout.forNizima(export);
        } catch (IllegalArgumentException invalidLayout) {
            return failed(command);
        }
        final Path exportZipTarget = EditorMocExportBundleLayout.resolve(bundleRoot, threeLayout.exportZipName());
        final Path previewZipTarget = EditorMocExportBundleLayout.resolve(bundleRoot, threeLayout.previewZipName());
        final Path originalZipTarget = EditorMocExportBundleLayout.resolve(bundleRoot, threeLayout.originalZipName());
        final Predicate<Path> writeAdmitter = outputPath -> EditorFileUsePointGuard.admitBundleWrite(
                        bundleRoot, outputPath, command.overwritePolicy())
                .allowed();
        if (!allNizimaTargetsAdmitted(exportZipTarget, previewZipTarget, originalZipTarget, writeAdmitter)) {
            return rejected(command);
        }
        final byte[][] mainEncodedTextures;
        final byte[][] previewEncodedTextures;
        try {
            mainEncodedTextures = encodeTexturesPng(export.textures());
            previewEncodedTextures = bundle.previewTextures() == export.textures()
                    ? mainEncodedTextures
                    : encodeTexturesPng(bundle.previewTextures());
        } catch (IOException failure) {
            return failed(command);
        }
        final Map<String, byte[]> exportZipEntries = buildNizimaInnerZipEntries(
                threeLayout.mainLayout(),
                export.moc3(),
                mainEncodedTextures,
                threeLayout.mainLayout().companionJsonFiles(export));
        final Map<String, byte[]> previewZipEntries = buildNizimaInnerZipEntries(
                threeLayout.previewLayout(),
                export.moc3(),
                previewEncodedTextures,
                threeLayout.companionJsonFilesForPreview(export));
        final Map<String, byte[]> originalZipEntries =
                Map.of(normalizeZipEntryName(threeLayout.originalCmo3EntryName()), bundle.sourceCmo3Bytes());
        return writeNizimaThreeBundleZips(
                command,
                bundleRoot,
                exportZipTarget,
                previewZipTarget,
                originalZipTarget,
                exportZipEntries,
                previewZipEntries,
                originalZipEntries,
                writeAdmitter,
                DEFAULT_ATOMIC_MOVER);
    }

    static EditorCommandResult writeNizimaThreeBundleZips(
            final ResolvedEditorFileCommand command,
            final Path bundleRoot,
            final Path exportZipTarget,
            final Path previewZipTarget,
            final Path originalZipTarget,
            final Map<String, byte[]> exportZipEntries,
            final Map<String, byte[]> previewZipEntries,
            final Map<String, byte[]> originalZipEntries,
            final Predicate<Path> writeAdmitter,
            final AtomicFileMover mover) {
        if (!allNizimaTargetsAdmitted(exportZipTarget, previewZipTarget, originalZipTarget, writeAdmitter)) {
            return rejected(command);
        }
        try (TempFiles.Handle exportTemp =
                        TempFiles.createIn(bundleRoot, NIZIMA_TEMP_ZIP_PREFIX, NIZIMA_TEMP_ZIP_SUFFIX);
                TempFiles.Handle previewTemp =
                        TempFiles.createIn(bundleRoot, NIZIMA_TEMP_ZIP_PREFIX, NIZIMA_TEMP_ZIP_SUFFIX);
                TempFiles.Handle originalTemp =
                        TempFiles.createIn(bundleRoot, NIZIMA_TEMP_ZIP_PREFIX, NIZIMA_TEMP_ZIP_SUFFIX)) {
            writeDeterministicZip(exportTemp.path(), exportZipEntries);
            writeDeterministicZip(previewTemp.path(), previewZipEntries);
            writeDeterministicZip(originalTemp.path(), originalZipEntries);
            if (!allNizimaTargetsAdmitted(exportZipTarget, previewZipTarget, originalZipTarget, writeAdmitter)) {
                return rejected(command);
            }
            final AtomicReference<IOException> ioFailure = new AtomicReference<>();
            final boolean moved = DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        try {
                            mover.move(exportTemp.path(), exportZipTarget);
                            exportTemp.retain();
                            mover.move(previewTemp.path(), previewZipTarget);
                            previewTemp.retain();
                            mover.move(originalTemp.path(), originalZipTarget);
                            originalTemp.retain();
                            return Boolean.TRUE;
                        } catch (IOException error) {
                            ioFailure.set(error);
                            return Boolean.FALSE;
                        }
                    },
                    Boolean::booleanValue);
            if (ioFailure.get() != null) {
                throw ioFailure.get();
            }
            if (!moved) {
                return rejected(command);
            }
        } catch (DocumentArchiveExportVetoedException vetoed) {
            return rejected(command);
        } catch (IOException failure) {
            return failed(command);
        }
        return executed(command);
    }

    private static boolean allNizimaTargetsAdmitted(
            final Path exportZipTarget,
            final Path previewZipTarget,
            final Path originalZipTarget,
            final Predicate<Path> writeAdmitter) {
        return writeAdmitter.test(exportZipTarget)
                && writeAdmitter.test(previewZipTarget)
                && writeAdmitter.test(originalZipTarget);
    }

    private static Map<String, byte[]> buildNizimaInnerZipEntries(
            final EditorMocExportBundleLayout layout,
            final byte[] moc3Bytes,
            final byte[][] encodedTextures,
            final Map<String, String> companionJsonFiles) {
        final Map<String, byte[]> entries = new TreeMap<>();
        entries.put(normalizeZipEntryName(layout.mocFileName()), moc3Bytes);
        final List<String> texturePaths = layout.texturePaths();
        for (int i = 0; i < texturePaths.size(); i++) {
            entries.put(normalizeZipEntryName(texturePaths.get(i)), encodedTextures[i]);
        }
        companionJsonFiles.forEach(
                (rel, json) -> entries.put(normalizeZipEntryName(rel), json.getBytes(StandardCharsets.UTF_8)));
        return entries;
    }

    private static String normalizeZipEntryName(final String entryName) {
        return entryName.replace('\\', '/');
    }

    private static void writeDeterministicZip(final Path targetZip, final Map<String, byte[]> entries)
            throws IOException {
        final Map<String, byte[]> sortedEntries = entries instanceof TreeMap ? entries : new TreeMap<>(entries);
        try (OutputStream fileOut = Files.newOutputStream(targetZip);
                BufferedOutputStream bufferedOut = new BufferedOutputStream(fileOut, NIZIMA_ZIP_BUFFER_BYTES);
                ZipOutputStream zipOut = new ZipOutputStream(bufferedOut, StandardCharsets.UTF_8)) {
            zipOut.setLevel(Deflater.BEST_SPEED);
            for (Map.Entry<String, byte[]> item : sortedEntries.entrySet()) {
                final String entryName = normalizeZipEntryName(item.getKey());
                final byte[] payload = item.getValue();
                final ZipEntry entry = new ZipEntry(entryName);
                entry.setLastModifiedTime(DETERMINISTIC_ZIP_TIME);
                if (isPrecompressedExtension(entryName)) {
                    final CRC32 crc = new CRC32();
                    crc.update(payload);
                    entry.setMethod(ZipEntry.STORED);
                    entry.setSize(payload.length);
                    entry.setCompressedSize(payload.length);
                    entry.setCrc(crc.getValue());
                } else {
                    entry.setMethod(ZipEntry.DEFLATED);
                }
                zipOut.putNextEntry(entry);
                zipOut.write(payload);
                zipOut.closeEntry();
            }
        }
    }

    private static boolean isPrecompressedExtension(final String entryName) {
        final int lastDot = entryName.lastIndexOf('.');
        final int lastSlash = entryName.lastIndexOf('/');
        if (lastDot <= lastSlash) {
            return false;
        }
        final String ext = entryName.substring(lastDot).toLowerCase(Locale.ROOT);
        return PRECOMPRESSED_ZIP_EXTENSIONS.contains(ext);
    }

    EditorCommandResult exportPhysicsSettings(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.hasAll(
                ops.appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                PHYSICS_SETTINGS_SET,
                PHYSICS_VERIFIED_SET,
                PHYSICS_EXPORTER_CREATE,
                PHYSICS_EXPORT_JSON)) return unavailable(command);
        final Object source = ops.activeModelSource();
        if (source == null) return invalidState(command);
        final var calls = ops.callSites(ops.resolver);
        final Object physicsSet = calls.filePhysicsSettingsSet().invoke(source);
        if (physicsSet == null) return invalidState(command);
        final boolean ignorePhysicsFps =
                command.options().orElse(null) instanceof EditorFileCommandOptions.PhysicsSettingsExportOptions o
                        && o.ignorePhysicsFps();
        final Object verified = calls.filePhysicsVerifiedSet().invoke(physicsSet, source, ignorePhysicsFps);
        if (verified == null) return failed(command);
        final Object rawJson = calls.filePhysicsExportJson()
                .invoke(calls.newFilePhysicsExporterCreate().construct(), source, verified);
        if (!(rawJson instanceof String json) || json.isBlank()) return failed(command);
        return writeUtf8(command, json);
    }

    EditorCommandResult modelingTemplate(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        try {
            ops.templateApplier.accept(command.file().toFile());
            return executed(command);
        } catch (UnsupportedOperationException unavailable) {
            return unavailable(command);
        } catch (IllegalStateException e) {
            return e instanceof LifecycleOperationVetoedException ? rejected(command) : invalidState(command);
        } catch (IllegalArgumentException invalidFile) {
            return failed(command);
        }
    }

    EditorCommandResult replaceModel(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.sceneContext.hasSceneAnimationAliases()
                || !ops.hasAll(
                        ANIMATION_CURRENT_SCENE,
                        ANIMATION_RESOURCE_MANAGER,
                        RESOURCE_MANAGER_GET_RESOURCE_FOR,
                        RESOURCE_MANAGER_ROOT_GROUP,
                        RESOURCE_MANAGER_UPDATE_MAP,
                        RESOURCE_GROUP_ADD,
                        SCENE_ALL_TRACKS,
                        TRACK_LIVE2D_MODEL,
                        TRACK_RESET_MODEL,
                        TRACK_RESOURCE_REF,
                        RESOURCE_LINKED_MODEL,
                        RESOURCE_LINKED_MODEL_CREATE,
                        RESOURCE_LINKED_MODEL_RELOAD,
                        RESOURCE_REF_RELOAD,
                        RESOURCE_RELOAD_CONTEXT_COMPANION,
                        RESOURCE_RELOAD_CONTEXT_CREATE)
                || !EditorAnimationModelReplacementService.hasRequiredReplacementAliases(ops.editorModelResolver)) {
            return unavailable(command);
        }
        final Object sceneDoc = ops.sceneContext.activeSceneDocument();
        final Object animation = sceneDoc == null ? null : ops.sceneContext.animation(sceneDoc);
        if (sceneDoc == null || animation == null) return invalidState(command);
        final EditorModelTrackTarget target =
                command.options().orElse(null) instanceof EditorModelTrackSelectionOptions selectionOptions
                        ? selectionOptions.targetTrack()
                        : EditorModelTrackTarget.first();
        final Object modelTrack = ops.resolveLive2DModelTrack(target);
        if (modelTrack == null) return invalidState(command);
        try (EditorAnimationModelReplacementService service = new EditorAnimationModelReplacementService(
                ops.editorModelResolver,
                ops.authoringCoordinator(),
                ops.animationResourceLifecycleEventsSupplier.get())) {
            service.replaceModelOnTrack(
                    sceneDoc, animation, modelTrack, command.file().toFile());
            return executed(command);
        } catch (AnimationResourceVetoedException vetoed) {
            return rejected(command);
        } catch (VerifiedAccessException accessFailure) {
            return accessFailure.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION
                    ? unavailable(command)
                    : failed(command);
        } catch (EditorAmbientTransactionRejection rejected) {
            return invalidState(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    EditorCommandResult replaceModelResource(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.sceneContext.hasSceneAnimationAliases()
                || !ops.hasAll(
                        ANIMATION_CURRENT_SCENE,
                        ANIMATION_RESOURCE_MANAGER,
                        RESOURCE_MANAGER_UPDATE_MAP,
                        SCENE_ALL_TRACKS,
                        TRACK_LIVE2D_MODEL,
                        TRACK_RESOURCE_REF,
                        RESOURCE_FILE_BASE,
                        RESOURCE_SET_SRC_FILE,
                        RESOURCE_REF_RELOAD,
                        RESOURCE_LINKED_MODEL_RELOAD,
                        RESOURCE_RELOAD_CONTEXT_COMPANION,
                        RESOURCE_RELOAD_CONTEXT_CREATE)
                || !EditorAnimationModelReplacementService.hasRequiredRelinkAliases(ops.editorModelResolver)) {
            return unavailable(command);
        }
        final Object sceneDoc = ops.sceneContext.activeSceneDocument();
        final Object animation = sceneDoc == null ? null : ops.sceneContext.animation(sceneDoc);
        if (sceneDoc == null || animation == null) return invalidState(command);
        final EditorModelTrackTarget target =
                command.options().orElse(null) instanceof EditorModelTrackSelectionOptions selectionOptions
                        ? selectionOptions.targetTrack()
                        : EditorModelTrackTarget.first();
        final Object modelTrack = ops.resolveLive2DModelTrack(target);
        if (modelTrack == null) return invalidState(command);
        final Object ref = ops.callSites(ops.resolver).fileTrackResourceRef().invoke(modelTrack);
        if (ref == null
                || !ops.callSites(ops.resolver).fileResourceFileBaseClass().isInstance(ref))
            return invalidState(command);
        try (EditorAnimationModelReplacementService service = new EditorAnimationModelReplacementService(
                ops.editorModelResolver,
                ops.authoringCoordinator(),
                ops.animationResourceLifecycleEventsSupplier.get())) {
            service.relinkResource(sceneDoc, animation, ref, command.file().toFile(), true);
            return executed(command);
        } catch (AnimationResourceVetoedException vetoed) {
            return rejected(command);
        } catch (VerifiedAccessException accessFailure) {
            return accessFailure.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION
                    ? unavailable(command)
                    : failed(command);
        } catch (EditorAmbientTransactionRejection rejected) {
            return invalidState(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    private static String stringOrEmpty(final Object value) {
        return value == null ? "" : value.toString();
    }

    private static String deriveTemplateBaseName(final Path targetFile) {
        final Path fileName = targetFile.getFileName();
        if (fileName == null) {
            return DEFAULT_TEMPLATE_BASE_NAME;
        }
        String name = fileName.toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".cmo3")) {
            name = name.substring(0, name.length() - ".cmo3".length());
        }
        final String cleaned = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return DEFAULT_TEMPLATE_BASE_NAME;
        }
        return cleaned;
    }

    private static String deriveBundleBaseName(final Path targetFile) {
        return EditorMocExportBundleLayout.deriveBaseNameFromMocPath(targetFile);
    }

    static EditorCommandResult writeUtf8(final ResolvedEditorFileCommand command, final String text) {
        try {
            Files.writeString(command.file(), text, StandardCharsets.UTF_8);
            return executed(command);
        } catch (IOException failure) {
            return failed(command);
        }
    }
}
