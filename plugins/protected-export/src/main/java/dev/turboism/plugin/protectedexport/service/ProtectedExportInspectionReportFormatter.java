package dev.turboism.plugin.protectedexport.service;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;

/**
 * Formats localized watermark inspection reports for single assets and ZIP archives.
 */
public final class ProtectedExportInspectionReportFormatter {

    private static final double PERCENT_SCALE = 100.0;
    private static final String CHANNEL_MOC3 = "moc3";

    private ProtectedExportInspectionReportFormatter() {}

    /**
     * Formats an inspection report for a single PNG or MOC3 asset.
     *
     * @param localization plugin localization bundle
     * @param inspection inspection result
     * @param configuredPayload configured watermark payload template
     * @param configuredSecret configured watermark secret
     * @param ledgerMatches matched local export ledger entries
     * @return formatted human-readable report
     */
    public static String formatInspectionReport(
            final PluginLocalization localization,
            final ProtectedExportWatermarkInspector.Inspection inspection,
            final String configuredPayload,
            final String configuredSecret,
            final List<ProtectedExportWatermarkInspector.LedgerMatch> ledgerMatches) {
        if (!inspection.detected()) {
            final StringBuilder notFound = new StringBuilder();
            notFound.append(localization.text("inspect.watermark.not-found"))
                    .append('\n')
                    .append(formatText(
                            localization,
                            "inspect.watermark.field.channel",
                            "Channel: {0}",
                            localizedChannel(localization, inspection.channel())))
                    .append('\n')
                    .append(formatText(
                            localization,
                            "inspect.watermark.field.reason",
                            "Reason: {0}",
                            localizedReason(localization, inspection.reason())))
                    .append('\n')
                    .append(formatText(
                            localization,
                            "inspect.watermark.field.bits",
                            "Bit coverage: {0}/{1}",
                            inspection.coveredBits(),
                            ProtectedExportWatermarkInspector.FRAME_BITS));
            if (CHANNEL_MOC3.equals(inspection.channel())
                    && ProtectedExportWatermarkInspector.REASON_INCOMPLETE_BITS.equals(inspection.reason())) {
                notFound.append('\n').append(localization.text("inspect.watermark.moc3-incomplete-hint"));
            }
            return notFound.toString();
        }
        final String kind = inspection.flags() == ProtectedExportWatermarkInspector.FLAG_RECIPIENT
                ? localization.text("inspect.watermark.kind.recipient")
                : localization.text("inspect.watermark.kind.authorship");
        final String confidencePercent = String.format(Locale.ROOT, "%.1f%%", inspection.confidence() * PERCENT_SCALE);
        final StringBuilder report = new StringBuilder();
        report.append(localization.text("inspect.watermark.detected"))
                .append('\n')
                .append(formatText(
                        localization,
                        "inspect.watermark.field.channel",
                        "Channel: {0}",
                        localizedChannel(localization, inspection.channel())))
                .append('\n')
                .append(formatText(localization, "inspect.watermark.field.kind", "Watermark type: {0}", kind))
                .append('\n')
                .append(formatText(localization, "inspect.watermark.field.tag", "Tag: {0}", inspection.tagHex()))
                .append('\n')
                .append(formatText(
                        localization,
                        "inspect.watermark.field.confidence",
                        "Confidence: {0} ({1} votes)",
                        confidencePercent,
                        inspection.totalVotes()));

        if (ledgerMatches != null && !ledgerMatches.isEmpty()) {
            final ProtectedExportWatermarkInspector.LedgerMatch latest = ledgerMatches.get(ledgerMatches.size() - 1);
            report.append('\n').append(localization.text("inspect.watermark.ledger-matched"));
            appendLocalizedFieldIfPresent(
                    report,
                    localization,
                    "inspect.watermark.field.exported-at",
                    "Exported at: {0}",
                    latest.exportedAt());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.model", "Model: {0}", latest.modelName());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.model-guid", "Model GUID: {0}", latest.modelGuid());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.author", "Author: {0}", latest.author());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.recipient", "Recipient: {0}", latest.recipient());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.note", "Note: {0}", latest.note());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.payload", "Payload: {0}", latest.resolvedPayload());
            if (ledgerMatches.size() > 1) {
                report.append('\n')
                        .append(formatText(
                                localization,
                                "inspect.watermark.field.ledger-matches",
                                "Matching ledger records: {0}",
                                ledgerMatches.size()));
            }
        } else if (configuredPayload != null
                && !configuredPayload.isBlank()
                && !ProtectedExportWatermarkInspector.containsDynamicPlaceholder(configuredPayload)) {
            final boolean matched = inspection.matches(configuredPayload, configuredSecret);
            report.append('\n')
                    .append(
                            matched
                                    ? localization.text("inspect.watermark.payload-match")
                                    : localization.text("inspect.watermark.payload-mismatch"));
        } else {
            report.append('\n').append(localization.text("inspect.watermark.ledger-not-found"));
        }
        return report.toString();
    }

    /**
     * Formats an inspection report for a ZIP archive containing multiple assets.
     *
     * @param localization plugin localization bundle
     * @param archive archive inspection result
     * @param configuredPayload configured watermark payload template
     * @param configuredSecret configured watermark secret
     * @param ledgerMatches matched local export ledger entries
     * @return formatted human-readable report
     */
    public static String formatArchiveInspectionReport(
            final PluginLocalization localization,
            final ProtectedExportWatermarkInspector.ArchiveInspection archive,
            final String configuredPayload,
            final String configuredSecret,
            final List<ProtectedExportWatermarkInspector.LedgerMatch> ledgerMatches) {
        if (!archive.detected()) {
            final StringBuilder report = new StringBuilder();
            report.append(localization.text("inspect.watermark.not-found"));
            if (archive.failureReason() != null) {
                report.append('\n')
                        .append(formatText(
                                localization,
                                "inspect.watermark.field.reason",
                                "Reason: {0}",
                                localizedReason(localization, archive.failureReason())));
            }
            appendArchiveEntries(report, localization, archive.entries());
            return report.toString();
        }
        final StringBuilder report = new StringBuilder();
        report.append(formatInspectionReport(
                localization, archive.primaryMatch(), configuredPayload, configuredSecret, ledgerMatches));
        if (!archive.channelsAgree()) {
            report.append('\n').append(localization.text("inspect.watermark.archive-tag-conflict"));
        }
        appendArchiveEntries(report, localization, archive.entries());
        return report.toString();
    }

    private static void appendArchiveEntries(
            final StringBuilder report,
            final PluginLocalization localization,
            final List<ProtectedExportWatermarkInspector.NamedInspection> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        report.append('\n').append(textOrFallback(localization, "inspect.watermark.field.entries", "Archive entries:"));
        for (ProtectedExportWatermarkInspector.NamedInspection item : entries) {
            final ProtectedExportWatermarkInspector.Inspection res = item.inspection();
            report.append("\n  ");
            if (res.detected()) {
                final String confidencePercent = String.format(Locale.ROOT, "%.1f%%", res.confidence() * PERCENT_SCALE);
                report.append(formatText(
                        localization,
                        "inspect.watermark.entry.detected",
                        "{0}: Tag {1} ({2})",
                        item.entryName(),
                        res.tagHex(),
                        confidencePercent));
            } else {
                report.append(formatText(
                        localization,
                        "inspect.watermark.entry.not-found",
                        "{0}: {1} ({2}/{3})",
                        item.entryName(),
                        localizedReason(localization, res.reason()),
                        res.coveredBits(),
                        ProtectedExportWatermarkInspector.FRAME_BITS));
            }
        }
    }

    private static void appendLocalizedFieldIfPresent(
            final StringBuilder out,
            final PluginLocalization localization,
            final String key,
            final String fallbackPattern,
            final String value) {
        if (value != null && !value.isBlank()) {
            out.append('\n').append(formatText(localization, key, fallbackPattern, value));
        }
    }

    private static String localizedChannel(final PluginLocalization localization, final String channel) {
        if (channel == null || channel.isBlank()) {
            return textOrFallback(localization, "inspect.watermark.channel.unknown", "Unknown");
        }
        return switch (channel.trim().toLowerCase(Locale.ROOT)) {
            case "moc3" -> textOrFallback(localization, "inspect.watermark.channel.moc3", "MOC3 geometry (.moc3)");
            case "png" -> textOrFallback(localization, "inspect.watermark.channel.png", "Texture image (.png)");
            case "unknown" -> textOrFallback(localization, "inspect.watermark.channel.unknown", "Unknown");
            default -> channel;
        };
    }

    private static String localizedReason(final PluginLocalization localization, final String reason) {
        if (reason == null || reason.isBlank()) {
            return "";
        }
        return switch (reason.trim().toLowerCase(Locale.ROOT)) {
            case "empty-or-truncated" ->
                textOrFallback(
                        localization, "inspect.watermark.reason.empty-or-truncated", "File is empty or truncated");
            case "truncated-header" ->
                textOrFallback(localization, "inspect.watermark.reason.truncated-header", "MOC3 header is truncated");
            case "unsupported-version" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.unsupported-version",
                        "Unsupported MOC3 format version");
            case "invalid-offset-table" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.invalid-offset-table",
                        "Invalid MOC3 section offset table");
            case "missing-keyform-section" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.missing-keyform-section",
                        "Missing MOC3 keyform position section");
            case "missing-canvas-or-positions" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.missing-canvas-or-positions",
                        "Missing MOC3 canvas info or vertex positions");
            case "insufficient-geometry" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.insufficient-geometry",
                        "Insufficient mesh geometry for watermark extraction");
            case "invalid-canvas" ->
                textOrFallback(localization, "inspect.watermark.reason.invalid-canvas", "Invalid MOC3 canvas metadata");
            case "unreadable-image" ->
                textOrFallback(
                        localization, "inspect.watermark.reason.unreadable-image", "Unable to decode image file");
            case "not-png-or-moc3" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.not-png-or-moc3",
                        "File is not a supported PNG or MOC3 payload");
            case "incomplete-bit-coverage" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.incomplete-bit-coverage",
                        "Incomplete watermark bit coverage");
            case "magic-mismatch" ->
                textOrFallback(
                        localization, "inspect.watermark.reason.magic-mismatch", "Watermark frame header not found");
            case "crc-mismatch" ->
                textOrFallback(localization, "inspect.watermark.reason.crc-mismatch", "Watermark checksum mismatch");
            case "low-confidence" ->
                textOrFallback(
                        localization, "inspect.watermark.reason.low-confidence", "Watermark signal confidence too low");
            case "not-a-zip-archive" ->
                textOrFallback(
                        localization, "inspect.watermark.reason.not-a-zip-archive", "File is not a valid ZIP archive");
            case "zip-entry-limit" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.zip-entry-limit",
                        "ZIP archive exceeds maximum scanned entry limit");
            case "zip-size-limit" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.zip-size-limit",
                        "ZIP archive exceeds maximum scanned size limit");
            case "unreadable-zip" ->
                textOrFallback(localization, "inspect.watermark.reason.unreadable-zip", "Unable to read ZIP archive");
            case "no-moc3-or-png-entries" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.no-moc3-or-png-entries",
                        "No .moc3 or .png entries found in ZIP archive");
            default -> reason;
        };
    }

    private static String textOrFallback(
            final PluginLocalization localization, final String key, final String fallback) {
        if (localization == null || localization == PluginLocalization.unavailable()) {
            return fallback;
        }
        final String resolved = localization.text(key);
        return resolved == null
                        || resolved.isBlank()
                        || resolved.equals(key)
                        || resolved.equals("??" + key + "??")
                        || resolved.equals("!" + key + "!")
                ? fallback
                : resolved;
    }

    private static String formatText(
            final PluginLocalization localization,
            final String key,
            final String fallbackPattern,
            final Object... args) {
        if (localization != null && localization != PluginLocalization.unavailable()) {
            final String resolved = localization.format(key, args);
            if (resolved != null
                    && !resolved.isBlank()
                    && !resolved.equals(key)
                    && !resolved.equals("??" + key + "??")
                    && !resolved.equals("!" + key + "!")) {
                return resolved;
            }
        }
        return MessageFormat.format(fallbackPattern, args);
    }
}
