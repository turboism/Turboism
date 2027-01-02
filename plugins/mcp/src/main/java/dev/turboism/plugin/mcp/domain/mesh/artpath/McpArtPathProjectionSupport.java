package dev.turboism.plugin.mcp.domain.mesh.artpath;

import static dev.turboism.plugin.mcp.domain.mesh.artpath.McpArtPathArgParsers.*;
import static dev.turboism.plugin.mcp.domain.mesh.artpath.McpArtPathDomain.*;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.sdk.cubism.edit.EditArtPathData;
import dev.turboism.sdk.cubism.edit.EditLabelColor;
import dev.turboism.sdk.cubism.edit.EditLabelColorType;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathBrushSpec;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ArtPathPointBinding;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.TriangleSurfacePoint;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/** Brush and projection helpers extracted from {@link McpArtPathDomain}. */
public final class McpArtPathProjectionSupport {
    private static final System.Logger LOGGER = System.getLogger(McpArtPathProjectionSupport.class.getName());

    private McpArtPathProjectionSupport() {}

    static Map<String, Object> createBrush(final McpArtPathDomain self, final Map<String, Object> arguments) {
        only(
                arguments,
                "operation",
                "name",
                "brushId",
                "curveType",
                "widthCoefficient",
                "textureUvData",
                "fixWidthData",
                "textureInput",
                "spriteData",
                "expectedState");
        final McpArtPathDomain.Context beforeContext = self.context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String name = McpToolArgParsers.requiredBoundedString(arguments, "name", 1, 1024);
        final ArtPathBrushSpec spec = parseBrushSpec(arguments, Optional.of(name), false);
        final ArtPathBrushPreset created = beforeContext.artPaths().createBrush(spec);
        final McpArtPathDomain.Context afterContext = self.context();
        final ArtPathBrushPreset readback =
                findBrush(afterContext.artPaths(), created.guid()).orElse(created);
        return SUPPORT.writeSuccess(
                "create_brush",
                "APPLIED",
                SUPPORT.target(BRUSH_TARGET_KIND, created.guid()),
                null,
                brushPreset(readback),
                beforeContext,
                afterContext);
    }

    static Map<String, Object> updateBrush(final McpArtPathDomain self, final Map<String, Object> arguments) {
        only(
                arguments,
                "operation",
                "brushGuid",
                "name",
                "brushId",
                "curveType",
                "widthCoefficient",
                "textureUvData",
                "fixWidthData",
                "textureInput",
                "clearTextureInput",
                "spriteData",
                "expectedState");
        final McpArtPathDomain.Context beforeContext = self.context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String brushGuid = McpToolArgParsers.requiredBoundedString(arguments, "brushGuid", 1, 256);
        final Optional<String> name = arguments.containsKey("name") && arguments.get("name") != null
                ? Optional.of(McpToolArgParsers.requiredBoundedString(arguments, "name", 1, 1024))
                : Optional.empty();
        final boolean clearTextureInput = arguments.containsKey("clearTextureInput")
                && arguments.get("clearTextureInput") != null
                && McpToolArgParsers.requiredBoolean(arguments, "clearTextureInput");
        final ArtPathBrushSpec spec = parseBrushSpec(arguments, name, clearTextureInput);
        if (spec.name().isEmpty()
                && spec.id().isEmpty()
                && spec.drawingCurveType().isEmpty()
                && spec.widthCoefficient().isEmpty()
                && spec.textureUvData().isEmpty()
                && spec.fixWidthData().isEmpty()
                && spec.textureInput().isEmpty()
                && !spec.clearTextureInput()
                && spec.spriteData().isEmpty()) {
            throw new IllegalArgumentException(
                    "update_brush requires at least one of name, brushId, curveType, widthCoefficient, "
                            + "textureUvData, fixWidthData, textureInput, clearTextureInput, or spriteData");
        }
        final ArtPathBrushPreset existing = findBrush(beforeContext.artPaths(), brushGuid)
                .orElseThrow(() -> new NoSuchElementException("ArtPath brush not found: " + brushGuid));
        final Map<String, Object> before = brushPreset(existing);
        final ArtPathBrushPreset updated = beforeContext.artPaths().updateBrush(brushGuid, spec);
        final McpArtPathDomain.Context afterContext = self.context();
        final Map<String, Object> after =
                brushPreset(findBrush(afterContext.artPaths(), brushGuid).orElse(updated));
        final String outcome = before.equals(after) ? "NO_CHANGE" : "APPLIED";
        return SUPPORT.writeSuccess(
                "update_brush",
                outcome,
                SUPPORT.target(BRUSH_TARGET_KIND, brushGuid),
                before,
                after,
                beforeContext,
                afterContext);
    }

    static Map<String, Object> deleteBrush(final McpArtPathDomain self, final Map<String, Object> arguments) {
        only(arguments, "operation", "brushGuid", "expectedState");
        final McpArtPathDomain.Context beforeContext = self.context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String brushGuid = McpToolArgParsers.requiredBoundedString(arguments, "brushGuid", 1, 256);
        final ArtPathBrushPreset existing = findBrush(beforeContext.artPaths(), brushGuid)
                .orElseThrow(() -> new NoSuchElementException("ArtPath brush not found: " + brushGuid));
        final Map<String, Object> before = brushPreset(existing);
        beforeContext.artPaths().removeBrush(brushGuid);
        final McpArtPathDomain.Context afterContext = self.context();
        return SUPPORT.writeSuccess(
                "delete_brush",
                "APPLIED",
                SUPPORT.target(BRUSH_TARGET_KIND, brushGuid),
                before,
                null,
                beforeContext,
                afterContext);
    }

    static Map<String, Object> setDefaultBrush(final McpArtPathDomain self, final Map<String, Object> arguments) {
        only(arguments, "operation", "width", "opacity", "color", "brushGuid", "expectedState");
        final boolean hasWidth = arguments.containsKey("width");
        final boolean hasOpacity = arguments.containsKey("opacity");
        final boolean hasColor = arguments.containsKey("color");
        final boolean hasBrushGuid = arguments.containsKey("brushGuid");
        if (!hasWidth && !hasOpacity && !hasColor && !hasBrushGuid) {
            throw new IllegalArgumentException(
                    "set_default_brush requires at least one of width, opacity, color, or brushGuid");
        }
        final McpArtPathDomain.Context beforeContext = self.context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final ArtPathDefaultBrushSetting before = beforeContext.artPaths().defaultBrushSetting();
        final float width =
                hasWidth ? McpToolArgParsers.requiredFloat(arguments, "width", 0.0F, Float.MAX_VALUE) : before.width();
        final float opacity =
                hasOpacity ? McpToolArgParsers.requiredFloat(arguments, "opacity", 0.0F, 1.0F) : before.opacity();
        final Color color = hasColor ? parseColor(arguments.get("color")) : before.color();
        final Optional<String> brushGuid = hasBrushGuid
                ? McpToolArgParsers.optionalBoundedString(arguments, "brushGuid", 1, 256)
                : before.brushGuid();
        final ArtPathDefaultBrushSetting target = new ArtPathDefaultBrushSetting(width, opacity, color, brushGuid);
        final Map<String, Object> beforeMap = defaultBrushSettingMap(before);
        final ArtPathDefaultBrushSetting updated = beforeContext.artPaths().setDefaultBrushSetting(target);
        final McpArtPathDomain.Context afterContext = self.context();
        final Map<String, Object> afterMap = defaultBrushSettingMap(updated);
        final String outcome = beforeMap.equals(afterMap) ? "NO_CHANGE" : "APPLIED";
        return SUPPORT.writeSuccess(
                "set_default_brush",
                outcome,
                SUPPORT.target(DEFAULT_BRUSH_TARGET_KIND, "default"),
                beforeMap,
                afterMap,
                beforeContext,
                afterContext);
    }

    static Optional<ArtPathBrushPreset> findBrush(final ArtPaths artPaths, final String brushGuid) {
        return artPaths.brushes().stream()
                .filter(b -> brushGuid.equals(b.guid()))
                .findFirst();
    }

    static Optional<Integer> parseOptionalDivNum(final Map<String, Object> arguments) {
        if (!arguments.containsKey("divNum")) {
            return Optional.empty();
        }
        return Optional.of(McpToolArgParsers.requiredInt(arguments, "divNum", 1, 200));
    }

    static ArtPath findAfterFailure(final ArtPaths artPaths, final String originalId, final String readbackId) {
        try {
            return artPaths.find(new ArtPathId(readbackId));
        } catch (NoSuchElementException absentAtReadbackId) {
            if (readbackId.equals(originalId)) throw absentAtReadbackId;
            return artPaths.find(new ArtPathId(originalId));
        }
    }

    static EditArtPathData toEditData(final ArtPath value) {
        final ArtPath checked = Objects.requireNonNull(value, "artPath");
        final int rawDrawOrder = checked.drawOrder();
        final int drawOrder = Math.max(0, Math.min(1000, rawDrawOrder));
        if (drawOrder != rawDrawOrder) {
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Clamping out-of-range ArtPath drawOrder {0} to {1} (expected [0, 1000])",
                    rawDrawOrder,
                    drawOrder);
        }
        final double rawOpacityPercent = checked.getOpacity() * 100.0;
        final double opacityPercent;
        if (Double.isFinite(rawOpacityPercent) && (rawOpacityPercent < 0.0 || rawOpacityPercent > 100.0)) {
            opacityPercent = Math.max(0.0, Math.min(100.0, rawOpacityPercent));
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Clamping out-of-range ArtPath opacity {0}% to {1}% (expected [0.0, 100.0]%)",
                    rawOpacityPercent,
                    opacityPercent);
        } else {
            opacityPercent = rawOpacityPercent;
        }
        return new EditArtPathData(
                checked.name(),
                checked.parentPartId(),
                checked.parentDeformerId(),
                drawOrder,
                opacityPercent,
                checked.brushGuid(),
                checked.curveType(),
                checked.controlPointCount(),
                EditLabelColor.of(EditLabelColorType.UNDEFINED),
                optionalAttribute(checked::blendMode),
                optionalAttribute(checked::multiplyColor),
                optionalAttribute(checked::screenColor),
                optionalAttribute(checked::userData),
                optionalAttribute(() -> checked.lineAlignment().orElse(null)),
                optionalAttribute(checked::divNum));
    }

    static <T> Optional<T> optionalAttribute(final java.util.function.Supplier<T> supplier) {
        try {
            return Optional.ofNullable(supplier.get());
        } catch (UnsupportedOperationException unavailable) {
            return Optional.empty();
        }
    }

    static Map<String, Object> artPath(final ArtPath value) {
        final ArtPath checked = Objects.requireNonNull(value, "artPath");
        final EditArtPathData data = toEditData(checked);
        final List<Map<String, Object>> controlPoints = checked.controlPoints().stream()
                .map(McpArtPathProjectionSupport::controlPoint)
                .toList();
        final List<String> clippingMaskIds =
                checked.clippingMaskIds().stream().map(ArtMeshId::value).toList();
        final List<Map<String, Object>> pointBindings =
                optionalAttribute(checked::pointBindings).orElse(List.of()).stream()
                        .map(McpArtPathProjectionSupport::pointBindingMap)
                        .toList();
        return linked(
                entry("id", checked.id().value()),
                entry("name", data.name()),
                entry("index", checked.index()),
                entry("parentPartId", data.parentId().map(PartId::value).orElse(null)),
                entry(
                        "parentDeformerId",
                        data.parentDeformerId().map(DeformerId::value).orElse(null)),
                entry("visible", checked.visible()),
                entry("locked", checked.locked()),
                entry("visibleInHierarchy", checked.visibleInHierarchy()),
                entry("lockedInHierarchy", checked.lockedInHierarchy()),
                entry("opacity", checked.getOpacity()),
                entry("drawOrder", data.drawOrder()),
                entry("blendMode", data.blendMode().map(Enum::name).orElse(null)),
                entry(
                        "multiplyColor",
                        data.multiplyColor().map(McpArtPathDomain::colorMap).orElse(null)),
                entry(
                        "screenColor",
                        data.screenColor().map(McpArtPathDomain::colorMap).orElse(null)),
                entry("userData", data.userData().orElse(null)),
                entry("brushGuid", data.brushGuid().orElse(null)),
                entry("curveType", data.curveType().orElse(null)),
                entry("lineAlignment", data.lineAlignment().map(Enum::name).orElse(null)),
                entry("divNum", data.divNum().orElse(null)),
                entry("controlPointCount", data.controlPointCount()),
                entry("controlPoints", controlPoints),
                entry("closed", checked.closed()),
                entry("clippingMaskIds", clippingMaskIds),
                entry("invertClippingMask", checked.invertClippingMask()),
                entry("pointBindings", pointBindings),
                entry("availability", "AVAILABLE"));
    }

    static Map<String, Object> pointBindingMap(final ArtPathPointBinding binding) {
        final TriangleSurfacePoint surface = binding.surfacePoint();
        return linked(
                entry("pointIndex", binding.pointIndex()),
                entry("pointId", binding.pointId().orElse(null)),
                entry("targetArtMeshId", binding.targetArtMeshId().value()),
                entry(
                        "surfacePoint",
                        linked(
                                entry("vertexIndex1", surface.vertexIndex1()),
                                entry("weight1", surface.weight1()),
                                entry("vertexIndex2", surface.vertexIndex2()),
                                entry("weight2", surface.weight2()),
                                entry("vertexIndex3", surface.vertexIndex3()),
                                entry("weight3", surface.weight3()))));
    }

    static Map<String, Object> controlPoint(final ArtPathPoint point) {
        return linked(
                entry("pointId", point.pointId().orElse(null)),
                entry("x", point.position().x()),
                entry("y", point.position().y()),
                entry("width", point.width()),
                entry("opacity", point.opacity()),
                entry(
                        "color",
                        linked(
                                entry("red", point.color().red()),
                                entry("green", point.color().green()),
                                entry("blue", point.color().blue()),
                                entry("alpha", point.color().alpha()))),
                entry("corner", point.corner()));
    }

    static String errorCode(final RuntimeException failure) {
        final String message = safeMessage(failure).toLowerCase(Locale.ROOT);
        if (message.contains("stale")) return "STALE_REFERENCE";
        if (failure instanceof IllegalStateException && message.contains("view context")) {
            return "VIEW_CONTEXT_UNAVAILABLE";
        }
        return "HOST_UNAVAILABLE";
    }
}
