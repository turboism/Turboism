package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.ActiveModelingContext;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Prebound host call sites, field handles, and constructors for Cubism's non-modal native CSV
 * engine across all reviewed Cubism Editor versions ({@code 5.0.00–5.3.05}).
 *
 * <p>All obfuscated host class, field, and method identities are externalized in
 * {@code compatibility/cubism/verification-src/editor-file-commands.json}. No modal dialog entry
 * points are bound.</p>
 */
final class VerifiedCsvEngineCallSites implements AutoCloseable {

    static final String CSV_FORMAT_PARAM_GUID_V534 = "cubism.editor-command.file.csv.format-param-guid-v534";
    static final String MODEL_HANDLER_REMOVE_PARAM = "cubism.editor-command.file.model-handler.remove-param";
    static final String MODELING_VIEW_MODEL = "cubism.editor-command.file.modeling-view.model";
    static final String MODEL_PARAMETER_SET = "cubism.editor-command.file.model.parameter-set";
    static final String PARAM_GROUP_PARENT_GROUP = "cubism.editor-command.file.param-group.parent-group";
    static final String PARAM_GROUP_HANDLER = "cubism.editor-command.file.param-group.handler";
    static final String PARAM_GROUP_HANDLER_REMOVE_GROUP =
            "cubism.editor-command.file.param-group-handler.remove-group";

    private final VerifiedCallSiteBundle bundle;
    final VerifiedFieldHandle csvInstance;
    final VerifiedFieldHandle csvObjectHeader;
    final VerifiedFieldHandle csvParamHeader;
    final VerifiedFieldHandle csvTypeHandlers;
    final VerifiedConstructorCallSite csvFilterCreateV50;
    final VerifiedConstructorCallSite csvFilterCreateV53;
    final VerifiedMethodCallSite csvFormatParamGuidV534;
    final VerifiedMethodCallSite csvCollectObjectRows;
    final VerifiedMethodCallSite csvParseObjectRow;
    final VerifiedMethodCallSite csvParseParamRow;
    final VerifiedMethodCallSite csvApplyParamGroup;
    final VerifiedMethodCallSite csvApplyParam;
    final VerifiedMethodCallSite csvRefreshDocument;
    final VerifiedMethodCallSite objectRowGuid;
    final VerifiedMethodCallSite objectRowType;
    final VerifiedMethodCallSite objectRowId;
    final VerifiedMethodCallSite objectRowName;
    final VerifiedMethodCallSite paramRowGuid;
    final VerifiedMethodCallSite paramRowType;
    final VerifiedMethodCallSite paramRowId;
    final VerifiedMethodCallSite paramRowName;
    final VerifiedMethodCallSite paramRowMin;
    final VerifiedMethodCallSite paramRowDefault;
    final VerifiedMethodCallSite paramRowMax;
    final VerifiedMethodCallSite handlerApply;

    final VerifiedMethodCallSite modelRootPart;
    final VerifiedMethodCallSite partChildren;
    final VerifiedMethodCallSite modelAllObjects;
    final VerifiedMethodCallSite objectGetId;
    final VerifiedMethodCallSite objectGetName;
    final VerifiedMethodCallSite objectGetGuid;
    final VerifiedMethodCallSite guidValue;
    final VerifiedMethodCallSite modelHandler;
    final VerifiedMethodCallSite modelHandlerIdTable;
    final VerifiedMethodCallSite modelHandlerRemoveParam;
    final VerifiedMethodCallSite modelingViewModel;
    final VerifiedMethodCallSite modelParameterSet;
    final VerifiedMethodCallSite idTableAllIds;
    final VerifiedFieldHandle idValidatorInstance;
    final VerifiedMethodCallSite idValidatorIsValid;

    final VerifiedFieldHandle paramSetCompanion;
    final VerifiedMethodCallSite paramSetGroups;
    final VerifiedMethodCallSite paramSetParams;
    final VerifiedFieldHandle paramGroupGuidCompanion;
    final VerifiedMethodCallSite paramGroupGuidRoot;
    final VerifiedMethodCallSite paramGroupGuid;
    final VerifiedMethodCallSite paramGroupId;
    final VerifiedMethodCallSite paramGroupIdString;
    final VerifiedMethodCallSite paramGroupName;
    final VerifiedMethodCallSite paramGroupLabelColor;
    final VerifiedMethodCallSite paramGroupVisibilityColor;
    final VerifiedMethodCallSite paramGroupParentGroup;
    final VerifiedMethodCallSite paramGroupHandler;
    final VerifiedMethodCallSite paramGroupHandlerRemoveGroup;
    final VerifiedMethodCallSite labelColorType;
    final VerifiedMethodCallSite paramGuid;
    final VerifiedMethodCallSite paramGetId;
    final VerifiedMethodCallSite paramIdString;
    final VerifiedMethodCallSite paramGetName;
    final VerifiedMethodCallSite paramParentGroup;
    final VerifiedMethodCallSite paramGetMin;
    final VerifiedMethodCallSite paramGetDefault;
    final VerifiedMethodCallSite paramGetMax;
    final VerifiedMethodCallSite paramIsRepeat;
    final VerifiedMethodCallSite paramGetDescription;

    final VerifiedMethodCallSite modelingDocEditMode;
    final VerifiedMethodCallSite modelingDocCompletePack;
    final VerifiedMethodCallSite completePackUpdateParameter;
    final VerifiedMethodCallSite editModeIsEditing;
    final VerifiedMethodCallSite editModeBeginEdit;
    final VerifiedMethodCallSite editModeEndEdit;
    final VerifiedMethodCallSite groupUndoAddEdit;
    final VerifiedMethodCallSite groupUndoUndo;

    private VerifiedCsvEngineCallSites(final VerifiedMemberResolver resolver, final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.csvInstance = bundle.bindStaticField(CSV_INSTANCE);
        this.csvObjectHeader = bundle.bindStaticField(CSV_OBJECT_HEADER);
        this.csvParamHeader = bundle.bindStaticField(CSV_PARAM_HEADER);
        this.csvTypeHandlers = bundle.bindStaticField(CSV_TYPE_HANDLERS);
        this.csvFilterCreateV50 =
                resolver.hasAlias(CSV_FILTER_CREATE_V50) ? bundle.bindConstructor(CSV_FILTER_CREATE_V50) : null;
        this.csvFilterCreateV53 =
                resolver.hasAlias(CSV_FILTER_CREATE_V53) ? bundle.bindConstructor(CSV_FILTER_CREATE_V53) : null;
        this.csvFormatParamGuidV534 =
                resolver.hasAlias(CSV_FORMAT_PARAM_GUID_V534) ? bundle.bindStatic(CSV_FORMAT_PARAM_GUID_V534) : null;
        this.csvCollectObjectRows = bundle.bindStatic(CSV_COLLECT_OBJECT_ROWS);
        this.csvParseObjectRow = bundle.bind(CSV_PARSE_OBJECT_ROW);
        this.csvParseParamRow = bundle.bind(CSV_PARSE_PARAM_ROW);
        this.csvApplyParamGroup = bundle.bind(CSV_APPLY_PARAM_GROUP);
        this.csvApplyParam = bundle.bind(CSV_APPLY_PARAM);
        this.csvRefreshDocument = bundle.bind(CSV_REFRESH_DOCUMENT);
        this.objectRowGuid = bundle.bind(CSV_OBJECT_ROW_GUID);
        this.objectRowType = bundle.bind(CSV_OBJECT_ROW_TYPE);
        this.objectRowId = bundle.bind(CSV_OBJECT_ROW_ID);
        this.objectRowName = bundle.bind(CSV_OBJECT_ROW_NAME);
        this.paramRowGuid = bundle.bind(CSV_PARAM_ROW_GUID);
        this.paramRowType = bundle.bind(CSV_PARAM_ROW_TYPE);
        this.paramRowId = bundle.bind(CSV_PARAM_ROW_ID);
        this.paramRowName = bundle.bind(CSV_PARAM_ROW_NAME);
        this.paramRowMin = bundle.bind(CSV_PARAM_ROW_MIN);
        this.paramRowDefault = bundle.bind(CSV_PARAM_ROW_DEFAULT);
        this.paramRowMax = bundle.bind(CSV_PARAM_ROW_MAX);
        this.handlerApply = bundle.bind(CSV_HANDLER_APPLY);

        this.modelRootPart = bundle.bind(MODEL_ROOT_PART);
        this.partChildren = bundle.bind(PART_CHILDREN);
        this.modelAllObjects = bundle.bind(MODEL_ALL_OBJECTS);
        this.objectGetId = bundle.bind(OBJECT_GET_ID);
        this.objectGetName = bundle.bind(OBJECT_GET_NAME);
        this.objectGetGuid = bundle.bind(OBJECT_GET_GUID);
        this.guidValue = bundle.bind(FILE_GUID_VALUE);
        this.modelHandler = bundle.bind(MODEL_HANDLER);
        this.modelHandlerIdTable = bundle.bind(MODEL_HANDLER_ID_TABLE);
        this.modelHandlerRemoveParam = bundle.bind(MODEL_HANDLER_REMOVE_PARAM);
        this.modelingViewModel = bundle.bind(MODELING_VIEW_MODEL);
        this.modelParameterSet = bundle.bind(MODEL_PARAMETER_SET);
        this.idTableAllIds = bundle.bind(ID_TABLE_ALL_IDS);
        this.idValidatorInstance = bundle.bindStaticField(ID_VALIDATOR_INSTANCE);
        this.idValidatorIsValid = bundle.bind(ID_VALIDATOR_IS_VALID);

        this.paramSetCompanion = bundle.bindStaticField(PARAM_SET_COMPANION);
        this.paramSetGroups = bundle.bind(PARAM_SET_GROUPS);
        this.paramSetParams = bundle.bind(PARAM_SET_PARAMS);
        this.paramGroupGuidCompanion = bundle.bindStaticField(PARAM_GROUP_GUID_COMPANION);
        this.paramGroupGuidRoot = bundle.bind(PARAM_GROUP_GUID_ROOT);
        this.paramGroupGuid = bundle.bind(PARAM_GROUP_GUID);
        this.paramGroupId = bundle.bind(PARAM_GROUP_ID);
        this.paramGroupIdString = bundle.bind(PARAM_GROUP_ID_STRING);
        this.paramGroupName = bundle.bind(PARAM_GROUP_NAME);
        this.paramGroupLabelColor = bundle.bind(PARAM_GROUP_LABEL_COLOR);
        this.paramGroupVisibilityColor = bundle.bind(PARAM_GROUP_VISIBILITY_COLOR);
        this.paramGroupParentGroup = bundle.bind(PARAM_GROUP_PARENT_GROUP);
        this.paramGroupHandler = bundle.bind(PARAM_GROUP_HANDLER);
        this.paramGroupHandlerRemoveGroup = bundle.bind(PARAM_GROUP_HANDLER_REMOVE_GROUP);
        this.labelColorType = bundle.bind(LABEL_COLOR_TYPE);
        this.paramGuid = bundle.bind(PARAM_GUID);
        this.paramGetId = bundle.bind(PARAM_GET_ID);
        this.paramIdString = bundle.bind(PARAM_ID_STRING);
        this.paramGetName = bundle.bind(PARAM_GET_NAME);
        this.paramParentGroup = bundle.bind(PARAM_PARENT_GROUP);
        this.paramGetMin = bundle.bind(PARAM_GET_MIN);
        this.paramGetDefault = bundle.bind(PARAM_GET_DEFAULT);
        this.paramGetMax = bundle.bind(PARAM_GET_MAX);
        this.paramIsRepeat = bundle.bind(PARAM_IS_REPEAT);
        this.paramGetDescription = bundle.bind(PARAM_GET_DESCRIPTION);

        this.modelingDocEditMode = bundle.bind(MODELING_DOC_EDIT_MODE);
        this.modelingDocCompletePack = bundle.bind(MODELING_DOC_COMPLETE_PACK);
        this.completePackUpdateParameter = bundle.bind(COMPLETE_PACK_UPDATE_PARAMETER);
        this.editModeIsEditing = bundle.bind(FILE_SCENE_EDIT_MODE_IS_EDITING);
        this.editModeBeginEdit = bundle.bind(FILE_SCENE_EDIT_MODE_BEGIN_EDIT);
        this.editModeEndEdit = bundle.bind(FILE_SCENE_EDIT_MODE_END_EDIT);
        this.groupUndoAddEdit = bundle.bind(FILE_GROUP_UNDO_ADD_EDIT);
        this.groupUndoUndo = bundle.bind(GROUP_UNDO_UNDO);
    }

    static VerifiedCsvEngineCallSites bind(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(resolver, bundle -> new VerifiedCsvEngineCallSites(resolver, bundle));
    }

    static boolean hasNativeCsvCoreAliases(final VerifiedEditorFileCommandOperations ops) {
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
                        MODEL_HANDLER_REMOVE_PARAM,
                        MODELING_VIEW_MODEL,
                        MODEL_PARAMETER_SET,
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
                        PARAM_GROUP_PARENT_GROUP,
                        PARAM_GROUP_HANDLER,
                        PARAM_GROUP_HANDLER_REMOVE_GROUP,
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
                        FILE_GROUP_UNDO_ADD_EDIT,
                        GROUP_UNDO_UNDO)
                && (ops.resolver.hasAlias(CSV_FILTER_CREATE_V53) || ops.resolver.hasAlias(CSV_FILTER_CREATE_V50));
    }

    Set<String> collectAllModelIds(final Object modelSource) {
        final Set<String> ids = new HashSet<>();
        final Object handler = modelHandler.invoke(modelSource);
        if (handler == null) return ids;
        final Object idTable = modelHandlerIdTable.invoke(handler);
        if (idTable == null) return ids;
        final Object rawIds = idTableAllIds.invoke(idTable);
        if (rawIds instanceof List<?> list) {
            for (final Object id : list) {
                if (id != null) {
                    ids.add(id.toString());
                }
            }
        }
        return ids;
    }

    String extractGuidString(final Object guidObj) {
        if (guidObj == null) return "";
        final Object value = guidValue.invoke(guidObj);
        return value == null ? "" : value.toString();
    }

    UUID extractGuidUuid(final Object guidObj) {
        final String text = extractGuidString(guidObj);
        if (text.isBlank()) return null;
        try {
            return UUID.fromString(text.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    static boolean isNativeHeaderRow(final String[] row, final String[] header) {
        if (row == null || row.length == 0 || header == null || header.length == 0) {
            return false;
        }
        return header[0].equalsIgnoreCase(row[0].trim())
                || ("GUID".equalsIgnoreCase(row[0].trim())
                        && row.length >= 2
                        && "Types".equalsIgnoreCase(row[1].trim()));
    }

    boolean allObjectCsvRowsApplied(final Object modelSource, final List<PlannedObjectRow> planned) {
        final Object rawObjects = modelAllObjects.invoke(modelSource);
        if (!(rawObjects instanceof List<?> allObjects)) return false;
        final Map<UUID, Object> byGuid = new HashMap<>();
        for (final Object obj : allObjects) {
            if (obj == null) continue;
            final UUID uuid = extractGuidUuid(objectGetGuid.invoke(obj));
            if (uuid != null) {
                byGuid.put(uuid, obj);
            }
        }
        for (final PlannedObjectRow entry : planned) {
            final Object obj = byGuid.get(entry.guid());
            if (obj == null) return false;
            final String actualId = stringOrEmpty(objectGetId.invoke(obj));
            final String actualName = stringOrEmpty(objectGetName.invoke(obj));
            if (!entry.expectedId().equals(actualId) || !entry.expectedName().equals(actualName)) {
                return false;
            }
        }
        return true;
    }

    String formatParameterExportGuid(final Object guidObj, final boolean emptyGuid) {
        if (emptyGuid) {
            // Matches native 5.3.04+ U.a(U$c, CParameterGroupEntryGuid) semantics ("") without
            // instantiating the modal dialog U$c, and provides identical template output on 5.0.00-5.3.03.
            supportsNativeEmptyGuidFormat();
            return "";
        }
        return extractGuidString(guidObj);
    }

    void deleteExistingParametersAndGroups(
            final ActiveModelingContext ctx,
            final Object groupUndo,
            final List<Object> existingParams,
            final List<Object> existingNonRootGroups,
            final Object rootGroupGuid) {
        if (existingParams.isEmpty() && existingNonRootGroups.isEmpty()) {
            return;
        }
        final Object handler = modelHandler.invoke(ctx.modelSource());
        final Object model = modelingViewModel.invoke(ctx.viewContext());
        final Object parameterSet = model == null ? null : modelParameterSet.invoke(model);
        if (handler == null || parameterSet == null) {
            throw new IllegalStateException(
                    "Model handler or parameter set is unavailable for replaceExisting import.");
        }
        for (final Object param : existingParams) {
            final Object guid = paramGuid.invoke(param);
            if (guid == null) {
                throw new IllegalStateException("Existing parameter GUID is unavailable.");
            }
            final Object undoable = modelHandlerRemoveParam.invoke(handler, guid, parameterSet, true);
            if (undoable != null) {
                groupUndoAddEdit.invoke(groupUndo, undoable, true);
            }
        }
        final List<Object> orderedGroups = sortGroupsChildFirst(existingNonRootGroups, rootGroupGuid);
        for (final Object group : orderedGroups) {
            final Object groupGuid = paramGroupGuid.invoke(group);
            if (Objects.equals(groupGuid, rootGroupGuid)) {
                continue;
            }
            final Object parentGroup = paramGroupParentGroup.invoke(group);
            if (parentGroup == null) {
                continue;
            }
            final Object parentHandler = paramGroupHandler.invoke(parentGroup);
            if (parentHandler == null) {
                throw new IllegalStateException("Parent parameter group handler is unavailable.");
            }
            final Object undoable = paramGroupHandlerRemoveGroup.invoke(parentHandler, group, parameterSet, true, true);
            if (undoable != null) {
                groupUndoAddEdit.invoke(groupUndo, undoable, true);
            }
        }
    }

    private List<Object> sortGroupsChildFirst(final List<Object> groups, final Object rootGroupGuid) {
        if (groups.size() <= 1) {
            return groups;
        }
        final List<Object> sorted = new ArrayList<>(groups);
        final Map<Object, Integer> depthByGroup = new IdentityHashMap<>();
        for (final Object group : sorted) {
            int depth = 0;
            Object cursor = group;
            final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            while (cursor != null && visited.add(cursor)) {
                final Object parent = paramGroupParentGroup.invoke(cursor);
                if (parent == null || Objects.equals(paramGroupGuid.invoke(parent), rootGroupGuid)) {
                    break;
                }
                depth++;
                cursor = parent;
            }
            depthByGroup.put(group, depth);
        }
        sorted.sort((left, right) ->
                Integer.compare(depthByGroup.getOrDefault(right, 0), depthByGroup.getOrDefault(left, 0)));
        return sorted;
    }

    boolean allParameterCsvRowsApplied(
            final Object paramSetCompanionObj,
            final Object modelSource,
            final Object rootGroupGuid,
            final List<PlannedParamCsvRow> groupRows,
            final List<PlannedParamCsvRow> paramRows,
            final boolean replaceExisting) {
        if (replaceExisting || !groupRows.isEmpty()) {
            final Object rawGroups = paramSetGroups.invoke(paramSetCompanionObj, modelSource);
            if (!(rawGroups instanceof List<?> groups)) return false;
            final Map<String, String> nameByGroupId = new HashMap<>();
            int nonRootGroupCount = 0;
            for (final Object group : groups) {
                if (group == null) continue;
                final Object groupGuid = paramGroupGuid.invoke(group);
                if (Objects.equals(groupGuid, rootGroupGuid)) {
                    continue;
                }
                nonRootGroupCount++;
                final Object idObj = paramGroupId.invoke(group);
                final String id = idObj == null ? "" : stringOrEmpty(paramGroupIdString.invoke(idObj));
                nameByGroupId.put(id, stringOrEmpty(paramGroupName.invoke(group)));
            }
            if (replaceExisting && nonRootGroupCount != groupRows.size()) {
                return false;
            }
            for (final PlannedParamCsvRow expected : groupRows) {
                if (!expected.expectedName().equals(nameByGroupId.get(expected.expectedId()))) {
                    return false;
                }
            }
        }
        if (replaceExisting || !paramRows.isEmpty()) {
            final Object rawParams = paramSetParams.invoke(paramSetCompanionObj, modelSource);
            if (!(rawParams instanceof List<?> params)) return false;
            final Map<String, String> nameByParamId = new HashMap<>();
            int paramCount = 0;
            for (final Object param : params) {
                if (param == null) continue;
                paramCount++;
                final Object idObj = paramGetId.invoke(param);
                final String id = idObj == null ? "" : stringOrEmpty(paramIdString.invoke(idObj));
                nameByParamId.put(id, stringOrEmpty(paramGetName.invoke(param)));
            }
            if (replaceExisting && paramCount != paramRows.size()) {
                return false;
            }
            for (final PlannedParamCsvRow expected : paramRows) {
                if (!expected.expectedName().equals(nameByParamId.get(expected.expectedId()))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static String stringOrEmpty(final Object value) {
        return value == null ? "" : value.toString();
    }

    record PlannedObjectRow(Object handler, Object parsedRow, UUID guid, String expectedId, String expectedName) {}

    record PlannedParamCsvRow(Object parsedRow, String expectedId, String expectedName) {}

    boolean supportsAliasFilter() {
        return csvFilterCreateV53 != null;
    }

    boolean supportsNativeEmptyGuidFormat() {
        return csvFormatParamGuidV534 != null;
    }

    Object createFilter(
            final boolean includeParts,
            final boolean includeArtMeshes,
            final boolean includeArtPaths,
            final boolean includeWarpDeformers,
            final boolean includeRotationDeformers,
            final boolean includeGlues,
            final boolean includeAliases) {
        if (csvFilterCreateV53 != null) {
            return csvFilterCreateV53.construct(
                    includeParts,
                    includeArtMeshes,
                    includeArtPaths,
                    includeWarpDeformers,
                    includeRotationDeformers,
                    includeGlues,
                    includeAliases);
        }
        if (csvFilterCreateV50 != null) {
            return csvFilterCreateV50.construct(
                    includeParts,
                    includeArtMeshes,
                    includeArtPaths,
                    includeWarpDeformers,
                    includeRotationDeformers,
                    includeGlues);
        }
        throw new IllegalStateException("Neither 5.0-5.2 nor 5.3+ CSV filter constructor is bound");
    }

    @Override
    public void close() {
        bundle.close();
    }
}
