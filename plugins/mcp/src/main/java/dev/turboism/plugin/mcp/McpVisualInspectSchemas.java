package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Schemas for read-only ArtMesh, texture-atlas, and Deformer visual inspection tools. */
final class McpVisualInspectSchemas {

    private static final List<String> ART_MESH_MODES = List.of("texture", "deformed");
    private static final int MAX_DIMENSION = McpMeshRasterizer.MAX_DIMENSION;
    private static final int MAX_PADDING = McpMeshRasterizer.MAX_PADDING;

    private McpVisualInspectSchemas() {}

    static Map<String, Object> artMeshDefinition() {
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

    static Map<String, Object> textureAtlasDefinition() {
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

    static Map<String, Object> deformerDefinition() {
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
}
