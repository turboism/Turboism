package dev.turboism.core.reflect;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.invoke.MethodHandle;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class ReflectHandlesTest {

    private static class ParentFixture {
        @SuppressWarnings("unused")
        private String inheritedSecret = "parent-value";
    }

    private static final class ChildFixture extends ParentFixture {
        @SuppressWarnings("unused")
        private static final String STATIC_IGNORED = "static";

        @SuppressWarnings("unused")
        private String ownSecret = "child-value";

        @SuppressWarnings("unused")
        private int count = 7;

        @SuppressWarnings("unused")
        private String privateHelper(final String suffix) {
            return ownSecret + ":" + suffix;
        }
    }

    @Test
    void cachesMethodHandlesConstructorsFieldsAndClassesAcrossMultipleHostLoaders() throws Exception {
        final byte[] hostBytes = emitStubHostClass();
        final IsolatedLoader loaderA = new IsolatedLoader(hostBytes);
        final IsolatedLoader loaderB = new IsolatedLoader(hostBytes);

        final HostClassCache cacheA = new HostClassCache(loaderA);
        final HostClassCache cacheB = new HostClassCache(loaderB);

        final Class<?> classA = cacheA.load("fixture.StubHost");
        final Class<?> classB = cacheB.load("fixture.StubHost");
        assertNotSame(classA, classB);
        assertSame(classA, cacheA.load("fixture.StubHost"));
        assertTrue(cacheA.optionalLoad("fixture.DoesNotExist", false).isEmpty());
        assertTrue(cacheA.optionalLoad("fixture.DoesNotExist", false).isEmpty());
        assertThrows(ClassNotFoundException.class, () -> cacheA.load("fixture.DoesNotExist"));

        final MethodHandle ctorA = ReflectHandles.constructor(classA, float.class, float.class);
        final MethodHandle ctorB = ReflectHandles.constructor(classB, float.class, float.class);
        assertSame(ctorA, ReflectHandles.constructor(classA, float.class, float.class));
        assertNotSame(ctorA, ctorB);
        assertTrue(ReflectHandles.optionalConstructor(classA, String.class).isEmpty());

        final Object instA = ReflectHandles.invokeFloat2(ctorA, 1.5f, 2.5f);
        final Object instB = ReflectHandles.invokeFloat2(ctorB, 3.0f, 4.0f);

        final MethodHandle sumA = ReflectHandles.method(classA, "sum");
        final MethodHandle sumB = ReflectHandles.method(classB, "sum");
        assertSame(sumA, ReflectHandles.method(classA, "sum"));
        assertNotSame(sumA, sumB);
        assertEquals(4.0f, (Float) ReflectHandles.invoke1(sumA, instA));
        assertEquals(7.0f, (Float) ReflectHandles.invoke1(sumB, instB));
        assertTrue(ReflectHandles.optionalMethod(classA, "doesNotExist").isEmpty());
        assertTrue(ReflectHandles.optionalMethod(classA, "doesNotExist").isEmpty());

        final MethodHandle staticFieldA = ReflectHandles.staticFieldGetter(classA, "TAG");
        assertSame(staticFieldA, ReflectHandles.staticFieldGetter(classA, "TAG"));
        assertEquals("stub-host", ReflectHandles.invoke0(staticFieldA));
        assertTrue(ReflectHandles.optionalStaticFieldGetter(classA, "MISSING").isEmpty());

        final Optional<MethodHandle> zeroArgA =
                ReflectHandles.declaredZeroArgByReturnTypeName(classA, "java.lang.String");
        assertTrue(zeroArgA.isPresent());
        assertEquals("label", ReflectHandles.invoke1(zeroArgA.get(), instA));
        assertTrue(ReflectHandles.declaredZeroArgByReturnTypeName(classA, "java.lang.Integer")
                .isEmpty());

        final Optional<MethodHandle> byArityA = ReflectHandles.publicMethodByNameAndArity(classA, "scale", 1);
        assertTrue(byArityA.isPresent());
        assertEquals(8.0f, (Float) ReflectHandles.invoke2(byArityA.get(), instA, 2.0f));
        assertTrue(
                ReflectHandles.publicMethodByNameAndArity(classA, "missing", 1).isEmpty());
    }

    @Test
    void cachesDeclaredMethodsAndInheritedFieldGettersAndSetters() throws Exception {
        final ChildFixture fixture = new ChildFixture();

        final MethodHandle helper = ReflectHandles.declaredMethod(ChildFixture.class, "privateHelper", String.class);
        assertSame(helper, ReflectHandles.declaredMethod(ChildFixture.class, "privateHelper", String.class));
        assertEquals("child-value:ok", ReflectHandles.invoke2(helper, fixture, "ok"));
        assertTrue(ReflectHandles.optionalDeclaredMethod(ChildFixture.class, "missing")
                .isEmpty());

        final MethodHandle inheritedGetter = ReflectHandles.fieldGetter(ChildFixture.class, "inheritedSecret");
        final MethodHandle inheritedSetter = ReflectHandles.fieldSetter(ChildFixture.class, "inheritedSecret");
        assertSame(inheritedGetter, ReflectHandles.fieldGetter(ChildFixture.class, "inheritedSecret"));
        assertEquals("parent-value", ReflectHandles.invoke1(inheritedGetter, fixture));
        ReflectHandles.invoke2(inheritedSetter, fixture, "updated-parent");
        assertEquals("updated-parent", ReflectHandles.invoke1(inheritedGetter, fixture));
        assertTrue(
                ReflectHandles.optionalFieldGetter(ChildFixture.class, "absent").isEmpty());
        assertTrue(
                ReflectHandles.optionalFieldSetter(ChildFixture.class, "absent").isEmpty());

        final List<MethodHandle> instanceGetters = ReflectHandles.declaredInstanceFieldGetters(ChildFixture.class);
        assertSame(instanceGetters, ReflectHandles.declaredInstanceFieldGetters(ChildFixture.class));
        assertEquals(2, instanceGetters.size());
        final List<Object> values = new ArrayList<>();
        for (final MethodHandle getter : instanceGetters) {
            values.add(ReflectHandles.invoke1(getter, fixture));
        }
        assertTrue(values.contains("child-value"));
        assertTrue(values.contains(7));
    }

    @Test
    void concurrentLookupsReturnCanonicalHandlesAndNegativeResults() throws Exception {
        final byte[] hostBytes = emitStubHostClass();
        final IsolatedLoader loader = new IsolatedLoader(hostBytes);
        final HostClassCache classCache = new HostClassCache(loader);
        final Class<?> hostClass = classCache.load("fixture.StubHost");

        final int threads = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            final List<Callable<MethodHandle>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                tasks.add(() -> {
                    assertTrue(ReflectHandles.optionalMethod(hostClass, "absentMethod")
                            .isEmpty());
                    assertSame(hostClass, classCache.load("fixture.StubHost"));
                    return ReflectHandles.method(hostClass, "sum");
                });
            }
            final List<Future<MethodHandle>> futures = pool.invokeAll(tasks);
            final MethodHandle first = futures.get(0).get();
            for (final Future<MethodHandle> future : futures) {
                assertSame(first, future.get());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void classValueCacheDoesNotRetainUnloadedClassLoader() throws Exception {
        final byte[] hostBytes = emitStubHostClass();
        WeakReference<ClassLoader> loaderRef = loadAndWarmCache(hostBytes);

        for (int attempt = 0; attempt < 20 && loaderRef.get() != null; attempt++) {
            System.gc();
            System.runFinalization();
        }
        assertNull(loaderRef.get(), "ReflectHandles ClassValue cache must not retain unloaded ClassLoader");
    }

    private static WeakReference<ClassLoader> loadAndWarmCache(final byte[] hostBytes) throws Exception {
        IsolatedLoader loader = new IsolatedLoader(hostBytes);
        final Class<?> stubClass = new HostClassCache(loader).load("fixture.StubHost");
        assertNotNull(ReflectHandles.method(stubClass, "sum"));
        assertTrue(ReflectHandles.optionalMethod(stubClass, "absent").isEmpty());
        return new WeakReference<>(loader);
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
            super(ReflectHandlesTest.class.getClassLoader());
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
