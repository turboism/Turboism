package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.security.ProtectionDomain;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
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
