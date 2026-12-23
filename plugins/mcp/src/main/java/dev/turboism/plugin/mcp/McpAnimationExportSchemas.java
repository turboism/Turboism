package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON schemas for the authorized runtime animation asset export MCP tools. */
final class McpAnimationExportSchemas {

    static final int MAX_ARCHIVE_BYTES = 32 * 1024 * 1024;
    private static final List<String> ASSET_KINDS = List.of("MOTION3", "EXP3", "POSE3", "FADE", "USERDATA3");
    private static final List<String> EXP3_BLENDS = List.of("Add", "Multiply", "Overwrite");

    private McpAnimationExportSchemas() {}

    static Map<String, Object> definition(final String name) {
        final boolean plan = name.equals(McpAnimationExportDomain.PLAN);
        final boolean execute = name.equals(McpAnimationExportDomain.EXECUTE);
        final boolean cancel = name.equals(McpAnimationExportDomain.CANCEL);
        final var input = new LinkedHashMap<String, Object>();
        final var requiredInput = new ArrayList<String>();
        input.put("operationId", text(128));
        requiredInput.add("operationId");
        if (plan || execute) {
            input.put("grantId", text(128));
            input.put("writePolicy", Map.of("const", "REPLACE_AUTHORIZED_FILE"));
            requiredInput.add("grantId");
            requiredInput.add("writePolicy");
        }
        if (plan) {
            input.put("sceneGuid", text(256));
            input.put("settings", settingsSchema());
            input.put("budgets", object(Map.of("maxArchiveBytes", integer(256, MAX_ARCHIVE_BYTES))));
            requiredInput.addAll(List.of("settings", "budgets"));
        }
        if (execute) {
            input.put("snapshotId", text(128));
            requiredInput.add("snapshotId");
        }
        final Map<String, Object> success;
        if (plan) {
            success = object(Map.of(
                    "ok",
                    Map.of("const", true),
                    "snapshotId",
                    text(128),
                    "source",
                    Map.of("type", "object"),
                    "sourceHash",
                    text(64),
                    "settings",
                    Map.of("type", "object"),
                    "executeRequest",
                    object(Map.of(
                            "operationId",
                            text(128),
                            "snapshotId",
                            text(128),
                            "grantId",
                            text(128),
                            "writePolicy",
                            Map.of("const", "REPLACE_AUTHORIZED_FILE"))),
                    "writeAdmission",
                    Map.of("const", "NOT_CHECKED")));
        } else {
            final var output = new LinkedHashMap<String, Object>();
            output.put("ok", Map.of("type", "boolean"));
            output.put("operationId", text(128));
            output.put(
                    "phase",
                    Map.of("enum", List.of("QUEUED", "EXPORTING", "ENCODING", "WRITE_PENDING", "WRITING", "TERMINAL")));
            output.put(
                    "outcome",
                    Map.of("enum", List.of("RUNNING", "CANCELLED", "NOT_WRITTEN", "WRITTEN", "OUTCOME_UNKNOWN")));
            output.put("code", text(128));
            output.put("startedAt", text(64));
            output.put("completedAt", nullable(text(64)));
            for (String key : List.of(
                    "exportAdmitted",
                    "writeAdmitted",
                    "cancelRequested",
                    "sourceStateVerified",
                    "fileWriteConfirmed")) {
                output.put(key, Map.of("type", "boolean"));
            }
            output.put("archiveBytes", nullable(integer(1, MAX_ARCHIVE_BYTES)));
            output.put("archiveSha256", nullable(text(64)));
            output.put("manifest", nullable(Map.of("type", "object")));
            success = object(output);
        }
        return Map.of(
                "name",
                name,
                "title",
                plan
                        ? "Plan authorized runtime animation export"
                        : execute
                                ? "Export authorized runtime animation package"
                                : cancel
                                        ? "Request runtime animation export cancellation"
                                        : "Read runtime animation export result",
                "description",
                "Exports validated Cubism runtime animation assets (.motion3.json, .exp3.json, .pose3.json, .fade.json, .userdata3.json) and export-manifest.json as a bounded deterministic ZIP to a same-session authorized WRITE grant using atomic bounded writes.",
                "inputSchema",
                object(input, requiredInput),
                "outputSchema",
                Map.of("oneOf", List.of(success, object(Map.of("ok", Map.of("const", false), "error", text(128))))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        plan || name.equals(McpAnimationExportDomain.RESULT),
                        "destructiveHint",
                        execute,
                        "idempotentHint",
                        !plan,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> settingsSchema() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("baseName", text(128));
        props.put("kinds", Map.of("type", "array", "items", Map.of("enum", ASSET_KINDS), "minItems", 1));
        props.put("fadeInTime", Map.of("type", "number"));
        props.put("fadeOutTime", Map.of("type", "number"));
        props.put("areBeziersRestricted", Map.of("type", "boolean"));
        props.put("parameterFadeInTimes", Map.of("type", "object", "additionalProperties", Map.of("type", "number")));
        props.put("parameterFadeOutTimes", Map.of("type", "object", "additionalProperties", Map.of("type", "number")));
        props.put(
                "motionUserData",
                Map.of(
                        "type",
                        "array",
                        "items",
                        object(
                                Map.of("time", Map.of("type", "number"), "value", text(4096)),
                                List.of("time", "value"))));
        props.put(
                "expressionParameters",
                Map.of(
                        "type",
                        "array",
                        "items",
                        object(
                                Map.of(
                                        "id",
                                        text(256),
                                        "value",
                                        Map.of("type", "number"),
                                        "blend",
                                        Map.of("enum", EXP3_BLENDS)),
                                List.of("id", "value", "blend"))));
        props.put(
                "poseGroups",
                Map.of(
                        "type",
                        "array",
                        "items",
                        Map.of(
                                "type",
                                "array",
                                "items",
                                object(
                                        Map.of("id", text(256), "link", Map.of("type", "array", "items", text(256))),
                                        List.of("id", "link")))));
        props.put(
                "userData",
                Map.of(
                        "type",
                        "array",
                        "items",
                        object(
                                Map.of("target", text(128), "id", text(256), "value", text(4096)),
                                List.of("target", "id", "value"))));
        return object(props, List.of("baseName", "kinds"));
    }
}
