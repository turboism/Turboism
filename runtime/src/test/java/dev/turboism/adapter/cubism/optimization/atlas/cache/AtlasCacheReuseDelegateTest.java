package dev.turboism.adapter.cubism.optimization.atlas.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.live2d.cubism.doc.model.CModelSource;
import com.live2d.cubism.doc.model.texture.modelImage.CModelImage;
import com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas;
import com.live2d.graphics.CImageResource;
import com.live2d.graphics.CWritableImage;
import com.live2d.type.CAffine;
import dev.turboism.adapter.cubism.optimization.HashMix64;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.util.Random;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Signature-guard tests for {@link AtlasCacheReuseDelegate}.
 *
 * <p>The fixture {@code CTextureAtlas} reproduces the reviewed host body and a functional
 * composite, so these tests exercise the exact reflection paths the patched
 * {@code updateTexture} uses on a real host: a recorded signature may only ever reuse the
 * cache object it was built for, and only while every draw input is unchanged.</p>
 */
final class AtlasCacheReuseDelegateTest {

    private CModelSource source;
    private CTextureAtlas atlas;
    private CModelImage image;

    @BeforeEach
    void setUp() {
        AtlasCacheReuseDelegate.clearRecords();
        source = new CModelSource();
        atlas = new CTextureAtlas(source, 64, 64);
        image = new CModelImage(() -> new CImageResource(new CWritableImage(tile(0xFF204060))));
        source.getTextureManager().put(image);
        atlas.addEntry(image.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
    }

    private static BufferedImage tile(final int argb) {
        final BufferedImage t = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) t.setRGB(x, y, argb);
        return t;
    }

    /** Simulates the patched body: build, then record the signature of the fresh cache. */
    private void buildAndRecord() {
        atlas.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, atlas, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
    }

    @Test
    void declinesWhenNothingWasRecorded() {
        atlas.setupCacheImage$cubism(true, null);
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true));
    }

    @Test
    void cacheMissAndReuseDoNotWriteToHostConsole() {
        final java.io.PrintStream originalErr = System.err;
        final java.io.PrintStream originalOut = System.out;
        final java.io.ByteArrayOutputStream console = new java.io.ByteArrayOutputStream();
        try (java.io.PrintStream captured =
                new java.io.PrintStream(console, true, java.nio.charset.StandardCharsets.UTF_8)) {
            System.setErr(captured);
            System.setOut(captured);
            assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true));
            buildAndRecord();
            assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true));
            assertEquals("", console.toString(java.nio.charset.StandardCharsets.UTF_8));
        } finally {
            System.setErr(originalErr);
            System.setOut(originalOut);
        }
    }

    @Test
    void reusesAfterARecordedBuild() {
        buildAndRecord();
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true));
    }

    @Test
    void rebuildsWhenFilteredContentIsInvalidated() {
        buildAndRecord();
        image.reset();
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true),
                "reset() bumps the version; the guard must rebuild");
    }

    @Test
    void rebuildsWhenFilteredPixelsChangeWithoutAVersionBump() {
        buildAndRecord();
        // Evict the shared document source digest cache while keeping RECORDS so tryReuse()
        // exercises the stored != null uncached pixel verification path.
        AtlasCacheReuseDelegate.releaseRetainedOutputs();
        image.getFilteredImage().getImage().getJBufferedImage().setRGB(0, 0, 0xFFFFFFFF);
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true),
                "in-place pixel mutation must be caught by the pixel digest");
    }

    @Test
    void rebuildsWhenAnEntryMoves() {
        buildAndRecord();
        image.setModelImageLocalToCanvasTransform(new CAffine(AffineTransform.getTranslateInstance(1, 0)));
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true));
    }

    @Test
    void rebuildsWhenEntriesAreAddedRemovedOrReordered() {
        final CModelImage second = new CModelImage(() -> new CImageResource(new CWritableImage(tile(0xFF806040))));
        source.getTextureManager().put(second);

        buildAndRecord();
        atlas.addEntry(second.getGuid(), new CAffine(AffineTransform.getTranslateInstance(20, 20)));
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true),
                "an added entry changes the ordered list");

        buildAndRecord();
        atlas.getModelImages().remove(1);
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true),
                "a removed entry changes the ordered list");

        atlas.addEntry(second.getGuid(), new CAffine(AffineTransform.getTranslateInstance(20, 20)));
        buildAndRecord();
        atlas.getModelImages().add(0, atlas.getModelImages().remove(1));
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true),
                "reordering changes the draw order and must rebuild");
    }

    @Test
    void rebuildsWhenTheInstalledCacheObjectWasSwapped() {
        buildAndRecord();
        atlas.setCachedAtlasImage(
                new CImageResource(new CWritableImage(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB))));
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true),
                "a cache object the signature was not built for cannot be reused");
    }

    @Test
    void rebuildsWhenThePrivatePathFlagDiffers() {
        buildAndRecord();
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, false));
    }

    @Test
    void rebuildsWhenAnEntryStopsResolving() {
        buildAndRecord();
        atlas.getModelImages().clear();
        atlas.addEntry(new com.live2d.type.CModelImageGuid(), new CAffine());
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true));
    }

    @Test
    void declinesWhenNoCacheIsInstalled() {
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, atlas, true);
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true), "no cache → nothing to reuse");
    }

    @Test
    void reuseKeepsTheExactInstalledCacheObject() {
        buildAndRecord();
        final Object built = atlas.getCachedAtlasImage();
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true));
        assertTrue(atlas.getCachedAtlasImage() == built, "reuse must leave the recorded cache object installed");
    }

    /** Mirrors {@code CTextureAtlas.reinit}: a fresh instance carrying a pixel copy. */
    private CTextureAtlas copyWithCache(final BufferedImage pixels) {
        final CTextureAtlas copy = new CTextureAtlas(source, 64, 64);
        copy.addEntry(image.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        copy.setCachedAtlasImage(new CImageResource(new CWritableImage(pixels)));
        return copy;
    }

    private static BufferedImage copyOf(final BufferedImage src) {
        final BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        out.getGraphics().drawImage(src, 0, 0, null);
        return out;
    }

    @Test
    void reusesAcrossInstancesWhenTheCopyCarriesTheBuiltPixels() {
        buildAndRecord();
        final CTextureAtlas copy =
                copyWithCache(copyOf(atlas.getCachedAtlasImage().getImage().getJBufferedImage()));
        copy.setDirty_cachedAtlasImage(true);
        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copy, true),
                "a deep copy whose cache already holds the recorded output needs no rebuild");
        assertFalse(
                copy.isDirty_cachedAtlasImage(),
                "content-verified reuse must clear isDirty_cachedAtlasImage to prevent repeated hashing");
        assertEquals(2, AtlasCacheReuseDelegate.recordCount(), "content-verified reuse must record the copy instance");
    }

    @Test
    void suppliesTheRecordedOutputWhenACopyCachePixelsDiffer() {
        buildAndRecord();
        final CTextureAtlas copy = copyWithCache(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB));
        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copy, true),
                "same signature but stale cache → the recorded output is still correct");
        assertEquals(
                pixelHash(atlas.getCachedAtlasImage().getImage().getJBufferedImage()),
                pixelHash(copy.getCachedAtlasImage().getImage().getJBufferedImage()),
                "the supplied copy must carry the recorded output's exact pixels");
        assertTrue(
                copy.getCachedAtlasImage() != atlas.getCachedAtlasImage(),
                "the supplied resource must be a fresh instance, never an alias");
    }

    @Test
    void suppliesTheRecordedOutputToACopyWithNoCache() {
        buildAndRecord();
        final CTextureAtlas copy = new CTextureAtlas(source, 64, 64);
        copy.addEntry(image.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copy, true),
                "a fresh copy with no cache takes the retained output instead of rebuilding");
        assertEquals(
                pixelHash(atlas.getCachedAtlasImage().getImage().getJBufferedImage()),
                pixelHash(copy.getCachedAtlasImage().getImage().getJBufferedImage()));
    }

    @Test
    void aSuppliedInstanceThenReusesNormally() {
        buildAndRecord();
        final CTextureAtlas copy = new CTextureAtlas(source, 64, 64);
        copy.addEntry(image.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copy, true));
        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copy, true),
                "the supplied instance now has a same-instance record");
    }

    @Test
    void releasingRetainedOutputsDropsThemButKeepsTheLiveInstanceHit() {
        buildAndRecord();
        assertEquals(1, AtlasCacheReuseDelegate.outputCount(), "a recorded build retains its produced page");

        AtlasCacheReuseDelegate.releaseRetainedOutputs();

        assertEquals(0, AtlasCacheReuseDelegate.outputCount(), "a document close must release the retained pages");
        assertEquals(1, AtlasCacheReuseDelegate.recordCount(), "the live atlas keeps its own signature record");
        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true),
                "reuse within the session is unchanged by releasing the retained copies");
    }

    @Test
    void aReleasedOutputIsNeverSuppliedToALaterInstance() {
        buildAndRecord();
        AtlasCacheReuseDelegate.releaseRetainedOutputs();

        final CTextureAtlas copy = new CTextureAtlas(source, 64, 64);
        copy.addEntry(image.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copy, true),
                "a closed document's page cannot be supplied; the host rebuild is the correct path");
        assertNull(copy.getCachedAtlasImage(), "a declined reuse must not install any cache");
    }

    @Test
    void theRetainedPageBudgetNeverExceedsOneEighthOfTheHeap() {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                System.getProperty("turboism.atlasCacheReuse.retainedImageBytes") == null,
                "an explicit budget override is authoritative");
        final long eighth = Runtime.getRuntime().maxMemory() / 8L;
        final long budget = AtlasCacheReuseDelegate.retainedBudget();
        assertTrue(budget <= 1024L * 1024L * 1024L, "the default budget is capped at the historical 1 GiB ceiling");
        assertTrue(budget <= eighth, "retained pages must stay below one eighth of the maximum heap");
    }

    private static String pixelHash(final BufferedImage image) {
        final StringBuilder hash = new StringBuilder();
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                hash.append(Integer.toHexString(image.getRGB(x, y)));
            }
        }
        return hash.toString();
    }

    @Test
    void declinesAnUnknownInstanceWhenNoOutputWasRecorded() {
        atlas.setupCacheImage$cubism(true, null); // built out-of-band, never recorded
        final CTextureAtlas copy =
                copyWithCache(copyOf(atlas.getCachedAtlasImage().getImage().getJBufferedImage()));
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copy, true),
                "no recorded build means the content claim cannot be verified");
    }

    @Test
    void verifyHostAccessResolvesAgainstTheFixture() {
        assertNull(AtlasCacheReuseDelegate.verifyHostAccess(AtlasCacheReuseDelegateTest.class.getClassLoader()));
    }

    /** A single-entry 2×2 atlas drawing {@code img} at the identity transform. */
    private CTextureAtlas atlasOver(final CModelImage img) {
        final CTextureAtlas a = new CTextureAtlas(source, 2, 2);
        a.addEntry(img.getGuid(), new CAffine());
        return a;
    }

    private CModelImage imageOf(final BufferedImage pixels) {
        final CModelImage img = new CModelImage(() -> new CImageResource(new CWritableImage(pixels)));
        source.getTextureManager().put(img);
        return img;
    }

    @Test
    void anImageOverTheDigestBudgetIsNeverRecordedOrReused() {
        // 8193×8193 > 64 Mi pixels; TYPE_BYTE_BINARY keeps the real image near 8 MiB.
        final CModelImage big = imageOf(new BufferedImage(8193, 8193, BufferedImage.TYPE_BYTE_BINARY));
        final CTextureAtlas bigAtlas = atlasOver(big);

        bigAtlas.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, bigAtlas, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        assertEquals(0, AtlasCacheReuseDelegate.recordCount(), "an uncomputable signature must not be recorded");
        assertEquals(
                0, AtlasCacheReuseDelegate.outputCount(), "an uncomputable signature must not key a retained output");
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, bigAtlas, true),
                "content equality is unproven over budget, so the guard must rebuild");
    }

    @Test
    void anOversizedInPlaceEditFallsBackToAStockRebuild() {
        final BufferedImage pixels = new BufferedImage(8193, 8193, BufferedImage.TYPE_BYTE_BINARY);
        final CTextureAtlas bigAtlas = atlasOver(imageOf(pixels));

        bigAtlas.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, bigAtlas, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        final int stalePixel =
                bigAtlas.getCachedAtlasImage().getImage().getJBufferedImage().getRGB(0, 0);

        pixels.setRGB(0, 0, 0xFFFFFFFF); // in-place edit, no version bump
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, bigAtlas, true),
                "the guard must not claim reuse for pixels it never hashed");

        bigAtlas.setupCacheImage$cubism(true, null); // the stock path being declined to
        assertEquals(
                0xFFFFFFFF,
                bigAtlas.getCachedAtlasImage().getImage().getJBufferedImage().getRGB(0, 0),
                "a real rebuild picks up the edited pixel");
        assertNotEquals(
                stalePixel, 0xFFFFFFFF, "the recorded cache carried the pre-edit pixels, so reuse would be wrong");
    }

    @Test
    void anImageExactlyAtTheDigestBudgetStillReusesAndStillVerifies() {
        // 8192×8192 == 64 Mi pixels == the hashing budget boundary.
        final BufferedImage pixels = new BufferedImage(8192, 8192, BufferedImage.TYPE_BYTE_BINARY);
        final CTextureAtlas bigAtlas = atlasOver(imageOf(pixels));

        bigAtlas.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, bigAtlas, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, bigAtlas, true),
                "in-budget unchanged input must keep reusing");

        pixels.setRGB(0, 0, 0xFFFFFFFF);
        // Evict shared source digests and raise EDT scan budget to the 64 Mi digest boundary
        // so stored != null re-hashes the full 8192x8192 raster and catches the edit.
        AtlasCacheReuseDelegate.releaseRetainedOutputs();
        AtlasCacheReuseDelegate.setMaxEdtScanPixelsForTest(64L * 1024L * 1024L);
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, bigAtlas, true),
                "the pixel digest must still catch an in-place edit at the boundary");
    }

    @Test
    void anUnreadableFilteredImageIsNeverRecordedOrReused() {
        final CModelImage broken = new CModelImage(() -> new CImageResource(new CWritableImage((BufferedImage) null)));
        source.getTextureManager().put(broken);
        final CTextureAtlas brokenAtlas = atlasOver(broken);

        brokenAtlas.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, brokenAtlas, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        assertEquals(
                0,
                AtlasCacheReuseDelegate.recordCount(),
                "unreadable pixels are an uncomputable signature, not a cache key");
        assertEquals(0, AtlasCacheReuseDelegate.outputCount(), "unreadable pixels must not key a retained output");
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, brokenAtlas, true),
                "content equality is unproven, so the guard must rebuild");
    }

    // --- T041-DIGEST: the batched digest must hash the byte-identical stream ---

    /**
     * Reference SplitMix64 digest matching both the raw {@code DataBufferInt} fast path and
     * per-row {@code getRGB} fallback along with the pixel budget guard.
     */
    private static String referenceDigest(final BufferedImage image) {
        final int width = image.getWidth();
        final int height = image.getHeight();
        final long pixels = (long) width * height;
        if (pixels <= 0 || pixels > 64L * 1024L * 1024L) return null;
        long hash = HashMix64.mix(
                HashMix64.SPLITMIX_GAMMA ^ (((long) width) << Integer.SIZE) ^ (height & HashMix64.LOW_INT_MASK));
        final DataBuffer buffer = image.getRaster().getDataBuffer();
        if (buffer instanceof DataBufferInt ints
                && image.getRaster().getDataBuffer().getSize() == width * height) {
            hash = HashMix64.fingerprintInts(hash, ints.getData());
        } else {
            final int[] row = new int[width];
            for (int y = 0; y < height; y++) {
                image.getRGB(0, y, width, 1, row, 0, width);
                hash = HashMix64.fingerprintInts(hash, row);
            }
        }
        return String.format("%016x", hash);
    }

    private static BufferedImage randomImage(final int width, final int height, final int type, final long seed) {
        final BufferedImage image = new BufferedImage(width, height, type);
        final Random random = new Random(seed);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, random.nextInt());
            }
        }
        return image;
    }

    @Test
    void batchedDigestMatchesByteAtATimeOnIntRasters() {
        // Odd dimensions keep the pixel count off power-of-two boundaries.
        for (final int type :
                new int[] {BufferedImage.TYPE_INT_ARGB, BufferedImage.TYPE_INT_RGB, BufferedImage.TYPE_INT_ARGB_PRE}) {
            final BufferedImage image = randomImage(37, 23, type, 0xC041 + type);
            assertEquals(
                    referenceDigest(image),
                    AtlasCacheReuseDelegate.pixelDigest(image),
                    "int-raster fast path must hash the identical big-endian stream");
        }
    }

    @Test
    void batchedDigestMatchesAcrossScratchBlockBoundaries() {
        // 300×200 = 240_000 digest bytes > 64 KiB scratch: exercises mid-stream flushes;
        // 128×128 = 65_536 bytes lands the last pixel exactly on a full block.
        for (final int[] dims : new int[][] {{300, 200}, {128, 128}, {129, 128}, {1, 70000}}) {
            final BufferedImage image =
                    randomImage(dims[0], dims[1], BufferedImage.TYPE_INT_ARGB, dims[0] * 31 + dims[1]);
            assertEquals(
                    referenceDigest(image),
                    AtlasCacheReuseDelegate.pixelDigest(image),
                    "multi-block and boundary-length streams must not reorder a single byte");
        }
    }

    @Test
    void batchedDigestMatchesOnTheGetRgbPath() {
        // Non-int buffers always take the per-row getRGB path; palette/banded types
        // also exercise ARGB conversion rather than raw passthrough.
        for (final int type : new int[] {
            BufferedImage.TYPE_3BYTE_BGR,
            BufferedImage.TYPE_4BYTE_ABGR,
            BufferedImage.TYPE_BYTE_GRAY,
            BufferedImage.TYPE_BYTE_BINARY
        }) {
            final BufferedImage image = randomImage(37, 23, type, 0xB0A7 + type);
            assertEquals(
                    referenceDigest(image),
                    AtlasCacheReuseDelegate.pixelDigest(image),
                    "getRGB fallback must hash the identical stream for type " + type);
        }
    }

    @Test
    void batchedDigestMatchesOnASubimageSharingAParentBuffer() {
        // A subimage keeps the parent's DataBuffer: getSize() (parent area) no longer
        // equals w*h, so even DataBufferInt rasters fall back to getRGB rows.
        final BufferedImage parent = randomImage(64, 64, BufferedImage.TYPE_INT_ARGB, 0x5EB1);
        final BufferedImage sub = parent.getSubimage(8, 8, 16, 16);
        assertEquals(
                referenceDigest(sub),
                AtlasCacheReuseDelegate.pixelDigest(sub),
                "a shared parent buffer must still take the getRGB path");
    }

    @Test
    void batchedDigestStillHashesTheOversizedBackingTail() {
        // DataBufferInt whose array is longer than its declared size: the fast-path
        // guard compares size, while getData() returns the whole array — the legacy
        // stream includes the tail ints and parity requires hashing them too.
        final int[] data = new int[64 + 16];
        final Random random = new Random(0xFEED);
        for (int i = 0; i < data.length; i++) data[i] = random.nextInt();
        final DataBufferInt buffer = new DataBufferInt(data, 64);
        final WritableRaster raster = Raster.createPackedRaster(
                buffer, 8, 8, 8, new int[] {0x00FF0000, 0x0000FF00, 0x000000FF, 0xFF000000}, null);
        final BufferedImage image = new BufferedImage(
                new DirectColorModel(32, 0x00FF0000, 0x0000FF00, 0x000000FF, 0xFF000000), raster, false, null);
        assertEquals(
                referenceDigest(image),
                AtlasCacheReuseDelegate.pixelDigest(image),
                "the backing-array tail must remain part of the hashed stream");
    }

    @Test
    void batchedDigestStaysNullOverBudget() {
        final BufferedImage overBudget = new BufferedImage(8193, 8193, BufferedImage.TYPE_BYTE_BINARY);
        assertNull(referenceDigest(overBudget));
        assertNull(
                AtlasCacheReuseDelegate.pixelDigest(overBudget),
                "over-budget digests must remain uncomputable, never a comparable key");
    }

    @Test
    void offEdtPreparedPlanExecutesHashingAndSuppliedCopyBeforeOwnerCommit() throws Exception {
        final AtlasCacheReuseDelegate.BatchDigestCache batchCache = AtlasCacheReuseDelegate.newBatchDigestCache();
        final AtlasCacheReuseDelegate.PreparedPageReuse missPlan = java.util.concurrent.CompletableFuture.supplyAsync(
                        () -> AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, atlas, true, batchCache))
                .get();
        assertNotNull(missPlan);
        assertFalse(missPlan.isReuse());

        atlas.setupCacheImage$cubism(true, null);

        AtlasCacheReuseDelegate.beginPreparedCommit(missPlan);
        try {
            assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true));
            AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, atlas, true);
        } finally {
            AtlasCacheReuseDelegate.endPreparedCommit();
        }
        // Immediate prepareReuseOffEdt joins the in-flight async record without requiring an explicit wait.
        final AtlasCacheReuseDelegate.PreparedPageReuse hitPlan = java.util.concurrent.CompletableFuture.supplyAsync(
                        () -> AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, atlas, true, batchCache))
                .get();
        assertTrue(hitPlan.isReuse());
        assertEquals(1, AtlasCacheReuseDelegate.recordCount());
        assertEquals(1, AtlasCacheReuseDelegate.outputCount());
        atlas.setDirty_cachedAtlasImage(true);
        AtlasCacheReuseDelegate.beginPreparedCommit(hitPlan);
        try {
            assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, atlas, true));
        } finally {
            AtlasCacheReuseDelegate.endPreparedCommit();
        }
        assertFalse(atlas.isDirty_cachedAtlasImage());

        final CTextureAtlas copy = new CTextureAtlas(source, 64, 64);
        copy.addEntry(image.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        final AtlasCacheReuseDelegate.PreparedPageReuse suppliedPlan =
                java.util.concurrent.CompletableFuture.supplyAsync(() ->
                                AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, copy, true, batchCache))
                        .get();
        assertTrue(suppliedPlan.isReuse());
        AtlasCacheReuseDelegate.beginPreparedCommit(suppliedPlan);
        try {
            assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copy, true));
        } finally {
            AtlasCacheReuseDelegate.endPreparedCommit();
        }
        assertEquals(
                pixelHash(atlas.getCachedAtlasImage().getImage().getJBufferedImage()),
                pixelHash(copy.getCachedAtlasImage().getImage().getJBufferedImage()));
    }

    /** BufferedImage subclass counting raster scans initiated by AtlasCacheReuseDelegate. */
    private static final class CountingBufferedImage extends BufferedImage {
        private final java.util.concurrent.atomic.AtomicInteger delegateScans =
                new java.util.concurrent.atomic.AtomicInteger();
        private final java.util.concurrent.atomic.AtomicInteger callerThreadScans =
                new java.util.concurrent.atomic.AtomicInteger();
        private final java.util.Set<Thread> scanThreads = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private final Thread callerThread;
        private final int delayMillis;
        private volatile java.util.concurrent.CountDownLatch onBgScanStarted;
        private volatile java.util.concurrent.CountDownLatch allowBgScanProceed;

        private CountingBufferedImage(final int width, final int height, final int argb, final int delayMillis) {
            super(width, height, BufferedImage.TYPE_INT_ARGB);
            this.callerThread = Thread.currentThread();
            this.delayMillis = delayMillis;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    setRGB(x, y, argb);
                }
            }
        }

        @Override
        public WritableRaster getRaster() {
            for (final StackTraceElement frame : Thread.currentThread().getStackTrace()) {
                if (frame.getClassName().endsWith("AtlasCacheReuseDelegate")) {
                    final Thread current = Thread.currentThread();
                    delegateScans.incrementAndGet();
                    scanThreads.add(current);
                    if (current == callerThread) {
                        callerThreadScans.incrementAndGet();
                    } else {
                        final java.util.concurrent.CountDownLatch started = onBgScanStarted;
                        final java.util.concurrent.CountDownLatch proceed = allowBgScanProceed;
                        if (started != null) {
                            started.countDown();
                        }
                        if (proceed != null) {
                            try {
                                proceed.await(5, java.util.concurrent.TimeUnit.SECONDS);
                            } catch (final InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                        }
                    }
                    if (delayMillis > 0) {
                        try {
                            Thread.sleep(delayMillis);
                        } catch (final InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    break;
                }
            }
            return super.getRaster();
        }

        int delegateScans() {
            return delegateScans.get();
        }

        int callerThreadScans() {
            return callerThreadScans.get();
        }

        void resetCounts() {
            delegateScans.set(0);
            callerThreadScans.set(0);
            scanThreads.clear();
        }

        java.util.Set<Thread> scanThreads() {
            return scanThreads;
        }

        void armBackgroundGate(
                final java.util.concurrent.CountDownLatch started, final java.util.concurrent.CountDownLatch proceed) {
            this.onBgScanStarted = started;
            this.allowBgScanProceed = proceed;
        }

        void clearBackgroundGate() {
            this.onBgScanStarted = null;
            this.allowBgScanProceed = null;
        }
    }

    @Test
    void hostAccessAndSideHandlesUseMethodHandlesWithoutRawReflectionFields() throws Exception {
        assertNull(AtlasCacheReuseDelegate.verifyHostAccess(AtlasCacheReuseDelegateTest.class.getClassLoader()));
        for (final String nested : new String[] {
            "dev.turboism.adapter.cubism.optimization.atlas.cache.AtlasCacheReuseDelegate$HostAccess",
            "dev.turboism.adapter.cubism.optimization.atlas.cache.AtlasCacheReuseDelegate$SideHandles"
        }) {
            final Class<?> holder = Class.forName(nested);
            int methodHandleCount = 0;
            for (final java.lang.reflect.Field f : holder.getDeclaredFields()) {
                final Class<?> type = f.getType();
                assertNotEquals(
                        java.lang.reflect.Field.class, type, nested + "." + f.getName() + " must not retain Field");
                assertNotEquals(
                        java.lang.reflect.Method.class, type, nested + "." + f.getName() + " must not retain Method");
                assertNotEquals(
                        java.lang.reflect.Constructor.class,
                        type,
                        nested + "." + f.getName() + " must not retain Constructor");
                if (java.lang.invoke.MethodHandle.class.equals(type)) {
                    methodHandleCount++;
                }
            }
            assertTrue(methodHandleCount >= 11, nested + " must store MethodHandle fields");
        }
    }

    @Test
    void batchDigestCacheDeduplicatesConcurrentWorkersSingleFlight() throws Exception {
        // Populate OUTPUTS so prepareReuseOffEdt must compute input signatures across concurrent workers.
        buildAndRecord();
        final CountingBufferedImage shared = new CountingBufferedImage(16, 16, 0xFF335577, 15);
        final CModelImage sharedImage = imageOf(shared);
        final int threads = 6;
        final java.util.List<CTextureAtlas> pages = new java.util.ArrayList<>(threads);
        for (int i = 0; i < threads; i++) {
            final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
            page.addEntry(sharedImage.getGuid(), new CAffine(AffineTransform.getTranslateInstance(i * 4, 0)));
            pages.add(page);
        }

        final AtlasCacheReuseDelegate.BatchDigestCache cache = AtlasCacheReuseDelegate.newBatchDigestCache();
        final java.util.concurrent.CyclicBarrier barrier = new java.util.concurrent.CyclicBarrier(threads);
        final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        try {
            final java.util.List<java.util.concurrent.Future<AtlasCacheReuseDelegate.PreparedPageReuse>> futures =
                    new java.util.ArrayList<>(threads);
            for (int i = 0; i < threads; i++) {
                final CTextureAtlas page = pages.get(i);
                futures.add(pool.submit(() -> {
                    barrier.await();
                    return AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, page, true, cache);
                }));
            }
            for (final java.util.concurrent.Future<AtlasCacheReuseDelegate.PreparedPageReuse> f : futures) {
                final AtlasCacheReuseDelegate.PreparedPageReuse plan = f.get();
                assertNotNull(plan);
                assertFalse(plan.isReuse());
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(
                1,
                shared.delegateScans(),
                "Concurrent workers sharing a BufferedImage must scan pixels exactly once via single-flight computeIfAbsent");
    }

    @Test
    void postEdgeFillDigestCacheAndEntrySnapshotEliminateDuplicateScansAndModelImageRetraversal() {
        final CountingBufferedImage shared = new CountingBufferedImage(16, 16, 0xFF446688, 0);
        final CModelImage sharedImage = imageOf(shared);
        final int pageCount = 4;
        final java.util.List<CTextureAtlas> pages = new java.util.ArrayList<>(pageCount);
        for (int p = 0; p < pageCount; p++) {
            final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
            for (int e = 0; e < 4; e++) {
                page.addEntry(sharedImage.getGuid(), new CAffine(AffineTransform.getTranslateInstance(e * 4, p * 4)));
            }
            pages.add(page);
        }

        final AtlasCacheReuseDelegate.BatchDigestCache preCache = AtlasCacheReuseDelegate.newBatchDigestCache();
        final java.util.List<AtlasCacheReuseDelegate.PreparedPageReuse> plans = new java.util.ArrayList<>(pageCount);
        for (final CTextureAtlas page : pages) {
            final AtlasCacheReuseDelegate.PreparedPageReuse plan =
                    AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, page, true, preCache);
            assertNotNull(plan);
            assertFalse(plan.isReuse());
            plans.add(plan);
        }
        assertEquals(
                0,
                shared.delegateScans(),
                "Cold-start prepareReuseOffEdt with empty OUTPUTS must short-circuit with 0 source pixel scans");

        // Simulate in-place edge fill modifying source pixels during Phase-2 bake.
        shared.setRGB(0, 0, 0x00446688);
        final AtlasCacheReuseDelegate.BatchDigestCache postCache = AtlasCacheReuseDelegate.newBatchDigestCache();
        for (int p = 0; p < pageCount; p++) {
            final CTextureAtlas page = pages.get(p);
            page.setupCacheImage$cubism(true, null);
            // Clear modelImages temporarily to prove rebuiltPrepared refreshes from MetadataSnapshot,
            // never re-traversing atlas.modelImages.
            final java.util.List<CTextureAtlas.ModelImageEntry> savedEntries =
                    new java.util.ArrayList<>(page.getModelImages());
            page.getModelImages().clear();
            try {
                AtlasCacheReuseDelegate.beginPreparedCommit(plans.get(p), postCache);
                try {
                    assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
                    AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
                } finally {
                    AtlasCacheReuseDelegate.endPreparedCommit();
                }
            } finally {
                page.getModelImages().addAll(savedEntries);
            }
        }
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(
                1,
                shared.delegateScans(),
                "Post-edge-fill batch cache must scan shared source image once across all pages and entries");

        // Pass 2 must hit with the post-edge-fill signature recorded from EntrySnapshot.
        final AtlasCacheReuseDelegate.BatchDigestCache verifyCache = AtlasCacheReuseDelegate.newBatchDigestCache();
        for (final CTextureAtlas page : pages) {
            final AtlasCacheReuseDelegate.PreparedPageReuse hit =
                    AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, page, true, verifyCache);
            assertNotNull(hit);
            assertTrue(hit.isReuse(), "Pass 2 must hit recorded post-edge-fill signature");
        }
    }

    @Test
    void singlePageTryReuseAndRebuiltAvoidDuplicateHashingAndCleanThreadLocal() {
        final CountingBufferedImage shared = new CountingBufferedImage(16, 16, 0xFF112233, 0);
        final CModelImage sharedImage = imageOf(shared);
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        for (int e = 0; e < 4; e++) {
            page.addEntry(sharedImage.getGuid(), new CAffine(AffineTransform.getTranslateInstance(e * 4, 0)));
        }

        // privatePath == false: first miss with empty OUTPUTS skips EDT scan; async rebuilt scans once off-EDT.
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, false));
        assertEquals(0, shared.callerThreadScans(), "miss with empty OUTPUTS must not scan pixels on EDT");
        assertTrue(AtlasCacheReuseDelegate.hasPendingSinglePage(), "miss must bind pending single-page snapshot");
        page.setupCacheImage$cubism(false, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, false);
        assertFalse(AtlasCacheReuseDelegate.hasPendingSinglePage(), "rebuilt must immediately clear ThreadLocal");
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(0, shared.callerThreadScans(), "rebuilt must never scan source pixels on EDT");
        assertEquals(
                1,
                shared.delegateScans(),
                "async rebuilt must deduplicate repeated source images within the page in one background scan");
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, false));
        assertFalse(AtlasCacheReuseDelegate.hasPendingSinglePage(), "cache hit must not leave ThreadLocal bound");

        // privatePath == true: zero EDT scans on miss/rebuilt; background task hashes post-edge-fill pixels once.
        AtlasCacheReuseDelegate.clearRecords();
        final CountingBufferedImage sharedEdge = new CountingBufferedImage(16, 16, 0xFF556677, 0);
        final CModelImage sharedEdgeImage = imageOf(sharedEdge);
        final CTextureAtlas edgePage = new CTextureAtlas(source, 64, 64);
        for (int e = 0; e < 4; e++) {
            edgePage.addEntry(sharedEdgeImage.getGuid(), new CAffine(AffineTransform.getTranslateInstance(e * 4, 8)));
        }
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, edgePage, true));
        assertEquals(0, sharedEdge.callerThreadScans());
        assertTrue(AtlasCacheReuseDelegate.hasPendingSinglePage());
        sharedEdge.setRGB(0, 0, 0x00556677);
        edgePage.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, edgePage, true);
        assertFalse(
                AtlasCacheReuseDelegate.hasPendingSinglePage(), "rebuilt must clear ThreadLocal on privatePath=true");
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(0, sharedEdge.callerThreadScans(), "privatePath=true rebuilt must not scan pixels on EDT");
        assertEquals(
                1,
                sharedEdge.delegateScans(),
                "privatePath == true must hash shared source once asynchronously after edge fill");
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, edgePage, true));
        assertFalse(AtlasCacheReuseDelegate.hasPendingSinglePage());

        // Exception & unreadable paths must never leak ThreadLocal.
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, new Object(), true));
        assertFalse(AtlasCacheReuseDelegate.hasPendingSinglePage(), "exception path must not leak ThreadLocal");
        final CModelImage broken = new CModelImage(() -> new CImageResource(new CWritableImage((BufferedImage) null)));
        source.getTextureManager().put(broken);
        final CTextureAtlas brokenAtlas = atlasOver(broken);
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, brokenAtlas, true));
        assertFalse(AtlasCacheReuseDelegate.hasPendingSinglePage(), "unreadable path must not leak ThreadLocal");
        // Even if rebuilt exits early (cache == null), ThreadLocal is cleared.
        final CTextureAtlas noCacheAtlas = new CTextureAtlas(source, 64, 64);
        noCacheAtlas.addEntry(sharedEdgeImage.getGuid(), new CAffine());
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, noCacheAtlas, false));
        assertTrue(AtlasCacheReuseDelegate.hasPendingSinglePage());
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, noCacheAtlas, false);
        assertFalse(AtlasCacheReuseDelegate.hasPendingSinglePage(), "early-exit rebuilt must still clear ThreadLocal");
    }

    @Test
    void singlePageMetadataShortCircuitSkipsEdtPixelScansOnEdits() {
        final CountingBufferedImage src1 = new CountingBufferedImage(16, 16, 0xFF204060, 0);
        final CModelImage img1 = imageOf(src1);
        final CountingBufferedImage src2 = new CountingBufferedImage(16, 16, 0xFF604020, 0);
        final CModelImage img2 = imageOf(src2);
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        page.addEntry(img1.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));

        // Initial build & async record.
        page.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        // 1. Affine transform change -> 0 EDT scans.
        src1.resetCounts();
        img1.setModelImageLocalToCanvasTransform(new CAffine(AffineTransform.getTranslateInstance(2, 0)));
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
        assertEquals(0, src1.callerThreadScans(), "affine transform change must short-circuit with 0 EDT scans");
        page.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(0, src1.callerThreadScans(), "rebuilt must not scan pixels on EDT");

        // 2. Entry added -> 0 EDT scans.
        src1.resetCounts();
        src2.resetCounts();
        page.addEntry(img2.getGuid(), new CAffine(AffineTransform.getTranslateInstance(20, 20)));
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
        assertEquals(0, src1.callerThreadScans(), "adding entry must short-circuit with 0 EDT scans");
        assertEquals(0, src2.callerThreadScans(), "adding entry must short-circuit with 0 EDT scans");
        page.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        // 3. Entry reordered -> 0 EDT scans.
        src1.resetCounts();
        src2.resetCounts();
        page.getModelImages().add(0, page.getModelImages().remove(1));
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
        assertEquals(0, src1.callerThreadScans(), "reordering entries must short-circuit with 0 EDT scans");
        assertEquals(0, src2.callerThreadScans(), "reordering entries must short-circuit with 0 EDT scans");
        page.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        // 4. Entry removed -> 0 EDT scans.
        src1.resetCounts();
        src2.resetCounts();
        page.getModelImages().remove(0);
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
        assertEquals(0, src1.callerThreadScans(), "removing entry must short-circuit with 0 EDT scans");
        assertEquals(0, src2.callerThreadScans(), "removing entry must short-circuit with 0 EDT scans");
        page.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        // 5. Page dimensions changed -> 0 EDT scans.
        src1.resetCounts();
        page.setSize(128, 128);
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
        assertEquals(0, src1.callerThreadScans(), "page size change must short-circuit with 0 EDT scans");
        page.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        // 6. modelImageVersion incremented -> 0 EDT scans.
        src1.resetCounts();
        img1.reset();
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
        assertEquals(0, src1.callerThreadScans(), "modelImageVersion bump must short-circuit with 0 EDT scans");
        page.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        // 7. privatePath changed -> 0 EDT scans.
        src1.resetCounts();
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, false));
        assertEquals(0, src1.callerThreadScans(), "privatePath change must short-circuit with 0 EDT scans");
        page.setupCacheImage$cubism(false, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, false);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        // 8. Installed cache object swapped -> 0 EDT scans.
        src1.resetCounts();
        page.setCachedAtlasImage(
                new CImageResource(new CWritableImage(new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB))));
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, false));
        assertEquals(0, src1.callerThreadScans(), "cache object swap must short-circuit with 0 EDT scans");
    }

    @Test
    void unknownDeepCopySkipsInstalledPageDigestWhenOutputsDoNotMatch() {
        // Case A: OUTPUTS is completely empty.
        final CountingBufferedImage installedEmpty = new CountingBufferedImage(64, 64, 0xFF102030, 0);
        final CTextureAtlas copyEmpty = copyWithCache(installedEmpty);
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copyEmpty, true));
        assertEquals(
                0,
                installedEmpty.delegateScans(),
                "unknown deep copy must not scan installed page when OUTPUTS is empty");

        // Case B: OUTPUTS is non-empty, but does not contain a matching signature.
        buildAndRecord();
        assertEquals(1, AtlasCacheReuseDelegate.outputCount());
        final CountingBufferedImage otherSrc = new CountingBufferedImage(16, 16, 0xFFABCDEF, 0);
        final CModelImage otherImg = imageOf(otherSrc);
        final CountingBufferedImage installedUnmatched = new CountingBufferedImage(64, 64, 0xFF405060, 0);
        final CTextureAtlas copyUnmatched = new CTextureAtlas(source, 64, 64);
        copyUnmatched.addEntry(otherImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(8, 8)));
        copyUnmatched.setCachedAtlasImage(new CImageResource(new CWritableImage(installedUnmatched)));
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copyUnmatched, true));
        assertEquals(
                0,
                installedUnmatched.delegateScans(),
                "unknown deep copy must not scan installed page when OUTPUTS has no matching signature");
    }

    @Test
    void singlePageRebuiltOffloadsSourceAndOutputDigestsToDaemonThread() {
        for (final boolean privatePath : new boolean[] {false, true}) {
            AtlasCacheReuseDelegate.clearRecords();
            final CountingBufferedImage src = new CountingBufferedImage(16, 16, 0xFF336699, 0);
            final CModelImage modelImg = imageOf(src);
            final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
            page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));

            assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, privatePath));
            final CountingBufferedImage produced = new CountingBufferedImage(64, 64, 0xFF996633, 0);
            page.setCachedAtlasImage(new CImageResource(new CWritableImage(produced)));
            if (privatePath) {
                src.setRGB(0, 0, 0x00336699); // simulate post-edge-fill mutation
            }

            AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, privatePath);
            AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

            assertEquals(
                    0,
                    src.callerThreadScans(),
                    "rebuilt must not scan source on EDT (privatePath=" + privatePath + ")");
            assertEquals(
                    0,
                    produced.callerThreadScans(),
                    "rebuilt must not scan produced page on EDT (privatePath=" + privatePath + ")");
            assertEquals(1, src.delegateScans(), "source must be scanned once on background thread");
            assertEquals(1, produced.delegateScans(), "produced output must be scanned once on background thread");
            for (final Thread t : src.scanThreads()) {
                assertTrue(t.isDaemon(), "async digest worker must be a daemon thread");
                assertTrue(
                        t.getName().startsWith("turboism-atlas-cache-digest-"),
                        "unexpected async digest thread name: " + t.getName());
            }
            for (final Thread t : produced.scanThreads()) {
                assertTrue(t.isDaemon(), "async digest worker must be a daemon thread");
                assertTrue(
                        t.getName().startsWith("turboism-atlas-cache-digest-"),
                        "unexpected async digest thread name: " + t.getName());
            }
            assertEquals(1, AtlasCacheReuseDelegate.recordCount());
            assertEquals(1, AtlasCacheReuseDelegate.outputCount());
            assertTrue(
                    AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, privatePath),
                    "subsequent tryReuse must hit once async record completes");
        }
    }

    @Test
    void concurrentEditDuringInFlightAsyncRecordNeverReusesStaleTextureOrOverwritesNewState() throws Exception {
        final CountingBufferedImage src = new CountingBufferedImage(16, 16, 0xFF224466, 0);
        final CModelImage modelImg = imageOf(src);
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));

        final java.util.concurrent.CountDownLatch task1Started = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch allowTask1Proceed = new java.util.concurrent.CountDownLatch(1);
        src.armBackgroundGate(task1Started, allowTask1Proceed);

        // Build 1 starts async recording and blocks inside source digest on background thread.
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
        page.setupCacheImage$cubism(true, null);
        final CImageResource cache1 = page.getCachedAtlasImage();
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        assertTrue(
                task1Started.await(5, java.util.concurrent.TimeUnit.SECONDS),
                "first async record task must start on background thread");

        // Now perform a second edit + rebuild before Build 1 finishes: metadata mismatch must miss
        // immediately without blocking on Build 1's in-flight future.
        src.clearBackgroundGate();
        modelImg.setModelImageLocalToCanvasTransform(new CAffine(AffineTransform.getTranslateInstance(12, 12)));
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true),
                "edited page during in-flight async record must miss immediately without reusing stale state");
        page.setupCacheImage$cubism(true, null);
        final CImageResource cache2 = page.getCachedAtlasImage();
        assertTrue(cache1 != cache2);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);

        // Unblock Build 1 and wait for all async tasks to settle.
        allowTask1Proceed.countDown();
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        // Build 2's state must win; Build 1 must not have overwritten RECORDS with stale cache1/signature1.
        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true),
                "latest rebuild state must be recorded and reusable");
        assertTrue(page.getCachedAtlasImage() == cache2, "installed cache must remain cache2");

        // Reverting to Build 1's transform must miss (Build 1's stale signature must not match).
        modelImg.setModelImageLocalToCanvasTransform(new CAffine(AffineTransform.getTranslateInstance(0, 0)));
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true),
                "stale transform from superseded build must not hit");
    }

    @Test
    void inFlightAsyncRecordHandoffSatisfiesImmediateTryReuseAndPrepareReuseOffEdt() throws Exception {
        final CountingBufferedImage src = new CountingBufferedImage(16, 16, 0xFF335599, 0);
        final CModelImage modelImg = imageOf(src);
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));

        // 1) Immediate tryReuse joins in-flight record from single-page rebuilt().
        final java.util.concurrent.CountDownLatch started1 = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch allow1 = new java.util.concurrent.CountDownLatch(1);
        src.armBackgroundGate(started1, allow1);

        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
        page.setupCacheImage$cubism(true, null);
        final CImageResource cache1 = page.getCachedAtlasImage();
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        assertTrue(started1.await(5, java.util.concurrent.TimeUnit.SECONDS));

        // Release the background digest gate from another thread once tryReuse is invoked.
        final java.util.concurrent.CompletableFuture<Boolean> reuseFuture =
                java.util.concurrent.CompletableFuture.supplyAsync(
                        () -> AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
        allow1.countDown();
        assertTrue(
                reuseFuture.get(5, java.util.concurrent.TimeUnit.SECONDS),
                "Immediate tryReuse must join in-flight async record and reuse without redraw");
        assertTrue(page.getCachedAtlasImage() == cache1);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        // 2) Immediate prepareReuseOffEdt joins in-flight record from rebuiltPrepared().
        AtlasCacheReuseDelegate.clearRecords();
        final java.util.concurrent.CountDownLatch started2 = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch allow2 = new java.util.concurrent.CountDownLatch(1);
        src.armBackgroundGate(started2, allow2);

        final CTextureAtlas page2 = new CTextureAtlas(source, 64, 64);
        page2.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(8, 8)));
        final AtlasCacheReuseDelegate.PreparedPageReuse plan =
                AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, page2, true, null);
        assertNotNull(plan);
        assertFalse(plan.isReuse());
        page2.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.beginPreparedCommit(plan, AtlasCacheReuseDelegate.newBatchDigestCache());
        try {
            assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page2, true));
            AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page2, true);
        } finally {
            AtlasCacheReuseDelegate.endPreparedCommit();
        }
        assertTrue(started2.await(5, java.util.concurrent.TimeUnit.SECONDS));

        final java.util.concurrent.CompletableFuture<AtlasCacheReuseDelegate.PreparedPageReuse> secondPlan =
                java.util.concurrent.CompletableFuture.supplyAsync(
                        () -> AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, page2, true, null));
        allow2.countDown();
        final AtlasCacheReuseDelegate.PreparedPageReuse resolved =
                secondPlan.get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertNotNull(resolved);
        assertTrue(
                resolved.isReuse(),
                "Immediate prepareReuseOffEdt must join in-flight async record and return a reuse decision");
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
    }

    @Test
    void parallelMultiImagePixelDigestDeduplicatesViaBatchCache() {
        // Populate OUTPUTS so buildSignatureFromMetadata runs during prepareReuseOffEdt.
        buildAndRecord();
        final int uniqueCount = 8;
        final java.util.List<CountingBufferedImage> sources = new java.util.ArrayList<>(uniqueCount);
        final CTextureAtlas page = new CTextureAtlas(source, 256, 256);
        for (int i = 0; i < uniqueCount; i++) {
            final CountingBufferedImage img = new CountingBufferedImage(32, 32, 0xFF102030 + i * 77, 12);
            sources.add(img);
            final CModelImage modelImg = imageOf(img);
            // Add each source twice to verify deduplication.
            page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(i * 16, 0)));
            page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(i * 16, 32)));
        }

        final AtlasCacheReuseDelegate.BatchDigestCache cache = AtlasCacheReuseDelegate.newBatchDigestCache();
        final AtlasCacheReuseDelegate.PreparedPageReuse plan =
                AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, page, true, cache);
        assertNotNull(plan);
        assertFalse(plan.isReuse());

        final java.util.Set<Thread> digestThreads = new java.util.HashSet<>();
        for (final CountingBufferedImage img : sources) {
            assertEquals(1, img.delegateScans(), "Each deduplicated source image must be hashed exactly once");
            digestThreads.addAll(img.scanThreads());
        }
        if (Runtime.getRuntime().availableProcessors() > 1) {
            assertTrue(
                    digestThreads.size() > 1,
                    "Expected parallel multi-image pixel digest across > 1 thread, saw " + digestThreads.size());
        }
    }

    @Test
    void selectivePostEdgeFillRehashingReusesUnmodifiedDigestsAndRehashesModifiedSources() {
        // Populate OUTPUTS so pre-bake prepareReuseOffEdt computes pre-bake digests into preCache.
        buildAndRecord();

        final CountingBufferedImage unmodified = new CountingBufferedImage(16, 16, 0xFF113355, 0);
        final CountingBufferedImage modified = new CountingBufferedImage(16, 16, 0xFF553311, 0);
        final CModelImage unmodImg = imageOf(unmodified);
        final CModelImage modImg = imageOf(modified);

        // Case 1: Zero sources modified by edge fill -> prepared.signature reused directly (0 post-bake scans).
        final CTextureAtlas cleanPage = new CTextureAtlas(source, 64, 64);
        cleanPage.addEntry(unmodImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        final AtlasCacheReuseDelegate.BatchDigestCache preCache1 = AtlasCacheReuseDelegate.newBatchDigestCache();
        final AtlasCacheReuseDelegate.PreparedPageReuse plan1 =
                AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, cleanPage, true, preCache1);
        assertNotNull(plan1);
        assertEquals(1, unmodified.delegateScans(), "Pre-bake scan computes initial digest");
        unmodified.resetCounts();

        cleanPage.setupCacheImage$cubism(true, null);
        plan1.recordEdgeFillMutations(java.util.Collections.emptySet());
        AtlasCacheReuseDelegate.beginPreparedCommit(plan1, AtlasCacheReuseDelegate.newBatchDigestCache());
        try {
            assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, cleanPage, true));
            AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, cleanPage, true);
        } finally {
            AtlasCacheReuseDelegate.endPreparedCommit();
        }
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(
                0,
                unmodified.delegateScans(),
                "When no sources were modified by edge fill, post-commit must reuse prepared.signature with 0 scans");
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, cleanPage, true));

        // Case 2: Only one of two sources modified by edge fill -> unmodified reuses preCache digest, modified
        // re-hashes.
        unmodified.resetCounts();
        modified.resetCounts();
        final CTextureAtlas mixedPage = new CTextureAtlas(source, 64, 64);
        mixedPage.addEntry(unmodImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(0, 0)));
        mixedPage.addEntry(modImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(20, 20)));
        final AtlasCacheReuseDelegate.BatchDigestCache preCache2 = AtlasCacheReuseDelegate.newBatchDigestCache();
        final AtlasCacheReuseDelegate.PreparedPageReuse plan2 =
                AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, mixedPage, true, preCache2);
        assertNotNull(plan2);
        assertEquals(1, unmodified.delegateScans());
        assertEquals(1, modified.delegateScans());
        unmodified.resetCounts();
        modified.resetCounts();

        modified.setRGB(0, 0, 0x00553311);
        mixedPage.setupCacheImage$cubism(true, null);
        final java.util.Set<BufferedImage> mutated =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        mutated.add(modified);
        plan2.recordEdgeFillMutations(mutated);
        AtlasCacheReuseDelegate.beginPreparedCommit(plan2, AtlasCacheReuseDelegate.newBatchDigestCache());
        try {
            assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, mixedPage, true));
            AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, mixedPage, true);
        } finally {
            AtlasCacheReuseDelegate.endPreparedCommit();
        }
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(
                0,
                unmodified.delegateScans(),
                "Unmodified source must reuse pre-bake digest from preDigestCache with 0 post-bake scans");
        assertEquals(1, modified.delegateScans(), "Edge-fill-modified source must be re-hashed once post-bake");
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, mixedPage, true));
    }

    @Test
    void singlePageParallelHashingAndConsecutiveMultiPageCommitBenchmark() {
        // 1) Consecutive multi-page commits followed immediately by prepareReuseOffEdt (in-flight handoff).
        final int pageCount = 6;
        final java.util.List<CTextureAtlas> pages = new java.util.ArrayList<>(pageCount);
        for (int p = 0; p < pageCount; p++) {
            final CTextureAtlas page = new CTextureAtlas(source, 128, 128);
            for (int e = 0; e < 4; e++) {
                final BufferedImage src = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
                src.setRGB(0, 0, 0xFF000000 | (p * 1000 + e));
                final CModelImage mi = imageOf(src);
                page.addEntry(mi.getGuid(), new CAffine(AffineTransform.getTranslateInstance(e * 24, 0)));
            }
            pages.add(page);
        }
        final long startNs = System.nanoTime();
        final AtlasCacheReuseDelegate.BatchDigestCache postCache = AtlasCacheReuseDelegate.newBatchDigestCache();
        for (final CTextureAtlas page : pages) {
            final AtlasCacheReuseDelegate.PreparedPageReuse miss =
                    AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, page, true, null);
            page.setupCacheImage$cubism(true, null);
            AtlasCacheReuseDelegate.beginPreparedCommit(miss, postCache);
            try {
                assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
                AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
            } finally {
                AtlasCacheReuseDelegate.endPreparedCommit();
            }
        }
        // Immediately check reuse on all pages without waiting for async records manually.
        final AtlasCacheReuseDelegate.BatchDigestCache reuseCache = AtlasCacheReuseDelegate.newBatchDigestCache();
        for (final CTextureAtlas page : pages) {
            final AtlasCacheReuseDelegate.PreparedPageReuse hit =
                    AtlasCacheReuseDelegate.prepareReuseOffEdt(CTextureAtlas.class, page, true, reuseCache);
            assertNotNull(hit);
            assertTrue(hit.isReuse(), "Consecutive commit must hit via in-flight handoff");
        }
        final long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        assertTrue(elapsedMs < 10_000L, "Consecutive multi-page commit + handoff took too long: " + elapsedMs + " ms");
    }

    @Test
    void releaseRetainedOutputsDuringInFlightAsyncRecordLeavesOutputCountZero() throws Exception {
        final CountingBufferedImage src = new CountingBufferedImage(16, 16, 0xFF774411, 0);
        final CModelImage modelImg = imageOf(src);
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));

        final java.util.concurrent.CountDownLatch taskStarted = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch allowProceed = new java.util.concurrent.CountDownLatch(1);
        src.armBackgroundGate(taskStarted, allowProceed);

        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
        page.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        assertTrue(
                taskStarted.await(5, java.util.concurrent.TimeUnit.SECONDS),
                "async record task must start on background thread");

        // Document closes while async digest task is in flight.
        AtlasCacheReuseDelegate.releaseRetainedOutputs();
        assertEquals(0, AtlasCacheReuseDelegate.outputCount());

        // Let the in-flight task finish; epoch mismatch must prevent re-populating OUTPUTS.
        allowProceed.countDown();
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        assertEquals(
                0,
                AtlasCacheReuseDelegate.outputCount(),
                "in-flight async task must drop result after releaseRetainedOutputs()");
        assertEquals(
                0,
                AtlasCacheReuseDelegate.recordCount(),
                "in-flight async task must not record stale entry after document close");
    }

    @Test
    void inPlacePixelEditWithoutVersionBumpStillDetectedAfterMetadataMatch() {
        final CountingBufferedImage src = new CountingBufferedImage(16, 16, 0xFF123456, 0);
        final CModelImage modelImg = imageOf(src);
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));

        page.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));

        // Mutate pixel in-place without incrementing modelImageVersion; after evicting the
        // document source digest cache (while preserving RECORDS), stored != null must re-hash
        // on the caller thread and detect the mismatch.
        AtlasCacheReuseDelegate.releaseRetainedOutputs();
        src.resetCounts();
        src.setRGB(3, 3, 0xFFFFFFFF);
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true),
                "in-place pixel mutation without version bump must still be detected by full pixel digest");
        assertEquals(
                1,
                src.callerThreadScans(),
                "when metadata matches and source digest is uncached, tryReuse must perform full pixel digest verification");
    }

    @Test
    void prepareReuseOffEdtShortCircuitsOnColdStartAndMetadataChangesAndRecordsAsync() throws Exception {
        final CountingBufferedImage src = new CountingBufferedImage(16, 16, 0xFF335577, 0);
        final CModelImage modelImg = imageOf(src);
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));

        // 1. Cold start (cache == null, OUTPUTS empty) -> 0 source scans during prepareReuseOffEdt.
        final AtlasCacheReuseDelegate.PreparedPageReuse coldPlan = AtlasCacheReuseDelegate.prepareReuseOffEdt(
                CTextureAtlas.class, page, true, AtlasCacheReuseDelegate.newBatchDigestCache());
        assertNotNull(coldPlan);
        assertFalse(coldPlan.isReuse());
        assertEquals(0, src.delegateScans(), "Cold-start prepareReuseOffEdt must not scan source pixels");

        // Commit without prepareBakedOutputOffEdt -> output digest runs asynchronously on daemon thread.
        final CountingBufferedImage produced1 = new CountingBufferedImage(64, 64, 0xFF775533, 0);
        final AtlasCacheReuseDelegate.BatchDigestCache postCache = AtlasCacheReuseDelegate.newBatchDigestCache();
        AtlasCacheReuseDelegate.beginPreparedCommit(coldPlan, postCache);
        try {
            assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true));
            src.setRGB(0, 0, 0x00335577); // simulate post-edge-fill mutation
            page.setCachedAtlasImage(new CImageResource(new CWritableImage(produced1)));
            AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        } finally {
            AtlasCacheReuseDelegate.endPreparedCommit();
        }
        assertEquals(0, src.callerThreadScans(), "rebuiltPrepared must not scan source pixels on caller thread");
        assertEquals(0, produced1.callerThreadScans(), "rebuiltPrepared must not scan output pixels on caller thread");

        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(1, src.delegateScans(), "async record must scan source pixels once off-EDT");
        assertEquals(1, produced1.delegateScans(), "async record must scan produced output once off-EDT");

        // 2. Subsequent prepareReuseOffEdt hits HIT, and deep copy hits SUPPLIED.
        final AtlasCacheReuseDelegate.PreparedPageReuse hitPlan = AtlasCacheReuseDelegate.prepareReuseOffEdt(
                CTextureAtlas.class, page, true, AtlasCacheReuseDelegate.newBatchDigestCache());
        assertNotNull(hitPlan);
        assertTrue(hitPlan.isReuse());
        final CTextureAtlas copy = new CTextureAtlas(source, 64, 64);
        copy.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        final AtlasCacheReuseDelegate.PreparedPageReuse suppliedPlan = AtlasCacheReuseDelegate.prepareReuseOffEdt(
                CTextureAtlas.class, copy, true, AtlasCacheReuseDelegate.newBatchDigestCache());
        assertNotNull(suppliedPlan);
        assertTrue(suppliedPlan.isReuse());
        AtlasCacheReuseDelegate.beginPreparedCommit(suppliedPlan);
        try {
            assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copy, true));
        } finally {
            AtlasCacheReuseDelegate.endPreparedCommit();
        }

        // 3. Metadata version bump -> prepareReuseOffEdt short-circuits with 0 pixel scans.
        src.resetCounts();
        modelImg.reset();
        final AtlasCacheReuseDelegate.PreparedPageReuse versionMiss = AtlasCacheReuseDelegate.prepareReuseOffEdt(
                CTextureAtlas.class, page, true, AtlasCacheReuseDelegate.newBatchDigestCache());
        assertNotNull(versionMiss);
        assertFalse(versionMiss.isReuse());
        assertEquals(0, src.delegateScans(), "Version bump in prepareReuseOffEdt must short-circuit with 0 scans");

        // 4. Transform change -> 0 pixel scans.
        modelImg.setModelImageLocalToCanvasTransform(new CAffine(AffineTransform.getTranslateInstance(10, 10)));
        final AtlasCacheReuseDelegate.PreparedPageReuse transformMiss = AtlasCacheReuseDelegate.prepareReuseOffEdt(
                CTextureAtlas.class, page, true, AtlasCacheReuseDelegate.newBatchDigestCache());
        assertNotNull(transformMiss);
        assertFalse(transformMiss.isReuse());
        assertEquals(0, src.delegateScans(), "Transform change in prepareReuseOffEdt must short-circuit with 0 scans");

        // 5. Cache object swapped -> 0 pixel scans.
        page.setCachedAtlasImage(
                new CImageResource(new CWritableImage(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB))));
        final AtlasCacheReuseDelegate.PreparedPageReuse swapMiss = AtlasCacheReuseDelegate.prepareReuseOffEdt(
                CTextureAtlas.class, page, true, AtlasCacheReuseDelegate.newBatchDigestCache());
        assertNotNull(swapMiss);
        assertFalse(swapMiss.isReuse());
        assertEquals(0, src.delegateScans(), "Cache swap in prepareReuseOffEdt must short-circuit with 0 scans");

        // 6. Release retained outputs during in-flight prepared async record -> DOCUMENT_EPOCH discards stale result.
        AtlasCacheReuseDelegate.clearRecords();
        final CountingBufferedImage gatedSrc = new CountingBufferedImage(16, 16, 0xFF884422, 0);
        final CModelImage gatedModelImg = imageOf(gatedSrc);
        final CTextureAtlas gatedPage = new CTextureAtlas(source, 64, 64);
        gatedPage.addEntry(gatedModelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(2, 2)));
        final java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch proceed = new java.util.concurrent.CountDownLatch(1);
        gatedSrc.armBackgroundGate(started, proceed);

        final AtlasCacheReuseDelegate.PreparedPageReuse gatedPlan = AtlasCacheReuseDelegate.prepareReuseOffEdt(
                CTextureAtlas.class, gatedPage, true, AtlasCacheReuseDelegate.newBatchDigestCache());
        AtlasCacheReuseDelegate.beginPreparedCommit(gatedPlan, AtlasCacheReuseDelegate.newBatchDigestCache());
        try {
            assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, gatedPage, true));
            gatedPage.setupCacheImage$cubism(true, null);
            AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, gatedPage, true);
        } finally {
            AtlasCacheReuseDelegate.endPreparedCommit();
        }
        assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
        AtlasCacheReuseDelegate.releaseRetainedOutputs();
        proceed.countDown();
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(
                0, AtlasCacheReuseDelegate.outputCount(), "DOCUMENT_EPOCH must discard stale prepared async output");
        assertEquals(
                0, AtlasCacheReuseDelegate.recordCount(), "DOCUMENT_EPOCH must discard stale prepared async record");
    }

    @Test
    void defaultRetainedBudgetNeverExceeds256MiBOrOneSixteenthOfHeap() {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                System.getProperty(AtlasCacheReuseDelegate.RETAINED_IMAGE_BYTES_PROPERTY) == null,
                "an explicit budget override is authoritative");
        final long sixteenth = Runtime.getRuntime().maxMemory() / 16L;
        final long budget = AtlasCacheReuseDelegate.retainedBudget();
        assertTrue(budget <= 256L * 1024L * 1024L, "default budget must be capped at 256 MiB");
        assertTrue(budget <= sixteenth, "default budget must stay at or below 1/16 of maximum heap");
    }

    @Test
    void memoryPressureSoftReferenceClearingAndLruBudgetEvictionPreserveDigestsWithoutNpe() {
        final long singlePageBytes = 64L * 64L * 4L;
        AtlasCacheReuseDelegate.setMaxRetainedBytesForTest(singlePageBytes * 2L);

        final CModelImage img1 = imageOf(tile(0xFF112233));
        final CModelImage img2 = imageOf(tile(0xFF445566));
        final CModelImage img3 = imageOf(tile(0xFF778899));

        final CTextureAtlas page1 = new CTextureAtlas(source, 64, 64);
        page1.addEntry(img1.getGuid(), new CAffine(AffineTransform.getTranslateInstance(0, 0)));
        page1.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page1, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();

        final CTextureAtlas page2 = new CTextureAtlas(source, 64, 64);
        page2.addEntry(img2.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        page2.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page2, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        final BufferedImage page2Pixels =
                copyOf(page2.getCachedAtlasImage().getImage().getJBufferedImage());

        // Touch page1 via a fresh copy so page1 becomes MRU and page2 becomes LRU.
        final CTextureAtlas page1Copy = new CTextureAtlas(source, 64, 64);
        page1Copy.addEntry(img1.getGuid(), new CAffine(AffineTransform.getTranslateInstance(0, 0)));
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page1Copy, true));

        // Recording page3 exceeds the 2-page byte budget and must evict LRU page2's retained image, not page1's.
        final CTextureAtlas page3 = new CTextureAtlas(source, 64, 64);
        page3.addEntry(img3.getGuid(), new CAffine(AffineTransform.getTranslateInstance(8, 8)));
        page3.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page3, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        final BufferedImage page3Pixels =
                copyOf(page3.getCachedAtlasImage().getImage().getJBufferedImage());

        assertEquals(3, AtlasCacheReuseDelegate.outputCount(), "all 3 lightweight digests must remain in OUTPUTS");
        assertEquals(2, AtlasCacheReuseDelegate.retainedImageCount(), "byte budget must retain at most 2 images");
        assertEquals(singlePageBytes * 2L, AtlasCacheReuseDelegate.retainedBytes());

        // LRU-evicted page2 can no longer supply a fresh cache=null copy, but its digest still serves reuse:content.
        final CTextureAtlas page2NoCache = new CTextureAtlas(source, 64, 64);
        page2NoCache.addEntry(img2.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page2NoCache, true),
                "LRU-evicted page2 must not retain a writable image");

        final CTextureAtlas page2WithPixels = new CTextureAtlas(source, 64, 64);
        page2WithPixels.addEntry(img2.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        page2WithPixels.setCachedAtlasImage(new CImageResource(new CWritableImage(page2Pixels)));
        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page2WithPixels, true),
                "LRU-evicted page2 must keep its lightweight digest for content-verified reuse");

        // Simulate GC clearing all SoftReference<Object> retained images under heap pressure.
        AtlasCacheReuseDelegate.clearSoftImageRefsForTest();
        assertEquals(0, AtlasCacheReuseDelegate.retainedImageCount(), "all soft image references must be cleared");
        assertEquals(0L, AtlasCacheReuseDelegate.retainedBytes(), "tracked bytes must reclaim to zero after GC clear");
        assertEquals(3, AtlasCacheReuseDelegate.outputCount(), "lightweight digests must survive SoftReference GC");

        // Accessing cleared outputs must never throw NPE and must still verify content via digest.
        final CTextureAtlas page3NoCache = new CTextureAtlas(source, 64, 64);
        page3NoCache.addEntry(img3.getGuid(), new CAffine(AffineTransform.getTranslateInstance(8, 8)));
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page3NoCache, true),
                "cleared SoftReference must cleanly fall back without NPE");

        final CTextureAtlas page3WithPixels = new CTextureAtlas(source, 64, 64);
        page3WithPixels.addEntry(img3.getGuid(), new CAffine(AffineTransform.getTranslateInstance(8, 8)));
        page3WithPixels.setCachedAtlasImage(new CImageResource(new CWritableImage(page3Pixels)));
        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page3WithPixels, true),
                "content-verified reuse must still succeed via digest after SoftReference reclamation");
    }

    @Test
    void repeatedEditsToSamePageRetainOnlyLatestWritableImageAndReleaseHistoricalCopies() {
        final long singlePageBytes = 64L * 64L * 4L;
        final CModelImage editable = imageOf(tile(0xFF226688));
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        page.addEntry(editable.getGuid(), new CAffine(AffineTransform.getTranslateInstance(0, 0)));

        BufferedImage firstBuildPixels = null;
        for (int i = 0; i < 5; i++) {
            editable.setModelImageLocalToCanvasTransform(new CAffine(AffineTransform.getTranslateInstance(i * 4, i)));
            page.setupCacheImage$cubism(true, null);
            if (i == 0) {
                firstBuildPixels = copyOf(page.getCachedAtlasImage().getImage().getJBufferedImage());
            }
            AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
            AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
            assertEquals(
                    1,
                    AtlasCacheReuseDelegate.retainedImageCount(),
                    "only the latest build of the same page may retain a CWritableImage (iteration " + i + ")");
            assertEquals(singlePageBytes, AtlasCacheReuseDelegate.retainedBytes());
        }

        assertEquals(5, AtlasCacheReuseDelegate.outputCount(), "all 5 lightweight digests remain available");
        assertEquals(1, AtlasCacheReuseDelegate.retainedImageCount(), "at most 1 retained image for the edited page");

        // Latest signature (i == 4) still supplies a copy to a cache=null instance.
        final CTextureAtlas latestCopy = new CTextureAtlas(source, 64, 64);
        latestCopy.addEntry(editable.getGuid(), new CAffine(AffineTransform.getTranslateInstance(0, 0)));
        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, latestCopy, true),
                "latest signature for the page must still supply its retained image");

        // Historical signature (i == 0) has its CWritableImage released, but its digest still verifies content.
        editable.setModelImageLocalToCanvasTransform(new CAffine(AffineTransform.getTranslateInstance(0, 0)));
        final CTextureAtlas oldNoCache = new CTextureAtlas(source, 64, 64);
        oldNoCache.addEntry(editable.getGuid(), new CAffine(AffineTransform.getTranslateInstance(0, 0)));
        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, oldNoCache, true),
                "historical signature's CWritableImage must have been released immediately");

        final CTextureAtlas oldWithPixels = new CTextureAtlas(source, 64, 64);
        oldWithPixels.addEntry(editable.getGuid(), new CAffine(AffineTransform.getTranslateInstance(0, 0)));
        oldWithPixels.setCachedAtlasImage(new CImageResource(new CWritableImage(firstBuildPixels)));
        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, oldWithPixels, true),
                "historical signature must still keep its lightweight digest for reuse:content");
    }

    @Test
    void singlePageTryReuseHitsSharedDocumentSourceDigestCacheAndInvalidatesOnEdgeFillAndClose() {
        // 1. Async record populates DOCUMENT_SOURCE_DIGESTS; subsequent unknown-instance tryReuse hits with 0 scans.
        final CountingBufferedImage src = new CountingBufferedImage(16, 16, 0xFF3377AA, 0);
        final CModelImage modelImg = imageOf(src);
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));

        page.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertTrue(AtlasCacheReuseDelegate.sourceDigestCacheSize() >= 1);

        src.resetCounts();
        final CTextureAtlas noCacheCopy = new CTextureAtlas(source, 64, 64);
        noCacheCopy.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, noCacheCopy, true));
        assertEquals(
                0,
                src.callerThreadScans(),
                "single-page tryReuse (cache==null) must reuse shared source digest without scanning EDT pixels");
        assertEquals(0, src.delegateScans());

        final CTextureAtlas contentCopy = new CTextureAtlas(source, 64, 64);
        contentCopy.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));
        contentCopy.setCachedAtlasImage(new CImageResource(
                new CWritableImage(copyOf(page.getCachedAtlasImage().getImage().getJBufferedImage()))));
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, contentCopy, true));
        assertEquals(
                0,
                src.callerThreadScans(),
                "single-page tryReuse (unknown with cache) must reuse shared source digest without scanning source");
        assertEquals(0, src.delegateScans());

        // 2. prepareReuseOffEdt also populates DOCUMENT_SOURCE_DIGESTS for subsequent single-page tryReuse.
        final CountingBufferedImage src2 = new CountingBufferedImage(16, 16, 0xFF994422, 0);
        final CModelImage modelImg2 = imageOf(src2);
        final CTextureAtlas page2 = new CTextureAtlas(source, 64, 64);
        page2.addEntry(modelImg2.getGuid(), new CAffine(AffineTransform.getTranslateInstance(8, 8)));

        final AtlasCacheReuseDelegate.PreparedPageReuse prep = AtlasCacheReuseDelegate.prepareReuseOffEdt(
                CTextureAtlas.class, page2, true, AtlasCacheReuseDelegate.newBatchDigestCache());
        assertNotNull(prep);
        assertEquals(1, src2.delegateScans(), "prepareReuseOffEdt hashes src2 once off-EDT");

        src2.resetCounts();
        final CTextureAtlas page2Copy = new CTextureAtlas(source, 64, 64);
        page2Copy.addEntry(modelImg2.getGuid(), new CAffine(AffineTransform.getTranslateInstance(8, 8)));
        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page2Copy, true));
        assertEquals(
                0, src2.callerThreadScans(), "single-page tryReuse must reuse digest populated by prepareReuseOffEdt");

        // 3. privatePath edge-fill invalidates modified source in DOCUMENT_SOURCE_DIGESTS and re-hashes post-fill.
        src2.resetCounts();
        src2.setRGB(0, 0, 0x00994422);
        page2.setupCacheImage$cubism(true, null);
        final java.util.Set<BufferedImage> modified =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        modified.add(src2);
        prep.recordEdgeFillMutations(modified);
        AtlasCacheReuseDelegate.beginPreparedCommit(prep, AtlasCacheReuseDelegate.newBatchDigestCache());
        try {
            assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page2, true));
            AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page2, true);
        } finally {
            AtlasCacheReuseDelegate.endPreparedCommit();
        }
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(1, src2.delegateScans(), "edge-fill-modified source must be re-hashed post-bake");

        // Copy now hits the newly recorded post-edge-fill digest with 0 EDT scans.
        src2.resetCounts();
        final CTextureAtlas page2PostCopy = new CTextureAtlas(source, 64, 64);
        page2PostCopy.addEntry(modelImg2.getGuid(), new CAffine(AffineTransform.getTranslateInstance(8, 8)));
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page2PostCopy, true));
        assertEquals(0, src2.callerThreadScans());

        // 4. releaseRetainedOutputs clears the document-scoped source digest cache.
        AtlasCacheReuseDelegate.releaseRetainedOutputs();
        assertEquals(0, AtlasCacheReuseDelegate.sourceDigestCacheSize());
    }

    @Test
    void singlePageTryReuseEdtPixelThresholdFallsBackAndRecordsAsynchronously() {
        // Populate OUTPUTS so unknown-instance branches enter signature evaluation.
        buildAndRecord();
        // Set a tight EDT scan threshold (256 pixels = 16x16).
        AtlasCacheReuseDelegate.setMaxEdtScanPixelsForTest(256L);

        // 1. Cold uncached source image (32x32 = 1024 pixels > 256) fast-falls back with 0 EDT scans.
        final CountingBufferedImage coldSrc = new CountingBufferedImage(32, 32, 0xFF4488CC, 0);
        final CModelImage coldModelImg = imageOf(coldSrc);
        final CTextureAtlas coldPage = new CTextureAtlas(source, 64, 64);
        coldPage.addEntry(coldModelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(0, 0)));

        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, coldPage, false));
        assertEquals(
                0, coldSrc.callerThreadScans(), "cold source exceeding EDT pixel threshold must not be scanned on EDT");
        assertEquals(0, coldSrc.delegateScans());
        assertTrue(
                AtlasCacheReuseDelegate.hasPendingSinglePage(),
                "fast-fallback must retain pending snapshot for async recording");

        // Native rebuild + rebuilt() hashes off-EDT and populates DOCUMENT_SOURCE_DIGESTS.
        coldPage.setupCacheImage$cubism(false, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, coldPage, false);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(0, coldSrc.callerThreadScans(), "async record must not scan source on EDT");
        assertEquals(1, coldSrc.delegateScans(), "async record must hash source once on background thread");

        // Now a fresh cache=null copy hits the cached digest with 0 EDT scans even though 1024 > 256.
        coldSrc.resetCounts();
        final CTextureAtlas warmCopy = new CTextureAtlas(source, 64, 64);
        warmCopy.addEntry(coldModelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(0, 0)));
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, warmCopy, false));
        assertEquals(0, coldSrc.callerThreadScans());
        assertEquals(0, coldSrc.delegateScans());

        // 2. Installed atlas cache (64x64 = 4096 pixels > 256) skips synchronous pixelDigest(installed) on EDT.
        final CountingBufferedImage installedLarge = new CountingBufferedImage(64, 64, 0xFF112233, 0);
        final CTextureAtlas copyWithLargeCache = new CTextureAtlas(source, 64, 64);
        copyWithLargeCache.addEntry(coldModelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(0, 0)));
        copyWithLargeCache.setCachedAtlasImage(new CImageResource(new CWritableImage(installedLarge)));

        assertFalse(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, copyWithLargeCache, false));
        assertEquals(
                0,
                installedLarge.callerThreadScans(),
                "installed atlas exceeding EDT pixel threshold must not be scanned synchronously on EDT");
        assertEquals(0, installedLarge.delegateScans());
        assertTrue(AtlasCacheReuseDelegate.hasPendingSinglePage());
    }

    @Test
    void storedRecordBranchHitsSharedSourceDigestCacheWithoutEdtRescan() {
        final CountingBufferedImage src = new CountingBufferedImage(32, 32, 0xFF2266AA, 0);
        final CModelImage modelImg = imageOf(src);
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(4, 4)));

        page.setupCacheImage$cubism(true, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, true);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(1, AtlasCacheReuseDelegate.recordCount());
        assertTrue(AtlasCacheReuseDelegate.sourceDigestCacheSize() >= 1);

        // Even with a tight EDT scan budget smaller than 32x32 (1024 > 256), a warm
        // DOCUMENT_SOURCE_DIGESTS entry allows the stored != null branch to reuse with 0 scans.
        AtlasCacheReuseDelegate.setMaxEdtScanPixelsForTest(256L);
        src.resetCounts();
        page.setDirty_cachedAtlasImage(true);
        assertTrue(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, true),
                "stored != null must reuse via shared DOCUMENT_SOURCE_DIGESTS without rescanning");
        assertFalse(page.isDirty_cachedAtlasImage(), "reuse must clear isDirty_cachedAtlasImage");
        assertEquals(0, src.callerThreadScans(), "warm shared digest must perform 0 EDT scans");
        assertEquals(0, src.delegateScans(), "warm shared digest must perform 0 delegate scans");
        assertFalse(AtlasCacheReuseDelegate.hasPendingSinglePage(), "reuse must not leave a pending snapshot");
    }

    @Test
    void storedRecordBranchRespectsEdtPixelBudgetAndRecoversAfterAsyncRebuild() {
        final CountingBufferedImage src = new CountingBufferedImage(32, 32, 0xFF5588BB, 0);
        final CModelImage modelImg = imageOf(src);
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(2, 2)));

        page.setupCacheImage$cubism(false, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, false);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(1, AtlasCacheReuseDelegate.recordCount());

        // Clear DOCUMENT_SOURCE_DIGESTS while keeping RECORDS, and set EDT scan budget below 32x32.
        AtlasCacheReuseDelegate.releaseRetainedOutputs();
        assertEquals(0, AtlasCacheReuseDelegate.sourceDigestCacheSize());
        assertEquals(1, AtlasCacheReuseDelegate.recordCount());
        AtlasCacheReuseDelegate.setMaxEdtScanPixelsForTest(256L);
        src.resetCounts();

        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, false),
                "stored != null must fall back when uncached source pixels exceed maxEdtScanPixels");
        assertEquals(0, src.callerThreadScans(), "budget-exceeded fallback must perform 0 EDT scans");
        assertEquals(0, src.delegateScans(), "budget-exceeded fallback must perform 0 delegate scans");
        assertEquals(0, AtlasCacheReuseDelegate.recordCount(), "budget-exceeded fallback must clear stale RECORDS");
        assertTrue(
                AtlasCacheReuseDelegate.hasPendingSinglePage(),
                "budget-exceeded fallback must register PENDING_SINGLE_PAGE for async recording");

        // Native rebuild + rebuilt() hashes off-EDT and re-populates DOCUMENT_SOURCE_DIGESTS.
        page.setupCacheImage$cubism(false, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, false);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(0, src.callerThreadScans(), "async record must not scan on EDT");
        assertEquals(1, src.delegateScans(), "async record must scan source once off-EDT");

        // Subsequent stored != null check now hits DOCUMENT_SOURCE_DIGESTS with 0 scans despite 1024 > 256.
        src.resetCounts();
        page.setDirty_cachedAtlasImage(true);
        assertTrue(AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, false));
        assertFalse(page.isDirty_cachedAtlasImage());
        assertEquals(0, src.callerThreadScans());
        assertEquals(0, src.delegateScans());
    }

    @Test
    void storedRecordBranchDetectsTamperedUncachedPixelsAsSignatureChanged() {
        final CountingBufferedImage src = new CountingBufferedImage(16, 16, 0xFF336699, 0);
        final CModelImage modelImg = imageOf(src);
        final CTextureAtlas page = new CTextureAtlas(source, 64, 64);
        page.addEntry(modelImg.getGuid(), new CAffine(AffineTransform.getTranslateInstance(0, 0)));

        page.setupCacheImage$cubism(false, null);
        AtlasCacheReuseDelegate.rebuilt(CTextureAtlas.class, page, false);
        AtlasCacheReuseDelegate.awaitPendingAsyncRecords();
        assertEquals(1, AtlasCacheReuseDelegate.recordCount());

        // Evict shared digest cache while retaining RECORDS, then tamper with source pixels in place.
        AtlasCacheReuseDelegate.releaseRetainedOutputs();
        assertEquals(1, AtlasCacheReuseDelegate.recordCount());
        src.resetCounts();
        src.setRGB(4, 4, 0xFFFFFFFF);

        assertFalse(
                AtlasCacheReuseDelegate.tryReuse(CTextureAtlas.class, page, false),
                "tampered uncached pixels within EDT budget must return miss:signature-changed");
        assertEquals(1, src.callerThreadScans(), "uncached pixels within budget must be hashed to verify content");
        assertEquals(0, AtlasCacheReuseDelegate.recordCount(), "signature mismatch must evict stale RECORDS entry");
        assertTrue(
                AtlasCacheReuseDelegate.hasPendingSinglePage(),
                "signature mismatch must register PENDING_SINGLE_PAGE for post-rebuild recording");
    }
}
