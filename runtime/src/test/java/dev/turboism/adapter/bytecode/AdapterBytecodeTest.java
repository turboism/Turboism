package dev.turboism.adapter.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class AdapterBytecodeTest {

    private static final int JDK_25_MAJOR_VERSION = 69;

    @Test
    void newClassReaderNormalizesJava25WithoutMutatingCallerBuffer() {
        final byte[] java25 = buildSampleClass("com/example/Java25Read", JDK_25_MAJOR_VERSION);
        assertEquals(JDK_25_MAJOR_VERSION, majorVersionOf(java25));

        final ClassReader reader = AdapterBytecode.newClassReader(java25);
        assertEquals("com/example/Java25Read", reader.getClassName());
        assertEquals(JDK_25_MAJOR_VERSION, majorVersionOf(java25));
    }

    @Test
    void maxsWriterPreservesJava25MajorVersion() {
        final byte[] java25 = buildSampleClass("com/example/Java25Maxs", JDK_25_MAJOR_VERSION);

        final ClassReader reader = AdapterBytecode.newClassReader(java25);
        final ClassWriter withReader = AdapterBytecode.newMaxsWriter(reader);
        reader.accept(AdapterBytecode.preservingClassVersion(java25, withReader), 0);
        assertEquals(JDK_25_MAJOR_VERSION, majorVersionOf(withReader.toByteArray()));

        final ClassWriter fresh = AdapterBytecode.newMaxsWriter();
        reader.accept(AdapterBytecode.preservingClassVersion(java25, fresh), 0);
        assertEquals(JDK_25_MAJOR_VERSION, majorVersionOf(fresh.toByteArray()));
    }

    @Test
    void rawWriterPreservesJava25MajorVersion() {
        final byte[] java25 = buildSampleClass("com/example/Java25Raw", JDK_25_MAJOR_VERSION);

        final ClassReader reader = AdapterBytecode.newClassReader(java25);
        final ClassWriter withReader = AdapterBytecode.newRawWriter(reader);
        reader.accept(AdapterBytecode.preservingClassVersion(java25, withReader), 0);
        assertEquals(JDK_25_MAJOR_VERSION, majorVersionOf(withReader.toByteArray()));

        final ClassWriter fresh = AdapterBytecode.newRawWriter();
        reader.accept(AdapterBytecode.preservingClassVersion(java25, fresh), 0);
        assertEquals(JDK_25_MAJOR_VERSION, majorVersionOf(fresh.toByteArray()));
    }

    @Test
    void rewriteClassAndRewriteMethodPreserveJava25MajorVersion() {
        final byte[] java25 = buildSampleClass("com/example/Java25Rewrite", JDK_25_MAJOR_VERSION);

        final byte[] rewrittenClass = AdapterBytecode.rewriteClass(
                java25, getClass().getClassLoader(), writer -> new ClassVisitor(Opcodes.ASM9, writer) {}, () -> true);
        assertNotNull(rewrittenClass);
        assertEquals(JDK_25_MAJOR_VERSION, majorVersionOf(rewrittenClass));
        assertEquals(
                "com/example/Java25Rewrite",
                AdapterBytecode.newClassReader(rewrittenClass).getClassName());

        final byte[] rewrittenMethod = AdapterBytecode.rewriteMethod(
                java25,
                getClass().getClassLoader(),
                "value",
                "()I",
                delegate -> new MethodVisitor(Opcodes.ASM9, delegate) {},
                () -> true);
        assertNotNull(rewrittenMethod);
        assertEquals(JDK_25_MAJOR_VERSION, majorVersionOf(rewrittenMethod));
        assertEquals(
                "com/example/Java25Rewrite",
                AdapterBytecode.newClassReader(rewrittenMethod).getClassName());
    }

    @Test
    void preservingClassVersionReturnsDelegateDirectlyForJava17AndJava24() {
        final byte[] java17 = buildSampleClass("com/example/Java17", Opcodes.V17);
        final byte[] java24 = buildSampleClass("com/example/Java24", Opcodes.V24);
        final ClassVisitor delegate = new ClassVisitor(Opcodes.ASM9) {};

        assertSame(delegate, AdapterBytecode.preservingClassVersion(java17, delegate));
        assertSame(delegate, AdapterBytecode.preservingClassVersion(java24, delegate));
    }

    private static byte[] buildSampleClass(final String internalName, final int majorVersion) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor method =
                writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "value", "()I", null, null);
        method.visitCode();
        method.visitInsn(Opcodes.ICONST_1);
        method.visitInsn(Opcodes.IRETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        final byte[] bytes = writer.toByteArray();
        bytes[6] = (byte) (majorVersion >>> 8);
        bytes[7] = (byte) majorVersion;
        return bytes;
    }

    private static int majorVersionOf(final byte[] bytes) {
        return ((bytes[6] & 0xFF) << 8) | (bytes[7] & 0xFF);
    }
}
