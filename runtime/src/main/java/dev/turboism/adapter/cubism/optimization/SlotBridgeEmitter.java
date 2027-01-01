package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.reflect.HostSlotRegistry;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Emits the {@code System.getProperties()} slot protocol that the bridge consults share.
 *
 * <p>A bridge publishes its callback through {@link HostSlotRegistry}, so woven host code never
 * references a Turboism type. On Java 11+ classfiles each slot resolves once via
 * {@code ConstantDynamic} to a stable per-key JDK
 * {@link java.util.concurrent.atomic.AtomicReference} cell and reads its current value with
 * {@code AtomicReference.get()}, unifying dynamic publish/update/close semantics with pre-Java 11
 * {@code System.getProperties().get(key)} lookups while avoiding hot-path hash lookups. The lookup
 * and the guarded type consult are therefore identical across hooks; only the callback argument
 * list and the fallback differ.</p>
 *
 * <p>Every consult leaves the resolved slot value on the stack when the slot holds the expected
 * type and jumps to the caller's fallback label with the value still on the stack otherwise. The
 * caller owns the fallback path, so it must pop the value before running host code. Callers keep
 * their own labels, local variable indices and try/catch placement.</p>
 */
public final class SlotBridgeEmitter {

    private static final String SYSTEM_OWNER = "java/lang/System";
    private static final String GET_PROPERTIES_METHOD = "getProperties";
    private static final String GET_PROPERTIES_DESCRIPTOR = "()Ljava/util/Properties;";
    private static final String PROPERTIES_OWNER = "java/util/Properties";
    private static final String PROPERTIES_DESCRIPTOR = "Ljava/util/Properties;";
    private static final String GET_METHOD = "get";
    private static final String GET_DESCRIPTOR = "(Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String ATOMIC_REFERENCE_OWNER = "java/util/concurrent/atomic/AtomicReference";
    private static final String ATOMIC_REFERENCE_DESCRIPTOR = "Ljava/util/concurrent/atomic/AtomicReference;";
    private static final String ATOMIC_REFERENCE_GET_DESCRIPTOR = "()Ljava/lang/Object;";
    private static final String CONSTANT_BOOTSTRAPS_OWNER = "java/lang/invoke/ConstantBootstraps";
    private static final String INVOKE_METHOD = "invoke";
    private static final String INVOKE_BOOTSTRAP_DESCRIPTOR =
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;"
                    + "Ljava/lang/invoke/MethodHandle;[Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String PROPERTIES_CONDY_NAME = "turboism_properties";
    private static final String SLOT_CELL_RESOLVER_CONDY_NAME = "turboism_slot_cell_resolver";
    private static final String SLOT_CONDY_NAME_PREFIX = "turboism_slot_";
    private static final int CONSTANT_DYNAMIC_MIN_MAJOR_VERSION = Opcodes.V11;
    private static final int MAJOR_VERSION_MASK = 0xFFFF;

    private static final String PREDICATE_OWNER = "java/util/function/Predicate";
    private static final String PREDICATE_TEST_METHOD = "test";
    private static final String PREDICATE_TEST_DESCRIPTOR = "(Ljava/lang/Object;)Z";

    private static final String FUNCTION_OWNER = "java/util/function/Function";
    private static final String FUNCTION_DESCRIPTOR = "Ljava/util/function/Function;";
    private static final String FUNCTION_APPLY_METHOD = "apply";
    private static final String FUNCTION_APPLY_DESCRIPTOR = "(Ljava/lang/Object;)Ljava/lang/Object;";

    private static final String METHOD_HANDLE_OWNER = "java/lang/invoke/MethodHandle";

    private static final Handle BOOTSTRAP_INVOKE_HANDLE = new Handle(
            Opcodes.H_INVOKESTATIC, CONSTANT_BOOTSTRAPS_OWNER, INVOKE_METHOD, INVOKE_BOOTSTRAP_DESCRIPTOR, false);
    private static final Handle SYSTEM_PROPERTIES_HANDLE =
            new Handle(Opcodes.H_INVOKESTATIC, SYSTEM_OWNER, GET_PROPERTIES_METHOD, GET_PROPERTIES_DESCRIPTOR, false);
    private static final Handle PROPERTIES_GET_HANDLE =
            new Handle(Opcodes.H_INVOKEVIRTUAL, PROPERTIES_OWNER, GET_METHOD, GET_DESCRIPTOR, false);
    private static final Handle FUNCTION_APPLY_HANDLE = new Handle(
            Opcodes.H_INVOKEINTERFACE, FUNCTION_OWNER, FUNCTION_APPLY_METHOD, FUNCTION_APPLY_DESCRIPTOR, true);
    private static final ConstantDynamic SYSTEM_PROPERTIES_CONDY = new ConstantDynamic(
            PROPERTIES_CONDY_NAME, PROPERTIES_DESCRIPTOR, BOOTSTRAP_INVOKE_HANDLE, SYSTEM_PROPERTIES_HANDLE);
    private static final ConstantDynamic SLOT_CELL_RESOLVER_CONDY = new ConstantDynamic(
            SLOT_CELL_RESOLVER_CONDY_NAME,
            FUNCTION_DESCRIPTOR,
            BOOTSTRAP_INVOKE_HANDLE,
            PROPERTIES_GET_HANDLE,
            SYSTEM_PROPERTIES_CONDY,
            HostSlotRegistry.SLOT_CELL_RESOLVER_PROPERTY);

    private static final ThreadLocal<Set<String>> ACTIVE_SLOT_KEY_CAPTURE = new ThreadLocal<>();

    static {
        HostSlotRegistry.ensureCellResolverPublished();
    }

    private SlotBridgeEmitter() {}

    /**
     * Captures every slot key passed to {@link #emitGetSlot(MethodVisitor, int, String)} on the
     * calling thread until the returned scope is closed.
     *
     * @param sink mutable set receiving emitted slot keys
     * @return scope handle restoring the prior capture state on close
     */
    public static AutoCloseable captureSlotKeys(final Set<String> sink) {
        Objects.requireNonNull(sink, "sink");
        final Set<String> previous = ACTIVE_SLOT_KEY_CAPTURE.get();
        ACTIVE_SLOT_KEY_CAPTURE.set(sink);
        return () -> {
            if (previous == null) {
                ACTIVE_SLOT_KEY_CAPTURE.remove();
            } else {
                ACTIVE_SLOT_KEY_CAPTURE.set(previous);
            }
        };
    }

    /**
     * Pushes {@code System.getProperties()}: the JVM system {@link java.util.Properties} instance.
     *
     * <p>On Java 11+ classfiles this resolves once through {@code ConstantDynamic} and
     * {@link java.lang.invoke.ConstantBootstraps#invoke}; on older classfiles it emits
     * {@code INVOKESTATIC java/lang/System.getProperties()}.</p>
     *
     * @param visitor method visitor receiving the emitted instructions
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     */
    public static void emitGetSystemProperties(final MethodVisitor visitor, final int classVersion) {
        if (supportsConstantDynamic(classVersion)) {
            visitor.visitLdcInsn(SYSTEM_PROPERTIES_CONDY);
            return;
        }
        visitor.visitMethodInsn(
                Opcodes.INVOKESTATIC, SYSTEM_OWNER, GET_PROPERTIES_METHOD, GET_PROPERTIES_DESCRIPTOR, false);
    }

    /**
     * Records {@code key} into the active {@link #captureSlotKeys(Set)} scope on the calling
     * thread, if any.
     *
     * @param key non-null slot key
     */
    public static void recordSlotKey(final String key) {
        Objects.requireNonNull(key, "key");
        final Set<String> capture = ACTIVE_SLOT_KEY_CAPTURE.get();
        if (capture != null) {
            capture.add(key);
        }
    }

    /**
     * Pushes the current value stored for {@code key}, or {@code null} when absent.
     *
     * <p>On Java 11+ classfiles this loads the stable per-key
     * {@link java.util.concurrent.atomic.AtomicReference} cell via {@code ConstantDynamic} and
     * invokes {@code AtomicReference.get()}; on older classfiles it emits
     * {@code System.getProperties().get(key)}.</p>
     *
     * @param visitor method visitor receiving the emitted instructions
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     * @param key exact property key the bridge published its callback under
     */
    public static void emitGetSlot(final MethodVisitor visitor, final int classVersion, final String key) {
        recordSlotKey(key);
        if (supportsConstantDynamic(classVersion)) {
            HostSlotRegistry.ensureCellResolverPublished();
            visitor.visitLdcInsn(new ConstantDynamic(
                    sanitizeCondyName(key),
                    ATOMIC_REFERENCE_DESCRIPTOR,
                    BOOTSTRAP_INVOKE_HANDLE,
                    FUNCTION_APPLY_HANDLE,
                    SLOT_CELL_RESOLVER_CONDY,
                    key));
            visitor.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, ATOMIC_REFERENCE_OWNER, GET_METHOD, ATOMIC_REFERENCE_GET_DESCRIPTOR, false);
            return;
        }
        visitor.visitMethodInsn(
                Opcodes.INVOKESTATIC, SYSTEM_OWNER, GET_PROPERTIES_METHOD, GET_PROPERTIES_DESCRIPTOR, false);
        visitor.visitLdcInsn(key);
        visitor.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PROPERTIES_OWNER, GET_METHOD, GET_DESCRIPTOR, false);
    }

    /**
     * Returns whether an {@code LDC} operand represents a slot lookup for {@code key}, matching
     * both the pre-Java 11 string literal and the Java 11+ {@link ConstantDynamic} slot-cell entry.
     *
     * @param value operand passed to {@link MethodVisitor#visitLdcInsn(Object)}
     * @param key exact property key to match
     * @return {@code true} when {@code value} references {@code key}
     */
    public static boolean matchesSlotLdc(final Object value, final String key) {
        if (key.equals(value)) {
            return true;
        }
        if (value instanceof ConstantDynamic condy && condy.getBootstrapMethodArgumentCount() >= 3) {
            return key.equals(condy.getBootstrapMethodArgument(2));
        }
        return false;
    }

    private static boolean supportsConstantDynamic(final int classVersion) {
        return (classVersion & MAJOR_VERSION_MASK) >= CONSTANT_DYNAMIC_MIN_MAJOR_VERSION;
    }

    private static String sanitizeCondyName(final String key) {
        final StringBuilder sanitized = new StringBuilder(SLOT_CONDY_NAME_PREFIX.length() + key.length());
        sanitized.append(SLOT_CONDY_NAME_PREFIX);
        for (int i = 0; i < key.length(); i++) {
            final char ch = key.charAt(i);
            if (ch == '.' || ch == ';' || ch == '[' || ch == '/') {
                sanitized.append('_');
            } else {
                sanitized.append(ch);
            }
        }
        return sanitized.toString();
    }

    /**
     * Emits a guarded {@link java.util.function.Predicate} consult.
     *
     * <p>Stack after the emitted prefix while the slot holds a predicate: {@code [predicate]}. The
     * caller supplies the single argument and calls {@link #emitTest(MethodVisitor)}. When the slot
     * is absent or of another type the emitted code jumps to {@code fallback} with the raw value
     * still on the stack.</p>
     *
     * @param visitor method visitor receiving the emitted instructions
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     * @param key exact property key holding the callback
     * @param fallback label reached when the slot cannot serve the consult
     */
    public static void emitPredicateConsult(
            final MethodVisitor visitor, final int classVersion, final String key, final Label fallback) {
        emitTypedConsult(visitor, classVersion, key, PREDICATE_OWNER, fallback);
    }

    /**
     * Emits a guarded {@link java.util.function.Function} consult.
     *
     * <p>Stack after the emitted prefix while the slot holds a function: {@code [function]}. The
     * caller supplies the single argument and calls {@link #emitApply(MethodVisitor)}. When the
     * slot is absent or of another type the emitted code jumps to {@code fallback} with the raw
     * value still on the stack.</p>
     *
     * @param visitor method visitor receiving the emitted instructions
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     * @param key exact property key holding the callback
     * @param fallback label reached when the slot cannot serve the consult
     */
    public static void emitFunctionConsult(
            final MethodVisitor visitor, final int classVersion, final String key, final Label fallback) {
        emitTypedConsult(visitor, classVersion, key, FUNCTION_OWNER, fallback);
    }

    /**
     * Emits a guarded {@link java.lang.invoke.MethodHandle} consult.
     *
     * <p>Stack after the emitted prefix while the slot holds a handle: {@code [handle]}. The caller
     * supplies the exact call-site arguments and issues {@code invokeExact} itself, because the
     * descriptor is per hook. When the slot is absent or of another type the emitted code jumps to
     * {@code fallback} with the raw value still on the stack.</p>
     *
     * @param visitor method visitor receiving the emitted instructions
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     * @param key exact property key holding the callback
     * @param fallback label reached when the slot cannot serve the consult
     */
    public static void emitMethodHandleConsult(
            final MethodVisitor visitor, final int classVersion, final String key, final Label fallback) {
        emitTypedConsult(visitor, classVersion, key, METHOD_HANDLE_OWNER, fallback);
    }

    /**
     * Emits the {@link java.util.function.Predicate#test} call on the consulted predicate.
     *
     * @param visitor method visitor receiving the emitted instructions
     */
    public static void emitTest(final MethodVisitor visitor) {
        visitor.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, PREDICATE_OWNER, PREDICATE_TEST_METHOD, PREDICATE_TEST_DESCRIPTOR, true);
    }

    /**
     * Emits the {@link java.util.function.Function#apply} call on the consulted function.
     *
     * @param visitor method visitor receiving the emitted instructions
     */
    public static void emitApply(final MethodVisitor visitor) {
        visitor.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, FUNCTION_OWNER, FUNCTION_APPLY_METHOD, FUNCTION_APPLY_DESCRIPTOR, true);
    }

    /**
     * Emits the slot lookup followed by {@code instanceof}/{@code checkcast} to {@code type}.
     *
     * @param visitor method visitor receiving the emitted instructions
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     * @param key exact property key holding the callback
     * @param type internal name of the expected callback type
     * @param fallback label reached when the slot cannot serve the consult
     */
    public static void emitTypedConsult(
            final MethodVisitor visitor,
            final int classVersion,
            final String key,
            final String type,
            final Label fallback) {
        emitGetSlot(visitor, classVersion, key);
        visitor.visitInsn(Opcodes.DUP);
        visitor.visitTypeInsn(Opcodes.INSTANCEOF, type);
        visitor.visitJumpInsn(Opcodes.IFEQ, fallback);
        visitor.visitTypeInsn(Opcodes.CHECKCAST, type);
    }
}
