package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ParameterMappingReport;
import java.util.Objects;
import java.util.Optional;

/**
 * Structured result for {@link EditorParameterizedCommand#VALIDATE_PARAMETER_MAPPING_DIALOG}
 * pairing the backward-compatible {@link EditorCommandResult} with the headless
 * {@link ParameterMappingReport} when execution succeeded.
 *
 * @param commandResult the sanitized command execution result
 * @param report the structured parameter-mapping validation report, present when executed
 */
@CubismEditor(from = "5.0.00")
public record EditorParameterMappingValidationResult(
        EditorCommandResult commandResult, Optional<ParameterMappingReport> report) {

    /**
     * Creates a new {@code EditorParameterMappingValidationResult} instance.
     *
     * @param commandResult the sanitized command execution result
     * @param report the structured parameter-mapping validation report
     */
    public EditorParameterMappingValidationResult {
        Objects.requireNonNull(commandResult, "commandResult");
        report = Objects.requireNonNull(report, "report");
    }

    /**
     * Returns whether the command completed with {@link EditorCommandResult.Status#EXECUTED}.
     *
     * @return {@code true} when executed
     */
    public boolean executed() {
        return commandResult.executed();
    }
}
