package dev.turboism.adapter.cubism.optimization.psd;

import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.CHECKCAST;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.IFNULL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.POP;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

/**
 * Package-private ASM class-rewriting and instruction-emission helpers shared by PSD optimization
 * patchers.
 */
final class PsdAsmPatchSupport {

    static final String WRITABLE_IMAGE = "com/live2d/graphics/CWritableImage";

    private PsdAsmPatchSupport() {}

    static byte[] patchClass(
            final ClassLoader loader,
            final byte[] classfileBuffer,
            final String targetMethodName,
            final String targetMethodDesc,
            final BiFunction<MethodVisitor, Runnable, MethodVisitor> methodPatcher,
            final String... idempotentOwners) {
        final ClassReader reader = HostClassWriters.newClassReader(classfileBuffer);
        for (final String owner : idempotentOwners) {
            if (hasCallToOwner(reader, owner)) {
                return null;
            }
        }
        final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
        final boolean[] patched = new boolean[1];
        final Runnable markPatched = () -> patched[0] = true;
        final ClassVisitor visitor =
                new ClassVisitor(ASM9, HostClassWriters.preservingClassVersion(classfileBuffer, writer)) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                        if (targetMethodName != null
                                && (!targetMethodName.equals(name) || !targetMethodDesc.equals(desc))) {
                            return mv;
                        }
                        return methodPatcher.apply(mv, markPatched);
                    }
                };
        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        return patched[0] ? writer.toByteArray() : null;
    }

    static MethodVisitor replaceWritableImageVirtualCall(
            final MethodVisitor delegate,
            final Runnable markPatched,
            final String targetMethodName,
            final String targetMethodDesc,
            final String replacementOwner,
            final String replacementMethodName,
            final String replacementMethodDesc) {
        return new MethodVisitor(ASM9, delegate) {
            @Override
            public void visitMethodInsn(
                    final int opcode,
                    final String owner,
                    final String mName,
                    final String mDesc,
                    final boolean isInterface) {
                if (opcode == INVOKEVIRTUAL
                        && WRITABLE_IMAGE.equals(owner)
                        && targetMethodName.equals(mName)
                        && targetMethodDesc.equals(mDesc)) {
                    markPatched.run();
                    super.visitMethodInsn(
                            INVOKESTATIC, replacementOwner, replacementMethodName, replacementMethodDesc, false);
                    super.visitTypeInsn(CHECKCAST, WRITABLE_IMAGE);
                    return;
                }
                super.visitMethodInsn(opcode, owner, mName, mDesc, isInterface);
            }
        };
    }

    static MethodVisitor prependWritableImageFastPath(
            final MethodVisitor delegate,
            final Runnable markPatched,
            final Consumer<MethodVisitor> loadArgs,
            final String fastPathOwner,
            final String fastPathMethodName,
            final String fastPathMethodDesc) {
        markPatched.run();
        return new MethodVisitor(ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                if (mv != null) {
                    loadArgs.accept(mv);
                    final Label fallback = new Label();
                    mv.visitMethodInsn(INVOKESTATIC, fastPathOwner, fastPathMethodName, fastPathMethodDesc, false);
                    mv.visitInsn(DUP);
                    mv.visitJumpInsn(IFNULL, fallback);
                    mv.visitTypeInsn(CHECKCAST, WRITABLE_IMAGE);
                    mv.visitInsn(ARETURN);
                    mv.visitLabel(fallback);
                    mv.visitInsn(POP);
                }
            }
        };
    }

    static boolean hasCallToOwner(final ClassReader reader, final String expectedOwner) {
        return HostClassWriters.callsOwner(reader, expectedOwner);
    }
}
