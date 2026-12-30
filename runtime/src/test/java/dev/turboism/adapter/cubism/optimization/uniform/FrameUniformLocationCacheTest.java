package dev.turboism.adapter.cubism.optimization.uniform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class FrameUniformLocationCacheTest {
    private final Object context = new Object();
    private final FrameUniformLocationCache cache = new FrameUniformLocationCache(4);

    @Test
    void requiresSameContextNativeErrorConfirmation() {
        long scope = cache.begin(context, true);
        cache.record(context, 7, "color", 12);
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 7, "color"));
        cache.checkedError(context, 0);
        assertEquals(12, cache.lookup(context, 7, "color"));
        cache.end(scope);
        assertEquals(0, cache.retained());
    }

    @Test
    void errorFromDifferentContextCannotConfirmPendingResult() {
        cache.begin(context, true);
        cache.record(context, 7, "color", 12);
        cache.checkedError(new Object(), 0);
        cache.checkedError(context, 0);
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 7, "color"));
    }

    @Test
    void negativeLocationIsReusableOnlyAfterConfirmation() {
        cache.begin(context, true);
        cache.record(context, 7, "absent", -1);
        cache.checkedError(context, 0);
        assertEquals(-1, cache.lookup(context, 7, "absent"));
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 8, "absent"));
    }

    @Test
    void unsupportedScopeAndInvalidInputsCannotBeCached() {
        long scope = cache.begin(context, false);
        cache.record(context, 7, "color", 12);
        cache.checkedError(context, 0);
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 7, "color"));
        cache.end(scope);
        cache.begin(context, true);
        cache.record(context, 0, "color", 12);
        cache.record(context, 7, null, 12);
        cache.record(context, 7, "color", -2);
        cache.record(context, 7, "x".repeat(513), 12);
        cache.checkedError(context, 0);
        assertEquals(0, cache.retained());
    }

    @Test
    void errorAndMutationRetireTheFrame() {
        long scope = confirmed();
        cache.checkedError(context, 1282);
        cache.record(context, 7, "color", 99);
        cache.checkedError(context, 0);
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 7, "color"));
        cache.end(scope);
        confirmed();
        cache.invalidate();
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 7, "color"));
    }

    @Test
    void nestedBeginCannotReactivateOrCloseOuterScope() {
        long outer = confirmed();
        assertEquals(0, cache.begin(context, true));
        assertEquals(0, cache.begin(context, true));
        cache.end(0);
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 7, "color"));
        cache.end(outer);
        long next = confirmed();
        assertNotEquals(outer, next);
        cache.end(outer);
        assertEquals(12, cache.lookup(context, 7, "color"));
        cache.end(next);
    }

    @Test
    void staleValuesCannotCrossFrames() {
        long first = confirmed();
        cache.end(first);
        cache.begin(context, true);
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 7, "color"));
    }

    @Test
    void otherThreadCannotConfirmOrUseResults() throws Exception {
        long scope = cache.begin(context, true);
        cache.record(context, 7, "color", 12);
        AtomicInteger result = new AtomicInteger(123);
        Thread other = new Thread(() -> {
            cache.checkedError(context, 0);
            result.set(cache.lookup(context, 7, "color"));
            cache.end(scope);
        });
        other.start();
        other.join();
        assertEquals(FrameUniformLocationCache.MISS, result.get());
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 7, "color"));
        cache.checkedError(context, 0);
        assertEquals(12, cache.lookup(context, 7, "color"));
        cache.end(scope);
    }

    @Test
    void boundAndCloseDoNotPreventNativeFallback() {
        assertThrows(IllegalArgumentException.class, () -> new FrameUniformLocationCache(0));
        cache.begin(context, true);
        for (int i = 0; i < 12; i++) {
            cache.record(context, 7, "u" + i, i);
            cache.checkedError(context, 0);
        }
        assertEquals(4, cache.retained());
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 7, "u11"));
        cache.close();
        assertEquals(0, cache.retained());
        assertEquals(0, cache.begin(context, true));
    }

    @Test
    void deferredResultsCannotCrossRenderThreadsOrUncheckedFrames() throws Exception {
        long scope = cache.begin(context, true, true);
        cache.record(context, 7, "color", 12);
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 7, "color"));
        cache.end(scope, true);
        AtomicInteger result = new AtomicInteger(123);
        Thread next = new Thread(() -> {
            long other = cache.begin(context, true, true);
            result.set(cache.lookup(context, 7, "color"));
            cache.end(other, true);
        });
        next.start();
        next.join();
        assertEquals(FrameUniformLocationCache.MISS, result.get());
        scope = cache.begin(context, true, true);
        cache.record(context, 7, "color", 14);
        cache.end(scope, false);
        scope = cache.begin(context, true, true);
        assertEquals(FrameUniformLocationCache.MISS, cache.lookup(context, 7, "color"));
        cache.end(scope);
    }

    @Test
    void concurrentInvalidateAndCloseDuringLockFreeLookupAndRecordAreSafe() throws Exception {
        // Part 1: owning thread exercises lock-free lookup/record (including table growth) while another thread
        // concurrently invokes invalidate().
        try (var stressCache = new FrameUniformLocationCache(256)) {
            var stop = new java.util.concurrent.atomic.AtomicBoolean(false);
            var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
            Thread invalidator = new Thread(() -> {
                try {
                    while (!stop.get()) {
                        stressCache.invalidate();
                        Thread.yield();
                    }
                } catch (Throwable t) {
                    failure.compareAndSet(null, t);
                }
            });
            invalidator.start();
            try {
                final Thread owner = Thread.currentThread();
                for (int frame = 0; frame < 150; frame++) {
                    long scope = stressCache.begin(context, true);
                    for (int k = 0; k < 40; k++) {
                        String name = "u_" + k;
                        int expected = 100 + k;
                        stressCache.record(owner, context, 7, name, expected);
                        if ((k & 7) == 0) {
                            stressCache.checkedError(context, 0);
                        }
                        int found = stressCache.lookup(owner, context, 7, name);
                        if (found != FrameUniformLocationCache.MISS && found != expected) {
                            throw new AssertionError("corrupt lookup value: " + found + " expected=" + expected);
                        }
                    }
                    stressCache.end(scope);
                }
            } finally {
                stop.set(true);
                invalidator.join(5_000L);
            }
            assertEquals(null, failure.get());
            assertEquals(0, stressCache.retained());
        }

        // Part 2: concurrent close() during active lock-free lookup/record never throws or returns stale hits.
        for (int round = 0; round < 32; round++) {
            var stressCache = new FrameUniformLocationCache(128);
            var gate = new java.util.concurrent.CountDownLatch(1);
            var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
            Thread closer = new Thread(() -> {
                try {
                    gate.await();
                    Thread.yield();
                    stressCache.close();
                } catch (Throwable t) {
                    failure.compareAndSet(null, t);
                }
            });
            closer.start();
            gate.countDown();
            final Thread owner = Thread.currentThread();
            for (int frame = 0; frame < 64; frame++) {
                long scope = stressCache.begin(context, true);
                for (int k = 0; k < 24; k++) {
                    String name = "c_" + k;
                    int expected = 300 + k;
                    stressCache.record(owner, context, 9, name, expected);
                    int found = stressCache.lookup(owner, context, 9, name);
                    if (found != FrameUniformLocationCache.MISS && found != expected) {
                        throw new AssertionError("corrupt lookup during close: " + found);
                    }
                }
                stressCache.checkedError(context, 0);
                stressCache.end(scope);
            }
            closer.join(5_000L);
            assertEquals(null, failure.get());
            assertEquals(0, stressCache.retained());
            assertEquals(FrameUniformLocationCache.MISS, stressCache.lookup(owner, context, 9, "c_0"));
        }
    }

    private long confirmed() {
        long scope = cache.begin(context, true);
        cache.record(context, 7, "color", 12);
        cache.checkedError(context, 0);
        return scope;
    }
}
