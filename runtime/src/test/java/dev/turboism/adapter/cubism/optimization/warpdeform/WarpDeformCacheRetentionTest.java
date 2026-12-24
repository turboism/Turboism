package dev.turboism.adapter.cubism.optimization.warpdeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/**
 * Verifies document-close cache eviction, weak-map cycle breaking, secondary pin cleanup, and
 * fail-closed fallback behavior for warp deform edit acceleration caches.
 */
final class WarpDeformCacheRetentionTest {

    @Test
    void documentCloseEvictsSubtreeAndOverlayCachesAndReleasesModelGraph() throws Exception {
        final ProjectFileLifecycleCoordinator lifecycle = new ProjectFileLifecycleCoordinator();
        final EditSubtreeCoordinator subtreeCoordinator = new EditSubtreeCoordinator(null, null);
        final EditOverlayElisionCoordinator overlayCoordinator =
                new EditOverlayElisionCoordinator(null, subtreeCoordinator);
        final EditSubtreeBridge subtreeBridge = new EditSubtreeBridge(subtreeCoordinator);
        final EditOverlayBridge overlayBridge = new EditOverlayBridge(overlayCoordinator);
        final WarpDeformEditBridge bridge = new WarpDeformEditBridge(subtreeBridge, overlayBridge, null, lifecycle);
        bridge.install();
        try {
            Object model = new Object();
            Object deformer = new Object();
            Object viewHolder = new Object();
            Object deformerSource = new Object();
            final WeakReference<Object> modelRef = new WeakReference<>(model);
            final WeakReference<Object> deformerRef = new WeakReference<>(deformer);
            final WeakReference<Object> viewHolderRef = new WeakReference<>(viewHolder);
            final WeakReference<Object> sourceRef = new WeakReference<>(deformerSource);

            // Simulate the real strong back-reference cycle in EditModelTopologyCache.
            EditModelTopologyCache topologyCache =
                    subtreeCoordinator.modelCaches.getOrCompute(model, EditModelTopologyCache::new);
            topologyCache.model = model;
            topologyCache.validBaseline = true;
            subtreeCoordinator.setLatestCache(topologyCache);
            subtreeCoordinator.recordDeformerSourceMutated(deformerSource);

            EditOverlayElisionCoordinator.OverlayEntry overlayEntry =
                    overlayCoordinator.entries.getOrCompute(deformer, EditOverlayElisionCoordinator.OverlayEntry::new);
            overlayEntry.primaryDrawRef = new WeakReference<>(new BackReferencingNode(deformer));
            overlayEntry.lastSubtreeCacheRef = new WeakReference<>(topologyCache);

            EditOverlayElisionCoordinator.SelectionDrawState selState =
                    overlayCoordinator.selectionDrawStates.getOrCompute(
                            viewHolder, EditOverlayElisionCoordinator.SelectionDrawState::new);
            selState.pendingModel = model;
            selState.pendingActionPack = new BackReferencingNode(viewHolder);
            selState.recordAddedVolatiles(List.of(new BackReferencingNode(viewHolder)));
            selState.clearPending();

            // Non-CLOSE operations (e.g. SAVE) must not evict caches.
            fireLifecycle(lifecycle, ProjectFileOperationType.SAVE, true);
            assertNotNull(subtreeCoordinator.modelCaches.get(model));
            assertSame(topologyCache, subtreeCoordinator.latestCacheSnapshot());
            assertNotNull(overlayCoordinator.entries.get(deformer));
            assertNotNull(overlayCoordinator.selectionDrawStates.get(viewHolder));

            // Rejected CLOSE must not evict caches.
            fireLifecycle(lifecycle, ProjectFileOperationType.CLOSE, false);
            assertNotNull(subtreeCoordinator.modelCaches.get(model));

            // Successful CLOSE must evict all subtree and overlay caches immediately.
            fireLifecycle(lifecycle, ProjectFileOperationType.CLOSE, true);
            assertNull(subtreeCoordinator.modelCaches.get(model));
            assertNull(subtreeCoordinator.latestCacheSnapshot());
            assertNull(overlayCoordinator.entries.get(deformer));
            assertNull(overlayCoordinator.selectionDrawStates.get(viewHolder));

            // Drop local strong references and verify full GC collection.
            topologyCache = null;
            overlayEntry = null;
            selState = null;
            model = null;
            deformer = null;
            viewHolder = null;
            deformerSource = null;
            assertCollected(modelRef, "CModel should be collected after document CLOSE");
            assertCollected(deformerRef, "Deformer should be collected after document CLOSE");
            assertCollected(viewHolderRef, "viewHolder should be collected after document CLOSE");
            assertCollected(sourceRef, "Mutated deformer source should be collected after document CLOSE");
        } finally {
            bridge.close();
            lifecycle.close();
        }
    }

    @Test
    void attachProjectFileLifecycleWorksAfterInstallAndBridgeCloseUnregistersListener() throws Exception {
        final ProjectFileLifecycleCoordinator lifecycle = new ProjectFileLifecycleCoordinator();
        final EditSubtreeCoordinator subtreeCoordinator = new EditSubtreeCoordinator(null, null);
        final EditOverlayElisionCoordinator overlayCoordinator =
                new EditOverlayElisionCoordinator(null, subtreeCoordinator);
        final EditSubtreeBridge subtreeBridge = new EditSubtreeBridge(subtreeCoordinator);
        final EditOverlayBridge overlayBridge = new EditOverlayBridge(overlayCoordinator);

        // Install with null lifecycle (headless / pre-runtime phase), then attach later.
        final WarpDeformEditBridge bridge = new WarpDeformEditBridge(subtreeBridge, overlayBridge, null, null);
        bridge.install();
        bridge.attachProjectFileLifecycle(null);
        bridge.attachProjectFileLifecycle(lifecycle);

        final Object model = new Object();
        final EditModelTopologyCache cache =
                subtreeCoordinator.modelCaches.getOrCompute(model, EditModelTopologyCache::new);
        subtreeCoordinator.setLatestCache(cache);
        assertNotNull(subtreeCoordinator.modelCaches.get(model));

        fireLifecycle(lifecycle, ProjectFileOperationType.CLOSE, true);
        assertNull(subtreeCoordinator.modelCaches.get(model));
        assertNull(subtreeCoordinator.latestCacheSnapshot());

        // Close bridge and confirm the listener was unregistered (new entries are no longer evicted).
        bridge.close();
        final Object postCloseModel = new Object();
        subtreeCoordinator.modelCaches.getOrCompute(postCloseModel, EditModelTopologyCache::new);
        fireLifecycle(lifecycle, ProjectFileOperationType.CLOSE, true);
        assertNotNull(
                subtreeCoordinator.modelCaches.get(postCloseModel),
                "Unregistered bridge listener must not evict after bridge.close()");
        lifecycle.close();
    }

    @Test
    void overlayWeakEntriesAllowDeformerAndViewHolderCollectionWithoutClearCaches() {
        final EditOverlayElisionCoordinator coordinator = new EditOverlayElisionCoordinator(null, () -> null, () -> {});

        Object deformer = new Object();
        Object viewHolder = new Object();
        final WeakReference<Object> deformerRef = new WeakReference<>(deformer);
        final WeakReference<Object> viewHolderRef = new WeakReference<>(viewHolder);

        // Populate OverlayEntry with back-references to deformer (draw -> parent deformer, forms -> deformer).
        EditOverlayElisionCoordinator.OverlayEntry entry =
                coordinator.entries.getOrCompute(deformer, EditOverlayElisionCoordinator.OverlayEntry::new);
        entry.primaryDrawRef = new WeakReference<>(new BackReferencingNode(deformer));
        entry.lastCalcFormRef = new WeakReference<>(new BackReferencingNode(deformer));
        entry.lastDefFormRef = new WeakReference<>(new BackReferencingNode(deformer));
        entry.lastInterpFormRef = new WeakReference<>(new BackReferencingNode(deformer));
        EditModelTopologyCache topologyCache = new EditModelTopologyCache();
        topologyCache.model = deformer;
        entry.lastSubtreeCacheRef = new WeakReference<>(topologyCache);

        // Populate SelectionDrawState with back-references to viewHolder.
        EditOverlayElisionCoordinator.SelectionDrawState state = coordinator.selectionDrawStates.getOrCompute(
                viewHolder, EditOverlayElisionCoordinator.SelectionDrawState::new);
        state.pendingModel = new BackReferencingNode(viewHolder);
        state.pendingActionPack = new BackReferencingNode(viewHolder);
        state.recordAddedVolatiles(List.of(new BackReferencingNode(viewHolder)));
        state.clearPending();

        // Without calling clearCaches(), dropping external strong references must allow GC of both keys.
        topologyCache = null;
        entry = null;
        state = null;
        deformer = null;
        viewHolder = null;
        assertCollected(deformerRef, "Deformer key must be collectible when OverlayEntry uses WeakReference");
        assertCollected(viewHolderRef, "viewHolder key must be collectible when SelectionDrawState uses WeakReference");

        // Trigger expungeStale on WeakIdentityMap and verify entries were removed.
        assertNull(coordinator.entries.get(new Object()));
        assertNull(coordinator.selectionDrawStates.get(new Object()));
    }

    @Test
    void weakReferenceHelpersFailClosedWhenRecordedReferentClears() {
        final Object live = new Object();
        final WeakReference<Object> liveRef = new WeakReference<>(live);
        assertTrue(EditOverlayElisionCoordinator.matchesWeakRef(liveRef, live));
        assertFalse(EditOverlayElisionCoordinator.matchesWeakRef(liveRef, new Object()));
        assertFalse(EditOverlayElisionCoordinator.matchesWeakRef(liveRef, null));

        // Recorded null matches only null.
        assertTrue(EditOverlayElisionCoordinator.matchesWeakRef(null, null));
        assertFalse(EditOverlayElisionCoordinator.matchesWeakRef(null, live));

        // Cleared WeakReference must fail closed even when current value is null.
        final WeakReference<Object> clearedRef = new WeakReference<>(new Object());
        clearedRef.clear();
        assertFalse(EditOverlayElisionCoordinator.matchesWeakRef(clearedRef, null));
        assertFalse(EditOverlayElisionCoordinator.matchesWeakRef(clearedRef, live));

        // Reuse existing WeakReference when referent is unchanged.
        assertSame(liveRef, EditOverlayElisionCoordinator.updateWeakRef(liveRef, live));
        assertNull(EditOverlayElisionCoordinator.updateWeakRef(liveRef, null));

        // SelectionDrawState volatile entity array fails closed if any weak referent clears.
        final EditOverlayElisionCoordinator.SelectionDrawState state =
                new EditOverlayElisionCoordinator.SelectionDrawState();
        final Object e1 = new Object();
        final Object e2 = new Object();
        state.pendingModel = live;
        state.pendingActionPack = live;
        state.recordAddedVolatiles(List.of(e1, e2));
        state.clearPending();
        assertTrue(state.valid);
        assertEquals(2, state.volatileEntityRefs.length);
        assertTrue(EditOverlayElisionCoordinator.allReferentsAlive(state.volatileEntityRefs));

        state.volatileEntityRefs[1].clear();
        assertFalse(EditOverlayElisionCoordinator.allReferentsAlive(state.volatileEntityRefs));
    }

    @Test
    void subtreeCoordinatorClearsLatestCacheRegistrySlotsAndMorphScratchEntries() {
        final EditSubtreeCoordinator coordinator = new EditSubtreeCoordinator(null, null);

        // 1. latestCacheRef does not strongly pin EditModelTopologyCache once modelCaches clears.
        Object model = new Object();
        EditModelTopologyCache cache = coordinator.modelCaches.getOrCompute(model, EditModelTopologyCache::new);
        coordinator.setLatestCache(cache);
        assertSame(cache, coordinator.latestCacheSnapshot());
        final WeakReference<EditModelTopologyCache> cacheRef = new WeakReference<>(cache);

        coordinator.modelCaches.clear();
        model = null;
        cache = null;
        assertCollected(cacheRef, "latestCacheRef must not strongly retain EditModelTopologyCache");
        assertNull(coordinator.latestCacheSnapshot());

        // 2. MutatedDeformerRegistry clears all 16 ring slots on recordAllDirty() and clear().
        final List<WeakReference<Object>> refs = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            final Object src = new Object();
            refs.add(new WeakReference<>(src));
            coordinator.deformerMutationRegistry.record(src);
        }
        coordinator.deformerMutationRegistry.recordAllDirty();
        for (int i = 0; i < refs.size(); i++) {
            assertCollected(refs.get(i), "Registry slot " + i + " must be released by recordAllDirty()");
        }

        final List<WeakReference<Object>> clearRefs = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            final Object src = new Object();
            clearRefs.add(new WeakReference<>(src));
            coordinator.deformerMutationRegistry.record(src);
        }
        coordinator.deformerMutationRegistry.clear();
        for (int i = 0; i < clearRefs.size(); i++) {
            assertCollected(clearRefs.get(i), "Registry slot " + i + " must be released by clear()");
        }

        // 3. MorphScratch.clearEntries nulls out form references so keyforms are GC-eligible.
        final EditSubtreeCoordinator.MorphScratch scratch = new EditSubtreeCoordinator.MorphScratch();
        Object form0 = new Object();
        Object form1 = new Object();
        final WeakReference<Object> form0Ref = new WeakReference<>(form0);
        final WeakReference<Object> form1Ref = new WeakReference<>(form1);
        scratch.entries[0].set(form0, 0.0f);
        scratch.entries[1].set(form1, 1.0f);
        scratch.clearEntries(2);
        assertNull(scratch.entries[0].form);
        assertNull(scratch.entries[1].form);
        form0 = null;
        form1 = null;
        assertCollected(form0Ref, "MorphScratch entry 0 form must be released after clearEntries");
        assertCollected(form1Ref, "MorphScratch entry 1 form must be released after clearEntries");
    }

    @Test
    void documentClosePropagatesClearCachesToSubtreeParallelExecutorAndPreservesMarker() throws Exception {
        final ProjectFileLifecycleCoordinator lifecycle = new ProjectFileLifecycleCoordinator();
        final SubtreeParallelExecutor parallelExecutor = new SubtreeParallelExecutor();
        final ThreadLocal<Boolean> meshMarker = new ThreadLocal<>();
        final EditSubtreeCoordinator subtreeCoordinator = new EditSubtreeCoordinator(
                null,
                parallelExecutor,
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                new AtomicLong(),
                meshMarker);
        final EditOverlayElisionCoordinator overlayCoordinator =
                new EditOverlayElisionCoordinator(null, subtreeCoordinator);
        final EditSubtreeBridge subtreeBridge = new EditSubtreeBridge(subtreeCoordinator);
        final EditOverlayBridge overlayBridge = new EditOverlayBridge(overlayCoordinator);
        final WarpDeformEditBridge bridge = new WarpDeformEditBridge(subtreeBridge, overlayBridge, null, lifecycle);
        bridge.install();
        try {
            final List<WeakReference<?>> refs = runParallelDagCapturingModelGraph(parallelExecutor);
            fireLifecycle(lifecycle, ProjectFileOperationType.CLOSE, true);
            for (int i = 0; i < refs.size(); i++) {
                assertCollected(refs.get(i), "Document CLOSE must allow GC of SubtreeParallelExecutor reference #" + i);
            }

            // Executor must remain usable for future documents with its meshThreadMarker intact.
            final AtomicInteger markedRuns = new AtomicInteger();
            parallelExecutor.executeBatch(
                    SubtreeParallelExecutor.MIN_PARALLEL_MESHES, SubtreeParallelExecutor.MIN_PARALLEL_MESHES, idx -> {
                        if (Boolean.TRUE.equals(meshMarker.get())) {
                            markedRuns.incrementAndGet();
                        }
                    });
            assertEquals(
                    SubtreeParallelExecutor.MIN_PARALLEL_MESHES,
                    markedRuns.get(),
                    "Document CLOSE must preserve meshThreadMarker on reused SubtreeParallelExecutor");
        } finally {
            bridge.close();
            parallelExecutor.close();
            lifecycle.close();
        }
    }

    @Test
    void editSubtreeBridgeClearCachesAndCloseReleaseParallelExecutorWithoutCoordinator() throws Exception {
        final SubtreeParallelExecutor parallelExecutor = new SubtreeParallelExecutor();
        final EditSubtreeBridge subtreeBridge = new EditSubtreeBridge(null, null, null, parallelExecutor);
        try {
            final WeakReference<ThreadLocal<Boolean>> markerRef = registerFreshMeshMarker(parallelExecutor);
            final WeakReference<Object> capturedRef = runParallelBatchCapturingModel(parallelExecutor);

            subtreeBridge.clearCaches();
            assertCollected(
                    capturedRef,
                    "EditSubtreeBridge.clearCaches() must clear SubtreeParallelExecutor references even when coordinator is null");
            assertTrue(parallelExecutor.isParallelCapable());

            subtreeBridge.close();
            assertFalse(parallelExecutor.isParallelCapable());
            assertCollected(
                    markerRef, "EditSubtreeBridge.close() must close SubtreeParallelExecutor and release marker");
        } finally {
            subtreeBridge.close();
        }
    }

    private static List<WeakReference<?>> runParallelDagCapturingModelGraph(final SubtreeParallelExecutor executor) {
        final int[] dirtyDefIndices = {0, 1, 2, 3, 4};
        final boolean[] dirtyDefFlags = {true, true, true, true, true};
        final int[][] children = {{1, 2}, {3}, {4}, {}, {}};
        final int[] parents = {-1, 0, 0, 1, 2};
        final Object modelGraph = new Object();
        final AtomicInteger defRuns = new AtomicInteger();
        final AtomicInteger meshRuns = new AtomicInteger();
        executor.executeDagAndMeshes(
                dirtyDefIndices,
                dirtyDefFlags,
                children,
                parents,
                defIdx -> {
                    if (modelGraph.hashCode() != Integer.MIN_VALUE) {
                        defRuns.incrementAndGet();
                    }
                },
                SubtreeParallelExecutor.MIN_PARALLEL_MESHES,
                meshIdx -> {
                    if (modelGraph.hashCode() != Integer.MIN_VALUE) {
                        meshRuns.incrementAndGet();
                    }
                });
        assertEquals(dirtyDefIndices.length, defRuns.get());
        assertEquals(SubtreeParallelExecutor.MIN_PARALLEL_MESHES, meshRuns.get());
        return List.of(
                new WeakReference<>(modelGraph), new WeakReference<>(dirtyDefFlags), new WeakReference<>(children));
    }

    private static WeakReference<Object> runParallelBatchCapturingModel(final SubtreeParallelExecutor executor) {
        final Object model = new Object();
        final AtomicInteger runs = new AtomicInteger();
        executor.executeBatch(
                SubtreeParallelExecutor.MIN_PARALLEL_MESHES, SubtreeParallelExecutor.MIN_PARALLEL_MESHES, idx -> {
                    if (model.hashCode() != Integer.MIN_VALUE) {
                        runs.incrementAndGet();
                    }
                });
        assertEquals(SubtreeParallelExecutor.MIN_PARALLEL_MESHES, runs.get());
        return new WeakReference<>(model);
    }

    private static WeakReference<ThreadLocal<Boolean>> registerFreshMeshMarker(final SubtreeParallelExecutor executor) {
        final ThreadLocal<Boolean> marker = new ThreadLocal<>();
        executor.setMeshThreadMarker(marker);
        return new WeakReference<>(marker);
    }

    private static void fireLifecycle(
            final ProjectFileLifecycleCoordinator lifecycle,
            final ProjectFileOperationType type,
            final boolean succeeded) {
        final ProjectFileOperation op =
                new ProjectFileOperation(ProjectContentKind.MODEL, type, Optional.empty(), "Model A", Optional.empty());
        final ProjectFileLifecycleCoordinator.Invocation invocation = lifecycle.begin(op);
        final ProjectContentSnapshot snapshot = new ProjectContentSnapshot(
                ProjectContentKind.MODEL.name().toLowerCase(Locale.ROOT) + "-a",
                "Model A",
                ProjectContentKind.MODEL,
                Optional.empty(),
                List.of(),
                List.of());
        lifecycle.complete(invocation, snapshot, succeeded, null);
    }

    private static void assertCollected(final WeakReference<?> ref, final String message) {
        for (int attempt = 0; attempt < 40 && ref.get() != null; attempt++) {
            System.gc();
            try {
                Thread.sleep(15L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertNull(ref.get(), message);
    }

    /** Synthetic child/value holding a strong reference back to its WeakIdentityMap key. */
    private static final class BackReferencingNode {
        @SuppressWarnings("unused")
        private final Object owner;

        private BackReferencingNode(final Object owner) {
            this.owner = owner;
        }
    }
}
