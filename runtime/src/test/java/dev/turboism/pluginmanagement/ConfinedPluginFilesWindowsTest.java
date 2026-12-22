package dev.turboism.pluginmanagement;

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

class ConfinedPluginFilesWindowsTest {
    @TempDir
    Path home;

    @Test
    void acceptsWindowsProviderWithoutFileKeyAndMutableCreationTime() throws Exception {
        final Path target = home.resolve("state/pending.json");
        final AtomicInteger reads = new AtomicInteger();
        final ConfinedPluginFiles files = new ConfinedPluginFiles(
                home, path -> attributes(path, null, FileTime.fromMillis(reads.incrementAndGet())));
        final ConfinedPluginFiles.ParentIdentity parent = files.parent(target);
        files.writeBytes(target, new byte[] {1}, parent, false);

        parent.verify();
        assertTrue(Files.isRegularFile(target));
    }

    @Test
    void rejectsStableFileKeyReplacement() throws Exception {
        final Path target = home.resolve("state/pending.json");
        final AtomicInteger reads = new AtomicInteger();
        final ConfinedPluginFiles files = new ConfinedPluginFiles(
                home,
                path -> attributes(path, reads.incrementAndGet() == 1 ? "before" : "after", FileTime.fromMillis(1)));
        final ConfinedPluginFiles.ParentIdentity parent = files.parent(target);

        assertThrows(IOException.class, parent::verify);
        assertFalse(Files.exists(target));
    }

    @Test
    void acceptsVerifiedWineMountBoundaryAndRejectsSymbolicLink() throws Exception {
        final Path canonicalHome = Files.createDirectory(home.toRealPath().resolve("wine-home"));
        final Path target = canonicalHome.resolve("state/pending.json");
        final dev.turboism.core.io.ConfinedPaths.AncestorProbe wineProbe =
                new dev.turboism.core.io.ConfinedPaths.AncestorProbe() {
                    @Override
                    public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                        if (path.equals(canonicalHome)) {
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
        final ConfinedPluginFiles files = new ConfinedPluginFiles(canonicalHome, wineProbe);
        final ConfinedPluginFiles.ParentIdentity parent = files.parent(target);
        files.writeBytes(target, new byte[] {1}, parent, false);
        assertTrue(Files.isRegularFile(target));

        final Path external = Files.createDirectory(home.toRealPath().resolve("external"));
        final Path linked = Files.createSymbolicLink(canonicalHome.resolve("linked"), external);
        assertThrows(IOException.class, () -> files.rejectLinks(linked.resolve("state.json")));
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
