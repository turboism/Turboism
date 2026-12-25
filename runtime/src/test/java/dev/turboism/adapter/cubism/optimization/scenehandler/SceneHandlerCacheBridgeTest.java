package dev.turboism.adapter.cubism.optimization.scenehandler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies compiled scene-handler detection and selective invalidation parity on public host types.
 */
final class SceneHandlerCacheBridgeTest {

    @TempDir
    Path root;

    private final Object prevGet = System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
    private final Object prevPut = System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);
    private final Object prevInv = System.getProperties().get(SceneHandlerCacheBridge.INVALIDATE_PROPERTY);
    private final Object prevStats = System.getProperties().get(SceneHandlerCacheBridge.STATS_PROPERTY);

    @AfterEach
    void restoreProperties() {
        restore(SceneHandlerCacheBridge.GET_PROPERTY, prevGet);
        restore(SceneHandlerCacheBridge.PUT_PROPERTY, prevPut);
        restore(SceneHandlerCacheBridge.INVALIDATE_PROPERTY, prevInv);
        restore(SceneHandlerCacheBridge.STATS_PROPERTY, prevStats);
    }

    @Test
    @SuppressWarnings("unchecked")
    void selectiveInvalidationDetectsDirectAndNestedMouseHandlersWithoutMethodHandleDrift() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);
                final Consumer<Object> invalidateFn =
                        (Consumer<Object>) System.getProperties().get(SceneHandlerCacheBridge.INVALIDATE_PROPERTY);

                final Object sceneRoot = f.newEntity(false, null);
                final Object overlay = f.newEntity(false, null);
                final Object mouseNode = f.newEntity(true, null);
                final Object nestedParent = f.newEntity(false, mouseNode);
                final Object mouseHandler = f.newMouseHandler();
                final Object emptyEntities = f.newEntities(null);
                final Object handlerEntities = f.newEntities(mouseNode);

                final List<Object> expected = List.of(mouseHandler);
                putFn.apply(sceneRoot, expected);
                assertEquals(expected, getFn.apply(sceneRoot));

                // Plain overlay entity without mouse handlers must skip epoch invalidation.
                invalidateFn.accept(overlay);
                invalidateFn.accept(emptyEntities);
                invalidateFn.accept("unrelated");
                assertEquals(expected, getFn.apply(sceneRoot));

                Map<String, Long> stats = bridge.snapshot();
                assertEquals(0L, stats.get("invalidations"));
                assertEquals(3L, stats.get("skippedInvalidations"));
                assertEquals(2L, stats.get("hits"));

                // Direct handler, nested handler entity, handler Entities collection, and null must invalidate live
                // caches.
                final List<Object> triggers = List.of(mouseHandler, nestedParent, handlerEntities);
                for (final Object trigger : triggers) {
                    putFn.apply(sceneRoot, expected);
                    assertEquals(expected, getFn.apply(sceneRoot));
                    invalidateFn.accept(trigger);
                    assertNull(getFn.apply(sceneRoot));
                }
                putFn.apply(sceneRoot, expected);
                invalidateFn.accept(null);
                assertNull(getFn.apply(sceneRoot));

                stats = bridge.snapshot();
                assertEquals(4L, stats.get("invalidations"));
                assertEquals(0L, stats.get("observerFailures"));
                assertSame(stats.get("invalidations") + 2L, stats.get("epoch"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void lazyInvalidationSkipsRedundantScansWhenStaleAndCoalescesBursts() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);
                final Consumer<Object> invalidateFn =
                        (Consumer<Object>) System.getProperties().get(SceneHandlerCacheBridge.INVALIDATE_PROPERTY);

                final Object sceneRoot = f.newEntity(false, null);
                final Object overlay = f.newEntity(false, null);
                final Object mouseNode = f.newEntity(true, null);
                final Object nestedParent = f.newEntity(false, mouseNode);
                final Object handlerEntities = f.newEntities(mouseNode);
                final List<Object> expected = List.of(f.newMouseHandler());
                final int initialMouseReads = f.scanCount(mouseNode);

                // Mutations while no live cache exists skip eager subtree scans.
                invalidateFn.accept(nestedParent);
                invalidateFn.accept(handlerEntities);
                assertEquals(0, f.scanCount(nestedParent));
                assertEquals(initialMouseReads, f.scanCount(mouseNode));

                // Repeated identical overlay mutations defer and deduplicate until lookup.
                putFn.apply(sceneRoot, expected);
                for (int i = 0; i < 10; i++) {
                    invalidateFn.accept(overlay);
                }
                assertEquals(0, f.scanCount(overlay));
                assertEquals(expected, getFn.apply(sceneRoot));
                assertEquals(1, f.scanCount(overlay));

                // Large entity bursts (>16 distinct targets) coalesce via O(1) dirty invalidation.
                final List<Object> burst = new ArrayList<>();
                for (int i = 0; i < 17; i++) {
                    final Object target = f.newEntity(false, null);
                    burst.add(target);
                    invalidateFn.accept(target);
                }
                assertEquals(0, f.scanCount(burst.get(0)));
                assertEquals(0, f.scanCount(burst.get(16)));
                assertNull(getFn.apply(sceneRoot));
                assertEquals(0, f.scanCount(burst.get(0)));

                // Redundant invalidations after cache is already stale skip entity scans too.
                invalidateFn.accept(nestedParent);
                invalidateFn.accept(handlerEntities);
                assertEquals(0, f.scanCount(nestedParent));
                assertEquals(initialMouseReads, f.scanCount(mouseNode));
                assertEquals(1L, bridge.snapshot().get("invalidations"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void storeFlushesPendingHandlerEntityBeforeCachingSecondSceneRoot() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);
                final Consumer<Object> invalidateFn =
                        (Consumer<Object>) System.getProperties().get(SceneHandlerCacheBridge.INVALIDATE_PROPERTY);

                final Object sceneA = f.newEntity(false, null);
                final Object sceneB = f.newEntity(false, null);
                final Object mouseNode = f.newEntity(true, null);
                final Object nestedParent = f.newEntity(false, mouseNode);
                final List<Object> handlersA = List.of(f.newMouseHandler());
                final List<Object> handlersB = List.of(f.newMouseHandler());

                putFn.apply(sceneA, handlersA);
                assertEquals(handlersA, getFn.apply(sceneA));

                // Queue a handler-bearing entity mutation without reading the cache yet.
                invalidateFn.accept(nestedParent);
                assertEquals(0, f.scanCount(nestedParent));

                // Storing another scene root must flush the pending entity, invalidate the cache,
                // and skip caching sceneB while still returning its handler list.
                assertSame(handlersB, putFn.apply(sceneB, handlersB));
                assertEquals(1, f.scanCount(nestedParent));
                assertNull(getFn.apply(sceneA));
                assertNull(getFn.apply(sceneB));

                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(1L, stats.get("invalidations"));
                assertEquals(0L, stats.get("observerFailures"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void storeFlushesPendingNonHandlerEntityAndPreservesBothSceneRoots() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);
                final Consumer<Object> invalidateFn =
                        (Consumer<Object>) System.getProperties().get(SceneHandlerCacheBridge.INVALIDATE_PROPERTY);

                final Object sceneA = f.newEntity(false, null);
                final Object sceneB = f.newEntity(false, null);
                final Object overlay = f.newEntity(false, null);
                final List<Object> handlersA = List.of(f.newMouseHandler());
                final List<Object> handlersB = List.of(f.newMouseHandler());

                putFn.apply(sceneA, handlersA);
                invalidateFn.accept(overlay);
                assertEquals(0, f.scanCount(overlay));

                // Flushing a non-handler entity leaves epoch unchanged so both scene roots stay cached.
                assertSame(handlersB, putFn.apply(sceneB, handlersB));
                assertEquals(1, f.scanCount(overlay));
                assertEquals(handlersA, getFn.apply(sceneA));
                assertEquals(handlersB, getFn.apply(sceneB));

                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(0L, stats.get("invalidations"));
                assertEquals(1L, stats.get("skippedInvalidations"));
                assertEquals(2L, stats.get("hits"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void storeSkipsCachingWhenHandlerMutationIsQueuedBetweenLookupAndStore() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);
                final Consumer<Object> invalidateFn =
                        (Consumer<Object>) System.getProperties().get(SceneHandlerCacheBridge.INVALIDATE_PROPERTY);

                final Object sceneA = f.newEntity(false, null);
                final Object sceneB = f.newEntity(false, null);
                final Object mouseNode = f.newEntity(true, null);
                final List<Object> handlersA = List.of(f.newMouseHandler());
                final List<Object> staleHandlersB = List.of(f.newMouseHandler());

                putFn.apply(sceneA, handlersA);
                // Miss on sceneB while sceneA keeps hasLiveEntries true.
                assertNull(getFn.apply(sceneB));

                // Handler-bearing entity mutates mid-traversal between lookup(sceneB) and store(sceneB).
                invalidateFn.accept(mouseNode);
                assertSame(staleHandlersB, putFn.apply(sceneB, staleHandlersB));

                // Neither sceneB's mid-traversal list nor sceneA's prior entry may remain live.
                assertNull(getFn.apply(sceneB));
                assertNull(getFn.apply(sceneA));

                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(1L, stats.get("invalidations"));
                assertEquals(3L, stats.get("misses"));
                assertEquals(0L, stats.get("hits"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void closedSceneGraphIsGarbageCollectedWithoutInvalidation() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);

                final WeakReference<?>[] refs = cacheAndReleaseSceneGraph(f, getFn, putFn, bridge);
                final WeakReference<?> rootRef = refs[0];
                final WeakReference<?> handlerRef = refs[1];

                assertTrue(
                        awaitGc(() -> rootRef.get() == null
                                && handlerRef.get() == null
                                && bridge.snapshot().get("size") == 0L),
                        "Closed scene graph with strong handler->entity->parent back-references should be collected");

                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(0L, stats.get("size"));
                assertEquals(0L, stats.get("invalidations"));
                assertEquals(1L, stats.get("hits"));
                assertEquals(0L, stats.get("observerFailures"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void invalidateLiveCacheClearsStaleEntriesImmediately() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);
                final Consumer<Object> invalidateFn =
                        (Consumer<Object>) System.getProperties().get(SceneHandlerCacheBridge.INVALIDATE_PROPERTY);

                final Object childA = f.newEntity(true, null);
                final Object sceneA = f.newEntity(false, childA);
                final Object childB = f.newEntity(true, null);
                final Object sceneB = f.newEntity(false, childB);
                final Object handlerA = f.firstMouseHandler(childA);
                final Object handlerB = f.firstMouseHandler(childB);

                putFn.apply(sceneA, List.of(handlerA));
                putFn.apply(sceneB, List.of(handlerB));
                assertEquals(2L, bridge.snapshot().get("size"));

                invalidateFn.accept(handlerA);

                final Map<String, Long> statsAfterInvalidate = bridge.snapshot();
                assertEquals(0L, statsAfterInvalidate.get("size"));
                assertEquals(1L, statsAfterInvalidate.get("invalidations"));
                assertNull(getFn.apply(sceneA));
                assertNull(getFn.apply(sceneB));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void clearedHandlerReferenceTriggersCleanCacheMissAndEvictsEntry() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);

                final Object sceneRoot = f.newEntity(false, null);
                final WeakReference<Object> detachedHandlerRef = cacheDetachedHandler(f, putFn, sceneRoot);
                assertEquals(1L, bridge.snapshot().get("size"));

                assertTrue(
                        awaitGc(() -> detachedHandlerRef.get() == null),
                        "Detached mouse handler should be collected while scene root remains reachable");

                assertNull(getFn.apply(sceneRoot));

                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(0L, stats.get("size"));
                assertEquals(1L, stats.get("misses"));
                assertEquals(0L, stats.get("hits"));
                assertEquals(0L, stats.get("observerFailures"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void handlesEmptyListsImmutabilityAndNullElements() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);

                final Object emptyScene = f.newEntity(false, null);
                putFn.apply(emptyScene, List.of());
                final List<Object> emptyHit = (List<Object>) getFn.apply(emptyScene);
                assertEquals(List.of(), emptyHit);
                assertThrows(UnsupportedOperationException.class, () -> emptyHit.add("x"));

                final Object child = f.newEntity(true, null);
                final Object liveScene = f.newEntity(false, child);
                final Object handler = f.firstMouseHandler(child);
                putFn.apply(liveScene, List.of(handler));
                final List<Object> liveHit = (List<Object>) getFn.apply(liveScene);
                assertEquals(List.of(handler), liveHit);
                assertThrows(UnsupportedOperationException.class, () -> liveHit.add("x"));

                final Object nullScene = f.newEntity(false, null);
                final List<Object> listWithNull = Arrays.asList(handler, null);
                assertSame(listWithNull, putFn.apply(nullScene, listWithNull));
                assertNull(getFn.apply(nullScene));

                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(2L, stats.get("hits"));
                assertEquals(1L, stats.get("misses"));
                assertEquals(1L, stats.get("observerFailures"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void steadyStateLookupsReuseSameImmutableListInstanceWithoutRebuilding() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);

                final Object sceneRoot = f.newEntity(false, null);
                final Object h1 = f.newMouseHandler();
                final Object h2 = f.newMouseHandler();
                final List<Object> mutableSource = new ArrayList<>(List.of(h1, h2));

                putFn.apply(sceneRoot, mutableSource);
                mutableSource.clear();

                final List<Object> first = (List<Object>) getFn.apply(sceneRoot);
                final List<Object> second = (List<Object>) getFn.apply(sceneRoot);
                final List<Object> third = (List<Object>) getFn.apply(sceneRoot);

                assertEquals(List.of(h1, h2), first);
                assertSame(first, second);
                assertSame(first, third);
                assertThrows(UnsupportedOperationException.class, () -> first.add(f.newMouseHandler()));

                final Object emptyScene = f.newEntity(false, null);
                putFn.apply(emptyScene, new ArrayList<>());
                final List<Object> emptyFirst = (List<Object>) getFn.apply(emptyScene);
                final List<Object> emptySecond = (List<Object>) getFn.apply(emptyScene);
                assertSame(List.of(), emptyFirst);
                assertSame(emptyFirst, emptySecond);

                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(5L, stats.get("lookups"));
                assertEquals(5L, stats.get("hits"));
                assertEquals(0L, stats.get("misses"));
                assertEquals(0L, stats.get("observerFailures"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void switchingBetweenSceneGraphsRewarmsFastHitPath() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);

                final Object sceneA = f.newEntity(false, null);
                final Object sceneB = f.newEntity(false, null);
                final Object hA = f.newMouseHandler();
                final Object hB = f.newMouseHandler();

                putFn.apply(sceneA, new ArrayList<>(List.of(hA)));
                putFn.apply(sceneB, new ArrayList<>(List.of(hB)));

                final List<Object> b1 = (List<Object>) getFn.apply(sceneB);
                final List<Object> b2 = (List<Object>) getFn.apply(sceneB);
                assertEquals(List.of(hB), b1);
                assertSame(b1, b2);

                final List<Object> a1 = (List<Object>) getFn.apply(sceneA);
                final List<Object> a2 = (List<Object>) getFn.apply(sceneA);
                assertEquals(List.of(hA), a1);
                assertSame(a1, a2);

                final List<Object> b3 = (List<Object>) getFn.apply(sceneB);
                final List<Object> b4 = (List<Object>) getFn.apply(sceneB);
                assertSame(b1, b3);
                assertSame(b1, b4);

                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(6L, stats.get("lookups"));
                assertEquals(6L, stats.get("hits"));
                assertEquals(0L, stats.get("misses"));
                assertEquals(0L, stats.get("invalidations"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void deferredEntityFlushFallsBackFromFastHitForOverlayAndHandlerSubtree() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);
                final Consumer<Object> invalidateFn =
                        (Consumer<Object>) System.getProperties().get(SceneHandlerCacheBridge.INVALIDATE_PROPERTY);

                final Object sceneRoot = f.newEntity(false, null);
                final Object overlay = f.newEntity(false, null);
                final Object mouseNode = f.newEntity(true, null);
                final Object nestedParent = f.newEntity(false, mouseNode);
                final Object handler = f.newMouseHandler();

                putFn.apply(sceneRoot, new ArrayList<>(List.of(handler)));
                final List<Object> initial = (List<Object>) getFn.apply(sceneRoot);
                assertEquals(List.of(handler), initial);

                // Non-handler overlay forces fallback from fast-hit, scans once, preserves cached list.
                invalidateFn.accept(overlay);
                assertEquals(0, f.scanCount(overlay));
                final List<Object> afterOverlay = (List<Object>) getFn.apply(sceneRoot);
                assertEquals(1, f.scanCount(overlay));
                assertSame(initial, afterOverlay);
                assertSame(initial, getFn.apply(sceneRoot));

                // Handler-bearing subtree forces fallback from fast-hit and invalidates live cache.
                invalidateFn.accept(nestedParent);
                assertEquals(0, f.scanCount(nestedParent));
                assertNull(getFn.apply(sceneRoot));
                assertEquals(1, f.scanCount(nestedParent));

                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(4L, stats.get("lookups"));
                assertEquals(3L, stats.get("hits"));
                assertEquals(1L, stats.get("misses"));
                assertEquals(1L, stats.get("invalidations"));
                assertEquals(1L, stats.get("skippedInvalidations"));
                assertEquals(0L, stats.get("observerFailures"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void concurrentLookupsAndInvalidationsNeverReturnStaleListAfterInvalidation() throws Exception {
        try (HostFixture f = compileFixture()) {
            try (SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(f.loader)) {
                bridge.install();
                final Function<Object, Object> getFn =
                        (Function<Object, Object>) System.getProperties().get(SceneHandlerCacheBridge.GET_PROPERTY);
                final BiFunction<Object, Object, Object> putFn = (BiFunction<Object, Object, Object>)
                        System.getProperties().get(SceneHandlerCacheBridge.PUT_PROPERTY);
                final Consumer<Object> invalidateFn =
                        (Consumer<Object>) System.getProperties().get(SceneHandlerCacheBridge.INVALIDATE_PROPERTY);

                final Object sceneRoot = f.newEntity(false, null);
                final Object mouseNode = f.newEntity(true, null);
                final Object nestedParent = f.newEntity(false, mouseNode);
                final AtomicReference<Object> retiredHandler = new AtomicReference<>();
                final AtomicBoolean running = new AtomicBoolean(true);
                final AtomicReference<Throwable> readerFailure = new AtomicReference<>();
                final CountDownLatch started = new CountDownLatch(2);

                final ExecutorService pool = Executors.newFixedThreadPool(2);
                try {
                    final List<Future<?>> readers = new ArrayList<>();
                    for (int t = 0; t < 2; t++) {
                        readers.add(pool.submit(() -> {
                            started.countDown();
                            try {
                                while (running.get()) {
                                    final Object forbidden = retiredHandler.get();
                                    final List<Object> result = (List<Object>) getFn.apply(sceneRoot);
                                    if (result != null && forbidden != null && result.contains(forbidden)) {
                                        readerFailure.compareAndSet(
                                                null,
                                                new AssertionError("Observed stale handler list after invalidation"));
                                        running.set(false);
                                        return;
                                    }
                                }
                            } catch (final Throwable failure) {
                                readerFailure.compareAndSet(null, failure);
                                running.set(false);
                            }
                        }));
                    }

                    assertTrue(started.await(5L, TimeUnit.SECONDS));
                    for (int round = 0; round < 150 && running.get(); round++) {
                        final Object currentHandler = f.newMouseHandler();
                        retiredHandler.set(null);
                        putFn.apply(sceneRoot, List.of(currentHandler));
                        assertEquals(List.of(currentHandler), getFn.apply(sceneRoot));
                        Thread.yield();

                        if ((round & 1) == 0) {
                            invalidateFn.accept(currentHandler);
                        } else {
                            invalidateFn.accept(nestedParent);
                            assertNull(getFn.apply(sceneRoot));
                        }
                        retiredHandler.set(currentHandler);
                        assertNull(getFn.apply(sceneRoot));
                        Thread.yield();
                    }

                    running.set(false);
                    for (final Future<?> reader : readers) {
                        reader.get(5L, TimeUnit.SECONDS);
                    }
                } finally {
                    running.set(false);
                    pool.shutdownNow();
                }

                assertNull(readerFailure.get(), () -> "Reader failed: " + readerFailure.get());
                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(0L, stats.get("observerFailures"));
                assertEquals(stats.get("lookups"), stats.get("hits") + stats.get("misses"));
            }
        }
    }

    private static WeakReference<?>[] cacheAndReleaseSceneGraph(
            final HostFixture f,
            final Function<Object, Object> getFn,
            final BiFunction<Object, Object, Object> putFn,
            final SceneHandlerCacheBridge bridge)
            throws Exception {
        final Object child = f.newEntity(true, null);
        final Object sceneRoot = f.newEntity(false, child);
        final Object handler = f.firstMouseHandler(child);
        assertSame(child, f.ownerEntity(handler));
        assertSame(sceneRoot, f.parentEntity(child));

        putFn.apply(sceneRoot, List.of(handler));
        assertEquals(List.of(handler), getFn.apply(sceneRoot));
        assertEquals(1L, bridge.snapshot().get("size"));
        return new WeakReference<?>[] {new WeakReference<>(sceneRoot), new WeakReference<>(handler)};
    }

    private static WeakReference<Object> cacheDetachedHandler(
            final HostFixture f, final BiFunction<Object, Object, Object> putFn, final Object sceneRoot)
            throws Exception {
        final Object detachedHandler = f.newMouseHandler();
        putFn.apply(sceneRoot, List.of(detachedHandler));
        return new WeakReference<>(detachedHandler);
    }

    private static boolean awaitGc(final BooleanSupplier condition) throws InterruptedException {
        for (int attempt = 0; attempt < 100; attempt++) {
            if (condition.getAsBoolean()) {
                return true;
            }
            System.gc();
            Thread.sleep(20L);
        }
        return condition.getAsBoolean();
    }

    private static void restore(final String key, final Object previous) {
        if (previous == null) {
            System.getProperties().remove(key);
        } else {
            System.getProperties().put(key, previous);
        }
    }

    private HostFixture compileFixture() throws Exception {
        final Path src = root.resolve("src");
        final Path classes = root.resolve("classes");
        Files.createDirectories(src);
        Files.createDirectories(classes);
        final Map<String, String> sources = Map.of(
                "IGComponent.java",
                """
                package com.live2d.graphics3d.component;
                public interface IGComponent {}
                """,
                "GMouseHandlerComponent.java",
                """
                package com.live2d.cubism.view.context.guiEntity;
                import com.live2d.graphics3d.component.IGComponent;
                import com.live2d.graphics3d.entity.GEntity;
                public final class GMouseHandlerComponent implements IGComponent {
                    private GEntity entity;
                    public GEntity getEntity() { return entity; }
                    public void setEntity(final GEntity entity) { this.entity = entity; }
                }
                """,
                "Components.java",
                """
                package com.live2d.graphics3d.entity;
                import com.live2d.graphics3d.component.IGComponent;
                import java.util.ArrayList;
                import java.util.List;
                public final class Components {
                    public final List<IGComponent> items = new ArrayList<>();
                    public List<IGComponent> a() { return items; }
                }
                """,
                "Entities.java",
                """
                package com.live2d.graphics3d.entity;
                import java.util.ArrayList;
                import java.util.List;
                public final class Entities {
                    public final List<GEntity> items = new ArrayList<>();
                    public List<GEntity> getList() { return items; }
                }
                """,
                "GEntity.java",
                """
                package com.live2d.graphics3d.entity;
                public class GEntity {
                    public final Components components = new Components();
                    public final Entities children = new Entities();
                    private GEntity parentEntity;
                    public int componentReads;
                    public GEntity getParentEntity() { return parentEntity; }
                    public void setParentEntity(final GEntity parentEntity) { this.parentEntity = parentEntity; }
                    public Components getComponents() {
                        componentReads++;
                        return components;
                    }
                    public Entities getChildren() { return children; }
                }
                """);
        final List<String> args = new ArrayList<>(List.of("--release", "17", "-d", classes.toString()));
        for (final var entry : sources.entrySet()) {
            final Path file = src.resolve(entry.getKey());
            Files.writeString(file, entry.getValue());
            args.add(file.toString());
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)));
        final URLClassLoader loader =
                new URLClassLoader(new URL[] {classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
        return new HostFixture(loader);
    }

    private static final class HostFixture implements AutoCloseable {
        final URLClassLoader loader;
        final Class<?> entityType;
        final Class<?> entitiesType;
        final Class<?> handlerType;

        HostFixture(final URLClassLoader loader) throws Exception {
            this.loader = loader;
            this.entityType = Class.forName("com.live2d.graphics3d.entity.GEntity", false, loader);
            this.entitiesType = Class.forName("com.live2d.graphics3d.entity.Entities", false, loader);
            this.handlerType =
                    Class.forName("com.live2d.cubism.view.context.guiEntity.GMouseHandlerComponent", false, loader);
        }

        Object newMouseHandler() throws Exception {
            return handlerType.getConstructor().newInstance();
        }

        @SuppressWarnings("unchecked")
        Object newEntity(final boolean withMouseHandler, final Object child) throws Exception {
            final Object entity = entityType.getConstructor().newInstance();
            if (withMouseHandler) {
                final Object handler = newMouseHandler();
                handlerType.getMethod("setEntity", entityType).invoke(handler, entity);
                final Object components = entityType.getField("components").get(entity);
                ((List<Object>) components.getClass().getMethod("a").invoke(components)).add(handler);
            }
            if (child != null) {
                entityType.getMethod("setParentEntity", entityType).invoke(child, entity);
                final Object children = entityType.getMethod("getChildren").invoke(entity);
                ((List<Object>) children.getClass().getMethod("getList").invoke(children)).add(child);
            }
            return entity;
        }

        @SuppressWarnings("unchecked")
        Object firstMouseHandler(final Object entity) throws Exception {
            final Object components = entityType.getField("components").get(entity);
            return ((List<Object>) components.getClass().getMethod("a").invoke(components)).get(0);
        }

        Object ownerEntity(final Object handler) throws Exception {
            return handlerType.getMethod("getEntity").invoke(handler);
        }

        Object parentEntity(final Object entity) throws Exception {
            return entityType.getMethod("getParentEntity").invoke(entity);
        }

        @SuppressWarnings("unchecked")
        Object newEntities(final Object child) throws Exception {
            final Object entities = entitiesType.getConstructor().newInstance();
            if (child != null) {
                ((List<Object>) entitiesType.getMethod("getList").invoke(entities)).add(child);
            }
            return entities;
        }

        int scanCount(final Object entity) throws Exception {
            return entityType.getField("componentReads").getInt(entity);
        }

        @Override
        public void close() throws Exception {
            loader.close();
        }
    }
}
