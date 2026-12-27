package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.Set;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Instruments one exact model-image-list initialization method to capture its data model. */
public final class TextureAtlasDataModelTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "texture-atlas-ingress";
    private static final String MODEL_IMAGE_LIST_OWNER =
            "com/live2d/cubism/doc/modeling/ui/atlasEditor/modelImageList/TAE_ModelImageList";
    private static final String DATA_MODEL_GETTER_NAME = "getTaeDataModel";
    private static final String DATA_MODEL_GETTER_DESCRIPTOR =
            "()Lcom/live2d/cubism/doc/modeling/ui/atlasEditor/impl/TAE_DataModel;";

    private final String ownerInternalName;
    private final String methodName;
    private final String descriptor;
    private final ClassLoader expectedClassLoader;
    private final String dataModelGetterName;
    private final String dataModelGetterDescriptor;
    private final String captureKey;

    public TextureAtlasDataModelTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final ClassLoader expectedClassLoader,
            final String dataModelGetterName,
            final String dataModelGetterDescriptor,
            final String captureKey) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.methodName = Requirements.text(methodName, "methodName");
        this.descriptor = Requirements.text(descriptor, "descriptor");
        this.expectedClassLoader = expectedClassLoader;
        this.dataModelGetterName = Requirements.text(dataModelGetterName, "dataModelGetterName");
        this.dataModelGetterDescriptor = Requirements.text(dataModelGetterDescriptor, "dataModelGetterDescriptor");
        this.captureKey = Requirements.text(captureKey, "captureKey");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(ownerInternalName);
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (!AdapterBytecode.matchesOptionalLoaderTarget(
                ownerInternalName, className, expectedClassLoader, loader, classfileBuffer)) {
            return null;
        }
        BytecodeContractTable.load(CONTRACT_ID);
        final boolean[] transformed = {false};
        return AdapterBytecode.rewriteMethod(
                classfileBuffer,
                loader,
                methodName,
                descriptor,
                (delegate, classVersion) -> {
                    transformed[0] = true;
                    return new MethodVisitor(Opcodes.ASM9, delegate) {
                        @Override
                        public void visitInsn(final int opcode) {
                            if (opcode == Opcodes.RETURN) {
                                SlotBridgeEmitter.emitGetSystemProperties(mv, classVersion);
                                visitLdcInsn(captureKey);
                                visitVarInsn(Opcodes.ALOAD, 0);
                                visitMethodInsn(
                                        Opcodes.INVOKEVIRTUAL,
                                        MODEL_IMAGE_LIST_OWNER,
                                        DATA_MODEL_GETTER_NAME,
                                        DATA_MODEL_GETTER_DESCRIPTOR,
                                        false);
                                visitMethodInsn(
                                        Opcodes.INVOKEVIRTUAL,
                                        "java/util/Properties",
                                        "put",
                                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                                        false);
                                visitInsn(Opcodes.POP);
                            }
                            super.visitInsn(opcode);
                        }
                    };
                },
                () -> transformed[0]);
    }
}
