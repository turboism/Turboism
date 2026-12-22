package dev.turboism.distribution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfinedStagingFilesTest {
    @TempDir
    Path tempDir;

    @Test
    void publishesWhenWindowsProviderHasNoFileKeyAndChangesDirectoryCreationTime() throws Exception {
        final Path directory = tempDir.resolve("staging");
        final AtomicInteger reads = new AtomicInteger();
        final var target = ConfinedStagingFiles.create(
                directory, "plugin.jar", path -> attributes(path, null, FileTime.fromMillis(reads.incrementAndGet())));

        target.output().write(new byte[] {1});
        target.publish();

        assertTrue(Files.isRegularFile(directory.resolve("plugin.jar")));
        assertFalse(Files.exists(target.temporary()));
    }

    @Test
    void rejectsChangedDirectoryWhenStableFileKeysAreAvailable() throws Exception {
        final Path directory = tempDir.resolve("staging");
        final AtomicInteger reads = new AtomicInteger();
        final var target = ConfinedStagingFiles.create(
                directory,
                "plugin.jar",
                path -> attributes(path, reads.incrementAndGet() == 1 ? "before" : "after", FileTime.fromMillis(1)));
        target.output().write(new byte[] {1});

        assertThrows(IOException.class, target::publish);
        target.cleanup();
        assertFalse(Files.exists(target.temporary()));
    }

    @Test
    void cleanupRemovesUnpublishedPrivateTemporary() throws Exception {
        final Path directory = tempDir.resolve("staging");
        final var target = ConfinedStagingFiles.create(directory, "plugin.jar");
        target.output().write(new byte[] {1});
        assertTrue(Files.exists(target.temporary()));

        target.cleanup();

        assertFalse(Files.exists(target.temporary()));
        assertEquals(0, Files.list(directory).count());
    }

    @Test
    void acceptsVerifiedWineMountBoundaryAndRejectsSymlinkStagingDirectory() throws Exception {
        final Path canonicalBase = tempDir.toRealPath();
        final Path directory = Files.createDirectory(canonicalBase.resolve("staging-wine"));
        final Path elsewhere = Files.createDirectory(canonicalBase.resolve("elsewhere"));

        final dev.turboism.core.io.ConfinedPaths.AncestorProbe wineProbe =
                new dev.turboism.core.io.ConfinedPaths.AncestorProbe() {
                    @Override
                    public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                        if (path.equals(directory)) {
                            throw new java.nio.file.FileSystemException(
                                    path.toString(), null, dev.turboism.core.io.ConfinedPaths.WINE_MOUNT_POINT_REASON);
                        }
                        return dev.turboism.core.io.ConfinedPaths.SYSTEM_PROBE.readNoFollow(path);
                    }

                    @Override
                    public BasicFileAttributes readFollowing(final Path path) throws IOException {
                        return dev.turboism.core.io.ConfinedPaths.SYSTEM_PROBE.readFollowing(path);
                    }

                    @Override
                    public Path toRealPath(final Path path) throws IOException {
                        return dev.turboism.core.io.ConfinedPaths.SYSTEM_PROBE.toRealPath(path);
                    }
                };
        final var target = ConfinedStagingFiles.create(directory, "plugin.jar", wineProbe);
        target.output().write(new byte[] {1});
        target.publish();
        assertTrue(Files.isRegularFile(directory.resolve("plugin.jar")));

        final Path linkedDir = Files.createSymbolicLink(canonicalBase.resolve("linked-staging"), elsewhere);
        assertThrows(IOException.class, () -> ConfinedStagingFiles.create(linkedDir, "plugin.jar"));
    }

    private static BasicFileAttributes attributes(Path path, Object key, FileTime creation) throws IOException {
        final BasicFileAttributes actual = Files.readAttributes(path, BasicFileAttributes.class);
        return new BasicFileAttributes() {
            @Override
            public FileTime lastModifiedTime() {
                return actual.lastModifiedTime();
            }

            @Override
            public FileTime lastAccessTime() {
                return actual.lastAccessTime();
            }

            @Override
            public FileTime creationTime() {
                return creation;
            }

            @Override
            public boolean isRegularFile() {
                return actual.isRegularFile();
            }

            @Override
            public boolean isDirectory() {
                return actual.isDirectory();
            }

            @Override
            public boolean isSymbolicLink() {
                return actual.isSymbolicLink();
            }

            @Override
            public boolean isOther() {
                return actual.isOther();
            }

            @Override
            public long size() {
                return actual.size();
            }

            @Override
            public Object fileKey() {
                return key;
            }
        };
    }
}
