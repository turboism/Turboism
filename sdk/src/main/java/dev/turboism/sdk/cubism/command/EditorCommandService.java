package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Set;

/**
 * Executes the safe typed subset of native Cubism Editor menu operations.
 *
 * <p>The surface has two admission families. Menu and parameterized commands replay the native
 * menu bar and the canvas, grid and resize selectors of the top-menu record, which every reviewed
 * release covers. Commands whose native id the host jar lacks stay refused by the enum's own
 * generated version table. File commands replay document and scene selectors that the
 * {@code editor-file-commands} record pins on every reviewed release. The typed
 * external-application settings command replays WebSocket selectors from the
 * {@code integration-external-app} record, so only that command depends on Cubism 5.1.00 or newer.
 * Each method declares its own floor; no method inherits a wider claim.</p>
 */
@CubismEditor
public interface EditorCommandService {
    /**
     * Returns the commands the connected host can currently execute; empty when none apply.
     *
     * <p>The returned set is read from the native menu bar, so the top-menu record must be
     * admitted.</p>
     *
     * @return the menu commands this host can execute now
     */
    @CubismEditor(from = "5.0.00")
    Set<EditorCommand> available();

    /**
     * Executes one parameterless command.
     *
     * @param command the command to run
     * @return the sanitized result; {@link EditorCommandResult#executed()} reports whether the
     *     host actually applied it
     */
    @CubismEditor(from = "5.0.00")
    EditorCommandResult execute(EditorCommand command);

    /**
     * Executes one file-carrying command described by {@code request}.
     *
     * @param request the typed file command request
     * @return the sanitized result; non-executed statuses mean nothing was applied
     */
    @CubismEditor(from = "5.0.00")
    EditorCommandResult execute(EditorFileCommandRequest request);

    /**
     * Executes one parameterized command described by {@code request}.
     *
     * @param request the typed command request
     * @return the sanitized result; non-executed statuses mean nothing was applied
     */
    @CubismEditor(from = "5.0.00")
    EditorCommandResult execute(EditorParameterizedRequest request);

    /**
     * Executes {@link EditorParameterizedCommand#MODELING_STATISTICS} headlessly and returns the
     * structured {@link dev.turboism.sdk.cubism.model.ModelStatistics} snapshot when available.
     *
     * @param request the modeling-statistics request
     * @return the structured command result with optional statistics snapshot
     */
    @CubismEditor(from = "5.0.00")
    default EditorModelingStatisticsResult executeModelingStatistics(final EditorModelingStatisticsRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        return new EditorModelingStatisticsResult(execute(request), java.util.Optional.empty());
    }

    /**
     * Executes {@link EditorParameterizedCommand#VALIDATE_DEFORMER_DIALOG} headlessly without
     * opening a modal Swing dialog and returns the structured
     * {@link dev.turboism.sdk.cubism.model.DeformerValidationReport}.
     *
     * @param request the deformer-validation request
     * @return the structured command result with optional deformer validation report
     */
    @CubismEditor(from = "5.0.00")
    default EditorDeformerValidationResult executeDeformerValidation(
            final EditorValidateDeformerDialogRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        return new EditorDeformerValidationResult(execute(request), java.util.Optional.empty());
    }

    /**
     * Executes {@link EditorParameterizedCommand#VALIDATE_PARAMETER_MAPPING_DIALOG} headlessly
     * without opening a modal Swing dialog and returns the structured
     * {@link dev.turboism.sdk.cubism.model.ParameterMappingReport}.
     *
     * @param request the parameter-mapping validation request
     * @return the structured command result with optional parameter-mapping validation report
     */
    @CubismEditor(from = "5.0.00")
    default EditorParameterMappingValidationResult executeParameterMappingValidation(
            final EditorValidateParameterMappingDialogRequest request) {
        java.util.Objects.requireNonNull(request, "request");
        return new EditorParameterMappingValidationResult(execute(request), java.util.Optional.empty());
    }

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} when the backend backing this instance is
     *         unavailable, including the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns the fail-closed service whose commands all report {@code UNAVAILABLE}.
     *
     * @return the unavailable
     */
    static EditorCommandService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Singleton fail-closed implementation returned by {@link #unavailable()}. */
    enum Unavailable implements EditorCommandService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Set<EditorCommand> available() {
            return Set.of();
        }

        @Override
        public EditorCommandResult execute(final EditorCommand command) {
            java.util.Objects.requireNonNull(command, "command");
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.id());
        }

        @Override
        public EditorCommandResult execute(final EditorFileCommandRequest request) {
            java.util.Objects.requireNonNull(request, "request");
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest request) {
            java.util.Objects.requireNonNull(request, "request");
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
    }
}
