package dev.turboism.adapter.cubism.optimization.warpdeform.weave;

import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformSlotNames;
import dev.turboism.adapter.cubism.weaving.SlotBridgeEmitter;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Core subtree update, overlay elision, and rotation-scratch ASM {@link MethodVisitor} weavers.
 */
public final class EditSubtreeCoreWeavers {

    private static final String CONTRACT_ID = "warp-deform-edit-acceleration";

    private static final String THROWABLE_OWNER = "java/lang/Throwable";
    private static final String METHOD_HANDLE_OWNER = "java/lang/invoke/MethodHandle";
    private static final String INVOKE_EXACT_METHOD = "invokeExact";
    static final String ATOMIC_LONG_OWNER = "java/util/concurrent/atomic/AtomicLong";
    static final String ATOMIC_INCREMENT_METHOD = "incrementAndGet";
    static final String ATOMIC_INCREMENT_DESC = "()J";

    private static final String MH_ROT_SCRATCH_DESC = "(I)[F";
    private static final String MH_SELECTION_DRAW_ELIDE_DESC = "(Ljava/lang/Object;)Z";
    private static final String MH_SELECTION_DRAW_RECORD_DESC = "(Ljava/lang/Object;)V";
    private static final String MH_SELECTION_MESH_ELIDE_DESC = "(Ljava/lang/Object;Ljava/lang/Object;ZZ)Z";

    private static final String MH_UPDATE_CORE_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String MH_END_CORE_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String MH_SKIP_MESH_APPEARANCE_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String MH_OVERLAY_ELIDE_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;ZZLjava/lang/Object;Ljava/lang/Object;)Z";
    private static final String MH_OVERLAY_RECORD_DESC = "(Ljava/lang/Object;ZZLjava/lang/Object;Ljava/lang/Object;)V";
    private static final String MH_LEGACY_OVERLAY_ELIDE_DESC = "(Ljava/lang/Object;)Z";
    private static final String MH_LEGACY_OVERLAY_RECORD_DESC = "(Ljava/lang/Object;)V";

    private EditSubtreeCoreWeavers() {}

    /**
     * Creates the {@code updater.updateCore} entry/tail adapter for a reviewed target build.
     * @param out out
     * @param classVersion classVersion
     * @return result
     */
    public static MethodVisitor coreUpdateAdapter(final MethodVisitor out, final int classVersion) {
        return new HeadGateAndReturnTailAdapter(
                out,
                classVersion,
                WarpDeformSlotNames.EDIT_SUBTREE_UPDATE_MODEL_PROPERTY,
                MH_UPDATE_CORE_DESC,
                WarpDeformSlotNames.EDIT_SUBTREE_END_MODEL_PROPERTY,
                MH_END_CORE_DESC,
                EditSubtreeCoreWeavers::pushCoreUpdateArgs,
                EditSubtreeCoreWeavers::pushCoreUpdateArgs);
    }

    /**
     * Creates the {@code updater.updateArtMeshAppearance} entry skip adapter for clean ArtMeshes.
     * @param out out
     * @param classVersion classVersion
     * @return result
     */
    public static MethodVisitor artMeshAppearanceAdapter(final MethodVisitor out, final int classVersion) {
        return new HeadGateOnlyAdapter(
                out,
                classVersion,
                WarpDeformSlotNames.EDIT_SUBTREE_SKIP_MESH_APPEARANCE_PROPERTY,
                MH_SKIP_MESH_APPEARANCE_DESC,
                mv -> {
                    mv.visitVarInsn(Opcodes.ALOAD, 1);
                    mv.visitVarInsn(Opcodes.ALOAD, 2);
                });
    }

    /**
     * Creates the Cubism 5.1+ {@code K$b.a} deformer overlay entry/tail adapter.
     * @param out out
     * @param classVersion classVersion
     * @return result
     */
    public static MethodVisitor overlayHelperAdapter(final MethodVisitor out, final int classVersion) {
        return new HeadGateAndReturnTailAdapter(
                out,
                classVersion,
                WarpDeformSlotNames.EDIT_OVERLAY_ELIDE_PROPERTY,
                MH_OVERLAY_ELIDE_DESC,
                WarpDeformSlotNames.EDIT_OVERLAY_RECORD_PROPERTY,
                MH_OVERLAY_RECORD_DESC,
                EditSubtreeCoreWeavers::pushOverlayElideArgs,
                EditSubtreeCoreWeavers::pushOverlayRecordArgs);
    }

    /**
     * Creates the Cubism 5.0.x {@code J.E}/{@code J.F} deformer overlay entry/tail adapter.
     * @param out out
     * @param classVersion classVersion
     * @return result
     */
    public static MethodVisitor legacyOverlayViewAdapter(final MethodVisitor out, final int classVersion) {
        return new HeadGateAndReturnTailAdapter(
                out,
                classVersion,
                WarpDeformSlotNames.EDIT_LEGACY_OVERLAY_ELIDE_PROPERTY,
                MH_LEGACY_OVERLAY_ELIDE_DESC,
                WarpDeformSlotNames.EDIT_LEGACY_OVERLAY_RECORD_PROPERTY,
                MH_LEGACY_OVERLAY_RECORD_DESC,
                mv -> mv.visitVarInsn(Opcodes.ALOAD, 0),
                mv -> mv.visitVarInsn(Opcodes.ALOAD, 0));
    }

    /**
     * Creates a {@code float[2]} scratch-array substitution adapter for rotation deformer transforms.
     * @param out out
     * @param classVersion classVersion
     * @param slotIndices slotIndices
     * @param tmpLocal tmpLocal
     * @return result
     */
    public static MethodVisitor rotationScratchAdapter(
            final MethodVisitor out, final int classVersion, final int[] slotIndices, final int tmpLocal) {
        return new RotationScratchAdapter(out, classVersion, slotIndices, tmpLocal);
    }

    private static void pushCoreUpdateArgs(final MethodVisitor mv) {
        final BytecodeContractTable.MethodContract contract =
                BytecodeContractTable.load(CONTRACT_ID).method("coreUpdate");
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitVarInsn(Opcodes.ALOAD, contract.hostSlot("arg4"));
        mv.visitVarInsn(Opcodes.ALOAD, contract.hostSlot("arg5"));
    }

    private static void pushOverlayElideArgs(final MethodVisitor mv) {
        final BytecodeContractTable.MethodContract contract =
                BytecodeContractTable.load(CONTRACT_ID).method("overlayHelper");
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitVarInsn(Opcodes.ILOAD, contract.hostSlot("flag2"));
        mv.visitVarInsn(Opcodes.ALOAD, contract.hostSlot("arg5"));
        mv.visitVarInsn(Opcodes.ALOAD, contract.hostSlot("arg6"));
    }

    private static void pushOverlayRecordArgs(final MethodVisitor mv) {
        final BytecodeContractTable.MethodContract contract =
                BytecodeContractTable.load(CONTRACT_ID).method("overlayHelper");
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitVarInsn(Opcodes.ILOAD, contract.hostSlot("flag2"));
        mv.visitVarInsn(Opcodes.ALOAD, contract.hostSlot("arg5"));
        mv.visitVarInsn(Opcodes.ALOAD, contract.hostSlot("arg6"));
    }

    @FunctionalInterface
    interface ArgEmitter {
        void emit(MethodVisitor mv);
    }

    static final class HeadGateAndReturnTailAdapter extends MethodVisitor {

        private final int classVersion;
        private final String headSlotKey;
        private final String headMhDesc;
        private final String tailSlotKey;
        private final String tailMhDesc;
        private final ArgEmitter headArgs;
        private final ArgEmitter tailArgs;

        HeadGateAndReturnTailAdapter(
                final MethodVisitor out,
                final int classVersion,
                final String headSlotKey,
                final String headMhDesc,
                final String tailSlotKey,
                final String tailMhDesc,
                final ArgEmitter headArgs,
                final ArgEmitter tailArgs) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.headSlotKey = headSlotKey;
            this.headMhDesc = headMhDesc;
            this.tailSlotKey = tailSlotKey;
            this.tailMhDesc = tailMhDesc;
            this.headArgs = headArgs;
            this.tailArgs = tailArgs;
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
            SlotBridgeEmitter.emitMethodHandleConsult(mv, classVersion, headSlotKey, notHandle);
            headArgs.emit(mv);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, headMhDesc, false);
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

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) {
                final Label tryStart = new Label();
                final Label tryEnd = new Label();
                final Label handler = new Label();
                final Label notHandle = new Label();
                final Label fallback = new Label();
                mv.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
                mv.visitLabel(tryStart);
                SlotBridgeEmitter.emitMethodHandleConsult(mv, classVersion, tailSlotKey, notHandle);
                tailArgs.emit(mv);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, tailMhDesc, false);
                mv.visitJumpInsn(Opcodes.GOTO, fallback);
                mv.visitLabel(notHandle);
                mv.visitInsn(Opcodes.POP);
                mv.visitLabel(tryEnd);
                mv.visitJumpInsn(Opcodes.GOTO, fallback);
                mv.visitLabel(handler);
                mv.visitInsn(Opcodes.POP);
                mv.visitLabel(fallback);
            }
            super.visitInsn(opcode);
        }
    }

    private static final class HeadGateOnlyAdapter extends MethodVisitor {

        private final int classVersion;
        private final String headSlotKey;
        private final String headMhDesc;
        private final ArgEmitter headArgs;

        private HeadGateOnlyAdapter(
                final MethodVisitor out,
                final int classVersion,
                final String headSlotKey,
                final String headMhDesc,
                final ArgEmitter headArgs) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.headSlotKey = headSlotKey;
            this.headMhDesc = headMhDesc;
            this.headArgs = headArgs;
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
            SlotBridgeEmitter.emitMethodHandleConsult(mv, classVersion, headSlotKey, notHandle);
            headArgs.emit(mv);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, headMhDesc, false);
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

    private static final class RotationScratchAdapter extends MethodVisitor {
        private final int classVersion;
        private final int[] slots;
        private final int tmpLocal;
        private int nextSite;
        private boolean pendingIconst2;

        private RotationScratchAdapter(
                final MethodVisitor out, final int classVersion, final int[] slots, final int tmpLocal) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.slots = slots;
            this.tmpLocal = tmpLocal;
        }

        private void flushPending() {
            if (pendingIconst2) {
                pendingIconst2 = false;
                super.visitInsn(Opcodes.ICONST_2);
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            flushPending();
            if (opcode == Opcodes.ICONST_2 && nextSite < slots.length) {
                pendingIconst2 = true;
                return;
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            if (pendingIconst2 && opcode == Opcodes.NEWARRAY && operand == Opcodes.T_FLOAT && nextSite < slots.length) {
                pendingIconst2 = false;
                final int scratchSlot = slots[nextSite++];
                final Label tryStart = new Label();
                final Label tryEnd = new Label();
                final Label handler = new Label();
                final Label notHandle = new Label();
                final Label afterTry = new Label();
                final Label done = new Label();

                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitVarInsn(Opcodes.ASTORE, tmpLocal);
                mv.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
                mv.visitLabel(tryStart);
                SlotBridgeEmitter.emitMethodHandleConsult(
                        mv, classVersion, WarpDeformSlotNames.ROT_SCRATCH_PROPERTY, notHandle);
                mv.visitIntInsn(Opcodes.BIPUSH, scratchSlot);
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, MH_ROT_SCRATCH_DESC, false);
                mv.visitVarInsn(Opcodes.ASTORE, tmpLocal);
                mv.visitJumpInsn(Opcodes.GOTO, afterTry);
                mv.visitLabel(notHandle);
                mv.visitInsn(Opcodes.POP);
                mv.visitLabel(tryEnd);
                mv.visitJumpInsn(Opcodes.GOTO, afterTry);
                mv.visitLabel(handler);
                mv.visitInsn(Opcodes.POP);

                mv.visitLabel(afterTry);
                mv.visitVarInsn(Opcodes.ALOAD, tmpLocal);
                mv.visitInsn(Opcodes.DUP);
                mv.visitJumpInsn(Opcodes.IFNONNULL, done);
                mv.visitInsn(Opcodes.POP);
                super.visitInsn(Opcodes.ICONST_2);
                super.visitIntInsn(opcode, operand);
                mv.visitLabel(done);
                return;
            }
            flushPending();
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            flushPending();
            super.visitVarInsn(opcode, varIndex);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            flushPending();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String desc) {
            flushPending();
            super.visitFieldInsn(opcode, owner, name, desc);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            flushPending();
            super.visitMethodInsn(opcode, owner, name, desc, itf);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name, final String desc, final org.objectweb.asm.Handle bsm, final Object... bsmArgs) {
            flushPending();
            super.visitInvokeDynamicInsn(name, desc, bsm, bsmArgs);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            flushPending();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLabel(final Label label) {
            flushPending();
            super.visitLabel(label);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            flushPending();
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            flushPending();
            super.visitIincInsn(varIndex, increment);
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
            flushPending();
            super.visitTableSwitchInsn(min, max, dflt, labels);
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            flushPending();
            super.visitLookupSwitchInsn(dflt, keys, labels);
        }

        @Override
        public void visitMultiANewArrayInsn(final String descriptor, final int numDimensions) {
            flushPending();
            super.visitMultiANewArrayInsn(descriptor, numDimensions);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            flushPending();
            super.visitMaxs(maxStack + 4, Math.max(maxLocals, tmpLocal + 1));
        }
    }

    /**
     * Executes {@code emitActiveGuard}.
     * @param mv mv
     * @param classVersion classVersion
     * @param skipLabel skipLabel
     */
    public static void emitActiveGuard(final MethodVisitor mv, final int classVersion, final Label skipLabel) {
        final String atomicBooleanOwner = "java/util/concurrent/atomic/AtomicBoolean";
        final Label castOk = new Label();
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, WarpDeformSlotNames.ACTIVE_PROPERTY);
        mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, atomicBooleanOwner);
        mv.visitJumpInsn(Opcodes.IFNE, castOk);
        mv.visitInsn(Opcodes.POP);
        mv.visitJumpInsn(Opcodes.GOTO, skipLabel);
        mv.visitLabel(castOk);
        mv.visitTypeInsn(Opcodes.CHECKCAST, atomicBooleanOwner);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, atomicBooleanOwner, "get", "()Z", false);
        mv.visitJumpInsn(Opcodes.IFEQ, skipLabel);
    }

    /**
     * Emits an optional {@code AtomicLong.incrementAndGet()} call on a property-backed slot.
     * @param mv mv
     * @param classVersion classVersion
     * @param slotProperty slotProperty
     */
    public static void emitAtomicSlotIncrement(
            final MethodVisitor mv, final int classVersion, final String slotProperty) {
        final Label popSkip = new Label();
        final Label next = new Label();
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, slotProperty);
        mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, ATOMIC_LONG_OWNER);
        mv.visitJumpInsn(Opcodes.IFEQ, popSkip);
        mv.visitTypeInsn(Opcodes.CHECKCAST, ATOMIC_LONG_OWNER);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, ATOMIC_LONG_OWNER, ATOMIC_INCREMENT_METHOD, ATOMIC_INCREMENT_DESC, false);
        mv.visitInsn(Opcodes.POP2);
        mv.visitJumpInsn(Opcodes.GOTO, next);
        mv.visitLabel(popSkip);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(next);
    }
}
