package dev.turboism.adapter.cubism.optimization.meshsetup;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipBridge;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkippedFrameMeshSetupElisionBridgeTest {
    @TempDir
    Path directory;

    /** Real bridge reflection and callbacks against a loader-isolated host stand-in. */
    private final class Host implements AutoCloseable {
        final URLClassLoader loader;
        final Object gl, context, frame, mesh;
        final SkippedFrameMeshSetupElisionBridge bridge;
        final AtomicBoolean skipped = new AtomicBoolean(true);
        final Object oldSkipped;
        final Object oldEpoch;

        Host() throws Exception {
            final var sources = Map.of(
                    "com/jogamp/opengl/GL.java", """
                        package com.jogamp.opengl;
                        public class GL {
                            public static int getContextCalls;
                            public GLContext context = new GLContext();
                            public GLContext getContext() {
                                getContextCalls++;
                                return context;
                            }
                        }
                        """,
                    "com/jogamp/opengl/GL3.java", """
                        package com.jogamp.opengl;
                        public class GL3 extends GL {}
                        """,
                    "com/jogamp/opengl/GLContext.java", """
                        package com.jogamp.opengl;
                        public class GLContext {
                            public static GLContext current;
                            public static int getCurrentCalls, isCreatedCalls, getHandleCalls;
                            public boolean created = true, shared;
                            public long handle = 1;
                            public static GLContext getCurrent() {
                                getCurrentCalls++;
                                return current;
                            }
                            public boolean isCreated() {
                                isCreatedCalls++;
                                return created;
                            }
                            public boolean isShared() { return shared; }
                            public long getHandle() {
                                getHandleCalls++;
                                return handle;
                            }
                        }
                        """,
                    "com/live2d/graphics3d/a.java", """
                        package com.live2d.graphics3d;
                        public class a {
                            public static com.jogamp.opengl.GL3 gl;
                            public static int glQueries;
                            public com.jogamp.opengl.GL3 a() {
                                glQueries++;
                                return gl;
                            }
                        }
                        """,
                    "com/live2d/graphics3d/mesh/a/a.java", """
                        package com.live2d.graphics3d.mesh.a;
                        public abstract class a {
                            private boolean dirty;
                            private final java.nio.IntBuffer names = java.nio.IntBuffer.allocate(1);
                            protected final java.nio.IntBuffer i() { return names; }
                            protected final boolean k() { return dirty; }
                            public final void dirty(boolean value) { dirty = value; }
                            public final void name(int value) { names.put(0, value); }
                        }
                        """,
                    "com/live2d/graphics3d/mesh/a/b.java", """
                        package com.live2d.graphics3d.mesh.a;
                        public final class b extends a {}
                        """,
                    "com/live2d/graphics3d/mesh/a/c.java", """
                        package com.live2d.graphics3d.mesh.a;
                        public final class c extends a {}
                        """,
                    "com/live2d/graphics3d/mesh/GMesh2.java", """
                        package com.live2d.graphics3d.mesh;
                        public final class GMesh2 {
                            private final com.live2d.graphics3d.mesh.a.b positions = new com.live2d.graphics3d.mesh.a.b();
                            private final com.live2d.graphics3d.mesh.a.b normals = new com.live2d.graphics3d.mesh.a.b();
                            private final com.live2d.graphics3d.mesh.a.b uvs = new com.live2d.graphics3d.mesh.a.b();
                            private final com.live2d.graphics3d.mesh.a.b uvs2 = new com.live2d.graphics3d.mesh.a.b();
                            private final com.live2d.graphics3d.mesh.a.b uvs3 = new com.live2d.graphics3d.mesh.a.b();
                            private final com.live2d.graphics3d.mesh.a.b colors = new com.live2d.graphics3d.mesh.a.b();
                            private final com.live2d.graphics3d.mesh.a.c colors32 = new com.live2d.graphics3d.mesh.a.c();
                            private final com.live2d.graphics3d.mesh.a.b alpha = new com.live2d.graphics3d.mesh.a.b();
                            private final com.live2d.graphics3d.mesh.a.c indices = new com.live2d.graphics3d.mesh.a.c();
                            public com.live2d.graphics3d.mesh.a.b getPositionsBuffer() { return positions; }
                            public com.live2d.graphics3d.mesh.a.b getNormalsBuffer() { return normals; }
                            public com.live2d.graphics3d.mesh.a.b getUvsBuffer() { return uvs; }
                            public com.live2d.graphics3d.mesh.a.b getUvs2Buffer() { return uvs2; }
                            public com.live2d.graphics3d.mesh.a.b getUvs3Buffer() { return uvs3; }
                            public com.live2d.graphics3d.mesh.a.b getColorsBuffer() { return colors; }
                            public com.live2d.graphics3d.mesh.a.c getColors32Buffer() { return colors32; }
                            public com.live2d.graphics3d.mesh.a.b getAlphaBuffer() { return alpha; }
                            public com.live2d.graphics3d.mesh.a.c getIndicesBuffer() { return indices; }
                            public GMesh2() {
                                positions.dirty(true);
                                normals.dirty(true);
                                uvs.dirty(true);
                                uvs2.dirty(true);
                                uvs3.dirty(true);
                                colors.dirty(true);
                                colors32.dirty(true);
                                alpha.dirty(true);
                                indices.dirty(true);
                            }
                        }
                        """);
            final var arguments = new java.util.ArrayList<String>();
            arguments.add("-d");
            arguments.add(directory.toString());
            for (var source : sources.entrySet()) {
                final Path path = directory.resolve(source.getKey());
                Files.createDirectories(path.getParent());
                Files.writeString(path, source.getValue());
                arguments.add(path.toString());
            }
            assertEquals(
                    0, ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)));
            loader = new URLClassLoader(new java.net.URL[] {directory.toUri().toURL()}, null);
            gl = loader.loadClass("com.jogamp.opengl.GL3").getConstructor().newInstance();
            context = gl.getClass().getField("context").get(gl);
            context.getClass().getField("current").set(null, context);
            final Class<?> frameType = loader.loadClass("com.live2d.graphics3d.a");
            frameType.getField("gl").set(null, gl);
            frame = frameType.getConstructor().newInstance();
            mesh = loader.loadClass("com.live2d.graphics3d.mesh.GMesh2")
                    .getConstructor()
                    .newInstance();
            oldSkipped = System.getProperties().get(ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY);
            oldEpoch = System.getProperties().remove(ModelUpdateSkipBridge.SKIPPED_FRAME_EPOCH_PROPERTY);
            System.getProperties().put(ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY, skipped);
            bridge = new SkippedFrameMeshSetupElisionBridge(loader);
            bridge.install();
        }

        AtomicLong publishEpoch(final long initialValue) {
            final AtomicLong epoch = new AtomicLong(initialValue);
            System.getProperties().put(ModelUpdateSkipBridge.SKIPPED_FRAME_EPOCH_PROPERTY, epoch);
            return epoch;
        }

        int contextQueryCount() throws Exception {
            final Class<?> frameType = loader.loadClass("com.live2d.graphics3d.a");
            final Class<?> glType = loader.loadClass("com.jogamp.opengl.GL");
            final Class<?> ctxType = loader.loadClass("com.jogamp.opengl.GLContext");
            return frameType.getField("glQueries").getInt(null)
                    + glType.getField("getContextCalls").getInt(null)
                    + ctxType.getField("getCurrentCalls").getInt(null)
                    + ctxType.getField("isCreatedCalls").getInt(null)
                    + ctxType.getField("getHandleCalls").getInt(null);
        }

        void resetContextQueryCount() throws Exception {
            loader.loadClass("com.live2d.graphics3d.a").getField("glQueries").setInt(null, 0);
            loader.loadClass("com.jogamp.opengl.GL").getField("getContextCalls").setInt(null, 0);
            final Class<?> ctxType = loader.loadClass("com.jogamp.opengl.GLContext");
            ctxType.getField("getCurrentCalls").setInt(null, 0);
            ctxType.getField("isCreatedCalls").setInt(null, 0);
            ctxType.getField("getHandleCalls").setInt(null, 0);
        }

        @SuppressWarnings("unchecked")
        boolean consult() {
            return consult(mesh, frame);
        }

        @SuppressWarnings("unchecked")
        boolean consult(final Object instance) {
            return consult(instance, frame);
        }

        @SuppressWarnings("unchecked")
        boolean consult(final Object instance, final Object targetFrame) {
            return ((BiPredicate<Object, Object>)
                            System.getProperties().get(SkippedFrameMeshSetupElisionBridge.PREDICATE_PROPERTY))
                    .test(instance, targetFrame);
        }

        void complete() {
            complete(mesh);
        }

        @SuppressWarnings("unchecked")
        void complete(final Object instance) {
            ((Consumer<Object>) System.getProperties().get(SkippedFrameMeshSetupElisionBridge.COMPLETE_PROPERTY))
                    .accept(instance);
        }

        void failed() {
            failed(mesh);
        }

        @SuppressWarnings("unchecked")
        void failed(final Object instance) {
            ((Consumer<Object>) System.getProperties().get(SkippedFrameMeshSetupElisionBridge.FAILURE_PROPERTY))
                    .accept(instance);
        }

        void dirty(final boolean value) throws Exception {
            wrappers("dirty", boolean.class, value);
        }

        void name(final int value) throws Exception {
            wrappers("name", int.class, value);
        }

        void usable() throws Exception {
            name(1);
            dirty(false);
        }

        private void wrappers(final String method, final Class<?> parameter, final Object value) throws Exception {
            final Class<?> base = loader.loadClass("com.live2d.graphics3d.mesh.a.a");
            final var accessor = base.getMethod(method, parameter);
            for (final String getter : SkippedFrameMeshSetupElisionTarget.BUFFER_GETTERS) {
                final Object wrapper = mesh.getClass().getMethod(getter).invoke(mesh);
                accessor.invoke(wrapper, value);
            }
        }

        @Override
        public void close() throws Exception {
            bridge.close();
            loader.close();
            if (oldSkipped == null) System.getProperties().remove(ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY);
            else System.getProperties().put(ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY, oldSkipped);
            if (oldEpoch == null) System.getProperties().remove(ModelUpdateSkipBridge.SKIPPED_FRAME_EPOCH_PROPERTY);
            else System.getProperties().put(ModelUpdateSkipBridge.SKIPPED_FRAME_EPOCH_PROPERTY, oldEpoch);
        }
    }

    @Test
    void elidesOnlyAfterACompletedSetupAndAllBuffersAreClean() throws Exception {
        try (var host = new Host()) {
            assertFalse(host.consult(), "new mesh has no setup baseline");
            host.complete();
            assertTrue(host.consult(), "wrappers that never owned a GL name (unused or not yet rendered) do not block");
            host.name(1);
            host.dirty(true);
            assertFalse(host.consult(), "an uploaded wrapper with pending content blocks elision");
            host.usable();
            assertTrue(host.consult());

            host.skipped.set(false);
            assertFalse(host.consult(), "non-skipped frames always run setup");
            host.skipped.set(true);
            host.dirty(true);
            assertFalse(host.consult(), "a pending wrapper buffer forces a native setup");
            host.usable();
            assertTrue(host.consult());
        }
    }

    @Test
    void contextGenerationChangeInvalidatesEveryTrackedMesh() throws Exception {
        try (var host = new Host()) {
            assertFalse(host.consult());
            host.complete();
            host.usable();
            assertTrue(host.consult());
            host.context.getClass().getField("handle").setLong(host.context, 2L);
            assertFalse(host.consult(), "the first setup in a new context must run natively");
            host.complete();
            assertTrue(host.consult());
            host.context.getClass().getField("current").set(null, null);
            assertFalse(host.consult(), "an uncurrent context cannot be elided");
            host.context.getClass().getField("current").set(null, host.context);
            assertTrue(host.consult());
            host.context.getClass().getField("created").setBoolean(host.context, false);
            assertFalse(host.consult(), "an uncreated context cannot be elided");
        }
    }

    @Test
    void anotherMeshNeedsItsOwnCompletedSetup() throws Exception {
        try (var host = new Host()) {
            assertFalse(host.consult());
            host.complete();
            host.usable();
            assertTrue(host.consult());
            final Object other = host.loader
                    .loadClass("com.live2d.graphics3d.mesh.GMesh2")
                    .getConstructor()
                    .newInstance();
            assertFalse(host.consult(other), "instance identity is part of the baseline");
            host.complete(other);
            assertTrue(host.consult(other), "its own context-generation baseline now exists");
        }
    }

    @Test
    void steadyStateHitAndCompleteDoNotAllocateOnHeap() throws Exception {
        final com.sun.management.ThreadMXBean threadMx =
                (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(
                threadMx != null && threadMx.isThreadAllocatedMemorySupported(),
                "ThreadMXBean allocation tracking unavailable");
        threadMx.setThreadAllocatedMemoryEnabled(true);
        try (var host = new Host()) {
            host.usable();
            host.complete();
            assertTrue(host.consult());
            for (int i = 0; i < 5_000; i++) {
                assertTrue(host.consult());
                host.complete();
            }
            long minDelta = Long.MAX_VALUE;
            final long tid = Thread.currentThread().getId();
            for (int pass = 0; pass < 3; pass++) {
                final long before = threadMx.getThreadAllocatedBytes(tid);
                for (int i = 0; i < 2_000; i++) {
                    if (!host.consult()) {
                        throw new AssertionError("expected steady-state elision");
                    }
                    host.complete();
                }
                final long after = threadMx.getThreadAllocatedBytes(tid);
                minDelta = Math.min(minDelta, after - before);
            }
            assertEquals(0L, minDelta, "steady-state mesh setup hit and completion must allocate zero bytes");
        }
    }

    @Test
    void transientMeshesAreGcCollectableAndSafeUnderConcurrentSnapshots() throws Exception {
        try (var host = new Host()) {
            host.usable();
            final Class<?> meshType = host.loader.loadClass("com.live2d.graphics3d.mesh.GMesh2");
            @SuppressWarnings("unchecked")
            final var statsSupplier = (java.util.function.Supplier<java.util.Map<String, Long>>)
                    System.getProperties().get(SkippedFrameMeshSetupElisionBridge.STATS_PROPERTY);
            final int batch = 64;
            final java.util.List<java.lang.ref.WeakReference<Object>> weakRefs = new java.util.ArrayList<>(batch);
            for (int i = 0; i < batch; i++) {
                Object transientMesh = meshType.getConstructor().newInstance();
                weakRefs.add(new java.lang.ref.WeakReference<>(transientMesh));
                host.complete(transientMesh);
                assertTrue(host.consult(transientMesh));
                transientMesh = null;
            }
            assertEquals((long) batch, statsSupplier.get().get("tracked"));

            for (int attempt = 0; attempt < 25 && weakRefs.stream().anyMatch(ref -> ref.get() != null); attempt++) {
                System.gc();
                Thread.sleep(20L);
            }
            assertTrue(weakRefs.stream().allMatch(ref -> ref.get() == null), "dead meshes must be GC-collectable");
            assertEquals(0L, statsSupplier.get().get("tracked"), "tracked count must exclude collected meshes");

            final Object liveMesh = meshType.getConstructor().newInstance();
            host.complete(liveMesh);
            final java.util.concurrent.atomic.AtomicReference<Throwable> workerFailure =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final var latch = new java.util.concurrent.CountDownLatch(1);
            final Thread[] workers = new Thread[4];
            for (int t = 0; t < workers.length; t++) {
                final int id = t;
                workers[t] = new Thread(() -> {
                    try {
                        latch.await();
                        for (int iter = 0; iter < 500; iter++) {
                            if (id == 0) {
                                host.consult(liveMesh);
                                host.complete(liveMesh);
                            } else if (id == 1) {
                                statsSupplier.get();
                            } else {
                                final Object ephemeral =
                                        meshType.getConstructor().newInstance();
                                host.complete(ephemeral);
                                host.consult(ephemeral);
                            }
                        }
                    } catch (Throwable problem) {
                        workerFailure.compareAndSet(null, problem);
                    }
                });
                workers[t].start();
            }
            latch.countDown();
            for (final Thread worker : workers) {
                worker.join(10_000L);
            }
            assertNull(workerFailure.get());
        }
    }

    @Test
    void closedGlContextAndExitedThreadAreGcCollectableWithoutClose() throws Exception {
        try (var host = new Host()) {
            host.usable();
            final ReferenceQueue<Object> glQueue = new ReferenceQueue<>();
            final ReferenceQueue<Object> ctxQueue = new ReferenceQueue<>();
            final WeakReference<Object>[] refs = establishTemporaryContextBaseline(host, 99L, glQueue, ctxQueue);
            final WeakReference<Object> weakGl = refs[0];
            final WeakReference<Object> weakCtx = refs[1];

            boolean glReclaimed = false;
            boolean ctxReclaimed = false;
            for (int attempt = 0; attempt < 25; attempt++) {
                System.gc();
                if (!glReclaimed && (glQueue.remove(50L) == weakGl || weakGl.get() == null)) {
                    glReclaimed = true;
                }
                if (!ctxReclaimed && (ctxQueue.remove(50L) == weakCtx || weakCtx.get() == null)) {
                    ctxReclaimed = true;
                }
                if (glReclaimed && ctxReclaimed) {
                    break;
                }
            }
            assertTrue(glReclaimed, "closed GL must be GC-collectable without close()");
            assertTrue(ctxReclaimed, "closed GLContext must be GC-collectable without close()");

            // Reusing the original context after the prior GL/context were GC'd must still
            // record a context change and invalidate previously tracked meshes.
            assertFalse(host.consult(), "collected prior context must still advance generation");
            assertEquals(1L, host.bridge.snapshot().get("contextChanges"));
        }

        try (var host = new Host()) {
            host.usable();
            final ReferenceQueue<Thread> threadQueue = new ReferenceQueue<>();
            final WeakReference<Thread> weakThread = runTemporaryRenderThread(host, threadQueue);

            boolean threadReclaimed = false;
            for (int attempt = 0; attempt < 25; attempt++) {
                System.gc();
                if (threadQueue.remove(50L) == weakThread || weakThread.get() == null) {
                    threadReclaimed = true;
                    break;
                }
            }
            assertTrue(threadReclaimed, "exited render thread must be GC-collectable without close()");

            // Switching to another thread after the prior thread exited and was GC'd must still
            // detect a thread change and invalidate tracked meshes.
            assertFalse(host.consult(), "collected prior thread must still trigger thread change");
            assertEquals(1L, host.bridge.snapshot().get("threadChanges"));
        }
    }

    @SuppressWarnings("unchecked")
    private static WeakReference<Object>[] establishTemporaryContextBaseline(
            final Host host,
            final long handle,
            final ReferenceQueue<Object> glQueue,
            final ReferenceQueue<Object> ctxQueue)
            throws Exception {
        final Object temporaryGl = host.gl.getClass().getConstructor().newInstance();
        final Object temporaryContext =
                temporaryGl.getClass().getField("context").get(temporaryGl);
        temporaryContext.getClass().getField("handle").setLong(temporaryContext, handle);
        temporaryContext.getClass().getField("current").set(null, temporaryContext);
        host.frame.getClass().getField("gl").set(null, temporaryGl);

        assertFalse(host.consult());
        host.complete();
        assertTrue(host.consult());

        // Restore static host references without closing the bridge or consulting again.
        host.frame.getClass().getField("gl").set(null, host.gl);
        temporaryContext.getClass().getField("current").set(null, host.context);
        return new WeakReference[] {
            new WeakReference<>(temporaryGl, glQueue), new WeakReference<>(temporaryContext, ctxQueue)
        };
    }

    private static WeakReference<Thread> runTemporaryRenderThread(
            final Host host, final ReferenceQueue<Thread> threadQueue) throws Exception {
        final java.util.concurrent.atomic.AtomicReference<Throwable> failure =
                new java.util.concurrent.atomic.AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                assertFalse(host.consult());
                host.complete();
                assertTrue(host.consult());
            } catch (Throwable problem) {
                failure.set(problem);
            }
        });
        final WeakReference<Thread> weakWorker = new WeakReference<>(worker, threadQueue);
        worker.start();
        worker.join(10_000L);
        assertNull(failure.get());
        worker = null;
        return weakWorker;
    }

    @Test
    void perFrameEpochCachesContextValidationAndRevalidatesOnChanges() throws Exception {
        try (var host = new Host()) {
            final AtomicLong epoch = host.publishEpoch(1L);
            host.usable();
            final Object secondMesh = host.loader
                    .loadClass("com.live2d.graphics3d.mesh.GMesh2")
                    .getConstructor()
                    .newInstance();
            assertFalse(host.consult(host.mesh));
            host.complete(host.mesh);
            assertFalse(host.consult(secondMesh));
            host.complete(secondMesh);

            // Next skipped frame: first mesh runs the 5 MethodHandle context queries, subsequent
            // meshes in the same epoch elide all 5 queries.
            host.resetContextQueryCount();
            epoch.incrementAndGet();
            assertTrue(host.consult(host.mesh));
            assertEquals(5, host.contextQueryCount(), "first consult in a new epoch runs 5 context queries");
            assertTrue(host.consult(secondMesh));
            assertTrue(host.consult(host.mesh));
            assertTrue(host.consult(secondMesh));
            assertEquals(5, host.contextQueryCount(), "subsequent consults in the same epoch skip context queries");

            // Epoch change forces revalidation once for the new frame.
            epoch.incrementAndGet();
            assertTrue(host.consult(host.mesh));
            assertEquals(10, host.contextQueryCount(), "epoch increment revalidates context once");
            assertTrue(host.consult(secondMesh));
            assertEquals(10, host.contextQueryCount(), "second mesh in the new epoch reuses cached validation");

            // Non-skipped frame (e.g. DirectUpdateResetVisitor) clears the validation cache even if
            // the epoch value has not changed.
            host.skipped.set(false);
            assertFalse(host.consult(host.mesh));
            host.skipped.set(true);
            assertTrue(host.consult(host.mesh));
            assertEquals(15, host.contextQueryCount(), "non-skipped transition clears cached validation");

            // Different frame instance within the same epoch revalidates and caches for that frame.
            final Object otherFrame = host.frame.getClass().getConstructor().newInstance();
            assertTrue(host.consult(host.mesh, otherFrame));
            assertEquals(20, host.contextQueryCount(), "different frame instance revalidates context");
            assertTrue(host.consult(secondMesh, otherFrame));
            assertEquals(20, host.contextQueryCount(), "same new frame instance reuses cached validation");

            // Invalid context clears cached validation so recovery revalidates immediately.
            epoch.incrementAndGet();
            host.context.getClass().getField("created").setBoolean(host.context, false);
            assertFalse(host.consult(host.mesh, otherFrame));
            host.context.getClass().getField("created").setBoolean(host.context, true);
            assertTrue(host.consult(host.mesh, otherFrame));
        }
    }

    @Test
    void steadyStateHitWithEpochCacheDoesNotAllocateOnHeap() throws Exception {
        final com.sun.management.ThreadMXBean threadMx =
                (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(
                threadMx != null && threadMx.isThreadAllocatedMemorySupported(),
                "ThreadMXBean allocation tracking unavailable");
        threadMx.setThreadAllocatedMemoryEnabled(true);
        try (var host = new Host()) {
            host.publishEpoch(1L);
            host.usable();
            host.complete();
            assertTrue(host.consult());
            for (int i = 0; i < 5_000; i++) {
                assertTrue(host.consult());
                host.complete();
            }
            host.resetContextQueryCount();
            long minDelta = Long.MAX_VALUE;
            final long tid = Thread.currentThread().getId();
            for (int pass = 0; pass < 3; pass++) {
                final long before = threadMx.getThreadAllocatedBytes(tid);
                for (int i = 0; i < 2_000; i++) {
                    if (!host.consult()) {
                        throw new AssertionError("expected steady-state elision");
                    }
                    host.complete();
                }
                final long after = threadMx.getThreadAllocatedBytes(tid);
                minDelta = Math.min(minDelta, after - before);
            }
            assertEquals(0L, minDelta, "steady-state mesh setup hit with epoch cache must allocate zero bytes");
            assertEquals(0, host.contextQueryCount(), "steady-state epoch hits must not invoke context queries");
        }
    }

    @Test
    void snapshotCountsActiveAndSkippedPathsAccuratelyAndSurvivesCloseWithoutDoubleCounting() throws Exception {
        try (var host = new Host()) {
            // Active (non-skipped) frame: 2 calls + 2 completions
            host.skipped.set(false);
            assertFalse(host.consult());
            host.complete();
            assertFalse(host.consult());
            host.complete();

            // Skipped frame: clean baseline already exists -> elided
            host.skipped.set(true);
            host.usable();
            assertTrue(host.consult());

            // Dirty uploaded buffer -> passDirty
            host.dirty(true);
            assertFalse(host.consult());
            host.complete();
            host.usable();

            // Failed setup removes baseline -> next skipped consult hits passNoBaseline
            host.failed();
            assertFalse(host.consult());
            host.complete();
            assertTrue(host.consult());

            // Uncurrent context -> passContext
            host.context.getClass().getField("current").set(null, null);
            assertFalse(host.consult());
            host.context.getClass().getField("current").set(null, host.context);

            // Context handle change -> contextChanges + passNoBaseline
            host.context.getClass().getField("handle").setLong(host.context, 2L);
            assertFalse(host.consult());
            host.complete();
            assertTrue(host.consult());

            // Null mesh -> observerFailures + passed
            assertFalse(host.consult(null, host.frame));

            final Map<String, Long> beforeClose = host.bridge.snapshot();
            assertEquals(16, beforeClose.size());
            assertEquals(10L, beforeClose.get("calls"));
            assertEquals(7L, beforeClose.get("skippedCalls"));
            assertEquals(3L, beforeClose.get("elided"));
            assertEquals(7L, beforeClose.get("passed"));
            assertEquals(2L, beforeClose.get("passNotSkipped"));
            assertEquals(1L, beforeClose.get("passContext"));
            assertEquals(0L, beforeClose.get("passThread"));
            assertEquals(2L, beforeClose.get("passNoBaseline"));
            assertEquals(1L, beforeClose.get("passDirty"));
            assertEquals(5L, beforeClose.get("completions"));
            assertEquals(1L, beforeClose.get("failures"));
            assertEquals(1L, beforeClose.get("observerFailures"));
            assertEquals(1L, beforeClose.get("contextChanges"));
            assertEquals(0L, beforeClose.get("threadChanges"));
            assertEquals(0L, beforeClose.get("tracked"));
            assertEquals(1L, beforeClose.get("active"));

            host.bridge.close();
            assertEquals(0, host.bridge.trackedThreadCounterCount());

            final Map<String, Long> afterClose = host.bridge.snapshot();
            assertEquals(0L, afterClose.get("active"));
            assertEquals(0L, afterClose.get("tracked"));
            for (final String key : new String[] {
                "calls",
                "skippedCalls",
                "elided",
                "passed",
                "passNotSkipped",
                "passContext",
                "passThread",
                "passNoBaseline",
                "passDirty",
                "completions",
                "failures",
                "observerFailures",
                "contextChanges",
                "threadChanges"
            }) {
                assertEquals(beforeClose.get(key), afterClose.get(key), "key " + key + " must survive close()");
            }

            // Repeated close() and snapshot() must be idempotent and never double-count.
            host.bridge.close();
            assertEquals(0, host.bridge.trackedThreadCounterCount());
            assertEquals(afterClose, host.bridge.snapshot());
        }
    }

    @Test
    void exitedThreadCountersArePrunedAndPreservedAfterGcAndConcurrentSnapshots() throws Exception {
        try (var host = new Host()) {
            host.usable();
            final ReferenceQueue<Thread> threadQueue = new ReferenceQueue<>();
            final WeakReference<Thread> weakWorker = runTemporaryRenderThread(host, threadQueue);

            boolean reclaimed = false;
            for (int attempt = 0; attempt < 25; attempt++) {
                System.gc();
                if (threadQueue.remove(50L) == weakWorker || weakWorker.get() == null) {
                    reclaimed = true;
                    break;
                }
            }
            assertTrue(reclaimed, "exited worker thread must be GC-collectable without calling snapshot() or close()");

            // Registering a new thread (the test thread) prunes the dead worker's counter record and
            // retires its counts into retiredStats without losing them.
            assertFalse(host.consult(), "thread switch from exited worker must trigger thread change");
            assertEquals(1, host.bridge.trackedThreadCounterCount());
            host.complete();
            assertTrue(host.consult());

            final Map<String, Long> snap = host.bridge.snapshot();
            assertEquals(4L, snap.get("calls"));
            assertEquals(4L, snap.get("skippedCalls"));
            assertEquals(2L, snap.get("elided"));
            assertEquals(2L, snap.get("passed"));
            assertEquals(1L, snap.get("passNoBaseline"));
            assertEquals(1L, snap.get("passThread"));
            assertEquals(2L, snap.get("completions"));
            assertEquals(1L, snap.get("threadChanges"));
            assertEquals(1L, snap.get("observerFailures"));
        }

        // Multi-threaded active-frame + concurrent snapshot accuracy check.
        try (var host = new Host()) {
            host.skipped.set(false);
            final int workerCount = 4;
            final int iterations = 250;
            final var start = new java.util.concurrent.CountDownLatch(1);
            final var workersDone = new java.util.concurrent.CountDownLatch(workerCount);
            final var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
            final Thread[] workers = new Thread[workerCount];
            for (int i = 0; i < workerCount; i++) {
                workers[i] = new Thread(() -> {
                    try {
                        start.await();
                        for (int iter = 0; iter < iterations; iter++) {
                            assertFalse(host.consult());
                            host.complete();
                            if ((iter & 3) == 0) {
                                host.failed();
                            }
                        }
                    } catch (Throwable problem) {
                        failure.compareAndSet(null, problem);
                    } finally {
                        workersDone.countDown();
                    }
                });
                workers[i].start();
            }
            final Thread reader = new Thread(() -> {
                try {
                    start.await();
                    while (workersDone.getCount() > 0) {
                        final Map<String, Long> s = host.bridge.snapshot();
                        assertEquals(16, s.size());
                    }
                } catch (Throwable problem) {
                    failure.compareAndSet(null, problem);
                }
            });
            reader.start();
            start.countDown();
            for (final Thread worker : workers) {
                worker.join(10_000L);
            }
            reader.join(10_000L);
            assertNull(failure.get());

            final long expectedCalls = (long) workerCount * iterations;
            final long expectedFailures = (long) workerCount * ((iterations + 3) / 4);
            final Map<String, Long> finalSnap = host.bridge.snapshot();
            assertEquals(0, host.bridge.trackedThreadCounterCount(), "exited workers should be retired on snapshot()");
            assertEquals(expectedCalls, finalSnap.get("calls"));
            assertEquals(expectedCalls, finalSnap.get("passed"));
            assertEquals(expectedCalls, finalSnap.get("passNotSkipped"));
            assertEquals(expectedCalls, finalSnap.get("completions"));
            assertEquals(expectedFailures, finalSnap.get("failures"));
            assertEquals(0L, finalSnap.get("skippedCalls"));
            assertEquals(0L, finalSnap.get("elided"));

            host.bridge.close();
            assertEquals(expectedCalls, host.bridge.snapshot().get("calls"));
            assertEquals(expectedFailures, host.bridge.snapshot().get("failures"));
        }
    }
}
