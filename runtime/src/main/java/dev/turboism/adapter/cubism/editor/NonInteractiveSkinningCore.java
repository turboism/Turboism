package dev.turboism.adapter.cubism.editor;

import dev.turboism.core.io.Sha256;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Keeps native topology failures recoverable without opening the native warning dialog. */
final class NonInteractiveSkinningCore {
    static final String OWNER = "com/live2d/cubism/doc/model/affecter/glue/a/b";
    static final String APPLY_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/CModel;"
            + "Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMesh;Ljava/util/List;"
            + "Lcom/live2d/cubism/doc/model/affecter/glue/a/a;Lcom/live2d/undo/GroupUndo;)V";
    private static final String CHECK_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)V";
    private static final String VALIDATE_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)Z";
    private static final String STATIC_DESCRIPTOR = "(L" + OWNER + ";" + APPLY_DESCRIPTOR.substring(1);
    private static final String GENERATED_OWNER = "com/live2d/cubism/doc/model/affecter/glue/a/TurboismSkinningCore";
    private static final String NATIVE_APPLY = "a";
    private static final String WARNING = "b";
    private static final String VALIDATE = "c";
    private static final String APPLY = "apply";
    private static final String RESOURCE_SUFFIX = ".class";
    private static final String BASE_TYPE = "java/lang/Object";
    private static final String EXCEPTION_TYPE = "java/lang/IllegalStateException";
    private static final String CONSTRUCTOR = "<init>";
    private static final String EXCEPTION_DESCRIPTOR = "(Ljava/lang/String;)V";
    private static final String INVALID_TOPOLOGY = "Native Skinning topology validation failed";
    private static final String UNREVIEWED_SHAPE = "The native Skinning warning boundary has an unsupported shape";
    private static final String LOOKUP_OWNER = "com/live2d/cubism/doc/model/affecter/glue/a/TurboismSkinningLookup";
    private static final String LOOKUP = "lookup";
    private static final String METHOD_HANDLES = "java/lang/invoke/MethodHandles";
    private static final String LOOKUP_DESCRIPTOR = "()Ljava/lang/invoke/MethodHandles$Lookup;";
    private static final int EXPECTED_APPLY_METHODS = 1;
    private static final int EXPECTED_WARNING_CALLS = 1;
    private static final Set<String> REVIEWED_CLASS_DIGESTS = Set.of(
            "66f2ab51297bcaa0974e67c29e2b62cd098ed56b605df97099ee4872cba8cd0a",
            "8826265e6daf6a8bfc80f614be1ec4d9c849e598484cf0aa55be4b9bad6c3a72",
            "727366f48caf66024d7dc71bd5aee6ef3f4bee31e6b65c4d2a1ba0060425735f",
            "0c864b1efe15a726fbc0dc9c7eaa45fec9c5f32048dacc358715a309232db6dd",
            "cdd23f900751ea2c7e4884189b6c73bfdb4d7d182158985f9846435ef3abb20a");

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
            final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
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

    /** Copies only the audited native operation; no licensed bytecode leaves process memory. */
    static byte[] generate(final byte[] source) throws NoSuchMethodException {
        if (!REVIEWED_CLASS_DIGESTS.contains(Sha256.hex(source))) {
            throw new NoSuchMethodException(UNREVIEWED_SHAPE);
        }
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        final int[] matches = new int[2];
        final ClassVisitor visitor = new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(
                    final int version,
                    final int access,
                    final String name,
                    final String signature,
                    final String superName,
                    final String[] interfaces) {
                writer.visit(version, Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, GENERATED_OWNER, null, BASE_TYPE, null);
            }

            @Override
            public MethodVisitor visitMethod(
                    final int access,
                    final String name,
                    final String descriptor,
                    final String signature,
                    final String[] exceptions) {
                if (!NATIVE_APPLY.equals(name) || !APPLY_DESCRIPTOR.equals(descriptor)) return null;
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
                        if (OWNER.equals(owner) && WARNING.equals(method) && CHECK_DESCRIPTOR.equals(descriptor)) {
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
        new ClassReader(source).accept(visitor, 0);
        writer.visitEnd();
        if (matches[0] != EXPECTED_APPLY_METHODS || matches[1] != EXPECTED_WARNING_CALLS) {
            throw new NoSuchMethodException(UNREVIEWED_SHAPE);
        }
        return writer.toByteArray();
    }
}
