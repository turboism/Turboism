package dev.turboism.plugin.mcp.domain.mesh.deformer;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpLabelStyleSupport;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.ColorComposition;
import java.util.*;

/** Schemas for direct batched object appearance and source-property reads and writes. */
public final class McpSourcePropertiesSchemas {
    private static final int MAX_TARGETS = 64;
    private static final int MAX_MASK_IDS = 64;
    private static final List<String> KINDS =
            List.of("art_mesh", "warp_deformer", "rotation_deformer", "part", "alias", "parameter_group", "parameter");
    private static final List<String> COLOR_COMPOSITIONS = Arrays.stream(ColorComposition.values())
            .filter(value -> value != ColorComposition.UNKNOWN)
            .map(Enum::name)
            .toList();
    private static final List<String> ALPHA_COMPOSITIONS = Arrays.stream(AlphaComposition.values())
            .filter(value -> value != AlphaComposition.UNKNOWN)
            .map(Enum::name)
            .toList();

    private McpSourcePropertiesSchemas() {}

    /**
     * Handles read definition.
     *
     * @return result of read definition
     */
    public static Map<String, Object> readDefinition() {
        final Map<String, Object> targetRef = object(
                properties(entry("kind", enumSchema(KINDS)), entry("objectId", id())), List.of("kind", "objectId"));
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry("kind", enumSchema(KINDS)),
                        entry("objectId", id()),
                        entry("targets", nonEmptyBoundedArray(targetRef, MAX_TARGETS))),
                List.of());
        final Map<String, Object> colorOut = object(
                properties(
                        entry("red", numberSchema()),
                        entry("green", numberSchema()),
                        entry("blue", numberSchema()),
                        entry("alpha", numberSchema())),
                List.of("red", "green", "blue", "alpha"));
        final Map<String, Object> bezierLevelOut = object(
                properties(
                        entry(McpDeformerInspector.LEVEL, nonNegativeInteger()),
                        entry(McpDeformerInspector.BEZIER_COLUMNS, nonNegativeInteger()),
                        entry(McpDeformerInspector.BEZIER_ROWS, nonNegativeInteger())),
                List.of(
                        McpDeformerInspector.LEVEL,
                        McpDeformerInspector.BEZIER_COLUMNS,
                        McpDeformerInspector.BEZIER_ROWS));
        final Map<String, Object> propertiesOut = object(
                properties(
                        entry("name", stringSchema()),
                        entry("shortName", stringSchema()),
                        entry(McpDeformerInspector.PART, stringSchema()),
                        entry(McpDeformerInspector.PARENT, stringSchema()),
                        entry(McpDeformerInspector.ANGLE, numberSchema()),
                        entry(McpDeformerInspector.BASE, numberSchema()),
                        entry(McpDeformerInspector.SCALE, numberSchema()),
                        entry(McpDeformerInspector.COLUMNS, nonNegativeInteger()),
                        entry(McpDeformerInspector.ROWS, nonNegativeInteger()),
                        entry(McpDeformerInspector.BEZIER_COLUMNS, nonNegativeInteger()),
                        entry(McpDeformerInspector.BEZIER_ROWS, nonNegativeInteger()),
                        entry(McpDeformerInspector.LEVEL, nonNegativeInteger()),
                        entry(McpDeformerInspector.MODE, stringSchema()),
                        entry("bezierLevels", array(bezierLevelOut)),
                        entry("visible", booleanSchema()),
                        entry("locked", booleanSchema()),
                        entry("culling", booleanSchema()),
                        entry("opacity", numberSchema()),
                        entry("drawOrder", nonNegativeInteger()),
                        entry("defaultOrder", Map.of("type", "integer")),
                        entry("sketch", booleanSchema()),
                        entry("editColor", colorOut),
                        entry("invertedMask", booleanSchema()),
                        entry("useOffscreen", booleanSchema()),
                        entry("invertClippingMask", booleanSchema()),
                        entry("enableDrawOrderGroup", booleanSchema()),
                        entry("blendMode", stringSchema()),
                        entry("alphaComposition", enumSchema(ALPHA_COMPOSITIONS)),
                        entry("maskIds", array(stringSchema())),
                        entry("referenceObjectId", stringSchema()),
                        entry("referenceObjectKind", stringSchema()),
                        entry("circulated", booleanSchema()),
                        entry("multiplyColor", colorOut),
                        entry("screenColor", colorOut),
                        entry(McpLabelStyleSupport.FIELD_LABEL_COLOR, McpLabelStyleSupport.labelColorOutputSchema()),
                        entry(
                                McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                McpLabelStyleSupport.labelTextColorOutputSchema())),
                List.of());
        final Map<String, Object> objectOut = object(
                properties(
                        entry("kind", enumSchema(KINDS)),
                        entry("objectId", stringSchema()),
                        entry("properties", propertiesOut)),
                List.of("kind", "objectId", "properties"));
        final Map<String, Object> output = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema()),
                        entry("state", authoringState()),
                        entry("kind", enumSchema(KINDS)),
                        entry("objectId", stringSchema()),
                        entry("properties", propertiesOut),
                        entry("objects", array(objectOut))),
                List.of("ok"));
        return linked(
                entry("name", McpSourcePropertiesDomain.READ),
                entry("title", "Read object properties"),
                entry(
                        "description",
                        "Reads name, shortName, visibility, lock, culling, opacity, drawOrder, defaultOrder, sketch, "
                                + "enableDrawOrderGroup, editColor, invertedMask, blendMode, alphaComposition, maskIds, "
                                + "multiplyColor, screenColor, Part compositing flags (useOffscreen, invertClippingMask "
                                + "on Cubism 5.3+), native labelColor, and optional palette "
                                + "labelTextColor for up to 64 objects. Deformers also expose parents, Rotation angles "
                                + "and scale, or Warp divisions and bezierLevels."),
                entry("inputSchema", input),
                entry("outputSchema", output),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    /**
     * Handles write definition.
     *
     * @return result of write definition
     */
    public static Map<String, Object> writeDefinition() {
        final Map<String, Object> colorSchema = object(
                properties(
                        entry("red", numberSchema()),
                        entry("green", numberSchema()),
                        entry("blue", numberSchema()),
                        entry("alpha", numberSchema())),
                List.of("red", "green", "blue", "alpha"));
        final Map<String, Object> propsPatch = object(
                properties(
                        entry("name", stringSchema()),
                        entry("id", id()),
                        entry("shortName", nullableString()),
                        entry(McpDeformerInspector.PART, id()),
                        entry(McpDeformerInspector.PARENT, id()),
                        entry(McpDeformerInspector.ANGLE, numberSchema()),
                        entry(McpDeformerInspector.BASE, numberSchema()),
                        entry(McpDeformerInspector.SCALE, McpDeformerInspector.SCALE_SCHEMA),
                        entry(McpDeformerInspector.COLUMNS, McpDeformerInspector.DIVISIONS),
                        entry(McpDeformerInspector.ROWS, McpDeformerInspector.DIVISIONS),
                        entry(McpDeformerInspector.BEZIER_COLUMNS, McpDeformerInspector.DIVISIONS),
                        entry(McpDeformerInspector.BEZIER_ROWS, McpDeformerInspector.DIVISIONS),
                        entry(McpDeformerInspector.LEVEL, McpDeformerInspector.LEVEL_SCHEMA),
                        entry(
                                McpDeformerInspector.MODE,
                                enumSchema(Arrays.stream(
                                                dev.turboism.sdk.cubism.model.WarpDeformer.BezierEditType.values())
                                        .map(Enum::name)
                                        .toList())),
                        entry("visible", booleanSchema()),
                        entry("locked", booleanSchema()),
                        entry("culling", booleanSchema()),
                        entry("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1)),
                        entry("drawOrder", Map.of("type", "integer", "minimum", 0, "maximum", 1000)),
                        entry("defaultOrder", Map.of("type", "integer")),
                        entry("sketch", booleanSchema()),
                        entry("editColor", nullable(colorSchema)),
                        entry("invertedMask", booleanSchema()),
                        entry("useOffscreen", booleanSchema()),
                        entry("invertClippingMask", booleanSchema()),
                        entry("enableDrawOrderGroup", booleanSchema()),
                        entry("colorComposition", enumSchema(COLOR_COMPOSITIONS)),
                        entry("alphaComposition", enumSchema(ALPHA_COMPOSITIONS)),
                        entry("maskIds", boundedArray(id(), MAX_MASK_IDS)),
                        entry("referenceObjectId", id()),
                        entry("referenceObjectKind", stringSchema()),
                        entry("multiplyColor", colorSchema),
                        entry("screenColor", colorSchema),
                        entry(McpLabelStyleSupport.FIELD_LABEL_COLOR, McpLabelStyleSupport.labelColorInputSchema()),
                        entry(
                                McpLabelStyleSupport.FIELD_LABEL_TEXT_COLOR,
                                McpLabelStyleSupport.labelTextColorInputSchema())),
                List.of());
        final Map<String, Object> target = object(
                properties(entry("kind", enumSchema(KINDS)), entry("objectId", id()), entry("properties", propsPatch)),
                List.of("kind", "objectId", "properties"));
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry(McpDeformerInspector.CONFIRM, booleanSchema()),
                        entry("targets", nonEmptyBoundedArray(target, MAX_TARGETS))),
                List.of("targets"));
        final Map<String, Object> output = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema()),
                        entry("appliedCount", nonNegativeInteger()),
                        entry("transactionOutcome", stringSchema()),
                        entry("state", authoringState())),
                List.of("ok"));
        return linked(
                entry("name", McpSourcePropertiesDomain.WRITE),
                entry("title", "Batch write object properties"),
                entry(
                        "description",
                        "Updates name, id (ArtMesh, Deformer, Part), "
                                + "shortName/defaultOrder/sketch/enableDrawOrderGroup/editColor (Part), "
                                + "visibility, lock, culling, opacity, drawOrder, invertedMask, Part compositing "
                                + "(useOffscreen, invertClippingMask, colorComposition, alphaComposition, maskIds, "
                                + "multiplyColor, screenColor on Cubism 5.3+), Model Alias properties (Cubism 5.3+), "
                                + "ArtMesh colorComposition and "
                                + "alphaComposition (Cubism 5.3+), multiplyColor, screenColor, "
                                + "native labelColor (ParameterGroup, Part, Deformer, ArtMesh), or optional palette "
                                + "labelTextColor on up to 64 objects in one batch. Use partId and parentDeformerId ([Root] detaches). "
                                + "Rotation: angle and baseAngle in degrees, scale as a factor. Warp: columns/rows and "
                                + "bezierColumns/bezierRows at bezierEditLevel 2 (default) or 3. Resampling can change shapes. "
                                + "Only change bezierEditType alone with explicit consent and confirmGlobalSetting:true. "
                                + "It affects all documents outside Undo. For ArtMesh colorComposition, use MULTIPLY for shadows "
                                + "and ADD for luminous highlights such as lower iris reflections. Verify blendMode as MULTIPLICATIVE or ADDITIVE."),
                entry("inputSchema", input),
                entry("outputSchema", output),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }
}
