package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Patches Cubism Mesh Editor's "Divide into 4" / N-way subdivision helper across reviewed releases
 * ({@code action_meshEditor/{j,k,p,r}.a(GEditableMesh2, int)}) to route through
 * {@link MeshSubdivideAccelerator}.
 *
 * <p>Verifies required host call sites before accepting the patch and falls back cleanly into the
 * original host bytecode when the accelerator declines.</p>
 */
final class MeshSubdividePatcher {

    private static final String CONTRACT_ID = "meshedit-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final String ACTION_MESH_EDITOR_PREFIX = "com/live2d/cubism/view/context/action/action_meshEditor/";
    static final Set<String> SUPPORTED_INTERNAL_NAMES = Set.of(
            ACTION_MESH_EDITOR_PREFIX + OptimizationMeshHostNames.SUPPORTED_INTERNAL_NAMES_J,
            ACTION_MESH_EDITOR_PREFIX + OptimizationMeshHostNames.SUPPORTED_INTERNAL_NAMES_K,
            ACTION_MESH_EDITOR_PREFIX + OptimizationMeshHostNames.SUPPORTED_INTERNAL_NAMES_P,
            ACTION_MESH_EDITOR_PREFIX + OptimizationMeshHostNames.SUPPORTED_INTERNAL_NAMES_R);

    private static final String ACCELERATOR_INTERNAL =
            "dev/turboism/adapter/cubism/optimization/meshedit/MeshSubdivideAccelerator";
    private static final String TARGET_METHOD_NAME = OptimizationMeshHostNames.TARGET_METHOD_NAME2;
    private static final String TARGET_METHOD_DESC = "(Lcom/live2d/graphics3d/editableMesh/GEditableMesh2;I)V";
    private static final String BRIDGE_METHOD_NAME = "trySubdivide";
    private static final String BRIDGE_METHOD_DESC = "(Ljava/lang/Object;I)Z";
    private static final String EDITABLE_MESH_INTERNAL = "com/live2d/graphics3d/editableMesh/GEditableMesh2";
    private static final String SUBDIVISION_UTILS_INTERNAL =
            "com/live2d/cubism/doc/model/drawable/artMesh/subdivision/SubdivisionUtils";
    private static final String GET_GL_POSITIONS = "getGlPositions";
    private static final String INIT_BY_INDICES = "initByIndices";
    private static final String SUBDIV_INDEX_METHOD = OptimizationMeshHostNames.SUBDIV_INDEX_METHOD;
    private static final String SUBDIV_INDEX_DESC = "(III)I";
    private static final int MESH_ARG_SLOT = 1;
    private static final int DIVISIONS_ARG_SLOT = 2;

    private MeshSubdividePatcher() {}

    /**
     * Reports whether {@code className} is a reviewed mesh-editor subdivision action class.
     *
     * @param className JVM internal class name
     * @return {@code true} when {@code className} is a candidate subdivision action class
     */
    static boolean supports(final String className) {
        return className != null && SUPPORTED_INTERNAL_NAMES.contains(className);
    }

    /**
     * Checks whether the classfile actually contains the verified subdivision method shape.
     *
     * <p>Because obfuscated names such as {@code j}, {@code k}, {@code p}, and {@code r} belong to
     * different action classes across Cubism releases, non-matching classes in this package return
     * {@code null} without failing the transformer.</p>
     *
     * @param className JVM internal class name
     * @param classBytes original host classfile bytes
     * @param loader nullable host class loader
     * @return patched class bytes, or {@code null} when this class is not the subdivision helper
     */
    static byte[] patchIfMatched(final String className, final byte[] classBytes, final ClassLoader loader) {
        if (!supports(className)) {
            return null;
        }
        final ClassReader reader = MeshEditAsmSupport.newClassReader(classBytes);
        final boolean[] shapeFlags = new boolean[4];
        reader.accept(
                new ClassVisitor(MeshEditAsmSupport.ASM_API) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        if (!TARGET_METHOD_NAME.equals(name) || !TARGET_METHOD_DESC.equals(desc)) {
                            return null;
                        }
                        shapeFlags[0] = true;
                        return new MethodVisitor(MeshEditAsmSupport.ASM_API) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String mName,
                                    final String mDesc,
                                    final boolean isInterface) {
                                if (EDITABLE_MESH_INTERNAL.equals(owner) && GET_GL_POSITIONS.equals(mName)) {
                                    shapeFlags[1] = true;
                                } else if (EDITABLE_MESH_INTERNAL.equals(owner) && INIT_BY_INDICES.equals(mName)) {
                                    shapeFlags[2] = true;
                                } else if (SUBDIVISION_UTILS_INTERNAL.equals(owner)
                                        && SUBDIV_INDEX_METHOD.equals(mName)
                                        && SUBDIV_INDEX_DESC.equals(mDesc)) {
                                    shapeFlags[3] = true;
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

        if (!shapeFlags[0]) {
            return null;
        }
        MeshEditAsmSupport.requireShape(
                shapeFlags[1] && shapeFlags[2] && shapeFlags[3], "Unexpected subdivision method shape in " + className);

        final ClassWriter writer = MeshEditAsmSupport.newClassWriter(reader, loader);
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
                        return new MethodVisitor(MeshEditAsmSupport.ASM_API, mv) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                final Label fallback = new Label();
                                super.visitVarInsn(Opcodes.ALOAD, MESH_ARG_SLOT);
                                super.visitVarInsn(Opcodes.ILOAD, DIVISIONS_ARG_SLOT);
                                super.visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        ACCELERATOR_INTERNAL,
                                        BRIDGE_METHOD_NAME,
                                        BRIDGE_METHOD_DESC,
                                        false);
                                super.visitJumpInsn(Opcodes.IFEQ, fallback);
                                super.visitInsn(Opcodes.RETURN);
                                super.visitLabel(fallback);
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }
}
