package dev.turboism.adapter.cubism.optimization;

import java.util.Objects;
import java.util.function.Consumer;
import org.objectweb.asm.MethodVisitor;

/**
 * Controlled adapter for buffering and replaying unmodified ASM {@code visitMethodInsn} and
 * {@code visitFieldInsn} events captured from an enclosing {@link MethodVisitor}.
 *
 * <p>Contract verification inspects call sites of this adapter and accepts them only when the
 * enclosing {@code visitMethodInsn} or {@code visitFieldInsn} forwards its incoming
 * {@code owner}, {@code name}, and {@code descriptor} parameters verbatim.</p>
 */
public final class VerbatimInstructionReplay {

    private VerbatimInstructionReplay() {}

    /**
     * Captures a verbatim {@link MethodVisitor#visitMethodInsn} event for deferred replay.
     *
     * @param opcode JVM invoke opcode from the enclosing {@code visitMethodInsn}
     * @param owner internal class name from the enclosing {@code visitMethodInsn}
     * @param name method name from the enclosing {@code visitMethodInsn}
     * @param descriptor method descriptor from the enclosing {@code visitMethodInsn}
     * @param isInterface interface flag from the enclosing {@code visitMethodInsn}
     * @return replay action forwarding the exact instruction to a target {@link MethodVisitor}
     */
    public static Consumer<MethodVisitor> methodInsn(
            final int opcode,
            final String owner,
            final String name,
            final String descriptor,
            final boolean isInterface) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        return mv -> mv.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
    }

    /**
     * Captures a verbatim {@link MethodVisitor#visitFieldInsn} event for deferred replay.
     *
     * @param opcode JVM field opcode from the enclosing {@code visitFieldInsn}
     * @param owner internal class name from the enclosing {@code visitFieldInsn}
     * @param name field name from the enclosing {@code visitFieldInsn}
     * @param descriptor field descriptor from the enclosing {@code visitFieldInsn}
     * @return replay action forwarding the exact instruction to a target {@link MethodVisitor}
     */
    public static Consumer<MethodVisitor> fieldInsn(
            final int opcode, final String owner, final String name, final String descriptor) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(descriptor, "descriptor");
        return mv -> mv.visitFieldInsn(opcode, owner, name, descriptor);
    }

    /**
     * Captures a verbatim {@link MethodVisitor#visitMethodInsn} event bound to {@code delegate}.
     *
     * @param delegate target {@link MethodVisitor} receiving the replayed instruction
     * @param opcode JVM invoke opcode from the enclosing {@code visitMethodInsn}
     * @param owner internal class name from the enclosing {@code visitMethodInsn}
     * @param name method name from the enclosing {@code visitMethodInsn}
     * @param descriptor method descriptor from the enclosing {@code visitMethodInsn}
     * @param isInterface interface flag from the enclosing {@code visitMethodInsn}
     * @return runnable replaying the exact instruction to {@code delegate}
     */
    public static Runnable methodInsn(
            final MethodVisitor delegate,
            final int opcode,
            final String owner,
            final String name,
            final String descriptor,
            final boolean isInterface) {
        Objects.requireNonNull(delegate, "delegate");
        final Consumer<MethodVisitor> replay = methodInsn(opcode, owner, name, descriptor, isInterface);
        return () -> replay.accept(delegate);
    }
}
