package dev.turboism.adapter.cubism.editor.deformer;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Keeps native topology failures recoverable without opening the native warning dialog. */
public final class NonInteractiveSkinningCore {

    static final String CONTRACT_ID = "skinning-non-interactive";

    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String OWNER = hostSymbol("nonInteractiveSkinningCore.ownerClass");

    /** JVM method descriptor for the native skinning apply entry point. */
    public static final String APPLY_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/CModel;"
            + "Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMesh;Ljava/util/List;"
            + hostSymbol("applyDescriptorSuffix");

    private static final String CHECK_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)V";
    private static final String VALIDATE_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)Z";
    private static final String STATIC_DESCRIPTOR = "(L" + OWNER + ";" + APPLY_DESCRIPTOR.substring(1);
    private static final String GENERATED_OWNER = hostSymbol("nonInteractiveSkinningCore.generatedOwner");
    private static final String NATIVE_APPLY = hostSymbol("nativeApply");
    private static final String WARNING = hostSymbol("nonInteractiveSkinningCore.warning");
    private static final String VALIDATE = hostSymbol("nonInteractiveSkinningCore.validate");
    private static final String APPLY = "apply";
    private static final String RESOURCE_SUFFIX = ".class";
    private static final String BASE_TYPE = "java/lang/Object";
    private static final String EXCEPTION_TYPE = "java/lang/IllegalStateException";
    private static final String CONSTRUCTOR = "<init>";
    private static final String EXCEPTION_DESCRIPTOR = "(Ljava/lang/String;)V";
    private static final String INVALID_TOPOLOGY = "Native Skinning topology validation failed";
    private static final String UNREVIEWED_SHAPE = "The native Skinning warning boundary has an unsupported shape";
    private static final String LOOKUP_OWNER = hostSymbol("nonInteractiveSkinningCore.lookupOwner");
    private static final String LOOKUP = "lookup";
    private static final String METHOD_HANDLES = "java/lang/invoke/MethodHandles";
    private static final String LOOKUP_DESCRIPTOR = "()Ljava/lang/invoke/MethodHandles$Lookup;";
    private static final int EXPECTED_APPLY_METHODS = 1;
    private static final int EXPECTED_WARNING_CALLS = 1;
    private static final int EXPECTED_CHECK_METHODS = 1;
    private static final int EXPECTED_VALIDATE_METHODS = 1;
    private static final int MIN_CLASS_FILE_BYTES = 10;

    private NonInteractiveSkinningCore() {}

    private static final ClassValue<Method> ENTRIES = new ClassValue<>() {
        @Override
        protected Method computeValue(final Class<?> core) {
            try {
                return create(core);
            } catch (ReflectiveOperationException failure) {
                throw new UnsupportedOperationException(UNREVIEWED_SHAPE, failure);
            }
        }
    };

    private static final ClassValue<MethodHandles.Lookup> HOST_LOOKUPS = new ClassValue<>() {
        @Override
        protected MethodHandles.Lookup computeValue(final Class<?> core) {
            final ClassWriter writer = AdapterBytecode.newMaxsWriter();
            writer.visit(Opcodes.V17, Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, LOOKUP_OWNER, null, BASE_TYPE, null);
            final MethodVisitor method =
                    writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, LOOKUP, LOOKUP_DESCRIPTOR, null, null);
            method.visitCode();
            method.visitMethodInsn(Opcodes.INVOKESTATIC, METHOD_HANDLES, LOOKUP, LOOKUP_DESCRIPTOR, false);
            method.visitInsn(Opcodes.ARETURN);
            method.visitMaxs(0, 0);
            method.visitEnd();
            writer.visitEnd();
            try {
                final Class<?> anchor = MethodHandles.privateLookupIn(core, MethodHandles.lookup())
                        .defineClass(writer.toByteArray());
                final Method lookup = anchor.getDeclaredMethod(LOOKUP);
                lookup.setAccessible(true);
                return (MethodHandles.Lookup) lookup.invoke(null);
            } catch (ReflectiveOperationException failure) {
                throw new UnsupportedOperationException(UNREVIEWED_SHAPE, failure);
            }
        }
    };

    static Method resolve(final Class<?> core) throws ReflectiveOperationException {
        return ENTRIES.get(core);
    }

    private static Method create(final Class<?> core) throws ReflectiveOperationException {
        final byte[] source;
        try (InputStream input = core.getClassLoader().getResourceAsStream(OWNER + RESOURCE_SUFFIX)) {
            if (input == null) throw new NoSuchMethodException(UNREVIEWED_SHAPE);
            source = input.readAllBytes();
        } catch (IOException failure) {
            throw new ReflectiveOperationException(UNREVIEWED_SHAPE, failure);
        }
        final byte[] generated = generate(source);
        final Class<?> hidden = MethodHandles.privateLookupIn(core, HOST_LOOKUPS.get(core))
                .defineHiddenClass(generated, true, MethodHandles.Lookup.ClassOption.NESTMATE)
                .lookupClass();
        return hidden.getDeclaredMethods()[0];
    }

    /** Copies only the structurally verified native operation; no licensed bytecode leaves process memory. */
    static byte[] generate(final byte[] source) throws NoSuchMethodException {
        if (source == null || source.length < MIN_CLASS_FILE_BYTES) {
            throw new NoSuchMethodException(UNREVIEWED_SHAPE);
        }
        final ClassWriter writer = AdapterBytecode.newMaxsWriter();
        final int[] matches = new int[4];
        final boolean[] ownerMatched = new boolean[1];
        final ClassVisitor visitor = new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(
                    final int version,
                    final int access,
                    final String name,
                    final String signature,
                    final String superName,
                    final String[] interfaces) {
                ownerMatched[0] = OWNER.equals(name);
                writer.visit(version, Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, GENERATED_OWNER, null, BASE_TYPE, null);
            }

            @Override
            public MethodVisitor visitMethod(
                    final int access,
                    final String name,
                    final String descriptor,
                    final String signature,
                    final String[] exceptions) {
                if (WARNING.equals(name) && CHECK_DESCRIPTOR.equals(descriptor)) {
                    matches[2]++;
                    return null;
                }
                if (VALIDATE.equals(name) && VALIDATE_DESCRIPTOR.equals(descriptor)) {
                    matches[3]++;
                    return null;
                }
                if (!NATIVE_APPLY.equals(name)
                        || !APPLY_DESCRIPTOR.equals(descriptor)
                        || (access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) != 0) {
                    return null;
                }
                matches[0]++;
                return new MethodVisitor(
                        Opcodes.ASM9,
                        writer.visitMethod(
                                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, APPLY, STATIC_DESCRIPTOR, null, exceptions)) {
                    @Override
                    public void visitMethodInsn(
                            final int opcode,
                            final String owner,
                            final String method,
                            final String descriptor,
                            final boolean isInterface) {
                        if (OWNER.equals(owner)
                                && WARNING.equals(method)
                                && CHECK_DESCRIPTOR.equals(descriptor)
                                && (opcode == Opcodes.INVOKEVIRTUAL || opcode == Opcodes.INVOKESPECIAL)) {
                            matches[1]++;
                            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, OWNER, VALIDATE, VALIDATE_DESCRIPTOR, false);
                            final Label valid = new Label();
                            super.visitJumpInsn(Opcodes.IFNE, valid);
                            super.visitTypeInsn(Opcodes.NEW, EXCEPTION_TYPE);
                            super.visitInsn(Opcodes.DUP);
                            super.visitLdcInsn(INVALID_TOPOLOGY);
                            super.visitMethodInsn(
                                    Opcodes.INVOKESPECIAL, EXCEPTION_TYPE, CONSTRUCTOR, EXCEPTION_DESCRIPTOR, false);
                            super.visitInsn(Opcodes.ATHROW);
                            super.visitLabel(valid);
                            super.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
                        } else {
                            final int invocation = OWNER.equals(owner) && opcode == Opcodes.INVOKESPECIAL
                                    ? Opcodes.INVOKEVIRTUAL
                                    : opcode;
                            super.visitMethodInsn(invocation, owner, method, descriptor, isInterface);
                        }
                    }
                };
            }
        };
        try {
            AdapterBytecode.newClassReader(source).accept(visitor, 0);
        } catch (IllegalArgumentException | IndexOutOfBoundsException malformed) {
            throw new NoSuchMethodException(UNREVIEWED_SHAPE);
        }
        writer.visitEnd();
        if (!ownerMatched[0]
                || matches[0] != EXPECTED_APPLY_METHODS
                || matches[1] != EXPECTED_WARNING_CALLS
                || matches[2] != EXPECTED_CHECK_METHODS
                || matches[3] != EXPECTED_VALIDATE_METHODS) {
            throw new NoSuchMethodException(UNREVIEWED_SHAPE);
        }
        return writer.toByteArray();
    }
}
