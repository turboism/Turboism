package dev.turboism.adapter.cubism.bytecode.ui;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.weaving.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Exact-selector transformer for the native deformer tree renderer return path. */
public final class DeformerTreeRendererMethodTransformer implements TargetedClassFileTransformer {

    private static final String BRIDGE = "dev/turboism/ui/appearance/control/NativeDeformerTreeAppearanceBridge";

    private final String ownerInternalName;
    private final String methodName;
    private final String descriptor;
    private final ClassLoader expectedClassLoader;

    /**
     * Creates a new {@code DeformerTreeRendererMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methodName the method name
     * @param descriptor the descriptor
     * @param expectedClassLoader the expected class loader
     */
    public DeformerTreeRendererMethodTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final ClassLoader expectedClassLoader) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.methodName = Requirements.text(methodName, "methodName");
        this.descriptor = Requirements.text(descriptor, "descriptor");
        this.expectedClassLoader = Objects.requireNonNull(expectedClassLoader, "expectedClassLoader");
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
        if (!AdapterBytecode.matchesExactTarget(
                ownerInternalName, className, expectedClassLoader, loader, classfileBuffer)) {
            return null;
        }
        final boolean[] transformed = {false};
        return AdapterBytecode.rewriteMethod(
                classfileBuffer,
                expectedClassLoader,
                methodName,
                descriptor,
                delegate -> {
                    transformed[0] = true;
                    final int hasFocusSlot = BytecodeContractTable.load("deformer-tree-renderer")
                            .method("render")
                            .hostSlot("hasFocus");
                    return new MethodVisitor(Opcodes.ASM9, delegate) {
                        @Override
                        public void visitInsn(final int opcode) {
                            if (opcode == Opcodes.ARETURN) {
                                visitVarInsn(Opcodes.ALOAD, 2);
                                visitVarInsn(Opcodes.ILOAD, 3);
                                visitVarInsn(Opcodes.ILOAD, hasFocusSlot);
                                visitMethodInsn(
                                        Opcodes.INVOKESTATIC,
                                        BRIDGE,
                                        "afterRender",
                                        "(Ljava/awt/Component;Ljava/lang/Object;ZZ)Ljava/awt/Component;",
                                        false);
                            }
                            super.visitInsn(opcode);
                        }
                    };
                },
                () -> transformed[0]);
    }
}
