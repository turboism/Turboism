package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.kernel.logging.CubismLoggerBridge;
import dev.turboism.kernel.logging.NativeLogGate;
import dev.turboism.ui.appearance.HostThemeReadiness;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.metal.MetalLookAndFeel;
import org.junit.jupiter.api.Test;

class CubismLoggerBridgeTest {

    @Test
    void nativeLogWriteWaitsForTheHostThemeColors() throws Exception {
        installLookAndFeelWithoutThemeColors();
        final List<String> diagnostics = Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch published = new CountDownLatch(1);

        NativeLogGate.publishWhenReady(published::countDown, diagnostics::add, 200L);

        assertFalse(
                published.await(1, TimeUnit.SECONDS),
                "a native log write must not run before the host installs its theme colors");
        dev.turboism.test.concurrent.Await.condition(
                "native log write skipped", () -> !diagnostics.isEmpty(), java.time.Duration.ofSeconds(5L));
        assertTrue(diagnostics.get(0).contains("theme colors"), "the skip must name the missing host theme colors");
    }

    @Test
    void nativeLogWriteRunsOnceTheHostThemeColorsExist() throws Exception {
        installCubismThemeColors();
        final List<String> diagnostics = Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch published = new CountDownLatch(1);
        try {
            NativeLogGate.publishWhenReady(published::countDown, diagnostics::add, 5_000L);

            assertTrue(published.await(5, TimeUnit.SECONDS), "the write must run once the theme colors exist");
            assertTrue(diagnostics.isEmpty(), "a completed native log write reports nothing");
        } finally {
            installLookAndFeelWithoutThemeColors();
        }
    }

    @Test
    void sendsExplicitNativeNoticesThroughTheMatchingCubismLog4jLevel() {
        final RecordingLogger logger = new RecordingLogger();
        final CubismLoggerBridge bridge = new CubismLoggerBridge(logger);

        for (KernelLog.Level level : KernelLog.Level.values()) {
            bridge.write(level, "probe", level.name().toLowerCase(), null);
        }

        assertEquals(
                List.of(
                        "[probe] trace",
                        "[probe] debug",
                        "[probe] info",
                        "[probe] warn",
                        "[probe] error",
                        "[probe] fatal"),
                logger.calls);
    }

    @Test
    void sendsFailureNoticesThroughTheMatchingCubismLog4jLevelOverload() {
        final RecordingLogger logger = new RecordingLogger();
        final CubismLoggerBridge bridge = new CubismLoggerBridge(logger);
        final Throwable failure = new IllegalArgumentException("boom");

        for (KernelLog.Level level : KernelLog.Level.values()) {
            bridge.write(level, "probe", level.name().toLowerCase(), failure);
        }

        assertEquals(
                List.of(
                        "[probe] trace",
                        "[probe] debug",
                        "[probe] info",
                        "[probe] warn",
                        "[probe] error",
                        "[probe] fatal"),
                logger.calls);
        assertEquals(KernelLog.Level.values().length, logger.failures.size());
        for (Throwable recorded : logger.failures) {
            assertSame(failure, recorded);
        }
    }

    @Test
    void wrapsLoggerRuntimeFailureInIllegalStateException() {
        final RecordingLogger logger = new RecordingLogger();
        logger.failNext = true;
        final CubismLoggerBridge bridge = new CubismLoggerBridge(logger);

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class, () -> bridge.write(KernelLog.Level.ERROR, "probe", "bad", null));
        assertTrue(thrown.getCause() instanceof IllegalStateException);
    }

    public static final class RecordingLogger {
        private final List<String> calls = new ArrayList<>();
        private final List<Throwable> failures = new ArrayList<>();
        private boolean failNext;

        private void record(final String message, final Throwable failure) {
            if (failNext) {
                failNext = false;
                throw new IllegalStateException("logger rejected");
            }
            calls.add(message);
            if (failure != null) {
                failures.add(failure);
            }
        }

        public void trace(final String message) {
            record(message, null);
        }

        public void debug(final String message) {
            record(message, null);
        }

        public void info(final String message) {
            record(message, null);
        }

        public void warn(final String message) {
            record(message, null);
        }

        public void error(final String message) {
            record(message, null);
        }

        public void fatal(final String message) {
            record(message, null);
        }

        public void trace(final String message, final Throwable failure) {
            record(message, failure);
        }

        public void debug(final String message, final Throwable failure) {
            record(message, failure);
        }

        public void info(final String message, final Throwable failure) {
            record(message, failure);
        }

        public void warn(final String message, final Throwable failure) {
            record(message, failure);
        }

        public void error(final String message, final Throwable failure) {
            record(message, failure);
        }

        public void fatal(final String message, final Throwable failure) {
            record(message, failure);
        }
    }

    private static void installCubismThemeColors() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            applyLookAndFeel(new TestCubismLightTheme());
            UIManager.put(HostThemeReadiness.LOG_INFO_FOREGROUND_KEY, new ColorUIResource(Color.GRAY));
        });
    }

    private static void installLookAndFeelWithoutThemeColors() throws Exception {
        SwingUtilities.invokeAndWait(() -> applyLookAndFeel(new MetalLookAndFeel()));
    }

    private static void applyLookAndFeel(final javax.swing.LookAndFeel lookAndFeel) {
        try {
            UIManager.setLookAndFeel(lookAndFeel);
        } catch (UnsupportedLookAndFeelException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** Look-and-feel whose class name trips the FlatLaf detector without a real FlatLaf. */
    private static final class TestCubismLightTheme extends javax.swing.LookAndFeel {
        @Override
        public String getName() {
            return "TestCubismLightTheme";
        }

        @Override
        public String getID() {
            return "TestCubismLightTheme";
        }

        @Override
        public String getDescription() {
            return "Stub look and feel for native log gate tests";
        }

        @Override
        public boolean isNativeLookAndFeel() {
            return false;
        }

        @Override
        public boolean isSupportedLookAndFeel() {
            return true;
        }

        @Override
        public UIDefaults getDefaults() {
            return new UIDefaults();
        }
    }
}
