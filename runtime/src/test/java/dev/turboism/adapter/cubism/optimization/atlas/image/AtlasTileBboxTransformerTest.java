package dev.turboism.adapter.cubism.optimization.atlas.image;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.Image;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.awt.image.BufferedImageOp;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.ImageObserver;
import java.awt.image.RenderedImage;
import java.awt.image.renderable.RenderableImage;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.AttributedCharacterIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Behaviour tests for the tile-bbox transformer.
 *
 * <p>The fixtures are compiled into the test source set under the reviewed class names with
 * the reviewed method shape — {@code com/live2d/util/f/g} (5.3.x) and {@code
 * com/live2d/util/e/g} (5.2.03) — so the test exercises the real selector and the real rewrite
 * without touching any official artifact. Patched classes are defined in child-first loaders
 * so the unpatched classpath copies cannot silently stand in for the candidates.</p>
 */
final class AtlasTileBboxTransformerTest {

    private static final AtlasTileBboxTarget F_G = AtlasTileBboxTarget.reviewed("com/live2d/util/f/g");
    private static final AtlasTileBboxTarget E_G = AtlasTileBboxTarget.reviewed("com/live2d/util/e/g");

    @AfterEach
    void clearDiagnostics() {
        RuntimeDiagnostics.clear();
    }

    @Test
    void patchesTheReviewedShape() throws Exception {
        assertPatchesReviewedShape(F_G);
        assertPatchesReviewedShape(E_G);
    }

    @Test
    void reviewedTableNamesTheReviewedClassOfEveryRelease() {
        final java.util.Map<String, String> reviewed = new java.util.LinkedHashMap<>();
        for (final var artifact : dev.turboism.mapping.verification.ReviewedHostArtifacts.all()) {
            final String version = dev.turboism.mapping.verification.ReviewedHostArtifacts.cubismVersionOf(artifact)
                    .orElseThrow();
            reviewed.put(
                    version,
                    version.compareTo("5.3.00") >= 0
                            ? "com/live2d/util/f/g"
                            : version.compareTo("5.0.03") < 0 ? "com/live2d/util/d/g" : "com/live2d/util/e/g");
        }
        assertEquals(21, reviewed.size());
        assertEquals(
                new java.util.LinkedHashSet<>(reviewed.values()),
                java.util.Arrays.stream(AtlasTileBboxTarget.REVIEWED)
                        .map(AtlasTileBboxTarget::internalName)
                        .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new)),
                "every reviewed class family must stay a candidate");
        for (final String internalName : reviewed.values()) {
            assertNotNull(AtlasTileBboxTarget.reviewed(internalName), internalName);
        }
        assertEquals("5.3.00-5.3.05", F_G.hostLabel());
        assertEquals("5.0.03-5.2.03", E_G.hostLabel());
        assertEquals(
                "5.0.00-5.0.02",
                AtlasTileBboxTarget.reviewed("com/live2d/util/d/g").hostLabel());
        assertNull(AtlasTileBboxTarget.reviewed("com/live2d/util/c/g"));
    }

    @Test
    void keepsTransformDiagnosticsOffHostConsoleAndReplaysPremainRecords() throws Exception {
        final PrintStream originalErr = System.err;
        final PrintStream originalOut = System.out;
        final ByteArrayOutputStream console = new ByteArrayOutputStream();
        final List<String> diagnostics = new ArrayList<>();
        RuntimeDiagnostics.clear();
        try (PrintStream captured = new PrintStream(console, true, StandardCharsets.UTF_8)) {
            System.setErr(captured);
            System.setOut(captured);
            for (final AtlasTileBboxTarget target : new AtlasTileBboxTarget[] {F_G, E_G}) {
                assertPatchesReviewedShape(target);
            }
            RuntimeDiagnostics.install((level, component, message, failure) -> {
                assertEquals(RuntimeDiagnostics.Level.DEBUG, level);
                assertEquals("atlas-tile-bbox", component);
                diagnostics.add(message);
            });
            assertEquals(List.of("PATCHED " + F_G.internalName(), "PATCHED " + E_G.internalName()), diagnostics);
            assertEquals("", console.toString(StandardCharsets.UTF_8));
        } finally {
            System.setErr(originalErr);
            System.setOut(originalOut);
            RuntimeDiagnostics.clear();
        }
    }

    private static void assertPatchesReviewedShape(final AtlasTileBboxTarget target) throws Exception {
        final byte[] fixture = fixtureBytes(target.internalName() + ".class");
        final AtlasTileBboxTransformer transformer = new AtlasTileBboxTransformer(target);

        final byte[] patched = transformer.transform(
                null, AtlasTileBboxTransformerTest.class.getClassLoader(), target.internalName(), null, null, fixture);

        assertNotNull(patched, "the reviewed shape must be patched: " + target.internalName());
        assertEquals(AtlasTileBboxTransformer.Outcome.PATCHED, transformer.outcome());
    }

    @Test
    void refusesAClassWithoutTheReviewedShape() throws Exception {
        final byte[] alien = fixtureBytes("com/live2d/util/f/Alien.class");
        for (final AtlasTileBboxTarget target : new AtlasTileBboxTarget[] {F_G, E_G}) {
            final AtlasTileBboxTransformer transformer = new AtlasTileBboxTransformer(target);
            assertNull(transformer.transform(null, getLoader(), target.internalName(), null, null, alien));
            assertEquals(AtlasTileBboxTransformer.Outcome.SHAPE_REJECTED, transformer.outcome());
        }
    }

    @Test
    void declinesWhenTheLoaderCannotResolveTheHostHelpers() throws Exception {
        // A loader with no parent cannot see the jp.noids.* fixtures — the same failure the
        // transformer would face if the delegate's helpers were absent on a foreign host.
        for (final AtlasTileBboxTarget target : new AtlasTileBboxTarget[] {F_G, E_G}) {
            final byte[] fixture = fixtureBytes(target.internalName() + ".class");
            final AtlasTileBboxTransformer transformer = new AtlasTileBboxTransformer(target);
            final ClassLoader orphan = new ClassLoader(null) {};

            assertNull(transformer.transform(null, orphan, target.internalName(), null, null, fixture));
            assertEquals(AtlasTileBboxTransformer.Outcome.HELPERS_UNAVAILABLE, transformer.outcome());
        }
    }

    @Test
    void ignoresEveryOtherClassAndNullBytes() {
        final AtlasTileBboxTransformer transformer = new AtlasTileBboxTransformer();
        final ClassLoader loader = getLoader();
        assertNull(transformer.transform(null, loader, "com/live2d/util/f/other", null, null, new byte[8]));
        assertNull(transformer.transform(null, loader, F_G.internalName(), null, null, null));
        assertEquals(AtlasTileBboxTransformer.Outcome.NONE, transformer.outcome());
    }

    @Test
    void verifiesHostHelpersWithoutLoadingHelperClasses() throws Exception {
        final byte[] fixture = fixtureBytes(F_G.internalName() + ".class");
        final AtlasTileBboxTransformer transformer = new AtlasTileBboxTransformer(F_G);
        final ClassLoader noHostClassLoad = new ClassLoader(getLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("jp.noids.")) {
                    throw new AssertionError("Transform must not load host helper class reentrantly: " + name);
                }
                return super.loadClass(name, resolve);
            }
        };

        final byte[] patched = transformer.transform(null, noHostClassLoad, F_G.internalName(), null, null, fixture);

        assertNotNull(patched, "bytecode verification must succeed without defining jp.noids.* classes");
        assertEquals(AtlasTileBboxTransformer.Outcome.PATCHED, transformer.outcome());
    }

    @Test
    void patchedClassIsPixelIdenticalToTheOriginalPipeline() throws Exception {
        assertPixelIdentical(F_G, "com.live2d.util.f.gorig");
        assertPixelIdentical(E_G, "com.live2d.util.e.gorig");
    }

    @Test
    void parallelDrawFailureJoinsMaskTaskBeforeReleasingPoolBuffers() throws Exception {
        final RuntimeException drawFailure = new IllegalStateException("simulated color drawImage failure");
        final Throwable thrown = assertParallelDrawFailureUnwindsSafely(drawFailure, null);
        assertSame(drawFailure, thrown);
        assertEquals(0, thrown.getSuppressed().length);
    }

    @Test
    void parallelDrawFailureAttachesConcurrentMaskFailureAsSuppressed() throws Exception {
        final RuntimeException drawFailure = new IllegalStateException("simulated color drawImage failure");
        final RuntimeException maskFailure = new IllegalArgumentException("simulated maskTask failure");
        final Throwable thrown = assertParallelDrawFailureUnwindsSafely(drawFailure, maskFailure);
        assertSame(drawFailure, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        final Throwable suppressed = thrown.getSuppressed()[0];
        assertTrue(
                suppressed == maskFailure || suppressed.getCause() == maskFailure,
                "suppressed exception must be or wrap maskFailure: " + suppressed);
    }

    @Test
    void delegateUsesMethodHandlesWithoutReflectMethodFields() {
        for (final Field field : AtlasTileBboxDelegate.class.getDeclaredFields()) {
            assertFalse(Method.class.equals(field.getType()), "unexpected Method field: " + field);
        }
        for (final Class<?> nested : AtlasTileBboxDelegate.class.getDeclaredClasses()) {
            for (final Field field : nested.getDeclaredFields()) {
                assertFalse(Method.class.equals(field.getType()), "unexpected Method field: " + field);
            }
        }
    }

    @Test
    void oversizeDirtyPooledImagesArePixelIdenticalToOriginal() throws Exception {
        final byte[] utCacheBytes = hookedUtCacheBytes();
        final byte[] originalGBytes = fixtureBytes("com/live2d/util/f/gorig.class");
        final byte[] targetGBytes = fixtureBytes(F_G.internalName() + ".class");
        final AtlasTileBboxTransformer transformer = new AtlasTileBboxTransformer(F_G);

        final ClassLoader originalLoader = new ClassLoader(getLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    if ("jp.noids.util.UtCache".equals(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            loaded = defineClass(name, utCacheBytes, 0, utCacheBytes.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    if ("com.live2d.util.f.gorig".equals(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            loaded = defineClass(name, originalGBytes, 0, originalGBytes.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    return super.loadClass(name, resolve);
                }
            }
        };
        final ClassLoader patchedLoader = new ClassLoader(getLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    if ("jp.noids.util.UtCache".equals(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            loaded = defineClass(name, utCacheBytes, 0, utCacheBytes.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    if (F_G.className().equals(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            final byte[] patched =
                                    transformer.transform(null, this, F_G.internalName(), null, null, targetGBytes);
                            assertNotNull(patched);
                            loaded = defineClass(name, patched, 0, patched.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    return super.loadClass(name, resolve);
                }
            }
        };

        final Class<?> origUtCache = Class.forName("jp.noids.util.UtCache", true, originalLoader);
        final Class<?> patchedUtCache = Class.forName("jp.noids.util.UtCache", true, patchedLoader);
        final Class<?> origG = Class.forName("com.live2d.util.f.gorig", true, originalLoader);
        final Class<?> patchedG = Class.forName(F_G.className(), true, patchedLoader);
        final Object origInstance = origG.getDeclaredField("a").get(null);
        final Object patchedInstance = patchedG.getDeclaredField("a").get(null);
        final Method origDraw = origG.getMethod(
                "draw", BufferedImage.class, Graphics2D.class, BufferedImage.class, int.class, int.class);
        final Method patchedDraw = patchedG.getMethod(
                "draw", BufferedImage.class, Graphics2D.class, BufferedImage.class, int.class, int.class);

        final int[][] scaleFactors = {{2, 2}, {2, 3}, {3, 2}, {3, 3}};
        final Random rng = new Random(0xBEEF);

        // Cover: (0) fast path seq, (1) fast path parallel, (2) rotation fallback seq,
        // (3) rotation fallback parallel, (4) shear fallback seq, (5) shear fallback parallel,
        // (6) Java2D composite fallback via non-rectangular clip + fast mask,
        // (7) Java2D composite fallback via non-SrcOver composite + rotated mask.
        for (int scenario = 0; scenario < 8; scenario++) {
            final int[] factor = scaleFactors[scenario % scaleFactors.length];
            final int scaleX = factor[0];
            final int scaleY = factor[1];
            final Function<int[], BufferedImage> dirtyPool = dims -> {
                final int w = dims[0] * scaleX;
                final int h = dims[1] * scaleY;
                final BufferedImage img = new BufferedImage(w, h, dims[2]);
                if (img.getRaster().getDataBuffer() instanceof DataBufferInt intBuf) {
                    Arrays.fill(intBuf.getData(), 0xA55A3C96);
                } else if (img.getRaster().getDataBuffer() instanceof DataBufferByte byteBuf) {
                    Arrays.fill(byteBuf.getData(), (byte) 0xA7);
                }
                return img;
            };
            final Consumer<Object> noopRelease = img -> {};
            origUtCache.getField("getHook").set(null, dirtyPool);
            origUtCache.getField("releaseHook").set(null, noopRelease);
            patchedUtCache.getField("getHook").set(null, dirtyPool);
            patchedUtCache.getField("releaseHook").set(null, noopRelease);

            final boolean parallel = (scenario == 1 || scenario == 3 || scenario == 5);
            final int pw = parallel ? 420 : 180;
            final int ph = parallel ? 420 : 180;
            final int sw = parallel ? 280 : 48;
            final int sh = parallel ? 280 : 48;
            final int x = parallel ? 30 : 20;
            final int y = parallel ? 25 : 15;
            final AffineTransform transform = new AffineTransform();
            switch (scenario) {
                case 0, 6 -> {
                    transform.translate(12.5, 9.25);
                    transform.scale(1.37319, 1.23917);
                }
                case 1 -> {
                    transform.translate(8.0, 6.5);
                    transform.scale(1.17319, 1.11917);
                }
                case 2, 3, 7 -> {
                    transform.translate(pw * 0.5, ph * 0.5);
                    transform.rotate(0.37);
                    transform.translate(-sw * 0.5 - x, -sh * 0.5 - y);
                }
                default -> {
                    transform.translate(20, 20);
                    transform.shear(0.28, -0.19);
                }
            }

            final BufferedImage src = randomSrc(rng, sw, sh);
            final BufferedImage pageA = randomPage(rng, pw, ph);
            final BufferedImage pageB = copy(pageA);

            final Graphics2D gA = pageA.createGraphics();
            final Graphics2D gB = pageB.createGraphics();
            try {
                if (scenario == 6) {
                    final Shape clip = new Ellipse2D.Double(10, 10, pw - 20, ph - 20);
                    gA.setClip(clip);
                    gB.setClip(clip);
                } else if (scenario == 7) {
                    final Composite composite = AlphaComposite.getInstance(AlphaComposite.SRC_ATOP, 0.75f);
                    gA.setComposite(composite);
                    gB.setComposite(composite);
                }
                gA.setTransform(transform);
                gB.setTransform(transform);

                origDraw.invoke(origInstance, pageA, gA, src, x, y);
                patchedDraw.invoke(patchedInstance, pageB, gB, src, x, y);
            } finally {
                gA.dispose();
                gB.dispose();
            }

            assertEquals(
                    0,
                    diffCount(pageA, pageB),
                    "oversize dirty pool scenario=" + scenario + " scale=" + scaleX + "x" + scaleY + " firstDiff="
                            + firstDiffDetail(pageA, pageB));
        }
    }

    @Test
    void emptyClippedBboxReturnsEarlyBeforeRasterCopyEdgeFillAndAlphaSplit() throws Exception {
        final byte[] utCacheBytes = hookedUtCacheBytes();
        final byte[] rasterBytes = hookedRasterOpsBytes();
        final byte[] edgeBytes = hookedEdgeFillBytes();
        final byte[] hostMarkerBytes = emptyHostClassBytes("dev/turboism/test/ClippedEarlyReturnHost");

        final ClassLoader childLoader = new ClassLoader(getLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    final byte[] defined =
                            switch (name) {
                                case "jp.noids.util.UtCache" -> utCacheBytes;
                                case "jp.noids.graphics.f" -> rasterBytes;
                                case "jp.noids.graphics.h" -> edgeBytes;
                                case "dev.turboism.test.ClippedEarlyReturnHost" -> hostMarkerBytes;
                                default -> null;
                            };
                    if (defined != null) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            loaded = defineClass(name, defined, 0, defined.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    return super.loadClass(name, resolve);
                }
            }
        };

        final Class<?> utCacheClass = Class.forName("jp.noids.util.UtCache", true, childLoader);
        final Class<?> rasterClass = Class.forName("jp.noids.graphics.f", true, childLoader);
        final Class<?> edgeClass = Class.forName("jp.noids.graphics.h", true, childLoader);
        final Class<?> hostClass = Class.forName("dev.turboism.test.ClippedEarlyReturnHost", true, childLoader);

        final List<AffineTransform> clippedTransforms = List.of(
                AffineTransform.getTranslateInstance(500.0, 500.0),
                AffineTransform.getTranslateInstance(-500.0, -500.0),
                new AffineTransform(Double.NaN, 0.0, 0.0, 1.0, 0.0, 0.0));

        final Random rng = new Random(0xC119);
        final BufferedImage src = randomSrc(rng, 64, 64);

        for (final AffineTransform transform : clippedTransforms) {
            final List<Object> borrowed = new ArrayList<>();
            final List<Object> released = new ArrayList<>();
            final AtomicInteger rasterCopyCalls = new AtomicInteger();
            final AtomicInteger intRasterCalls = new AtomicInteger();
            final AtomicInteger byteRasterCalls = new AtomicInteger();
            final AtomicInteger edgeFillCalls = new AtomicInteger();

            final Function<int[], BufferedImage> getHook = dims -> {
                final BufferedImage img = new BufferedImage(dims[0], dims[1], dims[2]);
                borrowed.add(img);
                return img;
            };
            final Consumer<Object> releaseHook = released::add;
            utCacheClass.getField("getHook").set(null, getHook);
            utCacheClass.getField("releaseHook").set(null, releaseHook);
            rasterClass.getField("copyCounter").set(null, rasterCopyCalls);
            rasterClass.getField("intCounter").set(null, intRasterCalls);
            rasterClass.getField("byteCounter").set(null, byteRasterCalls);
            edgeClass.getField("edgeCounter").set(null, edgeFillCalls);

            final BufferedImage dst = randomPage(rng, 128, 128);
            final BufferedImage expectedDst = copy(dst);
            final Graphics2D pageG = dst.createGraphics();
            try {
                pageG.setTransform(transform);
                AtlasTileBboxDelegate.draw(hostClass, dst, pageG, src, 0, 0);
            } finally {
                pageG.dispose();
            }

            assertEquals(
                    0, rasterCopyCalls.get(), "rasterCopy must be skipped when clipped bbox is empty: " + transform);
            assertEquals(0, edgeFillCalls.get(), "edgeFill must be skipped when clipped bbox is empty: " + transform);
            assertEquals(0, intRasterCalls.get(), "intRaster must be skipped when clipped bbox is empty: " + transform);
            assertEquals(
                    0, byteRasterCalls.get(), "byteRaster must be skipped when clipped bbox is empty: " + transform);
            assertEquals(2, borrowed.size(), "Only s7 and s8 should be borrowed before early return: " + transform);
            assertEquals(borrowed, released, "s7 and s8 must be released in exact host order: " + transform);
            assertEquals(0, diffCount(expectedDst, dst), "dst must remain untouched on early return: " + transform);
        }
    }

    private static byte[] hookedRasterOpsBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "jp/noids/graphics/f", null, "java/lang/Object", null);
        cw.visitField(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "copyCounter",
                "Ljava/util/concurrent/atomic/AtomicInteger;",
                null,
                null);
        cw.visitField(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "intCounter",
                "Ljava/util/concurrent/atomic/AtomicInteger;",
                null,
                null);
        cw.visitField(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "byteCounter",
                "Ljava/util/concurrent/atomic/AtomicInteger;",
                null,
                null);

        final MethodVisitor copy = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                AtlasTileBboxPatcher.RASTER_COPY_MEMBER,
                AtlasTileBboxPatcher.RASTER_COPY_DESC,
                null,
                null);
        copy.visitCode();
        copy.visitFieldInsn(
                Opcodes.GETSTATIC, "jp/noids/graphics/f", "copyCounter", "Ljava/util/concurrent/atomic/AtomicInteger;");
        copy.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, "java/util/concurrent/atomic/AtomicInteger", "incrementAndGet", "()I", false);
        copy.visitInsn(Opcodes.POP);
        copy.visitInsn(Opcodes.RETURN);
        copy.visitMaxs(0, 0);
        copy.visitEnd();

        final MethodVisitor fill = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                AtlasTileBboxPatcher.RASTER_FILL_MEMBER,
                AtlasTileBboxPatcher.RASTER_FILL_DESC,
                null,
                null);
        fill.visitCode();
        fill.visitInsn(Opcodes.RETURN);
        fill.visitMaxs(0, 0);
        fill.visitEnd();

        final MethodVisitor intRaster = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                AtlasTileBboxPatcher.RASTER_INT_MEMBER,
                AtlasTileBboxPatcher.RASTER_INT_DESC,
                null,
                null);
        intRaster.visitCode();
        intRaster.visitFieldInsn(
                Opcodes.GETSTATIC, "jp/noids/graphics/f", "intCounter", "Ljava/util/concurrent/atomic/AtomicInteger;");
        intRaster.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, "java/util/concurrent/atomic/AtomicInteger", "incrementAndGet", "()I", false);
        intRaster.visitInsn(Opcodes.POP);
        intRaster.visitInsn(Opcodes.ACONST_NULL);
        intRaster.visitInsn(Opcodes.ARETURN);
        intRaster.visitMaxs(0, 0);
        intRaster.visitEnd();

        final MethodVisitor byteRaster = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                AtlasTileBboxPatcher.RASTER_BYTE_MEMBER,
                AtlasTileBboxPatcher.RASTER_BYTE_DESC,
                null,
                null);
        byteRaster.visitCode();
        byteRaster.visitFieldInsn(
                Opcodes.GETSTATIC, "jp/noids/graphics/f", "byteCounter", "Ljava/util/concurrent/atomic/AtomicInteger;");
        byteRaster.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, "java/util/concurrent/atomic/AtomicInteger", "incrementAndGet", "()I", false);
        byteRaster.visitInsn(Opcodes.POP);
        byteRaster.visitInsn(Opcodes.ACONST_NULL);
        byteRaster.visitInsn(Opcodes.ARETURN);
        byteRaster.visitMaxs(0, 0);
        byteRaster.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] hookedEdgeFillBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "jp/noids/graphics/h", null, "java/lang/Object", null);
        cw.visitField(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "edgeCounter",
                "Ljava/util/concurrent/atomic/AtomicInteger;",
                null,
                null);

        final MethodVisitor edge = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                AtlasTileBboxPatcher.EDGE_FILL_MEMBER,
                AtlasTileBboxPatcher.EDGE_FILL_DESC,
                null,
                null);
        edge.visitCode();
        edge.visitFieldInsn(
                Opcodes.GETSTATIC, "jp/noids/graphics/h", "edgeCounter", "Ljava/util/concurrent/atomic/AtomicInteger;");
        edge.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, "java/util/concurrent/atomic/AtomicInteger", "incrementAndGet", "()I", false);
        edge.visitInsn(Opcodes.POP);
        edge.visitInsn(Opcodes.RETURN);
        edge.visitMaxs(0, 0);
        edge.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void fastPathSkipsMaskGraphicsCreationAndDisposesColorGraphicsBeforeRelease() throws Exception {
        for (final boolean parallel : new boolean[] {false, true}) {
            final LifecycleResult result = runLifecycleScenario(parallel, false, null, null);
            assertEquals(1, result.g16Created, "g16 must be created once (parallel=" + parallel + ")");
            assertEquals(1, result.g16Disposed, "g16 must be disposed once (parallel=" + parallel + ")");
            assertEquals(0, result.g15Created, "g15 must not be created on fast path (parallel=" + parallel + ")");
            assertEquals(0, result.g15Disposed, "g15 dispose count must be 0 when never created");
            assertFalse(result.releasedBeforeG16Disposed, "g16 must be disposed before UtCache.release");
            assertEquals(result.borrowedOrder, result.releasedOrder, "UtCache.release must follow host order");
        }
    }

    @Test
    void fallbackPathDisposesBothGraphicsBeforeReleaseOnSuccessAndFailure() throws Exception {
        for (final boolean parallel : new boolean[] {false, true}) {
            final LifecycleResult success = runLifecycleScenario(parallel, true, null, null);
            assertEquals(1, success.g16Created, "g16 created (parallel=" + parallel + ")");
            assertEquals(1, success.g16Disposed, "g16 disposed (parallel=" + parallel + ")");
            assertEquals(1, success.g15Created, "g15 created on fallback (parallel=" + parallel + ")");
            assertEquals(1, success.g15Disposed, "g15 disposed on fallback (parallel=" + parallel + ")");
            assertFalse(success.releasedBeforeG16Disposed, "g16 must be disposed before UtCache.release");
            assertFalse(success.releasedBeforeG15Disposed, "g15 must be disposed before UtCache.release");
            assertEquals(success.borrowedOrder, success.releasedOrder, "UtCache.release must follow host order");

            final RuntimeException colorBoom = new IllegalStateException("color failure");
            final LifecycleResult colorFailed = runLifecycleScenario(parallel, true, colorBoom, null);
            assertSame(colorBoom, colorFailed.thrown);
            assertEquals(1, colorFailed.g16Disposed, "g16 disposed on color failure");
            assertEquals(
                    colorFailed.g15Created, colorFailed.g15Disposed, "every created g15 disposed on color failure");
            assertFalse(colorFailed.releasedBeforeG16Disposed, "g16 disposed before release on color failure");
            assertFalse(colorFailed.releasedBeforeG15Disposed, "g15 disposed before release on color failure");
            assertEquals(colorFailed.borrowedOrder, colorFailed.releasedOrder, "all 4 buffers released in order");

            final RuntimeException maskBoom = new IllegalArgumentException("mask failure");
            final LifecycleResult maskFailed = runLifecycleScenario(parallel, true, null, maskBoom);
            assertNotNull(maskFailed.thrown, "mask failure must propagate");
            assertTrue(
                    maskFailed.thrown == maskBoom || maskFailed.thrown.getCause() == maskBoom,
                    "mask failure must be or wrap maskBoom: " + maskFailed.thrown);
            assertEquals(1, maskFailed.g16Disposed, "g16 disposed on mask failure");
            assertEquals(1, maskFailed.g15Created, "g15 created on mask failure");
            assertEquals(1, maskFailed.g15Disposed, "g15 disposed on mask failure");
            assertFalse(maskFailed.releasedBeforeG16Disposed, "g16 disposed before release on mask failure");
            assertFalse(maskFailed.releasedBeforeG15Disposed, "g15 disposed before release on mask failure");
            assertEquals(maskFailed.borrowedOrder, maskFailed.releasedOrder, "all 4 buffers released in order");
        }
    }

    @Test
    void clippedOutTileReturnsEarlyWithoutTouchingSrcScratchAndReleasesInHostOrder() throws Exception {
        final byte[] utCacheBytes = hookedUtCacheBytes();
        final byte[] hostMarkerBytes = emptyHostClassBytes("dev/turboism/test/ClippedEarlyReturnHost");
        final ClassLoader childLoader = new ClassLoader(getLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    if ("jp.noids.util.UtCache".equals(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            loaded = defineClass(name, utCacheBytes, 0, utCacheBytes.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    if ("dev.turboism.test.ClippedEarlyReturnHost".equals(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            loaded = defineClass(name, hostMarkerBytes, 0, hostMarkerBytes.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    return super.loadClass(name, resolve);
                }
            }
        };

        final Class<?> utCacheClass = Class.forName("jp.noids.util.UtCache", true, childLoader);
        final Class<?> hostClass = Class.forName("dev.turboism.test.ClippedEarlyReturnHost", true, childLoader);
        final int intSentinel = 0x12345678;
        final byte byteSentinel = (byte) 0x5A;

        final List<AffineTransform> clippedTransforms = List.of(
                AffineTransform.getTranslateInstance(1000.0, 1000.0),
                AffineTransform.getTranslateInstance(-1000.0, -1000.0),
                AffineTransform.getTranslateInstance(Double.NaN, 0.0));

        for (final AffineTransform transform : clippedTransforms) {
            final List<BufferedImage> borrowed = Collections.synchronizedList(new ArrayList<>());
            final List<Object> released = Collections.synchronizedList(new ArrayList<>());
            final Function<int[], BufferedImage> getHook = dims -> {
                final BufferedImage img = new BufferedImage(dims[0], dims[1], dims[2]);
                if (img.getRaster().getDataBuffer() instanceof DataBufferInt intBuf) {
                    Arrays.fill(intBuf.getData(), intSentinel);
                } else if (img.getRaster().getDataBuffer() instanceof DataBufferByte byteBuf) {
                    Arrays.fill(byteBuf.getData(), byteSentinel);
                }
                borrowed.add(img);
                return img;
            };
            final Consumer<Object> releaseHook = released::add;
            utCacheClass.getField("getHook").set(null, getHook);
            utCacheClass.getField("releaseHook").set(null, releaseHook);

            final BufferedImage src = randomSrc(new Random(0xC119), 64, 64);
            final BufferedImage dst = randomPage(new Random(0xD57), 128, 128);
            final BufferedImage expectedDst = copy(dst);
            final Graphics2D pageG = dst.createGraphics();
            try {
                pageG.setTransform(transform);
                AtlasTileBboxDelegate.draw(hostClass, dst, pageG, src, 0, 0);
            } finally {
                pageG.dispose();
            }

            assertEquals(2, borrowed.size(), "Only s7 and s8 should be borrowed when clipped out: " + transform);
            assertEquals(borrowed, released, "s7 and s8 must be released in host order: " + transform);
            assertEquals(0, diffCount(expectedDst, dst), "Destination page must remain unmodified: " + transform);

            final int[] s7Pixels = ((DataBufferInt) borrowed.get(0).getRaster().getDataBuffer()).getData();
            for (final int pixel : s7Pixels) {
                assertEquals(
                        intSentinel,
                        pixel,
                        "s7 must not be overwritten by rasterCopy, edgeFill, or alpha split on early return");
            }
            final byte[] s8Bytes = ((DataBufferByte) borrowed.get(1).getRaster().getDataBuffer()).getData();
            for (final byte alpha : s8Bytes) {
                assertEquals(
                        byteSentinel, alpha, "s8 must not be written by alpha split or border clear on early return");
            }
        }
    }

    private record LifecycleResult(
            int g16Created,
            int g16Disposed,
            int g15Created,
            int g15Disposed,
            boolean releasedBeforeG16Disposed,
            boolean releasedBeforeG15Disposed,
            List<Object> borrowedOrder,
            List<Object> releasedOrder,
            Throwable thrown) {}

    private static LifecycleResult runLifecycleScenario(
            final boolean parallel,
            final boolean rotatedFallback,
            final RuntimeException colorFailure,
            final RuntimeException maskFailure)
            throws Exception {
        final AtomicInteger poolGetCount = new AtomicInteger();
        final AtomicInteger g16Created = new AtomicInteger();
        final AtomicInteger g16Disposed = new AtomicInteger();
        final AtomicInteger g15Created = new AtomicInteger();
        final AtomicInteger g15Disposed = new AtomicInteger();
        final AtomicBoolean releasedBeforeG16Disposed = new AtomicBoolean();
        final AtomicBoolean releasedBeforeG15Disposed = new AtomicBoolean();
        final List<Object> borrowedOrder = Collections.synchronizedList(new ArrayList<>());
        final List<Object> releasedOrder = Collections.synchronizedList(new ArrayList<>());

        final byte[] utCacheBytes = hookedUtCacheBytes();
        final byte[] hostMarkerBytes = emptyHostClassBytes("dev/turboism/test/LifecycleAtlasHost");
        final ClassLoader childLoader = new ClassLoader(getLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    if ("jp.noids.util.UtCache".equals(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            loaded = defineClass(name, utCacheBytes, 0, utCacheBytes.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    if ("dev.turboism.test.LifecycleAtlasHost".equals(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            loaded = defineClass(name, hostMarkerBytes, 0, hostMarkerBytes.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    return super.loadClass(name, resolve);
                }
            }
        };

        final Class<?> utCacheClass = Class.forName("jp.noids.util.UtCache", true, childLoader);
        final Function<int[], BufferedImage> getHook = dims -> {
            final int index = poolGetCount.getAndIncrement();
            final BufferedImage img;
            if (index == 2) {
                img = new TrackingBufferedImage(
                        dims[0],
                        dims[1],
                        dims[2],
                        g16Created,
                        g16Disposed,
                        colorFailure != null
                                ? () -> {
                                    throw colorFailure;
                                }
                                : null);
            } else if (index == 3) {
                img = new TrackingBufferedImage(
                        dims[0],
                        dims[1],
                        dims[2],
                        g15Created,
                        g15Disposed,
                        maskFailure != null
                                ? () -> {
                                    throw maskFailure;
                                }
                                : null);
            } else {
                img = new BufferedImage(dims[0], dims[1], dims[2]);
            }
            borrowedOrder.add(img);
            return img;
        };
        final Consumer<Object> releaseHook = img -> {
            if (g16Created.get() > g16Disposed.get()) {
                releasedBeforeG16Disposed.set(true);
            }
            if (g15Created.get() > g15Disposed.get()) {
                releasedBeforeG15Disposed.set(true);
            }
            releasedOrder.add(img);
        };
        utCacheClass.getField("getHook").set(null, getHook);
        utCacheClass.getField("releaseHook").set(null, releaseHook);

        final Class<?> hostClass = Class.forName("dev.turboism.test.LifecycleAtlasHost", true, childLoader);
        final int size = parallel ? 300 : 64;
        final int pageSize = parallel ? 512 : 128;
        final BufferedImage src = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage dst = new BufferedImage(pageSize, pageSize, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D pageG = dst.createGraphics();
        if (rotatedFallback) {
            pageG.setTransform(AffineTransform.getRotateInstance(0.25, pageSize * 0.5, pageSize * 0.5));
        } else {
            pageG.setTransform(AffineTransform.getScaleInstance(1.1, 1.1));
        }
        Throwable caught = null;
        try {
            AtlasTileBboxDelegate.draw(hostClass, dst, pageG, src, 0, 0);
        } catch (Throwable failure) {
            caught = failure;
        } finally {
            pageG.dispose();
        }
        return new LifecycleResult(
                g16Created.get(),
                g16Disposed.get(),
                g15Created.get(),
                g15Disposed.get(),
                releasedBeforeG16Disposed.get(),
                releasedBeforeG15Disposed.get(),
                borrowedOrder,
                releasedOrder,
                caught);
    }

    private static Throwable assertParallelDrawFailureUnwindsSafely(
            final RuntimeException drawFailure, final RuntimeException maskFailure) throws Exception {
        final CountDownLatch maskStarted = new CountDownLatch(1);
        final CountDownLatch drawAboutToThrow = new CountDownLatch(1);
        final AtomicBoolean maskFinished = new AtomicBoolean(false);
        final AtomicBoolean releasedBeforeMaskFinished = new AtomicBoolean(false);
        final List<Object> released = Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger poolGetCount = new AtomicInteger();

        final Runnable colorDrawHook = () -> {
            try {
                assertTrue(maskStarted.await(5, TimeUnit.SECONDS), "maskTask must start before drawImage throws");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
            drawAboutToThrow.countDown();
            throw drawFailure;
        };
        final Runnable maskDrawHook = () -> {
            maskStarted.countDown();
            try {
                assertTrue(drawAboutToThrow.await(5, TimeUnit.SECONDS), "caller thread must reach drawImage");
                // Allow an unguarded caller thread to unwind into finally if it failed to join maskTask.
                Thread.sleep(75);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
            maskFinished.set(true);
            if (maskFailure != null) {
                throw maskFailure;
            }
        };

        final byte[] utCacheBytes = hookedUtCacheBytes();
        final byte[] hostMarkerBytes = emptyHostClassBytes("dev/turboism/test/HookedAtlasHost");
        final ClassLoader childLoader = new ClassLoader(getLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    if ("jp.noids.util.UtCache".equals(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            loaded = defineClass(name, utCacheBytes, 0, utCacheBytes.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    if ("dev.turboism.test.HookedAtlasHost".equals(name)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            loaded = defineClass(name, hostMarkerBytes, 0, hostMarkerBytes.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    return super.loadClass(name, resolve);
                }
            }
        };

        final Class<?> utCacheClass = Class.forName("jp.noids.util.UtCache", true, childLoader);
        final Function<int[], BufferedImage> getHook = dims -> {
            final int callIndex = poolGetCount.getAndIncrement();
            if (callIndex == 2) {
                return new HookedBufferedImage(dims[0], dims[1], dims[2], colorDrawHook);
            }
            if (callIndex == 3) {
                return new HookedBufferedImage(dims[0], dims[1], dims[2], maskDrawHook);
            }
            return new BufferedImage(dims[0], dims[1], dims[2]);
        };
        final Consumer<Object> releaseHook = img -> {
            if (!maskFinished.get()) {
                releasedBeforeMaskFinished.set(true);
            }
            released.add(img);
        };
        utCacheClass.getField("getHook").set(null, getHook);
        utCacheClass.getField("releaseHook").set(null, releaseHook);

        final Class<?> hostClass = Class.forName("dev.turboism.test.HookedAtlasHost", true, childLoader);
        final BufferedImage src = new BufferedImage(300, 300, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage dst = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D pageG = dst.createGraphics();
        // Slight rotation ensures clipW * clipH >= 65_536 and falls back to g15.drawImage inside maskTask.
        pageG.setTransform(AffineTransform.getRotateInstance(0.25, 256, 256));
        try {
            final RuntimeException thrown = assertThrows(
                    RuntimeException.class, () -> AtlasTileBboxDelegate.draw(hostClass, dst, pageG, src, 0, 0));
            assertTrue(maskFinished.get(), "maskTask must finish before draw() exits");
            assertFalse(
                    releasedBeforeMaskFinished.get(), "UtCache.release must not run while maskTask is still executing");
            assertEquals(4, released.size(), "all four pooled scratch images must be released");
            return thrown;
        } finally {
            pageG.dispose();
        }
    }

    private static byte[] emptyHostClassBytes(final String internalName) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] hookedUtCacheBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "jp/noids/util/UtCache", null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "getHook", "Ljava/util/function/Function;", null, null);
        cw.visitField(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "releaseHook", "Ljava/util/function/Consumer;", null, null);

        final MethodVisitor get = cw.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "getBufferedImage",
                "(III)Ljava/awt/image/BufferedImage;",
                null,
                null);
        get.visitCode();
        get.visitFieldInsn(Opcodes.GETSTATIC, "jp/noids/util/UtCache", "getHook", "Ljava/util/function/Function;");
        get.visitInsn(Opcodes.ICONST_3);
        get.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_INT);
        get.visitInsn(Opcodes.DUP);
        get.visitInsn(Opcodes.ICONST_0);
        get.visitVarInsn(Opcodes.ILOAD, 0);
        get.visitInsn(Opcodes.IASTORE);
        get.visitInsn(Opcodes.DUP);
        get.visitInsn(Opcodes.ICONST_1);
        get.visitVarInsn(Opcodes.ILOAD, 1);
        get.visitInsn(Opcodes.IASTORE);
        get.visitInsn(Opcodes.DUP);
        get.visitInsn(Opcodes.ICONST_2);
        get.visitVarInsn(Opcodes.ILOAD, 2);
        get.visitInsn(Opcodes.IASTORE);
        get.visitMethodInsn(
                Opcodes.INVOKEINTERFACE,
                "java/util/function/Function",
                "apply",
                "(Ljava/lang/Object;)Ljava/lang/Object;",
                true);
        get.visitTypeInsn(Opcodes.CHECKCAST, "java/awt/image/BufferedImage");
        get.visitInsn(Opcodes.ARETURN);
        get.visitMaxs(0, 0);
        get.visitEnd();

        final MethodVisitor release =
                cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "release", "(Ljava/lang/Object;)V", null, null);
        release.visitCode();
        release.visitFieldInsn(
                Opcodes.GETSTATIC, "jp/noids/util/UtCache", "releaseHook", "Ljava/util/function/Consumer;");
        release.visitVarInsn(Opcodes.ALOAD, 0);
        release.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, "java/util/function/Consumer", "accept", "(Ljava/lang/Object;)V", true);
        release.visitInsn(Opcodes.RETURN);
        release.visitMaxs(0, 0);
        release.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class TrackingBufferedImage extends BufferedImage {
        private final AtomicInteger createdCount;
        private final AtomicInteger disposedCount;
        private final Runnable drawImageHook;

        private TrackingBufferedImage(
                final int width,
                final int height,
                final int imageType,
                final AtomicInteger createdCount,
                final AtomicInteger disposedCount,
                final Runnable drawImageHook) {
            super(width, height, imageType);
            this.createdCount = createdCount;
            this.disposedCount = disposedCount;
            this.drawImageHook = drawImageHook;
        }

        @Override
        public Graphics2D createGraphics() {
            createdCount.incrementAndGet();
            return new InterceptingGraphics2D(super.createGraphics(), drawImageHook, disposedCount::incrementAndGet);
        }
    }

    private static final class HookedBufferedImage extends BufferedImage {
        private final Runnable drawImageHook;

        private HookedBufferedImage(
                final int width, final int height, final int imageType, final Runnable drawImageHook) {
            super(width, height, imageType);
            this.drawImageHook = drawImageHook;
        }

        @Override
        public Graphics2D createGraphics() {
            return new InterceptingGraphics2D(super.createGraphics(), drawImageHook, null);
        }
    }

    private static final class InterceptingGraphics2D extends Graphics2D {
        private final Graphics2D delegate;
        private final Runnable drawImageHook;
        private final Runnable disposeHook;

        private InterceptingGraphics2D(
                final Graphics2D delegate, final Runnable drawImageHook, final Runnable disposeHook) {
            this.delegate = delegate;
            this.drawImageHook = drawImageHook;
            this.disposeHook = disposeHook;
        }

        @Override
        public void setTransform(final AffineTransform tx) {
            delegate.setTransform(tx);
        }

        @Override
        public void setRenderingHints(final Map<?, ?> hints) {
            delegate.setRenderingHints(hints);
        }

        @Override
        public boolean drawImage(final Image img, final int x, final int y, final ImageObserver observer) {
            if (drawImageHook != null) {
                drawImageHook.run();
                return true;
            }
            return delegate.drawImage(img, x, y, observer);
        }

        @Override
        public void draw(final Shape s) {
            delegate.draw(s);
        }

        @Override
        public boolean drawImage(final Image img, final AffineTransform xform, final ImageObserver obs) {
            return delegate.drawImage(img, xform, obs);
        }

        @Override
        public void drawImage(final BufferedImage img, final BufferedImageOp op, final int x, final int y) {
            delegate.drawImage(img, op, x, y);
        }

        @Override
        public void drawRenderedImage(final RenderedImage img, final AffineTransform xform) {
            delegate.drawRenderedImage(img, xform);
        }

        @Override
        public void drawRenderableImage(final RenderableImage img, final AffineTransform xform) {
            delegate.drawRenderableImage(img, xform);
        }

        @Override
        public void drawString(final String str, final int x, final int y) {
            delegate.drawString(str, x, y);
        }

        @Override
        public void drawString(final String str, final float x, final float y) {
            delegate.drawString(str, x, y);
        }

        @Override
        public void drawString(final AttributedCharacterIterator iterator, final int x, final int y) {
            delegate.drawString(iterator, x, y);
        }

        @Override
        public void drawString(final AttributedCharacterIterator iterator, final float x, final float y) {
            delegate.drawString(iterator, x, y);
        }

        @Override
        public void drawGlyphVector(final GlyphVector g, final float x, final float y) {
            delegate.drawGlyphVector(g, x, y);
        }

        @Override
        public void fill(final Shape s) {
            delegate.fill(s);
        }

        @Override
        public boolean hit(final Rectangle rect, final Shape s, final boolean onStroke) {
            return delegate.hit(rect, s, onStroke);
        }

        @Override
        public GraphicsConfiguration getDeviceConfiguration() {
            return delegate.getDeviceConfiguration();
        }

        @Override
        public void setComposite(final Composite comp) {
            delegate.setComposite(comp);
        }

        @Override
        public void setPaint(final Paint paint) {
            delegate.setPaint(paint);
        }

        @Override
        public void setStroke(final Stroke s) {
            delegate.setStroke(s);
        }

        @Override
        public void setRenderingHint(final RenderingHints.Key hintKey, final Object hintValue) {
            delegate.setRenderingHint(hintKey, hintValue);
        }

        @Override
        public Object getRenderingHint(final RenderingHints.Key hintKey) {
            return delegate.getRenderingHint(hintKey);
        }

        @Override
        public void addRenderingHints(final Map<?, ?> hints) {
            delegate.addRenderingHints(hints);
        }

        @Override
        public RenderingHints getRenderingHints() {
            return delegate.getRenderingHints();
        }

        @Override
        public void translate(final int x, final int y) {
            delegate.translate(x, y);
        }

        @Override
        public void translate(final double tx, final double ty) {
            delegate.translate(tx, ty);
        }

        @Override
        public void rotate(final double theta) {
            delegate.rotate(theta);
        }

        @Override
        public void rotate(final double theta, final double x, final double y) {
            delegate.rotate(theta, x, y);
        }

        @Override
        public void scale(final double sx, final double sy) {
            delegate.scale(sx, sy);
        }

        @Override
        public void shear(final double shx, final double shy) {
            delegate.shear(shx, shy);
        }

        @Override
        public void transform(final AffineTransform tx) {
            delegate.transform(tx);
        }

        @Override
        public AffineTransform getTransform() {
            return delegate.getTransform();
        }

        @Override
        public Paint getPaint() {
            return delegate.getPaint();
        }

        @Override
        public Composite getComposite() {
            return delegate.getComposite();
        }

        @Override
        public void setBackground(final Color color) {
            delegate.setBackground(color);
        }

        @Override
        public Color getBackground() {
            return delegate.getBackground();
        }

        @Override
        public Stroke getStroke() {
            return delegate.getStroke();
        }

        @Override
        public void clip(final Shape s) {
            delegate.clip(s);
        }

        @Override
        public FontRenderContext getFontRenderContext() {
            return delegate.getFontRenderContext();
        }

        @Override
        public Graphics create() {
            return delegate.create();
        }

        @Override
        public Color getColor() {
            return delegate.getColor();
        }

        @Override
        public void setColor(final Color c) {
            delegate.setColor(c);
        }

        @Override
        public void setPaintMode() {
            delegate.setPaintMode();
        }

        @Override
        public void setXORMode(final Color c1) {
            delegate.setXORMode(c1);
        }

        @Override
        public Font getFont() {
            return delegate.getFont();
        }

        @Override
        public void setFont(final Font font) {
            delegate.setFont(font);
        }

        @Override
        public FontMetrics getFontMetrics(final Font f) {
            return delegate.getFontMetrics(f);
        }

        @Override
        public Rectangle getClipBounds() {
            return delegate.getClipBounds();
        }

        @Override
        public void clipRect(final int x, final int y, final int width, final int height) {
            delegate.clipRect(x, y, width, height);
        }

        @Override
        public void setClip(final int x, final int y, final int width, final int height) {
            delegate.setClip(x, y, width, height);
        }

        @Override
        public Shape getClip() {
            return delegate.getClip();
        }

        @Override
        public void setClip(final Shape clip) {
            delegate.setClip(clip);
        }

        @Override
        public void copyArea(final int x, final int y, final int width, final int height, final int dx, final int dy) {
            delegate.copyArea(x, y, width, height, dx, dy);
        }

        @Override
        public void drawLine(final int x1, final int y1, final int x2, final int y2) {
            delegate.drawLine(x1, y1, x2, y2);
        }

        @Override
        public void fillRect(final int x, final int y, final int width, final int height) {
            delegate.fillRect(x, y, width, height);
        }

        @Override
        public void clearRect(final int x, final int y, final int width, final int height) {
            delegate.clearRect(x, y, width, height);
        }

        @Override
        public void drawRoundRect(
                final int x, final int y, final int width, final int height, final int arcWidth, final int arcHeight) {
            delegate.drawRoundRect(x, y, width, height, arcWidth, arcHeight);
        }

        @Override
        public void fillRoundRect(
                final int x, final int y, final int width, final int height, final int arcWidth, final int arcHeight) {
            delegate.fillRoundRect(x, y, width, height, arcWidth, arcHeight);
        }

        @Override
        public void drawOval(final int x, final int y, final int width, final int height) {
            delegate.drawOval(x, y, width, height);
        }

        @Override
        public void fillOval(final int x, final int y, final int width, final int height) {
            delegate.fillOval(x, y, width, height);
        }

        @Override
        public void drawArc(
                final int x, final int y, final int width, final int height, final int startAngle, final int arcAngle) {
            delegate.drawArc(x, y, width, height, startAngle, arcAngle);
        }

        @Override
        public void fillArc(
                final int x, final int y, final int width, final int height, final int startAngle, final int arcAngle) {
            delegate.fillArc(x, y, width, height, startAngle, arcAngle);
        }

        @Override
        public void drawPolyline(final int[] xPoints, final int[] yPoints, final int nPoints) {
            delegate.drawPolyline(xPoints, yPoints, nPoints);
        }

        @Override
        public void drawPolygon(final int[] xPoints, final int[] yPoints, final int nPoints) {
            delegate.drawPolygon(xPoints, yPoints, nPoints);
        }

        @Override
        public void fillPolygon(final int[] xPoints, final int[] yPoints, final int nPoints) {
            delegate.fillPolygon(xPoints, yPoints, nPoints);
        }

        @Override
        public boolean drawImage(
                final Image img,
                final int x,
                final int y,
                final int width,
                final int height,
                final ImageObserver observer) {
            return delegate.drawImage(img, x, y, width, height, observer);
        }

        @Override
        public boolean drawImage(
                final Image img, final int x, final int y, final Color bgcolor, final ImageObserver observer) {
            return delegate.drawImage(img, x, y, bgcolor, observer);
        }

        @Override
        public boolean drawImage(
                final Image img,
                final int x,
                final int y,
                final int width,
                final int height,
                final Color bgcolor,
                final ImageObserver observer) {
            return delegate.drawImage(img, x, y, width, height, bgcolor, observer);
        }

        @Override
        public boolean drawImage(
                final Image img,
                final int dx1,
                final int dy1,
                final int dx2,
                final int dy2,
                final int sx1,
                final int sy1,
                final int sx2,
                final int sy2,
                final ImageObserver observer) {
            return delegate.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, observer);
        }

        @Override
        public boolean drawImage(
                final Image img,
                final int dx1,
                final int dy1,
                final int dx2,
                final int dy2,
                final int sx1,
                final int sy1,
                final int sx2,
                final int sy2,
                final Color bgcolor,
                final ImageObserver observer) {
            return delegate.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, bgcolor, observer);
        }

        @Override
        public void dispose() {
            try {
                delegate.dispose();
            } finally {
                if (disposeHook != null) {
                    disposeHook.run();
                }
            }
        }
    }

    private static void assertPixelIdentical(final AtlasTileBboxTarget target, final String referenceClass)
            throws Exception {
        final String binaryName = target.className();
        final byte[] fixture = fixtureBytes(target.internalName() + ".class");
        final AtlasTileBboxTransformer transformer = new AtlasTileBboxTransformer(target);

        final ClassLoader child = new ClassLoader(getLoader()) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    if (name.equals(binaryName)) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) {
                            final byte[] patched =
                                    transformer.transform(null, this, target.internalName(), null, null, fixture);
                            assertNotNull(patched);
                            loaded = defineClass(name, patched, 0, patched.length);
                        }
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    return super.loadClass(name, resolve);
                }
            }
        };

        final Class<?> patchedG = Class.forName(binaryName, true, child);
        final Class<?> originalG = Class.forName(referenceClass, true, getLoader());
        final Object patchedInstance = patchedG.getDeclaredField("a").get(null);
        final Object originalInstance = originalG.getDeclaredField("a").get(null);
        final Method patchedDraw = patchedG.getMethod(
                "draw", BufferedImage.class, Graphics2D.class, BufferedImage.class, int.class, int.class);
        final Method originalDraw = originalG.getMethod(
                "draw", BufferedImage.class, Graphics2D.class, BufferedImage.class, int.class, int.class);

        final Random rng = new Random(0x5EED);
        final int cases = 150;
        for (int c = 0; c < cases; c++) {
            final int pw = 64 + rng.nextInt(897);
            final int ph = 64 + rng.nextInt(897);
            final int sw = 4 + rng.nextInt(509);
            final int sh = 4 + rng.nextInt(509);
            final int x = rng.nextInt(pw + 512) - 256;
            final int y = rng.nextInt(ph + 512) - 256;
            final AffineTransform t = randomTransform(rng);
            final BufferedImage src = randomSrc(rng, sw, sh);
            final BufferedImage pageA = randomPage(rng, pw, ph);
            final BufferedImage pageB = copy(pageA);

            final Graphics2D gA = pageA.createGraphics();
            gA.setTransform(t);
            originalDraw.invoke(originalInstance, pageA, gA, src, x, y);
            gA.dispose();

            final Graphics2D gB = pageB.createGraphics();
            gB.setTransform(t);
            patchedDraw.invoke(patchedInstance, pageB, gB, src, x, y);
            gB.dispose();

            assertEquals(
                    0,
                    diffCount(pageA, pageB),
                    target.internalName() + " case " + c + " page=" + pw + "x" + ph + " src=" + sw + "x" + sh + " pos=("
                            + x + "," + y + ") transform=" + t);
        }
        assertEquals(AtlasTileBboxTransformer.Outcome.PATCHED, transformer.outcome());
    }

    private static ClassLoader getLoader() {
        return AtlasTileBboxTransformerTest.class.getClassLoader();
    }

    private static AffineTransform randomTransform(final Random rng) {
        final AffineTransform t = new AffineTransform();
        switch (rng.nextInt(6)) {
            case 0 -> {}
            case 1 -> t.translate(rng.nextInt(200) - 100, rng.nextInt(200) - 100);
            case 2 -> {
                final double s = 0.2 + rng.nextDouble() * 2.8;
                t.translate(rng.nextInt(200) - 100, rng.nextInt(200) - 100);
                t.scale(s, s);
            }
            case 3 -> {
                t.translate(rng.nextDouble() * 200 - 100, rng.nextDouble() * 200 - 100);
                t.scale(0.2 + rng.nextDouble() * 2.0, 0.2 + rng.nextDouble() * 2.0);
            }
            case 4 -> {
                t.translate(rng.nextInt(300), rng.nextInt(300));
                t.rotate(rng.nextDouble() * Math.PI * 2);
            }
            default -> {
                t.translate(rng.nextInt(300), rng.nextInt(300));
                t.shear(rng.nextDouble() * 0.8 - 0.4, rng.nextDouble() * 0.8 - 0.4);
            }
        }
        return t;
    }

    private static BufferedImage randomSrc(final Random rng, final int w, final int h) {
        final BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        final int[] px = ((DataBufferInt) bi.getRaster().getDataBuffer()).getData();
        final int mode = rng.nextInt(5);
        for (int i = 0; i < px.length; i++) {
            final int r = rng.nextInt(256), g = rng.nextInt(256), b = rng.nextInt(256);
            final int a =
                    switch (mode) {
                        case 0 -> 255;
                        case 1 -> 0;
                        case 2 -> (i % w == 0 || i % w == w - 1 || i / w == 0 || i / w == h - 1) ? 0 : 255;
                        case 3 -> rng.nextInt(256);
                        default -> rng.nextBoolean() ? 0 : 255;
                    };
            px[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        return bi;
    }

    private static BufferedImage randomPage(final Random rng, final int w, final int h) {
        final BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        final int[] px = ((DataBufferInt) bi.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < px.length; i++) {
            px[i] = rng.nextInt(256) << 24 | rng.nextInt(0x1000000);
        }
        return bi;
    }

    private static BufferedImage copy(final BufferedImage src) {
        final BufferedImage c = new BufferedImage(src.getWidth(), src.getHeight(), src.getType());
        final int[] s = ((DataBufferInt) src.getRaster().getDataBuffer()).getData();
        final int[] d = ((DataBufferInt) c.getRaster().getDataBuffer()).getData();
        System.arraycopy(s, 0, d, 0, s.length);
        return c;
    }

    private static int diffCount(final BufferedImage a, final BufferedImage b) {
        final int[] pa = ((DataBufferInt) a.getRaster().getDataBuffer()).getData();
        final int[] pb = ((DataBufferInt) b.getRaster().getDataBuffer()).getData();
        int d = 0;
        for (int i = 0; i < pa.length; i++) if (pa[i] != pb[i]) d++;
        return d;
    }

    private static String firstDiffDetail(final BufferedImage a, final BufferedImage b) {
        final int[] pa = ((DataBufferInt) a.getRaster().getDataBuffer()).getData();
        final int[] pb = ((DataBufferInt) b.getRaster().getDataBuffer()).getData();
        final int w = a.getWidth();
        for (int i = 0; i < pa.length; i++) {
            if (pa[i] != pb[i]) {
                return String.format("(%d,%d) orig=0x%08X patched=0x%08X", i % w, i / w, pa[i], pb[i]);
            }
        }
        return "none";
    }

    private static byte[] fixtureBytes(final String resource) throws Exception {
        try (var in = AtlasTileBboxTransformerTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, "missing fixture resource " + resource);
            return in.readAllBytes();
        }
    }
}
