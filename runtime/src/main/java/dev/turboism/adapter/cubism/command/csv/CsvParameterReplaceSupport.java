package dev.turboism.adapter.cubism.command.csv;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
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
import java.util.function.Supplier;

/**
 * Helper logic and lifecycle-cached generated call sites for Cubism's non-modal native CSV
 * parameter replacement and unified empty-GUID template export across all reviewed Cubism Editor
 * versions ({@code 5.0.00–5.3.05}).
 */
public final class CsvParameterReplaceSupport {

    /** Verified host alias for {@code U.a(U$c, CParameterGroupEntryGuid)} on {@code 5.3.04+}. */
    public static final String CSV_FORMAT_PARAM_GUID_V534 = "cubism.editor-command.file.csv.format-param-guid-v534";

    /** Verified host alias for {@code ModelHandler.a(CParameterGuid, CParameterSet, boolean)}. */
    public static final String MODEL_HANDLER_REMOVE_PARAM = "cubism.editor-command.file.model-handler.remove-param";

    /** Verified host alias for {@code CEViewContext_ModelingView.getModel()}. */
    public static final String MODELING_VIEW_MODEL = "cubism.editor-command.file.modeling-view.model";

    /** Verified host alias for {@code CModel.getParameterSet()}. */
    public static final String MODEL_PARAMETER_SET = "cubism.editor-command.file.model.parameter-set";

    /** Verified host alias for {@code CParameterGroup.getParentGroup()}. */
    public static final String PARAM_GROUP_PARENT_GROUP = "cubism.editor-command.file.param-group.parent-group";

    /** Verified host alias for {@code CParameterGroup.getHandler()}. */
    public static final String PARAM_GROUP_HANDLER = "cubism.editor-command.file.param-group.handler";

    /** Verified host alias for {@code CParameterGroupHandler.a(CParameterGroup, CParameterSet, boolean, boolean)}. */
    public static final String PARAM_GROUP_HANDLER_REMOVE_GROUP =
            "cubism.editor-command.file.param-group-handler.remove-group";

    private final Supplier<VerifiedMemberResolver> resolverSupplier;
    private volatile GeneratedCsvParameterReplaceCallSites callSites;

    /**
     * Creates a new CSV parameter replacement support instance backed by {@code resolverSupplier}.
     *
     * @param resolverSupplier supplier returning the verified host member resolver for the active Cubism version
     */
    public CsvParameterReplaceSupport(final Supplier<VerifiedMemberResolver> resolverSupplier) {
        this.resolverSupplier = Objects.requireNonNull(resolverSupplier, "resolverSupplier");
    }

    /**
     * Returns the lifecycle-cached generated call-site bundle for CSV helper operations.
     *
     * @return prebound generated call-site bundle
     */
    public GeneratedCsvParameterReplaceCallSites callSites() {
        GeneratedCsvParameterReplaceCallSites existing = callSites;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            existing = callSites;
            if (existing == null) {
                existing = GeneratedCsvParameterReplaceCallSites.bind(
                        Objects.requireNonNull(resolverSupplier.get(), "resolver"));
                callSites = existing;
            }
            return existing;
        }
    }

    private static final List<String> CORE_CSV_ALIASES = List.of(
            "cubism.editor-command.canvas.current-view-context",
            "cubism.editor-command.canvas.modeling-view",
            "cubism.editor-command.canvas.modeling-doc",
            "cubism.editor-command.canvas.model-source",
            "cubism.editor-command.file.csv.instance",
            "cubism.editor-command.file.csv.object-header",
            "cubism.editor-command.file.csv.param-header",
            "cubism.editor-command.file.csv.type-handlers",
            "cubism.editor-command.file.csv.collect-object-rows",
            "cubism.editor-command.file.csv.parse-object-row",
            "cubism.editor-command.file.csv.parse-param-row",
            "cubism.editor-command.file.csv.apply-param-group",
            "cubism.editor-command.file.csv.apply-param",
            "cubism.editor-command.file.csv.refresh-document",
            "cubism.editor-command.file.csv.object-row.guid",
            "cubism.editor-command.file.csv.object-row.type",
            "cubism.editor-command.file.csv.object-row.id",
            "cubism.editor-command.file.csv.object-row.name",
            "cubism.editor-command.file.csv.param-row.guid",
            "cubism.editor-command.file.csv.param-row.type",
            "cubism.editor-command.file.csv.param-row.id",
            "cubism.editor-command.file.csv.param-row.name",
            "cubism.editor-command.file.csv.param-row.min",
            "cubism.editor-command.file.csv.param-row.default",
            "cubism.editor-command.file.csv.param-row.max",
            "cubism.editor-command.file.csv.handler.apply",
            "cubism.editor-command.file.model.root-part",
            "cubism.editor-command.file.part.children",
            "cubism.editor-command.file.model.all-objects",
            "cubism.editor-command.file.object.get-id",
            "cubism.editor-command.file.object.get-guid",
            "cubism.editor-command.file.guid.value",
            "cubism.editor-command.file.model.handler",
            "cubism.editor-command.file.model-handler.id-table",
            MODEL_HANDLER_REMOVE_PARAM,
            MODELING_VIEW_MODEL,
            MODEL_PARAMETER_SET,
            "cubism.editor-command.file.id-table.all-ids",
            "cubism.editor-command.file.id-validator.instance",
            "cubism.editor-command.file.id-validator.is-valid",
            "cubism.editor-command.file.param-set.companion",
            "cubism.editor-command.file.param-set.groups",
            "cubism.editor-command.file.param-set.params",
            "cubism.editor-command.file.param-group-guid.companion",
            "cubism.editor-command.file.param-group-guid.root",
            "cubism.editor-command.file.param-group.guid",
            "cubism.editor-command.file.param-group.id",
            "cubism.editor-command.file.param-group-id.id-string",
            "cubism.editor-command.file.param-group.name",
            "cubism.editor-command.file.param-group.label-color",
            "cubism.editor-command.file.param-group.visibility-color",
            PARAM_GROUP_PARENT_GROUP,
            PARAM_GROUP_HANDLER,
            PARAM_GROUP_HANDLER_REMOVE_GROUP,
            "cubism.editor-command.file.label-color.type",
            "cubism.editor-command.file.param.guid",
            "cubism.editor-command.file.param.get-id",
            "cubism.editor-command.file.param-id.id-string",
            "cubism.editor-command.file.param.get-name",
            "cubism.editor-command.file.param.parent-group",
            "cubism.editor-command.file.param.get-min",
            "cubism.editor-command.file.param.get-default",
            "cubism.editor-command.file.param.get-max",
            "cubism.editor-command.file.param.is-repeat",
            "cubism.editor-command.file.param.get-description",
            "cubism.editor-command.file.modeling-doc.edit-mode",
            "cubism.editor-command.file.modeling-doc.complete-pack",
            "cubism.editor-command.file.complete-pack.update-parameter",
            "cubism.editor-command.file.scene-edit-mode.is-editing",
            "cubism.editor-command.file.scene-edit-mode.begin-edit",
            "cubism.editor-command.file.scene-edit-mode.end-edit",
            "cubism.editor-command.file.group-undo.add-edit",
            "cubism.editor-command.file.group-undo.undo");

    private static final String CSV_FILTER_CREATE_V50 = "cubism.editor-command.file.csv.filter-create-v50";
    private static final String CSV_FILTER_CREATE_V53 = "cubism.editor-command.file.csv.filter-create-v53";

    /**
     * Returns whether all required core and replace-existing CSV aliases are present in the active
     * resolver.
     *
     * @param appInstanceAlias verified alias for the Cubism application singleton
     * @return {@code true} if all required CSV aliases are available
     */
    public boolean hasNativeCsvCoreAliases(final String appInstanceAlias) {
        final VerifiedMemberResolver resolver = resolverSupplier.get();
        if (resolver == null || !resolver.hasAlias(appInstanceAlias)) {
            return false;
        }
        for (final String alias : CORE_CSV_ALIASES) {
            if (!resolver.hasAlias(alias)) {
                return false;
            }
        }
        return resolver.hasAlias(CSV_FILTER_CREATE_V53) || resolver.hasAlias(CSV_FILTER_CREATE_V50);
    }

    /**
     * Collects all existing model object, parameter, and parameter-group IDs from the model's ID
     * table.
     *
     * @param modelSource host {@code CModelSource} instance
     * @return mutable set of currently registered model IDs
     */
    public Set<String> collectAllModelIds(final Object modelSource) {
        final GeneratedCsvParameterReplaceCallSites handles = callSites();
        final Set<String> ids = new HashSet<>();
        final Object handler = handles.modelHandler().invoke(modelSource);
        if (handler == null) return ids;
        final Object idTable = handles.modelHandlerIdTable().invoke(handler);
        if (idTable == null) return ids;
        final Object rawIds = handles.idTableAllIds().invoke(idTable);
        if (rawIds instanceof List<?> list) {
            for (final Object id : list) {
                if (id != null) {
                    ids.add(id.toString());
                }
            }
        }
        return ids;
    }

    /**
     * Extracts the string value of a host GUID object.
     *
     * @param guidObj host GUID object, or {@code null}
     * @return string representation of the GUID, or empty string when absent
     */
    public String extractGuidString(final Object guidObj) {
        if (guidObj == null) return "";
        final Object value = callSites().guidValue().invoke(guidObj);
        return value == null ? "" : value.toString();
    }

    /**
     * Extracts and parses a {@link UUID} from a host GUID object.
     *
     * @param guidObj host GUID object, or {@code null}
     * @return parsed {@link UUID}, or {@code null} if blank or malformed
     */
    public UUID extractGuidUuid(final Object guidObj) {
        final String text = extractGuidString(guidObj);
        if (text.isBlank()) return null;
        try {
            return UUID.fromString(text.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Returns whether {@code row} matches the native CSV header row.
     *
     * @param row first CSV row
     * @param header native header array
     * @return {@code true} if {@code row} is a header row
     */
    public static boolean isNativeHeaderRow(final String[] row, final String[] header) {
        if (row == null || row.length == 0 || header == null || header.length == 0) {
            return false;
        }
        return header[0].equalsIgnoreCase(row[0].trim())
                || ("GUID".equalsIgnoreCase(row[0].trim())
                        && row.length >= 2
                        && "Types".equalsIgnoreCase(row[1].trim()));
    }

    /**
     * Verifies that all planned object-ID CSV rows were applied to {@code modelSource}.
     *
     * @param modelSource host {@code CModelSource} instance
     * @param planned expected object updates
     * @return {@code true} if all planned rows match the current model state
     */
    public boolean allObjectCsvRowsApplied(final Object modelSource, final List<PlannedObjectRow> planned) {
        final GeneratedCsvParameterReplaceCallSites handles = callSites();
        final Object rawObjects = handles.modelAllObjects().invoke(modelSource);
        if (!(rawObjects instanceof List<?> allObjects)) return false;
        final Map<UUID, Object> byGuid = new HashMap<>();
        for (final Object obj : allObjects) {
            if (obj == null) continue;
            final UUID uuid = extractGuidUuid(handles.objectGetGuid().invoke(obj));
            if (uuid != null) {
                byGuid.put(uuid, obj);
            }
        }
        for (final PlannedObjectRow entry : planned) {
            final Object obj = byGuid.get(entry.guid());
            if (obj == null) return false;
            final String actualId = stringOrEmpty(handles.objectGetId().invoke(obj));
            final String actualName = stringOrEmpty(handles.objectGetName().invoke(obj));
            if (!entry.expectedId().equals(actualId) || !entry.expectedName().equals(actualName)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Formats a parameter or parameter-group GUID column value for CSV export.
     *
     * @param guidObj host GUID object
     * @param emptyGuid whether to emit an empty GUID template value
     * @return formatted GUID string (empty string when {@code emptyGuid} is {@code true})
     */
    public String formatParameterExportGuid(final Object guidObj, final boolean emptyGuid) {
        if (emptyGuid) {
            // Matches native 5.3.04+ U.a(U$c, CParameterGroupEntryGuid) semantics ("") without
            // instantiating the modal dialog U$c, and provides identical template output on 5.0.00-5.3.03.
            callSites().hasCsvFormatParamGuidV534();
            return "";
        }
        return extractGuidString(guidObj);
    }

    /**
     * Deletes all existing parameters and non-root parameter groups inside the active
     * {@code GroupUndo}, ordering group deletions deepest-child-first and preserving the root
     * group.
     *
     * @param modelSource host {@code CModelSource} instance
     * @param viewContext host {@code CEViewContext_ModelingView} instance
     * @param groupUndo active {@code GroupUndo} recording all edits
     * @param existingParams existing parameters to delete
     * @param existingNonRootGroups existing non-root parameter groups to delete
     * @param rootGroupGuid host root parameter-group GUID
     */
    public void deleteExistingParametersAndGroups(
            final Object modelSource,
            final Object viewContext,
            final Object groupUndo,
            final List<Object> existingParams,
            final List<Object> existingNonRootGroups,
            final Object rootGroupGuid) {
        if (existingParams.isEmpty() && existingNonRootGroups.isEmpty()) {
            return;
        }
        final GeneratedCsvParameterReplaceCallSites handles = callSites();
        final Object handler = handles.modelHandler().invoke(modelSource);
        final Object model = handles.modelingViewModel().invoke(viewContext);
        final Object parameterSet =
                model == null ? null : handles.modelParameterSet().invoke(model);
        if (handler == null || parameterSet == null) {
            throw new IllegalStateException(
                    "Model handler or parameter set is unavailable for replaceExisting import.");
        }
        for (final Object param : existingParams) {
            final Object guid = handles.paramGuid().invoke(param);
            if (guid == null) {
                throw new IllegalStateException("Existing parameter GUID is unavailable.");
            }
            final Object undoable = handles.modelHandlerRemoveParam().invoke(handler, guid, parameterSet, true);
            if (undoable != null) {
                handles.groupUndoAddEdit().invoke(groupUndo, undoable, true);
            }
        }
        final List<Object> orderedGroups = sortGroupsChildFirst(handles, existingNonRootGroups, rootGroupGuid);
        for (final Object group : orderedGroups) {
            final Object groupGuid = handles.paramGroupGuid().invoke(group);
            if (Objects.equals(groupGuid, rootGroupGuid)) {
                continue;
            }
            final Object parentGroup = handles.paramGroupParentGroup().invoke(group);
            if (parentGroup == null) {
                continue;
            }
            final Object parentHandler = handles.paramGroupHandler().invoke(parentGroup);
            if (parentHandler == null) {
                throw new IllegalStateException("Parent parameter group handler is unavailable.");
            }
            final Object undoable =
                    handles.paramGroupHandlerRemoveGroup().invoke(parentHandler, group, parameterSet, true, true);
            if (undoable != null) {
                handles.groupUndoAddEdit().invoke(groupUndo, undoable, true);
            }
        }
    }

    private List<Object> sortGroupsChildFirst(
            final GeneratedCsvParameterReplaceCallSites handles,
            final List<Object> groups,
            final Object rootGroupGuid) {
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
                final Object parent = handles.paramGroupParentGroup().invoke(cursor);
                if (parent == null || Objects.equals(handles.paramGroupGuid().invoke(parent), rootGroupGuid)) {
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

    /**
     * Verifies that all planned parameter and parameter-group CSV rows were applied to
     * {@code modelSource}, and when {@code replaceExisting} is {@code true} that no residual
     * parameters or non-root groups remain.
     *
     * @param paramSetCompanionObj host {@code CParameterSet$Companion} instance
     * @param modelSource host {@code CModelSource} instance
     * @param rootGroupGuid host root parameter-group GUID
     * @param groupRows expected parameter-group rows
     * @param paramRows expected parameter rows
     * @param replaceExisting whether full replacement semantics were requested
     * @return {@code true} if the post-import state matches expectations
     */
    public boolean allParameterCsvRowsApplied(
            final Object paramSetCompanionObj,
            final Object modelSource,
            final Object rootGroupGuid,
            final List<PlannedParamCsvRow> groupRows,
            final List<PlannedParamCsvRow> paramRows,
            final boolean replaceExisting) {
        final GeneratedCsvParameterReplaceCallSites handles = callSites();
        if (replaceExisting || !groupRows.isEmpty()) {
            final Object rawGroups = handles.paramSetGroups().invoke(paramSetCompanionObj, modelSource);
            if (!(rawGroups instanceof List<?> groups)) return false;
            final Map<String, String> nameByGroupId = new HashMap<>();
            int nonRootGroupCount = 0;
            for (final Object group : groups) {
                if (group == null) continue;
                final Object groupGuid = handles.paramGroupGuid().invoke(group);
                if (Objects.equals(groupGuid, rootGroupGuid)) {
                    continue;
                }
                nonRootGroupCount++;
                final Object idObj = handles.paramGroupId().invoke(group);
                final String id = idObj == null
                        ? ""
                        : stringOrEmpty(handles.paramGroupIdString().invoke(idObj));
                nameByGroupId.put(id, stringOrEmpty(handles.paramGroupName().invoke(group)));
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
            final Object rawParams = handles.paramSetParams().invoke(paramSetCompanionObj, modelSource);
            if (!(rawParams instanceof List<?> params)) return false;
            final Map<String, String> nameByParamId = new HashMap<>();
            int paramCount = 0;
            for (final Object param : params) {
                if (param == null) continue;
                paramCount++;
                final Object idObj = handles.paramGetId().invoke(param);
                final String id = idObj == null
                        ? ""
                        : stringOrEmpty(handles.paramIdString().invoke(idObj));
                nameByParamId.put(id, stringOrEmpty(handles.paramGetName().invoke(param)));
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

    /**
     * Planned object-ID CSV row for post-commit verification.
     *
     * @param handler native CSV type handler
     * @param parsedRow parsed native row object
     * @param guid target object GUID
     * @param expectedId expected post-import ID
     * @param expectedName expected post-import display name
     */
    public record PlannedObjectRow(
            Object handler, Object parsedRow, UUID guid, String expectedId, String expectedName) {}

    /**
     * Planned parameter or parameter-group CSV row for post-commit verification.
     *
     * @param parsedRow parsed native row object
     * @param expectedId expected post-import ID
     * @param expectedName expected post-import display name
     */
    public record PlannedParamCsvRow(Object parsedRow, String expectedId, String expectedName) {}
}
