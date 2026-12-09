package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.*;

/** Closed wire contracts; native atlas targets never leave the server. */
final class McpAtlasSchemas {
    static Map<String, Object> definition(String name) {
        if (name.equals(McpAtlasDomain.WINDOW)) {
            return windowDefinition();
        }
        boolean read = name.equals(McpAtlasDomain.READ),
                plan = name.equals(McpAtlasDomain.PLAN),
                apply = name.equals(McpAtlasDomain.APPLY),
                cancel = name.equals(McpAtlasDomain.CANCEL);
        var input = new LinkedHashMap<String, Object>();
        var requiredInput = new ArrayList<String>();
        if (read || plan || apply) {
            input.put("documentId", text(4096));
            input.put("modelId", text(4096));
            requiredInput.add("documentId");
            requiredInput.add("modelId");
        }
        if (read) {
            input.put("maxTotalPixels", integer(1, McpAtlasLayout.MAX_PIXELS));
            requiredInput.add("maxTotalPixels");
        } else {
            input.put("operationId", text(128));
            requiredInput.add("operationId");
            if (plan || apply) {
                input.put("snapshotId", text(128));
                requiredInput.add("snapshotId");
            }
        }
        if (plan) {
            input.put("policy", Map.of("enum", List.of("SHELF_HEIGHT_DESCENDING", "ALGORITHM", "EDIT")));
            requiredInput.add("policy");
            input.put("algorithmId", text(128));
            input.put("parallel", Map.of("type", "boolean"));
            input.put("pageWidth", integer(1, McpAtlasLayout.MAX_DIMENSION));
            input.put("pageHeight", integer(1, McpAtlasLayout.MAX_DIMENSION));
            input.put("edgeMargin", integer(0, McpAtlasLayout.MAX_DIMENSION));
            input.put("itemPadding", integer(0, McpAtlasLayout.MAX_DIMENSION));
            input.put("maxPages", integer(1, McpAtlasLayout.MAX_PAGES));
            input.put("pageNames", array(text(128), 1, McpAtlasLayout.MAX_PAGES));
            input.put(
                    "pageSizes",
                    array(
                            object(Map.of(
                                    "width", integer(1, McpAtlasLayout.MAX_DIMENSION),
                                    "height", integer(1, McpAtlasLayout.MAX_DIMENSION))),
                            1,
                            McpAtlasLayout.MAX_PAGES));
            var updateProps = new LinkedHashMap<String, Object>();
            updateProps.put("textureId", text(4096));
            updateProps.put("pageIndex", integer(0, McpAtlasLayout.MAX_PAGES - 1));
            updateProps.put("x", integer(0, McpAtlasLayout.MAX_DIMENSION));
            updateProps.put("y", integer(0, McpAtlasLayout.MAX_DIMENSION));
            input.put(
                    "placementUpdates", array(object(updateProps, List.of("textureId")), 1, McpAtlasLayout.MAX_ITEMS));
        }
        if (apply) {
            input.put("layout", layout(true));
            requiredInput.add("layout");
        }
        Map<String, Object> success;
        if (read) {
            var item = object(Map.of(
                    "textureId",
                    text(4096),
                    "width",
                    integer(1, 8192),
                    "height",
                    integer(1, 8192),
                    "outlineHash",
                    nullable(text(64)),
                    "outlineVertexCount",
                    integer(0, McpAtlasLayout.MAX_VERTICES)));
            var constraints = object(Map.of(
                    "pageWidth",
                    integer(1, 8192),
                    "pageHeight",
                    integer(1, 8192),
                    "edgeMargin",
                    integer(0, Integer.MAX_VALUE),
                    "itemPadding",
                    integer(0, Integer.MAX_VALUE),
                    "maxPages",
                    integer(1, 32)));
            var atlas = object(Map.of(
                    "documentId",
                    text(4096),
                    "modelId",
                    text(4096),
                    "atlasIdHash",
                    text(64),
                    "constraints",
                    constraints,
                    "items",
                    array(item, 0, McpAtlasLayout.MAX_ITEMS),
                    "currentPlan",
                    layout(false)));
            success = object(Map.of(
                    "ok",
                    Map.of("const", true),
                    "snapshotId",
                    text(128),
                    "snapshotHash",
                    text(64),
                    "state",
                    state(),
                    "atlas",
                    atlas,
                    "maxTotalPixels",
                    integer(1, McpAtlasLayout.MAX_PIXELS),
                    "mode",
                    Map.of("const", "COMPLETE_RECTANGLES"),
                    "outlinesUsedForPacking",
                    Map.of("const", false)));
        } else if (plan) {
            var request = new LinkedHashMap<String, Object>();
            request.put("documentId", text(4096));
            request.put("modelId", text(4096));
            request.put("operationId", text(128));
            request.put("snapshotId", text(128));
            request.put("layout", layout(true));
            success = object(Map.of(
                    "ok",
                    Map.of("const", true),
                    "snapshotHash",
                    text(64),
                    "applyRequest",
                    object(request),
                    "pageCount",
                    integer(1, 32),
                    "placementCount",
                    integer(0, McpAtlasLayout.MAX_ITEMS),
                    "totalPixels",
                    integer(1, McpAtlasLayout.MAX_PIXELS),
                    "writeAdmission",
                    Map.of("const", "NOT_CHECKED"),
                    "optimality",
                    Map.of("const", "NOT_CLAIMED")));
        } else {
            var fields = new LinkedHashMap<String, Object>();
            fields.put("ok", Map.of("type", "boolean"));
            fields.put("operationId", text(128));
            fields.put("phase", Map.of("enum", List.of("QUEUED", "HOST_RUNNING", "TERMINAL")));
            fields.put(
                    "outcome",
                    Map.of(
                            "enum",
                            List.of(
                                    "RUNNING",
                                    "CANCELLED",
                                    "NOT_APPLIED",
                                    "APPLIED",
                                    "NO_CHANGE",
                                    "OUTCOME_UNKNOWN",
                                    "APPLIED_WITH_READBACK_WARNING")));
            fields.put("code", text(128));
            fields.put("startedAt", text(64));
            fields.put("completedAt", nullable(text(64)));
            for (String key : List.of("hostAdmitted", "cancelRequested", "readbackVerified"))
                fields.put(key, Map.of("type", "boolean"));
            for (String key : List.of(
                    "hostCancellationConfirmed",
                    "nativeUndoReceiptAvailable",
                    "textureBindingsVerified",
                    "pixelSamplingVerified")) fields.put(key, Map.of("const", false));
            fields.put("nativeStatus", nullable(Map.of("enum", List.of("APPLIED", "NO_CHANGE"))));
            fields.put(
                    "nativeFailureCode",
                    nullable(Map.of(
                            "enum",
                            List.of(
                                    "PERMISSION_DENIED",
                                    "CAPABILITY_UNAVAILABLE",
                                    "TARGET_STALE",
                                    "PLAN_INVALID",
                                    "PROVIDER_REJECTED",
                                    "PROVIDER_FAILED",
                                    "RUNTIME_CLOSED"))));
            for (String key : List.of("beforeSnapshotHash", "expectedLayoutHash", "actualLayoutHash"))
                fields.put(key, nullable(text(64)));
            fields.put("historyAfter", nullable(state()));
            success = object(fields);
        }
        return Map.of(
                "name",
                name,
                "title",
                read
                        ? "Read complete atlas"
                        : plan
                                ? "Plan complete atlas"
                                : apply
                                        ? "Apply complete atlas job"
                                        : cancel ? "Request atlas cancellation" : "Read atlas job result",
                "description",
                "Bounded complete rectangle atlas workflow. Read retains the opaque native target for five minutes in this MCP session (max 16 snapshots), including full native constraints, images/outlines and history CAS; no UI selection, parameters or render changes. Rejects transient native packing invocation targets and polygon plans. Plan uses deterministic height-descending shelves, no rotation/scaling or optimality claim; returns an exact applyRequest without reserving an operation or checking write admission. Apply rechecks full scope/history/native state and complete image coverage, dimensions, margins, padding, page names/sizes and pixel budget. Limits: 2048 items, 32 pages, dimensions 8192, 65536 outline vertices, 2MiB projection/request, explicit maxTotalPixels<=67108864. Native apply owns standalone atlas Undo, not SDK authoring transaction/rollback; not transactionEligible, no native Undo receipt. One in-flight job and 256 retained identities; poll result. Exact operation replay never rereads/reapplies; conflicting requests reject. Cancel only prevents pre-host admission, never claims host cancellation/rollback after admission. Session close drops access, not admitted host work. Runtime exact-version/permission/target admission remains authoritative. Provider failures/rejections or lost host response conservatively return OUTCOME_UNKNOWN; failed successful-apply readback warns. Semantic layout readback does not prove ArtMesh binding, GPU pixels, Undo, save/reopen or real-host acceptance. No arbitrary paths, targets, code, polygons or append API.",
                "inputSchema",
                object(input, requiredInput),
                "outputSchema",
                Map.of("oneOf", List.of(success, object(Map.of("ok", Map.of("const", false), "error", text(128))))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        !apply && !cancel,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        !read,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> layout(boolean write) {
        return object(Map.of(
                "pageWidth",
                integer(1, 8192),
                "pageHeight",
                integer(1, 8192),
                "pageCount",
                integer(1, 32),
                "scale",
                Map.of("const", 1),
                "pageNames",
                array(text(128), write ? 1 : 0, 32),
                "pageSizes",
                array(object(Map.of("width", integer(1, 8192), "height", integer(1, 8192))), 1, 32),
                "placements",
                array(
                        object(Map.of(
                                "textureId",
                                text(4096),
                                "pageIndex",
                                integer(0, 31),
                                "x",
                                integer(0, 8192),
                                "y",
                                integer(0, 8192),
                                "width",
                                integer(1, 8192),
                                "height",
                                integer(1, 8192),
                                "rotated",
                                write ? Map.of("const", false) : Map.of("type", "boolean"))),
                        0,
                        McpAtlasLayout.MAX_ITEMS)));
    }

    private static Map<String, Object> state() {
        return object(Map.of(
                "documentId",
                text(4096),
                "modelId",
                text(4096),
                "historyGeneration",
                integer(0, Long.MAX_VALUE),
                "historyRevision",
                integer(0, Long.MAX_VALUE),
                "historyDocumentBinding",
                text(4096),
                "historyManagerBinding",
                text(4096)));
    }

    private static Map<String, Object> windowDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("action", Map.of("enum", List.of("status", "select_algorithm")));
        input.put("algorithmId", nullable(text(128)));
        input.put("parallel", Map.of("type", "boolean"));
        var bucket = object(Map.of(
                "width", integer(1, Integer.MAX_VALUE),
                "height", integer(1, Integer.MAX_VALUE),
                "count", integer(0, Integer.MAX_VALUE)));
        var summary = object(Map.of(
                "modelImageCount", integer(0, Integer.MAX_VALUE),
                "atlasCount", integer(0, Integer.MAX_VALUE),
                "sizeDistribution", array(bucket, 0, 1024)));
        var selection = object(Map.of(
                "algorithmId", nullable(text(128)),
                "isNative", Map.of("type", "boolean"),
                "parallel", Map.of("type", "boolean")));
        var algorithm = object(Map.of(
                "id", text(128),
                "displayName", text(256),
                "isNative", Map.of("type", "boolean"),
                "supportsParallel", Map.of("type", "boolean"),
                "supportsPolygonOptions", Map.of("type", "boolean"),
                "supportsCompleteAtlas", Map.of("type", "boolean")));
        var output = new LinkedHashMap<String, Object>();
        output.put("ok", Map.of("const", true));
        output.put("action", Map.of("enum", List.of("status", "select_algorithm")));
        output.put("editorSessionAvailable", Map.of("type", "boolean"));
        output.put("summary", nullable(summary));
        output.put("selectedTexture", nullable(summary));
        output.put("algorithmRegistryAvailable", Map.of("type", "boolean"));
        output.put("selection", selection);
        output.put("algorithms", array(algorithm, 1, 128));
        return Map.of(
                "name",
                McpAtlasDomain.WINDOW,
                "title",
                "Inspect Texture Atlas window and select layout algorithm",
                "description",
                "Reads the active Texture Atlas editor session summary, lists Cubism native and all plugin-registered third-party texture-atlas packing algorithms, and selects the active auto-layout algorithm (including native or third-party plugins and parallel search) for the Texture Atlas window.",
                "inputSchema",
                object(input, List.of("action")),
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(object(output), object(Map.of("ok", Map.of("const", false), "error", text(128))))),
                "annotations",
                Map.of(
                        "readOnlyHint", false,
                        "destructiveHint", false,
                        "idempotentHint", true,
                        "openWorldHint", false));
    }
}
