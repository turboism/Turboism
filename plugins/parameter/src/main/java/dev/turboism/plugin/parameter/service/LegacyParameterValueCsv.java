package dev.turboism.plugin.parameter.service;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Legacy 2-column {@code id,value} parameter CSV parsing and authoring transaction application.
 */
final class LegacyParameterValueCsv {

    private LegacyParameterValueCsv() {}

    static void applyCsv(
            final String csvText,
            final CubismFacade cubism,
            final UiHostCapabilityService uiHost,
            final PluginLogger logger) {
        final ParameterCsvService.ParseResult parsed = parseCsvStrict(csvText);
        if (!parsed.errors().isEmpty()) {
            uiHost.notifyStatus(new StatusNotification(
                    ParameterCsvService.IMPORT_FAILED,
                    "WARNING",
                    "Parameter CSV import failed: " + parsed.errors().get(0)));
            return;
        }
        if (parsed.rows().isEmpty()) {
            uiHost.notifyStatus(new StatusNotification(
                    ParameterCsvService.IMPORT_UNAVAILABLE, "WARNING", "Parameter CSV content is unavailable."));
            return;
        }

        final CubismModel model;
        try {
            model = cubism.model().active();
        } catch (IllegalStateException | UnsupportedOperationException unavailable) {
            uiHost.notifyStatus(new StatusNotification(
                    ParameterCsvService.IMPORT_UNAVAILABLE,
                    "WARNING",
                    "Active model is unavailable for parameter CSV import."));
            return;
        }

        final List<ResolvedWrite> writes = new ArrayList<>();
        try {
            for (final ParameterCsvService.CsvRow row : parsed.rows()) {
                final Parameter parameter = model.parameters().find(new ParameterId(row.id()));
                if (row.value() < parameter.getMinimumValue() || row.value() > parameter.getMaximumValue()) {
                    throw new IllegalArgumentException("parameter " + row.id() + " is outside ["
                            + parameter.getMinimumValue() + "," + parameter.getMaximumValue() + "]");
                }
                writes.add(new ResolvedWrite(parameter, row.value()));
            }
        } catch (RuntimeException validationFailure) {
            uiHost.notifyStatus(new StatusNotification(
                    ParameterCsvService.IMPORT_FAILED,
                    "WARNING",
                    "Parameter CSV import failed: " + ParameterCsvService.safeMessage(validationFailure)));
            return;
        }

        try {
            // One ambient transaction coalesces the per-write native palette
            // refresh into a single structure rebuild and makes the import
            // atomic (all rows or rolled back).
            final AuthoringTransactionResult<Void> transactionResult = cubism.authoringTransactions()
                    .execute(AuthoringTransactionOptions.of("Parameter CSV import"), () -> {
                        writeAll(writes);
                        return null;
                    });
            if (transactionResult.outcome() == AuthoringTransactionOutcome.UNAVAILABLE
                    || transactionResult.outcome() == AuthoringTransactionOutcome.REJECTED_SCOPE) {
                writeAll(writes);
            } else if (!transactionResult.successful()) {
                logger.warn("Parameter CSV import transaction did not commit: " + transactionResult.outcome());
                uiHost.notifyStatus(new StatusNotification(
                        ParameterCsvService.IMPORT_FAILED,
                        "WARNING",
                        "Parameter CSV import failed. The transaction did not commit."));
                return;
            }
            uiHost.notifyStatus(new StatusNotification(
                    ParameterCsvService.IMPORT_COMPLETED,
                    "INFO",
                    "Imported " + parsed.rows().size() + " parameter value(s) from CSV."));
        } catch (RuntimeException failure) {
            logger.warn(
                    "Parameter CSV import failed safely: " + failure.getClass().getSimpleName());
            uiHost.notifyStatus(new StatusNotification(
                    ParameterCsvService.IMPORT_FAILED,
                    "WARNING",
                    "Parameter CSV import failed. Some values may require Undo in Cubism."));
        }
    }

    static String toModelCsv(final List<Parameter> parameters) {
        final StringBuilder builder = new StringBuilder("id,value\n");
        for (final Parameter parameter : parameters) {
            final String id = parameter.id().value();
            final float value = parameter.getValue();
            appendCsvRow(builder, id, value);
        }
        return builder.toString();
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

    private static void writeAll(final List<ResolvedWrite> writes) {
        for (final ResolvedWrite write : writes) {
            write.parameter().setValue(write.value());
        }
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

    private record ResolvedWrite(Parameter parameter, float value) {}
}
