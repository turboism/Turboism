package dev.turboism.adapter.cubism.physics;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Exact-owner constructor transformer for the Physics Settings group-list panel. */
public final class PhysicsEditorConstructorTransformer implements TargetedClassFileTransformer {
    /** Externalized bytecode contract identifier verified across reviewed Cubism JARs. */
    public static final String CONTRACT_ID = "physics-editor-constructor";

    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    /** Stable native drawing surface; admitted only alongside a reviewed physics host profile. */
    public static final String PREVIEW_OWNER = TargetClassTable.baselineValue("physics-editor", "previewOwner");

    /** Native parameter list panel shared by the modeler palette and the simulator window. */
    public static final String PARAMETER_PANEL_OWNER =
            TargetClassTable.baselineValue("physics-editor", "parameterPanelOwner");

    private static final String BRIDGE = "dev/turboism/adapter/cubism/physics/NativePhysicsEditorBridge";

    private final String ownerInternalName;
    private final ClassLoader expectedClassLoader;

    /**
     * Creates a new {@code PhysicsEditorConstructorTransformer} instance.
     *
     * @param ownerInternalName the owner internal name
     * @param expectedClassLoader the expected class loader
     */
    public PhysicsEditorConstructorTransformer(final String ownerInternalName, final ClassLoader expectedClassLoader) {
        this.ownerInternalName = Objects.requireNonNull(ownerInternalName, "ownerInternalName");
        this.expectedClassLoader = expectedClassLoader;
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.copyOf(java.util.List.of(ownerInternalName, PREVIEW_OWNER, PARAMETER_PANEL_OWNER));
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
                        ownerInternalName, className, expectedClassLoader, loader, classfileBuffer)
                && !AdapterBytecode.matchesOptionalLoaderTarget(
                        PREVIEW_OWNER, className, expectedClassLoader, loader, classfileBuffer)
                && !AdapterBytecode.matchesOptionalLoaderTarget(
                        PARAMETER_PANEL_OWNER, className, expectedClassLoader, loader, classfileBuffer)) {
            return null;
        }
        final boolean[] transformed = {false};
        return AdapterBytecode.rewriteClass(
                classfileBuffer,
                loader,
                writer -> new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (!"<init>".equals(name)) return delegate;
                        transformed[0] = true;
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitInsn(final int opcode) {
                                if (opcode == Opcodes.RETURN) {
                                    visitVarInsn(Opcodes.ALOAD, 0);
                                    visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            BRIDGE,
                                            "afterConstructed",
                                            "(Ljava/lang/Object;)V",
                                            false);
                                }
                                super.visitInsn(opcode);
                            }
                        };
                    }
                },
                () -> transformed[0]);
    }
}
