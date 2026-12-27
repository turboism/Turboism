package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Weaves loader-neutral mirror synchronization callbacks into Cubism edit, update, and undo
 * lifecycle seams without mutating native bytecode behavior when inactive.
 */
final class MirrorSyncTransformer implements TargetedClassFileTransformer {

    private static final String TABLE = "mirror-sync";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(TABLE);

    static final String MODEL_SOURCE_OWNER = TargetClassTable.baselineValue(TABLE, "modelSourceOwner");
    static final String EDIT_MODE_OWNER = TargetClassTable.baselineValue(TABLE, "editModeOwner");
    static final String UNDO_MANAGER_OWNER = TargetClassTable.baselineValue(TABLE, "undoManagerOwner");

    private static final String UPDATE_METHOD = TargetClassTable.baselineValue(TABLE, "updateMethod");
    private static final String UPDATE_DESC = TargetClassTable.baselineValue(TABLE, "updateDesc");
    private static final String BEGIN_EDIT_METHOD = TargetClassTable.baselineValue(TABLE, "beginEditMethod");
    private static final String BEGIN_EDIT_DESC = TargetClassTable.baselineValue(TABLE, "beginEditDesc");
    private static final String END_EDIT_METHOD = TargetClassTable.baselineValue(TABLE, "endEditMethod");
    private static final String END_EDIT_DESC = TargetClassTable.baselineValue(TABLE, "endEditDesc");
    private static final String UNDO_METHOD = TargetClassTable.baselineValue(TABLE, "undoMethod");
    private static final String REDO_METHOD = TargetClassTable.baselineValue(TABLE, "redoMethod");
    private static final String VOID_DESC = TargetClassTable.baselineValue(TABLE, "voidDesc");

    private static final String CONSUMER_OWNER = "java/util/function/Consumer";
    private static final String BI_CONSUMER_OWNER = "java/util/function/BiConsumer";
    private static final String BI_PREDICATE_OWNER = "java/util/function/BiPredicate";
    private static final String BOOLEAN_OWNER = "java/lang/Boolean";
    private static final String THROWABLE_OWNER = "java/lang/Throwable";
    private static final int EXTRA_STACK_SLOTS = 4;
    private static final int EXTRA_LOCAL_SLOTS = 2;

    private final ClassLoader expectedLoader;
    private final AtomicInteger wovenSites = new AtomicInteger();

    MirrorSyncTransformer(final ClassLoader expectedLoader) {
        this.expectedLoader = Objects.requireNonNull(expectedLoader, "expectedLoader");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(MODEL_SOURCE_OWNER, EDIT_MODE_OWNER, UNDO_MANAGER_OWNER);
    }

    int wovenSites() {
        return wovenSites.get();
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (loader != expectedLoader || className == null || classfileBuffer == null) {
            return null;
        }
        if (!MODEL_SOURCE_OWNER.equals(className)
                && !EDIT_MODE_OWNER.equals(className)
                && !UNDO_MANAGER_OWNER.equals(className)) {
            return null;
        }
        final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
        final Map<String, Integer> freshLocals = scanMethodMaxLocals(reader);
        final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, loader);
        final int[] count = {0};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    private int classVersion;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.classVersion = version;
                        super.visit(version, access, name, signature, superName, interfaces);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
                        final int scratchLocal = freshLocals.getOrDefault(name + descriptor, 16);
                        if (MODEL_SOURCE_OWNER.equals(className)
                                && UPDATE_METHOD.equals(name)
                                && UPDATE_DESC.equals(descriptor)) {
                            count[0]++;
                            return new UpdateEntryVisitor(mv, classVersion);
                        }
                        if (EDIT_MODE_OWNER.equals(className)
                                && BEGIN_EDIT_METHOD.equals(name)
                                && BEGIN_EDIT_DESC.equals(descriptor)) {
                            count[0]++;
                            return new BeginEditReturnVisitor(mv, classVersion, scratchLocal);
                        }
                        if (EDIT_MODE_OWNER.equals(className)
                                && END_EDIT_METHOD.equals(name)
                                && END_EDIT_DESC.equals(descriptor)) {
                            count[0]++;
                            return new EndEditVisitor(mv, classVersion, scratchLocal);
                        }
                        if (UNDO_MANAGER_OWNER.equals(className)
                                && (UNDO_METHOD.equals(name) || REDO_METHOD.equals(name))
                                && VOID_DESC.equals(descriptor)) {
                            count[0]++;
                            return new UndoScopeVisitor(mv, classVersion, scratchLocal);
                        }
                        return mv;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        if (count[0] == 0) {
            return null;
        }
        wovenSites.addAndGet(count[0]);
        return writer.toByteArray();
    }

    /** Pre-scans every method to reserve a guaranteed-unused scratch local variable index. */
    private static Map<String, Integer> scanMethodMaxLocals(final ClassReader reader) {
        final Map<String, Integer> map = new HashMap<>();
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final String key = name + descriptor;
                        final int paramSlots = Type.getArgumentsAndReturnSizes(descriptor) >> 2;
                        final int[] maxSlot = {Math.max(1, paramSlots)};
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitVarInsn(final int opcode, final int varIndex) {
                                final int width = (opcode == Opcodes.LLOAD
                                                || opcode == Opcodes.LSTORE
                                                || opcode == Opcodes.DLOAD
                                                || opcode == Opcodes.DSTORE)
                                        ? 2
                                        : 1;
                                maxSlot[0] = Math.max(maxSlot[0], varIndex + width);
                            }

                            @Override
                            public void visitIincInsn(final int varIndex, final int increment) {
                                maxSlot[0] = Math.max(maxSlot[0], varIndex + 1);
                            }

                            @Override
                            public void visitMaxs(final int maxStack, final int maxLocals) {
                                maxSlot[0] = Math.max(maxSlot[0], maxLocals);
                            }

                            @Override
                            public void visitEnd() {
                                map.put(key, maxSlot[0]);
                            }
                        };
                    }
                },
                ClassReader.SKIP_FRAMES);
        return map;
    }

    /** Defers original exception handlers so injected callback guards always match first. */
    private abstract static class GuardedMethodVisitor extends MethodVisitor {

        private final int classVersion;
        private final List<Handler> originalHandlers = new ArrayList<>();

        GuardedMethodVisitor(final MethodVisitor mv, final int classVersion) {
            super(Opcodes.ASM9, mv);
            this.classVersion = classVersion;
        }

        int classVersion() {
            return classVersion;
        }

        @Override
        public void visitTryCatchBlock(final Label start, final Label end, final Label handler, final String type) {
            originalHandlers.add(new Handler(start, end, handler, type));
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            for (final Handler handler : originalHandlers) {
                super.visitTryCatchBlock(handler.start(), handler.end(), handler.target(), handler.type());
            }
            super.visitMaxs(maxStack + EXTRA_STACK_SLOTS, maxLocals + EXTRA_LOCAL_SLOTS);
        }

        protected void emitGuardedTryCatch(final Label start, final Label end, final Label handler) {
            super.visitTryCatchBlock(start, end, handler, THROWABLE_OWNER);
        }

        MethodVisitor delegate() {
            return mv;
        }
    }

    private static final class UpdateEntryVisitor extends GuardedMethodVisitor {

        UpdateEntryVisitor(final MethodVisitor mv, final int classVersion) {
            super(mv, classVersion);
        }

        @Override
        public void visitCode() {
            super.visitCode();
            emitConsumerOnThis(this, MirrorSyncBridge.BEFORE_UPDATE_PROPERTY);
        }
    }

    private static final class BeginEditReturnVisitor extends GuardedMethodVisitor {

        private final int resultLocal;

        BeginEditReturnVisitor(final MethodVisitor mv, final int classVersion, final int resultLocal) {
            super(mv, classVersion);
            this.resultLocal = resultLocal;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.ARETURN) {
                super.visitVarInsn(Opcodes.ASTORE, resultLocal);
                emitBiConsumer(this, MirrorSyncBridge.AFTER_BEGIN_EDIT_PROPERTY, resultLocal);
                super.visitVarInsn(Opcodes.ALOAD, resultLocal);
            }
            super.visitInsn(opcode);
        }
    }

    private static final class EndEditVisitor extends GuardedMethodVisitor {

        private final int returnLocal;

        EndEditVisitor(final MethodVisitor mv, final int classVersion, final int returnLocal) {
            super(mv, classVersion);
            this.returnLocal = returnLocal;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            emitForceCancelCheck(this);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.IRETURN) {
                super.visitVarInsn(Opcodes.ISTORE, returnLocal);
                emitConsumerOnThis(this, MirrorSyncBridge.AFTER_END_EDIT_PROPERTY);
                super.visitVarInsn(Opcodes.ILOAD, returnLocal);
            }
            super.visitInsn(opcode);
        }

        /** Forces {@code cancel = true} when the conflict blocker rejects a simultaneous edit. */
        private static void emitForceCancelCheck(final GuardedMethodVisitor visitor) {
            final MethodVisitor out = visitor.delegate();
            final Label start = new Label();
            final Label end = new Label();
            final Label handler = new Label();
            final Label discard = new Label();
            final Label done = new Label();
            visitor.emitGuardedTryCatch(start, end, handler);
            out.visitLabel(start);
            SlotBridgeEmitter.emitGetSlot(out, visitor.classVersion(), MirrorSyncBridge.BEFORE_END_EDIT_PROPERTY);
            out.visitInsn(Opcodes.DUP);
            out.visitTypeInsn(Opcodes.INSTANCEOF, BI_PREDICATE_OWNER);
            out.visitJumpInsn(Opcodes.IFEQ, discard);
            out.visitTypeInsn(Opcodes.CHECKCAST, BI_PREDICATE_OWNER);
            out.visitVarInsn(Opcodes.ALOAD, 0);
            out.visitVarInsn(Opcodes.ILOAD, 1);
            out.visitMethodInsn(Opcodes.INVOKESTATIC, BOOLEAN_OWNER, "valueOf", "(Z)Ljava/lang/Boolean;", false);
            out.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    BI_PREDICATE_OWNER,
                    "test",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Z",
                    true);
            out.visitJumpInsn(Opcodes.IFEQ, end);
            out.visitInsn(Opcodes.ICONST_1);
            out.visitVarInsn(Opcodes.ISTORE, 1);
            out.visitJumpInsn(Opcodes.GOTO, end);
            out.visitLabel(discard);
            out.visitInsn(Opcodes.POP);
            out.visitLabel(end);
            out.visitJumpInsn(Opcodes.GOTO, done);
            out.visitLabel(handler);
            out.visitInsn(Opcodes.POP);
            out.visitLabel(done);
        }
    }

    private static final class UndoScopeVisitor extends GuardedMethodVisitor {

        private final int throwLocal;

        UndoScopeVisitor(final MethodVisitor mv, final int classVersion, final int throwLocal) {
            super(mv, classVersion);
            this.throwLocal = throwLocal;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            emitUndoScopeCallback(this, true);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) {
                emitUndoScopeCallback(this, false);
            } else if (opcode == Opcodes.ATHROW) {
                super.visitVarInsn(Opcodes.ASTORE, throwLocal);
                emitUndoScopeCallback(this, false);
                super.visitVarInsn(Opcodes.ALOAD, throwLocal);
            }
            super.visitInsn(opcode);
        }

        private static void emitUndoScopeCallback(final GuardedMethodVisitor visitor, final boolean entering) {
            final MethodVisitor out = visitor.delegate();
            final Label start = new Label();
            final Label end = new Label();
            final Label handler = new Label();
            final Label discard = new Label();
            final Label done = new Label();
            visitor.emitGuardedTryCatch(start, end, handler);
            out.visitLabel(start);
            SlotBridgeEmitter.emitGetSlot(out, visitor.classVersion(), MirrorSyncBridge.UNDO_REDO_SCOPE_PROPERTY);
            out.visitInsn(Opcodes.DUP);
            out.visitTypeInsn(Opcodes.INSTANCEOF, BI_CONSUMER_OWNER);
            out.visitJumpInsn(Opcodes.IFEQ, discard);
            out.visitTypeInsn(Opcodes.CHECKCAST, BI_CONSUMER_OWNER);
            out.visitVarInsn(Opcodes.ALOAD, 0);
            if (entering) {
                out.visitFieldInsn(Opcodes.GETSTATIC, BOOLEAN_OWNER, "TRUE", "Ljava/lang/Boolean;");
            } else {
                out.visitFieldInsn(Opcodes.GETSTATIC, BOOLEAN_OWNER, "FALSE", "Ljava/lang/Boolean;");
            }
            out.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    BI_CONSUMER_OWNER,
                    "accept",
                    "(Ljava/lang/Object;Ljava/lang/Object;)V",
                    true);
            out.visitJumpInsn(Opcodes.GOTO, end);
            out.visitLabel(discard);
            out.visitInsn(Opcodes.POP);
            out.visitLabel(end);
            out.visitJumpInsn(Opcodes.GOTO, done);
            out.visitLabel(handler);
            out.visitInsn(Opcodes.POP);
            out.visitLabel(done);
        }
    }

    private static void emitConsumerOnThis(final GuardedMethodVisitor visitor, final String propertyKey) {
        final MethodVisitor out = visitor.delegate();
        final Label start = new Label();
        final Label end = new Label();
        final Label handler = new Label();
        final Label discard = new Label();
        final Label done = new Label();
        visitor.emitGuardedTryCatch(start, end, handler);
        out.visitLabel(start);
        SlotBridgeEmitter.emitGetSlot(out, visitor.classVersion(), propertyKey);
        out.visitInsn(Opcodes.DUP);
        out.visitTypeInsn(Opcodes.INSTANCEOF, CONSUMER_OWNER);
        out.visitJumpInsn(Opcodes.IFEQ, discard);
        out.visitTypeInsn(Opcodes.CHECKCAST, CONSUMER_OWNER);
        out.visitVarInsn(Opcodes.ALOAD, 0);
        out.visitMethodInsn(Opcodes.INVOKEINTERFACE, CONSUMER_OWNER, "accept", "(Ljava/lang/Object;)V", true);
        out.visitJumpInsn(Opcodes.GOTO, end);
        out.visitLabel(discard);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(end);
        out.visitJumpInsn(Opcodes.GOTO, done);
        out.visitLabel(handler);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(done);
    }

    private static void emitBiConsumer(
            final GuardedMethodVisitor visitor, final String propertyKey, final int secondLocal) {
        final MethodVisitor out = visitor.delegate();
        final Label start = new Label();
        final Label end = new Label();
        final Label handler = new Label();
        final Label discard = new Label();
        final Label done = new Label();
        visitor.emitGuardedTryCatch(start, end, handler);
        out.visitLabel(start);
        SlotBridgeEmitter.emitGetSlot(out, visitor.classVersion(), propertyKey);
        out.visitInsn(Opcodes.DUP);
        out.visitTypeInsn(Opcodes.INSTANCEOF, BI_CONSUMER_OWNER);
        out.visitJumpInsn(Opcodes.IFEQ, discard);
        out.visitTypeInsn(Opcodes.CHECKCAST, BI_CONSUMER_OWNER);
        out.visitVarInsn(Opcodes.ALOAD, 0);
        out.visitVarInsn(Opcodes.ALOAD, secondLocal);
        out.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, BI_CONSUMER_OWNER, "accept", "(Ljava/lang/Object;Ljava/lang/Object;)V", true);
        out.visitJumpInsn(Opcodes.GOTO, end);
        out.visitLabel(discard);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(end);
        out.visitJumpInsn(Opcodes.GOTO, done);
        out.visitLabel(handler);
        out.visitInsn(Opcodes.POP);
        out.visitLabel(done);
    }

    private record Handler(Label start, Label end, Label target, String type) {}
}
