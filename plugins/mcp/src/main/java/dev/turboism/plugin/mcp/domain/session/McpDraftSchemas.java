package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.domain.session.McpDraftDomain.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import java.util.List;
import java.util.Map;

/**
 * Session-owned, event-driven MCP draft lifecycle.
 *
 * <p>Exposes {@value #DRAFT_CREATE}, {@value #DRAFT_STAGE}, {@value #DRAFT_PREVIEW},
 * {@value #DRAFT_PUBLISH}, and {@value #DRAFT_CANCEL} so agents can stage, inspect, and
 * abandon multi-turn edits with zero Cubism Undo pollution, and publish atomically in one
 * named Undo step with optimistic revision pinning.</p>
 */

/** Tool definitions and schemas backing {@link McpDraftDomain}. */
final class McpDraftSchemas {

    private McpDraftSchemas() {}

    static Map<String, Object> createDefinition() {
        return immutableMap(
                entry("name", DRAFT_CREATE),
                entry("title", "Create staged MCP draft"),
                entry(
                        "description",
                        "Creates a session-owned MCP draft pinned to the active document, model, and Undo history "
                                + "revision without mutating Cubism state or locking the editor UI."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(
                                                entry(
                                                        "label",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry(
                                                                        "maxLength",
                                                                        AuthoringTransactionOptions.MAX_LABEL_LENGTH))),
                                                entry("expectedState", McpExpectedState.schema()))),
                                entry("additionalProperties", false))),
                entry("outputSchema", createOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }

    static Map<String, Object> stepInputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry(
                                        "id",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry("pattern", McpTransactionDomain.STEP_ID.pattern()))),
                                entry("tool", immutableMap(entry("type", "string"), entry("minLength", 1))),
                                entry("arguments", immutableMap(entry("type", "object"))))),
                entry("required", List.of("id", "tool")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> stageDefinition() {
        final Map<String, Object> step = stepInputSchema();
        return immutableMap(
                entry("name", DRAFT_STAGE),
                entry("title", "Stage steps into MCP draft"),
                entry(
                        "description",
                        "Validates and appends transaction-eligible MCP steps to an open session-owned draft "
                                + "without mutating Cubism state or recording Undo entries. Increments draftSequence by 1."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(
                                                entry(
                                                        "draftId",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry("maxLength", MAX_DRAFT_ID_LENGTH))),
                                                entry(
                                                        "expectedDraftSequence",
                                                        immutableMap(entry("type", "integer"), entry("minimum", 1))),
                                                entry(
                                                        "steps",
                                                        immutableMap(
                                                                entry("type", "array"),
                                                                entry("minItems", 1),
                                                                entry("maxItems", McpDraftStore.MAX_STEPS_PER_DRAFT),
                                                                entry("items", step))))),
                                entry("required", List.of("draftId", "steps")),
                                entry("additionalProperties", false))),
                entry("outputSchema", stageOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }

    static Map<String, Object> resetFromBaselineDefinition() {
        final Map<String, Object> step = stepInputSchema();
        return immutableMap(
                entry("name", DRAFT_RESET_FROM_BASELINE),
                entry("title", "Reset staged MCP draft from baseline"),
                entry(
                        "description",
                        "Clears or atomically replaces all staged steps of an open session-owned draft back to "
                                + "its pinned baseState without mutating Cubism state or recording Undo entries. "
                                + "Increments draftSequence by 1."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(
                                                entry(
                                                        "draftId",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry("maxLength", MAX_DRAFT_ID_LENGTH))),
                                                entry(
                                                        "expectedDraftSequence",
                                                        immutableMap(entry("type", "integer"), entry("minimum", 1))),
                                                entry(
                                                        "steps",
                                                        immutableMap(
                                                                entry("type", "array"),
                                                                entry("minItems", 0),
                                                                entry("maxItems", McpDraftStore.MAX_STEPS_PER_DRAFT),
                                                                entry("items", step))))),
                                entry("required", List.of("draftId")),
                                entry("additionalProperties", false))),
                entry("outputSchema", resetOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }

    static Map<String, Object> previewDefinition() {
        final Map<String, Object> step = stepInputSchema();
        return immutableMap(
                entry("name", DRAFT_PREVIEW),
                entry("title", "Preview staged MCP draft diffs or evaluated dry-run"),
                entry(
                        "description",
                        "Computes non-mutating before/expected-after candidate diff summaries (default "
                                + "STRUCTURAL_NON_MUTATING) or runs an isolated mandatory-rollback EVALUATED_DRY_RUN "
                                + "with optional read-only query, validation, and render steps while preserving live "
                                + "Cubism state and Undo history."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(
                                                entry(
                                                        "draftId",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry("maxLength", MAX_DRAFT_ID_LENGTH))),
                                                entry(
                                                        "expectedDraftSequence",
                                                        immutableMap(entry("type", "integer"), entry("minimum", 1))),
                                                entry(
                                                        "mode",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry(
                                                                        "enum",
                                                                        List.of(
                                                                                PREVIEW_MODE_STRUCTURAL,
                                                                                PREVIEW_MODE_EVALUATED_DRY_RUN)))),
                                                entry(
                                                        "readSteps",
                                                        immutableMap(
                                                                entry("type", "array"),
                                                                entry("minItems", 0),
                                                                entry("maxItems", McpDraftStore.MAX_STEPS_PER_DRAFT),
                                                                entry("items", step))))),
                                entry("required", List.of("draftId")),
                                entry("additionalProperties", false))),
                entry("outputSchema", previewOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    static Map<String, Object> publishDefinition() {
        return immutableMap(
                entry("name", DRAFT_PUBLISH),
                entry("title", "Publish staged MCP draft atomically"),
                entry(
                        "description",
                        "Verifies the draft's pinned expectedState and executes all staged steps inside one "
                                + "synchronous AuthoringTransactionService group, recording one named Undo entry or "
                                + "rolling back completely on error."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(
                                                entry(
                                                        "draftId",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry("maxLength", MAX_DRAFT_ID_LENGTH))),
                                                entry(
                                                        "expectedDraftSequence",
                                                        immutableMap(entry("type", "integer"), entry("minimum", 1))),
                                                entry(
                                                        "label",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry(
                                                                        "maxLength",
                                                                        AuthoringTransactionOptions
                                                                                .MAX_LABEL_LENGTH))))),
                                entry("required", List.of("draftId")),
                                entry("additionalProperties", false))),
                entry("outputSchema", publishOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", true),
                                entry("idempotentHint", false))));
    }

    static Map<String, Object> cancelDefinition() {
        return immutableMap(
                entry("name", DRAFT_CANCEL),
                entry("title", "Cancel staged MCP draft"),
                entry(
                        "description",
                        "Discards an open session-owned draft immediately with zero Cubism UI mutations and "
                                + "zero Undo entries."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(entry(
                                                "draftId",
                                                immutableMap(
                                                        entry("type", "string"),
                                                        entry("minLength", 1),
                                                        entry("maxLength", MAX_DRAFT_ID_LENGTH))))),
                                entry("required", List.of("draftId")),
                                entry("additionalProperties", false))),
                entry("outputSchema", cancelOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }

    static Map<String, Object> createOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("baseState", McpExpectedState.schema()),
                                entry("label", immutableMap(entry("type", "string"))),
                                entry("stepCount", immutableMap(entry("type", "integer"))),
                                entry("stale", immutableMap(entry("type", "boolean"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> stageOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("expectedDraftSequence", immutableMap(entry("type", "integer"))),
                                entry("stagedSteps", immutableMap(entry("type", "integer"))),
                                entry("totalSteps", immutableMap(entry("type", "integer"))),
                                entry(
                                        "stepIds",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", immutableMap(entry("type", "string"))))),
                                entry("encodedBytes", immutableMap(entry("type", "integer"))),
                                entry("stale", immutableMap(entry("type", "boolean"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> resetOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("expectedDraftSequence", immutableMap(entry("type", "integer"))),
                                entry("reset", immutableMap(entry("type", "boolean"))),
                                entry("totalSteps", immutableMap(entry("type", "integer"))),
                                entry(
                                        "stepIds",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", immutableMap(entry("type", "string"))))),
                                entry("encodedBytes", immutableMap(entry("type", "integer"))),
                                entry("stale", immutableMap(entry("type", "boolean"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> previewOutputSchema() {
        final Map<String, Object> change = immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("kind", immutableMap(entry("type", "string"))),
                                entry("targetId", immutableMap(entry("type", "string"))),
                                entry("operation", immutableMap(entry("type", "string"))),
                                entry("before", immutableMap(entry("type", "object"))),
                                entry("expectedAfter", immutableMap(entry("type", "object"))))),
                entry("required", List.of("kind", "operation", "before", "expectedAfter")),
                entry("additionalProperties", false));
        final Map<String, Object> step = immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("id", immutableMap(entry("type", "string"))),
                                entry("tool", immutableMap(entry("type", "string"))),
                                entry("effect", immutableMap(entry("type", "string"))),
                                entry("mutatesState", immutableMap(entry("type", "boolean"))),
                                entry("operation", immutableMap(entry("type", "string"))),
                                entry(
                                        "targets",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", immutableMap(entry("type", "string"))))),
                                entry("changes", immutableMap(entry("type", "array"), entry("items", change))))),
                entry("required", List.of("id", "tool", "effect", "mutatesState", "targets", "changes")),
                entry("additionalProperties", false));
        final Map<String, Object> executedStep = McpTransactionDomain.executedStepOutputSchema();
        final Map<String, Object> receipt = McpTransactionDomain.receiptOutputSchema();
        final Map<String, Object> summary = immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("totalSteps", immutableMap(entry("type", "integer"))),
                                entry("readSteps", immutableMap(entry("type", "integer"))),
                                entry("writeSteps", immutableMap(entry("type", "integer"))),
                                entry(
                                        "affectedTools",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", immutableMap(entry("type", "string"))))),
                                entry(
                                        "affectedTargets",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", immutableMap(entry("type", "string"))))),
                                entry("estimatedUndoEntries", immutableMap(entry("type", "integer"))),
                                entry("previewMode", immutableMap(entry("type", "string"))))),
                entry(
                        "required",
                        List.of(
                                "totalSteps",
                                "readSteps",
                                "writeSteps",
                                "affectedTools",
                                "affectedTargets",
                                "estimatedUndoEntries",
                                "previewMode")),
                entry("additionalProperties", false));
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("expectedDraftSequence", immutableMap(entry("type", "integer"))),
                                entry("baseState", McpExpectedState.schema()),
                                entry("currentState", McpExpectedState.schema()),
                                entry("stale", immutableMap(entry("type", "boolean"))),
                                entry("staleReason", immutableMap(entry("type", "string"))),
                                entry("previewMode", immutableMap(entry("type", "string"))),
                                entry("outcome", immutableMap(entry("type", "string"))),
                                entry("rolledBack", immutableMap(entry("type", "boolean"))),
                                entry("summary", summary),
                                entry("steps", immutableMap(entry("type", "array"), entry("items", step))),
                                entry(
                                        "stagedSteps",
                                        immutableMap(entry("type", "array"), entry("items", executedStep))),
                                entry("readSteps", immutableMap(entry("type", "array"), entry("items", executedStep))),
                                entry("receipt", receipt),
                                entry("diagnosticId", immutableMap(entry("type", "string"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> publishOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("outcome", immutableMap(entry("type", "string"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("expectedDraftSequence", immutableMap(entry("type", "integer"))),
                                entry("baseState", McpExpectedState.schema()),
                                entry("postState", McpExpectedState.schema()),
                                entry(
                                        "steps",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", McpTransactionDomain.executedStepOutputSchema()))),
                                entry("receipt", McpTransactionDomain.receiptOutputSchema()),
                                entry("diagnosticId", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok", "outcome", "steps")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> cancelOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("cancelled", immutableMap(entry("type", "boolean"))),
                                entry("discardedSteps", immutableMap(entry("type", "integer"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok")),
                entry("additionalProperties", false));
    }
}
