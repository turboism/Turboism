package dev.turboism.plugin.parameter.service;

import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Bounded RFC-4180 parser and pre-import impact analyzer for Cubism's native 11-column parameter
 * and parameter-group CSV format ({@code GUID, Types, ID, Name, Group, Min, Default, Max, Repeat,
 * Description, Label color}).
 */
final class NativeParameterCsvPreflight {

    static final int MAX_PREVIEW_BYTES = 4 * 1024 * 1024;
    static final int MAX_ROWS = 10_000;
    private static final int MIN_COLUMNS = 4;
    private static final int MAX_COLUMNS = 11;
    private static final int PARAMETER_MIN_COLUMNS = 8;

    private NativeParameterCsvPreflight() {}

    static ParseResult parse(final byte[] bytes, final Charset charset) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(charset, "charset");
        if (bytes.length > MAX_PREVIEW_BYTES) {
            return new ParseResult(
                    List.of(),
                    List.of(),
                    List.of("CSV exceeds maximum preview size of " + MAX_PREVIEW_BYTES + " bytes"));
        }
        String text = new String(bytes, charset);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        return parseText(text);
    }

    static ParseResult parseText(final String csvText) {
        Objects.requireNonNull(csvText, "csvText");
        final List<String[]> rawRows = new ArrayList<>();
        final List<String> errors = new ArrayList<>();
        if (!parseRfc4180(csvText, rawRows, errors)) {
            return new ParseResult(List.of(), List.of(), List.copyOf(errors));
        }

        final List<ParsedParameterRow> parameters = new ArrayList<>();
        final List<ParsedGroupRow> groups = new ArrayList<>();
        final Set<String> seenParamIds = new HashSet<>();
        final Set<String> seenGroupIds = new HashSet<>();
        int rowIndex = 0;
        boolean headerConsumed = false;

        for (final String[] row : rawRows) {
            rowIndex++;
            if (isBlankRow(row)) {
                continue;
            }
            if (!headerConsumed && isNativeHeaderRow(row)) {
                headerConsumed = true;
                continue;
            }
            headerConsumed = true;
            if (row.length < MIN_COLUMNS || row.length > MAX_COLUMNS) {
                errors.add("row " + rowIndex + ": expected between " + MIN_COLUMNS + " and " + MAX_COLUMNS
                        + " columns, got " + row.length);
                continue;
            }
            final String guid = row[0].trim();
            final String type = row[1].trim().toUpperCase(Locale.ROOT);
            final String id = row[2].trim();
            final String name = row[3].trim();
            if (id.isEmpty()) {
                errors.add("row " + rowIndex + ": parameter or group ID must not be blank");
                continue;
            }
            if ("PARAMETER_GROUP".equals(type)) {
                final boolean duplicateId = !seenGroupIds.add(id);
                groups.add(new ParsedGroupRow(guid, id, name, duplicateId));
            } else if ("PARAMETER".equals(type)) {
                if (row.length < PARAMETER_MIN_COLUMNS) {
                    errors.add("row " + rowIndex + ": PARAMETER row requires Min, Default, and Max columns");
                    continue;
                }
                final Double min = parseFinite(row[5]);
                final Double def = parseFinite(row[6]);
                final Double max = parseFinite(row[7]);
                if (min == null || def == null || max == null) {
                    errors.add("row " + rowIndex + ": invalid numeric range for parameter " + id);
                    continue;
                }
                if (min > max) {
                    errors.add("row " + rowIndex + ": Min exceeds Max for parameter " + id);
                    continue;
                }
                final boolean duplicateId = !seenParamIds.add(id);
                final String groupId = row.length > 4 ? row[4].trim() : "";
                parameters.add(new ParsedParameterRow(guid, id, name, groupId, min, def, max, duplicateId));
            } else {
                errors.add("row " + rowIndex + ": unsupported CSV row type '" + row[1].trim() + "'");
            }
        }

        return new ParseResult(List.copyOf(parameters), List.copyOf(groups), List.copyOf(errors));
    }

    static ImportImpactSummary analyze(
            final CubismModel model, final ParseResult parsed, final boolean replaceExisting) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(parsed, "parsed");

        try (CubismModel.ReadScope ignored = openReadScope(model)) {
            final List<Parameter> existingParams = model.parameters().all();
            final int existingNonRootGroups = countNonRootParameterGroups(model);

            final Map<String, Parameter> existingByGuid = new HashMap<>();
            final Map<String, Parameter> existingById = new HashMap<>();
            int totalExistingBindings = 0;
            int totalExistingBoundParams = 0;

            for (final Parameter parameter : existingParams) {
                final String id = parameter.id().value();
                existingById.put(id, parameter);
                final String guid = safeGuid(parameter);
                if (!guid.isEmpty()) {
                    existingByGuid.put(guid.toLowerCase(Locale.ROOT), parameter);
                }
                if (replaceExisting) {
                    final int bindings = safeBindingCount(parameter);
                    if (bindings > 0) {
                        totalExistingBindings += bindings;
                        totalExistingBoundParams++;
                    }
                }
            }

            int duplicateCsvConflicts = 0;
            for (final ParsedParameterRow row : parsed.parameters()) {
                if (row.duplicateId()) {
                    duplicateCsvConflicts++;
                }
            }
            for (final ParsedGroupRow row : parsed.groups()) {
                if (row.duplicateId()) {
                    duplicateCsvConflicts++;
                }
            }

            if (replaceExisting) {
                return new ImportImpactSummary(
                        existingParams.size(),
                        existingNonRootGroups,
                        parsed.parameters().size(),
                        parsed.groups().size(),
                        parsed.parameters().size(),
                        0,
                        existingParams.size(),
                        existingNonRootGroups,
                        duplicateCsvConflicts,
                        totalExistingBindings,
                        totalExistingBoundParams);
            }

            int added = 0;
            int updated = 0;
            int conflicts = duplicateCsvConflicts;
            int affectedBindings = 0;
            int affectedBoundParams = 0;
            final Set<String> countedBoundParamIds = new HashSet<>();
            final Map<String, Integer> bindingCountByParamId = new HashMap<>();

            for (final ParsedParameterRow row : parsed.parameters()) {
                final Parameter matchedByGuid = row.guid().isEmpty()
                        ? null
                        : existingByGuid.get(row.guid().toLowerCase(Locale.ROOT));
                if (matchedByGuid != null) {
                    updated++;
                    final String matchedId = matchedByGuid.id().value();
                    if (!matchedId.equals(row.id()) && existingById.containsKey(row.id())) {
                        conflicts++;
                    }
                    final int bindings = bindingCountByParamId.computeIfAbsent(
                            matchedId, ignoredId -> safeBindingCount(matchedByGuid));
                    if (bindings > 0 && countedBoundParamIds.add(matchedId)) {
                        affectedBindings += bindings;
                        affectedBoundParams++;
                    }
                } else {
                    final Parameter conflictingById = existingById.get(row.id());
                    if (conflictingById != null) {
                        conflicts++;
                        final int bindings = bindingCountByParamId.computeIfAbsent(
                                row.id(), ignoredId -> safeBindingCount(conflictingById));
                        if (bindings > 0 && countedBoundParamIds.add(row.id())) {
                            affectedBindings += bindings;
                            affectedBoundParams++;
                        }
                    } else {
                        added++;
                    }
                }
            }

            return new ImportImpactSummary(
                    existingParams.size(),
                    existingNonRootGroups,
                    parsed.parameters().size(),
                    parsed.groups().size(),
                    added,
                    updated,
                    0,
                    0,
                    conflicts,
                    affectedBindings,
                    affectedBoundParams);
        }
    }

    private static CubismModel.ReadScope openReadScope(final CubismModel model) {
        try {
            final CubismModel.ReadScope scope = model.openReadScope();
            return scope != null ? scope : CubismModel.ReadScope.NOOP;
        } catch (UnsupportedOperationException | IllegalStateException unavailable) {
            return CubismModel.ReadScope.NOOP;
        }
    }

    static int countNonRootParameterGroups(final CubismModel model) {
        try {
            final ParameterGroups groups = model.parameterGroups();
            if (groups == null) {
                return 0;
            }
            final ParameterGroup root = groups.root();
            final ParameterGroupId rootId = root == null ? null : root.id();
            int count = 0;
            for (final ParameterGroup group : groups.all()) {
                if (group != null && !Objects.equals(group.id(), rootId)) {
                    count++;
                }
            }
            return count;
        } catch (UnsupportedOperationException | IllegalStateException unavailable) {
            return 0;
        }
    }

    private static String safeGuid(final Parameter parameter) {
        try {
            final String guid = parameter.guid();
            return guid == null ? "" : guid.trim();
        } catch (UnsupportedOperationException | IllegalStateException unavailable) {
            return "";
        }
    }

    private static int safeBindingCount(final Parameter parameter) {
        try {
            final List<ParameterBinding> bindings = parameter.getParameterBindings();
            return bindings == null ? 0 : bindings.size();
        } catch (UnsupportedOperationException | IllegalStateException unavailable) {
            return 0;
        }
    }

    private static boolean isNativeHeaderRow(final String[] row) {
        return row.length >= 2 && "GUID".equalsIgnoreCase(row[0].trim()) && "Types".equalsIgnoreCase(row[1].trim());
    }

    private static boolean isBlankRow(final String[] row) {
        for (final String cell : row) {
            if (cell != null && !cell.trim().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static Double parseFinite(final String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            final double parsed = Double.parseDouble(value.trim());
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static boolean parseRfc4180(final String text, final List<String[]> outRows, final List<String> errors) {
        final List<String> currentRow = new ArrayList<>();
        final StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        boolean fieldHasQuote = false;
        final int len = text.length();

        for (int i = 0; i < len; i++) {
            final char c = text.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < len && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(c);
                }
            } else {
                if (c == '"' && field.isEmpty() && !fieldHasQuote) {
                    inQuotes = true;
                    fieldHasQuote = true;
                } else if (c == ',') {
                    currentRow.add(field.toString());
                    field.setLength(0);
                    fieldHasQuote = false;
                } else if (c == '\r' || c == '\n') {
                    if (c == '\r' && i + 1 < len && text.charAt(i + 1) == '\n') {
                        i++;
                    }
                    currentRow.add(field.toString());
                    field.setLength(0);
                    fieldHasQuote = false;
                    if (outRows.size() >= MAX_ROWS) {
                        errors.add("CSV exceeds maximum row count of " + MAX_ROWS);
                        return false;
                    }
                    outRows.add(currentRow.toArray(String[]::new));
                    currentRow.clear();
                } else {
                    field.append(c);
                }
            }
        }

        if (inQuotes) {
            errors.add("CSV contains an unclosed quoted field");
            return false;
        }
        if (!field.isEmpty() || !currentRow.isEmpty()) {
            currentRow.add(field.toString());
            if (outRows.size() >= MAX_ROWS) {
                errors.add("CSV exceeds maximum row count of " + MAX_ROWS);
                return false;
            }
            outRows.add(currentRow.toArray(String[]::new));
        }
        return true;
    }

    record ParsedParameterRow(
            String guid,
            String id,
            String name,
            String groupId,
            double min,
            double defaultValue,
            double max,
            boolean duplicateId) {}

    record ParsedGroupRow(String guid, String id, String name, boolean duplicateId) {}

    record ParseResult(List<ParsedParameterRow> parameters, List<ParsedGroupRow> groups, List<String> errors) {
        boolean isEmpty() {
            return parameters.isEmpty() && groups.isEmpty();
        }
    }

    record ImportImpactSummary(
            int existingParameterCount,
            int existingNonRootGroupCount,
            int incomingParameterCount,
            int incomingGroupCount,
            int addedParameterCount,
            int updatedParameterCount,
            int removedParameterCount,
            int removedNonRootGroupCount,
            int conflictCount,
            int affectedBindingCount,
            int affectedBoundParameterCount) {}
}
