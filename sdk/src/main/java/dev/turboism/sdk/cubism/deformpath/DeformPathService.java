package dev.turboism.sdk.cubism.deformpath;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Manages native Cubism Deform Paths ({@code CControllerExtension}) on ArtMeshes and Warp Deformers. */
@CubismEditor
public interface DeformPathService {

    /**
     * Reports native availability and active Deform Paths on one or all ArtMeshes.
     *
     * @param artMeshId the art mesh ID
     * @return the inspect
     */
    Inspection inspect(Optional<String> artMeshId);

    /**
     * Reports native availability and active Deform Paths on one or all supported targets,
     * optionally evaluated at specific keyform coordinates.
     *
     * @param request inspection filter and optional keyform coordinates, or {@code null} to inspect all targets
     * @return inspection result across matching targets
     */
    default TargetInspection inspectTarget(final InspectRequest request) {
        final InspectRequest checked = request == null ? InspectRequest.all() : request;
        if (!checked.coordinates().isEmpty()) {
            throw new UnsupportedOperationException();
        }
        if (checked.target().isPresent() && checked.target().get().type() != TargetType.ART_MESH) {
            throw new UnsupportedOperationException();
        }
        final Inspection legacy = inspect(checked.target().map(Target::id));
        final List<TargetPathSet> mapped = legacy.pathSets().stream()
                .map(set -> new TargetPathSet(
                        Target.artMesh(set.artMeshId()),
                        set.editLevel(),
                        set.maxBindCount(),
                        set.bindMethod(),
                        set.curves()))
                .toList();
        return new TargetInspection(legacy.available(), mapped);
    }

    /**
     * Creates and binds a native Deform Path curve on an ArtMesh.
     *
     * @param request the request
     * @return the resulting {@code CreatedCurve}
     */
    CreatedCurve create(CreateRequest request);

    /**
     * Creates and binds a native Deform Path curve on an ArtMesh or Warp Deformer target.
     *
     * @param request creation parameters for the target curve
     * @return readback of the created curve and control points
     */
    default TargetCreatedCurve createTarget(final TargetCreateRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.target().type() != TargetType.ART_MESH) {
            throw new UnsupportedOperationException();
        }
        final CreatedCurve created = create(new CreateRequest(
                request.target().id(),
                request.points(),
                request.open(),
                request.lineWidth(),
                request.lineHardnessPercent(),
                request.editLevel(),
                request.bindMethod()));
        return new TargetCreatedCurve(request.target(), created.curveId(), created.points());
    }

    /**
     * Updates default-keyform control-point positions for one Deform Path curve on an ArtMesh.
     *
     * @param request the request
     * @return the update points
     */
    default UpdatedCurve updatePoints(final UpdatePointsRequest request) {
        throw new UnsupportedOperationException();
    }

    /**
     * Updates control-point positions for one Deform Path curve on a target at the default or a
     * non-default keyform, optionally propagating native curve deformation to bound target geometry.
     *
     * @param request update parameters including target, curve selector, points, coordinates, and deformation mode
     * @return readback of the updated curve and affected vertex count
     */
    default TargetUpdatedCurve updateTargetPoints(final TargetUpdatePointsRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.target().type() != TargetType.ART_MESH
                || !request.coordinates().isEmpty()
                || request.propagateDeformation()) {
            throw new UnsupportedOperationException();
        }
        final UpdatedCurve updated =
                updatePoints(new UpdatePointsRequest(request.target().id(), request.curveId(), request.points()));
        return new TargetUpdatedCurve(request.target(), updated.curveId(), updated.points(), 0);
    }

    /**
     * Removes one curve or the entire Deform Path extension from an ArtMesh.
     *
     * @param artMeshId the art mesh ID
     * @param curveId the curve ID
     * @return the remove
     */
    RemoveResult remove(String artMeshId, Optional<String> curveId);

    /**
     * Removes one curve or the entire Deform Path extension from a supported target.
     *
     * @param target the target ArtMesh or Warp Deformer
     * @param curveId optional curve ID to remove, or empty to remove all curves and the extension
     * @return summary of removed curves and whether the extension was removed
     */
    default TargetRemoveResult removeTarget(final Target target, final Optional<String> curveId) {
        Objects.requireNonNull(target, "target");
        if (target.type() != TargetType.ART_MESH) {
            throw new UnsupportedOperationException();
        }
        final RemoveResult removed = remove(target.id(), curveId);
        return new TargetRemoveResult(target, removed.removedCurves(), removed.extensionRemoved());
    }

    /**
     * Keeps hosts without a native provider compatible with this optional service.
     *
     * @return the unavailable
     */
    static DeformPathService unavailable() {
        return new DeformPathService() {
            @Override
            public Inspection inspect(final Optional<String> artMeshId) {
                return new Inspection(false, List.of());
            }

            @Override
            public TargetInspection inspectTarget(final InspectRequest request) {
                return new TargetInspection(false, List.of());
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

    /** Supported Cubism object families that can host a Deform Path extension. */
    enum TargetType {
        /** An ArtMesh ({@code CArtMeshSource}). */
        ART_MESH,
        /** A Warp Deformer ({@code CWarpDeformerSource}). */
        WARP_DEFORMER
    }

    /**
     * Identifies a Deform Path target by family and Cubism object ID.
     *
     * @param type target object family
     * @param id Cubism object ID
     */
    record Target(TargetType type, String id) {
        /**
         * Validates that {@code type} and {@code id} are non-null.
         *
         * @param type target object family
         * @param id Cubism object ID
         */
        public Target {
            type = Objects.requireNonNull(type, "type");
            id = Objects.requireNonNull(id, "id");
        }

        /**
         * Creates a target referencing an ArtMesh by ID.
         *
         * @param artMeshId Cubism ArtMesh ID
         * @return ArtMesh target descriptor
         */
        public static Target artMesh(final String artMeshId) {
            return new Target(TargetType.ART_MESH, artMeshId);
        }

        /**
         * Creates a target referencing a Warp Deformer by ID.
         *
         * @param warpDeformerId Cubism Warp Deformer ID
         * @return Warp Deformer target descriptor
         */
        public static Target warpDeformer(final String warpDeformerId) {
            return new Target(TargetType.WARP_DEFORMER, warpDeformerId);
        }
    }

    /**
     * Parameter axis value identifying a keyform coordinate on a Deform Path target.
     *
     * @param parameterIdOrGuid parameter ID or GUID
     * @param value keyform parameter value
     */
    record KeyformCoordinate(String parameterIdOrGuid, float value) {
        /**
         * Validates that {@code parameterIdOrGuid} is non-null.
         *
         * @param parameterIdOrGuid parameter ID or GUID
         * @param value keyform parameter value
         */
        public KeyformCoordinate {
            parameterIdOrGuid = Objects.requireNonNull(parameterIdOrGuid, "parameterIdOrGuid");
        }
    }

    /**
     * Read-only inspection request targeting one or all supported objects at optional keyform coordinates.
     *
     * @param target optional target filter
     * @param coordinates optional keyform coordinates at which to evaluate control points
     */
    record InspectRequest(Optional<Target> target, List<KeyformCoordinate> coordinates) {
        /**
         * Normalizes null optional and coordinate list inputs.
         *
         * @param target optional target filter
         * @param coordinates optional keyform coordinates at which to evaluate control points
         */
        public InspectRequest {
            target = Objects.requireNonNullElse(target, Optional.empty());
            coordinates = List.copyOf(Objects.requireNonNullElse(coordinates, List.of()));
        }

        /**
         * Inspects all supported targets at their default keyforms.
         *
         * @return an unfiltered default-keyform inspection request
         */
        public static InspectRequest all() {
            return new InspectRequest(Optional.empty(), List.of());
        }
    }

    /**
     * Snapshot of all Deform Path curves attached to one target.
     *
     * @param target target descriptor
     * @param editLevel controller edit level
     * @param maxBindCount maximum bind count
     * @param bindMethod native bind method name
     * @param curves attached curves
     */
    record TargetPathSet(Target target, int editLevel, int maxBindCount, String bindMethod, List<Curve> curves) {
        /**
         * Normalizes null defaults and defensively copies {@code curves}.
         *
         * @param target target descriptor
         * @param editLevel controller edit level
         * @param maxBindCount maximum bind count
         * @param bindMethod native bind method name
         * @param curves attached curves
         */
        public TargetPathSet {
            target = Objects.requireNonNull(target, "target");
            bindMethod = Objects.requireNonNullElse(bindMethod, "LINE_AND_DIRECTION");
            curves = List.copyOf(Objects.requireNonNull(curves, "curves"));
        }
    }

    /**
     * Read-only inspection result across one or all supported targets.
     *
     * @param available whether native Deform Path support is available
     * @param pathSets inspected path sets per target
     */
    record TargetInspection(boolean available, List<TargetPathSet> pathSets) {
        /**
         * Defensively copies {@code pathSets}.
         *
         * @param available whether native Deform Path support is available
         * @param pathSets inspected path sets per target
         */
        public TargetInspection {
            pathSets = List.copyOf(Objects.requireNonNull(pathSets, "pathSets"));
        }
    }

    /**
     * Creation parameters for a native Deform Path curve on one target.
     *
     * @param target target descriptor
     * @param points ordered control points
     * @param open whether the curve is open
     * @param lineWidth curve line width
     * @param lineHardnessPercent curve line hardness percentage
     * @param editLevel controller edit level
     * @param bindMethod native bind method name
     */
    record TargetCreateRequest(
            Target target,
            List<Point2> points,
            boolean open,
            float lineWidth,
            float lineHardnessPercent,
            int editLevel,
            String bindMethod) {
        /**
         * Validates required fields and defensively copies {@code points}.
         *
         * @param target target descriptor
         * @param points ordered control points
         * @param open whether the curve is open
         * @param lineWidth curve line width
         * @param lineHardnessPercent curve line hardness percentage
         * @param editLevel controller edit level
         * @param bindMethod native bind method name
         */
        public TargetCreateRequest {
            target = Objects.requireNonNull(target, "target");
            points = List.copyOf(Objects.requireNonNull(points, "points"));
            bindMethod = Objects.requireNonNullElse(bindMethod, "LINE_AND_DIRECTION");
        }
    }

    /**
     * Readback of a newly created Deform Path curve on a target.
     *
     * @param target target descriptor
     * @param curveId created curve ID
     * @param points created control points
     */
    record TargetCreatedCurve(Target target, String curveId, List<ControlPoint> points) {
        /**
         * Validates required fields and defensively copies {@code points}.
         *
         * @param target target descriptor
         * @param curveId created curve ID
         * @param points created control points
         */
        public TargetCreatedCurve {
            target = Objects.requireNonNull(target, "target");
            curveId = Objects.requireNonNullElse(curveId, "");
            points = List.copyOf(Objects.requireNonNull(points, "points"));
        }
    }

    /**
     * Update parameters for Deform Path control points on a target at default or non-default
     * keyform coordinates, with optional native curve deformation propagation.
     *
     * @param target target descriptor
     * @param curveId optional curve ID selector
     * @param points replacement control point positions
     * @param coordinates optional keyform coordinates for non-default keyform deformation
     * @param propagateDeformation whether to propagate native curve deformation to bound target geometry
     */
    record TargetUpdatePointsRequest(
            Target target,
            Optional<String> curveId,
            List<Point2> points,
            List<KeyformCoordinate> coordinates,
            boolean propagateDeformation) {
        /**
         * Validates required fields and defensively copies list inputs.
         *
         * @param target target descriptor
         * @param curveId optional curve ID selector
         * @param points replacement control point positions
         * @param coordinates optional keyform coordinates for non-default keyform deformation
         * @param propagateDeformation whether to propagate native curve deformation to bound target geometry
         */
        public TargetUpdatePointsRequest {
            target = Objects.requireNonNull(target, "target");
            curveId = Objects.requireNonNullElse(curveId, Optional.empty());
            points = List.copyOf(Objects.requireNonNull(points, "points"));
            coordinates = List.copyOf(Objects.requireNonNullElse(coordinates, List.of()));
        }
    }

    /**
     * Readback of updated Deform Path control points and affected target vertices.
     *
     * @param target target descriptor
     * @param curveId updated curve ID
     * @param points updated control points
     * @param affectedVertexCount number of bound target vertices deformed by native curve propagation
     */
    record TargetUpdatedCurve(Target target, String curveId, List<ControlPoint> points, int affectedVertexCount) {
        /**
         * Validates required fields and defensively copies {@code points}.
         *
         * @param target target descriptor
         * @param curveId updated curve ID
         * @param points updated control points
         * @param affectedVertexCount number of bound target vertices deformed by native curve propagation
         */
        public TargetUpdatedCurve {
            target = Objects.requireNonNull(target, "target");
            curveId = Objects.requireNonNullElse(curveId, "");
            points = List.copyOf(Objects.requireNonNull(points, "points"));
        }
    }

    /**
     * Outcome summary for removing one curve or all curves on a target.
     *
     * @param target target descriptor
     * @param removedCurves number of removed curves
     * @param extensionRemoved whether the controller extension itself was removed
     */
    record TargetRemoveResult(Target target, int removedCurves, boolean extensionRemoved) {
        /**
         * Validates that {@code target} is non-null.
         *
         * @param target target descriptor
         * @param removedCurves number of removed curves
         * @param extensionRemoved whether the controller extension itself was removed
         */
        public TargetRemoveResult {
            target = Objects.requireNonNull(target, "target");
        }
    }

    /**
     * Snapshot of one Deform Path control point in ArtMesh local coordinates.
     *
     * @param id the ID
     * @param x the x
     * @param y the y
     * @param corner the corner
     */
    record ControlPoint(String id, float x, float y, boolean corner) {
        /**
         * Creates a new {@code ControlPoint} instance.
         *
         * @param id the ID
         * @param x the x
         * @param y the y
         * @param corner the corner
         */
        public ControlPoint {
            id = Objects.requireNonNullElse(id, "");
        }
    }

    /**
     * Snapshot of one Deform Path curve and its ordered control points.
     *
     * @param id the ID
     * @param points the points
     * @param open the open
     * @param lineWidth the line width
     * @param lineHardnessPercent the line hardness percent
     */
    record Curve(String id, List<ControlPoint> points, boolean open, float lineWidth, float lineHardnessPercent) {
        /**
         * Creates a new {@code Curve} instance.
         *
         * @param id the ID
         * @param points the points
         * @param open the open
         * @param lineWidth the line width
         * @param lineHardnessPercent the line hardness percent
         */
        public Curve {
            id = Objects.requireNonNullElse(id, "");
            points = List.copyOf(Objects.requireNonNull(points, "points"));
        }
    }

    /**
     * Snapshot of all Deform Path curves attached to one ArtMesh.
     *
     * @param artMeshId the art mesh ID
     * @param editLevel the edit level
     * @param maxBindCount the max bind count
     * @param bindMethod the bind method
     * @param curves the curves
     */
    record PathSet(String artMeshId, int editLevel, int maxBindCount, String bindMethod, List<Curve> curves) {
        /**
         * Creates a new {@code PathSet} instance.
         *
         * @param artMeshId the art mesh ID
         * @param editLevel the edit level
         * @param maxBindCount the max bind count
         * @param bindMethod the bind method
         * @param curves the curves
         */
        public PathSet {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            bindMethod = Objects.requireNonNullElse(bindMethod, "LINE_AND_DIRECTION");
            curves = List.copyOf(Objects.requireNonNull(curves, "curves"));
        }
    }

    /**
     * Read-only inspection result across one or all ArtMeshes.
     *
     * @param available the available
     * @param pathSets the path sets
     */
    record Inspection(boolean available, List<PathSet> pathSets) {
        /**
         * Creates a new {@code Inspection} instance.
         *
         * @param available the available
         * @param pathSets the path sets
         */
        public Inspection {
            pathSets = List.copyOf(Objects.requireNonNull(pathSets, "pathSets"));
        }
    }

    /**
     * Creation parameters for a native Deform Path curve on one ArtMesh.
     *
     * @param artMeshId the art mesh ID
     * @param points the points
     * @param open the open
     * @param lineWidth the line width
     * @param lineHardnessPercent the line hardness percent
     * @param editLevel the edit level
     * @param bindMethod the bind method
     */
    record CreateRequest(
            String artMeshId,
            List<Point2> points,
            boolean open,
            float lineWidth,
            float lineHardnessPercent,
            int editLevel,
            String bindMethod) {
        /**
         * Creates a new {@code CreateRequest} instance.
         *
         * @param artMeshId the art mesh ID
         * @param points the points
         * @param open the open
         * @param lineWidth the line width
         * @param lineHardnessPercent the line hardness percent
         * @param editLevel the edit level
         * @param bindMethod the bind method
         */
        public CreateRequest {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            points = List.copyOf(Objects.requireNonNull(points, "points"));
            bindMethod = Objects.requireNonNullElse(bindMethod, "LINE_AND_DIRECTION");
        }
    }

    /**
     * Readback of a newly created Deform Path curve.
     *
     * @param artMeshId the art mesh ID
     * @param curveId the curve ID
     * @param points the points
     */
    record CreatedCurve(String artMeshId, String curveId, List<ControlPoint> points) {
        /**
         * Creates a new {@code CreatedCurve} instance.
         *
         * @param artMeshId the art mesh ID
         * @param curveId the curve ID
         * @param points the points
         */
        public CreatedCurve {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            curveId = Objects.requireNonNullElse(curveId, "");
            points = List.copyOf(Objects.requireNonNull(points, "points"));
        }
    }

    /**
     * Outcome summary for removing one curve or all curves on an ArtMesh.
     *
     * @param artMeshId the art mesh ID
     * @param removedCurves the removed curves
     * @param extensionRemoved the extension removed
     */
    record RemoveResult(String artMeshId, int removedCurves, boolean extensionRemoved) {
        /**
         * Creates a new {@code RemoveResult} instance.
         *
         * @param artMeshId the art mesh ID
         * @param removedCurves the removed curves
         * @param extensionRemoved the extension removed
         */
        public RemoveResult {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
        }
    }

    /**
     * Update parameters for default-keyform Deform Path control points on one ArtMesh curve.
     *
     * @param artMeshId the art mesh ID
     * @param curveId the curve ID
     * @param points the points
     */
    record UpdatePointsRequest(String artMeshId, Optional<String> curveId, List<Point2> points) {
        /**
         * Creates a new {@code UpdatePointsRequest} instance.
         *
         * @param artMeshId the art mesh ID
         * @param curveId the curve ID
         * @param points the points
         */
        public UpdatePointsRequest {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            curveId = Objects.requireNonNullElse(curveId, Optional.empty());
            points = List.copyOf(Objects.requireNonNull(points, "points"));
        }
    }

    /**
     * Readback of updated Deform Path control points for one ArtMesh curve.
     *
     * @param artMeshId the art mesh ID
     * @param curveId the curve ID
     * @param points the points
     */
    record UpdatedCurve(String artMeshId, String curveId, List<ControlPoint> points) {
        /**
         * Creates a new {@code UpdatedCurve} instance.
         *
         * @param artMeshId the art mesh ID
         * @param curveId the curve ID
         * @param points the points
         */
        public UpdatedCurve {
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            curveId = Objects.requireNonNullElse(curveId, "");
            points = List.copyOf(Objects.requireNonNull(points, "points"));
        }
    }
}
