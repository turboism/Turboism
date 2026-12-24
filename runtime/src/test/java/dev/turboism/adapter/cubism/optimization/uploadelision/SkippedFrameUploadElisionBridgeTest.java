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
import java.util.function.BiPredicate;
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
        final Object oldSkipped;

        Host() throws Exception {
            this(true);
        }

        Host(final boolean publishSkippedFrame) throws Exception {
            var sources = Map.of(
                    "com/jogamp/opengl/GL.java", """
                        package com.jogamp.opengl;
                        public class GL {
                            public GLContext context = new GLContext();
                            public GLContext getContext() { return context; }
                        }
                        """,
                    "com/jogamp/opengl/GLContext.java", """
                        package com.jogamp.opengl;
                        public class GLContext {
                            public static GLContext current;
                            public boolean created = true, shared;
                            public int sharedChecks;
                            public long handle = 1;
                            public static GLContext getCurrent() { return current; }
                            public boolean isCreated() { return created; }
                            public boolean isShared() {
                                sharedChecks++;
                                return shared;
                            }
                            public long getHandle() { return handle; }
                        }
                        """,
                    "com/live2d/graphics3d/mesh/a/a.java", """
                        package com.live2d.graphics3d.mesh.a;
                        public class a {
                            public java.nio.IntBuffer i() { return java.nio.IntBuffer.wrap(new int[] {7}); }
                        }
                        """,
                    "com/live2d/graphics3d/mesh/a/b.java", """
                        package com.live2d.graphics3d.mesh.a;
                        public class b extends a {
                            public java.nio.FloatBuffer b() { return java.nio.FloatBuffer.wrap(new float[] {1, 2}); }
                        }
                        """,
                    "com/live2d/graphics3d/mesh/a/c.java", """
                        package com.live2d.graphics3d.mesh.a;
                        public class c extends a {
                            public java.nio.IntBuffer i() { return java.nio.IntBuffer.wrap(new int[] {8}); }
                            public java.nio.IntBuffer b() { return java.nio.IntBuffer.wrap(new int[] {3, 4}); }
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
                            public long a(java.nio.Buffer buffer) { return buffer.remaining() * 4L; }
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
            oldSkipped = publishSkippedFrame
                    ? System.getProperties().put(ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY, new AtomicBoolean(true))
                    : System.getProperties().get(ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY);
            bridge = new SkippedFrameUploadElisionBridge(loader, true, "com/live2d/graphics3d/shader/A");
            bridge.install();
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
            assertTrue(host.consult(), "a late publisher must be observed");
            System.getProperties().remove(ModelUpdateSkipBridge.SKIPPED_FRAME_PROPERTY);
            assertTrue(host.consult(), "the resolved slot object is reused instead of re-read per upload");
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
