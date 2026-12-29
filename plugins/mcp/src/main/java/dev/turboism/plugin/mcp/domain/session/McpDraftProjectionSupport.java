package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.domain.session.McpDraftDomain.*;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.envelope;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * Session-owned, event-driven MCP draft lifecycle.
 *
 * <p>Exposes {@value #DRAFT_CREATE}, {@value #DRAFT_STAGE}, {@value #DRAFT_PREVIEW},
 * {@value #DRAFT_PUBLISH}, and {@value #DRAFT_CANCEL} so agents can stage, inspect, and
 * abandon multi-turn edits with zero Cubism Undo pollution, and publish atomically in one
 * named Undo step with optimistic revision pinning.</p>
 */

/** Change projection, payload formatting, and validation helpers backing {@link McpDraftDomain}. */
final class McpDraftProjectionSupport {

    private McpDraftProjectionSupport() {}

    static List<Map<String, Object>> projectStepChanges(
            final McpAuthoringSnapshotStore snapshots,
            final McpTransactionDomain.StepPlan step,
            final String sessionId,
            final Map<String, ProjectedParameter> projectedParameters,
            final Map<String, ProjectedObject> projectedObjects) {
        if (step.descriptor().effect() == McpOperationEffect.READ) {
            return List.of();
        }
        final List<Map<String, Object>> changes = new ArrayList<>();
        final Map<String, Object> args = step.arguments();

        if (McpParameterDomain.PARAMETERS_WRITE.equals(step.tool())
                || McpParameterDomain.PARAMETERS_UPDATE_DEFINITION.equals(step.tool())) {
            projectParameterChanges(step.tool(), args, projectedParameters, changes);
        } else if (McpProductionDomainCatalog.WRITE.equals(step.tool())) {
            projectModelObjectChanges(args, projectedObjects, changes);
        } else {
            projectSnapshotDiffIfPresent(snapshots, args, sessionId, changes);
            if (changes.isEmpty()) {
                projectGenericWriteChange(step.tool(), args, changes);
            }
        }
        return List.copyOf(changes);
    }

    static void projectParameterChanges(
            final String tool,
            final Map<String, Object> args,
            final Map<String, ProjectedParameter> projectedParameters,
            final List<Map<String, Object>> changes) {
        if (McpParameterDomain.PARAMETERS_UPDATE_DEFINITION.equals(tool)) {
            final String paramId = firstString(args, "parameterId", "id");
            final ProjectedParameter before = paramId == null ? null : projectedParameters.get(paramId);
            final LinkedHashMap<String, Object> beforeFields = new LinkedHashMap<>();
            final LinkedHashMap<String, Object> afterFields = new LinkedHashMap<>();
            if (before != null) {
                beforeFields.put("name", before.name);
                beforeFields.put("minValue", before.minValue);
                beforeFields.put("defaultValue", before.defaultValue);
                beforeFields.put("maxValue", before.maxValue);
            }
            final Object defObj = args.get("definition") instanceof Map<?, ?> m ? m : args;
            if (defObj instanceof Map<?, ?> def) {
                copyIfPresent(def, afterFields, "name", "name");
                copyIfPresent(def, afterFields, "minimumValue", "minValue");
                copyIfPresent(def, afterFields, "minValue", "minValue");
                copyIfPresent(def, afterFields, "defaultValue", "defaultValue");
                copyIfPresent(def, afterFields, "maximumValue", "maxValue");
                copyIfPresent(def, afterFields, "maxValue", "maxValue");
            }
            if (paramId != null && before != null) {
                projectedParameters.put(
                        paramId,
                        new ProjectedParameter(
                                paramId,
                                afterFields.get("name") instanceof String s ? s : before.name,
                                before.value,
                                numberOr(afterFields.get("defaultValue"), before.defaultValue),
                                numberOr(afterFields.get("minValue"), before.minValue),
                                numberOr(afterFields.get("maxValue"), before.maxValue)));
            }
            changes.add(changeEntry("parameter_definition", paramId, "update_definition", beforeFields, afterFields));
            return;
        }
        final Object rawOps = args.get("operations");
        if (rawOps instanceof List<?> operations) {
            for (Object rawOp : operations) {
                if (!(rawOp instanceof Map<?, ?> opMap)) {
                    continue;
                }
                final String op = opMap.get("operation") instanceof String s ? s : "write";
                final String paramId = firstString(opMap, "parameterId", "id");
                final ProjectedParameter before = paramId == null ? null : projectedParameters.get(paramId);
                final LinkedHashMap<String, Object> beforeFields = new LinkedHashMap<>();
                final LinkedHashMap<String, Object> afterFields = new LinkedHashMap<>();
                if ("set_value".equals(op)) {
                    if (before != null) {
                        beforeFields.put("value", before.value);
                    }
                    if (opMap.get("value") instanceof Number number) {
                        afterFields.put("value", number.doubleValue());
                        if (paramId != null && before != null) {
                            projectedParameters.put(
                                    paramId,
                                    new ProjectedParameter(
                                            paramId,
                                            before.name,
                                            number.doubleValue(),
                                            before.defaultValue,
                                            before.minValue,
                                            before.maxValue));
                        }
                    }
                } else if ("reset_default".equals(op) && before != null) {
                    beforeFields.put("value", before.value);
                    afterFields.put("value", before.defaultValue);
                    projectedParameters.put(
                            paramId,
                            new ProjectedParameter(
                                    paramId,
                                    before.name,
                                    before.defaultValue,
                                    before.defaultValue,
                                    before.minValue,
                                    before.maxValue));
                } else {
                    copyKnownFields(opMap, afterFields);
                }
                changes.add(changeEntry("parameter", paramId, op, beforeFields, afterFields));
            }
            return;
        }
        projectGenericWriteChange(tool, args, changes);
    }

    static void projectModelObjectChanges(
            final Map<String, Object> args,
            final Map<String, ProjectedObject> projectedObjects,
            final List<Map<String, Object>> changes) {
        final String op = args.get("operation") instanceof String s ? s : "write";
        final String id = firstString(args, "id", "objectId", "targetId");
        final ProjectedObject before = id == null ? null : projectedObjects.get(id);
        final LinkedHashMap<String, Object> beforeFields = new LinkedHashMap<>();
        final LinkedHashMap<String, Object> afterFields = new LinkedHashMap<>();
        if (before != null) {
            beforeFields.put("name", before.name);
        }
        if ("rename".equals(op) && args.get("name") instanceof String newName) {
            afterFields.put("name", newName);
            if (id != null) {
                projectedObjects.put(id, new ProjectedObject(id, newName));
            }
        } else if ("create".equals(op)) {
            copyIfPresent(args, afterFields, "kind", "kind");
            copyIfPresent(args, afterFields, "name", "name");
            copyIfPresent(args, afterFields, "parentId", "parentId");
        } else if ("delete".equals(op)) {
            afterFields.put("deleted", true);
            if (id != null) {
                projectedObjects.remove(id);
            }
        } else {
            copyKnownFields(args, afterFields);
        }
        changes.add(changeEntry("model_object", id, op, beforeFields, afterFields));
    }

    static void projectSnapshotDiffIfPresent(
            final McpAuthoringSnapshotStore snapshots,
            final Map<String, Object> args,
            final String sessionId,
            final List<Map<String, Object>> changes) {
        final String snapshotId = firstString(args, "snapshotId");
        if (snapshotId == null) {
            return;
        }
        try {
            final McpAuthoringSnapshotStore.Entry entry = snapshots.get(snapshotId, sessionId);
            final LinkedHashMap<String, Object> beforeFields = new LinkedHashMap<>();
            beforeFields.put("snapshotId", entry.snapshotId());
            beforeFields.put("kind", entry.kind());
            beforeFields.put("objectId", entry.objectId());
            beforeFields.put("rowCount", entry.rows().size());
            final LinkedHashMap<String, Object> afterFields = new LinkedHashMap<>();
            copyKnownFields(args, afterFields);
            final String op = args.get("operation") instanceof String s ? s : "snapshot_write";
            changes.add(changeEntry(entry.kind(), entry.objectId(), op, beforeFields, afterFields));
        } catch (NoSuchElementException ignored) {
            // Snapshot may be produced by an earlier step or absent; fall back to generic structural diff.
        }
    }

    static void projectGenericWriteChange(
            final String tool, final Map<String, Object> args, final List<Map<String, Object>> changes) {
        final String op = args.get("operation") instanceof String s ? s : "write";
        final String target = firstString(args, TARGET_KEYS.toArray(String[]::new));
        final LinkedHashMap<String, Object> afterFields = new LinkedHashMap<>();
        copyKnownFields(args, afterFields);
        changes.add(changeEntry(tool, target, op, Map.of(), afterFields));
    }

    static Map<String, Object> changeEntry(
            final String kind,
            final String targetId,
            final String operation,
            final Map<String, Object> before,
            final Map<String, Object> expectedAfter) {
        final LinkedHashMap<String, Object> entry = new LinkedHashMap<>();
        entry.put("kind", kind);
        if (targetId != null && !targetId.isBlank()) {
            entry.put("targetId", targetId);
        }
        entry.put("operation", operation);
        entry.put("before", Map.copyOf(before));
        entry.put("expectedAfter", Map.copyOf(expectedAfter));
        return Collections.unmodifiableMap(entry);
    }

    static void copyKnownFields(final Map<?, ?> source, final Map<String, Object> destination) {
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                continue;
            }
            if ("expectedState".equals(key) || "operation".equals(key)) {
                continue;
            }
            final Object value = entry.getValue();
            if (value instanceof String || value instanceof Number || value instanceof Boolean) {
                destination.put(key, value);
            } else if (value instanceof List<?> list) {
                destination.put(key + "Count", list.size());
            } else if (value instanceof Map<?, ?> map) {
                destination.put(
                        key + "Fields",
                        map.keySet().stream().map(String::valueOf).toList());
            }
        }
    }

    static void copyIfPresent(
            final Map<?, ?> source,
            final Map<String, Object> destination,
            final String sourceKey,
            final String targetKey) {
        final Object value = source.get(sourceKey);
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            destination.put(targetKey, value);
        }
    }

    static double numberOr(final Object raw, final double fallback) {
        return raw instanceof Number number ? number.doubleValue() : fallback;
    }

    static List<String> extractTargets(final Map<String, Object> args) {
        final Set<String> targets = new LinkedHashSet<>();
        for (String key : TARGET_KEYS) {
            if (args.get(key) instanceof String text && !text.isBlank()) {
                targets.add(text);
            }
        }
        if (args.get("operations") instanceof List<?> ops) {
            for (Object rawOp : ops) {
                if (rawOp instanceof Map<?, ?> opMap) {
                    for (String key : TARGET_KEYS) {
                        if (opMap.get(key) instanceof String text && !text.isBlank()) {
                            targets.add(text);
                        }
                    }
                }
            }
        }
        return List.copyOf(targets);
    }

    static String firstString(final Map<?, ?> map, final String... keys) {
        for (String key : keys) {
            if (map.get(key) instanceof String text && !text.isBlank()) {
                return text;
            }
        }
        return null;
    }

    static boolean sameState(final McpExpectedState.Snapshot a, final McpExpectedState.Snapshot b) {
        return a.documentId().equals(b.documentId())
                && a.modelId().equals(b.modelId())
                && a.historyGeneration() == b.historyGeneration()
                && a.historyRevision() == b.historyRevision();
    }

    static String mapTransactionRejection(final String diagnosticId) {
        return switch (diagnosticId) {
            case "mcp.transaction.tool_unknown" -> "TOOL_UNKNOWN";
            case "mcp.transaction.tool_not_eligible" -> "TOOL_NOT_ELIGIBLE";
            case "mcp.transaction.scope_denied" -> "SCOPE_DENIED";
            case "mcp.transaction.input_schema_mismatch" -> "INPUT_SCHEMA_MISMATCH";
            case "mcp.transaction.invalid_reference" -> "INVALID_REFERENCE";
            case "mcp.transaction.reference_schema_incompatible" -> "REFERENCE_SCHEMA_INCOMPATIBLE";
            case "mcp.transaction.payload_too_deep" -> "PAYLOAD_TOO_DEEP";
            default -> "INVALID_ARGUMENT";
        };
    }

    static Map<String, Object> errorPayload(final String code, final String message) {
        return immutableMap(entry("ok", false), entry("code", code), entry("message", message));
    }

    static Map<String, Object> staleSequenceError(
            final String draftId, final McpDraftStore.StaleDraftSequenceException mismatch) {
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", false);
        payload.put("code", "STALE_DRAFT_SEQUENCE");
        payload.put("message", safeMessage(mismatch));
        if (draftId != null) {
            payload.put("draftId", draftId);
        }
        payload.put("draftSequence", mismatch.actualSequence());
        payload.put("expectedDraftSequence", mismatch.expectedSequence());
        return Collections.unmodifiableMap(payload);
    }

    static Map<String, Object> dryRunError(
            final String code,
            final String message,
            final McpDraftStore.Draft draft,
            final String outcome,
            final AuthoringTransactionReceipt receipt,
            final String diagnosticId,
            final List<Map<String, Object>> stagedResults,
            final List<Map<String, Object>> readResults) {
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", false);
        payload.put("code", code);
        payload.put("message", message);
        payload.put("previewMode", PREVIEW_MODE_EVALUATED_DRY_RUN);
        payload.put("outcome", outcome);
        if (draft != null) {
            payload.put("draftId", draft.draftId());
            payload.put("draftSequence", draft.draftSequence());
            payload.put("baseState", draft.baseState().toMap());
        }
        payload.put("stagedSteps", List.copyOf(stagedResults));
        payload.put("readSteps", List.copyOf(readResults));
        if (receipt != null) {
            payload.put("receipt", McpTransactionDomain.receiptPayload(receipt));
        }
        if (diagnosticId != null && !diagnosticId.isBlank()) {
            payload.put("diagnosticId", diagnosticId);
        }
        return Collections.unmodifiableMap(payload);
    }

    static Map<String, Object> envelopeWithImages(
            final Map<String, Object> output, final List<Map<String, Object>> imageContents) {
        if (imageContents == null || imageContents.isEmpty()) {
            return envelope(output);
        }
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        final List<Map<String, Object>> content = new ArrayList<>(1 + imageContents.size());
        content.add(immutableMap(entry("type", "text"), entry("text", Json.stringify(safe))));
        content.addAll(imageContents);
        return immutableMap(
                entry("content", List.copyOf(content)),
                entry("structuredContent", safe),
                entry("isError", !Boolean.TRUE.equals(safe.get("ok"))));
    }

    static Map<String, Object> publishError(
            final String outcome,
            final String code,
            final String message,
            final McpDraftStore.Draft draft,
            final List<Map<String, Object>> steps,
            final AuthoringTransactionReceipt receipt,
            final String diagnosticId) {
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", false);
        payload.put("outcome", outcome);
        payload.put("code", code);
        payload.put("message", message);
        if (draft != null) {
            payload.put("draftId", draft.draftId());
            payload.put("draftSequence", draft.draftSequence());
            payload.put("baseState", draft.baseState().toMap());
        }
        payload.put("steps", List.copyOf(steps));
        if (receipt != null) {
            payload.put("receipt", McpTransactionDomain.receiptPayload(receipt));
        }
        if (diagnosticId != null && !diagnosticId.isBlank()) {
            payload.put("diagnosticId", diagnosticId);
        }
        return Collections.unmodifiableMap(payload);
    }

    static Map<String, Object> stringKeyedMap(final Map<String, Object> source) {
        if (source == null) {
            return Map.of();
        }
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            if (entry.getKey() == null) {
                throw new IllegalArgumentException("Argument key must not be null");
            }
            copy.put(entry.getKey(), entry.getValue());
        }
        return Collections.unmodifiableMap(copy);
    }

    static void only(final Map<String, Object> values, final String... allowed) {
        final Set<String> admitted = Set.of(allowed);
        for (String key : values.keySet()) {
            if (!admitted.contains(key)) {
                throw new IllegalArgumentException("Unknown argument: " + key);
            }
        }
    }

    static String requireDraftId(final Object raw) {
        if (!(raw instanceof String text) || text.isBlank() || text.length() > MAX_DRAFT_ID_LENGTH) {
            throw new IllegalArgumentException("draftId must be a non-blank string");
        }
        return text;
    }

    static String optionalLabel(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("label must be a non-blank string");
        }
        AuthoringTransactionOptions.of(text);
        return text;
    }

    static Long optionalDraftSequence(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException("expectedDraftSequence must be a positive integer");
        }
        final double asDouble = number.doubleValue();
        final long value = number.longValue();
        if (!Double.isFinite(asDouble) || Math.rint(asDouble) != asDouble || value < 1L) {
            throw new IllegalArgumentException("expectedDraftSequence must be a positive integer");
        }
        return value;
    }

    static String optionalPreviewMode(final Object raw) {
        if (raw == null) {
            return PREVIEW_MODE_STRUCTURAL;
        }
        if (!(raw instanceof String text)
                || (!PREVIEW_MODE_STRUCTURAL.equals(text) && !PREVIEW_MODE_EVALUATED_DRY_RUN.equals(text))) {
            throw new IllegalArgumentException(
                    "mode must be " + PREVIEW_MODE_STRUCTURAL + " or " + PREVIEW_MODE_EVALUATED_DRY_RUN);
        }
        return text;
    }

    static int utf8Bytes(final Object value) {
        return McpJsonSupport.stringify(Map.of("v", value)).getBytes(StandardCharsets.UTF_8).length;
    }

    // ---- tool definitions & schemas -----------------------------------------

    record ProjectedParameter(
            String id, String name, double value, double defaultValue, double minValue, double maxValue) {
        static ProjectedParameter from(final ParameterSnapshot snapshot) {
            return new ProjectedParameter(
                    snapshot.id(),
                    snapshot.name(),
                    snapshot.value(),
                    snapshot.defaultValue(),
                    snapshot.minValue(),
                    snapshot.maxValue());
        }
    }

    record ProjectedObject(String id, String name) {}
}
