package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.raster.McpPixelDiagnostics;
import dev.turboism.plugin.mcp.geometry.raster.McpWeightOverlayRenderer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Schemas for read-only ArtMesh, texture-atlas, and Deformer visual inspection tools. */
public final class McpVisualInspectSchemas {

    private static final List<String> ART_MESH_MODES = List.of("texture", "deformed");
    private static final List<String> FRAMING_MODES = List.of("roi", "targets", "full_model");
    private static final List<String> COORDINATE_SPACES = List.of("pixel", "model");
    private static final List<String> PIXEL_ATTRIBUTION_MODES = List.of(
            McpPixelDiagnostics.ATTRIBUTION_SOURCE_OVER, McpPixelDiagnostics.ATTRIBUTION_UNSUPPORTED_COMPOSITING);
    private static final List<String> PIXEL_LAYER_KINDS =
            List.of(McpPixelDiagnostics.KIND_ART_MESH, McpPixelDiagnostics.KIND_ART_PATH);
    private static final List<String> WEIGHT_MODES =
            List.of(McpWeightOverlayRenderer.MODE_SINGLE_GRADIENT, McpWeightOverlayRenderer.MODE_MULTI_PALETTE);
    private static final List<String> WEIGHT_SOURCE_KINDS =
            List.of(McpWeightOverlayRenderer.KIND_GLUE, McpWeightOverlayRenderer.KIND_ROTATION_DEFORMER);
    private static final int MAX_DIMENSION = McpMeshRasterizer.MAX_DIMENSION;
    private static final int MAX_PADDING = McpMeshRasterizer.MAX_PADDING;
    /** Constant or field for max target art meshes. */
    public static final int MAX_TARGET_ART_MESHES = 128;
    /** Constant or field for max target deformers. */
    public static final int MAX_TARGET_DEFORMERS = 64;
    /** Constant or field for max target parts. */
    public static final int MAX_TARGET_PARTS = 64;
    /** Constant or field for max pick points. */
    public static final int MAX_PICK_POINTS = 64;
    /** Constant or field for max pick rects. */
    public static final int MAX_PICK_RECTS = 32;
    /** Constant or field for max hits per point. */
    public static final int MAX_HITS_PER_POINT = 64;
    /** Constant or field for max hits per rect. */
    public static final int MAX_HITS_PER_RECT = 128;
    /** Constant or field for max pose parameters. */
    public static final int MAX_POSE_PARAMETERS = 256;
    /** Constant or field for max pick radius px. */
    public static final double MAX_PICK_RADIUS_PX = 64.0;

    private McpVisualInspectSchemas() {}

    /**
     * Handles art mesh definition.
     *
     * @return result of art mesh definition
     */
    public static Map<String, Object> artMeshDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry("artMeshId", id()),
                        entry("mode", enumSchema(ART_MESH_MODES)),
                        entry("maxDimension", boundedInt(1, MAX_DIMENSION)),
                        entry("padding", boundedInt(0, MAX_PADDING)),
                        entry("maskToMesh", booleanSchema()),
                        entry("expectedState", McpRenderDomain.bindingSchema())),
                List.of("artMeshId"));
        return definition(
                McpVisualInspectDomain.ART_MESH,
                "Render one ArtMesh image",
                "Reads the image of one ArtMesh as a PNG. Use mode='texture' (default) to inspect its sampled "
                        + "texture region for naming its display name and Inspector ID, or mode='deformed' to inspect "
                        + "its current-keyframe deformed appearance. Read-only; never modifies model state or Undo.",
                input,
                artMeshOutput());
    }

    /**
     * Handles texture atlas definition.
     *
     * @return result of texture atlas definition
     */
    public static Map<String, Object> textureAtlasDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry("atlasId", id()),
                        entry("atlasIndex", nonNegativeInteger()),
                        entry("maxDimension", boundedInt(1, MAX_DIMENSION)),
                        entry("showMeshBounds", booleanSchema()),
                        entry("expectedState", McpRenderDomain.bindingSchema())),
                List.of());
        return definition(
                McpVisualInspectDomain.TEXTURE_ATLAS,
                "Render one texture atlas page",
                "Reads one texture atlas page as a scaled PNG together with the UV pixel bounds of ArtMeshes "
                        + "sampling that atlas. Pass atlasId or atlasIndex (default 0). Optional showMeshBounds "
                        + "overlays numbered boxes matching the returned meshes list. Read-only.",
                input,
                textureAtlasOutput());
    }

    /**
     * Handles deformer definition.
     *
     * @return result of deformer definition
     */
    public static Map<String, Object> deformerDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry("deformerId", id()),
                        entry("maxDimension", boundedInt(1, MAX_DIMENSION)),
                        entry("padding", boundedInt(0, MAX_PADDING)),
                        entry("includeHidden", booleanSchema()),
                        entry("includeChildDeformers", booleanSchema()),
                        entry("showBounds", booleanSchema()),
                        entry("expectedState", McpRenderDomain.bindingSchema())),
                List.of("deformerId"));
        return definition(
                McpVisualInspectDomain.DEFORMER,
                "Render a deformer's current-keyframe appearance",
                "Composites all ArtMeshes under a WarpDeformer or RotationDeformer (recursively including child "
                        + "deformers by default) in their current-keyframe deformed pose and draw order as a tight "
                        + "PNG. Returns each mesh's pixelBounds and modelToPixelTransform. Optional showBounds "
                        + "overlays numbered boxes matching the meshes list. Read-only; never modifies visibility or Undo.",
                input,
                deformerOutput());
    }

    /**
     * Handles inspect definition.
     *
     * @return result of inspect definition
     */
    public static Map<String, Object> inspectDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry("roi", modelRoiSchema()),
                        entry("paddingModel", nonNegativeNumber()),
                        entry("maxDimension", boundedInt(1, MAX_DIMENSION)),
                        entry("width", boundedInt(1, MAX_DIMENSION)),
                        entry("height", boundedInt(1, MAX_DIMENSION)),
                        entry("padding", boundedInt(0, MAX_PADDING)),
                        entry("artMeshIds", boundedArray(id(), MAX_TARGET_ART_MESHES)),
                        entry("deformerIds", boundedArray(id(), MAX_TARGET_DEFORMERS)),
                        entry("partIds", boundedArray(id(), MAX_TARGET_PARTS)),
                        entry("includeHidden", booleanSchema()),
                        entry("includeChildDeformers", booleanSchema()),
                        entry("includeChildParts", booleanSchema()),
                        entry("overlays", overlaysInputSchema()),
                        entry("pixelDiagnostics", pixelDiagnosticsInputSchema()),
                        entry("retainCapture", booleanSchema()),
                        entry("expectedState", McpRenderDomain.bindingSchema())),
                List.of());
        return definition(
                McpVisualInspectDomain.INSPECT,
                "Render full-model software diagnostic view with ROI and overlays",
                "Composites the full visible model in its current evaluated pose using the software mesh rasterizer, "
                        + "framed by an explicit model-space roi or auto-framed around artMeshIds, deformerIds, or "
                        + "partIds with optional paddingModel. Returns an exact reversible modelToPixelTransform "
                        + "(including visibleRoi), supports toggleable wireframe, deformation strain heatmap, "
                        + "skinning/Glue weight heatmap and per-vertex weight pie charts, "
                        + "chain-colored deformer hierarchy, bounding boxes, and target isolation/dimming overlays, "
                        + "optional same-frame pixelDiagnostics for rectangular-region source_over layer "
                        + "attribution and single-mesh exclusion ablation (withoutArtMeshId) computed prior to overlays, "
                        + "and optional retainCapture to store the clean pre-overlay raster for turboism.render.compare. "
                        + "Read-only; never modifies visibility, parameters, selection, or Undo history.",
                input,
                inspectOutput());
    }

    /**
     * Handles pick definition.
     *
     * @return result of pick definition
     */
    public static Map<String, Object> pickDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry("points", nonEmptyBoundedArray(pointSchema(), MAX_PICK_POINTS)),
                        entry("rects", nonEmptyBoundedArray(modelRoiSchema(), MAX_PICK_RECTS)),
                        entry("coordinateSpace", enumSchema(COORDINATE_SPACES)),
                        entry("modelToPixelTransform", pickTransformInputSchema()),
                        entry("radiusPx", boundedNumber(0.0, MAX_PICK_RADIUS_PX)),
                        entry("radiusModel", nonNegativeNumber()),
                        entry("includeHidden", booleanSchema()),
                        entry("includeTransparent", booleanSchema()),
                        entry("maxHitsPerPoint", boundedInt(1, MAX_HITS_PER_POINT)),
                        entry("maxHitsPerRect", boundedInt(1, MAX_HITS_PER_RECT)),
                        entry("targetIds", boundedArray(id(), MAX_TARGET_ART_MESHES)),
                        entry(
                                "parameters",
                                linked(
                                        entry("type", "object"),
                                        entry("additionalProperties", numberSchema()),
                                        entry("maxProperties", MAX_POSE_PARAMETERS))),
                        entry("expectedState", McpRenderDomain.bindingSchema())),
                List.of());
        return definition(
                McpVisualInspectDomain.PICK,
                "Pick ArtMeshes and deformer chains from points or rects",
                "Resolves one or more pixel-space or model-space points and/or rectangular regions (rects) against "
                        + "evaluated ArtMesh triangles on the CPU, with optional detached parameter pose overrides "
                        + "(parameters) evaluated off the UI thread without mutating live parameters or Undo history. "
                        + "Returns intersecting ArtMeshes in front-to-back draw order with geometry/alpha details and "
                        + "parent Deformer and Part chains. Read-only.",
                input,
                pickOutput());
    }

    private static Map<String, Object> definition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> input,
            final Map<String, Object> output) {
        return linked(
                entry("name", name),
                entry("title", title),
                entry("description", description),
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

    private static Map<String, Object> boundedInt(final int min, final int max) {
        return Map.of("type", "integer", "minimum", min, "maximum", max);
    }

    private static Map<String, Object> nonNegativeNumber() {
        return Map.of("type", "number", "minimum", 0);
    }

    private static Map<String, Object> boundedNumber(final double min, final double max) {
        return Map.of("type", "number", "minimum", min, "maximum", max);
    }

    private static Map<String, Object> pointSchema() {
        return object(properties(entry("x", numberSchema()), entry("y", numberSchema())), List.of("x", "y"));
    }

    /**
     * Handles model roi schema.
     *
     * @return result of model roi schema
     */
    public static Map<String, Object> modelRoiSchema() {
        return object(
                properties(
                        entry("minX", numberSchema()),
                        entry("minY", numberSchema()),
                        entry("maxX", numberSchema()),
                        entry("maxY", numberSchema())),
                List.of("minX", "minY", "maxX", "maxY"));
    }

    /**
     * Handles overlays input schema.
     *
     * @return result of overlays input schema
     */
    public static Map<String, Object> overlaysInputSchema() {
        return object(
                properties(
                        entry("wireframe", booleanSchema()),
                        entry("strain", booleanSchema()),
                        entry("deformers", booleanSchema()),
                        entry("bounds", booleanSchema()),
                        entry("isolate", booleanSchema()),
                        entry("dimBackground", booleanSchema()),
                        entry("backgroundDimOpacity", boundedNumber(0.0, 1.0)),
                        entry("targetOnly", booleanSchema()),
                        entry("weightHeatmap", booleanSchema()),
                        entry("weightPies", booleanSchema()),
                        entry("weights", weightOverlayConfigInputSchema())),
                List.of());
    }

    private static Map<String, Object> weightOverlayConfigInputSchema() {
        return object(
                properties(
                        entry("mode", enumSchema(WEIGHT_MODES)),
                        entry("glueIds", boundedArray(id(), McpWeightOverlayRenderer.MAX_FILTER_GLUES)),
                        entry("deformerIds", boundedArray(id(), MAX_TARGET_DEFORMERS)),
                        entry("opacity", boundedNumber(0.0, 1.0)),
                        entry(
                                "pieRadiusPx",
                                boundedNumber(
                                        McpWeightOverlayRenderer.MIN_PIE_RADIUS_PX,
                                        McpWeightOverlayRenderer.MAX_PIE_RADIUS_PX)),
                        entry("minWeight", boundedNumber(0.0, 1.0)),
                        entry("pieStride", boundedInt(1, McpWeightOverlayRenderer.MAX_PIE_STRIDE)),
                        entry("maxPieVertices", boundedInt(1, McpWeightOverlayRenderer.MAX_PIE_VERTICES_LIMIT)),
                        entry("applyIntensity", booleanSchema())),
                List.of());
    }

    private static Map<String, Object> weightOverlayConfigOutputSchema() {
        return object(
                properties(
                        entry("mode", enumSchema(WEIGHT_MODES)),
                        entry("glueIds", array(stringSchema())),
                        entry("deformerIds", array(stringSchema())),
                        entry("opacity", numberSchema()),
                        entry("pieRadiusPx", numberSchema()),
                        entry("minWeight", numberSchema()),
                        entry("pieStride", nonNegativeInteger()),
                        entry("maxPieVertices", nonNegativeInteger()),
                        entry("applyIntensity", booleanSchema())),
                List.of(
                        "mode",
                        "glueIds",
                        "deformerIds",
                        "opacity",
                        "pieRadiusPx",
                        "minWeight",
                        "pieStride",
                        "maxPieVertices",
                        "applyIntensity"));
    }

    private static Map<String, Object> pixelDiagnosticsInputSchema() {
        return object(
                properties(
                        entry("region", array(nonNegativeInteger(), 4, 4)),
                        entry("threshold", boundedInt(0, McpPixelDiagnostics.MAX_THRESHOLD)),
                        entry("withoutArtMeshId", id())),
                List.of("region"));
    }

    private static Map<String, Object> pixelDiagnosticsOutputSchema() {
        final Map<String, Object> rgbaSchema = array(boundedInt(0, 255), 4, 4);
        final Map<String, Object> rectSchema = array(nonNegativeInteger(), 4, 4);
        final Map<String, Object> runSchema = array(nonNegativeInteger(), 3, 3);
        final Map<String, Object> layerProps = new LinkedHashMap<>();
        layerProps.put("id", stringSchema());
        layerProps.put("artMeshId", nullableString());
        layerProps.put("name", stringSchema());
        layerProps.put("kind", enumSchema(PIXEL_LAYER_KINDS));
        layerProps.put("drawOrder", integerSchema());
        layerProps.put("blendMode", stringSchema());
        layerProps.put("maskIds", array(stringSchema()));
        layerProps.put("invertedMask", booleanSchema());
        layerProps.put("visiblePixels", nonNegativeInteger());
        layerProps.put("bounds", nullable(rectSchema));
        layerProps.put("visibleRuns", array(runSchema));
        layerProps.put("coverageAlpha", boundedInt(0, 255));
        layerProps.put("contributionAlpha", numberSchema());
        layerProps.put("isolatedRgba", rgbaSchema);
        final Map<String, Object> layerSchema = object(
                Map.copyOf(layerProps),
                List.of("id", "artMeshId", "name", "kind", "drawOrder", "blendMode", "maskIds", "invertedMask"));
        final Map<String, Object> withoutMeshSchema = object(
                properties(
                        entry("artMeshId", stringSchema()),
                        entry("changedPixels", nonNegativeInteger()),
                        entry("bounds", nullable(rectSchema)),
                        entry("maxRgbaDelta", rgbaSchema)),
                List.of("artMeshId", "changedPixels", "bounds", "maxRgbaDelta"));
        return object(
                properties(
                        entry("region", rectSchema),
                        entry("threshold", boundedInt(0, McpPixelDiagnostics.MAX_THRESHOLD)),
                        entry("attribution", enumSchema(PIXEL_ATTRIBUTION_MODES)),
                        entry("rgba", nullable(rgbaSchema)),
                        entry("frontArtMeshId", nullableString()),
                        entry("layers", array(layerSchema)),
                        entry("withoutMesh", nullable(withoutMeshSchema))),
                List.of("region", "threshold", "attribution", "layers"));
    }

    private static Map<String, Object> overlaysOutputSchema() {
        return object(
                properties(
                        entry("wireframe", booleanSchema()),
                        entry("strain", booleanSchema()),
                        entry("deformers", booleanSchema()),
                        entry("bounds", booleanSchema()),
                        entry("isolate", booleanSchema()),
                        entry("dimBackground", booleanSchema()),
                        entry("backgroundDimOpacity", numberSchema()),
                        entry("targetOnly", booleanSchema()),
                        entry("weightHeatmap", booleanSchema()),
                        entry("weightPies", booleanSchema()),
                        entry("weights", nullable(weightOverlayConfigOutputSchema()))),
                List.of(
                        "wireframe",
                        "strain",
                        "deformers",
                        "bounds",
                        "isolate",
                        "dimBackground",
                        "backgroundDimOpacity",
                        "targetOnly",
                        "weightHeatmap",
                        "weightPies",
                        "weights"));
    }

    private static Map<String, Object> weightSummarySchema() {
        final Map<String, Object> paletteEntrySchema = object(
                properties(
                        entry("sourceId", stringSchema()),
                        entry("name", stringSchema()),
                        entry("kind", enumSchema(WEIGHT_SOURCE_KINDS)),
                        entry("rgb", array(boundedInt(0, 255), 3, 3)),
                        entry("hex", stringSchema())),
                List.of("sourceId", "name", "kind", "rgb", "hex"));
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("mode", enumSchema(WEIGHT_MODES));
        props.put("palette", array(paletteEntrySchema));
        props.put("evaluatedVertexCount", nonNegativeInteger());
        props.put("positiveVertexCount", nonNegativeInteger());
        props.put("multiSourceVertexCount", nonNegativeInteger());
        props.put("renderedPieCount", nonNegativeInteger());
        props.put("sampledPieStride", nonNegativeInteger());
        props.put("minWeight", numberSchema());
        props.put("maxWeight", numberSchema());
        props.put("matchedGlueIds", array(stringSchema()));
        props.put("seamBindingCount", nonNegativeInteger());
        props.put("providerVersion", nullableString());
        return object(
                Map.copyOf(props),
                List.of(
                        "mode",
                        "palette",
                        "evaluatedVertexCount",
                        "positiveVertexCount",
                        "multiSourceVertexCount",
                        "renderedPieCount",
                        "sampledPieStride",
                        "minWeight",
                        "maxWeight",
                        "matchedGlueIds",
                        "seamBindingCount",
                        "providerVersion"));
    }

    private static Map<String, Object> strainSummarySchema() {
        return object(
                properties(
                        entry("maxStrain", numberSchema()),
                        entry("meanStrain", numberSchema()),
                        entry("evaluatedTriangleCount", nonNegativeInteger()),
                        entry("highStrainTriangleCount", nonNegativeInteger()),
                        entry("invertedTriangleCount", nonNegativeInteger())),
                List.of(
                        "maxStrain",
                        "meanStrain",
                        "evaluatedTriangleCount",
                        "highStrainTriangleCount",
                        "invertedTriangleCount"));
    }

    /**
     * Handles inspect model to pixel transform schema.
     *
     * @return result of inspect model to pixel transform schema
     */
    public static Map<String, Object> inspectModelToPixelTransformSchema() {
        return object(
                properties(
                        entry("scale", numberSchema()),
                        entry("offsetX", numberSchema()),
                        entry("offsetY", numberSchema()),
                        entry("minModelX", numberSchema()),
                        entry("maxModelX", numberSchema()),
                        entry("minModelY", numberSchema()),
                        entry("maxModelY", numberSchema()),
                        entry("visibleRoi", modelRoiSchema()),
                        entry("imageWidth", nonNegativeInteger()),
                        entry("imageHeight", nonNegativeInteger()),
                        entry("formula", stringSchema()),
                        entry("inverseFormula", stringSchema())),
                List.of(
                        "scale",
                        "offsetX",
                        "offsetY",
                        "minModelX",
                        "maxModelX",
                        "minModelY",
                        "maxModelY",
                        "visibleRoi",
                        "imageWidth",
                        "imageHeight",
                        "formula",
                        "inverseFormula"));
    }

    private static Map<String, Object> pickTransformInputSchema() {
        return object(
                properties(
                        entry("scale", numberSchema()),
                        entry("offsetX", numberSchema()),
                        entry("offsetY", numberSchema()),
                        entry("minModelX", numberSchema()),
                        entry("maxModelX", numberSchema()),
                        entry("minModelY", numberSchema()),
                        entry("maxModelY", numberSchema()),
                        entry("visibleRoi", modelRoiSchema()),
                        entry("imageWidth", nonNegativeInteger()),
                        entry("imageHeight", nonNegativeInteger()),
                        entry("formula", stringSchema()),
                        entry("inverseFormula", stringSchema())),
                List.of("scale", "offsetX", "offsetY", "minModelX", "minModelY"));
    }

    private static Map<String, Object> pixelBoundsSchema() {
        return object(
                properties(
                        entry("x", nonNegativeInteger()),
                        entry("y", nonNegativeInteger()),
                        entry("width", nonNegativeInteger()),
                        entry("height", nonNegativeInteger())),
                List.of("x", "y", "width", "height"));
    }

    private static Map<String, Object> modelToPixelTransformSchema() {
        return object(
                properties(
                        entry("scale", numberSchema()),
                        entry("offsetX", numberSchema()),
                        entry("offsetY", numberSchema()),
                        entry("minModelX", numberSchema()),
                        entry("maxModelX", numberSchema()),
                        entry("minModelY", numberSchema()),
                        entry("maxModelY", numberSchema()),
                        entry("formula", stringSchema())),
                List.of("scale", "offsetX", "offsetY", "minModelX", "maxModelX", "minModelY", "maxModelY", "formula"));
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

    private static Map<String, Object> artMeshOutput() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("ok", constant(true));
        props.put("captureId", stringSchema());
        props.put("capturedAt", stringSchema());
        props.put("state", McpRenderDomain.bindingSchema());
        props.put("artMeshId", stringSchema());
        props.put("name", stringSchema());
        props.put("guid", nullableString());
        props.put("mode", enumSchema(ART_MESH_MODES));
        props.put("textureSourceKind", stringSchema());
        props.put("modelImageId", nullableString());
        props.put("textureAtlasId", nullableString());
        props.put("sourceRasterWidth", nonNegativeInteger());
        props.put("sourceRasterHeight", nonNegativeInteger());
        props.put("uvPixelBounds", pixelBoundsSchema());
        props.put("width", nonNegativeInteger());
        props.put("height", nonNegativeInteger());
        props.put("mimeType", stringSchema());
        props.put("byteLength", nonNegativeInteger());
        props.put("sha256", stringSchema());
        props.put("renderer", stringSchema());
        props.put("pixelCoordinates", stringSchema());
        props.put("modelToPixelTransform", nullable(modelToPixelTransformSchema()));
        return oneOf(
                object(Map.copyOf(props), List.of("ok", "width", "height", "mimeType", "byteLength", "sha256")),
                errorOutput());
    }

    private static Map<String, Object> textureAtlasOutput() {
        final Map<String, Object> meshRow = object(
                properties(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("uvPixelBounds", nullable(pixelBoundsSchema())),
                        entry("scaledPixelBounds", nullable(pixelBoundsSchema())),
                        entry("overlayIndex", nonNegativeInteger())),
                List.of("id", "name", "uvPixelBounds", "scaledPixelBounds"));
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("ok", constant(true));
        props.put("captureId", stringSchema());
        props.put("capturedAt", stringSchema());
        props.put("state", McpRenderDomain.bindingSchema());
        props.put("atlasId", stringSchema());
        props.put("atlasName", stringSchema());
        props.put("atlasIndex", nonNegativeInteger());
        props.put("atlasCount", nonNegativeInteger());
        props.put("declaredWidth", nonNegativeInteger());
        props.put("declaredHeight", nonNegativeInteger());
        props.put("sourceRasterWidth", nonNegativeInteger());
        props.put("sourceRasterHeight", nonNegativeInteger());
        props.put("width", nonNegativeInteger());
        props.put("height", nonNegativeInteger());
        props.put("pixelSource", stringSchema());
        props.put("meshCount", nonNegativeInteger());
        props.put("meshes", array(meshRow));
        props.put("mimeType", stringSchema());
        props.put("byteLength", nonNegativeInteger());
        props.put("sha256", stringSchema());
        props.put("renderer", stringSchema());
        props.put("pixelCoordinates", stringSchema());
        return oneOf(
                object(Map.copyOf(props), List.of("ok", "width", "height", "mimeType", "byteLength", "sha256")),
                errorOutput());
    }

    private static Map<String, Object> deformerOutput() {
        final Map<String, Object> paramRow = object(
                properties(
                        entry("id", stringSchema()),
                        entry("value", numberSchema()),
                        entry("defaultValue", numberSchema()),
                        entry("minValue", numberSchema()),
                        entry("maxValue", numberSchema())),
                List.of("id", "value"));
        final Map<String, Object> meshRow = object(
                properties(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("parentDeformerId", nullableString()),
                        entry("drawOrder", nonNegativeInteger()),
                        entry("opacity", numberSchema()),
                        entry("visibleInHierarchy", booleanSchema()),
                        entry("pixelBounds", nullable(pixelBoundsSchema())),
                        entry("overlayIndex", nonNegativeInteger())),
                List.of("id", "name", "drawOrder", "opacity", "visibleInHierarchy", "pixelBounds"));
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("ok", constant(true));
        props.put("captureId", stringSchema());
        props.put("capturedAt", stringSchema());
        props.put("state", McpRenderDomain.bindingSchema());
        props.put("parameters", array(paramRow));
        props.put("deformerId", stringSchema());
        props.put("deformerName", stringSchema());
        props.put("deformerKind", stringSchema());
        props.put("includeChildDeformers", booleanSchema());
        props.put("includeHidden", booleanSchema());
        props.put("childDeformerIds", array(stringSchema()));
        props.put("matchedMeshCount", nonNegativeInteger());
        props.put("renderedMeshCount", nonNegativeInteger());
        props.put("skippedHiddenCount", nonNegativeInteger());
        props.put("skippedNoPixelsCount", nonNegativeInteger());
        props.put("meshes", array(meshRow));
        props.put("width", nonNegativeInteger());
        props.put("height", nonNegativeInteger());
        props.put("mimeType", stringSchema());
        props.put("byteLength", nonNegativeInteger());
        props.put("sha256", stringSchema());
        props.put("renderer", stringSchema());
        props.put("pixelCoordinates", stringSchema());
        props.put("modelToPixelTransform", modelToPixelTransformSchema());
        return oneOf(
                object(Map.copyOf(props), List.of("ok", "width", "height", "mimeType", "byteLength", "sha256")),
                errorOutput());
    }

    private static Map<String, Object> inspectOutput() {
        final Map<String, Object> paramRow = object(
                properties(
                        entry("ordinal", nonNegativeInteger()),
                        entry("id", stringSchema()),
                        entry("value", numberSchema())),
                List.of("ordinal", "id", "value"));
        final Map<String, Object> meshRow = object(
                properties(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("parentDeformerId", nullableString()),
                        entry("drawOrder", nonNegativeInteger()),
                        entry("opacity", numberSchema()),
                        entry("visibleInHierarchy", booleanSchema()),
                        entry("pixelBounds", nullable(pixelBoundsSchema())),
                        entry("overlayIndex", nonNegativeInteger())),
                List.of("id", "name", "drawOrder", "opacity", "visibleInHierarchy", "pixelBounds"));
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("ok", constant(true));
        props.put("captureId", stringSchema());
        props.put("capturedAt", stringSchema());
        props.put("state", McpRenderDomain.bindingSchema());
        props.put("parameters", array(paramRow));
        props.put("framingMode", enumSchema(FRAMING_MODES));
        props.put("targetArtMeshIds", array(stringSchema()));
        props.put("targetDeformerIds", array(stringSchema()));
        props.put("targetPartIds", array(stringSchema()));
        props.put("includeHidden", booleanSchema());
        props.put("matchedMeshCount", nonNegativeInteger());
        props.put("renderedMeshCount", nonNegativeInteger());
        props.put("skippedHiddenCount", nonNegativeInteger());
        props.put("skippedNoPixelsCount", nonNegativeInteger());
        props.put("renderedDeformerCount", nonNegativeInteger());
        props.put("overlays", overlaysOutputSchema());
        props.put("strainSummary", nullable(strainSummarySchema()));
        props.put("weightSummary", nullable(weightSummarySchema()));
        props.put("meshes", array(meshRow));
        props.put("width", nonNegativeInteger());
        props.put("height", nonNegativeInteger());
        props.put("mimeType", stringSchema());
        props.put("byteLength", nonNegativeInteger());
        props.put("sha256", stringSchema());
        props.put("renderer", stringSchema());
        props.put("pixelCoordinates", stringSchema());
        props.put("modelToPixelTransform", inspectModelToPixelTransformSchema());
        props.put("pixelDiagnostics", nullable(pixelDiagnosticsOutputSchema()));
        props.put("captureRetained", booleanSchema());
        return oneOf(
                object(
                        Map.copyOf(props),
                        List.of("ok", "width", "height", "mimeType", "byteLength", "sha256", "modelToPixelTransform")),
                errorOutput());
    }

    private static Map<String, Object> pickOutput() {
        final Map<String, Object> deformerChainNode = object(
                properties(entry("id", stringSchema()), entry("name", stringSchema()), entry("kind", stringSchema())),
                List.of("id", "name", "kind"));
        final Map<String, Object> partChainNode =
                object(properties(entry("id", stringSchema()), entry("name", stringSchema())), List.of("id", "name"));
        final Map<String, Object> uvSchema =
                object(properties(entry("u", numberSchema()), entry("v", numberSchema())), List.of("u", "v"));
        final Map<String, Object> hitRow = object(
                properties(
                        entry("artMeshId", stringSchema()),
                        entry("name", stringSchema()),
                        entry("drawOrder", nonNegativeInteger()),
                        entry("opacity", numberSchema()),
                        entry("visibleInHierarchy", booleanSchema()),
                        entry("triangleIndex", nonNegativeInteger()),
                        entry("vertexIndices", array(nonNegativeInteger(), 3, 3)),
                        entry("barycentric", array(numberSchema(), 3, 3)),
                        entry("hitModelPoint", pointSchema()),
                        entry("distanceModel", numberSchema()),
                        entry("distancePx", nullable(numberSchema())),
                        entry("uv", uvSchema),
                        entry("sampledAlpha", nullable(numberSchema())),
                        entry("effectiveAlpha", numberSchema()),
                        entry("parentDeformerId", nullableString()),
                        entry("deformerChain", array(deformerChainNode)),
                        entry("parentPartId", nullableString()),
                        entry("partChain", array(partChainNode))),
                List.of(
                        "artMeshId",
                        "name",
                        "drawOrder",
                        "opacity",
                        "visibleInHierarchy",
                        "triangleIndex",
                        "vertexIndices",
                        "barycentric",
                        "hitModelPoint",
                        "distanceModel",
                        "distancePx",
                        "uv",
                        "sampledAlpha",
                        "effectiveAlpha",
                        "parentDeformerId",
                        "deformerChain",
                        "parentPartId",
                        "partChain"));
        final Map<String, Object> pointResult = object(
                properties(
                        entry("queryPoint", pointSchema()),
                        entry("modelPoint", pointSchema()),
                        entry("hitCount", nonNegativeInteger()),
                        entry("hits", array(hitRow))),
                List.of("queryPoint", "modelPoint", "hitCount", "hits"));
        final Map<String, Object> rectHitRow = object(
                properties(
                        entry("artMeshId", stringSchema()),
                        entry("name", stringSchema()),
                        entry("drawOrder", nonNegativeInteger()),
                        entry("opacity", numberSchema()),
                        entry("visibleInHierarchy", booleanSchema()),
                        entry("boundsModel", modelRoiSchema()),
                        entry("intersectionBoundsModel", modelRoiSchema()),
                        entry("intersectingTriangleCount", nonNegativeInteger()),
                        entry("sampleModelPoint", pointSchema()),
                        entry("sampledAlpha", nullable(numberSchema())),
                        entry("effectiveAlpha", numberSchema()),
                        entry("parentDeformerId", nullableString()),
                        entry("deformerChain", array(deformerChainNode)),
                        entry("parentPartId", nullableString()),
                        entry("partChain", array(partChainNode))),
                List.of(
                        "artMeshId",
                        "name",
                        "drawOrder",
                        "opacity",
                        "visibleInHierarchy",
                        "boundsModel",
                        "intersectionBoundsModel",
                        "intersectingTriangleCount",
                        "sampleModelPoint",
                        "sampledAlpha",
                        "effectiveAlpha",
                        "parentDeformerId",
                        "deformerChain",
                        "parentPartId",
                        "partChain"));
        final Map<String, Object> rectResult = object(
                properties(
                        entry("queryRect", modelRoiSchema()),
                        entry("modelRect", modelRoiSchema()),
                        entry("hitCount", nonNegativeInteger()),
                        entry("hits", array(rectHitRow))),
                List.of("queryRect", "modelRect", "hitCount", "hits"));
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("ok", constant(true));
        props.put("state", McpRenderDomain.bindingSchema());
        props.put("coordinateSpace", enumSchema(COORDINATE_SPACES));
        props.put("radiusModel", numberSchema());
        props.put("radiusPx", nullable(numberSchema()));
        props.put("includeHidden", booleanSchema());
        props.put("includeTransparent", booleanSchema());
        props.put("evaluatedMeshCount", nonNegativeInteger());
        props.put("results", array(pointResult));
        props.put("rectResults", array(rectResult));
        return oneOf(object(Map.copyOf(props), List.of("ok", "state", "coordinateSpace", "results")), errorOutput());
    }
}
