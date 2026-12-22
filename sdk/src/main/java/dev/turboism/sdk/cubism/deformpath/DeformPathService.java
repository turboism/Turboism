package dev.turboism.sdk.cubism.deformpath;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Manages native Cubism Deform Paths ({@code CControllerExtension}) on ArtMeshes and Warp Deformers. */
@CubismEditor
public interface DeformPathService {

    /** Reports native availability and active Deform Paths on one or all targets at the default keyform. */
    Inspection inspect(Optional<String> artMeshId);

    /** Reports native availability and active Deform Paths at the default or specified keyform. */
    default Inspection inspect(final Optional<String> artMeshId, final Optional<String> formGuid) {
        if (formGuid != null && formGuid.isPresent()) {
            throw new UnsupportedOperationException();
        }
        return inspect(artMeshId);
    }

    /** Creates and binds a native Deform Path curve on an ArtMesh or Warp Deformer. */
    CreatedCurve create(CreateRequest request);

    /** Updates control-point positions for one Deform Path curve at the default or specified keyform. */
    default UpdatedCurve updatePoints(final UpdatePointsRequest request) {
        throw new UnsupportedOperationException();
    }

    /** Removes one curve or the entire Deform Path extension from an ArtMesh or Warp Deformer. */
    RemoveResult remove(String artMeshId, Optional<String> curveId);

    /** Keeps hosts without a native provider compatible with this optional service. */
    static DeformPathService unavailable() {
        return new DeformPathService() {
            @Override
            public Inspection inspect(final Optional<String> artMeshId) {
                return new Inspection(false, List.of());
            }

            @Override
            public Inspection inspect(final Optional<String> artMeshId, final Optional<String> formGuid) {
                return new Inspection(false, List.of());
            }

            @Override
            public CreatedCurve create(final CreateRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public RemoveResult remove(final String artMeshId, final Optional<String> curveId) {
                throw new UnsupportedOperationException();
            }
        };
    }

    /** Snapshot of one Deform Path control point in ArtMesh local coordinates. */
    record ControlPoint(String id, float x, float y, boolean corner) {
        public ControlPoint {
            id = Objects.requireNonNullElse(id, "");
        }
    }

    /** Snapshot of one Deform Path curve and its ordered control points. */
    record Curve(String id, List<ControlPoint> points, boolean open, float lineWidth, float lineHardnessPercent) {
        public Curve {
            id = Objects.requireNonNullElse(id, "");
            points = List.copyOf(Objects.requireNonNull(points, "points"));
        }
    }

    /** Snapshot of all Deform Path curves attached to one ArtMesh. */
    record PathSet(String artMeshId, int editLevel, int maxBindCount, String bindMethod, List<Curve> curves) {
        public PathSet {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            bindMethod = Objects.requireNonNullElse(bindMethod, "LINE_AND_DIRECTION");
            curves = List.copyOf(Objects.requireNonNull(curves, "curves"));
        }
    }

    /** Read-only inspection result across one or all ArtMeshes. */
    record Inspection(boolean available, List<PathSet> pathSets) {
        public Inspection {
            pathSets = List.copyOf(Objects.requireNonNull(pathSets, "pathSets"));
        }
    }

    /** Creation parameters for a native Deform Path curve on one ArtMesh. */
    record CreateRequest(
            String artMeshId,
            List<Point2> points,
            boolean open,
            float lineWidth,
            float lineHardnessPercent,
            int editLevel,
            String bindMethod) {
        public CreateRequest {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            points = List.copyOf(Objects.requireNonNull(points, "points"));
            bindMethod = Objects.requireNonNullElse(bindMethod, "LINE_AND_DIRECTION");
        }
    }

    /** Readback of a newly created Deform Path curve. */
    record CreatedCurve(String artMeshId, String curveId, List<ControlPoint> points) {
        public CreatedCurve {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            curveId = Objects.requireNonNullElse(curveId, "");
            points = List.copyOf(Objects.requireNonNull(points, "points"));
        }
    }

    /** Outcome summary for removing one curve or all curves on an ArtMesh or Warp Deformer. */
    record RemoveResult(String artMeshId, int removedCurves, boolean extensionRemoved) {
        public RemoveResult {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
        }
    }

    /** Update parameters for Deform Path control points at the default or specified keyform. */
    record UpdatePointsRequest(
            String targetId, Optional<String> curveId, Optional<String> formGuid, List<Point2> points) {
        public UpdatePointsRequest {
            targetId = Objects.requireNonNull(targetId, "targetId");
            curveId = Objects.requireNonNullElse(curveId, Optional.empty());
            formGuid = Objects.requireNonNullElse(formGuid, Optional.empty());
            points = List.copyOf(Objects.requireNonNull(points, "points"));
        }
    }

    /** Readback of updated Deform Path control points for one curve and keyform. */
    record UpdatedCurve(String targetId, String curveId, Optional<String> formGuid, List<ControlPoint> points) {
        public UpdatedCurve {
            targetId = Objects.requireNonNull(targetId, "targetId");
            curveId = Objects.requireNonNullElse(curveId, "");
            formGuid = Objects.requireNonNullElse(formGuid, Optional.empty());
            points = List.copyOf(Objects.requireNonNull(points, "points"));
        }
    }
}
