package dev.turboism.adapter.bytecode;

import java.util.Objects;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Package-private ASM bytecode inspection helpers consumed by {@code :runtime} test fixtures so
 * cross-module verification suites (such as {@code :bootstrap}) do not declare direct ASM
 * dependencies outside {@code :runtime:implementation}.
 */
final class AsmBytecodeVerificationSupport {

    private AsmBytecodeVerificationSupport() {}

    /**
     * Verifies structural ASM bytecode legality: full constant pool, frame expansion, method
     * instructions, exception tables, and round-trip serialization.
     *
     * @param classBytes rewritten class bytes to verify
     * @param expectedOwner expected JVM internal class name
     * @param context diagnostic label included in failure messages
     * @throws IllegalStateException when bytecode fails structural verification
     */
    static void verifyBytecodeLegality(final byte[] classBytes, final String expectedOwner, final String context) {
        Objects.requireNonNull(classBytes, "classBytes");
        Objects.requireNonNull(expectedOwner, "expectedOwner");
        Objects.requireNonNull(context, "context");
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        final ClassWriter roundTrip = AdapterBytecode.newRawWriter();
        final String[] visitedName = {null};
        final int[] methodCount = {0};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, roundTrip) {
                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        visitedName[0] = name;
                        super.visit(version, access, name, signature, superName, interfaces);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (name == null) {
                            throw new IllegalStateException("Null method name in " + context);
                        }
                        if (descriptor == null) {
                            throw new IllegalStateException("Null method descriptor in " + context);
                        }
                        methodCount[0]++;
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitMaxs(final int maxStack, final int maxLocals) {
                                if (maxStack < 0) {
                                    throw new IllegalStateException("Negative maxStack on " + name + " in " + context);
                                }
                                if (maxLocals < 0) {
                                    throw new IllegalStateException("Negative maxLocals on " + name + " in " + context);
                                }
                                super.visitMaxs(maxStack, maxLocals);
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);
        if (!expectedOwner.equals(visitedName[0])) {
            throw new IllegalStateException("Rewritten class internal name mismatch in "
                    + context
                    + ": expected="
                    + expectedOwner
                    + ", actual="
                    + visitedName[0]);
        }
        if (methodCount[0] <= 0) {
            throw new IllegalStateException("Rewritten class has no methods in " + context);
        }
        final byte[] reserialized = roundTrip.toByteArray();
        if (reserialized.length <= 0) {
            throw new IllegalStateException("Empty round-trip bytecode in " + context);
        }
    }

    /**
     * Counts {@code INVOKESTATIC} call sites inside the specified enclosing method that target the
     * specified static helper method.
     *
     * @param classBytes class bytecode to inspect
     * @param methodName enclosing method name
     * @param methodDescriptor enclosing method descriptor
     * @param helperOwner target static helper internal owner name
     * @param helperName target static helper method name
     * @param helperDescriptor target static helper method descriptor
     * @return number of matching {@code INVOKESTATIC} instructions
     */
    static int countStaticHelperCalls(
            final byte[] classBytes,
            final String methodName,
            final String methodDescriptor,
            final String helperOwner,
            final String helperName,
            final String helperDescriptor) {
        Objects.requireNonNull(classBytes, "classBytes");
        Objects.requireNonNull(methodName, "methodName");
        Objects.requireNonNull(methodDescriptor, "methodDescriptor");
        Objects.requireNonNull(helperOwner, "helperOwner");
        Objects.requireNonNull(helperName, "helperName");
        Objects.requireNonNull(helperDescriptor, "helperDescriptor");
        final int[] count = {0};
        AdapterBytecode.newClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!methodName.equals(name) || !methodDescriptor.equals(descriptor)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if (opcode == Opcodes.INVOKESTATIC
                                                && helperOwner.equals(owner)
                                                && helperName.equals(mName)
                                                && helperDescriptor.equals(mDesc)) {
                                            count[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return count[0];
    }
}
