package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Prebound host call sites, field handles, and constructors for Cubism's non-modal native CSV
 * engine across all reviewed Cubism Editor versions ({@code 5.0.00–5.3.05}).
 *
 * <p>All obfuscated host class, field, and method identities are externalized in
 * {@code compatibility/cubism/verification-src/editor-file-commands.json}. No modal dialog entry
 * points are bound.</p>
 */
final class VerifiedCsvEngineCallSites implements AutoCloseable {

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
