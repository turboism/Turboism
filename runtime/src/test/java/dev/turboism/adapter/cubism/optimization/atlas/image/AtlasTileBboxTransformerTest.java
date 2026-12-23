package dev.turboism.adapter.cubism.optimization.atlas.image;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.runtime.log.RuntimeDiagnostics;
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
import java.awt.image.BufferedImage;
import java.awt.image.BufferedImageOp;
import java.awt.image.DataBufferInt;
import java.awt.image.ImageObserver;
import java.awt.image.RenderedImage;
import java.awt.image.renderable.RenderableImage;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.AttributedCharacterIterator;
import java.util.ArrayList;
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

    private static final class HookedBufferedImage extends BufferedImage {
        private final Runnable drawImageHook;

        private HookedBufferedImage(
                final int width, final int height, final int imageType, final Runnable drawImageHook) {
            super(width, height, imageType);
            this.drawImageHook = drawImageHook;
        }

        @Override
        public Graphics2D createGraphics() {
            return new InterceptingGraphics2D(super.createGraphics(), drawImageHook);
        }
    }

    private static final class InterceptingGraphics2D extends Graphics2D {
        private final Graphics2D delegate;
        private final Runnable drawImageHook;

        private InterceptingGraphics2D(final Graphics2D delegate, final Runnable drawImageHook) {
            this.delegate = delegate;
            this.drawImageHook = drawImageHook;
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
            drawImageHook.run();
            return true;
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
            delegate.dispose();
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

    private static byte[] fixtureBytes(final String resource) throws Exception {
        try (var in = AtlasTileBboxTransformerTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, "missing fixture resource " + resource);
            return in.readAllBytes();
        }
    }
}
