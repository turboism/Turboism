package dev.turboism.sdk.ui.window;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.imageio.ImageIO;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Headless-safe focused tests for the plugin-owned window factory Preview
 * API. No AWT window is ever constructed here; the headless guard test is
 * skipped on JVMs that are not headless.
 */
@Tag("swing-ui")
class TurboismWindowFactoryTest {

    private static final String ICON_RESOURCE = "dev/turboism/sdk/ui/window/turboism-window-icon.png";

    @Test
    void windowIconLoadsWhenFactoryIsOnBootClasspath(@TempDir final Path directory) throws Exception {
        final Path jar = directory.resolve("window-factory.jar");
        try (JarOutputStream out = new JarOutputStream(java.nio.file.Files.newOutputStream(jar))) {
            for (String resource :
                    new String[] {"dev/turboism/sdk/ui/window/TurboismWindowFactory.class", ICON_RESOURCE}) {
                out.putNextEntry(new JarEntry(resource));
                try (java.io.InputStream in = TurboismWindowFactory.class.getResourceAsStream("/" + resource)) {
                    assertNotNull(in, resource);
                    in.transferTo(out);
                }
                out.closeEntry();
            }
        }
        final Path log = directory.resolve("bootstrap-icon.log");
        final String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        final Process process = new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", executable)
                                .toString(),
                        "-Djava.awt.headless=true",
                        "-Xbootclasspath/a:" + jar,
                        "-cp",
                        Path.of(BootstrapIconProbe.class
                                        .getProtectionDomain()
                                        .getCodeSource()
                                        .getLocation()
                                        .toURI())
                                .toString(),
                        BootstrapIconProbe.class.getName())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "bootstrap icon probe timed out");
            assertEquals(0, process.exitValue(), () -> {
                try {
                    return java.nio.file.Files.readString(log);
                } catch (java.io.IOException failure) {
                    return failure.toString();
                }
            });
        } finally {
            process.destroyForcibly();
        }
    }

    public static final class BootstrapIconProbe {
        public static void main(final String[] args) {
            if (TurboismWindowFactory.class.getClassLoader() != null) {
                throw new AssertionError("Factory must use the bootstrap loader, as in the packaged agent");
            }
            if (TurboismWindowFactory.windowIcon() == null) {
                throw new AssertionError("Bundled window icon is missing under Boot-Class-Path");
            }
        }
    }

    @Test
    void windowIconLoadsFromSdkClasspath() {
        Image icon = TurboismWindowFactory.windowIcon();

        assertNotNull(icon, "window icon resource must be present and decodable");
        assertTrue(icon.getWidth(null) > 0, "icon width must be positive");
        assertTrue(icon.getHeight(null) > 0, "icon height must be positive");
    }

    @Test
    void windowIconResourceIsAValidPng() throws Exception {
        try (java.io.InputStream in =
                TurboismWindowFactory.class.getClassLoader().getResourceAsStream(ICON_RESOURCE)) {
            assertNotNull(in, "icon resource must be on the SDK classpath");

            BufferedImage decoded = ImageIO.read(in);
            assertNotNull(decoded, "icon bytes must decode as a PNG");
            assertEquals(256, decoded.getWidth(), "product title icon width");
            assertEquals(256, decoded.getHeight(), "product title icon height");
        }
    }

    @Test
    void installedWindowIconOverridesBundledDefault() {
        final BufferedImage override = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        try {
            TurboismWindowFactory.installWindowIcon(override);
            assertSame(override, TurboismWindowFactory.windowIcon());
        } finally {
            TurboismWindowFactory.installWindowIcon(null);
        }
        assertNotSame(override, TurboismWindowFactory.windowIcon());
    }

    @Test
    void styleNullIsNoOp() {
        TurboismWindowFactory.style(null);
    }

    @Test
    void missingIconResourceDegradesGracefullyToNull() {
        assertNull(
                TurboismWindowFactory.loadWindowIcon("dev/turboism/sdk/ui/window/definitely-missing-window-icon.png"));
        assertNull(TurboismWindowFactory.loadWindowIcon(null));
    }

    @Test
    void headlessFactoryFailsClosedWithoutConstructingWindows() {
        assumeTrue(GraphicsEnvironment.isHeadless(), "requires a headless JVM");

        assertNull(TurboismWindowFactory.editorOwner());
        assertNull(TurboismWindowFactory.dialog(null, "title", false));
        assertNull(TurboismWindowFactory.dialog(null, "title", true));
        assertNull(TurboismWindowFactory.frame("title"));
    }

    private record FakeWindow(String title, boolean showing, boolean active, boolean frame, FakeWindow owner) {}

    @Test
    void selectEditorOwnerPrefersShowingCubismEditorFrameThenActiveRootThenFallbacks() {
        final FakeWindow hiddenEditor = new FakeWindow("Live2D Cubism Editor 5.0", false, false, true, null);
        final FakeWindow showingEditor = new FakeWindow("Live2D Cubism Editor 5.0", true, false, true, null);
        final FakeWindow otherFrame = new FakeWindow("Other Tool", true, true, true, null);
        final FakeWindow childDialog = new FakeWindow("Child", true, true, false, otherFrame);
        final FakeWindow hiddenOwner = new FakeWindow("SharedHidden", false, false, true, null);
        final FakeWindow orphanedDialog = new FakeWindow("Orphan", true, true, false, hiddenOwner);
        final FakeWindow floatingWindow = new FakeWindow("Floating", true, false, false, null);

        // 1. Showing Cubism Editor frame wins over active window and other frames.
        assertSame(
                showingEditor,
                select(new FakeWindow[] {hiddenEditor, otherFrame, showingEditor}, childDialog, new FakeWindow[] {
                    otherFrame, childDialog, showingEditor
                }));

        // 2. Active showing window walks up to its root showing owner.
        assertSame(otherFrame, select(new FakeWindow[] {hiddenEditor, otherFrame}, childDialog, new FakeWindow[] {
            otherFrame, childDialog
        }));

        // 3. Active showing window stops before a non-showing owner (e.g. Swing SharedOwnerFrame).
        assertSame(orphanedDialog, select(new FakeWindow[] {hiddenEditor}, orphanedDialog, new FakeWindow[] {
            hiddenOwner, orphanedDialog
        }));

        // 4. Showing active window from windows array when KeyboardFocusManager active is null.
        assertSame(
                otherFrame,
                select(new FakeWindow[] {hiddenEditor}, null, new FakeWindow[] {floatingWindow, childDialog}));

        // 5. Any showing frame when nothing is active.
        final FakeWindow inactiveFrame = new FakeWindow("Main Frame", true, false, true, null);
        assertSame(
                inactiveFrame,
                select(new FakeWindow[] {hiddenEditor}, null, new FakeWindow[] {floatingWindow, inactiveFrame}));

        // 6. Last showing window when no frames are showing.
        final FakeWindow olderWindow = new FakeWindow("Older", true, false, false, null);
        assertSame(floatingWindow, select(new FakeWindow[0], null, new FakeWindow[] {olderWindow, floatingWindow}));

        // 7. Null when no showing windows exist.
        assertNull(select(new FakeWindow[] {hiddenEditor}, hiddenEditor, new FakeWindow[] {hiddenEditor}));
    }

    private static FakeWindow select(
            final FakeWindow[] frames, final FakeWindow activeWindow, final FakeWindow[] windows) {
        return TurboismWindowFactory.selectEditorOwner(
                frames,
                activeWindow,
                windows,
                FakeWindow::showing,
                FakeWindow::active,
                FakeWindow::frame,
                FakeWindow::title,
                FakeWindow::owner);
    }

    @Test
    void modalDialogWithNullOwnerResolvesShowingEditorFrame() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "requires a non-headless display");
        final JFrame[] editor = new JFrame[1];
        final JDialog[] modal = new JDialog[1];
        final JDialog[] modeless = new JDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                editor[0] = new JFrame("Live2D Cubism Editor - owner resolution test");
                editor[0].setSize(200, 120);
                editor[0].setVisible(true);
                assertSame(editor[0], TurboismWindowFactory.editorOwner());
                modal[0] = TurboismWindowFactory.dialog(null, "Modal Child", true);
                modeless[0] = TurboismWindowFactory.dialog(null, "Modeless Top", false);
                assertSame(editor[0], modal[0].getOwner());
                assertNotSame(editor[0], modeless[0].getOwner());
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (modal[0] != null) modal[0].dispose();
                if (modeless[0] != null) modeless[0].dispose();
                if (editor[0] != null) editor[0].dispose();
            });
        }
    }

    @Test
    void modalExclusionAppliesApplicationExcludeToDialogsAndFrames() throws Exception {
        TurboismWindowFactory.applyModalExclusion(null, true);
        assumeFalse(GraphicsEnvironment.isHeadless(), "requires a non-headless display");
        final JDialog[] excludedDialog = new JDialog[1];
        final JDialog[] defaultDialog = new JDialog[1];
        final JFrame[] excludedFrame = new JFrame[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                excludedDialog[0] = TurboismWindowFactory.dialog(null, "Excluded Tool", false, true);
                defaultDialog[0] = TurboismWindowFactory.dialog(null, "Default Tool", false);
                excludedFrame[0] = TurboismWindowFactory.frame("Excluded Frame", true);
                assertEquals(Dialog.ModalExclusionType.APPLICATION_EXCLUDE, excludedDialog[0].getModalExclusionType());
                assertEquals(Dialog.ModalExclusionType.NO_EXCLUDE, defaultDialog[0].getModalExclusionType());
                assertEquals(Dialog.ModalExclusionType.APPLICATION_EXCLUDE, excludedFrame[0].getModalExclusionType());
                TurboismWindowFactory.applyModalExclusion(excludedDialog[0], false);
                assertEquals(Dialog.ModalExclusionType.NO_EXCLUDE, excludedDialog[0].getModalExclusionType());
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (excludedDialog[0] != null) excludedDialog[0].dispose();
                if (defaultDialog[0] != null) defaultDialog[0].dispose();
                if (excludedFrame[0] != null) excludedFrame[0].dispose();
            });
        }
    }
}
