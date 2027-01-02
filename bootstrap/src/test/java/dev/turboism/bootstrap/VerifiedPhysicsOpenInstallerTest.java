package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.bootstrap.installer.physics.VerifiedPhysicsOpenInstaller;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
    void readHostClassReusesActiveArtifactJarSessionWithoutClosingParentHandle() throws Exception {
        final byte[] expected = "synthetic-class-bytes".getBytes(StandardCharsets.UTF_8);
        final Path artifact = writeJar("host-session.jar", "com/example/PreviewHolder.class", expected);

        final JarFile shared;
        try (ArtifactJarSession session = ArtifactJarSession.open();
                ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(artifact)) {
            shared = handle.jar();
            final byte[] actual = VerifiedPhysicsOpenInstaller.readHostClass(artifact, "com/example/PreviewHolder");
            assertArrayEquals(expected, actual);
            assertNotNull(
                    shared.getJarEntry("com/example/PreviewHolder.class"),
                    "readHostClass must not close the shared session JarFile");
        }
        assertThrows(IllegalStateException.class, () -> shared.getJarEntry("com/example/PreviewHolder.class"));
    }

    @Test
    void readHostClassFallsBackOutsideSessionAndPreservesMissingAndCorruptErrors() throws Exception {
        final byte[] expected = "standalone-bytes".getBytes(StandardCharsets.UTF_8);
        final Path artifact = writeJar("host-standalone.jar", "com/example/PreviewHolder.class", expected);

        assertArrayEquals(expected, VerifiedPhysicsOpenInstaller.readHostClass(artifact, "com/example/PreviewHolder"));
        assertThrows(
                IllegalStateException.class,
                () -> VerifiedPhysicsOpenInstaller.readHostClass(artifact, "com/example/Missing"));

        final Path corrupt = tempDir.resolve("corrupt.jar");
        Files.writeString(corrupt, "not a jar archive", StandardCharsets.UTF_8);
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
