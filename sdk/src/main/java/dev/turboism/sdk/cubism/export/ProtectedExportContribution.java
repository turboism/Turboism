package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable protected-export contribution combining one default-off option with
 * the {@link ProtectedExportPlanner} that rewrites the staged copy.
 *
 * <p>This contribution registers like an {@link ExportSettingsContribution}, using
 * the same decision callback and default-off behavior, while keeping the released
 * inert record frozen. The runtime owns the pipeline: it builds the census, invokes
 * the planner, and verifies the plan before staging files.</p>
 *
 * @param optionId the option ID
 * @param labelKey the label key
 * @param callback the callback
 * @param planner the planner
 */
@CubismEditor(from = "5.0.00")
public record ProtectedExportContribution(
        String optionId, String labelKey, ExportSettingsDecisionCallback callback, ProtectedExportPlanner planner) {
    /**
     * Creates a new {@code ProtectedExportContribution} instance.
     *
     * @param optionId the option ID
     * @param labelKey the label key
     * @param callback the callback
     * @param planner the planner
     */
    public ProtectedExportContribution {
        optionId = ExportContracts.requireBoundedKey(optionId, "optionId");
        labelKey = ExportContracts.requireBoundedKey(labelKey, "labelKey");
        callback = Objects.requireNonNull(callback, "callback");
        planner = Objects.requireNonNull(planner, "planner");
    }
}
