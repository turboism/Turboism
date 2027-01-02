package dev.turboism.adapter.cubism.workspace;

import static dev.turboism.adapter.cubism.workspace.RecentPreviewHostFixture.panelChain;
import static dev.turboism.adapter.cubism.workspace.RecentPreviewHostFixture.panelResolver;
import static dev.turboism.adapter.cubism.workspace.RecentPreviewHostFixture.projectChain;
import static dev.turboism.adapter.cubism.workspace.RecentPreviewHostFixture.projectResolver;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.workspace.RecentPreviewHostFixture.PanelHost;
import dev.turboism.adapter.cubism.workspace.RecentPreviewHostFixture.ProjectHost;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureRequest;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureResult;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureTargetUnavailableException;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

@SwingUiTest
class ScreenshotCaptureHostOperationsTest {

    @Test
    void detectsTheCanvasPageInsideTheViewportChrome() {
        final BufferedImage source = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
        fill(source, new Color(30, 30, 30));
        for (int y = 0; y < 20; y++) {
            for (int x = 0; x < 400; x++) {
                source.setRGB(x, y, new Color(45, 45, 45).getRGB());
            }
        }
        for (int y = 5; y < 15; y++) {
            for (int x = 10; x < 15; x++) {
                source.setRGB(x, y, 0xFFFFFFFF);
            }
        }
        for (int y = 30; y < 270; y++) {
            for (int x = 60; x < 260; x++) {
                source.setRGB(x, y, ((x + y) & 1) == 0 ? 0xFFFFFFFF : 0xFFF7F7F7);
            }
        }
        // A model column spanning the full page height must not split the detected page.
        for (int y = 30; y < 270; y++) {
            for (int x = 140; x < 190; x++) {
                source.setRGB(x, y, new Color(180, 120, 80).getRGB());
            }
        }

        assertEquals(new Rectangle(60, 30, 200, 240), PreviewCaptureHostOperations.detectPageBounds(source));
    }

    @Test
    void cropsToTheDetectedCanvasPageBounds() {
        final BufferedImage source = new BufferedImage(400, 300, BufferedImage.TYPE_INT_ARGB);
        fill(source, new Color(30, 30, 30));
        for (int y = 40; y < 240; y++) {
            for (int x = 80; x < 280; x++) {
                source.setRGB(x, y, 0xFFFFFFFF);
            }
        }
        final Rectangle detected = PreviewCaptureHostOperations.detectPageBounds(source);

        final BufferedImage cropped = PreviewCaptureHostOperations.cropToImageBounds(source, detected);

        assertNotNull(cropped);
        assertEquals(200, cropped.getWidth());
        assertEquals(200, cropped.getHeight());
        assertEquals(0xFFFFFFFF, cropped.getRGB(0, 0));
        assertEquals(0xFFFFFFFF, cropped.getRGB(199, 199));
    }

    @Test
    void rejectsAViewportWithNoCanvasPage() {
        final BufferedImage source = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
        fill(source, new Color(30, 30, 30));
        assertNull(PreviewCaptureHostOperations.detectPageBounds(source));
    }

    @Test
    void portsLegacyCroppingAndBoundedScaling() {
        BufferedImage source = new BufferedImage(400, 200, BufferedImage.TYPE_INT_ARGB);
        BufferedImage cropped = PreviewCaptureHostOperations.cropMargins(source);
        BufferedImage scaled = PreviewCaptureHostOperations.scale(cropped, 150, 150);

        assertEquals(380, cropped.getWidth());
        assertEquals(190, cropped.getHeight());
        assertEquals(150, scaled.getWidth());
        assertEquals(75, scaled.getHeight());

        // Never upscales beyond the request.
        BufferedImage small = new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB);
        assertTrue(PreviewCaptureHostOperations.scale(small, 150, 150) == small);
    }

    @Test
    void detectsSolidBuffersFromUniformOrNearUniformContent() {
        final BufferedImage uniform = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        fill(uniform, new Color(20, 20, 20));
        assertTrue(PreviewCaptureHostOperations.isSolidContent(uniform));

        final BufferedImage nearUniform = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        fill(nearUniform, new Color(100, 100, 100));
        nearUniform.setRGB(0, 0, new Color(101, 100, 100).getRGB());
        assertTrue(
                PreviewCaptureHostOperations.isSolidContent(nearUniform),
                "two near-identical colors inside the luminance variance must stay solid");
    }

    @Test
    void treatsNullEmptyAndTransparentImagesAsSolid() {
        assertTrue(PreviewCaptureHostOperations.isSolidContent(null));
        final BufferedImage zeroSized = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB) {
            @Override
            public int getWidth() {
                return 0;
            }

            @Override
            public int getHeight() {
                return 0;
            }
        };
        assertTrue(PreviewCaptureHostOperations.isSolidContent(zeroSized));
        final BufferedImage transparent = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        assertTrue(PreviewCaptureHostOperations.isSolidContent(transparent));
    }

    @Test
    void keepsStructuredContentAsValid() {
        final BufferedImage checker = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < checker.getHeight(); y++) {
            for (int x = 0; x < checker.getWidth(); x++) {
                checker.setRGB(x, y, ((x + y) & 1) == 0 ? 0xFF000000 : 0xFFFFFFFF);
            }
        }
        assertFalse(
                PreviewCaptureHostOperations.isSolidContent(checker),
                "a black/white checkerboard has a large luminance spread");

        final BufferedImage split = new BufferedImage(400, 400, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < split.getHeight(); y++) {
            for (int x = 0; x < split.getWidth(); x++) {
                split.setRGB(x, y, x < 200 ? 0xFF000000 : 0xFFFF8040);
            }
        }
        assertFalse(
                PreviewCaptureHostOperations.isSolidContent(split),
                "dense grid sampling must see both halves of a split image");
    }

    private static void fill(final BufferedImage image, final Color color) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                image.setRGB(x, y, color.getRGB());
            }
        }
    }

    @Test
    void scoresGlCanvasLikeAndDarkComponentsOverPlainSurfaces() {
        final JPanel plain = new ShowingPanel("plain", 400, 300, null);
        final JPanel dark = new ShowingPanel("mainCanvas", 400, 300, new Color(20, 20, 20));
        final JPanel gl = new ShowingPanel("GLJPanel", 800, 600, new Color(20, 20, 20));

        // findBestCaptureComponent requires isShowing(); a wrapper makes the fixture honest.
        final ShowingWrapper wrapper = new ShowingWrapper(plain, dark, gl);
        assertEquals(
                gl,
                PreviewCaptureHostOperations.findBestCaptureComponent(wrapper),
                "the GL-like dark canvas must outscore plain surfaces");
        assertEquals(
                dark,
                PreviewCaptureHostOperations.findBestCaptureComponent(new ShowingWrapper(plain, dark)),
                "a named canvas must outscore a plain surface");
    }

    @Test
    void selectsTheLargestVisibleNonDialogWindow() {
        assertNull(PreviewCaptureHostOperations.selectCaptureWindow(new Window[0]));
    }

    @Test
    void targetGuardRejectsIdsThatAreNotTheCurrentProject() throws Exception {
        final Path current = Files.createTempFile("recent-preview-capture", ".cmo3");
        final ClassLoader loader = getClass().getClassLoader();
        final VerifiedRecentFileListHostOperations files = new VerifiedRecentFileListHostOperations(
                projectResolver("5.2.03", loader), panelResolver("5.2.03", loader));
        ProjectHost.setRoot(projectChain(current));
        PanelHost.setRoot(panelChain(RecentPreviewHostFixture.recentMenu()));
        files.list();

        final List<String> diagnostics = new ArrayList<>();
        final PreviewCaptureHostOperations capture = new PreviewCaptureHostOperations(
                panelResolver("5.2.03", loader), files, noopSuppression(), diagnostics::add);
        final RecentFileId other = new RecentFileId("0".repeat(64));
        final java.util.concurrent.CompletionException failure = assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> capture.capture(new ScreenshotCaptureRequest(other, 150, 150))
                        .toCompletableFuture()
                        .join());
        assertTrue(failure.getCause() instanceof ScreenshotCaptureTargetUnavailableException);
        assertTrue(diagnostics.stream().noneMatch(value -> value.contains("capture:failed")));
    }

    @Test
    void targetGuardAdmitsLastActiveDocumentWhenViewFocusIsLost() throws Exception {
        final Path current = Files.createTempFile("recent-preview-unfocused", ".cmo3");
        final ClassLoader loader = getClass().getClassLoader();
        final VerifiedRecentFileListHostOperations files = new VerifiedRecentFileListHostOperations(
                projectResolver("5.2.03", loader), panelResolver("5.2.03", loader));
        // 5.2 hosts clear the current document while focus sits on the frame
        // chrome; the guard must still resolve that document through the
        // verified view-context history instead of rejecting the capture.
        ProjectHost.setRoot(projectChain(current, false));
        PanelHost.setRoot(panelChain(RecentPreviewHostFixture.recentMenu()));
        files.list();

        final List<String> diagnostics = new ArrayList<>();
        final PreviewCaptureHostOperations capture = new PreviewCaptureHostOperations(
                panelResolver("5.2.03", loader), files, noopSuppression(), diagnostics::add);
        final java.util.concurrent.CompletionException failure = assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> capture.capture(
                                new ScreenshotCaptureRequest(files.list().get(0).id(), 150, 150))
                        .toCompletableFuture()
                        .join());
        assertFalse(
                failure.getCause() instanceof ScreenshotCaptureTargetUnavailableException,
                "the focus-independent fallback must satisfy the target guard");
        assertTrue(
                diagnostics.stream().noneMatch(value -> value.contains("target-guard")),
                "the guard must not report a null current document under the fallback");
    }

    @Test
    void targetGuardStillRejectsOtherIdsWhenViewFocusIsLost() throws Exception {
        final Path current = Files.createTempFile("recent-preview-unfocused", ".cmo3");
        final ClassLoader loader = getClass().getClassLoader();
        final VerifiedRecentFileListHostOperations files = new VerifiedRecentFileListHostOperations(
                projectResolver("5.2.03", loader), panelResolver("5.2.03", loader));
        ProjectHost.setRoot(projectChain(current, false));
        PanelHost.setRoot(panelChain(RecentPreviewHostFixture.recentMenu()));
        files.list();

        final PreviewCaptureHostOperations capture = new PreviewCaptureHostOperations(
                panelResolver("5.2.03", loader), files, noopSuppression(), ignored -> {});
        final java.util.concurrent.CompletionException failure = assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> capture.capture(new ScreenshotCaptureRequest(new RecentFileId("0".repeat(64)), 150, 150))
                        .toCompletableFuture()
                        .join());
        assertTrue(
                failure.getCause() instanceof ScreenshotCaptureTargetUnavailableException,
                "the fallback must never widen the guard to a different document");
    }

    @Test
    void targetGuardFailsClosedWhenHistoryIsEmpty() throws Exception {
        final ClassLoader loader = getClass().getClassLoader();
        final VerifiedRecentFileListHostOperations files = new VerifiedRecentFileListHostOperations(
                projectResolver("5.2.03", loader), panelResolver("5.2.03", loader));
        ProjectHost.setRoot(RecentPreviewHostFixture.emptyProjectChain());
        PanelHost.setRoot(panelChain(RecentPreviewHostFixture.recentMenu()));
        files.list();

        final List<String> diagnostics = new ArrayList<>();
        final PreviewCaptureHostOperations capture = new PreviewCaptureHostOperations(
                panelResolver("5.2.03", loader), files, noopSuppression(), diagnostics::add);
        final java.util.concurrent.CompletionException failure = assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> capture.capture(new ScreenshotCaptureRequest(new RecentFileId("0".repeat(64)), 150, 150))
                        .toCompletableFuture()
                        .join());
        assertTrue(failure.getCause() instanceof ScreenshotCaptureTargetUnavailableException);
        assertTrue(
                diagnostics.stream().anyMatch(value -> value.contains("current-null=true")),
                "an empty history must keep the fail-closed null-current rejection");
    }

    @Test
    void throwingDiagnosticSinkCannotPreventFailureCompletion() throws Exception {
        final Path current = Files.createTempFile("recent-preview-capture", ".cmo3");
        final ClassLoader loader = getClass().getClassLoader();
        final VerifiedRecentFileListHostOperations files = new VerifiedRecentFileListHostOperations(
                projectResolver("5.2.03", loader), panelResolver("5.2.03", loader));
        ProjectHost.setRoot(projectChain(current));
        PanelHost.setRoot(panelChain(RecentPreviewHostFixture.recentMenu()));
        files.list();

        final PreviewCaptureHostOperations capture =
                new PreviewCaptureHostOperations(panelResolver("5.2.03", loader), files, noopSuppression(), ignored -> {
                    throw new IllegalStateException("diagnostic unavailable");
                });
        final RecentFileId other = new RecentFileId("0".repeat(64));
        final var future =
                capture.capture(new ScreenshotCaptureRequest(other, 150, 150)).toCompletableFuture();

        assertThrows(java.util.concurrent.ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
        assertTrue(future.isCompletedExceptionally());
    }

    @Test
    void capturesCurrentProjectWithDebounceAndPopupSuppression() throws Exception {
        assumeDirectCaptureDisplay();

        final Path current = Files.createTempFile("recent-preview-capture", ".cmo3");
        final ClassLoader loader = getClass().getClassLoader();
        final VerifiedRecentFileListHostOperations files = new VerifiedRecentFileListHostOperations(
                projectResolver("5.2.03", loader), panelResolver("5.2.03", loader));
        ProjectHost.setRoot(projectChain(current));
        PanelHost.setRoot(panelChain(RecentPreviewHostFixture.recentMenu()));
        files.list();

        final AtomicInteger hides = new AtomicInteger();
        final AtomicInteger restores = new AtomicInteger();
        final PreviewCaptureHostOperations.PopupSuppression suppression =
                new PreviewCaptureHostOperations.PopupSuppression() {
                    @Override
                    public void hide() {
                        hides.incrementAndGet();
                    }

                    @Override
                    public void restore() {
                        restores.incrementAndGet();
                    }
                };
        final PreviewCaptureHostOperations capture =
                new PreviewCaptureHostOperations(panelResolver("5.2.03", loader), files, suppression);

        final Window host = new Window(null);
        try {
            SwingUtilities.invokeAndWait(() -> {
                host.add(new ShowingPanel("mainCanvas", 800, 600, new Color(20, 20, 20)));
                host.setSize(900, 700);
                host.setVisible(true);
            });
            dev.turboism.test.ui.SwingSync.awaitWindowOpened(host, dev.turboism.test.ui.SwingSync.DEFAULT_TIMEOUT);
            final ScreenshotCaptureRequest request =
                    new ScreenshotCaptureRequest(files.list().get(0).id(), 150, 150);
            final ScreenshotCaptureResult first =
                    capture.capture(request).toCompletableFuture().get(15, TimeUnit.SECONDS);
            assertEquals(request.id(), first.id());
            assertTrue(first.image().width() <= 150 && first.image().height() <= 150);
            assertEquals(1, hides.get(), "the actual capture suppresses its popup");
            assertEquals(1, restores.get(), "the actual capture restores its popup");

            // Debounce: an immediate repeat for the same id reuses the cached result.
            final ScreenshotCaptureResult second =
                    capture.capture(request).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(first.image(), second.image());
            final BufferedImage decoded =
                    ImageIO.read(new ByteArrayInputStream(first.image().png()));
            assertNotNull(decoded);

            assertEquals(1, hides.get(), "a cached response must not suppress the popup again");
            assertEquals(1, restores.get(), "a cached response must not restore an unsuppressed popup");
        } finally {
            SwingUtilities.invokeAndWait(host::dispose);
        }
    }

    /**
     * Skips the case unless the desktop can back the {@link java.awt.Robot} screen tier.
     *
     * <p>The on-screen tier needs a visible X11 desktop. Under Wayland its capture blocks inside
     * {@code sun.awt.screencast.ScreencastHelper} while the screen-share portal is unanswered: the
     * capture future times out, the EDT stays blocked, and the cleanup {@code invokeAndWait} hangs
     * the whole suite instead of failing it. The real-host rerun owns that evidence.</p>
     */
    private static void assumeDirectCaptureDisplay() {
        Assumptions.assumeFalse(
                GraphicsEnvironment.isHeadless(),
                "direct capture requires a visible AWT window; covered by the real-host rerun");
        final String sessionType = System.getenv("XDG_SESSION_TYPE");
        Assumptions.assumeFalse(
                sessionType != null && sessionType.strip().equalsIgnoreCase("wayland"),
                "direct capture needs the X11 Robot screen tier; a Wayland session blocks on the"
                        + " screen-share portal");
        final String waylandDisplay = System.getenv("WAYLAND_DISPLAY");
        Assumptions.assumeFalse(
                waylandDisplay != null && !waylandDisplay.isBlank(),
                "direct capture needs the X11 Robot screen tier; a Wayland session blocks on the"
                        + " screen-share portal");
    }

    private static PreviewCaptureHostOperations.PopupSuppression noopSuppression() {
        return new PreviewCaptureHostOperations.PopupSuppression() {
            @Override
            public void hide() {}

            @Override
            public void restore() {}
        };
    }

    private static final class ShowingWrapper extends Container {
        private final Component[] children;

        private ShowingWrapper(final Component... children) {
            this.children = children;
            setSize(1000, 800);
        }

        @Override
        public boolean isShowing() {
            return true;
        }

        @Override
        public Component[] getComponents() {
            return children;
        }
    }

    private static final class ShowingPanel extends JPanel {
        private ShowingPanel(final String name, final int width, final int height, final Color background) {
            setName(name);
            setSize(width, height);
            setBackground(background);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }
}
