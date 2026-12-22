package dev.turboism.config;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.persistence.config.StoredDocument;
import dev.turboism.persistence.config.TypedConfigDocumentCodec;
import dev.turboism.testkit.FileSystemFaults;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * Focused regression for the owner-only typed-config persistence invariant.
 *
 * <p>Baseline bug: the shared atomic write path enforced atomicity but no
 * permission invariant, so credential-bearing configs landed with directory
 * {@code 0755} and file {@code 0644}, readable by other local users. POSIX
 * targets here are directory {@code 0700} and file {@code 0600} with real
 * filesystem observations.
 *
 * <p>POSIX-only assertions are skipped whenever the current file system lacks a
 * POSIX attribute view (for example on Windows) so the separately reviewed ACL
 * branch can be exercised there instead of failing on absent POSIX APIs; this
 * guard never weakens production fail-closed behavior. The unsupported-model
 * branch is exercised directly through a non-POSIX {@link java.nio.file.FileSystem}.
 */
class TypedConfigDocumentStorePermissionTest {

    private static final Set<PosixFilePermission> FILE_OWNER_ONLY = PosixFilePermissions.fromString("rw-------");
    private static final Set<PosixFilePermission> FILE_GROUP_WORLD_READ = PosixFilePermissions.fromString("rw-r--r--");
    private static final Set<PosixFilePermission> DIR_OWNER_ONLY = PosixFilePermissions.fromString("rwx------");
    private static final long SETTLED_MTIME_OFFSET_MS = 5_000L;
    private static final long UPDATED_MTIME_OFFSET_MS = 5_000L;
    private static final long CORRUPTED_MTIME_OFFSET_MS = 10_000L;

    @TempDir
    Path temporary;

    /** Skips a POSIX-only test when the file system exposes no POSIX attribute view. */
    private static void assumePosixAvailable(final Path path) {
        Assumptions.assumeTrue(
                Files.getFileAttributeView(path, PosixFileAttributeView.class) != null,
                "POSIX attribute view is unavailable; skipping POSIX-only assertion");
    }

    @Test
    void absentRootReadStillRejectsTraversalWithoutMaterializingAnything() throws Exception {
        final Path root = temporary.resolve("config");
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(root);

        assertThrows(java.io.IOException.class, () -> store.read("../outside.cfg"));
        assertFalse(Files.exists(root));
        assertFalse(Files.exists(temporary.resolve("outside.cfg")));
    }

    /**
     * Injection refuses an occupied path instead of clearing it, so a caller can never lose an entry
     * the injection call did not create. This boundary guards every suite that uses the seam.
     */
    @Test
    void reparsePointInjectionRefusesAnOccupiedPathInsteadOfRemovingIt() throws Exception {
        final Path target = Files.createDirectories(temporary.resolve("reparse-target"));
        final Path occupiedFile = temporary.resolve("occupied-file");
        Files.writeString(occupiedFile, "owned by the test");
        final Path occupiedDirectory = Files.createDirectories(temporary.resolve("occupied-directory"));
        Files.writeString(occupiedDirectory.resolve("keep.txt"), "owned by the test");

        assertThrows(
                java.io.IOException.class, () -> FileSystemFaults.createDirectoryReparsePoint(occupiedFile, target));
        assertThrows(
                java.io.IOException.class,
                () -> FileSystemFaults.createDirectoryReparsePoint(occupiedDirectory, target));

        assertEquals("owned by the test", Files.readString(occupiedFile), "an occupied file must survive");
        assertEquals(
                "owned by the test",
                Files.readString(occupiedDirectory.resolve("keep.txt")),
                "an occupied directory and its content must survive");
    }

    /**
     * The store must reject a reparse point that replaces the config parent before the first write,
     * so no document can appear behind it. The case asserts the contract this host could establish,
     * as in {@link dev.turboism.testkit.FileSystemFaults#assertRedirectsOutside}.
     */
    @Test
    void firstWriteRejectsReparsePointSubstitutedForConfigParent() throws Exception {
        final Path config = Files.createDirectories(temporary.resolve("config"));
        final Path root = config.resolve("plugin");
        final Path outside = Files.createDirectories(temporary.resolve("outside"));
        Files.createDirectories(outside.resolve("plugin"));
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(root);
        final Path originalConfig = temporary.resolve("original-config");
        Files.move(config, originalConfig);
        final FileSystemFaults.ReparsePoint point = FileSystemFaults.createDirectoryReparsePoint(config, outside);
        try {
            FileSystemFaults.assertRedirectsOutside(point, originalConfig);

            assertThrows(java.io.IOException.class, () -> store.writeAtomic("settings.cfg", document("line=value")));
            assertFalse(Files.exists(outside.resolve("settings.cfg")));
        } finally {
            FileSystemFaults.deleteReparsePoint(point.link());
        }
    }

    @Test
    void firstWriteCreatesOwnerOnlyRootAndWrittenDocumentsAre0600With0700Parents() throws Exception {
        assumePosixAvailable(temporary);
        final Path root = temporary.resolve("config");
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(root);

        assertTrue(Files.notExists(root));
        store.writeAtomic("plugin/webdav.cfg", document("line=value"));

        assertEquals(DIR_OWNER_ONLY, Files.getPosixFilePermissions(root));

        final Path file = root.resolve("plugin/webdav.cfg");
        final Path parent = file.getParent();
        assertTrue(Files.isRegularFile(file));
        assertEquals(DIR_OWNER_ONLY, Files.getPosixFilePermissions(parent));
        assertEquals(FILE_OWNER_ONLY, Files.getPosixFilePermissions(file));

        final Optional<StoredDocument> stored = store.read("plugin/webdav.cfg");
        assertTrue(stored.isPresent());
        assertEquals("value", stored.orElseThrow().encodedValues().get("line"));
    }

    @Test
    void existingInsecurePathIsTightenedBeforeRead() throws Exception {
        assumePosixAvailable(temporary);
        final Path root = temporary.resolve("config");
        final Path pluginDir = root.resolve("plugin");
        Files.createDirectories(pluginDir);
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwxr-xr-x"));
        Files.setPosixFilePermissions(pluginDir, PosixFilePermissions.fromString("rwxr-xr-x"));
        final Path insecure = pluginDir.resolve("webdav.cfg");
        Files.writeString(insecure, encode(document("password=secret")));
        Files.setPosixFilePermissions(insecure, PosixFilePermissions.fromString("rw-r--r--"));

        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(root);

        final Optional<StoredDocument> stored = store.read("plugin/webdav.cfg");

        assertTrue(stored.isPresent(), "existing config must remain readable after tightening");
        assertEquals("secret", stored.orElseThrow().encodedValues().get("password"));
        assertEquals(FILE_OWNER_ONLY, Files.getPosixFilePermissions(insecure));
        assertEquals(DIR_OWNER_ONLY, Files.getPosixFilePermissions(pluginDir));
        assertEquals(DIR_OWNER_ONLY, Files.getPosixFilePermissions(root));
    }

    @Test
    void replacingAnInsecureExistingFileLeavesOwnerOnlyAndReadable() throws Exception {
        assumePosixAvailable(temporary);
        final Path root = temporary.resolve("config");
        final Path pluginDir = root.resolve("plugin");
        Files.createDirectories(pluginDir);
        final Path existing = pluginDir.resolve("webdav.cfg");
        Files.writeString(existing, encode(document("old=1")));
        Files.setPosixFilePermissions(existing, PosixFilePermissions.fromString("rw-r--r--"));
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwxr-xr-x"));
        Files.setPosixFilePermissions(pluginDir, PosixFilePermissions.fromString("rwxr-xr-x"));

        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(root);
        store.writeAtomic("plugin/webdav.cfg", document("new=2"));

        assertEquals(FILE_OWNER_ONLY, Files.getPosixFilePermissions(existing));
        assertTrue(
                Files.readString(existing).contains("bmV3:Mg"),
                "replacement must have atomically replaced the file content");
        final Optional<StoredDocument> stored = store.read("plugin/webdav.cfg");
        assertEquals("2", stored.orElseThrow().encodedValues().get("new"));
    }

    @Test
    void recoveryPointsAreOwnerOnlyAndHoldTheExactDocumentBytes() throws Exception {
        assumePosixAvailable(temporary);
        final Path root = temporary.resolve("config");
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(root);
        store.writeAtomic("plugin/webdav.cfg", document("password=secret"));
        final Path document = root.resolve("plugin/webdav.cfg");
        final byte[] original = Files.readAllBytes(document);

        final Path point = store.recordRecoveryPoint(
                "plugin/webdav.cfg", store.read("plugin/webdav.cfg").orElseThrow());

        assertArrayEquals(original, Files.readAllBytes(point), "a recovery point is the pre-migration document");
        assertEquals(FILE_OWNER_ONLY, Files.getPosixFilePermissions(point), "recovery points carry the same secrets");
        assertEquals(DIR_OWNER_ONLY, Files.getPosixFilePermissions(point.getParent()));
        assertEquals(DIR_OWNER_ONLY, Files.getPosixFilePermissions(root));
    }

    @Test
    void malformedDocumentsStillFailAfterOwnerOnlyEnforcement() throws Exception {
        assumePosixAvailable(temporary);
        final Path root = temporary.resolve("config");
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(root);
        store.writeAtomic("plugin/valid.cfg", document("k=v"));

        final Path invalid = root.resolve("plugin/bad.cfg");
        Files.writeString(invalid, "not-a-typed-config\n");
        Files.setPosixFilePermissions(invalid, PosixFilePermissions.fromString("rw-r--r--"));

        boolean failed = false;
        try {
            store.read("plugin/bad.cfg");
        } catch (java.io.IOException expected) {
            failed = true;
        }
        assertTrue(failed, "malformed input must still fail closed");
        assertEquals(FILE_OWNER_ONLY, Files.getPosixFilePermissions(invalid));
    }

    @Test
    void aclOwnerEntryRetainsTheWindowsSynchronizePermission() {
        final Set<AclEntryPermission> permissions =
                TypedConfigDocumentStore.ownerOnlyEntry(() -> "owner", false).permissions();
        assertTrue(permissions.contains(AclEntryPermission.SYNCHRONIZE));
        assertTrue(permissions.contains(AclEntryPermission.READ_ACL));
        assertTrue(permissions.contains(AclEntryPermission.WRITE_ACL));
        assertTrue(permissions.contains(AclEntryPermission.DELETE));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void windowsWrittenDocumentGrantsAclInspectionAndReplacementPermissions() throws Exception {
        final Path root = temporary.resolve("config");
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(root);
        store.writeAtomic("plugin/layout.cfg", document("k=v1"));
        store.writeAtomic("plugin/layout.cfg", document("k=v2"));

        final Path file = root.resolve("plugin/layout.cfg");
        final AclFileAttributeView fileAcl = Files.getFileAttributeView(file, AclFileAttributeView.class);
        final AclFileAttributeView rootAcl = Files.getFileAttributeView(root, AclFileAttributeView.class);
        Assumptions.assumeTrue(fileAcl != null && rootAcl != null, "ACL view unavailable");

        final List<AclEntry> fileEntries = fileAcl.getAcl();
        assertFalse(fileEntries.isEmpty());
        for (final AclEntry entry : fileEntries) {
            assertTrue(entry.permissions().contains(AclEntryPermission.READ_ACL));
            assertTrue(entry.permissions().contains(AclEntryPermission.WRITE_ACL));
            assertTrue(entry.permissions().contains(AclEntryPermission.DELETE));
            assertTrue(entry.permissions().contains(AclEntryPermission.SYNCHRONIZE));
        }
        final List<AclEntry> rootEntries = rootAcl.getAcl();
        assertFalse(rootEntries.isEmpty());
        for (final AclEntry entry : rootEntries) {
            assertTrue(entry.permissions().contains(AclEntryPermission.READ_ACL));
            assertTrue(entry.permissions().contains(AclEntryPermission.WRITE_ACL));
            assertTrue(entry.permissions().contains(AclEntryPermission.DELETE));
            assertTrue(entry.permissions().contains(AclEntryPermission.DELETE_CHILD));
        }
        assertEquals(
                "v2",
                store.read("plugin/layout.cfg").orElseThrow().encodedValues().get("k"));
    }

    @Test
    void unsupportedFileSystemFailsClosedAtFirstWriteWithoutCreatingInsecureData() throws Exception {
        final Path archive = temporary.resolve("unsupported-model.zip");
        try (FileSystem zip = FileSystems.newFileSystem(archive, Map.of("create", "true"))) {
            final Path root = zip.getPath("/config");
            final TypedConfigDocumentStore store = new TypedConfigDocumentStore(root);
            boolean failed = false;
            try {
                store.writeAtomic("plugin/webdav.cfg", document("line=value"));
            } catch (java.io.IOException expected) {
                failed = true;
            }
            assertTrue(failed, "a file system exposing neither POSIX nor ACL controls must fail closed");
            assertTrue(Files.notExists(root.resolve("plugin/webdav.cfg")));
        }
    }

    @Test
    void cacheHitSkipsTightenTreeWhileStatChangeAndFailedReadInvalidateCache() throws Exception {
        assumePosixAvailable(temporary);
        final Path root = temporary.resolve("config-cache");
        final TypedConfigDocumentStore store = new TypedConfigDocumentStore(root);
        store.writeAtomic("plugin/cache.cfg", document("k=v1"));

        final Path file = root.resolve("plugin/cache.cfg");
        // Backdate mtime past the racy-stat settle window and warm a settled cache entry.
        Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis() - SETTLED_MTIME_OFFSET_MS));
        assertEquals(
                "v1",
                store.read("plugin/cache.cfg").orElseThrow().encodedValues().get("k"));

        // Preserve (mtime, size, fileKey) while loosening permissions to confirm a settled cache hit skips tightenTree.
        Files.setPosixFilePermissions(file, FILE_GROUP_WORLD_READ);
        final Optional<StoredDocument> cached = store.read("plugin/cache.cfg");
        assertEquals("v1", cached.orElseThrow().encodedValues().get("k"));
        assertEquals(
                FILE_GROUP_WORLD_READ,
                Files.getPosixFilePermissions(file),
                "cache hit must skip tightenTree permission walk");

        // Trigger a stat fingerprint change to confirm re-read restores owner-only permissions.
        Files.writeString(file, encode(document("k=v2-updated")));
        Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis() + UPDATED_MTIME_OFFSET_MS));
        final Optional<StoredDocument> refreshed = store.read("plugin/cache.cfg");
        assertEquals("v2-updated", refreshed.orElseThrow().encodedValues().get("k"));
        assertEquals(FILE_OWNER_ONLY, Files.getPosixFilePermissions(file), "stat change must re-run tightenTree");

        // Confirm writeAtomic refreshes the cache immediately.
        store.writeAtomic("plugin/cache.cfg", document("k=v3"));
        assertEquals(
                "v3",
                store.read("plugin/cache.cfg").orElseThrow().encodedValues().get("k"));

        // Confirm file corruption invalidates the cache and fails closed.
        Files.writeString(file, "corrupt\n");
        Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis() + CORRUPTED_MTIME_OFFSET_MS));
        assertThrows(java.io.IOException.class, () -> store.read("plugin/cache.cfg"));
    }

    private static StoredDocument document(final String encodedPair) {
        final String[] parts = encodedPair.split("=", 2);
        return new StoredDocument(1, 0, Map.of(parts[0], parts[1]));
    }

    /** Produces a canonical image through the production codec instead of a hand encoder. */
    private static String encode(final StoredDocument document) {
        return TypedConfigDocumentCodec.encode(document);
    }
}
