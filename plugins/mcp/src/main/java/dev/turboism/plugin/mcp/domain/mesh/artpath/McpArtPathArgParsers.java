package dev.turboism.plugin.mcp.domain.mesh.artpath;

import static dev.turboism.plugin.mcp.domain.mesh.artpath.McpArtPathDomain.MAX_CLIPPING_MASKS;
import static dev.turboism.plugin.mcp.domain.mesh.artpath.McpArtPathDomain.MAX_CONTROL_POINTS;
import static dev.turboism.plugin.mcp.domain.mesh.artpath.McpArtPathDomain.MAX_USER_DATA_LENGTH;

import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathBrushSpec;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TriangleSurfacePoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class McpArtPathArgParsers {

    private McpArtPathArgParsers() {}

    static ArtPathBrushSpec parseBrushSpec(
            final Map<String, Object> arguments, final Optional<String> name, final boolean clearTextureInput) {
        final Optional<String> brushId = McpToolArgParsers.optionalBoundedString(arguments, "brushId", 1, 256);
        final Optional<String> curveType = McpToolArgParsers.optionalBoundedString(arguments, "curveType", 1, 64);
        final Optional<Float> widthCoefficient = arguments.containsKey("widthCoefficient")
                        && arguments.get("widthCoefficient") != null
                ? Optional.of(McpToolArgParsers.requiredFloat(arguments, "widthCoefficient", 0.0F, Float.MAX_VALUE))
                : Optional.empty();
        final Optional<ArtPathBrushPreset.TextureUvData> textureUvData =
                arguments.containsKey("textureUvData") && arguments.get("textureUvData") != null
                        ? Optional.of(parseTextureUvData(arguments.get("textureUvData")))
                        : Optional.empty();
        final Optional<ArtPathBrushPreset.FixWidthData> fixWidthData =
                arguments.containsKey("fixWidthData") && arguments.get("fixWidthData") != null
                        ? Optional.of(parseFixWidthData(arguments.get("fixWidthData")))
                        : Optional.empty();
        final Optional<ArtPathBrushPreset.TextureInput> textureInput =
                arguments.containsKey("textureInput") && arguments.get("textureInput") != null
                        ? Optional.of(parseTextureInput(arguments.get("textureInput")))
                        : Optional.empty();
        final Optional<ArtPathBrushPreset.SpriteData> spriteData =
                arguments.containsKey("spriteData") && arguments.get("spriteData") != null
                        ? Optional.of(parseSpriteData(arguments.get("spriteData")))
                        : Optional.empty();
        return new ArtPathBrushSpec(
                name,
                brushId,
                curveType,
                widthCoefficient,
                textureUvData,
                fixWidthData,
                textureInput,
                clearTextureInput,
                spriteData);
    }

    static ArtPathBrushPreset.TextureUvData parseTextureUvData(final Object raw) {
        final Map<String, Object> map = copyObject(raw, "textureUvData");
        only(map, "up", "upInter", "center", "downInter", "down", "inStart", "repeatStart", "repeatEnd", "outEnd");
        return new ArtPathBrushPreset.TextureUvData(
                McpToolArgParsers.requiredFloat(map, "up"),
                McpToolArgParsers.requiredFloat(map, "upInter"),
                McpToolArgParsers.requiredFloat(map, "center"),
                McpToolArgParsers.requiredFloat(map, "downInter"),
                McpToolArgParsers.requiredFloat(map, "down"),
                McpToolArgParsers.requiredFloat(map, "inStart"),
                McpToolArgParsers.requiredFloat(map, "repeatStart"),
                McpToolArgParsers.requiredFloat(map, "repeatEnd"),
                McpToolArgParsers.requiredFloat(map, "outEnd"));
    }

    static ArtPathBrushPreset.FixWidthData parseFixWidthData(final Object raw) {
        final Map<String, Object> map = copyObject(raw, "fixWidthData");
        only(map, "upFixedWidth", "downFixedWidth");
        return new ArtPathBrushPreset.FixWidthData(
                McpToolArgParsers.requiredFloat(map, "upFixedWidth"),
                McpToolArgParsers.requiredFloat(map, "downFixedWidth"));
    }

    static ArtPathBrushPreset.TextureInput parseTextureInput(final Object raw) {
        final Map<String, Object> map = copyObject(raw, "textureInput");
        only(map, "kind", "resourceGuid");
        final String kind = McpToolArgParsers.requiredBoundedString(map, "kind", 1, 64);
        final String resourceGuid = McpToolArgParsers.requiredBoundedString(map, "resourceGuid", 1, 256);
        return new ArtPathBrushPreset.TextureInput(kind, resourceGuid);
    }

    static ArtPathBrushPreset.SpriteData parseSpriteData(final Object raw) {
        final Map<String, Object> map = copyObject(raw, "spriteData");
        only(map, "density", "atlasSizeInfo", "atlasUvInfo", "useTextureMagnification");
        final float density = McpToolArgParsers.requiredFloat(map, "density", 0.0F, Float.MAX_VALUE);
        final float useTextureMagnification =
                McpToolArgParsers.requiredFloat(map, "useTextureMagnification", 0.0F, Float.MAX_VALUE);
        final Object rawAtlasSize = map.get("atlasSizeInfo");
        if (!(rawAtlasSize instanceof List<?> sizeList) || sizeList.size() > 64) {
            throw new IllegalArgumentException("spriteData.atlasSizeInfo must be an integer array (max 64)");
        }
        final List<Integer> atlasSizeInfo = new ArrayList<>(sizeList.size());
        for (int index = 0; index < sizeList.size(); index++) {
            final Object item = sizeList.get(index);
            if (!(item instanceof Number n)
                    || !Double.isFinite(n.doubleValue())
                    || n.doubleValue() != Math.rint(n.doubleValue())) {
                throw new IllegalArgumentException("spriteData.atlasSizeInfo[" + index + "] must be an integer");
            }
            atlasSizeInfo.add(n.intValue());
        }
        final Object rawAtlasUv = map.get("atlasUvInfo");
        if (!(rawAtlasUv instanceof List<?> uvList) || uvList.size() > 64) {
            throw new IllegalArgumentException("spriteData.atlasUvInfo must be a number array (max 64)");
        }
        final List<Float> atlasUvInfo = new ArrayList<>(uvList.size());
        for (int index = 0; index < uvList.size(); index++) {
            final Object item = uvList.get(index);
            if (!(item instanceof Number n) || !Float.isFinite(n.floatValue())) {
                throw new IllegalArgumentException("spriteData.atlasUvInfo[" + index + "] must be a finite number");
            }
            atlasUvInfo.add(n.floatValue());
        }
        return new ArtPathBrushPreset.SpriteData(
                density, List.copyOf(atlasSizeInfo), List.copyOf(atlasUvInfo), useTextureMagnification);
    }

    static Optional<ArtPathLineAlignment> parseOptionalLineAlignment(final Map<String, Object> arguments) {
        if (!arguments.containsKey("lineAlignment") || arguments.get("lineAlignment") == null) {
            return Optional.empty();
        }
        return Optional.of(parseLineAlignment(arguments.get("lineAlignment")));
    }

    static ArtPathLineAlignment parseLineAlignment(final Object raw) {
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("lineAlignment must be a non-blank string");
        }
        try {
            return ArtPathLineAlignment.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Unsupported lineAlignment: " + text, failure);
        }
    }

    static Point2 parsePoint2(final Object raw, final String label) {
        final Map<String, Object> map = copyObject(raw, label);
        only(map, "x", "y");
        return new Point2(McpToolArgParsers.requiredFloat(map, "x"), McpToolArgParsers.requiredFloat(map, "y"));
    }

    static ArtPathLineInfoPickParam parseLineInfoPickParam(final Object raw) {
        final Map<String, Object> map = copyObject(raw, "param");
        only(
                map,
                "colorDiffThreshold",
                "maxLineWidth",
                "lineStep",
                "alphaThreshold",
                "searchRange",
                "ignoreInvisiblePoint");
        final ArtPathLineInfoPickParam defaults = ArtPathLineInfoPickParam.defaults();
        final float colorDiffThreshold = map.containsKey("colorDiffThreshold")
                ? McpToolArgParsers.requiredFloat(map, "colorDiffThreshold", 0.0F, Float.MAX_VALUE)
                : defaults.colorDiffThreshold();
        final float maxLineWidth = map.containsKey("maxLineWidth")
                ? McpToolArgParsers.requiredFloat(map, "maxLineWidth", 0.0F, Float.MAX_VALUE)
                : defaults.maxLineWidth();
        final float lineStep = map.containsKey("lineStep")
                ? McpToolArgParsers.requiredFloat(map, "lineStep", Float.MIN_VALUE, Float.MAX_VALUE)
                : defaults.lineStep();
        final float alphaThreshold = map.containsKey("alphaThreshold")
                ? McpToolArgParsers.requiredFloat(map, "alphaThreshold", 0.0F, 1.0F)
                : defaults.alphaThreshold();
        final float searchRange = map.containsKey("searchRange")
                ? McpToolArgParsers.requiredFloat(map, "searchRange", 0.0F, Float.MAX_VALUE)
                : defaults.searchRange();
        final boolean ignoreInvisiblePoint = map.containsKey("ignoreInvisiblePoint")
                ? McpToolArgParsers.requiredBoolean(map, "ignoreInvisiblePoint")
                : defaults.ignoreInvisiblePoint();
        return new ArtPathLineInfoPickParam(
                colorDiffThreshold, maxLineWidth, lineStep, alphaThreshold, searchRange, ignoreInvisiblePoint);
    }

    static ColorComposition parseColorComposition(final Object raw) {
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("colorComposition must be a non-blank string");
        }
        try {
            final ColorComposition composition = ColorComposition.valueOf(text.trim());
            if (composition == ColorComposition.UNKNOWN) {
                throw new IllegalArgumentException("Unsupported colorComposition: " + text);
            }
            return composition;
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Unsupported colorComposition: " + text, failure);
        }
    }

    static String parseNullableUserData(final Object raw) {
        if (raw == null) {
            return "";
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException("userData must be a string or null");
        }
        if (text.length() > MAX_USER_DATA_LENGTH) {
            throw new IllegalArgumentException("userData length must be at most " + MAX_USER_DATA_LENGTH);
        }
        return text;
    }

    static Map<String, Object> copyObject(final Object raw, final String label) {
        if (raw == null) return Map.of();
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(label + " must be a JSON object");
        }
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(label + " keys must be strings");
            }
            copy.put(key, entry.getValue());
        }
        return Collections.unmodifiableMap(copy);
    }

    static void only(final Map<String, Object> arguments, final String... allowed) {
        final java.util.Set<String> valid = java.util.Set.of(allowed);
        for (String key : arguments.keySet()) {
            if (!valid.contains(key)) {
                throw new IllegalArgumentException("Unsupported argument: " + key);
            }
        }
    }

    static String requiredString(final Map<String, Object> arguments, final String key) {
        return McpToolArgParsers.requiredBoundedString(arguments, key, 1, 256);
    }

    static Optional<ModelObjectReference> parseOptionalParentReference(final Object rawParent) {
        if (rawParent == null) {
            return Optional.empty();
        }
        final Map<String, Object> parent = copyObject(rawParent, "parent");
        only(parent, "kind", "id");
        final String parentKind = requiredString(parent, "kind").toLowerCase(Locale.ROOT);
        final String parentId = McpToolArgParsers.requiredBoundedString(parent, "id", 1, 256);
        final ModelObjectKind kind =
                switch (parentKind) {
                    case "part" -> ModelObjectKind.PART;
                    case "warp_deformer" -> ModelObjectKind.WARP_DEFORMER;
                    case "rotation_deformer" -> ModelObjectKind.ROTATION_DEFORMER;
                    case "deformer" -> ModelObjectKind.WARP_DEFORMER;
                    default ->
                        throw new IllegalArgumentException(
                                "parent.kind must be part, warp_deformer, rotation_deformer, or deformer");
                };
        return Optional.of(new ModelObjectReference(kind, parentId));
    }

    static List<ArtPathPoint> parseControlPoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() < 2 || list.size() > MAX_CONTROL_POINTS) {
            throw new IllegalArgumentException(
                    "controlPoints must be an array with 2.." + MAX_CONTROL_POINTS + " points");
        }
        final List<ArtPathPoint> points = new ArrayList<>(list.size());
        for (int index = 0; index < list.size(); index++) {
            final Map<String, Object> item = copyObject(list.get(index), "controlPoints[" + index + "]");
            only(item, "pointId", "x", "y", "width", "opacity", "color", "corner");
            final float x = McpToolArgParsers.requiredFloat(item, "x");
            final float y = McpToolArgParsers.requiredFloat(item, "y");
            final float width = item.containsKey("width") && item.get("width") != null
                    ? McpToolArgParsers.requiredFloat(item, "width", 0.0F, Float.MAX_VALUE)
                    : 1.0F;
            final float opacity = item.containsKey("opacity") && item.get("opacity") != null
                    ? McpToolArgParsers.requiredFloat(item, "opacity", 0.0F, 1.0F)
                    : 1.0F;
            final Color color = item.containsKey("color") && item.get("color") != null
                    ? parseColor(item.get("color"))
                    : ArtPathPoint.DEFAULT_COLOR;
            final boolean corner = item.containsKey("corner")
                    && item.get("corner") != null
                    && McpToolArgParsers.requiredBoolean(item, "corner");
            final Optional<String> pointId = McpToolArgParsers.optionalBoundedString(item, "pointId", 1, 256);
            points.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return List.copyOf(points);
    }

    static TriangleSurfacePoint parseTriangleSurfacePoint(final Object raw) {
        final Map<String, Object> map = copyObject(raw, "surfacePoint");
        only(map, "vertexIndex1", "weight1", "vertexIndex2", "weight2", "vertexIndex3", "weight3");
        return new TriangleSurfacePoint(
                McpToolArgParsers.requiredInt(map, "vertexIndex1", 0, Integer.MAX_VALUE),
                McpToolArgParsers.requiredFloat(map, "weight1"),
                McpToolArgParsers.requiredInt(map, "vertexIndex2", 0, Integer.MAX_VALUE),
                McpToolArgParsers.requiredFloat(map, "weight2"),
                McpToolArgParsers.requiredInt(map, "vertexIndex3", 0, Integer.MAX_VALUE),
                McpToolArgParsers.requiredFloat(map, "weight3"));
    }

    static Color parseColor(final Object raw) {
        final Map<String, Object> color = copyObject(raw, "color");
        only(color, "red", "green", "blue", "alpha");
        return new Color(
                McpToolArgParsers.requiredFloat(color, "red", 0.0F, 1.0F),
                McpToolArgParsers.requiredFloat(color, "green", 0.0F, 1.0F),
                McpToolArgParsers.requiredFloat(color, "blue", 0.0F, 1.0F),
                McpToolArgParsers.requiredFloat(color, "alpha", 0.0F, 1.0F));
    }

    static List<ArtMeshId> parseClippingMaskIds(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_CLIPPING_MASKS) {
            throw new IllegalArgumentException(
                    "clippingMaskIds must be an array with at most " + MAX_CLIPPING_MASKS + " IDs");
        }
        final List<ArtMeshId> ids = new ArrayList<>(list.size());
        for (int index = 0; index < list.size(); index++) {
            final Object item = list.get(index);
            if (!(item instanceof String text) || text.isBlank() || text.length() > 256) {
                throw new IllegalArgumentException(
                        "clippingMaskIds[" + index + "] must be a non-blank string of length 1..256");
            }
            ids.add(new ArtMeshId(text));
        }
        return List.copyOf(ids);
    }
}
