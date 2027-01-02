package dev.turboism.adapter.cubism.optimization.warpdeform.weave;

import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.ARRAYS_COPY_OF_DESCRIPTOR;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.ARRAYS_COPY_OF_METHOD;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.ARRAYS_OWNER;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.CONTRACT_ID;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.INVOKE_EXACT_METHOD;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.METHOD_HANDLE_OWNER;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.THROWABLE_OWNER;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.emitActiveSlotCheck;

import dev.turboism.adapter.cubism.optimization.DynamicLocalAllocator;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformHostDescriptors;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformSlotNames;
import dev.turboism.adapter.cubism.weaving.SlotBridgeEmitter;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Warp-deformer and Bezier grid ASM {@link MethodVisitor} adapters for {@code WarpDeformEditTransformer}.
 */
public final class WarpDeformCoreMethodAdapters {

    private static final String SYSTEM_OWNER = "java/lang/System";
    private static final String BOOLEAN_OWNER = "java/lang/Boolean";
    private static final String BOOLEAN_FALSE_FIELD = "FALSE";
    private static final String BOOLEAN_DESCRIPTOR = "Ljava/lang/Boolean;";
    private static final String SYSTEM_ARRAYCOPY_METHOD = "arraycopy";
    private static final String SYSTEM_ARRAYCOPY_DESCRIPTOR = "(Ljava/lang/Object;ILjava/lang/Object;II)V";
    private static final String POSITIONS_FIELD_NAME = "positions";
    private static final String POSITIONS_FIELD_DESCRIPTOR = "[F";
    private static final String MH_GET01_EX_QUAD_DESC = "(Ljava/lang/Object;FFLjava/lang/Object;[F)Ljava/lang/Object;";
    private static final String MH_INVERSE_QUAD_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String MH_GRID_IS_INSIDE_DESC = "(Ljava/lang/Object;Ljava/lang/Object;Z)I";
    private static final String MH_CREATE_BEZIER_DESC = "(Ljava/lang/Object;II)[F";

    private WarpDeformCoreMethodAdapters() {}

    /** Internal type {@code ReinitAdapter}. */
    public static final class ReinitAdapter extends MethodVisitor {

        private final int classVersion;
        private final DynamicLocalAllocator locals;
        private final int srcLocal;
        private final int lenLocal;
        private final int dstLocal;

        /**
         * Creates a {@code ReinitAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         * @param locals locals
         */
        public ReinitAdapter(final MethodVisitor out, final int classVersion, final DynamicLocalAllocator locals) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.locals = locals;
            this.srcLocal = locals.allocateRef();
            this.lenLocal = locals.allocateInt();
            this.dstLocal = locals.allocateRef();
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            if (opcode == Opcodes.INVOKESTATIC
                    && ARRAYS_OWNER.equals(owner)
                    && ARRAYS_COPY_OF_METHOD.equals(name)
                    && ARRAYS_COPY_OF_DESCRIPTOR.equals(desc)) {
                final Label fallback = new Label();
                final Label done = new Label();
                super.visitVarInsn(Opcodes.ISTORE, lenLocal);
                super.visitVarInsn(Opcodes.ASTORE, srcLocal);
                emitActiveSlotCheck(mv, classVersion, fallback);
                super.visitVarInsn(Opcodes.ALOAD, 0);
                super.visitFieldInsn(
                        Opcodes.GETFIELD,
                        WarpDeformHostDescriptors.WARP_FORM_OWNER,
                        POSITIONS_FIELD_NAME,
                        POSITIONS_FIELD_DESCRIPTOR);
                super.visitInsn(Opcodes.DUP);
                super.visitVarInsn(Opcodes.ASTORE, dstLocal);
                super.visitJumpInsn(Opcodes.IFNULL, fallback);
                super.visitVarInsn(Opcodes.ALOAD, dstLocal);
                super.visitVarInsn(Opcodes.ALOAD, srcLocal);
                super.visitJumpInsn(Opcodes.IF_ACMPEQ, fallback);
                super.visitVarInsn(Opcodes.ALOAD, dstLocal);
                super.visitInsn(Opcodes.ARRAYLENGTH);
                super.visitVarInsn(Opcodes.ILOAD, lenLocal);
                super.visitJumpInsn(Opcodes.IF_ICMPNE, fallback);
                super.visitVarInsn(Opcodes.ALOAD, srcLocal);
                super.visitInsn(Opcodes.ICONST_0);
                super.visitVarInsn(Opcodes.ALOAD, dstLocal);
                super.visitInsn(Opcodes.ICONST_0);
                super.visitVarInsn(Opcodes.ILOAD, lenLocal);
                super.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        SYSTEM_OWNER,
                        SYSTEM_ARRAYCOPY_METHOD,
                        SYSTEM_ARRAYCOPY_DESCRIPTOR,
                        false);
                super.visitVarInsn(Opcodes.ALOAD, dstLocal);
                super.visitJumpInsn(Opcodes.GOTO, done);
                super.visitLabel(fallback);
                super.visitVarInsn(Opcodes.ALOAD, srcLocal);
                super.visitVarInsn(Opcodes.ILOAD, lenLocal);
                super.visitMethodInsn(opcode, owner, name, desc, itf);
                super.visitLabel(done);
                return;
            }
            super.visitMethodInsn(opcode, owner, name, desc, itf);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            super.visitMaxs(maxStack, Math.max(maxLocals, locals.maxLocals()));
        }
    }

    /** Internal type {@code EntrySlotIntBoolAdapter}. */
    public static final class EntrySlotIntBoolAdapter extends MethodVisitor {

        private final int classVersion;
        private final String slotKey;
        private final String mhDesc;
        private final int[] argSlots;

        /**
         * Creates a {@code EntrySlotIntBoolAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         * @param slotKey slotKey
         * @param mhDesc mhDesc
         * @param argSlots argSlots
         */
        public EntrySlotIntBoolAdapter(
                final MethodVisitor out,
                final int classVersion,
                final String slotKey,
                final String mhDesc,
                final int[] argSlots) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.slotKey = slotKey;
            this.mhDesc = mhDesc;
            this.argSlots = argSlots;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label handler = new Label();
            final Label notHandle = new Label();
            final Label negative = new Label();
            final Label fallback = new Label();
            mv.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
            mv.visitLabel(tryStart);
            SlotBridgeEmitter.emitMethodHandleConsult(mv, classVersion, slotKey, notHandle);
            for (final int slot : argSlots) {
                mv.visitVarInsn(Opcodes.ALOAD, slot);
            }
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, mhDesc, false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitJumpInsn(Opcodes.IFLT, negative);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(negative);
            mv.visitInsn(Opcodes.POP);
            mv.visitJumpInsn(Opcodes.GOTO, fallback);
            mv.visitLabel(notHandle);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(tryEnd);
            mv.visitJumpInsn(Opcodes.GOTO, fallback);
            mv.visitLabel(handler);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(fallback);
        }
    }

    /** Internal type {@code EntryVoidBoolGateAdapter}. */
    public static final class EntryVoidBoolGateAdapter extends MethodVisitor {

        private final int classVersion;
        private final String slotKey;
        private final String mhDesc;
        private final int[] argSlots;
        private final int[] loadOpcodes;

        /**
         * Creates a {@code EntryVoidBoolGateAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         * @param slotKey slotKey
         * @param mhDesc mhDesc
         * @param argSlots argSlots
         * @param loadOpcodes loadOpcodes
         */
        public EntryVoidBoolGateAdapter(
                final MethodVisitor out,
                final int classVersion,
                final String slotKey,
                final String mhDesc,
                final int[] argSlots,
                final int[] loadOpcodes) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.slotKey = slotKey;
            this.mhDesc = mhDesc;
            this.argSlots = argSlots;
            this.loadOpcodes = loadOpcodes;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label handler = new Label();
            final Label notHandle = new Label();
            final Label fallback = new Label();
            mv.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
            mv.visitLabel(tryStart);
            SlotBridgeEmitter.emitMethodHandleConsult(mv, classVersion, slotKey, notHandle);
            for (int i = 0; i < argSlots.length; i++) {
                mv.visitVarInsn(loadOpcodes[i], argSlots[i]);
            }
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, mhDesc, false);
            mv.visitJumpInsn(Opcodes.IFEQ, fallback);
            mv.visitInsn(Opcodes.RETURN);
            mv.visitLabel(notHandle);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(tryEnd);
            mv.visitJumpInsn(Opcodes.GOTO, fallback);
            mv.visitLabel(handler);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(fallback);
        }
    }

    /** Internal type {@code EntryNonNullResultAdapter}. */
    public static final class EntryNonNullResultAdapter extends MethodVisitor {

        private final int classVersion;
        private final String slotKey;
        private final String mhDesc;
        private final int[] argSlots;
        private final int[] loadOpcodes;
        private final String castOwner;

        /**
         * Creates a {@code EntryNonNullResultAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         * @param slotKey slotKey
         * @param mhDesc mhDesc
         * @param argSlots argSlots
         * @param loadOpcodes loadOpcodes
         * @param castOwner castOwner
         */
        public EntryNonNullResultAdapter(
                final MethodVisitor out,
                final int classVersion,
                final String slotKey,
                final String mhDesc,
                final int[] argSlots,
                final int[] loadOpcodes,
                final String castOwner) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.slotKey = slotKey;
            this.mhDesc = mhDesc;
            this.argSlots = argSlots;
            this.loadOpcodes = loadOpcodes;
            this.castOwner = castOwner;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label handler = new Label();
            final Label notHandle = new Label();
            final Label fallback = new Label();
            mv.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
            mv.visitLabel(tryStart);
            SlotBridgeEmitter.emitMethodHandleConsult(mv, classVersion, slotKey, notHandle);
            for (int i = 0; i < argSlots.length; i++) {
                mv.visitVarInsn(loadOpcodes[i], argSlots[i]);
            }
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, mhDesc, false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitJumpInsn(Opcodes.IFNULL, notHandle);
            if (castOwner != null) {
                mv.visitTypeInsn(Opcodes.CHECKCAST, castOwner);
            }
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(notHandle);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(tryEnd);
            mv.visitJumpInsn(Opcodes.GOTO, fallback);
            mv.visitLabel(handler);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(fallback);
        }
    }

    /** Internal type {@code Get01ExQuadAdapter}. */
    public static final class Get01ExQuadAdapter extends MethodVisitor {

        private final int classVersion;

        /**
         * Creates a {@code Get01ExQuadAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         */
        public Get01ExQuadAdapter(final MethodVisitor out, final int classVersion) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final BytecodeContractTable.MethodContract methodContract =
                    BytecodeContractTable.load(CONTRACT_ID).method("get01ExQuad");
            final int arg4Slot = methodContract.hostSlot("arg4");
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label handler = new Label();
            final Label notHandle = new Label();
            final Label fallback = new Label();
            mv.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
            mv.visitLabel(tryStart);
            SlotBridgeEmitter.emitMethodHandleConsult(
                    mv, classVersion, WarpDeformSlotNames.GET01_EX_QUAD_PROPERTY, notHandle);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.FLOAD, 1);
            mv.visitVarInsn(Opcodes.FLOAD, 2);
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitVarInsn(Opcodes.ALOAD, arg4Slot);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, MH_GET01_EX_QUAD_DESC, false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitFieldInsn(Opcodes.GETSTATIC, BOOLEAN_OWNER, BOOLEAN_FALSE_FIELD, BOOLEAN_DESCRIPTOR);
            mv.visitJumpInsn(Opcodes.IF_ACMPEQ, notHandle);
            mv.visitTypeInsn(Opcodes.CHECKCAST, POSITIONS_FIELD_DESCRIPTOR);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(notHandle);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(tryEnd);
            mv.visitJumpInsn(Opcodes.GOTO, fallback);
            mv.visitLabel(handler);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(fallback);
        }
    }

    /** Internal type {@code InverseQuadAdapter}. */
    public static final class InverseQuadAdapter extends MethodVisitor {

        private final int classVersion;

        /**
         * Creates a {@code InverseQuadAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         */
        public InverseQuadAdapter(final MethodVisitor out, final int classVersion) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label handler = new Label();
            final Label notHandle = new Label();
            final Label fallback = new Label();
            mv.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
            mv.visitLabel(tryStart);
            SlotBridgeEmitter.emitMethodHandleConsult(
                    mv, classVersion, WarpDeformSlotNames.INVERSE_QUAD_PROPERTY, notHandle);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, MH_INVERSE_QUAD_DESC, false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitJumpInsn(Opcodes.IFNULL, notHandle);
            mv.visitTypeInsn(Opcodes.CHECKCAST, WarpDeformHostDescriptors.GVECTOR2_OWNER);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(notHandle);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(tryEnd);
            mv.visitJumpInsn(Opcodes.GOTO, fallback);
            mv.visitLabel(handler);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(fallback);
        }
    }

    /** Internal type {@code GridIsInsideAdapter}. */
    public static final class GridIsInsideAdapter extends MethodVisitor {

        private final int classVersion;

        /**
         * Creates a {@code GridIsInsideAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         */
        public GridIsInsideAdapter(final MethodVisitor out, final int classVersion) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label handler = new Label();
            final Label notHandle = new Label();
            final Label negative = new Label();
            final Label fallback = new Label();
            mv.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
            mv.visitLabel(tryStart);
            SlotBridgeEmitter.emitMethodHandleConsult(
                    mv, classVersion, WarpDeformSlotNames.GRID_TRANSFORM_IS_INSIDE_PROPERTY, notHandle);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ILOAD, 2);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, MH_GRID_IS_INSIDE_DESC, false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitJumpInsn(Opcodes.IFLT, negative);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(negative);
            mv.visitInsn(Opcodes.POP);
            mv.visitJumpInsn(Opcodes.GOTO, fallback);
            mv.visitLabel(notHandle);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(tryEnd);
            mv.visitJumpInsn(Opcodes.GOTO, fallback);
            mv.visitLabel(handler);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(fallback);
        }
    }

    /** Internal type {@code CreatePointsOnBezierAdapter}. */
    public static final class CreatePointsOnBezierAdapter extends MethodVisitor {

        private final int classVersion;

        /**
         * Creates a {@code CreatePointsOnBezierAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         */
        public CreatePointsOnBezierAdapter(final MethodVisitor out, final int classVersion) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label handler = new Label();
            final Label notHandle = new Label();
            final Label fallback = new Label();
            mv.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
            mv.visitLabel(tryStart);
            SlotBridgeEmitter.emitMethodHandleConsult(
                    mv, classVersion, WarpDeformSlotNames.CREATE_POINTS_ON_BEZIER_PROPERTY, notHandle);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ILOAD, 1);
            mv.visitVarInsn(Opcodes.ILOAD, 2);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, MH_CREATE_BEZIER_DESC, false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitJumpInsn(Opcodes.IFNULL, notHandle);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(notHandle);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(tryEnd);
            mv.visitJumpInsn(Opcodes.GOTO, fallback);
            mv.visitLabel(handler);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(fallback);
        }
    }
}
