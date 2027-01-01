package dev.turboism.adapter.cubism.optimization.triangulation;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.InstructionReplayBuffer;
import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.TypePath;

/** Guarded fusion of two reviewed contains/add sites using only the admitted core ASM module. */
final class TriangulationMembershipPatcher implements Opcodes {
    private static final String P = "com/live2d/graphics3d/editableMesh/triangulation/";
    private static final String OWNER = P + OptimizationMeshHostNames.TRIANGULATION_MEMBERSHIP_OWNER;
    private static final String LIST = P + "TriangleList";
    private static final String ARG = "(L" + P + "l;)Z";
    private static final String METHOD = "(L" + P + OptimizationMeshHostNames.TRIANGULATION_MEMBERSHIP_METHOD + P
            + OptimizationMeshHostNames.TRIANGULATION_MEMBERSHIP_METHOD + P + "j;)Ljava/util/List;";

    private TriangulationMembershipPatcher() {}

    static byte[] patch(final byte[] bytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(bytes);
        require(OWNER.equals(reader.getClassName()), "owner");
        final ClassWriter writer = AdapterBytecode.newMaxsWriter();
        final int[] methods = {0};
        reader.accept(
                new ClassVisitor(ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor output = super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (!name.equals(OptimizationMeshHostNames.TRIANGULATION_MEMBERSHIP_METHOD_A)
                                || !descriptor.equals(METHOD)) return output;
                        require(access == (ACC_PUBLIC | ACC_FINAL), "method access");
                        methods[0]++;
                        return new RecordingMethod(output);
                    }
                },
                ClassReader.EXPAND_FRAMES);
        require(methods[0] == 1, "method count");
        return writer.toByteArray();
    }

    // Record only the selected method. Labels retain identity when events are replayed;
    // no host class hierarchy resolution or additional ASM module is needed.
    private static final class RecordingMethod extends MethodVisitor {
        private final InstructionReplayBuffer buffer = new InstructionReplayBuffer();

        RecordingMethod(final MethodVisitor output) {
            super(ASM9, output);
        }

        @Override
        public void visitInsn(final int opcode) {
            buffer.recordInsn(opcode);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            buffer.recordIntInsn(opcode, operand);
        }

        @Override
        public void visitVarInsn(final int opcode, final int variable) {
            buffer.recordVarInsn(opcode, variable);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            buffer.recordTypeInsn(opcode, type);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            buffer.recordFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String descriptor, final boolean itf) {
            buffer.recordMethodInsn(opcode, owner, name, descriptor, itf);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name, final String descriptor, final Handle handle, final Object... arguments) {
            buffer.recordInvokeDynamicInsn(name, descriptor, handle, arguments);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label target) {
            buffer.recordJumpInsn(opcode, target);
        }

        @Override
        public void visitLabel(final Label label) {
            buffer.recordLabel(label);
        }

        @Override
        public void visitFrame(
                final int type, final int nLocal, final Object[] local, final int nStack, final Object[] stack) {
            require(type == F_NEW, "expanded frame required");
            final Object[] locals = java.util.Arrays.copyOf(local, nLocal);
            final Object[] operands = nStack == 0 ? new Object[0] : java.util.Arrays.copyOf(stack, nStack);
            buffer.recordFrame(type, nLocal, locals, nStack, operands);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            buffer.recordLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int variable, final int increment) {
            buffer.recordIincInsn(variable, increment);
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
            buffer.recordTableSwitchInsn(min, max, dflt, labels);
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            buffer.recordLookupSwitchInsn(dflt, keys, labels);
        }

        @Override
        public void visitMultiANewArrayInsn(final String descriptor, final int dimensions) {
            buffer.recordMultiANewArrayInsn(descriptor, dimensions);
        }

        @Override
        public void visitTryCatchBlock(final Label start, final Label end, final Label handler, final String type) {
            throw new IllegalArgumentException("unexpected handlers");
        }

        @Override
        public void visitLocalVariable(
                final String name,
                final String descriptor,
                final String signature,
                final Label start,
                final Label end,
                final int index) {
            buffer.recordLocalVariable(name, descriptor, signature, start, end, index);
        }

        @Override
        public void visitLineNumber(final int line, final Label start) {
            buffer.recordLineNumber(line, start);
        }

        @Override
        public AnnotationVisitor visitInsnAnnotation(
                final int ref, final TypePath path, final String descriptor, final boolean visible) {
            throw new IllegalArgumentException("unexpected instruction annotation");
        }

        @Override
        public AnnotationVisitor visitLocalVariableAnnotation(
                final int ref,
                final TypePath path,
                final Label[] start,
                final Label[] end,
                final int[] index,
                final String descriptor,
                final boolean visible) {
            throw new IllegalArgumentException("unexpected local annotation");
        }

        @Override
        public void visitMaxs(final int stack, final int locals) {
            buffer.recordMaxs(stack, locals);
        }

        @Override
        @SuppressWarnings("ReferenceEquality") // Branch must land at this exact recorded instruction.
        public void visitEnd() {
            final int receiverSlot = BytecodeContractTable.load("triangulation-membership")
                    .method("triangulate")
                    .hostSlot("receiverList");
            final List<InstructionReplayBuffer.Entry> events = buffer.entries();
            final List<InstructionReplayBuffer.Entry> ops = events.stream()
                    .filter(InstructionReplayBuffer.Entry::isInstruction)
                    .toList();
            final Map<InstructionReplayBuffer.Entry, InstructionReplayBuffer.Entry[]> sites = new IdentityHashMap<>();
            for (int i = 2; i + 6 < ops.size(); i++) {
                if (!call(ops.get(i), OptimizationMeshHostNames.TRIANGULATION_MEMBERSHIP_METHOD_C)
                        || ops.get(i + 1).opcode() != IFNE) continue;
                final InstructionReplayBuffer.Entry[] block =
                        ops.subList(i - 2, i + 6).toArray(InstructionReplayBuffer.Entry[]::new);
                require(load(block[0], receiverSlot) && load(block[4], receiverSlot), "receiver local");
                final int argument = sites.isEmpty() ? 7 : 8;
                require(load(block[1], argument) && load(block[5], argument), "argument local");
                require(
                        call(block[6], OptimizationMeshHostNames.TRIANGULATION_MEMBERSHIP_METHOD_A2)
                                && block[7].opcode() == POP,
                        "conditional add");
                require(nextAt(events, block[3].label()) == ops.get(i + 6), "branch skips more than add");
                final InstructionReplayBuffer.Entry frame = frameBefore(events, block[0]);
                require(frame.frameStackCount() == 0, "nonempty join stack");
                for (final Object local : frame.frameLocals())
                    require(!(local instanceof Label), "uninitialized local");
                sites.put(block[0], block);
            }
            require(sites.size() == 2, "exactly two sites required");
            for (final InstructionReplayBuffer.Entry event : events) {
                final InstructionReplayBuffer.Entry[] block = sites.get(event);
                if (block != null) {
                    final InstructionReplayBuffer.Entry frame = frameBefore(events, event);
                    final Object[] frameLocals = frame.frameLocals();
                    final Label original = new Label();
                    mv.visitFieldInsn(
                            GETSTATIC,
                            P + OptimizationMeshHostNames.P_CLASS_SUFFIX,
                            OptimizationMeshHostNames.P_FIELD_A,
                            "L" + P + OptimizationMeshHostNames.P_MEMBER_FRAGMENT);
                    mv.visitMethodInsn(
                            INVOKEVIRTUAL,
                            P + OptimizationMeshHostNames.P_BOOL_CLASS_SUFFIX,
                            OptimizationMeshHostNames.P_BOOL_METHOD_B,
                            "()Z",
                            false);
                    mv.visitJumpInsn(IFNE, original);
                    mv.visitVarInsn(ALOAD, receiverSlot);
                    mv.visitVarInsn(ALOAD, block[1].operand());
                    mv.visitMethodInsn(INVOKEVIRTUAL, LIST, OptimizationMeshHostNames.LIST_ARG_METHOD_A, ARG, false);
                    mv.visitInsn(POP);
                    mv.visitJumpInsn(GOTO, block[3].label());
                    mv.visitLabel(original);
                    mv.visitFrame(F_NEW, frameLocals.length, frameLocals, 0, new Object[0]);
                }
                event.replay(mv);
            }
            super.visitEnd();
        }

        private static InstructionReplayBuffer.Entry frameBefore(
                final List<InstructionReplayBuffer.Entry> events, final InstructionReplayBuffer.Entry at) {
            for (int i = events.indexOf(at) - 1; i >= 0; i--) {
                final InstructionReplayBuffer.Entry event = events.get(i);
                if (event.isFrame()) return event;
                require(!event.isInstruction(), "no frame at site boundary");
            }
            throw new IllegalArgumentException("missing join frame");
        }

        private static InstructionReplayBuffer.Entry nextAt(
                final List<InstructionReplayBuffer.Entry> events, final Label label) {
            boolean seen = false;
            for (final InstructionReplayBuffer.Entry event : events) {
                if (event.isLabel() && event.label() == label) seen = true;
                if (seen && event.isInstruction()) return event;
            }
            throw new IllegalArgumentException("missing target");
        }
    }

    private static boolean load(final InstructionReplayBuffer.Entry event, final int variable) {
        return event.isVarInsn() && event.opcode() == ALOAD && event.operand() == variable;
    }

    private static boolean call(final InstructionReplayBuffer.Entry event, final String name) {
        return event.isMethodInsn()
                && event.opcode() == INVOKEVIRTUAL
                && !event.isInterface()
                && LIST.equals(event.owner())
                && name.equals(event.name())
                && ARG.equals(event.descriptor());
    }

    private static void require(final boolean condition, final String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
