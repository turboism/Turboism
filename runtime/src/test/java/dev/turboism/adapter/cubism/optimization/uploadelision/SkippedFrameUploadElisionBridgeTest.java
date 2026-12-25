package dev.turboism.adapter.cubism.optimization.uploadelision;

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

class SkippedFrameUploadElisionBridgeTest {
    @TempDir
    Path directory;

    /** Real bridge reflection and callbacks against a small loader-isolated JOGL/host stand-in. */
    private final class Host implements AutoCloseable {
        final URLClassLoader loader;
        final Object gl, context, wrapper;
        final SkippedFrameUploadElisionBridge bridge;
        final AtomicBoolean skipped;
        final Object oldSkipped;
        final Object oldEpoch;

        Host() throws Exception {
            this(true);
        }

        Host(final boolean publishSkippedFrame) throws Exception {
            var sources = Map.of(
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
                    "com/jogamp/opengl/GLContext.java", """
                        package com.jogamp.opengl;
                        public class GLContext {
                            public static GLContext current;
                            public static int getCurrentCalls, isCreatedCalls, getHandleCalls;
                            public boolean created = true, shared;
                            public int sharedChecks;
                            public long handle = 1;
                            public static GLContext getCurrent() {
                                getCurrentCalls++;
                                return current;
                            }
                            public boolean isCreated() {
                                isCreatedCalls++;
                                return created;
                            }
                            public boolean isShared() {
                                sharedChecks++;
                                return shared;
                            }
                            public long getHandle() {
                                getHandleCalls++;
                                return handle;
                            }
                        }
                        """,
                    "com/live2d/graphics3d/mesh/a/a.java", """
                        package com.live2d.graphics3d.mesh.a;
                        public class a {
                            public static int nameCalls;
                            public java.nio.IntBuffer i() {
                                nameCalls++;
                                return java.nio.IntBuffer.wrap(new int[] {7});
                            }
                        }
                        """,
                    "com/live2d/graphics3d/mesh/a/b.java", """
                        package com.live2d.graphics3d.mesh.a;
                        public class b extends a {
                            public static int bufferCalls;
                            public java.nio.FloatBuffer b() {
                                bufferCalls++;
                                return java.nio.FloatBuffer.wrap(new float[] {1, 2});
                            }
                        }
                        """,
                    "com/live2d/graphics3d/mesh/a/c.java", """
                        package com.live2d.graphics3d.mesh.a;
                        public class c extends a {
                            public java.nio.IntBuffer i() {
                                nameCalls++;
                                return java.nio.IntBuffer.wrap(new int[] {8});
                            }
                            public java.nio.IntBuffer b() {
                                b.bufferCalls++;
                                return java.nio.IntBuffer.wrap(new int[] {3, 4});
                            }
                        }
                        """,
                    "com/live2d/graphics3d/mesh/a/UnknownWrapper.java", """
                        package com.live2d.graphics3d.mesh.a;
                        public class UnknownWrapper extends a {
                            public java.nio.FloatBuffer b() { return java.nio.FloatBuffer.wrap(new float[] {5, 6}); }
                        }
                        """,
                    "com/live2d/graphics3d/shader/A.java", """
                        package com.live2d.graphics3d.shader;
                        public class A {
                            public static final A a = new A();
                            public static int sizeCalls;
                            public long a(java.nio.Buffer buffer) {
                                sizeCalls++;
                                return buffer.remaining() * 4L;
                            }
                        }
                        """);
            var arguments = new java.util.ArrayList<String>();
            arguments.add("-d");
            arguments.add(directory.toString());
            for (var source : sources.entrySet()) {
                Path path = directory.resolve(source.getKey());
                Files.createDirectories(path.getParent());
                Files.writeString(path, source.getValue());
                arguments.add(path.toString());
            }
            assertEquals(
                    0, ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)));
            loader = new URLClassLoader(new java.net.URL[] {directory.toUri().toURL()}, null);
            gl = loader.loadClass("com.jogamp.opengl.GL").getConstructor().newInstance();
            context = gl.getClass().getField("context").get(gl);
            context.getClass().getField("current").set(null, context);
            wrapper = loader.loadClass("com.live2d.graphics3d.mesh.a.b")
                    .getConstructor()
                    .newInstance();
            skipped = new AtomicBoolean(true);
            oldEpoch = System.getProperties().remove(ModelUpdateSkipBridge.SKIPPED_FRAME_EPOCH_PROPERTY);
            oldSkipped = publishSkippedFrame
                    ? System.getProperties().put(ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY, skipped)
                    : System.getProperties().remove(ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY);
            bridge = new SkippedFrameUploadElisionBridge(loader, true, "com/live2d/graphics3d/shader/A");
            bridge.install();
        }

        AtomicLong publishEpoch(final long initialValue) {
            final AtomicLong epoch = new AtomicLong(initialValue);
            System.getProperties().put(ModelUpdateSkipBridge.SKIPPED_FRAME_EPOCH_PROPERTY, epoch);
            return epoch;
        }

        int contextQueryCount() throws Exception {
            final Class<?> glType = loader.loadClass("com.jogamp.opengl.GL");
            final Class<?> ctxType = loader.loadClass("com.jogamp.opengl.GLContext");
            return glType.getField("getContextCalls").getInt(null)
                    + ctxType.getField("getCurrentCalls").getInt(null)
                    + ctxType.getField("isCreatedCalls").getInt(null)
                    + ctxType.getField("getHandleCalls").getInt(null);
        }

        int wrapperHandleCount() throws Exception {
            return loader.loadClass("com.live2d.graphics3d.mesh.a.a")
                            .getField("nameCalls")
                            .getInt(null)
                    + loader.loadClass("com.live2d.graphics3d.mesh.a.b")
                            .getField("bufferCalls")
                            .getInt(null)
                    + loader.loadClass("com.live2d.graphics3d.shader.A")
                            .getField("sizeCalls")
                            .getInt(null);
        }

        void resetCallCounts() throws Exception {
            loader.loadClass("com.jogamp.opengl.GL").getField("getContextCalls").setInt(null, 0);
            final Class<?> ctxType = loader.loadClass("com.jogamp.opengl.GLContext");
            ctxType.getField("getCurrentCalls").setInt(null, 0);
            ctxType.getField("isCreatedCalls").setInt(null, 0);
            ctxType.getField("getHandleCalls").setInt(null, 0);
            loader.loadClass("com.live2d.graphics3d.mesh.a.a")
                    .getField("nameCalls")
                    .setInt(null, 0);
            loader.loadClass("com.live2d.graphics3d.mesh.a.b")
                    .getField("bufferCalls")
                    .setInt(null, 0);
            loader.loadClass("com.live2d.graphics3d.shader.A")
                    .getField("sizeCalls")
                    .setInt(null, 0);
        }

        @SuppressWarnings("unchecked")
        void setArmed(final boolean value) {
            ((Consumer<Boolean>) System.getProperties().get(SkippedFrameUploadElisionBridge.GATE_PROPERTY))
                    .accept(value);
        }

        void failUpload() {
            ((Runnable) System.getProperties().get(SkippedFrameUploadElisionBridge.FAILURE_PROPERTY)).run();
        }

        @SuppressWarnings("unchecked")
        boolean consult(final Object targetWrapper, final Object targetGl) {
            return ((BiPredicate<Object, Object>)
                            System.getProperties().get(SkippedFrameUploadElisionBridge.PREDICATE_PROPERTY))
                    .test(targetWrapper, targetGl);
        }

        boolean consult(final Object targetGl) {
            return consult(wrapper, targetGl);
        }

        boolean consult() {
            return consult(gl);
        }

        void returned() {
            ((Runnable) System.getProperties().get(SkippedFrameUploadElisionBridge.RETURN_PROPERTY)).run();
        }

        void establish() {
            assertFalse(consult());
            returned();
            SkippedFrameUploadElisionBridge.observeError(gl, 0);
            assertTrue(consult());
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
    void uploadNeedsNativeReturnAndRealCheckAndSilentErrorInvalidatesIt() throws Exception {
        try (var host = new Host()) {
            assertFalse(host.consult());
            SkippedFrameUploadElisionBridge.observeError(host.gl, 0);
            assertFalse(host.consult());
            host.returned();
            assertFalse(host.consult());
            host.returned();
            SkippedFrameUploadElisionBridge.observeError(host.gl, 1282);
            assertFalse(host.consult());
            host.returned();
            SkippedFrameUploadElisionBridge.observeError(host.gl, 0);
            assertTrue(host.consult());
        }
    }

    @Test
    void sameGlWrapperCannotReuseAfterContextGenerationOrRenderBoundaryChanges() throws Exception {
        try (var host = new Host()) {
            host.establish();
            host.context.getClass().getField("handle").setLong(host.context, 2L);
            host.establish(); // Must upload again despite identical GL wrapper/name/content.
            SkippedFrameUploadElisionBridge.invalidateUploads();
            host.establish();
        }
    }

    @Test
    void skippedFrameSlotIsRememberedOnceThePublisherAppears() throws Exception {
        try (var host = new Host(false)) {
            assertFalse(host.consult());
            host.returned();
            SkippedFrameUploadElisionBridge.observeError(host.gl, 0);
            System.getProperties().put(ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY, new AtomicBoolean(true));
            assertFalse(host.consult(), "first skipped consult after late publisher establishes baseline");
            host.returned();
            SkippedFrameUploadElisionBridge.observeError(host.gl, 0);
            assertTrue(host.consult(), "a late publisher must be observed and elide on the next skipped frame");
            System.getProperties().remove(ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY);
            assertTrue(host.consult(), "the resolved slot object is reused instead of re-read per upload");
        }
    }

    @Test
    void activeAndDisarmedFramesShortCircuitWithoutContextOrWrapperHandleCalls() throws Exception {
        try (var host = new Host()) {
            host.skipped.set(false);
            host.resetCallCounts();

            for (int i = 0; i < 16; i++) {
                assertFalse(host.consult());
                host.returned();
                SkippedFrameUploadElisionBridge.observeError(host.gl, 0);
            }

            assertEquals(0, host.contextQueryCount(), "active frames must not invoke GLContext MethodHandles");
            assertEquals(0, host.wrapperHandleCount(), "active frames must not invoke wrapper MethodHandles");
            final Map<String, Long> activeStats = host.bridge.snapshot();
            assertEquals(16L, activeStats.get("calls"));
            assertEquals(16L, activeStats.get("passed"));
            assertEquals(16L, activeStats.get("passGate"));
            assertEquals(0L, activeStats.get("elided"));
            assertEquals(0L, activeStats.get("entries"));
            assertEquals(0L, activeStats.get("snapshotBytes"));
            assertEquals(0L, activeStats.get("snapshotBytesPeak"));
            assertEquals(0L, activeStats.get("nonSkippedClears"));

            // Transition to skipped frames: establish baseline, confirm, and elide.
            host.skipped.set(true);
            host.establish();
            assertEquals(1L, host.bridge.snapshot().get("entries"));

            // Transition back to active frames: clears once, then zero handle calls on subsequent frames.
            host.skipped.set(false);
            host.resetCallCounts();
            assertFalse(host.consult());
            host.returned();
            assertFalse(host.consult());
            host.returned();
            assertEquals(0, host.contextQueryCount(), "skipped->active transition must not invoke GLContext handles");
            assertEquals(0, host.wrapperHandleCount(), "skipped->active transition must not invoke wrapper handles");
            final Map<String, Long> afterReturn = host.bridge.snapshot();
            assertEquals(1L, afterReturn.get("nonSkippedClears"), "clear happens once per skipped->active transition");
            assertEquals(0L, afterReturn.get("entries"));
            assertEquals(0L, afterReturn.get("snapshotBytes"));

            // Disarmed gate while skipped also short-circuits with zero handle calls.
            host.skipped.set(true);
            host.setArmed(false);
            host.resetCallCounts();
            for (int i = 0; i < 4; i++) {
                assertFalse(host.consult());
                host.returned();
            }
            assertEquals(0, host.contextQueryCount(), "disarmed gate must not invoke GLContext MethodHandles");
            assertEquals(0, host.wrapperHandleCount(), "disarmed gate must not invoke wrapper MethodHandles");
        }
    }

    @Test
    void perFrameEpochCachesContextValidationAndRevalidatesOnInvalidationOrChanges() throws Exception {
        try (var host = new Host()) {
            final AtomicLong epoch = host.publishEpoch(1L);
            final Object indexWrapper = host.loader
                    .loadClass("com.live2d.graphics3d.mesh.a.c")
                    .getConstructor()
                    .newInstance();
            host.resetCallCounts();

            // First skipped frame (epoch 1): 1st upload runs 4 GLContext MethodHandles (getContext, getCurrent,
            // isCreated, getHandle); uploadReturned and subsequent uploads in epoch 1 reuse the cached validation.
            assertFalse(host.consult(host.wrapper, host.gl));
            assertEquals(4, host.contextQueryCount(), "first upload in a new epoch runs 4 GLContext queries");
            host.returned();
            assertFalse(host.consult(indexWrapper, host.gl));
            host.returned();
            assertEquals(
                    4,
                    host.contextQueryCount(),
                    "uploadReturned and subsequent uploads in the same epoch reuse cached GLContext validation");

            // Confirm baselines via real GL error check, then advance to epoch 2.
            SkippedFrameUploadElisionBridge.observeError(host.gl, 0);
            host.resetCallCounts();
            epoch.incrementAndGet();

            assertTrue(host.consult(host.wrapper, host.gl), "confirmed FLOAT baseline elides on epoch 2");
            assertEquals(4, host.contextQueryCount(), "new epoch revalidates GLContext once");
            host.returned();
            assertTrue(host.consult(indexWrapper, host.gl), "confirmed INDEX baseline elides on epoch 2");
            host.returned();
            assertTrue(host.consult(host.wrapper, host.gl));
            assertEquals(4, host.contextQueryCount(), "subsequent elided uploads in epoch 2 reuse cached validation");

            // lifecycleNotify invalidates cached epoch and forces revalidation even within the same epoch.
            SkippedFrameUploadElisionBridge.invalidateUploads();
            host.resetCallCounts();
            assertFalse(host.consult(host.wrapper, host.gl), "lifecycle clear drops baselines and revalidates");
            assertEquals(4, host.contextQueryCount(), "lifecycleNotify must force GLContext revalidation");
            host.returned();
            assertEquals(4, host.contextQueryCount(), "post-revalidation uploadReturned reuses cached epoch");

            // exceptionNotify invalidates cached epoch and forces revalidation.
            host.failUpload();
            host.resetCallCounts();
            assertFalse(host.consult(host.wrapper, host.gl));
            assertEquals(4, host.contextQueryCount(), "exceptionNotify must force GLContext revalidation");
            host.returned();

            // Non-zero GL error invalidates cached epoch and forces revalidation.
            SkippedFrameUploadElisionBridge.observeError(host.gl, 1282);
            host.resetCallCounts();
            assertFalse(host.consult(host.wrapper, host.gl));
            assertEquals(4, host.contextQueryCount(), "non-zero GL error must force GLContext revalidation");
            host.returned();

            // Different GL instance within the same epoch forces revalidation and caches for the new GL.
            final Object otherGl = host.gl.getClass().getConstructor().newInstance();
            otherGl.getClass().getField("context").set(otherGl, host.context);
            host.resetCallCounts();
            assertFalse(host.consult(host.wrapper, otherGl));
            assertEquals(4, host.contextQueryCount(), "different GL instance must force GLContext revalidation");
            host.returned();
            assertFalse(host.consult(indexWrapper, otherGl));
            host.returned();
            assertEquals(4, host.contextQueryCount(), "same new GL in the same epoch reuses cached validation");
        }
    }

    @Test
    void uncreatedNoncurrentAndSharedContextsCannotConfirmUploads() throws Exception {
        try (var host = new Host()) {
            host.establish();
            host.context.getClass().getField("created").setBoolean(host.context, false);
            assertFalse(host.consult());
            SkippedFrameUploadElisionBridge.observeError(host.gl, 0);
            host.context.getClass().getField("created").setBoolean(host.context, true);
            host.establish();
            host.context.getClass().getField("current").set(null, null);
            assertFalse(host.consult());
            host.context.getClass().getField("current").set(null, host.context);
            host.establish();
            host.context.getClass().getField("shared").setBoolean(host.context, true);
            assertFalse(host.consult());
            host.returned();
            SkippedFrameUploadElisionBridge.observeError(host.gl, 0);
            assertFalse(host.consult());
        }
    }

    @Test
    void sharedContextIsCachedPerHandleWithoutRepeatedChecksOrLifecycleClears() throws Exception {
        try (var host = new Host()) {
            final var sharedField = host.context.getClass().getField("shared");
            final var sharedChecksField = host.context.getClass().getField("sharedChecks");
            final var handleField = host.context.getClass().getField("handle");
            sharedField.setBoolean(host.context, true);

            for (int i = 0; i < 8; i++) {
                assertFalse(host.consult());
                host.returned();
                SkippedFrameUploadElisionBridge.observeError(host.gl, 0);
            }

            assertEquals(1, sharedChecksField.getInt(host.context), "shared context must be checked once per handle");
            final Map<String, Long> stats = host.bridge.snapshot();
            assertEquals(0L, stats.get("lifecycleClears"), "unestablished shared calls must not churn lifecycleClears");
            assertEquals(0L, stats.get("calls"));

            // Context handle change invalidates the cached handle and checks sharing once again.
            handleField.setLong(host.context, 2L);
            assertFalse(host.consult());
            assertFalse(host.consult());
            assertEquals(2, sharedChecksField.getInt(host.context));
        }
    }

    @Test
    void closedSharedContextBecomesUnreachableWhileBridgeStaysOpen() throws Exception {
        try (var host = new Host()) {
            final ReferenceQueue<Object> queue = new ReferenceQueue<>();
            final WeakReference<Object> closedContext = observeTemporarySharedContext(host, 42L, queue);

            boolean reclaimed = false;
            for (int attempt = 0; attempt < 20; attempt++) {
                System.gc();
                if (queue.remove(50L) == closedContext || closedContext.get() == null) {
                    reclaimed = true;
                    break;
                }
            }
            assertTrue(reclaimed, "closed shared GLContext must become unreachable while the bridge remains open");

            // A new context reusing the same native handle must not falsely hit a stale cache entry.
            final Object recycledGl = host.gl.getClass().getConstructor().newInstance();
            final Object recycledContext =
                    recycledGl.getClass().getField("context").get(recycledGl);
            recycledContext.getClass().getField("shared").setBoolean(recycledContext, true);
            recycledContext.getClass().getField("handle").setLong(recycledContext, 42L);
            recycledContext.getClass().getField("current").set(null, recycledContext);

            assertFalse(host.consult(recycledGl));
            assertEquals(
                    1,
                    recycledContext.getClass().getField("sharedChecks").getInt(recycledContext),
                    "new context reusing a handle after GC must check sharing once");
        }
    }

    @Test
    void liveSharedContextAvoidsRepeatedChecksAfterLifecycleInvalidation() throws Exception {
        try (var host = new Host()) {
            final var sharedField = host.context.getClass().getField("shared");
            final var sharedChecksField = host.context.getClass().getField("sharedChecks");
            sharedField.setBoolean(host.context, true);

            assertFalse(host.consult());
            assertEquals(1, sharedChecksField.getInt(host.context));

            SkippedFrameUploadElisionBridge.invalidateUploads();
            assertFalse(host.consult());
            assertFalse(host.consult());
            assertEquals(
                    1,
                    sharedChecksField.getInt(host.context),
                    "live shared context should still hit WeakHashMap after lifecycle invalidation");
        }
    }

    @Test
    void cachedWrapperResolutionDistinguishesFloatIndexAndUnknownWrappers() throws Exception {
        try (var host = new Host()) {
            final Object indexWrapper = host.loader
                    .loadClass("com.live2d.graphics3d.mesh.a.c")
                    .getConstructor()
                    .newInstance();
            final Object unknownWrapper = host.loader
                    .loadClass("com.live2d.graphics3d.mesh.a.UnknownWrapper")
                    .getConstructor()
                    .newInstance();

            assertFalse(host.consult(host.wrapper, host.gl));
            host.returned();
            assertFalse(host.consult(indexWrapper, host.gl));
            host.returned();
            SkippedFrameUploadElisionBridge.observeError(host.gl, 0);

            assertTrue(host.consult(host.wrapper, host.gl), "FLOAT wrapper should elide after confirmation");
            assertTrue(host.consult(indexWrapper, host.gl), "INDEX wrapper should elide after confirmation");

            final Map<String, Long> beforeUnknown = host.bridge.snapshot();
            assertEquals(2L, beforeUnknown.get("floatCalls"));
            assertEquals(1L, beforeUnknown.get("floatElided"));
            assertEquals(2L, beforeUnknown.get("indexCalls"));
            assertEquals(1L, beforeUnknown.get("indexElided"));
            assertEquals(0L, beforeUnknown.get("observerFailures"));

            // Unknown wrapper fails closed on first and repeated cached lookups.
            assertFalse(host.consult(unknownWrapper, host.gl));
            assertFalse(host.consult(unknownWrapper, host.gl));
            final Map<String, Long> afterUnknown = host.bridge.snapshot();
            assertEquals(2L, afterUnknown.get("observerFailures"));
        }
    }

    @Test
    void closedNonSharedGlAndContextBecomeUnreachableWithoutClearAll() throws Exception {
        try (var host = new Host()) {
            final ReferenceQueue<Object> glQueue = new ReferenceQueue<>();
            final ReferenceQueue<Object> ctxQueue = new ReferenceQueue<>();
            final WeakReference<Object>[] refs = establishTemporaryNonSharedUpload(host, 99L, glQueue, ctxQueue);
            final WeakReference<Object> weakGl = refs[0];
            final WeakReference<Object> weakCtx = refs[1];

            boolean glReclaimed = false;
            boolean ctxReclaimed = false;
            for (int attempt = 0; attempt < 20; attempt++) {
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
            assertTrue(glReclaimed, "closed GL must become unreachable without invalidateUploads() or close()");
            assertTrue(ctxReclaimed, "closed GLContext must become unreachable without invalidateUploads() or close()");
        }
    }

    @SuppressWarnings("unchecked")
    private static WeakReference<Object>[] establishTemporaryNonSharedUpload(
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

        assertFalse(host.consult(temporaryGl));
        host.returned();
        SkippedFrameUploadElisionBridge.observeError(temporaryGl, 0);
        assertTrue(host.consult(temporaryGl));

        // Release the static current-context reference without invalidating or closing the bridge.
        temporaryContext.getClass().getField("current").set(null, host.context);
        return new WeakReference[] {
            new WeakReference<>(temporaryGl, glQueue), new WeakReference<>(temporaryContext, ctxQueue)
        };
    }

    private static WeakReference<Object> observeTemporarySharedContext(
            final Host host, final long handle, final ReferenceQueue<Object> queue) throws Exception {
        final Object temporaryGl = host.gl.getClass().getConstructor().newInstance();
        final Object temporaryContext =
                temporaryGl.getClass().getField("context").get(temporaryGl);
        temporaryContext.getClass().getField("shared").setBoolean(temporaryContext, true);
        temporaryContext.getClass().getField("handle").setLong(temporaryContext, handle);
        temporaryContext.getClass().getField("current").set(null, temporaryContext);

        assertFalse(host.consult(temporaryGl));
        assertFalse(host.consult(temporaryGl));
        assertEquals(1, temporaryContext.getClass().getField("sharedChecks").getInt(temporaryContext));

        // Release the static current-context reference so only the bridge could retain temporaryContext.
        temporaryContext.getClass().getField("current").set(null, host.context);
        return new WeakReference<>(temporaryContext, queue);
    }
}
