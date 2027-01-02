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

/** Exact-selector transformer for a palette-frame disposal method. */
public final class FloatingFrameDisposeNativeMethodTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "floating-frame-dispose";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String BRIDGE = "dev/turboism/ui/panel/NativeFloatingFrameDisposeBridge";

    private final String ownerInternalName;
    private final String methodName;
    private final String descriptor;
    private final ClassLoader expectedClassLoader;

    /**
     * Creates a new {@code FloatingFrameDisposeNativeMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methodName the method name
     * @param descriptor the descriptor
     * @param expectedClassLoader the expected class loader
     */
    public FloatingFrameDisposeNativeMethodTransformer(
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
        final int[] exits = {0};
        return AdapterBytecode.rewriteMethod(
                classfileBuffer,
                expectedClassLoader,
                methodName,
                descriptor,
                delegate -> new MethodVisitor(Opcodes.ASM9, delegate) {
                    @Override
                    public void visitInsn(final int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            super.visitVarInsn(Opcodes.ALOAD, 0);
                            super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC, BRIDGE, "afterDispose", "(Ljava/lang/Object;)V", false);
                            exits[0]++;
                        }
                        super.visitInsn(opcode);
                    }
                },
                () -> exits[0] == 1);
    }
}
