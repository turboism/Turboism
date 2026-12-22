package dev.turboism.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UpdateFileSupportTest {
    @TempDir
    Path directory;

    @Test
    void failedCopyPreservesTargetAndSuccessfulCopyCanRestoreIt() throws Exception {
        final Path target = directory.resolve("plugin.jar");
        final Path backup = directory.resolve("backup.jar");
        final Path staged = directory.resolve("staged.jar");
        Files.writeString(target, "old");
        Files.copy(target, backup);
        Files.writeString(staged, "new");
        assertThrows(
                IOException.class,
                () -> UpdateFileSupport.writeAtomic(target, new InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw new IOException("copy failed");
                    }
                }));
        assertEquals("old", Files.readString(target));
        UpdateFileSupport.copyAtomic(staged, target);
        assertEquals("new", Files.readString(target));
        UpdateFileSupport.copyAtomic(backup, target);
        assertEquals("old", Files.readString(target));
        try (var files = Files.list(directory)) {
            assertEquals(3, files.count());
        }
    }

    @Test
    void ancestorAttributesAcceptVerifiedWineMountBoundaryAndRejectRedirection() throws Exception {
        final Path canonicalBase = directory.toRealPath();
        final Path mountPoint = Files.createDirectory(canonicalBase.resolve("home"));
        final Path redirectedTarget = Files.createDirectory(canonicalBase.resolve("elsewhere"));
        final BasicFileAttributes realDirectoryAttrs = Files.readAttributes(mountPoint, BasicFileAttributes.class);

        final BasicFileAttributes accepted =
                UpdateFileSupport.ancestorAttributesIfPresent(mountPoint, new UpdateFileSupport.AncestorProbe() {
                    @Override
                    public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                        throw new FileSystemException(path.toString(), null, UpdateFileSupport.WINE_MOUNT_POINT_REASON);
                    }

                    @Override
                    public BasicFileAttributes readFollowing(final Path path) {
                        return realDirectoryAttrs;
                    }

                    @Override
                    public Path toRealPath(final Path path) {
                        return mountPoint;
                    }
                });
        assertTrue(accepted.isDirectory());

        final FileSystemException redirectedFailure =
                new FileSystemException(mountPoint.toString(), null, UpdateFileSupport.WINE_MOUNT_POINT_REASON);
        final FileSystemException thrownOnRedirect = assertThrows(
                FileSystemException.class,
                () -> UpdateFileSupport.ancestorAttributesIfPresent(mountPoint, new UpdateFileSupport.AncestorProbe() {
                    @Override
                    public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                        throw redirectedFailure;
                    }

                    @Override
                    public BasicFileAttributes readFollowing(final Path path) {
                        return realDirectoryAttrs;
                    }

                    @Override
                    public Path toRealPath(final Path path) {
                        return redirectedTarget;
                    }
                }));
        assertSame(redirectedFailure, thrownOnRedirect);

        final FileSystemException unrelatedFailure =
                new FileSystemException(mountPoint.toString(), null, "Access is denied");
        final FileSystemException thrownUnrelated = assertThrows(
                FileSystemException.class,
                () -> UpdateFileSupport.ancestorAttributesIfPresent(mountPoint, new UpdateFileSupport.AncestorProbe() {
                    @Override
                    public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                        throw unrelatedFailure;
                    }

                    @Override
                    public BasicFileAttributes readFollowing(final Path path) {
                        throw new AssertionError("Unrelated errors must not trigger fallback");
                    }

                    @Override
                    public Path toRealPath(final Path path) {
                        throw new AssertionError("Unrelated errors must not trigger fallback");
                    }
                }));
        assertSame(unrelatedFailure, thrownUnrelated);

        assertNull(UpdateFileSupport.ancestorAttributesIfPresent(
                canonicalBase.resolve("missing"), new UpdateFileSupport.AncestorProbe() {
                    @Override
                    public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                        throw new NoSuchFileException(path.toString());
                    }

                    @Override
                    public BasicFileAttributes readFollowing(final Path path) {
                        throw new AssertionError("Missing paths must return null");
                    }

                    @Override
                    public Path toRealPath(final Path path) {
                        throw new AssertionError("Missing paths must return null");
                    }
                }));
    }

    @Test
    void writeAndReadHandleWineMountBoundaryRejectSymlinksAndDetectParentSwap() throws Exception {
        final Path canonicalHome = Files.createDirectory(directory.toRealPath().resolve("wine-home"));
        final Path stateFile = canonicalHome.resolve("update-state.json");
        final var payload = UpdateFileSupport.JSON.createObjectNode().put("version", 1);

        // Simulated Wine 0x1126 on home directory resolves to itself and succeeds.
        final dev.turboism.core.io.ConfinedPaths.AncestorProbe wineProbe =
                new dev.turboism.core.io.ConfinedPaths.AncestorProbe() {
                    @Override
                    public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                        if (path.equals(canonicalHome)) {
                            throw new FileSystemException(
                                    path.toString(), null, UpdateFileSupport.WINE_MOUNT_POINT_REASON);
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
        UpdateFileSupport.writeAtomic(canonicalHome, stateFile, payload, wineProbe, null);
        assertEquals(
                1,
                UpdateFileSupport.readObject(canonicalHome, stateFile, wineProbe)
                        .path("version")
                        .asInt());

        // Real symbolic link along path is rejected.
        final Path external = Files.createDirectory(directory.toRealPath().resolve("external"));
        final Path linkedDir = Files.createSymbolicLink(canonicalHome.resolve("linked"), external);
        assertThrows(
                IOException.class,
                () -> UpdateFileSupport.writeAtomic(canonicalHome, linkedDir.resolve("state.json"), payload));

        // Parent directory fileKey swap during write is rejected.
        final java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        assertThrows(
                IOException.class,
                () -> UpdateFileSupport.writeAtomic(
                        canonicalHome,
                        canonicalHome.resolve("swapped.json"),
                        payload,
                        dev.turboism.core.io.ConfinedPaths.SYSTEM_PROBE,
                        path -> {
                            final BasicFileAttributes actual = Files.readAttributes(path, BasicFileAttributes.class);
                            final Object key = reads.incrementAndGet() == 1 ? "before" : "after";
                            return new BasicFileAttributes() {
                                @Override
                                public java.nio.file.attribute.FileTime lastModifiedTime() {
                                    return actual.lastModifiedTime();
                                }

                                @Override
                                public java.nio.file.attribute.FileTime lastAccessTime() {
                                    return actual.lastAccessTime();
                                }

                                @Override
                                public java.nio.file.attribute.FileTime creationTime() {
                                    return actual.creationTime();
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
                        }));
    }
}
