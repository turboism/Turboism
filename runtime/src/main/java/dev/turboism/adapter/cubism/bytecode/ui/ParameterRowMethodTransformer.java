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

/** Hooks exact parameter-row constructor and selection normal returns. */
public final class ParameterRowMethodTransformer implements TargetedClassFileTransformer {
    private static final BytecodeContractTable.BytecodeContract CONTRACT =
            BytecodeContractTable.load("parameter-row-appearance");
    private static final String BRIDGE = "dev/turboism/ui/appearance/control/NativeParameterAppearanceBridge";
    private final String owner;
    private final Set<MethodSelector> methods;
    private final String callback;
    private final ClassLoader loader;

    /**
     * Creates a new {@code ParameterRowMethodTransformer} instance.
     *
     * @param owner the owner
     * @param methods the methods
     * @param folder whether folder is enabled
     * @param loader the loader
     */
    public ParameterRowMethodTransformer(
            final String owner, final Set<MethodSelector> methods, final boolean folder, final ClassLoader loader) {
        this.owner = Requirements.text(owner, "owner");
        this.methods = Set.copyOf(Objects.requireNonNull(methods, "methods"));
        if (this.methods.isEmpty()) throw new IllegalArgumentException("methods must not be empty");
        this.callback = folder ? "afterParameterFolder" : "afterParameterRow";
        this.loader = Objects.requireNonNull(loader, "loader");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(owner);
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader candidateLoader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] bytes) {
        if (!owner.equals(className) || candidateLoader != loader || bytes == null) return null;
        final boolean[] changed = {false};
        final ClassReader reader = AdapterBytecode.newClassReader(bytes);
        final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, loader);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (!methods.contains(new MethodSelector(name, descriptor))) return delegate;
                        changed[0] = true;
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitInsn(final int opcode) {
                                if (opcode == Opcodes.RETURN) {
                                    visitVarInsn(Opcodes.ALOAD, 0);
                                    visitMethodInsn(
                                            Opcodes.INVOKESTATIC, BRIDGE, callback, "(Ljava/lang/Object;)V", false);
                                    if (callback.equals("afterParameterRow") && descriptor.equals("(Z)V")) {
                                        visitVarInsn(Opcodes.ALOAD, 0);
                                        visitVarInsn(Opcodes.ILOAD, 1);
                                        visitMethodInsn(
                                                Opcodes.INVOKESTATIC,
                                                BRIDGE,
                                                "afterParameterSelection",
                                                "(Ljava/lang/Object;Z)V",
                                                false);
                                    }
                                }
                                super.visitInsn(opcode);
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return changed[0] ? writer.toByteArray() : null;
    }

    /**
     * One exact host method to instrument, identified by name and JVM descriptor together so an
     * overload is never hooked by accident.
     *
     * @param name the method's name; must not be {@code null} or blank
     * @param descriptor the method's JVM descriptor; must not be {@code null} or blank
     */
    public record MethodSelector(String name, String descriptor) {
        /**
         * Creates a new {@code MethodSelector} instance.
         *
         * @param name the name
         * @param descriptor the descriptor
         */
        public MethodSelector {
            Requirements.text(name, "name");
            Requirements.text(descriptor, "descriptor");
        }
    }
}
