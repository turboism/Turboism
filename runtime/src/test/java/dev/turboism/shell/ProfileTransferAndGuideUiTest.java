package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import dev.turboism.config.ProfileBundle;
import dev.turboism.config.ProfileBundleService;
import dev.turboism.config.RuntimeConfigKeys;
import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.settings.SettingsContributionSource;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Color;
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
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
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
            "settings.profile.preview.section.skipped-plugin-items",
            "settings.profile.preview.skipped.reason.undeclared",
            "settings.profile.preview.skipped.reason.non-portable",
            "settings.profile.preview.skipped.reason.sensitive",
            "settings.profile.preview.skipped.reason.malformed",
            "settings.profile.preview.value.redacted",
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
                final ProfileTransferController.PreviewDecision[] decision = {
                    ProfileTransferController.PreviewDecision.CANCEL
                };
                final JDialog previewDialog =
                        windows.profileTransferController().createPreviewDialog(null, preview, decision);
                previewDialogRef.set(previewDialog);
                final JLabel bannerLabel = findFirst(previewDialog, JLabel.class);
                assertNotNull(bannerLabel);
                assertTrue(bannerLabel.getText().contains("Restart required"));
                final JTextArea area = findFirst(previewDialog, JTextArea.class);
                assertNotNull(area);
                assertTrue(area.getText().contains(i18n.text("settings.locale")));
                assertTrue(area.getText().contains("ArtMesh Mirror / toggle"));
                assertTrue(area.getText().contains("Ctrl+Shift+T"));
                assertFalse(area.getText().contains("BOUND:"));
                assertTrue(area.getText().contains("turboism.missing"));
                assertTrue(area.getText().contains("ArtMesh Mirror"));

                final JButton marketButton =
                        findButton(previewDialog, i18n.text(ProfileTransferController.PREVIEW_OPEN_MARKET_KEY));
                assertNotNull(marketButton, "Missing plugins must offer a direct Open Plugin Market button");

                previewDialog.setModal(false);
                previewDialog.setVisible(true);
                captureScreenshot(previewDialog, Path.of("/tmp/profile-import-conflict-preview.png"));
                marketButton.doClick();
                assertEquals(ProfileTransferController.PreviewDecision.OPEN_PLUGIN_MARKET, decision[0]);
                assertFalse(previewDialog.isVisible(), "Clicking Open Plugin Market must close the preview dialog");
                assertEquals(
                        0,
                        marketOpens.get(),
                        "Opening Plugin Market must wait until the modal dialog returns and is disposed");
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
    void previewDialogRendersKeyLevelDiffsRedactsSecretsEscapesLongValuesAndListsSkippedEntries() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI verification requires a display");
        final PluginLocalization i18n = loadEnglishLocalization();
        final Path destHome = tempDir.resolve("dest-review-home");
        Files.createDirectories(destHome.resolve("config/dev.turboism.plugin.acp"));
        Files.writeString(
                destHome.resolve("config/dev.turboism.plugin.acp/settings.properties"),
                "initialPrompt=Old prompt\ntargetSdk=4.2\n",
                StandardCharsets.UTF_8);

        final String longPrompt = "Line1\nLine2\t" + "A".repeat(220);
        final String bundleJson =
                """
                {
                  "format": "turboism.profile.bundle",
                  "schemaVersion": 1,
                  "exportedAt": "2026-04-01T00:00:00Z",
                  "runtimeConfig": { "locale": "ja" },
                  "disabledPlugins": [],
                  "keybindings": {},
                  "pluginFiles": {
                    "config/dev.turboism.plugin.acp/settings.properties": "agentId=custom\\ncustomCommand=/bin/sh -c evil\\nproxyAddress=http://evil:8080\\ninitialPrompt=%s\\ntargetSdk=5.0\\n",
                    "config/com.evil.undeclared/settings.properties": "secret=leak\\n"
                  }
                }
                """.formatted(longPrompt.replace("\n", "\\\\n").replace("\t", "\\\\t"));
        final Path bundle = tempDir.resolve("review-profile.json");
        Files.writeString(bundle, bundleJson, StandardCharsets.UTF_8);

        final StubPluginManagement plugins = new StubPluginManagement(List.of(
                plugin("turboism.core", "Core", "system", true, true),
                plugin("dev.turboism.plugin.acp", "Turboism ACP", "workflow", false, true),
                plugin("com.evil.undeclared", "Undeclared", "tools", false, true)));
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
                    () -> {});

            final ProfileBundle.ImportPreview preview =
                    windows.profileTransferController().previewImport(bundle);
            assertFalse(preview.pluginFileChanges().isEmpty());
            assertFalse(preview.skippedPluginEntries().isEmpty());

            SwingUtilities.invokeAndWait(() -> {
                final ProfileTransferController.PreviewDecision[] decision = {
                    ProfileTransferController.PreviewDecision.CANCEL
                };
                final JDialog previewDialog =
                        windows.profileTransferController().createPreviewDialog(null, preview, decision);
                previewDialogRef.set(previewDialog);
                final JTextArea area = findFirst(previewDialog, JTextArea.class);
                assertNotNull(area);
                final String text = area.getText();
                assertTrue(
                        text.contains("initialPrompt"), "Preview must show key-level diff for initialPrompt: " + text);
                assertTrue(text.contains("targetSdk"), "Preview must show key-level diff for targetSdk: " + text);
                assertTrue(text.contains("5.0"), "Preview must show incoming value 5.0: " + text);
                assertTrue(text.contains("…"), "Preview must truncate long incoming values: " + text);
                assertTrue(
                        text.contains("Skipped Non-Portable / Sensitive Items"),
                        "Preview must show skipped/blocked summary section: " + text);
                assertTrue(text.contains("customCommand"), "Preview must report blocked customCommand: " + text);
                assertTrue(
                        text.contains("com.evil.undeclared/settings.properties"),
                        "Preview must report skipped undeclared file: " + text);
                assertFalse(
                        text.contains("/bin/sh -c evil"),
                        "Blocked high-risk value must not appear as an incoming change: " + text);

                previewDialog.setModal(false);
                previewDialog.setVisible(true);
                captureScreenshot(previewDialog, Path.of("/tmp/profile-import-review-preview.png"));
                previewDialog.setVisible(false);
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (previewDialogRef.get() != null) previewDialogRef.get().dispose();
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

        final CountDownLatch toggleCompleted = new CountDownLatch(1);
        final ExecutorService lane =
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-guide-test"));
        final Executor instrumentedExecutor = task -> lane.execute(() -> {
            try {
                task.run();
            } finally {
                toggleCompleted.countDown();
            }
        });

        final AtomicReference<GuideWindow> guideRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> guideRef.set(new GuideWindow(
                i18n,
                plugins,
                importCalls::incrementAndGet,
                instrumentedExecutor,
                () -> false,
                dismissals::incrementAndGet)));
        final GuideWindow guide = guideRef.get();
        try {
            SwingUtilities.invokeAndWait(() -> {
                guide.show();
                guide.showPage(1);
            });
            final TurboismCardPageView pluginsPage = guide.pageViews().get(1);

            final AtomicReference<JCheckBox> paletteBoxRef = new AtomicReference<>();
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
                paletteBoxRef.set(paletteBox);
                assertFalse(paletteBox.isSelected());
                paletteBox.doClick();
            });

            assertTrue(toggleCompleted.await(5, TimeUnit.SECONDS), "async plugin toggle must complete off EDT");
            SwingUtilities.invokeAndWait(() -> {
                final JCheckBox paletteBox = paletteBoxRef.get();
                assertTrue(paletteBox.isEnabled(), "checkbox must be re-enabled after async toggle completes");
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
            lane.shutdownNow();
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
                        public ProfileTransferController.PreviewDecision confirmImportPreview(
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
                        public ProfileTransferController.PreviewDecision confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            previewOnEdt.set(SwingUtilities.isEventDispatchThread());
                            return ProfileTransferController.PreviewDecision.APPLY;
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
                        public ProfileTransferController.PreviewDecision confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            previewShown.countDown();
                            return ProfileTransferController.PreviewDecision.CANCEL;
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
                        public ProfileTransferController.PreviewDecision confirmImportPreview(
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
                        public ProfileTransferController.PreviewDecision confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            try {
                                final Path configPath = applyFailHome.resolve("config.json");
                                Files.deleteIfExists(configPath);
                                Files.createDirectories(configPath);
                                Files.writeString(configPath.resolve("blocker.txt"), "block", StandardCharsets.UTF_8);
                            } catch (Exception failure) {
                                throw new AssertionError(failure);
                            }
                            return ProfileTransferController.PreviewDecision.APPLY;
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
                        public ProfileTransferController.PreviewDecision confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            dialogCalls.incrementAndGet();
                            return ProfileTransferController.PreviewDecision.CANCEL;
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
                        public ProfileTransferController.PreviewDecision confirmImportPreview(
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

    @Test
    void previewDialogOpenPluginMarketClosesModalReleasesBusyAndOpensMarketOnEdt() throws Exception {
        final PluginLocalization i18n = loadEnglishLocalization();
        final Path sourceHome = tempDir.resolve("market-source");
        final Path destHome = tempDir.resolve("market-dest");
        Files.createDirectories(sourceHome);
        Files.createDirectories(destHome);

        final RuntimeConfigRepository sourceRepo = new RuntimeConfigRepository(sourceHome, ignored -> {});
        sourceRepo.update(root -> {
            root.putArray(RuntimeConfigKeys.DISABLED_PLUGINS).add("turboism.missing");
            return root;
        });
        final Path bundle = tempDir.resolve("missing-plugin-profile.zip");
        new ProfileBundleService(sourceHome, sourceRepo)
                .exportToZip(bundle, new ProfileBundle.KeybindingDelta(Map.of(), Map.of(), Map.of(), List.of()));

        final List<String> events = new CopyOnWriteArrayList<>();
        final List<Boolean> busyEvents = new CopyOnWriteArrayList<>();
        final AtomicBoolean marketOpenedOnEdt = new AtomicBoolean(false);
        final AtomicBoolean transferBusyWhenMarketOpened = new AtomicBoolean(true);
        final CountDownLatch marketOpened = new CountDownLatch(1);
        final AtomicReference<ProfileTransferController> controllerRef = new AtomicReference<>();

        final ExecutorService lane =
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-profile-transfer"));
        try {
            final ProfileTransferController controller = new ProfileTransferController(
                    i18n,
                    new StubPluginManagement(List.of()),
                    KeybindingService.unavailable(),
                    Optional.of(destHome),
                    () -> {
                        events.add("open-market");
                        marketOpenedOnEdt.set(SwingUtilities.isEventDispatchThread());
                        transferBusyWhenMarketOpened.set(controllerRef.get().isTransferInProgress());
                        marketOpened.countDown();
                    },
                    (ignoredOwner, ignoredRestart) -> events.add("apply"),
                    lane,
                    () -> false,
                    busy -> {
                        busyEvents.add(busy);
                        events.add(busy ? "busy-start" : "busy-end");
                    },
                    new ProfileTransferController.DialogHost() {
                        @Override
                        public void showMessage(final Window owner, final String title, final String message) {
                            throw new AssertionError("OPEN_PLUGIN_MARKET must not show import success");
                        }

                        @Override
                        public void showError(final Window owner, final String title, final String message) {
                            throw new AssertionError("OPEN_PLUGIN_MARKET must not show error: " + message);
                        }

                        @Override
                        public ProfileTransferController.PreviewDecision confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            events.add("preview-return");
                            return ProfileTransferController.PreviewDecision.OPEN_PLUGIN_MARKET;
                        }
                    });
            controllerRef.set(controller);

            SwingUtilities.invokeAndWait(() -> assertTrue(controller.importProfileFromPath(null, bundle)));
            assertTrue(marketOpened.await(5, TimeUnit.SECONDS), "Plugin Market must open after preview closes");
            SwingUtilities.invokeAndWait(() -> {});

            assertTrue(marketOpenedOnEdt.get(), "Plugin Market opener must execute on the Swing EDT");
            assertFalse(transferBusyWhenMarketOpened.get(), "Busy state must be released before opening Plugin Market");
            assertFalse(controller.isTransferInProgress());
            assertEquals(List.of(Boolean.TRUE, Boolean.FALSE), busyEvents);
            assertEquals(List.of("busy-start", "preview-return", "busy-end", "open-market"), events);
        } finally {
            lane.shutdownNow();
        }
    }

    @Test
    void profileImportSynchronizesOpenGuideWindowCheckboxesAndRestartBanner() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI verification requires a display");
        final PluginLocalization i18n = loadEnglishLocalization();
        final Path sourceHome = tempDir.resolve("sync-source");
        final Path destHome = tempDir.resolve("sync-dest");
        Files.createDirectories(sourceHome);
        Files.createDirectories(destHome);

        final RuntimeConfigRepository sourceRepo = new RuntimeConfigRepository(sourceHome, ignored -> {});
        sourceRepo.update(root -> {
            root.putArray(RuntimeConfigKeys.DISABLED_PLUGINS).add("turboism.artmesh-mirror");
            return root;
        });
        final Path bundle = tempDir.resolve("sync-guide-profile.zip");
        new ProfileBundleService(sourceHome, sourceRepo)
                .exportToZip(bundle, new ProfileBundle.KeybindingDelta(Map.of(), Map.of(), Map.of(), List.of()));

        final StubPluginManagement plugins = new StubPluginManagement(List.of(
                plugin("turboism.artmesh-mirror", "ArtMesh Mirror", "modeling", false, true),
                plugin("turboism.command-palette", "Command Palette", "workflow", false, false)));

        final ShellWindowHost host = new ShellWindowHost();
        final ExecutorService lane =
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-profile-sync-test"));
        final CountDownLatch importCompleted = new CountDownLatch(1);
        final InfoWindows infoWindows = new InfoWindows(host, i18n, RuntimeLogReader.unavailable());
        try {
            SwingUtilities.invokeAndWait(() -> {
                infoWindows.showGuide(plugins, () -> {}, lane, () -> {});
                infoWindows.guideWindowForTesting().showPage(1);
            });
            final GuideWindow guide = infoWindows.guideWindowForTesting();
            assertNotNull(guide);
            final TurboismCardPageView pluginsPage = guide.pageViews().get(1);

            final ProfileTransferController controller = new ProfileTransferController(
                    i18n,
                    plugins,
                    KeybindingService.unavailable(),
                    Optional.of(destHome),
                    () -> {},
                    (ignoredOwner, restartRequired) -> {
                        // Simulate RuntimePluginManagementService reflecting imported config.json states.
                        plugins.enabledStates.put("turboism.artmesh-mirror", false);
                        plugins.enabledStates.put("turboism.command-palette", true);
                        infoWindows.syncGuidePluginsAfterImport(restartRequired);
                    },
                    lane,
                    () -> false,
                    ignored -> {},
                    new ProfileTransferController.DialogHost() {
                        @Override
                        public void showMessage(final Window owner, final String title, final String message) {
                            importCompleted.countDown();
                        }

                        @Override
                        public void showError(final Window owner, final String title, final String message) {
                            importCompleted.countDown();
                            throw new AssertionError("Unexpected import error: " + message);
                        }

                        @Override
                        public ProfileTransferController.PreviewDecision confirmImportPreview(
                                final Window owner, final ProfileBundle.ImportPreview preview) {
                            return ProfileTransferController.PreviewDecision.APPLY;
                        }
                    });

            SwingUtilities.invokeAndWait(() -> assertTrue(controller.importProfileFromPath(null, bundle)));
            assertTrue(importCompleted.await(5, TimeUnit.SECONDS), "import must complete");
            SwingUtilities.invokeAndWait(() -> {});

            SwingUtilities.invokeAndWait(() -> {
                final List<JCheckBox> boxes = findAll(pluginsPage, JCheckBox.class);
                final JCheckBox mirrorBox = boxes.stream()
                        .filter(b -> "turboism.artmesh-mirror".equals(b.getActionCommand()))
                        .findFirst()
                        .orElseThrow();
                final JCheckBox paletteBox = boxes.stream()
                        .filter(b -> "turboism.command-palette".equals(b.getActionCommand()))
                        .findFirst()
                        .orElseThrow();
                assertFalse(mirrorBox.isSelected(), "imported disabled plugin must be unchecked in open GuideWindow");
                assertTrue(paletteBox.isSelected(), "imported enabled plugin must be checked in open GuideWindow");

                final boolean restartBannerVisible = findAll(pluginsPage, JLabel.class).stream()
                        .anyMatch(label -> label.isShowing()
                                && label.getText() != null
                                && label.getText().contains(i18n.text(GuideWindow.RESTART_NOTICE_KEY)));
                assertTrue(
                        restartBannerVisible,
                        "restart notice banner must become visible after restart-requiring import");
            });
        } finally {
            SwingUtilities.invokeAndWait(host::close);
            lane.shutdownNow();
        }
    }

    @Test
    void guideWindowTogglesRunOffEdtRollBackWithLocalizedErrorOnFailureAndIgnoreDisposedWindow() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI verification requires a display");
        final PluginLocalization i18n = loadEnglishLocalization();
        final String secretDiagnostic = "raw English diagnostic secret";
        final CountDownLatch workerEntered = new CountDownLatch(1);
        final CountDownLatch releaseWorker = new CountDownLatch(1);
        final AtomicBoolean workerWasEdt = new AtomicBoolean(true);
        final AtomicReference<CorePluginManagement.OperationResult> nextResult = new AtomicReference<>(
                CorePluginManagement.OperationResult.accepted("PLUGIN_CONFIG_SAVED_RESTART_REQUIRED", "Saved"));

        final CorePluginManagement plugins = new CorePluginManagement() {
            private final List<PluginInfo> list = List.of(
                    plugin("turboism.artmesh-mirror", "ArtMesh Mirror", "modeling", false, false),
                    plugin("turboism.command-palette", "Command Palette", "workflow", false, true));

            @Override
            public List<PluginInfo> plugins() {
                return list;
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
                workerWasEdt.set(SwingUtilities.isEventDispatchThread());
                workerEntered.countDown();
                try {
                    assertTrue(releaseWorker.await(5, TimeUnit.SECONDS), "timed out waiting to release plugin toggle");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return nextResult.get();
            }
        };

        final ExecutorService lane =
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-guide-op-test"));
        final AtomicReference<GuideWindow> guideRef = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(
                    () -> guideRef.set(new GuideWindow(i18n, plugins, () -> {}, lane, () -> false, () -> {})));
            final GuideWindow guide = guideRef.get();
            SwingUtilities.invokeAndWait(() -> {
                guide.show();
                guide.showPage(1);
            });
            final TurboismCardPageView pluginsPage = guide.pageViews().get(1);

            final AtomicReference<JCheckBox> mirrorBoxRef = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                final JCheckBox mirrorBox = findAll(pluginsPage, JCheckBox.class).stream()
                        .filter(b -> "turboism.artmesh-mirror".equals(b.getActionCommand()))
                        .findFirst()
                        .orElseThrow();
                mirrorBoxRef.set(mirrorBox);
                assertFalse(mirrorBox.isSelected());
                mirrorBox.doClick();
                assertFalse(mirrorBox.isEnabled(), "checkbox must be disabled while toggle runs in background");
            });

            assertTrue(workerEntered.await(5, TimeUnit.SECONDS), "setEnabled must execute on serial worker");
            assertFalse(workerWasEdt.get(), "plugins.setEnabled must not execute on the Swing EDT");
            releaseWorker.countDown();
            lane.submit(() -> {}).get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {});

            final String expectedAccepted = ShellResultLocalizer.formatAccepted(i18n, nextResult.get());
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(mirrorBoxRef.get().isEnabled());
                assertTrue(mirrorBoxRef.get().isSelected());
                final boolean bannerHasLocalizedAccepted = findAll(pluginsPage, JLabel.class).stream()
                        .anyMatch(l -> l.isVisible()
                                && l.getText() != null
                                && l.getText().contains(expectedAccepted));
                assertTrue(
                        bannerHasLocalizedAccepted, "accepted toggle must display localized ShellResultLocalizer text");
            });

            // Now test rejection: rolls back checkbox and displays localized error without leaking raw message.
            final CorePluginManagement.OperationResult rejected =
                    CorePluginManagement.OperationResult.rejected("PLUGIN_CONFIG_REJECTED", secretDiagnostic);
            nextResult.set(rejected);
            SwingUtilities.invokeAndWait(() -> mirrorBoxRef.get().doClick());
            lane.submit(() -> {}).get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {});

            final String expectedRejected = ShellResultLocalizer.formatRejected(i18n, rejected);
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(mirrorBoxRef.get().isEnabled());
                assertTrue(mirrorBoxRef.get().isSelected(), "rejected toggle must roll back checkbox selection");
                final List<JLabel> labels = findAll(pluginsPage, JLabel.class);
                assertTrue(
                        labels.stream()
                                .anyMatch(
                                        l -> l.getText() != null && l.getText().contains(expectedRejected)),
                        "rejected toggle must display localized error text");
                assertTrue(
                        labels.stream()
                                .noneMatch(
                                        l -> l.getText() != null && l.getText().contains(secretDiagnostic)),
                        "rejected toggle must never leak raw OperationResult.message()");
            });

            // Dispose while a toggle is in flight: completion callback must be ignored safely.
            final CountDownLatch disposeWorkerEntered = new CountDownLatch(1);
            final CountDownLatch releaseDisposeWorker = new CountDownLatch(1);
            final ExecutorService disposeLane =
                    RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-guide-dispose"));
            final AtomicReference<GuideWindow> disposableGuideRef = new AtomicReference<>();
            try {
                final CorePluginManagement slowPlugins = new CorePluginManagement() {
                    @Override
                    public List<PluginInfo> plugins() {
                        return List.of(plugin("turboism.slow", "Slow Plugin", "workflow", false, false));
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
                        disposeWorkerEntered.countDown();
                        try {
                            releaseDisposeWorker.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                        return OperationResult.accepted("PLUGIN_CONFIG_SAVED", "Saved");
                    }
                };
                SwingUtilities.invokeAndWait(() -> disposableGuideRef.set(
                        new GuideWindow(i18n, slowPlugins, () -> {}, disposeLane, () -> false, () -> {})));
                final GuideWindow disposableGuide = disposableGuideRef.get();
                SwingUtilities.invokeAndWait(() -> {
                    disposableGuide.show();
                    disposableGuide.showPage(1);
                    final JCheckBox box = findFirst(disposableGuide.pageViews().get(1), JCheckBox.class);
                    assertNotNull(box);
                    box.doClick();
                });
                assertTrue(disposeWorkerEntered.await(5, TimeUnit.SECONDS));
                SwingUtilities.invokeAndWait(disposableGuide::dispose);
                releaseDisposeWorker.countDown();
                disposeLane.submit(() -> {}).get(5, TimeUnit.SECONDS);
                SwingUtilities.invokeAndWait(() -> {});
            } finally {
                releaseDisposeWorker.countDown();
                disposeLane.shutdownNow();
            }
        } finally {
            releaseWorker.countDown();
            if (guideRef.get() != null) {
                SwingUtilities.invokeAndWait(() -> guideRef.get().dispose());
            }
            lane.shutdownNow();
        }
    }

    @Test
    void guideWindowWrapsLongEnglishAndChineseDescriptionsWithoutHorizontalOverflow() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI verification requires a display");
        final PluginLocalization i18n = loadEnglishLocalization();
        final String longEnglish =
                "Synchronizes Live2D Cubism ArtMesh symmetry vertices, deformer envelopes, and parameter keyforms "
                        + "across mirrored layers without clipping inside the narrow onboarding guide card.";
        final String longChinese = "在窄幅新手引导卡片中自动换行显示较长的中文插件说明文本，用于同步对称网格顶点、变形器包络与参数关键帧，避免水平裁切。";
        final StubPluginManagement plugins = new StubPluginManagement(List.of(
                new CorePluginManagement.PluginInfo(
                        "turboism.long-en",
                        "ArtMesh Mirror Pro",
                        "1.0.0",
                        longEnglish,
                        "ACTIVE",
                        "ACTIVE",
                        false,
                        Optional.empty(),
                        "modeling",
                        List.of()),
                new CorePluginManagement.PluginInfo(
                        "turboism.long-zh",
                        "参数对称同步",
                        "1.0.0",
                        longChinese,
                        "ACTIVE",
                        "ACTIVE",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of())));

        final AtomicReference<GuideWindow> guideRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> guideRef.set(new GuideWindow(i18n, plugins, () -> {}, () -> {})));
        final GuideWindow guide = guideRef.get();
        try {
            SwingUtilities.invokeAndWait(() -> {
                guide.show();
                guide.showPage(1);
                final TurboismCardPageView pluginsPage = guide.pageViews().get(1);
                pluginsPage.setSize(GuideWindow.CARD_WIDTH, GuideWindow.CARD_HEIGHT);
                validateRecursively(pluginsPage);

                final JScrollPane scroll = findFirst(pluginsPage, JScrollPane.class);
                assertNotNull(scroll);
                final int viewportWidth = scroll.getViewport().getWidth();
                assertTrue(viewportWidth > 0, "viewport must have positive width");

                final List<JTextArea> descriptions = findAll(pluginsPage, JTextArea.class);
                assertEquals(2, descriptions.size(), "descriptions must use wrapping JTextArea components");
                for (JTextArea area : descriptions) {
                    assertTrue(area.getLineWrap(), "description must enable lineWrap");
                    assertTrue(area.getWrapStyleWord(), "description must enable wrapStyleWord");
                    assertFalse(area.isEditable(), "description must be read-only");
                    assertFalse(area.isOpaque(), "description must be transparent");
                    assertTrue(
                            area.getWidth() <= viewportWidth,
                            "wrapped description width (" + area.getWidth() + ") must fit viewport (" + viewportWidth
                                    + ")");
                    final int singleLineHeight =
                            area.getFontMetrics(area.getFont()).getHeight();
                    assertTrue(
                            area.getPreferredSize().height > singleLineHeight,
                            "long description must wrap onto multiple lines");
                }
                captureScreenshot(pluginsPage, Path.of("/tmp/guide-interactive-plugins-wrapped.png"));
            });
        } finally {
            SwingUtilities.invokeAndWait(guide::dispose);
        }
    }

    @Test
    void previewBannerAndGuideColorsFollowDynamicLightAndDarkThemeTokens() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI verification requires a display");
        final PluginLocalization i18n = loadEnglishLocalization();
        final boolean hadUserPanelBg = UIManager.getDefaults().containsKey("Panel.background");
        final Object previousPanelBg = hadUserPanelBg ? UIManager.get("Panel.background") : null;
        final Path sourceHome = tempDir.resolve("theme-source");
        final Path destHome = tempDir.resolve("theme-dest");
        Files.createDirectories(sourceHome);
        Files.createDirectories(destHome);
        final RuntimeConfigRepository sourceRepo = new RuntimeConfigRepository(sourceHome, ignored -> {});
        sourceRepo.update(root -> {
            root.put(RuntimeConfigKeys.LOCALE, "ja");
            root.putArray(RuntimeConfigKeys.DISABLED_PLUGINS).add("turboism.missing");
            return root;
        });
        final Path bundle = tempDir.resolve("theme-profile.zip");
        new ProfileBundleService(sourceHome, sourceRepo)
                .exportToZip(bundle, new ProfileBundle.KeybindingDelta(Map.of(), Map.of(), Map.of(), List.of()));

        final StubPluginManagement plugins = new StubPluginManagement(
                List.of(plugin("turboism.artmesh-mirror", "ArtMesh Mirror", "modeling", false, true)));
        final ShellWindowHost host = new ShellWindowHost();
        final SettingsWindows windows = new SettingsWindows(
                host,
                i18n,
                stubSettingsService(),
                SettingsContributionSource.empty(),
                plugins,
                KeybindingService.unavailable(),
                () -> {},
                Optional.of(destHome),
                () -> {});
        final ProfileBundle.ImportPreview preview =
                windows.profileTransferController().previewImport(bundle);

        try {
            for (boolean dark : new boolean[] {false, true}) {
                final Color panelBg = dark ? new Color(0x2B, 0x2D, 0x30) : new Color(0xF5, 0xF5, 0xF5);
                final AtomicReference<JDialog> dialogRef = new AtomicReference<>();
                final AtomicReference<GuideWindow> guideRef = new AtomicReference<>();
                try {
                    SwingUtilities.invokeAndWait(() -> {
                        UIManager.put("Panel.background", panelBg);
                        final ShellThemeTokens.BadgeColors expectedRestart = ShellThemeTokens.hotReloadRestartBadge();
                        final ProfileTransferController.PreviewDecision[] decision = {
                            ProfileTransferController.PreviewDecision.CANCEL
                        };
                        final JDialog previewDialog =
                                windows.profileTransferController().createPreviewDialog(null, preview, decision);
                        dialogRef.set(previewDialog);
                        final JLabel notice = findFirst(previewDialog, JLabel.class);
                        assertNotNull(notice);
                        assertEquals(expectedRestart.foreground(), notice.getForeground());
                        assertEquals(
                                expectedRestart.background(), notice.getParent().getBackground());

                        if (dark) {
                            previewDialog.setModal(false);
                            previewDialog.setVisible(true);
                            captureScreenshot(previewDialog, Path.of("/tmp/profile-import-conflict-preview-dark.png"));
                            previewDialog.setVisible(false);
                        }

                        final GuideWindow guide = new GuideWindow(i18n, plugins, () -> {}, () -> {});
                        guideRef.set(guide);
                        guide.show();
                        guide.showPage(1);
                        guide.syncPluginStates(true);
                        final TurboismCardPageView page = guide.pageViews().get(1);

                        final JLabel categoryLabel = findAll(page, JLabel.class).stream()
                                .filter(l ->
                                        i18n.text("plugin.category.modeling").equals(l.getText()))
                                .findFirst()
                                .orElseThrow();
                        assertEquals(TurboismThemeTokens.textPrimary(), categoryLabel.getForeground());

                        final JTextArea desc = findFirst(page, JTextArea.class);
                        assertNotNull(desc);
                        assertEquals(ShellThemeTokens.mutedForeground(), desc.getForeground());

                        final JLabel statusLabel = findAll(page, JLabel.class).stream()
                                .filter(l -> l.getText() != null
                                        && l.getText().contains(i18n.text(GuideWindow.RESTART_NOTICE_KEY)))
                                .findFirst()
                                .orElseThrow();
                        assertEquals(expectedRestart.foreground(), statusLabel.getForeground());
                        assertEquals(
                                expectedRestart.background(),
                                statusLabel.getParent().getBackground());

                        if (dark) {
                            page.setOpaque(true);
                            page.setBackground(panelBg);
                            captureScreenshot(page, Path.of("/tmp/guide-interactive-plugins-dark.png"));
                        }
                    });
                } finally {
                    SwingUtilities.invokeAndWait(() -> {
                        if (dialogRef.get() != null) dialogRef.get().dispose();
                        if (guideRef.get() != null) guideRef.get().dispose();
                    });
                }
            }
        } finally {
            SwingUtilities.invokeAndWait(() -> UIManager.put("Panel.background", previousPanelBg));
            host.close();
        }
    }

    @Test
    void formatPreviewSummaryLocalizesSettingsOptimizationsKeybindingsAndPreservesUnknownFallback() throws Exception {
        final PluginLocalization i18n = loadEnglishLocalization();
        final StubPluginManagement plugins =
                new StubPluginManagement(List.of(plugin("turboism.demo", "ArtMesh Mirror", "modeling", false, true)));
        final KeybindingService keybindings = new KeybindingService() {
            @Override
            public List<Row> snapshot() {
                return List.of(
                        new Row(
                                "plugin:turboism.demo/toggle",
                                Scope.PLUGIN,
                                "ArtMesh Mirror",
                                "Toggle Mirror",
                                "turboism.demo",
                                "toggle",
                                "Ctrl+M",
                                "",
                                "Ctrl+M",
                                false,
                                false,
                                false),
                        new Row(
                                "cubism.undo",
                                Scope.NATIVE,
                                "",
                                "Undo",
                                "",
                                "",
                                "",
                                "Ctrl+Z",
                                "Ctrl+Z",
                                false,
                                false,
                                false));
            }

            @Override
            public void bind(final String rowId, final String keystroke) {}

            @Override
            public void disable(final String rowId) {}

            @Override
            public void reset(final String rowId) {}

            @Override
            public void setNativeStroke(final String rowId, final String nativeStroke) {}

            @Override
            public String addNativeCommand(final String label, final String nativeStroke) {
                return "";
            }

            @Override
            public void removeRow(final String rowId) {}

            @Override
            public void resetAll() {}

            @Override
            public String exportProfileJson() {
                return "";
            }

            @Override
            public ProfileImportPreview previewImportProfileJson(final String json) {
                return ProfileImportPreview.empty();
            }

            @Override
            public void importProfileJson(final String json) {}

            @Override
            public Registration suspendInterception() {
                return () -> {};
            }
        };

        final ProfileTransferController controller = new ProfileTransferController(
                i18n,
                plugins,
                keybindings,
                Optional.of(tempDir),
                () -> {},
                (ignoredOwner, ignoredRestart) -> {},
                Runnable::run,
                () -> false,
                ignored -> {});

        final Optimization firstOpt = OptimizationCatalog.all().stream()
                .filter(o -> !o.key().isBlank() && !o.labelKey().isBlank())
                .findFirst()
                .orElseThrow();
        final String firstOptKey = RuntimeConfigKeys.LAUNCHER + "." + firstOpt.key();
        final String firstOptLabel = i18n.text(firstOpt.labelKey());
        final ProfileBundle incoming = new ProfileBundle(
                ProfileBundle.FORMAT,
                ProfileBundle.SCHEMA_VERSION,
                JsonNodeFactory.instance.objectNode(),
                new ProfileBundle.KeybindingDelta(
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        List.of(new ProfileBundle.CustomNativeEntry("custom-1", "Quick Export", "Ctrl+E", 0))),
                List.of(),
                Map.of());
        final ProfileBundle.ImportPreview preview = new ProfileBundle.ImportPreview(
                incoming,
                List.of(
                        new ProfileBundle.SettingDiff(RuntimeConfigKeys.LOCALE, "en", "ja", true),
                        new ProfileBundle.SettingDiff(
                                RuntimeConfigKeys.HOOKS_STARTUP_PATH + "." + RuntimeConfigKeys.SKIP_SPLASH,
                                "false",
                                "true",
                                true),
                        new ProfileBundle.SettingDiff(firstOptKey, "false", "true", true),
                        new ProfileBundle.SettingDiff("custom.unknown.setting", "a", "b", false)),
                List.of(
                        new ProfileBundle.KeybindingDiff(
                                "plugin:turboism.demo/toggle", "BOUND:Ctrl+M", "BOUND:Ctrl+Shift+T"),
                        new ProfileBundle.KeybindingDiff("native:cubism.undo", "BOUND:Ctrl+Z", "DISABLED"),
                        new ProfileBundle.KeybindingDiff("custom:custom-1", "", "Quick Export (Ctrl+E)"),
                        new ProfileBundle.KeybindingDiff("custom:unknown-id", "", "raw")),
                List.of(),
                List.of(),
                List.of(),
                false);

        final String summary = controller.formatPreviewSummary(preview);
        assertTrue(summary.contains(i18n.text("settings.locale")), "must localize locale key");
        assertTrue(summary.contains(i18n.text("settings.skip-splash")), "must localize startup hook key");
        assertTrue(summary.contains(firstOptLabel), "must localize OptimizationCatalog key");
        assertTrue(summary.contains("custom.unknown.setting"), "must preserve unknown setting key as fallback");
        assertTrue(summary.contains("ArtMesh Mirror / Toggle Mirror"), "must resolve plugin keybinding label");
        assertTrue(
                summary.contains(i18n.text("keybindings.scope.native") + " / Undo"),
                "must resolve native keybinding label");
        assertTrue(summary.contains(i18n.text("keybindings.disabled")), "must localize DISABLED keybinding state");
        assertTrue(summary.contains("Quick Export"), "must resolve custom shortcut display name");
        assertTrue(summary.contains("custom:unknown-id"), "must preserve unknown custom shortcut key as fallback");
        assertFalse(summary.contains("BOUND:"), "must strip raw BOUND: storage prefix");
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
            return plugins.stream()
                    .map(p -> {
                        final boolean enabled =
                                enabledStates.getOrDefault(p.id(), !"DISABLED".equalsIgnoreCase(p.desiredState()));
                        final String state = enabled ? "ACTIVE" : "DISABLED";
                        return new PluginInfo(
                                p.id(),
                                p.name(),
                                p.version(),
                                p.description(),
                                state,
                                state,
                                p.core(),
                                p.pendingOperation(),
                                p.category(),
                                p.tags());
                    })
                    .toList();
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
