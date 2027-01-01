package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Patches {@code com.live2d.graphics.image.polygonMaker2.w} to route Auto-Mesh Zhang-Suen
 * skeleton thinning through {@link AutoMeshThinningAccelerator}.
 *
 * <p>Preserves full fallback into the host method when the accelerator returns {@code null}.</p>
 */
final class AutoMeshThinningPatcher {

    private static final String CONTRACT_ID = "meshedit-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String THINNING_TARGET_INTERNAL = OptimizationMeshHostNames.THINNING_TARGET_INTERNAL;

    private static final String ACCELERATOR_INTERNAL =
            "dev/turboism/adapter/cubism/optimization/meshedit/AutoMeshThinningAccelerator";
    private static final String TARGET_METHOD_NAME = OptimizationMeshHostNames.TARGET_METHOD_NAME;
    private static final String TARGET_METHOD_DESC = "(Ljava/awt/image/BufferedImage;)Ljava/awt/image/BufferedImage;";
    private static final String BRIDGE_METHOD_NAME = "tryThin";
    private static final int SOURCE_ARG_SLOT = 1;

    private AutoMeshThinningPatcher() {}

    /**
     * Reports whether this patcher handles {@code className}.
     *
     * @param className JVM internal class name
     * @return {@code true} when {@code className} matches the Auto-Mesh thinning helper
     */
    static boolean supports(final String className) {
        return THINNING_TARGET_INTERNAL.equals(className);
    }

    /**
     * Rewrites {@code polygonMaker2.w.a(BufferedImage)} with a fast-path prologue and exact
     * fallback.
     *
     * @param className JVM internal class name
     * @param classBytes original host classfile bytes
     * @param loader nullable host class loader for frame computation
     * @return patched class bytes
     */
    static byte[] patch(final String className, final byte[] classBytes, final ClassLoader loader) {
        MeshEditAsmSupport.requireShape(supports(className), "Unsupported thinning target: " + className);
        final ClassReader reader = MeshEditAsmSupport.newClassReader(classBytes);
        final ClassWriter writer = MeshEditAsmSupport.newClassWriter(reader, loader);
        final boolean[] matched = new boolean[1];
        reader.accept(
                new ClassVisitor(MeshEditAsmSupport.ASM_API, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                        if (!TARGET_METHOD_NAME.equals(name) || !TARGET_METHOD_DESC.equals(desc)) {
                            return mv;
                        }
                        matched[0] = true;
                        return new MethodVisitor(MeshEditAsmSupport.ASM_API, mv) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                final Label fallback = new Label();
                                super.visitVarInsn(Opcodes.ALOAD, SOURCE_ARG_SLOT);
                                super.visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        ACCELERATOR_INTERNAL,
                                        BRIDGE_METHOD_NAME,
                                        TARGET_METHOD_DESC,
                                        false);
                                super.visitInsn(Opcodes.DUP);
                                super.visitJumpInsn(Opcodes.IFNULL, fallback);
                                super.visitInsn(Opcodes.ARETURN);
                                super.visitLabel(fallback);
                                super.visitInsn(Opcodes.POP);
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);
        MeshEditAsmSupport.requireShape(matched[0], "Missing polygonMaker2.w.a(BufferedImage) target method");
        return writer.toByteArray();
    }
}
