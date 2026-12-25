package dev.turboism.adapter.cubism.optimization.atlas;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.ACC_FINAL;
import static org.objectweb.asm.Opcodes.ACC_PRIVATE;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_STATIC;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.CHECKCAST;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.GETSTATIC;
import static org.objectweb.asm.Opcodes.ICONST_2;
import static org.objectweb.asm.Opcodes.ILOAD;
import static org.objectweb.asm.Opcodes.INVOKEINTERFACE;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.IRETURN;
import static org.objectweb.asm.Opcodes.NEW;
import static org.objectweb.asm.Opcodes.PUTFIELD;
import static org.objectweb.asm.Opcodes.PUTSTATIC;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.V17;

import dev.turboism.adapter.cubism.optimization.atlas.image.AtlasTileBboxDelegate;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.WritableRaster;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies parallel unique-source prefill, prefilled-source edgeFill skip contract in
 * {@link AtlasTileBboxDelegate}, shared read-only source wave parallelization, and exact-invoked
 * erased {@link MethodHandle}s in {@link AtlasTilePageCompositor}.
 */
final class AtlasTilePageCompositorParallelPrefillTest {

    private static final int SEED = 0x1357_2468;
    private static final int EDGE_FILL_DIST = 3;

    @Test
    void directEdgeFillOpAllowParallelFalseMatchesParallelAndIsIdempotent() {
        final Random rng = new Random(SEED);
        for (final int size : new int[] {64, 320}) {
            final BufferedImage imgParallel = randomArgbImage(rng, size, size);
            final BufferedImage imgSerial = copyArgbImage(imgParallel);

            assertTrue(DirectEdgeFillOp.tryEdgeFill(imgParallel, EDGE_FILL_DIST, true));
            assertTrue(DirectEdgeFillOp.tryEdgeFill(imgSerial, EDGE_FILL_DIST, false));
            assertArrayEquals(
                    pixelsOf(imgParallel),
                    pixelsOf(imgSerial),
                    "Serial and parallel DirectEdgeFillOp must be bit-identical for " + size + "x" + size);

            final int[] afterFirst = pixelsOf(imgSerial).clone();
            assertTrue(DirectEdgeFillOp.tryEdgeFill(imgSerial, EDGE_FILL_DIST, false));
            assertArrayEquals(afterFirst, pixelsOf(imgSerial), "DirectEdgeFillOp must be strictly idempotent");
        }
    }

    @Test
    void shouldParallelizeWaveAllowsSharedPrefilledReadOnlySourcesAndRejectsMutableSharedSources() {
        final BufferedImage srcA = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage srcB = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        final DisjointTileWavePlanner.TileBounds bigBox0 = new DisjointTileWavePlanner.TileBounds(0, 0, 512, 512);
        final DisjointTileWavePlanner.TileBounds bigBox1 = new DisjointTileWavePlanner.TileBounds(512, 0, 1024, 512);
        final DisjointTileWavePlanner.TileBounds bigBox2 = new DisjointTileWavePlanner.TileBounds(1024, 0, 1536, 512);

        final AtlasTilePageCompositor.TileWork prefilledA0 = new AtlasTilePageCompositor.TileWork(
                "a0", null, srcA, null, new AffineTransform(), bigBox0, false, false);
        final AtlasTilePageCompositor.TileWork prefilledA1 = new AtlasTilePageCompositor.TileWork(
                "a1", null, srcA, null, new AffineTransform(), bigBox1, false, false);
        final AtlasTilePageCompositor.TileWork downscaleA = new AtlasTilePageCompositor.TileWork(
                "ad", null, srcA, null, new AffineTransform(), bigBox2, false, true);
        final AtlasTilePageCompositor.TileWork downscaleB = new AtlasTilePageCompositor.TileWork(
                "bd", null, srcB, null, new AffineTransform(), bigBox2, false, true);

        final IdentityHashMap<BufferedImage, Boolean> prefilledMap = new IdentityHashMap<>();
        prefilledMap.put(srcA, Boolean.TRUE);

        // Shared prefilled read-only srcA -> parallel allowed.
        assertTrue(AtlasTilePageCompositor.shouldParallelizeWave(
                true, List.of(prefilledA0, prefilledA1), new int[] {0, 1}, true, prefilledMap));

        // Shared prefilled srcA + unshared downscaling srcB -> parallel still allowed.
        assertTrue(AtlasTilePageCompositor.shouldParallelizeWave(
                true, List.of(prefilledA0, prefilledA1, downscaleB), new int[] {0, 1, 2}, true, prefilledMap));

        // Shared srcA where second tile downscales -> rejected.
        assertFalse(AtlasTilePageCompositor.shouldParallelizeWave(
                true, List.of(prefilledA0, downscaleA), new int[] {0, 1}, true, prefilledMap));

        // Shared srcA where first tile downscales -> rejected.
        assertFalse(AtlasTilePageCompositor.shouldParallelizeWave(
                true, List.of(downscaleA, prefilledA0), new int[] {0, 1}, true, prefilledMap));

        // Shared srcA when edgeFill=true but srcA was NOT prefilled -> rejected.
        assertFalse(AtlasTilePageCompositor.shouldParallelizeWave(
                true, List.of(prefilledA0, prefilledA1), new int[] {0, 1}, true, new IdentityHashMap<>()));

        // Multi-page worker disables inner wave parallelism.
        AtlasTilePageCompositor.enterMultiPageWorker();
        try {
            assertFalse(AtlasTilePageCompositor.shouldParallelizeWave(
                    true, List.of(prefilledA0, prefilledA1), new int[] {0, 1}, true, prefilledMap));
        } finally {
            AtlasTilePageCompositor.exitMultiPageWorker();
        }
    }

    @Test
    void bboxDelegateSkipsHostEdgeFillOnlyForMatchingPrefilledSourceAndCleansUpScope() throws Exception {
        final AtomicInteger edgeFillCalls = new AtomicInteger();
        final BboxCountingEnv env = BboxCountingEnv.create(edgeFillCalls);

        final Random rng = new Random(SEED + 1);
        final BufferedImage rawSrc = randomArgbImage(rng, 96, 96);
        final BufferedImage prefilledSrc = copyArgbImage(rawSrc);
        assertTrue(DirectEdgeFillOp.tryEdgeFill(prefilledSrc, EDGE_FILL_DIST, false));
        final BufferedImage unrelatedSrc = randomArgbImage(rng, 96, 96);

        final BufferedImage expectedDst = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage actualDst = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        final AffineTransform rotatedScaled = new AffineTransform();
        rotatedScaled.translate(128.0, 128.0);
        rotatedScaled.rotate(0.35);
        rotatedScaled.scale(1.25, 1.15);
        rotatedScaled.translate(-48.0, -48.0);

        // 1. Direct external call -> must execute host.edgeFill once.
        edgeFillCalls.set(0);
        final Graphics2D gExpected = expectedDst.createGraphics();
        try {
            gExpected.setTransform(rotatedScaled);
            AtlasTileBboxDelegate.draw(env.hostClass, expectedDst, gExpected, rawSrc, 0, 0);
        } finally {
            gExpected.dispose();
        }
        assertEquals(1, edgeFillCalls.get(), "External direct call must run host.edgeFill");

        // 2. Scoped prefilled call with matching src -> must skip host.edgeFill and be pixel-identical.
        edgeFillCalls.set(0);
        final Graphics2D gActual = actualDst.createGraphics();
        try {
            gActual.setTransform(rotatedScaled);
            final BufferedImage previous = AtlasTilePageCompositor.enterPrefilledSource(prefilledSrc);
            try {
                AtlasTileBboxDelegate.draw(env.hostClass, actualDst, gActual, prefilledSrc, 0, 0);
            } finally {
                AtlasTilePageCompositor.exitPrefilledSource(previous);
            }
        } finally {
            gActual.dispose();
        }
        assertEquals(0, edgeFillCalls.get(), "Prefilled non-downscaling source must skip host.edgeFill");
        assertArrayEquals(
                pixelsOf(expectedDst),
                pixelsOf(actualDst),
                "Prefilled-skip bbox draw must be bit-identical to full host.edgeFill draw");
        assertFalse(AtlasTilePageCompositor.isSourcePrefilled(prefilledSrc), "Prefilled scope must clear in finally");

        // 3. Scoped prefilled call for a DIFFERENT BufferedImage -> must still run host.edgeFill.
        edgeFillCalls.set(0);
        final Graphics2D gMismatch = actualDst.createGraphics();
        try {
            gMismatch.setTransform(rotatedScaled);
            final BufferedImage previous = AtlasTilePageCompositor.enterPrefilledSource(unrelatedSrc);
            try {
                AtlasTileBboxDelegate.draw(env.hostClass, actualDst, gMismatch, rawSrc, 0, 0);
            } finally {
                AtlasTilePageCompositor.exitPrefilledSource(previous);
            }
        } finally {
            gMismatch.dispose();
        }
        assertEquals(1, edgeFillCalls.get(), "Mismatched src identity must still run host.edgeFill");

        // 4. Exception inside scoped block still cleans up ThreadLocal.
        assertThrows(IllegalStateException.class, () -> {
            final BufferedImage previous = AtlasTilePageCompositor.enterPrefilledSource(prefilledSrc);
            try {
                assertTrue(AtlasTilePageCompositor.isSourcePrefilled(prefilledSrc));
                throw new IllegalStateException("boom");
            } finally {
                AtlasTilePageCompositor.exitPrefilledSource(previous);
            }
        });
        assertFalse(AtlasTilePageCompositor.isSourcePrefilled(prefilledSrc));
    }

    @Test
    void bake4kPageWith220SmallMediumSourcesAndSharedTilesRunsParallelPrefillAndMatchesSerialSha256() throws Exception {
        final AtomicInteger hostEdgeFillCalls = new AtomicInteger();
        final Set<Thread> drawWorkerThreads = ConcurrentHashMap.newKeySet();
        final Set<Thread> prefillThreads = ConcurrentHashMap.newKeySet();
        final CompositorHostEnv env = CompositorHostEnv.create(hostEdgeFillCalls, drawWorkerThreads);

        final Random rng = new Random(SEED + 2);
        final int uniqueSourceCount = 220;
        final List<BufferedImage> parallelSources = new ArrayList<>(uniqueSourceCount);
        final List<BufferedImage> serialSources = new ArrayList<>(uniqueSourceCount);
        for (int i = 0; i < uniqueSourceCount; i++) {
            final int side = (i % 2 == 0) ? 64 : 96;
            final BufferedImage base = randomArgbImage(rng, side, side);
            final BufferedImage tracked = new TrackingRasterBufferedImage(base, prefillThreads);
            parallelSources.add(tracked);
            serialSources.add(copyArgbImage(base));
        }

        // Build 240 disjoint tiles on a 4096x4096 page (16x15 grid of 256px cells):
        // - 220 unique sources + 20 extra tiles sharing sources 0..19 (all disjoint in page space)
        // - Mix of exact-grid aligned tiles, scaled tiles (1.25x), and rotated tiles (0.28 rad).
        final int pageW = 4096;
        final int pageH = 4096;
        final int totalTiles = 240;
        final Object parallelAtlas = env.newAtlas("atlas-4k-par", pageW, pageH);
        final Object serialAtlas = env.newAtlas("atlas-4k-ser", pageW, pageH);

        for (int idx = 0; idx < totalTiles; idx++) {
            final int srcIndex = idx < uniqueSourceCount ? idx : (idx - uniqueSourceCount);
            final int cellX = (idx % 16) * 256;
            final int cellY = (idx / 16) * 256;
            final AffineTransform tx = new AffineTransform();
            if (idx % 3 == 0 && idx < uniqueSourceCount) {
                // Exact-grid aligned tile
                tx.translate(cellX + 16, cellY + 16);
            } else if (idx % 3 == 1) {
                // Scaled tile (hits AtlasTileBboxDelegate)
                tx.translate(cellX + 20, cellY + 20);
                tx.scale(1.25, 1.25);
            } else {
                // Rotated + scaled tile (hits AtlasTileBboxDelegate, including shared-source tiles)
                tx.translate(cellX + 128, cellY + 128);
                tx.rotate(0.28);
                tx.scale(1.15, 1.15);
                tx.translate(-32, -32);
            }
            env.addTile(parallelAtlas, "tile-" + idx, "guid-" + srcIndex, parallelSources.get(srcIndex), tx);
            env.addTile(serialAtlas, "tile-" + idx, "guid-" + srcIndex, serialSources.get(srcIndex), tx);
        }

        // 1. Parallel bake (allowParallelTiles = true)
        hostEdgeFillCalls.set(0);
        drawWorkerThreads.clear();
        prefillThreads.clear();
        final Object parWritable =
                AtlasTilePageCompositor.bakeAtlasWritableImage(env.atlasClass, parallelAtlas, true, null, true);
        assertNotNull(parWritable, "Parallel 4K bake must succeed");
        final BufferedImage parPage = env.getBufferedImage(parWritable);
        assertEquals(
                0,
                hostEdgeFillCalls.get(),
                "AtlasTileBboxDelegate must NOT invoke host.edgeFill for any prefilled non-downscaling tile");
        assertTrue(prefillThreads.size() >= 1, "Unique-source prefill must execute across source images");
        assertFalse(
                drawWorkerThreads.isEmpty(),
                "Disjoint wave with shared prefilled sources must execute via executeWaveParallel");

        // 2. Serial reference bake (allowParallelTiles = false inside multi-page worker)
        hostEdgeFillCalls.set(0);
        final Object serWritable;
        AtlasTilePageCompositor.enterMultiPageWorker();
        try {
            serWritable =
                    AtlasTilePageCompositor.bakeAtlasWritableImage(env.atlasClass, serialAtlas, true, null, false);
        } finally {
            AtlasTilePageCompositor.exitMultiPageWorker();
        }
        assertNotNull(serWritable, "Serial reference 4K bake must succeed");
        final BufferedImage serPage = env.getBufferedImage(serWritable);

        assertEquals(
                sha256Hex(parPage),
                sha256Hex(serPage),
                "Parallel prefill + shared-source wave bake must match serial reference SHA-256 bit-for-bit");
    }

    @Test
    void all29AtlasHostHandlesUseErasedTypesAndInvokeExactWithZeroPolymorphicInvokes() throws Exception {
        // 1. Bytecode audit of AtlasTilePageCompositor$AtlasHostHandles: zero .invoke, 29 .invokeExact.
        final String resource = AtlasTilePageCompositor.class.getName().replace('.', '/') + "$AtlasHostHandles.class";
        final AtomicInteger polymorphicInvokeCount = new AtomicInteger();
        final AtomicInteger invokeExactCount = new AtomicInteger();
        try (InputStream in = AtlasTilePageCompositor.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, "Missing class resource " + resource);
            new ClassReader(in.readAllBytes())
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
                                                final String mName,
                                                final String mDesc,
                                                final boolean isInterface) {
                                            if ("java/lang/invoke/MethodHandle".equals(owner)) {
                                                if ("invoke".equals(mName)) {
                                                    polymorphicInvokeCount.incrementAndGet();
                                                } else if ("invokeExact".equals(mName)) {
                                                    invokeExactCount.incrementAndGet();
                                                }
                                            }
                                        }
                                    };
                                }
                            },
                            ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        assertEquals(0, polymorphicInvokeCount.get(), "AtlasHostHandles must have zero polymorphic .invoke calls");
        assertEquals(29, invokeExactCount.get(), "AtlasHostHandles must have all 29 call sites using .invokeExact");

        // 2. Runtime resolution audit: all 29 MethodHandle fields must be bound with erased types (no com.live2d.*).
        final CompositorHostEnv env = CompositorHostEnv.create(new AtomicInteger(), ConcurrentHashMap.newKeySet());
        final Class<?> handlesClass = Class.forName(
                AtlasTilePageCompositor.class.getName() + "$AtlasHostHandles",
                true,
                AtlasTilePageCompositor.class.getClassLoader());
        final Method resolve = handlesClass.getDeclaredMethod("resolve", Class.class);
        resolve.setAccessible(true);
        final Object resolved = resolve.invoke(null, env.atlasClass);
        assertNotNull(resolved, "AtlasHostHandles.resolve must succeed on synthetic host");

        int handleFieldCount = 0;
        for (final Field field : handlesClass.getDeclaredFields()) {
            if (MethodHandle.class.equals(field.getType())) {
                field.setAccessible(true);
                final MethodHandle mh = (MethodHandle) field.get(resolved);
                assertNotNull(mh, "MethodHandle field must be resolved: " + field.getName());
                final MethodType type = mh.type();
                assertFalse(
                        type.returnType().getName().startsWith("com.live2d."),
                        "Un-erased return type on " + field.getName() + ": " + type);
                for (final Class<?> param : type.parameterArray()) {
                    assertFalse(
                            param.getName().startsWith("com.live2d."),
                            "Un-erased parameter type on " + field.getName() + ": " + type);
                }
                handleFieldCount++;
            }
        }
        assertEquals(29, handleFieldCount, "Expected exactly 29 MethodHandle fields in AtlasHostHandles");
    }

    private static BufferedImage randomArgbImage(final Random rng, final int w, final int h) {
        final BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        final int[] data = pixelsOf(img);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                final boolean inside = x >= 6 && x < w - 6 && y >= 6 && y < h - 6;
                if (inside) {
                    final int a = (rng.nextInt(5) == 0) ? rng.nextInt(4) : (4 + rng.nextInt(252));
                    final int rgb = rng.nextInt(0x0100_0000);
                    data[y * w + x] = (a << 24) | rgb;
                } else {
                    data[y * w + x] = 0;
                }
            }
        }
        return img;
    }

    private static BufferedImage copyArgbImage(final BufferedImage src) {
        final BufferedImage copy = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        System.arraycopy(pixelsOf(src), 0, pixelsOf(copy), 0, pixelsOf(src).length);
        return copy;
    }

    private static int[] pixelsOf(final BufferedImage img) {
        return ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
    }

    private static String sha256Hex(final BufferedImage img) throws Exception {
        final int[] pixels = pixelsOf(img);
        final MessageDigest md = MessageDigest.getInstance("SHA-256");
        final byte[] buf = new byte[pixels.length * 4];
        for (int i = 0; i < pixels.length; i++) {
            final int p = pixels[i];
            final int o = i * 4;
            buf[o] = (byte) (p >>> 24);
            buf[o + 1] = (byte) (p >>> 16);
            buf[o + 2] = (byte) (p >>> 8);
            buf[o + 3] = (byte) p;
        }
        final byte[] digest = md.digest(buf);
        final StringBuilder sb = new StringBuilder(digest.length * 2);
        for (final byte b : digest) {
            sb.append(String.format("%02x", b & 0xFF));
        }
        return sb.toString();
    }

    /** Tracks threads that read the raster (e.g. during DirectEdgeFillOp prefill). */
    private static final class TrackingRasterBufferedImage extends BufferedImage {
        private final Set<Thread> threads;

        private TrackingRasterBufferedImage(final BufferedImage source, final Set<Thread> threads) {
            super(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
            System.arraycopy(pixelsOf(source), 0, pixelsOf(this), 0, pixelsOf(source).length);
            this.threads = threads;
        }

        @Override
        public WritableRaster getRaster() {
            if (threads != null) {
                threads.add(Thread.currentThread());
            }
            return super.getRaster();
        }
    }

    /** Isolated loader with a counting {@code jp.noids.graphics.h} for testing {@link AtlasTileBboxDelegate}. */
    private static final class BboxCountingEnv {
        final Class<?> hostClass;

        private BboxCountingEnv(final Class<?> hostClass) {
            this.hostClass = hostClass;
        }

        static BboxCountingEnv create(final AtomicInteger edgeFillCalls) throws Exception {
            final byte[] hBytes = emitCountingEdgeFillClass();
            final byte[] hostMarker = emitEmptyClass("dev/turboism/test/PrefillBboxHost");
            final ClassLoader parent = AtlasTilePageCompositorParallelPrefillTest.class.getClassLoader();
            final ClassLoader loader = new ClassLoader(parent) {
                @Override
                protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                    synchronized (getClassLoadingLock(name)) {
                        if ("jp.noids.graphics.h".equals(name)) {
                            Class<?> c = findLoadedClass(name);
                            if (c == null) {
                                c = defineClass(name, hBytes, 0, hBytes.length);
                            }
                            if (resolve) resolveClass(c);
                            return c;
                        }
                        if ("dev.turboism.test.PrefillBboxHost".equals(name)) {
                            Class<?> c = findLoadedClass(name);
                            if (c == null) {
                                c = defineClass(name, hostMarker, 0, hostMarker.length);
                            }
                            if (resolve) resolveClass(c);
                            return c;
                        }
                        return super.loadClass(name, resolve);
                    }
                }
            };
            final Class<?> hClass = Class.forName("jp.noids.graphics.h", true, loader);
            final BiConsumer<BufferedImage, Integer> hook = (img, dist) -> {
                edgeFillCalls.incrementAndGet();
                DirectEdgeFillOp.tryEdgeFill(img, dist, false);
            };
            hClass.getField("hook").set(null, hook);
            return new BboxCountingEnv(Class.forName("dev.turboism.test.PrefillBboxHost", true, loader));
        }
    }

    private static byte[] emitEmptyClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] emitCountingEdgeFillClass() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC, "jp/noids/graphics/h", null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "hook", "Ljava/util/function/BiConsumer;", null, null)
                .visitEnd();
        final MethodVisitor mv =
                cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "a", "(Ljava/awt/image/BufferedImage;I)V", null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, "jp/noids/graphics/h", "hook", "Ljava/util/function/BiConsumer;");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ILOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;", false);
        mv.visitMethodInsn(
                INVOKEINTERFACE,
                "java/util/function/BiConsumer",
                "accept",
                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                true);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /**
     * Minimal synthetic Cubism host environment exposing all 29 {@code AtlasHostHandles} members and
     * wiring {@code com.live2d.util.f.g} + {@code com.live2d.util.D} through {@link AtlasTileBboxDelegate}.
     */
    private static final class CompositorHostEnv {
        final Class<?> atlasClass;
        final Class<?> entryClass;
        final Class<?> modelImageClass;
        final Class<?> writableClass;
        final Class<?> texMgrClass;
        final Class<?> modelSourceClass;
        final Class<?> affineClass;

        private CompositorHostEnv(final ClassLoader loader) throws Exception {
            this.atlasClass = loader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas");
            this.entryClass =
                    loader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas$ModelImageEntry");
            this.modelImageClass = loader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImage");
            this.writableClass = loader.loadClass("com.live2d.graphics.CWritableImage");
            this.texMgrClass = loader.loadClass("com.live2d.cubism.doc.model.texture.CTextureManager");
            this.modelSourceClass = loader.loadClass("com.live2d.cubism.doc.model.CModelSource");
            this.affineClass = loader.loadClass("com.live2d.type.CAffine");
        }

        static CompositorHostEnv create(final AtomicInteger hostEdgeFillCalls, final Set<Thread> drawWorkerThreads)
                throws Exception {
            final Map<String, byte[]> classes = new HashMap<>();
            classes.put("jp/noids/graphics/h", emitCountingEdgeFillClass());
            classes.put("com/live2d/type/CAffine", emitCAffine());
            classes.put("com/live2d/graphics/n", emitColorType());
            classes.put("com/live2d/graphics/CImage", emitCImage());
            classes.put("com/live2d/graphics/UiG", emitUiG());
            classes.put("com/live2d/graphics/CWritableImage", emitWritableImage());
            classes.put("com/live2d/graphics/CImageResource", emitImageResource());
            classes.put("com/live2d/util/a/a$Companion", emitProgressCompanion());
            classes.put("com/live2d/util/a/a", emitProgress());
            classes.put("com/live2d/util/f/g", emitHostG());
            classes.put("com/live2d/util/D", emitEdgeHelper());
            classes.put("com/live2d/cubism/doc/model/texture/modelImage/CModelImage", emitModelImage());
            classes.put("com/live2d/cubism/doc/model/texture/CTextureManager", emitTextureManager());
            classes.put("com/live2d/cubism/doc/model/CModelSource", emitModelSource());
            classes.put("com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas$ModelImageEntry", emitEntry());
            classes.put("com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas", emitAtlas());

            final ClassLoader parent = AtlasTilePageCompositorParallelPrefillTest.class.getClassLoader();
            final ClassLoader loader = new ClassLoader(parent) {
                @Override
                protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                    synchronized (getClassLoadingLock(name)) {
                        final String internal = name.replace('.', '/');
                        final byte[] bytes = classes.get(internal);
                        if (bytes != null) {
                            Class<?> c = findLoadedClass(name);
                            if (c == null) {
                                c = defineClass(name, bytes, 0, bytes.length);
                            }
                            if (resolve) resolveClass(c);
                            return c;
                        }
                        return super.loadClass(name, resolve);
                    }
                }
            };

            final Class<?> hClass = Class.forName("jp.noids.graphics.h", true, loader);
            final BiConsumer<BufferedImage, Integer> edgeHook = (img, dist) -> {
                hostEdgeFillCalls.incrementAndGet();
                DirectEdgeFillOp.tryEdgeFill(img, dist, false);
            };
            hClass.getField("hook").set(null, edgeHook);

            final Class<?> gClass = Class.forName("com.live2d.util.f.g", true, loader);
            gClass.getField("workerThreads").set(null, drawWorkerThreads);

            return new CompositorHostEnv(loader);
        }

        Object newAtlas(final String name, final int w, final int h) throws Exception {
            final Object source = modelSourceClass.getConstructor().newInstance();
            final Object mgr = texMgrClass.getConstructor().newInstance();
            modelSourceClass.getField("textureManager").set(source, mgr);
            return atlasClass
                    .getConstructor(String.class, int.class, int.class, modelSourceClass)
                    .newInstance(name, w, h, source);
        }

        void addTile(
                final Object atlas,
                final String tileName,
                final String guid,
                final BufferedImage srcBi,
                final AffineTransform tx)
                throws Exception {
            final Object source = atlasClass.getMethod("getModelSource").invoke(atlas);
            final Object mgr = modelSourceClass.getMethod("getTextureManager").invoke(source);
            if (texMgrClass.getMethod("getModelImage", String.class).invoke(mgr, guid) == null) {
                final Object srcWi =
                        writableClass.getConstructor(BufferedImage.class).newInstance(srcBi);
                final Object mi = modelImageClass
                        .getConstructor(String.class, writableClass)
                        .newInstance(tileName, srcWi);
                texMgrClass.getMethod("put", String.class, modelImageClass).invoke(mgr, guid, mi);
            }
            final Object cAffine =
                    affineClass.getConstructor(AffineTransform.class).newInstance(tx);
            final Object entry =
                    entryClass.getConstructor(String.class, affineClass).newInstance(guid, cAffine);
            atlasClass.getMethod("addEntry", entryClass).invoke(atlas, entry);
        }

        BufferedImage getBufferedImage(final Object writable) throws Exception {
            return (BufferedImage) writableClass.getMethod("getJBufferedImage").invoke(writable);
        }

        private static void emitDefaultCtor(final ClassWriter cw, final String superName) {
            final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, superName, "<init>", "()V", false);
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
        }

        private static byte[] emitCAffine() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/type/CAffine", null, "java/awt/geom/AffineTransform", null);
            emitDefaultCtor(cw, "java/awt/geom/AffineTransform");
            final MethodVisitor ctor =
                    cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/awt/geom/AffineTransform;)V", null, null);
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

        private static byte[] emitColorType() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC | ACC_FINAL, "com/live2d/graphics/n", null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "c", "Lcom/live2d/graphics/n;", null, null)
                    .visitEnd();
            final MethodVisitor cl = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
            cl.visitTypeInsn(NEW, "com/live2d/graphics/n");
            cl.visitInsn(DUP);
            cl.visitMethodInsn(INVOKESPECIAL, "com/live2d/graphics/n", "<init>", "()V", false);
            cl.visitFieldInsn(PUTSTATIC, "com/live2d/graphics/n", "c", "Lcom/live2d/graphics/n;");
            cl.visitInsn(RETURN);
            cl.visitMaxs(0, 0);
            cl.visitEnd();
            emitDefaultCtor(cw, "java/lang/Object");
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitCImage() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/graphics/CImage", null, "java/lang/Object", null);
            emitDefaultCtor(cw, "java/lang/Object");
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitUiG() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/graphics/UiG", null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "g", "Ljava/awt/Graphics2D;", null, null)
                    .visitEnd();
            final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/awt/Graphics2D;)V", null, null);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 1);
            ctor.visitFieldInsn(PUTFIELD, "com/live2d/graphics/UiG", "g", "Ljava/awt/Graphics2D;");
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor aM = cw.visitMethod(ACC_PUBLIC, "a", "()Ljava/awt/Graphics2D;", null, null);
            aM.visitVarInsn(ALOAD, 0);
            aM.visitFieldInsn(GETFIELD, "com/live2d/graphics/UiG", "g", "Ljava/awt/Graphics2D;");
            aM.visitInsn(ARETURN);
            aM.visitMaxs(0, 0);
            aM.visitEnd();

            final MethodVisitor eM = cw.visitMethod(ACC_PUBLIC, "e", "()V", null, null);
            eM.visitVarInsn(ALOAD, 0);
            eM.visitFieldInsn(GETFIELD, "com/live2d/graphics/UiG", "g", "Ljava/awt/Graphics2D;");
            eM.visitMethodInsn(INVOKESTATIC, "jp/noids/graphics/i", "a", "(Ljava/awt/Graphics;)V", false);
            eM.visitInsn(RETURN);
            eM.visitMaxs(0, 0);
            eM.visitEnd();

            final MethodVisitor tM = cw.visitMethod(ACC_PUBLIC, "a", "(Lcom/live2d/type/CAffine;)V", null, null);
            tM.visitVarInsn(ALOAD, 0);
            tM.visitFieldInsn(GETFIELD, "com/live2d/graphics/UiG", "g", "Ljava/awt/Graphics2D;");
            tM.visitVarInsn(ALOAD, 1);
            tM.visitMethodInsn(
                    INVOKEVIRTUAL, "java/awt/Graphics2D", "setTransform", "(Ljava/awt/geom/AffineTransform;)V", false);
            tM.visitInsn(RETURN);
            tM.visitMaxs(0, 0);
            tM.visitEnd();

            final MethodVisitor drawM =
                    cw.visitMethod(ACC_PUBLIC, "a", "(Lcom/live2d/graphics/CImage;II)V", null, null);
            drawM.visitInsn(RETURN);
            drawM.visitMaxs(0, 0);
            drawM.visitEnd();

            final MethodVisitor dM = cw.visitMethod(ACC_PUBLIC, "d", "()V", null, null);
            dM.visitVarInsn(ALOAD, 0);
            dM.visitFieldInsn(GETFIELD, "com/live2d/graphics/UiG", "g", "Ljava/awt/Graphics2D;");
            dM.visitMethodInsn(INVOKEVIRTUAL, "java/awt/Graphics2D", "dispose", "()V", false);
            dM.visitInsn(RETURN);
            dM.visitMaxs(0, 0);
            dM.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitWritableImage() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/graphics/CWritableImage", null, "com/live2d/graphics/CImage", null);
            cw.visitField(ACC_PUBLIC | ACC_FINAL, "bi", "Ljava/awt/image/BufferedImage;", null, null)
                    .visitEnd();

            final MethodVisitor ctor1 =
                    cw.visitMethod(ACC_PUBLIC, "<init>", "(IILcom/live2d/graphics/n;)V", null, null);
            ctor1.visitVarInsn(ALOAD, 0);
            ctor1.visitMethodInsn(INVOKESPECIAL, "com/live2d/graphics/CImage", "<init>", "()V", false);
            ctor1.visitVarInsn(ALOAD, 0);
            ctor1.visitTypeInsn(NEW, "java/awt/image/BufferedImage");
            ctor1.visitInsn(DUP);
            ctor1.visitVarInsn(ILOAD, 1);
            ctor1.visitVarInsn(ILOAD, 2);
            ctor1.visitInsn(ICONST_2);
            ctor1.visitMethodInsn(INVOKESPECIAL, "java/awt/image/BufferedImage", "<init>", "(III)V", false);
            ctor1.visitFieldInsn(
                    PUTFIELD, "com/live2d/graphics/CWritableImage", "bi", "Ljava/awt/image/BufferedImage;");
            ctor1.visitInsn(RETURN);
            ctor1.visitMaxs(0, 0);
            ctor1.visitEnd();

            final MethodVisitor ctor2 =
                    cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/awt/image/BufferedImage;)V", null, null);
            ctor2.visitVarInsn(ALOAD, 0);
            ctor2.visitMethodInsn(INVOKESPECIAL, "com/live2d/graphics/CImage", "<init>", "()V", false);
            ctor2.visitVarInsn(ALOAD, 0);
            ctor2.visitVarInsn(ALOAD, 1);
            ctor2.visitFieldInsn(
                    PUTFIELD, "com/live2d/graphics/CWritableImage", "bi", "Ljava/awt/image/BufferedImage;");
            ctor2.visitInsn(RETURN);
            ctor2.visitMaxs(0, 0);
            ctor2.visitEnd();

            final MethodVisitor getBi =
                    cw.visitMethod(ACC_PUBLIC, "getJBufferedImage", "()Ljava/awt/image/BufferedImage;", null, null);
            getBi.visitVarInsn(ALOAD, 0);
            getBi.visitFieldInsn(
                    GETFIELD, "com/live2d/graphics/CWritableImage", "bi", "Ljava/awt/image/BufferedImage;");
            getBi.visitInsn(ARETURN);
            getBi.visitMaxs(0, 0);
            getBi.visitEnd();

            final MethodVisitor fill = cw.visitMethod(ACC_PUBLIC, "fill", "(I)V", null, null);
            fill.visitInsn(RETURN);
            fill.visitMaxs(0, 0);
            fill.visitEnd();

            final MethodVisitor getG =
                    cw.visitMethod(ACC_PUBLIC, "getGraphics", "()Lcom/live2d/graphics/UiG;", null, null);
            getG.visitTypeInsn(NEW, "com/live2d/graphics/UiG");
            getG.visitInsn(DUP);
            getG.visitVarInsn(ALOAD, 0);
            getG.visitFieldInsn(GETFIELD, "com/live2d/graphics/CWritableImage", "bi", "Ljava/awt/image/BufferedImage;");
            getG.visitMethodInsn(
                    INVOKEVIRTUAL, "java/awt/image/BufferedImage", "createGraphics", "()Ljava/awt/Graphics2D;", false);
            getG.visitMethodInsn(INVOKESPECIAL, "com/live2d/graphics/UiG", "<init>", "(Ljava/awt/Graphics2D;)V", false);
            getG.visitInsn(ARETURN);
            getG.visitMaxs(0, 0);
            getG.visitEnd();

            final MethodVisitor flush = cw.visitMethod(ACC_PUBLIC, "flush", "()V", null, null);
            flush.visitInsn(RETURN);
            flush.visitMaxs(0, 0);
            flush.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitImageResource() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/graphics/CImageResource", null, "java/lang/Object", null);
            cw.visitField(ACC_PRIVATE | ACC_FINAL, "img", "Lcom/live2d/graphics/CWritableImage;", null, null)
                    .visitEnd();
            final MethodVisitor ctor =
                    cw.visitMethod(ACC_PUBLIC, "<init>", "(Lcom/live2d/graphics/CWritableImage;)V", null, null);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 1);
            ctor.visitFieldInsn(
                    PUTFIELD, "com/live2d/graphics/CImageResource", "img", "Lcom/live2d/graphics/CWritableImage;");
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor get =
                    cw.visitMethod(ACC_PUBLIC, "getImage", "()Lcom/live2d/graphics/CWritableImage;", null, null);
            get.visitVarInsn(ALOAD, 0);
            get.visitFieldInsn(
                    GETFIELD, "com/live2d/graphics/CImageResource", "img", "Lcom/live2d/graphics/CWritableImage;");
            get.visitInsn(ARETURN);
            get.visitMaxs(0, 0);
            get.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitProgressCompanion() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC | ACC_FINAL, "com/live2d/util/a/a$Companion", null, "java/lang/Object", null);
            emitDefaultCtor(cw, "java/lang/Object");
            final MethodVisitor unwrap =
                    cw.visitMethod(ACC_PUBLIC, "a", "(Lcom/live2d/util/a/a;)Lcom/live2d/util/a/a;", null, null);
            unwrap.visitVarInsn(ALOAD, 1);
            unwrap.visitInsn(ARETURN);
            unwrap.visitMaxs(0, 0);
            unwrap.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitProgress() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, "com/live2d/util/a/a", null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "a", "Lcom/live2d/util/a/a$Companion;", null, null)
                    .visitEnd();
            final MethodVisitor cl = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
            cl.visitTypeInsn(NEW, "com/live2d/util/a/a$Companion");
            cl.visitInsn(DUP);
            cl.visitMethodInsn(INVOKESPECIAL, "com/live2d/util/a/a$Companion", "<init>", "()V", false);
            cl.visitFieldInsn(PUTSTATIC, "com/live2d/util/a/a", "a", "Lcom/live2d/util/a/a$Companion;");
            cl.visitInsn(RETURN);
            cl.visitMaxs(0, 0);
            cl.visitEnd();
            emitDefaultCtor(cw, "java/lang/Object");
            for (final String[] sig :
                    new String[][] {{"a", "(ILjava/lang/String;Z)V"}, {"a", "(Ljava/lang/String;)V"}, {"b", "(I)V"}}) {
                final MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, sig[0], sig[1], null, null);
                mv.visitInsn(RETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
            }
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitHostG() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC | ACC_FINAL, "com/live2d/util/f/g", null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "a", "Lcom/live2d/util/f/g;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PUBLIC | ACC_STATIC, "workerThreads", "Ljava/util/Set;", null, null)
                    .visitEnd();

            final MethodVisitor cl = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
            cl.visitTypeInsn(NEW, "com/live2d/util/f/g");
            cl.visitInsn(DUP);
            cl.visitMethodInsn(INVOKESPECIAL, "com/live2d/util/f/g", "<init>", "()V", false);
            cl.visitFieldInsn(PUTSTATIC, "com/live2d/util/f/g", "a", "Lcom/live2d/util/f/g;");
            cl.visitInsn(RETURN);
            cl.visitMaxs(0, 0);
            cl.visitEnd();
            emitDefaultCtor(cw, "java/lang/Object");

            // a(dst, pageG, src, x, y, threshold, edgeFill) -> record worker thread + AtlasTileBboxDelegate.draw
            final MethodVisitor draw = cw.visitMethod(
                    ACC_PUBLIC,
                    "a",
                    "(Ljava/awt/image/BufferedImage;Ljava/awt/Graphics;Ljava/awt/image/BufferedImage;IIDZ)V",
                    null,
                    null);
            draw.visitCode();
            draw.visitFieldInsn(GETSTATIC, "com/live2d/util/f/g", "workerThreads", "Ljava/util/Set;");
            draw.visitMethodInsn(INVOKESTATIC, "java/lang/Thread", "currentThread", "()Ljava/lang/Thread;", false);
            draw.visitMethodInsn(INVOKEINTERFACE, "java/util/Set", "add", "(Ljava/lang/Object;)Z", true);
            draw.visitInsn(Opcodes.POP);
            draw.visitLdcInsn(org.objectweb.asm.Type.getObjectType("com/live2d/util/f/g"));
            draw.visitVarInsn(ALOAD, 1);
            draw.visitVarInsn(ALOAD, 2);
            draw.visitTypeInsn(CHECKCAST, "java/awt/Graphics2D");
            draw.visitVarInsn(ALOAD, 3);
            draw.visitVarInsn(ILOAD, 4);
            draw.visitVarInsn(ILOAD, 5);
            draw.visitMethodInsn(
                    INVOKESTATIC,
                    "dev/turboism/adapter/cubism/optimization/atlas/image/AtlasTileBboxDelegate",
                    "draw",
                    "(Ljava/lang/Class;Ljava/awt/image/BufferedImage;Ljava/awt/Graphics2D;"
                            + "Ljava/awt/image/BufferedImage;II)V",
                    false);
            draw.visitInsn(RETURN);
            draw.visitMaxs(0, 0);
            draw.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitEdgeHelper() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
            cw.visit(V17, ACC_PUBLIC | ACC_FINAL, "com/live2d/util/D", null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "a", "Lcom/live2d/util/D;", null, null)
                    .visitEnd();
            final MethodVisitor cl = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
            cl.visitTypeInsn(NEW, "com/live2d/util/D");
            cl.visitInsn(DUP);
            cl.visitMethodInsn(INVOKESPECIAL, "com/live2d/util/D", "<init>", "()V", false);
            cl.visitFieldInsn(PUTSTATIC, "com/live2d/util/D", "a", "Lcom/live2d/util/D;");
            cl.visitInsn(RETURN);
            cl.visitMaxs(0, 0);
            cl.visitEnd();
            emitDefaultCtor(cw, "java/lang/Object");

            // a(dstWi, uiG, srcWi, x, y, edgeFill) -> delegates to AtlasTileBboxDelegate.draw
            final MethodVisitor draw = cw.visitMethod(
                    ACC_PUBLIC,
                    "a",
                    "(Lcom/live2d/graphics/CWritableImage;Lcom/live2d/graphics/UiG;"
                            + "Lcom/live2d/graphics/CWritableImage;IIZ)V",
                    null,
                    null);
            draw.visitCode();
            draw.visitLdcInsn(org.objectweb.asm.Type.getObjectType("com/live2d/util/f/g"));
            draw.visitVarInsn(ALOAD, 1);
            draw.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "com/live2d/graphics/CWritableImage",
                    "getJBufferedImage",
                    "()Ljava/awt/image/BufferedImage;",
                    false);
            draw.visitVarInsn(ALOAD, 2);
            draw.visitMethodInsn(INVOKEVIRTUAL, "com/live2d/graphics/UiG", "a", "()Ljava/awt/Graphics2D;", false);
            draw.visitVarInsn(ALOAD, 3);
            draw.visitMethodInsn(
                    INVOKEVIRTUAL,
                    "com/live2d/graphics/CWritableImage",
                    "getJBufferedImage",
                    "()Ljava/awt/image/BufferedImage;",
                    false);
            draw.visitVarInsn(ILOAD, 4);
            draw.visitVarInsn(ILOAD, 5);
            draw.visitMethodInsn(
                    INVOKESTATIC,
                    "dev/turboism/adapter/cubism/optimization/atlas/image/AtlasTileBboxDelegate",
                    "draw",
                    "(Ljava/lang/Class;Ljava/awt/image/BufferedImage;Ljava/awt/Graphics2D;"
                            + "Ljava/awt/image/BufferedImage;II)V",
                    false);
            draw.visitInsn(RETURN);
            draw.visitMaxs(0, 0);
            draw.visitEnd();

            final MethodVisitor ef = cw.visitMethod(ACC_PUBLIC, "a", "(Ljava/awt/image/BufferedImage;I)V", null, null);
            ef.visitVarInsn(ALOAD, 1);
            ef.visitVarInsn(ILOAD, 2);
            ef.visitMethodInsn(INVOKESTATIC, "jp/noids/graphics/h", "a", "(Ljava/awt/image/BufferedImage;I)V", false);
            ef.visitInsn(RETURN);
            ef.visitMaxs(0, 0);
            ef.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitModelImage() {
            final String internal = "com/live2d/cubism/doc/model/texture/modelImage/CModelImage";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, internal, null, "java/lang/Object", null);
            cw.visitField(ACC_PRIVATE | ACC_FINAL, "name", "Ljava/lang/String;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PRIVATE | ACC_FINAL, "res", "Lcom/live2d/graphics/CImageResource;", null, null)
                    .visitEnd();
            final MethodVisitor ctor = cw.visitMethod(
                    ACC_PUBLIC, "<init>", "(Ljava/lang/String;Lcom/live2d/graphics/CWritableImage;)V", null, null);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 1);
            ctor.visitFieldInsn(PUTFIELD, internal, "name", "Ljava/lang/String;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitTypeInsn(NEW, "com/live2d/graphics/CImageResource");
            ctor.visitInsn(DUP);
            ctor.visitVarInsn(ALOAD, 2);
            ctor.visitMethodInsn(
                    INVOKESPECIAL,
                    "com/live2d/graphics/CImageResource",
                    "<init>",
                    "(Lcom/live2d/graphics/CWritableImage;)V",
                    false);
            ctor.visitFieldInsn(PUTFIELD, internal, "res", "Lcom/live2d/graphics/CImageResource;");
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getName = cw.visitMethod(ACC_PUBLIC, "getName", "()Ljava/lang/String;", null, null);
            getName.visitVarInsn(ALOAD, 0);
            getName.visitFieldInsn(GETFIELD, internal, "name", "Ljava/lang/String;");
            getName.visitInsn(ARETURN);
            getName.visitMaxs(0, 0);
            getName.visitEnd();

            final MethodVisitor getRes = cw.visitMethod(
                    ACC_PUBLIC, "getFilteredImage", "()Lcom/live2d/graphics/CImageResource;", null, null);
            getRes.visitVarInsn(ALOAD, 0);
            getRes.visitFieldInsn(GETFIELD, internal, "res", "Lcom/live2d/graphics/CImageResource;");
            getRes.visitInsn(ARETURN);
            getRes.visitMaxs(0, 0);
            getRes.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitTextureManager() {
            final String internal = "com/live2d/cubism/doc/model/texture/CTextureManager";
            final String miDesc = "Lcom/live2d/cubism/doc/model/texture/modelImage/CModelImage;";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, internal, null, "java/lang/Object", null);
            cw.visitField(ACC_PRIVATE | ACC_FINAL, "map", "Ljava/util/Map;", null, null)
                    .visitEnd();
            final MethodVisitor ctor = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitTypeInsn(NEW, "java/util/HashMap");
            ctor.visitInsn(DUP);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/util/HashMap", "<init>", "()V", false);
            ctor.visitFieldInsn(PUTFIELD, internal, "map", "Ljava/util/Map;");
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor put =
                    cw.visitMethod(ACC_PUBLIC, "put", "(Ljava/lang/String;" + miDesc + ")V", null, null);
            put.visitVarInsn(ALOAD, 0);
            put.visitFieldInsn(GETFIELD, internal, "map", "Ljava/util/Map;");
            put.visitVarInsn(ALOAD, 1);
            put.visitVarInsn(ALOAD, 2);
            put.visitMethodInsn(
                    INVOKEINTERFACE,
                    "java/util/Map",
                    "put",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                    true);
            put.visitInsn(Opcodes.POP);
            put.visitInsn(RETURN);
            put.visitMaxs(0, 0);
            put.visitEnd();

            final MethodVisitor get =
                    cw.visitMethod(ACC_PUBLIC, "getModelImage", "(Ljava/lang/String;)" + miDesc, null, null);
            get.visitVarInsn(ALOAD, 0);
            get.visitFieldInsn(GETFIELD, internal, "map", "Ljava/util/Map;");
            get.visitVarInsn(ALOAD, 1);
            get.visitMethodInsn(
                    INVOKEINTERFACE, "java/util/Map", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
            get.visitTypeInsn(CHECKCAST, "com/live2d/cubism/doc/model/texture/modelImage/CModelImage");
            get.visitInsn(ARETURN);
            get.visitMaxs(0, 0);
            get.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitModelSource() {
            final String internal = "com/live2d/cubism/doc/model/CModelSource";
            final String tmDesc = "Lcom/live2d/cubism/doc/model/texture/CTextureManager;";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, internal, null, "java/lang/Object", null);
            cw.visitField(ACC_PUBLIC, "textureManager", tmDesc, null, null).visitEnd();
            emitDefaultCtor(cw, "java/lang/Object");
            final MethodVisitor get = cw.visitMethod(ACC_PUBLIC, "getTextureManager", "()" + tmDesc, null, null);
            get.visitVarInsn(ALOAD, 0);
            get.visitFieldInsn(GETFIELD, internal, "textureManager", tmDesc);
            get.visitInsn(ARETURN);
            get.visitMaxs(0, 0);
            get.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitEntry() {
            final String internal = "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas$ModelImageEntry";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, internal, null, "java/lang/Object", null);
            cw.visitField(ACC_PRIVATE | ACC_FINAL, "guid", "Ljava/lang/String;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PRIVATE | ACC_FINAL, "tx", "Lcom/live2d/type/CAffine;", null, null)
                    .visitEnd();
            final MethodVisitor ctor =
                    cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/lang/String;Lcom/live2d/type/CAffine;)V", null, null);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 1);
            ctor.visitFieldInsn(PUTFIELD, internal, "guid", "Ljava/lang/String;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 2);
            ctor.visitFieldInsn(PUTFIELD, internal, "tx", "Lcom/live2d/type/CAffine;");
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor getGuid =
                    cw.visitMethod(ACC_PUBLIC, "getModelImageGuid", "()Ljava/lang/String;", null, null);
            getGuid.visitVarInsn(ALOAD, 0);
            getGuid.visitFieldInsn(GETFIELD, internal, "guid", "Ljava/lang/String;");
            getGuid.visitInsn(ARETURN);
            getGuid.visitMaxs(0, 0);
            getGuid.visitEnd();

            final MethodVisitor calc = cw.visitMethod(
                    ACC_PUBLIC, "calcModelImageLocalToAtlasTransform", "()Lcom/live2d/type/CAffine;", null, null);
            calc.visitVarInsn(ALOAD, 0);
            calc.visitFieldInsn(GETFIELD, internal, "tx", "Lcom/live2d/type/CAffine;");
            calc.visitInsn(ARETURN);
            calc.visitMaxs(0, 0);
            calc.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] emitAtlas() {
            final String internal = "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas";
            final String msDesc = "Lcom/live2d/cubism/doc/model/CModelSource;";
            final String entryDesc = "Lcom/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas$ModelImageEntry;";
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, internal, null, "java/lang/Object", null);
            cw.visitField(ACC_PRIVATE | ACC_FINAL, "name", "Ljava/lang/String;", null, null)
                    .visitEnd();
            cw.visitField(ACC_PRIVATE | ACC_FINAL, "width", "I", null, null).visitEnd();
            cw.visitField(ACC_PRIVATE | ACC_FINAL, "height", "I", null, null).visitEnd();
            cw.visitField(ACC_PRIVATE | ACC_FINAL, "modelSource", msDesc, null, null)
                    .visitEnd();
            cw.visitField(ACC_PRIVATE | ACC_FINAL, "entries", "Ljava/util/List;", null, null)
                    .visitEnd();

            final MethodVisitor ctor =
                    cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/lang/String;II" + msDesc + ")V", null, null);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 1);
            ctor.visitFieldInsn(PUTFIELD, internal, "name", "Ljava/lang/String;");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ILOAD, 2);
            ctor.visitFieldInsn(PUTFIELD, internal, "width", "I");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ILOAD, 3);
            ctor.visitFieldInsn(PUTFIELD, internal, "height", "I");
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitVarInsn(ALOAD, 4);
            ctor.visitFieldInsn(PUTFIELD, internal, "modelSource", msDesc);
            ctor.visitVarInsn(ALOAD, 0);
            ctor.visitTypeInsn(NEW, "java/util/ArrayList");
            ctor.visitInsn(DUP);
            ctor.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            ctor.visitFieldInsn(PUTFIELD, internal, "entries", "Ljava/util/List;");
            ctor.visitInsn(RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();

            final MethodVisitor addEntry = cw.visitMethod(ACC_PUBLIC, "addEntry", "(" + entryDesc + ")V", null, null);
            addEntry.visitVarInsn(ALOAD, 0);
            addEntry.visitFieldInsn(GETFIELD, internal, "entries", "Ljava/util/List;");
            addEntry.visitVarInsn(ALOAD, 1);
            addEntry.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
            addEntry.visitInsn(Opcodes.POP);
            addEntry.visitInsn(RETURN);
            addEntry.visitMaxs(0, 0);
            addEntry.visitEnd();

            final MethodVisitor getW = cw.visitMethod(ACC_PUBLIC, "getWidth", "()I", null, null);
            getW.visitVarInsn(ALOAD, 0);
            getW.visitFieldInsn(GETFIELD, internal, "width", "I");
            getW.visitInsn(IRETURN);
            getW.visitMaxs(0, 0);
            getW.visitEnd();

            final MethodVisitor getH = cw.visitMethod(ACC_PUBLIC, "getHeight", "()I", null, null);
            getH.visitVarInsn(ALOAD, 0);
            getH.visitFieldInsn(GETFIELD, internal, "height", "I");
            getH.visitInsn(IRETURN);
            getH.visitMaxs(0, 0);
            getH.visitEnd();

            final MethodVisitor getN = cw.visitMethod(ACC_PUBLIC, "getName", "()Ljava/lang/String;", null, null);
            getN.visitVarInsn(ALOAD, 0);
            getN.visitFieldInsn(GETFIELD, internal, "name", "Ljava/lang/String;");
            getN.visitInsn(ARETURN);
            getN.visitMaxs(0, 0);
            getN.visitEnd();

            final MethodVisitor getMs = cw.visitMethod(ACC_PUBLIC, "getModelSource", "()" + msDesc, null, null);
            getMs.visitVarInsn(ALOAD, 0);
            getMs.visitFieldInsn(GETFIELD, internal, "modelSource", msDesc);
            getMs.visitInsn(ARETURN);
            getMs.visitMaxs(0, 0);
            getMs.visitEnd();

            final MethodVisitor getImgs =
                    cw.visitMethod(ACC_PUBLIC, "getModelImages", "()Ljava/util/List;", null, null);
            getImgs.visitVarInsn(ALOAD, 0);
            getImgs.visitFieldInsn(GETFIELD, internal, "entries", "Ljava/util/List;");
            getImgs.visitInsn(ARETURN);
            getImgs.visitMaxs(0, 0);
            getImgs.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }
    }
}
