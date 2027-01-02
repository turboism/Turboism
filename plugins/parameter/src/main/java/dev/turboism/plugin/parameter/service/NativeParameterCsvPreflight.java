package dev.turboism.plugin.parameter.service;

import dev.turboism.sdk.cubism.command.EditorCsvEncoding;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Bounded RFC-4180 parser and pre-import impact analyzer for Cubism's native 11-column parameter
 * and parameter-group CSV format ({@code GUID, Types, ID, Name, Group, Min, Default, Max, Repeat,
 * Description, Label color}).
 */
final class NativeParameterCsvPreflight {

    static final int MAX_PREVIEW_BYTES = 4 * 1024 * 1024;
    static final int MAX_ROWS = 10_000;
    static final int MAX_CONFLICT_ID_SAMPLES = 5;
    static final int MIN_COLUMNS = 4;
    static final int MAX_COLUMNS = 11;
    private static final int PARAMETER_MIN_COLUMNS = 8;

    private NativeParameterCsvPreflight() {}

    static ParseResult parse(final byte[] bytes, final Charset charset) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(charset, "charset");
        return parseInternal(bytes, charset, resolveEncoding(charset), List.of());
    }

    static ParseResult parse(
            final byte[] bytes, final EditorCsvEncoding encoding, final List<EditorCsvEncoding> supportedEncodings) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(encoding, "encoding");
        Objects.requireNonNull(supportedEncodings, "supportedEncodings");
        return parseInternal(bytes, encoding.charset(), encoding, supportedEncodings);
    }

    private static ParseResult parseInternal(
            final byte[] bytes,
            final Charset charset,
            final EditorCsvEncoding attemptedEncoding,
            final List<EditorCsvEncoding> supportedEncodings) {
        if (bytes.length > MAX_PREVIEW_BYTES) {
            return new ParseResult(
                    List.of(), List.of(), List.of(PreflightIssue.previewSizeExceeded(MAX_PREVIEW_BYTES)));
        }
        final String text;
        try {
            text = decodeStrict(bytes, charset);
        } catch (CharacterCodingException decodeFailure) {
            final Optional<EditorCsvEncoding> suggested =
                    probeAlternativeEncoding(bytes, attemptedEncoding, supportedEncodings);
            return new ParseResult(
                    List.of(),
                    List.of(),
                    List.of(PreflightIssue.encodingDecodeFailed(charset.name(), attemptedEncoding, suggested)));
        }
        return parseText(text);
    }

    private static String decodeStrict(final byte[] bytes, final Charset charset) throws CharacterCodingException {
        final CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        final CharBuffer decoded = decoder.decode(ByteBuffer.wrap(bytes));
        String text = decoded.toString();
        if (StandardCharsets.UTF_8.equals(charset) && !text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        return text;
    }

    private static Optional<EditorCsvEncoding> probeAlternativeEncoding(
            final byte[] bytes,
            final EditorCsvEncoding attemptedEncoding,
            final List<EditorCsvEncoding> supportedEncodings) {
        for (final EditorCsvEncoding candidate : supportedEncodings) {
            if (candidate == null || candidate == attemptedEncoding) {
                continue;
            }
            try {
                decodeStrict(bytes, candidate.charset());
                return Optional.of(candidate);
            } catch (CharacterCodingException ignored) {
                // Continue probing remaining supported encodings.
            }
        }
        return Optional.empty();
    }

    private static EditorCsvEncoding resolveEncoding(final Charset charset) {
        for (final EditorCsvEncoding candidate : EditorCsvEncoding.values()) {
            if (candidate.charset().equals(charset)) {
                return candidate;
            }
        }
        return null;
    }

    static ParseResult parseText(final String csvText) {
        Objects.requireNonNull(csvText, "csvText");
        final List<String[]> rawRows = new ArrayList<>();
        final List<PreflightIssue> issues = new ArrayList<>();
        if (!parseRfc4180(csvText, rawRows, issues)) {
            return new ParseResult(List.of(), List.of(), List.copyOf(issues));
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
                issues.add(PreflightIssue.invalidColumnCount(rowIndex, row.length, MIN_COLUMNS, MAX_COLUMNS));
                continue;
            }
            final String guid = row[0].trim();
            final String rawType = row[1].trim();
            final String type = rawType.toUpperCase(Locale.ROOT);
            final String id = row[2].trim();
            final String name = row[3].trim();
            if (id.isEmpty()) {
                issues.add(PreflightIssue.blankId(rowIndex));
                continue;
            }
            if ("PARAMETER_GROUP".equals(type)) {
                final boolean duplicateId = !seenGroupIds.add(id);
                groups.add(new ParsedGroupRow(guid, id, name, duplicateId));
            } else if ("PARAMETER".equals(type)) {
                if (row.length < PARAMETER_MIN_COLUMNS) {
                    issues.add(PreflightIssue.missingParameterRangeColumns(rowIndex));
                    continue;
                }
                final Double min = parseFinite(row[5]);
                final Double def = parseFinite(row[6]);
                final Double max = parseFinite(row[7]);
                if (min == null || def == null || max == null) {
                    issues.add(PreflightIssue.invalidNumericRange(rowIndex, id));
                    continue;
                }
                if (min > max) {
                    issues.add(PreflightIssue.minExceedsMax(rowIndex, id));
                    continue;
                }
                final boolean duplicateId = !seenParamIds.add(id);
                final String groupId = row.length > 4 ? row[4].trim() : "";
                parameters.add(new ParsedParameterRow(guid, id, name, groupId, min, def, max, duplicateId));
            } else {
                issues.add(PreflightIssue.unsupportedRowType(rowIndex, rawType));
            }
        }

        return new ParseResult(List.copyOf(parameters), List.copyOf(groups), List.copyOf(issues));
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
            final Set<String> duplicateCsvIds = new LinkedHashSet<>();
            for (final ParsedParameterRow row : parsed.parameters()) {
                if (row.duplicateId()) {
                    duplicateCsvConflicts++;
                    duplicateCsvIds.add(row.id());
                }
            }
            for (final ParsedGroupRow row : parsed.groups()) {
                if (row.duplicateId()) {
                    duplicateCsvConflicts++;
                    duplicateCsvIds.add(row.id());
                }
            }
            final List<String> duplicateSamples = boundedSamples(duplicateCsvIds);
            final int duplicateOverflow = Math.max(0, duplicateCsvIds.size() - duplicateSamples.size());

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
                        duplicateSamples,
                        duplicateOverflow,
                        0,
                        List.of(),
                        0,
                        totalExistingBindings,
                        totalExistingBoundParams);
            }

            int added = 0;
            int updated = 0;
            int modelIdConflicts = 0;
            final Set<String> modelConflictIds = new LinkedHashSet<>();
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
                        modelIdConflicts++;
                        modelConflictIds.add(row.id());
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
                        modelIdConflicts++;
                        modelConflictIds.add(row.id());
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

            final List<String> modelConflictSamples = boundedSamples(modelConflictIds);
            final int modelConflictOverflow = Math.max(0, modelConflictIds.size() - modelConflictSamples.size());

            return new ImportImpactSummary(
                    existingParams.size(),
                    existingNonRootGroups,
                    parsed.parameters().size(),
                    parsed.groups().size(),
                    added,
                    updated,
                    0,
                    0,
                    duplicateCsvConflicts,
                    duplicateSamples,
                    duplicateOverflow,
                    modelIdConflicts,
                    modelConflictSamples,
                    modelConflictOverflow,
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

    private static List<String> boundedSamples(final Set<String> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        final List<String> result = new ArrayList<>(Math.min(ids.size(), MAX_CONFLICT_ID_SAMPLES));
        for (final String id : ids) {
            if (result.size() >= MAX_CONFLICT_ID_SAMPLES) {
                break;
            }
            result.add(id);
        }
        return List.copyOf(result);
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

    private static boolean parseRfc4180(
            final String text, final List<String[]> outRows, final List<PreflightIssue> issues) {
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
                        issues.add(PreflightIssue.maxRowsExceeded(MAX_ROWS));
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
            issues.add(PreflightIssue.unclosedQuotedField());
            return false;
        }
        if (!field.isEmpty() || !currentRow.isEmpty()) {
            currentRow.add(field.toString());
            if (outRows.size() >= MAX_ROWS) {
                issues.add(PreflightIssue.maxRowsExceeded(MAX_ROWS));
                return false;
            }
            outRows.add(currentRow.toArray(String[]::new));
        }
        return true;
    }

    enum PreflightErrorCode {
        PREVIEW_SIZE_EXCEEDED,
        ENCODING_DECODE_FAILED,
        MAX_ROWS_EXCEEDED,
        UNCLOSED_QUOTED_FIELD,
        INVALID_COLUMN_COUNT,
        BLANK_ID,
        MISSING_PARAMETER_RANGE_COLUMNS,
        INVALID_NUMERIC_RANGE,
        MIN_EXCEEDS_MAX,
        UNSUPPORTED_ROW_TYPE
    }

    record PreflightIssue(
            PreflightErrorCode code,
            int rowIndex,
            String parameterId,
            String detail,
            int actualCount,
            int minLimit,
            int maxLimit,
            EditorCsvEncoding attemptedEncoding,
            Optional<EditorCsvEncoding> suggestedEncoding) {

        PreflightIssue {
            code = Objects.requireNonNull(code, "code");
            parameterId = parameterId == null ? "" : parameterId;
            detail = detail == null ? "" : detail;
            suggestedEncoding = suggestedEncoding == null ? Optional.empty() : suggestedEncoding;
        }

        static PreflightIssue previewSizeExceeded(final int maxBytes) {
            return new PreflightIssue(
                    PreflightErrorCode.PREVIEW_SIZE_EXCEEDED, 0, "", "", 0, 0, maxBytes, null, Optional.empty());
        }

        static PreflightIssue encodingDecodeFailed(
                final String charsetName,
                final EditorCsvEncoding attemptedEncoding,
                final Optional<EditorCsvEncoding> suggestedEncoding) {
            return new PreflightIssue(
                    PreflightErrorCode.ENCODING_DECODE_FAILED,
                    0,
                    "",
                    charsetName == null ? "" : charsetName,
                    0,
                    0,
                    0,
                    attemptedEncoding,
                    suggestedEncoding);
        }

        static PreflightIssue maxRowsExceeded(final int maxRows) {
            return new PreflightIssue(
                    PreflightErrorCode.MAX_ROWS_EXCEEDED, 0, "", "", 0, 0, maxRows, null, Optional.empty());
        }

        static PreflightIssue unclosedQuotedField() {
            return new PreflightIssue(
                    PreflightErrorCode.UNCLOSED_QUOTED_FIELD, 0, "", "", 0, 0, 0, null, Optional.empty());
        }

        static PreflightIssue invalidColumnCount(
                final int rowIndex, final int actualColumns, final int minColumns, final int maxColumns) {
            return new PreflightIssue(
                    PreflightErrorCode.INVALID_COLUMN_COUNT,
                    rowIndex,
                    "",
                    "",
                    actualColumns,
                    minColumns,
                    maxColumns,
                    null,
                    Optional.empty());
        }

        static PreflightIssue blankId(final int rowIndex) {
            return new PreflightIssue(PreflightErrorCode.BLANK_ID, rowIndex, "", "", 0, 0, 0, null, Optional.empty());
        }

        static PreflightIssue missingParameterRangeColumns(final int rowIndex) {
            return new PreflightIssue(
                    PreflightErrorCode.MISSING_PARAMETER_RANGE_COLUMNS,
                    rowIndex,
                    "",
                    "",
                    0,
                    0,
                    0,
                    null,
                    Optional.empty());
        }

        static PreflightIssue invalidNumericRange(final int rowIndex, final String parameterId) {
            return new PreflightIssue(
                    PreflightErrorCode.INVALID_NUMERIC_RANGE,
                    rowIndex,
                    parameterId,
                    "",
                    0,
                    0,
                    0,
                    null,
                    Optional.empty());
        }

        static PreflightIssue minExceedsMax(final int rowIndex, final String parameterId) {
            return new PreflightIssue(
                    PreflightErrorCode.MIN_EXCEEDS_MAX, rowIndex, parameterId, "", 0, 0, 0, null, Optional.empty());
        }

        static PreflightIssue unsupportedRowType(final int rowIndex, final String rowType) {
            return new PreflightIssue(
                    PreflightErrorCode.UNSUPPORTED_ROW_TYPE, rowIndex, "", rowType, 0, 0, 0, null, Optional.empty());
        }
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

    record ParseResult(List<ParsedParameterRow> parameters, List<ParsedGroupRow> groups, List<PreflightIssue> issues) {
        boolean isEmpty() {
            return parameters.isEmpty() && groups.isEmpty();
        }

        boolean hasIssues() {
            return !issues.isEmpty();
        }

        Optional<PreflightIssue> encodingMismatchIssue() {
            for (final PreflightIssue issue : issues) {
                if (issue.code() == PreflightErrorCode.ENCODING_DECODE_FAILED) {
                    return Optional.of(issue);
                }
            }
            return Optional.empty();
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
            int duplicateCsvRowConflictCount,
            List<String> duplicateCsvRowConflictIds,
            int duplicateCsvRowConflictOverflowCount,
            int modelIdConflictCount,
            List<String> modelIdConflictIds,
            int modelIdConflictOverflowCount,
            int affectedBindingCount,
            int affectedBoundParameterCount) {

        ImportImpactSummary {
            duplicateCsvRowConflictIds =
                    List.copyOf(Objects.requireNonNull(duplicateCsvRowConflictIds, "duplicateCsvRowConflictIds"));
            modelIdConflictIds = List.copyOf(Objects.requireNonNull(modelIdConflictIds, "modelIdConflictIds"));
        }

        int conflictCount() {
            return duplicateCsvRowConflictCount + modelIdConflictCount;
        }
    }
}
