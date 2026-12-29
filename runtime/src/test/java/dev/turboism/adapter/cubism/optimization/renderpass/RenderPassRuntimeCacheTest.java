package dev.turboism.adapter.cubism.optimization.renderpass;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * Offline unit tests for {@link RenderPassRuntimeCache} and the new runtime-cache slots published
 * by {@link RenderPassTraversalBridge}.
 */
final class RenderPassRuntimeCacheTest {

    @Test
    void flatCacheHitsOnSteadyStateIsolatesFlagSlotsAndInvalidatesOnTopologyEpoch() {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);
        final Object root = new Object();
        final Object r1 = new Object();
        final Object r2 = new Object();
        final Object r3 = new Object();

        // First lookup for flags=0 misses and returns -topologyEpoch.
        final ArrayList<Object> out = new ArrayList<>();
        final long firstLookup = cache.tryFillFromCache(root, 0, out);
        assertTrue(firstLookup < 0L, "expected negative -topologyEpoch on miss");
        assertTrue(out.isEmpty());

        // Populate and store snapshot for flags=0.
        out.add(r1);
        out.add(r2);
        final long version0 = cache.storeSnapshot(root, 0, -firstLookup, out);
        assertTrue(version0 > 0L);

        // Second lookup for flags=0 hits and populates outList identically.
        out.clear();
        final long hitVersion = cache.tryFillFromCache(root, 0, out);
        assertEquals(version0, hitVersion);
        assertEquals(List.of(r1, r2), out);

        // Different flags slot (e.g. export53=true -> flags=2) misses independently.
        out.clear();
        final long flag2Miss = cache.tryFillFromCache(root, 2, out);
        assertTrue(flag2Miss < 0L);
        out.add(r3);
        final long version2 = cache.storeSnapshot(root, 2, -flag2Miss, out);
        assertTrue(version2 > version0);

        // flags=0 still returns its own cached snapshot.
        out.clear();
        assertEquals(version0, cache.tryFillFromCache(root, 0, out));
        assertEquals(List.of(r1, r2), out);

        // Bumping topologyEpoch invalidates both slots immediately.
        cache.topologyEpoch().incrementAndGet();
        out.clear();
        assertTrue(cache.tryFillFromCache(root, 0, out) < 0L);
        assertTrue(out.isEmpty());
        assertTrue(cache.tryFillFromCache(root, 2, out) < 0L);
        assertTrue(out.isEmpty());

        final Map<String, Long> stats = cache.statsSnapshot();
        assertEquals(2L, stats.get("cacheHits"));
        assertEquals(4L, stats.get("cacheMisses"));
    }

    @Test
    void storeSnapshotRejectsRacedTraversalWhenTopologyChangesMidWalk() {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);
        final Object root = new Object();
        final ArrayList<Object> out = new ArrayList<>();

        final long miss = cache.tryFillFromCache(root, 0, out);
        assertTrue(miss < 0L);
        out.add(new Object());

        // Topology mutates during traversal.
        cache.topologyEpoch().incrementAndGet();

        // Store must reject the stale snapshot and return 0L.
        assertEquals(0L, cache.storeSnapshot(root, 0, -miss, out));

        // Subsequent lookup must still miss.
        out.clear();
        assertTrue(cache.tryFillFromCache(root, 0, out) < 0L);
    }

    @Test
    void perRootTopologyEpochIsolatesIndependentRootsAndSupportsGlobalFallback() {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);
        final Object rootA = new Object();
        final Object rootB = new Object();
        final Object rendererA = new Object();
        final Object rendererB = new Object();

        final ArrayList<Object> outA = new ArrayList<>();
        final long missA = cache.tryFillFromCache(rootA, 0, outA);
        assertTrue(missA < 0L);
        outA.add(rendererA);
        final long versionA = cache.storeSnapshot(rootA, 0, -missA, outA);
        assertTrue(versionA > 0L);

        final ArrayList<Object> outB = new ArrayList<>();
        final long missB = cache.tryFillFromCache(rootB, 0, outB);
        assertTrue(missB < 0L);
        outB.add(rendererB);
        final long versionB = cache.storeSnapshot(rootB, 0, -missB, outB);
        assertTrue(versionB > 0L);

        final long globalBefore = cache.topologyEpoch().get();
        final long epochABefore = cache.rootTopologyEpoch(rootA);
        final long epochBBefore = cache.rootTopologyEpoch(rootB);

        // Invalidating rootB must NOT invalidate rootA or bump global topologyEpoch.
        cache.invalidateRoot(rootB);
        assertEquals(globalBefore, cache.topologyEpoch().get());
        assertEquals(epochABefore, cache.rootTopologyEpoch(rootA));
        assertTrue(cache.rootTopologyEpoch(rootB) > epochBBefore);

        outA.clear();
        assertEquals(versionA, cache.tryFillFromCache(rootA, 0, outA));
        assertEquals(List.of(rendererA), outA);

        outB.clear();
        assertTrue(cache.tryFillFromCache(rootB, 0, outB) < 0L);
        assertTrue(outB.isEmpty());

        // Global fallback (null root) bumps topologyEpoch and invalidates rootA as well.
        cache.invalidateRoot(null);
        assertTrue(cache.topologyEpoch().get() > globalBefore);
        outA.clear();
        assertTrue(cache.tryFillFromCache(rootA, 0, outA) < 0L);
        assertTrue(outA.isEmpty());
    }

    @Test
    void storeSnapshotRejectsRacedTraversalWhenRootInvalidatedOrEvictedMidWalk() {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);
        final Object root = new Object();
        final ArrayList<Object> out = new ArrayList<>();

        final long miss1 = cache.tryFillFromCache(root, 0, out);
        assertTrue(miss1 < 0L);
        out.add(new Object());
        cache.invalidateRoot(root);
        assertEquals(0L, cache.storeSnapshot(root, 0, -miss1, out));

        out.clear();
        final long miss2 = cache.tryFillFromCache(root, 0, out);
        assertTrue(miss2 < 0L);
        out.add(new Object());
        cache.evict(root);
        assertEquals(0L, cache.storeSnapshot(root, 0, -miss2, out));
    }

    @Test
    void failClosedWhenInvalidationHooksInactiveOrDegradeSwitchDisabled() {
        final RenderPassRuntimeCache inactive = new RenderPassRuntimeCache(null, null, false);
        final Object root = new Object();
        final ArrayList<Object> out = new ArrayList<>();
        assertEquals(0L, inactive.tryFillFromCache(root, 0, out));
        assertFalse(inactive.beginSortPrepCheck(1L, null, List.of()));
        assertFalse(inactive.sortKeyReuseActiveFlag().get());

        final RenderPassRuntimeCache active = new RenderPassRuntimeCache(null, null, true);
        final String prevFlat = System.getProperty(RenderPassRuntimeCache.FLAT_CACHE_ENABLE_PROPERTY);
        final String prevSort = System.getProperty(RenderPassRuntimeCache.SORT_KEY_REUSE_ENABLE_PROPERTY);
        try {
            // Mutating system properties without refreshConfig() must NOT affect hot-path cached flags.
            System.setProperty(RenderPassRuntimeCache.FLAT_CACHE_ENABLE_PROPERTY, "false");
            assertTrue(
                    active.tryFillFromCache(root, 0, out) < 0L,
                    "hot path must use cached volatile flag instead of System.getProperty");

            // After refreshConfig(), cached flags take effect immediately.
            active.refreshConfig();
            assertEquals(0L, active.tryFillFromCache(root, 0, out));

            System.setProperty(RenderPassRuntimeCache.SORT_KEY_REUSE_ENABLE_PROPERTY, "true");
            assertFalse(active.sortKeyReuseActiveFlag().get());
            active.refreshConfig();
            assertTrue(active.sortKeyReuseActiveFlag().get());

            System.setProperty(RenderPassRuntimeCache.SORT_KEY_REUSE_ENABLE_PROPERTY, "false");
            active.refreshConfig();
            assertFalse(active.sortKeyReuseActiveFlag().get());
            assertFalse(active.beginSortPrepCheck(1L, null, List.of()));
        } finally {
            restoreProp(RenderPassRuntimeCache.FLAT_CACHE_ENABLE_PROPERTY, prevFlat);
            restoreProp(RenderPassRuntimeCache.SORT_KEY_REUSE_ENABLE_PROPERTY, prevSort);
        }
    }

    @Test
    void reentrantStackPoolIsolatesNestedPassesClearsReferencesAndReusesInstances() {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);

        final ArrayList<Object> outer = cache.acquireTraversalStack();
        outer.add("entity-outer");
        final ArrayList<Object> inner = cache.acquireTraversalStack();
        assertNotSame(outer, inner);
        inner.add("entity-inner");

        cache.releaseTraversalStack(inner);
        assertTrue(inner.isEmpty(), "released stack must clear all entity references");
        assertEquals(List.of("entity-outer"), outer, "outer stack must remain intact");

        cache.releaseTraversalStack(outer);
        assertTrue(outer.isEmpty(), "released outer stack must clear all entity references");

        // Next acquire reuses the same pooled instance without allocating.
        final ArrayList<Object> reused = cache.acquireTraversalStack();
        assertSame(outer, reused);
        assertTrue(cache.statsSnapshot().get("stackPoolReuses") >= 1L);
        cache.releaseTraversalStack(reused);

        // Overflow depth (> 4) allocates safely and clears on release.
        final List<ArrayList<Object>> held = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            final ArrayList<Object> s = cache.acquireTraversalStack();
            s.add("item-" + i);
            held.add(s);
        }
        for (int i = held.size() - 1; i >= 0; i--) {
            final ArrayList<Object> s = held.get(i);
            cache.releaseTraversalStack(s);
            assertTrue(s.isEmpty());
        }
    }

    @Test
    void sortPrepReuseIsDisabledByDefaultAndFailsClosedEvenWithUnknownOrMovingEntities() {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);
        final List<Object> renderers = List.of(new Object());

        // Sort-key reuse is fail-closed (disabled by default) because sorting Z depends on per-frame
        // mesh positions and GTransform matrices.
        assertFalse(cache.beginSortPrepCheck(1L, null, renderers));
        cache.finishSortPrep();
        assertFalse(cache.beginSortPrepCheck(1L, null, renderers));
        assertEquals(0L, cache.statsSnapshot().get("sortPrepSkips"));
        assertEquals(2L, cache.statsSnapshot().get("sortPrepRuns"));
    }

    @Test
    void flatCacheEvictsExplicitlyAndBreaksCyclicRetentionForGc() throws InterruptedException {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);

        // 1. Explicit evict(root) immediately removes the entry.
        final Object disposableRoot = new Object();
        final ArrayList<Object> out = new ArrayList<>();
        final long miss = cache.tryFillFromCache(disposableRoot, 0, out);
        assertTrue(miss < 0L);
        out.add(new Object());
        assertTrue(cache.storeSnapshot(disposableRoot, 0, -miss, out) > 0L);
        assertEquals(1, cache.flatCacheSize());
        cache.evict(disposableRoot);
        assertEquals(0, cache.flatCacheSize());

        // 2. Cyclic reference: renderer strongly references its GEntity -> model root.
        // Because Snapshot stores a WeakReference<Object>[] instead of strong Object[],
        // dropping external strong references allows GC to collect the entire model graph and
        // expunge the WeakIdentityMap entry.
        Object cyclicRoot = new Object();
        Object cyclicRenderer = new CyclicRenderer(cyclicRoot);
        final WeakReference<Object> rootRef = new WeakReference<>(cyclicRoot);
        final ArrayList<Object> cyclicOut = new ArrayList<>();
        final long cyclicMiss = cache.tryFillFromCache(cyclicRoot, 0, cyclicOut);
        assertTrue(cyclicMiss < 0L);
        cyclicOut.add(cyclicRenderer);
        assertTrue(cache.storeSnapshot(cyclicRoot, 0, -cyclicMiss, cyclicOut) > 0L);
        assertEquals(1, cache.flatCacheSize());

        // Drop all strong references to root and renderer.
        cyclicOut.clear();
        cyclicRenderer = null;
        cyclicRoot = null;

        for (int i = 0; i < 50 && (rootRef.get() != null || cache.flatCacheSize() > 0); i++) {
            System.gc();
            Thread.sleep(20L);
        }
        assertNull(rootRef.get(), "cyclic renderer->root graph must not be pinned by flatCache");
        assertEquals(0, cache.flatCacheSize(), "flatCache entry must be expunged after model root GC");
    }

    @Test
    void bridgePublishesAndRestoresAllRuntimeCacheSlots() {
        final List<String> keys = List.of(
                RenderPassTraversalBridge.TOPOLOGY_EPOCH_PROPERTY,
                RenderPassTraversalBridge.DRAW_ORDER_EPOCH_PROPERTY,
                RenderPassTraversalBridge.TRAVERSAL_LOOKUP_PROPERTY,
                RenderPassTraversalBridge.TRAVERSAL_STORE_PROPERTY,
                RenderPassTraversalBridge.TRAVERSAL_EVICT_PROPERTY,
                RenderPassTraversalBridge.INVALIDATE_ENTITY_PROPERTY,
                RenderPassTraversalBridge.INVALIDATE_PARENT_CHANGE_PROPERTY,
                RenderPassTraversalBridge.INVALIDATE_DISPOSE_PROPERTY,
                RenderPassTraversalBridge.INVALIDATE_RENDERER_CHANGED_PROPERTY,
                RenderPassTraversalBridge.RENDERER_GUARD_BEGIN_PROPERTY,
                RenderPassTraversalBridge.RENDERER_GUARD_END_PROPERTY,
                RenderPassTraversalBridge.SORT_KEY_REUSE_ACTIVE_PROPERTY,
                RenderPassTraversalBridge.STACK_ACQUIRE_PROPERTY,
                RenderPassTraversalBridge.STACK_RELEASE_PROPERTY,
                RenderPassTraversalBridge.SORT_PREP_BEGIN_PROPERTY,
                RenderPassTraversalBridge.SORT_PREP_FINISH_PROPERTY,
                RenderPassTraversalBridge.RUNTIME_CACHE_STATS_PROPERTY);
        final Object[] previous = keys.stream().map(System.getProperties()::get).toArray();
        try (RenderPassTraversalBridge bridge = new RenderPassTraversalBridge(null, "a", true)) {
            assertTrue(bridge.runtimeCache().invalidationHooksActive());
            bridge.install();
            for (final String key : keys) {
                assertTrue(System.getProperties().containsKey(key), "missing published slot: " + key);
            }
            bridge.close();
            for (int i = 0; i < keys.size(); i++) {
                if (previous[i] == null) {
                    assertNull(System.getProperties().get(keys.get(i)));
                } else {
                    assertSame(previous[i], System.getProperties().get(keys.get(i)));
                }
            }
        } finally {
            for (int i = 0; i < keys.size(); i++) {
                if (previous[i] == null) {
                    System.getProperties().remove(keys.get(i));
                } else {
                    System.getProperties().put(keys.get(i), previous[i]);
                }
            }
        }
    }

    @Test
    void concurrentPerRootInvalidationAndLookupsMaintainConsistency() throws Exception {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);
        final Object stableRoot = new Object();
        final Object churnRoot = new Object();
        final Object stableRenderer = new Object();
        final Object churnRenderer = new Object();

        final ArrayList<Object> prime = new ArrayList<>();
        final long miss = cache.tryFillFromCache(stableRoot, 0, prime);
        assertTrue(miss < 0L);
        final long expectedStablePackedEpoch = -miss;
        final long expectedStableRootEpoch = cache.rootTopologyEpoch(stableRoot);
        prime.add(stableRenderer);
        final long stableVersion = cache.storeSnapshot(stableRoot, 0, expectedStablePackedEpoch, prime);
        assertTrue(stableVersion > 0L);

        final int iterations = 2_000;
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicBoolean stop = new AtomicBoolean(false);
        final ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            final Future<?> invalidator = pool.submit(() -> {
                awaitQuietly(start);
                for (int i = 0; i < iterations; i++) {
                    cache.invalidateRoot(churnRoot);
                }
                stop.set(true);
            });
            final Future<?> churnWorker = pool.submit(() -> {
                awaitQuietly(start);
                final ArrayList<Object> out = new ArrayList<>();
                while (!stop.get()) {
                    out.clear();
                    final long token = cache.tryFillFromCache(churnRoot, 0, out);
                    if (token < 0L) {
                        out.add(churnRenderer);
                        cache.storeSnapshot(churnRoot, 0, -token, out);
                    } else if (token > 0L) {
                        assertEquals(List.of(churnRenderer), out);
                    }
                }
            });
            final Future<?> stableReader = pool.submit(() -> {
                awaitQuietly(start);
                final ArrayList<Object> out = new ArrayList<>();
                long currentStableVersion = stableVersion;
                while (!stop.get()) {
                    out.clear();
                    assertEquals(
                            expectedStableRootEpoch,
                            cache.rootTopologyEpoch(stableRoot),
                            "churn on unrelated root must never bump stableRoot epoch");
                    final long token = cache.tryFillFromCache(stableRoot, 0, out);
                    if (token > 0L) {
                        assertEquals(currentStableVersion, token);
                        assertEquals(List.of(stableRenderer), out);
                    } else {
                        // WeakReference<Object[]> may be cleared by an incidental minor GC,
                        // but the packed epoch token must remain identical (zero invalidations).
                        assertEquals(expectedStablePackedEpoch, -token);
                        out.add(stableRenderer);
                        currentStableVersion = cache.storeSnapshot(stableRoot, 0, -token, out);
                        assertTrue(currentStableVersion > 0L);
                    }
                }
            });

            start.countDown();
            invalidator.get();
            churnWorker.get();
            stableReader.get();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void strongReachableRenderersSurviveRepeatedGcWithStableSnapshotVersion() {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);
        final Object root = new Object();
        final Object r1 = new Object();
        final Object r2 = new Object();
        final Object r3 = new Object();

        final ArrayList<Object> out = new ArrayList<>();
        final long missToken = cache.tryFillFromCache(root, 0, out);
        assertTrue(missToken < 0L);
        out.add(r1);
        out.add(r2);
        out.add(r3);
        final long storedVersion = cache.storeSnapshot(root, 0, -missToken, out);
        assertTrue(storedVersion > 0L);
        assertTrue(cache.hasSnapshotInSlot(root, 0));

        final long missesBeforeGc = cache.statsSnapshot().get("cacheMisses");
        for (int i = 0; i < 5; i++) {
            System.gc();
            out.clear();
            final long hitVersion = cache.tryFillFromCache(root, 0, out);
            assertEquals(storedVersion, hitVersion, "snapshotVersion must remain stable after GC iteration " + i);
            assertEquals(List.of(r1, r2, r3), out);
        }

        final Map<String, Long> stats = cache.statsSnapshot();
        assertEquals(5L, stats.get("cacheHits"));
        assertEquals(missesBeforeGc, stats.get("cacheMisses"));
        // Keep strong references alive past GC assertions.
        assertSame(r1, out.get(0));
        assertSame(r2, out.get(1));
        assertSame(r3, out.get(2));
    }

    @Test
    void clearedElementWeakRefRollsBackOutListEvictsSlotAndAllowsRebuild() throws InterruptedException {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);
        final Object root = new Object();
        final Object strongFirst = new Object();
        Object ephemeralMiddle = new Object();
        final Object strongLast = new Object();
        final WeakReference<Object> ephemeralRef = new WeakReference<>(ephemeralMiddle);

        final ArrayList<Object> out = new ArrayList<>();
        final long missToken = cache.tryFillFromCache(root, 0, out);
        assertTrue(missToken < 0L);
        out.add(strongFirst);
        out.add(ephemeralMiddle);
        out.add(strongLast);
        final long initialVersion = cache.storeSnapshot(root, 0, -missToken, out);
        assertTrue(initialVersion > 0L);
        assertTrue(cache.hasSnapshotInSlot(root, 0));

        // Drop strong reference to the middle renderer only.
        out.clear();
        ephemeralMiddle = null;

        for (int i = 0; i < 50 && ephemeralRef.get() != null; i++) {
            System.gc();
            Thread.sleep(20L);
        }
        assertNull(ephemeralRef.get(), "ephemeral renderer should be collected by GC");

        // Pre-populate outList with a sentinel to verify rollback restores exact pre-call state
        // without leaving strongFirst behind.
        final Object preExistingSentinel = new Object();
        out.add(preExistingSentinel);
        final long hitsBefore = cache.statsSnapshot().get("cacheHits");
        final long missesBefore = cache.statsSnapshot().get("cacheMisses");

        final long expiredToken = cache.tryFillFromCache(root, 0, out);
        assertTrue(expiredToken < 0L, "expired snapshot must return negative epoch token");
        assertEquals(
                List.of(preExistingSentinel),
                out,
                "outList must be cleanly rolled back to pre-call state on dead element");
        assertFalse(cache.hasSnapshotInSlot(root, 0), "expired slot must be atomically evicted via CAS");
        assertEquals(hitsBefore, cache.statsSnapshot().get("cacheHits"));
        assertEquals(missesBefore + 1L, cache.statsSnapshot().get("cacheMisses"));

        // Rebuilding the snapshot after eviction must succeed and hit on subsequent lookups.
        out.clear();
        out.add(strongFirst);
        out.add(strongLast);
        final long rebuiltVersion = cache.storeSnapshot(root, 0, -expiredToken, out);
        assertTrue(rebuiltVersion > initialVersion);
        assertTrue(cache.hasSnapshotInSlot(root, 0));

        out.clear();
        assertEquals(rebuiltVersion, cache.tryFillFromCache(root, 0, out));
        assertEquals(List.of(strongFirst, strongLast), out);
    }

    @Test
    void emptyRendererSnapshotSurvivesGcAndHitsCleanly() {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);
        final Object root = new Object();
        final ArrayList<Object> out = new ArrayList<>();

        final long missToken = cache.tryFillFromCache(root, 0, out);
        assertTrue(missToken < 0L);
        final long emptyVersion = cache.storeSnapshot(root, 0, -missToken, out);
        assertTrue(emptyVersion > 0L);
        assertTrue(cache.hasSnapshotInSlot(root, 0));

        final long missesBefore = cache.statsSnapshot().get("cacheMisses");
        for (int i = 0; i < 3; i++) {
            System.gc();
            out.clear();
            assertEquals(emptyVersion, cache.tryFillFromCache(root, 0, out));
            assertTrue(out.isEmpty());
        }
        assertEquals(3L, cache.statsSnapshot().get("cacheHits"));
        assertEquals(missesBefore, cache.statsSnapshot().get("cacheMisses"));
    }

    @Test
    void storeSnapshotFailsClosedWhenListContainsNullElement() {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);
        final Object root = new Object();
        final ArrayList<Object> out = new ArrayList<>();

        final long missToken = cache.tryFillFromCache(root, 0, out);
        assertTrue(missToken < 0L);
        out.add(new Object());
        out.add(null);
        assertEquals(0L, cache.storeSnapshot(root, 0, -missToken, out));
        assertFalse(cache.hasSnapshotInSlot(root, 0));
    }

    private static void awaitQuietly(final CountDownLatch latch) {
        try {
            latch.await();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void restoreProp(final String key, final String previous) {
        if (previous == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, previous);
        }
    }

    private record CyclicRenderer(Object owningRoot) {}
}
