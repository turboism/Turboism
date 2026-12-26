package dev.turboism.core.reflect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class HostAccessorFactoryTest {

    public interface BridgedContract {
        String label(Object input);
    }

    @Test
    void defineHiddenInstanceExecutesBytecodeInAnchorPackage() throws Exception {
        final String internalName =
                HostAccessorFactory.hiddenClassName(HostAccessorFactoryTest.class, "HiddenEchoAccessor");
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                internalName,
                null,
                "java/lang/Object",
                new String[] {"java/util/function/Function"});
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor apply =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "apply", "(Ljava/lang/Object;)Ljava/lang/Object;", null, null);
        apply.visitCode();
        apply.visitVarInsn(Opcodes.ALOAD, 1);
        apply.visitInsn(Opcodes.ARETURN);
        apply.visitMaxs(0, 0);
        apply.visitEnd();
        cw.visitEnd();

        @SuppressWarnings("unchecked")
        final Function<Object, Object> fn = HostAccessorFactory.defineHiddenInstance(
                HostAccessorFactoryTest.class, cw.toByteArray(), Function.class);
        assertTrue(fn.getClass().isHidden());
        assertSame(HostAccessorFactoryTest.class.getClassLoader(), fn.getClass().getClassLoader());
        assertEquals("hello", fn.apply("hello"));
    }

    @Test
    void defineHiddenInstanceWorksAcrossIsolatedHostClassLoader() throws Exception {
        final String hostBinaryName = "dev.turboism.isolated.HostAnchorStub";
        final String hostInternalName = hostBinaryName.replace('.', '/');
        final ClassWriter hostCw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        hostCw.visit(
                Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, hostInternalName, null, "java/lang/Object", null);
        hostCw.visitEnd();
        final byte[] hostBytes = hostCw.toByteArray();

        final ClassLoader isolatedLoader = new ClassLoader(null) {
            @Override
            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                if (hostBinaryName.equals(name)) {
                    return defineClass(name, hostBytes, 0, hostBytes.length);
                }
                throw new ClassNotFoundException(name);
            }
        };
        final Class<?> hostAnchor = isolatedLoader.loadClass(hostBinaryName);

        final String internalName = HostAccessorFactory.hiddenClassName(hostAnchor, "IsolatedEchoAccessor");
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                internalName,
                null,
                "java/lang/Object",
                new String[] {"java/util/function/Function"});
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor apply =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "apply", "(Ljava/lang/Object;)Ljava/lang/Object;", null, null);
        apply.visitCode();
        apply.visitVarInsn(Opcodes.ALOAD, 1);
        apply.visitInsn(Opcodes.ARETURN);
        apply.visitMaxs(0, 0);
        apply.visitEnd();
        cw.visitEnd();

        @SuppressWarnings("unchecked")
        final Function<Object, Object> fn =
                HostAccessorFactory.defineHiddenInstance(hostAnchor, cw.toByteArray(), Function.class);
        assertTrue(fn.getClass().isHidden());
        assertSame(isolatedLoader, fn.getClass().getClassLoader());
        assertEquals("isolated", fn.apply("isolated"));
    }

    @Test
    void defineBridgedInstanceImplementsRuntimeContract() throws Exception {
        final String binaryName = "dev.turboism.core.reflect.GeneratedBridgedContractImpl";
        final String internalName = binaryName.replace('.', '/');
        final String ifaceInternal = BridgedContract.class.getName().replace('.', '/');
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                internalName,
                null,
                "java/lang/Object",
                new String[] {ifaceInternal});
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor label =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "label", "(Ljava/lang/Object;)Ljava/lang/String;", null, null);
        label.visitCode();
        label.visitVarInsn(Opcodes.ALOAD, 1);
        label.visitMethodInsn(
                Opcodes.INVOKESTATIC, "java/lang/String", "valueOf", "(Ljava/lang/Object;)Ljava/lang/String;", false);
        label.visitInsn(Opcodes.ARETURN);
        label.visitMaxs(0, 0);
        label.visitEnd();
        cw.visitEnd();

        try (URLClassLoader hostLoader = new URLClassLoader(new URL[0], null)) {
            final BridgedContract instance = HostAccessorFactory.defineBridgedInstance(
                    hostLoader,
                    BridgedContract.class.getClassLoader(),
                    binaryName,
                    cw.toByteArray(),
                    BridgedContract.class);
            assertNotNull(instance);
            assertEquals("42", instance.label(42));
        }
    }

    @Test
    void reflectCachesMemoizePerClassAndPerClassLoader() throws Exception {
        final AtomicInteger classComputes = new AtomicInteger();
        final ReflectCaches.PerClassCache<String> classCache =
                ReflectCaches.perClass(type -> type.getSimpleName() + "#" + classComputes.incrementAndGet());
        assertEquals("String#1", classCache.get(String.class));
        assertEquals("String#1", classCache.get(String.class));
        assertEquals(1, classComputes.get());

        final AtomicInteger loaderComputes = new AtomicInteger();
        final ReflectCaches.PerClassLoaderCache<String> loaderCache =
                ReflectCaches.perClassLoader(loader -> "L#" + loaderComputes.incrementAndGet());
        try (URLClassLoader loader = new URLClassLoader(new URL[0], null)) {
            assertEquals("L#1", loaderCache.get(loader));
            assertEquals("L#1", loaderCache.get(loader));
            assertEquals(1, loaderComputes.get());
            loaderCache.invalidate(loader);
            assertEquals("L#2", loaderCache.get(loader));
        }
    }
}
