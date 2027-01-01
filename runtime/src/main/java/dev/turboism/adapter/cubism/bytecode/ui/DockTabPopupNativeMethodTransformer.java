package dev.turboism.adapter.cubism.bytecode.ui;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Exact-selector transformer that augments Cubism's native dock-tab popup. */
public final class DockTabPopupNativeMethodTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "dock-tab-popup";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String BRIDGE = "dev/turboism/ui/panel/NativeDockTabPopupBridge";
    private static final String PALETTE_HOST_TABLE = "palette-host";
    private static final String DOCK_TAB_POPUP_OWNER =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "dockTabPopupOwner");
    private static final String DOCK_TAB_PALETTE_FIELD =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "dockTabPaletteField");
    private static final String DOCK_TAB_PALETTE_FIELD_DESCRIPTOR =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "dockTabPaletteFieldDescriptor");

    private final String ownerInternalName;
    private final String methodName;
    private final String descriptor;
    private final ClassLoader expectedClassLoader;
    private final String menuOwner;
    private final String menuAppendMethod;
    private final String menuAppendDescriptor;
    private final String paletteFieldName;
    private final String paletteFieldDescriptor;

    /**
     * Creates a new {@code DockTabPopupNativeMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methodName the method name
     * @param descriptor the descriptor
     * @param expectedClassLoader the expected class loader
     * @param menuOwner the menu owner
     * @param menuAppendMethod the menu append method
     * @param menuAppendDescriptor the menu append descriptor
     * @param paletteFieldName the palette field name
     * @param paletteFieldDescriptor the palette field descriptor
     */
    public DockTabPopupNativeMethodTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final ClassLoader expectedClassLoader,
            final String menuOwner,
            final String menuAppendMethod,
            final String menuAppendDescriptor,
            final String paletteFieldName,
            final String paletteFieldDescriptor) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.methodName = Requirements.text(methodName, "methodName");
        this.descriptor = Requirements.text(descriptor, "descriptor");
        this.expectedClassLoader = Objects.requireNonNull(expectedClassLoader, "expectedClassLoader");
        this.menuOwner = Requirements.text(menuOwner, "menuOwner");
        this.menuAppendMethod = Requirements.text(menuAppendMethod, "menuAppendMethod");
        this.menuAppendDescriptor = Requirements.text(menuAppendDescriptor, "menuAppendDescriptor");
        this.paletteFieldName = Requirements.text(paletteFieldName, "paletteFieldName");
        this.paletteFieldDescriptor = Requirements.text(paletteFieldDescriptor, "paletteFieldDescriptor");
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
        if (!DOCK_TAB_POPUP_OWNER.equals(ownerInternalName)
                || !DOCK_TAB_PALETTE_FIELD.equals(paletteFieldName)
                || !DOCK_TAB_PALETTE_FIELD_DESCRIPTOR.equals(paletteFieldDescriptor)) {
            return null;
        }
        final int[] appendPoints = {0};
        return AdapterBytecode.rewriteMethod(
                classfileBuffer,
                expectedClassLoader,
                methodName,
                descriptor,
                delegate -> new MethodVisitor(Opcodes.ASM9, delegate) {
                    @Override
                    public void visitMethodInsn(
                            final int opcode,
                            final String invokedOwner,
                            final String invokedMethod,
                            final String invokedDescriptor,
                            final boolean isInterface) {
                        if (opcode == Opcodes.INVOKEVIRTUAL
                                && menuOwner.equals(invokedOwner)
                                && menuAppendMethod.equals(invokedMethod)
                                && menuAppendDescriptor.equals(invokedDescriptor)) {
                            super.visitInsn(Opcodes.DUP2);
                            super.visitMethodInsn(opcode, invokedOwner, invokedMethod, invokedDescriptor, isInterface);
                            super.visitInsn(Opcodes.POP);
                            super.visitVarInsn(Opcodes.ALOAD, 0);
                            super.visitFieldInsn(
                                    Opcodes.GETFIELD,
                                    DOCK_TAB_POPUP_OWNER,
                                    DOCK_TAB_PALETTE_FIELD,
                                    DOCK_TAB_PALETTE_FIELD_DESCRIPTOR);
                            super.visitMethodInsn(
                                    Opcodes.INVOKESTATIC,
                                    BRIDGE,
                                    "afterNativeItemAppended",
                                    "(Ljava/lang/Object;Ljava/lang/Object;)V",
                                    false);
                            appendPoints[0]++;
                            return;
                        }
                        super.visitMethodInsn(opcode, invokedOwner, invokedMethod, invokedDescriptor, isInterface);
                    }
                },
                () -> appendPoints[0] == 1);
    }
}
