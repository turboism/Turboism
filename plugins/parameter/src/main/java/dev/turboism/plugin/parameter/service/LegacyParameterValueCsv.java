package dev.turboism.plugin.parameter.service;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.FileChooserRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Legacy 2-column {@code id,value} parameter CSV authoring transaction application.
 */
final class LegacyParameterValueCsv {

    private LegacyParameterValueCsv() {}

    static String exportValueCsv(final CubismFacade cubism, final UiHostCapabilityService uiHost) {
        final List<Parameter> parameters;
        try {
            parameters = cubism.model().active().parameters().all();
        } catch (IllegalStateException | UnsupportedOperationException unavailable) {
            uiHost.notifyStatus(new StatusNotification(
                    ParameterCsvService.EXPORT_UNAVAILABLE, "WARNING", "No parameters are available for CSV export."));
            return "";
        }
        if (parameters.isEmpty()) {
            uiHost.notifyStatus(new StatusNotification(
                    ParameterCsvService.EXPORT_UNAVAILABLE, "WARNING", "No parameters are available for CSV export."));
            return "";
        }
        final String csv = ParameterValueCsvCodec.toModelCsv(parameters);
        uiHost.notifyStatus(new StatusNotification(
                ParameterCsvService.EXPORT_COMPLETED,
                "INFO",
                "Exported " + parameters.size() + " parameter(s) to CSV."));
        return csv;
    }

    static void importValueCsv(
            final CubismFacade cubism,
            final UiHostCapabilityService uiHost,
            final ParameterCsvService.CsvContentProvider csvContentProvider,
            final PluginLogger logger) {
        final Optional<String> chosen = uiHost.requestFile(
                new FileChooserRequest("parameter.csv.import.file", "Import parameter CSV", List.of("csv")));
        if (chosen.isEmpty()) {
            uiHost.notifyStatus(new StatusNotification(
                    ParameterCsvService.IMPORT_CANCELLED, "WARNING", "Parameter CSV import was cancelled."));
            return;
        }
        final Optional<String> content = csvContentProvider.read(chosen.orElseThrow());
        if (content.isEmpty() || content.orElseThrow().isBlank()) {
            uiHost.notifyStatus(new StatusNotification(
                    ParameterCsvService.IMPORT_UNAVAILABLE, "WARNING", "Parameter CSV content is unavailable."));
            return;
        }
        applyCsv(content.orElseThrow(), cubism, uiHost, logger);
    }

    static void applyCsv(
            final String csvText,
            final CubismFacade cubism,
            final UiHostCapabilityService uiHost,
            final PluginLogger logger) {
        final ParameterCsvService.ParseResult parsed = ParameterValueCsvCodec.parseCsvStrict(csvText);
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

    private static void writeAll(final List<ResolvedWrite> writes) {
        for (final ResolvedWrite write : writes) {
            write.parameter().setValue(write.value());
        }
    }

    private record ResolvedWrite(Parameter parameter, float value) {}
}
