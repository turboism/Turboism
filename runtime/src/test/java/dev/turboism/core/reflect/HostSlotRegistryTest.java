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
}
