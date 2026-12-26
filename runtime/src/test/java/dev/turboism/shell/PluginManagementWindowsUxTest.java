package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.pluginmanagement.PluginAutoUpdateControl;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.plugin.FakePluginContext;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Verifies selection guards, busy progress, filtered counts, and state localization in Plugin Management. */
class PluginManagementWindowsUxTest {

    private static final List<String> ALL_BUNDLES = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties");

    private static final List<CorePluginManagement.PluginInfo> SAMPLE_PLUGINS = List.of(
            new CorePluginManagement.PluginInfo(
                    "dev.turboism.core",
                    "Turboism Core",
                    "0.68.0",
                    "Built-in core",
                    "ENABLED",
                    "ENABLED",
                    true,
                    Optional.empty(),
                    "system",
                    List.of()),
            new CorePluginManagement.PluginInfo(
                    "dev.turboism.automesh",
                    "Auto Mesh Helper",
                    "1.4.2",
                    "Mesh helper",
                    "ENABLED",
                    "ENABLED",
                    false,
                    Optional.empty(),
                    "modeling",
                    List.of("mesh")),
            new CorePluginManagement.PluginInfo(
                    "dev.turboism.symmetry",
                    "Mesh Symmetry Tools",
                    "0.9.1",
                    "Symmetry helper",
                    "DISABLED",
                    "DISABLED",
                    false,
                    Optional.of("UNINSTALL"),
                    "modeling",
                    List.of("mesh"),
                    List.of(new CorePluginManagement.Author("Community", Optional.empty()))));

    @Test
    void selectionGuardsDisableInvalidRowActionsForNoSelectionCoreAndDesiredState() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, i18n, List::of, stubManagement(SAMPLE_PLUGINS), (owner, panel, row, control) -> () -> true);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createPluginsDialog();
                try {
                    final JButton enable = (JButton) get(windows, "enableButton");
                    final JButton disable = (JButton) get(windows, "disableButton");
                    final JButton uninstall = (JButton) get(windows, "uninstallButton");
                    final JButton details = (JButton) get(windows, "detailsButton");
                    final JTable table = (JTable) get(windows, "pluginTable");
                    final PluginManagementWindows.PluginTableModel model =
                            (PluginManagementWindows.PluginTableModel) get(windows, "pluginTableModel");

                    // Initial state: no row selected.
                    assertFalse(enable.isEnabled());
                    assertFalse(disable.isEnabled());
                    assertFalse(uninstall.isEnabled());
                    assertFalse(details.isEnabled());

                    model.setPlugins(SAMPLE_PLUGINS);
                    assertFalse(enable.isEnabled());
                    assertFalse(disable.isEnabled());
                    assertFalse(uninstall.isEnabled());
                    assertFalse(details.isEnabled());

                    // Core plugin selected: only Details is enabled.
                    table.setRowSelectionInterval(0, 0);
                    assertFalse(enable.isEnabled());
                    assertFalse(disable.isEnabled());
                    assertFalse(uninstall.isEnabled());
                    assertTrue(details.isEnabled());

                    // Enabled non-core plugin: Enable disabled, Disable/Uninstall/Details enabled.
                    table.setRowSelectionInterval(1, 1);
                    assertFalse(enable.isEnabled());
                    assertTrue(disable.isEnabled());
                    assertTrue(uninstall.isEnabled());
                    assertTrue(details.isEnabled());

                    // Disabled non-core plugin: Disable disabled, Enable/Uninstall/Details enabled.
                    table.setRowSelectionInterval(2, 2);
                    assertTrue(enable.isEnabled());
                    assertFalse(disable.isEnabled());
                    assertTrue(uninstall.isEnabled());
                    assertTrue(details.isEnabled());

                    // Clearing selection disables all row-dependent buttons again.
                    table.clearSelection();
                    assertFalse(enable.isEnabled());
                    assertFalse(disable.isEnabled());
                    assertFalse(uninstall.isEnabled());
                    assertFalse(details.isEnabled());
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    @Test
    void filteringUpdatesHeaderCountShowsEmptyStateAndClearsFilters() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, i18n, List::of, stubManagement(SAMPLE_PLUGINS), (owner, panel, row, control) -> () -> true);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createPluginsDialog();
                try {
                    final PluginManagementWindows.PluginTableModel model =
                            (PluginManagementWindows.PluginTableModel) get(windows, "pluginTableModel");
                    final JTable table = (JTable) get(windows, "pluginTable");
                    final JLabel countLabel = (JLabel) get(windows, "pluginCountLabel");
                    final JTextField filterField = (JTextField) get(windows, "pluginFilterField");
                    final JComboBox<?> runtimeFilter = (JComboBox<?>) get(windows, "pluginRuntimeFilter");
                    final TableEmptyState emptyState = (TableEmptyState) get(windows, "pluginTableEmptyState");

                    model.setPlugins(SAMPLE_PLUGINS);
                    assertEquals("Installed plugins: 2", countLabel.getText());
                    assertFalse(emptyState.isShowingEmpty());

                    // Matching filter shows filtered count out of total.
                    filterField.setText("mesh");
                    assertEquals(2, table.getRowCount());
                    assertEquals("Showing 2 of 3 plugins", countLabel.getText());
                    assertFalse(emptyState.isShowingEmpty());

                    // Zero-match filter shows empty state and 0 of total.
                    filterField.setText("nonexistent-plugin");
                    assertEquals(0, table.getRowCount());
                    assertEquals("Showing 0 of 3 plugins", countLabel.getText());
                    assertTrue(emptyState.isShowingEmpty());
                    assertEquals("No plugins match the current filter.", emptyState.currentMessage());
                    assertTrue(emptyState.actionButton().isVisible());

                    // Clicking Clear filters restores all rows and unfiltered count.
                    emptyState.actionButton().doClick();
                    assertEquals("", filterField.getText());
                    assertEquals(0, runtimeFilter.getSelectedIndex());
                    assertEquals(3, table.getRowCount());
                    assertEquals("Installed plugins: 2", countLabel.getText());
                    assertFalse(emptyState.isShowingEmpty());
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    @Test
    void asyncRefreshUpdateCheckAndDetailsShowProgressAndGuardRepeatClicks() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final CountDownLatch refreshStarted = new CountDownLatch(1);
        final CountDownLatch releaseRefresh = new CountDownLatch(1);
        final CountDownLatch detailsStarted = new CountDownLatch(1);
        final CountDownLatch releaseDetails = new CountDownLatch(1);
        final CompletableFuture<PluginAutoUpdateControl.Snapshot> updateFuture = new CompletableFuture<>();
        final AtomicInteger updateCalls = new AtomicInteger();
        final AtomicInteger detailsCalls = new AtomicInteger();

        final BlockingPluginManagement management = new BlockingPluginManagement(
                SAMPLE_PLUGINS,
                refreshStarted,
                releaseRefresh,
                detailsStarted,
                releaseDetails,
                updateFuture,
                updateCalls,
                detailsCalls);

        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, i18n, List::of, management, (owner, panel, row, control) -> () -> true);
            final JDialog[] dialogRef = new JDialog[1];
            SwingUtilities.invokeAndWait(() -> {
                dialogRef[0] = windows.createPluginsDialog();
                final JButton refresh = (JButton) get(windows, "refreshButton");
                refresh.doClick();
            });

            try {
                assertTrue(refreshStarted.await(5, TimeUnit.SECONDS), "refresh should run on background executor");
                SwingUtilities.invokeAndWait(() -> {
                    final ActionFeedback feedback = (ActionFeedback) get(windows, "pluginFeedback");
                    final JButton refresh = (JButton) get(windows, "refreshButton");
                    final JButton checkUpdates = (JButton) get(windows, "checkUpdatesButton");
                    assertTrue(feedback.progressBar().isVisible(), "refresh must show progress bar");
                    assertFalse(refresh.isEnabled(), "Refresh button must be disabled while busy");
                    assertFalse(checkUpdates.isEnabled(), "Check updates must be disabled while busy");
                });
                releaseRefresh.countDown();
                waitForEdt(() -> {
                    final JButton refresh = (JButton) get(windows, "refreshButton");
                    return refresh.isEnabled();
                });

                // Select enabled non-core plugin and trigger Check for plugin updates.
                SwingUtilities.invokeAndWait(() -> {
                    final JTable table = (JTable) get(windows, "pluginTable");
                    table.setRowSelectionInterval(1, 1);
                    final JButton checkUpdates = (JButton) get(windows, "checkUpdatesButton");
                    checkUpdates.doClick();
                    checkUpdates.doClick(); // duplicate click must be ignored
                });
                assertEquals(1, updateCalls.get(), "duplicate update check click must be blocked");
                SwingUtilities.invokeAndWait(() -> {
                    final ActionFeedback feedback = (ActionFeedback) get(windows, "pluginFeedback");
                    final JButton checkUpdates = (JButton) get(windows, "checkUpdatesButton");
                    final JButton disable = (JButton) get(windows, "disableButton");
                    assertTrue(feedback.progressBar().isVisible(), "update check must show progress bar");
                    assertFalse(checkUpdates.isEnabled());
                    assertFalse(disable.isEnabled());
                });
                updateFuture.complete(new PluginAutoUpdateControl.Snapshot(
                        PluginAutoUpdateControl.Status.UP_TO_DATE, Map.of(), true, false));
                waitForEdt(() -> {
                    final JButton checkUpdates = (JButton) get(windows, "checkUpdatesButton");
                    final ActionFeedback feedback = (ActionFeedback) get(windows, "pluginFeedback");
                    return checkUpdates.isEnabled() && !feedback.progressBar().isVisible();
                });

                // Trigger Details and verify progress + duplicate click guard + failure recovery.
                SwingUtilities.invokeAndWait(() -> {
                    final JTable table = (JTable) get(windows, "pluginTable");
                    table.setRowSelectionInterval(1, 1);
                    final JButton details = (JButton) get(windows, "detailsButton");
                    details.doClick();
                    details.doClick(); // duplicate click must be ignored
                });
                assertTrue(detailsStarted.await(5, TimeUnit.SECONDS), "details load should run off EDT");
                assertEquals(1, detailsCalls.get(), "duplicate details click must be blocked");
                SwingUtilities.invokeAndWait(() -> {
                    final ActionFeedback feedback = (ActionFeedback) get(windows, "pluginFeedback");
                    final JButton details = (JButton) get(windows, "detailsButton");
                    assertTrue(feedback.progressBar().isVisible(), "details load must show progress bar");
                    assertFalse(details.isEnabled());
                });
                releaseDetails.countDown();
                waitForEdt(() -> {
                    final JButton details = (JButton) get(windows, "detailsButton");
                    final JButton enable = (JButton) get(windows, "enableButton");
                    final JButton disable = (JButton) get(windows, "disableButton");
                    return details.isEnabled() && !enable.isEnabled() && disable.isEnabled();
                });
            } finally {
                releaseRefresh.countDown();
                releaseDetails.countDown();
                updateFuture.complete(new PluginAutoUpdateControl.Snapshot(
                        PluginAutoUpdateControl.Status.UP_TO_DATE, Map.of(), true, false));
                SwingUtilities.invokeAndWait(() -> {
                    if (dialogRef[0] != null) {
                        dialogRef[0].dispose();
                    }
                });
            }
        }
    }

    @Test
    void allSixLocaleBundlesProvideLocalizedStatePendingCountAndLogCopyKeys() throws Exception {
        final List<String> requiredKeys = List.of(
                "plugins.count.filtered",
                "plugins.refreshing",
                "plugins.state.enabled",
                "plugins.state.disabled",
                "plugins.state.not-installed",
                "plugins.pending.install",
                "plugins.pending.uninstall",
                "plugins.pending.update",
                "logs.count",
                "logs.count.filtered",
                "logs.copy.success",
                "logs.copy.failed");

        for (final String bundlePath : ALL_BUNDLES) {
            final PluginLocalization i18n = loadLocalization(bundlePath, Locale.ENGLISH);
            for (final String key : requiredKeys) {
                assertTrue(i18n.contains(key), bundlePath + " is missing key " + key);
                assertFalse(i18n.text(key).isBlank(), bundlePath + " has blank value for " + key);
            }
            assertNotEquals("ENABLED", PluginManagementWindows.localizeState(i18n, "ENABLED"));
            assertNotEquals("DISABLED", PluginManagementWindows.localizeState(i18n, "DISABLED"));
            assertNotEquals("NOT_INSTALLED", PluginManagementWindows.localizeState(i18n, "NOT_INSTALLED"));
            assertNotEquals("INSTALL", PluginManagementWindows.localizePendingOperation(i18n, "INSTALL"));
            assertNotEquals("UNINSTALL", PluginManagementWindows.localizePendingOperation(i18n, "UNINSTALL"));
            final String updateLabel = PluginManagementWindows.localizePendingOperation(i18n, "UPDATE (1.2.3)");
            assertNotEquals("UPDATE (1.2.3)", updateLabel);
            assertTrue(updateLabel.contains("1.2.3"), bundlePath + " update pending label must preserve version");
            assertEquals("UNKNOWN_RAW", PluginManagementWindows.localizeState(i18n, "UNKNOWN_RAW"));
            assertEquals("UNKNOWN_OP", PluginManagementWindows.localizePendingOperation(i18n, "UNKNOWN_OP"));
        }

        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "details dialog requires a display");
        final PluginLocalization en = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, en, List::of, stubManagement(SAMPLE_PLUGINS), (owner, panel, row, control) -> () -> true);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog detailsDialog = windows.createPluginDetailsDialog(
                        CorePluginManagement.PluginDetails.summary(SAMPLE_PLUGINS.get(2)));
                try {
                    final List<String> labels = new ArrayList<>();
                    collectLabels(detailsDialog, labels);
                    assertEquals("<html>Disabled</html>", labels.get(labels.indexOf("Current state") + 1));
                    assertEquals("<html>Disabled</html>", labels.get(labels.indexOf("After restart") + 1));
                    assertEquals("<html>Pending uninstall</html>", labels.get(labels.indexOf("Pending operation") + 1));
                } finally {
                    detailsDialog.dispose();
                }
            });
        }
    }

    private static void waitForEdt(final java.util.function.BooleanSupplier condition) throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            final boolean[] met = {false};
            SwingUtilities.invokeAndWait(() -> met[0] = condition.getAsBoolean());
            if (met[0]) {
                return;
            }
            Thread.sleep(20);
        }
        final boolean[] met = {false};
        SwingUtilities.invokeAndWait(() -> met[0] = condition.getAsBoolean());
        assertTrue(met[0], "timed out waiting for EDT condition");
    }

    private static CorePluginManagement stubManagement(final List<CorePluginManagement.PluginInfo> list) {
        return new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return list;
            }

            @Override
            public OperationResult install() {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult uninstall(final String id) {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult setEnabled(final String id, final boolean enabled) {
                return OperationResult.rejected("unavailable");
            }
        };
    }

    private static final class BlockingPluginManagement implements CorePluginManagement, PluginAutoUpdateControl {
        private final List<PluginInfo> list;
        private final CountDownLatch refreshStarted;
        private final CountDownLatch releaseRefresh;
        private final CountDownLatch detailsStarted;
        private final CountDownLatch releaseDetails;
        private final CompletableFuture<PluginAutoUpdateControl.Snapshot> updateFuture;
        private final AtomicInteger updateCalls;
        private final AtomicInteger detailsCalls;
        private boolean firstRefresh = true;

        BlockingPluginManagement(
                final List<PluginInfo> list,
                final CountDownLatch refreshStarted,
                final CountDownLatch releaseRefresh,
                final CountDownLatch detailsStarted,
                final CountDownLatch releaseDetails,
                final CompletableFuture<PluginAutoUpdateControl.Snapshot> updateFuture,
                final AtomicInteger updateCalls,
                final AtomicInteger detailsCalls) {
            this.list = list;
            this.refreshStarted = refreshStarted;
            this.releaseRefresh = releaseRefresh;
            this.detailsStarted = detailsStarted;
            this.releaseDetails = releaseDetails;
            this.updateFuture = updateFuture;
            this.updateCalls = updateCalls;
            this.detailsCalls = detailsCalls;
        }

        @Override
        public List<PluginInfo> plugins() {
            if (firstRefresh) {
                firstRefresh = false;
                refreshStarted.countDown();
                awaitQuietly(releaseRefresh);
            }
            return list;
        }

        @Override
        public Optional<PluginDetails> details(final String pluginId) {
            detailsCalls.incrementAndGet();
            detailsStarted.countDown();
            awaitQuietly(releaseDetails);
            throw new IllegalStateException("simulated details failure");
        }

        @Override
        public OperationResult install() {
            return OperationResult.rejected("unavailable");
        }

        @Override
        public OperationResult uninstall(final String id) {
            return OperationResult.rejected("unavailable");
        }

        @Override
        public OperationResult setEnabled(final String id, final boolean enabled) {
            return OperationResult.rejected("unavailable");
        }

        @Override
        public boolean autoUpdateAvailable() {
            return true;
        }

        @Override
        public Snapshot pluginUpdateSnapshot() {
            return Snapshot.idle();
        }

        @Override
        public boolean automaticPluginUpdatesEnabled() {
            return true;
        }

        @Override
        public CoreUpdateService.PreferenceSaveResult saveAutomaticPluginUpdatesEnabled(final boolean enabled) {
            return CoreUpdateService.PreferenceSaveResult.success();
        }

        @Override
        public void startPluginAutoUpdater() {}

        @Override
        public CompletionStage<Snapshot> checkForPluginUpdates() {
            updateCalls.incrementAndGet();
            return updateFuture;
        }

        @Override
        public Registration subscribePluginUpdates(final Consumer<Snapshot> listener) {
            return () -> {};
        }

        @Override
        public void close() {}

        private static void awaitQuietly(final CountDownLatch latch) {
            try {
                latch.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Test
    void updateAllFooterButtonRespectsBusyStateAndHandlesUnavailableMarketService() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, i18n, List::of, stubManagement(SAMPLE_PLUGINS), (owner, panel, row, control) -> () -> true);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createPluginsDialog();
                try {
                    final JButton updateAll = (JButton) get(windows, "updateAllButton");
                    final ActionFeedback feedback = (ActionFeedback) get(windows, "pluginFeedback");
                    assertNotNull(updateAll, "Update All button must be present in footer");
                    assertEquals("plugins.updates.update-all", updateAll.getName());
                    assertTrue(updateAll.isEnabled());

                    // Clicking Update All when marketService is null surfaces unavailable error gracefully.
                    updateAll.doClick();
                    assertTrue(
                            feedback.statusText().contains(i18n.text("plugins.updates.unavailable")),
                            "Expected unavailable feedback, got: " + feedback.statusText());
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    private static PluginLocalization loadLocalization(final String resourcePath, final Locale locale)
            throws Exception {
        final Properties props = new Properties();
        try (InputStream in =
                PluginManagementWindowsUxTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing resource: " + resourcePath);
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return locale;
            }

            @Override
            public String text(final String key) {
                return props.getProperty(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return props.containsKey(key);
            }
        };
    }

    private static void collectLabels(final Component component, final List<String> out) {
        if (component instanceof JLabel label) {
            out.add(label.getText());
        }
        if (component instanceof Container container) {
            for (final Component child : container.getComponents()) {
                collectLabels(child, out);
            }
        }
    }

    private static Component findNamedComponent(final Component root, final String name) {
        if (name.equals(root.getName())) {
            return root;
        }
        if (root instanceof Container container) {
            for (final Component child : container.getComponents()) {
                final Component found = findNamedComponent(child, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @Test
    void safeModeBannerShownOnlyWhenSessionSafeModeActiveAndDisableAllButtonTracksEnabledThirdPartyPlugins()
            throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final AtomicInteger disableAllCalls = new AtomicInteger();
        final CountDownLatch disableAllDone = new CountDownLatch(1);
        final CorePluginManagement management = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return SAMPLE_PLUGINS;
            }

            @Override
            public OperationResult install() {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult uninstall(final String id) {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult setEnabled(final String id, final boolean enabled) {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult disableAll() {
                disableAllCalls.incrementAndGet();
                disableAllDone.countDown();
                return OperationResult.accepted("PLUGIN_DISABLE_ALL_APPLIED", "All third-party plugins were disabled.");
            }

            @Override
            public void close() {}
        };
        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows normalWindows = new PluginManagementWindows(
                    host, i18n, List::of, management, (owner, panel, row, control) -> () -> true, false);
            final PluginManagementWindows safeModeWindows = new PluginManagementWindows(
                    host, i18n, List::of, management, (owner, panel, row, control) -> () -> true, true);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog normalDialog = normalWindows.createPluginsDialog();
                final JDialog safeDialog = safeModeWindows.createPluginsDialog();
                try {
                    assertEquals(null, findNamedComponent(normalDialog, "plugins.safe-mode.banner"));
                    final Component banner = findNamedComponent(safeDialog, "plugins.safe-mode.banner");
                    assertNotNull(banner);
                    assertTrue(((JLabel) banner).getText().contains("Safe Mode"));

                    final JButton disableAll = (JButton) get(safeModeWindows, "disableAllButton");
                    assertNotNull(disableAll);
                    assertFalse(disableAll.isEnabled());

                    final PluginManagementWindows.PluginTableModel model =
                            (PluginManagementWindows.PluginTableModel) get(safeModeWindows, "pluginTableModel");
                    model.setPlugins(SAMPLE_PLUGINS);
                    assertTrue(disableAll.isEnabled());

                    model.setPlugins(List.of(SAMPLE_PLUGINS.get(0), SAMPLE_PLUGINS.get(2)));
                    assertFalse(disableAll.isEnabled());

                    model.setPlugins(SAMPLE_PLUGINS);
                    safeModeWindows.executeDisableAll();
                } finally {
                    normalDialog.dispose();
                    safeDialog.dispose();
                }
            });
            assertTrue(disableAllDone.await(5, TimeUnit.SECONDS));
            assertEquals(1, disableAllCalls.get());
        }
    }

    @Test
    void operationCompletedRendersCancellationNeutrallyAndLocalizesResultsInChinese() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization zh = loadLocalization(
                "META-INF/turboism/i18n/messages_zh_Hans.properties", Locale.forLanguageTag("zh-Hans"));
        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, zh, List::of, stubManagement(SAMPLE_PLUGINS), (owner, panel, row, control) -> () -> true);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createPluginsDialog();
                try {
                    final ActionFeedback feedback = (ActionFeedback) get(windows, "pluginFeedback");
                    final Method completed = PluginManagementWindows.class.getDeclaredMethod(
                            "operationCompleted", CorePluginManagement.OperationResult.class);
                    completed.setAccessible(true);

                    completed.invoke(
                            windows,
                            CorePluginManagement.OperationResult.rejected(
                                    "PLUGIN_INSTALL_CANCELLED", "Installation cancelled"));
                    assertTrue(feedback.isIdleTone(), "Install cancellation must render in neutral idle tone");
                    assertFalse(feedback.isErrorTone(), "Install cancellation must not render in error tone");
                    assertEquals(zh.text("plugins.result.install-cancelled"), feedback.statusText());
                    assertFalse(feedback.statusText().contains("Installation cancelled"));

                    completed.invoke(
                            windows,
                            CorePluginManagement.OperationResult.accepted(
                                    "PLUGIN_DISABLE_PENDING", "Plugin will be disabled after restart"));
                    assertTrue(feedback.isSuccessTone());
                    assertEquals(zh.text("plugins.result.disable-pending"), feedback.statusText());
                    assertFalse(feedback.statusText().contains("disabled after restart"));
                } catch (ReflectiveOperationException failure) {
                    throw new AssertionError(failure);
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    @Test
    void allSixI18nBundlesDefineDisableAllAndSafeModeBannerKeys() throws Exception {
        for (final String bundle : ALL_BUNDLES) {
            final PluginLocalization loc = loadLocalization(bundle, Locale.ROOT);
            for (final String key : List.of(
                    "plugins.disable-all",
                    "plugins.disable-all.confirm",
                    "plugins.safe-mode.banner",
                    "plugins.drop.hint",
                    "plugins.drop.unsupported",
                    "plugins.result.unsupported-package-type",
                    "plugins.result.dependency-missing",
                    "plugins.result.dependency-incompatible",
                    "plugins.result.batch-partial-failure",
                    "market.incompatible.dependency-cycle",
                    "market.deps.confirm.title",
                    "market.deps.confirm.message",
                    "market.deps.confirm.list-title",
                    "market.deps.confirm.role.dependency",
                    "market.deps.confirm.role.target",
                    "market.deps.confirm.permissions-title",
                    "market.deps.confirm.continue",
                    "market.deps.progress",
                    "market.deps.summary.success",
                    "market.deps.summary.failed",
                    "market.deps.summary.cancelled",
                    "market.deps.summary.with-issues")) {
                assertTrue(loc.contains(key), bundle + " missing key " + key);
                assertFalse(loc.text(key).isBlank(), bundle + " blank key " + key);
            }
        }
    }

    @Test
    void dragAndDropRegistersTransferHandlerAcceptsJarAndZipRejectsUnsupportedAndTogglesHighlight() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final AtomicInteger installChooserCalls = new AtomicInteger();
        final List<java.nio.file.Path> submittedPaths = new ArrayList<>();
        final CountDownLatch dropCompleted = new CountDownLatch(1);
        final CorePluginManagement management = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return SAMPLE_PLUGINS;
            }

            @Override
            public OperationResult install() {
                installChooserCalls.incrementAndGet();
                return OperationResult.rejected("should-not-open-chooser");
            }

            @Override
            public void requestInstallPaths(
                    final List<java.nio.file.Path> packagePaths, final Consumer<OperationResult> onComplete) {
                submittedPaths.addAll(packagePaths);
                onComplete.accept(OperationResult.accepted("PLUGIN_HOT_APPLIED", "Hot applied"));
                dropCompleted.countDown();
            }

            @Override
            public OperationResult uninstall(final String id) {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult setEnabled(final String id, final boolean enabled) {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public void close() {}
        };
        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, i18n, List::of, management, (owner, panel, row, control) -> () -> true);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createPluginsDialog();
                try {
                    final JTable table = (JTable) get(windows, "pluginTable");
                    final TableEmptyState emptyState = (TableEmptyState) get(windows, "pluginTableEmptyState");
                    final ActionFeedback feedback = (ActionFeedback) get(windows, "pluginFeedback");

                    assertNotNull(table.getTransferHandler(), "pluginTable must register a TransferHandler");
                    assertNotNull(emptyState.getTransferHandler(), "emptyState must register a TransferHandler");
                    assertNotNull(
                            emptyState.emptyCard().getTransferHandler(),
                            "emptyState card must register a TransferHandler");

                    // Toggle drag-hover highlight border cleanly
                    final javax.swing.border.Border originalBorder = emptyState.getBorder();
                    windows.setDropTargetActive(true);
                    assertFalse(
                            originalBorder == emptyState.getBorder(),
                            "Active drag-hover must apply a distinct highlight border");
                    windows.setDropTargetActive(false);

                    // Unsupported file extension (.txt) is rejected with localized message and never invokes install
                    final java.awt.datatransfer.Transferable txtDrop =
                            fileListTransferable(List.of(new java.io.File("/tmp/readme.txt")));
                    final javax.swing.TransferHandler.TransferSupport txtSupport =
                            new javax.swing.TransferHandler.TransferSupport(table, txtDrop);
                    assertTrue(table.getTransferHandler().canImport(txtSupport));
                    assertFalse(table.getTransferHandler().importData(txtSupport));
                    assertEquals(0, installChooserCalls.get());
                    assertTrue(submittedPaths.isEmpty());
                    assertTrue(
                            feedback.statusText().contains(i18n.text("plugins.result.unsupported-package-type")),
                            "Expected localized unsupported format error, got: " + feedback.statusText());

                    // Supported .jar and .zip files invoke requestInstallPaths directly without JFileChooser
                    final java.io.File jarFile = new java.io.File("/tmp/sample-plugin.jar");
                    final java.io.File zipFile = new java.io.File("/tmp/python-plugin.zip");
                    final java.awt.datatransfer.Transferable validDrop =
                            fileListTransferable(List.of(jarFile, zipFile));
                    final javax.swing.TransferHandler.TransferSupport validSupport =
                            new javax.swing.TransferHandler.TransferSupport(emptyState, validDrop);
                    assertTrue(emptyState.getTransferHandler().canImport(validSupport));
                    assertTrue(emptyState.getTransferHandler().importData(validSupport));
                    assertEquals(0, installChooserCalls.get());
                } finally {
                    dialog.dispose();
                }
            });
            assertTrue(dropCompleted.await(5, TimeUnit.SECONDS));
            assertEquals(2, submittedPaths.size());
            assertTrue(submittedPaths.get(0).toString().endsWith("sample-plugin.jar"));
            assertTrue(submittedPaths.get(1).toString().endsWith("python-plugin.zip"));
        }
    }

    private static java.awt.datatransfer.Transferable fileListTransferable(final List<java.io.File> files) {
        return new java.awt.datatransfer.Transferable() {
            @Override
            public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
                return new java.awt.datatransfer.DataFlavor[] {java.awt.datatransfer.DataFlavor.javaFileListFlavor};
            }

            @Override
            public boolean isDataFlavorSupported(final java.awt.datatransfer.DataFlavor flavor) {
                return java.awt.datatransfer.DataFlavor.javaFileListFlavor.equals(flavor);
            }

            @Override
            public Object getTransferData(final java.awt.datatransfer.DataFlavor flavor) {
                return files;
            }
        };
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
        try {
            final Method method = target.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            return method.invoke(target);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }
}
