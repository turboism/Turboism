package dev.turboism.core.reflect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import java.lang.invoke.MethodHandles;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class HostSlotRegistryTest {

    private static final String KEY_A = "turboism.test.slot.registry.a";
    private static final String KEY_B = "turboism.test.slot.registry.b";

    @AfterEach
    void cleanup() {
        HostSlotRegistry.remove(KEY_A);
        HostSlotRegistry.remove(KEY_B);
        HostSlotRegistry.clearConflicts();
    }

    @Test
    void publishAndLeaseCloseRemovesOnlyExactInstance() {
        final Object first = new Object();
        final Object second = new Object();
        final HostSlotRegistry.Lease firstLease = HostSlotRegistry.publish(KEY_A, first);
        assertSame(first, HostSlotRegistry.get(KEY_A));
        assertSame(first, System.getProperties().get(KEY_A));

        final HostSlotRegistry.Lease secondLease = HostSlotRegistry.publish(KEY_A, second);
        assertSame(second, HostSlotRegistry.get(KEY_A));
        assertFalse(HostSlotRegistry.conflicts().isEmpty());
        assertEquals(KEY_A, HostSlotRegistry.conflicts().get(0).key());
        assertSame(first, HostSlotRegistry.conflicts().get(0).previousValue());
        assertSame(second, HostSlotRegistry.conflicts().get(0).newValue());

        // Closing the superseded lease must NOT evict the active second instance.
        firstLease.close();
        assertTrue(firstLease.isClosed());
        assertSame(second, HostSlotRegistry.get(KEY_A));

        // Closing the active lease removes the slot.
        secondLease.close();
        assertNull(HostSlotRegistry.get(KEY_A));
        // Idempotent close.
        secondLease.close();
        assertNull(HostSlotRegistry.get(KEY_A));
    }

    @Test
    void groupClosesAllLeasesAndRejectsPostClosePublish() {
        final Object a = new Object();
        final Object b = new Object();
        final HostSlotRegistry.Group group = HostSlotRegistry.newGroup();
        group.publish(KEY_A, a);
        group.publish(KEY_B, b);
        assertEquals(2, group.size());
        assertEquals(Optional.of(a), HostSlotRegistry.get(KEY_A, Object.class));
        assertEquals(Optional.of(b), HostSlotRegistry.get(KEY_B, Object.class));

        group.close();
        assertNull(HostSlotRegistry.get(KEY_A));
        assertNull(HostSlotRegistry.get(KEY_B));
        assertThrows(IllegalStateException.class, () -> group.publish(KEY_A, a));
    }

    @Test
    void interoperatesWithSlotBridgeEmitterBytecode() throws Throwable {
        final String className = HostAccessorFactory.hiddenClassName(HostSlotRegistryTest.class, "SlotBridgeProbe");
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, className, null, "java/lang/Object", new String[] {
                    "java/util/function/Predicate"
                });
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor test = cw.visitMethod(Opcodes.ACC_PUBLIC, "test", "(Ljava/lang/Object;)Z", null, null);
        test.visitCode();
        final Label fallback = new Label();
        SlotBridgeEmitter.emitPredicateConsult(test, Opcodes.V17, KEY_A, fallback);
        test.visitVarInsn(Opcodes.ALOAD, 1);
        SlotBridgeEmitter.emitTest(test);
        test.visitInsn(Opcodes.IRETURN);
        test.visitLabel(fallback);
        test.visitInsn(Opcodes.POP);
        test.visitInsn(Opcodes.ICONST_0);
        test.visitInsn(Opcodes.IRETURN);
        test.visitMaxs(0, 0);
        test.visitEnd();
        cw.visitEnd();

        @SuppressWarnings("unchecked")
        final Predicate<Object> probe =
                HostAccessorFactory.defineHiddenInstance(HostSlotRegistryTest.class, cw.toByteArray(), Predicate.class);

        final Predicate<Object> callback = "ok"::equals;
        // Delayed publish: invoking before publish must not cache null permanently.
        assertFalse(probe.test("ok"));
        try (HostSlotRegistry.Lease ignored = HostSlotRegistry.publish(KEY_A, callback)) {
            assertTrue(probe.test("ok"));
            assertFalse(probe.test("no"));
        }
        // Same woven Java 17 class immediately falls back after Lease.close() without retransform.
        assertFalse(probe.test("ok"));

        // Re-publishing under the same key immediately activates on the same woven class.
        final Predicate<Object> replacement = "yes"::equals;
        try (HostSlotRegistry.Lease ignored = HostSlotRegistry.publish(KEY_A, replacement)) {
            assertFalse(probe.test("ok"));
            assertTrue(probe.test("yes"));
        }
        assertFalse(probe.test("yes"));
        assertTrue(MethodHandles.lookup().lookupClass() == HostSlotRegistryTest.class);
    }

    @Test
    void putAllPutIfAbsentAndPropertiesOverloadsStaySynchronized() {
        final Object v1 = new Object();
        final Object v2 = new Object();
        final Object v3 = new Object();
        assertNull(HostSlotRegistry.putIfAbsent(KEY_A, v1));
        assertSame(v1, HostSlotRegistry.putIfAbsent(KEY_A, v2));
        assertSame(v1, HostSlotRegistry.get(KEY_A));

        HostSlotRegistry.putAll(Map.of(KEY_A, v2, KEY_B, v3));
        assertSame(v2, HostSlotRegistry.get(KEY_A));
        assertSame(v3, HostSlotRegistry.get(KEY_B));
        assertFalse(HostSlotRegistry.remove(KEY_A, v1));
        assertSame(v2, HostSlotRegistry.get(KEY_A));
        assertTrue(HostSlotRegistry.remove(KEY_A, v2));
        assertNull(HostSlotRegistry.get(KEY_A));

        final Properties isolated = new Properties();
        assertNull(HostSlotRegistry.put(isolated, KEY_A, v1));
        assertSame(v1, isolated.get(KEY_A));
        assertNull(HostSlotRegistry.get(KEY_A));
        assertTrue(HostSlotRegistry.remove(isolated, KEY_A, v1));
        assertNull(isolated.get(KEY_A));
    }

    @Test
    void systemSetPropertiesReplacementRepublishesResolverAndPreservesCellContinuity() throws Throwable {
        final Predicate<Object> probeResolvedBefore = defineHiddenPredicateProbe("SetPropsBeforeProbe", KEY_A);
        final Predicate<Object> probeResolvedAfter = defineHiddenPredicateProbe("SetPropsAfterProbe", KEY_A);
        final Predicate<Object> probeResolvedAfterReadOnly = defineHiddenPredicateProbe("SetPropsAfterGetProbe", KEY_A);

        // Resolve first probe's condy before System.setProperties replacement.
        assertFalse(probeResolvedBefore.test("ok"));

        final Properties original = System.getProperties();
        try {
            // Replace System.getProperties() with a brand-new empty Properties instance.
            System.setProperties(new Properties());
            assertNull(System.getProperties().get(HostSlotRegistry.SLOT_CELL_RESOLVER_PROPERTY));

            // Any HostSlotRegistry access (even read-only) safely re-publishes the resolver so an
            // unresolved Java 17 woven class does not fail with BootstrapMethodError.
            assertNull(HostSlotRegistry.get(KEY_A));
            assertFalse(probeResolvedAfterReadOnly.test("ok"));

            // Replace System.getProperties() again and publish directly via HostSlotRegistry.publish.
            System.setProperties(new Properties());
            final Predicate<Object> callback = "ok"::equals;
            try (HostSlotRegistry.Lease ignored = HostSlotRegistry.publish(KEY_A, callback)) {
                assertTrue(probeResolvedBefore.test("ok"));
                assertTrue(probeResolvedAfter.test("ok"));
                assertTrue(probeResolvedAfterReadOnly.test("ok"));
                assertFalse(probeResolvedAfter.test("no"));
            }
            assertFalse(probeResolvedBefore.test("ok"));
            assertFalse(probeResolvedAfter.test("ok"));
            assertFalse(probeResolvedAfterReadOnly.test("ok"));
        } finally {
            System.setProperties(original);
            HostSlotRegistry.ensureCellResolverPublished();
        }
    }

    @Test
    void concurrentBackingPropertiesLockAndDirectRegistryMutationsDoNotDeadlock() throws Throwable {
        final Predicate<Object> probeA = defineHiddenPredicateProbe("DeadlockProbeA", KEY_A);
        final Predicate<Object> probeB = defineHiddenPredicateProbe("DeadlockProbeB", KEY_B);
        final Predicate<Object> cbA = "a"::equals;
        final Predicate<Object> cbB = "b"::equals;

        final int iterations = 400;
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            final Future<?> bridgeThread = pool.submit(() -> {
                awaitLatch(start);
                for (int i = 0; i < iterations; i++) {
                    final Properties properties = HostSlotRegistry.backingProperties();
                    synchronized (properties) {
                        HostSlotRegistry.put(properties, KEY_A, cbA);
                        HostSlotRegistry.remove(properties, KEY_A, cbA);
                    }
                }
            });
            final Future<?> directThread = pool.submit(() -> {
                awaitLatch(start);
                for (int i = 0; i < iterations; i++) {
                    try (HostSlotRegistry.Lease ignored = HostSlotRegistry.publish(KEY_B, cbB)) {
                        HostSlotRegistry.putIfAbsent(KEY_A, cbA);
                        HostSlotRegistry.remove(KEY_A, cbA);
                    }
                }
            });
            final Future<?> readerThread = pool.submit(() -> {
                awaitLatch(start);
                for (int i = 0; i < iterations; i++) {
                    probeA.test("a");
                    probeB.test("b");
                }
            });

            start.countDown();
            bridgeThread.get(10, TimeUnit.SECONDS);
            directThread.get(10, TimeUnit.SECONDS);
            readerThread.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    private static void awaitLatch(final CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    @Test
    void lazyInitializerRunsOnceOnFirstSlotCellResolutionBeforeReadingPublishedValue() throws Throwable {
        final Predicate<Object> probe = defineHiddenPredicateProbe("LazyInitOnceProbe", KEY_A);
        final java.util.concurrent.atomic.AtomicInteger initCalls = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicReference<HostSlotRegistry.Lease> publishedLease =
                new java.util.concurrent.atomic.AtomicReference<>();

        final AutoCloseable registration = HostSlotRegistry.registerLazyInitializer(KEY_A, () -> {
            if (initCalls.incrementAndGet() == 1) {
                publishedLease.set(HostSlotRegistry.publish(KEY_A, (Predicate<Object>) "ok"::equals));
            }
        });
        try {
            assertEquals(0, initCalls.get(), "registering a lazy initializer must not invoke it eagerly");
            assertTrue(probe.test("ok"), "first slot invocation must materialize and observe published callback");
            assertFalse(probe.test("no"));
            assertEquals(1, initCalls.get(), "subsequent invocations must use cached condy cell");
        } finally {
            registration.close();
            final HostSlotRegistry.Lease lease = publishedLease.get();
            if (lease != null) {
                lease.close();
            }
        }
    }

    @Test
    void closedLazyInitializerDoesNotRunOnSlotResolution() throws Throwable {
        final Predicate<Object> probe = defineHiddenPredicateProbe("LazyInitClosedProbe", KEY_A);
        final java.util.concurrent.atomic.AtomicInteger initCalls = new java.util.concurrent.atomic.AtomicInteger();
        final AutoCloseable registration = HostSlotRegistry.registerLazyInitializer(KEY_A, initCalls::incrementAndGet);
        registration.close();

        assertFalse(probe.test("ok"));
        assertEquals(0, initCalls.get(), "closed lazy initializer must not execute");
    }

    @Test
    void concurrentFirstSlotResolutionWithLazyInitializerDoesNotDeadlock() throws Throwable {
        final Predicate<Object> probeA = defineHiddenPredicateProbe("LazyConcurrentProbeA", KEY_A);
        final Predicate<Object> probeB = defineHiddenPredicateProbe("LazyConcurrentProbeB", KEY_A);
        final java.util.concurrent.atomic.AtomicInteger initCalls = new java.util.concurrent.atomic.AtomicInteger();
        final Object initLock = new Object();
        final java.util.concurrent.atomic.AtomicReference<HostSlotRegistry.Lease> publishedLease =
                new java.util.concurrent.atomic.AtomicReference<>();

        final AutoCloseable registration = HostSlotRegistry.registerLazyInitializer(KEY_A, () -> {
            synchronized (initLock) {
                if (publishedLease.get() == null) {
                    initCalls.incrementAndGet();
                    publishedLease.set(HostSlotRegistry.publish(KEY_A, (Predicate<Object>) "ok"::equals));
                }
            }
        });
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<Boolean> f1 = pool.submit(() -> {
                awaitLatch(start);
                return probeA.test("ok");
            });
            final Future<Boolean> f2 = pool.submit(() -> {
                awaitLatch(start);
                return probeB.test("ok");
            });
            start.countDown();
            assertTrue(f1.get(10, TimeUnit.SECONDS));
            assertTrue(f2.get(10, TimeUnit.SECONDS));
            assertEquals(1, initCalls.get());
        } finally {
            pool.shutdownNow();
            registration.close();
            final HostSlotRegistry.Lease lease = publishedLease.get();
            if (lease != null) {
                lease.close();
            }
        }
    }

    @SuppressWarnings("unchecked")
    @Test
    void doesNotDependOnJavaUtilLoggingDuringPremainInitialization() {
        for (final var field : HostSlotRegistry.class.getDeclaredFields()) {
            assertFalse(
                    field.getType().getName().startsWith("java.util.logging."),
                    "HostSlotRegistry must not initialize java.util.logging in premain before Cubism sets log4j-jul");
        }
    }

    private static Predicate<Object> defineHiddenPredicateProbe(final String simpleName, final String key)
            throws Throwable {
        final String className = HostAccessorFactory.hiddenClassName(HostSlotRegistryTest.class, simpleName);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, className, null, "java/lang/Object", new String[] {
                    "java/util/function/Predicate"
                });
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor test = cw.visitMethod(Opcodes.ACC_PUBLIC, "test", "(Ljava/lang/Object;)Z", null, null);
        test.visitCode();
        final Label fallback = new Label();
        SlotBridgeEmitter.emitPredicateConsult(test, Opcodes.V17, key, fallback);
        test.visitVarInsn(Opcodes.ALOAD, 1);
        SlotBridgeEmitter.emitTest(test);
        test.visitInsn(Opcodes.IRETURN);
        test.visitLabel(fallback);
        test.visitInsn(Opcodes.POP);
        test.visitInsn(Opcodes.ICONST_0);
        test.visitInsn(Opcodes.IRETURN);
        test.visitMaxs(0, 0);
        test.visitEnd();
        cw.visitEnd();

        return HostAccessorFactory.defineHiddenInstance(HostSlotRegistryTest.class, cw.toByteArray(), Predicate.class);
    }
}
