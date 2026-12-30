package dev.turboism.adapter.bytecode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * ASM {@link MethodVisitor} that emits a constant-pool-independent semantic instruction, branch,
 * and exception-handler token list for a single concrete method.
 */
public final class MethodShapeVisitor extends MethodVisitor {

    private final int access;
    private final Consumer<List<String>> sink;
    private final List<String> ops = new ArrayList<>();
    private final IdentityHashMap<Label, Integer> positions = new IdentityHashMap<>();
    private final List<Jump> jumps = new ArrayList<>();
    private final List<Switch> switches = new ArrayList<>();
    private final List<Handler> handlers = new ArrayList<>();

    /**
     * Creates a shape visitor for a method with {@code access} flags.
     *
     * @param access JVM method access flags
     * @param sink consumer receiving the immutable shape token list in {@link #visitEnd()}
     */
    public MethodShapeVisitor(final int access, final Consumer<List<String>> sink) {
        super(Opcodes.ASM9);
        this.access = access;
        this.sink = sink;
    }

    /**
     * Encodes a method invocation token matching the format emitted by {@link #visitMethodInsn}.
     *
     * @param op JVM invoke opcode
     * @param type internal owner name
     * @param method method name
     * @param desc method descriptor
     * @param itf whether the owner is an interface
     * @return canonical invocation token
     */
    public static String callToken(
            final int op, final String type, final String method, final String desc, final boolean itf) {
        return "call:" + op + ":" + encode(type) + ":" + encode(method) + ":" + encode(desc) + ":" + itf;
    }

    @Override
    public void visitLabel(final Label label) {
        positions.put(label, ops.size());
    }

    @Override
    public void visitInsn(final int op) {
        ops.add("op:" + op);
    }

    @Override
    public void visitIntInsn(final int op, final int operand) {
        ops.add("int:" + op + ":" + operand);
    }

    @Override
    public void visitVarInsn(final int op, final int variable) {
        ops.add("var:" + op + ":" + variable);
    }

    @Override
    public void visitTypeInsn(final int op, final String type) {
        ops.add("type:" + op + ":" + encode(type));
    }

    @Override
    public void visitFieldInsn(final int op, final String type, final String field, final String desc) {
        ops.add("field:" + op + ":" + encode(type) + ":" + encode(field) + ":" + encode(desc));
    }

    @Override
    public void visitMethodInsn(
            final int op, final String type, final String method, final String desc, final boolean itf) {
        ops.add(callToken(op, type, method, desc, itf));
    }

    @Override
    public void visitLdcInsn(final Object value) {
        ops.add("ldc:" + encode(constant(value)));
    }

    @Override
    public void visitIincInsn(final int variable, final int increment) {
        ops.add("inc:" + variable + ":" + increment);
    }

    @Override
    public void visitJumpInsn(final int op, final Label label) {
        jumps.add(new Jump(ops.size(), op, label));
        ops.add("jump");
    }

    @Override
    public void visitTableSwitchInsn(final int min, final int max, final Label fallback, final Label... targets) {
        final int[] keys = new int[targets.length];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = min + i;
        }
        switches.add(new Switch(ops.size(), "table:" + min + ":" + max, keys, fallback, targets.clone()));
        ops.add("switch");
    }

    @Override
    public void visitLookupSwitchInsn(final Label fallback, final int[] keys, final Label[] targets) {
        switches.add(new Switch(ops.size(), "lookup", keys.clone(), fallback, targets.clone()));
        ops.add("switch");
    }

    @Override
    public void visitInvokeDynamicInsn(
            final String name, final String desc, final Handle bootstrap, final Object... args) {
        ops.add("dynamic:" + encode(name) + ":" + encode(desc) + ":" + encode(constant(bootstrap)) + ":"
                + constants(args));
    }

    @Override
    public void visitMultiANewArrayInsn(final String desc, final int dimensions) {
        ops.add("multiarray:" + encode(desc) + ":" + dimensions);
    }

    @Override
    public void visitTryCatchBlock(final Label start, final Label end, final Label target, final String type) {
        handlers.add(new Handler(start, end, target, type));
    }

    private int at(final Label label) {
        final Integer value = positions.get(label);
        if (value == null) {
            throw new IllegalArgumentException("unresolved native method label");
        }
        return value;
    }

    @Override
    public void visitEnd() {
        for (final Jump jump : jumps) {
            ops.set(jump.index(), "jump:" + jump.opcode() + ":" + at(jump.target()));
        }
        for (final Switch branch : switches) {
            final String targets = Arrays.stream(branch.targets())
                    .map(label -> Integer.toString(at(label)))
                    .collect(Collectors.joining(","));
            ops.set(
                    branch.index(),
                    "switch:" + branch.kind() + ":" + Arrays.toString(branch.keys()) + ":" + at(branch.fallback()) + ":"
                            + targets);
        }
        final List<String> result = new ArrayList<>();
        result.add("access:" + access);
        result.addAll(ops);
        for (final Handler handler : handlers) {
            result.add("handler:" + at(handler.start()) + ":" + at(handler.end()) + ":" + at(handler.target()) + ":"
                    + encode(handler.type()));
        }
        sink.accept(List.copyOf(result));
    }

    private static String encode(final String text) {
        return text == null ? "~" : Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String constants(final Object[] values) {
        return Arrays.stream(values).map(value -> encode(constant(value))).collect(Collectors.joining(","));
    }

    private static String constant(final Object value) {
        if (value instanceof String text) return "string:" + encode(text);
        if (value instanceof Float number) return "float:" + Integer.toHexString(Float.floatToRawIntBits(number));
        if (value instanceof Double number) return "double:" + Long.toHexString(Double.doubleToRawLongBits(number));
        if (value instanceof Integer || value instanceof Long)
            return value.getClass().getName() + ":" + value;
        if (value instanceof Type type) return "type:" + encode(type.getDescriptor());
        if (value instanceof Handle handle) {
            return "handle:" + handle.getTag() + ":" + encode(handle.getOwner()) + ":" + encode(handle.getName()) + ":"
                    + encode(handle.getDesc()) + ":" + handle.isInterface();
        }
        if (value instanceof ConstantDynamic dynamic) {
            final Object[] args = new Object[dynamic.getBootstrapMethodArgumentCount()];
            for (int i = 0; i < args.length; i++) args[i] = dynamic.getBootstrapMethodArgument(i);
            return "constantDynamic:" + encode(dynamic.getName()) + ":" + encode(dynamic.getDescriptor()) + ":"
                    + encode(constant(dynamic.getBootstrapMethod())) + ":" + constants(args);
        }
        throw new IllegalArgumentException("unsupported native classfile constant");
    }

    private record Jump(int index, int opcode, Label target) {}

    private record Switch(int index, String kind, int[] keys, Label fallback, Label[] targets) {}

    private record Handler(Label start, Label end, Label target, String type) {}
}
