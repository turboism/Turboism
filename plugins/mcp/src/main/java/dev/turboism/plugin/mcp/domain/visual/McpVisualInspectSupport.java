package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.domain.visual.McpVisualInspectDomain.*;

import dev.turboism.plugin.mcp.geometry.McpBoundsUtils;
import dev.turboism.plugin.mcp.geometry.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.McpPixelDiagnostics;
import dev.turboism.plugin.mcp.geometry.McpRasterInspectTypes;
import dev.turboism.plugin.mcp.geometry.McpRasterPickTypes;
import dev.turboism.plugin.mcp.geometry.McpWeightOverlayRenderer;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.json.Json;
import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

final class McpVisualInspectSupport {
    private McpVisualInspectSupport() {}

    static List<McpRasterInspectTypes.DeformerOverlayNode> snapshotDeformerOverlayNodes(
            final CubismModel model, final Set<String> targetDeformerScope) {
        final List<Deformer> all = safeCall(() -> model.deformers().all(), List.<Deformer>of());
        final Map<String, String> parentById = new HashMap<>();
        for (Deformer deformer : all) {
            final String id = deformer.id().value();
            safeCall(deformer::parentDeformerId, Optional.<DeformerId>empty())
                    .ifPresent(parent -> parentById.put(id, parent.value()));
        }
        final List<McpRasterInspectTypes.DeformerOverlayNode> nodes = new ArrayList<>(all.size());
        for (Deformer deformer : all) {
            final String id = deformer.id().value();
            final String name = safeCall(deformer::name, id);
            final String parentId = parentById.get(id);
            final String chainRootId = findChainRoot(id, parentById);
            final boolean isTarget = targetDeformerScope.contains(id);
            if (deformer instanceof WarpDeformer warp) {
                int rows = 0;
                int cols = 0;
                float[] pts = null;
                try {
                    final WarpEvaluationSnapshot eval = warp.evaluationSnapshot();
                    rows = eval.rows();
                    cols = eval.columns();
                    pts = pointsToFloatArray(eval.canvasControlPoints());
                } catch (RuntimeException ignored) {
                    try {
                        final WarpGrid grid = warp.grid();
                        rows = grid.rows();
                        cols = grid.columns();
                        pts = pointsToFloatArray(grid.controlPoints());
                    } catch (RuntimeException unavailable) {
                        // Preserve node without grid geometry if unavailable.
                    }
                }
                nodes.add(new McpRasterInspectTypes.DeformerOverlayNode(
                        id,
                        name,
                        "warp_deformer",
                        parentId,
                        chainRootId,
                        rows,
                        cols,
                        pts,
                        null,
                        null,
                        null,
                        null,
                        isTarget));
            } else if (deformer instanceof RotationDeformer rotation) {
                Double originX = null;
                Double originY = null;
                Double angle = null;
                Double scale = null;
                try {
                    final RotationEvaluationSnapshot eval = rotation.evaluationSnapshot();
                    final RotationDeformerForm form = eval.calculatedForm();
                    originX = (double) form.originX();
                    originY = (double) form.originY();
                    angle = (double) form.angle();
                    scale = (double) form.scale();
                } catch (RuntimeException ignored) {
                    try {
                        final RotationDeformerForm form = rotation.form();
                        originX = (double) form.originX();
                        originY = (double) form.originY();
                        angle = (double) form.angle();
                        scale = (double) form.scale();
                    } catch (RuntimeException unavailable) {
                        // Preserve node without pivot geometry if unavailable.
                    }
                }
                nodes.add(new McpRasterInspectTypes.DeformerOverlayNode(
                        id,
                        name,
                        "rotation_deformer",
                        parentId,
                        chainRootId,
                        0,
                        0,
                        null,
                        originX,
                        originY,
                        angle,
                        scale,
                        isTarget));
            }
        }
        return List.copyOf(nodes);
    }

    static String findChainRoot(final String id, final Map<String, String> parentById) {
        final Set<String> visited = new LinkedHashSet<>();
        String current = id;
        while (current != null && visited.add(current)) {
            final String parent = parentById.get(current);
            if (parent == null || visited.contains(parent)) {
                return current;
            }
            current = parent;
        }
        return id;
    }

    static float[] pointsToFloatArray(final List<Point2> points) {
        final float[] out = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            final Point2 p = points.get(i);
            out[i * 2] = p.x();
            out[i * 2 + 1] = p.y();
        }
        return out;
    }

    static McpMeshRasterizer.ModelRoi parseRoi(final Object raw) {
        final Map<String, Object> map =
                McpDomainSupport.requireObject(raw, "roi", Set.of("minX", "minY", "maxX", "maxY"));
        if (!map.keySet().equals(Set.of("minX", "minY", "maxX", "maxY"))) {
            throw new IllegalArgumentException("roi requires minX, minY, maxX, and maxY");
        }
        final double minX = McpDomainSupport.number(map.get("minX"));
        final double minY = McpDomainSupport.number(map.get("minY"));
        final double maxX = McpDomainSupport.number(map.get("maxX"));
        final double maxY = McpDomainSupport.number(map.get("maxY"));
        if (maxX <= minX || maxY <= minY) {
            throw new IllegalArgumentException("roi must satisfy maxX > minX and maxY > minY");
        }
        return new McpMeshRasterizer.ModelRoi(minX, minY, maxX, maxY);
    }

    static McpRasterInspectTypes.InspectOverlays parseOverlays(final Object raw) {
        if (raw == null) {
            return new McpRasterInspectTypes.InspectOverlays(
                    false, false, false, false, false, false, DEFAULT_BACKGROUND_DIM_OPACITY, false);
        }
        final Map<String, Object> map = McpDomainSupport.requireObject(
                raw,
                "overlays",
                Set.of(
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
        final boolean wireframe = McpToolArgParsers.optionalBoolean(map, "wireframe", false);
        final boolean strain = McpToolArgParsers.optionalBoolean(map, "strain", false);
        final boolean deformers = McpToolArgParsers.optionalBoolean(map, "deformers", false);
        final boolean bounds = McpToolArgParsers.optionalBoolean(map, "bounds", false);
        final boolean isolate = McpToolArgParsers.optionalBoolean(map, "isolate", false);
        final boolean dimBackground = McpToolArgParsers.optionalBoolean(map, "dimBackground", false);
        final double backgroundDimOpacity;
        if (map.containsKey("backgroundDimOpacity") && map.get("backgroundDimOpacity") != null) {
            backgroundDimOpacity = McpDomainSupport.number(map.get("backgroundDimOpacity"));
            if (backgroundDimOpacity < 0.0 || backgroundDimOpacity > 1.0) {
                throw new IllegalArgumentException("backgroundDimOpacity must be between 0 and 1");
            }
        } else {
            backgroundDimOpacity = DEFAULT_BACKGROUND_DIM_OPACITY;
        }
        final boolean targetOnly = McpToolArgParsers.optionalBoolean(map, "targetOnly", false);
        final boolean weightHeatmap = McpToolArgParsers.optionalBoolean(map, "weightHeatmap", false);
        final boolean weightPies = McpToolArgParsers.optionalBoolean(map, "weightPies", false);
        final McpWeightOverlayRenderer.WeightOverlayConfig weights = parseWeightOverlayConfig(map.get("weights"));
        return new McpRasterInspectTypes.InspectOverlays(
                wireframe,
                strain,
                deformers,
                bounds,
                isolate,
                dimBackground,
                backgroundDimOpacity,
                targetOnly,
                weightHeatmap,
                weightPies,
                weights);
    }

    static McpWeightOverlayRenderer.WeightOverlayConfig parseWeightOverlayConfig(final Object raw) {
        if (raw == null) {
            return null;
        }
        final Map<String, Object> map = McpDomainSupport.requireObject(
                raw,
                "overlays.weights",
                Set.of(
                        "mode",
                        "glueIds",
                        "deformerIds",
                        "opacity",
                        "pieRadiusPx",
                        "minWeight",
                        "pieStride",
                        "maxPieVertices",
                        "applyIntensity"));
        final String mode;
        if (map.containsKey("mode") && map.get("mode") != null) {
            mode = McpDomainSupport.text(map.get("mode"), 32);
            if (!McpWeightOverlayRenderer.MODE_SINGLE_GRADIENT.equals(mode)
                    && !McpWeightOverlayRenderer.MODE_MULTI_PALETTE.equals(mode)) {
                throw new IllegalArgumentException(
                        "overlays.weights.mode must be 'single_gradient' or 'multi_palette'");
            }
        } else {
            mode = null;
        }
        final List<String> glueIds = optionalIdList(map, "glueIds", McpWeightOverlayRenderer.MAX_FILTER_GLUES);
        final List<String> deformerIds =
                optionalIdList(map, "deformerIds", McpVisualInspectSchemas.MAX_TARGET_DEFORMERS);
        final double opacity;
        if (map.containsKey("opacity") && map.get("opacity") != null) {
            opacity = McpDomainSupport.number(map.get("opacity"));
            if (opacity < 0.0 || opacity > 1.0) {
                throw new IllegalArgumentException("overlays.weights.opacity must be between 0 and 1");
            }
        } else {
            opacity = McpWeightOverlayRenderer.DEFAULT_OPACITY;
        }
        final double pieRadiusPx;
        if (map.containsKey("pieRadiusPx") && map.get("pieRadiusPx") != null) {
            pieRadiusPx = McpDomainSupport.number(map.get("pieRadiusPx"));
            if (pieRadiusPx < McpWeightOverlayRenderer.MIN_PIE_RADIUS_PX
                    || pieRadiusPx > McpWeightOverlayRenderer.MAX_PIE_RADIUS_PX) {
                throw new IllegalArgumentException("overlays.weights.pieRadiusPx must be between "
                        + McpWeightOverlayRenderer.MIN_PIE_RADIUS_PX
                        + " and "
                        + McpWeightOverlayRenderer.MAX_PIE_RADIUS_PX);
            }
        } else {
            pieRadiusPx = McpWeightOverlayRenderer.DEFAULT_PIE_RADIUS_PX;
        }
        final double minWeight;
        if (map.containsKey("minWeight") && map.get("minWeight") != null) {
            minWeight = McpDomainSupport.number(map.get("minWeight"));
            if (minWeight < 0.0 || minWeight > 1.0) {
                throw new IllegalArgumentException("overlays.weights.minWeight must be between 0 and 1");
            }
        } else {
            minWeight = McpWeightOverlayRenderer.DEFAULT_MIN_WEIGHT;
        }
        final int pieStride = McpToolArgParsers.optionalInt(
                map,
                "pieStride",
                McpWeightOverlayRenderer.DEFAULT_PIE_STRIDE,
                1,
                McpWeightOverlayRenderer.MAX_PIE_STRIDE);
        final int maxPieVertices = McpToolArgParsers.optionalInt(
                map,
                "maxPieVertices",
                McpWeightOverlayRenderer.DEFAULT_MAX_PIE_VERTICES,
                1,
                McpWeightOverlayRenderer.MAX_PIE_VERTICES_LIMIT);
        final boolean applyIntensity = McpToolArgParsers.optionalBoolean(map, "applyIntensity", true);
        return new McpWeightOverlayRenderer.WeightOverlayConfig(
                mode, glueIds, deformerIds, opacity, pieRadiusPx, minWeight, pieStride, maxPieVertices, applyIntensity);
    }

    static McpWeightOverlayRenderer.WeightSnapshot snapshotWeights(
            final CubismModel model, final List<Drawable> allDrawables) {
        final Glues glues;
        final Optional<String> maybeVersion;
        try {
            glues = model.glues();
            if (glues == null) {
                throw new UnavailableWeights("Glue weight reading is unavailable on this Cubism host");
            }
            maybeVersion = glues.providerVersion();
        } catch (UnsupportedOperationException failure) {
            throw new UnavailableWeights("Glue weight reading is unavailable on this Cubism host");
        }
        final String providerVersion = (maybeVersion == null ? Optional.<String>empty() : maybeVersion)
                .filter(GLUE_WEIGHT_SUPPORTED_VERSIONS::contains)
                .orElseThrow(() -> new UnavailableWeights(
                        "No exact-version Editor Glue weight provider is bound for this Cubism host"));

        final List<Deformer> allDeformers = safeCall(() -> model.deformers().all(), List.<Deformer>of());
        final Map<String, Deformer> deformerById = new HashMap<>(allDeformers.size());
        final Map<String, String> deformerParentById = new HashMap<>(allDeformers.size());
        for (Deformer deformer : allDeformers) {
            final String id = deformer.id().value();
            deformerById.put(id, deformer);
            final String parentId = safeCall(deformer::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
            if (parentId != null) {
                deformerParentById.put(id, parentId);
            }
        }
        final Map<String, RotationDeformer> nearestRotationByDrawableId = new HashMap<>(allDrawables.size());
        for (Drawable drawable : allDrawables) {
            final String parentDefId = safeCall(drawable::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
            final RotationDeformer nearest = findNearestRotationDeformer(parentDefId, deformerById, deformerParentById);
            if (nearest != null) {
                nearestRotationByDrawableId.put(drawable.id().value(), nearest);
            }
        }

        final List<Glue> allGlues;
        try {
            allGlues = glues.all();
        } catch (UnsupportedOperationException failure) {
            throw new UnavailableWeights("Glue collection reading is unavailable on this Cubism host");
        }
        if (allGlues == null || allGlues.isEmpty()) {
            return new McpWeightOverlayRenderer.WeightSnapshot(providerVersion, List.of());
        }

        final List<McpWeightOverlayRenderer.GlueWeightRecord> records = new ArrayList<>(allGlues.size());
        for (Glue glue : allGlues) {
            final String glueId = glue.id().value();
            final String glueName = safeCall(glue::name, glueId);
            final float intensity = Math.max(0.0F, Math.min(1.0F, safeCall(glue::intensity, 1.0F)));
            final String drawableAId;
            final String drawableBId;
            final List<GlueVertexBinding> bindings;
            try {
                drawableAId = glue.drawableAId().value();
                drawableBId = glue.drawableBId().value();
                bindings = glue.vertexBindings();
            } catch (UnsupportedOperationException failure) {
                throw new UnavailableWeights("Glue vertex binding reading is unavailable on this Cubism host");
            }
            final RotationDeformer rotA = nearestRotationByDrawableId.get(drawableAId);
            final RotationDeformer rotB = nearestRotationByDrawableId.get(drawableBId);
            records.add(new McpWeightOverlayRenderer.GlueWeightRecord(
                    glueId,
                    glueName,
                    intensity,
                    drawableAId,
                    drawableBId,
                    rotA != null ? rotA.id().value() : null,
                    rotA != null ? safeCall(rotA::name, rotA.id().value()) : null,
                    rotB != null ? rotB.id().value() : null,
                    rotB != null ? safeCall(rotB::name, rotB.id().value()) : null,
                    bindings == null ? List.of() : List.copyOf(bindings)));
        }
        return new McpWeightOverlayRenderer.WeightSnapshot(providerVersion, List.copyOf(records));
    }

    static RotationDeformer findNearestRotationDeformer(
            final String startDeformerId,
            final Map<String, Deformer> deformerById,
            final Map<String, String> deformerParentById) {
        final Set<String> visited = new LinkedHashSet<>();
        String current = startDeformerId;
        while (current != null && visited.add(current)) {
            final Deformer d = deformerById.get(current);
            if (d instanceof RotationDeformer rot) {
                return rot;
            }
            current = deformerParentById.get(current);
        }
        return null;
    }

    static McpPixelDiagnostics.Request parsePixelDiagnostics(final Object raw) {
        if (raw == null) {
            return null;
        }
        final Map<String, Object> map = McpDomainSupport.requireObject(
                raw, "pixelDiagnostics", Set.of("region", "threshold", "withoutArtMeshId"));
        if (!map.containsKey("region") || map.get("region") == null) {
            throw new IllegalArgumentException("pixelDiagnostics requires region [left, top, right, bottom]");
        }
        final Object rawRegion = map.get("region");
        if (!(rawRegion instanceof List<?> list) || list.size() != 4) {
            throw new IllegalArgumentException("pixelDiagnostics.region must be an array of 4 integers");
        }
        final int left = McpDomainSupport.integer(list.get(0));
        final int top = McpDomainSupport.integer(list.get(1));
        final int right = McpDomainSupport.integer(list.get(2));
        final int bottom = McpDomainSupport.integer(list.get(3));
        if (left < 0 || top < 0 || left >= right || top >= bottom) {
            throw new IllegalArgumentException(
                    "pixelDiagnostics.region must satisfy 0 <= left < right and 0 <= top < bottom");
        }
        final int threshold = McpToolArgParsers.optionalInt(
                map, "threshold", McpPixelDiagnostics.DEFAULT_THRESHOLD, 0, McpPixelDiagnostics.MAX_THRESHOLD);
        final String withoutArtMeshId = map.containsKey("withoutArtMeshId") && map.get("withoutArtMeshId") != null
                ? McpDomainSupport.text(map.get("withoutArtMeshId"), MAX_ID_LENGTH)
                : null;
        return new McpPixelDiagnostics.Request(left, top, right, bottom, threshold, withoutArtMeshId);
    }

    static List<String> optionalIdList(final Map<String, Object> arguments, final String key, final int maxItems) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return List.of();
        }
        final Object raw = arguments.get(key);
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(key + " must be an array of IDs");
        }
        if (list.size() > maxItems) {
            throw new McpDomainSupport.Budget(key + " exceeds maximum count of " + maxItems);
        }
        final Set<String> deduped = new LinkedHashSet<>();
        for (Object item : list) {
            deduped.add(McpDomainSupport.text(item, MAX_ID_LENGTH));
        }
        return List.copyOf(deduped);
    }

    static List<McpRasterPickTypes.PickQueryPoint> parsePickPoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("points must be a non-empty array of {x, y} objects");
        }
        if (list.size() > McpVisualInspectSchemas.MAX_PICK_POINTS) {
            throw new McpDomainSupport.Budget(
                    "points exceeds maximum count of " + McpVisualInspectSchemas.MAX_PICK_POINTS);
        }
        final List<McpRasterPickTypes.PickQueryPoint> points = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = McpDomainSupport.requireObject(item, "point", Set.of("x", "y"));
            if (!map.keySet().equals(Set.of("x", "y"))) {
                throw new IllegalArgumentException("each point requires x and y");
            }
            points.add(new McpRasterPickTypes.PickQueryPoint(
                    McpDomainSupport.number(map.get("x")), McpDomainSupport.number(map.get("y"))));
        }
        return List.copyOf(points);
    }

    static List<McpRasterPickTypes.PickQueryRect> parsePickRects(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("rects must be a non-empty array of {minX, minY, maxX, maxY} objects");
        }
        if (list.size() > McpVisualInspectSchemas.MAX_PICK_RECTS) {
            throw new McpDomainSupport.Budget(
                    "rects exceeds maximum count of " + McpVisualInspectSchemas.MAX_PICK_RECTS);
        }
        final List<McpRasterPickTypes.PickQueryRect> rects = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map =
                    McpDomainSupport.requireObject(item, "rect", Set.of("minX", "minY", "maxX", "maxY"));
            if (!map.keySet().equals(Set.of("minX", "minY", "maxX", "maxY"))) {
                throw new IllegalArgumentException("each rect requires minX, minY, maxX, and maxY");
            }
            final double minX = McpDomainSupport.number(map.get("minX"));
            final double minY = McpDomainSupport.number(map.get("minY"));
            final double maxX = McpDomainSupport.number(map.get("maxX"));
            final double maxY = McpDomainSupport.number(map.get("maxY"));
            if (maxX <= minX || maxY <= minY) {
                throw new IllegalArgumentException("each rect must satisfy maxX > minX and maxY > minY");
            }
            rects.add(new McpRasterPickTypes.PickQueryRect(minX, minY, maxX, maxY));
        }
        return List.copyOf(rects);
    }

    static Map<String, Float> parsePoseParameters(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("parameters must be an object mapping parameter IDs to finite numbers");
        }
        if (map.size() > McpVisualInspectSchemas.MAX_POSE_PARAMETERS) {
            throw new McpDomainSupport.Budget(
                    "parameters exceeds maximum count of " + McpVisualInspectSchemas.MAX_POSE_PARAMETERS);
        }
        final Map<String, Float> parsed = new java.util.LinkedHashMap<>(map.size());
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            final String id = McpDomainSupport.text(entry.getKey(), MAX_ID_LENGTH);
            final double value = McpDomainSupport.number(entry.getValue());
            final float floatVal = (float) value;
            if (!Float.isFinite(floatVal)) {
                throw new IllegalArgumentException("parameter '" + id + "' must be a finite number");
            }
            parsed.put(id, floatVal);
        }
        return Map.copyOf(parsed);
    }

    static McpMeshRasterizer.ViewTransform parseTransform(final Object raw) {
        final Map<String, Object> map = McpDomainSupport.requireObject(
                raw,
                "modelToPixelTransform",
                Set.of(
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
        for (String required : List.of("scale", "offsetX", "offsetY", "minModelX", "minModelY")) {
            if (!map.containsKey(required) || map.get(required) == null) {
                throw new IllegalArgumentException("modelToPixelTransform requires " + required);
            }
        }
        final double scale = McpDomainSupport.number(map.get("scale"));
        if (scale <= 0.0) {
            throw new IllegalArgumentException("modelToPixelTransform.scale must be positive");
        }
        final double offsetX = McpDomainSupport.number(map.get("offsetX"));
        final double offsetY = McpDomainSupport.number(map.get("offsetY"));
        final double minModelX = McpDomainSupport.number(map.get("minModelX"));
        final double minModelY = McpDomainSupport.number(map.get("minModelY"));
        final double maxModelX = map.containsKey("maxModelX") && map.get("maxModelX") != null
                ? McpDomainSupport.number(map.get("maxModelX"))
                : minModelX;
        final double maxModelY = map.containsKey("maxModelY") && map.get("maxModelY") != null
                ? McpDomainSupport.number(map.get("maxModelY"))
                : minModelY;
        final int imageWidth = McpToolArgParsers.optionalInt(map, "imageWidth", 0, 0, McpMeshRasterizer.MAX_DIMENSION);
        final int imageHeight =
                McpToolArgParsers.optionalInt(map, "imageHeight", 0, 0, McpMeshRasterizer.MAX_DIMENSION);
        final McpMeshRasterizer.ModelRoi visibleRoi = map.containsKey("visibleRoi") && map.get("visibleRoi") != null
                ? parseRoi(map.get("visibleRoi"))
                : new McpMeshRasterizer.ModelRoi(minModelX, minModelY, maxModelX, maxModelY);
        return new McpMeshRasterizer.ViewTransform(
                scale,
                offsetX,
                offsetY,
                minModelX,
                maxModelX,
                minModelY,
                maxModelY,
                visibleRoi,
                imageWidth,
                imageHeight);
    }

    static int[] safeIntSequence(final java.util.function.Supplier<IntSequence> reader) {
        try {
            return toIntArray(reader.get());
        } catch (RuntimeException ignored) {
            return new int[0];
        }
    }

    static Set<String> collectDeformerSubtree(
            final CubismModel model, final String rootId, final boolean includeChildren) {
        final Set<String> visited = new LinkedHashSet<>();
        visited.add(rootId);
        if (!includeChildren) {
            return visited;
        }
        final Map<String, List<String>> childrenByParent = new HashMap<>();
        for (Deformer deformer : model.deformers().all()) {
            final Optional<DeformerId> parent = safeCall(deformer::parentDeformerId, Optional.empty());
            if (parent.isPresent()) {
                childrenByParent
                        .computeIfAbsent(parent.get().value(), ignored -> new ArrayList<>())
                        .add(deformer.id().value());
            }
        }
        final Deque<String> queue = new ArrayDeque<>();
        queue.add(rootId);
        while (!queue.isEmpty()) {
            final String current = queue.removeFirst();
            for (String child : childrenByParent.getOrDefault(current, List.of())) {
                if (visited.add(child)) {
                    queue.addLast(child);
                }
            }
        }
        return visited;
    }

    static boolean matchesAtlas(
            final CubismModel model, final Drawable drawable, final String atlasId, final int atlasIndex) {
        final Optional<ArtMeshTextureInput> input = safeTextureInput(model, drawable.id());
        if (input.isPresent()) {
            return input.get().kind() == ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION
                    && input.get()
                            .textureAtlasId()
                            .map(v -> atlasId.equals(v.value()))
                            .orElse(false);
        }
        return safeCall(drawable::textureIndex, -1) == atlasIndex;
    }

    static Optional<ArtMeshTextureInput> safeTextureInput(final CubismModel model, final ArtMeshId id) {
        try {
            return model.textures().textureInput(id);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    static McpMeshRasterizer.RenderMesh toRenderMesh(
            final Drawable drawable,
            final int stableOrder,
            final TexturePixels pixels,
            final float[] uvs,
            final int[] indices) {
        final float[] positions = toFloatArray(drawable.vertexPositions());
        final String parentId = safeCall(drawable::parentDeformerId, Optional.<DeformerId>empty())
                .map(DeformerId::value)
                .orElse(null);
        final int drawOrder = safeCall(drawable::drawOrder, 0);
        final float opacity = Math.max(0.0F, Math.min(1.0F, safeCall(drawable::getOpacity, 1.0F)));
        final boolean visible = safeCall(drawable::visibleInHierarchy, safeCall(drawable::visible, true));
        final BlendMode blendMode = safeCall(drawable::blendMode, BlendMode.NORMAL);
        final Color multiply = safeCall(drawable::multiplyColor, null);
        final Color screen = safeCall(drawable::screenColor, null);
        return new McpMeshRasterizer.RenderMesh(
                drawable.id().value(),
                safeCall(drawable::name, drawable.id().value()),
                parentId,
                drawOrder,
                stableOrder,
                opacity,
                visible,
                positions,
                uvs,
                indices,
                pixels,
                blendMode,
                multiply,
                screen);
    }

    static void verifyExpectedStateValue(final Object expectedState, final Map<String, Object> actual) {
        if (expectedState != null) {
            McpRenderDomain.requireExpected(expectedState, actual);
        }
    }

    static float[] toFloatArray(final FloatSequence seq) {
        final float[] out = new float[seq.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = seq.get(i);
        }
        return out;
    }

    static float[] safeFloatSequence(final java.util.function.Supplier<FloatSequence> reader) {
        try {
            return toFloatArray(reader.get());
        } catch (RuntimeException ignored) {
            return new float[0];
        }
    }

    static int[] toIntArray(final IntSequence seq) {
        final int[] out = new int[seq.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = seq.get(i);
        }
        return out;
    }

    static int optionalBoundedIntValue(
            final Object raw, final String key, final int fallback, final int min, final int max) {
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final int value;
        try {
            value = new BigDecimal(number.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(key + " must be a finite integer", failure);
        }
        if (value < min || value > max) {
            throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
        }
        return value;
    }

    static <T> T safeCall(final java.util.function.Supplier<T> supplier, final T fallback) {
        try {
            final T value = supplier.get();
            return value == null ? fallback : value;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    static Map<String, Object> failure(final RuntimeException failure) {
        final String code = failure instanceof UnavailablePixels
                ? "TEXTURE_PIXELS_UNAVAILABLE"
                : failure instanceof UnavailableWeights
                        ? "UNAVAILABLE"
                        : failure instanceof McpPixelDiagnostics.MissingMesh
                                ? "MISSING_MESH"
                                : failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException
                                        ? "UNAVAILABLE"
                                        : McpDomainSupport.errorCode(failure, "RENDER_FAILED");
        final String message = failure instanceof IllegalArgumentException
                        || failure instanceof NoSuchElementException
                        || failure instanceof UnavailablePixels
                        || failure instanceof UnavailableWeights
                        || failure instanceof McpDomainSupport.Stale
                        || failure instanceof McpDomainSupport.Budget
                ? Objects.requireNonNullElse(failure.getMessage(), code)
                : "Visual inspection failed";
        return error(code, message);
    }

    static Map<String, Object> error(final String code, final String message) {
        return envelope(Map.of("ok", false, "error", Map.of("code", code, "message", message)), null);
    }

    static Map<String, Object> envelope(final Map<String, Object> output, final String png) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        final List<Map<String, Object>> content = new ArrayList<>();
        content.add(Map.of("type", "text", "text", Json.stringify(safe)));
        if (png != null) {
            content.add(Map.of("type", "image", "mimeType", MIME_PNG, "data", png));
        }
        return Map.of(
                "content",
                List.copyOf(content),
                "structuredContent",
                safe,
                "isError",
                !Boolean.TRUE.equals(output.get("ok")));
    }

    record EffectivePartState(
            boolean visibleInHierarchy,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertClippingMask) {}

    static Map<String, ModelObjectReference> resolveAliasMap(final CubismModel model) {
        final List<Alias> aliases = safeCall(() -> model.aliases().all(), List.<Alias>of());
        if (aliases.isEmpty()) {
            return Map.of();
        }
        final Map<String, ModelObjectReference> rawById = new HashMap<>();
        for (Alias alias : aliases) {
            final Optional<ModelObjectReference> ref = safeCall(alias::referenceObject, Optional.empty());
            if (ref.isPresent()) {
                rawById.put(alias.id().value(), ref.get());
            }
        }
        final Map<String, ModelObjectReference> resolved = new HashMap<>();
        for (String aliasId : rawById.keySet()) {
            final Set<String> visited = new LinkedHashSet<>();
            visited.add(aliasId);
            ModelObjectReference current = rawById.get(aliasId);
            while (current != null && current.kind() == ModelObjectKind.ALIAS) {
                if (!visited.add(current.id())) {
                    current = null;
                    break;
                }
                current = rawById.get(current.id());
            }
            if (current != null) {
                resolved.put(aliasId, current);
            }
        }
        return resolved;
    }

    static String resolveAliasId(
            final Map<String, ModelObjectReference> aliasMap, final String id, final ModelObjectKind expectedKind) {
        final ModelObjectReference ref = aliasMap.get(id);
        if (ref != null && ref.kind() == expectedKind) {
            return ref.id();
        }
        return id;
    }

    static String resolveAliasDeformerId(final Map<String, ModelObjectReference> aliasMap, final String id) {
        final ModelObjectReference ref = aliasMap.get(id);
        if (ref != null
                && (ref.kind() == ModelObjectKind.WARP_DEFORMER || ref.kind() == ModelObjectKind.ROTATION_DEFORMER)) {
            return ref.id();
        }
        return id;
    }

    static Set<String> resolvePickTargetArtMeshes(
            final CubismModel model,
            final Map<String, ModelObjectReference> aliasMap,
            final List<String> targetIds,
            final List<Drawable> allDrawables) {
        if (targetIds == null || targetIds.isEmpty()) {
            return null;
        }
        final Set<String> drawableIds = new LinkedHashSet<>();
        for (Drawable d : allDrawables) {
            drawableIds.add(d.id().value());
        }
        final Set<String> deformerIds = new LinkedHashSet<>();
        for (Deformer def : safeCall(() -> model.deformers().all(), List.<Deformer>of())) {
            deformerIds.add(def.id().value());
        }
        final Set<String> partIds = new LinkedHashSet<>();
        for (Part part : safeCall(() -> model.parts().all(), List.<Part>of())) {
            partIds.add(part.id().value());
        }
        final Set<String> targetArtMeshes = new LinkedHashSet<>();
        final Set<String> targetDeformers = new LinkedHashSet<>();
        final List<String> targetParts = new ArrayList<>();
        for (String rawId : targetIds) {
            final ModelObjectReference aliasRef = aliasMap.get(rawId);
            final String resolvedId = aliasRef != null ? aliasRef.id() : rawId;
            if (aliasRef != null) {
                switch (aliasRef.kind()) {
                    case ART_MESH -> targetArtMeshes.add(resolvedId);
                    case WARP_DEFORMER, ROTATION_DEFORMER ->
                        targetDeformers.addAll(collectDeformerSubtree(model, resolvedId, true));
                    case PART -> targetParts.add(resolvedId);
                    default -> {
                        // Non-mesh alias target ignored.
                    }
                }
            } else if (drawableIds.contains(resolvedId)) {
                targetArtMeshes.add(resolvedId);
            } else if (deformerIds.contains(resolvedId)) {
                targetDeformers.addAll(collectDeformerSubtree(model, resolvedId, true));
            } else if (partIds.contains(resolvedId)) {
                targetParts.add(resolvedId);
            } else {
                throw new NoSuchElementException("Target ID not found: " + rawId);
            }
        }
        final Set<String> expandedParts =
                targetParts.isEmpty() ? Set.of() : McpBoundsUtils.expandPartIds(model, targetParts, true);
        if (!targetDeformers.isEmpty() || !expandedParts.isEmpty()) {
            for (Drawable d : allDrawables) {
                final String parentDef = safeCall(d::parentDeformerId, Optional.<DeformerId>empty())
                        .map(DeformerId::value)
                        .orElse(null);
                final String parentPart = safeCall(d::parentPartId, Optional.<PartId>empty())
                        .map(PartId::value)
                        .orElse(null);
                if ((parentDef != null && targetDeformers.contains(parentDef))
                        || (parentPart != null && expandedParts.contains(parentPart))) {
                    targetArtMeshes.add(d.id().value());
                }
            }
        }
        return Set.copyOf(targetArtMeshes);
    }

    static Map<String, EffectivePartState> computePartHierarchy(final CubismModel model) {
        final List<Part> allParts = safeCall(() -> model.parts().all(), List.<Part>of());
        if (allParts.isEmpty()) {
            return Map.of();
        }
        final Map<String, Part> byId = new HashMap<>();
        for (Part part : allParts) {
            byId.put(part.id().value(), part);
        }
        final Map<String, EffectivePartState> memo = new HashMap<>();
        for (Part part : allParts) {
            resolvePartState(part.id().value(), byId, memo, new LinkedHashSet<>());
        }
        return memo;
    }

    static EffectivePartState resolvePartState(
            final String partId,
            final Map<String, Part> byId,
            final Map<String, EffectivePartState> memo,
            final Set<String> visiting) {
        final EffectivePartState cached = memo.get(partId);
        if (cached != null) {
            return cached;
        }
        final Part part = byId.get(partId);
        if (part == null || !visiting.add(partId)) {
            return new EffectivePartState(true, 1.0F, null, null, List.of(), false);
        }
        final String parentId = safeCall(part::parentId, Optional.<PartId>empty())
                .map(PartId::value)
                .orElse(null);
        final EffectivePartState parentState = parentId != null && byId.containsKey(parentId)
                ? resolvePartState(parentId, byId, memo, visiting)
                : null;
        final boolean ownVisible = safeCall(part::visible, true);
        final float ownOpacity = Math.max(0.0F, Math.min(1.0F, safeCall(part::getOpacity, 1.0F)));
        final Color ownMultiply = safeCall(part::multiplyColor, null);
        final Color ownScreen = safeCall(part::screenColor, null);
        final List<String> ownMasks = extractArtMeshIds(safeCall(part::maskIds, List.<ArtMeshId>of()));
        final boolean ownInvert = safeCall(part::invertClippingMask, false);

        final boolean visible = ownVisible && (parentState == null || parentState.visibleInHierarchy());
        final float opacity = ownOpacity * (parentState == null ? 1.0F : parentState.opacity());
        final Color multiply = combineMultiply(ownMultiply, parentState != null ? parentState.multiplyColor() : null);
        final Color screen = combineScreen(ownScreen, parentState != null ? parentState.screenColor() : null);
        final List<String> masks = mergeMaskIds(ownMasks, parentState);
        final boolean invert =
                ownMasks.isEmpty() ? (parentState != null && parentState.invertClippingMask()) : ownInvert;

        final EffectivePartState state = new EffectivePartState(visible, opacity, multiply, screen, masks, invert);
        memo.put(partId, state);
        visiting.remove(partId);
        return state;
    }

    static Set<String> collectReferencedMaskIds(
            final Map<String, EffectivePartState> partStates,
            final List<Drawable> drawables,
            final List<ArtPath> artPaths) {
        final Set<String> ids = new LinkedHashSet<>();
        for (EffectivePartState state : partStates.values()) {
            ids.addAll(state.maskIds());
        }
        for (Drawable d : drawables) {
            ids.addAll(extractArtMeshIds(safeCall(d::maskIds, List.<ArtMeshId>of())));
        }
        for (ArtPath ap : artPaths) {
            ids.addAll(extractArtMeshIds(safeCall(ap::clippingMaskIds, List.<ArtMeshId>of())));
        }
        return ids;
    }

    static List<String> extractArtMeshIds(final List<ArtMeshId> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        final List<String> out = new ArrayList<>(ids.size());
        for (ArtMeshId id : ids) {
            if (id != null && id.value() != null && !id.value().isBlank()) {
                out.add(id.value());
            }
        }
        return out.isEmpty() ? List.of() : List.copyOf(out);
    }

    static List<String> mergeMaskIds(final List<String> ownMasks, final EffectivePartState partState) {
        final List<String> partMasks = partState == null ? List.of() : partState.maskIds();
        if (ownMasks.isEmpty()) {
            return partMasks;
        }
        if (partMasks.isEmpty()) {
            return ownMasks;
        }
        final Set<String> merged = new LinkedHashSet<>(ownMasks);
        merged.addAll(partMasks);
        return List.copyOf(merged);
    }

    static Color combineMultiply(final Color a, final Color b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return new Color(
                Math.max(0.0F, Math.min(1.0F, a.red() * b.red())),
                Math.max(0.0F, Math.min(1.0F, a.green() * b.green())),
                Math.max(0.0F, Math.min(1.0F, a.blue() * b.blue())),
                Math.max(0.0F, Math.min(1.0F, a.alpha() * b.alpha())));
    }

    static Color combineScreen(final Color a, final Color b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return new Color(
                Math.max(0.0F, Math.min(1.0F, a.red() + b.red() - a.red() * b.red())),
                Math.max(0.0F, Math.min(1.0F, a.green() + b.green() - a.green() * b.green())),
                Math.max(0.0F, Math.min(1.0F, a.blue() + b.blue() - a.blue() * b.blue())),
                Math.max(0.0F, Math.min(1.0F, Math.max(a.alpha(), b.alpha()))));
    }

    static final class UnavailablePixels extends IllegalStateException {
        UnavailablePixels(final String message) {
            super(message);
        }
    }

    static final class UnavailableWeights extends IllegalStateException {
        UnavailableWeights(final String message) {
            super(message);
        }
    }
}
