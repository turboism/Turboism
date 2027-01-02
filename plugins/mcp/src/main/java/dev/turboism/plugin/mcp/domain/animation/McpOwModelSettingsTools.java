package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.optionalBoolean;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.optionalFloat;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.optionalNonNegativeInt;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.optionalNullableBoolean;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.optionalTrimmedText;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.requiredTrimmedText;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteAdmission;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsCapabilities;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsUpdateRequest;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PartSettingSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PartSettingUpdate;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PhysicsApplyResult;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PhysicsSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureEdgeColorExtendRequest;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureEdgeColorExtendResult;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureEntrySnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.TextureSettingsUpdateRequest;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Independent MCP tool domain for Cubism Original Workflow ({@code OWViewer}) model, part,
 * physics, and texture settings ({@value #TOOL}).
 *
 * <p>Texture replacement reads require a capability-scoped {@link McpFileGrantDomain} grant and
 * pass {@link dev.turboism.sdk.ui.UserFileHandle} into {@link OwModelSettingsService}; raw
 * filesystem paths are never accepted.</p>
 */
public final class McpOwModelSettingsTools {

    /** Cross-package constant or field for tool. */
    public static final String TOOL = "turboism.ow.model_settings";

    private static final String ARG_ACTION = "action";
    private static final String ARG_DELTA_TIME_SECONDS = "deltaTimeSeconds";
    private static final String ARG_USE_OLD_BEZIER = "useOldBezier";
    private static final String ARG_RESET_PARTS_OPACITY = "resetPartsOpacity";
    private static final String ARG_PART_UPDATES = "partUpdates";
    private static final String ARG_PART_ID = "partId";
    private static final String ARG_OPACITY = "opacity";
    private static final String ARG_MIPMAP_ENABLED = "mipmapEnabled";
    private static final String ARG_TEXTURE_INDEX = "textureIndex";
    private static final String ARG_EXTEND_PIXELS = "extendPixels";
    private static final String ARG_GRANT_ID = "grantId";

    private static final String ACTION_CAPABILITIES = "capabilities";
    private static final String ACTION_READ_PHYSICS = "read_physics";
    private static final String ACTION_APPLY_PHYSICS = "apply_physics";
    private static final String ACTION_READ_MODEL = "read_model";
    private static final String ACTION_UPDATE_MODEL = "update_model";
    private static final String ACTION_READ_TEXTURES = "read_textures";
    private static final String ACTION_UPDATE_TEXTURES = "update_textures";
    private static final String ACTION_EXTEND_TEXTURE_EDGE_COLOR = "extend_texture_edge_color";

    private static final List<String> ACTIONS = List.of(
            ACTION_CAPABILITIES,
            ACTION_READ_PHYSICS,
            ACTION_APPLY_PHYSICS,
            ACTION_READ_MODEL,
            ACTION_UPDATE_MODEL,
            ACTION_READ_TEXTURES,
            ACTION_UPDATE_TEXTURES,
            ACTION_EXTEND_TEXTURE_EDGE_COLOR);

    private static final Set<String> TEXTURE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "bmp", "tga", "webp");

    private static final int MAX_NAME_LENGTH = 256;
    private static final int MAX_PART_UPDATES = 4096;
    private static final int MAX_TEXTURE_INDEX = 256;
    private static final float DEFAULT_DELTA_TIME_SECONDS = 1.0f / 60.0f;

    private final CubismFacade cubism;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpOwModelSettingsTools} instance.
     *
     * @param cubism the cubism
     * @param grants the grants
     * @param execution the execution
     */
    public McpOwModelSettingsTools(
            final CubismFacade cubism, final McpFileGrantDomain grants, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions = McpVersionMatrix.capability("cubism.ow.model-settings");
        final List<String> modelVersions = McpVersionMatrix.operationStep("ow.model_settings.model");
        final List<String> physicsVersions = McpVersionMatrix.operationStep("ow.model_settings.physics");
        final List<String> textureVersions = McpVersionMatrix.operationStep("ow.model_settings.texture_settings");
        final List<String> edgeColorVersions = McpVersionMatrix.operationStep("ow.model_settings.edge_color_extension");
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpPhysicsDomain.toolDefinition(
                        TOOL,
                        "Manage Original Workflow model, part, physics, and texture settings",
                        "Queries capabilities, reads and updates model/part settings, evaluates live physics "
                                + "steps, and reads or updates texture settings (with explicit capability degradation "
                                + "on Cubism 5.0.00..5.0.02) in Cubism Original Workflow Viewer (OWViewer).",
                        inputSchema(),
                        false,
                        true),
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.exact(
                        "cubism.ow.model-settings",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_CAPABILITIES,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Queries Original Workflow model-settings capability flags."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_READ_PHYSICS,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        physicsVersions,
                                        "Reads loaded physics settings in Original Workflow Viewer."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_APPLY_PHYSICS,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        physicsVersions,
                                        "Evaluates one live physics step against the active model."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_READ_MODEL,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        modelVersions,
                                        "Reads Original Workflow model and part opacity settings."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_UPDATE_MODEL,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        modelVersions,
                                        "Updates Original Workflow model and part opacity settings."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_READ_TEXTURES,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        textureVersions,
                                        "Texture setting widget is available on Cubism 5.0.03+."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_UPDATE_TEXTURES,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        textureVersions,
                                        "Texture setting updates are available on Cubism 5.0.03+."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_EXTEND_TEXTURE_EDGE_COLOR,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        edgeColorVersions,
                                        "Native texture edge-color extension is available on Cubism 5.0.03+."))),
                execution,
                this::dispatch)));
    }

    private OwModelSettingsService service() {
        return cubism.owModelSettings();
    }

    private Map<String, Object> dispatch(final Map<String, Object> args) {
        final String action = requiredTrimmedText(args, ARG_ACTION, MAX_NAME_LENGTH);
        try {
            return switch (action) {
                case ACTION_CAPABILITIES -> {
                    final ModelSettingsCapabilities caps =
                            execution.ui(() -> service().capabilities());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("modelSettingsSupported", caps.modelSettingsSupported());
                    out.put("partSettingsSupported", caps.partSettingsSupported());
                    out.put("physicsSettingsSupported", caps.physicsSettingsSupported());
                    out.put("textureSettingsSupported", caps.textureSettingsSupported());
                    out.put("edgeColorExtensionSupported", caps.edgeColorExtensionSupported());
                    out.put("unavailableReason", caps.unavailableReason());
                    yield envelope(out);
                }
                case ACTION_READ_PHYSICS -> {
                    final PhysicsSettingsSnapshot physics =
                            execution.ui(() -> service().readPhysics());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("loaded", physics.loaded());
                    out.put("filePath", physics.filePath());
                    out.put("fps", physics.fps());
                    out.put("settingCount", physics.settingCount());
                    out.put("settingIds", physics.settingIds());
                    yield envelope(out);
                }
                case ACTION_APPLY_PHYSICS -> {
                    final Float rawDt = optionalFloat(args, ARG_DELTA_TIME_SECONDS);
                    final float dt = rawDt == null ? DEFAULT_DELTA_TIME_SECONDS : rawDt.floatValue();
                    final PhysicsApplyResult result =
                            execution.ui(() -> service().applyPhysicsToModel(dt));
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("applied", result.applied());
                    out.put("deltaTimeSeconds", result.deltaTimeSeconds());
                    out.put("fps", result.fps());
                    yield envelope(out);
                }
                case ACTION_READ_MODEL -> {
                    final ModelSettingsSnapshot model =
                            execution.ui(() -> service().readModelSettings());
                    yield envelope(modelPayload(action, model));
                }
                case ACTION_UPDATE_MODEL -> {
                    final ModelSettingsUpdateRequest request = new ModelSettingsUpdateRequest(
                            optionalNullableBoolean(args, ARG_USE_OLD_BEZIER),
                            optionalBoolean(args, ARG_RESET_PARTS_OPACITY, false),
                            parsePartUpdates(args.get(ARG_PART_UPDATES)));
                    final ModelSettingsSnapshot updated =
                            execution.ui(() -> service().updateModelSettings(request));
                    yield envelope(modelPayload(action, updated));
                }
                case ACTION_READ_TEXTURES -> {
                    final TextureSettingsSnapshot textures =
                            execution.ui(() -> service().readTextureSettings());
                    yield envelope(texturePayload(action, textures));
                }
                case ACTION_UPDATE_TEXTURES -> {
                    final Boolean mipmap = optionalNullableBoolean(args, ARG_MIPMAP_ENABLED);
                    final Integer textureIndex = optionalNonNegativeInt(args, ARG_TEXTURE_INDEX, MAX_TEXTURE_INDEX);
                    final String grantId = optionalTrimmedText(args, ARG_GRANT_ID, MAX_NAME_LENGTH);
                    final TextureSettingsSnapshot updated;
                    if (grantId != null) {
                        final String session = McpRequestRegistry.currentSessionId();
                        try (McpFileGrantDomain.Lease lease = grants.consumeAllowedExtensions(
                                session, grantId, UserFileMode.READ, TEXTURE_EXTENSIONS)) {
                            final TextureSettingsUpdateRequest request =
                                    new TextureSettingsUpdateRequest(mipmap, textureIndex, lease.handle());
                            updated = execution.direct(
                                    McpWriteAdmission.capture(() -> service().updateTextureSettings(request)));
                        }
                    } else {
                        final TextureSettingsUpdateRequest request =
                                new TextureSettingsUpdateRequest(mipmap, textureIndex, null);
                        updated = execution.direct(
                                McpWriteAdmission.capture(() -> service().updateTextureSettings(request)));
                    }
                    yield envelope(texturePayload(action, updated));
                }
                case ACTION_EXTEND_TEXTURE_EDGE_COLOR -> {
                    final Integer rawIndex = optionalNonNegativeInt(args, ARG_TEXTURE_INDEX, MAX_TEXTURE_INDEX);
                    final int textureIndex = rawIndex == null ? 0 : rawIndex;
                    final Integer extendPixels = optionalNonNegativeInt(
                            args, ARG_EXTEND_PIXELS, TextureEdgeColorExtendRequest.MAX_EXTEND_PIXELS);
                    if (extendPixels != null && extendPixels < 1) {
                        throw new IllegalArgumentException(ARG_EXTEND_PIXELS + " must be within [1, "
                                + TextureEdgeColorExtendRequest.MAX_EXTEND_PIXELS + "]");
                    }
                    final TextureEdgeColorExtendRequest request =
                            new TextureEdgeColorExtendRequest(textureIndex, extendPixels);
                    final TextureEdgeColorExtendResult result = execution.direct(
                            McpWriteAdmission.capture(() -> service().extendTextureEdgeColor(request)));
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("supported", result.supported());
                    out.put("unsupportedReason", result.unsupportedReason());
                    out.put("textureIndex", result.textureIndex());
                    out.put("filePath", result.filePath());
                    out.put("extendPixels", result.extendPixels());
                    out.put("reloadedGpuTexture", result.reloadedGpuTexture());
                    yield envelope(out);
                }
                default -> throw new IllegalArgumentException("action must be one of " + ACTIONS);
            };
        } catch (RuntimeException failure) {
            return McpPhysicsDomain.error(failure);
        }
    }

    private static List<PartSettingUpdate> parsePartUpdates(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(ARG_PART_UPDATES + " must be an array");
        }
        if (list.size() > MAX_PART_UPDATES) {
            throw new IllegalArgumentException(ARG_PART_UPDATES + " exceeds maximum length " + MAX_PART_UPDATES);
        }
        final List<PartSettingUpdate> updates = new ArrayList<>(list.size());
        for (final Object entry : list) {
            if (!(entry instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException(ARG_PART_UPDATES + " entries must be objects");
            }
            final Object rawPartId = map.get(ARG_PART_ID);
            if (!(rawPartId instanceof String partId) || partId.isBlank() || partId.length() > MAX_NAME_LENGTH) {
                throw new IllegalArgumentException(ARG_PART_ID + " must be a non-empty string");
            }
            final Object rawOpacity = map.get(ARG_OPACITY);
            if (!(rawOpacity instanceof Number number)) {
                throw new IllegalArgumentException(ARG_OPACITY + " must be a number");
            }
            updates.add(new PartSettingUpdate(partId.trim(), number.floatValue()));
        }
        return updates;
    }

    private static Map<String, Object> modelPayload(final String action, final ModelSettingsSnapshot model) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("modelFilePath", model.modelFilePath());
        out.put("canvasWidth", model.canvasWidth());
        out.put("canvasHeight", model.canvasHeight());
        out.put("useOldBezier", model.useOldBezier());
        out.put("textureSettingsSupported", model.textureSettingsSupported());
        out.put(
                "parts",
                model.parts().stream().map(McpOwModelSettingsTools::partMap).toList());
        out.put(
                "textures",
                model.textures().stream()
                        .map(McpOwModelSettingsTools::textureMap)
                        .toList());
        return out;
    }

    private static Map<String, Object> texturePayload(final String action, final TextureSettingsSnapshot textures) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("textureSettingsSupported", textures.textureSettingsSupported());
        out.put("unsupportedReason", textures.unsupportedReason());
        out.put("count", textures.textures().size());
        out.put(
                "textures",
                textures.textures().stream()
                        .map(McpOwModelSettingsTools::textureMap)
                        .toList());
        return out;
    }

    private static Map<String, Object> partMap(final PartSettingSnapshot part) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("partId", part.partId());
        out.put("name", part.name());
        out.put("opacity", part.opacity());
        return out;
    }

    private static Map<String, Object> textureMap(final TextureEntrySnapshot tex) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("index", tex.index());
        out.put("filePath", tex.filePath());
        return out;
    }

    private static Map<String, Object> inputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(ACTIONS)),
                        entry(ARG_DELTA_TIME_SECONDS, numberSchema()),
                        entry(ARG_USE_OLD_BEZIER, booleanSchema()),
                        entry(ARG_RESET_PARTS_OPACITY, booleanSchema()),
                        entry(ARG_PART_UPDATES, boundedArray(partUpdateSchema(), MAX_PART_UPDATES)),
                        entry(ARG_MIPMAP_ENABLED, booleanSchema()),
                        entry(ARG_TEXTURE_INDEX, integer(0, MAX_TEXTURE_INDEX)),
                        entry(ARG_EXTEND_PIXELS, integer(1, TextureEdgeColorExtendRequest.MAX_EXTEND_PIXELS)),
                        entry(ARG_GRANT_ID, text(MAX_NAME_LENGTH))),
                List.of(ARG_ACTION));
    }

    private static Map<String, Object> partUpdateSchema() {
        return object(
                properties(entry(ARG_PART_ID, text(MAX_NAME_LENGTH)), entry(ARG_OPACITY, numberSchema())),
                List.of(ARG_PART_ID, ARG_OPACITY));
    }
}
