package dev.turboism.adapter.cubism.bytecode.ui;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Injects one exact Q-menu show callback before normal return. */
public final class ParameterPointContextMenuNativeMethodTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "parameter-point-context-menu";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String TABLE = "parameter-point-context-menu";
    private static final String OWNER_BASELINE = TargetClassTable.uniqueValue(TABLE, "owner5303To5305");
    private static final String OWNER_5000_TO_5203 = TargetClassTable.uniqueValue(TABLE, "owner5000To5203");
    private static final String OWNER_5300_TO_5302 = TargetClassTable.uniqueValue(TABLE, "owner5300To5302");
    private static final String PRIMARY_MENU_GETTER = TargetClassTable.baselineValue(TABLE, "primaryMenuGetter");
    private static final String SECONDARY_MENU_GETTER = TargetClassTable.baselineValue(TABLE, "secondaryMenuGetter");
    private static final String PARAMETER_MENU_DESCRIPTOR =
            TargetClassTable.baselineValue("palette-host", "parameterMenuDescriptor");

    private final String owner;
    private final String method;
    private final String descriptor;
    private final String menuGetter;
    private final ClassLoader loader;

    /**
     * Creates a new {@code ParameterPointContextMenuNativeMethodTransformer} instance.
     *
     * @param owner the owner
     * @param method the method
     * @param descriptor the descriptor
     * @param menuGetter the menu getter
     * @param loader the loader
     */
    public ParameterPointContextMenuNativeMethodTransformer(
            final String owner,
            final String method,
            final String descriptor,
            final String menuGetter,
            final ClassLoader loader) {
        this.owner = Requirements.text(owner, "owner");
        this.method = Requirements.text(method, "method");
        this.descriptor = Requirements.text(descriptor, "descriptor");
        this.menuGetter = Requirements.text(menuGetter, "menuGetter");
        this.loader = Objects.requireNonNull(loader, "loader");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(owner);
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader actualLoader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] bytes) {
        if (!owner.equals(className) || bytes == null) return null;
        if (!matchesEmittedSelectors()) {
            return null;
        }
        if (actualLoader != loader) {
            dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                    "context-menu",
                    "Parameter-point menu transform skipped for " + className + " under loader " + actualLoader
                            + " (expected " + loader + ")");
            return null;
        }
        try {
            return transformMatched(className, bytes);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // A throwing transformer must fail the weave, not the host class load.
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "context-menu",
                    "Parameter-point menu transform failed for " + className + " ("
                            + failure.getClass().getName() + ": " + failure.getMessage() + ")",
                    null);
            return null;
        }
    }

    private byte[] transformMatched(final String className, final byte[] bytes) {
        final int[] matches = {0};
        final ClassReader reader = AdapterBytecode.newClassReader(bytes);
        final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, loader);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String methodDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, methodDescriptor, signature, exceptions);
                        if ((access & Opcodes.ACC_STATIC) != 0
                                || !method.equals(name)
                                || !descriptor.equals(methodDescriptor)) {
                            return delegate;
                        }
                        matches[0]++;
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitInsn(final int opcode) {
                                if (opcode == Opcodes.RETURN) {
                                    emitMenuGetterCall(mv);
                                    super.visitInsn(Opcodes.ACONST_NULL);
                                    super.visitVarInsn(Opcodes.ALOAD, 1);
                                    super.visitMethodInsn(
                                            Opcodes.INVOKESTATIC,
                                            "dev/turboism/ui/context/NativeParameterPointContextMenuBridge",
                                            "shown",
                                            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V",
                                            false);
                                }
                                super.visitInsn(opcode);
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);
        if (matches[0] == 1) {
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "context-menu", "Parameter-point menu transform applied to " + className);
            return writer.toByteArray();
        }
        dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                "context-menu", "Parameter-point menu binding found " + matches[0] + " matches in " + className);
        return null;
    }

    private boolean matchesEmittedSelectors() {
        final boolean validOwner =
                OWNER_5000_TO_5203.equals(owner) || OWNER_5300_TO_5302.equals(owner) || OWNER_BASELINE.equals(owner);
        final boolean validMenuGetter =
                PRIMARY_MENU_GETTER.equals(menuGetter) || SECONDARY_MENU_GETTER.equals(menuGetter);
        return validOwner && validMenuGetter;
    }

    private void emitMenuGetterCall(final MethodVisitor out) {
        if (OWNER_5000_TO_5203.equals(owner)) {
            if (SECONDARY_MENU_GETTER.equals(menuGetter)) {
                out.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        OWNER_5000_TO_5203,
                        SECONDARY_MENU_GETTER,
                        PARAMETER_MENU_DESCRIPTOR,
                        false);
            } else if (PRIMARY_MENU_GETTER.equals(menuGetter)) {
                out.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        OWNER_5000_TO_5203,
                        PRIMARY_MENU_GETTER,
                        PARAMETER_MENU_DESCRIPTOR,
                        false);
            } else {
                throw new IllegalStateException("Unsupported menuGetter: " + menuGetter);
            }
        } else if (OWNER_5300_TO_5302.equals(owner)) {
            if (SECONDARY_MENU_GETTER.equals(menuGetter)) {
                out.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        OWNER_5300_TO_5302,
                        SECONDARY_MENU_GETTER,
                        PARAMETER_MENU_DESCRIPTOR,
                        false);
            } else if (PRIMARY_MENU_GETTER.equals(menuGetter)) {
                out.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        OWNER_5300_TO_5302,
                        PRIMARY_MENU_GETTER,
                        PARAMETER_MENU_DESCRIPTOR,
                        false);
            } else {
                throw new IllegalStateException("Unsupported menuGetter: " + menuGetter);
            }
        } else if (OWNER_BASELINE.equals(owner)) {
            if (SECONDARY_MENU_GETTER.equals(menuGetter)) {
                out.visitMethodInsn(
                        Opcodes.INVOKESTATIC, OWNER_BASELINE, SECONDARY_MENU_GETTER, PARAMETER_MENU_DESCRIPTOR, false);
            } else if (PRIMARY_MENU_GETTER.equals(menuGetter)) {
                out.visitMethodInsn(
                        Opcodes.INVOKESTATIC, OWNER_BASELINE, PRIMARY_MENU_GETTER, PARAMETER_MENU_DESCRIPTOR, false);
            } else {
                throw new IllegalStateException("Unsupported menuGetter: " + menuGetter);
            }
        } else {
            throw new IllegalStateException("Unsupported owner: " + owner);
        }
    }
}
