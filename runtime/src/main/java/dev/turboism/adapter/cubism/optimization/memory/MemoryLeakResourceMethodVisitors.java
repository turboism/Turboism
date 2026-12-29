package dev.turboism.adapter.cubism.optimization.memory;

import dev.turboism.adapter.cubism.optimization.InstructionReplayBuffer;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.mapping.verification.BytecodeContractTable;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Package-private ASM method visitors for document close, image resource cleanup, inspector
 * clearing, and zero-allocation parts traversal in {@link MemoryLeakMitigationTransformer}.
 */
final class MemoryLeakResourceMethodVisitors {

    private static final String CONTRACT_ID = "memory-leak-mitigation";

    @SuppressWarnings("unused")
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private MemoryLeakResourceMethodVisitors() {}

    static final class ModelingDocCloseMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker;
        private boolean instrumented;

        ModelingDocCloseMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.tracker = tracker;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.IRETURN) {
                final Label skipNotify = new Label();
                mv.visitInsn(Opcodes.DUP);
                mv.visitJumpInsn(Opcodes.IFEQ, skipNotify);
                MemoryLeakMitigationTransformer.emitConsumerNotify(
                        mv,
                        classVersion,
                        MemoryLeakMitigationBridge.MODEL_DOC_CLOSE_SLOT,
                        MemoryLeakMitigationTransformer.SLOT_THIS);
                mv.visitLabel(skipNotify);
                if (!instrumented) {
                    instrumented = true;
                    tracker.recordSite();
                }
            }
            super.visitInsn(opcode);
        }
    }

    /**
     * Guards the {@code releasedRetainUserData_forDebug.add(...)} call inside
     * {@code CImageResource.releaseResource} behind the debug retain {@code Predicate} slot.
     */
    static final class ImageReleaseMethodVisitor extends MethodVisitor {
        private final int classVersion;
        private final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker;
        private int matchStep;
        private int debugUserVar = -1;
        private boolean patched;

        ImageReleaseMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.tracker = tracker;
        }

        private void flushMatchedPrefix() {
            if (matchStep >= 1) mv.visitVarInsn(Opcodes.ALOAD, MemoryLeakMitigationTransformer.SLOT_THIS);
            if (matchStep >= 2) {
                mv.visitFieldInsn(
                        Opcodes.GETFIELD,
                        MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER,
                        MemoryLeakMitigationTarget.RELEASED_DEBUG_FIELD,
                        "L" + MemoryLeakMitigationTransformer.ARRAY_LIST_OWNER + ";");
            }
            if (matchStep >= 3) mv.visitVarInsn(Opcodes.ALOAD, debugUserVar);
            if (matchStep >= 4) {
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        MemoryLeakMitigationTransformer.ARRAY_LIST_OWNER,
                        MemoryLeakMitigationTransformer.ARRAY_LIST_ADD_METHOD,
                        MemoryLeakMitigationTransformer.ARRAY_LIST_ADD_DESCRIPTOR,
                        false);
            }
            matchStep = 0;
        }

        @Override
        public void visitVarInsn(final int opcode, final int var) {
            if (!patched && opcode == Opcodes.ALOAD) {
                if (var == MemoryLeakMitigationTransformer.SLOT_THIS && matchStep == 0) {
                    matchStep = 1;
                    return;
                }
                if (matchStep == 2) {
                    debugUserVar = var;
                    matchStep = 3;
                    return;
                }
            }
            flushMatchedPrefix();
            super.visitVarInsn(opcode, var);
        }

        @Override
        public void visitFieldInsn(
                final int opcode, final String fieldOwner, final String name, final String descriptor) {
            if (!patched
                    && opcode == Opcodes.GETFIELD
                    && matchStep == 1
                    && MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER.equals(fieldOwner)
                    && MemoryLeakMitigationTarget.RELEASED_DEBUG_FIELD.equals(name)) {
                matchStep = 2;
                return;
            }
            flushMatchedPrefix();
            super.visitFieldInsn(opcode, fieldOwner, name, descriptor);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String methodOwner,
                final String name,
                final String descriptor,
                final boolean itf) {
            if (!patched
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && matchStep == 3
                    && MemoryLeakMitigationTransformer.ARRAY_LIST_OWNER.equals(methodOwner)
                    && MemoryLeakMitigationTransformer.ARRAY_LIST_ADD_METHOD.equals(name)
                    && MemoryLeakMitigationTransformer.ARRAY_LIST_ADD_DESCRIPTOR.equals(descriptor)) {
                matchStep = 4;
                return;
            }
            flushMatchedPrefix();
            super.visitMethodInsn(opcode, methodOwner, name, descriptor, itf);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (!patched && opcode == Opcodes.POP && matchStep == 4) {
                matchStep = 0;
                patched = true;
                emitGuardedDebugRetain();
                tracker.recordSite();
                return;
            }
            flushMatchedPrefix();
            super.visitInsn(opcode);
        }

        private void emitGuardedDebugRetain() {
            final Label popFallback = new Label();
            final Label doAdd = new Label();
            final Label done = new Label();
            SlotBridgeEmitter.emitPredicateConsult(
                    mv, classVersion, MemoryLeakMitigationBridge.RETAIN_DEBUG_IMAGE_USER_SLOT, popFallback);
            mv.visitVarInsn(Opcodes.ALOAD, MemoryLeakMitigationTransformer.SLOT_THIS);
            SlotBridgeEmitter.emitTest(mv);
            mv.visitJumpInsn(Opcodes.IFEQ, done);
            mv.visitJumpInsn(Opcodes.GOTO, doAdd);
            mv.visitLabel(popFallback);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(doAdd);
            matchStep = 4;
            flushMatchedPrefix();
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(done);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            flushMatchedPrefix();
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            flushMatchedPrefix();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            flushMatchedPrefix();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLabel(final Label label) {
            flushMatchedPrefix();
            super.visitLabel(label);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            flushMatchedPrefix();
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int var, final int increment) {
            flushMatchedPrefix();
            super.visitIincInsn(var, increment);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name, final String descriptor, final Handle bootstrap, final Object... args) {
            flushMatchedPrefix();
            super.visitInvokeDynamicInsn(name, descriptor, bootstrap, args);
        }
    }

    /**
     * Rewrites {@code CImageResource$a.f()} so achieving one idle archive continues looping over all
     * remaining idle image resources instead of breaking early on {@code if (archived) break;}.
     */
    static final class ImageArchiveCleanupVisitor extends MethodVisitor {
        private final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker;
        private int matchStep;
        private int archivedFlagVar = -1;
        private Label loopHeadLabel;
        private boolean patched;

        ImageArchiveCleanupVisitor(
                final MethodVisitor delegate, final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.tracker = tracker;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String methodOwner,
                final String name,
                final String descriptor,
                final boolean itf) {
            super.visitMethodInsn(opcode, methodOwner, name, descriptor, itf);
            if (!patched
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && MemoryLeakMitigationTarget.IMAGE_RESOURCE_OWNER.equals(methodOwner)
                    && MemoryLeakMitigationTarget.ARCHIVE_IF_IDLE_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.BOOLEAN_GETTER_DESCRIPTOR.equals(descriptor)) {
                matchStep = 1;
            } else {
                matchStep = 0;
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            super.visitInsn(opcode);
            matchStep = (!patched && matchStep == 1 && opcode == Opcodes.IOR) ? 2 : 0;
        }

        @Override
        public void visitVarInsn(final int opcode, final int var) {
            super.visitVarInsn(opcode, var);
            if (!patched && opcode == Opcodes.ISTORE && matchStep == 2) {
                archivedFlagVar = var;
                matchStep = 3;
            } else if (!patched && opcode == Opcodes.ILOAD && matchStep == 3 && var == archivedFlagVar) {
                matchStep = 4;
            } else {
                matchStep = 0;
            }
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            if (!patched && opcode == Opcodes.IFEQ && matchStep == 4) {
                loopHeadLabel = label;
                matchStep = 5;
                super.visitJumpInsn(opcode, label);
                return;
            }
            if (!patched && opcode == Opcodes.GOTO && matchStep == 5 && loopHeadLabel != null) {
                // Continue iterating so every idle image resource is archived in a single sweep.
                patched = true;
                matchStep = 0;
                super.visitJumpInsn(Opcodes.GOTO, loopHeadLabel);
                tracker.recordSite();
                return;
            }
            matchStep = 0;
            super.visitJumpInsn(opcode, label);
        }
    }

    /** Fixes the inverted {@code IF_ACMPNE} sentinel comparison in {@code CWritableImage.flush()}. */
    static final class WritableImageFlushVisitor extends MethodVisitor {
        private final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker;
        private boolean sawSentinelGetter;
        private boolean patched;

        WritableImageFlushVisitor(
                final MethodVisitor delegate, final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.tracker = tracker;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String methodOwner,
                final String name,
                final String descriptor,
                final boolean itf) {
            super.visitMethodInsn(opcode, methodOwner, name, descriptor, itf);
            sawSentinelGetter = !patched
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && MemoryLeakMitigationTransformer.C_IMAGE_COMPANION_OWNER.equals(methodOwner)
                    && MemoryLeakMitigationTransformer.SENTINEL_IMAGE_METHOD.equals(name)
                    && MemoryLeakMitigationTransformer.SENTINEL_IMAGE_DESCRIPTOR.equals(descriptor);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            if (!patched && sawSentinelGetter && opcode == Opcodes.IF_ACMPNE) {
                sawSentinelGetter = false;
                patched = true;
                super.visitJumpInsn(Opcodes.IF_ACMPEQ, label);
                tracker.recordSite();
                return;
            }
            sawSentinelGetter = false;
            super.visitJumpInsn(opcode, label);
        }
    }

    /** Clears retained inspector targets when {@code palette/inspector/d.a(List)} exits on an empty list. */
    static final class InspectorUpdateVisitor extends MethodVisitor {
        private final int classVersion;
        private final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker;
        private boolean sawEmptyCheck;
        private boolean instrumented;

        InspectorUpdateVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.tracker = tracker;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String methodOwner,
                final String name,
                final String descriptor,
                final boolean itf) {
            super.visitMethodInsn(opcode, methodOwner, name, descriptor, itf);
            if (!instrumented
                    && opcode == Opcodes.INVOKEINTERFACE
                    && MemoryLeakMitigationTransformer.LIST_OWNER.equals(methodOwner)
                    && MemoryLeakMitigationTransformer.LIST_IS_EMPTY_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.BOOLEAN_GETTER_DESCRIPTOR.equals(descriptor)) {
                sawEmptyCheck = true;
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            if (!instrumented && sawEmptyCheck && opcode == Opcodes.RETURN) {
                instrumented = true;
                MemoryLeakMitigationTransformer.emitConsumerNotify(
                        mv,
                        classVersion,
                        MemoryLeakMitigationBridge.INSPECTOR_CLEAR_SLOT,
                        MemoryLeakMitigationTransformer.SLOT_THIS);
                tracker.recordSite();
            }
            super.visitInsn(opcode);
        }
    }

    /** Replaces tail-recursive {@code CollectionsKt.drop(1)} copying with zero-allocation indexed traversal. */
    static final class PartsDropTraversalMethodVisitor extends MethodVisitor {
        private static final int PARTS_LIST_VAR = 5;
        private static final int PARTS_NODE_VAR = 6;
        private static final int DROP_TAIL_VAR = 7;
        private static final int SCRATCH_NODE_VAR = 8;
        private static final int PARTS_INDEX_SLOT = 24;
        private static final int PARTS_SIZE_SLOT = 25;
        private static final int MIN_METHOD_ARG_MAX_VAR = 6;

        private static final int ENTRY_SEEK = 0;
        private static final int ENTRY_ALOAD_LIST = 1;
        private static final int ENTRY_IS_EMPTY = 2;
        private static final int ENTRY_IFEQ = 3;
        private static final int ENTRY_RETURN = 4;
        private static final int ENTRY_NON_EMPTY_LABEL = 5;
        private static final int ENTRY_SECOND_ALOAD = 6;
        private static final int ENTRY_DONE = 7;

        private static final int DROP_SEEK = 0;
        private static final int DROP_ALOAD_LIST = 1;
        private static final int DROP_CAST_ITERABLE = 2;
        private static final int DROP_ICONST_1 = 3;
        private static final int DROP_CALL = 4;
        private static final int DROP_ASTORE_TAIL = 5;
        private static final int DROP_ALOAD_NODE = 6;
        private static final int DROP_ASTORE_SCRATCH = 7;
        private static final int DROP_ALOAD_TAIL = 8;
        private static final int DROP_ASTORE_LIST = 9;
        private static final int DROP_ALOAD_SCRATCH = 10;
        private static final int DROP_ASTORE_NODE = 11;
        private static final int DROP_DONE = 12;

        private final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker;
        private final InstructionReplayBuffer pendingBuffer = new InstructionReplayBuffer();

        private Label entryLoopLabel;
        private Label nonEmptyLabel;
        private boolean codeStarted;
        private int entryStage = ENTRY_SEEK;
        private int dropStage = DROP_SEEK;
        private boolean entryRewritten;
        private boolean dropRewritten;
        private int maxVarUsed = MIN_METHOD_ARG_MAX_VAR;

        PartsDropTraversalMethodVisitor(
                final MethodVisitor delegate, final MemoryLeakMitigationTransformer.ClassRewriteTracker tracker) {
            super(Opcodes.ASM9, delegate);
            this.tracker = tracker;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            codeStarted = true;
            // Normalize non-RandomAccess lists once per invocation so indexed reads stay O(1).
            mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
            final Label randomAccessReady = new Label();
            mv.visitJumpInsn(Opcodes.IFNULL, randomAccessReady);
            mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, MemoryLeakMitigationTransformer.RANDOM_ACCESS_OWNER);
            mv.visitJumpInsn(Opcodes.IFNE, randomAccessReady);
            mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
            mv.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    MemoryLeakMitigationTransformer.LIST_OWNER,
                    MemoryLeakMitigationTransformer.LIST_IS_EMPTY_METHOD,
                    MemoryLeakMitigationTarget.BOOLEAN_GETTER_DESCRIPTOR,
                    true);
            mv.visitJumpInsn(Opcodes.IFNE, randomAccessReady);
            mv.visitTypeInsn(Opcodes.NEW, MemoryLeakMitigationTransformer.ARRAY_LIST_OWNER);
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
            mv.visitMethodInsn(
                    Opcodes.INVOKESPECIAL,
                    MemoryLeakMitigationTransformer.ARRAY_LIST_OWNER,
                    MemoryLeakMitigationTransformer.CTOR_METHOD,
                    MemoryLeakMitigationTransformer.ARRAY_LIST_COLLECTION_CTOR_DESCRIPTOR,
                    false);
            mv.visitVarInsn(Opcodes.ASTORE, PARTS_LIST_VAR);
            mv.visitLabel(randomAccessReady);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitVarInsn(Opcodes.ISTORE, PARTS_INDEX_SLOT);
            mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
            mv.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    MemoryLeakMitigationTransformer.LIST_OWNER,
                    MemoryLeakMitigationTransformer.LIST_SIZE_METHOD,
                    MemoryLeakMitigationTransformer.INT_GETTER_DESCRIPTOR,
                    true);
            mv.visitVarInsn(Opcodes.ISTORE, PARTS_SIZE_SLOT);
        }

        @Override
        public void visitLabel(final Label label) {
            if (entryStage == ENTRY_SEEK && codeStarted && entryLoopLabel == null) {
                entryLoopLabel = label;
                super.visitLabel(label);
                return;
            }
            if (entryStage == ENTRY_RETURN && label == nonEmptyLabel) {
                entryStage = ENTRY_NON_EMPTY_LABEL;
                pendingBuffer.recordLabel(label);
                return;
            }
            abortActiveBuffers();
            super.visitLabel(label);
        }

        @Override
        public void visitFrame(
                final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
            if ((entryStage > ENTRY_SEEK && entryStage < ENTRY_DONE)
                    || (dropStage > DROP_SEEK && dropStage < DROP_DONE)) {
                return;
            }
            super.visitFrame(type, numLocal, local, numStack, stack);
        }

        @Override
        public void visitLineNumber(final int line, final Label start) {
            if ((entryStage > ENTRY_SEEK && entryStage < ENTRY_DONE)
                    || (dropStage > DROP_SEEK && dropStage < DROP_DONE)) {
                return;
            }
            super.visitLineNumber(line, start);
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            final int width = (opcode == Opcodes.LLOAD
                            || opcode == Opcodes.LSTORE
                            || opcode == Opcodes.DLOAD
                            || opcode == Opcodes.DSTORE)
                    ? 2
                    : 1;
            maxVarUsed = Math.max(maxVarUsed, varIndex + width - 1);
            if (entryStage == ENTRY_SEEK && opcode == Opcodes.ALOAD && varIndex == PARTS_LIST_VAR) {
                entryStage = ENTRY_ALOAD_LIST;
                pendingBuffer.recordVarInsn(opcode, varIndex);
                return;
            }
            if (entryStage == ENTRY_NON_EMPTY_LABEL && opcode == Opcodes.ALOAD && varIndex == PARTS_LIST_VAR) {
                entryStage = ENTRY_SECOND_ALOAD;
                pendingBuffer.recordVarInsn(opcode, varIndex);
                return;
            }
            if (entryStage > ENTRY_SEEK && entryStage < ENTRY_DONE) {
                abortEntryBuffer();
            }
            if (entryRewritten && !dropRewritten) {
                if (handleDropVarInsn(opcode, varIndex)) {
                    return;
                }
            }
            super.visitVarInsn(opcode, varIndex);
        }

        private boolean handleDropVarInsn(final int opcode, final int varIndex) {
            final int nextStage =
                    switch (dropStage) {
                        case DROP_SEEK ->
                            (opcode == Opcodes.ALOAD && varIndex == PARTS_LIST_VAR) ? DROP_ALOAD_LIST : -1;
                        case DROP_CALL ->
                            (opcode == Opcodes.ASTORE && varIndex == DROP_TAIL_VAR) ? DROP_ASTORE_TAIL : -1;
                        case DROP_ASTORE_TAIL ->
                            (opcode == Opcodes.ALOAD && varIndex == PARTS_NODE_VAR) ? DROP_ALOAD_NODE : -1;
                        case DROP_ALOAD_NODE ->
                            (opcode == Opcodes.ASTORE && varIndex == SCRATCH_NODE_VAR) ? DROP_ASTORE_SCRATCH : -1;
                        case DROP_ASTORE_SCRATCH ->
                            (opcode == Opcodes.ALOAD && varIndex == DROP_TAIL_VAR) ? DROP_ALOAD_TAIL : -1;
                        case DROP_ALOAD_TAIL ->
                            (opcode == Opcodes.ASTORE && varIndex == PARTS_LIST_VAR) ? DROP_ASTORE_LIST : -1;
                        case DROP_ASTORE_LIST ->
                            (opcode == Opcodes.ALOAD && varIndex == SCRATCH_NODE_VAR) ? DROP_ALOAD_SCRATCH : -1;
                        case DROP_ALOAD_SCRATCH ->
                            (opcode == Opcodes.ASTORE && varIndex == PARTS_NODE_VAR) ? DROP_ASTORE_NODE : -1;
                        default -> -1;
                    };
            if (nextStage > 0) {
                dropStage = nextStage;
                pendingBuffer.recordVarInsn(opcode, varIndex);
                return true;
            }
            if (dropStage > DROP_SEEK) {
                abortDropBuffer();
                if (opcode == Opcodes.ALOAD && varIndex == PARTS_LIST_VAR) {
                    dropStage = DROP_ALOAD_LIST;
                    pendingBuffer.recordVarInsn(opcode, varIndex);
                    return true;
                }
            }
            return false;
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            if (entryRewritten
                    && !dropRewritten
                    && dropStage == DROP_ALOAD_LIST
                    && opcode == Opcodes.CHECKCAST
                    && MemoryLeakMitigationTransformer.ITERABLE_OWNER.equals(type)) {
                dropStage = DROP_CAST_ITERABLE;
                pendingBuffer.recordTypeInsn(opcode, type);
                return;
            }
            abortActiveBuffers();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (entryStage == ENTRY_IFEQ && opcode == Opcodes.RETURN) {
                entryStage = ENTRY_RETURN;
                pendingBuffer.recordInsn(opcode);
                return;
            }
            if (entryRewritten && !dropRewritten && dropStage == DROP_CAST_ITERABLE && opcode == Opcodes.ICONST_1) {
                dropStage = DROP_ICONST_1;
                pendingBuffer.recordInsn(opcode);
                return;
            }
            abortActiveBuffers();
            super.visitInsn(opcode);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (entryStage == ENTRY_ALOAD_LIST
                    && opcode == Opcodes.INVOKEINTERFACE
                    && MemoryLeakMitigationTransformer.LIST_OWNER.equals(owner)
                    && MemoryLeakMitigationTransformer.LIST_IS_EMPTY_METHOD.equals(name)
                    && MemoryLeakMitigationTarget.BOOLEAN_GETTER_DESCRIPTOR.equals(descriptor)) {
                entryStage = ENTRY_IS_EMPTY;
                pendingBuffer.recordMethodInsn(opcode, owner, name, descriptor, isInterface);
                return;
            }
            if (entryStage == ENTRY_SECOND_ALOAD
                    && opcode == Opcodes.INVOKESTATIC
                    && MemoryLeakMitigationTransformer.KOTLIN_COLLECTIONS_OWNER.equals(owner)
                    && MemoryLeakMitigationTransformer.KOTLIN_FIRST_METHOD.equals(name)
                    && MemoryLeakMitigationTransformer.KOTLIN_FIRST_DESCRIPTOR.equals(descriptor)) {
                pendingBuffer.clear();
                mv.visitVarInsn(Opcodes.ILOAD, PARTS_INDEX_SLOT);
                mv.visitVarInsn(Opcodes.ILOAD, PARTS_SIZE_SLOT);
                mv.visitJumpInsn(Opcodes.IF_ICMPLT, nonEmptyLabel);
                mv.visitInsn(Opcodes.RETURN);
                mv.visitLabel(nonEmptyLabel);
                mv.visitVarInsn(Opcodes.ALOAD, PARTS_LIST_VAR);
                mv.visitVarInsn(Opcodes.ILOAD, PARTS_INDEX_SLOT);
                mv.visitMethodInsn(
                        Opcodes.INVOKEINTERFACE,
                        MemoryLeakMitigationTransformer.LIST_OWNER,
                        MemoryLeakMitigationTransformer.LIST_GET_METHOD,
                        MemoryLeakMitigationTransformer.LIST_GET_DESCRIPTOR,
                        true);
                entryRewritten = true;
                entryStage = ENTRY_DONE;
                return;
            }
            if (entryRewritten
                    && !dropRewritten
                    && dropStage == DROP_ICONST_1
                    && opcode == Opcodes.INVOKESTATIC
                    && MemoryLeakMitigationTransformer.KOTLIN_COLLECTIONS_OWNER.equals(owner)
                    && MemoryLeakMitigationTransformer.KOTLIN_DROP_METHOD.equals(name)
                    && MemoryLeakMitigationTransformer.KOTLIN_DROP_DESCRIPTOR.equals(descriptor)) {
                dropStage = DROP_CALL;
                pendingBuffer.recordMethodInsn(opcode, owner, name, descriptor, isInterface);
                return;
            }
            abortActiveBuffers();
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            if (entryStage == ENTRY_IS_EMPTY && opcode == Opcodes.IFEQ) {
                nonEmptyLabel = label;
                entryStage = ENTRY_IFEQ;
                pendingBuffer.recordJumpInsn(opcode, label);
                return;
            }
            if (entryRewritten
                    && !dropRewritten
                    && dropStage == DROP_ASTORE_NODE
                    && opcode == Opcodes.GOTO
                    && entryLoopLabel != null
                    && label == entryLoopLabel) {
                pendingBuffer.clear();
                mv.visitIincInsn(PARTS_INDEX_SLOT, 1);
                mv.visitJumpInsn(Opcodes.GOTO, label);
                dropRewritten = true;
                dropStage = DROP_DONE;
                return;
            }
            abortActiveBuffers();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            abortActiveBuffers();
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            abortActiveBuffers();
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            abortActiveBuffers();
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            maxVarUsed = Math.max(maxVarUsed, varIndex);
            abortActiveBuffers();
            super.visitIincInsn(varIndex, increment);
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name,
                final String descriptor,
                final org.objectweb.asm.Handle bootstrapMethodHandle,
                final Object... bootstrapMethodArguments) {
            abortActiveBuffers();
            super.visitInvokeDynamicInsn(name, descriptor, bootstrapMethodHandle, bootstrapMethodArguments);
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
            abortActiveBuffers();
            super.visitTableSwitchInsn(min, max, dflt, labels);
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            abortActiveBuffers();
            super.visitLookupSwitchInsn(dflt, keys, labels);
        }

        @Override
        public void visitMultiANewArrayInsn(final String descriptor, final int numDimensions) {
            abortActiveBuffers();
            super.visitMultiANewArrayInsn(descriptor, numDimensions);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            abortActiveBuffers();
            if (entryRewritten && dropRewritten && maxVarUsed < PARTS_INDEX_SLOT) {
                tracker.recordSite();
            }
            super.visitMaxs(maxStack, Math.max(maxLocals, PARTS_SIZE_SLOT + 1));
        }

        private void abortActiveBuffers() {
            if (entryStage > ENTRY_SEEK && entryStage < ENTRY_DONE) {
                abortEntryBuffer();
            }
            if (dropStage > DROP_SEEK && dropStage < DROP_DONE) {
                abortDropBuffer();
            }
        }

        private void abortEntryBuffer() {
            pendingBuffer.replayAndClear(mv);
            entryStage = ENTRY_DONE;
        }

        private void abortDropBuffer() {
            pendingBuffer.replayAndClear(mv);
            dropStage = DROP_SEEK;
        }
    }
}
