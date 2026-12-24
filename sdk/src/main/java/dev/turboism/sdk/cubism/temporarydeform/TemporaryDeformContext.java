package dev.turboism.sdk.cubism.temporarydeform;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Activation-bound context supplied to a {@link TemporaryDeformSession}.
 *
 * <p>All methods fail closed after the session deactivates or the host view changes.</p>
 */
@CubismEditor(from = "5.0.00")
public interface TemporaryDeformContext {

    /**
     * Returns the editable Warp Deformers bound to this temporary deform activation.
     *
     * @return the selected warp deformers
     */
    List<WarpDeformerTarget> selectedWarpDeformers();

    /**
     * Returns all editable deform targets (Warp Deformers, ArtMeshes, and Rotation Deformers)
     * bound to this temporary deform activation in host selection order.
     *
     * @return the selected targets
     */
    @CubismEditor(from = "5.0.00")
    default List<DeformTarget> selectedTargets() {
        throw new UnsupportedOperationException("Unified temporary deform targets are unavailable.");
    }

    /** Refreshes the Tool Details panel to reflect updated option descriptors. */
    void refreshToolDetails();

    /** Requests a modeling canvas repaint. */
    void requestRepaint();

    /** Exits the active temporary deform tool cleanly. */
    void unbind();

    /** Host object kind for a temporary deform target. */
    @CubismEditor(from = "5.0.00")
    enum TargetKind {
        /** Warp deformer option. */
        WARP_DEFORMER,
        /** Art mesh option. */
        ART_MESH,
        /** Rotation deformer option. */
        ROTATION_DEFORMER
    }

    /** Common supertype for editable objects bound to a temporary deform session. */
    @CubismEditor(from = "5.0.00")
    sealed interface DeformTarget permits WarpDeformerTarget, ArtMeshTarget, RotationDeformerTarget {

        /**
         * Returns the target object's stable identifier.
         *
         * @return the target ID
         */
        ModelObjectId targetId();

        /**
         * Returns the target's object kind.
         *
         * @return the kind
         */
        TargetKind kind();

        /**
         * Returns the modeling edit level currently active in the view (typically 1, 2, or 3).
         *
         * @return the edit level
         */
        int editLevel();
    }

    /** Native-backed handle to one selected editable Warp Deformer during a temporary deform session. */
    @CubismEditor(from = "5.0.00")
    non-sealed interface WarpDeformerTarget extends DeformTarget {

        /**
         * Returns the deformer's stable identifier.
         *
         * @return the ID
         */
        DeformerId id();

        @Override
        default ModelObjectId targetId() {
            return new ModelObjectId(id().value());
        }

        @Override
        default TargetKind kind() {
            return TargetKind.WARP_DEFORMER;
        }

        /** Returns the modeling edit level currently active in the view (typically 1, 2, or 3). */
        @Override
        int editLevel();

        /**
         * Returns the conversion-division control grid in canvas coordinates.
         *
         * @return the conversion grid
         */
        GridLayer conversionGrid();

        /**
         * Returns the Bezier control-point anchor grid in canvas coordinates when available.
         *
         * @return an optional bezier grid
         */
        Optional<GridLayer> bezierGrid();

        /**
         * Translates conversion control points relative to the current stroke baseline.
         *
         * @param deltaByPointIndex canvas-space displacement keyed by row-major point index
         */
        void applyConversionDeltas(Map<Integer, Point2> deltaByPointIndex);

        /**
         * Translates Bezier anchor points (and their tangent handles) relative to the current
         * stroke baseline, then projects the conversion division grid from the updated Bezier surface.
         *
         * @param deltaByAnchorIndex canvas-space displacement keyed by row-major anchor index
         */
        void applyBezierDeltas(Map<Integer, Point2> deltaByAnchorIndex);
    }

    /** Native-backed handle to one selected editable ArtMesh during a temporary deform session. */
    @CubismEditor(from = "5.0.00")
    non-sealed interface ArtMeshTarget extends DeformTarget {

        /**
         * Returns the ArtMesh's stable identifier.
         *
         * @return the ID
         */
        ArtMeshId id();

        @Override
        default ModelObjectId targetId() {
            return new ModelObjectId(id().value());
        }

        @Override
        default TargetKind kind() {
            return TargetKind.ART_MESH;
        }

        /**
         * Returns the ArtMesh vertex positions in canvas coordinates.
         *
         * @return the vertices
         */
        List<Point2> vertices();

        /**
         * Translates ArtMesh vertices relative to the current stroke baseline.
         *
         * @param deltaByVertexIndex canvas-space displacement keyed by vertex index
         */
        void applyVertexDeltas(Map<Integer, Point2> deltaByVertexIndex);
    }

    /** Native-backed handle to one selected editable Rotation Deformer during a temporary deform session. */
    @CubismEditor(from = "5.0.00")
    non-sealed interface RotationDeformerTarget extends DeformTarget {

        /**
         * Returns the Rotation Deformer's stable identifier.
         *
         * @return the ID
         */
        DeformerId id();

        @Override
        default ModelObjectId targetId() {
            return new ModelObjectId(id().value());
        }

        @Override
        default TargetKind kind() {
            return TargetKind.ROTATION_DEFORMER;
        }

        /**
         * Returns the Rotation Deformer's origin in canvas coordinates.
         *
         * @return the origin
         */
        Point2 origin();

        /**
         * Returns the Rotation Deformer's current rotation angle in degrees.
         *
         * @return the angle degrees
         */
        float angleDegrees();

        /**
         * Returns the Rotation Deformer's current scale factor.
         *
         * @return the scale
         */
        float scale();

        /**
         * Applies a relative origin, angle, and scale delta from the current stroke baseline.
         *
         * @param originDelta canvas-space translation to add to the baseline origin
         * @param angleDeltaDegrees rotation delta in degrees to add to the baseline angle
         * @param scaleMultiplier positive multiplier applied to the baseline scale
         */
        void applyTransformDelta(Point2 originDelta, float angleDeltaDegrees, float scaleMultiplier);
    }

    /**
     * Immutable snapshot of one 2D control-point grid in canvas coordinates.
     *
     * @param rows number of control-point rows ({@code row + 1})
     * @param columns number of control-point columns ({@code col + 1})
     * @param points row-major point list of size {@code rows * columns}
     */
    @CubismEditor(from = "5.0.00")
    record GridLayer(int rows, int columns, List<Point2> points) {
        /**
         * Creates a new {@code GridLayer} instance.
         *
         * @param rows the rows
         * @param columns the columns
         * @param points the points
         */
        public GridLayer {
            if (rows < 1 || columns < 1) {
                throw new IllegalArgumentException("rows and columns must be positive");
            }
            points = List.copyOf(Objects.requireNonNull(points, "points"));
            points.forEach(point -> Objects.requireNonNull(point, "point"));
            if ((long) rows * columns != points.size()) {
                throw new IllegalArgumentException("points size must equal rows * columns");
            }
        }
    }
}
