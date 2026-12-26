package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import java.util.List;
import java.util.Objects;

/**
 * Structured zero-side-effect report produced by {@link RuntimeExportPreflightEngine}.
 *
 * @param decision overall preflight decision ({@link RuntimeExportPreflightDecision#READY} or
 *     {@link RuntimeExportPreflightDecision#BLOCKED})
 * @param targetFormat resolved target Cubism MOC3 format (e.g. {@link CubismMocFormat#V5_00_00} or
 *     {@link CubismMocFormat#V5_03_00})
 * @param sourceSnapshotId deterministic identifier of the inspected source model/document state
 * @param stages per-stage summaries in canonical {@link RuntimeExportPreflightStage} order
 * @param issues bounded list of diagnostic issues across evaluated stages
 * @param totalIssueCount total number of issues discovered before truncation
 * @param errorCount total number of blocking errors discovered before truncation
 * @param warningCount total number of warnings discovered before truncation
 * @param truncated {@code true} when {@code totalIssueCount > issues.size()} due to {@code maxFindings}
 * @param maxFindings configured maximum issue retention limit
 */
@CubismEditor
public record RuntimeExportPreflightReport(
        RuntimeExportPreflightDecision decision,
        CubismMocFormat targetFormat,
        String sourceSnapshotId,
        List<RuntimeExportPreflightStageSummary> stages,
        List<RuntimeExportPreflightIssue> issues,
        int totalIssueCount,
        int errorCount,
        int warningCount,
        boolean truncated,
        int maxFindings) {

    /**
     * Validates non-null fields, non-negative counts, and defensively copies lists.
     *
     * @param decision overall preflight decision
     * @param targetFormat resolved target MOC3 format
     * @param sourceSnapshotId source snapshot identifier
     * @param stages per-stage summaries
     * @param issues bounded list of diagnostic issues
     * @param totalIssueCount total number of issues before truncation
     * @param errorCount total number of blocking errors
     * @param warningCount total number of warnings
     * @param truncated whether issues were truncated
     * @param maxFindings configured maximum issue retention limit
     */
    public RuntimeExportPreflightReport {
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(targetFormat, "targetFormat");
        sourceSnapshotId = sourceSnapshotId == null ? "" : sourceSnapshotId;
        stages = stages == null ? List.of() : List.copyOf(stages);
        issues = issues == null ? List.of() : List.copyOf(issues);
        if (totalIssueCount < 0 || errorCount < 0 || warningCount < 0 || maxFindings < 1) {
            throw new IllegalArgumentException("Invalid report counts");
        }
    }

    /**
     * Convenience helper returning {@code true} when {@link #decision()} is
     * {@link RuntimeExportPreflightDecision#READY}.
     *
     * @return {@code true} when no blocking errors were found
     */
    public boolean isReady() {
        return decision == RuntimeExportPreflightDecision.READY;
    }
}
