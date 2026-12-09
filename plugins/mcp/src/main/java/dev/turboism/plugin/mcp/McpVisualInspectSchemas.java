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
                permissiveOutput());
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
                permissiveOutput());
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
                permissiveOutput());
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

    private static Map<String, Object> permissiveOutput() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("ok", booleanSchema());
        props.put("error", Map.of("type", "object", "additionalProperties", true));
        props.put("state", Map.of("type", "object", "additionalProperties", true));
        props.put("width", nonNegativeInteger());
        props.put("height", nonNegativeInteger());
        props.put("mimeType", stringSchema());
        props.put("byteLength", nonNegativeInteger());
        props.put("sha256", stringSchema());
        return linked(
                entry("type", "object"),
                entry("properties", Map.copyOf(props)),
                entry("required", List.of("ok")),
                entry("additionalProperties", true));
    }
}
