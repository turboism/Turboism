package dev.turboism.adapter.cubism.mesh;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;

/** Native mesh-edit vertex coordinates, projected into the brush overlay component. */
final class NativeMeshVertexProjector {
    private NativeMeshVertexProjector() {}

    static List<Point2> project(final VerifiedMemberResolver resolver, final MeshEditSessionIdentity identity) {
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            return project(handles, identity);
        }
    }

    static List<Point2> project(final GeneratedEditorMeshCallSites handles, final MeshEditSessionIdentity identity) {
        return toPointList(projectFlat(handles, identity));
    }

    static float[] projectFlat(final VerifiedMemberResolver resolver, final MeshEditSessionIdentity identity) {
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            return projectFlat(handles, identity);
        }
    }

    static float[] projectFlat(final GeneratedEditorMeshCallSites handles, final MeshEditSessionIdentity identity) {
        final float[] positions = positions(handles.editableMeshGlPositions(), identity.editableMesh());
        final Object count = handles.editableMeshPointCount().invoke(identity.editableMesh());
        if (!(count instanceof Number number) || number.intValue() < 0) {
            throw new IllegalStateException("native editable-mesh point count is unavailable");
        }
        MeshVertexProjector.validate(positions, number.intValue());
        return projectPositionsFlat(handles, identity, positions);
    }

    static List<Point2> projectPositions(
            final VerifiedMemberResolver resolver,
            final MeshEditSessionIdentity identity,
            final float[] meshPositions) {
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            return projectPositions(handles, identity, meshPositions);
        }
    }

    static List<Point2> projectPositions(
            final GeneratedEditorMeshCallSites handles,
            final MeshEditSessionIdentity identity,
            final float[] meshPositions) {
        return toPointList(projectPositionsFlat(handles, identity, meshPositions));
    }

    static float[] projectPositionsFlat(
            final GeneratedEditorMeshCallSites handles,
            final MeshEditSessionIdentity identity,
            final float[] meshPositions) {
        final int vertexCount = meshPositions.length / 2;
        MeshVertexProjector.validate(meshPositions, vertexCount);
        final float[] evaluated = canvasPositions(handles, identity, meshPositions);
        MeshVertexProjector.validate(evaluated, vertexCount);
        if (vertexCount == 0) {
            return new float[0];
        }
        if (vertexCount > 3) {
            final float[] affineProjected = tryProjectCameraAffine(handles, identity.camera(), evaluated, vertexCount);
            if (affineProjected != null) {
                return affineProjected;
            }
        }
        return projectCameraPerVertex(handles, identity.camera(), evaluated, vertexCount);
    }

    static Point2 unprojectToMesh(
            final VerifiedMemberResolver resolver,
            final MeshEditSessionIdentity identity,
            final float componentX,
            final float componentY) {
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            return unprojectToMesh(handles, identity, componentX, componentY);
        }
    }

    static Point2 unprojectToMesh(
            final GeneratedEditorMeshCallSites handles,
            final MeshEditSessionIdentity identity,
            final float componentX,
            final float componentY) {
        final Point2 document = unprojectCamera(handles, identity.camera(), componentX, componentY);
        final float[] raw = new float[] {document.x(), document.y()};
        final float[] local = localPositions(handles, identity, raw);
        return new Point2(local[0], local[1]);
    }

    static Point2 defaultMeshCenter(final VerifiedMemberResolver resolver, final MeshEditSessionIdentity identity) {
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            return defaultMeshCenter(handles, identity);
        }
    }

    static Point2 defaultMeshCenter(
            final GeneratedEditorMeshCallSites handles, final MeshEditSessionIdentity identity) {
        final float[] positions = positions(handles.editableMeshGlPositions(), identity.editableMesh());
        final Object count = handles.editableMeshPointCount().invoke(identity.editableMesh());
        if (count instanceof Number number && number.intValue() > 0 && positions.length >= 2) {
            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            final int limit = Math.min(positions.length, number.intValue() * 2);
            for (int index = 0; index + 1 < limit; index += 2) {
                final float x = positions[index];
                final float y = positions[index + 1];
                if (Float.isFinite(x) && Float.isFinite(y)) {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            }
            if (Float.isFinite(minX) && Float.isFinite(minY)) {
                return new Point2((minX + maxX) * 0.5f, (minY + maxY) * 0.5f);
            }
        }
        if (identity.component() instanceof javax.swing.JComponent component
                && component.getWidth() > 0
                && component.getHeight() > 0) {
            return unprojectToMesh(handles, identity, component.getWidth() * 0.5f, component.getHeight() * 0.5f);
        }
        return new Point2(0.0f, 0.0f);
    }

    private static float[] canvasPositions(
            final GeneratedEditorMeshCallSites handles, final MeshEditSessionIdentity identity, final float[] raw) {
        // Native lasso (Z$c.c / ac) hit-tests a Canvas copy of the staging mesh. Its converter
        // maps source triangles to the calculated form, except in source/image view modes.
        final Object mode = handles.modelingViewCurrentViewMode().invoke(identity.modelingView());
        if (mode != handles.modelingViewModeCurrentForm().readStatic()) {
            if (mode == handles.modelingViewModeSource().readStatic()
                    || mode == handles.modelingViewModeImage().readStatic()) {
                return raw;
            }
            throw new IllegalStateException("native mesh-edit view mode is unsupported");
        }
        final Object model = handles.modelingViewModel().invoke(identity.modelingView());
        final Object id = handles.parameterControllableSourceId().invoke(identity.artMesh());
        final Object artMesh = handles.modelGetObject().invoke(model, id);
        if (!handles.artMeshClass().isInstance(artMesh)
                || handles.artMeshSource().invoke(artMesh) != identity.artMesh()) {
            throw new IllegalStateException("native displayed ArtMesh does not match the mesh-edit source");
        }
        final float[] source = positions(handles.artMeshSourcePositions(), identity.artMesh());
        final Object form = handles.parameterControllableCalculatedForm().invoke(artMesh);
        final float[] current = positions(handles.artMeshFormPositions(), form);
        MeshVertexProjector.validate(current, source.length / 2);
        final Object rawIndices = handles.artMeshSourceIndices().invoke(identity.artMesh());
        if (!(rawIndices instanceof int[] indices) || indices.length % 3 != 0) {
            throw new IllegalStateException("native ArtMesh source triangles are unavailable");
        }
        for (int index : indices) {
            if (index < 0 || index >= source.length / 2) {
                throw new IllegalStateException("native ArtMesh source triangle index is out of range");
            }
        }
        final Object converter = handles.meshCoordinateConverterCreate().construct(source, current, indices, 2);
        // The direct transform overload requires an output buffer (Kotlin's default helper
        // allocates one). Preserve staging-mesh order/count, including newly added vertices.
        return positions(handles.meshCoordinateConverterTransform().invoke(converter, raw, new float[raw.length]));
    }

    private static float[] positions(final VerifiedMethodCallSite callSite, final Object target) {
        return positions(callSite.invoke(target));
    }

    private static float[] positions(final Object value) {
        if (!(value instanceof float[] positions)) {
            throw new IllegalStateException("native mesh vertex positions are unavailable");
        }
        MeshVertexProjector.validate(positions, positions.length / 2);
        return positions;
    }

    private static float[] tryProjectCameraAffine(
            final GeneratedEditorMeshCallSites handles,
            final Object camera,
            final float[] evaluated,
            final int vertexCount) {
        final Point2 origin;
        final Point2 unitX;
        final Point2 unitY;
        final float step = 1024.0f;
        try {
            origin = projectCamera(handles, camera, 0.0f, 0.0f);
            unitX = projectCamera(handles, camera, step, 0.0f);
            unitY = projectCamera(handles, camera, 0.0f, step);
        } catch (RuntimeException ignored) {
            return null;
        }
        final float originX = origin.x();
        final float originY = origin.y();
        final float a11 = (unitX.x() - originX) / step;
        final float a21 = (unitX.y() - originY) / step;
        final float a12 = (unitY.x() - originX) / step;
        final float a22 = (unitY.y() - originY) / step;
        final float det = a11 * a22 - a12 * a21;
        if (!Float.isFinite(originX)
                || !Float.isFinite(originY)
                || !Float.isFinite(a11)
                || !Float.isFinite(a12)
                || !Float.isFinite(a21)
                || !Float.isFinite(a22)
                || !Float.isFinite(det)
                || Math.abs(det) < 1.0e-8f) {
            return null;
        }
        final float[] projected = new float[vertexCount * 2];
        for (int offset = 0; offset < projected.length; offset += 2) {
            final float docX = evaluated[offset];
            final float docY = evaluated[offset + 1];
            final float compX = originX + a11 * docX + a12 * docY;
            final float compY = originY + a21 * docX + a22 * docY;
            if (!Float.isFinite(compX) || !Float.isFinite(compY)) {
                return null;
            }
            projected[offset] = compX;
            projected[offset + 1] = compY;
        }
        return projected;
    }

    private static float[] projectCameraPerVertex(
            final GeneratedEditorMeshCallSites handles,
            final Object camera,
            final float[] evaluated,
            final int vertexCount) {
        final float[] projected = new float[vertexCount * 2];
        for (int index = 0; index < vertexCount; index++) {
            final int offset = index * 2;
            final Point2 point;
            try {
                point = projectCamera(handles, camera, evaluated[offset], evaluated[offset + 1]);
            } catch (RuntimeException failure) {
                throw new IllegalStateException("camera projection failed at vertex index " + index, failure);
            }
            if (!Float.isFinite(point.x()) || !Float.isFinite(point.y())) {
                throw new IllegalStateException("camera projection is not finite at vertex index " + index);
            }
            projected[offset] = point.x();
            projected[offset + 1] = point.y();
        }
        return projected;
    }

    private static List<Point2> toPointList(final float[] flatPoints) {
        final int vertexCount = flatPoints.length / 2;
        if (vertexCount == 0) {
            return List.of();
        }
        final java.util.ArrayList<Point2> points = new java.util.ArrayList<>(vertexCount);
        for (int offset = 0; offset < flatPoints.length; offset += 2) {
            points.add(new Point2(flatPoints[offset], flatPoints[offset + 1]));
        }
        return List.copyOf(points);
    }

    private static Point2 projectCamera(
            final GeneratedEditorMeshCallSites handles, final Object camera, final float x, final float y) {
        final Object documentPoint = handles.vectorCreate().construct(x, y);
        final Object componentPoint = handles.cameraDocumentToComponent().invoke(camera, documentPoint);
        final Object rawX = handles.vectorX().invoke(componentPoint);
        final Object rawY = handles.vectorY().invoke(componentPoint);
        if (!(rawX instanceof Number componentX) || !(rawY instanceof Number componentY)) {
            throw new IllegalStateException("camera projection coordinates are unavailable");
        }
        return new Point2(componentX.floatValue(), componentY.floatValue());
    }

    static Point2 unprojectCamera(
            final VerifiedMemberResolver resolver,
            final Object camera,
            final float componentX,
            final float componentY) {
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            return unprojectCamera(handles, camera, componentX, componentY);
        }
    }

    static Point2 unprojectCamera(
            final GeneratedEditorMeshCallSites handles,
            final Object camera,
            final float componentX,
            final float componentY) {
        final Point2 origin = projectCamera(handles, camera, 0.0f, 0.0f);
        final float step = 1024.0f;
        final Point2 unitX = projectCamera(handles, camera, step, 0.0f);
        final Point2 unitY = projectCamera(handles, camera, 0.0f, step);
        final float a11 = (unitX.x() - origin.x()) / step;
        final float a21 = (unitX.y() - origin.y()) / step;
        final float a12 = (unitY.x() - origin.x()) / step;
        final float a22 = (unitY.y() - origin.y()) / step;
        final float det = a11 * a22 - a12 * a21;
        if (!Float.isFinite(det) || Math.abs(det) < 1.0e-8f) {
            throw new IllegalStateException("camera projection matrix is singular");
        }
        final float dx = componentX - origin.x();
        final float dy = componentY - origin.y();
        final float docX = (dx * a22 - a12 * dy) / det;
        final float docY = (a11 * dy - dx * a21) / det;
        if (!Float.isFinite(docX) || !Float.isFinite(docY)) {
            throw new IllegalStateException("camera unprojection coordinates are not finite");
        }
        return new Point2(docX, docY);
    }

    private static float[] localPositions(
            final GeneratedEditorMeshCallSites handles, final MeshEditSessionIdentity identity, final float[] canvas) {
        final Object mode = handles.modelingViewCurrentViewMode().invoke(identity.modelingView());
        if (mode != handles.modelingViewModeCurrentForm().readStatic()) {
            if (mode == handles.modelingViewModeSource().readStatic()
                    || mode == handles.modelingViewModeImage().readStatic()) {
                return canvas;
            }
            throw new IllegalStateException("native mesh-edit view mode is unsupported");
        }
        final Object model = handles.modelingViewModel().invoke(identity.modelingView());
        final Object id = handles.parameterControllableSourceId().invoke(identity.artMesh());
        final Object artMesh = handles.modelGetObject().invoke(model, id);
        if (!handles.artMeshClass().isInstance(artMesh)
                || handles.artMeshSource().invoke(artMesh) != identity.artMesh()) {
            throw new IllegalStateException("native displayed ArtMesh does not match the mesh-edit source");
        }
        final float[] source = positions(handles.artMeshSourcePositions(), identity.artMesh());
        final Object form = handles.parameterControllableCalculatedForm().invoke(artMesh);
        final float[] current = positions(handles.artMeshFormPositions(), form);
        MeshVertexProjector.validate(current, source.length / 2);
        if (java.util.Arrays.equals(source, current)) {
            return canvas;
        }
        final Object rawIndices = handles.artMeshSourceIndices().invoke(identity.artMesh());
        if (!(rawIndices instanceof int[] indices) || indices.length < 3 || indices.length % 3 != 0) {
            return canvas;
        }
        for (int index : indices) {
            if (index < 0 || index >= source.length / 2) {
                return canvas;
            }
        }
        try {
            final Object converter = handles.meshCoordinateConverterCreate().construct(current, source, indices, 2);
            final Object transformed =
                    handles.meshCoordinateConverterTransform().invoke(converter, canvas, new float[canvas.length]);
            if (transformed instanceof float[] values && values.length == canvas.length) {
                boolean finite = true;
                for (float v : values) {
                    if (!Float.isFinite(v)) {
                        finite = false;
                        break;
                    }
                }
                if (finite) return values;
            }
        } catch (RuntimeException ignored) {
            // Fallback to identity when the point lies outside the deformed triangulation.
        }
        return canvas;
    }
}
