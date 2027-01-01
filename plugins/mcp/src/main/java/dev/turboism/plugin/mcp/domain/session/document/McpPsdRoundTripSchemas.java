package dev.turboism.plugin.mcp.domain.session.document;

import static dev.turboism.plugin.mcp.domain.session.document.McpPsdRoundTripDomain.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.array;
import static dev.turboism.plugin.mcp.support.McpSchemas.constant;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.enumSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.object;

import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import java.util.List;
import java.util.Map;

/** Tool schemas extracted from {@link McpPsdRoundTripDomain}. */
public final class McpPsdRoundTripSchemas {
    private McpPsdRoundTripSchemas() {}

    private static Map<String, Object> idSchema() {
        return linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", MAX_ID_LENGTH));
    }

    static Map<String, Object> exportDefinition() {
        final Map<String, Object> ok = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant("export")),
                        entry("jobId", idSchema()),
                        entry("rawImageId", idSchema()),
                        entry(
                                "status",
                                enumSchema(List.of(
                                        "RUNNING", "EXPORTED", "UNAVAILABLE", "STALE_TARGET", "REJECTED", "FAILED"))),
                        entry("handleId", idSchema()),
                        entry("revisionId", idSchema()),
                        entry("diagnostic", linked(entry("type", "string")))),
                List.of("ok", "operation", "jobId", "rawImageId", "status"));
        return linked(
                entry("name", EXPORT),
                entry("title", "Export raw image as PSD edit handle"),
                entry(
                        "description",
                        "Starts a session-scoped async PSD export for one raw image and returns an opaque jobId "
                                + "(and opaque handleId/revisionId once ready). Never accepts or returns filesystem paths."),
                entry(
                        "inputSchema",
                        object(
                                linked(
                                        entry("expectedState", McpExpectedState.schema()),
                                        entry("rawImageId", idSchema())),
                                List.of("expectedState", "rawImageId"))),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry("oneOf", List.of(ok, McpPsdRoundTripDiagnostics.failureOutputSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }

    static Map<String, Object> statusDefinition() {
        final Map<String, Object> jobOk = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant("status")),
                        entry("kind", constant("job")),
                        entry("jobId", idSchema()),
                        entry("jobType", enumSchema(List.of("export", "replace"))),
                        entry("rawImageId", idSchema()),
                        entry(
                                "status",
                                enumSchema(List.of(
                                        "RUNNING",
                                        "EXPORTED",
                                        "APPLIED",
                                        "UNAVAILABLE",
                                        "STALE_TARGET",
                                        "REJECTED",
                                        "FAILED",
                                        "PARTIAL_FAILURE"))),
                        entry("handleId", idSchema()),
                        entry("revisionId", idSchema()),
                        entry("latestRevisionId", idSchema()),
                        entry("revisions", array(McpPsdRoundTripDiagnostics.revisionSummarySchema(idSchema()))),
                        entry("beforeRawImageId", idSchema()),
                        entry("afterRawImageId", idSchema()),
                        entry("consumedRevisionId", idSchema()),
                        entry("layerDiff", McpPsdRoundTripDiagnostics.layerDiffSchema(idSchema())),
                        entry("meshCoverageSummary", McpPsdRoundTripDiagnostics.meshCoverageSummarySchema(idSchema())),
                        entry("diagnostic", linked(entry("type", "string")))),
                List.of("ok", "operation", "kind", "jobId", "jobType", "rawImageId", "status"));
        final Map<String, Object> handleOk = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant("status")),
                        entry("kind", constant("handle")),
                        entry("handleId", idSchema()),
                        entry("rawImageId", idSchema()),
                        entry("active", linked(entry("type", "boolean"))),
                        entry("latestRevisionId", idSchema()),
                        entry("revisions", array(McpPsdRoundTripDiagnostics.revisionSummarySchema(idSchema())))),
                List.of(
                        "ok",
                        "operation",
                        "kind",
                        "handleId",
                        "rawImageId",
                        "active",
                        "latestRevisionId",
                        "revisions"));
        return linked(
                entry("name", STATUS),
                entry("title", "Read PSD round-trip job or handle status"),
                entry(
                        "description",
                        "Inspects a session-owned PSD export/replace job by jobId or an active PSD handle and its "
                                + "observed save revisions by handleId. Never returns filesystem paths."),
                entry(
                        "inputSchema",
                        object(
                                linked(
                                        entry("jobId", idSchema()),
                                        entry("handleId", idSchema()),
                                        entry(McpJobAwait.PARAM, McpJobAwait.schemaProperty())),
                                List.of())),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry(
                                        "oneOf",
                                        List.of(jobOk, handleOk, McpPsdRoundTripDiagnostics.failureOutputSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    static Map<String, Object> replaceDefinition() {
        final Map<String, Object> ok = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant("replace")),
                        entry("jobId", idSchema()),
                        entry("rawImageId", idSchema()),
                        entry("handleId", idSchema()),
                        entry("revisionId", idSchema()),
                        entry(
                                "status",
                                enumSchema(List.of(
                                        "RUNNING",
                                        "APPLIED",
                                        "UNAVAILABLE",
                                        "STALE_TARGET",
                                        "REJECTED",
                                        "FAILED",
                                        "PARTIAL_FAILURE"))),
                        entry("beforeRawImageId", idSchema()),
                        entry("afterRawImageId", idSchema()),
                        entry("consumedRevisionId", idSchema()),
                        entry("layerDiff", McpPsdRoundTripDiagnostics.layerDiffSchema(idSchema())),
                        entry("meshCoverageSummary", McpPsdRoundTripDiagnostics.meshCoverageSummarySchema(idSchema())),
                        entry("diagnostic", linked(entry("type", "string")))),
                List.of("ok", "operation", "jobId", "rawImageId", "handleId", "revisionId", "status"));
        return linked(
                entry("name", REPLACE),
                entry("title", "Replace raw image from PSD edit handle"),
                entry(
                        "description",
                        "Starts a session-scoped async PSD replacement using an opaque session-owned handleId and "
                                + "revisionId. Validates expectedState before dispatching. Never accepts filesystem paths."),
                entry(
                        "inputSchema",
                        object(
                                linked(
                                        entry("expectedState", McpExpectedState.schema()),
                                        entry("rawImageId", idSchema()),
                                        entry("handleId", idSchema()),
                                        entry("revisionId", idSchema())),
                                List.of("expectedState", "rawImageId", "handleId", "revisionId"))),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry("oneOf", List.of(ok, McpPsdRoundTripDiagnostics.failureOutputSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", true),
                                entry("idempotentHint", false))));
    }

    static Map<String, Object> releaseDefinition() {
        return McpPsdRoundTripDiagnostics.releaseDefinition(RELEASE, idSchema());
    }
}
