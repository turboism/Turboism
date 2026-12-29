package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

final class ParameterPaletteCoalescingTest {

    private static final String DOC_LOAD_DESC = "(Lcom/live2d/cubism/CEAppCtrl;Ljava/io/File;ZLcom/live2d/util/a/a;Z)V";
    private static final String CE_APP_CTRL_INTERNAL = "com/live2d/cubism/CEAppCtrl";
    private static final String PROGRESS_INTERNAL = "com/live2d/util/a/a";
    private static final long VERIFY_TIMEOUT_SECONDS = 60L;

    private static final int MODE_NORMAL = 0;
    private static final int MODE_UNCAUGHT_CALLEE_EXCEPTION = 1;
    private static final int MODE_UNCAUGHT_INTERNAL_ATHROW = 2;
    private static final int MODE_CAUGHT_INTERNAL_ATHROW = 3;

    @AfterEach
    void resetBridge() throws Exception {
        SyntheticDocLoadHooks.clear();
        ParameterPaletteCoalesceBridge.resetForTest(null);
        SwingUtilities.invokeAndWait(() -> {});
    }

    @Test
    void coalescesLoadAndPostLoadBurstIntoSingleAuthoritativeStructureRebuild() throws Exception {
        final List<Boolean> executed = new ArrayList<>();
        final CountDownLatch settled = new CountDownLatch(1);
        ParameterPaletteCoalesceBridge.resetForTest(force -> {
            assertTrue(SwingUtilities.isEventDispatchThread(), "Scheduled flush must execute on EDT");
            synchronized (executed) {
                executed.add(force);
            }
            settled.countDown();
        });

        final Object fakeManager = new Object();
        ParameterPaletteCoalesceBridge.beginDocumentLoad();
        // Mix of value syncs and forced structure rebuilds during load must queue without posting to EDT.
        for (int i = 0; i < 12; i++) {
            assertTrue(ParameterPaletteCoalesceBridge.tryInterceptUpdateParameter(fakeManager, i == 5));
        }
        // Drain any EDT events while still inside load; nothing may flush before endDocumentLoad().
        SwingUtilities.invokeAndWait(() -> {});
        synchronized (executed) {
            assertEquals(0, executed.size(), "Rebuilds must not flush while document load is active");
        }

        // End load and fire the 38x post-load burst on the same EDT turn so they coalesce into one flush.
        SwingUtilities.invokeAndWait(() -> {
            ParameterPaletteCoalesceBridge.endDocumentLoad();
            for (int i = 0; i < 38; i++) {
                assertTrue(ParameterPaletteCoalesceBridge.tryInterceptUpdateParameter(fakeManager, true));
            }
            synchronized (executed) {
                assertEquals(0, executed.size(), "Rebuilds must coalesce until the queued EDT flush runs");
            }
        });

        assertTrue(settled.await(2L, TimeUnit.SECONDS), "Coalesced EDT flush did not run");
        // Barrier on EDT proves no extra spurious rebuilds were queued behind the single flush.
        SwingUtilities.invokeAndWait(() -> {});
        synchronized (executed) {
            assertEquals(List.of(Boolean.TRUE), executed);
        }
    }

    @Test
    void promotesFalseToTrueInSameBatchAndExecutesInteractiveNonForceImmediately() throws Exception {
        final List<Boolean> executed = new ArrayList<>();
        final CountDownLatch settled = new CountDownLatch(1);
        ParameterPaletteCoalesceBridge.resetForTest(force -> {
            synchronized (executed) {
                executed.add(force);
            }
            settled.countDown();
        });

        final Object fakeManager = new Object();
        final Object fakeController = new Object();
        ParameterPaletteCoalesceBridge.beginDocumentLoad();
        assertTrue(ParameterPaletteCoalesceBridge.tryInterceptUpdateParameter(fakeManager, false));
        assertTrue(ParameterPaletteCoalesceBridge.tryDeferControllerUpdate(fakeController, false));
        assertTrue(ParameterPaletteCoalesceBridge.tryInterceptUpdateParameter(fakeManager, true));
        ParameterPaletteCoalesceBridge.endDocumentLoad();

        assertTrue(settled.await(2L, TimeUnit.SECONDS), "Post-load EDT flush did not run");
        SwingUtilities.invokeAndWait(() -> {});
        // Interactive selection updates (force=false) outside load window must never be deferred.
        assertFalse(ParameterPaletteCoalesceBridge.isCoalescingWindowActive());
        assertFalse(ParameterPaletteCoalesceBridge.tryInterceptUpdateParameter(fakeManager, false));
        assertFalse(ParameterPaletteCoalesceBridge.tryDeferControllerUpdate(fakeController, false));
        synchronized (executed) {
            assertEquals(List.of(Boolean.TRUE), executed);
        }
    }

    @Test
    void coalescesSameTurnInteractiveForceBurstAtDepthZero() throws Exception {
        final List<Boolean> executed = new ArrayList<>();
        final CountDownLatch settled = new CountDownLatch(1);
        ParameterPaletteCoalesceBridge.resetForTest(force -> {
            synchronized (executed) {
                executed.add(force);
            }
            settled.countDown();
        });

        final Object fakeManager = new Object();
        assertFalse(ParameterPaletteCoalesceBridge.isCoalescingWindowActive());
        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < 10; i++) {
                assertTrue(ParameterPaletteCoalesceBridge.tryInterceptUpdateParameter(fakeManager, true));
            }
            synchronized (executed) {
                assertEquals(0, executed.size(), "Same-turn interactive force burst must coalesce on EDT");
            }
        });

        assertTrue(settled.await(2L, TimeUnit.SECONDS), "Interactive force EDT flush did not run");
        SwingUtilities.invokeAndWait(() -> {});
        synchronized (executed) {
            assertEquals(List.of(Boolean.TRUE), executed);
        }
    }

    @Test
    void defersQueuedEdtFlushWhenReentrantDocumentLoadStartsBeforeExecution() throws Exception {
        final List<Boolean> executed = new ArrayList<>();
        final CountDownLatch settled = new CountDownLatch(1);
        ParameterPaletteCoalesceBridge.resetForTest(force -> {
            synchronized (executed) {
                executed.add(force);
            }
            settled.countDown();
        });

        final Object fakeManager = new Object();
        SwingUtilities.invokeAndWait(() -> {
            ParameterPaletteCoalesceBridge.beginDocumentLoad();
            assertTrue(ParameterPaletteCoalesceBridge.tryInterceptUpdateParameter(fakeManager, false));
            ParameterPaletteCoalesceBridge.endDocumentLoad();
            // Re-entrant load starts before the queued EDT flush runnable gets a turn.
            ParameterPaletteCoalesceBridge.beginDocumentLoad();
            assertTrue(ParameterPaletteCoalesceBridge.tryInterceptUpdateParameter(fakeManager, true));
        });

        // Let the first queued EDT runnable execute while the re-entrant load is still active.
        SwingUtilities.invokeAndWait(() -> {});
        synchronized (executed) {
            assertEquals(0, executed.size(), "Queued EDT flush must not drain targets during re-entrant load");
        }

        // Ending the re-entrant load owns scheduling and draining the combined targets.
        ParameterPaletteCoalesceBridge.endDocumentLoad();
        assertTrue(settled.await(2L, TimeUnit.SECONDS), "Re-entrant load endDocumentLoad flush did not run");
        SwingUtilities.invokeAndWait(() -> {});
        synchronized (executed) {
            assertEquals(List.of(Boolean.TRUE), executed);
        }
    }

    @Test
    void trailingEdtRunnableIsNoOpAfterDirectFlushNow() throws Exception {
        final List<Boolean> executed = new ArrayList<>();
        ParameterPaletteCoalesceBridge.resetForTest(force -> {
            synchronized (executed) {
                executed.add(force);
            }
        });

        final Object fakeManager = new Object();
        SwingUtilities.invokeAndWait(() -> {
            ParameterPaletteCoalesceBridge.beginDocumentLoad();
            assertTrue(ParameterPaletteCoalesceBridge.tryInterceptUpdateParameter(fakeManager, true));
            ParameterPaletteCoalesceBridge.endDocumentLoad();
            ParameterPaletteCoalesceBridge.flushNow();
            synchronized (executed) {
                assertEquals(List.of(Boolean.TRUE), executed);
            }
        });

        // Let the already-queued EDT runnable execute; it must observe an empty queue and do nothing.
        SwingUtilities.invokeAndWait(() -> {});
        assertFalse(ParameterPaletteCoalesceBridge.isCoalescingWindowActive());
        synchronized (executed) {
            assertEquals(List.of(Boolean.TRUE), executed);
        }
    }

    @Test
    void coalescesBurstControllerCallsOnRealTargetInstance() throws Exception {
        final AtomicInteger rebuildCalls = new AtomicInteger();
        final AtomicInteger selectionCalls = new AtomicInteger();
        final FakeController controller = new FakeController(rebuildCalls, selectionCalls);

        ParameterPaletteCoalesceBridge.resetForTest(null);
        ParameterPaletteCoalesceBridge.beginDocumentLoad();
        for (int i = 0; i < 38; i++) {
            assertTrue(ParameterPaletteCoalesceBridge.tryDeferControllerUpdate(controller, i == 10));
        }
        ParameterPaletteCoalesceBridge.endDocumentLoad();
        ParameterPaletteCoalesceBridge.flushNow();
        SwingUtilities.invokeAndWait(() -> {});

        assertEquals(1, rebuildCalls.get());
        assertEquals(0, selectionCalls.get());
    }

    @Test
    void endDocumentLoadDoesNotEvictDirectTexturePrepackedCache() {
        ModelOpenFlowBridge.beginFactoryOpen();
        try {
            final BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            final long expectedBytes = 16L * 16L * 4L;
            DirectTextureUploadBridge.offerPrepackedRgba(
                    img, 16, 16, false, ModelOpenFlowBridge.loadSessionGeneration());
            assertEquals(expectedBytes, DirectTextureUploadBridge.prepackedCacheBytes());

            ParameterPaletteCoalesceBridge.beginDocumentLoad();
            ParameterPaletteCoalesceBridge.endDocumentLoad();

            assertEquals(
                    expectedBytes,
                    DirectTextureUploadBridge.prepackedCacheBytes(),
                    "ParameterPaletteCoalesceBridge.endDocumentLoad must not evict prepacked RGBA cache");
            assertNotNull(DirectTextureUploadBridge.tryConsumePrepackedRgba(img, 16, 16, false));
        } finally {
            ModelOpenFlowBridge.abortDocumentLoad();
            DirectTextureUploadBridge.releaseRetainedState();
        }
    }

    @Test
    void docLoadControllerPatchBalancesLoadDepthAcrossAllExitPathsAndVerifies(@TempDir final Path tempDir)
            throws Exception {
        assertTrue(
                OptimizationModelHostNames.docLoadDescValues().contains(DOC_LOAD_DESC),
                "Synthetic descriptor must match OptimizationModelHostNames.docLoadDescValues()");

        final byte[] raw = buildSyntheticDocLoadControllerClass();
        final byte[] patched = ParameterPaletteCoalescePatcher.tryPatch(
                ParameterPaletteCoalescePatcher.DOC_LOAD_CONTROLLER,
                ParameterPaletteCoalescingTest.class.getClassLoader(),
                raw);
        assertNotNull(patched, "DOC_LOAD_CONTROLLER stub must be patched");
        assertNull(
                ParameterPaletteCoalescePatcher.tryPatch(
                        ParameterPaletteCoalescePatcher.DOC_LOAD_CONTROLLER,
                        ParameterPaletteCoalescingTest.class.getClassLoader(),
                        patched),
                "DOC_LOAD_CONTROLLER patch must be idempotent");

        verifySyntheticClassUnderStrictVerifyAll(tempDir, patched);

        final SyntheticDocLoadLoader loader =
                new SyntheticDocLoadLoader(patched, ParameterPaletteCoalescingTest.class.getClassLoader());
        final Class<?> appCtrlClass = loader.loadClass(CE_APP_CTRL_INTERNAL.replace('/', '.'));
        final Class<?> progressClass = loader.loadClass(PROGRESS_INTERNAL.replace('/', '.'));
        final Class<?> controllerClass =
                loader.loadClass(ParameterPaletteCoalescePatcher.DOC_LOAD_CONTROLLER.replace('/', '.'));
        final Object controller = controllerClass.getDeclaredConstructor().newInstance();
        final Method loadMethod = controllerClass.getDeclaredMethod(
                OptimizationModelHostNames.DOC_LOAD_NAME2,
                appCtrlClass,
                File.class,
                boolean.class,
                progressClass,
                boolean.class);

        // 1. Normal return increments during load and balances back to 0.
        SyntheticDocLoadHooks.configure(MODE_NORMAL, null);
        loadMethod.invoke(controller, null, null, false, null, false);
        assertEquals(1, SyntheticDocLoadHooks.observedDepth());
        assertEquals(0, ParameterPaletteCoalesceBridge.activeLoadDepthForTest());

        // 2. Uncaught exception from callee releases load depth and lets queued flushes recover.
        final List<Boolean> executed = new ArrayList<>();
        final CountDownLatch settled = new CountDownLatch(1);
        ParameterPaletteCoalesceBridge.resetForTest(force -> {
            synchronized (executed) {
                executed.add(force);
            }
            settled.countDown();
        });
        final Object fakeManager = new Object();
        SyntheticDocLoadHooks.configure(MODE_UNCAUGHT_CALLEE_EXCEPTION, fakeManager);
        final InvocationTargetException calleeFailure = assertThrows(
                InvocationTargetException.class, () -> loadMethod.invoke(controller, null, null, false, null, false));
        assertTrue(calleeFailure.getCause() instanceof IllegalStateException);
        assertEquals("callee failure", calleeFailure.getCause().getMessage());
        assertEquals(1, SyntheticDocLoadHooks.observedDepth());
        assertEquals(0, ParameterPaletteCoalesceBridge.activeLoadDepthForTest());
        assertTrue(
                settled.await(2L, TimeUnit.SECONDS),
                "Queued Parameter Palette flush must recover after uncaught callee exception");
        assertEquals(List.of(Boolean.TRUE), executed);

        // 3. Uncaught internal ATHROW releases load depth exactly once (verified under nested depth).
        ParameterPaletteCoalesceBridge.resetForTest(null);
        ParameterPaletteCoalesceBridge.beginDocumentLoad();
        assertEquals(1, ParameterPaletteCoalesceBridge.activeLoadDepthForTest());
        SyntheticDocLoadHooks.configure(MODE_UNCAUGHT_INTERNAL_ATHROW, null);
        final InvocationTargetException internalFailure = assertThrows(
                InvocationTargetException.class, () -> loadMethod.invoke(controller, null, null, false, null, false));
        assertTrue(internalFailure.getCause() instanceof IllegalStateException);
        assertEquals("internal uncaught", internalFailure.getCause().getMessage());
        assertEquals(2, SyntheticDocLoadHooks.observedDepth());
        assertEquals(1, ParameterPaletteCoalesceBridge.activeLoadDepthForTest());
        ParameterPaletteCoalesceBridge.endDocumentLoad();
        assertEquals(0, ParameterPaletteCoalesceBridge.activeLoadDepthForTest());

        // 4. Caught internal ATHROW under nested load depth preserves host catch and decrements once.
        ParameterPaletteCoalesceBridge.beginDocumentLoad();
        assertEquals(1, ParameterPaletteCoalesceBridge.activeLoadDepthForTest());
        SyntheticDocLoadHooks.configure(MODE_CAUGHT_INTERNAL_ATHROW, null);
        loadMethod.invoke(controller, null, null, false, null, false);
        assertEquals(2, SyntheticDocLoadHooks.observedDepth());
        assertEquals(1, SyntheticDocLoadHooks.hostCatchCount(), "Host catch block must not be shadowed");
        assertEquals(
                1,
                ParameterPaletteCoalesceBridge.activeLoadDepthForTest(),
                "Caught internal ATHROW must not decrement ACTIVE_LOAD_DEPTH twice");
        ParameterPaletteCoalesceBridge.endDocumentLoad();
        assertEquals(0, ParameterPaletteCoalesceBridge.activeLoadDepthForTest());
    }

    private static byte[] buildSyntheticDocLoadControllerClass() {
        final String hooksInternal = Type.getInternalName(SyntheticDocLoadHooks.class);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                ParameterPaletteCoalescePatcher.DOC_LOAD_CONTROLLER,
                null,
                "java/lang/Object",
                null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PUBLIC, OptimizationModelHostNames.DOC_LOAD_NAME2, DOC_LOAD_DESC, null, null);
        mv.visitCode();
        final Label afterInternalAthrow = new Label();
        final Label tryStart = new Label();
        final Label tryEnd = new Label();
        final Label hostCatch = new Label();
        final Label afterCaughtAthrow = new Label();

        mv.visitTryCatchBlock(tryStart, tryEnd, hostCatch, "java/lang/IllegalArgumentException");

        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "mode", "()I", false);
        mv.visitVarInsn(Opcodes.ISTORE, 6);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "onEnter", "()V", false);

        mv.visitVarInsn(Opcodes.ILOAD, 6);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitJumpInsn(Opcodes.IF_ICMPNE, afterInternalAthrow);
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalStateException");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("internal uncaught");
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(Opcodes.ATHROW);

        mv.visitLabel(afterInternalAthrow);
        mv.visitVarInsn(Opcodes.ILOAD, 6);
        mv.visitInsn(Opcodes.ICONST_3);
        mv.visitJumpInsn(Opcodes.IF_ICMPNE, afterCaughtAthrow);

        mv.visitLabel(tryStart);
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalArgumentException");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("internal caught");
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "java/lang/IllegalArgumentException", "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(Opcodes.ATHROW);
        mv.visitLabel(tryEnd);

        mv.visitLabel(hostCatch);
        mv.visitVarInsn(Opcodes.ASTORE, 7);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "recordHostCatch", "()V", false);

        mv.visitLabel(afterCaughtAthrow);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void verifySyntheticClassUnderStrictVerifyAll(final Path tempDir, final byte[] patched)
            throws Exception {
        final Path classFile = tempDir.resolve("synthetic-verify")
                .resolve(ParameterPaletteCoalescePatcher.DOC_LOAD_CONTROLLER + ".class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, patched);

        final String javaExe =
                Path.of(System.getProperty("java.home"), "bin", "java").toString();
        final String classpath = System.getProperty("java.class.path");
        final Process process = new ProcessBuilder(
                        javaExe,
                        "-Xverify:all",
                        "-cp",
                        classpath,
                        SyntheticDocLoadVerifier.class.getName(),
                        classFile.toString())
                .redirectErrorStream(true)
                .start();

        final String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes());
        }
        assertTrue(process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS), "Synthetic verifier timed out");
        assertEquals(0, process.exitValue(), "Synthetic bytecode verification failed:\n" + output);
    }

    /** Loads a patched synthetic document load controller under {@code -Xverify:all}. */
    public static final class SyntheticDocLoadVerifier {
        private SyntheticDocLoadVerifier() {}

        /**
         * Loads and links the patched synthetic document load controller class under strict JVM verification.
         *
         * @param args path to the patched class file
         * @throws Exception if verification fails
         */
        public static void main(final String[] args) throws Exception {
            final byte[] patched = Files.readAllBytes(Path.of(args[0]));
            final SyntheticDocLoadLoader loader =
                    new SyntheticDocLoadLoader(patched, SyntheticDocLoadVerifier.class.getClassLoader());
            final Class<?> defined =
                    Class.forName(ParameterPaletteCoalescePatcher.DOC_LOAD_CONTROLLER.replace('/', '.'), true, loader);
            defined.getDeclaredMethods();
        }
    }

    private static final class SyntheticDocLoadLoader extends ClassLoader {
        private final byte[] controllerBytes;

        SyntheticDocLoadLoader(final byte[] controllerBytes, final ClassLoader parent) {
            super(parent);
            this.controllerBytes = controllerBytes;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            if (ParameterPaletteCoalescePatcher.DOC_LOAD_CONTROLLER
                    .replace('/', '.')
                    .equals(name)) {
                return defineClass(name, controllerBytes, 0, controllerBytes.length);
            }
            if (CE_APP_CTRL_INTERNAL.replace('/', '.').equals(name)) {
                return defineStubClass(name, CE_APP_CTRL_INTERNAL);
            }
            if (PROGRESS_INTERNAL.replace('/', '.').equals(name)) {
                return defineStubClass(name, PROGRESS_INTERNAL);
            }
            return super.findClass(name);
        }

        private Class<?> defineStubClass(final String binaryName, final String internalName) {
            final ClassWriter cw = new ClassWriter(0);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
            cw.visitEnd();
            final byte[] stub = cw.toByteArray();
            return defineClass(binaryName, stub, 0, stub.length);
        }
    }

    /** Thread-local hooks invoked by the synthetic document load controller during tests. */
    public static final class SyntheticDocLoadHooks {
        private static final ThreadLocal<Integer> MODE = ThreadLocal.withInitial(() -> MODE_NORMAL);
        private static final ThreadLocal<Object> QUEUE_TARGET = new ThreadLocal<>();
        private static final ThreadLocal<Integer> OBSERVED_DEPTH = ThreadLocal.withInitial(() -> 0);
        private static final ThreadLocal<Integer> HOST_CATCHES = ThreadLocal.withInitial(() -> 0);

        private SyntheticDocLoadHooks() {}

        static void configure(final int mode, final Object queueTarget) {
            MODE.set(mode);
            QUEUE_TARGET.set(queueTarget);
            OBSERVED_DEPTH.set(0);
            HOST_CATCHES.set(0);
        }

        static void clear() {
            MODE.remove();
            QUEUE_TARGET.remove();
            OBSERVED_DEPTH.remove();
            HOST_CATCHES.remove();
        }

        static int observedDepth() {
            return OBSERVED_DEPTH.get();
        }

        static int hostCatchCount() {
            return HOST_CATCHES.get();
        }

        /**
         * Returns the configured execution mode for the synthetic document load method.
         *
         * @return mode constant
         */
        public static int mode() {
            return MODE.get();
        }

        /**
         * Records active load depth, optionally enqueues a coalesced update, and simulates a callee
         * exception when configured for {@code MODE_UNCAUGHT_CALLEE_EXCEPTION}.
         */
        public static void onEnter() {
            OBSERVED_DEPTH.set(ParameterPaletteCoalesceBridge.activeLoadDepthForTest());
            final Object target = QUEUE_TARGET.get();
            if (target != null) {
                assertTrue(ParameterPaletteCoalesceBridge.tryInterceptUpdateParameter(target, true));
            }
            if (MODE.get() == MODE_UNCAUGHT_CALLEE_EXCEPTION) {
                throw new IllegalStateException("callee failure");
            }
        }

        /** Records that the synthetic host {@code catch} block executed. */
        public static void recordHostCatch() {
            HOST_CATCHES.set(HOST_CATCHES.get() + 1);
        }
    }

    /** Test double for a Parameter Palette controller target. */
    public static final class FakeController {
        private final AtomicInteger rebuildCalls;
        private final AtomicInteger selectionCalls;

        FakeController(final AtomicInteger rebuildCalls, final AtomicInteger selectionCalls) {
            this.rebuildCalls = rebuildCalls;
            this.selectionCalls = selectionCalls;
        }

        /**
         * Records a controller update invocation.
         *
         * @param forceStructure whether a full structure rebuild was requested
         */
        public void a(final boolean forceStructure) {
            if (forceStructure) {
                rebuildCalls.incrementAndGet();
            } else {
                selectionCalls.incrementAndGet();
            }
        }
    }
}
