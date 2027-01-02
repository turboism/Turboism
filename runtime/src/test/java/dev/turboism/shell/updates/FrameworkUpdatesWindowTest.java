package dev.turboism.shell.updates;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.distribution.LocalPluginJarPreparer;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.internal.core.CoreFrameworkUpdates;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.PluginUpdateRow;
import dev.turboism.pluginmanagement.PendingPluginOperations;
import dev.turboism.pluginmanagement.PluginCatalogClient;
import dev.turboism.pluginmanagement.PluginUpdateGate;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.shell.shared.UpdateFailureFormatter;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.ui.SwingSync;
import dev.turboism.test.ui.SwingUiTest;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Properties;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import java.util.jar.*;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.event.HyperlinkEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** UI orchestration with injected services; signed catalog/JAR integration is tested separately. */
@SwingUiTest
class FrameworkUpdatesWindowTest {
    @TempDir
    Path home;

    private static final String ID = "dev.turboism.plugin.demo";
    private static final int CENTER_TOLERANCE_PX = 2;
    private static final int X11_SETTLE_PASSES = 3;
    private static final String IDLE_TITLE = "updates.install.title";
    private static final String DOWNLOAD_TITLE = IDLE_TITLE + " updates.install.state.downloading";
    private static final PluginLocalization I18N = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
    private static final PluginUpdateRow ROW = new PluginUpdateRow(
            ID,
            "Demo",
            "1.0.0",
            "1.1.0",
            true,
            true,
            CoordinatedPluginUpdateService.CompatibilityStatus.DUAL_COMPATIBLE,
            "",
            List.of(),
            Optional.empty());

    private static <T> T edt(Callable<T> action) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) return action.call();
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                result.set(action.call());
            } catch (Throwable e) {
                failure.set(e);
            }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
        return result.get();
    }

    private final CopyOnWriteArrayList<Runnable> stateObservers = new CopyOnWriteArrayList<>();

    private void notifyStateChanged() {
        for (final Runnable observer : stateObservers) {
            observer.run();
        }
    }

    private void await(final Callable<Boolean> condition) throws Exception {
        if (edt(condition)) {
            return;
        }
        final CompletableFuture<Void> satisfied = new CompletableFuture<>();
        final Runnable evaluateOnEdt = () -> {
            if (satisfied.isDone()) {
                return;
            }
            try {
                if (condition.call()) {
                    satisfied.complete(null);
                }
            } catch (Throwable failure) {
                satisfied.completeExceptionally(failure);
            }
        };
        final Runnable probe = () -> {
            if (satisfied.isDone()) {
                return;
            }
            if (SwingUtilities.isEventDispatchThread()) {
                evaluateOnEdt.run();
            } else {
                SwingUtilities.invokeLater(evaluateOnEdt);
            }
        };
        stateObservers.add(probe);
        try {
            SwingSync.runOnEdt(evaluateOnEdt);
            try {
                satisfied.get(10, TimeUnit.SECONDS);
            } catch (TimeoutException timeout) {
                fail("Timed out waiting for UI state");
            } catch (ExecutionException execution) {
                final Throwable cause = execution.getCause();
                if (cause instanceof AssertionError error) {
                    throw error;
                }
                if (cause instanceof Exception exception) {
                    throw exception;
                }
                throw new AssertionError(cause);
            }
        } finally {
            stateObservers.remove(probe);
        }
    }

    private final class Fixture implements AutoCloseable {
        final AtomicLong nanos = new AtomicLong();
        final FakeFramework framework = new FakeFramework();
        final FakeDiscovery discovery = new FakeDiscovery(framework);
        final StubPlugins service = new StubPlugins();
        final FrameworkUpdatesWindow window;

        Fixture(Function<String, List<PluginUpdateRow>> planner) throws Exception {
            this(planner, row -> "");
        }

        Fixture(Function<String, List<PluginUpdateRow>> planner, List<CoreUpdateService.VersionOption> versions)
                throws Exception {
            this(planner, row -> "", (from, to, locale) -> Optional.empty(), versions);
        }

        Fixture(Function<String, List<PluginUpdateRow>> planner, Function<PluginUpdateRow, String> notes)
                throws Exception {
            this(planner, notes, (from, to, locale) -> Optional.empty(), null);
        }

        Fixture(
                Function<String, List<PluginUpdateRow>> planner,
                Function<PluginUpdateRow, String> notes,
                FrameworkUpdatesWindow.FrameworkNotesLoader frameworkNotes)
                throws Exception {
            this(planner, notes, frameworkNotes, null);
        }

        Fixture(
                Function<String, List<PluginUpdateRow>> planner,
                Function<PluginUpdateRow, String> notes,
                FrameworkUpdatesWindow.FrameworkNotesLoader frameworkNotes,
                List<CoreUpdateService.VersionOption> versions)
                throws Exception {
            this(planner, notes, frameworkNotes, versions, null, null);
        }

        Fixture(
                Function<String, List<PluginUpdateRow>> planner,
                Function<PluginUpdateRow, String> notes,
                FrameworkUpdatesWindow.FrameworkNotesLoader frameworkNotes,
                List<CoreUpdateService.VersionOption> versions,
                Predicate<String> linkOpener,
                BiConsumer<String, String> messageDialog)
                throws Exception {
            if (versions != null) discovery.versions = versions;
            framework.stateChangeNotifier = FrameworkUpdatesWindowTest.this::notifyStateChanged;
            discovery.stateChangeNotifier = FrameworkUpdatesWindowTest.this::notifyStateChanged;
            window = edt(() -> new FrameworkUpdatesWindow(
                    I18N,
                    discovery,
                    new EmptyPlugins(),
                    service,
                    planner,
                    nanos::get,
                    notes,
                    frameworkNotes,
                    linkOpener,
                    messageDialog));
            window.setStateObserverForTest(FrameworkUpdatesWindowTest.this::notifyStateChanged);
            edt(() -> {
                window.show();
                return null;
            });
            final java.awt.Window shownWindow = edt(() -> SwingUtilities.getWindowAncestor(window.channelSelector()));
            if (shownWindow != null) {
                boolean ready = false;
                try {
                    SwingSync.awaitWindowActivated(shownWindow, SwingSync.DEFAULT_TIMEOUT);
                    SwingSync.awaitShowing(window.channelSelector(), SwingSync.DEFAULT_TIMEOUT);
                    SwingSync.flushEdt();
                    edt(() -> {
                        shownWindow.validate();
                        if (shownWindow instanceof javax.swing.JFrame frame) {
                            frame.getRootPane().validate();
                        }
                        return null;
                    });
                    ready = true;
                } finally {
                    if (!ready) {
                        edt(() -> {
                            window.close();
                            return null;
                        });
                    }
                }
            }
        }

        void planned() throws Exception {
            await(() -> window.currentPlanState() == FrameworkUpdatesWindow.PlanState.PLANNED);
        }

        void download() throws Exception {
            edt(window::triggerDownload).get(10, TimeUnit.SECONDS);
        }

        public void close() throws Exception {
            final java.awt.Window shownWindow = edt(() -> SwingUtilities.getWindowAncestor(window.channelSelector()));
            edt(() -> {
                window.close();
                return null;
            });
            if (shownWindow != null) {
                SwingSync.awaitWindowClosed(shownWindow, SwingSync.DEFAULT_TIMEOUT);
            }
            assertTrue(
                    window.awaitWorkerTerminationForTest(Duration.ofSeconds(10)),
                    "FrameworkUpdatesWindow worker did not terminate after close");
            assertFalse(PluginUpdateGate.isHeld(home), "update gate lease must be released after close");
        }
    }

    @Test
    void oneInstallClickDownloadsAndQueuesOnceAfterVerification() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW))) {
            f.planned();
            final var verified = new CompletableFuture<CoreFrameworkUpdates.Snapshot>();
            f.framework.pendingDownload = verified;
            edt(() -> {
                f.window.installButton().doClick();
                f.window.installButton().doClick();
                return null;
            });
            await(() -> f.framework.downloads.get() == 1 && f.service.downloads.get() == 1);
            assertEquals(0, f.service.commits.get());
            assertTrue(edt(() -> f.window.cancelButton().isEnabled()));
            assertFalse(edt(() -> f.window.installButton().isEnabled()));
            f.framework.state =
                    new CoreFrameworkUpdates.Snapshot(CoreFrameworkUpdates.Phase.STAGED, "0.44.0", 100, 100, "");
            verified.complete(f.framework.state);
            await(() -> f.framework.snapshot().phase() == CoreFrameworkUpdates.Phase.APPLY_PENDING
                    && f.window.currentBatchState() == FrameworkUpdatesWindow.BatchState.IDLE);
            assertEquals(1, f.framework.downloads.get());
            assertEquals(1, f.service.downloads.get());
            assertEquals(1, f.service.commits.get());
            assertEquals(1, f.service.lastCommitted.size());
            assertFalse(edt(() -> f.window.installButton().isEnabled()));
            assertFalse(edt(() -> f.window.cancelButton().isEnabled()));
        }
    }

    @Test
    void showsReleaseNotesAndDoesNotInterpretEmbeddedHtml() throws Exception {
        final String markdown = "### Fixed\n\n- Plugin updates\n\n<img src=\"https://example.invalid/tracker\">";
        final String nextVersion = "0.45.0";
        try (Fixture f = new Fixture(
                target -> List.of(),
                row -> "",
                (from, to, locale) -> nextVersion.equals(to) ? Optional.empty() : Optional.of(markdown))) {
            await(() -> f.window.releaseNotesPane().getText().contains("Fixed"));
            final String html = edt(() -> f.window.releaseNotesPane().getText());
            assertTrue(html.contains("Fixed"));
            assertTrue(html.contains("Plugin updates"));
            assertFalse(html.contains("<img"));
            f.discovery.target = nextVersion;
            edt(() -> {
                f.window.render();
                return null;
            });
            await(() -> f.window.releaseNotesPane().getText().contains("notes.failed"));
        }
    }

    @Test
    void listsOnlyUpdatesAndSwitchesNotesWithoutChangingInstallSelection() throws Exception {
        final PluginUpdateRow current = new PluginUpdateRow(
                "current",
                "Already current",
                "1.0.0",
                "",
                true,
                false,
                CoordinatedPluginUpdateService.CompatibilityStatus.UP_TO_DATE,
                "",
                List.of(),
                Optional.empty());
        try (Fixture f = new Fixture(
                target -> List.of(current, ROW),
                row -> "### Demo changes\n\n- Plugin fix",
                (from, to, locale) -> Optional.of("Framework changes"))) {
            f.planned();
            assertEquals(2, edt(() -> f.window.pluginTable().getRowCount()));
            assertEquals(
                    "updates.list.framework", edt(() -> f.window.pluginTable().getValueAt(0, 1)));
            assertEquals("Demo", edt(() -> f.window.pluginTable().getValueAt(1, 1)));
            f.discovery.notes = java.util.Map.of("en", "Single version");
            edt(() -> {
                f.window.render();
                return null;
            });
            await(() -> f.window.releaseNotesPane().getText().contains("Framework changes"));
            edt(() -> {
                f.window.pluginTable().setRowSelectionInterval(1, 1);
                return null;
            });
            await(() -> f.window.releaseNotesPane().getText().contains("Plugin fix"));
            assertFalse(edt(() -> f.window.releaseNotesPane().getText()).contains("Framework changes"));
            assertTrue(edt(() -> f.window.tableModel().rows.get(1).selected()));
            edt(() -> {
                f.window.tableModel().setValueAt(false, 1, 0);
                return null;
            });
            assertEquals(1, edt(() -> f.window.pluginTable().getSelectedRow()));
            assertFalse(edt(() -> f.window.tableModel().rows.get(1).selected()));
            assertTrue(edt(() -> f.window.releaseNotesPane().getText()).contains("Plugin fix"));
        }
    }

    @Test
    void latePluginNotesCannotReplaceFrameworkSelectionAndDoNotBlockDownload() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), finish = new CountDownLatch(1);
        try (Fixture f = new Fixture(
                target -> List.of(ROW),
                row -> {
                    entered.countDown();
                    try {
                        finish.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                    }
                    return "Late plugin notes";
                },
                (from, to, locale) -> Optional.of("Framework notes"))) {
            f.planned();
            edt(() -> {
                f.window.pluginTable().setRowSelectionInterval(1, 1);
                return null;
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            edt(() -> {
                f.window.pluginTable().setRowSelectionInterval(0, 0);
                return null;
            });
            f.download();
            assertTrue(edt(() -> f.window.installButton().isEnabled()));
            finish.countDown();
            edt(() -> {
                f.window.render();
                return null;
            });
            await(() -> f.window.releaseNotesPane().getText().contains("Framework notes"));
        } finally {
            finish.countDown();
        }
    }

    @Test
    void currentFrameworkIsHiddenAndPluginsCanBeQueuedAlone() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW), row -> "Plugin notes")) {
            f.planned();
            f.discovery.target = null;
            edt(() -> {
                f.window.render();
                return null;
            });
            f.planned();
            assertEquals(1, edt(() -> f.window.pluginTable().getRowCount()));
            assertEquals("Demo", edt(() -> f.window.pluginTable().getValueAt(0, 1)));
            await(() -> f.window.releaseNotesPane().getText().contains("Plugin notes"));
            f.service.reportedProgress = new PluginCatalogClient.DownloadProgress(150_000, 150_000);
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            assertEquals(0, f.framework.downloads.get());
            assertEquals(1, f.service.downloads.get());
            assertEquals(1, f.service.lastCommitted.size());
            assertEquals(CoreFrameworkUpdates.Phase.IDLE, f.framework.snapshot().phase());
            assertTrue(edt(f.window::currentDetailText).contains("only_staged_count"));
            assertFalse(edt(() -> f.window.installButton().isEnabled()));
            assertFalse(edt(() -> f.window.cancelButton().isEnabled()));
            assertTrue(edt(() -> f.window.progressBar().getString()).contains("0.15 / 0.15 MB"));
        }
    }

    @Test
    void availableFrameworkStaysSelectedAndEmptyListClearsNotes() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW))) {
            f.planned();
            assertFalse(edt(() -> f.window.tableModel().isCellEditable(0, 0)));
            edt(() -> {
                f.window.tableModel().setValueAt(false, 0, 0);
                return null;
            });
            assertEquals(true, edt(() -> f.window.tableModel().getValueAt(0, 0)));
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            assertEquals(1, f.framework.downloads.get());
            assertEquals(1, f.service.lastCommitted.size());
            assertFalse(edt(() -> f.window.installButton().isEnabled()));
        }
        try (Fixture f = new Fixture(target -> List.of())) {
            f.planned();
            f.discovery.target = null;
            f.discovery.notes = java.util.Map.of("en", "Old framework notes");
            edt(() -> {
                f.window.render();
                return null;
            });
            assertEquals(0, edt(() -> f.window.pluginTable().getRowCount()));
            assertFalse(edt(() -> f.window.releaseNotesPane().getText()).contains("Old framework notes"));
            assertFalse(edt(() -> f.window.installButton().isEnabled()));
        }
    }

    @Test
    void emptyUpdateMessageIsCenteredInTheAvailableUpdatesListRegion() throws Exception {
        try (Fixture f = new Fixture(target -> List.of())) {
            f.planned();
            f.discovery.target = null;
            edt(() -> {
                f.window.render();
                return null;
            });
            await(() -> "updates.list.empty".equals(f.window.emptyListLabel().getText()));
            final JLabel message = edt(f.window::emptyListLabel);
            final JScrollPane tableScroll = edt(
                    () -> (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, f.window.pluginTable()));
            assertNotNull(tableScroll, "available updates are listed in a scroll pane");
            final javax.swing.JFrame frame = edt(() -> (javax.swing.JFrame) SwingUtilities.getRoot(message));
            SwingSync.awaitWindowActivated(frame, Duration.ofSeconds(5));
            SwingSync.awaitShowing(message, Duration.ofSeconds(5));
            SwingSync.flushEdt();
            final java.awt.Rectangle[] measured = edt(() -> {
                frame.validate();
                frame.getRootPane().validate();
                final java.awt.Component region = tableScroll.getParent();
                final java.awt.Rectangle area = new java.awt.Rectangle(0, 0, region.getWidth(), region.getHeight());
                final java.awt.Rectangle placed =
                        SwingUtilities.convertRectangle(message.getParent(), message.getBounds(), region);
                return new java.awt.Rectangle[] {area, placed};
            });
            final java.awt.Rectangle area = measured[0];
            final java.awt.Rectangle placed = measured[1];
            assertTrue(area.width > 0 && area.height > 0, "the list region must be laid out before measuring");
            assertEquals(area.getCenterX(), placed.getCenterX(), CENTER_TOLERANCE_PX, "horizontal list center");
            assertEquals(area.getCenterY(), placed.getCenterY(), CENTER_TOLERANCE_PX, "vertical list center");
        }
    }

    @Test
    void combinedProgressIncludesPluginsAndNotesFailureCanRetry() throws Exception {
        final AtomicInteger attempts = new AtomicInteger();
        try (Fixture f = new Fixture(target -> List.of(ROW), row -> {
            if (attempts.incrementAndGet() == 1) throw new IllegalStateException("offline");
            return "Recovered notes";
        })) {
            f.planned();
            edt(() -> {
                f.window.pluginTable().setRowSelectionInterval(1, 1);
                return null;
            });
            await(() -> f.window.releaseNotesPane().getText().contains("notes.failed"));
            edt(() -> {
                f.window.checkButton().doClick();
                return null;
            });
            f.planned();
            edt(() -> {
                f.window.pluginTable().setRowSelectionInterval(1, 1);
                return null;
            });
            await(() -> f.window.releaseNotesPane().getText().contains("Recovered notes"));
            f.service.reportedProgress = new PluginCatalogClient.DownloadProgress(1_250_000, 2_000_000);
            f.framework.pendingDownload = new CompletableFuture<>();
            final var pending = edt(f.window::triggerDownload);
            await(() -> f.window.progressBar().getString().contains("2.50 / 12.00 MB"));
            edt(() -> {
                f.window.triggerCancel();
                return null;
            });
            pending.get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void progressBarDisplaysActualDeltaDownloadBytesInsteadOfFullManifestTotal() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW))) {
            f.planned();
            f.service.reportedProgress = new PluginCatalogClient.DownloadProgress(500_000, 1_710_000);
            f.framework.downloadingState = new CoreFrameworkUpdates.Snapshot(
                    CoreFrameworkUpdates.Phase.DOWNLOADING, "0.70.2", 88_080_000, 104_410_000, 0, 0, "");
            f.framework.pendingDownload = new CompletableFuture<>();
            final var pending = edt(f.window::triggerDownload);
            await(() -> f.service.downloads.get() == 1);
            edt(() -> {
                f.window.render();
                assertTrue(f.window.progressBar().isIndeterminate());
                final var frame = (javax.swing.JFrame) SwingUtilities.getRoot(f.window.progressBar());
                assertEquals(DOWNLOAD_TITLE, frame.getTitle());
                assertEquals(
                        "updates.install.progress.preparing",
                        f.window.progressBar().getString());
                return null;
            });
            f.framework.state = new CoreFrameworkUpdates.Snapshot(
                    CoreFrameworkUpdates.Phase.DOWNLOADING,
                    "0.70.2",
                    88_080_000,
                    104_410_000,
                    1_500_000,
                    16_340_000,
                    "");
            edt(() -> {
                f.window.render();
                return null;
            });
            await(() -> f.window.progressBar().getString().equals("2.00 / 18.05 MB"));
            edt(() -> {
                f.window.triggerCancel();
                return null;
            });
            pending.get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void showsMegabytesAndFreezesElapsedTimeOnCancelAndSuccessThenResetsOnRetry() throws Exception {
        try (Fixture f = new Fixture(target -> List.of())) {
            f.planned();
            f.framework.pendingDownload = new CompletableFuture<>();
            final var cancelled = edt(f.window::triggerDownload);
            await(() -> f.framework.snapshot().phase() == CoreFrameworkUpdates.Phase.DOWNLOADING);
            f.nanos.set(TimeUnit.SECONDS.toNanos(7));
            edt(() -> {
                f.window.render();
                return null;
            });
            assertTrue(edt(() -> f.window.progressBar().getString()).contains("1.25 / 10.00 MB"));
            assertTrue(edt(() -> f.window.elapsedLabel().getText()).contains("0m07s"));
            edt(() -> {
                f.window.triggerCancel();
                return null;
            });
            cancelled.get(10, TimeUnit.SECONDS);
            assertFalse(edt(() -> f.window.progressBar().isVisible()));
            f.nanos.set(TimeUnit.SECONDS.toNanos(70));
            edt(() -> {
                f.window.render();
                return null;
            });
            assertTrue(edt(() -> f.window.elapsedLabel().getText()).contains("0m07s"));
            final var pending = new CompletableFuture<CoreFrameworkUpdates.Snapshot>();
            f.framework.pendingDownload = pending;
            final var retried = edt(f.window::triggerDownload);
            assertTrue(edt(() -> f.window.elapsedLabel().getText()).contains("0m00s"));
            await(() -> f.framework.downloads.get() == 2);
            f.nanos.set(TimeUnit.SECONDS.toNanos(73));
            f.framework.state = new CoreFrameworkUpdates.Snapshot(
                    CoreFrameworkUpdates.Phase.STAGED, "0.44.0", 10_000_000, 10_000_000, "");
            pending.complete(f.framework.state);
            assertEquals(FrameworkUpdatesWindow.BatchState.PREPARED, retried.get(10, TimeUnit.SECONDS));
            assertFalse(edt(() -> f.window.progressBar().isVisible()));
            f.nanos.set(TimeUnit.SECONDS.toNanos(100));
            edt(() -> {
                f.window.render();
                return null;
            });
            assertTrue(edt(() -> f.window.elapsedLabel().getText()).contains("0m03s"));
            for (final java.lang.reflect.Field field : FrameworkUpdatesWindow.class.getDeclaredFields()) {
                assertFalse(
                        javax.swing.Timer.class.isAssignableFrom(field.getType()),
                        "FrameworkUpdatesWindow must not hold a javax.swing.Timer field: " + field.getName());
            }
        }
    }

    @Test
    void failedPlanDoesNotAutomaticallyRetryAndCannotInstall() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        try (Fixture f = new Fixture(target -> {
            attempts.incrementAndGet();
            throw new IllegalStateException("Bad catalog");
        })) {
            await(() -> f.window.currentPlanState() == FrameworkUpdatesWindow.PlanState.PLAN_FAILED);
            for (int i = 0; i < 10; i++)
                edt(() -> {
                    f.window.render();
                    return null;
                });
            assertEquals(1, attempts.get());
            assertFalse(edt(() -> f.window.installButton().isEnabled()));
            assertTrue(edt(f.window::currentDetailText).contains("Bad catalog"));
            edt(() -> {
                f.window.checkButton().doClick();
                return null;
            });
            await(() ->
                    attempts.get() == 2 && f.window.currentPlanState() == FrameworkUpdatesWindow.PlanState.PLAN_FAILED);
        }
    }

    @Test
    void checkUpdatesRetriesCatalogAndCanPrepareFrameworkWithoutPluginUpdates() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        try (Fixture f = new Fixture(target -> {
            if (attempts.incrementAndGet() == 1) throw new IllegalStateException("Offline catalog");
            return List.of();
        })) {
            await(() -> f.window.currentPlanState() == FrameworkUpdatesWindow.PlanState.PLAN_FAILED);
            edt(() -> {
                f.window.checkButton().doClick();
                return null;
            });
            f.planned();
            f.download();
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            assertEquals(2, attempts.get());
            assertEquals(0, f.service.lastCommitted.size());
            assertEquals(
                    CoreFrameworkUpdates.Phase.APPLY_PENDING,
                    f.framework.snapshot().phase());
        }
    }

    @Test
    void planningCannotBeBypassedAndFrameworkOnlyModeStillWorks() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), finish = new CountDownLatch(1);
        try (Fixture f = new Fixture(target -> {
            entered.countDown();
            try {
                finish.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            return List.of();
        })) {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            f.framework.state =
                    new CoreFrameworkUpdates.Snapshot(CoreFrameworkUpdates.Phase.STAGED, "0.44.0", 100, 100, "");
            edt(() -> {
                f.window.render();
                return null;
            });
            assertFalse(edt(() -> f.window.installButton().isEnabled()));
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            assertEquals(0, f.framework.downloads.get());
            assertEquals(0, f.service.commits.get());
            finish.countDown();
            f.planned();
            f.download();
            assertTrue(edt(() -> f.window.installButton().isEnabled()));
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            assertEquals(
                    CoreFrameworkUpdates.Phase.APPLY_PENDING,
                    f.framework.snapshot().phase());
        } finally {
            finish.countDown();
        }
    }

    @Test
    void selectedDownloadDoesNotCommitAndChangingSelectionInvalidatesIt() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW))) {
            f.planned();
            f.download();
            assertEquals(0, f.service.commits.get());
            assertTrue(edt(() -> f.window.installButton().isEnabled()), edt(f.window::currentDetailText));
            edt(() -> {
                f.window.tableModel().setValueAt(false, 1, 0);
                return null;
            });
            assertEquals(FrameworkUpdatesWindow.BatchState.IDLE, edt(f.window::currentBatchState));
            assertTrue(edt(f.window::currentDetailText).contains("selection_changed"));
            // Selecting it again requires a new verified batch, not the discarded old file.
            edt(() -> {
                f.window.tableModel().setValueAt(true, 1, 0);
                return null;
            });
            assertTrue(edt(() -> f.window.installButton().isEnabled()));
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            assertEquals(2, f.service.downloads.get());
            assertEquals(1, f.service.commits.get());
            assertEquals(1, f.service.lastCommitted.size());
        }
    }

    @Test
    void cancellingOldDownloadDoesNotReviveItOrCancelNewGeneration() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW))) {
            f.planned();
            CountDownLatch started = new CountDownLatch(1), finish = new CountDownLatch(1);
            AtomicReference<PluginCatalogClient.DownloadControl> oldControl = new AtomicReference<>();
            f.service.downloadHook = control -> {
                oldControl.set(control);
                started.countDown();
                try {
                    finish.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            };
            var old = edt(f.window::triggerInstall);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertFalse(edt(() -> f.window.tableModel().isCellEditable(1, 0)));
            edt(() -> {
                f.window.cancelButton().doClick();
                return null;
            });
            assertTrue(oldControl.get().isCancelled());
            f.service.downloadHook = control -> {};
            var next = edt(f.window::triggerInstall);
            finish.countDown();
            old.get(10, TimeUnit.SECONDS);
            next.get(10, TimeUnit.SECONDS);
            assertEquals(1, f.service.commits.get());
            assertEquals(
                    CoreFrameworkUpdates.Phase.APPLY_PENDING,
                    f.framework.snapshot().phase());
            assertFalse(edt(() -> f.window.installButton().isEnabled()));
        }
    }

    @Test
    void anotherOwnerLeasePreventsBothDownloadsAndCommit() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW))) {
            f.planned();
            try (var lease = PluginUpdateGate.acquireLease(home).orElseThrow()) {
                edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
                assertEquals(0, f.framework.downloads.get());
                assertEquals(0, f.service.downloads.get());
                assertEquals(0, f.service.commits.get());
                assertTrue(edt(() -> f.window.installButton().isEnabled()));
                assertTrue(PluginUpdateGate.isHeld(home));
            }
        }
    }

    @Test
    void downloadFailureIsVisibleAndRetryable() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW))) {
            f.planned();
            f.service.downloadHook = control -> f.nanos.addAndGet(TimeUnit.SECONDS.toNanos(1));
            f.service.failDownload = true;
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            f.nanos.addAndGet(TimeUnit.SECONDS.toNanos(100));
            edt(() -> {
                f.window.render();
                return null;
            });
            assertTrue(edt(() -> f.window.elapsedLabel().getText()).contains("0m01s"));
            assertTrue(edt(f.window::currentDetailText).contains("Hash mismatch"));
            assertTrue(edt(() -> f.window.installButton().isEnabled()));
            assertEquals(
                    "updates.install.retry", edt(() -> f.window.installButton().getText()));
            assertEquals(0, f.service.commits.get());
            f.service.failDownload = false;
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            assertEquals(1, f.service.commits.get());
            assertEquals(
                    "updates.install.start", edt(() -> f.window.installButton().getText()));
            assertEquals(
                    CoreFrameworkUpdates.Phase.APPLY_PENDING,
                    f.framework.snapshot().phase());
            assertFalse(edt(() -> f.window.installButton().isEnabled()));
        }
    }

    @Test
    void frameworkQueueFailureKeepsAccuratePartialStatus() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW))) {
            f.planned();
            f.download();
            f.framework.failQueue = true;
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            assertEquals(1, f.service.commits.get());
            assertTrue(edt(f.window::currentDetailText).contains("partial_failure"));
            assertTrue(edt(f.window::currentDetailText).contains("Queue IO failure"));
            edt(() -> {
                f.window.render();
                return null;
            });
            assertTrue(edt(f.window::currentDetailText).contains("partial_failure"));
        }
    }

    @Test
    void frameworkOnlyFailureDoesNotClaimAnyPluginsWereQueued() throws Exception {
        try (Fixture f = new Fixture(target -> List.of())) {
            f.planned();
            f.download();
            f.framework.failQueue = true;
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            String message = edt(f.window::currentDetailText);
            assertTrue(message.contains("Queue IO failure"));
            assertFalse(message.contains("partial_failure"));
            assertEquals(0, f.service.lastCommitted.size());
        }
    }

    @Test
    void closingWhileConsentedCommitRunsDoesNotCancelIt() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW))) {
            f.planned();
            f.download();
            CountDownLatch started = new CountDownLatch(1), finish = new CountDownLatch(1);
            f.service.commitHook = () -> {
                started.countDown();
                try {
                    finish.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            };
            var commit = edt(f.window::triggerInstall);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertFalse(edt(() -> f.window.tableModel().isCellEditable(1, 0)));
            assertFalse(edt(() -> f.window.checkButton().isEnabled()));
            edt(() -> {
                f.window.close();
                return null;
            });
            finish.countDown();
            commit.get(10, TimeUnit.SECONDS);
            assertEquals(
                    CoreFrameworkUpdates.Phase.APPLY_PENDING,
                    f.framework.snapshot().phase());
        }
    }

    @Test
    void aDifferentTargetDiscardsStalePlanningResults() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), finish = new CountDownLatch(1);
        try (Fixture f = new Fixture(target -> {
            if (target.equals("0.44.0")) {
                entered.countDown();
                try {
                    finish.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            }
            return List.of(new PluginUpdateRow(
                    ID,
                    target,
                    "1.0.0",
                    "1.1.0",
                    true,
                    true,
                    CoordinatedPluginUpdateService.CompatibilityStatus.DUAL_COMPATIBLE,
                    "",
                    List.of(),
                    Optional.empty()));
        })) {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            f.discovery.target = "0.45.0";
            edt(() -> {
                f.window.render();
                return null;
            });
            finish.countDown();
            f.planned();
            assertEquals("0.45.0", edt(() -> f.window.tableModel().rows.get(0).pluginName()));
        } finally {
            finish.countDown();
        }
    }

    @Test
    void unavailableFrameworkCannotBeActivatedByPluginPlanning() throws Exception {
        try (Fixture f = new Fixture(target -> List.of())) {
            f.planned();
            f.framework.state = new CoreFrameworkUpdates.Snapshot(
                    CoreFrameworkUpdates.Phase.UNAVAILABLE, "", 0, 0, "No signing keys");
            edt(() -> {
                f.window.render();
                return null;
            });
            assertFalse(edt(() -> f.window.installButton().isEnabled()));
            final String detail = edt(f.window::currentDetailText);
            assertTrue(detail.contains("updates.install.unsupported"), detail);
            assertTrue(detail.contains("No signing keys"), detail);
        }
    }

    @Test
    void frameworkDownloadFailureUsesFrameworkErrorMessageInsteadOfPluginError() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW))) {
            f.planned();
            f.framework.failDownload = true;
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            String detail = edt(f.window::currentDetailText);
            assertTrue(detail.contains("updates.framework.download_failed"), detail);
            assertTrue(detail.contains("Installation receipt is missing"), detail);
            assertFalse(detail.contains("updates.plugins.download_failed"), detail);
        }
    }

    @Test
    void channelSelectorSwitchesChannelTriggersRecheckAndLocksDuringApplyPending() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(ROW))) {
            f.planned();
            assertEquals(3, edt(() -> f.window.channelSelector().getItemCount()));
            assertEquals(
                    CoreUpdateService.CHANNEL_STABLE,
                    edt(() -> ((FrameworkUpdatesWindow.ChannelOption)
                                    f.window.channelSelector().getSelectedItem())
                            .id()));

            edt(() -> {
                f.window.channelSelector().setSelectedIndex(1);
                return null;
            });
            await(() -> CoreUpdateService.CHANNEL_BETA.equals(f.discovery.updateChannel()));
            assertEquals(1, f.discovery.manualChecks.get());
            f.planned();

            edt(() -> {
                f.window.channelSelector().setSelectedIndex(2);
                return null;
            });
            await(() -> CoreUpdateService.CHANNEL_NIGHTLY.equals(f.discovery.updateChannel()));
            assertEquals(2, f.discovery.manualChecks.get());
            f.planned();

            f.framework.state =
                    new CoreFrameworkUpdates.Snapshot(CoreFrameworkUpdates.Phase.APPLY_PENDING, "0.44.0", 100, 100, "");
            edt(() -> {
                f.window.render();
                return null;
            });
            assertFalse(edt(() -> f.window.channelSelector().isEnabled()));
            assertFalse(edt(() -> f.window.versionSelector().isEnabled()));
        }
    }

    @Test
    void versionSelectorDefaultsToLatestAndPlansTheSelectedVersion() throws Exception {
        final AtomicReference<String> planned = new AtomicReference<>();
        try (Fixture f = new Fixture(
                target -> {
                    planned.set(target);
                    return List.of();
                },
                List.of(
                        new CoreUpdateService.VersionOption("0.45.0", 2),
                        new CoreUpdateService.VersionOption("0.44.0", 1)))) {
            f.planned();
            assertEquals("0.45.0", planned.get());
            assertEquals(2, edt(() -> f.window.versionSelector().getItemCount()));
            assertEquals(
                    "0.45.0",
                    edt(() -> ((FrameworkUpdatesWindow.VersionChoice)
                                    f.window.versionSelector().getSelectedItem())
                            .version()));
            assertTrue(edt(() -> f.window.versionRow().isVisible()));

            f.download();
            assertEquals("0.45.0", f.framework.requestedVersion);
            assertEquals(FrameworkUpdatesWindow.BatchState.PREPARED, edt(() -> f.window.currentBatchState()));
            edt(() -> {
                f.window.versionSelector().setSelectedIndex(1);
                return null;
            });
            assertEquals(1, f.framework.resets.get());
            await(() -> "0.44.0".equals(planned.get())
                    && f.window.currentPlanState() == FrameworkUpdatesWindow.PlanState.PLANNED);
            f.download();
            assertEquals("0.44.0", f.framework.requestedVersion);
            assertEquals(FrameworkUpdatesWindow.BatchState.PREPARED, edt(() -> f.window.currentBatchState()));
        }
    }

    @Test
    void versionSelectorIsHiddenWhenNoUpdateCanBeInstalled() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(), List.of(new CoreUpdateService.VersionOption("0.44.0", 1)))) {
            f.planned();
            assertTrue(edt(() -> f.window.versionRow().isVisible()));
            f.discovery.target = null;
            edt(() -> {
                f.window.render();
                return null;
            });
            assertFalse(edt(() -> f.window.versionRow().isVisible()));
            assertEquals(0, edt(() -> f.window.versionSelector().getItemCount()));

            f.discovery.target = "0.44.0";
            f.discovery.versions = null;
            f.framework.state = new CoreFrameworkUpdates.Snapshot(
                    CoreFrameworkUpdates.Phase.UNAVAILABLE, "", 0, 0, "No signing keys");
            edt(() -> {
                f.window.render();
                return null;
            });
            assertFalse(edt(() -> f.window.versionRow().isVisible()));
        }
    }

    private static boolean isAtMinimumOrInsetSize(
            final java.awt.Dimension size, final java.awt.Dimension minSize, final java.awt.Insets insets) {
        if (size.equals(minSize)) {
            return true;
        }
        return size.width == minSize.width + insets.left + insets.right
                && size.height == minSize.height + insets.top + insets.bottom;
    }

    @Test
    void progressFillsTheHeaderBetweenChannelAndVersionAtMinimumSize() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(), List.of(new CoreUpdateService.VersionOption("0.44.0", 1)))) {
            f.planned();
            await(() -> f.window.versionRow().isVisible());
            final javax.swing.JFrame frame = edt(() -> {
                final var laid = (javax.swing.JFrame) SwingUtilities.getRoot(f.window.channelSelector());
                assertEquals(IDLE_TITLE, laid.getTitle());
                assertFalse(f.window.progressBar().isVisible());
                return laid;
            });
            final java.awt.Dimension minSize = edt(frame::getMinimumSize);
            final java.awt.Insets initialInsets = edt(frame::getInsets);
            final java.awt.Dimension initialInsetAdjusted = new java.awt.Dimension(
                    minSize.width + initialInsets.left + initialInsets.right,
                    minSize.height + initialInsets.top + initialInsets.bottom);
            final boolean needsResize = edt(() -> {
                final java.awt.Dimension current = frame.getSize();
                return !current.equals(minSize) && !current.equals(initialInsetAdjusted);
            });
            if (needsResize) {
                SwingSync.awaitComponentResized(
                        frame.getContentPane(), () -> frame.setSize(minSize), SwingSync.DEFAULT_TIMEOUT);
                SwingSync.awaitWindowManagerRoundTrip();
                final java.awt.Dimension settledSize = edt(frame::getSize);
                final java.awt.Insets settledInsets = edt(frame::getInsets);
                final java.awt.Dimension settledInsetAdjusted = new java.awt.Dimension(
                        minSize.width + settledInsets.left + settledInsets.right,
                        minSize.height + settledInsets.top + settledInsets.bottom);
                assertTrue(
                        settledSize.equals(minSize) || settledSize.equals(settledInsetAdjusted),
                        () -> "expected frame size "
                                + minSize
                                + " or WM-inset-clamped "
                                + settledInsetAdjusted
                                + " but was "
                                + settledSize
                                + " (insets="
                                + settledInsets
                                + ")");
            }
            // Locks WM_NORMAL_HINTS so delayed Openbox ConfigureNotify events cannot restore initial width.
            edt(() -> {
                frame.setResizable(false);
                if (!isAtMinimumOrInsetSize(frame.getSize(), minSize, frame.getInsets())) {
                    frame.setSize(minSize);
                }
                return null;
            });
            // setResizable(false) mutates _MOTIF_WM_HINTS/WM_NORMAL_HINTS asynchronously in Openbox;
            // wait for a WM round-trip so any resulting ConfigureNotify arrives before snapshotting bounds.
            SwingSync.awaitWindowManagerRoundTrip();
            for (int pass = 0; pass < X11_SETTLE_PASSES; pass++) {
                java.awt.Toolkit.getDefaultToolkit().sync();
                SwingSync.flushEdt();
                final boolean corrected = edt(() -> {
                    if (!isAtMinimumOrInsetSize(frame.getSize(), minSize, frame.getInsets())) {
                        frame.setSize(minSize);
                        return true;
                    }
                    return false;
                });
                if (corrected) {
                    SwingSync.awaitWindowManagerRoundTrip();
                }
            }
            java.awt.Toolkit.getDefaultToolkit().sync();
            SwingSync.flushEdt();
            final java.awt.Container root = edt(frame::getContentPane);
            final AtomicInteger initialRootWidth = new AtomicInteger();
            final AtomicInteger initialHorizontalInsets = new AtomicInteger();
            final int preLockHorizontalInsets = initialInsets.left + initialInsets.right;
            final java.awt.Rectangle[] initialBounds = edt(() -> {
                root.invalidate();
                frame.validate();
                frame.getRootPane().validate();
                root.validate();
                final java.awt.Insets insets = frame.getInsets();
                initialRootWidth.set(root.getWidth());
                initialHorizontalInsets.set(Math.max(preLockHorizontalInsets, insets.left + insets.right));
                return new java.awt.Rectangle[] {
                    SwingUtilities.convertRectangle(
                            f.window.channelSelector().getParent(),
                            f.window.channelSelector().getBounds(),
                            root),
                    SwingUtilities.convertRectangle(
                            f.window.versionSelector().getParent(),
                            f.window.versionSelector().getBounds(),
                            root),
                    SwingUtilities.convertRectangle(
                            f.window.versionRow().getParent(),
                            f.window.versionRow().getBounds(),
                            root)
                };
            });
            final java.awt.Rectangle channel = initialBounds[0];
            final java.awt.Rectangle target = initialBounds[1];
            final java.awt.Rectangle versionBlock = initialBounds[2];
            f.framework.pendingDownload = new CompletableFuture<>();
            final var pending = edt(f.window::triggerDownload);
            await(() -> f.framework.snapshot().phase() == CoreFrameworkUpdates.Phase.DOWNLOADING);
            // Flushes deferred RepaintManager revalidation after progressBar becomes visible.
            SwingSync.flushEdt();
            final java.awt.Rectangle activeVersionBlock = edt(() -> {
                final java.awt.Container slot = f.window.progressBar().getParent();
                if (slot != null) {
                    slot.invalidate();
                    if (slot.getParent() != null) {
                        slot.getParent().invalidate();
                    }
                }
                root.invalidate();
                frame.validate();
                frame.getRootPane().validate();
                root.validate();
                if (slot != null) {
                    slot.validate();
                }
                assertTrue(f.window.progressBar().isShowing());
                assertEquals(
                        channel,
                        SwingUtilities.convertRectangle(
                                f.window.channelSelector().getParent(),
                                f.window.channelSelector().getBounds(),
                                root));
                final java.awt.Insets currentInsets = frame.getInsets();
                final int maxInsetDelta =
                        Math.max(initialHorizontalInsets.get(), currentInsets.left + currentInsets.right);
                final int rootWidthDelta = root.getWidth() - initialRootWidth.get();
                assertTrue(
                        Math.abs(rootWidthDelta) <= maxInsetDelta,
                        () -> "content pane width drifted beyond WM insets: before="
                                + initialRootWidth.get()
                                + ", after="
                                + root.getWidth()
                                + ", maxInsetDelta="
                                + maxInsetDelta);
                final java.awt.Rectangle expectedVersionBlock = new java.awt.Rectangle(
                        versionBlock.x + rootWidthDelta, versionBlock.y, versionBlock.width, versionBlock.height);
                final java.awt.Rectangle currentVersionBlock = SwingUtilities.convertRectangle(
                        f.window.versionRow().getParent(), f.window.versionRow().getBounds(), root);
                assertEquals(expectedVersionBlock, currentVersionBlock);
                return currentVersionBlock;
            });
            final java.awt.Rectangle bar = edt(() -> SwingUtilities.convertRectangle(
                    f.window.progressBar().getParent(), f.window.progressBar().getBounds(), root));
            final java.awt.Dimension preferredBar =
                    edt(() -> f.window.progressBar().getPreferredSize());
            assertEquals(channel.getCenterY(), target.getCenterY(), CENTER_TOLERANCE_PX, "one header line");
            assertEquals(channel.getCenterY(), bar.getCenterY(), CENTER_TOLERANCE_PX);
            assertTrue(channel.getMaxX() < bar.getX());
            assertTrue(bar.getMaxX() < activeVersionBlock.getX());
            assertTrue(
                    bar.width >= preferredBar.width,
                    () -> "progressBar width must meet preferred width: bar="
                            + bar
                            + ", preferred="
                            + preferredBar
                            + ", channel="
                            + channel
                            + ", versionBlock="
                            + activeVersionBlock);
            edt(() -> {
                f.window.triggerCancel();
                return null;
            });
            pending.get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void updatesWindowUsesIndependentNonAlwaysOnTopFrame() throws Exception {
        try (Fixture f = new Fixture(target -> List.of())) {
            f.planned();
            edt(() -> {
                final java.awt.Component root = SwingUtilities.getRoot(f.window.channelSelector());
                assertInstanceOf(javax.swing.JFrame.class, root);
                final javax.swing.JFrame frame = (javax.swing.JFrame) root;
                assertFalse(frame.isAlwaysOnTop());
                assertNull(frame.getOwner());
                return null;
            });
        }
    }

    @Test
    void catalogTimeoutFailureIsSummarizedWithoutRawJavaExceptionName() throws Exception {
        try (Fixture f = new Fixture(target -> {
            throw new java.util.concurrent.CompletionException(
                    new IllegalStateException("Failed to fetch plugin catalog: catalog request exceeded deadline"));
        })) {
            await(() -> f.window.currentPlanState() == FrameworkUpdatesWindow.PlanState.PLAN_FAILED);
            final String detail = edt(f.window::currentDetailText);
            assertTrue(detail.contains("updates.plugins.plan_failed"), detail);
            assertTrue(detail.contains("updates.error.timeout"), detail);
            assertFalse(detail.contains("IllegalStateException"), detail);
            assertFalse(detail.contains("exceeded deadline"), detail);
        }
    }

    @Test
    void frameworkOnlyInstallSuccessUsesConciseFrameworkReadyMessage() throws Exception {
        try (Fixture f = new Fixture(target -> List.of())) {
            f.planned();
            edt(f.window::triggerInstall).get(10, TimeUnit.SECONDS);
            final String detail = edt(f.window::currentDetailText);
            assertTrue(detail.contains("updates.install.ready.framework"), detail);
            assertFalse(detail.contains("staged_count"), detail);
            assertFalse(detail.contains("no-shutdown"), detail);
        }
    }

    private final class StubPlugins extends CoordinatedPluginUpdateService {
        final AtomicInteger downloads = new AtomicInteger(), commits = new AtomicInteger();
        volatile boolean failDownload;
        volatile PluginCatalogClient.DownloadProgress reportedProgress = new PluginCatalogClient.DownloadProgress(0, 0);
        volatile Consumer<PluginCatalogClient.DownloadControl> downloadHook = control -> {};
        volatile Runnable commitHook = () -> {};
        volatile List<PreparedPluginJar> lastCommitted = List.of();

        StubPlugins() {
            super(
                    home,
                    new PluginCatalogClient(),
                    new PendingPluginOperations(home),
                    FrameworkBuildInfo.Channel.STABLE,
                    Optional::empty,
                    PluginVersion.parse("0.43.10"));
        }

        @Override
        public DownloadResult downloadAndPrepare(
                List<PluginUpdateRow> rows,
                Optional<PluginVersion> target,
                PluginCatalogClient.DownloadControl control,
                Consumer<PluginCatalogClient.DownloadProgress> progress) {
            assertFalse(SwingUtilities.isEventDispatchThread());
            downloads.incrementAndGet();
            notifyStateChanged();
            progress.accept(reportedProgress);
            downloadHook.accept(control);
            if (control.isCancelled()) return DownloadResult.cancelled();
            if (failDownload) return DownloadResult.failure("HASH", "Hash mismatch");
            try {
                return DownloadResult.success(
                        rows.stream().anyMatch(PluginUpdateRow::selected) ? List.of(prepared()) : List.of());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        @Override
        public CommitResult commitStagedBatch(
                List<PreparedPluginJar> batch, PluginVersion target, List<CorePluginManagement.PluginInfo> installed) {
            assertFalse(SwingUtilities.isEventDispatchThread());
            commitHook.run();
            commits.incrementAndGet();
            lastCommitted = List.copyOf(batch);
            return CommitResult.success(batch);
        }

        @Override
        public void discardUncommitted(List<PreparedPluginJar> files) {
            assertFalse(SwingUtilities.isEventDispatchThread());
            // Stub commit has no journal; real reference-protected cleanup is covered by service integration tests.
        }
    }

    private PreparedPluginJar prepared() throws Exception {
        Path jar = Files.createTempFile(home, "demo-", ".jar");
        String descriptor = "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":3,\"id\":\"" + ID
                + "\",\"name\":\"Demo\",\"version\":\"1.1.0\",\"description\":\"Test\","
                + "\"entrypoints\":[\"example.Plugin\"],\"turboismApi\":\"[0.43.0,1.0.0)\","
                + "\"authors\":[{\"name\":\"Test\"}],\"license\":\"Project License\",\"website\":\"https://turboism.dev\",\"resources\":[],"
                + "\"i18n\":{\"baseName\":\"META-INF/turboism/i18n/messages\",\"locales\":[]},"
                + "\"dependencies\":[],\"permissions\":[],\"capabilities\":[],"
                + "\"environment\":{\"requiresCubism\":false,\"ui\":\"none\"},\"category\":\"integration\",\"tags\":[]}";
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("META-INF/turboism/plugin.json"));
            out.write(descriptor.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new JarEntry("example/Plugin.class"));
            out.write(new byte[] {0});
            out.closeEntry();
            out.putNextEntry(new JarEntry("META-INF/turboism/i18n/messages.properties"));
            out.write("plugin.name=Demo\n".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        var result = new LocalPluginJarPreparer().prepare(jar, home.resolve("packages"));
        if (result instanceof LocalPluginJarPreparer.PreparationRejected rejected) {
            throw new IllegalStateException("UI fixture rejected: " + rejected.code());
        }
        return ((LocalPluginJarPreparer.Prepared) result).value();
    }

    private static final class FakeDiscovery implements CoreUpdateService {
        final CoreFrameworkUpdates framework;
        final AtomicInteger manualChecks = new AtomicInteger();
        volatile String target = "0.44.0";
        volatile java.util.List<VersionOption> versions;
        volatile java.util.Map<String, String> notes = java.util.Map.of();
        volatile Preferences stored = new Preferences(false, CoreUpdateService.CHANNEL_STABLE);
        volatile Runnable stateChangeNotifier = () -> {};

        public List<VersionOption> installableVersions() {
            if (target == null) return List.of();
            if (versions != null) return versions;
            return List.of(new VersionOption(target, 1));
        }

        FakeDiscovery(CoreFrameworkUpdates f) {
            framework = f;
        }

        public Snapshot snapshot() {
            return new Snapshot(
                    target == null ? Status.UP_TO_DATE : Status.UPDATE_AVAILABLE,
                    "0.43.10",
                    Optional.ofNullable(target),
                    target == null ? OptionalLong.empty() : OptionalLong.of(1),
                    false,
                    false,
                    Optional.empty(),
                    Optional.empty(),
                    notes);
        }

        public boolean available() {
            return true;
        }

        public void start() {}

        public void close() {}

        public Preferences preferences() {
            return stored;
        }

        public CompletionStage<Snapshot> checkManual() {
            manualChecks.incrementAndGet();
            return CompletableFuture.completedFuture(snapshot());
        }

        public PreferenceSaveResult savePreferences(Preferences p) {
            stored = p;
            stateChangeNotifier.run();
            return PreferenceSaveResult.success();
        }

        public CoreFrameworkUpdates frameworkUpdates() {
            return framework;
        }

        public Registration subscribe(Consumer<Snapshot> listener) {
            listener.accept(snapshot());
            return () -> {};
        }
    }

    private static final class FakeFramework implements CoreFrameworkUpdates {
        volatile Snapshot state = new Snapshot(Phase.IDLE, "", 0, 0, "");
        final AtomicInteger downloads = new AtomicInteger();
        final AtomicInteger resets = new AtomicInteger();
        volatile String requestedVersion = "";
        volatile String downloadVersion = "0.44.0";
        volatile boolean failDownload;
        volatile boolean failQueue;
        volatile CompletableFuture<Snapshot> pendingDownload;
        volatile Snapshot downloadingState;
        volatile Runnable stateChangeNotifier = () -> {};

        public Snapshot snapshot() {
            return state;
        }

        public CompletionStage<Snapshot> download(String version) {
            requestedVersion = version;
            downloadVersion = version == null || version.isBlank() ? "0.44.0" : version;
            return download();
        }

        public void reset() {
            resets.incrementAndGet();
            if (state.phase() != Phase.APPLY_PENDING) state = new Snapshot(Phase.IDLE, "", 0, 0, "");
        }

        public CompletionStage<Snapshot> download() {
            downloads.incrementAndGet();
            if (failDownload) {
                state = new Snapshot(Phase.FAILED, downloadVersion, 0, 0, "Installation receipt is missing");
                stateChangeNotifier.run();
                return CompletableFuture.completedFuture(state);
            }
            if (pendingDownload != null) {
                state = downloadingState != null
                        ? downloadingState
                        : new Snapshot(Phase.DOWNLOADING, downloadVersion, 1_250_000, 10_000_000, "");
                stateChangeNotifier.run();
                return pendingDownload;
            }
            state = new Snapshot(Phase.STAGED, downloadVersion, 100, 100, "");
            stateChangeNotifier.run();
            return CompletableFuture.completedFuture(state);
        }

        public void cancel() {
            if (state.phase() == Phase.DOWNLOADING) state = new Snapshot(Phase.CANCELLED, downloadVersion, 0, 0, "");
            if (pendingDownload != null) pendingDownload.cancel(false);
        }

        public CompletionStage<Snapshot> installOnExit() {
            state = new Snapshot(
                    failQueue ? Phase.FAILED : Phase.APPLY_PENDING,
                    "0.44.0",
                    100,
                    100,
                    failQueue ? "Queue IO failure" : "");
            return CompletableFuture.completedFuture(state);
        }

        public Registration subscribe(Consumer<Snapshot> listener) {
            listener.accept(state);
            return () -> {};
        }
    }

    private static final class EmptyPlugins implements CorePluginManagement {
        public List<PluginInfo> plugins() {
            assertFalse(SwingUtilities.isEventDispatchThread());
            return List.of();
        }

        public OperationResult install() {
            return OperationResult.accepted("OK", "");
        }

        public OperationResult uninstall(String id) {
            return OperationResult.accepted("OK", "");
        }

        public OperationResult setEnabled(String id, boolean enabled) {
            return OperationResult.accepted("OK", "");
        }
    }

    @Test
    void missingRangeDoesNotPresentSingleReleaseAsUpgradeHistory() throws Exception {
        try (Fixture f = new Fixture(target -> List.of())) {
            f.discovery.notes = java.util.Map.of("en", "Single version");
            edt(() -> {
                f.window.render();
                return null;
            });
            await(() -> f.window.releaseNotesPane().getText().contains("updates.install.notes.fallback"));
            final String html = edt(() -> f.window.releaseNotesPane().getText());
            assertTrue(html.contains("updates.install.notes.fallback"));
            assertTrue(html.contains("Single version"));
            assertTrue(html.indexOf("updates.install.notes.fallback") < html.indexOf("Single version"));
        }
    }

    @Test
    void failedFrameworkRangeNotesFallsBackToManifestNotesWithNoticeAndCanRetry() throws Exception {
        final AtomicInteger attempts = new AtomicInteger();
        try (Fixture f = new Fixture(target -> List.of(), row -> "", (from, to, locale) -> {
            if (attempts.incrementAndGet() == 1) throw new IllegalStateException("offline");
            return Optional.of("### Added\n\n- Full range notes after retry");
        })) {
            f.discovery.notes = java.util.Map.of("en", "Cached manifest summary");
            edt(() -> {
                f.window.render();
                return null;
            });
            await(() -> f.window.releaseNotesPane().getText().contains("Cached manifest summary"));
            final String fallbackHtml = edt(() -> f.window.releaseNotesPane().getText());
            assertTrue(fallbackHtml.contains("updates.install.notes.fallback"));
            assertTrue(fallbackHtml.contains("Cached manifest summary"));
            edt(() -> {
                f.window.checkButton().doClick();
                return null;
            });
            await(() -> f.window.releaseNotesPane().getText().contains("Full range notes after retry"));
            assertFalse(edt(() -> f.window.releaseNotesPane().getText()).contains("updates.install.notes.fallback"));
        }
        try (Fixture f = new Fixture(target -> List.of(), row -> "", (from, to, locale) -> {
            throw new IllegalStateException("offline");
        })) {
            await(() -> f.window.releaseNotesPane().getText().contains("updates.install.notes.failed"));
            assertFalse(edt(() -> f.window.releaseNotesPane().getText()).contains("updates.install.notes.fallback"));
        }
    }

    @Test
    void hyperlinkActivationDelegatesToLinkOpenerAndShowsLocalizedErrorOnFailure() throws Exception {
        final List<String> opened = new ArrayList<>();
        final List<String> dialogs = new ArrayList<>();
        final AtomicBoolean allowOpen = new AtomicBoolean(true);
        try (Fixture f = new Fixture(
                target -> List.of(),
                row -> "",
                (from, to, locale) -> Optional.of("See [guide](https://example.com/guide)."),
                null,
                url -> {
                    opened.add(url);
                    return allowOpen.get();
                },
                (title, message) -> dialogs.add(title + "|" + message))) {
            await(() -> f.window.releaseNotesPane().getText().contains("https://example.com/guide"));
            final JEditorPane pane = edt(f.window::releaseNotesPane);
            assertTrue(edt(() -> pane.getHyperlinkListeners().length > 0));
            final URL httpsUrl = new URL("https://example.com/guide");
            edt(() -> {
                for (var listener : pane.getHyperlinkListeners()) {
                    listener.hyperlinkUpdate(new HyperlinkEvent(pane, HyperlinkEvent.EventType.ENTERED, httpsUrl));
                    listener.hyperlinkUpdate(new HyperlinkEvent(pane, HyperlinkEvent.EventType.ACTIVATED, httpsUrl));
                    listener.hyperlinkUpdate(new HyperlinkEvent(
                            pane, HyperlinkEvent.EventType.ACTIVATED, null, "https://example.com/fallback"));
                    listener.hyperlinkUpdate(new HyperlinkEvent(pane, HyperlinkEvent.EventType.ACTIVATED, null, "   "));
                }
                return null;
            });
            assertEquals(List.of("https://example.com/guide", "https://example.com/fallback"), opened);
            assertTrue(dialogs.isEmpty());

            allowOpen.set(false);
            edt(() -> {
                for (var listener : pane.getHyperlinkListeners()) {
                    listener.hyperlinkUpdate(new HyperlinkEvent(pane, HyperlinkEvent.EventType.ACTIVATED, httpsUrl));
                }
                return null;
            });
            assertEquals(List.of("common.turboism|plugins.details.open-failed"), dialogs);
        }

        final List<String> disallowedDialogs = new ArrayList<>();
        try (Fixture f = new Fixture(
                target -> List.of(),
                row -> "",
                (from, to, locale) -> Optional.of("Notes"),
                null,
                null,
                (title, message) -> disallowedDialogs.add(title + "|" + message))) {
            final JEditorPane pane = edt(f.window::releaseNotesPane);
            edt(() -> {
                for (var listener : pane.getHyperlinkListeners()) {
                    listener.hyperlinkUpdate(
                            new HyperlinkEvent(pane, HyperlinkEvent.EventType.ACTIVATED, null, "file:///etc/passwd"));
                }
                return null;
            });
            assertEquals(List.of("common.turboism|plugins.details.open-failed"), disallowedDialogs);
        }
    }

    @Test
    void compatibilityWarningRowsAppearAfterSelectableUpdatesWithDisabledCheckboxesAndExplanations() throws Exception {
        final PluginUpdateRow upToDate = new PluginUpdateRow(
                "up.to.date",
                "Current Plugin",
                "1.0.0",
                "",
                true,
                false,
                CoordinatedPluginUpdateService.CompatibilityStatus.UP_TO_DATE,
                "",
                List.of(),
                Optional.empty());
        final PluginUpdateRow thirdParty = new PluginUpdateRow(
                "third.party",
                "Custom Plugin",
                "2.0.0",
                "",
                true,
                false,
                CoordinatedPluginUpdateService.CompatibilityStatus.NOT_OFFICIAL,
                "Third-party plugin (catalog unmanaged)",
                List.of(),
                Optional.empty());
        final PluginUpdateRow incompatible = new PluginUpdateRow(
                "incompatible.plugin",
                "Legacy Plugin",
                "0.9.0",
                "",
                true,
                false,
                CoordinatedPluginUpdateService.CompatibilityStatus.TARGET_INCOMPATIBLE,
                "Current version does not support target framework API (0.44.0)",
                List.of(),
                Optional.empty());
        final PluginUpdateRow futureOnly = new PluginUpdateRow(
                "future.plugin",
                "Future Plugin",
                "1.2.0",
                "2.0.0",
                true,
                false,
                CoordinatedPluginUpdateService.CompatibilityStatus.FUTURE_ONLY,
                "Newer version requires target API only (rollback unsafe)",
                List.of(),
                Optional.empty());
        final AtomicInteger remoteNotesCalls = new AtomicInteger();
        try (Fixture f = new Fixture(
                target -> List.of(upToDate, thirdParty, incompatible, ROW, futureOnly),
                row -> {
                    remoteNotesCalls.incrementAndGet();
                    return "Remote plugin notes for " + row.pluginName();
                },
                (from, to, locale) -> Optional.of("Framework changes"))) {
            f.planned();
            assertEquals(5, edt(() -> f.window.pluginTable().getRowCount()));
            assertEquals(
                    "updates.list.framework", edt(() -> f.window.pluginTable().getValueAt(0, 1)));
            assertEquals("Demo", edt(() -> f.window.pluginTable().getValueAt(1, 1)));
            assertEquals("Custom Plugin", edt(() -> f.window.pluginTable().getValueAt(2, 1)));
            assertEquals("Legacy Plugin", edt(() -> f.window.pluginTable().getValueAt(3, 1)));
            assertEquals("Future Plugin", edt(() -> f.window.pluginTable().getValueAt(4, 1)));

            assertEquals(
                    "updates.plugins.status.dual_compatible",
                    edt(() -> f.window.pluginTable().getValueAt(1, 4)));
            assertEquals(
                    "updates.plugins.status.not_official",
                    edt(() -> f.window.pluginTable().getValueAt(2, 4)));
            assertEquals(
                    "updates.plugins.status.target_incompatible",
                    edt(() -> f.window.pluginTable().getValueAt(3, 4)));
            assertEquals(
                    "updates.plugins.status.future_only",
                    edt(() -> f.window.pluginTable().getValueAt(4, 4)));

            assertTrue(edt(() -> f.window.tableModel().isCellEditable(1, 0)));
            for (int row = 2; row <= 4; row++) {
                final int index = row;
                assertFalse(edt(() -> f.window.tableModel().isCellEditable(index, 0)));
                assertEquals(false, edt(() -> f.window.tableModel().getValueAt(index, 0)));
                final boolean rendererEnabled = edt(() -> f.window
                        .pluginTable()
                        .getCellRenderer(index, 0)
                        .getTableCellRendererComponent(f.window.pluginTable(), false, false, false, index, 0)
                        .isEnabled());
                assertFalse(rendererEnabled);
            }
            assertEquals(1, edt(() -> f.window.tableModel().selectedCount()));

            edt(() -> {
                f.window.pluginTable().setRowSelectionInterval(2, 2);
                return null;
            });
            await(() -> f.window.releaseNotesPane().getText().contains("updates.plugins.note.third_party_unmanaged"));
            assertTrue(
                    edt(() -> f.window.releaseNotesPane().getText()).contains("updates.plugins.status.not_official"));

            edt(() -> {
                f.window.pluginTable().setRowSelectionInterval(3, 3);
                return null;
            });
            await(() -> f.window
                    .releaseNotesPane()
                    .getText()
                    .contains("updates.plugins.note.target_api_incompatible_generic"));
            assertTrue(edt(() -> f.window.releaseNotesPane().getText())
                    .contains("updates.plugins.status.target_incompatible"));

            edt(() -> {
                f.window.pluginTable().setRowSelectionInterval(4, 4);
                return null;
            });
            await(() ->
                    f.window.releaseNotesPane().getText().contains("updates.plugins.note.future_only_rollback_unsafe"));
            assertTrue(edt(() -> f.window.releaseNotesPane().getText()).contains("updates.plugins.status.future_only"));
            assertEquals(0, remoteNotesCalls.get());
        }
    }

    @Test
    void compatibilityWarningRowsOnlyHideEmptyListPlaceholderAndKeepInstallDisabled() throws Exception {
        final PluginUpdateRow incompatible = new PluginUpdateRow(
                "incompatible.plugin",
                "Legacy Plugin",
                "0.9.0",
                "",
                true,
                false,
                CoordinatedPluginUpdateService.CompatibilityStatus.TARGET_INCOMPATIBLE,
                "Current version does not support target framework API",
                List.of(),
                Optional.empty());
        final PluginUpdateRow thirdParty = new PluginUpdateRow(
                "third.party",
                "Custom Plugin",
                "2.0.0",
                "",
                true,
                false,
                CoordinatedPluginUpdateService.CompatibilityStatus.NOT_OFFICIAL,
                "Third-party plugin",
                List.of(),
                Optional.empty());
        try (Fixture f = new Fixture(target -> List.of(incompatible, thirdParty))) {
            f.planned();
            f.discovery.target = null;
            edt(() -> {
                f.window.render();
                return null;
            });
            f.planned();
            assertEquals(2, edt(() -> f.window.pluginTable().getRowCount()));
            assertEquals("", edt(() -> f.window.emptyListLabel().getText()));
            assertEquals(0, edt(() -> f.window.tableModel().selectedCount()));
            assertFalse(edt(() -> f.window.installButton().isEnabled()));
        }
    }

    @Test
    void allSixLocaleBundlesDefineFallbackNotesNotice() throws Exception {
        final List<String> bundles = List.of(
                "META-INF/turboism/i18n/messages.properties",
                "META-INF/turboism/i18n/messages_en.properties",
                "META-INF/turboism/i18n/messages_ja.properties",
                "META-INF/turboism/i18n/messages_ko.properties",
                "META-INF/turboism/i18n/messages_zh_Hans.properties",
                "META-INF/turboism/i18n/messages_zh_Hant.properties");
        for (String bundle : bundles) {
            final Properties props = new Properties();
            try (var stream = FrameworkUpdatesWindow.class.getClassLoader().getResourceAsStream(bundle)) {
                assertNotNull(stream, "Missing bundle: " + bundle);
                props.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            }
            final String value = props.getProperty("updates.install.notes.fallback");
            assertNotNull(value, "Missing updates.install.notes.fallback in " + bundle);
            assertFalse(value.isBlank(), "Blank updates.install.notes.fallback in " + bundle);
            final String nightlyLabel = props.getProperty("updates.channel.nightly");
            assertNotNull(nightlyLabel, "Missing updates.channel.nightly in " + bundle);
            assertFalse(nightlyLabel.isBlank(), "Blank updates.channel.nightly in " + bundle);
        }
    }

    @Test
    void nightlyFrameworkRowRendersDiscoveryNotesWithoutStructuredChangelogRequest() throws Exception {
        final String nightlyTarget = "0.70.20-0.nightly.250";
        final List<String> requestedTargets = new java.util.concurrent.CopyOnWriteArrayList<>();
        try (Fixture f = new Fixture(target -> List.of(), row -> "", (from, to, locale) -> {
            requestedTargets.add(to);
            return Optional.empty();
        })) {
            f.planned();
            f.discovery.stored = new CoreUpdateService.Preferences(false, CoreUpdateService.CHANNEL_NIGHTLY);
            f.discovery.target = nightlyTarget;
            f.discovery.notes = java.util.Map.of("en", "### Nightly snapshot\n\n- Included commit summary");
            edt(() -> {
                f.window.render();
                return null;
            });
            await(() -> f.window.releaseNotesPane().getText().contains("Nightly snapshot"));
            final String rendered = edt(() -> f.window.releaseNotesPane().getText());
            assertTrue(rendered.contains("Included commit summary"));
            assertFalse(rendered.contains("notes.failed"));
            assertFalse(requestedTargets.contains(nightlyTarget));
        }
    }

    @Test
    void frameworkRowLoadsStructuredRangeNotesBetweenCurrentAndTargetVersions() throws Exception {
        final AtomicReference<String> requestedRange = new AtomicReference<>();
        try (Fixture f = new Fixture(target -> List.of(), row -> "", (from, to, locale) -> {
            requestedRange.set(from + "->" + to + ":" + locale.getLanguage());
            return Optional.of("### Added\n\n- Range change between " + from + " and " + to + ".");
        })) {
            f.planned();
            await(() -> f.window.releaseNotesPane().getText().contains("Range change between"));
            assertTrue(requestedRange.get().contains("->"));
            assertTrue(edt(() -> f.window.releaseNotesPane().getText()).contains("Range change between"));
        }
    }

    @Test
    void pendingReviewCoordinatedUpdateExceptionFormatsWithoutRawPrefix() throws Exception {
        try (Fixture f = new Fixture(target -> {
            throw new CoordinatedPluginUpdateService.CoordinatedUpdateException(
                    CoordinatedPluginUpdateService.CoordinatedUpdateException.CODE_PENDING_REVIEW_REQUIRED,
                    "Pending plugin changes require review before coordinated update");
        })) {
            await(() -> f.window.currentPlanState() == FrameworkUpdatesWindow.PlanState.PLAN_FAILED);
            final String detail = edt(f.window::currentDetailText);
            assertTrue(detail.contains("updates.error.pending_review"), detail);
            assertFalse(detail.contains("PLUGIN_PENDING_REVIEW_REQUIRED"), detail);
            assertFalse(detail.contains("Pending plugin changes require review"), detail);
        }
    }

    @Test
    void failureFormatterMapsLocalCachePermissionDiskVerificationAndBusyErrors() {
        assertEquals(
                "updates.error.permission",
                UpdateFailureFormatter.formatMessage(
                        I18N, "Cache is not private: resources (owner=HOST\\User, principal=Everyone)"));
        assertEquals(
                "updates.error.permission",
                UpdateFailureFormatter.format(I18N, new java.nio.file.AccessDeniedException("resources")));
        assertEquals(
                "updates.error.cache",
                UpdateFailureFormatter.formatMessage(I18N, "Unsafe cache file (missing): owner"));
        assertEquals(
                "updates.error.disk_space",
                UpdateFailureFormatter.formatMessage(
                        I18N, "Cache quota or disk space exhausted; pinned/unknown data preserved"));
        assertEquals(
                "updates.error.verification",
                UpdateFailureFormatter.formatMessage(I18N, "Trusted old installation evidence no longer matches"));
        assertEquals("updates.error.busy", UpdateFailureFormatter.formatMessage(I18N, "Cache writer already active"));
    }

    @Test
    void loadPlannedPluginNotesPrefersCatalogV2ChangelogForOfficialAndThirdPartyAndFallsBackForOfficial() {
        final String sha = "a".repeat(40);
        final var artifact = new dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact(
                "application/java-archive",
                "demo.jar",
                "https://github.com/turboism/Turboism/releases/download/v1.1.0/demo.jar",
                "0".repeat(64),
                "1".repeat(64),
                128L);
        final var release = new dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease(
                "1.1.0",
                "stable",
                "active",
                java.time.Instant.now(),
                "workflow",
                List.of(),
                "[0.67.0,1.0.0)",
                false,
                List.of(),
                List.of("windows-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/Turboism/releases/tag/v1.1.0",
                Optional.of(sha),
                artifact,
                false);
        final var thirdPartyPlugin = new dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin(
                "com.community.helper",
                "helper",
                "Community Helper",
                "Summary",
                "community",
                "Alice",
                "MIT",
                "https://github.com/alice/helper",
                "https://github.com/alice/helper/issues",
                java.util.Map.of(),
                List.of(release));
        final var officialPlugin = new dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin(
                "dev.turboism.plugin.demo",
                "demo",
                "Official Demo",
                "Summary",
                "official",
                "Turboism",
                "MIT",
                dev.turboism.internal.TurboismEndpoints.GITHUB_REPO_URL,
                dev.turboism.internal.TurboismEndpoints.GITHUB_REPO_URL + "/issues",
                java.util.Map.of(),
                List.of(release));
        final var thirdPartyRow = new PluginUpdateRow(
                thirdPartyPlugin.id(),
                "Community Helper",
                "1.0.0",
                "1.1.0",
                false,
                true,
                CoordinatedPluginUpdateService.CompatibilityStatus.DUAL_COMPATIBLE,
                "",
                List.of(),
                Optional.of(new dev.turboism.pluginmanagement.PluginAutoUpdatePlanner.PlannedUpdate(
                        thirdPartyPlugin, release, PluginVersion.parse("1.0.0"), PluginVersion.parse("1.1.0"))));
        final var officialRow = new PluginUpdateRow(
                officialPlugin.id(),
                "Official Demo",
                "1.0.0",
                "1.1.0",
                true,
                true,
                CoordinatedPluginUpdateService.CompatibilityStatus.DUAL_COMPATIBLE,
                "",
                List.of(),
                Optional.of(new dev.turboism.pluginmanagement.PluginAutoUpdatePlanner.PlannedUpdate(
                        officialPlugin, release, PluginVersion.parse("1.0.0"), PluginVersion.parse("1.1.0"))));

        // 1. Both third-party and official plugins prefer catalog v2 changelog when present.
        final PluginCatalogClient catalogHasBoth = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                java.time.Duration.ofSeconds(5),
                uri -> {
                    final String path = uri.getPath();
                    if (path.endsWith("/generations/00000042/changelogs/com.community.helper/1.1.0/CHANGELOG.md")) {
                        return mockHttpResponse(uri, 200, "## 1.1.0\n\n- Third-party catalog changelog.");
                    }
                    if (path.endsWith("/generations/00000042/changelogs/dev.turboism.plugin.demo/1.1.0/CHANGELOG.md")) {
                        return mockHttpResponse(uri, 200, "## 1.1.0\n\n- Official catalog changelog.");
                    }
                    return mockHttpResponse(uri, 404, "");
                });
        assertEquals(
                "## 1.1.0\n\n- Third-party catalog changelog.",
                FrameworkUpdatesWindow.loadPlannedPluginNotes(catalogHasBoth, 42L, thirdPartyRow, Locale.ENGLISH));
        assertEquals(
                "## 1.1.0\n\n- Official catalog changelog.",
                FrameworkUpdatesWindow.loadPlannedPluginNotes(catalogHasBoth, 42L, officialRow, Locale.ENGLISH));

        // 2. When catalog v2 changelog is missing (404), official falls back to fetchReleaseNotes, third-party is
        // empty.
        final PluginCatalogClient catalogMissingWithGithubFallback = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                java.time.Duration.ofSeconds(5),
                uri -> {
                    if (uri.getPath().endsWith("/plugins/demo/README.md")) {
                        return mockHttpResponse(
                                uri,
                                200,
                                "# Demo\n\n## Changelog\n\n### 1.1.0\n- Official GitHub fallback note.\n\n### 1.0.0\n- Initial.");
                    }
                    return mockHttpResponse(uri, 404, "");
                });
        final String officialFallback = FrameworkUpdatesWindow.loadPlannedPluginNotes(
                catalogMissingWithGithubFallback, 42L, officialRow, Locale.ENGLISH);
        assertTrue(officialFallback.contains("Official GitHub fallback note."), officialFallback);
        assertEquals(
                "",
                FrameworkUpdatesWindow.loadPlannedPluginNotes(
                        catalogMissingWithGithubFallback, 42L, thirdPartyRow, Locale.ENGLISH));
    }

    private static java.net.HttpURLConnection mockHttpResponse(
            final java.net.URI uri, final int status, final String body) throws java.io.IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return new java.net.HttpURLConnection(uri.toURL()) {
            @Override
            public void connect() {}

            @Override
            public void disconnect() {}

            @Override
            public boolean usingProxy() {
                return false;
            }

            @Override
            public int getResponseCode() {
                return status;
            }

            @Override
            public java.io.InputStream getInputStream() {
                return new java.io.ByteArrayInputStream(bytes);
            }

            @Override
            public java.io.InputStream getErrorStream() {
                return new java.io.ByteArrayInputStream(bytes);
            }
        };
    }
}
