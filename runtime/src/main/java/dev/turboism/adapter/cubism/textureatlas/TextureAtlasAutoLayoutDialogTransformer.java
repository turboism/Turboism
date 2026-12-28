package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.Set;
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
public final class TextureAtlasAutoLayoutDialogTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "texture-atlas-ingress";

    private final String ownerInternalName;
    private final String methodName;
    private final String descriptor;
    private final boolean passArgument;
    private final ClassLoader expectedClassLoader;
    private final String ingressKey;

    /**
     * Creates a new {@code TextureAtlasAutoLayoutDialogTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param constructorDescriptor the constructor descriptor
     * @param expectedClassLoader the expected class loader
     * @param ingressKey the ingress key
     */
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
                        private boolean injected;

                        @Override
                        public void visitInsn(final int opcode) {
                            if (opcode == Opcodes.RETURN && (passArgument || !injected)) {
                                injected = true;
                                SlotBridgeEmitter.emitGetSlot(mv, classVersion, ingressKey);
                                visitInsn(Opcodes.DUP);
                                final Label skip = new Label();
                                final Label after = new Label();
                                if (passArgument) {
                                    visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/BiConsumer");
                                    visitJumpInsn(Opcodes.IFEQ, skip);
                                    visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/BiConsumer");
                                    visitVarInsn(Opcodes.ALOAD, 0);
                                    visitVarInsn(Opcodes.ALOAD, 1);
                                    visitMethodInsn(
                                            Opcodes.INVOKEINTERFACE,
                                            "java/util/function/BiConsumer",
                                            "accept",
                                            "(Ljava/lang/Object;Ljava/lang/Object;)V",
                                            true);
                                } else {
                                    visitTypeInsn(Opcodes.INSTANCEOF, "java/util/function/Consumer");
                                    visitJumpInsn(Opcodes.IFEQ, skip);
                                    visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/Consumer");
                                    visitVarInsn(Opcodes.ALOAD, 0);
                                    visitMethodInsn(
                                            Opcodes.INVOKEINTERFACE,
                                            "java/util/function/Consumer",
                                            "accept",
                                            "(Ljava/lang/Object;)V",
                                            true);
                                }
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
