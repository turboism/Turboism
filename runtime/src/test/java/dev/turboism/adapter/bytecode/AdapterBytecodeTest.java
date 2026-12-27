package dev.turboism.adapter.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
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

    @Test
    void resolvesClassHierarchyWithoutLoadingClasses() {
        final TrackingResourceClassLoader loader = createHierarchyLoader(Opcodes.V17);

        assertEquals("example/Base", AdapterBytecode.commonSuperClass(loader, "example/ChildA", "example/Base"));
        assertEquals("example/Base", AdapterBytecode.commonSuperClass(loader, "example/Base", "example/ChildA"));
        assertEquals("example/Base", AdapterBytecode.commonSuperClass(loader, "example/ChildA", "example/ChildB"));
        assertEquals("example/Base", AdapterBytecode.commonSuperClass(loader, "example/GrandChildA", "example/ChildB"));
        assertEquals(
                "example/ChildA", AdapterBytecode.commonSuperClass(loader, "example/GrandChildA", "example/ChildA"));
        assertEquals(
                "java/lang/Object", AdapterBytecode.commonSuperClass(loader, "example/ChildA", "example/Unrelated"));
        assertEquals(0, loader.loadClassCalls(), "Resource hierarchy resolution must never invoke loadClass");
    }

    @Test
    void resolvesInterfacesAndMultiLevelInterfacesWithoutLoadingClasses() {
        final TrackingResourceClassLoader loader = createHierarchyLoader(Opcodes.V17);

        assertEquals("example/IfaceA", AdapterBytecode.commonSuperClass(loader, "example/IfaceA", "example/ImplA"));
        assertEquals("example/IfaceA", AdapterBytecode.commonSuperClass(loader, "example/ImplA", "example/IfaceA"));
        assertEquals("example/IfaceA", AdapterBytecode.commonSuperClass(loader, "example/IfaceA", "example/SubImplA"));
        assertEquals(
                "example/RootIface", AdapterBytecode.commonSuperClass(loader, "example/RootIface", "example/SubIface"));
        assertEquals(
                "example/RootIface", AdapterBytecode.commonSuperClass(loader, "example/RootIface", "example/DeepImpl"));
        assertEquals(
                "example/RootIface", AdapterBytecode.commonSuperClass(loader, "example/DeepImpl", "example/RootIface"));
        assertEquals(
                "java/lang/Object",
                AdapterBytecode.commonSuperClass(loader, "example/SubIface", "example/SiblingIface"));
        assertEquals(
                "java/lang/Object", AdapterBytecode.commonSuperClass(loader, "example/IfaceA", "example/Unrelated"));
        assertEquals(0, loader.loadClassCalls(), "Interface resolution must never invoke loadClass");
    }

    @Test
    void resolvesArrayTypesWithoutLoadingClasses() {
        final TrackingResourceClassLoader loader = createHierarchyLoader(Opcodes.V17);

        assertEquals("[I", AdapterBytecode.commonSuperClass(loader, "[I", "[I"));
        assertEquals("java/lang/Object", AdapterBytecode.commonSuperClass(loader, "[I", "[J"));
        assertEquals("java/lang/Object", AdapterBytecode.commonSuperClass(loader, "[I", "[Ljava/lang/String;"));
        assertEquals(
                "[Lexample/Base;", AdapterBytecode.commonSuperClass(loader, "[Lexample/ChildA;", "[Lexample/ChildB;"));
        assertEquals(
                "[Lexample/IfaceA;", AdapterBytecode.commonSuperClass(loader, "[Lexample/IfaceA;", "[Lexample/ImplA;"));
        assertEquals("[Ljava/lang/Object;", AdapterBytecode.commonSuperClass(loader, "[[I", "[[J"));
        assertEquals("[Ljava/lang/Object;", AdapterBytecode.commonSuperClass(loader, "[[I", "[Ljava/lang/Object;"));
        assertEquals(
                "[[Lexample/Base;",
                AdapterBytecode.commonSuperClass(loader, "[[Lexample/ChildA;", "[[Lexample/ChildB;"));
        assertEquals("java/lang/Cloneable", AdapterBytecode.commonSuperClass(loader, "[I", "java/lang/Cloneable"));
        assertEquals(
                "java/io/Serializable",
                AdapterBytecode.commonSuperClass(loader, "java/io/Serializable", "[Lexample/ChildA;"));
        assertEquals("java/lang/Object", AdapterBytecode.commonSuperClass(loader, "[I", "java/lang/String"));
        assertEquals(0, loader.loadClassCalls(), "Array resolution must never invoke loadClass");
    }

    @Test
    void resolvesJava25ClassHeadersWithoutLoadingClasses() {
        final TrackingResourceClassLoader loader = createHierarchyLoader(JDK_25_MAJOR_VERSION);

        assertEquals("example/Base", AdapterBytecode.commonSuperClass(loader, "example/ChildA", "example/ChildB"));
        assertEquals(
                "example/RootIface", AdapterBytecode.commonSuperClass(loader, "example/RootIface", "example/DeepImpl"));
        assertEquals(0, loader.loadClassCalls(), "Java 25 header resolution must never invoke loadClass");
    }

    @Test
    void negativeCachesMissingResourcesPerClassLoader() {
        final TrackingResourceClassLoader loader = createHierarchyLoader(Opcodes.V17);

        for (int i = 0; i < 5; i++) {
            assertEquals(
                    "java/lang/Object",
                    AdapterBytecode.commonSuperClass(loader, "example/MissingLeft", "example/MissingRight"));
        }

        assertEquals(0, loader.loadClassCalls());
        assertEquals(
                1,
                loader.resourceReadCalls("example/MissingLeft.class"),
                "Missing left resource must be negatively cached after first miss");
        assertEquals(
                1,
                loader.resourceReadCalls("example/MissingRight.class"),
                "Missing right resource must be negatively cached after first miss");
    }

    @Test
    void defaultFrameWritersComputeVerifiableFramesWithZeroLoadClassCalls() throws Exception {
        final TrackingResourceClassLoader loader = createHierarchyLoader(Opcodes.V17);
        final byte[] subjectBytes = buildBranchingMergeSubject("example/MergeSubject");

        final ClassReader reader = AdapterBytecode.newClassReader(subjectBytes);
        final ClassWriter defaultWriter = AdapterBytecode.newFrameWriter(reader, loader);
        reader.accept(recomputingVisitor(defaultWriter), ClassReader.EXPAND_FRAMES);
        final byte[] defaultOut = defaultWriter.toByteArray();

        final ClassWriter freshWriter = AdapterBytecode.newFrameWriter(loader);
        reader.accept(recomputingVisitor(freshWriter), ClassReader.EXPAND_FRAMES);
        assertNotNull(freshWriter.toByteArray());

        final ClassWriter resourceWriter = AdapterBytecode.newResourceFrameWriter(reader, loader);
        reader.accept(recomputingVisitor(resourceWriter), ClassReader.EXPAND_FRAMES);
        assertNotNull(resourceWriter.toByteArray());

        final byte[] rewrittenClass =
                AdapterBytecode.rewriteClass(subjectBytes, loader, AdapterBytecodeTest::recomputingVisitor, () -> true);
        assertNotNull(rewrittenClass);

        final byte[] rewrittenMethod = AdapterBytecode.rewriteMethod(
                subjectBytes,
                loader,
                "selectBase",
                "(ZLexample/ChildA;Lexample/ChildB;)Lexample/Base;",
                delegate -> new MethodVisitor(Opcodes.ASM9, delegate) {},
                () -> true);
        assertNotNull(rewrittenMethod);

        assertEquals(
                1,
                loader.resourceReadCalls("example/ChildA.class"),
                "Frame computation must read ChildA header from resource once and cache it");
        assertEquals(
                1,
                loader.resourceReadCalls("example/ChildB.class"),
                "Frame computation must read ChildB header from resource once and cache it");
        assertEquals(
                0,
                loader.loadClassCalls(),
                "Default frame writers, rewriteClass, and rewriteMethod must never call ClassLoader.loadClass");

        // Verify the generated bytecode actually passes JVM bytecode verification when defined.
        final Map<String, byte[]> definitions = new HashMap<>(loader.definitions());
        definitions.put("example/MergeSubject", defaultOut);
        final DefiningClassLoader verifierLoader = new DefiningClassLoader(definitions);
        final Class<?> subjectClass = Class.forName("example.MergeSubject", true, verifierLoader);
        final Class<?> baseClass = Class.forName("example.Base", true, verifierLoader);
        final Class<?> childAClass = Class.forName("example.ChildA", true, verifierLoader);
        final Class<?> childBClass = Class.forName("example.ChildB", true, verifierLoader);
        final Object childA = childAClass.getDeclaredConstructor().newInstance();
        final Object childB = childBClass.getDeclaredConstructor().newInstance();
        final Method selectBase = subjectClass.getMethod("selectBase", boolean.class, childAClass, childBClass);
        assertSame(childA, selectBase.invoke(null, true, childA, childB));
        assertSame(childB, selectBase.invoke(null, false, childA, childB));
        assertEquals(baseClass, selectBase.getReturnType());
    }

    private static ClassVisitor recomputingVisitor(final ClassVisitor delegate) {
        return new ClassVisitor(Opcodes.ASM9, delegate) {
            @Override
            public MethodVisitor visitMethod(
                    final int access,
                    final String name,
                    final String descriptor,
                    final String signature,
                    final String[] exceptions) {
                return new MethodVisitor(
                        Opcodes.ASM9, super.visitMethod(access, name, descriptor, signature, exceptions)) {};
            }
        };
    }

    private static TrackingResourceClassLoader createHierarchyLoader(final int majorVersion) {
        final Map<String, byte[]> defs = new HashMap<>();
        defs.put(
                "example/RootIface",
                buildType(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                        "example/RootIface",
                        "java/lang/Object",
                        null,
                        majorVersion));
        defs.put(
                "example/SubIface",
                buildType(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                        "example/SubIface",
                        "java/lang/Object",
                        new String[] {"example/RootIface"},
                        majorVersion));
        defs.put(
                "example/SiblingIface",
                buildType(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                        "example/SiblingIface",
                        "java/lang/Object",
                        new String[] {"example/RootIface"},
                        majorVersion));
        defs.put(
                "example/IfaceA",
                buildType(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                        "example/IfaceA",
                        "java/lang/Object",
                        null,
                        majorVersion));
        defs.put("example/Base", buildType(Opcodes.ACC_PUBLIC, "example/Base", "java/lang/Object", null, majorVersion));
        defs.put("example/ChildA", buildType(Opcodes.ACC_PUBLIC, "example/ChildA", "example/Base", null, majorVersion));
        defs.put("example/ChildB", buildType(Opcodes.ACC_PUBLIC, "example/ChildB", "example/Base", null, majorVersion));
        defs.put(
                "example/GrandChildA",
                buildType(Opcodes.ACC_PUBLIC, "example/GrandChildA", "example/ChildA", null, majorVersion));
        defs.put(
                "example/Unrelated",
                buildType(Opcodes.ACC_PUBLIC, "example/Unrelated", "java/lang/Object", null, majorVersion));
        defs.put(
                "example/ImplA",
                buildType(
                        Opcodes.ACC_PUBLIC,
                        "example/ImplA",
                        "java/lang/Object",
                        new String[] {"example/IfaceA"},
                        majorVersion));
        defs.put(
                "example/SubImplA",
                buildType(Opcodes.ACC_PUBLIC, "example/SubImplA", "example/ImplA", null, majorVersion));
        defs.put(
                "example/DeepImpl",
                buildType(
                        Opcodes.ACC_PUBLIC,
                        "example/DeepImpl",
                        "java/lang/Object",
                        new String[] {"example/SubIface"},
                        majorVersion));
        return new TrackingResourceClassLoader(defs);
    }

    private static byte[] buildType(
            final int access,
            final String internalName,
            final String superName,
            final String[] interfaces,
            final int majorVersion) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, access, internalName, null, superName, interfaces);
        if ((access & Opcodes.ACC_INTERFACE) == 0) {
            final MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
        }
        writer.visitEnd();
        final byte[] bytes = writer.toByteArray();
        bytes[6] = (byte) (majorVersion >>> 8);
        bytes[7] = (byte) majorVersion;
        return bytes;
    }

    private static byte[] buildBranchingMergeSubject(final String internalName) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor selectBase = writer.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "selectBase",
                "(ZLexample/ChildA;Lexample/ChildB;)Lexample/Base;",
                null,
                null);
        selectBase.visitCode();
        final Label useSecond = new Label();
        final Label done = new Label();
        selectBase.visitVarInsn(Opcodes.ILOAD, 0);
        selectBase.visitJumpInsn(Opcodes.IFEQ, useSecond);
        selectBase.visitVarInsn(Opcodes.ALOAD, 1);
        selectBase.visitJumpInsn(Opcodes.GOTO, done);
        selectBase.visitLabel(useSecond);
        selectBase.visitVarInsn(Opcodes.ALOAD, 2);
        selectBase.visitLabel(done);
        selectBase.visitInsn(Opcodes.ARETURN);
        selectBase.visitMaxs(0, 0);
        selectBase.visitEnd();

        final MethodVisitor selectIface = writer.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "selectIface",
                "(ZLexample/ImplA;Lexample/IfaceA;)Lexample/IfaceA;",
                null,
                null);
        selectIface.visitCode();
        final Label useIface = new Label();
        final Label ifaceDone = new Label();
        selectIface.visitVarInsn(Opcodes.ILOAD, 0);
        selectIface.visitJumpInsn(Opcodes.IFEQ, useIface);
        selectIface.visitVarInsn(Opcodes.ALOAD, 1);
        selectIface.visitJumpInsn(Opcodes.GOTO, ifaceDone);
        selectIface.visitLabel(useIface);
        selectIface.visitVarInsn(Opcodes.ALOAD, 2);
        selectIface.visitLabel(ifaceDone);
        selectIface.visitInsn(Opcodes.ARETURN);
        selectIface.visitMaxs(0, 0);
        selectIface.visitEnd();

        writer.visitEnd();
        return writer.toByteArray();
    }

    private static final class TrackingResourceClassLoader extends ClassLoader {
        private final Map<String, byte[]> definitions;
        private final AtomicInteger loadClassCalls = new AtomicInteger();
        private final Map<String, AtomicInteger> resourceReadCounts = new ConcurrentHashMap<>();

        private TrackingResourceClassLoader(final Map<String, byte[]> definitions) {
            super(null);
            this.definitions = Map.copyOf(definitions);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            loadClassCalls.incrementAndGet();
            throw new AssertionError("Unexpected ClassLoader.loadClass call for " + name);
        }

        @Override
        public InputStream getResourceAsStream(final String name) {
            resourceReadCounts
                    .computeIfAbsent(name, ignored -> new AtomicInteger())
                    .incrementAndGet();
            if (name != null && name.endsWith(".class")) {
                final String internalName = name.substring(0, name.length() - ".class".length());
                final byte[] bytes = definitions.get(internalName);
                if (bytes != null) {
                    return new ByteArrayInputStream(bytes);
                }
            }
            return super.getResourceAsStream(name);
        }

        private int loadClassCalls() {
            return loadClassCalls.get();
        }

        private int resourceReadCalls(final String resourceName) {
            final AtomicInteger counter = resourceReadCounts.get(resourceName);
            return counter != null ? counter.get() : 0;
        }

        private Map<String, byte[]> definitions() {
            return definitions;
        }
    }

    private static final class DefiningClassLoader extends ClassLoader {
        private final Map<String, byte[]> definitions;

        private DefiningClassLoader(final Map<String, byte[]> definitions) {
            super(AdapterBytecodeTest.class.getClassLoader());
            this.definitions = definitions;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = definitions.get(name.replace('.', '/'));
            if (bytes != null) {
                return defineClass(name, bytes, 0, bytes.length);
            }
            throw new ClassNotFoundException(name);
        }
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
