package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ModelStatistics;
import java.util.Objects;
import java.util.Optional;

/**
 * Structured result for {@link EditorParameterizedCommand#MODELING_STATISTICS} pairing the
 * backward-compatible {@link EditorCommandResult} with the computed {@link ModelStatistics}
 * snapshot when execution succeeded.
 *
 * @param commandResult the sanitized command execution result
 * @param statistics the computed model statistics snapshot, present when executed
 */
@CubismEditor(from = "5.0.00")
public record EditorModelingStatisticsResult(
        EditorCommandResult commandResult, Optional<ModelStatistics> statistics) {

    /**
     * Creates a new {@code EditorModelingStatisticsResult} instance.
     *
     * @param commandResult the sanitized command execution result
     * @param statistics the computed model statistics snapshot
     */
    public EditorModelingStatisticsResult {
        Objects.requireNonNull(commandResult, "commandResult");
        statistics = Objects.requireNonNull(statistics, "statistics");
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
