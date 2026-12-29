package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;

/**
 * Aggregate fidelity counts summarizing cross-version degradation findings for an export target.
 *
 * @param lossless {@code true} when {@code totalLossCount == 0}
 * @param totalLossCount total number of fidelity loss entries discovered before truncation
 * @param bakedCount number of entries classified as {@link RuntimeExportFidelityHandling#BAKED}
 * @param approximatedCount number of entries classified as {@link RuntimeExportFidelityHandling#APPROXIMATED}
 * @param droppedCount number of entries classified as {@link RuntimeExportFidelityHandling#DROPPED}
 * @param truncated {@code true} when retained fidelity losses were truncated due to a retention cap
 */
@CubismEditor
public record RuntimeExportFidelitySummary(
        boolean lossless,
        int totalLossCount,
        int bakedCount,
        int approximatedCount,
        int droppedCount,
        boolean truncated) {

    /**
     * Validates non-negative counts and consistency with {@code lossless}.
     *
     * @param lossless whether zero fidelity losses were detected
     * @param totalLossCount total number of fidelity loss entries before truncation
     * @param bakedCount number of baked entries
     * @param approximatedCount number of approximated entries
     * @param droppedCount number of dropped entries
     * @param truncated whether retained losses were truncated
     */
    public RuntimeExportFidelitySummary {
        if (totalLossCount < 0 || bakedCount < 0 || approximatedCount < 0 || droppedCount < 0) {
            throw new IllegalArgumentException("Fidelity summary counts must be non-negative");
        }
        if (totalLossCount != bakedCount + approximatedCount + droppedCount) {
            throw new IllegalArgumentException(
                    "totalLossCount must equal bakedCount + approximatedCount + droppedCount");
        }
        if (lossless != (totalLossCount == 0)) {
            throw new IllegalArgumentException("lossless must match totalLossCount == 0");
        }
    }

    /**
     * Returns an empty lossless summary with zero counts.
     *
     * @return lossless summary
     */
    public static RuntimeExportFidelitySummary empty() {
        return new RuntimeExportFidelitySummary(true, 0, 0, 0, 0, false);
    }

    /**
     * Constructs a summary from per-handling counts and truncation state.
     *
     * @param bakedCount number of baked entries
     * @param approximatedCount number of approximated entries
     * @param droppedCount number of dropped entries
     * @param truncated whether retained entries were truncated
     * @return consistent aggregate fidelity summary
     */
    public static RuntimeExportFidelitySummary fromCounts(
            final int bakedCount, final int approximatedCount, final int droppedCount, final boolean truncated) {
        final int total = Math.addExact(Math.addExact(bakedCount, approximatedCount), droppedCount);
        return new RuntimeExportFidelitySummary(
                total == 0, total, bakedCount, approximatedCount, droppedCount, truncated);
    }
}
