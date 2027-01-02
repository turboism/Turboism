package dev.turboism.adapter.cubism.bytecode.ui;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/** Exact-selector transformer for one object context-menu builder. */
public final class ObjectContextMenuNativeMethodTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "object-context-menu";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String PROPERTY_PREFIX = "turboism.object-context-menu.";

    private final String ownerInternalName;
    private final String methodName;
    private final String descriptor;
    private final ClassLoader expectedClassLoader;
    private final Location location;

    /**
     * Creates a new {@code ObjectContextMenuNativeMethodTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param methodName the method name
     * @param descriptor the descriptor
     * @param expectedClassLoader the expected class loader
     * @param location the location
     */
    public ObjectContextMenuNativeMethodTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final ClassLoader expectedClassLoader,
            final Location location) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.methodName = Requirements.text(methodName, "methodName");
        this.descriptor = Requirements.text(descriptor, "descriptor");
        this.expectedClassLoader = Objects.requireNonNull(expectedClassLoader, "expectedClassLoader");
        this.location = Objects.requireNonNull(location, "location");
        final Type method = Type.getMethodType(descriptor);
        if (method.getReturnType().getSort() != Type.OBJECT) {
            throw new IllegalArgumentException("object context-menu operation must return a menu object");
        }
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
        return ObjectContextMenuTransformerSupport.transform(
                ownerInternalName, expectedClassLoader, loader, className, classfileBuffer, this::transformMatched);
    }

    private byte[] transformMatched(final String className, final byte[] classfileBuffer) {
        final int[] returnPoints = {0};
        final byte[] transformed = AdapterBytecode.rewriteClass(
                classfileBuffer,
                expectedClassLoader,
                ObjectContextMenuTransformerSupport.instanceMethodVisitor(
                        methodName, descriptor, (delegate, classVersion) -> new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitInsn(final int opcode) {
                                if (opcode == Opcodes.ARETURN) {
                                    emitAugmentation();
                                    returnPoints[0]++;
                                }
                                super.visitInsn(opcode);
                            }

                            private void emitAugmentation() {
                                final org.objectweb.asm.Label tryStart = new org.objectweb.asm.Label();
                                final org.objectweb.asm.Label tryEnd = new org.objectweb.asm.Label();
                                final org.objectweb.asm.Label callbackMissing = new org.objectweb.asm.Label();
                                final org.objectweb.asm.Label handler = new org.objectweb.asm.Label();
                                final org.objectweb.asm.Label complete = new org.objectweb.asm.Label();
                                super.visitTryCatchBlock(tryStart, tryEnd, handler, "java/lang/Throwable");
                                super.visitLabel(tryStart);
                                super.visitInsn(Opcodes.DUP);
                                SlotBridgeEmitter.emitGetSlot(mv, classVersion, PROPERTY_PREFIX + location.name());
                                super.visitTypeInsn(Opcodes.CHECKCAST, "java/util/function/BiFunction");
                                super.visitInsn(Opcodes.DUP);
                                super.visitJumpInsn(Opcodes.IFNULL, callbackMissing);
                                super.visitInsn(Opcodes.SWAP);
                                super.visitVarInsn(Opcodes.ALOAD, 0);
                                super.visitMethodInsn(
                                        Opcodes.INVOKEINTERFACE,
                                        "java/util/function/BiFunction",
                                        "apply",
                                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                                        true);
                                super.visitInsn(Opcodes.SWAP);
                                super.visitInsn(Opcodes.POP);
                                super.visitTypeInsn(
                                        Opcodes.CHECKCAST,
                                        Type.getReturnType(descriptor).getInternalName());
                                super.visitJumpInsn(Opcodes.GOTO, tryEnd);
                                super.visitLabel(callbackMissing);
                                super.visitInsn(Opcodes.POP);
                                super.visitInsn(Opcodes.POP);
                                super.visitLabel(tryEnd);
                                super.visitJumpInsn(Opcodes.GOTO, complete);
                                super.visitLabel(handler);
                                super.visitInsn(Opcodes.POP);
                                super.visitInsn(Opcodes.ACONST_NULL);
                                super.visitLabel(complete);
                            }
                        }),
                () -> returnPoints[0] == 1);
        if (transformed != null) {
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "context-menu", "Context-menu transform applied to " + className);
            return transformed;
        }
        dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                "context-menu", "Context-menu binding found " + returnPoints[0] + " return points in " + className);
        return null;
    }
}
