package dev.turboism.plugin.mcp.domain.mesh.drawable;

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
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.MirrorAxis;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.PasteBlendSettingsSnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeBlendPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeConstraintPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyEntry;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyPasteResult;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopySnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPastePair;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMirrorPasteConfig;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapePasteAttributeFilter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Independent MCP tool domain for headless Cubism modeling shape copy/paste, multi-object
 * mapped paste, constraint paste, and paste-blend settings.
 */
public final class McpShapeCopyPasteTools {

    /** Tool name for headless shape copy. */
    public static final String TOOL_COPY = "turboism.shape.copy";

    /** Tool name for headless blend paste. */
    public static final String TOOL_BLEND_PASTE = "turboism.shape.blend_paste";

    /** Tool name for headless multi-object mapped paste. */
    public static final String TOOL_MAPPED_PASTE = "turboism.shape.mapped_paste";

    /** Tool name for headless morph-target constraint paste. */
    public static final String TOOL_CONSTRAINT_PASTE = "turboism.shape.constraint_paste";

    /** Tool name for reading or updating paste-blend settings. */
    public static final String TOOL_PASTE_BLEND_SETTINGS = "turboism.shape.paste_blend_settings";

    private static final List<String> VERSIONS_5_0_PLUS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();
    private static final List<String> VERSIONS_5_2_PLUS =
            ReviewedVersions.since("5.2.00").stream().sorted().toList();
    private static final List<String> VERSIONS_5_3_PLUS =
            ReviewedVersions.since("5.3.00").stream().sorted().toList();

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpShapeCopyPasteTools} instance.
     *
     * @param cubism the Cubism facade
     * @param execution the MCP execution bridge
     */
    public McpShapeCopyPasteTools(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Builds the MCP tool catalog for shape copy/paste operations.
     *
     * @return the tool catalog
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        toolDefinition(
                                TOOL_COPY,
                                "Copy modeling shapes headlessly",
                                "Copies current interpolated shapes for explicit model object IDs into a headless "
                                        + "session snapshot without opening dialogs or mutating the system clipboard.",
                                copyInputSchema(),
                                copyOutputSchema(),
                                true,
                                true),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact("cubism.shape.copy-paste", VERSIONS_5_0_PLUS),
                        execution,
                        this::copyShapes),
                McpRegisteredTool.typed(
                        toolDefinition(
                                TOOL_BLEND_PASTE,
                                "Apply headless blend paste",
                                "Applies a single-target or multi-target blend paste from a copied shape session "
                                        + "within a single atomic Undo transaction. Optional selective attribute "
                                        + "filtering and mirrored-position pasting require Cubism 5.2.00+.",
                                blendPasteInputSchema(),
                                pasteResultOutputSchema(),
                                false,
                                false),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact("cubism.shape.copy-paste", VERSIONS_5_0_PLUS),
                        execution,
                        this::blendPaste),
                McpRegisteredTool.typed(
                        toolDefinition(
                                TOOL_MAPPED_PASTE,
                                "Apply headless multi-object mapped paste",
                                "Applies explicit source-to-target multi-object mapped shape paste (Cubism 5.2.00+; "
                                        + "includes CPart and CAlias on 5.3.00+) with optional selective attribute "
                                        + "filtering and mirrored-position pasting within a single atomic Undo "
                                        + "transaction.",
                                mappedPasteInputSchema(),
                                pasteResultOutputSchema(),
                                false,
                                false),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact("cubism.shape.copy-paste.mapped", VERSIONS_5_2_PLUS),
                        execution,
                        this::mappedPaste),
                McpRegisteredTool.typed(
                        toolDefinition(
                                TOOL_CONSTRAINT_PASTE,
                                "Apply headless morph-target constraint paste",
                                "Copies morph-target blend-weight constraints from one source object to target objects "
                                        + "(Cubism 5.3.00+) within a single atomic Undo transaction.",
                                constraintPasteInputSchema(),
                                pasteResultOutputSchema(),
                                false,
                                false),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact("cubism.shape.copy-paste.constraint", VERSIONS_5_3_PLUS),
                        execution,
                        this::constraintPaste),
                McpRegisteredTool.typed(
                        toolDefinition(
                                TOOL_PASTE_BLEND_SETTINGS,
                                "Read or update paste-blend settings",
                                "Reads or updates host paste-blend settings (overwriteKeyform, blendWeight) with "
                                        + "readback verification and rollback on failure across Cubism 5.0.00-5.3.05.",
                                pasteBlendSettingsInputSchema(),
                                pasteBlendSettingsOutputSchema(),
                                false,
                                false),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact("cubism.shape.copy-paste", VERSIONS_5_0_PLUS),
                        execution,
                        this::pasteBlendSettings)));
    }

    private ShapeCopyPasteService service() {
        return cubism.shapeCopyPaste();
    }

    private Map<String, Object> copyShapes(final Map<String, Object> args) {
        try {
            final List<String> objectIds = requiredStringList(args, "objectIds");
            final ShapeCopySnapshot snapshot = service().copyShapes(objectIds);
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sessionId", snapshot.sessionId());
            out.put("cubismVersion", snapshot.cubismVersion());
            out.put("count", snapshot.entries().size());
            out.put(
                    "entries",
                    snapshot.entries().stream()
                            .map(McpShapeCopyPasteTools::entryMap)
                            .toList());
            return envelope(out);
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException failure) {
            return errorEnvelope(failure.getMessage());
        }
    }

    private Map<String, Object> blendPaste(final Map<String, Object> args) {
        try {
            final String sessionId = McpToolArgParsers.requiredTrimmedText(args, "sessionId");
            final List<String> targetObjectIds = requiredStringList(args, "targetObjectIds");
            final float blendWeight = McpToolArgParsers.requiredFloat(args, "blendWeight");
            final boolean overwriteKeyform = McpToolArgParsers.requiredBoolean(args, "overwriteKeyform");
            final ShapePasteAttributeFilter attributeFilter = optionalAttributeFilter(args);
            final ShapeMirrorPasteConfig mirrorConfig = optionalMirrorConfig(args);
            final ShapeCopyPasteResult result = service()
                    .blendPaste(new ShapeBlendPasteRequest(
                            sessionId, targetObjectIds, blendWeight, overwriteKeyform, attributeFilter, mirrorConfig));
            return envelope(resultMap(result));
        } catch (IllegalArgumentException | IllegalStateException failure) {
            return errorEnvelope(failure.getMessage());
        }
    }

    private Map<String, Object> mappedPaste(final Map<String, Object> args) {
        try {
            final String sessionId = McpToolArgParsers.requiredTrimmedText(args, "sessionId");
            final List<ShapeMappedPastePair> mappings = requiredMappings(args);
            final float blendWeight = McpToolArgParsers.requiredFloat(args, "blendWeight");
            final boolean overwriteKeyform = McpToolArgParsers.requiredBoolean(args, "overwriteKeyform");
            final ShapePasteAttributeFilter attributeFilter = optionalAttributeFilter(args);
            final ShapeMirrorPasteConfig mirrorConfig = optionalMirrorConfig(args);
            final ShapeCopyPasteResult result = service()
                    .mappedPaste(new ShapeMappedPasteRequest(
                            sessionId, mappings, blendWeight, overwriteKeyform, attributeFilter, mirrorConfig));
            return envelope(resultMap(result));
        } catch (IllegalArgumentException | IllegalStateException failure) {
            return errorEnvelope(failure.getMessage());
        }
    }

    private Map<String, Object> constraintPaste(final Map<String, Object> args) {
        try {
            final String sourceObjectId = McpToolArgParsers.requiredTrimmedText(args, "sourceObjectId");
            final List<String> targetObjectIds = requiredStringList(args, "targetObjectIds");
            final boolean overwriteExisting = McpToolArgParsers.optionalBoolean(args, "overwriteExisting", true);
            final ShapeCopyPasteResult result = service()
                    .constraintPaste(
                            new ShapeConstraintPasteRequest(sourceObjectId, targetObjectIds, overwriteExisting));
            return envelope(resultMap(result));
        } catch (IllegalArgumentException | IllegalStateException failure) {
            return errorEnvelope(failure.getMessage());
        }
    }

    private Map<String, Object> pasteBlendSettings(final Map<String, Object> args) {
        try {
            final String action = McpToolArgParsers.requiredTrimmedText(args, "action");
            final PasteBlendSettingsSnapshot snapshot =
                    switch (action) {
                        case "get" -> service().pasteBlendSettings();
                        case "set" ->
                            service()
                                    .updatePasteBlendSettings(
                                            McpToolArgParsers.requiredBoolean(args, "overwriteKeyform"),
                                            McpToolArgParsers.requiredFloat(args, "blendWeight"));
                        default -> throw new IllegalArgumentException("action must be 'get' or 'set'");
                    };
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("action", action);
            out.put("overwriteKeyform", snapshot.overwriteKeyform());
            out.put("blendWeight", snapshot.blendWeight());
            out.put("readbackVerified", snapshot.readbackVerified());
            out.put("cubismVersion", snapshot.cubismVersion());
            return envelope(out);
        } catch (IllegalArgumentException | IllegalStateException failure) {
            return errorEnvelope(failure.getMessage());
        }
    }

    private static Map<String, Object> entryMap(final ShapeCopyEntry entry) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("objectId", entry.objectId());
        out.put("objectKind", entry.objectKind().name());
        out.put("vertexCount", entry.vertexCount());
        out.put("pointWeightCount", entry.pointWeightCount());
        return out;
    }

    private static Map<String, Object> resultMap(final ShapeCopyPasteResult result) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", result.executed());
        out.put("executed", result.executed());
        out.put("status", result.status().name());
        out.put("affectedObjectIds", result.affectedObjectIds());
        out.put("appliedWeight", result.appliedWeight());
        out.put("overwriteKeyform", result.overwriteKeyform());
        out.put("undoLabel", result.undoLabel());
        if (!result.message().isEmpty()) {
            out.put("message", result.message());
        }
        return out;
    }

    private static Map<String, Object> errorEnvelope(final String message) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("error", message == null ? "Shape copy/paste operation failed" : message);
        return envelope(out);
    }

    private static List<String> requiredStringList(final Map<String, Object> args, final String key) {
        final Object value = args == null ? null : args.get(key);
        if (!(value instanceof List<?> raw) || raw.isEmpty()) {
            throw new IllegalArgumentException(key + " must be a non-empty array of strings");
        }
        final List<String> out = new ArrayList<>(raw.size());
        for (final Object item : raw) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw new IllegalArgumentException(key + " entries must be non-blank strings");
            }
            out.add(text.strip());
        }
        return out;
    }

    private static List<ShapeMappedPastePair> requiredMappings(final Map<String, Object> args) {
        final Object value = args == null ? null : args.get("mappings");
        if (!(value instanceof List<?> raw) || raw.isEmpty()) {
            throw new IllegalArgumentException(
                    "mappings must be a non-empty array of {sourceObjectId, targetObjectId}");
        }
        final List<ShapeMappedPastePair> out = new ArrayList<>(raw.size());
        for (final Object item : raw) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("each mapping must be an object");
            }
            final Object src = map.get("sourceObjectId");
            final Object dst = map.get("targetObjectId");
            if (!(src instanceof String srcText)
                    || srcText.isBlank()
                    || !(dst instanceof String dstText)
                    || dstText.isBlank()) {
                throw new IllegalArgumentException("each mapping requires non-blank sourceObjectId and targetObjectId");
            }
            out.add(new ShapeMappedPastePair(srcText.strip(), dstText.strip()));
        }
        return out;
    }

    private static Map<String, Object> copyInputSchema() {
        return object(
                properties(entry(
                        "objectIds",
                        immutableMap(entry("type", "array"), entry("minItems", 1), entry("items", stringSchema())))),
                List.of("objectIds"));
    }

    private static ShapePasteAttributeFilter optionalAttributeFilter(final Map<String, Object> args) {
        final Object raw = args == null ? null : args.get("attributeFilter");
        if (raw == null) {
            return ShapePasteAttributeFilter.all();
        }
        if (!(raw instanceof Map<?, ?> rawMap)) {
            throw new IllegalArgumentException("attributeFilter must be an object");
        }
        final Map<String, Object> map = stringKeyedMap(rawMap, "attributeFilter");
        return new ShapePasteAttributeFilter(
                McpToolArgParsers.optionalBoolean(map, "positions", true),
                McpToolArgParsers.optionalBoolean(map, "opacity", true),
                McpToolArgParsers.optionalBoolean(map, "drawOrder", true),
                McpToolArgParsers.optionalBoolean(map, "multiplyColor", true),
                McpToolArgParsers.optionalBoolean(map, "screenColor", true),
                McpToolArgParsers.optionalBoolean(map, "rotationAngle", true),
                McpToolArgParsers.optionalBoolean(map, "rotationScale", true),
                McpToolArgParsers.optionalBoolean(map, "artPathWidth", true),
                McpToolArgParsers.optionalBoolean(map, "artPathColor", true),
                McpToolArgParsers.optionalBoolean(map, "artPathOpacity", true),
                McpToolArgParsers.optionalBoolean(map, "artPathCorner", true));
    }

    private static ShapeMirrorPasteConfig optionalMirrorConfig(final Map<String, Object> args) {
        final Object raw = args == null ? null : args.get("mirror");
        if (raw == null) {
            return ShapeMirrorPasteConfig.disabled();
        }
        if (!(raw instanceof Map<?, ?> rawMap)) {
            throw new IllegalArgumentException("mirror must be an object");
        }
        final Map<String, Object> map = stringKeyedMap(rawMap, "mirror");
        final boolean enabled = McpToolArgParsers.optionalBoolean(map, "enabled", false);
        final Object axisObj = map.get("axis");
        final MirrorAxis axis;
        if (axisObj == null) {
            axis = MirrorAxis.NONE;
        } else if (axisObj instanceof String axisText && !axisText.isBlank()) {
            axis = switch (axisText.strip().toLowerCase(Locale.ROOT)) {
                case "none" -> MirrorAxis.NONE;
                case "horizontal" -> MirrorAxis.HORIZONTAL;
                case "vertical" -> MirrorAxis.VERTICAL;
                default ->
                    throw new IllegalArgumentException("mirror.axis must be 'none', 'horizontal', or 'vertical'");
            };
        } else {
            throw new IllegalArgumentException("mirror.axis must be 'none', 'horizontal', or 'vertical'");
        }
        final Object posObj = map.get("axisPosition");
        final float axisPosition;
        if (posObj == null) {
            axisPosition = 0.0f;
        } else if (posObj instanceof Number num) {
            axisPosition = num.floatValue();
        } else {
            throw new IllegalArgumentException("mirror.axisPosition must be a finite number");
        }
        final boolean adjustPointOrder = McpToolArgParsers.optionalBoolean(map, "adjustPointOrder", false);
        final boolean reflectAngle = McpToolArgParsers.optionalBoolean(map, "reflectAngle", false);
        return new ShapeMirrorPasteConfig(enabled, axis, axisPosition, adjustPointOrder, reflectAngle);
    }

    private static Map<String, Object> stringKeyedMap(final Map<?, ?> raw, final String fieldName) {
        final Map<String, Object> out = new LinkedHashMap<>(raw.size());
        for (final Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(fieldName + " keys must be strings");
            }
            out.put(key, entry.getValue());
        }
        return out;
    }

    private static Map<String, Object> attributeFilterSchema() {
        return object(
                properties(
                        entry("positions", booleanSchema()),
                        entry("opacity", booleanSchema()),
                        entry("drawOrder", booleanSchema()),
                        entry("multiplyColor", booleanSchema()),
                        entry("screenColor", booleanSchema()),
                        entry("rotationAngle", booleanSchema()),
                        entry("rotationScale", booleanSchema()),
                        entry("artPathWidth", booleanSchema()),
                        entry("artPathColor", booleanSchema()),
                        entry("artPathOpacity", booleanSchema()),
                        entry("artPathCorner", booleanSchema())),
                List.of());
    }

    private static Map<String, Object> mirrorConfigSchema() {
        return object(
                properties(
                        entry("enabled", booleanSchema()),
                        entry("axis", enumSchema(List.of("none", "horizontal", "vertical"))),
                        entry("axisPosition", immutableMap(entry("type", "number"))),
                        entry("adjustPointOrder", booleanSchema()),
                        entry("reflectAngle", booleanSchema())),
                List.of());
    }

    private static Map<String, Object> blendPasteInputSchema() {
        return object(
                properties(
                        entry("sessionId", stringSchema()),
                        entry(
                                "targetObjectIds",
                                immutableMap(
                                        entry("type", "array"), entry("minItems", 1), entry("items", stringSchema()))),
                        entry(
                                "blendWeight",
                                immutableMap(entry("type", "number"), entry("minimum", 0), entry("maximum", 1))),
                        entry("overwriteKeyform", booleanSchema()),
                        entry("attributeFilter", attributeFilterSchema()),
                        entry("mirror", mirrorConfigSchema())),
                List.of("sessionId", "targetObjectIds", "blendWeight", "overwriteKeyform"));
    }

    private static Map<String, Object> mappedPasteInputSchema() {
        final Map<String, Object> pairSchema = object(
                properties(entry("sourceObjectId", stringSchema()), entry("targetObjectId", stringSchema())),
                List.of("sourceObjectId", "targetObjectId"));
        return object(
                properties(
                        entry("sessionId", stringSchema()),
                        entry(
                                "mappings",
                                immutableMap(entry("type", "array"), entry("minItems", 1), entry("items", pairSchema))),
                        entry(
                                "blendWeight",
                                immutableMap(entry("type", "number"), entry("minimum", 0), entry("maximum", 1))),
                        entry("overwriteKeyform", booleanSchema()),
                        entry("attributeFilter", attributeFilterSchema()),
                        entry("mirror", mirrorConfigSchema())),
                List.of("sessionId", "mappings", "blendWeight", "overwriteKeyform"));
    }

    private static Map<String, Object> constraintPasteInputSchema() {
        return object(
                properties(
                        entry("sourceObjectId", stringSchema()),
                        entry(
                                "targetObjectIds",
                                immutableMap(
                                        entry("type", "array"), entry("minItems", 1), entry("items", stringSchema()))),
                        entry("overwriteExisting", booleanSchema())),
                List.of("sourceObjectId", "targetObjectIds"));
    }

    private static Map<String, Object> pasteBlendSettingsInputSchema() {
        return object(
                properties(
                        entry("action", enumSchema(List.of("get", "set"))),
                        entry("overwriteKeyform", booleanSchema()),
                        entry(
                                "blendWeight",
                                immutableMap(entry("type", "number"), entry("minimum", 0), entry("maximum", 1)))),
                List.of("action"));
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

    private static Map<String, Object> copyOutputSchema() {
        final Map<String, Object> entrySchema = object(
                properties(
                        entry("objectId", stringSchema()),
                        entry("objectKind", stringSchema()),
                        entry("vertexCount", nonNegativeInteger()),
                        entry("pointWeightCount", nonNegativeInteger())),
                List.of("objectId", "objectKind", "vertexCount", "pointWeightCount"));
        final Map<String, Object> success = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("sessionId", stringSchema()),
                        entry("cubismVersion", stringSchema()),
                        entry("count", nonNegativeInteger()),
                        entry("entries", array(entrySchema))),
                List.of("ok", "sessionId", "cubismVersion", "count", "entries"));
        return outputUnion(success);
    }

    private static Map<String, Object> pasteResultOutputSchema() {
        final Map<String, Object> result = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("executed", booleanSchema()),
                        entry("status", stringSchema()),
                        entry("affectedObjectIds", array(stringSchema())),
                        entry("appliedWeight", numberSchema()),
                        entry("overwriteKeyform", booleanSchema()),
                        entry("undoLabel", stringSchema()),
                        entry("message", stringSchema())),
                List.of(
                        "ok",
                        "executed",
                        "status",
                        "affectedObjectIds",
                        "appliedWeight",
                        "overwriteKeyform",
                        "undoLabel"));
        return outputUnion(result);
    }

    private static Map<String, Object> pasteBlendSettingsOutputSchema() {
        final Map<String, Object> success = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("action", stringSchema()),
                        entry("overwriteKeyform", booleanSchema()),
                        entry("blendWeight", numberSchema()),
                        entry("readbackVerified", booleanSchema()),
                        entry("cubismVersion", stringSchema())),
                List.of("ok", "action", "overwriteKeyform", "blendWeight", "readbackVerified", "cubismVersion"));
        return outputUnion(success);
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
