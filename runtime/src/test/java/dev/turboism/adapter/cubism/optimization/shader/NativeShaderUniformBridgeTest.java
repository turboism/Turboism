package dev.turboism.adapter.cubism.optimization.shader;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

final class NativeShaderUniformBridgeTest {
    private static final int ALLOCATION_WARMUP_ITERATIONS = 20_000;
    private static final int ALLOCATION_MEASURE_ITERATIONS = 1000;
    private static final int ALLOCATION_SAMPLE_PASSES = 10;

    public static final class Context {
        static volatile Context current;
        static final AtomicInteger CURRENT_CALLS = new AtomicInteger();
        volatile long handle = 1;
        volatile boolean created = true;
        final AtomicInteger handleCalls = new AtomicInteger();
        final AtomicInteger createdCalls = new AtomicInteger();

        public long getHandle() {
            handleCalls.incrementAndGet();
            return handle;
        }

        public boolean isCreated() {
            createdCalls.incrementAndGet();
            return created;
        }

        public static Context getCurrent() {
            CURRENT_CALLS.incrementAndGet();
            return current;
        }
    }

    public static final class Gl {
        volatile Context context = new Context();
        int calls;
        volatile int epoch;
        RuntimeException failure;
        final AtomicInteger getContextCalls = new AtomicInteger();

        public Context getContext() {
            getContextCalls.incrementAndGet();
            return context;
        }

        public int glGetUniformLocation(int program, String name) {
            calls++;
            if (failure != null) throw failure;
            return name == null || name.equals("missing") ? -1 : program * 100 + epoch + name.length();
        }
    }

    public static final class Shader {
        volatile int program = 3;
        HashMap<String, Object> uniforms = new HashMap<>(Map.of("active", 1));
        final AtomicInteger programIdCalls = new AtomicInteger();
        final AtomicInteger uniformMapCalls = new AtomicInteger();

        public int getGlProgramID() {
            programIdCalls.incrementAndGet();
            return program;
        }

        public HashMap<String, Object> getUniformMap() {
            uniformMapCalls.incrementAndGet();
            return uniforms;
        }
    }

    @BeforeEach
    void enabled() {
        NativeShaderUniformBridge.endFrame();
        NativeShaderUniformBridge.enabled(true);
        Context.current = null;
    }

    @AfterEach
    void cleanupFrame() {
        NativeShaderUniformBridge.endFrame();
    }

    @Test
    void eligibleNamesAreQueriedOnceThenServedFromCache() {
        Gl gl = new Gl();
        Shader shader = new Shader();
        Context.current = gl.context;
        for (String name : List.of("active", "missing", "array[0]", "array[3]", "array")) {
            int expected = gl.glGetUniformLocation(3, name);
            int before = gl.calls;
            for (int i = 0; i < 20; i++) assertEquals(expected, NativeShaderUniformBridge.lookup(gl, 3, name, shader));
            assertEquals(before + 1, gl.calls);
        }
        assertTrue(NativeShaderUniformBridge.hits() > 0);
    }

    @Test
    void lifecycleInvalidationDropsRecordedLocations() {
        Gl gl = new Gl();
        Shader shader = new Shader();
        Context.current = gl.context;
        assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        gl.epoch = 1000;
        NativeShaderUniformBridge.invalidate(shader);
        assertEquals(1306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
    }

    @Test
    void invalidateAllDropsRecordedLocations() {
        Gl gl = new Gl();
        Shader shader1 = new Shader();
        Shader shader2 = new Shader();
        Context.current = gl.context;
        assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader1));
        assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader2));
        gl.epoch = 1000;
        NativeShaderUniformBridge.invalidateAll();
        assertEquals(1306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader1));
        assertEquals(1306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader2));
    }

    @Test
    void contextIdentityOrHandleChangeForcesFreshQuery() {
        Gl gl = new Gl();
        Shader shader = new Shader();
        Context.current = gl.context;
        NativeShaderUniformBridge.lookup(gl, 3, "active", shader);
        gl.epoch = 2000;
        gl.context.handle = 2;
        assertEquals(2306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        gl.context = new Context();
        Context.current = gl.context;
        gl.epoch = 3000;
        assertEquals(3306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
    }

    @Test
    void programMismatchQueriesThroughOfficialPath() {
        Gl gl = new Gl();
        Shader shader = new Shader();
        Context.current = gl.context;
        shader.program = 4;
        assertEquals(406, NativeShaderUniformBridge.lookup(gl, 4, "active", shader));
    }

    @Test
    void ineligibleCallsAlwaysReachTheOfficialQuery() {
        Gl gl = new Gl();
        Shader shader = new Shader();
        Context.current = gl.context;
        shader.program = 4;
        shader.uniforms.clear();
        int before = gl.calls;
        for (int i = 0; i < 2; i++) NativeShaderUniformBridge.lookup(gl, 4, "active", shader);
        assertEquals(before + 2, gl.calls);
        shader.uniforms.put("active", 1);
        Context.current = null;
        before = gl.calls;
        for (int i = 0; i < 2; i++) NativeShaderUniformBridge.lookup(gl, 4, "active", shader);
        assertEquals(before + 2, gl.calls);
        Context.current = gl.context;
        gl.context.created = false;
        before = gl.calls;
        for (int i = 0; i < 2; i++) NativeShaderUniformBridge.lookup(gl, 4, "active", shader);
        assertEquals(before + 2, gl.calls);
        gl.context.created = true;
        NativeShaderUniformBridge.enabled(false);
        before = gl.calls;
        for (int i = 0; i < 2; i++) NativeShaderUniformBridge.lookup(gl, 4, "active", shader);
        assertEquals(before + 2, gl.calls);
        NativeShaderUniformBridge.enabled(true);
        before = gl.calls;
        for (int i = 0; i < 2; i++) NativeShaderUniformBridge.lookup(gl, 0, null, shader);
        assertEquals(before + 2, gl.calls);
    }

    @Test
    void originalExceptionIsPreservedExactly() {
        Gl gl = new Gl();
        Shader shader = new Shader();
        Context.current = gl.context;
        shader.program = 4;
        var failure = new IllegalStateException("original failure");
        gl.failure = failure;
        int before = gl.calls;
        var thrown = assertThrows(
                IllegalStateException.class, () -> NativeShaderUniformBridge.lookup(gl, 4, "active", shader));
        assertSame(failure, thrown);
        assertEquals(before + 1, gl.calls);
        gl.failure = null;
    }

    public interface PublicGlApi {
        Context getContext();

        int glGetUniformLocation(int program, String name);
    }

    private static final class PackagePrivateGlImpl implements PublicGlApi {
        final Context context = new Context();
        int calls;

        @Override
        public Context getContext() {
            return context;
        }

        @Override
        public int glGetUniformLocation(final int program, final String name) {
            calls++;
            return program * 100 + name.length();
        }
    }

    @Test
    void supportsPackagePrivateConcreteImplementationsBehindPublicInterfaces() {
        final PackagePrivateGlImpl gl = new PackagePrivateGlImpl();
        final Shader shader = new Shader();
        Context.current = gl.context;
        assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        assertEquals(1, gl.calls);
    }

    @Test
    void borrowAndReleaseMapEntriesReusesPooledBufferAndClearsReferences() {
        final HashMap<String, Object> empty = new HashMap<>();
        final Map.Entry<?, ?>[] emptyBorrow = NativeShaderUniformBridge.borrowMapEntries(empty);
        assertEquals(0, emptyBorrow.length);
        NativeShaderUniformBridge.releaseMapEntries(emptyBorrow);

        final HashMap<String, Object> uniforms = new HashMap<>();
        uniforms.put("uAlpha", 1.0f);
        uniforms.put("uBeta", 2.0f);
        final Map.Entry<?, ?>[] first = NativeShaderUniformBridge.borrowMapEntries(uniforms);
        assertSame("uAlpha", first[0].getKey());
        assertEquals(2, countEntries(first));
        NativeShaderUniformBridge.releaseMapEntries(first);
        assertNull(first[0]);

        final Map.Entry<?, ?>[] reused = NativeShaderUniformBridge.borrowMapEntries(uniforms);
        assertSame(first, reused, "released buffer should be reused without array reallocation");

        // Re-entrant borrow before release must use a distinct buffer without clobbering outer entries.
        final HashMap<String, Object> textures = new HashMap<>();
        textures.put("tex0", "value0");
        final Map.Entry<?, ?>[] nested = NativeShaderUniformBridge.borrowMapEntries(textures);
        assertNotSame(reused, nested);
        assertEquals(1, countEntries(nested));
        assertEquals(2, countEntries(reused));

        NativeShaderUniformBridge.releaseMapEntries(nested);
        NativeShaderUniformBridge.releaseMapEntries(reused);
    }

    @Test
    void cameraMatrixCacheSkipsMatchingUploadsAndInvalidatesOnChangeErrorOrProgramSwitch() {
        final Gl gl = new Gl();
        final Shader shader = new Shader();
        Context.current = gl.context;
        final float[] projectionA = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        final float[] projectionB = {2, 0, 0, 0, 0, 2, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

        final long hitsBefore = NativeShaderUniformBridge.matrixHits();
        assertTrue(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projectionA));
        NativeShaderUniformBridge.recordCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projectionA);

        // Unchanged matrix + location + program skips upload even if caller mutates original buffer later? Check first
        // hit.
        assertFalse(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projectionA));
        assertEquals(hitsBefore + 1, NativeShaderUniformBridge.matrixHits());

        // Value copy isolation: mutating caller array afterwards must still miss if content changed, and hit on A copy.
        final float[] projectionCopy = projectionA.clone();
        projectionA[0] = 99.0f;
        assertTrue(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projectionA));
        assertFalse(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projectionCopy));

        // Different matrix kind stays independent on same shader.
        assertTrue(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_WORLD_TO_CAMERA, 6, projectionB));
        NativeShaderUniformBridge.recordCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_WORLD_TO_CAMERA, 6, projectionB);
        assertFalse(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_WORLD_TO_CAMERA, 6, projectionB));

        // Invalidation clears cached matrices.
        NativeShaderUniformBridge.invalidate(shader);
        assertTrue(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projectionCopy));
    }

    @Test
    void steadyStateLookupAndMatrixCacheCheckAllocateZeroBytes() {
        final Gl gl = new Gl();
        final Shader shader = new Shader();
        Context.current = gl.context;
        final float[] projection = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

        assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        NativeShaderUniformBridge.recordCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projection);

        final var allocMx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        for (int i = 0; i < ALLOCATION_WARMUP_ITERATIONS; i++) {
            assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
            assertFalse(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                    gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projection));
        }

        final long tid = Thread.currentThread().getId();
        allocMx.getThreadAllocatedBytes(tid);
        long minAllocated = Long.MAX_VALUE;
        for (int pass = 0; pass < ALLOCATION_SAMPLE_PASSES; pass++) {
            final long before = allocMx.getThreadAllocatedBytes(tid);
            for (int i = 0; i < ALLOCATION_MEASURE_ITERATIONS; i++) {
                assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
                assertFalse(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                        gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projection));
            }
            minAllocated = Math.min(minAllocated, allocMx.getThreadAllocatedBytes(tid) - before);
            if (minAllocated == 0L) {
                break;
            }
        }
        final long observedMin = minAllocated;
        assertEquals(
                0L,
                observedMin,
                () -> "steady-state lookup and camera matrix checks must allocate zero bytes (minAllocated="
                        + observedMin
                        + ")");
    }

    @Test
    void useProgramLabelsAreCachedZeroAllocationAndExact() {
        for (int id : new int[] {-1, 0, 1, 42, 255, 256, 1024}) {
            assertEquals("use program " + id, NativeShaderUniformBridge.useProgramLabel(id));
        }
        for (int id = 0; id < 256; id++) {
            assertSame(NativeShaderUniformBridge.useProgramLabel(id), NativeShaderUniformBridge.useProgramLabel(id));
        }
        final var allocMx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        int checksum = 0;
        for (int i = 0; i < ALLOCATION_WARMUP_ITERATIONS; i++) {
            checksum += NativeShaderUniformBridge.useProgramLabel(i & 255).length();
        }
        final long tid = Thread.currentThread().getId();
        allocMx.getThreadAllocatedBytes(tid);
        long minAllocated = Long.MAX_VALUE;
        for (int pass = 0; pass < ALLOCATION_SAMPLE_PASSES; pass++) {
            final long before = allocMx.getThreadAllocatedBytes(tid);
            for (int i = 0; i < ALLOCATION_MEASURE_ITERATIONS; i++) {
                checksum += NativeShaderUniformBridge.useProgramLabel(i & 255).length();
            }
            minAllocated = Math.min(minAllocated, allocMx.getThreadAllocatedBytes(tid) - before);
            if (minAllocated == 0L) {
                break;
            }
        }
        assertTrue(checksum > 0);
        final long observedMin = minAllocated;
        assertEquals(
                0L,
                observedMin,
                () -> "cached use program label lookup must allocate zero bytes (minAllocated=" + observedMin + ")");
    }

    @Test
    void inFrameWarmHitsElideReflectiveContextValidation() {
        final Gl gl = new Gl();
        final Shader shader = new Shader();
        Context.current = gl.context;
        final float[] projection = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        final float[] projectionUpdated = {2, 0, 0, 0, 0, 2, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

        // Warm uniform and camera matrix outside frame.
        assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        NativeShaderUniformBridge.recordCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projection);

        NativeShaderUniformBridge.beginFrame(gl, gl.context, gl.context.handle);
        try {
            final int glCtxBefore = gl.getContextCalls.get();
            final int handleBefore = gl.context.handleCalls.get();
            final int createdBefore = gl.context.createdCalls.get();
            final int currentBefore = Context.CURRENT_CALLS.get();
            final int programBefore = shader.programIdCalls.get();
            final int mapBefore = shader.uniformMapCalls.get();
            final int nativeCallsBefore = gl.calls;

            for (int i = 0; i < 32; i++) {
                assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
                assertFalse(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                        gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projection));
            }
            // Updating matrix on an already-warm shader in-frame also avoids reflective validation.
            assertTrue(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                    gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projectionUpdated));
            NativeShaderUniformBridge.recordCameraMatrix(
                    gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projectionUpdated);
            assertFalse(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                    gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projectionUpdated));

            assertEquals(nativeCallsBefore, gl.calls);
            assertEquals(glCtxBefore, gl.getContextCalls.get());
            assertEquals(handleBefore, gl.context.handleCalls.get());
            assertEquals(createdBefore, gl.context.createdCalls.get());
            assertEquals(currentBefore, Context.CURRENT_CALLS.get());
            assertEquals(programBefore, shader.programIdCalls.get());
            assertEquals(mapBefore, shader.uniformMapCalls.get());
        } finally {
            NativeShaderUniformBridge.endFrame();
        }
    }

    @Test
    void frameEndGlMismatchInvalidateAllAndThreadSwitchFallBackToFullValidation() throws Exception {
        final Gl gl1 = new Gl();
        final Gl gl2 = new Gl();
        final Shader shader = new Shader();
        Context.current = gl1.context;

        assertEquals(306, NativeShaderUniformBridge.lookup(gl1, 3, "active", shader));

        // 1. Mid-frame GL mismatch falls back to full validation.
        NativeShaderUniformBridge.beginFrame(gl1, gl1.context, gl1.context.handle);
        try {
            final int gl2CtxBefore = gl2.getContextCalls.get();
            // gl2 has a different context that is not current -> must fall back to official query.
            assertEquals(306, NativeShaderUniformBridge.lookup(gl2, 3, "active", shader));
            assertTrue(gl2.getContextCalls.get() > gl2CtxBefore);
            assertEquals(1, gl2.calls);

            // 2. Different thread while frame is active on main thread must run full validation.
            final ExecutorService worker = Executors.newSingleThreadExecutor();
            try {
                final int gl1CtxBeforeWorker = gl1.getContextCalls.get();
                final int workerResult = worker.submit(() -> NativeShaderUniformBridge.lookup(gl1, 3, "active", shader))
                        .get(5, TimeUnit.SECONDS);
                assertEquals(306, workerResult);
                assertTrue(gl1.getContextCalls.get() > gl1CtxBeforeWorker);
            } finally {
                worker.shutdownNow();
            }

            // 3. invalidateAll() inside active frame clears the frame scope so later draws re-validate.
            gl1.epoch = 1000;
            NativeShaderUniformBridge.invalidateAll();
            assertEquals(1306, NativeShaderUniformBridge.lookup(gl1, 3, "active", shader));
            // Even after re-warming the shader, the cleared frame scope must keep validating until next beginFrame().
            final int gl1CtxAfterInvalidate = gl1.getContextCalls.get();
            assertEquals(1306, NativeShaderUniformBridge.lookup(gl1, 3, "active", shader));
            assertTrue(gl1.getContextCalls.get() > gl1CtxAfterInvalidate);
        } finally {
            NativeShaderUniformBridge.endFrame();
        }

        // 4. After endFrame(), context invalidity is detected immediately on the next call.
        NativeShaderUniformBridge.beginFrame(gl1, gl1.context, gl1.context.handle);
        NativeShaderUniformBridge.endFrame();
        Context.current = null;
        final int callsBefore = gl1.calls;
        assertEquals(1306, NativeShaderUniformBridge.lookup(gl1, 3, "active", shader));
        assertEquals(callsBefore + 1, gl1.calls);
    }

    @Test
    void concurrentInvalidationAndLookupsRemainConsistent() throws Exception {
        final Gl gl = new Gl();
        final Shader shaderA = new Shader();
        final Shader shaderB = new Shader();
        Context.current = gl.context;
        final float[] matrixA = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        final float[] matrixB = {3, 0, 0, 0, 0, 3, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        final float[] matrixNeverStored = {9, 9, 9, 9, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

        final AtomicBoolean running = new AtomicBoolean(true);
        final CountDownLatch started = new CountDownLatch(3);
        final ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            final Future<?> reader = pool.submit(() -> {
                started.countDown();
                while (running.get()) {
                    final int locA = NativeShaderUniformBridge.lookup(gl, 3, "active", shaderA);
                    assertTrue(locA == 306 || locA == 1306, "unexpected location: " + locA);
                    final int locB = NativeShaderUniformBridge.lookup(gl, 3, "missing", shaderB);
                    assertEquals(-1, locB);
                    assertTrue(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                            gl, 3, shaderA, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, matrixNeverStored));
                    NativeShaderUniformBridge.shouldUploadCameraMatrix(
                            gl, 3, shaderA, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, matrixA);
                }
            });
            final Future<?> matrixWriter = pool.submit(() -> {
                started.countDown();
                boolean toggle = false;
                while (running.get()) {
                    toggle = !toggle;
                    NativeShaderUniformBridge.recordCameraMatrix(
                            gl,
                            3,
                            shaderA,
                            NativeShaderUniformBridge.MATRIX_KIND_PROJECTION,
                            5,
                            toggle ? matrixA : matrixB);
                }
            });
            final Future<?> invalidator = pool.submit(() -> {
                started.countDown();
                for (int i = 0; i < 200; i++) {
                    if ((i & 1) == 0) {
                        NativeShaderUniformBridge.invalidate(shaderA);
                    } else {
                        NativeShaderUniformBridge.invalidateAll();
                    }
                    Thread.yield();
                }
                running.set(false);
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            invalidator.get(10, TimeUnit.SECONDS);
            reader.get(10, TimeUnit.SECONDS);
            matrixWriter.get(10, TimeUnit.SECONDS);
        } finally {
            running.set(false);
            pool.shutdownNow();
        }

        // After concurrent stress, a fresh invalidation + epoch bump must observe the updated native location.
        gl.epoch = 1000;
        NativeShaderUniformBridge.invalidateAll();
        assertEquals(1306, NativeShaderUniformBridge.lookup(gl, 3, "active", shaderA));
    }

    @Test
    void inFrameSteadyStateLookupAndMatrixCacheCheckAllocateZeroBytes() {
        final Gl gl = new Gl();
        final Shader shader = new Shader();
        Context.current = gl.context;
        final float[] projection = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

        assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        NativeShaderUniformBridge.recordCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projection);

        NativeShaderUniformBridge.beginFrame(gl, gl.context, gl.context.handle);
        try {
            final var allocMx =
                    (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            for (int i = 0; i < ALLOCATION_WARMUP_ITERATIONS; i++) {
                assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
                assertFalse(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                        gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projection));
            }

            final long tid = Thread.currentThread().getId();
            allocMx.getThreadAllocatedBytes(tid);
            long minAllocated = Long.MAX_VALUE;
            for (int pass = 0; pass < ALLOCATION_SAMPLE_PASSES; pass++) {
                final long before = allocMx.getThreadAllocatedBytes(tid);
                for (int i = 0; i < ALLOCATION_MEASURE_ITERATIONS; i++) {
                    assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
                    assertFalse(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                            gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projection));
                }
                minAllocated = Math.min(minAllocated, allocMx.getThreadAllocatedBytes(tid) - before);
                if (minAllocated == 0L) {
                    break;
                }
            }
            final long observedMin = minAllocated;
            assertEquals(
                    0L,
                    observedMin,
                    () -> "in-frame steady-state lookup and matrix checks must allocate zero bytes (minAllocated="
                            + observedMin
                            + ")");
        } finally {
            NativeShaderUniformBridge.endFrame();
        }
    }

    @Test
    void disabledPathsAndEndFrameDoNotAllocateThreadLocalState() {
        final Gl gl = new Gl();
        final Shader shader = new Shader();
        Context.current = gl.context;
        final float[] projection = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

        NativeShaderUniformBridge.enabled(false);
        assertFalse(NativeShaderUniformBridge.hasThreadState());
        assertFalse(NativeShaderUniformBridge.hasEntryPool());

        NativeShaderUniformBridge.endFrame();
        assertFalse(NativeShaderUniformBridge.hasThreadState());

        NativeShaderUniformBridge.beginFrame(gl, gl.context, gl.context.handle);
        assertFalse(NativeShaderUniformBridge.hasThreadState());

        assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        assertEquals(1, gl.calls);
        assertFalse(NativeShaderUniformBridge.hasThreadState());

        assertTrue(NativeShaderUniformBridge.shouldUploadCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projection));
        NativeShaderUniformBridge.recordCameraMatrix(
                gl, 3, shader, NativeShaderUniformBridge.MATRIX_KIND_PROJECTION, 5, projection);
        assertFalse(NativeShaderUniformBridge.hasThreadState());
    }

    @Test
    void enabledFalseClearsCacheRemovesThreadLocalsAndPreservesHitParityOnReenable() {
        final Gl gl = new Gl();
        final Shader shader = new Shader();
        Context.current = gl.context;

        assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        NativeShaderUniformBridge.beginFrame(gl, gl.context, gl.context.handle);
        final HashMap<String, Object> uniforms = new HashMap<>(Map.of("uAlpha", 1.0f));
        final Map.Entry<?, ?>[] borrowed = NativeShaderUniformBridge.borrowMapEntries(uniforms);
        NativeShaderUniformBridge.releaseMapEntries(borrowed);

        assertTrue(NativeShaderUniformBridge.hasThreadState());
        assertTrue(NativeShaderUniformBridge.hasRetainedThreadStateReferences());
        assertTrue(NativeShaderUniformBridge.hasEntryPool());

        NativeShaderUniformBridge.enabled(false);
        assertFalse(NativeShaderUniformBridge.hasThreadState());
        assertFalse(NativeShaderUniformBridge.hasEntryPool());

        // Re-enabling after disable must re-query fresh locations and restore cache hit parity.
        NativeShaderUniformBridge.enabled(true);
        gl.epoch = 1000;
        final int callsBefore = gl.calls;
        final long hitsBefore = NativeShaderUniformBridge.hits();
        assertEquals(1306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        assertEquals(callsBefore + 1, gl.calls);
        for (int i = 0; i < 5; i++) {
            assertEquals(1306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        }
        assertEquals(callsBefore + 1, gl.calls);
        assertEquals(hitsBefore + 5, NativeShaderUniformBridge.hits());
    }

    @Test
    void crossThreadDisableRemovesWorkerThreadStateOnEndFrameAndEntryPoolOnFinalRelease() throws Exception {
        final Gl gl = new Gl();
        final Shader shader = new Shader();
        Context.current = gl.context;
        final HashMap<String, Object> outerMap = new HashMap<>(Map.of("uOuter", 1.0f));
        final HashMap<String, Object> innerMap = new HashMap<>(Map.of("uInner", 2.0f));

        final CountDownLatch workerWarmed = new CountDownLatch(1);
        final CountDownLatch disabledOnMain = new CountDownLatch(1);
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final Future<?> workerTask = worker.submit(() -> {
                assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
                NativeShaderUniformBridge.beginFrame(gl, gl.context, gl.context.handle);
                final Map.Entry<?, ?>[] outer = NativeShaderUniformBridge.borrowMapEntries(outerMap);
                final Map.Entry<?, ?>[] inner = NativeShaderUniformBridge.borrowMapEntries(innerMap);

                assertTrue(NativeShaderUniformBridge.hasThreadState());
                assertTrue(NativeShaderUniformBridge.hasRetainedThreadStateReferences());
                assertTrue(NativeShaderUniformBridge.hasEntryPool());

                workerWarmed.countDown();
                try {
                    assertTrue(disabledOnMain.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    fail(interrupted);
                }

                // Inner release must retain ENTRY_POOL while outer buffer is still in use.
                NativeShaderUniformBridge.releaseMapEntries(inner);
                assertTrue(NativeShaderUniformBridge.hasEntryPool());

                // Final release while disabled must remove ENTRY_POOL.
                NativeShaderUniformBridge.releaseMapEntries(outer);
                assertFalse(NativeShaderUniformBridge.hasEntryPool());

                // Frame exit while disabled must remove THREAD_STATE.
                NativeShaderUniformBridge.endFrame();
                assertFalse(NativeShaderUniformBridge.hasThreadState());
            });

            assertTrue(workerWarmed.await(5, TimeUnit.SECONDS));
            NativeShaderUniformBridge.enabled(false);
            disabledOnMain.countDown();
            workerTask.get(5, TimeUnit.SECONDS);
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void invalidateAllClearsRetainedHostReferencesOnCurrentAndOtherThreads() throws Exception {
        final Gl gl = new Gl();
        final Shader shader = new Shader();
        Context.current = gl.context;

        assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
        NativeShaderUniformBridge.beginFrame(gl, gl.context, gl.context.handle);
        assertTrue(NativeShaderUniformBridge.hasRetainedThreadStateReferences());

        final CountDownLatch workerWarmed = new CountDownLatch(1);
        final CountDownLatch invalidatedOnMain = new CountDownLatch(1);
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            final Future<?> workerTask = worker.submit(() -> {
                assertEquals(306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
                NativeShaderUniformBridge.beginFrame(gl, gl.context, gl.context.handle);
                assertTrue(NativeShaderUniformBridge.hasRetainedThreadStateReferences());

                workerWarmed.countDown();
                try {
                    assertTrue(invalidatedOnMain.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    fail(interrupted);
                }

                // Frame exit after cross-thread invalidateAll() clears host class, access, and state references.
                NativeShaderUniformBridge.endFrame();
                assertFalse(NativeShaderUniformBridge.hasRetainedThreadStateReferences());

                // Subsequent enabled lookups re-populate and serve hits cleanly.
                final int callsBefore = gl.calls;
                final long hitsBefore = NativeShaderUniformBridge.hits();
                assertEquals(1306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
                assertEquals(callsBefore + 1, gl.calls);
                assertEquals(1306, NativeShaderUniformBridge.lookup(gl, 3, "active", shader));
                assertEquals(callsBefore + 1, gl.calls);
                assertEquals(hitsBefore + 1, NativeShaderUniformBridge.hits());
                NativeShaderUniformBridge.endFrame();
            });

            assertTrue(workerWarmed.await(5, TimeUnit.SECONDS));
            gl.epoch = 1000;
            NativeShaderUniformBridge.invalidateAll();
            assertFalse(NativeShaderUniformBridge.hasRetainedThreadStateReferences());
            invalidatedOnMain.countDown();
            workerTask.get(5, TimeUnit.SECONDS);
        } finally {
            worker.shutdownNow();
        }
    }

    private static int countEntries(final Map.Entry<?, ?>[] entries) {
        int count = 0;
        while (count < entries.length && entries[count] != null) {
            count++;
        }
        return count;
    }
}
