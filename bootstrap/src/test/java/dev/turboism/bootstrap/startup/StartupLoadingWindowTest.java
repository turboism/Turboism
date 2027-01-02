package dev.turboism.bootstrap.startup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.test.ui.SwingSync;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.AWTEvent;
import java.awt.Canvas;
import java.awt.Color;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import javax.accessibility.AccessibleContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Run under a desktop or xvfb-run to exercise real AWT dispatch and disposal. */
@SwingUiTest
class StartupLoadingWindowTest {
    private static final int INITIAL_PLACEMENT_MINIMUM_WIDTH = 1;

    @BeforeEach
    void requireDisplay() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(() -> {
            for (final Window window : Window.getWindows()) {
                if (window.isDisplayable() && "turboism-startup-loading".equals(window.getName())) {
                    window.dispose();
                }
            }
        });
    }

    @Test
    void successfulStartupDisposesTheNonModalWindow() throws Exception {
        try (StartupLoadingWindow loading = StartupLoadingWindow.openWithLocale("Wake up, samurai.", Locale.ENGLISH)) {
            final Dialog window = awaitWindow();
            EventQueue.invokeAndWait(() -> {
                assertTrue(window.isUndecorated());
                assertFalse(window.isModal());
                assertFalse(window.getFocusableWindowState());
                if (window.isAlwaysOnTopSupported()) assertTrue(window.isAlwaysOnTop());
            });
            loading.phase(StartupLoadingWindow.Phase.PLUGINS);
            awaitDescription(window, "Loading plugins");
        }
        assertNoWindow();
    }

    /**
     * Every shipped language renders its own wording: Japanese, Korean and Traditional Chinese
     * operators previously read the Simplified Chinese or English progress text.
     */
    @Test
    void progressTextFollowsTheWindowLocale() throws Exception {
        final List<Map.Entry<Locale, String>> expected = List.of(
                Map.entry(Locale.forLanguageTag("ja"), "プラグインを読み込んでいます…"),
                Map.entry(Locale.forLanguageTag("ko"), "플러그인을 불러오는 중…"),
                Map.entry(Locale.forLanguageTag("zh-Hans"), "正在加载插件…"),
                Map.entry(Locale.forLanguageTag("zh-Hant"), "正在載入外掛…"));
        for (final Map.Entry<Locale, String> entry : expected) {
            try (StartupLoadingWindow loading =
                    StartupLoadingWindow.openWithLocale("Wake up, samurai.", entry.getKey())) {
                final Dialog window = awaitWindow();
                loading.phase(StartupLoadingWindow.Phase.PLUGINS);
                awaitDescription(window, entry.getValue());
            }
            assertNoWindow();
        }
    }

    @Test
    void phaseTransitionsRepaintCanvasWithoutBackgroundPolling() throws Exception {
        try (StartupLoadingWindow loading = StartupLoadingWindow.open()) {
            final Dialog window = awaitWindow();
            final AtomicReference<Canvas> found = new AtomicReference<>();
            EventQueue.invokeAndWait(() -> found.set((Canvas) window.getComponents()[0]));
            final Canvas canvas = found.get();
            // Let initial open paint and WM configure settle before asserting zero idle repaints.
            SwingSync.awaitInitialPaintSettled(window, canvas, SwingSync.DEFAULT_TIMEOUT);
            assertNoIdlePaints(canvas, 300L, "Idle startup window must not schedule background timer repaints");

            final CountDownLatch phasePaint = new CountDownLatch(1);
            final AWTEventListener listener = event -> {
                if (event.getSource() == canvas) phasePaint.countDown();
            };
            Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.PAINT_EVENT_MASK);
            try {
                loading.phase(StartupLoadingWindow.Phase.PLUGINS);
                assertTrue(
                        phasePaint.await(5, TimeUnit.SECONDS),
                        "Phase transition must repaint the startup loading canvas");
            } finally {
                Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
            }
        }
        assertNoWindow();
    }

    @Test
    void hostDetectionTimeoutRemainsVisibleUntilDismissed() throws Exception {
        try (StartupLoadingWindow loading = StartupLoadingWindow.openWithLocale("Wake up, samurai.", Locale.ENGLISH)) {
            final Dialog window = awaitWindow();
            loading.phase(StartupLoadingWindow.Phase.TIMED_OUT);
            loading.phase(StartupLoadingWindow.Phase.INITIALIZING);
            awaitDescription(window, "Startup wait timed out");
            EventQueue.invokeAndWait(() -> assertTrue(window.isShowing()));
        }
        assertNoWindow();
    }

    @Test
    void failureStopsProgressAndUserCanDismissWithoutStoppingBootstrap() throws Exception {
        try (StartupLoadingWindow loading = StartupLoadingWindow.openWithLocale("Wake up, samurai.", Locale.ENGLISH)) {
            final Dialog window = awaitWindow();
            loading.phase(StartupLoadingWindow.Phase.FAILED);
            loading.phase(StartupLoadingWindow.Phase.PLUGINS);
            awaitDescription(window, "failed to load");
            EventQueue.invokeAndWait(() -> window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING)));
            loading.phase(StartupLoadingWindow.Phase.INTERFACE);
            assertNoWindow();
        }
    }

    @Test
    void completionBeforeTheEdtCanShowTheWindowDoesNotResurrectIt() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        EventQueue.invokeLater(() -> {
            entered.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            try (StartupLoadingWindow loading = StartupLoadingWindow.open()) {
                loading.phase(StartupLoadingWindow.Phase.INTERFACE);
            }
        } finally {
            release.countDown();
        }
        assertNoWindow();
    }

    @Test
    void progressPhasesKeepTheWindowSizeStable() throws Exception {
        try (StartupLoadingWindow loading = StartupLoadingWindow.open()) {
            final Dialog window = awaitWindow();
            final AtomicReference<Dimension> initial = new AtomicReference<>();
            EventQueue.invokeAndWait(() -> initial.set(window.getSize()));
            // The motto is drawn at random on every launch, so this loop is the regression guard
            // for a short motto: the window must be sized for every progress message up front
            // instead of jumping wider when the first phase replaces the motto.
            for (final StartupLoadingWindow.Phase phase : List.of(
                    StartupLoadingWindow.Phase.INITIALIZING,
                    StartupLoadingWindow.Phase.PLUGINS,
                    StartupLoadingWindow.Phase.INTERFACE)) {
                loading.phase(phase);
                SwingSync.flushEdt();
                SwingSync.awaitWindowManagerRoundTrip();
                final AtomicReference<Dimension> current = new AtomicReference<>();
                EventQueue.invokeAndWait(() -> current.set(window.getSize()));
                assertEquals(initial.get(), current.get(), "Progress phases must not resize the loading window");
            }
        }
        assertNoWindow();
    }

    /**
     * A short motto must not leave the window narrower than the widest progress message: the
     * window is sized for every phase up front, so the first phase switch cannot resize it.
     */
    @Test
    void shortestMottoStillFitsEveryProgressMessageWithoutResizing() throws Exception {
        try (StartupLoadingWindow loading = StartupLoadingWindow.openWithMotto("x")) {
            final Dialog window = awaitWindow();
            final AtomicReference<Dimension> initial = new AtomicReference<>();
            EventQueue.invokeAndWait(() -> initial.set(window.getSize()));
            for (final StartupLoadingWindow.Phase phase : List.of(
                    StartupLoadingWindow.Phase.INITIALIZING,
                    StartupLoadingWindow.Phase.PLUGINS,
                    StartupLoadingWindow.Phase.INTERFACE)) {
                loading.phase(phase);
                SwingSync.flushEdt();
                SwingSync.awaitWindowManagerRoundTrip();
                final AtomicReference<Dimension> current = new AtomicReference<>();
                EventQueue.invokeAndWait(() -> current.set(window.getSize()));
                assertEquals(initial.get(), current.get(), "A short motto must not resize the window later");
            }
        }
        assertNoWindow();
    }

    @Test
    void koreanMottoRendersAndKeepsWindowSizeStableAcrossPhases() throws Exception {
        try (StartupLoadingWindow loading = StartupLoadingWindow.openWithMotto("직면하라, 그리고 창조하라.")) {
            final Dialog window = awaitWindow();
            final AtomicReference<Dimension> initial = new AtomicReference<>();
            final AtomicReference<Canvas> found = new AtomicReference<>();
            EventQueue.invokeAndWait(() -> {
                initial.set(window.getSize());
                found.set((Canvas) window.getComponents()[0]);
            });
            SwingSync.awaitInitialPaintSettled(window, found.get(), SwingSync.DEFAULT_TIMEOUT);
            EventQueue.invokeAndWait(() -> initial.set(window.getSize()));
            final BufferedImage rendered = paint(found.get());
            final int progressTop = StartupLoadingWindow.progressStripTop(rendered.getHeight());
            int subtitlePixels = 0;
            for (int y = rendered.getHeight() / 3; y < progressTop; y++) {
                for (int x = 20; x < rendered.getWidth() - 20; x++) {
                    if (rendered.getRGB(x, y) != Color.WHITE.getRGB()) {
                        subtitlePixels++;
                    }
                }
            }
            assertTrue(subtitlePixels > 0, "Korean subtitle must render visible pixels");
            for (final StartupLoadingWindow.Phase phase : List.of(
                    StartupLoadingWindow.Phase.INITIALIZING,
                    StartupLoadingWindow.Phase.PLUGINS,
                    StartupLoadingWindow.Phase.INTERFACE)) {
                loading.phase(phase);
                SwingSync.flushEdt();
                SwingSync.awaitWindowManagerRoundTrip();
                final AtomicReference<Dimension> current = new AtomicReference<>();
                EventQueue.invokeAndWait(() -> current.set(window.getSize()));
                assertEquals(initial.get(), current.get(), "Phase switches must not resize a Korean motto window");
            }
        }
        assertNoWindow();
    }

    @Test
    void terminalMessageKeepsTheWindowCentered() throws Exception {
        try (StartupLoadingWindow loading = StartupLoadingWindow.openWithLocale("Wake up, samurai.", Locale.ENGLISH)) {
            final Dialog window = awaitWindow();
            // Placement is a request to the window server and may land after the map, so sample the
            // window only once it reports the centred bounds the constructor asks for.
            final Rectangle before = awaitCentered(window, INITIAL_PLACEMENT_MINIMUM_WIDTH);
            loading.phase(StartupLoadingWindow.Phase.FAILED);
            awaitDescription(window, "failed to load");
            final Rectangle after = awaitCentered(window, before.width);
            assertEquals(
                    before.getCenterX(), after.getCenterX(), 1.0, "A terminal message must keep the window centered");
        }
        assertNoWindow();
    }

    @Test
    void phaseTransitionsAdvanceStaticProgressBarWithoutIdleRepaints() throws Exception {
        try (StartupLoadingWindow loading =
                StartupLoadingWindow.openWith("Until blossoms fill every branch", "0.70.14", "stable")) {
            final Dialog window = awaitWindow();
            final AtomicReference<Canvas> found = new AtomicReference<>();
            EventQueue.invokeAndWait(() -> found.set((Canvas) window.getComponents()[0]));
            final Canvas canvas = found.get();
            SwingSync.awaitInitialPaintSettled(window, canvas, SwingSync.DEFAULT_TIMEOUT);
            assertNoIdlePaints(canvas, 300L, "The startup window must not repaint periodically while idle");

            final BufferedImage first = paint(canvas);
            loading.phase(StartupLoadingWindow.Phase.INTERFACE);
            awaitDescription(window, "Preparing the interface");
            final BufferedImage second = paint(canvas);
            assertTrue(
                    first.getWidth() == second.getWidth() && first.getHeight() == second.getHeight(),
                    "Both samples must cover the same window area");
            final int progressTop = StartupLoadingWindow.progressStripTop(first.getHeight());
            int progressChanges = 0;
            for (int y = progressTop; y < first.getHeight(); y++) {
                for (int x = 0; x < first.getWidth(); x++) {
                    if (first.getRGB(x, y) != second.getRGB(x, y)) {
                        progressChanges++;
                    }
                }
            }
            assertTrue(progressChanges > 0, "The static progress bar must advance when phase changes");
        }
        assertNoWindow();
    }

    @Test
    void betaAndStableChannelsResolveDistinctPalettesAndRenderVisibly() throws Exception {
        assertEquals(
                StartupLoadingWindow.ChannelStyle.STABLE,
                StartupLoadingWindow.ChannelStyle.resolve("stable", "0.70.14"));
        assertEquals(
                StartupLoadingWindow.ChannelStyle.BETA,
                StartupLoadingWindow.ChannelStyle.resolve("beta", "0.70.14-beta.1"));
        assertEquals(
                StartupLoadingWindow.ChannelStyle.BETA,
                StartupLoadingWindow.ChannelStyle.resolve("", "0.70.14-beta.2"));

        final BufferedImage stableImage;
        try (StartupLoadingWindow stable = StartupLoadingWindow.openWith("For you, a bouquet", "0.70.14", "stable")) {
            final Dialog window = awaitWindow();
            final AtomicReference<Canvas> found = new AtomicReference<>();
            EventQueue.invokeAndWait(() -> found.set((Canvas) window.getComponents()[0]));
            SwingSync.awaitInitialPaintSettled(window, found.get(), SwingSync.DEFAULT_TIMEOUT);
            stableImage = paint(found.get());
        }
        assertNoWindow();

        final BufferedImage betaImage;
        try (StartupLoadingWindow beta =
                StartupLoadingWindow.openWith("For you, a bouquet", "0.70.14-beta.1", "beta")) {
            final Dialog window = awaitWindow();
            final AtomicReference<Canvas> found = new AtomicReference<>();
            EventQueue.invokeAndWait(() -> found.set((Canvas) window.getComponents()[0]));
            SwingSync.awaitInitialPaintSettled(window, found.get(), SwingSync.DEFAULT_TIMEOUT);
            betaImage = paint(found.get());
        }
        assertNoWindow();

        int diffPixels = 0;
        final int w = Math.min(stableImage.getWidth(), betaImage.getWidth());
        final int h = Math.min(stableImage.getHeight(), betaImage.getHeight());
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (stableImage.getRGB(x, y) != betaImage.getRGB(x, y)) diffPixels++;
            }
        }
        assertTrue(diffPixels > 0, "Stable and Beta windows must render distinct visual palettes and labels");
    }

    @Test
    void localBuildResolvesCrimsonLocalStyleAndRendersDistinctlyFromStable() throws Exception {
        assertEquals(
                StartupLoadingWindow.ChannelStyle.LOCAL,
                StartupLoadingWindow.ChannelStyle.resolve("stable", "0.70.16", "local"));
        assertEquals(
                StartupLoadingWindow.ChannelStyle.LOCAL, StartupLoadingWindow.ChannelStyle.resolve("local", "0.70.16"));
        assertEquals(
                StartupLoadingWindow.ChannelStyle.LOCAL,
                StartupLoadingWindow.ChannelStyle.resolve("beta", "0.70.16-beta.local"));
        assertEquals(
                StartupLoadingWindow.ChannelStyle.LOCAL,
                StartupLoadingWindow.ChannelStyle.resolve("", "0.70.16-SNAPSHOT"));
        assertEquals("LOCAL", StartupLoadingWindow.ChannelStyle.LOCAL.label);
        assertTrue(
                StartupLoadingWindow.ChannelStyle.LOCAL.channelForeground.getRed()
                                > StartupLoadingWindow.ChannelStyle.LOCAL.channelForeground.getGreen()
                        && StartupLoadingWindow.ChannelStyle.LOCAL.channelForeground.getRed()
                                > StartupLoadingWindow.ChannelStyle.LOCAL.channelForeground.getBlue(),
                "Local channel foreground must be crimson red");

        final BufferedImage stableImage;
        try (StartupLoadingWindow stable = StartupLoadingWindow.openWith("For you, a bouquet", "0.70.16", "stable")) {
            final Dialog window = awaitWindow();
            final AtomicReference<Canvas> found = new AtomicReference<>();
            EventQueue.invokeAndWait(() -> found.set((Canvas) window.getComponents()[0]));
            SwingSync.awaitInitialPaintSettled(window, found.get(), SwingSync.DEFAULT_TIMEOUT);
            stableImage = paint(found.get());
        }
        assertNoWindow();

        final BufferedImage localImage;
        try (StartupLoadingWindow local = StartupLoadingWindow.openWith("For you, a bouquet", "0.70.16", "local")) {
            final Dialog window = awaitWindow();
            final AtomicReference<Canvas> found = new AtomicReference<>();
            EventQueue.invokeAndWait(() -> found.set((Canvas) window.getComponents()[0]));
            SwingSync.awaitInitialPaintSettled(window, found.get(), SwingSync.DEFAULT_TIMEOUT);
            localImage = paint(found.get());
        }
        assertNoWindow();

        int diffPixels = 0;
        final int w = Math.min(stableImage.getWidth(), localImage.getWidth());
        final int h = Math.min(stableImage.getHeight(), localImage.getHeight());
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (stableImage.getRGB(x, y) != localImage.getRGB(x, y)) diffPixels++;
            }
        }
        assertTrue(diffPixels > 0, "Local and Stable windows must render distinct visual palettes and labels");
    }

    @Test
    void hiDpiTargetPaintsAtFullDeviceResolution() throws Exception {
        try (StartupLoadingWindow loading = StartupLoadingWindow.open()) {
            final Dialog window = awaitWindow();
            final AtomicReference<Canvas> found = new AtomicReference<>();
            EventQueue.invokeAndWait(() -> found.set((Canvas) window.getComponents()[0]));
            final Canvas canvas = found.get();
            SwingSync.awaitInitialPaintSettled(window, canvas, SwingSync.DEFAULT_TIMEOUT);
            final int scale = 2;
            final AtomicReference<BufferedImage> rendered = new AtomicReference<>();
            EventQueue.invokeAndWait(() -> {
                final int w = canvas.getWidth();
                final int h = canvas.getHeight();
                final BufferedImage image = new BufferedImage(w * scale, h * scale, BufferedImage.TYPE_INT_RGB);
                final Graphics2D graphics = image.createGraphics();
                try {
                    graphics.scale(scale, scale);
                    canvas.paint(graphics);
                } finally {
                    graphics.dispose();
                }
                rendered.set(image);
            });
            final BufferedImage image = rendered.get();
            assertEquals(canvas.getWidth() * scale, image.getWidth());
            assertEquals(canvas.getHeight() * scale, image.getHeight());
            final int splitRow = StartupLoadingWindow.progressStripTop(canvas.getHeight()) * scale;
            int progressPixels = 0;
            int textPixels = 0;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    if (image.getRGB(x, y) == Color.WHITE.getRGB()) continue;
                    if (y >= splitRow) {
                        progressPixels++;
                    } else {
                        textPixels++;
                    }
                }
            }
            assertTrue(progressPixels > 0, "The HiDPI buffer must contain the rendered progress bar");
            assertTrue(textPixels > 0, "The HiDPI buffer must contain the rendered text");
        }
        assertNoWindow();
    }

    @Test
    void systemFontFallbackNeverRunsOnEdtAndRefreshesWindowAsynchronously() throws Exception {
        final CountDownLatch scannedOffEdt = new CountDownLatch(1);
        final AtomicReference<Boolean> supplierRanOnEdt = new AtomicReference<>();
        final java.awt.Font latinOnly = new java.awt.Font(java.awt.Font.DIALOG, java.awt.Font.PLAIN, 14) {
            @Override
            public String getFamily(final Locale locale) {
                return java.awt.Font.DIALOG;
            }

            @Override
            public boolean canDisplay(final char ch) {
                return ch < 128;
            }

            @Override
            public boolean canDisplay(final int codePoint) {
                return codePoint < 128;
            }

            @Override
            public int canDisplayUpTo(final String text) {
                for (int i = 0; i < text.length(); ) {
                    final int cp = text.codePointAt(i);
                    if (cp >= 128) return i;
                    i += Character.charCount(cp);
                }
                return -1;
            }
        };
        final java.awt.Font customKorean = new java.awt.Font("CustomFallbackHangul", java.awt.Font.PLAIN, 14) {
            @Override
            public String getFamily(final Locale locale) {
                return "CustomFallbackHangul";
            }

            @Override
            public boolean canDisplay(final char ch) {
                return true;
            }

            @Override
            public boolean canDisplay(final int codePoint) {
                return true;
            }

            @Override
            public int canDisplayUpTo(final String text) {
                return -1;
            }
        };

        try (StartupLoadingWindow loading = StartupLoadingWindow.openForFontFallbackTest(
                "직면하라, 그리고 창조하라.",
                Locale.ENGLISH,
                latinOnly,
                (base, family) -> "CustomFallbackHangul".equals(family) ? customKorean : latinOnly,
                () -> {
                    supplierRanOnEdt.set(EventQueue.isDispatchThread());
                    scannedOffEdt.countDown();
                    return List.of("CustomFallbackHangul");
                })) {
            final Dialog window = awaitWindow();
            assertTrue(
                    scannedOffEdt.await(5, TimeUnit.SECONDS),
                    "System font fallback must run asynchronously when curated fonts miss");
            assertEquals(
                    Boolean.FALSE,
                    supplierRanOnEdt.get(),
                    "System font family enumeration must never execute on the AWT EDT");
            // Drain the EDT so the EventQueue.invokeLater refresh callback completes cleanly.
            EventQueue.invokeAndWait(() -> assertTrue(window.isShowing()));
        }
        assertNoWindow();
    }

    private static BufferedImage paint(final Canvas canvas) throws Exception {
        final AtomicReference<BufferedImage> rendered = new AtomicReference<>();
        EventQueue.invokeAndWait(() -> {
            final BufferedImage image = new BufferedImage(
                    Math.max(1, canvas.getWidth()), Math.max(1, canvas.getHeight()), BufferedImage.TYPE_INT_RGB);
            final Graphics2D graphics = image.createGraphics();
            try {
                canvas.paint(graphics);
            } finally {
                graphics.dispose();
            }
            rendered.set(image);
        });
        return rendered.get();
    }

    private static void assertNoIdlePaints(final Canvas canvas, final long millis, final String message)
            throws Exception {
        final CountDownLatch unexpectedPaint = new CountDownLatch(1);
        final AWTEventListener listener = event -> {
            if (event.getSource() == canvas) {
                unexpectedPaint.countDown();
            }
        };
        Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.PAINT_EVENT_MASK);
        try {
            assertFalse(unexpectedPaint.await(millis, TimeUnit.MILLISECONDS), message);
        } finally {
            Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
        }
    }

    private static Dialog awaitWindow() throws Exception {
        final CompletableFuture<Dialog> found = new CompletableFuture<>();
        final AWTEventListener listener = event -> {
            if (event.getSource() instanceof Dialog dialog
                    && "turboism-startup-loading".equals(dialog.getName())
                    && dialog.isShowing()) {
                found.complete(dialog);
            }
        };
        Toolkit.getDefaultToolkit()
                .addAWTEventListener(listener, AWTEvent.WINDOW_EVENT_MASK | AWTEvent.COMPONENT_EVENT_MASK);
        try {
            EventQueue.invokeAndWait(() -> Arrays.stream(Window.getWindows())
                    .filter(window -> window.isShowing() && "turboism-startup-loading".equals(window.getName()))
                    .findFirst()
                    .ifPresent(window -> found.complete((Dialog) window)));
            final Dialog dialog = found.get(5, TimeUnit.SECONDS);
            SwingSync.awaitShowing(dialog, SwingSync.DEFAULT_TIMEOUT);
            SwingSync.flushEdt();
            return dialog;
        } catch (TimeoutException timeout) {
            return fail("Loading window did not appear");
        } finally {
            Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
        }
    }

    private static void awaitDescription(final Dialog window, final String expected) throws Exception {
        final CompletableFuture<Void> matched = new CompletableFuture<>();
        final AtomicReference<String> lastObserved = new AtomicReference<>("");
        final AccessibleContext accessible = SwingSync.callOnEdt(window::getAccessibleContext);
        final PropertyChangeListener listener = event -> {
            if (AccessibleContext.ACCESSIBLE_DESCRIPTION_PROPERTY.equals(event.getPropertyName())) {
                final String value =
                        event.getNewValue() == null ? null : event.getNewValue().toString();
                lastObserved.set(value);
                if (value != null && value.contains(expected)) {
                    matched.complete(null);
                }
            }
        };
        EventQueue.invokeAndWait(() -> {
            accessible.addPropertyChangeListener(listener);
            final String value = accessible.getAccessibleDescription();
            lastObserved.set(value);
            if (value != null && value.contains(expected)) {
                matched.complete(null);
            }
        });
        try {
            matched.get(5, TimeUnit.SECONDS);
        } catch (TimeoutException timeout) {
            fail("Expected the startup phase text to contain \"" + expected + "\", saw " + lastObserved.get());
        } finally {
            EventQueue.invokeAndWait(() -> accessible.removePropertyChangeListener(listener));
        }
    }

    /**
     * Captures a settled window placement because the window server can apply size and position separately.
     */
    private static Rectangle awaitCentered(final Dialog window, final int minimumWidth) throws Exception {
        final CompletableFuture<Rectangle> centered = new CompletableFuture<>();
        final AtomicReference<String> observed = new AtomicReference<>("");
        final Runnable checkBounds = () -> {
            final Rectangle bounds = window.getBounds();
            final Rectangle screen = window.getGraphicsConfiguration().getBounds();
            observed.set(bounds + " on a screen of " + screen);
            if (bounds.width >= minimumWidth && Math.abs(bounds.getCenterX() - screen.getCenterX()) <= 1.0) {
                centered.complete(bounds);
            }
        };
        final ComponentAdapter listener = new ComponentAdapter() {
            @Override
            public void componentMoved(final ComponentEvent event) {
                checkBounds.run();
            }

            @Override
            public void componentResized(final ComponentEvent event) {
                checkBounds.run();
            }

            @Override
            public void componentShown(final ComponentEvent event) {
                checkBounds.run();
            }
        };
        EventQueue.invokeAndWait(() -> {
            window.addComponentListener(listener);
            checkBounds.run();
        });
        try {
            if (!centered.isDone()) {
                SwingSync.awaitWindowManagerRoundTrip();
                EventQueue.invokeAndWait(checkBounds);
            }
            return centered.get(5, TimeUnit.SECONDS);
        } catch (TimeoutException timeout) {
            return fail(
                    "The loading window never centered at width " + minimumWidth + " or greater: " + observed.get());
        } finally {
            EventQueue.invokeAndWait(() -> window.removeComponentListener(listener));
        }
    }

    private static void assertNoWindow() throws Exception {
        EventQueue.invokeAndWait(() -> assertFalse(Arrays.stream(Window.getWindows())
                .anyMatch(window -> window.isDisplayable() && "turboism-startup-loading".equals(window.getName()))));
    }
}
