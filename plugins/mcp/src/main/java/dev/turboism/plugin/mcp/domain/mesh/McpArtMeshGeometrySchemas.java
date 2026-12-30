package dev.turboism.plugin.mcp.domain.mesh;

import static dev.turboism.plugin.mcp.domain.mesh.McpArtMeshGeometryDomain.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe;
import dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** MCP tool JSON schema definitions for {@link McpArtMeshGeometryDomain}. */
final class McpArtMeshGeometrySchemas {

    private McpArtMeshGeometrySchemas() {}

    static Map<String, Object> inspectTextureDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put(
                "maxDimension",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        McpArtMeshTextureInspector.MIN_IMAGE_DIMENSION,
                        "maximum",
                        McpArtMeshTextureInspector.MAX_IMAGE_DIMENSION));
        props.put(
                "paddingPixels",
                Map.of("type", "integer", "minimum", 0, "maximum", McpArtMeshTextureInspector.MAX_PADDING_PIXELS));
        props.put("fullTexture", Map.of("type", "boolean"));
        props.put("overlayMesh", Map.of("type", "boolean"));
        props.put("includeContours", Map.of("type", "boolean"));
        props.put(
                "alphaThreshold",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        McpArtMeshTextureInspector.MIN_ALPHA_THRESHOLD,
                        "maximum",
                        McpArtMeshTextureInspector.MAX_ALPHA_THRESHOLD));
        props.put(
                "contourTolerancePx",
                Map.of(
                        "type",
                        "number",
                        "minimum",
                        McpArtMeshTextureInspector.MIN_CONTOUR_TOLERANCE_PX,
                        "maximum",
                        McpArtMeshTextureInspector.MAX_CONTOUR_TOLERANCE_PX));
        final var input = Map.of(
                "type", "object", "properties", props, "required", List.of("artMeshId"), "additionalProperties", false);

        final var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        final var bounds = object(Map.of(
                "minX",
                Map.of("type", "number"),
                "minY",
                Map.of("type", "number"),
                "maxX",
                Map.of("type", "number"),
                "maxY",
                Map.of("type", "number")));
        final var nullableBounds = Map.of("oneOf", List.of(bounds, Map.of("type", "null")));
        final var affine = array(Map.of("type", "number"), AFFINE_ELEMENTS, AFFINE_ELEMENTS);
        final var crop = object(Map.of(
                "x",
                Map.of("type", "integer", "minimum", 0),
                "y",
                Map.of("type", "integer", "minimum", 0),
                "width",
                Map.of("type", "integer", "minimum", 1),
                "height",
                Map.of("type", "integer", "minimum", 1)));
        final var transforms = object(Map.of(
                "imagePixelToCanvas",
                affine,
                "canvasToImagePixel",
                affine,
                "canvasToUv",
                affine,
                "uvToCanvas",
                affine));
        final var currentMesh = object(Map.of(
                "vertexCount",
                Map.of("type", "integer", "minimum", 0),
                "triangleCount",
                Map.of("type", "integer", "minimum", 0)));
        final var contour = object(Map.of(
                "kind",
                Map.of("enum", List.of("outer", "hole")),
                "canvasPoints",
                array(point, MIN_RING_VERTICES, McpArtMeshTextureInspector.MAX_TOTAL_CONTOUR_POINTS),
                "imagePoints",
                array(point, MIN_RING_VERTICES, McpArtMeshTextureInspector.MAX_TOTAL_CONTOUR_POINTS)));

        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("textureWidth", Map.of("type", "integer", "minimum", 1));
        okFields.put("textureHeight", Map.of("type", "integer", "minimum", 1));
        okFields.put("imageWidth", Map.of("type", "integer", "minimum", 1));
        okFields.put("imageHeight", Map.of("type", "integer", "minimum", 1));
        okFields.put("crop", crop);
        okFields.put("scale", Map.of("type", "number"));
        okFields.put("overlayMesh", Map.of("type", "boolean"));
        okFields.put("meshBoundsCanvas", bounds);
        okFields.put("opaqueBoundsCanvas", nullableBounds);
        okFields.put("opaqueBoundsImage", nullableBounds);
        okFields.put("transforms", transforms);
        okFields.put("currentMesh", currentMesh);
        okFields.put("contours", array(contour, 0, McpArtMeshTextureInspector.MAX_CONTOURS));

        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                INSPECT_TEXTURE,
                "title",
                "Inspect ArtMesh texture, coordinates, and alpha contours",
                "description",
                "Returns the ArtMesh's cropped PNG texture (optional wireframe overlay via overlayMesh=true), exact 2x3 coordinate affines (imagePixelToCanvas, canvasToImagePixel, canvasToUv, uvToCanvas), opaque bounds, and simplified alpha-silhouette contours in canvas and image pixel space for custom vertex and edge placement.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    static Map<String, Object> inspectSilhouetteDefinition() {
        final var idSchema = Map.<String, Object>of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH);
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", idSchema);
        props.put("artMeshIds", array(idSchema, 1, MAX_EXPLICIT_TARGETS));
        props.put("partIds", array(idSchema, 1, MAX_EXPLICIT_TARGETS));
        props.put("includeDescendantParts", Map.of("type", "boolean"));
        props.put("applyToAll", Map.of("type", "boolean"));
        props.put("useSelection", Map.of("type", "boolean"));
        props.put(
                "alphaThreshold",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        DeclarativeMeshRecipe.MIN_ALPHA_THRESHOLD,
                        "maximum",
                        DeclarativeMeshRecipe.MAX_ALPHA_THRESHOLD));
        props.put(
                "paddingPixels",
                Map.of("type", "integer", "minimum", 0, "maximum", McpSilhouetteRenderer.MAX_SILHOUETTE_PADDING_PX));
        props.put(
                "maxDimension",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        McpSilhouetteRenderer.MIN_SILHOUETTE_DIM,
                        "maximum",
                        McpSilhouetteRenderer.MAX_SILHOUETTE_DIM));
        props.put("maxImages", Map.of("type", "integer", "minimum", 0, "maximum", MAX_SILHOUETTE_BATCH_IMAGES));
        props.put("includeBodyOverview", Map.of("type", "boolean"));
        props.put(
                "bodyOverviewMaxDimension",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        McpSilhouetteRenderer.MIN_BODY_OVERVIEW_DIM,
                        "maximum",
                        McpSilhouetteRenderer.MAX_BODY_OVERVIEW_DIM));
        props.put("overlayCurrentMesh", Map.of("type", "boolean"));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);

        final var rectSchema = rectSchema();
        final var uvPointSchema = object(Map.of("u", Map.of("type", "number"), "v", Map.of("type", "number")));
        final var currentMesh = object(Map.of(
                "vertexCount",
                Map.of("type", "integer", "minimum", 0),
                "triangleCount",
                Map.of("type", "integer", "minimum", 0)));
        final var normBounds = object(Map.of(
                "minX",
                Map.of("type", "number"),
                "minY",
                Map.of("type", "number"),
                "maxX",
                Map.of("type", "number"),
                "maxY",
                Map.of("type", "number")));
        final var nullableNormBounds = Map.of("oneOf", List.of(normBounds, Map.of("type", "null")));
        final var nullablePosInt =
                Map.of("oneOf", List.of(Map.of("type", "integer", "minimum", 1), Map.of("type", "null")));
        final var nullableNonNegInt =
                Map.of("oneOf", List.of(Map.of("type", "integer", "minimum", 0), Map.of("type", "null")));

        final var silhouetteFields = new LinkedHashMap<String, Object>();
        silhouetteFields.put("rasterWidth", Map.of("type", "integer", "minimum", 1));
        silhouetteFields.put("rasterHeight", Map.of("type", "integer", "minimum", 1));
        silhouetteFields.put("cropRect", rectSchema);
        silhouetteFields.put("tightAlphaRect", rectSchema);
        silhouetteFields.put("cropAspectRatio", Map.of("type", "number"));
        silhouetteFields.put("opaquePixelCount", Map.of("type", "integer", "minimum", 0));
        silhouetteFields.put("opaqueAreaRatio", Map.of("type", "number"));
        silhouetteFields.put("opaqueAreaRatioInCrop", Map.of("type", "number"));
        silhouetteFields.put("centroidCropUv", uvPointSchema);
        silhouetteFields.put("poleOfInaccessibilityCropUv", uvPointSchema);
        silhouetteFields.put("solidity", Map.of("type", "number"));
        silhouetteFields.put("elongationRatio", Map.of("type", "number"));
        silhouetteFields.put("principalAngleDeg", Map.of("type", "number"));
        silhouetteFields.put("estimatedPeakCount", Map.of("type", "integer", "minimum", 0));
        silhouetteFields.put("estimatedValleyCount", Map.of("type", "integer", "minimum", 0));
        silhouetteFields.put("radialModulationRatio", Map.of("type", "number"));
        silhouetteFields.put("skeletonLengthPx", Map.of("type", "number"));
        silhouetteFields.put("meanHalfWidthPx", Map.of("type", "number"));
        silhouetteFields.put("maxHalfWidthPx", Map.of("type", "number"));
        silhouetteFields.put("lengthToWidthRatio", Map.of("type", "number"));
        silhouetteFields.put("shapeHint", Map.of("type", "string", "minLength", 1));
        silhouetteFields.put(
                "suggestedTopology",
                Map.of(
                        "type",
                        "string",
                        "enum",
                        List.of(
                                "concentric_radial",
                                "medial_axis_strip",
                                "contour_offset_grid",
                                "feature_anchored_patch")));
        silhouetteFields.put("recommendedRecipe", DeclarativeMeshRecipe.jsonSchema());
        final var silhouetteObj = object(silhouetteFields);
        final var framesObj = coordinateFramesSchema();

        final var targetRowFields = new LinkedHashMap<String, Object>();
        targetRowFields.put("artMeshId", idSchema);
        targetRowFields.put("artMeshName", idSchema);
        targetRowFields.put("currentMesh", currentMesh);
        targetRowFields.put("imageIndex", nullableNonNegInt);
        targetRowFields.put("imageWidth", nullablePosInt);
        targetRowFields.put("imageHeight", nullablePosInt);
        targetRowFields.put("coordinateFrames", framesObj);
        targetRowFields.put("silhouette", silhouetteObj);

        final var skippedRow = object(Map.of(
                "artMeshId",
                idSchema,
                "reason",
                Map.of("type", "string", "minLength", 1, "maxLength", MAX_MESSAGE_LENGTH)));

        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", idSchema);
        okFields.put("artMeshName", idSchema);
        okFields.put("selectionResolved", Map.of("type", "boolean"));
        okFields.put("selectedArtMeshIds", array(idSchema, 0, MAX_EXPLICIT_TARGETS));
        okFields.put("currentMesh", currentMesh);
        okFields.put("imageWidth", nullablePosInt);
        okFields.put("imageHeight", nullablePosInt);
        okFields.put("bodyOverviewIncluded", Map.of("type", "boolean"));
        okFields.put("bodyLocationNormalized", nullableNormBounds);
        okFields.put("coordinateFrames", framesObj);
        okFields.put("silhouette", silhouetteObj);
        okFields.put("totalTargetCount", Map.of("type", "integer", "minimum", 1));
        okFields.put("inspectedCount", Map.of("type", "integer", "minimum", 1));
        okFields.put("skippedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("truncated", Map.of("type", "boolean"));
        okFields.put("targets", array(object(targetRowFields), 1, MAX_EXPLICIT_TARGETS));
        okFields.put("skipped", array(skippedRow, 0, MAX_EXPLICIT_TARGETS));

        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                INSPECT_SILHOUETTE,
                "title",
                "Inspect ArtMesh silhouette(s) and intrinsic geometry for declarative meshing",
                "description",
                "Inspects one or many ArtMeshes (explicit artMeshId/artMeshIds, partIds, applyToAll=true, or active Editor selection including selected ArtMeshes, Parts, and Deformers when omitted/useSelection=true). Returns cropped HD PNGs (capped by maxImages), optional full-body locating thumbnail with red highlight boxes (includeBodyOverview=true), and per-mesh intrinsic statistics with starter Schema v1 recipes.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    static Map<String, Object> applyDeclarativeDefinition() {
        final var idSchema = Map.<String, Object>of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH);
        final var recipeSchema = DeclarativeMeshRecipe.jsonSchema();
        final var itemProps = new LinkedHashMap<String, Object>();
        itemProps.put("artMeshId", idSchema);
        itemProps.put("recipe", recipeSchema);
        final var itemSchema = object(itemProps, List.of("artMeshId"));

        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", idSchema);
        props.put("recipe", recipeSchema);
        props.put("items", array(itemSchema, 1, MAX_EXPLICIT_TARGETS));
        props.put("artMeshIds", array(idSchema, 1, MAX_EXPLICIT_TARGETS));
        props.put("partIds", array(idSchema, 1, MAX_EXPLICIT_TARGETS));
        props.put("includeDescendantParts", Map.of("type", "boolean"));
        props.put("applyToAll", Map.of("type", "boolean"));
        props.put("useSelection", Map.of("type", "boolean"));
        props.put(
                "outer_margin_px",
                Map.of(
                        "type",
                        "number",
                        "minimum",
                        DeclarativeMeshRecipe.MIN_OUTER_MARGIN_PX,
                        "maximum",
                        DeclarativeMeshRecipe.MAX_OUTER_MARGIN_PX));
        props.put(
                "alpha_threshold",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        DeclarativeMeshRecipe.MIN_ALPHA_THRESHOLD,
                        "maximum",
                        DeclarativeMeshRecipe.MAX_ALPHA_THRESHOLD));
        props.put(
                "max_vertices",
                Map.of(
                        "type",
                        "integer",
                        "minimum",
                        DeclarativeMeshRecipe.MIN_MAX_VERTICES,
                        "maximum",
                        DeclarativeMeshRecipe.MAX_MAX_VERTICES));
        props.put("skipUnavailable", Map.of("type", "boolean"));
        props.put("dry_run", Map.of("type", "boolean"));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);

        final var topologyEnum = Map.<String, Object>of(
                "type",
                "string",
                "enum",
                List.of("concentric_radial", "medial_axis_strip", "contour_offset_grid", "feature_anchored_patch"));
        final var qualitySchema = qualityReportSchema();
        final var rowProps = new LinkedHashMap<String, Object>();
        rowProps.put("artMeshId", idSchema);
        rowProps.put("status", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        rowProps.put("topology", topologyEnum);
        rowProps.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        rowProps.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        rowProps.put("outerBoundaryEdgeCount", Map.of("type", "integer", "minimum", 0));
        rowProps.put("minInteriorAngleDeg", Map.of("type", "number"));
        rowProps.put("passed", Map.of("type", "boolean"));
        rowProps.put("error", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        final var rowSchema = object(rowProps, List.of("artMeshId", "status"));

        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", idSchema);
        okFields.put("dry_run", Map.of("type", "boolean"));
        okFields.put("applied", Map.of("type", "boolean"));
        okFields.put("transactionStatus", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        okFields.put("historyEntryId", nullableString());
        okFields.put("topology", topologyEnum);
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 3));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 1));
        okFields.put("outerBoundaryEdgeCount", Map.of("type", "integer", "minimum", 3));
        okFields.put("minInteriorAngleDeg", Map.of("type", "number"));
        okFields.put("quality", qualitySchema);
        okFields.put("coordinateFrames", coordinateFramesSchema());
        okFields.put("processedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("skippedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("failedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("results", array(rowSchema, 0, MAX_REPORTED_MESH_ROWS));

        final var errFields = new LinkedHashMap<String, Object>();
        errFields.put("ok", Map.of("const", false));
        errFields.put("error", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        errFields.put("message", Map.of("type", "string", "maxLength", MAX_MESSAGE_LENGTH));
        errFields.put("artMeshId", idSchema);
        errFields.put("dry_run", Map.of("type", "boolean"));
        errFields.put("applied", Map.of("type", "boolean"));
        errFields.put("transactionStatus", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        errFields.put("quality", qualitySchema);

        final var output = Map.of(
                "oneOf",
                List.of(
                        object(
                                okFields,
                                List.of(
                                        "ok",
                                        "dry_run",
                                        "applied",
                                        "transactionStatus",
                                        "historyEntryId",
                                        "processedCount",
                                        "skippedCount",
                                        "failedCount",
                                        "results")),
                        object(errFields, List.of("ok", "error"))));
        return Map.of(
                "name",
                APPLY_DECLARATIVE,
                "title",
                "Apply declarative semantic ArtMesh topology (single, selection, batch, or all)",
                "description",
                "Solves Schema v1 declarative topology recipes (concentric_radial, medial_axis_strip, contour_offset_grid, feature_anchored_patch) in-process with outward anti-clipping margin, CDT valley clipping, and manifold quality gating. Supports single artMeshId, custom per-mesh items[], current Editor selection (useSelection=true, expanding selected ArtMeshes, Parts, and Deformers), artMeshIds, partIds, or applyToAll=true. Omit recipe to auto-derive each mesh's intrinsic semantic topology from its alpha silhouette. Set dry_run=true to preview without mutating; commits inside Undoable Editor transactions when dry_run=false.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> rectSchema() {
        return object(Map.of(
                "x",
                Map.of("type", "integer", "minimum", 0),
                "y",
                Map.of("type", "integer", "minimum", 0),
                "width",
                Map.of("type", "integer", "minimum", 1),
                "height",
                Map.of("type", "integer", "minimum", 1)));
    }

    private static Map<String, Object> coordinateFramesSchema() {
        final var rect = rectSchema();
        final var fields = new LinkedHashMap<String, Object>();
        fields.put("rasterWidth", Map.of("type", "integer", "minimum", 1));
        fields.put("rasterHeight", Map.of("type", "integer", "minimum", 1));
        fields.put("cropRect", rect);
        fields.put("tightAlphaRect", rect);
        return object(fields);
    }

    private static Map<String, Object> qualityReportSchema() {
        final var fields = new LinkedHashMap<String, Object>();
        fields.put("passed", Map.of("type", "boolean"));
        fields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        fields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        fields.put("outerBoundaryEdgeCount", Map.of("type", "integer", "minimum", 0));
        fields.put("orphanVertexCount", Map.of("type", "integer", "minimum", 0));
        fields.put("degenerateTriangleCount", Map.of("type", "integer", "minimum", 0));
        fields.put("flippedTriangleCount", Map.of("type", "integer", "minimum", 0));
        fields.put("consistentCcwWinding", Map.of("type", "boolean"));
        fields.put("nonManifoldEdgeCount", Map.of("type", "integer", "minimum", 0));
        fields.put("duplicateTriangleCount", Map.of("type", "integer", "minimum", 0));
        fields.put("selfIntersectingTrianglePairs", Map.of("type", "integer", "minimum", 0));
        fields.put("uvBoundsValid", Map.of("type", "boolean"));
        fields.put("minInteriorAngleDeg", Map.of("type", "number"));
        fields.put("maxInteriorAngleDeg", Map.of("type", "number"));
        fields.put("meanMinAngleDeg", Map.of("type", "number"));
        fields.put("opaqueCoverageRatio", Map.of("type", "number"));
        fields.put("violations", array(Map.of("type", "string"), 0, MAX_VIOLATION_ITEMS));
        return object(fields);
    }

    static Map<String, Object> replaceGeometryDefinition() {
        final var point = object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")));
        final var nonNegInt = Map.<String, Object>of("type", "integer", "minimum", 0);
        final var edgePair = array(nonNegInt, EDGE_ENDPOINT_COUNT, EDGE_ENDPOINT_COUNT);
        final var polyline = array(nonNegInt, MIN_POLYLINE_VERTICES, MAX_VERTICES);
        final var ring = array(nonNegInt, MIN_RING_VERTICES, MAX_VERTICES);
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("positions", array(point, MIN_VERTICES, MAX_VERTICES));
        props.put("uvs", array(point, MIN_VERTICES, MAX_VERTICES));
        props.put("triangleIndices", array(nonNegInt, MIN_VERTICES, MAX_TRIANGLES_INDICES));
        props.put("constrainedEdges", array(edgePair, 0, MAX_CONSTRAINED_EDGES));
        props.put("polylines", array(polyline, 0, MAX_POLYLINES));
        props.put("domainRings", array(ring, 0, MAX_DOMAIN_RINGS));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "positions"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("uvProjected", Map.of("type", "boolean"));
        okFields.put("autoTriangulated", Map.of("type", "boolean"));
        okFields.put("constrainedEdgeCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("domainRingCount", Map.of("type", "integer", "minimum", 0));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                REPLACE_GEOMETRY,
                "title",
                "Replace existing ArtMesh geometry (LLM self-meshing)",
                "description",
                "Replace an existing ArtMesh's vertex positions, UVs, and triangle topology in one Undo step. Omit uvs to project UVs automatically from the existing mesh's affine transform. Omit triangleIndices to run Constrained Delaunay Triangulation automatically, optionally enforcing constrainedEdges ([u,v] pairs), polylines (ordered vertex chains), and domainRings (closed outer/hole boundary loops that clip outside triangles).",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> autoMeshDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("preset", Map.of("enum", SUPPORTED_PRESETS));
        props.put("outerDensity", Map.of("type", "integer", "minimum", 1));
        props.put("innerDensity", Map.of("type", "integer", "minimum", 0));
        props.put("margin", Map.of("type", "integer", "minimum", 0));
        props.put("innerMargin", Map.of("type", "integer", "minimum", 0));
        props.put("minMargin", Map.of("type", "integer", "minimum", 0));
        props.put("densityScale", Map.of("type", "number", "exclusiveMinimum", 0));
        props.put("minBoundsPt", Map.of("type", "integer", "minimum", 0));
        props.put("thresholdAlpha", Map.of("type", "integer", "minimum", 0, "maximum", 255));
        props.put("algorithmId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("algorithmParameters", Map.of("type", "object"));
        props.put(
                "artMeshIds",
                array(Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH), 1, MAX_EXPLICIT_TARGETS));
        props.put(
                "partIds",
                array(Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH), 1, MAX_EXPLICIT_TARGETS));
        props.put("includeDescendantParts", Map.of("type", "boolean"));
        props.put("applyToAll", Map.of("type", "boolean"));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);
        final var meshRow = object(Map.of(
                "artMeshId",
                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                "vertexCount",
                Map.of("type", "integer", "minimum", 0),
                "triangleCount",
                Map.of("type", "integer", "minimum", 0)));
        final var optionsOut = object(
                properties(
                        entry("outerDensity", Map.of("type", "integer", "minimum", 1)),
                        entry("innerDensity", Map.of("type", "integer", "minimum", 0)),
                        entry("margin", Map.of("type", "integer", "minimum", 0)),
                        entry("innerMargin", Map.of("type", "integer", "minimum", 0)),
                        entry("minMargin", Map.of("type", "integer", "minimum", 0)),
                        entry("densityScale", Map.of("type", "number", "exclusiveMinimum", 0)),
                        entry("minBoundsPt", Map.of("type", "integer", "minimum", 0)),
                        entry("thresholdAlpha", Map.of("type", "integer", "minimum", 0, "maximum", 255))),
                List.of(
                        "outerDensity",
                        "innerDensity",
                        "margin",
                        "innerMargin",
                        "minMargin",
                        "densityScale",
                        "minBoundsPt",
                        "thresholdAlpha"));
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("preset", Map.of("enum", SUPPORTED_PRESETS));
        okFields.put("options", optionsOut);
        okFields.put("algorithmId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("processedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("skippedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("meshesPreview", array(meshRow, 0, MAX_REPORTED_MESH_ROWS));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(
                                okFields,
                                List.of("ok", "preset", "options", "processedCount", "skippedCount", "meshesPreview")),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                AUTO_MESH,
                "title",
                "Run native Cubism Auto-Mesh generator or registered algorithm in batch",
                "description",
                "Invoke Cubism's native texture-contour Auto-Mesh generator (with preset and optional 8-field MeshGenerateSetting overrides) or a registered AutoMeshAlgorithm for specified artMeshIds, partIds, or all ArtMeshes.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> resizeWithScaleDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("scaleX", Map.of("type", "number"));
        props.put("scaleY", Map.of("type", "number"));
        props.put("anchor", object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number"))));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "scaleX", "scaleY"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("scaleX", Map.of("type", "number"));
        okFields.put("scaleY", Map.of("type", "number"));
        okFields.put("anchor", object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number"))));
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                RESIZE_WITH_SCALE,
                "title",
                "Resize ArtMesh source and keyforms with scale",
                "description",
                "Scales an ArtMesh's source geometry and all stored keyforms around an anchor point (defaulting to the mesh bounding-box center) in one Undo group.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        false,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> shiftDrawOrdersDefinition() {
        final var itemProps = new LinkedHashMap<String, Object>();
        itemProps.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        itemProps.put("delta", Map.of("type", "integer"));
        itemProps.put("drawOrder", Map.of("type", "integer"));
        final var props = new LinkedHashMap<String, Object>();
        props.put(
                "artMeshIds",
                array(Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH), 1, MAX_EXPLICIT_TARGETS));
        props.put(
                "partIds",
                array(Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH), 1, MAX_EXPLICIT_TARGETS));
        props.put("includeDescendantParts", Map.of("type", "boolean"));
        props.put("applyToAll", Map.of("type", "boolean"));
        props.put("delta", Map.of("type", "integer"));
        props.put("drawOrder", Map.of("type", "integer"));
        props.put(
                "items",
                array(
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                itemProps,
                                "required",
                                List.of("artMeshId"),
                                "additionalProperties",
                                false),
                        1,
                        MAX_EXPLICIT_TARGETS));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);
        final var row = object(Map.of(
                "artMeshId",
                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                "beforeDrawOrder",
                Map.of("type", "integer", "minimum", 0, "maximum", 1000),
                "afterDrawOrder",
                Map.of("type", "integer", "minimum", 0, "maximum", 1000)));
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("updatedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("clampedCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("meshesPreview", array(row, 0, MAX_REPORTED_MESH_ROWS));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                SHIFT_DRAW_ORDERS,
                "title",
                "Batch shift ArtMesh draw orders",
                "description",
                "Applies relative delta or absolute draw-order shifts clamped to [0, 1000] across explicit artMeshIds, partIds subtrees, all model ArtMeshes, or per-mesh items in one Undo step.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        false,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> topologyOpDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("operation", Map.of("enum", TOPOLOGY_OPS));
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("operation", "artMeshId"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("operation", Map.of("enum", TOPOLOGY_OPS));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("applied", Map.of("type", "boolean"));
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                TOPOLOGY_OP,
                "title",
                "Run target-addressed ArtMesh topology operation",
                "description",
                "Runs fit_contour, auto_connect triangulation, or reset on a specific artMeshId without requiring UI selection.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> smoothingSchema() {
        return object(Map.of(
                "enabled",
                Map.of("type", "boolean"),
                "divisions",
                Map.of("type", "integer", "minimum", 1, "maximum", ArtMeshSmoothingSettings.MAX_DIVISIONS),
                "useEdgeRefine",
                Map.of("type", "boolean")));
    }

    private static Map<String, Object> autoMeshOptionsSchema() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("outerDensity", Map.of("type", "integer", "minimum", 1));
        props.put("innerDensity", Map.of("type", "integer", "minimum", 0));
        props.put("margin", Map.of("type", "integer", "minimum", 0));
        props.put("innerMargin", Map.of("type", "integer", "minimum", 0));
        props.put("minMargin", Map.of("type", "integer", "minimum", 0));
        props.put("densityScale", Map.of("type", "number", "exclusiveMinimum", 0));
        props.put("minBoundsPt", Map.of("type", "integer", "minimum", 0));
        props.put("thresholdAlpha", Map.of("type", "integer", "minimum", 0, "maximum", 255));
        return object(props);
    }

    private static Map<String, Object> presetEntrySchema() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("name", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("builtIn", Map.of("type", "boolean"));
        props.put("options", autoMeshOptionsSchema());
        return object(props);
    }

    static Map<String, Object> getExtensionsDefinition() {
        final var input = Map.of(
                "type",
                "object",
                "properties",
                Map.of("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH)),
                "required",
                List.of("artMeshId"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("smoothing", smoothingSchema());
        okFields.put("meshLocked", Map.of("type", "boolean"));
        okFields.put("objectLocked", Map.of("type", "boolean"));
        okFields.put("storedAutoMeshOptions", autoMeshOptionsSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                GET_EXTENSIONS,
                "title",
                "Read ArtMesh extensions (smoothing, mesh lock, stored auto-mesh options)",
                "description",
                "Reads smooth subdivision settings, mesh-topology lock state (independent of object lock), and persisted MeshGenerateSetting options for an ArtMesh.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    static Map<String, Object> setSmoothingDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("enabled", Map.of("type", "boolean"));
        props.put(
                "divisions",
                Map.of("type", "integer", "minimum", 1, "maximum", ArtMeshSmoothingSettings.MAX_DIVISIONS));
        props.put("useEdgeRefine", Map.of("type", "boolean"));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "enabled"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("smoothing", smoothingSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                SET_SMOOTHING,
                "title",
                "Update ArtMesh smoothing settings",
                "description",
                "Updates CSubdivisionExtension smoothing settings (enabled, divisions, useEdgeRefine) on an ArtMesh in one Undo step.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> setMeshLockDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("meshLocked", Map.of("type", "boolean"));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "meshLocked"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("meshLocked", Map.of("type", "boolean"));
        okFields.put("objectLocked", Map.of("type", "boolean"));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                SET_MESH_LOCK,
                "title",
                "Update ArtMesh mesh-topology lock",
                "description",
                "Updates CEditableMeshExtension mesh-topology lock state independently from object-level lock in one Undo step.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> setStoredAutoMeshOptionsDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("preset", Map.of("enum", SUPPORTED_PRESETS));
        props.put("outerDensity", Map.of("type", "integer", "minimum", 1, "maximum", 10000));
        props.put("innerDensity", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("margin", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("innerMargin", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("minMargin", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("densityScale", Map.of("type", "number", "minimum", 0.0001, "maximum", 1000.0));
        props.put("minBoundsPt", Map.of("type", "integer", "minimum", 0, "maximum", 10000));
        props.put("thresholdAlpha", Map.of("type", "integer", "minimum", 0, "maximum", 255));
        final var input = Map.of(
                "type", "object", "properties", props, "required", List.of("artMeshId"), "additionalProperties", false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("options", autoMeshOptionsSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                SET_STORED_AUTO_MESH_OPTIONS,
                "title",
                "Update persisted ArtMesh auto-mesh options",
                "description",
                "Persists MeshGenerateSetting options on an ArtMesh without invoking updateMesh in one Undo step.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> listAutoMeshPresetsDefinition() {
        final var input = Map.of("type", "object", "properties", Map.of(), "additionalProperties", false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("defaultPresets", Map.of("type", "array", "items", presetEntrySchema()));
        okFields.put("userPresets", Map.of("type", "array", "items", presetEntrySchema()));
        okFields.put("presets", Map.of("type", "array", "items", presetEntrySchema()));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                LIST_AUTO_MESH_PRESETS,
                "title",
                "List native Cubism Auto-Mesh presets",
                "description",
                "Enumerates built-in default and user-saved Cubism MeshGeneratePreset entries.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    static Map<String, Object> applyAutoMeshPresetDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("presetName", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "presetName"),
                "additionalProperties",
                false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("presetName", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        okFields.put("options", autoMeshOptionsSchema());
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                APPLY_AUTO_MESH_PRESET,
                "title",
                "Apply native Auto-Mesh preset to ArtMesh",
                "description",
                "Applies a named native MeshGeneratePreset's options to an ArtMesh's persisted MeshGenerateSetting in one Undo step without invoking updateMesh.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }
}
