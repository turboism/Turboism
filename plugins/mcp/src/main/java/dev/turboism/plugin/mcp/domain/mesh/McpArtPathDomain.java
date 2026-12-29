package dev.turboism.plugin.mcp.domain.mesh;

import static dev.turboism.plugin.mcp.domain.mesh.McpArtPathGlueSupport.NoActiveModel;
import static dev.turboism.plugin.mcp.domain.mesh.McpArtPathGlueSupport.page;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.envelope;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.edit.EditArtPathData;
import dev.turboism.sdk.cubism.edit.EditLabelColor;
import dev.turboism.sdk.cubism.edit.EditLabelColorType;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathBrushSpec;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.ArtPathGeometry;
import dev.turboism.sdk.cubism.model.ArtPathKeyform;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickResult;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ArtPathPointBinding;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TriangleSurfacePoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/** MCP read/write projection of the exact-version Cubism 5.0+ ArtPath SDK surface. */
public final class McpArtPathDomain {

    /** Cross-package constant or field for art paths read. */
    public static final String ART_PATHS_READ = "turboism.art_paths.read";
    /** Cross-package constant or field for art paths write. */
    public static final String ART_PATHS_WRITE = "turboism.art_paths.write";

    /** Constant or field for art path capability id. */
    public static final String ART_PATH_CAPABILITY_ID = "cubism.editor-model.art-path-inspector.write";
    /** Constant or field for supported versions. */
    public static final List<String> SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();

    static final int DEFAULT_LIMIT = 100;
    static final int MAX_LIMIT = 200;
    static final int MAX_CONTROL_POINTS = 4096;
    static final int MAX_CLIPPING_MASKS = 256;
    static final int MAX_USER_DATA_LENGTH = 4096;
    static final String BRUSH_TARGET_KIND = "art_path_brush";
    static final String DEFAULT_BRUSH_TARGET_KIND = "art_path_default_brush";
    static final List<String> ART_PATH_WRITE_OPERATIONS = List.of(
            "create",
            "rename",
            "set_id",
            "edit",
            "set_geometry",
            "set_brush",
            "delete",
            "bind_point",
            "unbind_point",
            "unbind_all_points");
    static final List<String> BRUSH_WRITE_OPERATIONS = List.of("create_brush", "update_brush", "delete_brush");
    static final List<String> DEFAULT_BRUSH_WRITE_OPERATIONS = List.of("set_default_brush");
    static final List<String> WRITE_OPERATIONS = List.of(
            "create",
            "rename",
            "set_id",
            "edit",
            "set_geometry",
            "set_brush",
            "delete",
            "bind_point",
            "unbind_point",
            "unbind_all_points",
            "create_brush",
            "update_brush",
            "delete_brush",
            "set_default_brush");
    static final List<String> COLOR_COMPOSITION_NAMES = java.util.Arrays.stream(ColorComposition.values())
            .filter(value -> value != ColorComposition.UNKNOWN)
            .map(Enum::name)
            .toList();
    static final List<String> LINE_ALIGNMENT_NAMES = java.util.Arrays.stream(ArtPathLineAlignment.values())
            .map(Enum::name)
            .toList();
    static final McpArtPathGlueSupport SUPPORT = new McpArtPathGlueSupport(
            ART_PATH_CAPABILITY_ID, SUPPORTED_VERSIONS, "art_path", McpArtPathSchemas.artPathSchema(), MAX_LIMIT);

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpArtPathDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     */
    public McpArtPathDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpArtPathSchemas.readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        readVersionSupport(),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpArtPathSchemas.writeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        writeVersionSupport(),
                        execution,
                        this::write)));
    }

    static McpVersionSupport readVersionSupport() {
        return SUPPORT.readVersionSupport(
                "Exact-version Cubism 5.0+ Editor ArtPath collection projection.",
                "Exact-version Cubism 5.0+ Editor ArtPath lookup and inspection projection.",
                List.of(
                        Map.entry(
                                "brushes",
                                "Exact-version Cubism 5.0+ Editor ArtPath brush preset catalog read-only projection."),
                        Map.entry(
                                "keyform",
                                "Exact-version Cubism 5.0+ Editor ArtPath single stored ordinary keyform lookup."),
                        Map.entry(
                                "point_bindings",
                                "Exact-version Cubism 5.0+ Editor ArtPath control-point-to-ArtMesh surface binding lookup."),
                        Map.entry(
                                "default_brush",
                                "Exact-version Cubism 5.0+ Editor ArtPath default brush setting read projection."),
                        Map.entry(
                                "pick_line_info",
                                "Exact-version Cubism 5.0+ headless ArtMesh line-width and line-center sampling.")));
    }

    static McpVersionSupport writeVersionSupport() {
        return SUPPORT.writeVersionSupport(
                WRITE_OPERATIONS, "Verified Cubism 5.0+ ArtPath selector contracts plus Runtime native Undo envelope.");
    }

    private Map<String, Object> read(final Map<String, Object> arguments) {
        return SUPPORT.dispatchRead(
                arguments,
                () -> SUPPORT.safeStateToken(this::context),
                Map.of(
                        "list", this::list,
                        "get", this::get,
                        "brushes", this::brushes,
                        "keyform", this::keyform,
                        "point_bindings", this::pointBindings,
                        "default_brush", this::defaultBrush,
                        "pick_line_info", this::pickLineInfo),
                "operation must be list, get, brushes, keyform, point_bindings, default_brush, or pick_line_info",
                "ART_PATH_NOT_FOUND",
                "The requested ArtPath is absent from the active model",
                "The active Cubism version has no admitted ArtPath reader",
                McpArtPathDomain::errorCode);
    }

    private Map<String, Object> list(final Map<String, Object> arguments) {
        only(arguments, "operation", "offset", "limit", McpListQuery.EXPECTED_STATE);
        final int offset = McpToolArgParsers.optionalInt(arguments, "offset", 0, 0, Integer.MAX_VALUE);
        final int limit = McpToolArgParsers.optionalInt(arguments, "limit", DEFAULT_LIMIT, 1, MAX_LIMIT);
        final Context context = context();
        SUPPORT.verifyReadExpectedState(arguments, context);
        return SUPPORT.success(
                "list", context, page(context.artPaths().all(), offset, limit, context, McpArtPathDomain::artPath));
    }

    private Map<String, Object> get(final Map<String, Object> arguments) {
        only(arguments, "operation", "id");
        final Context context = context();
        final ArtPath value = context.artPaths().find(new ArtPathId(requiredString(arguments, "id")));
        return SUPPORT.success("get", context, artPath(value));
    }

    private Map<String, Object> brushes(final Map<String, Object> arguments) {
        only(arguments, "operation", "offset", "limit", McpListQuery.EXPECTED_STATE);
        final int offset = McpToolArgParsers.optionalInt(arguments, "offset", 0, 0, Integer.MAX_VALUE);
        final int limit = McpToolArgParsers.optionalInt(arguments, "limit", DEFAULT_LIMIT, 1, MAX_LIMIT);
        final Context context = context();
        SUPPORT.verifyReadExpectedState(arguments, context);
        return SUPPORT.success(
                "brushes",
                context,
                page(context.artPaths().brushes(), offset, limit, context, McpArtPathDomain::brushPreset));
    }

    private Map<String, Object> defaultBrush(final Map<String, Object> arguments) {
        only(arguments, "operation");
        final Context context = context();
        return SUPPORT.success(
                "default_brush",
                context,
                defaultBrushSettingMap(context.artPaths().defaultBrushSetting()));
    }

    private Map<String, Object> pickLineInfo(final Map<String, Object> arguments) {
        only(arguments, "operation", "artMeshId", "startPoint", "endPoint", "param");
        final Context context = context();
        final ArtMeshId artMeshId = new ArtMeshId(requiredString(arguments, "artMeshId"));
        final Point2 startPoint = parsePoint2(arguments.get("startPoint"), "startPoint");
        final Point2 endPoint = parsePoint2(arguments.get("endPoint"), "endPoint");
        final ArtPathLineInfoPickParam param = arguments.containsKey("param") && arguments.get("param") != null
                ? parseLineInfoPickParam(arguments.get("param"))
                : ArtPathLineInfoPickParam.defaults();
        try {
            final ArtPathLineInfoPickResult result =
                    context.artPaths().pickLineInfo(artMeshId, startPoint, endPoint, param);
            return SUPPORT.success("pick_line_info", context, lineInfoPickResultMap(result));
        } catch (NoSuchElementException missingMesh) {
            return SUPPORT.readFailure(
                    "pick_line_info",
                    "AVAILABLE",
                    "ART_MESH_NOT_FOUND",
                    "The requested ArtMesh is absent from the active model",
                    SUPPORT.stateToken(context));
        }
    }

    private Map<String, Object> keyform(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "coordinates");
        final Context context = context();
        final ArtPath value = context.artPaths().find(new ArtPathId(requiredString(arguments, "id")));
        final List<ArtPathAuthoringSnapshot.Coordinate> coordinates = parseCoordinates(arguments.get("coordinates"));
        final ArtPathKeyform keyform = value.ordinaryKeyform(coordinates);
        final ArtPathAuthoringSnapshot.Form form = keyform.snapshot();
        return SUPPORT.success(
                "keyform",
                context,
                linked(
                        entry(
                                "coordinates",
                                keyform.coordinates().stream()
                                        .map(c -> linked(
                                                entry("parameterGuid", c.parameterGuid()), entry("value", c.value())))
                                        .toList()),
                        entry("defaultKeyform", keyform.defaultKeyform()),
                        entry("formGuid", form.formGuid()),
                        entry("drawOrder", form.drawOrder()),
                        entry("opacity", form.opacity()),
                        entry(
                                "multiplyColor",
                                form.multiplyColor()
                                        .map(McpArtPathDomain::colorMap)
                                        .orElse(null)),
                        entry(
                                "screenColor",
                                form.screenColor()
                                        .map(McpArtPathDomain::colorMap)
                                        .orElse(null)),
                        entry(
                                "controlPoints",
                                form.controlPoints().stream()
                                        .map(McpArtPathDomain::controlPoint)
                                        .toList())));
    }

    private Map<String, Object> pointBindings(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "pointIndex");
        final Context context = context();
        final String id = requiredString(arguments, "id");
        final ArtPath value = context.artPaths().find(new ArtPathId(id));
        final Integer pointIndex = arguments.containsKey("pointIndex") && arguments.get("pointIndex") != null
                ? McpToolArgParsers.requiredInt(arguments, "pointIndex", 0, MAX_CONTROL_POINTS - 1)
                : null;
        final List<ArtPathPointBinding> bindings = pointIndex != null
                ? value.pointBinding(pointIndex).map(List::of).orElse(List.of())
                : value.pointBindings();
        return SUPPORT.success(
                "point_bindings",
                context,
                linked(
                        entry("id", value.id().value()),
                        entry("pointIndex", pointIndex),
                        entry(
                                "bindings",
                                bindings.stream()
                                        .map(McpArtPathDomain::pointBindingMap)
                                        .toList())));
    }

    static List<ArtPathAuthoringSnapshot.Coordinate> parseCoordinates(final Object raw) {
        if (!(raw instanceof List<?> items) || items.isEmpty()) {
            throw new IllegalArgumentException("coordinates must be a non-empty array");
        }
        final List<ArtPathAuthoringSnapshot.Coordinate> out = new ArrayList<>(items.size());
        for (int index = 0; index < items.size(); index++) {
            final Object item = items.get(index);
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("coordinates[" + index + "] must be an object");
            }
            final Object rawGuid = map.get("parameterGuid");
            if (!(rawGuid instanceof String guid) || guid.isBlank()) {
                throw new IllegalArgumentException("coordinates[" + index + "].parameterGuid must be non-blank");
            }
            final Object rawValue = map.get("value");
            if (!(rawValue instanceof Number n) || !Float.isFinite(n.floatValue())) {
                throw new IllegalArgumentException("coordinates[" + index + "].value must be a finite number");
            }
            out.add(new ArtPathAuthoringSnapshot.Coordinate(guid, n.floatValue()));
        }
        return List.copyOf(out);
    }

    static Map<String, Object> brushPreset(final ArtPathBrushPreset preset) {
        return linked(
                entry("guid", preset.guid()),
                entry("name", preset.name()),
                entry("id", preset.id().orElse(null)),
                entry("curveType", preset.drawingCurveType().orElse(null)),
                entry("widthCoefficient", preset.widthCoefficient()),
                entry(
                        "textureUvData",
                        preset.textureUvData()
                                .map(McpArtPathDomain::textureUvDataMap)
                                .orElse(null)),
                entry(
                        "fixWidthData",
                        preset.fixWidthData()
                                .map(McpArtPathDomain::fixWidthDataMap)
                                .orElse(null)),
                entry(
                        "textureInput",
                        preset.textureInput()
                                .map(McpArtPathDomain::textureInputMap)
                                .orElse(null)),
                entry(
                        "spriteData",
                        preset.spriteData().map(McpArtPathDomain::spriteDataMap).orElse(null)));
    }

    static Map<String, Object> spriteDataMap(final ArtPathBrushPreset.SpriteData sd) {
        return linked(
                entry("density", sd.density()),
                entry("atlasSizeInfo", sd.atlasSizeInfo()),
                entry("atlasUvInfo", sd.atlasUvInfo()),
                entry("useTextureMagnification", sd.useTextureMagnification()));
    }

    static Map<String, Object> defaultBrushSettingMap(final ArtPathDefaultBrushSetting setting) {
        return linked(
                entry("width", setting.width()),
                entry("opacity", setting.opacity()),
                entry("color", colorMap(setting.color())),
                entry("brushGuid", setting.brushGuid().orElse(null)));
    }

    static Map<String, Object> lineInfoPickResultMap(final ArtPathLineInfoPickResult result) {
        return linked(
                entry("lineWidth", result.lineWidth().orElse(null)),
                entry(
                        "lineCenter",
                        result.lineCenter()
                                .map(p -> linked(entry("x", p.x()), entry("y", p.y())))
                                .orElse(null)));
    }

    static Map<String, Object> textureUvDataMap(final ArtPathBrushPreset.TextureUvData uv) {
        return linked(
                entry("up", uv.up()),
                entry("upInter", uv.upInter()),
                entry("center", uv.center()),
                entry("downInter", uv.downInter()),
                entry("down", uv.down()),
                entry("inStart", uv.inStart()),
                entry("repeatStart", uv.repeatStart()),
                entry("repeatEnd", uv.repeatEnd()),
                entry("outEnd", uv.outEnd()));
    }

    static Map<String, Object> fixWidthDataMap(final ArtPathBrushPreset.FixWidthData fw) {
        return linked(entry("upFixedWidth", fw.upFixedWidth()), entry("downFixedWidth", fw.downFixedWidth()));
    }

    static Map<String, Object> textureInputMap(final ArtPathBrushPreset.TextureInput ti) {
        return linked(entry("kind", ti.kind()), entry("resourceGuid", ti.resourceGuid()));
    }

    static Map<String, Object> colorMap(final Color color) {
        return linked(
                entry("red", color.red()),
                entry("green", color.green()),
                entry("blue", color.blue()),
                entry("alpha", color.alpha()));
    }

    private Map<String, Object> write(final Map<String, Object> arguments) {
        final Map<String, Object> checked = copyObject(arguments, "arguments");
        final String operation = requiredString(checked, "operation");
        final boolean brushOp = BRUSH_WRITE_OPERATIONS.contains(operation);
        final boolean defaultBrushOp = DEFAULT_BRUSH_WRITE_OPERATIONS.contains(operation);
        final Map<String, Object> failureTarget = brushOp
                ? SUPPORT.target(BRUSH_TARGET_KIND, checked.get("brushGuid"))
                : defaultBrushOp
                        ? SUPPORT.target(DEFAULT_BRUSH_TARGET_KIND, "default")
                        : SUPPORT.target(checked.get("id"));
        try {
            return envelope(
                    switch (operation) {
                        case "create" -> create(checked);
                        case "rename" -> rename(checked);
                        case "set_id" -> setId(checked);
                        case "edit" -> edit(checked);
                        case "set_geometry" -> setGeometry(checked);
                        case "set_brush" -> setBrush(checked);
                        case "delete" -> delete(checked);
                        case "bind_point" -> bindPoint(checked);
                        case "unbind_point" -> unbindPoint(checked);
                        case "unbind_all_points" -> unbindAllPoints(checked);
                        case "create_brush" -> createBrush(checked);
                        case "update_brush" -> updateBrush(checked);
                        case "delete_brush" -> deleteBrush(checked);
                        case "set_default_brush" -> setDefaultBrush(checked);
                        default ->
                            SUPPORT.writeFailure(
                                    operation,
                                    "NOT_APPLIED",
                                    "INVALID_ARGUMENT",
                                    "operation must be create, rename, set_id, edit, set_geometry, set_brush, delete, "
                                            + "bind_point, unbind_point, unbind_all_points, create_brush, update_brush, delete_brush, "
                                            + "or set_default_brush",
                                    null,
                                    null);
                    });
        } catch (McpDomainSupport.Stale failure) {
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "REJECTED_STALE",
                    "STALE_STATE",
                    failure.getMessage(),
                    null,
                    SUPPORT.safeStateToken(this::context)));
        } catch (NoSuchElementException failure) {
            final boolean missingArtMesh =
                    "bind_point".equals(operation) && safeMessage(failure).contains("ArtMesh");
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "NOT_APPLIED",
                    brushOp ? "ART_PATH_BRUSH_NOT_FOUND" : missingArtMesh ? "ART_MESH_NOT_FOUND" : "ART_PATH_NOT_FOUND",
                    brushOp
                            ? "The requested ArtPath brush is absent from the active model"
                            : missingArtMesh
                                    ? safeMessage(failure)
                                    : "The requested ArtPath is absent from the active model",
                    failureTarget,
                    SUPPORT.safeStateToken(this::context)));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException failure) {
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "NOT_APPLIED",
                    "PERMISSION_DENIED",
                    "The MCP plugin is not permitted to modify the active Cubism model",
                    failureTarget,
                    SUPPORT.safeStateToken(this::context)));
        } catch (UnsupportedOperationException failure) {
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "UNAVAILABLE",
                    "NO_VERIFIED_PROVIDER",
                    "The active Cubism version has no admitted ArtPath writer",
                    failureTarget,
                    SUPPORT.safeStateToken(this::context)));
        } catch (IllegalArgumentException failure) {
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "NOT_APPLIED",
                    "INVALID_ARGUMENT",
                    safeMessage(failure),
                    failureTarget,
                    SUPPORT.safeStateToken(this::context)));
        } catch (IllegalStateException failure) {
            final String lower = safeMessage(failure).toLowerCase(Locale.ROOT);
            if (lower.contains("stale")) {
                return envelope(SUPPORT.writeFailure(
                        operation,
                        "REJECTED_STALE",
                        "STALE_REFERENCE",
                        "The ArtPath reference became stale before the write completed",
                        failureTarget,
                        SUPPORT.safeStateToken(this::context)));
            }
            if ("delete_brush".equals(operation) && lower.contains("referenced")) {
                return envelope(SUPPORT.writeFailure(
                        operation,
                        "NOT_APPLIED",
                        "BRUSH_IN_USE",
                        safeMessage(failure),
                        failureTarget,
                        SUPPORT.safeStateToken(this::context)));
            }
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "OUTCOME_UNKNOWN",
                    "WRITE_FAILED",
                    "The ArtPath write outcome could not be proven",
                    failureTarget,
                    SUPPORT.safeStateToken(this::context)));
        } catch (RuntimeException failure) {
            return envelope(SUPPORT.writeFailure(
                    operation,
                    "OUTCOME_UNKNOWN",
                    "WRITE_FAILED",
                    "The ArtPath write outcome could not be proven",
                    failureTarget,
                    SUPPORT.safeStateToken(this::context)));
        }
    }

    private Map<String, Object> create(final Map<String, Object> arguments) {
        only(
                arguments,
                "operation",
                "name",
                "controlPoints",
                "closed",
                "brushGuid",
                "curveType",
                "lineAlignment",
                "divNum",
                "parent",
                "expectedState");
        final Context beforeContext = context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String name = McpToolArgParsers.requiredBoundedString(arguments, "name", 1, 1024);
        final List<ArtPathPoint> controlPoints = parseControlPoints(arguments.get("controlPoints"));
        final boolean closed = arguments.containsKey("closed")
                && arguments.get("closed") != null
                && McpToolArgParsers.requiredBoolean(arguments, "closed");
        final Optional<String> brushGuid = McpToolArgParsers.optionalBoundedString(arguments, "brushGuid", 1, 256);
        final Optional<String> curveType = McpToolArgParsers.optionalBoundedString(arguments, "curveType", 1, 64);
        final Optional<ArtPathLineAlignment> lineAlignment = parseOptionalLineAlignment(arguments);
        final Optional<Integer> divNum = parseOptionalDivNum(arguments);
        final Optional<ModelObjectReference> parent = parseOptionalParentReference(arguments.get("parent"));
        final ArtPathGeometry geometry =
                new ArtPathGeometry(controlPoints, closed, brushGuid, curveType, lineAlignment, divNum);
        final ArtPath created = beforeContext.artPaths().create(name, parent, geometry);
        final Context afterContext = context();
        final Map<String, Object> after = artPath(afterContext.artPaths().find(created.id()));
        return SUPPORT.writeSuccess(
                "create", "APPLIED", SUPPORT.target(created.id().value()), null, after, beforeContext, afterContext);
    }

    private Map<String, Object> setGeometry(final Map<String, Object> arguments) {
        only(
                arguments,
                "operation",
                "id",
                "controlPoints",
                "closed",
                "curveType",
                "lineAlignment",
                "divNum",
                "clippingMaskIds",
                "invertClippingMask",
                "expectedState");
        final List<ArtPathPoint> controlPoints =
                arguments.containsKey("controlPoints") ? parseControlPoints(arguments.get("controlPoints")) : null;
        final Boolean closed =
                arguments.containsKey("closed") ? McpToolArgParsers.requiredBoolean(arguments, "closed") : null;
        final String curveType = arguments.containsKey("curveType")
                ? McpToolArgParsers.requiredBoundedString(arguments, "curveType", 1, 64)
                : null;
        final ArtPathLineAlignment lineAlignment =
                arguments.containsKey("lineAlignment") ? parseLineAlignment(arguments.get("lineAlignment")) : null;
        final Integer divNum = parseOptionalDivNum(arguments).orElse(null);
        final List<ArtMeshId> clippingMaskIds = arguments.containsKey("clippingMaskIds")
                ? parseClippingMaskIds(arguments.get("clippingMaskIds"))
                : null;
        final Boolean invertClippingMask = arguments.containsKey("invertClippingMask")
                ? McpToolArgParsers.requiredBoolean(arguments, "invertClippingMask")
                : null;
        if (controlPoints == null
                && closed == null
                && curveType == null
                && lineAlignment == null
                && divNum == null
                && clippingMaskIds == null
                && invertClippingMask == null) {
            throw new IllegalArgumentException(
                    "set_geometry requires at least one of controlPoints, closed, curveType, lineAlignment, divNum, "
                            + "clippingMaskIds, or invertClippingMask");
        }
        return mutate(arguments, "set_geometry", requiredString(arguments, "id"), (model, value) -> {
            if (controlPoints != null) value.setControlPoints(controlPoints);
            if (closed != null) value.setClosed(closed);
            if (curveType != null) value.setCurveType(curveType);
            if (lineAlignment != null) value.setLineAlignment(lineAlignment);
            if (divNum != null) value.setDivNum(divNum);
            if (clippingMaskIds != null) value.setClippingMaskIds(clippingMaskIds);
            if (invertClippingMask != null) value.setInvertClippingMask(invertClippingMask);
        });
    }

    private Map<String, Object> bindPoint(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "pointIndex", "targetArtMeshId", "surfacePoint", "expectedState");
        final int pointIndex = McpToolArgParsers.requiredInt(arguments, "pointIndex", 0, MAX_CONTROL_POINTS - 1);
        final ArtMeshId targetArtMeshId =
                new ArtMeshId(McpToolArgParsers.requiredBoundedString(arguments, "targetArtMeshId", 1, 256));
        final TriangleSurfacePoint surfacePoint = parseTriangleSurfacePoint(arguments.get("surfacePoint"));
        return mutate(
                arguments,
                "bind_point",
                requiredString(arguments, "id"),
                (model, value) -> value.bindPointToArtMesh(pointIndex, targetArtMeshId, surfacePoint));
    }

    private Map<String, Object> unbindPoint(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "pointIndex", "expectedState");
        final int pointIndex = McpToolArgParsers.requiredInt(arguments, "pointIndex", 0, MAX_CONTROL_POINTS - 1);
        return mutate(
                arguments,
                "unbind_point",
                requiredString(arguments, "id"),
                (model, value) -> value.unbindPoint(pointIndex));
    }

    private Map<String, Object> unbindAllPoints(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "expectedState");
        return mutate(
                arguments,
                "unbind_all_points",
                requiredString(arguments, "id"),
                (model, value) -> value.unbindAllPoints());
    }

    private Map<String, Object> setBrush(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "brushGuid", "expectedState");
        if (!arguments.containsKey("brushGuid")) {
            throw new IllegalArgumentException("set_brush requires brushGuid (string or null)");
        }
        final Optional<String> brushGuid = McpToolArgParsers.optionalBoundedString(arguments, "brushGuid", 1, 256);
        return mutate(
                arguments,
                "set_brush",
                requiredString(arguments, "id"),
                (model, value) -> value.setBrushGuid(brushGuid));
    }

    private Map<String, Object> rename(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "name", "expectedState");
        final String requested = McpToolArgParsers.requiredBoundedString(arguments, "name", 1, 1024);
        return mutate(arguments, "rename", requiredString(arguments, "id"), (model, value) -> value.setName(requested));
    }

    private Map<String, Object> setId(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "newId", "expectedState");
        final String newId = McpToolArgParsers.requiredBoundedString(arguments, "newId", 1, 256);
        return mutate(arguments, "set_id", newId, (model, value) -> value.setId(new ArtPathId(newId)));
    }

    private Map<String, Object> edit(final Map<String, Object> arguments) {
        only(
                arguments,
                "operation",
                "id",
                "opacity",
                "drawOrder",
                "visible",
                "locked",
                "parent",
                "parentIndex",
                "colorComposition",
                "multiplyColor",
                "screenColor",
                "userData",
                "lineAlignment",
                "divNum",
                "expectedState");
        final Float opacity = arguments.containsKey("opacity")
                ? McpToolArgParsers.requiredFloat(arguments, "opacity", 0.0F, 1.0F)
                : null;
        final Integer drawOrder = arguments.containsKey("drawOrder")
                ? McpToolArgParsers.requiredInt(arguments, "drawOrder", 0, 1000)
                : null;
        final Boolean visible =
                arguments.containsKey("visible") ? McpToolArgParsers.requiredBoolean(arguments, "visible") : null;
        final Boolean locked =
                arguments.containsKey("locked") ? McpToolArgParsers.requiredBoolean(arguments, "locked") : null;
        final Map<String, Object> parent = arguments.containsKey("parent") && arguments.get("parent") != null
                ? copyObject(arguments.get("parent"), "parent")
                : null;
        final int parentIndex = McpToolArgParsers.optionalInt(arguments, "parentIndex", -1, -1, Integer.MAX_VALUE);
        final ColorComposition colorComposition = arguments.containsKey("colorComposition")
                ? parseColorComposition(arguments.get("colorComposition"))
                : null;
        final Color multiplyColor =
                arguments.containsKey("multiplyColor") ? parseColor(arguments.get("multiplyColor")) : null;
        final Color screenColor =
                arguments.containsKey("screenColor") ? parseColor(arguments.get("screenColor")) : null;
        final boolean hasUserData = arguments.containsKey("userData");
        final String userData = hasUserData ? parseNullableUserData(arguments.get("userData")) : null;
        final ArtPathLineAlignment lineAlignment =
                arguments.containsKey("lineAlignment") ? parseLineAlignment(arguments.get("lineAlignment")) : null;
        final Integer divNum = parseOptionalDivNum(arguments).orElse(null);
        if (opacity == null
                && drawOrder == null
                && visible == null
                && locked == null
                && parent == null
                && colorComposition == null
                && multiplyColor == null
                && screenColor == null
                && !hasUserData
                && lineAlignment == null
                && divNum == null) {
            throw new IllegalArgumentException(
                    "edit requires at least one of opacity, drawOrder, visible, locked, parent, "
                            + "colorComposition, multiplyColor, screenColor, userData, lineAlignment, or divNum");
        }
        final String parentKind =
                parent == null ? null : requiredString(parent, "kind").toLowerCase(Locale.ROOT);
        final String parentId = parent == null ? null : McpToolArgParsers.requiredBoundedString(parent, "id", 1, 256);
        if (parent != null) {
            only(parent, "kind", "id");
            if (!"part".equals(parentKind)
                    && !"warp_deformer".equals(parentKind)
                    && !"rotation_deformer".equals(parentKind)
                    && !"deformer".equals(parentKind)) {
                throw new IllegalArgumentException(
                        "parent.kind must be part, warp_deformer, rotation_deformer, or deformer");
            }
        }
        return mutate(arguments, "edit", requiredString(arguments, "id"), (model, value) -> {
            if (visible != null) value.setVisible(visible);
            if (locked != null) value.setLocked(locked);
            if (opacity != null) value.setOpacity(opacity);
            if (drawOrder != null) value.setDrawOrder(drawOrder);
            if (colorComposition != null) value.setColorComposition(colorComposition);
            if (multiplyColor != null) value.setMultiplyColor(multiplyColor);
            if (screenColor != null) value.setScreenColor(screenColor);
            if (hasUserData) value.setUserData(userData);
            if (lineAlignment != null) value.setLineAlignment(lineAlignment);
            if (divNum != null) value.setDivNum(divNum);
            if (parentKind != null) {
                if ("part".equals(parentKind)) {
                    final Part targetPart = model.parts().find(new PartId(parentId));
                    value.setParent(targetPart, parentIndex);
                } else {
                    final Deformer targetDeformer = model.deformers().find(new DeformerId(parentId));
                    value.setParent(targetDeformer, parentIndex);
                }
            }
        });
    }

    private Map<String, Object> createBrush(final Map<String, Object> arguments) {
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
        final Context beforeContext = context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String name = McpToolArgParsers.requiredBoundedString(arguments, "name", 1, 1024);
        final ArtPathBrushSpec spec = parseBrushSpec(arguments, Optional.of(name), false);
        final ArtPathBrushPreset created = beforeContext.artPaths().createBrush(spec);
        final Context afterContext = context();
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

    private Map<String, Object> updateBrush(final Map<String, Object> arguments) {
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
        final Context beforeContext = context();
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
        final Context afterContext = context();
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

    private Map<String, Object> deleteBrush(final Map<String, Object> arguments) {
        only(arguments, "operation", "brushGuid", "expectedState");
        final Context beforeContext = context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String brushGuid = McpToolArgParsers.requiredBoundedString(arguments, "brushGuid", 1, 256);
        final ArtPathBrushPreset existing = findBrush(beforeContext.artPaths(), brushGuid)
                .orElseThrow(() -> new NoSuchElementException("ArtPath brush not found: " + brushGuid));
        final Map<String, Object> before = brushPreset(existing);
        beforeContext.artPaths().removeBrush(brushGuid);
        final Context afterContext = context();
        return SUPPORT.writeSuccess(
                "delete_brush",
                "APPLIED",
                SUPPORT.target(BRUSH_TARGET_KIND, brushGuid),
                before,
                null,
                beforeContext,
                afterContext);
    }

    private Map<String, Object> setDefaultBrush(final Map<String, Object> arguments) {
        only(arguments, "operation", "width", "opacity", "color", "brushGuid", "expectedState");
        final boolean hasWidth = arguments.containsKey("width");
        final boolean hasOpacity = arguments.containsKey("opacity");
        final boolean hasColor = arguments.containsKey("color");
        final boolean hasBrushGuid = arguments.containsKey("brushGuid");
        if (!hasWidth && !hasOpacity && !hasColor && !hasBrushGuid) {
            throw new IllegalArgumentException(
                    "set_default_brush requires at least one of width, opacity, color, or brushGuid");
        }
        final Context beforeContext = context();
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
        final Context afterContext = context();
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

    static Optional<Integer> parseOptionalDivNum(final Map<String, Object> arguments) {
        if (!arguments.containsKey("divNum")) {
            return Optional.empty();
        }
        return Optional.of(McpToolArgParsers.requiredInt(arguments, "divNum", 1, 200));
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

    private Map<String, Object> delete(final Map<String, Object> arguments) {
        only(arguments, "operation", "id", "expectedState");
        final Context beforeContext = context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String id = requiredString(arguments, "id");
        final ArtPathId artPathId = new ArtPathId(id);
        final ArtPath value = beforeContext.artPaths().find(artPathId);
        final Map<String, Object> before = artPath(value);
        beforeContext.artPaths().remove(artPathId);
        final Context afterContext = context();
        return SUPPORT.writeSuccess("delete", "APPLIED", SUPPORT.target(id), before, null, beforeContext, afterContext);
    }

    private Map<String, Object> mutate(
            final Map<String, Object> arguments,
            final String operation,
            final String readbackId,
            final java.util.function.BiConsumer<CubismModel, ArtPath> mutation) {
        final Context beforeContext = context();
        SUPPORT.requireExpectedState(arguments.get("expectedState"), beforeContext);
        final String originalId = requiredString(arguments, "id");
        final ArtPath value = beforeContext.artPaths().find(new ArtPathId(originalId));
        final Map<String, Object> before = artPath(value);
        try {
            Objects.requireNonNull(mutation, "mutation").accept(beforeContext.model(), value);
        } catch (dev.turboism.sdk.permission.CubismPermissionException
                | SecurityException
                | IllegalArgumentException
                | UnsupportedOperationException
                | NoSuchElementException failure) {
            throw failure;
        } catch (IllegalStateException failure) {
            if (safeMessage(failure).toLowerCase(Locale.ROOT).contains("stale")) {
                throw failure;
            }
            return mutationFailure(operation, originalId, readbackId, before);
        } catch (RuntimeException failure) {
            return mutationFailure(operation, originalId, readbackId, before);
        }
        final Context afterContext = context();
        final Map<String, Object> after = artPath(afterContext.artPaths().find(new ArtPathId(readbackId)));
        final String outcome = before.equals(after) ? "NO_CHANGE" : "APPLIED";
        return SUPPORT.writeSuccess(
                operation, outcome, SUPPORT.target(originalId), before, after, beforeContext, afterContext);
    }

    private Map<String, Object> mutationFailure(
            final String operation,
            final String originalId,
            final String readbackId,
            final Map<String, Object> before) {
        try {
            final Context afterContext = context();
            final ArtPath current = findAfterFailure(afterContext.artPaths(), originalId, readbackId);
            final Map<String, Object> readback = artPath(current);
            final boolean restored = before.equals(readback);
            return SUPPORT.writeFailure(
                    operation,
                    restored ? "ROLLED_BACK" : "OUTCOME_UNKNOWN",
                    restored ? "WRITE_ROLLED_BACK" : "WRITE_FAILED",
                    restored
                            ? "The ArtPath write failed and restoration was verified"
                            : "The ArtPath write failed and restoration could not be verified",
                    SUPPORT.target(originalId),
                    SUPPORT.stateToken(afterContext));
        } catch (RuntimeException readbackFailure) {
            return SUPPORT.writeFailure(
                    operation,
                    "OUTCOME_UNKNOWN",
                    "WRITE_FAILED",
                    "The ArtPath write failed and the resulting state could not be read",
                    SUPPORT.target(originalId),
                    SUPPORT.safeStateToken(this::context));
        }
    }

    static ArtPath findAfterFailure(final ArtPaths artPaths, final String originalId, final String readbackId) {
        try {
            return artPaths.find(new ArtPathId(readbackId));
        } catch (NoSuchElementException absentAtReadbackId) {
            if (readbackId.equals(originalId)) throw absentAtReadbackId;
            return artPaths.find(new ArtPathId(originalId));
        }
    }

    private Context context() {
        final DocumentSnapshot document =
                cubism.activeModelDocument().orElseThrow(() -> new NoActiveModel("No active Cubism model document"));
        final ModelSnapshot modelSnapshot =
                cubism.activeModel().orElseThrow(() -> new NoActiveModel("No active Cubism model"));
        final CubismModel model = cubism.model().active();
        final ArtPaths artPaths = Objects.requireNonNull(model.artPaths(), "artPaths");
        final String providerVersion = artPaths.providerVersion()
                .filter(SUPPORTED_VERSIONS::contains)
                .orElseThrow(
                        () -> new UnsupportedOperationException("No exact-version Editor ArtPath provider is bound"));
        final HistorySnapshot history = Objects.requireNonNull(cubism.history().snapshot(), "history snapshot");
        return new Context(document, modelSnapshot, model, artPaths, providerVersion, history);
    }

    /** Projects an {@link ArtPath} snapshot into a validated {@link EditArtPathData} payload. */
    static EditArtPathData toEditData(final ArtPath value) {
        final ArtPath checked = Objects.requireNonNull(value, "artPath");
        return new EditArtPathData(
                checked.name(),
                checked.parentPartId(),
                checked.parentDeformerId(),
                checked.drawOrder(),
                checked.getOpacity(),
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
                .map(McpArtPathDomain::controlPoint)
                .toList();
        final List<String> clippingMaskIds =
                checked.clippingMaskIds().stream().map(ArtMeshId::value).toList();
        final List<Map<String, Object>> pointBindings =
                optionalAttribute(checked::pointBindings).orElse(List.of()).stream()
                        .map(McpArtPathDomain::pointBindingMap)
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
                entry("opacity", (float) data.opacity()),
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

    static String errorCode(final RuntimeException failure) {
        final String message = safeMessage(failure).toLowerCase(Locale.ROOT);
        if (message.contains("stale")) return "STALE_REFERENCE";
        if (failure instanceof IllegalStateException && message.contains("view context")) {
            return "VIEW_CONTEXT_UNAVAILABLE";
        }
        return "HOST_UNAVAILABLE";
    }

    record Context(
            DocumentSnapshot document,
            ModelSnapshot modelSnapshot,
            CubismModel model,
            ArtPaths artPaths,
            String providerVersion,
            HistorySnapshot history)
            implements McpArtPathGlueSupport.StateView {}
}
