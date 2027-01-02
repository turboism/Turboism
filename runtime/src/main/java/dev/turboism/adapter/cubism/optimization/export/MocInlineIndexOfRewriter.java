package dev.turboism.adapter.cubism.optimization.export;

import static org.objectweb.asm.Opcodes.*;

import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.util.ArrayList;
import java.util.List;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

/**
 * Rewrites Kotlin's inlined {@code List.iterator()} {@code indexOfFirst} loops in Cubism's
 * MOC3 exporter cloner into O(1) indexed helper calls.
 */
final class MocInlineIndexOfRewriter extends MethodVisitor {

    private static final String CONTRACT_ID = "export-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final String HELPER_INTERNAL = Type.getInternalName(MocExportIndexAccelerator.class);
    private static final String LIST_INTERNAL = "java/util/List";
    private static final String ITERATOR_INTERNAL = "java/util/Iterator";
    private static final String INTRINSICS_INTERNAL = "kotlin/jvm/internal/Intrinsics";
    private static final String ART_MESH_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";
    private static final String DEFORMER_INTERNAL = "com/live2d/cubism/doc/model/deformer/ACDeformerSource";
    private static final String ATLAS_GUID_INTERNAL = "com/live2d/type/CTextureAtlasGuid";
    private static final String METHOD_ITERATOR = "iterator";
    private static final String DESC_ITERATOR = "()Ljava/util/Iterator;";
    private static final String METHOD_HAS_NEXT = "hasNext";
    private static final String DESC_HAS_NEXT = "()Z";
    private static final String METHOD_NEXT = "next";
    private static final String DESC_NEXT = "()Ljava/lang/Object;";
    private static final String METHOD_GET_GUID = "getGuid";
    private static final String DESC_DRAWABLE_GUID = "()Lcom/live2d/type/CDrawableGuid;";
    private static final String DESC_DEFORMER_GUID = "()Lcom/live2d/type/CDeformerGuid;";
    private static final String METHOD_GET_TARGET_DEFORMER_GUID = "getTargetDeformerGuid";
    private static final String METHOD_ARE_EQUAL = "areEqual";
    private static final String DESC_ARE_EQUAL = "(Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String HELPER_INDEX_OF = "indexOf";
    private static final String HELPER_INDEX_OF_ART_MESH = "indexOfArtMeshByGuid";
    private static final String HELPER_INDEX_OF_DEFORMER = "indexOfDeformerByGuid";
    private static final String HELPER_INDEX_DESC = "(Ljava/util/List;Ljava/lang/Object;)I";
    private static final int STATE_IDLE = 0;
    private static final int STATE_AFTER_LIST_LOAD = 1;
    private static final int STATE_AFTER_ITERATOR = 2;
    private static final int STATE_AFTER_ITER_STORE = 3;
    private static final int STATE_AFTER_LOOP_LABEL = 4;
    private static final int STATE_AFTER_ITER_LOAD_HAS_NEXT = 5;
    private static final int STATE_AFTER_HAS_NEXT = 6;
    private static final int STATE_AFTER_IFEQ_NOT_FOUND = 7;
    private static final int STATE_AFTER_ITER_LOAD_NEXT = 8;
    private static final int STATE_AFTER_NEXT = 9;
    private static final int STATE_AFTER_RAW_STORE = 10;
    private static final int STATE_AFTER_RAW_LOAD = 11;
    private static final int STATE_AFTER_CHECKCAST = 12;
    private static final int STATE_AFTER_ELEM_STORE = 13;
    private static final int STATE_AFTER_ICONST_0 = 14;
    private static final int STATE_AFTER_DUMMY_STORE = 15;
    private static final int STATE_AFTER_ELEM_LOAD = 16;
    private static final int STATE_AFTER_GET_GUID = 17;
    private static final int STATE_AFTER_DEFORMER_HOLDER_LOAD = 18;
    private static final int STATE_AFTER_TARGET_READY = 19;
    private static final int STATE_AFTER_ARE_EQUAL = 20;
    private static final int STATE_AFTER_IFEQ_INC = 21;
    private static final int STATE_AFTER_IDX_LOAD = 22;
    private static final int STATE_AFTER_GOTO_DONE = 23;
    private static final int STATE_AFTER_INC_LABEL = 24;
    private static final int STATE_AFTER_IINC = 25;
    private static final int STATE_AFTER_GOTO_LOOP = 26;
    private static final int STATE_AFTER_NOT_FOUND_LABEL = 27;
    private static final int STATE_AFTER_ICONST_M1 = 28;
    private static final int INITIAL_BUFFER_CAPACITY = 36;

    private final List<Runnable> buffered = new ArrayList<>(INITIAL_BUFFER_CAPACITY);
    private int state = STATE_IDLE;
    private LookupKind kind = LookupKind.NONE;
    private int listVar;
    private int iterVar;
    private int rawVar;
    private int elemVar;
    private int targetVar;
    private int idxVar;
    private DeformerHolderKind targetHolderKind = DeformerHolderKind.NONE;
    private Label loopLabel;
    private Label incLabel;
    private Label notFoundLabel;
    private Label doneLabel;
    private boolean dropNextFrame;
    private int matchCount;

    MocInlineIndexOfRewriter(final MethodVisitor delegate) {
        super(ASM9, delegate);
    }

    int matchCount() {
        return matchCount;
    }

    @Override
    public void visitFrame(
            final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
        if (dropNextFrame) {
            dropNextFrame = false;
            return;
        }
        if (state == STATE_AFTER_LOOP_LABEL || state == STATE_AFTER_INC_LABEL || state == STATE_AFTER_NOT_FOUND_LABEL) {
            final Object[] localCopy = local == null ? null : local.clone();
            final Object[] stackCopy = stack == null ? null : stack.clone();
            buffered.add(() -> super.visitFrame(type, numLocal, localCopy, numStack, stackCopy));
            return;
        }
        flushBuffer();
        super.visitFrame(type, numLocal, local, numStack, stack);
    }

    @Override
    public void visitLineNumber(final int line, final Label start) {
        if (state != STATE_IDLE) {
            buffered.add(() -> super.visitLineNumber(line, start));
            return;
        }
        super.visitLineNumber(line, start);
    }

    @Override
    public void visitLabel(final Label label) {
        dropNextFrame = false;
        if (state == STATE_AFTER_ITER_STORE) {
            loopLabel = label;
            buffered.add(() -> super.visitLabel(label));
            state = STATE_AFTER_LOOP_LABEL;
            return;
        }
        if (state == STATE_AFTER_GOTO_DONE && label == incLabel) {
            buffered.add(() -> super.visitLabel(label));
            state = STATE_AFTER_INC_LABEL;
            return;
        }
        if (state == STATE_AFTER_GOTO_LOOP && label == notFoundLabel) {
            buffered.add(() -> super.visitLabel(label));
            state = STATE_AFTER_NOT_FOUND_LABEL;
            return;
        }
        if (state == STATE_AFTER_ICONST_M1 && label == doneLabel) {
            emitReplacement();
            return;
        }
        flushBuffer();
        super.visitLabel(label);
    }

    @Override
    public void visitVarInsn(final int opcode, final int varIndex) {
        dropNextFrame = false;
        if (state == STATE_IDLE) {
            if (opcode == ALOAD) {
                startBuffer(varIndex);
                return;
            }
            super.visitVarInsn(opcode, varIndex);
            return;
        }
        if (state == STATE_AFTER_ITERATOR && opcode == ASTORE) {
            iterVar = varIndex;
            buffered.add(() -> super.visitVarInsn(opcode, varIndex));
            state = STATE_AFTER_ITER_STORE;
            return;
        }
        if (state == STATE_AFTER_LOOP_LABEL && opcode == ALOAD && varIndex == iterVar) {
            buffered.add(() -> super.visitVarInsn(opcode, varIndex));
            state = STATE_AFTER_ITER_LOAD_HAS_NEXT;
            return;
        }
        if (state == STATE_AFTER_IFEQ_NOT_FOUND && opcode == ALOAD && varIndex == iterVar) {
            buffered.add(() -> super.visitVarInsn(opcode, varIndex));
            state = STATE_AFTER_ITER_LOAD_NEXT;
            return;
        }
        if (state == STATE_AFTER_NEXT && opcode == ASTORE) {
            rawVar = varIndex;
            buffered.add(() -> super.visitVarInsn(opcode, varIndex));
            state = STATE_AFTER_RAW_STORE;
            return;
        }
        if (state == STATE_AFTER_RAW_STORE && opcode == ALOAD && varIndex == rawVar) {
            buffered.add(() -> super.visitVarInsn(opcode, varIndex));
            state = STATE_AFTER_RAW_LOAD;
            return;
        }
        if (state == STATE_AFTER_CHECKCAST && opcode == ASTORE) {
            elemVar = varIndex;
            buffered.add(() -> super.visitVarInsn(opcode, varIndex));
            state = STATE_AFTER_ELEM_STORE;
            return;
        }
        if (state == STATE_AFTER_ICONST_0 && opcode == ISTORE) {
            buffered.add(() -> super.visitVarInsn(opcode, varIndex));
            state = STATE_AFTER_DUMMY_STORE;
            return;
        }
        if (state == STATE_AFTER_DUMMY_STORE && opcode == ALOAD && varIndex == elemVar) {
            buffered.add(() -> super.visitVarInsn(opcode, varIndex));
            state = STATE_AFTER_ELEM_LOAD;
            return;
        }
        if (state == STATE_AFTER_ELEM_LOAD && kind == LookupKind.ATLAS_GUID && opcode == ALOAD) {
            targetVar = varIndex;
            buffered.add(() -> super.visitVarInsn(opcode, varIndex));
            state = STATE_AFTER_TARGET_READY;
            return;
        }
        if (state == STATE_AFTER_GET_GUID && opcode == ALOAD) {
            targetVar = varIndex;
            buffered.add(() -> super.visitVarInsn(opcode, varIndex));
            state = kind == LookupKind.DEFORMER_GUID ? STATE_AFTER_DEFORMER_HOLDER_LOAD : STATE_AFTER_TARGET_READY;
            return;
        }
        if (state == STATE_AFTER_IFEQ_INC && opcode == ILOAD) {
            idxVar = varIndex;
            buffered.add(() -> super.visitVarInsn(opcode, varIndex));
            state = STATE_AFTER_IDX_LOAD;
            return;
        }
        flushBuffer();
        if (opcode == ALOAD) {
            startBuffer(varIndex);
            return;
        }
        super.visitVarInsn(opcode, varIndex);
    }

    @Override
    public void visitMethodInsn(
            final int opcode,
            final String owner,
            final String name,
            final String descriptor,
            final boolean isInterface) {
        dropNextFrame = false;
        if (state == STATE_AFTER_LIST_LOAD
                && opcode == INVOKEINTERFACE
                && LIST_INTERNAL.equals(owner)
                && METHOD_ITERATOR.equals(name)
                && DESC_ITERATOR.equals(descriptor)) {
            buffered.add(() -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface));
            state = STATE_AFTER_ITERATOR;
            return;
        }
        if (state == STATE_AFTER_ITER_LOAD_HAS_NEXT
                && opcode == INVOKEINTERFACE
                && ITERATOR_INTERNAL.equals(owner)
                && METHOD_HAS_NEXT.equals(name)
                && DESC_HAS_NEXT.equals(descriptor)) {
            buffered.add(() -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface));
            state = STATE_AFTER_HAS_NEXT;
            return;
        }
        if (state == STATE_AFTER_ITER_LOAD_NEXT
                && opcode == INVOKEINTERFACE
                && ITERATOR_INTERNAL.equals(owner)
                && METHOD_NEXT.equals(name)
                && DESC_NEXT.equals(descriptor)) {
            buffered.add(() -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface));
            state = STATE_AFTER_NEXT;
            return;
        }
        if (state == STATE_AFTER_ELEM_LOAD
                && kind == LookupKind.ART_MESH_GUID
                && opcode == INVOKEVIRTUAL
                && ART_MESH_INTERNAL.equals(owner)
                && METHOD_GET_GUID.equals(name)
                && DESC_DRAWABLE_GUID.equals(descriptor)) {
            buffered.add(() -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface));
            state = STATE_AFTER_GET_GUID;
            return;
        }
        if (state == STATE_AFTER_ELEM_LOAD
                && kind == LookupKind.DEFORMER_GUID
                && opcode == INVOKEVIRTUAL
                && DEFORMER_INTERNAL.equals(owner)
                && METHOD_GET_GUID.equals(name)
                && DESC_DEFORMER_GUID.equals(descriptor)) {
            buffered.add(() -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface));
            state = STATE_AFTER_GET_GUID;
            return;
        }
        if (state == STATE_AFTER_DEFORMER_HOLDER_LOAD
                && opcode == INVOKEVIRTUAL
                && METHOD_GET_TARGET_DEFORMER_GUID.equals(name)
                && DESC_DEFORMER_GUID.equals(descriptor)) {
            if (ART_MESH_INTERNAL.equals(owner)) {
                targetHolderKind = DeformerHolderKind.ART_MESH;
                buffered.add(() -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface));
                state = STATE_AFTER_TARGET_READY;
                return;
            }
            if (DEFORMER_INTERNAL.equals(owner)) {
                targetHolderKind = DeformerHolderKind.DEFORMER;
                buffered.add(() -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface));
                state = STATE_AFTER_TARGET_READY;
                return;
            }
        }
        if (state == STATE_AFTER_TARGET_READY
                && opcode == INVOKESTATIC
                && INTRINSICS_INTERNAL.equals(owner)
                && METHOD_ARE_EQUAL.equals(name)
                && DESC_ARE_EQUAL.equals(descriptor)) {
            buffered.add(() -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface));
            state = STATE_AFTER_ARE_EQUAL;
            return;
        }
        flushBuffer();
        super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
    }

    @Override
    public void visitTypeInsn(final int opcode, final String type) {
        dropNextFrame = false;
        if (state == STATE_AFTER_RAW_LOAD && opcode == CHECKCAST) {
            if (ART_MESH_INTERNAL.equals(type)) {
                kind = LookupKind.ART_MESH_GUID;
            } else if (DEFORMER_INTERNAL.equals(type)) {
                kind = LookupKind.DEFORMER_GUID;
            } else if (ATLAS_GUID_INTERNAL.equals(type)) {
                kind = LookupKind.ATLAS_GUID;
            } else {
                flushBuffer();
                super.visitTypeInsn(opcode, type);
                return;
            }
            buffered.add(() -> super.visitTypeInsn(opcode, type));
            state = STATE_AFTER_CHECKCAST;
            return;
        }
        flushBuffer();
        super.visitTypeInsn(opcode, type);
    }

    @Override
    public void visitInsn(final int opcode) {
        dropNextFrame = false;
        if (state == STATE_AFTER_ELEM_STORE && opcode == ICONST_0) {
            buffered.add(() -> super.visitInsn(opcode));
            state = STATE_AFTER_ICONST_0;
            return;
        }
        if (state == STATE_AFTER_NOT_FOUND_LABEL && opcode == ICONST_M1) {
            buffered.add(() -> super.visitInsn(opcode));
            state = STATE_AFTER_ICONST_M1;
            return;
        }
        flushBuffer();
        super.visitInsn(opcode);
    }

    @Override
    public void visitJumpInsn(final int opcode, final Label label) {
        dropNextFrame = false;
        if (state == STATE_AFTER_HAS_NEXT && opcode == IFEQ) {
            notFoundLabel = label;
            buffered.add(() -> super.visitJumpInsn(opcode, label));
            state = STATE_AFTER_IFEQ_NOT_FOUND;
            return;
        }
        if (state == STATE_AFTER_ARE_EQUAL && opcode == IFEQ) {
            incLabel = label;
            buffered.add(() -> super.visitJumpInsn(opcode, label));
            state = STATE_AFTER_IFEQ_INC;
            return;
        }
        if (state == STATE_AFTER_IDX_LOAD && opcode == GOTO) {
            doneLabel = label;
            buffered.add(() -> super.visitJumpInsn(opcode, label));
            state = STATE_AFTER_GOTO_DONE;
            return;
        }
        if (state == STATE_AFTER_IINC && opcode == GOTO && label == loopLabel) {
            buffered.add(() -> super.visitJumpInsn(opcode, label));
            state = STATE_AFTER_GOTO_LOOP;
            return;
        }
        flushBuffer();
        super.visitJumpInsn(opcode, label);
    }

    @Override
    public void visitIincInsn(final int varIndex, final int increment) {
        dropNextFrame = false;
        if (state == STATE_AFTER_INC_LABEL && varIndex == idxVar && increment == 1) {
            buffered.add(() -> super.visitIincInsn(varIndex, increment));
            state = STATE_AFTER_IINC;
            return;
        }
        flushBuffer();
        super.visitIincInsn(varIndex, increment);
    }

    @Override
    public void visitIntInsn(final int opcode, final int operand) {
        dropNextFrame = false;
        flushBuffer();
        super.visitIntInsn(opcode, operand);
    }

    @Override
    public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
        dropNextFrame = false;
        flushBuffer();
        super.visitFieldInsn(opcode, owner, name, descriptor);
    }

    @Override
    public void visitInvokeDynamicInsn(
            final String name,
            final String descriptor,
            final Handle bootstrapMethodHandle,
            final Object... bootstrapMethodArguments) {
        dropNextFrame = false;
        flushBuffer();
        super.visitInvokeDynamicInsn(name, descriptor, bootstrapMethodHandle, bootstrapMethodArguments);
    }

    @Override
    public void visitLdcInsn(final Object value) {
        dropNextFrame = false;
        flushBuffer();
        super.visitLdcInsn(value);
    }

    @Override
    public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
        dropNextFrame = false;
        flushBuffer();
        super.visitTableSwitchInsn(min, max, dflt, labels);
    }

    @Override
    public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
        dropNextFrame = false;
        flushBuffer();
        super.visitLookupSwitchInsn(dflt, keys, labels);
    }

    @Override
    public void visitMultiANewArrayInsn(final String descriptor, final int numDimensions) {
        dropNextFrame = false;
        flushBuffer();
        super.visitMultiANewArrayInsn(descriptor, numDimensions);
    }

    @Override
    public void visitMaxs(final int maxStack, final int maxLocals) {
        flushBuffer();
        super.visitMaxs(maxStack, maxLocals);
    }

    @Override
    public void visitEnd() {
        flushBuffer();
        super.visitEnd();
    }

    private void startBuffer(final int varIndex) {
        listVar = varIndex;
        state = STATE_AFTER_LIST_LOAD;
        kind = LookupKind.NONE;
        buffered.add(() -> super.visitVarInsn(ALOAD, varIndex));
    }

    private void emitReplacement() {
        matchCount++;
        super.visitVarInsn(ALOAD, listVar);
        super.visitVarInsn(ALOAD, targetVar);
        if (kind == LookupKind.DEFORMER_GUID) {
            if (targetHolderKind == DeformerHolderKind.ART_MESH) {
                super.visitMethodInsn(
                        INVOKEVIRTUAL, ART_MESH_INTERNAL, METHOD_GET_TARGET_DEFORMER_GUID, DESC_DEFORMER_GUID, false);
            } else if (targetHolderKind == DeformerHolderKind.DEFORMER) {
                super.visitMethodInsn(
                        INVOKEVIRTUAL, DEFORMER_INTERNAL, METHOD_GET_TARGET_DEFORMER_GUID, DESC_DEFORMER_GUID, false);
            } else {
                throw new IllegalStateException("Unexpected deformer holder kind: " + targetHolderKind);
            }
        }
        final String helperMethod =
                switch (kind) {
                    case ART_MESH_GUID -> HELPER_INDEX_OF_ART_MESH;
                    case DEFORMER_GUID -> HELPER_INDEX_OF_DEFORMER;
                    case ATLAS_GUID -> HELPER_INDEX_OF;
                    case NONE -> throw new IllegalStateException("Unexpected NONE lookup kind");
                };
        super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, helperMethod, HELPER_INDEX_DESC, false);
        super.visitLabel(loopLabel);
        super.visitLabel(incLabel);
        super.visitLabel(notFoundLabel);
        super.visitLabel(doneLabel);
        resetMatcher();
        dropNextFrame = true;
    }

    private void flushBuffer() {
        if (!buffered.isEmpty()) {
            for (final Runnable event : buffered) {
                event.run();
            }
        }
        resetMatcher();
    }

    private void resetMatcher() {
        buffered.clear();
        state = STATE_IDLE;
        kind = LookupKind.NONE;
        targetHolderKind = DeformerHolderKind.NONE;
        loopLabel = null;
        incLabel = null;
        notFoundLabel = null;
        doneLabel = null;
    }

    private enum DeformerHolderKind {
        NONE,
        ART_MESH,
        DEFORMER
    }

    private enum LookupKind {
        NONE,
        ART_MESH_GUID,
        DEFORMER_GUID,
        ATLAS_GUID
    }
}
