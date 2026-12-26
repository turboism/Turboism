package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Per-stage rollup included in {@link RuntimeExportPreflightReport}.
 *
 * @param stage evaluated preflight stage
 * @param status outcome status for the stage
 * @param errorCount total blocking errors found in this stage (before truncation)
 * @param warningCount total warnings found in this stage (before truncation)
 * @param infoCount total informational findings in this stage (before truncation)
 * @param summary concise human-readable summary of the stage result
 */
@CubismEditor
public record RuntimeExportPreflightStageSummary(
        RuntimeExportPreflightStage stage,
        RuntimeExportPreflightStageStatus status,
        int errorCount,
        int warningCount,
        int infoCount,
        String summary) {

    /**
     * Validates non-null stage, status, and non-negative counts.
     *
     * @param stage evaluated preflight stage
     * @param status outcome status for the stage
     * @param errorCount total blocking errors found in this stage
     * @param warningCount total warnings found in this stage
     * @param infoCount total informational findings in this stage
     * @param summary concise human-readable summary of the stage result
     */
    public RuntimeExportPreflightStageSummary {
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(status, "status");
        if (errorCount < 0 || warningCount < 0 || infoCount < 0) {
            throw new IllegalArgumentException("Stage counts must be non-negative");
        }
        summary = summary == null ? "" : summary;
    }
}
