package dev.turboism.plugin.mcp.support;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Exact structured-output schemas shared by the production MCP tool domains. */
public final class McpOutputSchemas {

    private static final String DRAFT = "https://json-schema.org/draft/2020-12/schema";

    /** JSON-Pointer prefix that addresses the definitions advertised at a schema root. */
    private static final String DEFINITIONS_POINTER = "#/$defs/";

    /** Native history bounds the projected child list of one group node. */
    private static final int HISTORY_CHILD_LIMIT = 64;

    private static final String HISTORY_SNAPSHOT = "historySnapshot";
    private static final String HISTORY_ENTRY = "historyEntry";
    private static final String HISTORY_DETAIL = "historyDetail";
    private static final String HISTORY_ORIGIN = "historyOrigin";
    private static final String HISTORY_TARGET = "historyTarget";
    private static final String HISTORY_CHANGE = "historyChange";
    private static final String HISTORY_EDIT_CONTEXT = "historyEditContext";
    private static final String HISTORY_GROUP = "historyGroup";
    private static final String HISTORY_PARAMETER_COORDINATE = "historyParameterCoordinate";

    private McpOutputSchemas() {}

    /**
     * Handles model object batch.
     *
     * @return the result
     */
    public static Map<String, Object> modelObjectBatch() {
        return successOrFailure(object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("partialSuccess", booleanSchema()),
                        entry("stopOnError", booleanSchema()),
                        entry("stopped", booleanSchema()),
                        entry("succeeded", nonNegativeInteger()),
                        entry("failed", nonNegativeInteger()),
                        entry("results", array(modelObjectOperationResult())),
                        entry(
                                "createdByTempId",
                                linked(entry("type", "object"), entry("additionalProperties", stringSchema())))),
                List.of("ok", "partialSuccess", "stopOnError", "stopped", "succeeded", "failed", "results")));
    }

    /**
     * Handles parameter batch.
     *
     * @return the result
     */
    public static Map<String, Object> parameterBatch() {
        return successOrFailure(object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("stopOnError", booleanSchema()),
                        entry("results", array(parameterOperationResult())),
                        entry("parameters", nullableArray(parameter())),
                        entry("parameterSnapshotWarning", error())),
                List.of("ok", "stopOnError", "results")));
    }

    /**
     * Handles binding batch.
     *
     * @return the result
     */
    public static Map<String, Object> bindingBatch() {
        return successOrFailure(object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("stopOnError", booleanSchema()),
                        entry("results", array(bindingOperationResult()))),
                List.of("ok", "stopOnError", "results")));
    }

    /**
     * Handles history read.
     *
     * @return the result
     */
    public static Map<String, Object> historyRead() {
        return historyEnvelope(object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("snapshot", reference(HISTORY_SNAPSHOT)),
                        entry("diagnosticId", nullableString())),
                List.of("ok", "snapshot", "diagnosticId")));
    }

    /**
     * Handles history move.
     *
     * @return the result
     */
    public static Map<String, Object> historyMove() {
        return historyEnvelope(object(
                properties(
                        entry("ok", booleanSchema()),
                        entry(
                                "outcome",
                                enumSchema(List.of(
                                        "MOVED",
                                        "NO_CHANGE",
                                        "REJECTED_STALE",
                                        "INVALID_POSITION",
                                        "PARTIAL_MOVE",
                                        "UNAVAILABLE",
                                        "FAILED_UNKNOWN_POSITION"))),
                        entry("snapshot", reference(HISTORY_SNAPSHOT)),
                        entry("diagnosticId", nullableString())),
                List.of("ok", "outcome", "snapshot", "diagnosticId")));
    }

    /**
     * Handles editor command.
     *
     * @return the result
     */
    public static Map<String, Object> editorCommand() {
        return successOrFailure(object(
                properties(
                        entry("ok", booleanSchema()),
                        entry(
                                "status",
                                enumSchema(List.of(
                                        "EXECUTED",
                                        "UNAVAILABLE",
                                        "INVALID_STATE",
                                        "UNSUPPORTED_VERSION",
                                        "PERMISSION_DENIED",
                                        "REJECTED",
                                        "FAILED"))),
                        entry("commandId", stringSchema()),
                        entry("executed", booleanSchema()),
                        entry(
                                "effectiveState",
                                object(
                                        properties(
                                                entry("overwriteKeyform", booleanSchema()),
                                                entry("blendWeight", numberSchema()),
                                                entry("readbackVerified", booleanSchema())),
                                        List.of("overwriteKeyform", "blendWeight", "readbackVerified"))),
                        entry("statistics", modelStatisticsSchema()),
                        entry("deformerValidation", deformerValidationReportSchema()),
                        entry("parameterMappingValidation", parameterMappingReportSchema())),
                List.of("ok", "status", "commandId", "executed")));
    }

    private static Map<String, Object> modelStatisticsSchema() {
        return object(
                properties(
                        entry("parameterCount", nonNegativeInteger()),
                        entry("partCount", nonNegativeInteger()),
                        entry("drawableCount", nonNegativeInteger()),
                        entry("artMeshCount", nonNegativeInteger()),
                        entry("deformerCount", nonNegativeInteger()),
                        entry("vertexCount", nonNegativeInteger()),
                        entry("triangleCount", nonNegativeInteger()),
                        entry("textureCount", nonNegativeInteger()),
                        entry("maskedDrawableCount", nonNegativeInteger()),
                        entry("maskGroupCount", nonNegativeInteger()),
                        entry("offscreenRenderingCount", nullableNonNegativeInteger()),
                        entry("maxOffscreenDepth", nullableNonNegativeInteger())),
                List.of(
                        "parameterCount",
                        "partCount",
                        "drawableCount",
                        "artMeshCount",
                        "deformerCount",
                        "vertexCount",
                        "triangleCount",
                        "textureCount",
                        "maskedDrawableCount",
                        "maskGroupCount",
                        "offscreenRenderingCount",
                        "maxOffscreenDepth"));
    }

    private static Map<String, Object> deformerValidationReportSchema() {
        final Map<String, Object> violation = object(
                properties(
                        entry("childKind", stringSchema()),
                        entry("childId", stringSchema()),
                        entry("vertexIndex", nonNegativeInteger()),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("distanceOutside", numberSchema())),
                List.of("childKind", "childId", "vertexIndex", "x", "y", "distanceOutside"));
        final Map<String, Object> containment = object(
                properties(
                        entry("parentDeformerId", stringSchema()),
                        entry("contained", booleanSchema()),
                        entry("checkedChildCount", nonNegativeInteger()),
                        entry("checkedVertexCount", nonNegativeInteger()),
                        entry("outOfBoundsVertexCount", nonNegativeInteger()),
                        entry("violations", array(violation))),
                List.of(
                        "parentDeformerId",
                        "contained",
                        "checkedChildCount",
                        "checkedVertexCount",
                        "outOfBoundsVertexCount",
                        "violations"));
        final Map<String, Object> hierarchyIssue = object(
                properties(
                        entry(
                                "kind",
                                enumSchema(List.of(
                                        "MISSING_PARENT", "PARENT_CYCLE", "EXCESSIVE_DEPTH", "INVALID_WARP_GRID"))),
                        entry("deformerId", stringSchema()),
                        entry("relatedDeformerId", nullableString()),
                        entry("detail", stringSchema())),
                List.of("kind", "deformerId", "relatedDeformerId", "detail"));
        return object(
                properties(
                        entry("valid", booleanSchema()),
                        entry("checkedDeformerCount", nonNegativeInteger()),
                        entry("totalIssueCount", nonNegativeInteger()),
                        entry("totalOutOfBoundsVertexCount", nonNegativeInteger()),
                        entry("containmentReports", array(containment)),
                        entry("hierarchyIssues", array(hierarchyIssue))),
                List.of(
                        "valid",
                        "checkedDeformerCount",
                        "totalIssueCount",
                        "totalOutOfBoundsVertexCount",
                        "containmentReports",
                        "hierarchyIssues"));
    }

    private static Map<String, Object> parameterMappingReportSchema() {
        final Map<String, Object> issue = object(
                properties(
                        entry(
                                "kind",
                                enumSchema(List.of(
                                        "EXCESSIVE_PARAMETER_BINDINGS",
                                        "UNKNOWN_PARAMETER_REFERENCE",
                                        "DUPLICATE_PARAMETER_BINDING"))),
                        entry("objectKind", stringSchema()),
                        entry("objectId", stringSchema()),
                        entry("boundParameterIds", array(stringSchema())),
                        entry("detail", stringSchema())),
                List.of("kind", "objectKind", "objectId", "boundParameterIds", "detail"));
        return object(
                properties(
                        entry("valid", booleanSchema()),
                        entry("checkedObjectCount", nonNegativeInteger()),
                        entry("maxRecommendedParameters", nonNegativeInteger()),
                        entry("issueCount", nonNegativeInteger()),
                        entry("issues", array(issue))),
                List.of("valid", "checkedObjectCount", "maxRecommendedParameters", "issueCount", "issues"));
    }

    private static Map<String, Object> modelObjectOperationResult() {
        final Map<String, Object> common = properties(
                entry("index", nonNegativeInteger()),
                entry("operation", stringSchema()),
                entry("ok", constant(true)),
                entry("result", modelObjectSuccess()));
        final Map<String, Object> failed = properties(
                entry("index", nonNegativeInteger()),
                entry("operation", stringSchema()),
                entry("ok", constant(false)),
                entry("result", modelObjectFailure()));
        final Map<String, Object> skipped = properties(
                entry("index", nonNegativeInteger()),
                entry("operation", stringSchema()),
                entry("ok", constant(false)),
                entry("skipped", constant(true)),
                entry("result", modelObjectFailure()));
        return oneOf(
                object(common, List.of("index", "operation", "ok", "result")),
                object(failed, List.of("index", "operation", "ok", "result")),
                object(skipped, List.of("index", "operation", "ok", "skipped", "result")));
    }

    private static Map<String, Object> modelObjectSuccess() {
        return oneOf(
                object(
                        properties(
                                entry("ok", constant(true)),
                                entry("outcome", writeSuccessOutcome()),
                                entry("retryable", constant(false)),
                                entry("object", modelObjectDescriptor()),
                                entry("createdObjectId", stringSchema()),
                                entry("kind", modelObjectKind()),
                                entry("readbackWarning", stringSchema()),
                                entry("diagnosticId", stringSchema())),
                        List.of("ok", "outcome", "retryable", "object")),
                object(
                        properties(
                                entry("ok", constant(true)),
                                entry("outcome", enumSchema(List.of("APPLIED_WITH_READBACK_WARNING"))),
                                entry("retryable", constant(false)),
                                entry("createdObjectId", stringSchema()),
                                entry("kind", modelObjectKind()),
                                entry("readbackWarning", stringSchema()),
                                entry("diagnosticId", stringSchema())),
                        List.of(
                                "ok",
                                "outcome",
                                "retryable",
                                "createdObjectId",
                                "kind",
                                "readbackWarning",
                                "diagnosticId")),
                object(
                        properties(
                                entry("ok", constant(true)),
                                entry("outcome", writeSuccessOutcome()),
                                entry("retryable", constant(false)),
                                entry("deleted", constant(true)),
                                entry("target", modelObjectReference()),
                                entry(
                                        "policy",
                                        enumSchema(List.of("reject_referenced", "cascade", "reflect_to_children"))),
                                entry("readbackWarning", stringSchema()),
                                entry("diagnosticId", stringSchema())),
                        List.of("ok", "outcome", "retryable", "deleted", "target", "policy")),
                object(
                        properties(
                                entry("ok", constant(true)),
                                entry("outcome", writeSuccessOutcome()),
                                entry("retryable", constant(false)),
                                entry("matchedPartCount", nonNegativeInteger()),
                                entry("reparentedCount", nonNegativeInteger()),
                                entry("targetParent", modelObjectReference())),
                        List.of("ok", "outcome", "retryable", "matchedPartCount", "reparentedCount", "targetParent")));
    }

    private static Map<String, Object> modelObjectFailure() {
        return object(
                properties(
                        entry("ok", constant(false)),
                        entry("outcome", writeFailureOutcome()),
                        entry("retryable", constant(false)),
                        entry("error", error()),
                        entry("diagnosticId", stringSchema())),
                List.of("ok", "outcome", "retryable", "error"));
    }

    private static Map<String, Object> writeSuccessOutcome() {
        return enumSchema(List.of("APPLIED", "APPLIED_WITH_READBACK_WARNING"));
    }

    private static Map<String, Object> writeFailureOutcome() {
        return enumSchema(List.of("NOT_APPLIED", "ROLLED_BACK", "OUTCOME_UNKNOWN"));
    }

    private static Map<String, Object> modelObjectDescriptor() {
        return object(
                properties(
                        entry("kind", modelObjectKind()),
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("parent", nullableObject(modelObjectReference()))),
                List.of("kind", "id", "name", "parent"));
    }

    private static Map<String, Object> modelObjectReference() {
        return object(properties(entry("kind", modelObjectKind()), entry("id", stringSchema())), List.of("kind", "id"));
    }

    private static Map<String, Object> modelObjectKind() {
        return enumSchema(List.of("part", "art_mesh", "warp_deformer", "rotation_deformer"));
    }

    private static Map<String, Object> parameterOperationResult() {
        return operationResult(oneOf(
                parameter(),
                object(
                        properties(
                                entry("created", array(parameter())),
                                entry("outcome", writeSuccessOutcome()),
                                entry("retryable", constant(false)),
                                entry("readbackWarning", error()),
                                entry("diagnosticId", stringSchema())),
                        List.of("created")),
                object(
                        properties(
                                entry("parameterId", stringSchema()),
                                entry("removed", constant(true)),
                                entry("outcome", writeSuccessOutcome()),
                                entry("retryable", constant(false)),
                                entry("readbackWarning", error()),
                                entry("diagnosticId", stringSchema())),
                        List.of("parameterId", "removed")),
                object(
                        properties(
                                entry("parameterIds", array(stringSchema())),
                                entry("removed", constant(true)),
                                entry("outcome", writeSuccessOutcome()),
                                entry("retryable", constant(false)),
                                entry("readbackWarning", error()),
                                entry("diagnosticId", stringSchema())),
                        List.of("parameterIds", "removed")),
                parameterReadbackWarning("parameterId"),
                parameterReadbackWarning("parameterIds"),
                object(
                        properties(
                                entry("groupId", stringSchema()),
                                entry("name", stringSchema()),
                                entry("parentGroupId", nullableString()),
                                entry("removed", booleanSchema()),
                                entry("parameterId", stringSchema()),
                                entry("parameterIdA", stringSchema()),
                                entry("parameterIdB", stringSchema()),
                                entry("combined", booleanSchema()),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_COLOR,
                                        nullableObject(McpLabelStyleSupport.labelColorOutputSchema())),
                                entry(
                                        McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                        nullableObject(McpLabelStyleSupport.labelTextColorOutputSchema())),
                                entry("outcome", writeSuccessOutcome()),
                                entry("retryable", constant(false))),
                        List.of("outcome", "retryable"))));
    }

    private static Map<String, Object> parameterReadbackWarning(final String identity) {
        final Map<String, Object> identitySchema =
                "parameterIds".equals(identity) ? array(stringSchema()) : stringSchema();
        return object(
                properties(
                        entry(identity, identitySchema),
                        entry("outcome", enumSchema(List.of("APPLIED_WITH_READBACK_WARNING"))),
                        entry("retryable", constant(false)),
                        entry("readbackWarning", error()),
                        entry("diagnosticId", stringSchema())),
                List.of(identity, "outcome", "retryable", "readbackWarning", "diagnosticId"));
    }

    private static Map<String, Object> bindingOperationResult() {
        return operationResult(bindingWriteSuccess());
    }

    private static Map<String, Object> bindingWriteSuccess() {
        return object(
                properties(
                        entry("outcome", enumSchema(List.of("APPLIED", "APPLIED_WITH_READBACK_WARNING"))),
                        entry("retryable", constant(false)),
                        entry("canonicalPointIds", nullableArray(stringSchema())),
                        entry("scope", enumSchema(List.of("all_target_bindings"))),
                        entry("affectedParameterIds", array(stringSchema())),
                        entry("affectedBindings", array(binding())),
                        entry("parameterId", stringSchema()),
                        entry("sourceParameterId", stringSchema()),
                        entry("targetParameterId", stringSchema()),
                        entry("target", oneOf(bindingTarget(), bindingResults())),
                        entry("targets", array(bindingTarget())),
                        entry("bound", booleanSchema()),
                        entry("binding", nullableObject(binding())),
                        entry("bindings", array(bindingResult())),
                        entry("source", bindingResults()),
                        entry("readbackWarning", error()),
                        entry("diagnosticId", stringSchema())),
                List.of("outcome", "retryable", "canonicalPointIds"));
    }

    private static Map<String, Object> operationResult(final Map<String, Object> successResult) {
        return oneOf(
                object(
                        properties(
                                entry("index", nonNegativeInteger()),
                                entry("operation", stringSchema()),
                                entry("ok", constant(true)),
                                entry("result", successResult)),
                        List.of("index", "operation", "ok", "result")),
                object(
                        properties(
                                entry("index", nonNegativeInteger()),
                                entry("operation", nullableString()),
                                entry("ok", constant(false)),
                                entry("error", error())),
                        List.of("index", "operation", "ok", "error")));
    }

    private static Map<String, Object> parameter() {
        return object(
                properties(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("value", numberSchema()),
                        entry("minimumValue", numberSchema()),
                        entry("defaultValue", numberSchema()),
                        entry("maximumValue", numberSchema()),
                        entry("type", enumSchema(List.of("normal", "blend_shape"))),
                        entry("repeat", booleanSchema()),
                        entry("outcome", writeSuccessOutcome()),
                        entry("retryable", constant(false)),
                        entry("readbackWarning", error()),
                        entry("diagnosticId", stringSchema())),
                List.of("id", "name", "value", "minimumValue", "defaultValue", "maximumValue", "type", "repeat"));
    }

    private static Map<String, Object> bindingResult() {
        return object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("target", bindingTarget()),
                        entry("bound", booleanSchema()),
                        entry("binding", nullableObject(binding()))),
                List.of("parameterId", "target", "bound", "binding"));
    }

    private static Map<String, Object> bindingResults() {
        return object(
                properties(entry("parameterId", stringSchema()), entry("bindings", array(bindingResult()))),
                List.of("parameterId", "bindings"));
    }

    private static Map<String, Object> binding() {
        return object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("target", bindingTarget()),
                        entry("family", enumSchema(List.of("keyform_grid", "blend_shape"))),
                        entry("points", array(bindingPoint()))),
                List.of("parameterId", "target", "family", "points"));
    }

    private static Map<String, Object> bindingTarget() {
        return object(
                properties(
                        entry("type", enumSchema(List.of("art_mesh", "warp_deformer", "rotation_deformer"))),
                        entry("id", stringSchema())),
                List.of("type", "id"));
    }

    private static Map<String, Object> bindingPoint() {
        return object(properties(entry("id", stringSchema()), entry("value", numberSchema())), List.of("id", "value"));
    }

    private static Map<String, Object> historySnapshot() {
        return object(
                properties(
                        entry("availability", enumSchema(List.of("AVAILABLE", "UNAVAILABLE"))),
                        entry("generation", nonNegativeInteger()),
                        entry("revision", nonNegativeInteger()),
                        entry("position", nonNegativeInteger()),
                        entry("entries", array(reference(HISTORY_ENTRY))),
                        entry("canUndo", booleanSchema()),
                        entry("canRedo", booleanSchema())),
                List.of("availability", "generation", "revision", "position", "entries", "canUndo", "canRedo"));
    }

    private static Map<String, Object> historyEntry() {
        return object(
                properties(
                        entry("index", nonNegativeInteger()),
                        entry("label", stringSchema()),
                        entry("significant", booleanSchema()),
                        entry("detailLevel", historyDetailLevel()),
                        entry("entryId", nullableString()),
                        entry("transactionId", nullableString()),
                        entry("action", nullableObject(historyAction())),
                        entry("detail", reference(HISTORY_DETAIL))),
                List.of(
                        "index",
                        "label",
                        "significant",
                        "detailLevel",
                        "entryId",
                        "transactionId",
                        "action",
                        "detail"));
    }

    private static Map<String, Object> historyAction() {
        return object(
                properties(
                        entry("kind", enumSchema(List.of("SET_PARAMETER_VALUE", "UNKNOWN"))),
                        entry("targetType", stringSchema()),
                        entry("targetId", stringSchema()),
                        entry("property", stringSchema()),
                        entry("before", nullableString()),
                        entry("after", nullableString()),
                        entry("detailLevel", enumSchema(List.of("FULL", "PARTIAL")))),
                List.of("kind", "targetType", "targetId", "property", "before", "after", "detailLevel"));
    }

    /**
     * Recursive history detail. The child members address shared definitions, so the advertised tree
     * stays recursive through {@code group.children} without the four-level inline unrolling that
     * dominated {@code tools/list}.
     */
    private static Map<String, Object> historyDetail() {
        return object(
                properties(
                        entry("summary", nonEmptyString()),
                        entry("detailLevel", historyDetailLevel()),
                        entry("origin", reference(HISTORY_ORIGIN)),
                        entry("targets", boundedArray(reference(HISTORY_TARGET), HISTORY_CHILD_LIMIT)),
                        entry("changes", boundedArray(reference(HISTORY_CHANGE), HISTORY_CHILD_LIMIT)),
                        entry("group", nullable(reference(HISTORY_GROUP))),
                        entry("degradationCode", nullableString())),
                List.of("summary", "detailLevel", "origin", "targets", "changes", "group", "degradationCode"));
    }

    private static Map<String, Object> historyDetailLevel() {
        return enumSchema(List.of("FULL", "PARTIAL", "LABEL_ONLY"));
    }

    private static Map<String, Object> historyOrigin() {
        return object(
                properties(
                        entry("kind", enumSchema(List.of("TURBOISM", "HOST_UNATTRIBUTED"))),
                        entry("producerId", nullableString()),
                        entry("operationId", nullableString())),
                List.of("kind", "producerId", "operationId"));
    }

    private static Map<String, Object> historyTarget() {
        return object(
                properties(
                        entry("type", nonEmptyString()),
                        entry("id", nullableString()),
                        entry("displayName", nullableString())),
                List.of("type", "id", "displayName"));
    }

    private static Map<String, Object> historyChange() {
        return object(
                properties(
                        entry("operation", enumSchema(List.of("SET", "ADD", "REMOVE", "MOVE", "UNKNOWN"))),
                        entry("targetIndex", nullableNonNegativeInteger()),
                        entry("property", nullableString()),
                        entry("before", nullableString()),
                        entry("after", nullableString()),
                        entry("context", reference(HISTORY_EDIT_CONTEXT)),
                        entry("relation", nullableObject(historyRelationChange()))),
                List.of("operation", "targetIndex", "property", "before", "after", "context", "relation"));
    }

    private static Map<String, Object> historyRelationChange() {
        return object(
                properties(
                        entry("kind", enumSchema(List.of("PART_MEMBERSHIP", "DEFORMER_PARENT"))),
                        entry("before", historyRelationEndpoint()),
                        entry("after", historyRelationEndpoint())),
                List.of("kind", "before", "after"));
    }

    private static Map<String, Object> historyRelationEndpoint() {
        return object(
                properties(
                        entry("state", enumSchema(List.of("TARGET", "ROOT", "UNKNOWN"))),
                        entry("target", nullable(reference(HISTORY_TARGET)))),
                List.of("state", "target"));
    }

    private static Map<String, Object> historyEditContext() {
        return object(
                properties(
                        entry("kind", enumSchema(List.of("OBJECT", "DEFAULT_FORM", "KEYFORM", "DOCUMENT", "UNKNOWN"))),
                        entry("formId", nullableString()),
                        entry(
                                "coordinates",
                                boundedArray(reference(HISTORY_PARAMETER_COORDINATE), HISTORY_CHILD_LIMIT))),
                List.of("kind", "formId", "coordinates"));
    }

    private static Map<String, Object> historyParameterCoordinate() {
        return object(
                properties(entry("parameter", reference(HISTORY_TARGET)), entry("value", nonEmptyString())),
                List.of("parameter", "value"));
    }

    private static Map<String, Object> historyGroup() {
        return object(
                properties(
                        entry("groupId", nullableString()),
                        entry("children", boundedArray(reference(HISTORY_DETAIL), HISTORY_CHILD_LIMIT)),
                        entry("observedChildCount", nonNegativeInteger()),
                        entry("truncated", booleanSchema())),
                List.of("groupId", "observedChildCount", "children", "truncated"));
    }

    /** Every history definition, advertised once at the schema root. */
    private static Map<String, Object> historyDefinitions() {
        return linked(
                entry(HISTORY_SNAPSHOT, historySnapshot()),
                entry(HISTORY_ENTRY, historyEntry()),
                entry(HISTORY_DETAIL, historyDetail()),
                entry(HISTORY_ORIGIN, historyOrigin()),
                entry(HISTORY_TARGET, historyTarget()),
                entry(HISTORY_CHANGE, historyChange()),
                entry(HISTORY_EDIT_CONTEXT, historyEditContext()),
                entry(HISTORY_GROUP, historyGroup()),
                entry(HISTORY_PARAMETER_COORDINATE, historyParameterCoordinate()));
    }

    private static Map<String, Object> historyEnvelope(final Map<String, Object> payload) {
        return linked(
                entry("$schema", DRAFT),
                entry("type", "object"),
                entry("oneOf", List.of(payload, failure())),
                entry("$defs", historyDefinitions()));
    }

    /** Pointer into the shared definitions of the enclosing schema document. */
    private static Map<String, Object> reference(final String definition) {
        return Map.of("$ref", DEFINITIONS_POINTER + definition);
    }

    private static Map<String, Object> successOrFailure(final Map<String, Object> success) {
        return linked(entry("$schema", DRAFT), entry("type", "object"), entry("oneOf", List.of(success, failure())));
    }

    private static Map<String, Object> failure() {
        return object(properties(entry("ok", constant(false)), entry("error", error())), List.of("ok", "error"));
    }

    private static Map<String, Object> error() {
        return object(
                properties(
                        entry("code", stringSchema()),
                        entry("message", stringSchema()),
                        entry("details", stringSchema()),
                        entry("outcome", enumSchema(List.of("NOT_APPLIED", "ROLLED_BACK", "OUTCOME_UNKNOWN"))),
                        entry("retryable", constant(false)),
                        entry("canonicalPointIds", nullableArray(stringSchema())),
                        entry("diagnosticId", stringSchema())),
                List.of("code", "message"));
    }

    private static Map<String, Object> nullableObject(final Map<String, Object> object) {
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>(object);
        result.put("type", List.of("object", "null"));
        return result;
    }

    /** Array schema that also admits JSON {@code null}. */
    private static Map<String, Object> nullableArray(final Map<String, Object> items) {
        return linked(entry("type", List.of("array", "null")), entry("items", items));
    }
}
