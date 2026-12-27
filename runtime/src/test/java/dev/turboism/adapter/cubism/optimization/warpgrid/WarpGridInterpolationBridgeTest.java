package dev.turboism.adapter.cubism.optimization.warpgrid;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies weak thread ownership, scratch array reclamation, registration pruning,
 * {@link WarpGridInterpolationBridge#close()} retirement, and concurrent snapshot monotonicity.
 */
class WarpGridInterpolationBridgeTest {

    private static final String STAT_OOB_TAIL_CALLS = "oobTailCalls";
    private static final String STAT_OOB_POINTS = "oobPoints";
    private static final String STAT_IN_BOUNDS_FALLBACK_POINTS = "inBoundsFallbackPoints";
    private static final String STAT_FAILURES = "failures";
    private static final float[] UNIT_GRID_PT = {0.0f, 0.0f, 1.0f, 0.0f, 0.0f, 1.0f, 1.0f, 1.0f};
    private static final float[] MIXED_SRC = {-0.5f, 0.5f, 0.25f, 0.25f};

    @Test
    void deadWorkerThreadsAndScratchArraysAreReclaimedAndPrunedWithoutSnapshot() throws Throwable {
        final SyntheticHostClassLoader loader = new SyntheticHostClassLoader();
        try (WarpGridInterpolationBridge bridge = WarpGridInterpolationBridge.open(loader)) {
            final WeakReference<?>[] worker1Refs = runWorkerAndCaptureRefs(bridge);
            awaitCleared(worker1Refs[0], "dead worker thread must be collectible without calling bridge.snapshot()");
            awaitCleared(worker1Refs[1], "dead worker basis array must be collectible without calling snapshot()");
            awaitCleared(worker1Refs[2], "dead worker uvScratch array must be collectible without calling snapshot()");

            // Spawning additional short-lived workers prunes dead entries on registration without snapshot().
            for (int i = 0; i < 8; i++) {
                runWorkerTail(bridge);
                assertEquals(1, bridge.trackedThreadStatsCount());
            }

            // Record work on the current live thread as well, including a failure via the OOB handle.
            bridge.install();
            invokeTail(bridge);
            final MethodHandle oobHandle =
                    (MethodHandle) System.getProperties().get(WarpGridInterpolationBridge.OOB_PROPERTY);
            assertThrows(NullPointerException.class, () -> {
                final int unused =
                        (int) oobHandle.invokeExact((float[]) null, new float[4], 0, 4, 2, UNIT_GRID_PT, 1, 1, true);
                assertTrue(unused >= 0);
            });

            final Map<String, Long> beforeClose = bridge.snapshot();
            assertEquals(10L, beforeClose.get(STAT_OOB_TAIL_CALLS));
            assertEquals(10L, beforeClose.get(STAT_OOB_POINTS));
            assertEquals(10L, beforeClose.get(STAT_IN_BOUNDS_FALLBACK_POINTS));
            assertEquals(1L, beforeClose.get(STAT_FAILURES));
            assertEquals(1, bridge.trackedThreadStatsCount());

            bridge.close();
            assertEquals(0, bridge.trackedThreadStatsCount());

            final Map<String, Long> afterClose = bridge.snapshot();
            assertEquals(beforeClose.get(STAT_OOB_TAIL_CALLS), afterClose.get(STAT_OOB_TAIL_CALLS));
            assertEquals(beforeClose.get(STAT_OOB_POINTS), afterClose.get(STAT_OOB_POINTS));
            assertEquals(
                    beforeClose.get(STAT_IN_BOUNDS_FALLBACK_POINTS), afterClose.get(STAT_IN_BOUNDS_FALLBACK_POINTS));
            assertEquals(beforeClose.get(STAT_FAILURES), afterClose.get(STAT_FAILURES));

            // Repeated close() and snapshot() calls must not double-count retired counters.
            bridge.close();
            assertEquals(0, bridge.trackedThreadStatsCount());
            assertEquals(afterClose, bridge.snapshot());
        }
    }

    @Test
    void concurrentSnapshotRegistrationAndCloseRemainMonotonicWithoutDoubleCounting() throws Exception {
        final SyntheticHostClassLoader loader = new SyntheticHostClassLoader();
        final int workerCount = 12;
        final int callsPerWorker = 25;
        final long maxCalls = (long) workerCount * callsPerWorker;

        try (WarpGridInterpolationBridge bridge = WarpGridInterpolationBridge.open(loader)) {
            final CountDownLatch startLatch = new CountDownLatch(1);
            final CountDownLatch halfDoneLatch = new CountDownLatch(workerCount / 2);
            final AtomicBoolean workersFinished = new AtomicBoolean(false);
            final AtomicReference<Throwable> failure = new AtomicReference<>();

            final Thread snapshotReader = new Thread(() -> {
                long prevCalls = 0L;
                long prevOob = 0L;
                long prevInBounds = 0L;
                long prevFailures = 0L;
                try {
                    assertTrue(startLatch.await(10, TimeUnit.SECONDS));
                    while (!workersFinished.get()) {
                        final Map<String, Long> snap = bridge.snapshot();
                        final long calls = snap.get(STAT_OOB_TAIL_CALLS);
                        final long oob = snap.get(STAT_OOB_POINTS);
                        final long inBounds = snap.get(STAT_IN_BOUNDS_FALLBACK_POINTS);
                        final long fails = snap.get(STAT_FAILURES);
                        assertTrue(calls >= prevCalls, "oobTailCalls regressed: " + calls + " < " + prevCalls);
                        assertTrue(oob >= prevOob, "oobPoints regressed: " + oob + " < " + prevOob);
                        assertTrue(
                                inBounds >= prevInBounds,
                                "inBoundsFallbackPoints regressed: " + inBounds + " < " + prevInBounds);
                        assertTrue(fails >= prevFailures, "failures regressed: " + fails + " < " + prevFailures);
                        assertTrue(calls <= maxCalls, "oobTailCalls double-counted: " + calls + " > " + maxCalls);
                        assertTrue(oob <= maxCalls, "oobPoints double-counted: " + oob + " > " + maxCalls);
                        assertTrue(
                                inBounds <= maxCalls,
                                "inBoundsFallbackPoints double-counted: " + inBounds + " > " + maxCalls);
                        prevCalls = calls;
                        prevOob = oob;
                        prevInBounds = inBounds;
                        prevFailures = fails;
                        Thread.yield();
                    }
                } catch (final Throwable t) {
                    FatalErrors.rethrowIfFatal(t);
                    failure.compareAndSet(null, t);
                }
            });

            final Thread closer = new Thread(() -> {
                try {
                    assertTrue(halfDoneLatch.await(10, TimeUnit.SECONDS));
                    bridge.close();
                } catch (final Throwable t) {
                    FatalErrors.rethrowIfFatal(t);
                    failure.compareAndSet(null, t);
                }
            });

            final List<Thread> workers = new ArrayList<>(workerCount);
            for (int w = 0; w < workerCount; w++) {
                final Thread worker = new Thread(() -> {
                    try {
                        assertTrue(startLatch.await(10, TimeUnit.SECONDS));
                        for (int c = 0; c < callsPerWorker; c++) {
                            invokeTail(bridge);
                        }
                    } catch (final Throwable t) {
                        FatalErrors.rethrowIfFatal(t);
                        failure.compareAndSet(null, t);
                    } finally {
                        halfDoneLatch.countDown();
                    }
                });
                workers.add(worker);
                worker.start();
            }

            snapshotReader.start();
            closer.start();
            startLatch.countDown();

            for (final Thread worker : workers) {
                worker.join(10_000L);
            }
            closer.join(10_000L);
            workersFinished.set(true);
            snapshotReader.join(10_000L);

            assertNull(failure.get());

            bridge.close();
            assertEquals(0, bridge.trackedThreadStatsCount());

            final Map<String, Long> finalSnap = bridge.snapshot();
            assertTrue(finalSnap.get(STAT_OOB_TAIL_CALLS) <= maxCalls);
            assertTrue(finalSnap.get(STAT_OOB_POINTS) <= maxCalls);
            assertTrue(finalSnap.get(STAT_IN_BOUNDS_FALLBACK_POINTS) <= maxCalls);
            assertEquals(finalSnap, bridge.snapshot());
        }
    }

    private static void invokeTail(final WarpGridInterpolationBridge bridge) {
        final float[] dst = new float[MIXED_SRC.length];
        bridge.transformTail(MIXED_SRC, dst, 0, MIXED_SRC.length, 2, UNIT_GRID_PT, 1, 1, true);
    }

    private static void runWorkerTail(final WarpGridInterpolationBridge bridge) throws Exception {
        final AtomicReference<Throwable> error = new AtomicReference<>();
        final Thread worker = new Thread(() -> {
            try {
                invokeTail(bridge);
            } catch (final Throwable t) {
                FatalErrors.rethrowIfFatal(t);
                error.set(t);
            }
        });
        worker.start();
        worker.join();
        assertNull(error.get());
    }

    private static WeakReference<?>[] runWorkerAndCaptureRefs(final WarpGridInterpolationBridge bridge)
            throws Exception {
        final AtomicReference<Throwable> error = new AtomicReference<>();
        final AtomicReference<WeakReference<float[]>> basisRef = new AtomicReference<>();
        final AtomicReference<WeakReference<float[]>> uvScratchRef = new AtomicReference<>();
        final Thread worker = new Thread(() -> {
            try {
                invokeTail(bridge);
                final Field threadStateField = WarpGridInterpolationBridge.class.getDeclaredField("threadState");
                threadStateField.setAccessible(true);
                final ThreadLocal<?> tl = (ThreadLocal<?>) threadStateField.get(bridge);
                final Object state = tl.get();
                final Field basisField = state.getClass().getDeclaredField("basis");
                basisField.setAccessible(true);
                final Field uvField = state.getClass().getDeclaredField("uvScratch");
                uvField.setAccessible(true);
                basisRef.set(new WeakReference<>((float[]) basisField.get(state)));
                uvScratchRef.set(new WeakReference<>((float[]) uvField.get(state)));
            } catch (final Throwable t) {
                FatalErrors.rethrowIfFatal(t);
                error.set(t);
            }
        });
        final WeakReference<Thread> workerRef = new WeakReference<>(worker);
        worker.start();
        worker.join();
        assertNull(error.get());
        return new WeakReference<?>[] {workerRef, basisRef.get(), uvScratchRef.get()};
    }

    private static void awaitCleared(final WeakReference<?> ref, final String message) {
        for (int attempt = 0; attempt < 40 && !ref.refersTo(null); attempt++) {
            System.gc();
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertTrue(ref.refersTo(null), message);
    }

    /**
     * Minimal in-memory host classloader defining the reviewed warp-grid host contracts.
     */
    private static final class SyntheticHostClassLoader extends ClassLoader {

        private static final String GVEC_DESC = "L" + WarpGridInterpolationTarget.GVECTOR2_OWNER + ";";
        private final Map<String, byte[]> classes = new HashMap<>();

        SyntheticHostClassLoader() {
            super(WarpGridInterpolationBridgeTest.class.getClassLoader());
            defineStub(WarpGridInterpolationTarget.OWNER, cw -> {
                cw.visitField(
                                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                                WarpGridInterpolationTarget.SINGLETON_FIELD,
                                "L" + WarpGridInterpolationTarget.OWNER + ";",
                                null,
                                null)
                        .visitEnd();
                emitNoOpMethod(
                        cw, WarpGridInterpolationTarget.METHOD, WarpGridInterpolationTarget.DESCRIPTOR, Opcodes.RETURN);
            });
            defineStub(WarpGridInterpolationTarget.WARP_DEFORMER_OWNER, cw -> {
                emitReturnNullMethod(
                        cw,
                        WarpGridInterpolationTarget.GET_CALCULATED_FORM_METHOD,
                        WarpGridInterpolationTarget.GET_CALCULATED_FORM_DESCRIPTOR);
                emitReturnNullMethod(
                        cw,
                        WarpGridInterpolationTarget.GET_SOURCE_METHOD,
                        WarpGridInterpolationTarget.GET_SOURCE_DESCRIPTOR);
            });
            defineStub(
                    WarpGridInterpolationTarget.WARP_FORM_OWNER,
                    cw -> emitReturnNullMethod(
                            cw,
                            WarpGridInterpolationTarget.GET_POSITIONS_METHOD,
                            WarpGridInterpolationTarget.GET_POSITIONS_DESCRIPTOR));
            defineStub(WarpGridInterpolationTarget.WARP_SOURCE_OWNER, cw -> {
                emitReturnZeroIntMethod(
                        cw, WarpGridInterpolationTarget.GET_COL_METHOD, WarpGridInterpolationTarget.GET_COL_DESCRIPTOR);
                emitReturnZeroIntMethod(
                        cw, WarpGridInterpolationTarget.GET_ROW_METHOD, WarpGridInterpolationTarget.GET_ROW_DESCRIPTOR);
                emitReturnZeroIntMethod(
                        cw,
                        WarpGridInterpolationTarget.IS_QUAD_TRANSFORM_METHOD,
                        WarpGridInterpolationTarget.IS_QUAD_TRANSFORM_DESCRIPTOR);
            });
            defineStub(WarpGridInterpolationTarget.GVECTOR2_OWNER, cw -> {
                emitReturnZeroFloatMethod(cw, "getX", "()F");
                emitReturnZeroFloatMethod(cw, "getY", "()F");
            });
            defineStub(WarpGridInterpolationTarget.BORDER_GRID_OWNER, cw -> {
                cw.visitField(
                                Opcodes.ACC_PUBLIC,
                                OptimizationDeformHostNames.BORDER_FIELD_I,
                                "Ljava/util/ArrayList;",
                                null,
                                null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.BORDER_FIELD_G, "J", null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.BORDER_FIELD_C, "I", null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.BORDER_FIELD_D, GVEC_DESC, null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.BORDER_FIELD_E, GVEC_DESC, null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.BORDER_FIELD_F, GVEC_DESC, null, null)
                        .visitEnd();
            });
            defineStub(WarpGridInterpolationTarget.BORDER_GRID_ITEM_OWNER, cw -> {
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.ITEM_FIELD_B, GVEC_DESC, null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.ITEM_FIELD_C, GVEC_DESC, null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.ITEM_FIELD_D, GVEC_DESC, null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.ITEM_FIELD_E, GVEC_DESC, null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.ITEM_FIELD_F, "F", null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.ITEM_FIELD_G, "F", null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.ITEM_FIELD_H, "F", null, null)
                        .visitEnd();
                cw.visitField(Opcodes.ACC_PUBLIC, OptimizationDeformHostNames.ITEM_FIELD_I, "F", null, null)
                        .visitEnd();
            });
        }

        private void defineStub(final String internalName, final java.util.function.Consumer<ClassWriter> body) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(1, 1);
            init.visitEnd();
            body.accept(cw);
            cw.visitEnd();
            classes.put(internalName.replace('/', '.'), cw.toByteArray());
        }

        private static void emitNoOpMethod(
                final ClassWriter cw, final String name, final String desc, final int returnOpcode) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
            mv.visitCode();
            mv.visitInsn(returnOpcode);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private static void emitReturnNullMethod(final ClassWriter cw, final String name, final String desc) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        private static void emitReturnZeroIntMethod(final ClassWriter cw, final String name, final String desc) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        private static void emitReturnZeroFloatMethod(final ClassWriter cw, final String name, final String desc) {
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.FCONST_0);
            mv.visitInsn(Opcodes.FRETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = classes.get(name);
            if (bytes != null) {
                return defineClass(name, bytes, 0, bytes.length);
            }
            return super.findClass(name);
        }
    }
}
