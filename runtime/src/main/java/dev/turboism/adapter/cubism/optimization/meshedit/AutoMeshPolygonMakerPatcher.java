package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.MeshEditBindings;
import dev.turboism.mapping.verification.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Patches {@code com.live2d.graphics.image.polygonMaker2.t} to accelerate close-point merging,
 * cyclic duplicate compaction, 2D Manhattan distance propagation, and label dilation via
 * {@link AutoMeshPolygonMakerAccelerator}.
 *
 * <p>Preserves full fallback into the host method if the accelerator declines.</p>
 */
final class AutoMeshPolygonMakerPatcher {

    private static final String CONTRACT_ID = "meshedit-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String POLYGON_MAKER_TARGET_INTERNAL = MeshEditBindings.CLASS_POLYGON_MAKER;

    private static final String ACCELERATOR_INTERNAL =
            "dev/turboism/adapter/cubism/optimization/meshedit/AutoMeshPolygonMakerAccelerator";

    private static final String MERGE_METHOD_NAME = MeshEditBindings.POLYGON_MERGE.member();
    private static final String MERGE_METHOD_DESC = MeshEditBindings.POLYGON_MERGE.descriptor();
    private static final String BRIDGE_MERGE_NAME = "tryMergeClosePoints";
    private static final String BRIDGE_MERGE_DESC = "(Ljava/util/ArrayList;D)Z";

    private static final String COMPACT_METHOD_NAME = MeshEditBindings.POLYGON_COMPACT.member();
    private static final String COMPACT_METHOD_DESC = MeshEditBindings.POLYGON_COMPACT.descriptor();
    private static final String BRIDGE_COMPACT_NAME = "tryCompactAdjacentDuplicates";
    private static final String BRIDGE_COMPACT_DESC = "(Ljava/util/ArrayList;)Z";

    private static final String DIST_METHOD_NAME = MeshEditBindings.POLYGON_DIST.member();
    private static final String DIST_METHOD_DESC = MeshEditBindings.POLYGON_DIST.descriptor();
    private static final String BRIDGE_DIST_NAME = "tryComputeDistanceMap";
    private static final String BRIDGE_DIST_DESC = "(Ljava/lang/Object;)Z";

    private static final String DILATE_METHOD_NAME = MeshEditBindings.POLYGON_DILATE.member();
    private static final String DILATE_METHOD_DESC = MeshEditBindings.POLYGON_DILATE.descriptor();
    private static final String BRIDGE_DILATE_NAME = "tryExpandLabels";
    private static final String BRIDGE_DILATE_DESC = "(Ljava/lang/Object;III)Z";

    private static final int THIS_SLOT = 0;
    private static final int ARG_SLOT_1 = 1;
    private static final int ARG_SLOT_2 = 2;
    private static final int ARG_SLOT_3 = 3;
    private static final int TARGET_METHOD_COUNT = 4;

    private AutoMeshPolygonMakerPatcher() {}

    /**
     * Reports whether this patcher handles {@code className}.
     *
     * @param className JVM internal class name
     * @return {@code true} when {@code className} is {@code polygonMaker2.t}
     */
    static boolean supports(final String className) {
        return POLYGON_MAKER_TARGET_INTERNAL.equals(className);
    }

    /**
     * Rewrites the four hot methods of {@code polygonMaker2.t} with fail-closed fast paths.
     *
     * @param className JVM internal class name
     * @param classBytes original host classfile bytes
     * @param loader nullable host class loader
     * @return patched class bytes
     */
    static byte[] patch(final String className, final byte[] classBytes, final ClassLoader loader) {
        MeshEditAsmSupport.requireShape(supports(className), "Unsupported polygonMaker2 target: " + className);
        final ClassReader reader = MeshEditAsmSupport.newClassReader(classBytes);
        final ClassWriter writer = MeshEditAsmSupport.newClassWriter(reader, loader);
        final boolean[] matched = new boolean[TARGET_METHOD_COUNT];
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
                        if (MERGE_METHOD_NAME.equals(name) && MERGE_METHOD_DESC.equals(desc)) {
                            matched[0] = true;
                            return new MethodVisitor(MeshEditAsmSupport.ASM_API, mv) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label fallback = new Label();
                                    super.visitVarInsn(Opcodes.ALOAD, ARG_SLOT_1);
                                    super.visitVarInsn(Opcodes.DLOAD, ARG_SLOT_2);
                                    super.visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            ACCELERATOR_INTERNAL,
                                            BRIDGE_MERGE_NAME,
                                            BRIDGE_MERGE_DESC,
                                            false);
                                    super.visitJumpInsn(Opcodes.IFEQ, fallback);
                                    super.visitInsn(Opcodes.RETURN);
                                    super.visitLabel(fallback);
                                }
                            };
                        }
                        if (COMPACT_METHOD_NAME.equals(name) && COMPACT_METHOD_DESC.equals(desc)) {
                            matched[1] = true;
                            return new MethodVisitor(MeshEditAsmSupport.ASM_API, mv) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label fallback = new Label();
                                    super.visitVarInsn(Opcodes.ALOAD, ARG_SLOT_1);
                                    super.visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            ACCELERATOR_INTERNAL,
                                            BRIDGE_COMPACT_NAME,
                                            BRIDGE_COMPACT_DESC,
                                            false);
                                    super.visitJumpInsn(Opcodes.IFEQ, fallback);
                                    super.visitInsn(Opcodes.RETURN);
                                    super.visitLabel(fallback);
                                }
                            };
                        }
                        if (DIST_METHOD_NAME.equals(name) && DIST_METHOD_DESC.equals(desc)) {
                            matched[2] = true;
                            return new MethodVisitor(MeshEditAsmSupport.ASM_API, mv) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label fallback = new Label();
                                    super.visitVarInsn(Opcodes.ALOAD, ARG_SLOT_1);
                                    super.visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            ACCELERATOR_INTERNAL,
                                            BRIDGE_DIST_NAME,
                                            BRIDGE_DIST_DESC,
                                            false);
                                    super.visitJumpInsn(Opcodes.IFEQ, fallback);
                                    super.visitInsn(Opcodes.RETURN);
                                    super.visitLabel(fallback);
                                }
                            };
                        }
                        if (DILATE_METHOD_NAME.equals(name) && DILATE_METHOD_DESC.equals(desc)) {
                            matched[3] = true;
                            return new MethodVisitor(MeshEditAsmSupport.ASM_API, mv) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label fallback = new Label();
                                    super.visitVarInsn(Opcodes.ALOAD, THIS_SLOT);
                                    super.visitVarInsn(Opcodes.ILOAD, ARG_SLOT_1);
                                    super.visitVarInsn(Opcodes.ILOAD, ARG_SLOT_2);
                                    super.visitVarInsn(Opcodes.ILOAD, ARG_SLOT_3);
                                    super.visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            ACCELERATOR_INTERNAL,
                                            BRIDGE_DILATE_NAME,
                                            BRIDGE_DILATE_DESC,
                                            false);
                                    super.visitJumpInsn(Opcodes.IFEQ, fallback);
                                    super.visitInsn(Opcodes.RETURN);
                                    super.visitLabel(fallback);
                                }
                            };
                        }
                        return mv;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        MeshEditAsmSupport.requireShape(
                matched[0] && matched[1] && matched[2] && matched[3],
                "Missing expected polygonMaker2.t target methods");
        return writer.toByteArray();
    }
}
