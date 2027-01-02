package dev.turboism.adapter.cubism.temporarydeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.reflect.HostHandles;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class TemporaryDeformHostBindingsTest {

    @Test
    void isCubismHostClassDistinguishesJarLoadedCubismTypesFromTestDoubles(@TempDir final Path tempDir)
            throws Exception {
        assertFalse(TemporaryDeformHostBindings.isCubismHostClass(null));
        assertFalse(TemporaryDeformHostBindings.isCubismHostClass(SyntheticModelingViewDouble.class));
        assertFalse(TemporaryDeformHostBindings.isCubismHostClass(String.class));

        final byte[] hostBytes = buildModelingViewStubBytes();
        final Class<?> memoryLoaded = new ClassLoader(getClass().getClassLoader()) {
            Class<?> define() {
                return defineClass(
                        "com.live2d.cubism.view.context.CModelingViewContext", hostBytes, 0, hostBytes.length);
            }
        }.define();
        assertFalse(
                TemporaryDeformHostBindings.isCubismHostClass(memoryLoaded),
                "in-memory synthetic class without CodeSource must not be treated as a JAR-loaded Cubism host class");

        final Path jar = writeClassJar(
                tempDir.resolve("fake-cubism.jar"),
                "com/live2d/cubism/view/context/CModelingViewContext.class",
                hostBytes);
        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {jar.toUri().toURL()}, getClass().getClassLoader())) {
            final Class<?> jarLoaded = loader.loadClass("com.live2d.cubism.view.context.CModelingViewContext");
            assertTrue(TemporaryDeformHostBindings.isCubismHostClass(jarLoaded));
            // Repeated lookups hit ClassValue<Boolean> cache consistently.
            assertTrue(TemporaryDeformHostBindings.isCubismHostClass(jarLoaded));
            assertFalse(TemporaryDeformHostBindings.isCubismHostClass(memoryLoaded));
            assertFalse(TemporaryDeformHostBindings.isCubismHostClass(SyntheticModelingViewDouble.class));
        }
    }

    @Test
    void realCubismHostClassFailsClosedInsteadOfFallingBackToReflectAccess(@TempDir final Path tempDir)
            throws Exception {
        // The JAR-loaded Cubism class has a public getTemporaryHandlerManager() returning Object
        // instead of the expected obfuscated return type, so a ReflectAccess fallback would succeed
        // if the fail-closed guard were bypassed.
        final Path jar = writeClassJar(
                tempDir.resolve("fake-cubism.jar"),
                "com/live2d/cubism/view/context/CModelingViewContext.class",
                buildModelingViewStubBytes());
        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {jar.toUri().toURL()}, getClass().getClassLoader())) {
            final Class<?> hostClass = loader.loadClass("com.live2d.cubism.view.context.CModelingViewContext");
            final Object hostInstance = hostClass.getDeclaredConstructor().newInstance();
            final TemporaryDeformHostBindings bindings = TemporaryDeformHostBindings.forVersion("5.3.05", loader);

            assertThrows(
                    HostHandles.HostMemberRefused.class,
                    () -> bindings.invoke0(
                            "modelingViewContext",
                            "modelingViewGetTemporaryHandlerManager",
                            hostInstance,
                            "getTemporaryHandlerManager"));
        }
    }

    @Test
    void nonCubismSyntheticDoubleStillFallsBackToReflectAccess() throws Exception {
        final TemporaryDeformHostBindings bindings =
                TemporaryDeformHostBindings.forVersion("5.3.05", getClass().getClassLoader());
        final Object result = bindings.invoke0(
                "modelingViewContext",
                "modelingViewGetTemporaryHandlerManager",
                new SyntheticModelingViewDouble(),
                "getTemporaryHandlerManager");
        assertEquals("stub-handler-manager", result);
    }

    private static byte[] buildModelingViewStubBytes() {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                "com/live2d/cubism/view/context/CModelingViewContext",
                null,
                "java/lang/Object",
                null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();

        final MethodVisitor getter =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getTemporaryHandlerManager", "()Ljava/lang/Object;", null, null);
        getter.visitCode();
        getter.visitLdcInsn("would-have-fallen-back");
        getter.visitInsn(Opcodes.ARETURN);
        getter.visitMaxs(1, 1);
        getter.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static Path writeClassJar(final Path jarPath, final String entryName, final byte[] classBytes)
            throws IOException {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jarPath))) {
            out.putNextEntry(new JarEntry(entryName));
            out.write(classBytes);
            out.closeEntry();
        }
        return jarPath;
    }

    public static final class SyntheticModelingViewDouble {
        public String getTemporaryHandlerManager() {
            return "stub-handler-manager";
        }
    }
}
