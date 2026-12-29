package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import java.util.List;
import java.util.Objects;

/**
 * Standalone, deterministic cross-version fidelity scan report suitable for package persistence
 * and policy assertions.
 *
 * @param targetFormat evaluated target MOC3 format
 * @param summary aggregate fidelity loss counts
 * @param losses deterministically ordered per-object fidelity loss entries
 */
@CubismEditor
public record RuntimeExportFidelityReport(
        CubismMocFormat targetFormat,
        RuntimeExportFidelitySummary summary,
        List<RuntimeExportFidelityLoss> losses) {

    /**
     * Validates non-null fields and defensively copies {@code losses}.
     *
     * @param targetFormat evaluated target MOC3 format
     * @param summary aggregate fidelity loss counts
     * @param losses per-object fidelity loss entries
     */
    public RuntimeExportFidelityReport {
        Objects.requireNonNull(targetFormat, "targetFormat");
        Objects.requireNonNull(summary, "summary");
        losses = losses == null ? List.of() : List.copyOf(losses);
    }

    /**
     * Returns an empty lossless fidelity report for {@code targetFormat}.
     *
     * @param targetFormat evaluated target MOC3 format
     * @return lossless fidelity report with zero entries
     */
    public static RuntimeExportFidelityReport lossless(final CubismMocFormat targetFormat) {
        return new RuntimeExportFidelityReport(targetFormat, RuntimeExportFidelitySummary.empty(), List.of());
    }

    /**
     * Returns {@code true} when zero fidelity losses were detected.
     *
     * @return {@code true} when lossless
     */
    public boolean isLossless() {
        return summary.lossless();
    }
}
