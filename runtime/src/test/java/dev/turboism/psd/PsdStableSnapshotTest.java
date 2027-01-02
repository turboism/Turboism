package dev.turboism.psd;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Filesystem fixtures only; arbitrary test bytes do not constitute valid PSD or host evidence. */
class PsdStableSnapshotTest {
    @TempDir
    Path root;

    @Test
    void copiesIntoPrivateRevisionSubdirectoryWithOriginalBasenameSyncedMtimeAndDigest() throws Exception {
        final PsdTemporaryFile allocation = PsdTemporaryFile.createIn(root);
        allocation.useSourceName("character_v2.psd");
        final byte[] bytes = new byte[150_003];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) (i * 31);
        final Path source = allocation.validatedPath();
        Files.write(source, bytes);
        final java.nio.file.attribute.FileTime expectedMtime =
                java.nio.file.attribute.FileTime.fromMillis(1_700_000_123_000L);
        Files.setLastModifiedTime(source, expectedMtime);

        final var snapshot = PsdStableSnapshot.capture(allocation);
        assertNotEquals(source, snapshot.path());
        assertEquals(source.getParent(), snapshot.path().getParent().getParent());
        assertTrue(
                snapshot.path().getParent().getFileName().toString().startsWith("revision-"),
                "staged snapshot must reside in a dedicated revision-<random>/ subdirectory");
        assertEquals(
                allocation.fileName(),
                snapshot.path().getFileName().toString(),
                "staged snapshot must preserve the allocation's safe original basename");
        assertEquals(
                expectedMtime.toMillis(),
                snapshot.path().toFile().lastModified(),
                "staged snapshot must synchronize source lastModifiedTime at millisecond granularity");
        if (Files.getFileStore(snapshot.path()).supportsFileAttributeView("posix")) {
            assertEquals(
                    java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"),
                    Files.getPosixFilePermissions(snapshot.path().getParent()));
            assertEquals(
                    java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"),
                    Files.getPosixFilePermissions(snapshot.path()));
        }
        assertArrayEquals(bytes, Files.readAllBytes(snapshot.path()));
        assertArrayEquals(bytes, Files.readAllBytes(source));
        assertEquals(bytes.length, snapshot.size());
        assertEquals(
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), snapshot.sha256());
    }

    @Test
    void laterAtomicSaveDoesNotRewriteExistingStage() throws Exception {
        final PsdTemporaryFile allocation = PsdTemporaryFile.createIn(root);
        final Path live = allocation.validatedPath();
        Files.writeString(live, "first fixture");
        final var first = PsdStableSnapshot.capture(allocation);
        final Path replacement = Files.writeString(root.resolve("replacement"), "second fixture");
        Files.move(replacement, live, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        final var second = PsdStableSnapshot.capture(allocation);
        assertNotEquals(first.path(), second.path());
        assertNotEquals(first.sha256(), second.sha256());
        assertEquals("first fixture", Files.readString(first.path()));
        assertEquals("second fixture", Files.readString(second.path()));
        assertEquals("second fixture", Files.readString(live));
    }

    @Test
    void rejectsEmptyInputWithoutAllocatingAStage() throws Exception {
        final PsdTemporaryFile allocation = PsdTemporaryFile.createIn(root);
        final Path live = allocation.validatedPath();
        assertThrows(IOException.class, () -> PsdStableSnapshot.capture(allocation));
        try (var files = Files.list(live.getParent())) {
            assertEquals(1, files.count());
        }
        assertTrue(Files.exists(live));
    }

    @Test
    void enforcesBoundWithoutIncreasingApprovedLimit() throws Exception {
        final PsdTemporaryFile allocation = PsdTemporaryFile.createIn(root);
        final byte[] bytes = new byte[1025];
        Arrays.fill(bytes, (byte) 7);
        Files.write(allocation.validatedPath(), bytes);
        assertThrows(IOException.class, () -> PsdStableSnapshot.capture(allocation, 1024));
        assertEquals(1025, PsdStableSnapshot.capture(allocation, 1025).size());
        assertThrows(IllegalArgumentException.class, () -> PsdStableSnapshot.capture(allocation, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> PsdStableSnapshot.capture(allocation, PsdStableSnapshot.MAX_BYTES + 1));
        assertArrayEquals(bytes, Files.readAllBytes(allocation.validatedPath()));
    }

    @Test
    void refusesLiveSymlinkAndDoesNotModifyOutsideTarget() throws Exception {
        final PsdTemporaryFile allocation = PsdTemporaryFile.createIn(root);
        final Path live = allocation.validatedPath();
        final Path original = live.resolveSibling("retained-original.psd");
        Files.move(live, original);
        final Path outside = Files.writeString(root.resolve("outside"), "private fixture");
        Files.createSymbolicLink(live, outside);
        assertThrows(IOException.class, () -> PsdStableSnapshot.capture(allocation));
        assertEquals("private fixture", Files.readString(outside));
        assertTrue(Files.exists(original));
    }

    @Test
    void equalBytesYieldSameDigestButSeparateRetainedArtifacts() throws Exception {
        final PsdTemporaryFile allocation = PsdTemporaryFile.createIn(root);
        Files.writeString(allocation.validatedPath(), "unchanged fixture");
        final var first = PsdStableSnapshot.capture(allocation);
        final var second = PsdStableSnapshot.capture(allocation);
        assertEquals(first.sha256(), second.sha256());
        assertNotEquals(first.path(), second.path());
        assertTrue(Files.exists(first.path()));
        assertTrue(Files.exists(second.path()));
    }

    @Test
    void digestIfMetadataChangedSkipsFileReadsWhenMetadataIsUnchanged() throws Exception {
        final PsdTemporaryFile allocation = PsdTemporaryFile.createIn(root);
        Files.writeString(allocation.validatedPath(), "baseline fixture");
        final var baseline = PsdStableSnapshot.capture(allocation);
        assertNotNull(baseline.sourceMetadata());
        assertEquals(PsdStableSnapshot.metadataOf(allocation), baseline.sourceMetadata());

        final var reads = new java.util.concurrent.atomic.AtomicInteger();
        assertTrue(
                PsdStableSnapshot.digestIfMetadataChanged(allocation, baseline.sourceMetadata(), reads::incrementAndGet)
                        .isEmpty());
        assertEquals(0, reads.get(), "unchanged metadata must skip FileChannel reads and SHA-256");

        Files.writeString(allocation.validatedPath(), "updated fixture with different size");
        final var verified = PsdStableSnapshot.digestIfMetadataChanged(
                        allocation, baseline.sourceMetadata(), reads::incrementAndGet)
                .orElseThrow();
        assertEquals(1, reads.get(), "changed metadata must compute SHA-256 exactly once");
        assertNotEquals(baseline.sha256(), verified.sha256());
        assertEquals(PsdStableSnapshot.digestOf(allocation), verified.sha256());

        assertTrue(PsdStableSnapshot.digestIfMetadataChanged(allocation, verified.metadata(), reads::incrementAndGet)
                .isEmpty());
        assertEquals(1, reads.get(), "re-checking with updated metadata must again skip hashing");
    }

    @Test
    void captureIfMetadataChangedSkipsReadsAndTempFilesWhenMetadataIsUnchanged() throws Exception {
        final PsdTemporaryFile allocation = PsdTemporaryFile.createIn(root);
        final Path live = allocation.validatedPath();
        Files.writeString(live, "baseline fixture");
        final var baseline = PsdStableSnapshot.capture(allocation);
        final long initialFileCount = countFiles(live.getParent());

        final var reads = new java.util.concurrent.atomic.AtomicInteger();
        assertTrue(PsdStableSnapshot.captureIfMetadataChanged(
                        allocation, baseline.sourceMetadata(), reads::incrementAndGet)
                .isEmpty());
        assertEquals(0, reads.get(), "unchanged metadata must skip FileChannel reads and SHA-256");
        assertEquals(initialFileCount, countFiles(live.getParent()), "unchanged metadata must not create a temp stage");

        Files.writeString(live, "updated fixture with different size");
        final var staged = PsdStableSnapshot.captureIfMetadataChanged(
                        allocation, baseline.sourceMetadata(), reads::incrementAndGet)
                .orElseThrow();
        assertEquals(1, reads.get(), "changed metadata must read and hash source exactly once");
        assertEquals(initialFileCount + 1, countFiles(live.getParent()), "changed metadata must create one stage file");
        assertNotEquals(baseline.path(), staged.path());
        assertNotEquals(baseline.sha256(), staged.sha256());
        assertEquals("updated fixture with different size", Files.readString(staged.path()));
        assertEquals(PsdStableSnapshot.digestOf(allocation), staged.sha256());
        assertEquals(PsdStableSnapshot.metadataOf(allocation), staged.sourceMetadata());

        assertTrue(
                PsdStableSnapshot.captureIfMetadataChanged(allocation, staged.sourceMetadata(), reads::incrementAndGet)
                        .isEmpty());
        assertEquals(1, reads.get(), "re-checking with updated metadata must again skip staging and hashing");
        assertEquals(initialFileCount + 1, countFiles(live.getParent()), "re-checking must not create extra stages");
    }

    @Test
    void captureIfMetadataChangedRejectsConcurrentModification() throws Exception {
        final PsdTemporaryFile allocation = PsdTemporaryFile.createIn(root);
        final Path live = allocation.validatedPath();
        Files.writeString(live, "initial-content");
        final var baseline = PsdStableSnapshot.capture(allocation);

        Files.writeString(live, "updated-before-race");
        assertThrows(
                IOException.class,
                () -> PsdStableSnapshot.captureIfMetadataChanged(allocation, baseline.sourceMetadata(), () -> {
                    try {
                        Files.writeString(live, "mutated-during-single-pass-capture-longer");
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }));
    }

    @Test
    void captureIfMetadataChangedEnforcesBoundWithoutIncreasingApprovedLimit() throws Exception {
        final PsdTemporaryFile allocation = PsdTemporaryFile.createIn(root);
        final Path live = allocation.validatedPath();
        final byte[] bytes = new byte[1025];
        Arrays.fill(bytes, (byte) 7);
        Files.write(live, bytes);
        final long initialFileCount = countFiles(live.getParent());

        assertThrows(IOException.class, () -> PsdStableSnapshot.captureIfMetadataChanged(allocation, null, 1024));
        assertEquals(initialFileCount, countFiles(live.getParent()), "rejected over-limit file must not create stage");
        assertEquals(
                1025,
                PsdStableSnapshot.captureIfMetadataChanged(allocation, null, 1025)
                        .orElseThrow()
                        .size());
        assertThrows(
                IllegalArgumentException.class, () -> PsdStableSnapshot.captureIfMetadataChanged(allocation, null, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> PsdStableSnapshot.captureIfMetadataChanged(allocation, null, PsdStableSnapshot.MAX_BYTES + 1));
    }

    private static long countFiles(final Path directory) throws IOException {
        try (var files = Files.list(directory)) {
            return files.count();
        }
    }
}
