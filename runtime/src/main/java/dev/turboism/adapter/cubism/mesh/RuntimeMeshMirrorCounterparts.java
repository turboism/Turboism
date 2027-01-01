package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.mesh.MeshDeletion;
import dev.turboism.sdk.cubism.mesh.MeshEdgeKind;
import dev.turboism.sdk.cubism.mesh.MeshEdgeRef;
import dev.turboism.sdk.cubism.mesh.MeshEditContribution;
import dev.turboism.sdk.cubism.mesh.MeshMirrorCounterpartResolver;
import dev.turboism.sdk.cubism.mesh.MeshPointRef;
import dev.turboism.sdk.cubism.mesh.MeshSnapshot;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Mirror counterpart resolution over the live host edit. */
public final class RuntimeMeshMirrorCounterparts {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_RESOLVE_IN_PROCESS_MESH = hostSymbol("resolveInProcess.mesh");

    private static final String HOST_RESOLVE_IN_PROCESS_SCALE = hostSymbol("resolveInProcess.scale");
    /**
     * Refuses the override: a plugin replaces its rule through its own counterpart view.
     *
     * @param resolver the refused resolver, never used
     * @return never returns; this session-wide registry keeps the framework default
     */
    public Registration overrideResolver(final MeshMirrorCounterpartResolver resolver) {
        throw new UnsupportedOperationException("resolver overrides require a per-plugin counterpart service");
    }

    /**
     * Resolves counterparts for one host deletion with the framework default rule.
     *
     * @param deletion the deletion
     * @return the mirror of
     */
    public MeshEditContribution mirrorOf(final MeshDeletion deletion) {
        return mirrorOf(deletion, null);
    }

    MeshEditContribution mirrorOf(final MeshDeletion deletion, final MeshMirrorCounterpartResolver resolver) {
        if (deletion == null) return MeshEditContribution.none();
        final NativeMeshMirrorBridge.LiveEdit live = NativeMeshMirrorBridge.liveEdit();
        if (live == null || !deletion.mirrorAxis().enabled()) return MeshEditContribution.none();
        try {
            final MeshEditContribution contribution =
                    resolver == null || deletion.points().isEmpty()
                            ? resolveInProcess(deletion, live)
                            : resolveThrough(resolver, deletion, live);
            if (resolver == null && !contribution.isEmpty()) {
                NativeMeshMirrorBridge.rememberDefaultContribution(contribution);
            }
            return contribution;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            NativeMeshMirrorBridge.diagnostic(
                    "COUNTERPART_RESOLUTION_FAILED reason=" + failure.getClass().getName());
            return MeshEditContribution.none();
        }
    }

    /** The 008 rule, evaluated against live host geometry with no per-point boundary crossing. */
    private MeshEditContribution resolveInProcess(
            final MeshDeletion deletion, final NativeMeshMirrorBridge.LiveEdit live)
            throws ReflectiveOperationException {
        final List<MeshPointRef> points = new ArrayList<>();
        final List<MeshEdgeRef> edges = new ArrayList<>();
        final Set<Object> seenPoints = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<MeshEdgeRef> seenEdges = new HashSet<>();
        for (Object context : NativeMeshMirrorBridge.contexts(live.pack())) {
            final Object mesh = NativeMeshMirrorBridge.call(context, HOST_RESOLVE_IN_PROCESS_MESH, new Class<?>[0]);
            if (mesh == null) continue;
            final MeshFrameIndex index = new MeshFrameIndex(mesh);
            final List<Object> compatibleSources = new ArrayList<>();
            final Set<Object> compatibleSourceSet = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Object source : live.sourcePoints()) {
                final Object compatible = live.pointSourcesById()
                        ? index.pointsById().get(NativeMeshMirrorBridge.pointId(source))
                        : NativeMeshMirrorBridge.compatiblePoint(mesh, source, index);
                if (compatible != null && compatibleSourceSet.add(compatible)) compatibleSources.add(compatible);
            }
            final Object scale =
                    NativeMeshMirrorBridge.call(live.pack(), HOST_RESOLVE_IN_PROCESS_SCALE, new Class<?>[0]);
            final boolean toleranceKnown = scale instanceof Number;
            final float tolerance = toleranceKnown ? ((Number) scale).floatValue() : 0f;
            for (Object compatible : compatibleSources) {
                final Object counterpart = !toleranceKnown
                        ? null
                        : NativeMeshMirrorBridge.counterpartPoint(
                                live.mirror(), compatible, mesh, live.pack(), context, tolerance, index);
                if (counterpart == null
                        || compatibleSourceSet.contains(counterpart)
                        || seenPoints.contains(counterpart)) continue;
                final int id = NativeMeshMirrorBridge.pointId(counterpart);
                final MeshPointRef ref = toRef(counterpart, id);
                if (ref != null) {
                    seenPoints.add(counterpart);
                    NativeMeshMirrorBridge.rememberDefaultCounterpart(counterpart);
                    points.add(ref);
                }
            }
            final List<Object> compatibleEdges = new ArrayList<>();
            final Set<Object> compatibleEdgeSet = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Object source : live.sourceEdges()) {
                final Object compatible = live.endpointEdgeSources()
                        ? endpointCompatibleEdge(index, source)
                        : compatibleEdge(index, source);
                if (compatible != null && compatibleEdgeSet.add(compatible)) compatibleEdges.add(compatible);
            }
            for (Object compatible : compatibleEdges) {
                final Object counterpart = !toleranceKnown
                        ? null
                        : NativeMeshMirrorBridge.counterpartEdge(
                                live.mirror(), compatible, mesh, live.pack(), context, tolerance, index);
                if (counterpart == null || compatibleEdgeSet.contains(counterpart)) continue;
                final MeshEdgeRef ref = toEdgeRef(counterpart);
                if (ref != null) {
                    NativeMeshMirrorBridge.rememberDefaultCounterpartEdge(counterpart);
                    if (seenEdges.add(ref)) edges.add(ref);
                }
            }
        }
        return points.isEmpty() && edges.isEmpty()
                ? MeshEditContribution.none()
                : new MeshEditContribution(points, edges);
    }

    private static Object compatibleEdge(final MeshFrameIndex index, final Object reference)
            throws ReflectiveOperationException {
        if (reference == null) return null;
        return index.edgeIdentity().contains(reference) ? reference : null;
    }

    /**
     * The native eraser supplies candidate-edge wrappers rather than identities from
     * {@code context.b()}. 5.3.02 reconstructs those sources by endpoint ids independently in
     * each current context; this mode is deliberately confined to the eraser dispatch so the
     * discrete edge action keeps its stricter exact-identity mesh selection.
     */
    private static Object endpointCompatibleEdge(final MeshFrameIndex index, final Object reference)
            throws ReflectiveOperationException {
        final MeshEdgeRef ref = toEdgeRef(reference);
        return ref == null ? null : liveEdge(index, ref);
    }

    /** The opt-in path: materialise the mesh and ask the plugin once per source point. */
    private MeshEditContribution resolveThrough(
            final MeshMirrorCounterpartResolver resolver,
            final MeshDeletion deletion,
            final NativeMeshMirrorBridge.LiveEdit live)
            throws ReflectiveOperationException {
        final MeshSnapshot snapshot = deletion.mesh().points().isEmpty() ? snapshot(live) : deletion.mesh();
        final List<MeshPointRef> points = new ArrayList<>();
        for (MeshPointRef source : deletion.points()) {
            final Optional<MeshPointRef> counterpart;
            try {
                counterpart = resolver.counterpart(source, snapshot, deletion.mirrorAxis());
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                NativeMeshMirrorBridge.diagnostic("COUNTERPART_OVERRIDE_FAILED reason="
                        + failure.getClass().getName());
                return MeshEditContribution.none();
            }
            if (counterpart == null || counterpart.isEmpty()) continue;
            final MeshPointRef found = counterpart.orElseThrow();
            if (points.contains(found)) continue;
            points.add(found);
        }
        return points.isEmpty() ? MeshEditContribution.none() : MeshEditContribution.ofPoints(points);
    }

    /** Copies the live mesh across the boundary; only the override path pays for this. */
    MeshSnapshot snapshot(final NativeMeshMirrorBridge.LiveEdit live) throws ReflectiveOperationException {
        final List<MeshPointRef> points = new ArrayList<>();
        final List<MeshEdgeRef> edges = new ArrayList<>();
        for (Object context : NativeMeshMirrorBridge.contexts(live.pack())) {
            final Object mesh = NativeMeshMirrorBridge.call(context, HOST_RESOLVE_IN_PROCESS_MESH, new Class<?>[0]);
            if (mesh == null) continue;
            for (Object point : NativeMeshMirrorBridge.points(mesh)) {
                final int id = NativeMeshMirrorBridge.pointId(point);
                final MeshPointRef ref = toRef(point, id);
                if (ref != null) points.add(ref);
            }
            final Object hostEdges = NativeMeshMirrorBridge.call(mesh, "getEdges", new Class<?>[0]);
            if (hostEdges instanceof Iterable<?> iterable) {
                for (Object edge : iterable) {
                    final MeshEdgeRef ref = toEdgeRef(edge);
                    if (ref != null) edges.add(ref);
                }
            }
        }
        return new MeshSnapshot(points, edges);
    }

    private static MeshPointRef toRef(final Object point, final int id) throws ReflectiveOperationException {
        if (id < 0) return null;
        final Object position = NativeMeshMirrorCounterpartOps.pointPos(point);
        if (position == null) return null;
        if (NativeMeshMirrorReflectionOps.hasVectorCoordinates(position.getClass())) {
            return new MeshPointRef(
                    id,
                    NativeMeshMirrorReflectionOps.vectorX(position),
                    NativeMeshMirrorReflectionOps.vectorY(position));
        }
        final Object x = NativeMeshMirrorBridge.call(position, "getX", new Class<?>[0]);
        final Object y = NativeMeshMirrorBridge.call(position, "getY", new Class<?>[0]);
        if (!(x instanceof Number first) || !(y instanceof Number second)) return null;
        return new MeshPointRef(id, first.floatValue(), second.floatValue());
    }

    private static MeshEdgeRef toEdgeRef(final Object edge) throws ReflectiveOperationException {
        final Integer start = NativeMeshMirrorCounterpartOps.edgeIndex1(edge);
        final Integer end = NativeMeshMirrorCounterpartOps.edgeIndex2(edge);
        if (start == null || end == null) return null;
        if (start.intValue() == end.intValue()) return null;
        return new MeshEdgeRef(start, end, MeshEdgeKind.UNKNOWN);
    }

    private static Object liveEdge(final MeshFrameIndex index, final MeshEdgeRef ref)
            throws ReflectiveOperationException {
        return index.edgesByKey().get(MeshFrameIndex.refEdgeKey(ref));
    }

    void resetSession() {
        // Resolver ownership lives in each per-plugin facade, whose disposable scope closes it.
    }
}
