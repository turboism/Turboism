package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import dev.turboism.test.plugin.FakePluginContext;
import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.text.StyleConstants;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class CoreLogWindowTest {

    private static final PluginLocalization I18N = FakePluginContext.passThroughLocalization(Locale.ENGLISH);

    private static final List<String> LINES = List.of(
            "2026-01-01T00:00:00Z [INFO] [runtime] startup",
            "java.lang.IllegalStateException: disk fixture",
            "2026-01-01T00:00:01Z [WARN] [storage] disk nearly full",
            "2026-01-01T00:00:02Z [ERROR] [network] disconnected");

    @Test
    void filtersCompleteLogEntriesByKeywordAndMinimumLevel() {
        assertEquals(
                "2026-01-01T00:00:01Z [WARN] [storage] disk nearly full", CoreLogWindow.filter(LINES, "disk", "WARN"));
        assertEquals(
                "2026-01-01T00:00:00Z [INFO] [runtime] startup\n" + "java.lang.IllegalStateException: disk fixture",
                CoreLogWindow.filter(LINES, "fixture", "INFO"));

        final CoreLogWindow.FilterResult filtered = CoreLogWindow.filterEntries(LINES, "disk", "WARN");
        assertEquals(1, filtered.matchingEntries());
        assertEquals(3, filtered.totalEntries());

        final CoreLogWindow.FilterResult none = CoreLogWindow.filterEntries(LINES, "missing", "TRACE");
        assertEquals("", none.text());
        assertEquals(0, none.matchingEntries());
        assertEquals(3, none.totalEntries());
    }

    @Test
    void colorsEachEntryByLevelAndCarriesColorIntoContinuationLines() {
        final JTextPane output = new JTextPane();
        output.setBackground(Color.WHITE);
        output.setForeground(Color.BLACK);
        final String content = String.join(
                "\n",
                "2026-01-01T00:00:00Z [TRACE] [probe] trace message",
                "2026-01-01T00:00:01Z [DEBUG] [probe] debug message",
                "2026-01-01T00:00:02Z [INFO] [probe] info message",
                "2026-01-01T00:00:03Z [WARN] [probe] warn message",
                "2026-01-01T00:00:04Z [ERROR] [probe] error message",
                "caused by fixture",
                "2026-01-01T00:00:05Z [FATAL] [probe] fatal message");

        CoreLogWindow.render(output, content);

        assertEquals(new Color(0x5F6368), colorAt(output, "trace message"));
        assertEquals(new Color(0x0057B8), colorAt(output, "debug message"));
        assertEquals(Color.BLACK, colorAt(output, "info message"));
        assertEquals(new Color(0x6E7781), colorAt(output, "2026-01-01T00:00:02Z"));
        assertEquals(new Color(0x1A7F37), colorAt(output, "[INFO]"));
        assertTrue(isBoldAt(output, "[INFO]"));
        assertEquals(new Color(0x0969DA), colorAt(output, "[probe]"));
        assertEquals(new Color(0x8A5A00), colorAt(output, "warn message"));
        assertEquals(new Color(0xB00020), colorAt(output, "error message"));
        assertEquals(new Color(0xB00020), colorAt(output, "caused by fixture"));
        assertEquals(new Color(0xB00020), colorAt(output, "fatal message"));

        output.setBackground(new Color(0x202124));
        output.setForeground(Color.WHITE);
        CoreLogWindow.render(output, content);
        assertEquals(new Color(0x3FB950), colorAt(output, "[INFO]"));
        assertEquals(new Color(0xFFD166), colorAt(output, "warn message"));
        assertEquals(new Color(0xFF6B6B), colorAt(output, "error message"));
    }

    @Test
    void detectsWhenVerticalScrollbarIsScrolledAwayFromBottom() {
        final javax.swing.JScrollPane pane = new javax.swing.JScrollPane(new JTextPane());
        final javax.swing.JScrollBar bar = pane.getVerticalScrollBar();
        bar.setValues(0, 100, 0, 500);
        assertFalse(CoreLogWindow.isAtBottom(pane));
        bar.setValues(400, 100, 0, 500);
        assertTrue(CoreLogWindow.isAtBottom(pane));
    }

    /**
     * The one-second refresh must stop at {@link CoreLogWindow#close()}, not only inside the task
     * it posts to the host event queue: teardown can run while that queue is wedged, and a refresh
     * timer left scheduled keeps reading the log for the rest of the host session.
     */
    @Test
    void closeStopsTheRefreshTimerWhileTheHostEventQueueIsBusy() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "showing the log window requires a display");
        final CoreLogWindow window = new CoreLogWindow(I18N, RuntimeLogReader.unavailable());
        final CountDownLatch release = new CountDownLatch(1);
        try {
            SwingUtilities.invokeAndWait(window::show);
            assertTrue(window.refreshTimerRunning(), "showing the log window schedules the one-second refresh");

            final CountDownLatch held = new CountDownLatch(1);
            SwingUtilities.invokeLater(() -> {
                held.countDown();
                awaitQuietly(release);
            });
            assertTrue(held.await(10, TimeUnit.SECONDS), "the host event queue did not pick up the blocking task");

            window.close();
            assertFalse(
                    window.refreshTimerRunning(),
                    "close must stop the refresh timer without waiting for the queued disposal");
        } finally {
            release.countDown();
            window.close();
            SwingUtilities.invokeAndWait(() -> {});
        }
    }

    @Test
    void zeroMatchFilterShowsEmptyStateUpdatesCountDisablesCopyAndClearsFilters() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "log dialog requires a display");
        final RuntimeLogReader reader = () -> new RuntimeLogReader.Snapshot(Optional.empty(), Optional.empty(), LINES);
        final List<String> copied = new ArrayList<>();
        final CoreLogWindow window = new CoreLogWindow(I18N, reader, copied::add);
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = (JDialog) invoke(window, "createDialog");
                try {
                    invoke(window, "refresh", boolean.class, true);
                    final JLabel matchCount = (JLabel) get(window, "matchCountLabel");
                    final JButton copyButton = (JButton) get(window, "copyButton");
                    final TableEmptyState emptyState = (TableEmptyState) get(window, "logEmptyState");
                    final JTextField keyword = (JTextField) get(window, "keyword");
                    final JComboBox<?> minimumLevel = (JComboBox<?>) get(window, "minimumLevel");

                    assertEquals("logs.count [3]", matchCount.getText());
                    assertTrue(copyButton.isEnabled());
                    assertFalse(emptyState.isShowingEmpty());

                    keyword.setText("no-such-entry");
                    minimumLevel.setSelectedItem("ERROR");
                    assertEquals("logs.count.filtered [0, 3]", matchCount.getText());
                    assertFalse(copyButton.isEnabled(), "Copy must be disabled when filtered logs are empty");
                    assertTrue(emptyState.isShowingEmpty());
                    assertEquals("logs.empty.filtered", emptyState.currentMessage());
                    assertTrue(emptyState.actionButton().isVisible());

                    emptyState.actionButton().doClick();
                    assertEquals("", keyword.getText());
                    assertEquals("TRACE", minimumLevel.getSelectedItem());
                    assertEquals("logs.count [3]", matchCount.getText());
                    assertTrue(copyButton.isEnabled());
                    assertFalse(emptyState.isShowingEmpty());
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            window.close();
            SwingUtilities.invokeAndWait(() -> {});
        }
    }

    @Test
    void copyShowsConfirmationStartsTimerAndHandlesClipboardExceptionsSafely() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "log dialog requires a display");
        final RuntimeLogReader reader = () -> new RuntimeLogReader.Snapshot(Optional.empty(), Optional.empty(), LINES);
        final List<String> copied = new ArrayList<>();
        final CoreLogWindow successWindow = new CoreLogWindow(I18N, reader, copied::add);
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = (JDialog) invoke(successWindow, "createDialog");
                try {
                    invoke(successWindow, "refresh", boolean.class, true);
                    final JButton copyButton = (JButton) get(successWindow, "copyButton");
                    final JLabel copyStatus = (JLabel) get(successWindow, "copyStatusLabel");

                    copyButton.doClick();
                    assertEquals(1, copied.size());
                    assertTrue(copied.get(0).contains("disk nearly full"));
                    assertEquals("logs.copy.success", copyStatus.getText());
                    assertTrue(successWindow.copyFeedbackTimerRunning());
                } finally {
                    dialog.dispose();
                }
            });
            successWindow.close();
            assertFalse(
                    successWindow.copyFeedbackTimerRunning(), "close() must stop the copy-feedback timer immediately");
        } finally {
            successWindow.close();
            SwingUtilities.invokeAndWait(() -> {});
        }

        for (final RuntimeException failure : List.of(
                new IllegalStateException("clipboard busy"),
                new HeadlessException("headless"),
                new SecurityException("denied"))) {
            final CoreLogWindow failingWindow = new CoreLogWindow(I18N, reader, ignored -> {
                throw failure;
            });
            try {
                SwingUtilities.invokeAndWait(() -> {
                    final JDialog dialog = (JDialog) invoke(failingWindow, "createDialog");
                    try {
                        invoke(failingWindow, "refresh", boolean.class, true);
                        final JButton copyButton = (JButton) get(failingWindow, "copyButton");
                        final JLabel copyStatus = (JLabel) get(failingWindow, "copyStatusLabel");
                        copyButton.doClick();
                        assertEquals("logs.copy.failed", copyStatus.getText());
                    } finally {
                        dialog.dispose();
                    }
                });
            } finally {
                failingWindow.close();
                SwingUtilities.invokeAndWait(() -> {});
            }
        }
    }

    @Test
    void exportDiagnosticsWritesRedactedZipOffEdtAndUpdatesStatus(
            @org.junit.jupiter.api.io.TempDir final java.nio.file.Path tempDir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "log dialog requires a display");
        final RuntimeLogReader reader = () -> new RuntimeLogReader.Snapshot(
                Optional.empty(),
                Optional.empty(),
                List.of("2026-01-01T00:00:00Z [INFO] [auth] Authorization: Bearer top-secret-token-999"));
        final java.nio.file.Path targetZip = tempDir.resolve("exported-diagnostics.zip");
        final CountDownLatch exportFinished = new CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicBoolean ranOffEdt =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        final CoreLogWindow window = new CoreLogWindow(
                I18N, reader, ShellDiagnostics.unavailable(), ignored -> {}, () -> Optional.of(targetZip), executor);
        try {
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = (JDialog) invoke(window, "createDialog");
                try {
                    final JButton exportButton = (JButton) get(window, "exportDiagnosticsButton");
                    final JLabel statusLabel = (JLabel) get(window, "copyStatusLabel");
                    assertTrue(exportButton.isEnabled());
                    exportButton.doClick();
                    assertEquals("logs.export-diagnostics.in-progress", statusLabel.getText());
                } finally {
                    // Keep dialog alive until background export posts its EDT status update.
                }
            });
            executor.submit(() -> {
                ranOffEdt.set(!SwingUtilities.isEventDispatchThread());
                exportFinished.countDown();
            });
            assertTrue(exportFinished.await(10, TimeUnit.SECONDS), "background export did not finish");
            SwingUtilities.invokeAndWait(() -> {
                final JButton exportButton = (JButton) get(window, "exportDiagnosticsButton");
                final JLabel statusLabel = (JLabel) get(window, "copyStatusLabel");
                assertTrue(ranOffEdt.get(), "export must run off the Swing EDT");
                assertTrue(exportButton.isEnabled(), "export button must re-enable after completion");
                assertEquals("logs.export-diagnostics.success [exported-diagnostics.zip]", statusLabel.getText());
            });
            assertTrue(java.nio.file.Files.isRegularFile(targetZip));
        } finally {
            window.close();
            executor.shutdownNow();
            SwingUtilities.invokeAndWait(() -> {});
        }
    }

    private static Object get(final Object target, final String name) {
        try {
            final Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static Object invoke(final Object target, final String name) {
        return invoke(target, name, null, null);
    }

    private static Object invoke(final Object target, final String name, final Class<?> type, final Object arg) {
        try {
            final Method method = type == null
                    ? target.getClass().getDeclaredMethod(name)
                    : target.getClass().getDeclaredMethod(name, type);
            method.setAccessible(true);
            return type == null ? method.invoke(target) : method.invoke(target, arg);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void awaitQuietly(final CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static Color colorAt(final JTextPane output, final String marker) {
        final int offset = output.getText().indexOf(marker);
        return StyleConstants.getForeground(
                output.getStyledDocument().getCharacterElement(offset).getAttributes());
    }

    private static boolean isBoldAt(final JTextPane output, final String marker) {
        final int offset = output.getText().indexOf(marker);
        return StyleConstants.isBold(
                output.getStyledDocument().getCharacterElement(offset).getAttributes());
    }
}
