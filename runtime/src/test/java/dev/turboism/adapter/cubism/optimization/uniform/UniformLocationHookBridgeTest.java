package dev.turboism.adapter.cubism.optimization.uniform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.DeferredGlErrorAccessors;
import dev.turboism.test.ui.SwingUiTest;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@SwingUiTest
class UniformLocationHookBridgeTest {
    public static final class Context {
        boolean shared;
        boolean created = true;
        int sharedReads;
        int createdReads;

        public boolean isShared() {
            sharedReads++;
            return shared;
        }

        public boolean isCreated() {
            createdReads++;
            return created;
        }
    }

    public static final class GL {
        final Context context;
        int error, queries;
        int contextReads;
        RuntimeException queryFailure;

        GL(Context context) {
            this.context = context;
        }

        public Context getContext() {
            contextReads++;
            return context;
        }

        public int glGetError() {
            queries++;
            if (queryFailure != null) throw queryFailure;
            return error;
        }
    }
    /** Stand-in for {@code com.live2d.util.log.a}: singleton field plus static sink. */
    public static final class Logger {
        public static final Logger a = new Logger();
        public final java.util.List<String> messages = new java.util.ArrayList<>();

        public static void b(Logger self, Object message, boolean silent, String tag, int level, Object attachment) {
            self.messages.add((String) message);
        }
    }
    /** Stand-in for the host {@code com.jogamp.opengl.GLException} shape. */
    public static final class GLException extends RuntimeException {
        public GLException(String message) {
            super(message);
        }
    }

    public static final class Frame {
        final GL gl;

        Frame(GL gl) {
            this.gl = gl;
        }

        public GL getGL() {
            return gl;
        }
    }

    private static Object current;
    private static int currentContextReads;

    public static Object currentContext() {
        currentContextReads++;
        return current;
    }

    @BeforeEach
    void optIn() {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        currentContextReads = 0;
    }

    @AfterEach
    void cleanup() {
        System.clearProperty(UniformLocationHookBridge.ENABLE_PROPERTY);
        System.clearProperty(UniformLocationHookBridge.SHADOW_PROPERTY);
        for (String key : UniformLocationHookBridge.slots())
            System.getProperties().remove(key);
        current = null;
        currentContextReads = 0;
    }

    @Test
    void uploadConfirmationObservesOnlyRealErrorsAndInvalidatesAtFrameBoundaries() throws Exception {
        String errorSlot =
                dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionBridge.ERROR_PROPERTY;
        String clearSlot =
                dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionBridge
                        .LIFECYCLE_PROPERTY;
        var checks = new java.util.ArrayList<Integer>();
        var clears = new java.util.concurrent.atomic.AtomicInteger();
        System.getProperties()
                .put(errorSlot, (java.util.function.BiConsumer<Object, Integer>) (gl, error) -> checks.add(error));
        System.getProperties().put(clearSlot, (Runnable) clears::incrementAndGet);
        try (var bridge = bridge()) {
            Context context = new Context();
            GL gl = new GL(context);
            current = context;
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            assertTrue(clears.get() > 0);
            bridge.error(gl, 0);
            assertEquals(java.util.List.of(0), checks);
            bridge.syntheticError(gl, 0);
            assertEquals(java.util.List.of(0), checks, "a removed query cannot confirm GPU content");
            int beforeEnd = clears.get();
            bridge.end(scope);
            assertTrue(clears.get() > beforeEnd);
        } finally {
            System.getProperties().remove(errorSlot);
            System.getProperties().remove(clearSlot);
        }
    }

    @Test
    void deferredCheckpointsDoNotConfirmUploadsUntilTheRealFrameEndQuery() throws Exception {
        String errorSlot =
                dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionBridge.ERROR_PROPERTY;
        var checks = new java.util.ArrayList<Integer>();
        System.getProperties()
                .put(errorSlot, (java.util.function.BiConsumer<Object, Integer>) (gl, error) -> checks.add(error));
        try (var bridge = deferredBridge()) {
            Context context = new Context();
            GL gl = new GL(context);
            current = context;
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            assertEquals(0, bridge.deferQuery(gl, "upload", false));
            bridge.error(gl, 0);
            assertTrue(checks.isEmpty());
            assertEquals(0, gl.queries);
            bridge.end(scope);
            assertEquals(java.util.List.of(0), checks);
            assertEquals(1, gl.queries, "the existing deferred query runs once; no added query");
        } finally {
            System.getProperties().remove(errorSlot);
        }
    }

    private UniformLocationHookBridge bridge() throws Exception {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        return new UniformLocationHookBridge(
                lookup.findVirtual(Frame.class, "getGL", MethodType.methodType(GL.class))
                        .asType(MethodType.methodType(Object.class, Object.class)),
                lookup.findVirtual(GL.class, "getContext", MethodType.methodType(Context.class))
                        .asType(MethodType.methodType(Object.class, Object.class)),
                lookup.findStatic(getClass(), "currentContext", MethodType.methodType(Object.class)),
                lookup.findVirtual(Context.class, "isShared", MethodType.methodType(boolean.class))
                        .asType(MethodType.methodType(boolean.class, Object.class)),
                lookup.findVirtual(Context.class, "isCreated", MethodType.methodType(boolean.class))
                        .asType(MethodType.methodType(boolean.class, Object.class)));
    }

    private UniformLocationHookBridge deferredBridge() throws Exception {
        return deferredBridge(true);
    }

    private UniformLocationHookBridge deferredBridge(boolean coverage) throws Exception {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        MethodHandles.Lookup own = MethodHandles.lookup();
        var deferred = new DeferredGlErrorAccessors(
                lookup.findVirtual(GL.class, "glGetError", MethodType.methodType(int.class))
                        .asType(MethodType.methodType(int.class, Object.class)),
                Logger.a,
                lookup.findStatic(
                                Logger.class,
                                "b",
                                MethodType.methodType(
                                        void.class,
                                        Logger.class,
                                        Object.class,
                                        boolean.class,
                                        String.class,
                                        int.class,
                                        Object.class))
                        .asType(MethodType.methodType(
                                void.class,
                                Object.class,
                                Object.class,
                                boolean.class,
                                String.class,
                                int.class,
                                Object.class)),
                lookup.findConstructor(GLException.class, MethodType.methodType(void.class, String.class)));
        UniformLocationHookBridge bridge = new UniformLocationHookBridge(
                own.findVirtual(Frame.class, "getGL", MethodType.methodType(GL.class))
                        .asType(MethodType.methodType(Object.class, Object.class)),
                own.findVirtual(GL.class, "getContext", MethodType.methodType(Context.class))
                        .asType(MethodType.methodType(Object.class, Object.class)),
                own.findStatic(getClass(), "currentContext", MethodType.methodType(Object.class)),
                own.findVirtual(Context.class, "isShared", MethodType.methodType(boolean.class))
                        .asType(MethodType.methodType(boolean.class, Object.class)),
                own.findVirtual(Context.class, "isCreated", MethodType.methodType(boolean.class))
                        .asType(MethodType.methodType(boolean.class, Object.class)),
                deferred);
        if (coverage) bridge.confirmMutationCoverage();
        return bridge;
    }

    @Test
    void installsTypedSlotsAndPreservesOtherOwnersOnClose() throws Throwable {
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.install();
            for (String key : UniformLocationHookBridge.slots())
                assertTrue(System.getProperties().containsKey(key));
            Object replacement = new Object();
            System.getProperties().put(UniformLocationCallSiteTransformer.RECORD_PROPERTY, replacement);
            bridge.close();
            assertSame(replacement, System.getProperties().get(UniformLocationCallSiteTransformer.RECORD_PROPERTY));
            assertFalse(System.getProperties().containsKey(UniformLocationCallSiteTransformer.LOOKUP_PROPERTY));
        }
    }

    @Test
    void refusesCollisionWithoutPartialPublication() throws Exception {
        Object occupied = new Object();
        System.getProperties().put(UniformLocationHookBridge.ERROR_PROPERTY, occupied);
        try (UniformLocationHookBridge bridge = bridge()) {
            assertThrows(IllegalStateException.class, bridge::install);
            assertFalse(System.getProperties().containsKey(UniformLocationCallSiteTransformer.LOOKUP_PROPERTY));
            assertSame(occupied, System.getProperties().get(UniformLocationHookBridge.ERROR_PROPERTY));
        }
    }

    @Test
    void cachesOnlyEnabledOwnedUnsharedFrame() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "false");
        Context context = new Context();
        GL gl = new GL(context);
        Frame frame = new Frame(gl);
        current = context;
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.install();
            long scope = bridge.begin(frame);
            bridge.record(gl, 7, "color", 21);
            bridge.error(gl, 0);
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "color"));
            bridge.end(scope);
            System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
            UniformLocationHookBridge.refreshEnabled();
            scope = bridge.begin(frame);
            bridge.record(gl, 7, "color", 21);
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "color"));
            bridge.error(gl, 0);
            MethodHandle lookup =
                    (MethodHandle) System.getProperties().get(UniformLocationCallSiteTransformer.LOOKUP_PROPERTY);
            assertEquals(21, (int) lookup.invokeExact((Object) gl, 7, "color"));
            bridge.end(scope);
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "color"));
        }
    }

    @Test
    void absentPreferenceDefaultsOnAndExplicitFalseRemainsNative() throws Exception {
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 8);
            bridge.error(gl, 0);
            assertEquals(8, bridge.lookup(gl, 7, "x"));
            bridge.end(scope);
            System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "false");
            UniformLocationHookBridge.refreshEnabled();
            scope = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 9);
            bridge.error(gl, 0);
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
            bridge.end(scope);
        }
    }

    @Test
    void completeMutationCoverageAvoidsRepeatedAllocatingShareLookups() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        context.shared = true;
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 8);
            bridge.error(gl, 0);
            int contextReadsBefore = gl.contextReads;
            int currentReadsBefore = currentContextReads;
            int createdReadsBefore = context.createdReads;
            int sharedReadsBefore = context.sharedReads;
            for (int i = 0; i < 100; i++) {
                assertEquals(8, bridge.lookup(gl, 7, "x"));
                bridge.record(gl, 7, "y", 9);
            }
            assertEquals(
                    contextReadsBefore,
                    gl.contextReads,
                    "hot-path lookup/record must reuse frame-entry context without calling glToContext");
            assertEquals(
                    currentReadsBefore,
                    currentContextReads,
                    "hot-path lookup/record must reuse frame-entry context without calling currentContext");
            assertEquals(
                    createdReadsBefore,
                    context.createdReads,
                    "hot-path lookup/record must reuse frame-entry context without calling contextCreated");
            assertEquals(
                    1,
                    context.sharedReads,
                    "share state is diagnostic at entry; complete mutation coverage already admits either state");
            assertEquals(sharedReadsBefore, context.sharedReads);

            // A foreign GL instance mid-frame must immediately invalidate and fall back to MISS.
            assertEquals(
                    Integer.MIN_VALUE,
                    bridge.lookup(new GL(context), 7, "x"),
                    "foreign GL instance must immediately invalidate the active frame");
            assertEquals(
                    Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"), "invalidated frame must stay native until frame end");
            bridge.end(scope);

            // Frame boundaries (begin/end) must still reject uncreated or switched contexts and block retention.
            scope = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 8);
            bridge.deferQuery(gl, "draw", false);
            context.created = false;
            bridge.end(scope);

            long rejectedScope = bridge.begin(new Frame(gl));
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"), "uncreated context must be rejected at begin()");
            bridge.end(rejectedScope);

            context.created = true;
            scope = bridge.begin(new Frame(gl));
            assertEquals(
                    Integer.MIN_VALUE,
                    bridge.lookup(gl, 7, "x"),
                    "uncreated context at previous end() must block cross-frame retention");
            bridge.record(gl, 7, "x", 12);
            bridge.deferQuery(gl, "draw", false);
            current = new Context();
            bridge.end(scope);

            current = context;
            scope = bridge.begin(new Frame(gl));
            assertEquals(
                    Integer.MIN_VALUE,
                    bridge.lookup(gl, 7, "x"),
                    "switched currentContext at previous end() must block cross-frame retention");
            bridge.end(scope);
        }
    }

    @Test
    void frameScopedCountersMatchTotalsAcrossFastPathFallbackAndInvalidation() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.install();
            // Out-of-frame fallback calls update AtomicLongs directly.
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
            bridge.record(gl, 7, "x", 8);
            assertEquals(1L, bridge.statistics().get("queries"));
            assertEquals(0L, bridge.statistics().get("hits"));
            assertEquals(1L, bridge.statistics().get("nativeResults"));

            // Active frame fast path accumulates non-atomically and exposes exact counts mid-frame and after end().
            long scope = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 8);
            bridge.error(gl, 0);
            assertEquals(8, bridge.lookup(gl, 7, "x"));
            assertEquals(8, bridge.lookup(gl, 7, "x"));
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "miss"));
            assertEquals(4L, bridge.statistics().get("queries"));
            assertEquals(2L, bridge.statistics().get("hits"));
            assertEquals(2L, bridge.statistics().get("nativeResults"));
            bridge.end(scope);

            assertEquals(4L, bridge.statistics().get("queries"));
            assertEquals(2L, bridge.statistics().get("hits"));
            assertEquals(2L, bridge.statistics().get("nativeResults"));

            // Mid-frame invalidation flushes frame counters without double counting on end().
            scope = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 8);
            bridge.error(gl, 0);
            assertEquals(8, bridge.lookup(gl, 7, "x"));
            bridge.invalidate();
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
            bridge.end(scope);

            assertEquals(6L, bridge.statistics().get("queries"));
            assertEquals(3L, bridge.statistics().get("hits"));
            assertEquals(3L, bridge.statistics().get("nativeResults"));
        }
    }

    @Test
    void rejectsSharedUncreatedAndNoncurrentContexts() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        GL gl = new GL(context);
        Frame frame = new Frame(gl);
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.install();
            for (int mode = 0; mode < 3; mode++) {
                context.shared = mode == 0;
                context.created = mode != 1;
                current = mode == 2 ? new Context() : context;
                long scope = bridge.begin(frame);
                bridge.record(gl, 7, "x", 8);
                bridge.error(gl, 0);
                assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
                bridge.end(scope);
            }
            assertEquals(3L, bridge.statistics().get("rejectedFrames"));
        }
    }

    @Test
    void mutationAndWrongContextErrorCannotLeaveStaleCache() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 8);
            bridge.error(gl, 0);
            bridge.invalidate();
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
            bridge.end(scope);
            scope = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 8);
            bridge.error(new GL(new Context()), 0);
            bridge.error(gl, 0);
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
            bridge.end(scope);
        }
    }

    @Test
    void shadowRetainsNativeQueryAndRetiresOnMismatch() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        System.setProperty(UniformLocationHookBridge.SHADOW_PROPERTY, "true");
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 8);
            bridge.error(gl, 0);
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
            bridge.record(gl, 7, "x", 8);
            bridge.error(gl, 0);
            assertEquals(1L, bridge.statistics().get("shadowQueries"));
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
            bridge.record(gl, 7, "x", 99);
            assertEquals(1L, bridge.statistics().get("shadowMismatches"));
            assertEquals(0L, bridge.statistics().get("active"));
            bridge.end(scope);
            assertEquals(0L, bridge.begin(new Frame(gl)));
        }
    }

    @Test
    void sharedReuseRequiresCoverageAndWaitsForEveryMutation() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        context.shared = true;
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.confirmMutationCoverage();
            bridge.install();
            long frame = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 8);
            bridge.error(gl, 0);
            assertEquals(8, bridge.lookup(gl, 7, "x"));
            long first = bridge.beginMutation(), second = bridge.beginMutation();
            assertTrue(first != 0L && second != 0L && first != second);
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
            bridge.end(frame);
            bridge.endMutation(first);
            frame = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 99);
            bridge.error(gl, 0);
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
            bridge.endMutation(second);
            bridge.record(gl, 7, "x", 99);
            bridge.error(gl, 0);
            assertEquals(
                    Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"), "retired frame cannot revive after writers finish");
            bridge.end(frame);
            frame = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 99);
            bridge.error(gl, 0);
            assertEquals(99, bridge.lookup(gl, 7, "x"));
            bridge.end(frame);
            assertEquals(0L, bridge.statistics().get("mutationsInFlight"));
        }
    }

    @Test
    void concurrentWriterBlocksNewFrameAndCannotPublishLateNativeResult() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        context.shared = true;
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.confirmMutationCoverage();
            bridge.install();
            long frame = bridge.begin(new Frame(gl));
            java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch finish = new java.util.concurrent.CountDownLatch(1);
            Thread writer = new Thread(() -> {
                long mutation = bridge.beginMutation();
                started.countDown();
                try {
                    finish.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } finally {
                    bridge.endMutation(mutation);
                }
            });
            writer.start();
            try {
                assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
                bridge.record(gl, 7, "x", 8);
                bridge.error(gl, 0);
                assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
                bridge.end(frame);
                frame = bridge.begin(new Frame(gl));
                bridge.record(gl, 7, "x", 8);
                bridge.error(gl, 0);
                assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"));
                bridge.end(frame);
            } finally {
                finish.countDown();
                writer.join(5000);
            }
            assertFalse(writer.isAlive());
            assertEquals(0L, bridge.statistics().get("mutationsInFlight"));
            frame = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 11);
            bridge.error(gl, 0);
            assertEquals(11, bridge.lookup(gl, 7, "x"));
            bridge.end(frame);
        }
    }

    @Test
    void duplicateMutationExitRetiresReuseRatherThanUnderflowing() throws Exception {
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.confirmMutationCoverage();
            bridge.install();
            long mutation = bridge.beginMutation();
            bridge.endMutation(mutation);
            bridge.endMutation(mutation);
            assertEquals(0L, bridge.statistics().get("active"));
            assertEquals(0L, bridge.statistics().get("mutationsInFlight"));
        }
    }

    @Test
    void contextAccessorFailureDisablesReuseAndReturnsMiss() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.install();
            bridge.begin(new Object());
            assertEquals(Integer.MIN_VALUE, bridge.lookup(new Object(), 7, "x"));
            assertTrue(bridge.statistics().get("failures") > 0L);
        }
    }
    /**
     * Deferred mode: an in-frame checkpoint returns a synthetic GL_NO_ERROR
     * without a native query, but that synthetic zero must NOT confirm pending
     * locations mid-frame — a merely recorded -1 could otherwise become
     * hittable on nothing but a constant return. Only the real frame-end
     * query returning GL_NO_ERROR confirms the frame's pending entries, and
     * confirmed entries persist into the next frame.
     */
    @Test
    void deferredCheckpointDefersAndFrameEndConfirmsPending() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "x", 8);
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"), "pending before the deferred checkpoint");
            assertEquals(0, bridge.deferQuery(gl, "shader/A.a", true));
            bridge.error(gl, 0); // the checkpoint's emitted synthetic zero
            assertEquals(
                    Integer.MIN_VALUE,
                    bridge.lookup(gl, 7, "x"),
                    "a synthetic zero must not confirm pending within the frame");
            assertEquals(0, gl.queries, "no native glGetError inside the frame");
            bridge.end(scope);
            assertEquals(1, gl.queries, "the frame boundary performs one real query");
            assertNull(bridge.consumeReport());
            assertEquals(1L, bridge.statistics().get("deferredFrames"));
            assertEquals(1L, bridge.statistics().get("deferredChecks"));
            // The clean frame-end query confirmed the pending entry: the next
            // frame serves it from the retained cache without a native lookup.
            scope = bridge.begin(new Frame(gl));
            assertEquals(8, bridge.lookup(gl, 7, "x"), "a frame-end-confirmed entry is hittable in the next frame");
            bridge.end(scope);
        }
    }

    @Test
    void deferredNegativeLocationWaitsForBoundaryAndMutationClearsBetweenFrames() throws Exception {
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            bridge.record(gl, 7, "missing", -1);
            bridge.error(gl, bridge.deferQuery(gl, "draw", true));
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "missing"));
            bridge.end(scope);
            scope = bridge.begin(new Frame(gl));
            assertEquals(-1, bridge.lookup(gl, 7, "missing"));
            bridge.record(gl, 7, "new", 9);
            bridge.error(gl, 0);
            assertEquals(
                    Integer.MIN_VALUE,
                    bridge.lookup(gl, 7, "new"),
                    "deferred mode never confirms new entries within a frame");
            bridge.deferQuery(gl, "draw", true);
            bridge.end(scope);
            long mutation = bridge.beginMutation();
            bridge.endMutation(mutation);
            scope = bridge.begin(new Frame(gl));
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "missing"));
            bridge.end(scope);
        }
    }

    @Test
    void deferredCarryOverRequiresCoverageAndCleanUnchangedContext() throws Exception {
        for (int condition = 0; condition < 6; condition++) {
            Context context = new Context();
            GL gl = new GL(context);
            current = context;
            try (UniformLocationHookBridge bridge = deferredBridge(condition != 0)) {
                bridge.install();
                long scope = bridge.begin(new Frame(gl));
                bridge.record(gl, 7, "x", 8);
                bridge.deferQuery(gl, "draw", false);
                if (condition == 1) gl.error = 1282;
                if (condition == 2) current = new Context();
                if (condition == 3) context.created = false;
                bridge.end(scope);
                current = context;
                context.created = true;
                if (condition == 4) bridge.error(gl, 1282); // between frames
                if (condition == 5) {
                    Context replacement = new Context();
                    gl = new GL(replacement);
                    current = replacement;
                }
                scope = bridge.begin(new Frame(gl));
                assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "x"), "invalid carry-over condition=" + condition);
                bridge.end(scope);
            }
        }
    }

    @Test
    void deferredHitRateHasOneColdFrameAndNoSpeculativeSameFrameHits() throws Exception {
        // Three frames, four names used eight times per frame: 96 lookups.
        // Ordinary per-frame confirmation: 84 hits. Deferred boundary-only
        // confirmation: 0/32/32 = 64 hits; the cold frame stays entirely native.
        assertEquals(84L, hitRateWorkload(false));
        assertEquals(64L, hitRateWorkload(true));
    }

    private long hitRateWorkload(boolean deferred) throws Exception {
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferred ? deferredBridge() : bridge()) {
            bridge.install();
            for (int frame = 0; frame < 3; frame++) {
                long scope = bridge.begin(new Frame(gl));
                for (int repeat = 0; repeat < 8; repeat++) {
                    for (int name = 0; name < 4; name++) {
                        if (bridge.lookup(gl, 7, "u" + name) == Integer.MIN_VALUE) {
                            bridge.record(gl, 7, "u" + name, name);
                        }
                        bridge.error(gl, deferred ? bridge.deferQuery(gl, "draw", true) : 0);
                    }
                }
                bridge.end(scope);
            }
            assertEquals(96L, bridge.statistics().get("queries"));
            return bridge.statistics().get("hits");
        }
    }

    /**
     * The real frame-end query throwing must not be swallowed: the original
     * throwable is armed for the frame-exit consult, the cache is retired,
     * and the same throwable instance is what the host path would rethrow.
     */
    @Test
    void frameEndQueryThrowableIsArmedForRethrow() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            assertEquals(0, bridge.deferQuery(gl, "shader/A.a", true));
            final RuntimeException nativeFailure = new RuntimeException("driver lost");
            gl.queryFailure = nativeFailure;
            bridge.end(scope);
            assertEquals(1, gl.queries, "the frame-end real query ran exactly once");
            assertSame(
                    nativeFailure,
                    bridge.consumeReport(),
                    "the original frame-end throwable is armed for the emitted rethrow");
            assertNull(bridge.consumeReport(), "the armed report is consumed once");
            assertEquals(1L, bridge.statistics().get("deferredThrows"));
            assertEquals(0L, bridge.statistics().get("active"), "a failed real query retires the bridge fail-closed");
        }
    }
    /**
     * A nonzero frame-end result invalidates the pending entries (never
     * confirmed), logs through the host logger shape and arms the host
     * GLException when the first deferred checkpoint was throwing (z=true).
     */
    @Test
    void deferredErrorInvalidatesPendingLogsAndArmsThrow() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Logger.a.messages.clear();
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            assertEquals(0, bridge.deferQuery(gl, "shader/A.a", true));
            bridge.error(gl, 0);
            bridge.record(gl, 7, "x", 8);
            gl.error = 1280;
            bridge.end(scope);
            assertEquals(1, gl.queries);
            assertEquals(1, Logger.a.messages.size());
            assertTrue(Logger.a.messages.get(0).contains("GL_INVALID_ENUM"));
            Throwable armed = (Throwable) bridge.consumeReport();
            assertInstanceOf(GLException.class, armed);
            assertTrue(armed.getMessage().contains("shader/A.a: glError GL_INVALID_ENUM"));
            assertNull(bridge.consumeReport(), "the armed report is consumed once");
            scope = bridge.begin(new Frame(gl));
            assertEquals(
                    Integer.MIN_VALUE,
                    bridge.lookup(gl, 7, "x"),
                    "an erroneous frame never confirms its pending locations");
            bridge.end(scope);
            assertEquals(1L, bridge.statistics().get("deferredErrors"));
            assertEquals(1L, bridge.statistics().get("deferredThrows"));
            assertEquals(1L, bridge.statistics().get("glErrors"));
        }
    }
    /** A first deferred checkpoint with z=false keeps host semantics: log only. */
    @Test
    void deferredNonThrowingCheckpointLogsWithoutArming() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Logger.a.messages.clear();
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            assertEquals(0, bridge.deferQuery(gl, "texture", false));
            bridge.error(gl, 0);
            gl.error = 1285;
            bridge.end(scope);
            assertEquals(1, Logger.a.messages.size());
            assertTrue(Logger.a.messages.get(0).contains("GL_OUT_OF_MEMORY"));
            assertNull(bridge.consumeReport(), "z=false reports by log only");
            assertEquals(0L, bridge.statistics().get("deferredThrows"));
        }
    }
    /** Unmapped codes arm IllegalStateException without logging — the host default branch. */
    @Test
    void deferredUnknownErrorArmsIllegalStateWithoutLogging() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Logger.a.messages.clear();
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            assertEquals(0, bridge.deferQuery(gl, "shader/A.a", false));
            bridge.error(gl, 0);
            gl.error = 1283;
            bridge.end(scope);
            assertTrue(Logger.a.messages.isEmpty(), "unknown codes throw before logging");
            Throwable armed = (Throwable) bridge.consumeReport();
            assertInstanceOf(IllegalStateException.class, armed);
            assertEquals("Not impl : 1283", armed.getMessage());
        }
    }
    /**
     * Outside an owned frame — and for a foreign GL — the checkpoint returns
     * {@link UniformLocationHookBridge#DEFERRED_FALLBACK} so the emitted code
     * runs the real {@code glGetError} inline exactly once; the callback itself
     * never performs a second native query and never swallows its exception.
     */
    @Test
    void outOfFrameAndForeignGlDeferQueryRunsRealQuery() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        GL foreign = new GL(context);
        foreign.error = 1281;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            assertEquals(
                    UniformLocationHookBridge.DEFERRED_FALLBACK,
                    bridge.deferQuery(gl, "outside", true),
                    "no frame: the emitted code runs the real glGetError inline");
            assertEquals(0, gl.queries, "the fallback never queries through the bridge");
            long scope = bridge.begin(new Frame(gl));
            assertEquals(
                    UniformLocationHookBridge.DEFERRED_FALLBACK,
                    bridge.deferQuery(foreign, "foreign", true),
                    "a non-frame GL keeps the real query inside a frame");
            assertEquals(0, foreign.queries);
            bridge.end(scope);
            assertEquals(0, gl.queries, "no deferred checkpoint ran — no frame-end query");
            assertTrue(bridge.statistics().get("deferredFallbacks") >= 2L);
        }
    }
    /**
     * Without resolved deferred accessors the checkpoint signals the emitted
     * fallback — returning the sentinel rather than fabricating a result.
     */
    @Test
    void deferQueryWithoutAccessorsSignalsFallback() throws Throwable {
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = bridge()) {
            bridge.install();
            assertEquals(UniformLocationHookBridge.DEFERRED_FALLBACK, bridge.deferQuery(gl, "ctx", true));
            long scope = bridge.begin(new Frame(gl));
            assertEquals(UniformLocationHookBridge.DEFERRED_FALLBACK, bridge.deferQuery(gl, "ctx", true));
            bridge.end(scope);
            assertEquals(0, gl.queries, "no accessor means nothing may fabricate a result");
            assertTrue(bridge.statistics().get("deferredFallbacks") >= 2L);
        }
    }
    /** An armed report left by an aborted frame is disarmed by the next frame entry. */
    @Test
    void abortedFrameReportIsDisarmedAtNextBegin() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            bridge.deferQuery(gl, "shader/A.a", true);
            bridge.error(gl, 0);
            gl.error = 1286;
            bridge.end(scope); // arms a throw the RETURN consult never consumed
            long next = bridge.begin(new Frame(gl));
            assertNull(bridge.consumeReport(), "the previous frame's armed report must not surface in the next frame");
            gl.error = 0;
            bridge.end(next);
        }
    }

    @Test
    void uploadConfirmationWorksWhenUniformLocationCacheDisabled() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "false");
        String errorSlot =
                dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionBridge.ERROR_PROPERTY;
        var checks = new java.util.ArrayList<Integer>();
        System.getProperties()
                .put(errorSlot, (java.util.function.BiConsumer<Object, Integer>) (gl, error) -> checks.add(error));
        try (var bridge = bridge()) {
            Context context = new Context();
            GL gl = new GL(context);
            current = context;
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            assertTrue(scope != 0L, "frame opens even when uniform location caching is disabled");
            bridge.error(gl, 0);
            assertEquals(
                    java.util.List.of(0),
                    checks,
                    "valid context error(gl, 0) observes upload elision even if uniform cache disabled");
            bridge.end(scope);
        } finally {
            System.getProperties().remove(errorSlot);
        }
    }

    @Test
    void deferQueryFallsBackAfterInvalidateOrErrorInSameFrame() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            assertEquals(0, bridge.deferQuery(gl, "before-invalidate", false));
            bridge.invalidate();
            assertEquals(
                    UniformLocationHookBridge.DEFERRED_FALLBACK,
                    bridge.deferQuery(gl, "draw", true),
                    "deferQuery falls back to DEFERRED_FALLBACK after invalidate() in the same frame");
            bridge.end(scope);
        }
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            long scope = bridge.begin(new Frame(gl));
            assertEquals(0, bridge.deferQuery(gl, "before-error", false));
            bridge.error(gl, 1282);
            assertEquals(
                    UniformLocationHookBridge.DEFERRED_FALLBACK,
                    bridge.deferQuery(gl, "draw", true),
                    "deferQuery falls back to DEFERRED_FALLBACK after error(gl, 1282) in the same frame");
            bridge.end(scope);
        }
    }

    @Test
    void concurrentAndNestedBeginPreserveActiveDeferredFrameAndIsolateReportsPerThread() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        GL gl = new GL(context);
        GL alternateGl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            @SuppressWarnings("unchecked")
            var activeSlot = (java.util.concurrent.atomic.AtomicReference<Object[]>)
                    System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);
            assertNotNull(activeSlot);
            assertNull(activeSlot.get());

            long scope = bridge.begin(new Frame(gl));
            assertTrue(scope != 0L);
            assertEquals(0, bridge.deferQuery(gl, "draw-1", true));
            Object[] state = activeSlot.get();
            assertNotNull(state);
            assertEquals(3, state.length);
            assertSame(Thread.currentThread(), state[0]);
            assertSame(gl, state[1]);
            assertEquals(Boolean.TRUE, state[2]);

            // Alternate GL on the owning thread falls back without disturbing the active state.
            assertEquals(
                    UniformLocationHookBridge.DEFERRED_FALLBACK,
                    bridge.deferQuery(alternateGl, "alt", true),
                    "alternate GL must fall back to real glGetError");
            assertSame(state, activeSlot.get());

            // Nested begin() on the owning thread returns 0L and preserves active frame state.
            assertEquals(0L, bridge.begin(new Frame(gl)));
            assertSame(state, activeSlot.get(), "nested begin() must preserve deferredActive");
            assertEquals(0, bridge.deferQuery(gl, "draw-2", true), "active frame must remain valid after nested begin");
            Object[] stateAfterDraw2 = activeSlot.get();
            assertNotNull(stateAfterDraw2);

            // Concurrent begin() on another thread returns 0L and preserves active frame state.
            var concurrentToken = new java.util.concurrent.atomic.AtomicLong(-1L);
            Thread other = new Thread(() -> concurrentToken.set(bridge.begin(new Frame(alternateGl))));
            other.start();
            other.join(5_000L);
            assertEquals(0L, concurrentToken.get(), "concurrent begin() must return 0L");
            assertSame(stateAfterDraw2, activeSlot.get(), "concurrent begin() must preserve deferredActive");
            assertEquals(
                    0, bridge.deferQuery(gl, "draw-3", true), "active frame must remain valid after concurrent begin");

            // End frame with a GL error to arm a report for the owning thread.
            gl.error = 1282;
            bridge.end(scope);
            assertNull(activeSlot.get(), "end() must clear deferredActive");

            // Another thread entering begin() and calling consumeReport() must not clear or steal this thread's report.
            var otherConsumed = new java.util.concurrent.atomic.AtomicReference<Object>("sentinel");
            var otherOpened = new java.util.concurrent.atomic.AtomicLong();
            Thread worker = new Thread(() -> {
                long workerScope = bridge.begin(new Frame(alternateGl));
                otherOpened.set(workerScope);
                otherConsumed.set(bridge.consumeReport());
                bridge.end(workerScope);
            });
            worker.start();
            worker.join(5_000L);
            assertTrue(otherOpened.get() != 0L, "other thread should open a new frame once outer scope ended");
            assertNull(otherConsumed.get(), "other thread must not consume owning thread's armed report");

            Object armed = bridge.consumeReport();
            assertNotNull(armed, "owning thread's armed report must remain intact after another thread's begin()");
            assertNull(bridge.consumeReport(), "consumeReport() must clear the calling thread's report once read");
        }
    }

    @Test
    void deferredNonThrowingThenThrowingCheckpointPromotesThrowStateAndContext() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Logger.a.messages.clear();
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            @SuppressWarnings("unchecked")
            var activeSlot = (java.util.concurrent.atomic.AtomicReference<Object[]>)
                    System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);
            long scope = bridge.begin(new Frame(gl));
            assertEquals(0, bridge.deferQuery(gl, "texture-upload", false));
            Object[] beforePromotion = activeSlot.get();
            assertNotNull(beforePromotion);
            assertEquals(3, beforePromotion.length);
            assertSame(Thread.currentThread(), beforePromotion[0]);
            assertSame(gl, beforePromotion[1]);
            assertNull(beforePromotion[2], "non-throwing first checkpoint must leave throwArmed null");

            assertEquals(0, bridge.deferQuery(gl, "shader-draw", true));
            Object[] afterPromotion = activeSlot.get();
            assertNotNull(afterPromotion);
            assertEquals(3, afterPromotion.length);
            assertEquals(Boolean.TRUE, afterPromotion[2], "throwing checkpoint must promote throwArmed to TRUE");

            gl.error = 1282;
            bridge.end(scope);
            assertEquals(1, Logger.a.messages.size());
            assertTrue(Logger.a.messages.get(0).contains("shader-draw: glError GL_INVALID_OPERATION"));
            Throwable armed = (Throwable) bridge.consumeReport();
            assertInstanceOf(GLException.class, armed);
            assertTrue(armed.getMessage().contains("shader-draw: glError GL_INVALID_OPERATION"));
            assertEquals(1L, bridge.statistics().get("deferredThrows"));
        }
    }

    @Test
    void deferredThrowingThenNonThrowingCheckpointDoesNotDowngradeThrowState() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Logger.a.messages.clear();
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            @SuppressWarnings("unchecked")
            var activeSlot = (java.util.concurrent.atomic.AtomicReference<Object[]>)
                    System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);
            long scope = bridge.begin(new Frame(gl));
            assertEquals(0, bridge.deferQuery(gl, "shader-draw", true));
            assertEquals(Boolean.TRUE, activeSlot.get()[2]);

            assertEquals(0, bridge.deferQuery(gl, "texture-upload", false));
            assertEquals(
                    Boolean.TRUE, activeSlot.get()[2], "subsequent non-throwing checkpoint must not clear throwArmed");

            gl.error = 1280;
            bridge.end(scope);
            assertEquals(1, Logger.a.messages.size());
            assertTrue(Logger.a.messages.get(0).contains("shader-draw: glError GL_INVALID_ENUM"));
            Throwable armed = (Throwable) bridge.consumeReport();
            assertInstanceOf(GLException.class, armed);
            assertTrue(armed.getMessage().contains("shader-draw: glError GL_INVALID_ENUM"));
            assertEquals(1L, bridge.statistics().get("deferredThrows"));
        }
    }

    @Test
    void deferredReportsConsumesCleanlyAndDoesNotStronglyRetainTerminatedThreads() throws Throwable {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Logger.a.messages.clear();
        Context context = new Context();
        GL gl = new GL(context);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            var stateField = UniformLocationHookBridge.class.getDeclaredField("frameState");
            stateField.setAccessible(true);
            var frameState = (dev.turboism.adapter.cubism.optimization.DeferredGlFrameState) stateField.get(bridge);
            var reportsField = dev.turboism.adapter.cubism.optimization.DeferredGlFrameState.class.getDeclaredField(
                    "deferredReports");
            reportsField.setAccessible(true);
            var reportsSlot = (ThreadLocal<?>) reportsField.get(frameState);

            // Normal-return consumeReport() clears deferredReports ThreadLocal.
            long scope = bridge.begin(new Frame(gl));
            assertEquals(0, bridge.deferQuery(gl, "shader-draw", true));
            gl.error = 1282;
            bridge.end(scope);
            Throwable armed = (Throwable) bridge.consumeReport();
            assertInstanceOf(GLException.class, armed);
            assertNull(bridge.consumeReport());
            assertNull(reportsSlot.get(), "deferredReports ThreadLocal must be cleared after consumeReport()");
            reportsSlot.remove();

            // An unconsumed report left by a terminated thread must not strongly retain the Thread instance.
            var workerRef = new java.util.concurrent.atomic.AtomicReference<java.lang.ref.WeakReference<Thread>>();
            Thread worker = new Thread(() -> {
                long workerScope = bridge.begin(new Frame(gl));
                assertEquals(0, bridge.deferQuery(gl, "aborted-worker", true));
                gl.error = 1282;
                bridge.end(workerScope);
            });
            workerRef.set(new java.lang.ref.WeakReference<>(worker));
            worker.start();
            worker.join(5_000L);
            worker = null;
            for (int attempt = 0; attempt < 50 && workerRef.get().get() != null; attempt++) {
                System.gc();
                Thread.sleep(10L);
            }
            assertNull(workerRef.get().get(), "terminated thread must not be strongly retained by deferredReports");
            assertNull(bridge.consumeReport());
        }
    }

    @Test
    void mutationCoverageCachesIsSharedAcrossSteadyStateFramesAndRejectsWithoutCoverage() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context ctx1 = new Context();
        ctx1.shared = true;
        Context ctx2 = new Context();
        ctx2.shared = false;
        GL gl1 = new GL(ctx1);
        GL gl2 = new GL(ctx2);
        Frame frame1 = new Frame(gl1);
        Frame frame2 = new Frame(gl2);

        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.confirmMutationCoverage();
            bridge.install();
            current = ctx1;
            for (int i = 0; i < 20; i++) {
                long scope = bridge.begin(frame1);
                assertTrue(scope != 0L);
                assertEquals(0, bridge.deferQuery(gl1, "draw", true));
                bridge.end(scope);
                assertNull(bridge.consumeReport());
            }
            assertEquals(
                    1,
                    ctx1.sharedReads,
                    "mutationCoverage must cache isShared() per GLContext identity across steady-state frames");
            assertEquals(20L, bridge.statistics().get("sharedFrames"));

            // Switching to a distinct GLContext queries isShared() once for the new context.
            current = ctx2;
            for (int i = 0; i < 5; i++) {
                long scope = bridge.begin(frame2);
                assertTrue(scope != 0L);
                bridge.end(scope);
            }
            assertEquals(1, ctx2.sharedReads);
            assertEquals(20L, bridge.statistics().get("sharedFrames"));
        }

        // Without mutationCoverage, shared contexts are strictly re-checked and rejected.
        Context uncovered = new Context();
        uncovered.shared = false;
        GL uncoveredGl = new GL(uncovered);
        Frame uncoveredFrame = new Frame(uncoveredGl);
        current = uncovered;
        try (UniformLocationHookBridge bridge = deferredBridge(false)) {
            bridge.install();
            long scope = bridge.begin(uncoveredFrame);
            assertEquals(0, bridge.deferQuery(uncoveredGl, "ok", true));
            bridge.end(scope);
            uncovered.shared = true;
            scope = bridge.begin(uncoveredFrame);
            assertEquals(
                    UniformLocationHookBridge.DEFERRED_FALLBACK,
                    bridge.deferQuery(uncoveredGl, "now-shared", true),
                    "without mutationCoverage, newly shared context must be rejected");
            bridge.end(scope);
            assertEquals(2, uncovered.sharedReads);
        }
    }

    @Test
    void steadyStateFramesReuseSnapshotsZeroAllocAndCacheShadowPreference() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        System.setProperty(UniformLocationHookBridge.SHADOW_PROPERTY, "false");
        Context context = new Context();
        GL gl = new GL(context);
        Frame frame = new Frame(gl);
        current = context;
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.confirmMutationCoverage();
            bridge.install();
            var activeSlot = (java.util.concurrent.atomic.AtomicReference<?>)
                    System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);

            long scope = bridge.begin(frame);
            assertEquals(0, bridge.deferQuery(gl, "draw-a", false));
            Object[] nonThrowSnap = (Object[]) activeSlot.get();
            assertEquals(0, bridge.deferQuery(gl, "draw-b", true));
            Object[] throwSnap = (Object[]) activeSlot.get();
            bridge.end(scope);
            assertNull(bridge.consumeReport());

            // Verify snapshot reuse on subsequent frame.
            scope = bridge.begin(frame);
            assertEquals(0, bridge.deferQuery(gl, "draw-a", false));
            assertSame(nonThrowSnap, activeSlot.get());
            assertEquals(0, bridge.deferQuery(gl, "draw-b", true));
            assertSame(throwSnap, activeSlot.get());
            bridge.end(scope);
            assertNull(bridge.consumeReport());

            // Verify SHADOW_PROPERTY is cached and refreshed via refreshEnabled().
            scope = bridge.begin(frame);
            bridge.record(gl, 7, "u", 11);
            assertEquals(0, bridge.deferQuery(gl, "draw", true));
            bridge.end(scope);
            System.setProperty(UniformLocationHookBridge.SHADOW_PROPERTY, "true");
            scope = bridge.begin(frame);
            assertEquals(11, bridge.lookup(gl, 7, "u"), "shadow change without refreshEnabled() must not be polled");
            assertEquals(0, bridge.deferQuery(gl, "draw", true));
            bridge.end(scope);
            UniformLocationHookBridge.refreshEnabled();
            scope = bridge.begin(frame);
            assertEquals(
                    Integer.MIN_VALUE,
                    bridge.lookup(gl, 7, "u"),
                    "refreshEnabled() must propagate SHADOW_PROPERTY immediately");
            bridge.record(gl, 7, "u", 11);
            assertEquals(1L, bridge.statistics().get("shadowQueries"));
            bridge.end(scope);
            System.setProperty(UniformLocationHookBridge.SHADOW_PROPERTY, "false");
            UniformLocationHookBridge.refreshEnabled();

            // Warm up and verify zero steady-state allocations on begin/deferQuery/end/consumeReport.
            for (int i = 0; i < 4096; i++) {
                long warm = bridge.begin(frame);
                assertEquals(0, bridge.deferQuery(gl, "warm", false));
                assertEquals(0, bridge.deferQuery(gl, "warm-throw", true));
                bridge.end(warm);
                assertNull(bridge.consumeReport());
            }
            var mx = java.lang.management.ManagementFactory.getThreadMXBean();
            if (mx instanceof com.sun.management.ThreadMXBean counters && counters.isThreadAllocatedMemorySupported()) {
                boolean wasEnabled = counters.isThreadAllocatedMemoryEnabled();
                if (!wasEnabled) counters.setThreadAllocatedMemoryEnabled(true);
                try {
                    // Warm up the ThreadMXBean counter itself before measuring steady-state frames.
                    counters.getCurrentThreadAllocatedBytes();
                    long minAllocated = Long.MAX_VALUE;
                    for (int pass = 0; pass < 3; pass++) {
                        long before = counters.getCurrentThreadAllocatedBytes();
                        for (int i = 0; i < 1000; i++) {
                            long s = bridge.begin(frame);
                            int r1 = bridge.deferQuery(gl, "steady", false);
                            int r2 = bridge.deferQuery(gl, "steady", true);
                            bridge.end(s);
                            Object rep = bridge.consumeReport();
                            if (s == 0L || r1 != 0 || r2 != 0 || rep != null) {
                                throw new AssertionError("unexpected steady-state frame outcome");
                            }
                        }
                        long allocated = counters.getCurrentThreadAllocatedBytes() - before;
                        if (allocated < minAllocated) {
                            minAllocated = allocated;
                        }
                    }
                    assertEquals(0L, minAllocated, "steady-state frames must allocate zero heap bytes");
                } finally {
                    if (!wasEnabled) counters.setThreadAllocatedMemoryEnabled(false);
                }
            }
        }
    }

    @Test
    void concurrentBeginEndMutationRetireAndCloseInterleaveSafely() throws Exception {
        System.setProperty(UniformLocationHookBridge.ENABLE_PROPERTY, "true");
        Context context = new Context();
        GL gl = new GL(context);
        Frame frame = new Frame(gl);
        current = context;

        // Part 1: concurrent beginMutation/endMutation interleaved with active render frames.
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.confirmMutationCoverage();
            bridge.install();
            var activeSlot = (java.util.concurrent.atomic.AtomicReference<?>)
                    System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);
            var stop = new java.util.concurrent.atomic.AtomicBoolean(false);
            var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
            Thread mutator = new Thread(() -> {
                try {
                    while (!stop.get()) {
                        long m = bridge.beginMutation();
                        if (m != 0L) {
                            Thread.yield();
                            bridge.endMutation(m);
                        }
                    }
                } catch (Throwable t) {
                    failure.compareAndSet(null, t);
                }
            });
            mutator.start();
            try {
                for (int i = 0; i < 200; i++) {
                    long scope = bridge.begin(frame);
                    bridge.record(gl, 7, "u" + (i & 15), 100 + (i & 15));
                    int found = bridge.lookup(gl, 7, "u" + (i & 15));
                    assertTrue(
                            found == Integer.MIN_VALUE || found == 100 + (i & 15),
                            "concurrent mutation must never produce corrupt hit: " + found);
                    int r = bridge.deferQuery(gl, "race", true);
                    assertTrue(r == 0 || r == UniformLocationHookBridge.DEFERRED_FALLBACK);
                    bridge.end(scope);
                    bridge.consumeReport();
                }
            } finally {
                stop.set(true);
                mutator.join(5_000L);
            }
            assertNull(failure.get(), "concurrent mutation interleaving must not throw");
            assertNull(activeSlot.get(), "deferredActive must be null after frame end");
            assertEquals(0L, bridge.statistics().get("mutationsInFlight"));
        }

        // Part 1b: lock-free lookup/record interleaved with concurrent invalidate() and beginMutation()/endMutation().
        try (UniformLocationHookBridge bridge = deferredBridge()) {
            bridge.install();
            var stop = new java.util.concurrent.atomic.AtomicBoolean(false);
            var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
            Thread invalidator = new Thread(() -> {
                try {
                    int iter = 0;
                    while (!stop.get()) {
                        if ((iter++ & 1) == 0) {
                            bridge.invalidate();
                        } else {
                            long m = bridge.beginMutation();
                            if (m != 0L) {
                                bridge.endMutation(m);
                            }
                        }
                        Thread.yield();
                    }
                } catch (Throwable t) {
                    failure.compareAndSet(null, t);
                }
            });
            invalidator.start();
            try {
                for (int frameIdx = 0; frameIdx < 200; frameIdx++) {
                    long scope = bridge.begin(frame);
                    for (int k = 0; k < 32; k++) {
                        String name = "u_" + k;
                        int expectedLoc = 200 + k;
                        int found = bridge.lookup(gl, 11, name);
                        assertTrue(
                                found == Integer.MIN_VALUE || found == expectedLoc,
                                "stale or corrupt lookup under concurrent invalidate: " + found);
                        bridge.record(gl, 11, name, expectedLoc);
                    }
                    bridge.error(gl, 0);
                    bridge.end(scope);
                }
            } finally {
                stop.set(true);
                invalidator.join(5_000L);
            }
            assertNull(failure.get(), "concurrent invalidate/mutation during lookup/record must not throw");
            assertEquals(0L, bridge.statistics().get("mutationsInFlight"));
        }

        // Part 2: concurrent retire() and close() interleaved with active render frames.
        for (int round = 0; round < 24; round++) {
            UniformLocationHookBridge bridge = deferredBridge();
            bridge.install();
            var activeSlot = (java.util.concurrent.atomic.AtomicReference<?>)
                    System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);
            var gate = new java.util.concurrent.CountDownLatch(1);
            var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
            boolean doClose = (round & 1) == 0;
            Thread disabler = new Thread(() -> {
                try {
                    gate.await();
                    Thread.yield();
                    if (doClose) bridge.close();
                    else bridge.retire();
                } catch (Throwable t) {
                    failure.compareAndSet(null, t);
                }
            });
            disabler.start();
            gate.countDown();
            for (int i = 0; i < 64; i++) {
                long scope = bridge.begin(frame);
                bridge.record(gl, 7, "u" + (i & 7), 50 + (i & 7));
                int found = bridge.lookup(gl, 7, "u" + (i & 7));
                assertTrue(
                        found == Integer.MIN_VALUE || found == 50 + (i & 7),
                        "concurrent retire/close must never produce corrupt hit: " + found);
                bridge.deferQuery(gl, "race", true);
                bridge.end(scope);
                bridge.consumeReport();
            }
            disabler.join(5_000L);
            if (!doClose) bridge.close();
            assertNull(failure.get(), "concurrent retire/close must not throw");
            assertNull(activeSlot.get(), "deferredActive must be null after retire/close");
            assertEquals(UniformLocationHookBridge.DEFERRED_FALLBACK, bridge.deferQuery(gl, "post", true));
            assertEquals(Integer.MIN_VALUE, bridge.lookup(gl, 7, "u0"));
            assertNull(activeSlot.get());
        }
    }
}
