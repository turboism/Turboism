package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Exposes native Cubism Deform Path inspection, creation, removal, and curve deformation. */
final class McpDeformPathDomain {

    static final String INSPECT = "turboism.authoring.deform_paths.inspect";
    static final String APPLY = "turboism.authoring.deform_paths.apply";

    private static final String ACTION_CREATE = "create";
    private static final String ACTION_REMOVE = "remove";
    private static final String ACTION_DEFORM = "deform";
    private static final String ACTION_UPDATE_POINTS = "update_points";
    private static final String DEFAULT_BIND_METHOD = "LINE_AND_DIRECTION";
    private static final List<String> BIND_METHODS =
            List.of("DISTANCE_SIMPLE", "DISTANCE_AND_DIRECTION", "LINE_SIMPLE", "LINE_AND_DIRECTION");
    private static final float DEFAULT_LINE_WIDTH = 50.0f;
    private static final float DEFAULT_LINE_HARDNESS = 50.0f;
    private static final int DEFAULT_EDIT_LEVEL = 0;
    private static final int MIN_CURVE_POINTS = 2;
    private static final int MAX_CURVE_POINTS = 64;
    private static final double DEFAULT_STRENGTH = 1.0;
    private static final float COORD_EPSILON = 1e-4f;

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    McpDeformPathDomain(
            final CubismFacade cubism,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    McpToolCatalog tools() {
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
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "deform_paths_inspect",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Inspects native Deform Path curves and control points on ArtMeshes."))),
                        execution,
                        this::inspect),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "deform_paths_apply",
                                        McpOperationEffect.TRANSACTION_CONTROL,
                                        false,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        versions,
                                        "Creates, removes, or deforms ArtMesh keyforms using native Deform Paths."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> inspect(final Map<String, Object> arguments) {
        try {
            final Optional<String> artMeshId = arguments.get("artMeshId") instanceof String text && !text.isBlank()
                    ? Optional.of(text)
                    : Optional.empty();
            final DeformPathService.Inspection inspection = cubism.deformPaths().inspect(artMeshId);
            if (!inspection.available()) {
                return envelope(Map.of("ok", false, "availability", "UNAVAILABLE", "pathSets", List.of()));
            }
            final List<Map<String, Object>> sets =
                    new ArrayList<>(inspection.pathSets().size());
            for (DeformPathService.PathSet set : inspection.pathSets()) {
                final List<Map<String, Object>> curves =
                        new ArrayList<>(set.curves().size());
                for (DeformPathService.Curve curve : set.curves()) {
                    curves.add(curvePayload(curve));
                }
                sets.add(linked(
                        entry("artMeshId", set.artMeshId()),
                        entry("editLevel", set.editLevel()),
                        entry("maxBindCount", set.maxBindCount()),
                        entry("bindMethod", set.bindMethod()),
                        entry("curves", curves)));
            }
            return envelope(Map.of("ok", true, "availability", "AVAILABLE", "pathSets", sets));
        } catch (CubismPermissionException denied) {
            return error("PERMISSION_DENIED", denied.getMessage());
        } catch (IllegalArgumentException | NoSuchElementException invalid) {
            return error("INVALID_ARGUMENT", invalid.getMessage());
        } catch (RuntimeException failure) {
            return error("OUTCOME_UNKNOWN", failure.getMessage());
        }
    }

    private Map<String, Object> apply(final Map<String, Object> arguments) {
        try {
            final String action = McpDomainSupport.text(arguments.get("action"), 32);
            final String artMeshId = McpDomainSupport.text(arguments.get("artMeshId"), 4096);
            return switch (action) {
                case ACTION_CREATE -> createPath(artMeshId, arguments);
                case ACTION_REMOVE -> removePath(artMeshId, arguments);
                case ACTION_DEFORM -> deformAlongPath(artMeshId, arguments);
                case ACTION_UPDATE_POINTS -> updatePathPoints(artMeshId, arguments);
                default -> error("INVALID_ARGUMENT", "action must be create, remove, deform, or update_points");
            };
        } catch (CubismPermissionException denied) {
            return error("PERMISSION_DENIED", denied.getMessage());
        } catch (IllegalArgumentException | NoSuchElementException invalid) {
            return error("INVALID_ARGUMENT", invalid.getMessage());
        } catch (UnsupportedOperationException unavailable) {
            return error("UNAVAILABLE", "The active host has no available native Deform Path provider");
        } catch (RuntimeException failure) {
            return error("OUTCOME_UNKNOWN", failure.getMessage());
        }
    }

    private Map<String, Object> createPath(final String artMeshId, final Map<String, Object> args) {
        final List<Point2> points = parsePointList(args.get("points"));
        final boolean open = !Boolean.FALSE.equals(args.get("open"));
        final float lineWidth = args.get("lineWidth") instanceof Number n ? n.floatValue() : DEFAULT_LINE_WIDTH;
        final float hardness =
                args.get("lineHardnessPercent") instanceof Number n ? n.floatValue() : DEFAULT_LINE_HARDNESS;
        final int editLevel = args.get("editLevel") instanceof Number n ? n.intValue() : DEFAULT_EDIT_LEVEL;
        final String bindMethod =
                args.get("bindMethod") instanceof String text && !text.isBlank() ? text : DEFAULT_BIND_METHOD;
        final DeformPathService.CreatedCurve created = cubism.deformPaths()
                .create(new DeformPathService.CreateRequest(
                        artMeshId, points, open, lineWidth, hardness, editLevel, bindMethod));
        return envelope(linked(
                entry("ok", true),
                entry("action", ACTION_CREATE),
                entry("artMeshId", created.artMeshId()),
                entry("curveId", created.curveId()),
                entry("points", pointsPayload(created.points()))));
    }

    private Map<String, Object> removePath(final String artMeshId, final Map<String, Object> args) {
        final Optional<String> curveId =
                args.get("curveId") instanceof String text && !text.isBlank() ? Optional.of(text) : Optional.empty();
        final DeformPathService.RemoveResult removed = cubism.deformPaths().remove(artMeshId, curveId);
        return envelope(linked(
                entry("ok", true),
                entry("action", ACTION_REMOVE),
                entry("artMeshId", removed.artMeshId()),
                entry("removedCurves", removed.removedCurves()),
                entry("extensionRemoved", removed.extensionRemoved())));
    }

    private Map<String, Object> updatePathPoints(final String artMeshId, final Map<String, Object> args) {
        final List<Point2> points = parsePointList(args.get("points"));
        final Optional<String> curveId =
                args.get("curveId") instanceof String text && !text.isBlank() ? Optional.of(text) : Optional.empty();
        final DeformPathService.UpdatedCurve updated = cubism.deformPaths()
                .updatePoints(new DeformPathService.UpdatePointsRequest(artMeshId, curveId, points));
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", true);
        payload.put("action", ACTION_UPDATE_POINTS);
        payload.put("artMeshId", updated.artMeshId());
        payload.put("curveId", updated.curveId());
        payload.put("points", pointsPayload(updated.points()));
        return envelope(payload);
    }

    private Map<String, Object> deformAlongPath(final String artMeshId, final Map<String, Object> args) {
        final DeformPathService.Inspection inspection = cubism.deformPaths().inspect(Optional.of(artMeshId));
        if (!inspection.available()) {
            return error("UNAVAILABLE", "The active host has no available native Deform Path provider");
        }
        final DeformPathService.PathSet pathSet = inspection.pathSets().stream()
                .filter(set -> artMeshId.equals(set.artMeshId()))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("ArtMesh has no Deform Path: " + artMeshId));
        final DeformPathService.Curve curve = selectCurve(pathSet, args.get("curveId"));
        final List<Point2> restPoints =
                curve.points().stream().map(pt -> new Point2(pt.x(), pt.y())).toList();
        final List<Point2> targetPoints = resolveTargetPoints(restPoints, args);
        final double strength = args.get("strength") instanceof Number n ? n.doubleValue() : DEFAULT_STRENGTH;
        final boolean fromDefault = !Boolean.FALSE.equals(args.get("fromDefault"));
        final boolean rotateWithTangent = !pathSet.bindMethod().endsWith("_SIMPLE");
        final float lineWidth = args.get("lineWidth") instanceof Number n ? n.floatValue() : curve.lineWidth();
        final float hardness =
                args.get("lineHardnessPercent") instanceof Number n ? n.floatValue() : curve.lineHardnessPercent();

        final McpStoredAuthoringDomain.Context active = contextSupplier.get();
        final CubismModel model = active.model();
        final Drawable mesh = model.drawables().find(new ArtMeshId(artMeshId));
        final ArtMeshAuthoringSnapshot snap = mesh.authoringSnapshot();
        final Map<String, Float> coords = resolveCoordinates(snap, args.get("coordinates"));
        final ArtMeshAuthoringSnapshot.Cell targetCell = findCell(snap, coords);
        final ArtMeshAuthoringSnapshot.Form currentForm = snap.forms().stream()
                .filter(f -> f.formGuid().equals(targetCell.formGuid()))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("ArtMesh form not found: " + targetCell.formGuid()));
        final List<Point2> baseVertices =
                fromDefault ? findDefaultVertices(snap, currentForm) : currentForm.positions();
        final List<Point2> deformed = McpDeformPathMath.deform(
                baseVertices, restPoints, targetPoints, curve.open(), lineWidth, hardness, rotateWithTangent, strength);

        final var txResult = cubism.authoringTransactions()
                .execute(AuthoringTransactionOptions.of("MCP Deform Path"), () -> {
                    mesh.setOrdinaryKeyformPositions(
                            snap,
                            List.of(new ArtMeshKeyformPositions(
                                    targetCell.coordinates(), targetCell.formGuid(), deformed)));
                    return Boolean.TRUE;
                });
        if (!txResult.successful()) {
            return error(
                    "OUTCOME_UNKNOWN",
                    "Deform Path transaction outcome: " + txResult.outcome().name());
        }
        return envelope(linked(
                entry("ok", true),
                entry("action", ACTION_DEFORM),
                entry("artMeshId", artMeshId),
                entry("curveId", curve.id()),
                entry("formGuid", targetCell.formGuid()),
                entry("vertexCount", deformed.size())));
    }

    private static DeformPathService.Curve selectCurve(
            final DeformPathService.PathSet pathSet, final Object rawCurveId) {
        if (pathSet.curves().isEmpty()) {
            throw new NoSuchElementException("ArtMesh has no Deform Path curves: " + pathSet.artMeshId());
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
        throw new IllegalArgumentException("ArtMesh has multiple Deform Path curves; specify curveId explicitly");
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
            final int index = ((Number) map.get("index")).intValue();
            if (index < 0 || index >= out.size()) {
                throw new IllegalArgumentException("pointDeltas index out of bounds: " + index);
            }
            final float dx = map.get("dx") instanceof Number n ? n.floatValue() : 0.0f;
            final float dy = map.get("dy") instanceof Number n ? n.floatValue() : 0.0f;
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

    private static Map<String, Float> resolveCoordinates(final ArtMeshAuthoringSnapshot snap, final Object rawCoords) {
        final Map<String, Float> resolved = new LinkedHashMap<>();
        if (rawCoords instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                final String key = String.valueOf(entry.getKey());
                final float val = ((Number) entry.getValue()).floatValue();
                final String guid = resolveParameterGuid(snap, key);
                resolved.put(guid, val);
            }
            return resolved;
        }
        if (rawCoords instanceof List<?> list) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> map)) continue;
                final String key = map.get("parameterGuid") instanceof String g && !g.isBlank()
                        ? g
                        : String.valueOf(map.get("parameterId"));
                final float val = ((Number) map.get("value")).floatValue();
                resolved.put(resolveParameterGuid(snap, key), val);
            }
            return resolved;
        }
        return resolved;
    }

    private static String resolveParameterGuid(final ArtMeshAuthoringSnapshot snap, final String idOrGuid) {
        for (var axis : snap.axes()) {
            if (axis.parameterGuid().equals(idOrGuid)
                    || axis.parameterId().value().equals(idOrGuid)) {
                return axis.parameterGuid();
            }
        }
        throw new IllegalArgumentException("Parameter is not bound to ArtMesh: " + idOrGuid);
    }

    private static ArtMeshAuthoringSnapshot.Cell findCell(
            final ArtMeshAuthoringSnapshot snap, final Map<String, Float> coords) {
        for (ArtMeshAuthoringSnapshot.Cell cell : snap.cells()) {
            if (matchesCoordinates(cell, coords, snap)) return cell;
        }
        throw new NoSuchElementException("No ArtMesh keyform matches coordinates " + coords);
    }

    private static boolean matchesCoordinates(
            final ArtMeshAuthoringSnapshot.Cell cell,
            final Map<String, Float> target,
            final ArtMeshAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (var axis : snap.axes()) {
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        for (var coord : cell.coordinates()) {
            final float expected =
                    target.getOrDefault(coord.parameterGuid(), defaults.getOrDefault(coord.parameterGuid(), 0.0f));
            if (Math.abs(coord.value() - expected) > COORD_EPSILON) return false;
        }
        return true;
    }

    private static List<Point2> findDefaultVertices(
            final ArtMeshAuthoringSnapshot snap, final ArtMeshAuthoringSnapshot.Form fallback) {
        for (ArtMeshAuthoringSnapshot.Cell cell : snap.cells()) {
            if (matchesCoordinates(cell, Map.of(), snap)) {
                return snap.forms().stream()
                        .filter(f -> f.formGuid().equals(cell.formGuid()))
                        .map(ArtMeshAuthoringSnapshot.Form::positions)
                        .findFirst()
                        .orElse(fallback.positions());
            }
        }
        return fallback.positions();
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
                        entry("artMeshId", stringSchema()),
                        entry("editLevel", nonNegativeInteger()),
                        entry("maxBindCount", nonNegativeInteger()),
                        entry("bindMethod", stringSchema()),
                        entry("curves", array(curveOut))),
                List.of("artMeshId", "editLevel", "maxBindCount", "bindMethod", "curves"));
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
                        "Lists native Cubism Deform Path curves and control points on one ArtMesh or across the active model."),
                entry("inputSchema", object(properties(entry("artMeshId", text(4096))), List.of())),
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
        final Map<String, Object> coordItem = object(
                properties(
                        entry("parameterGuid", text(4096)),
                        entry("parameterId", text(4096)),
                        entry("value", Map.of("type", "number"))),
                List.of("value"));
        final Map<String, Object> coordinates = Map.of(
                "oneOf",
                List.of(
                        nonEmptyBoundedArray(coordItem, 64),
                        Map.of("type", "object", "additionalProperties", Map.of("type", "number"))));
        final Map<String, Object> inputSchema = object(
                properties(
                        entry(
                                "action",
                                enumSchema(List.of(ACTION_CREATE, ACTION_REMOVE, ACTION_DEFORM, ACTION_UPDATE_POINTS))),
                        entry("artMeshId", text(4096)),
                        entry("points", boundedArray(pointSchema, MIN_CURVE_POINTS, MAX_CURVE_POINTS)),
                        entry("open", Map.of("type", "boolean")),
                        entry("lineWidth", Map.of("type", "number", "minimum", 0, "maximum", 10000)),
                        entry("lineHardnessPercent", Map.of("type", "number", "minimum", 0, "maximum", 100)),
                        entry("editLevel", Map.of("type", "integer", "minimum", 0, "maximum", 5)),
                        entry("bindMethod", enumSchema(BIND_METHODS)),
                        entry("curveId", text(4096)),
                        entry("coordinates", coordinates),
                        entry("targetPoints", boundedArray(pointSchema, MIN_CURVE_POINTS, MAX_CURVE_POINTS)),
                        entry("pointDeltas", nonEmptyBoundedArray(deltaSchema, MAX_CURVE_POINTS)),
                        entry("fromDefault", Map.of("type", "boolean")),
                        entry("strength", Map.of("type", "number", "minimum", 0, "maximum", 2))),
                List.of("action", "artMeshId"));
        return linked(
                entry("name", APPLY),
                entry("title", "Create, remove, or deform via native Deform Paths"),
                entry(
                        "description",
                        "Creates or removes native Cubism Deform Path curves on an ArtMesh, or deforms an ArtMesh keyform along an existing Deform Path using targetPoints or pointDeltas."),
                entry("inputSchema", inputSchema),
                entry("outputSchema", Map.of("type", "object", "additionalProperties", true)),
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
