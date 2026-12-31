package dev.turboism.adapter.cubism.command;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Package-private CSV verification and filter helpers for {@link VerifiedSnapshotCommandExecutor}. */
final class SnapshotCsvSupport {

    record PlannedObjectRow(Object handler, Object parsedRow, UUID guid, String expectedId, String expectedName) {}

    record PlannedParamCsvRow(Object parsedRow, String expectedId, String expectedName) {}

    private SnapshotCsvSupport() {}

    static Set<String> collectAllModelIds(final GeneratedCsvEngineCallSites handles, final Object modelSource) {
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

    static String extractGuidString(final GeneratedCsvEngineCallSites handles, final Object guidObj) {
        if (guidObj == null) return "";
        final Object value = handles.guidValue().invoke(guidObj);
        return value == null ? "" : value.toString();
    }

    static UUID extractGuidUuid(final GeneratedCsvEngineCallSites handles, final Object guidObj) {
        final String text = extractGuidString(handles, guidObj);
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

    static boolean allObjectCsvRowsApplied(
            final GeneratedCsvEngineCallSites handles, final Object modelSource, final List<PlannedObjectRow> planned) {
        final Object rawObjects = handles.modelAllObjects().invoke(modelSource);
        if (!(rawObjects instanceof List<?> allObjects)) return false;
        final Map<UUID, Object> byGuid = new HashMap<>();
        for (final Object obj : allObjects) {
            if (obj == null) continue;
            final UUID uuid = extractGuidUuid(handles, handles.objectGetGuid().invoke(obj));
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

    static boolean allParameterCsvRowsApplied(
            final GeneratedCsvEngineCallSites handles,
            final Object paramSetCompanion,
            final Object modelSource,
            final List<PlannedParamCsvRow> groupRows,
            final List<PlannedParamCsvRow> paramRows) {
        if (!groupRows.isEmpty()) {
            final Object rawGroups = handles.paramSetGroups().invoke(paramSetCompanion, modelSource);
            if (!(rawGroups instanceof List<?> groups)) return false;
            final Map<String, String> nameByGroupId = new HashMap<>();
            for (final Object group : groups) {
                if (group == null) continue;
                final Object idObj = handles.paramGroupId().invoke(group);
                final String id = idObj == null
                        ? ""
                        : stringOrEmpty(handles.paramGroupIdString().invoke(idObj));
                nameByGroupId.put(id, stringOrEmpty(handles.paramGroupName().invoke(group)));
            }
            for (final PlannedParamCsvRow expected : groupRows) {
                if (!expected.expectedName().equals(nameByGroupId.get(expected.expectedId()))) {
                    return false;
                }
            }
        }
        if (!paramRows.isEmpty()) {
            final Object rawParams = handles.paramSetParams().invoke(paramSetCompanion, modelSource);
            if (!(rawParams instanceof List<?> params)) return false;
            final Map<String, String> nameByParamId = new HashMap<>();
            for (final Object param : params) {
                if (param == null) continue;
                final Object idObj = handles.paramGetId().invoke(param);
                final String id = idObj == null
                        ? ""
                        : stringOrEmpty(handles.paramIdString().invoke(idObj));
                nameByParamId.put(id, stringOrEmpty(handles.paramGetName().invoke(param)));
            }
            for (final PlannedParamCsvRow expected : paramRows) {
                if (!expected.expectedName().equals(nameByParamId.get(expected.expectedId()))) {
                    return false;
                }
            }
        }
        return true;
    }

    static Object createCsvFilter(
            final GeneratedCsvEngineCallSites handles,
            final boolean includeParts,
            final boolean includeArtMeshes,
            final boolean includeArtPaths,
            final boolean includeWarpDeformers,
            final boolean includeRotationDeformers,
            final boolean includeGlues,
            final boolean includeAliases) {
        if (handles.hasCsvFilterCreateV53()) {
            return handles.csvFilterCreateV53()
                    .construct(
                            includeParts,
                            includeArtMeshes,
                            includeArtPaths,
                            includeWarpDeformers,
                            includeRotationDeformers,
                            includeGlues,
                            includeAliases);
        }
        if (handles.hasCsvFilterCreateV50()) {
            return handles.csvFilterCreateV50()
                    .construct(
                            includeParts,
                            includeArtMeshes,
                            includeArtPaths,
                            includeWarpDeformers,
                            includeRotationDeformers,
                            includeGlues);
        }
        throw new IllegalStateException("Neither 5.0-5.2 nor 5.3+ CSV filter constructor is bound");
    }

    static String stringOrEmpty(final Object value) {
        return value == null ? "" : value.toString();
    }
}
