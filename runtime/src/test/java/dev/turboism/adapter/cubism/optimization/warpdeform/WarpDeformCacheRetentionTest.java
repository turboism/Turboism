package dev.turboism.adapter.cubism.optimization.warpdeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditModelTopologyCache;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditOverlayElisionCoordinator;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditOverlaySelectionElider;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditSubtreeCoordinator;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditSubtreeWorkspace;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.SubtreeParallelExecutor;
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

            // Populate EditModelTopologyCache with weak reference to model and verify CLOSE eviction.
            EditModelTopologyCache topologyCache =
                    subtreeCoordinator.modelCaches.getOrCompute(model, EditModelTopologyCache::new);
            topologyCache.modelRef = new WeakReference<>(model);
            topologyCache.validBaseline = true;
            subtreeCoordinator.setLatestCache(topologyCache);
            subtreeCoordinator.recordDeformerSourceMutated(deformerSource);

            EditOverlayElisionCoordinator.OverlayEntry overlayEntry =
                    overlayCoordinator.entries.getOrCompute(deformer, EditOverlayElisionCoordinator.OverlayEntry::new);
            overlayEntry.primaryDrawRef = new WeakReference<>(new BackReferencingNode(deformer));
            overlayEntry.lastSubtreeCacheRef = new WeakReference<>(topologyCache);

            EditOverlaySelectionElider.SelectionDrawState selState =
                    overlayCoordinator.selectionDrawStates.getOrCompute(
                            viewHolder, EditOverlaySelectionElider.SelectionDrawState::new);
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
        topologyCache.modelRef = new WeakReference<>(deformer);
        entry.lastSubtreeCacheRef = new WeakReference<>(topologyCache);

        // Populate SelectionDrawState with back-references to viewHolder.
        EditOverlaySelectionElider.SelectionDrawState state = coordinator.selectionDrawStates.getOrCompute(
                viewHolder, EditOverlaySelectionElider.SelectionDrawState::new);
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
        final EditOverlaySelectionElider.SelectionDrawState state = new EditOverlaySelectionElider.SelectionDrawState();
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
        final EditSubtreeWorkspace.MorphScratch scratch = new EditSubtreeWorkspace.MorphScratch();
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

    @Test
    void modelCachesAllowsModelAndDocumentGraphCollectionWithoutClearCachesOrClose() {
        final EditSubtreeCoordinator coordinator = new EditSubtreeCoordinator(null, null);

        Object model = new Object();
        Object modelSource = new BackReferencingNode(model);
        Object document = new BackReferencingNode(modelSource);
        Object viewContext = new BackReferencingNode(model);
        Object renderContext = new BackReferencingNode(model);
        Object renderType = new BackReferencingNode(model);
        Object part = new BackReferencingNode(model);
        Object partSource = new BackReferencingNode(modelSource);
        Object deformer = new BackReferencingNode(model);
        Object deformerSource = new BackReferencingNode(modelSource);
        Object artMesh = new BackReferencingNode(model);
        Object artMeshSource = new BackReferencingNode(modelSource);
        Object affecter = new BackReferencingNode(model);
        Object defInterpForm = new BackReferencingNode(deformer);
        Object meshInterpForm = new BackReferencingNode(artMesh);
        Object parentGuid = new BackReferencingNode(part);
        Object selectionItem = new BackReferencingNode(deformer);

        final WeakReference<Object> modelRef = new WeakReference<>(model);
        final WeakReference<Object> modelSourceRef = new WeakReference<>(modelSource);
        final WeakReference<Object> documentRef = new WeakReference<>(document);
        final WeakReference<Object> viewContextRef = new WeakReference<>(viewContext);
        final WeakReference<Object> renderContextRef = new WeakReference<>(renderContext);
        final WeakReference<Object> partRef = new WeakReference<>(part);
        final WeakReference<Object> deformerRef = new WeakReference<>(deformer);
        final WeakReference<Object> artMeshRef = new WeakReference<>(artMesh);
        final WeakReference<Object> affecterRef = new WeakReference<>(affecter);
        final WeakReference<Object> defFormRef = new WeakReference<>(defInterpForm);
        final WeakReference<Object> meshFormRef = new WeakReference<>(meshInterpForm);

        EditModelTopologyCache cache = coordinator.modelCaches.getOrCompute(model, EditModelTopologyCache::new);
        final WeakReference<EditModelTopologyCache> cacheRef = new WeakReference<>(cache);
        cache.modelRef = EditModelTopologyCache.toWeakRef(model);
        cache.modelSourceRef = EditModelTopologyCache.toWeakRef(modelSource);
        cache.documentRef = EditModelTopologyCache.toWeakRef(document);
        cache.viewContextRef = EditModelTopologyCache.toWeakRef(viewContext);
        cache.renderContextRef = EditModelTopologyCache.toWeakRef(renderContext);
        cache.lastRenderTypeRef = EditModelTopologyCache.toWeakRef(renderType);
        cache.lastUpdCtxSelection = weakArray(selectionItem);
        cache.parts = weakArray(part);
        cache.partSources = weakArray(partSource);
        cache.deformers = weakArray(deformer);
        cache.deformerSources = weakArray(deformerSource);
        cache.allArtMeshes = weakArray(artMesh);
        cache.visibleMeshes = weakArray(artMesh);
        cache.visibleMeshSources = weakArray(artMeshSource);
        cache.affecters = weakArray(affecter);
        cache.lastDefInterpForm = weakArray(defInterpForm);
        cache.lastMeshInterpForm = weakArray(meshInterpForm);
        cache.lastMeshParentGuid = weakArray(parentGuid);
        cache.visibleMeshIndexByRef.put(artMesh, 0);
        cache.visibleMeshIndicesBySource.put(artMeshSource, new int[] {0});
        cache.deformerIndexByRef.put(deformer, 0);
        cache.deformerEpochs.put(deformerSource, 1L);
        cache.validBaseline = true;
        coordinator.setLatestCache(cache);
        coordinator.recordDeformerSourceMutated(deformerSource);

        // Drop all external strong references without calling clearCaches() or firing CLOSE.
        cache = null;
        model = null;
        modelSource = null;
        document = null;
        viewContext = null;
        renderContext = null;
        renderType = null;
        part = null;
        partSource = null;
        deformer = null;
        deformerSource = null;
        artMesh = null;
        artMeshSource = null;
        affecter = null;
        defInterpForm = null;
        meshInterpForm = null;
        parentGuid = null;
        selectionItem = null;

        assertCollected(modelRef, "CModel must be collected without clearCaches() or CLOSE");
        assertCollected(modelSourceRef, "CModelSource must be collected without clearCaches() or CLOSE");
        assertCollected(documentRef, "Document must be collected without clearCaches() or CLOSE");
        assertCollected(viewContextRef, "ViewContext must be collected without clearCaches() or CLOSE");
        assertCollected(renderContextRef, "RenderContext must be collected without clearCaches() or CLOSE");
        assertCollected(partRef, "CPart must be collected without clearCaches() or CLOSE");
        assertCollected(deformerRef, "Deformer must be collected without clearCaches() or CLOSE");
        assertCollected(artMeshRef, "CArtMesh must be collected without clearCaches() or CLOSE");
        assertCollected(affecterRef, "Affecter must be collected without clearCaches() or CLOSE");
        assertCollected(defFormRef, "Deformer interpolated form must be collected without clearCaches() or CLOSE");
        assertCollected(meshFormRef, "Mesh interpolated form must be collected without clearCaches() or CLOSE");

        // Next access expunges stale WeakIdentityMap entries and allows EditModelTopologyCache collection.
        assertNull(coordinator.modelCaches.get(new Object()));
        assertCollected(cacheRef, "EditModelTopologyCache must be collected after stale entry expunge");
        assertNull(coordinator.latestCacheSnapshot());
    }

    @Test
    void multiDocumentTabsKeepLiveModelsWarmWhileDiscardedModelCollects() {
        final EditSubtreeCoordinator coordinator = new EditSubtreeCoordinator(null, null);

        Object modelA = new Object();
        final Object modelB = new Object();
        final WeakReference<Object> modelARef = new WeakReference<>(modelA);

        EditModelTopologyCache cacheA = coordinator.modelCaches.getOrCompute(modelA, EditModelTopologyCache::new);
        cacheA.modelRef = EditModelTopologyCache.toWeakRef(modelA);
        cacheA.deformers = weakArray(new BackReferencingNode(modelA));
        cacheA.validBaseline = true;

        final EditModelTopologyCache cacheB = coordinator.modelCaches.getOrCompute(modelB, EditModelTopologyCache::new);
        cacheB.modelRef = EditModelTopologyCache.toWeakRef(modelB);
        cacheB.deformers = weakArray(new BackReferencingNode(modelB));
        cacheB.validBaseline = true;

        // Both open tabs stay warm in cache.
        assertSame(cacheA, coordinator.modelCaches.get(modelA));
        assertSame(cacheB, coordinator.modelCaches.get(modelB));

        // Discarding modelA allows GC without disturbing live modelB.
        cacheA = null;
        modelA = null;
        assertCollected(modelARef, "Discarded model tab should be collected while another tab remains open");
        assertSame(cacheB, coordinator.modelCaches.get(modelB));
        assertTrue(cacheB.matchesModel(modelB));
    }

    @Test
    void shouldSkipCleanArtMeshAppearanceHandlesClearedModelRefSafely() {
        final EditSubtreeCoordinator coordinator = new EditSubtreeCoordinator(null, null);
        final Object model = new Object();
        final Object mesh = new Object();

        final EditModelTopologyCache cache = coordinator.modelCaches.getOrCompute(model, EditModelTopologyCache::new);
        cache.modelRef = new WeakReference<>(model);
        cache.visibleMeshes = weakArray(mesh);
        cache.visibleMeshIndexByRef.put(mesh, 0);
        cache.validBaseline = true;
        cache.armAppearanceSkip(Thread.currentThread(), new boolean[] {false});
        coordinator.setLatestCache(cache);

        // Live weak reference allows clean appearance skip.
        assertTrue(coordinator.shouldSkipCleanArtMeshAppearance(mesh, model));

        // Null model fails closed without NPE.
        assertFalse(coordinator.shouldSkipCleanArtMeshAppearance(mesh, null));

        // Cleared modelRef fails closed without NPE.
        cache.armAppearanceSkip(Thread.currentThread(), new boolean[] {false});
        cache.modelRef.clear();
        assertFalse(coordinator.shouldSkipCleanArtMeshAppearance(mesh, model));
        assertFalse(coordinator.shouldSkipCleanArtMeshAppearance(mesh, null));
    }

    @Test
    void topologyCacheWeakReferenceHelpersFailClosedWhenCleared() throws Throwable {
        final Object live = new Object();
        final WeakReference<Object> liveRef = new WeakReference<>(live);
        assertTrue(EditModelTopologyCache.matchesWeakRef(liveRef, live));
        assertFalse(EditModelTopologyCache.matchesWeakRef(liveRef, new Object()));
        assertFalse(EditModelTopologyCache.matchesWeakRef(liveRef, null));
        assertTrue(EditModelTopologyCache.matchesWeakRef(null, null));
        assertFalse(EditModelTopologyCache.matchesWeakRef(null, live));

        final WeakReference<Object> clearedRef = new WeakReference<>(new Object());
        clearedRef.clear();
        assertFalse(EditModelTopologyCache.matchesWeakRef(clearedRef, null));
        assertFalse(EditModelTopologyCache.matchesWeakRef(clearedRef, live));

        final Object model = new Object();
        final Object modelSource = new Object();
        final Object doc = new Object();
        final Object viewCtx = new Object();
        final Object renderCtx = new Object();
        final Object mesh = new Object();

        final EditModelTopologyCache cache = new EditModelTopologyCache();
        cache.validBaseline = true;
        cache.modelRef = new WeakReference<>(model);
        cache.modelSourceRef = new WeakReference<>(modelSource);
        cache.documentRef = new WeakReference<>(doc);
        cache.viewContextRef = new WeakReference<>(viewCtx);
        cache.renderContextRef = new WeakReference<>(renderCtx);
        cache.visibleMeshes = weakArray(mesh);

        // Clearing any top-level weak ref or visibleMesh entry must fail closed before host handle access.
        cache.documentRef.clear();
        assertFalse(cache.matchesTopologyAndGlobals(
                model, modelSource, doc, viewCtx, null, renderCtx, List.of(mesh), null));

        cache.documentRef = new WeakReference<>(doc);
        cache.visibleMeshes[0].clear();
        assertFalse(cache.matchesTopologyAndGlobals(
                model, modelSource, doc, viewCtx, null, renderCtx, List.of(mesh), null));
    }

    @Test
    void documentReloadOrInPlaceReplaceClearsCachesWhileDistinctTabOpenPreservesThem() throws Exception {
        final ProjectFileLifecycleCoordinator lifecycle = new ProjectFileLifecycleCoordinator();
        final EditSubtreeCoordinator subtreeCoordinator = new EditSubtreeCoordinator(null, null);
        final EditOverlayElisionCoordinator overlayCoordinator =
                new EditOverlayElisionCoordinator(null, subtreeCoordinator);
        final EditSubtreeBridge subtreeBridge = new EditSubtreeBridge(subtreeCoordinator);
        final EditOverlayBridge overlayBridge = new EditOverlayBridge(overlayCoordinator);
        final WarpDeformEditBridge bridge = new WarpDeformEditBridge(subtreeBridge, overlayBridge, null, lifecycle);
        bridge.install();
        try {
            // Opening document A tracks it as open.
            fireLifecycle(lifecycle, ProjectFileOperationType.OPEN, "model-a", Optional.empty(), true);
            final Object modelA = new Object();
            final EditModelTopologyCache cacheA =
                    subtreeCoordinator.modelCaches.getOrCompute(modelA, EditModelTopologyCache::new);
            subtreeCoordinator.setLatestCache(cacheA);

            // Opening a distinct document B tab keeps document A's cache warm.
            fireLifecycle(lifecycle, ProjectFileOperationType.OPEN, "model-b", Optional.empty(), true);
            assertSame(cacheA, subtreeCoordinator.modelCaches.get(modelA));

            // Reloading already-open document A clears stale caches.
            fireLifecycle(lifecycle, ProjectFileOperationType.OPEN, "model-a", Optional.empty(), true);
            assertNull(subtreeCoordinator.modelCaches.get(modelA));
            assertNull(subtreeCoordinator.latestCacheSnapshot());

            // In-place replace (request targeting an existing contentId) clears stale caches.
            final Object modelB = new Object();
            subtreeCoordinator.modelCaches.getOrCompute(modelB, EditModelTopologyCache::new);
            fireLifecycle(lifecycle, ProjectFileOperationType.OPEN, "model-c", Optional.of("model-b"), true);
            assertNull(subtreeCoordinator.modelCaches.get(modelB));
        } finally {
            bridge.close();
            lifecycle.close();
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
        fireLifecycle(
                lifecycle,
                type,
                ProjectContentKind.MODEL.name().toLowerCase(Locale.ROOT) + "-a",
                Optional.empty(),
                succeeded);
    }

    private static void fireLifecycle(
            final ProjectFileLifecycleCoordinator lifecycle,
            final ProjectFileOperationType type,
            final String contentId,
            final Optional<String> requestContentId,
            final boolean succeeded) {
        final ProjectFileOperation op =
                new ProjectFileOperation(ProjectContentKind.MODEL, type, requestContentId, "Model A", Optional.empty());
        final ProjectFileLifecycleCoordinator.Invocation invocation = lifecycle.begin(op);
        final ProjectContentSnapshot snapshot = new ProjectContentSnapshot(
                contentId, "Model A", ProjectContentKind.MODEL, Optional.empty(), List.of(), List.of());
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

    private static WeakReference<Object>[] weakArray(final Object... items) {
        final WeakReference<Object>[] refs = EditModelTopologyCache.newWeakArray(items.length);
        for (int i = 0; i < items.length; i++) {
            refs[i] = EditModelTopologyCache.toWeakRef(items[i]);
        }
        return refs;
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
