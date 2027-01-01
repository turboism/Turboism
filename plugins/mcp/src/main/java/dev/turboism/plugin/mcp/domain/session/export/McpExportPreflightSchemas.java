package dev.turboism.plugin.mcp.domain.session.export;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.sdk.cubism.export.RuntimeExportPreflightOptions;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStage;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON schemas for the zero-side-effect {@code turboism.export.preflight} MCP tool. */
public final class McpExportPreflightSchemas {

    private static final List<String> STAGE_IDS = Arrays.stream(RuntimeExportPreflightStage.values())
            .map(RuntimeExportPreflightStage::id)
            .toList();
    private static final List<String> TARGET_FORMATS =
            List.of("V3_00_00", "V3_03_00", "V4_00_00", "V4_02_00", "V5_00_00", "V5_03_00");

    private McpExportPreflightSchemas() {}

    /**
     * Handles definition.
     *
     * @return result of definition
     */
    public static Map<String, Object> definition() {
        final var input = new LinkedHashMap<String, Object>();
        input.put("targetFormat", Map.of("enum", TARGET_FORMATS));
        input.put("stages", array(Map.of("enum", STAGE_IDS), 0, STAGE_IDS.size()));
        input.put("maxFindings", integer(1, RuntimeExportPreflightOptions.MAX_FINDINGS_LIMIT));
        input.put("maxTotalTexturePixels", integer(1, 134_217_728));
        input.put("maxTextureDimension", integer(1, 16_384));
        input.put("runInMemoryMocTrial", Map.of("type", "boolean"));
        input.put("sceneGuid", text(256));
        input.put("includePhysics", Map.of("type", "boolean"));
        input.put("includeExpressions", Map.of("type", "boolean"));
        input.put("includePose", Map.of("type", "boolean"));
        input.put("includeUserData", Map.of("type", "boolean"));
        input.put("includeHitAreas", Map.of("type", "boolean"));
        input.put("includeDisplayInfo", Map.of("type", "boolean"));
        input.put("checkLoopContinuity", Map.of("type", "boolean"));

        final var stageSummary = object(Map.of(
                "stage", Map.of("enum", STAGE_IDS),
                "status", Map.of("enum", List.of("passed", "blocked", "skipped")),
                "issueCount", integer(0, 100_000),
                "errorCount", integer(0, 100_000),
                "warningCount", integer(0, 100_000),
                "infoCount", integer(0, 100_000),
                "summary", text(1024)));

        final var issue = new LinkedHashMap<String, Object>();
        issue.put("stage", Map.of("enum", STAGE_IDS));
        issue.put("objectId", text(256));
        issue.put("objectKind", text(64));
        issue.put("objectName", text(256));
        issue.put("code", text(128));
        issue.put("severity", Map.of("enum", List.of("error", "warning", "info")));
        issue.put("message", text(2048));
        issue.put("suggestion", text(2048));
        issue.put("relatedIds", array(text(256), 0, 32));

        final var fidelityLoss = new LinkedHashMap<String, Object>();
        fidelityLoss.put("stage", Map.of("enum", STAGE_IDS));
        fidelityLoss.put("objectId", text(256));
        fidelityLoss.put("objectKind", text(64));
        fidelityLoss.put("objectName", text(256));
        fidelityLoss.put("feature", text(128));
        fidelityLoss.put("requiredFormat", Map.of("enum", TARGET_FORMATS));
        fidelityLoss.put("targetFormat", Map.of("enum", TARGET_FORMATS));
        fidelityLoss.put("handling", Map.of("enum", List.of("baked", "approximated", "dropped")));
        fidelityLoss.put("note", text(2048));
        fidelityLoss.put("suggestion", text(2048));

        final var successProps = new LinkedHashMap<String, Object>();
        successProps.put("ok", Map.of("const", true));
        successProps.put("decision", Map.of("enum", List.of("ready", "blocked")));
        successProps.put("targetFormat", Map.of("enum", TARGET_FORMATS));
        successProps.put("sourceSnapshotId", text(128));
        successProps.put("stages", array(stageSummary, 0, STAGE_IDS.size()));
        successProps.put("issues", array(object(issue), 0, RuntimeExportPreflightOptions.MAX_FINDINGS_LIMIT));
        successProps.put("totalIssueCount", integer(0, 100_000));
        successProps.put("errorCount", integer(0, 100_000));
        successProps.put("warningCount", integer(0, 100_000));
        successProps.put("truncated", Map.of("type", "boolean"));
        successProps.put("maxFindings", integer(1, RuntimeExportPreflightOptions.MAX_FINDINGS_LIMIT));
        successProps.put(
                "fidelityLosses", array(object(fidelityLoss), 0, RuntimeExportPreflightOptions.MAX_FINDINGS_LIMIT));
        successProps.put("fidelitySummary", fidelitySummarySchema());

        final Map<String, Object> success = object(successProps);

        return Map.of(
                "name",
                McpExportPreflightDomain.PREFLIGHT,
                "title",
                "Run runtime export preflight",
                "description",
                "Runs zero-side-effect multi-stage Cubism runtime export preflight across moc3, textures, motion3, exp3, pose3, userdata3, fade, cdi3, model3, and physics3 without mutating the model, creating Undo entries, writing files, or consuming file grants. Returns structured blocking errors, warnings, cross-version fidelity losses, per-stage summaries, and remediation suggestions.",
                "inputSchema",
                object(input, List.of()),
                "outputSchema",
                Map.of("oneOf", List.of(success, object(Map.of("ok", Map.of("const", false), "error", text(128))))),
                "annotations",
                Map.of(
                        "readOnlyHint", true,
                        "destructiveHint", false,
                        "idempotentHint", true,
                        "openWorldHint", false));
    }

    /**
     * Handles compact summary schema.
     *
     * @return result of compact summary schema
     */
    public static Map<String, Object> compactSummarySchema() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("decision", Map.of("enum", List.of("ready", "blocked")));
        props.put("targetFormat", Map.of("enum", TARGET_FORMATS));
        props.put("sourceSnapshotId", text(128));
        props.put("errorCount", integer(0, 100_000));
        props.put("warningCount", integer(0, 100_000));
        props.put("totalIssueCount", integer(0, 100_000));
        props.put("truncated", Map.of("type", "boolean"));
        props.put("blockingStages", array(Map.of("enum", STAGE_IDS), 0, STAGE_IDS.size()));
        props.put("fidelitySummary", fidelitySummarySchema());
        return object(props);
    }

    private static Map<String, Object> fidelitySummarySchema() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("lossless", Map.of("type", "boolean"));
        props.put("totalLossCount", integer(0, 100_000));
        props.put("bakedCount", integer(0, 100_000));
        props.put("approximatedCount", integer(0, 100_000));
        props.put("droppedCount", integer(0, 100_000));
        props.put("truncated", Map.of("type", "boolean"));
        return object(props);
    }

    static Map<String, Object> sourceState() {
        var fields = new LinkedHashMap<String, Object>();
        for (String key : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding"))
            fields.put(key, text(4096));
        for (String key : List.of("historyGeneration", "historyRevision"))
            fields.put(key, Map.of("type", "integer", "minimum", 0));
        return object(fields);
    }
}
