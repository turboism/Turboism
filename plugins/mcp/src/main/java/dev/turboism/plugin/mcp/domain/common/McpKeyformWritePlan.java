package dev.turboism.plugin.mcp.domain.common;

import dev.turboism.sdk.cubism.model.*;
import java.math.BigDecimal;
import java.util.*;

/** Pure preflight for ordinary stored writes. No SDK setters or UI state are touched here. */
public final class McpKeyformWritePlan {
    /** Constant or field for max edits. */
    public static final int MAX_EDITS = 256;
    /** Constant or field for max points. */
    public static final int MAX_POINTS = 65_536;

    /** Plan definition for plan. */
    public sealed interface Plan permits Mesh, Warp, Rotation, Glue, Part, Alias {
        /**
         * Handles before.
         *
         * @return result of before
         */
        Object before();

        /**
         * Handles after.
         *
         * @return result of after
         */
        Object after();
    }

    /** Mesh definition for mesh. */
    public record Mesh(
            ArtMeshAuthoringSnapshot before,
            ArtMeshAuthoringSnapshot after,
            List<ArtMeshKeyformPositions> edits,
            List<ArtMeshKeyformDrawOrder> drawOrders,
            List<ArtMeshKeyformValues> values)
            implements Plan {}

    /** Warp definition for warp. */
    public record Warp(
            WarpAuthoringSnapshot before,
            WarpAuthoringSnapshot after,
            List<WarpKeyformPositions> edits,
            List<WarpKeyformValues> values)
            implements Plan {}

    /** Rotation definition for rotation. */
    public record Rotation(
            RotationAuthoringSnapshot before,
            RotationAuthoringSnapshot after,
            List<RotationKeyformForm> edits,
            List<RotationKeyformValues> values)
            implements Plan {}

    /** Glue definition for glue. */
    public record Glue(GlueAuthoringSnapshot before, GlueAuthoringSnapshot after, List<GlueKeyformValues> values)
            implements Plan {}

    /** Part definition for part. */
    public record Part(PartAuthoringSnapshot before, PartAuthoringSnapshot after, List<PartKeyformValues> values)
            implements Plan {}

    /** Alias definition for alias. */
    public record Alias(AliasAuthoringSnapshot before, AliasAuthoringSnapshot after, List<AliasKeyformValues> values)
            implements Plan {}

    /**
     * Handles prepare.
     *
     * @param snapshot snapshot
     * @param rawEdits raw edits
     * @return result of prepare
     */
    public static Plan prepare(Object snapshot, Object rawEdits) {
        var edits = McpAuthoringBatchSupport.keyformList(rawEdits, MAX_EDITS);
        if (snapshot instanceof ArtMeshAuthoringSnapshot mesh) return mesh(mesh, edits);
        if (snapshot instanceof WarpAuthoringSnapshot warp) return warp(warp, edits);
        if (snapshot instanceof RotationAuthoringSnapshot rotation) return rotation(rotation, edits);
        if (snapshot instanceof GlueAuthoringSnapshot glue) return glue(glue, edits);
        if (snapshot instanceof PartAuthoringSnapshot part) return part(part, edits);
        if (snapshot instanceof AliasAuthoringSnapshot alias) return alias(alias, edits);
        throw new IllegalArgumentException("Unsupported stored snapshot");
    }

    private static Mesh mesh(ArtMeshAuthoringSnapshot before, List<?> raw) {
        var grid = McpAuthoringBatchSupport.keyformGrid(before);
        var positions = new HashMap<String, List<Point2>>();
        var orders = new HashMap<String, Integer>();
        var opacities = new HashMap<String, Float>();
        var multiplyColors = new HashMap<String, Color>();
        var screenColors = new HashMap<String, Color>();
        var tuples = new LinkedHashMap<String, List<ArtMeshAuthoringSnapshot.Coordinate>>();
        var existing = new HashMap<String, ArtMeshAuthoringSnapshot.Form>();
        before.forms().forEach(f -> existing.put(f.formGuid(), f));
        for (Object value : raw) {
            if (!(value instanceof Map<?, ?> candidate)) throw new IllegalArgumentException("Invalid mesh edit");
            boolean hasPositions = candidate.containsKey("positions"),
                    hasDeltas = candidate.containsKey("positionDeltas"),
                    hasOverrides = candidate.containsKey("positionOverrides"),
                    hasOrder = candidate.containsKey("drawOrder"),
                    hasOpacity = candidate.containsKey("opacity"),
                    hasMultiplyColor = candidate.containsKey("multiplyColor"),
                    hasScreenColor = candidate.containsKey("screenColor");
            if (hasPositions && (hasDeltas || hasOverrides))
                throw new IllegalArgumentException("Specify either positions or positionDeltas/positionOverrides");
            if (!hasPositions
                    && !hasDeltas
                    && !hasOverrides
                    && !hasOrder
                    && !hasOpacity
                    && !hasMultiplyColor
                    && !hasScreenColor)
                throw new IllegalArgumentException(
                        "Mesh edit requires positions, deltas/overrides, drawOrder, opacity, multiplyColor or screenColor");
            var keys = new ArrayList<>(List.of("formGuid", "coordinates"));
            if (hasPositions) keys.add("positions");
            if (hasDeltas) keys.add("positionDeltas");
            if (hasOverrides) keys.add("positionOverrides");
            if (hasOrder) keys.add("drawOrder");
            if (hasOpacity) keys.add("opacity");
            if (hasMultiplyColor) keys.add("multiplyColor");
            if (hasScreenColor) keys.add("screenColor");
            var edit = McpAuthoringBatchSupport.keyformFields(value, keys.toArray(String[]::new));
            var coordinates = McpAuthoringBatchSupport.keyformCoordinates(edit.get("coordinates"));
            String guid = grid.target(edit, coordinates);
            if (!existing.containsKey(guid)) throw new IllegalArgumentException("Missing stored form");
            tuples.put(
                    guid,
                    coordinates.entrySet().stream()
                            .map(c -> new ArtMeshAuthoringSnapshot.Coordinate(c.getKey(), c.getValue()))
                            .toList());
            if (hasPositions) {
                var points = McpAuthoringBatchSupport.keyformPoints(edit.get("positions"));
                if (points.size() != before.sourceGeometry().positions().size())
                    throw new IllegalArgumentException("Wrong vertex count");
                positions.put(guid, points);
            } else if (hasDeltas || hasOverrides) {
                var basePoints = existing.get(guid).positions();
                positions.put(
                        guid,
                        applyPartialPoints(
                                basePoints,
                                hasOverrides ? edit.get("positionOverrides") : null,
                                hasDeltas ? edit.get("positionDeltas") : null));
            }
            if (hasOrder) orders.put(guid, drawOrder(edit.get("drawOrder")));
            if (hasOpacity) {
                float requestedOpacity = opacity(edit.get("opacity"));
                float old = existing.get(guid)
                        .opacity()
                        .orElseThrow(() -> new UnsupportedOperationException("Stored ordinary opacity is unknown"));
                if (old < 0 || old > 1) throw new UnsupportedOperationException("Unsupported stored ordinary opacity");
                opacities.put(guid, requestedOpacity);
            }
            if (hasMultiplyColor) {
                Color requestedColor = color(edit.get("multiplyColor"));
                if (existing.get(guid).multiplyColor().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary multiplyColor is unknown");
                }
                multiplyColors.put(guid, requestedColor);
            }
            if (hasScreenColor) {
                Color requestedColor = color(edit.get("screenColor"));
                if (existing.get(guid).screenColor().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary screenColor is unknown");
                }
                screenColors.put(guid, requestedColor);
            }
        }
        // Combined SDK writes require identical form sets. Fill omitted fields from the
        // immutable expected state, never from a fresh pose or a partially written object.
        var edits = new ArrayList<ArtMeshKeyformPositions>();
        var drawOrders = new ArrayList<ArtMeshKeyformDrawOrder>();
        var values = new ArrayList<ArtMeshKeyformValues>();
        boolean useValues = !opacities.isEmpty() || !multiplyColors.isEmpty() || !screenColors.isEmpty();
        int total = 0;
        for (var entry : tuples.entrySet()) {
            String guid = entry.getKey();
            var old = existing.get(guid);
            if (!positions.isEmpty() || useValues) {
                var replacement = positions.getOrDefault(guid, old.positions());
                total = McpAuthoringBatchSupport.keyformPointBudget(total, replacement.size());
                edits.add(new ArtMeshKeyformPositions(entry.getValue(), guid, replacement));
            }
            if (!orders.isEmpty())
                drawOrders.add(new ArtMeshKeyformDrawOrder(
                        entry.getValue(), guid, orders.getOrDefault(guid, old.drawOrder())));
            if (useValues)
                values.add(new ArtMeshKeyformValues(
                        entry.getValue(),
                        guid,
                        java.util.Optional.ofNullable(positions.get(guid)),
                        java.util.Optional.ofNullable(orders.get(guid)),
                        java.util.Optional.ofNullable(opacities.get(guid)),
                        java.util.Optional.ofNullable(multiplyColors.get(guid)),
                        java.util.Optional.ofNullable(screenColors.get(guid))));
        }
        var after = new ArtMeshAuthoringSnapshot(
                before.artMeshId(),
                before.sourceGuid(),
                before.sourceGeometry(),
                before.axes(),
                before.cells(),
                before.forms().stream()
                        .map(f -> new ArtMeshAuthoringSnapshot.Form(
                                f.formGuid(),
                                positions.getOrDefault(f.formGuid(), f.positions()),
                                orders.getOrDefault(f.formGuid(), f.drawOrder()),
                                opacities.containsKey(f.formGuid())
                                        ? java.util.Optional.of(opacities.get(f.formGuid()))
                                        : f.opacity(),
                                multiplyColors.containsKey(f.formGuid())
                                        ? java.util.Optional.of(multiplyColors.get(f.formGuid()))
                                        : f.multiplyColor(),
                                screenColors.containsKey(f.formGuid())
                                        ? java.util.Optional.of(screenColors.get(f.formGuid()))
                                        : f.screenColor()))
                        .toList(),
                before.morphKeys());
        return new Mesh(before, after, List.copyOf(edits), List.copyOf(drawOrders), List.copyOf(values));
    }

    private static Color color(Object raw) {
        var map = McpAuthoringBatchSupport.keyformFields(raw, "r", "g", "b", "a");
        return new Color(opacity(map.get("r")), opacity(map.get("g")), opacity(map.get("b")), opacity(map.get("a")));
    }

    private static float opacity(Object raw) {
        if (!(raw instanceof Number n))
            throw new IllegalArgumentException("Ordinary opacity must be a finite number in 0..1");
        try {
            var exact = new BigDecimal(n.toString());
            if (exact.signum() < 0 || exact.compareTo(BigDecimal.ONE) > 0)
                throw new IllegalArgumentException("Ordinary opacity outside 0..1");
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("Ordinary opacity must be finite");
        }
        return McpAuthoringBatchSupport.keyformNumber(raw);
    }

    private static int drawOrder(Object raw) {
        if (!(raw instanceof Number number)) throw new IllegalArgumentException("Draw order must be an integer");
        try {
            int value = new BigDecimal(number.toString()).intValueExact();
            if (value < 0 || value > 1000) throw new IllegalArgumentException("Draw order outside 0..1000");
            return value;
        } catch (ArithmeticException failure) {
            throw new IllegalArgumentException("Draw order must be an integer", failure);
        }
    }

    private static Warp warp(WarpAuthoringSnapshot before, List<?> raw) {
        var grid = McpAuthoringBatchSupport.keyformGrid(before);
        var edits = new ArrayList<WarpKeyformPositions>();
        var values = new ArrayList<WarpKeyformValues>();
        var replacements = new HashMap<String, List<Point2>>();
        var opacities = new HashMap<String, Float>();
        var multiplyColors = new HashMap<String, Color>();
        var screenColors = new HashMap<String, Color>();
        var tuples = new LinkedHashMap<String, List<WarpAuthoringSnapshot.Coordinate>>();
        var existing = new HashMap<String, WarpAuthoringSnapshot.Form>();
        before.forms().forEach(f -> existing.put(f.formGuid(), f));
        int total = 0;
        for (Object value : raw) {
            if (!(value instanceof Map<?, ?> candidate)) throw new IllegalArgumentException("Invalid warp edit");
            boolean hasFull = candidate.containsKey("controlPoints"),
                    hasDeltas = candidate.containsKey("controlPointDeltas"),
                    hasOverrides = candidate.containsKey("controlPointOverrides"),
                    hasOpacity = candidate.containsKey("opacity"),
                    hasMultiplyColor = candidate.containsKey("multiplyColor"),
                    hasScreenColor = candidate.containsKey("screenColor");
            if (hasFull && (hasDeltas || hasOverrides))
                throw new IllegalArgumentException(
                        "Specify either controlPoints or controlPointDeltas/controlPointOverrides");
            if (!hasFull && !hasDeltas && !hasOverrides && !hasOpacity && !hasMultiplyColor && !hasScreenColor)
                throw new IllegalArgumentException(
                        "Warp edit requires controlPoints, controlPointDeltas, controlPointOverrides, opacity, multiplyColor, or screenColor");
            var keys = new ArrayList<>(List.of("formGuid", "coordinates"));
            if (hasFull) keys.add("controlPoints");
            if (hasDeltas) keys.add("controlPointDeltas");
            if (hasOverrides) keys.add("controlPointOverrides");
            if (hasOpacity) keys.add("opacity");
            if (hasMultiplyColor) keys.add("multiplyColor");
            if (hasScreenColor) keys.add("screenColor");
            var edit = McpAuthoringBatchSupport.keyformFields(value, keys.toArray(String[]::new));
            var coordinates = McpAuthoringBatchSupport.keyformCoordinates(edit.get("coordinates"));
            String guid = grid.target(edit, coordinates);
            if (!existing.containsKey(guid)) throw new IllegalArgumentException("Missing stored form");
            var coordList = coordinates.entrySet().stream()
                    .map(c -> new WarpAuthoringSnapshot.Coordinate(c.getKey(), c.getValue()))
                    .toList();
            tuples.put(guid, coordList);
            if (hasFull || hasDeltas || hasOverrides) {
                final List<Point2> points;
                if (hasFull) {
                    points = McpAuthoringBatchSupport.keyformPoints(edit.get("controlPoints"));
                    if (points.size() != ((long) before.rows() + 1) * ((long) before.columns() + 1))
                        throw new IllegalArgumentException("Wrong control point count");
                } else {
                    points = applyPartialPoints(
                            existing.get(guid).controlPoints(),
                            hasOverrides ? edit.get("controlPointOverrides") : null,
                            hasDeltas ? edit.get("controlPointDeltas") : null);
                }
                total = McpAuthoringBatchSupport.keyformPointBudget(total, points.size());
                replacements.put(guid, points);
            }
            if (hasOpacity) {
                float requestedOpacity = opacity(edit.get("opacity"));
                float old = existing.get(guid)
                        .opacity()
                        .orElseThrow(() -> new UnsupportedOperationException("Stored ordinary opacity is unknown"));
                if (old < 0 || old > 1) throw new UnsupportedOperationException("Unsupported stored ordinary opacity");
                opacities.put(guid, requestedOpacity);
            }
            if (hasMultiplyColor) {
                Color requestedColor = color(edit.get("multiplyColor"));
                if (existing.get(guid).multiplyColor().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary multiplyColor is unknown");
                }
                multiplyColors.put(guid, requestedColor);
            }
            if (hasScreenColor) {
                Color requestedColor = color(edit.get("screenColor"));
                if (existing.get(guid).screenColor().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary screenColor is unknown");
                }
                screenColors.put(guid, requestedColor);
            }
        }
        boolean useValues = !opacities.isEmpty() || !multiplyColors.isEmpty() || !screenColors.isEmpty();
        for (var entry : tuples.entrySet()) {
            String guid = entry.getKey();
            var old = existing.get(guid);
            if (!replacements.isEmpty()) {
                edits.add(new WarpKeyformPositions(
                        entry.getValue(), guid, replacements.getOrDefault(guid, old.controlPoints())));
            }
            if (useValues) {
                values.add(new WarpKeyformValues(
                        entry.getValue(),
                        guid,
                        Optional.ofNullable(replacements.get(guid)),
                        Optional.ofNullable(opacities.get(guid)),
                        Optional.ofNullable(multiplyColors.get(guid)),
                        Optional.ofNullable(screenColors.get(guid))));
            }
        }
        var after = new WarpAuthoringSnapshot(
                before.deformerId(),
                before.sourceGuid(),
                before.rows(),
                before.columns(),
                before.quadTransform(),
                before.axes(),
                before.cells(),
                before.forms().stream()
                        .map(f -> new WarpAuthoringSnapshot.Form(
                                f.formGuid(),
                                replacements.getOrDefault(f.formGuid(), f.controlPoints()),
                                opacities.containsKey(f.formGuid())
                                        ? Optional.of(opacities.get(f.formGuid()))
                                        : f.opacity(),
                                multiplyColors.containsKey(f.formGuid())
                                        ? Optional.of(multiplyColors.get(f.formGuid()))
                                        : f.multiplyColor(),
                                screenColors.containsKey(f.formGuid())
                                        ? Optional.of(screenColors.get(f.formGuid()))
                                        : f.screenColor()))
                        .toList());
        return new Warp(before, after, List.copyOf(edits), List.copyOf(values));
    }

    /**
     * Handles apply partial points.
     *
     * @param base base
     * @param rawOverrides raw overrides
     * @param rawDeltas raw deltas
     * @return result of apply partial points
     */
    public static List<Point2> applyPartialPoints(
            final List<Point2> base, final Object rawOverrides, final Object rawDeltas) {
        final var updated = new ArrayList<Point2>(base);
        final int count = updated.size();
        if (rawOverrides != null) {
            final var overrides = McpAuthoringBatchSupport.keyformList(rawOverrides, count);
            final var seen = new HashSet<Integer>();
            for (final Object item : overrides) {
                final var entry = McpAuthoringBatchSupport.keyformFields(item, "index", "x", "y");
                final int index = pointIndex(entry.get("index"), count);
                if (!seen.add(index)) throw new IllegalArgumentException("Duplicate point index");
                updated.set(
                        index,
                        new Point2(
                                McpAuthoringBatchSupport.keyformNumber(entry.get("x")),
                                McpAuthoringBatchSupport.keyformNumber(entry.get("y"))));
            }
        }
        if (rawDeltas != null) {
            final var deltas = McpAuthoringBatchSupport.keyformList(rawDeltas, count);
            final var seen = new HashSet<Integer>();
            for (final Object item : deltas) {
                final var entry = McpAuthoringBatchSupport.keyformFields(item, "index", "dx", "dy");
                final int index = pointIndex(entry.get("index"), count);
                if (!seen.add(index)) throw new IllegalArgumentException("Duplicate point index");
                final Point2 current = updated.get(index);
                final float nx = current.x() + McpAuthoringBatchSupport.keyformNumber(entry.get("dx"));
                final float ny = current.y() + McpAuthoringBatchSupport.keyformNumber(entry.get("dy"));
                if (!Float.isFinite(nx) || !Float.isFinite(ny))
                    throw new IllegalArgumentException("Delta produced non-finite coordinate");
                updated.set(index, new Point2(nx, ny));
            }
        }
        return List.copyOf(updated);
    }

    private static int pointIndex(final Object raw, final int count) {
        if (!(raw instanceof Number n)) throw new IllegalArgumentException("Point index must be an integer");
        try {
            final int index = new BigDecimal(n.toString()).intValueExact();
            if (index < 0 || index >= count) throw new IllegalArgumentException("Point index out of bounds");
            return index;
        } catch (ArithmeticException failure) {
            throw new IllegalArgumentException("Point index must be an integer", failure);
        }
    }

    private static Rotation rotation(RotationAuthoringSnapshot before, List<?> raw) {
        var grid = McpAuthoringBatchSupport.keyformGrid(before);
        var edits = new ArrayList<RotationKeyformForm>();
        var values = new ArrayList<RotationKeyformValues>();
        var replacements = new HashMap<String, RotationDeformerForm>();
        var opacities = new HashMap<String, Float>();
        var multiplyColors = new HashMap<String, Color>();
        var screenColors = new HashMap<String, Color>();
        var tuples = new LinkedHashMap<String, List<RotationAuthoringSnapshot.Coordinate>>();
        var existing = new HashMap<String, RotationAuthoringSnapshot.Form>();
        before.forms().forEach(f -> existing.put(f.formGuid(), f));
        for (Object value : raw) {
            if (!(value instanceof Map<?, ?> candidate)) throw new IllegalArgumentException("Invalid rotation edit");
            boolean hasForm = candidate.containsKey("form"),
                    hasOpacity = candidate.containsKey("opacity"),
                    hasMultiplyColor = candidate.containsKey("multiplyColor"),
                    hasScreenColor = candidate.containsKey("screenColor");
            if (!hasForm && !hasOpacity && !hasMultiplyColor && !hasScreenColor)
                throw new IllegalArgumentException(
                        "Rotation edit requires form, opacity, multiplyColor, or screenColor");
            var keys = new ArrayList<>(List.of("formGuid", "coordinates"));
            if (hasForm) keys.add("form");
            if (hasOpacity) keys.add("opacity");
            if (hasMultiplyColor) keys.add("multiplyColor");
            if (hasScreenColor) keys.add("screenColor");
            var edit = McpAuthoringBatchSupport.keyformFields(value, keys.toArray(String[]::new));
            var coordinates = McpAuthoringBatchSupport.keyformCoordinates(edit.get("coordinates"));
            String guid = grid.target(edit, coordinates);
            var previous = existing.get(guid);
            if (previous == null) throw new IllegalArgumentException("Missing stored form");
            tuples.put(
                    guid,
                    coordinates.entrySet().stream()
                            .map(c -> new RotationAuthoringSnapshot.Coordinate(c.getKey(), c.getValue()))
                            .toList());
            if (hasForm) {
                var replacement = applyPartialRotationForm(previous.value(), edit.get("form"));
                replacements.put(guid, replacement);
            }
            if (hasOpacity) {
                float requestedOpacity = opacity(edit.get("opacity"));
                float old = previous.opacity()
                        .orElseThrow(() -> new UnsupportedOperationException("Stored ordinary opacity is unknown"));
                if (old < 0 || old > 1) throw new UnsupportedOperationException("Unsupported stored ordinary opacity");
                opacities.put(guid, requestedOpacity);
            }
            if (hasMultiplyColor) {
                Color requestedColor = color(edit.get("multiplyColor"));
                if (previous.multiplyColor().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary multiplyColor is unknown");
                }
                multiplyColors.put(guid, requestedColor);
            }
            if (hasScreenColor) {
                Color requestedColor = color(edit.get("screenColor"));
                if (previous.screenColor().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary screenColor is unknown");
                }
                screenColors.put(guid, requestedColor);
            }
        }
        boolean useValues = !opacities.isEmpty() || !multiplyColors.isEmpty() || !screenColors.isEmpty();
        for (var entry : tuples.entrySet()) {
            String guid = entry.getKey();
            var old = existing.get(guid);
            if (!replacements.isEmpty()) {
                edits.add(
                        new RotationKeyformForm(entry.getValue(), guid, replacements.getOrDefault(guid, old.value())));
            }
            if (useValues) {
                values.add(new RotationKeyformValues(
                        entry.getValue(),
                        guid,
                        Optional.ofNullable(replacements.get(guid)),
                        Optional.ofNullable(opacities.get(guid)),
                        Optional.ofNullable(multiplyColors.get(guid)),
                        Optional.ofNullable(screenColors.get(guid))));
            }
        }
        var after = new RotationAuthoringSnapshot(
                before.deformerId(),
                before.sourceGuid(),
                before.baseAngle(),
                before.axes(),
                before.cells(),
                before.forms().stream()
                        .map(f -> new RotationAuthoringSnapshot.Form(
                                f.formGuid(),
                                replacements.getOrDefault(f.formGuid(), f.value()),
                                opacities.containsKey(f.formGuid())
                                        ? Optional.of(opacities.get(f.formGuid()))
                                        : f.opacity(),
                                multiplyColors.containsKey(f.formGuid())
                                        ? Optional.of(multiplyColors.get(f.formGuid()))
                                        : f.multiplyColor(),
                                screenColors.containsKey(f.formGuid())
                                        ? Optional.of(screenColors.get(f.formGuid()))
                                        : f.screenColor()))
                        .toList());
        return new Rotation(before, after, List.copyOf(edits), List.copyOf(values));
    }

    private static Glue glue(GlueAuthoringSnapshot before, List<?> raw) {
        var grid = McpAuthoringBatchSupport.keyformGrid(before);
        var intensities = new HashMap<String, Float>();
        var tuples = new LinkedHashMap<String, List<GlueAuthoringSnapshot.Coordinate>>();
        var existing = new HashMap<String, GlueAuthoringSnapshot.Form>();
        before.forms().forEach(f -> existing.put(f.formGuid(), f));
        for (Object value : raw) {
            var edit = McpAuthoringBatchSupport.keyformFields(value, "formGuid", "coordinates", "intensity");
            var coordinates = McpAuthoringBatchSupport.keyformCoordinates(edit.get("coordinates"));
            String guid = grid.target(edit, coordinates);
            if (!existing.containsKey(guid)) throw new IllegalArgumentException("Missing stored form");
            tuples.put(
                    guid,
                    coordinates.entrySet().stream()
                            .map(c -> new GlueAuthoringSnapshot.Coordinate(c.getKey(), c.getValue()))
                            .toList());
            intensities.put(guid, opacity(edit.get("intensity")));
        }
        var values = new ArrayList<GlueKeyformValues>();
        for (var entry : tuples.entrySet()) {
            String guid = entry.getKey();
            values.add(new GlueKeyformValues(entry.getValue(), guid, Optional.of(intensities.get(guid))));
        }
        var after = new GlueAuthoringSnapshot(
                before.glueId(),
                before.sourceGuid(),
                before.drawableAGuid(),
                before.drawableBGuid(),
                before.bindVertexUids(),
                before.weights(),
                before.axes(),
                before.cells(),
                before.forms().stream()
                        .map(f -> new GlueAuthoringSnapshot.Form(
                                f.formGuid(), intensities.getOrDefault(f.formGuid(), f.intensity())))
                        .toList());
        return new Glue(before, after, List.copyOf(values));
    }

    private static Part part(PartAuthoringSnapshot before, List<?> raw) {
        var grid = McpAuthoringBatchSupport.keyformGrid(before);
        var opacities = new HashMap<String, Float>();
        var orders = new HashMap<String, Integer>();
        var multiplyColors = new HashMap<String, Color>();
        var screenColors = new HashMap<String, Color>();
        var tuples = new LinkedHashMap<String, List<PartAuthoringSnapshot.Coordinate>>();
        var existing = new HashMap<String, PartAuthoringSnapshot.Form>();
        before.forms().forEach(f -> existing.put(f.formGuid(), f));
        for (Object value : raw) {
            if (!(value instanceof Map<?, ?> candidate)) throw new IllegalArgumentException("Invalid part edit");
            boolean hasOpacity = candidate.containsKey("opacity"),
                    hasOrder = candidate.containsKey("drawOrder"),
                    hasMultiplyColor = candidate.containsKey("multiplyColor"),
                    hasScreenColor = candidate.containsKey("screenColor");
            if (!hasOpacity && !hasOrder && !hasMultiplyColor && !hasScreenColor)
                throw new IllegalArgumentException(
                        "Part edit requires opacity, drawOrder, multiplyColor, or screenColor");
            var keys = new ArrayList<>(List.of("formGuid", "coordinates"));
            if (hasOpacity) keys.add("opacity");
            if (hasOrder) keys.add("drawOrder");
            if (hasMultiplyColor) keys.add("multiplyColor");
            if (hasScreenColor) keys.add("screenColor");
            var edit = McpAuthoringBatchSupport.keyformFields(value, keys.toArray(String[]::new));
            var coordinates = McpAuthoringBatchSupport.keyformCoordinates(edit.get("coordinates"));
            String guid = grid.target(edit, coordinates);
            var previous = existing.get(guid);
            if (previous == null) throw new IllegalArgumentException("Missing stored form");
            tuples.put(
                    guid,
                    coordinates.entrySet().stream()
                            .map(c -> new PartAuthoringSnapshot.Coordinate(c.getKey(), c.getValue()))
                            .toList());
            if (hasOpacity) {
                float requestedOpacity = opacity(edit.get("opacity"));
                if (previous.opacity() < 0 || previous.opacity() > 1)
                    throw new UnsupportedOperationException("Unsupported stored ordinary opacity");
                opacities.put(guid, requestedOpacity);
            }
            if (hasOrder) {
                int requestedOrder = drawOrder(edit.get("drawOrder"));
                if (previous.drawOrder().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary drawOrder is unknown");
                }
                orders.put(guid, requestedOrder);
            }
            if (hasMultiplyColor) {
                Color requestedColor = color(edit.get("multiplyColor"));
                if (previous.multiplyColor().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary multiplyColor is unknown");
                }
                multiplyColors.put(guid, requestedColor);
            }
            if (hasScreenColor) {
                Color requestedColor = color(edit.get("screenColor"));
                if (previous.screenColor().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary screenColor is unknown");
                }
                screenColors.put(guid, requestedColor);
            }
        }
        var values = new ArrayList<PartKeyformValues>();
        for (var entry : tuples.entrySet()) {
            String guid = entry.getKey();
            values.add(new PartKeyformValues(
                    entry.getValue(),
                    guid,
                    Optional.ofNullable(opacities.get(guid)),
                    Optional.ofNullable(orders.get(guid)),
                    Optional.ofNullable(multiplyColors.get(guid)),
                    Optional.ofNullable(screenColors.get(guid))));
        }
        var after = new PartAuthoringSnapshot(
                before.partId(),
                before.sourceGuid(),
                before.useOffscreen(),
                before.axes(),
                before.cells(),
                before.forms().stream()
                        .map(f -> new PartAuthoringSnapshot.Form(
                                f.formGuid(),
                                opacities.getOrDefault(f.formGuid(), f.opacity()),
                                orders.containsKey(f.formGuid())
                                        ? Optional.of(orders.get(f.formGuid()))
                                        : f.drawOrder(),
                                multiplyColors.containsKey(f.formGuid())
                                        ? Optional.of(multiplyColors.get(f.formGuid()))
                                        : f.multiplyColor(),
                                screenColors.containsKey(f.formGuid())
                                        ? Optional.of(screenColors.get(f.formGuid()))
                                        : f.screenColor()))
                        .toList(),
                before.morphKeys());
        return new Part(before, after, List.copyOf(values));
    }

    private static Alias alias(AliasAuthoringSnapshot before, List<?> raw) {
        var grid = McpAuthoringBatchSupport.keyformGrid(before);
        var opacities = new HashMap<String, Float>();
        var orders = new HashMap<String, Integer>();
        var multiplyColors = new HashMap<String, Color>();
        var screenColors = new HashMap<String, Color>();
        var tuples = new LinkedHashMap<String, List<AliasAuthoringSnapshot.Coordinate>>();
        var existing = new HashMap<String, AliasAuthoringSnapshot.Form>();
        before.forms().forEach(f -> existing.put(f.formGuid(), f));
        for (Object value : raw) {
            if (!(value instanceof Map<?, ?> candidate)) throw new IllegalArgumentException("Invalid alias edit");
            boolean hasOpacity = candidate.containsKey("opacity"),
                    hasOrder = candidate.containsKey("drawOrder"),
                    hasMultiplyColor = candidate.containsKey("multiplyColor"),
                    hasScreenColor = candidate.containsKey("screenColor");
            if (!hasOpacity && !hasOrder && !hasMultiplyColor && !hasScreenColor)
                throw new IllegalArgumentException(
                        "Alias edit requires opacity, drawOrder, multiplyColor, or screenColor");
            var keys = new ArrayList<>(List.of("formGuid", "coordinates"));
            if (hasOpacity) keys.add("opacity");
            if (hasOrder) keys.add("drawOrder");
            if (hasMultiplyColor) keys.add("multiplyColor");
            if (hasScreenColor) keys.add("screenColor");
            var edit = McpAuthoringBatchSupport.keyformFields(value, keys.toArray(String[]::new));
            var coordinates = McpAuthoringBatchSupport.keyformCoordinates(edit.get("coordinates"));
            String guid = grid.target(edit, coordinates);
            var previous = existing.get(guid);
            if (previous == null) throw new IllegalArgumentException("Missing stored form");
            tuples.put(
                    guid,
                    coordinates.entrySet().stream()
                            .map(c -> new AliasAuthoringSnapshot.Coordinate(c.getKey(), c.getValue()))
                            .toList());
            if (hasOpacity) {
                float requestedOpacity = opacity(edit.get("opacity"));
                if (previous.opacity() < 0 || previous.opacity() > 1)
                    throw new UnsupportedOperationException("Unsupported stored ordinary opacity");
                opacities.put(guid, requestedOpacity);
            }
            if (hasOrder) {
                int requestedOrder = drawOrder(edit.get("drawOrder"));
                if (previous.drawOrder().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary drawOrder is unknown");
                }
                orders.put(guid, requestedOrder);
            }
            if (hasMultiplyColor) {
                Color requestedColor = color(edit.get("multiplyColor"));
                if (previous.multiplyColor().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary multiplyColor is unknown");
                }
                multiplyColors.put(guid, requestedColor);
            }
            if (hasScreenColor) {
                Color requestedColor = color(edit.get("screenColor"));
                if (previous.screenColor().isEmpty()) {
                    throw new UnsupportedOperationException("Stored ordinary screenColor is unknown");
                }
                screenColors.put(guid, requestedColor);
            }
        }
        var values = new ArrayList<AliasKeyformValues>();
        for (var entry : tuples.entrySet()) {
            String guid = entry.getKey();
            values.add(new AliasKeyformValues(
                    entry.getValue(),
                    guid,
                    Optional.ofNullable(opacities.get(guid)),
                    Optional.ofNullable(orders.get(guid)),
                    Optional.ofNullable(multiplyColors.get(guid)),
                    Optional.ofNullable(screenColors.get(guid))));
        }
        var after = new AliasAuthoringSnapshot(
                before.aliasId(),
                before.sourceGuid(),
                before.referenceObjectGuid(),
                before.useOffscreen(),
                before.axes(),
                before.cells(),
                before.forms().stream()
                        .map(f -> new AliasAuthoringSnapshot.Form(
                                f.formGuid(),
                                opacities.getOrDefault(f.formGuid(), f.opacity()),
                                orders.containsKey(f.formGuid())
                                        ? Optional.of(orders.get(f.formGuid()))
                                        : f.drawOrder(),
                                multiplyColors.containsKey(f.formGuid())
                                        ? Optional.of(multiplyColors.get(f.formGuid()))
                                        : f.multiplyColor(),
                                screenColors.containsKey(f.formGuid())
                                        ? Optional.of(screenColors.get(f.formGuid()))
                                        : f.screenColor()))
                        .toList(),
                before.morphKeys());
        return new Alias(before, after, List.copyOf(values));
    }

    /**
     * Handles apply partial rotation form.
     *
     * @param existing existing
     * @param rawForm raw form
     * @return result of apply partial rotation form
     */
    public static RotationDeformerForm applyPartialRotationForm(
            final RotationDeformerForm existing, final Object rawForm) {
        if (!(rawForm instanceof Map<?, ?> map) || map.isEmpty()) {
            throw new IllegalArgumentException("Rotation form edit must specify at least one field");
        }
        final var allowed = Set.of(
                "angle",
                "angleDelta",
                "originX",
                "originDx",
                "originY",
                "originDy",
                "scale",
                "scaleDelta",
                "reflectedX",
                "reflectedY");
        if (!allowed.containsAll(map.keySet())) {
            throw new IllegalArgumentException("Unexpected Rotation form field");
        }
        if ((map.containsKey("angle") && map.containsKey("angleDelta"))
                || (map.containsKey("originX") && map.containsKey("originDx"))
                || (map.containsKey("originY") && map.containsKey("originDy"))
                || (map.containsKey("scale") && map.containsKey("scaleDelta"))) {
            throw new IllegalArgumentException("Specify either absolute or delta field, not both");
        }
        final float angle = map.containsKey("angle")
                ? McpAuthoringBatchSupport.keyformNumber(map.get("angle"))
                : map.containsKey("angleDelta")
                        ? finiteSum(existing.angle(), McpAuthoringBatchSupport.keyformNumber(map.get("angleDelta")))
                        : existing.angle();
        final float originX = map.containsKey("originX")
                ? McpAuthoringBatchSupport.keyformNumber(map.get("originX"))
                : map.containsKey("originDx")
                        ? finiteSum(existing.originX(), McpAuthoringBatchSupport.keyformNumber(map.get("originDx")))
                        : existing.originX();
        final float originY = map.containsKey("originY")
                ? McpAuthoringBatchSupport.keyformNumber(map.get("originY"))
                : map.containsKey("originDy")
                        ? finiteSum(existing.originY(), McpAuthoringBatchSupport.keyformNumber(map.get("originDy")))
                        : existing.originY();
        final float scale = map.containsKey("scale")
                ? McpAuthoringBatchSupport.keyformNumber(map.get("scale"))
                : map.containsKey("scaleDelta")
                        ? finiteSum(existing.scale(), McpAuthoringBatchSupport.keyformNumber(map.get("scaleDelta")))
                        : existing.scale();
        if (scale <= 0.0F) {
            throw new IllegalArgumentException("Rotation scale must be positive");
        }
        final boolean reflectedX = map.containsKey("reflectedX")
                ? McpAuthoringBatchSupport.keyformBool(map.get("reflectedX"))
                : existing.reflectedX();
        final boolean reflectedY = map.containsKey("reflectedY")
                ? McpAuthoringBatchSupport.keyformBool(map.get("reflectedY"))
                : existing.reflectedY();
        return new RotationDeformerForm(angle, originX, originY, scale, reflectedX, reflectedY);
    }

    private static float finiteSum(final float base, final float delta) {
        final float sum = base + delta;
        if (!Float.isFinite(sum)) throw new IllegalArgumentException("Delta produced non-finite value");
        return sum;
    }

    /**
     * Evaluates keyform authoring eligibility entries for a snapshot.
     *
     * @param snapshot authoring snapshot to inspect
     * @return keyform eligibility records
     */
    public static List<Map<String, Object>> eligibility(Object snapshot) {
        return McpAuthoringBatchSupport.keyformEligibility(snapshot);
    }
}
