package dev.turboism.adapter.cubism.optimization.export;

import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.F_NEW;
import static org.objectweb.asm.Opcodes.IFNULL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.POP;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

/**
 * Package-private ASM scan-and-rewrite pipeline, null-short-circuit prologue emitter, and
 * instruction-probe helpers shared by export optimization patchers.
 */
final class ExportPatchSupport {

    private static final int SCAN_FLAGS = ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG;
    private static final Object[] EMPTY_STACK = new Object[0];

    private ExportPatchSupport() {}

    @FunctionalInterface
    interface MethodDispatcher {
        MethodVisitor visitMethod(int access, String name, String desc, MethodVisitor delegate);
    }

    @FunctionalInterface
    interface MethodInsnScanner {
        void visitMethodInsn(int opcode, String owner, String name, String desc, boolean isInterface);
    }

    abstract static class BaseScan extends ClassVisitor {
        private boolean alreadyPatched;

        BaseScan() {
            super(ASM9);
        }

        final void markAlreadyPatched() {
            alreadyPatched = true;
        }

        final boolean shouldPatch() {
            return !alreadyPatched && matches();
        }

        abstract boolean matches();

        final MethodVisitor markPatchedOnStaticOwner(final String expectedOwner) {
            return scanMethodCalls((opcode, owner, name, desc, itf) -> {
                if (isStaticCallToOwner(opcode, owner, expectedOwner)) {
                    markAlreadyPatched();
                }
            });
        }

        final MethodVisitor markPatchedOnStaticCall(final String expectedOwner, final String expectedName) {
            return scanMethodCalls((opcode, owner, name, desc, itf) -> {
                if (isStaticCall(opcode, owner, name, expectedOwner, expectedName)) {
                    markAlreadyPatched();
                }
            });
        }
    }

    static MethodVisitor scanMethodCalls(final MethodInsnScanner scanner) {
        return new MethodVisitor(ASM9) {
            @Override
            public void visitMethodInsn(
                    final int opcode,
                    final String owner,
                    final String name,
                    final String desc,
                    final boolean isInterface) {
                scanner.visitMethodInsn(opcode, owner, name, desc, isInterface);
            }
        };
    }

    static <S extends BaseScan> byte[] patchIfMatched(
            final byte[] classBytes,
            final String expectedInternalName,
            final Supplier<S> scanFactory,
            final MethodDispatcher dispatcher) {
        return patchIfMatched(
                classBytes, expectedInternalName, scanFactory, ClassReader.EXPAND_FRAMES, dispatcher, null);
    }

    static <S extends BaseScan> byte[] patchIfMatched(
            final byte[] classBytes,
            final String expectedInternalName,
            final Supplier<S> scanFactory,
            final int rewriteFlags,
            final MethodDispatcher dispatcher) {
        return patchIfMatched(classBytes, expectedInternalName, scanFactory, rewriteFlags, dispatcher, null);
    }

    static <S extends BaseScan> byte[] patchIfMatched(
            final byte[] classBytes,
            final String expectedInternalName,
            final Supplier<S> scanFactory,
            final MethodDispatcher dispatcher,
            final Consumer<ClassVisitor> onVisitEnd) {
        return patchIfMatched(
                classBytes, expectedInternalName, scanFactory, ClassReader.EXPAND_FRAMES, dispatcher, onVisitEnd);
    }

    static <S extends BaseScan> byte[] patchIfMatched(
            final byte[] classBytes,
            final String expectedInternalName,
            final Supplier<S> scanFactory,
            final int rewriteFlags,
            final MethodDispatcher dispatcher,
            final Consumer<ClassVisitor> onVisitEnd) {
        return patchIfMatched(
                classBytes,
                expectedInternalName,
                scanFactory,
                BaseScan::shouldPatch,
                rewriteFlags,
                (writer, ignoredScan) -> new ClassVisitor(ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String sig,
                            final String[] ex) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                        return dispatcher.visitMethod(access, name, desc, mv);
                    }

                    @Override
                    public void visitEnd() {
                        if (onVisitEnd != null) {
                            onVisitEnd.accept(writer);
                        }
                        super.visitEnd();
                    }
                });
    }

    static <S extends ClassVisitor> byte[] patchIfMatched(
            final byte[] classBytes,
            final String expectedInternalName,
            final Supplier<S> scanFactory,
            final Predicate<S> shouldPatch,
            final BiFunction<ClassVisitor, S, ClassVisitor> rewriterFactory) {
        return patchIfMatched(
                classBytes, expectedInternalName, scanFactory, shouldPatch, ClassReader.EXPAND_FRAMES, rewriterFactory);
    }

    static <S extends ClassVisitor> byte[] patchIfMatched(
            final byte[] classBytes,
            final String expectedInternalName,
            final Supplier<S> scanFactory,
            final Predicate<S> shouldPatch,
            final int rewriteFlags,
            final BiFunction<ClassVisitor, S, ClassVisitor> rewriterFactory) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (expectedInternalName != null && !expectedInternalName.equals(reader.getClassName())) {
            return null;
        }
        final S scan = scanFactory.get();
        reader.accept(scan, SCAN_FLAGS);
        if (!shouldPatch.test(scan)) {
            return null;
        }
        final ClassWriter writer = AdapterBytecode.newMaxsWriter(reader);
        reader.accept(rewriterFactory.apply(writer, scan), rewriteFlags);
        return writer.toByteArray();
    }

    static void emitReturnIfNonNull(final MethodVisitor mv, final Object[] entryLocals, final Object stackValueType) {
        final Label popFallback = new Label();
        mv.visitInsn(DUP);
        mv.visitJumpInsn(IFNULL, popFallback);
        mv.visitInsn(ARETURN);
        mv.visitLabel(popFallback);
        mv.visitFrame(F_NEW, entryLocals.length, entryLocals, 1, new Object[] {stackValueType});
        mv.visitInsn(POP);
    }

    static void emitReturnIfNonNull(
            final MethodVisitor mv, final Object[] entryLocals, final Object stackValueType, final Label fallback) {
        emitReturnIfNonNull(mv, entryLocals, stackValueType);
        mv.visitLabel(fallback);
        mv.visitFrame(F_NEW, entryLocals.length, entryLocals, 0, EMPTY_STACK);
    }

    static boolean isStaticCallToOwner(final int opcode, final String owner, final String expectedOwner) {
        return opcode == INVOKESTATIC && expectedOwner.equals(owner);
    }

    static boolean isStaticCall(
            final int opcode,
            final String owner,
            final String name,
            final String expectedOwner,
            final String expectedName) {
        return opcode == INVOKESTATIC && expectedOwner.equals(owner) && expectedName.equals(name);
    }

    static boolean isStaticCall(
            final int opcode,
            final String owner,
            final String name,
            final String desc,
            final String expectedOwner,
            final String expectedName,
            final String expectedDesc) {
        return isStaticCall(opcode, owner, name, expectedOwner, expectedName) && expectedDesc.equals(desc);
    }
}
