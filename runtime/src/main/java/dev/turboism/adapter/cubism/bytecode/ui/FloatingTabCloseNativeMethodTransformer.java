package dev.turboism.adapter.cubism.bytecode.ui;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Exact-selector transformer that intercepts the floating-tab close callback
 * ({@code tab.d#a}) before the host removes the palette. When the bridge returns
 * {@code true}, the native close is cancelled and the palette is docked instead.
 */
public final class FloatingTabCloseNativeMethodTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "floating-tab-close";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String BRIDGE = "dev/turboism/ui/panel/NativeFloatingTabCloseBridge";
    private static final String PALETTE_HOST_TABLE = "palette-host";
    private static final String FLOATING_TAB_CLOSE_OWNER =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "floatingTabCloseOwner");
    private static final String FLOATING_TAB_PALETTE_FIELD =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "floatingTabPaletteField");
    private static final String FLOATING_TAB_PALETTE_FIELD_DESCRIPTOR =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "floatingTabPaletteFieldDescriptor");

    private final String ownerInternalName;
    private final String methodName;
    private final String descriptor;
    private final String paletteFieldName;
    private final String paletteFieldDescriptor;
    private final ClassLoader expectedClassLoader;

    /**
     * Creates a new {@code FloatingTabCloseNativeMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methodName the method name
     * @param descriptor the descriptor
     * @param paletteFieldName the palette field name
     * @param paletteFieldDescriptor the palette field descriptor
     * @param expectedClassLoader the expected class loader
     */
    public FloatingTabCloseNativeMethodTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final String paletteFieldName,
            final String paletteFieldDescriptor,
            final ClassLoader expectedClassLoader) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.methodName = Requirements.text(methodName, "methodName");
        this.descriptor = Requirements.text(descriptor, "descriptor");
        this.paletteFieldName = Requirements.text(paletteFieldName, "paletteFieldName");
        this.paletteFieldDescriptor = Requirements.text(paletteFieldDescriptor, "paletteFieldDescriptor");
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
        if (!FLOATING_TAB_CLOSE_OWNER.equals(ownerInternalName)
                || !FLOATING_TAB_PALETTE_FIELD.equals(paletteFieldName)
                || !FLOATING_TAB_PALETTE_FIELD_DESCRIPTOR.equals(paletteFieldDescriptor)) {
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
                    public void visitCode() {
                        super.visitCode();
                        final Label continueOriginal = new Label();
                        super.visitVarInsn(Opcodes.ALOAD, 0);
                        super.visitFieldInsn(
                                Opcodes.GETFIELD,
                                FLOATING_TAB_CLOSE_OWNER,
                                FLOATING_TAB_PALETTE_FIELD,
                                FLOATING_TAB_PALETTE_FIELD_DESCRIPTOR);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC, BRIDGE, "beforeClose", "(Ljava/lang/Object;)Z", false);
                        super.visitJumpInsn(Opcodes.IFEQ, continueOriginal);
                        super.visitInsn(Opcodes.RETURN);
                        super.visitLabel(continueOriginal);
                    }

                    @Override
                    public void visitInsn(final int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            exits[0]++;
                        }
                        super.visitInsn(opcode);
                    }
                },
                () -> exits[0] == 1);
    }
}
