package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies {@link HostMemberVerifier.BytecodeInspector} static JAR bytecode member and class-shape
 * verification without loading target classes into the JVM.
 */
class HostMemberVerifierBytecodeTest {

    @TempDir
    Path tempDir;

    interface SampleContract {
        int contractValue(String key);
    }

    static class SampleBase implements SampleContract {
        protected long baseField;

        @Override
        public int contractValue(final String key) {
            return key.length();
        }

        void overloaded(final int value) {}
    }

    static final class SampleFinalChild extends SampleBase {
        private double childField;

        void overloaded(final int value, final boolean flag) {}
    }

    static class SampleNonFinalChild extends SampleBase {}

    @Test
    void verifiesMethodsFieldsInheritanceAndFinalSubclassWithoutLoadingClasses() throws Exception {
        final Path jarPath = buildFixtureJar(
                SampleContract.class, SampleBase.class, SampleFinalChild.class, SampleNonFinalChild.class);
        final AtomicInteger findClassCalls = new AtomicInteger();
        try (URLClassLoader countingLoader =
                        new URLClassLoader(new URL[] {jarPath.toUri().toURL()}, null) {
                            @Override
                            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                                findClassCalls.incrementAndGet();
                                return super.findClass(name);
                            }
                        };
                JarFile jar = new JarFile(jarPath.toFile())) {
            final HostMemberVerifier.BytecodeInspector inspector =
                    HostMemberVerifier.bytecodeInspector(jar, countingLoader);
            final String child = internalName(SampleFinalChild.class);
            final String nonFinalChild = internalName(SampleNonFinalChild.class);
            final String base = internalName(SampleBase.class);

            // Declared method and exact overload distinction.
            inspector.requireMethod(child, "overloaded", "(IZ)V");
            inspector.requireMethod(child, "overloaded", "(I)V");
            assertThrows(NoSuchMethodException.class, () -> inspector.requireMethod(child, "overloaded", "(J)V"));
            assertThrows(NoSuchMethodException.class, () -> inspector.requireMethod(child, "missing", "()V"));

            // Inherited interface and JDK superclass methods.
            inspector.requireMethod(child, "contractValue", "(Ljava/lang/String;)I");
            inspector.requireMethod(child, "toString", "()Ljava/lang/String;");

            // Declared and inherited fields with exact descriptor check.
            inspector.requireField(child, "childField", "D");
            inspector.requireField(child, "baseField", "J");
            assertThrows(NoSuchFieldException.class, () -> inspector.requireField(child, "childField", "F"));
            assertThrows(NoSuchFieldException.class, () -> inspector.requireField(child, "missingField", "I"));

            // Final direct subclass invariant.
            inspector.requireFinalSubclass(child, base, "bad subclass: ");
            assertThrows(
                    IllegalStateException.class,
                    () -> inspector.requireFinalSubclass(nonFinalChild, base, "bad subclass: "));
            assertThrows(
                    IllegalStateException.class,
                    () -> inspector.requireFinalSubclass(child, "java/lang/Object", "bad subclass: "));
            assertThrows(
                    IllegalStateException.class,
                    () -> inspector.requireFinalSubclass("dev/turboism/MissingType", base, "bad subclass: "));

            assertEquals(0, findClassCalls.get(), "static bytecode verification must not load any classes");
        }
    }

    @Test
    void multipleInspectorsShareSessionMetadataCacheWithoutPollutingWithJdkClasses() throws Exception {
        final Path jarPath = buildFixtureJar(SampleContract.class, SampleBase.class, SampleFinalChild.class);
        final String child = internalName(SampleFinalChild.class);
        try (var session = dev.turboism.mapping.verification.jar.ArtifactJarSession.open();
                var handle = dev.turboism.mapping.verification.jar.ArtifactJarSession.openJar(jarPath)) {
            final JarFile jar = handle.jar();
            final HostMemberVerifier.BytecodeInspector first = HostMemberVerifier.bytecodeInspector(jar, null);
            final HostMemberVerifier.BytecodeInspector second = HostMemberVerifier.bytecodeInspector(jar, null);

            first.requireMethod(child, "toString", "()Ljava/lang/String;");
            second.requireField(child, "baseField", "J");

            final var sessionCache = dev.turboism.mapping.verification.jar.ArtifactJarSession.metadataCache(jar);
            org.junit.jupiter.api.Assertions.assertTrue(
                    sessionCache.containsKey(child), "JAR class metadata must be cached in session metadataCache");
            org.junit.jupiter.api.Assertions.assertFalse(
                    sessionCache.containsKey("java/lang/Object"),
                    "JDK/fallback classes must not pollute the JAR session metadataCache");
        }
    }

    private Path buildFixtureJar(final Class<?>... classes) throws IOException {
        final Path jarPath = tempDir.resolve("fixture-host.jar");
        try (OutputStream out = Files.newOutputStream(jarPath);
                JarOutputStream jarOut = new JarOutputStream(out)) {
            for (final Class<?> type : classes) {
                final String entryName = internalName(type) + ".class";
                final byte[] bytes;
                try (InputStream in = type.getClassLoader().getResourceAsStream(entryName)) {
                    if (in == null) {
                        throw new IOException("Missing fixture class resource: " + entryName);
                    }
                    bytes = in.readAllBytes();
                }
                jarOut.putNextEntry(new JarEntry(entryName));
                jarOut.write(bytes);
                jarOut.closeEntry();
            }
        }
        return jarPath;
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }
}
