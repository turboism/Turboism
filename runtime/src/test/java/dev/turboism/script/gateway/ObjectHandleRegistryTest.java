package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.DisposableScope;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class ObjectHandleRegistryTest {

    @Test
    void isolatesHandlesAcrossOwnersPiggybacksReleasesAndCleansUpOnScopeClose() throws Exception {
        final ObjectHandleRegistry registry = new ObjectHandleRegistry();
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();

        final ObjectHandleRegistry.OwnerBucket bucketA = registry.openBucket("owner-a", scopeA);
        registry.openBucket("owner-b", scopeB);

        final Object targetA1 = new Object();
        final Object targetA2 = new Object();
        final Object targetB1 = new Object();

        final long hA1 = registry.register("owner-a", targetA1, "dev.turboism.sdk.SampleA");
        final long hA2 = registry.register("owner-a", targetA2, "dev.turboism.sdk.SampleA");
        final long hB1 = registry.register("owner-b", targetB1, "dev.turboism.sdk.SampleB");

        assertEquals(3, registry.liveHandleCount());
        assertEquals(2, bucketA.size());
        assertSame(targetA1, registry.resolve("owner-a", hA1));
        assertSame(targetB1, registry.resolve("owner-b", hB1));
        assertEquals("owner-a", registry.ownerOf(hA1));
        assertNull(registry.ownerOf(-1L));

        // Cross-owner handle access or cross-owner release must be rejected / ignored
        assertThrows(IllegalArgumentException.class, () -> registry.resolve("owner-b", hA1));
        registry.releaseMany("owner-b", List.of(hA1));
        assertSame(targetA1, registry.resolve("owner-a", hA1));

        // Piggybacked weakref.finalize release from owner-a reclaims hA1 immediately
        registry.releaseMany("owner-a", List.of(hA1));
        assertEquals(1, bucketA.size());
        assertThrows(IllegalArgumentException.class, () -> registry.resolve("owner-a", hA1));

        // Closing DisposableScope A deterministically releases all remaining owner-a handles
        scopeA.close();
        assertEquals(1, registry.liveHandleCount());
        assertThrows(IllegalArgumentException.class, () -> registry.resolve("owner-a", hA2));
        assertSame(targetB1, registry.resolve("owner-b", hB1));

        scopeB.close();
        assertEquals(0, registry.liveHandleCount());
    }

    @Test
    void storesAndDeterministicallyReleasesCapabilityScopes() throws Exception {
        final ObjectHandleRegistry registry = new ObjectHandleRegistry();
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();

        registry.openBucket("owner-a", scopeA);
        registry.openBucket("owner-b", scopeB);

        final HandleCapabilityScope capScope =
                HandleCapabilityScope.full(java.util.Set.of("turboism.ui.panel.contribute"), java.util.Set.of());
        final long h1 = registry.register("owner-a", new Object(), "dev.turboism.sdk.ui.HostViewPanelHandle", capScope);
        final long h2 = registry.register("owner-a", new Object(), "dev.turboism.sdk.ui.HostViewPanelHandle", capScope);
        final long hUnscoped = registry.register("owner-a", new Object(), "dev.turboism.sdk.Sample");

        assertEquals(capScope, registry.capabilityScopeOf("owner-a", h1));
        assertNull(registry.capabilityScopeOf("owner-a", hUnscoped));
        assertThrows(IllegalArgumentException.class, () -> registry.capabilityScopeOf("owner-b", h1));

        registry.releaseMany("owner-a", List.of(h1));
        assertThrows(IllegalArgumentException.class, () -> registry.capabilityScopeOf("owner-a", h1));
        assertEquals(capScope, registry.capabilityScopeOf("owner-a", h2));

        scopeA.close();
        assertThrows(IllegalArgumentException.class, () -> registry.capabilityScopeOf("owner-a", h2));
        scopeB.close();
        assertEquals(0, registry.liveHandleCount());
    }

    @Test
    void enforcesMaxHandlesPerOwnerAtomicallyUnderConcurrency() throws Exception {
        final ObjectHandleRegistry registry = new ObjectHandleRegistry();
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry.OwnerBucket bucket = registry.openBucket("owner-cap", scope);
        final int prefill = ObjectHandleRegistry.MAX_HANDLES_PER_OWNER - 64;
        for (int i = 0; i < prefill; i++) {
            registry.register("owner-cap", Integer.valueOf(i), "dev.turboism.sdk.Item");
        }

        final int threads = 8;
        final int perThreadAttempts = 32;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicInteger succeeded = new AtomicInteger();
        final AtomicInteger rejected = new AtomicInteger();
        try {
            final List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    for (int i = 0; i < perThreadAttempts; i++) {
                        try {
                            registry.register("owner-cap", new Object(), "dev.turboism.sdk.Item");
                            succeeded.incrementAndGet();
                        } catch (IllegalStateException limitReached) {
                            rejected.incrementAndGet();
                        }
                    }
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
            assertEquals(64, succeeded.get());
            assertEquals(threads * perThreadAttempts - 64, rejected.get());
            assertEquals(ObjectHandleRegistry.MAX_HANDLES_PER_OWNER, bucket.size());
            assertTrue(registry.liveHandleCount() <= ObjectHandleRegistry.MAX_HANDLES_PER_OWNER);
        } finally {
            pool.shutdownNow();
            scope.close();
        }
    }

    @Test
    void runsOnReleaseCallbackDeterministicallyAndAtMostOnce() throws Exception {
        final ObjectHandleRegistry registry = new ObjectHandleRegistry();
        final DisposableScope scope = new DisposableScope();
        registry.openBucket("owner-stream", scope);

        final AtomicInteger singleClosed = new AtomicInteger();
        final AtomicInteger batchClosed = new AtomicInteger();
        final AtomicInteger scopeClosed = new AtomicInteger();

        final long hSingle = registry.register(
                "owner-stream", new Object(), "java.io.InputStream", null, singleClosed::incrementAndGet);
        final long hBatch = registry.register(
                "owner-stream", new Object(), "java.io.InputStream", null, batchClosed::incrementAndGet);
        final long hScope = registry.register(
                "owner-stream", new Object(), "java.io.InputStream", null, scopeClosed::incrementAndGet);

        // Cross-owner release must not invoke callback
        assertEquals(false, registry.release("other-owner", hSingle));
        assertEquals(0, singleClosed.get());

        // Single release runs callback once; repeated release is a no-op
        assertTrue(registry.release("owner-stream", hSingle));
        assertEquals(false, registry.release("owner-stream", hSingle));
        assertEquals(1, singleClosed.get());

        // releaseMany runs callback once
        registry.releaseMany("owner-stream", List.of(hBatch, hBatch));
        assertEquals(1, batchClosed.get());

        // DisposableScope close deterministically releases remaining handles and runs callback once
        scope.close();
        assertEquals(1, scopeClosed.get());
        assertEquals(0, registry.liveHandleCount());
    }

    @Test
    void resolveWithScopeReturnsTargetAndScopeInSingleLookupAndMatchesResolveErrors() throws Exception {
        final AtomicInteger lookups = new AtomicInteger();
        final ObjectHandleRegistry registry = new ObjectHandleRegistry(lookups::incrementAndGet);
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();

        registry.openBucket("owner-a", scopeA);
        registry.openBucket("owner-b", scopeB);

        final HandleCapabilityScope capScope =
                HandleCapabilityScope.full(java.util.Set.of("turboism.ui.panel.contribute"), java.util.Set.of());
        final Object scopedTarget = new Object();
        final Object unscopedTarget = new Object();
        final long scopedHandle =
                registry.register("owner-a", scopedTarget, "dev.turboism.sdk.ui.HostViewPanelHandle", capScope);
        final long unscopedHandle = registry.register("owner-a", unscopedTarget, "dev.turboism.sdk.Sample");

        lookups.set(0);
        final ObjectHandleRegistry.ResolvedHandle resolvedScoped = registry.resolveWithScope("owner-a", scopedHandle);
        assertEquals(1, lookups.get(), "resolveWithScope must perform exactly one entries.get lookup");
        assertSame(scopedTarget, resolvedScoped.target());
        assertSame(capScope, resolvedScoped.capabilityScope());

        lookups.set(0);
        final ObjectHandleRegistry.ResolvedHandle resolvedUnscoped =
                registry.resolveWithScope("owner-a", unscopedHandle);
        assertEquals(1, lookups.get(), "resolveWithScope must perform exactly one entries.get lookup");
        assertSame(unscopedTarget, resolvedUnscoped.target());
        assertNull(resolvedUnscoped.capabilityScope());

        // Cross-owner rejection must throw the same exception type and message as resolve()
        final IllegalArgumentException resolveCrossOwner =
                assertThrows(IllegalArgumentException.class, () -> registry.resolve("owner-b", scopedHandle));
        final IllegalArgumentException fusedCrossOwner =
                assertThrows(IllegalArgumentException.class, () -> registry.resolveWithScope("owner-b", scopedHandle));
        assertEquals(resolveCrossOwner.getMessage(), fusedCrossOwner.getMessage());

        // Null ownerId must throw NullPointerException
        assertThrows(NullPointerException.class, () -> registry.resolveWithScope(null, scopedHandle));

        // Released handle rejection must throw the same exception type and message as resolve()
        registry.release("owner-a", scopedHandle);
        final IllegalArgumentException resolveReleased =
                assertThrows(IllegalArgumentException.class, () -> registry.resolve("owner-a", scopedHandle));
        final IllegalArgumentException fusedReleased =
                assertThrows(IllegalArgumentException.class, () -> registry.resolveWithScope("owner-a", scopedHandle));
        assertEquals(resolveReleased.getMessage(), fusedReleased.getMessage());

        scopeA.close();
        scopeB.close();
        assertEquals(0, registry.liveHandleCount());
    }
}
