package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class DynamicLocalAllocatorTest {

    @Test
    void allocatesSingleAndWideSlotsAboveHostMaxLocalsWithMargin() {
        final BytecodeContractTable.ScratchSlotSpec spec =
                new BytecodeContractTable.ScratchSlotSpec(6, 2, List.of(), Map.of());
        final DynamicLocalAllocator allocator = DynamicLocalAllocator.above(10, spec);

        assertEquals(12, allocator.startSlot());
        assertEquals(12, allocator.allocateInt());
        assertEquals(13, allocator.allocateRef());
        assertEquals(14, allocator.allocateDouble()); // occupies 14 and 15
        assertEquals(16, allocator.allocateLong()); // occupies 16 and 17
        assertEquals(6, allocator.allocatedSlots());
        assertEquals(18, allocator.maxLocals());
    }

    @Test
    void failsClosedWhenBudgetIsExceeded() {
        final BytecodeContractTable.ScratchSlotSpec spec =
                new BytecodeContractTable.ScratchSlotSpec(2, 0, List.of(), Map.of());
        final DynamicLocalAllocator allocator = DynamicLocalAllocator.above(4, spec);

        assertEquals(4, allocator.allocateInt());
        assertEquals(5, allocator.allocateFloat());
        assertThrows(IllegalStateException.class, allocator::allocateInt);
    }

    @Test
    void scansHostMethodMaxLocalsFromClassBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/example/Host", null, "java/lang/Object", null);
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "work", "(I)V", null, null);
        mv.visitCode();
        mv.visitLdcInsn(42.0d);
        mv.visitVarInsn(Opcodes.DSTORE, 5); // double at slots 5 and 6 -> maxLocals >= 7
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        final int scanned = DynamicLocalAllocator.scanMaxLocals(cw.toByteArray(), "work", "(I)V");
        assertTrue(scanned >= 7, "Expected scanned maxLocals >= 7 but got " + scanned);
    }
}
