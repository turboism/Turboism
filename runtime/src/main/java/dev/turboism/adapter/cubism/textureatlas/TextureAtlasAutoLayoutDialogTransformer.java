package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.internal.Requirements;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Routes one exact native automatic-layout settings dialog construction through a
 * loader-neutral {@code Consumer<Object>} ingress invoked at the end of the constructor.
 *
 * <p>The ingress receives the constructed host {@code JDialog}. The ingress itself must
 * fail open (see {@link TextureAtlasAutoLayoutDialogContributor}), because the injected
 * call site carries no exception handler: a throwing ingress would abort construction.</p>
 */
public final class TextureAtlasAutoLayoutDialogTransformer implements ClassFileTransformer {

    private final String ownerInternalName;
    private final String methodName;
    private final String descriptor;
    private final boolean passArgument;
    private final ClassLoader expectedClassLoader;
    private final String ingressKey;

    public TextureAtlasAutoLayoutDialogTransformer(
            final String ownerInternalName,
            final String constructorDescriptor,
            final ClassLoader expectedClassLoader,
            final String ingressKey) {
        this(ownerInternalName, "<init>", constructorDescriptor, expectedClassLoader, ingressKey, false);
    }

    TextureAtlasAutoLayoutDialogTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final ClassLoader expectedClassLoader,
            final String ingressKey,
            final boolean passArgument) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.methodName = Requirements.text(methodName, "methodName");
        this.descriptor = Requirements.text(descriptor, "descriptor");
        this.expectedClassLoader = expectedClassLoader;
        this.ingressKey = Requirements.text(ingressKey, "ingressKey");
        this.passArgument = passArgument;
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
                        private boolean injected;

                        @Override
                        public void visitInsn(final int opcode) {
                            if (opcode == Opcodes.RETURN && (passArgument || !injected)) {
                                injected = true;
                                final String callbackType =
                                        passArgument ? "java/util/function/BiConsumer" : "java/util/function/Consumer";
                                visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        "java/lang/System",
                                        "getProperties",
                                        "()Ljava/util/Properties;",
                                        false);
                                visitLdcInsn(ingressKey);
                                visitMethodInsn(
                                        Opcodes.INVOKEVIRTUAL,
                                        "java/util/Properties",
                                        "get",
                                        "(Ljava/lang/Object;)Ljava/lang/Object;",
                                        false);
                                visitInsn(Opcodes.DUP);
                                visitTypeInsn(Opcodes.INSTANCEOF, callbackType);
                                final Label skip = new Label();
                                final Label after = new Label();
                                visitJumpInsn(Opcodes.IFEQ, skip);
                                visitTypeInsn(Opcodes.CHECKCAST, callbackType);
                                visitVarInsn(Opcodes.ALOAD, 0);
                                if (passArgument) visitVarInsn(Opcodes.ALOAD, 1);
                                visitMethodInsn(
                                        Opcodes.INVOKEINTERFACE,
                                        callbackType,
                                        "accept",
                                        passArgument
                                                ? "(Ljava/lang/Object;Ljava/lang/Object;)V"
                                                : "(Ljava/lang/Object;)V",
                                        true);
                                visitJumpInsn(Opcodes.GOTO, after);
                                visitLabel(skip);
                                visitInsn(Opcodes.POP);
                                visitLabel(after);
                            }
                            super.visitInsn(opcode);
                        }
                    };
                },
                () -> transformed[0]);
    }
}
