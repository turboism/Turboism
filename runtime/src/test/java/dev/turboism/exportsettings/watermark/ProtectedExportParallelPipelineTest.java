package dev.turboism.exportsettings.watermark;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.exportsettings.moc3.Moc3ArtMeshMerger;
import dev.turboism.exportsettings.moc3.Moc3Binary;
import dev.turboism.exportsettings.moc3.Moc3UvMaskUtils;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies bounded page-level parallelism, reusable mask/distance-transform workspaces,
 * deterministic multi-page bit-for-bit equivalence, cancellation/interruption handling, and
 * byte-budget admission across protected-export Steps 5, 6.5, and 7.
 */
final class ProtectedExportParallelPipelineTest {

    private static final Instant FIXED_EXPORT_TIME = Instant.parse("2026-04-01T12:00:00Z");
    private static final String WATERMARK_PAYLOAD = "order:parallel-parity-test";
    private static final String WATERMARK_SECRET = "parallel-secret-key";

    @TempDir
    Path tempDir;

    @Test
    void fourPageAndEightPageFullHardeningMatchSerialBaselineBitForBit() throws Exception {
        for (int pageCount : new int[] {4, 8}) {
            verifyMultiPageBitExactParity(pageCount, 512, 6);
        }
    }

    private void verifyMultiPageBitExactParity(final int pageCount, final int atlasSize, final int meshesPerPage)
            throws Exception {
        final MultiPageFixture fixture = buildMultiPageFixture(pageCount, atlasSize, meshesPerPage);
        final String seedKey = "multi-page-seed-" + pageCount;
        final String visibleText = "PROTECTED " + pageCount + "P";
        final String visibleColor = "#E02424";
        final int visibleOpacity = 85;
        final byte[] wmFrame = ProtectedExportWatermark.buildFrame(
                WATERMARK_PAYLOAD, WATERMARK_SECRET, ProtectedExportWatermark.FLAG_RECIPIENT);

        // 1. Serial reference run of Steps 5 -> 6 -> 6.5 -> 7 using maxWorkers = 1.
        final Moc3Binary serialMoc0 = Moc3Binary.parse(fixture.mocBytes.clone());
        final List<ProtectedExportTexturePage> serialPages = new ArrayList<>(pageCount);
        for (int p = 0; p < pageCount; p++) {
            serialPages.add(ProtectedExportTexturePage.fromMemory(
                    tempDir.resolve("serial-" + pageCount + "-p" + p + ".png"),
                    atlasSize,
                    atlasSize,
                    fixture.pagePixels.get(p).clone()));
        }
        final ProtectedExportPageExecutor.PageByteBudget serialBudget =
                new ProtectedExportPageExecutor.PageByteBudget(192L * 1024L * 1024L);
        final ProtectedExportAtlasScrambler.ScrambleResult serialScramble =
                ProtectedExportAtlasScrambler.scramblePages(serialMoc0, serialPages, seedKey, serialBudget, 1);

        Moc3Binary serialMoc = serialMoc0;
        final Moc3ArtMeshMerger.MergeResult serialMerge = Moc3ArtMeshMerger.merge(serialMoc);
        if (serialMerge.merged()) {
            serialMoc = Moc3Binary.wrapOwned(serialMerge.mocBytes());
        }

        final ProtectedExportVisibleWatermark.ApplyResult serialVisible = ProtectedExportVisibleWatermark.applyToPages(
                serialMoc, serialPages, visibleText, visibleColor, visibleOpacity, serialBudget, 1);

        ProtectedExportWatermark.embedInMoc3(serialMoc, wmFrame);
        int serialTexWmPages = 0;
        for (ProtectedExportTexturePage page : serialPages) {
            final ProtectedExportWatermark.TextureEmbedStats stats =
                    ProtectedExportWatermark.embedInPixels(page.argb(), page.width(), page.height(), wmFrame);
            if (stats.modifiedPixels() > 0) {
                page.markDirty();
            }
            if (stats.coveredBits() == ProtectedExportWatermark.FRAME_BITS) {
                serialTexWmPages++;
            }
        }
        final Path serialMocOut = tempDir.resolve("serial-" + pageCount + ".moc3");
        serialMoc.writeTo(serialMocOut);
        final byte[] expectedMocBytes = Files.readAllBytes(serialMocOut);

        // 2. Parallel end-to-end run through ProtectedExportHardener.harden.
        final Path parallelStage = tempDir.resolve("parallel-stage-" + pageCount);
        Files.createDirectories(parallelStage);
        final Path parallelMocPath = parallelStage.resolve("model.moc3");
        Files.write(parallelMocPath, fixture.mocBytes);

        final StringBuilder texturesJson = new StringBuilder();
        final List<String> reportedPaths = new ArrayList<>();
        reportedPaths.add(parallelMocPath.toString());
        final List<ProtectedExportTexturePage> preloadedPages = new ArrayList<>(pageCount);
        for (int p = 0; p < pageCount; p++) {
            final String fileName = String.format("texture_%02d.png", p);
            if (p > 0) {
                texturesJson.append(", ");
            }
            texturesJson.append('"').append(fileName).append('"');
            final Path texPath = parallelStage.resolve(fileName);
            reportedPaths.add(texPath.toString());
            preloadedPages.add(ProtectedExportTexturePage.fromMemory(
                    texPath, atlasSize, atlasSize, fixture.pagePixels.get(p).clone()));
        }
        final Path modelJsonPath = parallelStage.resolve("model.model3.json");
        Files.writeString(modelJsonPath, """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "model.moc3",
                    "Textures": [%s]
                  }
                }
                """.formatted(texturesJson));
        reportedPaths.add(modelJsonPath.toString());

        final ProtectedExportHardeningPolicy policy = new ProtectedExportHardeningPolicy(
                false,
                false,
                ProtectedExportHardeningPolicy.CdiMode.KEEP,
                false,
                false,
                true,
                true,
                ProtectedExportHardeningPolicy.DeformerMode.STRICT_FLATTEN,
                128,
                true,
                WATERMARK_PAYLOAD,
                WATERMARK_SECRET,
                "",
                "",
                "",
                false,
                true,
                visibleText,
                visibleColor,
                visibleOpacity,
                Set.of(),
                Set.of());

        final ProtectedExportHardener.HardenedOutcome outcome = ProtectedExportHardener.harden(
                policy,
                parallelStage,
                reportedPaths,
                seedKey,
                Set.copyOf(fixture.meshIds),
                Map.of(),
                Set.of("PartRoot"),
                Set.of(),
                false,
                FIXED_EXPORT_TIME,
                "MultiPageModel",
                preloadedPages);

        assertEquals(pageCount, serialScramble.pagesScrambled());
        assertEquals(serialScramble.pagesScrambled(), outcome.summary().atlasPagesScrambled());
        assertEquals(serialVisible.pagesWatermarked(), outcome.summary().visibleWatermarkPages());
        assertEquals(serialVisible.totalPlacements(), outcome.summary().visibleWatermarkPlacements());
        assertEquals(serialTexWmPages, outcome.summary().textureWatermarkPages());
        assertTrue(outcome.verifyTextureWatermark(), "invisible texture watermark must verify for " + pageCount + "p");

        final byte[] actualMocBytes = Files.readAllBytes(parallelMocPath);
        assertArrayEquals(expectedMocBytes, actualMocBytes, ".moc3 bytes must be bit-for-bit identical");

        for (int p = 0; p < pageCount; p++) {
            final Path pngPath = parallelStage.resolve(String.format("texture_%02d.png", p));
            final BufferedImage decoded = ImageIO.read(pngPath.toFile());
            assertNotNull(decoded);
            final ProtectedExportTexturePage expectedPage = serialPages.get(p);
            assertEquals(expectedPage.width(), decoded.getWidth(), "width mismatch on page " + p);
            assertEquals(expectedPage.height(), decoded.getHeight(), "height mismatch on page " + p);
            final int[] actualPixels =
                    decoded.getRGB(0, 0, decoded.getWidth(), decoded.getHeight(), null, 0, decoded.getWidth());
            assertArrayEquals(expectedPage.argb(), actualPixels, "PNG pixels must match serial baseline on page " + p);

            final ProtectedExportWatermark.ExtractionResult extracted =
                    ProtectedExportWatermark.extractFromPng(pngPath);
            assertTrue(
                    extracted.matches(WATERMARK_PAYLOAD, WATERMARK_SECRET, ProtectedExportWatermark.FLAG_RECIPIENT),
                    "invisible watermark extraction failed on page " + p + ": " + extracted);
        }
    }

    @Test
    void maskWorkspaceDilationMatchesReferencePixelForPixelAndReducesAllocations() {
        final Random rng = new Random(0x51A5_7E57L);
        final Moc3UvMaskUtils.MaskWorkspace workspace = new Moc3UvMaskUtils.MaskWorkspace();

        for (int radius = 0; radius <= 4; radius++) {
            for (int[] dims : new int[][] {{7, 5}, {16, 16}, {33, 29}, {64, 48}, {12, 12}}) {
                final int w = dims[0];
                final int h = dims[1];
                final int area = w * h;
                final boolean[] raw = new boolean[area];
                for (int i = 0; i < area; i++) {
                    raw[i] = rng.nextInt(11) == 0;
                }
                final boolean[] rawBefore = raw.clone();
                final boolean[] reference = referenceDilateMask(raw, w, h, radius);

                // Non-mutating overload reusing workspace.
                final boolean[] withWorkspace = Moc3UvMaskUtils.dilateMask(raw, w, h, radius, workspace);
                assertArrayEquals(rawBefore, raw, "dilateMask must not mutate caller input");
                assertArrayEquals(reference, withWorkspace, "dilateMask mismatch for radius=" + radius);

                // In-place workspace overload (0 allocations once workspace is sized).
                final boolean[] primary = workspace.clearPrimary(area);
                System.arraycopy(raw, 0, primary, 0, area);
                final boolean[] inPlace = Moc3UvMaskUtils.dilateWorkspaceMask(workspace, w, h, radius);
                assertArrayEquals(
                        reference, Arrays.copyOf(inPlace, area), "dilateWorkspaceMask mismatch for radius=" + radius);
            }
        }

        // Simulate 300 ArtMesh rasterize + dilate cycles on a single page workspace.
        final Moc3UvMaskUtils.MaskWorkspace batchWorkspace = new Moc3UvMaskUtils.MaskWorkspace();
        final int[] sizes = {32, 48, 64, 96, 128, 64, 40, 80};
        for (int m = 0; m < 300; m++) {
            final int side = sizes[m % sizes.length];
            final boolean[] raw = batchWorkspace.clearPrimary(side * side);
            raw[(side / 2) * side + (side / 2)] = true;
            final boolean[] dilated = Moc3UvMaskUtils.dilateWorkspaceMask(batchWorkspace, side, side, 2);
            assertTrue(dilated[(side / 2) * side + (side / 2)]);
        }
        // Without workspace reuse, 300 meshes with radius=2 would allocate 900 boolean[] arrays.
        // With workspace reuse, buffers only grow when encountering a new max area (<= 10 arrays total).
        assertTrue(
                batchWorkspace.allocationCount() <= 10,
                "expected <= 10 workspace allocations across 300 meshes, got " + batchWorkspace.allocationCount());
    }

    @Test
    void distanceTransformAndVisibleWatermarkWorkspacesMatchReferenceAndReuseBuffers() {
        final Random rng = new Random(0xD157_BEEFL);
        final Moc3UvMaskUtils.DistanceTransformWorkspace dtWorkspace = new Moc3UvMaskUtils.DistanceTransformWorkspace();
        final int capSq =
                ProtectedExportVisibleWatermark.SAFE_MARGIN_PX * ProtectedExportVisibleWatermark.SAFE_MARGIN_PX;

        // Exercise large -> small -> medium dimensions to prove stale tail data never leaks.
        for (int[] dims : new int[][] {{128, 128}, {64, 48}, {96, 96}, {32, 32}}) {
            final int w = dims[0];
            final int h = dims[1];
            final boolean[] forbidden = new boolean[w * h];
            for (int i = 0; i < forbidden.length; i++) {
                forbidden[i] = rng.nextInt(40) == 0;
            }
            final byte[] expected = Moc3UvMaskUtils.cappedSquaredDistanceTransform(forbidden, w, h, capSq);
            final byte[] actual = Moc3UvMaskUtils.cappedSquaredDistanceTransform(forbidden, w, h, capSq, dtWorkspace);
            assertArrayEquals(expected, Arrays.copyOf(actual, w * h), "DT mismatch for " + w + "x" + h);
        }
        assertEquals(
                1,
                dtWorkspace.distSqAllocations(),
                "DistanceTransformWorkspace should allocate distSq once when first page is largest");

        // Exercise ProtectedExportVisibleWatermark.PageWorkspace reuse across 3 pages of varying sizes.
        final ProtectedExportVisibleWatermark.PageWorkspace wmWorkspace =
                new ProtectedExportVisibleWatermark.PageWorkspace();
        final ProtectedExportVisibleWatermark.StampCache stampCache =
                new ProtectedExportVisibleWatermark.StampCache("TEST-WM");
        for (int[] dims : new int[][] {{256, 256}, {128, 128}, {256, 256}}) {
            final int w = dims[0];
            final int h = dims[1];
            final int[] expectedPixels = new int[w * h];
            final int[] actualPixels = new int[w * h];
            // Stamp an opaque center block.
            for (int y = h / 4; y < h / 2; y++) {
                for (int x = w / 4; x < w / 2; x++) {
                    expectedPixels[y * w + x] = 0xFF336699;
                    actualPixels[y * w + x] = 0xFF336699;
                }
            }
            final int expectedCount = ProtectedExportVisibleWatermark.applyToPagePixels(
                    expectedPixels,
                    w,
                    h,
                    List.of(),
                    new int[0],
                    new int[0],
                    new int[0],
                    new float[0],
                    new int[0],
                    "TEST-WM",
                    0xE02424,
                    200);
            final int actualCount = ProtectedExportVisibleWatermark.applyToPagePixels(
                    actualPixels,
                    w,
                    h,
                    List.of(),
                    new int[0],
                    new int[0],
                    new int[0],
                    new float[0],
                    new int[0],
                    "TEST-WM",
                    0xE02424,
                    200,
                    wmWorkspace,
                    stampCache);
            assertEquals(expectedCount, actualCount);
            assertArrayEquals(expectedPixels, actualPixels);
        }
        assertEquals(1, wmWorkspace.forbiddenAllocations(), "forbidden mask must be reused without reallocation");
    }

    @Test
    void pageFailureAndCallerInterruptCancelSiblingTasksAndKeepPoolHealthy() throws Exception {
        // 1. Page failure cancels sibling tasks.
        final CountDownLatch slowStarted = new CountDownLatch(1);
        final CountDownLatch slowCancelled = new CountDownLatch(1);
        final ProtectedExportPageExecutor.PageByteBudget budget =
                new ProtectedExportPageExecutor.PageByteBudget(64L * 1024L * 1024L);

        final IOException thrown = assertThrows(
                IOException.class,
                () -> ProtectedExportPageExecutor.executePages(
                        4,
                        page -> 1024L,
                        () -> null,
                        (page, ws) -> {
                            if (page == 1) {
                                try {
                                    slowStarted.await(2, TimeUnit.SECONDS);
                                } catch (InterruptedException interrupted) {
                                    Thread.currentThread().interrupt();
                                }
                                throw new IOException("injected-page-failure");
                            }
                            if (page == 0) {
                                slowStarted.countDown();
                            }
                            try {
                                new CountDownLatch(1).await(5, TimeUnit.SECONDS);
                            } catch (InterruptedException interrupted) {
                                slowCancelled.countDown();
                                Thread.currentThread().interrupt();
                                throw new InterruptedIOException("cancelled");
                            }
                            return page;
                        },
                        budget,
                        4));
        assertEquals("injected-page-failure", thrown.getMessage());
        assertEquals(0L, budget.inFlightBytes(), "budget must release all permits on failure");
        if (ProtectedExportPageExecutor.defaultWorkerCount() > 1) {
            assertTrue(slowCancelled.await(2, TimeUnit.SECONDS), "sibling page task must be cancelled on failure");
        }

        // 2. Caller thread interruption cancels in-flight page tasks and propagates InterruptedIOException.
        final CountDownLatch workerEntered = new CountDownLatch(1);
        final CountDownLatch workerInterrupted = new CountDownLatch(1);
        final AtomicReference<Throwable> callerFailure = new AtomicReference<>();
        final Thread callerThread = new Thread(() -> {
            try {
                ProtectedExportPageExecutor.executePages(
                        4,
                        page -> 1024L,
                        () -> null,
                        (page, ws) -> {
                            workerEntered.countDown();
                            try {
                                new CountDownLatch(1).await(5, TimeUnit.SECONDS);
                            } catch (InterruptedException interrupted) {
                                workerInterrupted.countDown();
                                Thread.currentThread().interrupt();
                                throw new InterruptedIOException("worker-cancelled");
                            }
                            return page;
                        },
                        budget,
                        4);
            } catch (Throwable t) {
                callerFailure.set(t);
            }
        });
        callerThread.start();
        assertTrue(workerEntered.await(2, TimeUnit.SECONDS), "worker should start before interrupt");
        callerThread.interrupt();
        callerThread.join(5_000L);
        assertFalse(callerThread.isAlive(), "caller thread must unwind promptly after interrupt");
        assertTrue(
                callerFailure.get() instanceof InterruptedIOException,
                "caller interrupt must throw InterruptedIOException, got " + callerFailure.get());
        assertEquals(0L, budget.inFlightBytes(), "budget must release all permits after interrupt");
        if (ProtectedExportPageExecutor.defaultWorkerCount() > 1) {
            assertTrue(
                    workerInterrupted.await(2, TimeUnit.SECONDS),
                    "in-flight worker must be cancelled when caller is interrupted");
        }

        // 3. Subsequent batch succeeds cleanly without stale interrupt flags.
        final AtomicBoolean sawStaleInterrupt = new AtomicBoolean(false);
        final List<Integer> results = ProtectedExportPageExecutor.executePages(
                4,
                page -> 1024L,
                () -> null,
                (page, ws) -> {
                    if (Thread.currentThread().isInterrupted()) {
                        sawStaleInterrupt.set(true);
                    }
                    return page * 10;
                },
                budget,
                4);
        assertFalse(sawStaleInterrupt.get(), "reused worker threads must not retain stale interrupt flag");
        assertEquals(List.of(0, 10, 20, 30), results);
    }

    @Test
    void hardenerPropagatesFailureCleanlyWhenCallerInterruptedMidMultiPageExport() throws Exception {
        final MultiPageFixture fixture = buildMultiPageFixture(4, 256, 4);
        final Path stage = tempDir.resolve("rollback-stage");
        Files.createDirectories(stage);
        final Path mocPath = stage.resolve("model.moc3");
        Files.write(mocPath, fixture.mocBytes);

        final List<String> reported = new ArrayList<>();
        reported.add(mocPath.toString());
        final List<ProtectedExportTexturePage> pages = new ArrayList<>();
        for (int p = 0; p < 4; p++) {
            final Path texPath = stage.resolve(String.format("texture_%02d.png", p));
            reported.add(texPath.toString());
            pages.add(ProtectedExportTexturePage.fromMemory(
                    texPath, 256, 256, fixture.pagePixels.get(p).clone()));
        }
        final Path modelJson = stage.resolve("model.model3.json");
        Files.writeString(modelJson, """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "model.moc3",
                    "Textures": ["texture_00.png", "texture_01.png", "texture_02.png", "texture_03.png"]
                  }
                }
                """);
        reported.add(modelJson.toString());

        final ProtectedExportHardeningPolicy policy = new ProtectedExportHardeningPolicy(
                false,
                false,
                ProtectedExportHardeningPolicy.CdiMode.KEEP,
                false,
                false,
                false,
                true,
                ProtectedExportHardeningPolicy.DeformerMode.STRICT_FLATTEN,
                128,
                true,
                WATERMARK_PAYLOAD,
                WATERMARK_SECRET,
                "",
                "",
                "",
                false,
                true,
                "ROLLBACK",
                "#E02424",
                85,
                Set.of(),
                Set.of());

        // Interrupt before calling harden; Step 5/6.5/7 must fail fast with InterruptedIOException
        // and never write partial texture PNGs to disk.
        Thread.currentThread().interrupt();
        try {
            assertThrows(
                    InterruptedIOException.class,
                    () -> ProtectedExportHardener.harden(
                            policy,
                            stage,
                            reported,
                            "rollback-seed",
                            Set.copyOf(fixture.meshIds),
                            Map.of(),
                            Set.of("PartRoot"),
                            Set.of(),
                            false,
                            FIXED_EXPORT_TIME,
                            "RollbackModel",
                            pages));
        } finally {
            Thread.interrupted();
        }
        for (int p = 0; p < 4; p++) {
            assertFalse(
                    Files.exists(stage.resolve(String.format("texture_%02d.png", p))),
                    "no PNG should be written when hardening aborts before encoding");
        }
    }

    @Test
    void pageByteBudgetBoundsPeakConcurrencyAndSupportsOversizedExclusiveAdmission() throws Exception {
        final long pageBytes = 16L * 1024L * 1024L;
        final long budgetLimit = pageBytes * 2L;
        final ProtectedExportPageExecutor.PageByteBudget budget =
                new ProtectedExportPageExecutor.PageByteBudget(budgetLimit);
        final AtomicInteger active = new AtomicInteger();
        final AtomicInteger peakActive = new AtomicInteger();
        final AtomicInteger workspacesCreated = new AtomicInteger();

        final List<Integer> results = ProtectedExportPageExecutor.executePages(
                8,
                page -> pageBytes,
                () -> {
                    workspacesCreated.incrementAndGet();
                    return new Object();
                },
                (page, ws) -> {
                    final int now = active.incrementAndGet();
                    peakActive.accumulateAndGet(now, Math::max);
                    try {
                        // Light deterministic CPU work so multiple workers overlap within budget.
                        int acc = page;
                        for (int i = 0; i < 200_000; i++) {
                            acc = acc * 31 + i;
                        }
                        return acc;
                    } finally {
                        active.decrementAndGet();
                    }
                },
                budget,
                8);

        assertEquals(8, results.size());
        assertEquals(0L, budget.inFlightBytes());
        assertTrue(budget.peakInFlightBytes() <= budgetLimit, "peak in-flight bytes must stay within budget");
        assertTrue(peakActive.get() <= 2, "at most 2 pages should execute concurrently under 2-page budget");
        assertTrue(
                workspacesCreated.get() <= 2,
                "workspace pool should create at most 2 workspaces under 2-page budget, got "
                        + workspacesCreated.get());

        // Oversized single page (exceeds budgetLimit) must still be admitted exclusively without deadlock.
        final List<String> oversized = ProtectedExportPageExecutor.executePages(
                2, page -> budgetLimit * 2L, () -> null, (page, ws) -> "oversized-" + page, budget, 2);
        assertEquals(List.of("oversized-0", "oversized-1"), oversized);
        assertEquals(0L, budget.inFlightBytes());
    }

    @Test
    void maxWorkersBoundsParallelConcurrencyEvenWithAmpleBudgetHeadroom() throws Exception {
        final ProtectedExportPageExecutor.PageByteBudget generousBudget =
                new ProtectedExportPageExecutor.PageByteBudget(192L * 1024L * 1024L);
        final int pageCount = 8;
        final int maxWorkers = 2;
        final AtomicInteger active = new AtomicInteger();
        final AtomicInteger peakActive = new AtomicInteger();
        final AtomicInteger workspacesCreated = new AtomicInteger();
        final CountDownLatch twoConcurrent =
                new CountDownLatch(Math.min(maxWorkers, ProtectedExportPageExecutor.defaultWorkerCount()));

        final List<Integer> results = ProtectedExportPageExecutor.executePages(
                pageCount,
                page -> 1024L,
                () -> {
                    workspacesCreated.incrementAndGet();
                    return new Object();
                },
                (page, ws) -> {
                    final int now = active.incrementAndGet();
                    peakActive.accumulateAndGet(now, Math::max);
                    twoConcurrent.countDown();
                    try {
                        twoConcurrent.await(1, TimeUnit.SECONDS);
                        // Light deterministic CPU work so queued pages overlap against the semaphore bound.
                        int acc = page;
                        for (int i = 0; i < 200_000; i++) {
                            acc = acc * 31 + i;
                        }
                        return acc;
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new InterruptedIOException("interrupted");
                    } finally {
                        active.decrementAndGet();
                    }
                },
                generousBudget,
                maxWorkers);

        assertEquals(pageCount, results.size());
        assertEquals(0L, generousBudget.inFlightBytes());
        assertTrue(
                peakActive.get() <= maxWorkers,
                "peak active workers must respect maxWorkers=" + maxWorkers + ", got " + peakActive.get());
        assertTrue(
                workspacesCreated.get() <= maxWorkers,
                "workspace pool should create at most maxWorkers=" + maxWorkers + " workspaces, got "
                        + workspacesCreated.get());
    }

    @Test
    void callerInterruptFailsDeterministicallyEvenForTrivialAlreadyCompletingTasks() {
        final ProtectedExportPageExecutor.PageByteBudget budget =
                new ProtectedExportPageExecutor.PageByteBudget(64L * 1024L * 1024L);

        // 1. Pre-interrupted caller in parallel mode with trivial tasks must fail with InterruptedIOException.
        final AtomicInteger parallelExecutions = new AtomicInteger();
        Thread.currentThread().interrupt();
        try {
            assertThrows(
                    InterruptedIOException.class,
                    () -> ProtectedExportPageExecutor.executePages(
                            4,
                            page -> 1024L,
                            () -> null,
                            (page, ws) -> parallelExecutions.incrementAndGet(),
                            budget,
                            4));
            assertTrue(Thread.currentThread().isInterrupted(), "caller interrupt status must be preserved");
        } finally {
            Thread.interrupted();
        }
        assertEquals(0, parallelExecutions.get(), "pre-interrupted caller should fail fast before running tasks");
        assertEquals(0L, budget.inFlightBytes());

        // 2. Pre-interrupted caller in serial mode with trivial tasks must fail with InterruptedIOException.
        Thread.currentThread().interrupt();
        try {
            assertThrows(
                    InterruptedIOException.class,
                    () -> ProtectedExportPageExecutor.executePages(
                            2, page -> 1024L, () -> null, (page, ws) -> page, budget, 1));
            assertTrue(Thread.currentThread().isInterrupted(), "caller interrupt status must be preserved");
        } finally {
            Thread.interrupted();
        }
        assertEquals(0L, budget.inFlightBytes());

        // 3. Interrupt occurring during the final page in serial mode must still fail rather than return success.
        try {
            assertThrows(
                    InterruptedIOException.class,
                    () -> ProtectedExportPageExecutor.executePages(
                            1,
                            page -> 1024L,
                            () -> null,
                            (page, ws) -> {
                                Thread.currentThread().interrupt();
                                return page;
                            },
                            budget,
                            1));
            assertTrue(Thread.currentThread().isInterrupted(), "caller interrupt status must be preserved");
        } finally {
            Thread.interrupted();
        }
        assertEquals(0L, budget.inFlightBytes());

        // 4. Interrupt set on caller while parallel futures complete trivially before future.get() must still fail.
        final Thread mainThread = Thread.currentThread();
        try {
            assertThrows(
                    InterruptedIOException.class,
                    () -> ProtectedExportPageExecutor.executePages(
                            4,
                            page -> 1024L,
                            () -> null,
                            (page, ws) -> {
                                if (page == 0) {
                                    mainThread.interrupt();
                                }
                                return page;
                            },
                            budget,
                            4));
            assertTrue(Thread.currentThread().isInterrupted(), "caller interrupt status must be preserved");
        } finally {
            Thread.interrupted();
        }
        assertEquals(0L, budget.inFlightBytes());
    }

    @Test
    void multiPageHighResPipelineRespectsBudgetAndCompletesCleanly() throws Exception {
        final int pageCount = 4;
        final int atlasSize = 1024;
        final MultiPageFixture fixture = buildMultiPageFixture(pageCount, atlasSize, 9);

        final Moc3Binary parallelMoc = Moc3Binary.parse(fixture.mocBytes.clone());
        final List<ProtectedExportTexturePage> parallelPages = new ArrayList<>(pageCount);
        for (int p = 0; p < pageCount; p++) {
            parallelPages.add(ProtectedExportTexturePage.fromMemory(
                    tempDir.resolve("perf-p" + p + ".png"),
                    atlasSize,
                    atlasSize,
                    fixture.pagePixels.get(p).clone()));
        }

        final long budgetLimit = 192L * 1024L * 1024L;
        final ProtectedExportPageExecutor.PageByteBudget budget =
                new ProtectedExportPageExecutor.PageByteBudget(budgetLimit);
        final ProtectedExportAtlasScrambler.ScrambleResult scramble = ProtectedExportAtlasScrambler.scramblePages(
                parallelMoc, parallelPages, "perf-seed", budget, ProtectedExportPageExecutor.defaultWorkerCount());
        final ProtectedExportVisibleWatermark.ApplyResult visible = ProtectedExportVisibleWatermark.applyToPages(
                parallelMoc,
                parallelPages,
                "PERF-CHECK",
                "#E02424",
                85,
                budget,
                ProtectedExportPageExecutor.defaultWorkerCount());

        assertEquals(pageCount, scramble.pagesScrambled());
        assertEquals(pageCount, visible.pagesWatermarked());
        assertTrue(visible.totalPlacements() > 0);
        assertEquals(0L, budget.inFlightBytes());
        assertTrue(
                budget.peakInFlightBytes() <= budgetLimit,
                "peak working set " + budget.peakInFlightBytes() + " exceeded budget " + budgetLimit);
    }

    // ------------------------------------------------------------------
    // Test fixtures & reference helpers
    // ------------------------------------------------------------------

    private record MultiPageFixture(byte[] mocBytes, List<String> meshIds, List<int[]> pagePixels) {}

    private static MultiPageFixture buildMultiPageFixture(
            final int pageCount, final int atlasSize, final int meshesPerPage) {
        final int totalMeshes = pageCount * meshesPerPage;
        final float[][] uvRects = new float[totalMeshes][4];
        final int[] textureNos = new int[totalMeshes];
        final List<String> meshIds = new ArrayList<>(totalMeshes);
        final List<int[]> pagePixels = new ArrayList<>(pageCount);

        final int cols = (int) Math.ceil(Math.sqrt(meshesPerPage));
        final int rows = (int) Math.ceil((double) meshesPerPage / cols);
        final int cellW = atlasSize / cols;
        final int cellH = atlasSize / rows;

        int meshIdx = 0;
        for (int p = 0; p < pageCount; p++) {
            final int[] pixels = new int[atlasSize * atlasSize];
            for (int local = 0; local < meshesPerPage; local++) {
                final int c = local % cols;
                final int r = local / cols;
                // Keep islands compact (~35% of cell) so plenty of empty gutter space remains for visible watermark.
                final int x0 = c * cellW + 12;
                final int y0 = r * cellH + 12;
                final int w = Math.max(24, (cellW * 35) / 100);
                final int h = Math.max(24, (cellH * 35) / 100);
                final int x1 = Math.min((c + 1) * cellW - 12, x0 + w);
                final int y1 = Math.min((r + 1) * cellH - 12, y0 + h);

                uvRects[meshIdx] = new float[] {
                    x0 / (float) atlasSize, y0 / (float) atlasSize, x1 / (float) atlasSize, y1 / (float) atlasSize
                };
                textureNos[meshIdx] = p;
                meshIds.add("Mesh_" + meshIdx);

                for (int y = y0; y < y1; y++) {
                    final int row = y * atlasSize;
                    for (int x = x0; x < x1; x++) {
                        final int red = ((p * 41 + local * 23 + (x - x0) * 3) & 0xFF);
                        final int green = ((p * 67 + local * 17 + (y - y0) * 5) & 0xFF);
                        final int blue = ((p * 19 + local * 31 + x + y) & 0xFF);
                        pixels[row + x] = 0xFF00_0000 | (red << 16) | (green << 8) | blue;
                    }
                }
                meshIdx++;
            }
            pagePixels.add(pixels);
        }

        final byte[] rawMoc = Moc3HardeningAndWatermarkTest.buildMultiMeshMoc3(uvRects);
        final Moc3Binary moc = Moc3Binary.wrapOwned(rawMoc);
        moc.writeIntSection(Moc3Binary.SEC_ART_MESHES_TEXTURE_NOS, textureNos);
        return new MultiPageFixture(rawMoc, meshIds, pagePixels);
    }

    private static boolean[] referenceDilateMask(
            final boolean[] mask, final int width, final int height, final int radius) {
        if (radius <= 0) {
            return mask;
        }
        boolean[] current = mask;
        for (int step = 0; step < radius; step++) {
            final boolean[] next = new boolean[mask.length];
            for (int y = 0; y < height; y++) {
                final int row = y * width;
                for (int x = 0; x < width; x++) {
                    final int idx = row + x;
                    next[idx] = current[idx]
                            || (x > 0 && current[idx - 1])
                            || (x + 1 < width && current[idx + 1])
                            || (y > 0 && current[idx - width])
                            || (y + 1 < height && current[idx + width]);
                }
            }
            current = next;
        }
        return current;
    }
}
