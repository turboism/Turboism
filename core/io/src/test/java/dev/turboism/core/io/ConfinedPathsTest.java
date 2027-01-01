package dev.turboism.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfinedPathsTest {

    @TempDir
    Path tempDir;

    @Test
    void confinesPathsInsideRootAndRejectsEscape() throws Exception {
        final Path root = tempDir.resolve("home");
        final Path inside = root.resolve("sub/../state.json");
        assertEquals(root.toAbsolutePath().normalize().resolve("state.json"), ConfinedPaths.confine(root, inside));
        assertThrows(IOException.class, () -> ConfinedPaths.confine(root, tempDir.resolve("outside.json")));
    }

    @Test
    void rejectsSymbolicLinksAlongAncestorChainAndRoot() throws Exception {
        final Path root = Files.createDirectory(tempDir.resolve("home"));
        final Path targetDir = Files.createDirectory(tempDir.resolve("external"));
        final Path linkedSub = Files.createSymbolicLink(root.resolve("linked"), targetDir);
        final Path insideLinked = linkedSub.resolve("state.json");

        assertThrows(IOException.class, () -> ConfinedPaths.rejectSymlinkChain(root, insideLinked));
        assertThrows(IOException.class, () -> ConfinedPaths.rejectSymlinkChain(insideLinked));

        final Path linkedRoot = Files.createSymbolicLink(tempDir.resolve("linked-home"), root);
        assertThrows(
                IOException.class, () -> ConfinedPaths.rejectSymlinkChain(linkedRoot, linkedRoot.resolve("a.txt")));
    }

    @Test
    void acceptsVerifiedWineMountBoundaryAndRejectsRedirection() throws Exception {
        final Path canonicalBase = tempDir.toRealPath();
        final Path mountPoint = Files.createDirectory(canonicalBase.resolve("home"));
        final Path redirectedTarget = Files.createDirectory(canonicalBase.resolve("elsewhere"));
        final BasicFileAttributes realDirectoryAttrs = Files.readAttributes(mountPoint, BasicFileAttributes.class);

        final BasicFileAttributes accepted =
                ConfinedPaths.ancestorAttributesIfPresent(mountPoint, new ConfinedPaths.AncestorProbe() {
                    @Override
                    public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                        throw new FileSystemException(path.toString(), null, ConfinedPaths.WINE_MOUNT_POINT_REASON);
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

        // Symlink-chain walk succeeds when the mount boundary resolves to itself.
        final Path stateFile = mountPoint.resolve("state.json");
        ConfinedPaths.rejectSymlinkChain(mountPoint, stateFile, new ConfinedPaths.AncestorProbe() {
            @Override
            public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                if (path.equals(mountPoint)) {
                    throw new FileSystemException(path.toString(), null, ConfinedPaths.WINE_MOUNT_POINT_REASON);
                }
                return ConfinedPaths.SYSTEM_PROBE.readNoFollow(path);
            }

            @Override
            public BasicFileAttributes readFollowing(final Path path) throws IOException {
                return ConfinedPaths.SYSTEM_PROBE.readFollowing(path);
            }

            @Override
            public Path toRealPath(final Path path) {
                return mountPoint;
            }
        });

        final FileSystemException redirectedFailure =
                new FileSystemException(mountPoint.toString(), null, ConfinedPaths.WINE_MOUNT_POINT_REASON);
        final FileSystemException thrownOnRedirect = assertThrows(
                FileSystemException.class,
                () -> ConfinedPaths.ancestorAttributesIfPresent(mountPoint, new ConfinedPaths.AncestorProbe() {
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

        assertNull(ConfinedPaths.ancestorAttributesIfPresent(
                canonicalBase.resolve("missing"), new ConfinedPaths.AncestorProbe() {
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
    void publishGuardRejectsSwappedParentDirectoryFileKey() throws Exception {
        final Path root = Files.createDirectory(tempDir.resolve("home"));
        final Path target = root.resolve("config.json");
        final AtomicInteger reads = new AtomicInteger();

        final ConfinedPaths.ParentIdentity parent = ConfinedPaths.captureParent(
                root,
                root,
                path -> withFileKey(
                        Files.readAttributes(path, BasicFileAttributes.class),
                        reads.incrementAndGet() == 1 ? "before" : "after"));

        assertThrows(
                IOException.class,
                () -> DurableFile.at(target)
                        .guardedBy(ConfinedPaths.publishGuard(parent))
                        .replace("{}".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void publishGuardAllowsStableParentDirectoryAndNullFileKey() throws Exception {
        final Path root = Files.createDirectory(tempDir.resolve("home"));
        final Path target = root.resolve("config.json");

        final ConfinedPaths.ParentIdentity parent = ConfinedPaths.captureParent(
                root, root, path -> withFileKey(Files.readAttributes(path, BasicFileAttributes.class), null));

        DurableFile.at(target)
                .guardedBy(ConfinedPaths.publishGuard(parent))
                .replace("{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
        assertEquals("{\"ok\":true}", Files.readString(target));
    }

    private static BasicFileAttributes withFileKey(final BasicFileAttributes delegate, final Object key) {
        return new BasicFileAttributes() {
            @Override
            public FileTime lastModifiedTime() {
                return delegate.lastModifiedTime();
            }

            @Override
            public FileTime lastAccessTime() {
                return delegate.lastAccessTime();
            }

            @Override
            public FileTime creationTime() {
                return delegate.creationTime();
            }

            @Override
            public boolean isRegularFile() {
                return delegate.isRegularFile();
            }

            @Override
            public boolean isDirectory() {
                return delegate.isDirectory();
            }

            @Override
            public boolean isSymbolicLink() {
                return delegate.isSymbolicLink();
            }

            @Override
            public boolean isOther() {
                return delegate.isOther();
            }

            @Override
            public long size() {
                return delegate.size();
            }

            @Override
            public Object fileKey() {
                return key;
            }
        };
    }
}
