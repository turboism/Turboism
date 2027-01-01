package dev.turboism.adapter.cubism.optimization.atlas;

import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter;
import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

/**
 * Rewrites multi-page texture atlas batch loops ({@code texture/G.a}) and atlas input switches
 * ({@code CTextureManager.changeModelTextureInput_toAtlas}) to rebuild dirty pages in parallel.
 */
public final class AtlasParallelPatcher {

    private static final String CONTRACT_ID = "atlas-parallel";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    /** Internal name of the atlas batch rebuild target class. */
    public static final String TARGET = OptimizationAtlasHostNames.ATLAS_PARALLEL_TARGET;
    /** Internal name of the Cubism texture manager target class. */
    public static final String TEXTURE_MANAGER_TARGET = "com/live2d/cubism/doc/model/texture/CTextureManager";

    private static final String SWITCH_TO_ATLAS_METHOD = "changeModelTextureInput_toAtlas";
    private static final String VOID_DESC = "()V";
    private static final String HELPER_INTERNAL = Type.getInternalName(AtlasRebuildParallelizer.class);
    private static final String PREWARM_METHOD = "prewarmDirtyAtlases";
    private static final String PREWARM_DESC = "(Ljava/lang/Object;)V";

    private AtlasParallelPatcher() {}

    /**
     * Registers atlas parallel rebuild routes on a {@link BytecodePatchRouter.Builder}.
     *
     * @param builder the builder
     */
    public static void registerRoutes(final BytecodePatchRouter.Builder builder) {
        builder.exact(TARGET, (internalName, loader, classfileBuffer) -> patch(internalName, classfileBuffer))
                .exact(
                        TEXTURE_MANAGER_TARGET,
                        (internalName, loader, classfileBuffer) -> patch(internalName, classfileBuffer));
    }

    static boolean isSupportedTarget(final String internalName) {
        return TARGET.equals(internalName) || TEXTURE_MANAGER_TARGET.equals(internalName);
    }

    static byte[] patch(final String internalName, final byte[] classBytes) {
        if (TARGET.equals(internalName)) {
            return AtlasDirectCompositingPatcher.patch(TARGET, classBytes);
        }
        if (TEXTURE_MANAGER_TARGET.equals(internalName)) {
            return patchTextureManager(classBytes);
        }
        return null;
    }

    private static byte[] patchTextureManager(final byte[] classBytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (!TEXTURE_MANAGER_TARGET.equals(reader.getClassName())) {
            return null;
        }
        final TextureManagerScan scan = new TextureManagerScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (scan.alreadyPatched || !scan.hasTargetMethod) {
            return null;
        }
        final ClassWriter writer = AdapterBytecode.newMaxsWriter(reader);
        reader.accept(
                new ClassVisitor(ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String sig,
                            final String[] ex) {
                        final MethodVisitor output = super.visitMethod(access, name, desc, sig, ex);
                        if (!SWITCH_TO_ATLAS_METHOD.equals(name) || !VOID_DESC.equals(desc)) {
                            return output;
                        }
                        return new MethodVisitor(ASM9, output) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                super.visitVarInsn(ALOAD, 0);
                                super.visitMethodInsn(
                                        INVOKESTATIC, HELPER_INTERNAL, PREWARM_METHOD, PREWARM_DESC, false);
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static final class TextureManagerScan extends ClassVisitor {
        private boolean hasTargetMethod;
        private boolean alreadyPatched;

        TextureManagerScan() {
            super(ASM9);
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (!SWITCH_TO_ATLAS_METHOD.equals(name) || !VOID_DESC.equals(desc)) {
                return null;
            }
            hasTargetMethod = true;
            return new MethodVisitor(ASM9) {
                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (opcode == INVOKESTATIC && HELPER_INTERNAL.equals(owner) && PREWARM_METHOD.equals(mName)) {
                        alreadyPatched = true;
                    }
                }
            };
        }
    }
}
