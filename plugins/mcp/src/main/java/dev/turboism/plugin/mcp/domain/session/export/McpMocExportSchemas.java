package dev.turboism.plugin.mcp.domain.session.export;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpMocPackage;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import java.util.*;

/** Cross-package type {@code McpMocExportSchemas}. */
public final class McpMocExportSchemas {
    static Map<String, Object> definition(String name) {
        boolean plan = name.equals(McpMocExportDomain.PLAN),
                execute = name.equals(McpMocExportDomain.EXECUTE),
                cancel = name.equals(McpMocExportDomain.CANCEL);
        var input = new LinkedHashMap<String, Object>();
        var requiredInput = new ArrayList<String>();
        input.put("operationId", text(128));
        requiredInput.add("operationId");
        if (plan || execute) {
            input.put("grantId", text(128));
            input.put("writePolicy", Map.of("const", "REPLACE_AUTHORIZED_FILE"));
            requiredInput.add("grantId");
            requiredInput.add("writePolicy");
        }
        if (plan) {
            input.put("documentId", text(4096));
            input.put("modelId", text(4096));
            input.put("settings", settings());
            input.put(
                    "budgets",
                    object(Map.of(
                            "maxMocBytes",
                            integer(64, McpMocPackage.MAX_MOC),
                            "maxArchiveBytes",
                            integer(1, McpMocPackage.MAX_ARCHIVE),
                            "maxTotalPixels",
                            integer(1, McpMocPackage.MAX_PIXELS))));
            input.put("includePhysics", Map.of("type", "boolean"));
            input.put("includePhysicsFps", Map.of("type", "boolean"));
            input.put("includeUserData", Map.of("type", "boolean"));
            input.put("includeHitAreas", Map.of("type", "boolean"));
            input.put("includePose", Map.of("type", "boolean"));
            input.put("poseFadeInTime", Map.of("type", "number", "minimum", 0.0, "maximum", 3600.0));
            input.put("poseGroups", array(array(posePart(), 1, 64), 0, 64));
            input.put("expressions", array(expression(), 0, 64));
            input.put("includePreflight", Map.of("type", "boolean"));
            input.put("failOnFidelityLoss", Map.of("type", "boolean"));
            input.put("maxAllowedFidelityHandling", enumSchema(List.of("none", "baked", "approximated", "dropped")));
            requiredInput.addAll(List.of("documentId", "modelId", "settings", "budgets"));
        }
        if (execute) {
            input.put("snapshotId", text(128));
            requiredInput.add("snapshotId");
        } else if (!plan && !cancel) {
            input.put(McpJobAwait.PARAM, McpJobAwait.schemaProperty());
        }
        Map<String, Object> success;
        if (plan) {
            final var planProps = new LinkedHashMap<String, Object>();
            planProps.put("ok", Map.of("const", true));
            planProps.put("snapshotId", text(128));
            planProps.put("sourceState", McpExportPreflightSchemas.sourceState());
            planProps.put("source", source());
            planProps.put("sourceHash", text(64));
            planProps.put("settings", settings());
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
            planProps.put("fullCharacterDelivery", Map.of("const", false));
            planProps.put("preflight", McpExportPreflightSchemas.compactSummarySchema());
            success = object(
                    planProps,
                    List.of(
                            "ok",
                            "snapshotId",
                            "sourceState",
                            "source",
                            "sourceHash",
                            "settings",
                            "executeRequest",
                            "writeAdmission",
                            "fullCharacterDelivery"));
        } else {
            var output = new LinkedHashMap<String, Object>();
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
                    "exportAdmitted", "writeAdmitted", "cancelRequested", "sourceStateVerified", "fileWriteConfirmed"))
                output.put(key, Map.of("type", "boolean"));
            for (String key : List.of(
                    "hostCancellationConfirmed", "fileReadbackVerified", "playerLoadVerified", "fullCharacterDelivery"))
                output.put(key, Map.of("const", false));
            output.put("sourceVerificationScope", Map.of("const", "HISTORY_AND_ATLAS_METADATA"));
            output.put("archiveBytes", nullable(integer(1, McpMocPackage.MAX_ARCHIVE)));
            output.put("archiveSha256", nullable(text(64)));
            output.put("manifest", nullable(manifest()));
            success = object(output);
        }
        return Map.of(
                "name",
                name,
                "title",
                plan
                        ? "Plan authorized MOC package"
                        : execute
                                ? "Export authorized MOC package"
                                : cancel ? "Request MOC export cancellation" : "Read MOC export result",
                "description",
                "Official MOC3 plus PNG atlas, normalized native model3.json (with optional HitAreas), optional physics3.json (includePhysics), cdi3.json (settings.includeArtMeshDisplayInfo), userdata3.json (includeUserData/settings.includeUserDataJson), pose3.json (includePose), expressions/<name>.exp3.json (expressions), and manifest ZIP. When settings.exportType is NIZIMA, emits a deterministic three-bundle archive containing export.zip (main textureScale), preview.zip (settings.nizimaPreviewTextureScale), original.zip (saved .cmo3), export-fidelity-report.json, and export-manifest.json (format MOC_NIZIMA_PACKAGE) using settings.nizimaModelName (default model); SDK mode remains unchanged (MOC_STATIC_PACKAGE). Plan reads bounded atlas metadata/history and Core inspection availability, normalizes explicit float export settings and optional targetFormat, validates saved .cmo3 availability and dual-resolution pixel budgets for NIZIMA, and retains a same-session immutable plan for 5 minutes (16 plans). No exporter/inspection/file/grant consumption or operation reservation during plan; writeAdmission NOT_CHECKED. Execute accepts exact issued executeRequest; repeats never re-export/write. One active job, 128 retained identities, no eviction. Source verification covers document/model/history and atlas id/name/order/dimensions/version/image-count only, not a full immutable geometry snapshot. Runtime exporter also guards native instance/texture membership; exact host/permission admission remains authoritative. Native output is capped by SDK allocations before client post-return budgets (64MiB MOC, 128MiB archive, 33554432 total texture pixels; per page 8192 and 16777216 pixels). Checks settings/texture count/index dimensions and Core MOC version/CONSISTENT before encoding; unknown/inconsistent/mismatched/unavailable fails closed. Generated paths only: SDK mode uses model.moc3, textures/texture_NN.png, optional model.cdi3.json, model.physics3.json, model.userdata3.json, model.pose3.json, expressions/<name>.exp3.json, model.model3.json, export-fidelity-report.json, export-manifest.json; NIZIMA mode uses export.zip, preview.zip, original.zip, export-fidelity-report.json, export-manifest.json. PNG preserves owned top-left ARGB; texture order is native MOC index order. Before write, recheck plan TTL/source/history and consume same-session one-use WRITE grant with exactly zip extension filter. Explicit REPLACE_AUTHORIZED_FILE permits atomic replacement of that user-selected target, not arbitrary paths. Pending SDK write retains lease/global slot until actual completion; no cancel of its stage. Cancel/close/disconnect only prevent write admission and never claim admitted native export or file write cancelled/rolled back. written=false is NOT_WRITTEN per SDK atomic contract; lost/exceptional completion is OUTCOME_UNKNOWN, never blind retry. WRITTEN records SDK atomic-write confirmation, not file reread, durable fsync/player loading/real-host acceptance. No binary/base64/file paths in results; only metadata/hash. Not transactionEligible or Undoable. Session/restart drops result access, not admitted filesystem effects.",
                "inputSchema",
                object(input, requiredInput),
                "outputSchema",
                Map.of("oneOf", List.of(success, object(Map.of("ok", Map.of("const", false), "error", text(128))))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        plan || name.equals(McpMocExportDomain.RESULT),
                        "destructiveHint",
                        execute,
                        "idempotentHint",
                        !plan,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> settings() {
        var fields = new LinkedHashMap<String, Object>();
        var required = new ArrayList<String>();
        for (String key : List.of("originX", "originY")) {
            fields.put(key, Map.of("type", "number", "minimum", -Float.MAX_VALUE, "maximum", Float.MAX_VALUE));
            required.add(key);
        }
        fields.put("pixelsPerUnit", Map.of("type", "number", "exclusiveMinimum", 0, "maximum", Float.MAX_VALUE));
        required.add("pixelsPerUnit");
        for (String key : List.of(
                "includeInvisibleParts",
                "includeSketchParts",
                "includeInvisibleMeshes",
                "includeInvisibleAliases",
                "extendEdgeColors")) {
            fields.put(key, Map.of("type", "boolean"));
            required.add(key);
        }
        fields.put("includeArtMeshDisplayInfo", Map.of("type", "boolean"));
        fields.put("includeArtMeshNamesInDisplayInfo", Map.of("type", "boolean"));
        fields.put("includeUserDataJson", Map.of("type", "boolean"));
        fields.put("includeHitAreas", Map.of("type", "boolean"));
        fields.put("includeTrackCursorJson", Map.of("type", "boolean"));
        fields.put("ignorePhysicsFps", Map.of("type", "boolean"));
        fields.put("textureScale", Map.of("type", "integer", "enum", List.of(1, 2, 4, 8, 16, 32, 64)));
        fields.put("exportType", enumSchema(List.of("SDK", "NIZIMA")));
        fields.put("nizimaModelName", text(128));
        fields.put("nizimaPreviewTextureScale", Map.of("type", "integer", "enum", List.of(1, 2, 4, 8, 16, 32, 64)));
        fields.put(
                "targetFormat",
                enumSchema(List.of("V3_00_00", "V3_03_00", "V4_00_00", "V4_02_00", "V5_00_00", "V5_03_00")));
        return object(fields, required);
    }

    private static Map<String, Object> expression() {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("name", text(64));
        fields.put("fadeInTime", Map.of("type", "number", "minimum", 0.0, "maximum", 3600.0));
        fields.put("fadeOutTime", Map.of("type", "number", "minimum", 0.0, "maximum", 3600.0));
        fields.put("parameters", array(expressionParameter(), 0, 256));
        return object(fields, List.of("name"));
    }

    private static Map<String, Object> expressionParameter() {
        return object(Map.of(
                "id",
                text(128),
                "value",
                Map.of("type", "number"),
                "blend",
                enumSchema(List.of("Add", "Multiply", "Overwrite"))));
    }

    private static Map<String, Object> posePart() {
        return object(Map.of("id", text(128), "link", array(text(128), 0, 64)), List.of("id"));
    }

    private static Map<String, Object> source() {
        return object(Map.of(
                "totalPixels",
                integer(1, McpMocPackage.MAX_PIXELS),
                "atlases",
                array(
                        object(Map.of(
                                "id",
                                text(4096),
                                "name",
                                text(128),
                                "width",
                                integer(1, 8192),
                                "height",
                                integer(1, 8192),
                                "atlasVersion",
                                Map.of("type", "integer"),
                                "modelImageCount",
                                integer(0, Integer.MAX_VALUE))),
                        1,
                        32)));
    }

    /**
     * Handles manifest.
     *
     * @return the result
     */
    public static Map<String, Object> manifest() {
        var artifact = object(Map.of(
                "path",
                text(128),
                "mimeType",
                text(64),
                "byteLength",
                integer(1, McpMocPackage.MAX_ARCHIVE),
                "sha256",
                text(64),
                "textureIndex",
                nullable(integer(0, 31)),
                "width",
                nullable(integer(1, 8192)),
                "height",
                nullable(integer(1, 8192))));
        var manifestProps = new LinkedHashMap<String, Object>();
        manifestProps.put("schemaVersion", Map.of("const", 1));
        manifestProps.put("format", enumSchema(List.of("MOC_STATIC_PACKAGE", "MOC_NIZIMA_PACKAGE")));
        manifestProps.put("sourceState", McpExportPreflightSchemas.sourceState());
        manifestProps.put("sourceHash", text(64));
        manifestProps.put("settings", settings());
        manifestProps.put("artifacts", array(artifact, 4, 106));
        manifestProps.put(
                "mocValidation",
                object(Map.of(
                        "version",
                        enumSchema(List.of("V3_0", "V3_3", "V4_0", "V4_2", "V5_0", "V5_3")),
                        "consistency",
                        Map.of("const", "CONSISTENT"))));
        manifestProps.put(
                "fidelitySummary",
                object(Map.of(
                        "lossless",
                        Map.of("type", "boolean"),
                        "totalLossCount",
                        integer(0, 100_000),
                        "bakedCount",
                        integer(0, 100_000),
                        "approximatedCount",
                        integer(0, 100_000),
                        "droppedCount",
                        integer(0, 100_000),
                        "reportPath",
                        Map.of("const", McpMocPackage.PATH_FIDELITY_REPORT))));
        manifestProps.put("fullCharacterDelivery", Map.of("const", false));
        manifestProps.put("omittedAssets", array(text(64), 2, 6));
        return object(manifestProps);
    }
}
