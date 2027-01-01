package dev.turboism.plugin.mcp.domain.mesh.atlas;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.geometry.quality.McpAtlasLayout;
import dev.turboism.plugin.mcp.geometry.quality.McpTexelDensityProjection;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import java.util.*;

/** Closed wire contracts; native atlas targets never leave the server. */
public final class McpAtlasSchemas {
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
            if (!read) {
                requiredInput.add("documentId");
                requiredInput.add("modelId");
            }
        }
        if (read) {
            input.put("maxTotalPixels", integer(1, McpAtlasLayout.MAX_PIXELS));
            input.put("includeTexelDensity", Map.of("type", "boolean"));
            input.put("texelDensityReference", McpTexelDensityProjection.referenceInputSchema());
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
            input.put("allowRotation", Map.of("type", "boolean"));
            input.put("allowScaling", Map.of("type", "boolean"));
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
            updateProps.put("x", Map.of("type", "number"));
            updateProps.put("y", Map.of("type", "number"));
            updateProps.put("rotated", Map.of("type", "boolean"));
            updateProps.put("rotationDegrees", Map.of("type", "number"));
            updateProps.put("scale", Map.of("type", "number", "exclusiveMinimum", 0));
            input.put(
                    "placementUpdates", array(object(updateProps, List.of("textureId")), 1, McpAtlasLayout.MAX_ITEMS));
        }
        if (apply) {
            input.put("layout", layout(true));
            requiredInput.add("layout");
        } else if (!read && !plan && !cancel) {
            input.put(McpJobAwait.PARAM, McpJobAwait.schemaProperty());
        }
        Map<String, Object> success;
        if (read) {
            var itemProps = new LinkedHashMap<String, Object>();
            itemProps.put("textureId", text(4096));
            itemProps.put("width", integer(1, McpAtlasLayout.MAX_DIMENSION));
            itemProps.put("height", integer(1, McpAtlasLayout.MAX_DIMENSION));
            itemProps.put("area", integer(1, Long.MAX_VALUE));
            itemProps.put("outlineHash", nullable(text(64)));
            itemProps.put("outlineVertexCount", integer(0, McpAtlasLayout.MAX_VERTICES));
            var itemRequired = new ArrayList<>(itemProps.keySet());
            itemProps.put("texelsPerCanvasUnit", Map.of("type", "number"));
            itemProps.put("heat", Map.of("type", "number"));
            itemProps.put("densityStatus", McpTexelDensityProjection.statusSchema());
            var item = object(itemProps, itemRequired);
            var constraintsProps = new LinkedHashMap<String, Object>();
            constraintsProps.put("pageWidth", integer(1, McpAtlasLayout.MAX_DIMENSION));
            constraintsProps.put("pageHeight", integer(1, McpAtlasLayout.MAX_DIMENSION));
            constraintsProps.put("edgeMargin", integer(0, Integer.MAX_VALUE));
            constraintsProps.put("itemPadding", integer(0, Integer.MAX_VALUE));
            constraintsProps.put("maxPages", integer(1, McpAtlasLayout.MAX_PAGES));
            constraintsProps.put("allowRotation", Map.of("type", "boolean"));
            constraintsProps.put("allowScaling", Map.of("type", "boolean"));
            var constraints = object(constraintsProps);
            var atlasProps = new LinkedHashMap<String, Object>();
            atlasProps.put("documentId", text(4096));
            atlasProps.put("modelId", text(4096));
            atlasProps.put("atlasIdHash", text(64));
            atlasProps.put("constraints", constraints);
            atlasProps.put("items", array(item, 0, McpAtlasLayout.MAX_ITEMS));
            atlasProps.put("currentPlan", layout(false));
            atlasProps.put("pageMetrics", array(pageMetricSchema(false), 0, McpAtlasLayout.MAX_PAGES));
            atlasProps.put("occupancySummary", occupancySummarySchema());
            var atlasRequired = new ArrayList<>(atlasProps.keySet());
            atlasProps.put("texelDensitySummary", nullable(McpTexelDensityProjection.summarySchema()));
            var atlas = object(atlasProps, atlasRequired);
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
                    Map.of("enum", List.of("COMPLETE_RECTANGLES", "COMPLETE_POLYGONS")),
                    "outlinesUsedForPacking",
                    Map.of("type", "boolean")));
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
                                    "RUNTIME_CLOSED",
                                    "VETOED"))));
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
                "Bounded complete atlas workflow. Read retains the opaque native target for five minutes in this MCP session (max 16 snapshots), including full native constraints, images/outlines, occupancy metrics and history CAS; no UI selection, parameters or render changes. Plan supports SHELF_HEIGHT_DESCENDING, registered ALGORITHM, or EDIT policies and returns an exact applyRequest without reserving an operation or checking write admission. Apply rechecks full scope/history/native state and complete image coverage, dimensions, margins, padding, page names/sizes and pixel budget. Limits: 8192 items, 32 pages, dimensions 16384, 262144 outline vertices, 8MiB projection/request, maxTotalPixels<=32*16384^2. Read defaults to the active document and model with a 134217728 pixel budget. Native apply owns standalone atlas Undo, not SDK authoring transaction/rollback; not transactionEligible, no native Undo receipt. One in-flight job and 256 retained identities; poll result. Exact operation replay never rereads/reapplies; conflicting requests reject. Cancel only prevents pre-host admission, never claims host cancellation/rollback after admission. Session close drops access, not admitted host work. Runtime exact-version/permission/target admission remains authoritative. Provider failures/rejections or lost host response conservatively return OUTCOME_UNKNOWN; failed successful-apply readback warns.",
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
        var placementProps = new LinkedHashMap<String, Object>();
        placementProps.put("textureId", text(4096));
        placementProps.put("pageIndex", integer(0, 31));
        placementProps.put("x", Map.of("type", "number"));
        placementProps.put("y", Map.of("type", "number"));
        placementProps.put("width", integer(1, McpAtlasLayout.MAX_DIMENSION));
        placementProps.put("height", integer(1, McpAtlasLayout.MAX_DIMENSION));
        placementProps.put("rotated", Map.of("type", "boolean"));
        var placementRequired = new ArrayList<>(placementProps.keySet());
        placementProps.put("rotationDegrees", Map.of("type", "number"));
        placementProps.put("scale", Map.of("type", "number", "exclusiveMinimum", 0));
        return object(Map.of(
                "pageWidth",
                integer(1, McpAtlasLayout.MAX_DIMENSION),
                "pageHeight",
                integer(1, McpAtlasLayout.MAX_DIMENSION),
                "pageCount",
                integer(1, McpAtlasLayout.MAX_PAGES),
                "scale",
                Map.of("const", 1),
                "pageNames",
                array(text(128), write ? 1 : 0, McpAtlasLayout.MAX_PAGES),
                "pageSizes",
                array(
                        object(Map.of(
                                "width",
                                integer(1, McpAtlasLayout.MAX_DIMENSION),
                                "height",
                                integer(1, McpAtlasLayout.MAX_DIMENSION))),
                        1,
                        McpAtlasLayout.MAX_PAGES),
                "placements",
                array(object(placementProps, placementRequired), 0, McpAtlasLayout.MAX_ITEMS)));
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

    private static Map<String, Object> pageMetricSchema(final boolean includeSelected) {
        var props = new LinkedHashMap<String, Object>();
        props.put("pageIndex", integer(0, McpAtlasLayout.MAX_PAGES - 1));
        props.put("name", text(256));
        props.put("width", integer(0, Integer.MAX_VALUE));
        props.put("height", integer(0, Integer.MAX_VALUE));
        props.put("area", integer(0, Long.MAX_VALUE));
        if (includeSelected) {
            props.put("selected", Map.of("type", "boolean"));
        }
        props.put("modelImageCount", integer(0, Integer.MAX_VALUE));
        props.put("unscaledModelImageAreaSum", integer(0, Long.MAX_VALUE));
        props.put("scaledModelImageAreaSum", Map.of("type", "number"));
        props.put("occupancyRatio", Map.of("type", "number"));
        props.put("occupancyPercent", Map.of("type", "number"));
        props.put("unscaledOccupancyRatio", Map.of("type", "number"));
        props.put("unscaledOccupancyPercent", Map.of("type", "number"));
        return object(props);
    }

    private static Map<String, Object> occupancySummarySchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("pageCount", integer(0, McpAtlasLayout.MAX_PAGES));
        props.put("totalTextureArea", integer(0, Long.MAX_VALUE));
        props.put("totalModelImageCount", integer(0, Integer.MAX_VALUE));
        props.put("totalUnscaledModelImageArea", integer(0, Long.MAX_VALUE));
        props.put("totalScaledModelImageArea", Map.of("type", "number"));
        props.put("overallOccupancyRatio", Map.of("type", "number"));
        props.put("overallOccupancyPercent", Map.of("type", "number"));
        props.put("overallUnscaledOccupancyRatio", Map.of("type", "number"));
        props.put("overallUnscaledOccupancyPercent", Map.of("type", "number"));
        return object(props);
    }

    private static Map<String, Object> windowDefinition() {
        final List<String> actions = List.of(
                "status",
                "open",
                "select_algorithm",
                "select_page",
                "add_page",
                "delete_page",
                "resize_page",
                "run_layout",
                "transform_items",
                "confirm",
                "cancel");
        var placementTransformProps = new LinkedHashMap<String, Object>();
        placementTransformProps.put("textureId", text(4096));
        placementTransformProps.put("pageIndex", integer(0, McpAtlasLayout.MAX_PAGES - 1));
        placementTransformProps.put("x", Map.of("type", "number"));
        placementTransformProps.put("y", Map.of("type", "number"));
        placementTransformProps.put("rotationDegrees", Map.of("type", "number"));
        placementTransformProps.put("scale", Map.of("type", "number", "exclusiveMinimum", 0));

        var input = new LinkedHashMap<String, Object>();
        input.put("action", Map.of("enum", actions));
        input.put("algorithmId", nullable(text(128)));
        input.put("parallel", Map.of("type", "boolean"));
        input.put("pageIndex", integer(0, McpAtlasLayout.MAX_PAGES - 1));
        input.put("pageName", text(256));
        input.put("widthPixels", integer(1, McpAtlasLayout.MAX_DIMENSION));
        input.put("heightPixels", integer(1, McpAtlasLayout.MAX_DIMENSION));
        input.put("includeItems", Map.of("type", "boolean"));
        input.put("includeTexelDensity", Map.of("type", "boolean"));
        input.put("texelDensityReference", McpTexelDensityProjection.referenceInputSchema());
        input.put("margin", integer(0, McpAtlasLayout.MAX_DIMENSION));
        input.put("allowRotation", Map.of("type", "boolean"));
        input.put("useModelImageBounds", Map.of("type", "boolean"));
        input.put("scale", Map.of("type", "number", "minimum", 0));
        input.put(
                "placements",
                array(object(placementTransformProps, List.of("textureId")), 1, McpAtlasLayout.MAX_ITEMS));

        var bucket = object(Map.of(
                "width", integer(1, Integer.MAX_VALUE),
                "height", integer(1, Integer.MAX_VALUE),
                "count", integer(0, Integer.MAX_VALUE)));
        var summary = object(Map.of(
                "modelImageCount", integer(0, Integer.MAX_VALUE),
                "atlasCount", integer(0, Integer.MAX_VALUE),
                "sizeDistribution", array(bucket, 0, 4096)));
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
        var boundsSchema = object(Map.of(
                "minX", Map.of("type", "number"),
                "minY", Map.of("type", "number"),
                "width", Map.of("type", "number"),
                "height", Map.of("type", "number")));
        var itemProps = new LinkedHashMap<String, Object>();
        itemProps.put("textureId", text(4096));
        itemProps.put("name", text(512));
        itemProps.put("pageIndex", integer(0, McpAtlasLayout.MAX_PAGES - 1));
        itemProps.put("sourceWidth", integer(0, Integer.MAX_VALUE));
        itemProps.put("sourceHeight", integer(0, Integer.MAX_VALUE));
        itemProps.put("sourceArea", integer(0, Long.MAX_VALUE));
        itemProps.put("x", Map.of("type", "number"));
        itemProps.put("y", Map.of("type", "number"));
        itemProps.put("rotationDegrees", Map.of("type", "number"));
        itemProps.put("scale", Map.of("type", "number"));
        itemProps.put("scaledArea", Map.of("type", "number"));
        itemProps.put("bounds", boundsSchema);
        var windowItemRequired = new ArrayList<>(itemProps.keySet());
        itemProps.put("texelsPerCanvasUnit", Map.of("type", "number"));
        itemProps.put("heat", Map.of("type", "number"));
        itemProps.put("densityStatus", McpTexelDensityProjection.statusSchema());

        var output = new LinkedHashMap<String, Object>();
        output.put("ok", Map.of("const", true));
        output.put("action", Map.of("enum", actions));
        output.put("editorSessionAvailable", Map.of("type", "boolean"));
        output.put("windowOpen", Map.of("type", "boolean"));
        output.put("summary", nullable(summary));
        output.put("selectedTexture", nullable(summary));
        output.put("activePageIndex", integer(-1, McpAtlasLayout.MAX_PAGES - 1));
        output.put("pages", array(pageMetricSchema(true), 0, McpAtlasLayout.MAX_PAGES));
        output.put("occupancySummary", nullable(occupancySummarySchema()));
        output.put("items", nullable(array(object(itemProps, windowItemRequired), 0, McpAtlasLayout.MAX_ITEMS)));
        output.put("updatedCount", nullable(integer(0, McpAtlasLayout.MAX_ITEMS)));
        output.put("algorithmRegistryAvailable", Map.of("type", "boolean"));
        output.put("selection", selection);
        output.put("algorithms", array(algorithm, 1, 128));
        var outputRequired = new ArrayList<>(output.keySet());
        output.put("texelDensitySummary", nullable(McpTexelDensityProjection.summarySchema()));
        return Map.of(
                "name",
                McpAtlasDomain.WINDOW,
                "title",
                "Control Texture Atlas editor window, layout algorithms, pages, and item transforms",
                "description",
                "Opens, inspects, and controls Cubism's Edit Texture Atlas window: opens or confirms/cancels the window, switches active texture pages, selects and invokes native or third-party layout algorithms, places/rotates/scales/moves model images directly, and reports every model image size, texture size, per-texture occupancy ratio, and optional texel density metrics.",
                "inputSchema",
                object(input, List.of("action")),
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(
                                object(output, outputRequired),
                                object(Map.of("ok", Map.of("const", false), "error", text(128))))),
                "annotations",
                Map.of(
                        "readOnlyHint", false,
                        "destructiveHint", false,
                        "idempotentHint", false,
                        "openWorldHint", false));
    }
}
