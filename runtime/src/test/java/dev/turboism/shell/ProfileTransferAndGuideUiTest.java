package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.config.ProfileBundle;
import dev.turboism.config.ProfileBundleService;
import dev.turboism.config.RuntimeConfigKeys;
import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.settings.SettingsContributionSource;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProfileTransferAndGuideUiTest {

    private static final List<String> I18N_BUNDLES = List.of(
            "/META-INF/turboism/i18n/messages.properties",
            "/META-INF/turboism/i18n/messages_en.properties",
            "/META-INF/turboism/i18n/messages_ja.properties",
            "/META-INF/turboism/i18n/messages_ko.properties",
            "/META-INF/turboism/i18n/messages_zh_Hans.properties",
            "/META-INF/turboism/i18n/messages_zh_Hant.properties");

    private static final List<String> REQUIRED_NEW_KEYS = List.of(
            "settings.export-profile",
            "settings.export-profile.tooltip",
            "settings.import-profile",
            "settings.import-profile.tooltip",
            "settings.profile.home-unavailable",
            "settings.profile.preview.title",
            "settings.profile.preview.apply",
            "settings.profile.preview.cancel",
            "settings.profile.preview.open-market",
            "settings.profile.preview.restart-required",
            "settings.profile.error.profile-symlink-rejected",
            "settings.profile.error.profile-too-large",
            "settings.profile.error.profile-path-traversal",
            "settings.profile.error.profile-unsupported-schema",
            "guide.action.import-profile",
            "guide.plugins.restart-required",
            "guide.plugins.empty",
            "guide.plugins.toggle-failed");

    @TempDir
    Path tempDir;

    @Test
    void allNewLocalizationKeysExistAcrossEverySupportedLocale() throws Exception {
        for (String resource : I18N_BUNDLES) {
            final Properties props = new Properties();
            try (InputStream stream = ProfileTransferAndGuideUiTest.class.getResourceAsStream(resource)) {
                assertNotNull(stream, "Missing i18n bundle: " + resource);
                props.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            }
            for (String key : REQUIRED_NEW_KEYS) {
                final String value = props.getProperty(key);
                assertNotNull(value, "Missing key " + key + " in " + resource);
                assertFalse(value.isBlank(), "Blank value for " + key + " in " + resource);
            }
        }
    }

    @Test
    void maintenanceTabContainsExportAndImportButtonsAndConflictPreviewModalRendersDiffs() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI verification requires a display");
        final PluginLocalization i18n = loadEnglishLocalization();
        final Path sourceHome = tempDir.resolve("source-home");
        final Path destHome = tempDir.resolve("dest-home");
        Files.createDirectories(sourceHome.resolve("config/turboism.demo"));
        Files.createDirectories(destHome);

        final RuntimeConfigRepository sourceRepo = new RuntimeConfigRepository(sourceHome, ignored -> {});
        sourceRepo.update(root -> {
            root.put(RuntimeConfigKeys.LOCALE, "ja");
            root.put(RuntimeConfigKeys.LOG_LEVEL, "DEBUG");
            root.putArray(RuntimeConfigKeys.DISABLED_PLUGINS)
                    .add("turboism.demo")
                    .add("turboism.missing");
            return root;
        });
        Files.writeString(
                sourceHome.resolve("config/turboism.demo/settings.json"), "{\"grid\":true}", StandardCharsets.UTF_8);

        final Path bundle = tempDir.resolve("team-profile.zip");
        new ProfileBundleService(sourceHome, sourceRepo)
                .exportToZip(
                        bundle,
                        new ProfileBundle.KeybindingDelta(
                                Map.of("turboism.demo\0toggle", "BOUND:Ctrl+Shift+T"), Map.of(), Map.of(), List.of()));

        final StubPluginManagement plugins = new StubPluginManagement(List.of(
                plugin("turboism.core", "Core", "system", true, true),
                plugin("turboism.demo", "ArtMesh Mirror", "modeling", false, true)));
        final AtomicInteger marketOpens = new AtomicInteger();

        final AtomicReference<JDialog> settingsDialogRef = new AtomicReference<>();
        final AtomicReference<JDialog> previewDialogRef = new AtomicReference<>();
        final ShellWindowHost host = new ShellWindowHost();
        try {
            final SettingsWindows windows = new SettingsWindows(
                    host,
                    i18n,
                    stubSettingsService(),
                    SettingsContributionSource.empty(),
                    plugins,
                    KeybindingService.unavailable(),
                    () -> {},
                    Optional.of(destHome),
                    marketOpens::incrementAndGet);

            SwingUtilities.invokeAndWait(() -> {
                final JDialog settingsDialog = windows.createSettingsDialog();
                settingsDialogRef.set(settingsDialog);
                final JTabbedPane tabs = findFirst(settingsDialog, JTabbedPane.class);
                assertNotNull(tabs);
                tabs.setSelectedIndex(tabs.getTabCount() - 1);
                assertNotNull(findButton(settingsDialog, i18n.text(SettingsWindows.EXPORT_PROFILE_LABEL_KEY)));
                assertNotNull(findButton(settingsDialog, i18n.text(SettingsWindows.IMPORT_PROFILE_LABEL_KEY)));

                settingsDialog.setVisible(true);
                captureScreenshot(settingsDialog, Path.of("/tmp/settings-maintenance-profile.png"));
                settingsDialog.setVisible(false);
            });

            final ProfileBundle.ImportPreview preview =
                    windows.profileTransferController().previewImport(bundle);
            assertTrue(preview.restartRequired());
            assertEquals(List.of("turboism.missing"), preview.missingPlugins());

            SwingUtilities.invokeAndWait(() -> {
                final boolean[] accepted = {false};
                final JDialog previewDialog =
                        windows.profileTransferController().createPreviewDialog(null, preview, accepted);
                previewDialogRef.set(previewDialog);
                final JLabel bannerLabel = findFirst(previewDialog, JLabel.class);
                assertNotNull(bannerLabel);
                assertTrue(bannerLabel.getText().contains("Restart required"));
                final JTextArea area = findFirst(previewDialog, JTextArea.class);
                assertNotNull(area);
                assertTrue(area.getText().contains("locale"));
                assertTrue(area.getText().contains("turboism.missing"));
                assertTrue(area.getText().contains("ArtMesh Mirror"));

                final JButton marketButton =
                        findButton(previewDialog, i18n.text(ProfileTransferController.PREVIEW_OPEN_MARKET_KEY));
                assertNotNull(marketButton, "Missing plugins must offer a direct Open Plugin Market button");
                marketButton.doClick();
                assertEquals(1, marketOpens.get());

                previewDialog.setModal(false);
                previewDialog.setVisible(true);
                captureScreenshot(previewDialog, Path.of("/tmp/profile-import-conflict-preview.png"));
                previewDialog.setVisible(false);
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (previewDialogRef.get() != null) previewDialogRef.get().dispose();
                if (settingsDialogRef.get() != null) settingsDialogRef.get().dispose();
            });
            host.close();
        }
    }

    @Test
    void interactiveGuideGroupsPluginsByCategoryPersistsTogglesAndTriggersImport() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI verification requires a display");
        final PluginLocalization i18n = loadEnglishLocalization();
        final StubPluginManagement plugins = new StubPluginManagement(List.of(
                plugin("turboism.core", "Core", "system", true, true),
                plugin("turboism.artmesh-mirror", "ArtMesh Mirror", "modeling", false, true),
                plugin("turboism.command-palette", "Command Palette", "workflow", false, false),
                plugin("turboism.ui-theme", "UI Theme", "appearance", false, true)));
        final AtomicInteger importCalls = new AtomicInteger();
        final AtomicInteger dismissals = new AtomicInteger();

        final AtomicReference<GuideWindow> guideRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> guideRef.set(
                new GuideWindow(i18n, plugins, importCalls::incrementAndGet, dismissals::incrementAndGet)));
        final GuideWindow guide = guideRef.get();
        try {
            SwingUtilities.invokeAndWait(() -> {
                guide.show();
                guide.showPage(1);
            });
            final TurboismCardPageView pluginsPage = guide.pageViews().get(1);

            SwingUtilities.invokeAndWait(() -> {
                final List<JLabel> labels = findAll(pluginsPage, JLabel.class);
                assertTrue(labels.stream().anyMatch(l -> l.getText().equals(i18n.text("plugin.category.modeling"))));
                assertTrue(labels.stream().anyMatch(l -> l.getText().equals(i18n.text("plugin.category.workflow"))));
                assertTrue(labels.stream().anyMatch(l -> l.getText().equals(i18n.text("plugin.category.appearance"))));

                final List<JCheckBox> boxes = findAll(pluginsPage, JCheckBox.class);
                assertEquals(3, boxes.size(), "core plugin must be excluded from starter checklist");

                final JCheckBox paletteBox = boxes.stream()
                        .filter(b -> "turboism.command-palette".equals(b.getActionCommand()))
                        .findFirst()
                        .orElseThrow();
                assertFalse(paletteBox.isSelected());
                paletteBox.doClick();
                assertTrue(paletteBox.isSelected());
                assertEquals(Boolean.TRUE, plugins.enabledStates.get("turboism.command-palette"));

                final JButton importBtn = findButton(pluginsPage, i18n.text(GuideWindow.IMPORT_PROFILE_BUTTON_KEY));
                assertNotNull(importBtn);
                importBtn.doClick();
                assertEquals(1, importCalls.get());

                captureScreenshot(pluginsPage, Path.of("/tmp/guide-interactive-plugins.png"));
                guide.close();
            });
            assertEquals(1, dismissals.get());
        } finally {
            SwingUtilities.invokeAndWait(guide::dispose);
        }
    }

    @Test
    void exportProfileFromPathRunsIoOffEdtDisablesButtonsBlocksReentryAndNotifiesOnEdt() throws Exception {
        final PluginLocalization i18n = loadEnglishLocalization();
        final Path sourceHome = tempDir.resolve("export-home");
        Files.createDirectories(sourceHome);
        final RuntimeConfigRepository repo = new RuntimeConfigRepository(sourceHome, ignored -> {});
        repo.update(root -> {
            root.put(RuntimeConfigKeys.LOCALE, "ja");
            return root;
        });

        final Path exportTarget = tempDir.resolve("exported-profile.zip");
        final CountDownLatch workerEntered = new CountDownLatch(1);
        final CountDownLatch releaseWorker = new CountDownLatch(1);
        final CountDownLatch dialogShown = new CountDownLatch(1);
        final AtomicBoolean workerWasEdt = new AtomicBoolean(true);
        final AtomicReference<String> workerThreadName = new AtomicReference<>();
        final AtomicBoolean dialogWasEdt = new AtomicBoolean(false);
        final AtomicReference<String> dialogMessage = new AtomicReference<>();
        final List<Boolean> busyEvents = new CopyOnWriteArrayList<>();

        final ExecutorService lane =
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-profile-transfer"));
        final Executor instrumented = task -> lane.execute(() -> {
            workerWasEdt.set(SwingUtilities.isEventDispatchThread());
            workerThreadName.set(Thread.currentThread().getName());
            workerEntered.countDown();
            try {
                assertTrue(releaseWorker.await(5, TimeUnit.SECONDS), "timed out waiting to release export worker");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            task.run();
        });

        try {
            final ProfileTransferController controller = new ProfileTransferController(
                    i18n,
                    new StubPluginManagement(List.of()),
                    KeybindingService.unavailable(),
                    Optional.of(sourceHome),
                    () -> {},
                    ignored -> {},
                    instrumented,
                    () -> false,
                    busyEvents::add,
                    new ProfileTransferController.DialogHost() {
                        @Override
                        public void showMessage(final Window owner, final String title, final String message) {
                            dialogWasEdt.set(SwingUtilities.isEventDispatchThread());
                            dialogMessage.set(message);
                            dialogShown.countDown();
                        }

                        @Override
                        public void showError(final Window owner, final String title, final String message) {
                            dialogShown.countDown();
                            throw new AssertionError("Unexpected export error: " + message);
                        }

                        @Override
                        public boolean confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            throw new AssertionError("Export must not open import preview");
                        }
                    });

            final AtomicBoolean started = new AtomicBoolean();
            final AtomicBoolean reentrantExport = new AtomicBoolean(true);
            final AtomicBoolean reentrantImport = new AtomicBoolean(true);
            SwingUtilities.invokeAndWait(() -> {
                started.set(controller.exportProfileFromPath(null, exportTarget, false));
                reentrantExport.set(controller.exportProfileFromPath(null, exportTarget, false));
                reentrantImport.set(controller.importProfileFromPath(null, exportTarget));
            });

            assertTrue(started.get(), "initial export must start");
            assertFalse(reentrantExport.get(), "reentrant export while in progress must be ignored");
            assertFalse(reentrantImport.get(), "reentrant import while export is in progress must be ignored");
            assertTrue(workerEntered.await(5, TimeUnit.SECONDS), "export worker must start off EDT");
            assertFalse(workerWasEdt.get(), "export I/O must run off the Swing EDT");
            assertEquals("turboism-profile-transfer", workerThreadName.get());
            assertTrue(controller.isTransferInProgress(), "transfer must remain marked busy while worker runs");
            assertEquals(List.of(Boolean.TRUE), busyEvents);

            releaseWorker.countDown();
            assertTrue(dialogShown.await(5, TimeUnit.SECONDS), "export completion dialog must be triggered");
            // Flush EDT so finally block completes after dialog callback.
            SwingUtilities.invokeAndWait(() -> {});

            assertTrue(dialogWasEdt.get(), "export completion dialog must run on Swing EDT");
            assertNotNull(dialogMessage.get());
            assertTrue(Files.exists(exportTarget) && Files.size(exportTarget) > 0, "exported zip must be written");
            assertFalse(controller.isTransferInProgress(), "busy flag must clear after export completes");
            assertEquals(List.of(Boolean.TRUE, Boolean.FALSE), busyEvents);
        } finally {
            releaseWorker.countDown();
            lane.shutdownNow();
        }
    }

    @Test
    void importProfileFromPathRunsTwoStageIoOffEdtAndUiCallbacksOnEdt() throws Exception {
        final PluginLocalization i18n = loadEnglishLocalization();
        final Path sourceHome = tempDir.resolve("import-source");
        final Path destHome = tempDir.resolve("import-dest");
        Files.createDirectories(sourceHome);
        Files.createDirectories(destHome);

        final RuntimeConfigRepository sourceRepo = new RuntimeConfigRepository(sourceHome, ignored -> {});
        sourceRepo.update(root -> {
            root.put(RuntimeConfigKeys.LOCALE, "ja");
            return root;
        });
        final Path bundle = tempDir.resolve("two-stage-profile.zip");
        new ProfileBundleService(sourceHome, sourceRepo)
                .exportToZip(bundle, new ProfileBundle.KeybindingDelta(Map.of(), Map.of(), Map.of(), List.of()));

        final List<Boolean> workerEdtFlags = new CopyOnWriteArrayList<>();
        final List<String> workerThreads = new CopyOnWriteArrayList<>();
        final AtomicBoolean previewOnEdt = new AtomicBoolean(false);
        final AtomicBoolean appliedOnEdt = new AtomicBoolean(false);
        final AtomicBoolean messageOnEdt = new AtomicBoolean(false);
        final CountDownLatch completed = new CountDownLatch(1);
        final List<Boolean> busyEvents = new CopyOnWriteArrayList<>();

        final ExecutorService lane =
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-profile-transfer"));
        final Executor instrumented = task -> lane.execute(() -> {
            workerEdtFlags.add(SwingUtilities.isEventDispatchThread());
            workerThreads.add(Thread.currentThread().getName());
            task.run();
        });

        try {
            final ProfileTransferController controller = new ProfileTransferController(
                    i18n,
                    new StubPluginManagement(List.of()),
                    KeybindingService.unavailable(),
                    Optional.of(destHome),
                    () -> {},
                    ignored -> appliedOnEdt.set(SwingUtilities.isEventDispatchThread()),
                    instrumented,
                    () -> false,
                    busyEvents::add,
                    new ProfileTransferController.DialogHost() {
                        @Override
                        public void showMessage(final Window owner, final String title, final String message) {
                            messageOnEdt.set(SwingUtilities.isEventDispatchThread());
                            completed.countDown();
                        }

                        @Override
                        public void showError(final Window owner, final String title, final String message) {
                            completed.countDown();
                            throw new AssertionError("Unexpected import error: " + message);
                        }

                        @Override
                        public boolean confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            previewOnEdt.set(SwingUtilities.isEventDispatchThread());
                            return true;
                        }
                    });

            final AtomicBoolean started = new AtomicBoolean();
            SwingUtilities.invokeAndWait(() -> started.set(controller.importProfileFromPath(null, bundle)));
            assertTrue(started.get());
            assertTrue(completed.await(5, TimeUnit.SECONDS), "two-stage import must complete");
            SwingUtilities.invokeAndWait(() -> {});

            assertEquals(List.of(Boolean.FALSE, Boolean.FALSE), workerEdtFlags, "both stages must run off EDT");
            assertEquals(
                    List.of("turboism-profile-transfer", "turboism-profile-transfer"),
                    workerThreads,
                    "both stages must run on the dedicated serial lane");
            assertTrue(previewOnEdt.get(), "preview dialog must open on EDT");
            assertTrue(appliedOnEdt.get(), "onImportApplied must run on EDT");
            assertTrue(messageOnEdt.get(), "completion message must show on EDT");
            assertFalse(controller.isTransferInProgress(), "busy flag must clear after apply");
            assertEquals(List.of(Boolean.TRUE, Boolean.FALSE), busyEvents);
            assertEquals(
                    "ja",
                    new RuntimeConfigRepository(destHome, ignored -> {})
                            .read()
                            .path(RuntimeConfigKeys.LOCALE)
                            .asText(),
                    "imported settings must be persisted to destination home");
        } finally {
            lane.shutdownNow();
        }
    }

    @Test
    void importCancellationAndStageFailuresAlwaysResetBusyState() throws Exception {
        final PluginLocalization i18n = loadEnglishLocalization();
        final Path sourceHome = tempDir.resolve("cancel-source");
        final Path destHome = tempDir.resolve("cancel-dest");
        Files.createDirectories(sourceHome);
        Files.createDirectories(destHome);

        final RuntimeConfigRepository sourceRepo = new RuntimeConfigRepository(sourceHome, ignored -> {});
        sourceRepo.update(root -> {
            root.put(RuntimeConfigKeys.LOCALE, "ko");
            return root;
        });
        final Path validBundle = tempDir.resolve("valid-profile.zip");
        new ProfileBundleService(sourceHome, sourceRepo)
                .exportToZip(validBundle, new ProfileBundle.KeybindingDelta(Map.of(), Map.of(), Map.of(), List.of()));

        final ExecutorService lane =
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-profile-transfer"));
        try {
            // 1. User cancels preview dialog.
            final CountDownLatch previewShown = new CountDownLatch(1);
            final AtomicInteger appliedCount = new AtomicInteger();
            final List<Boolean> cancelBusyEvents = new CopyOnWriteArrayList<>();
            final ProfileTransferController cancelController = new ProfileTransferController(
                    i18n,
                    new StubPluginManagement(List.of()),
                    KeybindingService.unavailable(),
                    Optional.of(destHome),
                    () -> {},
                    ignored -> appliedCount.incrementAndGet(),
                    lane,
                    () -> false,
                    cancelBusyEvents::add,
                    new ProfileTransferController.DialogHost() {
                        @Override
                        public void showMessage(final Window owner, final String title, final String message) {
                            throw new AssertionError("Cancelled import must not show success dialog");
                        }

                        @Override
                        public void showError(final Window owner, final String title, final String message) {
                            throw new AssertionError("Cancelled import must not show error dialog");
                        }

                        @Override
                        public boolean confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            previewShown.countDown();
                            return false;
                        }
                    });
            SwingUtilities.invokeAndWait(() -> assertTrue(cancelController.importProfileFromPath(null, validBundle)));
            assertTrue(previewShown.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            assertEquals(0, appliedCount.get());
            assertFalse(cancelController.isTransferInProgress());
            assertEquals(List.of(Boolean.TRUE, Boolean.FALSE), cancelBusyEvents);

            // 2. Stage 1 (preview) fails on missing file.
            final CountDownLatch previewErrorShown = new CountDownLatch(1);
            final AtomicBoolean previewErrorOnEdt = new AtomicBoolean(false);
            final ProfileTransferController previewFailController = new ProfileTransferController(
                    i18n,
                    new StubPluginManagement(List.of()),
                    KeybindingService.unavailable(),
                    Optional.of(destHome),
                    () -> {},
                    ignored -> {},
                    lane,
                    () -> false,
                    ignored -> {},
                    new ProfileTransferController.DialogHost() {
                        @Override
                        public void showMessage(final Window owner, final String title, final String message) {
                            throw new AssertionError("Missing bundle must not succeed");
                        }

                        @Override
                        public void showError(final Window owner, final String title, final String message) {
                            previewErrorOnEdt.set(SwingUtilities.isEventDispatchThread());
                            previewErrorShown.countDown();
                        }

                        @Override
                        public boolean confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            throw new AssertionError("Failed preview must not prompt");
                        }
                    });
            SwingUtilities.invokeAndWait(() -> assertTrue(
                    previewFailController.importProfileFromPath(null, tempDir.resolve("does-not-exist.zip"))));
            assertTrue(previewErrorShown.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            assertTrue(previewErrorOnEdt.get());
            assertFalse(previewFailController.isTransferInProgress());

            // 3. Stage 2 (apply) fails when destination config.json becomes unwritable directory after preview.
            final Path applyFailHome = tempDir.resolve("apply-fail-home");
            Files.createDirectories(applyFailHome);
            final CountDownLatch applyErrorShown = new CountDownLatch(1);
            final AtomicBoolean applyErrorOnEdt = new AtomicBoolean(false);
            final ProfileTransferController applyFailController = new ProfileTransferController(
                    i18n,
                    new StubPluginManagement(List.of()),
                    KeybindingService.unavailable(),
                    Optional.of(applyFailHome),
                    () -> {},
                    ignored -> {},
                    lane,
                    () -> false,
                    ignored -> {},
                    new ProfileTransferController.DialogHost() {
                        @Override
                        public void showMessage(final Window owner, final String title, final String message) {
                            throw new AssertionError("Failing apply must not show success");
                        }

                        @Override
                        public void showError(final Window owner, final String title, final String message) {
                            applyErrorOnEdt.set(SwingUtilities.isEventDispatchThread());
                            applyErrorShown.countDown();
                        }

                        @Override
                        public boolean confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            try {
                                final Path configPath = applyFailHome.resolve("config.json");
                                Files.deleteIfExists(configPath);
                                Files.createDirectories(configPath);
                                Files.writeString(configPath.resolve("blocker.txt"), "block", StandardCharsets.UTF_8);
                            } catch (Exception failure) {
                                throw new AssertionError(failure);
                            }
                            return true;
                        }
                    });
            SwingUtilities.invokeAndWait(
                    () -> assertTrue(applyFailController.importProfileFromPath(null, validBundle)));
            assertTrue(applyErrorShown.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            assertTrue(applyErrorOnEdt.get());
            assertFalse(applyFailController.isTransferInProgress());
        } finally {
            lane.shutdownNow();
        }
    }

    @Test
    void hostCloseAndShutdownExecutorSuppressDialogsAndResetTransferState() throws Exception {
        final PluginLocalization i18n = loadEnglishLocalization();
        final Path home = tempDir.resolve("closed-home");
        Files.createDirectories(home);
        final Path exportTarget = tempDir.resolve("closed-export.zip");

        final AtomicBoolean closed = new AtomicBoolean(false);
        final CountDownLatch workerStarted = new CountDownLatch(1);
        final CountDownLatch releaseWorker = new CountDownLatch(1);
        final CountDownLatch workerDone = new CountDownLatch(1);
        final AtomicInteger dialogCalls = new AtomicInteger();

        final ExecutorService lane =
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-profile-transfer"));
        final Executor instrumented = task -> lane.execute(() -> {
            workerStarted.countDown();
            try {
                releaseWorker.await(5, TimeUnit.SECONDS);
                task.run();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                workerDone.countDown();
            }
        });

        try {
            final ProfileTransferController controller = new ProfileTransferController(
                    i18n,
                    new StubPluginManagement(List.of()),
                    KeybindingService.unavailable(),
                    Optional.of(home),
                    () -> {},
                    ignored -> dialogCalls.incrementAndGet(),
                    instrumented,
                    closed::get,
                    ignored -> {},
                    new ProfileTransferController.DialogHost() {
                        @Override
                        public void showMessage(final Window owner, final String title, final String message) {
                            dialogCalls.incrementAndGet();
                        }

                        @Override
                        public void showError(final Window owner, final String title, final String message) {
                            dialogCalls.incrementAndGet();
                        }

                        @Override
                        public boolean confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            dialogCalls.incrementAndGet();
                            return false;
                        }
                    });

            SwingUtilities.invokeAndWait(() -> assertTrue(controller.exportProfileFromPath(null, exportTarget, false)));
            assertTrue(workerStarted.await(5, TimeUnit.SECONDS));

            // Close host while transfer is in flight.
            closed.set(true);
            releaseWorker.countDown();
            assertTrue(workerDone.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});

            assertEquals(0, dialogCalls.get(), "closed host must suppress all residual dialogs");
            assertFalse(controller.isTransferInProgress(), "busy flag must be released on closed host");

            // Submitting against a shut-down executor must return false without throwing.
            closed.set(false);
            lane.shutdownNow();
            final AtomicBoolean rejectedExport = new AtomicBoolean(true);
            final AtomicBoolean rejectedImport = new AtomicBoolean(true);
            SwingUtilities.invokeAndWait(() -> {
                rejectedExport.set(controller.exportProfileFromPath(null, exportTarget, false));
                rejectedImport.set(controller.importProfileFromPath(null, exportTarget));
            });
            assertFalse(rejectedExport.get());
            assertFalse(rejectedImport.get());
            assertFalse(controller.isTransferInProgress());
            assertEquals(0, dialogCalls.get());
        } finally {
            releaseWorker.countDown();
            lane.shutdownNow();
        }

        // Verify SettingsWindows shuts down its managed executor on ShellWindowHost.close().
        final ShellWindowHost host = new ShellWindowHost();
        final SettingsWindows windows = new SettingsWindows(
                host,
                i18n,
                stubSettingsService(),
                SettingsContributionSource.empty(),
                new StubPluginManagement(List.of()),
                KeybindingService.unavailable(),
                () -> {},
                Optional.of(home),
                () -> {});
        host.close();
        assertFalse(windows.profileTransferController().exportProfileFromPath(null, exportTarget, false));
        assertFalse(windows.profileTransferController().importProfileFromPath(null, exportTarget));
        assertFalse(windows.profileTransferController().isTransferInProgress());
    }

    @Test
    void disposedOwnerFallsBackToCoreDialogsOwnerOnEdtCompletion() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI verification requires a display");
        final PluginLocalization i18n = loadEnglishLocalization();
        final Path home = tempDir.resolve("disposed-owner-home");
        Files.createDirectories(home);
        final Path exportTarget = tempDir.resolve("disposed-owner-export.zip");

        final CountDownLatch workerEntered = new CountDownLatch(1);
        final CountDownLatch releaseWorker = new CountDownLatch(1);
        final CountDownLatch dialogShown = new CountDownLatch(1);
        final AtomicReference<Window> observedOwner = new AtomicReference<>();
        final AtomicReference<JDialog> transientOwnerRef = new AtomicReference<>();

        final ExecutorService lane =
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-profile-transfer"));
        final Executor instrumented = task -> lane.execute(() -> {
            workerEntered.countDown();
            try {
                releaseWorker.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            task.run();
        });

        try {
            final ProfileTransferController controller = new ProfileTransferController(
                    i18n,
                    new StubPluginManagement(List.of()),
                    KeybindingService.unavailable(),
                    Optional.of(home),
                    () -> {},
                    ignored -> {},
                    instrumented,
                    () -> false,
                    ignored -> {},
                    new ProfileTransferController.DialogHost() {
                        @Override
                        public void showMessage(final Window owner, final String title, final String message) {
                            observedOwner.set(owner);
                            dialogShown.countDown();
                        }

                        @Override
                        public void showError(final Window owner, final String title, final String message) {
                            dialogShown.countDown();
                            throw new AssertionError("Unexpected error: " + message);
                        }

                        @Override
                        public boolean confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            throw new AssertionError("Unexpected preview");
                        }
                    });

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = new JDialog();
                dialog.pack();
                transientOwnerRef.set(dialog);
                assertTrue(controller.exportProfileFromPath(dialog, exportTarget, false));
            });
            assertTrue(workerEntered.await(5, TimeUnit.SECONDS));

            // Dispose the original owner dialog while export is still running.
            SwingUtilities.invokeAndWait(() -> transientOwnerRef.get().dispose());
            releaseWorker.countDown();

            assertTrue(dialogShown.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            assertFalse(
                    observedOwner.get() == transientOwnerRef.get(),
                    "disposed owner must not be reused as completion dialog parent");
        } finally {
            releaseWorker.countDown();
            lane.shutdownNow();
            SwingUtilities.invokeAndWait(() -> {
                if (transientOwnerRef.get() != null) {
                    transientOwnerRef.get().dispose();
                }
            });
        }
    }

    private static PluginLocalization loadEnglishLocalization() throws Exception {
        final Properties props = new Properties();
        try (InputStream stream = ProfileTransferAndGuideUiTest.class.getResourceAsStream(
                "/META-INF/turboism/i18n/messages_en.properties")) {
            assertNotNull(stream);
            props.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        final Map<String, String> entries = new LinkedHashMap<>();
        for (String name : props.stringPropertyNames()) {
            entries.put(name, props.getProperty(name));
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return entries.getOrDefault(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return java.text.MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return entries.containsKey(key);
            }
        };
    }

    private static RuntimeSettingsService stubSettingsService() {
        return new RuntimeSettingsService() {
            private RuntimeSettings current = new RuntimeSettings(
                    false,
                    "INFO",
                    RuntimeSettings.DEFAULT_MAX_LOG_STORAGE_MIB,
                    false,
                    false,
                    false,
                    false,
                    RuntimeSettings.DEFAULT_LOCALE,
                    false);

            @Override
            public RuntimeSettings read() {
                return current;
            }

            @Override
            public RuntimeSettings save(final RuntimeSettings settings) {
                current = settings;
                return current;
            }

            @Override
            public DockCleanupResult cleanEmptyDocks() {
                return new DockCleanupResult("Cleaned");
            }
        };
    }

    private static CorePluginManagement.PluginInfo plugin(
            final String id, final String name, final String category, final boolean core, final boolean enabled) {
        return new CorePluginManagement.PluginInfo(
                id,
                name,
                "1.0.0",
                "Description for " + name,
                enabled ? "ACTIVE" : "DISABLED",
                enabled ? "ACTIVE" : "DISABLED",
                core,
                Optional.empty(),
                category,
                List.of());
    }

    private static void validateRecursively(final Component component) {
        component.doLayout();
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                validateRecursively(child);
            }
        }
    }

    private static void captureScreenshot(final Component component, final Path output) {
        try {
            final int w = Math.max(component.getWidth(), 560);
            final int h = Math.max(component.getHeight(), 420);
            component.setSize(w, h);
            validateRecursively(component);
            final BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g = image.createGraphics();
            try {
                component.paint(g);
            } finally {
                g.dispose();
            }
            ImageIO.write(image, "png", output.toFile());
        } catch (Exception ignored) {
            // Screenshot capture is best-effort for PR verification.
        }
    }

    private static <T extends Component> T findFirst(final Container root, final Class<T> type) {
        final List<T> found = findAll(root, type);
        return found.isEmpty() ? null : found.get(0);
    }

    private static <T extends Component> List<T> findAll(final Container root, final Class<T> type) {
        final List<T> result = new ArrayList<>();
        collect(root, type, result);
        return result;
    }

    private static <T extends Component> void collect(
            final Container container, final Class<T> type, final List<T> result) {
        for (Component child : container.getComponents()) {
            if (type.isInstance(child)) {
                result.add(type.cast(child));
            }
            if (child instanceof Container nested) {
                collect(nested, type, result);
            }
        }
    }

    private static JButton findButton(final Container root, final String label) {
        return findAll(root, JButton.class).stream()
                .filter(b -> label.equals(b.getText()))
                .findFirst()
                .orElse(null);
    }

    private static final class StubPluginManagement implements CorePluginManagement {
        private final List<PluginInfo> plugins;
        private final Map<String, Boolean> enabledStates = new LinkedHashMap<>();

        private StubPluginManagement(final List<PluginInfo> plugins) {
            this.plugins = List.copyOf(plugins);
            for (PluginInfo p : plugins) {
                enabledStates.put(p.id(), !"DISABLED".equalsIgnoreCase(p.desiredState()));
            }
        }

        @Override
        public List<PluginInfo> plugins() {
            return plugins;
        }

        @Override
        public OperationResult install() {
            return OperationResult.rejected("unsupported");
        }

        @Override
        public OperationResult uninstall(final String pluginId) {
            return OperationResult.rejected("unsupported");
        }

        @Override
        public OperationResult setEnabled(final String pluginId, final boolean enabled) {
            enabledStates.put(pluginId, enabled);
            return OperationResult.accepted("UPDATED", "Updated");
        }
    }
}
