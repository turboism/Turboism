package dev.turboism.adapter.cubism.optimization.warpdeform.weave;

import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformHostDescriptors;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformSlotNames;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Selection-draw pass and ArtMesh-selection call-site ASM {@link MethodVisitor} weavers.
 */
public final class EditSubtreeSelectionWeavers {

    private static final String CONTRACT_ID = "warp-deform-edit-acceleration";

    private static final String THROWABLE_OWNER = "java/lang/Throwable";
    private static final String METHOD_HANDLE_OWNER = "java/lang/invoke/MethodHandle";
    private static final String INVOKE_EXACT_METHOD = "invokeExact";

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

    private EditSubtreeSelectionWeavers() {}

    /**
     * Creates the {@code updateSelectionDraw} entry/tail gate plus lazy create and volatile/mesh elision adapter.
     * @param out out
     * @param classVersion classVersion
     * @param srcMeshSlot srcMeshSlot
     * @param srcPackSlot srcPackSlot
     * @param srcSelectedSlot srcSelectedSlot
     * @param srcGluedSlot srcGluedSlot
     * @param nextFreeLocal nextFreeLocal
     * @return result
     */
    public static MethodVisitor selectionDrawAdapter(
            final MethodVisitor out,
            final int classVersion,
            final int srcMeshSlot,
            final int srcPackSlot,
            final int srcSelectedSlot,
            final int srcGluedSlot,
            final int nextFreeLocal) {
        final MethodVisitor headTail = new EditSubtreeCoreWeavers.HeadGateAndReturnTailAdapter(
                out,
                classVersion,
                WarpDeformSlotNames.EDIT_SELECTION_DRAW_ELIDE_PROPERTY,
                MH_SELECTION_DRAW_ELIDE_DESC,
                WarpDeformSlotNames.EDIT_SELECTION_DRAW_RECORD_PROPERTY,
                MH_SELECTION_DRAW_RECORD_DESC,
                mv -> mv.visitVarInsn(Opcodes.ALOAD, 0),
                mv -> mv.visitVarInsn(Opcodes.ALOAD, 0));
        return new ArtMeshSelectionCallSiteAdapter(
                headTail, classVersion, srcMeshSlot, srcPackSlot, srcSelectedSlot, srcGluedSlot, nextFreeLocal);
    }

    private static final class ArtMeshSelectionCallSiteAdapter extends MethodVisitor {
        private final int classVersion;
        private final int srcMeshSlot;
        private final int srcPackSlot;
        private final int srcSelectedSlot;
        private final int srcGluedSlot;
        private final int entityLocal;
        private final int packLocal;
        private final int flag1Local;
        private final int flag2Local;
        private final int skipLocal;
        private final int meshElideMhLocal;
        private final int createElideMhLocal;
        private final int setVolElideMhLocal;
        private final int setVolSceneTmpLocal;
        private final int setVolEntityTmpLocal;
        private final Label postArtMeshSetVolatileLabel = new Label();
        private boolean sawArtMeshCreate;
        private boolean awaitingArtMeshSetVolatile;

        private ArtMeshSelectionCallSiteAdapter(
                final MethodVisitor out,
                final int classVersion,
                final int srcMeshSlot,
                final int srcPackSlot,
                final int srcSelectedSlot,
                final int srcGluedSlot,
                final int nextFreeLocal) {
            super(Opcodes.ASM9, out);
            this.classVersion = classVersion;
            this.srcMeshSlot = srcMeshSlot;
            this.srcPackSlot = srcPackSlot;
            this.srcSelectedSlot = srcSelectedSlot;
            this.srcGluedSlot = srcGluedSlot;
            this.entityLocal = nextFreeLocal;
            this.packLocal = nextFreeLocal + 1;
            this.flag1Local = nextFreeLocal + 2;
            this.flag2Local = nextFreeLocal + 3;
            this.skipLocal = nextFreeLocal + 4;
            this.meshElideMhLocal = nextFreeLocal + 5;
            this.createElideMhLocal = nextFreeLocal + 6;
            this.setVolElideMhLocal = nextFreeLocal + 7;
            this.setVolSceneTmpLocal = nextFreeLocal + 8;
            this.setVolEntityTmpLocal = nextFreeLocal + 9;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            emitConsultOptionalHandle(
                    mv, classVersion, WarpDeformSlotNames.EDIT_SELECTION_MESH_ELIDE_PROPERTY, meshElideMhLocal);
            emitConsultOptionalHandle(
                    mv,
                    classVersion,
                    WarpDeformSlotNames.EDIT_SELECTION_MESH_CREATE_ELIDE_PROPERTY,
                    createElideMhLocal);
            emitConsultOptionalHandle(
                    mv,
                    classVersion,
                    WarpDeformSlotNames.EDIT_SELECTION_SET_VOLATILE_ELIDE_PROPERTY,
                    setVolElideMhLocal);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            if (!sawArtMeshCreate
                    && opcode == Opcodes.NEW
                    && WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_SELECTION_OWNER.equals(type)) {
                sawArtMeshCreate = true;
                final Label proceedCreate = new Label();
                // Skip lazy creation when selected, glued, hovered, or flagged overlays require the entity.
                mv.visitVarInsn(Opcodes.ILOAD, srcSelectedSlot);
                mv.visitJumpInsn(Opcodes.IFNE, proceedCreate);
                mv.visitVarInsn(Opcodes.ILOAD, srcGluedSlot);
                mv.visitJumpInsn(Opcodes.IFNE, proceedCreate);
                mv.visitVarInsn(Opcodes.ALOAD, createElideMhLocal);
                mv.visitJumpInsn(Opcodes.IFNULL, proceedCreate);
                emitElidePredicateCheck(
                        mv, createElideMhLocal, srcMeshSlot, srcPackSlot, srcSelectedSlot, srcGluedSlot, skipLocal);
                mv.visitVarInsn(Opcodes.ILOAD, skipLocal);
                mv.visitJumpInsn(Opcodes.IFNE, postArtMeshSetVolatileLabel);
                mv.visitLabel(proceedCreate);
            }
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_SELECTION_OWNER.equals(owner)
                    && WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_UPDATE_METHOD.equals(name)
                    && WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_UPDATE_DESCRIPTOR.equals(desc)) {
                final Label skipCall = new Label();
                mv.visitVarInsn(Opcodes.ISTORE, flag2Local);
                mv.visitVarInsn(Opcodes.ISTORE, flag1Local);
                mv.visitVarInsn(Opcodes.ASTORE, packLocal);
                mv.visitVarInsn(Opcodes.ASTORE, entityLocal);
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitVarInsn(Opcodes.ISTORE, skipLocal);

                final Label afterCheck = new Label();
                mv.visitVarInsn(Opcodes.ALOAD, meshElideMhLocal);
                mv.visitJumpInsn(Opcodes.IFNULL, afterCheck);
                emitElidePredicateCheck(
                        mv, meshElideMhLocal, entityLocal, packLocal, flag1Local, flag2Local, skipLocal);
                mv.visitLabel(afterCheck);
                mv.visitVarInsn(Opcodes.ILOAD, skipLocal);
                mv.visitJumpInsn(Opcodes.IFNE, skipCall);
                mv.visitVarInsn(Opcodes.ALOAD, entityLocal);
                mv.visitVarInsn(Opcodes.ALOAD, packLocal);
                mv.visitVarInsn(Opcodes.ILOAD, flag1Local);
                mv.visitVarInsn(Opcodes.ILOAD, flag2Local);
                super.visitMethodInsn(opcode, owner, name, desc, itf);
                mv.visitLabel(skipCall);
                awaitingArtMeshSetVolatile = true;
                return;
            }
            if (awaitingArtMeshSetVolatile
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && WarpDeformHostDescriptors.SCENE_GRAPH_SET_VOLATILE_METHOD.equals(name)
                    && WarpDeformHostDescriptors.SCENE_GRAPH_SET_VOLATILE_DESCRIPTOR.equals(desc)) {
                awaitingArtMeshSetVolatile = false;
                final Label callSetVolatile = new Label();
                // Spill [sceneGraph, entity] before the try/catch predicate so operand stack stays empty across try.
                mv.visitVarInsn(Opcodes.ASTORE, setVolEntityTmpLocal);
                mv.visitVarInsn(Opcodes.ASTORE, setVolSceneTmpLocal);
                mv.visitVarInsn(Opcodes.ILOAD, flag1Local);
                mv.visitJumpInsn(Opcodes.IFNE, callSetVolatile);
                mv.visitVarInsn(Opcodes.ILOAD, flag2Local);
                mv.visitJumpInsn(Opcodes.IFNE, callSetVolatile);
                mv.visitVarInsn(Opcodes.ALOAD, setVolElideMhLocal);
                mv.visitJumpInsn(Opcodes.IFNULL, callSetVolatile);
                emitElidePredicateCheck(
                        mv, setVolElideMhLocal, entityLocal, packLocal, flag1Local, flag2Local, skipLocal);
                mv.visitVarInsn(Opcodes.ILOAD, skipLocal);
                mv.visitJumpInsn(Opcodes.IFNE, postArtMeshSetVolatileLabel);
                mv.visitLabel(callSetVolatile);
                mv.visitVarInsn(Opcodes.ALOAD, setVolSceneTmpLocal);
                mv.visitVarInsn(Opcodes.ALOAD, setVolEntityTmpLocal);
                super.visitMethodInsn(opcode, owner, name, desc, itf);
                mv.visitLabel(postArtMeshSetVolatileLabel);
                return;
            }
            super.visitMethodInsn(opcode, owner, name, desc, itf);
        }

        private static void emitConsultOptionalHandle(
                final MethodVisitor mv, final int classVersion, final String propertyKey, final int dstLocal) {
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitVarInsn(Opcodes.ASTORE, dstLocal);
            final Label initStart = new Label();
            final Label initEnd = new Label();
            final Label initNotHandle = new Label();
            final Label initHandler = new Label();
            final Label initDone = new Label();
            mv.visitTryCatchBlock(initStart, initEnd, initHandler, THROWABLE_OWNER);
            mv.visitLabel(initStart);
            SlotBridgeEmitter.emitMethodHandleConsult(mv, classVersion, propertyKey, initNotHandle);
            mv.visitVarInsn(Opcodes.ASTORE, dstLocal);
            mv.visitJumpInsn(Opcodes.GOTO, initDone);
            mv.visitLabel(initNotHandle);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(initEnd);
            mv.visitJumpInsn(Opcodes.GOTO, initDone);
            mv.visitLabel(initHandler);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(initDone);
        }

        private static void emitElidePredicateCheck(
                final MethodVisitor mv,
                final int mhLocal,
                final int targetLocal,
                final int actionPackLocal,
                final int selLocal,
                final int glueLocal,
                final int outBoolLocal) {
            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label handler = new Label();
            final Label afterTry = new Label();
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitVarInsn(Opcodes.ISTORE, outBoolLocal);
            mv.visitTryCatchBlock(tryStart, tryEnd, handler, THROWABLE_OWNER);
            mv.visitLabel(tryStart);
            mv.visitVarInsn(Opcodes.ALOAD, mhLocal);
            mv.visitVarInsn(Opcodes.ALOAD, targetLocal);
            mv.visitVarInsn(Opcodes.ALOAD, actionPackLocal);
            mv.visitVarInsn(Opcodes.ILOAD, selLocal);
            mv.visitVarInsn(Opcodes.ILOAD, glueLocal);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    METHOD_HANDLE_OWNER,
                    INVOKE_EXACT_METHOD,
                    MH_SELECTION_MESH_ELIDE_DESC,
                    false);
            mv.visitVarInsn(Opcodes.ISTORE, outBoolLocal);
            mv.visitLabel(tryEnd);
            mv.visitJumpInsn(Opcodes.GOTO, afterTry);
            mv.visitLabel(handler);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(afterTry);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            super.visitMaxs(maxStack + 8, Math.max(maxLocals, setVolEntityTmpLocal + 1));
        }
    }
}
