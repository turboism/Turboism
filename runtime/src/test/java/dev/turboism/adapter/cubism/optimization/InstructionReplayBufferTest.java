package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class InstructionReplayBufferTest {

    @Test
    void recordsAndReplaysAllSupportedInstructionsInOrder() {
        final InstructionReplayBuffer buffer = new InstructionReplayBuffer();
        assertTrue(buffer.isEmpty());
        assertEquals(0, buffer.size());
        assertNull(buffer.peekFirst());

        final Label l1 = new Label();
        final Label l2 = new Label();
        final Handle bsm = new Handle(Opcodes.H_INVOKESTATIC, "pkg/Bsm", "boot", "()V", false);
        final Object[] bsmArgs = {"arg0"};
        final Object[] locals = {"java/lang/Object"};
        final Object[] stack = {Opcodes.INTEGER};
        final Label[] switchLabels = {l2};
        final int[] switchKeys = {42};

        final InstructionReplayBuffer.Entry first = buffer.recordVarInsn(Opcodes.ALOAD, 1);
        buffer.recordInsn(Opcodes.DUP);
        buffer.recordIntInsn(Opcodes.BIPUSH, 7);
        buffer.recordTypeInsn(Opcodes.CHECKCAST, "java/lang/String");
        buffer.recordFieldInsn(Opcodes.GETFIELD, "pkg/Foo", "bar", "I");
        buffer.recordMethodInsn(Opcodes.INVOKEVIRTUAL, "pkg/Foo", "baz", "(I)V", false);
        buffer.recordInvokeDynamicInsn("dyn", "()V", bsm, bsmArgs);
        buffer.recordJumpInsn(Opcodes.IFEQ, l1);
        buffer.recordLabel(l1);
        buffer.recordFrame(Opcodes.F_NEW, 1, locals, 1, stack);
        buffer.recordLdcInsn("const");
        buffer.recordIincInsn(2, 1);
        buffer.recordTableSwitchInsn(0, 0, l1, switchLabels);
        buffer.recordLookupSwitchInsn(l1, switchKeys, switchLabels);
        buffer.recordMultiANewArrayInsn("[[I", 2);
        buffer.recordLineNumber(123, l1);
        buffer.recordLocalVariable("x", "I", null, l1, l2, 2);
        buffer.recordMaxs(4, 5);

        // Mutating caller arrays after recording must not affect buffered entries.
        bsmArgs[0] = "mutated";
        locals[0] = "mutated";
        stack[0] = Opcodes.DOUBLE;
        switchLabels[0] = l1;
        switchKeys[0] = -1;

        assertEquals(18, buffer.size());
        assertFalse(buffer.isEmpty());
        assertEquals(first, buffer.peekFirst());
        assertTrue(first.isVarInsn());
        assertEquals(Opcodes.ALOAD, first.opcode());
        assertEquals(1, first.operand());

        final List<String> replayed = new ArrayList<>();
        buffer.replayAndClear(recordingVisitor(replayed));
        assertTrue(buffer.isEmpty());
        assertEquals(
                List.of(
                        "var:" + Opcodes.ALOAD + ":1",
                        "insn:" + Opcodes.DUP,
                        "int:" + Opcodes.BIPUSH + ":7",
                        "type:" + Opcodes.CHECKCAST + ":java/lang/String",
                        "field:" + Opcodes.GETFIELD + ":pkg/Foo.bar:I",
                        "method:" + Opcodes.INVOKEVIRTUAL + ":pkg/Foo.baz(I)V:false",
                        "indy:dyn:()V:arg0",
                        "jump:" + Opcodes.IFEQ,
                        "label",
                        "frame:" + Opcodes.F_NEW + ":1:java/lang/Object:1:" + Opcodes.INTEGER,
                        "ldc:const",
                        "iinc:2:1",
                        "tableswitch:0:0:1",
                        "lookupswitch:42",
                        "multianewarray:[[I:2",
                        "line:123",
                        "local:x:I:2",
                        "maxs:4:5"),
                replayed);
    }

    @Test
    void supportsRangeReplaySlidingWindowAndClear() {
        final InstructionReplayBuffer buffer = new InstructionReplayBuffer(4);
        buffer.recordInsn(Opcodes.ICONST_0);
        buffer.recordInsn(Opcodes.ICONST_1);
        buffer.recordInsn(Opcodes.ICONST_2);

        final List<String> rangeOut = new ArrayList<>();
        buffer.replayRange(1, 3, recordingVisitor(rangeOut));
        assertEquals(List.of("insn:" + Opcodes.ICONST_1, "insn:" + Opcodes.ICONST_2), rangeOut);
        assertEquals(3, buffer.size());

        final List<String> firstOut = new ArrayList<>();
        buffer.replayFirst(recordingVisitor(firstOut));
        assertEquals(List.of("insn:" + Opcodes.ICONST_0), firstOut);
        assertEquals(2, buffer.size());
        assertEquals(Opcodes.ICONST_1, buffer.get(0).opcode());
        assertEquals(Opcodes.ICONST_2, buffer.get(1).opcode());

        buffer.clear();
        assertTrue(buffer.isEmpty());
        assertThrows(IllegalStateException.class, () -> buffer.replayFirst(recordingVisitor(firstOut)));
        assertThrows(IndexOutOfBoundsException.class, () -> buffer.get(0));
        assertThrows(IndexOutOfBoundsException.class, () -> buffer.replayRange(0, 1, recordingVisitor(firstOut)));
    }

    private static MethodVisitor recordingVisitor(final List<String> out) {
        return new MethodVisitor(Opcodes.ASM9) {
            @Override
            public void visitInsn(final int opcode) {
                out.add("insn:" + opcode);
            }

            @Override
            public void visitIntInsn(final int opcode, final int operand) {
                out.add("int:" + opcode + ":" + operand);
            }

            @Override
            public void visitVarInsn(final int opcode, final int varIndex) {
                out.add("var:" + opcode + ":" + varIndex);
            }

            @Override
            public void visitTypeInsn(final int opcode, final String type) {
                out.add("type:" + opcode + ":" + type);
            }

            @Override
            public void visitFieldInsn(
                    final int opcode, final String owner, final String name, final String descriptor) {
                out.add("field:" + opcode + ":" + owner + "." + name + ":" + descriptor);
            }

            @Override
            public void visitMethodInsn(
                    final int opcode,
                    final String owner,
                    final String name,
                    final String descriptor,
                    final boolean isInterface) {
                out.add("method:" + opcode + ":" + owner + "." + name + descriptor + ":" + isInterface);
            }

            @Override
            public void visitInvokeDynamicInsn(
                    final String name,
                    final String descriptor,
                    final Handle bootstrapMethodHandle,
                    final Object... bootstrapMethodArguments) {
                out.add("indy:" + name + ":" + descriptor + ":" + bootstrapMethodArguments[0]);
            }

            @Override
            public void visitJumpInsn(final int opcode, final Label label) {
                out.add("jump:" + opcode);
            }

            @Override
            public void visitLabel(final Label label) {
                out.add("label");
            }

            @Override
            public void visitFrame(
                    final int type,
                    final int numLocal,
                    final Object[] local,
                    final int numStack,
                    final Object[] stack) {
                out.add("frame:" + type + ":" + numLocal + ":" + local[0] + ":" + numStack + ":" + stack[0]);
            }

            @Override
            public void visitLdcInsn(final Object value) {
                out.add("ldc:" + value);
            }

            @Override
            public void visitIincInsn(final int varIndex, final int increment) {
                out.add("iinc:" + varIndex + ":" + increment);
            }

            @Override
            public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
                out.add("tableswitch:" + min + ":" + max + ":" + labels.length);
            }

            @Override
            public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
                out.add("lookupswitch:" + keys[0]);
            }

            @Override
            public void visitMultiANewArrayInsn(final String descriptor, final int numDimensions) {
                out.add("multianewarray:" + descriptor + ":" + numDimensions);
            }

            @Override
            public void visitLineNumber(final int line, final Label start) {
                out.add("line:" + line);
            }

            @Override
            public void visitLocalVariable(
                    final String name,
                    final String descriptor,
                    final String signature,
                    final Label start,
                    final Label end,
                    final int index) {
                out.add("local:" + name + ":" + descriptor + ":" + index);
            }

            @Override
            public void visitMaxs(final int maxStack, final int maxLocals) {
                out.add("maxs:" + maxStack + ":" + maxLocals);
            }
        };
    }
}
