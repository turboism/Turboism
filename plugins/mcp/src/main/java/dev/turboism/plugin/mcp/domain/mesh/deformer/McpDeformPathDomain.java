package dev.turboism.plugin.mcp.domain.mesh.deformer;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Exposes native Cubism Deform Path inspection, creation, removal, and curve deformation. */
public final class McpDeformPathDomain {

    /** Cross-package constant or field for inspect. */
    public static final String INSPECT = "turboism.authoring.deform_paths.inspect";
    /** Cross-package constant or field for apply. */
    public static final String APPLY = "turboism.authoring.deform_paths.apply";

    private static final String ACTION_CREATE = "create";
    private static final String ACTION_REMOVE = "remove";
    private static final String ACTION_DEFORM = "deform";
    private static final String ACTION_UPDATE_POINTS = "update_points";
    private static final String DEFAULT_BIND_METHOD = "LINE_AND_DIRECTION";
    private static final List<String> BIND_METHODS =
            List.of("DISTANCE_SIMPLE", "DISTANCE_AND_DIRECTION", "LINE_SIMPLE", "LINE_AND_DIRECTION");
    private static final List<String> TARGET_TYPES = List.of("ART_MESH", "WARP_DEFORMER");
    private static final float DEFAULT_LINE_WIDTH = 50.0f;
    private static final float DEFAULT_LINE_HARDNESS = 50.0f;
    private static final int DEFAULT_EDIT_LEVEL = 0;
    private static final int MIN_CURVE_POINTS = 2;
    private static final int MAX_CURVE_POINTS = 64;
    private static final double DEFAULT_STRENGTH = 1.0;

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpDeformPathDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param contextSupplier the context supplier
     */
    public McpDeformPathDomain(
            final CubismFacade cubism,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        inspectDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "deform_paths_inspect",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Inspects native Deform Path curves and control points on ArtMeshes or Warp Deformers."))),
                        execution,
                        this::inspect),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "deform_paths_apply",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Creates, updates, removes, or deforms ArtMesh or Warp Deformer keyforms using native Deform Paths."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> inspect(final Map<String, Object> arguments) {
        try {
            final Optional<DeformPathService.Target> target = parseOptionalTarget(arguments);
            final List<DeformPathService.KeyformCoordinate> coords = parseCoordinates(arguments.get("coordinates"));
            final DeformPathService.TargetInspection inspection =
                    cubism.deformPaths().inspectTarget(new DeformPathService.InspectRequest(target, coords));
            if (!inspection.available()) {
                return envelope(Map.of("ok", false, "availability", "UNAVAILABLE", "pathSets", List.of()));
            }
            final List<Map<String, Object>> sets =
                    new ArrayList<>(inspection.pathSets().size());
            for (DeformPathService.TargetPathSet set : inspection.pathSets()) {
                final List<Map<String, Object>> curves =
                        new ArrayList<>(set.curves().size());
                for (DeformPathService.Curve curve : set.curves()) {
                    curves.add(curvePayload(curve));
                }
                final Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("targetType", set.target().type().name());
                entry.put("targetId", set.target().id());
                if (set.target().type() == DeformPathService.TargetType.ART_MESH) {
                    entry.put("artMeshId", set.target().id());
                }
                entry.put("editLevel", set.editLevel());
                entry.put("maxBindCount", set.maxBindCount());
                entry.put("bindMethod", set.bindMethod());
                entry.put("curves", curves);
                sets.add(entry);
            }
            return envelope(Map.of("ok", true, "availability", "AVAILABLE", "pathSets", sets));
        } catch (CubismPermissionException denied) {
            return error("PERMISSION_DENIED", denied.getMessage());
        } catch (IllegalArgumentException | NoSuchElementException invalid) {
            return error("INVALID_ARGUMENT", invalid.getMessage());
        } catch (UnsupportedOperationException unavailable) {
            return error("UNAVAILABLE", unavailableMessage(unavailable));
        } catch (RuntimeException failure) {
            return error("OUTCOME_UNKNOWN", failure.getMessage());
        }
    }

    private Map<String, Object> apply(final Map<String, Object> arguments) {
        try {
            final String action = McpDomainSupport.text(arguments.get("action"), 32);
            final DeformPathService.Target target = parseRequiredTarget(arguments);
            return switch (action) {
                case ACTION_CREATE -> createPath(target, arguments);
                case ACTION_REMOVE -> removePath(target, arguments);
                case ACTION_DEFORM -> deformAlongPath(target, arguments);
                case ACTION_UPDATE_POINTS -> updatePathPoints(target, arguments);
                default -> error("INVALID_ARGUMENT", "action must be create, remove, deform, or update_points");
            };
        } catch (CubismPermissionException denied) {
            return error("PERMISSION_DENIED", denied.getMessage());
        } catch (IllegalArgumentException | NoSuchElementException invalid) {
            return error("INVALID_ARGUMENT", invalid.getMessage());
        } catch (UnsupportedOperationException unavailable) {
            return error("UNAVAILABLE", unavailableMessage(unavailable));
        } catch (RuntimeException failure) {
            return error("OUTCOME_UNKNOWN", failure.getMessage());
        }
    }

    private Map<String, Object> createPath(final DeformPathService.Target target, final Map<String, Object> args) {
        final List<Point2> points = parsePointList(args.get("points"));
        final boolean open = !Boolean.FALSE.equals(args.get("open"));
        final float lineWidth = args.get("lineWidth") instanceof Number n ? n.floatValue() : DEFAULT_LINE_WIDTH;
        final float hardness =
                args.get("lineHardnessPercent") instanceof Number n ? n.floatValue() : DEFAULT_LINE_HARDNESS;
        final int editLevel = args.get("editLevel") instanceof Number n ? n.intValue() : DEFAULT_EDIT_LEVEL;
        final String bindMethod =
                args.get("bindMethod") instanceof String text && !text.isBlank() ? text : DEFAULT_BIND_METHOD;
        final DeformPathService.TargetCreatedCurve created = cubism.deformPaths()
                .createTarget(new DeformPathService.TargetCreateRequest(
                        target, points, open, lineWidth, hardness, editLevel, bindMethod));
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", true);
        payload.put("action", ACTION_CREATE);
        putTargetFields(payload, created.target());
        payload.put("curveId", created.curveId());
        payload.put("points", pointsPayload(created.points()));
        return envelope(payload);
    }

    private Map<String, Object> removePath(final DeformPathService.Target target, final Map<String, Object> args) {
        final Optional<String> curveId =
                args.get("curveId") instanceof String text && !text.isBlank() ? Optional.of(text) : Optional.empty();
        final DeformPathService.TargetRemoveResult removed =
                cubism.deformPaths().removeTarget(target, curveId);
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", true);
        payload.put("action", ACTION_REMOVE);
        putTargetFields(payload, removed.target());
        payload.put("removedCurves", removed.removedCurves());
        payload.put("extensionRemoved", removed.extensionRemoved());
        return envelope(payload);
    }

    private Map<String, Object> updatePathPoints(
            final DeformPathService.Target target, final Map<String, Object> args) {
        final List<Point2> points = parsePointList(args.get("points"));
        final Optional<String> curveId =
                args.get("curveId") instanceof String text && !text.isBlank() ? Optional.of(text) : Optional.empty();
        final List<DeformPathService.KeyformCoordinate> coords = parseCoordinates(args.get("coordinates"));
        final boolean propagateDeformation = Boolean.TRUE.equals(args.get("propagateDeformation"));
        final DeformPathService.TargetUpdatedCurve updated = cubism.deformPaths()
                .updateTargetPoints(new DeformPathService.TargetUpdatePointsRequest(
                        target, curveId, points, coords, propagateDeformation));
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", true);
        payload.put("action", ACTION_UPDATE_POINTS);
        putTargetFields(payload, updated.target());
        payload.put("curveId", updated.curveId());
        payload.put("points", pointsPayload(updated.points()));
        payload.put("propagatedDeformation", propagateDeformation);
        payload.put("deformedPointCount", updated.affectedVertexCount());
        return envelope(payload);
    }

    private Map<String, Object> deformAlongPath(final DeformPathService.Target target, final Map<String, Object> args) {
        final List<DeformPathService.KeyformCoordinate> coords = parseCoordinates(args.get("coordinates"));
        final DeformPathService.TargetInspection inspection =
                cubism.deformPaths().inspectTarget(new DeformPathService.InspectRequest(Optional.of(target), coords));
        if (!inspection.available()) {
            return error("UNAVAILABLE", "The active host has no available native Deform Path provider");
        }
        final DeformPathService.TargetPathSet pathSet = inspection.pathSets().stream()
                .filter(set -> target.equals(set.target()))
                .findFirst()
                .orElseThrow(
                        () -> new NoSuchElementException(target.type().name() + " has no Deform Path: " + target.id()));
        final DeformPathService.Curve curve = selectCurve(pathSet, args.get("curveId"));
        final List<Point2> restPoints =
                curve.points().stream().map(pt -> new Point2(pt.x(), pt.y())).toList();
        final List<Point2> rawTargets = resolveTargetPoints(restPoints, args);
        final double strength = args.get("strength") instanceof Number n ? n.doubleValue() : DEFAULT_STRENGTH;
        if (!Double.isFinite(strength) || strength < 0.0 || strength > 2.0) {
            throw new IllegalArgumentException("strength must be finite and within [0, 2]");
        }
        final List<Point2> finalPoints = applyStrength(restPoints, rawTargets, strength);

        final DeformPathService.TargetUpdatedCurve updated = cubism.deformPaths()
                .updateTargetPoints(new DeformPathService.TargetUpdatePointsRequest(
                        target, Optional.of(curve.id()), finalPoints, coords, true));

        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", true);
        payload.put("action", ACTION_DEFORM);
        putTargetFields(payload, updated.target());
        payload.put("curveId", updated.curveId());
        payload.put("points", pointsPayload(updated.points()));
        payload.put("propagatedDeformation", true);
        payload.put("deformedPointCount", updated.affectedVertexCount());
        payload.put("vertexCount", updated.affectedVertexCount());
        return envelope(payload);
    }

    private static List<Point2> applyStrength(
            final List<Point2> restPoints, final List<Point2> targetPoints, final double strength) {
        if (Math.abs(strength - 1.0) <= 1e-6) {
            return targetPoints;
        }
        final List<Point2> out = new ArrayList<>(restPoints.size());
        for (int i = 0; i < restPoints.size(); i++) {
            final Point2 rest = restPoints.get(i);
            final Point2 target = targetPoints.get(i);
            final float x = (float) (rest.x() + (target.x() - rest.x()) * strength);
            final float y = (float) (rest.y() + (target.y() - rest.y()) * strength);
            out.add(new Point2(x, y));
        }
        return List.copyOf(out);
    }

    private static void putTargetFields(final Map<String, Object> payload, final DeformPathService.Target target) {
        payload.put("targetType", target.type().name());
        payload.put("targetId", target.id());
        if (target.type() == DeformPathService.TargetType.ART_MESH) {
            payload.put("artMeshId", target.id());
        }
    }

    private static Optional<DeformPathService.Target> parseOptionalTarget(final Map<String, Object> arguments) {
        final String targetId = optionalText(arguments.get("targetId"));
        final String artMeshId = optionalText(arguments.get("artMeshId"));
        final String rawType = optionalText(arguments.get("targetType"));
        if (targetId == null && artMeshId == null) {
            if (rawType != null) {
                throw new IllegalArgumentException("targetType requires targetId");
            }
            return Optional.empty();
        }
        return Optional.of(buildTarget(rawType, targetId, artMeshId));
    }

    private static DeformPathService.Target parseRequiredTarget(final Map<String, Object> arguments) {
        final String targetId = optionalText(arguments.get("targetId"));
        final String artMeshId = optionalText(arguments.get("artMeshId"));
        final String rawType = optionalText(arguments.get("targetType"));
        if (targetId == null && artMeshId == null) {
            throw new IllegalArgumentException("targetId or artMeshId is required");
        }
        return buildTarget(rawType, targetId, artMeshId);
    }

    private static DeformPathService.Target buildTarget(
            final String rawType, final String targetId, final String artMeshId) {
        if (targetId != null && artMeshId != null && !targetId.equals(artMeshId)) {
            throw new IllegalArgumentException("targetId and artMeshId must match when both are provided");
        }
        final DeformPathService.TargetType type = parseTargetType(rawType);
        if (artMeshId != null && type == DeformPathService.TargetType.WARP_DEFORMER) {
            throw new IllegalArgumentException(
                    "artMeshId cannot be combined with targetType WARP_DEFORMER; use targetId");
        }
        final String id = targetId != null ? targetId : artMeshId;
        return new DeformPathService.Target(type, McpDomainSupport.text(id, 4096));
    }

    private static DeformPathService.TargetType parseTargetType(final String rawType) {
        if (rawType == null) {
            return DeformPathService.TargetType.ART_MESH;
        }
        return switch (rawType.trim().toUpperCase(Locale.ROOT)) {
            case "ART_MESH", "ARTMESH" -> DeformPathService.TargetType.ART_MESH;
            case "WARP_DEFORMER", "WARPDEFORMER" -> DeformPathService.TargetType.WARP_DEFORMER;
            default -> throw new IllegalArgumentException("targetType must be ART_MESH or WARP_DEFORMER: " + rawType);
        };
    }

    private static String optionalText(final Object raw) {
        if (raw instanceof String text && !text.isBlank()) {
            return text.trim();
        }
        return null;
    }

    private static DeformPathService.Curve selectCurve(
            final DeformPathService.TargetPathSet pathSet, final Object rawCurveId) {
        if (pathSet.curves().isEmpty()) {
            throw new NoSuchElementException(pathSet.target().type().name() + " has no Deform Path curves: "
                    + pathSet.target().id());
        }
        if (rawCurveId instanceof String id && !id.isBlank()) {
            return pathSet.curves().stream()
                    .filter(c -> id.equals(c.id()))
                    .findFirst()
                    .orElseThrow(() -> new NoSuchElementException("Deform Path curveId not found: " + id));
        }
        if (pathSet.curves().size() == 1) {
            return pathSet.curves().get(0);
        }
        throw new IllegalArgumentException("Target has multiple Deform Path curves; specify curveId explicitly");
    }

    private static List<Point2> resolveTargetPoints(final List<Point2> restPoints, final Map<String, Object> args) {
        final boolean hasTargets = args.containsKey("targetPoints");
        final boolean hasDeltas = args.containsKey("pointDeltas");
        if (hasTargets == hasDeltas) {
            throw new IllegalArgumentException("deform requires exactly one of targetPoints or pointDeltas");
        }
        if (hasTargets) {
            final List<Point2> targets = parsePointList(args.get("targetPoints"));
            if (targets.size() != restPoints.size()) {
                throw new IllegalArgumentException("targetPoints length must match curve control point count "
                        + restPoints.size() + " (got " + targets.size() + ")");
            }
            return targets;
        }
        final List<Point2> out = new ArrayList<>(restPoints);
        if (!(args.get("pointDeltas") instanceof List<?> rawList) || rawList.isEmpty()) {
            throw new IllegalArgumentException("pointDeltas must be a non-empty array");
        }
        for (Object raw : rawList) {
            if (!(raw instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("pointDeltas entries must be objects");
            }
            if (!(map.get("index") instanceof Number idxNum)) {
                throw new IllegalArgumentException("pointDeltas entry requires numeric index");
            }
            final int index = idxNum.intValue();
            if (index < 0 || index >= out.size()) {
                throw new IllegalArgumentException("pointDeltas index out of bounds: " + index);
            }
            final float dx = map.get("dx") instanceof Number n ? n.floatValue() : 0.0f;
            final float dy = map.get("dy") instanceof Number n ? n.floatValue() : 0.0f;
            if (!Float.isFinite(dx) || !Float.isFinite(dy)) {
                throw new IllegalArgumentException("pointDeltas dx and dy must be finite");
            }
            final Point2 existing = out.get(index);
            out.set(index, new Point2(existing.x() + dx, existing.y() + dy));
        }
        return List.copyOf(out);
    }

    private static List<Point2> parsePointList(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() < MIN_CURVE_POINTS || list.size() > MAX_CURVE_POINTS) {
            throw new IllegalArgumentException(
                    "points must contain between " + MIN_CURVE_POINTS + " and " + MAX_CURVE_POINTS + " {x, y} objects");
        }
        final List<Point2> points = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)
                    || !(map.get("x") instanceof Number nx)
                    || !(map.get("y") instanceof Number ny)) {
                throw new IllegalArgumentException("Each point must have finite numeric x and y");
            }
            final float x = nx.floatValue();
            final float y = ny.floatValue();
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                throw new IllegalArgumentException("Point coordinates must be finite");
            }
            points.add(new Point2(x, y));
        }
        return List.copyOf(points);
    }

    private static List<DeformPathService.KeyformCoordinate> parseCoordinates(final Object rawCoords) {
        if (rawCoords == null) {
            return List.of();
        }
        final List<DeformPathService.KeyformCoordinate> resolved = new ArrayList<>();
        if (rawCoords instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                final String key = String.valueOf(entry.getKey()).trim();
                if (key.isEmpty()) {
                    throw new IllegalArgumentException("coordinate parameter key must not be blank");
                }
                if (!(entry.getValue() instanceof Number n)) {
                    throw new IllegalArgumentException("coordinate value must be numeric for parameter: " + key);
                }
                resolved.add(new DeformPathService.KeyformCoordinate(key, n.floatValue()));
            }
            return List.copyOf(resolved);
        }
        if (rawCoords instanceof List<?> list) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> map)) {
                    throw new IllegalArgumentException("coordinates list entries must be objects");
                }
                final String key = map.get("parameterGuid") instanceof String g && !g.isBlank()
                        ? g.trim()
                        : (map.get("parameterId") instanceof String id && !id.isBlank() ? id.trim() : null);
                if (key == null) {
                    throw new IllegalArgumentException("coordinate entry requires parameterId or parameterGuid");
                }
                if (!(map.get("value") instanceof Number n)) {
                    throw new IllegalArgumentException("coordinate entry requires numeric value");
                }
                resolved.add(new DeformPathService.KeyformCoordinate(key, n.floatValue()));
            }
            return List.copyOf(resolved);
        }
        throw new IllegalArgumentException("coordinates must be an object or array of coordinate entries");
    }

    private static String unavailableMessage(final UnsupportedOperationException unavailable) {
        final String message = unavailable.getMessage();
        return message != null && !message.isBlank()
                ? message
                : "The active host has no available native Deform Path provider";
    }

    private static Map<String, Object> curvePayload(final DeformPathService.Curve curve) {
        return linked(
                entry("curveId", curve.id()),
                entry("open", curve.open()),
                entry("lineWidth", curve.lineWidth()),
                entry("lineHardnessPercent", curve.lineHardnessPercent()),
                entry("points", pointsPayload(curve.points())));
    }

    private static List<Map<String, Object>> pointsPayload(final List<DeformPathService.ControlPoint> points) {
        final List<Map<String, Object>> out = new ArrayList<>(points.size());
        for (DeformPathService.ControlPoint pt : points) {
            out.add(linked(entry("id", pt.id()), entry("x", pt.x()), entry("y", pt.y()), entry("corner", pt.corner())));
        }
        return out;
    }

    private static Map<String, Object> error(final String code, final String message) {
        return envelope(Map.of(
                "ok",
                false,
                "error",
                Map.of("code", code, "message", message == null || message.isBlank() ? code : message)));
    }

    private static Map<String, Object> coordinatesSchema() {
        final Map<String, Object> coordItem = object(
                properties(
                        entry("parameterGuid", text(4096)),
                        entry("parameterId", text(4096)),
                        entry("value", Map.of("type", "number"))),
                List.of("value"));
        return Map.of(
                "oneOf",
                List.of(
                        nonEmptyBoundedArray(coordItem, 64),
                        Map.of("type", "object", "additionalProperties", Map.of("type", "number"))));
    }

    private static Map<String, Object> inspectDefinition() {
        final Map<String, Object> pointOut = object(
                properties(
                        entry("id", stringSchema()),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("corner", booleanSchema())),
                List.of("id", "x", "y", "corner"));
        final Map<String, Object> curveOut = object(
                properties(
                        entry("curveId", stringSchema()),
                        entry("open", booleanSchema()),
                        entry("lineWidth", numberSchema()),
                        entry("lineHardnessPercent", numberSchema()),
                        entry("points", array(pointOut))),
                List.of("curveId", "open", "lineWidth", "lineHardnessPercent", "points"));
        final Map<String, Object> pathSetOut = object(
                properties(
                        entry("targetType", enumSchema(TARGET_TYPES)),
                        entry("targetId", stringSchema()),
                        entry("artMeshId", stringSchema()),
                        entry("editLevel", nonNegativeInteger()),
                        entry("maxBindCount", nonNegativeInteger()),
                        entry("bindMethod", stringSchema()),
                        entry("curves", array(curveOut))),
                List.of("targetType", "targetId", "editLevel", "maxBindCount", "bindMethod", "curves"));
        final Map<String, Object> inspectOk = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("availability", enumSchema(List.of("AVAILABLE", "UNAVAILABLE"))),
                        entry("pathSets", array(pathSetOut))),
                List.of("ok", "availability", "pathSets"));
        final Map<String, Object> inspectErr = object(
                properties(
                        entry("ok", constant(false)),
                        entry(
                                "error",
                                object(
                                        properties(entry("code", stringSchema()), entry("message", stringSchema())),
                                        List.of("code", "message")))),
                List.of("ok", "error"));
        return linked(
                entry("name", INSPECT),
                entry("title", "Inspect native Deform Paths"),
                entry(
                        "description",
                        "Lists native Cubism Deform Path curves and control points on one ArtMesh/Warp Deformer or across the active model, optionally at a specified keyform."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry("targetType", enumSchema(TARGET_TYPES)),
                                        entry("targetId", text(4096)),
                                        entry("artMeshId", text(4096)),
                                        entry("coordinates", coordinatesSchema())),
                                List.of())),
                entry("outputSchema", oneOf(inspectOk, inspectErr)),
                entry("annotations", Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true)));
    }

    private static Map<String, Object> applyDefinition() {
        final Map<String, Object> pointSchema = object(
                properties(entry("x", Map.of("type", "number")), entry("y", Map.of("type", "number"))),
                List.of("x", "y"));
        final Map<String, Object> deltaSchema = object(
                properties(
                        entry("index", Map.of("type", "integer", "minimum", 0, "maximum", MAX_CURVE_POINTS - 1)),
                        entry("dx", Map.of("type", "number")),
                        entry("dy", Map.of("type", "number"))),
                List.of("index"));
        final Map<String, Object> inputSchema = object(
                properties(
                        entry(
                                "action",
                                enumSchema(List.of(ACTION_CREATE, ACTION_REMOVE, ACTION_DEFORM, ACTION_UPDATE_POINTS))),
                        entry("targetType", enumSchema(TARGET_TYPES)),
                        entry("targetId", text(4096)),
                        entry("artMeshId", text(4096)),
                        entry("points", boundedArray(pointSchema, MIN_CURVE_POINTS, MAX_CURVE_POINTS)),
                        entry("open", Map.of("type", "boolean")),
                        entry("lineWidth", Map.of("type", "number", "minimum", 0, "maximum", 10000)),
                        entry("lineHardnessPercent", Map.of("type", "number", "minimum", 0, "maximum", 100)),
                        entry("editLevel", Map.of("type", "integer", "minimum", 0, "maximum", 5)),
                        entry("bindMethod", enumSchema(BIND_METHODS)),
                        entry("curveId", text(4096)),
                        entry("coordinates", coordinatesSchema()),
                        entry("propagateDeformation", Map.of("type", "boolean")),
                        entry("targetPoints", boundedArray(pointSchema, MIN_CURVE_POINTS, MAX_CURVE_POINTS)),
                        entry("pointDeltas", nonEmptyBoundedArray(deltaSchema, MAX_CURVE_POINTS)),
                        entry("strength", Map.of("type", "number", "minimum", 0, "maximum", 2))),
                List.of("action"));
        final Map<String, Object> pointOut = object(
                properties(
                        entry("id", stringSchema()),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("corner", booleanSchema())),
                List.of("id", "x", "y", "corner"));
        final Map<String, Object> createOk = object(
                properties(
                        entry("ok", constant(true)),
                        entry("action", constant(ACTION_CREATE)),
                        entry("targetType", enumSchema(TARGET_TYPES)),
                        entry("targetId", stringSchema()),
                        entry("artMeshId", stringSchema()),
                        entry("curveId", stringSchema()),
                        entry("points", array(pointOut))),
                List.of("ok", "action", "targetType", "targetId", "curveId", "points"));
        final Map<String, Object> removeOk = object(
                properties(
                        entry("ok", constant(true)),
                        entry("action", constant(ACTION_REMOVE)),
                        entry("targetType", enumSchema(TARGET_TYPES)),
                        entry("targetId", stringSchema()),
                        entry("artMeshId", stringSchema()),
                        entry("removedCurves", nonNegativeInteger()),
                        entry("extensionRemoved", booleanSchema())),
                List.of("ok", "action", "targetType", "targetId", "removedCurves", "extensionRemoved"));
        final Map<String, Object> updateOk = object(
                properties(
                        entry("ok", constant(true)),
                        entry("action", constant(ACTION_UPDATE_POINTS)),
                        entry("targetType", enumSchema(TARGET_TYPES)),
                        entry("targetId", stringSchema()),
                        entry("artMeshId", stringSchema()),
                        entry("curveId", stringSchema()),
                        entry("points", array(pointOut)),
                        entry("propagatedDeformation", booleanSchema()),
                        entry("deformedPointCount", nonNegativeInteger())),
                List.of(
                        "ok",
                        "action",
                        "targetType",
                        "targetId",
                        "curveId",
                        "points",
                        "propagatedDeformation",
                        "deformedPointCount"));
        final Map<String, Object> deformOk = object(
                properties(
                        entry("ok", constant(true)),
                        entry("action", constant(ACTION_DEFORM)),
                        entry("targetType", enumSchema(TARGET_TYPES)),
                        entry("targetId", stringSchema()),
                        entry("artMeshId", stringSchema()),
                        entry("curveId", stringSchema()),
                        entry("points", array(pointOut)),
                        entry("propagatedDeformation", booleanSchema()),
                        entry("deformedPointCount", nonNegativeInteger()),
                        entry("vertexCount", nonNegativeInteger())),
                List.of(
                        "ok",
                        "action",
                        "targetType",
                        "targetId",
                        "curveId",
                        "points",
                        "propagatedDeformation",
                        "deformedPointCount",
                        "vertexCount"));
        final Map<String, Object> applyErr = object(
                properties(
                        entry("ok", constant(false)),
                        entry(
                                "error",
                                object(
                                        properties(entry("code", stringSchema()), entry("message", stringSchema())),
                                        List.of("code", "message")))),
                List.of("ok", "error"));
        return linked(
                entry("name", APPLY),
                entry("title", "Create, update, remove, or deform via native Deform Paths"),
                entry(
                        "description",
                        "Creates, updates, or removes native Cubism Deform Path curves on an ArtMesh or Warp Deformer, or deforms a target keyform natively along an existing Deform Path using targetPoints or pointDeltas."),
                entry("inputSchema", inputSchema),
                entry("outputSchema", oneOf(createOk, removeOk, updateOk, deformOk, applyErr)),
                entry("annotations", Map.of("readOnlyHint", false, "destructiveHint", true, "idempotentHint", false)));
    }

    private static Map<String, Object> boundedArray(
            final Map<String, Object> itemSchema, final int minItems, final int maxItems) {
        return linked(
                entry("type", "array"),
                entry("minItems", minItems),
                entry("maxItems", maxItems),
                entry("items", itemSchema));
    }
}
