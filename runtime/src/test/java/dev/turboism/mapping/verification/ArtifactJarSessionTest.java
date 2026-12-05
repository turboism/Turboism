package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArtifactJarSessionTest {

    @TempDir
    Path tempDir;

    @Test
    void reusesOpenArchiveAcrossNestedScopesAndClosesOnOutermostExit() throws Exception {
        final Path archive = writeJar("shared.jar", "entry.txt", "v1");
        final JarFile borrowed;
        try (ArtifactJarSession outer = ArtifactJarSession.open();
                ArtifactJarSession.JarHandle first = ArtifactJarSession.openJar(archive)) {
            borrowed = first.jar();
            try (ArtifactJarSession inner = ArtifactJarSession.open();
                    ArtifactJarSession.JarHandle second = ArtifactJarSession.openJar(archive)) {
                assertSame(borrowed, second.jar(), "nested session must reuse the same open JarFile");
            }
            assertTrue(borrowed.getJarEntry("entry.txt") != null, "inner close must keep outer archive open");
        }
        assertThrows(IllegalStateException.class, () -> borrowed.getJarEntry("entry.txt"));
    }

    @Test
    void reopensArchiveWhenFileChangesMidSession() throws Exception {
        final Path archive = writeJar("mutated.jar", "entry.txt", "v1");
        try (ArtifactJarSession session = ArtifactJarSession.open()) {
            final JarFile initial;
            try (ArtifactJarSession.JarHandle first = ArtifactJarSession.openJar(archive)) {
                initial = first.jar();
            }
            Files.write(archive, new byte[] {0}, StandardOpenOption.APPEND);
            try (ArtifactJarSession.JarHandle refreshed = ArtifactJarSession.openJar(archive)) {
                assertNotSame(initial, refreshed.jar(), "modified artifact must reopen a fresh JarFile");
            }
        }
    }

    @Test
    void closesStandaloneHandleOutsideSession() throws Exception {
        final Path archive = writeJar("standalone.jar", "entry.txt", "v1");
        final JarFile opened;
        try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(archive)) {
            opened = handle.jar();
            assertTrue(opened.getJarEntry("entry.txt") != null);
        }
        assertThrows(IllegalStateException.class, () -> opened.getJarEntry("entry.txt"));
    }

    @Test
    void joinedWorkerSharesParentArchiveAndAttestedOwnersWithoutClosingParent() throws Exception {
        final Path archive = writeJar("worker-shared.jar", "entry.txt", "v1");
        final ClassLoader loader = getClass().getClassLoader();
        final JarFile parentJar;
        try (ArtifactJarSession parent = ArtifactJarSession.open();
                ArtifactJarSession.JarHandle first = ArtifactJarSession.openJar(archive)) {
            parentJar = first.jar();
            final ArtifactJarSession.Scope scope = ArtifactJarSession.capture();
            final java.util.concurrent.atomic.AtomicReference<JarFile> workerJar =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final java.util.concurrent.atomic.AtomicReference<Throwable> workerError =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final Thread worker = new Thread(() -> {
                try (ArtifactJarSession ignored = ArtifactJarSession.join(scope);
                        ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(archive)) {
                    workerJar.set(handle.jar());
                    ArtifactJarSession.markOwnerAttested(archive, loader, "com/example/WorkerOwner");
                } catch (Throwable failure) {
                    workerError.set(failure);
                }
            });
            worker.start();
            worker.join(5_000L);
            assertTrue(workerError.get() == null, "worker failed: " + workerError.get());
            assertSame(parentJar, workerJar.get(), "joined worker must share parent JarFile");
            assertTrue(
                    ArtifactJarSession.isOwnerAttested(archive, loader, "com/example/WorkerOwner"),
                    "parent session must observe owners attested by joined worker");
            assertTrue(parentJar.getJarEntry("entry.txt") != null, "worker close must keep parent archive open");
        }
        assertThrows(IllegalStateException.class, () -> parentJar.getJarEntry("entry.txt"));
    }

    private Path writeJar(final String fileName, final String entryName, final String content) throws Exception {
        final Path path = tempDir.resolve(fileName);
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(path))) {
            output.putNextEntry(new JarEntry(entryName));
            output.write(content.getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        return path;
    }
}
