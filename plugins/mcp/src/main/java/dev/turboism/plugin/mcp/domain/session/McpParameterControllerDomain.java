package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.optionalBoolean;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.optionalText;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requireObject;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredFiniteDouble;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredFiniteFloat;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredText;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.wave1Error;
import static dev.turboism.plugin.mcp.support.McpExpectedState.matchesStrictWave1State;
import static dev.turboism.plugin.mcp.support.McpExpectedState.parseStrictWave1State;
import static dev.turboism.plugin.mcp.support.McpExpectedState.strictWave1Schema;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ParameterControllerAssessorMode;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllerPoint;
import dev.turboism.sdk.cubism.model.ParameterControllerPointKind;
import dev.turboism.sdk.cubism.model.ParameterControllerTargetTracking;
import dev.turboism.sdk.cubism.model.ParameterControllerTrianglePoint;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Exposes Cubism 5.2+ Animation Parameter Controller inspection, transaction-eligible native-Undo
 * modeling authoring (upsert, remove, import, line conversion/splitting/reversal, calculation
 * order), standalone headless permanent baking (with optional group filtering), and non-destructive
 * PreviewSceneCache inspection/refresh/invalidation on Cubism Editor 5.2.00 through 5.3.05.
 */
public final class McpParameterControllerDomain {

    /** Constant or field for read. */
    public static final String READ = "turboism.parameter_controller.read";
    /** Constant or field for apply. */
    public static final String APPLY = "turboism.parameter_controller.apply";

    /** Constant or field for op upsert controller. */
    public static final String OP_UPSERT_CONTROLLER = "upsert_controller";
    /** Constant or field for op remove controller. */
    public static final String OP_REMOVE_CONTROLLER = "remove_controller";
    /** Constant or field for op import json. */
    public static final String OP_IMPORT_JSON = "import_json";
    /** Constant or field for op convert to line. */
    public static final String OP_CONVERT_TO_LINE = "convert_to_line";
    /** Constant or field for op split line. */
    public static final String OP_SPLIT_LINE = "split_line";
    /** Constant or field for op reverse line direction. */
    public static final String OP_REVERSE_LINE_DIRECTION = "reverse_line_direction";
    /** Constant or field for op set calculation order. */
    public static final String OP_SET_CALCULATION_ORDER = "set_calculation_order";
    /** Constant or field for op bake. */
    public static final String OP_BAKE = "bake";
    /** Constant or field for op preview bake (deprecated compatibility alias for permanent bake). */
    public static final String OP_PREVIEW_BAKE = "preview_bake";
    /** Constant or field for op refresh preview cache. */
    public static final String OP_REFRESH_PREVIEW_CACHE = "refresh_preview_cache";
    /** Constant or field for op clear preview cache. */
    public static final String OP_CLEAR_PREVIEW_CACHE = "clear_preview_cache";
    /** Constant or field for op upsert point. */
    public static final String OP_UPSERT_POINT = "upsert_point";
    /** Constant or field for op move point. */
    public static final String OP_MOVE_POINT = "move_point";
    /** Constant or field for op remove point. */
    public static final String OP_REMOVE_POINT = "remove_point";

    private static final List<String> OPERATIONS = List.of(
            OP_UPSERT_CONTROLLER,
            OP_REMOVE_CONTROLLER,
            OP_IMPORT_JSON,
            OP_CONVERT_TO_LINE,
            OP_SPLIT_LINE,
            OP_REVERSE_LINE_DIRECTION,
            OP_SET_CALCULATION_ORDER,
            OP_BAKE,
            OP_PREVIEW_BAKE,
            OP_REFRESH_PREVIEW_CACHE,
            OP_CLEAR_PREVIEW_CACHE,
            OP_UPSERT_POINT,
            OP_MOVE_POINT,
            OP_REMOVE_POINT);
    private static final List<String> CONTROLLER_KINDS = List.of("SINGLE_POINT", "DIRECTION");
    private static final List<String> ASSESSOR_MODES =
            List.of("SINGLE_POINT_POSITION", "DIRECTION", "AIM", "AREA_POSITION");
    private static final List<String> POINT_KINDS = List.of("ART_MESH", "INSTANT_DRAG", "OTHER");
    private static final List<String> WRITABLE_POINT_KINDS = List.of("ART_MESH", "INSTANT_DRAG");

    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_JSON_LENGTH = 2 * 1024 * 1024;
    private static final Set<String> READ_KEYS =
            Set.of("includeJson", "includeCalculationOrder", "previewCacheFrame", "previewCacheRange");
    private static final Set<String> PREVIEW_CACHE_RANGE_KEYS = Set.of("startFrame", "endFrame");
    private static final Set<String> APPLY_KEYS = Set.of(
            "expectedState",
            "operation",
            "controllerGuid",
            "name",
            "kind",
            "standAlone",
            "controlParameterIds",
            "targetTracking",
            "pointGuids",
            "points",
            "pointColor",
            "selectLock",
            "pointGuid",
            "point",
            "position",
            "json",
            "startControllerGuid",
            "endControllerGuid",
            "lineControllerGuid",
            "calculationOrder",
            "headControllerGuids");
    private static final Set<String> TRACKING_KEYS = Set.of(
            "targetControllerGuid",
            "weight",
            "mode",
            "enablePreStartContact",
            "enablePostEndContact",
            "targetTrackGuid");
    private static final Set<String> COLOR_KEYS = Set.of("red", "green", "blue", "alpha");
    private static final Set<String> CALC_ORDER_UPDATE_KEYS = Set.of("headControllerGuid", "enabled");
    private static final Set<String> POINT_SPEC_KEYS =
            Set.of("pointGuid", "kind", "drawableId", "triangle", "canvasPosition");
    private static final Set<String> POINT_POSITION_KEYS = Set.of("drawableId", "triangle", "canvasPosition");
    private static final Set<String> TRIANGLE_KEYS =
            Set.of("vertexIndex1", "weight1", "vertexIndex2", "weight2", "vertexIndex3", "weight3");
    private static final Set<String> POINT2_KEYS = Set.of("x", "y");

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    /**
     * Creates a new {@code McpParameterControllerDomain} instance.
     *
     * @param execution the execution
     * @param contextSupplier the context supplier
     */
    public McpParameterControllerDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.2.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.parameter-controller.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "list",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads Parameter Controllers on the active model track with a fresh "
                                                        + "state token."),
                                        McpVersionSupport.OperationSupport.available(
                                                "export_json",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Exports the active track's Parameter Controllers as "
                                                        + ".paramctrl3.json without opening any UI dialog."),
                                        McpVersionSupport.OperationSupport.available(
                                                "calculation_order",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads ordered Parameter Controller calculation groups when "
                                                        + "includeCalculationOrder=true."),
                                        McpVersionSupport.OperationSupport.available(
                                                "preview_cache_frame",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Checks whether the non-destructive PreviewSceneCache holds a valid "
                                                        + "cached entry for previewCacheFrame."),
                                        McpVersionSupport.OperationSupport.available(
                                                "preview_cache_range",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Counts valid non-destructive PreviewSceneCache entries within "
                                                        + "previewCacheRange {startFrame, endFrame}."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.parameter-controller.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_UPSERT_CONTROLLER,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Creates or updates one Single-point or Direction Parameter "
                                                        + "Controller with optional target tracking (0–100) and joins "
                                                        + "active authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_REMOVE_CONTROLLER,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Removes one Parameter Controller by GUID and joins active authoring "
                                                        + "transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_IMPORT_JSON,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Imports a .paramctrl3.json document headlessly and joins active "
                                                        + "authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_CONVERT_TO_LINE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Converts two single-point Parameter Controllers into a Line "
                                                        + "Parameter Controller with native Undo admission and joins "
                                                        + "active authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_SPLIT_LINE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Splits a Line Parameter Controller into two single-point "
                                                        + "controllers with native Undo admission and joins active "
                                                        + "authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_REVERSE_LINE_DIRECTION,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Reverses the direction of a Line Parameter Controller with native "
                                                        + "Undo admission and joins active authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_SET_CALCULATION_ORDER,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Reorders or toggles Parameter Controller calculation groups with "
                                                        + "native Undo admission and joins active authoring "
                                                        + "transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_BAKE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Runs a synchronous headless permanent Parameter Controller bake into "
                                                        + "the active animation scene timeline via AnimationBakingBridge "
                                                        + "(optionally filtered by headControllerGuids). Permanently "
                                                        + "overwrites target parameter keyframes; standalone timeline "
                                                        + "write (not modeling-transaction eligible)."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_PREVIEW_BAKE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Deprecated compatibility alias for permanent headless bake into the "
                                                        + "active animation scene timeline via AnimationBakingBridge. "
                                                        + "Standalone timeline write (not modeling-transaction "
                                                        + "eligible)."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_REFRESH_PREVIEW_CACHE,
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Refreshes the non-destructive PreviewSceneCache for the active "
                                                        + "animation scene without modifying permanent timeline "
                                                        + "keyframes."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_CLEAR_PREVIEW_CACHE,
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Clears the non-destructive PreviewSceneCache for the active animation "
                                                        + "scene without modifying permanent timeline keyframes."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_UPSERT_POINT,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Creates or updates an ArtMesh or InstantDrag Parameter Controller "
                                                        + "control point with native Undo admission."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_MOVE_POINT,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Moves an existing Parameter Controller control point's triangle "
                                                        + "binding or canvas position with native Undo admission."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_REMOVE_POINT,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Removes an unreferenced Parameter Controller control point with "
                                                        + "native Undo admission."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            if (!READ_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in parameter_controller.read");
            }
            final boolean includeJson = optionalBoolean(args, "includeJson", false);
            final boolean includeCalculationOrder = optionalBoolean(args, "includeCalculationOrder", false);
            final Integer previewCacheFrame = parseOptionalNonNegativeInt(args, "previewCacheFrame");
            final int[] previewCacheRange = args.get("previewCacheRange") == null
                    ? null
                    : parsePreviewCacheRange(args.get("previewCacheRange"));
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final ParameterControllers handle = active.model().parameterControllers();
            final List<Map<String, Object>> controllers = projectControllers(handle.controllers());
            final List<Map<String, Object>> points = projectPoints(handle.points());
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", active.binding());
            output.put("controllerCount", controllers.size());
            output.put("controllers", controllers);
            output.put("pointCount", points.size());
            output.put("points", points);
            if (includeJson) {
                output.put("json", handle.exportJson());
            }
            if (includeCalculationOrder) {
                output.put("calculationOrder", projectCalculationOrder(handle.calculationOrder()));
            }
            if (previewCacheFrame != null) {
                output.put("hasPreviewCacheForFrame", handle.hasPreviewCacheForFrame(previewCacheFrame));
            }
            if (previewCacheRange != null) {
                output.put(
                        "previewCachedFrameCount",
                        handle.countPreviewCachedFrames(previewCacheRange[0], previewCacheRange[1]));
            }
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            if (!APPLY_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in parameter_controller.apply");
            }
            final Map<String, Object> expectedState = parseStrictWave1State(args.get("expectedState"));
            final String operation = requiredText(args, "operation");
            if (!OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", OPERATIONS));
            }

            ParameterControllers.ControllerSpec upsertSpec = null;
            String removeGuid = null;
            String importJsonPayload = null;
            String startGuid = null;
            String endGuid = null;
            String lineGuid = null;
            List<ParameterControllers.CalculationOrderUpdate> calcOrderUpdates = null;
            List<String> bakeHeadControllerGuids = null;
            ParameterControllers.PointSpec upsertPointSpec = null;
            String movePointGuid = null;
            ParameterControllers.PointPosition movePointPosition = null;
            String removePointGuid = null;

            switch (operation) {
                case OP_UPSERT_CONTROLLER -> {
                    requireAllowedArgs(
                            args,
                            Set.of(
                                    "expectedState",
                                    "operation",
                                    "controllerGuid",
                                    "name",
                                    "kind",
                                    "standAlone",
                                    "controlParameterIds",
                                    "targetTracking",
                                    "pointGuids",
                                    "points",
                                    "pointColor",
                                    "selectLock"),
                            operation);
                    final String controllerGuid = optionalText(args, "controllerGuid");
                    final String name = requiredText(args, "name");
                    final String kindName = requiredText(args, "kind");
                    if (!CONTROLLER_KINDS.contains(kindName)) {
                        throw new IllegalArgumentException(
                                "kind must be one of " + String.join(", ", CONTROLLER_KINDS));
                    }
                    final boolean standAlone = optionalBoolean(args, "standAlone", false);
                    final List<ParameterId> controlParams = parseParameterIds(args.get("controlParameterIds"));
                    final ParameterControllerTargetTracking tracking =
                            args.containsKey("targetTracking") && args.get("targetTracking") != null
                                    ? parseTargetTracking(args.get("targetTracking"))
                                    : null;
                    final List<String> pointGuids = parsePointGuids(args.get("pointGuids"));
                    final List<ParameterControllers.PointSpec> inlinePoints = parsePointSpecs(args.get("points"));
                    final Color pointColor =
                            args.get("pointColor") == null ? null : parseColor(args.get("pointColor"), "pointColor");
                    final Boolean selectLock = parseOptionalBoolean(args, "selectLock");
                    upsertSpec = new ParameterControllers.ControllerSpec(
                            controllerGuid,
                            name,
                            ParameterControllerKind.valueOf(kindName),
                            standAlone,
                            controlParams,
                            tracking,
                            pointGuids,
                            inlinePoints,
                            pointColor,
                            selectLock);
                }
                case OP_REMOVE_CONTROLLER -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "controllerGuid"), operation);
                    removeGuid = requiredText(args, "controllerGuid");
                }
                case OP_IMPORT_JSON -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "json"), operation);
                    importJsonPayload = requiredJson(args, "json");
                }
                case OP_CONVERT_TO_LINE -> {
                    requireAllowedArgs(
                            args,
                            Set.of("expectedState", "operation", "startControllerGuid", "endControllerGuid"),
                            operation);
                    startGuid = requiredText(args, "startControllerGuid");
                    endGuid = requiredText(args, "endControllerGuid");
                }
                case OP_SPLIT_LINE, OP_REVERSE_LINE_DIRECTION -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "lineControllerGuid"), operation);
                    lineGuid = requiredText(args, "lineControllerGuid");
                }
                case OP_SET_CALCULATION_ORDER -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "calculationOrder"), operation);
                    calcOrderUpdates = parseCalculationOrderUpdates(args.get("calculationOrder"));
                }
                case OP_BAKE -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "headControllerGuids"), operation);
                    if (args.containsKey("headControllerGuids") && args.get("headControllerGuids") != null) {
                        bakeHeadControllerGuids = parseHeadControllerGuids(args.get("headControllerGuids"));
                    }
                }
                case OP_PREVIEW_BAKE, OP_REFRESH_PREVIEW_CACHE, OP_CLEAR_PREVIEW_CACHE ->
                    requireAllowedArgs(args, Set.of("expectedState", "operation"), operation);
                case OP_UPSERT_POINT -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "point"), operation);
                    upsertPointSpec = parsePointSpec(args.get("point"), "point");
                }
                case OP_MOVE_POINT -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "pointGuid", "position"), operation);
                    movePointGuid = requiredText(args, "pointGuid");
                    movePointPosition = parsePointPosition(args.get("position"));
                }
                case OP_REMOVE_POINT -> {
                    requireAllowedArgs(args, Set.of("expectedState", "operation", "pointGuid"), operation);
                    removePointGuid = requiredText(args, "pointGuid");
                }
                default ->
                    throw new IllegalArgumentException("operation must be one of " + String.join(", ", OPERATIONS));
            }

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesStrictWave1State(expectedState, active.binding())) {
                return wave1Error(
                        "STALE_STATE",
                        "Document, model, or history state changed since expectedState was captured; re-read "
                                + "parameter_controller.read.");
            }

            final CubismModel model = active.model();
            final ParameterControllers controllersHandle = model.parameterControllers();
            String createdGuid = null;
            List<String> createdGuids = null;
            String affectedPointGuid = null;
            ParameterControllers.PreviewBakeResult bakeResult = null;
            ParameterControllers.PreviewBakeResult previewBakeResult = null;
            Boolean previewCacheRefreshed = null;
            Boolean previewCacheCleared = null;
            switch (operation) {
                case OP_UPSERT_CONTROLLER -> controllersHandle.upsertController(upsertSpec);
                case OP_REMOVE_CONTROLLER -> controllersHandle.removeController(removeGuid);
                case OP_IMPORT_JSON -> controllersHandle.importJson(importJsonPayload);
                case OP_CONVERT_TO_LINE -> createdGuid = controllersHandle.convertToLineController(startGuid, endGuid);
                case OP_SPLIT_LINE -> createdGuids = controllersHandle.splitLineController(lineGuid);
                case OP_REVERSE_LINE_DIRECTION ->
                    createdGuid = controllersHandle.reverseLineControllerDirection(lineGuid);
                case OP_SET_CALCULATION_ORDER -> controllersHandle.setCalculationOrder(calcOrderUpdates);
                case OP_BAKE ->
                    bakeResult = bakeHeadControllerGuids == null
                            ? controllersHandle.bake()
                            : controllersHandle.bake(bakeHeadControllerGuids);
                case OP_PREVIEW_BAKE -> previewBakeResult = invokeLegacyPreviewBake(controllersHandle);
                case OP_REFRESH_PREVIEW_CACHE -> previewCacheRefreshed = controllersHandle.refreshPreviewCache();
                case OP_CLEAR_PREVIEW_CACHE -> {
                    controllersHandle.clearPreviewCache();
                    previewCacheCleared = Boolean.TRUE;
                }
                case OP_UPSERT_POINT -> affectedPointGuid = controllersHandle.upsertPoint(upsertPointSpec);
                case OP_MOVE_POINT -> {
                    controllersHandle.movePoint(movePointGuid, movePointPosition);
                    affectedPointGuid = movePointGuid;
                }
                case OP_REMOVE_POINT -> {
                    controllersHandle.removePoint(removePointGuid);
                    affectedPointGuid = removePointGuid;
                }
                default -> throw new IllegalArgumentException("Unsupported operation: " + operation);
            }

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", operation);
            if (removeGuid != null) {
                output.put("controllerGuid", removeGuid);
            } else if (upsertSpec != null && upsertSpec.controllerGuid() != null) {
                output.put("controllerGuid", upsertSpec.controllerGuid());
            }
            if (createdGuid != null) {
                output.put("createdControllerGuid", createdGuid);
            }
            if (createdGuids != null) {
                output.put("createdControllerGuids", createdGuids);
            }
            if (affectedPointGuid != null) {
                output.put("pointGuid", affectedPointGuid);
            }
            if (bakeResult != null) {
                output.put("bake", projectBakeResult(bakeResult));
            }
            if (previewBakeResult != null) {
                output.put("previewBake", projectBakeResult(previewBakeResult));
            }
            if (previewCacheRefreshed != null) {
                output.put("previewCacheRefreshed", previewCacheRefreshed);
            }
            if (previewCacheCleared != null) {
                output.put("previewCacheCleared", previewCacheCleared);
            }
            output.put(
                    "undoEnvelope",
                    (OP_REFRESH_PREVIEW_CACHE.equals(operation) || OP_CLEAR_PREVIEW_CACHE.equals(operation))
                            ? "NONE"
                            : "STANDALONE_NATIVE_UNDO");
            try {
                final McpStoredAuthoringDomain.Context after = contextSupplier.get();
                output.put("state", after.binding());
                final ParameterControllers afterHandle = after.model().parameterControllers();
                final List<Map<String, Object>> controllers = projectControllers(afterHandle.controllers());
                final List<Map<String, Object>> points = projectPoints(afterHandle.points());
                output.put("controllerCount", controllers.size());
                output.put("controllers", controllers);
                output.put("pointCount", points.size());
                output.put("points", points);
                if (OP_SET_CALCULATION_ORDER.equals(operation)) {
                    output.put("calculationOrder", projectCalculationOrder(afterHandle.calculationOrder()));
                }
            } catch (RuntimeException readbackFailure) {
                output.put("readbackUnavailable", true);
            }
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private static void requireAllowedArgs(
            final Map<String, Object> args, final Set<String> allowed, final String operation) {
        for (final Map.Entry<String, Object> entry : args.entrySet()) {
            if (entry.getValue() != null && !allowed.contains(entry.getKey())) {
                throw new IllegalArgumentException(entry.getKey() + " must not be supplied for " + operation);
            }
        }
    }

    private static List<Map<String, Object>> projectCalculationOrder(
            final List<ParameterControllers.CalculationOrderEntry> entries) {
        final List<Map<String, Object>> rows = new ArrayList<>(entries.size());
        for (final ParameterControllers.CalculationOrderEntry entry : entries) {
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("trackGuid", entry.trackGuid());
            row.put("headControllerGuid", entry.headControllerGuid());
            row.put("controllerGuids", entry.controllerGuids());
            row.put("enabled", entry.enabled());
            rows.add(Collections.unmodifiableMap(row));
        }
        return Collections.unmodifiableList(rows);
    }

    private static List<ParameterControllers.CalculationOrderUpdate> parseCalculationOrderUpdates(final Object raw) {
        if (!(raw instanceof List<?> items) || items.isEmpty()) {
            throw new IllegalArgumentException(
                    "calculationOrder must be a non-empty array of {headControllerGuid, enabled} objects");
        }
        final List<ParameterControllers.CalculationOrderUpdate> updates = new ArrayList<>(items.size());
        for (final Object item : items) {
            final Map<String, Object> map = requireObject(item, "calculationOrder[]", CALC_ORDER_UPDATE_KEYS);
            final String headGuid = requiredText(map, "headControllerGuid");
            if (!map.containsKey("enabled") || !(map.get("enabled") instanceof Boolean enabled)) {
                throw new IllegalArgumentException("calculationOrder[].enabled must be a boolean");
            }
            updates.add(new ParameterControllers.CalculationOrderUpdate(headGuid, enabled));
        }
        return List.copyOf(updates);
    }

    private static List<Map<String, Object>> projectControllers(final List<ParameterControllerMarker> markers) {
        final List<Map<String, Object>> rows = new ArrayList<>(markers.size());
        for (final ParameterControllerMarker marker : markers) {
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("guid", marker.guid());
            row.put("name", marker.name());
            row.put("kind", marker.kind().name());
            row.put("standAlone", marker.standAlone());
            row.put(
                    "controlParameterIds",
                    marker.controlParameterIds().stream()
                            .map(ParameterId::value)
                            .toList());
            row.put("pointGuids", marker.pointGuids());
            marker.targetTracking().ifPresent(tracking -> {
                final Map<String, Object> t = new LinkedHashMap<>();
                t.put("targetControllerGuid", tracking.targetControllerGuid());
                t.put("weight", tracking.weight());
                if (tracking.mode() != null) {
                    t.put("mode", tracking.mode().name());
                }
                t.put("enablePreStartContact", tracking.enablePreStartContact());
                t.put("enablePostEndContact", tracking.enablePostEndContact());
                if (tracking.targetTrackGuid() != null) {
                    t.put("targetTrackGuid", tracking.targetTrackGuid());
                }
                row.put("targetTracking", Collections.unmodifiableMap(t));
            });
            marker.pointColor().ifPresent(color -> {
                final Map<String, Object> c = new LinkedHashMap<>();
                c.put("red", color.red());
                c.put("green", color.green());
                c.put("blue", color.blue());
                c.put("alpha", color.alpha());
                row.put("pointColor", Collections.unmodifiableMap(c));
            });
            marker.selectLock().ifPresent(locked -> row.put("selectLock", locked));
            rows.add(Collections.unmodifiableMap(row));
        }
        return Collections.unmodifiableList(rows);
    }

    private static List<ParameterId> parseParameterIds(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> items)) {
            throw new IllegalArgumentException("controlParameterIds must be an array of parameter ID strings");
        }
        final List<ParameterId> ids = new ArrayList<>(items.size());
        for (final Object item : items) {
            if (!(item instanceof String value) || value.isBlank() || value.length() > MAX_ID_LENGTH) {
                throw new IllegalArgumentException(
                        "controlParameterIds entries must be non-blank strings up to " + MAX_ID_LENGTH + " chars");
            }
            ids.add(new ParameterId(value));
        }
        return List.copyOf(ids);
    }

    private static ParameterControllerTargetTracking parseTargetTracking(final Object raw) {
        final Map<String, Object> map = requireObject(raw, "targetTracking", TRACKING_KEYS);
        final String targetGuid = requiredText(map, "targetControllerGuid");
        final float weight = requiredFiniteFloat(map, "weight", "targetTracking");
        final String modeName = optionalText(map, "mode");
        final ParameterControllerAssessorMode mode;
        if (modeName != null) {
            if (!ASSESSOR_MODES.contains(modeName)) {
                throw new IllegalArgumentException(
                        "targetTracking.mode must be one of " + String.join(", ", ASSESSOR_MODES));
            }
            mode = ParameterControllerAssessorMode.valueOf(modeName);
        } else {
            mode = null;
        }
        final boolean enablePreStartContact = optionalBoolean(map, "enablePreStartContact", false);
        final boolean enablePostEndContact = optionalBoolean(map, "enablePostEndContact", false);
        final String targetTrackGuid = optionalText(map, "targetTrackGuid");
        return new ParameterControllerTargetTracking(
                targetGuid, weight, mode, enablePreStartContact, enablePostEndContact, targetTrackGuid);
    }

    private static Color parseColor(final Object raw, final String fieldName) {
        final Map<String, Object> map = requireObject(raw, fieldName, COLOR_KEYS);
        final float red = requiredFiniteFloat(map, "red", fieldName);
        final float green = requiredFiniteFloat(map, "green", fieldName);
        final float blue = requiredFiniteFloat(map, "blue", fieldName);
        final float alpha = requiredFiniteFloat(map, "alpha", fieldName);
        return new Color(red, green, blue, alpha);
    }

    private static Boolean parseOptionalBoolean(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Boolean value)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return value;
    }

    private static List<Map<String, Object>> projectPoints(final List<ParameterControllerPoint> points) {
        final List<Map<String, Object>> rows = new ArrayList<>(points.size());
        for (final ParameterControllerPoint point : points) {
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("pointGuid", point.pointGuid());
            row.put("kind", point.kind().name());
            row.put("canUseEffector", point.canUseEffector());
            if (point.drawableId() != null) {
                row.put("drawableId", point.drawableId());
            }
            if (point.triangle() != null) {
                final ParameterControllerTrianglePoint tri = point.triangle();
                final Map<String, Object> t = new LinkedHashMap<>();
                t.put("vertexIndex1", tri.vertexIndex1());
                t.put("weight1", tri.weight1());
                t.put("vertexIndex2", tri.vertexIndex2());
                t.put("weight2", tri.weight2());
                t.put("vertexIndex3", tri.vertexIndex3());
                t.put("weight3", tri.weight3());
                row.put("triangle", Collections.unmodifiableMap(t));
            }
            if (point.canvasPosition() != null) {
                final Map<String, Object> pos = new LinkedHashMap<>();
                pos.put("x", point.canvasPosition().x());
                pos.put("y", point.canvasPosition().y());
                row.put("canvasPosition", Collections.unmodifiableMap(pos));
            }
            rows.add(Collections.unmodifiableMap(row));
        }
        return Collections.unmodifiableList(rows);
    }

    private static List<String> parsePointGuids(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> items)) {
            throw new IllegalArgumentException("pointGuids must be an array of point GUID strings");
        }
        final List<String> guids = new ArrayList<>(items.size());
        for (final Object item : items) {
            if (!(item instanceof String value) || value.isBlank() || value.length() > MAX_ID_LENGTH) {
                throw new IllegalArgumentException(
                        "pointGuids entries must be non-blank strings up to " + MAX_ID_LENGTH + " chars");
            }
            guids.add(value);
        }
        return List.copyOf(guids);
    }

    private static List<ParameterControllers.PointSpec> parsePointSpecs(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> items)) {
            throw new IllegalArgumentException("points must be an array of control-point specification objects");
        }
        final List<ParameterControllers.PointSpec> specs = new ArrayList<>(items.size());
        for (final Object item : items) {
            specs.add(parsePointSpec(item, "points[]"));
        }
        return List.copyOf(specs);
    }

    private static ParameterControllers.PointSpec parsePointSpec(final Object raw, final String fieldName) {
        final Map<String, Object> map = requireObject(raw, fieldName, POINT_SPEC_KEYS);
        final String pointGuid = optionalText(map, "pointGuid");
        final String kindName = requiredText(map, "kind");
        if (!WRITABLE_POINT_KINDS.contains(kindName)) {
            throw new IllegalArgumentException(
                    fieldName + ".kind must be one of " + String.join(", ", WRITABLE_POINT_KINDS));
        }
        final String drawableId = optionalText(map, "drawableId");
        final ParameterControllerTrianglePoint triangle =
                map.get("triangle") == null ? null : parseTriangle(map.get("triangle"), fieldName + ".triangle");
        final Point2 canvasPosition = map.get("canvasPosition") == null
                ? null
                : parsePoint2(map.get("canvasPosition"), fieldName + ".canvasPosition");
        return new ParameterControllers.PointSpec(
                pointGuid, ParameterControllerPointKind.valueOf(kindName), drawableId, triangle, canvasPosition);
    }

    private static ParameterControllers.PointPosition parsePointPosition(final Object raw) {
        final Map<String, Object> map = requireObject(raw, "position", POINT_POSITION_KEYS);
        final String drawableId = optionalText(map, "drawableId");
        final ParameterControllerTrianglePoint triangle =
                map.get("triangle") == null ? null : parseTriangle(map.get("triangle"), "position.triangle");
        final Point2 canvasPosition = map.get("canvasPosition") == null
                ? null
                : parsePoint2(map.get("canvasPosition"), "position.canvasPosition");
        return new ParameterControllers.PointPosition(drawableId, triangle, canvasPosition);
    }

    private static ParameterControllerTrianglePoint parseTriangle(final Object raw, final String fieldName) {
        final Map<String, Object> map = requireObject(raw, fieldName, TRIANGLE_KEYS);
        final int v1 = requiredNonNegativeInt(map, "vertexIndex1", fieldName);
        final double w1 = requiredFiniteDouble(map, "weight1", fieldName);
        final int v2 = requiredNonNegativeInt(map, "vertexIndex2", fieldName);
        final double w2 = requiredFiniteDouble(map, "weight2", fieldName);
        final int v3 = requiredNonNegativeInt(map, "vertexIndex3", fieldName);
        final double w3 = requiredFiniteDouble(map, "weight3", fieldName);
        return new ParameterControllerTrianglePoint(v1, w1, v2, w2, v3, w3);
    }

    private static Point2 parsePoint2(final Object raw, final String fieldName) {
        final Map<String, Object> map = requireObject(raw, fieldName, POINT2_KEYS);
        final float x = requiredFiniteFloat(map, "x", fieldName);
        final float y = requiredFiniteFloat(map, "y", fieldName);
        return new Point2(x, y);
    }

    @SuppressWarnings("deprecation")
    private static ParameterControllers.PreviewBakeResult invokeLegacyPreviewBake(
            final ParameterControllers controllersHandle) {
        return controllersHandle.previewBake();
    }

    private static Map<String, Object> projectBakeResult(final ParameterControllers.PreviewBakeResult result) {
        final Map<String, Object> bakeMap = new LinkedHashMap<>();
        bakeMap.put("bakedGroupCount", result.bakedGroupCount());
        bakeMap.put("bakedHeadControllerGuids", result.bakedHeadControllerGuids());
        bakeMap.put("succeeded", result.succeeded());
        return Collections.unmodifiableMap(bakeMap);
    }

    private static List<String> parseHeadControllerGuids(final Object raw) {
        if (!(raw instanceof List<?> items)) {
            throw new IllegalArgumentException("headControllerGuids must be an array of controller GUID strings");
        }
        final List<String> guids = new ArrayList<>(items.size());
        for (final Object item : items) {
            if (!(item instanceof String value) || value.isBlank() || value.length() > MAX_ID_LENGTH) {
                throw new IllegalArgumentException(
                        "headControllerGuids entries must be non-blank strings up to " + MAX_ID_LENGTH + " chars");
            }
            guids.add(value);
        }
        return List.copyOf(guids);
    }

    private static Integer parseOptionalNonNegativeInt(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a non-negative integer");
        }
        final double d = number.doubleValue();
        if (!Double.isFinite(d) || d != Math.rint(d) || d < 0 || d > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(key + " must be a non-negative integer");
        }
        return number.intValue();
    }

    private static int[] parsePreviewCacheRange(final Object raw) {
        final Map<String, Object> map = requireObject(raw, "previewCacheRange", PREVIEW_CACHE_RANGE_KEYS);
        final int startFrame = requiredNonNegativeInt(map, "startFrame", "previewCacheRange");
        final int endFrame = requiredNonNegativeInt(map, "endFrame", "previewCacheRange");
        if (endFrame < startFrame) {
            throw new IllegalArgumentException("previewCacheRange.endFrame must be >= startFrame");
        }
        return new int[] {startFrame, endFrame};
    }

    private static int requiredNonNegativeInt(
            final Map<String, Object> map, final String key, final String parentField) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(parentField + "." + key + " must be a non-negative integer");
        }
        final double d = number.doubleValue();
        if (!Double.isFinite(d) || d != Math.rint(d) || d < 0 || d > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(parentField + "." + key + " must be a non-negative integer");
        }
        return number.intValue();
    }

    private static String requiredJson(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof String value) || value.isBlank() || value.length() > MAX_JSON_LENGTH) {
            throw new IllegalArgumentException(
                    key + " must be a non-blank JSON string up to " + MAX_JSON_LENGTH + " chars");
        }
        return value;
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        return wave1Error(
                failure,
                "Target parameter controller or track not found",
                "Parameter Controller authoring is unavailable on this Cubism Editor version",
                "Invalid Parameter Controller request",
                "Parameter Controller operation failed");
    }

    private static Map<String, Object> colorSchema() {
        final Map<String, Object> channel = Map.of("type", "number");
        return object(
                linked(entry("red", channel), entry("green", channel), entry("blue", channel), entry("alpha", channel)),
                List.of("red", "green", "blue", "alpha"));
    }

    private static Map<String, Object> targetTrackingSchema() {
        return object(
                linked(
                        entry("targetControllerGuid", text(MAX_ID_LENGTH)),
                        entry("weight", Map.of("type", "number", "minimum", 0, "maximum", 100)),
                        entry("mode", Map.of("type", "string", "enum", ASSESSOR_MODES)),
                        entry("enablePreStartContact", Map.of("type", "boolean")),
                        entry("enablePostEndContact", Map.of("type", "boolean")),
                        entry("targetTrackGuid", text(MAX_ID_LENGTH))),
                List.of("targetControllerGuid", "weight"));
    }

    private static Map<String, Object> controllerSchema() {
        return object(
                linked(
                        entry("guid", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("kind", Map.of("type", "string", "enum", CONTROLLER_KINDS)),
                        entry("standAlone", Map.of("type", "boolean")),
                        entry("controlParameterIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("pointGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("targetTracking", targetTrackingSchema()),
                        entry("pointColor", colorSchema()),
                        entry("selectLock", Map.of("type", "boolean"))),
                List.of("guid", "name", "kind", "standAlone", "controlParameterIds", "pointGuids"));
    }

    private static Map<String, Object> calculationOrderEntrySchema() {
        return object(
                linked(
                        entry("trackGuid", text(MAX_ID_LENGTH)),
                        entry("headControllerGuid", text(MAX_ID_LENGTH)),
                        entry("controllerGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("enabled", Map.of("type", "boolean"))),
                List.of("trackGuid", "headControllerGuid", "controllerGuids", "enabled"));
    }

    private static Map<String, Object> calculationOrderUpdateSchema() {
        return object(
                linked(entry("headControllerGuid", text(MAX_ID_LENGTH)), entry("enabled", Map.of("type", "boolean"))),
                List.of("headControllerGuid", "enabled"));
    }

    private static Map<String, Object> previewBakeSchema() {
        return object(
                linked(
                        entry("bakedGroupCount", nonNegativeInteger()),
                        entry("bakedHeadControllerGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("succeeded", Map.of("type", "boolean"))),
                List.of("bakedGroupCount", "bakedHeadControllerGuids", "succeeded"));
    }

    private static Map<String, Object> point2Schema() {
        return object(
                linked(entry("x", Map.of("type", "number")), entry("y", Map.of("type", "number"))), List.of("x", "y"));
    }

    private static Map<String, Object> triangleSchema() {
        return object(
                linked(
                        entry("vertexIndex1", nonNegativeInteger()),
                        entry("weight1", Map.of("type", "number")),
                        entry("vertexIndex2", nonNegativeInteger()),
                        entry("weight2", Map.of("type", "number")),
                        entry("vertexIndex3", nonNegativeInteger()),
                        entry("weight3", Map.of("type", "number"))),
                List.of("vertexIndex1", "weight1", "vertexIndex2", "weight2", "vertexIndex3", "weight3"));
    }

    private static Map<String, Object> pointOutputSchema() {
        return object(
                linked(
                        entry("pointGuid", text(MAX_ID_LENGTH)),
                        entry("kind", Map.of("type", "string", "enum", POINT_KINDS)),
                        entry("canUseEffector", Map.of("type", "boolean")),
                        entry("drawableId", text(MAX_ID_LENGTH)),
                        entry("triangle", triangleSchema()),
                        entry("canvasPosition", point2Schema())),
                List.of("pointGuid", "kind", "canUseEffector"));
    }

    private static Map<String, Object> pointSpecSchema() {
        return object(
                linked(
                        entry("pointGuid", text(MAX_ID_LENGTH)),
                        entry("kind", Map.of("type", "string", "enum", WRITABLE_POINT_KINDS)),
                        entry("drawableId", text(MAX_ID_LENGTH)),
                        entry("triangle", triangleSchema()),
                        entry("canvasPosition", point2Schema())),
                List.of("kind"));
    }

    private static Map<String, Object> pointPositionSchema() {
        return object(
                linked(
                        entry("drawableId", text(MAX_ID_LENGTH)),
                        entry("triangle", triangleSchema()),
                        entry("canvasPosition", point2Schema())),
                List.of());
    }

    private static Map<String, Object> previewCacheRangeSchema() {
        return object(
                linked(entry("startFrame", nonNegativeInteger()), entry("endFrame", nonNegativeInteger())),
                List.of("startFrame", "endFrame"));
    }

    private static Map<String, Object> readOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("state", strictWave1Schema()),
                        entry("controllerCount", nonNegativeInteger()),
                        entry("controllers", Map.of("type", "array", "items", controllerSchema())),
                        entry("pointCount", nonNegativeInteger()),
                        entry("points", Map.of("type", "array", "items", pointOutputSchema())),
                        entry("json", Map.of("type", "string")),
                        entry("calculationOrder", Map.of("type", "array", "items", calculationOrderEntrySchema())),
                        entry("hasPreviewCacheForFrame", Map.of("type", "boolean")),
                        entry("previewCachedFrameCount", nonNegativeInteger()),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> applyOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("controllerGuid", text(MAX_ID_LENGTH)),
                        entry("createdControllerGuid", text(MAX_ID_LENGTH)),
                        entry("createdControllerGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("pointGuid", text(MAX_ID_LENGTH)),
                        entry("bake", previewBakeSchema()),
                        entry("previewBake", previewBakeSchema()),
                        entry("previewCacheRefreshed", Map.of("type", "boolean")),
                        entry("previewCacheCleared", Map.of("type", "boolean")),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("state", strictWave1Schema()),
                        entry("controllerCount", nonNegativeInteger()),
                        entry("controllers", Map.of("type", "array", "items", controllerSchema())),
                        entry("pointCount", nonNegativeInteger()),
                        entry("points", Map.of("type", "array", "items", pointOutputSchema())),
                        entry("calculationOrder", Map.of("type", "array", "items", calculationOrderEntrySchema())),
                        entry("readbackUnavailable", Map.of("type", "boolean")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> readDefinition() {
        return readToolDefinition(
                READ,
                "Read Parameter Controllers",
                "Reads Cubism 5.2+ Animation Parameter Controllers (Single-point and Direction) on Cubism "
                        + "5.2.00–5.3.05, optionally exports .paramctrl3.json, reads calculation order, or "
                        + "queries non-destructive PreviewSceneCache frame/range status headlessly, and returns "
                        + "a fresh state token for turboism.parameter_controller.apply.",
                object(
                        linked(
                                entry("includeJson", Map.of("type", "boolean")),
                                entry("includeCalculationOrder", Map.of("type", "boolean")),
                                entry("previewCacheFrame", nonNegativeInteger()),
                                entry("previewCacheRange", previewCacheRangeSchema())),
                        List.of()),
                readOutputSchema());
    }

    private static Map<String, Object> applyDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", strictWave1Schema()),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("controllerGuid", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("kind", Map.of("type", "string", "enum", CONTROLLER_KINDS)),
                        entry("standAlone", Map.of("type", "boolean")),
                        entry("controlParameterIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("targetTracking", targetTrackingSchema()),
                        entry("pointGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("points", Map.of("type", "array", "items", pointSpecSchema())),
                        entry("pointColor", colorSchema()),
                        entry("selectLock", Map.of("type", "boolean")),
                        entry("pointGuid", text(MAX_ID_LENGTH)),
                        entry("point", pointSpecSchema()),
                        entry("position", pointPositionSchema()),
                        entry("json", text(MAX_JSON_LENGTH)),
                        entry("startControllerGuid", text(MAX_ID_LENGTH)),
                        entry("endControllerGuid", text(MAX_ID_LENGTH)),
                        entry("lineControllerGuid", text(MAX_ID_LENGTH)),
                        entry("calculationOrder", Map.of("type", "array", "items", calculationOrderUpdateSchema())),
                        entry("headControllerGuids", Map.of("type", "array", "items", text(MAX_ID_LENGTH)))),
                List.of("expectedState", "operation"));

        return writeToolDefinition(
                APPLY,
                "Mutate, Reorder, Import, Bake, or Manage Preview Cache for Parameter Controllers",
                "Creates, updates, removes, converts/splits/reverses line controllers, reorders calculation "
                        + "groups, or headlessly imports (.paramctrl3.json) Cubism 5.2+ Animation Parameter "
                        + "Controllers on Cubism 5.2.00–5.3.05 with native Undo admission (joining active "
                        + "turboism.transaction.execute envelopes), runs standalone synchronous headless permanent "
                        + "bake (with optional headControllerGuids filtering; not modeling-transaction eligible), "
                        + "or refreshes/clears the non-destructive PreviewSceneCache. Requires a fresh "
                        + "expectedState token from turboism.parameter_controller.read.",
                inputSchema,
                applyOutputSchema());
    }
}
