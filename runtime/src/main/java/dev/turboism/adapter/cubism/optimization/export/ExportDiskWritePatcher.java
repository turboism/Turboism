package dev.turboism.adapter.cubism.optimization.export;

import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.adapter.cubism.optimization.SingleTargetPatchTracker;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.util.IdentityHashMap;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

/**
 * Rewrites the runtime export artifact loop of the host exporter so its writes run on a bounded
 * lane instead of one after another on the export thread.
 *
 * <p>The host exporter collects every artifact of one export as {@code (name, bytes)} pairs, then
 * walks the pairs: create the parent directory, hand the payload to the host byte sink, and report
 * the written path. Only the byte sink call blocks on the file system, so this patcher replaces
 * exactly that call with a batch collector and adds one flush after the loop.</p>
 *
 * <p>Both rewrites preserve the original operand stack and add no branch of their own. The flush is
 * emitted at the loop exit label the host itself already declares, so every stack map frame of the
 * host method stays valid and the class verifies unchanged under {@code -Xverify:all}. Directory
 * creation, path reporting, and the completion callback keep their host order, which is why the
 * reported path list is unchanged by the patch.</p>
 *
 * <p>Version independence comes from the shape, not from a class list: any single-letter class in
 * the exporter package whose export callback method calls a {@code List}-returning producer and then
 * a {@code (File, byte[])} byte sink matches.</p>
 */
public final class ExportDiskWritePatcher {

    private static final String CONTRACT_ID = "export-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final String EXPORTER_PKG_PREFIX = "com/live2d/cubism/doc/model/exporter/";
    private static final String EXPORT_METHOD_NAME = OptimizationPersistenceHostNames.EXPORT_METHOD_NAME;
    private static final String EXPORT_METHOD_DESC = OptimizationPersistenceHostNames.EXPORT_METHOD_DESC;
    private static final String BYTE_SINK_NAME = OptimizationPersistenceHostNames.BYTE_SINK_NAME;
    private static final String BYTE_SINK_DESC = "(Ljava/io/File;[B)V";
    private static final String LIST_DESCRIPTOR = "Ljava/util/List;";
    private static final String HELPER_INTERNAL = Type.getInternalName(ExportDiskWriterSupport.class);
    private static final String ENQUEUE_NAME = "enqueue";
    private static final String ENQUEUE_DESC = "(Ljava/lang/Object;Ljava/io/File;[B)V";
    private static final String FLUSH_NAME = "flush";
    private static final String FLUSH_DESC = "()V";
    private static final String DISCARD_NAME = "discard";
    private static final String DISCARD_DESC = "()V";
    private static final String THROWABLE_INTERNAL = "java/lang/Throwable";

    /** One loop owns one artifact sink; a second sink call would escape the batch. */
    private static final int SINGLE_BYTE_SINK = 1;

    private static final SingleTargetPatchTracker COMPLETION = new SingleTargetPatchTracker();

    private ExportDiskWritePatcher() {}

    static boolean isCompletedFor(final ClassLoader loader) {
        return COMPLETION.isCompleted(loader);
    }

    /**
     * Reports whether {@code internalName} can carry the export artifact loop.
     *
     * @param internalName internal name of the class the transformer is defining
     * @return {@code true} for a single-letter exporter class
     */
    static boolean isSupportedTarget(final String internalName) {
        return internalName != null
                && internalName.startsWith(EXPORTER_PKG_PREFIX)
                && internalName.length() == EXPORTER_PKG_PREFIX.length() + 1;
    }

    /**
     * Patches the export artifact loop of one exporter class.
     *
     * @param internalName internal name of the class the transformer is defining
     * @param classBytes original class bytes
     * @return patched bytes, or {@code null} when this class carries no loop to patch
     */
    public static byte[] patch(final String internalName, final byte[] classBytes) {
        return patch(internalName, null, classBytes);
    }

    static byte[] patch(final String internalName, final ClassLoader loader, final byte[] classBytes) {
        if (!isSupportedTarget(internalName) || classBytes == null || COMPLETION.shouldSkip(loader, internalName)) {
            return null;
        }
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (!internalName.equals(reader.getClassName())) {
            return null;
        }
        final LoopScan scan = new LoopScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (!scan.matches()) {
            return null;
        }
        final ClassWriter writer = AdapterBytecode.newMaxsWriter(reader);
        final WriteLoopVisitor visitor = new WriteLoopVisitor(writer);
        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        if (!visitor.flushed()) {
            return null;
        }
        COMPLETION.markPatched(loader, internalName);
        return writer.toByteArray();
    }

    /**
     * Locates the artifact loop by shape: a {@code List} producer, then a byte sink call, then a
     * forward loop-exit label the sink call can be flushed at.
     */
    private static final class LoopScan extends ClassVisitor {
        private boolean alreadyPatched;
        private boolean hasListProducer;
        private boolean exitIsForward;
        private int byteSinkCalls;

        LoopScan() {
            super(ASM9);
        }

        boolean matches() {
            return hasListProducer && byteSinkCalls == SINGLE_BYTE_SINK && exitIsForward && !alreadyPatched;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (!EXPORT_METHOD_NAME.equals(name) || !EXPORT_METHOD_DESC.equals(desc)) {
                return null;
            }
            final Map<Label, Boolean> exitTargets = new IdentityHashMap<>();
            return new MethodVisitor(ASM9) {
                private Label pendingExit;
                private boolean sinkVisited;

                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (HELPER_INTERNAL.equals(owner)) {
                        alreadyPatched = true;
                    }
                    if (opcode == INVOKESTATIC && mDesc.endsWith(LIST_DESCRIPTOR)) {
                        hasListProducer = true;
                    }
                    if (opcode == INVOKEVIRTUAL && BYTE_SINK_NAME.equals(mName) && BYTE_SINK_DESC.equals(mDesc)) {
                        byteSinkCalls++;
                        sinkVisited = true;
                        if (pendingExit != null) {
                            exitTargets.put(pendingExit, Boolean.TRUE);
                        }
                    }
                }

                @Override
                public void visitJumpInsn(final int opcode, final Label label) {
                    if (opcode == GOTO || opcode == JSR || sinkVisited) {
                        return;
                    }
                    pendingExit = label;
                }

                @Override
                public void visitLabel(final Label label) {
                    if (exitTargets.remove(label) != null) {
                        exitIsForward = true;
                    }
                }
            };
        }
    }

    /**
     * Applies the two rewrites, re-deriving the loop-exit label with the same rule the scan used.
     */
    private static final class WriteLoopVisitor extends ClassVisitor {
        private boolean flushed;

        WriteLoopVisitor(final ClassVisitor delegate) {
            super(ASM9, delegate);
        }

        boolean flushed() {
            return flushed;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            final MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
            if (!EXPORT_METHOD_NAME.equals(name) || !EXPORT_METHOD_DESC.equals(desc)) {
                return mv;
            }
            return new MethodVisitor(ASM9, mv) {
                private final Map<Label, Boolean> exitTargets = new IdentityHashMap<>();
                private final Label tryStart = new Label();
                private final Label tryEnd = new Label();
                private final Label catchHandler = new Label();
                private Label pendingExit;
                private boolean sinkVisited;
                private boolean pendingFlush;
                private boolean codeVisited;

                private void emitPendingFlush() {
                    if (!pendingFlush) {
                        return;
                    }
                    pendingFlush = false;
                    flushed = true;
                    super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, FLUSH_NAME, FLUSH_DESC, false);
                }

                @Override
                public void visitCode() {
                    super.visitCode();
                    codeVisited = true;
                    super.visitLabel(tryStart);
                }

                @Override
                public void visitFrame(
                        final int type,
                        final int numLocal,
                        final Object[] local,
                        final int numStack,
                        final Object[] stack) {
                    super.visitFrame(type, numLocal, local, numStack, stack);
                    emitPendingFlush();
                }

                @Override
                public void visitInsn(final int opcode) {
                    emitPendingFlush();
                    if (opcode == RETURN) {
                        super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, DISCARD_NAME, DISCARD_DESC, false);
                    }
                    super.visitInsn(opcode);
                }

                @Override
                public void visitFieldInsn(
                        final int opcode, final String owner, final String fName, final String fDesc) {
                    emitPendingFlush();
                    super.visitFieldInsn(opcode, owner, fName, fDesc);
                }

                @Override
                public void visitVarInsn(final int opcode, final int varIndex) {
                    emitPendingFlush();
                    super.visitVarInsn(opcode, varIndex);
                }

                @Override
                public void visitTypeInsn(final int opcode, final String type) {
                    emitPendingFlush();
                    super.visitTypeInsn(opcode, type);
                }

                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    emitPendingFlush();
                    if (opcode == INVOKESTATIC && HELPER_INTERNAL.equals(owner)) {
                        super.visitMethodInsn(opcode, owner, mName, mDesc, itf);
                        return;
                    }
                    if (opcode == INVOKEVIRTUAL && BYTE_SINK_NAME.equals(mName) && BYTE_SINK_DESC.equals(mDesc)) {
                        sinkVisited = true;
                        if (pendingExit != null) {
                            exitTargets.put(pendingExit, Boolean.TRUE);
                        }
                        super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, ENQUEUE_NAME, ENQUEUE_DESC, false);
                        return;
                    }
                    super.visitMethodInsn(opcode, owner, mName, mDesc, itf);
                }

                @Override
                public void visitJumpInsn(final int opcode, final Label label) {
                    emitPendingFlush();
                    super.visitJumpInsn(opcode, label);
                    if (opcode == GOTO || opcode == JSR || sinkVisited) {
                        return;
                    }
                    pendingExit = label;
                }

                @Override
                public void visitLabel(final Label label) {
                    super.visitLabel(label);
                    if (exitTargets.remove(label) != null) {
                        pendingFlush = true;
                    }
                }

                @Override
                public void visitMaxs(final int maxStack, final int maxLocals) {
                    if (codeVisited) {
                        super.visitLabel(tryEnd);
                        super.visitLabel(catchHandler);
                        super.visitFrame(F_NEW, 0, new Object[0], 1, new Object[] {THROWABLE_INTERNAL});
                        super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, DISCARD_NAME, DISCARD_DESC, false);
                        super.visitInsn(ATHROW);
                        super.visitTryCatchBlock(tryStart, tryEnd, catchHandler, null);
                    }
                    super.visitMaxs(maxStack, maxLocals);
                }
            };
        }
    }
}
