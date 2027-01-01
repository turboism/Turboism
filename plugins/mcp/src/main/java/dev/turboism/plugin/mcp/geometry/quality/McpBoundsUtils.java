package dev.turboism.plugin.mcp.geometry.quality;

import dev.turboism.sdk.cubism.model.ArtMeshEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/** Stateless canvas-space bounding-box utilities shared across spatial inspection and deformer auto-fitting. */
public final class McpBoundsUtils {

    private static final int COORDS_PER_VERTEX = 2;
    private static final double HALF = 0.5;

    private McpBoundsUtils() {}

    /** Cross-package type {@code Bounds}. */
    public record Bounds(double minX, double minY, double maxX, double maxY) {
        /**
         * Handles width.
         *
         * @return the result
         */
        public double width() {
            return maxX - minX;
        }

        /**
         * Handles height.
         *
         * @return the result
         */
        public double height() {
            return maxY - minY;
        }

        double centerX() {
            return (minX + maxX) * HALF;
        }

        double centerY() {
            return (minY + maxY) * HALF;
        }

        /**
         * Handles padded.
         *
         * @param paddingRatio the padding ratio
         * @return the result
         */
        public Bounds padded(final double paddingRatio) {
            final double padX = Math.max(1.0, width() * paddingRatio);
            final double padY = Math.max(1.0, height() * paddingRatio);
            return new Bounds(minX - padX, minY - padY, maxX + padX, maxY + padY);
        }
    }

    /** Cross-package type {@code MeshMeasurement}. */
    public record MeshMeasurement(int vertexCount, Optional<Bounds> bounds) {}

    /**
     * Measures canvas-space bounds safely, tolerating empty layers and deformer-nested meshes.
     *
     * @param drawable the drawable
     * @param hasParentDeformer the has parent deformer
     * @return the result
     */
    public static MeshMeasurement measureDrawable(final Drawable drawable, final boolean hasParentDeformer) {
        if (hasParentDeformer) {
            try {
                final ArtMeshEvaluationSnapshot evaluated = drawable.evaluationSnapshot();
                if (evaluated.calculatedForm().isPresent()) {
                    final List<Point2> positions =
                            evaluated.calculatedForm().get().positions();
                    final Accumulator acc = new Accumulator();
                    for (Point2 point : positions) {
                        acc.include(point.x(), point.y());
                    }
                    return new MeshMeasurement(positions.size(), acc.build());
                }
            } catch (RuntimeException ignored) {
                // Fall back to stored vertex positions when evaluated snapshot is unavailable.
            }
        }
        try {
            final FloatSequence positions = drawable.vertexPositions();
            final Accumulator acc = new Accumulator();
            final int count = positions.size();
            for (int i = 0; i + 1 < count; i += COORDS_PER_VERTEX) {
                acc.include(positions.get(i), positions.get(i + 1));
            }
            return new MeshMeasurement(count / COORDS_PER_VERTEX, acc.build());
        } catch (RuntimeException emptyOrMalformed) {
            return new MeshMeasurement(0, Optional.empty());
        }
    }

    /**
     * Reads evaluated canvas-space vertex positions as flat {@code [x0, y0, ...]} coordinates.
     *
     * <p>Prefers {@link Drawable#evaluationSnapshot()} for deformer-nested meshes so parent
     * deformer transforms are reflected, falling back to {@link Drawable#vertexPositions()}.</p>
     * @param drawable the drawable
     * @param hasParentDeformer the has parent deformer
     * @return the result
     */
    public static float[] evaluatedPositions(final Drawable drawable, final boolean hasParentDeformer) {
        if (hasParentDeformer) {
            try {
                final ArtMeshEvaluationSnapshot evaluated = drawable.evaluationSnapshot();
                if (evaluated.calculatedForm().isPresent()) {
                    final List<Point2> points = evaluated.calculatedForm().get().positions();
                    if (!points.isEmpty()) {
                        return pointsToFloatArray(points);
                    }
                }
            } catch (RuntimeException ignored) {
                // Fall back to stored vertex positions when evaluated snapshot is unavailable.
            }
        }
        try {
            final FloatSequence positions = drawable.vertexPositions();
            final float[] out = new float[positions.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = positions.get(i);
            }
            return out;
        } catch (RuntimeException emptyOrMalformed) {
            return new float[0];
        }
    }

    /**
     * Reads stored rest-pose vertex positions as flat {@code [x0, y0, ...]} coordinates for
     * deformation strain diagnostics, returning {@code null} when unavailable.
     * @param drawable the drawable
     * @return the result
     */
    public static float[] restPositions(final Drawable drawable) {
        try {
            final List<Point2> points =
                    drawable.authoringSnapshot().sourceGeometry().positions();
            if (!points.isEmpty()) {
                return pointsToFloatArray(points);
            }
        } catch (RuntimeException ignored) {
            // Fall back to current authoring geometry when stored authoring snapshot is unavailable.
        }
        try {
            final List<Point2> points = drawable.geometry().positions();
            if (!points.isEmpty()) {
                return pointsToFloatArray(points);
            }
        } catch (RuntimeException ignored) {
            // Rest geometry unavailable on this host object.
        }
        return null;
    }

    private static float[] pointsToFloatArray(final List<Point2> points) {
        final float[] out = new float[points.size() * COORDS_PER_VERTEX];
        for (int i = 0; i < points.size(); i++) {
            final Point2 point = points.get(i);
            out[i * COORDS_PER_VERTEX] = point.x();
            out[i * COORDS_PER_VERTEX + 1] = point.y();
        }
        return out;
    }

    /**
     * Computes combined canvas-space bounds across all ArtMeshes belonging to the requested Parts.
     *
     * @param model the model
     * @param partIds the part ids
     * @param includeDescendants the include descendants
     * @return the result
     */
    public static Optional<Bounds> boundsForParts(
            final CubismModel model, final List<String> partIds, final boolean includeDescendants) {
        final Set<String> scope = expandPartIds(model, partIds, includeDescendants);
        final Accumulator acc = new Accumulator();
        for (Drawable drawable : model.drawables().all()) {
            final String partId = safeParentPartId(drawable);
            if (partId == null || !scope.contains(partId)) {
                continue;
            }
            final boolean hasDeformer = safeParentDeformerId(drawable) != null;
            measureDrawable(drawable, hasDeformer).bounds().ifPresent(acc::include);
        }
        return acc.build();
    }

    /**
     * Expands root Part IDs to include descendant Part IDs when requested.
     *
     * @param model the model
     * @param rootPartIds the root part ids
     * @param includeDescendants the include descendants
     * @return the result
     */
    public static Set<String> expandPartIds(
            final CubismModel model, final List<String> rootPartIds, final boolean includeDescendants) {
        final Map<String, List<String>> childParts = new HashMap<>();
        final Set<String> knownParts = new HashSet<>();
        for (Part part : model.parts().all()) {
            final String id = part.id().value();
            knownParts.add(id);
            part.parentId()
                    .ifPresent(parent -> childParts
                            .computeIfAbsent(parent.value(), ignored -> new ArrayList<>())
                            .add(id));
        }
        for (String id : rootPartIds) {
            if (!knownParts.contains(id)) {
                throw new NoSuchElementException("Unknown part ID: " + id);
            }
        }
        final Set<String> resolved = new LinkedHashSet<>(rootPartIds);
        if (includeDescendants) {
            final ArrayDeque<String> queue = new ArrayDeque<>(rootPartIds);
            while (!queue.isEmpty()) {
                final String current = queue.poll();
                for (String child : childParts.getOrDefault(current, List.of())) {
                    if (resolved.add(child)) {
                        queue.add(child);
                    }
                }
            }
        }
        return resolved;
    }

    private static String safeParentPartId(final Drawable drawable) {
        try {
            return drawable.parentPartId().map(id -> id.value()).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String safeParentDeformerId(final Drawable drawable) {
        try {
            return drawable.parentDeformerId().map(id -> id.value()).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static final class Accumulator {
        private boolean populated;
        private double minX = Double.POSITIVE_INFINITY;
        private double minY = Double.POSITIVE_INFINITY;
        private double maxX = Double.NEGATIVE_INFINITY;
        private double maxY = Double.NEGATIVE_INFINITY;

        void include(final double x, final double y) {
            if (!Double.isFinite(x) || !Double.isFinite(y)) {
                return;
            }
            populated = true;
            if (x < minX) minX = x;
            if (y < minY) minY = y;
            if (x > maxX) maxX = x;
            if (y > maxY) maxY = y;
        }

        void include(final Bounds other) {
            include(other.minX(), other.minY());
            include(other.maxX(), other.maxY());
        }

        Optional<Bounds> build() {
            return populated ? Optional.of(new Bounds(minX, minY, maxX, maxY)) : Optional.empty();
        }
    }
}
