package dev.turboism.adapter.cubism.optimization.save;

import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.ICONST_0;
import static org.objectweb.asm.Opcodes.ICONST_1;
import static org.objectweb.asm.Opcodes.IFEQ;
import static org.objectweb.asm.Opcodes.IFLE;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.IRETURN;
import static org.objectweb.asm.Opcodes.POP;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.adapter.cubism.weaving.HostClassWriters;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

/**
 * Patches {@code jp/noids/graphics/UtImage.saveImage_exe} to route supported lossless PNG writes
 * through {@link ImageSaveFastPngSupport}, coexisting with read-path patches on {@code UtImage}.
 */
public final class UtImagePngPatcher {

    private static final String CONTRACT_ID = "save-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    /** Target. */
    public static final String TARGET = OptimizationPersistenceHostNames.UT_IMAGE_PNG_TARGET;

    private static final String BRIDGE_OWNER = "dev/turboism/adapter/cubism/optimization/save/ImageSaveFastPngSupport";
    private static final String TRY_SAVE_PNG_STATUS_NAME = "trySavePngStatus";
    private static final String TRY_SAVE_PNG_STATUS_DESC =
            "(Ljava/awt/image/BufferedImage;Ljava/lang/Object;Ljava/lang/String;)I";

    private static final String SAVE_IMAGE_EXE_NAME = "saveImage_exe";
    private static final String SAVE_IMAGE_EXE_DESC = OptimizationPersistenceHostNames.SAVE_IMAGE_EXE_DESC;

    private UtImagePngPatcher() {}

    /**
     * Prepends fast PNG dispatch to {@code UtImage.saveImage_exe} when not yet patched.
     *
     * @param internalName JVM internal class name
     * @param loader target host class loader, nullable
     * @param classfileBuffer input class bytes
     * @return patched class bytes, or {@code null} when not applicable or already patched
     */
    public static byte[] tryPatch(final String internalName, final ClassLoader loader, final byte[] classfileBuffer) {
        if (!TARGET.equals(internalName) || classfileBuffer == null) {
            return null;
        }
        final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
        if (HostClassWriters.callsOwner(reader, BRIDGE_OWNER)
                || !HostClassWriters.hasDeclaredMethod(reader, SAVE_IMAGE_EXE_NAME, SAVE_IMAGE_EXE_DESC)) {
            return null;
        }
        final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
        final boolean[] modified = new boolean[1];
        reader.accept(
                new ClassVisitor(ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                        if (!SAVE_IMAGE_EXE_NAME.equals(name) || !SAVE_IMAGE_EXE_DESC.equals(desc)) {
                            return mv;
                        }
                        return new MethodVisitor(ASM9, mv) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                final Label notWritten = new Label();
                                final Label fallback = new Label();
                                super.visitVarInsn(ALOAD, 0);
                                super.visitVarInsn(ALOAD, 1);
                                super.visitVarInsn(ALOAD, 2);
                                super.visitMethodInsn(
                                        INVOKESTATIC,
                                        BRIDGE_OWNER,
                                        TRY_SAVE_PNG_STATUS_NAME,
                                        TRY_SAVE_PNG_STATUS_DESC,
                                        false);
                                super.visitInsn(DUP);
                                super.visitJumpInsn(IFLE, notWritten);
                                super.visitInsn(POP);
                                super.visitInsn(ICONST_1);
                                super.visitInsn(IRETURN);
                                super.visitLabel(notWritten);
                                super.visitJumpInsn(IFEQ, fallback);
                                super.visitInsn(ICONST_0);
                                super.visitInsn(IRETURN);
                                super.visitLabel(fallback);
                                modified[0] = true;
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return modified[0] ? writer.toByteArray() : null;
    }
}
