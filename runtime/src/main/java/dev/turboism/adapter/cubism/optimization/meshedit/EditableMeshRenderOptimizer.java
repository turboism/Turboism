package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.HashMix64;
import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Eliminates quadratic point-in-edge scans and redundant buffer dirty marks during editable-mesh
 * wireframe and point overlay rendering.
 */
public final class EditableMeshRenderOptimizer {

    private static final int COORDS_PER_VERTEX = 2;
    private static final int PACK_MIX_SHIFT = 16;
    private static final long LOW_INT_MASK = HashMix64.LOW_INT_MASK;
    private static final String MESH_EDITOR_MODE_CLASS = "com.live2d.cubism.doc.modeling.CModelingEditMode_MeshEditor";
    private static final String CCOLOR_CLASS = "com.live2d.type.CColor";

    private static final WeakIdentityMap<Object, MeshPointCache> MESH_POINT_CACHE = new WeakIdentityMap<>();
    private static final WeakIdentityMap<Object, EntityRenderState> ENTITY_RENDER_STATE = new WeakIdentityMap<>();
    private static final WeakIdentityMap<Object, AtomicLong> MESH_MUTATION_EPOCH = new WeakIdentityMap<>();
    private static final ThreadLocal<RenderPassState> RENDER_PASS = ThreadLocal.withInitial(RenderPassState::new);

    private static final AtomicInteger POINT_DIGEST_SCAN_COUNT = new AtomicInteger();
    private static final AtomicInteger EDGE_DIGEST_SCAN_COUNT = new AtomicInteger();
    private static final AtomicInteger POINT_CACHE_BUILD_COUNT = new AtomicInteger();
    private static final AtomicInteger SNAPSHOT_DIGEST_COUNT = new AtomicInteger();

    private static final ClassValue<MeshAccess> MESH_ACCESS = new ClassValue<>() {
        @Override
        protected MeshAccess computeValue(final Class<?> type) {
            return MeshAccess.resolve(type);
        }
    };
    private static final ClassValue<PointAccess> POINT_ACCESS = new ClassValue<>() {
        @Override
        protected PointAccess computeValue(final Class<?> type) {
            return PointAccess.resolve(type);
        }
    };
    private static final ClassValue<EdgeAccess> EDGE_ACCESS = new ClassValue<>() {
        @Override
        protected EdgeAccess computeValue(final Class<?> type) {
            return EdgeAccess.resolve(type);
        }
    };
    private static final ClassValue<FieldSnapshotter> FIELD_SNAPSHOTTER = new ClassValue<>() {
        @Override
        protected FieldSnapshotter computeValue(final Class<?> type) {
            return FieldSnapshotter.resolve(type);
        }
    };
    private static final ClassValue<ColorAccess> OPTIONAL_COLOR_ACCESS = new ClassValue<>() {
        @Override
        protected ColorAccess computeValue(final Class<?> type) {
            return CCOLOR_CLASS.equals(type.getName()) ? ColorAccess.resolveOrNull(type) : null;
        }
    };
    private static final ClassValue<SelectionAccess> SELECTION_ACCESS = new ClassValue<>() {
        @Override
        protected SelectionAccess computeValue(final Class<?> type) {
            return SelectionAccess.resolve(type);
        }
    };
    private static final ClassValue<PackAccess> PACK_ACCESS = new ClassValue<>() {
        @Override
        protected PackAccess computeValue(final Class<?> type) {
            return PackAccess.resolve(type);
        }
    };
    private static final ClassValue<MethodHandle> ENTITY_SET_ENABLED = new ClassValue<>() {
        @Override
        protected MethodHandle computeValue(final Class<?> type) {
            try {
                return MethodHandles.publicLookup()
                        .findVirtual(type, "setEnabled", MethodType.methodType(void.class, boolean.class))
                        .asType(MethodType.methodType(void.class, Object.class, boolean.class));
            } catch (final ReflectiveOperationException failure) {
                return null;
            }
        }
    };

    private EditableMeshRenderOptimizer() {}

    static void resetScanCountsForTest() {
        POINT_DIGEST_SCAN_COUNT.set(0);
        EDGE_DIGEST_SCAN_COUNT.set(0);
        POINT_CACHE_BUILD_COUNT.set(0);
        SNAPSHOT_DIGEST_COUNT.set(0);
    }

    static int pointDigestScanCountForTest() {
        return POINT_DIGEST_SCAN_COUNT.get();
    }

    static int edgeDigestScanCountForTest() {
        return EDGE_DIGEST_SCAN_COUNT.get();
    }

    static int pointCacheBuildCountForTest() {
        return POINT_CACHE_BUILD_COUNT.get();
    }

    static int snapshotDigestCountForTest() {
        return SNAPSHOT_DIGEST_COUNT.get();
    }

    /**
     * Records an in-place topology or coordinate mutation on a {@code GEditableMesh2} instance by
     * monotonically advancing its per-mesh invalidation epoch.
     *
     * @param mesh mutated {@code GEditableMesh2} instance
     */
    public static void onMeshMutated(final Object mesh) {
        if (mesh == null) {
            return;
        }
        final AtomicLong epoch = MESH_MUTATION_EPOCH.get(mesh);
        if (epoch != null) {
            epoch.incrementAndGet();
        } else {
            MESH_MUTATION_EPOCH
                    .computeIfAbsent(mesh, ignored -> new AtomicLong())
                    .incrementAndGet();
        }
    }

    static long currentMutationEpoch(final Object mesh) {
        final AtomicLong epoch = MESH_MUTATION_EPOCH.get(mesh);
        return epoch != null ? epoch.get() : 0L;
    }

    /**
     * Extracts connected or isolated vertex positions from an editable mesh in linear {@code O(P + E)}
     * time without boxing integers or floats.
     *
     * @param mesh editable mesh host instance
     * @param connected {@code true} for vertices attached to at least one edge; {@code false} for
     *     isolated vertices
     * @return packed {@code [x0, y0, x1, y1, ...]} coordinates or {@code null} to run fallback
     */
    public static float[] extractPointPositions(final Object mesh, final boolean connected) {
        if (mesh == null) {
            return null;
        }
        final RenderPassState pass = RENDER_PASS.get();
        try {
            final long mutationEpoch = currentMutationEpoch(mesh);
            final MeshAccess ma = MESH_ACCESS.get(mesh.getClass());
            final int posVer = (int) ma.posVersion.invokeExact(mesh);
            final int edgeVer = (int) ma.edgeVersion.invokeExact(mesh);
            final List<?> points = (List<?>) ma.getPoints.invokeExact(mesh);
            final List<?> edges = (List<?>) ma.getEdges.invokeExact(mesh);
            final int pointCount = points.size();
            final int edgeCount = edges.size();
            if (!connected
                    && pass.active
                    && !pass.isolatedCacheConsumed
                    && pass.mesh == mesh
                    && pass.builtPointCache != null
                    && pass.builtPointCache.matches(posVer, edgeVer, pointCount, edgeCount)
                    && pass.builtPointCache.mutationEpoch == mutationEpoch) {
                pass.isolatedCacheConsumed = true;
                return pass.builtPointCache.isolatedPositions;
            }
            final RenderPassState digestPass;
            if (connected && pass.active && !pass.extractConnectedConsumed && pass.mesh == mesh) {
                pass.extractConnectedConsumed = true;
                digestPass = pass;
            } else {
                digestPass = null;
            }
            final MeshPointCache resolved =
                    resolveMeshPointCache(mesh, posVer, edgeVer, mutationEpoch, points, edges, digestPass);
            if (connected && digestPass != null) {
                pass.recordBuiltPointCache(resolved);
            }
            return connected ? resolved.connectedPositions : resolved.isolatedPositions;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            pass.clear();
            return null;
        }
    }

    private static MeshPointCache resolveMeshPointCache(
            final Object mesh,
            final int posVer,
            final int edgeVer,
            final long mutationEpoch,
            final List<?> points,
            final List<?> edges,
            final RenderPassState reusePass)
            throws Throwable {
        final int pointCount = points.size();
        final int edgeCount = edges.size();
        final boolean epochActive = MeshEditTopologyPatcher.isEditableMeshPatched();
        final MeshPointCache cached = MESH_POINT_CACHE.get(mesh);
        if (cached != null && cached.matches(posVer, edgeVer, pointCount, edgeCount)) {
            if (epochActive && cached.epochTrusted) {
                if (cached.mutationEpoch == mutationEpoch) {
                    return cached;
                }
            } else {
                final boolean canReusePointDigest = reusePass != null
                        && reusePass.hasPointDigest
                        && reusePass.pointMetaValid
                        && reusePass.posVer == posVer
                        && reusePass.pointCount == pointCount;
                final long coordDigest = canReusePointDigest ? reusePass.pointDigest : computePointDigest(points);
                if (cached.coordDigest == coordDigest) {
                    final boolean canReuseEdgeDigest = reusePass != null
                            && reusePass.hasEdgeDigest
                            && reusePass.edgeMetaValid
                            && reusePass.edgeVer == edgeVer
                            && reusePass.edgeCount == edgeCount;
                    final long edgeDigest = canReuseEdgeDigest ? reusePass.edgeDigest : computeEdgeDigest(edges);
                    if (cached.edgeDigest == edgeDigest) {
                        return cached;
                    }
                }
            }
        }

        POINT_CACHE_BUILD_COUNT.incrementAndGet();

        final boolean[] connectedMask = new boolean[pointCount];
        BitSet overflowMask = null;
        EdgeAccess ea = null;
        long edgeDigest = edgeCount == 0 ? 0L : MeshArrayFingerprint.mix(edgeCount);
        for (int e = 0; e < edgeCount; e++) {
            final Object edge = edges.get(e);
            if (ea == null) {
                ea = EDGE_ACCESS.get(edge.getClass());
            }
            final int i1 = (int) ea.getIndex1.invokeExact(edge);
            final int i2 = (int) ea.getIndex2.invokeExact(edge);
            final int typeOrd = System.identityHashCode(ea.getType.invokeExact(edge));
            edgeDigest = MeshArrayFingerprint.mix(
                    edgeDigest ^ (((long) i1) << Integer.SIZE) ^ (i2 & LOW_INT_MASK) ^ typeOrd);
            overflowMask = markVertex(connectedMask, overflowMask, pointCount, i1);
            overflowMask = markVertex(connectedMask, overflowMask, pointCount, i2);
        }

        PointAccess pa = null;
        int connectedCount = 0;
        for (int p = 0; p < pointCount; p++) {
            final Object pt = points.get(p);
            if (pa == null) {
                pa = POINT_ACCESS.get(pt.getClass());
            }
            final int pointIdx = (int) pa.getIndex.invokeExact(pt);
            if (isMarked(connectedMask, overflowMask, pointCount, pointIdx)) {
                connectedCount++;
            }
        }

        final int isolatedCount = pointCount - connectedCount;
        final float[] connectedArr = new float[connectedCount * COORDS_PER_VERTEX];
        final float[] isolatedArr = new float[isolatedCount * COORDS_PER_VERTEX];
        long coordDigest = pointCount == 0 ? 0L : MeshArrayFingerprint.mix(pointCount);
        int cOff = 0;
        int iOff = 0;
        for (int p = 0; p < pointCount; p++) {
            final Object pt = points.get(p);
            final int pointIdx = (int) pa.getIndex.invokeExact(pt);
            final float x = (float) pa.getX.invokeExact(pt);
            final float y = (float) pa.getY.invokeExact(pt);
            coordDigest = MeshArrayFingerprint.mixPoint(coordDigest, x, y, (long) pointIdx << PACK_MIX_SHIFT);
            if (isMarked(connectedMask, overflowMask, pointCount, pointIdx)) {
                connectedArr[cOff++] = x;
                connectedArr[cOff++] = y;
            } else {
                isolatedArr[iOff++] = x;
                isolatedArr[iOff++] = y;
            }
        }

        final MeshPointCache next = new MeshPointCache(
                posVer,
                edgeVer,
                pointCount,
                edgeCount,
                mutationEpoch,
                epochActive,
                coordDigest,
                edgeDigest,
                connectedArr,
                isolatedArr);
        MESH_POINT_CACHE.put(mesh, next);
        return next;
    }

    /**
     * Checks whether the non-selection wireframe and point buffers on a {@code DrawEntity_EditableMesh}
     * match the previous rendered frame, preserving disabled highlight entity state when empty.
     *
     * @param entity {@code DrawEntity_EditableMesh} instance
     * @param mesh current {@code GEditableMesh2}
     * @param baseSetting {@code DrawEntity_EditableMesh$a}
     * @param drawSetting {@code DrawEntity_EditableMesh$c}
     * @param highlightEntity nullable {@code eArtMeshPointHighlight} entity
     * @return {@code true} if lines and base point buffers can stay untouched
     */
    public static boolean isOverlayCacheValid(
            final Object entity,
            final Object mesh,
            final Object baseSetting,
            final Object drawSetting,
            final Object highlightEntity) {
        final RenderPassState pass = RENDER_PASS.get();
        pass.clear();
        if (entity == null || mesh == null || drawSetting == null) {
            return false;
        }
        pass.begin(entity, mesh, baseSetting, drawSetting);
        final EntityRenderState state = ENTITY_RENDER_STATE.get(entity);
        if (state == null || !state.overlayValid) {
            return false;
        }
        try {
            if (state.overlayMesh.get() != mesh) {
                return false;
            }
            final boolean epochActive = MeshEditTopologyPatcher.isEditableMeshPatched();
            final long mutationEpoch = currentMutationEpoch(mesh);
            if (epochActive && state.overlayEpochTrusted && state.overlayMutationEpoch != mutationEpoch) {
                return false;
            }
            final MeshAccess ma = MESH_ACCESS.get(mesh.getClass());
            final int posVer = (int) ma.posVersion.invokeExact(mesh);
            if (state.overlayPosVer != posVer) {
                return false;
            }
            final int edgeVer = (int) ma.edgeVersion.invokeExact(mesh);
            if (state.overlayEdgeVer != edgeVer) {
                return false;
            }
            final List<?> points = (List<?>) ma.getPoints.invokeExact(mesh);
            final int pointCount = points.size();
            if (state.overlayPointCount != pointCount) {
                return false;
            }
            final List<?> edges = (List<?>) ma.getEdges.invokeExact(mesh);
            final int edgeCount = edges.size();
            if (state.overlayEdgeCount != edgeCount) {
                return false;
            }
            pass.recordMeshMetadata(posVer, edgeVer, pointCount, edgeCount);
            final long baseDigest = snapshotDigest(baseSetting);
            pass.recordBaseDigest(baseDigest);
            if (state.overlayBaseDigest != baseDigest) {
                return false;
            }
            final long drawDigest = snapshotDigest(drawSetting);
            pass.recordDrawDigest(drawDigest);
            if (state.overlayDrawDigest != drawDigest) {
                return false;
            }
            if (!epochActive || !state.overlayEpochTrusted) {
                final long pointDigest = computePointDigest(points);
                pass.recordPointDigest(pointDigest);
                if (state.overlayPointDigest != pointDigest) {
                    return false;
                }
                final long edgeDigest = computeEdgeDigest(edges);
                pass.recordEdgeDigest(edgeDigest);
                if (state.overlayEdgeDigest != edgeDigest) {
                    return false;
                }
            }
            if (highlightEntity != null && state.overlayIsolatedEmpty) {
                setEntityEnabled(highlightEntity, false);
            }
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            pass.clear();
            return false;
        }
    }

    /**
     * Records a completed overlay geometry and material build on a {@code DrawEntity_EditableMesh}.
     *
     * @param entity {@code DrawEntity_EditableMesh} instance
     * @param mesh rendered {@code GEditableMesh2}
     * @param baseSetting {@code DrawEntity_EditableMesh$a}
     * @param drawSetting {@code DrawEntity_EditableMesh$c}
     */
    public static void recordOverlayUpdate(
            final Object entity, final Object mesh, final Object baseSetting, final Object drawSetting) {
        final RenderPassState pass = RENDER_PASS.get();
        if (entity == null || mesh == null || drawSetting == null) {
            return;
        }
        try {
            final EntityRenderState state =
                    ENTITY_RENDER_STATE.computeIfAbsent(entity, ignored -> new EntityRenderState());
            final long mutationEpoch = currentMutationEpoch(mesh);
            final MeshAccess ma = MESH_ACCESS.get(mesh.getClass());
            final int posVer = (int) ma.posVersion.invokeExact(mesh);
            final int edgeVer = (int) ma.edgeVersion.invokeExact(mesh);
            final List<?> points = (List<?>) ma.getPoints.invokeExact(mesh);
            final List<?> edges = (List<?>) ma.getEdges.invokeExact(mesh);
            final int pointCount = points.size();
            final int edgeCount = edges.size();
            final boolean matchesPass = pass.active && pass.entity == entity && pass.mesh == mesh;
            final MeshPointCache pointCache;
            if (matchesPass
                    && !pass.overlayRecordConsumed
                    && pass.builtPointCache != null
                    && pass.builtPointCache.matches(posVer, edgeVer, pointCount, edgeCount)
                    && pass.builtPointCache.mutationEpoch == mutationEpoch) {
                pass.overlayRecordConsumed = true;
                pointCache = pass.builtPointCache;
            } else {
                pointCache = resolveMeshPointCache(mesh, posVer, edgeVer, mutationEpoch, points, edges, null);
                if (matchesPass && !pass.overlayRecordConsumed) {
                    pass.overlayRecordConsumed = true;
                    pass.recordBuiltPointCache(pointCache);
                }
            }
            final long baseDigest = matchesPass && pass.baseSetting == baseSetting && pass.hasBaseDigest
                    ? pass.baseDigest
                    : snapshotDigest(baseSetting);
            final long drawDigest;
            if (matchesPass && pass.drawSetting == drawSetting && pass.hasDrawDigest) {
                drawDigest = pass.drawDigest;
            } else {
                drawDigest = snapshotDigest(drawSetting);
                if (matchesPass && pass.drawSetting == drawSetting) {
                    pass.recordDrawDigest(drawDigest);
                }
            }
            state.overlayMesh = new WeakReference<>(mesh);
            state.overlayPosVer = pointCache.posVer;
            state.overlayEdgeVer = pointCache.edgeVer;
            state.overlayPointCount = pointCache.pointCount;
            state.overlayEdgeCount = pointCache.edgeCount;
            state.overlayMutationEpoch = pointCache.mutationEpoch;
            state.overlayEpochTrusted = pointCache.epochTrusted;
            state.overlayPointDigest = pointCache.coordDigest;
            state.overlayEdgeDigest = pointCache.edgeDigest;
            state.overlayBaseDigest = baseDigest;
            state.overlayDrawDigest = drawDigest;
            state.overlayIsolatedEmpty = pointCache.isolatedPositions.length == 0;
            state.overlayValid = true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            pass.clear();
        }
    }

    /**
     * Checks whether selected-point buffers on a {@code DrawEntity_EditableMesh} match the previous
     * rendered frame, keeping disabled selection entity state accurate when empty.
     *
     * @param entity {@code DrawEntity_EditableMesh} instance
     * @param pack action context pack
     * @param mesh current {@code GEditableMesh2}
     * @param selection nullable {@code GEditableMeshSelection}
     * @param drawSetting {@code DrawEntity_EditableMesh$c}
     * @param selectedEntity {@code eArtMeshSelectedPoint} entity
     * @return {@code true} if selected-point buffers and material colors match the last build
     */
    public static boolean isSelectionCacheValid(
            final Object entity,
            final Object pack,
            final Object mesh,
            final Object selection,
            final Object drawSetting,
            final Object selectedEntity) {
        final RenderPassState pass = RENDER_PASS.get();
        if (entity == null || mesh == null || drawSetting == null) {
            pass.clear();
            return false;
        }
        final EntityRenderState state = ENTITY_RENDER_STATE.get(entity);
        if (state == null || !state.selectionValid) {
            return false;
        }
        try {
            if (state.selectionMesh.get() != mesh) {
                return false;
            }
            final Object editMode =
                    pack != null ? PACK_ACCESS.get(pack.getClass()).resolveEditMode(pack) : null;
            if (state.selectionEditMode.get() != editMode) {
                return false;
            }
            final boolean epochActive = MeshEditTopologyPatcher.isEditableMeshPatched();
            final long mutationEpoch = currentMutationEpoch(mesh);
            final MeshAccess ma = MESH_ACCESS.get(mesh.getClass());
            final int posVer = (int) ma.posVersion.invokeExact(mesh);
            if (state.selectionPosVer != posVer) {
                return false;
            }
            final List<?> points = (List<?>) ma.getPoints.invokeExact(mesh);
            final int pointCount = points.size();
            if (state.selectionPointCount != pointCount) {
                return false;
            }
            final boolean canReusePass = pass.active
                    && !pass.selectionCheckConsumed
                    && pass.entity == entity
                    && pass.mesh == mesh
                    && pass.drawSetting == drawSetting;
            if (canReusePass) {
                pass.selectionCheckConsumed = true;
            }
            final long drawDigest;
            if (canReusePass && pass.hasDrawDigest) {
                drawDigest = pass.drawDigest;
            } else {
                drawDigest = snapshotDigest(drawSetting);
                if (canReusePass) {
                    pass.recordDrawDigest(drawDigest);
                }
            }
            if (state.selectionDrawDigest != drawDigest) {
                return false;
            }
            final long selDigest = selectionDigest(selection);
            if (canReusePass) {
                pass.recordSelectionDigest(selection, selDigest);
            }
            if (state.selectionDigest != selDigest) {
                return false;
            }
            final boolean epochMatched =
                    epochActive && state.selectionEpochTrusted && state.selectionMutationEpoch == mutationEpoch;
            if (!epochMatched) {
                final long pointDigest;
                if (canReusePass
                        && pass.hasPointDigest
                        && pass.pointMetaValid
                        && pass.posVer == posVer
                        && pass.pointCount == pointCount) {
                    pointDigest = pass.pointDigest;
                } else {
                    pointDigest = computePointDigest(points);
                    if (canReusePass) {
                        pass.recordPointMetadataAndDigest(posVer, pointCount, pointDigest);
                    }
                }
                if (state.selectionPointDigest != pointDigest) {
                    return false;
                }
                if (epochActive) {
                    state.selectionMutationEpoch = mutationEpoch;
                    state.selectionEpochTrusted = true;
                }
            }
            if (selectedEntity != null && state.selectionEmpty && state.selectionWasMeshEditor) {
                setEntityEnabled(selectedEntity, false);
            }
            pass.clear();
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            pass.clear();
            return false;
        }
    }

    /**
     * Records a completed selected-point buffer update on a {@code DrawEntity_EditableMesh}.
     *
     * @param entity {@code DrawEntity_EditableMesh} instance
     * @param pack action context pack
     * @param mesh rendered {@code GEditableMesh2}
     * @param selection nullable {@code GEditableMeshSelection}
     * @param drawSetting {@code DrawEntity_EditableMesh$c}
     */
    public static void recordSelectionUpdate(
            final Object entity,
            final Object pack,
            final Object mesh,
            final Object selection,
            final Object drawSetting) {
        final RenderPassState pass = RENDER_PASS.get();
        if (entity == null || mesh == null || drawSetting == null) {
            pass.clear();
            return;
        }
        try {
            final EntityRenderState state =
                    ENTITY_RENDER_STATE.computeIfAbsent(entity, ignored -> new EntityRenderState());
            final boolean epochActive = MeshEditTopologyPatcher.isEditableMeshPatched();
            final long mutationEpoch = currentMutationEpoch(mesh);
            final MeshAccess ma = MESH_ACCESS.get(mesh.getClass());
            final int posVer = (int) ma.posVersion.invokeExact(mesh);
            final List<?> points = (List<?>) ma.getPoints.invokeExact(mesh);
            final int pointCount = points.size();
            final Object editMode =
                    pack != null ? PACK_ACCESS.get(pack.getClass()).resolveEditMode(pack) : null;
            final boolean canReusePass = pass.active
                    && !pass.selectionRecordConsumed
                    && pass.entity == entity
                    && pass.mesh == mesh
                    && pass.drawSetting == drawSetting;
            if (canReusePass) {
                pass.selectionRecordConsumed = true;
            }
            final long pointDigest;
            if (canReusePass
                    && pass.hasPointDigest
                    && pass.pointMetaValid
                    && pass.posVer == posVer
                    && pass.pointCount == pointCount) {
                pointDigest = pass.pointDigest;
            } else {
                final MeshPointCache cached = epochActive ? MESH_POINT_CACHE.get(mesh) : null;
                if (cached != null
                        && cached.epochTrusted
                        && cached.mutationEpoch == mutationEpoch
                        && cached.posVer == posVer
                        && cached.pointCount == pointCount) {
                    pointDigest = cached.coordDigest;
                } else {
                    pointDigest = computePointDigest(points);
                }
            }
            final long drawDigest = canReusePass && pass.hasDrawDigest ? pass.drawDigest : snapshotDigest(drawSetting);
            final long selDigest = canReusePass && pass.hasSelectionDigest && pass.selection == selection
                    ? pass.selectionDigest
                    : selectionDigest(selection);
            state.selectionMesh = new WeakReference<>(mesh);
            state.selectionPosVer = posVer;
            state.selectionPointCount = pointCount;
            state.selectionMutationEpoch = mutationEpoch;
            state.selectionEpochTrusted = epochActive;
            state.selectionPointDigest = pointDigest;
            state.selectionDrawDigest = drawDigest;
            state.selectionDigest = selDigest;
            state.selectionEditMode = new WeakReference<>(editMode);
            state.selectionWasMeshEditor = editMode != null
                    && MESH_EDITOR_MODE_CLASS.equals(editMode.getClass().getName());
            state.selectionEmpty = selectedCountOf(selection) < 1;
            state.selectionValid = true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        } finally {
            pass.clear();
        }
    }

    /**
     * Clears cached render state when an entity is disabled so the next enabled frame updates.
     *
     * @param entity {@code DrawEntity_EditableMesh} instance
     */
    public static void invalidateRenderState(final Object entity) {
        RENDER_PASS.get().clear();
        if (entity == null) {
            return;
        }
        final EntityRenderState state = ENTITY_RENDER_STATE.get(entity);
        if (state != null) {
            state.overlayValid = false;
            state.selectionValid = false;
        }
    }

    private static BitSet markVertex(final boolean[] dense, final BitSet sparse, final int limit, final int index) {
        if (index >= 0 && index < limit) {
            dense[index] = true;
            return sparse;
        }
        final BitSet resolved = sparse != null ? sparse : new BitSet();
        if (index >= 0) {
            resolved.set(index);
        }
        return resolved;
    }

    private static boolean isMarked(final boolean[] dense, final BitSet sparse, final int limit, final int index) {
        if (index >= 0 && index < limit) {
            return dense[index];
        }
        return index >= 0 && sparse != null && sparse.get(index);
    }

    private static void setEntityEnabled(final Object entity, final boolean enabled) throws Throwable {
        final MethodHandle setter = ENTITY_SET_ENABLED.get(entity.getClass());
        if (setter != null) {
            setter.invokeExact(entity, enabled);
        }
    }

    private static int selectedCountOf(final Object selection) throws Throwable {
        if (selection == null) {
            return 0;
        }
        final SelectionAccess sa = SELECTION_ACCESS.get(selection.getClass());
        final Object selector = sa.getPointSelector.invokeExact(selection);
        if (selector == null) {
            return 0;
        }
        return (int) sa.getSelectedCount.invokeExact(selector);
    }

    // Hashes every point because reused display meshes update coordinates via initByEditableMesh without version bumps.
    private static long computePointDigest(final List<?> points) throws Throwable {
        POINT_DIGEST_SCAN_COUNT.incrementAndGet();
        final int size = points.size();
        if (size == 0) {
            return 0L;
        }
        final PointAccess pa = POINT_ACCESS.get(points.get(0).getClass());
        long hash = MeshArrayFingerprint.mix(size);
        for (int i = 0; i < size; i++) {
            final Object pt = points.get(i);
            final float x = (float) pa.getX.invokeExact(pt);
            final float y = (float) pa.getY.invokeExact(pt);
            final long tag = (long) (int) pa.getIndex.invokeExact(pt) << PACK_MIX_SHIFT;
            hash = MeshArrayFingerprint.mixPoint(hash, x, y, tag);
        }
        return hash;
    }

    // Hashes every edge so in-place topology or EdgeType updates on reused display meshes invalidate cached overlays.
    private static long computeEdgeDigest(final List<?> edges) throws Throwable {
        EDGE_DIGEST_SCAN_COUNT.incrementAndGet();
        final int size = edges.size();
        if (size == 0) {
            return 0L;
        }
        final EdgeAccess ea = EDGE_ACCESS.get(edges.get(0).getClass());
        long hash = MeshArrayFingerprint.mix(size);
        for (int i = 0; i < size; i++) {
            final Object e = edges.get(i);
            final int i1 = (int) ea.getIndex1.invokeExact(e);
            final int i2 = (int) ea.getIndex2.invokeExact(e);
            final int typeOrd = System.identityHashCode(ea.getType.invokeExact(e));
            hash = MeshArrayFingerprint.mix(hash ^ (((long) i1) << Integer.SIZE) ^ (i2 & LOW_INT_MASK) ^ typeOrd);
        }
        return hash;
    }

    private static long snapshotDigest(final Object settings) throws Throwable {
        SNAPSHOT_DIGEST_COUNT.incrementAndGet();
        if (settings == null) {
            return 0L;
        }
        return FIELD_SNAPSHOTTER.get(settings.getClass()).digest(settings);
    }

    private static long selectionDigest(final Object selection) throws Throwable {
        if (selection == null) {
            return 0L;
        }
        final SelectionAccess sa = SELECTION_ACCESS.get(selection.getClass());
        final Object selector = sa.getPointSelector.invokeExact(selection);
        if (selector == null) {
            return 1L;
        }
        final List<?> entries = (List<?>) sa.getSelectedWithWeight.invokeExact(selector);
        final int count = entries.size();
        if (count == 0) {
            return 2L;
        }
        long hash = MeshArrayFingerprint.mix(count);
        for (int i = 0; i < count; i++) {
            final Object entry = entries.get(i);
            final Object ref = sa.resolveRef(entry);
            final float weight = sa.resolveWeight(entry);
            final int idx = sa.resolveRefIndex(ref);
            hash = MeshArrayFingerprint.mix(
                    hash ^ (((long) idx) << Integer.SIZE) ^ (Float.floatToRawIntBits(weight) & LOW_INT_MASK));
        }
        return hash;
    }

    private static final class MeshPointCache {

        final int posVer;
        final int edgeVer;
        final int pointCount;
        final int edgeCount;
        final long mutationEpoch;
        final boolean epochTrusted;
        final long coordDigest;
        final long edgeDigest;
        final float[] connectedPositions;
        final float[] isolatedPositions;

        MeshPointCache(
                final int posVer,
                final int edgeVer,
                final int pointCount,
                final int edgeCount,
                final long mutationEpoch,
                final boolean epochTrusted,
                final long coordDigest,
                final long edgeDigest,
                final float[] connectedPositions,
                final float[] isolatedPositions) {
            this.posVer = posVer;
            this.edgeVer = edgeVer;
            this.pointCount = pointCount;
            this.edgeCount = edgeCount;
            this.mutationEpoch = mutationEpoch;
            this.epochTrusted = epochTrusted;
            this.coordDigest = coordDigest;
            this.edgeDigest = edgeDigest;
            this.connectedPositions = connectedPositions;
            this.isolatedPositions = isolatedPositions;
        }

        boolean matches(final int posVer, final int edgeVer, final int pointCount, final int edgeCount) {
            return this.posVer == posVer
                    && this.edgeVer == edgeVer
                    && this.pointCount == pointCount
                    && this.edgeCount == edgeCount;
        }
    }

    private static final class RenderPassState {

        boolean active;
        Object entity;
        Object mesh;
        Object baseSetting;
        Object drawSetting;
        Object selection;
        boolean pointMetaValid;
        boolean edgeMetaValid;
        int posVer;
        int edgeVer;
        int pointCount;
        int edgeCount;
        boolean hasBaseDigest;
        long baseDigest;
        boolean hasDrawDigest;
        long drawDigest;
        boolean hasPointDigest;
        long pointDigest;
        boolean hasEdgeDigest;
        long edgeDigest;
        boolean hasSelectionDigest;
        long selectionDigest;
        MeshPointCache builtPointCache;
        boolean extractConnectedConsumed;
        boolean isolatedCacheConsumed;
        boolean overlayRecordConsumed;
        boolean selectionCheckConsumed;
        boolean selectionRecordConsumed;

        void begin(final Object entity, final Object mesh, final Object baseSetting, final Object drawSetting) {
            this.active = true;
            this.entity = entity;
            this.mesh = mesh;
            this.baseSetting = baseSetting;
            this.drawSetting = drawSetting;
        }

        void recordMeshMetadata(final int posVer, final int edgeVer, final int pointCount, final int edgeCount) {
            this.posVer = posVer;
            this.edgeVer = edgeVer;
            this.pointCount = pointCount;
            this.edgeCount = edgeCount;
            this.pointMetaValid = true;
            this.edgeMetaValid = true;
        }

        void recordPointMetadataAndDigest(final int posVer, final int pointCount, final long pointDigest) {
            this.posVer = posVer;
            this.pointCount = pointCount;
            this.pointMetaValid = true;
            this.pointDigest = pointDigest;
            this.hasPointDigest = true;
        }

        void recordBaseDigest(final long baseDigest) {
            this.baseDigest = baseDigest;
            this.hasBaseDigest = true;
        }

        void recordDrawDigest(final long drawDigest) {
            this.drawDigest = drawDigest;
            this.hasDrawDigest = true;
        }

        void recordPointDigest(final long pointDigest) {
            this.pointDigest = pointDigest;
            this.hasPointDigest = true;
        }

        void recordEdgeDigest(final long edgeDigest) {
            this.edgeDigest = edgeDigest;
            this.hasEdgeDigest = true;
        }

        void recordSelectionDigest(final Object selection, final long selectionDigest) {
            this.selection = selection;
            this.selectionDigest = selectionDigest;
            this.hasSelectionDigest = true;
        }

        void recordBuiltPointCache(final MeshPointCache pointCache) {
            this.builtPointCache = pointCache;
            this.posVer = pointCache.posVer;
            this.edgeVer = pointCache.edgeVer;
            this.pointCount = pointCache.pointCount;
            this.edgeCount = pointCache.edgeCount;
            this.pointMetaValid = true;
            this.edgeMetaValid = true;
            this.pointDigest = pointCache.coordDigest;
            this.hasPointDigest = true;
            this.edgeDigest = pointCache.edgeDigest;
            this.hasEdgeDigest = true;
            this.isolatedCacheConsumed = false;
            this.overlayRecordConsumed = false;
        }

        void clear() {
            this.active = false;
            this.entity = null;
            this.mesh = null;
            this.baseSetting = null;
            this.drawSetting = null;
            this.selection = null;
            this.pointMetaValid = false;
            this.edgeMetaValid = false;
            this.posVer = 0;
            this.edgeVer = 0;
            this.pointCount = 0;
            this.edgeCount = 0;
            this.hasBaseDigest = false;
            this.baseDigest = 0L;
            this.hasDrawDigest = false;
            this.drawDigest = 0L;
            this.hasPointDigest = false;
            this.pointDigest = 0L;
            this.hasEdgeDigest = false;
            this.edgeDigest = 0L;
            this.hasSelectionDigest = false;
            this.selectionDigest = 0L;
            this.builtPointCache = null;
            this.extractConnectedConsumed = false;
            this.isolatedCacheConsumed = false;
            this.overlayRecordConsumed = false;
            this.selectionCheckConsumed = false;
            this.selectionRecordConsumed = false;
        }
    }

    private static final class EntityRenderState {

        boolean overlayValid;
        boolean overlayIsolatedEmpty;
        boolean overlayEpochTrusted;
        WeakReference<Object> overlayMesh = new WeakReference<>(null);
        int overlayPosVer;
        int overlayEdgeVer;
        int overlayPointCount;
        int overlayEdgeCount;
        long overlayMutationEpoch;
        long overlayPointDigest;
        long overlayEdgeDigest;
        long overlayBaseDigest;
        long overlayDrawDigest;

        boolean selectionValid;
        boolean selectionEmpty;
        boolean selectionWasMeshEditor;
        boolean selectionEpochTrusted;
        WeakReference<Object> selectionMesh = new WeakReference<>(null);
        WeakReference<Object> selectionEditMode = new WeakReference<>(null);
        int selectionPosVer;
        int selectionPointCount;
        long selectionMutationEpoch;
        long selectionPointDigest;
        long selectionDrawDigest;
        long selectionDigest;
    }

    private static final class MeshAccess {

        final MethodHandle getPoints;
        final MethodHandle getEdges;
        final MethodHandle posVersion;
        final MethodHandle edgeVersion;

        private MeshAccess(
                final MethodHandle getPoints,
                final MethodHandle getEdges,
                final MethodHandle posVersion,
                final MethodHandle edgeVersion) {
            this.getPoints = getPoints;
            this.getEdges = getEdges;
            this.posVersion = posVersion;
            this.edgeVersion = edgeVersion;
        }

        static MeshAccess resolve(final Class<?> type) {
            try {
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                return new MeshAccess(
                        lookup.findVirtual(type, "getPoints", MethodType.methodType(List.class))
                                .asType(MethodType.methodType(List.class, Object.class)),
                        lookup.findVirtual(type, "getEdges", MethodType.methodType(List.class))
                                .asType(MethodType.methodType(List.class, Object.class)),
                        lookup.findVirtual(type, "get_postion_edit_version", MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)),
                        lookup.findVirtual(type, "get_edge_edit_version", MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)));
            } catch (final ReflectiveOperationException failure) {
                throw new IllegalStateException("Failed to bind editable mesh accessors for " + type, failure);
            }
        }
    }

    private static final class PointAccess {

        final MethodHandle getIndex;
        final MethodHandle getX;
        final MethodHandle getY;

        private PointAccess(final MethodHandle getIndex, final MethodHandle getX, final MethodHandle getY) {
            this.getIndex = getIndex;
            this.getX = getX;
            this.getY = getY;
        }

        static PointAccess resolve(final Class<?> type) {
            try {
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                return new PointAccess(
                        lookup.findVirtual(type, "getIndex", MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)),
                        lookup.findVirtual(type, "getX", MethodType.methodType(float.class))
                                .asType(MethodType.methodType(float.class, Object.class)),
                        lookup.findVirtual(type, "getY", MethodType.methodType(float.class))
                                .asType(MethodType.methodType(float.class, Object.class)));
            } catch (final ReflectiveOperationException failure) {
                throw new IllegalStateException("Failed to bind editable mesh point accessors for " + type, failure);
            }
        }
    }

    private static final class EdgeAccess {

        final MethodHandle getIndex1;
        final MethodHandle getIndex2;
        final MethodHandle getType;

        private EdgeAccess(final MethodHandle getIndex1, final MethodHandle getIndex2, final MethodHandle getType) {
            this.getIndex1 = getIndex1;
            this.getIndex2 = getIndex2;
            this.getType = getType;
        }

        static EdgeAccess resolve(final Class<?> type) {
            try {
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                final Class<?> edgeTypeClass = Class.forName(
                        "com.live2d.graphics3d.editableMesh.MEdge$EdgeType", false, type.getClassLoader());
                return new EdgeAccess(
                        lookup.findVirtual(type, "getIndex1", MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)),
                        lookup.findVirtual(type, "getIndex2", MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)),
                        lookup.findVirtual(type, "getType", MethodType.methodType(edgeTypeClass))
                                .asType(MethodType.methodType(Object.class, Object.class)));
            } catch (final ReflectiveOperationException failure) {
                throw new IllegalStateException("Failed to bind editable mesh edge accessors for " + type, failure);
            }
        }
    }

    static long snapshotDigestForTest(final Object settings) throws Throwable {
        return snapshotDigest(settings);
    }

    private enum FieldKind {
        INT,
        FLOAT,
        BOOLEAN,
        LONG,
        DOUBLE,
        SHORT,
        BYTE,
        CHAR,
        CCOLOR,
        OBJECT_MAYBE_CCOLOR,
        OBJECT_IDENTITY
    }

    private static final class FieldSlot {

        final FieldKind kind;
        final MethodHandle getter;
        final ColorAccess colorAccess;

        private FieldSlot(final FieldKind kind, final MethodHandle getter, final ColorAccess colorAccess) {
            this.kind = kind;
            this.getter = getter;
            this.colorAccess = colorAccess;
        }
    }

    private static final class FieldSnapshotter {

        private final FieldSlot[] slots;

        private FieldSnapshotter(final FieldSlot[] slots) {
            this.slots = slots;
        }

        static FieldSnapshotter resolve(final Class<?> type) {
            final Class<?> cColorClass = resolveCColorClass(type.getClassLoader());
            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            final Field[] declared = type.getDeclaredFields();
            final List<FieldSlot> compiled = new ArrayList<>(declared.length);
            for (final Field field : declared) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                field.setAccessible(true);
                final Class<?> ft = field.getType();
                final MethodHandle getter;
                try {
                    getter = lookup.unreflectGetter(field);
                } catch (final IllegalAccessException failure) {
                    throw new IllegalStateException("Failed to compile field getter for " + field, failure);
                }
                compiled.add(compileSlot(ft, getter, cColorClass));
            }
            return new FieldSnapshotter(compiled.toArray(new FieldSlot[0]));
        }

        private static Class<?> resolveCColorClass(final ClassLoader loader) {
            if (loader == null) {
                return null;
            }
            try {
                return Class.forName(CCOLOR_CLASS, false, loader);
            } catch (final ClassNotFoundException ignored) {
                return null;
            }
        }

        private static FieldSlot compileSlot(
                final Class<?> ft, final MethodHandle rawGetter, final Class<?> cColorClass) {
            if (ft == int.class) {
                return new FieldSlot(
                        FieldKind.INT, rawGetter.asType(MethodType.methodType(int.class, Object.class)), null);
            }
            if (ft == float.class) {
                return new FieldSlot(
                        FieldKind.FLOAT, rawGetter.asType(MethodType.methodType(float.class, Object.class)), null);
            }
            if (ft == boolean.class) {
                return new FieldSlot(
                        FieldKind.BOOLEAN, rawGetter.asType(MethodType.methodType(boolean.class, Object.class)), null);
            }
            if (ft == long.class) {
                return new FieldSlot(
                        FieldKind.LONG, rawGetter.asType(MethodType.methodType(long.class, Object.class)), null);
            }
            if (ft == double.class) {
                return new FieldSlot(
                        FieldKind.DOUBLE, rawGetter.asType(MethodType.methodType(double.class, Object.class)), null);
            }
            if (ft == short.class) {
                return new FieldSlot(
                        FieldKind.SHORT, rawGetter.asType(MethodType.methodType(short.class, Object.class)), null);
            }
            if (ft == byte.class) {
                return new FieldSlot(
                        FieldKind.BYTE, rawGetter.asType(MethodType.methodType(byte.class, Object.class)), null);
            }
            if (ft == char.class) {
                return new FieldSlot(
                        FieldKind.CHAR, rawGetter.asType(MethodType.methodType(char.class, Object.class)), null);
            }
            final MethodHandle erased = rawGetter.asType(MethodType.methodType(Object.class, Object.class));
            if (CCOLOR_CLASS.equals(ft.getName()) || (cColorClass != null && cColorClass.isAssignableFrom(ft))) {
                final ColorAccess colorAccess = OPTIONAL_COLOR_ACCESS.get(ft);
                if (colorAccess != null) {
                    return new FieldSlot(FieldKind.CCOLOR, erased, colorAccess);
                }
                return new FieldSlot(FieldKind.OBJECT_IDENTITY, erased, null);
            }
            if (ft == Object.class || (cColorClass != null && ft.isAssignableFrom(cColorClass))) {
                return new FieldSlot(FieldKind.OBJECT_MAYBE_CCOLOR, erased, null);
            }
            return new FieldSlot(FieldKind.OBJECT_IDENTITY, erased, null);
        }

        long digest(final Object instance) throws Throwable {
            long hash = MeshArrayFingerprint.mix(slots.length);
            for (final FieldSlot slot : slots) {
                switch (slot.kind) {
                    case INT -> hash = MeshArrayFingerprint.mix(hash ^ (int) slot.getter.invokeExact(instance));
                    case FLOAT ->
                        hash = MeshArrayFingerprint.mix(hash
                                ^ (Float.floatToRawIntBits((float) slot.getter.invokeExact(instance)) & LOW_INT_MASK));
                    case BOOLEAN ->
                        hash = MeshArrayFingerprint.mix(hash ^ ((boolean) slot.getter.invokeExact(instance) ? 1L : 0L));
                    case LONG -> hash = MeshArrayFingerprint.mix(hash ^ (long) slot.getter.invokeExact(instance));
                    case DOUBLE ->
                        hash = MeshArrayFingerprint.mix(
                                hash ^ Double.doubleToRawLongBits((double) slot.getter.invokeExact(instance)));
                    case SHORT -> hash = MeshArrayFingerprint.mix(hash ^ (short) slot.getter.invokeExact(instance));
                    case BYTE -> hash = MeshArrayFingerprint.mix(hash ^ (byte) slot.getter.invokeExact(instance));
                    case CHAR -> hash = MeshArrayFingerprint.mix(hash ^ (char) slot.getter.invokeExact(instance));
                    case CCOLOR -> {
                        final Object val = slot.getter.invokeExact(instance);
                        if (val != null) {
                            hash = MeshArrayFingerprint.mix(hash ^ slot.colorAccess.rgbaDigest(val));
                        } else {
                            hash = MeshArrayFingerprint.mix(hash);
                        }
                    }
                    case OBJECT_MAYBE_CCOLOR -> {
                        final Object val = slot.getter.invokeExact(instance);
                        if (val == null) {
                            hash = MeshArrayFingerprint.mix(hash);
                        } else {
                            final ColorAccess colorAccess = OPTIONAL_COLOR_ACCESS.get(val.getClass());
                            if (colorAccess != null) {
                                hash = MeshArrayFingerprint.mix(hash ^ colorAccess.rgbaDigest(val));
                            } else {
                                hash = MeshArrayFingerprint.mix(hash ^ System.identityHashCode(val));
                            }
                        }
                    }
                    case OBJECT_IDENTITY ->
                        hash = MeshArrayFingerprint.mix(
                                hash ^ System.identityHashCode(slot.getter.invokeExact(instance)));
                }
            }
            return hash;
        }
    }

    private static final class ColorAccess {

        final MethodHandle getR;
        final MethodHandle getG;
        final MethodHandle getB;
        final MethodHandle getA;

        private ColorAccess(
                final MethodHandle getR, final MethodHandle getG, final MethodHandle getB, final MethodHandle getA) {
            this.getR = getR;
            this.getG = getG;
            this.getB = getB;
            this.getA = getA;
        }

        static ColorAccess resolveOrNull(final Class<?> type) {
            try {
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                final MethodType erasedFloat = MethodType.methodType(float.class, Object.class);
                return new ColorAccess(
                        lookup.findVirtual(type, "getRed", MethodType.methodType(float.class))
                                .asType(erasedFloat),
                        lookup.findVirtual(type, "getGreen", MethodType.methodType(float.class))
                                .asType(erasedFloat),
                        lookup.findVirtual(type, "getBlue", MethodType.methodType(float.class))
                                .asType(erasedFloat),
                        lookup.findVirtual(type, "getAlpha", MethodType.methodType(float.class))
                                .asType(erasedFloat));
            } catch (final ReflectiveOperationException failure) {
                return null;
            }
        }

        long rgbaDigest(final Object color) {
            try {
                final long rg = (Float.floatToRawIntBits((float) getR.invokeExact(color)) & LOW_INT_MASK)
                        | ((Float.floatToRawIntBits((float) getG.invokeExact(color)) & LOW_INT_MASK) << Integer.SIZE);
                final long ba = (Float.floatToRawIntBits((float) getB.invokeExact(color)) & LOW_INT_MASK)
                        | ((Float.floatToRawIntBits((float) getA.invokeExact(color)) & LOW_INT_MASK) << Integer.SIZE);
                return MeshArrayFingerprint.mix(rg) ^ MeshArrayFingerprint.mix(ba);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return System.identityHashCode(color);
            }
        }
    }

    private static final class SelectionAccess {

        final MethodHandle getPointSelector;
        final MethodHandle getSelectedCount;
        final MethodHandle getSelectedWithWeight;
        volatile MethodHandle entryGetRef;
        volatile MethodHandle entryGetWeight;
        volatile MethodHandle refGetIndexEditable;
        volatile MethodHandle refGetIndexAction;

        private SelectionAccess(
                final MethodHandle getPointSelector,
                final MethodHandle getSelectedCount,
                final MethodHandle getSelectedWithWeight) {
            this.getPointSelector = getPointSelector;
            this.getSelectedCount = getSelectedCount;
            this.getSelectedWithWeight = getSelectedWithWeight;
        }

        static SelectionAccess resolve(final Class<?> type) {
            try {
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                final Class<?> psClass =
                        Class.forName("com.live2d.doc.selection.PointSelector", false, type.getClassLoader());
                return new SelectionAccess(
                        lookup.findVirtual(type, "getPointSelector", MethodType.methodType(psClass))
                                .asType(MethodType.methodType(Object.class, Object.class)),
                        lookup.findVirtual(psClass, "getSelectedCount", MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)),
                        lookup.findVirtual(psClass, "getSelectedPointWithWeight", MethodType.methodType(List.class))
                                .asType(MethodType.methodType(List.class, Object.class)));
            } catch (final ReflectiveOperationException failure) {
                throw new IllegalStateException("Failed to bind selection accessors for " + type, failure);
            }
        }

        Object resolveRef(final Object weightEntry) throws Throwable {
            MethodHandle mh = entryGetRef;
            if (mh == null) {
                final Class<?> ipr = Class.forName(
                        "com.live2d.doc.selection.IPointRef",
                        false,
                        weightEntry.getClass().getClassLoader());
                mh = MethodHandles.publicLookup()
                        .findVirtual(
                                weightEntry.getClass(),
                                OptimizationMeshHostNames.WEIGHT_ENTRY_METHOD_A,
                                MethodType.methodType(ipr))
                        .asType(MethodType.methodType(Object.class, Object.class));
                entryGetRef = mh;
            }
            return mh.invokeExact(weightEntry);
        }

        float resolveWeight(final Object weightEntry) throws Throwable {
            MethodHandle mh = entryGetWeight;
            if (mh == null) {
                mh = MethodHandles.publicLookup()
                        .findVirtual(
                                weightEntry.getClass(),
                                OptimizationMeshHostNames.WEIGHT_ENTRY_METHOD_B,
                                MethodType.methodType(float.class))
                        .asType(MethodType.methodType(float.class, Object.class));
                entryGetWeight = mh;
            }
            return (float) mh.invokeExact(weightEntry);
        }

        int resolveRefIndex(final Object ref) throws Throwable {
            if (ref == null) {
                return -1;
            }
            final String name = ref.getClass().getName();
            if (OptimizationMeshHostNames.RESOLVE_HOST_CLASS.equals(name)) {
                MethodHandle mh = refGetIndexEditable;
                if (mh == null) {
                    mh = MethodHandles.publicLookup()
                            .findVirtual(
                                    ref.getClass(),
                                    OptimizationMeshHostNames.EDITABLE_REF_INDEX_METHOD_B,
                                    MethodType.methodType(int.class))
                            .asType(MethodType.methodType(int.class, Object.class));
                    refGetIndexEditable = mh;
                }
                return (int) mh.invokeExact(ref);
            }
            if (OptimizationMeshHostNames.RESOLVE_CLASS_SUFFIX.equals(name)) {
                MethodHandle mh = refGetIndexAction;
                if (mh == null) {
                    mh = MethodHandles.publicLookup()
                            .findVirtual(
                                    ref.getClass(),
                                    OptimizationMeshHostNames.ACTION_REF_INDEX_METHOD_B,
                                    MethodType.methodType(int.class))
                            .asType(MethodType.methodType(int.class, Object.class));
                    refGetIndexAction = mh;
                }
                return (int) mh.invokeExact(ref);
            }
            return -1;
        }
    }

    private static final class PackAccess {

        private final MethodHandle resolveMode;

        private PackAccess(final MethodHandle resolveMode) {
            this.resolveMode = resolveMode;
        }

        static PackAccess resolve(final Class<?> type) {
            try {
                final Class<?> editModeInterface =
                        Class.forName("com.live2d.doc.IEditMode", false, type.getClassLoader());
                for (final Method method : type.getMethods()) {
                    if (method.getParameterCount() == 0 && method.getReturnType() == editModeInterface) {
                        return new PackAccess(MethodHandles.publicLookup()
                                .unreflect(method)
                                .asType(MethodType.methodType(Object.class, Object.class)));
                    }
                }
                return new PackAccess(null);
            } catch (final ReflectiveOperationException failure) {
                return new PackAccess(null);
            }
        }

        Object resolveEditMode(final Object pack) throws Throwable {
            return resolveMode == null ? null : resolveMode.invokeExact(pack);
        }
    }
}
