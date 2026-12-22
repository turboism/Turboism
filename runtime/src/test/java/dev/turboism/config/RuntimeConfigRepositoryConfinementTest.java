package dev.turboism.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.io.ConfinedPaths;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RuntimeConfigRepositoryConfinementTest {

    @TempDir
    Path tempDir;

    @Test
    void acceptsVerifiedWineMountBoundaryAndRejectsRedirection() throws Exception {
        final Path canonicalBase = tempDir.toRealPath();
        final Path home = Files.createDirectory(canonicalBase.resolve("home"));
        final Path elsewhere = Files.createDirectory(canonicalBase.resolve("elsewhere"));
        final List<String> diagnostics = new ArrayList<>();

        final ConfinedPaths.AncestorProbe verifiedMount = new ConfinedPaths.AncestorProbe() {
            @Override
            public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                if (path.equals(home)) {
                    throw new FileSystemException(path.toString(), null, ConfinedPaths.WINE_MOUNT_POINT_REASON);
                }
                return ConfinedPaths.SYSTEM_PROBE.readNoFollow(path);
            }

            @Override
            public BasicFileAttributes readFollowing(final Path path) throws IOException {
                return ConfinedPaths.SYSTEM_PROBE.readFollowing(path);
            }

            @Override
            public Path toRealPath(final Path path) throws IOException {
                return ConfinedPaths.SYSTEM_PROBE.toRealPath(path);
            }
        };

        final RuntimeConfigRepository repo = new RuntimeConfigRepository(home, diagnostics::add, verifiedMount, null);
        assertEquals(1, repo.read().path(RuntimeConfigKeys.SCHEMA_VERSION_FIELD).asInt());
        assertTrue(Files.isRegularFile(home.resolve("config.json")));

        final ConfinedPaths.AncestorProbe redirectedMount = new ConfinedPaths.AncestorProbe() {
            @Override
            public BasicFileAttributes readNoFollow(final Path path) throws IOException {
                if (path.equals(home)) {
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
                return elsewhere;
            }
        };
        final RuntimeConfigRepository redirectedRepo =
                new RuntimeConfigRepository(home, diagnostics::add, redirectedMount, null);
        assertThrows(IllegalStateException.class, redirectedRepo::read);
    }

    @Test
    void rejectsSymbolicLinkHomeAndSwappedParentDirectory() throws Exception {
        final Path realHome = Files.createDirectory(tempDir.resolve("real-home"));
        final Path linkedHome = Files.createSymbolicLink(tempDir.resolve("linked-home"), realHome);
        final List<String> diagnostics = new ArrayList<>();

        final RuntimeConfigRepository linkedRepo = new RuntimeConfigRepository(linkedHome, diagnostics::add);
        assertThrows(IllegalStateException.class, linkedRepo::read);

        final AtomicInteger reads = new AtomicInteger();
        final RuntimeConfigRepository swappedRepo = new RuntimeConfigRepository(
                realHome,
                diagnostics::add,
                ConfinedPaths.SYSTEM_PROBE,
                path -> withFileKey(
                        Files.readAttributes(path, BasicFileAttributes.class),
                        reads.incrementAndGet() == 1 ? "before" : "after"));
        assertThrows(IllegalStateException.class, swappedRepo::read);
        assertTrue(diagnostics.contains("RUNTIME_CONFIG_WRITE_FAILED"));
    }

    private static BasicFileAttributes withFileKey(final BasicFileAttributes actual, final Object key) {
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
    }
}
