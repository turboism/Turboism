package dev.turboism.adapter.cubism.modeling;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.NoSuchElementException;

/** Uses the native lasso's editable objects and IPointRefEx canvas coordinates, for both point families. */
final class NativeModelingPointProjector {
    private static final float AFFINE_STEP = 1024.0f;
    private static final float AFFINE_DETERMINANT_EPSILON = 1.0e-8f;
    private static final float AFFINE_LINEARITY_ABS_TOLERANCE = 1.0e-2f;
    private static final float AFFINE_LINEARITY_REL_TOLERANCE = 1.0e-4f;

    private NativeModelingPointProjector() {}

    static Snapshot capture(VerifiedMemberResolver resolver, NativeModelingToolSessionResolver.Identity identity) {
        try (GeneratedModelingSelectionCallSites handles = GeneratedModelingSelectionCallSites.bind(resolver)) {
            return capture(handles, identity);
        }
    }

    static Snapshot capture(
            GeneratedModelingSelectionCallSites handles, NativeModelingToolSessionResolver.Identity identity) {
        final List<?> sources = list(handles.selectedObjects().invoke(identity.selector()));
        final List<Owner> owners = new ArrayList<>();
        final List<Key> keys = new ArrayList<>();
        final List<Object> pointRefs = new ArrayList<>();
        final List<Object> canvasObjects = new ArrayList<>();
        final HashSet<Key> unique = new HashSet<>();
        float[] rawCanvas = new float[64];
        long[] topologyIds = new long[32];
        int count = 0;

        for (Object source : sources) {
            if (!Boolean.TRUE.equals(handles.sourceEditable().invoke(source))) continue;
            final Object id = handles.sourceId().invoke(source);
            final Object object = handles.modelObject().invoke(identity.model(), id);
            if (object == null
                    || handles.objectSource().invoke(object) != source
                    || !Boolean.TRUE.equals(handles.viewEditable().invoke(identity.view(), object))) continue;
            final List<?> refs = list(handles.objectPoints().invoke(object));
            final Object selection = handles.sourceSelection().invoke(source);
            final Object pointSelector = handles.selectionPoints().invoke(selection);
            final int start = count;
            for (Object ref : refs) {
                final Key key = key(handles, ref);
                if (key == null) continue;
                if (key.owner != source || !handles.pointExClass().isInstance(ref) || !unique.add(key)) {
                    throw new IllegalStateException("native modeling point has mismatched or duplicate ownership");
                }
                // getAllPointRefEx() uses the current calculated form, including parent/parameter
                // deformation. e() is the exact canvas getter used by native ordinary lasso.
                final Object canvas = handles.pointCanvas().invoke(ref);
                final float canvasX = vectorCoordinate(handles.vectorX().invoke(canvas));
                final float canvasY = vectorCoordinate(handles.vectorY().invoke(canvas));
                final long topologyIdentity = key.kind == Kind.MESH
                        ? ((Number) handles.meshPointUid().invoke(ref)).longValue()
                        : key.index;
                if (count * 2 + 1 >= rawCanvas.length) {
                    rawCanvas = Arrays.copyOf(rawCanvas, rawCanvas.length * 2);
                }
                if (count >= topologyIds.length) {
                    topologyIds = Arrays.copyOf(topologyIds, topologyIds.length * 2);
                }
                rawCanvas[count * 2] = canvasX;
                rawCanvas[count * 2 + 1] = canvasY;
                topologyIds[count] = topologyIdentity;
                keys.add(key);
                pointRefs.add(ref);
                canvasObjects.add(canvas);
                count++;
            }
            if (count > start) owners.add(new Owner(source, object, pointSelector));
        }

        final float[] flatCanvas = Arrays.copyOf(rawCanvas, count * 2);
        final float[] flatPositions;
        AffineProjection affineProjection = null;
        if (count == 0) {
            flatPositions = new float[0];
        } else if (count > 3) {
            final AffineProjection fitted = AffineProjection.tryFit(handles, identity.camera());
            final float[] affineProjected = fitted == null ? null : fitted.projectAll(flatCanvas, count);
            if (affineProjected != null) {
                affineProjection = fitted;
                flatPositions = affineProjected;
            } else {
                flatPositions = projectPerPoint(handles, identity.camera(), canvasObjects, count);
            }
        } else {
            flatPositions = projectPerPoint(handles, identity.camera(), canvasObjects, count);
        }

        final List<Candidate> candidates = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            final int offset = i * 2;
            candidates.add(new Candidate(
                    keys.get(i),
                    pointRefs.get(i),
                    new Point2(flatCanvas[offset], flatCanvas[offset + 1]),
                    new Point2(flatPositions[offset], flatPositions[offset + 1]),
                    topologyIds[i]));
        }
        return new Snapshot(sources, owners, candidates, flatCanvas, flatPositions, affineProjection);
    }

    static boolean matchesCurrentTargets(
            GeneratedModelingSelectionCallSites handles,
            NativeModelingToolSessionResolver.Identity identity,
            Snapshot snapshot) {
        if (snapshot == null) return true;
        final Object rawSources = handles.selectedObjects().invoke(identity.selector());
        if (!(rawSources instanceof List<?> sources)) return false;
        final List<?> expectedSources = snapshot.selectedSources();
        if (sources.size() != expectedSources.size()) return false;
        for (int i = 0; i < sources.size(); i++) {
            if (sources.get(i) != expectedSources.get(i)) return false;
        }

        final List<Owner> expectedOwners = snapshot.owners();
        final List<Candidate> expectedCandidates = snapshot.candidates();
        final float[] expectedCanvas = snapshot.flatCanvasPositions();
        final float[] expectedPositions = snapshot.flatPositions();
        final AffineProjection affine = snapshot.affineProjection();
        int ownerIndex = 0;
        int candidateIndex = 0;
        final List<Object> perPointCanvasObjects = affine == null && !expectedCandidates.isEmpty()
                ? new ArrayList<>(expectedCandidates.size())
                : null;

        for (int s = 0; s < sources.size(); s++) {
            final Object source = sources.get(s);
            if (!Boolean.TRUE.equals(handles.sourceEditable().invoke(source))) continue;
            final Object id = handles.sourceId().invoke(source);
            final Object object = handles.modelObject().invoke(identity.model(), id);
            if (object == null
                    || handles.objectSource().invoke(object) != source
                    || !Boolean.TRUE.equals(handles.viewEditable().invoke(identity.view(), object))) continue;
            final Object rawRefs = handles.objectPoints().invoke(object);
            if (!(rawRefs instanceof List<?> refs)) return false;
            final Object selection = handles.sourceSelection().invoke(source);
            final Object pointSelector = handles.selectionPoints().invoke(selection);
            final int startCandidate = candidateIndex;
            for (int r = 0; r < refs.size(); r++) {
                final Object ref = refs.get(r);
                final Kind kind;
                final Object rawIndex;
                if (handles.meshPointClass().isInstance(ref)) {
                    kind = Kind.MESH;
                    rawIndex = handles.meshPointIndex().invoke(ref);
                } else if (handles.warpPointClass().isInstance(ref)) {
                    kind = Kind.WARP;
                    rawIndex = handles.warpPointIndex().invoke(ref);
                } else {
                    continue;
                }
                if (candidateIndex >= expectedCandidates.size()) return false;
                if (!handles.pointExClass().isInstance(ref)) return false;
                final Object pointOwner = handles.pointSource().invoke(ref);
                if (pointOwner != source || !(rawIndex instanceof Number indexNumber) || indexNumber.intValue() < 0) {
                    return false;
                }
                final int index = indexNumber.intValue();
                final Candidate expected = expectedCandidates.get(candidateIndex);
                if (expected.key().owner != pointOwner
                        || expected.key().kind != kind
                        || expected.key().index != index) {
                    return false;
                }
                final long topologyIdentity =
                        kind == Kind.MESH ? ((Number) handles.meshPointUid().invoke(ref)).longValue() : index;
                if (topologyIdentity != expected.topologyIdentity()) return false;
                final Object canvas = handles.pointCanvas().invoke(ref);
                final Object rawX = handles.vectorX().invoke(canvas);
                final Object rawY = handles.vectorY().invoke(canvas);
                if (!(rawX instanceof Number nx) || !(rawY instanceof Number ny)) return false;
                final float canvasX = nx.floatValue();
                final float canvasY = ny.floatValue();
                final int offset = candidateIndex * 2;
                if (Float.compare(canvasX, expectedCanvas[offset]) != 0
                        || Float.compare(canvasY, expectedCanvas[offset + 1]) != 0) {
                    return false;
                }
                if (perPointCanvasObjects != null) {
                    perPointCanvasObjects.add(canvas);
                }
                candidateIndex++;
            }
            if (candidateIndex > startCandidate) {
                if (ownerIndex >= expectedOwners.size()) return false;
                final Owner expectedOwner = expectedOwners.get(ownerIndex);
                if (expectedOwner.source() != source
                        || expectedOwner.object() != object
                        || expectedOwner.pointSelector() != pointSelector) {
                    return false;
                }
                ownerIndex++;
            }
        }

        if (ownerIndex != expectedOwners.size() || candidateIndex != expectedCandidates.size()) {
            return false;
        }
        if (candidateIndex == 0) {
            return true;
        }
        if (affine != null) {
            return affine.matchesCamera(handles, identity.camera());
        }
        for (int i = 0; i < candidateIndex; i++) {
            final Object projected = handles.project().invoke(identity.camera(), perPointCanvasObjects.get(i));
            final Object rawX = handles.vectorX().invoke(projected);
            final Object rawY = handles.vectorY().invoke(projected);
            if (!(rawX instanceof Number nx) || !(rawY instanceof Number ny)) return false;
            final int offset = i * 2;
            if (Float.compare(nx.floatValue(), expectedPositions[offset]) != 0
                    || Float.compare(ny.floatValue(), expectedPositions[offset + 1]) != 0) {
                return false;
            }
        }
        return true;
    }

    private static float[] projectPerPoint(
            GeneratedModelingSelectionCallSites handles,
            Object camera,
            List<Object> canvasObjects,
            int count) {
        final float[] projected = new float[count * 2];
        for (int i = 0; i < count; i++) {
            final Object component = handles.project().invoke(camera, canvasObjects.get(i));
            projected[i * 2] = vectorCoordinate(handles.vectorX().invoke(component));
            projected[i * 2 + 1] = vectorCoordinate(handles.vectorY().invoke(component));
        }
        return projected;
    }

    private static Point2 projectCamera(
            GeneratedModelingSelectionCallSites handles, Object camera, float x, float y) {
        final Object docPoint = handles.vectorCreate().construct(x, y);
        final Object componentPoint = handles.project().invoke(camera, docPoint);
        return new Point2(
                vectorCoordinate(handles.vectorX().invoke(componentPoint)),
                vectorCoordinate(handles.vectorY().invoke(componentPoint)));
    }

    private static float vectorCoordinate(Object value) {
        if (!(value instanceof Number number) || !Float.isFinite(number.floatValue())) {
            throw new IllegalStateException("native modeling point projection is not finite");
        }
        return number.floatValue();
    }

    static Key key(GeneratedModelingSelectionCallSites handles, Object ref) {
        final Kind kind;
        final Object index;
        if (handles.meshPointClass().isInstance(ref)) {
            kind = Kind.MESH;
            index = handles.meshPointIndex().invoke(ref);
        } else if (handles.warpPointClass().isInstance(ref)) {
            kind = Kind.WARP;
            index = handles.warpPointIndex().invoke(ref);
        } else {
            return null;
        }
        final Object source = handles.pointSource().invoke(ref);
        if (source == null || !(index instanceof Number number) || number.intValue() < 0) {
            throw new IllegalStateException("native modeling point identity is unavailable");
        }
        return new Key(source, kind, number.intValue());
    }

    static List<?> list(Object value) {
        if (!(value instanceof List<?> list))
            throw new IllegalStateException("native modeling point list is unavailable");
        return List.copyOf(list);
    }

    enum Kind {
        MESH,
        WARP
    }

    static final class AffineProjection {
        private final float originX;
        private final float originY;
        private final float unitXX;
        private final float unitXY;
        private final float unitYX;
        private final float unitYY;
        private final float a11;
        private final float a12;
        private final float a21;
        private final float a22;

        private AffineProjection(
                float originX,
                float originY,
                float unitXX,
                float unitXY,
                float unitYX,
                float unitYY,
                float a11,
                float a12,
                float a21,
                float a22) {
            this.originX = originX;
            this.originY = originY;
            this.unitXX = unitXX;
            this.unitXY = unitXY;
            this.unitYX = unitYX;
            this.unitYY = unitYY;
            this.a11 = a11;
            this.a12 = a12;
            this.a21 = a21;
            this.a22 = a22;
        }

        static AffineProjection tryFit(GeneratedModelingSelectionCallSites handles, Object camera) {
            final Point2 origin;
            final Point2 unitX;
            final Point2 unitY;
            final Point2 mid;
            try {
                origin = projectCamera(handles, camera, 0.0f, 0.0f);
                unitX = projectCamera(handles, camera, AFFINE_STEP, 0.0f);
                unitY = projectCamera(handles, camera, 0.0f, AFFINE_STEP);
                mid = projectCamera(handles, camera, AFFINE_STEP * 0.5f, AFFINE_STEP * 0.5f);
            } catch (RuntimeException ignored) {
                return null;
            }
            final float originX = origin.x();
            final float originY = origin.y();
            final float a11 = (unitX.x() - originX) / AFFINE_STEP;
            final float a21 = (unitX.y() - originY) / AFFINE_STEP;
            final float a12 = (unitY.x() - originX) / AFFINE_STEP;
            final float a22 = (unitY.y() - originY) / AFFINE_STEP;
            final float det = a11 * a22 - a12 * a21;
            if (!Float.isFinite(originX)
                    || !Float.isFinite(originY)
                    || !Float.isFinite(a11)
                    || !Float.isFinite(a12)
                    || !Float.isFinite(a21)
                    || !Float.isFinite(a22)
                    || !Float.isFinite(det)
                    || Math.abs(det) < AFFINE_DETERMINANT_EPSILON) {
                return null;
            }
            final float expectedMidX = originX + 0.5f * (unitX.x() - originX) + 0.5f * (unitY.x() - originX);
            final float expectedMidY = originY + 0.5f * (unitX.y() - originY) + 0.5f * (unitY.y() - originY);
            final float scaleX = Math.max(Math.abs(expectedMidX), Math.abs(mid.x()));
            final float scaleY = Math.max(Math.abs(expectedMidY), Math.abs(mid.y()));
            final float tolX = Math.max(AFFINE_LINEARITY_ABS_TOLERANCE, AFFINE_LINEARITY_REL_TOLERANCE * scaleX);
            final float tolY = Math.max(AFFINE_LINEARITY_ABS_TOLERANCE, AFFINE_LINEARITY_REL_TOLERANCE * scaleY);
            if (!Float.isFinite(expectedMidX)
                    || !Float.isFinite(expectedMidY)
                    || Math.abs(mid.x() - expectedMidX) > tolX
                    || Math.abs(mid.y() - expectedMidY) > tolY) {
                return null;
            }
            return new AffineProjection(
                    originX, originY, unitX.x(), unitX.y(), unitY.x(), unitY.y(), a11, a12, a21, a22);
        }

        float[] projectAll(float[] flatCanvas, int count) {
            final float[] projected = new float[count * 2];
            for (int offset = 0; offset < projected.length; offset += 2) {
                final float docX = flatCanvas[offset];
                final float docY = flatCanvas[offset + 1];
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

        boolean matchesCamera(GeneratedModelingSelectionCallSites handles, Object camera) {
            final Point2 origin;
            final Point2 unitX;
            final Point2 unitY;
            try {
                origin = projectCamera(handles, camera, 0.0f, 0.0f);
                unitX = projectCamera(handles, camera, AFFINE_STEP, 0.0f);
                unitY = projectCamera(handles, camera, 0.0f, AFFINE_STEP);
            } catch (RuntimeException ignored) {
                return false;
            }
            return Float.compare(origin.x(), originX) == 0
                    && Float.compare(origin.y(), originY) == 0
                    && Float.compare(unitX.x(), unitXX) == 0
                    && Float.compare(unitX.y(), unitXY) == 0
                    && Float.compare(unitY.x(), unitYX) == 0
                    && Float.compare(unitY.y(), unitYY) == 0;
        }
    }

    static final class Key {
        final Object owner;
        final Kind kind;
        final int index;

        Key(Object owner, Kind kind, int index) {
            this.owner = owner;
            this.kind = kind;
            this.index = index;
        }

        @Override
        public boolean equals(Object value) {
            return value instanceof Key other && owner == other.owner && kind == other.kind && index == other.index;
        }

        @Override
        public int hashCode() {
            return 31 * (31 * System.identityHashCode(owner) + kind.hashCode()) + index;
        }
    }

    record Owner(Object source, Object object, Object pointSelector) {}

    record Candidate(Key key, Object ref, Point2 canvas, Point2 component, long topologyIdentity) {}

    static final class Snapshot {
        private final List<?> selectedSources;
        private final List<Owner> owners;
        private final List<Candidate> candidates;
        private final float[] flatCanvasPositions;
        private final float[] flatPositions;
        private final AffineProjection affineProjection;
        private final List<Point2> positions;
        private final IdentityHashMap<Object, Object> selectorsBySource;

        Snapshot(
                List<?> selectedSources,
                List<Owner> owners,
                List<Candidate> candidates,
                float[] flatCanvasPositions,
                float[] flatPositions,
                AffineProjection affineProjection) {
            this.selectedSources = List.copyOf(selectedSources);
            this.owners = List.copyOf(owners);
            this.candidates = List.copyOf(candidates);
            this.flatCanvasPositions = flatCanvasPositions;
            this.flatPositions = flatPositions;
            this.affineProjection = affineProjection;
            final List<Point2> projected = new ArrayList<>(this.candidates.size());
            for (Candidate candidate : this.candidates) {
                projected.add(candidate.component());
            }
            this.positions = List.copyOf(projected);
            this.selectorsBySource = new IdentityHashMap<>(this.owners.size());
            for (Owner owner : this.owners) {
                this.selectorsBySource.putIfAbsent(owner.source(), owner.pointSelector());
            }
        }

        List<?> selectedSources() {
            return selectedSources;
        }

        List<Owner> owners() {
            return owners;
        }

        List<Candidate> candidates() {
            return candidates;
        }

        List<Point2> positions() {
            return positions;
        }

        float[] flatPositions() {
            return flatPositions;
        }

        float[] flatCanvasPositions() {
            return flatCanvasPositions;
        }

        AffineProjection affineProjection() {
            return affineProjection;
        }

        Object selectorFor(Object source) {
            if (!selectorsBySource.containsKey(source)) {
                throw new NoSuchElementException("native modeling owner selector not found");
            }
            return selectorsBySource.get(source);
        }

        boolean sameTargets(Snapshot other) {
            if (other == null
                    || selectedSources.size() != other.selectedSources.size()
                    || owners.size() != other.owners.size()
                    || candidates.size() != other.candidates.size()) return false;
            for (int i = 0; i < selectedSources.size(); i++) {
                if (selectedSources.get(i) != other.selectedSources.get(i)) return false;
            }
            for (int i = 0; i < owners.size(); i++) {
                final Owner a = owners.get(i), b = other.owners.get(i);
                if (a.source != b.source || a.object != b.object || a.pointSelector != b.pointSelector) return false;
            }
            for (int i = 0; i < candidates.size(); i++) {
                final Candidate a = candidates.get(i), b = other.candidates.get(i);
                if (!a.key.equals(b.key)
                        || a.topologyIdentity != b.topologyIdentity
                        || !a.canvas.equals(b.canvas)
                        || !a.component.equals(b.component)) return false;
            }
            return true;
        }
    }
}
