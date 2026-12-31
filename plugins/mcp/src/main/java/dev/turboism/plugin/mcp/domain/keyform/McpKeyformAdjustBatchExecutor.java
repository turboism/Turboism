package dev.turboism.plugin.mcp.domain.keyform;

import static dev.turboism.plugin.mcp.domain.keyform.McpKeyformWriteDomain.*;

import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.plugin.mcp.geometry.quality.McpGeometryTransforms;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import java.util.*;

final class McpKeyformAdjustBatchExecutor {
    private McpKeyformAdjustBatchExecutor() {}

    static void executeWarpAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"warp_deformer".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_warp requires objectKind=warp_deformer");
        }
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof WarpDeformer warp)) {
            throw new IllegalArgumentException("Deformer is not a WarpDeformer: " + objectId);
        }
        final WarpAuthoringSnapshot snap = warp.authoringSnapshot();
        final Map<String, List<Point2>> formPoints = new LinkedHashMap<>();
        snap.forms().forEach(f -> formPoints.put(f.formGuid(), f.controlPoints()));
        final String defaultGuid = defaultWarpFormGuid(snap);
        final List<Point2> defaultPoints = formPoints.get(defaultGuid);
        final Map<String, WarpKeyformValues> valuesByGuid = new LinkedHashMap<>();
        boolean anyScalar = false;

        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveWarpCoordinates(snap, op.get("coordinates"));
            final WarpAuthoringSnapshot.Cell cell = findWarpCell(snap, coordMap);
            final List<Point2> currentPoints = formPoints.get(cell.formGuid());
            if (currentPoints == null) {
                throw new NoSuchElementException("Warp form not found: " + cell.formGuid());
            }
            final Optional<List<Point2>> nextPoints =
                    computeOptionalWarpPoints(snap, op, defaultPoints, currentPoints, formPoints);
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextPoints.isEmpty() && nextOpacity.isEmpty() && nextMultiply.isEmpty() && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_warp requires controlPoints, transform, mirrorXFrom, controlPointOverrides, controlPointDeltas, opacity, multiplyColor, or screenColor");
            }
            nextPoints.ifPresent(points -> formPoints.put(cell.formGuid(), points));
            if (nextOpacity.isPresent() || nextMultiply.isPresent() || nextScreen.isPresent()) {
                anyScalar = true;
            }
            final WarpKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new WarpKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPoints,
                                nextOpacity,
                                nextMultiply,
                                nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new WarpKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPoints.isPresent() ? nextPoints : prev.controlPoints(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            if (anyScalar) {
                warp.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
            } else {
                final List<WarpKeyformPositions> posBatch = valuesByGuid.values().stream()
                        .map(v -> new WarpKeyformPositions(
                                v.coordinates(), v.formGuid(), v.controlPoints().orElseThrow()))
                        .toList();
                warp.setOrdinaryKeyformPositions(snap, posBatch);
            }
        }
    }

    static Optional<List<Point2>> computeOptionalWarpPoints(
            final WarpAuthoringSnapshot snap,
            final Map<String, Object> op,
            final List<Point2> defaultPoints,
            final List<Point2> currentPoints,
            final Map<String, List<Point2>> formPoints) {
        if (op.containsKey("controlPoints")) {
            final List<Point2> next = parsePointList(op.get("controlPoints"));
            if (next.size() != currentPoints.size()) {
                throw new IllegalArgumentException("Wrong control point count");
            }
            return Optional.of(next);
        }
        if (op.get("mirrorXFrom") instanceof Map<?, ?> rawMirror) {
            final Map<String, Float> srcCoords = resolveWarpCoordinates(snap, rawMirror.get("coordinates"));
            final WarpAuthoringSnapshot.Cell srcCell = findWarpCell(snap, srcCoords);
            final List<Point2> srcPoints = formPoints.get(srcCell.formGuid());
            if (srcPoints == null) {
                throw new NoSuchElementException("Mirror source Warp form not found: " + srcCell.formGuid());
            }
            final double axisX = rawMirror.get("axisX") instanceof Number n
                    ? n.doubleValue()
                    : McpGeometryTransforms.centerX(defaultPoints != null ? defaultPoints : srcPoints);
            return Optional.of(McpGeometryTransforms.mirrorWarpX(srcPoints, snap.rows(), snap.columns(), axisX));
        }
        final boolean fromDefault = !Boolean.FALSE.equals(op.get("fromDefault"));
        List<Point2> working = fromDefault && defaultPoints != null ? defaultPoints : currentPoints;
        boolean modified = false;
        if (op.get("transform") instanceof Map<?, ?> rawTransform) {
            // Validated MCP transform JSON object always has String keys.
            @SuppressWarnings("unchecked")
            final Map<String, Object> transform = (Map<String, Object>) rawTransform;
            working = McpGeometryTransforms.apply(working, transform);
            modified = true;
        }
        if (op.containsKey("controlPointOverrides") || op.containsKey("controlPointDeltas")) {
            final List<Point2> base = modified || Boolean.TRUE.equals(op.get("fromDefault")) ? working : currentPoints;
            working = McpKeyformWritePlan.applyPartialPoints(
                    base, op.get("controlPointOverrides"), op.get("controlPointDeltas"));
            modified = true;
        }
        return modified ? Optional.of(working) : Optional.empty();
    }

    /** Executes consecutive ArtMesh adjustments on one drawable in a single SDK batch write. */
    static void executeMeshAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"art_mesh".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_mesh requires objectKind=art_mesh");
        }
        final Drawable drawable = model.drawables().find(new ArtMeshId(objectId));
        final ArtMeshAuthoringSnapshot snap = drawable.authoringSnapshot();
        final Map<String, List<Point2>> formPoints = new LinkedHashMap<>();
        snap.forms().forEach(f -> formPoints.put(f.formGuid(), f.positions()));
        final String defaultGuid = defaultMeshFormGuid(snap);
        final List<Point2> defaultPoints = formPoints.get(defaultGuid);

        final Map<String, ArtMeshKeyformValues> valuesByGuid = new LinkedHashMap<>();
        boolean anyValueOnly = false;
        Optional<Integer> defaultDrawOrder = Optional.empty();
        Optional<Float> defaultOpacity = Optional.empty();
        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveMeshCoordinates(snap, op.get("coordinates"));
            final ArtMeshAuthoringSnapshot.Cell cell = findMeshCell(snap, coordMap);
            final List<Point2> currentPoints = formPoints.get(cell.formGuid());
            if (currentPoints == null) {
                throw new NoSuchElementException("ArtMesh form not found: " + cell.formGuid());
            }
            Optional<List<Point2>> nextPos =
                    computeOptionalMeshPoints(snap, op, defaultPoints, currentPoints, formPoints);
            final Optional<Integer> nextOrder = op.containsKey("drawOrder")
                    ? Optional.of(((Number) op.get("drawOrder")).intValue())
                    : Optional.empty();
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextPos.isEmpty()
                    && nextOrder.isEmpty()
                    && nextOpacity.isEmpty()
                    && nextMultiply.isEmpty()
                    && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_mesh requires positions/deltas/overrides/transform/mirrorXFrom, drawOrder, opacity, multiplyColor, or screenColor");
            }
            if (cell.formGuid().equals(defaultGuid)) {
                if (nextPos.isPresent() || nextMultiply.isPresent() || nextScreen.isPresent()) {
                    throw new UnsupportedOperationException(
                            "Default keyform positions and colors cannot be edited via adjust_mesh; edit non-default keyforms");
                }
                if (nextOrder.isPresent()) defaultDrawOrder = nextOrder;
                if (nextOpacity.isPresent()) defaultOpacity = nextOpacity;
                continue;
            }
            nextPos.ifPresent(points -> formPoints.put(cell.formGuid(), points));
            if (nextOpacity.isPresent() || nextMultiply.isPresent() || nextScreen.isPresent()) anyValueOnly = true;
            final ArtMeshKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new ArtMeshKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPos,
                                nextOrder,
                                nextOpacity,
                                nextMultiply,
                                nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new ArtMeshKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPos.isPresent() ? nextPos : prev.positions(),
                                nextOrder.isPresent() ? nextOrder : prev.drawOrder(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            final List<ArtMeshKeyformValues> allValues = List.copyOf(valuesByGuid.values());
            if (anyValueOnly) {
                drawable.setOrdinaryKeyformValues(snap, allValues);
            } else {
                final List<ArtMeshKeyformPositions> posBatch = new ArrayList<>();
                final List<ArtMeshKeyformDrawOrder> orderBatch = new ArrayList<>();
                for (ArtMeshKeyformValues v : allValues) {
                    v.positions()
                            .ifPresent(
                                    p -> posBatch.add(new ArtMeshKeyformPositions(v.coordinates(), v.formGuid(), p)));
                    v.drawOrder()
                            .ifPresent(
                                    o -> orderBatch.add(new ArtMeshKeyformDrawOrder(v.coordinates(), v.formGuid(), o)));
                }
                if (!posBatch.isEmpty() && !orderBatch.isEmpty()) {
                    drawable.setOrdinaryKeyforms(snap, posBatch, orderBatch);
                } else if (!posBatch.isEmpty()) {
                    drawable.setOrdinaryKeyformPositions(snap, posBatch);
                } else if (!orderBatch.isEmpty()) {
                    drawable.setOrdinaryKeyformDrawOrders(snap, orderBatch);
                }
            }
        }
        if (defaultDrawOrder.isPresent() || defaultOpacity.isPresent()) {
            applyDefaultMeshScalarProperties(model, drawable, snap, defaultDrawOrder, defaultOpacity);
        }
    }

    /** Applies opacity and draw-order writes to the default keyform while bound parameters rest at default. */
    static void applyDefaultMeshScalarProperties(
            final CubismModel model,
            final Drawable drawable,
            final ArtMeshAuthoringSnapshot snap,
            final Optional<Integer> drawOrder,
            final Optional<Float> opacity) {
        final Map<Parameter, Float> displaced = new LinkedHashMap<>();
        for (ArtMeshAuthoringSnapshot.Axis axis : snap.axes()) {
            final Parameter param = model.parameters().find(axis.parameterId());
            final float current = param.getValue();
            if (Math.abs(current - axis.defaultValue()) > COORD_EPSILON) {
                displaced.put(param, current);
                param.setValue(axis.defaultValue());
            }
        }
        try {
            opacity.ifPresent(drawable::setOpacity);
            drawOrder.ifPresent(drawable::setDrawOrder);
        } finally {
            for (Map.Entry<Parameter, Float> entry : displaced.entrySet()) {
                entry.getKey().setValue(entry.getValue());
            }
        }
    }

    static Optional<List<Point2>> computeOptionalMeshPoints(
            final ArtMeshAuthoringSnapshot snap,
            final Map<String, Object> op,
            final List<Point2> defaultPoints,
            final List<Point2> currentPoints,
            final Map<String, List<Point2>> formPoints) {
        if (op.containsKey("positions")) {
            final List<Point2> pts = parsePointList(op.get("positions"));
            if (pts.size() != currentPoints.size()) {
                throw new IllegalArgumentException("Wrong vertex count");
            }
            return Optional.of(pts);
        }
        if (op.get("mirrorXFrom") instanceof Map<?, ?> rawMirror) {
            final Map<String, Float> srcCoords = resolveMeshCoordinates(snap, rawMirror.get("coordinates"));
            final ArtMeshAuthoringSnapshot.Cell srcCell = findMeshCell(snap, srcCoords);
            final List<Point2> srcPoints = formPoints.get(srcCell.formGuid());
            if (srcPoints == null) {
                throw new NoSuchElementException("Mirror source ArtMesh form not found: " + srcCell.formGuid());
            }
            final double axisX = rawMirror.get("axisX") instanceof Number n
                    ? n.doubleValue()
                    : McpGeometryTransforms.centerX(defaultPoints != null ? defaultPoints : srcPoints);
            return Optional.of(McpGeometryTransforms.mirrorPointsX(srcPoints, axisX));
        }
        final boolean fromDefault = !Boolean.FALSE.equals(op.get("fromDefault"));
        List<Point2> working = fromDefault && defaultPoints != null ? defaultPoints : currentPoints;
        boolean modified = false;
        if (op.get("transform") instanceof Map<?, ?> rawTransform) {
            // Validated MCP transform JSON object always has String keys.
            @SuppressWarnings("unchecked")
            final Map<String, Object> transform = (Map<String, Object>) rawTransform;
            working = McpGeometryTransforms.apply(working, transform);
            modified = true;
        }
        if (op.containsKey("positionOverrides") || op.containsKey("positionDeltas")) {
            final List<Point2> base = modified || Boolean.TRUE.equals(op.get("fromDefault")) ? working : currentPoints;
            working =
                    McpKeyformWritePlan.applyPartialPoints(base, op.get("positionOverrides"), op.get("positionDeltas"));
            modified = true;
        }
        return modified ? Optional.of(working) : Optional.empty();
    }

    /** Executes consecutive ArtPath adjustments on one ArtPath in a single SDK batch write. */
    static void executeArtPathAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"art_path".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_art_path requires objectKind=art_path");
        }
        final ArtPath artPath = model.artPaths().find(new ArtPathId(objectId));
        final ArtPathAuthoringSnapshot snap = artPath.authoringSnapshot();
        final Map<String, List<ArtPathPoint>> formPoints = new LinkedHashMap<>();
        snap.forms().forEach(f -> formPoints.put(f.formGuid(), f.controlPoints()));
        final String defaultGuid = defaultArtPathFormGuid(snap);
        final List<ArtPathPoint> defaultPoints = formPoints.get(defaultGuid);

        final Map<String, ArtPathKeyformValues> valuesByGuid = new LinkedHashMap<>();
        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveArtPathCoordinates(snap, op.get("coordinates"));
            final ArtPathAuthoringSnapshot.Cell cell = findArtPathCell(snap, coordMap);
            final List<ArtPathPoint> currentPoints = formPoints.get(cell.formGuid());
            if (currentPoints == null) {
                throw new NoSuchElementException("ArtPath form not found: " + cell.formGuid());
            }
            if (cell.formGuid().equals(defaultGuid)) {
                throw new UnsupportedOperationException(
                        "Default ArtPath keyform cannot be edited via adjust_art_path; edit non-default keyforms");
            }
            final Optional<List<ArtPathPoint>> nextPoints =
                    computeOptionalArtPathPoints(snap, op, defaultPoints, currentPoints, formPoints);
            final Optional<Integer> nextOrder = op.containsKey("drawOrder")
                    ? Optional.of(((Number) op.get("drawOrder")).intValue())
                    : Optional.empty();
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextPoints.isEmpty()
                    && nextOrder.isEmpty()
                    && nextOpacity.isEmpty()
                    && nextMultiply.isEmpty()
                    && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_art_path requires controlPoints/deltas/overrides/transform/mirrorXFrom, drawOrder, opacity, multiplyColor, or screenColor");
            }
            nextPoints.ifPresent(points -> formPoints.put(cell.formGuid(), points));
            final ArtPathKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new ArtPathKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPoints,
                                nextOrder,
                                nextOpacity,
                                nextMultiply,
                                nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new ArtPathKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPoints.isPresent() ? nextPoints : prev.controlPoints(),
                                nextOrder.isPresent() ? nextOrder : prev.drawOrder(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            artPath.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
        }
    }

    static Optional<List<ArtPathPoint>> computeOptionalArtPathPoints(
            final ArtPathAuthoringSnapshot snap,
            final Map<String, Object> op,
            final List<ArtPathPoint> defaultPoints,
            final List<ArtPathPoint> currentPoints,
            final Map<String, List<ArtPathPoint>> formPoints) {
        if (op.containsKey("controlPoints")) {
            return Optional.of(parseArtPathPointList(op.get("controlPoints"), currentPoints));
        }
        if (op.get("mirrorXFrom") instanceof Map<?, ?> rawMirror) {
            final Map<String, Float> srcCoords = resolveArtPathCoordinates(snap, rawMirror.get("coordinates"));
            final ArtPathAuthoringSnapshot.Cell srcCell = findArtPathCell(snap, srcCoords);
            final List<ArtPathPoint> srcPoints = formPoints.get(srcCell.formGuid());
            if (srcPoints == null) {
                throw new NoSuchElementException("Mirror source ArtPath form not found: " + srcCell.formGuid());
            }
            if (srcPoints.size() != currentPoints.size()) {
                throw new IllegalArgumentException("Wrong control point count");
            }
            final List<Point2> defaultPos =
                    defaultPoints != null ? extractPositions(defaultPoints) : extractPositions(srcPoints);
            final double axisX = rawMirror.get("axisX") instanceof Number n
                    ? n.doubleValue()
                    : McpGeometryTransforms.centerX(defaultPos);
            final List<Point2> mirrored = McpGeometryTransforms.mirrorPointsX(extractPositions(srcPoints), axisX);
            final var out = new ArrayList<ArtPathPoint>(currentPoints.size());
            for (int i = 0; i < currentPoints.size(); i++) {
                final ArtPathPoint src = srcPoints.get(i);
                final ArtPathPoint cur = currentPoints.get(i);
                out.add(new ArtPathPoint(
                        cur.pointId(), mirrored.get(i), src.width(), src.opacity(), src.color(), src.corner()));
            }
            return Optional.of(List.copyOf(out));
        }
        final boolean fromDefault = !Boolean.FALSE.equals(op.get("fromDefault"));
        final List<ArtPathPoint> basePoints = fromDefault && defaultPoints != null ? defaultPoints : currentPoints;
        List<Point2> working = extractPositions(basePoints);
        boolean modified = false;
        if (op.get("transform") instanceof Map<?, ?> rawTransform) {
            // Validated MCP transform JSON object always has String keys.
            @SuppressWarnings("unchecked")
            final Map<String, Object> transform = (Map<String, Object>) rawTransform;
            working = McpGeometryTransforms.apply(working, transform);
            modified = true;
        }
        final Object overrides =
                op.containsKey("controlPointOverrides") ? op.get("controlPointOverrides") : op.get("positionOverrides");
        final Object deltas =
                op.containsKey("controlPointDeltas") ? op.get("controlPointDeltas") : op.get("positionDeltas");
        if (overrides != null || deltas != null) {
            final List<Point2> base =
                    modified || Boolean.TRUE.equals(op.get("fromDefault")) ? working : extractPositions(currentPoints);
            working = McpKeyformWritePlan.applyPartialPoints(base, overrides, deltas);
            modified = true;
        }
        if (!modified) {
            return Optional.empty();
        }
        return Optional.of(replacePositions(basePoints, currentPoints, working));
    }

    static List<Point2> extractPositions(final List<ArtPathPoint> points) {
        return points.stream().map(ArtPathPoint::position).toList();
    }

    static List<ArtPathPoint> replacePositions(
            final List<ArtPathPoint> attributeSource, final List<ArtPathPoint> idSource, final List<Point2> positions) {
        if (attributeSource.size() != positions.size() || idSource.size() != positions.size()) {
            throw new IllegalArgumentException("Wrong control point count");
        }
        final var out = new ArrayList<ArtPathPoint>(positions.size());
        for (int i = 0; i < positions.size(); i++) {
            final ArtPathPoint attr = attributeSource.get(i);
            out.add(new ArtPathPoint(
                    idSource.get(i).pointId(),
                    positions.get(i),
                    attr.width(),
                    attr.opacity(),
                    attr.color(),
                    attr.corner()));
        }
        return List.copyOf(out);
    }

    static List<ArtPathPoint> parseArtPathPointList(final Object raw, final List<ArtPathPoint> currentPoints) {
        if (!(raw instanceof List<?> list) || list.size() != currentPoints.size()) {
            throw new IllegalArgumentException("Wrong control point count");
        }
        final var out = new ArrayList<ArtPathPoint>(list.size());
        for (int i = 0; i < list.size(); i++) {
            final Object item = list.get(i);
            if (!(item instanceof Map<?, ?> m)) {
                throw new IllegalArgumentException("Invalid ArtPath control point");
            }
            final ArtPathPoint existing = currentPoints.get(i);
            final Optional<String> pointId =
                    m.get("pointId") instanceof String s && !s.isBlank() ? Optional.of(s.trim()) : existing.pointId();
            final Point2 pos = new Point2(finiteFloat(m.get("x")), finiteFloat(m.get("y")));
            final float width = m.containsKey("width") ? finiteFloat(m.get("width")) : existing.width();
            final float opacity = m.containsKey("opacity") ? finiteFloat(m.get("opacity")) : existing.opacity();
            final Color color = m.containsKey("color") ? parseColor(m.get("color")) : existing.color();
            final boolean corner = m.containsKey("corner") ? parseBoolean(m.get("corner")) : existing.corner();
            out.add(new ArtPathPoint(pointId, pos, width, opacity, color, corner));
        }
        return List.copyOf(out);
    }

    static Color parseColor(final Object raw) {
        if (!(raw instanceof Map<?, ?> m)) {
            throw new IllegalArgumentException("Invalid color");
        }
        return new Color(
                finiteFloat(m.get("r")), finiteFloat(m.get("g")), finiteFloat(m.get("b")), finiteFloat(m.get("a")));
    }

    static boolean parseBoolean(final Object raw) {
        if (!(raw instanceof Boolean b)) {
            throw new IllegalArgumentException("Expected boolean");
        }
        return b;
    }

    /** Executes consecutive Rotation adjustments on one deformer in a single SDK batch write. */
    static void executeRotationAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"rotation_deformer".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_rotation requires objectKind=rotation_deformer");
        }
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof RotationDeformer rotation)) {
            throw new IllegalArgumentException("Deformer is not a RotationDeformer: " + objectId);
        }
        final RotationAuthoringSnapshot snap = rotation.authoringSnapshot();
        final Map<String, RotationDeformerForm> currentByGuid = new LinkedHashMap<>();
        snap.forms().forEach(f -> currentByGuid.put(f.formGuid(), f.value()));
        final Map<String, RotationKeyformValues> valuesByGuid = new LinkedHashMap<>();
        boolean anyScalar = false;

        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveRotationCoordinates(snap, op.get("coordinates"));
            final RotationAuthoringSnapshot.Cell cell = findRotationCell(snap, coordMap);
            final RotationDeformerForm existingForm = currentByGuid.get(cell.formGuid());
            if (existingForm == null) {
                throw new NoSuchElementException("Rotation form not found: " + cell.formGuid());
            }
            final Optional<RotationDeformerForm> nextForm = op.containsKey("form")
                    ? Optional.of(McpKeyformWritePlan.applyPartialRotationForm(existingForm, op.get("form")))
                    : Optional.empty();
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextForm.isEmpty() && nextOpacity.isEmpty() && nextMultiply.isEmpty() && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_rotation requires form, opacity, multiplyColor, or screenColor");
            }
            nextForm.ifPresent(updated -> currentByGuid.put(cell.formGuid(), updated));
            if (nextOpacity.isPresent() || nextMultiply.isPresent() || nextScreen.isPresent()) {
                anyScalar = true;
            }
            final RotationKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new RotationKeyformValues(
                                cell.coordinates(), cell.formGuid(), nextForm, nextOpacity, nextMultiply, nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new RotationKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextForm.isPresent() ? nextForm : prev.value(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            if (anyScalar) {
                rotation.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
            } else {
                final List<RotationKeyformForm> formBatch = valuesByGuid.values().stream()
                        .map(v -> new RotationKeyformForm(
                                v.coordinates(), v.formGuid(), v.value().orElseThrow()))
                        .toList();
                rotation.setOrdinaryKeyformForms(snap, formBatch);
            }
        }
    }

    /** Executes consecutive Glue adjustments on one Glue in a single SDK batch write. */
    static void executeGlueAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"glue".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_glue requires objectKind=glue");
        }
        final Glue glue = model.glues().find(new GlueId(objectId));
        final GlueAuthoringSnapshot snap = glue.authoringSnapshot();
        final String defaultGuid = defaultGlueFormGuid(snap);
        final Map<String, GlueKeyformValues> valuesByGuid = new LinkedHashMap<>();

        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveGlueCoordinates(snap, op.get("coordinates"));
            final GlueAuthoringSnapshot.Cell cell = findGlueCell(snap, coordMap);
            if (cell.formGuid().equals(defaultGuid)) {
                throw new UnsupportedOperationException(
                        "Default Glue keyform cannot be edited via adjust_glue; edit non-default keyforms");
            }
            if (!op.containsKey("intensity")) {
                throw new IllegalArgumentException("adjust_glue requires intensity");
            }
            final float nextIntensity = finiteFloat(op.get("intensity"));
            valuesByGuid.put(
                    cell.formGuid(),
                    new GlueKeyformValues(cell.coordinates(), cell.formGuid(), Optional.of(nextIntensity)));
        }
        if (!valuesByGuid.isEmpty()) {
            glue.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
        }
    }

    static String defaultGlueFormGuid(final GlueAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        for (final GlueAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != defaults.size()) continue;
            boolean match = true;
            for (final GlueAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float def = defaults.get(c.parameterGuid());
                if (def == null || Math.abs(c.value() - def) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell.formGuid();
        }
        return null;
    }

    static Map<String, Float> resolveGlueCoordinates(final GlueAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (final GlueAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterId().value(), axis.parameterGuid());
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    static GlueAuthoringSnapshot.Cell findGlueCell(final GlueAuthoringSnapshot snap, final Map<String, Float> coords) {
        for (final GlueAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != coords.size()) continue;
            boolean match = true;
            for (final GlueAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float target = coords.get(c.parameterGuid());
                if (target == null || Math.abs(c.value() - target) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell;
        }
        throw new NoSuchElementException("No Glue keyform at coordinates: " + coords);
    }

    /** Executes consecutive Part adjustments on one Part in a single SDK batch write. */
    static void executePartAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"part".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_part requires objectKind=part");
        }
        final Part part = model.parts().find(new PartId(objectId));
        final PartAuthoringSnapshot snap = part.authoringSnapshot();
        final String defaultGuid = defaultPartFormGuid(snap);
        final Map<String, PartKeyformValues> valuesByGuid = new LinkedHashMap<>();

        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolvePartCoordinates(snap, op.get("coordinates"));
            final PartAuthoringSnapshot.Cell cell = findPartCell(snap, coordMap);
            if (cell.formGuid().equals(defaultGuid)) {
                throw new UnsupportedOperationException(
                        "Default Part keyform cannot be edited via adjust_part; edit non-default keyforms");
            }
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Integer> nextOrder =
                    op.containsKey("drawOrder") ? Optional.of(parseDrawOrder(op.get("drawOrder"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextOpacity.isEmpty() && nextOrder.isEmpty() && nextMultiply.isEmpty() && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_part requires opacity, drawOrder, multiplyColor, or screenColor");
            }
            final PartKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new PartKeyformValues(
                                cell.coordinates(), cell.formGuid(), nextOpacity, nextOrder, nextMultiply, nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new PartKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextOrder.isPresent() ? nextOrder : prev.drawOrder(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            part.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
        }
    }

    static String defaultPartFormGuid(final PartAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        for (final PartAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != defaults.size()) continue;
            boolean match = true;
            for (final PartAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float def = defaults.get(c.parameterGuid());
                if (def == null || Math.abs(c.value() - def) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell.formGuid();
        }
        return null;
    }

    static Map<String, Float> resolvePartCoordinates(final PartAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (final PartAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterId().value(), axis.parameterGuid());
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    static PartAuthoringSnapshot.Cell findPartCell(final PartAuthoringSnapshot snap, final Map<String, Float> coords) {
        for (final PartAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != coords.size()) continue;
            boolean match = true;
            for (final PartAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float target = coords.get(c.parameterGuid());
                if (target == null || Math.abs(c.value() - target) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell;
        }
        throw new NoSuchElementException("No Part keyform at coordinates: " + coords);
    }

    /** Executes consecutive Alias adjustments on one Model Alias in a single SDK batch write. */
    static void executeAliasAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"alias".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_alias requires objectKind=alias");
        }
        final Alias alias = model.aliases().find(new AliasId(objectId));
        final AliasAuthoringSnapshot snap = alias.authoringSnapshot();
        final String defaultGuid = defaultAliasFormGuid(snap);
        final Map<String, AliasKeyformValues> valuesByGuid = new LinkedHashMap<>();

        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveAliasCoordinates(snap, op.get("coordinates"));
            final AliasAuthoringSnapshot.Cell cell = findAliasCell(snap, coordMap);
            if (cell.formGuid().equals(defaultGuid)) {
                throw new UnsupportedOperationException(
                        "Default Alias keyform cannot be edited via adjust_alias; edit non-default keyforms");
            }
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Integer> nextOrder =
                    op.containsKey("drawOrder") ? Optional.of(parseDrawOrder(op.get("drawOrder"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextOpacity.isEmpty() && nextOrder.isEmpty() && nextMultiply.isEmpty() && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_alias requires opacity, drawOrder, multiplyColor, or screenColor");
            }
            final AliasKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new AliasKeyformValues(
                                cell.coordinates(), cell.formGuid(), nextOpacity, nextOrder, nextMultiply, nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new AliasKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextOrder.isPresent() ? nextOrder : prev.drawOrder(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            alias.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
        }
    }

    static String defaultAliasFormGuid(final AliasAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        for (final AliasAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != defaults.size()) continue;
            boolean match = true;
            for (final AliasAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float def = defaults.get(c.parameterGuid());
                if (def == null || Math.abs(c.value() - def) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell.formGuid();
        }
        return null;
    }

    static Map<String, Float> resolveAliasCoordinates(final AliasAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (final AliasAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterId().value(), axis.parameterGuid());
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    static AliasAuthoringSnapshot.Cell findAliasCell(
            final AliasAuthoringSnapshot snap, final Map<String, Float> coords) {
        for (final AliasAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != coords.size()) continue;
            boolean match = true;
            for (final AliasAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float target = coords.get(c.parameterGuid());
                if (target == null || Math.abs(c.value() - target) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell;
        }
        throw new NoSuchElementException("No Alias keyform at coordinates: " + coords);
    }

    static int parseDrawOrder(final Object raw) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException("drawOrder must be an integer");
        }
        try {
            final int value = new java.math.BigDecimal(number.toString()).intValueExact();
            if (value < 0 || value > 1000) {
                throw new IllegalArgumentException("drawOrder outside 0..1000");
            }
            return value;
        } catch (ArithmeticException | NumberFormatException failure) {
            throw new IllegalArgumentException("drawOrder must be an integer", failure);
        }
    }
}
