package dev.turboism.adapter.cubism.temporarydeform;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class TemporaryDeformHandleCacheTest {

    private static final Pattern RAW_REFLECTION = Pattern.compile(
            "Class\\.forName|\\.getMethod\\(|\\.getDeclaredMethod|\\.getMethods\\(|\\.getField\\(|\\.getConstructor\\(");

    @Test
    void temporaryDeformAdaptersUseNoRawReflectionLookups() throws IOException {
        for (final String file : new String[] {
            "src/main/java/dev/turboism/adapter/cubism/temporarydeform/NativeTemporaryDeformHandlerAdapter.java",
            "src/main/java/dev/turboism/adapter/cubism/temporarydeform/NativeWarpDeformerTargetAdapter.java"
        }) {
            final Path path = Path.of(file);
            assertTrue(Files.isRegularFile(path), "missing adapter file: " + path.toAbsolutePath());
            final String source = Files.readString(path);
            assertFalse(
                    RAW_REFLECTION.matcher(source).find(),
                    () -> "raw reflection lookup found in " + path.getFileName());
        }
    }

    @Test
    void cachesMethodHandlesConstructorsFieldsAndClassesAcrossMultipleHostLoaders() throws Exception {
        final byte[] hostBytes = emitStubHostClass();
        final IsolatedLoader loaderA = new IsolatedLoader(hostBytes);
        final IsolatedLoader loaderB = new IsolatedLoader(hostBytes);

        final TemporaryDeformHandleCache.ClassCache cacheA = new TemporaryDeformHandleCache.ClassCache(loaderA);
        final TemporaryDeformHandleCache.ClassCache cacheB = new TemporaryDeformHandleCache.ClassCache(loaderB);

        final Class<?> classA = cacheA.load("fixture.StubHost");
        final Class<?> classB = cacheB.load("fixture.StubHost");
        assertNotSame(classA, classB);
        assertSame(classA, cacheA.load("fixture.StubHost"));
        assertTrue(cacheA.optionalLoad("fixture.DoesNotExist", false).isEmpty());
        assertTrue(cacheA.optionalLoad("fixture.DoesNotExist", false).isEmpty());

        final MethodHandle ctorA = TemporaryDeformHandleCache.constructor(classA, float.class, float.class);
        final MethodHandle ctorB = TemporaryDeformHandleCache.constructor(classB, float.class, float.class);
        assertSame(ctorA, TemporaryDeformHandleCache.constructor(classA, float.class, float.class));
        assertNotSame(ctorA, ctorB);

        final Object instA = TemporaryDeformHandleCache.invokeFloat2(ctorA, 1.5f, 2.5f);
        final Object instB = TemporaryDeformHandleCache.invokeFloat2(ctorB, 3.0f, 4.0f);

        final MethodHandle sumA = TemporaryDeformHandleCache.method(classA, "sum");
        final MethodHandle sumB = TemporaryDeformHandleCache.method(classB, "sum");
        assertSame(sumA, TemporaryDeformHandleCache.method(classA, "sum"));
        assertNotSame(sumA, sumB);
        assertEquals(4.0f, (Float) TemporaryDeformHandleCache.invoke1(sumA, instA));
        assertEquals(7.0f, (Float) TemporaryDeformHandleCache.invoke1(sumB, instB));

        final MethodHandle staticFieldA = TemporaryDeformHandleCache.staticFieldGetter(classA, "TAG");
        assertSame(staticFieldA, TemporaryDeformHandleCache.staticFieldGetter(classA, "TAG"));
        assertEquals("stub-host", TemporaryDeformHandleCache.invoke0(staticFieldA));

        final Optional<MethodHandle> zeroArgA =
                TemporaryDeformHandleCache.declaredZeroArgByReturnTypeName(classA, "java.lang.String");
        assertTrue(zeroArgA.isPresent());
        assertEquals("label", TemporaryDeformHandleCache.invoke1(zeroArgA.get(), instA));
        assertTrue(TemporaryDeformHandleCache.declaredZeroArgByReturnTypeName(classA, "java.lang.Integer")
                .isEmpty());

        final Optional<MethodHandle> byArityA =
                TemporaryDeformHandleCache.publicMethodByNameAndArity(classA, "scale", 1);
        assertTrue(byArityA.isPresent());
        assertEquals(8.0f, (Float) TemporaryDeformHandleCache.invoke2(byArityA.get(), instA, 2.0f));
        assertTrue(TemporaryDeformHandleCache.publicMethodByNameAndArity(classA, "missing", 1)
                .isEmpty());
    }

    private static byte[] emitStubHostClass() {
        final ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        w.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/StubHost", null, "java/lang/Object", null);
        w.visitField(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                        "TAG",
                        "Ljava/lang/String;",
                        null,
                        "stub-host")
                .visitEnd();
        w.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "x", "F", null, null)
                .visitEnd();
        w.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "y", "F", null, null)
                .visitEnd();

        final MethodVisitor ctor = w.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitVarInsn(Opcodes.FLOAD, 1);
        ctor.visitFieldInsn(Opcodes.PUTFIELD, "fixture/StubHost", "x", "F");
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitVarInsn(Opcodes.FLOAD, 2);
        ctor.visitFieldInsn(Opcodes.PUTFIELD, "fixture/StubHost", "y", "F");
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor sum = w.visitMethod(Opcodes.ACC_PUBLIC, "sum", "()F", null, null);
        sum.visitCode();
        sum.visitVarInsn(Opcodes.ALOAD, 0);
        sum.visitFieldInsn(Opcodes.GETFIELD, "fixture/StubHost", "x", "F");
        sum.visitVarInsn(Opcodes.ALOAD, 0);
        sum.visitFieldInsn(Opcodes.GETFIELD, "fixture/StubHost", "y", "F");
        sum.visitInsn(Opcodes.FADD);
        sum.visitInsn(Opcodes.FRETURN);
        sum.visitMaxs(0, 0);
        sum.visitEnd();

        final MethodVisitor label = w.visitMethod(Opcodes.ACC_PUBLIC, "label", "()Ljava/lang/String;", null, null);
        label.visitCode();
        label.visitLdcInsn("label");
        label.visitInsn(Opcodes.ARETURN);
        label.visitMaxs(0, 0);
        label.visitEnd();

        final MethodVisitor scale = w.visitMethod(Opcodes.ACC_PUBLIC, "scale", "(F)F", null, null);
        scale.visitCode();
        scale.visitVarInsn(Opcodes.ALOAD, 0);
        scale.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "fixture/StubHost", "sum", "()F", false);
        scale.visitVarInsn(Opcodes.FLOAD, 1);
        scale.visitInsn(Opcodes.FMUL);
        scale.visitInsn(Opcodes.FRETURN);
        scale.visitMaxs(0, 0);
        scale.visitEnd();

        w.visitEnd();
        return w.toByteArray();
    }

    private static final class IsolatedLoader extends ClassLoader {
        private final byte[] bytes;

        IsolatedLoader(final byte[] bytes) {
            super(TemporaryDeformHandleCacheTest.class.getClassLoader());
            this.bytes = bytes;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            if ("fixture.StubHost".equals(name)) {
                return defineClass(name, bytes, 0, bytes.length);
            }
            throw new ClassNotFoundException(name);
        }
    }
}
