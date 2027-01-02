package dev.turboism.plugin.parameter.service;

import dev.turboism.sdk.cubism.model.Parameter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Package-private codec for legacy 2-column {@code id,value} parameter CSV formatting and strict
 * parsing.
 */
final class ParameterValueCsvCodec {
    private ParameterValueCsvCodec() {}

    static String toModelCsv(final List<Parameter> parameters) {
        final StringBuilder builder = new StringBuilder("id,value\n");
        for (final Parameter parameter : parameters) {
            final String id = parameter.id().value();
            final float value = parameter.getValue();
            appendCsvRow(builder, id, value);
        }
        return builder.toString();
    }

    private static void appendCsvRow(final StringBuilder builder, final String id, final double value) {
        if (id.contains(",") || id.contains("\"") || id.contains("\n")) {
            throw new IllegalArgumentException("parameter id must not contain comma, quote, or newline: " + id);
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("parameter value must be finite: " + id);
        }
        builder.append(id).append(',').append(value).append('\n');
    }

    static ParameterCsvService.ParseResult parseCsvStrict(final String csvText) {
        Objects.requireNonNull(csvText, "csvText");
        final List<ParameterCsvService.CsvRow> rows = new ArrayList<>();
        final List<String> errors = new ArrayList<>();
        if (csvText.length() > ParameterCsvService.MAX_CSV_CHARACTERS) {
            return new ParameterCsvService.ParseResult(
                    List.of(),
                    List.of("CSV exceeds maximum size of " + ParameterCsvService.MAX_CSV_CHARACTERS + " characters"));
        }

        final Map<String, Integer> firstLineById = new LinkedHashMap<>();
        int lineNo = 0;
        final Iterator<String> lines = csvText.lines().iterator();
        while (lines.hasNext()) {
            lineNo++;
            final String line = lines.next().trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            final int comma = line.indexOf(',');
            if (comma <= 0 || comma == line.length() - 1 || comma != line.lastIndexOf(',')) {
                errors.add("line " + lineNo + ": expected exactly id,value");
                continue;
            }
            final String id = line.substring(0, comma).trim();
            final String valueText = line.substring(comma + 1).trim();
            if (id.contains("\"") || id.isEmpty()) {
                errors.add("line " + lineNo + ": invalid parameter id");
                continue;
            }
            if ("id".equalsIgnoreCase(id) && "value".equalsIgnoreCase(valueText)) {
                continue;
            }
            if (firstLineById.containsKey(id)) {
                errors.add("line " + lineNo + ": duplicate parameter id from line " + firstLineById.get(id));
                continue;
            }
            if (rows.size() >= ParameterCsvService.MAX_CSV_ROWS) {
                errors.add("CSV exceeds maximum row count of " + ParameterCsvService.MAX_CSV_ROWS);
                break;
            }
            try {
                final float value = Float.parseFloat(valueText);
                if (!Float.isFinite(value)) {
                    errors.add("line " + lineNo + ": numeric value must be finite");
                    continue;
                }
                rows.add(new ParameterCsvService.CsvRow(id, value));
                firstLineById.put(id, lineNo);
            } catch (NumberFormatException ex) {
                errors.add("line " + lineNo + ": invalid numeric value");
            }
        }
        return new ParameterCsvService.ParseResult(List.copyOf(rows), List.copyOf(errors));
    }
}
