package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsCapabilities;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.ModelSettingsUpdateRequest;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PartSettingSnapshot;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PartSettingUpdate;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PhysicsApplyResult;
import dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.PhysicsSettingsSnapshot;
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
final class McpOwModelSettingsTools {

    static final String TOOL = "turboism.ow.model_settings";

    private static final String ARG_ACTION = "action";
    private static final String ARG_DELTA_TIME_SECONDS = "deltaTimeSeconds";
    private static final String ARG_USE_OLD_BEZIER = "useOldBezier";
    private static final String ARG_RESET_PARTS_OPACITY = "resetPartsOpacity";
    private static final String ARG_PART_UPDATES = "partUpdates";
    private static final String ARG_PART_ID = "partId";
    private static final String ARG_OPACITY = "opacity";
    private static final String ARG_MIPMAP_ENABLED = "mipmapEnabled";
    private static final String ARG_TEXTURE_INDEX = "textureIndex";
    private static final String ARG_GRANT_ID = "grantId";

    private static final String ACTION_CAPABILITIES = "capabilities";
    private static final String ACTION_READ_PHYSICS = "read_physics";
    private static final String ACTION_APPLY_PHYSICS = "apply_physics";
    private static final String ACTION_READ_MODEL = "read_model";
    private static final String ACTION_UPDATE_MODEL = "update_model";
    private static final String ACTION_READ_TEXTURES = "read_textures";
    private static final String ACTION_UPDATE_TEXTURES = "update_textures";

    private static final List<String> ACTIONS = List.of(
            ACTION_CAPABILITIES,
            ACTION_READ_PHYSICS,
            ACTION_APPLY_PHYSICS,
            ACTION_READ_MODEL,
            ACTION_UPDATE_MODEL,
            ACTION_READ_TEXTURES,
            ACTION_UPDATE_TEXTURES);

    private static final Set<String> TEXTURE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "bmp", "tga", "webp");

    private static final int MAX_NAME_LENGTH = 256;
    private static final int MAX_PART_UPDATES = 4096;
    private static final int MAX_TEXTURE_INDEX = 256;
    private static final float DEFAULT_DELTA_TIME_SECONDS = 1.0f / 60.0f;

    private final CubismFacade cubism;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;

    McpOwModelSettingsTools(
            final CubismFacade cubism, final McpFileGrantDomain grants, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    McpToolCatalog tools() {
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
                execution,
                this::dispatch)));
    }

    private OwModelSettingsService service() {
        return cubism.owModelSettings();
    }

    private Map<String, Object> dispatch(final Map<String, Object> args) {
        final String action = requiredText(args, ARG_ACTION);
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
                    final String grantId = optionalText(args, ARG_GRANT_ID);
                    final TextureSettingsSnapshot updated;
                    if (grantId != null) {
                        final String session = McpRequestRegistry.currentSessionId();
                        try (McpFileGrantDomain.Lease lease = grants.consumeAllowedExtensions(
                                session, grantId, UserFileMode.READ, TEXTURE_EXTENSIONS)) {
                            final TextureSettingsUpdateRequest request =
                                    new TextureSettingsUpdateRequest(mipmap, textureIndex, lease.handle());
                            updated = execution.ui(() -> service().updateTextureSettings(request));
                        }
                    } else {
                        final TextureSettingsUpdateRequest request =
                                new TextureSettingsUpdateRequest(mipmap, textureIndex, null);
                        updated = execution.ui(() -> service().updateTextureSettings(request));
                    }
                    yield envelope(texturePayload(action, updated));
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

    private static String requiredText(final Map<String, Object> args, final String key) {
        final String value = optionalText(args, key);
        if (value == null) {
            throw new IllegalArgumentException(key + " is required");
        }
        return value;
    }

    private static String optionalText(final Map<String, Object> args, final String key) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        final String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(key + " exceeds maximum length " + MAX_NAME_LENGTH);
        }
        return trimmed;
    }

    private static boolean optionalBoolean(final Map<String, Object> args, final String key, final boolean fallback) {
        final Boolean value = optionalNullableBoolean(args, key);
        return value == null ? fallback : value.booleanValue();
    }

    private static Boolean optionalNullableBoolean(final Map<String, Object> args, final String key) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (raw instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException(key + " must be a boolean");
    }

    private static Integer optionalNonNegativeInt(final Map<String, Object> args, final String key, final int max) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final int value = number.intValue();
        if (value < 0 || value > max) {
            throw new IllegalArgumentException(key + " must be between 0 and " + max);
        }
        return value;
    }

    private static Float optionalFloat(final Map<String, Object> args, final String key) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be finite");
        }
        return value;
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
                        entry(ARG_GRANT_ID, text(MAX_NAME_LENGTH))),
                List.of(ARG_ACTION));
    }

    private static Map<String, Object> partUpdateSchema() {
        return object(
                properties(entry(ARG_PART_ID, text(MAX_NAME_LENGTH)), entry(ARG_OPACITY, numberSchema())),
                List.of(ARG_PART_ID, ARG_OPACITY));
    }
}
