package dev.turboism.adapter.cubism.bytecode.ui;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.weaving.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/** Hooks the exact deformer table-cell renderer return. */
public final class DeformerControlRowRendererMethodTransformer implements TargetedClassFileTransformer {
    private static final String BRIDGE = "dev/turboism/ui/appearance/control/NativeDeformerControlRowAppearanceBridge";
    private final String owner;
    private final String method;
    private final String descriptor;
    private final ClassLoader loader;

    /**
     * Creates a new {@code DeformerControlRowRendererMethodTransformer} instance.
     *
     * @param owner the owner
     * @param method the method
     * @param descriptor the descriptor
     * @param loader the loader
     */
    public DeformerControlRowRendererMethodTransformer(
            final String owner, final String method, final String descriptor, final ClassLoader loader) {
        this.owner = Requirements.text(owner, "owner");
        this.method = Requirements.text(method, "method");
        this.descriptor = Requirements.text(descriptor, "descriptor");
        this.loader = Objects.requireNonNull(loader, "loader");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(owner);
    }

    @Override
    public byte[] transform(
            Module module,
            ClassLoader candidateLoader,
            String className,
            Class<?> classBeingRedefined,
            ProtectionDomain protectionDomain,
            byte[] bytes) {
        if (!owner.equals(className) || candidateLoader != loader || bytes == null) return null;
        final boolean[] changed = {false};
        final ClassReader reader = AdapterBytecode.newClassReader(bytes);
        final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, loader);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            int access, String name, String desc, String signature, String[] exceptions) {
                        final MethodVisitor delegate = super.visitMethod(access, name, desc, signature, exceptions);
                        if (!method.equals(name) || !descriptor.equals(desc)) return delegate;
                        changed[0] = true;
                        final Type returnType = Type.getReturnType(desc);
                        if (!returnType.equals(Type.getType(java.awt.Component.class))) return delegate;
                        final int rowSlot = BytecodeContractTable.load("deformer-control-row-renderer")
                                .method("render")
                                .hostSlot("row");
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitInsn(int opcode) {
                                if (opcode == Opcodes.ARETURN) {
                                    visitVarInsn(Opcodes.ALOAD, 0);
                                    visitVarInsn(Opcodes.ILOAD, rowSlot);
                                    visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            BRIDGE,
                                            "afterRender",
                                            "(Ljava/awt/Component;Ljava/lang/Object;I)Ljava/awt/Component;",
                                            false);
                                }
                                super.visitInsn(opcode);
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return changed[0] ? writer.toByteArray() : null;
    }
}
