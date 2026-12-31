package dev.turboism.adapter.cubism.preview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.preview.PreviewCaptureOptions;
import dev.turboism.sdk.cubism.preview.PreviewFrame;
import dev.turboism.sdk.cubism.preview.PreviewFrameSource;
import dev.turboism.sdk.plugin.DisposableScope;
import java.awt.BorderLayout;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies {@link PreviewFramebufferCapture} and {@link RuntimePreviewSurfaceRegistry} honor
 * {@link PreviewCaptureOptions} and preserve RGBA alpha pixels through lossless PNG encoding.
 */
class PreviewFramebufferCaptureTest {

    @TempDir
    Path tempDir;

    @Test
    void defaultAndWithAlphaCapturePreserveTransparentPixelsWhileOpaqueDisablesAlpha() throws Exception {
        final ClassLoader fakeJoglLoader = compileFakeJoglClasses(tempDir);
        final Class<?> harnessClass = fakeJoglLoader.loadClass("com.jogamp.opengl.util.awt.FakeJoglHarness");
        final Object drawable = harnessClass.getMethod("newDrawable").invoke(null);
        final Object profile = harnessClass.getMethod("newProfile").invoke(null);

        final JPanel surface = new JPanel(new BorderLayout()) {
            @Override
            public boolean isDisplayable() {
                return true;
            }
        };
        surface.setSize(4, 4);
        final Object panel = new FakeHostPanel(surface, new FakeViewPanel(drawable, profile));

        try (var registry = new RuntimePreviewSurfaceRegistry(component -> true);
                var scope = new DisposableScope()) {
            final RuntimePreviewFrameService service =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), scope);
            registry.register(panel);
            SwingUtilities.invokeAndWait(() -> {});

            final PreviewFrameSource source = service.focused().orElseThrow();

            // 1. Default capture() enables alpha readback and preserves RGBA pixels (alpha < 255).
            final PreviewFrame defaultFrame =
                    source.capture().toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertEquals(4, defaultFrame.width());
            assertEquals(4, defaultFrame.height());
            assertTrue((Boolean) harnessClass.getMethod("lastAlphaFlag").invoke(null));
            assertFalse((Boolean) harnessClass.getMethod("wasDisposed").invoke(null));

            final BufferedImage decodedDefault = ImageIO.read(new ByteArrayInputStream(defaultFrame.png()));
            assertNotNull(decodedDefault);
            assertTrue(decodedDefault.getColorModel().hasAlpha(), "default capture PNG must carry alpha channel");
            assertEquals(0x00000000, decodedDefault.getRGB(0, 0), "fully transparent pixel preserved");
            assertEquals(0x80204060, decodedDefault.getRGB(1, 0), "semi-transparent pixel preserved");
            assertEquals(0xFFAA55CC, decodedDefault.getRGB(2, 0), "opaque true-color pixel preserved");

            // 2. Explicit withAlpha() preserves RGBA pixels as well.
            final PreviewFrame alphaFrame = source.capture(PreviewCaptureOptions.withAlpha())
                    .toCompletableFuture()
                    .get(10, TimeUnit.SECONDS);
            assertTrue((Boolean) harnessClass.getMethod("lastAlphaFlag").invoke(null));
            final BufferedImage decodedAlpha = ImageIO.read(new ByteArrayInputStream(alphaFrame.png()));
            assertNotNull(decodedAlpha);
            assertEquals(0x80204060, decodedAlpha.getRGB(1, 0));

            // 3. Explicit opaque() passes alpha = false to AWTGLReadBufferUtil.
            final PreviewFrame opaqueFrame = source.capture(PreviewCaptureOptions.opaque())
                    .toCompletableFuture()
                    .get(10, TimeUnit.SECONDS);
            assertFalse((Boolean) harnessClass.getMethod("lastAlphaFlag").invoke(null));
            final BufferedImage decodedOpaque = ImageIO.read(new ByteArrayInputStream(opaqueFrame.png()));
            assertNotNull(decodedOpaque);
            assertFalse(decodedOpaque.getColorModel().hasAlpha(), "opaque capture produces RGB PNG without alpha");
        }
        assertTrue((Boolean) harnessClass.getMethod("wasDisposed").invoke(null));
    }

    private static ClassLoader compileFakeJoglClasses(final Path root) throws Exception {
        final Path src = root.resolve("src");
        final Path classes = root.resolve("classes");
        Files.createDirectories(classes);

        writeSource(src, "com/jogamp/opengl/GL.java", """
                package com.jogamp.opengl;
                public interface GL {}
                """);
        writeSource(src, "com/jogamp/opengl/GLProfile.java", """
                package com.jogamp.opengl;
                public class GLProfile {}
                """);
        writeSource(src, "com/jogamp/opengl/GLAutoDrawable.java", """
                package com.jogamp.opengl;
                public interface GLAutoDrawable {
                    GL getGL();
                    boolean invoke(boolean wait, GLRunnable runnable);
                }
                """);
        writeSource(src, "com/jogamp/opengl/GLRunnable.java", """
                package com.jogamp.opengl;
                public interface GLRunnable {
                    boolean run(GLAutoDrawable drawable);
                }
                """);
        writeSource(src, "com/jogamp/opengl/util/awt/AWTGLReadBufferUtil.java", """
                package com.jogamp.opengl.util.awt;
                import com.jogamp.opengl.GL;
                import com.jogamp.opengl.GLProfile;
                import java.awt.image.BufferedImage;

                public class AWTGLReadBufferUtil {
                    private final boolean alpha;

                    public AWTGLReadBufferUtil(final GLProfile profile, final boolean alpha) {
                        this.alpha = alpha;
                        FakeJoglHarness.lastAlpha = alpha;
                        FakeJoglHarness.disposed = false;
                    }

                    public BufferedImage readPixelsToBufferedImage(final GL gl, final boolean awtOrientation) {
                        final BufferedImage image = new BufferedImage(
                                4, 4, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
                        if (alpha) {
                            image.setRGB(0, 0, 0x00000000);
                            image.setRGB(1, 0, 0x80204060);
                            image.setRGB(2, 0, 0xFFAA55CC);
                            image.setRGB(3, 0, 0x40112233);
                        } else {
                            image.setRGB(0, 0, 0xFF102030);
                            image.setRGB(1, 0, 0xFF204060);
                            image.setRGB(2, 0, 0xFFAA55CC);
                            image.setRGB(3, 0, 0xFF112233);
                        }
                        return image;
                    }

                    public void dispose(final GL gl) {
                        FakeJoglHarness.disposed = true;
                    }
                }
                """);
        writeSource(src, "com/jogamp/opengl/util/awt/FakeJoglHarness.java", """
                package com.jogamp.opengl.util.awt;
                import com.jogamp.opengl.GL;
                import com.jogamp.opengl.GLAutoDrawable;
                import com.jogamp.opengl.GLProfile;
                import com.jogamp.opengl.GLRunnable;

                public final class FakeJoglHarness {
                    static volatile boolean lastAlpha;
                    static volatile boolean disposed;

                    public static GLAutoDrawable newDrawable() {
                        final GL gl = new GL() {};
                        return new GLAutoDrawable() {
                            @Override
                            public GL getGL() {
                                return gl;
                            }

                            @Override
                            public boolean invoke(final boolean wait, final GLRunnable runnable) {
                                return runnable.run(this);
                            }
                        };
                    }

                    public static GLProfile newProfile() {
                        return new GLProfile();
                    }

                    public static boolean lastAlphaFlag() {
                        return lastAlpha;
                    }

                    public static boolean wasDisposed() {
                        return disposed;
                    }
                }
                """);

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK compiler is required for synthetic JOGL stub test");
        final List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(classes.toString());
        try (var walk = Files.walk(src)) {
            walk.filter(path -> path.toString().endsWith(".java"))
                    .map(Path::toString)
                    .forEach(args::add);
        }
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)));
        return new java.net.URLClassLoader(
                new java.net.URL[] {classes.toUri().toURL()}, PreviewFramebufferCaptureTest.class.getClassLoader());
    }

    private static void writeSource(final Path root, final String relativePath, final String content) throws Exception {
        final Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    public static final class FakeHostPanel {
        private final JPanel component;
        private final FakeViewPanel viewPanel;

        FakeHostPanel(final JPanel component, final FakeViewPanel viewPanel) {
            this.component = component;
            this.viewPanel = viewPanel;
        }

        public JPanel getJComponent() {
            return component;
        }

        public FakeViewPanel getViewPanel() {
            return viewPanel;
        }
    }

    public static final class FakeViewPanel {
        private final Object drawable;
        private final Object profile;

        FakeViewPanel(final Object drawable, final Object profile) {
            this.drawable = drawable;
            this.profile = profile;
        }

        public Object getRaw_glJPanel() {
            return drawable;
        }

        public Object getGlProfile() {
            return profile;
        }
    }
}
