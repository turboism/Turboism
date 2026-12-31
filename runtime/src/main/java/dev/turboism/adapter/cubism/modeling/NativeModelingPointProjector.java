package dev.turboism.adapter.cubism.modeling;

import static dev.turboism.mapping.selector.ModelingSelectionSelectorContract.*;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.NoSuchElementException;

/** Uses the native lasso's editable objects and IPointRefEx canvas coordinates, for both point families. */
final class NativeModelingPointProjector {
    private NativeModelingPointProjector() {}

    static Snapshot capture(VerifiedMemberResolver resolver, NativeModelingToolSessionResolver.Identity identity) {
        final List<?> sources = list(NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::modelingSelectorSelectedObjects, identity.selector()));
        final List<Owner> owners = new ArrayList<>();
        final List<Candidate> candidates = new ArrayList<>();
        final HashSet<Key> unique = new HashSet<>();
        for (Object source : sources) {
            if (!Boolean.TRUE.equals(NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::parameterControllableSourceEditableInHierarchy, source)))
                continue;
            final Object id = NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::parameterControllableSourceId, source);
            final Object object = NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::modelGetObject, identity.model(), id);
            if (object == null
                    || NativeModelingToolSessionResolver.CALL_SITES.call(
                                    resolver, GeneratedModelingToolCallSites::parameterControllableSource, object)
                            != source
                    || !Boolean.TRUE.equals(NativeModelingToolSessionResolver.CALL_SITES.call(
                            resolver,
                            GeneratedModelingToolCallSites::modelingViewEditableObject,
                            identity.view(),
                            object))) continue;
            final List<?> refs = list(NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::parameterControllableAllPoints, object));
            final Object selection = NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::parameterControllableSourceSelection, source);
            final Object pointSelector = NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::parameterSelectionPointSelector, selection);
            final int start = candidates.size();
            for (Object ref : refs) {
                final Key key = key(resolver, ref);
                if (key == null) continue;
                if (key.owner != source
                        || !NativeModelingToolSessionResolver.CALL_SITES.matchesType(
                                resolver, GeneratedModelingToolCallSites::modelingPointExClass, ref)
                        || !unique.add(key)) {
                    throw new IllegalStateException("native modeling point has mismatched or duplicate ownership");
                }
                // getAllPointRefEx() uses the current calculated form, including parent/parameter
                // deformation. e() is the exact canvas getter used by native ordinary lasso.
                final Object canvas = NativeModelingToolSessionResolver.CALL_SITES.call(
                        resolver, GeneratedModelingToolCallSites::modelingPointExCanvasPosition, ref);
                final Point2 canvasPosition = vector(resolver, canvas);
                final Point2 componentPosition = vector(
                        resolver,
                        NativeModelingToolSessionResolver.CALL_SITES.call(
                                resolver,
                                GeneratedModelingToolCallSites::cameraDocumentToComponent,
                                identity.camera(),
                                canvas));
                final long topologyIdentity = key.kind == Kind.MESH
                        ? ((Number) NativeModelingToolSessionResolver.CALL_SITES.call(
                                        resolver, GeneratedModelingToolCallSites::modelingMeshPointUid, ref))
                                .longValue()
                        : key.index;
                candidates.add(new Candidate(key, ref, canvasPosition, componentPosition, topologyIdentity));
            }
            if (candidates.size() > start) owners.add(new Owner(source, object, pointSelector));
        }
        return new Snapshot(sources, owners, candidates);
    }

    static Key key(VerifiedMemberResolver resolver, Object ref) {
        final Kind kind;
        final Object index;
        if (NativeModelingToolSessionResolver.CALL_SITES.matchesType(
                resolver, GeneratedModelingToolCallSites::modelingMeshPointClass, ref)) {
            kind = Kind.MESH;
            index = NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::modelingMeshPointIndex, ref);
        } else if (NativeModelingToolSessionResolver.CALL_SITES.matchesType(
                resolver, GeneratedModelingToolCallSites::modelingWarpPointClass, ref)) {
            kind = Kind.WARP;
            index = NativeModelingToolSessionResolver.CALL_SITES.call(
                    resolver, GeneratedModelingToolCallSites::warpPointRefIndex, ref);
        } else return null;
        final Object source = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::modelingPointSource, ref);
        if (source == null || !(index instanceof Number number) || number.intValue() < 0) {
            throw new IllegalStateException("native modeling point identity is unavailable");
        }
        return new Key(source, kind, number.intValue());
    }

    static Point2 vector(VerifiedMemberResolver resolver, Object value) {
        final Object x = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::vectorX, value);
        final Object y = NativeModelingToolSessionResolver.CALL_SITES.call(
                resolver, GeneratedModelingToolCallSites::vectorY, value);
        if (!(x instanceof Number nx)
                || !(y instanceof Number ny)
                || !Float.isFinite(nx.floatValue())
                || !Float.isFinite(ny.floatValue())) {
            throw new IllegalStateException("native modeling point projection is not finite");
        }
        return new Point2(nx.floatValue(), ny.floatValue());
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
        private final List<Point2> positions;
        private final IdentityHashMap<Object, Object> selectorsBySource;

        Snapshot(List<?> selectedSources, List<Owner> owners, List<Candidate> candidates) {
            this.selectedSources = List.copyOf(selectedSources);
            this.owners = List.copyOf(owners);
            this.candidates = List.copyOf(candidates);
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
