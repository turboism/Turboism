package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.session.export.McpExportPreflightSchemas;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON schemas for the authorized runtime animation asset export MCP tools. */
final class McpAnimationExportSchemas {

    public static final int MAX_ARCHIVE_BYTES = 32 * 1024 * 1024;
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
            input.put("includePreflight", Map.of("type", "boolean"));
            requiredInput.addAll(List.of("settings", "budgets"));
        }
        if (execute) {
            input.put("snapshotId", text(128));
            requiredInput.add("snapshotId");
        } else if (!plan && !cancel) {
            input.put(McpJobAwait.PARAM, McpJobAwait.schemaProperty());
        }
        final Map<String, Object> success;
        if (plan) {
            final var planProps = new LinkedHashMap<String, Object>();
            planProps.put("ok", Map.of("const", true));
            planProps.put("snapshotId", text(128));
            planProps.put("source", Map.of("type", "object"));
            planProps.put("sourceHash", text(64));
            planProps.put("settings", Map.of("type", "object"));
            planProps.put(
                    "executeRequest",
                    object(Map.of(
                            "operationId",
                            text(128),
                            "snapshotId",
                            text(128),
                            "grantId",
                            text(128),
                            "writePolicy",
                            Map.of("const", "REPLACE_AUTHORIZED_FILE"))));
            planProps.put("writeAdmission", Map.of("const", "NOT_CHECKED"));
            planProps.put("preflight", McpExportPreflightSchemas.compactSummarySchema());
            success = object(
                    planProps,
                    List.of(
                            "ok",
                            "snapshotId",
                            "source",
                            "sourceHash",
                            "settings",
                            "executeRequest",
                            "writeAdmission"));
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

    static Map<String, Object> mediaDefinition(final String name) {
        final boolean plan = name.equals(McpAnimationExportDomain.MEDIA_PLAN);
        final boolean execute = name.equals(McpAnimationExportDomain.MEDIA_EXECUTE);
        final boolean cancel = name.equals(McpAnimationExportDomain.MEDIA_CANCEL);
        final var input = new LinkedHashMap<String, Object>();
        final var requiredInput = new ArrayList<String>();
        input.put("operationId", text(128));
        requiredInput.add("operationId");
        if (plan || execute) {
            input.put("grantId", text(128));
            input.put("overwritePolicy", Map.of("enum", List.of("REJECT_EXISTING", "REPLACE_EXISTING")));
            requiredInput.add("grantId");
            requiredInput.add("overwritePolicy");
        }
        if (plan) {
            input.put("sceneGuid", text(256));
            input.put("mediaKind", Map.of("enum", List.of("VIDEO", "ANIMATED_GIF", "PNG_SEQUENCE")));
            input.put("options", mediaOptionsSchema());
            requiredInput.add("mediaKind");
        }
        if (execute) {
            input.put("snapshotId", text(128));
            requiredInput.add("snapshotId");
        } else if (!plan && !cancel) {
            input.put(McpJobAwait.PARAM, McpJobAwait.schemaProperty());
        }
        final Map<String, Object> success;
        if (plan) {
            final var exactLoopSchema = object(Map.of(
                    "enabled",
                    Map.of("const", true),
                    "loopStartFrame",
                    integer(0, Integer.MAX_VALUE),
                    "loopEndFrame",
                    integer(1, Integer.MAX_VALUE),
                    "exportStartFrame",
                    integer(0, Integer.MAX_VALUE),
                    "exportEndFrame",
                    integer(0, Integer.MAX_VALUE),
                    "sceneFps",
                    Map.of("type", "number"),
                    "exportFps",
                    Map.of("type", "number"),
                    "exportFrameCount",
                    integer(1, Integer.MAX_VALUE)));
            final var planProps = new LinkedHashMap<String, Object>();
            planProps.put("ok", Map.of("const", true));
            planProps.put("snapshotId", text(128));
            planProps.put("mediaKind", Map.of("enum", List.of("VIDEO", "ANIMATED_GIF", "PNG_SEQUENCE")));
            planProps.put("source", Map.of("type", "object"));
            planProps.put("sourceHash", text(64));
            planProps.put(
                    "executeRequest",
                    object(Map.of(
                            "operationId",
                            text(128),
                            "snapshotId",
                            text(128),
                            "grantId",
                            text(128),
                            "overwritePolicy",
                            Map.of("enum", List.of("REJECT_EXISTING", "REPLACE_EXISTING")))));
            planProps.put("writeAdmission", Map.of("const", "NOT_CHECKED"));
            planProps.put("exactLoop", exactLoopSchema);
            success = object(
                    planProps,
                    List.of(
                            "ok",
                            "snapshotId",
                            "mediaKind",
                            "source",
                            "sourceHash",
                            "executeRequest",
                            "writeAdmission"));
        } else {
            final var output = new LinkedHashMap<String, Object>();
            output.put("ok", Map.of("type", "boolean"));
            output.put("operationId", text(128));
            output.put("phase", Map.of("enum", List.of("QUEUED", "WRITE_PENDING", "WRITING", "TERMINAL")));
            output.put(
                    "outcome",
                    Map.of("enum", List.of("RUNNING", "CANCELLED", "NOT_WRITTEN", "WRITTEN", "OUTCOME_UNKNOWN")));
            output.put("code", text(128));
            output.put("nativeStatus", nullable(text(64)));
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
            success = object(output);
        }
        final var errorProps = new LinkedHashMap<String, Object>();
        errorProps.put("ok", Map.of("const", false));
        errorProps.put("error", text(128));
        errorProps.put("details", Map.of("type", "object"));
        return Map.of(
                "name",
                name,
                "title",
                plan
                        ? "Plan authorized scene media export"
                        : execute
                                ? "Export active scene as video, animated GIF, or PNG sequence"
                                : cancel ? "Request scene media export cancellation" : "Read scene media export result",
                "description",
                "Plans, executes, polls, or cancels native Cubism animation scene media exports (video, animated GIF, or PNG sequence) using a same-session WRITE grant. Set options.exactLoop=true for half-open [loopStartFrame, loopEndFrame) seamless loop export trimming.",
                "inputSchema",
                object(input, requiredInput),
                "outputSchema",
                Map.of("oneOf", List.of(success, object(errorProps, List.of("ok", "error")))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        plan || name.equals(McpAnimationExportDomain.MEDIA_RESULT),
                        "destructiveHint",
                        execute,
                        "idempotentHint",
                        !plan,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> mediaOptionsSchema() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("width", integer(0, Integer.MAX_VALUE));
        props.put("height", integer(0, Integer.MAX_VALUE));
        props.put("fps", Map.of("type", "number", "minimum", 0));
        props.put("startFrame", integer(0, Integer.MAX_VALUE));
        props.put("endFrame", integer(0, Integer.MAX_VALUE));
        props.put("transparentBackground", Map.of("type", "boolean"));
        props.put("quality", integer(1, 100));
        props.put("includeAudio", Map.of("type", "boolean"));
        props.put("format", Map.of("enum", List.of("MP4", "MOV", "WEBM")));
        props.put("loop", Map.of("type", "boolean"));
        props.put("colorCount", integer(2, 256));
        props.put("dither", Map.of("type", "boolean"));
        props.put("supersampling", Map.of("type", "boolean"));
        props.put("frameOptimization", Map.of("type", "boolean"));
        props.put("applyPhysicsAndMotionSync", Map.of("type", "boolean"));
        props.put("zeroPadDigits", integer(1, 8));
        props.put("exactLoop", Map.of("type", "boolean"));
        props.put("loopStartFrame", integer(0, Integer.MAX_VALUE));
        props.put("loopEndFrame", integer(1, Integer.MAX_VALUE));
        return object(props, List.of());
    }

    static Map<String, Object> collectedDefinition(final String name) {
        final boolean plan = name.equals(McpAnimationExportDomain.COLLECTED_PLAN);
        final boolean execute = name.equals(McpAnimationExportDomain.COLLECTED_EXECUTE);
        final boolean cancel = name.equals(McpAnimationExportDomain.COLLECTED_CANCEL);
        final var input = new LinkedHashMap<String, Object>();
        final var requiredInput = new ArrayList<String>();
        input.put("operationId", text(128));
        requiredInput.add("operationId");
        if (plan || execute) {
            input.put("grantId", text(128));
            input.put("overwritePolicy", Map.of("enum", List.of("REJECT_EXISTING", "REPLACE_EXISTING")));
            requiredInput.add("grantId");
            requiredInput.add("overwritePolicy");
        }
        if (plan) {
            input.put("format", Map.of("enum", List.of("DIRECTORY", "ZIP")));
            input.put("options", collectedOptionsSchema());
            requiredInput.add("format");
        }
        if (execute) {
            input.put("snapshotId", text(128));
            requiredInput.add("snapshotId");
        } else if (!plan && !cancel) {
            input.put(McpJobAwait.PARAM, McpJobAwait.schemaProperty());
        }
        final Map<String, Object> success;
        if (plan) {
            success = object(Map.of(
                    "ok",
                    Map.of("const", true),
                    "snapshotId",
                    text(128),
                    "format",
                    Map.of("enum", List.of("DIRECTORY", "ZIP")),
                    "source",
                    Map.of("type", "object"),
                    "sourceHash",
                    text(64),
                    "executeRequest",
                    object(Map.of(
                            "operationId",
                            text(128),
                            "snapshotId",
                            text(128),
                            "grantId",
                            text(128),
                            "overwritePolicy",
                            Map.of("enum", List.of("REJECT_EXISTING", "REPLACE_EXISTING")))),
                    "writeAdmission",
                    Map.of("const", "NOT_CHECKED")));
        } else {
            final var output = new LinkedHashMap<String, Object>();
            output.put("ok", Map.of("type", "boolean"));
            output.put("operationId", text(128));
            output.put("phase", Map.of("enum", List.of("QUEUED", "WRITE_PENDING", "WRITING", "TERMINAL")));
            output.put(
                    "outcome",
                    Map.of("enum", List.of("RUNNING", "CANCELLED", "NOT_WRITTEN", "WRITTEN", "OUTCOME_UNKNOWN")));
            output.put("code", text(128));
            output.put("nativeStatus", nullable(text(64)));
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
            output.put("resourceSummary", nullable(Map.of("type", "object")));
            success = object(output);
        }
        return Map.of(
                "name",
                name,
                "title",
                plan
                        ? "Plan dialog-free collected animation export"
                        : execute
                                ? "Execute dialog-free collected animation export"
                                : cancel
                                        ? "Request collected animation export cancellation"
                                        : "Read collected animation export result",
                "description",
                "Plans, executes, awaits, or cancels dialog-free collected animation export (self-contained directory package or deterministic ZIP archive) using a same-session WRITE grant.",
                "inputSchema",
                object(input, requiredInput),
                "outputSchema",
                Map.of("oneOf", List.of(success, object(Map.of("ok", Map.of("const", false), "error", text(128))))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        plan || name.equals(McpAnimationExportDomain.COLLECTED_RESULT),
                        "destructiveHint",
                        execute,
                        "idempotentHint",
                        !plan,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> collectedOptionsSchema() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("includeUnusedResources", Map.of("type", "boolean"));
        props.put("failOnMissingResources", Map.of("type", "boolean"));
        return object(props, List.of());
    }
}
