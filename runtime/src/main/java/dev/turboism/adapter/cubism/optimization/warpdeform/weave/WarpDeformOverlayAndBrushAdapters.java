package dev.turboism.adapter.cubism.optimization.warpdeform.weave;

import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.BUFFER_UPLOAD_DESCRIPTOR;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.BUFFER_UPLOAD_METHOD;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.CONTRACT_ID;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.INVOKE_EXACT_METHOD;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.LIST_OWNER;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.METHOD_HANDLE_OWNER;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.SET_ENABLED_DESCRIPTOR;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.SET_ENABLED_METHOD;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.THROWABLE_OWNER;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.WEIGHT_MAP_FIELD;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.emitActiveSlotCheck;

import dev.turboism.adapter.cubism.optimization.DynamicLocalAllocator;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformHostDescriptors;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformSlotNames;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.ActionLegacyAnchors;
import dev.turboism.adapter.cubism.optimization.warpdeform.weave.WarpDeformEditBytecodeScanners.ActionOffsetAnchors;
import dev.turboism.adapter.cubism.weaving.SlotBridgeEmitter;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Overlay draw and deform-brush ASM {@link MethodVisitor} adapters for {@code WarpDeformEditTransformer}.
 */
public final class WarpDeformOverlayAndBrushAdapters {

    /** Field {@code CONTRACT}. */
    public static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final String LIST_SIZE_METHOD = "size";
    private static final String LIST_SIZE_DESCRIPTOR = "()I";
    private static final String LIST_GET_METHOD = "get";
    private static final String LIST_GET_DESCRIPTOR = "(I)Ljava/lang/Object;";
    private static final String RANDOM_ACCESS_OWNER = "java/util/RandomAccess";
    private static final String FLOAT_GETTER_DESCRIPTOR = "()F";
    private static final String GET_POSITIONS_BUFFER_METHOD = "getPositionsBuffer";
    private static final String GET_COLORS_BUFFER_METHOD = "getColorsBuffer";
    private static final String BUFFER_WRAPPER_DESCRIPTOR = "()L" + WarpDeformHostDescriptors.FLOAT_BUFFER_OWNER + ";";
    private static final String MH_SELECTED_UPLOAD_DESC = "(Ljava/lang/Object;Ljava/lang/Object;Z)Z";
    private static final String MH_SOFT_SELECTION_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;[FII)Z";

    private WarpDeformOverlayAndBrushAdapters() {}

    /** Internal type {@code DrawSelectedPointAdapter}. */
    public static final class DrawSelectedPointAdapter extends MethodVisitor {

        private final int classVersion;
        private final DynamicLocalAllocator locals;
        private final int rendererLocal;
        private final int bufferLocal;

        private boolean pendingIsPositions;
        private boolean hasPendingKind;

        /**
         * Creates a {@code DrawSelectedPointAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         * @param locals locals
         */
        public DrawSelectedPointAdapter(
                final MethodVisitor out, final int classVersion, final DynamicLocalAllocator locals) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.locals = locals;
            this.rendererLocal = locals.allocateRef();
            this.bufferLocal = locals.allocateRef();
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && WarpDeformHostDescriptors.GPOINT_RENDERER_OWNER.equals(owner)
                    && BUFFER_WRAPPER_DESCRIPTOR.equals(desc)
                    && (GET_POSITIONS_BUFFER_METHOD.equals(name) || GET_COLORS_BUFFER_METHOD.equals(name))) {
                super.visitInsn(Opcodes.DUP);
                super.visitVarInsn(Opcodes.ASTORE, rendererLocal);
                pendingIsPositions = GET_POSITIONS_BUFFER_METHOD.equals(name);
                hasPendingKind = true;
                super.visitMethodInsn(opcode, owner, name, desc, itf);
                return;
            }
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && WarpDeformHostDescriptors.FLOAT_BUFFER_OWNER.equals(owner)
                    && BUFFER_UPLOAD_METHOD.equals(name)
                    && BUFFER_UPLOAD_DESCRIPTOR.equals(desc)
                    && hasPendingKind) {
                hasPendingKind = false;
                super.visitVarInsn(Opcodes.ASTORE, bufferLocal);
                final Label tryStart = new Label();
                final Label tryEnd = new Label();
                final Label handler = new Label();
                final Label notHandle = new Label();
                final Label doUpload = new Label();
                final Label done = new Label();
                super.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
                super.visitLabel(tryStart);
                SlotBridgeEmitter.emitMethodHandleConsult(
                        mv, classVersion, WarpDeformSlotNames.DRAW_SELECTED_POINT_UPLOAD_PROPERTY, notHandle);
                super.visitVarInsn(Opcodes.ALOAD, bufferLocal);
                super.visitVarInsn(Opcodes.ALOAD, rendererLocal);
                super.visitInsn(pendingIsPositions ? Opcodes.ICONST_1 : Opcodes.ICONST_0);
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        METHOD_HANDLE_OWNER,
                        INVOKE_EXACT_METHOD,
                        MH_SELECTED_UPLOAD_DESC,
                        false);
                super.visitJumpInsn(Opcodes.IFEQ, done);
                super.visitJumpInsn(Opcodes.GOTO, doUpload);
                super.visitLabel(notHandle);
                super.visitInsn(Opcodes.POP);
                super.visitLabel(tryEnd);
                super.visitJumpInsn(Opcodes.GOTO, doUpload);
                super.visitLabel(handler);
                super.visitInsn(Opcodes.POP);
                super.visitLabel(doUpload);
                super.visitVarInsn(Opcodes.ALOAD, bufferLocal);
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

    /** Internal type {@code DrawSoftSelectionAdapter}. */
    public static final class DrawSoftSelectionAdapter extends MethodVisitor {

        private final int classVersion;
        private final int selectionSlot;
        private final int colorSlot;
        private boolean sawWeightField;
        private boolean sawIcon1;
        private boolean injected;

        /**
         * Creates a {@code DrawSoftSelectionAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         * @param selectionSlot selectionSlot
         * @param colorSlot colorSlot
         */
        public DrawSoftSelectionAdapter(
                final MethodVisitor out, final int classVersion, final int selectionSlot, final int colorSlot) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.selectionSlot = selectionSlot;
            this.colorSlot = colorSlot;
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String desc) {
            sawIcon1 = false;
            sawWeightField = opcode == Opcodes.GETFIELD
                    && WarpDeformHostDescriptors.WARP_DRAW_OWNER.equals(owner)
                    && WEIGHT_MAP_FIELD.equals(name);
            super.visitFieldInsn(opcode, owner, name, desc);
        }

        @Override
        public void visitInsn(final int opcode) {
            sawIcon1 = sawWeightField && opcode == Opcodes.ICONST_1;
            if (!sawIcon1) {
                sawWeightField = false;
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            super.visitMethodInsn(opcode, owner, name, desc, itf);
            if (!injected
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && WarpDeformHostDescriptors.SIMPLE_MESH_ENTITY_OWNER.equals(owner)
                    && SET_ENABLED_METHOD.equals(name)
                    && SET_ENABLED_DESCRIPTOR.equals(desc)
                    && sawWeightField
                    && sawIcon1) {
                injected = true;
                final Label tryStart = new Label();
                final Label tryEnd = new Label();
                final Label handler = new Label();
                final Label notHandle = new Label();
                final Label fallback = new Label();
                mv.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
                mv.visitLabel(tryStart);
                SlotBridgeEmitter.emitMethodHandleConsult(
                        mv, classVersion, WarpDeformSlotNames.DRAW_SOFT_SELECTION_PROPERTY, notHandle);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, selectionSlot);
                mv.visitVarInsn(Opcodes.ALOAD, colorSlot);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitVarInsn(Opcodes.ILOAD, 2);
                mv.visitVarInsn(Opcodes.ILOAD, 3);
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, MH_SOFT_SELECTION_DESC, false);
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
            sawWeightField = false;
            sawIcon1 = false;
        }
    }

    /** Internal type {@code ActionListToFloatsAdapter}. */
    public static final class ActionListToFloatsAdapter extends MethodVisitor {

        private final int classVersion;
        private final DynamicLocalAllocator locals;
        private final int sizeLocal;
        private final int outLocal;
        private final int indexLocal;
        private final int ptLocal;

        /**
         * Creates a {@code ActionListToFloatsAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         * @param locals locals
         */
        public ActionListToFloatsAdapter(
                final MethodVisitor out, final int classVersion, final DynamicLocalAllocator locals) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.locals = locals;
            this.sizeLocal = locals.allocateInt();
            this.outLocal = locals.allocateRef();
            this.indexLocal = locals.allocateInt();
            this.ptLocal = locals.allocateRef();
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            final Label loopStart = new Label();
            final Label loopEnd = new Label();

            emitActiveSlotCheck(mv, classVersion, fallback);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, RANDOM_ACCESS_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, fallback);

            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_SIZE_METHOD, LIST_SIZE_DESCRIPTOR, true);
            mv.visitVarInsn(Opcodes.ISTORE, sizeLocal);
            mv.visitVarInsn(Opcodes.ILOAD, sizeLocal);
            mv.visitInsn(Opcodes.ICONST_2);
            mv.visitInsn(Opcodes.IMUL);
            mv.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_FLOAT);
            mv.visitVarInsn(Opcodes.ASTORE, outLocal);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitVarInsn(Opcodes.ISTORE, indexLocal);

            mv.visitLabel(loopStart);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitVarInsn(Opcodes.ILOAD, sizeLocal);
            mv.visitJumpInsn(Opcodes.IF_ICMPGE, loopEnd);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_GET_METHOD, LIST_GET_DESCRIPTOR, true);
            mv.visitTypeInsn(Opcodes.CHECKCAST, WarpDeformHostDescriptors.GVECTOR2_OWNER);
            mv.visitVarInsn(Opcodes.ASTORE, ptLocal);

            mv.visitVarInsn(Opcodes.ALOAD, outLocal);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitInsn(Opcodes.ICONST_2);
            mv.visitInsn(Opcodes.IMUL);
            mv.visitVarInsn(Opcodes.ALOAD, ptLocal);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    WarpDeformHostDescriptors.GVECTOR2_OWNER,
                    "getX",
                    FLOAT_GETTER_DESCRIPTOR,
                    false);
            mv.visitInsn(Opcodes.FASTORE);

            mv.visitVarInsn(Opcodes.ALOAD, outLocal);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitInsn(Opcodes.ICONST_2);
            mv.visitInsn(Opcodes.IMUL);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IADD);
            mv.visitVarInsn(Opcodes.ALOAD, ptLocal);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    WarpDeformHostDescriptors.GVECTOR2_OWNER,
                    "getY",
                    FLOAT_GETTER_DESCRIPTOR,
                    false);
            mv.visitInsn(Opcodes.FASTORE);

            mv.visitIincInsn(indexLocal, 1);
            mv.visitJumpInsn(Opcodes.GOTO, loopStart);

            mv.visitLabel(loopEnd);
            mv.visitVarInsn(Opcodes.ALOAD, outLocal);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(fallback);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            super.visitMaxs(maxStack, Math.max(maxLocals, locals.maxLocals()));
        }
    }

    /** Internal type {@code ActionLegacyTransformAdapter}. */
    public static final class ActionLegacyTransformAdapter extends MethodVisitor {

        private final int classVersion;
        private final DynamicLocalAllocator locals;
        private final int srcLocal;
        private final int outLocal;
        private final int lenLocal;
        private final int indexLocal;

        private final ActionLegacyAnchors anchors;

        /**
         * Creates a {@code ActionLegacyTransformAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         * @param anchors anchors
         * @param locals locals
         */
        public ActionLegacyTransformAdapter(
                final MethodVisitor out,
                final int classVersion,
                final ActionLegacyAnchors anchors,
                final DynamicLocalAllocator locals) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.anchors = anchors;
            this.locals = locals;
            this.srcLocal = locals.allocateRef();
            this.outLocal = locals.allocateRef();
            this.lenLocal = locals.allocateInt();
            this.indexLocal = locals.allocateInt();
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            final Label loopStart = new Label();
            final Label loopEnd = new Label();

            emitActiveSlotCheck(mv, classVersion, fallback);
            mv.visitFieldInsn(
                    Opcodes.GETSTATIC,
                    anchors.helperFieldOwner(),
                    anchors.helperFieldName(),
                    anchors.helperFieldDesc());
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    anchors.helperCallOwner(),
                    anchors.helperCallName(),
                    anchors.helperCallDesc(),
                    false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ASTORE, srcLocal);
            mv.visitInsn(Opcodes.ARRAYLENGTH);
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ISTORE, lenLocal);
            mv.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_FLOAT);
            mv.visitVarInsn(Opcodes.ASTORE, outLocal);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitVarInsn(Opcodes.ISTORE, indexLocal);

            mv.visitLabel(loopStart);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitVarInsn(Opcodes.ILOAD, lenLocal);
            mv.visitJumpInsn(Opcodes.IF_ICMPGE, loopEnd);
            mv.visitVarInsn(Opcodes.ALOAD, outLocal);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitVarInsn(Opcodes.ALOAD, srcLocal);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitInsn(Opcodes.FALOAD);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(
                    Opcodes.INVOKESPECIAL,
                    anchors.owner(),
                    anchors.sampleMethodName(),
                    anchors.sampleMethodDesc(),
                    false);
            mv.visitInsn(Opcodes.FASTORE);
            mv.visitIincInsn(indexLocal, 1);
            mv.visitJumpInsn(Opcodes.GOTO, loopStart);

            mv.visitLabel(loopEnd);
            mv.visitVarInsn(Opcodes.ALOAD, outLocal);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(fallback);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            super.visitMaxs(maxStack, Math.max(maxLocals, locals.maxLocals()));
        }
    }

    /** Internal type {@code ActionOffsetFloatsAdapter}. */
    public static final class ActionOffsetFloatsAdapter extends MethodVisitor {

        private final int classVersion;
        private final DynamicLocalAllocator locals;
        private final int srcLocal;
        private final int lenLocal;
        private final int outLocal;
        private final int dxLocal;
        private final int dyLocal;
        private final int indexLocal;

        private final ActionOffsetAnchors anchors;

        /**
         * Creates a {@code ActionOffsetFloatsAdapter} instance.
         * @param out out
         * @param classVersion classVersion
         * @param anchors anchors
         * @param locals locals
         */
        public ActionOffsetFloatsAdapter(
                final MethodVisitor out,
                final int classVersion,
                final ActionOffsetAnchors anchors,
                final DynamicLocalAllocator locals) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.anchors = anchors;
            this.locals = locals;
            this.srcLocal = locals.allocateRef();
            this.lenLocal = locals.allocateInt();
            this.outLocal = locals.allocateRef();
            this.dxLocal = locals.allocateFloat();
            this.dyLocal = locals.allocateFloat();
            this.indexLocal = locals.allocateInt();
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label fallback = new Label();
            final Label notNull = new Label();
            final Label loopStart = new Label();
            final Label loopEnd = new Label();

            emitActiveSlotCheck(mv, classVersion, fallback);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, anchors.owner(), anchors.offsetFieldName(), anchors.offsetFieldDesc());
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    anchors.offsetGetterOwner(),
                    anchors.offsetGetterName(),
                    anchors.offsetGetterDesc(),
                    false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ASTORE, srcLocal);
            mv.visitJumpInsn(Opcodes.IFNONNULL, notNull);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ARETURN);

            mv.visitLabel(notNull);
            mv.visitVarInsn(Opcodes.ALOAD, srcLocal);
            mv.visitInsn(Opcodes.ARRAYLENGTH);
            mv.visitVarInsn(Opcodes.ISTORE, lenLocal);
            mv.visitVarInsn(Opcodes.ILOAD, lenLocal);
            mv.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_FLOAT);
            mv.visitVarInsn(Opcodes.ASTORE, outLocal);
            mv.visitVarInsn(Opcodes.ILOAD, lenLocal);
            mv.visitJumpInsn(Opcodes.IFEQ, loopEnd);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    WarpDeformHostDescriptors.GVECTOR2_OWNER,
                    "getX",
                    FLOAT_GETTER_DESCRIPTOR,
                    false);
            mv.visitVarInsn(Opcodes.FSTORE, dxLocal);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    WarpDeformHostDescriptors.GVECTOR2_OWNER,
                    "getY",
                    FLOAT_GETTER_DESCRIPTOR,
                    false);
            mv.visitVarInsn(Opcodes.FSTORE, dyLocal);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitVarInsn(Opcodes.ISTORE, indexLocal);

            mv.visitLabel(loopStart);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitVarInsn(Opcodes.ILOAD, lenLocal);
            mv.visitJumpInsn(Opcodes.IF_ICMPGE, loopEnd);
            mv.visitVarInsn(Opcodes.ALOAD, outLocal);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitVarInsn(Opcodes.ALOAD, srcLocal);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitInsn(Opcodes.FALOAD);
            mv.visitVarInsn(Opcodes.ILOAD, indexLocal);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IAND);
            final Label useY = new Label();
            final Label addDone = new Label();
            mv.visitJumpInsn(Opcodes.IFNE, useY);
            mv.visitVarInsn(Opcodes.FLOAD, dxLocal);
            mv.visitJumpInsn(Opcodes.GOTO, addDone);
            mv.visitLabel(useY);
            mv.visitVarInsn(Opcodes.FLOAD, dyLocal);
            mv.visitLabel(addDone);
            mv.visitInsn(Opcodes.FADD);
            mv.visitInsn(Opcodes.FASTORE);
            mv.visitIincInsn(indexLocal, 1);
            mv.visitJumpInsn(Opcodes.GOTO, loopStart);

            mv.visitLabel(loopEnd);
            mv.visitVarInsn(Opcodes.ALOAD, outLocal);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(fallback);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            super.visitMaxs(maxStack, Math.max(maxLocals, locals.maxLocals()));
        }
    }
}
