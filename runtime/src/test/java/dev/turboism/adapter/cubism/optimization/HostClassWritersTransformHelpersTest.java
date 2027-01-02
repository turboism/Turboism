package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.weaving.HostClassWriters;
import dev.turboism.adapter.cubism.weaving.ModuleClassFileTransformer;
import dev.turboism.adapter.cubism.weaving.TransformOutcome;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.security.ProtectionDomain;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class HostClassWritersTransformHelpersTest {

    private enum SampleOutcome {
        NONE,
        PATCHED,
        REJECTED
    }

    @Test
    void matchesExactTargetRequiresOwnerLoaderIdentityAndNonNullBuffer() throws Exception {
        final byte[] bytes = {1, 2, 3};
        try (URLClassLoader expected = new URLClassLoader(new URL[0], null);
                URLClassLoader other = new URLClassLoader(new URL[0], null)) {
            assertTrue(HostClassWriters.matchesExactTarget(
                    "com/example/Foo", "com/example/Foo", expected, expected, bytes));
            assertFalse(HostClassWriters.matchesExactTarget(
                    "com/example/Foo", "com/example/Bar", expected, expected, bytes));
            assertFalse(HostClassWriters.matchesExactTarget("com/example/Foo", null, expected, expected, bytes));
            assertFalse(
                    HostClassWriters.matchesExactTarget("com/example/Foo", "com/example/Foo", expected, other, bytes));
            assertFalse(HostClassWriters.matchesExactTarget("com/example/Foo", "com/example/Foo", null, null, bytes));
            assertFalse(HostClassWriters.matchesExactTarget(
                    "com/example/Foo", "com/example/Foo", expected, expected, null));
        }
    }

    @Test
    void matchesOptionalLoaderTargetAcceptsAnyLoaderWhenExpectedIsNull() throws Exception {
        final byte[] bytes = {1, 2, 3};
        try (URLClassLoader loaderA = new URLClassLoader(new URL[0], null);
                URLClassLoader loaderB = new URLClassLoader(new URL[0], null)) {
            assertTrue(HostClassWriters.matchesOptionalLoaderTarget(
                    "com/example/Foo", "com/example/Foo", null, loaderA, bytes));
            assertTrue(HostClassWriters.matchesOptionalLoaderTarget(
                    "com/example/Foo", "com/example/Foo", null, null, bytes));
            assertTrue(HostClassWriters.matchesOptionalLoaderTarget(
                    "com/example/Foo", "com/example/Foo", loaderA, loaderA, bytes));
            assertFalse(HostClassWriters.matchesOptionalLoaderTarget(
                    "com/example/Foo", "com/example/Foo", loaderA, loaderB, bytes));
            assertFalse(HostClassWriters.matchesOptionalLoaderTarget(
                    "com/example/Foo", "com/example/Bar", null, loaderA, bytes));
            assertFalse(HostClassWriters.matchesOptionalLoaderTarget(
                    "com/example/Foo", "com/example/Foo", null, loaderA, null));
        }
    }

    @Test
    void rewriteMethodRewritesMatchingSelectorAndFailsClosedWhenUnmatched() {
        final byte[] sampleClass = buildSampleClass("com/example/Sample");
        final boolean[] matched = {false};

        final byte[] rewritten = HostClassWriters.rewriteMethod(
                sampleClass,
                getClass().getClassLoader(),
                "target",
                "()I",
                delegate -> {
                    matched[0] = true;
                    return new MethodVisitor(Opcodes.ASM9, delegate) {};
                },
                () -> matched[0]);
        assertTrue(matched[0]);
        assertNotNull(rewritten);

        final boolean[] unmatched = {false};
        final byte[] skipped = HostClassWriters.rewriteMethod(
                sampleClass,
                getClass().getClassLoader(),
                "missing",
                "()I",
                delegate -> {
                    unmatched[0] = true;
                    return delegate;
                },
                () -> unmatched[0]);
        assertFalse(unmatched[0]);
        assertNull(skipped);
    }

    @Test
    void rewriteClassSupportsExistingClassReaderAndFailsClosedWhenPredicateIsFalse() {
        final byte[] sampleClass = buildSampleClass("com/example/ReaderSample");
        final ClassReader reader = HostClassWriters.newClassReader(sampleClass);
        final AtomicBoolean visited = new AtomicBoolean(false);

        final byte[] rewritten = HostClassWriters.rewriteClass(
                reader,
                getClass().getClassLoader(),
                writer -> new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public void visitEnd() {
                        visited.set(true);
                        super.visitEnd();
                    }
                },
                visited::get);
        assertTrue(visited.get());
        assertNotNull(rewritten);

        final byte[] suppressed = HostClassWriters.rewriteClass(
                sampleClass,
                getClass().getClassLoader(),
                writer -> new ClassVisitor(Opcodes.ASM9, writer) {},
                () -> false);
        assertNull(suppressed);
    }

    @Test
    void transformOutcomeTracksStateDiagnosticsAndCompareAndSet() {
        final TransformOutcome<SampleOutcome> tracker = new TransformOutcome<>(SampleOutcome.NONE);
        assertEquals(SampleOutcome.NONE, tracker.outcome());
        assertEquals("", tracker.diagnostic());

        tracker.setDiagnosticIfEmpty("first");
        assertEquals("first", tracker.diagnostic());
        tracker.setDiagnosticIfEmpty("second");
        assertEquals("first", tracker.diagnostic());

        tracker.record(SampleOutcome.REJECTED, null);
        assertEquals(SampleOutcome.REJECTED, tracker.outcome());
        assertEquals("", tracker.diagnostic());

        assertFalse(tracker.compareAndSet(SampleOutcome.NONE, SampleOutcome.PATCHED));
        assertTrue(tracker.compareAndSet(SampleOutcome.REJECTED, SampleOutcome.PATCHED));
        assertEquals(SampleOutcome.PATCHED, tracker.outcome());

        assertThrows(NullPointerException.class, () -> new TransformOutcome<SampleOutcome>(null));
        assertThrows(NullPointerException.class, () -> tracker.set(null));
    }

    @Test
    void moduleClassFileTransformerForwardsFiveArgTransformWithNullModule() {
        final AtomicReference<Module> seenModule =
                new AtomicReference<>(getClass().getModule());
        final byte[] expected = {42};
        final ModuleClassFileTransformer transformer = (module, loader, className, redefined, domain, buffer) -> {
            seenModule.set(module);
            assertEquals("com/example/Forward", className);
            assertArrayEquals(expected, buffer);
            return expected;
        };

        final byte[] result = transformer.transform(
                getClass().getClassLoader(), "com/example/Forward", null, (ProtectionDomain) null, expected);
        assertNull(seenModule.get());
        assertArrayEquals(expected, result);
    }

    @Test
    void resourceFrameWriterCachesPerLoaderSupernamesMissingResourcesAndIsolatesLoaders() {
        final byte[] base = buildClassWithSuper("com/example/Base", "java/lang/Object");
        final byte[] left = buildClassWithSuper("com/example/Left", "com/example/Base");
        final byte[] right = buildClassWithSuper("com/example/Right", "com/example/Base");
        final byte[] otherLeft = buildClassWithSuper("com/example/Left", "java/lang/Object");

        final CountingResourceLoader loaderA = new CountingResourceLoader(Map.of(
                "com/example/Base.class", base,
                "com/example/Left.class", left,
                "com/example/Right.class", right));
        final CountingResourceLoader loaderB = new CountingResourceLoader(Map.of(
                "com/example/Left.class", otherLeft,
                "com/example/Right.class", right));

        final String mergedA1 = computeMergedType(loaderA, left, "com/example/Left", "com/example/Right");
        final String mergedA2 = computeMergedType(loaderA, left, "com/example/Left", "com/example/Right");
        final String mergedA3 = computeMergedType(loaderA, left, "com/example/Right", "com/example/Left");
        assertEquals("com/example/Base", mergedA1);
        assertEquals("com/example/Base", mergedA2);
        assertEquals("com/example/Base", mergedA3);
        assertEquals(1, loaderA.readsOf("com/example/Left.class"));
        assertEquals(1, loaderA.readsOf("com/example/Right.class"));
        assertEquals(1, loaderA.readsOf("com/example/Base.class"));

        // Missing resources are cached and degrade cleanly to java/lang/Object without re-reading.
        assertEquals("java/lang/Object", computeMergedType(loaderA, left, "com/example/MissingA", "com/example/Left"));
        assertEquals("java/lang/Object", computeMergedType(loaderA, left, "com/example/MissingA", "com/example/Left"));
        assertEquals(1, loaderA.readsOf("com/example/MissingA.class"));

        // Distinct ClassLoaders do not collide even for identical internal class names.
        assertEquals(
                "java/lang/Object", computeMergedType(loaderB, otherLeft, "com/example/Left", "com/example/Right"));
        assertEquals(1, loaderB.readsOf("com/example/Left.class"));
    }

    @Test
    void newDefinitionFrameWriterResolvesCommonSuperclassAndInterfaceMerges() {
        final Map<String, byte[]> definitions = Map.of(
                "com/example/Iface",
                buildType(
                        "com/example/Iface",
                        "java/lang/Object",
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT),
                "com/example/OtherIface",
                buildType(
                        "com/example/OtherIface",
                        "java/lang/Object",
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT),
                "com/example/Base",
                buildType("com/example/Base", "java/lang/Object", Opcodes.ACC_PUBLIC, "com/example/Iface"),
                "com/example/SubA",
                buildType("com/example/SubA", "com/example/Base", Opcodes.ACC_PUBLIC),
                "com/example/SubB",
                buildType("com/example/SubB", "com/example/Base", Opcodes.ACC_PUBLIC),
                "com/example/Unrelated",
                buildType("com/example/Unrelated", "java/lang/Object", Opcodes.ACC_PUBLIC));

        assertEquals(
                "com/example/Base", computeMergedFrameType("com/example/SubA", "com/example/SubB", definitions::get));
        assertEquals(
                "com/example/Base", computeMergedFrameType("com/example/Base", "com/example/SubA", definitions::get));
        assertEquals(
                "com/example/Iface", computeMergedFrameType("com/example/Iface", "com/example/SubA", definitions::get));
        assertEquals(
                "java/lang/Object",
                computeMergedFrameType("com/example/Iface", "com/example/OtherIface", definitions::get));
        assertEquals(
                "java/lang/Object",
                computeMergedFrameType("com/example/SubA", "com/example/Unrelated", definitions::get));
    }

    @Test
    void newDefinitionFrameWriterFailsClosedOnArraysMissingDefinitionsAndNameMismatches() throws Exception {
        assertThrows(NullPointerException.class, () -> HostClassWriters.newDefinitionFrameWriter(null, null));

        final ClassWriter writer = HostClassWriters.newDefinitionFrameWriter(null, name -> null);
        final Method commonSuper =
                ClassWriter.class.getDeclaredMethod("getCommonSuperClass", String.class, String.class);
        commonSuper.setAccessible(true);
        final InvocationTargetException arrayInvocation = assertThrows(
                InvocationTargetException.class,
                () -> commonSuper.invoke(writer, "[Ljava/lang/String;", "java/lang/String"));
        assertTrue(arrayInvocation.getCause() instanceof IllegalArgumentException);
        assertTrue(
                arrayInvocation.getCause().getMessage().contains("unreviewed array merge"),
                arrayInvocation.getCause().getMessage());

        final IllegalArgumentException missingFailure = assertThrows(
                IllegalArgumentException.class,
                () -> computeMergedFrameType("com/example/MissingA", "com/example/MissingB", name -> null));
        assertTrue(missingFailure.getMessage().contains("unresolved hierarchy bytes"), missingFailure.getMessage());

        final byte[] wrongNameBytes = buildType("com/example/Actual", "java/lang/Object", Opcodes.ACC_PUBLIC);
        final IllegalArgumentException mismatchFailure = assertThrows(
                IllegalArgumentException.class,
                () -> computeMergedFrameType("com/example/ExpectedA", "com/example/ExpectedB", name -> wrongNameBytes));
        assertTrue(mismatchFailure.getMessage().contains("hierarchy name mismatch"), mismatchFailure.getMessage());
    }

    private static String computeMergedType(
            final ClassLoader loader, final byte[] seedClass, final String typeA, final String typeB) {
        final ClassWriter writer =
                HostClassWriters.newResourceFrameWriter(HostClassWriters.newClassReader(seedClass), loader);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/example/MergeHost", null, "java/lang/Object", null);
        final MethodVisitor mv = writer.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "merge",
                "(ZL" + typeA + ";L" + typeB + ";)Ljava/lang/Object;",
                null,
                null);
        final Label elseLabel = new Label();
        final Label joinLabel = new Label();
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ILOAD, 0);
        mv.visitJumpInsn(Opcodes.IFEQ, elseLabel);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitJumpInsn(Opcodes.GOTO, joinLabel);
        mv.visitLabel(elseLabel);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitLabel(joinLabel);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();

        final AtomicReference<String> merged = new AtomicReference<>();
        new ClassReader(writer.toByteArray())
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitFrame(
                                            final int type,
                                            final int numLocal,
                                            final Object[] local,
                                            final int numStack,
                                            final Object[] stack) {
                                        if (numStack == 1 && stack[0] instanceof String s) {
                                            merged.set(s);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return merged.get();
    }

    private static String computeMergedFrameType(
            final String firstInternalName,
            final String secondInternalName,
            final Function<String, byte[]> definitions) {
        final String firstDesc = firstInternalName.startsWith("[") ? firstInternalName : "L" + firstInternalName + ";";
        final String secondDesc =
                secondInternalName.startsWith("[") ? secondInternalName : "L" + secondInternalName + ";";
        final ClassWriter writer = HostClassWriters.newDefinitionFrameWriter(null, definitions);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/example/MergeHost", null, "java/lang/Object", null);
        final MethodVisitor mv = writer.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "merge",
                "(Z" + firstDesc + secondDesc + ")Ljava/lang/Object;",
                null,
                null);
        final Label elseBranch = new Label();
        final Label mergeLabel = new Label();
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ILOAD, 0);
        mv.visitJumpInsn(Opcodes.IFEQ, elseBranch);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitJumpInsn(Opcodes.GOTO, mergeLabel);
        mv.visitLabel(elseBranch);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitLabel(mergeLabel);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();

        final AtomicReference<String> mergedType = new AtomicReference<>();
        new ClassReader(writer.toByteArray())
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitFrame(
                                            final int type,
                                            final int numLocal,
                                            final Object[] local,
                                            final int numStack,
                                            final Object[] stack) {
                                        if (numStack == 1 && stack[0] instanceof String stackType) {
                                            mergedType.set(stackType);
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.EXPAND_FRAMES);
        assertNotNull(mergedType.get());
        return mergedType.get();
    }

    private static byte[] buildClassWithSuper(final String internalName, final String superName) {
        return buildType(internalName, superName, Opcodes.ACC_PUBLIC);
    }

    private static byte[] buildType(
            final String internalName, final String superName, final int access, final String... interfaces) {
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, access, internalName, null, superName, interfaces);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static final class CountingResourceLoader extends ClassLoader {
        private final Map<String, byte[]> resources;
        private final Map<String, AtomicInteger> reads = new ConcurrentHashMap<>();

        private CountingResourceLoader(final Map<String, byte[]> resources) {
            super(null);
            this.resources = resources;
        }

        @Override
        public InputStream getResourceAsStream(final String name) {
            reads.computeIfAbsent(name, ignored -> new AtomicInteger()).incrementAndGet();
            final byte[] bytes = resources.get(name);
            return bytes == null ? null : new ByteArrayInputStream(bytes);
        }

        int readsOf(final String resourceName) {
            final AtomicInteger count = reads.get(resourceName);
            return count == null ? 0 : count.get();
        }
    }

    private static byte[] buildSampleClass(final String internalName) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor method =
                writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "target", "()I", null, null);
        method.visitCode();
        method.visitInsn(Opcodes.ICONST_1);
        method.visitInsn(Opcodes.IRETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }
}
