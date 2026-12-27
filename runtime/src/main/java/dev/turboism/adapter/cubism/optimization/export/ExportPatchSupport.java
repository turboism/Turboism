package dev.turboism.adapter.cubism.optimization.export;

import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.F_NEW;
import static org.objectweb.asm.Opcodes.IFNULL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.POP;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import java.util.function.BiFunction;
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
