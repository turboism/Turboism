package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.bytecode.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.security.ProtectionDomain;
import java.util.Set;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Exact-selector ASM transformer for the canonical Editor parameter-palette operation. */
public final class ParameterNativeMethodTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "parameter-value";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String BRIDGE = "dev/turboism/adapter/cubism/lifecycle/NativeParameterLifecycleBridge";
    private static final String PALETTE_HOST_TABLE = "palette-host";
    private static final String SOURCE_OWNER =
            ReviewedResourceTable.baselineValue(PALETTE_HOST_TABLE, "parameterSourceOwner");
    private static final String SOURCE_ID_METHOD =
            ReviewedResourceTable.baselineValue(PALETTE_HOST_TABLE, "parameterSourceIdMethod");
    private static final String SOURCE_ID_DESCRIPTOR =
            ReviewedResourceTable.baselineValue(PALETTE_HOST_TABLE, "parameterSourceIdDescriptor");
    private static final String ID_OWNER = ReviewedResourceTable.baselineValue(PALETTE_HOST_TABLE, "coreIdOwner");
    private static final String ID_VALUE_METHOD =
            ReviewedResourceTable.baselineValue(PALETTE_HOST_TABLE, "coreIdValueMethod");
    private static final String ID_VALUE_DESCRIPTOR =
            ReviewedResourceTable.baselineValue(PALETTE_HOST_TABLE, "coreIdValueDescriptor");

    private final String ownerInternalName;
    private final String methodName;
    private final String descriptor;
    private final ClassLoader expectedClassLoader;
    private final String sourceOwner;
    private final String sourceIdMethod;
    private final String sourceIdDescriptor;
    private final String idOwner;
    private final String idValueMethod;
    private final String idValueDescriptor;

    /**
     * Creates a new {@code ParameterNativeMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methodName the method name
     * @param descriptor the descriptor
     */
    public ParameterNativeMethodTransformer(
            final String ownerInternalName, final String methodName, final String descriptor) {
        this(
                ownerInternalName,
                methodName,
                descriptor,
                null,
                SOURCE_OWNER,
                SOURCE_ID_METHOD,
                SOURCE_ID_DESCRIPTOR,
                ID_OWNER,
                ID_VALUE_METHOD,
                ID_VALUE_DESCRIPTOR);
    }

    /**
     * Creates a new {@code ParameterNativeMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methodName the method name
     * @param descriptor the descriptor
     * @param expectedClassLoader the expected class loader
     */
    public ParameterNativeMethodTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final ClassLoader expectedClassLoader) {
        this(
                ownerInternalName,
                methodName,
                descriptor,
                expectedClassLoader,
                SOURCE_OWNER,
                SOURCE_ID_METHOD,
                SOURCE_ID_DESCRIPTOR,
                ID_OWNER,
                ID_VALUE_METHOD,
                ID_VALUE_DESCRIPTOR);
    }

    /**
     * Creates a new {@code ParameterNativeMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methodName the method name
     * @param descriptor the descriptor
     * @param expectedClassLoader the expected class loader
     * @param sourceOwner the source owner
     * @param sourceIdMethod the source id method
     * @param sourceIdDescriptor the source id descriptor
     * @param idOwner the id owner
     * @param idValueMethod the id value method
     * @param idValueDescriptor the id value descriptor
     */
    public ParameterNativeMethodTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final ClassLoader expectedClassLoader,
            final String sourceOwner,
            final String sourceIdMethod,
            final String sourceIdDescriptor,
            final String idOwner,
            final String idValueMethod,
            final String idValueDescriptor) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.methodName = Requirements.text(methodName, "methodName");
        this.descriptor = Requirements.text(descriptor, "descriptor");
        this.expectedClassLoader = expectedClassLoader;
        this.sourceOwner = Requirements.text(sourceOwner, "sourceOwner");
        this.sourceIdMethod = Requirements.text(sourceIdMethod, "sourceIdMethod");
        this.sourceIdDescriptor = Requirements.text(sourceIdDescriptor, "sourceIdDescriptor");
        this.idOwner = Requirements.text(idOwner, "idOwner");
        this.idValueMethod = Requirements.text(idValueMethod, "idValueMethod");
        this.idValueDescriptor = Requirements.text(idValueDescriptor, "idValueDescriptor");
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
        if (!SOURCE_OWNER.equals(sourceOwner)
                || !SOURCE_ID_METHOD.equals(sourceIdMethod)
                || !SOURCE_ID_DESCRIPTOR.equals(sourceIdDescriptor)
                || !ID_OWNER.equals(idOwner)
                || !ID_VALUE_METHOD.equals(idValueMethod)
                || !ID_VALUE_DESCRIPTOR.equals(idValueDescriptor)) {
            return null;
        }
        final boolean[] transformed = {false};
        return AdapterBytecode.rewriteMethod(
                classfileBuffer,
                loader,
                methodName,
                descriptor,
                delegate -> {
                    transformed[0] = true;
                    return instrument(delegate);
                },
                () -> transformed[0]);
    }

    private MethodVisitor instrument(final MethodVisitor delegate) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            private final Label start = new Label();
            private final Label end = new Label();
            private final Label handler = new Label();

            @Override
            public void visitCode() {
                super.visitCode();
                visitVarInsn(Opcodes.ALOAD, 1);
                visitMethodInsn(Opcodes.INVOKEVIRTUAL, SOURCE_OWNER, SOURCE_ID_METHOD, SOURCE_ID_DESCRIPTOR, false);
                visitMethodInsn(Opcodes.INVOKEVIRTUAL, ID_OWNER, ID_VALUE_METHOD, ID_VALUE_DESCRIPTOR, false);
                visitVarInsn(Opcodes.FLOAD, 2);
                visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "beforeNative", "(Ljava/lang/String;F)F", false);
                visitVarInsn(Opcodes.FSTORE, 2);
                visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "consumeVetoedNative", "()Z", false);
                visitJumpInsn(Opcodes.IFEQ, start);
                super.visitInsn(Opcodes.RETURN);
                visitLabel(start);
            }

            @Override
            public void visitInsn(final int opcode) {
                if (opcode == Opcodes.RETURN) {
                    visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "afterNative", "()V", false);
                }
                super.visitInsn(opcode);
            }

            @Override
            public void visitMaxs(final int maxStack, final int maxLocals) {
                visitLabel(end);
                visitTryCatchBlock(start, end, handler, null);
                visitLabel(handler);
                visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "failedNative", "()V", false);
                visitInsn(Opcodes.ATHROW);
                super.visitMaxs(maxStack, maxLocals);
            }
        };
    }
}
