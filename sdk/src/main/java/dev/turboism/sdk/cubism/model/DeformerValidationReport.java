package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Immutable headless diagnostic report combining parent Warp Deformer containment checks and
 * deformer hierarchy integrity checks.
 *
 * @param checkedDeformerCount total number of deformers inspected in the model
 * @param containmentReports per-parent Warp Deformer containment reports in host order
 * @param hierarchyIssues structural and hierarchy issues detected across deformers
 */
@CubismEditor(from = "5.0.00")
public record DeformerValidationReport(
        int checkedDeformerCount,
        List<DeformerContainmentReport> containmentReports,
        List<DeformerHierarchyIssue> hierarchyIssues) {

    /**
     * Creates a new {@code DeformerValidationReport} instance.
     *
     * @param checkedDeformerCount total number of deformers inspected in the model
     * @param containmentReports per-parent Warp Deformer containment reports
     * @param hierarchyIssues structural and hierarchy issues detected across deformers
     */
    public DeformerValidationReport {
        ModelContracts.requireNonNegative(checkedDeformerCount, "checkedDeformerCount");
        containmentReports = List.copyOf(Objects.requireNonNull(containmentReports, "containmentReports"));
        hierarchyIssues = List.copyOf(Objects.requireNonNull(hierarchyIssues, "hierarchyIssues"));
    }

    /**
     * Returns the total count of child vertices or control points outside their parent Warp
     * Deformer frame across all containment reports.
     *
     * @return total out-of-bounds vertex count
     */
    public int totalOutOfBoundsVertexCount() {
        int total = 0;
        for (final DeformerContainmentReport report : containmentReports) {
            total = Math.addExact(total, report.outOfBoundsVertexCount());
        }
        return total;
    }

    /**
     * Returns the total number of structural issues plus non-contained parent Warp Deformers.
     *
     * @return total issue count
     */
    public int totalIssueCount() {
        int nonContained = 0;
        for (final DeformerContainmentReport report : containmentReports) {
            if (!report.contained()) {
                nonContained++;
            }
        }
        return Math.addExact(hierarchyIssues.size(), nonContained);
    }

    /**
     * Returns whether all deformer hierarchy and containment checks passed without issues.
     *
     * @return {@code true} when no hierarchy issues or out-of-bounds vertices were detected
     */
    public boolean isValid() {
        return hierarchyIssues.isEmpty() && totalOutOfBoundsVertexCount() == 0;
    }
}
