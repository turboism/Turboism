package dev.turboism.sdk.cubism.export;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Bounded issue accumulator and per-stage summary builder for export preflight runs.
 */
final class PreflightIssueCollector {

    record StageOutcome(boolean skipped, String summary) {
        static StageOutcome ran(final String summary) {
            return new StageOutcome(false, summary);
        }

        static StageOutcome skipped(final String summary) {
            return new StageOutcome(true, summary);
        }
    }

    private final int maxFindings;
    private final List<RuntimeExportPreflightIssue> retained = new ArrayList<>();
    private final Map<RuntimeExportPreflightStage, int[]> stageCounts =
            new EnumMap<>(RuntimeExportPreflightStage.class);
    private int totalIssues;
    private int totalErrors;
    private int totalWarnings;
    private boolean truncated;

    PreflightIssueCollector(final int maxFindings) {
        this.maxFindings = maxFindings;
        for (final RuntimeExportPreflightStage stage : RuntimeExportPreflightStage.values()) {
            stageCounts.put(stage, new int[3]);
        }
    }

    void add(final RuntimeExportPreflightIssue issue) {
        totalIssues++;
        final int[] counts = stageCounts.get(issue.stage());
        switch (issue.severity()) {
            case ERROR -> {
                totalErrors++;
                counts[0]++;
            }
            case WARNING -> {
                totalWarnings++;
                counts[1]++;
            }
            case INFO -> counts[2]++;
        }
        if (retained.size() < maxFindings) {
            retained.add(issue);
        } else {
            truncated = true;
        }
    }

    void add(
            final RuntimeExportPreflightStage stage,
            final String objectId,
            final String objectKind,
            final String objectName,
            final String code,
            final RuntimeExportPreflightSeverity severity,
            final String message,
            final String suggestion,
            final List<String> relatedIds) {
        totalIssues++;
        final int[] counts = stageCounts.get(stage);
        switch (severity) {
            case ERROR -> {
                totalErrors++;
                counts[0]++;
            }
            case WARNING -> {
                totalWarnings++;
                counts[1]++;
            }
            case INFO -> counts[2]++;
        }
        if (retained.size() < maxFindings) {
            retained.add(new RuntimeExportPreflightIssue(
                    stage, objectId, objectKind, objectName, code, severity, message, suggestion, relatedIds));
        } else {
            truncated = true;
        }
    }

    RuntimeExportPreflightStageSummary summarizeStage(
            final RuntimeExportPreflightStage stage, final boolean skipped, final String summary) {
        final int[] counts = stageCounts.get(stage);
        final RuntimeExportPreflightStageStatus status = skipped
                ? RuntimeExportPreflightStageStatus.SKIPPED
                : counts[0] > 0 ? RuntimeExportPreflightStageStatus.BLOCKED : RuntimeExportPreflightStageStatus.PASSED;
        return new RuntimeExportPreflightStageSummary(stage, status, counts[0], counts[1], counts[2], summary);
    }

    List<RuntimeExportPreflightIssue> issues() {
        return List.copyOf(retained);
    }

    int totalIssues() {
        return totalIssues;
    }

    int totalErrors() {
        return totalErrors;
    }

    int totalWarnings() {
        return totalWarnings;
    }

    boolean truncated() {
        return truncated;
    }
}
