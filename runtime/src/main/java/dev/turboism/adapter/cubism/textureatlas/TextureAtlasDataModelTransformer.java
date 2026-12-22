package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.internal.Requirements;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Instruments one exact model-image-list initialization method to capture its data model. */
public final class TextureAtlasDataModelTransformer implements ClassFileTransformer {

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
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (!HostClassWriters.matchesOptionalLoaderTarget(
                ownerInternalName, className, expectedClassLoader, loader, classfileBuffer)) {
            return null;
        }
        final boolean[] transformed = {false};
        return HostClassWriters.rewriteMethod(
                classfileBuffer,
                loader,
                methodName,
                descriptor,
                delegate -> {
                    transformed[0] = true;
                    return new MethodVisitor(Opcodes.ASM9, delegate) {
                        @Override
                        public void visitInsn(final int opcode) {
                            if (opcode == Opcodes.RETURN) {
                                visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        "java/lang/System",
                                        "getProperties",
                                        "()Ljava/util/Properties;",
                                        false);
                                visitLdcInsn(captureKey);
                                visitVarInsn(Opcodes.ALOAD, 0);
                                visitMethodInsn(
                                        Opcodes.INVOKEVIRTUAL,
                                        ownerInternalName,
                                        dataModelGetterName,
                                        dataModelGetterDescriptor,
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
