package dev.turboism.core.reflect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class ReflectCachesTest {

    @Test
    void perClassLoaderCacheSupportsBootstrapNullLoaderAndInvalidation() throws Exception {
        final AtomicInteger computes = new AtomicInteger();
        final ReflectCaches.PerClassLoaderCache<String> cache = ReflectCaches.perClassLoader(
                loader -> (loader == null ? "bootstrap" : "custom") + "#" + computes.incrementAndGet());

        assertNull(cache.getOrNull(null));
        final String first = cache.get(null);
        assertEquals("bootstrap#1", first);
        assertSame(first, cache.get(null));
        assertSame(first, cache.getOrNull(null));
        assertSame(first, cache.getOrCompute(null, ignored -> "should-not-run"));
        assertEquals(1, computes.get());

        try (URLClassLoader custom = new URLClassLoader(new URL[0], null)) {
            final String customVal = cache.get(custom);
            assertEquals("custom#2", customVal);
            assertSame(first, cache.getOrNull(null));
            assertSame(customVal, cache.getOrNull(custom));

            cache.invalidate(null);
            assertNull(cache.getOrNull(null));
            assertSame(customVal, cache.getOrNull(custom));

            final String recomputed = cache.get(null);
            assertEquals("bootstrap#3", recomputed);
        }
    }

    @Test
    void perClassLoaderCacheWithoutResolverHandlesGetOrComputeAndExceptions() throws Exception {
        final ReflectCaches.PerClassLoaderCache<String> cache = ReflectCaches.perClassLoader();
        final ClassLoader loader = ReflectCachesTest.class.getClassLoader();

        assertNull(cache.get(loader));
        assertNull(cache.getOrNull(loader));
        assertNull(cache.getOrCompute(loader, ignored -> null));
        assertThrows(
                IOException.class,
                () -> cache.getOrCompute(loader, ignored -> {
                    throw new IOException("boom");
                }));

        final String inserted = cache.getOrCompute(loader, ignored -> "computed");
        assertEquals("computed", inserted);
        assertSame(inserted, cache.get(loader));
        assertSame(inserted, cache.putIfAbsent(loader, "ignored-duplicate"));
    }

    @Test
    void perClassLoaderCacheReadHitsDoNotHoldMonitorLocksUnderConcurrency() throws Exception {
        final ReflectCaches.PerClassLoaderCache<String> cache = ReflectCaches.perClassLoader();
        final List<URLClassLoader> loaders = new ArrayList<>();
        try {
            for (int i = 0; i < 4; i++) {
                final URLClassLoader loader = new URLClassLoader(new URL[0], null);
                loaders.add(loader);
                cache.putIfAbsent(loader, "val-" + i);
            }
            cache.putIfAbsent(null, "val-bootstrap");

            // Read hit path must never acquire monitor lock on the cache itself.
            assertFalse(Thread.holdsLock(cache));
            assertEquals("val-bootstrap", cache.getOrNull(null));

            final int threads = 8;
            final ExecutorService pool = Executors.newFixedThreadPool(threads);
            final CountDownLatch start = new CountDownLatch(1);
            final List<Future<Void>> futures = new ArrayList<>();
            try {
                for (int t = 0; t < threads; t++) {
                    final int threadId = t;
                    futures.add(pool.submit((Callable<Void>) () -> {
                        start.await(5, TimeUnit.SECONDS);
                        for (int i = 0; i < 500; i++) {
                            final URLClassLoader loader = loaders.get((threadId + i) % loaders.size());
                            final String expected = "val-" + ((threadId + i) % loaders.size());
                            assertEquals(expected, cache.getOrCompute(loader, ignored -> expected));
                            assertEquals("val-bootstrap", cache.getOrNull(null));
                            if (threadId == 0 && (i % 50) == 0) {
                                final URLClassLoader ephemeral = new URLClassLoader(new URL[0], null);
                                cache.putIfAbsent(ephemeral, "ephemeral-" + i);
                                assertEquals("ephemeral-" + i, cache.getOrNull(ephemeral));
                                cache.invalidate(ephemeral);
                                ephemeral.close();
                            }
                        }
                        return null;
                    }));
                }
                start.countDown();
                for (final Future<Void> future : futures) {
                    future.get(15, TimeUnit.SECONDS);
                }
            } finally {
                pool.shutdownNow();
                pool.awaitTermination(5, TimeUnit.SECONDS);
            }
        } finally {
            for (final URLClassLoader loader : loaders) {
                loader.close();
            }
        }
    }

    @Test
    void perClassLoaderCacheAllowsClassLoaderGarbageCollection() throws Exception {
        final ReflectCaches.PerClassLoaderCache<Object> cache = ReflectCaches.perClassLoader();
        WeakReference<ClassLoader> loaderRef;
        {
            URLClassLoader transientLoader = new URLClassLoader(new URL[0], null);
            loaderRef = new WeakReference<>(transientLoader);
            final Object cached = new Object();
            assertSame(cached, cache.putIfAbsent(transientLoader, cached));
            assertNotNull(cache.getOrNull(transientLoader));
            transientLoader.close();
            transientLoader = null;
        }

        boolean collected = false;
        for (int attempt = 0; attempt < 30; attempt++) {
            System.gc();
            if (loaderRef.get() == null) {
                collected = true;
                break;
            }
            Thread.sleep(20);
        }
        assertTrue(collected, "PerClassLoaderCache must not strongly retain ClassLoader keys");

        // Subsequent write compacts stale collected entries cleanly.
        try (URLClassLoader survivor = new URLClassLoader(new URL[0], null)) {
            final Object survivorVal = new Object();
            assertSame(survivorVal, cache.putIfAbsent(survivor, survivorVal));
            assertSame(survivorVal, cache.getOrNull(survivor));
        }
    }
}
