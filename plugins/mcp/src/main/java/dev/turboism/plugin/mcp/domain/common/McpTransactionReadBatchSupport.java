package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.envelope;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;

import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Package-private collaborator for {@link McpTransactionDomain#TRANSACTION_READ_BATCH}, isolating
 * read-only atomic batch validation, single-frame UI snapshot execution, and response formatting.
 */
final class McpTransactionReadBatchSupport {

    private McpTransactionReadBatchSupport() {}

    static McpRegisteredTool registeredTool(
            final McpTransactionDomain.ToolSource tools,
            final CubismFacade cubism,
            final McpExecutionBridge execution) {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final McpVersionSupport readBatchSupport =
                McpVersionSupport.exact("cubism.editor-model.objects.read", versions);
        return McpRegisteredTool.typedUiSnapshot(
                McpTransactionSchemas.readBatchToolDefinition(),
                McpOperationEffect.READ,
                false,
                readBatchSupport,
                execution,
                arguments -> prepare(tools, arguments),
                request -> snapshot(tools, cubism, request),
                McpTransactionReadBatchSupport::compute);
    }

    static Map<String, Object> call(
            final McpTransactionDomain.ToolSource tools,
            final CubismFacade cubism,
            final Map<String, Object> arguments) {
        final McpRegisteredTool.PrepareResult<ReadBatchRequest> prepared =
                prepare(tools, arguments == null ? Map.of() : arguments);
        if (prepared instanceof McpRegisteredTool.PrepareResult.Complete<ReadBatchRequest> complete) {
            return complete.response();
        }
        return compute(
                snapshot(tools, cubism, ((McpRegisteredTool.PrepareResult.Ready<ReadBatchRequest>) prepared).value()));
    }

    static McpRegisteredTool.PrepareResult<ReadBatchRequest> prepare(
            final McpTransactionDomain.ToolSource tools, final Map<String, Object> arguments) {
        try {
            final Map<String, Object> safeArgs = arguments == null ? Map.of() : arguments;
            McpTransactionDomain.requireDepth(safeArgs);
            McpTransactionDomain.only(safeArgs, "steps", "expectedState");
            final Object rawSteps = safeArgs.get("steps");
            if (rawSteps instanceof List<?> list && list.size() > McpTransactionDomain.MAX_READ_BATCH_STEPS) {
                throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_request");
            }
            final List<McpTransactionDomain.StepPlan> plans =
                    McpTransactionDomain.parseReadOnlySteps(tools, rawSteps, List.of());
            final McpExpectedState.Snapshot expectedState =
                    safeArgs.containsKey("expectedState") && safeArgs.get("expectedState") != null
                            ? McpExpectedState.parseRequired(safeArgs.get("expectedState"))
                            : null;
            return new McpRegisteredTool.PrepareResult.Ready<>(new ReadBatchRequest(plans, expectedState));
        } catch (McpTransactionDomain.RequestRejected rejection) {
            return new McpRegisteredTool.PrepareResult.Complete<>(
                    envelope(readBatchRejected(rejection.diagnosticId, null)));
        } catch (McpExpectedState.ValidationException invalidState) {
            return new McpRegisteredTool.PrepareResult.Complete<>(envelope(readBatchError(
                    "REJECTED_REQUEST",
                    invalidState.code(),
                    "mcp.transaction.invalid_request",
                    invalidState.getMessage(),
                    null,
                    List.of())));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(
                    envelope(readBatchRejected("mcp.transaction.internal_failure", null)));
        }
    }

    static ReadBatchSnapshot snapshot(
            final McpTransactionDomain.ToolSource tools, final CubismFacade cubism, final ReadBatchRequest request) {
        final List<Map<String, Object>> executed = new ArrayList<>();
        McpExpectedState.Snapshot before = null;
        try {
            if (cubism != null) {
                if (request.expectedState() != null) {
                    before = McpExpectedState.verify(
                            cubism,
                            request.expectedState(),
                            "Retry turboism.transaction.read_batch with the latest state.");
                } else {
                    before = McpExpectedState.captureOptional(cubism);
                }
            } else if (request.expectedState() != null) {
                return ReadBatchSnapshot.error(readBatchError(
                        "REJECTED_REQUEST",
                        "UNAVAILABLE",
                        "mcp.transaction.invalid_request",
                        "Cannot verify expectedState without an active Cubism facade.",
                        null,
                        List.of()));
            }
            final List<Map<String, Object>> results =
                    McpTransactionDomain.runStepsInternal(tools, request.plans(), executed, null, null);
            if (cubism != null) {
                final McpExpectedState.Snapshot after = McpExpectedState.captureOptional(cubism);
                if (!Objects.equals(before, after)) {
                    return ReadBatchSnapshot.error(readBatchError(
                            "REJECTED_STALE",
                            "STALE_STATE",
                            "mcp.transaction.stale_state",
                            "Model state changed during read_batch execution; retry with a fresh snapshot.",
                            null,
                            List.of()));
                }
            }
            return ReadBatchSnapshot.completed(before != null ? before.toMap() : null, results);
        } catch (McpExpectedState.ValidationException stateFailure) {
            final boolean stale = "STALE_STATE".equals(stateFailure.code());
            return ReadBatchSnapshot.error(readBatchError(
                    stale ? "REJECTED_STALE" : "REJECTED_REQUEST",
                    stateFailure.code(),
                    stale ? "mcp.transaction.stale_state" : "mcp.transaction.invalid_request",
                    stateFailure.getMessage(),
                    null,
                    List.of()));
        } catch (McpTransactionDomain.StepFailed failed) {
            if (cubism != null) {
                final McpExpectedState.Snapshot after = McpExpectedState.captureOptional(cubism);
                if (!Objects.equals(before, after)) {
                    return ReadBatchSnapshot.error(readBatchError(
                            "REJECTED_STALE",
                            "STALE_STATE",
                            "mcp.transaction.stale_state",
                            "Model state changed during read_batch execution; retry with a fresh snapshot.",
                            null,
                            List.of()));
                }
            }
            String diagnosticId = "mcp.transaction.step_failed";
            if (!executed.isEmpty()) {
                final Object lastDiag = executed.get(executed.size() - 1).get("diagnosticId");
                if (lastDiag instanceof String text && !text.isBlank()) {
                    diagnosticId = text;
                }
            }
            return ReadBatchSnapshot.error(readBatchError(
                    "STEP_FAILED",
                    readBatchCodeForDiagnostic(diagnosticId),
                    diagnosticId,
                    failed.getMessage(),
                    before != null ? before.toMap() : null,
                    List.copyOf(executed)));
        } catch (McpTransactionDomain.RequestRejected rejection) {
            return ReadBatchSnapshot.error(
                    readBatchRejected(rejection.diagnosticId, before != null ? before.toMap() : null));
        } catch (Exception failure) {
            final String message = failure instanceof RuntimeException runtime
                    ? safeMessage(runtime)
                    : Objects.requireNonNullElse(failure.getMessage(), "Read batch execution failed");
            return ReadBatchSnapshot.error(readBatchError(
                    "REJECTED_REQUEST",
                    "INTERNAL_FAILURE",
                    "mcp.transaction.internal_failure",
                    message,
                    before != null ? before.toMap() : null,
                    List.of()));
        }
    }

    static Map<String, Object> compute(final ReadBatchSnapshot snapshot) {
        if (snapshot.errorPayload() != null) {
            return envelope(snapshot.errorPayload());
        }
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("outcome", "COMPLETED");
        output.put("state", snapshot.state());
        output.put("steps", snapshot.steps());
        return envelope(Collections.unmodifiableMap(output));
    }

    private static Map<String, Object> readBatchRejected(final String diagnosticId, final Map<String, Object> state) {
        return readBatchError(
                "REJECTED_REQUEST", readBatchCodeForDiagnostic(diagnosticId), diagnosticId, null, state, List.of());
    }

    private static Map<String, Object> readBatchError(
            final String outcome,
            final String code,
            final String diagnosticId,
            final String message,
            final Map<String, Object> state,
            final List<Map<String, Object>> steps) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", false);
        output.put("outcome", outcome);
        output.put("state", state);
        output.put("steps", steps);
        if (code != null) output.put("code", code);
        if (diagnosticId != null) output.put("diagnosticId", diagnosticId);
        if (message != null && !message.isBlank()) output.put("message", message);
        return Collections.unmodifiableMap(output);
    }

    private static String readBatchCodeForDiagnostic(final String diagnosticId) {
        return switch (diagnosticId) {
            case "mcp.transaction.scope_denied" -> "SCOPE_DENIED";
            case "mcp.transaction.tool_not_eligible" -> "TOOL_NOT_ELIGIBLE";
            case "mcp.transaction.tool_unknown" -> "TOOL_UNKNOWN";
            case "mcp.transaction.invalid_reference" -> "INVALID_REFERENCE";
            case "mcp.transaction.reference_schema_incompatible" -> "REFERENCE_SCHEMA_INCOMPATIBLE";
            case "mcp.transaction.input_schema_mismatch", "mcp.transaction.step_input_schema_mismatch" ->
                "INPUT_SCHEMA_MISMATCH";
            case "mcp.transaction.payload_too_deep", "mcp.transaction.step_output_too_deep" -> "PAYLOAD_TOO_DEEP";
            case "mcp.transaction.step_output_too_large" -> "OUTPUT_TOO_LARGE";
            case "mcp.transaction.step_output_schema_mismatch" -> "OUTPUT_SCHEMA_MISMATCH";
            case "mcp.transaction.stale_state" -> "STALE_STATE";
            case "mcp.transaction.step_failed" -> "STEP_FAILED";
            case "mcp.transaction.internal_failure" -> "INTERNAL_FAILURE";
            default -> "INVALID_REQUEST";
        };
    }

    record ReadBatchRequest(List<McpTransactionDomain.StepPlan> plans, McpExpectedState.Snapshot expectedState) {}

    record ReadBatchSnapshot(
            Map<String, Object> state, List<Map<String, Object>> steps, Map<String, Object> errorPayload) {
        static ReadBatchSnapshot completed(final Map<String, Object> state, final List<Map<String, Object>> steps) {
            return new ReadBatchSnapshot(state, steps, null);
        }

        static ReadBatchSnapshot error(final Map<String, Object> errorPayload) {
            return new ReadBatchSnapshot(null, List.of(), errorPayload);
        }
    }
}
