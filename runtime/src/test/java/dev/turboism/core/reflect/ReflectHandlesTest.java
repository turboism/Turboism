package dev.turboism.core.reflect;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.invoke.MethodHandle;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class ReflectHandlesTest {

    static class BaseFixture {
        private int inheritedCount = 10;
        private boolean flag;

        private String inheritedSecret(final String suffix) {
            return "base:" + suffix;
        }
    }

    static final class DerivedFixture extends BaseFixture {
        public static final String CONSTANT = "const-val";
        private float value = 2.0f;

        private String ownSecret() {
            return "own";
        }

        public void setValue(final float next) {
            this.value = next;
        }

        public float getValue() {
            return value;
        }

        public String combine(final String a, final float b) {
            return a + ":" + b;
        }

        public String combineBool(final String a, final boolean b) {
            return a + ":" + b;
        }
    }

    static final class PrivateConstructorFixture {
        private final String label;

        private PrivateConstructorFixture() {
            this("empty");
        }

        private PrivateConstructorFixture(final String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    @Test
    void cachesMethodHandlesConstructorsFieldsAndClassesAcrossMultipleHostLoaders() throws Exception {
        final byte[] hostBytes = emitStubHostClass();
        final IsolatedLoader loaderA = new IsolatedLoader(hostBytes);
        final IsolatedLoader loaderB = new IsolatedLoader(hostBytes);

        final HostClassCache cacheA = new HostClassCache(loaderA);
        final HostClassCache cacheB = new HostClassCache(loaderB);

        assertSame(loaderA, cacheA.classLoader());
        final Class<?> classA = cacheA.load("fixture.StubHost");
        final Class<?> classB = cacheB.load("fixture.StubHost");
        assertNotSame(classA, classB);
        assertSame(classA, cacheA.load("fixture.StubHost"));
        assertEquals(1, loaderA.findCalls.get());

        // Negative class caching: missing class is probed once per loader.
        assertTrue(cacheA.optionalLoad("fixture.DoesNotExist", false).isEmpty());
        assertTrue(cacheA.optionalLoad("fixture.DoesNotExist", false).isEmpty());
        assertEquals(2, loaderA.findCalls.get());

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
        assertEquals(8.0f, (Float) ReflectHandles.invokeObjFloat(byArityA.get(), instA, 2.0f));
        assertTrue(
                ReflectHandles.publicMethodByNameAndArity(classA, "missing", 1).isEmpty());
    }

    @Test
    void resolvesDeclaredMethodsAndFieldsAcrossHierarchyWithNegativeCaching() throws Exception {
        final DerivedFixture target = new DerivedFixture();

        final MethodHandle ownMethod = ReflectHandles.declaredMethod(DerivedFixture.class, "ownSecret");
        assertSame(ownMethod, ReflectHandles.declaredMethod(DerivedFixture.class, "ownSecret"));
        assertEquals("own", ReflectHandles.invoke1(ownMethod, target));
        assertTrue(ReflectHandles.optionalDeclaredMethod(DerivedFixture.class, "inheritedSecret", String.class)
                .isEmpty());

        final MethodHandle upMethod =
                ReflectHandles.declaredMethodUp(DerivedFixture.class, "inheritedSecret", String.class);
        assertSame(upMethod, ReflectHandles.declaredMethodUp(DerivedFixture.class, "inheritedSecret", String.class));
        assertEquals("base:ok", ReflectHandles.invoke2(upMethod, target, "ok"));
        assertTrue(ReflectHandles.optionalDeclaredMethodUp(DerivedFixture.class, "noSuchMethod")
                .isEmpty());

        final MethodHandle ownFieldGet = ReflectHandles.declaredFieldGetter(DerivedFixture.class, "value");
        final MethodHandle ownFieldSet = ReflectHandles.declaredFieldSetter(DerivedFixture.class, "value");
        assertEquals(2.0f, (Float) ReflectHandles.invoke1(ownFieldGet, target));
        ReflectHandles.invokeObjFloat(ownFieldSet, target, 9.5f);
        assertEquals(9.5f, (Float) ReflectHandles.invoke1(ownFieldGet, target));
        assertTrue(ReflectHandles.optionalDeclaredFieldGetter(DerivedFixture.class, "inheritedCount")
                .isEmpty());

        final MethodHandle upFieldGet = ReflectHandles.declaredFieldGetterUp(DerivedFixture.class, "inheritedCount");
        final MethodHandle upFieldSet = ReflectHandles.declaredFieldSetterUp(DerivedFixture.class, "inheritedCount");
        assertEquals(10, (Integer) ReflectHandles.invoke1(upFieldGet, target));
        ReflectHandles.invoke2(upFieldSet, target, 42);
        assertEquals(42, (Integer) ReflectHandles.invoke1(upFieldGet, target));

        final MethodHandle flagGet = ReflectHandles.declaredFieldGetterUp(DerivedFixture.class, "flag");
        final MethodHandle flagSet = ReflectHandles.declaredFieldSetterUp(DerivedFixture.class, "flag");
        ReflectHandles.invokeObjBool(flagSet, target, true);
        assertEquals(Boolean.TRUE, ReflectHandles.invoke1(flagGet, target));

        final MethodHandle combine = ReflectHandles.method(DerivedFixture.class, "combine", String.class, float.class);
        assertEquals("v:3.5", ReflectHandles.invokeObjObjFloat(combine, target, "v", 3.5f));
        final MethodHandle combineBool =
                ReflectHandles.method(DerivedFixture.class, "combineBool", String.class, boolean.class);
        assertEquals("b:true", ReflectHandles.invokeObjObjBool(combineBool, target, "b", true));

        assertThrows(NoSuchMethodException.class, () -> ReflectHandles.method(DerivedFixture.class, "absent"));
        assertThrows(NoSuchFieldException.class, () -> ReflectHandles.declaredFieldGetterUp(DerivedFixture.class, "x"));
    }

    @Test
    void resolvesDeclaredConstructorsIncludingNonPublicOnesWithNegativeCaching() throws Exception {
        final MethodHandle zeroArg = ReflectHandles.declaredConstructor(PrivateConstructorFixture.class);
        assertSame(zeroArg, ReflectHandles.declaredConstructor(PrivateConstructorFixture.class));
        assertEquals("empty", ((PrivateConstructorFixture) ReflectHandles.invoke0(zeroArg)).label());

        final MethodHandle singleArg =
                ReflectHandles.declaredConstructor(PrivateConstructorFixture.class, String.class);
        assertSame(
                singleArg,
                ReflectHandles.optionalDeclaredConstructor(PrivateConstructorFixture.class, String.class)
                        .orElseThrow());
        assertEquals("label", ((PrivateConstructorFixture) ReflectHandles.invoke1(singleArg, "label")).label());

        assertTrue(ReflectHandles.optionalDeclaredConstructor(PrivateConstructorFixture.class, int.class)
                .isEmpty());
        assertThrows(
                NoSuchMethodException.class,
                () -> ReflectHandles.declaredConstructor(PrivateConstructorFixture.class, int.class));
    }

    @Test
    void concurrentLookupsReturnCanonicalHandlesAndNegativeMisses() throws Exception {
        final byte[] hostBytes = emitStubHostClass();
        final IsolatedLoader loader = new IsolatedLoader(hostBytes);
        final HostClassCache classCache = new HostClassCache(loader);
        final int threads = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch start = new CountDownLatch(1);
        try {
            final List<Callable<MethodHandle>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                tasks.add(() -> {
                    start.await();
                    final Class<?> host = classCache.load("fixture.StubHost");
                    assertTrue(classCache.optionalLoad("fixture.NeverExists").isEmpty());
                    assertTrue(
                            ReflectHandles.optionalMethod(host, "neverExists").isEmpty());
                    return ReflectHandles.method(host, "sum");
                });
            }
            final List<Future<MethodHandle>> futures = new ArrayList<>();
            for (final Callable<MethodHandle> task : tasks) {
                futures.add(pool.submit(task));
            }
            start.countDown();
            final MethodHandle first = futures.get(0).get();
            for (final Future<MethodHandle> future : futures) {
                assertSame(first, future.get());
            }
            assertEquals(2, loader.findCalls.get());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void classValueCacheDoesNotRetainUnloadedHostClassLoader() throws Exception {
        final WeakReference<ClassLoader> weakLoader = populateAndDropHostLoader();
        for (int i = 0; i < 40 && weakLoader.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(weakLoader.get(), "ClassValue handle cache must not retain unloaded host ClassLoaders");
    }

    private static WeakReference<ClassLoader> populateAndDropHostLoader() throws Exception {
        final IsolatedLoader loader = new IsolatedLoader(emitStubHostClass());
        final Class<?> hostClass = loader.loadClass("fixture.StubHost");
        final MethodHandle ctor = ReflectHandles.constructor(hostClass, float.class, float.class);
        final Object instance = ReflectHandles.invokeFloat2(ctor, 1.0f, 2.0f);
        assertEquals(3.0f, (Float) ReflectHandles.invoke1(ReflectHandles.method(hostClass, "sum"), instance));
        assertTrue(ReflectHandles.optionalMethod(hostClass, "missingMethod").isEmpty());
        assertEquals("stub-host", ReflectHandles.invoke0(ReflectHandles.staticFieldGetter(hostClass, "TAG")));
        assertNotNull(ReflectAccess.hierarchy(hostClass));
        assertNotNull(ReflectAccess.declaredFieldsUp(hostClass));
        assertNotNull(ReflectAccess.declaredMethodsUp(hostClass));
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
        final AtomicInteger findCalls = new AtomicInteger();

        IsolatedLoader(final byte[] bytes) {
            super(ReflectHandlesTest.class.getClassLoader());
            this.bytes = bytes;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            findCalls.incrementAndGet();
            if ("fixture.StubHost".equals(name)) {
                return defineClass(name, bytes, 0, bytes.length);
            }
            throw new ClassNotFoundException(name);
        }
    }
}
