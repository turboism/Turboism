package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Exact schemas for cross-capture registered visual comparison and capture release tools. */
final class McpCaptureCompareSchemas {

    public static final int MAX_CAPTURE_ID_LENGTH = 128;
    public static final int MAX_VISIBLE_RUNS = 16_384;
    public static final int MAX_RELEASE_IDS = 64;

    private McpCaptureCompareSchemas() {}

    static Map<String, Object> compareDefinition() {
        final Map<String, Object> rectArray = array(nonNegativeInteger(), 4, 4);
        final Map<String, Object> runArray = array(nonNegativeInteger(), 3, 3);
        final Map<String, Object> input = object(
                properties(
                        entry("baselineCaptureId", text(MAX_CAPTURE_ID_LENGTH)),
                        entry("candidateCaptureId", text(MAX_CAPTURE_ID_LENGTH)),
                        entry("tolerance", integer(0, 255)),
                        entry("region", oneOf(rectArray, McpRenderDomain.cropSchema())),
                        entry("visibleRuns", array(runArray, 0, MAX_VISIBLE_RUNS)),
                        entry("includeDiffImage", booleanSchema())),
                List.of("baselineCaptureId", "candidateCaptureId"));
        return linked(
                entry("name", McpCaptureCompareDomain.COMPARE),
                entry("title", "Compare two retained captures with registration validation"),
                entry(
                        "description",
                        "Compares two retained clean software-rasterized captures from this MCP session "
                                + "(from turboism.render.inspect, turboism.render.pose_grid, or "
                                + "turboism.draft.preview evaluated_dry_run readSteps). Validates exact registration "
                                + "(dimensions, pixelCoordinates, alphaMode, and modelToPixelTransform within floating-point "
                                + "tolerance) and fails deterministically with REGISTRATION_MISMATCH if unregistered. "
                                + "Computes RGB color vs alpha pixel diff counts, inside/outside mask counts for optional "
                                + "region and/or visibleRuns, changeBounds, and optional diff highlight PNG. Read-only."),
                entry("inputSchema", input),
                entry("outputSchema", compareOutput()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    static Map<String, Object> releaseDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry("captureId", text(MAX_CAPTURE_ID_LENGTH)),
                        entry("captureIds", array(text(MAX_CAPTURE_ID_LENGTH), 1, MAX_RELEASE_IDS)),
                        entry("releaseAll", booleanSchema())),
                List.of());
        return linked(
                entry("name", McpCaptureCompareDomain.RELEASE_CAPTURE),
                entry("title", "Release retained session captures"),
                entry(
                        "description",
                        "Explicitly releases one, several, or all retained captures in this MCP session's "
                                + "capture store to free memory immediately. Never mutates model state or Undo history."),
                entry("inputSchema", input),
                entry("outputSchema", releaseOutput()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> compareOutput() {
        final Map<String, Object> rectSchema = array(nonNegativeInteger(), 4, 4);
        final Map<String, Object> captureMetaSchema = object(
                properties(
                        entry("captureId", stringSchema()),
                        entry("capturedAt", stringSchema()),
                        entry("sourceTool", stringSchema()),
                        entry("state", McpRenderDomain.bindingSchema()),
                        entry("width", nonNegativeInteger()),
                        entry("height", nonNegativeInteger()),
                        entry("pixelCoordinates", stringSchema()),
                        entry("alphaMode", stringSchema()),
                        entry("modelToPixelTransform", McpVisualInspectSchemas.inspectModelToPixelTransformSchema()),
                        entry("sha256", stringSchema()),
                        entry("byteLength", nonNegativeInteger()),
                        entry("overlaysStripped", booleanSchema())),
                List.of(
                        "captureId",
                        "capturedAt",
                        "sourceTool",
                        "state",
                        "width",
                        "height",
                        "pixelCoordinates",
                        "alphaMode",
                        "modelToPixelTransform",
                        "sha256",
                        "byteLength",
                        "overlaysStripped"));
        final Map<String, Object> diffImageSchema = object(
                properties(
                        entry("width", nonNegativeInteger()),
                        entry("height", nonNegativeInteger()),
                        entry("mimeType", stringSchema()),
                        entry("byteLength", nonNegativeInteger()),
                        entry("sha256", stringSchema())),
                List.of("width", "height", "mimeType", "byteLength", "sha256"));
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("ok", constant(true));
        props.put("baselineCaptureId", stringSchema());
        props.put("candidateCaptureId", stringSchema());
        props.put("baseline", captureMetaSchema);
        props.put("candidate", captureMetaSchema);
        props.put("registered", constant(true));
        props.put("tolerance", integer(0, 255));
        props.put("width", nonNegativeInteger());
        props.put("height", nonNegativeInteger());
        props.put("region", nullable(rectSchema));
        props.put("visibleRunsCount", nonNegativeInteger());
        props.put("totalPixels", nonNegativeInteger());
        props.put("insideTotalPixels", nonNegativeInteger());
        props.put("outsideTotalPixels", nonNegativeInteger());
        props.put("changedPixels", nonNegativeInteger());
        props.put("colorChangedPixels", nonNegativeInteger());
        props.put("alphaChangedPixels", nonNegativeInteger());
        props.put("insideChangedPixels", nonNegativeInteger());
        props.put("outsideChangedPixels", nonNegativeInteger());
        props.put("changedFraction", numberSchema());
        props.put("insideChangedFraction", numberSchema());
        props.put("outsideChangedFraction", numberSchema());
        props.put("changeBounds", nullable(rectSchema));
        props.put("insideChangeBounds", nullable(rectSchema));
        props.put("outsideChangeBounds", nullable(rectSchema));
        props.put("diffImage", nullable(diffImageSchema));
        final List<String> required = List.of(
                "ok",
                "baselineCaptureId",
                "candidateCaptureId",
                "registered",
                "tolerance",
                "width",
                "height",
                "totalPixels",
                "changedPixels",
                "colorChangedPixels",
                "alphaChangedPixels",
                "insideChangedPixels",
                "outsideChangedPixels",
                "changeBounds");
        return oneOf(object(Map.copyOf(props), required), errorOutput());
    }

    private static Map<String, Object> releaseOutput() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("ok", constant(true));
        props.put("releasedCount", nonNegativeInteger());
        props.put("remainingCount", nonNegativeInteger());
        props.put("releasedCaptureIds", array(stringSchema()));
        return oneOf(
                object(Map.copyOf(props), List.of("ok", "releasedCount", "remainingCount", "releasedCaptureIds")),
                errorOutput());
    }

    private static Map<String, Object> errorOutput() {
        return object(
                properties(
                        entry("ok", constant(false)),
                        entry(
                                "error",
                                object(
                                        properties(entry("code", stringSchema()), entry("message", stringSchema())),
                                        List.of("code", "message")))),
                List.of("ok", "error"));
    }
}
