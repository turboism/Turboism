package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ArtifactJarSession;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifiedPhysicsOpenInstallerTest {

    @TempDir
    Path tempDir;

    @Test
    void readHostClassReusesActiveArtifactJarSessionHandle() throws Exception {
        final byte[] expected = new byte[] {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE};
        final Path artifact = writeJar("host-session.jar", "com/example/PreviewHolder.class", expected);

        final JarFile sessionJar;
        try (ArtifactJarSession session = ArtifactJarSession.open();
                ArtifactJarSession.JarHandle initial = ArtifactJarSession.openJar(artifact)) {
            sessionJar = initial.jar();
            final byte[] actual = VerifiedPhysicsOpenInstaller.readHostClass(artifact, "com/example/PreviewHolder");
            assertArrayEquals(expected, actual);
            try (ArtifactJarSession.JarHandle after = ArtifactJarSession.openJar(artifact)) {
                assertSame(sessionJar, after.jar(), "readHostClass must reuse the active session JarFile");
            }
            assertNotNull(
                    sessionJar.getJarEntry("com/example/PreviewHolder.class"),
                    "session JarFile must remain open until outermost session exits");
        }
        assertThrows(IllegalStateException.class, () -> sessionJar.getJarEntry("com/example/PreviewHolder.class"));
    }

    @Test
    void readHostClassClosesStandaloneHandleAndPreservesErrorSemantics() throws Exception {
        final byte[] expected = new byte[] {1, 2, 3, 4};
        final Path artifact = writeJar("host-standalone.jar", "com/example/PreviewHolder.class", expected);

        assertArrayEquals(expected, VerifiedPhysicsOpenInstaller.readHostClass(artifact, "com/example/PreviewHolder"));

        final IllegalStateException missing = assertThrows(
                IllegalStateException.class,
                () -> VerifiedPhysicsOpenInstaller.readHostClass(artifact, "com/example/Missing"));
        assertTrue(missing.getMessage().contains("com/example/Missing.class"));

        // Standalone handle was closed immediately, so deleting the file succeeds cleanly.
        Files.delete(artifact);

        final Path corrupt = tempDir.resolve("corrupt.jar");
        Files.writeString(corrupt, "not a jar archive");
        assertThrows(
                IOException.class,
                () -> VerifiedPhysicsOpenInstaller.readHostClass(corrupt, "com/example/PreviewHolder"));
    }

    private Path writeJar(final String fileName, final String entryName, final byte[] bytes) throws Exception {
        final Path path = tempDir.resolve(fileName);
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(path))) {
            output.putNextEntry(new JarEntry(entryName));
            output.write(bytes);
            output.closeEntry();
        }
        return path;
    }
}
