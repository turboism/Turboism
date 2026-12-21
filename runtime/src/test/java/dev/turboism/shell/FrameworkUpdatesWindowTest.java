package dev.turboism.shell;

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
import dev.turboism.test.plugin.FakePluginContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import java.util.jar.*;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** UI orchestration with injected services; signed catalog/JAR integration is tested separately. */
class FrameworkUpdatesWindowTest {
    @TempDir
    Path home;

    private static final String ID = "dev.turboism.plugin.demo";
    private static final int CENTER_TOLERANCE_PX = 2;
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

    private static void await(Callable<Boolean> condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < until) {
            if (edt(condition)) return;
            Thread.sleep(10);
        }
        fail("Timed out waiting for UI state");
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
            if (versions != null) discovery.versions = versions;
            window = edt(() -> new FrameworkUpdatesWindow(
                    I18N, discovery, new EmptyPlugins(), service, planner, nanos::get, notes, frameworkNotes));
            edt(() -> {
                window.show();
                return null;
            });
        }

        void planned() throws Exception {
            await(() -> window.currentPlanState() == FrameworkUpdatesWindow.PlanState.PLANNED);
        }

        void download() throws Exception {
            edt(window::triggerDownload).get(10, TimeUnit.SECONDS);
        }

        public void close() throws Exception {
            edt(() -> {
                window.close();
                return null;
            });
            await(() -> !PluginUpdateGate.isHeld(home));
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
            edt(() -> {
                SwingUtilities.getRoot(message).validate();
                return null;
            });
            final java.awt.Component region = edt(tableScroll::getParent);
            final java.awt.Rectangle area =
                    edt(() -> new java.awt.Rectangle(0, 0, region.getWidth(), region.getHeight()));
            final java.awt.Rectangle placed =
                    edt(() -> SwingUtilities.convertRectangle(message.getParent(), message.getBounds(), region));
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
            assertEquals(2, edt(() -> f.window.channelSelector().getItemCount()));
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

    @Test
    void progressFillsTheHeaderBetweenChannelAndVersionAtMinimumSize() throws Exception {
        try (Fixture f = new Fixture(target -> List.of(), List.of(new CoreUpdateService.VersionOption("0.44.0", 1)))) {
            f.planned();
            await(() -> f.window.versionRow().isVisible());
            final java.awt.Component root = edt(() -> {
                final var laid = (javax.swing.JFrame) SwingUtilities.getRoot(f.window.channelSelector());
                assertEquals(IDLE_TITLE, laid.getTitle());
                assertFalse(f.window.progressBar().isVisible());
                laid.setSize(laid.getMinimumSize());
                laid.validate();
                return laid;
            });
            final java.awt.Rectangle channel = edt(() -> SwingUtilities.convertRectangle(
                    f.window.channelSelector().getParent(),
                    f.window.channelSelector().getBounds(),
                    root));
            final java.awt.Rectangle target = edt(() -> SwingUtilities.convertRectangle(
                    f.window.versionSelector().getParent(),
                    f.window.versionSelector().getBounds(),
                    root));
            final java.awt.Rectangle versionBlock = edt(() -> SwingUtilities.convertRectangle(
                    f.window.versionRow().getParent(), f.window.versionRow().getBounds(), root));
            f.framework.pendingDownload = new CompletableFuture<>();
            final var pending = edt(f.window::triggerDownload);
            await(() -> f.framework.snapshot().phase() == CoreFrameworkUpdates.Phase.DOWNLOADING);
            edt(() -> {
                root.validate();
                assertTrue(f.window.progressBar().isShowing());
                assertEquals(
                        channel,
                        SwingUtilities.convertRectangle(
                                f.window.channelSelector().getParent(),
                                f.window.channelSelector().getBounds(),
                                root));
                assertEquals(
                        versionBlock,
                        SwingUtilities.convertRectangle(
                                f.window.versionRow().getParent(),
                                f.window.versionRow().getBounds(),
                                root));
                return null;
            });
            final java.awt.Rectangle bar = edt(() -> SwingUtilities.convertRectangle(
                    f.window.progressBar().getParent(), f.window.progressBar().getBounds(), root));
            assertEquals(channel.getCenterY(), target.getCenterY(), CENTER_TOLERANCE_PX, "one header line");
            assertEquals(channel.getCenterY(), bar.getCenterY(), CENTER_TOLERANCE_PX);
            assertTrue(channel.getMaxX() < bar.getX());
            assertTrue(bar.getMaxX() < versionBlock.getX());
            assertTrue(bar.width >= edt(() -> f.window.progressBar().getPreferredSize().width));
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
                return CompletableFuture.completedFuture(state);
            }
            if (pendingDownload != null) {
                state = downloadingState != null
                        ? downloadingState
                        : new Snapshot(Phase.DOWNLOADING, downloadVersion, 1_250_000, 10_000_000, "");
                return pendingDownload;
            }
            state = new Snapshot(Phase.STAGED, downloadVersion, 100, 100, "");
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
            await(() -> f.window.releaseNotesPane().getText().contains("notes.failed"));
            assertFalse(edt(() -> f.window.releaseNotesPane().getText()).contains("Single version"));
        }
    }

    @Test
    void frameworkRowLoadsStructuredRangeNotesBetweenCurrentAndTargetVersions() throws Exception {
        final AtomicReference<String> requestedRange = new AtomicReference<>();
        try (Fixture f = new Fixture(target -> List.of(), row -> "", (from, to, locale) -> {
            requestedRange.set(from + "->" + to + ":" + locale.getLanguage());
            return Optional.of("### Added\n\n- Range change between " + from + " and " + to + ".");
        })) {
            await(() -> f.window.releaseNotesPane().getText().contains("Range change between"));
            assertTrue(requestedRange.get().contains("->"));
            assertTrue(f.window.releaseNotesPane().getText().contains("Range change between"));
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
}
