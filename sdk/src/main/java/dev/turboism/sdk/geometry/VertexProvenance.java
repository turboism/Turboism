package dev.turboism.sdk.geometry;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic provenance describing how a vertex in an edited mesh derives from the original
 * mesh's vertex list.
 *
 * <p>Every output vertex produced by {@link LocalMeshTopologyKernel} carries a provenance record so
 * UVs, ordinary keyforms, morph keyforms, and Glue vertex bindings can be transferred accurately
 * without guessing spatial correspondences.</p>
 */
public sealed interface VertexProvenance
        permits VertexProvenance.Original,
                VertexProvenance.EdgeLerp,
                VertexProvenance.Barycentric,
                VertexProvenance.MergedCluster {

    /**
     * Evaluates this provenance against {@code sourcePositions} to compute the corresponding 2D
     * coordinate in the target pose or attribute space.
     *
     * @param sourcePositions vertex coordinates indexed by the pre-edit vertex indices
     * @return interpolated 2D point
     */
    Point2 interpolate(List<Point2> sourcePositions);

    /**
     * Exact preservation of an existing vertex from the source mesh.
     *
     * @param sourceVertexIndex non-negative index in the pre-edit mesh
     */
    record Original(int sourceVertexIndex) implements VertexProvenance {

        /**
         * Validates the source vertex index.
         *
         * @param sourceVertexIndex non-negative index in the pre-edit mesh
         */
        public Original {
            if (sourceVertexIndex < 0) {
                throw new IllegalArgumentException("sourceVertexIndex must be non-negative: " + sourceVertexIndex);
            }
        }

        @Override
        public Point2 interpolate(final List<Point2> sourcePositions) {
            Objects.requireNonNull(sourcePositions, "sourcePositions");
            return sourcePositions.get(sourceVertexIndex);
        }
    }

    /**
     * Linear interpolation along a pre-edit mesh edge {@code (startVertexIndex, endVertexIndex)}.
     *
     * @param startVertexIndex first endpoint index in the pre-edit mesh
     * @param endVertexIndex second endpoint index in the pre-edit mesh
     * @param t interpolation factor in {@code [0, 1]} ({@code 0} = start, {@code 1} = end)
     */
    record EdgeLerp(int startVertexIndex, int endVertexIndex, double t) implements VertexProvenance {

        /**
         * Validates endpoint indices and interpolation factor.
         *
         * @param startVertexIndex first endpoint index in the pre-edit mesh
         * @param endVertexIndex second endpoint index in the pre-edit mesh
         * @param t interpolation factor in {@code [0, 1]}
         */
        public EdgeLerp {
            if (startVertexIndex < 0 || endVertexIndex < 0) {
                throw new IllegalArgumentException("edge vertex indices must be non-negative");
            }
            if (!Double.isFinite(t) || t < 0.0 || t > 1.0) {
                throw new IllegalArgumentException("t must be finite within [0, 1]: " + t);
            }
        }

        @Override
        public Point2 interpolate(final List<Point2> sourcePositions) {
            Objects.requireNonNull(sourcePositions, "sourcePositions");
            final Point2 a = sourcePositions.get(startVertexIndex);
            final Point2 b = sourcePositions.get(endVertexIndex);
            final double oneMinusT = 1.0 - t;
            return new Point2((float) (oneMinusT * a.x() + t * b.x()), (float) (oneMinusT * a.y() + t * b.y()));
        }
    }

    /**
     * Barycentric interpolation inside a pre-edit triangle {@code (vertexA, vertexB, vertexC)}.
     *
     * @param vertexA first triangle vertex index in the pre-edit mesh
     * @param vertexB second triangle vertex index in the pre-edit mesh
     * @param vertexC third triangle vertex index in the pre-edit mesh
     * @param weightA barycentric weight for {@code vertexA}
     * @param weightB barycentric weight for {@code vertexB}
     * @param weightC barycentric weight for {@code vertexC}
     */
    record Barycentric(int vertexA, int vertexB, int vertexC, double weightA, double weightB, double weightC)
            implements VertexProvenance {

        /**
         * Validates triangle vertex indices and finite barycentric weights.
         *
         * @param vertexA first triangle vertex index
         * @param vertexB second triangle vertex index
         * @param vertexC third triangle vertex index
         * @param weightA barycentric weight for {@code vertexA}
         * @param weightB barycentric weight for {@code vertexB}
         * @param weightC barycentric weight for {@code vertexC}
         */
        public Barycentric {
            if (vertexA < 0 || vertexB < 0 || vertexC < 0) {
                throw new IllegalArgumentException("barycentric vertex indices must be non-negative");
            }
            if (!Double.isFinite(weightA) || !Double.isFinite(weightB) || !Double.isFinite(weightC)) {
                throw new IllegalArgumentException("barycentric weights must be finite");
            }
        }

        @Override
        public Point2 interpolate(final List<Point2> sourcePositions) {
            Objects.requireNonNull(sourcePositions, "sourcePositions");
            final Point2 pa = sourcePositions.get(vertexA);
            final Point2 pb = sourcePositions.get(vertexB);
            final Point2 pc = sourcePositions.get(vertexC);
            return new Point2((float) (weightA * pa.x() + weightB * pb.x() + weightC * pc.x()), (float)
                    (weightA * pa.y() + weightB * pb.y() + weightC * pc.y()));
        }
    }

    /**
     * Weighted average of a cluster of pre-edit vertices (used by merge and vertex-fan fill).
     *
     * @param sourceVertexIndices non-empty list of pre-edit vertex indices
     * @param weights non-negative finite weights paired with {@code sourceVertexIndices}
     */
    record MergedCluster(List<Integer> sourceVertexIndices, List<Double> weights) implements VertexProvenance {

        /**
         * Validates the cluster vertex indices and weights.
         *
         * @param sourceVertexIndices non-empty list of pre-edit vertex indices
         * @param weights finite weights paired with {@code sourceVertexIndices}
         */
        public MergedCluster {
            sourceVertexIndices = List.copyOf(Objects.requireNonNull(sourceVertexIndices, "sourceVertexIndices"));
            weights = List.copyOf(Objects.requireNonNull(weights, "weights"));
            if (sourceVertexIndices.isEmpty()) {
                throw new IllegalArgumentException("sourceVertexIndices must not be empty");
            }
            if (sourceVertexIndices.size() != weights.size()) {
                throw new IllegalArgumentException("sourceVertexIndices and weights must have equal size");
            }
            for (int i = 0; i < sourceVertexIndices.size(); i++) {
                final Integer idx = sourceVertexIndices.get(i);
                final Double w = weights.get(i);
                if (idx == null || idx < 0) {
                    throw new IllegalArgumentException("source vertex index must be non-negative");
                }
                if (w == null || !Double.isFinite(w)) {
                    throw new IllegalArgumentException("cluster weight must be finite");
                }
            }
        }

        @Override
        public Point2 interpolate(final List<Point2> sourcePositions) {
            Objects.requireNonNull(sourcePositions, "sourcePositions");
            double sumX = 0.0;
            double sumY = 0.0;
            for (int i = 0; i < sourceVertexIndices.size(); i++) {
                final Point2 p = sourcePositions.get(sourceVertexIndices.get(i));
                final double w = weights.get(i);
                sumX += w * p.x();
                sumY += w * p.y();
            }
            return new Point2((float) sumX, (float) sumY);
        }
    }
}
