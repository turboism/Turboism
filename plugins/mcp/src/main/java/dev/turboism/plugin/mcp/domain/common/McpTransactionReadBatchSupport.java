package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.envelope;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;

import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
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

    static Object resolveValue(final Object value, final Map<String, Map<String, Object>> outputs) {
        if (value instanceof Map<?, ?> map) {
            final Map<String, Object> object = McpTransactionDomain.stringKeyedMap(map);
            if (object.size() == 1 && object.containsKey("$ref")) {
                final Reference reference = parseReference(object.get("$ref"));
                final Map<String, Object> source = outputs.get(reference.step());
                if (source == null) {
                    throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
                }
                return McpTransactionDomain.deepCopy(resolvePointer(source, reference.pointer()));
            }
            final Map<String, Object> resolved = new LinkedHashMap<>();
            object.forEach((key, item) -> resolved.put(key, resolveValue(item, outputs)));
            return Collections.unmodifiableMap(resolved);
        }
        if (value instanceof List<?> list) {
            final List<Object> resolved = new ArrayList<>(list.size());
            for (Object item : list) resolved.add(resolveValue(item, outputs));
            return List.copyOf(resolved);
        }
        return value;
    }

    static void validateReferences(
            final Object value,
            final Map<String, Object> inputSchema,
            final Map<String, McpTransactionDomain.ToolDescriptor> priorDescriptors,
            final String currentId) {
        validateReferences(value, inputSchema, priorDescriptors, currentId, List.of());
    }

    static void validateReferences(
            final Object value,
            final Map<String, Object> inputSchema,
            final Map<String, McpTransactionDomain.ToolDescriptor> priorDescriptors,
            final String currentId,
            final List<String> path) {
        if (value instanceof Map<?, ?> map) {
            final Map<String, Object> object = McpTransactionDomain.stringKeyedMap(map);
            if (object.size() == 1 && object.containsKey("$ref")) {
                final Reference reference = parseReference(object.get("$ref"));
                final McpTransactionDomain.ToolDescriptor source = priorDescriptors.get(reference.step());
                if (currentId.equals(reference.step()) || source == null) {
                    throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
                }
                if (!source.outputSchema().isEmpty() && !inputSchema.isEmpty()) {
                    final List<Map<String, Object>> sourceSchemas =
                            McpJsonSchema.schemasAtPath(source.outputSchema(), pointerTokens(reference.pointer()));
                    final List<Map<String, Object>> destinationSchemas = McpJsonSchema.schemasAtPath(inputSchema, path);
                    if (!McpJsonSchema.compatible(sourceSchemas, destinationSchemas)) {
                        throw McpTransactionDomain.rejectedRequest("mcp.transaction.reference_schema_incompatible");
                    }
                }
                return;
            }
            for (Map.Entry<String, Object> entry : object.entrySet()) {
                validateReferences(
                        entry.getValue(), inputSchema, priorDescriptors, currentId, append(path, entry.getKey()));
            }
        } else if (value instanceof List<?> list) {
            for (int index = 0; index < list.size(); index++) {
                validateReferences(
                        list.get(index),
                        inputSchema,
                        priorDescriptors,
                        currentId,
                        append(path, Integer.toString(index)));
            }
        }
    }

    static boolean containsReference(final Object value) {
        if (value instanceof Map<?, ?> map) {
            final Map<String, Object> object = McpTransactionDomain.stringKeyedMap(map);
            if (object.size() == 1 && object.containsKey("$ref")) return true;
            return object.values().stream().anyMatch(McpTransactionReadBatchSupport::containsReference);
        }
        if (value instanceof List<?> list) {
            return list.stream().anyMatch(McpTransactionReadBatchSupport::containsReference);
        }
        return false;
    }

    private static List<String> append(final List<String> path, final String token) {
        final ArrayList<String> result = new ArrayList<>(path.size() + 1);
        result.addAll(path);
        result.add(token);
        return List.copyOf(result);
    }

    private static Reference parseReference(final Object value) {
        if (value instanceof String shorthand) {
            final int separator = shorthand.indexOf('#');
            if (separator <= 0) throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
            return new Reference(shorthand.substring(0, separator), shorthand.substring(separator + 1));
        }
        final Map<String, Object> object = McpTransactionDomain.stringKeyedMap(McpTransactionDomain.requiredMap(value));
        McpTransactionDomain.only(object, "step", "pointer");
        return new Reference(
                McpTransactionDomain.requiredString(object, "step"),
                McpTransactionDomain.requiredString(object, "pointer"));
    }

    private static Object resolvePointer(final Object root, final String pointer) {
        validatePointer(pointer);
        if (pointer.isEmpty()) return root;
        Object current = root;
        for (String encoded : pointer.substring(1).split("/", -1)) {
            final String token = decodePointerToken(encoded);
            if (current instanceof Map<?, ?> map) {
                if (!map.containsKey(token)) {
                    throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
                }
                current = map.get(token);
            } else if (current instanceof List<?> list) {
                if (!token.matches("0|[1-9][0-9]*")) {
                    throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
                }
                final int index;
                try {
                    index = Integer.parseInt(token);
                } catch (NumberFormatException failure) {
                    throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
                }
                if (index >= list.size()) {
                    throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
                }
                current = list.get(index);
            } else {
                throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
            }
        }
        return current;
    }

    private static void validatePointer(final String pointer) {
        pointerTokens(pointer);
    }

    private static List<String> pointerTokens(final String pointer) {
        if (pointer == null || (!pointer.isEmpty() && !pointer.startsWith("/"))) {
            throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
        }
        if (pointer.isEmpty()) return List.of();
        final ArrayList<String> result = new ArrayList<>();
        for (String token : pointer.substring(1).split("/", -1)) {
            result.add(decodePointerToken(token));
        }
        return List.copyOf(result);
    }

    private static String decodePointerToken(final String encoded) {
        final StringBuilder decoded = new StringBuilder(encoded.length());
        for (int index = 0; index < encoded.length(); index++) {
            final char character = encoded.charAt(index);
            if (character != '~') {
                decoded.append(character);
                continue;
            }
            if (++index >= encoded.length()) {
                throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
            }
            final char escape = encoded.charAt(index);
            if (escape == '0') decoded.append('~');
            else if (escape == '1') decoded.append('/');
            else throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
        }
        return decoded.toString();
    }

    private record Reference(String step, String pointer) {
        Reference {
            if (!McpTransactionDomain.STEP_ID
                    .matcher(Objects.requireNonNull(step, "step"))
                    .matches()) {
                throw McpTransactionDomain.rejectedRequest("mcp.transaction.invalid_reference");
            }
            validatePointer(Objects.requireNonNull(pointer, "pointer"));
        }
    }
}
