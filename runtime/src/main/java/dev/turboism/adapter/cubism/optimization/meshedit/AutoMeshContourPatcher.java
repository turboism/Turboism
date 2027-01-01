package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Patches {@code com.live2d.graphics.image.polygonMaker2.o} to accelerate Auto-Mesh contour mask
 * creation ({@code c(q, int)}) and first-white-pixel scanning ({@code a(BufferedImage)}) via
 * {@link AutoMeshContourAccelerator}.
 *
 * <p>Preserves full fallback into the host method if the accelerator declines.</p>
 */
final class AutoMeshContourPatcher {

    private static final String CONTRACT_ID = "meshedit-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String CONTOUR_TARGET_INTERNAL = OptimizationMeshHostNames.CONTOUR_TARGET_INTERNAL;

    private static final String ACCELERATOR_INTERNAL =
            "dev/turboism/adapter/cubism/optimization/meshedit/AutoMeshContourAccelerator";
    private static final String BUILD_MASK_NAME = OptimizationMeshHostNames.BUILD_MASK_NAME;
    private static final String BUILD_MASK_DESC = OptimizationMeshHostNames.BUILD_MASK_DESC;
    private static final String BRIDGE_BUILD_MASK_NAME = "tryBuildRegionMask";
    private static final String BRIDGE_BUILD_MASK_DESC = "(Ljava/lang/Object;I)Ljava/awt/image/BufferedImage;";

    private static final String FIND_WHITE_NAME = OptimizationMeshHostNames.FIND_WHITE_NAME;
    private static final String FIND_WHITE_DESC = OptimizationMeshHostNames.FIND_WHITE_DESC;
    private static final String BRIDGE_FIND_WHITE_NAME = "findFirstWhitePixel";
    private static final String BRIDGE_FIND_WHITE_DESC =
            "(Ljava/awt/image/BufferedImage;Ljava/lang/Class;)Ljava/lang/Object;";
    private static final String INT_POINT_INTERNAL = OptimizationMeshHostNames.INT_POINT_INTERNAL;

    private static final int ARG_SLOT_1 = 1;
    private static final int ARG_SLOT_2 = 2;

    private AutoMeshContourPatcher() {}

    /**
     * Reports whether this patcher handles {@code className}.
     *
     * @param className JVM internal class name
     * @return {@code true} when {@code className} is {@code polygonMaker2.o}
     */
    static boolean supports(final String className) {
        return CONTOUR_TARGET_INTERNAL.equals(className);
    }

    /**
     * Rewrites {@code polygonMaker2.o.c(q, int)} and {@code polygonMaker2.o.a(BufferedImage)} with
     * direct-raster fast paths.
     *
     * @param className JVM internal class name
     * @param classBytes original host classfile bytes
     * @param loader nullable host class loader
     * @return patched class bytes
     */
    static byte[] patch(final String className, final byte[] classBytes, final ClassLoader loader) {
        MeshEditAsmSupport.requireShape(supports(className), "Unsupported contour target: " + className);
        final ClassReader reader = MeshEditAsmSupport.newClassReader(classBytes);
        final ClassWriter writer = MeshEditAsmSupport.newClassWriter(reader, loader);
        final boolean[] matched = new boolean[2];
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
                        if (BUILD_MASK_NAME.equals(name) && BUILD_MASK_DESC.equals(desc)) {
                            matched[0] = true;
                            return new MethodVisitor(MeshEditAsmSupport.ASM_API, mv) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label fallback = new Label();
                                    super.visitVarInsn(Opcodes.ALOAD, ARG_SLOT_1);
                                    super.visitVarInsn(Opcodes.ILOAD, ARG_SLOT_2);
                                    super.visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            ACCELERATOR_INTERNAL,
                                            BRIDGE_BUILD_MASK_NAME,
                                            BRIDGE_BUILD_MASK_DESC,
                                            false);
                                    super.visitInsn(Opcodes.DUP);
                                    super.visitJumpInsn(Opcodes.IFNULL, fallback);
                                    super.visitInsn(Opcodes.ARETURN);
                                    super.visitLabel(fallback);
                                    super.visitInsn(Opcodes.POP);
                                }
                            };
                        }
                        if (FIND_WHITE_NAME.equals(name) && FIND_WHITE_DESC.equals(desc)) {
                            matched[1] = true;
                            final MethodVisitor target = mv;
                            return new MethodVisitor(MeshEditAsmSupport.ASM_API) {
                                @Override
                                public void visitCode() {
                                    target.visitCode();
                                    target.visitVarInsn(Opcodes.ALOAD, ARG_SLOT_1);
                                    target.visitLdcInsn(Type.getObjectType(CONTOUR_TARGET_INTERNAL));
                                    target.visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            ACCELERATOR_INTERNAL,
                                            BRIDGE_FIND_WHITE_NAME,
                                            BRIDGE_FIND_WHITE_DESC,
                                            false);
                                    target.visitTypeInsn(Opcodes.CHECKCAST, INT_POINT_INTERNAL);
                                    target.visitInsn(Opcodes.ARETURN);
                                    target.visitMaxs(2, 2);
                                    target.visitEnd();
                                }
                            };
                        }
                        return mv;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        MeshEditAsmSupport.requireShape(matched[0] && matched[1], "Missing expected polygonMaker2.o target methods");
        return writer.toByteArray();
    }
}
