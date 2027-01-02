package dev.turboism.plugin.mcp.domain.session.export;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

/**
 * Helper for parameterized PNG/PSD image export admission and execution
 * used by {@link dev.turboism.plugin.mcp.domain.session.document.McpDocumentFileDomain}.
 */
public final class McpDocumentImageExportHelper {

    /** Callback for recording a terminal export job outcome. */
    @FunctionalInterface
    public interface OutcomeFinisher {
        /**
         * Finishes a job with a terminal outcome and code.
         *
         * @param outcome terminal outcome label
         * @param code diagnostic code
         * @param nativeStatus optional native status name
         * @param after optional readback state
         */
        void finish(String outcome, String code, String nativeStatus, Map<String, Object> after);
    }

    /** Callback for mapping a native {@link EditorCommandResult} into a job outcome. */
    @FunctionalInterface
    public interface CommandResultFinisher {
        /**
         * Records a native command result.
         *
         * @param result native command result
         * @param expected expected model state
         * @param after optional readback state
         */
        void finish(EditorCommandResult result, Map<String, Object> expected, Map<String, Object> after);
    }

    private McpDocumentImageExportHelper() {}

    /**
     * Returns whether the given parameterized command performs its encode/write off the Swing EDT.
     *
     * @param command parameterized command (nullable)
     * @return {@code true} for {@code EXPORT_MODEL_AS_PNG} and {@code EXPORT_MODEL_AS_PSD}
     */
    public static boolean isOffEdtParameterizedCommand(EditorParameterizedCommand command) {
        return command == EditorParameterizedCommand.EXPORT_MODEL_AS_PNG
                || command == EditorParameterizedCommand.EXPORT_MODEL_AS_PSD;
    }

    /**
     * Validates PNG/PSD export pixel dimensions against the SDK bounds.
     *
     * @param args tool arguments containing {@code widthPixels} and {@code heightPixels}
     */
    public static void validateImageDimensions(Map<String, Object> args) {
        int width = ((Number) args.get("widthPixels")).intValue();
        int height = ((Number) args.get("heightPixels")).intValue();
        if (width < EditorExportModelAsPngRequest.MIN_DIMENSION_PIXELS
                || height < EditorExportModelAsPngRequest.MIN_DIMENSION_PIXELS
                || width > EditorExportModelAsPngRequest.MAX_DIMENSION_PIXELS
                || height > EditorExportModelAsPngRequest.MAX_DIMENSION_PIXELS) {
            throw new IllegalArgumentException("export dimensions must be between 16 and 30000 pixels");
        }
    }

    /**
     * Executes a parameterized PNG or PSD export against an authorized one-use WRITE grant.
     *
     * <p>When {@code execution} is non-null, runs on the calling worker thread and brackets only
     * state/availability admission checks and post-export state readback on {@code execution.ui},
     * keeping grant consumption, cancellation checks, and {@code commands.execute(request)} off
     * the UI thread.</p>
     *
     * @param session active MCP session ID
     * @param args validated tool arguments
     * @param expected expected model state snapshot
     * @param command target parameterized export command
     * @param allowedExtensions permitted file extensions for the WRITE grant
     * @param backgroundColor optional background color override (empty for transparent)
     * @param commands editor command service
     * @param grants file grant domain
     * @param execution optional MCP execution bridge for short UI-thread state bracketing; {@code null} when already on UI thread
     * @param state model state supplier
     * @param finish terminal outcome callback
     * @param finishResult native result callback
     */
    public static void runExport(
            String session,
            Map<String, Object> args,
            Map<String, Object> expected,
            EditorParameterizedCommand command,
            Set<String> allowedExtensions,
            Optional<Color> backgroundColor,
            EditorCommandService commands,
            McpFileGrantDomain grants,
            McpExecutionBridge execution,
            Supplier<Map<String, Object>> state,
            OutcomeFinisher finish,
            CommandResultFinisher finishResult) {
        boolean nativeStarted = false;
        try {
            String preCheckError = runOnUiIfPresent(execution, () -> {
                if (!state.get().equals(expected)) {
                    return "STALE_STATE";
                }
                return commands.isAvailable() ? null : "UNAVAILABLE";
            });
            if (preCheckError != null) {
                finish.finish("NOT_APPLIED", preCheckError, null, null);
                return;
            }
            try (var grant = grants.consume(
                    session, (String) args.get("grantId"), UserFileMode.WRITE, allowedExtensions, false)) {
                EditorOverwritePolicy policy = EditorOverwritePolicy.valueOf((String) args.get("overwritePolicy"));
                int width = ((Number) args.get("widthPixels")).intValue();
                int height = ((Number) args.get("heightPixels")).intValue();
                EditorParameterizedRequest request = command == EditorParameterizedCommand.EXPORT_MODEL_AS_PNG
                        ? new EditorExportModelAsPngRequest(grant.handle(), policy, width, height, backgroundColor)
                        : new EditorExportModelAsPsdRequest(grant.handle(), policy, width, height, backgroundColor);
                boolean stateStillMatches =
                        runOnUiIfPresent(execution, () -> state.get().equals(expected));
                if (!stateStillMatches) {
                    finish.finish("NOT_APPLIED", "STALE_STATE", null, null);
                    return;
                }
                McpRequestRegistry.throwIfCancelled();
                nativeStarted = true;
                var result = commands.execute(request);
                if (result == null || !result.commandId().equals(command.id())) {
                    finish.finish("OUTCOME_UNKNOWN", "RESULT_COMMAND_MISMATCH", null, null);
                    return;
                }
                Map<String, Object> after = null;
                try {
                    after = runOnUiIfPresent(execution, () -> Map.copyOf(state.get()));
                } catch (RuntimeException ignored) {
                }
                finishResult.finish(result, expected, after);
            }
        } catch (CancellationException canceled) {
            finish.finish(nativeStarted ? "OUTCOME_UNKNOWN" : "NOT_APPLIED", "CANCELED", null, null);
        } catch (RuntimeException failure) {
            finish.finish(
                    nativeStarted ? "OUTCOME_UNKNOWN" : "NOT_APPLIED",
                    nativeStarted ? "NATIVE_EXCEPTION" : "ADMISSION_REJECTED",
                    null,
                    null);
        }
    }

    private static <T> T runOnUiIfPresent(McpExecutionBridge execution, Supplier<T> action) {
        return execution == null ? action.get() : execution.ui(action);
    }
}
