package dev.turboism.plugin.mcp.domain.mesh.deformbrush;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushCapabilities;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushService;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsUpdate;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushShape;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * MCP tool domain for reading and updating native Cubism Editor deformation brush settings
 * ({@link DeformBrushService}) across all four brush kinds and Cubism 5.3.00+ shape/rotation
 * extensions, with optional {@link EditorCommand#TOOL_MODE_MESH_EDIT_DEFORM_BRUSH} activation.
 */
public final class McpDeformBrushTools {

    /** Tool name for reading deform brush capabilities and current settings snapshots. */
    public static final String TOOL_GET = "turboism.deform_brush.get";

    /** Tool name for partially updating deform brush settings (and optional tool activation). */
    public static final String TOOL_UPDATE = "turboism.deform_brush.update";

    private static final List<String> VERSIONS_5_0_PLUS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();

    private static final List<String> KIND_NAMES =
            Arrays.stream(DeformBrushKind.values()).map(Enum::name).toList();

    private static final List<String> SHAPE_NAMES =
            Arrays.stream(DeformBrushShape.values()).map(Enum::name).toList();

    private final CubismFacade cubism;
    private final EditorCommandService editorCommands;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpDeformBrushTools} instance.
     *
     * @param cubism the Cubism facade
     * @param editorCommands the editor command service for optional mesh-editor deform brush activation
     * @param execution the MCP execution bridge
     */
    public McpDeformBrushTools(
            final CubismFacade cubism, final EditorCommandService editorCommands, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.editorCommands = Objects.requireNonNull(editorCommands, "editorCommands");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Builds the MCP tool catalog for deform brush operations.
     *
     * @return the tool catalog
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        toolDefinition(
                                TOOL_GET,
                                "Read deform brush capabilities and settings",
                                "Reads native Cubism Editor deformation brush capabilities and current settings "
                                        + "for one specified brush kind or all supported brush kinds "
                                        + "(DEFORM, RESHAPE_WARP_DEFORMER, EXPANSION on 5.3.00+, "
                                        + "MESH_EDITOR_DEFORM on 5.3.04+), including 5.3.00+ shape and rotation.",
                                getInputSchema(),
                                getOutputSchema(),
                                true,
                                true),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact("cubism.deform-brush", VERSIONS_5_0_PLUS),
                        execution,
                        this::getBrushSettings),
                McpRegisteredTool.typed(
                        toolDefinition(
                                TOOL_UPDATE,
                                "Update deform brush settings",
                                "Applies a partial update to one native Cubism Editor deformation brush setting "
                                        + "(size, hardness, level, pressureAdjustsSize, and 5.3.00+ shape/rotationDegrees). "
                                        + "When kind is MESH_EDITOR_DEFORM and activateTool is true, also activates "
                                        + "EditorCommand.TOOL_MODE_MESH_EDIT_DEFORM_BRUSH.",
                                updateInputSchema(),
                                updateOutputSchema(),
                                false,
                                false),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact("cubism.deform-brush", VERSIONS_5_0_PLUS),
                        execution,
                        this::updateBrushSettings)));
    }

    private DeformBrushService service() {
        return cubism.deformBrush();
    }

    private Map<String, Object> getBrushSettings(final Map<String, Object> args) {
        try {
            final DeformBrushService service = service();
            final DeformBrushCapabilities capabilities = service.capabilities();
            final String rawKind = McpToolArgParsers.optionalTrimmedText(args, "kind", 64);
            final Map<String, Object> brushes = new LinkedHashMap<>();
            if (rawKind != null) {
                final DeformBrushKind kind = parseKind(rawKind);
                final DeformBrushSettingsSnapshot snapshot = service.read(kind);
                brushes.put(kind.name(), snapshotMap(snapshot));
            } else {
                final Map<DeformBrushKind, DeformBrushSettingsSnapshot> all = service.readAll();
                for (final Map.Entry<DeformBrushKind, DeformBrushSettingsSnapshot> entry : all.entrySet()) {
                    brushes.put(entry.getKey().name(), snapshotMap(entry.getValue()));
                }
            }
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("available", service.isAvailable());
            out.put("capabilities", capabilitiesMap(capabilities));
            out.put("brushes", brushes);
            return envelope(out);
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException failure) {
            return errorEnvelope(failure.getMessage());
        }
    }

    private Map<String, Object> updateBrushSettings(final Map<String, Object> args) {
        try {
            final DeformBrushService service = service();
            final DeformBrushKind kind = parseKind(McpToolArgParsers.requiredTrimmedText(args, "kind", 64));
            final boolean activateTool = McpToolArgParsers.optionalBoolean(args, "activateTool", false);
            final DeformBrushSettingsUpdate.Builder builder = DeformBrushSettingsUpdate.builder();

            if (hasNonNullKey(args, "size")) {
                builder.size(McpToolArgParsers.requiredFloat(args, "size"));
            }
            if (hasNonNullKey(args, "hardness")) {
                builder.hardness(McpToolArgParsers.requiredFloat(args, "hardness"));
            }
            if (hasNonNullKey(args, "level")) {
                builder.level(McpToolArgParsers.requiredFloat(args, "level"));
            }
            if (hasNonNullKey(args, "pressureAdjustsSize")) {
                builder.pressureAdjustsSize(McpToolArgParsers.requiredBoolean(args, "pressureAdjustsSize"));
            }
            if (hasNonNullKey(args, "shape")) {
                builder.shape(parseShape(McpToolArgParsers.requiredTrimmedText(args, "shape", 32)));
            }
            if (hasNonNullKey(args, "rotationDegrees")) {
                builder.rotationDegrees(McpToolArgParsers.requiredFloat(args, "rotationDegrees"));
            }

            final DeformBrushSettingsUpdate update = builder.build();
            if (update.isEmpty() && !activateTool) {
                throw new IllegalArgumentException(
                        "At least one setting field (size, hardness, level, pressureAdjustsSize, shape, "
                                + "rotationDegrees) or activateTool=true must be provided");
            }
            if (activateTool && kind != DeformBrushKind.MESH_EDITOR_DEFORM) {
                throw new IllegalArgumentException("activateTool is only supported when kind is MESH_EDITOR_DEFORM");
            }

            final DeformBrushSettingsSnapshot snapshot;
            if (update.isEmpty()) {
                snapshot = service.read(kind);
            } else if (isShapeOnly(update)) {
                snapshot = service.setShape(kind, update.shape().orElseThrow());
            } else if (isRotationOnly(update)) {
                snapshot = service.setRotationDegrees(
                        kind, update.rotationDegrees().orElseThrow());
            } else {
                snapshot = service.update(kind, update);
            }

            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("brush", snapshotMap(snapshot));
            out.put("capabilities", capabilitiesMap(service.capabilities()));
            if (activateTool) {
                final EditorCommandResult cmdResult =
                        editorCommands.execute(EditorCommand.TOOL_MODE_MESH_EDIT_DEFORM_BRUSH);
                final Map<String, Object> activation = new LinkedHashMap<>();
                activation.put("command", EditorCommand.TOOL_MODE_MESH_EDIT_DEFORM_BRUSH.name());
                activation.put("executed", cmdResult.executed());
                activation.put("status", cmdResult.status().name());
                out.put("toolActivation", activation);
            }
            return envelope(out);
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException failure) {
            return errorEnvelope(failure.getMessage());
        }
    }

    private static boolean hasNonNullKey(final Map<String, Object> args, final String key) {
        return args != null && args.get(key) != null;
    }

    private static boolean isShapeOnly(final DeformBrushSettingsUpdate update) {
        return update.shape().isPresent()
                && update.size().isEmpty()
                && update.hardness().isEmpty()
                && update.level().isEmpty()
                && update.pressureAdjustsSize().isEmpty()
                && update.rotationDegrees().isEmpty();
    }

    private static boolean isRotationOnly(final DeformBrushSettingsUpdate update) {
        return update.rotationDegrees().isPresent()
                && update.size().isEmpty()
                && update.hardness().isEmpty()
                && update.level().isEmpty()
                && update.pressureAdjustsSize().isEmpty()
                && update.shape().isEmpty();
    }

    private static DeformBrushKind parseKind(final String raw) {
        try {
            return DeformBrushKind.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Unsupported deform brush kind '" + raw + "'; expected one of " + KIND_NAMES);
        }
    }

    private static DeformBrushShape parseShape(final String raw) {
        try {
            return DeformBrushShape.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Unsupported deform brush shape '" + raw + "'; expected one of " + SHAPE_NAMES);
        }
    }

    private static Map<String, Object> capabilitiesMap(final DeformBrushCapabilities capabilities) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("available", capabilities.available());
        out.put("deformBrushSupported", capabilities.deformBrushSupported());
        out.put("reshapeWarpDeformerBrushSupported", capabilities.reshapeWarpDeformerBrushSupported());
        out.put("expansionBrushSupported", capabilities.expansionBrushSupported());
        out.put("shapeAndRotationSupported", capabilities.shapeAndRotationSupported());
        out.put("meshEditorDeformBrushSupported", capabilities.meshEditorDeformBrushSupported());
        out.put("cubismVersion", capabilities.cubismVersion());
        return out;
    }

    private static Map<String, Object> snapshotMap(final DeformBrushSettingsSnapshot snapshot) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", snapshot.kind().name());
        out.put("size", snapshot.size());
        out.put("hardness", snapshot.hardness());
        out.put("level", snapshot.level());
        out.put("pressureAdjustsSize", snapshot.pressureAdjustsSize());
        out.put("shapeAndRotationSupported", snapshot.shapeAndRotationSupported());
        snapshot.shape().ifPresent(shape -> out.put("shape", shape.name()));
        snapshot.rotationDegrees().ifPresent(rotation -> out.put("rotationDegrees", rotation));
        return out;
    }

    private static Map<String, Object> errorEnvelope(final String message) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("error", message == null ? "Deform brush operation failed" : message);
        return envelope(out);
    }

    private static Map<String, Object> getInputSchema() {
        return object(properties(entry("kind", enumSchema(KIND_NAMES))), List.of());
    }

    private static Map<String, Object> updateInputSchema() {
        return object(
                properties(
                        entry("kind", enumSchema(KIND_NAMES)),
                        entry(
                                "size",
                                immutableMap(
                                        entry("type", "number"),
                                        entry("minimum", DeformBrushSettingsUpdate.MIN_SIZE),
                                        entry("maximum", DeformBrushSettingsUpdate.MAX_SIZE))),
                        entry(
                                "hardness",
                                immutableMap(
                                        entry("type", "number"),
                                        entry("minimum", DeformBrushSettingsUpdate.MIN_HARDNESS),
                                        entry("maximum", DeformBrushSettingsUpdate.MAX_HARDNESS))),
                        entry(
                                "level",
                                immutableMap(
                                        entry("type", "number"),
                                        entry("minimum", DeformBrushSettingsUpdate.MIN_LEVEL),
                                        entry("maximum", DeformBrushSettingsUpdate.MAX_LEVEL))),
                        entry("pressureAdjustsSize", booleanSchema()),
                        entry("shape", enumSchema(SHAPE_NAMES)),
                        entry(
                                "rotationDegrees",
                                immutableMap(
                                        entry("type", "number"),
                                        entry("minimum", DeformBrushSettingsUpdate.MIN_ROTATION_DEGREES),
                                        entry("maximum", DeformBrushSettingsUpdate.MAX_ROTATION_DEGREES))),
                        entry("activateTool", booleanSchema())),
                List.of("kind"));
    }

    private static Map<String, Object> capabilitiesSchema() {
        return object(
                properties(
                        entry("available", booleanSchema()),
                        entry("deformBrushSupported", booleanSchema()),
                        entry("reshapeWarpDeformerBrushSupported", booleanSchema()),
                        entry("expansionBrushSupported", booleanSchema()),
                        entry("shapeAndRotationSupported", booleanSchema()),
                        entry("meshEditorDeformBrushSupported", booleanSchema()),
                        entry("cubismVersion", stringSchema())),
                List.of(
                        "available",
                        "deformBrushSupported",
                        "reshapeWarpDeformerBrushSupported",
                        "expansionBrushSupported",
                        "shapeAndRotationSupported",
                        "meshEditorDeformBrushSupported",
                        "cubismVersion"));
    }

    private static Map<String, Object> snapshotSchema() {
        return object(
                properties(
                        entry("kind", enumSchema(KIND_NAMES)),
                        entry("size", numberSchema()),
                        entry("hardness", numberSchema()),
                        entry("level", numberSchema()),
                        entry("pressureAdjustsSize", booleanSchema()),
                        entry("shapeAndRotationSupported", booleanSchema()),
                        entry("shape", enumSchema(SHAPE_NAMES)),
                        entry("rotationDegrees", numberSchema())),
                List.of("kind", "size", "hardness", "level", "pressureAdjustsSize", "shapeAndRotationSupported"));
    }

    private static Map<String, Object> getOutputSchema() {
        final Map<String, Object> brushesMapSchema = object(
                properties(
                        entry(DeformBrushKind.DEFORM.name(), snapshotSchema()),
                        entry(DeformBrushKind.RESHAPE_WARP_DEFORMER.name(), snapshotSchema()),
                        entry(DeformBrushKind.EXPANSION.name(), snapshotSchema()),
                        entry(DeformBrushKind.MESH_EDITOR_DEFORM.name(), snapshotSchema())),
                List.of());
        final Map<String, Object> success = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("available", booleanSchema()),
                        entry("capabilities", capabilitiesSchema()),
                        entry("brushes", brushesMapSchema)),
                List.of("ok", "available", "capabilities", "brushes"));
        return outputUnion(success);
    }

    private static Map<String, Object> updateOutputSchema() {
        final Map<String, Object> activationSchema = object(
                properties(
                        entry("command", stringSchema()),
                        entry("executed", booleanSchema()),
                        entry("status", stringSchema())),
                List.of("command", "executed", "status"));
        final Map<String, Object> success = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("brush", snapshotSchema()),
                        entry("capabilities", capabilitiesSchema()),
                        entry("toolActivation", activationSchema)),
                List.of("ok", "brush", "capabilities"));
        return outputUnion(success);
    }

    private static Map<String, Object> toolDefinition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final Map<String, Object> outputSchema,
            final boolean readOnly,
            final boolean idempotent) {
        return linked(
                entry("name", name),
                entry("title", title),
                entry("description", description),
                entry("inputSchema", inputSchema),
                entry("outputSchema", outputSchema),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint",
                                readOnly,
                                "destructiveHint",
                                false,
                                "idempotentHint",
                                idempotent,
                                "openWorldHint",
                                false)));
    }

    private static Map<String, Object> outputUnion(final Map<String, Object> success) {
        final Map<String, Object> failure = object(
                properties(entry("ok", booleanSchema()), entry("error", stringSchema())), List.of("ok", "error"));
        return linked(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry("type", "object"),
                entry("oneOf", List.of(success, failure)));
    }
}
