package dev.turboism.adapter.cubism.optimization.atlas;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.cubism.optimization.atlas.image.AtlasTileBboxDelegate;
import dev.turboism.adapter.cubism.optimization.atlas.image.AtlasTileBboxPatcher;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Field;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies parallel unique-source pre-fill, pre-edge-filled {@link AtlasTileBboxDelegate} skip
 * contract, shared read-only source wave parallelization, and exact {@code MethodHandle} binding
 * in {@link AtlasTilePageCompositor}.
 */
final class AtlasTilePageCompositorTest {

    @Test
    void directEdgeFillRowMajorMatchesWithAndWithoutInternalParallelism() {
        final Random rng = new Random(0xC0FFEE42L);
        for (final int[] dims : new int[][] {{48, 48}, {127, 93}, {320, 260}, {513, 385}}) {
            final int w = dims[0];
            final int h = dims[1];
            final BufferedImage parallelImg = createPatternImage(rng, w, h);
            final BufferedImage serialImg = copyImage(parallelImg);

            assertTrue(DirectEdgeFillOp.tryEdgeFill(parallelImg, 3, true));
            assertTrue(DirectEdgeFillOp.tryEdgeFill(serialImg, 3, false));
            assertArrayEquals(
                    ((DataBufferInt) parallelImg.getRaster().getDataBuffer()).getData(),
                    ((DataBufferInt) serialImg.getRaster().getDataBuffer()).getData(),
                    "Mismatch for " + w + "x" + h);
        }
    }

    @Test
    void shouldParallelizeWaveAllowsSharedPrefilledReadOnlySourcesAndRejectsMutableSharedSources() {
        final BufferedImage shared = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage other = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        final DisjointTileWavePlanner.TileBounds b0 = new DisjointTileWavePlanner.TileBounds(0, 0, 400, 400);
        final DisjointTileWavePlanner.TileBounds b1 = new DisjointTileWavePlanner.TileBounds(500, 0, 900, 400);
        final AffineTransform t = new AffineTransform();

        final AtlasTilePageCompositor.TileWork ro0 =
                new AtlasTilePageCompositor.TileWork("ro0", null, shared, t, t, b0, false, false);
        final AtlasTilePageCompositor.TileWork ro1 =
                new AtlasTilePageCompositor.TileWork("ro1", null, shared, t, t, b1, false, false);
        final AtlasTilePageCompositor.TileWork down0 =
                new AtlasTilePageCompositor.TileWork("d0", null, shared, t, t, b0, false, true);
        final AtlasTilePageCompositor.TileWork downOther =
                new AtlasTilePageCompositor.TileWork("d1", null, other, t, t, b1, false, true);

        final Map<BufferedImage, Boolean> prefilled = new IdentityHashMap<>();
        prefilled.put(shared, Boolean.TRUE);
        final int[] wave = {0, 1};

        // Shared pre-filled non-downscaling tiles are read-only -> parallel allowed.
        assertTrue(AtlasTilePageCompositor.shouldParallelizeWave(true, List.of(ro0, ro1), wave, true, prefilled));

        // Shared source where one tile downscales -> mutable fallback -> serial required.
        assertFalse(AtlasTilePageCompositor.shouldParallelizeWave(true, List.of(ro0, down0), wave, true, prefilled));
        assertFalse(AtlasTilePageCompositor.shouldParallelizeWave(true, List.of(down0, ro1), wave, true, prefilled));

        // Shared source that was NOT pre-filled when edgeFill=true -> serial required.
        assertFalse(AtlasTilePageCompositor.shouldParallelizeWave(
                true, List.of(ro0, ro1), wave, true, new IdentityHashMap<>()));

        // Shared source when edgeFill=false is strictly read-only -> parallel allowed.
        assertTrue(AtlasTilePageCompositor.shouldParallelizeWave(
                true, List.of(ro0, ro1), wave, false, new IdentityHashMap<>()));

        // Distinct sources where one downscales -> no shared mutable source -> parallel allowed.
        assertTrue(AtlasTilePageCompositor.shouldParallelizeWave(true, List.of(ro0, downOther), wave, true, prefilled));

        // Inside outer multi-page worker -> always serial.
        AtlasTilePageCompositor.enterMultiPageWorker();
        try {
            assertFalse(AtlasTilePageCompositor.shouldParallelizeWave(true, List.of(ro0, ro1), wave, true, prefilled));
        } finally {
            AtlasTilePageCompositor.exitMultiPageWorker();
        }
    }

    @Test
    void atlasHostHandlesHas29ErasedHandlesAndZeroPolymorphicInvokes() throws Exception {
        final Class<?> handlesClass = Class.forName(AtlasTilePageCompositor.class.getName() + "$AtlasHostHandles");
        int handleFields = 0;
        for (final Field field : handlesClass.getDeclaredFields()) {
            if (MethodHandle.class.equals(field.getType())) {
                handleFields++;
            }
        }
        assertEquals(29, handleFields, "Expected 29 MethodHandle fields in AtlasHostHandles");

        final String resource = handlesClass.getName().replace('.', '/') + ".class";
        final byte[] bytecode;
        try (InputStream in = handlesClass.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, "Missing class resource " + resource);
            bytecode = in.readAllBytes();
        }

        final AtomicInteger polymorphicInvokeCount = new AtomicInteger();
        final AtomicInteger exactInvokeCount = new AtomicInteger();
        new ClassReader(bytecode)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String nm,
                                            final String desc,
                                            final boolean isInterface) {
                                        if ("java/lang/invoke/MethodHandle".equals(owner)) {
                                            if ("invoke".equals(nm)) {
                                                polymorphicInvokeCount.incrementAndGet();
                                            } else if ("invokeExact".equals(nm)) {
                                                exactInvokeCount.incrementAndGet();
                                            }
                                        }
                                    }
                                };
                            }
                        },
                        0);

        assertEquals(0, polymorphicInvokeCount.get(), "AtlasHostHandles must not use polymorphic MethodHandle.invoke");
        assertEquals(29, exactInvokeCount.get(), "AtlasHostHandles must invoke all 29 handles via invokeExact");
    }

    @Test
    void preEdgeFilledSourceThreadLocalRestoresNestedScopesCleanly() {
        final BufferedImage first = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage second = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        assertFalse(DirectEdgeFillOp.isPreEdgeFilledSource(first));
        final BufferedImage prev0 = DirectEdgeFillOp.enterPreEdgeFilledSource(first);
        assertNull(prev0);
        assertTrue(DirectEdgeFillOp.isPreEdgeFilledSource(first));
        assertFalse(DirectEdgeFillOp.isPreEdgeFilledSource(second));
        try {
            final BufferedImage prev1 = DirectEdgeFillOp.enterPreEdgeFilledSource(second);
            assertSame(first, prev1);
            assertTrue(DirectEdgeFillOp.isPreEdgeFilledSource(second));
            assertFalse(DirectEdgeFillOp.isPreEdgeFilledSource(first));
            DirectEdgeFillOp.exitPreEdgeFilledSource(prev1);
            assertTrue(DirectEdgeFillOp.isPreEdgeFilledSource(first));
        } finally {
            DirectEdgeFillOp.exitPreEdgeFilledSource(prev0);
        }
        assertFalse(DirectEdgeFillOp.isPreEdgeFilledSource(first));
        assertNull(DirectEdgeFillOp.enterPreEdgeFilledSource(null));
    }

    @Test
    void parallelPrefillSharedWavesAndBboxEdgeFillSkipMatchOriginalBitForBit() throws Exception {
        final Random rng = new Random(0x517C_CAFE);
        final CompositorHostEnv env = CompositorHostEnv.create();

        // 1) Verify parallel pre-fill across 210 small unique sources (< 65_536 px each)
        //    plus shared non-downscaling rotated/scaled tiles in the same disjoint wave,
        //    and confirm AtlasTileBboxDelegate skips host.edgeFill for pre-filled non-downscaling tiles.
        final int smallSourceCount = 210;
        final List<BufferedImage> parallelSources = new ArrayList<>(smallSourceCount);
        final List<BufferedImage> referenceSources = new ArrayList<>(smallSourceCount);
        final Set<Thread> prefillThreads = ConcurrentHashMap.newKeySet();
        for (int i = 0; i < smallSourceCount; i++) {
            final BufferedImage base = createPatternImage(rng, 40, 40);
            referenceSources.add(copyImage(base));
            parallelSources.add(
                    new BufferedImage(base.getColorModel(), base.copyData(null), base.isAlphaPremultiplied(), null) {
                        @Override
                        public java.awt.image.WritableRaster getRaster() {
                            prefillThreads.add(Thread.currentThread());
                            return super.getRaster();
                        }
                    });
        }

        // Build a 4096x2048 atlas with:
        // - 208 small exact-aligned tiles (one per unique source)
        // - 2 shared large non-downscaling rotated/scaled tiles referencing source[208] (disjoint, area >= 262_144)
        // - 1 downscaling tile referencing source[209] (scale = 0.35 <= 0.45)
        final List<TileSpec> parallelTiles = new ArrayList<>();
        final List<TileSpec> referenceTiles = new ArrayList<>();
        for (int i = 0; i < 208; i++) {
            final int col = i % 32;
            final int row = i / 32;
            final AffineTransform tr = AffineTransform.getTranslateInstance(col * 44, row * 44);
            parallelTiles.add(new TileSpec("exact-" + i, parallelSources.get(i), tr));
            referenceTiles.add(new TileSpec("exact-" + i, referenceSources.get(i), new AffineTransform(tr)));
        }

        // Large shared source (320x320) placed twice in disjoint slots with scale/rotation > 0.45.
        final BufferedImage sharedLargeRef = createPatternImage(rng, 320, 320);
        final BufferedImage sharedLargePar = copyImage(sharedLargeRef);
        final AffineTransform sharedTr0 = new AffineTransform();
        sharedTr0.translate(100.5, 420.25);
        sharedTr0.rotate(Math.toRadians(11.0));
        sharedTr0.scale(1.25, 1.15);
        final AffineTransform sharedTr1 = new AffineTransform();
        sharedTr1.translate(900.5, 420.25);
        sharedTr1.rotate(Math.toRadians(-9.0));
        sharedTr1.scale(1.2, 1.3);
        parallelTiles.add(new TileSpec("shared-rot-0", sharedLargePar, sharedTr0));
        parallelTiles.add(new TileSpec("shared-rot-1", sharedLargePar, sharedTr1));
        referenceTiles.add(new TileSpec("shared-rot-0", sharedLargeRef, new AffineTransform(sharedTr0)));
        referenceTiles.add(new TileSpec("shared-rot-1", sharedLargeRef, new AffineTransform(sharedTr1)));

        // Downscaling tile (scale 0.35 <= 0.45) placed in disjoint slot.
        final BufferedImage downscaleRef = createPatternImage(rng, 120, 120);
        final BufferedImage downscalePar = copyImage(downscaleRef);
        final AffineTransform downTr = new AffineTransform();
        downTr.translate(1800.0, 420.0);
        downTr.scale(0.35, 0.35);
        parallelTiles.add(new TileSpec("downscale-0", downscalePar, downTr));
        referenceTiles.add(new TileSpec("downscale-0", downscaleRef, new AffineTransform(downTr)));

        final AtomicInteger hostEdgeFillCalls = new AtomicInteger();
        final Set<Thread> gDrawThreads = ConcurrentHashMap.newKeySet();
        env.setHooks(
                (img, dist) -> hostEdgeFillCalls.incrementAndGet(),
                (dst, src) -> gDrawThreads.add(Thread.currentThread()));

        final Object atlas = env.newAtlas("atlas-4k", 2048, 1024, parallelTiles);
        final Object baked = AtlasTilePageCompositor.bakeAtlasWritableImage(env.atlasClass, atlas, true, null, true);
        assertNotNull(baked, "bakeAtlasWritableImage must succeed with exact AtlasHostHandles");
        final BufferedImage actualImg = env.getWritableBufferedImage(baked);

        // Pre-fill must have executed across multiple threads when > 1 core is available.
        if (Runtime.getRuntime().availableProcessors() > 1) {
            assertTrue(
                    prefillThreads.size() > 1,
                    "Expected parallel pre-fill across 210 small unique sources, saw " + prefillThreads.size());
        }
        // Only the downscaling tile (1 tile, calling g.a -> 2 passes in fixture) should invoke host.edgeFill inside
        // AtlasTileBboxDelegate; the 2 shared pre-filled non-downscaling rotated tiles must invoke host.edgeFill 0
        // times.
        assertEquals(
                1,
                hostEdgeFillCalls.get(),
                "Expected host.edgeFill only for the single downscaling tile, not for pre-filled non-downscaling tiles");

        // Compare pixel-for-pixel (SHA-256) against a reference bake where every tile goes through
        // original un-skipped g.a (including edgeFill on s7) + final page edgeFill.
        final BufferedImage expectedImg = renderReferencePage(env, 2048, 1024, referenceTiles);
        assertArrayEquals(
                sha256(expectedImg),
                sha256(actualImg),
                "Composited page SHA-256 must match original host pipeline bit-for-bit");

        // 2) Verify direct external call to AtlasTileBboxDelegate (without compositor pre-fill marker)
        //    still invokes host.edgeFill.
        hostEdgeFillCalls.set(0);
        final BufferedImage extDst = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D extG = extDst.createGraphics();
        try {
            extG.translate(10.5, 12.5);
            env.invokePatchedGDraw(extDst, extG, createPatternImage(rng, 32, 32), 0.45, true);
        } finally {
            extG.dispose();
        }
        assertEquals(1, hostEdgeFillCalls.get(), "Direct external draw must still run host.edgeFill");

        // 3) Verify inside enterMultiPageWorker(), pre-fill stays single-threaded on the caller thread.
        final Set<Thread> multiPagePrefillThreads = ConcurrentHashMap.newKeySet();
        final List<TileSpec> mpTiles = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            final BufferedImage base = createPatternImage(rng, 32, 32);
            final BufferedImage tracked =
                    new BufferedImage(base.getColorModel(), base.copyData(null), base.isAlphaPremultiplied(), null) {
                        @Override
                        public java.awt.image.WritableRaster getRaster() {
                            multiPagePrefillThreads.add(Thread.currentThread());
                            return super.getRaster();
                        }
                    };
            mpTiles.add(new TileSpec("mp-" + i, tracked, AffineTransform.getTranslateInstance(i * 36, 0)));
        }
        final Object mpAtlas = env.newAtlas("mp-atlas", 1200, 64, mpTiles);
        AtlasTilePageCompositor.enterMultiPageWorker();
        try {
            assertNotNull(AtlasTilePageCompositor.bakeAtlasWritableImage(env.atlasClass, mpAtlas, true, null, true));
        } finally {
            AtlasTilePageCompositor.exitMultiPageWorker();
        }
        assertEquals(
                Set.of(Thread.currentThread()),
                multiPagePrefillThreads,
                "Multi-page worker must keep pre-fill serial on the worker thread");
    }

    @Test
    void pageLevelEdgeFillDisablesNestedParallelismInMultiPageWorkerAndPreservesSinglePageParity() throws Exception {
        final Random rng = new Random(0xE11A_2026L);
        final CompositorHostEnv env = CompositorHostEnv.create();
        final BufferedImage src = createPatternImage(rng, 128, 128);
        final List<TileSpec> tiles = List.of(
                new TileSpec("t0", copyImage(src), AffineTransform.getTranslateInstance(64, 64)),
                new TileSpec("t1", copyImage(src), AffineTransform.getTranslateInstance(520, 200)));

        // Page dimensions 1024x512 = 524_288 px >> DirectEdgeFillOp.PARALLEL_PIXEL_THRESHOLD (65_536 px).
        final Object singlePageAtlas = env.newAtlas("single-page", 1024, 512, tiles);
        final Object multiPageAtlas = env.newAtlas("multi-page", 1024, 512, tiles);
        final Object serialFlagAtlas = env.newAtlas("serial-flag", 1024, 512, tiles);

        // 1) Multi-page worker: must NOT fan out page-level DirectEdgeFillOp onto ForkJoinPool workers.
        final BufferedImage multiPageImg;
        final ForkJoinPool multiPool = new ForkJoinPool(4);
        try {
            multiPageImg = multiPool
                    .submit(() -> {
                        AtlasTilePageCompositor.enterMultiPageWorker();
                        try {
                            final Object baked = AtlasTilePageCompositor.bakeAtlasWritableImage(
                                    env.atlasClass, multiPageAtlas, true, null, true);
                            assertNotNull(baked);
                            return env.getWritableBufferedImage(baked);
                        } catch (final Exception e) {
                            throw new IllegalStateException(e);
                        } finally {
                            AtlasTilePageCompositor.exitMultiPageWorker();
                        }
                    })
                    .get();
            assertEquals(
                    1,
                    multiPool.getPoolSize(),
                    "inMultiPageWorker() must not fan out page-level edge fill onto additional ForkJoin workers");
        } finally {
            multiPool.shutdownNow();
        }

        // 2) allowParallelTiles == false: must NOT fan out page-level DirectEdgeFillOp onto ForkJoinPool workers.
        final BufferedImage serialFlagImg;
        final ForkJoinPool serialFlagPool = new ForkJoinPool(4);
        try {
            serialFlagImg = serialFlagPool
                    .submit(() -> {
                        try {
                            final Object baked = AtlasTilePageCompositor.bakeAtlasWritableImage(
                                    env.atlasClass, serialFlagAtlas, true, null, false);
                            assertNotNull(baked);
                            return env.getWritableBufferedImage(baked);
                        } catch (final Exception e) {
                            throw new IllegalStateException(e);
                        }
                    })
                    .get();
            assertEquals(
                    1,
                    serialFlagPool.getPoolSize(),
                    "allowParallelTiles == false must not fan out page-level edge fill onto additional ForkJoin workers");
        } finally {
            serialFlagPool.shutdownNow();
        }

        // 3) Single-page path (allowParallelTiles == true && !inMultiPageWorker()): parallelizes and matches
        // bit-for-bit.
        final BufferedImage singlePageImg;
        final ForkJoinPool singlePool = new ForkJoinPool(4);
        try {
            singlePageImg = singlePool
                    .submit(() -> {
                        try {
                            final Object baked = AtlasTilePageCompositor.bakeAtlasWritableImage(
                                    env.atlasClass, singlePageAtlas, true, null, true);
                            assertNotNull(baked);
                            return env.getWritableBufferedImage(baked);
                        } catch (final Exception e) {
                            throw new IllegalStateException(e);
                        }
                    })
                    .get();
            if (Runtime.getRuntime().availableProcessors() > 1) {
                assertTrue(singlePool.getPoolSize() > 1, "Single-page path must retain intra-page parallel edge fill");
            }
        } finally {
            singlePool.shutdownNow();
        }

        final byte[] expectedHash = sha256(singlePageImg);
        assertArrayEquals(
                expectedHash,
                sha256(multiPageImg),
                "Multi-page serial edge fill must match single-page parallel output bit-for-bit");
        assertArrayEquals(
                expectedHash,
                sha256(serialFlagImg),
                "allowParallelTiles=false edge fill must match single-page parallel output bit-for-bit");
    }

    @Test
    void serialShortCircuitSkipsWavePlannerAndMatchesParallelParity() throws Exception {
        final Random rng = new Random(0x5E21_A101L);
        final CompositorHostEnv env = CompositorHostEnv.create();
        final List<TileSpec> tiles = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            final BufferedImage src = createPatternImage(rng, 48, 48);
            tiles.add(new TileSpec("tile-" + i, src, AffineTransform.getTranslateInstance((i % 4) * 56, (i / 4) * 56)));
        }

        // Parallel baseline invokes wave planner.
        final List<TileSpec> parCopies = new ArrayList<>(tiles.size());
        for (final TileSpec t : tiles) {
            parCopies.add(new TileSpec(t.name, copyImage(t.src), new AffineTransform(t.transform)));
        }
        final Object parAtlas = env.newAtlas("par-baseline", 256, 256, parCopies);
        final long beforePar = DisjointTileWavePlanner.planWavesInvocations();
        final Object parBaked =
                AtlasTilePageCompositor.bakeAtlasWritableImage(env.atlasClass, parAtlas, true, null, true);
        assertNotNull(parBaked);
        assertEquals(
                beforePar + 1,
                DisjointTileWavePlanner.planWavesInvocations(),
                "Parallel bake with >= 2 tiles must invoke DisjointTileWavePlanner.planWaves");
        final byte[] expectedHash = sha256(env.getWritableBufferedImage(parBaked));

        // 1) allowParallelTiles == false skips wave planner completely and matches bit-for-bit.
        final List<TileSpec> serialFlagCopies = new ArrayList<>(tiles.size());
        for (final TileSpec t : tiles) {
            serialFlagCopies.add(new TileSpec(t.name, copyImage(t.src), new AffineTransform(t.transform)));
        }
        final Object serialFlagAtlas = env.newAtlas("serial-flag-skip", 256, 256, serialFlagCopies);
        final long beforeSerialFlag = DisjointTileWavePlanner.planWavesInvocations();
        final Object serialFlagBaked =
                AtlasTilePageCompositor.bakeAtlasWritableImage(env.atlasClass, serialFlagAtlas, true, null, false);
        assertNotNull(serialFlagBaked);
        assertEquals(
                beforeSerialFlag,
                DisjointTileWavePlanner.planWavesInvocations(),
                "allowParallelTiles=false must skip DisjointTileWavePlanner.planWaves");
        assertArrayEquals(expectedHash, sha256(env.getWritableBufferedImage(serialFlagBaked)));

        // 2) Inside multi-page worker skips wave planner completely even when allowParallelTiles == true.
        final List<TileSpec> multiCopies = new ArrayList<>(tiles.size());
        for (final TileSpec t : tiles) {
            multiCopies.add(new TileSpec(t.name, copyImage(t.src), new AffineTransform(t.transform)));
        }
        final Object multiAtlas = env.newAtlas("multi-worker-skip", 256, 256, multiCopies);
        final long beforeMulti = DisjointTileWavePlanner.planWavesInvocations();
        final Object multiBaked;
        AtlasTilePageCompositor.enterMultiPageWorker();
        try {
            multiBaked = AtlasTilePageCompositor.bakeAtlasWritableImage(env.atlasClass, multiAtlas, true, null, true);
        } finally {
            AtlasTilePageCompositor.exitMultiPageWorker();
        }
        assertNotNull(multiBaked);
        assertEquals(
                beforeMulti,
                DisjointTileWavePlanner.planWavesInvocations(),
                "inMultiPageWorker() must skip DisjointTileWavePlanner.planWaves");
        assertArrayEquals(expectedHash, sha256(env.getWritableBufferedImage(multiBaked)));

        // 3) Fewer than MIN_PARALLEL_WAVE_TILES (1 tile) skips wave planner completely.
        final Object singleTileAtlas = env.newAtlas(
                "single-tile-skip",
                128,
                128,
                List.of(new TileSpec(
                        "only-tile", createPatternImage(rng, 32, 32), AffineTransform.getTranslateInstance(8, 8))));
        final long beforeSingleTile = DisjointTileWavePlanner.planWavesInvocations();
        final Object singleTileBaked =
                AtlasTilePageCompositor.bakeAtlasWritableImage(env.atlasClass, singleTileAtlas, true, null, true);
        assertNotNull(singleTileBaked);
        assertEquals(
                beforeSingleTile,
                DisjointTileWavePlanner.planWavesInvocations(),
                "Single-tile page (< MIN_PARALLEL_WAVE_TILES) must skip DisjointTileWavePlanner.planWaves");
    }

    @Test
    void prewarmCacheDeduplicatesSharedModelImageAndResourceAcrossPages() throws Exception {
        final CompositorHostEnv env = CompositorHostEnv.create();
        final BufferedImage sharedSrc = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        final AtomicInteger getImageCalls = new AtomicInteger();
        final BufferedImage trackedSrc =
                new BufferedImage(
                        sharedSrc.getColorModel(), sharedSrc.copyData(null), sharedSrc.isAlphaPremultiplied(), null) {
                    @Override
                    public int getWidth() {
                        getImageCalls.incrementAndGet();
                        return super.getWidth();
                    }
                };

        final Object modelSource = env.modelSourceClass.getConstructor().newInstance();
        final Object texMgr =
                env.modelSourceClass.getMethod("getTextureManager").invoke(modelSource);
        final Object srcWi =
                env.writableClass.getConstructor(BufferedImage.class).newInstance(trackedSrc);
        final Object imgRes = env.imgResClass.getConstructor(env.writableClass).newInstance(srcWi);
        final Object modelImg = env.modelImageClass
                .getConstructor(String.class, env.imgResClass)
                .newInstance("shared-tile", imgRes);
        final Object sharedGuid = env.guidClass.getConstructor().newInstance();
        env.texMgrClass.getMethod("put", env.guidClass, env.modelImageClass).invoke(texMgr, sharedGuid, modelImg);

        final List<Object> pages = new ArrayList<>();
        for (int p = 0; p < 3; p++) {
            final Object cAffine = env.affineClass
                    .getConstructor(AffineTransform.class)
                    .newInstance(AffineTransform.getTranslateInstance(p * 40, 0));
            final Object entry = env.entryClass
                    .getConstructor(env.guidClass, env.affineClass)
                    .newInstance(sharedGuid, cAffine);
            @SuppressWarnings("unchecked")
            final List<Object> pageEntries =
                    (List<Object>) env.arrayListClass.getConstructor().newInstance();
            pageEntries.add(entry);
            pages.add(env.atlasClass
                    .getConstructor(String.class, int.class, int.class, env.modelSourceClass, env.arrayListClass)
                    .newInstance("p-" + p, 256, 256, modelSource, pageEntries));
        }

        final AtlasTilePageCompositor.PrewarmCache cache = AtlasTilePageCompositor.newPrewarmCache();
        for (final Object page : pages) {
            final Object prewarmed = AtlasTilePageCompositor.prewarmAtlasInputs(env.atlasClass, page, true, cache);
            assertNotNull(prewarmed);
            final Object baked = AtlasTilePageCompositor.bakePrewarmedWritableImage(env.atlasClass, prewarmed, false);
            assertNotNull(baked);
        }
        assertTrue(getImageCalls.get() >= 3, "Each page must still compute clipped bounds for its tile");
    }

    private static BufferedImage renderReferencePage(
            final CompositorHostEnv env, final int width, final int height, final List<TileSpec> tiles)
            throws Exception {
        final BufferedImage dst = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = dst.createGraphics();
        try {
            for (final TileSpec spec : tiles) {
                g.setTransform(spec.transform);
                env.invokePatchedGDraw(dst, g, spec.src, 0.45, true);
            }
        } finally {
            g.dispose();
        }
        assertTrue(DirectEdgeFillOp.tryEdgeFill(dst, 3, false));
        return dst;
    }

    private static BufferedImage createPatternImage(final Random rng, final int w, final int h) {
        final BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        final int[] px = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                final boolean border = x < 4 || y < 4 || x >= w - 4 || y >= h - 4;
                if (border) {
                    px[y * w + x] = 0;
                } else {
                    final int a = (rng.nextInt(10) == 0) ? 0 : (128 + rng.nextInt(128));
                    final int r = rng.nextInt(256);
                    final int g = rng.nextInt(256);
                    final int b = rng.nextInt(256);
                    px[y * w + x] = (a << 24) | (r << 16) | (g << 8) | b;
                }
            }
        }
        return img;
    }

    private static BufferedImage copyImage(final BufferedImage src) {
        final BufferedImage copy = new BufferedImage(src.getWidth(), src.getHeight(), src.getType());
        final int[] s = ((DataBufferInt) src.getRaster().getDataBuffer()).getData();
        final int[] d = ((DataBufferInt) copy.getRaster().getDataBuffer()).getData();
        System.arraycopy(s, 0, d, 0, s.length);
        return copy;
    }

    private static byte[] sha256(final BufferedImage img) throws Exception {
        final int[] px = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        final MessageDigest md = MessageDigest.getInstance("SHA-256");
        final byte[] buf = new byte[px.length * 4];
        for (int i = 0; i < px.length; i++) {
            final int v = px[i];
            buf[i * 4] = (byte) (v >>> 24);
            buf[i * 4 + 1] = (byte) (v >>> 16);
            buf[i * 4 + 2] = (byte) (v >>> 8);
            buf[i * 4 + 3] = (byte) v;
        }
        return md.digest(buf);
    }

    private record TileSpec(String name, BufferedImage src, AffineTransform transform) {}

    /**
     * Isolated synthetic Cubism host environment wiring the real {@link AtlasTileBboxPatcher}-patched
     * {@code com.live2d.util.f.g} with a counting hook on {@code jp.noids.graphics.h.a}.
     */
    private static final class CompositorHostEnv {
        final Class<?> atlasClass;
        private final Class<?> modelSourceClass;
        private final Class<?> texMgrClass;
        private final Class<?> modelImageClass;
        private final Class<?> imgResClass;
        private final Class<?> writableClass;
        private final Class<?> colorTypeClass;
        private final Class<?> affineClass;
        private final Class<?> guidClass;
        private final Class<?> arrayListClass;
        private final Class<?> entryClass;
        private final Class<?> gClass;
        private final Object gInstance;
        private final Class<?> hClass;

        private CompositorHostEnv(final ClassLoader loader) throws Exception {
            this.atlasClass = loader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas");
            this.modelSourceClass = loader.loadClass("com.live2d.cubism.doc.model.CModelSource");
            this.texMgrClass = loader.loadClass("com.live2d.cubism.doc.model.texture.CTextureManager");
            this.modelImageClass = loader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImage");
            this.imgResClass = loader.loadClass("com.live2d.graphics.CImageResource");
            this.writableClass = loader.loadClass("com.live2d.graphics.CWritableImage");
            this.colorTypeClass = loader.loadClass("com.live2d.graphics.n");
            this.affineClass = loader.loadClass("com.live2d.type.CAffine");
            this.guidClass = loader.loadClass("com.live2d.type.CModelImageGuid");
            this.arrayListClass = loader.loadClass("com.live2d.type.CArrayList");
            this.entryClass =
                    loader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas$ModelImageEntry");
            this.gClass = loader.loadClass("com.live2d.util.f.g");
            this.gInstance = gClass.getField("a").get(null);
            this.hClass = loader.loadClass("jp.noids.graphics.h");
        }

        static CompositorHostEnv create() throws Exception {
            final Map<String, byte[]> classes = new HashMap<>();
            classes.put("com.live2d.graphics.n", genColorType());
            classes.put("jp.noids.graphics.h", genHookedEdgeFillH());
            classes.put("jp.noids.util.UtCache", loadFixtureBytes("jp/noids/util/UtCache.class"));
            classes.put("com.live2d.type.CAffine", genCAffine());
            classes.put("com.live2d.type.CModelImageGuid", genCModelImageGuid());
            classes.put("com.live2d.type.CArrayList", genCArrayList());
            classes.put("com.live2d.graphics.CImage", genCImage());
            classes.put("com.live2d.graphics.CWritableImage", genCWritableImage());
            classes.put("com.live2d.graphics.CImageResource", genCImageResource());
            classes.put("com.live2d.ui.g", genUiGraphics());
            classes.put("com.live2d.util.a.a", genProgress());
            classes.put("com.live2d.util.a.a$a", genProgressCompanion());
            classes.put("com.live2d.cubism.doc.model.texture.modelImage.CModelImage", genCModelImage());
            classes.put("com.live2d.cubism.doc.model.texture.CTextureManager", genCTextureManager());
            classes.put("com.live2d.cubism.doc.model.CModelSource", genCModelSource());
            classes.put("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas$ModelImageEntry", genEntry());
            classes.put("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas", genAtlas());
            classes.put("com.live2d.util.D", genEdgeHelper());

            // Patch com/live2d/util/f/g with the real AtlasTileBboxPatcher and add a draw hook.
            final byte[] rawG = loadFixtureBytes("com/live2d/util/f/g.class");
            final byte[] bboxPatchedG = AtlasTileBboxPatcher.patch(rawG, "com/live2d/util/f/g");
            classes.put("com.live2d.util.f.g", bboxPatchedG);

            final ClassLoader loader = new ClassLoader(AtlasTilePageCompositorTest.class.getClassLoader()) {
                @Override
                protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                    synchronized (getClassLoadingLock(name)) {
                        final byte[] definedBytes = classes.get(name);
                        if (definedBytes != null) {
                            Class<?> loaded = findLoadedClass(name);
                            if (loaded == null) {
                                loaded = defineClass(name, definedBytes, 0, definedBytes.length);
                            }
                            if (resolve) {
                                resolveClass(loaded);
                            }
                            return loaded;
                        }
                        return super.loadClass(name, resolve);
                    }
                }
            };
            return new CompositorHostEnv(loader);
        }

        void setHooks(
                final BiConsumer<BufferedImage, Integer> edgeFillHook,
                final BiConsumer<BufferedImage, BufferedImage> gDrawHook)
                throws Exception {
            hClass.getField("edgeFillHook").set(null, edgeFillHook);
        }

        Object newAtlas(final String name, final int w, final int h, final List<TileSpec> specs) throws Exception {
            final Object modelSource = modelSourceClass.getConstructor().newInstance();
            final Object texMgr =
                    modelSourceClass.getMethod("getTextureManager").invoke(modelSource);
            @SuppressWarnings("unchecked")
            final List<Object> entries =
                    (List<Object>) arrayListClass.getConstructor().newInstance();
            final Map<BufferedImage, Object> writableCache = new IdentityHashMap<>();
            for (final TileSpec spec : specs) {
                final Object guid = guidClass.getConstructor().newInstance();
                Object srcWi = writableCache.get(spec.src);
                if (srcWi == null) {
                    srcWi = writableClass.getConstructor(BufferedImage.class).newInstance(spec.src);
                    writableCache.put(spec.src, srcWi);
                }
                final Object imgRes = imgResClass.getConstructor(writableClass).newInstance(srcWi);
                final Object modelImg = modelImageClass
                        .getConstructor(String.class, imgResClass)
                        .newInstance(spec.name, imgRes);
                texMgrClass.getMethod("put", guidClass, modelImageClass).invoke(texMgr, guid, modelImg);
                final Object cAffine =
                        affineClass.getConstructor(AffineTransform.class).newInstance(spec.transform);
                final Object entry =
                        entryClass.getConstructor(guidClass, affineClass).newInstance(guid, cAffine);
                entries.add(entry);
            }
            return atlasClass
                    .getConstructor(String.class, int.class, int.class, modelSourceClass, arrayListClass)
                    .newInstance(name, w, h, modelSource, entries);
        }

        BufferedImage getWritableBufferedImage(final Object writable) throws Exception {
            return (BufferedImage) writableClass.getMethod("getJBufferedImage").invoke(writable);
        }

        void invokePatchedGDraw(
                final BufferedImage dst,
                final Graphics2D g2d,
                final BufferedImage src,
                final double threshold,
                final boolean edgeFill)
                throws Exception {
            gClass.getMethod(
                            "a",
                            BufferedImage.class,
                            Graphics.class,
                            BufferedImage.class,
                            int.class,
                            int.class,
                            double.class,
                            boolean.class)
                    .invoke(gInstance, dst, g2d, src, 0, 0, threshold, edgeFill);
        }

        private static byte[] loadFixtureBytes(final String resource) throws Exception {
            try (InputStream in =
                    AtlasTilePageCompositorTest.class.getClassLoader().getResourceAsStream(resource)) {
                assertNotNull(in, "Missing fixture " + resource);
                return in.readAllBytes();
            }
        }

        /** Generates jp.noids.graphics.h with a public static BiConsumer edgeFillHook delegating to DirectEdgeFillOp. */
        private static byte[] genHookedEdgeFillH() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "jp/noids/graphics/h", null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_STATIC, "edgeFillHook", "Ljava/util/function/BiConsumer;", null, null)
                    .visitEnd();
            final MethodVisitor mv =
                    cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "a", "(Ljava/awt/image/BufferedImage;I)V", null, null);
            mv.visitCode();
            mv.visitFieldInsn(GETSTATIC, "jp/noids/graphics/h", "edgeFillHook", "Ljava/util/function/BiConsumer;");
            final org.objectweb.asm.Label skipHook = new org.objectweb.asm.Label();
            mv.visitJumpInsn(IFNULL, skipHook);
            mv.visitFieldInsn(GETSTATIC, "jp/noids/graphics/h", "edgeFillHook", "Ljava/util/function/BiConsumer;");
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ILOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;", false);
            mv.visitMethodInsn(
                    INVOKEINTERFACE,
                    "java/util/function/BiConsumer",
                    "accept",
                    "(Ljava/lang/Object;Ljava/lang/Object;)V",
                    true);
            mv.visitLabel(skipHook);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ILOAD, 1);
            mv.visitInsn(ICONST_0);
            mv.visitMethodInsn(
                    INVOKESTATIC,
                    "dev/turboism/adapter/cubism/optimization/atlas/DirectEdgeFillOp",
                    "tryEdgeFill",
                    "(Ljava/awt/image/BufferedImage;IZ)Z",
                    false);
            mv.visitInsn(POP);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genColorType() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/graphics/n", null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "c", "Lcom/live2d/graphics/n;", null, null)
                    .visitEnd();
            final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            final MethodVisitor clinit = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
            clinit.visitCode();
            clinit.visitTypeInsn(NEW, "com/live2d/graphics/n");
            clinit.visitInsn(DUP);
            clinit.visitMethodInsn(INVOKESPECIAL, "com/live2d/graphics/n", "<init>", "()V", false);
            clinit.visitFieldInsn(PUTSTATIC, "com/live2d/graphics/n", "c", "Lcom/live2d/graphics/n;");
            clinit.visitInsn(RETURN);
            clinit.visitMaxs(0, 0);
            clinit.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genCAffine() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/type/CAffine", null, "java/awt/geom/AffineTransform", null);
            final MethodVisitor ctor =
                    cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/awt/geom/AffineTransform;)V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 1);
            ctor.visitMethodInsn(
                    INVOKESPECIAL,
                    "java/awt/geom/AffineTransform",
                    "<init>",
                    "(Ljava/awt/geom/AffineTransform;)V",
                    false);
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genCModelImageGuid() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/type/CModelImageGuid", null, "java/lang/Object", null);
            final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genCArrayList() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/type/CArrayList", null, "java/util/ArrayList", null);
            final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genCImage() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/graphics/CImage", null, "java/lang/Object", null);
            final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genCWritableImage() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/graphics/CWritableImage", null, "com/live2d/graphics/CImage", null);
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "bi", "Ljava/awt/image/BufferedImage;", null, null)
                    .visitEnd();

            // ctor(int w, int h, com.live2d.graphics.n type)
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "(IILcom/live2d/graphics/n;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "com/live2d/graphics/CImage", "<init>", "()V", false);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitTypeInsn(NEW, "java/awt/image/BufferedImage");
            mv.visitInsn(DUP);
            mv.visitVarInsn(ILOAD, 1);
            mv.visitVarInsn(ILOAD, 2);
            mv.visitInsn(ICONST_2); // TYPE_INT_ARGB
            mv.visitMethodInsn(INVOKESPECIAL, "java/awt/image/BufferedImage", "<init>", "(III)V", false);
            mv.visitFieldInsn(PUTFIELD, "com/live2d/graphics/CWritableImage", "bi", "Ljava/awt/image/BufferedImage;");
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // ctor(BufferedImage)
            mv = cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/awt/image/BufferedImage;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "com/live2d/graphics/CImage", "<init>", "()V", false);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitFieldInsn(PUTFIELD, "com/live2d/graphics/CWritableImage", "bi", "Ljava/awt/image/BufferedImage;");
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // getJBufferedImage()
            mv = cw.visitMethod(ACC_PUBLIC, "getJBufferedImage", "()Ljava/awt/image/BufferedImage;", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, "com/live2d/graphics/CWritableImage", "bi", "Ljava/awt/image/BufferedImage;");
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // fill(int)
            mv = cw.visitMethod(ACC_PUBLIC, "fill", "(I)V", null, null);
            mv.visitCode();
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // flush()
            mv = cw.visitMethod(ACC_PUBLIC, "flush", "()V", null, null);
            mv.visitCode();
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // getGraphics()
            mv = cw.visitMethod(ACC_PUBLIC, "getGraphics", "()Lcom/live2d/ui/g;", null, null);
            mv.visitCode();
            mv.visitTypeInsn(NEW, "com/live2d/ui/g");
            mv.visitInsn(DUP);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, "com/live2d/graphics/CWritableImage", "bi", "Ljava/awt/image/BufferedImage;");
            mv.visitMethodInsn(
                    INVOKEVIRTUAL, "java/awt/image/BufferedImage", "createGraphics", "()Ljava/awt/Graphics2D;", false);
            mv.visitMethodInsn(INVOKESPECIAL, "com/live2d/ui/g", "<init>", "(Ljava/awt/Graphics2D;)V", false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genUiGraphics() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/ui/g", null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "g2d", "Ljava/awt/Graphics2D;", null, null)
                    .visitEnd();

            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/awt/Graphics2D;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitFieldInsn(PUTFIELD, "com/live2d/ui/g", "g2d", "Ljava/awt/Graphics2D;");
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // a() -> Graphics2D
            mv = cw.visitMethod(ACC_PUBLIC, "a", "()Ljava/awt/Graphics2D;", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, "com/live2d/ui/g", "g2d", "Ljava/awt/Graphics2D;");
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // e() -> enableBicubic
            mv = cw.visitMethod(ACC_PUBLIC, "e", "()V", null, null);
            mv.visitCode();
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // a(CAffine)
            mv = cw.visitMethod(ACC_PUBLIC, "a", "(Lcom/live2d/type/CAffine;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, "com/live2d/ui/g", "g2d", "Ljava/awt/Graphics2D;");
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(
                    INVOKEVIRTUAL, "java/awt/Graphics2D", "setTransform", "(Ljava/awt/geom/AffineTransform;)V", false);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // a(CImage, int, int)
            mv = cw.visitMethod(ACC_PUBLIC, "a", "(Lcom/live2d/graphics/CImage;II)Z", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, "com/live2d/ui/g", "g2d", "Ljava/awt/Graphics2D;");
            mv.visitVarInsn(ALOAD, 1);
            mv.visitTypeInsn(CHECKCAST, "com/live2d/graphics/CWritableImage");
            mv.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "com/live2d/graphics/CWritableImage",
                    "getJBufferedImage",
                    "()Ljava/awt/image/BufferedImage;",
                    false);
            mv.visitVarInsn(ILOAD, 2);
            mv.visitVarInsn(ILOAD, 3);
            mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "java/awt/Graphics2D",
                    "drawImage",
                    "(Ljava/awt/Image;IILjava/awt/image/ImageObserver;)Z",
                    false);
            mv.visitInsn(IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // d() -> dispose
            mv = cw.visitMethod(ACC_PUBLIC, "d", "()V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, "com/live2d/ui/g", "g2d", "Ljava/awt/Graphics2D;");
            mv.visitMethodInsn(INVOKEVIRTUAL, "java/awt/Graphics2D", "dispose", "()V", false);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genCImageResource() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/graphics/CImageResource", null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "img", "Lcom/live2d/graphics/CWritableImage;", null, null)
                    .visitEnd();
            MethodVisitor mv =
                    cw.visitMethod(ACC_PUBLIC, "<init>", "(Lcom/live2d/graphics/CWritableImage;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitFieldInsn(
                    PUTFIELD, "com/live2d/graphics/CImageResource", "img", "Lcom/live2d/graphics/CWritableImage;");
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            mv = cw.visitMethod(ACC_PUBLIC, "getImage", "()Lcom/live2d/graphics/CWritableImage;", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(
                    GETFIELD, "com/live2d/graphics/CImageResource", "img", "Lcom/live2d/graphics/CWritableImage;");
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genCModelImage() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    V17,
                    ACC_PUBLIC,
                    "com/live2d/cubism/doc/model/texture/modelImage/CModelImage",
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "name", "Ljava/lang/String;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "res", "Lcom/live2d/graphics/CImageResource;", null, null)
                    .visitEnd();
            MethodVisitor mv = cw.visitMethod(
                    ACC_PUBLIC, "<init>", "(Ljava/lang/String;Lcom/live2d/graphics/CImageResource;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/cubism/doc/model/texture/modelImage/CModelImage",
                    "name",
                    "Ljava/lang/String;");
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/cubism/doc/model/texture/modelImage/CModelImage",
                    "res",
                    "Lcom/live2d/graphics/CImageResource;");
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(ACC_PUBLIC, "getName", "()Ljava/lang/String;", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(
                    GETFIELD,
                    "com/live2d/cubism/doc/model/texture/modelImage/CModelImage",
                    "name",
                    "Ljava/lang/String;");
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(ACC_PUBLIC, "getFilteredImage", "()Lcom/live2d/graphics/CImageResource;", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(
                    GETFIELD,
                    "com/live2d/cubism/doc/model/texture/modelImage/CModelImage",
                    "res",
                    "Lcom/live2d/graphics/CImageResource;");
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genCTextureManager() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    V17,
                    ACC_PUBLIC,
                    "com/live2d/cubism/doc/model/texture/CTextureManager",
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "map", "Ljava/util/Map;", null, null)
                    .visitEnd();
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitTypeInsn(NEW, "java/util/HashMap");
            mv.visitInsn(DUP);
            mv.visitMethodInsn(INVOKESPECIAL, "java/util/HashMap", "<init>", "()V", false);
            mv.visitFieldInsn(
                    PUTFIELD, "com/live2d/cubism/doc/model/texture/CTextureManager", "map", "Ljava/util/Map;");
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(
                    ACC_PUBLIC,
                    "put",
                    "(Lcom/live2d/type/CModelImageGuid;Lcom/live2d/cubism/doc/model/texture/modelImage/CModelImage;)V",
                    null,
                    null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(
                    GETFIELD, "com/live2d/cubism/doc/model/texture/CTextureManager", "map", "Ljava/util/Map;");
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(
                    INVOKEINTERFACE,
                    "java/util/Map",
                    "put",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                    true);
            mv.visitInsn(POP);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(
                    ACC_PUBLIC,
                    "getModelImage",
                    "(Lcom/live2d/type/CModelImageGuid;)Lcom/live2d/cubism/doc/model/texture/modelImage/CModelImage;",
                    null,
                    null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(
                    GETFIELD, "com/live2d/cubism/doc/model/texture/CTextureManager", "map", "Ljava/util/Map;");
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKEINTERFACE, "java/util/Map", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
            mv.visitTypeInsn(CHECKCAST, "com/live2d/cubism/doc/model/texture/modelImage/CModelImage");
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genCModelSource() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/cubism/doc/model/CModelSource", null, "java/lang/Object", null);
            cw.visitField(
                            ACC_PUBLIC | ACC_FINAL,
                            "mgr",
                            "Lcom/live2d/cubism/doc/model/texture/CTextureManager;",
                            null,
                            null)
                    .visitEnd();
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitTypeInsn(NEW, "com/live2d/cubism/doc/model/texture/CTextureManager");
            mv.visitInsn(DUP);
            mv.visitMethodInsn(
                    INVOKESPECIAL, "com/live2d/cubism/doc/model/texture/CTextureManager", "<init>", "()V", false);
            mv.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/cubism/doc/model/CModelSource",
                    "mgr",
                    "Lcom/live2d/cubism/doc/model/texture/CTextureManager;");
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(
                    ACC_PUBLIC,
                    "getTextureManager",
                    "()Lcom/live2d/cubism/doc/model/texture/CTextureManager;",
                    null,
                    null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(
                    GETFIELD,
                    "com/live2d/cubism/doc/model/CModelSource",
                    "mgr",
                    "Lcom/live2d/cubism/doc/model/texture/CTextureManager;");
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genEntry() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    V17,
                    ACC_PUBLIC,
                    "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas$ModelImageEntry",
                    null,
                    "java/lang/Object",
                    null);
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "guid", "Lcom/live2d/type/CModelImageGuid;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "tr", "Lcom/live2d/type/CAffine;", null, null)
                    .visitEnd();
            MethodVisitor mv = cw.visitMethod(
                    ACC_PUBLIC, "<init>", "(Lcom/live2d/type/CModelImageGuid;Lcom/live2d/type/CAffine;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas$ModelImageEntry",
                    "guid",
                    "Lcom/live2d/type/CModelImageGuid;");
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitFieldInsn(
                    PUTFIELD,
                    "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas$ModelImageEntry",
                    "tr",
                    "Lcom/live2d/type/CAffine;");
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(ACC_PUBLIC, "getModelImageGuid", "()Lcom/live2d/type/CModelImageGuid;", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(
                    GETFIELD,
                    "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas$ModelImageEntry",
                    "guid",
                    "Lcom/live2d/type/CModelImageGuid;");
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(
                    ACC_PUBLIC, "calcModelImageLocalToAtlasTransform", "()Lcom/live2d/type/CAffine;", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(
                    GETFIELD,
                    "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas$ModelImageEntry",
                    "tr",
                    "Lcom/live2d/type/CAffine;");
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genAtlas() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            final String owner = "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas";
            cw.visit(V17, ACC_PUBLIC, owner, null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "name", "Ljava/lang/String;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "w", "I", null, null).visitEnd();
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "h", "I", null, null).visitEnd();
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "src", "Lcom/live2d/cubism/doc/model/CModelSource;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "entries", "Lcom/live2d/type/CArrayList;", null, null)
                    .visitEnd();

            MethodVisitor mv = cw.visitMethod(
                    ACC_PUBLIC,
                    "<init>",
                    "(Ljava/lang/String;IILcom/live2d/cubism/doc/model/CModelSource;Lcom/live2d/type/CArrayList;)V",
                    null,
                    null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitFieldInsn(PUTFIELD, owner, "name", "Ljava/lang/String;");
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ILOAD, 2);
            mv.visitFieldInsn(PUTFIELD, owner, "w", "I");
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ILOAD, 3);
            mv.visitFieldInsn(PUTFIELD, owner, "h", "I");
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 4);
            mv.visitFieldInsn(PUTFIELD, owner, "src", "Lcom/live2d/cubism/doc/model/CModelSource;");
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 5);
            mv.visitFieldInsn(PUTFIELD, owner, "entries", "Lcom/live2d/type/CArrayList;");
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            for (final String[] m : new String[][] {
                {"getName", "()Ljava/lang/String;", "name", "Ljava/lang/String;"},
                {
                    "getModelSource",
                    "()Lcom/live2d/cubism/doc/model/CModelSource;",
                    "src",
                    "Lcom/live2d/cubism/doc/model/CModelSource;"
                },
                {"getModelImages", "()Lcom/live2d/type/CArrayList;", "entries", "Lcom/live2d/type/CArrayList;"}
            }) {
                mv = cw.visitMethod(ACC_PUBLIC, m[0], m[1], null, null);
                mv.visitCode();
                mv.visitVarInsn(ALOAD, 0);
                mv.visitFieldInsn(GETFIELD, owner, m[2], m[3]);
                mv.visitInsn(ARETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            }
            for (final String[] m : new String[][] {{"getWidth", "w"}, {"getHeight", "h"}}) {
                mv = cw.visitMethod(ACC_PUBLIC, m[0], "()I", null, null);
                mv.visitCode();
                mv.visitVarInsn(ALOAD, 0);
                mv.visitFieldInsn(GETFIELD, owner, m[1], "I");
                mv.visitInsn(IRETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            }
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genProgress() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/util/a/a", null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "a", "Lcom/live2d/util/a/a$a;", null, null)
                    .visitEnd();
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
            mv.visitCode();
            mv.visitTypeInsn(NEW, "com/live2d/util/a/a$a");
            mv.visitInsn(DUP);
            mv.visitMethodInsn(INVOKESPECIAL, "com/live2d/util/a/a$a", "<init>", "()V", false);
            mv.visitFieldInsn(PUTSTATIC, "com/live2d/util/a/a", "a", "Lcom/live2d/util/a/a$a;");
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(ACC_PUBLIC, "a", "(ILjava/lang/String;Z)V", null, null);
            mv.visitCode();
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(ACC_PUBLIC, "a", "(Ljava/lang/String;)V", null, null);
            mv.visitCode();
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(ACC_PUBLIC, "b", "(I)V", null, null);
            mv.visitCode();
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] genProgressCompanion() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/util/a/a$a", null, "java/lang/Object", null);
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(ACC_PUBLIC, "a", "(Lcom/live2d/util/a/a;)Lcom/live2d/util/a/a;", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 1);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        /** Generates com.live2d.util.D delegating tile draw to com.live2d.util.f.g.a.a(...). */
        private static byte[] genEdgeHelper() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/util/D", null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "a", "Lcom/live2d/util/D;", null, null)
                    .visitEnd();
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            mv = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
            mv.visitCode();
            mv.visitTypeInsn(NEW, "com/live2d/util/D");
            mv.visitInsn(DUP);
            mv.visitMethodInsn(INVOKESPECIAL, "com/live2d/util/D", "<init>", "()V", false);
            mv.visitFieldInsn(PUTSTATIC, "com/live2d/util/D", "a", "Lcom/live2d/util/D;");
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // a(CWritableImage dst, com.live2d.ui.g uiG, CWritableImage src, int x, int y, boolean edgeFill)
            mv = cw.visitMethod(
                    ACC_PUBLIC,
                    "a",
                    "(Lcom/live2d/graphics/CWritableImage;Lcom/live2d/ui/g;Lcom/live2d/graphics/CWritableImage;IIZ)V",
                    null,
                    null);
            mv.visitCode();
            mv.visitFieldInsn(GETSTATIC, "com/live2d/util/f/g", "a", "Lcom/live2d/util/f/g;");
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "com/live2d/graphics/CWritableImage",
                    "getJBufferedImage",
                    "()Ljava/awt/image/BufferedImage;",
                    false);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(INVOKEVIRTUAL, "com/live2d/ui/g", "a", "()Ljava/awt/Graphics2D;", false);
            mv.visitVarInsn(ALOAD, 3);
            mv.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "com/live2d/graphics/CWritableImage",
                    "getJBufferedImage",
                    "()Ljava/awt/image/BufferedImage;",
                    false);
            mv.visitVarInsn(ILOAD, 4);
            mv.visitVarInsn(ILOAD, 5);
            mv.visitLdcInsn(0.45D);
            mv.visitVarInsn(ILOAD, 6);
            mv.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "com/live2d/util/f/g",
                    "a",
                    "(Ljava/awt/image/BufferedImage;Ljava/awt/Graphics;Ljava/awt/image/BufferedImage;IIDZ)V",
                    false);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            // a(BufferedImage, int) -> jp.noids.graphics.h.a(img, dist)
            mv = cw.visitMethod(ACC_PUBLIC, "a", "(Ljava/awt/image/BufferedImage;I)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ILOAD, 2);
            mv.visitMethodInsn(INVOKESTATIC, "jp/noids/graphics/h", "a", "(Ljava/awt/image/BufferedImage;I)V", false);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }
    }
}
