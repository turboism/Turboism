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
 * Patches {@code com.live2d.cubism.doc.model.drawable.artMesh.subdivision.SubdivisionUtils} to
 * route subdivision mesh construction and triangular index math through
 * {@link SubdivisionUtilsAccelerator}.
 */
final class SubdivisionUtilsPatcher {

    private static final String CONTRACT_ID = "meshedit-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String SUBDIVISION_UTILS_INTERNAL =
            "com/live2d/cubism/doc/model/drawable/artMesh/subdivision/SubdivisionUtils";

    private static final String ACCELERATOR_INTERNAL =
            "dev/turboism/adapter/cubism/optimization/meshedit/SubdivisionUtilsAccelerator";
    private static final String BUILD_METHOD_NAME = OptimizationMeshHostNames.BUILD_METHOD_NAME;
    private static final String BUILD_METHOD_DESC = "(Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource;"
            + "Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMesh;"
            + "Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm;"
            + OptimizationMeshHostNames.BUILD_METHOD_DESC;
    private static final String INDEX_METHOD_NAME = OptimizationMeshHostNames.INDEX_METHOD_NAME;
    private static final String INDEX_METHOD_DESC = "(III)I";
    private static final String BRIDGE_BUILD_NAME = "tryBuildSubdividedMesh";
    private static final String BRIDGE_BUILD_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;I)Z";
    private static final String BRIDGE_INDEX_NAME = "triangleVertexIndex";
    private static final int ARG_SLOT_1 = 1;
    private static final int ARG_SLOT_2 = 2;
    private static final int ARG_SLOT_3 = 3;
    private static final int ARG_SLOT_4 = 4;
    private static final int ARG_SLOT_5 = 5;

    private SubdivisionUtilsPatcher() {}

    /**
     * Reports whether this patcher handles {@code className}.
     *
     * @param className JVM internal class name
     * @return {@code true} when {@code className} is {@code SubdivisionUtils}
     */
    static boolean supports(final String className) {
        return SUBDIVISION_UTILS_INTERNAL.equals(className);
    }

    /**
     * Rewrites {@code SubdivisionUtils} with fast-path prologues and fail-closed shape checks.
     *
     * @param className JVM internal class name
     * @param classBytes original host classfile bytes
     * @param loader nullable host class loader
     * @return patched class bytes
     */
    static byte[] patch(final String className, final byte[] classBytes, final ClassLoader loader) {
        MeshEditAsmSupport.requireShape(supports(className), "Unsupported SubdivisionUtils target: " + className);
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
                        if (BUILD_METHOD_NAME.equals(name) && BUILD_METHOD_DESC.equals(desc)) {
                            matched[0] = true;
                            return new MethodVisitor(MeshEditAsmSupport.ASM_API, mv) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label fallback = new Label();
                                    super.visitVarInsn(Opcodes.ALOAD, ARG_SLOT_1);
                                    super.visitVarInsn(Opcodes.ALOAD, ARG_SLOT_2);
                                    super.visitVarInsn(Opcodes.ALOAD, ARG_SLOT_3);
                                    super.visitVarInsn(Opcodes.ALOAD, ARG_SLOT_4);
                                    super.visitVarInsn(Opcodes.ILOAD, ARG_SLOT_5);
                                    super.visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            ACCELERATOR_INTERNAL,
                                            BRIDGE_BUILD_NAME,
                                            BRIDGE_BUILD_DESC,
                                            false);
                                    super.visitJumpInsn(Opcodes.IFEQ, fallback);
                                    super.visitInsn(Opcodes.RETURN);
                                    super.visitLabel(fallback);
                                }
                            };
                        }
                        if (INDEX_METHOD_NAME.equals(name) && INDEX_METHOD_DESC.equals(desc)) {
                            matched[1] = true;
                            final MethodVisitor target = mv;
                            return new MethodVisitor(MeshEditAsmSupport.ASM_API) {
                                @Override
                                public void visitCode() {
                                    target.visitCode();
                                    target.visitVarInsn(Opcodes.ILOAD, ARG_SLOT_1);
                                    target.visitVarInsn(Opcodes.ILOAD, ARG_SLOT_2);
                                    target.visitVarInsn(Opcodes.ILOAD, ARG_SLOT_3);
                                    target.visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            ACCELERATOR_INTERNAL,
                                            BRIDGE_INDEX_NAME,
                                            INDEX_METHOD_DESC,
                                            false);
                                    target.visitInsn(Opcodes.IRETURN);
                                    target.visitMaxs(3, 4);
                                    target.visitEnd();
                                }
                            };
                        }
                        return mv;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        MeshEditAsmSupport.requireShape(matched[0] && matched[1], "Missing expected SubdivisionUtils target methods");
        return writer.toByteArray();
    }
}
