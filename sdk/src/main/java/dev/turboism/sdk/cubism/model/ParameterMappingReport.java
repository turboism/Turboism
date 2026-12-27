package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Immutable headless diagnostic report produced by {@link ParameterMappingValidator}.
 *
 * @param checkedObjectCount total number of drawables and deformers inspected
 * @param maxRecommendedParameters maximum recommended bound parameter count per object
 * @param issues deterministic list of parameter-mapping issues detected
 */
@CubismEditor(from = "5.0.00")
public record ParameterMappingReport(
        int checkedObjectCount, int maxRecommendedParameters, List<ParameterMappingIssue> issues) {

    /**
     * Creates a new {@code ParameterMappingReport} instance.
     *
     * @param checkedObjectCount total number of drawables and deformers inspected
     * @param maxRecommendedParameters maximum recommended bound parameter count per object
     * @param issues deterministic list of parameter-mapping issues detected
     */
    public ParameterMappingReport {
        ModelContracts.requireNonNegative(checkedObjectCount, "checkedObjectCount");
        if (maxRecommendedParameters < 1) {
            throw new IllegalArgumentException("maxRecommendedParameters must be positive");
        }
        issues = List.copyOf(Objects.requireNonNull(issues, "issues"));
    }

    /**
     * Returns the number of parameter-mapping issues detected.
     *
     * @return the issue count
     */
    public int issueCount() {
        return issues.size();
    }

    /**
     * Returns whether no parameter-mapping issues were detected.
     *
     * @return {@code true} when {@link #issues()} is empty
     */
    public boolean isValid() {
        return issues.isEmpty();
    }
}
