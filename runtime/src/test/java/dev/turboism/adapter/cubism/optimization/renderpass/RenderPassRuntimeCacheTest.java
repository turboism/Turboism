package dev.turboism.adapter.cubism.optimization.renderpass;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
    void failClosedWhenInvalidationHooksInactiveOrDegradeSwitchDisabled() {
        final RenderPassRuntimeCache inactive = new RenderPassRuntimeCache(null, null, false);
        final Object root = new Object();
        final ArrayList<Object> out = new ArrayList<>();
        assertEquals(0L, inactive.tryFillFromCache(root, 0, out));
        assertFalse(inactive.beginSortPrepCheck(1L, null, List.of()));

        final RenderPassRuntimeCache active = new RenderPassRuntimeCache(null, null, true);
        final String prevFlat = System.getProperty(RenderPassRuntimeCache.FLAT_CACHE_ENABLE_PROPERTY);
        final String prevSort = System.getProperty(RenderPassRuntimeCache.SORT_KEY_REUSE_ENABLE_PROPERTY);
        try {
            System.setProperty(RenderPassRuntimeCache.FLAT_CACHE_ENABLE_PROPERTY, "false");
            assertEquals(0L, active.tryFillFromCache(root, 0, out));

            System.setProperty(RenderPassRuntimeCache.SORT_KEY_REUSE_ENABLE_PROPERTY, "false");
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
    void sortPrepReuseFailsClosedWhenKnownRenderersCannotBeResolved() {
        final RenderPassRuntimeCache cache = new RenderPassRuntimeCache(null, null, true);
        final List<Object> unknownRenderers = List.of(new Object());

        // With null hostLoader, knownRendererClasses is empty -> non-empty list cannot be proven safe.
        assertFalse(cache.beginSortPrepCheck(1L, null, unknownRenderers));
        cache.finishSortPrep();
        assertFalse(cache.beginSortPrepCheck(1L, null, unknownRenderers));
        assertEquals(0L, cache.statsSnapshot().get("sortPrepSkips"));
        assertEquals(2L, cache.statsSnapshot().get("sortPrepRuns"));
    }

    @Test
    void bridgePublishesAndRestoresAllRuntimeCacheSlots() {
        final List<String> keys = List.of(
                RenderPassTraversalBridge.TOPOLOGY_EPOCH_PROPERTY,
                RenderPassTraversalBridge.DRAW_ORDER_EPOCH_PROPERTY,
                RenderPassTraversalBridge.TRAVERSAL_LOOKUP_PROPERTY,
                RenderPassTraversalBridge.TRAVERSAL_STORE_PROPERTY,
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

    private static void restoreProp(final String key, final String previous) {
        if (previous == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, previous);
        }
    }
}
