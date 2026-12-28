package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import java.util.*;

/** Cross-package type {@code McpInterpolationSchemas}. */
public final class McpInterpolationSchemas {
    /** Cross-package constant or field for operation. */
    public static final String TOOL = McpDomainConstants.INTERPOLATION_INSPECT_TOOL, OPERATION = "interpolation";

    /** Constant or field for baseline. */
    /** Constant or field for failed index. */
    /** Constant or field for requested. */
    /** Constant or field for diagnostic. */
    /** Constant or field for failure. */
    /** Constant or field for tx. */
    /** Constant or field for restored. */
    /** Constant or field for time. */
    /** Constant or field for expected. */
    /** Constant or field for op id. */
    /** Constant or field for receipt. */
    /** Constant or field for error. */
    /** Constant or field for ok. */
    /** Constant or field for status. */
    /** Constant or field for max delta. */
    /** Constant or field for row size. */
    /** Constant or field for bindings. */
    /** Constant or field for refined. */
    /** Constant or field for renderer. */
    /** Constant or field for region source. */
    /** Constant or field for content. */
    /** Constant or field for format. */
    /** Constant or field for attachments. */
    /** Constant or field for evidence. */
    /** Constant or field for end. */
    /** Constant or field for start. */
    /** Constant or field for changed. */
    /** Constant or field for values. */
    /** Constant or field for index. */
    /** Constant or field for axes. */
    /** Constant or field for deltas. */
    /** Constant or field for key values. */
    /** Constant or field for cells. */
    /** Constant or field for crop. */
    /** Constant or field for gif. */
    /** Constant or field for frames. */
    /** Constant or field for sheet. */
    /** Constant or field for changes only. */
    /** Constant or field for full. */
    /** Constant or field for bound. */
    /** Constant or field for affected. */
    /** Constant or field for path. */
    /** Constant or field for matrix. */
    /** Constant or field for uniform. */
    /** Constant or field for keys. */
    /** Constant or field for height. */
    /** Constant or field for width. */
    /** Constant or field for output. */
    /** Constant or field for padding. */
    /** Constant or field for region. */
    /** Constant or field for refine. */
    /** Constant or field for second to. */
    /** Constant or field for second from. */
    /** Constant or field for to. */
    /** Constant or field for from. */
    /** Constant or field for steps. */
    /** Constant or field for count. */
    /** Constant or field for mode. */
    /** Constant or field for sample. */
    /** Constant or field for fixed. */
    /** Constant or field for second. */
    /** Constant or field for param. */
    public static final String PARAM = "parameterId",
            SECOND = "secondaryParameterId",
            FIXED = "fixedParameters",
            SAMPLE = "sampling",
            MODE = "mode",
            COUNT = "count",
            STEPS = "samplesPerInterval",
            FROM = "from",
            TO = "to",
            SECOND_FROM = "secondaryFrom",
            SECOND_TO = "secondaryTo",
            REFINE = "refine",
            REGION = "region",
            PADDING = "paddingRatio",
            OUTPUT = "output",
            WIDTH = "width",
            HEIGHT = "height",
            KEYS = "between_keys",
            UNIFORM = "uniform",
            MATRIX = "matrix",
            PATH = "path",
            AFFECTED = "affected_region",
            BOUND = "affected_objects",
            FULL = "full_model",
            CHANGES_ONLY = "changed_pixels",
            SHEET = "contact_sheet",
            FRAMES = "frames",
            GIF = "gif",
            CROP = "crop",
            CELLS = "samples",
            KEY_VALUES = "bindingKeys",
            DELTAS = "intervals",
            AXES = "axes",
            INDEX = "index",
            VALUES = "values",
            CHANGED = "changedPixels",
            START = "startIndex",
            END = "endIndex",
            EVIDENCE = "evidence",
            ATTACHMENTS = "attachments",
            FORMAT = "format",
            CONTENT = "imageContentIndex",
            REGION_SOURCE = "regionSource",
            RENDERER = "renderer",
            REFINED = "refined",
            BINDINGS = "bindingCount",
            ROW_SIZE = "columns",
            MAX_DELTA = "largestChange",
            STATUS = "outcome",
            OK = "ok",
            ERROR = "error",
            RECEIPT = "receipt",
            OP_ID = "operationId",
            EXPECTED = "expectedState",
            TIME = "timeBudgetMs",
            RESTORED = "parametersRestored",
            TX = "transactionOutcome",
            FAILURE = "failureCode",
            DIAGNOSTIC = "diagnosticId",
            REQUESTED = "requestedPoses",
            FAILED_INDEX = "failedPoseIndex",
            BASELINE = "initialState";
    /** Constant or field for max refine. */
    /** Constant or field for max outputs. */
    /** Constant or field for max id. */
    /** Constant or field for default count. */
    /** Constant or field for min interval. */
    /** Constant or field for min samples. */
    /** Constant or field for max side. */
    /** Constant or field for max frames. */
    /** Constant or field for max samples. */
    public static final int MAX_SAMPLES = 49,
            MAX_FRAMES = McpDomainConstants.MAX_POSE_FRAMES,
            MAX_SIDE = 7,
            MIN_SAMPLES = 2,
            MIN_INTERVAL = 3,
            DEFAULT_COUNT = 5,
            MAX_ID = 256,
            MAX_OUTPUTS = McpDomainConstants.MAX_INTERPOLATION_OUTPUTS,
            MAX_REFINE = 8;
    /** Constant or field for default padding. */
    public static final double DEFAULT_PADDING = 0.15;

    private static final String DESCRIPTION =
            "Read-only parameter interpolation inspection on a detached model snapshot. Never mutates live parameters or adds Undo entries. "
                    + "Supply parameterId. Default between_keys uses the union of binding keys. Limit dense ranges with from/to at key values. "
                    + "Use uniform for a range, matrix for two axes, path for simultaneous linear motion. Set secondaryParameterId for matrix/path. "
                    + "count is per side for matrix (2-7). refine adds midpoints at the largest visible changes on one-dimensional scans. "
                    + "Default affected_region crops the union of visible changes. changed_pixels clears static pixels across all frames. "
                    + "Default contact_sheet labels samples. Request frames for up to 9 images or gif for playback. Up to 49 samples and 4194304 pixels. "
                    + "Evaluated off the UI thread with software.pose_evaluator. Inspect images for occlusion. Static poses do not simulate physics.";

    private McpInterpolationSchemas() {}

    /**
     * Handles definition.
     *
     * @return result of definition
     */
    public static Map<String, Object> definition() {
        var sampling = object(
                properties(
                        entry(MODE, enumSchema(List.of(KEYS, UNIFORM, MATRIX, PATH))),
                        entry(COUNT, integer(MIN_SAMPLES, MAX_SAMPLES)),
                        entry(STEPS, integer(MIN_INTERVAL, MAX_SAMPLES)),
                        entry(FROM, numberSchema()),
                        entry(TO, numberSchema()),
                        entry(SECOND_FROM, numberSchema()),
                        entry(SECOND_TO, numberSchema()),
                        entry(REFINE, integer(0, MAX_REFINE))),
                List.of());
        var region = object(
                properties(
                        entry(MODE, enumSchema(List.of(AFFECTED, BOUND, FULL, CHANGES_ONLY))),
                        entry(PADDING, Map.of("type", "number", "minimum", 0, "maximum", 1))),
                List.of());
        var formats = enumSchema(List.of(SHEET, FRAMES, GIF));
        var input = object(
                properties(
                        entry(PARAM, text(MAX_ID)),
                        entry(SECOND, text(MAX_ID)),
                        entry(SAMPLE, sampling),
                        entry(REGION, region),
                        entry(FIXED, Map.of("type", "object", "additionalProperties", numberSchema())),
                        entry(WIDTH, integer(1, McpRenderDomain.MAX_DIMENSION)),
                        entry(HEIGHT, integer(1, McpRenderDomain.MAX_DIMENSION)),
                        entry(OUTPUT, array(formats, 1, MAX_OUTPUTS)),
                        entry(CROP, McpRenderDomain.cropSchema()),
                        entry(OP_ID, text(128)),
                        entry(EXPECTED, McpRenderDomain.bindingSchema()),
                        entry(TIME, integer(1, McpPoseGridDomain.MAX_TIME_BUDGET_MS))),
                List.of(PARAM));
        var delta = object(properties(
                entry(START, nonNegativeInteger()),
                entry(END, nonNegativeInteger()),
                entry(CHANGED, nonNegativeInteger())));
        var cell = object(properties(
                entry(INDEX, nonNegativeInteger()),
                entry(VALUES, array(numberSchema(), 1, 2)),
                entry(REFINED, booleanSchema())));
        var attachment = object(
                properties(
                        entry(FORMAT, formats),
                        entry(CONTENT, nonNegativeInteger()),
                        entry(INDEX, nonNegativeInteger())),
                List.of(FORMAT, CONTENT));
        var result = object(
                properties(
                        entry(OK, booleanSchema()),
                        entry(OP_ID, stringSchema()),
                        entry(STATUS, stringSchema()),
                        entry(ERROR, object(properties(entry("code", text(64)), entry("message", stringSchema())))),
                        entry(RESTORED, booleanSchema()),
                        entry(TX, nullableString()),
                        entry(
                                RECEIPT,
                                nullable(object(properties(
                                        entry("transactionId", text(128)),
                                        entry("historyEntryId", nullableString()),
                                        entry("generationBefore", nonNegativeInteger()),
                                        entry("revisionBefore", nonNegativeInteger()),
                                        entry("revisionAfter", nonNegativeInteger()))))),
                        entry(FAILURE, nullableString()),
                        entry(DIAGNOSTIC, nullableString()),
                        entry(FAILED_INDEX, nullableNonNegativeInteger()),
                        entry(REQUESTED, nonNegativeInteger()),
                        entry(BASELINE, McpRenderDomain.bindingSchema()),
                        entry(EVIDENCE, stringSchema()),
                        entry(MODE, stringSchema()),
                        entry(RENDERER, stringSchema()),
                        entry(
                                FIXED,
                                array(object(properties(entry(PARAM, text(MAX_ID)), entry("value", numberSchema()))))),
                        entry(AXES, array(text(MAX_ID), 1, 2)),
                        entry(BINDINGS, nullableNonNegativeInteger()),
                        entry(CELLS, array(cell, 0, MAX_SAMPLES)),
                        entry(KEY_VALUES, array(numberSchema(), MIN_SAMPLES, MAX_SAMPLES)),
                        entry(DELTAS, array(delta)),
                        entry(MAX_DELTA, delta),
                        entry(ATTACHMENTS, array(attachment)),
                        entry(ROW_SIZE, nonNegativeInteger()),
                        entry(WIDTH, nonNegativeInteger()),
                        entry(HEIGHT, nonNegativeInteger()),
                        entry(CROP, McpRenderDomain.cropSchema()),
                        entry(REGION_SOURCE, stringSchema()),
                        entry("diagnostics", array(text(512)))),
                List.of(OK, OP_ID, STATUS));
        return Map.of(
                "name",
                TOOL,
                "title",
                "Inspect interpolation between parameter keys",
                "description",
                DESCRIPTION,
                "inputSchema",
                input,
                "outputSchema",
                result,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }
}
