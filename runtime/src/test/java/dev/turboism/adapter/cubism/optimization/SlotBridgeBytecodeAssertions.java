package dev.turboism.adapter.cubism.optimization;

import dev.turboism.adapter.cubism.weaving.SlotBridgeEmitter;
import dev.turboism.core.reflect.HostSlotRegistry;
import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Shared ASM bytecode assertions for {@link SlotBridgeEmitter} slot lookups.
 *
 * <p>Supports both the Java 11+ {@link ConstantDynamic} {@link java.util.concurrent.atomic.AtomicReference}
 * slot-cell sequence ({@code LDC ConstantDynamic(AtomicReference)} immediately followed by
 * {@code INVOKEVIRTUAL java/util/concurrent/atomic/AtomicReference.get()Ljava/lang/Object;}) and
 * the pre-Java 11 {@code System.getProperties().get(key)} fallback sequence.</p>
 */
public final class SlotBridgeBytecodeAssertions {

    public static final String ATOMIC_REFERENCE_OWNER = "java/util/concurrent/atomic/AtomicReference";
    public static final String ATOMIC_REFERENCE_DESCRIPTOR = "Ljava/util/concurrent/atomic/AtomicReference;";
    public static final String ATOMIC_REFERENCE_GET_METHOD = "get";
    public static final String ATOMIC_REFERENCE_GET_DESCRIPTOR = "()Ljava/lang/Object;";

    private static final String SYSTEM_OWNER = "java/lang/System";
    private static final String GET_PROPERTIES_METHOD = "getProperties";
    private static final String GET_PROPERTIES_DESCRIPTOR = "()Ljava/util/Properties;";
    private static final String PROPERTIES_OWNER = "java/util/Properties";
    private static final String PROPERTIES_GET_METHOD = "get";
    private static final String PROPERTIES_GET_DESCRIPTOR = "(Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String FUNCTION_OWNER = "java/util/function/Function";
    private static final String FUNCTION_DESCRIPTOR = "Ljava/util/function/Function;";
    private static final String FUNCTION_APPLY_METHOD = "apply";
    private static final String FUNCTION_APPLY_DESCRIPTOR = "(Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String CONSTANT_BOOTSTRAPS_OWNER = "java/lang/invoke/ConstantBootstraps";
    private static final String INVOKE_METHOD = "invoke";
    private static final String PROPERTIES_DESCRIPTOR = "Ljava/util/Properties;";

    private SlotBridgeBytecodeAssertions() {}

    /**
     * Returns whether {@code condy} is a Java 11+ {@link SlotBridgeEmitter} slot-cell
     * {@link ConstantDynamic} returning {@code AtomicReference} via {@code Function.apply} on the
     * nested {@code SLOT_CELL_RESOLVER_CONDY}.
     *
     * @param condy constant dynamic entry to inspect
     * @return {@code true} when {@code condy} matches the {@link SlotBridgeEmitter} cell shape
     */
    public static boolean isSlotCellCondy(final ConstantDynamic condy) {
        if (condy == null
                || !ATOMIC_REFERENCE_DESCRIPTOR.equals(condy.getDescriptor())
                || !isConstantBootstrapsInvoke(condy.getBootstrapMethod())
                || condy.getBootstrapMethodArgumentCount() != 3) {
            return false;
        }
        final Object arg0 = condy.getBootstrapMethodArgument(0);
        final Object arg1 = condy.getBootstrapMethodArgument(1);
        final Object arg2 = condy.getBootstrapMethodArgument(2);
        return isFunctionApplyHandle(arg0)
                && arg1 instanceof ConstantDynamic resolverCondy
                && isSlotCellResolverCondy(resolverCondy)
                && arg2 instanceof String;
    }

    /**
     * Returns whether {@code value} is a {@link SlotBridgeEmitter} slot-cell {@link ConstantDynamic}
     * targeting {@code key}.
     *
     * @param value {@code LDC} operand to inspect
     * @param key exact host slot key
     * @return {@code true} when {@code value} is a slot-cell Condy for {@code key}
     */
    public static boolean isSlotCellCondyForKey(final Object value, final String key) {
        Objects.requireNonNull(key, "key");
        return value instanceof ConstantDynamic condy
                && isSlotCellCondy(condy)
                && SlotBridgeEmitter.matchesSlotLdc(condy, key);
    }

    /**
     * Returns whether an instruction is {@code INVOKEVIRTUAL AtomicReference.get()Object}.
     *
     * @param opcode ASM method instruction opcode
     * @param owner internal owner name
     * @param name method name
     * @param descriptor JVM method descriptor
     * @param isInterface whether the invocation is an interface call
     * @return {@code true} when the instruction reads an {@code AtomicReference} cell
     */
    public static boolean isAtomicReferenceGet(
            final int opcode,
            final String owner,
            final String name,
            final String descriptor,
            final boolean isInterface) {
        return opcode == Opcodes.INVOKEVIRTUAL
                && ATOMIC_REFERENCE_OWNER.equals(owner)
                && ATOMIC_REFERENCE_GET_METHOD.equals(name)
                && ATOMIC_REFERENCE_GET_DESCRIPTOR.equals(descriptor)
                && !isInterface;
    }

    /**
     * Returns whether {@code condy} represents a {@link SlotBridgeEmitter} properties-backed slot
     * lookup, matching both the Java 11+ nested {@code SLOT_CELL_RESOLVER_CONDY} shape and any
     * direct {@code Properties.get} Condy shape.
     *
     * @param condy constant dynamic entry to inspect
     * @return {@code true} when {@code condy} resolves a slot through {@code Properties.get}
     */
    public static boolean isPropertiesLookupCondy(final ConstantDynamic condy) {
        if (condy == null) {
            return false;
        }
        if (isSlotCellCondy(condy)) {
            return true;
        }
        for (int i = 0; i < condy.getBootstrapMethodArgumentCount(); i++) {
            final Object arg = condy.getBootstrapMethodArgument(i);
            if (isPropertiesGetHandle(arg)) {
                return true;
            }
            if (arg instanceof ConstantDynamic nested && isPropertiesLookupCondy(nested)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether the specified method contains a complete {@link SlotBridgeEmitter} slot lookup
     * for {@code key} in either the Java 11+ {@code ConstantDynamic} + {@code AtomicReference.get()}
     * form or the legacy {@code System.getProperties().get(key)} form.
     *
     * @param classBytes classfile bytes to inspect
     * @param methodName exact method name to inspect
     * @param methodDescriptor exact method descriptor, or {@code null} to match any overload
     * @param key exact host slot key
     * @return {@code true} when a matching slot lookup instruction sequence is present
     */
    public static boolean hasSlotLookup(
            final byte[] classBytes, final String methodName, final String methodDescriptor, final String key) {
        Objects.requireNonNull(classBytes, "classBytes");
        Objects.requireNonNull(methodName, "methodName");
        Objects.requireNonNull(key, "key");
        final boolean[] found = {false};
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!methodName.equals(name)) {
                                    return null;
                                }
                                if (methodDescriptor != null && !methodDescriptor.equals(descriptor)) {
                                    return null;
                                }
                                return new SlotLookupMethodScanner(key, found);
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    private static boolean isSlotCellResolverCondy(final ConstantDynamic condy) {
        if (!FUNCTION_DESCRIPTOR.equals(condy.getDescriptor())
                || !isConstantBootstrapsInvoke(condy.getBootstrapMethod())
                || condy.getBootstrapMethodArgumentCount() != 3) {
            return false;
        }
        return isPropertiesGetHandle(condy.getBootstrapMethodArgument(0))
                && condy.getBootstrapMethodArgument(1) instanceof ConstantDynamic propsCondy
                && isSystemPropertiesCondy(propsCondy)
                && HostSlotRegistry.SLOT_CELL_RESOLVER_PROPERTY.equals(condy.getBootstrapMethodArgument(2));
    }

    private static boolean isSystemPropertiesCondy(final ConstantDynamic condy) {
        if (!PROPERTIES_DESCRIPTOR.equals(condy.getDescriptor())
                || !isConstantBootstrapsInvoke(condy.getBootstrapMethod())
                || condy.getBootstrapMethodArgumentCount() != 1) {
            return false;
        }
        final Object arg0 = condy.getBootstrapMethodArgument(0);
        return arg0 instanceof Handle handle
                && handle.getTag() == Opcodes.H_INVOKESTATIC
                && SYSTEM_OWNER.equals(handle.getOwner())
                && GET_PROPERTIES_METHOD.equals(handle.getName())
                && GET_PROPERTIES_DESCRIPTOR.equals(handle.getDesc())
                && !handle.isInterface();
    }

    private static boolean isConstantBootstrapsInvoke(final Handle handle) {
        return handle != null
                && handle.getTag() == Opcodes.H_INVOKESTATIC
                && CONSTANT_BOOTSTRAPS_OWNER.equals(handle.getOwner())
                && INVOKE_METHOD.equals(handle.getName())
                && !handle.isInterface();
    }

    private static boolean isFunctionApplyHandle(final Object value) {
        return value instanceof Handle handle
                && handle.getTag() == Opcodes.H_INVOKEINTERFACE
                && FUNCTION_OWNER.equals(handle.getOwner())
                && FUNCTION_APPLY_METHOD.equals(handle.getName())
                && FUNCTION_APPLY_DESCRIPTOR.equals(handle.getDesc())
                && handle.isInterface();
    }

    private static boolean isPropertiesGetHandle(final Object value) {
        return value instanceof Handle handle
                && handle.getTag() == Opcodes.H_INVOKEVIRTUAL
                && PROPERTIES_OWNER.equals(handle.getOwner())
                && PROPERTIES_GET_METHOD.equals(handle.getName())
                && PROPERTIES_GET_DESCRIPTOR.equals(handle.getDesc())
                && !handle.isInterface();
    }

    private static final class SlotLookupMethodScanner extends MethodVisitor {

        private static final int STATE_NONE = 0;
        private static final int STATE_CONDY_LOADED = 1;
        private static final int STATE_LEGACY_PROPS_LOADED = 2;
        private static final int STATE_LEGACY_KEY_LOADED = 3;

        private final String key;
        private final boolean[] found;
        private int state;

        private SlotLookupMethodScanner(final String key, final boolean[] found) {
            super(Opcodes.ASM9);
            this.key = key;
            this.found = found;
        }

        @Override
        public void visitLdcInsn(final Object value) {
            if (isSlotCellCondyForKey(value, key)) {
                state = STATE_CONDY_LOADED;
            } else if (state == STATE_LEGACY_PROPS_LOADED && SlotBridgeEmitter.matchesSlotLdc(value, key)) {
                state = STATE_LEGACY_KEY_LOADED;
            } else {
                state = STATE_NONE;
            }
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (state == STATE_CONDY_LOADED && isAtomicReferenceGet(opcode, owner, name, descriptor, isInterface)) {
                found[0] = true;
                state = STATE_NONE;
                return;
            }
            if (state == STATE_LEGACY_KEY_LOADED
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && PROPERTIES_OWNER.equals(owner)
                    && PROPERTIES_GET_METHOD.equals(name)
                    && PROPERTIES_GET_DESCRIPTOR.equals(descriptor)
                    && !isInterface) {
                found[0] = true;
                state = STATE_NONE;
                return;
            }
            if (opcode == Opcodes.INVOKESTATIC
                    && SYSTEM_OWNER.equals(owner)
                    && GET_PROPERTIES_METHOD.equals(name)
                    && GET_PROPERTIES_DESCRIPTOR.equals(descriptor)
                    && !isInterface) {
                state = STATE_LEGACY_PROPS_LOADED;
                return;
            }
            state = STATE_NONE;
        }

        @Override
        public void visitInsn(final int opcode) {
            state = STATE_NONE;
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            state = STATE_NONE;
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            state = STATE_NONE;
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            state = STATE_NONE;
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            state = STATE_NONE;
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name,
                final String descriptor,
                final Handle bootstrapMethodHandle,
                final Object... bootstrapMethodArguments) {
            state = STATE_NONE;
        }

        @Override
        public void visitJumpInsn(final int opcode, final org.objectweb.asm.Label label) {
            state = STATE_NONE;
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            state = STATE_NONE;
        }

        @Override
        public void visitTableSwitchInsn(
                final int min,
                final int max,
                final org.objectweb.asm.Label dflt,
                final org.objectweb.asm.Label... labels) {
            state = STATE_NONE;
        }

        @Override
        public void visitLookupSwitchInsn(
                final org.objectweb.asm.Label dflt, final int[] keys, final org.objectweb.asm.Label[] labels) {
            state = STATE_NONE;
        }

        @Override
        public void visitMultiANewArrayInsn(final String descriptor, final int numDimensions) {
            state = STATE_NONE;
        }
    }
}
