package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpHead3dLibrary;
import java.util.*;

/** Exact schemas for the bounded pose inspection workflow and its retained progress/results. */
public final class McpPoseGridSchemas {
    /**
     * Handles definition.
     *
     * @param name name
     * @return result of definition
     */
    public static Map<String, Object> definition(String name) {
        boolean scan = name.equals(McpPoseGridDomain.SCAN),
                cancel = name.equals(McpPoseGridDomain.CANCEL),
                release = name.equals(McpPoseGridDomain.RELEASE);
        return Map.of(
                "name",
                name,
                "title",
                scan
                        ? "Render read-only pose grid on detached snapshot"
                        : cancel ? "Request pose scan cancellation" : "Read pose scan progress/result",
                "description",
                scan
                        ? "Captures one immutable model snapshot on the UI thread, evaluates up to 9 poses (up to 24 total axes and 4,194,304 total pixels) off-thread in software, and rasterizes frames via McpMeshRasterizer without mutating live parameters or adding Undo entries. Each pose accepts values as either a {paramId: value} map or [{parameterId, value}] list. Optional headReference renders an aligned 3D anime head-and-neck reference mesh ('anime_standard', 'anime_chibi', 'anime_sharp', or custom referenceId from head3d.load) in mode 'overlay', 'side_by_side', or 'reference_only' alongside numeric 3D landmark alignment metrics on each frame. operationId, expectedState, timeBudgetMs (default 60000), and restorePolicy (default always) are optional. Server-side image cache auto-releases immediately after returning the PNG blocks."
                        : release
                                ? "Release completed scan images."
                                : cancel ? "Request cooperative cancellation." : "Read retained pose scan data.",
                "inputSchema",
                scan ? input() : object(Map.of("operationId", text(128))),
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(
                                error(),
                                name.equals(McpPoseGridDomain.STATUS) || cancel || release ? status() : completed())),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        !cancel && !release,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> input() {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("operationId", text(128));
        fields.put("expectedState", McpRenderDomain.bindingSchema());
        fields.put("width", integer(1, 1024));
        fields.put("height", integer(1, 1024));
        fields.put("poses", array(pose(), 1, McpPoseGridDomain.MAX_POSES));
        fields.put("timeBudgetMs", integer(1, McpPoseGridDomain.MAX_TIME_BUDGET_MS));
        fields.put("restorePolicy", Map.of("const", "always"));
        fields.put("crop", McpRenderDomain.cropSchema());
        fields.put("autoRelease", Map.of("type", "boolean"));
        fields.put("headReference", McpHead3dLibrary.headReferenceSchema(true));
        fields.put("roi", McpVisualInspectSchemas.modelRoiSchema());
        fields.put("paddingModel", Map.of("type", "number", "minimum", 0));
        fields.put("artMeshIds", boundedArray(id(), McpVisualInspectSchemas.MAX_TARGET_ART_MESHES));
        fields.put("deformerIds", boundedArray(id(), McpVisualInspectSchemas.MAX_TARGET_DEFORMERS));
        fields.put("partIds", boundedArray(id(), McpVisualInspectSchemas.MAX_TARGET_PARTS));
        fields.put("includeHidden", booleanSchema());
        fields.put("includeChildDeformers", booleanSchema());
        fields.put("includeChildParts", booleanSchema());
        fields.put("framingMode", enumSchema(List.of("full_model", "roi", "targets_union", "targets_follow")));
        fields.put("overlays", McpVisualInspectSchemas.overlaysInputSchema());
        fields.put("retainCapture", booleanSchema());
        var input = new LinkedHashMap<>(object(fields));
        input.put("required", List.of("width", "height", "poses"));
        return input;
    }

    private static Map<String, Object> pose() {
        var listValues = array(
                object(Map.of("parameterId", text(4096), "value", Map.of("type", "number"))),
                0,
                McpPoseGridDomain.MAX_AXES);
        var mapValues = Map.of("type", "object", "additionalProperties", Map.of("type", "number"));
        return object(Map.of("label", text(64), "values", Map.of("oneOf", List.of(listValues, mapValues))));
    }

    private static Map<String, Object> parameter() {
        return object(Map.of("ordinal", integer(0, 2048), "id", text(4096), "value", Map.of("type", "number")));
    }

    private static Map<String, Object> completed() {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("ok", Map.of("type", "boolean"));
        fields.put("operationId", text(128));
        fields.put(
                "outcome",
                Map.of(
                        "enum",
                        List.of(
                                "RUNNING",
                                "COMPLETED",
                                "FAILED",
                                "CANCELLED",
                                "TIME_BUDGET_EXCEEDED",
                                "RESTORE_UNVERIFIED",
                                "NOT_APPLIED",
                                "OUTCOME_UNKNOWN")));
        fields.put("initialState", McpRenderDomain.bindingSchema());
        fields.put("initialParameters", array(parameter(), 0, 2048));
        fields.put("requestedPoses", integer(1, 9));
        fields.put("poses", array(pose(), 1, 9));
        fields.put("parametersRestored", Map.of("type", "boolean"));
        fields.put("imagesReleased", Map.of("type", "boolean"));
        fields.put("failureCode", nullableString());
        fields.put("failedPoseIndex", Map.of("type", List.of("integer", "null")));
        fields.put("transactionOutcome", nullableString());
        fields.put("diagnosticId", nullableString());
        fields.put(
                "receipt",
                Map.of(
                        "oneOf",
                        List.of(
                                Map.of("type", "null"),
                                object(Map.of(
                                        "transactionId",
                                        text(128),
                                        "historyEntryId",
                                        nullableString(),
                                        "generationBefore",
                                        Map.of("type", "integer"),
                                        "revisionBefore",
                                        Map.of("type", "integer"),
                                        "revisionAfter",
                                        Map.of("type", "integer"))))));
        fields.put("renderer", text(128));
        fields.put("diagnostics", array(text(512)));
        fields.put("frames", array(frame(), 0, 9));
        final List<String> requiredFields = List.copyOf(fields.keySet());
        fields.put("framingMode", enumSchema(List.of("full_model", "roi", "targets_union", "targets_follow")));
        return object(fields, requiredFields);
    }

    /**
     * Handles frame.
     *
     * @return result of frame
     */
    public static Map<String, Object> frame() {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("index", integer(0, 8));
        fields.put("label", text(64));
        fields.put("imageContentIndex", Map.of("type", List.of("integer", "null")));
        fields.put("captureId", text(128));
        fields.put("capturedAt", text(128));
        fields.put("state", McpRenderDomain.bindingSchema());
        fields.put(
                "parameters",
                array(
                        object(Map.of("id", text(4096), "value", Map.of("type", "number"))),
                        0,
                        McpPoseGridDomain.MAX_AXES));
        fields.put("width", integer(1, 2048));
        fields.put("height", integer(1, 1024));
        fields.put("renderWidth", integer(1, 1024));
        fields.put("renderHeight", integer(1, 1024));
        fields.put("crop", McpRenderDomain.cropSchema());
        fields.put("pixelCoordinates", text(128));
        fields.put("modelToPixelTransform", McpVisualInspectSchemas.inspectModelToPixelTransformSchema());
        fields.put("sha256", text(64));
        fields.put("byteLength", integer(1, 3 * 1024 * 1024));
        final List<String> requiredFields = List.copyOf(fields.keySet());
        fields.put("captureRetained", booleanSchema());
        fields.put("headReference", Map.of("type", "object", "additionalProperties", true));
        return object(fields, requiredFields);
    }

    private static Map<String, Object> status() {
        return object(Map.of(
                "ok",
                Map.of("const", true),
                "operationId",
                text(128),
                "phase",
                text(64),
                "terminal",
                Map.of("type", "boolean"),
                "completedPoses",
                integer(0, 9),
                "requestedPoses",
                integer(1, 9),
                "cancelRequested",
                Map.of("type", "boolean"),
                "imagesReleased",
                Map.of("type", "boolean"),
                "outcome",
                text(64)));
    }

    private static Map<String, Object> error() {
        return object(Map.of(
                "ok",
                Map.of("const", false),
                "operationId",
                Map.of("type", "string"),
                "outcome",
                Map.of("enum", List.of("NOT_APPLIED", "OUTCOME_UNKNOWN")),
                "error",
                object(Map.of("code", text(64), "message", text(4096)))));
    }
}
