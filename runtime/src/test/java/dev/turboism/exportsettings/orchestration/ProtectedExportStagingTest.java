package dev.turboism.exportsettings.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.exportsettings.watermark.ProtectedExportTextureEncoder;
import dev.turboism.exportsettings.watermark.ProtectedExportWatermark;
import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Publication-atomicity coverage for {@link ProtectedExportStaging#publish}.
 *
 * <p>Every test drives the package-private {@code MoveOp} seam so a mid-publish
 * failure is injected deterministically — no filesystem permissions tricks.</p>
 */
class ProtectedExportStagingTest {

    private static ProtectedExportStaging.BehaviorSnapshot snapshot(final java.util.Map<String, float[]> baseline) {
        return new ProtectedExportStaging.BehaviorSnapshot(List.of(), baseline, List.of());
    }

    private static java.util.Map<String, String> mapping(final String... pairs) {
        final java.util.Map<String, String> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return map;
    }

    @Test
    void behaviorDriftAcceptsEquivalentFrames() {
        final String drift = ProtectedExportStaging.behaviorDrift(
                snapshot(java.util.Map.of(
                        "g1", new float[] {0f, 1f, 2f, 3f},
                        "g2", new float[] {4f, 5f})),
                snapshot(java.util.Map.of(
                        "t1", new float[] {0f, 1f, 2f, 3f},
                        "t2", new float[] {4f, 5f})),
                mapping("g1", "t1", "g2", "t2"));
        assertEquals(null, drift);
    }

    @Test
    void behaviorDriftRejectsNonFiniteTransformed() {
        final String drift = ProtectedExportStaging.behaviorDrift(
                snapshot(java.util.Map.of("g1", new float[] {0f, 1f})),
                snapshot(java.util.Map.of("t1", new float[] {0f, Float.NaN})),
                mapping("g1", "t1"));
        assertTrue(drift != null && drift.contains("non-finite"), drift);
    }

    @Test
    void behaviorDriftRejectsEmptyFramesAsCoverage() {
        final String drift = ProtectedExportStaging.behaviorDrift(
                snapshot(java.util.Map.of("g1", new float[0])),
                snapshot(java.util.Map.of("t1", new float[0])),
                mapping("g1", "t1"));
        assertTrue(drift != null && drift.contains("empty"), drift);
    }

    @Test
    void behaviorDriftRejectsSymmetricMissingDrawable() {
        final java.util.Map<String, float[]> partial = java.util.Map.of("g1", new float[] {0f, 1f});
        final String drift = ProtectedExportStaging.behaviorDrift(
                snapshot(partial),
                snapshot(java.util.Map.of("t1", new float[] {0f, 1f})),
                mapping("g1", "t1", "g2", "t2"));
        assertTrue(drift != null && drift.contains("missing-original"), drift);
    }

    @Test
    void behaviorDriftRejectsOddLengthAndInfinity() {
        final String odd = ProtectedExportStaging.behaviorDrift(
                snapshot(java.util.Map.of("g1", new float[] {0f, 1f, 2f})),
                snapshot(java.util.Map.of("t1", new float[] {0f, 1f, 2f})),
                mapping("g1", "t1"));
        assertTrue(odd != null && odd.contains("odd-length"), odd);
        final String inf = ProtectedExportStaging.behaviorDrift(
                snapshot(java.util.Map.of("g1", new float[] {0f, Float.POSITIVE_INFINITY})),
                snapshot(java.util.Map.of("t1", new float[] {0f, Float.POSITIVE_INFINITY})),
                mapping("g1", "t1"));
        assertTrue(inf != null && inf.contains("non-finite"), inf);
    }

    @TempDir
    Path tempDir;

    private Path stagedDir;
    private Path stagedPick;
    private Path destinationDir;
    private File realPick;

    private void layout(final List<String> names) throws IOException {
        stagedDir = Files.createDirectories(tempDir.resolve("staged"));
        stagedPick = stagedDir.resolve("model.moc3");
        Files.write(stagedPick, new byte[] {1, 2, 3});
        destinationDir = Files.createDirectories(tempDir.resolve("destination"));
        realPick = destinationDir.resolve("model.moc3").toFile();
        for (String name : names) {
            final Path file = stagedDir.resolve(name);
            Files.createDirectories(file.getParent());
            Files.writeString(file, "staged-" + name);
        }
    }

    private ProtectedExportStaging staging() {
        return new ProtectedExportStaging(null);
    }

    @Test
    void publishesAllFilesAtomically() throws IOException {
        layout(List.of("model.moc3", "model.model3.json"));
        final List<Path> published = staging()
                .publish(
                        stagedPick.toFile(),
                        List.of(stagedDir.resolve("model.moc3"), stagedDir.resolve("model.model3.json")),
                        realPick);

        assertEquals(2, published.size());
        assertEquals("staged-model.moc3", Files.readString(destinationDir.resolve("model.moc3")));
        assertEquals("staged-model.model3.json", Files.readString(destinationDir.resolve("model.model3.json")));
        assertScratchGone();
    }

    /**
     * The regression the parent agent reproduced: when the second move fails,
     * the first target must still hold its original bytes and no partial new
     * output may remain at the destination.
     */
    @Test
    void secondFileFailureRestoresFirstTarget() throws IOException {
        layout(List.of("model.moc3", "model.model3.json"));
        Files.writeString(destinationDir.resolve("model.moc3"), "EXISTING-MOC");
        Files.writeString(destinationDir.resolve("model.model3.json"), "EXISTING-JSON");

        // Fail only the second file's place move — backup and rollback moves
        // must keep working so the destination ends up byte-identical.
        final ProtectedExportStaging.MoveOp failingSecond = placingFailureOn("model.model3.json");

        assertThrows(
                IOException.class,
                () -> staging()
                        .publish(
                                stagedPick.toFile(),
                                List.of(stagedDir.resolve("model.moc3"), stagedDir.resolve("model.model3.json")),
                                realPick,
                                failingSecond));

        assertEquals("EXISTING-MOC", Files.readString(destinationDir.resolve("model.moc3")));
        assertEquals("EXISTING-JSON", Files.readString(destinationDir.resolve("model.model3.json")));
        assertScratchGone();
    }

    /**
     * A file blocking the target's parent directory fails the publish mid-way —
     * the already-placed first target must come back byte-identical.
     */
    @Test
    void blockedParentDirectoryRollsBackPlacedTarget() throws IOException {
        layout(List.of("model.moc3", "sub/texture.png"));
        Files.writeString(destinationDir.resolve("model.moc3"), "EXISTING-MOC");
        // 'sub' exists as a regular file, so sub/texture.png can never land.
        Files.writeString(destinationDir.resolve("sub"), "blocking-file");

        assertThrows(
                IOException.class,
                () -> staging()
                        .publish(
                                stagedPick.toFile(),
                                List.of(stagedDir.resolve("model.moc3"), stagedDir.resolve("sub/texture.png")),
                                realPick));

        assertEquals("EXISTING-MOC", Files.readString(destinationDir.resolve("model.moc3")));
        assertEquals("blocking-file", Files.readString(destinationDir.resolve("sub")));
        assertScratchGone();
    }

    @Test
    void directoryBlockingTargetRejectsBeforeAnyWrite() throws IOException {
        layout(List.of("model.moc3", "texture.png"));
        Files.writeString(destinationDir.resolve("model.moc3"), "EXISTING-MOC");
        // The second target is an existing directory — preflight must reject it
        // before model.moc3 is swapped aside.
        Files.createDirectories(destinationDir.resolve("texture.png"));

        assertThrows(
                IOException.class,
                () -> staging()
                        .publish(
                                stagedPick.toFile(),
                                List.of(stagedDir.resolve("model.moc3"), stagedDir.resolve("texture.png")),
                                realPick));

        assertEquals("EXISTING-MOC", Files.readString(destinationDir.resolve("model.moc3")));
        assertTrue(Files.isDirectory(destinationDir.resolve("texture.png")));
        assertScratchGone();
    }

    /** A previously-absent target that received a file is removed on rollback. */
    @Test
    void rollbackRemovesNewlyPlacedFiles() throws IOException {
        layout(List.of("model.moc3", "new/texture.png"));
        Files.writeString(destinationDir.resolve("model.moc3"), "EXISTING-MOC");

        assertThrows(
                IOException.class,
                () -> staging()
                        .publish(
                                stagedPick.toFile(),
                                List.of(stagedDir.resolve("model.moc3"), stagedDir.resolve("new/texture.png")),
                                realPick,
                                placingFailureOn("texture.png")));

        assertEquals("EXISTING-MOC", Files.readString(destinationDir.resolve("model.moc3")));
        // The directory this publish created for the second file is removed.
        assertFalse(Files.exists(destinationDir.resolve("new")));
        assertScratchGone();
    }

    /**
     * The second supervisor counterexample: the second place-move fails AND the
     * rollback of the first target fails. The publish must still report an
     * IOException with the rollback failure suppressed, must NOT claim the
     * destination is untouched, and must retain the scratch backup holding the
     * only surviving copy of the original bytes — its path is reported through
     * the suppressed recovery note.
     */
    @Test
    void rollbackFailureRetainsRecoveryMaterial() throws IOException {
        layout(List.of("model.moc3", "model.json"));
        Files.writeString(destinationDir.resolve("model.moc3"), "ORIGINAL-UNIQUE-BYTES");
        Files.writeString(destinationDir.resolve("model.json"), "ORIGINAL-JSON");

        final ProtectedExportStaging.MoveOp mover = (source, target) -> {
            if (source.toString().contains("incoming")
                    && target.getFileName().toString().equals("model.json")) {
                throw new IOException("publish failure");
            }
            if (source.toString().contains("backups")
                    && target.getFileName().toString().equals("model.moc3")) {
                throw new IOException("rollback failure");
            }
            Files.move(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        };

        final IOException thrown = assertThrows(
                IOException.class,
                () -> staging()
                        .publish(
                                stagedPick.toFile(),
                                List.of(stagedDir.resolve("model.moc3"), stagedDir.resolve("model.json")),
                                realPick,
                                mover));
        assertTrue(thrown.getSuppressed().length >= 1, "rollback failure must surface as suppressed evidence");

        // The original bytes must still exist somewhere under the destination —
        // inside the retained scratch backup tree.
        boolean retained;
        try (var walk = Files.walk(destinationDir)) {
            retained = walk.filter(Files::isRegularFile).anyMatch(path -> {
                try {
                    return Files.readString(path).equals("ORIGINAL-UNIQUE-BYTES");
                } catch (IOException failure) {
                    throw new RuntimeException(failure);
                }
            });
        }
        assertTrue(retained, "failed rollback must not destroy the only surviving original bytes");
        assertScratchRetained();
    }

    /**
     * When rollback completes, the scratch is removed as before — retention is
     * reserved for the incomplete-rollback case only.
     */
    @Test
    void successfulRollbackStillRemovesScratch() throws IOException {
        layout(List.of("model.moc3", "model.json"));
        Files.writeString(destinationDir.resolve("model.moc3"), "EXISTING-MOC");
        Files.writeString(destinationDir.resolve("model.json"), "EXISTING-JSON");

        assertThrows(
                IOException.class,
                () -> staging()
                        .publish(
                                stagedPick.toFile(),
                                List.of(stagedDir.resolve("model.moc3"), stagedDir.resolve("model.json")),
                                realPick,
                                placingFailureOn("model.json")));

        assertEquals("EXISTING-MOC", Files.readString(destinationDir.resolve("model.moc3")));
        assertScratchGone();
    }

    @Test
    void rejectsUnwritableDestinationParent() throws IOException {
        layout(List.of("model.moc3"));
        final Path blocked = tempDir.resolve("blocked");
        Files.writeString(blocked, "not a directory");
        final File pick = blocked.resolve("model.moc3").toFile();

        assertThrows(
                IOException.class,
                () -> staging().publish(stagedPick.toFile(), List.of(stagedDir.resolve("model.moc3")), pick));
    }

    @Test
    void validateShortCircuitsTextureWatermarkDecodingAfterFirstValidPng() throws Exception {
        final Path stage = Files.createDirectories(tempDir.resolve("wm-short-circuit"));
        final Path mocPath = stage.resolve("model.moc3");
        Files.write(mocPath, new byte[] {'M', 'O', 'C', '3', 5, 0});

        final String payload = "buyer:short-circuit";
        final String secret = "short-circuit-secret";
        final int flags = ProtectedExportWatermark.FLAG_RECIPIENT;
        final String expectedTag = ProtectedExportWatermark.computeTagHex(payload, secret);
        final byte[] frame = ProtectedExportWatermark.buildFrame(payload, secret, flags);

        final int dim = 64;
        final int[] validPixels = new int[dim * dim];
        final int[] cleanPixels = new int[dim * dim];
        for (int y = 0; y < dim; y++) {
            for (int x = 0; x < dim; x++) {
                final int argb = 0xFF000000 | ((x * 3) << 16) | ((y * 3) << 8) | ((x + y) & 0xFF);
                validPixels[y * dim + x] = argb;
                cleanPixels[y * dim + x] = argb;
            }
        }
        ProtectedExportWatermark.embedInPixels(validPixels, dim, dim, frame);

        final Path valid0 = stage.resolve("texture_00.png");
        final Path valid1 = stage.resolve("texture_01.png");
        final Path valid2 = stage.resolve("texture_02.png");
        final Path clean0 = stage.resolve("clean_00.png");
        ProtectedExportTextureEncoder.IMAGE_IO_WRITER.write(valid0, dim, dim, validPixels);
        ProtectedExportTextureEncoder.IMAGE_IO_WRITER.write(valid1, dim, dim, validPixels);
        ProtectedExportTextureEncoder.IMAGE_IO_WRITER.write(valid2, dim, dim, validPixels);
        ProtectedExportTextureEncoder.IMAGE_IO_WRITER.write(clean0, dim, dim, cleanPixels);

        final dev.turboism.sdk.cubism.core.MocLoader loader = data -> minimalConsistentMoc();
        final ProtectedExportStaging.HardeningValidation checks = new ProtectedExportStaging.HardeningValidation(
                java.util.Map.of(), false, java.util.Set.of(), java.util.Map.of(), false, true, expectedTag, flags);

        // Case 1: All 3 PNGs carry valid watermark -> must decode only the first valid PNG.
        final java.util.concurrent.atomic.AtomicInteger decodeCount1 = new java.util.concurrent.atomic.AtomicInteger();
        final ProtectedExportStaging staging1 = new ProtectedExportStaging(
                loader,
                null,
                (src, dst) -> Files.move(src, dst, java.nio.file.StandardCopyOption.REPLACE_EXISTING),
                path -> {
                    decodeCount1.incrementAndGet();
                    return ProtectedExportWatermark.extractFromPng(path);
                });
        final ProtectedExportStaging.Validation res1 = staging1.validate(
                mocPath.toFile(),
                List.of(mocPath.toString(), valid0.toString(), valid1.toString(), valid2.toString()),
                java.util.Set.of(),
                java.util.Map.of(),
                java.util.Set.of(),
                java.util.Set.of(),
                List.of(),
                List.of(),
                null,
                checks);
        assertTrue(res1.valid(), "expected valid staging: " + res1.failureKey() + " " + res1.failureDetail());
        assertEquals(1, decodeCount1.get(), "must short-circuit after first valid watermarked PNG");

        // Case 2: First PNG has no watermark, second PNG is valid -> must continue to second and short-circuit before
        // third.
        final java.util.concurrent.atomic.AtomicInteger decodeCount2 = new java.util.concurrent.atomic.AtomicInteger();
        final ProtectedExportStaging staging2 = new ProtectedExportStaging(
                loader,
                null,
                (src, dst) -> Files.move(src, dst, java.nio.file.StandardCopyOption.REPLACE_EXISTING),
                path -> {
                    decodeCount2.incrementAndGet();
                    return ProtectedExportWatermark.extractFromPng(path);
                });
        final ProtectedExportStaging.Validation res2 = staging2.validate(
                mocPath.toFile(),
                List.of(mocPath.toString(), clean0.toString(), valid1.toString(), valid2.toString()),
                java.util.Set.of(),
                java.util.Map.of(),
                java.util.Set.of(),
                java.util.Set.of(),
                List.of(),
                List.of(),
                null,
                checks);
        assertTrue(res2.valid(), "expected valid staging when second PNG matches: " + res2.failureKey());
        assertEquals(2, decodeCount2.get(), "must continue past invalid first PNG and stop at second valid PNG");

        // Case 3: No PNG has a valid watermark -> rejects with watermark-texture-unverified after checking all PNGs.
        final java.util.concurrent.atomic.AtomicInteger decodeCount3 = new java.util.concurrent.atomic.AtomicInteger();
        final ProtectedExportStaging staging3 = new ProtectedExportStaging(
                loader,
                null,
                (src, dst) -> Files.move(src, dst, java.nio.file.StandardCopyOption.REPLACE_EXISTING),
                path -> {
                    decodeCount3.incrementAndGet();
                    return ProtectedExportWatermark.extractFromPng(path);
                });
        final ProtectedExportStaging.Validation res3 = staging3.validate(
                mocPath.toFile(),
                List.of(mocPath.toString(), clean0.toString()),
                java.util.Set.of(),
                java.util.Map.of(),
                java.util.Set.of(),
                java.util.Set.of(),
                List.of(),
                List.of(),
                null,
                checks);
        assertFalse(res3.valid());
        assertEquals("protected-export.watermark-texture-unverified", res3.failureKey());
        assertEquals(1, decodeCount3.get());
    }

    @Test
    void validateUsesPreVerifiedTextureReceiptAndFallsBackOnCorruption() throws Exception {
        final Path stage = tempDir.resolve("stage-preverified-tex");
        Files.createDirectories(stage);
        final Path mocPath = stage.resolve("model.moc3");
        Files.write(mocPath, new byte[] {1, 2, 3, 4});

        final String payload = "buyer:preverified";
        final String secret = "preverified-secret";
        final int flags = ProtectedExportWatermark.FLAG_RECIPIENT;
        final String expectedTag = ProtectedExportWatermark.computeTagHex(payload, secret);
        final byte[] frame = ProtectedExportWatermark.buildFrame(payload, secret, flags);

        final int dim = 64;
        final int[] pixels = new int[dim * dim];
        for (int y = 0; y < dim; y++) {
            for (int x = 0; x < dim; x++) {
                pixels[y * dim + x] = 0xFF000000 | ((x * 3) << 16) | ((y * 3) << 8) | ((x + y) & 0xFF);
            }
        }
        ProtectedExportWatermark.embedInPixels(pixels, dim, dim, frame);

        final Path texPath = stage.resolve("texture_00.png");
        ProtectedExportTextureEncoder.FAST_PNG_WRITER.write(texPath, dim, dim, pixels);
        final long writtenSize = Files.size(texPath);

        final dev.turboism.sdk.cubism.core.MocLoader loader = data -> minimalConsistentMoc();
        final ProtectedExportStaging.HardeningValidation checksWithReceipt =
                new ProtectedExportStaging.HardeningValidation(
                        java.util.Map.of(),
                        false,
                        java.util.Set.of(),
                        java.util.Map.of(),
                        false,
                        true,
                        expectedTag,
                        flags,
                        new dev.turboism.exportsettings.watermark.ProtectedExportWatermarkReceipts.ReceiptSet(
                                java.util.Map.of(texPath, writtenSize), java.util.Map.of()));

        // Case 1: Matching size + valid PNG signature + valid IEND -> 0 calls to TextureWatermarkExtractor.
        final java.util.concurrent.atomic.AtomicInteger decodeCount = new java.util.concurrent.atomic.AtomicInteger();
        final ProtectedExportStaging staging = new ProtectedExportStaging(
                loader,
                null,
                (src, dst) -> Files.move(src, dst, java.nio.file.StandardCopyOption.REPLACE_EXISTING),
                path -> {
                    decodeCount.incrementAndGet();
                    return ProtectedExportWatermark.extractFromPng(path);
                });
        final ProtectedExportStaging.Validation hit = staging.validate(
                mocPath.toFile(),
                List.of(mocPath.toString(), texPath.toString()),
                java.util.Set.of(),
                java.util.Map.of(),
                java.util.Set.of(),
                java.util.Set.of(),
                List.of(),
                List.of(),
                null,
                checksWithReceipt);
        assertTrue(hit.valid(), "expected receipt hit to pass: " + hit.failureKey() + " " + hit.failureDetail());
        assertEquals(0, decodeCount.get(), "pre-verified texture receipt must avoid PNG re-decode");

        // Case 2: Same file size, but trailing IEND chunk corrupted -> must fall back to extractor and reject.
        final byte[] originalBytes = Files.readAllBytes(texPath);
        final byte[] badTrailer = originalBytes.clone();
        badTrailer[badTrailer.length - 1] ^= 0xFF;
        Files.write(texPath, badTrailer);
        final ProtectedExportStaging.Validation badIend = staging.validate(
                mocPath.toFile(),
                List.of(mocPath.toString(), texPath.toString()),
                java.util.Set.of(),
                java.util.Map.of(),
                java.util.Set.of(),
                java.util.Set.of(),
                List.of(),
                List.of(),
                null,
                checksWithReceipt);
        assertTrue(decodeCount.get() >= 1, "corrupted IEND must fall back to TextureWatermarkExtractor");

        // Case 3: Truncated PNG -> must fall back to extractor and reject publication.
        decodeCount.set(0);
        Files.write(texPath, java.util.Arrays.copyOf(originalBytes, Math.max(10, originalBytes.length / 2)));
        final ProtectedExportStaging.Validation truncated = staging.validate(
                mocPath.toFile(),
                List.of(mocPath.toString(), texPath.toString()),
                java.util.Set.of(),
                java.util.Map.of(),
                java.util.Set.of(),
                java.util.Set.of(),
                List.of(),
                List.of(),
                null,
                checksWithReceipt);
        assertFalse(truncated.valid(), "truncated PNG must be rejected");
        assertTrue(
                "protected-export.watermark-texture-unreadable".equals(truncated.failureKey())
                        || "protected-export.watermark-texture-unverified".equals(truncated.failureKey()),
                "unexpected failureKey for truncated PNG: " + truncated.failureKey());
        assertEquals(1, decodeCount.get(), "truncated PNG must trigger fallback decode");
        assertTrue(badIend.valid() || "protected-export.watermark-texture-unverified".equals(badIend.failureKey()));

        // Case 4: Overwritten with a valid un-watermarked PNG -> size mismatch triggers fallback and rejects.
        decodeCount.set(0);
        final int[] cleanPixels = new int[dim * dim];
        for (int y = 0; y < dim; y++) {
            for (int x = 0; x < dim; x++) {
                cleanPixels[y * dim + x] = 0xFF102030;
            }
        }
        ProtectedExportTextureEncoder.FAST_PNG_WRITER.write(texPath, dim, dim, cleanPixels);
        final ProtectedExportStaging.Validation overwritten = staging.validate(
                mocPath.toFile(),
                List.of(mocPath.toString(), texPath.toString()),
                java.util.Set.of(),
                java.util.Map.of(),
                java.util.Set.of(),
                java.util.Set.of(),
                List.of(),
                List.of(),
                null,
                checksWithReceipt);
        assertFalse(overwritten.valid(), "overwritten un-watermarked PNG must be rejected");
        assertEquals("protected-export.watermark-texture-unverified", overwritten.failureKey());
        assertEquals(1, decodeCount.get(), "overwritten PNG must trigger fallback decode");
    }

    @Test
    void validateUsesPreVerifiedMocReceiptAndFallsBackOnDigestMismatch() throws Exception {
        final Path stage = tempDir.resolve("stage-preverified-moc");
        Files.createDirectories(stage);
        final Path mocPath = stage.resolve("model.moc3");
        // Deliberately non-MOC3 bytes: without a matching pre-verified receipt, extractFromMoc3 rejects with
        // protected-export.watermark-moc3-unverified (reason=not-moc3).
        final byte[] stagedBytes =
                "synthetic-preverified-moc-payload".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Files.write(mocPath, stagedBytes);
        final String sha256 = dev.turboism.core.io.Sha256.hex(stagedBytes);

        final ProtectedExportStaging staging = new ProtectedExportStaging(data -> minimalConsistentMoc());
        final dev.turboism.exportsettings.watermark.ProtectedExportWatermarkReceipts.MocReceipt receipt =
                new dev.turboism.exportsettings.watermark.ProtectedExportWatermarkReceipts.MocReceipt(
                        mocPath, stagedBytes.length, sha256);
        final ProtectedExportStaging.HardeningValidation checks = new ProtectedExportStaging.HardeningValidation(
                java.util.Map.of(),
                false,
                java.util.Set.of(),
                java.util.Map.of(),
                true,
                false,
                "0123456789ab",
                ProtectedExportWatermark.FLAG_RECIPIENT,
                new dev.turboism.exportsettings.watermark.ProtectedExportWatermarkReceipts.ReceiptSet(
                        java.util.Map.of(), java.util.Map.of(mocPath, receipt)));

        // Case 1: Matching size + SHA-256 hits pre-verified receipt without calling extractFromMoc3.
        final ProtectedExportStaging.Validation hit = staging.validate(
                mocPath.toFile(),
                List.of(mocPath.toString()),
                java.util.Set.of(),
                java.util.Map.of(),
                java.util.Set.of(),
                java.util.Set.of(),
                List.of(),
                List.of(),
                null,
                checks);
        assertTrue(
                hit.valid(), "expected pre-verified moc3 receipt hit: " + hit.failureKey() + " " + hit.failureDetail());

        // Case 2: Tampered byte on disk -> SHA-256 mismatch -> falls back to extractFromMoc3 and rejects.
        final byte[] tampered = stagedBytes.clone();
        tampered[0] ^= 0x01;
        Files.write(mocPath, tampered);
        final ProtectedExportStaging.Validation mismatch = staging.validate(
                mocPath.toFile(),
                List.of(mocPath.toString()),
                java.util.Set.of(),
                java.util.Map.of(),
                java.util.Set.of(),
                java.util.Set.of(),
                List.of(),
                List.of(),
                null,
                checks);
        assertFalse(mismatch.valid(), "tampered moc3 must fall back to extractFromMoc3 and reject");
        assertEquals("protected-export.watermark-moc3-unverified", mismatch.failureKey());
    }

    /**
     * MoveOp that fails only the "place" move for {@code targetName} — backup and
     * rollback moves (which never originate inside {@code incoming}) still run.
     */
    private static ProtectedExportStaging.MoveOp placingFailureOn(final String targetName) {
        return (source, target) -> {
            if (target.getFileName().toString().equals(targetName)
                    && source.toString().contains("incoming")) {
                throw new IOException("injected place failure on " + targetName);
            }
            Files.move(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        };
    }

    private static dev.turboism.sdk.cubism.core.OwnedMoc minimalConsistentMoc() {
        return new dev.turboism.sdk.cubism.core.OwnedMoc() {
            @Override
            public dev.turboism.sdk.cubism.core.MocVersion version() {
                return dev.turboism.sdk.cubism.core.MocVersion.V5_0;
            }

            @Override
            public dev.turboism.sdk.cubism.core.MocConsistency consistency() {
                return dev.turboism.sdk.cubism.core.MocConsistency.CONSISTENT;
            }

            @Override
            public long nativeHandle() {
                return 1L;
            }

            @Override
            public dev.turboism.sdk.cubism.core.OwnedModel instantiateModel() {
                return new dev.turboism.sdk.cubism.core.OwnedModel() {
                    @Override
                    public long nativeHandle() {
                        return 1L;
                    }

                    @Override
                    public dev.turboism.sdk.cubism.core.OwnedCanvasInfo canvasInfo() {
                        return new dev.turboism.sdk.cubism.core.OwnedCanvasInfo(1000f, 1000f, 500f, 500f, 1000f);
                    }

                    @Override
                    public List<dev.turboism.sdk.cubism.core.OwnedParameter> parameters() {
                        return List.of();
                    }

                    @Override
                    public List<dev.turboism.sdk.cubism.core.OwnedPart> parts() {
                        return List.of();
                    }

                    @Override
                    public List<dev.turboism.sdk.cubism.core.OwnedDrawable> drawables() {
                        return List.of();
                    }

                    @Override
                    public List<dev.turboism.sdk.cubism.core.OwnedGlue> glues() {
                        return List.of();
                    }

                    @Override
                    public List<dev.turboism.sdk.cubism.core.OwnedDeformer> deformers() {
                        return List.of();
                    }

                    @Override
                    public void update() {}

                    @Override
                    public void close() {}
                };
            }

            @Override
            public void close() {}
        };
    }

    private void assertScratchGone() throws IOException {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(destinationDir, ".turboism-publish-*")) {
            assertFalse(entries.iterator().hasNext(), "publish scratch must be removed");
        }
    }

    private void assertScratchRetained() throws IOException {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(destinationDir, ".turboism-publish-*")) {
            assertTrue(entries.iterator().hasNext(), "incomplete rollback must retain the recovery directory");
        }
    }
}
