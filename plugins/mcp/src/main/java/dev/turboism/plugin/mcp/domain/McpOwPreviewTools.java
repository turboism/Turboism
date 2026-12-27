package dev.turboism.plugin.mcp.domain;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.BackgroundColorSnapshot;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.CameraScaleReadResult;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.ColorRgba;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewActionResult;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewCapabilities;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewStateSnapshot;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Independent MCP tool domain for Cubism Original Workflow ({@code OWViewer}) preview canvas
 * camera, background color, translucent mode, and target FPS controls ({@value #TOOL}).
 */
public final class McpOwPreviewTools {

    /** Cross-package constant or field for tool. */
    public static final String TOOL = "turboism.ow.preview";

    private static final String ARG_ACTION = "action";
    private static final String ARG_SCALE = "scale";
    private static final String ARG_RED = "red";
    private static final String ARG_GREEN = "green";
    private static final String ARG_BLUE = "blue";
    private static final String ARG_ALPHA = "alpha";
    private static final String ARG_TRANSLUCENT = "translucent";
    private static final String ARG_FPS = "fps";

    private static final String ACTION_CAPABILITIES = "capabilities";
    private static final String ACTION_READ_STATE = "read_state";
    private static final String ACTION_GET_CAMERA_SCALE = "get_camera_scale";
    private static final String ACTION_SET_CAMERA_SCALE = "set_camera_scale";
    private static final String ACTION_SHOW_FULL_MODEL = "show_full_model";
    private static final String ACTION_CENTER_CAMERA = "center_camera";
    private static final String ACTION_CLEAR_MOUSE_MOTION = "clear_mouse_motion";
    private static final String ACTION_READ_BACKGROUND_COLOR = "read_background_color";
    private static final String ACTION_SET_BACKGROUND_COLOR = "set_background_color";
    private static final String ACTION_SET_TRANSLUCENT_BACKGROUND_COLOR = "set_translucent_background_color";
    private static final String ACTION_SET_TRANSLUCENT = "set_translucent";
    private static final String ACTION_SET_FPS = "set_fps";

    private static final List<String> ACTIONS = List.of(
            ACTION_CAPABILITIES,
            ACTION_READ_STATE,
            ACTION_GET_CAMERA_SCALE,
            ACTION_SET_CAMERA_SCALE,
            ACTION_SHOW_FULL_MODEL,
            ACTION_CENTER_CAMERA,
            ACTION_CLEAR_MOUSE_MOTION,
            ACTION_READ_BACKGROUND_COLOR,
            ACTION_SET_BACKGROUND_COLOR,
            ACTION_SET_TRANSLUCENT_BACKGROUND_COLOR,
            ACTION_SET_TRANSLUCENT,
            ACTION_SET_FPS);

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpOwPreviewTools} instance.
     *
     * @param cubism the cubism facade
     * @param execution the execution bridge
     */
    public McpOwPreviewTools(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Builds the tool catalog for Original Workflow preview controls.
     *
     * @return the tool catalog
     */
    public McpToolCatalog tools() {
        final List<String> versions = McpVersionMatrix.capability("cubism.ow.preview-diagnostics");
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpPhysicsDomain.toolDefinition(
                        TOOL,
                        "Control Original Workflow preview canvas camera, background, translucency, and FPS",
                        "Queries preview capabilities and controls camera scale, framing, centering, mouse motion "
                                + "reset, normal/translucent background colors, translucent mode, and target FPS in "
                                + "Cubism Original Workflow Viewer (OWViewer).",
                        inputSchema(),
                        false,
                        true),
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.exact(
                        "cubism.ow.preview-diagnostics",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_CAPABILITIES,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads Original Workflow preview capability flags."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_READ_STATE,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads current preview state snapshot."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_GET_CAMERA_SCALE,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.preview.camera_scale_read"),
                                        "Direct preview camera scale getter is present only on Cubism 5.3.05."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_SET_CAMERA_SCALE,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.preview.camera_scale_write"),
                                        "Sets preview camera scale (direct method on 5.2.03+, camera manager fallback on earlier releases)."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_SHOW_FULL_MODEL,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.preview.show_full_model"),
                                        "Fits the full model in the preview viewport on Cubism 5.2.03+."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_CENTER_CAMERA,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.preview.center_camera"),
                                        "Centers the preview camera on the canvas."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_CLEAR_MOUSE_MOTION,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.preview.clear_mouse_motion"),
                                        "Clears live mouse tracking motion in the preview viewport."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_READ_BACKGROUND_COLOR,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.preview.background_color"),
                                        "Reads normal, translucent, and active preview background colors."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_SET_BACKGROUND_COLOR,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.preview.background_color"),
                                        "Updates the normal preview background color."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_SET_TRANSLUCENT_BACKGROUND_COLOR,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.preview.translucent_background_color"),
                                        "Updates the translucent preview background color."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_SET_TRANSLUCENT,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.preview.translucent_mode"),
                                        "Toggles translucent preview mode."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_SET_FPS,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.preview.set_fps"),
                                        "Updates preview target FPS on Cubism 5.0.00..5.0.06 and 5.2.03..5.3.05."))),
                execution,
                this::dispatch)));
    }

    private OwPreviewService service() {
        return cubism.owPreview();
    }

    private Map<String, Object> dispatch(final Map<String, Object> args) {
        final String action = requiredText(args, ARG_ACTION);
        try {
            return switch (action) {
                case ACTION_CAPABILITIES -> {
                    final PreviewCapabilities caps =
                            execution.ui(() -> service().capabilities());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("capabilities", capabilitiesMap(caps));
                    yield envelope(out);
                }
                case ACTION_READ_STATE -> {
                    final PreviewStateSnapshot state =
                            execution.ui(() -> service().readState());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("cameraScale", state.cameraScale());
                    out.put("backgroundColor", colorMap(state.backgroundColor()));
                    out.put("translucent", state.translucent());
                    out.put("capabilities", capabilitiesMap(state.capabilities()));
                    yield envelope(out);
                }
                case ACTION_GET_CAMERA_SCALE -> {
                    final CameraScaleReadResult result =
                            execution.ui(() -> service().getCameraScale());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("supported", result.supported());
                    out.put("scale", result.scale());
                    out.put("unavailableReason", result.unavailableReason());
                    yield envelope(out);
                }
                case ACTION_SET_CAMERA_SCALE -> {
                    final float scale = requiredFloat(args, ARG_SCALE);
                    final PreviewActionResult result =
                            execution.ui(() -> service().setCameraScale(scale));
                    yield envelope(actionPayload(action, result));
                }
                case ACTION_SHOW_FULL_MODEL -> {
                    final PreviewActionResult result =
                            execution.ui(() -> service().showFullModel());
                    yield envelope(actionPayload(action, result));
                }
                case ACTION_CENTER_CAMERA -> {
                    final PreviewActionResult result =
                            execution.ui(() -> service().centerCamera());
                    yield envelope(actionPayload(action, result));
                }
                case ACTION_CLEAR_MOUSE_MOTION -> {
                    final PreviewActionResult result =
                            execution.ui(() -> service().clearMouseMotion());
                    yield envelope(actionPayload(action, result));
                }
                case ACTION_READ_BACKGROUND_COLOR -> {
                    final BackgroundColorSnapshot snapshot =
                            execution.ui(() -> service().readBackgroundColor());
                    yield envelope(bgPayload(action, snapshot));
                }
                case ACTION_SET_BACKGROUND_COLOR -> {
                    final ColorRgba color = parseColor(args);
                    final BackgroundColorSnapshot snapshot =
                            execution.ui(() -> service().setBackgroundColor(color));
                    yield envelope(bgPayload(action, snapshot));
                }
                case ACTION_SET_TRANSLUCENT_BACKGROUND_COLOR -> {
                    final ColorRgba color = parseColor(args);
                    final BackgroundColorSnapshot snapshot =
                            execution.ui(() -> service().setTranslucentBackgroundColor(color));
                    yield envelope(bgPayload(action, snapshot));
                }
                case ACTION_SET_TRANSLUCENT -> {
                    final boolean translucent = requiredBoolean(args, ARG_TRANSLUCENT);
                    final PreviewActionResult result =
                            execution.ui(() -> service().setTranslucent(translucent));
                    yield envelope(actionPayload(action, result));
                }
                case ACTION_SET_FPS -> {
                    final int fps = requiredInt(args, ARG_FPS);
                    final PreviewActionResult result =
                            execution.ui(() -> service().setFps(fps));
                    yield envelope(actionPayload(action, result));
                }
                default -> throw new IllegalArgumentException("action must be one of " + ACTIONS);
            };
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private static Map<String, Object> capabilitiesMap(final PreviewCapabilities caps) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("cameraScaleWriteSupported", caps.cameraScaleWriteSupported());
        out.put("cameraScaleReadSupported", caps.cameraScaleReadSupported());
        out.put("showFullModelSupported", caps.showFullModelSupported());
        out.put("centerCameraSupported", caps.centerCameraSupported());
        out.put("clearMouseMotionSupported", caps.clearMouseMotionSupported());
        out.put("backgroundColorSupported", caps.backgroundColorSupported());
        out.put("translucentBackgroundColorSupported", caps.translucentBackgroundColorSupported());
        out.put("translucentModeSupported", caps.translucentModeSupported());
        out.put("fpsSupported", caps.fpsSupported());
        out.put("cameraScaleListenerSupported", caps.cameraScaleListenerSupported());
        out.put("unavailableReason", caps.unavailableReason());
        return out;
    }

    private static Map<String, Object> actionPayload(final String action, final PreviewActionResult result) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("supported", result.supported());
        out.put("applied", result.applied());
        out.put("unavailableReason", result.unavailableReason());
        return out;
    }

    private static Map<String, Object> bgPayload(final String action, final BackgroundColorSnapshot snapshot) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("supported", snapshot.supported());
        out.put("currentColor", colorMap(snapshot.currentColor()));
        out.put("normalColor", colorMap(snapshot.normalColor()));
        out.put("translucentColor", colorMap(snapshot.translucentColor()));
        out.put("unavailableReason", snapshot.unavailableReason());
        return out;
    }

    private static Map<String, Object> colorMap(final ColorRgba color) {
        if (color == null) {
            return null;
        }
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("red", color.red());
        out.put("green", color.green());
        out.put("blue", color.blue());
        out.put("alpha", color.alpha());
        return out;
    }

    private static ColorRgba parseColor(final Map<String, Object> args) {
        final int r = requiredInt(args, ARG_RED);
        final int g = requiredInt(args, ARG_GREEN);
        final int b = requiredInt(args, ARG_BLUE);
        final Integer a = optionalInt(args, ARG_ALPHA);
        return new ColorRgba(r, g, b, a == null ? 255 : a);
    }

    private static float requiredFloat(final Map<String, Object> args, final String key) {
        final Object raw = args == null ? null : args.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a number");
        }
        return number.floatValue();
    }

    private static int requiredInt(final Map<String, Object> args, final String key) {
        final Object raw = args == null ? null : args.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        return number.intValue();
    }

    private static Integer optionalInt(final Map<String, Object> args, final String key) {
        final Object raw = args == null ? null : args.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        return number.intValue();
    }

    private static boolean requiredBoolean(final Map<String, Object> args, final String key) {
        final Object raw = args == null ? null : args.get(key);
        if (!(raw instanceof Boolean flag)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return flag;
    }

    private static String requiredText(final Map<String, Object> args, final String key) {
        final Object raw = args == null ? null : args.get(key);
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(key + " must be a non-empty string");
        }
        return text.trim();
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("error", failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
        return envelope(out);
    }

    private static Map<String, Object> inputSchema() {
        final Map<String, Object> channelSchema = Map.of("type", "integer", "minimum", 0, "maximum", 255);
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(ACTIONS)),
                        entry(ARG_SCALE, numberSchema()),
                        entry(ARG_RED, channelSchema),
                        entry(ARG_GREEN, channelSchema),
                        entry(ARG_BLUE, channelSchema),
                        entry(ARG_ALPHA, channelSchema),
                        entry(ARG_TRANSLUCENT, booleanSchema()),
                        entry(ARG_FPS, Map.of("type", "integer", "minimum", 1))),
                List.of(ARG_ACTION));
    }
}
