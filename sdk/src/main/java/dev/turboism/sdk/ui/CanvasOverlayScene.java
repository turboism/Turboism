package dev.turboism.sdk.ui;

import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable, toolkit-neutral declarative geometry scene submitted by a plugin for rendering on the
 * host modeling canvas.
 *
 * @param lineLayers polyline layers rendered under point handles
 * @param pointLayers point handle layers rendered on top of line and circle layers
 * @param circleLayers circular outline or reach-envelope layers rendered alongside line layers
 */
public record CanvasOverlayScene(
        List<LineLayer> lineLayers, List<PointLayer> pointLayers, List<CircleLayer> circleLayers) {

    /** Empty overlay scene containing no geometry. */
    public static final CanvasOverlayScene EMPTY = new CanvasOverlayScene(List.of(), List.of(), List.of());

    /**
     * Convenience constructor creating a scene with line and point layers and no circle layers.
     *
     * @param lineLayers polyline layers
     * @param pointLayers point handle layers
     */
    public CanvasOverlayScene(final List<LineLayer> lineLayers, final List<PointLayer> pointLayers) {
        this(lineLayers, pointLayers, List.of());
    }

    /**
     * Validates and defensively copies all scene layers.
     *
     * @param lineLayers polyline layers
     * @param pointLayers point handle layers
     * @param circleLayers circular outline layers
     */
    public CanvasOverlayScene {
        lineLayers = List.copyOf(Objects.requireNonNull(lineLayers, "lineLayers"));
        lineLayers.forEach(layer -> Objects.requireNonNull(layer, "lineLayer"));
        pointLayers = List.copyOf(Objects.requireNonNull(pointLayers, "pointLayers"));
        pointLayers.forEach(layer -> Objects.requireNonNull(layer, "pointLayer"));
        circleLayers = List.copyOf(Objects.requireNonNull(circleLayers, "circleLayers"));
        circleLayers.forEach(layer -> Objects.requireNonNull(layer, "circleLayer"));
    }

    /**
     * Returns whether this scene contains no line, point, or circle geometry.
     *
     * @return {@code true} when all layer lists are empty
     */
    public boolean isEmpty() {
        return lineLayers.isEmpty() && pointLayers.isEmpty() && circleLayers.isEmpty();
    }

    /**
     * One uniformly styled polyline batch rendered on the modeling canvas.
     *
     * @param polylines polylines in Cubism canvas coordinates
     * @param color stroke color
     * @param width stroke width in pixels, finite and positive
     */
    public record LineLayer(List<List<Point2>> polylines, UiColor color, float width) {

        /**
         * Validates and defensively copies polyline coordinates and styling.
         *
         * @param polylines polylines in canvas coordinates
         * @param color stroke color
         * @param width finite positive stroke width
         */
        public LineLayer {
            Objects.requireNonNull(polylines, "polylines");
            polylines = polylines.stream()
                    .map(line -> List.copyOf(Objects.requireNonNull(line, "polyline")))
                    .toList();
            color = Objects.requireNonNull(color, "color");
            if (!Float.isFinite(width) || width <= 0.0F) {
                throw new IllegalArgumentException("line width must be finite and positive");
            }
        }
    }

    /**
     * One uniformly styled control-point or handle batch rendered on the modeling canvas.
     *
     * @param points point positions in Cubism canvas coordinates
     * @param pixelSize point diameter in pixels, positive
     * @param fillColor interior fill color
     * @param borderColor outline border color
     */
    public record PointLayer(List<Point2> points, int pixelSize, UiColor fillColor, UiColor borderColor) {

        /**
         * Validates and defensively copies point positions and styling.
         *
         * @param points point positions in canvas coordinates
         * @param pixelSize positive pixel diameter
         * @param fillColor interior fill color
         * @param borderColor outline border color
         */
        public PointLayer {
            points = List.copyOf(Objects.requireNonNull(points, "points"));
            points.forEach(point -> Objects.requireNonNull(point, "point"));
            if (pixelSize <= 0) {
                throw new IllegalArgumentException("pixelSize must be positive");
            }
            fillColor = Objects.requireNonNull(fillColor, "fillColor");
            borderColor = Objects.requireNonNull(borderColor, "borderColor");
        }
    }

    /**
     * One circular outline or reach-envelope ring rendered on the modeling canvas.
     *
     * @param center circle center in Cubism canvas coordinates
     * @param radius positive finite radius in canvas units
     * @param color stroke color
     * @param width stroke width in pixels, finite and positive
     * @param segments tessellation segment count (at least 8)
     */
    public record CircleLayer(Point2 center, float radius, UiColor color, float width, int segments) {

        /** Default tessellation segment count for smooth reach-envelope circles. */
        public static final int DEFAULT_SEGMENTS = 48;

        /**
         * Convenience constructor using {@link #DEFAULT_SEGMENTS}.
         *
         * @param center circle center in canvas coordinates
         * @param radius positive finite radius in canvas units
         * @param color stroke color
         * @param width finite positive stroke width
         */
        public CircleLayer(final Point2 center, final float radius, final UiColor color, final float width) {
            this(center, radius, color, width, DEFAULT_SEGMENTS);
        }

        /**
         * Validates circle geometry and styling.
         *
         * @param center circle center in canvas coordinates
         * @param radius positive finite radius
         * @param color stroke color
         * @param width finite positive stroke width
         * @param segments segment count, at least 8
         */
        public CircleLayer {
            center = Objects.requireNonNull(center, "center");
            if (!Float.isFinite(radius) || radius <= 0.0F) {
                throw new IllegalArgumentException("circle radius must be finite and positive");
            }
            color = Objects.requireNonNull(color, "color");
            if (!Float.isFinite(width) || width <= 0.0F) {
                throw new IllegalArgumentException("circle width must be finite and positive");
            }
            if (segments < 8) {
                throw new IllegalArgumentException("circle segments must be at least 8");
            }
        }

        /**
         * Tessellates this circle into a closed polyline in Cubism canvas coordinates.
         *
         * @return closed polyline with {@code segments + 1} vertices
         */
        public List<Point2> toClosedPolyline() {
            final List<Point2> points = new ArrayList<>(segments + 1);
            final double step = (Math.PI * 2.0) / segments;
            for (int i = 0; i <= segments; i++) {
                final double angle = i == segments ? 0.0 : i * step;
                final float x = (float) (center.x() + Math.cos(angle) * radius);
                final float y = (float) (center.y() + Math.sin(angle) * radius);
                points.add(new Point2(x, y));
            }
            return List.copyOf(points);
        }
    }
}
