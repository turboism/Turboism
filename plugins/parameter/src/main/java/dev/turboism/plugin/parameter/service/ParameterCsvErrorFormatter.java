package dev.turboism.plugin.parameter.service;

import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCsvEncoding;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.ChoiceDialogAction;
import dev.turboism.sdk.ui.ChoiceDialogDetailRow;
import dev.turboism.sdk.ui.ChoiceDialogOption;
import dev.turboism.sdk.ui.ChoiceDialogRequest;
import dev.turboism.sdk.ui.UserFileErrorCode;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.StringJoiner;

/**
 * Localized error message and structured confirmation dialog builder for the native 11-column
 * parameter CSV export and import workflows.
 */
final class ParameterCsvErrorFormatter {

    private static final int MAX_ACTION_LABEL_LENGTH = 64;
    private static final int MAX_LABEL_LENGTH = 128;
    private static final int MAX_TITLE_LENGTH = 256;
    private static final int MAX_TEXT_VALUE_LENGTH = 4_096;
    private static final int MAX_SAMPLE_ID_LENGTH = 128;

    private final PluginLocalization localization;

    ParameterCsvErrorFormatter(final PluginLocalization localization) {
        this.localization = Objects.requireNonNull(localization, "localization");
    }

    String formatUserFileError(final UserFileErrorCode code) {
        if (code == null) {
            return localization.text("parameter.csv.error.unreadable-file");
        }
        return switch (code) {
            case PERMISSION_DENIED -> localization.text("parameter.csv.error.file.permission-denied");
            case INVALID_GRANT -> localization.text("parameter.csv.error.file.invalid-grant");
            case MODE_MISMATCH -> localization.text("parameter.csv.error.file.mode-mismatch");
            case GRANT_EXPIRED -> localization.text("parameter.csv.error.file.grant-expired");
            case GRANT_REVOKED -> localization.text("parameter.csv.error.file.grant-revoked");
            case FOREIGN_GRANT -> localization.text("parameter.csv.error.file.foreign-grant");
            case SIZE_LIMIT_EXCEEDED -> localization.text("parameter.csv.error.file.size-limit-exceeded");
            case ATOMIC_REPLACE_UNAVAILABLE -> localization.text("parameter.csv.error.file.atomic-replace-unavailable");
            case CANCELED -> localization.text("parameter.csv.error.file.canceled");
            case RUNTIME_UNAVAILABLE -> localization.text("parameter.csv.error.file.runtime-unavailable");
            case IO_FAILURE -> localization.text("parameter.csv.error.file.io-failure");
        };
    }

    String formatUserFileRequestStatus(final UserFileRequestStatus status) {
        if (status == null) {
            return localization.text("parameter.csv.error.request.unavailable");
        }
        return switch (status) {
            case GRANTED -> localization.text("parameter.csv.error.request.granted-empty");
            case CANCELED -> localization.text("parameter.csv.error.request.canceled");
            case DENIED -> localization.text("parameter.csv.error.request.denied");
            case UNAVAILABLE -> localization.text("parameter.csv.error.request.unavailable");
        };
    }

    String formatCommandStatus(final EditorCommandResult.Status status) {
        if (status == null) {
            return localization.text("parameter.csv.error.command.failed");
        }
        return switch (status) {
            case EXECUTED -> localization.text("parameter.csv.error.command.executed");
            case UNAVAILABLE -> localization.text("parameter.csv.error.command.unavailable");
            case INVALID_STATE -> localization.text("parameter.csv.error.command.invalid-state");
            case UNSUPPORTED_VERSION -> localization.text("parameter.csv.error.command.unsupported-version");
            case PERMISSION_DENIED -> localization.text("parameter.csv.error.command.permission-denied");
            case REJECTED -> localization.text("parameter.csv.error.command.rejected");
            case FAILED -> localization.text("parameter.csv.error.command.failed");
        };
    }

    String formatUnreadableFile() {
        return localization.text("parameter.csv.error.unreadable-file");
    }

    String formatEmptyFile() {
        return localization.text("parameter.csv.error.empty-file");
    }

    String formatNoParameterRows() {
        return localization.text("parameter.csv.error.no-parameter-rows");
    }

    String formatUnexpectedError() {
        return localization.text("parameter.csv.error.unexpected");
    }

    String formatPreflightIssue(final NativeParameterCsvPreflight.PreflightIssue issue) {
        Objects.requireNonNull(issue, "issue");
        return switch (issue.code()) {
            case PREVIEW_SIZE_EXCEEDED ->
                localization.format("parameter.csv.preflight.preview-size-exceeded", issue.maxLimit());
            case ENCODING_DECODE_FAILED -> formatEncodingDecodeFailed(issue);
            case MAX_ROWS_EXCEEDED ->
                localization.format("parameter.csv.preflight.max-rows-exceeded", issue.maxLimit());
            case UNCLOSED_QUOTED_FIELD -> localization.text("parameter.csv.preflight.unclosed-quoted-field");
            case INVALID_COLUMN_COUNT ->
                localization.format(
                        "parameter.csv.preflight.invalid-column-count",
                        issue.rowIndex(),
                        issue.minLimit(),
                        issue.maxLimit(),
                        issue.actualCount());
            case BLANK_ID -> localization.format("parameter.csv.preflight.blank-id", issue.rowIndex());
            case MISSING_PARAMETER_RANGE_COLUMNS ->
                localization.format("parameter.csv.preflight.missing-parameter-range-columns", issue.rowIndex());
            case INVALID_NUMERIC_RANGE ->
                localization.format(
                        "parameter.csv.preflight.invalid-numeric-range", issue.rowIndex(), issue.parameterId());
            case MIN_EXCEEDS_MAX ->
                localization.format("parameter.csv.preflight.min-exceeds-max", issue.rowIndex(), issue.parameterId());
            case UNSUPPORTED_ROW_TYPE ->
                localization.format("parameter.csv.preflight.unsupported-row-type", issue.rowIndex(), issue.detail());
        };
    }

    private String formatEncodingDecodeFailed(final NativeParameterCsvPreflight.PreflightIssue issue) {
        final String attempted = issue.attemptedEncoding() != null
                ? issue.attemptedEncoding().charsetName()
                : issue.detail();
        if (issue.suggestedEncoding().isPresent()) {
            return localization.format(
                    "parameter.csv.preflight.encoding-decode-failed.suggested",
                    attempted,
                    issue.suggestedEncoding().orElseThrow().charsetName());
        }
        return localization.format("parameter.csv.preflight.encoding-decode-failed", attempted);
    }

    String buildImportConfirmationBody(
            final NativeParameterCsvPreflight.ImportImpactSummary summary, final boolean replaceExisting) {
        final String raw;
        if (replaceExisting) {
            raw = localization.format(
                    "parameter.csv.import.confirm.body.replace",
                    summary.removedParameterCount(),
                    summary.removedNonRootGroupCount(),
                    summary.incomingParameterCount(),
                    summary.incomingGroupCount(),
                    summary.affectedBindingCount(),
                    summary.affectedBoundParameterCount(),
                    summary.conflictCount());
        } else {
            raw = localization.format(
                    "parameter.csv.import.confirm.body.incremental",
                    summary.incomingParameterCount(),
                    summary.incomingGroupCount(),
                    summary.existingParameterCount(),
                    summary.addedParameterCount(),
                    summary.updatedParameterCount(),
                    summary.conflictCount(),
                    summary.affectedBindingCount(),
                    summary.affectedBoundParameterCount());
        }
        return truncate(raw, MAX_TEXT_VALUE_LENGTH);
    }

    ChoiceDialogRequest buildImportConfirmChoiceDialog(
            final NativeParameterCsvPreflight.ImportImpactSummary summary,
            final EditorCsvEncoding encoding,
            final boolean replaceExisting) {
        final String notice = buildImportConfirmationBody(summary, replaceExisting);
        final String modeLabel = localization.text(
                replaceExisting ? "parameter.csv.import.mode.replace" : "parameter.csv.import.mode.incremental");
        final String optionLabel = truncate(
                localization.format("parameter.csv.import.confirm.option.label", modeLabel, encoding.charsetName()),
                MAX_TITLE_LENGTH);
        final String impactValue = replaceExisting
                ? localization.format(
                        "parameter.csv.import.confirm.row.impact.replace",
                        summary.removedParameterCount(),
                        summary.removedNonRootGroupCount())
                : localization.format(
                        "parameter.csv.import.confirm.row.impact.incremental",
                        summary.existingParameterCount(),
                        summary.addedParameterCount(),
                        summary.updatedParameterCount());

        final List<ChoiceDialogDetailRow> rows = List.of(
                detailRow(
                        localization.text("parameter.csv.import.confirm.row.mode.label"),
                        localization.format(
                                "parameter.csv.import.confirm.row.mode.value", modeLabel, encoding.charsetName())),
                detailRow(
                        localization.text("parameter.csv.import.confirm.row.incoming.label"),
                        localization.format(
                                "parameter.csv.import.confirm.row.incoming.value",
                                summary.incomingParameterCount(),
                                summary.incomingGroupCount())),
                detailRow(localization.text("parameter.csv.import.confirm.row.impact.label"), impactValue),
                detailRow(
                        localization.text("parameter.csv.import.confirm.row.bindings.label"),
                        localization.format(
                                "parameter.csv.import.confirm.row.bindings.value",
                                summary.affectedBindingCount(),
                                summary.affectedBoundParameterCount())),
                detailRow(
                        localization.text("parameter.csv.import.confirm.row.csv-conflicts.label"),
                        formatConflictSamples(
                                summary.duplicateCsvRowConflictCount(),
                                summary.duplicateCsvRowConflictIds(),
                                summary.duplicateCsvRowConflictOverflowCount())),
                detailRow(
                        localization.text("parameter.csv.import.confirm.row.model-conflicts.label"),
                        formatConflictSamples(
                                summary.modelIdConflictCount(),
                                summary.modelIdConflictIds(),
                                summary.modelIdConflictOverflowCount())));

        final ChoiceDialogOption option = new ChoiceDialogOption(
                ParameterCsvService.IMPORT_CONFIRM_OPTION_ID, optionLabel, notice, true, rows);
        final ChoiceDialogAction backAction = new ChoiceDialogAction(
                ParameterCsvService.ACTION_BACK_TO_OPTIONS,
                truncate(localization.text("parameter.csv.import.confirm.back"), MAX_ACTION_LABEL_LENGTH));

        return new ChoiceDialogRequest(
                ParameterCsvService.IMPORT_CONFIRM_DIALOG_ID,
                truncate(localization.text("parameter.csv.import.confirm.title"), MAX_TITLE_LENGTH),
                notice,
                List.of(option),
                Optional.of(ParameterCsvService.IMPORT_CONFIRM_OPTION_ID),
                truncate(localization.text("parameter.csv.import.confirm.accept"), MAX_ACTION_LABEL_LENGTH),
                truncate(localization.text("parameter.csv.dialog.cancel"), MAX_ACTION_LABEL_LENGTH),
                List.of(backAction));
    }

    ChoiceDialogRequest buildEncodingMismatchChoiceDialog(
            final NativeParameterCsvPreflight.PreflightIssue issue, final EditorCsvEncoding suggestedEncoding) {
        final String notice = truncate(formatPreflightIssue(issue), MAX_TEXT_VALUE_LENGTH);
        final String attempted = issue.attemptedEncoding() != null
                ? issue.attemptedEncoding().charsetName()
                : issue.detail();
        final String optionLabel = truncate(
                localization.format(
                        "parameter.csv.import.encoding-mismatch.option.label", suggestedEncoding.charsetName()),
                MAX_TITLE_LENGTH);
        final List<ChoiceDialogDetailRow> rows = List.of(
                detailRow(localization.text("parameter.csv.import.encoding-mismatch.row.attempted.label"), attempted),
                detailRow(
                        localization.text("parameter.csv.import.encoding-mismatch.row.suggested.label"),
                        suggestedEncoding.charsetName()));
        final ChoiceDialogOption option = new ChoiceDialogOption(
                ParameterCsvService.IMPORT_ENCODING_MISMATCH_OPTION_ID, optionLabel, notice, true, rows);
        return new ChoiceDialogRequest(
                ParameterCsvService.IMPORT_ENCODING_MISMATCH_DIALOG_ID,
                truncate(localization.text("parameter.csv.import.encoding-mismatch.title"), MAX_TITLE_LENGTH),
                notice,
                List.of(option),
                Optional.of(ParameterCsvService.IMPORT_ENCODING_MISMATCH_OPTION_ID),
                truncate(localization.text("parameter.csv.import.encoding-mismatch.accept"), MAX_ACTION_LABEL_LENGTH),
                truncate(localization.text("parameter.csv.dialog.cancel"), MAX_ACTION_LABEL_LENGTH));
    }

    String formatConflictSamples(final int conflictCount, final List<String> sampleIds, final int overflowCount) {
        if (conflictCount <= 0) {
            return truncate(localization.text("parameter.csv.import.confirm.conflicts.none"), MAX_TEXT_VALUE_LENGTH);
        }
        final StringJoiner joiner = new StringJoiner(", ");
        for (final String sampleId : sampleIds) {
            joiner.add(truncate(sampleId == null ? "" : sampleId, MAX_SAMPLE_ID_LENGTH));
        }
        final String samplesText = joiner.toString();
        final String formatted;
        if (overflowCount > 0) {
            formatted = localization.format(
                    "parameter.csv.import.confirm.conflicts.samples-more", conflictCount, samplesText, overflowCount);
        } else {
            formatted = localization.format(
                    "parameter.csv.import.confirm.conflicts.samples", conflictCount, samplesText);
        }
        return truncate(formatted, MAX_TEXT_VALUE_LENGTH);
    }

    private static ChoiceDialogDetailRow detailRow(final String label, final String value) {
        return new ChoiceDialogDetailRow(
                truncate(label, MAX_LABEL_LENGTH), truncate(value, MAX_TEXT_VALUE_LENGTH), "");
    }

    static String truncate(final String value, final int maxLength) {
        if (value == null) {
            return "";
        }
        if (value.length() <= maxLength) {
            return value;
        }
        if (maxLength <= 1) {
            return value.substring(0, Math.max(0, maxLength));
        }
        return value.substring(0, maxLength - 1) + "\u2026";
    }
}
